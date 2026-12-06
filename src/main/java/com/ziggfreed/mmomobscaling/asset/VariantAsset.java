package com.ziggfreed.mmomobscaling.asset;

import java.util.List;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.assetstore.AssetExtraInfo;
import com.hypixel.hytale.assetstore.codec.AssetBuilderCodec;
import com.hypixel.hytale.assetstore.map.DefaultAssetMap;
import com.hypixel.hytale.assetstore.map.JsonAssetWithMap;
import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.ziggfreed.common.asset.EditorSchema;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.ziggfreed.common.loot.LootRef;
import com.ziggfreed.mmomobscaling.family.FamilyFilter;
import com.ziggfreed.mmomobscaling.variant.Variant;

/**
 * A pack-authorable mob VARIANT: a family-flavored OVERLAY that stacks on a base rarity, loaded from
 * {@code Server/MmoMobScaling/Variants/*.json}. Pattern A (the {@link #CODEC} IS the schema, PascalCase keys,
 * guarded by {@code AssetCodecInitTest}), mirroring {@link RarityAsset} but with two deliberate differences:
 * the roll gate is an ABSOLUTE {@code Chance} (not a relative {@code Weight}, since a variant is an
 * independent yes/no overlay rolled separately from the rarity ladder - see
 * {@link com.ziggfreed.mmomobscaling.variant.VariantRoster}), and its {@code AuraEffectId} is only a
 * FALLBACK tint (the rarity owns the single body-tint channel), so a variant's identity is mostly its name
 * decoration + its granted affix(es) + the difficulty premium it adds.
 *
 * <p><b>Cohesive field groups are NESTED sub-objects</b> (the schema rule): {@code Roll} (chance + band +
 * the base-rarity gate), {@code Multipliers}, {@code Affixes}, {@code Families} - each its own
 * {@link BuilderCodec}. The {@code Families} block is the SAME shape the rarity gate uses (native
 * {@code NPCGroup} ids + role globs, deny wins, absent = allow-all), so a variant reuses the exact matcher.
 *
 * <p><b>The overlay's strength is ONE number, {@code DifficultyMultiplier}</b>, multiplied together with the
 * base rarity's own on the difficulty the curve is evaluated at. {@code Multipliers} carries only the
 * reward half ({@code Loot}); kill XP follows the mob's maximum health, which the overlay already raises. A
 * per-stat multiplier is not a leaf of this schema, so a file authoring one (or an {@code Xp}) under
 * {@code Multipliers} gets the server's own "Unused key(s)" warning naming the file and the key.
 *
 * <p>Pack JSON shape (all fields optional; absent = the documented default):
 * <pre>{@code
 * { "Name": "Horrific", "DisplayNameKey": "mmomobscaling.variant.horrific.name", "NameColor": "#7cb342",
 *   "Roll": { "Chance": 0.15, "MinDifficulty": 20 },
 *   "DifficultyMultiplier": 1.25,
 *   "Multipliers": { "Loot": 1.3 },
 *   "Affixes": { "Slots": 1, "Allowed": ["venomous"] },
 *   "Families": { "AllowGroups": ["Spiders"], "AllowRoles": ["Spider*"] },
 *   "Loot": { "Rolls": [ { "Grants": { "DropLists": ["Mmoscaling_Drops_Horrific"] } } ] } }
 * }</pre>
 */
public final class VariantAsset implements JsonAssetWithMap<String, DefaultAssetMap<String, VariantAsset>> {

    private String id;
    private AssetExtraInfo.Data data;

    @Nullable private String displayNameKey;
    @Nullable private String nameColor;
    @Nullable private Roll roll;
    @Nullable private Double difficultyMultiplier;
    @Nullable private Multipliers multipliers;
    @Nullable private AffixPolicy affixes;
    @Nullable private Families families;
    @Nullable private String auraEffectId;
    @Nullable private LootRef loot;

