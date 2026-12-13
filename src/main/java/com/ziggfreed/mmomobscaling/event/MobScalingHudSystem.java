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
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.modules.entity.component.DisplayNameComponent;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entitystats.EntityStatMap;
import com.hypixel.hytale.server.core.modules.entitystats.EntityStatValue;
import com.hypixel.hytale.server.core.modules.entitystats.asset.DefaultEntityStatTypes;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.util.TargetUtil;
import com.ziggfreed.common.settings.PlayerSettings;
import com.ziggfreed.common.util.EntityIdentifierUtil;
import com.ziggfreed.mmomobscaling.MobScalingPlugin;
import com.ziggfreed.mmomobscaling.affix.Affix;
import com.ziggfreed.mmomobscaling.component.ScaledMobComponent;
import com.ziggfreed.mmomobscaling.config.AffixConfig;
import com.ziggfreed.mmomobscaling.config.MobScalingConfig;
import com.ziggfreed.mmomobscaling.config.PlayerPowerReads;
import com.ziggfreed.mmomobscaling.config.RarityConfig;
import com.ziggfreed.mmomobscaling.config.SpawnScalingSettings;
import com.ziggfreed.mmomobscaling.config.VariantConfig;
import com.ziggfreed.mmomobscaling.hud.MobInspectorHud;
import com.ziggfreed.mmomobscaling.hud.ZoneDifficultyHud;
import com.ziggfreed.mmomobscaling.rarity.Rarity;
import com.ziggfreed.mmomobscaling.scaling.MobScaleResult;
import com.ziggfreed.mmomobscaling.scaling.SpawnDifficulty;
import com.ziggfreed.mmomobscaling.variant.Variant;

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
 * real work (the power read, the crosshair raycast, a packet) happens at most once per HUD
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
    // Zone difficulty overlay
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
            hud.pushUpdate(spawn, SpawnDifficulty.placeOnly(0.0), 0, 0, false, "", "");
            return;
        }
        int chunkX = ChunkUtil.chunkCoordinate(transform.getPosition().x);
        int chunkZ = ChunkUtil.chunkCoordinate(transform.getPosition().z);
        MobScalingSpawnHook.SpawnScaling scaling = MobScalingSpawnHook.resolveSpawnScaling(
                world, chunkX, chunkZ, spawn);
        // ziggfreed-common's player power seam: MMO Skill Tree's Power Level where it fills it, else the library's
        // reading of worn gear. 0 only when the seam is unreadable (a mis-installed library).
        Double readPower = PlayerPowerReads.of(store, ref);
        double playerPower = readPower != null ? readPower : 0.0;
        // scaling.difficulty() is the spot's two numbers: the place (what the card names) and what the tracked
        // (zone, sub-grid) aggregate scaling.regionPower() adds on top (shown only when someone is tracked there -
        // the same source the group delta reads). The location line and the name-key prefixes are the world's
        // own (the per-world view decides both).
        hud.pushUpdate(spawn, scaling.difficulty(), playerPower, scaling.regionPower(), true,
                scaling.zoneName(), scaling.biomeName());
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
     * Resolve the crosshair target into a render snapshot; {@code null} when the player is not
     * looking at an inspectable entity (nothing hit, the hit has no health stat, or it is another
     * player - the inspector reads MOBS, not people). {@code settings} is the player's world's view:
     * it sizes the raycast and decides whether the snapshot carries a portrait role at all.
     */
    @Nullable
    private static MobInspectorHud.TargetSnapshot resolveTarget(@Nonnull Store<EntityStore> store,
            @Nonnull Ref<EntityStore> ref, @Nonnull SpawnScalingSettings settings) {
        Ref<EntityStore> target = TargetUtil.getTargetEntity(ref, (float) settings.getInspectorRangeBlocks(), store);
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

        Message name = null;
        DisplayNameComponent display = store.getComponent(target, DisplayNameComponent.getComponentType());
        if (display != null) {
            name = display.getDisplayName();
        }

        // The NPC role name doubles as the generated-portrait key (Icons/ModelsGenerated/<role>.png), the
        // same string the native Memories page uses. Null for a non-NPC living entity, and null when this
        // world's InspectorHud.PortraitEnabled is off (the card then shows no portrait either way). Read
        // here on the world thread; the HUD only builds the path + toggles visibility.
        String modelRole = settings.isInspectorPortraitEnabled() ? EntityIdentifierUtil.roleName(store, target) : null;

        Rarity rarity = null;
        Variant variant = null;
        List<Affix> affixes = List.of();
        double difficulty = 0.0;
        double rollDifficulty = 0.0;
        boolean scaled = false;
        ScaledMobComponent scaledMob = store.getComponent(target, ScaledMobComponent.getComponentType());
        if (scaledMob != null) {
            MobScaleResult result = scaledMob.result();
            scaled = true;
            difficulty = result.difficulty();
            rollDifficulty = result.rollDifficulty();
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
                targetKey(store, target), name, rarity, variant, affixes, difficulty, rollDifficulty, scaled,
                health.get(), health.getMax(), modelRole);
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
