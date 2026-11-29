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
import se.hirt.mcp.rpg.maps.PngCodec;
import se.hirt.mcp.rpg.maps.PngCodec.Raster;
import se.hirt.mcp.rpg.maps.carto.CartoChecker.ResolvedSheet;
import se.hirt.mcp.rpg.maps.carto.CartoGeometry.ExtentFt;
import se.hirt.mcp.rpg.maps.carto.Cartographer.RenderResult;
import se.hirt.mcp.rpg.maps.carto.SettlementFabric.GeneratedHouse;
import se.hirt.mcp.rpg.maps.carto.SvgWriter.TextMode;
import se.hirt.mcp.rpg.maps.carto.WorldMapService.SheetRenderResponse;
import se.hirt.mcp.rpg.protocol.Json;
import se.hirt.mcp.rpg.protocol.Ref;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static se.hirt.mcp.rpg.TestCampaigns.*;

/**
 * Phase 2 settlement &amp; site tests:
 * <ul>
 * <li><strong>Dunmore</strong> ({@code docs/examples/proto/dunmore.json}): ingestion under budget,
 * {@code 0 WARN}, procedural town fabric rendering, JSVG agreement, and the 4-part D19 town
 * locality suite (add church &amp; churchyard, add lane, lower district density, zoomed
 * window).</li>
 * <li><strong>Greyfall Manor</strong> ({@code docs/examples/proto/greyfall-manor.json}): site plan
 * with non-numeric {@code due}, {@code FOOTINGS} cottages, walled orchard, multi-wing hall,
 * {@code 0 WARN}, and broken-river {@code WRONG_SIDE} variant.</li>
 * <li><strong>Saltwind Harbour</strong>: invented walled river-mouth harbour city with piers,
 * docks, coastal bay, wide river mouth, curtain wall &amp; bastions, and
 * {@code style.label_mode = NUMBERED_KEY} marginal key legend.</li>
 * <li><strong>PopulationModel &amp; all 8 Phase 2 settlement checks</strong>: unit &amp; end-to-end
 * verification of every rule ({@code SIZE_MISMATCH}, {@code ENTRANCE_NOT_FACING},
 * {@code SIZE_CONTRADICTED} for both declared facts and saved {@code map_scene} bounds,
 * {@code BUILDING_OVERLAP}, {@code STREET_THROUGH_WALL}, {@code SURFACE_UNSTATED},
 * {@code EMPTY_OPEN_SPACE}, {@code REGULAR_WALL}).</li>
 * </ul>
 */
class WorldMapSettlementTest {

	@Test
	void dunmoreSettlementPlateRendersCleanlyAndHonoursStrictD19TownLocality() throws Exception {
		try (Engine engine = engine(tempDb("settlement-dunmore"))) {
			String campaign = committedCampaign(engine);
			engine.sessions().bootstrap(op(), campaign, null);
			WorldMapService wm = engine.worldMaps();

			String sheet = loadProtoFixture(engine, campaign, "docs/examples/proto/dunmore.json", "Dunmore",
					"SETTLEMENT", 12);

			// 1. CHECK: 0 WARN, SURFACE_UNSTATED NOTE on market, NO REGULAR_WALL on curved city wall
			Map<String, Object> check = wm.check(campaign, map("sheet", sheet));
			@SuppressWarnings("unchecked")
			List<Map<String, Object>> findings = (List<Map<String, Object>>) check.get("findings");
			List<Map<String, Object>> warns = findings.stream().filter(f -> "WARN".equals(f.get("level"))).toList();
			assertTrue(warns.isEmpty(), "Dunmore should produce 0 WARN findings, got: " + warns);
			assertTrue(findings.stream().anyMatch(f -> "SURFACE_UNSTATED".equals(f.get("rule"))),
					"Expected SURFACE_UNSTATED NOTE on Dunmore market square: " + findings);
			assertFalse(findings.stream().anyMatch(f -> "REGULAR_WALL".equals(f.get("rule"))),
					"Curved irregular Dunmore wall must not trigger REGULAR_WALL: " + findings);

			// 2. Render & verify JSVG agreement + write visual review deliverables
			RenderResult baseRender = renderPlateAndVerify(engine, campaign, sheet, "dunmore",
					List.of("s-wall-tower", "s-wall-gate", "s-crown"));
			assertTrue(baseRender.generatedHouses().size() >= 150,
					"Expected dense procedural town fabric inside Dunmore wall, got: "
							+ baseRender.generatedHouses().size());

			// 3. D19 Town Locality edit 1: add churchyard (GREEN) + new church (BUILDING, 3 parts)
			double yScale = 1.54;
			List<Object> churchyardOutline = List.of(dunmorePt(372, 536, yScale), dunmorePt(486, 524, yScale),
					dunmorePt(494, 596, yScale), dunmorePt(380, 608, yScale));
			Map<String, Object> edit1 = wm.put(op(), campaign,
					map("sheet", sheet, "elements", List.of(
							map("key", "churchyard", "kind", "GREEN", "origin", "INVENTED", "curve", "STRAIGHT",
									"outline", churchyardOutline),
							map("key", "st-aldhelm", "kind", "BUILDING", "use", "CHURCH", "name", "New church", "roof",
									"LEAD", "rank", 3, "origin", "INVENTED", "since", "Day 230", "parts",
									List.of(dunmoreRect(388, 556, 86, 26, -6, yScale),
											dunmoreRect(404, 541, 24, 56, -6, yScale),
											dunmoreRect(462, 552, 20, 30, -6, yScale))))));
			assertBudget(edit1, CartoSchema.MAX_MUTATION_REPLY_CHARS, "dunmore church edit");

			RenderResult afterChurch = renderRaw(engine, sheet, null);
			List<Integer> cyPt = dunmorePt(432, 566, yScale);
			double cyCenterXFt = cyPt.get(0) * 3.0;
			double cyCenterYFt = cyPt.get(1) * 3.0;
			HouseDiff churchDiff = diffHouses(baseRender.generatedHouses(), afterChurch.generatedHouses(), cyCenterXFt,
					cyCenterYFt);
			assertEquals(0, churchDiff.moved, "Adding a church & churchyard must move 0 existing houses");
			assertTrue(churchDiff.removed > 0, "Churchyard must clear existing procedural houses underneath it");
			// Churchyard is ~564x340 ft (half-diagonal ~329 ft); furthest changed house must stay within half-diag + 2 lots (~425 ft)
			assertTrue(churchDiff.furthestChangeFt <= 425.0,
					"All house changes must stay within churchyard + 2 lots (<= 425 ft from center), got: "
							+ churchDiff.furthestChangeFt + " ft");

			// 4. D19 Town Locality edit 2: add a new lane (STREET, rank 2)
			Map<String, Object> edit2 = wm.put(op(), campaign, map("sheet", sheet, "elements", List.of(map("key",
					"new-lane", "kind", "STREET", "rank", 2, "origin", "INVENTED", "via",
					List.of(dunmorePt(740, 500, yScale), dunmorePt(800, 520, yScale), dunmorePt(826, 560, yScale))))));
			assertBudget(edit2, CartoSchema.MAX_MUTATION_REPLY_CHARS, "dunmore lane edit");

			RenderResult afterLane = renderRaw(engine, sheet, null);
			List<Integer> laneMid = dunmorePt(790, 520, yScale);
			HouseDiff laneDiff = diffHouses(afterChurch.generatedHouses(), afterLane.generatedHouses(),
					laneMid.get(0) * 3.0, laneMid.get(1) * 3.0);
			assertEquals(0, laneDiff.moved, "Adding a new lane must move 0 existing houses");
			assertTrue(laneDiff.added + laneDiff.removed > 0, "New lane should add/adjust houses along its frontage");
			assertTrue(laneDiff.furthestChangeFt <= 340.0,
					"New lane changes must stay local to the new lane (<= 340 ft), got: " + laneDiff.furthestChangeFt);

			// 5. D19 Town Locality edit 3: lower High Town density from MEDIUM to LOW
			Map<String, Object> edit3 = wm.put(op(), campaign,
					map("sheet", sheet, "elements", List.of(map("key", "high-town", "density", "LOW"))));
			assertBudget(edit3, CartoSchema.MAX_MUTATION_REPLY_CHARS, "dunmore high-town density edit");

			RenderResult afterThin = renderRaw(engine, sheet, null);
			// High Town spans x >= 18 yd (54 ft)
			Map<String, GeneratedHouse> beforeMap = indexHouses(afterLane.generatedHouses());
			Map<String, GeneratedHouse> afterMap = indexHouses(afterThin.generatedHouses());
			int moved = 0;
			int outsideChanged = 0;
			int highTownBefore = 0;
			int highTownAfter = 0;
			for (GeneratedHouse h : beforeMap.values()) {
				if (h.cxFt() >= 54.0) {
					highTownBefore++;
				}
				GeneratedHouse a = afterMap.get(h.id());
				if (a == null) {
					if (h.cxFt() < 54.0) {
						outsideChanged++;
					}
				} else if (!sameHouseGeometry(h, a)) {
					moved++;
				}
			}
			for (GeneratedHouse h : afterMap.values()) {
				if (h.cxFt() >= 54.0) {
					highTownAfter++;
				}
				if (!beforeMap.containsKey(h.id()) && h.cxFt() < 54.0) {
					outsideChanged++;
				}
			}
			assertEquals(0, moved, "Changing High Town density must move 0 houses");
			assertEquals(0, outsideChanged, "Changing High Town density must change 0 houses outside High Town");
			assertTrue(highTownAfter < highTownBefore, "Lowering High Town density must reduce house count inside it ("
					+ highTownBefore + " -> " + highTownAfter + ")");

			// 6. D19 Zoomed window parity: generated houses inside window match full-sheet coordinates identically
			ExtentFt winFt = new ExtentFt(-459.0 * 3.0, -105.0 * 3.0, -490.0 * 3.0, -228.0 * 3.0);
			RenderResult zoomed = renderRaw(engine, sheet, winFt);
			Map<String, GeneratedHouse> zoomedMap = indexHouses(zoomed.generatedHouses());
			int checkedInWindow = 0;
			for (GeneratedHouse h : afterThin.generatedHouses()) {
				if (winFt.contains(h.cxFt(), h.cyFt(), 0.0)) {
					GeneratedHouse zh = zoomedMap.get(h.id());
					assertNotNull(zh, "House " + h.id() + " missing in zoomed window");
					assertTrue(sameHouseGeometry(h, zh),
							"Zoomed window drifted house " + h.id() + ": full=" + h + " zoom=" + zh);
					checkedInWindow++;
				}
			}
			assertTrue(checkedInWindow >= 10,
					"Expected >= 10 procedural houses inside churchyard zoom window, got " + checkedInWindow);
		}
	}

