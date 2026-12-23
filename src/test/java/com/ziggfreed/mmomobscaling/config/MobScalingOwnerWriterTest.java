package com.ziggfreed.mmomobscaling.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.codec.util.RawJsonReader;
import com.ziggfreed.mmomobscaling.asset.LandAsset;
import com.ziggfreed.mmomobscaling.asset.WorldSettings;

/**
 * Integration of the write-back path both the admin UI and {@code /mobscaling} use: a
 * {@link MobScalingOwnerWriter} save writes the owner file (partial, preserving {@code $Comment}) with
 * the right number TYPE, then {@code MobScalingConfig.refreshFromDisk} folds it so the live config
 * reflects the change with no restart; a per-WORLD save writes its own {@code worlds/<id>.json}
 * (1.0.2) and refolds {@link WorldSettingsConfig}. Asserts on the file TEXT + the config state.
 */
class MobScalingOwnerWriterTest {

    private static MobScalingConfig loaded(Path file) {
        MobScalingConfig cfg = MobScalingConfig.getInstance();
        cfg.setConfigPath(file);
        cfg.load(); // seeds jar defaults + scaffolds an empty owner file with a $Comment
        return cfg;
    }

    @AfterEach
    void resetWorlds() {
        WorldSettingsConfig worlds = WorldSettingsConfig.getInstance();
        worlds.setOwnerDir(null);
        worlds.applyPackLayer(Map.of());
        LandOwnerLayer.getInstance().setOwnerDir(null);
        LandOwnerLayer.getInstance().refold();
        LandConfig.getInstance().mergePackLayer(Map.of());
    }

    /**
     * {@code Tiers} replaces the map under it whole, so a Lands save that wrote only the typed share would switch every
     * other tier of the land off.
     */
    @Test
    void saveLandWritesTheWholeTierMapInTheFilesOwnSpellingOrNone(@TempDir Path tmp) throws Exception {
        LandConfig lands = LandConfig.getInstance();
        lands.mergePackLayer(Map.of("Test_Land", LandAsset.CODEC.decodeJson(RawJsonReader.fromJsonString(
                "{ \"SpecialChance\": 0.2, \"Tiers\": { \"Low\": 40, \"High\": 60 } }"), new ExtraInfo())));
        Path file = tmp.resolve("Test_Land.json");
        Files.writeString(file, "{ \"Payload\": { \"Tiers\": { \"LOW\": 5, \"Unshown\": 3 } } }", StandardCharsets.UTF_8);
        LandOwnerLayer.getInstance().setOwnerDir(tmp);
        LandOwnerLayer.getInstance().refold();

        Map<String, Double> shares = new LinkedHashMap<>();
        shares.put("low", 7.0);
        shares.put("high", null);
        assertTrue(MobScalingOwnerWriter.saveLand("Test_Land", false, null, shares));
        assertEquals(JsonParser.parseString("{ \"LOW\": 7.0, \"Unshown\": 3, \"high\": 60.0 }"),
                payload(file).get("Tiers"), "the typed share, the blank one as the land has it, and the unshown one kept");
        assertEquals(1, jsonFilesIn(tmp), "written into the file that is there");
        assertEquals(60.0, lands.table("Test_Land").shareOf("High"), 1e-9, "and live");

        JsonObject tiers = payload(file).getAsJsonObject("Tiers");
        MobScalingOwnerWriter.saveLand("Test_Land", true, 0.5, Map.of());
        assertEquals(tiers, payload(file).get("Tiers"), "a save of the chance alone leaves the file's shares");

        shares.put("low", null);
        assertTrue(MobScalingOwnerWriter.saveLand("Test_Land", false, null, shares));
        assertFalse(payload(file).has("Tiers"), "every share blank takes the map out whole");
        assertEquals(40.0, lands.table("Test_Land").shareOf("Low"), 1e-9, "so the land has its own again");
        assertEquals(0.5, lands.table("Test_Land").specialChance(), 1e-9);
    }

