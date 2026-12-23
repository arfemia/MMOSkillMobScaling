package com.ziggfreed.mmomobscaling;

import java.nio.file.Paths;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.event.EventPriority;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.HytaleServer;
import com.hypixel.hytale.server.core.event.events.BootEvent;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.plugin.JavaPluginInit;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.mmomobscaling.asset.MobScalingAssetRegistrar;
import com.ziggfreed.mmomobscaling.command.MobScalingCommand;
import com.ziggfreed.common.asset.AbstractKeyedAssetConfig;
import com.ziggfreed.common.cast.WorldEvictors;
import com.ziggfreed.common.encounter.event.EncounterEngagedEvent;
import com.ziggfreed.common.encounter.event.EncounterResetEvent;
import com.ziggfreed.common.progress.runtime.ProgressionRuntime;
import com.ziggfreed.mmomobscaling.component.CasterKitComponent;
import com.ziggfreed.mmomobscaling.component.EngageWatchComponent;
import com.ziggfreed.mmomobscaling.component.PendingRollComponent;
import com.ziggfreed.mmomobscaling.component.ScaledMobComponent;
import com.ziggfreed.mmomobscaling.config.AffixOwnerLayer;
import com.ziggfreed.mmomobscaling.config.CasterOwnerLayer;
import com.ziggfreed.mmomobscaling.config.LandOwnerLayer;
import com.ziggfreed.mmomobscaling.config.MobScalingConfig;
import com.ziggfreed.mmomobscaling.config.WorldSettingsConfig;
import com.ziggfreed.mmomobscaling.event.EncounterSubjectScaling;
import com.ziggfreed.mmomobscaling.event.MobScalingBossPartySystem;
import com.ziggfreed.mmomobscaling.event.MobScalingCasterArmSystem;
import com.ziggfreed.mmomobscaling.event.MobScalingCasterTickSystem;
import com.ziggfreed.mmomobscaling.event.MobScalingEffectApplySystem;
import com.ziggfreed.mmomobscaling.event.MobScalingEngageSystem;
import com.ziggfreed.mmomobscaling.event.MobScalingHealthHold;
import com.ziggfreed.mmomobscaling.event.MobScalingHitStep;
import com.ziggfreed.mmomobscaling.event.MobScalingHudSystem;
import com.ziggfreed.mmomobscaling.event.MobScalingLootDropSystem;
import com.ziggfreed.mmomobscaling.event.MobScalingOnHitSystem;
import com.ziggfreed.mmomobscaling.event.MobScalingRarityAttribution;
import com.ziggfreed.mmomobscaling.event.MobScalingRollSystem;
import com.ziggfreed.mmomobscaling.event.MobScalingSpawnHook;
import com.ziggfreed.mmomobscaling.factor.MobScalingFactors;
import com.ziggfreed.mmomobscaling.match.LandMatches;
import com.ziggfreed.mmomobscaling.pages.MobScalingOwnerMenu;
import com.ziggfreed.mmomobscaling.world.LandResolver;

