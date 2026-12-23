package com.ziggfreed.mmomobscaling.config;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.hypixel.hytale.assetstore.AssetPack;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.asset.AssetModule;

/**
 * Names, at boot, every retired setting in {@link #TABLE} that a server owner's file or a content pack still
 * carries: one WARNING per retired leaf per file, with the value found and what replaces it. It REWRITES
 * NOTHING. A codec skips a key it does not declare, so such a file loads and only the dead key does nothing.
 *
 * <p><b>{@link #TABLE} is the whole vocabulary.</b> A change that stops reading a leaf adds one row (which kinds
 * of file carried it, its path, what replaces it) and nothing else here; {@link Kind} says where each kind of
 * file lives, in the owner's folder and under a pack.
 *
 * <p>Runs from the boot audit ({@code MobScalingAssetRegistrar.runBootAudit}), outside the zero-cost gate, and
 * reads every file raw off the owner's folder and each loaded pack's root, so it needs no store and reports the
 * same whether the mod is on or off. A pack's world file an owner file of the same id replaces is not named,
 * since nothing reads it. It repeats at every boot until the key is gone.
 */
public final class RetiredLeavesReport {

    /**
     * One kind of settings file.
     *
     * <p>{@code store} is its folder under a pack's {@code Server/MmoMobScaling/}. In the owner's folder a kind is a
     * single settings body ({@code ownerBody}), a folder of one body per id ({@code ownerFolder}), a file mapping an
     * id to its body ({@code ownerKeyed}), or both of the last two. {@link #DIFFICULTY} is a kind nothing else reads:
     * its files gave a zone or a biome a floor, and an owner's folder or a pack may still hold some.
     */
    enum Kind {
        SETTINGS("Settings", "mob-scaling.json", null, null),
        WORLD("Worlds", null, "worlds", null),
        DIFFICULTY("Difficulty", null, "difficulty", null),
        RARITY("Rarities", null, null, RarityOwnerLayer.FILE),
        VARIANT("Variants", null, null, VariantOwnerLayer.FILE),
        AFFIX("Affixes", null, null, AffixOwnerLayer.FILE),
        CASTER("CasterRosters", null, "casters", CasterOwnerLayer.FORM_FILE);

        @Nonnull final String store;
        @Nullable final String ownerBody;
        @Nullable final String ownerFolder;
        @Nullable final String ownerKeyed;

        Kind(@Nonnull String store, @Nullable String ownerBody, @Nullable String ownerFolder,
                @Nullable String ownerKeyed) {
            this.store = store;
            this.ownerBody = ownerBody;
            this.ownerFolder = ownerFolder;
            this.ownerKeyed = ownerKeyed;
        }
    }

    /**
     * One retired setting.
     *
     * @param kinds       the kinds of file that carried it
     * @param path        its dotted path in a body, a leaf or a whole group; a segment ending in {@code []} is a list,
     *                    looked at entry by entry ({@code Abilities[].Weight})
     * @param replacement what to author instead, or null when nothing replaces it
     */
    record Row(@Nonnull Set<Kind> kinds, @Nonnull String path, @Nullable String replacement) {
    }

    private static final Set<Kind> SETTINGS_AND_WORLDS = EnumSet.of(Kind.SETTINGS, Kind.WORLD);

    /** Follows a replacement in another unit: a curve's number means nothing to a flat multiplier. */
    private static final String BY_HAND = " (set it by hand, since no number carries over)";
    private static final String PACE_HEALTH = "Pace.Health" + BY_HAND;
    private static final String PACE_DAMAGE = "Pace.Damage" + BY_HAND;

    /** What a floor did is in two places now: how strong a mob is, and which special ones appear. */
    private static final String FLOOR = "Pace for strength, and for special monsters a world file's Land or a lands"
            + " file's SpecialChance and Tiers";
    private static final String LAND_TIERS = "Tiers in each lands file";

