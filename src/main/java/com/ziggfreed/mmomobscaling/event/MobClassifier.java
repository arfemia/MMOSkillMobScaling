package com.ziggfreed.mmomobscaling.event;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.assetstore.map.AssetMapWithIndexes;
import com.hypixel.hytale.builtin.tagset.config.NPCGroup;
import com.hypixel.hytale.component.Holder;
import com.hypixel.hytale.server.core.asset.type.attitude.Attitude;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import com.hypixel.hytale.server.npc.role.Role;
import com.hypixel.hytale.server.npc.role.support.WorldSupport;
import com.ziggfreed.common.entity.FightingRoles;
import com.ziggfreed.mmomobscaling.scaling.MobScaleResult;

/**
 * Decides whether a spawning NPC should be scaled, and its scope. Classification is layered,
 * native-asset-first (authored {@code NPCGroup} tagsets are owner/pack-editable, no Java-side registry):
 * <ol>
 *   <li>{@code Server/NPC/Groups/Mmoscaling_Excluded.json} membership -> EXCLUDED ({@code null}; ships
 *       empty, an owner opt-out list). Wins over everything.</li>
 *   <li>{@code Server/NPC/Groups/Mmoscaling_Bosses.json} membership -> {@link MobScaleResult#SCOPE_BOSS}
 *       (the scope stamped on the spawn result; caster-roster entries gate on it via {@code Scope: BOSS}).
 *       The tagset is the elite scope for an AMBIENT boss: a world boss nobody scripted, met where it
 *       roams. A boss an encounter runs declares itself by being bound to that encounter, and this mod
 *       never ROLLS it: the roll skips a scripted spawn and a bound subject before any group is
 *       consulted (see {@code MobScalingRollSystem}), because the encounter already owns its stats. Only
 *       when his fight's binding row lets this mod scale him ({@code EncounterSubjectScaling}) is he
 *       classified, through every layer here: a form of his that is excluded, not hostile or unable to
 *       fight takes no scale. The boss RARITY tier is a separate, purely config-driven concern: the shipped
 *       {@code Rarities/Boss.json} names this same group in its {@code Families.ForceGroups}, so any tier
 *       may claim any group without a Java-side special case.</li>
 *   <li>Else the native role {@link Attitude}: every non-hostile attitude (Neutral/Friendly, which covers
 *       livestock) is EXCLUDED.</li>
 *   <li>Else whether the creature can fight at all, read off its built behaviour by ziggfreed-common's
 *       {@code FightingRoles}: one that can scales ({@link MobScaleResult#SCOPE_HOSTILE}), one that cannot is
 *       EXCLUDED. Hostile is what the engine answers for any role that writes no attitude, so the attitude
 *       alone takes in fish, birds, frogs, scenery and training dummies; a creature that hurts nobody is
 *       never made special.</li>
 * </ol>
 * Runs AFTER {@code RoleBuilderSystem} (the spawn hook's {@code getDependencies}) so the role is built.
 * Group indices resolve lazily on first classify (assets are loaded well before any spawn) and cache
 * forever; a missing group asset caches as absent (that layer is skipped, never re-queried).
 */
final class MobClassifier {

    /**
     * The authored boss tagset id ({@code Server/NPC/Groups/Mmoscaling_Bosses.json}): the AMBIENT world
     * bosses this mod scales. A scripted encounter boss is never listed here; it is skipped before the
     * classifier is asked.
     */
    static final String BOSS_GROUP_ID = "Mmoscaling_Bosses";
    /** The authored owner-exclusion tagset id ({@code Server/NPC/Groups/Mmoscaling_Excluded.json}). */
    static final String EXCLUDED_GROUP_ID = "Mmoscaling_Excluded";

    /** Lazy group-index cache sentinel: not yet resolved. */
    private static final int UNRESOLVED = Integer.MIN_VALUE;

    private static volatile int bossGroupIndex = UNRESOLVED;
    private static volatile int excludedGroupIndex = UNRESOLVED;

    private MobClassifier() {
    }

