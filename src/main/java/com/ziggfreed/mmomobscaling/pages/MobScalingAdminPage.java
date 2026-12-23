package com.ziggfreed.mmomobscaling.pages;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.packets.interface_.CustomPageLifetime;
import com.hypixel.hytale.protocol.packets.interface_.CustomUIEventBindingType;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.ui.builder.UIEventBuilder;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.ui.SettingsUiUtil;
import com.ziggfreed.common.ui.ZigPage;
import com.ziggfreed.common.ui.ZigRichButton;
import com.ziggfreed.common.ui.form.FieldSpec;
import com.ziggfreed.common.ui.form.FormResult;
import com.ziggfreed.common.ui.form.SettingsForm;
import com.ziggfreed.common.ui.kit.Picture;
import com.ziggfreed.common.ui.kit.ViewTabPainter;
import com.ziggfreed.common.ui.kit.ZigTokens;
import com.ziggfreed.common.world.WorldSelector;
import com.ziggfreed.mmomobscaling.asset.MobScalingSettingsAsset;
import com.ziggfreed.mmomobscaling.asset.MobScalingSettingsAsset.Hud;
import com.ziggfreed.mmomobscaling.asset.MobScalingSettingsAsset.InspectorHud;
import com.ziggfreed.mmomobscaling.asset.MobScalingSettingsAsset.Party;
import com.ziggfreed.mmomobscaling.asset.WorldSettings;
import com.ziggfreed.mmomobscaling.config.LandConfig;
import com.ziggfreed.mmomobscaling.config.MobScalingConfig;
import com.ziggfreed.mmomobscaling.config.MobScalingOwnerWriter;
import com.ziggfreed.mmomobscaling.config.OwnerFiles;
import com.ziggfreed.mmomobscaling.config.WorldSettingsConfig;
import com.ziggfreed.mmomobscaling.hud.MobInspectorHud;
import com.ziggfreed.mmomobscaling.hud.ZoneDifficultyHud;
import com.ziggfreed.mmomobscaling.scaling.Pace;
import com.ziggfreed.mmomobscaling.scaling.PartyRule;

/**
 * The in-game admin config page for MMO Mob Scaling ({@code /mobscaling ui}). SPEC-DRIVEN: four
 * {@link SettingsForm} instances (Global, Zone HUD, Inspector HUD and a per-world {@code Worlds/*.json}
 * editor) each render from an ordered {@link FieldSpec} list ({@link #buildGlobalSpecs()} /
 * {@link #buildZoneSpecs()} / {@link #buildInspectorSpecs()} / {@link #buildWorldSpecs()}) through the
 * shared ziggfreed-common {@code ui/form} engine - a new knob later is one spec line here plus one lang
 * key, never a new {@code .ui} row or a new codec field on {@link EventData}. The Worlds tab is a
 * TWO-PANEL layout (a scrolling list on the left, the add/edit editor on the right); every
 * hint/note WRAPS ({@code ZigFormNoteRow}, multi-line).
 *
 * <p><b>Never reopens itself.</b> Every event but a typed value answers with a PARTIAL {@link #sendUpdate}, so
 * the scroll position never resets. A list change (save/remove) clears + re-appends + rebinds the list rows in the
 * SAME update - the official {@code ChangeModelPage} pattern (jar {@code Model} plugin,
 * {@code buildModelList}). {@code EventData} carries exactly five keys: {@code Action}/{@code Tab}/
 * {@code Id}/{@code Field}/{@code @Value} ({@code Id} is the id of the world row a button sits
 * in); a {@code "field"} action just caches the raw value (no packet), a {@code "press"} flips +
 * persists a toggle, everything else builds a small {@link UICommandBuilder} and finishes with a status
 * line + {@link #sendUpdate}.
 *
 * <p>Global/HUD edits persist through the ONE write-back path ({@link MobScalingOwnerWriter} -> the
 * owner file -> {@code refreshFromDisk}); world edits write their own file
 * ({@link MobScalingOwnerWriter#saveWorldFile}/{@code deleteWorldFile} -> the worlds refold). The world editor seeds from the AUTHORED body of the file
 * ({@link WorldSettingsConfig#authoredById}), NOT the folded-effective view: seeding the merged view and saving back would materialize every inherited leaf
 * into the file and silently break inheritance - authored-seeding keeps blank field = inherit faithful,
 * and the per-field hint says what a blank field currently inherits. HUD / preset edits live-apply to
 * all online players. All labelled buttons are RICH ({@link ZigRichButton} /
 * {@link SettingsUiUtil#setToggle}); all display text is a client-resolved {@link Message} on
 * {@code .TextSpans}, and every display number is a TYPED param the player's own client formats.
 *
 * <p><b>Access:</b> gated by the {@code /mobscaling ui} command's {@code hytale:Admin} permission group
 * (the only way to open this page).
 */
public final class MobScalingAdminPage extends ZigPage<MobScalingAdminPage.EventData> {

    private static final String UI = "Pages/MmoscalingAdminPage.ui";
    // The world-list row template: a MOD-LOCAL row (not common's Pages/ZigListRow.ui) so a long world
    // id/match pattern wraps to two lines instead of truncating in this page's 300px list panel.
    private static final String ROW = "Pages/MmoscalingWorldRow.ui";

    private static final String STATUS_SEL = "#MmoscalingStatus";
    private static final String PRESET_DROPDOWN_SEL = "#MmoscalingPresetDropdown";
    private static final String GLOBAL_FORM_SEL = "#MmoscalingGlobalForm";
    private static final String ZONE_FORM_SEL = "#MmoscalingZoneForm";
    private static final String INSPECTOR_FORM_SEL = "#MmoscalingInspectorForm";
    private static final String WORLD_FORM_SEL = "#MmoscalingWorldForm";
    private static final String WORLD_LIST = "#MmoscalingWorldList";
    private static final String WORLD_EMPTY_SEL = "#MmoscalingWorldEmpty";
    // The per-maintainer style for an editor hint's "Inherits: X" segment: white + bold, label and
    // substituted value alike (Message#color/#bold mutate + return the SAME instance, so both the
    // wrapping frame message and the nested value param need the call - see inheritsSegment). The
    // kit's brightest ink.
    private static final String INHERITS_COLOR = ZigTokens.INK_BRIGHT;

    // World-form field ids referenced outside the spec table (id derivation, self-Parent check).
    private static final String F_WORLD_ID = "worldId";
    private static final String F_WORLD_MATCH = "worldMatch";
    private static final String F_WORLD_CONFIGS = "worldConfigs";
    private static final String F_WORLD_EXCLUDES = "worldExcludes";
    private static final String F_WORLD_PARENT = "worldParent";
    // The world editor's id spec writes a SENTINEL leaf path, not a real codec key: popped from the
    // collected leaves before every save (a world file has no "$Id" field - the filename IS the id).
    private static final String ID_LEAF = "$Id";
    // Leaf paths shared between two spec tables (global/world) or a spec + its instant-toggle saver,
    // named once so the two call sites can never drift apart.
    private static final String LEAF_SPECIALS = "Specials";
    private static final String LEAF_FIRST_LAND_CHANCE = "RaritySpawnChance";
    private static final String LEAF_PARTY_ENABLED = "Party.Enabled";

    // The 9 named corner presets (technical ids, shown literally in the position dropdowns).
    private static final String[] POSITIONS = {
            "TOP_LEFT", "TOP_CENTER", "TOP_RIGHT",
            "CENTER_LEFT", "CENTER", "CENTER_RIGHT",
            "BOTTOM_LEFT", "BOTTOM_CENTER", "BOTTOM_RIGHT"
    };
    // The per-world dropdowns lead with the Inherit pseudo-value (a blank/inherit leaf falls through the
    // Parent chain to the global corner).
    private static final String[] POSITIONS_INHERIT = {
            "inherit",
            "TOP_LEFT", "TOP_CENTER", "TOP_RIGHT",
            "CENTER_LEFT", "CENTER", "CENTER_RIGHT",
            "BOTTOM_LEFT", "BOTTOM_CENTER", "BOTTOM_RIGHT"
    };

    private static final List<FieldSpec> GLOBAL_SPECS = buildGlobalSpecs();
    private static final List<FieldSpec> ZONE_SPECS = buildZoneSpecs();
    private static final List<FieldSpec> INSPECTOR_SPECS = buildInspectorSpecs();
    private static final List<FieldSpec> WORLD_SPECS = buildWorldSpecs();

    /** One tab: its event id, the section it shows, its label key. */
    private record Tab(@Nonnull String id, @Nonnull String sectionSel, @Nonnull String labelKey) {
    }

    // The tab strip's host: ziggfreed-common's ViewTabPainter appends one view tab per entry below, in order.
    private static final String TAB_BAR = "#MmoscalingTabBar";

    private static final List<Tab> TABS = List.of(
            new Tab("global", "#MmoscalingSectionGlobal", "mmomobscaling.ui.tab.global"),
            new Tab("zonehud", "#MmoscalingSectionZoneHud", "mmomobscaling.ui.tab.zone_hud"),
            new Tab("inspector", "#MmoscalingSectionInspector", "mmomobscaling.ui.tab.inspector"),
            new Tab("worlds", "#MmoscalingSectionWorlds", "mmomobscaling.ui.tab.worlds"));

    private final SettingsForm globalForm;
    private final SettingsForm zoneForm;
    private final SettingsForm inspectorForm;
    private final SettingsForm worldForm;

