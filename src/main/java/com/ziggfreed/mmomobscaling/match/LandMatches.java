package com.ziggfreed.mmomobscaling.match;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import javax.annotation.Nonnull;

import com.hypixel.hytale.server.core.modules.entitystats.asset.EntityStatType;
import com.hypixel.hytale.server.core.universe.world.World;
import com.ziggfreed.common.asset.AbstractKeyedAssetConfig;
import com.ziggfreed.common.damage.onhit.Crits;
import com.ziggfreed.common.grant.GrantFamilies;
import com.ziggfreed.common.grant.StatGrant;
import com.ziggfreed.common.track.TrackPeaks;
import com.ziggfreed.common.track.asset.TrackAsset;
import com.ziggfreed.common.track.asset.TrackConfig;
import com.ziggfreed.common.track.world.TrackWorldRules;
import com.ziggfreed.common.util.ZigScheduler;
import com.ziggfreed.mmomobscaling.MobScalingPlugin;
import com.ziggfreed.mmomobscaling.config.MatchOwnerLayer;
import com.ziggfreed.mmomobscaling.scaling.LandMatch;

/**
 * The one {@link MatchTable} in force: built from the loaded talent trees, asked by the roll ({@link #forMonster}) and
 * by an encounter's boss ({@link #forCompanion}).
 *
 * <p><b>When it is built.</b> First inside the server's boot ({@link #onBoot}, the last listener, so every tree is
 * folded), then again whenever any keyed store is replaced ({@link #refresh}: a track, a pick, a match file, an owner's
 * edit). A build that saw a store move while it read asks for another, and the table is swapped in whole. A build that
 * throws keeps the last table.
 *
 * <p><b>Who waits.</b> {@link #waiting} is true only while a match file is loaded and switched on and the first build
 * has not ended: a monster met then is rolled on the first tick after. The first build ends once, for good, when it
 * finishes, when it throws, when no further one can be scheduled, or when the stores will not hold still
 * ({@link #MOST_FIRST_TRIES}), so no monster waits longer than that; a rebuild never makes one wait.
 */
public final class LandMatches {

    /** How long a rebuild waits after what asked for it, so a run of store loads reads once, in milliseconds. */
    private static final long SETTLE_MS = 250L;

    /** How often the first build is tried over stores that keep moving, before monsters stop waiting for it. */
    private static final int MOST_FIRST_TRIES = 40;

    /** Whether a rebuild is asked for and has not begun. */
    private static final AtomicBoolean ASKED = new AtomicBoolean();

    @Nonnull private static volatile MatchTable table = MatchTable.EMPTY;

    /** Whether the server has booted and this mod is running: before that, nothing is read. */
    private static volatile boolean running;

    /** Whether the first build has ended, one way or another. */
    private static volatile boolean settled;

    /** The builds that found the stores moving before the first one ended; touched by {@link #build} alone. */
    private static int movedTries;

    private LandMatches() {
    }

    /** The server has booted, every store loaded: work the table out here and now. */
    public static void onBoot() {
        running = true;
        build();
    }

    /** This mod was loaded into a server already running, which boots no second time: have the table worked out. */
    public static void onLateStart() {
        running = true;
        refresh();
    }

    /** The mod is stopping: nothing is worked out any more. */
    public static void onShutdown() {
        running = false;
    }

    /**
     * A keyed store was replaced: ask for the table to be worked out again on the library's scheduler. It reads no
     * store, since a store calls it under its own lock; nothing before the server has booted.
     */
    public static void refresh() {
        if (!running || !ASKED.compareAndSet(false, true)) {
            return;
        }
        try {
            ZigScheduler.schedule(LandMatches::build, SETTLE_MS, TimeUnit.MILLISECONDS);
        } catch (RejectedExecutionException e) {
            ASKED.set(false);
            settled = true; // no scheduler (the server is stopping): nobody waits for a build that will not come
        }
    }

    /** Whether a monster met now has to wait for its roll, because the first table is still to come. */
    public static boolean waiting() {
        return !settled && !MatchOwnerLayer.rules().isEmpty();
    }

