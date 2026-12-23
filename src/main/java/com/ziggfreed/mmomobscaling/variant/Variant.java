package com.ziggfreed.mmomobscaling.variant;

import java.util.List;
import java.util.Locale;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.ziggfreed.common.loot.LootRef;
import com.ziggfreed.mmomobscaling.family.FamilyFilter;
import com.ziggfreed.mmomobscaling.scaling.Step;

/**
 * A resolved mob VARIANT: a family-flavored OVERLAY that stacks on top of a base rarity (the runtime model
 * decoded from a {@code Server/MmoMobScaling/Variants/*.json} {@link com.ziggfreed.mmomobscaling.asset.VariantAsset}).
 * Immutable, pure data, no engine coupling.
 *
 * <p>A variant is a SECOND, independent roll axis beside the {@link com.ziggfreed.mmomobscaling.rarity.Rarity}
 * ladder: a mob rolls its base rarity as before, then INDEPENDENTLY rolls at most one variant (family-gated).
 * The two compose - "Horrific Epic Spider" is an epic base + a horrific overlay. Like a rarity, a variant adds a
 * fixed {@link #step} to the mob's health and hits (the rarity's and the variant's multiply together,
 * {@code com.ziggfreed.mmomobscaling.scaling.MobStrength}), and it contributes its OWN affix slots + allow-list (so an
 * affix can be variant-exclusive via the affix's {@code AllowedVariants} gate - the transitive "spider-only
 * venom" pattern). A variant carries NO aura/body-tint of its own beyond a fallback (the RARITY owns the
 * single tint channel); its identity is the name decoration + its affix(es).
 *
 * <p>{@link #chance} is this variant's ABSOLUTE spawn probability on an eligible mob (not a relative weight):
 * {@link VariantRoster} draws once and the chances of all eligible variants partition the roll, with the
 * remainder = no variant. Author the chances of co-occurring variants to sum to at most 1.0.
 *
 * <p>{@link #loot} is this overlay's OWN death loot, in the shared ziggfreed-common {@code LootRef}
 * vocabulary (mirrors {@code Rarity.loot}): it is rolled IN ADDITION to the base rarity's, so a variant
 * stacks its own finds on top rather than replacing them. {@code null} means the variant adds nothing to
 * what the base tier already pays.
 */
public record Variant(
        @Nonnull String id,
        @Nonnull String displayNameKey,
        double chance,
        double minDifficulty,
        @Nonnull Step step,
        double lootMult,
        int affixSlots,
        @Nonnull List<String> allowedAffixes,
        @Nonnull List<String> allowedRarities,
        @Nullable String auraEffectId,
        @Nonnull String nameColor,
        @Nonnull FamilyFilter familyFilter,
        @Nullable LootRef loot) {

    /** The fallback display colour when a variant authors no {@code NameColor} (plain white). */
    public static final String DEFAULT_NAME_COLOR = "#ffffff";

    public Variant {
        allowedAffixes = List.copyOf(allowedAffixes);
        allowedRarities = List.copyOf(allowedRarities);
    }

    /**
     * Convenience constructor without a requires-rarity gate / aura / display colour / family filter /
     * death loot (defaults: any base rarity, no aura, white, {@link FamilyFilter#ALLOW_ALL}, no
     * {@link #loot}).
     */
    public Variant(@Nonnull String id, @Nonnull String displayNameKey, double chance, double minDifficulty,
            @Nonnull Step step, double lootMult,
            int affixSlots, @Nonnull List<String> allowedAffixes) {
        this(id, displayNameKey, chance, minDifficulty, step, lootMult,
                affixSlots, allowedAffixes, List.of("*"), null, "", FamilyFilter.ALLOW_ALL, null);
    }

    /**
     * Convenience constructor with a display colour + family filter but no requires-rarity gate / aura /
     * death loot (any base rarity, no aura, no {@link #loot}).
     */
    public Variant(@Nonnull String id, @Nonnull String displayNameKey, double chance, double minDifficulty,
            @Nonnull Step step, double lootMult,
            int affixSlots, @Nonnull List<String> allowedAffixes, @Nonnull String nameColor,
            @Nonnull FamilyFilter familyFilter) {
        this(id, displayNameKey, chance, minDifficulty, step, lootMult,
                affixSlots, allowedAffixes, List.of("*"), null, nameColor, familyFilter, null);
    }

    /**
     * Convenience constructor with the full requires-rarity gate / aura / display colour / family filter
     * but no death loot ({@link #loot} = none).
     */
    public Variant(@Nonnull String id, @Nonnull String displayNameKey, double chance, double minDifficulty,
            @Nonnull Step step, double lootMult,
            int affixSlots, @Nonnull List<String> allowedAffixes, @Nonnull List<String> allowedRarities,
            @Nullable String auraEffectId, @Nonnull String nameColor, @Nonnull FamilyFilter familyFilter) {
        this(id, displayNameKey, chance, minDifficulty, step, lootMult,
                affixSlots, allowedAffixes, allowedRarities, auraEffectId, nameColor,
                familyFilter, null);
    }

    /** The authored HUD/name display colour ({@code #rrggbb}); {@link #DEFAULT_NAME_COLOR} when unset. */
    @Nonnull
    public String displayColor() {
        return nameColor.isBlank() ? DEFAULT_NAME_COLOR : nameColor;
    }

    /** True when this variant may grant the given affix id. A wildcard {@code "*"} allows all; {@code []} allows none. */
    public boolean allowsAffix(@Nonnull String affixId) {
        return matches(allowedAffixes, affixId);
    }

    /**
     * True when this variant may overlay the given BASE rarity id. A wildcard {@code "*"} allows any base
     * (including a PLAIN mob, whose base id is {@code ""}); a specific list requires the base rarity id to be
     * present (so a plain mob only matches {@code "*"}). Mirrors {@code Rarity.allowsAffix}.
     */
    public boolean allowsRarity(@Nonnull String baseRarityId) {
        return matches(allowedRarities, baseRarityId);
    }

    private static boolean matches(@Nonnull List<String> ids, @Nonnull String want) {
        String w = want.toLowerCase(Locale.ROOT);
        for (String id : ids) {
            if ("*".equals(id) || id.toLowerCase(Locale.ROOT).equals(w)) {
                return true;
            }
        }
        return false;
    }
}
