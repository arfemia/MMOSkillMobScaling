package com.ziggfreed.mmomobscaling.config;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.bson.BsonArray;
import org.bson.BsonBoolean;
import org.bson.BsonDocument;
import org.bson.BsonDouble;
import org.bson.BsonString;
import org.bson.BsonValue;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.codec.util.RawJsonReader;
import com.hypixel.hytale.logger.HytaleLogger;
import com.ziggfreed.common.asset.OwnerLayerReader;
import com.ziggfreed.common.factor.ModGates;
import com.ziggfreed.common.owner.OwnerFileBinding;
import com.ziggfreed.common.progress.gate.GateSpec;
import com.ziggfreed.mmomobscaling.asset.CasterRosterAsset;
import com.ziggfreed.mmomobscaling.caster.CasterEntry;
import com.ziggfreed.mmomobscaling.caster.CasterRoster;

/**
 * The OWNER layer of the NPC caster rosters: {@code mods/MmoMobScaling/casters/<id>.json}, one file per
 * roster, scanned into {@link CasterRosterConfig#mergeOwnerLayer} so a server owner switches a roster on
 * or off, or adds one, without a content pack. The folder follows the {@code lands/} convention
 * exactly ({@link OwnerFiles}: the filename stem is the id, a bare {@code CasterRosterAsset} body is
 * canonical, a {@code Payload} wrapper is peeled, a {@code README.txt} is seeded), and a file lays out
 * like a shipped {@code Server/MmoMobScaling/CasterRosters/<id>.json}, so one copies over verbatim.
 *
 * <p><b>An owner file overlays the same-id shipped roster PER LEAF</b>
 * ({@link CasterRosterAsset#overlayOn}): {@code demo_boss_caster.json} holding only
 * {@code {"Enabled": true}} switches the shipped example on and keeps its {@code Role} and
 * {@code Abilities}; an authored {@code Abilities} replaces the shipped list whole. A file naming an id
 * nothing ships must carry its own {@code Role}, and one that does not is skipped with a warning. Delete a
 * file and the shipped roster stands again on the next refold. The layer refolds on the caster store's
 * {@code LoadedAssetsEvent}, once the shipped rosters a partial file inherits from have landed.
 *
 * <p><b>The owner form's file.</b> The Mob Scaling owner form {@code Mmoscaling_Casters} ({@code /zigadmin}) writes one
 * more owner file, {@code mods/MmoMobScaling/casters.json}, a map from a roster id to the leaves it changes
 * ({@code {"Demo_Boss_Caster": {"Enabled": true}}}), because a form edits one file and this folder is many. It is
 * laid over the folder's result per leaf, so a form save wins over a hand-written file of the same roster. A roster's
 * {@code Abilities} list is edited one ability at a time by the Caster Abilities form, through the rows of this file
 * ({@code MmoMobScaling/casters.json#Abilities}), and written whole.
 */
public final class CasterOwnerLayer {

    /** Body of the seeded owner-dir readme: what goes in this folder and how it layers. */
    private static final String README_TEXT = """
            Ziggfreed's Mob Scaling - caster rosters
            ========================================

            One file per roster. The filename (without .json) is the roster id, and the body uses the
            same keys as the shipped rosters under Server/MmoMobScaling/CasterRosters/.

            The mod ships one example, Demo_Boss_Caster, switched off. It needs MMO Skill Tree: on a
            server without that mod the example is not there, and a file named after it does
            nothing. With it on, the Ember Dragon casts Fireball and an ice ball and dodges now and
            then. To switch it on, save this as demo_boss_caster.json in this folder:

              {
                "Enabled": true
              }

            Key points:
              - A file named after a shipped roster OVERRIDES it key by key: a file holding only
                "Enabled" keeps the shipped "Role" and "Abilities". An "Abilities" list you write
                replaces the shipped list whole.
              - "Enabled": false switches a roster off, shipped or yours. A mob it would have armed
                falls to any other roster that matches it.
              - A file with a new name is a new roster and must carry "Role" (one of "Id" for one
                mob role or "Glob" for a family) and its "Abilities".
              - Delete a file to get the shipped roster back.
              - Changes are picked up on server restart.

            This readme is regenerated when absent and is ignored by the loader (only *.json files
            in this folder are read).
            """;

    /**
     * The hash {@link OwnerFiles#ensureDir(Path, String, String, java.util.function.Consumer)} knows the 1.2 releases'
     * readme by: an owner who left it as it was gets the text above.
     */
    private static final String README_1_2 = "7e89536a88bd5eeb151ea10dee86c62ddb9167122fbaa9fa8dc9c8fbefbefbdf";