    /** The retired settings the boot report names. */
    static final List<Row> TABLE = List.of(
            new Row(SETTINGS_AND_WORLDS, "Intensity", "Pace.Health and Pace.Damage" + BY_HAND),
            // A place has no difficulty number: its land says which special monsters appear there.
            new Row(SETTINGS_AND_WORLDS, "Difficulty.Floor", FLOOR),
            new Row(SETTINGS_AND_WORLDS, "Difficulty.MinCap", null),
            new Row(SETTINGS_AND_WORLDS, "Difficulty.MaxCap", null),
            new Row(SETTINGS_AND_WORLDS, "Difficulty.DistanceEscalation.Enabled", null),
            new Row(SETTINGS_AND_WORLDS, "Difficulty.DistanceEscalation.Origin.X", null),
            new Row(SETTINGS_AND_WORLDS, "Difficulty.DistanceEscalation.Origin.Z", null),
            new Row(SETTINGS_AND_WORLDS, "Difficulty.DistanceEscalation.StartDistanceBlocks", null),
            new Row(SETTINGS_AND_WORLDS, "Difficulty.DistanceEscalation.BlocksPerPoint", null),
            new Row(SETTINGS_AND_WORLDS, "Difficulty.DistanceEscalation.MaxBonus", null),
            new Row(SETTINGS_AND_WORLDS, "Difficulty.DistanceEscalation.RarityChancePerPoint", null),
            new Row(EnumSet.of(Kind.DIFFICULTY), "Floor", FLOOR),
            new Row(EnumSet.of(Kind.RARITY), "Roll.Weight", LAND_TIERS),
            new Row(EnumSet.of(Kind.RARITY), "Roll.MinDifficulty", LAND_TIERS),
            new Row(EnumSet.of(Kind.VARIANT), "Roll.MinDifficulty", null),
            new Row(EnumSet.of(Kind.AFFIX), "Roll.MinDifficulty", "Roll.AllowedRarities"),
            new Row(EnumSet.of(Kind.CASTER), "Abilities[].MinDifficulty", "Abilities[].Rarities"),
            // The zone card names the land, in the game's own words.
            new Row(SETTINGS_AND_WORLDS, "ZoneHud.ZoneNameKeyPrefix", null),
            // The curves over the place's difficulty: a mob is the base game's times Pace wherever it spawns.
            new Row(SETTINGS_AND_WORLDS, "Difficulty.StatCurve.HpPerPoint", PACE_HEALTH),
            new Row(SETTINGS_AND_WORLDS, "Difficulty.StatCurve.InDamageReductionPerPoint", PACE_HEALTH),
            new Row(SETTINGS_AND_WORLDS, "Difficulty.StatCurve.OutDamagePerPoint", PACE_DAMAGE),
            new Row(SETTINGS_AND_WORLDS, "Difficulty.StatCurve.MaxHpMult", PACE_HEALTH),
            new Row(SETTINGS_AND_WORLDS, "Difficulty.StatCurve.MinInDamageMult", PACE_HEALTH),
            new Row(SETTINGS_AND_WORLDS, "Difficulty.StatCurve.EffectiveHpPerPoint", PACE_HEALTH),
            new Row(SETTINGS_AND_WORLDS, "Difficulty.StatCurve.VisibleHpShare", PACE_HEALTH),
            new Row(SETTINGS_AND_WORLDS, "Difficulty.StatCurve.MaxEffectiveHpMult", PACE_HEALTH),
            new Row(SETTINGS_AND_WORLDS, "Difficulty.StatCurve.OutDamageScale", PACE_DAMAGE),
            new Row(SETTINGS_AND_WORLDS, "Difficulty.StatCurve.OutDamageShape", PACE_DAMAGE),
            new Row(SETTINGS_AND_WORLDS, "Difficulty.StatCurve.MaxOutDamageMult", PACE_DAMAGE),
            new Row(SETTINGS_AND_WORLDS, "Difficulty.Clamps.MinHpMult", null),
            new Row(SETTINGS_AND_WORLDS, "Difficulty.Clamps.MinOutDamageMult", null),
            new Row(SETTINGS_AND_WORLDS, "Difficulty.Clamps.MinLootMult", null),
            new Row(SETTINGS_AND_WORLDS, "Difficulty.Clamps.MaxLootMult", null),
            new Row(EnumSet.of(Kind.RARITY), "DifficultyMultiplier",
                    "Step.Health and Step.Hits for its strength and Rank for its place on the ladder" + BY_HAND),
            new Row(EnumSet.of(Kind.VARIANT), "DifficultyMultiplier", "Step.Health and Step.Hits" + BY_HAND),
            // Scaling changes no hit a mob takes: what its health bar shows is what there is to get through.
            new Row(SETTINGS_AND_WORLDS, "Difficulty.Clamps.MaxInDamageMult", null),
            // A trait adds nothing to a mob's own numbers: what it does is its effect's and its behaviour's.
            new Row(EnumSet.of(Kind.AFFIX), "FoldDeltas.InDamage", null),
            new Row(EnumSet.of(Kind.AFFIX), "FoldDeltas.Hp", null),
            new Row(EnumSet.of(Kind.AFFIX), "FoldDeltas.OutDamage", null),
            new Row(EnumSet.of(Kind.AFFIX), "FoldDeltas.LootBonus", null),
            new Row(EnumSet.of(Kind.AFFIX), "FoldDeltas.ResistancePercent", null),
            new Row(EnumSet.of(Kind.SETTINGS), "PresetMode", null),
            new Row(SETTINGS_AND_WORLDS, "OpenWorld.AllowDifficultyIncreaseOnPartyJoin", null),
            new Row(SETTINGS_AND_WORLDS, "OpenWorld.LateArrivalBumpFactor", null),
            new Row(SETTINGS_AND_WORLDS, "OpenWorld.CompositionEnabled", null),
            // Nothing measures the players near a spawn any more.
            new Row(SETTINGS_AND_WORLDS, "OpenWorld.PlayerScalingEnabled", null),
            new Row(SETTINGS_AND_WORLDS, "OpenWorld.PlayerScalingStartRingBlocks", null),
            new Row(SETTINGS_AND_WORLDS, "OpenWorld.AggregationMode", null),
            new Row(SETTINGS_AND_WORLDS, "OpenWorld.RegionSizeChunks", null),
            new Row(SETTINGS_AND_WORLDS, "OpenWorld.GroupDeltaBandWidth", null),
            new Row(SETTINGS_AND_WORLDS, "OpenWorld.GroupDeltaStatShare", null),
            new Row(SETTINGS_AND_WORLDS, "OpenWorld.GroupRarityChanceBoost", null),
            new Row(SETTINGS_AND_WORLDS, "OpenWorld.OnlyRaiseDifficulty", null),
            // The spelling a 1.0.1 per-world entry used, still in the file its migration wrote.
            new Row(EnumSet.of(Kind.WORLD), "PlayerScalingEnabled", null),
            // 1.0.2 wrote a world file's name pattern at the top level; with no Where the file applies to no world.
            new Row(EnumSet.of(Kind.WORLD), "Match", "Where.Match"));

