package com.ziggfreed.mmomobscaling.rarity;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Predicate;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.ziggfreed.common.util.SplitMix64;
import com.ziggfreed.mmomobscaling.world.LandTable;

/**
 * The rarity ladder, prepared once at asset load and rolled allocation-lightly at spawn: every folded
 * {@link Rarity}, weakest first ({@code Rank}, then id). A spawn does a two-draw deterministic roll against its
 * land's {@link LandTable}: the special chance (plain vs special), then a pick among the tiers the mob may be,
 * weighted by the share the table gives each. A forced tier is then folded in as a FLOOR via {@link #strongerOf};
 * one with no share in any land (the boss tier) appears by force alone.
 *
 * <p>The same ordering also gives {@link #tierOf} - each tier's position on the ladder, counting
 * up from a plain mob - which is what content outside this mod reads when it wants "elite or better"
 * rather than one named tier.
 *
 * <p>Deterministic for a given {@link SplitMix64} seed, so a chunk reload re-rolls identically. The tier set
 * is tiny (a handful), so the per-spawn pass over it is cheap.
 */
public final class RarityRoster {

    /** Every folded tier, weakest first. */
    private final List<Rarity> ladder;

    /** Lower-cased rarity id to its {@link #tierOf} ordinal, built once beside {@link #ladder}. */
    private final Map<String, Integer> tiers;

    private RarityRoster(@Nonnull List<Rarity> ladder, @Nonnull Map<String, Integer> tiers) {
        this.ladder = ladder;
        this.tiers = tiers;
    }

    /** Build from the folded rarities; the order is a pure function of the asset SET ({@link Rarity#compareStrength}). */
    @Nonnull
    public static RarityRoster build(@Nonnull Collection<Rarity> rarities) {
        List<Rarity> ladder = new ArrayList<>();
        for (Rarity r : rarities) {
            if (r != null) {
                ladder.add(r);
            }
        }
        ladder.sort(Rarity::compareStrength);
        // Each tier's LADDER POSITION: the weakest authored tier is 1 and each stronger one is a step up, with 0
        // left for a plain mob. Deriving it from the tiers themselves is what lets a pack insert a tier mid-ladder
        // and have everything above it move up, instead of an authored number that would then mean two different
        // things.
        Map<String, Integer> tiers = new HashMap<>();
        for (int i = 0; i < ladder.size(); i++) {
            tiers.put(ladder.get(i).id().toLowerCase(Locale.ROOT), i + 1);
        }
        return new RarityRoster(List.copyOf(ladder), Map.copyOf(tiers));
    }

    /** Every tier, weakest first. */
    @Nonnull
    public List<Rarity> ladder() {
        return ladder;
    }

    /**
     * Where {@code rarityId} sits on the ladder: {@code 0} for a plain mob (a blank or unknown id),
     * {@code 1} for the weakest authored tier, one more for each stronger one. Matched without regard
     * to case, like every other id in this mod.
     */
    public int tierOf(@Nullable String rarityId) {
        if (rarityId == null || rarityId.isEmpty()) {
            return 0;
        }
        Integer tier = tiers.get(rarityId.toLowerCase(Locale.ROOT));
        return tier == null ? 0 : tier;
    }

    /**
     * The strongest tier {@code forcedEligible} accepts, or {@code null} when nothing forces this mob. The
     * caller builds the predicate from the mob's identity (the tier's {@code ForceGroups}/{@code ForceRoles}
     * lists via {@code family/MobFamilyMatcher}, ANDed with any per-world pool gate). Consumes NO RNG and asks
     * no land, so a tier with no share anywhere can still be forced onto a family.
     */
    @Nullable
    public Rarity forced(@Nonnull Predicate<Rarity> forcedEligible) {
        for (int i = ladder.size() - 1; i >= 0; i--) {
            if (forcedEligible.test(ladder.get(i))) {
                return ladder.get(i);
            }
        }
        return null;
    }

    /**
     * The stronger of two tiers (either may be {@code null} = plain), by
     * {@link Rarity#compareStrength(Rarity)}. This is what makes a FORCED tier a floor rather than a pin: a
     * normal roll that lands higher still wins.
     */
    @Nullable
    public static Rarity strongerOf(@Nullable Rarity a, @Nullable Rarity b) {
        if (a == null) {
            return b;
        }
        if (b == null) {
            return a;
        }
        return a.compareStrength(b) >= 0 ? a : b;
    }

    /**
     * Roll a rarity for a mob where {@code table} stands. Returns {@code null} for PLAIN (no special rarity): the
     * special chance failed, or no tier this mob may be has a share there.
     *
     * <p>Both draws are spent before anything can return, so whatever the ladder, the table or the mob's family
     * leaves out, the variant and the affixes after it read the same numbers off the mob's seed.
     *
     * @param table    the place's special chance and tier shares
     * @param rng      a per-mob deterministic generator (draws EXACTLY twice here)
     * @param eligible per-mob gate (family filter ANDed with any per-world pool gate): {@code true} = this tier may
     *                 roll on this mob
     */
    @Nullable
    public Rarity pick(@Nonnull LandTable table, @Nonnull SplitMix64 rng, @Nonnull Predicate<Rarity> eligible) {
        double gate = rng.nextDouble();
        double draw = rng.nextDouble();
        if (gate >= table.specialChance()) {
            return null; // plain
        }
        double total = 0.0;
        for (Rarity r : ladder) {
            if (eligible.test(r)) {
                total += table.shareOf(r.id());
            }
        }
        if (total <= 0.0) {
            return null; // no tier this mob may be has a share here
        }
        double roll = draw * total;
        double acc = 0.0;
        for (Rarity r : ladder) {
            if (!eligible.test(r)) {
                continue;
            }
            acc += table.shareOf(r.id());
            if (roll < acc) {
                return r;
            }
        }
        return null; // numerical guard (rounding); treat as plain
    }

    /** Number of tiers (test/inspect hook). */
    public int size() {
        return ladder.size();
    }
}
