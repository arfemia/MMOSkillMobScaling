package com.ziggfreed.mmomobscaling.scaling;

import javax.annotation.Nullable;

/**
 * The numbers a strength setting may hold, and the one place an authored number is held to them: {@link #PACE} for
 * the owner's {@link Pace}, {@link #STEP} for a tier's or a variant's {@link Step}, {@link #BOSS_PER_PLAYER} for the
 * {@link PartyRule}'s share, {@link #SHARE} for a match file's shares. {@link #hold} never logs, since it runs on every
 * settings fold and every spawn;
 * {@code config/ScalingContentValidator} asks {@link #holds} once per load and names a value outside its range.
 *
 * @param min the smallest number that counts
 * @param max the largest number that counts
 */
public record StrengthRange(double min, double max) {

    /** {@code Pace.Health} and {@code Pace.Damage}. */
    public static final StrengthRange PACE = new StrengthRange(0.25, 4.0);

    /** {@code Step.Health} and {@code Step.Hits}. */
    public static final StrengthRange STEP = new StrengthRange(0.25, 10.0);

    /** {@code Party.BossPerPlayer}. */
    public static final StrengthRange BOSS_PER_PLAYER = new StrengthRange(0.0, 1.0);

    /** A match file's {@code Health.Share}, {@code Hits.Share} and each of its {@code Lands}. */
    public static final StrengthRange SHARE = new StrengthRange(0.0, 1.0);

    /** {@code authored} held inside this range; {@code otherwise} (held too) when it is absent or not a number. */
    public double hold(@Nullable Double authored, double otherwise) {
        double value = holdsNumber(authored) ? authored : otherwise;
        return Math.max(min, Math.min(max, value));
    }

    /** Whether {@code authored} counts exactly as written: absent, or a number inside this range. */
    public boolean holds(@Nullable Double authored) {
        return authored == null || (authored >= min && authored <= max);
    }

    private static boolean holdsNumber(@Nullable Double authored) {
        return authored != null && !authored.isNaN();
    }
}
