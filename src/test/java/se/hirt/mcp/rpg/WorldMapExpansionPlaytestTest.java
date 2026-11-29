/*
 * Copyright (C) 2026 Marcus Hirt
 * SPDX-License-Identifier: BSD-3-Clause
 */
package se.hirt.mcp.rpg;

import io.quarkiverse.mcp.server.ImageContent;
import io.quarkiverse.mcp.server.TextContent;
import io.quarkiverse.mcp.server.ToolResponse;
import org.junit.jupiter.api.Test;
import se.hirt.mcp.rpg.maps.SceneService;
import se.hirt.mcp.rpg.protocol.Json;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static se.hirt.mcp.rpg.TestCampaigns.*;

/**
 * End-to-end multi-turn narrator/GM playtest of {@code world_map} and {@code render_map}:
 * <ol>
 * <li>Iterative {@code COUNTRY} regional sheet (*The Silver Reach*) with coastal town (*Saltmere*)
 * and inland city (*Highspire*).</li>
 * <li>Detailed {@code SETTLEMENT} sheets for *Saltmere* (harbour town) and *Highspire* (walled
 * river-crossing metropolis), guided by {@code world_map:FACTS} {@code parent_world_context}.</li>
 * <li>Two neighboring {@code COUNTRY} expansion tiles ({@code EAST}: *The Sunward March*,
 * {@code NORTH}: *The Frostmarch Uplands*) using {@code adjacent_to}, {@code edge_handoffs}, and
 * {@code SEAM_UNMATCHED} verification.</li>
 * <li>Stitched multi-tile World Overview renders ({@code render_map(campaign, "world")} for both
 * {@code GM} and {@code PLAYER}, plus {@code world_map:DESCRIBE}).</li>
 * </ol>
 */
class WorldMapExpansionPlaytestTest {

