package com.ziggfreed.mmomobscaling.world;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import com.ziggfreed.mmomobscaling.config.DifficultyConfig;
import com.ziggfreed.mmomobscaling.config.MobScalingConfig;
import com.ziggfreed.mmomobscaling.config.SpawnScalingSettings;
import com.ziggfreed.mmomobscaling.world.ZoneDifficultyResolver.ChunkInfo;

/**
 * Exercises the PURE halves of the zone floor resolver: the mapping-layer precedence
 * (zone-exact &gt; zone-PREFIX &gt; biome-exact &gt; biome-PREFIX &gt; zone {@code *} &gt; biome
 * {@code *} &gt; the world-baseline {@code Difficulty.Floor}, with segment-boundary prefix matching +
 * longest-prefix-wins) and the distance-escalation math (start radius, linear slope, cap, degenerate
 * inputs). The engine-facing memo (ChunkGenerator/spawn reads) is exercised in-game; these tests pin
 * the resolution semantics.
 */
class ZoneDifficultyResolverTest {

    /**
     * The settings surface whose only relevant read here is {@code getDifficultyFloor()}: the
     * jar-default global fold.
     */
    private static final SpawnScalingSettings SETTINGS = loadJarDefaults();

    private static SpawnScalingSettings loadJarDefaults() {
        MobScalingConfig cfg = MobScalingConfig.getInstance();
        cfg.setConfigPath(null);
        cfg.load();
        return cfg;
    }

    @AfterEach
    void reset() {
        DifficultyConfig.getInstance().mergePackLayer(Map.of());
        DifficultyConfig.getInstance().mergeOwnerLayer(Map.of());
    }

    private static DifficultyMapping zone(String id, String target, double floor) {
        return new DifficultyMapping(id, DifficultyMapping.TargetType.ZONE, target, floor);
    }

    private static DifficultyMapping biome(String id, String target, double floor) {
        return new DifficultyMapping(id, DifficultyMapping.TargetType.BIOME, target, floor);
    }

    @Test
    void zoneExactBeatsEverything() {
        DifficultyConfig.getInstance().mergePackLayer(Map.of(
                "zone2", zone("zone2", "Zone2", 22.0),
                "zoneany", zone("zoneany", "*", 10.0),
                "ocean", biome("ocean", "Ocean1", 12.0)));
        assertEquals(22.0, ZoneDifficultyResolver.baseFloor(new ChunkInfo("Zone2", "Ocean1"), SETTINGS), 1e-9,
                "the exact zone mapping wins over wildcard and biome");
    }

    @Test
    void namedBiomeBeatsZoneWildcard() {
        DifficultyConfig.getInstance().mergePackLayer(Map.of(
                "zoneany", zone("zoneany", "*", 10.0),
                "ocean", biome("ocean", "Ocean1", 12.0)));
        assertEquals(12.0, ZoneDifficultyResolver.baseFloor(new ChunkInfo("Zone9", "Ocean1"), SETTINGS), 1e-9,
                "a named biome floor beats the zone wildcard (biome-specific outranks zone-*)");
    }

    @Test
    void zoneWildcardBeatsBiomeWildcard() {
        DifficultyConfig.getInstance().mergePackLayer(Map.of(
                "zoneany", zone("zoneany", "*", 10.0),
                "biomeany", biome("biomeany", "*", 5.0)));
        assertEquals(10.0, ZoneDifficultyResolver.baseFloor(new ChunkInfo("Zone9", "Plains9"), SETTINGS), 1e-9,
                "with only wildcards, the zone wildcard outranks the biome wildcard");
    }

    @Test
    void zonePrefixMatchesCompoundNameAndExactOverrideWins() {
        DifficultyConfig.getInstance().mergePackLayer(Map.of(
                "zone2", zone("zone2", "Zone2", 22.0),
                "zone2tier1", zone("zone2tier1", "Zone2_Tier1", 18.0)));
        assertEquals(22.0, ZoneDifficultyResolver.baseFloor(new ChunkInfo("Zone2_Shore", ""), SETTINGS), 1e-9,
                "Zone2 prefix-matches the compound Zone2_Shore sub-zone");
        assertEquals(18.0, ZoneDifficultyResolver.baseFloor(new ChunkInfo("Zone2_Tier1", ""), SETTINGS), 1e-9,
                "the longer exact override wins over the prefix family");
    }

    @Test
    void prefixMatchStopsAtSegmentBoundary() {
        DifficultyConfig.getInstance().mergePackLayer(Map.of(
                "zone1", zone("zone1", "Zone1", 8.0),
                "zoneany", zone("zoneany", "*", 10.0)));
        assertEquals(10.0, ZoneDifficultyResolver.baseFloor(new ChunkInfo("Zone10_Spawn", ""), SETTINGS), 1e-9,
                "Zone1 must NOT prefix-match Zone10_Spawn (the trailing '_' guards the boundary)");
        assertEquals(8.0, ZoneDifficultyResolver.baseFloor(new ChunkInfo("Zone1_Spawn", ""), SETTINGS), 1e-9,
                "Zone1 does prefix-match its own Zone1_Spawn segment");
    }

