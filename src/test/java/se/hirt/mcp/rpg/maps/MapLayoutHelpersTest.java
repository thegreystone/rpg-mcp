/*
 * Copyright (C) 2026 Marcus Hirt
 * SPDX-License-Identifier: BSD-3-Clause
 */
package se.hirt.mcp.rpg.maps;

import org.junit.jupiter.api.Test;
import se.hirt.mcp.rpg.Engine;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static se.hirt.mcp.rpg.TestCampaigns.*;

class MapLayoutHelpersTest {

	@Test
	void resolvesWallAnchorsDoorAvoidanceBarAisleRelativePropsAndVerticalCores() throws Exception {
		Path dbPath = java.nio.file.Files.createTempDirectory("layout-helpers").resolve("rpg.db");
		try (Engine engine = engine(dbPath)) {
			String campaign = committedCampaign(engine);
			engine.sessions().bootstrap(op(), campaign, null);
			Map<String, Object> begun = engine.maps().begin(op(), campaign, "SCENE",
					Map.of("name", "The Copper Kettle", "levels", List.of(0, 1), "room_count", 4, "rooms",
							List.of(Map.of("key", "taproom", "name", "Taproom", "level", 0, "rect_ft",
									List.of(0, 0, 30, 25), "material", "OAK"),
									Map.of("key", "kitchen", "name", "Kitchen", "level", 0, "rect_ft",
											List.of(0, 25, 20, 15), "material", "STONE"),
									Map.of("key", "upper-hall", "name", "Upper Hall", "level", 1, "rect_ft",
											List.of(20, 0, 10, 25), "material", "OAK"),
									Map.of("key", "guest-room", "name", "Guest Room", "level", 1, "rect_ft",
											List.of(0, 0, 20, 25), "material", "OAK")),
							"connections",
							List.of(Map.of("key", "kitchen-door", "from", "taproom", "to", "kitchen", "kind", "DOOR",
									"state", "OPEN", "along", 0.5),
									Map.of("key", "main-stairs", "from", "taproom", "to", "upper-hall", "kind",
											"STAIRS"),
									Map.of("key", "guest-door", "from", "upper-hall", "to", "guest-room", "kind",
											"DOOR", "state", "CLOSED")),
							"objects",
							List.of(Map.of(
									"key", "bar", "prop", "bar_counter", "room", "taproom", "wall", "NORTH",
									"blocks_movement", true),
									Map.of("key", "tap-hearth", "prop", "hearth", "room", "taproom", "wall", "WEST",
											"blocks_movement", true),
									Map.of("key", "guest-wardrobe", "prop", "wardrobe", "room", "guest-room", "wall",
											"EAST", "blocks_movement", true),
									Map.of("key", "guest-bed", "prop", "bed", "room", "guest-room", "corner", "NW",
											"blocks_movement", true),
									Map.of("key", "guest-desk", "prop", "desk", "room", "guest-room", "wall", "SOUTH",
											"blocks_movement", true)),
							"decor",
							List.of(Map.of("key", "hearth-rug", "prop", "rug", "variant", "FUR", "relative_to",
									"tap-hearth", "side", "FRONT"),
									Map.of("key", "desk-chair", "prop", "chair", "relative_to", "guest-desk", "side",
											"FRONT"),
									Map.of("key", "south-window", "prop", "window", "room", "taproom", "wall",
											"SOUTH"))));

			assertTrue(Boolean.TRUE.equals(begun.get("ready")),
					() -> "Expected ready=true, got: " + begun.get("violations"));
			Map<String, Object> proposal = SceneService.map(begun.get("proposal"));

			// 1. Auto-computed bounds_ft covers both floors [0, 0, 30, 40]
			assertEquals(List.of(0.0, 0.0, 30.0, 40.0), SceneService.map(proposal.get("geometry")).get("bounds_ft"));

			// 2. Aligned stairs placed at identical [x, y] in shared overlap of taproom & upper-hall
			List<Map<String, Object>> conns = SceneService.maps(proposal.get("connections"));
			Map<String, Object> stairs = conns.stream().filter(c -> "main-stairs".equals(c.get("key"))).findFirst()
					.orElseThrow();
			assertNotNull(stairs.get("from_position_ft"));
			assertEquals(stairs.get("from_position_ft"), stairs.get("to_position_ft"));

			// 3. Wall rotations & world AABBs
			List<Map<String, Object>> objs = SceneService.maps(proposal.get("objects"));
			Map<String, Object> hearth = objs.stream().filter(o -> "tap-hearth".equals(o.get("key"))).findFirst()
					.orElseThrow();
			assertEquals(270.0, ((Number) hearth.get("rotation_deg")).doubleValue(), 1e-3);
			List<?> hearthRect = (List<?>) hearth.get("rect_ft");
			// West wall -> x sits flush inside the inner wall face (0.38 ft), worldW = localH (3.0), worldH = localW (6.0)
			assertEquals(0.38, ((Number) hearthRect.get(0)).doubleValue(), 0.1);
			assertEquals(3.0, ((Number) hearthRect.get(2)).doubleValue(), 1e-3);
			assertEquals(6.0, ((Number) hearthRect.get(3)).doubleValue(), 1e-3);

			// Bar counter on NORTH wall leaves >=4 ft bartender aisle behind it (y + height <= 25 - 4.0)
			Map<String, Object> bar = objs.stream().filter(o -> "bar".equals(o.get("key"))).findFirst().orElseThrow();
			List<?> barRect = (List<?>) bar.get("rect_ft");
			double barTopY = ((Number) barRect.get(1)).doubleValue() + ((Number) barRect.get(3)).doubleValue();
			assertTrue(barTopY <= 21.0, "Expected >=4 ft bartender aisle behind bar, got barTopY=" + barTopY);

			// Wardrobe on EAST wall of guest-room [0,0,20,25] rotates 90 deg (facing WEST) and slides clear of guest-door!
			Map<String, Object> wardrobe = objs.stream().filter(o -> "guest-wardrobe".equals(o.get("key"))).findFirst()
					.orElseThrow();
			assertEquals(90.0, ((Number) wardrobe.get("rotation_deg")).doubleValue(), 1e-3);
			List<?> wardRect = (List<?>) wardrobe.get("rect_ft");
			double wardY0 = ((Number) wardRect.get(1)).doubleValue();
			double wardY1 = wardY0 + ((Number) wardRect.get(3)).doubleValue();
			// Default centered guest-door on y=[0..25] is at [10..15]; wardrobe must not overlap [10..15]!
			assertTrue(wardY1 <= 10.0 || wardY0 >= 15.0,
					"Wardrobe should slide clear of doorway [10..15], got [" + wardY0 + ".." + wardY1 + "]");

			// 4. Relative rug sits EAST (in front) of west-wall hearth; chimney flue projected onto level 1 guest-room!
			List<Map<String, Object>> decor = SceneService.maps(proposal.get("decor"));
			Map<String, Object> rug = decor.stream().filter(d -> "hearth-rug".equals(d.get("key"))).findFirst()
					.orElseThrow();
			List<?> rugPos = (List<?>) rug.get("position_ft");
			assertTrue(((Number) rugPos.get(0)).doubleValue() > 3.0, "Rug should sit in front (east) of west hearth");

			assertTrue(
					decor.stream()
							.anyMatch(d -> "chimney_flue".equals(d.get("prop"))
									&& Integer.valueOf(1).equals(((Number) d.get("level")).intValue())),
					"Expected masonry chimney_flue projected onto upper floor above taproom hearth");

			// 5. Publishes cleanly with full SpatialRules.floorSupports verification and renders both levels!
			String prepRef = begun.get("preparation").toString();
			Map<String, Object> pub = engine.maps().publish(op(), campaign, prepRef, 0L);
			String mapRef = pub.get("map_ref").toString();
			var r0 = engine.mapRenderer().render(
					SceneService.map(engine.scenes().context(campaign, mapRef, "GM", 0).get("view")),
					Map.of("level", 0, "max_pixels", 640));
			var r1 = engine.mapRenderer().render(
					SceneService.map(engine.scenes().context(campaign, mapRef, "GM", 1).get("view")),
					Map.of("level", 1, "max_pixels", 640));
			assertTrue(r0.png().length > 5_000);
			assertTrue(r1.png().length > 5_000);
		}
	}
}
