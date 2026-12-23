package com.ziggfreed.mmomobscaling.config;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.ziggfreed.common.factor.FactorCondition;
import com.ziggfreed.common.factor.ModGates;
import com.ziggfreed.common.loot.LootGrants;
import com.ziggfreed.common.loot.LootRef;
import com.ziggfreed.common.loot.LootableValidator;
import com.ziggfreed.common.loot.Roll;
import com.ziggfreed.common.loot.reward.RewardKindRegistry;
import com.ziggfreed.common.match.NamePattern.Kind;
import com.ziggfreed.common.progress.gate.GateSpec;
import com.ziggfreed.common.validation.Finding;
import com.ziggfreed.common.world.MatchRank;
import com.ziggfreed.common.world.WorldNameMatcher.Pattern;
import com.ziggfreed.common.world.WhereValidator;
import com.ziggfreed.common.world.WorldSelector;
import com.ziggfreed.mmomobscaling.affix.Affix;
import com.ziggfreed.mmomobscaling.affix.AffixCry;
import com.ziggfreed.mmomobscaling.caster.CasterCadence;
import com.ziggfreed.mmomobscaling.caster.CasterEntry;
import com.ziggfreed.mmomobscaling.caster.CasterRoster;
import com.ziggfreed.mmomobscaling.asset.AffixAsset;
import com.ziggfreed.mmomobscaling.asset.LandAsset;
import com.ziggfreed.mmomobscaling.asset.MatchAsset;
import com.ziggfreed.mmomobscaling.asset.MobScalingSettingsAsset;
import com.ziggfreed.mmomobscaling.asset.MobScalingSettingsAsset.Pace;
import com.ziggfreed.mmomobscaling.asset.MobScalingSettingsAsset.Party;
import com.ziggfreed.mmomobscaling.asset.WorldSettings;
import com.ziggfreed.mmomobscaling.family.FamilyFilter;
import com.ziggfreed.mmomobscaling.rarity.Rarity;
import com.ziggfreed.mmomobscaling.scaling.Step;
import com.ziggfreed.mmomobscaling.scaling.StrengthRange;
import com.ziggfreed.mmomobscaling.variant.Variant;
import com.ziggfreed.mmomobscaling.world.LandTable;

/**
 * Value-sanity validation over the FOLDED rarity/affix content (jar + pack + owner), run once per
 * {@code LoadedAssetsEvent} fold by {@code MobScalingAssetRegistrar} and logged as warnings; a finding
 * never blocks the load (bad content degrades, it does not kill the mod). Pure logic (no engine types),
 * unit-tested.
 *
 * <p>Two families of check live here:
 * <ul>
 *   <li><b>Value + shape</b> ({@code validateRarities}, {@code validateAffixes}, ...) - pure range and
 *       self-contradiction rules, run per store fold.</li>
 *   <li><b>Reference EXISTENCE</b> ({@code validate*References}, taking a {@link ReferenceResolvers}) -
 *       "does the id this content points at actually resolve to an asset". These stay pure by taking the
 *       live asset lookups as injected predicates, and they run ONCE at boot, after every store has loaded, rather than per
 *       fold: a per-fold check would race the load order of the stores it reads. The per-spawn warn-once
 *       sites (the effect-apply system, the loot-drop system, the family matcher) stay exactly as they
 *       are - this is an EARLIER, whole-catalog report of the same class of typo, not a replacement.</li>
 * </ul>
 */
public final class ScalingContentValidator {

    /**
     * The exact {@code AnimationSlot} enum names the engine's {@code AnimationSlot.valueOf} accepts
     * (case-sensitive, mirrored here rather than depending on the engine enum so this class stays
     * pure/engine-decoupled like the rest of this validator).
     */
    private static final Set<String> KNOWN_ANIMATION_SLOTS =
            Set.of("Movement", "Status", "Action", "Face", "Emote");

    private ScalingContentValidator() {
    }

    /** Validate folded rarities; one human-readable finding per violation (empty = clean). */
    @Nonnull
    public static List<String> validateRarities(@Nonnull Collection<Rarity> rarities) {
        List<String> findings = new ArrayList<>();
        for (Rarity r : rarities) {
            String at = "rarity '" + r.id() + "'";
            findings.addAll(stepFindings(at, r.step()));
            if (r.rank() == null) {
                findings.add(at + ": no Rank, so it sorts under every ranked tier (the shipped ones use 10, 20, 30"
                        + " and 40)");
            }
            if (r.lootMult() < 0) {
                findings.add(at + ": LootMult must be >= 0");
            }
            if (r.affixSlots() < 0) {
                findings.add(at + ": AffixSlots must be >= 0");
            }
            // NameColor is hand-authored JSON consumed verbatim as a UI TextColor; a malformed value
            // fails silently in-game, so surface it here (absent/empty = the white fallback, fine).
            if (!r.nameColor().isBlank() && !r.nameColor().matches("#[0-9a-fA-F]{6}")) {
                findings.add(at + ": NameColor must be #rrggbb or absent (got '" + r.nameColor() + "')");
            }
            // A tier whose family filter can NEVER match is dead content: it costs a roster slot but can never
            // be picked. Only the PURE self-contradictions are checkable here (a "*" deny nukes everything; an
            // id in both allow + deny is a dead allow entry since deny wins; an id in both force + deny is a
            // dead DENY entry since force wins). Whether a referenced NPCGroup id EXISTS needs the live asset
            // map, so that check is warn-once in MobFamilyMatcher at resolve time (mirrors the AuraEffectId /
            // Loot existence checks below). Whether any land gives the tier a share is the boot's
            // validateLandReferences.
            findings.addAll(familyFilterFindings(at, r.familyFilter()));
        }
        return findings;
    }

