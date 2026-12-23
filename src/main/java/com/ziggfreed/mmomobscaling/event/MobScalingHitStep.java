package com.ziggfreed.mmomobscaling.event;

import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.SystemGroup;
import com.hypixel.hytale.component.dependency.Dependency;
import com.hypixel.hytale.component.dependency.Order;
import com.hypixel.hytale.component.dependency.SystemDependency;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.server.core.modules.entity.damage.Damage;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageCause;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageEventSystem;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageModule;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageSystems;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.stats.condition.Nearby;
import com.ziggfreed.common.stats.damage.NativeOutgoing;
import com.ziggfreed.common.stats.damage.SentOnHits;
import com.ziggfreed.common.stats.damage.TypedDamageBonusSystem;
import com.ziggfreed.mmomobscaling.MobScalingPlugin;
import com.ziggfreed.mmomobscaling.component.ScaledMobComponent;
import com.ziggfreed.mmomobscaling.scaling.MobStrength;

/**
 * How hard a scaled mob hits: a {@link DamageEventSystem} in {@code DamageModule.getFilterDamageGroup()} that
 * multiplies every hit a scaled ATTACKER deals by what is frozen on its {@link ScaledMobComponent}: its hit factor
 * times its land's match for the hit's own damage cause ({@link MobStrength#hitFor}).
 * Every damage cause with an entity behind it counts, a pack's own type included. It reads the attacker alone:
 * nothing here changes a hit a scaled mob takes, so what its health bar shows is what there is to get through.
 *
 * <p><b>The cause is the exact one the hit carries,</b> never a parent of it: a Slashing hit does not take a match's
 * Physical figure. A cause the match does not name, or one that cannot be read, takes the match for every other hit.
 *
 * <p><b>One multiplier over the whole hit.</b> The hit arrives with the engine's outgoing-damage effects already in
 * it (a weaken on the mob, a rally), so their percents multiply with this factor, and a weaken takes its full stated
 * share off a scaled mob's hit. The factor is recorded through ziggfreed-common's
 * {@link NativeOutgoing#scaleHit}, so a flat a later step adds to the hit meets it as the rest of the hit did.
 *
 * <p><b>What it leaves alone:</b> a hit on the attacker itself, and a hit that is a share of another one sent on
 * ({@link SentOnHits#whole}): the first hit was already scaled. A hit that is only partly such a share is scaled on
 * the rest of it ({@link SentOnHits#multiply}).
 *
 * <p><b>Ordering ({@link #getDependencies}).</b> Pinned BEFORE ziggfreed-common's route step
 * ({@code TypedDamageBonusSystem}), which every consumer fold adding to the hit's sum orders itself after (MMO
 * Skill Tree's {@code CombatDamageEventSystem}, its talent and ability flats, among them), and BEFORE the vanilla
 * {@code ArmorDamageReduction}, so a flat resistance on the victim's armor comes off the scaled hit: a raw 10 at a
 * factor of 3 against a flat 2 lands 28, where scaling last would land 24. The edge names the library's class, never
 * another mod's, so the step installs on a server without MMO Skill Tree. It names no edge against the engine's
 * {@code ScaleOutgoingDamageFromEntityEffects}: ziggfreed-common's sent-on step has to run straight after that one,
 * and an edge here could put this step between the two. Percents multiply whichever side of the engine's step this
 * one lands on.
 *
 * <p><b>The {@code DamageSystems.ArmorDamageReduction} class literal is a DECISION, not an oversight
 * (maintainer ruling, 2026-09-28: it stays).</b> The engine marks the class deprecated ("Move to modifiers")
 * and names no replacement. Here it is only an ordering target inside a {@code SystemDependency}, never a call,
 * and there is no other handle on the armor step: the engine's {@code DependencyGraph} admits an edge by class,
 * group or type, and a group or type edge would land on every Filter-group peer rather than on the armor step
 * alone. So it stays with the build's {@code // DEPRECATION-KEPT} marker and no {@code @SuppressWarnings} (the
 * class is deprecated without {@code forRemoval}), revisited when the engine finishes moving armor to
 * modifiers. If the class ever leaves a server build the failure is LOUD at boot, never silent wrong ordering:
 * constructing this step (or the dependency's {@code validate()}) throws, and {@code MobScalingPlugin}'s
 * guarded registration logs SEVERE and boots without it (scaled mobs then hit for ordinary damage for the
 * session; their health still scales).
 *
 * <p><b>On-hit affixes are NOT here.</b> Vampiric lifesteal, the Freezing slow and Venomous's poison live in
 * {@link MobScalingOnHitSystem} (the INSPECT group), where {@code damage.getAmount()} is the FINAL applied value
 * (post-armor, post-every-fold, post-rounding, dead-victim already cancelled). Whole body try-guarded; never
 * initiates damage.
 */
