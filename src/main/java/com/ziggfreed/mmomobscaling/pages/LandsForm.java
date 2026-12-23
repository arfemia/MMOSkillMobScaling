package com.ziggfreed.mmomobscaling.pages;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.ui.builder.UIEventBuilder;
import com.ziggfreed.common.i18n.NativeNames;
import com.ziggfreed.common.ui.form.FieldSpec;
import com.ziggfreed.common.ui.form.FormResult;
import com.ziggfreed.common.ui.form.SettingsForm;
import com.ziggfreed.mmomobscaling.asset.LandAsset;
import com.ziggfreed.mmomobscaling.config.LandConfig;
import com.ziggfreed.mmomobscaling.config.MobScalingConfig;
import com.ziggfreed.mmomobscaling.config.MobScalingOwnerWriter;
import com.ziggfreed.mmomobscaling.config.OwnerFiles;
import com.ziggfreed.mmomobscaling.i18n.MobScalingTextUtil;
import com.ziggfreed.mmomobscaling.rarity.Rarity;
import com.ziggfreed.mmomobscaling.roster.Rosters;
import com.ziggfreed.mmomobscaling.world.LandTable;

/**
 * The admin page's Lands tab: how often each land's monsters are special, and how its tiers share those. The rows come
 * from what is loaded when the page opens (every land {@link LandConfig} covers, every tier the roster holds), so a
 * pack's or an owner's own land or tier has its fields with no edit here.
 *
 * <p>The fields hold the owner's own file for each land and nothing else: a blank one is written nowhere and keeps what
 * the land has beneath that file, which its hint names. Only what changed is written, a land's chance and its shares
 * each on its own ({@link MobScalingOwnerWriter#saveLand}).
 */
final class LandsForm {

    private static final String KEY = "mmomobscaling.ui.lands.";
    private static final String NOTE = "note";

    /** One field: its land, and the tier whose share it is; no tier for the land's chance. */
    private record Field(@Nonnull String land, @Nullable Rarity tier) {
    }

    private final String containerSel;
    private final SettingsForm form;

    /** The covered lands by id key, the first land first and the rest by name. */
    private final List<String> lands;

    /** Each header's id to its land. A row's label key is its id too: a refused value names its field by that alone. */
    private final Map<String, String> headers = new LinkedHashMap<>();
    private final Map<String, Field> fields = new LinkedHashMap<>();

    /** What each field held when it was last filled from the owner's files: one that differs was typed in. */
    private final Map<String, String> seeded = new LinkedHashMap<>();

    LandsForm(@Nonnull String containerSel, @Nonnull Message toggleOn, @Nonnull Message toggleOff) {
        this.containerSel = containerSel;
        this.lands = coveredLands();
        List<Rarity> tiers = shownTiers();
        List<FieldSpec> specs = new ArrayList<>();
        specs.add(FieldSpec.note(NOTE, NOTE)); // always the first row: refresh() addresses it by its place
        for (String land : lands) {
            String header = "land|" + land;
            headers.put(header, land);
            specs.add(FieldSpec.header(header, header));
            String chance = header + "|chance";
            fields.put(chance, new Field(land, null));
            specs.add(FieldSpec.chance(chance, chance, chance).withHint("mmomobscaling.ui.hint.lands_chance"));
            for (Rarity tier : tiers) {
                String share = header + "|tier|" + LandTable.key(tier.id());
                fields.put(share, new Field(land, tier));
                specs.add(FieldSpec.number(share, share, share).withHint("mmomobscaling.ui.hint.lands_share"));
            }
        }
        this.form = new SettingsForm(specs, toggleOn, toggleOff);
        lands.forEach(this::seed);
    }

    @Nonnull
    private static List<String> coveredLands() {
        String first = OwnerFiles.idKey(LandConfig.FIRST_LAND);
        Set<String> rest = new TreeSet<>(LandConfig.getInstance().tables().keySet());
        List<String> out = new ArrayList<>();
        if (rest.remove(first)) {
            out.add(first);
        }
        out.addAll(rest);
        return List.copyOf(out);
    }

    /** Every loaded tier by {@code Rank}, but one that only ever comes by force: its families force it and no land names it. */
    @Nonnull
    private static List<Rarity> shownTiers() {
        Set<String> named = new HashSet<>();
        for (LandAsset file : LandConfig.getInstance().layers().values()) {
            if (file.getTiers() != null) {
                file.getTiers().keySet().forEach(tier -> named.add(LandTable.key(tier)));
            }
        }
        return Rosters.rarity().ladder().stream()
                .filter(tier -> !tier.familyFilter().hasForce() || named.contains(LandTable.key(tier.id())))
                .toList();
    }

    /** Append every row, bound and filled, with its note and hints as they stand now. */
    void build(@Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events) {
        form.buildRows(cmd, events, containerSel, this::text);
        refresh(cmd);
    }

    /** Keep a typed value; false when {@code fieldId} is not one of this form's. */
    boolean cache(@Nonnull String fieldId, @Nonnull String value) {
        return form.cache(fieldId, value);
    }

    /**
     * Push the note and every hint again into the rows already built. Owed after anything that moves them: the special
     * monsters switch, a preset (its chance is the first land's) and a save here (every other land inherits the first).
     */
    void refresh(@Nonnull UICommandBuilder cmd) {
        cmd.set(containerSel + "[0] #Note.TextSpans", noteText());
        fields.forEach((id, field) -> {
            FieldSpec spec = form.spec(id);
            Message inherits = form.value(id).isBlank() ? Message.raw(inherited(field)) : null;
            form.applyHint(cmd, containerSel, id, MobScalingAdminPage.hint(spec.hintKey(), inherits));
        });
    }