    /** Same guarded-logger pattern as {@link MobScalingConfig} (this class is unit-tested). */
    @Nullable private static final HytaleLogger LOGGER = initLogger();

    @Nullable
    private static HytaleLogger initLogger() {
        try {
            return HytaleLogger.forEnclosingClass();
        } catch (Throwable t) {
            return null;
        }
    }

    private RetiredLeavesReport() {
    }

    /** Report the owner's folder ({@code mob-scaling.json}'s own) and every loaded pack, one WARNING per line. */
    public static void run() {
        List<String> lines = new ArrayList<>();
        Path settings = MobScalingConfig.getInstance().getConfigPath();
        Path ownerFolder = settings == null ? null : settings.getParent();
        Set<String> ownerWorlds = Set.of();
        if (ownerFolder != null) {
            lines.addAll(ownerLines(ownerFolder));
            ownerWorlds = WorldSettingsConfig.getInstance().ownerAuthoredIds();
        }
        try {
            for (AssetPack pack : AssetModule.get().getAssetPacks()) {
                lines.addAll(packLines(pack.getName(), pack.getRoot(), ownerWorlds));
            }
        } catch (Throwable t) {
            warn("could not scan the loaded asset packs for retired settings: " + t);
        }
        lines.forEach(RetiredLeavesReport::warn);
    }

    /** One line per retired leaf per file in the owner's folder ({@code mods/MmoMobScaling}). */
    @Nonnull
    static List<String> ownerLines(@Nonnull Path ownerFolder) {
        List<String> lines = new ArrayList<>();
        for (Kind kind : Kind.values()) {
            if (kind.ownerBody != null) {
                Path file = ownerFolder.resolve(kind.ownerBody);
                addLines(lines, kind, file.toString(), single(readObject(file)), false);
            }
            if (kind.ownerFolder != null) {
                for (Path file : jsonFiles(ownerFolder.resolve(kind.ownerFolder), 1)) {
                    addLines(lines, kind, file.toString(), single(readObject(file)), false);
                }
            }
            if (kind.ownerKeyed != null) {
                Path file = ownerFolder.resolve(kind.ownerKeyed);
                addLines(lines, kind, file.toString(), entries(readObject(file)), false);
            }
        }
        return lines;
    }

    /** One line per retired leaf per file one pack ships under {@code Server/MmoMobScaling/}. */
    @Nonnull
    static List<String> packLines(@Nonnull String pack, @Nonnull Path root, @Nonnull Set<String> ownerWorlds) {
        List<String> lines = new ArrayList<>();
        Path content = root.resolve("Server").resolve("MmoMobScaling");
        for (Kind kind : Kind.values()) {
            for (Path file : jsonFiles(content.resolve(kind.store), Integer.MAX_VALUE)) {
                String name = file.getFileName().toString();
                String stem = name.substring(0, name.length() - ".json".length());
                if (kind == Kind.WORLD && ownerWorlds.contains(OwnerFiles.idKey(stem))) {
                    continue;
                }
                addLines(lines, kind, "pack '" + pack + "' file " + root.relativize(file).toString().replace('\\', '/'),
                        single(readObject(file)), true);
            }
        }
        return lines;
    }

