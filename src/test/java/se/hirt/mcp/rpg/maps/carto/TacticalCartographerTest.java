/*
 * Copyright (C) 2026 Marcus Hirt
 *
 * This software is free:
 *
 * Redistribution and use in source and binary forms, with or without
 * modification, are permitted provided that the following conditions
 * are met:
 *
 * 1. Redistributions of source code must retain the above copyright
 *    notice, this list of conditions and the following disclaimer.
 * 2. Redistributions in binary form must reproduce the above copyright
 *    notice, this list of conditions and the following disclaimer in the
 *    documentation and/or other materials provided with the distribution.
 * 3. The name of the author may not be used to endorse or promote products
 *    derived from this software without specific prior written permission.
 *
 * THIS SOFTWARE IS PROVIDED BY THE AUTHOR ``AS IS'' AND ANY EXPRESSED OR
 * IMPLIED WARRANTIES, INCLUDING, BUT NOT LIMITED TO, THE IMPLIED WARRANTIES
 * OF MERCHANTABILITY AND FITNESS FOR A PARTICULAR PURPOSE ARE DISCLAIMED.
 * IN NO EVENT SHALL THE AUTHOR BE LIABLE FOR ANY DIRECT, INDIRECT,
 * INCIDENTAL, SPECIAL, EXEMPLARY, OR CONSEQUENTIAL DAMAGES (INCLUDING, BUT
 * NOT LIMITED TO, PROCUREMENT OF SUBSTITUTE GOODS OR SERVICES; LOSS OF USE,
 * DATA, OR PROFITS; OR BUSINESS INTERRUPTION) HOWEVER CAUSED AND ON ANY
 * THEORY OF LIABILITY, WHETHER IN CONTRACT, STRICT LIABILITY, OR TORT
 * (INCLUDING NEGLIGENCE OR OTHERWISE) ARISING IN ANY WAY OUT OF THE USE OF
 * THIS SOFTWARE, EVEN IF ADVISED OF THE POSSIBILITY OF SUCH DAMAGE.
 */
package se.hirt.mcp.rpg.maps.carto;

import org.junit.jupiter.api.Test;
import se.hirt.mcp.rpg.maps.AssetService;
import se.hirt.mcp.rpg.maps.MapArchitectureLinter;
import se.hirt.mcp.rpg.maps.MapLayoutHelpers;
import se.hirt.mcp.rpg.maps.MapRenderer;
import se.hirt.mcp.rpg.maps.PngCodec;
import se.hirt.mcp.rpg.maps.SceneService;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * End-to-end visual showcase and determinism tests for {@link TacticalCartographer} and
 * {@link TacticalProps}, covering multi-floor inn architecture, orthogonal wood/stone finishes,
 * prop variants, overland biome roadside encounters, SVG {@code <clipPath>}/{@code <pattern>}
 * emission, {@code last_known} ghosting and {@code life_state} tokens.
 */
class TacticalCartographerTest {

	@Test
	void rendersMultiFloorGoldenStagInnDeterministically() throws Exception {
		Path outDir = Path.of("target", "tactical-showcase");
		Files.createDirectories(outDir);
		var renderer = new MapRenderer();

		Map<String, Object> inn = goldenStagInn();
		List<MapArchitectureLinter.LintNote> lint = MapArchitectureLinter.lint(inn);
		assertTrue(lint.isEmpty(), () -> "Expected zero architectural lint notes on Golden Stag Inn v2, got: " + lint);

		// Ground floor (Taproom, Kitchen & Backroom, Coaching Yard)
		var ground = renderer.render(inn, Map.of("level", 0, "max_pixels", 1120, "format", "BOTH"));
		var groundAgain = renderer.render(inn, Map.of("level", 0, "max_pixels", 1120, "format", "BOTH"));
		assertArrayEquals(ground.png(), groundAgain.png());
		assertEquals(ground.svg(), groundAgain.svg());
		assertTrue(ground.svg().startsWith("<?xml"));
		assertFalse(ground.svg().contains("<text"));
		assertEquals(TacticalCartographer.RENDERER_VERSION, ground.transform().get("renderer_version"));
		Files.write(outDir.resolve("inn-ground.png"), ground.png());
		Files.writeString(outDir.resolve("inn-ground.svg"), ground.svg(), StandardCharsets.UTF_8);

		// Upper floor (Aligned Stair Landing, Stag Suite, Traveler's Rooms, Common Bunkroom)
		var upper = renderer.render(inn, Map.of("level", 1, "max_pixels", 1024, "format", "BOTH"));
		Files.write(outDir.resolve("inn-upper.png"), upper.png());
		Files.writeString(outDir.resolve("inn-upper.svg"), upper.svg(), StandardCharsets.UTF_8);

		// Cellar (Damp-stone Ale & Mead Vault aligned under kitchen)
		var cellar = renderer.render(inn, Map.of("level", -1, "max_pixels", 960, "format", "BOTH"));
		Files.write(outDir.resolve("inn-cellar.png"), cellar.png());
		Files.writeString(outDir.resolve("inn-cellar.svg"), cellar.svg(), StandardCharsets.UTF_8);

		assertTrue(ground.png().length > 10_000);
		assertTrue(upper.png().length > 10_000);
		assertTrue(cellar.png().length > 10_000);
	}

	@Test
	void rendersPropFinishesAndVariantsShowcase() throws Exception {
		Path outDir = Path.of("target", "tactical-showcase");
		Files.createDirectories(outDir);

		Map<String, Object> gallery = propFinishesAndVariantsShowcase();
		var res = TacticalCartographer.render(gallery, Map.of("max_pixels", 1200));
		var resAgain = TacticalCartographer.render(gallery, Map.of("max_pixels", 1200));
		assertArrayEquals(res.png(), resAgain.png());
		assertEquals(res.svg(), resAgain.svg());
		Files.write(outDir.resolve("props-showcase.png"), res.png());
		Files.writeString(outDir.resolve("props-showcase.svg"), res.svg(), StandardCharsets.UTF_8);
		assertTrue(res.png().length > 15_000);
	}

	@Test
	void rendersOverlandBiomeRoadsideEncounters() throws Exception {
		Path outDir = Path.of("target", "tactical-showcase");
		Files.createDirectories(outDir);

		var desert = TacticalCartographer.render(desertOasisRoadside(), Map.of("max_pixels", 960));
		var tundra = TacticalCartographer.render(tundraPassRoadside(), Map.of("max_pixels", 960));
		var ashland = TacticalCartographer.render(ashlandCrossingRoadside(), Map.of("max_pixels", 960));

		Files.write(outDir.resolve("roadside-desert.png"), desert.png());
		Files.write(outDir.resolve("roadside-tundra.png"), tundra.png());
		Files.write(outDir.resolve("roadside-ashland.png"), ashland.png());

		assertFalse(Arrays.equals(desert.png(), tundra.png()));
		assertFalse(Arrays.equals(tundra.png(), ashland.png()));
		assertTrue(desert.png().length > 10_000);
		assertTrue(tundra.png().length > 10_000);
		assertTrue(ashland.png().length > 10_000);
	}