    public static final AssetBuilderCodec<String, VariantAsset> CODEC = AssetBuilderCodec.builder(
                    VariantAsset.class,
                    VariantAsset::new,
                    Codec.STRING,
                    (a, id) -> a.id = id,
                    a -> a.id,
                    (a, extra) -> a.data = extra,
                    a -> a.data)
            .append(new KeyedCodec<>("Name", Codec.STRING, false),
                    (a, name) -> { /* no-op - id comes from the filename */ },
                    a -> a.id)
            .add()
            .appendInherited(new KeyedCodec<>("DisplayNameKey", Codec.STRING, false),
                    (a, v) -> a.displayNameKey = v, a -> a.displayNameKey, (a, p) -> a.displayNameKey = p.displayNameKey)
            .add()
            .appendInherited(new KeyedCodec<>("NameColor", Codec.STRING, false), (a, v) -> a.nameColor = v, a -> a.nameColor, (a, p) -> a.nameColor = p.nameColor)
            .add()
            .appendInherited(new KeyedCodec<>("Roll", Roll.CODEC, false), (a, v) -> a.roll = v, a -> a.roll, (a, p) -> a.roll = p.roll)
            .add()
            // The overlay's premium: multiplied with the base rarity's DifficultyMultiplier on the
            // difficulty the curve is evaluated at.
            .appendInherited(new KeyedCodec<>("DifficultyMultiplier", Codec.DOUBLE, false),
                    (a, v) -> a.difficultyMultiplier = v, a -> a.difficultyMultiplier, (a, p) -> a.difficultyMultiplier = p.difficultyMultiplier)
            .metadata(EditorSchema.defaultValue(1.0))
            .documentation("The extra multiplier this overlay puts on the spot's difficulty, on top of the"
                    + " base rarity's own: a Horrific Epic is folded at the difficulty times both numbers."
                    + " 1.0 adds nothing. Keep it modest, since it compounds with every tier it may overlay.")
            .add()
            .appendInherited(new KeyedCodec<>("Multipliers", Multipliers.CODEC, false),
                    (a, v) -> a.multipliers = v, a -> a.multipliers, (a, p) -> a.multipliers = p.multipliers)
            .add()
            .appendInherited(new KeyedCodec<>("Affixes", AffixPolicy.CODEC, false), (a, v) -> a.affixes = v, a -> a.affixes, (a, p) -> a.affixes = p.affixes)
            .add()
            .appendInherited(new KeyedCodec<>("Families", Families.CODEC, false), (a, v) -> a.families = v, a -> a.families, (a, p) -> a.families = p.families)
            .add()
            // Optional aura effect (an Mmoscaling_* infinite EntityEffect); applied ONLY when the base rarity
            // has no aura of its own (the rarity owns the single body-tint channel), so it tints a variant on
            // a plain mob without fighting a rarity aura.
            .appendInherited(new KeyedCodec<>("AuraEffectId", Codec.STRING, false),
                    (a, v) -> a.auraEffectId = v, a -> a.auraEffectId, (a, p) -> a.auraEffectId = p.auraEffectId)
            .add()
            .appendInherited(new KeyedCodec<>("Loot", LootRef.CODEC, false), (a, v) -> a.loot = v, a -> a.loot, (a, p) -> a.loot = p.loot)
            .documentation("This overlay's OWN death loot, rolled IN ADDITION to the base rarity's - so a"
                    + " variant stacks its finds on top rather than replacing them. Same shared loot"
                    + " vocabulary as a rarity's block: shared tables in Lootables, outcomes inline in"
                    + " Rolls, and inside a roll's Grants native drop tables in DropLists, exact items in"
                    + " Items, console lines in Commands, registered reward kinds in Rewards. The folded"
                    + " loot multiplier (rarity times variant) decides how many times it is rolled. Absent"
                    + " means the variant adds nothing to what the base tier already pays.")
            .add()
            .build();

    public VariantAsset() {
    }

    @Override
    public String getId() {
        return id;
    }

    /**
     * Build the runtime {@link Variant} (the map key is the id). Absent groups/leaves take the neutral
     * defaults (chance 0 = not rollable, no band gate, difficulty multiplier 1.0, reward multipliers 1.0,
     * zero affix slots). An absent {@code Affixes.Allowed} means "allow all" ({@code ["*"]}); an explicit
     * empty list means "allow none". An absent {@code Families} block = {@link FamilyFilter#ALLOW_ALL}
     * (every mob eligible). An absent or empty {@code Loot} block folds to {@code null} (the variant adds
     * nothing to the base tier's loot).
     */
    @Nonnull
    public Variant toVariant() {
        return toVariant(id);
    }

    /**
     * {@link #toVariant()} under {@code spelledId}: the fold keeps a pack file's own spelling of the id for an overlay
     * the server owner's file retunes, whose entry is filed under the lower-cased key.
     */
    @Nonnull
    public Variant toVariant(@Nonnull String spelledId) {
        double chance = roll != null && roll.chance != null ? roll.chance : 0.0;
        double minDifficulty = roll != null && roll.minDifficulty != null ? roll.minDifficulty : 0.0;
        double difficultyMult = mult(difficultyMultiplier);
        double lootMult = mult(multipliers != null ? multipliers.loot : null);
        int slots = affixes != null && affixes.slots != null ? affixes.slots : 0;
        List<String> allowed = affixes != null && affixes.allowed != null ? List.of(affixes.allowed) : List.of("*");
        // Absent AllowedRarities -> ["*"] = overlays ANY base rarity (including a plain mob); an explicit
        // list requires the base rarity id to match (a plain mob's "" only matches "*").
        List<String> allowedRarities = roll != null && roll.allowedRarities != null
                ? List.of(roll.allowedRarities) : List.of("*");
        String nameKey = displayNameKey != null ? displayNameKey : "";
        String color = nameColor != null ? nameColor : "";
        FamilyFilter filter = families != null ? families.toFilter() : FamilyFilter.ALLOW_ALL;
        LootRef deathLoot = loot != null && !loot.isEmpty() ? loot : null;
        return new Variant(spelledId, nameKey, chance, minDifficulty, difficultyMult, lootMult, slots, allowed,
                allowedRarities, auraEffectId, color, filter, deathLoot);
    }

