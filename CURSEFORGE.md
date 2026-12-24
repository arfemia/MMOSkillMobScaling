# Ziggfreed's Mob Scaling

**Adds rare, tougher monsters to Hytale's open world.**

A plain hostile monster has 7.5% more health than the base game's and hits 7.5% harder, the same in every land. Some come as special ones: Rare, Epic or Legendary. The land you're in decides how often they come and which of the three you can meet. A special monster glows in its rarity's colour, hits harder, carries extra powers and rolls extra loot.

It needs [Ziggfreed's CommonLib](https://www.curseforge.com/hytale/mods/ziggfreeds-commonlib) 3.0.0 or newer, on a Hytale Update 8 (0.8.x) server. It won't load on Update 7. [MMO Skill Tree](https://www.curseforge.com/hytale/mods/mmo-skill-tree) is optional. With it, monsters of the later lands also have more health and hit harder.

[![Discord](https://img.shields.io/badge/Discord-Join%20Server-5865F2?style=for-the-badge&logo=discord&logoColor=white)](https://discord.gg/5NFdZsUxHZ) [![Ko-fi](https://img.shields.io/badge/Ko--fi-Support-FF5E5B?style=for-the-badge&logo=ko-fi&logoColor=white)](https://ko-fi.com/ziggfreed) [![Documentation](https://img.shields.io/badge/Docs-Read%20More-0ea5e9?style=for-the-badge)](https://mmo-skill-tree-docs.ziggfreed.com)

---

[![Host your own Hytale server with Kinetic Hosting](https://i.imgur.com/UHn3FzW.png)](https://billing.kinetichosting.com/aff.php?aff=1262)

---

## What you'll see

- Rare, Epic and Legendary mobs, each tougher than the last, plus Boss for the world's roaming bosses, like the Fire and Frost dragons, which every mod on your server treats as a boss. Rares come in every land. Epics start in the Howling Sands and the Whisperfrost Frontiers, and Legendaries come only in the Devastated Lands and in Tal'Kesi Refuge, the jungle a portal opens onto. A rarer mob has more health and rolls extra loot. With MMO Skill Tree, kill XP follows a mob's health, so a rarer one pays more.
- Affixes. A Rare carries one, an Epic two and a Legendary three. A mob can be Armored, Swift or Stalwart (nothing knocks it back). Only an Epic or a Legendary can be Vampiric (it heals when it hits you), and only a Legendary can be Freezing (its hits slow you). Some are warded against one kind of damage, like Fireward or Iceward, and with MMO Skill Tree four more wards turn up, Spellward and Lifeward among them. Horrific spiders are Venomous: their bite poisons you, and an Antidote clears it.
- Rallying mobs. Once it has a target, a Rallying mob lets out a war cry, and for a few seconds it and the monsters around it hit harder and move faster.
- Roaming bosses grow with the group fighting them: 20% more health for each extra player who has hurt one, up to 60%. A friend who joins late doesn't heal it. Plain and special monsters are the same however many of you there are.
- The zone card shows the name of the land you're in. With MMO Skill Tree, a word under it says how hard that land is: Gentle, Hard, Harsh or Deadly. It shows only where the game names a land, so not in portal worlds or most dungeons.
- Look at a mob and the Mob Inspector card shows its portrait, rarity, health and affixes, with a line on what to do about each affix.

Bosses from Hytale's own boss fights, such as the Feastmaster, are left alone. The fight sets their health.

In the Headless Horseman's graveyard from [Seasons of Orbis](https://www.curseforge.com/hytale/mods/seasons-of-orbis), the normal ride follows your server's own settings, and its special monsters are all Rares. On the hard ride the monsters around him start at 1.5 times the base game's health and 1.4 times its damage, and Epics turn up too. The Horseman takes your server's general health and damage setting on both rides, never the graveyard's numbers, and he has no rarity and no affix. The hard ride counts as the Whisperfrost Frontiers, so with MMO Skill Tree he and the monsters around him are tougher again.

## For Server Owners

- Scaling is on as soon as you install it, with the Default preset. Switch with `/mobscaling preset --presetName=Harsh` (or `Vanilla`, `Default`). Vanilla leaves plain monsters as the base game made them, except that with MMO Skill Tree the later lands still make theirs tougher.
- `/mobscaling ui` opens a settings page for how strong monsters are, special monsters, party size and the two cards, with an editor for each land and each world. A change to health, damage or special monsters counts from the next monster that spawns, and a change to the cards shows at once. Only the main on and off switch waits for a restart.
- Party size, on that page's Global and Worlds tabs, sets how much health a roaming boss gains for each extra player and the most players it counts, or switches the growth off.
- The Affixes screen, on CommonLib's `/zigadmin` menu, sets how often each affix turns up and which effect it uses, and tunes the war cries.
- `/mobscaling inspect` explains the place you stand in: its world file, its land, how strong monsters are there and how often special ones come. Look at a monster as you run it and it explains that one too.
- These commands need the `hytale:Admin` role, or OP when permissions are off.
- Your files are in `mods/MmoMobScaling/`, inside the folder your server runs from. The log prints the full path on every start: search it for `[MobScalingConfig] config:`.
- A file in `mods/MmoMobScaling/worlds/` turns scaling off in a world, or gives it its own health and damage, land, special monster chance and tiers. The folder's `README.txt` shows how. Kweebec Nightmare ships switched off, and the hard graveyard and four portal worlds (Tal'Kesi Refuge, Dragonspire Weald, Silent Henges and Windrider Valley) ship with files of their own.
- With MMO Skill Tree, `mods/MmoMobScaling/matches.json` tunes how much tougher the later lands get, or switches that off. You make the file yourself, and the server reads it when it starts. The [docs page](https://mmo-skill-tree-docs.ziggfreed.com/docs/mob-scaling/#match) shows what to write.
- Before you uninstall, run `/mobscaling purge` from the server console to strip scaling off every loaded world, then remove the jar.

## For Mod and Pack Authors

A content pack can add or replace rarities, affixes (war cries included), caster rosters, lands, world files and drop tables. A caster roster can name one of the game's own attack chains, which works on any server, or an MMO Skill Tree ability, which casts only where MMO Skill Tree is installed. The pack must list this mod in its `manifest.json`, or the mod's defaults load after your pack and replace everything in it:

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
- `>=1.1.0` is enough for a pack that only uses what 1.x had. A pack that uses anything new in 2.0.0, such as `Lands`, `Pace` or a tier's `Step`, needs `>=2.0.0`.

Every file the mod reads, and how to change its boss and excluded mob lists, is on the docs site: [Ziggfreed's Mob Scaling: Files and Packs](https://mmo-skill-tree-docs.ziggfreed.com/docs/mob-scaling/).

## Installation

1. Install Ziggfreed's CommonLib 3.0.0 or newer. Running MMO Skill Tree too? Use MMO Skill Tree 2.0.0 or newer.
2. Drop `MmoMobScaling-<version>.jar` into your server's `Mods/` folder.
3. Start the server.

In singleplayer, a world you already made needs one more click: switch the new jars on in that world's Mods tab. Hytale leaves a newly added mod off there, and a dedicated server switches it on itself.

## Links & Support

- Works with: [MMO Skill Tree](https://www.curseforge.com/hytale/mods/mmo-skill-tree)
- Patch notes for every version: [patch-notes/](https://github.com/arfemia/MMOSkillMobScaling/tree/main/patch-notes)
- Made by Ziggfreed, by [Wintergreen Solutions LLC](https://wintergreen-solutions.com)
