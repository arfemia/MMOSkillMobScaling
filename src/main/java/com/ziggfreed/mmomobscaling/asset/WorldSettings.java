package com.ziggfreed.mmomobscaling.asset;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.server.core.Message;
import com.ziggfreed.common.asset.EditorSchema;
import com.ziggfreed.common.i18n.Msg;
import com.ziggfreed.common.world.WorldSelector;
import com.ziggfreed.mmomobscaling.asset.MobScalingSettingsAsset.Hud;
import com.ziggfreed.mmomobscaling.asset.MobScalingSettingsAsset.InspectorHud;
import com.ziggfreed.mmomobscaling.asset.MobScalingSettingsAsset.Pace;
import com.ziggfreed.mmomobscaling.asset.MobScalingSettingsAsset.Party;
import com.ziggfreed.mmomobscaling.i18n.MobScalingTextUtil;

/**
 * The ONE structured schema authority for a per-world settings body (1.0.2): what a
 * {@code Server/MmoMobScaling/Worlds/*.json} {@code Payload} (or an owner-dir
 * {@code mods/MmoMobScaling/worlds/*.json} bare body) decodes through AFTER
 * {@code JsonParentResolver} has merged its {@code Parent} chain. PascalCase, NESTED groups,
 * every leaf a NULLABLE wrapper at every level - an unset leaf falls through the {@code Parent}
 * chain and then to the GLOBAL effective settings (owner > preset > jar), so a file is a partial
 * overlay by default and a full custom definition when every leaf is authored.
 *
 * <p>Fields ({@code Parent} is stripped pre-decode by the resolver, never declared here):
 * <ul>
 *   <li>{@code Where} - which worlds this rule applies to, in the SHARED world-targeting
 *       vocabulary ({@code Match} / {@code GameplayConfig} / {@code ExcludeMatch}), scored by
 *       {@code WorldSelector} on the one specificity ladder: an exact {@code GameplayConfig} beats
 *       an exact name, which beats the longest literal pattern core, which beats a bare {@code *}.
 *       An instance world is the reason {@code GameplayConfig} matters here - its NAME carries a
 *       fresh uuid per instantiation, its config key does not. ABSENT (or an empty group) = a
 *       pool-only BASE (a {@code Parent} target, never matched).</li>
 *   <li>{@code Enabled} - the per-world kill-switch (absorbs the removed hyMMO
 *       {@code WorldRules.MobScaling.Enabled}); {@code false} = no scaling in matching worlds.</li>
 *   <li>{@code Pace} - REUSES the settings {@link Pace} codec: how strong every mob of this world is, in place of
 *       the server's own numbers.</li>
 *   <li>{@code Land} - the land this world counts as, for a world the game gives none (an instance) or to
 *       replace its zone's own; blank reads as unset. It decides which special monsters roll and which share of a
 *       loaded match file its monsters take ({@code Matches/*.json}), never the place's name on the zone card.</li>
 *   <li>{@code Specials} - whether special monsters roll here at all, over the settings' own switch.</li>
 *   <li>{@code SpecialChance} / {@code Tiers} - this world's own table, each winning over its land's
 *       ({@code Lands/*.json} has the same two leaves). {@code Tiers} replaces a {@code Parent}'s whole, as
 *       {@code Where} does.</li>
 *   <li>{@code ZoneHud} / {@code InspectorHud} - REUSE the settings HUD codecs, every leaf
 *       per-world: {@code Enabled} (hide a HUD inside an instance), {@code Position} /
 *       {@code OffsetX} / {@code OffsetY}, the zone card's {@code ShowLocationName} and its biome
 *       name-key prefix, the inspector's {@code RangeBlocks} and {@code PortraitEnabled}. A HUD
 *       reads the view of the world its player stands in.</li>
 *   <li>{@code Pool} - the per-world rarity / variant / affix pool control (see {@link Pool}).</li>
 *   <li>{@code Party} - REUSES the settings {@link Party} codec, every leaf per world: how this world's roaming
 *       bosses grow with the players fighting them. {@code "Party": { "Enabled": false }} keeps them at the health
 *       one player meets.</li>
 * </ul>
 */
