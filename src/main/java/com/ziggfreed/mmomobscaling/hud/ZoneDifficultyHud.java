package com.ziggfreed.mmomobscaling.hud;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.ziggfreed.common.i18n.NativeNames;
import com.ziggfreed.common.ui.hud.HudPosition;
import com.ziggfreed.mmomobscaling.config.SpawnScalingSettings;
import com.ziggfreed.mmomobscaling.i18n.LocationNameResolver;

/**
 * The ZONE card: a small overlay naming the land the player stands in, with one word under it for how hard that land is
 * where the trained-fighter match is at work, and the biome under an owner's own biome names.
 * Driven by {@code MobScalingHudSystem} on a coarse throttle; hidden where there is no land to name and whenever mob
 * scaling is off for the world. Its corner, its location line and the biome
 * name-key prefix are read off the PER-WORLD settings view the system hands it, so an instance may
 * author its own.
 *
 * <p>All display text is client-resolved {@code Message}s over {@code mmomobscaling.hud.*} lang keys,
 * pushed on {@code .TextSpans} (never {@code .Text} - a Message on a String sink crashes the
 * client render). Layout constants MUST stay in sync with {@code Hud/MmoscalingZoneHud.ui}.
 */
public final class ZoneDifficultyHud extends ScalingHud {

    public static final String HUD_KEY = "mmoscaling:zone_difficulty";

    /**
     * The ziggfreed-common settings surface whose per-player Show hides this card for one player. A cross-mod key:
     * MMO Skill Tree's {@code /mmohud difficulty} and its Settings switch write it under the same spelling.
     */
    public static final String SURFACE = "Mmoscaling_Zone_Difficulty";

    /** Panel width in pixels - must match {@code #MmoscalingZonePanel} in the {@code .ui} (native frame). */
    private static final int PANEL_WIDTH_PX = 320;

    /** The card's height with the land's name alone: 2x10 vertical frame padding + the 20 title line. */
    private static final int PANEL_BASE_HEIGHT_PX = 40;

    /** The land's word under the title ({@code #MmoscalingZoneWord}), counted only when it shows. */
    private static final int WORD_LINE_PX = 20;

    /** The biome line at the bottom ({@code #MmoscalingZoneName}), counted only when it shows. */
    private static final int BIOME_LINE_PX = 16;

    /** Zone data moves slowly (a zone or chunk crossed), so a coarse cadence is plenty. */
    private static final long UPDATE_INTERVAL_MS = 1000L;

    /** Last pushed render state; an identical recompute skips the packet. */
    @Nullable
    private volatile String lastState;

    /** The card's height as last anchored, so every anchor push keeps the frame fitting its lines. */
    private volatile int panelHeightPx = PANEL_BASE_HEIGHT_PX;

    public ZoneDifficultyHud(@Nonnull PlayerRef playerRef) {
        super(playerRef, HUD_KEY);
    }

    /** Default: upper-left corner, below the vanilla compass area. */
    @Nonnull
    public static HudPosition defaultPosition() {
        return new HudPosition(HudPosition.AnchorEdge.TOP, HudPosition.HorizontalEdge.LEFT, 16, 90);
    }

    /** The position {@code settings} authors: its corner preset when valid, else {@link #defaultPosition()}. */
    @Nonnull
    @Override
    protected HudPosition positionFrom(@Nonnull SpawnScalingSettings settings) {
        HudPosition parsed = HudPosition.parse(
                settings.getZoneHudPosition(), settings.getZoneHudOffsetX(), settings.getZoneHudOffsetY());
        return parsed != null ? parsed : defaultPosition();
    }

    @Nonnull
    @Override
    protected String rootSelector() {
        return "#MmoscalingZonePanel";
    }

    @Override
    protected int panelWidth() {
        return PANEL_WIDTH_PX;
    }

    @Override
    protected int panelHeight() {
        return panelHeightPx;
    }

    @Override
    protected long updateIntervalMs() {
        return UPDATE_INTERVAL_MS;
    }

    @Override
    protected void build(@Nonnull UICommandBuilder cmd) {
        cmd.append("Hud/MmoscalingZoneHud.ui");
        applyConfiguredPosition(cmd);
        // The title (the land's name), the land's word and the biome line are set on the first data push; start hidden so the
        // authored placeholder text never flashes.
        cmd.set("#MmoscalingZonePanel.Visible", false);
    }

