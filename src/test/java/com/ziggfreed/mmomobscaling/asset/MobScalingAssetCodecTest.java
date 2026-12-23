package com.ziggfreed.mmomobscaling.asset;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.google.gson.JsonObject;
import com.hypixel.hytale.assetstore.JsonAsset;
import com.hypixel.hytale.assetstore.codec.AssetBuilderCodec;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.codec.schema.SchemaContext;
import com.hypixel.hytale.codec.schema.config.BooleanSchema;
import com.hypixel.hytale.codec.schema.config.NumberSchema;
import com.hypixel.hytale.codec.schema.config.ObjectSchema;
import com.hypixel.hytale.codec.schema.config.Schema;
import com.hypixel.hytale.codec.util.RawJsonReader;
import com.ziggfreed.common.asset.OwnerLayerReader;
import com.ziggfreed.common.loot.LootRef;
import com.ziggfreed.common.loot.Roll;
import com.ziggfreed.mmomobscaling.affix.Affix;
import com.ziggfreed.mmomobscaling.affix.AffixCry;
import com.ziggfreed.mmomobscaling.caster.CasterEntry;
import com.ziggfreed.mmomobscaling.caster.CasterRoster;
import com.ziggfreed.mmomobscaling.caster.CasterRosterMatcher;
import com.ziggfreed.mmomobscaling.config.AffixAssetConfig;
import com.ziggfreed.mmomobscaling.config.AffixConfig;
import com.ziggfreed.mmomobscaling.config.CasterRosterConfig;
import com.ziggfreed.mmomobscaling.config.MatchConfig;
import com.ziggfreed.mmomobscaling.config.MobScalingConfig;
import com.ziggfreed.mmomobscaling.config.RarityConfig;
import com.ziggfreed.mmomobscaling.config.ScalingContentValidator;
import com.ziggfreed.mmomobscaling.match.MatchRule;
import com.ziggfreed.mmomobscaling.rarity.Rarity;
import com.ziggfreed.mmomobscaling.roster.Rosters;
import com.ziggfreed.mmomobscaling.scaling.PartyRule;
import com.ziggfreed.mmomobscaling.scaling.Pace;
import com.ziggfreed.mmomobscaling.scaling.Step;
import com.ziggfreed.mmomobscaling.variant.Variant;
import com.ziggfreed.common.icon.IconSpec;

/**
 * Guards the Rarity/Affix codecs: static-init succeeds (a lower-case-first PascalCase key would throw here),
 * the shipped starter JSON decodes to the expected typed values, and the {@code AbstractKeyedAssetConfig}
 * fold lower-cases + resolves ids. The static-init assertion is this mod's equivalent of ziggfreed-common's
 * {@code AssetCodecInitTest}.
 */
class MobScalingAssetCodecTest {

    /** The shipped example caster roster. */
    private static final String DEMO_ROSTER = "/Server/MmoMobScaling/CasterRosters/Demo_Boss_Caster.json";

    @Test
    void codecsStaticInitializeWithoutThrowing() {
        assertNotNull(RarityAsset.CODEC, "RarityAsset.CODEC static-init (PascalCase key guard)");
        assertNotNull(VariantAsset.CODEC, "VariantAsset.CODEC static-init (PascalCase key guard)");
        assertNotNull(AffixAsset.CODEC, "AffixAsset.CODEC static-init (PascalCase key guard)");
        assertNotNull(MobScalingSettingsAsset.CODEC, "MobScalingSettingsAsset.CODEC static-init");
        assertNotNull(LandAsset.CODEC, "LandAsset.CODEC static-init (PascalCase key guard)");
        assertNotNull(MatchAsset.CODEC, "MatchAsset.CODEC static-init (PascalCase key guard)");
        assertNotNull(IconSpec.CODEC, "IconSpec.CODEC static-init (PascalCase key guard)");
        assertNotNull(WorldSettingsAsset.CODEC, "WorldSettingsAsset.CODEC static-init (raw Name+Payload)");
        // WorldSettings.CODEC is a plain BuilderCodec (the lowercase-key guard only fires for an
        // AssetBuilderCodec), so touch its class-init explicitly to keep the PascalCase guarantee.
        assertNotNull(WorldSettings.CODEC, "WorldSettings.CODEC static-init (the per-world body schema)");
        assertNotNull(WorldSettings.Pool.CODEC, "WorldSettings.Pool.CODEC static-init");
        assertNotNull(CasterRosterAsset.CODEC, "CasterRosterAsset.CODEC static-init (PascalCase key guard)");
    }

    @Test
    void decodesShippedDungeonWorldFile() throws Exception {
        WorldSettingsAsset asset = decode("/Server/MmoMobScaling/Worlds/DungeonOfFear_I.json",
                WorldSettingsAsset.CODEC);
        JsonObject body = asset.getPayloadAsJsonObject();
        assertNotNull(body, "raw Payload survives for the pre-merge");
        // Dungeon of Fear I ships as a flat, self-contained file (no Parent): it simply turns
        // open-world mob scaling OFF in its instance worlds.
        WorldSettings ws = WorldSettings.CODEC.decodeJson(
                RawJsonReader.fromJsonString(body.toString()), new ExtraInfo());
        assertEquals("*dungeon_of_fear_i-*", ws.firstMatchPattern(), "Where.Match");
        assertEquals(Boolean.FALSE, ws.getEnabled(), "Enabled kill-switch off");
    }

