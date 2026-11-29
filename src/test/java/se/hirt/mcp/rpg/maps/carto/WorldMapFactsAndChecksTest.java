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
import se.hirt.mcp.rpg.Engine;
import se.hirt.mcp.rpg.protocol.Json;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static se.hirt.mcp.rpg.TestCampaigns.*;

/**
 * Step 1.3 tests: location_fact persistence in MATERIALIZE_LOCATION, world_map:FACTS (including
 * fixed tactical map dimensions, connection tables, gaps and chronicle note), and every Phase 1
 * rule in CartoChecker / world_map:CHECK.
 */
class WorldMapFactsAndChecksTest {

	@Test
	void materializeLocationFactsAndWorldMapFactsCollectFixedSizesAndGaps() throws Exception {
		try (Engine engine = engine(tempDb("world-map-facts"))) {
			String campaign = committedCampaign(engine);
			engine.sessions().bootstrap(op(), campaign, null);

			// Create a regional parent location + two child settlements with facts & population
			Map<String, Object> region = engine.world().materialize(op(), campaign, null,
					map("name", "The Western Marches", "kind", "REGION", "description", "Rolling downs and sea coast."),
					"GM");
			String regionRef = (String) region.get("ref");

			Map<String, Object> haven = engine.world().materialize(op(), campaign, null,
					map("name", "Port Haven", "kind", "SETTLEMENT", "parent", regionRef, "population", 12000, "facts",
							List.of(map("coastal", true))),
					"GM");
			String havenRef = (String) haven.get("ref");

			Map<String, Object> ashford = engine.world().materialize(op(), campaign, null,
					map("name", "Ashford", "kind", "SETTLEMENT", "parent", regionRef, "connections",
							List.of(map("to", havenRef, "kind", "ROAD", "distance_miles", 18, "travel_minutes", 360)),
							"facts", List.of(map("bearing_from", havenRef, "direction", "SE"))),
					"GM");
			String ashfordRef = (String) ashford.get("ref");

			// Publish a small tactical SCENE map with a 110x60 ft hall under Port Haven
			var prep = engine.maps().begin(op(), campaign, "SCENE",
					map("name", "Keeper's Hall", "location_ref", havenRef, "geometry",
							map("bounds_ft", List.of(0, 0, 140, 100)), "rooms",
							List.of(map("key", "keepers-wing", "name", "Keeper's Wing", "location_ref", havenRef,
									"polygon_ft",
									List.of(List.of(10, 10), List.of(120, 10), List.of(120, 70), List.of(10, 70))))));
			engine.maps().publish(op(), campaign, (String) prep.get("preparation"), null);

			// Call world_map:FACTS on the region
			Map<String, Object> facts = engine.worldMaps().facts(campaign, Map.of("location", regionRef));
			String json = Json.write(facts);
			assertTrue(json.length() <= CartoSchema.MAX_READ_PAGE_CHARS, "FACTS must fit 8,000 char budget");
			assertTrue(json.contains("Keeper's Wing"), "FACTS must report saved tactical room name: " + json);
			assertTrue(json.contains("110.0") && json.contains("60.0"),
					"FACTS must report 110x60 ft fixed dimensions: " + json);
			assertTrue(json.contains("chronicle"), "FACTS must include chronicle search reminder");
			assertTrue(json.contains("POPULATION"), "FACTS must include recorded population fact");
			assertTrue(json.contains("BEARING_FROM"), "FACTS must include materialized bearing fact");
			assertTrue(json.contains(ashfordRef), "FACTS must list descendant settlements and connections");
			assertTrue(json.contains("Missing population: Ashford"), "FACTS must flag settlement missing population");
		}
	}

