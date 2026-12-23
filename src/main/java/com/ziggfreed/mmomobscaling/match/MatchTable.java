package com.ziggfreed.mmomobscaling.match;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Consumer;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.ziggfreed.common.damage.onhit.Crits;
import com.ziggfreed.common.stats.damage.DamageResistances;
import com.ziggfreed.mmomobscaling.config.OwnerFiles;
import com.ziggfreed.mmomobscaling.scaling.LandMatch;
import com.ziggfreed.mmomobscaling.scaling.StrengthRange;

/**
 * Every match file's finished factors, worked out from the talent trees' peaks ({@link Peaks}) and asked per land
 * ({@link #at}). Pure and immutable: {@link LandMatches} reads the live trees and holds the one in force.
 *
 * <p><b>Health.</b> Each track whose points grant the file's health stat multiplies a swing by {@code 1 + stat / 100},
 * and with {@code Crit} by what its critical hits add. The factor is {@code 1 + Share x (the median track - 1)}.
 *
 * <p><b>Hits.</b> Each track whose points grant the hits' stat gives {@code 1 + Share x points / the stat's own
 * maximum}, on a hit of every cause. A cause in {@code ResistCauses} is multiplied again by
 * {@code 1 / (1 - Share x resistance / 100)}, from the same tracks' {@code DamageResist_<Cause>}. With several such
 * tracks each term takes its median.
 *
 * <p><b>A land</b> takes {@code 1 + its share x (the finished factor - 1)}. The terms stay apart until then, each with
 * the tracks it came from, because a world may switch one stat's grants off: a term none of whose tracks grants there
 * is 1 there.
 *
 * <p>With several files a land takes the highest health factor and, per cause, the highest hit factor, never the
 * product. No track grants the stat, no land, or a land no file lists: 1.
 *
 * @param rows one per match file, in id order
 */
public record MatchTable(@Nonnull List<Row> rows) {

    /** No match file: 1 everywhere. */
    public static final MatchTable EMPTY = new MatchTable(List.of());

    /** What a peak is held to before any arithmetic; a tree with an endless grant reads as infinite. */
    private static final StrengthRange PEAK = new StrengthRange(0.0, 1000.0);

    /** What a resistance's peak is held to, so its term never divides by nothing. */
    private static final StrengthRange RESIST_PEAK = new StrengthRange(0.0, 80.0);

    /** What each finished factor is held to, before a land takes its share. */
    private static final StrengthRange FACTOR = new StrengthRange(1.0, 10.0);

    /** A talent track, and the category a world rule may name it by. */
    public record Track(@Nonnull String id, @Nullable String category) {
    }

    /** The talent trees' peaks and the stats' own numbers, read from the loaded files by {@link LandMatches}. */
    public interface Peaks {

        /** The tracks whose own points grant {@code stat}. */
        @Nonnull
        List<Track> grantedByPoints(@Nonnull String stat);

        /** The most {@code track}'s tree grants {@code stat}; may be infinite. */
        double peak(@Nonnull Track track, @Nonnull String stat);

        /** What {@code stat} holds with no talent at all: its own maximum; 0 when no such stat is loaded. */
        double base(@Nonnull String stat);
    }

    /** Whether a world lets {@code track}'s talents grant {@code stat}. */
    @FunctionalInterface
    public interface Grants {
        boolean on(@Nonnull String stat, @Nonnull Track track);
    }

    /** A world whose rules switch nothing off. */
    private static final Grants EVERY_GRANT = (stat, track) -> true;

    /**
     * One part of a factor: what {@code stat} on {@code tracks} is worth.
     *
     * @param full the part at full points
     */
    public record Term(@Nonnull String stat, @Nonnull List<Track> tracks, double full) {

        /** {@link #full} where one of the tracks still grants the stat, else 1. */
        double where(@Nonnull Grants grants) {
            return tracks.stream().anyMatch(track -> grants.on(stat, track)) ? full : 1.0;
        }
    }