	@Test
	void greyfallManorSitePlateRendersCleanlyAndBrokenRiverTriggersWrongSide() throws Exception {
		try (Engine engine = engine(tempDb("site-greyfall-manor"))) {
			String campaign = committedCampaign(engine);
			engine.sessions().bootstrap(op(), campaign, null);
			WorldMapService wm = engine.worldMaps();

			String sheet = loadProtoFixture(engine, campaign, "docs/examples/proto/greyfall-manor.json",
					"Greyfall Manor", "SITE", 12);

			// 1. CHECK: 0 WARN (validates faces: square, size: [110,60], side_of: hall S, non-numeric due)
			Map<String, Object> check = wm.check(campaign, map("sheet", sheet));
			@SuppressWarnings("unchecked")
			List<Map<String, Object>> findings = (List<Map<String, Object>>) check.get("findings");
			List<Map<String, Object>> warns = findings.stream().filter(f -> "WARN".equals(f.get("level"))).toList();
			assertTrue(warns.isEmpty(), "Greyfall Manor should produce 0 WARN findings, got: " + warns);

			// Verify non-numeric due ("Martinmas") persisted cleanly on new-cot-1
			Map<String, Object> readCot = wm.get(campaign, map("sheet", sheet, "keys", List.of("new-cot-1")));
			@SuppressWarnings("unchecked")
			List<Map<String, Object>> readEls = (List<Map<String, Object>>) readCot.get("elements");
			assertEquals(1, readEls.size());
			assertEquals("FOOTINGS", readEls.get(0).get("status"));
			assertEquals("Martinmas", readEls.get(0).get("due"));

			// 2. Render 1024px, 2048px & SVG + JSVG agreement
			renderPlateAndVerify(engine, campaign, sheet, "manor", List.of("s-crown", "s-crown-small", "s-wall-gate"));

			// 3. Deliberate broken variant (from examples.py): move Ceyne to run down the east side -> WRONG_SIDE WARN
			wm.put(op(), campaign,
					map("sheet", sheet, "elements",
							List.of(map("key", "ceyne", "path", List.of(List.of(658, 514), List.of(680, 294),
									List.of(718, 74), List.of(690, -126), List.of(608, -316), List.of(528, -526))))));
			Map<String, Object> brokenCheck = wm.check(campaign, map("sheet", sheet));
			@SuppressWarnings("unchecked")
			List<Map<String, Object>> brokenFindings = (List<Map<String, Object>>) brokenCheck.get("findings");
			assertTrue(
					brokenFindings.stream()
							.anyMatch(f -> "WRONG_SIDE".equals(f.get("rule")) && "WARN".equals(f.get("level"))),
					"Moving the Ceyne east of the hall must trigger WRONG_SIDE WARN: " + brokenFindings);
		}
	}