	@Test
	void phase1ChecksCatchGeographicContradictionsAndClearWhenFixedOrAccepted() throws Exception {
		try (Engine engine = engine(tempDb("world-map-checks"))) {
			String campaign = committedCampaign(engine);
			engine.sessions().bootstrap(op(), campaign, null);
			WorldMapService wm = engine.worldMaps();

			Map<String, Object> region = engine.world().materialize(op(), campaign, null,
					map("name", "Ceyne Country", "kind", "REGION"), "GM");
			String regionRef = (String) region.get("ref");
			String manorRef = (String) engine.world().materialize(op(), campaign, null,
					map("name", "Greyfall Manor", "kind", "SITE", "parent", regionRef), "GM").get("ref");
			String wexRef = (String) engine.world().materialize(op(), campaign, null,
					map("name", "Wexbridge", "kind", "SETTLEMENT", "parent", regionRef, "connections",
							List.of(map("to", manorRef, "kind", "ROAD", "distance_miles", 8, "travel_minutes", 160))),
					"GM").get("ref");
			String unplacedRef = (String) engine.world().materialize(op(), campaign, null,
					map("name", "Sedge Holm", "kind", "SETTLEMENT", "parent", regionRef), "GM").get("ref");

			String sheet = (String) wm
					.sheet(op(), campaign, Map.of("location_ref", regionRef, "scale", "COUNTRY", "unit", "MILE",
							"origin", manorRef, "extent", Map.of("west", -40, "east", 40, "south", -40, "north", 40)))
					.get("sheet");

			// Author a sheet with deliberate contradictions across Phase 1 rules:
			// - greyfall at [0,0]
			// - wexbridge at [20,0] (20 miles away, but road connection says 8 miles -> LONGER_THAN_ROAD; missing population -> MISSING_POPULATION)
			// - wex-dup at [20,0] (same point -> DUPLICATE_PLACE)
			// - gullhead at [-30,0] in sea west of coast at x=-15 -> PLACE_IN_WATER
			// - dunsay at [10,10] with coastal fact -> NOT_ON_COAST
			// - ceyne river running N-S at x=8 (EAST of greyfall) with side_of greyfall direction SOUTH -> WRONG_SIDE!
			//   Also ends at [8,-5] in open country -> OPEN_RIVER!
			// - mill-brook STREAM crossing road at x=12 -> MUST NOT raise WAY_OVER_WATER!
			// - high-road via greyfall -> wexbridge crossing ceyne with no ford -> WAY_OVER_WATER + LONGER_THAN_ROAD!
			// - ghost-fact referring to 'missing-wood' -> UNKNOWN_KEY!
			wm.put(op(), campaign,
					Map.of("sheet", sheet, "elements",
							List.of(Map.of("key", "greyfall", "kind", "MANOR", "name", "Greyfall", "location_ref",
									manorRef, "at", List.of(0, 0), "origin", "ESTABLISHED"),
									Map.of("key", "wexbridge", "kind", "TOWN", "name", "Wexbridge", "location_ref",
											wexRef, "at", List.of(20, 0), "origin", "ESTABLISHED", "facts",
											List.of(Map.of("bearing_from", "greyfall", "direction", "W"),
													Map.of("within", "missing-wood"))),
									Map.of("key", "wex-dup", "kind", "TOWN", "name", "Wexbridge Town", "at",
											List.of(20, 0), "origin", "ESTABLISHED"),
									Map.of("key", "gullhead", "kind", "VILLAGE", "name", "Gullhead", "at",
											List.of(-30, 0), "origin", "ASSUMED"),
									Map.of("key", "dunsay", "kind", "VILLAGE", "name", "Dunsay", "at", List.of(10, 12),
											"origin", "ASSUMED", "facts", List.of(Map.of("coastal", true))),
									Map.of("key", "west-coast", "kind", "COAST", "land_has", "greyfall", "path",
											List.of(List.of(-15, 40), List.of(-15, 0), List.of(-15, -40)), "origin",
											"ESTABLISHED"),
									Map.of("key", "ceyne", "kind", "RIVER", "name", "The Ceyne", "path",
											List.of(List.of(8, 30), List.of(8, -5)), "origin", "ESTABLISHED", "facts",
											List.of(Map.of("side_of", "greyfall", "direction", "S"))),
									Map.of("key", "mill-brook", "kind", "STREAM", "name", "Mill Brook", "path",
											List.of(List.of(12, 10), List.of(12, -10)), "origin", "ASSUMED"),
									Map.of("key", "high-road", "kind", "ROAD", "name", "High Road", "via",
											List.of("greyfall", "wexbridge"), "origin", "ESTABLISHED"))));

			Map<String, Object> checked = wm.check(campaign, Map.of("sheet", sheet));
			assertTrue(Json.write(checked).length() <= CartoSchema.MAX_READ_PAGE_CHARS);
			@SuppressWarnings("unchecked")
			List<Map<String, Object>> findings = (List<Map<String, Object>>) checked.get("findings");
			List<String> rules = findings.stream().map(f -> String.valueOf(f.get("rule"))).toList();

			assertTrue(rules.contains("UNPLACED_LOCATION"),
					"Expected UNPLACED_LOCATION for " + unplacedRef + ": " + rules);
			assertTrue(rules.contains("DUPLICATE_PLACE"), "Expected DUPLICATE_PLACE: " + rules);
			assertTrue(rules.contains("PLACE_IN_WATER"), "Expected PLACE_IN_WATER: " + rules);
			assertTrue(rules.contains("NOT_ON_COAST"), "Expected NOT_ON_COAST: " + rules);
			assertTrue(rules.contains("WRONG_SIDE"), "Expected WRONG_SIDE for east river marked south: " + rules);
			assertTrue(rules.contains("WRONG_BEARING"), "Expected WRONG_BEARING (E drawn vs W recorded): " + rules);
			assertTrue(rules.contains("OPEN_RIVER"), "Expected OPEN_RIVER: " + rules);
			assertTrue(rules.contains("WAY_OVER_WATER"), "Expected WAY_OVER_WATER on Ceyne river: " + rules);
			assertTrue(rules.contains("LONGER_THAN_ROAD"), "Expected LONGER_THAN_ROAD (20 vs 8 mi): " + rules);
			assertTrue(rules.contains("MISSING_POPULATION"), "Expected MISSING_POPULATION: " + rules);
			assertTrue(rules.contains("UNKNOWN_KEY"), "Expected UNKNOWN_KEY for missing-wood: " + rules);
			assertTrue(rules.contains("UNSOURCED"), "Expected UNSOURCED for ESTABLISHED wex-dup: " + rules);

			// Verify STREAM (mill-brook) did NOT trigger WAY_OVER_WATER
			boolean streamFlagged = findings.stream().anyMatch(
					f -> "WAY_OVER_WATER".equals(f.get("rule")) && f.get("keys").toString().contains("mill-brook"));
			assertFalse(streamFlagged, "STREAM must never trigger WAY_OVER_WATER");

			// Fix DUPLICATE_PLACE via same_as + fix WAY_OVER_WATER by adding a FORD at [8, 0] + accept OPEN_RIVER
			wm.put(op(), campaign, Map.of("sheet", sheet, "elements",
					List.of(Map.of("key", "wex-dup", "facts", List.of(Map.of("same_as", "wexbridge"))),
							Map.of("key", "ceyne-ford", "kind", "FORD", "name", "Ceyne Ford", "crosses", "ceyne", "at",
									List.of(8, 0), "origin", "ESTABLISHED", "sources", List.of("event:1")),
							Map.of("key", "ceyne", "accept", List.of("OPEN_RIVER")))));

			Map<String, Object> afterFix = wm.check(campaign, Map.of("sheet", sheet));
			@SuppressWarnings("unchecked")
			List<Map<String, Object>> afterFindings = (List<Map<String, Object>>) afterFix.get("findings");
			List<String> afterRules = afterFindings.stream().map(f -> String.valueOf(f.get("rule"))).toList();
			assertFalse(afterRules.contains("DUPLICATE_PLACE"), "same_as must suppress DUPLICATE_PLACE");
			assertFalse(afterRules.contains("WAY_OVER_WATER"), "Adding FORD at crossing must clear WAY_OVER_WATER");
			assertFalse(afterRules.contains("OPEN_RIVER"), "accept list must silence OPEN_RIVER");
		}
	}