    @Test
    void theLandAndAWorldsSpecialLeavesDecodeAndTheirAbsentLeavesStayAbsent() throws Exception {
        // FIXTURE bodies, never the shipped numbers. An absent leaf stays null, so the fold reads the layer under it.
        LandAsset land = decodeJson("{ \"SpecialChance\": 0.3, \"Tiers\": { \"Rare\": 60, \"Epic\": 40.5 } }", LandAsset.CODEC);
        assertEquals(0.3, land.getSpecialChance(), 1e-9, "SpecialChance");
        assertEquals(Map.of("Rare", 60.0, "Epic", 40.5), land.getTiers(), "Tiers, a whole number and a fraction alike");
        LandAsset bare = decodeJson("{ \"$Comment\": \"note\" }", LandAsset.CODEC);
        assertNull(bare.getSpecialChance());
        assertNull(bare.getTiers());

        WorldSettings world = WorldSettings.CODEC.decodeJson(RawJsonReader.fromJsonString(
                "{ \"Land\": \"Fixture_Land\", \"Specials\": false, \"SpecialChance\": 0.25, \"Tiers\": { \"Boss\": 1 } }"),
                new ExtraInfo());
        assertEquals("Fixture_Land", world.getLand(), "Land");
        assertEquals(Boolean.FALSE, world.getSpecials(), "Specials");
        assertEquals(0.25, world.getSpecialChance(), 1e-9, "SpecialChance");
        assertEquals(Map.of("Boss", 1.0), world.getTiers(), "Tiers");
        WorldSettings plain = WorldSettings.CODEC.decodeJson(RawJsonReader.fromJsonString("{ }"), new ExtraInfo());
        assertNull(plain.getLand());
        assertNull(plain.getSpecials());
        assertNull(plain.getSpecialChance());
        assertNull(plain.getTiers());
    }

    @Test
    void decodesShippedEpicRarity() throws Exception {
        RarityAsset asset = decode("/Server/MmoMobScaling/Rarities/Epic.json", RarityAsset.CODEC);
        Rarity r = asset.toRarity();
        assertEquals(2, r.affixSlots(), "AffixSlots");
        assertEquals("Mmoscaling_Aura_Epic", r.auraEffectId(), "AuraEffectId");
        assertEquals(List.of("Mmoscaling_Drops_Epic"), grantedDropLists(r.loot()),
                "Loot grants the tier's native drop table");
        assertEquals("mmomobscaling.rarity.epic.name", r.displayNameKey(), "DisplayNameKey");
        assertTrue(r.allowsAffix("armored"), "wildcard AllowedAffixes allows any affix");
        assertEquals("#b388ff", r.nameColor(), "NameColor (the inspector HUD tint)");
        assertEquals("#b388ff", r.displayColor(), "displayColor passes an authored colour through");
        assertTrue(r.familyFilter().isUnrestricted(), "no Families block -> allow-all (every mob eligible)");
    }

    @Test
    void decodesShippedHorrificVariantFamilyGate() throws Exception {
        Variant v = decode("/Server/MmoMobScaling/Variants/Horrific.json", VariantAsset.CODEC).toVariant();
        assertEquals(0.15, v.chance(), 1e-9, "Roll.Chance");
        assertTrue(v.allowsAffix("venomous"), "the variant grants its unique affix");
        assertTrue(!v.familyFilter().isUnrestricted(), "the Families block makes it restricted");
        assertTrue(v.familyFilter().allowGroups().contains("Spiders"), "AllowGroups decoded");
        assertTrue(v.familyFilter().allowRoles().contains("Spider*"), "AllowRoles decoded");
        assertEquals("mmomobscaling.variant.horrific.name", v.displayNameKey(), "DisplayNameKey");
        assertEquals("Mmoscaling_Aura_Horrific", v.auraEffectId(), "AuraEffectId (fallback tint)");
        assertEquals(List.of("Mmoscaling_Drops_Horrific"), grantedDropLists(v.loot()),
                "the overlay's own Loot stacks on the base rarity's");
        assertTrue(v.allowsRarity("epic"), "AllowedRarities ['*'] overlays any base rarity");
        assertTrue(v.allowsRarity(""), "['*'] also overlays a plain-base mob");
    }

    @Test
    void decodesShippedVenomousVariantGate() throws Exception {
        Affix a = decode("/Server/MmoMobScaling/Affixes/Venomous.json", AffixAsset.CODEC).toAffix();
        assertTrue(a.allowsVariant("horrific"), "venomous is granted by the horrific variant");
        assertTrue(!a.allowsVariant("other"), "venomous is not granted by any other variant");
        assertTrue(!a.allowsRarity("epic"), "venomous is variant-exclusive (AllowedRarities [] -> no rarity)");
    }

    @Test
    void rarityFamilyForceListsDecode() throws Exception {
        // FIXTURE asset (not a shipped file): pins the ForceGroups/ForceRoles keys and their precedence
        // data, without asserting anything about shipped balance content.
        RarityAsset asset = decodeJson("""
                { "Name": "fixture_forced",
                  "Families": { "ForceGroups": ["Fixture_Group"], "ForceRoles": ["Fixture_*"],
                                "DenyRoles": ["Fixture_Excluded"] } }
                """, RarityAsset.CODEC);
        com.ziggfreed.mmomobscaling.family.FamilyFilter f = asset.toRarity().familyFilter();
        assertTrue(f.hasForce(), "the Force lists decode");
        assertTrue(f.forceGroups().contains("Fixture_Group"), "ForceGroups decoded");
        assertTrue(f.forcesRole("Fixture_Boss"), "ForceRoles glob matches the family");
        assertTrue(!f.forcesRole("Other_Role"), "and leaves everything else alone");
        assertTrue(!f.isUnrestricted(), "the Deny leaf still constrains the allow/deny gate");
    }

    @Test
    void rarityWithoutForceListsHasNone() throws Exception {
        RarityAsset asset = decodeJson("{ \"Name\": \"fixture_plain\" }",
                RarityAsset.CODEC);
        assertTrue(!asset.toRarity().familyFilter().hasForce(), "no Families block -> nothing forced");
    }

