# pages/

- `MobScalingAdminPage.open` is the one way the page opens: `/mobscaling ui` and the owner menu's tile (`MobScalingOwnerMenu`, `/zigadmin`) both call it, and its constructor is private. A screen of settings that is only leaves over one owner file is an owner form (`Server/ZiggfreedCommon/OwnerForms/MmoMobScaling/`), never a tab here; Worlds and Lands are tabs because each edits a folder of files.
- The Lands tab is `LandsForm`: its rows come from the loaded lands and tiers, so a pack's land or tier needs no edit. Its note and its "Inherits" hints are pushed again (`refresh`) after anything that moves them.
- A new knob is a `FieldSpec` in the matching `buildXSpecs()` list plus label and hint keys in en-US, which the release's lang wave carries into the other eight locales (the MMO's `LangKeyParityTest` fails a gap under `-PlangGate`; `ScalingLangTest` checks each translation's placeholders); never a hand-written `.ui` row or a new `EventData` key.
- Never reopen the page; answer every event with a partial `sendUpdate`, except a typed value, which is only cached and gets no answer (its binding does not lock the client).
- Editors seed from the authored body (`authoredById`), never the `Parent`-merged view, or a save materializes inherited leaves.
- The page shows settings, never computed consequences: no preview panel and no per-field computed rows.
- Namespace every element id `#Mmoscaling*` (the client UI id namespace is flat across mods).
