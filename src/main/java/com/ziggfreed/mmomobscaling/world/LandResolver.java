package com.ziggfreed.mmomobscaling.world;

import java.util.concurrent.ConcurrentHashMap;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.builtin.worldgen.chunk.ChunkGenerator;
import com.hypixel.hytale.builtin.worldgen.chunk.ZoneBiomeResult;
import com.hypixel.hytale.builtin.worldgen.zone.Zone;
import com.hypixel.hytale.builtin.worldgen.zone.ZoneDiscoveryConfig;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.util.EventTitleUtil;
import com.ziggfreed.mmomobscaling.config.LandConfig;
import com.ziggfreed.mmomobscaling.config.SpawnScalingSettings;

/**
 * Which land a place is in, read from the base game's own worldgen: the major zone the zone's discovery title
 * carries ({@code Zone.discoveryConfig().zone()}, e.g. {@code Emerald_Wilds}), never a registry of ours.
 *
 * <p>Two answers. {@link #placeAt} is the zone's own, what the zone card names. {@link #landFor} is the land a spawn
 * rolls in, shared by the roll and {@code /mobscaling inspect}: a world file's {@code Land} where it writes one, else
 * the zone's.
 *
 * <p><b>No land</b> ({@link #NO_LAND}) is a world whose generator is not the native {@link ChunkGenerator} (an
 * instance, a flat or custom world), a place with no zone, or a zone whose land is blank or the engine's own
 * placeholder ({@code Void}).
 *
 * <p><b>Memoization:</b> a chunk's land and biome never change for a world seed, so each is read once per world per
 * chunk, at the chunk's centre block. The memo is size-bounded (it clears and refills), and a removed world's is
 * dropped ({@link #onWorldRemoved}). A read that throws answers no land that once and is not remembered, so the next
 * one asks again.
 *
 * <p>Thread-safety: all state is {@link ConcurrentHashMap}s + immutable records; called from the roll, HUD ticks and
 * commands on world threads.
 */
public final class LandResolver {

    /** Per-world chunk-memo bound; on overflow the memo clears and re-fills (never unbounded). */
    private static final int MEMO_MAX_CHUNKS = 65_536;

    /** The land of a place that is in none. */
    public static final String NO_LAND = "";

    private static final LandResolver INSTANCE = new LandResolver();

    @Nonnull
    public static LandResolver get() {
        return INSTANCE;
    }

    private final ConcurrentHashMap<String, WorldMemo> worlds = new ConcurrentHashMap<>();

    private LandResolver() {
    }

    /** A chunk's own land and biome name; each is blank when there is none. */
    public record Place(@Nonnull String land, @Nonnull String biome) {
        static final Place NONE = new Place(NO_LAND, "");
    }

    /**
     * The land a monster at {@code at} rolls in: the world file's {@code Land} where it writes one, whether the place
     * has a position or not, else the zone's own, else {@link #NO_LAND}. Spelled as the land's shipped file spells it.
     */
    @Nonnull
    public String landFor(@Nonnull World world, @Nullable TransformComponent at,
            @Nonnull SpawnScalingSettings settings) {
        String authored = settings.land();
        if (authored != null) {
            return LandConfig.getInstance().spelled(authored);
        }
        return at == null ? NO_LAND : placeAt(world, at).land();
    }

    /** The zone's own land and biome where {@code at} stands, the land spelled as its shipped file spells it. */
    @Nonnull
    public Place placeAt(@Nonnull World world, @Nonnull TransformComponent at) {
        Place place = chunkPlace(world, ChunkUtil.chunkCoordinate(at.getPosition().x),
                ChunkUtil.chunkCoordinate(at.getPosition().z));
        if (place.land().isEmpty()) {
            return place;
        }
        String spelled = LandConfig.getInstance().spelled(place.land());
        return spelled.equals(place.land()) ? place : new Place(spelled, place.biome());
    }

    @Nonnull
    private Place chunkPlace(@Nonnull World world, int chunkX, int chunkZ) {
        try {
            WorldMemo memo = worlds.computeIfAbsent(world.getName(), name -> buildMemo(world));
            if (!memo.hasZones) {
                return Place.NONE;
            }
            long key = (((long) chunkX) << 32) | (chunkZ & 0xFFFFFFFFL);
            Place cached = memo.chunks.get(key);
            if (cached != null) {
                return cached;
            }
            Place place = queryChunk(world, chunkX, chunkZ, memo.seed);
            if (memo.chunks.size() >= MEMO_MAX_CHUNKS) {
                memo.chunks.clear(); // crude but bounded; the memo simply re-fills
            }
            memo.chunks.put(key, place);
            return place;
        } catch (Throwable t) {
            return Place.NONE; // a worldgen hiccup: no land this once, asked again next time
        }
    }

    /** Drop ALL memoized state. */
    public void clearAll() {
        worlds.clear();
    }

    /**
     * Drop one world's memo when the world is removed (the plugin registers this on ziggfreed-common's
     * {@code WorldEvictors}), so an instance world leaves nothing behind and a later world reusing the name builds a
     * fresh memo with its own seed.
     */
    public void onWorldRemoved(@Nonnull String worldName) {
        worlds.remove(worldName);
    }

    /** One world's immutable memo context: whether its generator has zones, its seed, its chunks' places. */
    private static final class WorldMemo {
        final boolean hasZones;
        final int seed;
        final ConcurrentHashMap<Long, Place> chunks = new ConcurrentHashMap<>();

        WorldMemo(boolean hasZones, int seed) {
            this.hasZones = hasZones;
            this.seed = seed;
        }
    }

    @Nonnull
    private static WorldMemo buildMemo(@Nonnull World world) {
        return new WorldMemo(world.getChunkStore().getGenerator() instanceof ChunkGenerator,
                (int) world.getWorldConfig().getSeed());
    }

    @Nonnull
    private static Place queryChunk(@Nonnull World world, int chunkX, int chunkZ, int seed) {
        if (!(world.getChunkStore().getGenerator() instanceof ChunkGenerator generator)) {
            return Place.NONE;
        }
        ZoneBiomeResult result = generator.getZoneBiomeResultAt(seed, centerBlock(chunkX), centerBlock(chunkZ));
        if (result == null) {
            return Place.NONE;
        }
        Zone zone = result.getZoneResult() == null ? null : result.getZoneResult().getZone();
        ZoneDiscoveryConfig discovery = zone == null ? null : zone.discoveryConfig();
        String biome = result.getBiome() == null ? null : result.getBiome().getName();
        return new Place(landOf(discovery == null ? null : discovery.zone()), biome == null ? "" : biome);
    }

    /** The land a zone's discovery title names; {@link #NO_LAND} for a blank one or the engine's placeholder. */
    @Nonnull
    private static String landOf(@Nullable String title) {
        return title == null || title.isBlank() || title.trim().equalsIgnoreCase(EventTitleUtil.DEFAULT_ZONE)
                ? NO_LAND : title.trim();
    }

    /** The centre block coordinate of a chunk axis (chunks are {@code ChunkUtil.SIZE} = 32 blocks). */
    private static int centerBlock(int chunkCoord) {
        return (chunkCoord << ChunkUtil.BITS) + (ChunkUtil.SIZE / 2);
    }
}