    @Test
    void rarityDecorateNameDefaultsOnAndCanBeTurnedOff() throws Exception {
        // FIXTURE assets: an unauthored DecorateName puts the tier in the mob's display name, as every tier
        // did before the leaf existed, and false leaves that one tier out of it.
        RarityAsset plain = decodeJson("{ \"Name\": \"fixture_plain\" }",
                RarityAsset.CODEC);
        assertTrue(plain.toRarity().decorateName(), "an absent DecorateName decorates");

        RarityAsset off = decodeJson(
                "{ \"Name\": \"fixture_undecorated\", \"DecorateName\": false }",
                RarityAsset.CODEC);
        assertFalse(off.toRarity().decorateName(), "DecorateName false decodes and reaches the runtime tier");

        RarityAsset on = decodeJson(
                "{ \"Name\": \"fixture_decorated\", \"DecorateName\": true }",
                RarityAsset.CODEC);
        assertTrue(on.toRarity().decorateName(), "DecorateName true decodes");

        BooleanSchema leaf = (BooleanSchema) RarityAsset.CODEC.toSchema(new SchemaContext())
                .getProperties().get("DecorateName");
        assertEquals(Boolean.TRUE, leaf.getDefault(),
                "an unauthored DecorateName is true, and the exported schema must say so or the editor renders an "
                        + "unchecked box that lies about the effective value");
    }

    @Test
    void theShippedLadderClimbsByRank() throws Exception {
        // A relative-ordering invariant, not a number: the roster orders tiers by Rank
        // (forced-tier resolution, the ladder position other mods read), so the shipped ladder must climb.
        Rarity rare = decode("/Server/MmoMobScaling/Rarities/Rare.json", RarityAsset.CODEC).toRarity();
        Rarity epic = decode("/Server/MmoMobScaling/Rarities/Epic.json", RarityAsset.CODEC).toRarity();
        Rarity legendary = decode("/Server/MmoMobScaling/Rarities/Legendary.json", RarityAsset.CODEC).toRarity();
        Rarity boss = decode("/Server/MmoMobScaling/Rarities/Boss.json", RarityAsset.CODEC).toRarity();
        assertTrue(epic.compareStrength(rare) > 0, "epic outranks rare");
        assertTrue(legendary.compareStrength(epic) > 0, "legendary outranks epic");
        assertTrue(boss.compareStrength(legendary) > 0, "the forced boss tier is the strongest, so it wins a force tie");
    }

    @Test
    void rarityWithoutNameColorFallsBackToWhite() {
        Rarity plain = new Rarity("test", "", 10, Step.NONE, 1, 0, null, java.util.List.of("*"));
        assertEquals("", plain.nameColor(), "convenience constructor leaves NameColor empty");
        assertEquals(Rarity.DEFAULT_NAME_COLOR, plain.displayColor(), "empty NameColor renders white");
    }

    @Test
    void rarityWithoutLootBlockFoldsToNothing() throws Exception {
        // A tier that only changes stats is a legitimate shape: an absent (or empty) Loot block must fold
        // to nothing rather than to an empty ref the death path would still walk.
        RarityAsset none = decodeJson("{ \"Name\": \"fixture_lootless\" }",
                RarityAsset.CODEC);
        assertNull(none.toRarity().loot(), "no Loot key -> nothing to roll");

        RarityAsset empty = decodeJson(
                "{ \"Name\": \"fixture_emptyloot\", \"Loot\": {} }",
                RarityAsset.CODEC);
        assertNull(empty.toRarity().loot(), "an empty Loot block reads the same as an absent one");
    }

    @Test
    void rarityLootTakesTheWholeSharedVocabulary() throws Exception {
        // FIXTURE asset: pins that the shared loot vocabulary decodes here in full, so a tier can write a
        // gated, chance-scaled roll granting several kinds of thing at once.
        //
        // The sibling Lootables leaf (shared tables by id) is deliberately NOT exercised here: its codec
        // refuses to decode outside a live AssetStore, so the in-game pass is the only place that can
        // cover it. Everything below is the half a bare JVM can genuinely check.
        RarityAsset asset = decodeJson("""
                { "Name": "fixture_loot",
                  "Loot": {
                    "Rolls": [
                      { "Chance": { "Base": 5 },
                        "Conditions": [ { "Factor": "fixture:flag", "Min": 1 } ],
                        "Grants": { "Items": [ { "Item": "Fixture_Gem", "Count": 2 } ],
                                    "Commands": ["/say {player} got lucky"] } }
                    ] } }
                """, RarityAsset.CODEC);
        LootRef loot = asset.toRarity().loot();
        assertNotNull(loot, "the Loot block decodes");
        assertNotNull(loot.getRolls(), "the inline roll decodes");
        assertEquals(1, loot.getRolls().length, "one inline roll");
        Roll roll = loot.getRolls()[0];
        assertNotNull(roll.getChance(), "Chance decodes as the shared formula");
        assertNotNull(roll.getConditions(), "Conditions decode as shared factor gates");
        assertNotNull(roll.getGrants(), "Grants decode");
        assertEquals(1, roll.getGrants().itemsOrEmpty().size(), "an exact item grant decodes");
        assertNotNull(roll.getGrants().getCommands(), "a command grant decodes");
    }

    /** Every native drop-table id an authored loot block's inline rolls grant, in authored order. */
    @Nonnull
    private static List<String> grantedDropLists(@Nullable LootRef loot) {
        List<String> out = new java.util.ArrayList<>();
        if (loot == null || loot.getRolls() == null) {
            return out;
        }
        for (Roll roll : loot.getRolls()) {
            if (roll == null || roll.getGrants() == null || roll.getGrants().getDropLists() == null) {
                continue;
            }
            out.addAll(java.util.List.of(roll.getGrants().getDropLists()));
        }
        return out;
    }

