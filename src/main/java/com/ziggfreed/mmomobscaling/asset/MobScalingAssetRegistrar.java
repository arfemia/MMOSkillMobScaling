package com.ziggfreed.mmomobscaling.asset;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;

import javax.annotation.Nonnull;

import com.google.gson.JsonObject;
import com.hypixel.hytale.assetstore.event.LoadedAssetsEvent;
import com.hypixel.hytale.assetstore.map.AssetMapWithIndexes;
import com.hypixel.hytale.assetstore.map.DefaultAssetMap;
import com.hypixel.hytale.builtin.tagset.config.NPCGroup;
import com.hypixel.hytale.server.core.asset.type.entityeffect.config.EntityEffect;
import com.hypixel.hytale.server.core.asset.type.item.config.ItemDropList;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.RootInteraction;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.npc.NPCPlugin;
import com.ziggfreed.common.asset.AssetMergeAdapter;
import com.ziggfreed.common.asset.AssetStoreRegistrar;
import com.ziggfreed.common.asset.ModGateFold;
import com.ziggfreed.common.loot.LootableConfig;
import com.ziggfreed.common.loot.reward.RewardKinds;
import com.ziggfreed.common.progress.gate.GateSpec;
import com.ziggfreed.mmomobscaling.MobScalingPlugin;
import com.ziggfreed.mmomobscaling.caster.CasterRoster;
import com.ziggfreed.mmomobscaling.caster.ChainRoot;
import com.ziggfreed.mmomobscaling.config.AffixAssetConfig;
import com.ziggfreed.mmomobscaling.config.AffixConfig;
import com.ziggfreed.mmomobscaling.config.AffixOwnerLayer;
import com.ziggfreed.mmomobscaling.config.CasterOwnerLayer;
import com.ziggfreed.mmomobscaling.config.CasterRosterConfig;
import com.ziggfreed.mmomobscaling.config.LandConfig;
import com.ziggfreed.mmomobscaling.config.LandOwnerLayer;
import com.ziggfreed.mmomobscaling.config.MatchConfig;
import com.ziggfreed.mmomobscaling.config.MatchOwnerLayer;
import com.ziggfreed.mmomobscaling.config.MobScalingConfig;
import com.ziggfreed.mmomobscaling.config.RarityConfig;
import com.ziggfreed.mmomobscaling.config.RarityOwnerLayer;
import com.ziggfreed.mmomobscaling.config.RetiredLeavesReport;
import com.ziggfreed.mmomobscaling.config.ScalingContentValidator;
import com.ziggfreed.mmomobscaling.config.VariantConfig;
import com.ziggfreed.mmomobscaling.config.VariantOwnerLayer;
import com.ziggfreed.mmomobscaling.roster.Rosters;
import com.ziggfreed.mmomobscaling.config.WorldSettingsConfig;

/**
 * Registers this mod's OWN Pattern-A asset stores + their {@code LoadedAssetsEvent} listeners
 * during plugin {@code setup()}, routing through ziggfreed-common's {@link AssetStoreRegistrar}
 * (the exemplar is Kweebec's {@code KweebecAssetRegistrar}). A store makes the settings a REAL
 * claimed Hytale asset (pack-overridable, no unclaimed-file ambiguity), not just a bundled resource.
 *
 * <p>Note the DUAL read of the settings, both driven by the SAME codec:
 * <ul>
 *   <li>SYNCHRONOUS at {@code setup()}: {@code MobScalingConfig.load()} decodes the jar Default.json
 *       + the owner file so the zero-cost registration gate can read {@code Enabled} immediately
 *       (this runs BEFORE {@code LoadedAssetsEvent}).</li>
 *   <li>ASYNC on {@code LoadedAssetsEvent}: the store's folded (jar + pack) settings asset is
 *       re-applied over the owner file via {@link MobScalingConfig#applyStoreLayer}, so a content
 *       pack can override the runtime-read settings. (The gate already fired; a change to
 *       {@code Enabled} needs a restart, as documented.)</li>
 * </ul>
 */
public final class MobScalingAssetRegistrar {