	@Test
	void clipGroupTextureFillLastKnownAndLifeStatesWorkAcrossSvgAndPng() {
		// 1. ClipGroup emits <clipPath> in SVG and clips raster pixels cleanly
		Map<String, Object> clipped = Map.of("bounds_ft", List.of(0, 0, 20, 20), "rooms",
				List.of(Map.of("rect_ft", List.of(0, 0, 20, 20), "material", "OAK")), "objects",
				List.of(Map.of("key", "partial-bar", "prop", "bar_counter", "finish", "MAHOGANY", "observed_rects_ft",
						List.of(List.of(0, 10, 5, 5), List.of(5, 10, 5, 5)))));
		var clippedRes = TacticalCartographer.render(clipped, Map.of("max_pixels", 300));
		assertTrue(clippedRes.svg().contains("<clipPath"), "ClipGroup must emit SVG <clipPath>");

		// 2. TextureFill emits <pattern> with embedded PNG data URI
		var tile = new AssetService.Texture(
				new PngCodec.Raster(2, 2, new int[] {0xffb84a32, 0xffd8b272, 0xffd8b272, 0xffb84a32}), 4.0);
		Map<String, Object> textured = Map.of("bounds_ft", List.of(0, 0, 20, 20), "rooms",
				List.of(Map.of("rect_ft", List.of(0, 0, 20, 20), "material", "asset:7")));
		var texRes = TacticalCartographer.render(textured, Map.of("max_pixels", 201), Map.of("asset:7", tile), true);
		assertTrue(texRes.svg().contains("<pattern"), "TextureFill must emit SVG <pattern>");
		assertTrue(texRes.svg().contains("data:image/png;base64,"), "TextureFill pattern embeds PNG tile");

		// 3. last_known prop visually ghosts compared to live prop
		Map<String, Object> liveChest = Map.of("bounds_ft", List.of(0, 0, 20, 20), "rooms",
				List.of(Map.of("rect_ft", List.of(0, 0, 20, 20), "material", "STONE")), "objects",
				List.of(Map.of("key", "c1", "prop", "chest", "finish", "MAHOGANY", "position_ft", List.of(10, 10))));
		Map<String, Object> ghostChest = Map.of("bounds_ft", List.of(0, 0, 20, 20), "rooms",
				List.of(Map.of("rect_ft", List.of(0, 0, 20, 20), "material", "STONE")), "objects",
				List.of(Map.of("key", "c1", "prop", "chest", "finish", "MAHOGANY", "position_ft", List.of(10, 10),
						"last_known", true)));
		var livePng = TacticalCartographer.render(liveChest, Map.of("max_pixels", 201, "show_labels", false)).png();
		var ghostPng = TacticalCartographer.render(ghostChest, Map.of("max_pixels", 201, "show_labels", false)).png();
		assertFalse(Arrays.equals(livePng, ghostPng), "last_known props must render muted/ghosted");

		// 4. DEAD / DYING life_state tokens render distinctly from ALIVE
		Map<String, Object> aliveScene = Map.of("bounds_ft", List.of(0, 0, 20, 20), "rooms",
				List.of(Map.of("rect_ft", List.of(0, 0, 20, 20), "material", "STONE")), "actors", List.of(Map.of("name",
						"Guard", "side", "HOSTILE", "position_ft", List.of(10, 10), "life_state", "ALIVE")));
		Map<String, Object> deadScene = Map.of("bounds_ft", List.of(0, 0, 20, 20), "rooms",
				List.of(Map.of("rect_ft", List.of(0, 0, 20, 20), "material", "STONE")), "actors", List.of(Map.of("name",
						"Guard", "side", "HOSTILE", "position_ft", List.of(10, 10), "life_state", "DEAD")));
		Map<String, Object> dyingScene = Map.of("bounds_ft", List.of(0, 0, 20, 20), "rooms",
				List.of(Map.of("rect_ft", List.of(0, 0, 20, 20), "material", "STONE")), "actors", List.of(Map.of("name",
						"Guard", "side", "HOSTILE", "position_ft", List.of(10, 10), "life_state", "DYING")));
		var alivePng = TacticalCartographer.render(aliveScene, Map.of("max_pixels", 201, "show_labels", false)).png();
		var deadPng = TacticalCartographer.render(deadScene, Map.of("max_pixels", 201, "show_labels", false)).png();
		var dyingPng = TacticalCartographer.render(dyingScene, Map.of("max_pixels", 201, "show_labels", false)).png();
		assertFalse(Arrays.equals(alivePng, deadPng));
		assertFalse(Arrays.equals(alivePng, dyingPng));
		assertFalse(Arrays.equals(deadPng, dyingPng));
	}

	// =========================================================================
	// Showcase Scene Fixtures
	// =========================================================================

