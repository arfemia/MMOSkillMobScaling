package com.ziggfreed.mmomobscaling.event;

import java.util.ArrayList;
import java.util.List;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.tick.EntityTickingSystem;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.settings.PlayerSettings;
import com.ziggfreed.mmomobscaling.MobScalingPlugin;
import com.ziggfreed.mmomobscaling.affix.Affix;
import com.ziggfreed.mmomobscaling.component.ScaledMobComponent;
import com.ziggfreed.mmomobscaling.config.AffixConfig;
import com.ziggfreed.mmomobscaling.config.MobScalingConfig;
import com.ziggfreed.mmomobscaling.config.RarityConfig;
import com.ziggfreed.mmomobscaling.config.SpawnScalingSettings;
import com.ziggfreed.mmomobscaling.config.VariantConfig;
import com.ziggfreed.mmomobscaling.hud.MobInspectorHud;
import com.ziggfreed.mmomobscaling.hud.ZoneDifficultyHud;
import com.ziggfreed.mmomobscaling.i18n.LocationNameResolver;
import com.ziggfreed.mmomobscaling.match.LandMatches;
import com.ziggfreed.mmomobscaling.rarity.Rarity;
import com.ziggfreed.mmomobscaling.scaling.MobScaleResult;
import com.ziggfreed.mmomobscaling.variant.Variant;
import com.ziggfreed.mmomobscaling.world.LandResolver;

/**
 * Drives the two player-facing overlays - {@link ZoneDifficultyHud} and {@link MobInspectorHud} -
 * from ONE per-player tick, world-thread-safe by construction (a ticking system runs on the
 * entity's world thread, which both the {@code HudManager} map and {@code TargetUtil} require).
 *
 * <p><b>Lazy install, no PlayerReady hook:</b> when a HUD is enabled but absent from the player's
 * {@code HudManager}, this tick installs it. That one rule also self-heals the engine's
 * world/instance-transfer teardown ({@code Universe.resetPlayer} clears ALL custom HUDs and
 * nothing native re-attaches them), so the overlays survive teleports without lifecycle plumbing.
 *
 * <p><b>Steady-state cost:</b> per player per tick, two config reads + two throttle checks; ALL
 * real work (the land lookup, the crosshair raycast, a packet) happens at most once per HUD
 * interval (1s zone / 250ms inspector), and an unchanged readout is skipped inside the HUD. The
 * inspector resolves its target through the engine's own {@code TargetUtil.getTargetEntity}
 * (spatial-index sphere + ray-vs-AABB, the exact code path behind the vanilla "entity in view"
 * commands) - never a world scan. Registered even when both HUDs start disabled, so
 * {@code /mobscaling hud ... on} works without a restart (the disabled tick is two boolean reads).
 */
public final class MobScalingHudSystem extends EntityTickingSystem<EntityStore> {

    @Nonnull
    private final ComponentType<EntityStore, TransformComponent> transformType = TransformComponent.getComponentType();

    @Nonnull
    private final Query<EntityStore> query = Query.and(Player.getComponentType(), transformType);

    @Nonnull
    @Override
    public Query<EntityStore> getQuery() {
        return query;
    }

    @Override
    public void tick(float dt, int index, @Nonnull ArchetypeChunk<EntityStore> archetypeChunk,
            @Nonnull Store<EntityStore> store, @Nonnull CommandBuffer<EntityStore> commandBuffer) {
        try {
            MobScalingConfig cfg = MobScalingConfig.getInstance();
            boolean zoneOn = cfg.isZoneHudEnabled();
            boolean inspectorOn = cfg.isInspectorHudEnabled();
            if (!zoneOn && !inspectorOn) {
                return; // both overlays off: two boolean reads, nothing else
            }
            Player player = archetypeChunk.getComponent(index, Player.getComponentType());
            PlayerRef playerRef = archetypeChunk.getComponent(index, PlayerRef.getComponentType());
            if (player == null || playerRef == null) {
                return;
            }
            Ref<EntityStore> ref = archetypeChunk.getReferenceTo(index);
            if (ref == null || !ref.isValid()) {
                return;
            }
            long now = System.currentTimeMillis();
            if (zoneOn) {
                tickZoneHud(player, playerRef, store, ref, archetypeChunk, index, cfg, now);
            }
            if (inspectorOn) {
                tickInspectorHud(player, playerRef, store, ref, cfg, now);
            }
        } catch (Throwable t) {
            safeWarn("hud tick failed: " + t);
        }
    }