/**
 * Entry point for Ziggfreed's Mob Scaling, which scales the open world's monsters
 * on ziggfreed-common alone: every exchange with MMO Skill Tree (the MMO)
 * goes through a ziggfreed-common seam the MMO fills when installed (a creature's ability cast) or
 * contributes to (the kill qualifier), so the MMO is an optional presence,
 * never a dependency.
 *
 * <p>It loads {@link MobScalingConfig} and applies the ZERO-COST registration gate: when the
 * config is disabled, NO systems are registered, so the mod carries no per-tick cost at all.
 * When enabled it registers the scaling systems - the spawn-lock {@code MobScalingSpawnHook}
 * (the gates and the classification at the pre-add holder; {@code MobScalingHealthHold} goes ahead of it and
 * clears a negative health amount before the engine writes the role's maximum) with its roll on a later tick,
 * {@code MobScalingRollSystem} (rarity/affixes + the HP reconcile on the live ref, skipping a
 * scripted spawn and an encounter's bound boss), the effect-reconcile {@code MobScalingEffectApplySystem}
 * (applies + sweeps the native aura / affix effects), the
 * {@code MobScalingHitStep} (multiplies the hits a scaled mob deals, pinned before armor and ziggfreed-common's
 * route step, which every consumer's damage fold follows), and the
 * {@code MobScalingOnHitSystem} (lifesteal, the Freezing slow and Venomous's poison, in the inspect group), the
 * {@code MobScalingBossPartySystem} beside it (a roaming boss's extra health for each further player who hurts it), and
 * (1.1.0) the NPC caster roster - {@code MobScalingCasterArmSystem} (arms a matching, gate-eligible
 * mob's {@code Server/MmoMobScaling/CasterRosters/*.json} abilities at the roll and when a live mob is added
 * again, a {@code NATIVE_CHAIN} entry's native attack override never on a cadence) +
 * {@code MobScalingCasterTickSystem} (casts an {@code ABILITY} entry through ziggfreed-common's
 * {@code NpcAbilityCasts} on the roster's own cadence) - plus the kill qualifier contributed to
 * ziggfreed-common's progression runtime.
 *
 * <p>Version story: the compile pin in {@code gradle.properties} follows ziggfreed-common's version in
 * lockstep, and the manifest floor is the oldest version this mod really needs, moving up only for
 * newer API; see build.gradle. The
 * {@link LinkageError} guards around the newer seams (the kill qualifier, the encounter
 * events) are a safety net for a mis-installed server, not advertised
 * compatibility with an older jar.
 */
public class MobScalingPlugin extends JavaPlugin {

    public static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();

    private static MobScalingPlugin instance;

    /** The registered transient {@code ScaledMobComponent} type (set in {@link #setup()} when enabled). */
    private ComponentType<EntityStore, ScaledMobComponent> scaledMobComponentType;

    /** The registered transient {@code CasterKitComponent} type (set in {@link #setup()} when enabled). */
    private ComponentType<EntityStore, CasterKitComponent> casterKitComponentType;

    /** The registered transient {@code PendingRollComponent} type (set in {@link #setup()} when enabled). */
    private ComponentType<EntityStore, PendingRollComponent> pendingRollComponentType;

    /** The registered transient {@code EngageWatchComponent} type (set in {@link #setup()} when enabled). */
    private ComponentType<EntityStore, EngageWatchComponent> engageWatchComponentType;

    @Nonnull
    public static MobScalingPlugin getInstance() {
        return instance;
    }

    /** The frozen scaled-mob component type; {@code null} until {@code setup()} registers it (mod enabled). */
    public ComponentType<EntityStore, ScaledMobComponent> getScaledMobComponentType() {
        return scaledMobComponentType;
    }

    /** The frozen caster-kit component type; {@code null} until {@code setup()} registers it (mod enabled). */
    public ComponentType<EntityStore, CasterKitComponent> getCasterKitComponentType() {
        return casterKitComponentType;
    }

    /** The pending-roll marker's component type; {@code null} until {@code setup()} registers it (mod enabled). */
    public ComponentType<EntityStore, PendingRollComponent> getPendingRollComponentType() {
        return pendingRollComponentType;
    }

    /** The engagement watch's component type; {@code null} until {@code setup()} registers it (mod enabled). */
    public ComponentType<EntityStore, EngageWatchComponent> getEngageWatchComponentType() {
        return engageWatchComponentType;
    }

    public MobScalingPlugin(@Nonnull JavaPluginInit init) {
        super(init);
        instance = this;
        safeInfo("Ziggfreed's Mob Scaling initializing...");
    }