    /** Same guarded-logger pattern as {@link MobScalingConfig} (this class is unit-tested). */
    @Nullable private static final HytaleLogger LOGGER = initLogger();

    @Nullable
    private static HytaleLogger initLogger() {
        try {
            return HytaleLogger.forEnclosingClass();
        } catch (Throwable t) {
            return null;
        }
    }

    private static final CasterOwnerLayer INSTANCE = new CasterOwnerLayer();

    @Nonnull
    public static CasterOwnerLayer getInstance() {
        return INSTANCE;
    }

    /** Owner-dir path ({@code mods/MmoMobScaling/casters}); {@code null} = no owner layer (tests). */
    @Nullable private Path ownerDir;

    /** Ids the owner dir published this refold (id keys), for the boot line's count. */
    @Nonnull private volatile Set<String> ownerIds = Set.of();

    private CasterOwnerLayer() {
    }

    /**
     * The scanned owner directory; {@code null} = none. Setting a non-null dir SCAFFOLDS it (folder +
     * readme) so a fresh install shows the folder the docs point at; it does not scan. Call
     * {@link #refold()} once the shipped rosters a partial file inherits from are loaded.
     */
    public void setOwnerDir(@Nullable Path ownerDir) {
        this.ownerDir = ownerDir;
        if (ownerDir != null) {
            OwnerFiles.ensureDir(ownerDir, README_TEXT, README_1_2, CasterOwnerLayer::warn);
        }
    }

    @Nullable
    public Path getOwnerDir() {
        return ownerDir;
    }

    /** Ids whose roster the owner dir published this refold (id keys). */
    @Nonnull
    public Set<String> ownerAuthoredIds() {
        return ownerIds;
    }

    /**
     * Re-scan the owner dir, overlay each file per leaf on the same-id shipped roster
     * ({@link CasterRosterConfig#packRoster}), and publish the result as the owner layer. With no owner
     * dir the layer is published EMPTY, so a dropped dir folds back to the shipped rosters. The caller
     * rebuilds {@code roster/Rosters} after it.
     *
     * <p>An entry over a shipped roster the mod gate refused goes with that roster, whatever it writes, and one whose
     * own {@code Requires} names a missing mod takes its roster out; each is counted in the store's owner drop line.
     */
    public synchronized void refold() {
        CasterRosterConfig config = CasterRosterConfig.getInstance();
        Map<String, String> refused = new HashMap<>();
        config.packModGateRefused().forEach((id, mod) -> refused.put(OwnerFiles.idKey(id), mod));
        Map<String, String> gatedOut = new LinkedHashMap<>();
        List<String> dropped = new ArrayList<>();
        Map<String, CasterRoster> layer = new LinkedHashMap<>();
        for (Map.Entry<String, JsonObject> e : ownerEntries()) {
            String key = e.getKey();
            if (refused.containsKey(key)) {
                dropped.add(refused.get(key));
                continue;
            }
            CasterRosterAsset asset = decode(key, e.getValue());
            String missing = asset == null ? null : GateSpec.missingMod(asset.requires());
            if (missing != null) {
                refused.put(key, missing);
                gatedOut.put(key, missing);
                dropped.add(missing);
                layer.remove(key);
                continue;
            }
            CasterRoster below = layer.containsKey(key) ? layer.get(key) : config.packRoster(key);
            CasterRoster roster = asset == null ? null : overlay(key, asset, below);
            if (roster != null) {
                layer.put(key, roster);
            }
        }
        this.ownerIds = Collections.unmodifiableSet(new LinkedHashSet<>(layer.keySet()));
        config.mergeOwnerLayer(layer, gatedOut);
        ModGates.reportOwnerOverrides(CasterRosterConfig.MOD_GATE_STORE, dropped);
    }

    /** Every owner entry by id key, in the order they are laid: the folder's files, then the owner form's file. */
    @Nonnull
    private List<Map.Entry<String, JsonObject>> ownerEntries() {
        Path dir = this.ownerDir;
        List<Map.Entry<String, JsonObject>> entries = new ArrayList<>();
        if (dir != null) {
            entries.addAll(OwnerFiles.scanJsonBodies(dir, CasterOwnerLayer::warn).entrySet());
        }
        Path formFile = formFile();
        JsonObject formRoot = formFile == null ? null : OwnerLayerReader.readEntries("mobscaling", formFile);
        if (formRoot != null) {
            for (Map.Entry<String, JsonElement> e : formRoot.entrySet()) {
                if (!e.getKey().startsWith("$") && e.getValue().isJsonObject()) {
                    entries.add(Map.entry(OwnerFiles.idKey(e.getKey()), e.getValue().getAsJsonObject()));
                }
            }
        }
        return entries;
    }

