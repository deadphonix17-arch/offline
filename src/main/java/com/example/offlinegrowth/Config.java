package com.example.offlinegrowth;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

public class Config {
    public int maxOfflineHours = 24;
    public int ticksPerStage = 6000;
    public boolean affectWheat = true;
    public boolean affectCarrots = true;
    public boolean affectPotatoes = true;
    public boolean affectBeetroots = true;
    public boolean affectNetherWart = false;
    public boolean affectSweetBerry = false;
    public boolean affectSugarCane = true;
    // Offline minutes for a fresh 1-high stalk to reach full height (3).
    public double sugarCaneMinutesToFullGrowth = 5.0;

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    public static Config load(Path configDir) {
        Path file = configDir.resolve("offline_growth.json");
        try {
            Files.createDirectories(configDir);
            if (Files.exists(file)) {
                Config c = GSON.fromJson(Files.readString(file), Config.class);
                if (c != null) {
                    c.maxOfflineHours = Math.max(0, c.maxOfflineHours);
                    c.ticksPerStage = Math.max(1, c.ticksPerStage);
                    c.sugarCaneMinutesToFullGrowth = Math.max(0.1, c.sugarCaneMinutesToFullGrowth);
                    return c;
                }
            }
            Config def = new Config();
            Files.writeString(file, GSON.toJson(def));
            return def;
        } catch (IOException | RuntimeException e) {
            e.printStackTrace();
            return new Config();
        }
    }
}
