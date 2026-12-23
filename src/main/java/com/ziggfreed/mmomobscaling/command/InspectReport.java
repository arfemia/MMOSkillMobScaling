package com.ziggfreed.mmomobscaling.command;

import java.util.List;
import java.util.Locale;
import java.util.Map;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.i18n.Msg;
import com.ziggfreed.common.i18n.NativeNames;
import com.ziggfreed.common.util.EntityIdentifierUtil;
import com.ziggfreed.mmomobscaling.affix.Affix;
import com.ziggfreed.mmomobscaling.asset.WorldSettings;
import com.ziggfreed.mmomobscaling.component.ScaledMobComponent;
import com.ziggfreed.mmomobscaling.config.AffixConfig;
import com.ziggfreed.mmomobscaling.config.LandConfig;
import com.ziggfreed.mmomobscaling.config.MobScalingConfig;
import com.ziggfreed.mmomobscaling.config.RarityConfig;
import com.ziggfreed.mmomobscaling.config.SpawnScalingSettings;
import com.ziggfreed.mmomobscaling.config.VariantConfig;
import com.ziggfreed.mmomobscaling.config.WorldSettingsConfig;
import com.ziggfreed.mmomobscaling.event.CrosshairMob;
import com.ziggfreed.mmomobscaling.i18n.MobScalingTextUtil;
import com.ziggfreed.mmomobscaling.match.LandMatches;
import com.ziggfreed.mmomobscaling.rarity.Rarity;
import com.ziggfreed.mmomobscaling.roster.Rosters;
import com.ziggfreed.mmomobscaling.scaling.LandMatch;
import com.ziggfreed.mmomobscaling.scaling.MobScaleResult;
import com.ziggfreed.mmomobscaling.scaling.MobStrength;
import com.ziggfreed.mmomobscaling.scaling.Pace;
import com.ziggfreed.mmomobscaling.scaling.Step;
import com.ziggfreed.mmomobscaling.scaling.StrengthRange;
import com.ziggfreed.mmomobscaling.variant.Variant;
import com.ziggfreed.mmomobscaling.world.LandResolver;
import com.ziggfreed.mmomobscaling.world.LandTable;

/**
 * What {@code /mobscaling inspect} says: the place a player stands in, through the reads a spawn there takes, then the
 * monster in the crosshair, from its own stamp. Every number is a factor or a percent, sent as a typed param; there is no
 * level and no power number. The place's numbers are the settings of now and the monster's those of its roll, so after
 * a settings change the two disagree until the monster loads again.
 */
final class InspectReport {

    private static final String KEY = "mmomobscaling.command.inspect.";
    private static final String MOB_KEY = KEY + "mob.";

    private final PlayerRef player;

    private InspectReport(@Nonnull PlayerRef player) {
        this.player = player;
    }

    /** Send {@code player}, standing in {@code world} as {@code ref}, the whole report. World thread. */
    static void send(@Nonnull PlayerRef player, @Nonnull World world, @Nonnull Store<EntityStore> store,
            @Nonnull Ref<EntityStore> ref) {
        TransformComponent transform = store.getComponent(ref, TransformComponent.getComponentType());
        if (transform == null) {
            return;
        }
        InspectReport report = new InspectReport(player);
        // The per-world view, so the report holds the world's actual numbers.
        SpawnScalingSettings spawn = MobScalingConfig.getInstance().spawnSettingsFor(world);
        if (report.sendPlace(world, transform, spawn)) {
            report.sendMob(store, CrosshairMob.inView(store, ref, spawn));
        }
    }

    /** What a spawn here rolls from; false where scaling is off, which ends the report. */
    private boolean sendPlace(@Nonnull World world, @Nonnull TransformComponent transform,
            @Nonnull SpawnScalingSettings spawn) {
        // Null where the server booted with the mod off: an owner may have switched it on since, but no monster is
        // scaled, and no stamp can be read, until the next boot.
        boolean registered = ScaledMobComponent.getComponentType() != null;
        boolean on = registered && MobScalingConfig.getInstance().isEnabled() && spawn.isWorldScalingEnabled();
        say("header");
        send(line("world").param("enabled", on));
        String file = worldFile(world);
        send(line("file").param("file", file == null ? line("no_file") : Message.raw(file)));
        if (!on) {
            say("off");
            return false;
        }
        String land = LandResolver.get().landFor(world, transform, spawn);
        send(line("zone").param("land", land.isEmpty() ? line("no_land")
                : line("land_id").param("land", NativeNames.zoneNameMsg(land)).param("id", land)));
        // How strong a plain monster of this world is; the match, then a tier's and a variant's step multiply on top.
        Pace pace = spawn.pace();
        send(line("pace").param("health", rounded(pace.health(), 1000.0))
                .param("damage", rounded(pace.damage(), 1000.0)));
        sendMatch(LandMatches.forMonster(world, land), land);
        sendSpecials(spawn, land);
        return true;
    }

    /** The id of the world file whose rule applies in {@code world}; null when none does. */
    @Nullable
    private static String worldFile(@Nonnull World world) {
        WorldSettingsConfig worlds = WorldSettingsConfig.getInstance();
        WorldSettings applied = worlds.resolve(world);
        for (Map.Entry<String, WorldSettings> file : worlds.foldedView().entrySet()) {
            if (file.getValue() == applied) {
                return file.getKey();
            }
        }
        return null;
    }