    // Instant-persist toggle registry (global/zone/inspector "press" actions): id -> current-state
    // read, persist call, optional live HUD apply, and the status key to show. Built once in the
    // constructor (bound to the singleton MobScalingConfig, which never changes identity).
    private final Map<String, ToggleDef> toggleDefs;

    private String activeTab = "global";

    @Nullable private Message statusMessage;
    private boolean statusIsError;

    /**
     * Put the admin page up for {@code player}: the one way it opens, for {@code /mobscaling ui} and for the owner
     * menu's tile alike. The caller has already asked who may; world thread.
     */
    public static boolean open(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store,
            @Nonnull Player player, @Nonnull PlayerRef playerRef) {
        player.getPageManager().openCustomPage(ref, store, new MobScalingAdminPage(playerRef));
        return true;
    }

    private MobScalingAdminPage(@Nonnull PlayerRef playerRef) {
        super(playerRef, CustomPageLifetime.CanDismissOrCloseThroughInteraction, EventData.CODEC);
        Message toggleOn = tr("mmomobscaling.ui.toggle.on");
        Message toggleOff = tr("mmomobscaling.ui.toggle.off");
        this.globalForm = new SettingsForm(GLOBAL_SPECS, toggleOn, toggleOff);
        this.zoneForm = new SettingsForm(ZONE_SPECS, toggleOn, toggleOff);
        this.inspectorForm = new SettingsForm(INSPECTOR_SPECS, toggleOn, toggleOff);
        this.worldForm = new SettingsForm(WORLD_SPECS, toggleOn, toggleOff);

        MobScalingConfig cfg = MobScalingConfig.getInstance();
        reseedGlobalFromConfig(cfg);
        reseedZoneFromConfig(cfg);
        reseedInspectorFromConfig(cfg);
        seedWorldForm("", null, null);
        this.toggleDefs = buildToggleDefs(cfg);
    }

    // ---------------------------------------------------------------------
    // Build (full page, once per open)
    // ---------------------------------------------------------------------

    @Override
    protected void buildPage(@Nonnull Ref<EntityStore> ref, @Nonnull UICommandBuilder cmd,
            @Nonnull UIEventBuilder events, @Nonnull Store<EntityStore> store) {
        cmd.append(UI);
        MobScalingConfig cfg = MobScalingConfig.getInstance();

        cmd.set("#MmoscalingTitle.TextSpans", tr("mmomobscaling.ui.title"));
        SettingsUiUtil.bindButton(events, "#CloseButton", "close");

        buildTabs(cmd, events);

        buildPresetRow(cmd, events, cfg);
        globalForm.buildRows(cmd, events, GLOBAL_FORM_SEL, MobScalingAdminPage::tr);
        actionButton(cmd, events, "#MmoscalingGlobalSave", "mmomobscaling.ui.button.save_tab", "saveGlobal");

        zoneForm.buildRows(cmd, events, ZONE_FORM_SEL, MobScalingAdminPage::tr);
        actionButton(cmd, events, "#MmoscalingZoneSave", "mmomobscaling.ui.button.save_tab", "saveZone");

        inspectorForm.buildRows(cmd, events, INSPECTOR_FORM_SEL, MobScalingAdminPage::tr);
        actionButton(cmd, events, "#MmoscalingInspectorSave", "mmomobscaling.ui.button.save_tab", "saveInspector");

        buildWorldList(cmd, events);
        rowLabel(cmd, "#MmoscalingWorldEditorHeader", "mmomobscaling.ui.world.editor_header");
        worldForm.buildRows(cmd, events, WORLD_FORM_SEL, MobScalingAdminPage::tr);
        actionButton(cmd, events, "#MmoscalingWorldNew", "mmomobscaling.ui.world.new", "clearWorld");
        actionButton(cmd, events, "#MmoscalingWorldSave", "mmomobscaling.ui.button.save_world", "saveWorld");
        actionButton(cmd, events, "#MmoscalingWorldClear", "mmomobscaling.ui.button.clear", "clearWorld");

        SettingsUiUtil.setStatus(cmd, STATUS_SEL, statusMessage, statusIsError);
    }

    /**
     * The tab strip and the section it shows, at build and on every switch: the strip is cleared and every tab
     * appended again as ziggfreed-common's view tab (the game's header tab, the chosen one in its gold frame),
     * each bound to its switch, then exactly the active tab's section is shown. A switch's update carries the
     * new tabs' bindings, as a list rebuild here does.
     */
    private void buildTabs(@Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events) {
        cmd.clear(TAB_BAR);
        for (Tab tab : TABS) {
            boolean active = activeTab.equals(tab.id());
            ViewTabPainter.append(cmd, events, TAB_BAR, tr(tab.labelKey()), Picture.NONE, active,
                    com.hypixel.hytale.server.core.ui.builder.EventData.of("Action", "tab").append("Tab", tab.id()));
            cmd.set(tab.sectionSel() + ".Visible", active);
        }
    }

    /** The preset dropdown stays hand-built (its entries are dynamic, unlike every fixed FieldSpec). */
    private void buildPresetRow(@Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events,
            @Nonnull MobScalingConfig cfg) {
        rowLabel(cmd, "#MmoscalingPresetLabel", "mmomobscaling.ui.global.preset");
        List<String> presets = cfg.availablePresetNames();
        if (presets.isEmpty()) {
            presets = List.of(cfg.getActivePreset());
        }
        String[] presetArr = presets.toArray(new String[0]);
        SettingsUiUtil.populate(cmd, PRESET_DROPDOWN_SEL, presetArr, presetArr, cfg.getActivePreset());
        // Hand-bound (not SettingsUiUtil.bindDropdown, which pushes "@DropdownValue" - this page's
        // EventData only carries the SettingsForm-shaped "@Value" key).
        events.addEventBinding(CustomUIEventBindingType.ValueChanged, PRESET_DROPDOWN_SEL,
                com.hypixel.hytale.server.core.ui.builder.EventData.of("Action", "selectPreset")
                        .append("@Value", PRESET_DROPDOWN_SEL + ".Value"),
                false);
    }

    /** Clear + re-append + rebind every world row (the {@code ChangeModelPage.buildModelList} pattern). */
    private void buildWorldList(@Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events) {
        cmd.clear(WORLD_LIST);
        WorldSettingsConfig worlds = WorldSettingsConfig.getInstance();
        Map<String, WorldSettings> view = worlds.foldedView();
        Set<String> owned = worlds.ownerAuthoredIds();
        cmd.set(WORLD_EMPTY_SEL + ".Visible", view.isEmpty());
        if (view.isEmpty()) {
            cmd.set(WORLD_EMPTY_SEL + ".TextSpans", tr("mmomobscaling.ui.world.empty"));
        }
        int i = 0;
        for (Map.Entry<String, WorldSettings> e : view.entrySet()) {
            String id = e.getKey();
            WorldSettings ws = e.getValue();
            String rowSel = WORLD_LIST + "[" + i++ + "]";
            cmd.append(WORLD_LIST, ROW);
            cmd.set(rowSel + " #Title.Text", id);
            cmd.set(rowSel + " #Sub.Text", worldSummary(worlds, id, ws));
            boolean isOwner = owned.contains(id);
            cmd.set(rowSel + " #Badge.Visible", true);
            cmd.set(rowSel + " #Badge.TextSpans", tr(isOwner ? "mmomobscaling.ui.world.badge_override"
                    : "mmomobscaling.ui.world.badge_default"));
            ZigRichButton.text(cmd, rowSel + " #EditBtn", tr("mmomobscaling.ui.button.edit"));
            SettingsUiUtil.bindButton(events, rowSel + " #EditBtn", "editWorld", "Id", id);
            // Only an owner-dir FILE is removable (deleting it re-exposes a same-id jar/pack file).
            cmd.set(rowSel + " #RemoveBtn.Visible", isOwner);
            if (isOwner) {
                ZigRichButton.text(cmd, rowSel + " #RemoveBtn", tr("mmomobscaling.ui.button.remove"));
                SettingsUiUtil.bindButton(events, rowSel + " #RemoveBtn", "removeWorld", "Id", id);
            }
        }
    }

    // ---------------------------------------------------------------------
    // Events (never reopens; every branch answers with a partial sendUpdate but "field", which only keeps the
    // typed value until a save or a press reads it and sends nothing)
    // ---------------------------------------------------------------------

    @Override
    public void handleDataEvent(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store,
            @Nonnull EventData data) {
        String action = data.action == null ? "" : data.action;
        switch (action) {
            case "close" -> close();
            case "tab" -> handleTab(data.tab);
            case "field" -> handleField(data.field, data.value);
            case "press" -> handlePress(data.field);
            case "selectPreset" -> handleSelectPreset(data.value);
            case "saveGlobal" -> handleSaveGlobal();
            case "saveZone" -> handleSaveZone();
            case "saveInspector" -> handleSaveInspector();
            case "editWorld" -> handleEditWorld(data.id);
            case "removeWorld" -> handleRemoveWorld(data.id);
            case "saveWorld" -> handleSaveWorld();
            case "clearWorld" -> handleClearWorld();
            default -> { }
        }
    }

    /** A value-changed event: cache-only, on every form (no packet - the control already reflects the typed value). */
    private void handleField(@Nullable String fieldId, @Nullable String value) {
        if (fieldId == null || value == null) {
            return;
        }
        if (!globalForm.cache(fieldId, value) && !zoneForm.cache(fieldId, value)
                && !inspectorForm.cache(fieldId, value)) {
            worldForm.cache(fieldId, value);
        }
    }

