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
package se.hirt.mcp.rpg.maps;

import org.junit.jupiter.api.Test;
import se.hirt.mcp.rpg.Engine;
import se.hirt.mcp.rpg.maps.carto.WorldMapService;
import se.hirt.mcp.rpg.persistence.Database;
import se.hirt.mcp.rpg.protocol.Ref;
import se.hirt.mcp.rpg.world.TravelJourneyService;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static se.hirt.mcp.rpg.TestCampaigns.*;

/**
 * Step 1.5 tests verifying that {@link WorldGeography} routes travel heading, connection-scoped
 * risk direction, roadside encounter bends, roadside terrain, and regional anchors through
 * {@code LIVE} {@code world_sheet}s (finest scale first, mid-journey road edits reflected cleanly)
 * with fallback to legacy {@code map_feature} rows only when no {@code LIVE} sheet resolves the
 * request.
 */
class SheetTravelTest {

	@Test
	void liveSheetDrivesAuthoredRiskDirectionRoadBendsTerrainFinerScalePrecedenceAndMidJourneyEdit() throws Exception {
		try (Engine engine = engine(tempDb("sheet-travel"))) {
			String campaign = committedCampaign(engine);
			engine.sessions().bootstrap(op(), campaign, null);
			long cid = Ref.id(campaign, Ref.CAMPAIGN);

			String regionRef = (String) engine.world()
					.materialize(op(), campaign, null, map("name", "Oakshire", "kind", "REGION"), "GM").get("ref");
			String westRef = (String) engine.world().materialize(op(), campaign, null,
					map("name", "Westport", "kind", "SETTLEMENT", "parent", regionRef, "population", 1800), "GM")
					.get("ref");
			Map<String, Object> eastLoc = engine.world().materialize(op(), campaign, null,
					map("name", "Eastgate", "kind", "SETTLEMENT", "parent", regionRef, "population", 2400,
							"connections",
							List.of(map("to", westRef, "kind", "ROAD", "distance_miles", 10, "travel_minutes", 200))),
					"GM");
			String eastRef = (String) eastLoc.get("ref");
			String connRef = engine.db().read(tx -> Ref.of(Ref.CONNECTION, tx
					.queryOne("SELECT id FROM location_connection WHERE campaign_id = ? ORDER BY id DESC LIMIT 1", cid)
					.orElseThrow().id()));

			// Place party at Westport and author a LIVE COUNTRY sheet with a curved road through Deep Wood
			engine.rest().override(op(), campaign, "SET_LOCATION", "character:1",
					map("location", westRef, "clear_map_position", true), "Start party at Westport.", null);
			WorldMapService wm = engine.worldMaps();
			String countrySheet = (String) wm.sheet(op(), campaign,
					map("location_ref", regionRef, "scale", "COUNTRY", "unit", "MILE", "origin", westRef, "extent",
							map("west", -5, "east", 15, "south", -8, "north", 8), "origin_latitude", 44.0,
							"origin_longitude", 2.0, "status", "LIVE"))
					.get("sheet");

			// Note: road is authored eastgate -> westport, so authored_at_fraction=0.25 sits 25% from Eastgate (75% from Westport!)
			wm.put(op(), campaign,
					map("sheet", countrySheet, "elements", List.of(
							map("key", "westport", "kind", "TOWN", "name", "Westport", "location_ref", westRef, "at",
									List.of(0, 0), "population", 1800, "origin", "ESTABLISHED"),
							map("key", "eastgate", "kind", "TOWN", "name", "Eastgate", "location_ref", eastRef, "at",
									List.of(10, 0), "population", 2400, "origin", "ESTABLISHED"),
							map("key", "deep-wood", "kind", "FOREST", "name", "Deep Wood", "origin", "ESTABLISHED",
									"outline", List.of(List.of(2, -5), List.of(9, -5), List.of(9, 5), List.of(2, 5))),
							map("key", "king-road", "kind", "ROAD", "name", "King's Road", "origin", "ESTABLISHED",
									"via", List.of("eastgate", List.of(5, 2), "westport")))));

			// Define connection-scoped fixed risk at fraction 0.5 along road -> interrupts midpoint (100 min = 6000 s)
			var journeys = new TravelJourneyService(engine.db(), engine.roller());
			journeys.defineRisk(op(), campaign, connRef,
					map("authored_at_fraction", 0.25, "frequency_seconds", 36000, "chance_percent", 0));

			// Moving Westport -> Eastgate (reverse of eastgate -> westport road) hits risk at 75% (9000 s of 12000 s)!
			Map<String, Object> moveRes = engine.world().move(op(), campaign, eastRef, null, false, null,
					"Travel east along King's Road.");
			assertEquals("INTERRUPTED", moveRes.get("status"), "Expected authored risk interruption: " + moveRes);
			assertEquals(9000L, ((Number) moveRes.get("elapsed_seconds")).longValue(),
					"Connection risk direction must follow LIVE sheet road direction (0.25 from eastgate = 0.75 from westport = 9000 s)");

			Map<String, Object> doc1 = engine.db()
					.read(tx -> TravelJourneyService.encounterSceneDocument(tx, cid, null));
			assertEquals(countrySheet, doc1.get("frame_ref"), "Encounter scene must resolve from LIVE sheet");
			assertEquals(Boolean.TRUE, doc1.get("route_geometry_known"));
			@SuppressWarnings("unchecked")
			List<Double> anchor1 = (List<Double>) doc1.get("journey_world_anchor_ft");
			// Curve bows north (+Y) along [10,0] -> [5,2] -> [0,0], so y at 25% from Eastgate is strongly positive
			assertTrue(anchor1.get(1) > 4_000.0,
					"Encounter anchor should reflect northern road bend (+Y ft), got " + anchor1);
			@SuppressWarnings("unchecked")
			List<Map<String, Object>> features1 = (List<Map<String, Object>>) doc1.get("features");
			assertTrue(features1.stream().anyMatch(f -> "FOREST".equals(f.get("kind"))),
					"Roadside encounter inside Deep Wood must include clipped FOREST terrain: " + features1);

			// regionalAnchor resolves through WorldGeography with sheet frame + terrain + lat/lon
			Map<String, Object> regAnchor = engine.db()
					.read(tx -> MapAuthoringService.regionalAnchor(tx, cid, null, connRef, westRef, 5.0));
			assertEquals(countrySheet, regAnchor.get("frame_ref"));
			assertEquals(countrySheet, regAnchor.get("sheet_ref"));
			assertTrue(((List<?>) regAnchor.get("terrain")).contains("FOREST"));
			assertNotNull(regAnchor.get("geographic_position"));

			// Mid-journey edit: bend road south to [5, -2] on LIVE sheet -> encounter anchor moves south cleanly!
			wm.put(op(), campaign,
					map("sheet", countrySheet, "elements",
							List.of(map("key", "king-road", "kind", "ROAD", "name", "King's Road", "origin",
									"ESTABLISHED", "via", List.of("eastgate", List.of(5, -2), "westport")))));
			Map<String, Object> doc2 = engine.db()
					.read(tx -> TravelJourneyService.encounterSceneDocument(tx, cid, null));
			@SuppressWarnings("unchecked")
			List<Double> anchor2 = (List<Double>) doc2.get("journey_world_anchor_ft");
			assertTrue(anchor2.get(1) < -4_000.0,
					"Mid-journey road edit should move encounter anchor south (-Y ft), got " + anchor2);

			// Finer-scale LIVE LOCAL sheet overrides coarser COUNTRY sheet!
			String localSheet = (String) wm
					.sheet(op(), campaign,
							map("location_ref", regionRef, "scale", "LOCAL", "unit", "MILE", "origin", westRef,
									"extent", map("west", -2, "east", 12, "south", -6, "north", 6), "status", "LIVE"))
					.get("sheet");
			wm.put(op(), campaign, map("sheet", localSheet, "elements", List.of(
					map("key", "w", "kind", "TOWN", "name", "Westport", "location_ref", westRef, "at", List.of(0, 0),
							"origin", "ESTABLISHED"),
					map("key", "e", "kind", "TOWN", "name", "Eastgate", "location_ref", eastRef, "at", List.of(10, 0),
							"origin", "ESTABLISHED"),
					map("key", "hills", "kind", "HILLS", "origin", "ESTABLISHED", "outline",
							List.of(List.of(1, -3), List.of(9, -3), List.of(9, 3), List.of(1, 3))),
					map("key", "local-road", "kind", "ROAD", "origin", "ESTABLISHED", "via", List.of("w", "e")))));

			Map<String, Object> doc3 = engine.db()
					.read(tx -> TravelJourneyService.encounterSceneDocument(tx, cid, null));
			assertEquals(localSheet, doc3.get("frame_ref"), "Finer-scale LOCAL sheet must outrank COUNTRY sheet");
			@SuppressWarnings("unchecked")
			List<Map<String, Object>> features3 = (List<Map<String, Object>>) doc3.get("features");
			assertTrue(features3.stream().anyMatch(f -> "HILL".equals(f.get("kind"))),
					"HILLS on LOCAL sheet must map to travel biome HILL: " + features3);
		}
	}

