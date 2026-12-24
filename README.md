# Ziggfreed's Mob Scaling

**[Download on CurseForge](https://www.curseforge.com/hytale/mods/mmo-mob-scaling)**

Ziggfreed's Mob Scaling adds Rare, Epic and Legendary monsters to Hytale's open world and lets a
server owner set how tough every hostile monster is. The land you are in decides how often special
monsters come and which tiers. It runs on Ziggfreed's CommonLib alone, and
[MMO Skill Tree](https://www.curseforge.com/hytale/mods/mmo-skill-tree) is optional beside it.

## Status

**2.0.0 runs on Hytale Update 8 (0.8.x).** Pace, two numbers, sets the health and damage of every
hostile monster. A file per land sets how often special monsters come and how the tiers share them,
and a world file can switch scaling off in a world or give it a Pace, a land, a chance, tiers and
spawn pools of its own. The tiers are Rare, Epic and Legendary, plus a Boss tier forced on roaming
bosses. Fifteen affixes ship, four of them only with MMO Skill Tree. Each monster's roll is fixed by
its UUID, and special ones drop extra loot from native drop lists. The `/mobscaling` commands and the
`/mobscaling ui` page change settings live, and players get two HUD cards: the zone card and the mob
inspector.

A boss that an encounter script raises is left to CommonLib's boss framework unless his fight opts
in, as the Headless Horseman's does in Seasons of Orbis. He then takes the server's own Pace, with no
tier and no affix. Everything is data, so any of it can be retuned. User guide:
[CURSEFORGE.md](CURSEFORGE.md).

## Install

Drop the built jar in your server's `Mods/` folder alongside its one dependency, on a Hytale
Update 8 (0.8.x) server, not Update 7. It is loaded before this mod:

- **Ziggfreed's CommonLib** - the shared library this mod is built on. It says which boss belongs to
  a fight, which world a file applies to and what MMO Skill Tree's talent trees can grant, and it
  draws the settings page.

An existing singleplayer world leaves a newly added mod off until you tick it in the world's Mods tab; a
dedicated server turns it on by itself.

MMO Skill Tree is optional. With it installed, kill XP follows a monster's health, caster rosters can
cast its abilities, monsters of the later lands have more health and hit harder, and four more wards
turn up.

## Configuration

Config files are generated on first start under `mods/MmoMobScaling/`, **relative to the folder the
server runs from** (its working directory), not next to the jar. The absolute paths are logged on every
start (search the log for `[MobScalingConfig] config:`).

- `mob-scaling.json` - your overrides, empty by default; anything you do not set inherits the default.
- `_reference/defaults-mob-scaling.json` - the full default settings, rewritten every start. Read-only
  reference to copy keys from; editing it has no effect.
- `worlds/` - one file per world rule, with a `README.txt` describing the format.
- `lands/` - one file per land you want to change, named after the land (`Howling_Sands.json`),
  holding `SpecialChance`, `Tiers` or both. A key you leave out keeps the shipped value, a `Tiers`
  you write replaces the shipped one whole, and a `README.txt` there describes the format.
- `casters/` - one file per caster roster you switch on, switch off or add (a file named after a
  shipped roster with just `"Enabled": true` in it is enough), with a `README.txt` describing the format.
  The shipped example needs MMO Skill Tree; without that mod it is not there and your file for it
  does nothing.

These are not there until something writes them:

- `affixes.json`, `rarities.json`, `variants.json` and `casters.json` - written by the screens on
  `/zigadmin`: Affixes, Rarities and Rarity Loot, Variants and Variant Loot, Casters and Caster
  Abilities.
- `matches.json` - by hand only. With MMO Skill Tree it tunes how much tougher the later lands get,
  or switches that off. Without that mod it does nothing.

## Extension packs

A content pack that authors `Server/MmoMobScaling/**` (or one of the `Server/NPC/Groups/Mmoscaling_*.json`
tagsets) **must** declare `"Ziggfreed:MmoMobScaling"` in its `manifest.json` `Dependencies`, or the mod's
own defaults load after it and silently overwrite every override. The id is case-sensitive, and a
misspelled one aborts the server's entire asset load. The mod audits the loaded packs at start and logs
exactly which line to add. Full authoring notes and troubleshooting: [Ziggfreed's Mob Scaling: Files and Packs](https://mmo-skill-tree-docs.ziggfreed.com/docs/mob-scaling/) on the docs site.

## Version story

This mod is compiled against the LOCAL ZiggfreedCommon dev jar the family builds: the pin in
`gradle.properties` follows that sibling's own version in lockstep. Its manifest's RUNTIME floor is the
oldest version it really needs and moves up only when it starts using newer API, so a sibling's release
alone never forces a release of this mod. The jar is loaded before this mod and referenced
`compileOnly`, never bundled. MMO Skill Tree is neither compiled against nor named in the manifest: the
two meet only through CommonLib's seams. See the comment blocks in `gradle.properties` and `build.gradle`.

## Build

Gradle runs via PowerShell (Java 25). Self-contained `build.ps1` builds + installs:

```powershell
cd 'D:\dev\business\hytale-dev\mmo-family\mmo-mob-scaling'; .\build.ps1
.\build.ps1 -Install:$false     # build only
.\build.ps1 -ModsDir <path>     # explicit install target (else $env:HYTALE_MODS_DIR)
```

`.\gradlew.bat build` works too. The Hytale server jar and the ZiggfreedCommon jar are both
referenced `compileOnly` and NEVER bundled (bundling would double-load engine-touching classes
under two classloaders).