	@Test
	void saltwindHarbourWalledRiverMouthCityWithNumberedKeyRendersCleanly() throws Exception {
		try (Engine engine = engine(tempDb("settlement-harbour"))) {
			String campaign = committedCampaign(engine);
			engine.sessions().bootstrap(op(), campaign, null);
			WorldMapService wm = engine.worldMaps();
			String sheet = buildSaltwindHarbour(engine, campaign);

			// Verify 0 WARN and verify `at`-templated landmarks pass BUILDING_SCALE cleanly
			Map<String, Object> check = wm.check(campaign, map("sheet", sheet));
			@SuppressWarnings("unchecked")
			List<Map<String, Object>> findings = (List<Map<String, Object>>) check.get("findings");
			List<Map<String, Object>> warns = findings.stream().filter(f -> "WARN".equals(f.get("level"))).toList();
			assertTrue(warns.isEmpty(), "Saltwind Harbour must have 0 WARN findings, got: " + warns);
			assertFalse(findings.stream().anyMatch(f -> "BUILDING_SCALE".equals(f.get("rule"))),
					"Well-proportioned Saltwind Harbour buildings must not trigger BUILDING_SCALE: " + findings);

			// Verify 1-line `at` expansion produced multi-wing PARTS for U_WING inn & TWIN_GABLE warehouse and ROTUNDA plan for temple
			Map<String, Object> readBack = wm.get(campaign,
					map("sheet", sheet, "keys", List.of("tide-temple", "mariners-inn", "custom-house")));
			@SuppressWarnings("unchecked")
			List<Map<String, Object>> rbElems = (List<Map<String, Object>>) readBack.get("elements");
			Map<String, Map<String, Object>> byKey = new java.util.LinkedHashMap<>();
			for (Map<String, Object> e : rbElems) {
				byKey.put(String.valueOf(e.get("key")), e);
			}
			assertEquals("ROTUNDA", byKey.get("tide-temple").get("plan"));
			assertEquals("U_WING", byKey.get("mariners-inn").get("plan"));
			assertTrue(byKey.get("mariners-inn").get("parts") instanceof List<?> lp && lp.size() == 3,
					"INN `at` template must auto-expand into 3-wing U_WING parts");
			assertEquals("TWIN_GABLE", byKey.get("custom-house").get("plan"));
			assertTrue(byKey.get("custom-house").get("parts") instanceof List<?> lp && lp.size() == 2,
					"WAREHOUSE `at` template must auto-expand into 2-bay TWIN_GABLE parts");

			// Render 1024px, 2048px & SVG + verify NUMBERED_KEY legend + JSVG agreement
			RenderResult rr = renderPlateAndVerify(engine, campaign, sheet, "harbour",
					List.of("key-legend", "s-wall-tower", "s-wall-gate", "s-crown"));
			assertTrue(rr.generatedHouses().size() >= 120,
					"Expected rich generated town fabric inside Saltwind Harbour, got: " + rr.generatedHouses().size());
			boolean hasKeyGroup = rr.drawingList().groups().stream().anyMatch(g -> "key-legend".equals(g.elementKey()));
			assertTrue(hasKeyGroup, "NUMBERED_KEY mode must emit a key-legend marginal group");
			long badgeCount = rr.drawingList().groups().stream().filter(g -> g.elementKey().endsWith("-key")).count();
			assertTrue(badgeCount >= 12, "Expected >= 12 numbered map badges, got: " + badgeCount);

			// Multi-zoom visual review plates: Mid-zoom quarter + Street-level close-up (verifying 0.0 ft D19 zoom drift!)
			Path harbourDir = Path.of("target/map-visual-review/harbour");
			Files.createDirectories(harbourDir);

			ExtentFt quarterWin = new ExtentFt(-250.0 * 3.0, 225.0 * 3.0, -355.0 * 3.0, 205.0 * 3.0);
			RenderResult qrr = renderRaw(engine, sheet, quarterWin);
			Raster qRaster = VectorRasterizer.rasterize(qrr.drawingList(), Cartographer.sharedFont(), 1024);
			writeReviewFile(harbourDir.resolve("harbour-quarter-1024.png"), PngCodec.encodeRgb(qRaster));

			ExtentFt streetWin = new ExtentFt(-145.0 * 3.0, 125.0 * 3.0, -140.0 * 3.0, 195.0 * 3.0);
			RenderResult srr = renderRaw(engine, sheet, streetWin);
			Raster sRaster = VectorRasterizer.rasterize(srr.drawingList(), Cartographer.sharedFont(), 1024);
			writeReviewFile(harbourDir.resolve("harbour-street-1024.png"), PngCodec.encodeRgb(sRaster));

			// Confirm zero house drift between full city overview and street-level close-up
			assertEquals(rr.generatedHouses().size(), srr.generatedHouses().size(),
					"D19 zoom invariance: street-level crop must compute the exact same generated houses");
		}
	}