    /**
     * A tab click: repaint the strip on the chosen tab and show its section. A view tab's binding waits for this
     * answer, so even a click naming no known tab is answered (the strip repainted on the tab already showing).
     */
    private void handleTab(@Nullable String tab) {
        for (Tab each : TABS) {
            if (each.id().equals(tab)) {
                this.activeTab = tab;
            }
        }
        UICommandBuilder cmd = new UICommandBuilder();
        UIEventBuilder events = new UIEventBuilder();
        buildTabs(cmd, events);
        sendUpdate(cmd, events, false);
    }

    /** An instant-persist toggle click, driven by {@link #toggleDefs}. */
    private void handlePress(@Nullable String fieldId) {
        if (fieldId == null) {
            return;
        }
        ToggleDef def = toggleDefs.get(fieldId);
        if (def == null) {
            return;
        }
        boolean next = !def.current().getAsBoolean();
        def.save().accept(next);
        if (def.liveApply() != null) {
            def.liveApply().accept(next);
        }
        def.form().seedValue(fieldId, next ? "on" : "off");
        UICommandBuilder cmd = new UICommandBuilder();
        def.form().applyValue(cmd, def.containerSel(), fieldId);
        ok(def.statusKey());
        finish(cmd);
    }

    private void handleSelectPreset(@Nullable String name) {
        if (name == null || name.isBlank()) {
            return;
        }
        MobScalingConfig cfg = MobScalingConfig.getInstance();
        UICommandBuilder cmd = new UICommandBuilder();
        if (!cfg.swapActivePreset(name)) {
            err("mmomobscaling.ui.status.unknown_preset");
            finish(cmd);
            return;
        }
        MobScalingOwnerWriter.saveActivePreset(cfg.getActivePreset());
        reseedGlobalFromConfig(cfg);
        reseedZoneFromConfig(cfg);
        reseedInspectorFromConfig(cfg);
        globalForm.applyValues(cmd, GLOBAL_FORM_SEL);
        zoneForm.applyValues(cmd, ZONE_FORM_SEL);
        inspectorForm.applyValues(cmd, INSPECTOR_FORM_SEL);
        refreshHuds();
        ok("mmomobscaling.ui.status.saved");
        finish(cmd);
    }

    private void handleSaveGlobal() {
        UICommandBuilder cmd = new UICommandBuilder();
        FormResult result = globalForm.collectLeaves(false);
        if (!result.ok()) {
            emitInvalidField(result);
            finish(cmd);
            return;
        }
        Map<String, Object> leaves = new LinkedHashMap<>(result.leaves());
        if (!parseFirstLandChance(leaves, "on".equals(globalForm.value("specials")))) {
            err(tr("mmomobscaling.ui.status.invalid_field").param("field", tr("mmomobscaling.ui.global.rarity")));
            finish(cmd);
            return;
        }
        MobScalingOwnerWriter.saveLeaves(leaves);
        MobScalingConfig cfg = MobScalingConfig.getInstance();
        reseedGlobalFromConfig(cfg); // reflect fold-clamped values (e.g. Pace) back
        globalForm.applyValues(cmd, GLOBAL_FORM_SEL);
        ok("mmomobscaling.ui.status.saved");
        finish(cmd);
    }

    /**
     * Turn the first land's special chance from its typed text into what the save writes, in place: a blank removes
     * the leaf (the land's own file decides again), a number from 0 to 1 becomes that {@code Double}. A 0 also writes
     * {@code Specials} as its switch shows, so a 0 typed here is the first land's alone and is never read as special
     * monsters off everywhere ({@link MobScalingConfig#reportSpecialsOff()}). {@code false} = anything else typed.
     */
    static boolean parseFirstLandChance(@Nonnull Map<String, Object> leaves, boolean specials) {
        Object typed = leaves.get(LEAF_FIRST_LAND_CHANCE);
        String text = typed == null ? "" : typed.toString().trim();
        if (text.isEmpty()) {
            leaves.put(LEAF_FIRST_LAND_CHANCE, null);
            return true;
        }
        double chance;
        try {
            chance = Double.parseDouble(text);
        } catch (NumberFormatException e) {
            return false;
        }
        if (!(chance >= 0.0 && chance <= 1.0)) {
            return false;
        }
        leaves.put(LEAF_FIRST_LAND_CHANCE, chance);
        if (chance == 0.0) {
            leaves.put(LEAF_SPECIALS, specials);
        }
        return true;
    }

    private void handleSaveZone() {
        UICommandBuilder cmd = new UICommandBuilder();
        FormResult result = zoneForm.collectLeaves(false);
        if (!result.ok()) {
            emitInvalidField(result);
            finish(cmd);
            return;
        }
        MobScalingOwnerWriter.saveLeaves(result.leaves());
        MobScalingConfig cfg = MobScalingConfig.getInstance();
        // The save is the GLOBAL corner; a world authoring its own keeps it, so each online HUD
        // re-resolves the corner its own world configures.
        ZoneDifficultyHud.refreshPositionForAllOnline();
        reseedZoneFromConfig(cfg);
        zoneForm.applyValues(cmd, ZONE_FORM_SEL);
        ok("mmomobscaling.ui.status.saved");
        finish(cmd);
    }

    private void handleSaveInspector() {
        UICommandBuilder cmd = new UICommandBuilder();
        FormResult result = inspectorForm.collectLeaves(false);
        if (!result.ok()) {
            emitInvalidField(result);
            finish(cmd);
            return;
        }
        MobScalingOwnerWriter.saveLeaves(result.leaves());
        MobScalingConfig cfg = MobScalingConfig.getInstance();
        MobInspectorHud.refreshPositionForAllOnline();
        reseedInspectorFromConfig(cfg);
        inspectorForm.applyValues(cmd, INSPECTOR_FORM_SEL);
        ok("mmomobscaling.ui.status.saved");
        finish(cmd);
    }

    /** Seed the editor from the AUTHORED body (see the class javadoc) + the id itself; no status change. */
    private void handleEditWorld(@Nullable String id) {
        if (id == null || id.isBlank()) {
            return;
        }
        WorldSettingsConfig worlds = WorldSettingsConfig.getInstance();
        seedWorldForm(id, worlds.authoredById(id), worlds.parentOf(id));
        UICommandBuilder cmd = new UICommandBuilder();
        worldForm.applyValues(cmd, WORLD_FORM_SEL);
        refreshWorldHints(cmd, id);
        sendUpdate(cmd, null, false);
    }

    private void handleRemoveWorld(@Nullable String id) {
        if (id == null || id.isBlank()) {
            return;
        }
        MobScalingOwnerWriter.deleteWorldFile(id);
        refreshHuds(); // the deleted file may have parked a HUD in its own corner
        seedWorldForm("", null, null); // never leave the editor pointing at a deleted file
        UICommandBuilder cmd = new UICommandBuilder();
        worldForm.applyValues(cmd, WORLD_FORM_SEL);
        UIEventBuilder events = new UIEventBuilder();
        buildWorldList(cmd, events);
        ok("mmomobscaling.ui.status.world_deleted");
        finish(cmd, events);
    }

    /**
     * Id derives from the World id field, falling back to the first Match pattern, then the first
     * GameplayConfig key (all sanitized); at least one of the three must be non-blank (a blank selector
     * with an id is legal - it authors a pool-only BASE file). A self-{@code Parent} is rejected. On
     * success the id field reflects the final id and the world list is rebuilt in the same update.
     */
    private void handleSaveWorld() {
        UICommandBuilder cmd = new UICommandBuilder();
        String rawId = worldForm.value(F_WORLD_ID).trim();
        String firstTarget = firstCsvEntry(worldForm.value(F_WORLD_MATCH));
        if (firstTarget == null) {
            firstTarget = firstCsvEntry(worldForm.value(F_WORLD_CONFIGS));
        }
        if (rawId.isEmpty() && firstTarget == null) {
            err("mmomobscaling.ui.status.id_or_match_required");
            finish(cmd);
            return;
        }
        String id = OwnerFiles.sanitizeFileId(rawId.isEmpty() ? firstTarget : rawId);
        String rawParent = worldForm.value(F_WORLD_PARENT).trim();
        // Compare through the SAME sanitizer both sides go through for the filename, not the raw
        // typed text - otherwise worldId "a b" + Parent "a b" (both sanitize to "a_b") slips past.
        if (!rawParent.isEmpty() && OwnerFiles.sanitizeFileId(rawParent).equalsIgnoreCase(id)) {
            err("mmomobscaling.ui.status.invalid_parent");
            finish(cmd);
            return;
        }
        FormResult result = worldForm.collectLeaves(true);
        if (!result.ok()) {
            emitInvalidField(result);
            finish(cmd);
            return;
        }
        // The three Where leaves are CSV fields, so each collects as the LIST the schema wants, and an
        // empty one collects as a null leaf (a removal) - three blank selector fields are exactly "no
        // Where" = a pool-only base. Nothing extra to enforce here.
        Map<String, Object> leaves = new LinkedHashMap<>(result.leaves());
        leaves.remove(ID_LEAF); // the sentinel: never a real codec key on the world file
        // The biome name-key prefix is a TEXT field where an EMPTY string is a value (no prefix) and it
        // seeds as the same blank an unauthored prefix does, so a file that deliberately authors an
        // empty prefix keeps it across a Save instead of falling back to the inherited one.
        WorldFormLeaves.keepAuthoredEmptyText(leaves, WorldSettingsConfig.getInstance().authoredById(id));
        if (MobScalingOwnerWriter.saveWorldFile(id, leaves)) {
            refreshHuds(); // a per-world HUD corner is one of the leaves this may have changed
            worldForm.seedValue(F_WORLD_ID, id);
            worldForm.applyValue(cmd, WORLD_FORM_SEL, F_WORLD_ID);
            refreshWorldHints(cmd, id);
            UIEventBuilder events = new UIEventBuilder();
            buildWorldList(cmd, events);
            ok("mmomobscaling.ui.status.saved");
            finish(cmd, events);
        } else {
            err("mmomobscaling.ui.status.save_failed");
            finish(cmd);
        }
    }