	/**
	 * Multi-floor walled coaching inn showcasing realistic architecture, relational wall/corner
	 * anchors, stacked chimneys, single-story slate/shingle roofs visible from the upper floor,
	 * roofed stable, detached privy, King's Road frontage, and zero architectural lint warnings.
	 */
	private static Map<String, Object> goldenStagInn() {
		var inn = new LinkedHashMap<String, Object>();
		inn.put("name", "The Golden Stag Inn");
		inn.put("kind", "SCENE");
		inn.put("stage", "SCENE");
		inn.put("levels", List.of(-1, 0, 1));
		inn.put("illumination", "DIM");
		inn.put("bounds_ft", List.of(0, 0, 70, 55));

		inn.put("rooms", List.of(
				// Level 0: Road frontage + Main 2-story Taproom + Single-story Kitchen/Larder wing + Walled Yard, Stable & Privy
				Map.of("key", "road-front", "name", "King's Road", "level", 0, "rect_ft", List.of(0, 0, 70, 10),
						"material", "GRASS", "outdoor", true, "enclosed", false, "illumination", "BRIGHT"),
				Map.of("key", "taproom", "name", "Taproom", "level", 0, "rect_ft", List.of(0, 10, 40, 35), "material",
						"OAK", "illumination", "DIM"),
				Map.of("key", "larder", "name", "Larder", "level", 0, "rect_ft", List.of(0, 45, 15, 10), "material",
						"ROUGH_STONE", "roof", "SLATE", "illumination", "DIM"),
				Map.of("key", "kitchen", "name", "Kitchen", "level", 0, "rect_ft", List.of(15, 45, 25, 10), "material",
						"STONE", "roof", "SLATE", "illumination", "DIM"),
				Map.of("key", "yard", "name", "Coaching Yard", "level", 0, "rect_ft", List.of(40, 10, 30, 45),
						"material", "COBBLESTONE", "outdoor", true, "illumination", "BRIGHT"),
				Map.of("key", "stable", "name", "Stable", "level", 0, "rect_ft", List.of(45, 40, 25, 15), "material",
						"EARTH", "roof", "SHINGLE", "illumination", "DIM"),
				Map.of("key", "privy", "name", "Privy", "level", 0, "rect_ft", List.of(65, 10, 5, 10), "material",
						"WOOD", "roof", "SHINGLE", "illumination", "DIM"),

				// Level 1: Strictly aligned over the 2-story main block [0, 10, 40, 35] with a 5 ft corridor
				Map.of("key", "upper-hall", "name", "Upper Hall", "level", 1, "rect_ft", List.of(15, 25, 25, 5),
						"material", "OAK", "illumination", "DIM"),
				Map.of("key", "stag-suite", "name", "Stag Suite", "level", 1, "rect_ft", List.of(0, 25, 15, 20),
						"material", "MAHOGANY", "illumination", "DIM"),
				Map.of("key", "west-room", "name", "West Chamber", "level", 1, "rect_ft", List.of(0, 10, 15, 15),
						"material", "OAK", "illumination", "DIM"),
				Map.of("key", "office", "name", "Innkeeper's Office", "level", 1, "rect_ft", List.of(15, 30, 10, 15),
						"material", "WALNUT", "illumination", "DIM"),
				Map.of("key", "east-room", "name", "Courtyard Room", "level", 1, "rect_ft", List.of(25, 30, 15, 15),
						"material", "SPRUCE", "illumination", "DIM"),
				Map.of("key", "bunkroom", "name", "Drovers Bunkroom", "level", 1, "rect_ft", List.of(15, 10, 25, 15),
						"material", "SPRUCE", "illumination", "DIM"),

				// Level -1: Damp-stone Ale & Mead Cellar aligned beneath Kitchen & NE Taproom
				Map.of("key", "cellar", "name", "Ale & Mead Cellar", "level", -1, "rect_ft", List.of(15, 35, 25, 20),
						"material", "DAMP_STONE", "illumination", "DARK")));

		// Earth soil planter patch in SE yard corner so the autumn oak grows in real soil, plus King's Road ribbon
		inn.put("terrain",
				List.of(Map.of("key", "tree-bed", "level", 0, "rect_ft", List.of(56, 11, 8, 8), "material", "GRASS")));
		inn.put("roads", List.of(Map.of("key", "kings-road", "level", 0, "kind", "ROAD", "width_ft", 8.0, "path_ft",
				List.of(List.of(0, 5), List.of(25, 4.8), List.of(52, 5.4), List.of(70, 5)))));

		inn.put("doors", List.of(
				// Level 0 doors & double-leaf carriage/stable gates
				door(0, "front-door", 15, 10, 20, 10, "CLOSED"), door(0, "kitchen-door", 15, 45, 20, 45, "OPEN"),
				door(0, "larder-door", 15, 48, 15, 53, "CLOSED"), door(0, "tap-yard-door", 40, 20, 40, 25, "OPEN"),
				door(0, "kitchen-yard-door", 40, 48, 40, 53, "OPEN"),
				Map.of("key", "carriage-gate", "level", 0, "kind", "GATE", "from_ft", List.of(48, 10), "to_ft",
						List.of(58, 10), "state", "OPEN"),
				Map.of("key", "stable-doors", "level", 0, "kind", "DOUBLE", "from_ft", List.of(52, 40), "to_ft",
						List.of(60, 40), "state", "OPEN"),
				door(0, "privy-door", 65, 13, 65, 17, "CLOSED"),
				// Level 1 doors opening cleanly off the 5 ft Upper Hall
				door(1, "suite-door", 15, 25, 15, 30, "LOCKED"), door(1, "west-door", 15, 18, 15, 23, "CLOSED"),
				door(1, "office-door", 18, 30, 23, 30, "LOCKED"), door(1, "east-door", 28, 30, 33, 30, "CLOSED"),
				door(1, "bunk-door", 25, 25, 30, 25, "OPEN")));

		inn.put("connections", List.of(
				// Circulation edges for linter graph verification
				Map.of("key", "c-front", "from", "road-front", "to", "taproom", "from_ft", List.of(15, 10), "to_ft",
						List.of(20, 10)),
				Map.of("key", "c-kit", "from", "taproom", "to", "kitchen", "from_ft", List.of(15, 45), "to_ft",
						List.of(20, 45)),
				Map.of("key", "c-lard", "from", "kitchen", "to", "larder", "from_ft", List.of(15, 48), "to_ft",
						List.of(15, 53)),
				Map.of("key", "c-yard", "from", "taproom", "to", "yard", "from_ft", List.of(40, 20), "to_ft",
						List.of(40, 25)),
				Map.of("key", "c-stairs", "from", "taproom", "to", "upper-hall", "kind", "STAIRS", "from_position_ft",
						List.of(35, 25), "to_position_ft", List.of(35, 25)),
				Map.of("key", "c-suite", "from", "upper-hall", "to", "stag-suite", "from_ft", List.of(15, 25), "to_ft",
						List.of(15, 30)),
				Map.of("key", "c-office", "from", "upper-hall", "to", "office", "from_ft", List.of(18, 30), "to_ft",
						List.of(23, 30)),
				Map.of("key", "c-east", "from", "upper-hall", "to", "east-room", "from_ft", List.of(28, 30), "to_ft",
						List.of(33, 30)),
				Map.of("key", "c-bunk", "from", "upper-hall", "to", "bunkroom", "from_ft", List.of(25, 25), "to_ft",
						List.of(30, 25)),
				Map.of("key", "c-west", "from", "bunkroom", "to", "west-room", "from_ft", List.of(15, 18), "to_ft",
						List.of(15, 23))));

		inn.put("portals", List.of(
				// Guest staircase visible from entry & courtyard doors: Taproom [37.5, 27.5] <-> Upper Hall [37.5, 27.5]
				Map.of("key", "main-stairs", "kind", "STAIRS", "finish", "OAK", "from_level", 0, "to_level", 1,
						"width_ft", 4.4, "height_ft", 4.6, "from_position_ft", List.of(37.5, 27.5), "to_position_ft",
						List.of(37.5, 27.5)),
				// Single aligned cellar staircase: Kitchen [36.5, 47.5] <-> Cellar [36.5, 47.5]
				Map.of("key", "cellar-stairs", "kind", "STAIRS", "from_level", 0, "to_level", -1, "width_ft", 4.2,
						"height_ft", 4.4, "from_position_ft", List.of(36.5, 47.5), "to_position_ft",
						List.of(36.5, 47.5))));

		inn.put("objects", List.of(
				// Level 0 Taproom — declarative wall/corner anchors + realistic 5-table seating density!
				Map.of("key", "bar", "room", "taproom", "prop", "bar_counter", "finish", "MAHOGANY", "variant",
						"ORNATE", "wall", "NORTH", "along", 0.12, "aisle_ft", 4.8, "width_ft", 13.0, "height_ft", 3.2),
				Map.of("key", "bar-cask-1", "room", "taproom", "prop", "barrel", "finish", "OAK", "wall", "NORTH",
						"offset_ft", 1.5),
				Map.of("key", "bar-cask-2", "room", "taproom", "prop", "barrel", "finish", "OAK", "wall", "NORTH",
						"offset_ft", 4.5),
				Map.of("key", "taproom-hearth", "room", "taproom", "prop", "hearth", "wall", "WEST", "along", 0.72,
						"width_ft", 6.5, "height_ft", 3.0),
				Map.of("key", "stage", "room", "taproom", "prop", "stage", "finish", "WALNUT", "corner", "SW", "wall",
						"SOUTH", "width_ft", 9.0, "height_ft", 5.5),
				Map.of("key", "t-round-1", "room", "taproom", "prop", "table_round", "finish", "OAK", "position_ft",
						List.of(14, 29), "seats", 4, "clutter", true),
				Map.of("key", "t-round-2", "room", "taproom", "prop", "table_round", "finish", "OAK", "position_ft",
						List.of(25, 35), "seats", 4, "clutter", true),
				Map.of("key", "t-round-3", "room", "taproom", "prop", "table_round", "finish", "SPRUCE", "variant",
						"FEAST", "position_ft", List.of(14, 19), "seats", 4),
				Map.of("key", "t-banquet-1", "room", "taproom", "prop", "table_rect", "finish", "OAK", "variant",
						"FEAST", "position_ft", List.of(27, 16), "width_ft", 8.0, "height_ft", 3.2, "seating",
						"benches"),
				Map.of("key", "t-banquet-2", "room", "taproom", "prop", "table_rect", "finish", "OAK", "position_ft",
						List.of(26, 25), "width_ft", 6.5, "height_ft", 3.0, "seating", "benches", "clutter", true),

				// Level 0 Kitchen & Larder (single-story slate-roofed service wing)
				Map.of("key", "kitchen-hearth", "room", "kitchen", "prop", "hearth", "variant", "COOKING", "wall",
						"NORTH", "along", 0.35, "width_ft", 6.5, "height_ft", 3.0),
				Map.of("key", "prep-table", "room", "kitchen", "prop", "table_rect", "finish", "OAK", "position_ft",
						List.of(27, 49.5), "width_ft", 5.5, "height_ft", 2.6, "clutter", true),
				Map.of("key", "larder-shelf", "room", "larder", "prop", "bookshelf", "variant", "SPARSE", "finish",
						"SPRUCE", "wall", "NORTH", "along", 0.5),
				Map.of("key", "larder-cask-1", "room", "larder", "prop", "barrel", "corner", "SW"),
				Map.of("key", "larder-crate-1", "room", "larder", "prop", "crate", "corner", "NW"),

				// Level 0 Roofed Stable, Privy & Walled Coaching Yard
				Map.of("key", "stall-1", "room", "stable", "prop", "stable_stall", "finish", "OAK", "wall", "NORTH",
						"offset_ft", 1.5, "width_ft", 8.0, "height_ft", 6.0),
				Map.of("key", "stall-2", "room", "stable", "prop", "stable_stall", "finish", "OAK", "wall", "NORTH",
						"offset_ft", 10.0, "width_ft", 8.0, "height_ft", 6.0),
				Map.of("key", "hay-1", "room", "stable", "prop", "hay_bale", "corner", "NE"),
				Map.of("key", "stable-barrel", "room", "stable", "prop", "barrel", "corner", "SW"),
				Map.of("key", "privy-seat", "room", "privy", "prop", "privy", "wall", "SOUTH", "along", 0.5),
				Map.of("key", "yard-well", "room", "yard", "prop", "well", "position_ft", List.of(48, 28)),
				Map.of("key", "yard-trough", "room", "yard", "prop", "trough", "position_ft", List.of(56, 34)),
				Map.of("key", "wagon", "room", "yard", "prop", "wagon", "variant", "COVERED", "position_ft",
						List.of(52, 19), "rotation_deg", -10),

				// Level 1 Stag Suite (stacked marble hearth directly over taproom-hearth!)
				Map.of("key", "suite-hearth", "room", "stag-suite", "prop", "hearth", "variant", "ORNATE", "finish",
						"MARBLE", "stack_with", "taproom-hearth", "width_ft", 5.5, "height_ft", 2.8),
				Map.of("key", "canopy-bed", "room", "stag-suite", "prop", "bed", "finish", "MAHOGANY", "variant",
						"CANOPY", "tint", "ROYAL_BLUE", "wall", "NORTH", "along", 0.55, "width_ft", 5.5, "height_ft",
						6.8),
				Map.of("key", "suite-wardrobe", "room", "stag-suite", "prop", "wardrobe", "finish", "MAHOGANY", "wall",
						"EAST", "along", 0.72),
				Map.of("key", "suite-desk", "room", "stag-suite", "prop", "desk", "finish", "MAHOGANY", "seats", 1,
						"wall", "SOUTH", "along", 0.45, "width_ft", 4.0, "height_ft", 2.2),

				// Level 1 West Chamber (Double guest room)
				Map.of("key", "west-bed", "room", "west-room", "prop", "bed", "finish", "OAK", "variant", "DOUBLE",
						"tint", "EMERALD", "wall", "SOUTH", "along", 0.35, "width_ft", 5.0, "height_ft", 6.5),
				Map.of("key", "west-wardrobe", "room", "west-room", "prop", "wardrobe", "finish", "OAK", "wall",
						"NORTH", "along", 0.45),
				Map.of("key", "west-chest", "room", "west-room", "prop", "chest", "state", "LOCKED", "corner", "SE"),

				// Level 1 Innkeeper's Office & Quarters
				Map.of("key", "office-desk", "room", "office", "prop", "desk", "finish", "WALNUT", "seats", 1, "wall",
						"NORTH", "along", 0.55, "width_ft", 4.2, "height_ft", 2.3),
				Map.of("key", "office-strongbox", "room", "office", "prop", "chest", "variant", "STRONGBOX", "state",
						"LOCKED", "corner", "NW"),
				Map.of("key", "office-ledgers", "room", "office", "prop", "bookshelf", "variant", "SCROLLS", "finish",
						"WALNUT", "wall", "WEST", "along", 0.42),

				// Level 1 Courtyard Room
				Map.of("key", "east-bed", "room", "east-room", "prop", "bed", "finish", "SPRUCE", "variant", "DOUBLE",
						"tint", "CRIMSON", "wall", "NORTH", "along", 0.35, "width_ft", 4.8, "height_ft", 6.4),
				Map.of("key", "east-wardrobe", "room", "east-room", "prop", "wardrobe", "finish", "SPRUCE", "wall",
						"WEST", "along", 0.42),
				Map.of("key", "east-desk", "room", "east-room", "prop", "desk", "finish", "SPRUCE", "seats", 1, "wall",
						"EAST", "along", 0.35, "width_ft", 4.0, "height_ft", 2.2),

				// Level 1 Drovers' Bunkroom (4 cots + footlockers + shared card/dice table)
				Map.of("key", "cot-1", "room", "bunkroom", "prop", "bed", "variant", "COT", "finish", "SPRUCE", "wall",
						"SOUTH", "along", 0.16, "width_ft", 3.2, "height_ft", 6.2),
				Map.of("key", "cot-2", "room", "bunkroom", "prop", "bed", "variant", "COT", "finish", "SPRUCE", "wall",
						"SOUTH", "along", 0.44, "width_ft", 3.2, "height_ft", 6.2),
				Map.of("key", "cot-3", "room", "bunkroom", "prop", "bed", "variant", "COT", "finish", "SPRUCE", "wall",
						"SOUTH", "along", 0.72, "width_ft", 3.2, "height_ft", 6.2),
				Map.of("key", "cot-4", "room", "bunkroom", "prop", "bed", "variant", "COT", "finish", "SPRUCE", "wall",
						"EAST", "along", 0.65, "width_ft", 3.2, "height_ft", 6.2),
				Map.of("key", "bunk-locker-1", "room", "bunkroom", "prop", "chest", "finish", "SPRUCE", "corner", "SE",
						"width_ft", 2.5, "height_ft", 1.6),
				Map.of("key", "bunk-table", "room", "bunkroom", "prop", "table_round", "finish", "SPRUCE",
						"position_ft", List.of(22, 20.5), "width_ft", 3.5, "height_ft", 3.5, "seats", 4, "clutter",
						true),

				// Level -1 Ale & Mead Cellar
				Map.of("key", "c-cask-1", "room", "cellar", "prop", "barrel", "wall", "WEST", "along", 0.22),
				Map.of("key", "c-cask-2", "room", "cellar", "prop", "barrel", "wall", "WEST", "along", 0.48),
				Map.of("key", "c-cask-3", "room", "cellar", "prop", "barrel", "wall", "WEST", "along", 0.74),
				Map.of("key", "c-cask-4", "room", "cellar", "prop", "barrel", "wall", "NORTH", "along", 0.24),
				Map.of("key", "c-cask-5", "room", "cellar", "prop", "barrel", "wall", "NORTH", "along", 0.46),
				Map.of("key", "c-crate-1", "room", "cellar", "prop", "crate", "wall", "SOUTH", "along", 0.30),
				Map.of("key", "c-crate-2", "room", "cellar", "prop", "crate", "wall", "SOUTH", "along", 0.52),
				Map.of("key", "c-strongbox", "room", "cellar", "prop", "chest", "variant", "STRONGBOX", "state",
						"LOCKED", "corner", "SE")));

		inn.put("decor", List.of(
				// Taproom & yard set dressing via relative_to / wall anchors
				Map.of("key", "hearth-pelt", "room", "taproom", "prop", "rug", "variant", "FUR", "relative_to",
						"taproom-hearth", "side", "FRONT", "gap_ft", 0.4, "width_ft", 7.0, "height_ft", 4.8),
				Map.of("key", "chandelier", "room", "taproom", "prop", "chandelier", "position_ft", List.of(20, 25)),
				Map.of("key", "stool-1", "room", "taproom", "prop", "stool", "finish", "MAHOGANY", "relative_to", "bar",
						"side", "FRONT", "gap_ft", 0.65, "lateral_ft", -4.5),
				Map.of("key", "stool-2", "room", "taproom", "prop", "stool", "finish", "MAHOGANY", "relative_to", "bar",
						"side", "FRONT", "gap_ft", 0.65, "lateral_ft", -1.5),
				Map.of("key", "stool-3", "room", "taproom", "prop", "stool", "finish", "MAHOGANY", "relative_to", "bar",
						"side", "FRONT", "gap_ft", 0.65, "lateral_ft", 1.5),
				Map.of("key", "stool-4", "room", "taproom", "prop", "stool", "finish", "MAHOGANY", "relative_to", "bar",
						"side", "FRONT", "gap_ft", 0.65, "lateral_ft", 4.5),
				Map.of("key", "woodpile", "room", "yard", "prop", "woodpile", "position_ft", List.of(42.2, 52.5),
						"rotation_deg", 90),
				Map.of("key", "yard-oak", "room", "yard", "prop", "tree", "variant", "AUTUMN", "position_ft",
						List.of(60, 15), "width_ft", 8.5, "height_ft", 8.5),
				Map.of("key", "road-bush", "room", "road-front", "prop", "bush", "position_ft", List.of(5, 8)),

				// Exterior windows (strictly on true exterior/courtyard walls!)
				Map.of("key", "win-tap-s", "room", "taproom", "prop", "window", "wall", "SOUTH", "along", 0.72),
				Map.of("key", "win-tap-w", "room", "taproom", "prop", "window", "wall", "WEST", "along", 0.36),
				Map.of("key", "win-kit-n", "room", "kitchen", "prop", "window", "wall", "NORTH", "along", 0.78),
				Map.of("key", "win-suite-n", "room", "stag-suite", "prop", "window", "wall", "NORTH", "along", 0.55),
				Map.of("key", "win-suite-w", "room", "stag-suite", "prop", "window", "wall", "WEST", "along", 0.75),
				Map.of("key", "win-west-w", "room", "west-room", "prop", "window", "wall", "WEST", "along", 0.5),
				Map.of("key", "win-west-s", "room", "west-room", "prop", "window", "wall", "SOUTH", "along", 0.75),
				Map.of("key", "win-off-n", "room", "office", "prop", "window", "wall", "NORTH", "along", 0.55),
				Map.of("key", "win-east-n", "room", "east-room", "prop", "window", "wall", "NORTH", "along", 0.72),
				Map.of("key", "win-east-e", "room", "east-room", "prop", "window", "wall", "EAST", "along", 0.68),
				Map.of("key", "win-bunk-s", "room", "bunkroom", "prop", "window", "wall", "SOUTH", "along", 0.30),
				Map.of("key", "win-bunk-e", "room", "bunkroom", "prop", "window", "wall", "EAST", "along", 0.25),

				// Upper floor rugs, washstands & warm sconces
				Map.of("key", "hall-runner", "room", "upper-hall", "prop", "carpet_runner", "variant", "ORNATE", "tint",
						"CRIMSON", "position_ft", List.of(25, 27.5), "width_ft", 16.0, "height_ft", 2.8),
				Map.of("key", "suite-rug", "room", "stag-suite", "prop", "rug", "variant", "ORNATE", "tint",
						"ROYAL_BLUE", "relative_to", "suite-hearth", "side", "FRONT", "gap_ft", 0.5, "width_ft", 7.0,
						"height_ft", 4.5),
				Map.of("key", "suite-wash", "room", "stag-suite", "prop", "washstand", "finish", "MARBLE", "corner",
						"NE"),
				Map.of("key", "west-wash", "room", "west-room", "prop", "washstand", "finish", "OAK", "corner", "NW"),
				Map.of("key", "east-wash", "room", "east-room", "prop", "washstand", "finish", "SPRUCE", "corner",
						"SE"),
				Map.of("key", "hall-sconce", "room", "upper-hall", "prop", "torch_sconce", "wall", "SOUTH", "along",
						0.15),

				// Cellar details
				Map.of("key", "c-puddle", "room", "cellar", "prop", "puddle", "position_ft", List.of(24, 45)),
				Map.of("key", "c-cracks", "room", "cellar", "prop", "cracks", "position_ft", List.of(29, 41)),
				Map.of("key", "c-lantern", "room", "cellar", "prop", "lantern", "position_ft", List.of(31, 47))));

		inn.put("actors",
				List.of(Map.of("name", "Tam", "label", "1", "level", 0, "side", "PARTY", "party_member", true,
						"position_ft", List.of(17.5, 13.5)),
						Map.of("name", "Mira", "label", "2", "level", 0, "side", "PARTY", "party_member", true,
								"position_ft", List.of(19.5, 21.5)),
						Map.of("name", "Innkeeper Bram", "label", "B", "level", 0, "side", "ALLY", "position_ft",
								List.of(9.5, 42.5)),
						Map.of("name", "Stablehand", "label", "S", "level", 0, "side", "ALLY", "position_ft",
								List.of(48.5, 34.5))));

		// Resolve all relational anchors, shared openings & chimney stacks automatically
		MapLayoutHelpers.expandProposal(inn);

		// Derive exact room-cut architectural walls per level via SceneService.geometry (matching published maps!)
		List<Map<String, Object>> allWalls = new ArrayList<>();
		for (int lvl : List.of(-1, 0, 1)) {
			for (var seg : SceneService.geometry(inn, lvl).walls()) {
				// SceneService.geometry includes closed door segments as collision walls; skip segments matching doors so closed doors draw once
				double[] a = {seg.a().x() / 12.0, seg.a().y() / 12.0};
				double[] b = {seg.b().x() / 12.0, seg.b().y() / 12.0};
				boolean isDoorLeaf = SceneService.maps(inn.get("doors")).stream().anyMatch(d -> {
					if (((Number) d.getOrDefault("level", 0)).intValue() != lvl) {
						return false;
					}
					List<?> df = (List<?>) d.get("from_ft"), dt = (List<?>) d.get("to_ft");
					double dx1 = ((Number) df.get(0)).doubleValue(), dy1 = ((Number) df.get(1)).doubleValue();
					double dx2 = ((Number) dt.get(0)).doubleValue(), dy2 = ((Number) dt.get(1)).doubleValue();
					return (Math.hypot(a[0] - dx1, a[1] - dy1) < 0.1 && Math.hypot(b[0] - dx2, b[1] - dy2) < 0.1)
							|| (Math.hypot(a[0] - dx2, a[1] - dy2) < 0.1 && Math.hypot(b[0] - dx1, b[1] - dy1) < 0.1);
				});
				if (!isDoorLeaf) {
					allWalls.add(Map.of("level", lvl, "from_ft", List.of(a[0], a[1]), "to_ft", List.of(b[0], b[1])));
				}
			}
		}
		inn.put("walls", allWalls);
		return inn;
	}