    /** Content path under a pack's {@code Server/} (i.e. {@code Server/MmoMobScaling/Settings/*.json}). */
    private static final String SETTINGS_PATH = "MmoMobScaling/Settings";
    /** Keyed rarity-tier store ({@code Server/MmoMobScaling/Rarities/*.json}). */
    private static final String RARITIES_PATH = "MmoMobScaling/Rarities";
    /** Keyed affix store ({@code Server/MmoMobScaling/Affixes/*.json}). */
    private static final String AFFIXES_PATH = "MmoMobScaling/Affixes";
    /** Keyed variant-overlay store ({@code Server/MmoMobScaling/Variants/*.json}). */
    private static final String VARIANTS_PATH = "MmoMobScaling/Variants";
    /** Keyed land store ({@code Server/MmoMobScaling/Lands/*.json}). */
    private static final String LANDS_PATH = "MmoMobScaling/Lands";
    /** Keyed match store ({@code Server/MmoMobScaling/Matches/*.json}). */
    private static final String MATCHES_PATH = "MmoMobScaling/Matches";
    /** Keyed per-world settings store ({@code Server/MmoMobScaling/Worlds/*.json}, raw Parent-able bodies). */
    private static final String WORLDS_PATH = "MmoMobScaling/Worlds";
    /** Keyed NPC caster-roster store ({@code Server/MmoMobScaling/CasterRosters/*.json}). */
    private static final String CASTER_ROSTERS_PATH = "MmoMobScaling/CasterRosters";

    private MobScalingAssetRegistrar() {
    }

    public static void registerAll(@Nonnull JavaPlugin plugin) {
        // Settings (single "Default"-keyed asset; a dual sync/async read - see MobScalingConfig).
        AssetStoreRegistrar.registerStore(
                MobScalingSettingsAsset.class,
                new DefaultAssetMap<String, MobScalingSettingsAsset>(),
                SETTINGS_PATH,
                MobScalingSettingsAsset::getId,
                MobScalingSettingsAsset.CODEC,
                null);
        plugin.getEventRegistry().register(LoadedAssetsEvent.class, MobScalingSettingsAsset.class,
                MobScalingAssetRegistrar::onSettingsLoaded);

        // Rarities (keyed multi-asset store; folded into RarityConfig on load, read at spawn).
        AssetStoreRegistrar.registerStore(
                RarityAsset.class,
                new DefaultAssetMap<String, RarityAsset>(),
                RARITIES_PATH,
                RarityAsset::getId,
                RarityAsset.CODEC,
                null);
        plugin.getEventRegistry().register(LoadedAssetsEvent.class, RarityAsset.class,
                MobScalingAssetRegistrar::onRaritiesLoaded);

        // Affixes (keyed multi-asset store, gated on each file's Requires; folded into AffixConfig on load, read at
        // spawn).
        AssetStoreRegistrar.registerStore(
                AffixAsset.class,
                new DefaultAssetMap<String, AffixAsset>(),
                AFFIXES_PATH,
                AffixAsset::getId,
                AffixAsset.CODEC,
                null);
        plugin.getEventRegistry().register(LoadedAssetsEvent.class, AffixAsset.class,
                MobScalingAssetRegistrar::onAffixesLoaded);

        // Variant overlays (keyed multi-asset store; folded into VariantConfig on load, rolled at spawn as
        // the second axis beside the rarity ladder).
        AssetStoreRegistrar.registerStore(
                VariantAsset.class,
                new DefaultAssetMap<String, VariantAsset>(),
                VARIANTS_PATH,
                VariantAsset::getId,
                VariantAsset.CODEC,
                null);
        plugin.getEventRegistry().register(LoadedAssetsEvent.class, VariantAsset.class,
                MobScalingAssetRegistrar::onVariantsLoaded);

        // Lands (keyed multi-asset store; folded into LandConfig on load, read by every roll through
        // LandResolver).
        AssetStoreRegistrar.registerStore(
                LandAsset.class,
                new DefaultAssetMap<String, LandAsset>(),
                LANDS_PATH,
                LandAsset::getId,
                LandAsset.CODEC,
                null);
        plugin.getEventRegistry().register(LoadedAssetsEvent.class, LandAsset.class,
                MobScalingAssetRegistrar::onLandsLoaded);

        // Matches (keyed multi-asset store, gated on each file's Requires; folded into MatchConfig on load, and
        // worked out against the talent trees by LandMatches).
        AssetStoreRegistrar.registerStore(
                MatchAsset.class,
                new DefaultAssetMap<String, MatchAsset>(),
                MATCHES_PATH,
                MatchAsset::getId,
                MatchAsset.CODEC,
                null);
        plugin.getEventRegistry().register(LoadedAssetsEvent.class, MatchAsset.class,
                MobScalingAssetRegistrar::onMatchesLoaded);

        // Per-world settings (keyed raw-Payload store, 1.0.2; Parent chains + the owner-dir layer are
        // resolved mod-side in WorldSettingsConfig, so the store just delivers raw bodies).
        AssetStoreRegistrar.registerStore(
                WorldSettingsAsset.class,
                new DefaultAssetMap<String, WorldSettingsAsset>(),
                WORLDS_PATH,
                WorldSettingsAsset::getId,
                WorldSettingsAsset.CODEC,
                null);
        plugin.getEventRegistry().register(LoadedAssetsEvent.class, WorldSettingsAsset.class,
                MobScalingAssetRegistrar::onWorldsLoaded);

        // Caster rosters (keyed multi-asset store; folded into CasterRosterConfig on load, matched +
        // gated by MobScalingCasterArmSystem at spawn, rolled/re-armed by MobScalingCasterTickSystem).
        AssetStoreRegistrar.registerStore(
                CasterRosterAsset.class,
                new DefaultAssetMap<String, CasterRosterAsset>(),
                CASTER_ROSTERS_PATH,
                CasterRosterAsset::getId,
                CasterRosterAsset.CODEC,
                null);
        plugin.getEventRegistry().register(LoadedAssetsEvent.class, CasterRosterAsset.class,
                MobScalingAssetRegistrar::onCasterRostersLoaded);
    }