    /**
     * One match file, worked out.
     *
     * @param hits    the part every hit takes
     * @param resists the further part of a hit of each cause the file names, by cause id as written
     */
    public record Row(@Nonnull MatchRule rule, @Nonnull Term health, @Nonnull Term hits,
            @Nonnull Map<String, Term> resists) {

        /** The finished factors of a land that takes {@code share} of them, in a world with these {@code grants}. */
        @Nonnull
        LandMatch at(double share, @Nonnull Grants grants) {
            double always = hits.where(grants);
            Map<String, Double> byCause = new LinkedHashMap<>();
            resists.forEach((cause, resist) -> byCause.put(cause, taken(share, always * resist.where(grants))));
            return new LandMatch(taken(share, health.where(grants)), taken(share, always), byCause);
        }

        private static double taken(double share, double full) {
            return 1.0 + share * (FACTOR.hold(full, 1.0) - 1.0);
        }
    }

    public MatchTable {
        rows = List.copyOf(rows);
    }

    /**
     * Work out every file of {@code rules}. A peak past what it is held to is named in one line to {@code warn}, with
     * its track and stat.
     */
    @Nonnull
    public static MatchTable build(@Nonnull Collection<MatchRule> rules, @Nonnull Peaks peaks,
            @Nonnull Consumer<String> warn) {
        Set<String> past = new LinkedHashSet<>();
        List<Row> rows = new ArrayList<>();
        for (MatchRule rule : rules) {
            List<Track> fighters = granting(peaks, rule.healthStat());
            List<Track> bodies = granting(peaks, rule.hitsStat());
            Map<String, Term> resists = new LinkedHashMap<>();
            for (String cause : rule.causes()) {
                String stat = DamageResistances.PREFIX + cause;
                resists.put(cause, term(stat, bodies, track -> 1.0 / (1.0
                        - rule.hitsShare() * held(peaks, track, stat, RESIST_PEAK, past) / 100.0)));
            }
            double base = rule.hitsStat().isBlank() ? 0.0 : peaks.base(rule.hitsStat());
            rows.add(new Row(rule,
                    share(term(rule.healthStat(), fighters, track -> swing(rule, track, peaks, past)), rule.healthShare()),
                    term(rule.hitsStat(), bodies, track -> !(base > 0.0) ? 1.0
                            : 1.0 + rule.hitsShare() * held(peaks, track, rule.hitsStat(), PEAK, past) / base),
                    resists));
        }
        if (!past.isEmpty()) {
            warn.accept("Trained-fighter match: a talent tree grants more than a match counts, so each is held: "
                    + String.join(", ", past));
        }
        return new MatchTable(rows);
    }

    /**
     * What {@code land} answers in a world with these {@code grants}: the highest of every file's, or of those that let
     * an encounter's boss take their match when {@code companion}.
     */
    @Nonnull
    public LandMatch at(@Nonnull String land, boolean companion, @Nonnull Grants grants) {
        if (land.isBlank()) {
            return LandMatch.NONE; // before the key: a blank one files under a name
        }
        String key = OwnerFiles.idKey(land);
        List<LandMatch> taken = new ArrayList<>();
        for (Row row : rows) {
            double share = row.rule().landShare(key);
            if (share > 0.0 && (row.rule().companions() || !companion)) {
                taken.add(row.at(share, grants));
            }
        }
        if (taken.size() < 2) {
            return taken.isEmpty() ? LandMatch.NONE : taken.get(0);
        }
        double health = 1.0;
        double hits = 1.0;
        Map<String, Double> byCause = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        for (LandMatch match : taken) {
            health = Math.max(health, match.health());
            hits = Math.max(hits, match.hits());
            for (String cause : match.hitsByCause().keySet()) {
                // A file that does not name the cause still answers it, with its factor for every other one.
                byCause.put(cause, taken.stream().mapToDouble(m -> m.hitFor(cause)).max().orElse(1.0));
            }
        }
        return new LandMatch(health, hits, byCause);
    }