	/** Side-by-side catalog gallery showcasing finishes, variants and all 14 new props. */
	private static Map<String, Object> propFinishesAndVariantsShowcase() {
		var scene = new LinkedHashMap<String, Object>();
		scene.put("name", "Prop Finishes & Variants Showcase");
		scene.put("kind", "SCENE");
		scene.put("bounds_ft", List.of(0, 0, 70, 55));
		scene.put("rooms",
				List.of(Map.of("key", "wood-gallery", "name", "Wood Finishes & Dining", "rect_ft",
						List.of(0, 35, 35, 20), "material", "OAK"),
						Map.of("key", "stone-gallery", "name", "Hearths, Altars & Study", "rect_ft",
								List.of(35, 35, 35, 20), "material", "MARBLE"),
						Map.of("key", "chamber-gallery", "name", "Beds, Rugs & Furniture", "rect_ft",
								List.of(0, 18, 70, 17), "material", "SPRUCE"),
						Map.of("key", "outdoor-gallery", "name", "Trees, Yard & Camp Variants", "rect_ft",
								List.of(0, 0, 70, 18), "material", "GRASS")));
		scene.put("walls", List.of(wall(0, 0, 0, 70, 0), wall(0, 0, 55, 70, 55), wall(0, 0, 0, 0, 55),
				wall(0, 70, 0, 70, 55), wall(0, 0, 35, 70, 35), wall(0, 35, 35, 35, 55), wall(0, 0, 18, 70, 18)));
		scene.put("objects", List.of(
				// Row 1 (y=42..51): Tables across wood finishes & variants
				Map.of("key", "t-oak", "prop", "table_rect", "finish", "OAK", "variant", "RUSTIC", "position_ft",
						List.of(6, 48), "width_ft", 6.5, "height_ft", 3.0),
				Map.of("key", "t-mahog", "prop", "table_rect", "finish", "MAHOGANY", "variant", "ORNATE", "position_ft",
						List.of(16, 48), "width_ft", 6.5, "height_ft", 3.0),
				Map.of("key", "t-spruce", "prop", "table_rect", "finish", "SPRUCE", "variant", "FEAST", "position_ft",
						List.of(26, 48), "width_ft", 6.5, "height_ft", 3.2),
				Map.of("key", "t-walnut", "prop", "table_rect", "finish", "WALNUT", "variant", "STUDY", "position_ft",
						List.of(7, 40), "width_ft", 6.5, "height_ft", 3.0),
				Map.of("key", "t-weathered", "prop", "table_rect", "finish", "WEATHERED_WOOD", "variant", "BROKEN",
						"position_ft", List.of(17, 40), "width_ft", 6.5, "height_ft", 3.0),
				Map.of("key", "t-ebony", "prop", "table_round", "finish", "EBONY", "variant", "ORNATE", "position_ft",
						List.of(28, 40)),
				// Row 1 right (x=35..70): Hearths, Altars, Bookshelves & Chests
				Map.of("key", "h-cook", "prop", "hearth", "variant", "COOKING", "position_ft", List.of(41, 50)),
				Map.of("key", "h-ornate", "prop", "hearth", "variant", "ORNATE", "position_ft", List.of(50, 50)),
				Map.of("key", "h-forge", "prop", "hearth", "variant", "FORGE", "position_ft", List.of(59, 50)),
				Map.of("key", "a-arcane", "prop", "altar", "variant", "ARCANE", "position_ft", List.of(41, 41)),
				Map.of("key", "a-blood", "prop", "altar", "variant", "BLOOD", "position_ft", List.of(50, 41)),
				Map.of("key", "a-shat", "prop", "altar", "variant", "SHATTERED", "position_ft", List.of(59, 41)),
				Map.of("key", "bs-apoth", "prop", "bookshelf", "variant", "APOTHECARY", "position_ft",
						List.of(66.5, 49), "rotation_deg", 90),
				Map.of("key", "bs-scrolls", "prop", "bookshelf", "variant", "SCROLLS", "position_ft", List.of(66.5, 41),
						"rotation_deg", 90),
				// Row 2 (y=18..35): Beds, Chairs, Chests, Desk, Wardrobe, Washstand, Spiral Stairs, Chandelier
				Map.of("key", "bed-cot", "prop", "bed", "variant", "COT", "position_ft", List.of(4.5, 29)),
				Map.of("key", "bed-dbl", "prop", "bed", "variant", "DOUBLE", "finish", "OAK", "tint", "EMERALD",
						"position_ft", List.of(11.5, 29), "width_ft", 5.2, "height_ft", 6.5),
				Map.of("key", "bed-can", "prop", "bed", "variant", "CANOPY", "finish", "MAHOGANY", "tint", "ROYAL_BLUE",
						"position_ft", List.of(19.5, 29), "width_ft", 6.0, "height_ft", 7.0),
				Map.of("key", "desk-1", "prop", "desk", "finish", "MAHOGANY", "seats", 1, "position_ft",
						List.of(28, 30)),
				Map.of("key", "wardrobe-1", "prop", "wardrobe", "finish", "WALNUT", "position_ft", List.of(35, 31)),
				Map.of("key", "wash-1", "prop", "washstand", "finish", "MARBLE", "position_ft", List.of(41, 31)),
				Map.of("key", "throne-1", "prop", "chair", "variant", "THRONE", "tint", "CRIMSON", "position_ft",
						List.of(46, 31), "width_ft", 3.0, "height_ft", 3.0),
				Map.of("key", "chest-orn", "prop", "chest", "variant", "ORNATE", "position_ft", List.of(52, 31)),
				Map.of("key", "chest-sb", "prop", "chest", "variant", "STRONGBOX", "position_ft", List.of(57, 31)),
				Map.of("key", "chest-ghost", "prop", "chest", "position_ft", List.of(62, 31), "last_known", true),
				Map.of("key", "spiral", "prop", "stairs_spiral", "position_ft", List.of(65, 23)),
				Map.of("key", "chan", "prop", "chandelier", "position_ft", List.of(55, 23)),
				// Row 3 (y=0..18): Tree variants, wagons, tents, yard props & rowboat
				Map.of("key", "tr-oak", "prop", "tree", "variant", "OAK", "position_ft", List.of(5, 13), "width_ft", 7,
						"height_ft", 7),
				Map.of("key", "tr-aut", "prop", "tree", "variant", "AUTUMN", "position_ft", List.of(13, 13), "width_ft",
						7, "height_ft", 7),
				Map.of("key", "tr-snow", "prop", "tree", "variant", "SNOWY", "position_ft", List.of(21, 13), "width_ft",
						7, "height_ft", 7),
				Map.of("key", "tr-wil", "prop", "tree", "variant", "WILLOW", "position_ft", List.of(29, 13), "width_ft",
						7, "height_ft", 7),
				Map.of("key", "tr-palm", "prop", "tree", "variant", "PALM", "position_ft", List.of(37, 13), "width_ft",
						7, "height_ft", 7),
				Map.of("key", "tr-dead", "prop", "tree", "variant", "DEAD", "position_ft", List.of(45, 13), "width_ft",
						6.5, "height_ft", 6.5),
				Map.of("key", "pn-snow", "prop", "pine_tree", "variant", "SNOWY", "position_ft", List.of(53, 13),
						"width_ft", 7, "height_ft", 7),
				Map.of("key", "well-1", "prop", "well", "position_ft", List.of(62, 13)),
				Map.of("key", "wag-cov", "prop", "wagon", "variant", "COVERED", "position_ft", List.of(8, 5)),
				Map.of("key", "wag-brk", "prop", "wagon", "variant", "BROKEN", "position_ft", List.of(22, 5)),
				Map.of("key", "tent-pav", "prop", "tent", "variant", "PAVILION", "tint", "ROYAL_BLUE", "position_ft",
						List.of(34, 5)),
				Map.of("key", "tent-lt", "prop", "tent", "variant", "LEAN_TO", "position_ft", List.of(43, 5)),
				Map.of("key", "boat", "prop", "rowboat", "finish", "WEATHERED_WOOD", "position_ft", List.of(55, 5)),
				Map.of("key", "hay", "prop", "hay_bale", "position_ft", List.of(65, 5))));
		scene.put("decor",
				List.of(Map.of("key", "rug-fur", "prop", "rug", "variant", "FUR", "position_ft", List.of(8, 22),
						"width_ft", 6, "height_ft", 4.5),
						Map.of("key", "rug-orn", "prop", "rug", "variant", "ORNATE", "tint", "CRIMSON", "position_ft",
								List.of(19, 22), "width_ft", 7, "height_ft", 4.5),
						Map.of("key", "rug-tat", "prop", "rug", "variant", "TATTERED", "tint", "PLUM", "position_ft",
								List.of(30, 22), "width_ft", 7, "height_ft", 4.5),
						Map.of("key", "trap-open", "prop", "trapdoor", "state", "OPEN", "position_ft", List.of(42, 23)),
						Map.of("key", "win-1", "prop", "window", "position_ft", List.of(50, 35))));
		return scene;
	}

