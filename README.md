# Offline Crop Catch-Up (Minecraft 1.21.11, Fabric)

Port of the 1.21.1 mod. Crops near a joining player advance by the time you were offline.

Build: `gradle build` (or `./gradlew build` after `gradle wrapper`) with JDK 21. Jar lands in `build/libs/`.
Check fabric_version/loader_version in gradle.properties against https://fabricmc.net/develop.

Config: `config/offline_growth.json` (maxOfflineHours=24, ticksPerStage=6000, per-crop toggles).
Wheat, carrots, potatoes, beetroots and sugar cane are on by default; nether wart and sweet berries off.
Sugar cane: `sugarCaneMinutesToFullGrowth` (default 5) = offline minutes for a 1-high stalk to reach 3 high.