    /**
     * Fold the loaded caster-roster assets (same all-entries fold as rarities, the jar's own files
     * included, but for a file whose {@code Requires} names a mod this server lacks) into
     * {@link CasterRosterConfig}'s pack layer, refold the OWNER layer over it
     * ({@link CasterOwnerLayer}: a partial {@code mods/MmoMobScaling/casters/<id>.json} inherits the
     * shipped roster's leaves, so it can only resolve once these have landed), rebuild
     * {@link Rosters#casterRosters()}, and run the roster-shape content checks over the FOLDED set, owner
     * files included. The bundled demo roster folds like any other but ships {@code Enabled: false}, so it
     * is validated and never armed until an owner file or a pack's same-id copy switches it on. The boot
     * line counts the rosters that are on and those that are off apart.
     */
    static void onCasterRostersLoaded(
            LoadedAssetsEvent<String, CasterRosterAsset, DefaultAssetMap<String, CasterRosterAsset>> event) {
        ModGateFold<CasterRosterAsset> kept = AssetMergeAdapter.gate(CasterRosterConfig.MOD_GATE_STORE,
                event.getAssetMap(), roster -> GateSpec.missingMod(roster.requires()));
        Map<String, CasterRoster> layer = new LinkedHashMap<>();
        kept.layer().forEach((id, asset) -> layer.put(id, asset.toDomain()));
        CasterRosterConfig config = CasterRosterConfig.getInstance();
        config.mergePackLayer(new ModGateFold<>(kept.store(), layer, kept.refused()));
        CasterOwnerLayer.getInstance().refold();
        Rosters.rebuild();
        int folded = config.all().size();
        int on = Rosters.casterRosters().size();
        try {
            MobScalingPlugin.LOGGER.atInfo().log(
                    "Mob-scaling caster rosters loaded: %d on, %d off (%d from mods/MmoMobScaling/casters).",
                    on, folded - on, CasterOwnerLayer.getInstance().ownerAuthoredIds().size());
        } catch (Throwable ignored) {
            // log-manager-less JVMs
        }
        warnFindings(ScalingContentValidator.validateCasterRosters(config.all().values()));
    }

    /**
     * Capture the engine-merged jar+pack per-world RAW bodies into {@link WorldSettingsConfig}'s pack
     * layer (which re-scans the owner dir, resolves every {@code Parent} chain, decodes through
     * {@code WorldSettings.CODEC}, and invalidates the per-world view cache). Same all-entries fold as
     * the other stores - the bundled dungeon/Kweebec files ARE our defaults.
     */
    static void onWorldsLoaded(
            LoadedAssetsEvent<String, WorldSettingsAsset, DefaultAssetMap<String, WorldSettingsAsset>> event) {
        Map<String, JsonObject> bodies = new LinkedHashMap<>();
        for (Map.Entry<String, WorldSettingsAsset> entry : event.getAssetMap().getAssetMap().entrySet()) {
            WorldSettingsAsset asset = entry.getValue();
            if (asset == null) {
                continue;
            }
            JsonObject body = asset.getPayloadAsJsonObject();
            if (body != null) {
                bodies.put(entry.getKey(), body);
            }
        }
        WorldSettingsConfig.getInstance().applyPackLayer(bodies);
        logApplied("world settings", bodies.size());
        warnFindings(ScalingContentValidator.validateWorldSettings(
                WorldSettingsConfig.getInstance()));
    }