	@Test
	void riverOrderAndDuplicateConnectionChecksWork() throws Exception {
		try (Engine engine = engine(tempDb("world-map-river-order"))) {
			String campaign = committedCampaign(engine);
			engine.sessions().bootstrap(op(), campaign, null);
			WorldMapService wm = engine.worldMaps();

			Map<String, Object> region = engine.world().materialize(op(), campaign, null,
					map("name", "Vale", "kind", "REGION"), "GM");
			String regionRef = (String) region.get("ref");
			String aRef = (String) engine.world().materialize(op(), campaign, null,
					map("name", "Upper Ford", "kind", "SITE", "parent", regionRef), "GM").get("ref");
			String bRef = (String) engine.world().materialize(op(), campaign, null,
					map("name", "Lower Town", "kind", "SETTLEMENT", "parent", regionRef, "connections",
							List.of(map("to", aRef, "kind", "ROAD", "distance_miles", 40, "travel_minutes", 800))),
					"GM").get("ref");

			String sheet = (String) wm
					.sheet(op(), campaign, Map.of("location_ref", regionRef, "scale", "COUNTRY", "unit", "MILE",
							"origin", aRef, "extent", Map.of("west", -30, "east", 30, "south", -30, "north", 30)))
					.get("sheet");

			// River flows N->S from [0, 30] to [0, -30]; upper-ford is placed SOUTH of lower-town despite upstream_of!
			// Two roads connect upper-ford and lower-town -> DUPLICATE_CONNECTION + MUCH_SHORTER_THAN_ROAD (10 vs 40 mi)
			wm.put(op(), campaign,
					Map.of("sheet", sheet, "elements",
							List.of(Map.of("key", "upper-ford", "kind", "FORD", "name", "Upper Ford", "crosses",
									"vale-river", "location_ref", aRef, "at", List.of(0, -5), "origin", "ESTABLISHED",
									"facts", List.of(Map.of("upstream_of", "lower-town"))),
									Map.of("key", "lower-town", "kind", "TOWN", "name", "Lower Town", "location_ref",
											bRef, "population", 1200, "at", List.of(0, 5), "origin", "ESTABLISHED"),
									Map.of("key", "vale-river", "kind", "RIVER", "name", "Vale River", "path",
											List.of(List.of(0, 30), List.of(0, -30)), "origin", "ESTABLISHED"),
									Map.of("key", "road-a", "kind", "ROAD", "via", List.of("upper-ford", "lower-town"),
											"origin", "ASSUMED"),
									Map.of("key", "road-b", "kind", "ROAD", "via",
											List.of("upper-ford", List.of(2, 0), "lower-town"), "origin", "ASSUMED"))));

			Map<String, Object> checked = wm.check(campaign, Map.of("sheet", sheet));
			@SuppressWarnings("unchecked")
			List<Map<String, Object>> findings = (List<Map<String, Object>>) checked.get("findings");
			List<String> rules = findings.stream().map(f -> String.valueOf(f.get("rule"))).toList();
			assertTrue(rules.contains("WRONG_ORDER_ON_RIVER"), "Expected WRONG_ORDER_ON_RIVER: " + rules);
			assertTrue(rules.contains("DUPLICATE_CONNECTION"), "Expected DUPLICATE_CONNECTION: " + rules);
			assertTrue(rules.contains("MUCH_SHORTER_THAN_ROAD"), "Expected MUCH_SHORTER_THAN_ROAD: " + rules);
		}
	}
}
