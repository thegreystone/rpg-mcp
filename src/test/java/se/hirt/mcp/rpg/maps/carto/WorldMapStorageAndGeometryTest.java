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
import se.hirt.mcp.rpg.maps.carto.CartoGeometry.CoastInput;
import se.hirt.mcp.rpg.maps.carto.CartoGeometry.ExtentFt;
import se.hirt.mcp.rpg.maps.carto.CartoGeometry.LatticePoint;
import se.hirt.mcp.rpg.maps.carto.CartoGeometry.SeaGeometry;
import se.hirt.mcp.rpg.maps.carto.CartoSchema.Unit;
import se.hirt.mcp.rpg.protocol.ErrorCode;
import se.hirt.mcp.rpg.protocol.Json;
import se.hirt.mcp.rpg.protocol.RpgException;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static se.hirt.mcp.rpg.TestCampaigns.*;

/**
 * Step 1.1 & 1.2 tests: CartoSchema, CartoGeometry (units, splines with corners,
 * direction-canonical roughening, D19 zoom-ladder lattice, sea polygons, predicates),
 * WorldMapService CRUD, budgets, validation errors, and checkpoint rewind of V015 tables.
 */
class WorldMapStorageAndGeometryTest {

	@Test
	void schemaOverviewFitsBudgetAndSuggestsNearestKinds() {
		Map<String, Object> overview = CartoSchema.overview();
		String json = Json.write(overview);
		assertTrue(json.length() < 4_000, "SCHEMA overview must stay under 4,000 chars, got " + json.length());
		assertEquals(21, CartoSchema.landmarkIcons().size());
		assertEquals("icon-inn", CartoSchema.symbolForIcon("INN"));
		assertEquals("icon-altar", CartoSchema.symbolForIcon("ALTAR"));
		assertEquals("icon-volcano", CartoSchema.symbolForIcon("VOLCANO"));
		assertEquals("icon-oasis", CartoSchema.symbolForIcon("OASIS"));
		assertEquals("icon-mine", CartoSchema.symbolForIcon("MINE"));
		assertEquals("icon-port", CartoSchema.symbolForIcon("PORT"));

		Map<String, Object> riverSpec = CartoSchema.describeKind("RIVER");
		assertEquals("RIVER", riverSpec.get("kind"));
		assertNotNull(riverSpec.get("example"));

		RpgException ex = assertThrows(RpgException.class, () -> CartoSchema.describeKind("FORREST"));
		assertEquals(ErrorCode.VALIDATION_FAILED, ex.code());
		assertTrue(ex.getMessage().contains("FOREST"), ex.getMessage());
	}

	@Test
	void rougheningIsDirectionCanonicalAndFixesControlPoints() {
		double[][] forward = {{0, 0}, {5280 * 10, 5280 * 3}, {5280 * 24, -5280 * 5}};
		double[][] backward = {{5280 * 24, -5280 * 5}, {5280 * 10, 5280 * 3}, {0, 0}};

		double[][] rFwd = CartoGeometry.rough(forward, false, 0.12, 5280 * 2);
		double[][] rBwd = CartoGeometry.rough(backward, false, 0.12, 5280 * 2);

		assertEquals(rFwd.length, rBwd.length, "Forward and reversed roughening must emit identical vertex counts");
		assertTrue(rFwd.length > forward.length, "Should have subdivided long stretches");
		for (int i = 0; i < rFwd.length; i++) {
			double[] a = rFwd[i];
			double[] b = rBwd[rBwd.length - 1 - i];
			assertEquals(a[0], b[0], 1e-6, "X mismatch at vertex " + i);
			assertEquals(a[1], b[1], 1e-6, "Y mismatch at vertex " + i);
		}
		// Endpoints and middle control point never move
		assertEquals(forward[0][0], rFwd[0][0], 1e-9);
		assertEquals(forward[0][1], rFwd[0][1], 1e-9);
		assertEquals(forward[2][0], rFwd[rFwd.length - 1][0], 1e-9);
		assertEquals(forward[2][1], rFwd[rFwd.length - 1][1], 1e-9);

		// Deeper zoom subdivision keeps every coarser vertex untouched
		double[][] rFine = CartoGeometry.rough(forward, false, 0.12, 5280 * 0.5);
		assertTrue(rFine.length > rFwd.length);
		for (double[] coarse : rFwd) {
			boolean found = false;
			for (double[] fine : rFine) {
				if (StrictMath.hypot(coarse[0] - fine[0], coarse[1] - fine[1]) < 1e-6) {
					found = true;
					break;
				}
			}
			assertTrue(found, "Coarse vertex drifted under finer zoom subdivision");
		}
	}