    /**
     * Fold the loaded settings store (the engine has already merged the jar's presets + any
     * external pack overlay by id, last-pack-wins) into {@link MobScalingConfig}. Passes
     * the WHOLE preset map (keyed by name): the config selects the ACTIVE preset to fold as the store
     * layer over the owner file, lists the presets for {@code /mobscaling preset}, and re-folds live on a
     * swap. Then names every {@code Pace} number written out of range, in the owner's file and in each preset.
     * Does NOT skip the engine-base pack: the bundled assets ARE our defaults (mirrors Kweebec's
     * preset fold).
     */
    static void onSettingsLoaded(
            LoadedAssetsEvent<String, MobScalingSettingsAsset, DefaultAssetMap<String, MobScalingSettingsAsset>> event) {
        Map<String, MobScalingSettingsAsset> presets = new LinkedHashMap<>();
        for (Map.Entry<String, MobScalingSettingsAsset> entry : event.getAssetMap().getAssetMap().entrySet()) {
            MobScalingSettingsAsset asset = entry.getValue();
            if (asset != null) {
                presets.put(entry.getKey(), asset);
            }
        }
        if (!presets.isEmpty()) {
            MobScalingConfig.getInstance().applyStoreLayer(presets);
            try {
                MobScalingPlugin.LOGGER.atInfo().log(
                        "Mob-scaling settings store applied: %d preset(s), active '%s' (pack layer).",
                        presets.size(), MobScalingConfig.getInstance().getActivePreset());
            } catch (Throwable ignored) {
                // log-manager-less JVMs
            }
            warnFindings(ScalingContentValidator.validateSettings(MobScalingConfig.getInstance().settingsLayers()));
        }
    }

    /**
     * Fold the loaded rarity assets (the engine has already merged jar + pack by id) into
     * {@link RarityConfig}'s pack layer. Unlike ziggfreed-common's framework stores this mod SHIPS jar
     * defaults, so we take ALL entries (including the engine-base) - the bundled ladder IS our default.
     */
    static void onRaritiesLoaded(
            LoadedAssetsEvent<String, RarityAsset, DefaultAssetMap<String, RarityAsset>> event) {
        Map<String, RarityAsset> layer = new LinkedHashMap<>();
        for (Map.Entry<String, RarityAsset> entry : event.getAssetMap().getAssetMap().entrySet()) {
            RarityAsset asset = entry.getValue();
            if (asset != null) {
                layer.put(entry.getKey(), asset);
            }
        }
        RarityOwnerLayer.mergePackLayer(layer);
        logApplied("rarities", layer.size());
        warnFindings(ScalingContentValidator.validateRarities(RarityConfig.getInstance().all().values()));
    }

    /** Fold the loaded variant assets into {@link VariantConfig}'s pack layer (same all-entries fold as rarities). */
    static void onVariantsLoaded(
            LoadedAssetsEvent<String, VariantAsset, DefaultAssetMap<String, VariantAsset>> event) {
        Map<String, VariantAsset> layer = new LinkedHashMap<>();
        for (Map.Entry<String, VariantAsset> entry : event.getAssetMap().getAssetMap().entrySet()) {
            VariantAsset asset = entry.getValue();
            if (asset != null) {
                layer.put(entry.getKey(), asset);
            }
        }
        VariantOwnerLayer.mergePackLayer(layer);
        logApplied("variants", layer.size());
        warnFindings(ScalingContentValidator.validateVariants(VariantConfig.getInstance().all().values()));
    }

