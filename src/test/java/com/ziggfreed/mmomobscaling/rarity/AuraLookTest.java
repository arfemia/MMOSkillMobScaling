package com.ziggfreed.mmomobscaling.rarity;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/**
 * A special mob shows its tint and pulse, never an item drop's beam: every aura a shipped rarity or variant names
 * draws no particles. The game's own {@code Drop_*} effects, the natural file to copy a new tier's aura from, carry
 * the beam in their {@code Particles}.
 */
class AuraLookTest {

    private static final Path RESOURCES = Path.of("src", "main", "resources", "Server");

    @Test
    void noShippedAuraDrawsParticles() throws IOException {
        int auras = 0;
        List<String> drawing = new ArrayList<>();
        for (String store : List.of("Rarities", "Variants")) {
            try (DirectoryStream<Path> files = Files.newDirectoryStream(
                    RESOURCES.resolve("MmoMobScaling").resolve(store), "*.json")) {
                for (Path file : files) {
                    JsonObject tier = read(file);
                    if (!tier.has("AuraEffectId")) {
                        continue;
                    }
                    String effectId = tier.get("AuraEffectId").getAsString();
                    JsonObject effect = read(RESOURCES.resolve("Entity").resolve("Effects").resolve(effectId + ".json"));
                    auras++;
                    if (effect.getAsJsonObject("ApplicationEffects").has("Particles")) {
                        drawing.add(effectId);
                    }
                }
            }
        }
        assertTrue(auras > 0, "no aura named under " + RESOURCES.toAbsolutePath());
        assertEquals(List.of(), drawing, "these auras draw particles on the mob");
    }

    private static JsonObject read(Path file) throws IOException {
        try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            return JsonParser.parseReader(reader).getAsJsonObject();
        }
    }
}
