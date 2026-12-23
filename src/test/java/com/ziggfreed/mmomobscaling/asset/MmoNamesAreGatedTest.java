package com.ziggfreed.mmomobscaling.asset;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/**
 * No shipped file reaches for MMO Skill Tree on a server without it: a JSON file that names one of its words, or is
 * named {@code Mmo_*}, sits in a store that drops gated files and carries the exact gate, and so does a ward against
 * damage only that mod's players deal. A native file cannot carry one, so none may name the mod but {@link #DODGE}.
 */
class MmoNamesAreGatedTest {

    private static final Path SERVER = Path.of("src", "main", "resources", "Server");

    private static final String OURS = "MmoMobScaling/";

    private static final String ROSTERS = OURS + "CasterRosters/";

    /** The stores whose load drops a file gated on a missing mod ({@code MobScalingAssetRegistrar}). */
    private static final List<String> GATED_STORES = List.of(OURS + "Affixes/", OURS + "Matches/", ROSTERS);

    /** The wards against damage only MMO Skill Tree's players deal: they name none of its words, and must be gated. */
    private static final List<String> MMO_WARDS = Stream.of("Arcane", "Life", "Lightning", "Void")
            .map(kind -> OURS + "Affixes/Ward_" + kind + ".json").toList();

    private static final List<String> WORDS = List.of("MMO_", "Mmo_", "mmoskilltree:", "mmoskilltree.");

    private static final JsonElement GATE = JsonParser.parseString(
            "{ \"Factors\": [ { \"Factor\": \"hytale:mod_installed\", \"Param\": \"Ziggfreed:MMOSkillTree\", \"Min\": 1 } ] }");

    private static final String MATCH = OURS + "Matches/Mmo_Trained_Fighter.json";
    private static final String ROSTER = ROSTERS + "Demo_Boss_Caster.json";

    /**
     * The one native file that may name an MMO id. Its {@code Interactions} leaf is checked by a late validator
     * ({@code RootInteraction.java:135}), which the engine never runs, so the file loads without the MMO; a
     * field the engine checks as it loads stops the whole server at boot when the asset it names is missing. The
     * exception counts only while every roster that uses the file is gated.
     */
    private static final String DODGE = "Item/RootInteractions/MmoMobScaling/Mmoscaling_Demo_Dodge.json";

    @Test
    void everyFileNamingMmoSkillTreeIsDroppedWithoutItAndTheScanCatchesAMissingGate() throws IOException {
        Map<String, JsonObject> files = shipped();
        List<String> problems = files.keySet().stream().map(file -> problemOf(file, files)).filter(p -> p != null).toList();
        assertEquals(List.of(), problems);

        assertNotNull(problemOf(MATCH, without(files, MATCH)), "the match file without its gate is caught");
        for (String ward : MMO_WARDS) {
            assertNotNull(problemOf(ward, without(files, ward)), ward + " without its gate is caught");
        }
        assertNull(problemOf(DODGE, files), "the excepted native file, named by its gated roster alone, is safe");
        assertNotNull(problemOf(DODGE, without(files, ROSTER)), "and is not without that roster's gate");
        Map<String, JsonObject> another = new TreeMap<>(files);
        String elsewhere = "Item/Interactions/MmoMobScaling/Mmoscaling_Demo_Dodge.json";
        another.put(elsewhere, files.get(DODGE));
        assertNotNull(problemOf(elsewhere, another), "any other native file is caught, a gated roster or not");
    }

    /** Why a server without MMO Skill Tree would act on {@code file}, or null when it never would. */
    private static String problemOf(String file, Map<String, JsonObject> files) {
        JsonObject body = files.get(file);
        String name = file.substring(file.lastIndexOf('/') + 1, file.length() - ".json".length());
        List<String> words = new ArrayList<>();
        collect(body, words);
        List<String> named = new ArrayList<>(words.stream().filter(MmoNamesAreGatedTest::isMmoWord).toList());
        if (name.startsWith("Mmo_")) {
            named.add(name);
        }
        if (MMO_WARDS.contains(file)) {
            named.add("a ward against its damage");
        }
        if (named.isEmpty() || (GATED_STORES.stream().anyMatch(file::startsWith) && gated(body))) {
            return null;
        }
        if (DODGE.equals(file)) {
            List<JsonObject> naming = files.entrySet().stream().filter(e -> e.getKey().startsWith(ROSTERS))
                    .map(Map.Entry::getValue).filter(roster -> names(roster, name)).toList();
            if (!naming.isEmpty() && naming.stream().allMatch(MmoNamesAreGatedTest::gated)) {
                return null;
            }
        }
        return file + " names " + named + " with nothing to drop it on a server without MMO Skill Tree";
    }

    private static boolean gated(JsonObject body) {
        return GATE.equals(body.get("Requires"));
    }

    private static boolean names(JsonObject body, String id) {
        List<String> words = new ArrayList<>();
        collect(body, words);
        return words.stream().anyMatch(id::equalsIgnoreCase);
    }

    private static boolean isMmoWord(String text) {
        return WORDS.stream().anyMatch(text::startsWith);
    }

    /** Every member name and text value of {@code element}, its comments left out. */
    private static void collect(JsonElement element, List<String> out) {
        if (element.isJsonObject()) {
            for (Map.Entry<String, JsonElement> member : element.getAsJsonObject().entrySet()) {
                if (!member.getKey().startsWith("$Comment")) {
                    out.add(member.getKey());
                    collect(member.getValue(), out);
                }
            }
        } else if (element.isJsonArray()) {
            element.getAsJsonArray().forEach(item -> collect(item, out));
        } else if (element.isJsonPrimitive() && element.getAsJsonPrimitive().isString()) {
            out.add(element.getAsString());
        }
    }

    /** {@code files} with {@code file}'s gate taken off. */
    private static Map<String, JsonObject> without(Map<String, JsonObject> files, String file) {
        Map<String, JsonObject> copy = new TreeMap<>(files);
        JsonObject open = files.get(file).deepCopy();
        assertNotNull(open.remove("Requires"), file + " ships gated");
        copy.put(file, open);
        return copy;
    }

    private static Map<String, JsonObject> shipped() throws IOException {
        Map<String, JsonObject> out = new TreeMap<>();
        try (Stream<Path> walk = Files.walk(SERVER)) {
            for (Path file : walk.filter(p -> p.toString().endsWith(".json")).toList()) {
                out.put(SERVER.relativize(file).toString().replace('\\', '/'),
                        JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject());
            }
        }
        assertTrue(out.containsKey(MATCH) && out.containsKey(ROSTER) && out.containsKey(DODGE)
                && out.keySet().containsAll(MMO_WARDS), "read " + out.size());
        return out;
    }
}
