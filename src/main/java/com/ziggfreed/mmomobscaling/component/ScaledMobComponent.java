package com.ziggfreed.mmomobscaling.component;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.mmomobscaling.MobScalingPlugin;
import com.ziggfreed.mmomobscaling.scaling.LandMatch;
import com.ziggfreed.mmomobscaling.scaling.MobScaleResult;
import com.ziggfreed.mmomobscaling.scaling.MobStrength;
import com.ziggfreed.mmomobscaling.scaling.Pace;
import com.ziggfreed.mmomobscaling.scaling.PartyRule;

/**
 * The FROZEN per-mob scaling data, stamped once by {@code MobScalingRollSystem} on a tick after the spawn and read
 * (never recomputed) by the hit step + effect-apply + death path. A TRANSIENT component (registered with a
 * {@code Supplier}, no codec). A role change, a section waking and a world change re-add the live holder with
 * this component still on it; only a load from disk drops it, and the mob is then rolled again from its stable
 * spawn seed to the same rarity/affixes, so nothing here needs saving.
 *
 * <p>Holds an immutable {@link MobScaleResult}; {@link #clone()} shares that reference (safe - it is
 * immutable). The no-arg constructor (used by the engine's default {@code Supplier}) yields a benign plain
 * result so an unpopulated instance is never harmful; the roll stamps a populated instance through its command
 * buffer via the IDEMPOTENT {@code putComponent} (never {@code addComponent}, which throws when the mob already
 * carries the type).
 *
 * <p>What does change over a life is the death-path latch ({@link #bonusLootDropped()}, so the bonus-loot ticking
 * system pays a corpse exactly once, as the vanilla {@code Role.hasDroppedDeathItems} latch does) and, on a roaming
 * boss, the players who have hurt it with the share of health they give it ({@link #countPlayer}). {@link #clone()}
 * copies them all, so an archetype move cannot re-arm the drop and an in-place role change keeps the players.
 *
 * <p>{@link #companion()} marks an encounter's boss scaled through his fight's binding row
 * ({@code event/EncounterSubjectScaling}) rather than rolled: he carries a health bar and a hit and nothing
 * else, so the caster arm leaves him alone when an in-place role change re-adds him. Cloned with the rest.
 *
 * <p>{@link #ofStripped()} is the spawn hook's cleanup stamp on a creature it does NOT scale: it is there so the
 * effect sweep fires, and a reader that shows or answers a mob's scaling asks {@link #scaleOf}, which reads it as
 * the unscaled creature it is.
 */
public final class ScaledMobComponent implements Component<EntityStore> {

    @Nonnull
    private final MobScaleResult result;

    /** Whether this is an encounter boss's companion scale, never a roll. */
    private final boolean companion;

    /** Whether this only marks a creature whose old scaling was taken off, never a scaled mob. */
    private final boolean stripped;

    /** Death-path latch: set once by {@code MobScalingLootDropSystem} when the bonus loot has dropped. */
    private volatile boolean bonusLootDropped;

    /**
     * The players who have hurt this roaming boss ({@code event/MobScalingBossPartySystem}), an immutable set replaced
     * whole; and what they multiply its health by on top of {@link MobScaleResult#hpMult()}, 1.0 until a second one
     * joins. Written on the world thread; neither ever shrinks in this life. Always empty and 1.0 on any other mob.
     */
    @Nonnull
    private volatile Set<UUID> partyPlayers = Set.of();
    private volatile double partyShare = 1.0;

    /** Engine default-supplier constructor: a benign plain result (overwritten by the populated add). */
    public ScaledMobComponent() {
        this(unscaled());
    }

    public ScaledMobComponent(@Nonnull MobScaleResult result) {
        this(result, false, false);
    }

    private ScaledMobComponent(@Nonnull MobScaleResult result, boolean companion, boolean stripped) {
        this.result = result;
        this.companion = companion;
        this.stripped = stripped;
    }

    /** The stamp for an encounter's boss scaled through his fight's binding row ({@link #companion()}). */
    @Nonnull
    public static ScaledMobComponent ofCompanion(@Nonnull MobScaleResult result) {
        return new ScaledMobComponent(result, true, false);
    }