    @Override
    protected void setup() {
        // Load the override-based config from mods/MmoMobScaling/mob-scaling.json.
        try {
            MobScalingConfig cfg = MobScalingConfig.getInstance();
            cfg.setConfigPath(Paths.get("mods", "MmoMobScaling", "mob-scaling.json"));
            cfg.load();
            // Per-world settings (1.0.2): the scanned owner dir + the one-time migration off the
            // shipped 1.0.1 inline WorldOverrides array, then an owner-only fold (the jar/pack Worlds
            // store folds in later on LoadedAssetsEvent).
            WorldSettingsConfig worlds = WorldSettingsConfig.getInstance();
            worlds.setOwnerDir(Paths.get("mods", "MmoMobScaling", "worlds"));
            worlds.migrateLegacyOwnerOverrides(cfg.getConfigPath());
            worlds.refold();
            // The lands owner folder is scaffolded here too; it is scanned when the shipped lands it overlays
            // arrive (the land store's LoadedAssetsEvent), not at setup.
            LandOwnerLayer.getInstance().setOwnerDir(Paths.get("mods", "MmoMobScaling", "lands"));
            // The caster roster owner folder likewise: scanned on the caster store's LoadedAssetsEvent,
            // where the shipped rosters a partial file inherits from have landed.
            CasterOwnerLayer.getInstance().setOwnerDir(Paths.get("mods", "MmoMobScaling", "casters"));
        } catch (Throwable t) {
            safeWarn("Failed to load mob-scaling config, using defaults: " + t.getMessage());
        }

        // The admin command registers OUTSIDE the zero-cost gate on purpose (a command carries no
        // per-tick cost): /mobscaling purge exists precisely for the DISABLED/uninstalling case,
        // where no system runs to self-heal saved scaling residue.
        getCommandRegistry().registerCommand(new MobScalingCommand());

        // The boot-time content audit registers OUTSIDE the gate for the same reason: a DISABLED mod must
        // still be able to explain itself. Its first half tells a pack author why their Server/MmoMobScaling
        // overrides did nothing (load-order shadowing, a missing manifest dependency, or scaling being off
        // entirely); its second half names every dangling asset reference. BootEvent is the only hook that
        // guarantees every pack + every engine store has finished loading. Log-only, never a boot failure.
        getEventRegistry().register(BootEvent.class, event -> MobScalingAssetRegistrar.runBootAudit());

        // THE ZERO-COST REGISTRATION GATE: when disabled we register NO SYSTEMS, so the
        // mod has no per-tick cost at all. shouldRegisterSystems keeps the decision
        // unit-testable without a running server.
        if (!shouldRegisterSystems(MobScalingConfig.getInstance())) {
            safeWarn("Mob scaling disabled; no systems registered (zero per-tick cost).");
            return;
        }

        // Register the frozen scaled-mob component FIRST (transient: re-derived per spawn from the stable
        // seed, no codec) so the systems can resolve its ComponentType at construction. CasterKitComponent
        // is transient too (re-armed identically on every spawn/reload; see its own javadoc).
        scaledMobComponentType = getEntityStoreRegistry().registerComponent(
                ScaledMobComponent.class, ScaledMobComponent::new);
        casterKitComponentType = getEntityStoreRegistry().registerComponent(
                CasterKitComponent.class, CasterKitComponent::new);
        pendingRollComponentType = getEntityStoreRegistry().registerComponent(
                PendingRollComponent.class, PendingRollComponent::new);
        engageWatchComponentType = getEntityStoreRegistry().registerComponent(
                EngageWatchComponent.class, EngageWatchComponent::new);

        // Register the settings + rarity/affix asset stores + their LoadedAssetsEvent folds (real claimed
        // assets, pack-overridable). Only when enabled, so a disabled mod registers literally nothing.
        MobScalingAssetRegistrar.registerAll(this);

        // What each land's monsters gain to answer the talent trees (Server/MmoMobScaling/Matches): worked out by the
        // boot's last listener, once every tree is folded, and again after any keyed store is replaced. A plugin loaded
        // into a running server hears no BootEvent, so it asks for its first table here.
        AbstractKeyedAssetConfig.onAnyStoreReplaced(LandMatches::refresh);
        getEventRegistry().register(EventPriority.LAST, BootEvent.class, event -> LandMatches.onBoot());
        if (HytaleServer.get().isBooted()) {
            LandMatches.onLateStart();
        }

        // Scaling systems: the spawn-lock (HolderSystem, the gates at the pre-add holder) + its roll on a
        // later tick (EntityTickingSystem over the pending marker, where the ref is valid and a scripted
        // spawn or an encounter's bound boss can be recognised and left alone) + effect reconcile
        // (RefSystem) + the hit step + the on-hit behavioral reactions (inspect group, after
        // ApplyDamage) + the death bonus loot (native ItemDropList pulls inside the corpse window). The
        // health hold runs before the engine writes a mob's role maximum and the spawn-lock after it, on
        // every add.
        getEntityStoreRegistry().registerSystem(new MobScalingHealthHold());
        getEntityStoreRegistry().registerSystem(new MobScalingSpawnHook());
        getEntityStoreRegistry().registerSystem(new MobScalingRollSystem());
        getEntityStoreRegistry().registerSystem(new MobScalingEffectApplySystem());
        // The hit step orders itself against a class the engine has marked deprecated (its armor reduction)
        // and one of ziggfreed-common's (the route step). If either name is gone, constructing or registering
        // it throws, and an unguarded throw here would fail the whole plugin - taking /mobscaling purge down
        // with it, which is the command a server owner needs most at exactly that moment. So it is registered
        // on its own: scaled mobs then keep their health, loot and abilities and hit for the damage they were
        // made with, and the log says so.
        try {
            getEntityStoreRegistry().registerSystem(new MobScalingHitStep());
        } catch (Throwable t) {
            safeSevere("Mob scaling could not install its hit step, so scaled mobs deal ORDINARY "
                    + "damage this session; everything else about them still works. This means a "
                    + "system it orders itself against is missing, so check that the ziggfreed-common jar is "
                    + "at least the version this mod's manifest asks for. Cause: " + t);
        }
        getEntityStoreRegistry().registerSystem(new MobScalingOnHitSystem());
        // A roaming boss counts the players who hurt it, and only it grows for them (inspect group too).
        getEntityStoreRegistry().registerSystem(new MobScalingBossPartySystem());
        getEntityStoreRegistry().registerSystem(new MobScalingLootDropSystem());

        // NPC caster roster (1.1.0): arm-at-spawn (RefSystem, mirrors MobScalingEffectApplySystem)
        // + the cadence caster (EntityTickingSystem, only ever ticks mobs an armed CasterKitComponent
        // was actually stamped onto).
        getEntityStoreRegistry().registerSystem(new MobScalingCasterArmSystem());
        getEntityStoreRegistry().registerSystem(new MobScalingCasterTickSystem());

        // The war cries a scaled mob's affixes give it once it turns on a target. Ticks only the mobs the roll
        // stamped a watch onto. The owner files' bindings (the /zigadmin forms write them) and this mod's
        // owner-menu section register beside it.
        getEntityStoreRegistry().registerSystem(new MobScalingEngageSystem());
        try {
            AffixOwnerLayer.register();
            MobScalingOwnerMenu.register();
        } catch (LinkageError e) {
            safeWarn("ziggfreed-common's owner screens are unavailable on this jar; the affixes, rarities, variants and "
                    + "casters are edited in their files under mods/MmoMobScaling alone. Cause: " + e);
        }

        // The per-world caches drop a removed world: ziggfreed-common's own RemoveWorldEvent listener fans
        // the removal out to these, so an instance world (a dungeon run, an event round) leaves no land memo or
        // settings view behind, and a later world reusing its name starts fresh.
        WorldEvictors.registerEvictor(world -> LandResolver.get().onWorldRemoved(world.getName()));
        WorldEvictors.registerEvictor(world -> MobScalingConfig.getInstance().onWorldRemoved(world.getName()));

        // Player-facing overlays: the zone card + the crosshair mob inspector, driven by one
        // per-player ticking system (lazy HUD install self-heals world-transfer teardown). Registered
        // even when both HUDs start config-disabled so /mobscaling hud ... on works without a restart;
        // a disabled tick is two boolean reads.
        getEntityStoreRegistry().registerSystem(new MobScalingHudSystem());

        // Attribution through ziggfreed-common's one progression runtime, so neither mod imports the other: the
        // kill qualifier hands the victim's rolled rarity to the kill moment, so a criterion naming a rarity
        // matches and a kill drop command's {tier} placeholder resolves to it. No kill reward scale: kill XP
        // follows a mob's maximum health (R610), which already carries its rarity and what a roaming boss's
        // players added, so a second multiplier here would pay a rare kill twice. A library older than the progression runtime degrades
        // to unattributed kills with one warning instead of refusing to load the mod.
        try {
            ProgressionRuntime.registrar(MobScalingFactors.OWNER)
                    .killQualifier(new MobScalingRarityAttribution());
        } catch (LinkageError e) {
            safeWarn("ziggfreed-common's kill qualifier is unavailable on this jar; a kill does not name the "
                    + "victim's rarity. Cause: " + e);
        }

        // Publish what this mod knows about a mob (rarity, affixes) as ordinary
        // factor readings, so ANY mod's authored content can gate and scale on them with no dependency in
        // either direction. Inside the enabled branch on purpose: a switched-off mod must publish nothing,
        // so content written against these ids fails closed exactly as it does where the mod is absent.
        MobScalingFactors.contribute();
        MobScalingFactors.logContributed();

        // A fight whose binding row lets a companion scale its boss (Scale.Companion) gets him scaled by the
        // server's own pace and the match of his land, once per fight at the engage, forgotten at the reset. The library fires both
        // events and scales nothing itself, so this is all this mod adds. Inside the enabled branch and guarded
        // the same way: a jar without the events leaves every encounter boss as the roll's skips leave him.
        try {
            getEventRegistry().registerGlobal(EncounterEngagedEvent.class, EncounterSubjectScaling::onEngaged);
            getEventRegistry().registerGlobal(EncounterResetEvent.class, EncounterSubjectScaling::onReset);
        } catch (LinkageError e) {
            safeWarn("ziggfreed-common's encounter events are unavailable on this jar; no encounter boss is "
                    + "scaled, whatever his fight's binding row allows. Cause: " + e);
        }

        safeInfo("Mob scaling enabled; systems registered.");
    }

