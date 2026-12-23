package com.ziggfreed.mmomobscaling.pages;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.LinkedHashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.codec.util.RawJsonReader;
import com.ziggfreed.mmomobscaling.asset.WorldSettings;

/**
 * The per-world form's round trip for a TEXT leaf whose empty string is a value: a world file that
 * deliberately authors an empty biome name-key prefix keeps it across a Save, while a blank
 * field over an authored NON-empty prefix (or over nothing) still means inherit.
 */
class WorldFormLeavesTest {

    private static WorldSettings authored(String json) throws Exception {
        return WorldSettings.CODEC.decodeJson(RawJsonReader.fromJsonString(json), new ExtraInfo());
    }

    /** What {@code SettingsForm.collectLeaves(true)} hands over for the prefix field left blank. */
    private static Map<String, Object> blankPrefix() {
        Map<String, Object> leaves = new LinkedHashMap<>();
        leaves.put(WorldFormLeaves.BIOME_PREFIX_LEAF, null);
        leaves.put("SpecialChance", 0.45);
        return leaves;
    }

    @Test
    void anAuthoredEmptyPrefixSurvivesASaveWithTheFieldLeftBlank() throws Exception {
        WorldSettings file = authored("{ \"Where\": { \"Match\": [\"a_*\"] },"
                + " \"ZoneHud\": { \"BiomeNameKeyPrefix\": \"\" } }");
        Map<String, Object> leaves = blankPrefix();
        WorldFormLeaves.keepAuthoredEmptyText(leaves, file);
        assertEquals("", leaves.get(WorldFormLeaves.BIOME_PREFIX_LEAF),
                "the authored empty prefix is written back as the empty string, not removed");
        assertEquals(0.45, leaves.get("SpecialChance"), "every other leaf is untouched");

        Map<String, Object> overWords = blankPrefix();
        WorldFormLeaves.keepAuthoredEmptyText(overWords,
                authored("{ \"ZoneHud\": { \"BiomeNameKeyPrefix\": \"my.biome.\" } }"));
        assertTrue(overWords.containsKey(WorldFormLeaves.BIOME_PREFIX_LEAF));
        assertNull(overWords.get(WorldFormLeaves.BIOME_PREFIX_LEAF),
                "a blank over an authored NON-empty prefix still means inherit (the leaf is removed)");
    }

    @Test
    void aTypedPrefixIsNeverOverridden() throws Exception {
        WorldSettings file = authored("{ \"ZoneHud\": { \"BiomeNameKeyPrefix\": \"\" } }");
        Map<String, Object> leaves = new LinkedHashMap<>();
        leaves.put(WorldFormLeaves.BIOME_PREFIX_LEAF, "my.biome.");
        WorldFormLeaves.keepAuthoredEmptyText(leaves, file);
        assertEquals("my.biome.", leaves.get(WorldFormLeaves.BIOME_PREFIX_LEAF),
                "a value the admin typed wins over the file");
    }

    @Test
    void nothingAuthoredMeansBlankStaysInherit() throws Exception {
        Map<String, Object> fresh = blankPrefix();
        WorldFormLeaves.keepAuthoredEmptyText(fresh, null);
        assertNull(fresh.get(WorldFormLeaves.BIOME_PREFIX_LEAF), "a brand-new file has nothing to keep");

        WorldSettings noHud = authored("{ \"Where\": { \"Match\": [\"b_*\"] }, \"SpecialChance\": 0.3 }");
        Map<String, Object> leaves = blankPrefix();
        WorldFormLeaves.keepAuthoredEmptyText(leaves, noHud);
        assertNull(leaves.get(WorldFormLeaves.BIOME_PREFIX_LEAF), "no ZoneHud group authored: inherit");
    }

    @Test
    void aFieldTheFormDidNotCollectIsNotInvented() throws Exception {
        WorldSettings file = authored("{ \"ZoneHud\": { \"BiomeNameKeyPrefix\": \"\" } }");
        Map<String, Object> leaves = new LinkedHashMap<>();
        leaves.put("SpecialChance", 1.0);
        WorldFormLeaves.keepAuthoredEmptyText(leaves, file);
        assertFalse(leaves.containsKey(WorldFormLeaves.BIOME_PREFIX_LEAF),
                "only a leaf the form collected as blank is reconciled");
    }
}
