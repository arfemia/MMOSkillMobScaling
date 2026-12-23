package com.ziggfreed.mmomobscaling.asset;

import javax.annotation.Nullable;

import com.hypixel.hytale.assetstore.AssetExtraInfo;
import com.hypixel.hytale.assetstore.codec.AssetBuilderCodec;
import com.hypixel.hytale.assetstore.map.DefaultAssetMap;
import com.hypixel.hytale.assetstore.map.JsonAssetWithMap;
import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.ziggfreed.common.asset.EditorSchema;
import com.hypixel.hytale.codec.builder.BuilderCodec;

/**
 * The mob-scaling settings, authored as a PROPER Hytale asset codec (Pattern A,
 * {@link AssetBuilderCodec}, PascalCase keys) - the ONE schema authority for the config, exactly
 * like the MMO's {@code WorldRulesAsset}. The jar ships the authoritative defaults as a codec asset
 * ({@code Server/MmoMobScaling/Settings/Default.json}); owners override any key in
 * {@code mods/MmoMobScaling/mob-scaling.json} (the SAME PascalCase codec shape, partial allowed).
 *
 * <p><b>Cohesive knob groups are NESTED sub-objects, not flat prefixed keys</b> (the schema-design
 * rule; a nested group keeps the schema navigable and future-proof - a new party knob lands
 * inside {@code Party} instead of growing a flat 25-key soup). The nested classes each carry
 * their own {@link BuilderCodec} (the {@code QuestGiverAsset.Offset}/{@code Match} pattern):
 * {@link Pace} (how strong every scaled mob is), {@link Party} (the party in front of a mob),
 * {@link Hud} ({@code ZoneHud}) and {@link InspectorHud}.
 *
 * <p><b>Fields are NULLABLE wrappers on purpose, at every nesting level.</b> {@code decodeJson}
 * calls a field's setter ONLY for a key present in the JSON, so decoding the jar Default.json
 * yields all-non-null (authoritative defaults), decoding a partial owner file yields non-null only
 * for owner-set keys - including a partially-filled nested group ({@code "Party": {"Radius": 20}}
 * leaves every other {@code Party} leaf {@code null}) - and {@code MobScalingConfig} folds
 * owner-over-store-over-jar PER LEAF with NO values baked into Java.
 *
 * <p>Decoded SYNCHRONOUSLY at plugin {@code setup()} via {@code CODEC.decodeJson(...)} (the owner
 * body read through the store's own codec, never a hand parser), so the zero-cost registration gate can read
 * {@code Enabled} before {@code LoadedAssetsEvent} would populate an async asset store.
 *
 * <p>Map-shaped content (the rarity ladder, each land's special monsters) is deliberately NOT here:
 * its canonical home is the per-type keyed assets ({@code Rarities/*.json}, {@code Lands/*.json}).
 */