    /** Pure self-contradiction findings for a rarity's family filter (deny-all / allow-entry-also-denied). */
    @Nonnull
    private static List<String> familyFilterFindings(@Nonnull String at, @Nonnull FamilyFilter filter) {
        List<String> findings = new ArrayList<>();
        // A deny-all is only dead content when nothing forces the entry (force outranks deny).
        if (!filter.hasForce() && (filter.denyRoles().contains("*") || filter.denyGroups().contains("*"))) {
            findings.add(at + ": Families deny list contains '*' - this tier can never roll (denies everything)");
        }
        for (String id : filter.forceGroups()) {
            if (filter.denyGroups().contains(id)) {
                findings.add(at + ": Families group '" + id + "' is in both ForceGroups and DenyGroups"
                        + " (force wins, so the deny entry is dead)");
            }
        }
        for (String pattern : filter.forceRoles()) {
            if (filter.denyRoles().contains(pattern)) {
                findings.add(at + ": Families role pattern '" + pattern + "' is in both ForceRoles and DenyRoles"
                        + " (force wins, so the deny entry is dead)");
            }
        }
        for (String id : filter.allowGroups()) {
            if (filter.denyGroups().contains(id)) {
                findings.add(at + ": Families group '" + id + "' is in both AllowGroups and DenyGroups"
                        + " (deny wins, so the allow entry is dead)");
            }
        }
        for (String pattern : filter.allowRoles()) {
            if (filter.denyRoles().contains(pattern)) {
                findings.add(at + ": Families role pattern '" + pattern + "' is in both AllowRoles and DenyRoles"
                        + " (deny wins, so the allow entry is dead)");
            }
        }
        return findings;
    }

    /** Validate folded variants; one human-readable finding per violation (empty = clean). */
    @Nonnull
    public static List<String> validateVariants(@Nonnull Collection<Variant> variants) {
        List<String> findings = new ArrayList<>();
        for (Variant v : variants) {
            String at = "variant '" + v.id() + "'";
            if (v.chance() < 0 || v.chance() > 1) {
                findings.add(at + ": Chance must be in [0,1] (0 = not rollable)");
            }
            findings.addAll(stepFindings(at, v.step()));
            if (v.lootMult() < 0) {
                findings.add(at + ": LootMult must be >= 0");
            }
            if (v.affixSlots() < 0) {
                findings.add(at + ": AffixSlots must be >= 0");
            }
            if (!v.nameColor().isBlank() && !v.nameColor().matches("#[0-9a-fA-F]{6}")) {
                findings.add(at + ": NameColor must be #rrggbb or absent (got '" + v.nameColor() + "')");
            }
            // Same dead-filter self-contradiction check as rarities, for a rollable (Chance > 0) variant.
            if (v.chance() > 0) {
                findings.addAll(familyFilterFindings(at, v.familyFilter()));
                // An explicit empty AllowedRarities means "overlays no base rarity" - the variant can never
                // roll (absent defaults to ["*"], so only an authored [] hits this).
                if (v.allowedRarities().isEmpty()) {
                    findings.add(at + ": Roll.AllowedRarities is empty - this variant can never roll"
                            + " (use [\"*\"] for any base, or list the base rarities it may overlay)");
                }
            }
        }
        return findings;
    }

    /** Validate folded affixes; one human-readable finding per violation (empty = clean). */
    @Nonnull
    public static List<String> validateAffixes(@Nonnull Collection<Affix> affixes) {
        List<String> findings = new ArrayList<>();
        for (Affix a : affixes) {
            String at = "affix '" + a.id() + "'";
            if (a.spawnWeight() < 0) {
                findings.add(at + ": Weight must be >= 0");
            }
            boolean stat = Affix.KIND_STAT.equals(a.kind());
            boolean behavioral = Affix.KIND_BEHAVIORAL.equals(a.kind());
            boolean hybrid = Affix.KIND_HYBRID.equals(a.kind());
            if (!stat && !behavioral && !hybrid) {
                findings.add(at + ": unknown Kind '" + a.kind() + "' (STAT | BEHAVIORAL | HYBRID)");
            }
            // A pure-STAT affix is its native effect: with none named it does literally nothing.
            if (stat && isBlank(a.effectId())) {
                findings.add(at + ": STAT affix with no EffectId is a no-op");
            }
            // A behavioral/hybrid affix without a BehaviorId never dispatches its on-hit policy, unless its
            // behaviour is its own authored war cry.
            if ((behavioral || hybrid) && isBlank(a.behaviorId()) && a.cry() == null) {
                findings.add(at + ": " + a.kind() + " affix needs a BehaviorId to dispatch");
            }
            AffixCry cry = a.cry();
            if (cry != null) {
                if (cry.buffEffectId() == null) {
                    findings.add(at + ": Cry names no BuffEffectId, so the cry rallies no one");
                }
                if (cry.buffSeconds() <= 0) {
                    findings.add(at + ": Cry.BuffSeconds must be above 0, or the buff ends as it lands");
                }
                if (cry.repeatMaxSeconds() <= 0) {
                    findings.add(at + ": Cry.RepeatMaxSeconds must be above 0, or the mob cries again at once");
                }
            }
        }
        return findings;
    }

    /**
     * Name every affix whose {@code Requires} holds anything but plain mod conditions, in the folded assets
     * ({@code AffixOwnerLayer.layers}): an affix rolls with no player to ask, so the rest is ignored. One finding per
     * affix, listing what is not read.
     */
    @Nonnull
    public static List<String> validateAffixGates(@Nonnull Map<String, AffixAsset> layers) {
        List<String> findings = new ArrayList<>();
        layers.forEach((at, asset) -> {
            List<String> unread = unreadGateParts(asset.requires());
            if (!unread.isEmpty()) {
                findings.add(at + ": Requires holds " + String.join(", ", unread) + ", which an affix does not read:"
                        + " only a plain hytale:mod_installed condition at the top level of Factors, with \"Min\": 1 or"
                        + " \"Max\": 0, decides whether the affix is used");
            }
        });
        return findings;
    }

    /** The parts of a file-level {@code Requires} the mod gate does not read, as the file spells them. */
    @Nonnull
    private static List<String> unreadGateParts(@Nullable GateSpec requires) {
        List<String> parts = new ArrayList<>();
        if (requires == null) {
            return parts;
        }
        FactorCondition[] factors = requires.factorsOrEmpty();
        for (int i = 0; i < factors.length; i++) {
            if (!ModGates.isPresenceGate(factors[i]) && !ModGates.isAbsenceGate(factors[i])) {
                String factor = factors[i] == null ? null : factors[i].getFactor();
                parts.add("Factors[" + i + "] (" + (isBlank(factor) ? "no Factor" : factor) + ")");
            }
        }
        if (requires.getPermission() != null) {
            parts.add("Permission");
        }
        if (requires.questsOrEmpty().length > 0) {
            parts.add("Quests");
        }
        if (!requires.customOrEmpty().isEmpty()) {
            parts.add("Custom");
        }
        if (requires.allOfOrEmpty().length > 0) {
            parts.add("AllOf");
        }
        if (requires.anyOfOrEmpty().length > 0) {
            parts.add("AnyOf");
        }
        if (requires.notOrEmpty().length > 0) {
            parts.add("Not");
        }
        return parts;
    }