    /** The stamp for a creature this mod does not scale and has just taken old scaling off: nothing on any axis. */
    @Nonnull
    public static ScaledMobComponent ofStripped() {
        return new ScaledMobComponent(unscaled(), false, true);
    }

    /** The scaling {@code component} gives its creature; null for an unscaled one (no stamp, or {@link #ofStripped()}). */
    @Nullable
    public static MobScaleResult scaleOf(@Nullable ScaledMobComponent component) {
        return component == null || component.stripped ? null : component.result;
    }

    /**
     * Whether {@code component} is a roaming boss the roll scaled, the one mob that grows with the players fighting it:
     * its scope says so, whatever tier its world lets it have. An encounter's boss ({@link #companion()}) and an elite
     * are none.
     */
    public static boolean isRoamingBoss(@Nullable ScaledMobComponent component) {
        MobScaleResult scale = scaleOf(component);
        return scale != null && scale.scope() == MobScaleResult.SCOPE_BOSS && !component.companion;
    }

    @Nonnull
    private static MobScaleResult unscaled() {
        return MobStrength.of(Pace.BASE_GAME, null, null, LandMatch.NONE, List.of(), MobScaleResult.SCOPE_HOSTILE);
    }

    @Nonnull
    public MobScaleResult result() {
        return result;
    }

    /** True for an encounter boss's companion scale: no rarity, no affix, no aura and no caster kit. */
    public boolean companion() {
        return companion;
    }

    /** True once the death bonus loot has been dropped for this mob (one-shot latch). */
    public boolean bonusLootDropped() {
        return bonusLootDropped;
    }

    /** Latch the death bonus loot as dropped (never unlatched; the corpse is removed shortly after). */
    public void markBonusLootDropped() {
        bonusLootDropped = true;
    }

    /** Whether {@code player} is already counted among those who have hurt this boss. */
    public boolean countsPlayer(@Nonnull UUID player) {
        return partyPlayers.contains(player);
    }

    /** How many players are counted among those who have hurt this boss; 0 for every other mob. */
    public int partySize() {
        return partyPlayers.size();
    }

    /** What those players multiply this boss's health by, already in {@link #healthMult()}; 1.0 until a second joins. */
    public double partyShare() {
        return partyShare;
    }

    /**
     * Count {@code player}, who has just hurt this boss, and take the share {@code rule} gives for everyone counted so
     * far. The share only rises: a rule that now answers less changes nothing. World thread.
     *
     * @return whether the share rose, so the boss's maximum health has to be written again ({@link #healthMult()})
     */
    public boolean countPlayer(@Nonnull UUID player, @Nonnull PartyRule rule) {
        if (countsPlayer(player)) {
            return false;
        }
        Set<UUID> joined = new HashSet<>(partyPlayers);
        joined.add(player);
        partyPlayers = Set.copyOf(joined);
        double share = rule.healthShare(joined.size());
        if (share <= partyShare) {
            return false;
        }
        partyShare = share;
        return true;
    }

    /**
     * The health multiplier this mob's maximum health carries in all, its players' share included
     * ({@link MobStrength#healthWithParty}): what the {@code mmoscaling_hp} reconcile writes when a player joins and on
     * every re-add.
     */
    public double healthMult() {
        return MobStrength.healthWithParty(result, partyShare);
    }

    @Nonnull
    @Override
    public Component<EntityStore> clone() {
        // The result and the set of players are immutable, so the copy shares them.
        ScaledMobComponent copy = new ScaledMobComponent(result, companion, stripped);
        copy.bonusLootDropped = bonusLootDropped;
        copy.partyPlayers = partyPlayers;
        copy.partyShare = partyShare;
        return copy;
    }

    /** The registered component type (resolved via the plugin singleton; registered in {@code setup()}). */
    @Nonnull
    public static ComponentType<EntityStore, ScaledMobComponent> getComponentType() {
        return MobScalingPlugin.getInstance().getScaledMobComponentType();
    }
}
