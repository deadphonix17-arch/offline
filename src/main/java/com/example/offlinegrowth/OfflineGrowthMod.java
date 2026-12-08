package com.example.offlinegrowth;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.NetherWartBlock;
import net.minecraft.world.level.block.SugarCaneBlock;
import net.minecraft.world.level.block.SweetBerryBushBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.storage.LevelResource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Set;

public class OfflineGrowthMod implements ModInitializer {
    public static final String MODID = "offlinegrowth";
    private static final long JOIN_DELAY_TICKS = 40;
    private static final int MIN_LIGHT = 8;

    private Config config;
    private int stagesToAdd = 0;
    private int caneBlocksToAdd = 0;
    private final Set<String> appliedThisSession = new HashSet<>();
    private final List<DelayedTask> tasks = new ArrayList<>();

    private record DelayedTask(MinecraftServer server, long runAt, Runnable run) {}

    @Override
    public void onInitialize() {
        config = Config.load(FabricLoader.getInstance().getConfigDir());
        System.out.println("[OfflineGrowth] Loaded config: hours=" + config.maxOfflineHours
                + " ticksPerStage=" + config.ticksPerStage);

        ServerTickEvents.END_SERVER_TICK.register(server -> {
            long now = server.getTickCount();
            Iterator<DelayedTask> it = tasks.iterator();
            while (it.hasNext()) {
                DelayedTask t = it.next();
                if (t.server() == server && now >= t.runAt()) {
                    it.remove();
                    try { t.run().run(); } catch (Throwable ex) { ex.printStackTrace(); }
                }
            }
        });

        ServerLifecycleEvents.SERVER_STARTED.register(this::onServerStarted);
        ServerLifecycleEvents.SERVER_STOPPING.register(this::onServerStopping);

        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            ServerPlayer player = handler.player;
            if (stagesToAdd <= 0 && caneBlocksToAdd <= 0) return;
            tasks.add(new DelayedTask(server, server.getTickCount() + JOIN_DELAY_TICKS,
                    () -> applyAroundPlayer(server, player)));
        });
    }

    private Path stampFile(MinecraftServer server) {
        return server.getWorldPath(LevelResource.ROOT).resolve("offlinegrowth_last_seen.txt");
    }

    private void onServerStarted(MinecraftServer server) {
        appliedThisSession.clear();
        stagesToAdd = 0;
        caneBlocksToAdd = 0;
        Path file = stampFile(server);
        long now = Instant.now().toEpochMilli();
        long last = readLast(file);
        if (last <= 0) {
            writeLast(file, now);
            System.out.println("[OfflineGrowth] First run detected; timestamp set. No offline growth this time.");
            return;
        }
        long elapsedMs = Math.max(0, now - last);
        long maxMs = config.maxOfflineHours * 3_600_000L;
        long usedMs = Math.min(elapsedMs, maxMs);
        long offlineTicks = usedMs / 50L;
        stagesToAdd = (int) Math.min(Integer.MAX_VALUE, offlineTicks / config.ticksPerStage);
        System.out.println("[OfflineGrowth] elapsedMs=" + elapsedMs + " usedMs=" + usedMs
                + " -> stagesToAdd=" + stagesToAdd);
        // A fresh stalk (1 high) needs 2 new blocks to reach height 3 in the configured time.
        double msPerCaneBlock = config.sugarCaneMinutesToFullGrowth * 60_000.0 / 2.0;
        caneBlocksToAdd = (int) Math.min(3, usedMs / msPerCaneBlock);
        System.out.println("[OfflineGrowth] caneBlocksToAdd=" + caneBlocksToAdd);
        // Reset the stamp now so a crash can't cause the same time to be applied twice.
        writeLast(file, now);
    }

    private void onServerStopping(MinecraftServer server) {
        writeLast(stampFile(server), Instant.now().toEpochMilli());
    }

    private static long readLast(Path file) {
        try {
            if (Files.exists(file)) return Long.parseLong(Files.readString(file).trim());
        } catch (Exception ignored) {}
        return 0L;
    }

    private static void writeLast(Path file, long value) {
        try {
            Files.createDirectories(file.getParent());
            Files.writeString(file, Long.toString(value));
        } catch (IOException e) {
            e.printStackTrace();
        }
    }

    private void applyAroundPlayer(MinecraftServer server, ServerPlayer player) {
        if (player.hasDisconnected()) return;
        ServerLevel level = (ServerLevel) player.level();
        int radius = server.getPlayerList().getViewDistance();
        ChunkPos center = player.chunkPosition();
        int changed = 0;
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                int cx = center.x + dx, cz = center.z + dz;
                String key = level.dimension() + "|" + cx + "|" + cz;
                if (appliedThisSession.contains(key)) continue;
                LevelChunk chunk = level.getChunkSource().getChunkNow(cx, cz);
                if (chunk == null) continue;
                appliedThisSession.add(key);
                changed += applyToChunk(level, chunk, stagesToAdd, caneBlocksToAdd);
            }
        }
        System.out.println("[OfflineGrowth] JOIN apply; radius=" + radius + " changed=" + changed
                + " stagesToAdd=" + stagesToAdd);
    }

    private boolean isAffected(Block b) {
        if (b == Blocks.WHEAT) return config.affectWheat;
        if (b == Blocks.CARROTS) return config.affectCarrots;
        if (b == Blocks.POTATOES) return config.affectPotatoes;
        if (b == Blocks.BEETROOTS) return config.affectBeetroots;
        if (b == Blocks.NETHER_WART) return config.affectNetherWart;
        if (b == Blocks.SWEET_BERRY_BUSH) return config.affectSweetBerry;
        if (b == Blocks.SUGAR_CANE) return config.affectSugarCane;
        return false;
    }

    private int applyToChunk(ServerLevel level, LevelChunk chunk, int add, int caneAdd) {
        int changed = 0;
        ChunkPos cp = chunk.getPos();
        int minY = level.getMinY();
        LevelChunkSection[] sections = chunk.getSections();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int si = sections.length - 1; si >= 0; si--) {
            LevelChunkSection section = sections[si];
            if (section == null || section.hasOnlyAir()) continue;
            if (!section.maybeHas(s -> isAffected(s.getBlock()))) continue;
            int baseY = minY + si * 16;
            for (int x = 0; x < 16; x++) {
                for (int y = 15; y >= 0; y--) {
                    for (int z = 0; z < 16; z++) {
                        BlockState state = section.getBlockState(x, y, z);
                        Block block = state.getBlock();
                        if (!isAffected(block)) continue;
                        pos.set(cp.getMinBlockX() + x, baseY + y, cp.getMinBlockZ() + z);
                        if (bump(level, pos.immutable(), state, block, add, caneAdd)) changed++;
                    }
                }
            }
        }
        return changed;
    }

    private boolean bump(ServerLevel level, BlockPos pos, BlockState state, Block block, int add, int caneAdd) {
        if (block instanceof SugarCaneBlock) return growCane(level, pos, caneAdd);
        if (block instanceof CropBlock crop) {
            // Crops only grow with enough light, as in vanilla.
            if (!hasLight(level, pos)) return false;
            int age = crop.getAge(state);
            int max = crop.getMaxAge();
            if (age >= max) return false;
            return level.setBlock(pos, crop.getStateForAge(Math.min(max, age + add)), Block.UPDATE_ALL);
        }
        if (block instanceof NetherWartBlock) {
            int age = state.getValue(NetherWartBlock.AGE);
            if (age >= 3) return false;
            return level.setBlock(pos, state.setValue(NetherWartBlock.AGE, Math.min(3, age + add)), Block.UPDATE_ALL);
        }
        if (block instanceof SweetBerryBushBlock) {
            int age = state.getValue(SweetBerryBushBlock.AGE);
            if (age >= 3) return false;
            return level.setBlock(pos, state.setValue(SweetBerryBushBlock.AGE, Math.min(3, age + add)), Block.UPDATE_ALL);
        }
        return false;
    }

    /** Called for the topmost visited cane block of a stalk (iteration is top-down). */
    private boolean growCane(ServerLevel level, BlockPos pos, int add) {
        if (add <= 0) return false;
        // Only act on the top block of a stalk.
        if (level.getBlockState(pos.above()).is(Blocks.SUGAR_CANE)) return false;
        int height = 1;
        BlockPos.MutableBlockPos p = pos.mutable();
        while (height < 3 && level.getBlockState(p.move(0, -1, 0)).is(Blocks.SUGAR_CANE)) height++;
        boolean any = false;
        BlockPos top = pos;
        for (int i = 0; i < add && height < 3; i++) {
            BlockPos next = top.above();
            if (!level.getBlockState(next).isAir()) break;
            if (!level.setBlock(next, Blocks.SUGAR_CANE.defaultBlockState(), Block.UPDATE_ALL)) break;
            top = next;
            height++;
            any = true;
        }
        return any;
    }

    private static boolean hasLight(LevelReader level, BlockPos pos) {
        return level.getRawBrightness(pos, 0) >= MIN_LIGHT;
    }
}
