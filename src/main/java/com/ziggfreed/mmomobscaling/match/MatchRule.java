package com.ziggfreed.mmomobscaling.match;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.ziggfreed.mmomobscaling.config.OwnerFiles;
import com.ziggfreed.mmomobscaling.scaling.StrengthRange;

/**
 * One match file that is switched on and loads here, as the {@link MatchTable} reads it: every share held to
 * {@link StrengthRange#SHARE}, one that is absent or no number read as 0.
 *
 * @param id          the file's id, as the file spells it
 * @param companions  whether an encounter's boss takes this file's match
 * @param healthStat  the stat the monsters' health answers; blank answers nothing
 * @param crit        whether the health side counts critical hits
 * @param healthShare how much of the median track's gain the health side answers
 * @param hitsStat    the stat the monsters' hits answer; blank answers nothing
 * @param hitsShare   how much of that gain the hits answer, resistances included
 * @param causes      the damage causes whose own resistance the hits answer too, as written, each once
 * @param lands       each land's share of the finished factors, by {@link OwnerFiles#idKey}
 */
public record MatchRule(@Nonnull String id, boolean companions, @Nonnull String healthStat, boolean crit,
        double healthShare, @Nonnull String hitsStat, double hitsShare, @Nonnull List<String> causes,
        @Nonnull Map<String, Double> lands) {

    public MatchRule {
        healthShare = StrengthRange.SHARE.hold(healthShare, 0.0);
        hitsShare = StrengthRange.SHARE.hold(hitsShare, 0.0);
        causes = List.copyOf(causes);
        lands = landShares(lands);
    }

    /** The share of {@code landKey} (an id key); 0 for a land this file leaves out. */
    double landShare(@Nonnull String landKey) {
        return lands.getOrDefault(landKey, 0.0);
    }

    /** Whether this file asks for a match in {@code landKey} at all: a share there, and a side with a stat and a share. */
    boolean asksIn(@Nonnull String landKey) {
        return landShare(landKey) > 0.0 && ((healthShare > 0.0 && !healthStat.isBlank())
                || (hitsShare > 0.0 && !hitsStat.isBlank()));
    }

    /** {@code authored} by id key, each share held; of two spellings of one land the later counts. */
    @Nonnull
    private static Map<String, Double> landShares(@Nonnull Map<String, Double> authored) {
        Map<String, Double> out = new LinkedHashMap<>();
        authored.forEach((land, share) -> {
            if (!land.isBlank() && isNumber(share)) {
                out.put(OwnerFiles.idKey(land), StrengthRange.SHARE.hold(share, 0.0));
            }
        });
        return Collections.unmodifiableMap(out);
    }

    private static boolean isNumber(@Nullable Double share) {
        return share != null && !share.isNaN();
    }
}
