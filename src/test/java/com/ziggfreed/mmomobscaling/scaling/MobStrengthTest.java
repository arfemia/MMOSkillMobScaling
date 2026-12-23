package com.ziggfreed.mmomobscaling.scaling;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.ziggfreed.mmomobscaling.rarity.Rarity;
import com.ziggfreed.mmomobscaling.variant.Variant;

/** A monster's strength on fixture numbers: the product of its factors, each held to its own range. */
class MobStrengthTest {

    private static final byte SCOPE = MobScaleResult.SCOPE_HOSTILE;

    private static Rarity tier(Step step, double loot) {
        return new Rarity("tier", "", 1, 0, 10, step, loot, 0, null, List.of("*"));
    }

    private static Variant overlay(Step step, double loot) {
        return new Variant("overlay", "", 1, 0, step, loot, 0, List.of("*"));
    }

    @Test
    void strengthIsPaceTimesTheTiersStepTimesTheVariantsAndEveryNumberIsHeldToItsRange() {
        Pace pace = new Pace(2.0, 0.5);
        MobScaleResult both = MobStrength.of(pace, tier(new Step(3.0, 4.0), 2.0), overlay(new Step(1.5, 2.0), 1.5),
                List.of(), 40, SCOPE);
        assertEquals(9.0f, both.hpMult(), 1e-6f, "2 x 3 x 1.5");
        assertEquals(4.0f, both.outDmgMult(), 1e-6f, "0.5 x 4 x 2");
        assertEquals(3.0f, both.lootMult(), 1e-6f, "2 x 1.5, with no share of Pace");

        MobScaleResult plain = MobStrength.of(pace, null, null, List.of(), 40, SCOPE);
        assertEquals(2.0f, plain.hpMult(), 1e-6f, "a plain monster is Pace alone, wherever it stands");
        assertEquals(0.5f, plain.outDmgMult(), 1e-6f);

        MobScaleResult boss = MobStrength.companion(pace, true, false, 40, SCOPE);
        assertEquals(2.0f, boss.hpMult(), 1e-6f, "the axis its fight opts in takes Pace");
        assertEquals(1.0f, boss.outDmgMult(), 1e-6f, "the one it leaves off is untouched");

        double paceMost = StrengthRange.PACE.max();
        double paceLeast = StrengthRange.PACE.min();
        assertEquals(new Pace(paceMost, paceLeast), new Pace(1e9, -1.0), "a Pace out of range is held to it");
        assertEquals(new Pace(2.0, 0.5), pace.with(Double.NaN, null), "no number keeps the layer under it");
        assertEquals(paceMost * StrengthRange.STEP.max(),
                MobStrength.health(new Pace(1e9, 1.0), new Step(1e9, 1.0), Step.NONE), 1e-9, "so is a Step");
        assertEquals(1.0, MobStrength.hits(Pace.BASE_GAME, new Step(1.0, Double.NaN), Step.NONE), 1e-9,
                "and a Step that is no number adds nothing");
    }
}
