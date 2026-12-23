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
import com.ziggfreed.mmomobscaling.rarity.Rarity;

/**
 * A pack-authorable mob RARITY tier, loaded from {@code Server/MmoMobScaling/Rarities/*.json}. Pattern A -
 * the {@link #CODEC} decodes directly into typed fields (the codec IS the schema authority). Every
 * {@link KeyedCodec} key is PascalCase (the constructor rejects a lower-case first letter at static init;
 * the mod's {@code AssetCodecInitTest} guards it). The jar ships the starter ladder; a pack or owner
 * overrides any field by id, folded {@code defaults < pack < owner} through
 * {@link com.ziggfreed.mmomobscaling.config.RarityConfig}.
 *
 * <p><b>Cohesive field groups are NESTED sub-objects</b> (the schema-design rule): the roll gate is
 * {@code Roll}, the reward multipliers are {@code Multipliers}, the affix policy is
 * {@code Affixes}, the mob-family gate is {@code Families} - each its own {@link BuilderCodec}, so a future
 * knob lands INSIDE its group instead of growing a flat suffix-soup.
 *
 * <p><b>The tier's strength is its {@code Step}</b> ({@link StepLeaves}): a fixed step on a monster's health and on
 * its hits, the same wherever it spawns. {@code Rank} is its place on the ladder, apart from the step.
 * {@code Multipliers} carries only the reward half ({@code Loot} = how many times the {@code Loot} block is rolled);
 * kill XP follows the mob's maximum health, which the tier already raises, so an {@code Xp} there is no leaf and
 * gets the server's own "Unused key(s)" warning naming the file and the key.
 *
 * <p>Pack JSON shape (all fields optional; absent = the documented default):
 * <pre>{@code
 * { "Name": "Epic", "DisplayNameKey": "mmomobscaling.rarity.epic.name", "NameColor": "#b388ff",
 *   "Roll": { "Weight": 25, "MinDifficulty": 25 },
 *   "Rank": 20,
 *   "Step": { "Health": 1.5, "Hits": 1.1 },
 *   "Multipliers": { "Loot": 1.5 },
 *   "Affixes": { "Slots": 2, "Allowed": ["*"] },
 *   "Families": { "AllowGroups": ["Spiders"], "AllowRoles": ["Spider*"], "DenyGroups": [], "DenyRoles": [],
 *                 "ForceGroups": [], "ForceRoles": [] },
 *   "AuraEffectId": "Mmoscaling_Aura_Epic",
 *   "Loot": { "Rolls": [ { "Grants": { "DropLists": ["Mmoscaling_Drops_Epic"] } } ] } }
 * }</pre>
 */
public final class RarityAsset implements JsonAssetWithMap<String, DefaultAssetMap<String, RarityAsset>> {

    private String id;
    private AssetExtraInfo.Data data;

    @Nullable private String displayNameKey;
    @Nullable private String nameColor;
    @Nullable private Roll roll;
    @Nullable private Integer rank;
    @Nullable private StepLeaves step;
    @Nullable private Multipliers multipliers;
    @Nullable private AffixPolicy affixes;
    @Nullable private Families families;
    @Nullable private String auraEffectId;
    @Nullable private LootRef loot;
    @Nullable private Boolean decorateName;

