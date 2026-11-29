# RPG MCP — Maps & World Building Guide (topic: MAPS)

Travel uses the saved location graph and geographic shapes (`LIVE` `world_map` sheets answer first); every new
combat uses a local tactical grid. Show and narrate only **`PLAYER`** views — GM authoring, challenges, concealed
traps, patrols and `GM_ONLY` landmarks stay private.

## World, Country & Local Maps (`world_map` & `render_map`)

Author country, regional, local, settlement and site maps as declarative vector sheets via `world_map` (do not use
`map_preparation` for `REGION` maps).

### 9-Pass Authoring Workflow

1. **Learn the schema (`world_map:SCHEMA`):** Call once without `kind` for the overview, or pass `kind` for exact
   fields, defaults and example JSON.
2. **Gather established facts (`world_map:FACTS` + `chronicle:FIND`):** Call `world_map:FACTS {location}` on the
   region before drawing; it returns descendants, connections, recorded `location_fact`s, fixed dimensions from saved
   tactical maps, existing sheets and gaps. Search the chronicle for spoken geography (`north of`, `river`, `road`,
   `gate`) so established facts are never contradicted.
3. **Create the sheet (`world_map:SHEET`):** Supply `location_ref`, `scale` (`COUNTRY|LOCAL|SETTLEMENT|SITE`),
   `unit` (`MILE|YARD|FOOT|KM|METER`), `origin` (`location:N` or name), `extent: {west, east, south, north}`,
   `title: {text, subtitle?, position?: AUTO|TOP_LEFT|TOP_RIGHT|...}`, `compass`, `scale_bar`, `status: DRAFT`.
   East is +X, north is +Y, centered on `origin` at `[0, 0]`.
4. **Coastlines & islands (`COAST`, `ISLAND`):** Author `COAST` with `land_has` (a place key or `[x, y]` on land)
   and sculpted control points — give real coasts character by shaping headlands, peninsulas and sheltered bays
   (*vikar*) directly in the `path` points (the renderer adds subtle micro-coves and sea-clipped waterlines).
5. **Cover & relief (`FOREST`, `JUNGLE`, `SAVANNAH`, `STEPPE`, `MARSH`, `MOOR`, `HEATH`, `FARMLAND`, `SALT_FLAT`,
   `DESERT`, `BADLANDS`, `ASHLAND`, `TUNDRA`, `GLACIER`, `HILLS`, `MOUNTAINS`, `RIDGE`, `CLIFF`):** Draw `outline`
   polygons or `blob: {center, size, rotate?}`. `FOREST` (auto snow-dusted over `TUNDRA`/`GLACIER`) and `JUNGLE`
   (layered tropical canopy & palms) clear a glade around visible landmarks inside them while `GM_ONLY` secrets carve no
   spoiler clearing in `PLAYER` renders.
6. **Places & landmarks (`CITY`, `TOWN`, `VILLAGE`, `HAMLET`, `MANOR`, `INN`, `LANDMARK`, `RUIN`, `BARROW`, `STONE`,
   `QUARRY`, etc.):** Bind `location_ref` for campaign locations, set `population`, `rank` (`1`–`5`), `origin`
   (`ESTABLISHED|ASSUMED|INVENTED`), `sources`, `facts` (`on`, `upstream_of`, `downstream_of`, `side_of`,
   `bearing_from`, `within`, `coastal`, `same_as`), and `visibility` (`PARTY_KNOWN|GM_ONLY`). Use `icon` on
   `LANDMARK` (or kind defaults) for classic motifs: `ALTAR`, `OBELISK`, `RUIN`, `TOWER`, `CAVE`, `SHRINE`,
   `STANDING_STONES`, `BARROW`, `KEEP`, `ABBEY`, `LIGHTHOUSE`, `SHIPWRECK`, `PORTAL`, `CAMP`, `STATUE`, `CRATER`,
   `INN`, `VOLCANO`, `OASIS`, `MINE`, `PORT`.
