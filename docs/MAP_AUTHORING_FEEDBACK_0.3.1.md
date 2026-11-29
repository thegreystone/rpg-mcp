# World, town and manor maps: design and build guide

Written 2026-11-28 by the GM model after one long session with the released 0.3.0 plugin (protocol 0.2.0)
on campaign 2 (Greyfall: 200 days of play, 32 places, 46 routes, no world map), and rewritten the same
day after a design discussion with the user. It replaces the earlier feedback note of the same name.

It is meant to be handed to an implementing agent. Sections 1 to 3 say what to build and why. Sections 4
to 9 specify it. Sections 10 to 14 say how an agent will use it, how to know it works, and in what order
to build it. The appendices hold the evidence.

**How far to trust each statement**

| Mark | Meaning |
|------|---------|
| (seen) | Observed in a tool result or a log during the session. |
| (checked) | Read in the source by the author of this note; file and line given. |
| (reported) | From a search agent's reading of the source; not re-read. Verify before relying on it. |
| unmarked, in sections 3 to 9 | A design proposal. Nothing like it exists yet. |

---

## 1. The decision

> **The agent supplies facts and shapes. The tool checks them, stores them, and draws them.**

- The agent says what exists and roughly where: a town here, a coast through these points, a wood about
  this size there, a river past these places.
- The tool refuses nothing for being ugly and invents no geography. It validates, stores with dates and
  sources, runs geometric checks, and renders the picture.
- **Every map is drawn by the server, in one built-in vector style.** The picture is the same whatever
  the client can do and whatever model is driving. An agent never has to write a program or produce
  drawing code, and cannot change colours or symbols.

This applies to **vector sheets**: country, near-country, town and manor maps. Tactical grids (`SCENE`,
`DUNGEON`) keep the existing raster renderer; squares, line of sight and props need one exact picture.

`docs/MAP_FORMAT.md` already asks for most of this: "a vector-first hybrid model: persist accepted
geographic shapes and their meaning separately from their illustration", with provenance for "inherited
facts, inferred constraints and new creative choices". 0.3.0 does not deliver it for world maps.

### What 0.3.0 does today, and why it is not enough

- The agent must hand-compute every coordinate in feet and paste it as one argument. The session's call
  carried 22,440 characters. (seen)
- Reads and edits of a region draft return about 96,000 to 100,000 characters each. (seen)
- The server checks structure and almost no geography. (reported)
- The only picture is a fixed raster style with a 5-pixel bitmap font, which cannot be zoomed or made to
  match anything else. (seen; font checked at `MapRenderer.java:28, 1227-1232`)
- A published region cannot be revised. (checked: `MapAuthoringService.java:91-93`)

### What is deliberately not being built

| Dropped | Why |
|---------|-----|
| A solver that places things from "north of" or "on the river" | Layout from soft, contradictory facts is the riskiest item considered, and its failures are confusing. Facts are stored and *checked against*, which keeps most of the value. |
| Agent-drawn maps as the normal route | Results would differ by agent and by client, and many clients cannot run code. |
| Terrain height and the checks that need it | Nobody has authored elevation. Shape and topology checks give most of the value. |
| Several styles, custom symbols, agent-set colours | One good style first. Sameness is a goal. |
| Judgements such as "can this town afford a wall" | Guidance text for the narrator, not code. |
| Shared edges between neighbouring areas | Replaced by a fixed drawing order (section 6.2), which needs no topology. |

---

## 2. Goals, and what follows from each

| Goal | Consequence in the design |
|------|---------------------------|
| **Same look everywhere.** A map looks alike in every harness and for every agent. | The server renders. One style. Text is drawn from a bundled font as outlines, so no client font matters. One drawing list feeds both the SVG and the PNG. Output is byte-identical for the same sheet revision. |
| **Usable by any agent.** Including one that cannot run code or see images. | Small calls, small replies, plain-word findings, a prose description of the map, and a preview image for agents that can look. |
| **Small in, small out.** | Elements are given as a few control points or as references to places. No reply carries the whole sheet. Budgets are part of the contract (section 5.4). |
| **True to the campaign.** | Every element carries where it came from and whether it is established, assumed or invented. Checks compare the geometry with recorded facts. |
| **Living documents.** Houses are built, walls go up. | Nothing is ever final. Elements have a status and dates. Edits are small and recorded. A map can be drawn as of a day. |
| **Realistic to build.** | Deterministic geometry and drawing only. No inference, no optimisation beyond a greedy label pass. |

---

## 3. Design decisions and trade-offs

Each row is a choice the implementer should not have to re-make. The rejected option is given so the
reasoning can be checked.