    private static JsonObject payload(Path file) throws Exception {
        return JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject()
                .getAsJsonObject("Payload");
    }

    @Test
    void saveZoneHudPositionWritesIntegerOffsetsAndRefolds(@TempDir Path tmp) throws Exception {
        Path file = tmp.resolve("mob-scaling.json");
        MobScalingConfig cfg = loaded(file);

        assertTrue(MobScalingOwnerWriter.saveZoneHudPosition("TOP_RIGHT", 40, 12));

        String body = Files.readString(file, StandardCharsets.UTF_8);
        assertTrue(body.contains("\"OffsetX\": 40"), body);
        assertFalse(body.contains("40.0"), "an INTEGER leaf must not serialize as a double: " + body);
        assertEquals("TOP_RIGHT", cfg.getZoneHudPosition());
        assertEquals(40, cfg.getZoneHudOffsetX());
        assertEquals(12, cfg.getZoneHudOffsetY());
    }

    @Test
    void saveWorldFileWritesFoldsAndDeletes(@TempDir Path tmp) throws Exception {
        Path file = tmp.resolve("mob-scaling.json");
        MobScalingConfig cfg = loaded(file);
        WorldSettingsConfig worlds = WorldSettingsConfig.getInstance();
        worlds.setOwnerDir(tmp.resolve("worlds"));
        worlds.refold();

        Map<String, Object> leaves = new LinkedHashMap<>();
        leaves.put(MobScalingOwnerWriter.WHERE_MATCH, List.of("arena_*"));
        leaves.put("SpecialChance", 0.3);
        leaves.put("Pace.Health", 3.0);
        assertTrue(MobScalingOwnerWriter.saveWorldFile("arena", leaves));
        assertTrue(Files.exists(tmp.resolve("worlds").resolve("arena.json")), "one file per world rule");

        // The folded view + the per-world spawn settings reflect the new owner file.
        WorldSettings ws = worlds.effectiveById("arena");
        assertNotNull(ws);
        assertEquals("arena_*", ws.firstMatchPattern());
        assertEquals(0.3, ws.getSpecialChance(), 1e-9);
        SpawnScalingSettings view = cfg.spawnSettingsFor("arena_pvp7");
        assertEquals(3.0, view.pace().health(), 1e-9);
        assertTrue(MobScalingOwnerWriter.ownerAuthoredIds().contains("arena"), "badged as owner-authored");

        // Deleting the file folds it back out (and the cached view drops).
        assertTrue(MobScalingOwnerWriter.deleteWorldFile("arena"));
        assertNull(worlds.effectiveById("arena"));
        assertFalse(MobScalingOwnerWriter.ownerAuthoredIds().contains("arena"));
        assertTrue(cfg.spawnSettingsFor("arena_pvp7") == cfg, "no rule left: the global config stands");
    }

    @Test
    void saveAndDeleteReachAHandCasedOwnerWorldFile(@TempDir Path tmp) throws Exception {
        // An owner hand-named Arena.json: the fold reads it under "arena", and a save or delete for "arena"
        // must land on THAT file rather than on a second, lower-cased one beside it.
        Path file = tmp.resolve("mob-scaling.json");
        MobScalingConfig cfg = loaded(file);
        Path worldsDir = tmp.resolve("worlds");
        Files.createDirectories(worldsDir);
        Files.writeString(worldsDir.resolve("Arena.json"),
                "{ \"Where\": { \"Match\": [\"arena_*\"] }, \"RaritySpawnChance\": 0.3 }", StandardCharsets.UTF_8);
        WorldSettingsConfig worlds = WorldSettingsConfig.getInstance();
        worlds.setOwnerDir(worldsDir);
        worlds.refold();
        assertEquals(0.3, cfg.spawnSettingsFor("arena_1").specialChance(), 1e-9, "the hand-cased file folds");
        assertEquals("Arena.json", worlds.ownerFileFor("arena").getFileName().toString(), "and is the file for the id");

        assertTrue(MobScalingOwnerWriter.saveWorldFile("arena", Map.of("SpecialChance", 0.4)));
        assertEquals(1, jsonFilesIn(worldsDir), "the save reached the existing file; no second file was created");
        String saved = Files.readString(worldsDir.resolve("Arena.json"), StandardCharsets.UTF_8);
        assertTrue(saved.contains("0.4"), saved);
        assertFalse(saved.contains("RaritySpawnChance"), "the save drops the 1.x key it stands in for: " + saved);
        assertEquals(0.4, cfg.spawnSettingsFor("arena_1").specialChance(), 1e-9);

        assertTrue(MobScalingOwnerWriter.deleteWorldFile("arena"));
        assertEquals(0, jsonFilesIn(worldsDir), "the delete removed the hand-cased file");
        assertNull(cfg.spawnSettingsFor("arena_1").specialChance(), "the world has no chance of its own again");
    }