7. **Watercourses, roads, borders & crossings (`RIVER`, `STREAM`, `LAKE`, `ROAD`, `TRACK`, `SEA_LANE`, `BORDER`,
   `BRIDGE`, `FORD`, `FERRY`, `PASS`):** Roads and tracks use `via: ["place-key", [x, y], "other-key"]` so endpoints
   stay locked to places and shared stretches draw cleanly once (at settlement/site scale, `via` also accepts `GATE`,
   `BUILDING`, `SQUARE`, `PIER`, `DOCK`, `FOUNTAIN`, `MONUMENT` and `SHIP` keys). Place a `BRIDGE`, `FORD` or `FERRY`
   wherever a road crosses a `RIVER` or `LAKE` (`crosses` auto-infers the nearest watercourse or ridge when omitted; an
   `ISLAND` placed inside a `LAKE` cuts out dry land with inward lake waterlines). Use
   `BORDER` (`path` or `outline`, optional `color`: `PLUM|CRIMSON|INDIGO|AMBER|EMERALD`) for political frontiers.
8. **Check & visually inspect (`world_map:CHECK` & `render_map`):** Resolve `WARN` findings (or silence deliberate
   exceptions via `accept`). Render `sheet:N` via `render_map` (`options`: `format: PNG|SVG|BOTH`, `window`, `as_of`,
   `width_px <= 2048`, `text_mode: OUTLINES|LIVE_TEXT`, `inline_svg`; `include_image: false` for text/SVG only).
   Text-only clients can also query `world_map:DESCRIBE {sheet, window?, along?, audience?}`. Live default SVGs are
   readable at MCP resource `rpg://campaigns/{campaign}/sheets/{sheet}/{audience}.svg`.
9. **Publish (`world_map:SHEET {sheet, status: "LIVE"}`):** Promoting a sheet to `LIVE` connects its roads, places
   and roadside terrain directly into travel and roadside encounters.
10. **Expand neighboring world tiles & render stitched overviews:** To expand a world map with neighboring regional
    tiles, call `world_map:SHEET` with `adjacent_to: {sheet: "sheet:N", side: "NORTH|SOUTH|EAST|WEST"}` (inherits
    `scale`, `unit` and `extent` dimensions automatically, creates a sibling `REGION` location when needed, and returns
    `edge_handoffs` with the exact `[x, y]` border coordinates of rivers, coastlines, roads and biomes in the new tile's
    local frame; `world_map:CHECK` verifies `SEAM_UNMATCHED` continuity). Call `render_map(campaign, "world")` (or pass
    `options: {overview: true, sheets?: [...], show_tile_grid?: true}` on any `COUNTRY` sheet, and `world_map:DESCRIBE
    {sheet: "world"}` for prose) to render a stitched multi-tile World Overview with continuous coastlines/rivers/roads
    and parchment *Uncharted Lands* for unmapped quadrants. When zooming in to build a `SETTLEMENT` or `SITE` plan,
    `world_map:FACTS {location}` includes `parent_world_context` (population targets, sea bearings, and incoming road/
    river approach octants from the parent regional map).

### Cartographic Craft (Biomes, Hydrology & Regions)

Use these principles as default guidance for believable worlds (break them deliberately only when setting magic or
cataclysm explains the anomaly):

- **Climate bands, scale realism & rain shadows:** Respect hemisphere (`origin_latitude > 0` = northern hemisphere,
  mirroring north/south in the southern hemisphere) and follow a natural pole-to-equator progression (`GLACIER` →
  `TUNDRA` → boreal `FOREST` → temperate `FOREST`/`HILLS`/`STEPPE` → arid `DESERT`/`BADLANDS` → `SAVANNAH` → equatorial
  `JUNGLE`, plus volcanic/blighted `ASHLAND`). Match biome variety to map scale: 1° of latitude is ~69 miles on an
  Earth-sized world, so a typical 60–150 mile `COUNTRY` sheet spans only ~1–2° of latitude and should showcase **one
  primary climate zone plus plausible local transitions** (coast, elevation, rain shadow, river delta) rather than
  cramming multiple contrasting latitude zones onto one map tile — save full climate progressions for neighboring sheets
  or continental extents. Lay regional climate belts touching the sheet edge so they bleed cleanly under the frame.
