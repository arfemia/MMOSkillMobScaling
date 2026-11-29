package com.ziggfreed.mmomobscaling.config;

import javax.annotation.Nonnull;

import com.ziggfreed.common.asset.AbstractKeyedAssetConfig;
import com.ziggfreed.mmomobscaling.asset.RarityAsset;

/**
 * The {@code defaults < pack < owner} fold of the rarity ASSETS, keyed by lowercase tier id: the shipped and pack
 * {@code Server/MmoMobScaling/Rarities/*.json} files as the pack layer, the server owner's
 * {@code mods/MmoMobScaling/rarities.json} entries as the owner layer, each decoded leaf by leaf against the pack's
 * tier ({@link RarityOwnerLayer}). It is what the owner form edits; the runtime reads {@link RarityConfig}, the
 * {@code Rarity} records {@link RarityOwnerLayer#refold()} derives from this fold.
 */
public final class RarityAssetConfig extends AbstractKeyedAssetConfig<RarityAsset> {

    private static final RarityAssetConfig INSTANCE = new RarityAssetConfig();

    @Nonnull
    public static RarityAssetConfig getInstance() {
        return INSTANCE;
    }

    private RarityAssetConfig() {
    }
}
