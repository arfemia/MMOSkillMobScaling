package com.ziggfreed.mmomobscaling.component;

import java.util.List;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.mmomobscaling.MobScalingPlugin;
import com.ziggfreed.mmomobscaling.affix.AffixCry;

/**
 * The TRANSIENT watch on a scaled mob for the war cries its affixes give it, each with its own timers, stamped at the
 * roll and ticked by {@code event/MobScalingEngageSystem} once the mob turns on a target. A mob with no cry never
 * carries one, so the system's query costs nothing for it. Like {@link CasterKitComponent}: a
 * {@code Supplier}-registered component, no codec, re-stamped identically by the roll after a chunk reload.
 *
 * <p>Mutated in place on the entity's own world thread; {@link #clone()} copies every timer, so an archetype move
 * mid-cry keeps its place.
 */
public final class EngageWatchComponent implements Component<EntityStore> {

    @Nonnull private final List<Cry> cries;
    /** The next time (epoch millis) the system looks at this mob's target again. */
    private volatile long nextLookAtMs;

    /** Engine default-supplier constructor: nothing to watch (overwritten by the populated stamp). */
    public EngageWatchComponent() {
        this(List.of());
    }

    public EngageWatchComponent(@Nonnull List<AffixCry> cries) {
        this(cries.stream().map(Cry::new).toList(), 0L);
    }

    private EngageWatchComponent(@Nonnull List<Cry> cries, long nextLookAtMs) {
        this.cries = cries;
        this.nextLookAtMs = nextLookAtMs;
    }

    /** The mob's war cries, each with its own timers. */
    @Nonnull
    public List<Cry> cries() {
        return cries;
    }

    public long nextLookAtMs() {
        return nextLookAtMs;
    }

    public void setNextLookAtMs(long v) {
        nextLookAtMs = v;
    }

    @Nonnull
    @Override
    public Component<EntityStore> clone() {
        return new EngageWatchComponent(cries.stream().map(Cry::copy).toList(), nextLookAtMs);
    }

    /** The registered component type (resolved via the plugin singleton; registered in {@code setup()}). */
    @Nonnull
    public static ComponentType<EntityStore, EngageWatchComponent> getComponentType() {
        return MobScalingPlugin.getInstance().getEngageWatchComponentType();
    }

    /**
     * One war cry and its timers: when the mob may cry next (0, the first cry, comes as soon as it turns on a
     * target), when the cry under way lands (0 when none is), and the target it is crying against.
     */
    public static final class Cry {

        @Nonnull private final AffixCry cry;
        private volatile long nextCryAtMs;
        private volatile long landsAtMs;
        @Nullable private volatile Ref<EntityStore> target;

        Cry(@Nonnull AffixCry cry) {
            this.cry = cry;
        }

        @Nonnull
        public AffixCry cry() {
            return cry;
        }

        public long nextCryAtMs() {
            return nextCryAtMs;
        }

        public long landsAtMs() {
            return landsAtMs;
        }

        @Nullable
        public Ref<EntityStore> target() {
            return target;
        }

        /** A cry begins against {@code against}, landing at {@code landsAt}. */
        public void begin(@Nonnull Ref<EntityStore> against, long landsAt) {
            this.target = against;
            this.landsAtMs = landsAt;
        }

        /** The cry landed (or was dropped): the next comes at {@code nextAt}. */
        public void landed(long nextAt) {
            this.target = null;
            this.landsAtMs = 0L;
            this.nextCryAtMs = nextAt;
        }

        /** Hold the next cry until {@code nextAt} without one under way (the mob already wears a rally). */
        public void holdUntil(long nextAt) {
            this.nextCryAtMs = nextAt;
        }

        @Nonnull
        Cry copy() {
            Cry copy = new Cry(cry);
            copy.nextCryAtMs = nextCryAtMs;
            copy.landsAtMs = landsAtMs;
            copy.target = target;
            return copy;
        }
    }
}