	@Test
	void populationModelAndAllEightSettlementChecksTriggerAndClearAsSpecified() throws Exception {
		// 1. PopulationModel defaults + custom dials
		PopulationModel.Derived townDef = PopulationModel.derive(1800, "TOWN", null);
		assertEquals("HOUSE_DEFAULT", townDef.basis());
		assertEquals(2, townDef.rank());
		assertTrue(townDef.households() >= 350 && townDef.households() <= 420);
		assertTrue(townDef.buildings() > 300);
		assertTrue(townDef.builtAreaAcres() > 20.0 && townDef.builtAreaAcres() < 35.0);

		PopulationModel.Derived custom = PopulationModel.derive(1800, "TOWN",
				map("household_size", 6.0, "crowding", 1.5, "non_residential", 0.25, "density", 90.0));
		assertEquals("CUSTOM_DIALS", custom.basis());
		assertEquals(300, custom.households());
		assertEquals(250, custom.buildings());
		assertEquals(20.0, custom.builtAreaAcres(), 1e-6);

		try (Engine engine = engine(tempDb("settlement-checks"))) {
			String campaign = committedCampaign(engine);
			engine.sessions().bootstrap(op(), campaign, null);
			WorldMapService wm = engine.worldMaps();

			// Materialize town + recorded population (500 souls -> ~20 acres expected, tiny 500-soul village)
			String townRef = (String) engine.world().materialize(op(), campaign, null,
					map("name", "Checkford", "kind", "SETTLEMENT", "population", 500), "GM").get("ref");

			// Also verify PUT derived output on a country place with custom dials
			String countryLoc = (String) engine.world()
					.materialize(op(), campaign, null, map("name", "Checkshire", "kind", "REGION"), "GM").get("ref");
			String cSheet = (String) wm
					.sheet(op(), campaign, map("location_ref", countryLoc, "scale", "COUNTRY", "unit", "MILE", "origin",
							"Checkshire", "extent", map("west", -20, "east", 20, "south", -20, "north", 20)))
					.get("sheet");
			Map<String, Object> popAck = wm.put(op(), campaign,
					map("sheet", cSheet, "elements",
							List.of(map("key", "checkford-dot", "kind", "TOWN", "name", "Checkford", "location_ref",
									townRef, "at", List.of(0, 0), "population", 1800, "dials",
									map("household_size", 6.0, "density", 90.0), "origin", "ESTABLISHED"))));
			Map<?, ?> derivedMap = (Map<?, ?>) ((Map<?, ?>) popAck.get("derived")).get("checkford-dot");
			assertEquals("CUSTOM_DIALS", derivedMap.get("basis"));
			assertEquals(20.0, ((Number) derivedMap.get("built_area_acres")).doubleValue(), 0.1);

			// Publish a saved tactical SCENE map (120 x 80 ft) for a tavern location to test SIZE_CONTRADICTED
			String tavernLocRef = (String) engine.world().materialize(op(), campaign, null,
					map("name", "Red Lion Tavern", "kind", "SITE", "parent", townRef), "GM").get("ref");
			var prep = engine.maps().begin(op(), campaign, "SCENE",
					map("name", "Red Lion Ground Floor", "location_ref", tavernLocRef, "geometry",
							map("bounds_ft", List.of(0, 0, 120, 80)), "rooms",
							List.of(map("key", "common-room", "name", "Common Room", "location_ref", tavernLocRef,
									"polygon_ft",
									List.of(List.of(0, 0), List.of(120, 0), List.of(120, 80), List.of(0, 80))))));
			Map<String, Object> pub = engine.maps().publish(op(), campaign, (String) prep.get("preparation"), null);
			Map<?, ?> pubMap = (Map<?, ?>) pub.get("map");
			String mapSourceRef = String.valueOf(pubMap.get("map"));

			// Build SETTLEMENT sheet deliberately triggering ALL 8 settlement checks
			String sSheet = (String) wm
					.sheet(op(), campaign,
							map("location_ref", townRef, "scale", "SETTLEMENT", "unit", "FOOT", "origin", "plaza",
									"extent", map("west", -1600, "east", 1600, "south", -1600, "north", 1600)))
					.get("sheet");

			wm.put(op(), campaign, map("sheet", sSheet, "elements", List.of(
					// 4-vertex rectangular box enclosing 2400x2400 ft (~132 acres) -> SIZE_MISMATCH + REGULAR_WALL!
					map("key", "box-wall", "kind", "WALL", "origin", "ESTABLISHED", "outline",
							List.of(List.of(-1200, 1200), List.of(1200, 1200), List.of(1200, -1200),
									List.of(-1200, -1200))),
					// Plaza SQUARE with no surface -> SURFACE_UNSTATED
					map("key", "plaza", "kind", "SQUARE", "name", "Central Plaza", "origin", "ESTABLISHED", "outline",
							List.of(List.of(-60, 60), List.of(60, 60), List.of(60, -60), List.of(-60, -60))),
					// Large unnamed GREEN with no surface or buildings (> 20,000 sq ft) -> EMPTY_OPEN_SPACE
					map("key", "blank-common", "kind", "GREEN", "origin", "INVENTED", "outline",
							List.of(List.of(-700, 700), List.of(-400, 700), List.of(-400, 400), List.of(-700, 400))),
					// Building claiming faces: plaza, placed 400 ft away -> ENTRANCE_NOT_FACING
					map("key", "far-hall", "kind", "BUILDING", "use", "HALL", "name", "Far Hall", "roof", "SLATE",
							"origin", "ESTABLISHED", "facts", List.of(map("faces", "plaza")), "rect",
							map("center", List.of(500, 0), "size", List.of(80, 40), "rotate", 0)),
					// Building claiming size: [110, 60] drawn at 40x25 -> SIZE_CONTRADICTED (declared fact)
					map("key", "shrunk-wing", "kind", "BUILDING", "use", "HALL", "name", "Shrunk Wing", "roof", "TILE",
							"origin", "ESTABLISHED", "facts", List.of(map("size", List.of(110, 60))), "rect",
							map("center", List.of(-250, -250), "size", List.of(40, 25), "rotate", 0)),
					// Building referencing saved map_scene (120x80) drawn at 35x25 -> SIZE_CONTRADICTED (saved map)
					map("key", "red-lion", "kind", "BUILDING", "use", "INN", "name", "Red Lion", "roof", "TILE",
							"origin", "ESTABLISHED", "sources", List.of(mapSourceRef), "rect",
							map("center", List.of(250, -250), "size", List.of(35, 25), "rotate", 0)),
					// Overlapping building pair -> BUILDING_OVERLAP
					map("key", "clash-a", "kind", "BUILDING", "use", "HOUSE", "name", "House A", "roof", "THATCH",
							"origin", "INVENTED", "rect",
							map("center", List.of(250, 350), "size", List.of(70, 40), "rotate", 0)),
					map("key", "clash-b", "kind", "BUILDING", "use", "HOUSE", "name", "House B", "roof", "THATCH",
							"origin", "INVENTED", "rect",
							map("center", List.of(275, 360), "size", List.of(70, 40), "rotate", 0)),
					// Tiny 18x12 ft CATHEDRAL -> triggers BUILDING_SCALE relative-scale NOTE
					map("key", "mini-cathedral", "kind", "BUILDING", "use", "CATHEDRAL", "name", "Tiny Cathedral",
							"roof", "LEAD", "origin", "INVENTED", "rect",
							map("center", List.of(-600, -500), "size", List.of(18, 12), "rotate", 0)),
					// Street smashing through box-wall at [0, 1200] with no GATE -> STREET_THROUGH_WALL
					map("key", "rogue-street", "kind", "STREET", "name", "Rogue Street", "origin", "INVENTED", "via",
							List.of(List.of(0, 900), List.of(0, 1400))),
					// Isolated pier with no connecting street/road/square -> DOCK_UNCONNECTED
					map("key", "orphan-pier", "kind", "PIER", "name", "Orphan Pier", "origin", "INVENTED", "rect",
							map("center", List.of(1500, -400), "size", List.of(120, 30), "rotate", 0)),
					// Dead-end gate on east wall with no road/street on either side -> GATE_UNCONNECTED
					map("key", "dead-gate", "kind", "GATE", "name", "Dead Gate", "wall", "box-wall", "at",
							List.of(1200, 0), "origin", "INVENTED"))));

			Map<String, Object> check1 = wm.check(campaign, map("sheet", sSheet));
			@SuppressWarnings("unchecked")
			List<Map<String, Object>> f1 = (List<Map<String, Object>>) check1.get("findings");

			for (String expectedRule : List.of("SIZE_MISMATCH", "ENTRANCE_NOT_FACING", "SIZE_CONTRADICTED",
					"BUILDING_OVERLAP", "STREET_THROUGH_WALL", "SURFACE_UNSTATED", "EMPTY_OPEN_SPACE", "REGULAR_WALL",
					"BUILDING_SCALE", "DOCK_UNCONNECTED", "GATE_UNCONNECTED")) {
				assertTrue(f1.stream().anyMatch(f -> expectedRule.equals(f.get("rule"))),
						"Expected rule " + expectedRule + " in findings: " + f1);
			}
			// Verify BOTH declared fact size AND saved map_scene bounds triggered SIZE_CONTRADICTED
			long sizeContradictions = f1.stream().filter(f -> "SIZE_CONTRADICTED".equals(f.get("rule"))).count();
			assertEquals(2, sizeContradictions,
					"Expected 2 SIZE_CONTRADICTED findings (declared fact + saved map_scene): " + f1);

			// Verify adding a GATE clears STREET_THROUGH_WALL, connecting pier/gate clears DOCK_UNCONNECTED &
			// GATE_UNCONNECTED, setting surface clears SURFACE_UNSTATED, and accept silences REGULAR_WALL
			wm.put(op(), campaign,
					map("sheet", sSheet, "elements",
							List.of(map("key", "north-gate", "kind", "GATE", "name", "North Gate", "wall", "box-wall",
									"at", List.of(0, 1200), "origin", "ESTABLISHED"),
									map("key", "pier-road", "kind", "ROAD", "origin", "ESTABLISHED", "via",
											List.of(List.of(1100, 0), "dead-gate", List.of(1450, -395))),
									map("key", "plaza", "surface", "COBBLE"),
									map("key", "box-wall", "accept", List.of("REGULAR_WALL")))));
			Map<String, Object> check2 = wm.check(campaign, map("sheet", sSheet));
			@SuppressWarnings("unchecked")
			List<Map<String, Object>> f2 = (List<Map<String, Object>>) check2.get("findings");
			assertFalse(f2.stream().anyMatch(f -> "STREET_THROUGH_WALL".equals(f.get("rule"))),
					"Adding GATE at crossing must clear STREET_THROUGH_WALL: " + f2);
			assertFalse(f2.stream().anyMatch(f -> "DOCK_UNCONNECTED".equals(f.get("rule"))),
					"Running a ROAD onto Orphan Pier must clear DOCK_UNCONNECTED: " + f2);
			assertFalse(f2.stream().anyMatch(f -> "GATE_UNCONNECTED".equals(f.get("rule"))),
					"Running a ROAD through Dead Gate must clear GATE_UNCONNECTED: " + f2);
			assertFalse(f2.stream().anyMatch(f -> "SURFACE_UNSTATED".equals(f.get("rule"))),
					"Setting SQUARE surface must clear SURFACE_UNSTATED: " + f2);
			assertFalse(f2.stream().anyMatch(f -> "REGULAR_WALL".equals(f.get("rule"))),
					"accept: [REGULAR_WALL] must silence REGULAR_WALL: " + f2);

			// Verify a 16-vertex perfect circle wall ALSO triggers REGULAR_WALL
			List<List<Double>> circlePts = new ArrayList<>();
			for (int i = 0; i < 16; i++) {
				double a = (2.0 * Math.PI * i) / 16.0;
				circlePts.add(List.of(Math.round(Math.cos(a) * 400.0 * 10.0) / 10.0,
						Math.round(Math.sin(a) * 400.0 * 10.0) / 10.0));
			}
			wm.put(op(), campaign, map("sheet", sSheet, "elements",
					List.of(map("key", "box-wall", "outline", circlePts, "accept", List.of()))));
			Map<String, Object> check3 = wm.check(campaign, map("sheet", sSheet));
			@SuppressWarnings("unchecked")
			List<Map<String, Object>> f3 = (List<Map<String, Object>>) check3.get("findings");
			assertTrue(f3.stream().anyMatch(f -> "REGULAR_WALL".equals(f.get("rule"))),
					"Perfectly circular 16-vertex wall must trigger REGULAR_WALL: " + f3);
		}
	}