    public static final AssetBuilderCodec<String, RarityAsset> CODEC = AssetBuilderCodec.builder(
                    RarityAsset.class,
                    RarityAsset::new,
                    Codec.STRING,
                    (a, id) -> a.id = id,
                    a -> a.id,
                    (a, extra) -> a.data = extra,
                    a -> a.data)
            // Optional human-readable echo of the asset key (the filename is authoritative).
            .append(new KeyedCodec<>("Name", Codec.STRING, false),
                    (a, name) -> { /* no-op - id comes from the filename */ },
                    a -> a.id)
            .add()
            .appendInherited(new KeyedCodec<>("DisplayNameKey", Codec.STRING, false),
                    (a, v) -> a.displayNameKey = v, a -> a.displayNameKey, (a, p) -> a.displayNameKey = p.displayNameKey)
            .add()
            // Display colour (#rrggbb) for this tier's name on the mob-inspector HUD (and any future
            // rarity-coloured render site). Absent = plain white at render time.
            .appendInherited(new KeyedCodec<>("NameColor", Codec.STRING, false), (a, v) -> a.nameColor = v, a -> a.nameColor, (a, p) -> a.nameColor = p.nameColor)
            .add()
            // Whether the tier's name goes into the mob's display name ("Epic Skeleton" in death messages
            // and the kill feed). Absent = true.
            .appendInherited(new KeyedCodec<>("DecorateName", Codec.BOOLEAN, false),
                    (a, v) -> a.decorateName = v, a -> a.decorateName, (a, p) -> a.decorateName = p.decorateName)
            .metadata(EditorSchema.defaultValue(true))
            .documentation("Whether this tier's name is put in front of the mob's own name in death messages"
                    + " and the kill feed, as in \"Epic Skeleton\". Turn it off for a tier that is part of what"
                    + " the creature is, such as a boss tier, so the message names the creature alone. The"
                    + " mob inspector shows the tier either way.")
            .add()
            // The roll gate: how often this tier is picked and from which difficulty band on.
            .appendInherited(new KeyedCodec<>("Roll", Roll.CODEC, false), (a, v) -> a.roll = v, a -> a.roll, (a, p) -> a.roll = p.roll)
            .add()
            // The tier's place on the ladder: which of two tiers wins, and the position other mods read.
            .appendInherited(new KeyedCodec<>("Rank", Codec.INTEGER, false),
                    (a, v) -> a.rank = v, a -> a.rank, (a, p) -> a.rank = p.rank)
            .metadata(EditorSchema.defaultValue(0))
            .documentation("Where this tier stands on the ladder: when two tiers claim one monster (a forced tier and"
                    + " a rolled one, or two forced ones) the higher Rank keeps it, and other mods read the ladder in"
                    + " this order. The shipped tiers use 10, 20, 30 and 40, so a tier of your own fits between two of"
                    + " them. A tier with no Rank reads 0 and sorts under every ranked one.")
            .add()
            // What the tier adds to a monster's health and hits.
            .appendInherited(new KeyedCodec<>("Step", StepLeaves.CODEC, false),
                    (a, v) -> a.step = v, a -> a.step, (a, p) -> a.step = p.step)
            .documentation("What this tier adds to a monster, on top of the server's Pace: a fixed step on its health"
                    + " and one on its hits, the same wherever it spawns.")
            .add()
            // The reward multiplier folded into the frozen spawn result (the loot pass count).
            .appendInherited(new KeyedCodec<>("Multipliers", Multipliers.CODEC, false),
                    (a, v) -> a.multipliers = v, a -> a.multipliers, (a, p) -> a.multipliers = p.multipliers)
            .add()
            // The affix policy: how many slots this tier rolls and which affixes it may draw.
            .appendInherited(new KeyedCodec<>("Affixes", AffixPolicy.CODEC, false), (a, v) -> a.affixes = v, a -> a.affixes, (a, p) -> a.affixes = p.affixes)
            .add()
            // The mob-family gate: which mob families (native NPCGroup ids and/or role-name globs) this
            // tier may / may not roll on. Absent = every mob eligible.
            .appendInherited(new KeyedCodec<>("Families", Families.CODEC, false), (a, v) -> a.families = v, a -> a.families, (a, p) -> a.families = p.families)
            .add()
            .appendInherited(new KeyedCodec<>("AuraEffectId", Codec.STRING, false),
                    (a, v) -> a.auraEffectId = v, a -> a.auraEffectId, (a, p) -> a.auraEffectId = p.auraEffectId)
            .add()
            .appendInherited(new KeyedCodec<>("Loot", LootRef.CODEC, false), (a, v) -> a.loot = v, a -> a.loot, (a, p) -> a.loot = p.loot)
            .documentation("What a mob wearing this tier hands over on death, on TOP of whatever it already"
                    + " drops. The shared loot vocabulary: name shared tables in Lootables, write outcomes"
                    + " inline in Rolls, and inside a roll's Grants put native drop tables in DropLists,"
                    + " exact items in Items, console lines in Commands, and registered reward kinds in"
                    + " Rewards. A roll may gate itself on Conditions and scale its Chance with factors,"
                    + " so 'only for a lucky player' or 'only in a dangerous region' needs no code. The"
                    + " tier's Multipliers.Loot decides how many times the whole block is rolled. Absent"
                    + " means this tier pays nothing extra.")
            .add()
            .build();

    public RarityAsset() {
    }

    @Override
    public String getId() {
        return id;
    }

    /**
     * Build the runtime {@link Rarity} (the map key is the id). Absent groups/leaves take the neutral
     * defaults (weight 1, no band gate, no rank, no step, reward multipliers 1.0, zero affix
     * slots). An absent {@code Affixes.Allowed} means "allow all" ({@code ["*"]}); an explicit empty list
     * means "allow none". An absent display key stays {@code ""} so the text util falls back to the
     * convention key. An absent or empty {@code Loot} block folds to {@code null} (this tier pays nothing
     * extra). An absent {@code DecorateName} decorates the display name.
     */
    @Nonnull
    public Rarity toRarity() {
        return toRarity(id);
    }

    /**
     * {@link #toRarity()} under {@code spelledId}: the fold keeps a pack file's own spelling of the id for a tier the
     * server owner's file retunes, whose entry is filed under the lower-cased key.
     */
    @Nonnull
    public Rarity toRarity(@Nonnull String spelledId) {
        double weight = roll != null && roll.weight != null ? roll.weight : 1.0;
        double minDifficulty = roll != null && roll.minDifficulty != null ? roll.minDifficulty : 0.0;
        double lootMult = mult(multipliers != null ? multipliers.loot : null);
        int slots = affixes != null && affixes.slots != null ? affixes.slots : 0;
        List<String> allowed = affixes != null && affixes.allowed != null ? List.of(affixes.allowed) : List.of("*");
        String nameKey = displayNameKey != null ? displayNameKey : "";
        String color = nameColor != null ? nameColor : "";
        FamilyFilter filter = families != null ? families.toFilter() : FamilyFilter.ALLOW_ALL;
        LootRef deathLoot = loot != null && !loot.isEmpty() ? loot : null;
        boolean decorates = decorateName == null || decorateName;
        return new Rarity(spelledId, nameKey, weight, minDifficulty, rank, StepLeaves.toStep(step),
                lootMult, slots, auraEffectId, allowed, color, filter, deathLoot, decorates);
    }