    /** Whether any land of any file takes a factor past 1 in a world with these {@code grants}. */
    boolean atWork(@Nonnull Grants grants) {
        return rows.stream().anyMatch(row -> row.rule().lands().values().stream()
                .anyMatch(share -> row.at(share, grants).changesAnything()));
    }

    /**
     * Why {@link #at} leaves every factor of a monster in {@code land} at 1, asked only where it does. It reads the
     * factors and the {@code rules} this table was asked for, never {@link LandMatch#NONE}: a cause a file names is
     * listed at 1 too, and a table that could not be built holds no row for a rule that is there.
     */
    @Nonnull
    NoMatchReason whyNone(@Nonnull Collection<MatchRule> rules, @Nonnull String land) {
        if (rules.isEmpty()) {
            return NoMatchReason.FILE;
        }
        String key = OwnerFiles.idKey(land);
        if (land.isBlank() || rules.stream().noneMatch(rule -> rule.asksIn(key))) {
            return NoMatchReason.LAND;
        }
        return at(land, false, EVERY_GRANT).changesAnything() ? NoMatchReason.WORLD : NoMatchReason.TREES;
    }

    /** One line per file: its id and its finished factors, before any land's share. */
    @Nonnull
    public List<String> describe() {
        return rows.stream()
                .map(row -> "Trained-fighter match " + row.rule().id() + ": "
                        + row.at(1.0, EVERY_GRANT).describe())
                .toList();
    }

    /** How many times as hard {@code track}'s trained swings hit, at full points. */
    private static double swing(@Nonnull MatchRule rule, @Nonnull Track track, @Nonnull Peaks peaks,
            @Nonnull Set<String> past) {
        double hit = 1.0 + held(peaks, track, rule.healthStat(), PEAK, past) / 100.0;
        if (!rule.crit()) {
            return hit;
        }
        double chance = Crits.chance(held(peaks, track, Crits.CHANCE_STAT, PEAK, past));
        double critical = Crits.multiplier(peaks.base(Crits.DAMAGE_STAT)
                + held(peaks, track, Crits.DAMAGE_STAT, PEAK, past));
        return hit * (1.0 + chance * (critical - 1.0));
    }

    @Nonnull
    private static List<Track> granting(@Nonnull Peaks peaks, @Nonnull String stat) {
        return stat.isBlank() ? List.of() : List.copyOf(peaks.grantedByPoints(stat));
    }

    /** The part {@code stat} on {@code tracks} is worth: the median of what each is; 1 when there is none. */
    @Nonnull
    private static Term term(@Nonnull String stat, @Nonnull List<Track> tracks, @Nonnull Worth worth) {
        double[] each = tracks.stream().mapToDouble(worth::of).sorted().toArray();
        int middle = each.length / 2;
        double median = each.length == 0 ? 1.0
                : each.length % 2 == 1 ? each[middle] : (each[middle - 1] + each[middle]) / 2.0;
        return new Term(stat, tracks, median);
    }

    /** {@code term} answered by {@code share}. */
    @Nonnull
    private static Term share(@Nonnull Term term, double share) {
        return new Term(term.stat(), term.tracks(), 1.0 + share * (term.full() - 1.0));
    }

    /** A track's peak inside {@code range}; one past it is named in {@code past}. */
    private static double held(@Nonnull Peaks peaks, @Nonnull Track track, @Nonnull String stat,
            @Nonnull StrengthRange range, @Nonnull Set<String> past) {
        double peak = peaks.peak(track, stat);
        if (peak > range.max()) {
            past.add(track.id() + " " + stat + " " + peak + " (to " + range.max() + ")");
        }
        return range.hold(peak, 0.0);
    }

    @FunctionalInterface
    private interface Worth {
        double of(@Nonnull Track track);
    }
}
