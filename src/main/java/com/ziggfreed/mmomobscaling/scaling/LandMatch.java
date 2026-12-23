package com.ziggfreed.mmomobscaling.scaling;

import java.util.Collections;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * What a land's monsters gain to answer a trained fighter: one factor on their health and one on their hits, the hits'
 * for some damage causes a factor of its own. Read once, at the roll ({@code match/LandMatches}), and frozen on the
 * {@link MobScaleResult}. {@link #NONE} is 1 everywhere: no match file loaded, no land, or a land no file lists.
 *
 * @param health      the factor on the monster's maximum health
 * @param hits        the factor on a hit of any cause {@code hitsByCause} does not name
 * @param hitsByCause the factor on a hit of each named cause, by the cause's own id (any case)
 */
public record LandMatch(double health, double hits, @Nonnull Map<String, Double> hitsByCause) {

    /** No match: every factor is 1. */
    public static final LandMatch NONE = new LandMatch(1.0, 1.0, Map.of());

    public LandMatch {
        Map<String, Double> anyCase = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        anyCase.putAll(hitsByCause);
        hitsByCause = Collections.unmodifiableMap(anyCase);
    }

    /**
     * The factor on a hit of the cause {@code causeId}, by that exact id: a cause that inherits from a named one is not
     * it. {@link #hits} for every other cause and for one that could not be read (null).
     */
    public double hitFor(@Nullable String causeId) {
        Double own = causeId == null ? null : hitsByCause.get(causeId);
        return own == null ? hits : own;
    }

    /** Whether any factor here is not 1, a named cause's own included: {@link #NONE} and causes all at 1 say no. */
    public boolean changesAnything() {
        return health != 1.0 || hits != 1.0 || hitsByCause.values().stream().anyMatch(factor -> factor != 1.0);
    }

    /** This match on the axes named alone; the other axis is 1. */
    @Nonnull
    public LandMatch only(boolean onHealth, boolean onHits) {
        return new LandMatch(onHealth ? health : 1.0, onHits ? hits : 1.0, onHits ? hitsByCause : Map.of());
    }

    /** The factors as a log line shows them: {@code health x1.50, hits x1.20 (Physical x1.40)}. */
    @Nonnull
    public String describe() {
        StringBuilder out = new StringBuilder(String.format(Locale.ROOT, "health x%.2f, hits x%.2f", health, hits));
        String before = " (";
        for (Map.Entry<String, Double> cause : hitsByCause.entrySet()) {
            out.append(before).append(String.format(Locale.ROOT, "%s x%.2f", cause.getKey(), cause.getValue()));
            before = ", ";
        }
        return hitsByCause.isEmpty() ? out.toString() : out.append(')').toString();
    }
}