| # | Decision | Rejected alternative | Why |
|---|----------|----------------------|-----|
| D1 | **The server renders; the agent never draws.** | Agent draws from exported geometry. | Sameness across clients and agents is a stated goal. Drawing code written per agent would be rewritten endlessly and unavailable to clients without code execution. |
| D2 | **Vector is the product; PNG is a view of it.** | Improve the raster region renderer. | A raster style cannot be zoomed, restyled or matched to a page. The session's raster render clashed with the campaign's own drawings. (seen) |
| D3 | **One drawing list, two writers.** A cartographer stage turns a sheet into an ordered list of simple primitives; an SVG writer and a raster writer both consume it. | Render SVG, then rasterise it with a library. | The server is a GraalVM native image with no AWT or ImageIO anywhere in the code (checked: no `java.awt`, `javax.imageio` or `BufferedImage` in `src/main`), and has its own canvas and `PngCodec`. An SVG library would not survive that. One list also guarantees the two outputs agree. |
| D4 | **A small primitive set**: filled path, stroked path, symbol stamp, text as outlines. No filters, gradients, blurs or clipping paths. | Use SVG's full power (the session's example files use turbulence filters and blurred shadows). | The raster writer must match the SVG exactly, and every primitive it lacks is a divergence. Paper texture and soft shadows are not worth that. Shadows become an offset darker copy of the shape. |
| D5 | **Text is drawn as glyph outlines from one bundled serif font.** The original string is kept in the SVG as metadata. | SVG `<text>` with a font stack. | A font stack renders differently on every machine, and the raster writer has only a bitmap font today. Outlines look identical everywhere and need no font at the client. A `text_mode: LIVE_TEXT` render option covers clients that prefer selectable text and accept substitution. |
| D6 | **Geometry is control points plus a curve type.** The server splines and, per kind, roughens at draw time. | Store dense vertices. | An agent can give 5 to 15 points for a coast. The session's coast was about 90 generated vertices. Splining also removes "regular polygon" artefacts by construction. |
| D7 | **Lines may be given as a list of places.** A road is `via: ["greyfall", "crossed-keys", "wexbridge"]`, with extra points only where it needs to bend. | Every line as coordinates. | It is how roads are known in play, it is tiny, it cannot miss its endpoints, and two roads that share a stretch share geometry exactly. |
| D8 | **Coordinates are relative to a named origin, in the sheet's own unit, north positive.** "Miles east and north of Greyfall." | Absolute feet from the sheet's south-west corner (0.3.0). | Agents handle small signed numbers far better than six-digit feet. The session's working data was kept exactly this way. The server converts to atlas feet. |
| D9 | **Land and sea by coastline, not by polygon with holes.** A coast is an open line from sheet edge to sheet edge plus one point known to be land; islands are closed outlines. | Sea polygons with land as holes (what the session had to build). | It matches how a coast is described and cannot be wound the wrong way. |
| D10 | **Drawing order is fixed by kind**, and the sea is painted over the land layers. | Agent-set order, or clipping land cover to the coast. | A wood that overlaps the coast is simply covered by the sea. No clipping and no shared-edge bookkeeping are needed, and the agent cannot get the order wrong. |
| D11 | **Relations are facts to check against, not instructions to place by.** | A layout solver. | See section 1. |
| D12 | **Labels: a greedy pass with fixed candidate positions, agent overrides, and a report of what was dropped.** | High-quality automatic label placement. | That is a research problem. A simple, predictable rule plus "tell me what overlapped" is enough, and it is the same for every agent. |
| D13 | **Titles are data.** A sheet has a title, an optional subtitle and a position; the server draws the cartouche. Compass and scale bar are placed the same way. | Titles baked into geometry or drawn by the agent. | Requested by the user. It also keeps titles translatable and consistent. |
| D14 | **Sheets are always editable.** A `DRAFT` or `LIVE` flag says whether play uses the sheet; either can be edited. | Draft, then publish, then frozen (0.3.0). | Maps are living documents. Travel positions are stored as a fraction along a road, so editing a road's shape does not strand a journey. (reported) |
| D15 | **Writes are all-or-nothing per call; findings never block.** | Partial success per element. | With small batches, one clear error is easier to act on than a mixed result. Realism findings are advice: a river that runs uphill may be a plot. |
| D16 | **SVG is delivered as a file and a resource, never through the model.** A PNG preview is returned inline. | Return the SVG text in the tool result. | The session's SVGs were 80 to 380 KB. That must never enter a model's context. Exports already have a home under `campaigns/<id>/exports` (checked: `MapBundleService.java:148`). |
| D17 | **One new tool, `world_map`.** Tactical authoring stays in `map_preparation`. | More actions on `map_preparation`. | The two models differ (staged and frozen against live and dated). A separate tool gives the agent one short description to learn. Cost: one more tool on a surface that was just compacted. |
| D18 | **Generated detail is drawing, not world.** Trees in a wood and houses in a district are produced by the renderer. A house becomes a stored element only when play touches it. | Store every generated house. | Storage stays small, and the agent specifies districts, not buildings. |
| D19 | **Everything generated is a pure function of local geometry and a hash. No running random stream anywhere.** A house is determined by (street key, slot number, side); a tree by its cell on a sheet-wide lattice; a coastal wobble by the two control points it lies between. | A seeded random generator consumed in order (what the session's first scripts did). | With a random stream, adding one building reshuffles the whole town. With local hashes an edit changes only what it touches. Proven in the prototype (section 15): adding a church removed the 67 houses in its way and moved none. This is what makes maps revisable. |

---

## 4. The model

### 4.1 Sheets

A **sheet** is one map: a country, the country near a place, a town, a manor. It belongs to a campaign
location.

| Field | Meaning | Example |
|-------|---------|---------|
| `location_ref` | The location this sheet depicts | `location:6` |
| `scale` | `COUNTRY`, `LOCAL`, `SETTLEMENT` or `SITE`. Decides the symbol vocabulary and defaults. | `COUNTRY` |
| `unit` | `MILE`, `YARD` or `FOOT`. Default by scale: mile, mile, yard, foot. | `MILE` |
| `origin` | The place that is `[0, 0]`. A location reference or a name. | `location:6` |
| `extent` | `{west, east, south, north}` in units from the origin | `{"west": -45, "east": 85, "south": -62, "north": 43}` |
| `title` | `{text, subtitle?, position}` (section 6.6) | `{"text": "Greyfall & the Ceyne Country", "position": "TOP_RIGHT"}` |
| `compass` | A position, `AUTO` (default) or `NONE`. | `"BOTTOM_RIGHT"` |
| `scale_bar` | `IN_TITLE` (default), a position, or `NONE`. | `"IN_TITLE"` |
| `status` | `DRAFT` or `LIVE`. Play uses a `LIVE` sheet. | `DRAFT` |
| `revision` | Rises on every change. | 14 |

Rules:

- North is always up. X grows east, Y grows north. The server flips Y for drawing; the agent never thinks
  in screen coordinates.
- A child sheet is tied to its parent through shared `location_ref`s. A town sheet whose origin is
  `location:14` sits wherever the country sheet puts `location:14`. No other anchoring is stored.
- A location may have several sheets at different scales, and at most one `LIVE` sheet per scale.

### 4.2 Elements

Everything on a sheet is an **element** with a `kind`. Common fields:

| Field | Required | Meaning |
|-------|----------|---------|
| `key` | yes | Chosen by the agent, readable, unique on the sheet: `"wexbridge"`, `"ceyne"`. |
| `kind` | yes | From the table in 4.3. |
| `name` | by kind | Full name. `short_name` is the map label when the full name is long. |
| geometry | yes | Exactly one of the forms in 4.4. |
| `location_ref`, `connection_ref` | when one exists | Binds the element to the campaign. A place with a `location_ref` takes its name and visibility from the location unless overridden. |
| `origin` | yes | `ESTABLISHED` (said or shown in play), `ASSUMED` (a reasonable reading), or `INVENTED` (put in so the map is not bare). |
| `sources` | for `ESTABLISHED` | Event, location or map references. |
| `rank` | no | 1 (most important) to 5. Default by kind. Drives symbol size, label size and which labels survive. |
| `visibility` | no | `PARTY_KNOWN` or `GM_ONLY`. Default from the bound location or connection, else `PARTY_KNOWN`. |
| `facts` | no | Relations the checks compare against (4.5). |
| `label` | no | `{show?, at?, rotate?, text?}` to override the automatic label. |
| `status`, `since`, `until`, `due` | no | Life-cycle (section 8). Default `STANDING`, no dates. |
| `character` | no | Free text for narration: "close-cropped chalk downland, white scars". Never drawn. |
| `accept` | no | Finding rules knowingly kept for this element, so they stop being reported. |

### 4.3 Kinds

Kinds are data, served by `world_map:SCHEMA`. The first set:

| Class | Kinds | Required beyond the common fields |
|-------|-------|-----------------------------------|
| **Place** (point) | `CITY`, `TOWN`, `VILLAGE`, `HAMLET`, `MANOR`, `CASTLE`, `ABBEY`, `INN`, `MILL`, `QUARRY`, `RUIN`, `BARROW`, `STONE`, `LIGHTHOUSE`, `LANDMARK` | `name`. `population` for the first four (advice if missing). |
| **Crossing** (point) | `FORD`, `BRIDGE`, `FERRY`, `PASS` | The water or ridge it crosses, by key. |
| **Water** | `COAST` (line), `ISLAND` (area), `LAKE` (area), `RIVER`, `STREAM` (lines), `SEA_LANE` (line) | `COAST`: `land_has`. `RIVER`: where it ends (`mouth`), unless it leaves the sheet. |
| **Ways** (lines) | `ROAD`, `TRACK` | Two or more points or places. |
| **Cover** (areas) | `FOREST`, `MARSH`, `MOOR`, `HEATH`, `FARMLAND`, `SALT_FLAT` | none |
| **Relief** | `HILLS`, `MOUNTAINS` (areas), `RIDGE`, `CLIFF` (lines) | none |
| **Name only** | `REGION` (area or point) | `name`. Draws a label and nothing else: "The Sheepwalk". |
| **Town fabric** (settlement and site scale) | `DISTRICT` (area), `STREET` (line), `WALL` (line or closed), `GATE` (point), `SQUARE`, `GREEN`, `ORCHARD`, `YARD`, `PRECINCT`, `FIELD` (areas) | `DISTRICT`: `density` (`LOW`, `MEDIUM`, `HIGH`). `SQUARE`: `surface` (advice if missing). `GATE`: the wall it is in. |
| **Building** (settlement and site scale) | `BUILDING` with `use`: `HALL`, `HOUSE`, `COT`, `CHURCH`, `CHAPEL`, `CATHEDRAL`, `BARN`, `STABLE`, `KITCHEN`, `GATEHOUSE`, `TOWER`, `SCHOOL`, `INN`, `MILL`, `WAREHOUSE`, `OTHER` | `use`. Optional `roof` (`SLATE`, `TILE`, `THATCH`, `LEAD`, `SHINGLE`), `walls`, `faces`. |

An unknown kind is an error that lists the nearest known kinds. Nothing falls back to grey silently, as
`SEA`, `MARSH`, `FARMLAND` and `HILLS` do in 0.3.0. (reported: `MapRenderer.java:826-838`)

### 4.4 Geometry

Each element has exactly one geometry form. Coordinates are `[x, y]` in sheet units from the origin.

| Form | For | Example |
|------|-----|---------|
| `at` | Places, crossings, gates | `"at": [14, -16]` |
| `via` | Roads, tracks, streets, sea lanes: a list mixing place keys and points | `"via": ["greyfall", [5.6, -4.6], "crossed-keys", "wexbridge"]` |
| `path` | Rivers, coasts, ridges, walls: points only | `"path": [[6, 43], [5.6, 20], [0.5, 6], [0, 0], [14, -16], [15.8, -26.8]]` |
| `outline` | Areas with a known shape | `"outline": [[-3, 13], [12, 13], [24, 24], [24, 43], [-8, 43]]` |
| `blob` | Areas known only by place and size | `"blob": {"center": [18, -4], "size": [14, 9], "rotate": -20}` |
| `rect` | Buildings | `"rect": {"center": [70, 2], "size": [110, 60], "rotate": 0}` |
| `parts` | Buildings made of several blocks (a hall with a porch and a wing, a church with a transept) | `"parts": [{"center": ..., "size": ...}, {...}]` |

Details the prototype showed are needed:

- `rotate` is in degrees clockwise as seen on the map.
- A `RIVER` at settlement or site scale takes a `width` in sheet units; at country scale its width is symbolic.
- `label.along` (0 to 1) says where along a line its name sits.
- A `REGION` with `"water": true` is lettered as water.

Rules the server applies:

- **Curves.** `path`, `via` and `outline` are splined through their points (centripetal Catmull-Rom, which
  passes through every point without loops). `"curve": "STRAIGHT"` turns that off; walls and buildings
  default to straight. `"corners": [3, 7]` marks points where the curve should break sharply (a headland,
  a river mouth).
- **Roughening** is applied when drawing, not stored: a small, per-kind wobble between control points
  (bays on a coast, lobes on a wood, a ragged fen edge, a gentle wander on a road). It is zero at every
  control point, so anything placed on a control point stays exactly on the line. Each wobble is a hash of
  the two control points it lies between (D19), so the same sheet always draws the same way and moving
  one point reshapes only the two stretches beside it. `"roughen": 0` turns it off.
- **Snapping.** A place key in `via` resolves to that place's point. A place with the fact `on` a line is
  snapped onto it, and a control point is inserted there.
- **Edges.** A `COAST` must start and end within a small tolerance of the sheet edge; the server extends
  it to the edge. `land_has` is a place key or a point on the land side. A `RIVER` ends at a coast, a lake,
  another river or the sheet edge.
- **Rivers** may also be given by the places they pass: `"passes": ["hobs-ford", "greyfall",
  "wexbridge"]` with a `source` and a `mouth` point. The order is then a recorded fact.
- **Shared stretches.** Two ways that pass through the same two consecutive nodes use the same curve
  between them and are drawn once.

### 4.5 Facts

A fact is something play established that a drawing can contradict. Facts place nothing.

| Fact | Example | Check it feeds |
|------|---------|----------------|
| `on` | Wexbridge `on` `ceyne` | Snaps the place to the line; `OFF_LINE` if it cannot. |
| `upstream_of`, `downstream_of` | Hob's Ford `upstream_of` Greyfall | `WRONG_ORDER_ON_RIVER` |
| `side_of` | The Ceyne is `south` of the manor | `WRONG_SIDE` |
| `bearing_from` | Dunmore is `W` of Greyfall | `WRONG_BEARING` (by octant, with one octant of slack) |
| `within`, `at_edge_of` | Sedge Holm `within` the fen | `NOT_WITHIN` |
| `coastal` | Dunsay is coastal | `NOT_ON_COAST` |
| `same_as` | "Wexbridge town" `same_as` "Wexbridge" | Suppresses `DUPLICATE_PLACE`; one symbol is drawn. |
| `faces` | The hall `faces` the square | `ENTRANCE_NOT_FACING` |
| `size` | The Keeper's wing is 110 by 60 feet | `SIZE_CONTRADICTED` |

Road distances are not written as facts. They are read from the campaign's connections through
`connection_ref`. Travel time is treated as an upper bound on distance, never as a length;
`docs/MAP_FORMAT.md` already says "travel duration alone does not establish physical distance".

Facts should also be settable in ordinary play, the moment a direction is first spoken, through
`world_travel:MATERIALIZE_LOCATION`, long before anyone draws a map.

### 4.6 Population

A settlement is given a **population**. The server does the arithmetic and reports it; the agent still
gives the shape.

| Step | Default | Dial |
|------|---------|------|
| People to households | 4.5 to 5 per household | `household_size` |
| Households to dwellings | One each in a village; more than one household per building in a crowded town | `crowding` |
| Other buildings | 10 to 20 percent on top | `non_residential` |
| Built area | By a density for the kind of place | `density` |

The reply to placing a town includes `"derived": {"households": 380, "buildings": 440,
"built_area_acres": 45, "rank": 3}`. On a settlement sheet, the renderer uses the building count to decide
how many houses to draw in the districts, and `SIZE_MISMATCH` reports when a drawn area cannot hold them.

The density defaults need a source before they ship. Published estimates for medieval towns vary widely;
the author gave none from memory and the implementer should not either.

---

## 5. The API

### 5.1 The tool

`world_map(action, campaign, operation_id?, params)`, in the house style. Rendering stays in `render_map`.

| Action | Kind | Parameters | Returns |
|--------|------|------------|---------|
| `SCHEMA` | read | `{kind?}` | With no kind: the kinds list, geometry forms and limits (under 4,000 characters). With a kind: its fields and one example. |
| `FACTS` | read | `{location, section?}` | What is established about a place for mapping (5.2). |
| `SHEET` | mut | `{sheet?, location_ref, scale, unit?, origin, extent, title?, compass?, scale_bar?, status?}` | The sheet reference and revision. Creates or updates. |
| `PUT` | mut | `{sheet, elements: [...], expected_revision?, dry_run?}` | Acknowledgement and findings (5.3). Upserts by `key`. |
| `REMOVE` | mut | `{sheet, keys: [...], reason?}` | Acknowledgement. |
| `GET` | read | `{sheet, keys? \| kind? \| window?, cursor?}` | Elements as stored, paged. |
| `CHECK` | read | `{sheet, keys?, level?}` | Findings, most severe first, paged. |
| `DESCRIBE` | read | `{sheet, window? \| along?, audience?}` | Prose: what is where. |

`render_map` gains `map: "sheet:N"` and these options: `format` (`PNG`, `SVG`, `BOTH`), `audience`,
`window` (`{west, east, south, north}` in sheet units), `as_of` (a game date), `width_px`, `text_mode`.

### 5.2 `FACTS`: what is known before anyone draws

For a legacy campaign this is the most valuable call. In the session the first manor plan put the river on
the wrong side because an older drawing was not consulted; nothing told the author it existed.

`FACTS` returns, within the size rules:

- the location's description and features, and its children with their kinds;
- the connections that touch it or lie inside it, as a table: from, to, kind, miles, minutes;
- **fixed sizes** from saved tactical maps (the Keeper's wing: 110 by 60 feet, from `map:1`);
- elements and facts already on any sheet of this location;
- recorded population, and planned work with due dates where the economy holds them;
- **gaps**: locations with no element, places with no population, squares with no surface.

It does not search the chronicle; the agent has `chronicle` for that. It should say so in its reply:
"Positions spoken in play are in the chronicle; search it for 'north of', 'gate', 'river'."

### 5.3 What calls and replies look like

Create the sheet:

```json
{"action": "SHEET", "campaign": "campaign:2", "operation_id": "wm-sheet-1",
 "params": {"location_ref": "location:6", "scale": "COUNTRY", "unit": "MILE", "origin": "location:6",
  "extent": {"west": -45, "east": 85, "south": -62, "north": 43},
  "title": {"text": "Greyfall & the Ceyne Country", "subtitle": "as it is known to the House, in the first year",
            "position": "TOP_RIGHT"}}}
```

Places, in one call:

```json
{"action": "PUT", "campaign": "campaign:2", "operation_id": "wm-places-1",
 "params": {"sheet": "sheet:1", "elements": [
  {"key": "greyfall", "kind": "MANOR", "location_ref": "location:6", "at": [0, 0], "rank": 1, "origin": "ESTABLISHED"},
  {"key": "wexbridge", "kind": "TOWN", "location_ref": "location:18", "at": [14, -16], "population": 1800,
   "origin": "ESTABLISHED", "facts": [{"on": "ceyne"}, {"downstream_of": "greyfall"}, {"same_as": "location:8"}]},
  {"key": "dunmore", "kind": "CITY", "location_ref": "location:14", "at": [-18.5, 17.5], "origin": "ESTABLISHED",
   "facts": [{"bearing_from": "greyfall", "direction": "W"}]},
  {"key": "hobs-ford", "kind": "FORD", "location_ref": "location:12", "at": [0.5, 6], "crosses": "ceyne",
   "origin": "ESTABLISHED", "facts": [{"upstream_of": "greyfall"}]}]}}
```

The reply, complete:

```json
{"result": {"sheet": "sheet:1", "revision": 3, "added": 4, "changed": 0,
  "derived": {"wexbridge": {"households": 380, "buildings": 440, "rank": 3}},
  "findings": [
   {"rule": "MISSING_POPULATION", "level": "NOTE", "keys": ["dunmore"],
    "message": "Dunmore is a CITY with no population.", "fix": "Add population, or accept the default rank 2."},
   {"rule": "UNKNOWN_KEY", "level": "WARN", "keys": ["wexbridge", "hobs-ford"],
    "message": "The facts refer to 'ceyne', which is not on the sheet yet.", "fix": "Add the river; the facts are kept."}]}}
```

A coast, a river, a road and two areas:

```json
{"action": "PUT", "campaign": "campaign:2", "operation_id": "wm-land-1",
 "params": {"sheet": "sheet:1", "elements": [
  {"key": "south-coast", "kind": "COAST", "land_has": "greyfall", "origin": "ASSUMED",
   "path": [[-45, -20], [-15, -24], [10, -26.5], [24, -25], [42, -25.5], [58, -29], [67, -31], [72, -18], [77, 0], [78, 20], [77, 43]],
   "corners": [6]},
  {"key": "ceyne", "kind": "RIVER", "name": "The Ceyne", "origin": "ESTABLISHED",
   "source": [6, 43], "passes": ["hobs-ford", "greyfall", "wexbridge"], "mouth": [15.8, -26.8]},
  {"key": "river-road", "kind": "ROAD", "connection_ref": "connection:37", "origin": "ESTABLISHED",
   "via": ["greyfall", "hollins-reach", "crossed-keys", "wexbridge", "narrows-ferry"]},
  {"key": "weeping-fen", "kind": "MARSH", "name": "The Weeping Fen", "origin": "ESTABLISHED",
   "outline": [[-3, 13], [4, 12], [12, 13], [20, 16], [24, 24], [22, 34], [24, 43], [-8, 43], [-6, 30], [-5, 20]]},
  {"key": "east-wood", "kind": "FOREST", "origin": "INVENTED",
   "blob": {"center": [18, -4], "size": [14, 9], "rotate": -20}}]}}
```

A building on a site sheet (unit feet, origin the well):

```json
{"key": "hall", "kind": "BUILDING", "use": "HALL", "name": "The hall", "roof": "SLATE", "origin": "ESTABLISHED",
 "rect": {"center": [200, -5], "size": [140, 46]}, "facts": [{"faces": "square"}]}
```

A render:

```json
{"campaign": "campaign:2", "map": "sheet:1", "options": {"format": "BOTH", "audience": "PLAYER", "width_px": 1600}}
```

returns one image block (the PNG preview) and:

```json
{"result": {"sheet": "sheet:1", "revision": 9, "renderer": "vector-1", "style": "atlas-1",
  "svg": {"path": "C:/Users/.../campaigns/2/exports/maps/sheet-1-r9-player.svg", "uri": "rpg://maps/sheet/1/svg?audience=PLAYER",
          "bytes": 212400},
  "png": {"width": 1024, "height": 827},
  "summary": "130 by 105 miles, north up. 28 places, 11 areas, 34 ways. North-west: Dunmore, the Chalk. Centre: Greyfall, Wexbridge on the Ceyne. South: the Narrows, Caldmere. East: Halsmere.",
  "labels": {"placed": 41, "dropped": [{"key": "tarrants-fold", "collides_with": "dunmore"}]}}}
```

### 5.4 Size rules

These are part of the contract and should have tests.

| Call | Limit |
|------|-------|
| One `PUT` | At most 40 elements and 8,000 characters. More is an error that says "split the call". |
| Reply to any mutation | Under 2,000 characters: revision, counts, derived numbers, at most 10 findings and a count of the rest. Never the elements back. |
| `GET`, `CHECK`, `FACTS`, `DESCRIBE` | Under 8,000 characters per page, with a `cursor`. |
| `render_map` text result | Under 2,000 characters. |
| SVG | Never inline. A path and a resource URI. `inline_svg: true` is allowed only under 60,000 bytes. |

### 5.5 Errors

- Structural problems reject the whole call with `VALIDATION_FAILED` and every violation listed: unknown
  kind (with the nearest kinds), two geometry forms on one element, a `via` key that is not a place, a
  point outside the extent, a missing required field.
- Everything else is a finding and does not block.
- Errors say what would work: "extent is 130 by 105 MILE; point [140, 3] is outside. Widen the extent to
  east 140 or move the point."

---

## 6. Rendering

### 6.1 Pipeline

```text
sheet + audience + as_of + window
   -> cartographer: filter, resolve keys, spline, roughen, generate detail, place labels
   -> drawing list (ordered primitives, in output pixels)
   -> SVG writer        -> file + resource
   -> raster writer     -> PNG (existing canvas and PngCodec)
```

The drawing list has four primitives and nothing else:

| Primitive | Fields |
|-----------|--------|
| Fill | path (with holes, even-odd), colour, opacity |
| Stroke | path, colour, opacity, width, dash pattern, round caps and joins |
| Stamp | symbol id, x, y, scale, rotation. A symbol is a short list of fills and strokes defined once. |
| Text | glyph outlines positioned by the cartographer; drawn as a halo stroke, then a fill |

The raster canvas must fill and stroke anti-aliased curves flattened to polylines. Check what the existing
canvas in `MapRenderer.java` offers and add what is missing; this is the main new raster work.

The SVG writer defines each symbol and each glyph once in `<defs>` and places them with `<use>`. In the
prototype the three sheets came to 190 to 460 KB with about 5,700 stamps on the country sheet, which is
why the SVG is delivered as a file and never through the model. Every element becomes a group carrying `data-key`, `data-kind` and
`data-rank`, with the label text as `<title>`.

### 6.2 Drawing order

Fixed. The agent cannot change it.

1. Land base over the whole sheet.
2. Cover: farmland, heath, moor, marsh, forest (fill, then symbols).
3. Relief: hills, mountains, ridges, cliffs.
4. **Sea**, computed from the coasts and islands, with its shore band and waves. It covers anything from
   layers 2 and 3 that strayed past the coast.
5. Lakes, rivers, streams.
6. Sea lanes.
7. Roads and tracks; crossings.
8. At settlement and site scale: yards, squares and greens; streets; walls; generated houses; stored
   buildings.
9. Place symbols.
10. Labels.
11. Title cartouche, compass, scale bar.
12. Frame. Its band is opaque and hides whatever ran off the sheet.

### 6.3 The style, `atlas-1`

The target is the look of published colour fantasy atlases: saturated but soft, every part of the land
carrying some texture, red roads, black place dots, serif lettering. A reference image of that kind was
studied in the session for technique only; nothing of it is reproduced.

Three worked examples are in `docs/examples`, with the scripts that drew them: a country map, a city and a
manor. They show the palette, the symbols and the treatments, and they are the visual target. They also
use two things this design forbids (a turbulence filter for the paper wash and blurred shadows), and their
labels were placed by hand. Treat them as sketches of the style, not as its specification.

| Kind | Treatment |
|------|-----------|
| Land | Flat light yellow-green (`#d6e4a6`). Sparse grass ticks and lone trees wherever nothing else is drawn, so no land is bare. |
| Sea | Mid blue (`#86c3da`); three pale bands hugging the shore; short wave strokes, denser near land. Coast drawn as a dark line. |
| Forest | Solid dark green (`#3f8f5c`) with a darker outline, packed with small canopy stamps drawn north to south so they overlap like scales. |
| Marsh | Blue-green fill, dashed edge, reed stamps. |
| Moor, heath | No fill; tuft stamps and scattered low hill stamps. |
| Farmland | Small rotated strips in two or three greens and straws with furrow lines. |
| Hills | Clusters of ochre mound stamps (`#e6c96f`) with a shaded side, drawn north to south. |
| Mountains | Inked grey-white peak stamps with hatching. |
| River | Blue line (`#2f7fb0`), widening from source to mouth; name along its course. |
| Road, track | Solid red (`#b5271f`) at country scale; a track is dashed. Pale with a brown casing at settlement scale. |
| Sea lane | Dotted white line. |
| Places | City: walled cluster in red. Town: paired roofs. Village: one roof. Manor, castle: towered block in gold. Others: black dot with a white ring. Size by rank. |
| Buildings | Roof colour by `roof`: slate blue-grey, tile terracotta, thatch straw, lead pale grey. Dark outline, ridge line, hard offset shadow. Footings are dashed outlines; ruins are broken outlines with no fill. |
| Squares | By `surface`: cobbles or paving grey with a joint pattern, gravel pale with stipple, earth plain. |
| Frame | Cream band with a double rule. |

Symbol sizes and line widths are in output pixels and do not change with the sheet's scale. A wood on a
country sheet and an orchard on a manor sheet use different stamps at the same pixel size.

The style is versioned (`atlas-1`). A change that moves or recolours anything is a new version, and old
renders name the version they used.

### 6.4 Generated detail

| What | From | Rule |
|------|------|------|
| Stamps in areas | The area's outline and kind | A lattice fixed to the sheet, with jitter hashed per cell, kept where the cell's point is inside the shape. Spacing adapts so no sheet exceeds 6,000 stamps. |
| Grass and lone trees on open land | The land left over | Sparse; skipped near labels and symbols. |
| Houses in a `DISTRICT` | Its streets, density and the population arithmetic | Along each street on both sides, then infill behind; never on a street, square, wall or stored building. Capped at 5,000. |
| Suburbs | A `GATE` with a road beyond it | A few houses along the first stretch of road. |
| Orchard rows, field strips | The area's outline | Regular rows with jitter. |

A generated house can be **pinned**: `PUT` a `BUILDING` at its place, and the generator then leaves room
for it. Nothing generated is stored, and nothing generated is ever a campaign fact.

**The locality rule (D19).** This is the rule that makes a town revisable, and it must hold for every
generator:

- A street is divided into numbered slots of fixed length. The lot at (street key, slot, side) takes its
  width, depth, angle, roof colour and whether it exists from a hash of that identity.
- Infill lots, trees, grass, waves and field strips sit on a lattice fixed to the sheet; each takes its
  jitter and existence from a hash of its cell.
- Roughening of a line is a hash of the two control points a wobble lies between.
- A lot is dropped if it would overlap a street, a square, a wall, water or a stored building, or a lot
  that was accepted before it. Lots are considered in a fixed order: main streets before lanes, then by
  street key, then by slot.

Because nothing depends on a running sequence, an edit can only affect lots that overlap what changed, plus
their immediate neighbours (a lot that was crowded out may now fit). Section 15 has the measurements.

**Replacing buildings.** To put a large church where houses stand, the agent `PUT`s the church. Generated
houses in its way simply are not drawn any more. If a *stored* building is in the way, `BUILDING_OVERLAP`
reports it, and the agent sets that building's `status` to `GONE` and names it in the church's `replaces`.

### 6.5 Lettering and labels

**The font.** One serif family, regular and italic, bundled as glyph outlines in a resource file produced
at build time from an openly licensed font. Semibold is the regular outline with a thin stroke. Cover
Latin with accents; a missing glyph draws a placeholder and raises `GLYPH_MISSING`. The author believes
EB Garamond and Cormorant Garamond are under the SIL Open Font License; **confirm the licence and ship its
notice**. The `tools` module already depends on PDFBox, whose FontBox can read the outlines.

| Class | Style |
|-------|-------|
| City, rank 1 place | Semibold, large |
| Town | Regular |
| Village, sites, buildings | Italic, small |
| Regions and cover | Spaced capitals, red-brown; dark green for forest and marsh |
| Water | Italic, blue; rivers along the course |
| Roads | Italic, small, brown, along the road |

All labels have a pale halo.

**Placement** is one greedy pass, in rank order:

1. Title, compass and scale bar reserve their boxes first, then place symbols.
2. For a point label, try eight positions round the symbol in a fixed order (right, upper right, above,
   upper left, left, lower left, below, lower right). Take the first that hits no reserved box.
3. If none fits: rank 1 and 2 labels are placed anyway at the first position; lower ranks are dropped.
4. Area names go at the point deepest inside the shape, rotated along its long axis if it is narrow.
5. Line names go on the straightest stretch long enough to hold them, upright as far as possible.
6. An element's `label` field overrides all of this: `{"at": [x, y]}`, `{"rotate": -8}`, `{"show": false}`.

Every dropped or forced label is listed in the render reply and as a `LABEL_DROPPED` or `LABEL_OVERLAP`
finding, so an agent that cannot see the picture can still fix it.

### 6.6 Title, compass, scale bar

- `title.text` and `title.subtitle` are stored strings. The server draws them in a cartouche in the
  built-in lettering. If no title is set, the location's name is used.
- `position` is one of `TOP_LEFT`, `TOP`, `TOP_RIGHT`, `LEFT`, `RIGHT`, `BOTTOM_LEFT`, `BOTTOM`,
  `BOTTOM_RIGHT`, `AUTO` or `NONE`, or `{"at": [x, y]}` in sheet units for the cartouche's centre.
- `AUTO` picks the corner whose box covers the fewest place symbols and the least non-sea area.
- The **scale bar sits inside the cartouche** by default (`scale_bar: "IN_TITLE"`), which leaves one
  thing fewer to place; it can be given its own position or `NONE`. It is computed from the sheet's unit
  and extent and uses a round number.
- `compass` takes the same positions and defaults to `AUTO`, which takes the first free corner after the
  title.
- A subtitle such as "as it stood on Day 200" is the natural home for the date of a dated render; with
  `as_of` set and no subtitle given, the server writes one.
- In the SVG the title is also the document `<title>`, and the subtitle the `<desc>`.

### 6.7 Output

- **SVG** is written to `campaigns/<id>/exports/maps/sheet-<n>-r<revision>-<audience>.svg` and offered as
  an MCP resource. The reply gives the path, the URI and the size.
- **PNG** is returned inline as an image, 1,024 pixels on the long side by default and at most 2,048. With
  `window`, the same pixels cover a smaller area, which is how an agent or a player zooms in.
- **Text mode.** `OUTLINES` (default) draws glyphs as paths. `LIVE_TEXT` writes real `<text>` elements
  with a font stack for clients that want selectable text and accept substitution. PNG always uses
  outlines.
- **Audience.** `PLAYER` (default) leaves out `GM_ONLY` elements before the drawing list is built. Nothing
  hidden reaches the file.
- **Determinism.** The same sheet revision, audience, window, date, width and renderer version give the
  same bytes. This is testable and is what "same look everywhere" rests on.

---

## 7. Checks

`CHECK` and every `PUT` return findings: `{rule, level, keys, message, fix}`. Levels are `WARN`
(contradicts a recorded fact or breaks topology) and `NOTE` (advice). Structural errors are not findings;
they reject the call (5.5). An element's `accept` list silences a rule for that element.

### 7.1 First set: build these with the model

| Rule | Level | Example message |
|------|-------|-----------------|
| `UNPLACED_LOCATION` | NOTE | "Sedge Holm (location:26) lies in this region and is not on the sheet." |
| `DUPLICATE_PLACE` | WARN | "'Wexbridge town' and 'Wexbridge' are at the same point. Mark one `same_as` the other." |
| `PLACE_IN_WATER` | WARN | "Gullhead is in the sea." |
| `NOT_ON_COAST` | WARN | "Dunsay is recorded as coastal and is 4 miles inland." |
| `OFF_LINE` | WARN | "Wexbridge is recorded as on the Ceyne and is 3 miles from it." |
| `WRONG_ORDER_ON_RIVER` | WARN | "Hob's Ford is recorded as upstream of Greyfall and is drawn downstream." |
| `WRONG_SIDE`, `WRONG_BEARING`, `NOT_WITHIN` | WARN | "The Ceyne is recorded as south of the manor; nothing of it lies that way." For a line, test by casting rays from the reference in the stated direction and seeing whether one meets the line. The nearest-point test is wrong for long lines: a river down the east side has its nearest point to the south-east. (found in the prototype) |
| `OPEN_RIVER` | WARN | "The Saltford water ends in open country." |
| `WAY_OVER_WATER` | WARN | "Road 27 crosses the Ceyne with no ford, bridge or ferry near [2.2, 11.9]." Rivers and sea only. A `STREAM` is forded anywhere; including streams produced eleven findings of noise on the country sheet. (found in the prototype) |
| `LONGER_THAN_ROAD` | WARN | "Greyfall to Hob's Ford is 6 road miles and 9 miles apart on the sheet." |
| `MUCH_SHORTER_THAN_ROAD` | NOTE | "Wexbridge to Halsmere is 130 road miles and 62 apart. Check the connection or draw the road longer." |
| `ROAD_ONLY_BY_SEA` | WARN | "Halsmere to Sterncliff is a ROAD and its ends are on different land." |
| `MISSING_POPULATION`, `SIZE_MISMATCH` | NOTE | "Dunmore is drawn with room for about 1,200 buildings; no population is recorded." |
| `LABEL_DROPPED`, `LABEL_OVERLAP` | NOTE | "The label for Tarrant's fold was dropped (collides with Dunmore)." |
| `UNSOURCED` | NOTE | "The stable is marked ESTABLISHED and has no source." |

All of these are point, line and polygon tests on the splined, unroughened geometry.

### 7.2 Settlement and site set: build with that scale

| Rule | Example message |
|------|-----------------|
| `ENTRANCE_NOT_FACING` | "The hall is recorded as facing the square; its long side is toward the chapel." |
| `SIZE_CONTRADICTED` | "The Keeper's wing is recorded as 110 by 60 feet and is drawn 60 by 120." |
| `BUILDING_OVERLAP` | "The barn overlaps the stable." |
| `STREET_THROUGH_WALL` | "Bridge Street crosses the town wall with no gate." |
| `SURFACE_UNSTATED` | "The square has no surface; it is drawn as gravel." |
| `EMPTY_OPEN_SPACE` | "The market has no well, cross or hall." |
| `REGULAR_WALL` | "The town wall is close to a perfect ellipse." |

### 7.3 Life-cycle set: build with section 8

`OVERDUE_WORK`, `BUILT_ON_OCCUPIED`, `UNDATED_CHANGE`, `DRAWING_STALE`.

### 7.4 Not planned

Checks that need terrain height (a river running uphill, forest above the tree line) and checks that need
judgement. They are in the narrator's guidance instead.

---

## 8. Living documents

A map is never finished, and a place either is **designed first** (before the party arrives) or
**recovered after** months of play, as Greyfall and Dunmore were. The second case is why `FACTS` exists.

| Field | Meaning | Greyfall example |
|-------|---------|------------------|
| `status` | `PLANNED`, `FOOTINGS`, `BUILDING`, `STANDING`, `DAMAGED`, `RUINED`, `GONE` | Six cots: `FOOTINGS` |
| `since`, `until` | Game dates the status holds | Footings since Day 184 |
| `due` | When planned work completes | Roofed by Martinmas |
| `replaces`, `extends` | Lineage, by key | A wing added to the hall |

What the tool does with them:

- **Draws as of a date.** `as_of` selects the status that held on that day. Footings are dashed outlines,
  ruins broken outlines; `PLANNED` and `GONE` are not drawn.
- **Changes by small edits.** A `PUT` that changes `status` closes the old period and opens a new one with
  the current game date, or the date given. History is kept.
- **Reports work that is due.** When the clock passes a `due` date, the next call on that sheet returns an
  `OVERDUE_WORK` finding. The GM decides whether it was finished; the tool does not complete work by itself.
- **Keeps accepted work fixed.** Generated houses move aside for a stored building, never the reverse.
- **Shows the difference.** `GET {sheet, changed_since: "Day 150"}` lists what was built, altered or lost.
- **Carries changes between scales** through shared location references: a new mill on the manor's sheet is
  a location, and the country sheet can show it once it has an element there.

Population is dated in the same way, so a town can grow or shrink.

---

## 9. Guidance for the narrator

This text should ship in the `MAPS` manual as a digest. It costs nothing, and an agent that knows the
conventions makes most checks unnecessary. `docs/WORLD_MAP_GENERATION.md` already covers latitude, climate,
coasts and relief in more depth; extend it with what is new here.

### 9.1 Country

- **Water.** Rivers run downhill, join as they go and almost never split, except in a delta or a marsh.
  They meet the sea in a bay or an estuary. Tributaries join at an acute angle pointing downstream. Lakes
  have one outlet. Marsh lies where a river slows.
- **Relief.** Ranges have a grain and foothills; they are not round. Ridges are watersheds: rivers start
  near them and cross only by a gap. Hard coasts make headlands and cliffs, soft ones bays and saltmarsh.
- **Cover.** Forests are large and irregular, bitten into by clearings round settlements and roads. Trees
  stop at an altitude that falls with latitude and exposure (look the figure up; do not quote one from
  memory). Moor and heath take poor, high ground; farmland takes valley floors.
- **Settlement.** Towns stand where something changes: a ford, the head of navigation, a harbour, a
  crossroads, a pass. A market town has villages round it and its nearest rival a day's cart journey off.
- **Roads.** They follow valleys, ridgeways and coasts, bend for fords and passes, avoid marsh, and share
  the easy stretch when two go the same way.
- **Shape.** Nothing regular, nothing evenly spaced. A few large features and many small ones. Leave some
  country unnamed, and mark what you made up as `INVENTED`.

### 9.2 Towns, villages and manors

**What the text says decides how it is drawn.** The server holds this as data and applies it:

| The text says | Give the element |
|---------------|------------------|
| stone square, paved, flagged, cobbled | `surface: COBBLE` or `PAVED` |
| green, common | kind `GREEN` |
| slate, lead, tile, thatch, shingle | `roof` |
| stone, timber, brick | `walls` |
| walled, palisaded, ditched, moated | a `WALL` with `material` |
| ruined, burned, abandoned | `status: RUINED` or `DAMAGED` |
| old, rambling, added to | several `BUILDING` elements at slight angles, not one rectangle |
| on a rise, on a hill | a `HILLS` blob under it; streets that bend with the slope |

**Buildings face what matters.**

- A great house, church, guildhall or inn puts its main door to the square, green or main street. If there
  is a square, the principal buildings stand on it and face it.
- Ordinary houses front the street, with yards and gardens behind.
- A church usually lies east to west, the altar at the east end, in its own yard.
- Stables, barns and kitchens sit behind or beside the house they serve, round a yard, never in front.
- A manor has a sequence: gate, court or square, hall, private rooms beyond, service buildings to one side,
  gardens or orchard on the sheltered side.

**Streets and edges.**

- Main streets run gate to gate and gate to market. They widen at the market and narrow at the gates.
- Lanes are crooked; blocks are irregular; density falls from the centre outward.
- Smelly and noisy trades go downstream and downwind.
- Something stands in every open space: a well, a cross, a tree.
- Outside a gate there is a suburb along the road, with an inn.
- A wall follows the ground and the water. It is rarely a circle or an ellipse.

### 9.3 Size

State the population. The reply gives households, buildings and the area they need; make the outline
about that big.

---

## 10. How an agent uses it

Work in passes. Each pass is one or two calls, and each can be checked before the next.

| Pass | Do | Typical size |
|------|----|--------------|
| 1 | `FACTS` for the location. Read what is fixed. Search the chronicle for spoken positions. | 1 to 3 reads |
| 2 | `SHEET`: scale, unit, origin, extent, title. | 400 characters |
| 3 | `PUT` the places, with their facts. | 28 places: about 3,500 characters |
| 4 | `PUT` coasts, islands, lakes and rivers. | about 1,500 characters |
| 5 | `PUT` roads by `via`, with a `connection_ref` each. | 40 roads: about 5,000 characters, two calls |
| 6 | `PUT` cover and relief, as outlines or blobs. Mark what is invented. | about 2,500 characters |
| 7 | `CHECK`. Fix the warnings. | one read, one small `PUT` |
| 8 | `render_map` and look at the preview. Zoom with `window` where it is crowded. Fix labels with `label`. | 1 to 3 renders |
| 9 | `SHEET {status: "LIVE"}`. | one call |

Measured in the prototype, as complete payloads in this form:

| Sheet | Elements | Characters | `PUT` calls at 40 elements each |
|-------|----------|------------|---------------------------------|
| Greyfall country, 130 by 105 miles | 127 | 17,142 | 4 |
| Dunmore, city | 56 | 7,284 | 2 |
| Greyfall Manor | 60 | 9,216 | 2 |

So a country map is about ten calls in all. The same map in 0.3.0 took one 22,440-character call, three
replies near 100,000 characters each, and a script, and it could not be revised afterwards.

A minimum useful sheet is passes 2 to 5: places, one coast, one river and the roads already give a map
that reads.

**An agent that cannot see images** relies on three things: the findings (including dropped labels), the
render summary, and `DESCRIBE`, which answers "what lies along the river road" in prose:

```text
The river road follows the Ceyne south-east from Greyfall: three miles to Hollins Reach, then twelve more
through open valley to the Crossed Keys. Wexbridge and its bridge lie nine miles on. Below the town the
road leaves the river for the salt flats and reaches the Narrows ferry after ten miles. Woods close in on
the east side between the Keys and Wexbridge.
```

**For a town or a manor** the passes are the same with different kinds: walls and gates; squares and
greens; main streets; districts with a density; the named buildings with `use`, `roof` and `faces`; then
check, render and look.

---

## 11. Acceptance

A build is good enough when all of the following hold for campaign 2.

1. **Authoring.** An agent given only the `MAPS` manual and `SCHEMA` produces the Greyfall country sheet in
   15 calls or fewer, with no call over 8,000 characters, no reply over 8,000, and no script.
2. **Facts.** `FACTS` for `location:6` reports the Keeper's wing as 110 by 60 feet and lists the saved
   tactical map.
3. **Checks.** With the river drawn east of the manor and a `side_of` fact saying south, `CHECK` reports
   `WRONG_SIDE`. With a road drawn across the creek, it reports `WAY_OVER_WATER`. With both Wexbridge
   locations placed, it reports `DUPLICATE_PLACE` until one is marked `same_as`.
4. **Sameness.** Rendering the same sheet twice gives identical SVG bytes. The PNG and a rasterisation of
   the SVG agree within a small tolerance. A text-only client gets the same SVG file as any other.
5. **Lettering.** The SVG contains no `<text>` in the default mode, shows the same on a machine with no
   fonts installed, and carries each label's string as metadata.
6. **Title.** Changing `title.position` moves the cartouche and nothing else. `AUTO` does not cover a
   place symbol.
7. **Zoom.** A `window` of six miles round Greyfall shows the manor, the wood, the Rudds' fold, the bend,
   Hollins Reach and Hob's Ford with separate, legible labels.
8. **Audience.** A `GM_ONLY` element is absent from the `PLAYER` SVG, including its metadata.
9. **Living.** Setting six cots from `FOOTINGS` to `STANDING` on a later day changes a render `as_of` after
   that day and not one before it. Editing a road while a journey is on it leaves the journey valid.
10. **Sizes.** No `world_map` reply in the test suite exceeds its budget.
11. **Locality.** Adding one building to a town of 1,500 generated houses moves no house and changes
    none further from the building than its own size plus two lots. Enlarging one wood on a country sheet
    leaves every stamp outside that wood byte-identical. Changing one district's density changes no house
    outside that district.

The session's coordinates are in `docs/examples/region.py`, in miles from Greyfall, and can seed the test
fixture.

---

## 12. Order of work

**Phase 0, in 0.3.1: stop the pain in the existing REGION flow.** Small, no new model.

1. `REVISE` returns an acknowledgement, not the proposal.
2. `map_play:CONTEXT` on a region gives a real summary and pages the rest.
3. The region format and one worked example are in the `MAPS` manual.
4. `PUBLISH` on a region says plainly that it is final.
5. `render_map` takes a window, and its "too complex" error names a size that works.
6. `REVISE` accepts `source_path` to a file of changes.
7. A preview says how many items it skipped as drafts.
8. The narrator's guidance (section 9) goes into the manual.

**Phase 1: country and near-country sheets.** This is the core and should ship together.

- Sheets, elements, kinds for places, water, ways, cover and relief; geometry forms; facts.
- `SCHEMA`, `FACTS`, `SHEET`, `PUT`, `REMOVE`, `GET`, `CHECK`, `DESCRIBE`.
- The cartographer, the drawing list, both writers, `atlas-1` for those kinds, lettering, labels, title,
  compass, scale bar, file and resource output.
- The first set of checks.
- Travel reads `LIVE` sheets: a journey's position is a fraction along the road bound by `connection_ref`,
  and roadside terrain comes from the cover the road passes through.
- Conversion of existing regions (section 13).

Done when acceptance items 1 to 8 and 10 pass.

**Phase 2: towns and manors.**

- Town fabric and building kinds; `rect`; generated houses, suburbs, orchards, fields; pinning.
- Population arithmetic and its checks; the settlement set of checks.
- `atlas-1` for those kinds.

Done when the Dunmore and Greyfall Manor examples can be authored in about a dozen calls each and their
known faults (section 9.2 conventions) are reported by `CHECK` when reintroduced.

**Phase 3: living documents.**

- Status and dates, `as_of`, history, `changed_since`, the life-cycle checks.

Done when acceptance item 9 passes.

**Later, if wanted:** a second style; per-attribute visibility; export of geometry as GeoJSON for agents
that want to draw something else (clearly labelled as not the canonical picture).

---

## 13. Bringing existing campaigns across

- A 0.3.0 region, draft or published, converts element by element: features become elements with their
  geometry as `path` or `outline` in `STRAIGHT` mode, places keep their location references, roads keep
  their connection references. Converted elements are marked `ASSUMED`.
- Items flagged `DRAFT_APPROXIMATION` (the spoke layout of a legacy draft) are **not** converted. They
  appear in `FACTS` as unplaced locations with their distance table, which is what they really are.
  (skip rule checked: `MapAuthoringService.java:1124-1131`)
- The clock, positions and party knowledge are untouched, as `docs/MAP_FORMAT.md` already requires.

---

## 14. Risks and open questions

| Risk | Mitigation |
|------|------------|
| The built-in style does not look good enough. | It is the one place where effort is open-ended. Fix the palette and symbols from the examples, add golden-image tests, and accept "clean and consistent" before "beautiful". |
| SVG and PNG drift apart. | One drawing list; four primitives; a test that compares the two. |
| Labels crowd badly. | Greedy rule, ranks, `window` zoom, agent overrides, and a report of every drop. |
| Agents get coordinates wrong. | Small signed numbers from a named origin, `via` by place key, facts that are checked, a preview, and plain-word findings. |
| Replies grow again. | Budgets in tests (acceptance 10). |
| Scope creeps back toward a solver or extra styles. | Section 1's "not being built" table. |
| The font's licence. | Confirm before bundling; ship the notice. |
| Generated houses change between releases. | Renders name their renderer and style version; anything play touched is pinned. |

Open questions for the user:

1. `world_map` as a new tool (recommended), or more actions on `map_preparation`?
2. Is the 0.3.0 raster region render removed once Phase 1 ships, or kept as a fallback?
3. Should facts be settable on locations from Day 1 through `world_travel` (recommended), or only on sheets?
4. Which font, and is a second face wanted for titles?
5. Should Phase 0 ship at all if Phase 1 follows soon? Items 1, 3, 4 and 8 are worth it on their own.

---

## 15. Feasibility prototype

To test whether this design can work, the author wrote a parameterised renderer and drove it with the
three example maps expressed as API payloads. It is in `docs/examples/proto`:

| File | What it is |
|------|------------|
| `atlas.py` | The cartographer: about 400 lines of Python. Takes `{"sheet": ..., "elements": [...]}` in the form of section 5.3 and writes an SVG, using only fills, strokes and stamps, in the fixed drawing order of section 6.2. Also runs four checks. |
| `examples.py` | Builds the three sheets, renders them, runs the checks on correct and deliberately broken variants, and measures what edits change. `python examples.py` reproduces everything below in about seven seconds. |
| `greyfall-country.json`, `dunmore.json`, `greyfall-manor.json` | The payloads. |
| `*.svg` | The renders, including `dunmore-with-church.svg`, `dunmore-with-lane.svg`, `dunmore-thinned.svg` and two close-ups, `dunmore-zoom-before.svg` and `dunmore-zoom-after.svg`. |

### 15.1 What it showed

**One renderer and one style can draw all three scales** from small declarative payloads. Country, town
and manor come out recognisably in the same hand, with a title cartouche and compass placed by rule.

**Edits are local.** Dunmore has 1,618 generated houses.

| Edit | Payload | Houses removed | Added | Moved | Furthest change from the edit |
|------|---------|----------------|-------|-------|-------------------------------|
| Add a large church and a churchyard in Low Town | 2 elements, 432 characters | 67 | 0 | 0 | 118 yards (the churchyard is about 180 yards long) |
| Then add a lane in High Town | 1 element | 10 | 15 | 0 | 77 yards |
| Then set High Town to low density | 1 field | 237 | 3 | 0 | inside High Town only |

On the country sheet, enlarging one wood changed 3 of 308 lines of the SVG: the wood's outline and its two
groups of stamps. No other tree, wave or hill moved.

**The checks are plain geometry, and they find real things.** Run on the author's own drawings:

- `PLACE_IN_WATER`: the Narrows ferry, placed at the shore, ended up in the sea once the coast was
  roughened. This confirms the snapping rule of section 4.4: a coastal place must become a control point of
  the coast.
- `WAY_OVER_WATER`: two real omissions. The drovers' road crosses the Ceyne near the Brenn house with no
  ford, and the river road crosses it below Wexbridge with no bridge.
- `DUPLICATE_PLACE` fired when the `same_as` fact was removed from the second Wexbridge.
- `WRONG_SIDE` fired when the river was moved to the east side of the manor, which is the mistake the
  author actually made in the session. It did not fire at first; see below.

**Two rules had to change**, and sections 7.1 and 4.4 now say so:

- "On which side" cannot be judged by the nearest point of a long line. Ray casting works.
- Streams must be left out of the crossing check, or it drowns in noise.

**Labels.** The greedy rule placed all but three labels on the country sheet and reported the three it
dropped (the Ram, the ferry-house, Tarrant's fold, all within three miles of Dunmore or Greyfall). The
report is what an agent needs; the fix is a `label` override or a closer sheet.

### 15.2 What it does not show

- **Text is live SVG text**, not glyph outlines, and label widths are estimated. D5 is untested.
- **There is no raster writer.** D3 and D4 are respected (the SVG uses no filters, gradients or clip paths)
  but the second writer does not exist.
- **Snapping, facts other than `side_of` and `same_as`, `as_of`, `FACTS`, `DESCRIBE` and the size rules** are
  not implemented.
- **The style needs work.** Field strips run under the river and the title on the manor sheet, woods are
  heavy at manor scale, road names are placed crudely, and nothing was tuned. It was checked only as small
  browser screenshots.
- **Conflict resolution can cascade one step**: removing a lot can let a neighbour appear that was crowded
  out. The measurements above include that effect and it stayed local, but it is not proven bounded.
- **Performance** was not an issue in Python (sixteen renders in seven seconds) and will not be in Java.

### 15.3 What an implementer should take from it

- Port the structure, not the code: `Atlas.render` is the drawing order, `fabric` is the locality rule,
  `lattice` and `rough` are the two hash-based generators, `build_sea` is the coastline rule of D9,
  `point_label` is the greedy pass, `furniture` is the title rule.
- Keep `examples.py` as a regression test: its edit measurements are acceptance item 11.

---

## Appendix A. Evidence from the session

### A.1 What blocked authoring in 0.3.0

| Problem | Mark |
|---------|------|
| The region format is not reachable from the client. It exists in `docs/MAP_FORMAT.md` and the source only; the `MAPS` manual and `rpg://maps/catalog` say nothing about regions. | seen |
| `map_play:CONTEXT` on the draft with `detail: FULL` returned 96,011 characters. Each `REVISE` returned about 99,000. All were spilled to files by the client. | seen |
| The staged legacy draft renders as an empty green sheet, with no message that every item is `DRAFT_APPROXIMATION` and so skipped. | seen; skip rule checked at `MapAuthoringService.java:1124-1131` |
| The staged layout places everything on 60 degree spokes with children on their parents, on a 200 by 185 mile sheet for a country of about 130 by 105. | seen; reported at `WorldMapPreparation.java:143-262` |
| A published region refuses `REVISE`. | checked: `MapAuthoringService.java:91-93` |
| `CORRECT_GEOMETRY` rejects REGION maps. | reported: `MapAuthoringService.java:1821-1822` |
| Nothing warns that publishing a region is final. | seen |
| `render_map` fails at 2,048 pixels on this sheet with no hint of a workable size; 1,280 worked. | seen; message at `MapRenderer.java:791` |
| The only distance rule compares a supplied `distance_miles` with the saved one. Nothing compares geometry with distances. | reported: `MapAuthoringService.java:621-638` |

### A.2 Defects in the 0.3.0 region render

| Defect | Mark |
|--------|------|
| Places marked `hidden: true` on their feature were still drawn and labelled. The renderer does test `hidden` on features (checked: `MapRenderer.java:79, 215`), so the cause is elsewhere and **not established**. The text result listed several places twice, which suggests a second pass from the room list or from automatic `place-N` features (`MapAuthoringService.java:1011`). | seen |
| The workaround was to set the room's `point_ft` to `null`, which `REVISE` accepts. | seen |
| Sea routes are drawn as brown roads across water. | seen |
| A river named "The Ceyne" got no label; a trail got one. | seen |
| Marsh and hills fill in near-identical grey; hill symbols are sparse. | seen |
| All labels share one size; near Greyfall they stack eight deep on leader lines; long names are cut with an ellipsis. | seen |
| The label font is a 5-pixel bitmap, capitals only. | checked: `MapRenderer.java:28, 1227-1232` |
| `width_ft` is clamped to 3 to 128 pixels, so every path is 3 pixels wide at region scale. | reported |
| A feature given as `geometry: {type, coordinates}` validates but is not drawn; MULTIPOLYGON validates and is never rendered. | reported |
| `generate_layout: true` on a REGION silently rewrites its stage to `SCENE`. | reported: `MapAuthoringService.java:1660-1716` |

### A.3 Facts about the server that the design relies on

| Fact | Mark |
|------|------|
| No `java.awt`, `javax.imageio` or `BufferedImage` anywhere under `src/main`. Rendering uses the server's own canvas and `PngCodec.java`. | checked |
| The server is built as a GraalVM native image. | checked: `pom.xml` |
| Exports are written under `campaigns/<id>/exports` inside the data directory. | checked: `MapBundleService.java:148-155` |
| MCP resources are already served (`rpg://protocol/guide`, `rpg://maps/catalog`). | checked: `RpgResources.java:58-70` |
| A journey's position is saved as a fraction along a connection. | seen in the `MOVE_PARTY` result (`leg_fraction`) |

### A.4 Legacy data problems in campaign 2, useful as test cases

- "Wexbridge town" (location:8) and "Wexbridge" (location:18) are one place; so are "The ferry-house at
  Gant's Bend" (location:16) and "The ruined ferry-house at the bend" (location:34).
- The Crossed Keys is 1 mile from Wexbridge on one connection and 12 on another.
- Greyfall to the Chalk is 28 miles and the Chalk to Stone Cross 34, yet Stone Cross is "a day east" of
  Greyfall and the Chalk is north-west.
- Halsmere to Sterncliff is a ROAD of 88 miles that can only be sailed; Sterncliff to Caldmere is a RIVER
  edge between two sea coasts.

### A.5 Other findings, one ticket each

- `session:BOOTSTRAP` returned 71,758 characters against its own `chars_target` of 48,000 and reported
  68,101 used; it overflowed the client. (seen)
- `character:MEMBERSHIP` returns the whole party with every member's wants on each call. (seen)
- `chronicle:QUERY_MEMORIES` returned the same few CRITICAL events for unrelated `focus` texts; `focus`
  does not appear to rank by relevance. (seen)
- On load, two separated companions and two active ones were all recorded in one room, the Day 1 story
  beat was still AVAILABLE and two long-finished quests were still ACCEPTED. (seen)
- `world_travel:MOVE_PARTY` refused a party whose recorded rooms differed inside one building; a GM
  override was needed to leave the house together. Rooms of one site should count as one origin. (seen)

### A.6 Logs

- The server log for the session held four INFO lines: start-up and "Opening RPG database". It recorded
  nothing about the refused move, the render failure, the GM override or the oversized results. A WARN
  line for refusals, overrides and over-budget responses would make it useful for review. (seen)
- The client-side MCP log held 93 entries and two tool failures, both expected. (seen)
- `~/.rpg-mcp/logs` held 76 files and is not pruned; `~/.rpg-mcp/rpg-mcp-server.log` was a stale 0.2.0
  file. (seen)
- Four processes of the retired hand-registered build were still running from sessions opened on 22 to
  26 November, on the same database. (seen)

## Appendix B. The example files

In `docs/examples`. All were made in the session by throwaway scripts and checked only as small browser
screenshots. They came first and are hand-drawn in code; the parameterised prototype that followed is in
`docs/examples/proto` and is described in section 15.

| File | What it is | Known faults |
|------|------------|--------------|
| `greyfall-fantasy-map.svg`, `fantasy.py`, `region.py` | Country map, 130 by 105 miles. `region.py` holds the coordinates in miles from Greyfall. | Labels crowd near Dunmore. Most woods, the eastern downs, the southern hills and eight streams are invented. Hills and woods read as separate patches. |
| `dunmore-city-map.svg`, `city.py` | City plan with about 1,200 generated buildings. | The wall is a plain ellipse. No population is recorded, so the building count is arbitrary. South Gate, West Bridge, the street names and the two district names are invented. |
| `greyfall-manor-map.svg`, `manor.py` | Manor plan at about one pixel to a foot, second version. | Every size except the Keeper's wing is assumed, as are the west range, kitchen, stable, brewhouse, north postern and the surface of the square. The script header lists established against assumed. |

What they show:

- The agent's real input was small: about 25 lines of facts and shapes per map. The rest of each script is
  drawing code that every agent would otherwise rewrite, which is the case for D1.
- The first manor plan put the river on the wrong side because an older drawing was not consulted, which is
  the case for `FACTS` and for `WRONG_SIDE`.
- Hand-set label offsets do not scale, which is the case for D12.
- They use a turbulence filter and blurred shadows, which D4 rules out. The built-in style should reach a
  similar feel with flat colour and stamps.

## Appendix C. Considered and set aside

| Idea | Outcome |
|------|---------|
| A relation solver that proposes positions and reports what moved | Dropped (section 1). Facts are checked instead. |
| Shape in two tiers with a tolerance between coarse and refined outline | Replaced by control points plus draw-time roughening, which needs no tolerance rule. |
| Certainty per fact (`EXACT`, `APPROXIMATE`, `RUMOUR`) | Folded into `origin` on elements. Could return if rumours need drawing differently. |
| `min_scale` per element for zoom levels | Replaced by separate sheets per scale tied by location, plus `window`. |
| Three levels of creative control, the third being "draw it yourself" | Dropped as a normal route (D1). A geometry export may come later, labelled as not canonical. |
| Automatic completion of work when a due date passes | Changed to a finding; the GM decides. |
| A `render_svg` helper so agents can see their own drawings | Not needed once the server draws. |
| Improving the raster region style with more materials and glyphs | Dropped (D2). |
