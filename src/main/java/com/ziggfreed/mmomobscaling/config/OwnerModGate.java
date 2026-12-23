package com.ziggfreed.mmomobscaling.config;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.Function;

import javax.annotation.Nonnull;

import com.ziggfreed.common.factor.ModGates;
import com.ziggfreed.common.progress.gate.GateSpec;

/**
 * The one rule for a {@code Requires} an owner's entry writes itself, for each gated store whose owner file is read
 * leaf by leaf ({@link AffixOwnerLayer}, {@link MatchOwnerLayer}): where it names a missing mod, that id is out of the
 * runtime view and counted in the store's owner drop line. The entry stays in the folded assets, so a form still shows
 * it and it is back once the mod is. A pack's file with such a gate never reaches the fold.
 */
final class OwnerModGate {

    private OwnerModGate() {
    }

    /**
     * Hand each folded asset that loads on this server to {@code loads}, by its key and in {@code folded}'s order, and
     * report the rest.
     *
     * @param store the store's mod-gate label, which the drop line carries
     */
    static <A> void forEachLoaded(@Nonnull String store, @Nonnull Map<String, A> folded,
            @Nonnull Function<A, GateSpec> requires, @Nonnull BiConsumer<String, A> loads) {
        List<String> missing = new ArrayList<>();
        folded.forEach((key, asset) -> {
            String mod = GateSpec.missingMod(requires.apply(asset));
            if (mod == null) {
                loads.accept(key, asset);
            } else {
                missing.add(mod);
            }
        });
        ModGates.reportOwnerOverrides(store, missing);
    }
}
