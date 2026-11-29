package com.ziggfreed.mmomobscaling.config;

import javax.annotation.Nonnull;

import com.ziggfreed.common.asset.AbstractKeyedAssetConfig;
import com.ziggfreed.mmomobscaling.asset.VariantAsset;

/**
 * The {@code defaults < pack < owner} fold of the variant ASSETS, keyed by lowercase variant id: the shipped and pack
 * {@code Server/MmoMobScaling/Variants/*.json} files as the pack layer, the server owner's
 * {@code mods/MmoMobScaling/variants.json} entries as the owner layer ({@link VariantOwnerLayer}). It is what the
 * owner form edits; the runtime reads {@link VariantConfig}, the {@code Variant} records
 * {@link VariantOwnerLayer#refold()} derives from this fold.
 */
public final class VariantAssetConfig extends AbstractKeyedAssetConfig<VariantAsset> {

    private static final VariantAssetConfig INSTANCE = new VariantAssetConfig();

    @Nonnull
    public static VariantAssetConfig getInstance() {
        return INSTANCE;
    }

    private VariantAssetConfig() {
    }
}
