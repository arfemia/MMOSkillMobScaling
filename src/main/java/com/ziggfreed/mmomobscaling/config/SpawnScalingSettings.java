package com.ziggfreed.mmomobscaling.config;

import java.util.Map;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.ziggfreed.mmomobscaling.scaling.Pace;
import com.ziggfreed.mmomobscaling.scaling.PartyRule;

/**
 * The spawn-time settings surface a mob-scaling spawn resolves against - the exact getters the roll,
 * {@code LandResolver.landFor}, {@link LandConfig#tableFor} and the HUD tick read per world. {@link MobScalingConfig}
 * implements it (the GLOBAL folded values); {@code MobScalingConfig.spawnSettingsFor(worldName)}
 * returns a per-world OVERLAY view ({@link ResolvedWorldSettings}) for a world matched by a
 * {@code Worlds/*.json} rule (1.0.2), or the config itself when nothing matches (zero-alloc
 * common case).
 *
 * <p>This is the ONLY seam the per-world overlay flows through: the resolver + roll take a
 * {@code SpawnScalingSettings} rather than the {@code MobScalingConfig} singleton, so an authored
 * world file tunes a dungeon's kill-switch / land / special monsters /
 * pace / HUD placement and visibility /
 * rarity-variant-affix pool without touching the global config.
 */
public interface SpawnScalingSettings {

    /**
     * The per-world kill-switch (1.0.2; absorbs the removed hyMMO {@code WorldRules.MobScaling.Enabled}):
     * {@code false} = no mob scaling in this world (the spawn hook strips residue instead of scaling).
     * The GLOBAL view returns the folded {@code Enabled}.
     */
    boolean isWorldScalingEnabled();

    /**
     * The land this world's file says it counts as; {@code null} when it says none (always, for the global view),
     * and a place's own land then stands.
     */
    @Nullable
    String land();

    /** Whether any mob rolls a tier, a variant or a trait here; a forced tier (a roaming boss's) stands either way. */
    boolean specials();

    /** The world file's own special chance, over its land's; {@code null} when it writes none. */
    @Nullable
    Double specialChance();

    /** The world file's own tier shares, over its land's; {@code null} when it writes none. */
    @Nullable
    Map<String, Double> tiers();

    /**
     * Whether the zone card shows in this world (1.0.2). A per-world {@code false} HIDES the
     * HUD where the global is on; a per-world {@code true} cannot re-enable a globally-off HUD (the
     * global early-out is kept as the cheap fast path - documented limitation).
     */
    boolean isZoneHudEnabled();

    /** Whether the mob-inspector HUD shows in this world (1.0.2; same hide-only semantics as the zone HUD). */
    boolean isInspectorHudEnabled();

    /**
     * The zone card's corner preset name in this world ({@code HudPosition.parse} vocabulary;
     * a blank or unknown name falls back to the HUD's own default corner).
     */
    @Nonnull
    String getZoneHudPosition();

    /** Pixel offset of the zone card from its anchored horizontal edge in this world. */
    int getZoneHudOffsetX();

    /** Pixel offset of the zone card from its anchored vertical edge in this world. */
    int getZoneHudOffsetY();

    /** Whether the zone card may name the zone (and biome, when keyed) here; without a name it hides. */
    boolean isZoneShowLocationName();

    /** Lang-key prefix the biome name is looked up under in this world (blank = no biome line). */
    @Nonnull
    String getBiomeNameKeyPrefix();

    /** The mob-inspector HUD's corner preset name in this world (same vocabulary and fallback as the zone card). */
    @Nonnull
    String getInspectorHudPosition();

    /** Pixel offset of the mob-inspector HUD from its anchored horizontal edge in this world. */
    int getInspectorHudOffsetX();

    /** Pixel offset of the mob-inspector HUD from its anchored vertical edge in this world. */
    int getInspectorHudOffsetY();

    /** Crosshair-target search radius in blocks for the inspector raycast in this world (kept to a sane band). */
    double getInspectorRangeBlocks();

    /** Whether the inspector card shows the target's generated portrait in this world. */
    boolean isInspectorPortraitEnabled();

    /** Whether a rarity tier may roll in this world ({@code Pool.Rarities} allow/deny; deny wins). */
    boolean isRarityAllowed(@Nonnull String rarityId);

    /** Whether a variant overlay may roll in this world ({@code Pool.Variants} allow/deny; deny wins). */
    boolean isVariantAllowed(@Nonnull String variantId);

    /** Whether an affix may roll in this world ({@code Pool.Affixes} allow/deny; deny wins). */
    boolean isAffixAllowed(@Nonnull String affixId);

    /** Per-world multiplier on every eligible variant's absolute roll chance ({@code >= 0}; 1.0 neutral). */
    double getVariantChanceMultiplier();

    /** Extra per-world affix slots stacked on the rarity/variant slots ({@code >= 0}). */
    int getExtraAffixSlots();

    /**
     * How strong a mob of this world is ({@code Pace}, each number per world): the multipliers on the base game's
     * health and hits, before a rarity's or a variant's step. The spawn's one strength input besides those two.
     */
    @Nonnull
    Pace pace();

    /**
     * The party rule for this world ({@code Party}, every leaf per world): how a mob's health grows with the players
     * standing near it the first time it turns on one of them. A per-world {@code Enabled: false} keeps a world (a
     * dungeon that sizes its foes by party itself) out of it.
     */
    @Nonnull
    PartyRule partyRule();
}