    @Test
    void longestPrefixWins() {
        DifficultyConfig.getInstance().mergePackLayer(Map.of(
                "zone3", zone("zone3", "Zone3", 38.0),
                "zone3shore", zone("zone3shore", "Zone3_Shore", 30.0)));
        assertEquals(30.0, ZoneDifficultyResolver.baseFloor(new ChunkInfo("Zone3_Shore_Tier1", ""), SETTINGS), 1e-9,
                "the longer Zone3_Shore prefix wins over the shorter Zone3 prefix");
    }

    @Test
    void biomeLayerFiresWhenNoZoneMappingMatches() {
        DifficultyConfig.getInstance().mergePackLayer(Map.of(
                "ocean", biome("ocean", "Ocean1", 12.0)));
        assertEquals(12.0, ZoneDifficultyResolver.baseFloor(new ChunkInfo("Zone9", "Ocean1"), SETTINGS), 1e-9,
                "no zone mapping at all: the exact biome mapping fires");
        assertEquals(SETTINGS.getDifficultyFloor(),
                ZoneDifficultyResolver.baseFloor(new ChunkInfo("Zone9", "Plains1"), SETTINGS), 1e-9,
                "no biome match either: the world baseline stands");
    }

    @Test
    void zonelessChunkSkipsToTheBiomeThenBaseline() {
        DifficultyConfig.getInstance().mergePackLayer(Map.of(
                "zoneany", zone("zoneany", "*", 10.0)));
        assertEquals(SETTINGS.getDifficultyFloor(),
                ZoneDifficultyResolver.baseFloor(new ChunkInfo(ZoneDifficultyResolver.NO_ZONE,
                        ZoneDifficultyResolver.NO_ZONE), SETTINGS), 1e-9,
                "a no-zone-data chunk never matches the zone wildcard; the baseline stands");
    }

    @Test
    void matchingIsCaseInsensitive() {
        DifficultyConfig.getInstance().mergePackLayer(Map.of(
                "zone2", zone("zone2", "ZONE2", 22.0)));
        assertEquals(22.0, ZoneDifficultyResolver.baseFloor(new ChunkInfo("zone2", ""), SETTINGS), 1e-9,
                "authored casing never splits a mapping from the native name");
    }

    @Test
    void escalationIsZeroInsideTheStartRadius() {
        assertEquals(0.0, ZoneDifficultyResolver.escalationBonus(4999.0, 5000.0, 500.0, 92.0), 1e-9);
        assertEquals(0.0, ZoneDifficultyResolver.escalationBonus(5000.0, 5000.0, 500.0, 92.0), 1e-9);
    }

    @Test
    void escalationClimbsLinearlyThenCaps() {
        assertEquals(1.0, ZoneDifficultyResolver.escalationBonus(5500.0, 5000.0, 500.0, 92.0), 1e-9,
                "+1 per BlocksPerPoint past the start radius");
        assertEquals(20.0, ZoneDifficultyResolver.escalationBonus(15000.0, 5000.0, 500.0, 92.0), 1e-9);
        assertEquals(92.0, ZoneDifficultyResolver.escalationBonus(1_000_000.0, 5000.0, 500.0, 92.0), 1e-9,
                "a million blocks out saturates at MaxBonus (the frontier is deadly, not infinite)");
    }

    @Test
    void anUnsetOriginAxisReadsTheWorldSpawnPoint() {
        // The whole "unset = the spawn point" contract: a null authored axis is the spawn axis, exactly, and an
        // authored one (negative included) replaces it. Nothing else decides where the ramp is measured from.
        assertEquals(128.5, ZoneDifficultyResolver.originAxis(null, 128.5), 0.0, "unset: the spawn point");
        assertEquals(-4000.0, ZoneDifficultyResolver.originAxis(-4000.0, 128.5), 0.0, "authored: pinned");
        assertEquals(0.0, ZoneDifficultyResolver.originAxis(0.0, 128.5), 0.0,
                "an authored zero is a real coordinate, not an absence");
    }

