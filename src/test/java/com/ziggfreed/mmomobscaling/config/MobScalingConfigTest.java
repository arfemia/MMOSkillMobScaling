package com.ziggfreed.mmomobscaling.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.codec.util.RawJsonReader;
import com.ziggfreed.mmomobscaling.MobScalingGate;
import com.ziggfreed.mmomobscaling.asset.MobScalingSettingsAsset;

/**
 * Unit tests for {@link MobScalingConfig} and the {@link MobScalingGate} registration gate.
 *
 * <p>The config is driven entirely by the {@link com.ziggfreed.mmomobscaling.asset.MobScalingSettingsAsset}
 * codec: defaults decode from the jar-bundled {@code Server/MmoMobScaling/Settings/Default.json}
 * (on the test classpath via main resources), and a partial owner file overlays it. There are no
 * Java-baked config values to assert against - these tests verify the CODEC-decoded defaults + the
 * owner-over-default fold + the gate.
 *
 * <p>No test here restates a BALANCE number out of the shipped file. A balance leaf is asserted as a
 * relationship: the fold carries the value the codec read (both sides read the same shipped file, so a
 * retune moves both), a structural invariant the code needs whatever the tuning, or a lower layer's live
 * value captured BEFORE an override is applied. A balancing pass on {@code Default.json} must never need a
 * test edit.
 *
 * <p>The gate is exercised through {@link MobScalingGate} rather than
 * {@code MobScalingPlugin.shouldRegisterSystems}: loading the {@code JavaPlugin}-extending plugin
 * class in a unit JVM fails (its {@code PluginBase} -> {@code MetricsRegistry} static-init chain
 * throws without a running server). {@code MobScalingPlugin} delegates to this same predicate.
 */
class MobScalingConfigTest {

    /** Fresh singleton loaded from the jar defaults only (no owner file). */
    private static MobScalingConfig freshDefaults() {
        MobScalingConfig cfg = MobScalingConfig.getInstance();
        cfg.setConfigPath(null);
        cfg.load();
        return cfg;
    }

    /**
     * The shipped {@code Settings/Default.json} decoded through the REAL codec, the same read production
     * makes: the raw leaves a test compares the folded config against, so no shipped number is retyped.
     */
    @Nonnull
    private static MobScalingSettingsAsset shippedAsset() {
        try (InputStream in = MobScalingConfigTest.class.getResourceAsStream(
                "/Server/MmoMobScaling/Settings/Default.json")) {
            String json = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            return MobScalingSettingsAsset.CODEC.decodeJson(RawJsonReader.fromJsonString(json), new ExtraInfo());
        } catch (Exception e) {
            throw new IllegalStateException("shipped Settings/Default.json missing or undecodable on the test classpath", e);
        }
    }

    /**
     * The fold is FAITHFUL for one leaf: what the config exposes is exactly what the codec read out of the
     * shipped file. A fold that walked the wrong leaf, dropped a nesting level, fell through to the
     * broken-jar fail-safe or silently clamped a shipped value fails here, with no shipped number restated.
     */
    private static void carries(@Nullable Double authored, double folded, @Nonnull String leaf) {
        assertNotNull(authored, leaf + " is authored in the shipped Default.json (an absent leaf falls to the fail-safe)");
        assertEquals(authored, folded, 1e-9, leaf + " folds through unchanged (a mismatch means the fold read the"
                + " wrong leaf, dropped a nesting level, fell to the fail-safe or clamped a shipped value)");
    }

    /**
     * Top-level codec keys that are not settings leaves and are never authored in a body: {@code Tags}, the
     * store's own tagset field {@code AssetBuilderCodec} injects into every asset, and {@code Name}, this
     * schema's optional echo of the asset key (its setter is a no-op and the filename is authoritative).
     */
    private static final Set<String> NOT_BODY_LEAVES = Set.of("Tags", "Name");