    private void handleClearWorld() {
        seedWorldForm("", null, null);
        UICommandBuilder cmd = new UICommandBuilder();
        worldForm.applyValues(cmd, WORLD_FORM_SEL);
        refreshWorldHints(cmd, ""); // blank id: every hint resets to static-only
        clearStatus();
        finish(cmd);
    }

    /** The first non-blank entry of a comma-separated field, trimmed; {@code null} when there is none. */
    @Nullable
    private static String firstCsvEntry(@Nonnull String raw) {
        for (String part : raw.split(",")) {
            String trimmed = part.trim();
            if (!trimmed.isEmpty()) {
                return trimmed;
            }
        }
        return null;
    }

    // ---------------------------------------------------------------------
    // Seeding (config / world settings -> the form value caches)
    // ---------------------------------------------------------------------

    private void reseedGlobalFromConfig(@Nonnull MobScalingConfig cfg) {
        Map<String, String> seed = new LinkedHashMap<>();
        seed.put("enabled", onOff(cfg.isEnabled()));
        seed.put("paceHealth", num(cfg.pace().health()));
        seed.put("paceDamage", num(cfg.pace().damage()));
        seed.put("specials", onOff(cfg.specials()));
        // Seeds BLANK when neither the owner's file nor the preset writes it: the first land's own file decides.
        seed.put("rarity", numOrBlank(cfg.getRaritySpawnChance()));
        PartyRule party = cfg.partyRule();
        seed.put("partyEnabled", onOff(party.enabled()));
        seed.put("partyRadius", num(party.radius()));
        seed.put("partyTwo", num(party.twoPlayers()));
        seed.put("partyThree", num(party.threePlayers()));
        seed.put("partyFour", num(party.fourPlayers()));
        seed.put("partyBossPer", num(party.bossPerPlayer()));
        seed.put("partyBossMost", String.valueOf(party.bossMostPlayers()));
        seed.put("partySkip", String.join(", ", party.skipGroups()));
        globalForm.seed(seed);
    }

    private void reseedZoneFromConfig(@Nonnull MobScalingConfig cfg) {
        Map<String, String> seed = new LinkedHashMap<>();
        seed.put("zoneEnabled", onOff(cfg.isZoneHudEnabled()));
        seed.put("zoneShowLoc", onOff(cfg.isZoneShowLocationName()));
        seed.put("zonePos", blankToFirst(cfg.getZoneHudPosition(), POSITIONS));
        seed.put("zoneOffX", String.valueOf(cfg.getZoneHudOffsetX()));
        seed.put("zoneOffY", String.valueOf(cfg.getZoneHudOffsetY()));
        seed.put("biomePrefix", cfg.getBiomeNameKeyPrefix());
        zoneForm.seed(seed);
    }

    private void reseedInspectorFromConfig(@Nonnull MobScalingConfig cfg) {
        Map<String, String> seed = new LinkedHashMap<>();
        seed.put("inspEnabled", onOff(cfg.isInspectorHudEnabled()));
        seed.put("inspPortrait", onOff(cfg.isInspectorPortraitEnabled()));
        seed.put("inspPos", blankToFirst(cfg.getInspectorHudPosition(), POSITIONS));
        seed.put("inspOffX", String.valueOf(cfg.getInspectorHudOffsetX()));
        seed.put("inspOffY", String.valueOf(cfg.getInspectorHudOffsetY()));
        seed.put("inspRange", num(cfg.getInspectorRangeBlocks()));
        inspectorForm.seed(seed);
    }

    /**
     * Seed the world editor from an (id, authored body, authored Parent) triple. {@code ws == null}
     * (a brand-new / cleared editor, or an id with no body) seeds every leaf blank/Inherit.
     */
    private void seedWorldForm(@Nonnull String id, @Nullable WorldSettings ws, @Nullable String parent) {
        Hud zoneHud = ws == null ? null : ws.getZoneHud();
        InspectorHud inspHud = ws == null ? null : ws.getInspectorHud();
        WorldSettings.Pool pool = ws == null ? null : ws.getPool();
        WorldSettings.IdGate rarities = pool == null ? null : pool.getRarities();
        WorldSettings.VariantGate variants = pool == null ? null : pool.getVariants();
        WorldSettings.AffixGate affixes = pool == null ? null : pool.getAffixes();

        WorldSelector where = ws == null ? null : ws.getWhere();

        Map<String, String> seed = new LinkedHashMap<>();
        seed.put(F_WORLD_ID, id);
        seed.put(F_WORLD_MATCH, csvOrBlank(where == null ? null : where.getMatch()));
        seed.put(F_WORLD_CONFIGS, csvOrBlank(where == null ? null : where.getGameplayConfig()));
        seed.put(F_WORLD_EXCLUDES, csvOrBlank(where == null ? null : where.getExcludeMatch()));
        seed.put(F_WORLD_PARENT, textOrBlank(parent));
        seed.put("wEnabled", triOrInherit(ws == null ? null : ws.getEnabled()));
        MobScalingSettingsAsset.Pace pace = ws == null ? null : ws.getPace();
        seed.put("wPaceHealth", numOrBlank(pace == null ? null : pace.getHealth()));
        seed.put("wPaceDamage", numOrBlank(pace == null ? null : pace.getDamage()));
        seed.put("wLand", textOrBlank(ws == null ? null : ws.getLand()));
        seed.put("wSpecials", triOrInherit(ws == null ? null : ws.getSpecials()));
        seed.put("wSpecialChance", numOrBlank(ws == null ? null : ws.getSpecialChance()));
        Party party = ws == null ? null : ws.getParty();
        seed.put("wPartyEnabled", triOrInherit(party == null ? null : party.getEnabled()));
        seed.put("wPartyRadius", numOrBlank(party == null ? null : party.getRadius()));
        seed.put("wPartyTwo", numOrBlank(party == null ? null : party.getTwoPlayers()));
        seed.put("wPartyThree", numOrBlank(party == null ? null : party.getThreePlayers()));
        seed.put("wPartyFour", numOrBlank(party == null ? null : party.getFourPlayers()));
        seed.put("wPartyBossPer", numOrBlank(party == null ? null : party.getBossPerPlayer()));
        seed.put("wPartyBossMost", intOrBlank(party == null ? null : party.getBossMostPlayers()));
        seed.put("wPartySkip", csvOrBlank(party == null ? null : party.getSkipGroups()));
        seed.put("wRarAllow", csvOrBlank(rarities == null ? null : rarities.getAllow()));
        seed.put("wRarDeny", csvOrBlank(rarities == null ? null : rarities.getDeny()));
        seed.put("wVarAllow", csvOrBlank(variants == null ? null : variants.getAllow()));
        seed.put("wVarDeny", csvOrBlank(variants == null ? null : variants.getDeny()));
        seed.put("wVarChance", numOrBlank(variants == null ? null : variants.getChanceMultiplier()));
        seed.put("wAffAllow", csvOrBlank(affixes == null ? null : affixes.getAllow()));
        seed.put("wAffDeny", csvOrBlank(affixes == null ? null : affixes.getDeny()));
        seed.put("wAffSlots", intOrBlank(affixes == null ? null : affixes.getExtraSlots()));
        seed.put("wZoneHud", triOrInherit(zoneHud == null ? null : zoneHud.getEnabled()));
        seed.put("wZoneShowLoc", triOrInherit(zoneHud == null ? null : zoneHud.getShowLocationName()));
        seed.put("wZonePos", dropdownOrInherit(zoneHud == null ? null : zoneHud.getPosition()));
        seed.put("wZoneOffX", intOrBlank(zoneHud == null ? null : zoneHud.getOffsetX()));
        seed.put("wZoneOffY", intOrBlank(zoneHud == null ? null : zoneHud.getOffsetY()));
        seed.put("wBiomePrefix", textOrBlank(zoneHud == null ? null : zoneHud.getBiomeNameKeyPrefix()));
        seed.put("wInspHud", triOrInherit(inspHud == null ? null : inspHud.getEnabled()));
        seed.put("wInspPortrait", triOrInherit(inspHud == null ? null : inspHud.getPortraitEnabled()));
        seed.put("wInspPos", dropdownOrInherit(inspHud == null ? null : inspHud.getPosition()));
        seed.put("wInspOffX", intOrBlank(inspHud == null ? null : inspHud.getOffsetX()));
        seed.put("wInspOffY", intOrBlank(inspHud == null ? null : inspHud.getOffsetY()));
        seed.put("wInspRange", numOrBlank(inspHud == null ? null : inspHud.getRangeBlocks()));
        worldForm.seed(seed);
    }