public final class WorldSettings {

    public static final BuilderCodec<WorldSettings> CODEC = BuilderCodec
            .builder(WorldSettings.class, WorldSettings::new)
            // Which worlds this rule applies to, in the shared Where vocabulary. Absent (or an
            // empty group) = a pool-only BASE other world files inherit from via Parent.
            .append(new KeyedCodec<>("Where", WorldSelector.CODEC, false),
                    (w, v) -> w.where = v, w -> w.where)
            .documentation("Which worlds this rule applies to: Match (world-name patterns), "
                    + "GameplayConfig (exact config keys) and ExcludeMatch. The most specific match "
                    + "wins. Leave the whole group out to make the file a pool-only base that other "
                    + "files inherit from through Parent.")
            .add()
            // Per-world kill-switch: false = no mob scaling in matching worlds (residue is stripped).
            .append(new KeyedCodec<>("Enabled", Codec.BOOLEAN, false),
                    (w, v) -> w.enabled = v, w -> w.enabled)
            .add()
            // Per-world pace: how strong every mob here is, in place of the server's own numbers.
            .append(new KeyedCodec<>("Pace", Pace.CODEC, false),
                    (w, v) -> w.pace = v, w -> w.pace)
            .documentation("How strong every monster of this world is, as a multiple of the base game's: its health"
                    + " and its hits. It takes the place of the server's own Pace here; it does not multiply it.")
            .add()
            .append(new KeyedCodec<>("Land", Codec.STRING, false),
                    (w, v) -> w.land = v, w -> w.land)
            .documentation("The land this world counts as when its special monsters roll, by the game's own name for"
                    + " it (Emerald_Wilds, Howling_Sands, Whisperfrost_Frontiers, Devastated_Lands, Oceans) or a land"
                    + " file a pack ships. Left out, a place has its own land, and a world the game gives none has"
                    + " the first land's special monsters. Where a match file is loaded (the shipped one needs MMO"
                    + " Skill Tree), the land named here also raises these monsters' health and hits, on top of"
                    + " Pace.")
            .add()
            .append(new KeyedCodec<>("Specials", Codec.BOOLEAN, false),
                    (w, v) -> w.specials = v, w -> w.specials)
            .metadata(EditorSchema.defaultValue(true))
            .documentation("Whether special monsters appear in this world. Off, no monster here rolls a tier, a"
                    + " variant or an affix; a roaming boss keeps its tier and has no affix. Left out, the server's"
                    + " own Specials decides.")
            .add()
            .append(new KeyedCodec<>("SpecialChance", Codec.DOUBLE, false),
                    (w, v) -> w.specialChance = v, w -> w.specialChance)
            .documentation("The chance that a hostile monster of this world is special, 0 to 1, in place of its"
                    + " land's.")
            .add()
            .append(new KeyedCodec<>("Tiers", LandAsset.TIERS_CODEC, false),
                    (w, v) -> w.tiers = v, w -> w.tiers)
            .documentation("How this world's special monsters split between the tiers, in place of its land's: each"
                    + " tier's id and its share, 0 or more. A tier left out never appears here. Numbers only.")
            .add()
            // Per-world zone HUD overlay (every leaf).
            .append(new KeyedCodec<>("ZoneHud", Hud.CODEC, false),
                    (w, v) -> w.zoneHud = v, w -> w.zoneHud)
            .add()
            // Per-world mob-inspector HUD overlay (every leaf).
            .append(new KeyedCodec<>("InspectorHud", InspectorHud.CODEC, false),
                    (w, v) -> w.inspectorHud = v, w -> w.inspectorHud)
            .add()
            // Per-world rarity/variant/affix pool control.
            .append(new KeyedCodec<>("Pool", Pool.CODEC, false),
                    (w, v) -> w.pool = v, w -> w.pool)
            .add()
            // Per-world party rule (every leaf): how a roaming boss here grows with the players fighting it.
            .append(new KeyedCodec<>("Party", Party.CODEC, false),
                    (w, v) -> w.party = v, w -> w.party)
            .add()
            .build();