    @Test
    void decodesShippedArmoredAffix() throws Exception {
        Affix a = decode("/Server/MmoMobScaling/Affixes/Armored.json", AffixAsset.CODEC).toAffix();
        assertEquals("Mmoscaling_Affix_Armored", a.effectId(), "EffectId");
        assertEquals(Affix.KIND_STAT, a.kind(), "Kind");
        assertTrue(a.resistanceBearing(), "ResistanceBearing");
        assertTrue(a.allowsRarity("legendary"), "wildcard AllowedRarities allows any rarity");
        // Icon (shared IconSpec): the item-id form decodes to iconItemId, no texture path.
        assertTrue(a.hasIcon(), "Armored ships an Icon");
        assertEquals("Armor_Bronze_Chest", a.iconItemId(), "Icon.ItemId");
        assertNull(a.iconTexturePath(), "item-id icon has no texture path");
    }

    @Test
    void decodesShippedWardAffixes() throws Exception {
        // The seven Fire/Ice/Arcane/Void/Lightning/Water/Life ward affixes mirror Armored 1:1 (STAT +
        // ResistanceBearing), so they share Armored's single-resistance-affix-per-mob cap (AffixRoster)
        // without any roster code change. Rarer than Armored (Weight 1.5 < 3.0). Lightning/Water are the maintainer's six-school-roster expansion
        // (Phase I), the same degraded-mode-until-Phase-I-ships story as Arcane/Void.
        assertWardAffix("/Server/MmoMobScaling/Affixes/Ward_Fire.json", "Mmoscaling_Ward_Fire");
        assertWardAffix("/Server/MmoMobScaling/Affixes/Ward_Ice.json", "Mmoscaling_Ward_Ice");
        assertWardAffix("/Server/MmoMobScaling/Affixes/Ward_Arcane.json", "Mmoscaling_Ward_Arcane");
        assertWardAffix("/Server/MmoMobScaling/Affixes/Ward_Void.json", "Mmoscaling_Ward_Void");
        assertWardAffix("/Server/MmoMobScaling/Affixes/Ward_Lightning.json", "Mmoscaling_Ward_Lightning");
        assertWardAffix("/Server/MmoMobScaling/Affixes/Ward_Water.json", "Mmoscaling_Ward_Water");
        assertWardAffix("/Server/MmoMobScaling/Affixes/Ward_Life.json", "Mmoscaling_Ward_Life");
    }

    private static void assertWardAffix(@Nonnull String resource, @Nonnull String expectedEffectId) throws Exception {
        Affix a = decode(resource, AffixAsset.CODEC).toAffix();
        assertEquals(expectedEffectId, a.effectId(), resource + ": EffectId");
        assertEquals(Affix.KIND_STAT, a.kind(), resource + ": Kind");
        assertTrue(a.resistanceBearing(), resource + ": ResistanceBearing");
        assertEquals(1.5, a.spawnWeight(), 1e-9, resource + ": Weight rarer than Armored's 3.0");
        assertTrue(a.allowsRarity("legendary"), resource + ": wildcard AllowedRarities allows any rarity");
        assertTrue(a.hasIcon(), resource + ": ships an Icon");
    }

    @Test
    void decodesTexturePathAffixIcon() throws Exception {
        // Swift authors the TEXTURE-path icon form (exercises the other IconSpec branch).
        Affix a = decode("/Server/MmoMobScaling/Affixes/Swift.json", AffixAsset.CODEC).toAffix();
        assertTrue(a.hasIcon(), "Swift ships an Icon");
        assertEquals("UI/StatusEffects/Stamina.png", a.iconTexturePath(), "Icon.TexturePath");
        assertNull(a.iconItemId(), "texture-path icon has no item id");
    }

    @Test
    void theShippedDemoCasterRosterShipsOffAndIsCleanContent() throws Exception {
        // The demo is an example: it ships switched off, and its content is clean, so an owner who switches it
        // on meets no content warning. What it casts, how often and on which role is content its own $Comment
        // describes, not a mechanic, so none of it is pinned here.
        CasterRoster r = decode(DEMO_ROSTER, CasterRosterAsset.CODEC).toDomain();
        assertFalse(r.enabled(), "the shipped demo authors Enabled false");
        assertTrue(r.hasValidRoleSelector(), "exactly one of Id/Glob authored");
        assertFalse(r.abilities().isEmpty(), "switched on, the example arms something");
        for (CasterEntry e : r.abilities()) {
            assertNotEquals(CasterEntry.Kind.INVALID, e.kind(), "every entry names exactly one of AbilityId/NativeChain");
            assertFalse(e.scopeUnknown(), "every entry's Scope is a known value");
        }
        List<String> findings = ScalingContentValidator.validateCasterRosters(List.of(r));
        assertTrue(findings.isEmpty(), "the shipped example is clean content: " + findings);
    }

    @Test
    void theDemoRosterArmsNothingUntilAPackCopySwitchesItOn() throws Exception {
        // A pack switches the example on by shipping its own copy at the same path with Enabled true: the store
        // replaces a same-id asset whole, so the copy is the shipped body with that one leaf flipped.
        String shipped = resourceText(DEMO_ROSTER);
        String packCopy = shipped.replaceFirst("\"Enabled\"\\s*:\\s*false", "\"Enabled\": true");
        assertNotEquals(shipped, packCopy, "the shipped demo authors Enabled false");
        CasterRoster off = keyed("demo_boss_caster", decodeJson(shipped, CasterRosterAsset.CODEC).toDomain());
        CasterRoster on = keyed("demo_boss_caster", decodeJson(packCopy, CasterRosterAsset.CODEC).toDomain());
        assertTrue(on.enabled(), "the pack's copy is on");
        String role = off.roleId();
        assertNotNull(role, "the demo names one role by Id");
        CasterRoster anyMob = new CasterRoster("pack_any_mob", null, "*", List.of());

        CasterRosterConfig cfg = CasterRosterConfig.getInstance();
        try {
            cfg.mergePackLayer(Map.of("demo_boss_caster", off, "pack_any_mob", anyMob));
            Rosters.rebuild();
            assertEquals(List.of(anyMob), Rosters.casterRosters(), "a roster that is off never reaches the arm set");
            assertSame(anyMob, CasterRosterMatcher.match(role, Rosters.casterRosters()),
                    "and shadows nothing: a broader roster still arms the demo's role");

            cfg.mergePackLayer(Map.of("demo_boss_caster", on, "pack_any_mob", anyMob));
            Rosters.rebuild();
            assertTrue(Rosters.casterRosters().contains(on), "the pack's copy, switched on, reaches the arm set");
            assertSame(on, CasterRosterMatcher.match(role, Rosters.casterRosters()),
                    "and arms the role it names, ahead of the broader roster");
        } finally {
            cfg.mergePackLayer(Map.of());
            Rosters.rebuild();
        }
    }

