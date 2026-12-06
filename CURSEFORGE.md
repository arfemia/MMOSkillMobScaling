# MMO Mob Scaling

**Adds rare, tougher monsters to Hytale's open world.**

Where you are sets how tough the monsters are. The deeper the zone and the farther you roam from spawn, the more health they have and the harder they hit. The players near you set how rare they are: a strong group meets rarer mobs, and a new player is never swamped. A rare mob glows in its rarity's colour, hits harder, carries extra powers and rolls extra loot.

It needs [Ziggfreed's CommonLib](https://www.curseforge.com/hytale/mods/ziggfreeds-commonlib) 3.0.0 or newer, on a Hytale Update 8 (0.8.x) server. It won't load on Update 7. [MMO Skill Tree](https://www.curseforge.com/hytale/mods/mmo-skill-tree) is optional. With it, your Power Level is how strong you count. Without it, your gear is.

[![Discord](https://img.shields.io/badge/Discord-Join%20Server-5865F2?style=for-the-badge&logo=discord&logoColor=white)](https://discord.gg/5NFdZsUxHZ) [![Ko-fi](https://img.shields.io/badge/Ko--fi-Support-FF5E5B?style=for-the-badge&logo=ko-fi&logoColor=white)](https://ko-fi.com/ziggfreed) [![Documentation](https://img.shields.io/badge/Docs-Read%20More-0ea5e9?style=for-the-badge)](https://mmo-skill-tree-docs.ziggfreed.com)

---

[![Host your own Hytale server with Kinetic Hosting](https://i.imgur.com/UHn3FzW.png)](https://billing.kinetichosting.com/aff.php?aff=1262)

---

## What you'll see

- Rare, Epic and Legendary mobs, each tougher than the last, plus Boss for the world's roaming bosses, like the Fire and Frost dragons, which every mod on your server treats as a boss. A rarer mob has more health and rolls extra loot. With MMO Skill Tree, kill XP follows a monster's health, so a rarer mob pays more.
- Affixes. A rare mob can be Armored, Swift, Stalwart (hard to knock back, with extra health), Vampiric (it heals when it hits you) or Freezing (its hits slow you). It can be warded against one damage type, like Fireward, Spellward or Lifeward. Horrific spiders can be Venomous.
- Rallying mobs. Once it has a target, a Rallying mob lets out a war cry, and for a few seconds it and the monsters around it hit harder and move faster.
- Bring friends and a mob grows to match. The first time it locks on to one of you, it counts the players within 40 blocks and takes more health for each, up to four.
- The Zone Difficulty card shows how dangerous the area is for you, from Trivial to Deadly. It names the zone and its difficulty, and says how much rarer your group's power makes the mobs.
- Look at a mob and the Mob Inspector card shows its portrait, rarity, health and affixes, with a line on what each affix does and the rarity roll the players near it gave it.

Bosses from Hytale's own boss fights, such as the Feastmaster, are left alone. The fight sets their health.

In the Headless Horseman's graveyard from [Seasons of Orbis](https://www.curseforge.com/hytale/mods/seasons-of-orbis), scaled mobs keep to the bottom of the graveyard's band, level 1, or 15 on the hard ride, and a strong group meets rarer ones there. The Horseman fights as the pack made him. [TO CONFIRM]

## For Server Owners

- Scaling is on as soon as you install it, with the balanced preset. Switch with `/mobscaling preset --presetName=Hardcore` (or `Default`, `Casual`, `Playtest`).
- `/mobscaling ui` opens a settings page with every option, a live preview of how tough a skeleton gets and what a strong group changes, and editors for each world and each zone. Changes save and apply at once.
- Group share of health and damage, on that page's Global and Worlds tabs, ships at 0, so the players near a mob change only how rare it is. Raise it toward 1 and a strong group meets tougher mobs too.
- Party size, on the Global tab, sets how much health a mob gains for each player near it, or switches it off.
- The War cries screen, on CommonLib's `/zigadmin` menu, tunes each war-cry affix's odds and its cry.
- `/mobscaling inspect` reports the difficulty where you stand and what the group near you adds to the rarity roll.
- These commands need the `hytale:Admin` role, or OP when permissions are off.
- Your files are in `mods/MmoMobScaling/`, inside the folder your server runs from. The log prints the full path on every start: search it for `[MobScalingConfig] config:`.
- A file in `mods/MmoMobScaling/worlds/` turns scaling off in a world or gives it its own difficulty. The folder's `README.txt` shows how. Kweebec Nightmare and the Dungeon of Fear worlds come tuned.
- Before you uninstall, run `/mobscaling purge` from the server console to strip scaling off every loaded world, then remove the jar.

## For Mod and Pack Authors

A content pack can add or replace rarities, affixes (war cries included), caster rosters, zone floors, world files and drop tables. A caster roster can name one of the game's own attack chains, which works on any server, or an MMO Skill Tree ability, which casts only where MMO Skill Tree is installed. The pack must list this mod in its `manifest.json`, or the mod's defaults load after your pack and replace everything in it:

```json
{
  "Group": "YourName",
  "Name": "YourPack",
  "Version": "1.0.0",
  "ServerVersion": ">=0.8.0-pre.0 <0.9.0",
  "IncludesAssetPack": true,
  "Dependencies": { "Ziggfreed:MmoMobScaling": ">=1.1.0" }
}
```

- The id is exactly `Ziggfreed:MmoMobScaling`, capitals included. A misspelt id stops the server loading any assets, and the log shows `Missing default DamageCause assets`. Scroll up from it to `Missing required dependencies` to find the pack.
- `manifest.json` sits at the root of the zip, with no folder around it, or the pack is skipped.
- On every start the mod logs any pack it is overriding, with the line to add, and any rarity or affix that names an effect or drop list that doesn't exist.

Every file the mod reads, and how to change its boss and excluded mob lists, is on the docs site: [MMO Mob Scaling: Files and Packs](https://mmo-skill-tree-docs.ziggfreed.com/docs/mob-scaling/).

## Installation

1. Install Ziggfreed's CommonLib 3.0.0 or newer. Running MMO Skill Tree too? Use MMO Skill Tree 2.0.0 or newer.
2. Drop `MmoMobScaling-<version>.jar` into your server's `Mods/` folder.
3. Start the server.

## Links & Support

- Companion mod: [MMO Skill Tree](https://www.curseforge.com/hytale/mods/mmo-skill-tree)
- Patch notes for every version: [patch-notes/](https://github.com/arfemia/MMOSkillMobScaling/tree/main/patch-notes)
- Made by Ziggfreed, by [Wintergreen Solutions LLC](https://wintergreen-solutions.com)