    /**
     * Name every {@code Pace} and {@code Party} number and {@code RaritySpawnChance} written out of range, in each settings
     * file as authored ({@code MobScalingConfig.settingsLayers}). The fold holds the number silently, since it runs on every refold.
     */
    @Nonnull
    public static List<String> validateSettings(@Nonnull Map<String, MobScalingSettingsAsset> layers) {
        List<String> findings = new ArrayList<>();
        layers.forEach((at, asset) -> {
            findings.addAll(paceFindings(at, asset.getPace()));
            findings.addAll(partyFindings(at, asset.getParty()));
            chanceFinding(findings, at, "RaritySpawnChance", asset.getRaritySpawnChance());
        });
        return findings;
    }

    /**
     * Name every number written out of range in each land file as authored ({@code LandConfig.layers}); the fold holds
     * it silently.
     */
    @Nonnull
    public static List<String> validateLands(@Nonnull Map<String, LandAsset> layers) {
        List<String> findings = new ArrayList<>();
        layers.forEach((at, asset) -> {
            chanceFinding(findings, at, "SpecialChance", asset.getSpecialChance());
            tierShareFindings(findings, at, asset.getTiers());
        });
        return findings;
    }

    /**
     * Name every share written out of range in each folded match file ({@code MatchOwnerLayer.layers}); the table holds
     * it silently, since it is worked out again whenever a store loads.
     */
    @Nonnull
    public static List<String> validateMatches(@Nonnull Map<String, MatchAsset> layers) {
        List<String> findings = new ArrayList<>();
        layers.forEach((at, asset) -> {
            chanceFinding(findings, at, "Health.Share", asset.getHealthShare());
            chanceFinding(findings, at, "Hits.Share", asset.getHitsShare());
            asset.getLands().forEach((land, share) -> chanceFinding(findings, at, "Lands." + land, share));
        });
        return findings;
    }

    private static void chanceFinding(@Nonnull List<String> out, @Nonnull String at, @Nonnull String field,
            @Nullable Double chance) {
        if (chance != null && !(chance >= 0 && chance <= 1)) {
            out.add(at + ": " + field + " must be from 0 to 1 (got " + chance + "), and "
                    + (chance.isNaN() ? "is read as left out" : "is held to that range"));
        }
    }

    private static void tierShareFindings(@Nonnull List<String> out, @Nonnull String at,
            @Nullable Map<String, Double> tiers) {
        if (tiers == null) {
            return;
        }
        tiers.forEach((tier, share) -> {
            if (share == null || !(share >= 0) || share.isInfinite()) {
                out.add(at + ": Tiers." + tier + " must be a share of 0 or more (got " + share
                        + "), so the tier never rolls there");
            }
        });
    }

    @Nonnull
    private static List<String> paceFindings(@Nonnull String at, @Nullable Pace pace) {
        List<String> findings = new ArrayList<>();
        if (pace != null) {
            rangeFinding(findings, at, "Pace.Health", pace.getHealth(), StrengthRange.PACE);
            rangeFinding(findings, at, "Pace.Damage", pace.getDamage(), StrengthRange.PACE);
        }
        return findings;
    }

    @Nonnull
    private static List<String> partyFindings(@Nonnull String at, @Nullable Party party) {
        List<String> findings = new ArrayList<>();
        if (party != null) {
            rangeFinding(findings, at, "Party.BossPerPlayer", party.getBossPerPlayer(), StrengthRange.BOSS_PER_PLAYER);
            Integer most = party.getBossMostPlayers();
            if (most != null && most < 1) {
                findings.add(at + ": Party.BossMostPlayers must be 1 or more (got " + most + "), and is read as 1");
            }
        }
        return findings;
    }

    @Nonnull
    private static List<String> stepFindings(@Nonnull String at, @Nonnull Step step) {
        List<String> findings = new ArrayList<>();
        rangeFinding(findings, at, "Step.Health", step.health(), StrengthRange.STEP);
        rangeFinding(findings, at, "Step.Hits", step.hits(), StrengthRange.STEP);
        return findings;
    }

    private static void rangeFinding(@Nonnull List<String> out, @Nonnull String at, @Nonnull String field,
            @Nullable Double authored, @Nonnull StrengthRange range) {
        if (!range.holds(authored)) {
            out.add(at + ": " + field + " must be from " + range.min() + " to " + range.max() + " (got " + authored
                    + "), and " + (authored.isNaN() ? "is read as left out" : "is held to that range"));
        }
    }

    // ==================== Reference EXISTENCE (boot-time, injected resolvers) ====================