	@Test
	void authorsWorldMapTwoSettlementsTwoExpansionTilesAndStitchedOverview() throws Exception {
		Path outDir = Path.of("target", "world-playtest");
		Files.createDirectories(outDir);

		try (Engine engine = engine(tempDb("world-expansion-playtest"))) {
			String campaign = committedCampaign(engine);
			engine.sessions().bootstrap(op(), campaign, null);

			// Materialize campaign locations for the region, coastal town (Saltmere) & inland city (Highspire)
			String regionLoc = createLocation(engine, campaign, null, "REGION", "The Silver Reach",
					"Temperate maritime realm between the Western Sea and the Highspire river valley.");
			String saltmereLoc = createLocation(engine, campaign, regionLoc, "SETTLEMENT", "Saltmere",
					"Bustling sheltered-bay port town at the mouth of the Silvervein River.");
			String highspireLoc = createLocation(engine, campaign, regionLoc, "SETTLEMENT", "Highspire",
					"Walled inland cathedral and university city astride the Silvervein River.");

			MapTools tools = new MapTools();
			tools.engine = engine;

			// =========================================================================
			// STAGE 1: Regional World Map ("The Silver Reach", 80x60 miles) — 2 Turns
			// =========================================================================
			ToolResponse schemaResp = tools.worldMap("SCHEMA", null, null, Map.of());
			assertFalse(schemaResp.isError());

			ToolResponse factsInitResp = tools.worldMap("FACTS", campaign, null, Map.of("location", regionLoc));
			Map<String, Object> factsInit = unwrap(factsInitResp);
			assertTrue(factsInit.get("gaps").toString().contains("Saltmere"),
					"Initial FACTS should flag unplaced Saltmere & Highspire");

			ToolResponse sheet1Resp = tools.worldMap("SHEET", campaign, op(),
					map("location_ref", regionLoc, "scale", "COUNTRY", "unit", "MILE", "origin", "SaltmereCrossroads",
							"origin_latitude", 47.0, "origin_longitude", -4.0, "extent",
							map("west", -40, "east", 40, "south", -30, "north", 30), "title",
							map("text", "The Silver Reach", "subtitle", "Maritime Realm & River Vale"), "status",
							"DRAFT"));
			assertFalse(sheet1Resp.isError(), () -> text(sheet1Resp));
			String sheet1 = unwrap(sheet1Resp).get("sheet").toString();

			// Turn 1 PUT: Coastline with sheltered bay, mountains, river, Saltmere, Highspire & unbridged highway
			ToolResponse put1Resp = tools.worldMap("PUT", campaign, op(), map("sheet", sheet1, "elements", List.of(
					map("key", "silver-coast", "kind", "COAST", "name", "Silver Coast", "origin", "ESTABLISHED",
							"land_has", List.of(10, 0), "path", List.of(List.of(-26, -30), List.of(-23, -20),
									List.of(-25, -12), List.of(-15, -8), List.of(-14, -4), List.of(-24, 1),
									List.of(-21, 12), List.of(-18, 22), List.of(-16, 30))),
					map("key", "north-peaks", "kind", "MOUNTAINS", "name", "Frostfang Foothills", "origin", "ASSUMED",
							"outline", List.of(List.of(-8, 22), List.of(26, 21), List.of(32, 30), List.of(-10, 30))),
					map("key", "silvervein-river", "kind", "RIVER", "name", "Silvervein River", "origin", "ESTABLISHED",
							"path",
							List.of(List.of(6, 25), List.of(11, 16), List.of(14, 8), List.of(4, 3), List.of(-4, -1),
									List.of(-15, -5.5))),
					map("key", "east-fork", "kind", "RIVER", "name", "Sunward Fork", "origin", "ASSUMED", "path",
							List.of(List.of(40, 12), List.of(28, 11), List.of(14, 8))),
					map("key", "saltmere", "kind", "TOWN", "name", "Saltmere", "location_ref", saltmereLoc, "origin",
							"ESTABLISHED", "rank", 2, "population", 3400, "at", List.of(-14.2, -5.8), "facts",
							List.of(map("coastal", true))),
					map("key", "highspire", "kind", "CITY", "name", "Highspire", "location_ref", highspireLoc, "origin",
							"ESTABLISHED", "rank", 1, "population", 18500, "at", List.of(14.0, 8.0), "facts",
							List.of(map("on", "silvervein-river"))),
					// Intentionally cross silvervein-river at [-4, -1] without a BRIDGE in Turn 1!
					map("key", "kings-highway", "kind", "ROAD", "name", "King's Highway", "origin", "ESTABLISHED",
							"via",
							List.of("saltmere", List.of(-4, -1), "highspire", List.of(28, 6), List.of(40, 6))))));
			assertFalse(put1Resp.isError(), () -> text(put1Resp));
			Files.writeString(outDir.resolve("world-turn1-put.json"), text(put1Resp), StandardCharsets.UTF_8);

			savePng(tools.render(campaign, sheet1, Optional.of("GM"), Optional.empty(),
					Optional.of(map("format", "PNG", "width_px", 1280)), Optional.of(true)),
					outDir.resolve("world-turn1.png"));

			// Turn 2 PUT: Add Wexford Bridge & Village, Whisperwood Forest (with GM_ONLY sunken ruin),
			// fertile Highspire Vale farmlands, Lighthouse cape, Storm Isle, coaching inn & northern road!
			ToolResponse put2Resp = tools.worldMap("PUT", campaign, op(), map("sheet", sheet1, "elements", List.of(
					map("key", "wexford-bridge", "kind", "BRIDGE", "name", "Wexford Stone Bridge", "origin", "ASSUMED",
							"at", List.of(-4.0, -1.0)),
					map("key", "wexford", "kind", "VILLAGE", "name", "Wexford", "origin", "ASSUMED", "rank", 3,
							"population", 520, "at", List.of(-2.8, -2.2)),
					map("key", "highspire-vale", "kind", "FARMLAND", "name", "Highspire Vale", "origin", "ASSUMED",
							"outline", List.of(List.of(4, 1), List.of(27, 1), List.of(29, 15), List.of(6, 15))),
					map("key", "whisperwood", "kind", "FOREST", "name", "Whisperwood", "origin", "ESTABLISHED",
							"outline", List.of(List.of(-12, -24), List.of(22, -25), List.of(25, -6), List.of(-8, -8))),
					map("key", "sunken-fane", "kind", "RUIN", "name", "Sunken Fane of Nerath", "origin", "INVENTED",
							"visibility", "GM_ONLY", "icon", "RUIN", "at", List.of(7.0, -16.0)),
					map("key", "cape-lighthouse", "kind", "LANDMARK", "name", "Stormwatch Light", "origin", "ASSUMED",
							"icon", "LIGHTHOUSE", "at", List.of(-23.5, 1.2)),
					map("key", "storm-isle", "kind", "ISLAND", "name", "Gull Rock", "origin", "ASSUMED", "blob",
							map("center", List.of(-32, -4), "size", List.of(5.5, 3.8), "rotate", -18)),
					map("key", "silver-stag-inn", "kind", "INN", "name", "The Silver Stag Inn", "origin", "ASSUMED",
							"rank", 4, "at", List.of(5.5, 3.2)),
					map("key", "north-road", "kind", "ROAD", "name", "Frostmarch Road", "origin", "ASSUMED", "via",
							List.of("highspire", List.of(16, 19), List.of(16, 30))),
					map("key", "fane-track", "kind", "TRACK", "origin", "INVENTED", "visibility", "GM_ONLY", "via",
							List.of("wexford", "sunken-fane")))));
			assertFalse(put2Resp.isError(), () -> text(put2Resp));

			Map<String, Object> checkWorld = unwrap(tools.worldMap("CHECK", campaign, null, map("sheet", sheet1)));
			Files.writeString(outDir.resolve("world-turn2-check.json"), Json.write(checkWorld), StandardCharsets.UTF_8);
			assertEquals(0, ((Number) checkWorld.get("warn_count")).intValue(),
					() -> "Expected 0 WARN on polished Silver Reach sheet, got: " + checkWorld);

			// Promote sheet:1 to LIVE!
			assertFalse(tools.worldMap("SHEET", campaign, op(), map("sheet", sheet1, "status", "LIVE")).isError());

			savePng(tools.render(campaign, sheet1, Optional.of("GM"), Optional.empty(),
					Optional.of(map("format", "PNG", "width_px", 1280)), Optional.of(true)),
					outDir.resolve("world-turn2-gm.png"));
			savePng(tools.render(campaign, sheet1, Optional.of("PLAYER"), Optional.empty(),
					Optional.of(map("format", "PNG", "width_px", 1280)), Optional.of(true)),
					outDir.resolve("world-turn2-player.png"));

			// =========================================================================
			// STAGE 2: Coastal Harbour Town ("Saltmere", SETTLEMENT, unit: YARD)
			// =========================================================================
			Map<String, Object> saltmereFacts = unwrap(
					tools.worldMap("FACTS", campaign, null, map("location", saltmereLoc)));
			Files.writeString(outDir.resolve("saltmere-facts.json"), Json.write(saltmereFacts), StandardCharsets.UTF_8);
			Map<String, Object> saltParentCtx = SceneService.map(saltmereFacts.get("parent_world_context"));
			assertEquals(3400, ((Number) saltParentCtx.get("population")).intValue());
			assertEquals(true, saltParentCtx.get("coastal"));
			assertFalse(saltmereFacts.get("gaps").toString().contains("Missing population"),
					"Population recorded on parent world map must satisfy settlement FACTS!");

			ToolResponse saltSheetResp = tools.worldMap("SHEET", campaign, op(),
					map("location_ref", saltmereLoc, "scale", "SETTLEMENT", "unit", "YARD", "extent",
							map("west", -550, "east", 550, "south", -420, "north", 420), "title",
							map("text", "Saltmere", "subtitle", "Free Port of the Silver Mouth"), "style",
							map("label_mode", "NUMBERED_KEY"), "status", "DRAFT"));
			assertFalse(saltSheetResp.isError(), () -> text(saltSheetResp));
			String saltSheet = unwrap(saltSheetResp).get("sheet").toString();

			// Turn 1 of Saltmere: Coast, River Estuary, Curtain Wall, Gates, Harbour Quay, Piers & Districts
			ToolResponse saltPut1 = tools.worldMap("PUT", campaign, op(), map("sheet", saltSheet, "elements", List.of(
					map("key", "bay-coast", "kind", "COAST", "origin", "ESTABLISHED", "land_has", List.of(180, 0),
							"path",
							List.of(List.of(-320, -420), List.of(-260, -240), List.of(-150, -110), List.of(-135, 60),
									List.of(-210, 190), List.of(-290, 310), List.of(-250, 420))),
					map("key", "estuary", "kind", "RIVER", "name", "Silvervein Mouth", "origin", "ESTABLISHED", "width",
							48, "path",
							List.of(List.of(550, 250), List.of(310, 215), List.of(80, 185), List.of(-210, 190))),
					map("key", "town-wall", "kind", "WALL", "name", "Seaward Wall", "origin", "ASSUMED", "material",
							"STONE", "towers", true, "outline",
							List.of(List.of(-130, -140), List.of(40, -210), List.of(240, -175), List.of(330, -40),
									List.of(300, 130), List.of(130, 165), List.of(-90, 150), List.of(-145, 20))),
					map("key", "highspire-gate", "kind", "GATE", "name", "Highspire Gate", "origin", "ASSUMED", "wall",
							"town-wall", "at", List.of(315, 45)),
					map("key", "south-gate", "kind", "GATE", "name", "Woodcutters Gate", "origin", "ASSUMED", "wall",
							"town-wall", "at", List.of(140, -192)),
					map("key", "kings-road-in", "kind", "ROAD", "name", "King's Highway", "origin", "ESTABLISHED",
							"via", List.of("highspire-gate", List.of(440, 95), List.of(550, 140))),
					map("key", "south-track", "kind", "ROAD", "name", "Coast Track", "origin", "ASSUMED", "via",
							List.of("south-gate", List.of(175, -310), List.of(220, -420))),
					map("key", "quay-street", "kind", "STREET", "name", "Harbour Way", "origin", "ASSUMED", "rank", 1,
							"via",
							List.of(List.of(-125, -80), List.of(-118, 0), List.of(-115, 95), List.of(40, 110),
									List.of(180, 55), "highspire-gate")),
					map("key", "market-street", "kind", "STREET", "name", "Salt Street", "origin", "ASSUMED", "rank", 1,
							"via", List.of("south-gate", List.of(95, -60), List.of(40, 15), List.of(40, 110))),
					map("key", "market-sq", "kind", "SQUARE", "name", "Fishmarket Square", "origin", "ASSUMED",
							"surface", "COBBLE", "market_stalls", true, "fountain", true, "outline",
							List.of(List.of(-10, -25), List.of(85, -25), List.of(85, 50), List.of(-10, 50))),
					map("key", "grand-quay", "kind", "DOCK", "name", "Merchant Quay", "origin", "ASSUMED", "rect",
							map("center", List.of(-142, -5), "size", List.of(34, 150), "rotate", 4)),
					map("key", "north-pier", "kind", "PIER", "name", "King's Pier", "origin", "ASSUMED", "rect",
							map("center", List.of(-192, 35), "size", List.of(84, 14), "rotate", 4)),
					map("key", "south-pier", "kind", "PIER", "name", "Herring Pier", "origin", "ASSUMED", "rect",
							map("center", List.of(-192, -45), "size", List.of(78, 13), "rotate", 4)),
					map("key", "harbour-ward", "kind", "DISTRICT", "name", "Harbourside", "origin", "ASSUMED",
							"density", "HIGH", "roof", "SLATE", "outline",
							List.of(List.of(-115, -120), List.of(35, -165), List.of(85, -35), List.of(-10, -35),
									List.of(-15, 65), List.of(-105, 130))),
					map("key", "east-ward", "kind", "DISTRICT", "name", "Uphill Ward", "origin", "ASSUMED", "density",
							"MEDIUM", "roof", "TILE", "outline", List.of(List.of(95, -165), List.of(230, -155),
									List.of(305, -30), List.of(280, 115), List.of(110, 145), List.of(95, 55))))));
			assertFalse(saltPut1.isError(), () -> text(saltPut1));

			savePng(tools.render(campaign, saltSheet, Optional.of("GM"), Optional.empty(),
					Optional.of(map("format", "PNG", "width_px", 1280)), Optional.of(true)),
					outDir.resolve("saltmere-turn1.png"));

			// Turn 2 of Saltmere: Add Water Gate (resolving STREET_THROUGH_WALL), signature port buildings,
			// ships, headland beacon & extramural farms!
			ToolResponse saltPut2 = tools.worldMap("PUT", campaign, op(),
					map("sheet", saltSheet, "elements", List.of(
							map("key", "water-gate", "kind", "GATE", "name", "Water Gate", "origin", "ASSUMED", "at",
									List.of(-141, -10)),
							map("key", "quay-street", "kind", "STREET", "name", "Harbour Way", "origin", "ASSUMED",
									"rank", 1, "via",
									List.of("grand-quay", "water-gate", List.of(-108, -8), List.of(-95, 88),
											List.of(40, 110), List.of(180, 55), "highspire-gate")),
							map("key", "guildhall", "kind", "BUILDING", "use", "GUILDHALL", "name",
									"Mariners Guildhall", "origin", "ASSUMED", "rank", 2, "roof", "SLATE", "at",
									List.of(35, 78)),
							map("key", "customs-house", "kind", "BUILDING", "use", "WAREHOUSE", "name",
									"Royal Customs House", "origin", "ASSUMED", "rank", 2, "roof", "SLATE", "at",
									List.of(-92, -38)),
							map("key", "sea-shrine", "kind", "BUILDING", "use", "TEMPLE", "name", "Temple of the Tides",
									"origin", "ASSUMED", "rank", 2, "roof", "COPPER", "at", List.of(-42, -112)),
							map("key", "anchor-inn", "kind", "BUILDING", "use", "INN", "name", "The Salty Anchor",
									"origin", "ASSUMED", "rank", 3, "roof", "TILE", "at", List.of(115, 22)),
							map("key", "harbour-keep", "kind", "BUILDING", "use", "KEEP", "name", "Seaward Bastion",
									"origin", "ASSUMED", "rank", 1, "roof", "LEAD", "scale", 0.85, "at",
									List.of(-68, 118)),
							map("key", "headland-light", "kind", "BUILDING", "use", "LIGHTHOUSE", "name",
									"Harbour Beacon", "origin", "ASSUMED", "rank", 2, "at", List.of(-210, -280)),
							map("key", "beacon-track", "kind", "TRACK", "origin", "ASSUMED", "via",
									List.of("south-gate", List.of(-35, -230), List.of(-135, -245), "headland-light")),
							map("key", "flagship", "kind", "SHIP", "name", "The Silver Gull", "origin", "INVENTED",
									"vessel", "CARRACK", "at", List.of(-265, 5), "rotate", 14),
							map("key", "east-farms", "kind", "FARMLAND", "origin", "ASSUMED", "outline", List
									.of(List.of(345, -240), List.of(540, -240), List.of(540, 75), List.of(355, 20))))));
			assertFalse(saltPut2.isError(), () -> text(saltPut2));

			Map<String, Object> saltCheck = unwrap(tools.worldMap("CHECK", campaign, null, map("sheet", saltSheet)));
			Files.writeString(outDir.resolve("saltmere-check.json"), Json.write(saltCheck), StandardCharsets.UTF_8);
			assertEquals(0, ((Number) saltCheck.get("warn_count")).intValue(),
					() -> "Expected 0 WARN on Saltmere settlement sheet, got: " + saltCheck);
			assertFalse(tools.worldMap("SHEET", campaign, op(), map("sheet", saltSheet, "status", "LIVE")).isError());

			savePng(tools.render(campaign, saltSheet, Optional.of("GM"), Optional.empty(),
					Optional.of(map("format", "PNG", "width_px", 1280)), Optional.of(true)),
					outDir.resolve("saltmere-turn2.png"));
			savePng(tools.render(campaign, saltSheet, Optional.of("PLAYER"), Optional.empty(),
					Optional.of(map("format", "PNG", "width_px", 1280, "window",
							map("west", -310, "east", 140, "south", -180, "north", 190))),
					Optional.of(true)), outDir.resolve("saltmere-harbour-zoom.png"));

			// =========================================================================
			// STAGE 3: Inland Walled Metropolis ("Highspire", SETTLEMENT, unit: YARD)
			// =========================================================================
			Map<String, Object> highFacts = unwrap(
					tools.worldMap("FACTS", campaign, null, map("location", highspireLoc)));
			Map<String, Object> highParentCtx = SceneService.map(highFacts.get("parent_world_context"));
			assertEquals(18500, ((Number) highParentCtx.get("population")).intValue());
			assertEquals(false, highParentCtx.get("coastal"));

			ToolResponse highSheetResp = tools.worldMap("SHEET", campaign, op(),
					map("location_ref", highspireLoc, "scale", "SETTLEMENT", "unit", "YARD", "extent",
							map("west", -850, "east", 850, "south", -650, "north", 650), "title",
							map("text", "Highspire", "subtitle", "Seat of the Silver Crown"), "style",
							map("label_mode", "NUMBERED_KEY"), "status", "DRAFT"));
			assertFalse(highSheetResp.isError(), () -> text(highSheetResp));
			String highSheet = unwrap(highSheetResp).get("sheet").toString();

			ToolResponse highPut = tools
					.worldMap("PUT", campaign, op(),
							map("sheet", highSheet, "elements", List.of(
									map("key", "silvervein", "kind", "RIVER", "name", "Silvervein River", "origin",
											"ESTABLISHED", "width", 62, "path",
											List.of(List.of(-120, 650), List.of(-50, 290), List.of(20, -20),
													List.of(-90, -340), List.of(-260, -650))),
									map("key", "city-wall", "kind", "WALL", "name", "Crown Curtain Wall", "origin",
											"ESTABLISHED", "material", "STONE", "towers", true, "outline",
											List.of(List.of(-520, -210), List.of(-310, -430), List.of(90, -450),
													List.of(440, -320), List.of(540, 20), List.of(430, 360),
													List.of(110, 460), List.of(-280, 410), List.of(-490, 150))),
									map("key", "west-gate", "kind", "GATE", "name", "Saltmere Gate", "origin",
											"ESTABLISHED", "wall", "city-wall", "at", List.of(-505, -30)),
									map("key", "east-gate", "kind", "GATE", "name", "Sunward Gate", "origin",
											"ESTABLISHED", "wall", "city-wall", "at", List.of(540, 20)),
									map("key", "north-gate", "kind", "GATE", "name", "Frostmarch Gate", "origin",
											"ESTABLISHED", "wall", "city-wall", "at", List.of(110, 460)),
									map("key", "kings-bridge", "kind", "BRIDGE", "name", "Crown Bridge", "origin",
											"ESTABLISHED", "at", List.of(18, -10)),
									map("key", "north-bridge", "kind", "BRIDGE", "name", "Scholars Bridge", "origin",
											"ASSUMED", "at", List.of(-42, 230)),
									map("key", "west-highway", "kind", "ROAD", "name", "Saltmere Road", "origin",
											"ESTABLISHED", "via",
											List.of(List.of(-850, -180), List.of(-670, -95), "west-gate")),
									map("key", "east-highway", "kind", "ROAD", "name", "Sunward Highway", "origin",
											"ESTABLISHED", "via",
											List.of("east-gate", List.of(700, 10), List.of(850, -20))),
									map("key", "north-highway", "kind", "ROAD", "name", "Frostmarch Road", "origin",
											"ESTABLISHED", "via",
											List.of("north-gate", List.of(130, 560), List.of(150, 650))),
									map("key", "grand-ave", "kind", "STREET", "name", "Processional Way", "origin",
											"ESTABLISHED", "rank", 1, "via",
											List.of("west-gate", List.of(-220, -20), "kings-bridge", List.of(195, 10),
													"east-gate")),
									map("key", "north-ave", "kind", "STREET", "name", "Spire Avenue", "origin",
											"ASSUMED", "rank", 1, "via",
											List.of(List.of(195, 10), List.of(160, 220), "north-gate")),
									map("key", "college-way", "kind", "STREET", "name", "Scholars Way", "origin",
											"ASSUMED", "rank", 2, "via",
											List.of(List.of(-220, -20), List.of(-210, 210), "north-bridge",
													List.of(160, 220))),
									map("key", "crown-plaza", "kind", "SQUARE", "name", "Grand Concourse", "origin",
											"ESTABLISHED", "surface", "PAVED", "market_stalls", true, "fountain", true,
											"outline",
											List.of(List.of(135, -45), List.of(255, -45), List.of(255, 65),
													List.of(135, 65))),
									map("key", "citadel-precinct", "kind", "PRECINCT", "name", "Citadel Mount",
											"origin", "ESTABLISHED", "outline",
											List.of(List.of(250, 140), List.of(435, 140), List.of(455, 310),
													List.of(260, 325))),
									map("key", "citadel-keep", "kind", "BUILDING", "use", "KEEP", "name",
											"Highspire Citadel", "origin", "ESTABLISHED", "rank", 1, "roof", "SLATE",
											"at", List.of(355, 235)),
									map("key", "cathedral", "kind", "BUILDING", "use", "CATHEDRAL", "name",
											"Cathedral of the Sun", "origin", "ESTABLISHED", "rank", 1, "roof",
											"COPPER", "at", List.of(195, 125)),
									map("key", "collegium", "kind", "BUILDING", "use", "SCHOOL", "name",
											"Arcane Collegium", "origin", "ASSUMED", "rank", 2, "roof", "LEAD", "at",
											List.of(-265, 255)),
									map("key", "arena", "kind", "BUILDING", "use", "ARENA", "name",
											"Imperial Tilt-Yard", "origin", "ASSUMED", "rank", 2, "roof", "TILE", "at",
											List.of(245, -210)),
									map("key", "west-bank-ward", "kind", "DISTRICT", "name", "Weavers & River Ward",
											"origin", "ASSUMED", "density", "HIGH", "roof", "TILE", "outline",
											List.of(List.of(-465, -185), List.of(-260, -375), List.of(-85, -260),
													List.of(-35, 185), List.of(-190, 195), List.of(-455, 110))),
									map("key", "east-high-ward", "kind", "DISTRICT", "name",
											"Cathedral & Merchants Ward", "origin", "ASSUMED", "density", "HIGH",
											"roof", "SLATE", "outline",
											List.of(List.of(55, -390), List.of(395, -285), List.of(495, -10),
													List.of(270, -55), List.of(125, -55), List.of(45, -45))),
									map("key", "north-noble-ward", "kind", "DISTRICT", "name", "Spireside Noble Ward",
											"origin", "ASSUMED", "density", "MEDIUM", "roof", "SLATE", "gardens", true,
											"outline",
											List.of(List.of(15, 75), List.of(235, 85), List.of(235, 395),
													List.of(65, 425), List.of(-20, 265))),
									map("key", "south-fields", "kind", "FARMLAND", "origin", "ASSUMED", "outline",
											List.of(List.of(120, -630), List.of(680, -630), List.of(720, -360),
													List.of(180, -470))))));
			assertFalse(highPut.isError(), () -> text(highPut));

			Map<String, Object> highCheck = unwrap(tools.worldMap("CHECK", campaign, null, map("sheet", highSheet)));
			Files.writeString(outDir.resolve("highspire-check.json"), Json.write(highCheck), StandardCharsets.UTF_8);
			assertEquals(0, ((Number) highCheck.get("warn_count")).intValue(),
					() -> "Expected 0 WARN on Highspire city sheet, got: " + highCheck);
			assertFalse(tools.worldMap("SHEET", campaign, op(), map("sheet", highSheet, "status", "LIVE")).isError());

			savePng(tools.render(campaign, highSheet, Optional.of("GM"), Optional.empty(),
					Optional.of(map("format", "PNG", "width_px", 1400)), Optional.of(true)),
					outDir.resolve("highspire-city.png"));

			// =========================================================================
			// STAGE 4: Expand World Map with Two Adjacent Tiles (EAST & NORTH) + Overview!
			// =========================================================================

			// 4A. Create EAST tile ("The Sunward March") using adjacent_to: {sheet: sheet1, side: "EAST"}
			ToolResponse eastSheetResp = tools.worldMap("SHEET", campaign, op(),
					map("adjacent_to", map("sheet", sheet1, "side", "EAST"), "title",
							map("text", "The Sunward March", "subtitle", "Eastern Lakes & Border Marches")));
			assertFalse(eastSheetResp.isError(), () -> text(eastSheetResp));
			Map<String, Object> eastSheetAck = unwrap(eastSheetResp);
			Files.writeString(outDir.resolve("tile-east-sheet.json"), Json.write(eastSheetAck), StandardCharsets.UTF_8);
			String eastSheet = eastSheetAck.get("sheet").toString();
			assertNotNull(eastSheetAck.get("edge_handoffs"),
					"Creating an adjacent tile must return edge_handoffs from the shared border!");
			assertTrue(eastSheetAck.get("edge_handoffs").toString().contains("-40"),
					"East tile handoffs should translate x=+40 on sheet:1 to x=-40 on the new tile: "
							+ eastSheetAck.get("edge_handoffs"));

			// First put only an inland town without continuing the border river/road -> verify SEAM_UNMATCHED fires!
			tools.worldMap("PUT", campaign, op(),
					map("sheet", eastSheet, "elements",
							List.of(map("key", "dawnwatch", "kind", "TOWN", "name", "Dawnwatch", "origin", "ASSUMED",
									"rank", 2, "population", 2900, "at", List.of(8.0, 4.0)))));
			Map<String, Object> seamWarnCheck = unwrap(
					tools.worldMap("CHECK", campaign, null, map("sheet", eastSheet)));
			assertTrue(seamWarnCheck.get("findings").toString().contains("SEAM_UNMATCHED"),
					"Expected SEAM_UNMATCHED warning before connecting border road & river: " + seamWarnCheck);

			// Now complete The Sunward March connecting [-40, 12] river & [-40, 6] highway seamlessly!
			ToolResponse eastPutResp = tools.worldMap("PUT", campaign, op(), map("sheet", eastSheet, "elements",
					List.of(map("key", "mirrormere", "kind", "LAKE", "name", "Lake Mirrormere", "origin", "ASSUMED",
							"outline", List.of(List.of(-18, 6), List.of(-2, 4), List.of(3, 18), List.of(-15, 20))),
							map("key", "abbey-isle", "kind", "ISLAND", "name", "Isle of St. Cael", "origin", "ASSUMED",
									"blob", map("center", List.of(-8, 12), "size", List.of(5.0, 4.0))),
							map("key", "isle-abbey", "kind", "LANDMARK", "name", "Mirrormere Abbey", "origin",
									"ASSUMED", "icon", "ABBEY", "at", List.of(-8.0, 12.0)),
							map("key", "sunward-river-west", "kind", "RIVER", "name", "Sunward Fork", "origin",
									"ASSUMED", "path", List.of(List.of(-11, 12), List.of(-30, 12), List.of(-40, 12))),
							map("key", "headwater-stream", "kind", "RIVER", "name", "Silverrill", "origin", "ASSUMED",
									"path", List.of(List.of(22, 24), List.of(10, 19), List.of(1, 15))),
							map("key", "sunward-peaks", "kind", "MOUNTAINS", "name", "Redcrest Range", "origin",
									"ASSUMED", "outline",
									List.of(List.of(14, 18), List.of(38, 14), List.of(40, 30), List.of(10, 30))),
							map("key", "sunscar-badlands", "kind", "BADLANDS", "name", "Sunscar Wastes", "origin",
									"ASSUMED", "outline",
									List.of(List.of(22, -28), List.of(40, -28), List.of(40, 10), List.of(24, 6))),
							map("key", "golden-steppe", "kind", "STEPPE", "name", "Golden Downs", "origin", "ASSUMED",
									"outline",
									List.of(List.of(-34, -22), List.of(16, -24), List.of(18, -2), List.of(-30, 0))),
							map("key", "kings-highway-east", "kind", "ROAD", "name", "King's Highway", "origin",
									"ESTABLISHED", "via",
									List.of(List.of(-40, 6), List.of(-22, 2), "dawnwatch", List.of(24, 2))),
							map("key", "march-keep", "kind", "LANDMARK", "name", "Sunward Keep", "origin", "ASSUMED",
									"icon", "KEEP", "at", List.of(24.0, 2.0)),
							map("key", "eastern-frontier", "kind", "BORDER", "name", "March Frontier", "origin",
									"ASSUMED", "color", "CRIMSON", "path",
									List.of(List.of(20, -30), List.of(22, -8), List.of(24, 8), List.of(18, 30))))));
			assertFalse(eastPutResp.isError(), () -> text(eastPutResp));

			Map<String, Object> eastCheck = unwrap(tools.worldMap("CHECK", campaign, null, map("sheet", eastSheet)));
			assertEquals(0, ((Number) eastCheck.get("warn_count")).intValue(),
					() -> "Expected 0 WARN on connected East tile, got: " + eastCheck);
			assertFalse(tools.worldMap("SHEET", campaign, op(), map("sheet", eastSheet, "status", "LIVE")).isError());

			savePng(tools.render(campaign, eastSheet, Optional.of("GM"), Optional.empty(),
					Optional.of(map("format", "PNG", "width_px", 1280)), Optional.of(true)),
					outDir.resolve("tile-east.png"));

			// 4B. Create NORTH tile ("The Frostmarch Uplands") using adjacent_to: {sheet: sheet1, side: "NORTH"}
			ToolResponse northSheetResp = tools.worldMap("SHEET", campaign, op(),
					map("adjacent_to", map("sheet", sheet1, "side", "NORTH"), "title",
							map("text", "The Frostmarch Uplands", "subtitle", "Northern Fjords & Iron Peaks")));
			assertFalse(northSheetResp.isError(), () -> text(northSheetResp));
			Map<String, Object> northSheetAck = unwrap(northSheetResp);
			Files.writeString(outDir.resolve("tile-north-sheet.json"), Json.write(northSheetAck),
					StandardCharsets.UTF_8);
			String northSheet = northSheetAck.get("sheet").toString();
			assertNotNull(northSheetAck.get("edge_handoffs"));

			ToolResponse northPutResp = tools.worldMap("PUT", campaign, op(),
					map("sheet", northSheet, "elements", List.of(
							// Continue coastline seamlessly from [-16, -30] up through northern fjords!
							map("key", "fjord-coast", "kind", "COAST", "name", "Frostfjord Coast", "origin", "ASSUMED",
									"land_has", List.of(15, 0), "path",
									List.of(List.of(-16, -30), List.of(-19, -18), List.of(-11, -10), List.of(-23, -4),
											List.of(-20, 8), List.of(-12, 16), List.of(-25, 22), List.of(-22, 30))),
							map("key", "high-tundra", "kind", "TUNDRA", "name", "Hoarfrost Fell", "origin", "ASSUMED",
									"outline",
									List.of(List.of(-10, 6), List.of(40, 8), List.of(40, 30), List.of(-18, 30))),
							map("key", "icecrown-glacier", "kind", "GLACIER", "name", "Icecrown Glacier", "origin",
									"ASSUMED", "outline",
									List.of(List.of(8, 18), List.of(36, 17), List.of(38, 30), List.of(6, 30))),
							map("key", "frostfang-main", "kind", "MOUNTAINS", "name", "Frostfang Mountains", "origin",
									"ASSUMED", "outline",
									List.of(List.of(-10, -30), List.of(32, -30), List.of(34, -10), List.of(-6, -12))),
							map("key", "pine-march", "kind", "FOREST", "name", "Blackpine Woods", "origin", "ASSUMED",
									"outline",
									List.of(List.of(-12, -8), List.of(16, -8), List.of(14, 8), List.of(-10, 6))),
							map("key", "ironhold", "kind", "TOWN", "name", "Ironhold", "origin", "ASSUMED", "rank", 2,
									"population", 2100, "at", List.of(16.0, 2.0)),
							map("key", "deepdelve-mine", "kind", "LANDMARK", "name", "Deepdelve Iron Mine", "origin",
									"ASSUMED", "icon", "MINE", "at", List.of(26.0, -4.0)),
							map("key", "frost-river", "kind", "RIVER", "name", "Glacier Run", "origin", "ASSUMED",
									"path", List.of(List.of(18, 18), List.of(16, 2), List.of(2, 0), List.of(-11, -10))),
							map("key", "iron-pass", "kind", "PASS", "name", "Iron Gate Pass", "origin", "ASSUMED", "at",
									List.of(16.0, -19.0)),
							map("key", "frost-bridge", "kind", "BRIDGE", "name", "Ironhold Bridge", "origin", "ASSUMED",
									"at", List.of(16.0, 2.0)),
							// Continue Frostmarch Road seamlessly from [16, -30] through Iron Gate Pass to Ironhold!
							map("key", "frostmarch-road-north", "kind", "ROAD", "name", "Frostmarch Road", "origin",
									"ASSUMED", "via",
									List.of(List.of(16, -30), "iron-pass", "ironhold", "deepdelve-mine")),
							map("key", "frost-giant-cairn", "kind", "BARROW", "name", "Jarl's Frost Barrow", "origin",
									"INVENTED", "visibility", "GM_ONLY", "at", List.of(2.0, 20.0)))));
			assertFalse(northPutResp.isError(), () -> text(northPutResp));

			Map<String, Object> northCheck = unwrap(tools.worldMap("CHECK", campaign, null, map("sheet", northSheet)));
			assertEquals(0, ((Number) northCheck.get("warn_count")).intValue(),
					() -> "Expected 0 WARN on connected North tile, got: " + northCheck);
			assertFalse(tools.worldMap("SHEET", campaign, op(), map("sheet", northSheet, "status", "LIVE")).isError());

			savePng(tools.render(campaign, northSheet, Optional.of("GM"), Optional.empty(),
					Optional.of(map("format", "PNG", "width_px", 1280)), Optional.of(true)),
					outDir.resolve("tile-north.png"));

			// 4C. Query world_map:GET {}, world_map:DESCRIBE {sheet: "world"} & render_map(campaign, "world")!
			Map<String, Object> allSheetsList = unwrap(tools.worldMap("GET", campaign, null, Map.of()));
			Files.writeString(outDir.resolve("world-sheets-index.json"), Json.write(allSheetsList),
					StandardCharsets.UTF_8);
			List<Map<String, Object>> worldTiles = SceneService.maps(allSheetsList.get("world_tiles"));
			assertEquals(3, worldTiles.size(), "Expected 3 regional COUNTRY tiles in world_tiles summary");
			assertNotNull(allSheetsList.get("overview_render_hint"));

			Map<String, Object> worldProse = unwrap(
					tools.worldMap("DESCRIBE", campaign, null, map("sheet", "world", "audience", "PLAYER")));
			Files.writeString(outDir.resolve("world-overview-describe.json"), Json.write(worldProse),
					StandardCharsets.UTF_8);
			assertEquals(3, ((Number) worldProse.get("tile_count")).intValue());
			String proseText = String.valueOf(worldProse.get("prose"));
			assertTrue(proseText.startsWith("160.0 by 120.0 miles"),
					"Expected exact planar 160x120 mile stitched extent without spherical drift: " + proseText);
			assertTrue(
					proseText.contains("Highspire") && proseText.contains("Saltmere") && proseText.contains("Dawnwatch")
							&& proseText.contains("Ironhold"),
					"Stitched world overview prose must span places across all 3 tiles: " + proseText);
			assertFalse(proseText.contains("Sunken Fane") || proseText.contains("Jarl's Frost Barrow"),
					"PLAYER overview prose must conceal GM_ONLY sites across all tiles!");

			// Render stitched 3-tile World Overview for both GM and PLAYER!
			savePng(tools.render(campaign, "world", Optional.of("GM"), Optional.empty(),
					Optional.of(map("format", "PNG", "width_px", 1600)), Optional.of(true)),
					outDir.resolve("world-overview-gm.png"));
			savePng(tools.render(campaign, "world", Optional.of("PLAYER"), Optional.empty(),
					Optional.of(map("format", "PNG", "width_px", 1600)), Optional.of(true)),
					outDir.resolve("world-overview-player.png"));
		}
	}