	private static Map<String, Object> desertOasisRoadside() {
		var s = new LinkedHashMap<String, Object>();
		s.put("name", "Sunspire Caravan Oasis");
		s.put("kind", "SCENE");
		s.put("bounds_ft", List.of(0, 0, 80, 80));
		s.put("rooms", List.of(Map.of("key", "dunes", "rect_ft", List.of(0, 0, 80, 80), "material", "DESERT")));
		s.put("features", List.of(Map.of("kind", "WATER", "material", "WATER", "polygon_ft",
				List.of(List.of(50, 50), List.of(68, 52), List.of(72, 66), List.of(58, 72), List.of(46, 62)))));
		s.put("roads", List.of(Map.of("kind", "ROAD", "path_ft",
				List.of(List.of(0, 25), List.of(36, 32), List.of(80, 22)), "width_ft", 11)));
		s.put("objects",
				List.of(Map.of("key", "caravan-wagon", "prop", "wagon", "variant", "COVERED", "position_ft",
						List.of(32, 31), "rotation_deg", 8),
						Map.of("key", "pavilion", "prop", "tent", "variant", "PAVILION", "tint", "CRIMSON",
								"position_ft", List.of(42, 54)),
						Map.of("key", "camp", "prop", "campfire", "position_ft", List.of(38, 44)),
						Map.of("key", "rock-1", "prop", "boulder", "finish", "SANDSTONE", "position_ft",
								List.of(16, 55), "width_ft", 6, "height_ft", 5.5),
						Map.of("key", "rock-2", "prop", "boulder", "finish", "SANDSTONE", "position_ft",
								List.of(64, 12), "width_ft", 5.5, "height_ft", 5.0)));
		s.put("decor",
				List.of(Map.of("key", "p1", "prop", "tree", "variant", "PALM", "position_ft", List.of(50, 68),
						"width_ft", 9, "height_ft", 9),
						Map.of("key", "p2", "prop", "tree", "variant", "PALM", "position_ft", List.of(69, 68),
								"width_ft", 8.5, "height_ft", 8.5),
						Map.of("key", "p3", "prop", "tree", "variant", "PALM", "position_ft", List.of(72, 50),
								"width_ft", 8, "height_ft", 8),
						Map.of("key", "dead-1", "prop", "tree", "variant", "DEAD", "position_ft", List.of(18, 12),
								"width_ft", 6, "height_ft", 6)));
		s.put("actors",
				List.of(Map.of("name", "Tam", "label", "1", "side", "PARTY", "party_member", true, "position_ft",
						List.of(22.5, 27.5)),
						Map.of("name", "Raider", "label", "2", "side", "HOSTILE", "position_ft", List.of(57.5, 32.5))));
		return s;
	}