    /**
     * The live-asset existence lookups the {@code validate*References} checks need, injected so this class
     * stays pure and engine-decoupled. Each predicate answers "does an asset with this id exist"; an implementation that
     * CANNOT answer (store not loaded yet, engine class absent in a unit JVM) MUST return {@code true}, so
     * an unknown degrades to silence instead of a false warning.
     *
     * <p>Deliberately independent predicates rather than one lookup object: a caller may be able to
     * answer some questions and not others, and a new reference kind adds a field without disturbing the
     * rest.
     *
     * <p>{@code rewardKinds} is the reward vocabulary a {@code Loot} block's rewards are checked against
     * (the shared one at boot); {@code null} means "cannot tell", so no reward kind is reported unknown.
     *
     * <p>{@code chainGap} answers what keeps a {@code RootInteraction} that exists from running ({@code ChainRoot.gap});
     * {@code null} is nothing, or "cannot tell".
     */
    public record ReferenceResolvers(
            @Nonnull Predicate<String> effectExists,
            @Nonnull Predicate<String> dropListExists,
            @Nonnull Predicate<String> npcGroupExists,
            @Nonnull Predicate<String> roleExists,
            @Nonnull Predicate<String> interactionExists,
            @Nonnull Predicate<String> lootableExists,
            @Nullable RewardKindRegistry rewardKinds,
            @Nonnull UnaryOperator<String> chainGap) {

        /** The six existence lookups with no reward vocabulary to check against and every chain able to run. */
        public ReferenceResolvers(@Nonnull Predicate<String> effectExists,
                @Nonnull Predicate<String> dropListExists, @Nonnull Predicate<String> npcGroupExists,
                @Nonnull Predicate<String> roleExists, @Nonnull Predicate<String> interactionExists,
                @Nonnull Predicate<String> lootableExists) {
            this(effectExists, dropListExists, npcGroupExists, roleExists, interactionExists, lootableExists, null,
                    id -> null);
        }

        /** Resolvers that answer "exists" to everything - the engine-absent / unit-test no-op. */
        @Nonnull
        public static ReferenceResolvers permissive() {
            Predicate<String> yes = id -> true;
            return new ReferenceResolvers(yes, yes, yes, yes, yes, yes);
        }
    }

    /**
     * Existence-check every asset id a folded rarity points at: its {@code AuraEffectId}, everything its
     * {@code Loot} block references, and the native {@code NPCGroup} ids / exact role names in its
     * {@code Families} allow / deny / force lists. WARN-level findings only: a dangling id degrades (the
     * tier still rolls, it just applies nothing), it never blocks the load.
     */
    @Nonnull
    public static List<String> validateRarityReferences(@Nonnull Collection<Rarity> rarities,
            @Nonnull ReferenceResolvers resolvers) {
        List<String> findings = new ArrayList<>();
        for (Rarity r : rarities) {
            String at = "rarity '" + r.id() + "'";
            referenceFinding(findings, at, "AuraEffectId", r.auraEffectId(), resolvers.effectExists(),
                    "EntityEffect asset", "the tier rolls but applies no aura");
            findings.addAll(lootReferenceFindings(at, r.loot(), resolvers, "the tier"));
            findings.addAll(familyReferenceFindings(at, r.familyFilter(), resolvers));
        }
        return findings;
    }

    /** Existence-check a folded variant's references; same rules as {@link #validateRarityReferences}. */
    @Nonnull
    public static List<String> validateVariantReferences(@Nonnull Collection<Variant> variants,
            @Nonnull ReferenceResolvers resolvers) {
        List<String> findings = new ArrayList<>();
        for (Variant v : variants) {
            String at = "variant '" + v.id() + "'";
            referenceFinding(findings, at, "AuraEffectId", v.auraEffectId(), resolvers.effectExists(),
                    "EntityEffect asset", "the variant rolls but applies no fallback aura");
            findings.addAll(lootReferenceFindings(at, v.loot(), resolvers, "the variant"));
            findings.addAll(familyReferenceFindings(at, v.familyFilter(), resolvers));
        }
        return findings;
    }

    /**
     * Findings for one authored {@code Loot} block. First EXISTENCE: every shared table it names by id, and
     * every native drop table any of its inline rolls grants (top level and ladder floors alike). Both are
     * the silent-failure shape this sweep exists for - a mistyped id costs the player loot with no error
     * anywhere - so each is named at boot rather than at whatever future kill first touches it. Then the
     * library's shared loot rules ({@link #sharedLootFindings}).
     *
     * @param subject how to refer to the owner in the consequence clause, e.g. {@code "the tier"}
     */
    @Nonnull
    private static List<String> lootReferenceFindings(@Nonnull String at, @Nullable LootRef loot,
            @Nonnull ReferenceResolvers resolvers, @Nonnull String subject) {
        List<String> findings = new ArrayList<>();
        if (loot == null) {
            return findings;
        }
        String[] tables = loot.getLootables();
        if (tables != null) {
            for (String tableId : tables) {
                referenceFinding(findings, at, "Loot.Lootables", tableId, resolvers.lootableExists(),
                        "Lootable asset", subject + " rolls but that table contributes nothing");
            }
        }
        Roll[] rolls = loot.getRolls();
        if (rolls != null) {
            for (Roll roll : rolls) {
                if (roll == null) {
                    continue;
                }
                dropListFindings(findings, at, roll.getGrants(), resolvers, subject);
                Roll.Ladder ladder = roll.getLadder();
                if (ladder == null || ladder.getFloors() == null) {
                    continue;
                }
                for (Roll.Ladder.Floor floor : ladder.getFloors()) {
                    if (floor != null) {
                        dropListFindings(findings, at, floor.getGrants(), resolvers, subject);
                    }
                }
            }
        }
        findings.addAll(sharedLootFindings(at, loot, resolvers.rewardKinds()));
        return findings;
    }

    /**
     * The library's own rules for a {@code LootRef} ({@link LootableValidator#auditRef}), in this
     * validator's string shape: a blank table reference, and each inline roll's conditions, chance,
     * ladder and grants, its reward kinds checked against {@code kinds}. A referenced table's existence
     * is the {@code Loot.Lootables} check above, so the shared rule's own unknown-table line is dropped
     * rather than said twice, and so is a NOTE (content that works, with a remark about it): every line
     * here is logged as a warning. A {@code Loot} pass carries no collector, so a reward kind that only
     * another kind of pass can collect, written inline in a roll, is reported as the library words it.
     * An audit that cannot run says nothing, never a false warning.
     */
    @Nonnull
    private static List<String> sharedLootFindings(@Nonnull String at, @Nonnull LootRef loot,
            @Nullable RewardKindRegistry kinds) {
        List<String> out = new ArrayList<>();
        List<Finding> findings;
        try {
            findings = LootableValidator.auditRef(loot, at + " Loot", kinds, Set.of());
        } catch (Throwable t) {
            return out;
        }
        for (Finding finding : findings) {
            if (finding.isProblem() && !LootableValidator.UNKNOWN_TABLE.equals(finding.code())) {
                out.add(finding.sourceId() + ": " + finding.message());
            }
        }
        return out;
    }