    @Nullable private WorldSelector where;
    @Nullable private Boolean enabled;
    @Nullable private Pace pace;
    @Nullable private String land;
    @Nullable private Boolean specials;
    @Nullable private Double specialChance;
    @Nullable private Map<String, Double> tiers;
    @Nullable private Hud zoneHud;
    @Nullable private InspectorHud inspectorHud;
    @Nullable private Pool pool;
    @Nullable private Party party;

    public WorldSettings() {
    }

    @Nullable public WorldSelector getWhere() { return where; }
    @Nullable public Boolean getEnabled() { return enabled; }
    @Nullable public Pace getPace() { return pace; }
    @Nullable public String getLand() { return land; }
    @Nullable public Boolean getSpecials() { return specials; }
    @Nullable public Double getSpecialChance() { return specialChance; }
    @Nullable public Map<String, Double> getTiers() { return tiers; }
    @Nullable public Hud getZoneHud() { return zoneHud; }
    @Nullable public InspectorHud getInspectorHud() { return inspectorHud; }
    @Nullable public Pool getPool() { return pool; }
    @Nullable public Party getParty() { return party; }

    /**
     * True when this body says which worlds it applies to, so it is a RULE rather than a pool-only
     * base. The test is deliberately {@link WorldSelector#isBlank()} rather than a null check: an
     * author who writes {@code "Where": {}} while restructuring a file means the same thing as one
     * who left the group out, and an empty selector can never match anything anyway, so treating
     * the two differently would only produce a rule that silently applies nowhere.
     */
    public boolean isMatchable() {
        return where != null && !where.isBlank();
    }

    /**
     * This body's selector, or an EMPTY one for a pool-only base - so a caller can score it without
     * a null check, since an empty selector matches no world.
     */
    @Nonnull
    public WorldSelector selector() {
        WorldSelector authored = where;
        return authored == null ? WorldSelector.of(null, null, null) : authored;
    }

    /**
     * The first authored {@code Where.Match} pattern, or {@code null}: the one-word handle a listing or
     * a test reaches for when a rule is known by its lead pattern. The admin editor edits the whole
     * list, so this is a read-side convenience only.
     */
    @Nullable
    public String firstMatchPattern() {
        return first(where == null ? null : where.getMatch());
    }

    /**
     * A short one-line rendering of {@code Where} for a listing: the first authored value from
     * whichever of its three lists are present, the two that hold no name pattern to match labelled
     * in the reader's language, so a config key is never mistaken for a pattern. A dash when none of
     * the three is authored; a caller renders a pool-only base ({@link #isMatchable}) in its own
     * words. It may nest as a param of another message.
     */
    @Nonnull
    public Message whereSummary() {
        WorldSelector selector = selector();
        List<Message> parts = new ArrayList<>();
        String config = first(selector.getGameplayConfig());
        if (config != null) {
            parts.add(Msg.keyNamed("mmomobscaling.ui.world.row.config", Map.of("config", config)));
        }
        String match = first(selector.getMatch());
        if (match != null) {
            parts.add(Msg.raw(match));
        }
        String not = first(selector.getExcludeMatch());
        if (not != null) {
            parts.add(Msg.keyNamed("mmomobscaling.ui.world.row.not", Map.of("pattern", not)));
        }
        return parts.isEmpty() ? Msg.raw("-") : MobScalingTextUtil.separated(parts, " ");
    }