- **Hydrology flows downhill:** Start `RIVER`s and `STREAM`s in `MOUNTAINS`, `GLACIER`s or `HILLS`, join tributaries
  downstream, and terminate every `RIVER` in the sea, a `LAKE`, another river or the sheet edge. Place `MARSH` in low
  river valleys, deltas or behind coastal dunes; place `SALT_FLAT` in arid basins.
- **Settlements & travel logic:** Anchor major `CITY`/`TOWN` settlements at sheltered bays (*vikar*), river mouths,
  river crossings (`BRIDGE`/`FORD`), fertile `FARMLAND` valleys, `OASIS` springs or `MINE` approaches. Space coaching
  `INN`s or waystations along multi-day `ROAD`s (roughly a day's ride apart) and route `TRACK`s to rural sites and
  ruins.
- **Natural political borders & regions:** Let `BORDER` lines follow rivers, mountain crests, watersheds or marches
  rather than ruler-straight lines. Use `REGION` (`water: true` over seas/gulfs) sparingly for broad named lands and
  leave open breathing room so labels stay crisp and legible.

### Settlement & Site Plans (`SETTLEMENT` & `SITE`)

- **Scale & units:** Use `scale: SETTLEMENT` (`unit: YARD` or `FOOT`) for walled towns, ports and villages (procedural
  housing — mixed pitched, L-wing, courtyard and flat-terrace roofs plus backlot gardens — fills street blocks
  automatically), and `scale: SITE` (`unit: FOOT`) for manors, keeps, abbeys or steadings where every building is
  authored explicitly.
- **Architectural fabric & living spaces:** Author `WALL` (`outline`, optional `towers: true`, `material`: `STONE|TIMBER`),
  `GATE` (`wall`, `at`), `DISTRICT` (`outline`, `density: HIGH|MEDIUM|LOW`, optional `roof` palette e.g. `SLATE`/`TILE`,
  `gardens?: bool`), `STREET` (`via`, `rank: 1..3`, `width?`), `SQUARE` (`outline`, `surface: COBBLE|PAVED|GRAVEL|EARTH`,
  optional `market_stalls`, `fountain`), `PRECINCT`, `ORCHARD`, `GARDEN` (formal paths, central pond & trees), `CEMETERY`
  (headstone rows & cypresses, optional `walled: true`), `YARD`, `GREEN`, `FIELD`, `FOUNTAIN`/`MONUMENT` (`at`, `scale?`),
  waterfront `PIER`/`DOCK` (`rect`/`outline`, auto-berths varied ships & dockside cargo unless `ships: false`), and
  explicit `SHIP` (`at`, `vessel: CARRACK|GALLEY|SLOOP|BARGE`, `rotate?`, `length?`). For rivers at town/site scale,
  specify `width` in sheet units; use `density: LOW` on `FOREST` copses for scattered parkland trees.
- **Quick-drop landmark buildings (`at` + `use` templates) & relative scale:** Author `BUILDING` with `use`
  (`HALL|HOUSE|COT|CHURCH|CHAPEL|CATHEDRAL|TEMPLE|SHRINE|COURT|PALACE|GUILDHALL|MARKET_HALL|THEATER|ARENA|BARN|STABLE|
  KITCHEN|GATEHOUSE|TOWER|LIGHTHOUSE|KEEP|BARRACKS|MANOR|SCHOOL|INN|TAVERN|MILL|WAREHOUSE|OTHER`), optional `plan`
  (`AUTO|RECT|CRUCIFORM|ROTUNDA|OCTAGON|QUADRANGLE|BASTION_KEEP|AMPHITHEATER|ARENA|L_WING|U_WING|H_WING|ROUND_TOWER|
  WINDMILL|TWIN_GABLE`), `roof` (`SLATE|TILE|THATCH|LEAD|SHINGLE|STONE|COPPER|GOLD`), optional `roof_style`
  (`GABLED|HIPPED|DOMED|COURTYARD|CRENELLATED|TIERED|FLAT`), and either an explicit footprint (`rect`, multi-wing
  `parts`, `outline`) or a single point **`at: [x, y]`** (plus optional `rotate`, `scale: 0.45..2.5`). Using `at`
  auto-expands each `use` into its signature multi-wing/shaped canonical plan at realistic world-foot scale (e.g.
  cruciform `CHURCH`/`CATHEDRAL` with apse & cupola, circular domed `TEMPLE` rotunda, octagonal `SHRINE`, courtyard
  `COURT`/`PALACE`, 4-bastion `KEEP`, L-wing `GUILDHALL`, U-wing coaching `INN`, H-wing `MANOR`, semicircular `THEATER`,
  oval `ARENA`, round `TOWER`/`LIGHTHOUSE`, 4-sail `MILL` windmill, twin-gable `WAREHOUSE`). Roof shingle ribs, dormers,
  market crates, and ship deck detail appear automatically as you zoom in (`window`) without shifting any house.
- **Connect gates, docks & landmarks to traffic:** Every `GATE` must join an interior `STREET` (or square/precinct) to
  an exterior `ROAD`, `TRACK`, or waterfront quay, and every `DOCK`/`PIER` complex needs a `STREET`, `ROAD`, or paved
  quay apron running right onto its landward edge for wagons and harbour freight. Link exterior landmarks (mills,
  amphitheaters, slipways) back to the main roads via `TRACK`s and front civic buildings onto streets or squares.
- **Numbered key legends & population dials:** Set `style: {label_mode: "NUMBERED_KEY"}` on dense towns or citadels to
  place circled numeral badges (`1..24`, automatically avoiding domes/courtyards and marginal ornaments) with a parchment
  `KEY` legend. Supplying `population` (and optional `dials`) derives households, buildings and built-up acreage (tagged
  `HOUSE_DEFAULT` or `CUSTOM_DIALS`), checked by `world_map:CHECK` alongside `SIZE_MISMATCH`, `ENTRANCE_NOT_FACING`,
  `SIZE_CONTRADICTED`, `BUILDING_OVERLAP`, `STREET_THROUGH_WALL`, `SURFACE_UNSTATED`, `EMPTY_OPEN_SPACE`,
  `REGULAR_WALL`, `BUILDING_SCALE`, `DOCK_UNCONNECTED`, and `GATE_UNCONNECTED`.

### Living Documents & Temporal Rendering

- **Lifecycle statuses & dates:** Sheets remain editable in both `DRAFT` and `LIVE`. Track construction, damage and
  demolition with `status` (`PLANNED` → `FOOTINGS` → `BUILDING` → `STANDING` → `DAMAGED` → `RUINED` → `GONE`), `since` /
  `until` / `due` (`184`, `"Day 184"`, `"Day 184, 08:00"`, or diegetic `due` / `due_label` such as `"Martinmas"`), and
  lineage (`replaces`, `extends`). Changing `status` or `population` via `PUT` closes the prior interval in
  `world_element_history` and opens the new one at `since` or the current campaign clock day (completing work clears its
  prior `due`).
- **Temporal renders (`as_of`) & diffs (`changed_since`):** Shapes are not dated; to add a wing or replace a demolished
  structure, add a new element with `extends` or `replaces` and mark the demolished one `status: GONE` (use `REMOVE` only
  for drafting corrections — `REMOVE` erases history and stays absent from `changed_since`, whereas `GONE` remains in
  history). `render_map(sheet:N, options: {as_of: "Day 200"})` projects each element's status and population on that day
  (`PLANNED`/`GONE` omitted, `FOOTINGS` dashed, `BUILDING` scaffolded, `RUINED` broken, auto-dated subtitle when unset).
  Call `world_map:GET {sheet, changed_since: "Day 150"}` to inspect added, altered or `GONE` elements with their history,
  or `world_map:FACTS {location, section: "PLANNED_WORK"}` for active/overdue builds.
- **Lifecycle checks:** `world_map:CHECK` reports `OVERDUE_WORK` (`WARN`, when the campaign clock passes `due_day`),
  `BUILT_ON_OCCUPIED` (`WARN`, replacing or siting planned/in-progress buildings on non-`GONE` footprints),
  `UNDATED_CHANGE` (`NOTE`, transient/lineage changes missing `since`), and `DRAWING_STALE` (`NOTE`, population fact
  drift, destroyed/blocked campaign connections, or child sheets updated on a later day).

### Narrator Guidance

- **Player truth only:** Narrate from `PLAYER` renders and `DESCRIBE(audience: PLAYER)`. Keep `GM_ONLY` landmarks,
  coordinates and raw sheet keys out of narration; describe geography diegetically (bearings, landmarks, half a day's
  ride, bends of the river).
- **Treat `ASSUMED`/`INVENTED` fill lightly:** Background woods, downs and unnamed streams exist for visual richness
  and travel texture; promote them to named `ESTABLISHED` facts only once play confirms them.
- **Adventure setup & legacy sheets:** `adventure.world_map` during setup accepts `{sheet, elements}`. Existing
  legacy `REGION` maps/drafts convert idempotently on bootstrap resume or via `world_map:SHEET {from_legacy: "map:N" |
  "preparation:N"}` without changing clock, positions or party knowledge.

## Staged Tactical Authoring (`map_preparation`)

1. Use `map_preparation` for tactical **`DUNGEON`** and **`SCENE`** maps (world/region sheets use `world_map`):
   `BEGIN` (`kind: DUNGEON|SCENE`, `proposal`), revise keyed batches with `REVISE` (`expected_revision?`, `changes`),
   check readiness with `VALIDATE`, and publish with `PUBLISH`.
2. For dungeons, first accept a semantic blueprint (`proposal.stage: BLUEPRINT`: room counts, levels, altar/secret
   entry/boss/treasure commitments), then realize coherent playable geometry near approach. `generate_layout: true`
   is an optional fitting helper, not a mandatory creative template. Accepted commitments and later damage/looting
   survive realization and fresh conversations. Drafts are never live loot or opponents.
3. **Geometry & lighting:** Default new corridors to 10 ft clear walkable width (5 ft passages and wider halls are
   explicit choices; doorway width is independent so a 5 ft doorway can choke a 10 ft corridor). Keep the 5 ft
   placement lattice and existing saved geometry intact. Author `footprint_ft` explicitly for larger preplaced
   creatures (10 Large, 15 Huge, 20 Gargantuan; default 5 ft). Dungeons default to `DARK`; author `BRIGHT` or `DIM`
   explicitly when lit (descriptions of torches/windows alone do not create mechanical light).
4. **Challenges, traps & balance:** Preparation fills missing lock/discovery/disarm `challenges` with editable DC 15
   guidance; override each feature's `difficulty` and check approach to suit the site (`force_open` is separate).
   Declared `TRAP` objects are concealed until adjudicated discovery — author `known_hazard: true` for apparent
   hazards or reveal with `map_play:UPDATE_OBJECT` (`concealed: false`) after a `roll_check:CHECK`. An authored
   secret entrance owns its discovery check. Structural readiness does not certify balance: review bosses, defenses,
   finite patrols, keys and keyed treasure before publishing; resolve item/creature definitions first.
5. **Final graphics & mood pass (before publishing a SCENE or DUNGEON):** Make a dedicated visual dressing pass so
   the map feels alive and atmospheric rather than bare boxes:
   - Assign fitting room `material` values — woods (`WOOD`, `OAK`, `MAHOGANY`, `WALNUT`, `DARK_WOOD`, `SPRUCE`, `PINE`,
     `WEATHERED_WOOD`, `EBONY`), stones (`STONE`, `ROUGH_STONE`, `DAMP_STONE`, `COBBLESTONE`, `DECORATIVE_TILE`,
     `MARBLE`, `GRANITE`, `SANDSTONE`, `BASALT`, `OBSIDIAN`), interiors (`CARPET`), or overland biomes matching the
     local `world_map` (`EARTH`, `MUD`, `SAND`, `GRASS`, `FOREST`, `JUNGLE`, `SAVANNAH`, `STEPPE`, `MARSH`, `MOOR`,
     `HEATH`, `DESERT`, `BADLANDS`, `ASHLAND`, `TUNDRA`, `GLACIER`, `WATER`, `ICE`, `SNOW`).
   - Assign recognizable `prop` names from `rpg://maps/catalog` to blocking/cover `objects` (`bar_counter`,
     `table_rect` with `seating: 'benches'|'chairs'` or `seats: N`, `table_round` with `seats: N`, `hearth`, `bed`,
     `desk`, `wardrobe`, `washstand`, `stage`, `stairs_spiral`, `pillar_round`, `pillar_square`, `chest`, `altar`,
     `boulder`, `wagon`, `tent`, `well`, `trough`, `stable_stall`, `hay_bale`, `woodpile`, `rowboat`) and add
     non-blocking `decor` (`rug`, `carpet_runner`, `chair`, `stool`, `bookshelf`, `barrel`, `crate`, `chandelier`,
     `window`, `trapdoor`, `brazier`, `torch_sconce`, `lantern`, `tree`, `pine_tree`, `bush`, `rubble`, `puddle`,
     `cracks`, `scorch_mark`, `bloodstain`, `banner`, `campfire`) plus mood `lights` (`{key, position_ft, level,
     preset|color, radius_ft, intensity}`).
   - Combine orthogonal surface **`finish`** (e.g. `OAK`, `MAHOGANY`, `SPRUCE`, `WALNUT`, `MARBLE`, `OBSIDIAN`,
     `SANDSTONE`) with prop **`variant`** (`RUSTIC`, `ORNATE`, `FEAST`, `STUDY`, `BROKEN`, `COOKING`, `FORGE`, `COT`,
     `SINGLE`, `DOUBLE`, `CANOPY`, `WOVEN`, `FUR`, `TATTERED`, `FULL`, `SPARSE`, `SCROLLS`, `APOTHECARY`, `CUSHIONED`,
     `THRONE`, `WOODEN`, `STRONGBOX`, `ARCANE`, `BLOOD`, `SHATTERED`, `OAK`, `AUTUMN`, `SNOWY`, `WILLOW`, `PALM`,
     `DEAD`, `RIDGE`, `PAVILION`, `LEAN_TO`, `OPEN`, `COVERED`) and `tint` to match the venue's wealth and biome.
   - Call `render_map` on `preparation:N` with `audience: GM` (supports `format: PNG|SVG|BOTH`) to inspect and refine
     the draft before publishing.
   - Outside combat, `map_play:CORRECT_GEOMETRY` can also patch `decor`, `lights` and room `material` on an existing
     or incidental board.

### Interior & Site Layout Craft (Inns, Shops, Manors & Encounters)

Use realistic architectural plans and let the built-in layout helpers do coordinate/rotation math for you (query
`rpg://maps/catalog` `building_grammars`, `furnish_kits` and `placement_helpers`):

- **Declarative placement & room kits (work on your behalf during `BEGIN`/`REVISE`):**
  - *Room `furnish` kits:* Set `furnish` on any room (`INN_TAPROOM`, `INN_KITCHEN`, `INN_LARDER`, `INN_CELLAR`,
    `INN_BEDROOM`, `INN_BEDROOM_DOUBLE`, `INN_SUITE`, `INN_BUNKROOM`, `INN_OFFICE`, `UPPER_CORRIDOR`, `STABLE`, `PRIVY`,
    `SHOPFRONT`, `SMITHY_FORGE`, `APOTHECARY`, `GREAT_HALL`, `VESTIBULE`, `PARLOR`, `DINING_ROOM`, `STUDY`,
    `TEMPLE_SANCTUARY`, `GUARDROOM`, `ARMORY`, `HOLDING_CELL`, plus optional `wealth: 'RUSTIC'|'MODEST'|'WEALTHY'`) to
    expand editable keyed `objects`/`decor`/exterior `window`s scaled to the room's dimensions and doorways.
  - *Wall, corner & relative anchors:* Omit raw `[x, y]`/`rotation_deg` and specify `{room: 'taproom', wall: 'NORTH'|
    'SOUTH'|'EAST'|'WEST', along?: 0..1, aisle_ft?: N}`, `{room: 'bed-1', corner: 'NW'}`, `{room: 'hall', anchor:
    'CENTER'}`, or `{relative_to: 'hearth', side: 'FRONT'}`. Props snap flush to walls, slide clear of doorways/stairs,
    and auto-orient to face into the room (`bar_counter` defaults to a 4.5 ft bartender aisle).
  - *Vertical cores & upper-floor context:* Upper/cellar rooms can inherit footprints with `over_room` / `shell_of` (+
    `jetty_ft`). Cross-level `STAIRS` connections auto-align `[x, y]` across floors; indoor `hearth`s auto-project
    masonry `chimney_flue` piers onto upper stories (or pair via `stack_with`). Upper-floor renders (`level >= 1`)
    automatically show pitched roofs (`roof: 'SHINGLE'|'SLATE'|'TILE'|'THATCH'`) over single-story wings and dimmed
    outdoor courtyards below.
  - *Architectural lint (`VALIDATE`):* Check `architectural_notes` / `optional_gaps` for unstacked hearths, blocked
    flues, furniture facing walls, trapped bar/stall aisles, guest routes through kitchens, outdoor furniture, or
    missing windows (silence intentional anomalies with `accept_architecture: true` or `accepted_architecture_codes`).
- **Inns & taverns (1–3 floors above ground + optional cellar `level: -1`):**
  - *Privacy spine:* Street/Road -> Entry/Taproom (public: `bar_counter` + 4.5 ft server aisle, `hearth` + `rug`, ~1
    dining table per 120 sq ft with 5 ft walkways, **guest stairs visible from entry**) -> Service Spine (`Kitchen` with
    `COOKING` hearth -> `Larder` & `Cellar` stairs -> Rear Yard Door to `woodpile`/`well`; never route guests through
    the kitchen) -> **5 ft** Upper Corridor -> Private Bedrooms (`10×15`–`15×15 ft`), Corner Suite (stacked hearth),
    Drovers' Bunkroom (`COT`s + lockers + table) & Innkeeper's Office (`desk` + `STRONGBOX`).
  - *Coaching yard:* Enclose courtyard (`COBBLESTONE`/`EARTH`, `outdoor: true`) with walls + 10 ft double carriage
    `GATE`, a **roofed `Stable` room** (side-by-side `stable_stall`s facing an 8–10 ft aisle), `well`, `trough`,
    detached `Privy`, and soil patches beneath yard trees.
- **General buildings & biomes:** Follow the same `Public -> Service -> Private` spine for shops/forges (`SHOPFRONT` ->
  `SMITHY_FORGE`/`APOTHECARY` -> upper flat), manors (`Vestibule` -> `GREAT_HALL` -> kitchen/buttery -> solar/suites),
  temples (`Narthex` -> `Nave` -> `Sanctuary` -> `Vestry`/`Crypt`) and guardhouses (`Gate` -> `GUARDROOM` -> locked
  `ARMORY` & `HOLDING_CELL`s -> `BARRACKS`). Match finishes/variants to social class and local `world_map` biome.

## Spatial Play (`map_play` & `render_map`)

- **Retrieval:** Use `map_play:CONTEXT` (defaults to bounded `SUMMARY`; pass `detail: FULL` only when needed;
  preparations require `audience: GM`) and `map_play:FIND` (marks `current_board` and warns on
  `other_published_realizations`). Incidental sibling rooms never supersede published preparations.
- **Placement & movement:** Coordinates (`x_ft`, `y_ft`) are southwest footprint origins on the 5 ft lattice.
  Bootstrap's `current_board` shows the controlled actor's board; unplaced arrivals into published coverage supply
  `placement_hint` (`placement_required: true`, listing alternatives if ambiguous) — inspect before placing with
  `map_play:PLACE_ACTORS` (`placements: [{character, x_ft, y_ft, level?, footprint_ft?}]`). Use `map_play:MOVE_ACTOR`
  and `map_play:USE_TRANSITION` in exploration; use `encounter:ACTION` `MOVE` (including `{portal: key}`) in combat.
  `map_play:PREVIEW_ACTION` costs nothing and uses only known geometry for `PLAYER`. Corpses stay marked but do not
  block movement. An audited same-place `apply_gm_override` `SET_LOCATION` with `effect.clear_map_position: true` can
  release a stale figurine outside active combat.
- **Sight & sound:** `map_play:OBSERVE` saves the union of party sight (remembered out-of-sight objects are marked
  `last_known`). Enemy decisions use their own `map_play:PERCEPTION`; hearing cues use `map_play:EMIT_SOUND`
  (`actor` or explicit coordinates) — an encounter roster never grants omniscience.
- **Live changes & geometry patches:** Record gameplay damage, locks, broken furniture or trap reveals with
  `map_play:UPDATE_OBJECT` (`map`, `key`, `changes: {state?, locked?, sealed?, hit_points?, blocks_movement?,
  blocks_sight?, material?, label?, secret?, concealed?, known_hazard?}`, `reason`; inventory transfers remain
  authoritative for taking loot). Repair mistaken published geometry or visual dressing outside combat with
  `map_play:CORRECT_GEOMETRY` (`expected_revision`, `patch: {illumination?, rooms?: [{key, illumination|material|
  rect_ft|polygon_ft|holes_ft}], doors?, portals?, bounds_ft?, walls?, terrain?, decor?, lights?}`, `reason`). During
  combat only ambient `illumination` / keyed `rooms:[{key, illumination}]` patches are allowed (writes a `GM_ONLY`
  `MAP_ILLUMINATION_CHANGED` event without spending an Action).
- **Rendering, textures & bundles:** `render_map` returns deterministic vector-rendered PNG (or `format: SVG|BOTH`) +
  text + `markers.move_origin_ft` for tactical maps, or PNG/SVG + summary for `sheet:N` (`include_image: false` for
  text/SVG only). Import custom PNG textures with `map_preparation:IMPORT_ASSET` (copied once; use `asset:N` as material
  or `material_overrides`). `map_preparation:EXPORT_BUNDLE` / `IMPORT_BUNDLE` package/stage GM tactical snapshots with
  explicit `source_ref_mappings` (never live loot/occupants, never a player handout or campaign checkpoint).

## Semantic Locations (`world_travel:MATERIALIZE_LOCATION`)

- Pass an existing `location` ref and/or `spec`: `{name, kind: REGION|SETTLEMENT|DISTRICT|SITE|BUILDING|AREA,
  parent?, description?, tags?, population?, facts?: [{coastal?, bearing_from?, on?, within?, ...}], extend?: bool,
  features?: [{name, description, visibility?}], secrets?: [{name, description}] (GM_ONLY),
  children?: [{name|ref, kind?, description?, tags?, connection?: bool, connection_kind?}],
  connections?: [{to: 'location:N'|{name|ref, kind?, parent?}, kind?: ROAD|PATH|RIVER|STREET|DOOR|PASSAGE…,
  travel_minutes?, distance_miles?, state?: OPEN|LOCKED|BLOCKED|SECRET, visibility?}]}`.
- Nested names reuse a unique same-name sibling under the same parent (pass `ref` to disambiguate). Existing
  undirected connections update only supplied non-null fields; committed features need `extend: true` to append.
- Record `population` and geographic `facts` on locations when established so `world_map:FACTS` and `world_map:CHECK`
  enforce them automatically.
