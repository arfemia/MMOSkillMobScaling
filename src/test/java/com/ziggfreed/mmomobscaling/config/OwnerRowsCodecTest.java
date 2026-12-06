package com.ziggfreed.mmomobscaling.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import org.bson.BsonDocument;
import org.bson.BsonValue;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.codec.util.RawJsonReader;
import com.ziggfreed.common.asset.OwnerLayerReader;
import com.ziggfreed.common.owner.OwnerFileBinding;
import com.ziggfreed.common.owner.OwnerLifts;
import com.ziggfreed.common.owner.OwnerRows;
import com.ziggfreed.mmomobscaling.asset.CasterRosterAsset;
import com.ziggfreed.mmomobscaling.asset.RarityAsset;

/**
 * What the rows kind leans on, with this mod's real codecs: an entry as the store holds it, with one row edited,
 * reads again through the codec; a whole-list write loses no leaf of any other row; a caster ability keeps a scope
 * the content check will name.
 */
class OwnerRowsCodecTest {

    /** A roll with every kind of leaf a pack may write: conditions, a chance with factors, a ladder, grants with commands and rewards. */
    private static final String RICH = "{\"Conditions\":[{\"Factor\":\"hytale:stat\",\"Param\":\"Level_Mining\",\"Min\":5.0}],"
            + "\"Chance\":{\"Base\":5.0,\"Factors\":[{\"Factor\":\"hytale:stat\",\"Param\":\"KillYield\",\"Weight\":0.2}],"
            + "\"Clamp\":{\"Max\":6.0}},"
            + "\"Ladder\":{\"Factors\":[{\"Factor\":\"hytale:stat\",\"Param\":\"KillYield\"}],"
            + "\"Floors\":[{\"Min\":10.0,\"Grants\":{\"Items\":[{\"Item\":\"Ore_Iron\",\"Count\":2}]}}]},"
            + "\"Grants\":{\"DropLists\":[\"Mmoscaling_Drops_Rare\"],\"Commands\":[\"give {player} x\"],"
            + "\"Rewards\":[{\"Kind\":\"xp\",\"Params\":{\"Skill\":\"mining\"}}]},\"Expected\":true,\"NameKey\":\"k\"}";

    @TempDir
    Path dir;

    @AfterEach
    void clean() {
        RarityAssetConfig.getInstance().mergePackLayer(Map.of());
    }

    private static BsonDocument encodedRare() throws IOException {
        RarityAsset rare = RarityAsset.CODEC.decodeJson(RawJsonReader.fromJsonString(
                "{\"Name\":\"Rare\",\"Loot\":{\"Rolls\":[{\"Grants\":{\"DropLists\":[\"A\"]}}]}}"), new ExtraInfo());
        BsonValue encoded = RarityAsset.CODEC.encode(rare, new ExtraInfo());
        return encoded.asDocument();
    }

    @Test
    void anEntryWithARewrittenLootListStillReadsThroughTheCodec() throws IOException {
        BsonDocument candidate = encodedRare();
        candidate.getDocument("Loot").put("Rolls", BsonDocument.parse(
                "{\"v\":[{\"Chance\":{\"Base\":5.0},\"Grants\":{\"DropLists\":[\"B\"]}}]}").get("v"));
        assertNotNull(RarityAsset.CODEC.decode(candidate, new ExtraInfo()));
    }

    @Test
    void theStoresCheckReadsAnEntryAsLoadedWithItsAssetOwnedKeys() throws IOException {
        BsonDocument candidate = encodedRare();
        candidate.put("Tags", new BsonDocument());
        assertNull(OwnerFileBinding.entriesOf(RarityAssetConfig.getInstance(), RarityAsset.CODEC)
                .refuses("Rare", candidate));
    }