    // ---------------------------------------------------------------------
    // Zone overlay
    // ---------------------------------------------------------------------

    private void tickZoneHud(@Nonnull Player player, @Nonnull PlayerRef playerRef,
            @Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref,
            @Nonnull ArchetypeChunk<EntityStore> archetypeChunk, int index,
            @Nonnull MobScalingConfig cfg, long now) {
        // Per-player Show of this card's ziggfreed-common surface (MMO Skill Tree's /mmohud and Settings switch
        // write it). True for a player who never chose, so it never hides on its own. A pure read, so an installed
        // card asks it only on the ticks it pushes (the throttle first), with the same answer.
        ZoneDifficultyHud hud = ZoneDifficultyHud.get(player);
        boolean playerWantsVisible;
        if (hud == null) {
            playerWantsVisible = playerWants(store, ref, ZoneDifficultyHud.SURFACE);
            // Not installed yet: if the player hid it, do NOT install just to hide it (no flash on a
            // fresh join). When they /mmohud show difficulty, this stops returning and install proceeds.
            if (!playerWantsVisible) {
                return;
            }
            hud = new ZoneDifficultyHud(playerRef);
            player.getHudManager().addCustomHud(playerRef, hud);
            if (!hud.dueForPush(now)) {
                return;
            }
        } else {
            if (!hud.dueForPush(now)) {
                return;
            }
            playerWantsVisible = playerWants(store, ref, ZoneDifficultyHud.SURFACE);
        }
        World world = store.getExternalData().getWorld();
        TransformComponent transform = archetypeChunk.getComponent(index, transformType);
        if (world == null || transform == null) {
            return;
        }
        // Per-world view (1.0.2): the kill-switch AND the per-world zone-HUD toggle both read off it. A
        // per-world ZoneHud.Enabled=false HIDES the HUD where the global is on (a per-world true cannot
        // re-enable a globally-off HUD - the global early-out in tick() is the cheap fast path).
        SpawnScalingSettings spawn = cfg.spawnSettingsFor(world);
        boolean visible = playerWantsVisible && cfg.isEnabled()
                && spawn.isWorldScalingEnabled() && spawn.isZoneHudEnabled();
        if (!visible) {
            hud.pushUpdate(spawn, false, "", null, "");
            return;
        }
        // The land and biome of the spot itself: a world file's Land says what rolls there, never where the player is.
        // The word is the rolled land's, since it says how hard the monsters are; the match decides whether there is one.
        LandResolver.Place place = LandResolver.get().placeAt(world, transform);
        String wordKey = LandMatches.atWork(world)
                ? LocationNameResolver.landWordKey(LandResolver.get().landFor(world, transform, spawn)) : null;
        hud.pushUpdate(spawn, true, place.land(), wordKey, place.biome());
    }

    // ---------------------------------------------------------------------
    // Mob inspector overlay
    // ---------------------------------------------------------------------

