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
import se.hirt.mcp.rpg.maps.MapPropCatalog;
import se.hirt.mcp.rpg.maps.carto.CartoChecker.ResolvedSheet;
import se.hirt.mcp.rpg.maps.carto.CartoGeometry.CanvasTransform;
import se.hirt.mcp.rpg.maps.carto.CartoGeometry.CoastInput;
import se.hirt.mcp.rpg.maps.carto.CartoGeometry.ExtentFt;
import se.hirt.mcp.rpg.maps.carto.CartoGeometry.SeaGeometry;
import se.hirt.mcp.rpg.maps.carto.CartoSchema.Unit;
import se.hirt.mcp.rpg.maps.carto.Cartographer.RenderResult;
import se.hirt.mcp.rpg.maps.carto.DrawingList.ElementGroup;
import se.hirt.mcp.rpg.maps.carto.DrawingList.Primitive;
import se.hirt.mcp.rpg.maps.carto.DrawingList.Stamp;
import se.hirt.mcp.rpg.maps.carto.SettlementFabric.GeneratedHouse;
import se.hirt.mcp.rpg.maps.carto.WorldMapService.SheetRenderResponse;
import se.hirt.mcp.rpg.protocol.Json;
import se.hirt.mcp.rpg.protocol.Ref;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static se.hirt.mcp.rpg.TestCampaigns.*;

/**
 * Regression suite for the seven cartography and tactical-map quirks uncovered during live campaign
 * map overhauls:
 * <ol>
 * <li>A small closed inner {@code WALL} (e.g. a cathedral/abbey Close) must not stop extramural
 * {@code DISTRICT} housing from drawing or cause {@code GATE_UNCONNECTED} to fire on gates
 * belonging to other walls.</li>
 * <li>Multiple {@code COAST} elements on one sheet (opposing shores across a strait or multiple
 * bays around a peninsula) must partition sea vs. land cleanly instead of flooding the whole sheet
 * as sea.</li>
 * <li>A {@code GATE} placed mid-segment along a {@code WALL} must draw at its projected segment
 * point and tangent rather than snapping to the nearest wall corner vertex.</li>
 * <li>Tactical prop matching must ignore incidental words in {@code label} when {@code prop} or
 * {@code name} is given and recognize {@code press} as a {@code wardrobe} cupboard rather than
 * drawing a lit {@code hearth} fireplace.</li>
 * <li>An unpinned {@code SQUARE} label whose pole of inaccessibility collides with an interior
 * building (or sits in a compact square) must step to a clean fallback position instead of silently
 * dropping.</li>
 * <li>{@code FOOT}-unit summaries and descriptions must say {@code "feet"} (or {@code "foot"}),
 * never {@code "foots"}.</li>
 * <li>{@code world_map:SCHEMA} examples must use generic placeholder names and coordinates rather
 * than campaign-specific ones.</li>
 * </ol>
 */
class MapOverhaulQuirksTest {

