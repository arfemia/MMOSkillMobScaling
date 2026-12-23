package com.ziggfreed.mmomobscaling.scaling;

/**
 * What a rarity or a variant adds on top of {@link Pace}: a fixed step on a monster's health and a fixed step on its
 * hits, the same wherever it spawns. 1 adds nothing.
 *
 * <p>Holds the numbers as they were authored, so the content validator can name one outside {@link StrengthRange#STEP};
 * {@link MobStrength} holds each to that range where it is multiplied in.
 *
 * @param health the multiplier on maximum health
 * @param hits   the multiplier on every hit it deals
 */
public record Step(double health, double hits) {

    /** The step of a plain monster. */
    public static final Step NONE = new Step(1.0, 1.0);
}
