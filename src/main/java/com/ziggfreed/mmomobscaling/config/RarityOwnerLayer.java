package com.ziggfreed.mmomobscaling.config;

import java.util.LinkedHashMap;
import java.util.Map;

import javax.annotation.Nonnull;

import com.ziggfreed.common.owner.OwnerAssetFile;
import com.ziggfreed.common.owner.OwnerFileBinding;
import com.ziggfreed.mmomobscaling.asset.RarityAsset;
import com.ziggfreed.mmomobscaling.rarity.Rarity;
import com.ziggfreed.mmomobscaling.roster.Rosters;

/**
 * The server owner's word on rarity tiers, at {@code mods/MmoMobScaling/rarities.json}: a map from a tier id to the
 * leaves that tier should read differently, read like the affix file ({@link OwnerAssetFile}):
 *
 * <pre>{@code
 * { "Epic": { "Step": { "Health": 1.6 }, "Affixes": { "Slots": 3 } } }
 * }</pre>
 *
 * <p>Registered as the owner file {@code MmoMobScaling/rarities.json}, so the owner form {@code Mmoscaling_Rarities}
 * on {@code /zigadmin} writes it one tier at a time. Every read rebuilds the runtime view: the {@code Rarity} records
 * in {@link RarityConfig} and the rosters.
 */
public final class RarityOwnerLayer {

    public static final String FILE = "rarities.json";

    private static final OwnerAssetFile<RarityAsset> OWNER = new OwnerAssetFile<>(AffixOwnerLayer.FOLDER, FILE,
            "rarity", RarityAsset.class, RarityAsset.CODEC, RarityAssetConfig.getInstance(), RarityOwnerLayer::refold);

    private RarityOwnerLayer() {
    }

    /** The binding the owner form writes through (registered once at setup, inside the enabled branch). */
    @Nonnull
    public static OwnerFileBinding binding() {
        return OWNER.binding();
    }

    /** The packs' tiers landed: fold them as the pack layer, read the owner file over them, rebuild the view. */
    public static void mergePackLayer(@Nonnull Map<String, RarityAsset> layer) {
        OWNER.mergePackLayer(layer);
    }

    /** Rebuild the {@code Rarity} records from the folded assets (owner over pack over the jar's files). */
    public static void refold() {
        Map<String, Rarity> records = new LinkedHashMap<>();
        for (Map.Entry<String, RarityAsset> entry : RarityAssetConfig.getInstance().all().entrySet()) {
            RarityAsset asset = entry.getValue();
            if (asset != null) {
                records.put(entry.getKey(), asset.toRarity(OWNER.spelling(entry.getKey(), asset)));
            }
        }
        RarityConfig.getInstance().mergePackLayer(records);
        Rosters.rebuild();
    }
}
