package com.ziggfreed.mmomobscaling.event;

import java.util.Set;

import javax.annotation.Nonnull;

import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.Archetype;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.component.Holder;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.dependency.Dependency;
import com.hypixel.hytale.component.dependency.Order;
import com.hypixel.hytale.component.dependency.SystemDependency;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.HolderSystem;
import com.hypixel.hytale.server.core.entity.effect.EffectControllerComponent;
import com.hypixel.hytale.server.core.modules.entitystats.EntityStatMap;
import com.hypixel.hytale.server.core.modules.entitystats.EntityStatsSystems;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import com.hypixel.hytale.server.npc.systems.BalancingInitialisationSystem;
import com.hypixel.hytale.server.npc.systems.RoleBuilderSystem;
import com.ziggfreed.common.health.HealthUtil;
import com.ziggfreed.mmomobscaling.MobScalingPlugin;
import com.ziggfreed.mmomobscaling.component.PendingRollComponent;
import com.ziggfreed.mmomobscaling.component.ScaledMobComponent;
import com.ziggfreed.mmomobscaling.config.MobScalingConfig;
import com.ziggfreed.mmomobscaling.config.SpawnScalingSettings;

/**
 * The spawn-lock: a {@link HolderSystem} over the structural {@code Archetype.of(NPCComponent, EntityStatMap)}
 * query (copied from {@code BalancingInitialisationSystem}), ordered {@code AFTER RoleBuilderSystem +
 * EntityStatsSystems.Setup} so the role + stat map are built, and {@code AFTER BalancingInitialisationSystem} so the
 * role's own maximum is on the stat. It runs BEFORE the entity has a
 * {@code Ref}, so it decides only what a pre-add holder can answer: the mod and per-world kill
 * switches, the classification (excluded / hostile / ambient boss), and the residue cleanup for a
 * mob that must NOT be scaled on this load. A scalable mob gets a {@link PendingRollComponent}
 * stamped on the holder and nothing else; {@link MobScalingRollSystem} rolls it on its first tick, or the first one
 * after the match table it waits for is there, with a valid ref, where the two skips a scripted spawn and an encounter-bound boss need are
 * readable (the engine attaches a mob's {@code SpawnMarkerReference} in a post-spawn step that runs
 * AFTER the store's add, and the encounter framework indexes a bound subject on its own tick).
 *
 * <p><b>Rolled at most once per entity per life.</b> An in-place role change is a remove and a
 * re-add: the engine's {@code RoleChangeSystem} hands the holder back with its components and adds
 * it again through every registered {@code HolderSystem} with a fresh {@code Ref}, at every phase
 * swap of a multi-phase boss. A section waking and a world change re-add a live holder the same way. A holder
 * that already carries a {@link ScaledMobComponent} was decided
 * in an earlier life of this same holder and keeps that decision, so a boss is never re-rolled mid-fight:
 * only the amount his multiplier adds is worked out again, on the maximum his role has now, the players who have
 * hurt a roaming boss still counted in it. His current health
 * is never set: it stays where it was, or comes down to a maximum lower than it. (Only a load from disk is a
 * different case: the component is transient, so a mob read back from a save
 * carries none and is rolled again from its stable seed to the identical result, which is what
 * reconciles a retune onto a saved mob.) The residue cleanup runs BEFORE that guard, so a mod- or
 * world-disabled mob and a newly excluded one are still stripped on every load.
 *
 * <p>What a mob may roll is its place's (the land it spawned in), read by the roll system on its tick; nothing
 * here asks for it. The whole body is one defensive try/catch so a throw never breaks chunk loading.
 */
public final class MobScalingSpawnHook extends HolderSystem<EntityStore> {

    /**
     * Mod-prefixed key of the one additive Health maximum this mod writes
     * ({@code HealthUtil.reconcileMaxHealthAdditive}): the roll, a player joining a roaming boss's fight, an
     * encounter's boss and this hook all write it, and the purge command strips it. A multiplying modifier a save still holds under it is replaced
     * by the amount, without a heal.
     */
    public static final String HP_KEY = "mmoscaling_hp";

    @Nonnull private final ComponentType<EntityStore, NPCComponent> npcType = NPCComponent.getComponentType();
    @Nonnull private final ComponentType<EntityStore, EntityStatMap> statType = EntityStatMap.getComponentType();

    @Nonnull
    private final Set<Dependency<EntityStore>> dependencies = Set.of(
            new SystemDependency<>(Order.AFTER, RoleBuilderSystem.class),
            new SystemDependency<>(Order.AFTER, EntityStatsSystems.Setup.class),
            // The health amount is worked out from the role's maximum, so the engine writes that one first.
            new SystemDependency<>(Order.AFTER, BalancingInitialisationSystem.class));

    @Nonnull
    private final Query<EntityStore> query = Archetype.of(npcType, statType);