    /**
     * Recompute + push every world-form {@code #Hint}: the spec's static help text alone for a field the
     * admin has authored, or that static text PLUS a computed "Inherits: X" line for a field still
     * blank/Inherit. {@code id} blank (a brand-new/cleared editor) always shows static-only - there is
     * nothing yet to resolve an effective value against. Safe to call after {@link #seedWorldForm} (edit,
     * or a successful save re-pointing at the just-written id) or with a blank id ({@link #handleClearWorld}).
     */
    private void refreshWorldHints(@Nonnull UICommandBuilder cmd, @Nonnull String id) {
        Map<String, Message> inherited = id.isBlank() ? Map.of() : effectiveWorldDisplayValues(id);
        for (FieldSpec spec : WORLD_SPECS) {
            String hintKey = spec.hintKey();
            if (hintKey == null) {
                continue; // a HEADER/NOTE, or a spec authored with no hint
            }
            String fieldId = spec.id();
            String current = worldForm.value(fieldId).trim();
            boolean blank = current.isEmpty() || "inherit".equals(current);
            Message inheritsValue = inherited.get(fieldId);
            Message hint = tr(hintKey);
            if (blank && inheritsValue != null) {
                hint = Message.join(hint, Message.raw("\n"), inheritsSegment(inheritsValue));
            }
            worldForm.applyHint(cmd, WORLD_FORM_SEL, fieldId, hint);
        }
    }

    /**
     * The "Inherits: {value}" line styled WHITE + BOLD end to end - both the localized label and the
     * substituted value (round-3, per maintainer request). {@link Message#color}/{@link Message#bold}
     * mutate their receiver IN PLACE and return it, so both the wrapping frame message ({@code
     * mmomobscaling.ui.world.inherits}) AND the nested {@code value} param need the call: a span with no
     * explicit style of its own falls back to the Hint label's own muted default (see
     * {@code ZigFormFieldRow.ui}'s {@code #Hint} style), not its parent message node's color, so styling
     * only the outer frame would leave the substituted value unstyled. Safe to mutate {@code
     * inheritsValue} directly - {@link Message#translation}/{@link Message#raw} (and every
     * {@code effectiveWorldDisplayValues} helper that builds one) return a FRESH instance per call, never
     * shared/cached, so this can never leak style onto some other render of the same key. The static
     * hint segment above this stays default-styled (its own color is being lightened in
     * ziggfreed-common's shared row templates by a parallel change - not touched here).
     */
    @Nonnull
    private static Message inheritsSegment(@Nonnull Message inheritsValue) {
        Message value = inheritsValue.color(INHERITS_COLOR).bold(true);
        return tr("mmomobscaling.ui.world.inherits").param("value", value).color(INHERITS_COLOR).bold(true);
    }

    /**
     * The EFFECTIVE (display-formatted) value of every world-editor leaf for {@code id}, as a nested
     * {@link Message} (never a raw literal) so on/off and allow-all/deny-none resolve through the
     * EXISTING localized labels (never hardcoded English): the {@code Parent}-merged
     * {@link WorldSettingsConfig#effectiveById} leaf where authored, else the GLOBAL live
     * {@link MobScalingConfig} value (a Pool gate's global is allow-all / an empty deny list / neutral
     * scale / zero extra slots; a per-world HUD tri-state's global is the zone/inspector enabled flag). A
     * numeric/technical value (a number, a dropdown mode, a comma-joined id list) is NOT translatable
     * prose, so it wraps as a literal {@link Message#raw}. Carries no entry for the five world-identity
     * fields ({@code worldId}, the three {@code Where} fields {@code worldMatch}/{@code worldConfigs}/
     * {@code worldExcludes}, and {@code worldParent}) - they have no global fallback to inherit.
     */
    @Nonnull
    private static Map<String, Message> effectiveWorldDisplayValues(@Nonnull String id) {
        WorldSettings eff = WorldSettingsConfig.getInstance().effectiveById(id);
        MobScalingConfig cfg = MobScalingConfig.getInstance();
        Hud zoneHud = eff == null ? null : eff.getZoneHud();
        InspectorHud inspHud = eff == null ? null : eff.getInspectorHud();
        WorldSettings.Pool pool = eff == null ? null : eff.getPool();
        WorldSettings.IdGate rarities = pool == null ? null : pool.getRarities();
        WorldSettings.VariantGate variants = pool == null ? null : pool.getVariants();
        WorldSettings.AffixGate affixes = pool == null ? null : pool.getAffixes();

        Map<String, Message> m = new LinkedHashMap<>();
        m.put("wEnabled", onOffDisplay(
                eff != null && eff.getEnabled() != null ? eff.getEnabled() : cfg.isWorldScalingEnabled()));
        // The same overlay the world view itself uses, so the hint and the spawn read alike.
        Pace pace = MobScalingConfig.overlayPace(eff == null ? null : eff.getPace(), cfg.pace());
        m.put("wPaceHealth", Message.raw(num(pace.health())));
        m.put("wPaceDamage", Message.raw(num(pace.damage())));
        // A land the file does not name is each spot's own, so its line says so, and the chance with it: a number stands
        // there only where a parent writes one or names the land it comes from.
        String land = eff == null || eff.getLand() == null ? "" : eff.getLand().trim();
        Double chance = eff == null ? null : eff.getSpecialChance();
        m.put("wLand", land.isEmpty() ? tr("mmomobscaling.ui.world.inherits_land") : Message.raw(land));
        m.put("wSpecials", onOffDisplay(eff != null && eff.getSpecials() != null ? eff.getSpecials() : cfg.specials()));
        m.put("wSpecialChance", chance == null && land.isEmpty()
                ? tr("mmomobscaling.ui.world.inherits_land_chance")
                : Message.raw(num(LandConfig.getInstance().table(land).with(chance, null).specialChance())));
        // The party rule this file inherits: its own Parent-merged leaves over the global rule, the one overlay the
        // world view itself uses, so the hint and the spawn read alike.
        PartyRule party = MobScalingConfig.overlayParty(eff == null ? null : eff.getParty(), cfg.partyRule());
        m.put("wPartyEnabled", onOffDisplay(party.enabled()));
        m.put("wPartyRadius", Message.raw(num(party.radius())));
        m.put("wPartyTwo", Message.raw(num(party.twoPlayers())));
        m.put("wPartyThree", Message.raw(num(party.threePlayers())));
        m.put("wPartyFour", Message.raw(num(party.fourPlayers())));
        m.put("wPartyBossPer", Message.raw(num(party.bossPerPlayer())));
        m.put("wPartyBossMost", Message.raw(String.valueOf(party.bossMostPlayers())));
        m.put("wPartySkip", csvOrFallback(party.skipGroups().toArray(new String[0]),
                "mmomobscaling.ui.world.inherits_none"));
        m.put("wRarAllow", csvOrFallback(rarities == null ? null : rarities.getAllow(), "mmomobscaling.ui.world.inherits_all"));
        m.put("wRarDeny", csvOrFallback(rarities == null ? null : rarities.getDeny(), "mmomobscaling.ui.world.inherits_none"));
        m.put("wVarAllow", csvOrFallback(variants == null ? null : variants.getAllow(), "mmomobscaling.ui.world.inherits_all"));
        m.put("wVarDeny", csvOrFallback(variants == null ? null : variants.getDeny(), "mmomobscaling.ui.world.inherits_none"));
        m.put("wVarChance", Message.raw(num(variants != null && variants.getChanceMultiplier() != null
                ? variants.getChanceMultiplier() : cfg.getVariantChanceMultiplier())));
        m.put("wAffAllow", csvOrFallback(affixes == null ? null : affixes.getAllow(), "mmomobscaling.ui.world.inherits_all"));
        m.put("wAffDeny", csvOrFallback(affixes == null ? null : affixes.getDeny(), "mmomobscaling.ui.world.inherits_none"));
        m.put("wAffSlots", Message.raw(String.valueOf(
                affixes != null && affixes.getExtraSlots() != null ? affixes.getExtraSlots() : cfg.getExtraAffixSlots())));
        m.put("wZoneHud", onOffDisplay(
                zoneHud != null && zoneHud.getEnabled() != null ? zoneHud.getEnabled() : cfg.isZoneHudEnabled()));
        m.put("wZoneShowLoc", onOffDisplay(zoneHud != null && zoneHud.getShowLocationName() != null
                ? zoneHud.getShowLocationName() : cfg.isZoneShowLocationName()));
        m.put("wZonePos", Message.raw(zoneHud != null && zoneHud.getPosition() != null && !zoneHud.getPosition().isBlank()
                ? zoneHud.getPosition() : cfg.getZoneHudPosition()));
        m.put("wZoneOffX", Message.raw(String.valueOf(zoneHud != null && zoneHud.getOffsetX() != null
                ? zoneHud.getOffsetX() : cfg.getZoneHudOffsetX())));
        m.put("wZoneOffY", Message.raw(String.valueOf(zoneHud != null && zoneHud.getOffsetY() != null
                ? zoneHud.getOffsetY() : cfg.getZoneHudOffsetY())));
        m.put("wBiomePrefix", prefixOrNone(zoneHud != null && zoneHud.getBiomeNameKeyPrefix() != null
                ? zoneHud.getBiomeNameKeyPrefix() : cfg.getBiomeNameKeyPrefix()));
        m.put("wInspHud", onOffDisplay(
                inspHud != null && inspHud.getEnabled() != null ? inspHud.getEnabled() : cfg.isInspectorHudEnabled()));
        m.put("wInspPortrait", onOffDisplay(inspHud != null && inspHud.getPortraitEnabled() != null
                ? inspHud.getPortraitEnabled() : cfg.isInspectorPortraitEnabled()));
        m.put("wInspPos", Message.raw(inspHud != null && inspHud.getPosition() != null && !inspHud.getPosition().isBlank()
                ? inspHud.getPosition() : cfg.getInspectorHudPosition()));
        m.put("wInspOffX", Message.raw(String.valueOf(inspHud != null && inspHud.getOffsetX() != null
                ? inspHud.getOffsetX() : cfg.getInspectorHudOffsetX())));
        m.put("wInspOffY", Message.raw(String.valueOf(inspHud != null && inspHud.getOffsetY() != null
                ? inspHud.getOffsetY() : cfg.getInspectorHudOffsetY())));
        m.put("wInspRange", Message.raw(num(inspHud != null && inspHud.getRangeBlocks() != null
                ? inspHud.getRangeBlocks() : cfg.getInspectorRangeBlocks())));
        return m;
    }

