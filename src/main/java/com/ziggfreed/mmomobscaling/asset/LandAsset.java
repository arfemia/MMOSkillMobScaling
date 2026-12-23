package com.ziggfreed.mmomobscaling.asset;

import java.util.LinkedHashMap;
import java.util.Map;

import javax.annotation.Nullable;

import com.hypixel.hytale.assetstore.AssetExtraInfo;
import com.hypixel.hytale.assetstore.codec.AssetBuilderCodec;
import com.hypixel.hytale.assetstore.map.DefaultAssetMap;
import com.hypixel.hytale.assetstore.map.JsonAssetWithMap;
import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.codecs.map.MapCodec;

/**
 * What one land's special monsters are, loaded from {@code Server/MmoMobScaling/Lands/<Land>.json}: how many of its
 * monsters are special, and how the special ones split between the tiers. The filename is the base game's own name
 * for the land ({@code Emerald_Wilds}), the one the zone's discovery title carries; ids match ignoring case.
 *
 * <p>A later file by the same name replaces the whole file (a pack's over the jar's), so a file that is shipped
 * writes both leaves. An owner file under {@code mods/MmoMobScaling/lands/} overlays the shipped one per leaf, with
 * {@code Tiers} replaced whole ({@code config/LandOwnerLayer}). A leaf no file writes reads the first land's
 * ({@code config/LandConfig}). Every leaf is a NULLABLE wrapper, so an absent key reads as absent.
 *
 * <p>JSON shape:
 * <pre>{@code
 * { "SpecialChance": 0.15, "Tiers": { "Rare": 75, "Epic": 25, "Legendary": 0 } }
 * }</pre>
 */
public final class LandAsset implements JsonAssetWithMap<String, DefaultAssetMap<String, LandAsset>> {

    /**
     * A tier id to its share. A plain map, so a file that writes one replaces the map under it whole, and a key that
     * holds no number (a comment) fails the file. A world file's {@code Tiers} reads through it too.
     */
    public static final Codec<Map<String, Double>> TIERS_CODEC =
            new MapCodec<Double, Map<String, Double>>(Codec.DOUBLE, LinkedHashMap::new);

    private String id;
    private AssetExtraInfo.Data data;

    @Nullable private Double specialChance;
    @Nullable private Map<String, Double> tiers;

    public static final AssetBuilderCodec<String, LandAsset> CODEC = AssetBuilderCodec.builder(
                    LandAsset.class,
                    LandAsset::new,
                    Codec.STRING,
                    (a, id) -> a.id = id,
                    a -> a.id,
                    (a, extra) -> a.data = extra,
                    a -> a.data)
            // Optional human-readable echo of the asset key (the filename is authoritative).
            .append(new KeyedCodec<>("Name", Codec.STRING, false),
                    (a, name) -> { /* no-op - id comes from the filename */ },
                    a -> a.id)
            .add()
            .append(new KeyedCodec<>("SpecialChance", Codec.DOUBLE, false),
                    (a, v) -> a.specialChance = v, a -> a.specialChance)
            .documentation("The chance that a hostile monster of this land is special, 0 to 1: 0.15 is 15 in 100."
                    + " Left out, the land has the first land's (Emerald_Wilds).")
            .add()
            .append(new KeyedCodec<>("Tiers", TIERS_CODEC, false),
                    (a, v) -> a.tiers = v, a -> a.tiers)
            .documentation("How the special monsters split between the tiers: each tier's id and its share, 0 or more."
                    + " Shares count against each other, so 75 and 25 give the first tier three in four. A tier left"
                    + " out never appears here. Left out whole, the land has the first land's (Emerald_Wilds)."
                    + " Numbers only: a comment belongs at the top of the file.")
            .add()
            .build();

    public LandAsset() {
    }

    @Override
    public String getId() {
        return id;
    }

    /** The authored chance; {@code null} when absent. */
    @Nullable public Double getSpecialChance() { return specialChance; }

    /** The authored shares, by tier id as written; {@code null} when absent. */
    @Nullable public Map<String, Double> getTiers() { return tiers; }
}