    /**
     * @param holder the pre-add {@code Holder} the caller is building the entity on (this runs inside a
     *               {@code HolderSystem.onEntityAdd}, before any {@code Ref} exists) - {@code WorldSupport}
     *               is a plain ECS component now, put onto this same holder by {@code RoleBuilderSystem}
     *               before this system runs, so it is read directly off {@code holder} rather than a Ref.
     * @return the scope byte ({@link MobScaleResult#SCOPE_HOSTILE} / {@link MobScaleResult#SCOPE_BOSS}) for
     *         a scalable mob, or {@code null} to EXCLUDE (friendly/neutral/harmless/excluded-group/unbuilt role).
     */
    @Nullable
    static Byte classify(@Nonnull NPCComponent npc, @Nonnull Holder<EntityStore> holder) {
        return classify(npc, holder.getComponent(WorldSupport.getComponentType()));
    }

    /**
     * {@link #classify(NPCComponent, Holder)} for a live entity: the same layers, with its {@code WorldSupport}
     * read by the caller off the store. What an encounter boss's companion scale asks
     * ({@code EncounterSubjectScaling}), so an owner's exclusion, the attitude gate and the can-it-fight check
     * hold for him exactly as they do on the re-add that every in-place role change makes.
     */
    @Nullable
    static Byte classify(@Nonnull NPCComponent npc, @Nullable WorldSupport ws) {
        Role role = npc.getRole();
        if (role == null) {
            return null; // role not built (should not happen post RoleBuilderSystem) -> exclude
        }
        int roleIndex = npc.getRoleIndex();
        if (inGroup(excludedIndex(), roleIndex)) {
            return null; // authored owner exclusion wins over everything
        }
        if (inGroup(bossIndex(), roleIndex)) {
            return MobScaleResult.SCOPE_BOSS;
        }
        // NOTE: no isCanLeadFlock() early-out. It was OVER-inclusive as an exclusion: it dropped Hostile
        // combat families that set FlockCanLead (Undead zombies/ghouls/hounds/wraiths, Void crawlers, vermin,
        // cave raptors, Trork Rangers, etc.), leaving them unscaled. Livestock is covered by the attitude check
        // below (Template_Animal_Neutral defaults its attitude to Neutral) and harmless wildlife by the
        // can-it-fight check after it. (Neutral-authored AGGRESSIVE families - Scarak/Feran combat mobs - are
        // a separate follow-up via an Mmoscaling_Included NPCGroup tagset.)
        if (ws == null || ws.getDefaultPlayerAttitude() != Attitude.HOSTILE) {
            return null;
        }
        return FightingRoles.canFight(role) ? MobScaleResult.SCOPE_HOSTILE : null;
    }

    /** Native tagset membership; a NOT_FOUND (missing/unloaded group asset) skips the layer. */
    private static boolean inGroup(int groupIndex, int roleIndex) {
        if (groupIndex == AssetMapWithIndexes.NOT_FOUND) {
            return false;
        }
        try {
            return WorldSupport.hasTagInGroup(groupIndex, roleIndex);
        } catch (Throwable t) {
            return false; // tagset plugin unavailable: fall through to the attitude layer
        }
    }

    private static int bossIndex() {
        int idx = bossGroupIndex;
        if (idx == UNRESOLVED) {
            bossGroupIndex = idx = resolveGroupIndex(BOSS_GROUP_ID);
        }
        return idx;
    }

    private static int excludedIndex() {
        int idx = excludedGroupIndex;
        if (idx == UNRESOLVED) {
            excludedGroupIndex = idx = resolveGroupIndex(EXCLUDED_GROUP_ID);
        }
        return idx;
    }

    /** Resolve a group id to its asset-map index; NOT_FOUND when absent or the store is unavailable. */
    private static int resolveGroupIndex(@Nonnull String groupId) {
        try {
            return NPCGroup.getAssetMap().getIndex(groupId);
        } catch (Throwable t) {
            return AssetMapWithIndexes.NOT_FOUND;
        }
    }
}