    /** One finding per native drop-table id in a grants group that names no {@code ItemDropList}. */
    private static void dropListFindings(@Nonnull List<String> out, @Nonnull String at,
            @Nullable LootGrants grants, @Nonnull ReferenceResolvers resolvers, @Nonnull String subject) {
        if (grants == null || grants.getDropLists() == null) {
            return;
        }
        for (String dropListId : grants.getDropLists()) {
            referenceFinding(out, at, "Loot.Rolls[].Grants.DropLists", dropListId,
                    resolvers.dropListExists(), "ItemDropList asset",
                    subject + " rolls but that grant drops nothing");
        }
    }

    /**
     * Existence-check a folded affix's {@code EffectId}. A blank id is a legitimate shape (a
     * BEHAVIORAL affix); only an AUTHORED id that resolves to nothing is a finding.
     */
    @Nonnull
    public static List<String> validateAffixReferences(@Nonnull Collection<Affix> affixes,
            @Nonnull ReferenceResolvers resolvers) {
        List<String> findings = new ArrayList<>();
        for (Affix a : affixes) {
            String at = "affix '" + a.id() + "'";
            referenceFinding(findings, at, "EffectId", a.effectId(),
                    resolvers.effectExists(), "EntityEffect asset",
                    "the affix rolls onto mobs but applies nothing");
            AffixCry cry = a.cry();
            if (cry != null) {
                referenceFinding(findings, at, "Cry.BuffEffectId", cry.buffEffectId(), resolvers.effectExists(),
                        "EntityEffect asset", "the mob cries but rallies no one");
                referenceFinding(findings, at, "Cry.CastEffectId", cry.castEffectId(), resolvers.effectExists(),
                        "EntityEffect asset", "the cry still lands, with no telegraph on the mob");
            }
        }
        return findings;
    }

    /**
     * Existence-check a folded caster roster's {@code NativeChain} ids against the native
     * {@code RootInteraction} store, and name a chain that exists but holds an interaction no loaded file ships (or none
     * at all), which {@code NativeChainAttacker} skips. An {@code AbilityId} is deliberately NOT checked here: abilities live
     * in the catalog of the mod that casts them, which this mod reaches only through ziggfreed-common's
     * creature cast seam, and that entry already degrades with its own one-shot warning when the ability is
     * missing.
     */
    @Nonnull
    public static List<String> validateCasterRosterReferences(@Nonnull Collection<CasterRoster> rosters,
            @Nonnull ReferenceResolvers resolvers) {
        List<String> findings = new ArrayList<>();
        for (CasterRoster r : rosters) {
            String at = "caster roster '" + r.id() + "'";
            for (int i = 0; i < r.abilities().size(); i++) {
                CasterEntry e = r.abilities().get(i);
                if (e.kind() != CasterEntry.Kind.NATIVE_CHAIN) {
                    continue;
                }
                String entry = at + " Abilities[" + i + "]";
                referenceFinding(findings, entry, "NativeChain", e.nativeChain(),
                        resolvers.interactionExists(), "RootInteraction asset",
                        "the entry never arms, so the mob never fires that attack");
                String gap = isBlank(e.nativeChain()) ? null : resolvers.chainGap().apply(e.nativeChain().trim());
                if (gap != null) {
                    findings.add(entry + ": NativeChain '" + e.nativeChain() + "' " + gap);
                }
            }
        }
        return findings;
    }

    /** Existence findings for one {@code Families} block's group ids + EXACT (non-glob) role names. */
    @Nonnull
    private static List<String> familyReferenceFindings(@Nonnull String at, @Nonnull FamilyFilter filter,
            @Nonnull ReferenceResolvers resolvers) {
        List<String> findings = new ArrayList<>();
        groupReferenceFindings(findings, at, "AllowGroups", filter.allowGroups(), resolvers);
        groupReferenceFindings(findings, at, "DenyGroups", filter.denyGroups(), resolvers);
        groupReferenceFindings(findings, at, "ForceGroups", filter.forceGroups(), resolvers);
        roleReferenceFindings(findings, at, "AllowRoles", filter.allowRoles(), resolvers);
        roleReferenceFindings(findings, at, "DenyRoles", filter.denyRoles(), resolvers);
        roleReferenceFindings(findings, at, "ForceRoles", filter.forceRoles(), resolvers);
        return findings;
    }

    /** One finding per {@code Families} group id that names no {@code NPCGroup} tagset ({@code "*"} exempt). */
    private static void groupReferenceFindings(@Nonnull List<String> out, @Nonnull String at,
            @Nonnull String field, @Nonnull List<String> ids, @Nonnull ReferenceResolvers resolvers) {
        for (String id : ids) {
            if (isBlank(id) || "*".equals(id.trim()) || resolvers.npcGroupExists().test(id.trim())) {
                continue;
            }
            out.add(at + ": Families." + field + " names NPCGroup '" + id
                    + "', which has no tagset asset (the entry can never match; author"
                    + " Server/NPC/Groups/" + id + ".json or fix the id)");
        }
    }

    /**
     * One finding per EXACT role name in a {@code Families} role list that names no NPC role. A pattern
     * containing {@code *} is a glob (it is meant to match a FAMILY of roles, several of which may not
     * exist on a given server) and is deliberately never existence-checked.
     */
    private static void roleReferenceFindings(@Nonnull List<String> out, @Nonnull String at,
            @Nonnull String field, @Nonnull List<String> patterns, @Nonnull ReferenceResolvers resolvers) {
        for (String pattern : patterns) {
            if (isBlank(pattern) || pattern.indexOf('*') >= 0 || resolvers.roleExists().test(pattern.trim())) {
                continue;
            }
            out.add(at + ": Families." + field + " names role '" + pattern
                    + "', which is not a loaded NPC role (the entry can never match; use a '*' glob if"
                    + " you meant a family of roles, or fix the id)");
        }
    }

    /** Add one dangling-reference finding when an AUTHORED (non-blank) id fails its existence predicate. */
    private static void referenceFinding(@Nonnull List<String> out, @Nonnull String at,
            @Nonnull String field, @Nullable String id, @Nonnull Predicate<String> exists,
            @Nonnull String assetKind, @Nonnull String consequence) {
        if (isBlank(id) || exists.test(id.trim())) {
            return;
        }
        out.add(at + ": " + field + " '" + id + "' does not resolve to a " + assetKind
                + " (" + consequence + ")");
    }

