package com.ziggfreed.mmomobscaling.scaling;

import javax.annotation.Nonnull;

/**
 * The FROZEN scaling result for one mob: its rarity, variant and affix identity + the multipliers
 * everything downstream reads. Computed ONCE at spawn by {@link MobStrength} and stamped on the
 * mob's {@code ScaledMobComponent}; there is zero per-tick recompute. The roll writes {@link #hpMult} onto the
 * mob's maximum health, the hit step multiplies every hit it deals by {@link #outDmgMult} and by the {@link #match} for
 * the hit's cause ({@link MobStrength#hitFor}), the effect-apply reads
 * {@link #rarityId}/{@link #affixIds} to resolve the native aura + affix effects, the death path reads
 * {@link #lootMult}, and the caster arm gates on {@link #rarityId} and {@link #scope}.
 *
 * <p>{@link #hpMult} is the mob's health against one player, the {@link #match}'s health already in it. What the
 * players who have hurt a roaming boss add is the component's ({@code ScaledMobComponent.healthMult}), never folded in
 * here. {@link #outDmgMult} has no match in it, since that differs by the hit's cause.
 *
 * <p>No kill-reward multiplier lives here: kill XP follows a mob's maximum health (R610), which already carries
 * its rarity, and a roaming boss's extra health for its players.
 *
 * <p>Pure data (no engine coupling); {@code affixIds} identity-compares in record equality, which is fine since
 * results are never used as map keys.
 */
public record MobScaleResult(
        @Nonnull String rarityId,
        @Nonnull String variantId,
        @Nonnull String[] affixIds,
        float hpMult,
        float outDmgMult,
        float lootMult,
        byte scope,
        @Nonnull LandMatch match) {

    /** Classification scope: a normal hostile mob. */
    public static final byte SCOPE_HOSTILE = 0;
    /** Classification scope: a boss (its tier is forced, or its own fight raised it). */
    public static final byte SCOPE_BOSS = 1;

    /** True when a non-plain rarity was rolled/forced (an empty id means plain). */
    public boolean hasRarity() {
        return !rarityId.isEmpty();
    }

    /** True when a variant overlay was rolled (an empty id means no variant). */
    public boolean hasVariant() {
        return !variantId.isEmpty();
    }

    /** True when at least one affix is present. */
    public boolean hasAffixes() {
        return affixIds.length > 0;
    }
}