    /** The trained-fighter match a monster here takes, or why it takes none. */
    private void sendMatch(@Nonnull LandMatch match, @Nonnull String land) {
        if (!match.changesAnything()) {
            String why = LandMatches.whyNone(land).name().toLowerCase(Locale.ROOT);
            send(line("match_none").param("why", line("why." + why)));
            return;
        }
        send(factors(KEY + "match", match.health(), match.hits()));
        match.hitsByCause().forEach(this::sendCause);
    }

    /** The chance a monster is special here and each tier's share of the special ones, or that they are off here. */
    private void sendSpecials(@Nonnull SpawnScalingSettings spawn, @Nonnull String land) {
        if (!spawn.specials()) {
            say("chance_off");
            return;
        }
        LandTable table = LandConfig.getInstance().tableFor(land, spawn);
        send(line("chance").param("chance", percent(table.specialChance())));
        List<Rarity> rolled = Rosters.rarity().ladder().stream()
                .filter(tier -> table.shareOf(tier.id()) > 0.0 && spawn.isRarityAllowed(tier.id()))
                .toList();
        double total = rolled.stream().mapToDouble(tier -> table.shareOf(tier.id())).sum();
        for (Rarity tier : rolled) {
            send(step(KEY + "tier", tier.step())
                    .param("tier", Message.translation(MobScalingTextUtil.rarityNameKey(tier)))
                    .param("share", percent(table.shareOf(tier.id()) / total)));
        }
    }

    /** The monster in the crosshair, from its stamp; its tier's and its variant's own steps alone come from their files. */
    private void sendMob(@Nonnull Store<EntityStore> store, @Nullable CrosshairMob mob) {
        if (mob == null) {
            say("mob.none");
            return;
        }
        send(line("mob.header").param("name", mob.name() != null ? mob.name()
                : Message.raw(EntityIdentifierUtil.describeEntity(store, mob.ref()))));
        ScaledMobComponent scaling = mob.scaling();
        MobScaleResult scale = ScaledMobComponent.scaleOf(scaling);
        if (scaling == null || scale == null) {
            say("mob.unscaled");
            return;
        }
        if (scaling.companion()) {
            say("mob.encounter");
        } else {
            sendMakeup(scale);
        }
        LandMatch match = scale.match();
        boolean matched = match.changesAnything();
        if (matched) {
            send(factors(MOB_KEY + "match", match.health(), match.hits()));
        }
        if (ScaledMobComponent.isRoamingBoss(scaling)) {
            send(line("mob.party").param("count", scaling.partySize())
                    .param("share", rounded(scaling.partyShare(), 100.0)));
        }
        send(factors(MOB_KEY + "total", scaling.healthMult(), MobStrength.hitFor(scale, null)));
        if (matched) {
            match.hitsByCause().keySet().forEach(cause -> sendCause(cause, MobStrength.hitFor(scale, cause)));
        }
        float max = mob.health().getMax();
        send(line("mob.health").param("max", Math.round(max))
                .param("base", (int) Math.round(max / scaling.healthMult())));
    }

    /** What the roll made of a monster: its tier or that it is plain, its variant, and each affix. */
    private void sendMakeup(@Nonnull MobScaleResult scale) {
        if (scale.hasRarity()) {
            Rarity tier = RarityConfig.getInstance().resolve(scale.rarityId());
            send(step(MOB_KEY + "tier", tier == null ? Step.NONE : tier.step()).param("tier", tier == null
                    ? Message.raw(scale.rarityId()) : Message.translation(MobScalingTextUtil.rarityNameKey(tier))));
        } else {
            say("mob.plain");
        }
        if (scale.hasVariant()) {
            Variant variant = VariantConfig.getInstance().resolve(scale.variantId());
            send(step(MOB_KEY + "variant", variant == null ? Step.NONE : variant.step()).param("variant",
                    variant == null ? Message.raw(scale.variantId())
                            : Message.translation(MobScalingTextUtil.variantNameKey(variant))));
        }
        for (String id : scale.affixIds()) {
            Affix affix = AffixConfig.getInstance().resolve(id);
            send(line("mob.affix").param("affix", affix == null ? Message.raw(id)
                    : Message.translation(MobScalingTextUtil.affixNameKey(affix))));
        }
    }

    /** What a hit of one damage cause is multiplied by. */
    private void sendCause(@Nonnull String cause, double factor) {
        send(line("cause").param("cause", cause).param("out", rounded(factor, 100.0)));
    }

    private void say(@Nonnull String key) {
        send(line(key));
    }

    private void send(@Nonnull Message message) {
        player.sendMessage(message);
    }

    @Nonnull
    private static Message line(@Nonnull String key) {
        return Message.translation(KEY + key);
    }

    /** A line with a health and a hit factor. */
    @Nonnull
    static Message factors(@Nonnull String fullKey, double health, double hits) {
        return Message.translation(fullKey).param("hp", rounded(health, 100.0)).param("out", rounded(hits, 100.0));
    }

    /** A line with a tier's or a variant's own step, each number as the roll counts it. */
    @Nonnull
    private static Message step(@Nonnull String fullKey, @Nonnull Step step) {
        return factors(fullKey, StrengthRange.STEP.hold(step.health(), 1.0), StrengthRange.STEP.hold(step.hits(), 1.0));
    }

    /**
     * {@code value} to as many decimals as {@code scale} has zeros, showing only the digits it needs. Every number here
     * that may hold a fraction binds through this: a double on the engine's own param reads with three decimals.
     */
    @Nonnull
    private static Message rounded(double value, double scale) {
        return Msg.num(Math.round(value * scale) / scale);
    }

    /** A share of one as a percentage, to one decimal. */
    @Nonnull
    private static Message percent(double share) {
        return rounded(share * 100.0, 10.0);
    }
}