	@Test
	void latticeIsLocalAndZoomLadderIndependentOfUnrelatedAreas() {
		double[][] woodA = CartoGeometry.expandBlob(0, 0, 5280 * 20, 5280 * 16, 0, 10);
		double[][] woodALarge = CartoGeometry.expandBlob(0, 0, 5280 * 30, 5280 * 24, 0, 10);
		double ftPerPx = (5280.0 * 100.0) / 980.0;

		List<LatticePoint> basePts = CartoGeometry.lattice(woodA, ftPerPx, 12.0, 101L, 0.38);
		List<LatticePoint> enlargedPts = CartoGeometry.lattice(woodALarge, ftPerPx, 12.0, 101L, 0.38);
		assertFalse(basePts.isEmpty());
		assertTrue(enlargedPts.size() > basePts.size());

		// Every single tree inside woodA stays at the EXACT same foot coordinates after enlarging
		for (LatticePoint p : basePts) {
			boolean match = enlargedPts.stream()
					.anyMatch(q -> Math.abs(q.xFt() - p.xFt()) < 1e-9 && Math.abs(q.yFt() - p.yFt()) < 1e-9);
			assertTrue(match, "Enlarging polygon moved an existing lattice stamp!");
		}
	}

	@Test
	void seaPolygonsSplitLandAndSeaUsingLandHasAndIslandHoles() {
		ExtentFt extent = new ExtentFt(-50 * 5280, 50 * 5280, -40 * 5280, 40 * 5280);
		double[][] coast = {{-15 * 5280, 40 * 5280}, {-12 * 5280, 0}, {-18 * 5280, -40 * 5280}};
		double[][] island = CartoGeometry.expandBlob(-32 * 5280, 0, 10 * 5280, 10 * 5280, 0, 12);

		SeaGeometry sea = CartoGeometry.buildSeaPolygons(extent, List.of(new CoastInput(coast, 10 * 5280, 0)),
				List.<double[][]> of(island));

		assertFalse(sea.isSea(10 * 5280, 0), "Eastern mainland should be land");
		assertTrue(sea.isSea(-42 * 5280, 0), "Western open water should be sea");
		assertFalse(sea.isSea(-32 * 5280, 0), "Island interior should be land (hole in sea)");

		// Outward sea-side offset must push island waterline into the sea, not inland
		double[][] offsetIsl = CartoGeometry.offsetTowardSea(island, 2 * 5280, true, sea);
		int seaHits = 0;
		for (double[] pt : offsetIsl) {
			if (sea.isSea(pt[0], pt[1])) {
				seaHits++;
			}
		}
		assertEquals(offsetIsl.length, seaHits, "All outward island waterline points must lie in sea");
	}

	@Test
	void splineWithCornersAndGeometricPredicatesWork() {
		double[][] lShape = {{0, 0}, {100, 0}, {100, 100}};
		Set<Integer> corners = new LinkedHashSet<>(List.of(1));
		double[][] sp = CartoGeometry.splineFeet(lShape, false, corners, 0.5);
		assertTrue(sp.length >= 3);
		// Corner vertex (100, 0) must be preserved sharply
		boolean hasCorner = false;
		for (double[] p : sp) {
			if (StrictMath.hypot(p[0] - 100, p[1]) < 1e-6) {
				hasCorner = true;
			}
		}
		assertTrue(hasCorner);

		// Ray casting & octant bearing
		double[][] southRiver = {{-50, -20}, {50, -20}};
		assertTrue(CartoGeometry.rayMeetsGeometry(0, 0, "S", southRiver, false));
		assertFalse(CartoGeometry.rayMeetsGeometry(0, 0, "N", southRiver, false));
		assertEquals("W", CartoGeometry.octantBearing(0, 0, -20, 2));
		assertEquals(1, CartoGeometry.octantDistance("W", "NW"));
	}