	@Test
	void draftSheetIsIgnoredAndLegacyAtlasFallbackStillWorks() throws Exception {
		try (Engine engine = engine(tempDb("sheet-travel-fallback"))) {
			String campaign = committedCampaign(engine);
			engine.sessions().bootstrap(op(), campaign, null);
			long cid = Ref.id(campaign, Ref.CAMPAIGN);

			String regionRef = (String) engine.world()
					.materialize(op(), campaign, null, map("name", "Legacy Vale", "kind", "REGION"), "GM").get("ref");
			String townARef = (String) engine.world().materialize(op(), campaign, null,
					map("name", "Alpha", "kind", "SETTLEMENT", "parent", regionRef), "GM").get("ref");
			String townBRef = (String) engine.world().materialize(op(), campaign, null,
					map("name", "Beta", "kind", "SETTLEMENT", "parent", regionRef, "connections",
							List.of(map("to", townARef, "kind", "ROAD", "distance_miles", 5, "travel_minutes", 100))),
					"GM").get("ref");
			long connId = engine.db().read(tx -> tx
					.queryOne("SELECT id FROM location_connection WHERE campaign_id = ? ORDER BY id DESC LIMIT 1", cid)
					.orElseThrow().id());

			// Publish a legacy REGION map via internal publishRegionInTx
			Map<String, Object> proposal = map("name", "Legacy Vale", "location_ref", regionRef, "geometry",
					map("bounds_ft", List.of(0, 0, 52800, 52800)), "rooms",
					List.of(map("key", "a", "name", "Alpha", "location_ref", townARef, "point_ft",
							List.of(5280, 10000)),
							map("key", "b", "name", "Beta", "location_ref", townBRef, "point_ft",
									List.of(31680, 10000))),
					"connections",
					List.of(map("key", "old-road", "from", "a", "to", "b", "connection_ref", "connection:" + connId)),
					"features", List.of(map("key", "old-road", "kind", "ROAD", "graph_ref", "old-road", "path_ft",
							List.of(List.of(5280, 10000), List.of(31680, 10000)))));
			engine.db().mutate(Database.Mutation.of("legacy_region_fixture", cid, op(), "GM", Map.of()),
					tx -> engine.maps().publishRegionInTx(tx, cid, proposal));

			// Create a DRAFT world_sheet (NOT LIVE) — WorldGeography must ignore DRAFT and fall back to legacy atlas!
			String draftSheet = (String) engine.worldMaps()
					.sheet(op(), campaign,
							map("location_ref", regionRef, "scale", "COUNTRY", "unit", "MILE", "origin", townARef,
									"extent", map("west", -10, "east", 10, "south", -10, "north", 10), "status",
									"DRAFT"))
					.get("sheet");
			engine.worldMaps().put(op(), campaign, map("sheet", draftSheet, "elements", List.of(
					map("key", "a", "kind", "TOWN", "name", "Alpha", "location_ref", townARef, "at", List.of(0, 0),
							"origin", "ESTABLISHED"),
					map("key", "b", "kind", "TOWN", "name", "Beta", "location_ref", townBRef, "at", List.of(5, 0),
							"origin", "ESTABLISHED"),
					map("key", "draft-road", "kind", "ROAD", "origin", "ESTABLISHED", "via", List.of("a", "b")))));

			var route = engine.db().read(tx -> WorldGeography.route(tx, cid, connId)).orElseThrow();
			assertFalse(route.isSheet(), "DRAFT sheet must not answer travel; legacy atlas should answer");
			assertTrue(route.frameRef().startsWith("atlas:"),
					"Expected atlas:N frame fallback; got " + route.frameRef());

			// Promote sheet to LIVE -> WorldGeography now switches cleanly to sheet:N!
			engine.worldMaps().sheet(op(), campaign, map("sheet", draftSheet, "status", "LIVE"));
			var liveRoute = engine.db().read(tx -> WorldGeography.route(tx, cid, connId)).orElseThrow();
			assertTrue(liveRoute.isSheet(), "LIVE sheet must take precedence over legacy atlas");
			assertEquals(draftSheet, liveRoute.frameRef());
		}
	}
}
