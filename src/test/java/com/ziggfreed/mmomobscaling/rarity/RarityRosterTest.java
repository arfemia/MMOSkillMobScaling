package com.ziggfreed.mmomobscaling.rarity;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.function.Predicate;

import org.junit.jupiter.api.Test;

import com.ziggfreed.common.util.SplitMix64;
import com.ziggfreed.mmomobscaling.scaling.Step;

/**
 * Determinism + band-gating tests for {@link RarityRoster}. Uses hand-built {@link Rarity} tiers (no codec)
 * so the roll logic is tested in isolation.
 */
class RarityRosterTest {

    /** No family gating: every tier eligible (the pre-feature roll shape). */
    private static final Predicate<Rarity> ANY = r -> true;

    private static Rarity rarity(String id, double weight, double minDiff) {
        return new Rarity(id, "", weight, minDiff, 10, Step.NONE, 1, 0, null, List.of("*"));
    }

    /** The shipped starter ladder shape (boss has weight 0 -> not rollable). */
    private static RarityRoster ladder() {
        return RarityRoster.build(List.of(
                rarity("rare", 70, 5),
                rarity("epic", 25, 25),
                rarity("legendary", 5, 50),
                rarity("boss", 0, 0)));
    }

    @Test
    void weightZeroTierIsNotRollable() {
        assertEquals(3, ladder().size(), "boss (weight 0) must be dropped from the roster");
    }

    @Test
    void deterministicForTheSameSeed() {
        RarityRoster r = ladder();
        Rarity a = r.pick(60, 1.0, new SplitMix64(12345L), ANY);
        Rarity b = r.pick(60, 1.0, new SplitMix64(12345L), ANY);
        assertEquals(id(a), id(b), "same seed -> same rarity");
    }

    @Test
    void chanceZeroAlwaysPlain() {
        RarityRoster r = ladder();
        for (long s = 0; s < 64; s++) {
            assertNull(r.pick(100, 0.0, new SplitMix64(s), ANY), "raritySpawnChance 0 must always yield plain");
        }
    }

    @Test
    void bandGatingExcludesHigherTiers() {
        RarityRoster r = ladder();
        // At difficulty 10 only "rare" (minDiff 5) is eligible; epic (25) / legendary (50) are gated out.
        for (long s = 0; s < 256; s++) {
            Rarity picked = r.pick(10, 1.0, new SplitMix64(s), ANY);
            if (picked != null) {
                assertEquals("rare", picked.id(), "only rare eligible at difficulty 10");
            }
        }
    }

    @Test
    void higherDifficultyCanRollEpicOrLegendary() {
        RarityRoster r = ladder();
        boolean saw = false;
        for (long s = 0; s < 512 && !saw; s++) {
            Rarity picked = r.pick(60, 1.0, new SplitMix64(s), ANY);
            saw = picked != null && (picked.id().equals("epic") || picked.id().equals("legendary"));
        }
        assertTrue(saw, "epic/legendary should appear at difficulty 60");
    }

    @Test
    void familyPredicateNarrowsEligibleSet() {
        RarityRoster r = ladder();
        // A family gate that only admits "epic": at difficulty 60 the roll may return epic or plain (null),
        // NEVER rare/legendary, even though both are otherwise band-eligible.
        Predicate<Rarity> onlyEpic = t -> t.id().equals("epic");
        for (long s = 0; s < 512; s++) {
            Rarity picked = r.pick(60, 1.0, new SplitMix64(s), onlyEpic);
            if (picked != null) {
                assertEquals("epic", picked.id(), "family gate must exclude non-epic tiers");
            }
        }
    }

    @Test
    void emptyEligibleSetYieldsPlain() {
        RarityRoster r = ladder();
        // A family gate that admits nothing filters every tier out -> always plain, even at chance 1.0.
        for (long s = 0; s < 128; s++) {
            assertNull(r.pick(100, 1.0, new SplitMix64(s), t -> false),
                    "an all-filtered pool must yield plain (null), never throw");
        }
    }

    @Test
    void familyPredicateDoesNotChangeDeterminism() {
        RarityRoster r = ladder();
        // The predicate consumes no RNG: an all-pass gate must reproduce the un-gated pick bit-for-bit.
        for (long s = 0; s < 128; s++) {
            Rarity gated = r.pick(60, 1.0, new SplitMix64(s), ANY);
            Rarity plain = r.pick(60, 1.0, new SplitMix64(s), t -> true);
            assertEquals(id(gated), id(plain), "an all-pass gate must not perturb the roll");
        }
    }

    // ---------------------------------------------------------------------
    // Forced-tier targeting (Families.ForceGroups / Families.ForceRoles)
    // ---------------------------------------------------------------------