    /**
     * Re-anchor both overlays for every online player, each to the corner ITS world configures (the
     * per-world view, falling through to the global). Called after any save that can move a HUD: a
     * preset swap, a Zone/Inspector tab save, and a world-file save or delete.
     */
    private static void refreshHuds() {
        ZoneDifficultyHud.refreshPositionForAllOnline();
        MobInspectorHud.refreshPositionForAllOnline();
    }

    // ---------------------------------------------------------------------
    // Instant-persist toggles ("press" actions)
    // ---------------------------------------------------------------------

    /** One instant-persist toggle: which form/container repaints it, how to read/save/live-apply it. */
    private record ToggleDef(@Nonnull SettingsForm form, @Nonnull String containerSel,
            @Nonnull BooleanSupplier current, @Nonnull Consumer<Boolean> save,
            @Nullable Consumer<Boolean> liveApply, @Nonnull String statusKey) {
    }

    @Nonnull
    private Map<String, ToggleDef> buildToggleDefs(@Nonnull MobScalingConfig cfg) {
        Map<String, ToggleDef> m = new LinkedHashMap<>();
        m.put("enabled", new ToggleDef(globalForm, GLOBAL_FORM_SEL, cfg::isEnabled,
                MobScalingOwnerWriter::saveEnabled, null, "mmomobscaling.ui.status.saved_restart"));
        m.put("specials", new ToggleDef(globalForm, GLOBAL_FORM_SEL, cfg::specials,
                v -> MobScalingOwnerWriter.saveLeaf(LEAF_SPECIALS, v), null, "mmomobscaling.ui.status.saved"));
        m.put("partyEnabled", new ToggleDef(globalForm, GLOBAL_FORM_SEL, () -> cfg.partyRule().enabled(),
                v -> MobScalingOwnerWriter.saveLeaf(LEAF_PARTY_ENABLED, v), null, "mmomobscaling.ui.status.saved"));
        m.put("zoneEnabled", new ToggleDef(zoneForm, ZONE_FORM_SEL, cfg::isZoneHudEnabled,
                MobScalingOwnerWriter::saveZoneHudEnabled, ZoneDifficultyHud::setEnabledForAllOnline,
                "mmomobscaling.ui.status.saved"));
        m.put("zoneShowLoc", new ToggleDef(zoneForm, ZONE_FORM_SEL, cfg::isZoneShowLocationName,
                MobScalingOwnerWriter::saveZoneShowLocationName, null, "mmomobscaling.ui.status.saved"));
        m.put("inspEnabled", new ToggleDef(inspectorForm, INSPECTOR_FORM_SEL, cfg::isInspectorHudEnabled,
                MobScalingOwnerWriter::saveInspectorHudEnabled, MobInspectorHud::setEnabledForAllOnline,
                "mmomobscaling.ui.status.saved"));
        m.put("inspPortrait", new ToggleDef(inspectorForm, INSPECTOR_FORM_SEL, cfg::isInspectorPortraitEnabled,
                MobScalingOwnerWriter::saveInspectorPortraitEnabled, null, "mmomobscaling.ui.status.saved"));
        return m;
    }

    // ---------------------------------------------------------------------
    // Spec tables (the schema for the four SettingsForm instances)
    // ---------------------------------------------------------------------

    /**
     * Strength-first order: {@code enabled} note, then Pace (how strong every monster is), then special monsters (their
     * switch, then the first land's chance; every land's own numbers are its file's), then the party rule last.
     */
    @Nonnull
    private static List<FieldSpec> buildGlobalSpecs() {
        List<FieldSpec> s = new ArrayList<>();
        s.add(FieldSpec.toggle("enabled", "mmomobscaling.ui.global.enabled").withHint("mmomobscaling.ui.hint.enabled"));
        s.add(FieldSpec.note("enabledNote", "mmomobscaling.ui.global.enabled_note"));
        s.add(FieldSpec.header("hdrPace", "mmomobscaling.ui.pace.header"));
        addPaceSpecs(s, "");
        s.add(FieldSpec.header("hdrSpecials", "mmomobscaling.ui.global.esc_header"));
        s.add(FieldSpec.toggle("specials", "mmomobscaling.ui.global.specials").withHint("mmomobscaling.ui.hint.specials"));
        // TEXT on purpose: blank is a value here (the land's own file decides), and a CHANCE field left blank fails the
        // Global save (see parseFirstLandChance, which reads it).
        s.add(FieldSpec.text("rarity", LEAF_FIRST_LAND_CHANCE, "mmomobscaling.ui.global.rarity")
                .withHint("mmomobscaling.ui.hint.rarity"));
        s.add(FieldSpec.header("hdrParty", "mmomobscaling.ui.global.party_header"));
        s.add(FieldSpec.toggle("partyEnabled", "mmomobscaling.ui.global.party_enabled")
                .withHint("mmomobscaling.ui.hint.party_enabled"));
        addPartySpecs(s, "");
        return List.copyOf(s);
    }

    @Nonnull
    private static List<FieldSpec> buildZoneSpecs() {
        List<FieldSpec> s = new ArrayList<>();
        s.add(FieldSpec.toggle("zoneEnabled", "mmomobscaling.ui.zone.enabled").withHint("mmomobscaling.ui.hint.zone_enabled"));
        s.add(FieldSpec.toggle("zoneShowLoc", "mmomobscaling.ui.zone.show_location")
                .withHint("mmomobscaling.ui.hint.zone_show_location"));
        s.add(FieldSpec.dropdown("zonePos", "ZoneHud.Position", "mmomobscaling.ui.hud.position", POSITIONS)
                .withHint("mmomobscaling.ui.hint.hud_position"));
        s.add(FieldSpec.integer("zoneOffX", "ZoneHud.OffsetX", "mmomobscaling.ui.hud.offset_x")
                .withHint("mmomobscaling.ui.hint.hud_offset_x"));
        s.add(FieldSpec.integer("zoneOffY", "ZoneHud.OffsetY", "mmomobscaling.ui.hud.offset_y")
                .withHint("mmomobscaling.ui.hint.hud_offset_y"));
        s.add(FieldSpec.text("biomePrefix", "ZoneHud.BiomeNameKeyPrefix", "mmomobscaling.ui.zone.biome_name_prefix")
                .withHint("mmomobscaling.ui.hint.biome_name_prefix"));
        return List.copyOf(s);
    }

    @Nonnull
    private static List<FieldSpec> buildInspectorSpecs() {
        List<FieldSpec> s = new ArrayList<>();
        s.add(FieldSpec.toggle("inspEnabled", "mmomobscaling.ui.inspector.enabled")
                .withHint("mmomobscaling.ui.hint.insp_enabled"));
        s.add(FieldSpec.toggle("inspPortrait", "mmomobscaling.ui.inspector.portrait")
                .withHint("mmomobscaling.ui.hint.insp_portrait"));
        s.add(FieldSpec.dropdown("inspPos", "InspectorHud.Position", "mmomobscaling.ui.hud.position", POSITIONS)
                .withHint("mmomobscaling.ui.hint.hud_position"));
        s.add(FieldSpec.integer("inspOffX", "InspectorHud.OffsetX", "mmomobscaling.ui.hud.offset_x")
                .withHint("mmomobscaling.ui.hint.hud_offset_x"));
        s.add(FieldSpec.integer("inspOffY", "InspectorHud.OffsetY", "mmomobscaling.ui.hud.offset_y")
                .withHint("mmomobscaling.ui.hint.hud_offset_y"));
        s.add(FieldSpec.number("inspRange", "InspectorHud.RangeBlocks", "mmomobscaling.ui.inspector.range")
                .withHint("mmomobscaling.ui.hint.insp_range"));
        return List.copyOf(s);
    }