    @Test
    void casterRosterEnabledDefaultsOnAndCanBeTurnedOff() throws Exception {
        CasterRosterAsset plain = decodeJson("{ \"Role\": { \"Id\": \"Test_Role\" } }", CasterRosterAsset.CODEC);
        assertTrue(plain.toDomain().enabled(), "an absent Enabled is on, as every roster was before the leaf existed");

        CasterRosterAsset off = decodeJson("{ \"Enabled\": false, \"Role\": { \"Id\": \"Test_Role\" } }",
                CasterRosterAsset.CODEC);
        assertFalse(off.toDomain().enabled(), "Enabled false decodes and reaches the runtime roster");

        CasterRosterAsset on = decodeJson("{ \"Enabled\": true, \"Role\": { \"Id\": \"Test_Role\" } }",
                CasterRosterAsset.CODEC);
        assertTrue(on.toDomain().enabled(), "Enabled true decodes");

        BooleanSchema leaf = (BooleanSchema) CasterRosterAsset.CODEC.toSchema(new SchemaContext())
                .getProperties().get("Enabled");
        assertEquals(Boolean.TRUE, leaf.getDefault(),
                "an unauthored Enabled is true, and the exported schema must say so or the editor renders an "
                        + "unchecked box that lies about the effective value");
    }

    @Test
    void casterEntryDecodesItsGatesAndConvertsSecondsToMillis() throws Exception {
        // FIXTURE roster: the seconds-to-milliseconds conversion and the Scope decode on both entry kinds.
        CasterRosterAsset asset = decodeJson("""
                { "Role": { "Id": "Test_Role" },
                  "Abilities": [
                    { "AbilityId": "fireball", "Scope": "BOSS", "CadenceSeconds": 14.0, "JitterSeconds": 3.0 },
                    { "NativeChain": "Test_Chain", "Scope": "HOSTILE", "CadenceSeconds": 6.5, "JitterSeconds": 0.25 }
                  ] }
                """, CasterRosterAsset.CODEC);
        List<CasterEntry> entries = asset.toDomain().abilities();
        assertEquals(2, entries.size());

        CasterEntry ability = entries.get(0);
        assertEquals(CasterEntry.Kind.ABILITY, ability.kind());
        assertEquals("fireball", ability.abilityId());
        assertNull(ability.nativeChain());
        assertEquals(CasterEntry.Scope.BOSS, ability.scope());
        assertFalse(ability.scopeUnknown());
        assertEquals(14_000L, ability.cadenceMs(), "CadenceSeconds 14.0 -> 14000ms");
        assertEquals(3_000L, ability.jitterMs(), "JitterSeconds 3.0 -> 3000ms");

        CasterEntry chain = entries.get(1);
        assertEquals(CasterEntry.Kind.NATIVE_CHAIN, chain.kind());
        assertEquals("Test_Chain", chain.nativeChain());
        assertNull(chain.abilityId());
        assertEquals(CasterEntry.Scope.HOSTILE, chain.scope());
        assertFalse(chain.scopeUnknown());
        assertEquals(6_500L, chain.cadenceMs(), "CadenceSeconds 6.5 -> 6500ms");
        assertEquals(250L, chain.jitterMs(), "JitterSeconds 0.25 -> 250ms");
        assertNull(chain.windup(), "no Windup authored");
    }

    @Test
    void windupBareAnimationIsAModelLevelKeyWithNoSlotOverride() throws Exception {
        CasterRosterAsset asset = decodeJson("""
                { "Role": { "Id": "Test_Role" },
                  "Abilities": [
                    { "AbilityId": "fireball", "Windup": { "Animation": "Hurt" } }
                  ] }
                """, CasterRosterAsset.CODEC);
        CasterEntry.Windup w = asset.toDomain().abilities().get(0).windup();
        assertNotNull(w, "Windup group decodes");
        assertEquals("Hurt", w.animation(), "Windup.Animation");
        assertNull(w.itemAnimations(), "no ItemAnimations authored (a model-level AnimationSets key)");
        assertNull(w.slot(), "no Slot override authored (defaults to Status at play time)");
        assertFalse(w.isItemAnim(), "a bare model-level Animation is not an item-anim pair");
    }

    /** The decoded roster under the id the asset store gives it (its filename); a bare decode carries none. */
    @Nonnull
    private static CasterRoster keyed(@Nonnull String id, @Nonnull CasterRoster r) {
        return new CasterRoster(id, r.roleId(), r.roleGlob(), r.abilities(), r.enabled());
    }

    @Test
    void casterRosterEntryXorViolationsFoldToInvalid() throws Exception {
        CasterRosterAsset asset = decodeJson("""
                { "Role": { "Id": "Test_Role" },
                  "Abilities": [
                    { "Scope": "ANY" },
                    { "AbilityId": "fireball", "NativeChain": "MMO_Dodge" }
                  ] }
                """, CasterRosterAsset.CODEC);
        CasterRoster r = asset.toDomain();
        assertEquals(2, r.abilities().size(), "both malformed entries are KEPT (not dropped) for the validator to see");
        assertEquals(CasterEntry.Kind.INVALID, r.abilities().get(0).kind(), "neither AbilityId nor NativeChain");
        assertEquals(CasterEntry.Kind.INVALID, r.abilities().get(1).kind(), "both AbilityId and NativeChain");
    }