	@Test
	void closedCloseWallDoesNotSuppressExtramuralDistrictsOrTriggerGateUnconnectedOnOtherWall() throws Exception {
		try (Engine engine = engine(tempDb("quirk-close-wall"))) {
			String campaign = committedCampaign(engine);
			engine.sessions().bootstrap(op(), campaign, null);
			WorldMapService wm = engine.worldMaps();

			String locRef = (String) engine.world().materialize(op(), campaign, null,
					map("name", "Bridgeham", "kind", "SETTLEMENT", "population", 1400), "GM").get("ref");
			String sheet = (String) wm.sheet(op(), campaign,
					map("location_ref", locRef, "scale", "SETTLEMENT", "unit", "FOOT", "origin", "Bridgeham", "extent",
							map("west", -800, "east", 800, "south", -800, "north", 800), "status", "LIVE"))
					.get("sheet");

			wm.put(op(), campaign, map("sheet", sheet, "elements", List.of(
					// Small closed Close wall near the north-east (non-residential enclosure)
					map("key", "the-close", "kind", "WALL", "origin", "ESTABLISHED", "accept",
							List.of("REGULAR_WALL", "SIZE_MISMATCH"), "outline",
							List.of(List.of(220, 260), List.of(420, 250), List.of(430, 80), List.of(210, 90))),
					// Separate open town wall across the north edge with a connected gate
					map("key", "north-curtain", "kind", "WALL", "origin", "ESTABLISHED", "path",
							List.of(List.of(-600, 420), List.of(0, 440), List.of(600, 410))),
					map("key", "north-gate", "kind", "GATE", "name", "North Gate", "wall", "north-curtain", "at",
							List.of(0, 440), "origin", "ESTABLISHED"),
					map("key", "north-way", "kind", "STREET", "name", "North Way", "rank", 1, "origin", "ESTABLISHED",
							"via", List.of(List.of(0, 120), "north-gate", List.of(0, 650))),
					// Extramural town district outside the-close
					map("key", "river-quarter", "kind", "DISTRICT", "name", "River Quarter", "density", "HIGH", "roof",
							"TILE", "origin", "ESTABLISHED", "outline",
							List.of(List.of(-520, 120), List.of(120, 120), List.of(120, -480), List.of(-520, -480))),
					map("key", "high-street", "kind", "STREET", "name", "High Street", "rank", 1, "origin",
							"ESTABLISHED", "via", List.of(List.of(-480, -180), List.of(80, -180))),
					map("key", "cross-lane", "kind", "STREET", "name", "Cross Lane", "rank", 2, "origin", "ESTABLISHED",
							"via", List.of(List.of(-200, 90), List.of(-200, -440))))));

			Map<String, Object> check = wm.check(campaign, map("sheet", sheet));
			@SuppressWarnings("unchecked")
			List<Map<String, Object>> findings = (List<Map<String, Object>>) check.get("findings");
			boolean gateUnconnected = findings.stream().anyMatch(f -> "GATE_UNCONNECTED".equals(f.get("rule")));
			assertFalse(gateUnconnected,
					"Gate on open north-curtain wall must not fire GATE_UNCONNECTED due to closed the-close wall: "
							+ findings);

			RenderResult rr = renderRaw(engine, sheet);
			assertTrue(rr.generatedHouses().size() >= 25,
					"Extramural DISTRICT outside closed Close wall must still generate procedural houses, got: "
							+ rr.generatedHouses().size());
			double[][] closePoly = {{220, 260}, {420, 250}, {430, 80}, {210, 90}};
			for (GeneratedHouse h : rr.generatedHouses()) {
				assertFalse(CartoGeometry.pointInPolygon(h.cxFt(), h.cyFt(), closePoly),
						"Closed non-district Close enclosure must remain clear of procedural district houses: " + h);
			}
		}
	}

	@Test
	void multipleCoastsPartitionStraitAndMultiBayPeninsulaWithoutFloodingLand() throws Exception {
		ExtentFt ext = new ExtentFt(-500.0, 500.0, -500.0, 500.0);

		// 1. Strait ("Narrows"): two opposing W-E coastlines separating north mainland and south headland
		CoastInput northShore = new CoastInput(new double[][] {{-500.0, 120.0}, {0.0, 95.0}, {500.0, 130.0}}, 0.0,
				350.0);
		CoastInput southShore = new CoastInput(new double[][] {{-500.0, -130.0}, {0.0, -95.0}, {500.0, -120.0}}, 0.0,
				-350.0);
		SeaGeometry strait = CartoGeometry.buildSeaPolygons(ext, List.of(northShore, southShore), List.of());
		assertEquals(1, strait.seaPolygonsFt().size(), "Opposing strait coasts must yield 1 central sea channel");
		assertTrue(strait.isSea(0.0, 0.0), "Channel center between opposing coasts must be sea");
		assertFalse(strait.isSea(0.0, 350.0), "North shore (land_has) must remain land");
		assertFalse(strait.isSea(0.0, -350.0), "South shore (land_has) must remain land");

		// 2. Multi-bay peninsula: NW bay and SE bay cutting corners of one central landmass
		CoastInput nwBay = new CoastInput(new double[][] {{-500.0, 120.0}, {-120.0, 500.0}}, 0.0, 0.0);
		CoastInput seBay = new CoastInput(new double[][] {{120.0, -500.0}, {500.0, -120.0}}, 0.0, 0.0);
		SeaGeometry bays = CartoGeometry.buildSeaPolygons(ext, List.of(nwBay, seBay), List.of());
		assertEquals(2, bays.seaPolygonsFt().size(), "Two corner bays must yield 2 separate sea polygons");
		assertTrue(bays.isSea(-420.0, 420.0), "NW bay corner must be sea");
		assertTrue(bays.isSea(420.0, -420.0), "SE bay corner must be sea");
		assertFalse(bays.isSea(0.0, 0.0), "Central peninsula between the two bays must remain land");

		// 3. End-to-end sheet check: towns on both sides of a two-coast strait pass PLACE_IN_WATER
		try (Engine engine = engine(tempDb("quirk-two-coasts"))) {
			String campaign = committedCampaign(engine);
			engine.sessions().bootstrap(op(), campaign, null);
			WorldMapService wm = engine.worldMaps();

			String regRef = (String) engine.world()
					.materialize(op(), campaign, null, map("name", "Strait Coast", "kind", "REGION"), "GM").get("ref");
			String sheet = (String) wm.sheet(op(), campaign,
					map("location_ref", regRef, "scale", "COUNTRY", "unit", "MILE", "origin", "Strait Coast", "extent",
							map("west", -20, "east", 20, "south", -20, "north", 20), "status", "LIVE"))
					.get("sheet");

			wm.put(op(), campaign, map("sheet", sheet, "elements", List.of(
					map("key", "north-port", "kind", "TOWN", "name", "Northport", "population", 1200, "at",
							List.of(0, 8), "origin", "ESTABLISHED", "sources", List.of("event:1")),
					map("key", "south-port", "kind", "TOWN", "name", "Southport", "population", 900, "at",
							List.of(0, -8), "origin", "ESTABLISHED", "sources", List.of("event:1")),
					map("key", "north-coast", "kind", "COAST", "land_has", "north-port", "origin", "ESTABLISHED",
							"path", List.of(List.of(-20, 3), List.of(0, 2), List.of(20, 3))),
					map("key", "south-coast", "kind", "COAST", "land_has", "south-port", "origin", "ESTABLISHED",
							"path", List.of(List.of(-20, -3), List.of(0, -2), List.of(20, -3))))));

			Map<String, Object> check = wm.check(campaign, map("sheet", sheet));
			@SuppressWarnings("unchecked")
			List<Map<String, Object>> findings = (List<Map<String, Object>>) check.get("findings");
			assertFalse(findings.stream().anyMatch(f -> "PLACE_IN_WATER".equals(f.get("rule"))),
					"Towns on both landward sides of a two-coast strait must not trigger PLACE_IN_WATER: " + findings);
		}
	}

