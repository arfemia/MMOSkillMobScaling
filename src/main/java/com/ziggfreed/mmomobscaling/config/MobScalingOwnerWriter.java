package com.ziggfreed.mmomobscaling.config;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.ziggfreed.common.util.JsonOverrideWriter;
import com.ziggfreed.mmomobscaling.world.LandTable;

/**
 * The mob-scaling WRITE-BACK policy layer: the ONE path both the admin UI and the {@code /mobscaling}
 * command persist a knob through. Maps each setting to its PascalCase codec path in the owner file
 * ({@code mods/MmoMobScaling/mob-scaling.json}), delegates the actual write to the generic
 * {@link JsonOverrideWriter} (a partial-override write preserving other keys + {@code $Comment}),
 * then reconciles the in-memory config via {@link MobScalingConfig#refreshFromDisk()} so the change
 * applies LIVE without a restart. Per-WORLD settings (1.0.2) write to their OWN files under
 * {@code mods/MmoMobScaling/worlds/<id>.json} (bare {@code WorldSettings} bodies; delete re-exposes
 * the jar/pack file underneath), reconciled via {@link WorldSettingsConfig#refold()}, and a land's numbers to
 * {@code mods/MmoMobScaling/lands/<land>.json} ({@link #saveLand}), reconciled via {@link LandOwnerLayer#refold()}.
 * Every method is a no-op returning {@code false} when no owner path is set (defaults-only / unit contexts).
 *
 * <p><b>Type fidelity is enforced HERE</b> (an {@code int} offset autoboxes to {@link Integer} for the
 * {@code Codec.INTEGER} leaves, a {@code double} to {@link Double} for {@code Codec.DOUBLE}), so a
 * persisted value re-decodes through {@code MobScalingSettingsAsset.CODEC} unchanged.
 */
public final class MobScalingOwnerWriter {

    // Top-level leaves.
    private static final String ENABLED = "Enabled";
    private static final String ACTIVE_PRESET = "ActivePreset";
    private static final String PACE_HEALTH = "Pace.Health";
    private static final String PACE_DAMAGE = "Pace.Damage";
    // ZoneHud group.
    private static final String ZONE_ENABLED = "ZoneHud.Enabled";
    private static final String ZONE_POSITION = "ZoneHud.Position";
    private static final String ZONE_OFFSET_X = "ZoneHud.OffsetX";
    private static final String ZONE_OFFSET_Y = "ZoneHud.OffsetY";
    private static final String ZONE_SHOW_LOCATION = "ZoneHud.ShowLocationName";
    // InspectorHud group.
    private static final String INSPECTOR_ENABLED = "InspectorHud.Enabled";
    private static final String INSPECTOR_POSITION = "InspectorHud.Position";
    private static final String INSPECTOR_OFFSET_X = "InspectorHud.OffsetX";
    private static final String INSPECTOR_OFFSET_Y = "InspectorHud.OffsetY";
    private static final String INSPECTOR_PORTRAIT = "InspectorHud.PortraitEnabled";
    // The per-world body's three selector leaves (the page assembles world-file leaves with them).
    // Each is a LIST leaf inside the shared Where group, so a page hands over a list (a CSV field
    // collects one) - a bare string would decode as the wrong type and quietly cost the rule.
    public static final String WHERE_MATCH = "Where.Match";
    public static final String WHERE_GAMEPLAY_CONFIG = "Where.GameplayConfig";
    public static final String WHERE_EXCLUDE_MATCH = "Where.ExcludeMatch";

    private MobScalingOwnerWriter() {
    }

    @Nullable
    private static Path path() {
        return MobScalingConfig.getInstance().getConfigPath();
    }

    private static void refold() {
        MobScalingConfig.getInstance().refreshFromDisk();
    }

    // ---------------------------------------------------------------------
    // Generic leaf writes (the page uses these for the bulk of its knobs)
    // ---------------------------------------------------------------------

    /** Write one dotted-PascalCase leaf (a null value REMOVES it) then refold; false if no path / write fails. */
    public static boolean saveLeaf(@Nonnull String dottedPath, @Nullable Object value) {
        Path p = path();
        if (p == null || !JsonOverrideWriter.setLeaf(p, dottedPath, value)) {
            return false;
        }
        refold();
        return true;
    }

    /** Write several dotted-PascalCase leaves in ONE file write, then refold. */
    public static boolean saveLeaves(@Nonnull Map<String, Object> leaves) {
        Path p = path();
        if (p == null || !JsonOverrideWriter.setLeaves(p, leaves)) {
            return false;
        }
        refold();
        return true;
    }

    // ---------------------------------------------------------------------
    // Typed global wrappers
    // ---------------------------------------------------------------------

