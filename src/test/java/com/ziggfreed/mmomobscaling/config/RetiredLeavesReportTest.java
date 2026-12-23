package com.ziggfreed.mmomobscaling.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.hypixel.hytale.assetstore.JsonAsset;
import com.hypixel.hytale.assetstore.codec.AssetBuilderCodec;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.codec.util.RawJsonReader;
import com.ziggfreed.mmomobscaling.asset.AffixAsset;
import com.ziggfreed.mmomobscaling.asset.CasterRosterAsset;
import com.ziggfreed.mmomobscaling.asset.DifficultyMappingAsset;
import com.ziggfreed.mmomobscaling.asset.MobScalingSettingsAsset;
import com.ziggfreed.mmomobscaling.asset.RarityAsset;
import com.ziggfreed.mmomobscaling.asset.VariantAsset;
import com.ziggfreed.mmomobscaling.asset.WorldSettings;
import com.ziggfreed.mmomobscaling.config.RetiredLeavesReport.Kind;
import com.ziggfreed.mmomobscaling.config.RetiredLeavesReport.Row;

/**
 * The gate under {@link RetiredLeavesReport#TABLE}, whatever rows it holds: an owner file carrying every retired
 * leaf its kind has still decodes, is left as it was, and the report names each leaf once, wherever that kind of
 * file lives. A new row is covered by being in the table.
 */
class RetiredLeavesReportTest {

    @Test
    void everyRetiredLeafStillLoadsAndIsNamedOncePerFile(@TempDir Path tmp) throws Exception {
        List<String> expected = new ArrayList<>();
        List<Path> files = new ArrayList<>();
        for (Kind kind : Kind.values()) {
            JsonObject body = new JsonObject();
            for (Row row : RetiredLeavesReport.TABLE) {
                if (row.kinds().contains(kind)) {
                    author(body, row.path().split("\\."), 0);
                }
            }
            decode(kind, body.toString());
            JsonObject keyed = new JsonObject();
            keyed.add("Entry", body);
            if (kind.ownerBody != null) {
                files.add(write(tmp.resolve(kind.ownerBody), body, kind, expected));
            }
            if (kind.ownerFolder != null) {
                files.add(write(tmp.resolve(kind.ownerFolder).resolve("one.json"), body, kind, expected));
            }
            if (kind.ownerKeyed != null) {
                files.add(write(tmp.resolve(kind.ownerKeyed), keyed, kind, expected));
            }
        }
        assertTrue(expected.size() >= RetiredLeavesReport.TABLE.size(), "every row is carried by some owner file");
        List<String> before = read(files);

        List<String> lines = RetiredLeavesReport.ownerLines(tmp);

        for (String start : expected) {
            assertEquals(1, lines.stream().filter(l -> l.startsWith(start)).count(), start + " in " + lines);
        }
        assertEquals(expected.size(), lines.size(), "and nothing else is named: " + lines);
        assertEquals(before, read(files), "no file is rewritten");
    }

    /** Write one owner file and note how the line of each leaf it carries must start. */
    private static Path write(Path file, JsonObject json, Kind kind, List<String> expected) throws Exception {
        Files.createDirectories(file.getParent());
        Files.writeString(file, json.toString(), StandardCharsets.UTF_8);
        for (Row row : RetiredLeavesReport.TABLE) {
            if (row.kinds().contains(kind)) {
                expected.add(file + " still sets " + row.path() + " (");
            }
        }
        return file;
    }

    private static List<String> read(List<Path> files) throws Exception {
        List<String> out = new ArrayList<>();
        for (Path file : files) {
            out.add(Files.readString(file, StandardCharsets.UTF_8));
        }
        return out;
    }

    /** Put a number at {@code path}, building the groups and the one-entry lists on the way down. */
    private static void author(JsonObject at, String[] path, int index) {
        String segment = path[index];
        boolean list = segment.endsWith("[]");
        String key = list ? segment.substring(0, segment.length() - 2) : segment;
        if (index == path.length - 1 && !list) {
            at.addProperty(key, 7);
            return;
        }
        JsonObject next;
        if (list) {
            JsonArray array = at.has(key) ? at.getAsJsonArray(key) : new JsonArray();
            if (array.isEmpty()) {
                array.add(new JsonObject());
            }
            at.add(key, array);
            next = array.get(0).getAsJsonObject();
        } else {
            next = at.has(key) ? at.getAsJsonObject(key) : new JsonObject();
            at.add(key, next);
        }
        author(next, path, index + 1);
    }

    /** Through the kind's own codec, as its owner layer reads it; a throw here is an owner file refused. */
    private static void decode(Kind kind, String json) throws Exception {
        switch (kind) {
            case SETTINGS -> assertNotNull(asset(MobScalingSettingsAsset.CODEC, json));
            case WORLD -> assertNotNull(WorldSettings.CODEC.decodeJson(RawJsonReader.fromJsonString(json), new ExtraInfo()));
            case DIFFICULTY -> assertNotNull(asset(DifficultyMappingAsset.CODEC, json));
            case RARITY -> assertNotNull(asset(RarityAsset.CODEC, json));
            case VARIANT -> assertNotNull(asset(VariantAsset.CODEC, json));
            case AFFIX -> assertNotNull(asset(AffixAsset.CODEC, json));
            case CASTER -> assertNotNull(asset(CasterRosterAsset.CODEC, json));
        }
    }

    private static <T extends JsonAsset<String>> T asset(AssetBuilderCodec<String, T> codec, String json) throws Exception {
        return codec.decodeJson(RawJsonReader.fromJsonString(json), new ExtraInfo());
    }
}
