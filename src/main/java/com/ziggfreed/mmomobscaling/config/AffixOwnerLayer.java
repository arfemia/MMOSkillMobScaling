package com.ziggfreed.mmomobscaling.config;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeMap;

import javax.annotation.Nonnull;

import com.hypixel.hytale.server.core.Message;
import com.ziggfreed.common.asset.ModGateFold;
import com.ziggfreed.common.owner.OwnerAssetFile;
import com.ziggfreed.common.owner.OwnerFileBinding;
import com.ziggfreed.common.owner.OwnerFileBindings;
import com.ziggfreed.common.ui.owner.OwnerMenu;
import com.ziggfreed.mmomobscaling.affix.Affix;
import com.ziggfreed.mmomobscaling.asset.AffixAsset;
import com.ziggfreed.mmomobscaling.roster.Rosters;

/**
 * The server owner's word on affixes, at {@code mods/MmoMobScaling/affixes.json}: a map from an affix id to the
 * leaves that affix should read differently, each decoded leaf by leaf against the pack's own affix through the same
 * codec (CommonLib's one owner reader, {@code OwnerLayerReader}), so a file holding only what it changes keeps the
 * rest:
 *
 * <pre>{@code
 * { "Rallying": { "Roll": { "Weight": 1.0 }, "Cry": { "BuffSeconds": 10, "Radius": 14 } },
 *   "Swift":    { "Roll": { "Weight": 0 } } }   // 0 never picks it
 * }</pre>
 *
 * <p>The file is registered as CommonLib's owner file {@code MmoMobScaling/affixes.json} ({@code OwnerFileBindings}), so the owner form
 * {@code Mmoscaling_Affixes} on {@code /zigadmin} writes it one affix at a time and reads it back through
 * {@link #reload()}. Every read rebuilds the runtime view: the {@code Affix} records in {@link AffixConfig} and the
 * affix roster ({@code roster/Rosters}).
 *
 * <p>An entry over an affix whose mod is missing goes with that affix, and an entry that itself requires a missing mod
 * takes its affix out; each is counted in the store's owner drop line, and the file is left as it is.
 */
public final class AffixOwnerLayer {

    /** The owner file's name, beside {@code mob-scaling.json}. */
    public static final String FILE = "affixes.json";

    /** This mod's section of the owner menu, by its id: what its owner forms' {@code Section} names. */
    public static final String MENU_SECTION = "mmomobscaling";

    /** The section's place on the owner menu, after the MMO's and the library's. */
    private static final int MENU_ORDER = 300;

    /**
     * Where this mod's id-keyed owner files live (affixes, rarities, variants): beside the settings owner file
     * {@code mob-scaling.json}, else {@code mods/MmoMobScaling/}; their binding ids start {@code MmoMobScaling/}.
     */
    static final OwnerAssetFile.Folder FOLDER = new OwnerAssetFile.Folder("MmoMobScaling", "mobscaling", () -> {
        Path settings = MobScalingConfig.getInstance().getConfigPath();
        return settings == null ? null : settings.getParent();
    });

    private static final OwnerAssetFile<AffixAsset> OWNER = new OwnerAssetFile<>(FOLDER, FILE, "affix",
            AffixAsset.class, AffixAsset.CODEC, AffixAssetConfig.getInstance(), AffixOwnerLayer::refold);

    private AffixOwnerLayer() {
    }

    /** The binding the owner form writes through (registered once at setup, inside the enabled branch). */
    @Nonnull
    public static OwnerFileBinding binding() {
        return OWNER.binding();
    }

    /**
     * Register {@link #binding()} with CommonLib, so the owner form can write the file, and open this mod's section of
     * the owner menu ({@code /zigadmin}) its forms sit in, headed with this mod's name.
     */
    public static void register() {
        OwnerFileBindings.register(binding());
        OwnerMenu.section(MENU_SECTION, Message.translation("mmomobscaling.ui.owner.section"), MENU_ORDER);
    }

    /**
     * The packs' affixes landed (the affix store's load event): fold what the mod gate kept as the pack layer, then read
     * the owner file over it and rebuild the runtime view ({@link #reload()}). The whole fold is handed over, so the
     * owner's entry for a refused affix is known for one and never comes back as an affix of its own.
     */
    public static void mergePackLayer(@Nonnull ModGateFold<AffixAsset> fold) {
        AffixAssetConfig.getInstance().mergePackLayer(fold);
        OWNER.reload();
    }

    /** (Re)read the owner file into the owner layer, then rebuild the runtime view ({@link #refold()}). */
    public static void reload() {
        OWNER.reload();
    }

    /**
     * Rebuild the {@code Affix} records from the folded assets (the owner's entries over the packs' files) into
     * {@link AffixConfig}, and the roster the spawn roll draws from. An affix whose owner's entry requires a missing mod
     * has no record ({@link OwnerModGate}).
     */
    public static void refold() {
        Map<String, Affix> records = new LinkedHashMap<>();
        OwnerModGate.forEachLoaded(AffixAssetConfig.MOD_GATE_STORE, AffixAssetConfig.getInstance().all(),
                AffixAsset::requires, (key, asset) -> records.put(key, asset.toAffix(OWNER.spelling(key, asset))));
        AffixConfig.getInstance().mergePackLayer(records);
        Rosters.rebuild();
    }

    /** Every folded affix, those an owner's own {@code Requires} keeps out included, by the name to call it in a warning. */
    @Nonnull
    public static Map<String, AffixAsset> layers() {
        Map<String, AffixAsset> layers = new TreeMap<>();
        AffixAssetConfig.getInstance().all().forEach((key, asset) ->
                layers.put("affix '" + OWNER.spelling(key, asset) + "'", asset));
        return layers;
    }
}
