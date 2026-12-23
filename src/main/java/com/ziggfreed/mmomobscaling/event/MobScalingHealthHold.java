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
import com.hypixel.hytale.server.core.modules.entitystats.EntityStatMap;
import com.hypixel.hytale.server.core.modules.entitystats.EntityStatValue;
import com.hypixel.hytale.server.core.modules.entitystats.asset.DefaultEntityStatTypes;
import com.hypixel.hytale.server.core.modules.entitystats.modifier.Modifier;
import com.hypixel.hytale.server.core.modules.entitystats.modifier.StaticModifier;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import com.hypixel.hytale.server.npc.systems.BalancingInitialisationSystem;
import com.ziggfreed.mmomobscaling.MobScalingPlugin;

/**
 * Makes a health amount this mod took OFF a mob harmless before the engine rewrites the role's maximum under it.
 *
 * <p>Every add of an NPC (a role change, a section waking, a world change, a load from disk) has
 * {@code BalancingInitialisationSystem} write the role's {@code NPC_Max} while the stat map still carries
 * {@code mmoscaling_hp}, an amount worked out from the maximum the role had before. For a mob scaled below its own
 * health that amount is negative, and against a much smaller new maximum it takes the total to nothing: the engine
 * clamps the current health to it, and records a death at the next stat tick whatever the health is set to
 * afterwards. So a negative amount is replaced with zero first, and the engine's write only ever meets the role's own
 * maximum.
 *
 * <p>Raising a maximum leaves the current health where it is, so nothing has to be remembered or put back. The key
 * stays on the stat, so the next write of the real amount ({@link MobScalingSpawnHook} in the same add, or
 * {@link MobScalingRollSystem} on the mob's first tick) replaces it and never fills the mob as a first apply would.
 * Until the roll writes it, such a mob loaded from disk has its role's own maximum.
 *
 * <p>A positive amount cannot take a maximum to nothing and is left alone, and so is a multiplying modifier an older
 * save holds under the key. It asks nothing about the mob: whether it is scaled, excluded or switched off is the
 * spawn hook's to decide.
 */
public final class MobScalingHealthHold extends HolderSystem<EntityStore> {

    @Nonnull private final ComponentType<EntityStore, EntityStatMap> statType = EntityStatMap.getComponentType();

    @Nonnull
    private final Set<Dependency<EntityStore>> dependencies = Set.of(
            new SystemDependency<>(Order.BEFORE, BalancingInitialisationSystem.class));

    @Nonnull
    private final Query<EntityStore> query = Archetype.of(NPCComponent.getComponentType(), statType);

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
        try {
            EntityStatMap stats = holder.getComponent(statType);
            int healthIndex = DefaultEntityStatTypes.getHealth();
            EntityStatValue health = stats == null ? null : stats.get(healthIndex);
            if (health != null && health.getModifier(MobScalingSpawnHook.HP_KEY) instanceof StaticModifier ours
                    && ours.getTarget() == Modifier.ModifierTarget.MAX
                    && ours.getCalculationType() == StaticModifier.CalculationType.ADDITIVE
                    && ours.getAmount() < 0f) {
                stats.putModifier(healthIndex, MobScalingSpawnHook.HP_KEY, new StaticModifier(
                        Modifier.ModifierTarget.MAX, StaticModifier.CalculationType.ADDITIVE, 0f));
            }
        } catch (Throwable t) {
            safeWarn("clearing a mob's negative health amount before its role's maximum is written failed: " + t);
        }
    }

    @Override
    public void onEntityRemoved(@Nonnull Holder<EntityStore> holder, @Nonnull RemoveReason reason,
            @Nonnull Store<EntityStore> store) {
        // No-op: nothing is kept between an add and a removal.
    }

    private static void safeWarn(@Nonnull String message) {
        try {
            MobScalingPlugin.LOGGER.atWarning().log(message);
        } catch (Throwable ignored) {
            // log-manager-less JVMs
        }
    }
}
