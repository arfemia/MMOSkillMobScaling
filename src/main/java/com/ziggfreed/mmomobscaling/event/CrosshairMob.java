package com.ziggfreed.mmomobscaling.event;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.modules.entity.component.DisplayNameComponent;
import com.hypixel.hytale.server.core.modules.entitystats.EntityStatMap;
import com.hypixel.hytale.server.core.modules.entitystats.EntityStatValue;
import com.hypixel.hytale.server.core.modules.entitystats.asset.DefaultEntityStatTypes;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.util.TargetUtil;
import com.ziggfreed.common.util.EntityIdentifierUtil;
import com.ziggfreed.mmomobscaling.component.ScaledMobComponent;
import com.ziggfreed.mmomobscaling.config.SpawnScalingSettings;

/**
 * The creature in a player's crosshair, read once for whoever tells the player about it: the mob inspector card
 * ({@link MobScalingHudSystem}) and {@code /mobscaling inspect}.
 *
 * @param ref     the creature
 * @param health  its health stat
 * @param name    its display name; null when it carries none
 * @param role    its NPC role name; null for a living thing no role drives
 * @param scaling its scaling stamp; null when it has none
 */
public record CrosshairMob(@Nonnull Ref<EntityStore> ref, @Nonnull EntityStatValue health, @Nullable Message name,
        @Nullable String role, @Nullable ScaledMobComponent scaling) {

    /**
     * The creature {@code viewer} looks at within the world's own inspector range; null when it looks at nothing, at a
     * thing with no health, or at another player (this reads mobs, not people). World thread, and only while this mod's
     * components are registered.
     */
    @Nullable
    public static CrosshairMob inView(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> viewer,
            @Nonnull SpawnScalingSettings settings) {
        Ref<EntityStore> target = TargetUtil.getTargetEntity(viewer, (float) settings.getInspectorRangeBlocks(), store);
        if (target == null || !target.isValid()) {
            return null;
        }
        if (store.getComponent(target, Player.getComponentType()) != null) {
            return null; // never expose another player's readout
        }
        EntityStatMap stats = store.getComponent(target, EntityStatMap.getComponentType());
        EntityStatValue health = stats != null ? stats.get(DefaultEntityStatTypes.getHealth()) : null;
        if (health == null) {
            return null; // not a living thing (decor, projectiles, ...)
        }
        DisplayNameComponent display = store.getComponent(target, DisplayNameComponent.getComponentType());
        return new CrosshairMob(target, health, display == null ? null : display.getDisplayName(),
                EntityIdentifierUtil.roleName(store, target),
                store.getComponent(target, ScaledMobComponent.getComponentType()));
    }
}