    /** The owner form's file, {@code casters.json} beside the roster folder; null with no owner dir (tests). */
    @Nullable
    private Path formFile() {
        Path dir = this.ownerDir;
        return dir == null ? null : dir.resolveSibling(FORM_FILE);
    }

    /** The owner file's name the owner form writes, beside {@code mob-scaling.json}. */
    public static final String FORM_FILE = "casters.json";

    /** The owner file's id as an owner form names it: its path under {@code mods/}. */
    public static final String BINDING = "MmoMobScaling/" + FORM_FILE;

    /**
     * The binding the owner form writes through (registered once at setup): the form's file, id-keyed, one entry per
     * roster, written through the roster store's own entry writer and read back by a refold of the layer. A roster
     * reads as {@code Enabled} and {@code Role} ({@code Id} or {@code Glob}), what a form can address.
     */
    @Nonnull
    public static OwnerFileBinding binding(@Nonnull Runnable rebuild) {
        CasterRosterConfig config = CasterRosterConfig.getInstance();
        Supplier<Path> file = () -> {
            Path dir = INSTANCE.ownerDir;
            return dir != null ? dir.resolveSibling(FORM_FILE) : Paths.get("mods", "MmoMobScaling", FORM_FILE);
        };
        OwnerFileBinding.Entries entries = new OwnerFileBinding.Entries() {
            @Override
            @Nonnull
            public List<String> ids() {
                List<String> out = new ArrayList<>();
                for (CasterRoster roster : config.all().values()) {
                    out.add(roster.id());
                }
                return out;
            }

            @Override
            public boolean hasBelow(@Nonnull String id) {
                return config.packRoster(id) != null;
            }

            @Override
            @Nullable
            public BsonDocument resolved(@Nonnull String id) {
                CasterRoster roster = config.resolve(id);
                return roster == null ? null : document(roster);
            }

            @Override
            @Nullable
            public BsonDocument belowResolved(@Nonnull String id) {
                CasterRoster below = config.packRoster(id);
                return below == null ? null : document(below);
            }

            @Override
            @Nullable
            public String refuses(@Nonnull String id, @Nonnull BsonDocument candidate) {
                return refusal(candidate);
            }

            @Override
            public boolean accepts(@Nullable String id) {
                return config.acceptsOwnerEntryId(id);
            }

            @Override
            public boolean put(@Nonnull Path path, @Nonnull String id, @Nonnull Map<String, Object> leaves) {
                return config.putOwnerLeaves(path, id, leaves);
            }

            @Override
            public boolean remove(@Nonnull Path path, @Nonnull String id) {
                return config.removeOwnerEntry(path, id);
            }
        };
        return OwnerFileBinding.builder(BINDING, file)
                .entries(entries)
                .below((entry, path) -> {
                    CasterRoster below = entry == null ? null : config.packRoster(entry);
                    return below == null ? null : leafOf(document(below), path);
                })
                .reload(() -> {
                    INSTANCE.refold();
                    rebuild.run();
                })
                .build();
    }

    /** The boolean or string leaf at a dotted path of {@code doc}; null when absent. */
    @Nullable
    private static Object leafOf(@Nonnull BsonDocument doc, @Nonnull String path) {
        BsonValue cursor = doc;
        for (String part : path.split("[.]")) {
            if (cursor == null || !cursor.isDocument()) {
                return null;
            }
            cursor = cursor.asDocument().get(part);
        }
        if (cursor == null) {
            return null;
        }
        return cursor.isBoolean() ? (Object) cursor.asBoolean().getValue()
                : cursor.isString() ? cursor.asString().getValue() : null;
    }

    /** A roster as the leaves a form addresses: {@code Enabled}, and {@code Role.Id} or {@code Role.Glob}. */
    @Nonnull
    static BsonDocument document(@Nonnull CasterRoster roster) {
        BsonDocument doc = leavesOf(roster);
        BsonArray abilities = new BsonArray();
        for (CasterEntry entry : roster.abilities()) {
            abilities.add(abilityDocument(entry));
        }
        if (!abilities.isEmpty()) {
            doc.put("Abilities", abilities);
        }
        return doc;
    }

