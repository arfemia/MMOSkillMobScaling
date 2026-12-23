package com.ziggfreed.mmomobscaling.asset;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.ziggfreed.common.asset.EditorSchema;
import com.ziggfreed.mmomobscaling.scaling.Step;

/**
 * The {@code Step} group a rarity ({@link RarityAsset}) and a variant ({@link VariantAsset}) both author: the fixed
 * step it adds to a monster's health and to its hits, on top of the owner's {@code Pace}. A leaf left out is 1, no
 * step. Both leaves inherit through {@code Parent}.
 */
public final class StepLeaves {

    public static final BuilderCodec<StepLeaves> CODEC = BuilderCodec.builder(StepLeaves.class, StepLeaves::new)
            .appendInherited(new KeyedCodec<>("Health", Codec.DOUBLE, false),
                    (s, v) -> s.health = v, s -> s.health, (s, p) -> s.health = p.health)
            .metadata(EditorSchema.defaultValue(1.0))
            .documentation("How much more health a monster with this has than a plain one in the same place: 1.25 is"
                    + " a quarter more, 1 adds nothing. A rarity's step and a variant's multiply together. Held to"
                    + " 0.25 through 10.")
            .add()
            .appendInherited(new KeyedCodec<>("Hits", Codec.DOUBLE, false),
                    (s, v) -> s.hits = v, s -> s.hits, (s, p) -> s.hits = p.hits)
            .metadata(EditorSchema.defaultValue(1.0))
            .documentation("How much harder a monster with this hits than a plain one in the same place: 1.1 is a"
                    + " tenth harder, 1 adds nothing. A rarity's step and a variant's multiply together. Held to 0.25"
                    + " through 10.")
            .add()
            .build();

    @Nullable private Double health;
    @Nullable private Double hits;

    /** The runtime step {@code leaves} authors; {@link Step#NONE} for a file without the group. */
    @Nonnull
    static Step toStep(@Nullable StepLeaves leaves) {
        return leaves == null ? Step.NONE
                : new Step(leaves.health == null ? 1.0 : leaves.health, leaves.hits == null ? 1.0 : leaves.hits);
    }
}
