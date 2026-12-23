package com.ziggfreed.mmomobscaling.config;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.google.gson.JsonObject;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.codec.util.RawJsonReader;
import com.hypixel.hytale.logger.HytaleLogger;
import com.ziggfreed.mmomobscaling.asset.LandAsset;

/**
 * The OWNER layer of the land files: {@code mods/MmoMobScaling/lands/<Land>.json}, one file per land, scanned into
 * {@link LandConfig#mergeOwnerLayer} so a server owner changes a land without a content pack. The folder follows the
 * {@code worlds/} convention ({@link OwnerFiles}: the filename stem is the id, a bare {@link LandAsset} body is
 * canonical, a {@code Payload} wrapper is peeled, a {@code README.txt} is seeded), and a file lays out like a shipped
 * {@code Server/MmoMobScaling/Lands/<Land>.json}, so one copies over verbatim.
 *
 * <p><b>An owner file overlays the shipped file of the same land per leaf.</b> One holding only
 * {@code {"SpecialChance": 0.3}} keeps that land's shipped {@code Tiers}; a written {@code Tiers} replaces the shipped
 * one whole. Delete a file and the shipped land stands again. The layer refolds on the land store's
 * {@code LoadedAssetsEvent} and after a save from the admin page ({@link MobScalingOwnerWriter#saveLand}).
 */
public final class LandOwnerLayer {

    /** Body of the seeded owner-dir readme: what goes in this folder and how it layers. */
    private static final String README_TEXT = """
            Ziggfreed's Mob Scaling - special monsters by land
            ==================================================

            One file per land. The filename (without .json) is the land's own name in the game:
            Emerald_Wilds, Howling_Sands, Whisperfrost_Frontiers, Devastated_Lands or Oceans. The
            body uses the same keys as the shipped files under Server/MmoMobScaling/Lands/:

              {
                "SpecialChance": 0.15,
                "Tiers": { "Rare": 75, "Epic": 25, "Legendary": 0 }
              }

            Key points:
              - "SpecialChance" is how many of the land's hostile monsters are special, from 0 to 1.
                0.15 is 15 in 100.
              - "Tiers" splits the special ones between the tiers. The numbers count against each
                other: 75 and 25 give three Rare for every Epic. A tier you leave out never appears.
              - A file OVERRIDES the shipped one key by key: a file holding only "SpecialChance"
                keeps the land's "Tiers". A "Tiers" you write replaces the shipped one whole.
              - Emerald_Wilds also covers every place that is in no land, and every land with no file
                of its own.
              - One world can have its own: set "Land", "SpecialChance" or "Tiers" in a file under
                the worlds folder.
              - Delete a file to get the shipped land back.
              - Changes are picked up on server restart, or immediately when saved from
                /mobscaling ui.

            This readme is regenerated when absent and is ignored by the loader (only *.json files
            in this folder are read).
            """;

    /** Same guarded-logger pattern as {@link MobScalingConfig}. */
    @Nullable private static final HytaleLogger LOGGER = initLogger();

    @Nullable
    private static HytaleLogger initLogger() {
        try {
            return HytaleLogger.forEnclosingClass();
        } catch (Throwable t) {
            return null;
        }
    }

    private static final LandOwnerLayer INSTANCE = new LandOwnerLayer();

    @Nonnull
    public static LandOwnerLayer getInstance() {
        return INSTANCE;
    }

    /** Owner-dir path ({@code mods/MmoMobScaling/lands}); {@code null} = no owner layer (tests). */
    @Nullable private Path ownerDir;

    private LandOwnerLayer() {
    }

    /**
     * The scanned owner directory; {@code null} = none. Setting a non-null dir SCAFFOLDS it (folder + readme) so a
     * fresh install shows the folder the docs point at; it does not scan ({@link #refold()} does).
     */
    public void setOwnerDir(@Nullable Path ownerDir) {
        this.ownerDir = ownerDir;
        if (ownerDir != null) {
            OwnerFiles.ensureDir(ownerDir, README_TEXT, LandOwnerLayer::warn);
        }
    }

    /**
     * The owner file for {@code land}: the one the scan reads for it however it is spelled, else the path a new one is
     * created at; {@code null} with no owner dir.
     */
    @Nullable
    Path ownerFileFor(@Nonnull String land) {
        Path dir = this.ownerDir;
        return dir == null ? null : OwnerFiles.resolveFile(dir, land, LandOwnerLayer::warn);
    }

    /**
     * An owner land file as a save has to know it ({@link OwnerFiles#readBody}); {@code null} and a warning when it does
     * not read, or reads and is no land file, since the scan skips it and a save into it would change nothing.
     */
    @Nullable
    static OwnerFiles.Body readBody(@Nonnull String land, @Nonnull Path file) {
        OwnerFiles.Body body = OwnerFiles.readBody(file, LandOwnerLayer::warn);
        return body == null || decode(land, body.json()) == null ? null : body;
    }

    /** Re-scan the owner dir and publish its files as the owner layer; with no dir the layer is published empty. */
    public synchronized void refold() {
        Path dir = this.ownerDir;
        Map<String, LandAsset> layer = new LinkedHashMap<>();
        if (dir != null) {
            OwnerFiles.scanJsonBodies(dir, LandOwnerLayer::warn).forEach((id, body) -> {
                LandAsset file = decode(id, body);
                if (file != null) {
                    layer.put(id, file);
                }
            });
        }
        LandConfig.getInstance().mergeOwnerLayer(layer);
    }

    /** One owner body through {@code LandAsset.CODEC}; {@code null} + a warning when it does not decode. */
    @Nullable
    private static LandAsset decode(@Nonnull String id, @Nonnull JsonObject body) {
        try {
            return LandAsset.CODEC.decodeJson(RawJsonReader.fromJsonString(body.toString()), new ExtraInfo());
        } catch (Exception e) {
            warn("land '" + id + "' is malformed and was skipped: " + e.getMessage());
            return null;
        }
    }

    /** Guarded warn (own logger, unit-JVM safe - the MobScalingConfig pattern). */
    private static void warn(@Nonnull String message) {
        if (LOGGER == null) {
            return;
        }
        try {
            LOGGER.atWarning().log("[LandOwnerLayer] " + message);
        } catch (Throwable ignored) {
            // log-manager-less unit JVM
        }
    }
}