	private static Map<String, Object> tundraPassRoadside() {
		var s = new LinkedHashMap<String, Object>();
		s.put("name", "Frostwatch Pass");
		s.put("kind", "SCENE");
		s.put("bounds_ft", List.of(0, 0, 80, 80));
		s.put("rooms", List.of(Map.of("key", "tundra", "rect_ft", List.of(0, 0, 80, 80), "material", "TUNDRA")));
		s.put("features", List.of(Map.of("kind", "GLACIER", "material", "GLACIER", "polygon_ft",
				List.of(List.of(0, 56), List.of(50, 62), List.of(80, 72), List.of(80, 80), List.of(0, 80)))));
		s.put("roads", List.of(Map.of("kind", "ROAD", "path_ft",
				List.of(List.of(0, 30), List.of(40, 42), List.of(80, 38)), "width_ft", 10)));
		s.put("objects",
				List.of(Map.of("key", "fire", "prop", "campfire", "position_ft", List.of(32, 22)),
						Map.of("key", "lean", "prop", "tent", "variant", "LEAN_TO", "position_ft", List.of(24, 18),
								"rotation_deg", -30),
						Map.of("key", "rock-1", "prop", "boulder", "finish", "GRANITE", "position_ft", List.of(56, 22),
								"width_ft", 6, "height_ft", 5.5)));
		s.put("decor",
				List.of(Map.of("key", "sp1", "prop", "pine_tree", "variant", "SNOWY", "position_ft", List.of(14, 52),
						"width_ft", 9, "height_ft", 9),
						Map.of("key", "sp2", "prop", "pine_tree", "variant", "SNOWY", "position_ft", List.of(30, 58),
								"width_ft", 8.5, "height_ft", 8.5),
						Map.of("key", "sp3", "prop", "pine_tree", "variant", "SNOWY", "position_ft", List.of(64, 54),
								"width_ft", 9, "height_ft", 9),
						Map.of("key", "so1", "prop", "tree", "variant", "SNOWY", "position_ft", List.of(12, 12),
								"width_ft", 9, "height_ft", 9)));
		s.put("actors", List.of(
				Map.of("name", "Mira", "label", "1", "side", "PARTY", "party_member", true, "position_ft",
						List.of(37.5, 37.5)),
				Map.of("name", "Winter Wolf", "label", "2", "side", "HOSTILE", "position_ft", List.of(57.5, 42.5))));
		return s;
	}