    @Test
    void windupGroupAbsentFoldsToNull() throws Exception {
        CasterRosterAsset asset = decodeJson("""
                { "Role": { "Id": "Test_Role" },
                  "Abilities": [
                    { "AbilityId": "fireball" }
                  ] }
                """, CasterRosterAsset.CODEC);
        CasterEntry entry = asset.toDomain().abilities().get(0);
        assertNull(entry.windup(), "no Windup key authored -> null, zero-cost for every entry that opts out");
    }

    @Test
    void windupItemAnimationPairAndSlotOverrideRoundTrip() throws Exception {
        CasterRosterAsset asset = decodeJson("""
                { "Role": { "Id": "Test_Role" },
                  "Abilities": [
                    { "AbilityId": "fireball",
                      "Windup": { "Animation": "Throw", "ItemAnimations": "Goblin_Item_Anims", "Slot": "Action" } }
                  ] }
                """, CasterRosterAsset.CODEC);
        CasterEntry.Windup w = asset.toDomain().abilities().get(0).windup();
        assertNotNull(w, "Windup group decodes");
        assertEquals("Throw", w.animation(), "Animation (the item-anim pair's animation id)");
        assertEquals("Goblin_Item_Anims", w.itemAnimations(), "ItemAnimations");
        assertEquals("Action", w.slot(), "Slot override");
        assertTrue(w.isItemAnim(), "ItemAnimations authored -> an item-anim pair");
    }

    @Test
    void windupBlankAnimationIsKeptNotDropped() throws Exception {
        // Mirrors the CasterEntry.Kind.INVALID precedent: a malformed Windup group is preserved as a
        // domain object (not silently null) so ScalingContentValidator can flag it as content.
        CasterRosterAsset asset = decodeJson("""
                { "Role": { "Id": "Test_Role" },
                  "Abilities": [
                    { "AbilityId": "fireball", "Windup": { "Slot": "Status" } }
                  ] }
                """, CasterRosterAsset.CODEC);
        CasterEntry.Windup w = asset.toDomain().abilities().get(0).windup();
        assertNotNull(w, "the Windup group is present (even without Animation) so it survives to the validator");
        assertEquals("", w.animation(), "absent Animation folds to blank, not null");
        assertTrue(w.animation().isBlank());
    }

    @Test
    void casterRosterRoleSelectorViolationsPreserveRawValues() throws Exception {
        CasterRosterAsset neither = decodeJson("{ \"Abilities\": [] }", CasterRosterAsset.CODEC);
        CasterRoster neitherRoster = neither.toDomain();
        assertNull(neitherRoster.roleId());
        assertNull(neitherRoster.roleGlob());
        assertTrue(!neitherRoster.hasValidRoleSelector());

        CasterRosterAsset both = decodeJson(
                "{ \"Role\": { \"Id\": \"Dragon_Fire\", \"Glob\": \"Dragon_*\" }, \"Abilities\": [] }",
                CasterRosterAsset.CODEC);
        CasterRoster bothRoster = both.toDomain();
        assertEquals("Dragon_Fire", bothRoster.roleId());
        assertEquals("Dragon_*", bothRoster.roleGlob());
        assertTrue(!bothRoster.hasValidRoleSelector(), "both authored is ALSO invalid (XOR), even though both values decode");
    }

    @Test
    void affixWithoutIconHasNoIcon() {
        Affix plain = new Affix("x", "", "", null, 1, java.util.List.of("*"),
                Affix.KIND_STAT, null, false);
        assertTrue(!plain.hasIcon(), "the pre-icon convenience constructor yields no icon");
        assertNull(plain.iconItemId(), "no item id");
        assertNull(plain.iconTexturePath(), "no texture path");
    }

    @Test
    void decodesBehavioralAffixWithoutEffect() throws Exception {
        Affix a = decode("/Server/MmoMobScaling/Affixes/Vampiric.json", AffixAsset.CODEC).toAffix();
        assertEquals(Affix.KIND_BEHAVIORAL, a.kind(), "Vampiric is behavioral");
        assertEquals("vampiric", a.behaviorId(), "BehaviorId dispatches to the mod-side registry");
        assertTrue(a.allowsRarity("epic") && a.allowsRarity("legendary"), "gated to epic/legendary");
        assertTrue(!a.allowsRarity("rare"), "not allowed on rare");
    }

    @Test
    void theShippedRallyingAffixCriesAndIsCleanContent() throws Exception {
        Affix a = decode("/Server/MmoMobScaling/Affixes/Rallying.json", AffixAsset.CODEC).toAffix();
        assertTrue(a.cries(), "Rallying gives its mob a war cry that rallies someone");
        AffixCry cry = a.cry();
        assertNotNull(cry);
        assertEquals("Mmoscaling_Rallied", cry.buffEffectId(), "the buff the cry puts on");
        assertEquals("Mmoscaling_Rally_Cry", cry.castEffectId(), "the telegraph the mob wears while it cries");
        assertTrue(cry.windupSeconds() > 0.0, "the cry is telegraphed before it lands");
        assertTrue(cry.repeatMaxSeconds() >= cry.repeatMinSeconds(), "the repeat window runs forwards");
        assertTrue(a.allowsRarity("rare") && a.allowsRarity("legendary"), "any tier with a slot may draw it");
        assertTrue(ScalingContentValidator.validateAffixes(List.of(a)).isEmpty(),
                "a cry is the affix's behaviour, so it needs no BehaviorId: "
                        + ScalingContentValidator.validateAffixes(List.of(a)));
    }

