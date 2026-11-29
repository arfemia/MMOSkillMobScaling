package com.ziggfreed.mmomobscaling.config;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Map;

import javax.annotation.Nonnull;

import com.hypixel.hytale.assetstore.JsonAsset;
import com.hypixel.hytale.assetstore.codec.AssetBuilderCodec;
import com.ziggfreed.common.asset.AbstractKeyedAssetConfig;
import com.ziggfreed.common.asset.OwnerLayerReader;
import com.ziggfreed.common.owner.OwnerFileBinding;

/**
 * One id-keyed owner file of this mod beside {@code mob-scaling.json} ({@code mods/MmoMobScaling/affixes.json},
 * {@code rarities.json}, {@code variants.json}): a map from an id to the leaves that id should read differently, each
 * decoded leaf by leaf against the pack's own asset through the asset's own codec (CommonLib's one owner reader,
 * {@code OwnerLayerReader}), so a file holding only what it changes keeps the rest. The one definition of where the
 * file lives, how an owner form's binding writes it and how it is read back; what each kind rebuilds from the folded
 * assets is its caller's {@code refold}.
 */
public final class OwnerAssetFile<A extends JsonAsset<String>> {

    private static final String LOG_TAG = "mobscaling";

    private final String fileName;
    private final String noun;
    private final Class<A> assetClass;
    private final AssetBuilderCodec<String, A> codec;
    private final AbstractKeyedAssetConfig<A> assets;
    private final Runnable refold;

    /**
     * @param fileName the file's name under {@code mods/MmoMobScaling/}
     * @param noun     what one entry is called in a log line ({@code affix})
     * @param refold   rebuilds the runtime view from the folded assets, run after every read
     */
    public OwnerAssetFile(@Nonnull String fileName, @Nonnull String noun, @Nonnull Class<A> assetClass,
            @Nonnull AssetBuilderCodec<String, A> codec, @Nonnull AbstractKeyedAssetConfig<A> assets,
            @Nonnull Runnable refold) {
        this.fileName = fileName;
        this.noun = noun;
        this.assetClass = assetClass;
        this.codec = codec;
        this.assets = assets;
        this.refold = refold;
    }

    /** The owner file's id as an owner form names it: its path under {@code mods/}. */
    @Nonnull
    public String bindingId() {
        return "MmoMobScaling/" + fileName;
    }

    /** Where the owner file lives: beside the settings owner file, else {@code mods/MmoMobScaling/}. */
    @Nonnull
    public Path file() {
        Path settings = MobScalingConfig.getInstance().getConfigPath();
        Path dir = settings == null ? null : settings.getParent();
        return (dir != null ? dir : Paths.get("mods", "MmoMobScaling")).resolve(fileName);
    }

    /** The binding an owner form writes through (registered once at setup, inside the enabled branch). */
    @Nonnull
    public OwnerFileBinding binding() {
        return OwnerFileBinding.keyedStore(bindingId(), this::file, assets, codec, this::reload);
    }

    /** (Re)read the owner file into the owner layer, then rebuild the runtime view. */
    public void reload() {
        OwnerLayerReader.apply(LOG_TAG, file(), assetClass, codec, assets, noun);
        refold.run();
    }

    /** The packs' assets landed: fold them as the pack layer, then read the owner file over them. */
    public void mergePackLayer(@Nonnull Map<String, A> layer) {
        assets.mergePackLayer(layer);
        reload();
    }

    /**
     * The id an entry keeps whoever last wrote it: the pack file's own spelling ({@code Rallying}), never the
     * lower-cased key an owner entry is filed under, so an id reads the same with or without the owner's file; the
     * entry's own id, then the key, for an entry only the owner's file holds.
     */
    @Nonnull
    public String spelling(@Nonnull String key, @Nonnull A asset) {
        A shipped = assets.resolveBelowOwner(key);
        if (shipped != null && shipped.getId() != null && !shipped.getId().isBlank()) {
            return shipped.getId();
        }
        return asset.getId() != null && !asset.getId().isBlank() ? asset.getId() : key;
    }
}