    /**
     * What the lands, the worlds and the tiers say of each other, asked once at boot when every store has loaded: a tier
     * no land and no world gives a share and nothing forces, a {@code Tiers} entry that names no tier, and a world
     * {@code Land} no land file covers. With no land loaded (the mod is off) it says nothing.
     */
    @Nonnull
    public static List<String> validateLandReferences(@Nonnull Collection<Rarity> rarities,
            @Nonnull LandConfig lands, @Nonnull WorldSettingsConfig worlds) {
        List<String> findings = new ArrayList<>();
        if (!lands.hasLands()) {
            return findings;
        }
        Set<String> tiers = new HashSet<>();
        rarities.forEach(r -> tiers.add(LandTable.key(r.id())));
        lands.layers().forEach((at, asset) -> unknownTierFindings(findings, at, asset.getTiers(), tiers));
        List<LandTable> tables = new ArrayList<>(lands.tables().values());
        for (var e : worlds.foldedView().entrySet()) {
            String at = "world '" + e.getKey() + "'";
            WorldSettings ws = e.getValue();
            unknownTierFindings(findings, at, ws.getTiers(), tiers);
            if (ws.getTiers() != null) {
                tables.add(LandTable.NONE.with(null, ws.getTiers()));
            }
            if (!isBlank(ws.getLand()) && !lands.covers(ws.getLand())) {
                findings.add(at + ": Land '" + ws.getLand() + "' has no file under Lands, so this world has the special"
                        + " monsters of " + LandConfig.FIRST_LAND);
            }
        }
        for (Rarity r : rarities) {
            if (!r.familyFilter().hasForce() && tables.stream().noneMatch(t -> t.shareOf(r.id()) > 0)) {
                findings.add("rarity '" + r.id() + "': no land and no world gives it a share in Tiers and its Families"
                        + " force no monster, so it never appears");
            }
        }
        return findings;
    }

    /**
     * Name every land of a match's {@code Lands} that no land file covers, asked once at boot when every store has
     * loaded. With no land loaded (the mod is off) it says nothing.
     */
    @Nonnull
    public static List<String> validateMatchReferences(@Nonnull Map<String, MatchAsset> layers,
            @Nonnull LandConfig lands) {
        List<String> findings = new ArrayList<>();
        if (!lands.hasLands()) {
            return findings;
        }
        layers.forEach((at, asset) -> asset.getLands().keySet().forEach(land -> {
            if (!lands.covers(land)) {
                findings.add(at + ": Lands names '" + land + "', which has no file under Lands, so check its spelling:"
                        + " only a place the game or a world file calls that takes its share");
            }
        }));
        return findings;
    }

    private static void unknownTierFindings(@Nonnull List<String> out, @Nonnull String at,
            @Nullable Map<String, Double> shares, @Nonnull Set<String> tiers) {
        if (shares == null) {
            return;
        }
        for (String tier : shares.keySet()) {
            if (!tiers.contains(LandTable.key(tier))) {
                out.add(at + ": Tiers names '" + tier + "', which is no tier under Rarities, so its share counts for"
                        + " nothing");
            }
        }
    }

    /**
     * Validate the FOLDED per-world settings (1.0.2, {@code Worlds/*.json} across jar + pack + owner
     * dir, Parent-merged): a DUPLICATE {@code Match} across two ids (matcher precedence silently picks
     * one - ambiguous authoring), an authored {@code Parent} that resolved to nothing, an out-of-range
     * {@code Pace} number, {@code SpecialChance} or {@code Tiers} share, and a pool id present in both {@code Allow} and {@code Deny}
     * (deny wins, the allow entry is dead). Pool id EXISTENCE stays at the roll sites (the rarity /
     * variant / affix stores fold on their own events, so a static cross-check would race the load).
     *
     * <p>Also reports the two SILENT ambiguities the matcher resolves without telling anyone: a
     * {@code Match} that fully SHADOWS a more specific one (correct today, but it captures that rule's
     * worlds the moment the more specific rule is deleted, disabled by removal, or renamed) and a pair of
     * rules the matcher can only separate by file order. See {@link #matchAmbiguityFindings}.
     */
    @Nonnull
    public static List<String> validateWorldSettings(@Nonnull WorldSettingsConfig worlds) {
        List<String> findings = new ArrayList<>();
        Set<String> seenMatch = new HashSet<>();
        List<MatchRule> rules = new ArrayList<>();
        for (var e : worlds.foldedView().entrySet()) {
            String id = e.getKey();
            WorldSettings ws = e.getValue();
            String at = "world '" + id + "'";
            String parent = worlds.parentOf(id);
            if (parent != null && !worlds.foldedView().containsKey(OwnerFiles.idKey(parent))) {

                findings.add(at + ": Parent '" + parent + "' not found (the file resolved standalone)");
            }
            WorldSelector where = ws.getWhere();
            if (where != null) {
                findings.addAll(selectorFindings(at, where));
            }
            for (String pattern : patternsOf(ws)) {
                if (!seenMatch.add(pattern.trim().toLowerCase(Locale.ROOT))) {
                    findings.add(at + ": duplicate Where.Match '" + pattern + "' across world files"
                            + " (the selectors tie, so one silently wins on authoring order)");
                } else {
                    rules.add(new MatchRule(id, pattern.trim(), Pattern.parse(pattern)));
                }
            }
            findings.addAll(paceFindings(at, ws.getPace()));
            findings.addAll(partyFindings(at, ws.getParty()));
            chanceFinding(findings, at, "SpecialChance", ws.getSpecialChance());
            tierShareFindings(findings, at, ws.getTiers());
            WorldSettings.Pool pool = ws.getPool();
            if (pool != null) {
                findings.addAll(gateFindings(at + " Pool.Rarities", pool.getRarities()));
                findings.addAll(gateFindings(at + " Pool.Variants", pool.getVariants()));
                findings.addAll(gateFindings(at + " Pool.Affixes", pool.getAffixes()));
                WorldSettings.VariantGate vg = pool.getVariants();
                if (vg != null && vg.getChanceMultiplier() != null && vg.getChanceMultiplier() < 0) {
                    findings.add(at + ": Pool.Variants.ChanceMultiplier must be >= 0");
                }
                WorldSettings.AffixGate ag = pool.getAffixes();
                if (ag != null && ag.getExtraSlots() != null && ag.getExtraSlots() < 0) {
                    findings.add(at + ": Pool.Affixes.ExtraSlots must be >= 0");
                }
            }
        }
        findings.addAll(matchAmbiguityFindings(rules));
        return findings;
    }