    /** One line per table row the bodies of one file carry; {@code bodies} maps an entry id ("" for a whole file) to its body. */
    private static void addLines(@Nonnull List<String> lines, @Nonnull Kind kind, @Nonnull String where,
            @Nonnull Map<String, JsonObject> bodies, boolean pack) {
        for (Row row : TABLE) {
            if (!row.kinds().contains(kind)) {
                continue;
            }
            List<String> found = new ArrayList<>();
            for (Map.Entry<String, JsonObject> entry : bodies.entrySet()) {
                List<JsonElement> values = new ArrayList<>();
                collect(entry.getValue(), row.path().split("\\."), 0, values);
                for (JsonElement value : values) {
                    found.add(entry.getKey().isEmpty() ? value.toString() : entry.getKey() + ": " + value);
                }
            }
            if (!found.isEmpty()) {
                lines.add(line(where, row, String.join(", ", found), pack));
            }
        }
    }

    @Nonnull
    private static String line(@Nonnull String where, @Nonnull Row row, @Nonnull String found, boolean pack) {
        String next = row.replacement() == null
                ? "Nothing replaces it."
                : "Use " + row.replacement() + " instead.";
        return where + " still sets " + row.path() + " (" + found + "), which is no longer read. " + next
                + (pack ? " The pack loads as before; take the key out of it." : " The file was left as it is; take the key out of it.");
    }

    /** Every value {@code path} reaches from {@code at}; a JSON null is an absent key. */
    private static void collect(@Nullable JsonElement at, @Nonnull String[] path, int index, @Nonnull List<JsonElement> out) {
        if (at == null || at.isJsonNull()) {
            return;
        }
        if (index == path.length) {
            out.add(at);
            return;
        }
        if (!at.isJsonObject()) {
            return;
        }
        String segment = path[index];
        if (!segment.endsWith("[]")) {
            collect(at.getAsJsonObject().get(segment), path, index + 1, out);
            return;
        }
        JsonElement list = at.getAsJsonObject().get(segment.substring(0, segment.length() - 2));
        if (list != null && list.isJsonArray()) {
            for (JsonElement element : list.getAsJsonArray()) {
                collect(element, path, index + 1, out);
            }
        }
    }

    /** A one-body file; a pack-style {@code Payload} wrapper is peeled. */
    @Nonnull
    private static Map<String, JsonObject> single(@Nullable JsonObject body) {
        if (body == null) {
            return Map.of();
        }
        JsonElement payload = body.get("Payload");
        return Map.of("", payload != null && payload.isJsonObject() ? payload.getAsJsonObject() : body);
    }

    /** An id-keyed file's entries, in file order; a {@code $} key documents the file and is no entry. */
    @Nonnull
    private static Map<String, JsonObject> entries(@Nullable JsonObject root) {
        Map<String, JsonObject> out = new LinkedHashMap<>();
        if (root != null) {
            for (Map.Entry<String, JsonElement> entry : root.entrySet()) {
                if (!entry.getKey().startsWith("$") && entry.getValue().isJsonObject()) {
                    out.put(entry.getKey(), entry.getValue().getAsJsonObject());
                }
            }
        }
        return out;
    }

    /** The {@code *.json} files under {@code dir}, sorted; empty when it is missing or cannot be listed. */
    @Nonnull
    private static List<Path> jsonFiles(@Nonnull Path dir, int depth) {
        if (!Files.isDirectory(dir)) {
            return List.of();
        }
        try (Stream<Path> files = Files.walk(dir, depth)) {
            return files.filter(f -> f.toString().toLowerCase(Locale.ROOT).endsWith(".json") && Files.isRegularFile(f))
                    .sorted().toList();
        } catch (Exception e) {
            warn("could not list " + dir + " to check it for retired settings: " + e.getMessage());
            return List.of();
        }
    }

    @Nullable
    private static JsonObject readObject(@Nonnull Path file) {
        try {
            if (!Files.exists(file)) {
                return null;
            }
            JsonElement parsed = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8));
            return parsed.isJsonObject() ? parsed.getAsJsonObject() : null;
        } catch (Exception e) {
            warn("could not read " + file + " to check it for retired settings: " + e.getMessage());
            return null;
        }
    }

    private static void warn(@Nonnull String message) {
        if (LOGGER == null) {
            return;
        }
        try {
            LOGGER.atWarning().log("[MobScaling] " + message);
        } catch (Throwable ignored) {
            // log-manager-less unit JVM
        }
    }
}
