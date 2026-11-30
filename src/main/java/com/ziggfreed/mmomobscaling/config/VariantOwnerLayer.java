package com.ziggfreed.mmomobscaling.config;

import java.util.LinkedHashMap;
import java.util.Map;

import javax.annotation.Nonnull;

import com.ziggfreed.common.owner.OwnerAssetFile;
import com.ziggfreed.common.owner.OwnerFileBinding;
import com.ziggfreed.mmomobscaling.asset.VariantAsset;
import com.ziggfreed.mmomobscaling.roster.Rosters;
import com.ziggfreed.mmomobscaling.variant.Variant;

/**
 * The server owner's word on variant overlays, at {@code mods/MmoMobScaling/variants.json}: a map from a variant id
 * to the leaves that overlay should read differently, read like the affix file ({@link OwnerAssetFile}):
 *
 * <pre>{@code
 * { "Horrific": { "Roll": { "Chance": 0.02 } } }
 * }</pre>
 *
 * <p>Registered as the owner file {@code MmoMobScaling/variants.json}, so the owner form {@code Mmoscaling_Variants}
 * on {@code /zigadmin} writes it one overlay at a time. Every read rebuilds the runtime view: the {@code Variant}
 * records in {@link VariantConfig} and the rosters.
 */
public final class VariantOwnerLayer {

    public static final String FILE = "variants.json";

    private static final OwnerAssetFile<VariantAsset> OWNER = new OwnerAssetFile<>(AffixOwnerLayer.FOLDER, FILE,
            "variant", VariantAsset.class, VariantAsset.CODEC, VariantAssetConfig.getInstance(),
            VariantOwnerLayer::refold);

    private VariantOwnerLayer() {
    }

    /** The binding the owner form writes through (registered once at setup, inside the enabled branch). */
    @Nonnull
    public static OwnerFileBinding binding() {
        return OWNER.binding();
    }

    /** The packs' overlays landed: fold them as the pack layer, read the owner file over them, rebuild the view. */
    public static void mergePackLayer(@Nonnull Map<String, VariantAsset> layer) {
        OWNER.mergePackLayer(layer);
    }

    /** Rebuild the {@code Variant} records from the folded assets (owner over pack over the jar's files). */
    public static void refold() {
        Map<String, Variant> records = new LinkedHashMap<>();
        for (Map.Entry<String, VariantAsset> entry : VariantAssetConfig.getInstance().all().entrySet()) {
            VariantAsset asset = entry.getValue();
            if (asset != null) {
                records.put(entry.getKey(), asset.toVariant(OWNER.spelling(entry.getKey(), asset)));
            }
        }
        VariantConfig.getInstance().mergePackLayer(records);
        Rosters.rebuild();
    }
}