	// =========================================================================
	// Helpers
	// =========================================================================

	private static RenderResult renderPlateAndVerify(
		Engine engine, String campaign, String sheetRef, String reviewSlug, List<String> requiredTokens)
			throws Exception {
		WorldMapService wm = engine.worldMaps();
		SheetRenderResponse r1024 = wm.renderSheet(campaign, sheetRef, "PLAYER", null,
				map("format", "BOTH", "width_px", 1024), true);
		assertBudget(r1024.payload(), CartoSchema.MAX_RENDER_TEXT_CHARS, reviewSlug + " render 1024");
		assertNotNull(r1024.png());
		assertTrue(r1024.png().length <= CartoStyle.PNG_TARGET_BYTES,
				reviewSlug + " 1024 PNG exceeded 1.5 MB: " + r1024.png().length);

		SheetRenderResponse r2048 = wm.renderSheet(campaign, sheetRef, "PLAYER", null,
				map("format", "PNG", "width_px", 2048), true);
		assertNotNull(r2048.png());
		assertTrue(r2048.png().length <= CartoStyle.PNG_HARD_CAP_BYTES,
				reviewSlug + " 2048 PNG exceeded 3.5 MB: " + r2048.png().length);

		RenderResult rr = renderRaw(engine, sheetRef, null);
		String svg = SvgWriter.write(rr.drawingList(), Cartographer.sharedFont(), TextMode.OUTLINES);
		assertFalse(svg.contains("<text"), reviewSlug + " OUTLINES SVG must contain zero <text> elements");
		for (String tok : requiredTokens) {
			assertTrue(svg.contains(tok), reviewSlug + " SVG missing expected token: " + tok);
		}

		Raster ours = VectorRasterizer.rasterize(rr.drawingList(), Cartographer.sharedFont(), 1024);
		Raster jsvg1024 = SvgPngAgreementTest.renderWithJsvg(svg, ours.width(), ours.height());
		SvgPngAgreementTest.DiffStats stats = SvgPngAgreementTest.compare(ours, jsvg1024);
		System.out.printf(
				"%s plate agreement (%dx%d): MAE=%.2f / 255, pixels_diff_gt_24=%.3f%%, "
						+ "PNG 1024=%d B, 2048=%d B, SVG=%d B, houses=%d%n",
				reviewSlug, ours.width(), ours.height(), stats.mae(), stats.highDiffFraction() * 100.0,
				r1024.png().length, r2048.png().length, svg.length(), rr.generatedHouses().size());
		assertTrue(stats.mae() < 2.5, reviewSlug + " JSVG MAE too high: " + stats.mae());
		assertTrue(stats.highDiffFraction() < 0.035,
				reviewSlug + " JSVG diff > 24 too high: " + (stats.highDiffFraction() * 100.0) + "%");

		Path dir = Path.of("target/map-visual-review", reviewSlug);
		Files.createDirectories(dir);
		writeReviewFile(dir.resolve(reviewSlug + ".svg"), svg.getBytes(StandardCharsets.UTF_8));
		writeReviewFile(dir.resolve(reviewSlug + "-1024.png"), PngCodec.encodeRgb(ours));
		writeReviewFile(dir.resolve(reviewSlug + "-2048.png"), r2048.png());
		return rr;
	}

	private static RenderResult renderRaw(Engine engine, String sheetRef, ExtentFt windowFt) {
		long sid = Ref.id(sheetRef, Ref.SHEET);
		ResolvedSheet rs = engine.db().read(tx -> CartoChecker.resolve(tx, tx.get("world_sheet", sid)));
		return Cartographer.render(rs, "PLAYER", windowFt, null, Cartographer.sharedFont());
	}

