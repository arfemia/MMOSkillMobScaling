package com.ziggfreed.mmomobscaling.affix;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.ziggfreed.mmomobscaling.rarity.Rarity;
import com.ziggfreed.mmomobscaling.scaling.Step;
import com.ziggfreed.mmomobscaling.variant.Variant;
import com.ziggfreed.common.util.SplitMix64;

/** Slot-count, resistance-uniqueness, no-duplicate, gating + determinism tests for {@link AffixRoster}. */
class AffixRosterTest {

    private static Affix affix(String id, double weight, List<String> allowedRarities, boolean resist) {
        return new Affix(id, "", "", null, weight, allowedRarities, Affix.KIND_STAT, null, resist);
    }

    /** An affix gated to VARIANTS only (empty AllowedRarities = no rarity may grant it). */
    private static Affix variantAffix(String id, List<String> allowedVariants) {
        return new Affix(id, "", "", null, 5, List.of(), allowedVariants,
                Affix.KIND_STAT, null, false, null, null);
    }

    private static Rarity legendary() {
        return new Rarity("legendary", "", 10, Step.NONE, 1, 3, null, List.of("*"));
    }

    /** A pool with TWO resistance-bearing affixes so the one-resistance rule is exercised. */
    private static AffixRoster pool() {
        return AffixRoster.build(List.of(
                affix("armored", 3, List.of("*"), true),
                affix("plated", 3, List.of("*"), true),
                affix("stalwart", 3, List.of("*"), false),
                affix("swift", 2, List.of("*"), false)));
    }

    @Test
    void respectsSlotCount() {
        List<Affix> picked = pool().pick(legendary(), 2, new SplitMix64(1L));
        assertTrue(picked.size() <= 2, "never exceeds the slot count");
    }

    @Test
    void atMostOneResistanceAffix() {
        AffixRoster p = pool();
        for (long s = 0; s < 400; s++) {
            long resist = p.pick(legendary(), 4, new SplitMix64(s)).stream().filter(Affix::resistanceBearing).count();
            assertTrue(resist <= 1, "at most one resistance-bearing affix per mob");
        }
    }

    @Test
    void noDuplicateAffixes() {
        for (long s = 0; s < 400; s++) {
            List<Affix> picked = pool().pick(legendary(), 4, new SplitMix64(s));
            long distinct = picked.stream().map(Affix::id).distinct().count();
            assertEquals(picked.size(), distinct, "no duplicate affix in a single roll");
        }
    }

    @Test
    void deterministicForTheSameSeed() {
        List<String> a = pool().pick(legendary(), 3, new SplitMix64(999L)).stream().map(Affix::id).toList();
        List<String> b = pool().pick(legendary(), 3, new SplitMix64(999L)).stream().map(Affix::id).toList();
        assertEquals(a, b, "same seed -> same affix set (in order)");
    }

    @Test
    void rarityGatingBlocksDisallowedAffix() {
        AffixRoster p = AffixRoster.build(List.of(affix("cursed", 5, List.of("epic"), false)));
        Rarity rare = new Rarity("rare", "", 10, Step.NONE, 1, 1, null, List.of("*"));
        for (long s = 0; s < 128; s++) {
            assertTrue(p.pick(rare, 1, new SplitMix64(s)).isEmpty(), "epic-only affix blocked on a rare mob");
        }
    }

    @Test
    void combinedRollGrantsVariantAffix() {
        // A pool with a rarity affix (rarity-only) + a variant-exclusive affix (variant-only). The combined
        // roll for an epic base + horrific variant should be able to yield BOTH; the rarity never grants the
        // variant affix, and the variant never grants the rarity affix.
        AffixRoster p = AffixRoster.build(List.of(
                affix("stalwart", 3, List.of("*"), false),
                variantAffix("venomous", List.of("horrific"))));
        Rarity epic = new Rarity("epic", "", 10, Step.NONE, 1, 1, null, List.of("*"));
        Variant horrific = new Variant("horrific", "", 0.15, Step.NONE, 1, 1, List.of("venomous"));
        boolean sawVenom = false;
        boolean sawStalwart = false;
        for (long s = 0; s < 256; s++) {
            List<String> ids = p.pick(epic, horrific, new SplitMix64(s)).stream().map(Affix::id).toList();
            // venomous only ever appears via the variant slot; stalwart only via the rarity slot.
            sawVenom |= ids.contains("venomous");
            sawStalwart |= ids.contains("stalwart");
            assertEquals(ids.size(), ids.stream().distinct().count(), "no dupes across hosts");
        }
        assertTrue(sawVenom, "the variant grants venomous");
        assertTrue(sawStalwart, "the rarity grants stalwart");
    }

    @Test
    void variantAffixNotGrantedWithoutTheVariant() {
        AffixRoster p = AffixRoster.build(List.of(variantAffix("venomous", List.of("horrific"))));
        Rarity epic = new Rarity("epic", "", 10, Step.NONE, 1, 2, null, List.of("*"));
        for (long s = 0; s < 128; s++) {
            // Rarity-only roll (no variant): venomous is variant-exclusive, so it never appears.
            assertTrue(p.pick(epic, (Variant) null, new SplitMix64(s)).isEmpty(),
                    "a variant-exclusive affix never rolls from the rarity alone");
        }
    }

    @Test
    void worldGateDeniesAnAffixAcrossEveryHost() {
        // The per-world Pool.Affixes deny gate (1.0.2) ANDs into every draw: a denied affix never rolls
        // even with free slots, while the rest of the pool still fills them.
        AffixRoster p = pool();
        Rarity leg = legendary();
        for (long s = 0; s < 256; s++) {
            List<String> ids = p.pick(leg, null, 0, a -> !"armored".equals(a.id()), new SplitMix64(s))
                    .stream().map(Affix::id).toList();
            assertTrue(!ids.contains("armored"), "the world-denied affix never rolls");
        }
    }

    @Test
    void extraWorldSlotsAddAffixesButNeedAHost() {
        AffixRoster p = pool();
        Rarity oneSlot = new Rarity("epic", "", 10, Step.NONE, 1, 1, null, List.of("*"));
        // +2 extra world slots on a 1-slot rarity: rolls can now exceed one affix.
        boolean sawMoreThanOne = false;
        for (long s = 0; s < 256 && !sawMoreThanOne; s++) {
            sawMoreThanOne = p.pick(oneSlot, null, 2, a -> true, new SplitMix64(s)).size() > 1;
        }
        assertTrue(sawMoreThanOne, "extra world slots stack on the rarity slots");
        // A plain, variant-less mob has NO host to legitimize an affix: extra slots are a no-op.
        for (long s = 0; s < 64; s++) {
            assertTrue(p.pick(null, null, 3, a -> true, new SplitMix64(s)).isEmpty(),
                    "extra slots without a rarity/variant host roll nothing");
        }
    }
}
