package com.ziggfreed.mmomobscaling.pages;

import com.hypixel.hytale.server.core.Message;
import com.ziggfreed.common.owner.OwnerFileBindings;
import com.ziggfreed.common.ui.owner.OwnerMenu;
import com.ziggfreed.common.ui.owner.OwnerTile;
import com.ziggfreed.mmomobscaling.config.AffixOwnerLayer;
import com.ziggfreed.mmomobscaling.config.CasterOwnerLayer;
import com.ziggfreed.mmomobscaling.config.RarityOwnerLayer;
import com.ziggfreed.mmomobscaling.config.VariantOwnerLayer;
import com.ziggfreed.mmomobscaling.roster.Rosters;

/**
 * This mod's code screen on the owner menu ({@code /zigadmin}), in the Mob Scaling section the owner forms share
 * ({@link AffixOwnerLayer#MENU_SECTION}): one tile that opens {@link MobScalingAdminPage}, the same page
 * {@code /mobscaling ui} opens. The menu asks the owner audience on open and on every press, so the tile shows to
 * exactly the owners who see the rest of the menu.
 */
public final class MobScalingOwnerMenu {

    /** The tile's id, unique on the server. */
    public static final String TILE_ID = "mmomobscaling:settings";

    /** First in its section: the settings are what the forms below it refine. */
    public static final int TILE_ORDER = 0;

    private MobScalingOwnerMenu() {
    }

    /**
     * Add the tile and bind the owner files this mod's other owner forms write (rarities, variants, casters; the
     * affix file is bound with the section by {@link AffixOwnerLayer#register()}). Call once from setup, after it.
     */
    public static void register() {
        OwnerFileBindings.register(RarityOwnerLayer.binding());
        OwnerFileBindings.register(VariantOwnerLayer.binding());
        OwnerFileBindings.register(CasterOwnerLayer.binding(Rosters::rebuild));
        OwnerMenu.add(OwnerTile.screen(AffixOwnerLayer.MENU_SECTION, TILE_ID,
                        Message.translation("mmomobscaling.ui.owner.settings.title"),
                        viewer -> MobScalingAdminPage.open(viewer.ref(), viewer.store(), viewer.player(),
                                viewer.playerRef()))
                .order(TILE_ORDER)
                .line(Message.translation("mmomobscaling.ui.owner.settings.line"))
                .icon("Weapon_Sword_Iron"));
    }
}
