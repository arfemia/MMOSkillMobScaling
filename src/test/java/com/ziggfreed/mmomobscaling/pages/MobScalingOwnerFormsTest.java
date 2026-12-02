package com.ziggfreed.mmomobscaling.pages;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.ziggfreed.mmomobscaling.config.AffixOwnerLayer;
import com.ziggfreed.mmomobscaling.config.CasterOwnerLayer;
import com.ziggfreed.mmomobscaling.config.RarityOwnerLayer;
import com.ziggfreed.mmomobscaling.config.VariantOwnerLayer;

/**
 * The shape of this mod's owner forms (CommonLib's {@code ShippedOwnerFormsTest} checks only CommonLib's own): every
 * form sits in this mod's menu section, its {@code Order} is its own within the section and clear of the settings tile's,
 * and its {@code File} is one of the owner files this mod binds, so a form can never name a file nothing writes.
 */
class MobScalingOwnerFormsTest {

    private static final Path FORMS = Path.of("src", "main", "resources", "Server", "ZiggfreedCommon", "OwnerForms",
            "MmoMobScaling");

    private static final Set<String> BOUND = Set.of(
            "MmoMobScaling/" + AffixOwnerLayer.FILE,
            "MmoMobScaling/" + RarityOwnerLayer.FILE,
            "MmoMobScaling/" + VariantOwnerLayer.FILE,
            CasterOwnerLayer.BINDING);

    @Test
    void everyFormHasItsOwnPlaceInTheSectionAndNamesABoundFile() throws IOException {
        Set<Integer> orders = new HashSet<>();
        orders.add(MobScalingOwnerMenu.TILE_ORDER);
        List<String> seen = new ArrayList<>();
        try (DirectoryStream<Path> files = Files.newDirectoryStream(FORMS, "*.json")) {
            for (Path file : files) {
                JsonObject form;
                try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
                    form = JsonParser.parseReader(reader).getAsJsonObject();
                }
                String name = file.getFileName().toString();
                seen.add(name);
                assertEquals(AffixOwnerLayer.MENU_SECTION, form.get("Section").getAsString(), name + ": Section");
                assertTrue(orders.add(form.get("Order").getAsInt()),
                        name + ": Order " + form.get("Order") + " is already taken in the section");
                // A list of rows is its owner file's id, a hash and the list's path: the file must still be bound.
                assertTrue(BOUND.contains(form.get("File").getAsString().split("#", 2)[0]),
                        name + ": File " + form.get("File") + " is not an owner file this mod binds");
            }
        }
        assertFalse(seen.isEmpty(), "no owner form under " + FORMS.toAbsolutePath());
    }
}