    @Test
    void anOwnerEntryRetunesOneLeafAndKeepsTheRestOfTheShippedAffix(@TempDir Path ownerDir) throws Exception {
        AffixAssetConfig assets = AffixAssetConfig.getInstance();
        AffixAsset shipped = decode("/Server/MmoMobScaling/Affixes/Rallying.json", AffixAsset.CODEC);
        try {
            assets.mergePackLayer(Map.of("Rallying", shipped));
            Path file = ownerDir.resolve("affixes.json");
            Files.writeString(file, "{ \"Rallying\": { \"Roll\": { \"Weight\": 3.5 }, \"Cry\": { \"BuffSeconds\": 12.5 } } }",
                    StandardCharsets.UTF_8);
            OwnerLayerReader.apply("test", file, AffixAsset.class, AffixAsset.CODEC, assets, "affix");

            Affix before = shipped.toAffix("Rallying");
            Affix after = assets.resolve("rallying").toAffix("Rallying");
            assertEquals(3.5, after.spawnWeight(), 1e-9, "the owner's weight");
            assertEquals(12.5, after.cry().buffSeconds(), 1e-9, "the owner's buff length");
            assertEquals(before.allowedRarities(), after.allowedRarities(), "Roll's list is kept");
            assertEquals(before.cry().buffEffectId(), after.cry().buffEffectId(), "Cry's other leaves are kept");
            assertEquals(before.cry().windupSeconds(), after.cry().windupSeconds(), 1e-9);
            assertEquals(before.cry().radius(), after.cry().radius(), 1e-9);
            assertEquals(before.displayNameKey(), after.displayNameKey(), "the affix's own words are kept");
            assertEquals(before.kind(), after.kind(), "its kind is kept");
            assertEquals(before.iconItemId(), after.iconItemId(), "its icon is kept");
        } finally {
            assets.mergeOwnerLayer(Map.of());
            assets.mergePackLayer(Map.of());
        }
    }

    @Test
    void aMatchFileDecodesAnOwnerChangesOneLeafOrLandAndAShareOutOfRangeIsHeldAndNamed(@TempDir Path ownerDir)
            throws Exception {
        // FIXTURE bodies, never the shipped numbers.
        MatchAsset file = decodeJson("""
                { "Requires": { "Factors": [ { "Factor": "hytale:mod_installed", "Param": "Fixture:Mod", "Min": 1 } ] },
                  "Health": { "AnswerStat": "Swing", "Crit": true, "Share": 0.6 },
                  "Hits": { "AnswerStat": "Body", "Share": 0.4, "ResistCauses": [ "Physical", " physical ", "Fire" ] },
                  "Lands": { "Near": 0.25, "Far": 0.75 } }
                """, MatchAsset.CODEC);
        assertNotNull(file.requires(), "Requires");
        MatchRule whole = file.toRule("Fixture");
        assertEquals(new MatchRule("Fixture", true, "Swing", true, 0.6, "Body", 0.4, List.of("Physical", "Fire"),
                Map.of("Near", 0.25, "Far", 0.75)), whole, "every leaf reaches the rule, an absent Companions true");
        assertTrue(file.isEnabled(), "an absent Enabled is on");
        MatchRule bare = decodeJson("{ \"Health\": { \"AnswerStat\": \"Swing\" } }", MatchAsset.CODEC).toRule("Bare");
        assertEquals(new MatchRule("Bare", true, "Swing", false, 0.0, "", 0.0, List.of(), Map.of()), bare,
                "an absent Share, side or land answers nothing");

        MatchConfig config = MatchConfig.getInstance();
        try {
            config.mergePackLayer(Map.of("Fixture", file));
            Path owner = ownerDir.resolve("matches.json");
            Files.writeString(owner, "{ \"fixture\": { \"Companions\": false, \"Health\": { \"Share\": 7 },"
                    + " \"Lands\": { \"Far\": -1, \"Other\": 0.5 } } }", StandardCharsets.UTF_8);
            OwnerLayerReader.apply("test", owner, MatchAsset.class, MatchAsset.CODEC, config, "match");
            MatchAsset after = config.resolve("Fixture");
            assertEquals(new MatchRule("Fixture", false, "Swing", true, 1.0, "Body", 0.4, List.of("Physical", "Fire"),
                    Map.of("Near", 0.25, "Far", 0.0, "Other", 0.5)), after.toRule("Fixture"),
                    "the owner's leaves alone change, each share held to 0 through 1");
            assertEquals(2, ScalingContentValidator.validateMatches(Map.of("match 'Fixture'", after)).size(),
                    "Health.Share and Lands.Far are named");
        } finally {
            config.mergeOwnerLayer(Map.of());
            config.mergePackLayer(Map.of());
        }

        Map<String, Schema> leaves = MatchAsset.CODEC.toSchema(new SchemaContext()).getProperties();
        for (String on : List.of("Enabled", "Companions")) {
            assertEquals(Boolean.TRUE, ((BooleanSchema) leaves.get(on)).getDefault(), on + " declares what it plays as");
        }
        assertEquals(Double.valueOf(0.0), ((NumberSchema) MatchAsset.Health.CODEC.toSchema(new SchemaContext())
                .getProperties().get("Share")).getDefault(), "Health.Share");
        assertEquals(Double.valueOf(0.0), ((NumberSchema) MatchAsset.Hits.CODEC.toSchema(new SchemaContext())
                .getProperties().get("Share")).getDefault(), "Hits.Share");
    }