    /**
     * Hint-reuse convention (round-2 hardening): a world field that reuses a GLOBAL label key (identical
     * meaning, just a per-world override) also reuses that GLOBAL hint key. A TRISTATE, a pool gate, or a
     * world-identity field (id, the three {@code Where} selectors, parent) has no true global equivalent (Inherit is a distinct
     * affordance from a plain toggle, and a pool gate/identity leaf has nothing to reuse from) and gets
     * its OWN {@code w_*}/{@code pool_*}/{@code world_*} key instead.
     */
    @Nonnull
    private static List<FieldSpec> buildWorldSpecs() {
        List<FieldSpec> s = new ArrayList<>();
        s.add(FieldSpec.text(F_WORLD_ID, ID_LEAF, "mmomobscaling.ui.world.id").withHint("mmomobscaling.ui.hint.world_id"));
        // The shared Where selector, every axis: three CSV fields, each collecting the LIST leaf the
        // codec wants (a blank one collects as a removal, so three blanks author a pool-only base).
        s.add(FieldSpec.csv(F_WORLD_MATCH, MobScalingOwnerWriter.WHERE_MATCH, "mmomobscaling.ui.world.match")
                .withHint("mmomobscaling.ui.hint.world_match"));
        s.add(FieldSpec.csv(F_WORLD_CONFIGS, MobScalingOwnerWriter.WHERE_GAMEPLAY_CONFIG,
                "mmomobscaling.ui.world.gameplay_configs").withHint("mmomobscaling.ui.hint.world_gameplay_configs"));
        s.add(FieldSpec.csv(F_WORLD_EXCLUDES, MobScalingOwnerWriter.WHERE_EXCLUDE_MATCH,
                "mmomobscaling.ui.world.exclude_match").withHint("mmomobscaling.ui.hint.world_exclude_match"));
        s.add(FieldSpec.text(F_WORLD_PARENT, "Parent", "mmomobscaling.ui.world.parent")
                .withHint("mmomobscaling.ui.hint.world_parent"));
        s.add(FieldSpec.tristate("wEnabled", "Enabled", "mmomobscaling.ui.world.enabled")
                .withHint("mmomobscaling.ui.hint.w_enabled"));
        s.add(FieldSpec.header("wHdrPace", "mmomobscaling.ui.pace.header"));
        addPaceSpecs(s, "w");
        s.add(FieldSpec.header("wHdrTuning", "mmomobscaling.ui.world.tuning_header"));
        s.add(FieldSpec.text("wLand", "Land", "mmomobscaling.ui.world.land").withHint("mmomobscaling.ui.hint.world_land"));
        s.add(FieldSpec.tristate("wSpecials", LEAF_SPECIALS, "mmomobscaling.ui.world.specials")
                .withHint("mmomobscaling.ui.hint.w_specials"));
        s.add(FieldSpec.chance("wSpecialChance", "SpecialChance", "mmomobscaling.ui.world.special_chance")
                .withHint("mmomobscaling.ui.hint.special_chance"));
        s.add(FieldSpec.header("wHdrParty", "mmomobscaling.ui.global.party_header"));
        s.add(FieldSpec.tristate("wPartyEnabled", LEAF_PARTY_ENABLED, "mmomobscaling.ui.global.party_enabled")
                .withHint("mmomobscaling.ui.hint.w_party_enabled"));
        addPartySpecs(s, "w");
        s.add(FieldSpec.header("wHdrPool", "mmomobscaling.ui.world.pool_header"));
        s.add(FieldSpec.csv("wRarAllow", "Pool.Rarities.Allow", "mmomobscaling.ui.world.pool_rarities_allow")
                .withHint("mmomobscaling.ui.hint.pool_rarities_allow"));
        s.add(FieldSpec.csv("wRarDeny", "Pool.Rarities.Deny", "mmomobscaling.ui.world.pool_rarities_deny")
                .withHint("mmomobscaling.ui.hint.pool_rarities_deny"));
        s.add(FieldSpec.csv("wVarAllow", "Pool.Variants.Allow", "mmomobscaling.ui.world.pool_variants_allow")
                .withHint("mmomobscaling.ui.hint.pool_variants_allow"));
        s.add(FieldSpec.csv("wVarDeny", "Pool.Variants.Deny", "mmomobscaling.ui.world.pool_variants_deny")
                .withHint("mmomobscaling.ui.hint.pool_variants_deny"));
        s.add(FieldSpec.number("wVarChance", "Pool.Variants.ChanceMultiplier", "mmomobscaling.ui.world.pool_variant_chance")
                .withHint("mmomobscaling.ui.hint.pool_variant_chance"));
        s.add(FieldSpec.csv("wAffAllow", "Pool.Affixes.Allow", "mmomobscaling.ui.world.pool_affixes_allow")
                .withHint("mmomobscaling.ui.hint.pool_affixes_allow"));
        s.add(FieldSpec.csv("wAffDeny", "Pool.Affixes.Deny", "mmomobscaling.ui.world.pool_affixes_deny")
                .withHint("mmomobscaling.ui.hint.pool_affixes_deny"));
        s.add(FieldSpec.integer("wAffSlots", "Pool.Affixes.ExtraSlots", "mmomobscaling.ui.world.pool_extra_slots")
                .withHint("mmomobscaling.ui.hint.pool_extra_slots"));
        // The two HUD groups, every leaf per world: the tri-states get their own w_* hints (Inherit is a
        // distinct affordance), the plain dropdown/integer/number/text leaves reuse the global ones.
        s.add(FieldSpec.header("wHdrZoneHud", "mmomobscaling.ui.world.zone_hud_header"));
        s.add(FieldSpec.tristate("wZoneHud", "ZoneHud.Enabled", "mmomobscaling.ui.zone.enabled")
                .withHint("mmomobscaling.ui.hint.w_zone_hud"));
        s.add(FieldSpec.tristate("wZoneShowLoc", "ZoneHud.ShowLocationName", "mmomobscaling.ui.zone.show_location")
                .withHint("mmomobscaling.ui.hint.w_zone_show_location"));
        s.add(FieldSpec.dropdown("wZonePos", "ZoneHud.Position", "mmomobscaling.ui.hud.position", POSITIONS_INHERIT)
                .withHint("mmomobscaling.ui.hint.hud_position"));
        s.add(FieldSpec.integer("wZoneOffX", "ZoneHud.OffsetX", "mmomobscaling.ui.hud.offset_x")
                .withHint("mmomobscaling.ui.hint.hud_offset_x"));
        s.add(FieldSpec.integer("wZoneOffY", "ZoneHud.OffsetY", "mmomobscaling.ui.hud.offset_y")
                .withHint("mmomobscaling.ui.hint.hud_offset_y"));
        s.add(FieldSpec.text("wBiomePrefix", "ZoneHud.BiomeNameKeyPrefix", "mmomobscaling.ui.zone.biome_name_prefix")
                .withHint("mmomobscaling.ui.hint.biome_name_prefix"));
        s.add(FieldSpec.header("wHdrInspHud", "mmomobscaling.ui.world.inspector_hud_header"));
        s.add(FieldSpec.tristate("wInspHud", "InspectorHud.Enabled", "mmomobscaling.ui.inspector.enabled")
                .withHint("mmomobscaling.ui.hint.w_inspector_hud"));
        s.add(FieldSpec.tristate("wInspPortrait", "InspectorHud.PortraitEnabled", "mmomobscaling.ui.inspector.portrait")
                .withHint("mmomobscaling.ui.hint.w_insp_portrait"));
        s.add(FieldSpec.dropdown("wInspPos", "InspectorHud.Position", "mmomobscaling.ui.hud.position", POSITIONS_INHERIT)
                .withHint("mmomobscaling.ui.hint.hud_position"));
        s.add(FieldSpec.integer("wInspOffX", "InspectorHud.OffsetX", "mmomobscaling.ui.hud.offset_x")
                .withHint("mmomobscaling.ui.hint.hud_offset_x"));
        s.add(FieldSpec.integer("wInspOffY", "InspectorHud.OffsetY", "mmomobscaling.ui.hud.offset_y")
                .withHint("mmomobscaling.ui.hint.hud_offset_y"));
        s.add(FieldSpec.number("wInspRange", "InspectorHud.RangeBlocks", "mmomobscaling.ui.inspector.range")
                .withHint("mmomobscaling.ui.hint.insp_range"));
        s.add(FieldSpec.note("wHint", "mmomobscaling.ui.world.hint"));
        return List.copyOf(s);
    }

    /**
     * The two {@code Pace} leaves, appended once for the Global form ({@code prefix} empty) and once for the per-world
     * form ({@code prefix} {@code "w"}, the id convention {@link #buildWorldSpecs} uses; a plain NUMBER leaf reuses the
     * global label + hint keys).
     */
    private static void addPaceSpecs(@Nonnull List<FieldSpec> s, @Nonnull String prefix) {
        s.add(FieldSpec.number(fieldId(prefix, "paceHealth"), "Pace.Health",
                "mmomobscaling.ui.pace.health").withHint("mmomobscaling.ui.hint.pace_health"));
        s.add(FieldSpec.number(fieldId(prefix, "paceDamage"), "Pace.Damage",
                "mmomobscaling.ui.pace.damage").withHint("mmomobscaling.ui.hint.pace_damage"));
    }

    /**
     * The {@code Party} leaves past its switch (the radius, the three rungs, the boss rule, the skip groups), appended
     * the same way as {@link #addPaceSpecs}: once for the Global form, once for the per-world form, a plain leaf
     * reusing the global label and hint keys. The switch itself is a toggle on the Global form and a tri-state on the
     * per-world one, so each form adds its own.
     */
    private static void addPartySpecs(@Nonnull List<FieldSpec> s, @Nonnull String prefix) {
        s.add(FieldSpec.number(fieldId(prefix, "partyRadius"), "Party.Radius",
                "mmomobscaling.ui.global.party_radius").withHint("mmomobscaling.ui.hint.party_radius"));
        s.add(FieldSpec.number(fieldId(prefix, "partyTwo"), "Party.TwoPlayers",
                "mmomobscaling.ui.global.party_two").withHint("mmomobscaling.ui.hint.party_two"));
        s.add(FieldSpec.number(fieldId(prefix, "partyThree"), "Party.ThreePlayers",
                "mmomobscaling.ui.global.party_three").withHint("mmomobscaling.ui.hint.party_three"));
        s.add(FieldSpec.number(fieldId(prefix, "partyFour"), "Party.FourPlayers",
                "mmomobscaling.ui.global.party_four").withHint("mmomobscaling.ui.hint.party_four"));
        s.add(FieldSpec.number(fieldId(prefix, "partyBossPer"), "Party.BossPerPlayer",
                "mmomobscaling.ui.global.party_boss_per_player").withHint("mmomobscaling.ui.hint.party_boss_per_player"));
        s.add(FieldSpec.integer(fieldId(prefix, "partyBossMost"), "Party.BossMostPlayers",
                "mmomobscaling.ui.global.party_boss_most").withHint("mmomobscaling.ui.hint.party_boss_most"));
        s.add(FieldSpec.csv(fieldId(prefix, "partySkip"), "Party.SkipGroups",
                "mmomobscaling.ui.global.party_skip_groups").withHint("mmomobscaling.ui.hint.party_skip_groups"));
    }