    private static double mult(@Nullable Double v) {
        return v != null ? v : 1.0;
    }

    private static List<String> list(@Nullable String[] arr) {
        return arr != null ? List.of(arr) : List.of();
    }

    /**
     * The roll gate: this variant's absolute spawn chance, the difficulty band it unlocks at, and which
     * BASE rarities it may overlay ({@code AllowedRarities}, absent = {@code ["*"]} = any incl. plain).
     */
    public static final class Roll {
        public static final BuilderCodec<Roll> CODEC = BuilderCodec.builder(Roll.class, Roll::new)
                .appendInherited(new KeyedCodec<>("Chance", Codec.DOUBLE, false),
                        (r, v) -> r.chance = v, r -> r.chance, (r, p) -> r.chance = p.chance)
                .add()
                .appendInherited(new KeyedCodec<>("MinDifficulty", Codec.DOUBLE, false),
                        (r, v) -> r.minDifficulty = v, r -> r.minDifficulty, (r, p) -> r.minDifficulty = p.minDifficulty)
                .add()
                .appendInherited(new KeyedCodec<>("AllowedRarities", Codec.STRING_ARRAY, false),
                        (r, v) -> r.allowedRarities = v, r -> r.allowedRarities, (r, p) -> r.allowedRarities = p.allowedRarities)
                .add()
                .build();

        @Nullable private Double chance;
        @Nullable private Double minDifficulty;
        @Nullable private String[] allowedRarities;
    }

    /**
     * The reward multiplier (absent = 1.0), multiplied with the base rarity's: how often the loot is rolled.
     * The overlay's health, damage dealt and damage taken all follow from its top-level
     * {@code DifficultyMultiplier}, and kill XP follows the health.
     */
    public static final class Multipliers {
        public static final BuilderCodec<Multipliers> CODEC = BuilderCodec
                .builder(Multipliers.class, Multipliers::new)
                .appendInherited(new KeyedCodec<>("Loot", Codec.DOUBLE, false), (m, v) -> m.loot = v, m -> m.loot, (m, p) -> m.loot = p.loot)
                .metadata(EditorSchema.defaultValue(1.0))
                .documentation("Multiplies the base rarity's loot pass count: how many times both hosts' Loot"
                        + " blocks are rolled on death.")
                .add()
                .build();

        @Nullable private Double loot;
    }

    /** The affix policy: slot count + the allow-list of affix ids ({@code ["*"]} = any) this variant grants. */
    public static final class AffixPolicy {
        public static final BuilderCodec<AffixPolicy> CODEC = BuilderCodec
                .builder(AffixPolicy.class, AffixPolicy::new)
                .appendInherited(new KeyedCodec<>("Slots", Codec.INTEGER, false), (p, v) -> p.slots = v, p -> p.slots, (p, q) -> p.slots = q.slots)
                .add()
                .appendInherited(new KeyedCodec<>("Allowed", Codec.STRING_ARRAY, false),
                        (p, v) -> p.allowed = v, p -> p.allowed, (p, q) -> p.allowed = q.allowed)
                .add()
                .build();

        @Nullable private Integer slots;
        @Nullable private String[] allowed;
    }

    /**
     * The mob-family gate (identical shape to {@code RarityAsset.Families}): native {@code NPCGroup} ids
     * ({@code AllowGroups}/{@code DenyGroups}) + role-name globs ({@code AllowRoles}/{@code DenyRoles}). Deny
     * wins; an empty allow side allows all; an absent/empty block = {@link FamilyFilter#ALLOW_ALL}.
     */
    public static final class Families {
        public static final BuilderCodec<Families> CODEC = BuilderCodec.builder(Families.class, Families::new)
                .appendInherited(new KeyedCodec<>("AllowGroups", Codec.STRING_ARRAY, false),
                        (f, v) -> f.allowGroups = v, f -> f.allowGroups, (f, p) -> f.allowGroups = p.allowGroups)
                .add()
                .appendInherited(new KeyedCodec<>("DenyGroups", Codec.STRING_ARRAY, false),
                        (f, v) -> f.denyGroups = v, f -> f.denyGroups, (f, p) -> f.denyGroups = p.denyGroups)
                .add()
                .appendInherited(new KeyedCodec<>("AllowRoles", Codec.STRING_ARRAY, false),
                        (f, v) -> f.allowRoles = v, f -> f.allowRoles, (f, p) -> f.allowRoles = p.allowRoles)
                .add()
                .appendInherited(new KeyedCodec<>("DenyRoles", Codec.STRING_ARRAY, false),
                        (f, v) -> f.denyRoles = v, f -> f.denyRoles, (f, p) -> f.denyRoles = p.denyRoles)
                .add()
                .build();

        @Nullable private String[] allowGroups;
        @Nullable private String[] denyGroups;
        @Nullable private String[] allowRoles;
        @Nullable private String[] denyRoles;

        @Nonnull
        FamilyFilter toFilter() {
            return new FamilyFilter(list(allowGroups), list(denyGroups), list(allowRoles), list(denyRoles));
        }
    }
}
