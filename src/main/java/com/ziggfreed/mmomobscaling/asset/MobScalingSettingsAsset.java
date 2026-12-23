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
 * {@link Pace} (how strong every scaled mob is), {@link Party} (a roaming boss's extra health for a group),
 * {@link Hud} ({@code ZoneHud}) and {@link InspectorHud}.
 *
 * <p><b>Fields are NULLABLE wrappers on purpose, at every nesting level.</b> {@code decodeJson}
 * calls a field's setter ONLY for a key present in the JSON, so decoding the jar Default.json
 * yields all-non-null (authoritative defaults), decoding a partial owner file yields non-null only
 * for owner-set keys - including a partially-filled nested group ({@code "Party": {"BossPerPlayer": 0.3}}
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
                    + " A rarity's and a variant's Step multiply on top, and so does a loaded match file's share for"
                    + " the land.")
            .add()
            // Whether any mob rolls special at all; a world file has its own switch.
            .append(new KeyedCodec<>("Specials", Codec.BOOLEAN, false),
                    (a, v) -> a.specials = v, a -> a.specials)
            .metadata(EditorSchema.defaultValue(true))
            .documentation("Whether special monsters appear at all. Off, no monster rolls a tier, a variant or an affix"
                    + " in any land; a roaming boss keeps its tier and has no affix. A world file's own Specials wins"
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
            // A roaming boss's health grows with the players who have hurt it; no other mob's does.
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
     * How a roaming boss grows with the players fighting it: each player past the first who has hurt it adds
     * {@code BossPerPlayer} of its health, up to {@code BossMostPlayers} players. No other mob reads it. The fold holds
     * the share to {@code StrengthRange.BOSS_PER_PLAYER} and the count to 1 or more; the content audit names one written
     * outside. Every leaf is a NULLABLE wrapper, so a preset or a world file may fill the group partly.
     */
    public static final class Party {
        public static final BuilderCodec<Party> CODEC = BuilderCodec.builder(Party.class, Party::new)
                .append(new KeyedCodec<>("Enabled", Codec.BOOLEAN, false),
                        (p, v) -> p.enabled = v, p -> p.enabled)
                .documentation("Whether a roaming boss gains health for each further player who hurts it. Off, it keeps"
                        + " the health one player meets. No other monster ever grows for a group.")
                .add()
                .append(new KeyedCodec<>("BossPerPlayer", Codec.DOUBLE, false),
                        (p, v) -> p.bossPerPlayer = v, p -> p.bossPerPlayer)
                .documentation("The share of its health each player past the first adds to a roaming boss: 0.2 makes it"
                        + " 1.2 times as tough for two players and 1.6 times for four. 0 adds nothing. Held to 0"
                        + " through 1. A file that leaves it out keeps the number under it.")
                .add()
                .append(new KeyedCodec<>("BossMostPlayers", Codec.INTEGER, false),
                        (p, v) -> p.bossMostPlayers = v, p -> p.bossMostPlayers)
                .documentation("The most players a roaming boss counts, the first included. A player past this adds"
                        + " nothing. Under 1 reads as 1, and 1 means the boss never grows.")
                .add()
                .build();

        @Nullable private Boolean enabled;
        @Nullable private Double bossPerPlayer;
        @Nullable private Integer bossMostPlayers;

        @Nullable public Boolean getEnabled() { return enabled; }
        @Nullable public Double getBossPerPlayer() { return bossPerPlayer; }
        @Nullable public Integer getBossMostPlayers() { return bossMostPlayers; }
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