    /**
     * Leaves whose ABSENCE is the shipped value rather than a fall-through to a fail-safe: a
     * {@code RaritySpawnChance} in any settings file is laid over the first land's own file, so the shipped
     * Default leaves it out on purpose. {@link #shippedDefaultAuthorsEveryLeaf} asserts that it IS unset there.
     */
    private static final Set<String> OPTIONAL_LEAVES = Set.of("RaritySpawnChance");

    /**
     * Walk every key {@code codec} DECLARES, read it off {@code node} through its conventional {@code get<Key>()},
     * and record the path of each that reads {@code null}, recursing into a nested group through that group's
     * own static {@code CODEC}. The codec is the one schema authority, so asking it (rather than the Java
     * getters) is what keeps an inherited getter the codec never decodes - {@code InspectorHud}'s three
     * location-name leaves - out of the walk, and picks up a leaf added to the schema later without anyone
     * listing it here.
     */
    private static void collectNullLeaves(@Nonnull BuilderCodec<?> codec, @Nonnull Object node,
            @Nonnull String path, @Nonnull List<String> out) throws Exception {
        for (String key : codec.getEntries().keySet()) {
            if (path.isEmpty() && NOT_BODY_LEAVES.contains(key)) {
                continue;
            }
            Object value = node.getClass().getMethod("get" + key).invoke(node);
            String leaf = path + key;
            if (value == null) {
                if (!OPTIONAL_LEAVES.contains(leaf)) {
                    out.add(leaf);
                }
            } else if (value.getClass().getEnclosingClass() == MobScalingSettingsAsset.class) {
                BuilderCodec<?> nested = (BuilderCodec<?>) value.getClass().getField("CODEC").get(null);
                collectNullLeaves(nested, value, leaf + ".", out);
            }
        }
    }

    @AfterEach
    void resetWorlds() {
        WorldSettingsConfig worlds = WorldSettingsConfig.getInstance();
        worlds.setOwnerDir(null);
        worlds.applyPackLayer(Map.of());
    }

