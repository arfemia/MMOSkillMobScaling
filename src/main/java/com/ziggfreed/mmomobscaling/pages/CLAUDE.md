# pages/

- `MobScalingAdminPage.open` is the one way the page opens: `/mobscaling ui` and the owner menu's tile (`MobScalingOwnerMenu`, `/zigadmin`) both call it, and its constructor is private. A screen of settings that is only leaves over an owner file is an owner form (`Server/ZiggfreedCommon/OwnerForms/MmoMobScaling/`), never a tab here.
- A new knob is a `FieldSpec` in the matching `buildXSpecs()` list plus label and hint keys in en-US, which the release's lang wave carries into the other eight locales (the MMO's `LangKeyParityTest` fails a gap under `-PlangGate`; `ScalingLangTest` checks each translation's placeholders); never a hand-written `.ui` row or a new `EventData` key.
- Never reopen the page; answer every event with a partial `sendUpdate`, except a typed value, which is only cached and gets no answer (its binding does not lock the client).
- Editors seed from the authored body (`authoredById`), never the `Parent`-merged view, or a save materializes inherited leaves.
- The page shows settings, never computed consequences: no preview panel and no per-field computed rows.
- Namespace every element id `#Mmoscaling*` (the client UI id namespace is flat across mods).
- The Global tab's first-land chance (`RaritySpawnChance`) stays `TEXT`: a blank there means no settings file writes it, and a blank `CHANCE` fails the Global save. A save that writes 0 writes `Specials` beside it, so the 0 is the first land's alone. Do not generalize blank-is-inherit to the rest of the Global tab.
