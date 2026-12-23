package com.ziggfreed.mmomobscaling.asset;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.assetstore.AssetExtraInfo;
import com.hypixel.hytale.assetstore.codec.AssetBuilderCodec;
import com.hypixel.hytale.assetstore.map.DefaultAssetMap;
import com.hypixel.hytale.assetstore.map.JsonAssetWithMap;
import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageCause;
import com.hypixel.hytale.server.core.modules.entitystats.asset.EntityStatType;
import com.ziggfreed.common.asset.EditorSchema;
import com.ziggfreed.common.codec.InheritMapCodec;
import com.ziggfreed.common.progress.gate.GateSpec;
import com.ziggfreed.mmomobscaling.match.MatchRule;

/**
 * What the lands' monsters answer of a trained fighter, loaded from {@code Server/MmoMobScaling/Matches/<id>.json}:
 * which stats of the loaded talent trees raise monsters' health and hits, how much of each, and each land's share. The
 * figures themselves are worked out from the trees ({@code match/MatchTable}), so a talent change needs no edit here.
 *
 * <p>Every leaf is an inherited one, so an owner's entry in {@code mods/MmoMobScaling/matches.json}
 * ({@code config/MatchOwnerLayer}) changes only what it writes, a land of {@code Lands} included. The store is gated:
 * a file whose {@code Requires} names a mod this server lacks never loads ({@code asset/MobScalingAssetRegistrar}).
 *
 * <p>JSON shape:
 * <pre>{@code
 * { "Requires": { "Factors": [ { "Factor": "hytale:mod_installed", "Param": "Group:Name", "Min": 1 } ] },
 *   "Enabled": true, "Companions": true,
 *   "Health": { "AnswerStat": "Some_Stat", "Crit": true, "Share": 0.5 },
 *   "Hits": { "AnswerStat": "Other_Stat", "Share": 0.5, "ResistCauses": [ "Physical" ] },
 *   "Lands": { "Howling_Sands": 0.5 } }
 * }</pre>
 */
public final class MatchAsset implements JsonAssetWithMap<String, DefaultAssetMap<String, MatchAsset>> {

    /** What the Asset Editor says beside the file-level {@code Requires} of a store of this mod that is gated. */
    static final String REQUIRES_DOCUMENTATION = "The mod this file needs. Only a plain condition at the top level of"
            + " Factors is read, { \"Factor\": \"hytale:mod_installed\", \"Param\": \"Group:Name\", \"Min\": 1 }: on a"
            + " server without that mod the file is not there at all, and an owner's entry for it does nothing. Its"
            + " mirror, \"Max\": 0 in place of \"Min\": 1, keeps the file out where that mod is installed. An owner's"
            + " entry may carry a Requires of its own, read the same way: where it fails, that file is out. Any"
            + " other condition, and any group (AllOf, AnyOf, Not), is ignored.";

    private String id;
    private AssetExtraInfo.Data data;

    @Nullable private GateSpec requires;
    @Nullable private Boolean enabled;
    @Nullable private Boolean companions;
    @Nullable private Health health;
    @Nullable private Hits hits;
    @Nullable private Map<String, Double> lands;

    public static final AssetBuilderCodec<String, MatchAsset> CODEC = AssetBuilderCodec.builder(
                    MatchAsset.class,
                    MatchAsset::new,
                    Codec.STRING,
                    (a, id) -> a.id = id,
                    a -> a.id,
                    (a, extra) -> a.data = extra,
                    a -> a.data)
            .appendInherited(new KeyedCodec<>("Requires", GateSpec.CODEC, false),
                    (a, v) -> a.requires = v, a -> a.requires, (a, p) -> a.requires = p.requires)
            .documentation(REQUIRES_DOCUMENTATION)
            .add()
            .appendInherited(new KeyedCodec<>("Enabled", Codec.BOOLEAN, false),
                    (a, v) -> a.enabled = v, a -> a.enabled, (a, p) -> a.enabled = p.enabled)
            .metadata(EditorSchema.defaultValue(true))
            .documentation("Whether this file counts. False, and no monster takes anything from it.")
            .add()
            .appendInherited(new KeyedCodec<>("Companions", Codec.BOOLEAN, false),
                    (a, v) -> a.companions = v, a -> a.companions, (a, p) -> a.companions = p.companions)
            .metadata(EditorSchema.defaultValue(true))
            .documentation("Whether a hand-made fight's boss takes this match too, where the fight lets Mob Scaling"
                    + " scale him (Scale.Companion in his encounter binding). False leaves him at the server's Pace;"
                    + " every other monster still takes the match.")
            .add()
            .appendInherited(new KeyedCodec<>("Health", Health.CODEC, false),
                    (a, v) -> a.health = v, a -> a.health, (a, p) -> a.health = p.health)
            .documentation("What monsters' health answers: how much harder a trained fighter's swings hit. Left out,"
                    + " their health answers nothing.")
            .add()
            .appendInherited(new KeyedCodec<>("Hits", Hits.CODEC, false),
                    (a, v) -> a.hits = v, a -> a.hits, (a, p) -> a.hits = p.hits)
            .documentation("What monsters' hits answer: how much more a trained fighter can take. Left out, their hits"
                    + " answer nothing.")
            .add()
            .appendInherited(new KeyedCodec<>("Lands", new InheritMapCodec<>(Codec.DOUBLE).documented(
                            "Each land by its file name under Lands, and its share.",
                            "This land's share of the match, 0 to 1: 0 answers nothing and 1 all of it."), false),
                    (a, v) -> a.lands = v, a -> a.lands, (a, p) -> a.lands = p.lands)
            .documentation("Each land's share of the match, 0 to 1, by the land's own name (Howling_Sands): 0 answers"
                    + " nothing and 1 all of it. A land left out takes no match, and neither does a place in no land."
                    + " A dungeon takes the land its world file names.")
            .add()
            .build();

