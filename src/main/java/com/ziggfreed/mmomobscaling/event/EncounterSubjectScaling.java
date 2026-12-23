package com.ziggfreed.mmomobscaling.event;

import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import com.hypixel.hytale.server.npc.role.support.WorldSupport;
import com.ziggfreed.common.encounter.event.EncounterEngagedEvent;
import com.ziggfreed.common.encounter.event.EncounterResetEvent;
import com.ziggfreed.common.encounter.run.EncounterRuntime;
import com.ziggfreed.common.health.HealthUtil;
import com.ziggfreed.mmomobscaling.MobScalingPlugin;
import com.ziggfreed.mmomobscaling.component.ScaledMobComponent;
import com.ziggfreed.mmomobscaling.config.MobScalingConfig;
import com.ziggfreed.mmomobscaling.config.SpawnScalingSettings;
import com.ziggfreed.mmomobscaling.match.LandMatches;
import com.ziggfreed.mmomobscaling.scaling.LandMatch;
import com.ziggfreed.mmomobscaling.scaling.MobScaleResult;
import com.ziggfreed.mmomobscaling.scaling.MobStrength;
import com.ziggfreed.mmomobscaling.world.LandResolver;

/**
 * This mod's half of an encounter binding row's {@code Scale.Companion}: a fight whose row lets a companion
 * scale its boss gets him the server's own pace and the match of the land he stands in, once per fight, at the
 * engage. Every other encounter boss stays
 * exactly as the roll's two skips leave him.
 *
 * <p><b>When.</b> On CommonLib's {@link EncounterEngagedEvent}, fired once per run when the fight is on: by
 * then the script has bound him, put on its per-player health steps and refilled him, so he is full. The
 * event fires inside the encounter's own systems, where a structural write is refused, so the scale lands on
 * the world's next task. A wipe resets the run and the next engage reads both again; between the two
 * they are never read again ({@link #BY_RUN}), a reload included.
 *
 * <p><b>What.</b> {@link MobStrength#companion}: the server's GLOBAL {@code Pace} times the match of the land where he
 * stands, on each axis his row opts in, and
 * nothing else (no rarity, no Boss step, no affix, no aura, no caster kit, no rename). A world file's own
 * {@code Pace} is never his: it is written for the plain mobs of a hard dungeon, and a boss authored for that dungeon
 * already carries its numbers. Its {@code Land} is his, as it is every monster's there; the match is
 * {@link LandMatches#forCompanion}'s, so a match file with {@code Companions} false leaves him out. A world file with {@code Enabled} false leaves him as his role and his fight make
 * him, like everything else there. {@code Health} writes the {@code mmoscaling_hp} amount as a first
 * write, which fills the bar to its new top: the multiplier's share of what every other flat modifier on him
 * makes at that moment (his role's maximum and the per-player steps his script has put on by the engage), so
 * the fight's own steps count the party once while this counts the pace and the match once. {@code Damage} is the stamp
 * alone: {@link MobScalingHitStep} reads it on every hit he deals. The stamp is a
 * {@link ScaledMobComponent#ofCompanion} one, so his loot stays as it is (plain, 1.0) and the caster arm
 * leaves him alone.
 *
 * <p><b>The throw to his feet.</b> An in-place role change re-adds the same holder with the stamp on it, so the
 * spawn hook never rolls him: it works the amount out again from the same multiplier on the new role's
 * maximum, a replace that never heals him.
 *
 * <p><b>A reload mid-fight.</b> His stamp is transient, so a reloaded boss comes back through the roll's
 * skips; for an engaged fight that opts in they call {@link #rescaleReloaded} instead of stripping him, and
 * he takes back the fight's own scale without a refill.
 *
 * <p>No boss is named here: the row decides. Guarded for a CommonLib jar without
 * {@code EncounterRuntime.companionScale}, the way {@link EncounterBinding} guards the bound-subject read.
 */
public final class EncounterSubjectScaling {

    private static final AtomicBoolean FRAMEWORK_MISSING = new AtomicBoolean();

    /** The scale each live fight's boss took at its engage, by run, until its reset: pace and match are read once. */
    private static final Map<UUID, MobScaleResult> BY_RUN = new ConcurrentHashMap<>();

