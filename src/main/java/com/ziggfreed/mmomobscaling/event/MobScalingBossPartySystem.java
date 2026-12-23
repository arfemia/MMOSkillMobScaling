package com.ziggfreed.mmomobscaling.event;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.SystemGroup;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.server.core.modules.entity.damage.Damage;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageEventSystem;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageModule;
import com.hypixel.hytale.server.core.modules.entitystats.EntityStatMap;
import com.hypixel.hytale.server.core.modules.entitystats.EntityStatValue;
import com.hypixel.hytale.server.core.modules.entitystats.asset.DefaultEntityStatTypes;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.entity.CreatureOwners;
import com.ziggfreed.common.health.HealthUtil;
import com.ziggfreed.mmomobscaling.MobScalingPlugin;
import com.ziggfreed.mmomobscaling.component.ScaledMobComponent;
import com.ziggfreed.mmomobscaling.config.MobScalingConfig;
import com.ziggfreed.mmomobscaling.config.SpawnScalingSettings;
import com.ziggfreed.mmomobscaling.scaling.PartyRule;

/**
 * A roaming boss grows with the players fighting it: the one thing that raises a monster's health for a group. It runs
 * in the inspect damage group, after the engine has applied the hit, over the mobs carrying a
 * {@link ScaledMobComponent}, and passes over all but a roaming boss ({@link ScaledMobComponent#isRoamingBoss}).
 *
 * <p><b>Who counts.</b> A player joins on the first hit of theirs that does damage ({@link
 * MobScalingOnHitSystem#attackerOf}); a creature that acts for a player ({@link CreatureOwners}: a pet, a summon, a
 * turret) brings its owner in. Where anybody stands is never asked, and a player who dies or leaves stays counted. The
 * players live on the component, so a chunk reload forgets them and an in-place role change does not.
 *
 * <p><b>What it does.</b> The world's {@link PartyRule} is read as a player joins. When the share it gives rises, the
 * boss's maximum is written again under the one {@code mmoscaling_hp} key ({@link ScaledMobComponent#healthMult()}) and
 * its health is set to the same fraction of the new maximum, so a joining player never heals it and its bar stays where
 * it was.
 *
 * <p>Whole body try-guarded; one warning per boot for a failure, never per hit.
 */
public final class MobScalingBossPartySystem extends DamageEventSystem {

    private static final AtomicBoolean WARNED = new AtomicBoolean();

    @Nonnull
    private final ComponentType<EntityStore, ScaledMobComponent> scaledType = ScaledMobComponent.getComponentType();

    @Nonnull
    @Override
    public SystemGroup<EntityStore> getGroup() {
        return DamageModule.get().getInspectDamageGroup();
    }

    @Nonnull
    @Override
    public Query<EntityStore> getQuery() {
        return scaledType;
    }

    @Override
    public void handle(int index, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
            @Nonnull CommandBuffer<EntityStore> cb, @Nonnull Damage damage) {
        try {
            Ref<EntityStore> boss = chunk.getReferenceTo(index);
            Ref<EntityStore> attacker = MobScalingOnHitSystem.attackerOf(damage, boss);
            if (attacker == null) {
                return;
            }
            ScaledMobComponent scaled = chunk.getComponent(index, scaledType);
            if (scaled == null || !ScaledMobComponent.isRoamingBoss(scaled)) {
                return;
            }
            UUID player = playerBehind(store, attacker);
            if (player != null && !scaled.countsPlayer(player)) {
                join(store, boss, scaled, player);
            }
        } catch (Throwable t) {
            if (WARNED.compareAndSet(false, true)) {
                safeWarn("counting a player against a roaming boss failed; further failures are not reported: " + t);
            }
        }
    }

    /** The player who dealt a hit, or the one the attacking creature acts for; null when no player is behind it. */
    @Nullable
    private static UUID playerBehind(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> attacker) {
        PlayerRef player = store.getComponent(attacker, PlayerRef.getComponentType());
        if (player == null) {
            Ref<EntityStore> owner = CreatureOwners.ownerIn(store, attacker);
            player = owner == null ? null : store.getComponent(owner, PlayerRef.getComponentType());
        }
        return player == null ? null : player.getUuid();
    }

    /**
     * Count a player new to the fight and give the boss the health they add. Nobody is recorded where the mod, the
     * world's scaling or the party rule is off, nor by the hit that kills the boss: the engine only queues its death, so
     * here it still stands at its least health with no death on it.
     */
    private static void join(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> boss,
            @Nonnull ScaledMobComponent scaled, @Nonnull UUID player) {
        MobScalingConfig cfg = MobScalingConfig.getInstance();
        SpawnScalingSettings settings = cfg.spawnSettingsFor(store.getExternalData().getWorld());
        PartyRule rule = settings.partyRule();
        if (!cfg.isEnabled() || !settings.isWorldScalingEnabled() || !rule.enabled()) {
            return;
        }
        int healthIndex = DefaultEntityStatTypes.getHealth();
        EntityStatMap stats = store.getComponent(boss, EntityStatMap.getComponentType());
        EntityStatValue health = stats == null ? null : stats.get(healthIndex);
        if (health == null || health.get() <= health.getMin()) {
            return;
        }
        // Read before the write: the first apply of the key fills the bar, and a later one keeps the points.
        float current = health.get();
        float max = health.getMax();
        if (!scaled.countPlayer(player, rule)
                || !HealthUtil.reconcileMaxHealthAdditive(store, boss, scaled.healthMult(), MobScalingSpawnHook.HP_KEY)) {
            return;
        }
        // One set, never a maximize: a set stays its own update behind the modifier's.
        stats.setStatValue(healthIndex, keptHealth(current, max, stats.get(healthIndex).getMax()));
    }

    /**
     * The health a boss at {@code current} of {@code max} has once its maximum is {@code newMax}: the same fraction, on
     * a whole point as the maximum is, never under 1 and never over {@code newMax}.
     */
    static float keptHealth(float current, float max, float newMax) {
        return Math.min(newMax, Math.max(1f, Math.round((double) current * newMax / max)));
    }

    private static void safeWarn(@Nonnull String message) {
        try {
            MobScalingPlugin.LOGGER.atWarning().log(message);
        } catch (Throwable ignored) {
            // log-manager-less JVMs
        }
    }
}