	static String buildSaltwindHarbour(Engine engine, String campaign) {
		WorldMapService wm = engine.worldMaps();
		String locRef = (String) engine.world()
				.materialize(op(), campaign, null, map("name", "Saltwind Harbour", "kind", "SETTLEMENT"), "GM")
				.get("ref");
		String sheet = (String) wm
				.sheet(op(), campaign,
						map("location_ref", locRef, "scale", "SETTLEMENT", "unit", "YARD", "origin", "market-square",
								"extent", map("west", -900, "east", 900, "south", -660, "north", 660), "title",
								map("text", "SALTWIND HARBOUR", "subtitle",
										"walled river-mouth port of the southern marches", "position", "TOP_LEFT"),
								"compass", "BOTTOM_LEFT", "style", map("label_mode", "NUMBERED_KEY"), "status", "LIVE"))
				.get("sheet");

		// Pass 1: Harbour coast, beacon island, wide navigable river mouth, curtain wall, gates, bridge & roads
		wm.put(op(), campaign, map("sheet", sheet, "elements", List.of(
				map("key", "harbour-coast", "kind", "COAST", "land_has", List.of(0, 200), "origin", "ESTABLISHED",
						"path",
						List.of(List.of(-940, -245), List.of(-660, -275), List.of(-420, -234), List.of(-240, -204),
								List.of(0, -206), List.of(140, -208), List.of(245, -212), List.of(345, -245),
								List.of(500, -295), List.of(720, -330), List.of(940, -360))),
				map("key", "lantern-isle", "kind", "ISLAND", "name", "Lantern Isle", "origin", "ESTABLISHED", "outline",
						List.of(List.of(-40, -455), List.of(95, -440), List.of(135, -490), List.of(55, -535),
								List.of(-55, -510))),
				map("key", "salt-river", "kind", "RIVER", "name", "The Saltwater", "width", 58, "origin", "ESTABLISHED",
						"label", map("along", 0.35), "path",
						List.of(List.of(580, 690), List.of(510, 460), List.of(435, 240), List.of(395, 20),
								List.of(375, -140), List.of(370, -252))),
				map("key", "city-wall", "kind", "WALL", "towers", true, "origin", "ESTABLISHED", "outline",
						List.of(List.of(-340, -190), List.of(-145, -172), List.of(-15, -168), List.of(125, -174),
								List.of(260, -192), List.of(305, -80), List.of(312, 15), List.of(295, 165),
								List.of(225, 290), List.of(105, 365), List.of(-35, 392), List.of(-195, 355),
								List.of(-325, 255), List.of(-405, 115), List.of(-418, -30), List.of(-388, -135))),
				map("key", "north-gate", "kind", "GATE", "name", "North Gate", "wall", "city-wall", "at",
						List.of(-35, 392), "rank", 3, "origin", "ESTABLISHED"),
				map("key", "east-gate", "kind", "GATE", "name", "Bridge Gate", "wall", "city-wall", "at",
						List.of(312, 15), "rank", 3, "origin", "ESTABLISHED"),
				map("key", "west-gate", "kind", "GATE", "name", "Marsh Gate", "wall", "city-wall", "at",
						List.of(-418, -30), "rank", 3, "origin", "ESTABLISHED"),
				map("key", "water-gate", "kind", "GATE", "name", "Water Gate", "wall", "city-wall", "at",
						List.of(-15, -168), "rank", 3, "origin", "ESTABLISHED"),
				map("key", "salt-bridge", "kind", "BRIDGE", "name", "Saltwater Bridge", "crosses", "salt-river", "at",
						List.of(395, 12), "rank", 3, "origin", "ESTABLISHED"),
				map("key", "north-road", "kind", "ROAD", "name", "the High Road", "origin", "ESTABLISHED", "label",
						map("along", 0.65), "via", List.of("north-gate", List.of(-45, 510), List.of(-85, 680))),
				map("key", "east-road", "kind", "ROAD", "name", "the Coast Road", "origin", "ESTABLISHED", "label",
						map("along", 0.68), "via",
						List.of("east-gate", "salt-bridge", List.of(570, -15), List.of(740, -60), List.of(930, -90))),
				map("key", "west-road", "kind", "ROAD", "name", "the Marsh Way", "origin", "ASSUMED", "label",
						map("along", 0.60), "via",
						List.of("west-gate", List.of(-590, -45), List.of(-760, -85), List.of(-930, -110))),
				map("key", "mill-track", "kind", "TRACK", "origin", "ASSUMED", "via",
						List.of(List.of(-46, 468), List.of(-210, 445), List.of(-395, 365))),
				map("key", "theater-track", "kind", "TRACK", "origin", "ASSUMED", "via",
						List.of(List.of(334, 15), List.of(342, 165), List.of(318, 305))),
				map("key", "slipway-track", "kind", "TRACK", "origin", "ASSUMED", "via",
						List.of(List.of(-232, -195), List.of(-382, -214), List.of(-548, -212))))));

		// Pass 2: Districts, market square, citadel precinct, formal garden, cemetery, piers & streets
		wm.put(op(), campaign, map("sheet", sheet, "elements", List.of(
				map("key", "dockward", "kind", "DISTRICT", "name", "Dockward", "density", "HIGH", "roof", "SLATE",
						"origin", "ESTABLISHED", "label", map("at", List.of(-165, -112)), "outline",
						List.of(List.of(-435, 35), List.of(50, 35), List.of(50, -210), List.of(-435, -210))),
				map("key", "merchants-qtr", "kind", "DISTRICT", "name", "Merchants' Quarter", "density", "MEDIUM",
						"roof", "TILE", "origin", "ESTABLISHED", "label", map("at", List.of(175, -82)), "outline",
						List.of(List.of(50, 185), List.of(335, 185), List.of(335, -210), List.of(50, -210))),
				map("key", "citadel-hill", "kind", "DISTRICT", "name", "Upper Town", "density", "MEDIUM", "roof",
						"SLATE", "origin", "ESTABLISHED", "label", map("at", List.of(-205, 118)), "outline",
						List.of(List.of(-435, 410), List.of(335, 410), List.of(335, 185), List.of(50, 185),
								List.of(50, 35), List.of(-435, 35))),
				map("key", "market-square", "kind", "SQUARE", "name", "Fishmarket Square", "surface", "COBBLE", "rank",
						2, "origin", "ESTABLISHED", "outline",
						List.of(List.of(-72, -10), List.of(52, -6), List.of(58, -96), List.of(-68, -102))),
				map("key", "citadel-close", "kind", "PRECINCT", "name", "The Citadel", "walled", true, "rank", 2,
						"origin", "ESTABLISHED", "label", map("at", List.of(-82, 248)), "outline",
						List.of(List.of(-125, 220), List.of(95, 215), List.of(125, 285), List.of(65, 350),
								List.of(-95, 358), List.of(-145, 295))),
				map("key", "admiralty-garden", "kind", "GARDEN", "name", "Admiralty Gardens", "walled", true, "rank", 3,
						"origin", "ESTABLISHED", "label", map("at", List.of(-248, 224), "size", 8.4), "outline",
						List.of(List.of(-320, 175), List.of(-192, 182), List.of(-185, 275), List.of(-295, 268))),
				map("key", "st-judes-yard", "kind", "CEMETERY", "walled", true, "rank", 5, "origin", "ASSUMED",
						"outline", List.of(List.of(135, 265), List.of(228, 265), List.of(228, 312), List.of(135, 312))),
				map("key", "main-quay", "kind", "DOCK", "name", "King's Wharf", "rank", 2, "origin", "ESTABLISHED",
						"rect", map("center", List.of(-15, -204), "size", List.of(440, 38), "rotate", 0)),
				map("key", "west-pier", "kind", "PIER", "name", "West Jetty", "rank", 3, "origin", "ESTABLISHED",
						"rect", map("center", List.of(-165, -286), "size", List.of(26, 132), "rotate", 0)),
				map("key", "fish-pier", "kind", "PIER", "name", "Fishermen's Slip", "rank", 4, "origin", "ESTABLISHED",
						"rect", map("center", List.of(-15, -268), "size", List.of(22, 98), "rotate", 0)),
				map("key", "east-pier", "kind", "PIER", "name", "Custom Pier", "rank", 3, "origin", "ESTABLISHED",
						"rect", map("center", List.of(125, -296), "size", List.of(28, 148), "rotate", 0)),
				map("key", "flagship", "kind", "SHIP", "name", "The Sea Swallow", "vessel", "CARRACK", "rank", 3,
						"origin", "ESTABLISHED", "at", List.of(-275, -395), "rotate", -22),
				map("key", "king-fountain", "kind", "FOUNTAIN", "rank", 5, "origin", "ASSUMED", "at", List.of(-12, 85)),
				map("key", "king-street", "kind", "STREET", "name", "King's Way", "rank", 1, "origin", "ESTABLISHED",
						"via",
						List.of("north-gate", List.of(-30, 365), List.of(-20, 215), List.of(-12, 85),
								List.of(-10, -8))),
				map("key", "quay-approach", "kind", "STREET", "name", "Quay Way", "rank", 1, "width", 12, "origin",
						"ESTABLISHED", "via", List.of(List.of(-12, -98), "water-gate", List.of(-15, -192))),
				map("key", "quayside-way", "kind", "STREET", "name", "Quayside", "rank", 2, "width", 8, "origin",
						"ESTABLISHED", "via",
						List.of(List.of(-185, -132), List.of(-95, -134), List.of(-14, -142), List.of(125, -138),
								List.of(240, -136), List.of(260, -120))),
				map("key", "quay-apron", "kind", "STREET", "rank", 2, "width", 8, "origin", "ESTABLISHED", "via",
						List.of(List.of(-232, -195), List.of(-165, -192), List.of(-15, -192), List.of(125, -192),
								List.of(195, -194))),
				map("key", "admiralty-lane", "kind", "STREET", "rank", 2, "origin", "ASSUMED", "via",
						List.of(List.of(-165, 14), List.of(-92, 14), List.of(-11, 14))),
				map("key", "bridge-street", "kind", "STREET", "name", "Bridge Street", "rank", 1, "origin",
						"ESTABLISHED", "via",
						List.of(List.of(56, -42), List.of(165, -20), List.of(245, 5), "east-gate")),
				map("key", "marsh-street", "kind", "STREET", "name", "Marsh Street", "rank", 1, "origin", "ESTABLISHED",
						"via", List.of("west-gate", List.of(-290, -35), List.of(-170, -45), List.of(-70, -52))),
				map("key", "lane-nw", "kind", "STREET", "rank", 2, "origin", "INVENTED", "via",
						List.of(List.of(-290, -35), List.of(-265, 75), List.of(-165, 130), List.of(-12, 85))),
				map("key", "lane-ne", "kind", "STREET", "rank", 2, "origin", "INVENTED", "via",
						List.of(List.of(-12, 85), List.of(110, 125), List.of(225, 135), List.of(245, 5))),
				map("key", "lane-sw", "kind", "STREET", "rank", 2, "origin", "INVENTED", "via",
						List.of(List.of(-320, -130), List.of(-185, -132), List.of(-70, -102))),
				map("key", "lane-se", "kind", "STREET", "rank", 2, "origin", "INVENTED", "via",
						List.of(List.of(58, -96), List.of(175, -125), List.of(260, -120), List.of(245, 5))),
				map("key", "lane-mid-w", "kind", "STREET", "rank", 2, "origin", "INVENTED", "via",
						List.of(List.of(-170, -45), List.of(-165, 55), List.of(-165, 130))),
				map("key", "lane-mid-e", "kind", "STREET", "rank", 2, "origin", "INVENTED", "via",
						List.of(List.of(165, -20), List.of(160, 70), List.of(110, 125))))));

		// Pass 3: Landmark buildings showcasing templates & civic/sacred architecture
		wm.put(op(), campaign,
				map("sheet", sheet, "elements",
						List.of(map("key", "citadel-keep", "kind", "BUILDING", "use", "KEEP", "name", "Citadel Keep",
								"roof", "STONE", "rank", 2, "origin", "ESTABLISHED", "rect",
								map("center", List.of(-5, 290), "size", List.of(76, 62), "rotate", 0)),
								map("key", "guildhall", "kind", "BUILDING", "use", "GUILDHALL", "name",
										"Merchants' Guildhall", "roof", "LEAD", "rank", 2, "origin", "ESTABLISHED",
										"facts", List.of(map("faces", "market-square")), "parts",
										List.of(map("center", List.of(18, 24), "size", List.of(78, 30), "rotate", 0),
												map("center", List.of(48, 46), "size", List.of(28, 34), "rotate", 0))),
								map("key", "tide-temple", "kind", "BUILDING", "use", "TEMPLE", "name",
										"Temple of the Tide", "roof", "COPPER", "rank", 2, "origin", "ESTABLISHED",
										"at", List.of(72, 148), "rotate", -6),
								map("key", "gull-shrine", "kind", "BUILDING", "use", "SHRINE", "name",
										"Shrine of the Gull", "roof", "GOLD", "rank", 3, "origin", "ESTABLISHED", "at",
										List.of(-85, 152), "scale", 1.15),
								map("key", "high-court", "kind", "BUILDING", "use", "COURT", "name",
										"High Court of Admiralty", "roof", "SLATE", "rank", 2, "origin", "ESTABLISHED",
										"rect", map("center", List.of(-92, 42), "size", List.of(56, 44), "rotate", 0)),
								map("key", "st-judes", "kind", "BUILDING", "use", "CHURCH", "name", "St. Jude's Chapel",
										"roof", "LEAD", "rank", 2, "origin", "ESTABLISHED", "parts",
										List.of(map("center", List.of(195, 225), "size", List.of(82, 26), "rotate",
												-12),
												map("center", List.of(182, 228), "size", List.of(24, 58), "rotate",
														-12))),
								map("key", "sea-theater", "kind", "BUILDING", "use", "THEATER", "name",
										"Sea-Hill Amphitheater", "roof", "TILE", "rank", 3, "origin", "ESTABLISHED",
										"rect",
										map("center", List.of(320, 342), "size", List.of(68, 56), "rotate", 32)),
								map("key", "harbourmaster", "kind", "BUILDING", "use", "HALL", "name",
										"Harbourmaster's Exchange", "roof", "SLATE", "rank", 2, "origin", "ESTABLISHED",
										"rect",
										map("center", List.of(-95, -152), "size", List.of(64, 28), "rotate", 0)),
								map("key", "custom-house", "kind", "BUILDING", "use", "WAREHOUSE", "name",
										"Custom House", "roof", "TILE", "rank", 3, "origin", "ESTABLISHED", "at",
										List.of(125, -158), "scale", 1.35),
								map("key", "saltworks", "kind", "BUILDING", "use", "MILL", "plan", "RECT", "name",
										"The Saltworks", "roof", "SHINGLE", "rank", 3, "origin", "ESTABLISHED", "rect",
										map("center", List.of(240, -158), "size", List.of(56, 30), "rotate", -8)),
								map("key", "ridge-windmill", "kind", "BUILDING", "use", "MILL", "name",
										"Ridge Windmill", "roof", "SHINGLE", "rank", 3, "origin", "ESTABLISHED", "at",
										List.of(-415, 365), "scale", 1.45),
								map("key", "mariners-inn", "kind", "BUILDING", "use", "INN", "name",
										"The Anchored Gull", "roof", "TILE", "rank", 3, "origin", "ESTABLISHED", "at",
										List.of(-235, -75), "rotate", 4, "scale", 1.35),
								map("key", "beacon-tower", "kind", "BUILDING", "use", "LIGHTHOUSE", "name",
										"Lantern Beacon", "roof", "STONE", "rank", 2, "origin", "ESTABLISHED", "at",
										List.of(32, -482), "scale", 1.55),
								map("key", "shipwright-shed", "kind", "BUILDING", "use", "OTHER", "name",
										"New Slipway Shed", "roof", "THATCH", "status", "FOOTINGS", "since", "Day 140",
										"due", "Midsummer", "rank", 4, "origin", "ESTABLISHED", "rect",
										map("center", List.of(-385, -196), "size", List.of(58, 24), "rotate", 10)),
								map("key", "old-watch", "kind", "BUILDING", "use", "TOWER", "name", "Old Sea-Watch",
										"roof", "STONE", "status", "RUINED", "rank", 4, "origin", "ESTABLISHED", "rect",
										map("center", List.of(-560, -210), "size", List.of(20, 20), "rotate", 22)),
								map("key", "farms-nw", "kind", "FARMLAND", "origin", "INVENTED", "blob",
										map("center", List.of(-620, 260), "size", List.of(420, 340))),
								map("key", "farms-ne", "kind", "FARMLAND", "origin", "INVENTED", "blob",
										map("center", List.of(710, 320), "size", List.of(340, 420))),
								map("key", "farms-east", "kind", "FARMLAND", "origin", "INVENTED", "blob",
										map("center", List.of(690, -170), "size", List.of(320, 190))),
								map("key", "pine-ridge", "kind", "FOREST", "density", "LOW", "origin", "INVENTED",
										"blob", map("center", List.of(220, 520), "size", List.of(340, 180))),
								map("key", "west-copse", "kind", "FOREST", "density", "LOW", "origin", "INVENTED",
										"blob", map("center", List.of(-740, -25), "size", List.of(220, 200))))));
		return sheet;
	}

