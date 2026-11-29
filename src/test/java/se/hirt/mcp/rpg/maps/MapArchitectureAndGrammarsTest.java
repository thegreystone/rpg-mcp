/*
 * Copyright (C) 2026 Marcus Hirt
 * SPDX-License-Identifier: BSD-3-Clause
 */
package se.hirt.mcp.rpg.maps;

import org.junit.jupiter.api.Test;
import se.hirt.mcp.rpg.Engine;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;
import static se.hirt.mcp.rpg.TestCampaigns.*;

class MapArchitectureAndGrammarsTest {

	@Test
	void furnishKitsBuildCompleteMultiFloorCoachingInnWithZeroLintWarningsAndStayIdempotent() throws Exception {
		Path dbPath = Files.createTempDirectory("inn-kits").resolve("rpg.db");
		try (Engine engine = engine(dbPath)) {
			String campaign = committedCampaign(engine);
			engine.sessions().bootstrap(op(), campaign, null);

			// Minimal skeleton authored by GM using furnish kits — zero manual prop coordinates!
			Map<String, Object> draft = engine.maps()
					.begin(op(), campaign, "SCENE",
							Map.of("name", "The Red Boar Inn", "levels", List.of(-1, 0, 1), "room_count", 11, "rooms",
									List.of(Map.of("key", "taproom", "name", "Taproom", "level", 0, "rect_ft",
											List.of(0, 0, 35, 35), "furnish", "INN_TAPROOM", "wealth", "MODEST"),
											Map.of("key", "kitchen", "name", "Kitchen", "level", 0, "rect_ft",
													List.of(0, 35, 20, 20), "furnish", "INN_KITCHEN"),
											Map.of("key", "larder", "name", "Larder", "level", 0, "rect_ft",
													List.of(20, 35, 15, 20), "furnish", "INN_LARDER"),
											Map.of("key", "yard", "name", "Coaching Yard", "level", 0, "rect_ft",
													List.of(35, 0, 30, 35), "material", "COBBLESTONE", "outdoor", true),
											Map.of("key", "stable", "name", "Stable", "level", 0, "rect_ft",
													List.of(35, 35, 25, 20), "furnish", "STABLE"),
											Map.of("key", "privy", "name", "Privy", "level", 0, "rect_ft",
													List.of(60, 35, 5, 10), "furnish", "PRIVY"),
											Map.of("key", "cellar", "name", "Ale Cellar", "level", -1, "over_room",
													"kitchen", "furnish", "INN_CELLAR"),
											Map.of("key", "upper-hall", "name", "Upper Corridor", "level", 1, "rect_ft",
													List.of(0, 15, 35, 5), "furnish", "UPPER_CORRIDOR"),
											Map.of("key", "suite", "name", "Boar Suite", "level", 1, "rect_ft",
													List.of(0, 20, 20, 15), "furnish", "INN_SUITE"),
											Map.of("key", "guest-east", "name", "East Room", "level", 1, "rect_ft",
													List.of(20, 20, 15, 15), "furnish", "INN_BEDROOM"),
											Map.of("key", "bunkroom", "name", "Drovers Bunkroom", "level", 1, "rect_ft",
													List.of(0, 0, 35, 15), "furnish", "INN_BUNKROOM")),
									"connections",
									List.of(Map.of("key", "kitchen-door", "from", "taproom", "to", "kitchen", "kind",
											"DOOR", "along", 0.8),
											Map.of("key", "larder-door", "from", "kitchen", "to", "larder", "kind",
													"DOOR"),
											Map.of("key", "yard-door", "from", "taproom", "to", "yard", "kind", "DOOR",
													"state", "OPEN"),
											Map.of("key", "stable-door", "from", "yard", "to", "stable", "kind", "DOOR",
													"width_ft", 10, "state", "OPEN"),
											Map.of("key", "privy-door", "from", "yard", "to", "privy", "kind", "DOOR"),
											Map.of("key", "cellar-stairs", "from", "kitchen", "to", "cellar", "kind",
													"STAIRS", "corner", "SE"),
											Map.of("key", "guest-stairs", "from", "taproom", "to", "upper-hall", "kind",
													"STAIRS", "corner", "NE"),
											Map.of("key", "suite-door", "from", "upper-hall", "to", "suite", "kind",
													"DOOR", "state", "LOCKED"),
											Map.of("key", "east-door", "from", "upper-hall", "to", "guest-east", "kind",
													"DOOR", "state", "CLOSED"),
											Map.of("key", "bunk-door", "from", "upper-hall", "to", "bunkroom", "kind",
													"DOOR", "state", "OPEN"))));

			assertEquals(true, draft.get("ready"), () -> "Violations: " + draft.get("violations"));
			assertNull(draft.get("architectural_notes"),
					() -> "Expected zero architectural lint notes on grammar-furnished inn, got: "
							+ draft.get("architectural_notes"));

			Map<String, Object> proposal = SceneService.map(draft.get("proposal"));
			int objCountBefore = SceneService.maps(proposal.get("objects")).size();
			int decorCountBefore = SceneService.maps(proposal.get("decor")).size();
			assertTrue(objCountBefore >= 20, "Expected rich object expansion from furnish kits, got " + objCountBefore);
			assertTrue(decorCountBefore >= 10,
					"Expected rich decor/windows expansion from furnish kits, got " + decorCountBefore);

			// Idempotent on REVISE: revising illumination does not duplicate kit-generated objects
			String prepRef = draft.get("preparation").toString();
			Map<String, Object> revised = engine.maps().revise(op(), campaign, prepRef, 0L,
					Map.of("illumination", "DIM"));
			Map<String, Object> revProp = SceneService.map(revised.get("proposal"));
			assertEquals(objCountBefore, SceneService.maps(revProp.get("objects")).size());

			// Publishes cleanly across all 3 levels!
			Map<String, Object> published = engine.maps().publish(op(), campaign, prepRef, 1L);
			assertNotNull(published.get("map_ref"));
		}
	}