    public MatchAsset() {
    }

    @Override
    public String getId() {
        return id;
    }

    /** The mod gate; null when the file writes none and loads everywhere. */
    @Nullable
    public GateSpec requires() {
        return requires;
    }

    /** Whether the file counts; true unless it says otherwise. */
    public boolean isEnabled() {
        return enabled == null || enabled;
    }

    /** {@code Health.Share} as written; null when absent. */
    @Nullable
    public Double getHealthShare() {
        return health == null ? null : health.share;
    }

    /** {@code Hits.Share} as written; null when absent. */
    @Nullable
    public Double getHitsShare() {
        return hits == null ? null : hits.share;
    }

    /** The lands' shares as written, by land as written; empty when absent. */
    @Nonnull
    public Map<String, Double> getLands() {
        return lands == null ? Map.of() : lands;
    }

    /** This file under {@code spelling} as the table reads it: every share held, an absent one 0. */
    @Nonnull
    public MatchRule toRule(@Nonnull String spelling) {
        return new MatchRule(spelling, companions == null || companions,
                health == null ? "" : text(health.answerStat),
                health != null && Boolean.TRUE.equals(health.crit), number(getHealthShare()),
                hits == null ? "" : text(hits.answerStat), number(getHitsShare()),
                hits == null ? List.of() : hits.causes(), getLands());
    }

    @Nonnull
    private static String text(@Nullable String authored) {
        return authored == null ? "" : authored.trim();
    }

    private static double number(@Nullable Double authored) {
        return authored == null ? 0.0 : authored;
    }

    /** What monsters' health answers. Every leaf is a nullable wrapper, so an absent key reads as absent. */
    public static final class Health {
        public static final BuilderCodec<Health> CODEC = BuilderCodec.builder(Health.class, Health::new)
                .appendInherited(new KeyedCodec<>("AnswerStat", Codec.STRING, false),
                        (h, v) -> h.answerStat = v, h -> h.answerStat, (h, p) -> h.answerStat = p.answerStat)
                .metadata(EditorSchema.assetRef(EntityStatType.class))
                .documentation("The stat to answer, in percent points on a swing. Every talent track whose own points"
                        + " grant it counts, and the middle one of them sets the figure. Left out, health answers"
                        + " nothing.")
                .add()
                .appendInherited(new KeyedCodec<>("Crit", Codec.BOOLEAN, false),
                        (h, v) -> h.crit = v, h -> h.crit, (h, p) -> h.crit = p.crit)
                .metadata(EditorSchema.defaultValue(false))
                .documentation("Whether each track's critical hits count too: its CritChance and its CritDamage.")
                .add()
                .appendInherited(new KeyedCodec<>("Share", Codec.DOUBLE, false),
                        (h, v) -> h.share = v, h -> h.share, (h, p) -> h.share = p.share)
                .metadata(EditorSchema.defaultValue(0.0))
                .documentation("How much of what talents add monsters' health answers, 0 to 1. At 1, in a land with a"
                        + " full share, a trained fighter's swings fell a monster as fast as an untrained one's fell"
                        + " the same monster without the match.")
                .add()
                .build();

        @Nullable private String answerStat;
        @Nullable private Boolean crit;
        @Nullable private Double share;
    }

    /** What monsters' hits answer. Every leaf is a nullable wrapper, so an absent key reads as absent. */
    public static final class Hits {
        public static final BuilderCodec<Hits> CODEC = BuilderCodec.builder(Hits.class, Hits::new)
                .appendInherited(new KeyedCodec<>("AnswerStat", Codec.STRING, false),
                        (h, v) -> h.answerStat = v, h -> h.answerStat, (h, p) -> h.answerStat = p.answerStat)
                .metadata(EditorSchema.assetRef(EntityStatType.class))
                .documentation("The stat to answer, against that stat's own maximum: Health is the player's health."
                        + " Every talent track whose own points grant it counts, the middle one when there are"
                        + " several. Left out, hits answer nothing.")
                .add()
                .appendInherited(new KeyedCodec<>("Share", Codec.DOUBLE, false),
                        (h, v) -> h.share = v, h -> h.share, (h, p) -> h.share = p.share)
                .metadata(EditorSchema.defaultValue(0.0))
                .documentation("How much of what talents add monsters' hits answer, 0 to 1, the resistances of"
                        + " ResistCauses included.")
                .add()
                .appendInherited(new KeyedCodec<>("ResistCauses", Codec.STRING_ARRAY, false),
                        (h, v) -> h.resistCauses = v, h -> h.resistCauses, (h, p) -> h.resistCauses = p.resistCauses)
                .metadata(EditorSchema.assetRef(DamageCause.class))
                .documentation("The damage causes whose own resistance (DamageResist_Physical for Physical) counts as"
                        + " well, from the same tracks. A hit of one of these causes, by its exact name, answers its"
                        + " resistance too; every other hit answers AnswerStat alone.")
                .add()
                .build();

        @Nullable private String answerStat;
        @Nullable private Double share;
        @Nullable private String[] resistCauses;

        /** The causes named, trimmed, each once whatever its case. */
        @Nonnull
        private List<String> causes() {
            List<String> out = new ArrayList<>();
            if (resistCauses != null) {
                for (String cause : resistCauses) {
                    String name = text(cause);
                    if (!name.isEmpty() && out.stream().noneMatch(name::equalsIgnoreCase)) {
                        out.add(name);
                    }
                }
            }
            return out;
        }
    }
}