	static String loadProtoFixture(
		Engine engine, String campaign, String fixturePath, String locName, String locKind, int maxCalls)
			throws Exception {
		String raw = Files.readString(Path.of(fixturePath), StandardCharsets.UTF_8);
		Map<String, Object> doc = Json.readMap(raw);
		@SuppressWarnings("unchecked")
		Map<String, Object> sheetSpec = new LinkedHashMap<>((Map<String, Object>) doc.get("sheet"));
		@SuppressWarnings("unchecked")
		List<Map<String, Object>> rawElements = (List<Map<String, Object>>) doc.get("elements");

		String rootRef = (String) engine.world()
				.materialize(op(), campaign, null, map("name", locName, "kind", locKind), "GM").get("ref");
		sheetSpec.put("location_ref", rootRef);
		sheetSpec.put("status", "LIVE");

		WorldMapService wm = engine.worldMaps();
		int calls = 0;
		Map<String, Object> created = wm.sheet(op(), campaign, sheetSpec);
		calls++;
		assertBudget(created, CartoSchema.MAX_MUTATION_REPLY_CHARS, locName + " sheet create");
		String sheetRef = (String) created.get("sheet");

		List<Map<String, Object>> batch = new ArrayList<>();
		for (Map<String, Object> el : rawElements) {
			batch.add(el);
			Map<String, Object> candidate = map("sheet", sheetRef, "elements", batch);
			if (batch.size() >= 30 || Json.write(candidate).length() > 6_800) {
				if (batch.size() > 1 && Json.write(candidate).length() > CartoSchema.MAX_PUT_CHARS) {
					Map<String, Object> last = batch.remove(batch.size() - 1);
					Map<String, Object> ack = wm.put(op(), campaign, map("sheet", sheetRef, "elements", batch));
					calls++;
					assertBudget(ack, CartoSchema.MAX_MUTATION_REPLY_CHARS, locName + " put " + calls);
					batch = new ArrayList<>();
					batch.add(last);
				} else {
					Map<String, Object> ack = wm.put(op(), campaign, candidate);
					calls++;
					assertBudget(ack, CartoSchema.MAX_MUTATION_REPLY_CHARS, locName + " put " + calls);
					batch = new ArrayList<>();
				}
			}
		}
		if (!batch.isEmpty()) {
			Map<String, Object> ack = wm.put(op(), campaign, map("sheet", sheetRef, "elements", batch));
			calls++;
			assertBudget(ack, CartoSchema.MAX_MUTATION_REPLY_CHARS, locName + " final put " + calls);
		}
		assertTrue(calls <= maxCalls, locName + " must author in <= " + maxCalls + " world_map calls; used " + calls);
		return sheetRef;
	}

