# RPG MCP — Setup Guide (topic: SETUP)

```text
session:STATE → session:CREATE
  campaign_setup:UPDATE (player_age, content_profile, optional import, experience, rules, continuation, adventure)
  optional: campaign_setup:IMPORT_OPTIONS → campaign_setup:IMPORT → campaign_setup:REDACT
  character_draft:CREATE → character_draft:GENERATE_ABILITIES → character_draft:UPDATE → character_draft:COMMIT
  campaign_setup:PARTY_DESIGN → campaign_setup:VALIDATE → campaign_setup:COMMIT
  ── context boundary: the setup conversation is disposable; open a fresh chat and call session:BOOTSTRAP ──
```

## Interview Rules

- Setup is an interview, not a form. Every setup response (`session:CREATE`, `campaign_setup:GET`,
  `campaign_setup:UPDATE`) and character-draft response (`character_draft:CREATE`, `character_draft:UPDATE`,
  `character_draft:CHOICES` with a draft) carries `decisions` in interview order.
- Ask **`decisions[0]` only** — one question per turn — listing **every** option numbered with its description,
  plus a custom answer where `allow_custom` is true; record the answer at the decision's `tool`, `action` and
  `path`; then read the list again. Never invent or prune options, and never batch questions.
- For nearly every creative question, **"surprise me"** is valid (store `SURPRISE_ME`).
- Ask the player's age early and pass it at `params.changes.player_age` — only the derived content cap is stored,
  never the age.
- For optional questions recorded by `campaign_setup:UPDATE`, send JSON `null` at the answer's path to accept its
  default; omitted fields remain unanswered. An empty `experience: {}` or `rules: {}` object accepts that
  section's remaining optional defaults without replacing explicit choices.
- Mention that the default experience is a **Baldur's Gate-style fantasy epic** (`fantasy_style: EPIC`), written
  for PEGI 18 (recommended for adult players); skipping or "surprise me" selects it.

## Importing Characters or a World (Optional)

- When earlier campaigns exist, `decisions` offers `import` (`NONE`, `CHARACTER`, `CHARACTERS`, `WORLD`). If starting
  completely fresh, record `changes: {"import": "NONE"}` (or `null`).
- Otherwise call `campaign_setup:IMPORT_OPTIONS` (optionally passing `params.source_campaign` to inspect characters,
  party members, locations, maps, factions, chronicles, events, and relationships in detail), confirm with the player
  which campaign and characters to bring over, and execute `campaign_setup:IMPORT` (`mode`, `source_campaign`, optional
  `characters`, `player_character`, `party_characters`, `player_controlled`, `options`).
- Imported characters keep their levels, classes, subclasses, spells, custom items, gear, money, biography, and wants
  without level-1 starting-equipment overwrite (unless `grant_starting_equipment: true` is requested via redaction).
- When `mode: WORLD` is chosen, the world's geography, vector `world_map` sheets, tactical maps/assets, inhabitants,
  factions, estate accounts, recurring `cash_flow` rules, relationships, and ledger/chronicle history carry over
  (and when `player_character` is an existing hero, their living open-party companions stay in the party by default
  unless `party_characters` or `options.include_party: false` overrides it), while unfinished beats, director seeds,
  and open quests from the old campaign are superseded — **you must author a brand-new epic adventure loop** in
  `adventure` (`opening_location` may reference an imported `location:N` or place name, and `start_time` may advance
  the calendar while automatically rebasing recurring cash flows). You can either keep an imported PC or create a
  brand-new PC via `character_draft:CREATE`.
- After importing, ask `import.redactions` (or apply immediately if the player already gave instructions):
  - **Sealing previous arcs into solved lore:** use `campaign_setup:REDACT` with `retire_themes` (list of retired
    plot/threat themes that must never come back), `resolved_lore` (summary of settled history), `add_chronicles` /
    `edit_chronicles` (sealing a solved `CHAPTER` or `SYNOPSIS`), `edit_quests` (`status: "COMPLETED"`), and
    `edit_world_events` (`status: "RESOLVED"`). Both `session:BOOTSTRAP` and `narrative:DIRECTOR_CONTEXT` surface
    `resolved_lore` and `retired_themes` across sessions so the retired arc stays lore only.
  - **Updating relationships, companions & intimate goals (`PEGI_18`):** use `campaign_setup:REDACT` with
    `edit_characters` (`close_wants`, `close_intimate_wants`, `clear_intimate_wants`, `remove_intimate_wants`,
    `intimacy: {wants: [...], likes: [...], household_terms: [...]}`, `biography`, `reset_level`, `money_cp`, etc.)
    and `edit_relationships` (`dimensions`, `summary`, `profile: {wants, terms, preferences, milestones}` — both
    between the PC and each companion and pairwise among companions).
  - Or record `changes: {"import": {"redactions_reviewed": true}}` when carry-over should stand as-is.
    Narrative/history/relationship redactions remain available during play.

## Character Creation Drafts

- Use `character_draft:CREATE` (`initial`, `player_controlled: true` for PC, `false` for authored companions).
- For rolled ability methods (`ROLL_4D6_DROP_LOWEST`), call `character_draft:GENERATE_ABILITIES` first so the
  server rolls openly and returns every die; then assign with `character_draft:UPDATE`.
- `character_draft:UPDATE` accepts `name`, `description`, `appearance`, `personality`, `backstory`, `goals`,
  `alignment`, `age`, `presentation`, `species`, `class`, `background`, `background_ability_scores`,
  `ability_scores`, `skills`, `species_skill`, `species_choice`, `origin_feat`, `feat_choices`,
  `background_tool`, `starting_equipment`, `background_equipment`, `cantrips`, `spells`.
- Validate with `character_draft:VALIDATE`, read the sheet back in prose, and lock it in with
  `character_draft:COMMIT`.

## Party Design, Adventure & World Map

- Record companion preferences with `campaign_setup:PARTY_DESIGN` (`params.preferences`, e.g.
  `{"authorship": "SURPRISE_ME"}` or `{"authorship": "COLLABORATIVE", "desired_roles": [...]}`).
- Author `adventure` via `campaign_setup:UPDATE` (`premise`, `background_truth` (GM_ONLY), `opening_location`,
  `immediate_goal`, optional `start_time`, `gm_notes`, and `world_map` as `{sheet, elements}` from the premise,
  opening settlements, key roads and geography). If `adventure.world_map` is omitted, commit reports `SHEET_NEEDED` —
  call `world_map:FACTS` and author the sheet via `world_map:SHEET` + `world_map:PUT` before play (see topic `MAPS`).
- **Starting region, hemisphere & biome scale:** When shaping the adventure's setting, pick a coherent hemisphere
  (`origin_latitude > 0` = northern, `< 0` = southern), climate band and primary biome (`GLACIER`, `TUNDRA`, `FOREST`,
  `HILLS`, `MOUNTAINS`, `STEPPE`, `SAVANNAH`, `DESERT`, `BADLANDS`, `JUNGLE`, `MARSH`, `ASHLAND`). On an Earth-sized
  world 1° of latitude is ~69 miles, so a typical 60–150 mile `COUNTRY` sheet spans only ~1–2° of latitude: give it
  **one primary climate zone plus plausible local transitions** (coast/fjords, elevation, mountain rain shadow, river
  marshes) rather than crowding contrasting latitude belts onto a single map tile; let broader biome shifts unfold
  across neighboring sheets or wider extents (unless setting magic explains an anomaly).
- Validate with `campaign_setup:VALIDATE`, read the compact review back to the player, then commit atomically
  with `campaign_setup:COMMIT`. Afterward suggest starting a fresh conversation so play starts with a clean context.