    /**
     * Write every land whose fields changed, then push the fields of every land as the files now hold them, those with
     * nothing typed included; one that could not be written keeps what was typed.
     *
     * @return what went wrong, for the status line; null when everything typed is saved
     */
    @Nullable
    Message save(@Nonnull UICommandBuilder cmd) {
        if (lands.isEmpty()) {
            return MobScalingAdminPage.tr(KEY + "empty");
        }
        FormResult typed = form.collectLeaves(true);
        if (!typed.ok()) {
            return invalid(fields.get(typed.errorLabelKey()));
        }
        Set<String> chances = new HashSet<>(); // the lands whose chance changed
        Set<String> shares = new HashSet<>(); // and those with a changed share
        for (Map.Entry<String, Field> field : fields.entrySet()) {
            // A share is any number from 0 up as far as the form reads it, and "Infinity" is one.
            if (typed.leaves().get(field.getKey()) instanceof Double number && number.isInfinite()) {
                return invalid(field.getValue());
            }
            if (!form.value(field.getKey()).trim().equals(seeded.get(field.getKey()))) {
                (field.getValue().tier() == null ? chances : shares).add(field.getValue().land());
            }
        }
        boolean saved = true;
        for (String land : lands) {
            if (!chances.contains(land) && !shares.contains(land)) {
                continue;
            }
            if (write(land, chances.contains(land), shares.contains(land), typed.leaves())) {
                seed(land);
            } else {
                saved = false;
            }
        }
        // A write rereads every land's file, so a land nobody typed in is filled again too, once the last write is done.
        for (String land : lands) {
            if (!chances.contains(land) && !shares.contains(land)) {
                seed(land);
            }
        }
        form.applyValues(cmd, containerSel);
        refresh(cmd);
        return saved ? null : MobScalingAdminPage.tr("mmomobscaling.ui.status.lands_save_failed");
    }

    /** Write the groups of {@code land} that changed, its chance and its shares each on its own; the rest of its file stays. */
    private boolean write(@Nonnull String land, boolean chanceChanged, boolean sharesChanged,
            @Nonnull Map<String, Object> typed) {
        Double chance = null;
        Map<String, Double> shares = new LinkedHashMap<>();
        for (Map.Entry<String, Field> field : fields.entrySet()) {
            if (!field.getValue().land().equals(land)) {
                continue;
            }
            Double number = (Double) typed.get(field.getKey());
            Rarity tier = field.getValue().tier();
            if (tier == null) {
                chance = number;
            } else if (sharesChanged) {
                shares.put(tier.id(), number);
            }
        }
        return MobScalingOwnerWriter.saveLand(LandConfig.getInstance().spelled(land), chanceChanged, chance, shares);
    }

    /**
     * Fill {@code land}'s fields from the owner's own file for it, each number as it counts. A tier left out of a
     * {@code Tiers} that file writes never rolls, so it reads 0 and not blank.
     */
    private void seed(@Nonnull String land) {
        LandAsset file = LandConfig.getInstance().ownerFile(land);
        LandTable own = file == null ? LandTable.NONE
                : LandTable.NONE.with(file.getSpecialChance(), file.getTiers());
        fields.forEach((id, field) -> {
            if (!field.land().equals(land)) {
                return;
            }
            boolean written = file != null
                    && (field.tier() == null ? file.getSpecialChance() != null : file.getTiers() != null);
            String value = written ? number(own, field) : "";
            form.seedValue(id, value);
            seeded.put(id, value);
        });
    }

    /** What a blank field stands for: the number the land has beneath the owner's file. */
    @Nonnull
    private static String inherited(@Nonnull Field field) {
        return number(LandConfig.getInstance().beneathOwner(field.land()), field);
    }

    @Nonnull
    private static String number(@Nonnull LandTable table, @Nonnull Field field) {
        return MobScalingAdminPage.num(
                field.tier() == null ? table.specialChance() : table.shareOf(field.tier().id()));
    }

    @Nonnull
    private Message noteText() {
        return MobScalingAdminPage.tr(KEY + (lands.isEmpty() ? "empty"
                : MobScalingConfig.getInstance().specials() ? NOTE : "off"));
    }

    @Nonnull
    private static Message landName(@Nonnull String land) {
        return NativeNames.zoneNameMsg(LandConfig.getInstance().spelled(land));
    }

    @Nonnull
    private static Message fieldName(@Nonnull Field field) {
        return field.tier() == null ? MobScalingAdminPage.tr(KEY + "chance") : MobScalingAdminPage.tr(KEY + "share")
                .param("tier", MobScalingAdminPage.tr(MobScalingTextUtil.rarityNameKey(field.tier())));
    }

    @Nonnull
    private static Message invalid(@Nonnull Field field) {
        return MobScalingAdminPage.tr("mmomobscaling.ui.status.invalid_land").param("field", fieldName(field))
                .param("land", landName(field.land()));
    }

    /** What a row's label or hint key reads: a row built here by its own id, anything else a lang key. */
    @Nonnull
    private Message text(@Nonnull String key) {
        if (key.equals(NOTE)) {
            return noteText();
        }
        String land = headers.get(key);
        if (land != null) {
            return landName(land);
        }
        Field field = fields.get(key);
        return field != null ? fieldName(field) : MobScalingAdminPage.tr(key);
    }
}