	private static List<Integer> dunmorePt(double px, double py, double yScale) {
		return List.of((int) Math.round((px - 628.0) * yScale), (int) Math.round((332.0 - py) * yScale));
	}

	private static Map<String, Object> dunmoreRect(double x, double y, double w, double h, double rot, double yScale) {
		return map("center", dunmorePt(x + w / 2.0, y + h / 2.0, yScale), "size",
				List.of((int) Math.round(w * yScale), (int) Math.round(h * yScale)), "rotate", rot);
	}

	private record HouseDiff(int removed, int added, int moved, double furthestChangeFt) {
	}

	private static HouseDiff diffHouses(
		List<GeneratedHouse> before, List<GeneratedHouse> after, double centerXFt, double centerYFt) {
		Map<String, GeneratedHouse> bMap = indexHouses(before);
		Map<String, GeneratedHouse> aMap = indexHouses(after);
		int removed = 0;
		int added = 0;
		int moved = 0;
		double maxDist = 0.0;
		for (var e : bMap.entrySet()) {
			GeneratedHouse a = aMap.get(e.getKey());
			if (a == null) {
				removed++;
				maxDist = Math.max(maxDist,
						Math.hypot(e.getValue().cxFt() - centerXFt, e.getValue().cyFt() - centerYFt));
			} else if (!sameHouseGeometry(e.getValue(), a)) {
				moved++;
			}
		}
		for (var e : aMap.entrySet()) {
			if (!bMap.containsKey(e.getKey())) {
				added++;
				maxDist = Math.max(maxDist,
						Math.hypot(e.getValue().cxFt() - centerXFt, e.getValue().cyFt() - centerYFt));
			}
		}
		return new HouseDiff(removed, added, moved, maxDist);
	}

	private static Map<String, GeneratedHouse> indexHouses(List<GeneratedHouse> houses) {
		Map<String, GeneratedHouse> m = new LinkedHashMap<>();
		for (GeneratedHouse h : houses) {
			m.put(h.id(), h);
		}
		return m;
	}

	private static boolean sameHouseGeometry(GeneratedHouse a, GeneratedHouse b) {
		return Math.abs(a.cxFt() - b.cxFt()) < 1e-6 && Math.abs(a.cyFt() - b.cyFt()) < 1e-6
				&& Math.abs(a.widthFt() - b.widthFt()) < 1e-6 && Math.abs(a.depthFt() - b.depthFt()) < 1e-6
				&& Math.abs(a.rotCwDeg() - b.rotCwDeg()) < 1e-6;
	}

	private static void assertBudget(Map<String, Object> reply, int maxChars, String label) {
		int len = Json.write(reply).length();
		assertTrue(len <= maxChars, label + " exceeded budget: " + len + " > " + maxChars + " chars");
	}

	private static void writeReviewFile(Path path, byte[] bytes) throws Exception {
		try {
			Files.write(path, bytes);
		} catch (java.nio.file.FileSystemException locked) {
			String fileName = path.getFileName().toString();
			int dot = fileName.lastIndexOf('.');
			String altName = dot > 0 ? fileName.substring(0, dot) + "-updated" + fileName.substring(dot)
					: fileName + "-updated";
			Files.write(path.resolveSibling(altName), bytes);
		}
	}
}