    /**
     * Fold the loaded affix assets as the pack layer of {@link AffixAssetConfig}, without those whose {@code Requires}
     * names a mod this server lacks, read the server owner's {@code mods/MmoMobScaling/affixes.json} over them
     * ({@link AffixOwnerLayer}: a partial entry inherits the shipped affix's leaves, so it can only resolve once these
     * have landed), and rebuild the {@link AffixConfig} records and the roster from the result. The value checks run
     * over those records, owner entries included; the {@code Requires} check over the folded assets, since a record
     * holds none.
     */
    static void onAffixesLoaded(
            LoadedAssetsEvent<String, AffixAsset, DefaultAssetMap<String, AffixAsset>> event) {
        ModGateFold<AffixAsset> kept = AssetMergeAdapter.gate(AffixAssetConfig.MOD_GATE_STORE, event.getAssetMap(),
                affix -> GateSpec.missingMod(affix.requires()));
        AffixOwnerLayer.mergePackLayer(kept);
        logApplied("affixes", kept.layer().size());
        warnFindings(ScalingContentValidator.validateAffixes(AffixConfig.getInstance().all().values()));
        warnFindings(ScalingContentValidator.validateAffixGates(AffixOwnerLayer.layers()));
    }

    /**
     * Fold the loaded land files into {@link LandConfig}'s pack layer (same all-entries fold as rarities - the bundled
     * lands ARE our defaults), then refold the OWNER layer over it ({@link LandOwnerLayer}: a partial
     * {@code mods/MmoMobScaling/lands/<Land>.json} keeps the shipped land's other leaves). The value checks read every
     * file as authored, the owner's included, since the fold holds each number to its bounds.
     */
    static void onLandsLoaded(
            LoadedAssetsEvent<String, LandAsset, DefaultAssetMap<String, LandAsset>> event) {
        Map<String, LandAsset> layer = new LinkedHashMap<>();
        for (Map.Entry<String, LandAsset> entry : event.getAssetMap().getAssetMap().entrySet()) {
            LandAsset asset = entry.getValue();
            if (asset != null) {
                layer.put(entry.getKey(), asset);
            }
        }
        LandConfig.getInstance().mergePackLayer(layer);
        LandOwnerLayer.getInstance().refold();
        logApplied("lands", layer.size());
        warnFindings(ScalingContentValidator.validateLands(LandConfig.getInstance().layers()));
    }

    /**
     * Fold the loaded match files into {@link MatchConfig}'s pack layer, without those whose {@code Requires} names a
     * mod this server lacks, and read the owner's {@code mods/MmoMobScaling/matches.json} over them
     * ({@link MatchOwnerLayer}). The value checks run over the folded set, owner entries included. The factors are
     * worked out later, once the talent trees have loaded too ({@code match/LandMatches}).
     */
    static void onMatchesLoaded(
            LoadedAssetsEvent<String, MatchAsset, DefaultAssetMap<String, MatchAsset>> event) {
        ModGateFold<MatchAsset> kept = AssetMergeAdapter.gate(MatchConfig.MOD_GATE_STORE, event.getAssetMap(),
                match -> GateSpec.missingMod(match.requires()));
        MatchOwnerLayer.mergePackLayer(kept);
        logApplied("matches", kept.layer().size());
        warnFindings(ScalingContentValidator.validateMatches(MatchOwnerLayer.layers()));
    }

    /**
     * The ONE boot-time content audit, run from a {@code BootEvent} listener registered OUTSIDE the mod's
     * zero-cost gate (see {@code MobScalingPlugin.setup}). Two sweeps that both need EVERY asset store
     * loaded, which is exactly what {@code BootEvent} guarantees and the per-store {@code LoadedAssetsEvent}
     * folds cannot (they fire per pack, in store order):
     *
     * <ul>
     *   <li>{@link PackDependencyAudit} - names any content pack whose mob-scaling overrides are being
     *       silently shadowed by the mod's own defaults, and the manifest line that fixes it.</li>
     *   <li>{@link ScalingContentValidator} reference EXISTENCE - names every dangling
     *       {@code AuraEffectId} / affix {@code EffectId} / {@code Loot} table or drop list /
     *       {@code Families} group + role / caster {@code NativeChain}, at boot, instead of at whatever
     *       future spawn first happens to touch it - every {@code NativeChain} whose interactions are not all loaded,
     *       and every rarity tier, share, world {@code Land} and match
     *       {@code Lands} entry that names something no file writes.</li>
     * </ul>
     *
     * <p>Findings are WARNINGS only - a dangling reference degrades (the content still rolls, it just
     * applies nothing), it never fails the load.
     *
     * <p>The same moment names a 1.x preset the owner's file still picks and the one in use for it
     * ({@link MobScalingConfig#reportMovedPreset()}), a {@code RaritySpawnChance} of 0 or less that keeps special
     * monsters off, with each world file whose own chance counts for nothing because of it
     * ({@link MobScalingConfig#reportSpecialsOff()}), and every setting an owner's file or a pack still carries that
     * this mod no longer reads ({@link RetiredLeavesReport}), rewriting nothing. The latter reads the files
     * themselves, so it reports the same whether the mod is enabled or not.
     */
    public static void runBootAudit() {
        PackDependencyAudit.run();
        validateReferences();
        MobScalingConfig.getInstance().reportMovedPreset();
        MobScalingConfig.getInstance().reportSpecialsOff();
        reportRetiredLeaves();
    }