    /** Fixture tiers whose ranks are authored HERE purely to order them weakest -> strongest. */
    private static Rarity tier(String id, double weight, double minDiff, int rank) {
        return new Rarity(id, "", weight, minDiff, rank, Step.NONE, 1, 0, null, List.of("*"));
    }

    private static RarityRoster strengthLadder() {
        return RarityRoster.build(List.of(
                tier("weak", 70, 0, 10),
                tier("mid", 25, 0, 20),
                tier("strong", 5, 0, 30),
                tier("offladder", 0, 0, 40)));
    }

    // ---------------------------------------------------------------------
    // Ladder position (what content outside this mod reads)
    // ---------------------------------------------------------------------

    @Test
    void ladderPositionCountsUpFromPlain() {
        RarityRoster r = strengthLadder();
        assertEquals(0, r.tierOf(""), "a plain mob sits below every tier");
        assertEquals(1, r.tierOf("weak"), "the weakest authored tier is the first step up");
        assertEquals(2, r.tierOf("mid"));
        assertEquals(3, r.tierOf("strong"));
        assertEquals(4, r.tierOf("offladder"),
                "a tier off the weighted roll still has a place on the ladder");
    }

    @Test
    void ladderPositionIsCaseInsensitiveAndSafeOnAnUnknownTier() {
        RarityRoster r = strengthLadder();
        assertEquals(3, r.tierOf("STRONG"), "ids match without regard to case, like everywhere else");
        assertEquals(0, r.tierOf("gone"), "a tier nothing knows about reads as plain, never as a throw");
        assertEquals(0, r.tierOf(null), "and so does no tier at all");
    }

    @Test
    void insertingATierMovesEverythingAboveItUp() {
        // The whole reason the position is derived rather than authored: a pack adding a tier in the
        // middle must not silently redefine what every number above it meant.
        RarityRoster before = strengthLadder();
        RarityRoster after = RarityRoster.build(List.of(
                tier("weak", 70, 0, 10),
                tier("mid", 25, 0, 20),
                tier("inserted", 10, 0, 25),
                tier("strong", 5, 0, 30),
                tier("offladder", 0, 0, 40)));
        assertEquals(2, before.tierOf("mid"));
        assertEquals(2, after.tierOf("mid"), "everything below the insert keeps its place");
        assertEquals(3, after.tierOf("inserted"));
        assertEquals(4, after.tierOf("strong"), "and everything above it steps up");
    }

    @Test
    void forcedPicksTheStrongestMatchingTier() {
        RarityRoster r = strengthLadder();
        assertEquals("strong", id(r.forced(t -> t.id().equals("weak") || t.id().equals("strong"))),
                "the strongest of several forced tiers wins");
    }

    @Test
    void forcedSpansNonRollableTiers() {
        RarityRoster r = strengthLadder();
        assertEquals(3, r.size(), "the weight-0 tier stays OFF the roll ladder");
        assertEquals("offladder", id(r.forced(t -> t.id().equals("offladder"))),
                "but it is still reachable by force (that is the whole point of a weight-0 tier)");
    }

    @Test
    void forcedYieldsNullWhenNothingMatches() {
        assertNull(strengthLadder().forced(t -> false), "no force match -> null (plain, or whatever rolled)");
    }

    @Test
    void forcedIsAFloorNotAPin() {
        RarityRoster r = strengthLadder();
        Rarity weak = r.forced(t -> t.id().equals("weak"));
        Rarity strong = r.forced(t -> t.id().equals("strong"));
        assertEquals("strong", id(RarityRoster.strongerOf(strong, weak)), "a stronger ROLL beats a weak force");
        assertEquals("strong", id(RarityRoster.strongerOf(weak, strong)), "and a stronger FORCE beats a weak roll");
        assertEquals("weak", id(RarityRoster.strongerOf(null, weak)), "a plain roll takes the forced tier");
        assertEquals("weak", id(RarityRoster.strongerOf(weak, null)), "and nothing forced keeps the rolled tier");
        assertNull(RarityRoster.strongerOf(null, null), "plain stays plain");
    }

    @Test
    void forcedConsumesNoRng() {
        RarityRoster r = strengthLadder();
        // The forced lookup is a pure scan over the tier set: it must not advance the generator, so a roll
        // taken AFTER it off the same seed still matches a fresh-seeded roll.
        SplitMix64 shared = new SplitMix64(4242L);
        r.forced(t -> t.id().equals("offladder"));
        Rarity afterForce = r.pick(60, 1.0, shared, ANY);
        Rarity untouched = r.pick(60, 1.0, new SplitMix64(4242L), ANY);
        assertEquals(id(untouched), id(afterForce), "resolving a forced tier must not perturb the roll stream");
    }

    private static String id(Rarity r) {
        return r == null ? null : r.id();
    }
}