	@Test
	void gatePlacedMidSegmentDrawsAtProjectedPointInsteadOfNearestWallCorner() throws Exception {
		try (Engine engine = engine(tempDb("quirk-mid-segment-gate"))) {
			String campaign = committedCampaign(engine);
			engine.sessions().bootstrap(op(), campaign, null);
			WorldMapService wm = engine.worldMaps();

			String locRef = (String) engine.world()
					.materialize(op(), campaign, null, map("name", "Longwall", "kind", "SITE"), "GM").get("ref");
			String sheet = (String) wm
					.sheet(op(), campaign,
							map("location_ref", locRef, "scale", "SITE", "unit", "FOOT", "origin", "Longwall", "extent",
									map("west", -600, "east", 600, "south", -400, "north", 400), "status", "LIVE"))
					.get("sheet");

			// Straight north wall segment from [-400, 200] to [400, 200]; gate placed mid-segment at [20, 203]
			wm.put(op(), campaign,
					map("sheet", sheet, "elements", List.of(
							map("key", "bailey-wall", "kind", "WALL", "curve", "STRAIGHT", "origin", "ESTABLISHED",
									"outline",
									List.of(List.of(-400, 200), List.of(400, 200), List.of(400, -200),
											List.of(-400, -200))),
							map("key", "mid-gate", "kind", "GATE", "name", "Mid Gate", "wall", "bailey-wall", "at",
									List.of(20, 203), "origin", "ESTABLISHED"))));

			long sid = Ref.id(sheet, Ref.SHEET);
			ResolvedSheet rs = engine.db().read(tx -> CartoChecker.resolve(tx, tx.get("world_sheet", sid)));
			RenderResult rr = Cartographer.render(rs, "PLAYER", null, null, Cartographer.sharedFont());
			CanvasTransform xf = CanvasTransform.forView(rs.extentFt);

			Stamp gateStamp = null;
			for (ElementGroup g : rr.drawingList().groups()) {
				if ("mid-gate".equals(g.elementKey())) {
					for (Primitive p : g.primitives()) {
						if (p instanceof Stamp s && "wall-gate".equals(s.symbolId())) {
							gateStamp = s;
						}
					}
				}
			}
			assertNotNull(gateStamp, "Expected wall-gate stamp for mid-gate");
			assertEquals(xf.toScreenX(20.0), gateStamp.x(), 1.0,
					"Mid-segment gate must project to x=20 ft on segment, not snap to corner at x=+-400 ft");
			assertEquals(xf.toScreenY(200.0), gateStamp.y(), 1.0,
					"Mid-segment gate must project onto wall segment y=200 ft");
			assertEquals(0.0, Math.abs(gateStamp.rotationDeg()) % 180.0, 1.0,
					"Gate on horizontal E-W wall segment must align horizontally (0 deg mod 180), got: "
							+ gateStamp.rotationDeg());
		}
	}

