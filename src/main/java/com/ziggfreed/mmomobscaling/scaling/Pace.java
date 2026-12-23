package com.ziggfreed.mmomobscaling.scaling;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * How strong every scaled monster is, as two multipliers on the base game's own: {@link #health} on its maximum
 * health, {@link #damage} on each hit it deals. 1 is the base game's monster. Always inside
 * {@link StrengthRange#PACE}.
 *
 * <p>The settings fold starts at {@link #BASE_GAME} and lays each file over it with {@link #with}: the jar's
 * {@code Settings/Default.json}, the active preset, the owner's file, then a world file.
 *
 * @param health the multiplier on a monster's maximum health
 * @param damage the multiplier on every hit it deals
 */
public record Pace(double health, double damage) {

    /** The base game's monsters, untouched. */
    public static final Pace BASE_GAME = new Pace(1.0, 1.0);

    public Pace {
        health = StrengthRange.PACE.hold(health, 1.0);
        damage = StrengthRange.PACE.hold(damage, 1.0);
    }

    /** This pace with each number a file authors in place of its own; an absent one, or one that is no number, keeps it. */
    @Nonnull
    public Pace with(@Nullable Double authoredHealth, @Nullable Double authoredDamage) {
        return new Pace(StrengthRange.PACE.hold(authoredHealth, health),
                StrengthRange.PACE.hold(authoredDamage, damage));
    }
}
