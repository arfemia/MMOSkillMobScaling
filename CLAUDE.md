# MMO Mob Scaling

Open-world mob scaling (one pace for every mob, special monsters by land, affixes, two HUD overlays). The family-wide rules apply here; this file adds only what is specific to this mod.

## Build and lockstep

- Build with `.\build.ps1` (`-Install:$false` builds only). `ziggfreed-common` is `compileOnly`, never bundled; the MMO is no dependency at all, compile or manifest (R597).
- `gradle/deprecation-gate.gradle` (run by `check`) is the MMO's (`mmo-family/mmo-skills`), copied byte for byte: it changes only by copying the MMO's.
- The `gradle.properties` pin (`ziggfreedCommonVersion`) follows its sibling's version in lockstep; a manifest `>=` floor is the oldest version the mod really needs and moves only for newer API, never above its pin (R364). The `LinkageError` guards are a mis-install net, not older-jar support.
- Meet the MMO only through ziggfreed-common's seams, never an import: a caster's ability through `NpcAbilityCasts`, a kill's rarity through the progression runtime's `KillQualifier` (no `KillRewardScale`: kill XP follows a mob's maximum health, R610), a HUD's per-player show through `PlayerSettings` under the card's `SURFACE`. Never write another mod's file.

## Gate and wiring

- Zero-cost gate: a disabled mod registers no systems. The `/mobscaling` command and the `BootEvent` audit register before the gate on purpose (purge must work on the uninstall path). `Enabled` needs a restart. Keep `MobScalingGate` off the `JavaPlugin` class so unit tests can load it.
- Factor contributions are claimed inside the enabled branch; another mod reads a mob's rarity through those factors, never through an exported API.
- Logging: `MobScalingPlugin.LOGGER` inside a `catch (Throwable)` (the `safeInfo` / `safeWarn` pattern) on any unit-reachable path, since the logger can throw an `Error` that escapes `catch (Exception)`; this mod has no `SafeLog`.

## Spawn roll

- The spawn lock has two halves: `MobScalingSpawnHook` stamps `PendingRollComponent` pre-add and `MobScalingRollSystem` rolls the tick after. The roll skips `ManualTrigger` spawn-marker spawns and encounter-bound subjects. A stamp onto a live entity fires no `RefSystem`, so the roll calls the effect and caster-arm bodies directly. A holder already carrying `ScaledMobComponent` is never re-rolled.
- Strength is `scaling/MobStrength.of` and nothing else: health is `Pace.Health` times the tier's and the variant's `Step.Health`, hits likewise with `Pace.Damage` and `Step.Hits`, loot the two loot multipliers. `Pace` is the settings', or a world file's own in that world. Each number is held to its range by `StrengthRange`, silently, and `ScalingContentValidator` names one that is out. Nothing here reads a player's power, and no trait carries a health or damage number.
- Only a roaming boss grows for a group (`ScaledMobComponent.isRoamingBoss`: the stamp's boss scope, no companion), never a plain or special monster or an elite. `event/MobScalingBossPartySystem` counts the players who have hurt it (a pet's hit counts its owner, nobody's distance is asked) on the transient component, and `PartyRule.healthShare` multiplies health through `MobStrength.healthWithParty`, never inside `MobScaleResult`. The share only rises, and the boss keeps its health fraction: never refill it.
- Which special monsters appear is the land's to say, and no strength reads the land. `world/LandResolver.landFor` answers it (a world file's `Land`, else the major zone's own discovery title, `Emerald_Wilds` and the like, else none) and `LandConfig.tableFor` its `LandTable`: a chance and each tier's share, the world file's `SpecialChance` and `Tiers` laid over the `Lands/<Land>.json` file's. No land, or a land no file covers, has `LandConfig.FIRST_LAND`'s. A place has no difficulty number: never add one back.
- `LandTable.with` is the one place a chance or a share is held to its bounds. The settings' `RaritySpawnChance`, where an owner or a preset writes it, is the first land's chance; the owner's `lands/Emerald_Wilds.json` wins over it.
- `Specials` false (settings, or a world file for its worlds) rolls no tier, variant or trait; a forced tier keeps its tier, step, aura and loot, and gets no trait.
- `RarityRoster.pick` spends both its draws before it can answer plain, and `VariantRoster.pick` its one, so a retune of a land never moves the numbers a mob's variant and traits are rolled with; keep any new draw in front of its first return. Rosters are ordered by id (tiers by `Rank` first), never by load order.
- Tiers are ordered by their authored `Rank`, ties by id (`Rarity.compareStrength`); Boss ranks highest, so a rolled tier never replaces a forced Boss.
- `MobClassifier` rolls a hostile creature only when it can fight, zc's `FightingRoles` (its built behaviour), never a list of roles here; `Mmoscaling_Excluded` is the owner's own opt-out and is asked first. Pace reaches every world: a dungeon we want harder authors its own `Pace` in a `Worlds/*.json`, and one that must play as authored sets `"Enabled": false` there.
- `Mmoscaling_Bosses` holds ambient world bosses only, by including zc's `Zig_World_Bosses`, the group zc's `Zig_Boss_Or_Elite` includes too, so a boss this mod forces is a boss to every boss rule (R672, R858); a new roaming boss goes in zc's group, never a list here. Encounter-raised or bound bosses are skipped before classification.
- The one exception: a boss whose binding row sets zc's `Scale.Companion` is scaled at `EncounterEngagedEvent` by `event/EncounterSubjectScaling` (`MobStrength.companion`: the owner's global Pace on the axes the binding opts in, never a world file's Pace and no step; a `ScaledMobComponent.ofCompanion` stamp; nothing in a world whose file sets `Enabled` false), once per run; the roll's skips put it back after a reload instead of stripping it. No boss id lives in this mod.

## Config

- Per-world consumers read `MobScalingConfig.spawnSettingsFor(world)`, never the global getters; prefer the `World` overload. Under `Parent`, a world file's `Where` and `Tiers` replace wholesale, never per leaf.
- Every runtime edit persists through `config/MobScalingOwnerWriter`; pages and commands never write owner files or mutate `MobScalingConfig`.
- A settings leaf nothing reads is deleted from codec, fold, page and lang together, and gets its row in `config/RetiredLeavesReport.TABLE`, which names it at boot to an owner or a pack still carrying it (a leaf no released version had needs none). No owner file is rewritten for it.

## Effects and damage

- Kept mod-side on purpose: the roll's result on the transient `ScaledMobComponent`; the hit multiply (`event/MobScalingHitStep`, attacker side, before armour, recorded through `NativeOutgoing.scaleHit`); the health factor as one additive amount through `HealthUtil.reconcileMaxHealthAdditive`, worked out again on every re-add, after `MobScalingHealthHold` has zeroed a negative amount so the engine's write of the role's maximum cannot kill the mob; Vampiric lifesteal and the on-hit effects (Freezing, Venomous) in `MobScalingOnHitSystem`, where a tick of an effect is no hit. Scaling changes no hit a mob takes.
- The rarity aura owns the body-tint channel; affix effects carry no tint, and a variant's aura is only a fallback. An aura is the tints and the pulse (`ModelVFXId`) alone, never `Particles`: the game's `Drop_*` particles are an item drop's beam (R1513, `AuraLookTest`).
- Speed effects author `HorizontalSpeedMultiplier` (NPCs) and `MovementEffects.SpeedMultiplier` (players) together.
- The `mmoscaling_hp` modifier persists with saved mobs: run `/mobscaling purge` before an uninstall (the console sweeps every loaded world).
