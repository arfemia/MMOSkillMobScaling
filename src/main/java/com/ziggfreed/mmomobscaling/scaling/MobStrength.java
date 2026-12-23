package com.ziggfreed.mmomobscaling.scaling;

import java.util.List;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.ziggfreed.mmomobscaling.affix.Affix;
import com.ziggfreed.mmomobscaling.rarity.Rarity;
import com.ziggfreed.mmomobscaling.variant.Variant;

/**
 * How strong a monster is: the base game's monster times the owner's {@link Pace}, times the fixed {@link Step} of its
 * rarity and of its variant. Pure and engine-free; worked out once, at the spawn, into the frozen
 * {@link MobScaleResult}.
 *
 * <ul>
 *   <li>health = {@code Pace.Health} x the rarity's {@code Step.Health} x the variant's {@code Step.Health}</li>
 *   <li>hits = {@code Pace.Damage} x the rarity's {@code Step.Hits} x the variant's {@code Step.Hits}</li>
 *   <li>loot passes = the rarity's {@code Multipliers.Loot} x the variant's</li>
 * </ul>
 *
 * <p>A trait ({@link Affix}) adds nothing here: it works through its own effect or behaviour. Where the monster stands
 * adds nothing either; the difficulty the result carries only gates what it may roll. The party in front of it multiplies
 * its health later, on the component ({@code ScaledMobComponent.healthMult}). Kill XP follows the monster's maximum
 * health (R610), so no reward factor is worked out here.
 */
public final class MobStrength {

    private MobStrength() {
    }

    /** The health multiplier of a monster with these two steps ({@link Step#NONE} for a tier or variant it lacks). */
    public static double health(@Nonnull Pace pace, @Nonnull Step rarity, @Nonnull Step variant) {
        return pace.health() * held(rarity.health()) * held(variant.health());
    }

    /** The multiplier on every hit of a monster with these two steps. */
    public static double hits(@Nonnull Pace pace, @Nonnull Step rarity, @Nonnull Step variant) {
        return pace.damage() * held(rarity.hits()) * held(variant.hits());
    }

    /**
     * The frozen result of a monster rolled at {@code difficulty}. A null {@code rarity} and {@code variant} and no
     * {@code affixes} is a plain monster, at the pace alone; a variant may sit on a plain one ("Horrific Spider").
     */
    @Nonnull
    public static MobScaleResult of(@Nonnull Pace pace, @Nullable Rarity rarity, @Nullable Variant variant,
            @Nonnull List<Affix> affixes, double difficulty, byte scope) {
        Step rarityStep = rarity == null ? Step.NONE : rarity.step();
        Step variantStep = variant == null ? Step.NONE : variant.step();
        double loot = (rarity == null ? 1.0 : rarity.lootMult()) * (variant == null ? 1.0 : variant.lootMult());
        return new MobScaleResult((float) difficulty,
                rarity == null ? "" : rarity.id(),
                variant == null ? "" : variant.id(),
                affixes.stream().map(Affix::id).toArray(String[]::new),
                (float) health(pace, rarityStep, variantStep),
                (float) hits(pace, rarityStep, variantStep),
                (float) loot, scope);
    }

    /**
     * The frozen result of an encounter's boss, on the axes its fight's binding row lets this mod scale: {@code pace}
     * and no step, since its role and its fight already make it a boss. An axis the row leaves off stays 1.0.
     *
     * @param health whether the row opts its health in ({@code Scale.Companion.Health})
     * @param damage whether the row opts its hits in ({@code Scale.Companion.Damage})
     */
    @Nonnull
    public static MobScaleResult companion(@Nonnull Pace pace, boolean health, boolean damage, double difficulty,
            byte scope) {
        return new MobScaleResult((float) difficulty, "", "", new String[0],
                health ? (float) pace.health() : 1f, damage ? (float) pace.damage() : 1f, 1f, scope);
    }

    private static double held(double step) {
        return StrengthRange.STEP.hold(step, 1.0);
    }
}
