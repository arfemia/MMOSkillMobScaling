package com.ziggfreed.mmomobscaling.component;

import java.util.List;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.mmomobscaling.MobScalingPlugin;
import com.ziggfreed.mmomobscaling.scaling.MobScaleResult;
import com.ziggfreed.mmomobscaling.scaling.MobStrength;
import com.ziggfreed.mmomobscaling.scaling.Pace;

/**
 * The FROZEN per-mob scaling data, stamped once at spawn by {@code MobScalingSpawnHook} and read (never
 * recomputed) by the hit step + effect-apply + death path. A TRANSIENT component (registered with a
 * {@code Supplier}, no codec). A role change, a section waking and a world change re-add the live holder with
 * this component still on it; only a load from disk drops it, and the mob is then rolled again from its stable
 * spawn seed to the same rarity/affixes, so nothing here needs saving.
 *
 * <p>Holds an immutable {@link MobScaleResult}; {@link #clone()} shares that reference (safe - it is
 * immutable). The no-arg constructor (used by the engine's default {@code Supplier}) yields a benign plain
 * result so an unpopulated instance is never harmful; the spawn hook stamps a populated instance via the
 * IDEMPOTENT {@code Holder.putComponent} (never {@code addComponent}, which throws when a re-added holder
 * already carries the type).
 *
 * <p>What does change over a life is the death-path latch ({@link #bonusLootDropped()}, so the bonus-loot ticking
 * system pays a corpse exactly once, as the vanilla {@code Role.hasDroppedDeathItems} latch does) and the party
 * counted at the first engagement. {@link #clone()} copies both, so an archetype move cannot re-arm the drop or
 * forget the party.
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
     * The party this mob counted the first time it turned on a player ({@code event/MobScalingEngageSystem}), 0 until
     * then; and the health multiplier that party gave it on top of {@link MobScaleResult#hpMult()} (1.0 for one player
     * or none, or where the world's party rule is off). Set once, on the world thread, never reset in this life.
     */
    private volatile int partySize;
    private volatile float partyHealthMult = 1f;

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

    @Nonnull
    private static MobScaleResult unscaled() {
        return MobStrength.of(Pace.BASE_GAME, null, null, List.of(), 0.0, MobScaleResult.SCOPE_HOSTILE);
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

    /** The players this mob counted when it first turned on one (0 until it has). */
    public int partySize() {
        return partySize;
    }

    /** The health multiplier its party gave it, on top of the roll's {@link MobScaleResult#hpMult()}. */
    public float partyHealthMult() {
        return partyHealthMult;
    }

    /**
     * The health multiplier this mob's maximum health carries in all: the roll's ({@link MobScaleResult#hpMult()},
     * Pace times its tier's and its variant's steps) times its party's ({@link #partyHealthMult()}). What the {@code mmoscaling_hp} reconcile writes once the party
     * is counted.
     */
    public double healthMult() {
        return (double) result.hpMult() * partyHealthMult;
    }

    /** Record the party counted at the first engagement and the multiplier it gave (once per life). */
    public void markParty(int players, double healthMult) {
        partySize = Math.max(0, players);
        partyHealthMult = (float) Math.max(1.0, healthMult);
    }

    @Nonnull
    @Override
    public Component<EntityStore> clone() {
        // The result is immutable, so the copy shares it.
        ScaledMobComponent copy = new ScaledMobComponent(result, companion, stripped);
        copy.bonusLootDropped = bonusLootDropped;
        copy.partySize = partySize;
        copy.partyHealthMult = partyHealthMult;
        return copy;
    }

    /** The registered component type (resolved via the plugin singleton; registered in {@code setup()}). */
    @Nonnull
    public static ComponentType<EntityStore, ScaledMobComponent> getComponentType() {
        return MobScalingPlugin.getInstance().getScaledMobComponentType();
    }
}