    @Nonnull
    @Override
    public Set<Dependency<EntityStore>> getDependencies() {
        return dependencies;
    }

    @Nonnull
    @Override
    public Query<EntityStore> getQuery() {
        return query;
    }

    @Override
    public void onEntityAdd(@Nonnull Holder<EntityStore> holder, @Nonnull AddReason reason,
            @Nonnull Store<EntityStore> store) {
        // Captured before the body so the catch-all below can name WHICH mob failed (a bare stack-class
        // warn is unactionable in a bug report).
        String failRole = "?";
        try {
            MobScalingConfig cfg = MobScalingConfig.getInstance();
            if (!cfg.isEnabled()) {
                cleanupResidue(holder); // runtime soft-disable: strip any stale scaling off saved mobs
                return;
            }
            World world = store.getExternalData().getWorld();
            if (world == null) {
                return;
            }
            // ONE per-world settings resolve (cached view; the GLOBAL config when no Worlds/*.json rule
            // matches): the kill-switch reads off it here, and the roll reads the rest.
            SpawnScalingSettings spawn = cfg.spawnSettingsFor(world);
            if (!spawn.isWorldScalingEnabled()) {
                cleanupResidue(holder); // per-world kill-switch flipped off: strip stale scaling
                return;
            }

            NPCComponent npc = holder.getComponent(npcType);
            if (npc == null) {
                return; // guaranteed by the structural query, but guard anyway
            }
            String roleName = npc.getRoleName();
            if (roleName != null) {
                failRole = roleName;
            }
            Byte scope = MobClassifier.classify(npc, holder);
            if (scope == null) {
                cleanupResidue(holder); // EXCLUDED (the owner's group, or it cannot fight): strip stale scaling
                return;
            }
            ScaledMobComponent scaled = holder.getComponent(ScaledMobComponent.getComponentType());
            if (scaled != null) {
                // Decided in an earlier life of this holder (a role change, a section waking or a world change
                // re-adds it): rolled once. Its amount is worked out again on the maximum its role has now, the same
                // multiplier over a new base; the key is still there, so this replaces and never heals. The
                // cleanup's stamp is such a decision too: a mob stripped while scaling was off for it stays as the
                // base game made it until its chunk is next loaded from disk.
                HealthUtil.reconcileMaxHealthAdditive(holder, scaled.healthMult(), HP_KEY);
                return;
            }
            // The roll itself waits for a tick, where a valid Ref makes the two skips readable.
            holder.putComponent(PendingRollComponent.getComponentType(), new PendingRollComponent(scope));
        } catch (Throwable t) {
            safeWarn("spawn scale failed for role " + failRole + ": " + t);
        }
    }

    @Override
    public void onEntityRemoved(@Nonnull Holder<EntityStore> holder, @Nonnull RemoveReason reason,
            @Nonnull Store<EntityStore> store) {
        // No-op: the transient component + native effect clear on death own teardown; nothing to release.
    }

    /**
     * Strip stale native scaling off a mob that should NOT be scaled on this load (mod runtime-disabled, world
     * kill-switch off, or one the classifier now excludes: in the owner's group, not hostile, or unable to
     * fight). Removes the {@code mmoscaling_hp} MAX modifier; if there WAS residue (that modifier, a standing
     * {@code Mmoscaling_*} effect on a mob whose health never moved, or a {@link ScaledMobComponent} a re-added
     * holder still carries, whose hit would go on being scaled), REPLACES any existing
     * {@link ScaledMobComponent} with {@link ScaledMobComponent#ofStripped()} (an idempotent
     * {@code putComponent}, so a re-added holder that still carries the component never throws). That stamp scales
     * no hit, and it makes the effect {@code RefSystem} fire and sweep the stale {@code Mmoscaling_*} auras the same
     * add cycle. The inspector card and the mob factors read it as an unscaled creature.
     * Cheap no-op for a mob that was never scaled (none of the three is there, so nothing is stamped).
     *
     * <p>A {@link PendingRollComponent} a re-added holder still carries goes first, residue or not: the roll system
     * asks neither the switches nor the classifier again, so a marker left on would scale the mob all the same.
     */
    private static void cleanupResidue(@Nonnull Holder<EntityStore> holder) {
        holder.tryRemoveComponent(PendingRollComponent.getComponentType());
        ScaledMobComponent scaled = holder.getComponent(ScaledMobComponent.getComponentType());
        boolean hadHealth = HealthUtil.reconcileMaxHealthAdditive(holder, 1.0, HP_KEY);
        if (hadHealth || scaled != null || MobScalingEffectApplySystem.carriesOwn(
                holder.getComponent(EffectControllerComponent.getComponentType()))) {
            holder.putComponent(ScaledMobComponent.getComponentType(), ScaledMobComponent.ofStripped());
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