    /**
     * Feed the jar-bundled {@code Server/MmoMobScaling/Worlds/*.json} payloads into
     * {@link WorldSettingsConfig}'s pack layer (in production the engine store delivers them on
     * {@code LoadedAssetsEvent}; a unit JVM loads them straight off the test classpath). This
     * exercises the REAL shipped files (flat, self-contained; no shared Parent).
     */
    private static void loadJarWorlds() {
        Map<String, JsonObject> bodies = new LinkedHashMap<>();
        for (String name : List.of("DungeonOfFear_I", "DungeonOfFear_II",
                "DungeonOfFear_III", "KweebecNightmare")) {
            try (InputStream in = MobScalingConfigTest.class.getResourceAsStream(
                    "/Server/MmoMobScaling/Worlds/" + name + ".json")) {
                JsonObject root = JsonParser.parseString(
                        new String(in.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
                bodies.put(name, root.getAsJsonObject("Payload"));
            } catch (Exception e) {
                throw new IllegalStateException("jar world file missing on the test classpath: " + name, e);
            }
        }
        WorldSettingsConfig.getInstance().applyPackLayer(bodies);
    }

    /** Write one OWNER world file (bare body) into {@code <tmp>/worlds/} and refold. */
    private static void ownerWorld(Path tmp, String id, String body) throws Exception {
        Path dir = tmp.resolve("worlds");
        Files.createDirectories(dir);
        Files.writeString(dir.resolve(id + ".json"), body, StandardCharsets.UTF_8);
        WorldSettingsConfig worlds = WorldSettingsConfig.getInstance();
        worlds.setOwnerDir(dir);
        worlds.refold();
    }

    @Test
    void shippedDefaultAuthorsEveryLeaf() throws Exception {
        // One assertion, no magnitudes: the shipped Default.json decodes through the real codec with every
        // leaf present, so nothing the fold reads can fall through to the broken-jar fail-safe.
        List<String> missing = new ArrayList<>();
        MobScalingSettingsAsset shipped = shippedAsset();
        collectNullLeaves(MobScalingSettingsAsset.CODEC, shipped, "", missing);
        assertTrue(missing.isEmpty(), "leaves the shipped Default.json does not author: " + missing);
        // The one deliberate gap: a number here would stand over the first land's own file.
        assertNull(shipped.getRaritySpawnChance(), "the first land's chance is its own file's to say");
    }

    @Test
    void defaultsDecodeFromTheCodecAsset() {
        MobScalingConfig cfg = freshDefaults();
        MobScalingSettingsAsset shipped = shippedAsset();

        assertTrue(cfg.isEnabled(), "Enabled default");
        assertTrue(cfg.specials(), "Specials default");
        assertNull(cfg.getRaritySpawnChance(), "no layer writes the first land's chance");

        // THE FOLD IS FAITHFUL. Every balance leaf is compared against the raw leaf the codec read out of the
        // same shipped file, walked group by group here so the equality also proves the fold walked the
        // NESTING (a flattened or mis-routed leaf reads a sibling's value, or the fail-safe, and fails).
        assertNotNull(shipped.getPace(), "the Pace group is authored");

        carries(shipped.getPace().getHealth(), cfg.pace().health(), "Pace.Health");
        carries(shipped.getPace().getDamage(), cfg.pace().damage(), "Pace.Damage");

        assertTrue(cfg.isZoneHudEnabled(), "ZoneHudEnabled default");
        assertEquals("TOP_LEFT", cfg.getZoneHudPosition(), "ZoneHudPosition default");
        assertEquals(16, cfg.getZoneHudOffsetX(), "ZoneHudOffsetX default");
        assertEquals(90, cfg.getZoneHudOffsetY(), "ZoneHudOffsetY default");
        assertTrue(cfg.isInspectorHudEnabled(), "InspectorHudEnabled default");
        assertEquals("TOP_LEFT", cfg.getInspectorHudPosition(), "InspectorHudPosition default (tucked under the zone HUD)");
        assertEquals(16, cfg.getInspectorHudOffsetX(), "InspectorHudOffsetX default");
        assertEquals(216, cfg.getInspectorHudOffsetY(), "InspectorHudOffsetY default");
        assertEquals(12.0, cfg.getInspectorRangeBlocks(), 1e-9, "InspectorRangeBlocks default");
    }

    @Test
    void gateReflectsEnabledFlag() {
        MobScalingConfig cfg = freshDefaults();
        assertTrue(MobScalingGate.shouldRegisterSystems(cfg), "enabled config should register");
        assertFalse(MobScalingGate.shouldRegisterSystems(null), "null config should not register");
    }

    @Test
    void ownerFileOverlaysOnlyItsKeys(@TempDir Path tmp) throws Exception {
        // Capture the lower layer LIVE before the owner file goes on, so "unset key falls back" is asserted
        // against whatever the asset ships rather than a number retyped here that a retune would invalidate.
        MobScalingConfig cfg = freshDefaults();
        double shippedPaceHealth = cfg.pace().health();

        Path configFile = tmp.resolve("mob-scaling.json");
        // A PARTIAL owner file (PascalCase codec shape): flips Enabled + the first land's chance, leaves everything else default.
        Files.writeString(configFile, "{\n  \"Enabled\": false,\n  \"RaritySpawnChance\": 0.4\n}\n");

        cfg.setConfigPath(configFile);
        cfg.load();

        assertFalse(cfg.isEnabled(), "owner Enabled override applied");
        assertEquals(0.4, cfg.getRaritySpawnChance(), 1e-9, "owner RaritySpawnChance override applied");
        // Unset owner keys fall back to the codec default, NOT a neutral zero.
        assertEquals(shippedPaceHealth, cfg.pace().health(), 1e-9, "unset key falls back to codec default");
        assertFalse(MobScalingGate.shouldRegisterSystems(cfg), "disabled owner config should not register");
    }

    @Test
    void partiallyFilledNestedGroupFoldsPerLeaf(@TempDir Path tmp) throws Exception {
        Path configFile = tmp.resolve("mob-scaling.json");
        // Nested groups may be PARTIALLY filled: only the set LEAF overrides; sibling leaves in the
        // same group keep their codec defaults.
        Files.writeString(configFile, """
                {
                  "Pace": { "Health": 2.5 },
                  "ZoneHud": { "Enabled": false }
                }
                """);

        MobScalingConfig cfg = MobScalingConfig.getInstance();
        // Read the shipped sibling leaves from a defaults-only load FIRST, so every "sibling leaf keeps its
        // default" assertion below compares against whatever the asset actually ships rather than restating
        // the number here. Restating it makes a balance retune look like a test failure, which is exactly
        // what this file must not do.
        cfg.setConfigPath(tmp.resolve("absent.json"));
        cfg.load();
        double shippedPaceDamage = cfg.pace().damage();

        cfg.setConfigPath(configFile);
        cfg.load();

        assertEquals(2.5, cfg.pace().health(), 1e-9, "owner Pace leaf applied");
        assertEquals(shippedPaceDamage, cfg.pace().damage(), 1e-9, "Pace sibling leaf stays default");
        assertFalse(cfg.isZoneHudEnabled(), "owner ZoneHud.Enabled applied");
        assertEquals("TOP_LEFT", cfg.getZoneHudPosition(), "ZoneHud.Position stays default");
        assertTrue(cfg.isInspectorHudEnabled(), "untouched group stays default");
    }

    @Test
    void perWorldHudLeavesOverlayTheGlobalPerLeaf(@TempDir Path tmp) throws Exception {
        // Every HUD leaf is per-world: the authored ones apply, the unauthored ones (InspectorHud.Enabled,
        // the inspector offsets) inherit the global. A blank position falls through too (it is not a corner).
        MobScalingConfig cfg = freshDefaults();
        ownerWorld(tmp, "instance", """
                {
                    "Where": { "Match": ["instance_*"] },
                    "ZoneHud": { "Position": "BOTTOM_RIGHT", "OffsetX": 4, "OffsetY": 8, "ShowLocationName": false,
                                 "BiomeNameKeyPrefix": "" },
                    "InspectorHud": { "Position": "", "RangeBlocks": 20.0, "PortraitEnabled": false }
                }
                """);

        SpawnScalingSettings view = cfg.spawnSettingsFor("instance_7");
        assertEquals("BOTTOM_RIGHT", view.getZoneHudPosition(), "world ZoneHud.Position applied");
        assertEquals(4, view.getZoneHudOffsetX(), "world ZoneHud.OffsetX applied");
        assertEquals(8, view.getZoneHudOffsetY(), "world ZoneHud.OffsetY applied");
        assertFalse(view.isZoneShowLocationName(), "world ZoneHud.ShowLocationName applied");
        assertEquals("", view.getBiomeNameKeyPrefix(), "an authored EMPTY prefix is a value (no biome line), not an absence");
        assertEquals(cfg.isZoneHudEnabled(), view.isZoneHudEnabled(), "unauthored ZoneHud.Enabled inherits the global");
        assertEquals(cfg.getInspectorHudPosition(), view.getInspectorHudPosition(),
                "a blank InspectorHud.Position is not a corner and falls through to the global");
        assertEquals(cfg.getInspectorHudOffsetX(), view.getInspectorHudOffsetX(), "unauthored inspector offset inherits");
        assertEquals(20.0, view.getInspectorRangeBlocks(), 1e-9, "world InspectorHud.RangeBlocks applied");
        assertFalse(view.isInspectorPortraitEnabled(), "world InspectorHud.PortraitEnabled applied");
        assertEquals(cfg.isInspectorHudEnabled(), view.isInspectorHudEnabled(), "unauthored InspectorHud.Enabled inherits");
        assertEquals(cfg.getZoneHudPosition(), cfg.spawnSettingsFor("elsewhere").getZoneHudPosition(),
                "an unmatched world keeps the global corner");
    }

    @Test
    void applyStoreLayerFoldsTheDecodedAssetOverOwner() throws Exception {
        // The async store layer in production is the engine-folded jar Default.json. Capture the jar layer's
        // live values first, decode that same bundled codec asset as the store, and confirm applyStoreLayer
        // yields them (no owner) rather than the fail-safes the store path could fall to.
        MobScalingConfig cfg = freshDefaults();
        double jarPaceHealth = cfg.pace().health();

        MobScalingSettingsAsset store = shippedAsset();
        cfg.setConfigPath(null); // no owner overlay
        cfg.applyStoreLayer(store);

        assertTrue(cfg.isEnabled(), "store-layer Enabled");
        assertEquals(jarPaceHealth, cfg.pace().health(), 1e-9, "store-layer Pace.Health");
    }

    // ---------------------------------------------------------------------
    // The per-world overlay (Worlds/*.json files)
    // ---------------------------------------------------------------------

    @Test
    void shippedDungeonWorldsDecodeToTheirFlatPolicies() {
        MobScalingConfig cfg = freshDefaults();
        loadJarWorlds(); // the jar Worlds/*.json files (flat, self-contained; no shared Parent)

        // Dungeon of Fear I and II simply turn open-world scaling OFF in their instances. The world names
        // are the engine's own instance format, instance-<name>-<uuid>, which the shipped patterns target.
        assertFalse(cfg.spawnSettingsFor("instance-dungeon_of_fear_i-9f3a").isWorldScalingEnabled(),
                "Dungeon of Fear I turns scaling off");
        assertFalse(cfg.spawnSettingsFor("instance-dungeon_of_fear_ii-9f3a").isWorldScalingEnabled(),
                "Dungeon of Fear II turns scaling off");

        // Dungeon of Fear III keeps scaling ON and names the land it counts as.
        SpawnScalingSettings iii = cfg.spawnSettingsFor("instance-dungeon_of_fear_iii-9f3a");
        assertTrue(iii.isWorldScalingEnabled(), "Dungeon of Fear III keeps scaling on");
        assertNotNull(iii.land(), "Dungeon of Fear III is in no land of its own, so its file names one");

        // The Kweebec Nightmare world file is the per-world kill-switch (absorbed from hyMMO WorldRules).
        assertFalse(cfg.spawnSettingsFor("KweebecNightmare_run7").isWorldScalingEnabled(),
                "the Kweebec world file turns scaling off there");

        // A non-dungeon world matches nothing -> the global config itself.
        SpawnScalingSettings overworld = cfg.spawnSettingsFor("world");
        assertNull(overworld.land(), "the overworld keeps each place's own land");
        assertTrue(overworld == cfg, "no-match returns the global config itself (zero-alloc)");
    }

    @Test
    void theDelimitedCoresKeepTheThreeDungeonsApart() {
        MobScalingConfig cfg = freshDefaults();
        loadJarWorlds();
        // Each tier's instance world (instance-<name>-<uuid>) resolves to its OWN entry and to nothing else:
        // the '-' the engine puts after the instance name closes each core, so the _i rule's core is not the
        // start of the _ii rule's core and no rule shadows another. I and II turn scaling off; III keeps it on,
        // so a _iii mis-resolved to the _i or _ii rule would read scaling OFF.
        assertFalse(cfg.spawnSettingsFor("instance-dungeon_of_fear_i-ab12").isWorldScalingEnabled(),
                "the _i instance matches the _i entry (scaling off)");
        assertFalse(cfg.spawnSettingsFor("instance-dungeon_of_fear_ii-ab12").isWorldScalingEnabled(),
                "the _ii instance matches the _ii entry (scaling off)");
        assertTrue(cfg.spawnSettingsFor("instance-dungeon_of_fear_iii-ab12").isWorldScalingEnabled(),
                "the _iii instance matches the _iii entry (scaling ON), not the shorter _i / _ii");
        assertTrue(cfg.spawnSettingsFor("instance-dungeon_of_fear_iii-ab12") != cfg.spawnSettingsFor("instance-dungeon_of_fear_i-ab12"),
                "the three rules resolve to three distinct views");
        assertTrue(cfg.spawnSettingsFor("instance-dungeon_of_fear_iv-ab12") == cfg,
                "a name that only begins like a rule's core matches no rule at all (the global config answers)");
    }

    @Test
    void perWorldFileInheritsUnsetLeavesAndOverridesSetOnes(@TempDir Path tmp) throws Exception {
        MobScalingConfig cfg = freshDefaults();
        // The GLOBAL layer, captured live before the world file goes on: an unset per-world leaf must read
        // exactly this, whatever the asset ships.
        double globalPaceDamage = cfg.pace().damage();
        ownerWorld(tmp, "raid", """
                {
                    "Where": { "Match": ["raid_*"] },
                    "Enabled": true,
                    "Land": "Fixture_Land",
                    "SpecialChance": 0.5,
                    "Pace": { "Health": 3.0 },
                    "Pool": { "Rarities": { "Deny": ["legendary"] },
                              "Variants": { "ChanceMultiplier": 2.0 },
                              "Affixes": { "ExtraSlots": 1 } }
                }
                """);

        SpawnScalingSettings raid = cfg.spawnSettingsFor("raid_alpha");
        assertEquals("Fixture_Land", raid.land(), "world Land applied");
        assertEquals(0.5, raid.specialChance(), 1e-9, "world SpecialChance applied");
        assertNull(raid.tiers(), "unset Tiers leaves the land's");
        assertEquals(cfg.specials(), raid.specials(), "unset Specials inherits the global");
        assertTrue(raid.isWorldScalingEnabled(), "world Enabled=true keeps scaling on");
        // The per-world Pool gates + dials (1.0.2).
        assertFalse(raid.isRarityAllowed("Legendary"), "denied rarity is gated out (case-insensitive)");
        assertTrue(raid.isRarityAllowed("rare"), "an unlisted rarity still rolls (deny-list only)");
        assertEquals(2.0, raid.getVariantChanceMultiplier(), 1e-9, "world variant chance multiplier");
        assertEquals(1, raid.getExtraAffixSlots(), "world extra affix slots");
        assertEquals(3.0, raid.pace().health(), 1e-9, "the world's own Pace.Health");
        assertEquals(globalPaceDamage, raid.pace().damage(), 1e-9, "the inherited Pace.Damage");
        // A non-matching world is untouched (global: allow-all pool, neutral dials).
        assertTrue(cfg.spawnSettingsFor("world") == cfg, "non-match returns the global config");
        assertTrue(cfg.isRarityAllowed("legendary"), "the global view has no pool gate");
    }

    @Test
    void ownerWorldFileReplacesTheShippedFileByIdAndAddsNewOnes(@TempDir Path tmp) throws Exception {
        MobScalingConfig cfg = freshDefaults();
        loadJarWorlds();
        // The owner ADDS a new world file AND replaces one shipped dungeon file BY ID (the owner file
        // stem matches the jar file stem case-insensitively; layering is id-replace, not per-leaf merge).
        Path dir = tmp.resolve("worlds");
        Files.createDirectories(dir);
        Files.writeString(dir.resolve("myworld.json"),
                "{ \"Where\": { \"Match\": [\"myworld_*\"] }, \"SpecialChance\": 0.77 }");
        Files.writeString(dir.resolve("dungeonoffear_iii.json"),
                "{ \"Where\": { \"Match\": [\"instance-dungeon_of_fear_iii*\"] }, \"SpecialChance\": 0.77 }");
        WorldSettingsConfig worlds = WorldSettingsConfig.getInstance();
        worlds.setOwnerDir(dir);
        worlds.refold();

        // Owner's new world takes effect.
        assertEquals(0.77, cfg.spawnSettingsFor("myworld_1").specialChance(), 1e-9, "owner's new world file applies");
        // The shipped dungeon files NOT touched by the owner still resolve.
        assertFalse(cfg.spawnSettingsFor("instance-dungeon_of_fear_i-9f3a").isWorldScalingEnabled(),
                "shipped _i file survives an owner adding other files (still scaling-off)");
        // Owner's same-id file REPLACES the shipped _iii wholesale: its own chance stands there, and the
        // shipped file's Land is GONE because the owner body does not carry it.
        assertEquals(0.77, cfg.spawnSettingsFor("instance-dungeon_of_fear_iii").specialChance(), 1e-9,
                "owner same-id file beats the shipped _iii file");
        assertNull(cfg.spawnSettingsFor("instance-dungeon_of_fear_iii").land(),
                "the replace is WHOLESALE: the shipped file's Land does not leak into the owner body");
    }

    @Test
    void legacyInlineWorldOverridesMigrateToOwnerWorldFiles(@TempDir Path tmp) throws Exception {
        MobScalingConfig cfg = freshDefaults();

        // A SHIPPED-1.0.1 owner file: an inline WorldOverrides array.
        Path configFile = tmp.resolve("mob-scaling.json");
        Files.writeString(configFile, """
                { "Intensity": 2.0, "WorldOverrides": [
                    { "Match": "arena_*", "Intensity": 3.0, "RaritySpawnChance": 0.77 }
                ] }
                """);
        cfg.setConfigPath(configFile);
        cfg.load();
        WorldSettingsConfig worlds = WorldSettingsConfig.getInstance();
        worlds.setOwnerDir(tmp.resolve("worlds"));
        assertTrue(worlds.migrateLegacyOwnerOverrides(configFile), "a legacy array triggers the migration");
        worlds.refold();
        cfg.refreshFromDisk();

        // The entry became its own file with the 1.0.2 schema.
        assertTrue(Files.exists(tmp.resolve("worlds").resolve("arena.json")),
                "the sanitized match (wildcard + trailing separators dropped) becomes the file stem");
        SpawnScalingSettings arena = cfg.spawnSettingsFor("arena_1");
        assertEquals(0.77, arena.specialChance(), 1e-9, "the migrated entry's leaves apply in its world");
        // The owner file keeps its other keys but the array is stripped; a second boot is a no-op.
        String body = Files.readString(configFile, StandardCharsets.UTF_8);
        assertTrue(body.contains("\"Intensity\": 2.0"), "sibling owner keys survive the strip: " + body);
        assertFalse(body.contains("WorldOverrides"), "the legacy array is stripped: " + body);
        assertFalse(worlds.migrateLegacyOwnerOverrides(configFile), "idempotent: nothing left to migrate");
    }


    @Test
    void firstRunScaffoldsTheOwnerFileAndSchemaReferenceWithoutClobberingEdits(@TempDir Path tmp)
            throws Exception {
        // Structure only (does the scaffold exist, is it idempotent) - never any shipped default VALUE.
        Path owner = tmp.resolve("MmoMobScaling").resolve("mob-scaling.json");
        Path reference = owner.getParent().resolve("_reference").resolve("defaults-mob-scaling.json");
        MobScalingConfig cfg = MobScalingConfig.getInstance();
        try {
            cfg.setConfigPath(owner);
            cfg.load();

            assertTrue(Files.exists(owner), "first run seeds the owner override file");
            assertTrue(Files.exists(reference), "and writes the full schema beside it for copy-paste");

            // A hand-edited owner file must survive a second boot AND take effect.
            String edited = "{ \"Pace\": { \"Health\": 3.0 } }";
            Files.writeString(owner, edited, StandardCharsets.UTF_8);
            cfg.load();
            assertEquals(edited, Files.readString(owner, StandardCharsets.UTF_8),
                    "the scaffold never clobbers an existing owner file");
            assertEquals(3.0, cfg.pace().health(), 1e-9, "the hand-edited override folds over the defaults");
        } finally {
            cfg.setConfigPath(null);
            cfg.load();
        }
    }
}
