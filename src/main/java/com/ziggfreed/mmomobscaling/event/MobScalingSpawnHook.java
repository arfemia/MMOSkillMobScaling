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
import com.hypixel.hytale.server.npc.systems.RoleBuilderSystem;
import com.ziggfreed.common.health.HealthUtil;
import com.ziggfreed.mmomobscaling.MobScalingPlugin;
import com.ziggfreed.mmomobscaling.component.PendingRollComponent;
import com.ziggfreed.mmomobscaling.component.ScaledMobComponent;
import com.ziggfreed.mmomobscaling.config.MobScalingConfig;
import com.ziggfreed.mmomobscaling.config.SpawnScalingSettings;
import com.ziggfreed.mmomobscaling.world.ZoneDifficultyResolver;

/**
 * The spawn-lock: a {@link HolderSystem} over the structural {@code Archetype.of(NPCComponent, EntityStatMap)}
 * query (copied from {@code BalancingInitialisationSystem}), ordered {@code AFTER RoleBuilderSystem +
 * EntityStatsSystems.Setup} so the role + stat map are built. It runs BEFORE the entity has a
 * {@code Ref}, so it decides only what a pre-add holder can answer: the mod and per-world kill
 * switches, the classification (excluded / hostile / ambient boss), and the residue cleanup for a
 * mob that must NOT be scaled on this load. A scalable mob gets a {@link PendingRollComponent}
 * stamped on the holder and nothing else; {@link MobScalingRollSystem} rolls it on the first tick,
 * with a valid ref, where the two skips a scripted spawn and an encounter-bound boss need are
 * readable (the engine attaches a mob's {@code SpawnMarkerReference} in a post-spawn step that runs
 * AFTER the store's add, and the encounter framework indexes a bound subject on its own tick).
 *
 * <p><b>Rolled at most once per entity per life.</b> An in-place role change is a remove and a
 * re-add: the engine's {@code RoleChangeSystem} hands the holder back with its components and adds
 * it again through every registered {@code HolderSystem} with a fresh {@code Ref}, at every phase
 * swap of a multi-phase boss. A holder that already carries a {@link ScaledMobComponent} was decided
 * in an earlier life of this same holder and is left as it is, so a boss is never re-rolled or
 * re-scaled mid-fight. (A chunk reload is a different case: the component is transient, so a reloaded
 * mob carries none and is rolled again from its stable seed to the identical result, which is what
 * reconciles a retune onto a saved mob.) The residue cleanup runs BEFORE that guard, so a mod- or
 * world-disabled mob and a newly excluded one are still stripped on every load.
 *
 * <p><b>Difficulty scope:</b> one number, the PLACE's: the LAYERED floor (native zone &gt; biome &gt; the
 * per-world/global {@code Difficulty.Floor} baseline, via {@link ZoneDifficultyResolver}) plus the
 * distance-from-spawn escalation. What a mob rolls and what its health and damage read are the same number,
 * whoever stands nearby (see {@link #resolveSpawnScaling}), resolved by the roll system on its tick.
 * The whole body is one defensive try/catch so a throw never breaks chunk loading.
 */
public final class MobScalingSpawnHook extends HolderSystem<EntityStore> {

    /** Mod-prefixed HP-modifier key (the {@code reconcileMaxHealth} idempotency handle; the purge command strips it too). */
    public static final String HP_KEY = "mmoscaling_hp";

    @Nonnull private final ComponentType<EntityStore, NPCComponent> npcType = NPCComponent.getComponentType();
    @Nonnull private final ComponentType<EntityStore, EntityStatMap> statType = EntityStatMap.getComponentType();

    @Nonnull
    private final Set<Dependency<EntityStore>> dependencies = Set.of(
            new SystemDependency<>(Order.AFTER, RoleBuilderSystem.class),
            new SystemDependency<>(Order.AFTER, EntityStatsSystems.Setup.class));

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
            // matches): the kill-switch, the floor, the caps, the pool gates - everything reads off it.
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
            if (holder.getComponent(ScaledMobComponent.getComponentType()) != null) {
                return; // decided in an earlier life of this holder (an in-place role change re-adds it): rolled once
            }
            // The roll itself waits for the first tick, where a valid Ref makes the two skips readable.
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
     * fight). Removes the {@code mmoscaling_hp} MAX modifier; if there WAS residue (that modifier, or a standing
     * {@code Mmoscaling_*} effect on a mob whose health never moved), REPLACES any existing
     * {@link ScaledMobComponent} with {@link ScaledMobComponent#ofStripped()} (an idempotent
     * {@code putComponent}, so a re-added holder that still carries the component never throws) so the effect
     * {@code RefSystem} fires and sweeps the stale {@code Mmoscaling_*} auras the same add cycle. The inspector
     * card and the mob factors read that stamp as an unscaled creature.
     * Cheap no-op for a mob that was never scaled (neither is there, so nothing is stamped).
     */
    private static void cleanupResidue(@Nonnull Holder<EntityStore> holder) {
        boolean hadHealth = HealthUtil.reconcileMaxHealth(holder, 1.0, HP_KEY);
        if (hadHealth || MobScalingEffectApplySystem.carriesOwn(
                holder.getComponent(EffectControllerComponent.getComponentType()))) {
            holder.putComponent(ScaledMobComponent.getComponentType(), ScaledMobComponent.ofStripped());
        }
    }

    /**
     * One fully-resolved spawn-scaling read: the spot's difficulty (the escalated, cap-clamped floor: what a
     * mob's rarity, variant, affixes and casters roll at, and what its health and damage read), the
     * escalation-boosted rarity spawn chance, and the diagnostic breakdown ({@code /mobscaling inspect} prints
     * every field so owners can see exactly which layer produced a number).
     */
    public record SpawnScaling(double difficulty, double raritySpawnChance, @Nonnull String zoneName,
            double baseFloor, double escalationBonus, @Nonnull String biomeName, double distanceFromSpawn) {
    }

    /**
     * The chunk-coordinate form of the spawn-scaling resolve, shared by the roll system, the HUD and the
     * {@code /mobscaling inspect} diagnostic so all three report EXACTLY what a spawn at that spot
     * resolves: {@link ZoneDifficultyResolver}'s layered floor (native zone &gt; biome &gt; world baseline)
     * plus the distance escalation, which also boosts the rarity chance. The place alone decides it; no
     * player's power moves it.
     */
    public static SpawnScaling resolveSpawnScaling(@Nonnull World world,
            int chunkX, int chunkZ, @Nonnull SpawnScalingSettings settings) {
        ZoneDifficultyResolver.ResolvedFloor floor =
                ZoneDifficultyResolver.get().resolve(world, chunkX, chunkZ, settings);
        return new SpawnScaling(floor.effectiveFloor(), floor.raritySpawnChance(), floor.zoneName(),
                floor.baseFloor(), floor.escalationBonus(), floor.biomeName(), floor.distanceFromSpawn());
    }

    private static void safeWarn(@Nonnull String message) {
        try {
            MobScalingPlugin.LOGGER.atWarning().log(message);
        } catch (Throwable ignored) {
            // log-manager-less JVMs
        }
    }
}