public final class MobScalingSettingsAsset
        implements JsonAssetWithMap<String, DefaultAssetMap<String, MobScalingSettingsAsset>> {

    private String id;
    private AssetExtraInfo.Data data;

    @Nullable private String activePreset;
    @Nullable private Boolean enabled;
    @Nullable private Pace pace;
    @Nullable private Boolean specials;
    @Nullable private Double raritySpawnChance;
    @Nullable private Hud zoneHud;
    @Nullable private InspectorHud inspectorHud;
    @Nullable private Party party;

    public static final AssetBuilderCodec<String, MobScalingSettingsAsset> CODEC = AssetBuilderCodec.builder(
                    MobScalingSettingsAsset.class,
                    MobScalingSettingsAsset::new,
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
            // Which settings preset (a Server/MmoMobScaling/Settings/*.json key) folds over the jar
            // Default at runtime; owner-set here or swapped live via /mobscaling preset. Defaults "Default".
            .append(new KeyedCodec<>("ActivePreset", Codec.STRING, false),
                    (a, v) -> a.activePreset = v, a -> a.activePreset)
            .add()
            // Master toggle: the zero-cost registration gate reads this at setup().
            .append(new KeyedCodec<>("Enabled", Codec.BOOLEAN, false),
                    (a, v) -> a.enabled = v, a -> a.enabled)
            .add()
            // How strong every scaled mob is: the base game's mob times these two numbers.
            .append(new KeyedCodec<>("Pace", Pace.CODEC, false),
                    (a, v) -> a.pace = v, a -> a.pace)
            .documentation("How strong every monster is, as a multiple of the base game's: its health and its hits."
                    + " A rarity's and a variant's Step multiply on top.")
            .add()
            // Whether any mob rolls special at all; a world file has its own switch.
            .append(new KeyedCodec<>("Specials", Codec.BOOLEAN, false),
                    (a, v) -> a.specials = v, a -> a.specials)
            .metadata(EditorSchema.defaultValue(true))
            .documentation("Whether special monsters appear at all. Off, no monster rolls a tier, a variant or a trait"
                    + " in any land; a roaming boss keeps its tier and has no trait. A world file's own Specials wins"
                    + " there.")
            .add()
            // The first land's chance; the other lands write theirs in Lands/*.json.
            .append(new KeyedCodec<>("RaritySpawnChance", Codec.DOUBLE, false),
                    (a, v) -> a.raritySpawnChance = v, a -> a.raritySpawnChance)
            .documentation("The chance that a hostile monster is special in the first land (Emerald_Wilds) and wherever"
                    + " there is no land, 0 to 1, in place of the number the shipped lands file writes. Every other"
                    + " land keeps its own SpecialChance. 0 or less with no Specials beside it switches Specials off.")
            .add()
            // Zone HUD (per-player overlay: the name of the zone the player stands in).
            .append(new KeyedCodec<>("ZoneHud", Hud.CODEC, false),
                    (a, v) -> a.zoneHud = v, a -> a.zoneHud)
            .add()
            // Mob-inspector HUD (per-player overlay: name/rarity/affixes/health of the look-at target).
            .append(new KeyedCodec<>("InspectorHud", InspectorHud.CODEC, false),
                    (a, v) -> a.inspectorHud = v, a -> a.inspectorHud)
            .add()
            // The party in front of a mob: its health grows with the players near it, as the game's dungeon reads it.
            .append(new KeyedCodec<>("Party", Party.CODEC, false),
                    (a, v) -> a.party = v, a -> a.party)
            .add()
            .build();

    public MobScalingSettingsAsset() {
    }

    @Override
    public String getId() {
        return id;
    }

    @Nullable public String getActivePreset() { return activePreset; }
    @Nullable public Boolean getEnabled() { return enabled; }
    @Nullable public Pace getPace() { return pace; }
    @Nullable public Boolean getSpecials() { return specials; }
    @Nullable public Double getRaritySpawnChance() { return raritySpawnChance; }
    @Nullable public Hud getZoneHud() { return zoneHud; }
    @Nullable public InspectorHud getInspectorHud() { return inspectorHud; }
    @Nullable public Party getParty() { return party; }

    /**
     * How strong every scaled mob is, as two multipliers on the base game's own mob. The fold holds each number to
     * {@code StrengthRange.PACE}; the content audit names one written outside it. Every leaf is a NULLABLE wrapper, so
     * a preset, the owner's file or a world file may set one number alone.
     */
    public static final class Pace {
        public static final BuilderCodec<Pace> CODEC = BuilderCodec.builder(Pace.class, Pace::new)
                .append(new KeyedCodec<>("Health", Codec.DOUBLE, false),
                        (p, v) -> p.health = v, p -> p.health)
                .metadata(EditorSchema.defaultValue(1.0))
                .documentation("How much health every monster has: 1 is the base game's, 1.25 is a quarter more. Held to"
                        + " 0.25 through 4. A file that leaves it out keeps the number under it: a world file the"
                        + " server's, the server's own file its preset's.")
                .add()
                .append(new KeyedCodec<>("Damage", Codec.DOUBLE, false),
                        (p, v) -> p.damage = v, p -> p.damage)
                .metadata(EditorSchema.defaultValue(1.0))
                .documentation("How hard every monster hits: 1 is the base game's, 1.25 is a quarter harder. Held to"
                        + " 0.25 through 4. A file that leaves it out keeps the number under it: a world file the"
                        + " server's, the server's own file its preset's.")
                .add()
                .build();

        @Nullable private Double health;
        @Nullable private Double damage;

        @Nullable public Double getHealth() { return health; }
        @Nullable public Double getDamage() { return damage; }
    }

    /**
     * The party in front of a mob, read as Update 7's goblin dungeon reads it: the first time the mob turns on a
     * player, the players standing within {@code Radius} blocks of it are counted once, and a party of exactly two,
     * exactly three, or four and more multiplies its health by that rung. A boss or an elite (CommonLib's boss rule,
     * {@code BossRules}: its {@code Zig_Boss_Or_Elite} group or a {@code ZigRank} tag) is additive per player instead:
     * each counted player past the first adds {@code BossPerPlayer} of its health, up to {@code BossMostPlayers}
     * players. A mob in one of {@code SkipGroups} already grows with the party by itself (the game's dungeon goblins)
     * and is left as it is. Every leaf is a NULLABLE wrapper, so a preset or a world file may fill the group partly.
     */
    public static final class Party {
        public static final BuilderCodec<Party> CODEC = BuilderCodec.builder(Party.class, Party::new)
                .append(new KeyedCodec<>("Enabled", Codec.BOOLEAN, false),
                        (p, v) -> p.enabled = v, p -> p.enabled)
                .documentation("Whether a mob counts the players near it the first time it turns on one of them, and"
                        + " grows its health for a party. Off leaves every mob's health as it spawned.")
                .add()
                .append(new KeyedCodec<>("Radius", Codec.DOUBLE, false),
                        (p, v) -> p.radius = v, p -> p.radius)
                .documentation("How far from the mob, in blocks, a player counts toward its party. A player exactly"
                        + " this far away counts. The game's dungeon counts 40.")
                .add()
                .append(new KeyedCodec<>("TwoPlayers", Codec.DOUBLE, false),
                        (p, v) -> p.twoPlayers = v, p -> p.twoPlayers)
                .documentation("The health multiplier of a mob that counts exactly two players. 1.0 changes nothing.")
                .add()
                .append(new KeyedCodec<>("ThreePlayers", Codec.DOUBLE, false),
                        (p, v) -> p.threePlayers = v, p -> p.threePlayers)
                .documentation("The health multiplier of a mob that counts exactly three players.")
                .add()
                .append(new KeyedCodec<>("FourPlayers", Codec.DOUBLE, false),
                        (p, v) -> p.fourPlayers = v, p -> p.fourPlayers)
                .documentation("The health multiplier of a mob that counts four players or more.")
                .add()
                .append(new KeyedCodec<>("BossPerPlayer", Codec.DOUBLE, false),
                        (p, v) -> p.bossPerPlayer = v, p -> p.bossPerPlayer)
                .documentation("For a boss or an elite, in place of the three multipliers: the share of its health"
                        + " each counted player past the first adds, so 0.2 makes it 1.2 times as tough for two"
                        + " players and 1.6 times for four. 0 leaves bosses alone.")
                .add()
                .append(new KeyedCodec<>("BossMostPlayers", Codec.INTEGER, false),
                        (p, v) -> p.bossMostPlayers = v, p -> p.bossMostPlayers)
                .documentation("For a boss or an elite: the most players it counts. A player past this adds nothing.")
                .add()
                .append(new KeyedCodec<>("SkipGroups", Codec.STRING_ARRAY, false),
                        (p, v) -> p.skipGroups = v, p -> p.skipGroups)
                .metadata(EditorSchema.assetRef("NPCGroup"))
                .documentation("NPC groups whose members already grow with the party by themselves, such as the"
                        + " game's dungeon goblins (Dungeon_Goblin_Pack): they are left as they are, so a party never"
                        + " pays twice. A list you write replaces the shipped one whole.")
                .add()
                .build();

        @Nullable private Boolean enabled;
        @Nullable private Double radius;
        @Nullable private Double twoPlayers;
        @Nullable private Double threePlayers;
        @Nullable private Double fourPlayers;
        @Nullable private Double bossPerPlayer;
        @Nullable private Integer bossMostPlayers;
        @Nullable private String[] skipGroups;

        @Nullable public Boolean getEnabled() { return enabled; }
        @Nullable public Double getRadius() { return radius; }
        @Nullable public Double getTwoPlayers() { return twoPlayers; }
        @Nullable public Double getThreePlayers() { return threePlayers; }
        @Nullable public Double getFourPlayers() { return fourPlayers; }
        @Nullable public Double getBossPerPlayer() { return bossPerPlayer; }
        @Nullable public Integer getBossMostPlayers() { return bossMostPlayers; }
        @Nullable public String[] getSkipGroups() { return skipGroups; }
    }

    /**
     * A screen-anchored HUD overlay: enabled flag + named corner preset + pixel offsets. Positions
     * are the {@code ziggfreed-common ui/hud/HudPosition.parse} corner names (TOP_LEFT | TOP_CENTER | ... | BOTTOM_RIGHT).
     */
    public static class Hud {
        public static final BuilderCodec<Hud> CODEC = BuilderCodec.builder(Hud.class, Hud::new)
                .append(new KeyedCodec<>("Enabled", Codec.BOOLEAN, false),
                        (h, v) -> h.enabled = v, h -> h.enabled)
                .add()
                .append(new KeyedCodec<>("Position", Codec.STRING, false),
                        (h, v) -> h.position = v, h -> h.position)
                .add()
                // Pixel offset from the anchored horizontal edge (or centre shift for a *_CENTER position).
                .append(new KeyedCodec<>("OffsetX", Codec.INTEGER, false),
                        (h, v) -> h.offsetX = v, h -> h.offsetX)
                .add()
                // Pixel offset from the anchored vertical edge (or centre shift for a CENTER_* position).
                .append(new KeyedCodec<>("OffsetY", Codec.INTEGER, false),
                        (h, v) -> h.offsetY = v, h -> h.offsetY)
                .add()
                // Whether the zone card shows at all: the zone's name is what it says, so false hides the card.
                // (Meaningful only on ZoneHud; InspectorHud has its own codec and never decodes this leaf.)
                .append(new KeyedCodec<>("ShowLocationName", Codec.BOOLEAN, false),
                        (h, v) -> h.showLocationName = v, h -> h.showLocationName)
                .add()
                // Lang-key prefix for the friendly BIOME name. Vanilla ships NO biome name key, so this
                // defaults BLANK, and a blank prefix shows no biome line at all (the card names the zone
                // alone; a raw Biome.getName() id is never shown). An owner who authors biome keys sets this
                // (e.g. "mmomobscaling.biome.") with a key for every biome. (Meaningful only on ZoneHud.)
                .append(new KeyedCodec<>("BiomeNameKeyPrefix", Codec.STRING, false),
                        (h, v) -> h.biomeNameKeyPrefix = v, h -> h.biomeNameKeyPrefix)
                .add()
                .build();

        @Nullable protected Boolean enabled;
        @Nullable protected String position;
        @Nullable protected Integer offsetX;
        @Nullable protected Integer offsetY;
        @Nullable protected Boolean showLocationName;
        @Nullable protected String biomeNameKeyPrefix;

        @Nullable public Boolean getEnabled() { return enabled; }
        @Nullable public String getPosition() { return position; }
        @Nullable public Integer getOffsetX() { return offsetX; }
        @Nullable public Integer getOffsetY() { return offsetY; }
        @Nullable public Boolean getShowLocationName() { return showLocationName; }
        @Nullable public String getBiomeNameKeyPrefix() { return biomeNameKeyPrefix; }
    }

    /** The mob-inspector overlay: the shared {@link Hud} anchor plus the crosshair raycast range. */
    public static final class InspectorHud extends Hud {
        public static final BuilderCodec<InspectorHud> CODEC = BuilderCodec
                .builder(InspectorHud.class, InspectorHud::new)
                .append(new KeyedCodec<>("Enabled", Codec.BOOLEAN, false),
                        (h, v) -> h.enabled = v, h -> h.enabled)
                .add()
                .append(new KeyedCodec<>("Position", Codec.STRING, false),
                        (h, v) -> h.position = v, h -> h.position)
                .add()
                .append(new KeyedCodec<>("OffsetX", Codec.INTEGER, false),
                        (h, v) -> h.offsetX = v, h -> h.offsetX)
                .add()
                .append(new KeyedCodec<>("OffsetY", Codec.INTEGER, false),
                        (h, v) -> h.offsetY = v, h -> h.offsetY)
                .add()
                // Crosshair-target search radius in blocks for the inspector raycast.
                .append(new KeyedCodec<>("RangeBlocks", Codec.DOUBLE, false),
                        (h, v) -> h.rangeBlocks = v, h -> h.rangeBlocks)
                .add()
                // Whether the inspector card shows the target mob's generated PORTRAIT
                // (Icons/ModelsGenerated/<role>.png). Default on; a role with no portrait falls back gracefully.
                .append(new KeyedCodec<>("PortraitEnabled", Codec.BOOLEAN, false),
                        (h, v) -> h.portraitEnabled = v, h -> h.portraitEnabled)
                .add()
                .build();

        @Nullable private Double rangeBlocks;
        @Nullable private Boolean portraitEnabled;

        @Nullable public Double getRangeBlocks() { return rangeBlocks; }
        @Nullable public Boolean getPortraitEnabled() { return portraitEnabled; }
    }

}