    /** The match of a monster standing in {@code land} of {@code world}. World thread. */
    @Nonnull
    public static LandMatch forMonster(@Nonnull World world, @Nonnull String land) {
        return table.at(land, false, grantsOf(world));
    }

    /**
     * The match of an encounter's boss standing in {@code land} of {@code world}: the files whose {@code Companions}
     * is false are left out. World thread.
     */
    @Nonnull
    public static LandMatch forCompanion(@Nonnull World world, @Nonnull String land) {
        return table.at(land, true, grantsOf(world));
    }

    /**
     * Whether the match is at work in {@code world}: some land's monsters take a health or a hit factor past 1 there,
     * once the world's own rules have had their say. World thread.
     */
    public static boolean atWork(@Nonnull World world) {
        return table.atWork(grantsOf(world));
    }

    /**
     * Why a monster in {@code land} takes no match, asked only where {@link #forMonster} answers one that
     * {@linkplain LandMatch#changesAnything() changes nothing}.
     */
    @Nonnull
    public static NoMatchReason whyNone(@Nonnull String land) {
        return waiting() ? NoMatchReason.WAITING : table.whyNone(MatchOwnerLayer.rules(), land);
    }

    /** What {@code world}'s own rules let a track's talents grant there, asked as the grants themselves are. */
    @Nonnull
    private static MatchTable.Grants grantsOf(@Nonnull World world) {
        return (stat, track) -> TrackWorldRules.grantsOn(world, StatGrant.KIND, GrantFamilies.ofStat(stat), track.id(),
                track.category());
    }

    private static synchronized void build() {
        // Cleared first, so a change that lands while the trees are read asks for one more reading.
        ASKED.set(false);
        if (!running) {
            settled = true;
            return;
        }
        try {
            long generation = AbstractKeyedAssetConfig.anyStoreGeneration();
            List<String> warnings = new ArrayList<>();
            MatchTable built = generation < 0 ? null
                    : MatchTable.build(MatchOwnerLayer.rules(), LIVE, warnings::add);
            if (built == null || AbstractKeyedAssetConfig.anyStoreGeneration() != generation) {
                refresh();
                if (!settled && ++movedTries >= MOST_FIRST_TRIES) {
                    settled = true;
                    safeWarn("Trained-fighter match: the loaded files kept changing, so monsters are rolled without a"
                            + " match until they stop");
                }
                return;
            }
            warnings.forEach(LandMatches::safeWarn);
            if (!built.equals(table)) {
                table = built;
                built.describe().forEach(LandMatches::safeInfo);
            }
        } catch (Throwable t) {
            safeWarn("Trained-fighter match: the talent trees could not be read, so the last figures stand"
                    + " (none, if this is the first reading): " + t);
        }
        settled = true;
    }

    /** The loaded trees and stats. */
    private static final MatchTable.Peaks LIVE = new MatchTable.Peaks() {

        @Nonnull
        @Override
        public List<MatchTable.Track> grantedByPoints(@Nonnull String stat) {
            return TrackPeaks.grantedByPoints(stat).stream().map(id -> {
                TrackAsset track = TrackConfig.getInstance().live(id);
                return new MatchTable.Track(id, track == null ? null : track.category());
            }).toList();
        }

        @Override
        public double peak(@Nonnull MatchTable.Track track, @Nonnull String stat) {
            return TrackPeaks.peak(track.id(), stat);
        }

        @Override
        public double base(@Nonnull String stat) {
            EntityStatType type = EntityStatType.getAssetMap().getAsset(stat);
            if (type != null) {
                return type.getMax();
            }
            return Crits.DAMAGE_STAT.equalsIgnoreCase(stat) ? Crits.FALLBACK_DAMAGE_PERCENT : 0.0;
        }
    };

    private static void safeInfo(@Nonnull String message) {
        try {
            MobScalingPlugin.LOGGER.atInfo().log(message);
        } catch (Throwable ignored) {
            // log-manager-less JVMs
        }
    }

    private static void safeWarn(@Nonnull String message) {
        try {
            MobScalingPlugin.LOGGER.atWarning().log(message);
        } catch (Throwable ignored) {
            // log-manager-less JVMs
        }
    }
}
