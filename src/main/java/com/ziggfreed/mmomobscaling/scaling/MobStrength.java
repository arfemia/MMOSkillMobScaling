package com.ziggfreed.mmomobscaling.scaling;

import java.util.List;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.ziggfreed.mmomobscaling.affix.Affix;
import com.ziggfreed.mmomobscaling.rarity.Rarity;
import com.ziggfreed.mmomobscaling.variant.Variant;

/**
 * How strong a monster is: the base game's monster times the owner's {@link Pace}, times the fixed {@link Step} of its
 * rarity and of its variant, times the {@link LandMatch} of the land it stands in. Pure and engine-free; worked out
 * once, at the roll, into the frozen {@link MobScaleResult}.
 *
 * <ul>
 *   <li>health = {@code Pace.Health} x the rarity's {@code Step.Health} x the variant's {@code Step.Health} x the
 *       match's health</li>
 *   <li>a hit = {@code Pace.Damage} x the rarity's {@code Step.Hits} x the variant's {@code Step.Hits} x the match for
 *       the hit's own damage cause ({@link #hitFor})</li>
 *   <li>loot passes = the rarity's {@code Multipliers.Loot} x the variant's</li>
 * </ul>
 *
 * <p>An affix ({@link Affix}) adds nothing here: it works through its own effect or behaviour. The match is the one
 * factor that reads where the monster stands, and it is {@link LandMatch#NONE} unless a match file is loaded; no other
 * part of its land moves its strength. The players who have hurt a roaming boss multiply its health alone, through
 * {@link #healthWithParty}, and never enter the frozen result. Kill XP follows the monster's maximum health (R610), so
 * no reward factor is worked out here.
 */
public final class MobStrength {

    private MobStrength() {
    }

    /** The health multiplier of a monster with these two steps ({@link Step#NONE} for a tier or variant it lacks). */
    public static double health(@Nonnull Pace pace, @Nonnull Step rarity, @Nonnull Step variant,
            @Nonnull LandMatch match) {
        return pace.health() * held(rarity.health()) * held(variant.health()) * match.health();
    }

    /**
     * The health multiplier of a monster several players fight: its own ({@code solo}'s) times {@code partyShare}, what
     * the players who have hurt it make of it ({@link PartyRule#healthShare}; 1 for every monster but a roaming boss).
     */
    public static double healthWithParty(@Nonnull MobScaleResult solo, double partyShare) {
        return solo.hpMult() * partyShare;
    }

    /** The multiplier on every hit of a monster with these two steps, before the match for the hit's cause. */
    public static double hits(@Nonnull Pace pace, @Nonnull Step rarity, @Nonnull Step variant) {
        return pace.damage() * held(rarity.hits()) * held(variant.hits());
    }

    /**
     * The whole multiplier on one hit of a monster: its own times the match for {@code causeId}, the hit's damage cause
     * (null when it could not be read).
     */
    public static double hitFor(@Nonnull MobScaleResult scale, @Nullable String causeId) {
        return scale.outDmgMult() * scale.match().hitFor(causeId);
    }

    /**
     * The frozen result of a rolled monster. A null {@code rarity} and {@code variant} and no
     * {@code affixes} is a plain monster, at the pace and the match alone; a variant may sit on a plain one
     * ("Horrific Spider").
     */
    @Nonnull
    public static MobScaleResult of(@Nonnull Pace pace, @Nullable Rarity rarity, @Nullable Variant variant,
            @Nonnull LandMatch match, @Nonnull List<Affix> affixes, byte scope) {
        Step rarityStep = rarity == null ? Step.NONE : rarity.step();
        Step variantStep = variant == null ? Step.NONE : variant.step();
        double loot = (rarity == null ? 1.0 : rarity.lootMult()) * (variant == null ? 1.0 : variant.lootMult());
        return new MobScaleResult(
                rarity == null ? "" : rarity.id(),
                variant == null ? "" : variant.id(),
                affixes.stream().map(Affix::id).toArray(String[]::new),
                (float) health(pace, rarityStep, variantStep, match),
                (float) hits(pace, rarityStep, variantStep),
                (float) loot, scope, match);
    }

    /**
     * The frozen result of an encounter's boss, on the axes its fight's binding row lets this mod scale: {@code pace}
     * and {@code match} and no step, since its role and its fight already make it a boss. An axis the row leaves off
     * stays 1.0.
     *
     * @param health whether the row opts its health in ({@code Scale.Companion.Health})
     * @param damage whether the row opts its hits in ({@code Scale.Companion.Damage})
     */
    @Nonnull
    public static MobScaleResult companion(@Nonnull Pace pace, @Nonnull LandMatch match, boolean health,
            boolean damage, byte scope) {
        LandMatch opted = match.only(health, damage);
        return new MobScaleResult("", "", new String[0],
                health ? (float) health(pace, Step.NONE, Step.NONE, opted) : 1f,
                damage ? (float) pace.damage() : 1f, 1f, scope, opted);
    }

    private static double held(double step) {
        return StrengthRange.STEP.hold(step, 1.0);
    }
}
