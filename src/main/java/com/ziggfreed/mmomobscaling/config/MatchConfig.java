package com.ziggfreed.mmomobscaling.config;

import javax.annotation.Nonnull;

import com.ziggfreed.common.asset.AbstractKeyedAssetConfig;
import com.ziggfreed.mmomobscaling.asset.MatchAsset;

/**
 * The {@code pack < owner} fold of the match files, keyed by lowercase file id: the shipped and pack
 * {@code Server/MmoMobScaling/Matches/*.json} files whose mod is installed as the pack layer, the server owner's
 * {@code mods/MmoMobScaling/matches.json} entries as the owner layer, each decoded leaf by leaf against the pack's file
 * ({@link MatchOwnerLayer}). The runtime reads the {@code MatchRule}s that layer derives from this fold.
 */
public final class MatchConfig extends AbstractKeyedAssetConfig<MatchAsset> {

    /** The store's mod-gate label, which its drop lines carry. */
    public static final String MOD_GATE_STORE = "Matches";

    private static final MatchConfig INSTANCE = new MatchConfig();

    @Nonnull
    public static MatchConfig getInstance() {
        return INSTANCE;
    }

    private MatchConfig() {
        super(MOD_GATE_STORE);
    }
}
