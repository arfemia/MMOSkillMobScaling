package com.ziggfreed.mmomobscaling.event;

import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.Archetype;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.RefSystem;
import com.hypixel.hytale.server.core.asset.type.entityeffect.config.EntityEffect;
import com.hypixel.hytale.server.core.entity.effect.ActiveEntityEffect;
import com.hypixel.hytale.server.core.entity.effect.EffectControllerComponent;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.instance.effect.EntityEffectService;
import com.ziggfreed.mmomobscaling.MobScalingPlugin;
import com.ziggfreed.mmomobscaling.affix.Affix;
import com.ziggfreed.mmomobscaling.component.ScaledMobComponent;
import com.ziggfreed.mmomobscaling.config.AffixConfig;
import com.ziggfreed.mmomobscaling.config.RarityConfig;
import com.ziggfreed.mmomobscaling.config.VariantConfig;
import com.ziggfreed.mmomobscaling.rarity.Rarity;
import com.ziggfreed.mmomobscaling.scaling.MobScaleResult;
import com.ziggfreed.mmomobscaling.variant.Variant;

/**
 * RECONCILES a scaled mob's native aura + affix EFFECTS to the CURRENT roll via the asset-authoritative
 * {@code EntityEffectService.apply}. The mob's health and its damage are no effects: one is a stat modifier, the
 * other {@link MobScalingHitStep}.
 *
 * <p>{@link MobScalingRollSystem} calls {@link #reconcile} itself when it stamps a fresh roll. The {@link RefSystem}
 * half (query = the {@code ScaledMobComponent} archetype) covers a mob that enters the store with a stamp already on
 * it: a live one added again by a role change, a section waking or a world change, and one
 * {@link MobScalingSpawnHook}'s cleanup has just stamped as stripped. A load from disk drops the transient stamp, so
 * that mob is rolled again and reconciled by the roll.
 *
 * <p><b>Reconcile, not add-only.</b> It first RE-COMPUTES the desired {@code Mmoscaling_*} effect id set from
 * the fresh {@link MobScaleResult} (rarity aura + each {@code STAT} affix's own {@code EffectId}), then:
 * <ol>
 *   <li>SWEEPS any active INFINITE effect whose id starts {@code Mmoscaling_} and is NOT desired
 *       (removeEffect) - so a rarity downgrade / retune / an excluded-mob cleanup never leaves a stale or
 *       double aura. Timed effects are left alone (a legit victim-applied Freezing slow must survive).</li>
 *   <li>APPLIES each desired effect (idempotent by index, so one the mob already wears is a no-op).</li>
 * </ol>
 *
 * <p>HYBRID affixes (Freezing, Venomous) are skipped for self-apply - their {@code EffectId} is what
 * {@link MobScalingOnHitSystem} puts on the VICTIM of a hit, not a self effect. Whole body try-guarded.
 */
public final class MobScalingEffectApplySystem extends RefSystem<EntityStore> {

    /** Every mod-applied effect id carries this prefix; the sweep only ever removes ids under it. */
    static final String EFFECT_PREFIX = "Mmoscaling_";

    /** Warn-once-per-distinct-id set, so a busy spawner with one typo'd id does not warn every spawn. */
    private static final Set<String> WARNED_IDS = ConcurrentHashMap.newKeySet();

    @Nonnull
    private final ComponentType<EntityStore, ScaledMobComponent> scaledType = ScaledMobComponent.getComponentType();

    @Nonnull
    private final Query<EntityStore> query = Archetype.of(scaledType);

    @Nonnull
    @Override
    public Query<EntityStore> getQuery() {
        return query;
    }

    @Override
    public void onEntityAdded(@Nonnull Ref<EntityStore> ref, @Nonnull AddReason reason,
            @Nonnull Store<EntityStore> store, @Nonnull CommandBuffer<EntityStore> cb) {
        try {
            if (!ref.isValid()) {
                return;
            }
            ScaledMobComponent comp = store.getComponent(ref, scaledType);
            if (comp == null) {
                return;
            }
            reconcile(ref, comp.result(), cb);
        } catch (Throwable t) {
            safeWarn("effect apply failed: " + t);
        }
    }

    /**
     * Reconcile the live entity's {@code Mmoscaling_*} effects to {@code result}: the sweep of any
     * stale infinite one, then the apply of each desired one. The body behind {@link #onEntityAdded},
     * and the call {@code MobScalingRollSystem} makes directly when it stamps a roll onto a LIVE
     * entity on a tick after its spawn (a component added to a live entity moves it between archetype
     * chunks without re-adding it, so no {@code RefSystem} sees that stamp). Takes either a
     * {@code CommandBuffer} (inside a system) or the {@code Store} (an encounter's boss, scaled on a world task).
     */
    public static void reconcile(@Nonnull Ref<EntityStore> ref, @Nonnull MobScaleResult result,
            @Nonnull ComponentAccessor<EntityStore> accessor) {
        EffectControllerComponent ctrl = accessor.getComponent(ref, EffectControllerComponent.getComponentType());
        if (ctrl == null) {
            return;
        }
        Set<String> desired = desiredEffectIds(result);
        sweepStale(ref, ctrl, accessor, desired); // remove stale Mmoscaling_* infinite effects BEFORE re-applying
        for (String effectId : desired) {
            apply(ref, accessor, effectId);
        }
    }