    // ==================== Where selector shape ====================

    /** Every {@code Where.Match} pattern a rule authors, blanks dropped. */
    @Nonnull
    private static List<String> patternsOf(@Nonnull WorldSettings ws) {
        List<String> out = new ArrayList<>();
        String[] patterns = ws.getWhere() == null ? null : ws.getWhere().getMatch();
        if (patterns == null) {
            return out;
        }
        for (String pattern : patterns) {
            if (pattern != null && !pattern.isBlank()) {
                out.add(pattern);
            }
        }
        return out;
    }

    /** The shared Where audit, flattened into this validator's string-finding shape. */
    @Nonnull
    private static List<String> selectorFindings(@Nonnull String at, @Nonnull WorldSelector where) {
        List<String> out = new ArrayList<>();
        for (Finding finding : WhereValidator.validateSelector(where, at + " Where")) {
            out.add(at + ": " + finding.message());
        }
        return out;
    }

    // ==================== Match-pattern ambiguity ====================

    /**
     * One matchable world rule, pre-parsed by the SHARED pattern parser rather than a copy of it.
     * The parse and the runtime's own scoring then cannot drift, which is the whole point: a
     * validator reasoning about precedence from its own parse would eventually reassure an author
     * about an ordering the engine does not actually use.
     */
    private record MatchRule(@Nonnull String worldId, @Nonnull String pattern, @Nonnull Pattern parsed) {

        @Nonnull
        Kind kind() {
            return parsed.kind();
        }

        @Nonnull
        String core() {
            return parsed.core();
        }

        /** This pattern's place on the shared specificity ladder - what actually decides a match. */
        @Nonnull
        MatchRank rank() {
            return MatchRank.ofNamePattern(parsed);
        }
    }

    /**
     * Report the two ambiguities the shared match ladder resolves SILENTLY.
     *
     * <ol>
     *   <li><b>Shadowing.</b> A wildcard rule whose literal core is strictly contained in a longer rule's
     *       core matches EVERYTHING that longer rule matches ({@code dungeon_i*} matches every world
     *       {@code dungeon_ii*} does). Today the longer core outranks it, so the pair behaves; the
     *       moment the longer rule is deleted or renamed, the short one silently inherits its worlds. One
     *       finding per rule, naming only the CLOSEST rule it shadows, so a family of three nested
     *       patterns reports two lines rather than every pair.</li>
     *   <li><b>Order-decided ties.</b> Two patterns whose {@link MatchRank}s COMPARE EQUAL cannot be
     *       separated by specificity at all, so a world both match is decided by authoring order.
     *       Asking the rank itself is what keeps this honest: a tie is exactly "the ladder has
     *       nothing left to say", whichever kinds and cores produced it.</li>
     * </ol>
     */
    @Nonnull
    private static List<String> matchAmbiguityFindings(@Nonnull List<MatchRule> rules) {
        List<String> findings = new ArrayList<>();
        for (MatchRule rule : rules) {
            MatchRule closest = null;
            for (MatchRule other : rules) {
                if (other == rule || !subsumes(rule, other)) {
                    continue;
                }
                if (closest == null || other.core().length() < closest.core().length()) {
                    closest = other;
                }
            }
            if (closest != null) {
                findings.add("world '" + rule.worldId() + "': Where.Match '" + rule.pattern()
                        + "' also matches every world '" + closest.pattern() + "' (world '"
                        + closest.worldId() + "') matches, so it shadows that rule as soon as the more"
                        + " specific one is removed or renamed - consider a delimiter before the wildcard");
            }
        }
        for (int i = 0; i < rules.size(); i++) {
            MatchRule a = rules.get(i);
            for (int j = i + 1; j < rules.size(); j++) {
                MatchRule b = rules.get(j);
                // Equal ranks only tie in reality when both patterns CAN match one world. Two
                // equal-core prefixes cannot (their cores would have to be identical, which the
                // duplicate check already reports), so only overlapping cores are worth a line.
                if (a.rank().compareTo(b.rank()) == 0 && coresOverlap(a, b)) {
                    findings.add("world '" + a.worldId() + "': Where.Match '" + a.pattern() + "' and world '"
                            + b.worldId() + "' Where.Match '" + b.pattern() + "' are equally specific -"
                            + " a world matching both is decided by authoring order, not specificity;"
                            + " lengthen one core to make the intent explicit");
                }
            }
        }
        return findings;
    }

    /**
     * True when EVERY world {@code specific} matches is also matched by {@code general}, with a strictly
     * shorter (so strictly less specific) core. Same-anchoring only, plus the contains-over-anything case:
     * a prefix core can only subsume another prefix, a suffix another suffix, while a contains core
     * subsumes any rule whose core contains it.
     */
    private static boolean subsumes(@Nonnull MatchRule general, @Nonnull MatchRule specific) {
        if (general.core().length() >= specific.core().length()) {
            return false;
        }
        return switch (general.kind()) {
            case PREFIX -> specific.kind() == Kind.PREFIX && specific.core().startsWith(general.core());
            case SUFFIX -> specific.kind() == Kind.SUFFIX && specific.core().endsWith(general.core());
            case CONTAINS -> (specific.kind() == Kind.PREFIX || specific.kind() == Kind.SUFFIX
                    || specific.kind() == Kind.CONTAINS) && specific.core().contains(general.core());
            default -> false;
        };
    }

    /**
     * Could one world name satisfy both patterns? Only a CONTAINS pattern can float, so two rules
     * of equal rank overlap when at least one of them is a contains form - an equal-core prefix
     * pair or suffix pair would need identical cores, which is the duplicate finding instead.
     */
    private static boolean coresOverlap(@Nonnull MatchRule a, @Nonnull MatchRule b) {
        return a.kind() == Kind.CONTAINS || b.kind() == Kind.CONTAINS;
    }