	private static String createLocation(
		Engine engine, String campaignRef, String parentRef, String kind, String name, String desc) {
		var spec = new java.util.LinkedHashMap<String, Object>();
		spec.put("name", name);
		spec.put("kind", kind);
		spec.put("description", desc);
		if (parentRef != null) {
			spec.put("parent", parentRef);
		}
		return (String) engine.world().materialize(op(), campaignRef, null, spec, "GM").get("ref");
	}

	private static Map<String, Object> unwrap(ToolResponse resp) {
		assertFalse(resp.isError(), () -> text(resp));
		Map<String, Object> outer = Json.readMap(text(resp));
		return outer.containsKey("result") ? SceneService.map(outer.get("result")) : outer;
	}

	private static String text(ToolResponse resp) {
		return resp.content().stream().filter(TextContent.class::isInstance).map(c -> ((TextContent) c).text())
				.findFirst().orElse("");
	}

	private static void savePng(ToolResponse resp, Path out) throws Exception {
		assertFalse(resp.isError(), () -> "Render failed: " + text(resp));
		ImageContent img = resp.content().stream().filter(ImageContent.class::isInstance).map(ImageContent.class::cast)
				.findFirst().orElseThrow();
		Files.write(out, Base64.getDecoder().decode(img.data()));
	}
}