    /** One ability as the file spells it, so a form over the list of rows reads and writes the same shape. */
    @Nonnull
    private static BsonDocument abilityDocument(@Nonnull CasterEntry entry) {
        BsonDocument row = new BsonDocument();
        if (entry.abilityId() != null) {
            row.put("AbilityId", new BsonString(entry.abilityId()));
        }
        if (entry.nativeChain() != null) {
            row.put("NativeChain", new BsonString(entry.nativeChain()));
        }
        if (!entry.rarities().isEmpty()) {
            BsonArray rarities = new BsonArray();
            entry.rarities().forEach(r -> rarities.add(new BsonString(r)));
            row.put("Rarities", rarities);
        }
        if (entry.scopeRaw() != null) {
            row.put("Scope", new BsonString(entry.scopeRaw()));
        } else if (entry.scope() != CasterEntry.Scope.ANY) {
            row.put("Scope", new BsonString(entry.scope().name()));
        }
        if (entry.cadenceMs() > 0L) {
            row.put("CadenceSeconds", new BsonDouble(entry.cadenceMs() / 1000.0));
        }
        if (entry.jitterMs() > 0L) {
            row.put("JitterSeconds", new BsonDouble(entry.jitterMs() / 1000.0));
        }
        CasterEntry.Windup windup = entry.windup();
        if (windup != null) {
            BsonDocument w = new BsonDocument("Animation", new BsonString(windup.animation()));
            if (windup.itemAnimations() != null) {
                w.put("ItemAnimations", new BsonString(windup.itemAnimations()));
            }
            if (windup.slot() != null) {
                w.put("Slot", new BsonString(windup.slot()));
            }
            row.put("Windup", w);
        }
        return row;
    }

    /** Why a roster body holding these abilities cannot stand: an ability naming neither or both of its two arms (an unknown scope is kept as written, the content check names it). */
    @Nullable
    static String refusal(@Nonnull BsonDocument candidate) {
        try {
            CasterRosterAsset asset = CasterRosterAsset.CODEC.decodeJson(
                    RawJsonReader.fromJsonString(candidate.toJson()), new ExtraInfo());
            CasterRoster roster = asset.toDomain();
            int place = 1;
            for (CasterEntry entry : roster.abilities()) {
                if (entry.kind() == CasterEntry.Kind.INVALID && !isBlankAbility(entry)) {
                    return "ability " + place + " must name an ability id or a native chain, one of the two";
                }
                place++;
            }
            return null;
        } catch (Exception e) {
            return String.valueOf(e.getMessage());
        }
    }

    /** A row just added, with nothing filled in yet: it stands (and arms nothing) until the owner fills its arm in. */
    private static boolean isBlankAbility(@Nonnull CasterEntry e) {
        return e.abilityId() == null && e.nativeChain() == null && e.rarities().isEmpty()
                && e.scope() == CasterEntry.Scope.ANY && e.cadenceMs() == 0L && e.jitterMs() == 0L && e.windup() == null;
    }

    @Nonnull
    private static BsonDocument leavesOf(@Nonnull CasterRoster roster) {
        BsonDocument role = new BsonDocument();
        if (roster.hasRoleId()) {
            role.put("Id", new BsonString(roster.roleId()));
        }
        if (roster.hasRoleGlob()) {
            role.put("Glob", new BsonString(roster.roleGlob()));
        }
        BsonDocument doc = new BsonDocument("Enabled", new BsonBoolean(roster.enabled()));
        if (!role.isEmpty()) {
            doc.put("Role", role);
        }
        return doc;
    }

    /**
     * One decoded owner body overlaid per leaf on {@code base}, the same-id shipped roster (null when nothing ships
     * under this id). A body with no {@code Role} and nothing to inherit one from is a warning + skip.
     */
    @Nullable
    private static CasterRoster overlay(@Nonnull String id, @Nonnull CasterRosterAsset asset,
            @Nullable CasterRoster base) {
        if (base == null && !asset.authorsRole()) {
            warn("caster roster '" + id + "' skipped: no shipped roster of that id to inherit from, so the"
                    + " file must carry its own Role (and its Abilities)");
            return null;
        }
        return asset.overlayOn(id, base);
    }

    /**
     * One owner body through the ONE schema authority ({@code CasterRosterAsset.CODEC}); {@code null} + a warning when
     * it does not decode.
     */
    @Nullable
    private static CasterRosterAsset decode(@Nonnull String id, @Nonnull JsonObject body) {
        try {
            return CasterRosterAsset.CODEC.decodeJson(RawJsonReader.fromJsonString(body.toString()), new ExtraInfo());
        } catch (Exception e) {
            warn("caster roster '" + id + "' is malformed and was skipped: " + e.getMessage());
            return null;
        }
    }

    /** Guarded warn (own logger, unit-JVM safe - the MobScalingConfig pattern). */
    private static void warn(@Nonnull String message) {
        if (LOGGER == null) {
            return;
        }
        try {
            LOGGER.atWarning().log("[CasterOwnerLayer] " + message);
        } catch (Throwable ignored) {
            // log-manager-less unit JVM
        }
    }
}
