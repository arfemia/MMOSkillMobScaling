package com.ziggfreed.mmomobscaling.world;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * What a place's special monsters are: the chance a monster is special, and each tier's share among the special ones.
 * {@link #with} is the one place an authored number is held to its bounds, whichever file wrote it (a land's, an
 * owner's, a world's). It never logs, since it runs on every fold; {@code config/ScalingContentValidator} names a
 * number out of range once per load.
 *
 * @param specialChance the chance, 0 to 1
 * @param tiers         a lower-cased tier id to its share, 0 or more, in the order written; a tier not in it never rolls
 */
public record LandTable(double specialChance, @Nonnull Map<String, Double> tiers) {

    /** Nothing is special: what a leaf reads when no file writes it. */
    public static final LandTable NONE = new LandTable(0.0, Map.of());

    /**
     * This table with a file's two leaves laid over it. A chance that is absent or no number keeps this one's; an
     * absent map keeps this one's, and a written map replaces it whole, a share that is no number read as left out.
     */
    @Nonnull
    public LandTable with(@Nullable Double chance, @Nullable Map<String, Double> shares) {
        boolean chanceWritten = chance != null && !chance.isNaN();
        if (!chanceWritten && shares == null) {
            return this;
        }
        return new LandTable(chanceWritten ? Math.max(0.0, Math.min(1.0, chance)) : specialChance,
                shares == null ? tiers : held(shares));
    }

    /** The share of a tier here, ignoring case; 0 when it has none. */
    public double shareOf(@Nonnull String tierId) {
        Double share = tiers.get(key(tierId));
        return share == null ? 0.0 : share;
    }

    /** The key a tier id is held under. */
    @Nonnull
    public static String key(@Nonnull String tierId) {
        return tierId.trim().toLowerCase(Locale.ROOT);
    }

    @Nonnull
    private static Map<String, Double> held(@Nonnull Map<String, Double> shares) {
        Map<String, Double> out = new LinkedHashMap<>();
        shares.forEach((id, share) -> {
            if (id != null && share != null && Double.isFinite(share)) {
                out.put(key(id), Math.max(0.0, share));
            }
        });
        return Collections.unmodifiableMap(out);
    }
}
