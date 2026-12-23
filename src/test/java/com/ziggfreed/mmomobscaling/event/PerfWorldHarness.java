package com.ziggfreed.mmomobscaling.event;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Predicate;

import javax.annotation.Nonnull;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.codec.util.RawJsonReader;
import com.hypixel.hytale.server.core.Message;
import com.ziggfreed.common.util.SplitMix64;
import com.ziggfreed.mmomobscaling.affix.Affix;
import com.ziggfreed.mmomobscaling.affix.AffixRoster;
import com.ziggfreed.mmomobscaling.asset.AffixAsset;
import com.ziggfreed.mmomobscaling.asset.RarityAsset;
import com.ziggfreed.mmomobscaling.asset.VariantAsset;
import com.ziggfreed.mmomobscaling.family.FamilyFilter;
import com.ziggfreed.mmomobscaling.rarity.Rarity;
import com.ziggfreed.mmomobscaling.rarity.RarityRoster;
import com.ziggfreed.mmomobscaling.scaling.LandMatch;
import com.ziggfreed.mmomobscaling.scaling.MobScaleResult;
import com.ziggfreed.mmomobscaling.scaling.MobStrength;
import com.ziggfreed.mmomobscaling.scaling.Pace;
import com.ziggfreed.mmomobscaling.variant.Variant;
import com.ziggfreed.mmomobscaling.variant.VariantRoster;
import com.ziggfreed.mmomobscaling.world.LandTable;

/**
 * The W slice's timing harness for a mob's spawn roll (perf round 2, Dec 13): the pure half of
 * {@link MobScalingRollSystem}'s roll on the shipped rarities, variant and affixes (the seeded draw, the forced
 * tier, the rarity, variant and affix picks, the strength and the decorated name), with the family gate read on the
 * role name alone (the native NPCGroup half needs the engine). The ECS half (the stamp, the health modifier, the
 * effects) is not measured here.
 *
 * <p>Off by default: it runs only with the environment variable {@code ZIG_PERF_WORLD=1} (this build forwards
 * no system property to its tests). It asserts no timing; it writes its table to
 * {@code build/perf-world/mob-scaling.txt}.
 */
@EnabledIfEnvironmentVariable(named = "ZIG_PERF_WORLD", matches = "1")
class PerfWorldHarness {

    private static final String ROOT = "/Server/MmoMobScaling/";
    private static final String[] RARITIES = {"Rare", "Epic", "Legendary", "Boss"};
    private static final String[] VARIANTS = {"Horrific"};
    private static final String[] AFFIXES = {"Armored", "Freezing", "Rallying", "Stalwart", "Swift", "Vampiric",
            "Venomous", "Ward_Arcane", "Ward_Earth", "Ward_Fire", "Ward_Ice", "Ward_Life", "Ward_Lightning",
            "Ward_Void", "Ward_Water"};
    private static final String[] ROLES = {"Spider_Cave", "Skeleton_Fighter", "Trork_Warrior", "Wolf_Black",
            "Goblin_Scrapper", "Spider_Broodmother", "Zombie", "Bear_Grizzly"};
    /** A test pace, never the shipped numbers: the product's cost does not depend on it. */
    private static final Pace PACE = new Pace(1.5, 1.25);
    /** A test land, never a shipped one: every rolled tier has a share. */
    private static final LandTable LAND =
            LandTable.NONE.with(0.3, Map.of("Rare", 70.0, "Epic", 25.0, "Legendary", 5.0));

