package com.ziggfreed.mmomobscaling.rarity;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.function.Predicate;

import org.junit.jupiter.api.Test;

import com.ziggfreed.common.util.SplitMix64;
import com.ziggfreed.mmomobscaling.scaling.Step;
import com.ziggfreed.mmomobscaling.world.LandTable;

/**
 * Determinism + gating tests for {@link RarityRoster}. Uses hand-built {@link Rarity} tiers and
 * {@link LandTable}s (no codec) so the roll logic is tested in isolation.
 */
class RarityRosterTest {

    /** No family gating: every tier eligible (an unrestricted mob). */
    private static final Predicate<Rarity> ANY = r -> true;

    /** A land where every monster is special and each of the three rolled tiers has a share. */
    private static final LandTable LAND =
            LandTable.NONE.with(1.0, Map.of("rare", 70.0, "epic", 25.0, "legendary", 5.0));

    private static Rarity rarity(String id) {
        return new Rarity(id, "", 10, Step.NONE, 1, 0, null, List.of("*"));
    }

    /** The shipped ladder's shape: three tiers {@link #LAND} shares out, and a boss it gives nothing. */
    private static RarityRoster ladder() {
        return RarityRoster.build(List.of(rarity("rare"), rarity("epic"), rarity("legendary"), rarity("boss")));
    }

    @Test
    void deterministicForTheSameSeed() {
        RarityRoster r = ladder();
        Rarity a = r.pick(LAND, new SplitMix64(12345L), ANY);
        Rarity b = r.pick(LAND, new SplitMix64(12345L), ANY);
        assertEquals(id(a), id(b), "same seed -> same rarity");
    }

    @Test
    void chanceZeroAlwaysPlain() {
        RarityRoster r = ladder();
        for (long s = 0; s < 64; s++) {
            assertNull(r.pick(LAND.with(0.0, null), new SplitMix64(s), ANY), "a special chance of 0 must always yield plain");
        }
    }

    @Test
    void familyPredicateNarrowsEligibleSet() {
        RarityRoster r = ladder();
        // A family gate that only admits "epic": the roll may return epic or plain (null), NEVER
        // rare/legendary, even though the land gives both a share.
        Predicate<Rarity> onlyEpic = t -> t.id().equals("epic");
        for (long s = 0; s < 512; s++) {
            Rarity picked = r.pick(LAND, new SplitMix64(s), onlyEpic);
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
            assertNull(r.pick(LAND, new SplitMix64(s), t -> false),
                    "an all-filtered pool must yield plain (null), never throw");
        }
    }

    @Test
    void familyPredicateDoesNotChangeDeterminism() {
        RarityRoster r = ladder();
        // The predicate consumes no RNG: an all-pass gate must reproduce the un-gated pick bit-for-bit.
        for (long s = 0; s < 128; s++) {
            Rarity gated = r.pick(LAND, new SplitMix64(s), ANY);
            Rarity plain = r.pick(LAND, new SplitMix64(s), t -> true);
            assertEquals(id(gated), id(plain), "an all-pass gate must not perturb the roll");
        }
    }

    @Test
    void aPickThatAnswersPlainStillSpendsBothDraws() {
        // A mob's variant and affixes read the same seed after this, so they must not move with what the ladder,
        // the land or the family left out.
        RarityRoster r = ladder();
        for (long s = 0; s < 64; s++) {
            assertSpendsTwoDraws(s, "an empty ladder", rng -> RarityRoster.build(List.of()).pick(LAND, rng, ANY));
            assertSpendsTwoDraws(s, "a failed chance", rng -> r.pick(LAND.with(0.0, null), rng, ANY));
            assertSpendsTwoDraws(s, "nothing eligible", rng -> r.pick(LAND, rng, t -> false));
        }
    }

    private static void assertSpendsTwoDraws(long seed, String when, Function<SplitMix64, Rarity> pick) {
        SplitMix64 used = new SplitMix64(seed);
        assertNull(pick.apply(used), when + " answers plain");
        SplitMix64 fresh = new SplitMix64(seed);
        fresh.nextDouble();
        fresh.nextDouble();
        assertEquals(fresh.nextDouble(), used.nextDouble(), 0.0, when + " spends exactly two draws");
    }

    // ---------------------------------------------------------------------
    // Forced-tier targeting (Families.ForceGroups / Families.ForceRoles)
    // ---------------------------------------------------------------------

    /** Fixture tiers whose ranks are authored HERE purely to order them weakest -> strongest. */
    private static Rarity tier(String id, int rank) {
        return new Rarity(id, "", rank, Step.NONE, 1, 0, null, List.of("*"));
    }

    private static RarityRoster strengthLadder() {
        return RarityRoster.build(List.of(
                tier("weak", 10),
                tier("mid", 20),
                tier("strong", 30),
                tier("offladder", 40)));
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
                "a tier no land gives a share still has a place on the ladder");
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
                tier("weak", 10),
                tier("mid", 20),
                tier("inserted", 25),
                tier("strong", 30),
                tier("offladder", 40)));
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
        LandTable shares = LandTable.NONE.with(1.0, Map.of("weak", 70.0, "mid", 25.0, "strong", 5.0));
        SplitMix64 shared = new SplitMix64(4242L);
        r.forced(t -> t.id().equals("offladder"));
        Rarity afterForce = r.pick(shares, shared, ANY);
        Rarity untouched = r.pick(shares, new SplitMix64(4242L), ANY);
        assertEquals(id(untouched), id(afterForce), "resolving a forced tier must not perturb the roll stream");
    }

    private static String id(Rarity r) {
        return r == null ? null : r.id();
    }
}