	@Test
	void tacticalPropResolverIgnoresIncidentalHearthInLabelAndMapsPressToWardrobe() {
		Map<String, Object> deedsPress = Map.of("key", "deeds-press", "name", "Deeds press", "label",
				"Deeds press (The Cold Hearth)", "position_ft", List.of(10, 10));
		MapPropCatalog.PropSpec spec = MapPropCatalog.resolve(deedsPress);
		assertNotNull(spec, "Deeds press should resolve to a cupboard/wardrobe prop");
		assertEquals("wardrobe", spec.id(), "Deeds press must resolve to wardrobe, never hearth");
		assertFalse(MapPropCatalog.isLightEmitting(deedsPress), "Deeds press must not emit firelight");

		Map<String, Object> markerWithHearthLabel = Map.of("key", "stone-marker", "name", "Boundary marker", "label",
				"Marker (Cold Hearth)", "position_ft", List.of(10, 10));
		assertNull(MapPropCatalog.resolve(markerWithHearthLabel),
				"Generic named object whose label mentions Hearth must not match hearth prop");
		assertFalse(MapPropCatalog.isLightEmitting(markerWithHearthLabel));

		// Verify rendered DIM tactical room has identical pixels to an explicit wardrobe (zero firelight pool)
		Map<String, Object> withDeedsPress = Map.of("bounds_ft", List.of(0, 0, 20, 20), "illumination", "DIM", "rooms",
				List.of(Map.of("rect_ft", List.of(0, 0, 20, 20), "material", "OAK", "illumination", "DIM")), "objects",
				List.of(deedsPress));
		Map<String, Object> withExplicitWardrobe = Map.of("bounds_ft", List.of(0, 0, 20, 20), "illumination", "DIM",
				"rooms", List.of(Map.of("rect_ft", List.of(0, 0, 20, 20), "material", "OAK", "illumination", "DIM")),
				"objects", List.of(Map.of("key", "deeds-press", "prop", "wardrobe", "position_ft", List.of(10, 10))));
		byte[] pressPng = TacticalCartographer.render(withDeedsPress, Map.of("max_pixels", 240, "show_labels", false))
				.png();
		byte[] wardrobePng = TacticalCartographer
				.render(withExplicitWardrobe, Map.of("max_pixels", 240, "show_labels", false)).png();
		assertTrue(Arrays.equals(pressPng, wardrobePng),
				"Deeds press with 'Hearth' in label must render identically to an unlit wardrobe");
	}

	@Test
	void unpinnedSquareNameDrawsAtFallbackPositionWhenCenterHasBuilding() throws Exception {
		try (Engine engine = engine(tempDb("quirk-square-label"))) {
			String campaign = committedCampaign(engine);
			engine.sessions().bootstrap(op(), campaign, null);
			WorldMapService wm = engine.worldMaps();

			String locRef = (String) engine.world()
					.materialize(op(), campaign, null, map("name", "Marketton", "kind", "SETTLEMENT"), "GM").get("ref");
			String sheet = (String) wm.sheet(op(), campaign,
					map("location_ref", locRef, "scale", "SETTLEMENT", "unit", "YARD", "origin", "market", "extent",
							map("west", -500, "east", 500, "south", -400, "north", 400), "status", "LIVE"))
					.get("sheet");

			// Compact unpinned SQUARE with a Market Hall sitting right on its center [0, 0]
			wm.put(op(), campaign,
					map("sheet", sheet, "elements",
							List.of(map("key", "market", "kind", "SQUARE", "name", "Market Square", "surface", "COBBLE",
									"rank", 2, "origin", "ESTABLISHED", "outline",
									List.of(List.of(-48, 36), List.of(48, 36), List.of(48, -36), List.of(-48, -36))),
									map("key", "market-hall", "kind", "BUILDING", "use", "MARKET_HALL", "name",
											"Market Hall", "roof", "LEAD", "rank", 2, "origin", "ESTABLISHED", "rect",
											map("center", List.of(0, 0), "size", List.of(34, 18), "rotate", 0)))));

			RenderResult rr = renderRaw(engine, sheet);
			boolean marketPlaced = rr.placedLabels().stream().anyMatch(m -> "market".equals(m.get("key")));
			assertTrue(marketPlaced,
					"Unpinned SQUARE name should step to a clean fallback candidate instead of dropping, placed="
							+ rr.placedLabels() + ", dropped=" + rr.droppedLabels());
		}
	}