    /** The retired-settings report, never a boot failure. */
    private static void reportRetiredLeaves() {
        try {
            RetiredLeavesReport.run();
        } catch (Throwable t) {
            warnFindings(List.of("retired-settings report skipped: " + t));
        }
    }

    /** Run the reference-existence sweep over every folded store, resolved against the LIVE asset maps. */
    private static void validateReferences() {
        try {
            ScalingContentValidator.ReferenceResolvers resolvers = liveResolvers();
            warnFindings(ScalingContentValidator.validateRarityReferences(
                    RarityConfig.getInstance().all().values(), resolvers));
            warnFindings(ScalingContentValidator.validateVariantReferences(
                    VariantConfig.getInstance().all().values(), resolvers));
            warnFindings(ScalingContentValidator.validateAffixReferences(
                    AffixConfig.getInstance().all().values(), resolvers));
            warnFindings(ScalingContentValidator.validateCasterRosterReferences(
                    CasterRosterConfig.getInstance().all().values(), resolvers));
            warnFindings(ScalingContentValidator.validateLandReferences(
                    RarityConfig.getInstance().all().values(), LandConfig.getInstance(),
                    WorldSettingsConfig.getInstance()));
            warnFindings(ScalingContentValidator.validateMatchReferences(MatchOwnerLayer.layers(),
                    LandConfig.getInstance()));
        } catch (Throwable t) {
            warnFindings(List.of("reference audit skipped: " + t));
        }
    }

    /**
     * Existence predicates over the live engine asset maps. Every lookup is try-guarded and answers
     * {@code true} on failure ("cannot tell" must never become a false warning), mirroring
     * {@code MobFamilyMatcher.resolveGroupIndex}.
     */
    @Nonnull
    private static ScalingContentValidator.ReferenceResolvers liveResolvers() {
        return new ScalingContentValidator.ReferenceResolvers(
                id -> exists(() -> EntityEffect.getAssetMap().getAsset(id) != null),
                id -> exists(() -> ItemDropList.getAssetMap().getAsset(id) != null),
                id -> exists(() -> NPCGroup.getAssetMap().getIndex(id) != AssetMapWithIndexes.NOT_FOUND),
                id -> exists(() -> NPCPlugin.get().getIndex(id) != AssetMapWithIndexes.NOT_FOUND),
                id -> exists(() -> RootInteraction.getAssetMap().getAsset(id) != null),
                id -> exists(() -> LootableConfig.getInstance().resolve(id) != null),
                RewardKinds.shared(),
                ChainRoot::gap);
    }

    /** Evaluate one guarded existence lookup; an engine throw (store absent, unit JVM) means "cannot tell". */
    private static boolean exists(@Nonnull BooleanSupplier lookup) {
        try {
            return lookup.getAsBoolean();
        } catch (Throwable t) {
            return true;
        }
    }

    /** Log each content-validation finding as a warning; bad content degrades, it never blocks the load. */
    static void warnFindings(@Nonnull List<String> findings) {
        for (String finding : findings) {
            try {
                MobScalingPlugin.LOGGER.atWarning().log("Mob-scaling content: " + finding);
            } catch (Throwable ignored) {
                // log-manager-less JVMs
            }
        }
    }

    /** Log each positive audit line at INFO (the "your pack IS layering correctly" confirmation). */
    static void infoLines(@Nonnull List<String> lines) {
        for (String line : lines) {
            try {
                MobScalingPlugin.LOGGER.atInfo().log("Mob-scaling content: " + line);
            } catch (Throwable ignored) {
                // log-manager-less JVMs
            }
        }
    }

    private static void logApplied(@Nonnull String what, int count) {
        try {
            MobScalingPlugin.LOGGER.atInfo().log("Mob-scaling %s loaded: %d entries (pack layer).", what, count);
        } catch (Throwable ignored) {
            // log-manager-less JVMs
        }
    }
}