    @Test
    void distanceIsMeasuredFromTheOriginToTheChunkCentre() {
        // Chunk (0, 0) is centred at block (16, 16); from an origin AT that centre the distance is zero, and the
        // measure is XZ Euclidean (no Y anywhere in it), which is why the origin has no Y leaf.
        assertEquals(0.0, ZoneDifficultyResolver.distanceFrom(16.0, 16.0, 0, 0), 1e-9);
        assertEquals(32.0, ZoneDifficultyResolver.distanceFrom(16.0, 16.0, 1, 0), 1e-9, "one chunk east: 32 blocks");
        assertEquals(Math.sqrt(2.0) * 32.0, ZoneDifficultyResolver.distanceFrom(16.0, 16.0, 1, 1), 1e-9,
                "one chunk diagonally: the hypotenuse");
        // Moving the origin moves the reading: the same chunk sits 1000 blocks from an origin 1000 blocks west.
        assertEquals(1000.0, ZoneDifficultyResolver.distanceFrom(16.0 - 1000.0, 16.0, 0, 0), 1e-9);
        // The unset path and the authored-at-the-spawn-point path are the SAME number, so authoring the origin
        // at the spawn point changes nothing (and an unset origin measures from where it always did).
        double spawnX = 512.0;
        double spawnZ = -768.0;
        assertEquals(ZoneDifficultyResolver.distanceFrom(spawnX, spawnZ, 40, -30),
                ZoneDifficultyResolver.distanceFrom(ZoneDifficultyResolver.originAxis(null, spawnX),
                        ZoneDifficultyResolver.originAxis(null, spawnZ), 40, -30), 0.0);
    }

    @Test
    void startRingIsIndependentOfTheEscalationStartRadius() {
        // The protected ring reads its OWN radius: 0 (the "no ring" value) is never inside, whatever the
        // distance, so player/group scaling applies everywhere by default.
        assertFalse(ZoneDifficultyResolver.insideStartRing(0.0, 0.0), "ring radius 0 = no ring");
        assertFalse(ZoneDifficultyResolver.insideStartRing(100.0, 0.0), "ring radius 0 = no ring");
        assertFalse(ZoneDifficultyResolver.insideStartRing(100.0, -50.0), "a negative radius disables the ring");
        // A real ring: inside at and below the radius, outside beyond it.
        assertTrue(ZoneDifficultyResolver.insideStartRing(100.0, 500.0), "inside the ring");
        assertTrue(ZoneDifficultyResolver.insideStartRing(500.0, 500.0), "the boundary counts as inside");
        assertFalse(ZoneDifficultyResolver.insideStartRing(600.0, 500.0), "outside the ring");
        // Pinned together: a LARGE escalation start radius yields no escalation bonus at close range, yet
        // must not suppress player scaling - the two knobs are read independently.
        assertEquals(0.0, ZoneDifficultyResolver.escalationBonus(100.0, 9000.0, 500.0, 90.0), 1e-9,
                "no escalation bonus inside the escalation start radius");
        assertFalse(ZoneDifficultyResolver.insideStartRing(100.0, 0.0),
                "and with no protected ring authored, player scaling still applies at that same spot");
    }

    @Test
    void degenerateEscalationInputsAreSafe() {
        assertEquals(0.0, ZoneDifficultyResolver.escalationBonus(9999.0, 5000.0, 0.0, 92.0), 1e-9,
                "a zero slope never divides by zero");
        assertEquals(0.0, ZoneDifficultyResolver.escalationBonus(9999.0, 5000.0, 500.0, 0.0), 1e-9,
                "a zero cap disables the bonus");
    }

    @Test
    void difficultyConfigIndexResolvesExactThenWildcard() {
        DifficultyConfig cfg = DifficultyConfig.getInstance();
        cfg.mergePackLayer(Map.of(
                "zone2", zone("zone2", "Zone2", 22.0),
                "zoneany", zone("zoneany", "*", 10.0)));
        assertEquals(22.0, cfg.zoneFloor("Zone2"), 1e-9, "exact");
        assertEquals(10.0, cfg.zoneFloor("Zone7"), 1e-9, "wildcard");
        assertNull(cfg.biomeFloor("Ocean1"), "no biome mappings loaded");
        // An owner overlay re-points one mapping; the derived index rebuilds.
        cfg.mergeOwnerLayer(Map.of("zone2", zone("zone2", "Zone2", 60.0)));
        assertEquals(60.0, cfg.zoneFloor("Zone2"), 1e-9, "owner layer wins and the index rebuilt");
    }

    @Test
    void difficultyConfigSplitsSpecificFromWildcard() {
        DifficultyConfig cfg = DifficultyConfig.getInstance();
        cfg.mergePackLayer(Map.of(
                "zone2", zone("zone2", "Zone2", 22.0),
                "zoneany", zone("zoneany", "*", 10.0)));
        assertEquals(22.0, cfg.zoneFloorSpecific("Zone2_Shore"), 1e-9,
                "specific query prefix-matches the compound name");
        assertNull(cfg.zoneFloorSpecific("Zone7"), "specific query never falls back to the wildcard");
        assertEquals(10.0, cfg.zoneWildcard(), 1e-9, "wildcard exposed separately");
        assertNull(cfg.biomeWildcard(), "no biome wildcard authored");
    }
}