    public static boolean saveEnabled(boolean v) { return saveLeaf(ENABLED, v); }

    /**
     * Persist the active preset and take the owner's own {@code Pace} numbers out in the same write: the owner's file
     * wins over a preset, and a preset is a pace, so with them in place picking one would change nothing.
     */
    public static boolean saveActivePreset(@Nonnull String name) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put(ACTIVE_PRESET, name);
        m.put(PACE_HEALTH, null);
        m.put(PACE_DAMAGE, null);
        return saveLeaves(m);
    }

    // ---------------------------------------------------------------------
    // Typed ZoneHud wrappers
    // ---------------------------------------------------------------------

    /**
     * Persist the zone card's one switch. The card shows only while {@code ZoneHud.ShowLocationName} is true too, so
     * turning it on writes both; turning it off writes {@code ZoneHud.Enabled} alone.
     */
    public static boolean saveZoneHudEnabled(boolean v) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put(ZONE_ENABLED, v);
        if (v) {
            m.put(ZONE_SHOW_LOCATION, true);
        }
        return saveLeaves(m);
    }

    /** Persist the zone HUD position preset + pixel offsets (offsets as INTEGER leaves) in one write. */
    public static boolean saveZoneHudPosition(@Nonnull String preset, int x, int y) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put(ZONE_POSITION, preset);
        m.put(ZONE_OFFSET_X, x); // int -> Integer (Codec.INTEGER)
        m.put(ZONE_OFFSET_Y, y);
        return saveLeaves(m);
    }

    // ---------------------------------------------------------------------
    // Typed InspectorHud wrappers
    // ---------------------------------------------------------------------

    public static boolean saveInspectorHudEnabled(boolean v) { return saveLeaf(INSPECTOR_ENABLED, v); }
    public static boolean saveInspectorPortraitEnabled(boolean v) { return saveLeaf(INSPECTOR_PORTRAIT, v); }

    /** Persist the inspector HUD position preset + pixel offsets (offsets as INTEGER leaves) in one write. */
    public static boolean saveInspectorHudPosition(@Nonnull String preset, int x, int y) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put(INSPECTOR_POSITION, preset);
        m.put(INSPECTOR_OFFSET_X, x);
        m.put(INSPECTOR_OFFSET_Y, y);
        return saveLeaves(m);
    }

    // ---------------------------------------------------------------------
    // Per-world Worlds files (1.0.2: one owner file per world rule)
    // ---------------------------------------------------------------------

    /**
     * Write dotted-PascalCase leaves into the OWNER world file {@code worlds/<id>.json} (a bare
     * {@code WorldSettings} body; siblings preserved, a null value removes a leaf), then refold the
     * worlds pool so the change applies live. Editing an EXISTING owner file is a plain partial leaf
     * merge (unchanged). The FIRST time a save overrides a jar/pack-shipped (or otherwise unowned)
     * world - the owner file does not exist yet - the new file is SEEDED from the shipped body's
     * AUTHORED raw JSON ({@link WorldSettingsConfig#authoredRawJsonById}: its {@code Parent},
     * {@code $Comment}, and every leaf, exposed by the admin UI or not) before the caller's leaves
     * merge on top. Without this seed step, a fresh owner file would carry ONLY the leaves the caller
     * passed (the admin UI's ~40 exposed knobs), silently dropping anything unexposed the shipped body
     * authored (per-world HUD position/offsets/range/prefixes, a
     * {@code $Comment}, ...) - an owner file otherwise replaces the shipped body wholesale by id
     * (layering is id-replace, inheritance is {@code Parent}'s job). A leaf the caller sets to
     * {@code null} still removes that leaf from the seeded copy, exactly as it would from an existing
     * file. An existing file that still spells a leaf the old way ({@link WorldSettingsConfig#respell}) is written
     * with the current one first, so the save never leaves both. In a file with a {@code Payload} wrapper the leaves go
     * inside it, where the fold reads them, as {@link #saveLand}'s do; a seeded file has none.
     *
     * @return false, with nothing written, when no owner folder is set or the file there does not load; false too when a
     *         write fails
     */
    public static boolean saveWorldFile(@Nonnull String id, @Nonnull Map<String, Object> leaves) {
        WorldSettingsConfig worlds = WorldSettingsConfig.getInstance();
        Path file = worlds.ownerFileFor(id);
        if (file == null) {
            return false;
        }
        String prefix = "";
        if (!Files.exists(file)) {
            JsonObject seed = worlds.authoredRawJsonById(id);
            if (seed != null && !WorldSettingsConfig.writeWorldFile(file, seed)) {
                return false;
            }
        } else {
            OwnerFiles.Body body = WorldSettingsConfig.readBody(id, file);
            if (body == null || !WorldSettingsConfig.respellFile(file)) {
                return false;
            }
            prefix = body.prefix();
        }
        Map<String, Object> placed = new LinkedHashMap<>();
        for (Map.Entry<String, Object> leaf : leaves.entrySet()) {
            placed.put(prefix + leaf.getKey(), leaf.getValue());
        }
        if (!JsonOverrideWriter.setLeaves(file, placed)) {
            return false;
        }
        worlds.refold();
        return true;
    }

    /** Delete the OWNER world file for {@code id} (a jar/pack file with the same id re-folds as shipped). */
    public static boolean deleteWorldFile(@Nonnull String id) {
        WorldSettingsConfig worlds = WorldSettingsConfig.getInstance();
        Path file = worlds.ownerFileFor(id);
        if (file == null) {
            return false;
        }
        try {
            boolean removed = Files.deleteIfExists(file);
            if (removed) {
                worlds.refold();
            }
            return removed;
        } catch (Exception e) {
            return false;
        }
    }

    /** Whether the OWNER dir holds a file for {@code id}: after a {@link #deleteWorldFile} that failed, it still applies. */
    public static boolean hasWorldFile(@Nonnull String id) {
        Path file = WorldSettingsConfig.getInstance().ownerFileFor(id);
        return file != null && Files.exists(file);
    }

    /** The lower-cased world ids the OWNER dir authors (the admin page's override-vs-shipped badge). */
    @Nonnull
    public static Set<String> ownerAuthoredIds() {
        return WorldSettingsConfig.getInstance().ownerAuthoredIds();
    }

    // ---------------------------------------------------------------------
    // Land files (one owner file per land)
    // ---------------------------------------------------------------------

    private static final String LAND_CHANCE = "SpecialChance";
    private static final String LAND_TIERS = "Tiers";

    /**
     * Write what the admin page holds for one land into the owner's file for it ({@code lands/<land>.json}, or the file
     * there already however it is spelled), then refold the lands so the next monster rolled follows it. In a file with
     * a {@code Payload} wrapper the leaves go inside it, where the layer reads them.
     *
     * <p>Only a group the admin changed is written: the page holds the file as it was last loaded, so the other group may
     * have been edited by hand, or from another page, since.
     *
     * <p>A written {@code Tiers} replaces the map under it whole, so it is all or nothing: every share blank takes the
     * leaf out, and one typed writes every share, a blank one as the number the land has beneath this file. A tier the
     * file already names keeps the file's spelling, and an entry for a tier not in {@code shares} stays while the map
     * does.
     *
     * @param writeChance false leaves {@code SpecialChance} as the file has it
     * @param chance      the chance a monster is special; null takes the leaf out
     * @param shares      every tier the page shows for the land, by id, null where its field is blank; empty leaves
     *                    {@code Tiers} as the file has it
     * @return false, with nothing written, when no owner folder is set, the file does not load, or the write fails
     */
    public static boolean saveLand(@Nonnull String land, boolean writeChance, @Nullable Double chance,
            @Nonnull Map<String, Double> shares) {
        LandOwnerLayer lands = LandOwnerLayer.getInstance();
        Path file = lands.ownerFileFor(land);
        OwnerFiles.Body body = file == null ? null : LandOwnerLayer.readBody(land, file);
        if (body == null) {
            return false;
        }
        Map<String, Object> leaves = new LinkedHashMap<>();
        if (writeChance) {
            leaves.put(body.prefix() + LAND_CHANCE, chance);
        }
        if (!shares.isEmpty()) {
            leaves.put(body.prefix() + LAND_TIERS, wholeTiers(body.json().get(LAND_TIERS), shares,
                    LandConfig.getInstance().beneathOwner(land)));
        }
        if (!JsonOverrideWriter.setLeaves(file, leaves)) {
            return false;
        }
        lands.refold();
        return true;
    }

    /** Every share of {@code shares} under the key {@code written} has for it; null when none is typed. */
    @Nullable
    private static Map<String, Double> wholeTiers(@Nullable JsonElement written, @Nonnull Map<String, Double> shares,
            @Nonnull LandTable beneath) {
        if (shares.values().stream().allMatch(Objects::isNull)) {
            return null;
        }
        Set<String> spelled = written != null && written.isJsonObject() ? written.getAsJsonObject().keySet() : Set.of();
        Map<String, Double> whole = new LinkedHashMap<>();
        shares.forEach((tier, typed) -> {
            double share = typed == null ? beneath.shareOf(tier) : typed;
            List<String> keys = spelled.stream().filter(key -> LandTable.key(key).equals(LandTable.key(tier))).toList();
            (keys.isEmpty() ? List.of(tier) : keys).forEach(key -> whole.put(key, share));
        });
        return whole;
    }
}