    /** {@code "paceHealth"} on the Global form, {@code "wPaceHealth"} on the per-world form. */
    @Nonnull
    private static String fieldId(@Nonnull String prefix, @Nonnull String base) {
        return prefix.isEmpty() ? base : prefix + Character.toUpperCase(base.charAt(0)) + base.substring(1);
    }

    // ---------------------------------------------------------------------
    // Helpers
    // ---------------------------------------------------------------------

    /** Build a status Message naming the failing field: {@code {field}} is a nested resolved Message. */
    private void emitInvalidField(@Nonnull FormResult result) {
        String labelKey = result.errorLabelKey();
        Message field = labelKey != null ? tr(labelKey) : Message.raw("?");
        err(tr("mmomobscaling.ui.status.invalid_field").param("field", field));
    }

    private void actionButton(@Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events,
            @Nonnull String sel, @Nonnull String labelKey, @Nonnull String action) {
        ZigRichButton.text(cmd, sel, tr(labelKey));
        SettingsUiUtil.bindButton(events, sel, action);
    }

    private void rowLabel(@Nonnull UICommandBuilder cmd, @Nonnull String sel, @Nonnull String key) {
        cmd.set(sel + ".TextSpans", tr(key));
    }

    /** DATA summary line for a world row (Match/Parent/knobs are literal values, not display text). */
    @Nonnull
    private String worldSummary(@Nonnull WorldSettingsConfig worlds, @Nonnull String id,
            @Nonnull WorldSettings ws) {
        StringBuilder sb = new StringBuilder();
        append(sb, ws.isMatchable() ? ws.whereSummary() : "(base)");
        String parent = worlds.parentOf(id);
        if (parent != null) append(sb, "parent " + parent);
        if (ws.getEnabled() != null && !ws.getEnabled()) append(sb, "OFF");
        if (ws.getLand() != null && !ws.getLand().isBlank()) append(sb, "land " + ws.getLand());
        if (ws.getSpecials() != null) append(sb, "specials " + (ws.getSpecials() ? "on" : "off"));
        if (ws.getSpecialChance() != null) append(sb, "special " + num(ws.getSpecialChance()));
        if (ws.getTiers() != null) append(sb, "tiers");
        if (ws.getPool() != null) append(sb, "pool");
        if (ws.getParty() != null && ws.getParty().getEnabled() != null) {
            append(sb, "party " + (ws.getParty().getEnabled() ? "on" : "off"));
        }
        return sb.length() == 0 ? "-" : sb.toString();
    }

    private static void append(@Nonnull StringBuilder sb, @Nonnull String s) {
        if (sb.length() > 0) sb.append("  |  ");
        sb.append(s);
    }

    // ---------------------------------------------------------------------
    // Status line
    // ---------------------------------------------------------------------

    private void ok(@Nonnull String key) {
        this.statusMessage = tr(key);
        this.statusIsError = false;
    }

    private void err(@Nonnull String key) {
        err(tr(key));
    }

    private void err(@Nonnull Message msg) {
        this.statusMessage = msg;
        this.statusIsError = true;
    }

    private void clearStatus() {
        this.statusMessage = null;
        this.statusIsError = false;
    }

    /** Push the current status line into {@code cmd} and send the (no-rebind) partial update. */
    private void finish(@Nonnull UICommandBuilder cmd) {
        finish(cmd, null);
    }

    /** Push the current status line into {@code cmd} and send the partial update, rebinding {@code events}. */
    private void finish(@Nonnull UICommandBuilder cmd, @Nullable UIEventBuilder events) {
        SettingsUiUtil.setStatus(cmd, STATUS_SEL, statusMessage, statusIsError);
        sendUpdate(cmd, events, false);
    }

    @Nonnull
    private static Message tr(@Nonnull String key) {
        return Message.translation(key);
    }

    // ---------------------------------------------------------------------
    // Raw-value <-> display-string conversions (seeding helpers)
    // ---------------------------------------------------------------------

    @Nonnull
    private static String onOff(boolean v) {
        return v ? "on" : "off";
    }

    /**
     * The EXISTING localized toggle label for a HINT's "Inherits: X" line (nested {@link Message}, never
     * a hardcoded English literal) - reuses the SAME {@code mmomobscaling.ui.toggle.on}/{@code .off} keys the
     * toggle rows themselves render, unlike {@link #onOff}'s raw lowercase cache value.
     */
    @Nonnull
    private static Message onOffDisplay(boolean v) {
        return tr(v ? "mmomobscaling.ui.toggle.on" : "mmomobscaling.ui.toggle.off");
    }

    @Nonnull
    private static String textOrBlank(@Nullable String v) {
        return v == null ? "" : v;
    }

    @Nonnull
    private static String numOrBlank(@Nullable Double v) {
        return v == null ? "" : num(v);
    }

    @Nonnull
    private static String intOrBlank(@Nullable Integer v) {
        return v == null ? "" : String.valueOf(v);
    }

    @Nonnull
    private static String triOrInherit(@Nullable Boolean v) {
        return v == null ? "inherit" : (v ? "on" : "off");
    }

    @Nonnull
    private static String dropdownOrInherit(@Nullable String v) {
        return v == null || v.isBlank() ? "inherit" : v;
    }

    /**
     * A folded DROPDOWN value that is blank falls back to the dropdown's FIRST entry, so the seeded
     * cache matches what the client actually displays. Without this, a blank cache value leaves the
     * dropdown's own {@code .Value} unset (see {@code SettingsUiUtil.populate}), so the client shows
     * its first entry while the cache still holds {@code ""} - a later Save would then read the blank
     * cache and REMOVE the leaf instead of persisting the value the admin sees selected. Only for the
     * fixed-entry dropdowns with no "inherit" pseudo-value (aggregation/zonePos/inspPos); the per-world
     * {@code wAggregation} dropdown already seeds an explicit "inherit" via
     * {@link #dropdownOrInherit} and does not need this.
     */
    @Nonnull
    private static String blankToFirst(@Nullable String v, @Nonnull String[] values) {
        if (v != null && !v.isBlank()) {
            return v;
        }
        return values.length > 0 ? values[0] : "";
    }

    @Nonnull
    private static String csvOrBlank(@Nullable String[] v) {
        return v == null || v.length == 0 ? "" : String.join(", ", v);
    }

    /**
     * A name-key prefix for a HINT's "Inherits: X" line: a literal {@link Message#raw} when set, the
     * localized {@code mmomobscaling.ui.world.inherits_none} when it is the EMPTY prefix (a real value:
     * no biome line shows).
     */
    @Nonnull
    private static Message prefixOrNone(@Nonnull String prefix) {
        return prefix.isBlank() ? tr("mmomobscaling.ui.world.inherits_none") : Message.raw(prefix);
    }

    /**
     * Like {@link #csvOrBlank} but for a HINT's "Inherits: X" line: an actual id list is a literal
     * {@link Message#raw} (technical ids, not translatable prose), an empty/absent list resolves
     * {@code fallbackKey} (the localized {@code mmomobscaling.ui.world.inherits_all}/{@code _none}).
     */
    @Nonnull
    private static Message csvOrFallback(@Nullable String[] v, @Nonnull String fallbackKey) {
        return v == null || v.length == 0 ? tr(fallbackKey) : Message.raw(String.join(", ", v));
    }

    @Nonnull
    private static String num(double v) {
        if (v == Math.floor(v) && !Double.isInfinite(v)) {
            return String.valueOf((long) v);
        }
        return String.valueOf(v);
    }

    // ---------------------------------------------------------------------
    // Event data (five keys: every SettingsForm row + every hand-bound control speaks this shape)
    // ---------------------------------------------------------------------

    public static final class EventData {
        public String action;
        public String tab;
        /** The world file id of the row the pressed button sits in. */
        public String id;
        public String field;
        public String value;

        public static final BuilderCodec<EventData> CODEC = BuilderCodec.builder(EventData.class, EventData::new)
                .append(new KeyedCodec<>("Action", Codec.STRING), (d, v, i) -> d.action = v, (d, i) -> d.action).add()
                .append(new KeyedCodec<>("Tab", Codec.STRING), (d, v, i) -> d.tab = v, (d, i) -> d.tab).add()
                .append(new KeyedCodec<>("Id", Codec.STRING), (d, v, i) -> d.id = v, (d, i) -> d.id).add()
                .append(new KeyedCodec<>("Field", Codec.STRING), (d, v, i) -> d.field = v, (d, i) -> d.field).add()
                .append(new KeyedCodec<>("@Value", Codec.STRING), (d, v, i) -> d.value = v, (d, i) -> d.value).add()
                .build();
    }
}