    private void tickInspectorHud(@Nonnull Player player, @Nonnull PlayerRef playerRef,
            @Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref,
            @Nonnull MobScalingConfig cfg, long now) {
        // Per-player Show of this card's ziggfreed-common surface (MMO Skill Tree's /mmohud and Settings switch
        // write it). True for a player who never chose, so it never hides on its own. A pure read, so an installed
        // card asks it only on the ticks it pushes (the throttle first), with the same answer.
        MobInspectorHud hud = MobInspectorHud.get(player);
        boolean playerWantsVisible;
        if (hud == null) {
            playerWantsVisible = playerWants(store, ref, MobInspectorHud.SURFACE);
            if (!playerWantsVisible) {
                return; // don't install just to hide it (no flash before the player's first look)
            }
            hud = new MobInspectorHud(playerRef);
            player.getHudManager().addCustomHud(playerRef, hud);
            if (!hud.dueForPush(now)) {
                return;
            }
        } else {
            if (!hud.dueForPush(now)) {
                return;
            }
            playerWantsVisible = playerWants(store, ref, MobInspectorHud.SURFACE);
        }
        if (!playerWantsVisible) {
            hud.pushTarget(null); // installed HUD -> Visible=false; also skips the crosshair raycast
            return;
        }
        // Per-world view (1.0.2): a world with scaling killed or InspectorHud.Enabled=false hides the
        // card there (a per-world true cannot re-enable a globally-off HUD - the tick() early-out stands).
        // The reach and the portrait toggle are the world's own too.
        World world = store.getExternalData().getWorld();
        SpawnScalingSettings spawn = cfg.spawnSettingsFor(world);
        if (!spawn.isWorldScalingEnabled() || !spawn.isInspectorHudEnabled()) {
            hud.pushTarget(null);
            return;
        }
        hud.pushTarget(resolveTarget(store, ref, spawn));
    }

    /**
     * The crosshair target ({@link CrosshairMob#inView}) as a render snapshot; {@code null} when there is none.
     * {@code settings} is the player's world's view: it sizes the raycast and decides whether the snapshot carries a
     * portrait role at all.
     */
    @Nullable
    private static MobInspectorHud.TargetSnapshot resolveTarget(@Nonnull Store<EntityStore> store,
            @Nonnull Ref<EntityStore> ref, @Nonnull SpawnScalingSettings settings) {
        CrosshairMob target = CrosshairMob.inView(store, ref, settings);
        if (target == null) {
            return null;
        }

        // The NPC role name doubles as the generated-portrait key (Icons/ModelsGenerated/<role>.png), the
        // same string the native Memories page uses. Null for a non-NPC living entity, and null when this
        // world's InspectorHud.PortraitEnabled is off (the card then shows no portrait either way); the HUD
        // only builds the path + toggles visibility.
        String modelRole = settings.isInspectorPortraitEnabled() ? target.role() : null;

        Rarity rarity = null;
        Variant variant = null;
        List<Affix> affixes = List.of();
        MobScaleResult result = ScaledMobComponent.scaleOf(target.scaling());
        if (result != null) {
            if (result.hasRarity()) {
                rarity = RarityConfig.getInstance().resolve(result.rarityId());
            }
            if (result.hasVariant()) {
                variant = VariantConfig.getInstance().resolve(result.variantId());
            }
            if (result.hasAffixes()) {
                List<Affix> resolved = new ArrayList<>(result.affixIds().length);
                for (String affixId : result.affixIds()) {
                    Affix affix = AffixConfig.getInstance().resolve(affixId);
                    if (affix != null) {
                        resolved.add(affix);
                    }
                }
                affixes = resolved;
            }
        }

        return new MobInspectorHud.TargetSnapshot(
                targetKey(store, target.ref()), target.name(), rarity, variant, affixes,
                target.health().get(), target.health().getMax(), modelRole);
    }

    /**
     * Whether the player wants one card: the Show of its ziggfreed-common settings surface (their own choice, else
     * the owner's default, else shown). A settings read that throws reads as shown, so a broken read never hides it.
     */
    private static boolean playerWants(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref,
            @Nonnull String surface) {
        try {
            return PlayerSettings.shown(store, ref, surface);
        } catch (Throwable t) {
            return true;
        }
    }

    /** A stable identity string for the skip-if-unchanged cache (UUID when present). */
    @Nonnull
    private static String targetKey(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> target) {
        UUIDComponent uuid = store.getComponent(target, UUIDComponent.getComponentType());
        if (uuid != null && uuid.getUuid() != null) {
            return uuid.getUuid().toString();
        }
        return "ref:" + target.hashCode();
    }

    private static void safeWarn(@Nonnull String message) {
        try {
            MobScalingPlugin.LOGGER.atWarning().log(message);
        } catch (Throwable ignored) {
            // log-manager-less JVMs
        }
    }
}