	@Test
	void footUnitSummariesAndDescriptionsUseFeetNeverFoots() throws Exception {
		assertEquals("foot", CartoStyle.unitLabel(Unit.FOOT, 1.0));
		assertEquals("feet", CartoStyle.unitLabel(Unit.FOOT, 600.0));

		try (Engine engine = engine(tempDb("quirk-feet-plural"))) {
			String campaign = committedCampaign(engine);
			engine.sessions().bootstrap(op(), campaign, null);
			WorldMapService wm = engine.worldMaps();

			String locRef = (String) engine.world()
					.materialize(op(), campaign, null, map("name", "Millstead", "kind", "SITE"), "GM").get("ref");
			String sheet = (String) wm.sheet(op(), campaign,
					map("location_ref", locRef, "scale", "SITE", "unit", "FOOT", "origin", "Millstead", "extent",
							map("west", -300, "east", 300, "south", -200, "north", 200), "status", "LIVE"))
					.get("sheet");

			wm.put(op(), campaign,
					map("sheet", sheet, "elements", List.of(
							map("key", "mill-house", "kind", "BUILDING", "use", "MILL", "name", "Old Mill", "roof",
									"SHINGLE", "origin", "ESTABLISHED", "sources", List.of("event:1"), "rect",
									map("center", List.of(0, 0), "size", List.of(50, 30), "rotate", 0)),
							map("key", "lane", "kind", "ROAD", "name", "Mill Lane", "origin", "ESTABLISHED", "sources",
									List.of("event:1"), "via", List.of(List.of(-250, -40), List.of(250, -40))))));

			SheetRenderResponse rendered = wm.renderSheet(campaign, sheet, "PLAYER", null,
					map("format", "PNG", "width_px", 512), true);
			String summary = String.valueOf(rendered.payload().get("summary"));
			assertTrue(summary.contains("feet"), "Render summary must say 'feet', got: " + summary);
			assertFalse(summary.toLowerCase(Locale.ROOT).contains("foots"),
					"Render summary must never say 'foots', got: " + summary);

			String descArea = Json.write(wm.describe(campaign,
					map("sheet", sheet, "area", map("west", -200, "east", 200, "south", -150, "north", 150))));
			assertTrue(descArea.contains("feet"), "DESCRIBE area must say 'feet', got: " + descArea);
			assertFalse(descArea.toLowerCase(Locale.ROOT).contains("foots"),
					"DESCRIBE area must never say 'foots', got: " + descArea);

			String descAlong = Json.write(wm.describe(campaign, map("sheet", sheet, "along", "lane")));
			assertTrue(descAlong.contains("feet"), "DESCRIBE along must say 'feet', got: " + descAlong);
			assertFalse(descAlong.toLowerCase(Locale.ROOT).contains("foots"),
					"DESCRIBE along must never say 'foots', got: " + descAlong);
		}
	}

	@Test
	void schemaExamplesContainZeroCampaignSpecificNames() {
		StringBuilder all = new StringBuilder(Json.write(CartoSchema.overview()).toLowerCase(Locale.ROOT));
		for (String kind : CartoSchema.kinds().keySet()) {
			all.append('\n').append(Json.write(CartoSchema.describeKind(kind)).toLowerCase(Locale.ROOT));
		}
		String dump = all.toString();
		for (String legacy : List.of("wexbridge", "sedge-holm", "hobs-ford", "narrows-ferry", "ceyne", "dunmore",
				"greyfall")) {
			assertFalse(dump.contains(legacy),
					"world_map:SCHEMA examples must not leak campaign name '" + legacy + "'");
		}
	}

	private static RenderResult renderRaw(Engine engine, String sheetRef) {
		long sid = Ref.id(sheetRef, Ref.SHEET);
		ResolvedSheet rs = engine.db().read(tx -> CartoChecker.resolve(tx, tx.get("world_sheet", sid)));
		return Cartographer.render(rs, "PLAYER", null, null, Cartographer.sharedFont());
	}
}