    /** More fights than a server holds at once; past it the remembered scales are let go (a reset drops each). */
    private static final int MAX_RUNS = 256;

    private EncounterSubjectScaling() {
    }

    /**
     * The fight is on: when its row lets this mod scale its boss, scale him on the world's next task. Never
     * throws.
     */
    public static void onEngaged(@Nonnull EncounterEngagedEvent event) {
        try {
            if (FRAMEWORK_MISSING.get() || !MobScalingConfig.getInstance().isEnabled() || event.worldUuid() == null) {
                return;
            }
            World world = Universe.get().getWorld(event.worldUuid());
            if (world == null || !world.isAlive()) {
                return;
            }
            if (companionScale(world.getEntityStore().getStore(), event.runId()) == null) {
                return; // the row lets nothing be scaled: no task at all
            }
            UUID runId = event.runId();
            world.execute(() -> scaleAtEngage(world, runId));
        } catch (Throwable t) {
            safeWarn("encounter boss scale at the engage failed: " + t);
        }
    }

    /** The run is over: forget the scale its boss took. Never throws. */
    public static void onReset(@Nonnull EncounterResetEvent event) {
        try {
            BY_RUN.remove(event.runId());
        } catch (Throwable ignored) {
            // nothing to release
        }
    }

    /**
     * The roll's skip for a reloaded boss: when {@code ref} is the boss of an engaged fight whose row lets
     * this mod scale him, put back the scale that fight's engage gave him (read again only when this session
     * never saw the engage) without a refill, and answer true; false leaves the caller's strip to run. Never
     * throws.
     */
    static boolean rescaleReloaded(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref,
            @Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull World world) {
        try {
            if (FRAMEWORK_MISSING.get()) {
                return false;
            }
            EncounterRuntime.CompanionScale companion = companionScaleOf(store, ref);
            if (companion == null || !companion.engaged()) {
                return false;
            }
            MobScaleResult result = scaleFor(world, store, ref, companion);
            if (result == null) {
                return false;
            }
            apply(store, ref, result, accessor, false);
            safeInfo("encounter boss rescaled after a reload: " + describe(store, ref, world, companion, result));
            return true;
        } catch (Throwable t) {
            safeWarn("encounter boss rescale after a reload failed: " + t);
            return false;
        }
    }

    /** The engage's task, on the world thread outside any system. */
    private static void scaleAtEngage(@Nonnull World world, @Nonnull UUID runId) {
        try {
            Store<EntityStore> store = world.getEntityStore().getStore();
            EncounterRuntime.CompanionScale companion = companionScale(store, runId);
            if (companion == null || !companion.engaged()) {
                return;
            }
            Ref<EntityStore> subject = companion.subject();
            BY_RUN.remove(runId); // the engage is where a fight's pace and match are read
            MobScaleResult result = scaleFor(world, store, subject, companion);
            if (result == null) {
                return;
            }
            apply(store, subject, result, store, true);
            safeInfo("encounter boss scaled at the engage: " + describe(store, subject, world, companion, result));
        } catch (Throwable t) {
            safeWarn("encounter boss scale at the engage failed: " + t);
        }
    }

    /**
     * The scale {@code subject} takes for this fight, or null when this mod scales nothing there: the mod or
     * the world's scaling switched off, or the boss excluded, not hostile or in a form that cannot fight
     * ({@link MobClassifier}, the same layers his re-add on every role change meets). The fight's remembered
     * scale when it has one, else the server's own pace times his land's match on the axes his row opts in, remembered.
     */
    @Nullable
    private static MobScaleResult scaleFor(@Nonnull World world, @Nonnull Store<EntityStore> store,
            @Nonnull Ref<EntityStore> subject, @Nonnull EncounterRuntime.CompanionScale companion) {
        MobScalingConfig cfg = MobScalingConfig.getInstance();
        if (!cfg.isEnabled() || !subject.isValid()) {
            return null;
        }
        SpawnScalingSettings spawn = cfg.spawnSettingsFor(world);
        if (!spawn.isWorldScalingEnabled()) {
            return null;
        }
        NPCComponent npc = store.getComponent(subject, NPCComponent.getComponentType());
        if (npc == null) {
            return null;
        }
        Byte scope = MobClassifier.classify(npc, store.getComponent(subject, WorldSupport.getComponentType()));
        if (scope == null) {
            return null;
        }
        MobScaleResult remembered = BY_RUN.get(companion.runId());
        if (remembered != null) {
            return remembered;
        }
        // The GLOBAL pace, never the world view's; the match is the land's he stands in, a world file's Land included.
        String land = LandResolver.get().landFor(world,
                store.getComponent(subject, TransformComponent.getComponentType()), spawn);
        MobScaleResult result = MobStrength.companion(cfg.pace(), LandMatches.forCompanion(world, land),
                companion.health(), companion.damage(), scope);
        if (BY_RUN.size() >= MAX_RUNS) {
            BY_RUN.clear();
        }
        BY_RUN.put(companion.runId(), result);
        return result;
    }

