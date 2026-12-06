package com.ziggfreed.mmomobscaling.affix;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/**
 * Every school of magic has a ward: reads the shipped ward affixes' own effects and checks that the damage types they
 * resist cover the schools' damage types. Names no MMO class: Mob Scaling does not depend on the MMO, so the schools
 * are spelt as the game's damage causes they deal, one list here (the Earth school deals both Earth and Poison).
 */
class WardCoverageTest {

    private static final Path RESOURCES = Path.of("src", "main", "resources", "Server");

    /** The damage causes each school of magic deals, by school. */
    private static final List<List<String>> SCHOOL_CAUSES = List.of(
            List.of("Fire"), List.of("Ice"), List.of("Lightning"), List.of("Earth", "Poison"),
            List.of("Arcane"), List.of("Void"), List.of("Life"));

    @Test
    void everySchoolHasAWardThatAnswersItsDamage() throws IOException {
        Set<String> resisted = new LinkedHashSet<>();
        int wards = 0;
        try (DirectoryStream<Path> files = Files.newDirectoryStream(RESOURCES.resolve("MmoMobScaling").resolve("Affixes"),
                "Ward_*.json")) {
            for (Path file : files) {
                JsonObject affix = read(file);
                String effectId = affix.get("EffectId").getAsString();
                JsonObject effect = read(RESOURCES.resolve("Entity").resolve("Effects").resolve(effectId + ".json"));
                resisted.addAll(effect.getAsJsonObject("DamageResistance").keySet());
                wards++;
            }
        }
        assertTrue(wards > 0, "no ward affix under " + RESOURCES.toAbsolutePath());
        List<String> missing = new ArrayList<>();
        for (List<String> school : SCHOOL_CAUSES) {
            for (String cause : school) {
                if (!resisted.contains(cause)) {
                    missing.add(cause);
                }
            }
        }
        assertTrue(missing.isEmpty(), "no ward answers these damage types: " + missing);
    }

    private static JsonObject read(Path file) throws IOException {
        try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            return JsonParser.parseReader(reader).getAsJsonObject();
        }
    }
}