	@Test
	void sheetPutGetRemoveValidationBudgetsAndCheckpointRewind() throws Exception {
		try (Engine engine = engine(tempDb("world-map-storage"))) {
			String campaign = committedCampaign(engine);
			engine.sessions().bootstrap(op(), campaign, null);
			WorldMapService wm = engine.worldMaps();

			// Find a valid campaign location
			long locId = engine.db()
					.read(tx -> tx.query("SELECT id FROM location ORDER BY id LIMIT 1").getFirst().id());
			String locRef = "location:" + locId;

			// 1. Create checkpoint BEFORE world_map edits so we can verify V015 rewind at the end
			Map<String, Object> cp = engine.checkpoints().create(op(), campaign, "Before world sheet");
			String checkpointRef = (String) cp.get("checkpoint");

			// 2. Create DRAFT sheet
			Map<String, Object> created = wm.sheet(op(), campaign,
					Map.of("location_ref", locRef, "scale", "COUNTRY", "unit", "MILE", "origin", locRef, "extent",
							Map.of("west", -45, "east", 85, "south", -62, "north", 43), "title",
							Map.of("text", "The Western Marches", "position", "TOP_RIGHT")));
			String sheetRef = (String) created.get("sheet");
			assertEquals("sheet:1", sheetRef);
			assertEquals("DRAFT", created.get("status"));
			assertEquals(1L, ((Number) created.get("revision")).longValue());
			assertTrue(Json.write(created).length() <= CartoSchema.MAX_MUTATION_REPLY_CHARS);

			// 3. Structural validation is all-or-nothing and lists every violation
			RpgException badPut = assertThrows(RpgException.class, () -> wm.put(op(), campaign, Map.of("sheet",
					sheetRef, "elements",
					List.of(Map.of("key", "bad-kind", "kind", "FORREST", "at", List.of(0, 0), "origin", "ASSUMED"),
							Map.of("key", "outside", "kind", "TOWN", "name", "Faraway", "at", List.of(140, 3), "origin",
									"ESTABLISHED"),
							Map.of("key", "two-forms", "kind", "FOREST", "outline",
									List.of(List.of(0, 0), List.of(5, 0), List.of(5, 5)), "blob",
									Map.of("center", List.of(1, 1), "size", List.of(4, 4)), "origin", "INVENTED")))));
			assertEquals(ErrorCode.VALIDATION_FAILED, badPut.code());
			@SuppressWarnings("unchecked")
			List<Map<String, Object>> violations = (List<Map<String, Object>>) badPut.details().get("violations");
			assertTrue(violations.size() >= 3, "Expected all 3 violations reported: " + violations);
			assertTrue(Json.write(violations).contains("FOREST"));
			assertTrue(Json.write(violations).contains("Widen the extent to east 140"));

			// Verify nothing was persisted by the rejected batch
			Map<String, Object> afterBad = wm.get(campaign, Map.of("sheet", sheetRef));
			assertEquals(0, ((Number) afterBad.get("total_elements")).intValue());

			// 4. PUT budget enforcement (> 40 elements)
			List<Map<String, Object>> tooMany = new ArrayList<>();
			for (int i = 0; i < 41; i++) {
				tooMany.add(Map.of("key", "p" + i, "kind", "HAMLET", "name", "H" + i, "at", List.of(i, 0), "origin",
						"INVENTED"));
			}
			RpgException overLimit = assertThrows(RpgException.class,
					() -> wm.put(op(), campaign, Map.of("sheet", sheetRef, "elements", tooMany)));
			assertEquals(ErrorCode.VALIDATION_FAILED, overLimit.code());
			assertTrue(overLimit.getMessage().contains("Split the call"));

			// 5. Valid PUT batch (places + landmark with icon + road via place keys + forest blob)
			Map<String, Object> putReply = wm.put(op(), campaign,
					Map.of("sheet", sheetRef, "elements", List.of(
							Map.of("key", "port-haven", "kind", "CITY", "name", "Port Haven", "location_ref", locRef,
									"at", List.of(0, 0), "population", 12000, "origin", "ESTABLISHED"),
							Map.of("key", "red-lantern", "kind", "INN", "name", "The Red Lantern Inn", "at",
									List.of(14.5, -8.25), "origin", "ESTABLISHED"),
							Map.of("key", "altar-of-doom", "kind", "LANDMARK", "name", "The Altar of Doom", "icon",
									"ALTAR", "at", List.of(8, 12), "origin", "ESTABLISHED", "visibility", "GM_ONLY"),
							Map.of("key", "high-road", "kind", "ROAD", "name", "The High Road", "via",
									List.of("port-haven", List.of(7, -4), "red-lantern"), "origin", "ESTABLISHED"),
							Map.of("key", "elder-wood", "kind", "FOREST", "name", "Elder Wood", "blob",
									Map.of("center", List.of(8, 12), "size", List.of(16, 12), "rotate", -15), "origin",
									"ESTABLISHED"))));
			assertEquals(5, ((Number) putReply.get("added")).intValue());
			assertEquals(0, ((Number) putReply.get("changed")).intValue());
			assertEquals(2L, ((Number) putReply.get("revision")).longValue());
			assertNotNull(putReply.get("derived"));
			assertTrue(Json.write(putReply).length() <= CartoSchema.MAX_MUTATION_REPLY_CHARS);

			// 6. GET round-trips exact sheet.unit coordinates and keeps via symbolic keys unflattened
			Map<String, Object> got = wm.get(campaign, Map.of("sheet", sheetRef));
			assertEquals(5, ((Number) got.get("total_elements")).intValue());
			assertTrue(Json.write(got).length() <= CartoSchema.MAX_READ_PAGE_CHARS);
			@SuppressWarnings("unchecked")
			List<Map<String, Object>> elems = (List<Map<String, Object>>) got.get("elements");
			Map<String, Object> inn = elems.stream().filter(e -> "red-lantern".equals(e.get("key"))).findFirst()
					.orElseThrow();
			assertEquals(List.of(14.5, -8.25), inn.get("at"));
			Map<String, Object> road = elems.stream().filter(e -> "high-road".equals(e.get("key"))).findFirst()
					.orElseThrow();
			assertEquals(List.of("port-haven", List.of(7.0, -4.0), "red-lantern"), road.get("via"));

			// 7. Promote sheet to LIVE and verify second LIVE sheet at same (location, scale) conflicts
			Map<String, Object> live = wm.sheet(op(), campaign,
					Map.of("sheet", sheetRef, "status", "LIVE", "expected_revision", 2));
			assertEquals("LIVE", live.get("status"));
			RpgException dupLive = assertThrows(RpgException.class,
					() -> wm.sheet(op(), campaign, Map.of("location_ref", locRef, "scale", "COUNTRY", "status", "LIVE",
							"extent", Map.of("west", -10, "east", 10, "south", -10, "north", 10))));
			assertEquals(ErrorCode.CONFLICT, dupLive.code());

			// 8. REMOVE deletes element + its history rows cleanly
			Map<String, Object> rem = wm.remove(op(), campaign,
					Map.of("sheet", sheetRef, "keys", List.of("altar-of-doom")));
			assertEquals(1, ((Number) rem.get("removed")).intValue());
			long histCount = engine.db().read(
					tx -> tx.count("SELECT COUNT(*) FROM world_element_history WHERE element_key = 'altar-of-doom'"));
			assertEquals(0L, histCount, "REMOVE is a correction and must delete history rows");

			// 9. Paging test: add enough elements with character text to exceed 8,000 chars and verify pages stay <= 8,000
			for (int batch = 0; batch < 2; batch++) {
				List<Map<String, Object>> many = new ArrayList<>();
				String longText = "Rolling chalk downs with scattered cairns and hedgerows ".repeat(4);
				for (int i = 0; i < 20; i++) {
					int n = batch * 20 + i;
					var e = new LinkedHashMap<String, Object>();
					e.put("key", "site-" + n);
					e.put("kind", "HAMLET");
					e.put("name", "Hamlet " + n);
					e.put("at", List.of(-40 + n, 10));
					e.put("origin", "INVENTED");
					e.put("character", longText);
					many.add(e);
				}
				wm.put(op(), campaign, Map.of("sheet", sheetRef, "elements", many));
			}
			String cursor = null;
			int totalSeen = 0;
			int pages = 0;
			do {
				var q = new LinkedHashMap<String, Object>();
				q.put("sheet", sheetRef);
				if (cursor != null) {
					q.put("cursor", cursor);
				}
				Map<String, Object> pg = wm.get(campaign, q);
				assertTrue(Json.write(pg).length() <= CartoSchema.MAX_READ_PAGE_CHARS,
						"GET page exceeded 8,000 chars: " + Json.write(pg).length());
				totalSeen += ((List<?>) pg.get("elements")).size();
				cursor = (String) pg.get("next_cursor");
				pages++;
			} while (cursor != null && pages < 20);
			assertTrue(pages >= 2, "Expected multi-page GET");
			assertEquals(44, totalSeen);

			// 10. Checkpoint restore rewinds all V015 tables back to zero
			engine.checkpoints().restore(op(), campaign, checkpointRef, "Verify V015 rewind");
			long sheetsAfter = engine.db().read(tx -> tx.count("SELECT COUNT(*) FROM world_sheet"));
			long elemsAfter = engine.db().read(tx -> tx.count("SELECT COUNT(*) FROM world_element"));
			long histAfter = engine.db().read(tx -> tx.count("SELECT COUNT(*) FROM world_element_history"));
			assertEquals(0L, sheetsAfter);
			assertEquals(0L, elemsAfter);
			assertEquals(0L, histAfter);
		}
	}

	@Test
	void unitConversionRoundTripsAllFiveUnits() {
		assertEquals(5280.0, Unit.MILE.toFeet(1.0), 1e-9);
		assertEquals(3.0, Unit.YARD.toFeet(1.0), 1e-9);
		assertEquals(1.0, Unit.FOOT.toFeet(1.0), 1e-9);
		assertEquals(1.0, Unit.METER.fromFeet(Unit.METER.toFeet(1.0)), 1e-9);
		assertEquals(10.5, CartoGeometry.roundUnit(Unit.KM.fromFeet(Unit.KM.toFeet(10.5))), 1e-9);
	}
}