    @Nullable
    private static String first(@Nullable String[] values) {
        if (values == null) {
            return null;
        }
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value.trim();
            }
        }
        return null;
    }

    /**
     * Per-world rarity / variant / affix pool control - one cohesive nested group of three
     * sub-groups (the schema-design rule: a new pool knob lands INSIDE its axis group).
     * Allow/deny are id lists (deny WINS over allow; an absent/empty allow = allow-all); the id
     * lists REPLACE wholesale on {@code Parent} inherit (child list wins whole). Deliberately NOT
     * weight-maps - weights belong in the per-rarity/variant/affix assets; the per-world dials are
     * gates + a variant chance scale + extra affix slots.
     */
    public static final class Pool {
        public static final BuilderCodec<Pool> CODEC = BuilderCodec.builder(Pool.class, Pool::new)
                // Which rarity tiers may roll in this world (e.g. an Elite+-only dungeon).
                .append(new KeyedCodec<>("Rarities", IdGate.CODEC, false),
                        (p, v) -> p.rarities = v, p -> p.rarities)
                .add()
                // Which variant overlays may roll + a per-world scale on their absolute chances.
                .append(new KeyedCodec<>("Variants", VariantGate.CODEC, false),
                        (p, v) -> p.variants = v, p -> p.variants)
                .add()
                // Which affixes may roll + extra per-world affix slots.
                .append(new KeyedCodec<>("Affixes", AffixGate.CODEC, false),
                        (p, v) -> p.affixes = v, p -> p.affixes)
                .add()
                .build();

        @Nullable private IdGate rarities;
        @Nullable private VariantGate variants;
        @Nullable private AffixGate affixes;

        @Nullable public IdGate getRarities() { return rarities; }
        @Nullable public VariantGate getVariants() { return variants; }
        @Nullable public AffixGate getAffixes() { return affixes; }
    }

    /** An id allow/deny gate: {@code Deny} wins over {@code Allow}; an absent/empty allow = allow-all. */
    public static class IdGate {
        public static final BuilderCodec<IdGate> CODEC = BuilderCodec.builder(IdGate.class, IdGate::new)
                .append(new KeyedCodec<>("Allow", Codec.STRING_ARRAY, false),
                        (g, v) -> g.allow = v, g -> g.allow)
                .add()
                .append(new KeyedCodec<>("Deny", Codec.STRING_ARRAY, false),
                        (g, v) -> g.deny = v, g -> g.deny)
                .add()
                .build();

        @Nullable protected String[] allow;
        @Nullable protected String[] deny;

        @Nullable public String[] getAllow() { return allow; }
        @Nullable public String[] getDeny() { return deny; }
    }

    /** The variant gate: allow/deny plus a per-world multiplier on the variants' absolute chances. */
    public static final class VariantGate extends IdGate {
        public static final BuilderCodec<VariantGate> CODEC = BuilderCodec
                .builder(VariantGate.class, VariantGate::new)
                .append(new KeyedCodec<>("Allow", Codec.STRING_ARRAY, false),
                        (g, v) -> g.allow = v, g -> g.allow)
                .add()
                .append(new KeyedCodec<>("Deny", Codec.STRING_ARRAY, false),
                        (g, v) -> g.deny = v, g -> g.deny)
                .add()
                // Scales every eligible variant's absolute roll chance in this world (>= 0; 1.0 neutral).
                .append(new KeyedCodec<>("ChanceMultiplier", Codec.DOUBLE, false),
                        (g, v) -> g.chanceMultiplier = v, g -> g.chanceMultiplier)
                .add()
                .build();

        @Nullable private Double chanceMultiplier;

        @Nullable public Double getChanceMultiplier() { return chanceMultiplier; }
    }

    /** The affix gate: allow/deny plus extra per-world affix slots stacked on the rarity/variant slots. */
    public static final class AffixGate extends IdGate {
        public static final BuilderCodec<AffixGate> CODEC = BuilderCodec
                .builder(AffixGate.class, AffixGate::new)
                .append(new KeyedCodec<>("Allow", Codec.STRING_ARRAY, false),
                        (g, v) -> g.allow = v, g -> g.allow)
                .add()
                .append(new KeyedCodec<>("Deny", Codec.STRING_ARRAY, false),
                        (g, v) -> g.deny = v, g -> g.deny)
                .add()
                // Additive extra affix slots rolled in this world (>= 0), on top of rarity/variant slots.
                .append(new KeyedCodec<>("ExtraSlots", Codec.INTEGER, false),
                        (g, v) -> g.extraSlots = v, g -> g.extraSlots)
                .add()
                .build();

        @Nullable private Integer extraSlots;

        @Nullable public Integer getExtraSlots() { return extraSlots; }
    }
}