	@Test
	void architecturalLinterCatchesUnrealisticBuildingChoicesAndHonorsSuppressions() throws Exception {
		Path dbPath = Files.createTempDirectory("arch-linter").resolve("rpg.db");
		try (Engine engine = engine(dbPath)) {
			String campaign = committedCampaign(engine);
			engine.sessions().bootstrap(op(), campaign, null);

			// Deliberately flawed 2-story inn matching the classic LLM failure modes:
			// - Guests can only reach upper bedroom through the kitchen! (CIRCULATION_LEAK)
			// - Wardrobe facing NORTH into north wall (rotation_deg: 180 -> faces NORTH!) (FACING_INTO_WALL)
			// - Bar counter only 1.5 ft from north wall (TRAPPED_COUNTER_AISLE)
			// - Horse stall placed outdoors in paved yard with blocked gate (WEATHER_EXPOSED_PROP + BLOCKED_STALL_AISLE)
			// - Tree planted straight in cobblestone yard without earth patch (PAVED_TREE)
			// - Window placed on interior partition between taproom and kitchen (INTERIOR_WINDOW)
			// - Upstairs hearth floating at [25, 8] with no hearth below (UNSTACKED_HEARTH)
			// - Upstairs bed parked right over ground hearth's rising flue at [3, 15] (FLUE_OBSTRUCTED)
			// - Bedroom has exterior wall but no exterior window (WINDOWLESS_BEDROOM)
			Map<String, Object> flawed = engine.maps().begin(op(), campaign, "SCENE",
					Map.of("name", "Flawed Inn", "levels", List.of(0, 1), "room_count", 4, "rooms",
							List.of(Map.of("key", "taproom", "name", "Taproom", "level", 0, "rect_ft",
									List.of(0, 0, 30, 25), "material", "OAK"),
									Map.of("key", "kitchen", "name", "Kitchen", "level", 0, "rect_ft",
											List.of(0, 25, 30, 15), "material", "STONE"),
									Map.of("key", "yard", "name", "Yard", "level", 0, "rect_ft", List.of(30, 0, 25, 40),
											"material", "COBBLESTONE", "outdoor", true),
									Map.of("key", "bedroom", "name", "Upper Bedroom", "level", 1, "rect_ft",
											List.of(0, 0, 30, 25), "material", "OAK", "chimney_stack", false)),
							"connections",
							List.of(Map.of("key", "k-door", "from", "taproom", "to", "kitchen", "kind", "DOOR"),
									Map.of("key", "y-door", "from", "taproom", "to", "yard", "kind", "DOOR"),
									// Stairs placed in kitchen -> bedroom: forces guests through kitchen! (Wait: kitchen [0,25,30,15] doesn't overlap [0,0,30,25], so explicit positions)
									Map.of("key", "bad-stairs", "from", "kitchen", "to", "bedroom", "kind", "STAIRS",
											"from_position_ft", List.of(20, 30), "to_position_ft", List.of(20, 15))),
							"objects", List.of(
									// Bar with only 1.5 ft gap behind north wall y=25 (bar spans y=[20.5..23.5], rot=0 back=+Y)
									Map.of("key", "trapped-bar", "prop", "bar_counter", "room", "taproom", "rect_ft",
											List.of(4, 20.5, 10, 3), "rotation_deg", 0),
									// Ground hearth on west wall at center (1.5, 15) -> flue rises at (1.5, 15)
									Map.of("key", "ground-hearth", "prop", "hearth", "room", "taproom", "rect_ft",
											List.of(0, 12, 3, 6), "rotation_deg", 270, "chimney_stack", false),
									// Wardrobe on NORTH wall of bedroom [0,0,30,25] with rot=180 -> front (-Y rotated 180 = +Y NORTH) faces INTO north wall!
									Map.of("key", "backwards-wardrobe", "prop", "wardrobe", "room", "bedroom", "level",
											1, "rect_ft", List.of(10, 23, 4, 2), "rotation_deg", 180),
									// Bed placed right over ground-hearth flue (1.5, 15) on level 1!
									Map.of("key", "flue-bed", "prop", "bed", "room", "bedroom", "level", 1, "rect_ft",
											List.of(0, 12, 4, 6.5)),
									// Unsupported upstairs hearth at (25, 3) with nothing below
									Map.of("key", "floating-hearth", "prop", "hearth", "room", "bedroom", "level", 1,
											"rect_ft", List.of(22, 0, 6, 3), "rotation_deg", 180),
									// Outdoor horse stall in unroofed yard facing straight into south wall (rot=0 -> gate faces SOUTH y=0!)
									Map.of("key", "yard-stall", "prop", "stable_stall", "room", "yard", "level", 0,
											"rect_ft", List.of(40, 0, 8, 6), "rotation_deg", 0),
									// Tree in paved cobblestone yard without earth patch
									Map.of("key", "paved-oak", "prop", "tree", "room", "yard", "level", 0, "rect_ft",
											List.of(35, 25, 5, 5))),
							"decor", List.of(
									// Interior window on partition y=25 between taproom and kitchen
									Map.of("key", "bad-win", "prop", "window", "room", "taproom", "level", 0,
											"position_ft", List.of(8, 25)))));

			assertEquals(true, flawed.get("ready"),
					"Architectural lint notes are advisory and must not break structural readiness");
			List<Map<String, Object>> notes = SceneService.maps(flawed.get("architectural_notes"));
			Set<String> codes = notes.stream().map(n -> String.valueOf(n.get("code"))).collect(Collectors.toSet());

			assertTrue(codes.contains("CIRCULATION_LEAK"), () -> "Missing CIRCULATION_LEAK in " + notes);
			assertTrue(codes.contains("FACING_INTO_WALL"), () -> "Missing FACING_INTO_WALL in " + notes);
			assertTrue(codes.contains("TRAPPED_COUNTER_AISLE"), () -> "Missing TRAPPED_COUNTER_AISLE in " + notes);
			assertTrue(codes.contains("WEATHER_EXPOSED_PROP"), () -> "Missing WEATHER_EXPOSED_PROP in " + notes);
			assertTrue(codes.contains("BLOCKED_STALL_AISLE"), () -> "Missing BLOCKED_STALL_AISLE in " + notes);
			assertTrue(codes.contains("PAVED_TREE"), () -> "Missing PAVED_TREE in " + notes);
			assertTrue(codes.contains("INTERIOR_WINDOW"), () -> "Missing INTERIOR_WINDOW in " + notes);
			assertTrue(codes.contains("UNSTACKED_HEARTH"), () -> "Missing UNSTACKED_HEARTH in " + notes);
			assertTrue(codes.contains("FLUE_OBSTRUCTED"), () -> "Missing FLUE_OBSTRUCTED in " + notes);
			assertTrue(codes.contains("SPARSE_COMMON_ROOM"), () -> "Missing SPARSE_COMMON_ROOM in " + notes);
			assertTrue(codes.contains("WINDOWLESS_BEDROOM"), () -> "Missing WINDOWLESS_BEDROOM in " + notes);

			// Suppressing specific code or accept_architecture:true silences notes cleanly
			String prepRef = flawed.get("preparation").toString();
			Map<String, Object> accepted = engine.maps().revise(op(), campaign, prepRef, 0L,
					Map.of("accept_architecture", true));
			assertNull(accepted.get("architectural_notes"));
		}
	}

	@Test
	void catalogExposesBuildingGrammarsFurnishKitsAndPlacementHelpers() {
		Map<String, Object> catalog = MapPropCatalog.catalog();
		Map<?, ?> grammars = (Map<?, ?>) catalog.get("building_grammars");
		Map<?, ?> kits = (Map<?, ?>) catalog.get("furnish_kits");
		assertNotNull(grammars);
		assertTrue(grammars.containsKey("inn"));
		assertTrue(grammars.containsKey("shop_or_artisan"));
		assertTrue(grammars.containsKey("manor_or_townhouse"));
		assertTrue(grammars.containsKey("temple_or_shrine"));
		assertTrue(grammars.containsKey("guardhouse_or_keep"));
		assertNotNull(kits);
		assertTrue(kits.containsKey("INN_TAPROOM"));
		assertTrue(kits.containsKey("STABLE"));
		assertTrue(kits.containsKey("SMITHY_FORGE"));
	}
}
