package com.ziggfreed.mmomobscaling.i18n;

import java.util.Locale;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.server.core.Message;
import com.ziggfreed.common.i18n.LangCatalog;

/**
 * Turns a raw native worldgen BIOME id into a CLIENT-resolved display {@link Message}, and a land into the key of its
 * word ({@link #landWordKey}). A pure, thread-safe factory
 * (only builds server-side Message objects; the client resolves them in the viewer's locale). A land's name needs
 * none of this: ziggfreed-common's {@code NativeNames.zoneNameMsg} reads the base game's own.
 *
 * <p>Vanilla ships NO biome name key ({@code server.map.biome.*} does not exist; {@code /zone}
 * prints the raw id), and a prettified id ("Ocean1", "Forest Birch Trork") is worldgen's label, not a name a
 * player should read. So {@link #biomeName} answers a biome only under an authored key family: with the
 * default BLANK {@code BiomeNameKeyPrefix} the zone card shows the land alone, and an owner who authors biome
 * keys sets the prefix to show them.
 *
 * <p>The prefix lives on the {@code ZoneHud} settings group ({@code MobScalingConfig.getBiomeNameKeyPrefix()}), so the resolution is codec-driven, not hardcoded.
 */
public final class LocationNameResolver {

    private static final String LAND_WORD_PREFIX = "mmomobscaling.mmo.land.";

    private LocationNameResolver() {
    }

    /**
     * The biome's display name, or {@code null} when there is none to show: a blank {@code biomeId} (no biome
     * here) or a blank {@code keyPrefix} (no authored key family, the shipped default) shows no biome at all,
     * never the raw id; otherwise a nested {@code Message.translation(keyPrefix + biomeId)}, client-resolved.
     */
    @Nullable
    public static Message biomeName(@Nonnull String biomeId, @Nonnull String keyPrefix) {
        if (biomeId.isBlank() || keyPrefix.isBlank()) {
            return null;
        }
        return Message.translation(keyPrefix + biomeId);
    }

    /**
     * The key of the one word for how hard {@code land} is ({@code mmomobscaling.mmo.land.<land>}, lower-cased);
     * {@code null} for no land or one with no word. That file loads without a match too, so a caller asks
     * {@code LandMatches.atWork} first.
     */
    @Nullable
    public static String landWordKey(@Nonnull String land) {
        String key = LAND_WORD_PREFIX + land.toLowerCase(Locale.ROOT);
        return !land.isBlank() && LangCatalog.has(key) ? key : null;
    }
}