    /** Dead-allow-entry findings for a pool gate: an id in both Allow and Deny can never roll (deny wins). */
    @Nonnull
    private static List<String> gateFindings(@Nonnull String at, @Nullable WorldSettings.IdGate gate) {
        List<String> findings = new ArrayList<>();
        if (gate == null || gate.getAllow() == null || gate.getDeny() == null) {
            return findings;
        }
        Set<String> deny = new HashSet<>();
        for (String s : gate.getDeny()) {
            if (s != null && !s.isBlank()) {
                deny.add(s.trim().toLowerCase(Locale.ROOT));
            }
        }
        for (String s : gate.getAllow()) {
            if (s != null && !s.isBlank() && deny.contains(s.trim().toLowerCase(Locale.ROOT))) {
                findings.add(at + ": id '" + s + "' is in both Allow and Deny (deny wins, the allow entry is dead)");
            }
        }
        return findings;
    }

    /**
     * Validate folded caster rosters: {@code Role.Id} XOR {@code Role.Glob} (a roster with neither/both
     * never matches anything - silently dead content), an {@code Abilities[]} entry missing exactly one
     * of {@code AbilityId}/{@code NativeChain} ({@link CasterEntry.Kind#INVALID}, never armed), an
     * unrecognised {@code Scope} value, a {@code CadenceSeconds} below the {@link CasterCadence#MIN_CADENCE_MS}
     * floor (including an absent/zero value), a negative {@code JitterSeconds}, two DIFFERENT rosters that are on authoring the exact same {@code Role.Glob}
     * pattern OR the exact same {@code Role.Id} (matcher precedence silently picks one - the same
     * "duplicate Match" shape as {@link #validateWorldSettings}; a roster authoring {@code Enabled: false}
     * never reaches the matcher, so it is checked for everything else but never counted as a duplicate),
     * a blank {@code Windup.Animation} on an
     * otherwise-present {@code Windup} group, a {@code Windup} authored on a {@code NativeChain} entry
     * (wind-ups only apply to {@code AbilityId} entries - a native chain arms once at spawn and carries
     * its own animation nodes), and an unrecognised {@code Windup.Slot} name. Empty = clean.
     *
     * <p>NOT validated: whether a {@code Windup.Animation} model-level key actually exists in the
     * matching role's model {@code AnimationSets} - model assets are engine-side and read only at
     * animation-play time, so a bad key degrades to a per-minute engine warning + no-op instead of a
     * content-audit finding.
     */
    @Nonnull
    public static List<String> validateCasterRosters(@Nonnull Collection<CasterRoster> rosters) {
        List<String> findings = new ArrayList<>();
        Set<String> seenGlob = new HashSet<>();
        Set<String> seenRoleId = new HashSet<>();
        for (CasterRoster r : rosters) {
            String at = "caster roster '" + r.id() + "'";
            if (!r.hasValidRoleSelector()) {
                findings.add(at + ": Role needs exactly one of Id or Glob (got Id='" + nullToEmpty(r.roleId())
                        + "', Glob='" + nullToEmpty(r.roleGlob()) + "') - this roster will never match any mob");
            }
            // A roster that is off never reaches the matcher, so it competes with no other roster for a
            // role; its shape is still checked below, so its mistakes show before it is switched on.
            if (r.enabled() && r.hasRoleGlob()) {
                String glob = r.roleGlob().trim().toLowerCase(Locale.ROOT);
                if (!seenGlob.add(glob)) {
                    findings.add(at + ": duplicate Role.Glob '" + r.roleGlob()
                            + "' across roster files (matcher precedence silently picks one)");
                }
            }
            if (r.enabled() && r.hasRoleId()) {
                String id = r.roleId().trim().toLowerCase(Locale.ROOT);
                if (!seenRoleId.add(id)) {
                    findings.add(at + ": duplicate Role.Id '" + r.roleId()
                            + "' across roster files (matcher precedence silently picks one)");
                }
            }
            for (int i = 0; i < r.abilities().size(); i++) {
                findings.addAll(casterEntryFindings(at + " Abilities[" + i + "]", r.abilities().get(i)));
            }
        }
        return findings;
    }

    /** Per-entry findings for one {@code Abilities[]} element of a caster roster. */
    @Nonnull
    private static List<String> casterEntryFindings(@Nonnull String at, @Nonnull CasterEntry e) {
        List<String> findings = new ArrayList<>();
        if (e.kind() == CasterEntry.Kind.INVALID) {
            findings.add(at + ": needs exactly one of AbilityId or NativeChain (got neither or both)"
                    + " - this entry will never arm");
        }
        if (e.scopeUnknown()) {
            findings.add(at + ": unknown Scope (HOSTILE | BOSS | ANY expected) - falls back to ANY");
        }
        if (e.cadenceMs() < CasterCadence.MIN_CADENCE_MS) {
            findings.add(at + ": CadenceSeconds must be >= " + (CasterCadence.MIN_CADENCE_MS / 1000.0)
                    + " (got " + (e.cadenceMs() / 1000.0) + "s; a too-low/absent value is clamped at runtime"
                    + " but should be fixed in content)");
        }
        if (e.jitterMs() < 0) {
            findings.add(at + ": JitterSeconds must be >= 0");
        }
        CasterEntry.Windup windup = e.windup();
        if (windup != null) {
            if (windup.animation().isBlank()) {
                findings.add(at + ": Windup.Animation is blank - the Windup group is present but does nothing");
            }
            if (e.kind() == CasterEntry.Kind.NATIVE_CHAIN) {
                findings.add(at + ": Windup only applies to AbilityId entries - a NativeChain entry arms once"
                        + " at spawn and its own chain carries its own animation nodes, so this Windup never plays");
            }
            String slot = windup.slot();
            if (slot != null && !slot.isBlank() && !KNOWN_ANIMATION_SLOTS.contains(slot)) {
                findings.add(at + ": unknown Windup.Slot '" + slot
                        + "' (Movement | Status | Action | Face | Emote expected) - falls back to the default slot");
            }
        }
        return findings;
    }

    @Nonnull
    private static String nullToEmpty(@Nullable String s) {
        return s != null ? s : "";
    }

    private static boolean isBlank(@Nullable String s) {
        return s == null || s.isBlank();
    }
}