    @Test
    void thePartyLeavesDecodeAndAWorldFileLaysItsOwnOverThem() throws Exception {
        // FIXTURE bodies, never the shipped numbers.
        PartyRule base = MobScalingConfig.overlayParty(decodeJson(
                "{ \"Party\": { \"Enabled\": true, \"BossPerPlayer\": 0.3, \"BossMostPlayers\": 5 } }",
                MobScalingSettingsAsset.CODEC).getParty(), PartyRule.NONE);
        assertEquals(new PartyRule(true, 0.3, 5), base, "all three leaves reach the rule");

        WorldSettings world = WorldSettings.CODEC.decodeJson(RawJsonReader.fromJsonString(
                "{ \"Party\": { \"BossPerPlayer\": 7.0, \"BossMostPlayers\": 0 } }"), new ExtraInfo());
        assertEquals(new PartyRule(true, 1.0, 1), MobScalingConfig.overlayParty(world.getParty(), base),
                "a number out of range is held, and an unwritten leaf keeps the global's");
        assertSame(base, MobScalingConfig.overlayParty(null, base), "a file with no Party group is the global rule");

        List<String> findings = ScalingContentValidator.validateSettings(Map.of("fixture", decodeJson(
                "{ \"Party\": { \"BossPerPlayer\": 7.0, \"BossMostPlayers\": 0 } }", MobScalingSettingsAsset.CODEC)));
        assertEquals(2, findings.size(), "each number written out of range is named: " + findings);
    }

    @Test
    void keyedConfigFoldIsCaseInsensitive() {
        RarityConfig cfg = RarityConfig.getInstance();
        Rarity epic = new Rarity("Epic", "", 20, Step.NONE, 1.5, 2, "aura", java.util.List.of("*"));
        cfg.mergePackLayer(Map.of("Epic", epic));
        assertNotNull(cfg.resolve("epic"), "ids are lower-cased by the fold");
        assertEquals(1.5, cfg.resolve("EPIC").lootMult(), 1e-9, "resolve is case-insensitive");

        AffixConfig acfg = AffixConfig.getInstance();
        Affix armored = new Affix("Armored", "", "", "eff", 3, java.util.List.of("*"), Affix.KIND_STAT, null, true);
        acfg.mergePackLayer(Map.of("Armored", armored));
        assertNotNull(acfg.resolve("armored"), "affix fold lower-cases too");
    }

    private static <T extends JsonAsset<String>> T decode(String resource, AssetBuilderCodec<String, T> codec) throws Exception {
        return codec.decodeJson(RawJsonReader.fromJsonString(resourceText(resource)), new ExtraInfo());
    }

    @Nonnull
    private static String resourceText(@Nonnull String resource) throws Exception {
        try (InputStream in = MobScalingAssetCodecTest.class.getResourceAsStream(resource)) {
            assertNotNull(in, "resource on classpath: " + resource);
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static <T extends JsonAsset<String>> T decodeJson(String json, AssetBuilderCodec<String, T> codec)
            throws Exception {
        return codec.decodeJson(RawJsonReader.fromJsonString(json), new ExtraInfo());
    }

    @Test
    void thePaceStepAndRankGroupsDecodeAndTheirAbsentLeavesReadAsTheSchemaSays() throws Exception {
        // FIXTURE assets, never the shipped numbers.
        MobScalingSettingsAsset settings = decodeJson("{ \"Pace\": { \"Health\": 1.5 } }", MobScalingSettingsAsset.CODEC);
        assertEquals(1.5, settings.getPace().getHealth(), 1e-9, "Pace.Health");
        assertNull(settings.getPace().getDamage(), "an unwritten leaf stays absent, so the fold reads the layer under it");
        WorldSettings world = WorldSettings.CODEC.decodeJson(
                RawJsonReader.fromJsonString("{ \"Pace\": { \"Damage\": 1.25 } }"), new ExtraInfo());
        assertEquals(new Pace(1.5, 1.25), MobScalingConfig.overlayPace(world.getPace(),
                MobScalingConfig.overlayPace(settings.getPace(), Pace.BASE_GAME)), "a world file lays its own leaf over the server's");

        Rarity tier = decodeJson("{ \"Rank\": 7, \"Step\": { \"Health\": 2.5 } }", RarityAsset.CODEC).toRarity("fixture");
        assertEquals(7, tier.rank(), "Rank");
        assertEquals(new Step(2.5, 1.0), tier.step(), "a step's missing leaf adds nothing");
        Rarity bare = decodeJson("{ \"Name\": \"fixture_bare\" }", RarityAsset.CODEC).toRarity("fixture_bare");
        assertEquals(Step.NONE, bare.step(), "no Step group is a plain monster's strength");
        assertTrue(bare.compareStrength(tier) < 0, "a tier with no Rank sorts under a ranked one");
        assertEquals(new Step(1.0, 1.5),
                decodeJson("{ \"Step\": { \"Hits\": 1.5 } }", VariantAsset.CODEC).toVariant("fixture").step(), "a variant's Step");

        assertNeutralDefaults(MobScalingSettingsAsset.Pace.CODEC.toSchema(new SchemaContext()), "Health", "Damage");
        assertNeutralDefaults(StepLeaves.CODEC.toSchema(new SchemaContext()), "Health", "Hits");
    }

    private static void assertNeutralDefaults(@Nonnull ObjectSchema group, @Nonnull String... leaves) {
        for (String leaf : leaves) {
            assertEquals(Double.valueOf(1.0), ((NumberSchema) group.getProperties().get(leaf)).getDefault(),
                    leaf + " declares the 1 an unwritten one plays as");
        }
    }

    @Test
    void schemaDeclaresTheNeutralMultiplierDefault() {
        ObjectSchema multipliers = RarityAsset.Multipliers.CODEC.toSchema(new SchemaContext());
        NumberSchema loot = (NumberSchema) multipliers.getProperties().get("Loot");
        assertEquals(Double.valueOf(1.0), loot.getDefault(),
                "an absent multiplier leaf is the plain 1.0 baseline, and the exported schema must "
                        + "say so or the editor renders 0 and lies about the effective value");
    }
}