    @Test
    void aRollOfTheWrongShapeIsRefusedByTheCodec() throws IOException {
        BsonDocument candidate = encodedRare();
        candidate.getDocument("Loot").put("Rolls", BsonDocument.parse("{\"v\":[{\"Chance\":\"lots\"}]}").get("v"));
        assertNotNull(OwnerFileBinding.entriesOf(RarityAssetConfig.getInstance(), RarityAsset.CODEC)
                .refuses("Rare", candidate), "a roll whose chance is a word does not read");
    }

    @Test
    void editingOneRollOfATierLosesNoLeafOfAnyOtherRoll() throws IOException {
        Path file = dir.resolve("rarities.json");
        JsonObject body = JsonParser.parseString("{\"Name\":\"Rare\",\"Loot\":{\"Rolls\":[" + RICH
                + ",{\"Grants\":{\"DropLists\":[\"B\"]}}]}}").getAsJsonObject();
        RarityAsset asset = OwnerLayerReader.decodeOver("test", body, "Rare", RarityAsset.class, RarityAsset.CODEC,
                null, null, file, "rarity");
        assertNotNull(asset, "the rich roll reads through the real codec");
        RarityAssetConfig config = RarityAssetConfig.getInstance();
        config.mergePackLayer(Map.of("rare", asset));
        OwnerFileBinding binding = OwnerFileBinding.keyedStore("test/rarities.json", () -> file, config,
                RarityAsset.CODEC, () -> { });
        OwnerFileBinding rows = OwnerRows.over(binding, "Loot.Rolls");
        assertTrue(rows.putEntry("Rare_02", Map.of("Chance.Base", 33.0)));
        JsonArray list = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject()
                .getAsJsonObject("Rare").getAsJsonObject("Loot").getAsJsonArray("Rolls");
        JsonElement expected = JsonParser.parseString(RICH);
        assertEquals(expected, list.get(0), "every leaf of the other roll survives the whole-list write");
        assertEquals(33.0, list.get(1).getAsJsonObject().getAsJsonObject("Chance").get("Base").getAsDouble());
    }

    @Test
    void theCasterRefusalNamesAnAbilityWithNeitherArm() {
        BsonDocument none = BsonDocument.parse("{\"Role\":{\"Id\":\"X\"},\"Abilities\":[{\"CadenceSeconds\":5.0}]}");
        assertNotNull(CasterOwnerLayer.refusal(none));
        BsonDocument fine = BsonDocument.parse("{\"Role\":{\"Id\":\"X\"},\"Abilities\":[{\"AbilityId\":\"fireball\"}]}");
        assertNull(CasterOwnerLayer.refusal(fine));
        BsonDocument added = BsonDocument.parse("{\"Role\":{\"Id\":\"X\"},\"Abilities\":[{}]}");
        assertNull(CasterOwnerLayer.refusal(added), "a row just added stands until it is filled in");
    }

    @Test
    void aCasterAbilityIsWrittenBackAsItWasReadEvenWithAScopeTheCheckWillName() throws IOException {
        CasterRosterAsset asset =
                CasterRosterAsset.CODEC.decodeJson(RawJsonReader.fromJsonString(
                        "{\"Role\":{\"Id\":\"X\"},\"Abilities\":[{\"AbilityId\":\"fireball\",\"Scope\":\"BOSSY\","
                                + "\"CadenceSeconds\":9.5,\"JitterSeconds\":1.0,\"MinDifficulty\":3.0,"
                                + "\"Rarities\":[\"Rare\"],\"Windup\":{\"Animation\":\"Hurt\",\"Slot\":\"Status\"}}]}"),
                        new ExtraInfo());
        BsonDocument doc = CasterOwnerLayer.document(asset.toDomain());
        JsonElement row = OwnerLifts.json(doc.getArray("Abilities").get(0));
        assertEquals(JsonParser.parseString("{\"AbilityId\":\"fireball\",\"Scope\":\"BOSSY\",\"CadenceSeconds\":9.5,"
                + "\"JitterSeconds\":1.0,\"MinDifficulty\":3.0,\"Rarities\":[\"Rare\"],"
                + "\"Windup\":{\"Animation\":\"Hurt\",\"Slot\":\"Status\"}}"), row);
    }
}
