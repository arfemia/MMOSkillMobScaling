package com.ziggfreed.mmomobscaling.config;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import javax.annotation.Nonnull;

import com.ziggfreed.common.asset.ModGateFold;
import com.ziggfreed.common.factor.ModGates;
import com.ziggfreed.common.owner.OwnerAssetFile;
import com.ziggfreed.common.progress.gate.GateSpec;
import com.ziggfreed.mmomobscaling.asset.MatchAsset;
import com.ziggfreed.mmomobscaling.match.MatchRule;

/**
 * The server owner's word on the match files, at {@code mods/MmoMobScaling/matches.json}: a map from a file's id to the
 * leaves it should read differently, read like the rarity file ({@link OwnerAssetFile}):
 *
 * <pre>{@code
 * { "Some_Match": { "Health": { "Share": 0.5 }, "Lands": { "Howling_Sands": 0.2 } } }
 * }</pre>
 *
 * <p>An entry over a file whose mod is missing goes with that file, and an entry that itself requires a missing mod
 * takes its file out; each is counted in the store's owner drop line. No owner form writes the file, so it is read when
 * the match store loads. Every read rebuilds {@link #rules}.
 */
public final class MatchOwnerLayer {

    public static final String FILE = "matches.json";

    private static final OwnerAssetFile<MatchAsset> OWNER = new OwnerAssetFile<>(AffixOwnerLayer.FOLDER, FILE,
            "match", MatchAsset.class, MatchAsset.CODEC, MatchConfig.getInstance(), MatchOwnerLayer::refold);

    /** The files that are switched on and load here, in id order. */
    @Nonnull private static volatile List<MatchRule> rules = List.of();

    private MatchOwnerLayer() {
    }

    /**
     * The packs' files landed: fold what the mod gate kept as the pack layer, then read the owner file over it. The
     * whole fold is handed over, so the owner's entry for a refused file is known for one.
     */
    public static void mergePackLayer(@Nonnull ModGateFold<MatchAsset> fold) {
        MatchConfig.getInstance().mergePackLayer(fold);
        OWNER.reload();
    }

    /** Every match file that is switched on and loads here, in id order. */
    @Nonnull
    public static List<MatchRule> rules() {
        return rules;
    }

    /** Every folded file, the switched-off ones included, by the name to call it in a warning. */
    @Nonnull
    public static Map<String, MatchAsset> layers() {
        Map<String, MatchAsset> layers = new TreeMap<>();
        MatchConfig.getInstance().all().forEach((key, asset) ->
                layers.put("match '" + OWNER.spelling(key, asset) + "'", asset));
        return layers;
    }

    private static void refold() {
        List<MatchRule> on = new ArrayList<>();
        List<String> missing = new ArrayList<>();
        new TreeMap<>(MatchConfig.getInstance().all()).forEach((key, asset) -> {
            String mod = GateSpec.missingMod(asset.requires());
            if (mod != null) {
                missing.add(mod); // the owner's own gate: a pack's file with one never reaches the fold
            } else if (asset.isEnabled()) {
                on.add(asset.toRule(OWNER.spelling(key, asset)));
            }
        });
        ModGates.reportOwnerOverrides(MatchConfig.MOD_GATE_STORE, missing);
        rules = List.copyOf(on);
    }
}