    /** Every shipped world file is wrapped in {@code Payload}, so an owner's copy of one is, and only its inside is read. */
    @Test
    void saveWorldFileWritesInsideAPayloadWrapper(@TempDir Path tmp) throws Exception {
        Path file = tmp.resolve("Arena.json");
        Files.writeString(file, "{ \"Name\": \"Arena\", \"Payload\": { \"Where\": { \"Match\": [\"arena_*\"] }, "
                + "\"Land\": \"Oceans\", \"RaritySpawnChance\": 0.3 } }", StandardCharsets.UTF_8);
        WorldSettingsConfig worlds = WorldSettingsConfig.getInstance();
        worlds.setOwnerDir(tmp);
        worlds.refold();

        Map<String, Object> leaves = new LinkedHashMap<>();
        leaves.put("SpecialChance", 0.4);
        leaves.put("Pace.Health", 2.0);
        leaves.put("Land", null);
        assertTrue(MobScalingOwnerWriter.saveWorldFile("arena", leaves));

        WorldSettings read = worlds.effectiveById("arena");
        assertEquals(0.4, read.getSpecialChance(), 1e-9, "the fold reads what was saved");
        assertEquals(2.0, read.getPace().getHealth(), 1e-9);
        assertNull(read.getLand(), "and the cleared leaf is gone");
        assertEquals(JsonParser.parseString("{ \"Name\": \"Arena\", \"Payload\": { \"Where\": { \"Match\": [\"arena_*\"] }, "
                        + "\"SpecialChance\": 0.4, \"Pace\": { \"Health\": 2.0 } } }"),
                JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)),
                "all of it inside Payload, nothing beside it");
    }

    private static long jsonFilesIn(Path dir) throws Exception {
        try (var files = Files.list(dir)) {
            return files.filter(p -> p.getFileName().toString().endsWith(".json")).count();
        }
    }

    @Test
    void saveWorldFileMergesPartiallyAndLeavesOtherFilesIntact(@TempDir Path tmp) throws Exception {
        Path file = tmp.resolve("mob-scaling.json");
        loaded(file);
        WorldSettingsConfig worlds = WorldSettingsConfig.getInstance();
        worlds.setOwnerDir(tmp.resolve("worlds"));
        worlds.refold();

        MobScalingOwnerWriter.saveWorldFile("world_a", Map.of(MobScalingOwnerWriter.WHERE_MATCH, List.of("world_a*"), "SpecialChance", 0.15));
        MobScalingOwnerWriter.saveWorldFile("world_b", Map.of(MobScalingOwnerWriter.WHERE_MATCH, List.of("world_b*"), "SpecialChance", 0.25));
        // Re-save world_a with a new SpecialChance: a PARTIAL merge into its own file; world_b untouched.
        MobScalingOwnerWriter.saveWorldFile("world_a", Map.of("SpecialChance", 0.4));

        assertEquals(0.4, worlds.effectiveById("world_a").getSpecialChance(), 1e-9);
        assertEquals("world_a*", worlds.effectiveById("world_a").firstMatchPattern(),
                "unwritten leaf survives the merge");
        WorldSettings b = worlds.effectiveById("world_b");
        assertNotNull(b, "the other owner world file is preserved");
        assertEquals(0.25, b.getSpecialChance(), 1e-9);
    }

    @Test
    void saveWorldFileNullLeafRemovesIt(@TempDir Path tmp) throws Exception {
        Path file = tmp.resolve("mob-scaling.json");
        loaded(file);
        WorldSettingsConfig worlds = WorldSettingsConfig.getInstance();
        worlds.setOwnerDir(tmp.resolve("worlds"));
        worlds.refold();

        MobScalingOwnerWriter.saveWorldFile("arena", Map.of("Match", "arena_*", "SpecialChance", 0.3));
        Map<String, Object> clear = new LinkedHashMap<>();
        clear.put("SpecialChance", null); // blank editor field / Inherit -> remove the leaf
        MobScalingOwnerWriter.saveWorldFile("arena", clear);

        assertNull(worlds.effectiveById("arena").getSpecialChance(), "removed leaf inherits again");
        String body = Files.readString(tmp.resolve("worlds").resolve("arena.json"), StandardCharsets.UTF_8);
        assertFalse(body.contains("SpecialChance"), body);
    }

    @Test
    void saveWorldFileSeedsFromShippedBodyOnFirstOverrideKeepingUnexposedLeaves(@TempDir Path tmp) throws Exception {
        WorldSettingsConfig worlds = WorldSettingsConfig.getInstance();
        worlds.setOwnerDir(tmp.resolve("worlds"));
        // A jar/pack-shipped world with a Parent AND a leaf the admin UI does NOT expose per world
        // (InspectorHud.RangeBlocks) - no owner file exists for it yet.
        worlds.applyPackLayer(Map.of(
                "Shared_Base", JsonParser.parseString(
                        "{ \"Specials\": false }").getAsJsonObject(),
                "shipped_world", JsonParser.parseString(
                        "{ \"Where\": { \"Match\": [\"shipped_*\"] }, \"Parent\": \"Shared_Base\", \"SpecialChance\": 0.5, "
                      + "\"InspectorHud\": { \"RangeBlocks\": 20.0 } }").getAsJsonObject()));
        assertTrue(worlds.ownerAuthoredIds().isEmpty(), "no owner file for shipped_world yet");

        // A UI-style save: only the exposed leaves the admin form collected, with SpecialChance blanked
        // (Inherit) - the pre-fix bug dropped everything else the shipped body authored.

        Map<String, Object> uiLeaves = new LinkedHashMap<>();
        uiLeaves.put("Match", "shipped_*");
        uiLeaves.put("SpecialChance", null);
        assertTrue(MobScalingOwnerWriter.saveWorldFile("shipped_world", uiLeaves));

        Path ownerFile = tmp.resolve("worlds").resolve("shipped_world.json");
        String body = Files.readString(ownerFile, StandardCharsets.UTF_8);
        assertTrue(body.contains("\"RangeBlocks\": 20.0"), "unexposed leaf survives the seed: " + body);
        assertTrue(body.contains("\"Parent\": \"Shared_Base\""), "Parent survives the seed: " + body);
        assertFalse(body.contains("\"SpecialChance\""), "the blanked EXPOSED leaf is removed: " + body);

        WorldSettings ws = worlds.effectiveById("shipped_world");
        assertNotNull(ws);
        assertNotNull(ws.getInspectorHud());
        assertEquals(20.0, ws.getInspectorHud().getRangeBlocks(), 1e-9, "unexposed leaf still decodes");
        assertNull(ws.getSpecialChance(), "blanked exposed leaf is gone (falls through to the parent/global)");
        assertEquals(Boolean.FALSE, ws.getSpecials(),
                "the Parent chain still resolves after the seed");
        assertTrue(worlds.ownerAuthoredIds().contains("shipped_world"), "now badged as owner-authored");
    }
}