    private static double mult(@Nullable Double v) {
        return v != null ? v : 1.0;
    }

    private static List<String> list(@Nullable String[] arr) {
        return arr != null ? List.of(arr) : List.of();
    }

    /** The roll gate: pick weight + the difficulty band this tier unlocks at. */
    public static final class Roll {
        public static final BuilderCodec<Roll> CODEC = BuilderCodec.builder(Roll.class, Roll::new)
                .appendInherited(new KeyedCodec<>("Weight", Codec.DOUBLE, false),
                        (r, v) -> r.weight = v, r -> r.weight, (r, p) -> r.weight = p.weight)
                .add()
                .appendInherited(new KeyedCodec<>("MinDifficulty", Codec.DOUBLE, false),
                        (r, v) -> r.minDifficulty = v, r -> r.minDifficulty, (r, p) -> r.minDifficulty = p.minDifficulty)
                .add()
                .build();

        @Nullable private Double weight;
        @Nullable private Double minDifficulty;
    }

    /**
     * The reward multiplier (absent = 1.0, the plain baseline): how often the tier's loot is rolled. A tier's
     * health and hits are the top-level {@code Step}'s, and kill XP follows the health.
     */
    public static final class Multipliers {
        public static final BuilderCodec<Multipliers> CODEC = BuilderCodec
                .builder(Multipliers.class, Multipliers::new)
                .appendInherited(new KeyedCodec<>("Loot", Codec.DOUBLE, false), (m, v) -> m.loot = v, m -> m.loot, (m, p) -> m.loot = p.loot)
                .metadata(EditorSchema.defaultValue(1.0))
                .documentation("How many times this tier's Loot block is rolled on death: the whole part is"
                        + " guaranteed and the fraction is one more pass with that probability.")
                .add()
                .build();

        @Nullable private Double loot;
    }

    /** The affix policy: slot count + the allow-list of affix ids ({@code ["*"]} = any). */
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
     * The mob-family TARGETING gate: which mob families this tier may / may not / MUST roll on. Two
     * composable match mechanisms per list - native {@code NPCGroup} tagset ids ({@code AllowGroups} /
     * {@code DenyGroups} / {@code ForceGroups}) and role-name globs ({@code AllowRoles} / {@code DenyRoles} /
     * {@code ForceRoles}, native {@code IncludeRoles} semantics like {@code Spider*}, case-insensitive).
     *
     * <p>Three orthogonal list pairs, evaluated <b>force &gt; deny &gt; allow</b>:
     * <ul>
     *   <li><b>Allow</b> (whitelist) - only these families may roll this tier. An empty allow SIDE (both
     *       allow lists empty) allows all.</li>
     *   <li><b>Deny</b> (blacklist) - these families never roll this tier; deny wins over allow.</li>
     *   <li><b>Force</b> - these families ALWAYS get at least this tier, bypassing the weight / difficulty
     *       band / spawn-chance roll and the allow+deny gate. When several tiers force the same mob, the
     *       highest wins ({@code Rank}, then id); a normal roll that lands on an even
     *       stronger tier still wins, since force is a FLOOR.</li>
     * </ul>
     * An entirely absent/empty block = {@link FamilyFilter#ALLOW_ALL}. Every leaf is a nullable
     * {@code String[]} so a partial owner overlay folds per-leaf (absent = the empty list, i.e. no constraint
     * on that leaf).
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
                // Native NPCGroup tagset ids whose members ALWAYS get at least this tier (the boss group's
                // mechanism: no weight/band/chance roll, no allow+deny gate).
                .appendInherited(new KeyedCodec<>("ForceGroups", Codec.STRING_ARRAY, false),
                        (f, v) -> f.forceGroups = v, f -> f.forceGroups, (f, p) -> f.forceGroups = p.forceGroups)
                .add()
                // Role-name globs whose matches ALWAYS get at least this tier (same semantics as ForceGroups,
                // without needing a tagset asset).
                .appendInherited(new KeyedCodec<>("ForceRoles", Codec.STRING_ARRAY, false),
                        (f, v) -> f.forceRoles = v, f -> f.forceRoles, (f, p) -> f.forceRoles = p.forceRoles)
                .add()
                .build();

        @Nullable private String[] allowGroups;
        @Nullable private String[] denyGroups;
        @Nullable private String[] allowRoles;
        @Nullable private String[] denyRoles;
        @Nullable private String[] forceGroups;
        @Nullable private String[] forceRoles;

        @Nonnull
        FamilyFilter toFilter() {
            return new FamilyFilter(list(allowGroups), list(denyGroups), list(allowRoles), list(denyRoles),
                    list(forceGroups), list(forceRoles));
        }
    }
}
