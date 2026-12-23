package com.ziggfreed.mmomobscaling.affix;

import java.util.List;
import java.util.Locale;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * A resolved mob AFFIX (the runtime model decoded from a {@code Server/MmoMobScaling/Affixes/*.json}
 * {@link com.ziggfreed.mmomobscaling.asset.AffixAsset}). Immutable, pure data.
 *
 * <p><b>Native-asset-first:</b> a stat-shaped affix's magnitude lives in the native {@link #effectId}
 * {@code EntityEffect} (Armored = {@code DamageResistance}, Swift = {@code HorizontalSpeedMultiplier}, Stalwart =
 * no knockback), applied via {@code addInfiniteEffect} at spawn - zero Java. An affix adds nothing to the mob's own
 * health or base hits. A {@link #kind} of {@code BEHAVIORAL}/{@code HYBRID} dispatches to a mod-side
 * {@link AffixBehavior} by {@link #behaviorId} for the per-hit policy the engine has no native hook for
 * (Vampiric lifesteal; the Freezing and Venomous on-hit triggers). An affix with a {@link #cry} gives its mob a
 * telegraphed war cry that rallies the creatures around it ({@link AffixCry}; Rallying is the shipped one): its whole
 * behaviour is that authored group, so it needs no {@code BehaviorId}.
 */
public record Affix(
        @Nonnull String id,
        @Nonnull String displayNameKey,
        @Nonnull String descriptionKey,
        @Nullable String effectId,
        double spawnWeight,
        double minDifficulty,
        @Nonnull List<String> allowedRarities,
        @Nonnull List<String> allowedVariants,
        @Nonnull String kind,
        @Nullable String behaviorId,
        boolean resistanceBearing,
        @Nullable String iconItemId,
        @Nullable String iconTexturePath,
        @Nullable AffixCry cry) {

    /** Affix kinds. STAT = pure native effect; BEHAVIORAL = mod-side on-hit; HYBRID = native effect + on-hit trigger. */
    public static final String KIND_STAT = "STAT";
    public static final String KIND_BEHAVIORAL = "BEHAVIORAL";
    public static final String KIND_HYBRID = "HYBRID";

    public Affix {
        allowedRarities = List.copyOf(allowedRarities);
        allowedVariants = List.copyOf(allowedVariants);
    }

    /**
     * Every field but the war cry ({@link #cry}, absent): the shape of an affix that does not cry, which every
     * pre-cry call site (tests and the roll paths) builds.
     */
    public Affix(@Nonnull String id, @Nonnull String displayNameKey, @Nonnull String descriptionKey,
            @Nullable String effectId, double spawnWeight, double minDifficulty,
            @Nonnull List<String> allowedRarities, @Nonnull List<String> allowedVariants, @Nonnull String kind,
            @Nullable String behaviorId, boolean resistanceBearing, @Nullable String iconItemId,
            @Nullable String iconTexturePath) {
        this(id, displayNameKey, descriptionKey, effectId, spawnWeight, minDifficulty, allowedRarities,
                allowedVariants, kind, behaviorId, resistanceBearing, iconItemId, iconTexturePath, null);
    }

    /** True when this affix gives its mob a war cry ({@link AffixCry}) that does something. */
    public boolean cries() {
        return cry != null && cry.rallies();
    }

    /**
     * Convenience constructor without an {@code allowedVariants} gate (defaults to {@code []} = this affix is
     * NOT granted by any variant, only by a rarity via {@code allowedRarities}) or a display icon; the codec
     * {@link com.ziggfreed.mmomobscaling.asset.AffixAsset#toAffix()} uses the full constructor.
     */
    public Affix(@Nonnull String id, @Nonnull String displayNameKey, @Nonnull String descriptionKey,
            @Nullable String effectId, double spawnWeight, double minDifficulty,
            @Nonnull List<String> allowedRarities, @Nonnull String kind, @Nullable String behaviorId,
            boolean resistanceBearing) {
        this(id, displayNameKey, descriptionKey, effectId, spawnWeight, minDifficulty, allowedRarities,
                List.of(), kind, behaviorId, resistanceBearing, null, null, null);
    }

    /** Convenience constructor with an icon but the pre-variant gate list order (adds {@code allowedVariants}). */
    public Affix(@Nonnull String id, @Nonnull String displayNameKey, @Nonnull String descriptionKey,
            @Nullable String effectId, double spawnWeight, double minDifficulty,
            @Nonnull List<String> allowedRarities, @Nonnull String kind, @Nullable String behaviorId,
            boolean resistanceBearing, @Nullable String iconItemId, @Nullable String iconTexturePath) {
        this(id, displayNameKey, descriptionKey, effectId, spawnWeight, minDifficulty, allowedRarities,
                List.of(), kind, behaviorId, resistanceBearing, iconItemId, iconTexturePath, null);
    }

    /** True when this affix authors a chip icon (an item id or a texture path) for the inspector HUD. */
    public boolean hasIcon() {
        return (iconItemId != null && !iconItemId.isBlank())
                || (iconTexturePath != null && !iconTexturePath.isBlank());
    }

    /** True when this affix may roll on the given rarity id. A wildcard {@code "*"} allows all; {@code []} allows none. */
    public boolean allowsRarity(@Nonnull String rarityId) {
        return matches(allowedRarities, rarityId);
    }

    /**
     * True when this affix may be granted by the given VARIANT id. A wildcard {@code "*"} allows any variant;
     * an empty list (the default) allows NONE - an affix is variant-granted only when it opts in via
     * {@code AllowedVariants}, so the shipped rarity affixes never leak onto a variant's slots.
     */
    public boolean allowsVariant(@Nonnull String variantId) {
        return matches(allowedVariants, variantId);
    }

    private static boolean matches(@Nonnull List<String> ids, @Nonnull String want) {
        String w = want.toLowerCase(Locale.ROOT);
        for (String id : ids) {
            if ("*".equals(id) || id.toLowerCase(Locale.ROOT).equals(w)) {
                return true;
            }
        }
        return false;
    }
}