	private static Map<String, Object> ashlandCrossingRoadside() {
		var s = new LinkedHashMap<String, Object>();
		s.put("name", "Cinderfissure Crossing");
		s.put("kind", "SCENE");
		s.put("bounds_ft", List.of(0, 0, 80, 80));
		s.put("rooms", List.of(Map.of("key", "ash", "rect_ft", List.of(0, 0, 80, 80), "material", "ASHLAND")));
		s.put("roads", List.of(Map.of("kind", "ROAD", "path_ft",
				List.of(List.of(0, 42), List.of(38, 36), List.of(80, 50)), "width_ft", 10)));
		s.put("objects",
				List.of(Map.of("key", "wreck", "prop", "wagon", "variant", "BROKEN", "position_ft", List.of(42, 38),
						"rotation_deg", 16),
						Map.of("key", "bas-1", "prop", "boulder", "finish", "BASALT", "position_ft", List.of(22, 60),
								"width_ft", 6, "height_ft", 5.5),
						Map.of("key", "bas-2", "prop", "boulder", "finish", "OBSIDIAN", "position_ft", List.of(62, 24),
								"width_ft", 5.5, "height_ft", 5.0)));
		s.put("decor", List.of(
				Map.of("key", "d1", "prop", "tree", "variant", "DEAD", "position_ft", List.of(16, 22), "width_ft", 8,
						"height_ft", 8),
				Map.of("key", "d2", "prop", "tree", "variant", "DEAD", "position_ft", List.of(60, 64), "width_ft", 8.5,
						"height_ft", 8.5),
				Map.of("key", "sc1", "prop", "scorch_mark", "position_ft", List.of(34, 48), "width_ft", 7, "height_ft",
						7),
				Map.of("key", "cr1", "prop", "cracks", "position_ft", List.of(52, 20), "width_ft", 6, "height_ft", 6)));
		s.put("actors",
				List.of(Map.of("name", "Kael", "label", "1", "side", "PARTY", "party_member", true, "position_ft",
						List.of(22.5, 37.5)),
						Map.of("name", "Ash Stalker", "label", "2", "side", "HOSTILE", "position_ft",
								List.of(57.5, 42.5), "life_state", "DYING")));
		return s;
	}

	private static Map<String, Object> wall(int level, double x1, double y1, double x2, double y2) {
		return Map.of("level", level, "from_ft", List.of(x1, y1), "to_ft", List.of(x2, y2));
	}

	private static Map<String, Object> door(
		int level, String key, double x1, double y1, double x2, double y2, String state) {
		return Map.of("level", level, "key", key, "kind", "DOOR", "from_ft", List.of(x1, y1), "to_ft", List.of(x2, y2),
				"state", state);
	}
}