    /**
     * Stamp {@code result} on {@code ref} (the hit step reads its damage off the stamp), put its health on, and
     * sweep any aura an earlier save left. A first write (the engage) strips any
     * earlier {@code mmoscaling_hp} first, so the write is a first apply and fills the bar to its new top; a
     * reload's write only reconciles. {@code accessor} is the roll's command buffer, or the store on a task.
     */
    private static void apply(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref,
            @Nonnull MobScaleResult result, @Nonnull ComponentAccessor<EntityStore> accessor, boolean firstWrite) {
        accessor.putComponent(ref, ScaledMobComponent.getComponentType(), ScaledMobComponent.ofCompanion(result));
        if (firstWrite) {
            HealthUtil.reconcileMaxHealthAdditive(store, ref, 1.0, MobScalingSpawnHook.HP_KEY);
        }
        HealthUtil.reconcileMaxHealthAdditive(store, ref, result.hpMult(), MobScalingSpawnHook.HP_KEY);
        MobScalingEffectApplySystem.reconcile(ref, result, accessor);
    }

    /** The runtime's per-run read, latched off for good on a CommonLib jar that lacks it. */
    @Nullable
    private static EncounterRuntime.CompanionScale companionScale(@Nonnull Store<EntityStore> store,
            @Nonnull UUID runId) {
        try {
            return EncounterRuntime.companionScale(store, runId);
        } catch (LinkageError e) {
            frameworkMissing(e);
            return null;
        }
    }

    /** The runtime's per-subject read, latched off for good on a CommonLib jar that lacks it. */
    @Nullable
    private static EncounterRuntime.CompanionScale companionScaleOf(@Nonnull Store<EntityStore> store,
            @Nonnull Ref<EntityStore> ref) {
        try {
            return EncounterRuntime.companionScaleOf(store, ref);
        } catch (LinkageError e) {
            frameworkMissing(e);
            return null;
        }
    }

    private static void frameworkMissing(@Nonnull LinkageError e) {
        if (FRAMEWORK_MISSING.compareAndSet(false, true)) {
            safeWarn("EncounterRuntime.companionScale is unavailable on this ziggfreed-common jar (needs 2.5.0 or "
                    + "newer), so an encounter's boss is never scaled, whatever his fight's binding row allows. Cause: "
                    + e);
        }
    }

    @Nonnull
    private static String describe(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref,
            @Nonnull World world, @Nonnull EncounterRuntime.CompanionScale companion, @Nonnull MobScaleResult result) {
        NPCComponent npc = store.getComponent(ref, NPCComponent.getComponentType());
        String role = npc == null || npc.getRoleName() == null ? "?" : npc.getRoleName();
        boolean matched = !LandMatch.NONE.equals(result.match());
        return String.format(Locale.ROOT, "%s (%s) in %s by the server's own Pace%s: health x%.3f, hits x%.3f%s", role,
                companion.encounterId(), world.getName(),
                matched ? " and its land's match (" + result.match().describe() + ")" : "",
                result.hpMult(), result.outDmgMult(), matched ? " times the match" : "");
    }

    private static void safeInfo(@Nonnull String message) {
        try {
            MobScalingPlugin.LOGGER.atInfo().log(message);
        } catch (Throwable ignored) {
            // log-manager-less JVMs
        }
    }

    private static void safeWarn(@Nonnull String message) {
        try {
            MobScalingPlugin.LOGGER.atWarning().log(message);
        } catch (Throwable ignored) {
            // log-manager-less JVMs
        }
    }
}
