package com.ziggfreed.mmomobscaling.match;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.ziggfreed.mmomobscaling.scaling.LandMatch;

/** The match table on fixture trees, never a shipped figure: which track counts, what is held, and who takes nothing. */
class MatchTableTest {

    private static final double EXACT = 1e-9;

    private static final MatchTable.Grants ALL = (stat, track) -> true;

    /** Fixture trees by track, each a map from stat to peak; every stat a track names is one its points grant. */
    private record Trees(Map<String, Map<String, Double>> peaks) implements MatchTable.Peaks {

        @Override
        public List<MatchTable.Track> grantedByPoints(String stat) {
            return peaks.entrySet().stream().filter(tree -> tree.getValue().containsKey(stat)).map(Map.Entry::getKey)
                    .sorted().map(id -> new MatchTable.Track(id, null)).toList();
        }

        @Override
        public double peak(MatchTable.Track track, String stat) {
            return peaks.get(track.id()).getOrDefault(stat, 0.0);
        }

        @Override
        public double base(String stat) {
            return stat.equals("Body") ? 100.0 : 0.0;
        }
    }

    private static MatchRule rule(String id, boolean companions, double healthShare, double hitsShare,
            Map<String, Double> lands) {
        return new MatchRule(id, companions, "Swing", false, healthShare, "Body", hitsShare, List.of("Physical"), lands);
    }

    private static MatchTable table(Map<String, Map<String, Double>> trees, List<String> warnings, MatchRule... rules) {
        return MatchTable.build(List.of(rules), new Trees(trees), warnings::add);
    }

    @Test
    void theMiddleTrackCountsAPeakPastItsBoundIsHeldAndNoTrackAnswersNothing() {
        MatchRule whole = rule("whole", true, 1.0, 1.0, Map.of("Far", 1.0));
        List<String> warnings = new ArrayList<>();

        Map<String, Map<String, Double>> odd = Map.of("a", Map.of("Swing", 100.0), "b", Map.of("Swing", 900.0),
                "c", Map.of("Swing", 200.0));
        assertEquals(3.0, table(odd, warnings, whole).at("Far", false, ALL).health(), EXACT, "the middle of three");
        Map<String, Map<String, Double>> even = Map.of("a", Map.of("Swing", 100.0), "b", Map.of("Swing", 200.0));
        assertEquals(2.5, table(even, warnings, whole).at("Far", false, ALL).health(), EXACT, "the mean of the middle two");
        assertEquals(LandMatch.NONE.health(), table(Map.of(), warnings, whole).at("Far", false, ALL).health(), EXACT);
        assertEquals(1.0, table(even, warnings, whole).at("Far", false, ALL).hitFor("Physical"), EXACT,
                "no track grants the hits' stat");
        assertTrue(warnings.isEmpty(), "nothing was past a bound: " + warnings);

        LandMatch endless = table(Map.of("a", Map.of("Swing", Double.POSITIVE_INFINITY, "Body", 100.0,
                "DamageResist_Physical", 500.0)), warnings, whole).at("Far", false, ALL);
        assertEquals(10.0, endless.health(), EXACT, "an endless peak ends at the most a factor can be");
        assertEquals(2.0, endless.hits(), EXACT, "1 + 100 / 100");
        assertEquals(10.0, endless.hitFor("Physical"), EXACT, "2 / (1 - 0.8): the resistance is held under a whole one");
        assertEquals(1, warnings.size(), "one line names every peak held: " + warnings);
        assertTrue(warnings.get(0).contains("a Swing") && warnings.get(0).contains("a DamageResist_Physical"),
                warnings.get(0));
    }

    @Test
    void aLandTakesItsShareTheHighestFileCountsAndATermAWorldSwitchesOffIsOne() {
        Map<String, Map<String, Double>> trees = Map.of("a",
                Map.of("Swing", 200.0, "Body", 100.0, "DamageResist_Physical", 50.0));
        List<String> warnings = new ArrayList<>();
        MatchTable table = table(trees, warnings, rule("whole", false, 1.0, 1.0, Map.of("Far", 0.5, "Near", 0.0)),
                rule("half", true, 0.5, 0.0, Map.of("far", 1.0)));

        LandMatch far = table.at("FAR", false, ALL);
        assertEquals(2.0, far.health(), EXACT, "both files give 1 + 0.5 x 2, and they never multiply");
        assertEquals(1.5, far.hits(), EXACT, "1 + 0.5 x (2 - 1)");
        assertEquals(2.5, far.hitFor("physical"), EXACT, "1 + 0.5 x (2 / 0.5 - 1)");
        assertEquals(far.hits(), far.hitFor("Slashing"), EXACT, "a cause no file names takes the every-cause factor");
        for (String none : List.of("Near", "Elsewhere", "", "world")) {
            assertEquals(LandMatch.NONE, table.at(none, false, ALL), "no share for '" + none + "'");
        }

        LandMatch boss = table.at("Far", true, ALL);
        assertEquals(2.0, boss.health(), EXACT, "a boss takes the file that lets it");
        assertEquals(1.0, boss.hitFor("Physical"), EXACT, "and not the one that leaves it out");

        LandMatch noResist = table.at("Far", false, (stat, track) -> !stat.startsWith("DamageResist"));
        assertEquals(1.5, noResist.hitFor("Physical"), EXACT, "the resistance's part alone is gone");
        LandMatch noBody = table.at("Far", false, (stat, track) -> !stat.equals("Body"));
        assertEquals(1.0, noBody.hits(), EXACT);
        assertEquals(1.5, noBody.hitFor("Physical"), EXACT, "the resistance's part stays: 1 + 0.5 x (1 / 0.5 - 1)");
        assertTrue(warnings.isEmpty(), warnings.toString());
    }
}