    /**
     * Push the zone readout. {@code settings} is the view of the world the player stands in: its
     * {@code ZoneHud.ShowLocationName} decides whether the card may name the location at all and its biome name-key
     * prefix decides whether the biome has a name. The land's name is the card's title and it never shows without one, so
     * it hides where there is no land or the names are switched off, as it does for {@code visible} false (mob scaling
     * off for this world, or the HUD admin-disabled). The land's word shows where {@code wordKey} names one. The biome
     * sub-line shows only under an authored biome key family ({@link LocationNameResolver#biomeName}), so the shipped
     * blank prefix keeps a raw biome id off the card. Skips the packet when nothing changed since the last push.
     *
     * @param land    the place's own land ({@code LandResolver.placeAt}); blank where there is none
     * @param wordKey the key of the word for the land the roll uses here ({@link LocationNameResolver#landWordKey});
     *                null for none
     */
    public void pushUpdate(@Nonnull SpawnScalingSettings settings, boolean visible,
            @Nonnull String land, @Nullable String wordKey, @Nonnull String biomeName) {
        markPushed();

        // Both names are CLIENT-resolved (nested Messages, never pre-resolved Strings): the land through the base
        // game's own map names, the biome only through an owner's own key family.
        String biomePrefix = settings.getBiomeNameKeyPrefix();
        Message zone = visible && settings.isZoneShowLocationName() && !land.isBlank()
                ? NativeNames.zoneNameMsg(land) : null;
        Message biome = zone != null ? LocationNameResolver.biomeName(biomeName, biomePrefix) : null;
        // The prefix is config, so a reload (or a world-file edit) could change the rendered biome under an unchanged
        // id; it is part of the skip-cache key so the next tick repaints after one.
        String state = zone == null ? "hidden" : land + "|" + wordKey + "|" + biomeName + "|" + biomePrefix;
        if (state.equals(lastState)) {
            return; // identical readout: save the packet
        }
        lastState = state;

        UICommandBuilder cmd = new UICommandBuilder();
        cmd.set("#MmoscalingZonePanel.Visible", zone != null);
        if (zone != null) {
            cmd.set("#MmoscalingZoneTitle.TextSpans", zone);
            cmd.set("#MmoscalingZoneWord.Visible", wordKey != null);
            if (wordKey != null) {
                cmd.set("#MmoscalingZoneWord.TextSpans", Message.translation(wordKey));
            }
            cmd.set("#MmoscalingZoneName.Visible", biome != null);
            if (biome != null) {
                cmd.set("#MmoscalingZoneName.TextSpans", biome);
            }
            // The frame follows its lines: a new height re-sends the anchor at the configured corner.
            int height = PANEL_BASE_HEIGHT_PX + (wordKey != null ? WORD_LINE_PX : 0)
                    + (biome != null ? BIOME_LINE_PX : 0);
            if (height != panelHeightPx) {
                panelHeightPx = height;
                applyConfiguredPosition(cmd);
            }
        }
        update(false, cmd);
    }

    @Override
    protected void onHiddenPushed() {
        lastState = null; // the client diverged from the cache; never skip the next push
    }

    /** Typed lookup; {@code null} when not installed. World thread. */
    @Nullable
    public static ZoneDifficultyHud get(@Nonnull Player player) {
        return ScalingHud.get(player, HUD_KEY, ZoneDifficultyHud.class);
    }

    /** Re-anchor every online player's zone HUD live, each to its own world's corner (the admin reposition). */
    public static void refreshPositionForAllOnline() {
        ScalingHud.refreshPositionForAllOnline(HUD_KEY);
    }

    /**
     * Apply an admin on/off flip live. On disable, push hidden once (the ticking system
     * early-returns while disabled, so it cannot self-correct); on enable the ticking system
     * repaints within one throttle window - nothing to push here.
     */
    public static void setEnabledForAllOnline(boolean enabled) {
        if (!enabled) {
            ScalingHud.hideForAllOnline(HUD_KEY);
        }
    }
}