    @Override
    protected void shutdown() {
        LandMatches.onShutdown();
        safeInfo("Ziggfreed's Mob Scaling shutdown complete.");
    }

    /**
     * The zero-cost registration gate. Delegates to {@link MobScalingGate} - the pure
     * predicate is kept off this {@code JavaPlugin}-extending class so it stays loadable in
     * a plain unit-test JVM (loading this class in a unit JVM fails via the
     * {@code JavaPlugin} -> {@code PluginBase} -> {@code MetricsRegistry} static-init chain).
     * Systems register only when a non-null config is enabled.
     */
    public static boolean shouldRegisterSystems(@Nullable MobScalingConfig cfg) {
        return MobScalingGate.shouldRegisterSystems(cfg);
    }

    // ==================== Logging (guarded) ====================
    // The flogger-backed LOGGER can throw in a log-manager-less JVM, so guard each
    // call. On a live server these degrade to a no-op only if logging itself fails.

    private static void safeInfo(@Nonnull String message) {
        try {
            LOGGER.atInfo().log(message);
        } catch (Throwable ignored) {
            // logging must never take down the plugin
        }
    }

    private static void safeWarn(@Nonnull String message) {
        try {
            LOGGER.atWarning().log(message);
        } catch (Throwable ignored) {
            // logging must never take down the plugin
        }
    }

    private static void safeSevere(@Nonnull String message) {
        try {
            LOGGER.atSevere().log(message);
        } catch (Throwable ignored) {
            // logging must never take down the plugin
        }
    }
}