public final class MobScalingHitStep extends DamageEventSystem {

    /** A failure here repeats on every hit, so it is said once. */
    private static final AtomicBoolean WARNED = new AtomicBoolean();

    @Nonnull
    private final Set<Dependency<EntityStore>> dependencies = Set.of(
            // Filter-phase peer ordering: the multiply lands, and is recorded, before ziggfreed-common's route step,
            // which every consumer fold that adds to the hit's sum (MMO Skill Tree's talent and ability flats) orders
            // itself AFTER, so those flats meet the same factor. Named on the library, never on another mod, so this
            // step installs whatever else the server runs.
            new SystemDependency<>(Order.BEFORE, TypedDamageBonusSystem.class),
            // Scale the hit as rolled, before armor subtracts from it (see the class javadoc for what that is worth).
            // A class literal used as an ORDERING TARGET only, never a call; the class javadoc records why it
            // stays and when it is revisited.
            // DEPRECATION-KEPT: no replacement system exists for the armor step, and this step must run before it
            new SystemDependency<>(Order.BEFORE, DamageSystems.ArmorDamageReduction.class));

    @Nonnull
    @Override
    public SystemGroup<EntityStore> getGroup() {
        return DamageModule.get().getFilterDamageGroup();
    }

    @Nonnull
    @Override
    public Set<Dependency<EntityStore>> getDependencies() {
        return dependencies;
    }

    @Nullable
    @Override
    public Query<EntityStore> getQuery() {
        return Query.any();
    }

    @Override
    public void handle(int index, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
            @Nonnull CommandBuffer<EntityStore> cb, @Nonnull Damage damage) {
        try {
            if (damage.isCancelled() || !(damage.getAmount() > 0f)
                    || !(damage.getSource() instanceof Damage.EntitySource source) || SentOnHits.whole(damage)) {
                return;
            }
            Ref<EntityStore> attacker = source.getRef();
            if (attacker == null || !attacker.isValid()) {
                return;
            }
            ScaledMobComponent scaled = store.getComponent(attacker, ScaledMobComponent.getComponentType());
            if (scaled == null) {
                return; // the attacker is not a scaled mob
            }
            float factor = (float) MobStrength.hitFor(scaled.result(), causeId(damage));
            if (factor == 1f || Nearby.same(attacker, chunk.getReferenceTo(index))) {
                return;
            }
            float before = damage.getAmount();
            SentOnHits.multiply(damage, factor);
            keepLandingHitLanding(damage, before);
            NativeOutgoing.scaleHit(damage, factor);
        } catch (Throwable t) {
            if (WARNED.compareAndSet(false, true)) {
                safeWarn("scaling a mob's hit failed, so it landed as it was (said once): " + t);
            }
        }
    }

    /** The exact damage cause of the hit, never a parent of it; null when it cannot be read. */
    @Nullable
    private static String causeId(@Nonnull Damage damage) {
        try {
            DamageCause cause = DamageCause.getAssetMap().getAsset(damage.getDamageCauseIndex());
            return cause == null ? null : cause.getId();
        } catch (RuntimeException e) {
            return null;
        }
    }

    /**
     * Keep a hit that was landing from being scaled into nothing.
     *
     * <p>Damage reaches the health stat as {@code Math.round(amount)}, so anything under half a point
     * arrives as exactly zero while the swing itself still counts as a completed hit. A mob whose hits are
     * scaled down could therefore swing at a player forever and never move the health bar, with nothing
     * anywhere to say why. So when the hit arriving here was already worth at least a point, the hit
     * leaving here is too.
     *
     * <p>This is a floor on what this step's multiply may do, for a factor under 1. The victim's armor and
     * resistances are subtracted afterwards and can still take a hit to zero, which is ordinary armor
     * behaviour. The single point is the engine's rounding granularity rather than a balance figure, which is
     * why it is not a setting. How low a mob's hits may scale is {@code Pace.Damage}'s own range.
     */
    private static void keepLandingHitLanding(@Nonnull Damage damage, float before) {
        if (before >= 1f && damage.getAmount() < 1f) {
            damage.setAmount(1f);
        }
    }

    private static void safeWarn(@Nonnull String message) {
        try {
            MobScalingPlugin.LOGGER.atWarning().log(message);
        } catch (Throwable ignored) {
            // log-manager-less JVMs
        }
    }
}