    @Test
    void spawnRollOnTheShippedRosters() throws Exception {
        List<Rarity> rarities = new ArrayList<>();
        for (String id : RARITIES) {
            rarities.add(RarityAsset.CODEC.decodeJson(reader("Rarities/" + id), new ExtraInfo()).toRarity(id));
        }
        List<Variant> variants = new ArrayList<>();
        for (String id : VARIANTS) {
            variants.add(VariantAsset.CODEC.decodeJson(reader("Variants/" + id), new ExtraInfo()).toVariant(id));
        }
        List<Affix> affixes = new ArrayList<>();
        for (String id : AFFIXES) {
            affixes.add(AffixAsset.CODEC.decodeJson(reader("Affixes/" + id), new ExtraInfo()).toAffix(id));
        }
        RarityRoster rarityRoster = RarityRoster.build(rarities);
        VariantRoster variantRoster = VariantRoster.build(variants);
        AffixRoster affixRoster = AffixRoster.build(affixes);
        Message base = Message.translation("fixture.npc.name");

        int warm = 50_000;
        int runs = 200_000;
        long sink = 0;
        for (int i = 0; i < warm; i++) {
            sink += roll(i, rarityRoster, variantRoster, affixRoster, base);
        }
        long t0 = System.nanoTime();
        for (int i = 0; i < runs; i++) {
            sink += roll(warm + i, rarityRoster, variantRoster, affixRoster, base);
        }
        double perRollNs = (System.nanoTime() - t0) / (double) runs;
        assertTrue(sink > 0, "the rolls ran");

        StringBuilder out = new StringBuilder();
        out.append("Mob Scaling spawn roll, pure half (shipped rosters: ").append(rarities.size()).append(" rarities, ")
                .append(variants.size()).append(" variant, ").append(affixes.size()).append(" affixes)\n");
        out.append(String.format(Locale.ROOT, "%-34s %12s%n", "step", "per spawn us"));
        out.append(String.format(Locale.ROOT, "%-34s %12.3f%n", "seed+forced+pick x3+strength+name", perRollNs / 1000.0));
        out.append(String.format(Locale.ROOT, "%-34s %12d%n", "rolls timed", runs));
        report(out.toString());
    }

    /** One spawn's pure roll, as {@link MobScalingRollSystem} runs it; answers a number so nothing is elided. */
    private static long roll(int i, @Nonnull RarityRoster rarityRoster, @Nonnull VariantRoster variantRoster,
            @Nonnull AffixRoster affixRoster, @Nonnull Message base) {
        String role = ROLES[i % ROLES.length];
        SplitMix64 rng = new SplitMix64(0x9E3779B97F4A7C15L * (i + 1));
        Predicate<Rarity> rarityEligible = r -> eligible(r.familyFilter(), role);
        Predicate<Variant> variantEligible = v -> eligible(v.familyFilter(), role);
        Rarity forced = rarityRoster.forced(r -> r.familyFilter().hasForce() && r.familyFilter().forcesRole(role));
        Rarity rolled = rarityRoster.pick(LAND, rng, rarityEligible);
        Rarity rarity = RarityRoster.strongerOf(rolled, forced);
        Variant variant = variantRoster.pick(rarity != null ? rarity.id() : "", 1.0, rng, variantEligible);
        List<Affix> picked = affixRoster.pick(rarity, variant, 0, a -> true, rng);
        MobScaleResult result = MobStrength.of(PACE, rarity, variant, LandMatch.NONE, picked,
                MobScaleResult.SCOPE_HOSTILE);
        Message name = (rarity != null || variant != null) ? MobScalingRollSystem.decoratedName(base, rarity, variant)
                : base;
        return 1L + picked.size() + (long) result.hpMult() + (name == base ? 0 : 1);
    }

    /** {@code MobFamilyMatcher.eligible} on the role name alone (no native group membership off the engine). */
    private static boolean eligible(@Nonnull FamilyFilter filter, @Nonnull String role) {
        if (filter.isUnrestricted()) {
            return true;
        }
        if (filter.hasForce() && filter.forcesRole(role)) {
            return true;
        }
        if (filter.deniesRole(role)) {
            return false;
        }
        return filter.allowsAll() || filter.allowsRole(role);
    }

    @Nonnull
    private static RawJsonReader reader(@Nonnull String file) throws Exception {
        try (InputStream in = PerfWorldHarness.class.getResourceAsStream(ROOT + file + ".json")) {
            assertNotNull(in, "shipped file on the classpath: " + file);
            return RawJsonReader.fromJsonString(new String(in.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    private static void report(@Nonnull String table) throws IOException {
        System.out.println(table);
        Path dir = Paths.get("build", "perf-world");
        Files.createDirectories(dir);
        Files.writeString(dir.resolve("mob-scaling.txt"), table, StandardCharsets.UTF_8);
    }
}
