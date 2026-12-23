package com.ziggfreed.mmomobscaling.event;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.ziggfreed.mmomobscaling.component.ScaledMobComponent;
import com.ziggfreed.mmomobscaling.scaling.LandMatch;
import com.ziggfreed.mmomobscaling.scaling.MobScaleResult;
import com.ziggfreed.mmomobscaling.scaling.MobStrength;
import com.ziggfreed.mmomobscaling.scaling.Pace;
import com.ziggfreed.mmomobscaling.scaling.PartyRule;

/** The pure half of a roaming boss's count, on fixture numbers: who is counted, the share, and the health it keeps. */
class MobScalingBossPartyTest {

    @Test
    void aPlayerJoinsOnceTheShareOnlyRisesACloneKeepsBothAndTheBossKeepsItsHealthFraction() {
        // A product of exactly 1.0: no modifier stands until the second player joins, and the first write fills the bar.
        ScaledMobComponent boss = new ScaledMobComponent(
                MobStrength.of(Pace.BASE_GAME, null, null, LandMatch.NONE, List.of(), MobScaleResult.SCOPE_BOSS));
        PartyRule rule = new PartyRule(true, 0.5, 3);
        UUID first = new UUID(0, 1);
        UUID second = new UUID(0, 2);
        assertFalse(boss.countPlayer(first, rule), "one player adds nothing");
        assertEquals(1.0, boss.healthMult(), 1e-9);
        assertFalse(boss.countPlayer(first, rule), "the same player never joins twice");
        assertTrue(boss.countPlayer(second, rule), "a second player raises the share");
        assertEquals(1.5, boss.healthMult(), 1e-9);

        ScaledMobComponent copy = (ScaledMobComponent) boss.clone();
        assertEquals(1.5, copy.healthMult(), 1e-9, "a clone keeps the share");
        assertTrue(copy.countsPlayer(first) && copy.countsPlayer(second), "and the players");
        assertTrue(copy.countPlayer(new UUID(0, 3), rule), "a third raises it again");
        assertFalse(copy.countPlayer(new UUID(0, 4), rule), "a fourth is past the most it counts");
        assertEquals(2.0, copy.healthMult(), 1e-9);
        assertFalse(boss.countPlayer(new UUID(0, 5), new PartyRule(true, 0.1, 3)), "a rule that now gives less");
        assertEquals(1.5, boss.healthMult(), 1e-9, "changes nothing");

        assertEquals(60f, MobScalingBossPartySystem.keptHealth(40f, 100f, 150f), "40 of 100 is 60 of 150");
        assertEquals(51f, MobScalingBossPartySystem.keptHealth(50f, 100f, 101f), "a half point rounds as the maximum does");
        assertEquals(1f, MobScalingBossPartySystem.keptHealth(0.2f, 100f, 150f), "never under 1");
        assertEquals(150.5f, MobScalingBossPartySystem.keptHealth(100f, 100f, 150.5f), "never over the new maximum");
    }
}
