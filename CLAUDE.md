# MMO Mob Scaling

Open-world mob difficulty scaling (rarity ladder, affixes, region power, two HUD overlays). The family-wide rules apply here; this file adds only what is specific to this mod. Power-difficulty derivation: the MMO repo's `git -C mmo-family/mmo-skills show archive/claude-infra-2026-10:.claude/plans/power-difficulty-parity.md`.

## Build and lockstep

- Build with `.\build.ps1` (`-Install:$false` builds only). `ziggfreed-common` is `compileOnly`, never bundled; the MMO is no dependency at all, compile or manifest (R597).
- `gradle/deprecation-gate.gradle` (run by `check`) is the MMO's (`mmo-family/mmo-skills`), copied byte for byte: it changes only by copying the MMO's.
- The `gradle.properties` pin (`ziggfreedCommonVersion`) follows its sibling's version in lockstep; a manifest `>=` floor is the oldest version the mod really needs and moves only for newer API, never above its pin (R364). The `LinkageError` guards are a mis-install net, not older-jar support.
- Meet the MMO only through ziggfreed-common's seams, never an import: player power through `config/PlayerPowerReads` (the player power seam, the MMO's Power Level where it fills it, else the library's gear reading), a caster's ability through `NpcAbilityCasts`, a kill's rarity through the progression runtime's `KillQualifier` (no `KillRewardScale`: kill XP follows a mob's maximum health, R610), a HUD's per-player show through `PlayerSettings` under the card's `SURFACE`. Never write another mod's file.

## Gate and wiring

- Zero-cost gate: a disabled mod registers no systems. The `/mobscaling` command and the `BootEvent` audit register before the gate on purpose (purge must work on the uninstall path). `Enabled` needs a restart. Keep `MobScalingGate` off the `JavaPlugin` class so unit tests can load it.
- Factor contributions are claimed inside the enabled branch; another mod reads a mob's rarity through those factors, never through an exported API.
- Logging: `MobScalingPlugin.LOGGER` inside a `catch (Throwable)` (the `safeInfo` / `safeWarn` pattern) on any unit-reachable path, since the logger can throw an `Error` that escapes `catch (Exception)`; this mod has no `SafeLog`.

## Spawn roll

- The spawn lock has two halves: `MobScalingSpawnHook` stamps `PendingRollComponent` pre-add and `MobScalingRollSystem` rolls the tick after. The roll skips `ManualTrigger` spawn-marker spawns and encounter-bound subjects. A stamp onto a live entity fires no `RefSystem`, so the roll calls the effect and caster-arm bodies directly. A holder already carrying `ScaledMobComponent` is never re-rolled.
- A spawn resolves two numbers (`scaling/SpawnDifficulty`, R478, R1198): the place (escalated floor) sets health and damage, the roll (place plus the group delta) sets what a mob rolls; `OpenWorld.GroupDeltaStatShare` (0 shipped) is the share of the group's move health and damage take. The rarity, variant and affix picks and the caster gate read the roll (`MobScaleResult.rollDifficulty`); the fold, the HUD tier word and the `mob_difficulty` factor read `MobScaleResult.difficulty`, the stat difficulty. Never let player power reach health or damage except through that share.
- Rarity and variant multiply the curve-read difficulty (`dEff`), which is not re-clamped to `MaxCap`.
- `MobClassifier` rolls a hostile creature only when it can fight, zc's `FightingRoles` (its built behaviour), never a list of roles here; `Mmoscaling_Excluded` is the owner's own opt-out and is asked first. `Difficulty.Floor` ships at 1, so a world with no zone floor and no `Worlds/*.json` plays as authored; a dungeon we want harder authors its own `Floor`.
- `Mmoscaling_Bosses` holds ambient world bosses only, by including zc's `Zig_World_Bosses`, the group zc's `Zig_Boss_Or_Elite` includes too, so a boss this mod forces is a boss to every boss rule (R672, R858); a new roaming boss goes in zc's group, never a list here. Encounter-raised or bound bosses are skipped before classification.
- The one exception: a boss whose binding row sets zc's `Scale.Companion` is scaled at `EncounterEngagedEvent` by `event/EncounterSubjectScaling` (the adds' level, `MobScaleFold.anchored`, a `ScaledMobComponent.ofCompanion` stamp), once per run; the roll's skips put it back after a reload instead of stripping it. No boss id lives in this mod.

## Config

- Per-world consumers read `MobScalingConfig.spawnSettingsFor(world)`, never the global getters; prefer the `World` overload. Under `Parent`, a world file's `Where` replaces wholesale, never per leaf.
- Every runtime edit persists through `config/MobScalingOwnerWriter`; pages and commands never write owner files or mutate `MobScalingConfig`.
- A settings leaf nothing reads is deleted from codec, fold, page and lang together.

## Effects and damage

- Kept mod-side on purpose: difficulty and multipliers on the transient `ScaledMobComponent`, the incoming multiply in the pipeline (`MobScalingDamageFilter`: the engine's inbound lookup needs an exact type match), the folded `hpMult` (Stalwart's `FoldDeltas.Hp` included) on `HealthUtil`'s reconcile, Vampiric lifesteal in `MobScalingOnHitSystem`.
- The outgoing multiply (`outDmgMult`, affix `FoldDeltas.OutDamage` folded in) rides a native `OutgoingDamage` effect from zc's runtime effect grid, put on at roll by the effect reconcile (`event/OutgoingDamageEffect`: `Mmoscaling_OutDamage_All_<percent>`, keyed on the `Physical`, `Projectile` and `Elemental` roots); the engine applies it after armour.
- The rarity aura owns the body-tint channel; affix effects carry no tint, and a variant's aura is only a fallback. An aura is the tints and the pulse (`ModelVFXId`) alone, never `Particles`: the game's `Drop_*` particles are an item drop's beam (R1513, `AuraLookTest`).
- Speed effects author `HorizontalSpeedMultiplier` (NPCs) and `MovementEffects.SpeedMultiplier` (players) together.
- The `mmoscaling_hp` modifier persists with saved mobs: run `/mobscaling purge` before an uninstall (the console sweeps every loaded world).
