package com.ziggfreed.mmomobscaling.config;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.hypixel.hytale.assetstore.AssetExtraInfo;
import com.hypixel.hytale.assetstore.map.DefaultAssetMap;
import com.hypixel.hytale.codec.util.RawJsonReader;
import com.ziggfreed.common.asset.AssetMergeAdapter;
import com.ziggfreed.common.factor.ModGates;
import com.ziggfreed.common.progress.gate.GateSpec;
import com.ziggfreed.mmomobscaling.affix.Affix;
import com.ziggfreed.mmomobscaling.asset.AffixAsset;

/**
 * An affix whose mod is missing is not there, whether its own file or the owner's entry asks for the mod, and an owner's
 * entry over a refused one never comes back as an affix of its own: both fail silently, as an affix that does nothing.
 * Folded through the engine's own map, as the load handler does, so the gate itself is asked.
 */
class AffixModGateTest {

    private static final String MOD = "Example:Magic";
    private static final String GATE = "\"Requires\": { \"Factors\": [ { \"Factor\": \"hytale:mod_installed\","
            + " \"Param\": \"" + MOD + "\", \"Min\": 1 } ] }";

    /** Every mod-gate line logged, in order. */
    private final List<String> lines = new ArrayList<>();

    private Path configPath;
    private Map<String, AffixAsset> packLayer;
    private Map<String, AffixAsset> ownerLayer;

    @BeforeEach
    void keepWhatIsThere() {
        configPath = MobScalingConfig.getInstance().getConfigPath();
        packLayer = AffixAssetConfig.getInstance().packLayer();
        ownerLayer = AffixAssetConfig.getInstance().ownerLayer();
        ModGates.reportIntoForTests(lines::add);
    }

    @AfterEach
    void putItBack() {
        ModGates.useProbeForTests(null);
        ModGates.reportIntoForTests(null);
        MobScalingConfig.getInstance().setConfigPath(configPath);
        AffixAssetConfig.getInstance().mergePackLayer(packLayer);
        AffixAssetConfig.getInstance().mergeOwnerLayer(ownerLayer);
        AffixOwnerLayer.refold();
    }

    /** The engine map with its pack-loading door opened for a test. */
    private static final class PackMap extends DefaultAssetMap<String, AffixAsset> {

        PackMap load(String id, String json) throws IOException {
            putAll("Example:Pack", AffixAsset.CODEC, Map.of(id, decode(id, json)),
                    Map.of(id, Path.of("Example", id + ".json")), Map.of(id, Set.of()));
            return this;
        }
    }

    private static AffixAsset decode(String id, String json) throws IOException {
        return AffixAsset.CODEC.decodeAndInheritJsonAsset(RawJsonReader.fromJsonString(json), null,
                new AssetExtraInfo<>(new AssetExtraInfo.Data(AffixAsset.class, id, null)));
    }

    /** The load handler's fold, on a server where the mod is there or not. */
    private void loadWith(boolean installed) throws IOException {
        lines.clear();
        ModGates.useProbeForTests(param -> MOD.equals(param) ? (installed ? 1.0 : 0.0) : null);
        PackMap files = new PackMap()
                .load("Fixture_Gated", "{ " + GATE + ", \"EffectId\": \"Fixture_Effect\", \"Roll\": { \"Weight\": 2 } }")
                .load("Fixture_Open", "{ \"EffectId\": \"Fixture_Effect\" }");
        AffixOwnerLayer.mergePackLayer(AssetMergeAdapter.gate(AffixAssetConfig.MOD_GATE_STORE, files,
                affix -> GateSpec.missingMod(affix.requires())));
    }

    @Test
    void anAffixWhoseModIsMissingIsNotThereAndTheOwnersEntryWaitsForIt(@TempDir Path dir) throws IOException {
        MobScalingConfig.getInstance().setConfigPath(dir.resolve("mob-scaling.json"));
        Path file = dir.resolve(AffixOwnerLayer.FILE);
        Files.writeString(file, "{ \"Fixture_Gated\": { \"Roll\": { \"Weight\": 5 } }, \"Fixture_Open\": { " + GATE + " } }",
                StandardCharsets.UTF_8);
        byte[] written = Files.readAllBytes(file);

        loadWith(false);

        assertNull(AffixConfig.getInstance().resolve("Fixture_Gated"), "the owner's entry goes with the refused file");
        assertNull(AffixAssetConfig.getInstance().resolve("Fixture_Gated"), "and has no row on the form");
        assertNull(AffixConfig.getInstance().resolve("Fixture_Open"), "the owner's own Requires takes its affix out");
        assertNotNull(AffixAssetConfig.getInstance().resolve("Fixture_Open"), "which keeps its row on the form");
        String dropped = "[zc] mod gate: Affixes dropped 1 %s gated on a missing mod (" + MOD + ")";
        assertEquals(List.of(dropped.replace("%s", "pack file(s)"), dropped.replace("%s", "owner override(s)"),
                dropped.replace("%s", "owner override(s)")), lines, "the refused file, its entry, and the owner's own gate");
        assertArrayEquals(written, Files.readAllBytes(file), "the owner's file is left as it is");

        loadWith(true);

        Affix gated = AffixConfig.getInstance().resolve("Fixture_Gated");
        assertNotNull(gated, "with the mod the affix is there");
        assertEquals(5, gated.spawnWeight(), 1e-9, "the owner's leaf applies");
        assertEquals("Fixture_Effect", gated.effectId(), "and the pack's other leaves stay");
        assertNotNull(AffixConfig.getInstance().resolve("Fixture_Open"), "and so is the one the owner gated");
        assertTrue(lines.isEmpty(), "nothing dropped says nothing: " + lines);
    }

    @Test
    void aRequiresHoldingAnythingButPlainModConditionsIsNamedOnce() throws IOException {
        AffixAsset plain = decode("Plain", "{ " + GATE + " }");
        AffixAsset permission = decode("Permission", "{ \"Requires\": { \"Permission\": \"example.magic\" } }");
        AffixAsset noMin = decode("No_Min", "{ \"Requires\": { \"Factors\": [ { \"Factor\": \"hytale:mod_installed\","
                + " \"Param\": \"" + MOD + "\" } ] } }");

        assertEquals(List.of(), ScalingContentValidator.validateAffixGates(Map.of("affix 'Plain'", plain)));
        List<String> asked = ScalingContentValidator.validateAffixGates(Map.of("affix 'Permission'", permission));
        assertEquals(1, asked.size(), asked.toString());
        assertTrue(asked.get(0).startsWith("affix 'Permission': Requires holds Permission,"), asked.toString());
        List<String> unbounded = ScalingContentValidator.validateAffixGates(Map.of("affix 'No_Min'", noMin));
        assertEquals(1, unbounded.size(), unbounded.toString());
        assertTrue(unbounded.get(0).contains("Factors[0] (hytale:mod_installed)"), unbounded.toString());
    }
}
