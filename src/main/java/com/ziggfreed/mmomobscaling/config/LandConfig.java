package com.ziggfreed.mmomobscaling.config;

import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.ziggfreed.mmomobscaling.asset.LandAsset;
import com.ziggfreed.mmomobscaling.world.LandTable;

/**
 * Every land's {@link LandTable}, folded from the land files: the shipped ones (jar and pack, the engine's own
 * replace by id) and the owner's ({@link LandOwnerLayer}). Keyed on both sides by {@link OwnerFiles#idKey}, so a
 * land, a pack's file and an owner's file meet at one entry however each is spelled.
 *
 * <p><b>The first land stands in.</b> {@link #FIRST_LAND}'s table is what a leaf a land's files leave out reads, and
 * the whole table where there is no land or no file covers it. It folds, weakest first: its shipped file, the
 * settings' {@code RaritySpawnChance} where an owner or the active preset writes one
 * ({@link #setFirstLandChance}, pushed by {@link MobScalingConfig}), then the owner's own file for it.
 *
 * <p>The tables are rebuilt whole on every change and swapped in one write, so a spawn reads one map, no lock. A
 * world file's own {@code SpecialChance} and {@code Tiers} are laid over by {@link #tableFor}.
 */
public final class LandConfig {

    /** The land a new player starts in: its table stands in wherever no other is written. */
    public static final String FIRST_LAND = "Emerald_Wilds";

    private static final String FIRST_KEY = OwnerFiles.idKey(FIRST_LAND);

    private static final LandConfig INSTANCE = new LandConfig();

    @Nonnull
    public static LandConfig getInstance() {
        return INSTANCE;
    }

    /** The shipped files, by id key; each keeps the spelling its file has. */
    @Nonnull private Map<String, Shipped> shipped = Map.of();

    /** The owner's files, by id key. */
    @Nonnull private Map<String, LandAsset> owned = Map.of();

    /** The settings' {@code RaritySpawnChance}; {@code null} when no layer writes one. */
    @Nullable private Double firstLandChance;

    @Nonnull private volatile Folded folded = new Folded(LandTable.NONE, Map.of(), Map.of());

    private record Shipped(@Nonnull String spelling, @Nonnull LandAsset asset) {
    }

    /**
     * @param first     the first land's table
     * @param tables    every covered land's, by id key
     * @param spellings a shipped land's id as its file spells it, by id key
     */
    private record Folded(@Nonnull LandTable first, @Nonnull Map<String, LandTable> tables,
            @Nonnull Map<String, String> spellings) {
    }

    private LandConfig() {
    }

    /** Publish the loaded store (jar and pack, merged by the engine), by file id. */
    public synchronized void mergePackLayer(@Nonnull Map<String, LandAsset> layer) {
        Map<String, Shipped> keyed = new LinkedHashMap<>();
        layer.forEach((id, asset) -> {
            if (asset != null) {
                keyed.put(OwnerFiles.idKey(id), new Shipped(id, asset));
            }
        });
        this.shipped = keyed;
        rebuild();
    }

    /** Publish the owner's files, by id key. */
    synchronized void mergeOwnerLayer(@Nonnull Map<String, LandAsset> layer) {
        this.owned = new LinkedHashMap<>(layer);
        rebuild();
    }

    /** The settings' {@code RaritySpawnChance} as folded; {@code null} when neither the owner nor the preset writes it. */
    synchronized void setFirstLandChance(@Nullable Double chance) {
        this.firstLandChance = chance;
        rebuild();
    }

    /** Whether any land file has loaded at all; none does while the mod is off. */
    public boolean hasLands() {
        return !folded.tables().isEmpty();
    }

    /** Whether a shipped or an owner file is written for {@code land}. */
    public boolean covers(@Nonnull String land) {
        return folded.tables().containsKey(OwnerFiles.idKey(land));
    }

    /**
     * {@code land} as its shipped file spells it, else as given. The base game's name lookup is exact, so a land
     * written in another case still finds its name; an owner's file name is lower-cased and never answers here.
     */
    @Nonnull
    public String spelled(@Nonnull String land) {
        String spelling = folded.spellings().get(OwnerFiles.idKey(land));
        return spelling == null ? land : spelling;
    }

    /** The table of {@code land}; the first land's when it is blank or no file covers it. */
    @Nonnull
    public LandTable table(@Nonnull String land) {
        Folded now = this.folded;
        LandTable table = land.isBlank() ? null : now.tables().get(OwnerFiles.idKey(land));
        return table == null ? now.first() : table;
    }

    /** The table of {@code land} in a world: its own {@code SpecialChance} and {@code Tiers} each win over the land's. */
    @Nonnull
    public LandTable tableFor(@Nonnull String land, @Nonnull SpawnScalingSettings settings) {
        return table(land).with(settings.specialChance(), settings.tiers());
    }

    /** Every covered land's table, by id key: what the content audit reads. */
    @Nonnull
    public Map<String, LandTable> tables() {
        return folded.tables();
    }

    /**
     * Every land file as authored, by the name to call it in a warning, the shipped ones first. The content audit reads
     * the raw numbers here, since the fold holds each to its bounds.
     */
    @Nonnull
    public synchronized Map<String, LandAsset> layers() {
        Map<String, LandAsset> layers = new LinkedHashMap<>();
        shipped.values().forEach(file -> layers.put("land '" + file.spelling() + "'", file.asset()));
        owned.forEach((key, file) -> layers.put("owner file lands/" + key + ".json", file));
        return layers;
    }

    /** The owner's own file for {@code land}, as authored; {@code null} when there is none, or it does not load. */
    @Nullable
    public synchronized LandAsset ownerFile(@Nonnull String land) {
        return owned.get(OwnerFiles.idKey(land));
    }

    /** What the owner's file for {@code land} is laid over: the table the land has for each leaf that file leaves out. */
    @Nonnull
    public synchronized LandTable beneathOwner(@Nonnull String land) {
        return beneath(OwnerFiles.idKey(land), folded.first());
    }

    private void rebuild() {
        LandTable first = overlay(beneath(FIRST_KEY, LandTable.NONE), owned.get(FIRST_KEY));
        Map<String, LandTable> tables = new HashMap<>();
        Map<String, String> spellings = new HashMap<>();
        shipped.forEach((key, file) -> spellings.put(key, file.spelling()));
        Set<String> covered = new HashSet<>(shipped.keySet());
        covered.addAll(owned.keySet());
        for (String key : covered) {
            tables.put(key, key.equals(FIRST_KEY) ? first : overlay(beneath(key, first), owned.get(key)));
        }
        this.folded = new Folded(first, Map.copyOf(tables), Map.copyOf(spellings));
    }

    /**
     * The layers under an owner's file: the first land's shipped file with the settings' chance over it, or another
     * land's shipped file over the whole first land.
     */
    @Nonnull
    private LandTable beneath(@Nonnull String key, @Nonnull LandTable first) {
        Shipped file = shipped.get(key);
        LandAsset asset = file == null ? null : file.asset();
        return key.equals(FIRST_KEY) ? overlay(LandTable.NONE, asset).with(firstLandChance, null)
                : overlay(first, asset);
    }

    @Nonnull
    private static LandTable overlay(@Nonnull LandTable base, @Nullable LandAsset file) {
        return file == null ? base : base.with(file.getSpecialChance(), file.getTiers());
    }
}