    @Override
    public void onEntityRemove(@Nonnull Ref<EntityStore> ref, @Nonnull RemoveReason reason,
            @Nonnull Store<EntityStore> store, @Nonnull CommandBuffer<EntityStore> cb) {
        // No-op: DeathSystems.ClearEntityEffects clears our infinite effects on death.
    }

    /**
     * The Mmoscaling_ effect ids this roll WANTS: the rarity aura (or, when the rarity has none, the VARIANT's
     * aura as a fallback - the rarity always wins the single body-tint channel, so the two never fight) + each
     * STAT affix's self effect. No other kind has one.
     */
    @Nonnull
    private static Set<String> desiredEffectIds(@Nonnull MobScaleResult r) {
        Set<String> desired = new HashSet<>();
        boolean rarityAura = false;
        if (r.hasRarity()) {
            Rarity rarity = RarityConfig.getInstance().resolve(r.rarityId());
            if (rarity != null && rarity.auraEffectId() != null) {
                desired.add(rarity.auraEffectId());
                rarityAura = true;
            }
        }
        // Variant aura is a FALLBACK tint: applied only when the base rarity contributed no aura (a plain-base
        // variant mob, e.g. a "Horrific Spider"), so a variant riding a rarity keeps the rarity's tint.
        if (!rarityAura && r.hasVariant()) {
            Variant variant = VariantConfig.getInstance().resolve(r.variantId());
            if (variant != null && variant.auraEffectId() != null) {
                desired.add(variant.auraEffectId());
            }
        }
        for (String affixId : r.affixIds()) {
            Affix affix = AffixConfig.getInstance().resolve(affixId);
            // STAT affixes self-apply their native effect (Armored DamageResistance, Swift speed, Stalwart
            // knockback immunity). BEHAVIORAL (Vampiric) has no self effect; HYBRID (Freezing, Venomous) is victim-directed.
            if (affix != null && affix.effectId() != null && Affix.KIND_STAT.equals(affix.kind())) {
                desired.add(affix.effectId());
            }
        }
        return desired;
    }

    /** Remove EVERY active INFINITE {@code Mmoscaling_*} effect (the {@code /mobscaling purge} sweep). */
    public static boolean sweepAll(@Nonnull Ref<EntityStore> ref, @Nonnull EffectControllerComponent ctrl,
            @Nonnull ComponentAccessor<EntityStore> accessor) {
        return sweepStale(ref, ctrl, accessor, Set.of());
    }

    /**
     * Remove any active INFINITE {@code Mmoscaling_*} effect not in {@code desired} (stale aura / affix).
     *
     * @return true when at least one effect was removed
     */
    private static boolean sweepStale(@Nonnull Ref<EntityStore> ref, @Nonnull EffectControllerComponent ctrl,
            @Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull Set<String> desired) {
        ActiveEntityEffect[] active = ctrl.getAllActiveEntityEffects();
        if (active == null) {
            return false;
        }
        boolean removedAny = false;
        for (ActiveEntityEffect ae : active) {
            String id = ownStandingId(ae);
            if (id != null && !desired.contains(id)) {
                ctrl.removeEffect(ref, ae.getEntityEffectIndex(), accessor);
                removedAny = true;
            }
        }
        return removedAny;
    }

    /**
     * Does this controller carry an INFINITE {@code Mmoscaling_*} effect, the kind the sweep removes? What the
     * pre-add residue check asks, where there is no {@code Ref} to remove one through.
     */
    static boolean carriesOwn(@Nullable EffectControllerComponent ctrl) {
        ActiveEntityEffect[] active = ctrl == null ? null : ctrl.getAllActiveEntityEffects();
        if (active == null) {
            return false;
        }
        for (ActiveEntityEffect ae : active) {
            if (ownStandingId(ae) != null) {
                return true;
            }
        }
        return false;
    }

    /** The effect's id when it is one this mod put on for good; null for a timed one (a Freezing slow) or another's. */
    @Nullable
    private static String ownStandingId(@Nullable ActiveEntityEffect ae) {
        if (ae == null || !ae.isInfinite()) {
            return null;
        }
        EntityEffect asset = EntityEffect.getAssetMap().getAsset(ae.getEntityEffectIndex());
        String id = asset == null ? null : asset.getId();
        return id != null && id.startsWith(EFFECT_PREFIX) ? id : null;
    }

    /** Asset-authoritative apply (idempotent by index); warn-once on an unresolved id. */
    private static void apply(@Nonnull Ref<EntityStore> ref, @Nonnull ComponentAccessor<EntityStore> accessor,
            @Nonnull String effectId) {
        if (!applyAsset(ref, accessor, effectId) && WARNED_IDS.add(effectId)) {
            safeWarn("scaled-mob effect not applied (unregistered id or engine-rejected): " + effectId);
        }
    }

    /** {@code EntityEffectService.apply} over whichever accessor the reconcile was handed. */
    private static boolean applyAsset(@Nonnull Ref<EntityStore> ref, @Nonnull ComponentAccessor<EntityStore> accessor,
            @Nonnull String effectId) {
        if (accessor instanceof CommandBuffer<EntityStore> cb) {
            return EntityEffectService.apply(ref, effectId, cb);
        }
        if (accessor instanceof Store<EntityStore> store) {
            return EntityEffectService.apply(ref, effectId, store);
        }
        return false;
    }

    private static void safeWarn(@Nonnull String message) {
        try {
            MobScalingPlugin.LOGGER.atWarning().log(message);
        } catch (Throwable ignored) {
            // log-manager-less JVMs
        }
    }
}
