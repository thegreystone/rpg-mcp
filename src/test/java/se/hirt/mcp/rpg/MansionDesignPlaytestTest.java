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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static se.hirt.mcp.rpg.TestCampaigns.*;

/**
 * Multi-turn MCP tool walkthrough designing Ravenshollow Manor via {@link MapTools}
 * ({@code map_preparation:BEGIN -> render_map -> REVISE -> render_map -> REVISE -> VALIDATE -> PUBLISH -> map_play -> render_map}).
 */
class MansionDesignPlaytestTest {

	@Test
	void designsRavenshollowManorAcrossIterativeToolCalls() throws Exception {
		Path outDir = Path.of("target", "mansion-playtest");
		Files.createDirectories(outDir);

		try (Engine engine = engine(tempDb("mansion-playtest"))) {
			String campaign = committedCampaign(engine);
			engine.sessions().bootstrap(op(), campaign, null);

			MapTools tools = new MapTools();
			tools.engine = engine;

			// =========================================================================
			// TURN 1: Initial BEGIN skeleton of Ravenshollow Manor (15 rooms, 3 levels)
			// Parlor, State Dining Room & East Upper Wing left sparse for iterative turns!
			// =========================================================================
			var proposal = new LinkedHashMap<String, Object>();
			proposal.put("name", "Ravenshollow Manor");
			proposal.put("location_ref", "location:1");
			proposal.put("levels", List.of(-1, 0, 1));
			proposal.put("illumination", "DIM");
			proposal.put("wealth", "WEALTHY");
			proposal.put("room_count", 15);
			proposal.put("rooms", List.of(
					// Level 0: Forecourt, Formal East Garden, Corps-de-Logis & Slate-Roofed Service Wing
					Map.of("key", "forecourt", "name", "Carriage Forecourt", "level", 0, "rect_ft",
							List.of(0, 0, 80, 15), "material", "COBBLESTONE", "outdoor", true, "enclosed", false,
							"illumination", "BRIGHT"),
					Map.of("key", "garden", "name", "Formal East Garden", "level", 0, "rect_ft",
							List.of(60, 15, 20, 35), "material", "GRASS", "outdoor", true, "illumination", "BRIGHT"),
					Map.of("key", "vestibule", "name", "Entry Vestibule", "level", 0, "rect_ft",
							List.of(15, 15, 30, 10), "furnish", "VESTIBULE"),
					Map.of("key", "parlor", "name", "West Parlor", "level", 0, "rect_ft", List.of(0, 15, 15, 20),
							"material", "WALNUT"),
					Map.of("key", "steward-office", "name", "Steward's Office", "level", 0, "rect_ft",
							List.of(0, 35, 15, 15), "furnish", "INN_OFFICE", "roof", "SLATE"),
					Map.of("key", "great-hall", "name", "Great Hall", "level", 0, "rect_ft", List.of(15, 25, 30, 25),
							"furnish", "GREAT_HALL"),
					Map.of("key", "dining-room", "name", "State Dining Room", "level", 0, "rect_ft",
							List.of(45, 15, 15, 25), "material", "MAHOGANY", "roof", "SLATE"),
					Map.of("key", "buttery", "name", "Buttery & Pantry", "level", 0, "rect_ft", List.of(45, 40, 15, 10),
							"furnish", "INN_LARDER", "roof", "SLATE"),
					Map.of("key", "servants-hall", "name", "Servants Quarters", "level", 0, "rect_ft",
							List.of(0, 50, 15, 20), "furnish", "INN_BUNKROOM", "roof", "SLATE"),
					Map.of("key", "kitchen", "name", "Manor Kitchen", "level", 0, "rect_ft", List.of(15, 50, 35, 20),
							"furnish", "INN_KITCHEN", "roof", "SLATE"),
					Map.of("key", "coach-house", "name", "Coach House", "level", 0, "rect_ft", List.of(50, 50, 30, 20),
							"furnish", "STABLE", "roof", "SLATE"),

					// Level 1: Initial Upper Noble Wing (West & Center; East wing added in Turn 2)
					Map.of("key", "gallery", "name", "Portrait Gallery", "level", 1, "rect_ft", List.of(15, 30, 30, 5),
							"furnish", "UPPER_CORRIDOR"),
					Map.of("key", "solar", "name", "Lord Vane's Solar", "level", 1, "rect_ft", List.of(0, 15, 15, 20),
							"furnish", "STUDY"),
					Map.of("key", "master-suite", "name", "Master Bedchamber", "level", 1, "rect_ft",
							List.of(15, 35, 30, 15), "furnish", "INN_SUITE"),
					Map.of("key", "guest-south", "name", "South Guest Chamber", "level", 1, "rect_ft",
							List.of(15, 15, 30, 15), "furnish", "INN_BEDROOM_DOUBLE"),

					// Level -1: Wine Cellar beneath Manor Kitchen
					Map.of("key", "wine-cellar", "name", "Wine Cellar", "level", -1, "over_room", "kitchen", "furnish",
							"INN_CELLAR")));
			proposal.put("room_count", 16);

			proposal.put("connections", List.of(
					// Ground floor circulation
					Map.of("key", "front-doors", "from", "forecourt", "to", "vestibule", "kind", "DOUBLE_DOOR", "state",
							"CLOSED"),
					Map.of("key", "vest-hall", "from", "vestibule", "to", "great-hall", "kind", "DOUBLE_DOOR", "state",
							"OPEN"),
					Map.of("key", "vest-parlor", "from", "vestibule", "to", "parlor", "kind", "DOOR", "state", "OPEN"),
					Map.of("key", "parlor-office", "from", "parlor", "to", "steward-office", "kind", "DOOR", "state",
							"CLOSED"),
					Map.of("key", "office-servants", "from", "steward-office", "to", "servants-hall", "kind", "DOOR",
							"state", "CLOSED"),
					Map.of("key", "hall-dining", "from", "great-hall", "to", "dining-room", "kind", "DOOR", "state",
							"OPEN"),
					Map.of("key", "dining-buttery", "from", "dining-room", "to", "buttery", "kind", "DOOR", "state",
							"CLOSED"),
					Map.of("key", "hall-buttery", "from", "great-hall", "to", "buttery", "kind", "DOOR", "state",
							"CLOSED"),
					Map.of("key", "buttery-kitchen", "from", "buttery", "to", "kitchen", "kind", "PASSAGE", "state",
							"OPEN"),
					Map.of("key", "kitchen-servants", "from", "kitchen", "to", "servants-hall", "kind", "DOOR", "state",
							"CLOSED"),
					Map.of("key", "garden-gate", "from", "forecourt", "to", "garden", "kind", "GATE", "state",
							"LOCKED"),
					Map.of("key", "dining-garden", "from", "dining-room", "to", "garden", "kind", "DOOR", "state",
							"CLOSED"),
					Map.of("key", "buttery-garden", "from", "buttery", "to", "garden", "kind", "DOOR", "state",
							"CLOSED"),
					Map.of("key", "garden-coach", "from", "garden", "to", "coach-house", "kind", "DOUBLE_DOOR", "state",
							"OPEN"),

					// Vertical stairs
					Map.of("key", "grand-stair", "from", "great-hall", "to", "gallery", "kind", "STAIRS", "corner",
							"NE"),
					Map.of("key", "cellar-stair", "from", "kitchen", "to", "wine-cellar", "kind", "STAIRS", "corner",
							"NE"),

					// Upper floor doors
					Map.of("key", "gal-master", "from", "gallery", "to", "master-suite", "kind", "DOOR", "state",
							"LOCKED"),
					Map.of("key", "gal-south", "from", "gallery", "to", "guest-south", "kind", "DOOR", "state",
							"CLOSED"),
					Map.of("key", "south-solar", "from", "guest-south", "to", "solar", "kind", "DOOR", "state",
							"CLOSED")));

			ToolResponse beginResp = tools.mapPreparation("BEGIN", campaign, op(),
					Map.of("kind", "SCENE", "proposal", proposal));
			String beginJson = extractText(beginResp);
			Files.writeString(outDir.resolve("turn1-begin.json"), beginJson, StandardCharsets.UTF_8);
			assertFalse(beginResp.isError(), beginJson);

			Map<String, Object> beginResult = unwrapResult(beginJson);
			assertEquals(true, beginResult.get("ready"), () -> "Turn 1 violations: " + beginResult.get("violations"));
			assertNull(beginResult.get("architectural_notes"),
					() -> "Turn 1 unexpected lint notes: " + beginResult.get("architectural_notes"));
			String prepRef = beginResult.get("preparation").toString();

			// Render Turn 1 draft across all 3 levels
			saveRender(
					tools.render(campaign, prepRef, Optional.of("GM"), Optional.of(0),
							Optional.of(Map.of("max_pixels", 1120)), Optional.of(true)),
					outDir.resolve("turn1-ground.png"));
			saveRender(
					tools.render(campaign, prepRef, Optional.of("GM"), Optional.of(1),
							Optional.of(Map.of("max_pixels", 1120)), Optional.of(true)),
					outDir.resolve("turn1-upper.png"));
			saveRender(
					tools.render(campaign, prepRef, Optional.of("GM"), Optional.of(-1),
							Optional.of(Map.of("max_pixels", 960, "crop_to_level", true)), Optional.of(true)),
					outDir.resolve("turn1-cellar.png"));

			// =========================================================================
			// TURN 2: REVISE #1 — Furnish West Parlor & State Dining Room, expand East
			// Upper Conservatory/Guest Wing, and landscape Garden & Forecourt!
			// =========================================================================
			var turn2Changes = new LinkedHashMap<String, Object>();
			turn2Changes.put("room_count", 17);
			turn2Changes.put("rooms",
					List.of(Map.of("key", "parlor", "furnish", "PARLOR"),
							Map.of("key", "dining-room", "furnish", "DINING_ROOM"),
							Map.of("key", "guest-east", "name", "East Guest Suite", "level", 1, "rect_ft",
									List.of(45, 15, 15, 35), "furnish", "INN_BEDROOM_DOUBLE")));
			turn2Changes.put("connections", List.of(Map.of("key", "gal-east", "from", "gallery", "to", "guest-east",
					"kind", "DOOR", "state", "CLOSED")));
			turn2Changes.put("objects", List.of(
					Map.of("key", "garden-fountain", "prop", "fountain", "name", "Raven Stone Fountain", "room",
							"garden", "anchor", "CENTER", "width_ft", 6.0, "height_ft", 6.0),
					Map.of("key", "garden-statue", "prop", "statue", "name", "Founder's Statue", "room", "garden",
							"corner", "SE", "inset_ft", 1.5),
					Map.of("key", "forecourt-coach", "prop", "wagon", "name", "Lord Vane's Brougham", "room",
							"forecourt", "position_ft", List.of(52.0, 7.5), "width_ft", 9.0, "height_ft", 5.0,
							"variant", "COVERED", "finish", "MAHOGANY"),
					Map.of("key", "hall-dais", "prop", "stage", "name", "Harpsichord Dais", "room", "great-hall",
							"corner", "SE", "width_ft", 6.0, "height_ft", 4.5, "finish", "MAHOGANY")));
			turn2Changes.put("decor",
					List.of(Map.of("key", "garden-hedge-1", "prop", "bush", "room", "garden", "wall", "EAST", "along",
							0.25, "inset_ft", 1.0),
							Map.of("key", "garden-hedge-2", "prop", "bush", "room", "garden", "wall", "EAST", "along",
									0.75, "inset_ft", 1.0),
							Map.of("key", "hall-banner-1", "prop", "banner", "room", "great-hall", "wall", "WEST",
									"along", 0.18, "tint", "CRIMSON"),
							Map.of("key", "hall-banner-2", "prop", "banner", "room", "great-hall", "wall", "WEST",
									"along", 0.82, "tint", "CRIMSON")));

			ToolResponse rev1Resp = tools.mapPreparation("REVISE", campaign, op(),
					Map.of("preparation", prepRef, "expected_revision", 0, "changes", turn2Changes));
			String rev1Json = extractText(rev1Resp);
			Files.writeString(outDir.resolve("turn2-revise.json"), rev1Json, StandardCharsets.UTF_8);
			assertFalse(rev1Resp.isError(), rev1Json);

			Map<String, Object> rev1Result = unwrapResult(rev1Json);
			assertEquals(true, rev1Result.get("ready"), () -> "Turn 2 violations: " + rev1Result.get("violations"));
			assertNull(rev1Result.get("architectural_notes"),
					() -> "Turn 2 unexpected lint notes: " + rev1Result.get("architectural_notes"));

			saveRender(
					tools.render(campaign, prepRef, Optional.of("GM"), Optional.of(0),
							Optional.of(Map.of("max_pixels", 1120)), Optional.of(true)),
					outDir.resolve("turn2-ground.png"));
			saveRender(
					tools.render(campaign, prepRef, Optional.of("GM"), Optional.of(1),
							Optional.of(Map.of("max_pixels", 1120)), Optional.of(true)),
					outDir.resolve("turn2-upper.png"));

			// =========================================================================
			// TURN 3: REVISE #2 — Add Secret Vault behind Lord Vane's Solar bookcase,
			// author evening mood lights, VALIDATE -> PUBLISH -> PLACE_ACTORS -> Render GM & PLAYER!
			// =========================================================================
			var turn3Changes = new LinkedHashMap<String, Object>();
			turn3Changes.put("room_count", 18);
			turn3Changes.put("rooms", List.of(Map.of("key", "hidden-vault", "name", "Lord Vane's Secret Vault", "level",
					1, "rect_ft", List.of(0, 35, 15, 15), "material", "GRANITE", "illumination", "DARK")));
			turn3Changes.put("connections",
					List.of(Map.of("key", "secret-bookcase", "from", "solar", "to", "hidden-vault", "kind", "DOOR",
							"secret", true, "along", 1.0, "challenges", Map.of("discover", Map.of("kind", "SKILL_CHECK",
									"skill", "Investigation", "ability", "INT", "difficulty", 18)))));
			// Edit kit-generated 'solar-books-2' to move to WEST wall so [10..15, 35] secret door has clear swing,
			// and populate the secret vault!
			turn3Changes.put("objects",
					List.of(Map.of("key", "solar-books-2", "room", "solar", "prop", "bookshelf", "wall", "WEST",
							"along", 0.72, "variant", "SCROLLS", "finish", "WALNUT"),
							Map.of("key", "vault-strongbox", "room", "hidden-vault", "prop", "chest", "name",
									"Ravenshollow Iron Strongbox", "corner", "NW", "variant", "STRONGBOX", "state",
									"LOCKED", "challenges",
									Map.of("pick_lock",
											Map.of("kind", "SKILL_CHECK", "skill", "Sleight of Hand", "ability", "DEX",
													"tool", "Thieves' Tools", "difficulty", 20))),
							Map.of("key", "vault-lectern", "room", "hidden-vault", "prop", "altar", "name",
									"Obsidian Lectern", "anchor", "CENTER", "width_ft", 3.5, "height_ft", 2.2,
									"variant", "ARCANE", "finish", "OBSIDIAN"),
							Map.of("key", "vault-scroll-rack", "room", "hidden-vault", "prop", "bookshelf", "wall",
									"NORTH", "along", 0.55, "variant", "SCROLLS", "finish", "EBONY")));
			turn3Changes.put("lights", List.of(
					// Level 0 evening hearth & chandelier glow + moonlight in forecourt/garden
					Map.of("key", "light-vestibule", "room", "vestibule", "anchor", "CENTER", "preset", "CANDLE",
							"radius_ft", 18, "intensity", 0.75),
					Map.of("key", "light-hall-hearth", "relative_to", "great-hall-hearth", "side", "FRONT", "gap_ft",
							1.5, "preset", "FIREPLACE", "radius_ft", 22, "intensity", 0.85),
					Map.of("key", "light-hall-chandelier", "room", "great-hall", "anchor", "CENTER", "preset", "CANDLE",
							"radius_ft", 20, "intensity", 0.70),
					Map.of("key", "light-parlor-hearth", "relative_to", "parlor-hearth", "side", "FRONT", "gap_ft", 1.5,
							"preset", "FIREPLACE", "radius_ft", 16, "intensity", 0.80),
					Map.of("key", "light-dining", "room", "dining-room", "anchor", "CENTER", "preset", "CANDLE",
							"radius_ft", 18, "intensity", 0.75),
					Map.of("key", "light-kitchen", "relative_to", "kitchen-cooking-hearth", "side", "FRONT", "gap_ft",
							1.5, "preset", "FIREPLACE", "radius_ft", 18, "intensity", 0.80),
					Map.of("key", "light-garden-moon", "room", "garden", "anchor", "CENTER", "preset", "MOONLIGHT",
							"radius_ft", 25, "intensity", 0.55),
					// Level 1 warm gallery, solar & master bedchamber lights
					Map.of("key", "light-gallery", "room", "gallery", "anchor", "CENTER", "preset", "CANDLE",
							"radius_ft", 18, "intensity", 0.70),
					Map.of("key", "light-master-hearth", "relative_to", "master-suite-hearth", "side", "FRONT",
							"gap_ft", 1.5, "preset", "FIREPLACE", "radius_ft", 18, "intensity", 0.80),
					Map.of("key", "light-solar", "room", "solar", "anchor", "CENTER", "preset", "CANDLE", "radius_ft",
							14, "intensity", 0.75)));

			ToolResponse rev2Resp = tools.mapPreparation("REVISE", campaign, op(),
					Map.of("preparation", prepRef, "expected_revision", 1, "changes", turn3Changes));
			String rev2Json = extractText(rev2Resp);
			Files.writeString(outDir.resolve("turn3-revise.json"), rev2Json, StandardCharsets.UTF_8);
			assertFalse(rev2Resp.isError(), rev2Json);

			ToolResponse valResp = tools.mapPreparation("VALIDATE", campaign, op(), Map.of("preparation", prepRef));
			Map<String, Object> valResult = unwrapResult(extractText(valResp));
			assertEquals(true, valResult.get("ready"), () -> "Turn 3 violations: " + valResult.get("violations"));
			assertNull(valResult.get("architectural_notes"),
					() -> "Turn 3 unexpected lint notes: " + valResult.get("architectural_notes"));

			// Publish to live tactical map!
			ToolResponse pubResp = tools.mapPreparation("PUBLISH", campaign, op(),
					Map.of("preparation", prepRef, "expected_revision", 2));
			String pubJson = extractText(pubResp);
			Files.writeString(outDir.resolve("turn3-publish.json"), pubJson, StandardCharsets.UTF_8);
			assertFalse(pubResp.isError(), pubJson);
			Map<String, Object> pubResult = unwrapResult(pubJson);
			String mapRef = pubResult.get("map_ref").toString();

			// Place Richard Greystone (character:1) & companion Lady Evelyne in Vestibule & Forecourt!
			String investigatorA = "character:1";
			String investigatorB = recruitCompanion(engine, campaign, "Lady Evelyne");

			ToolResponse placeResp = tools.mapPlay("PLACE_ACTORS", campaign, op(),
					Map.of("map", mapRef, "placements",
							List.of(Map.of("character", investigatorA, "x_ft", 25, "y_ft", 15, "level", 0),
									Map.of("character", investigatorB, "x_ft", 25, "y_ft", 5, "level", 0))));
			assertFalse(placeResp.isError(), () -> extractText(placeResp));

			// Butler opens the double front doors to admit the guests, then party observes!
			ToolResponse openDoorsResp = tools.mapPlay("UPDATE_OBJECT", campaign, op(),
					Map.of("map", mapRef, "key", "front-doors", "changes", Map.of("state", "OPEN"), "reason",
							"Butler admits the investigators into Ravenshollow Manor"));
			assertFalse(openDoorsResp.isError(), () -> extractText(openDoorsResp));

			ToolResponse obsResp = tools.mapPlay("OBSERVE", campaign, op(), Map.of("map", mapRef));
			assertFalse(obsResp.isError(), () -> extractText(obsResp));

			// Render published GM plates across all 3 levels + PLAYER Fog-of-War plates!
			saveRender(
					tools.render(campaign, mapRef, Optional.of("GM"), Optional.of(0),
							Optional.of(Map.of("max_pixels", 1120)), Optional.of(true)),
					outDir.resolve("turn3-gm-ground.png"));
			saveRender(
					tools.render(campaign, mapRef, Optional.of("GM"), Optional.of(1),
							Optional.of(Map.of("max_pixels", 1120)), Optional.of(true)),
					outDir.resolve("turn3-gm-upper.png"));
			saveRender(
					tools.render(campaign, mapRef, Optional.of("GM"), Optional.of(-1),
							Optional.of(Map.of("max_pixels", 960, "crop_to_level", true)), Optional.of(true)),
					outDir.resolve("turn3-gm-cellar.png"));
			saveRender(
					tools.render(campaign, mapRef, Optional.of("PLAYER"), Optional.of(0),
							Optional.of(Map.of("max_pixels", 1120)), Optional.of(true)),
					outDir.resolve("turn3-player-ground.png"));

			// Also verify PLAYER CONTEXT strictly conceals the undiscovered upper secret vault!
			ToolResponse playerCtxResp = tools.mapPlay("CONTEXT", campaign, op(),
					Map.of("map", mapRef, "audience", "PLAYER", "detail", "FULL"));
			String playerCtxJson = extractText(playerCtxResp);
			assertFalse(playerCtxJson.contains("hidden-vault"),
					"Secret vault must remain hidden from PLAYER before discovery!");
			assertFalse(playerCtxJson.contains("Ravenshollow Iron Strongbox"),
					"Vault strongbox must remain hidden from PLAYER before discovery!");
		}
	}

	private static String recruitCompanion(Engine engine, String campaign, String name) {
		Map<String, Object> mat = engine.runtime().materialize(op(), campaign, "Spy", name,
				"Aristocratic informant familiar with Ravenshollow society", "Observant and composed", "NEUTRAL_GOOD",
				"location:1", false);
		String ref = mat.get("character").toString();
		engine.party().updateMembership(op(), campaign, ref, "JOIN",
				"Accompanying investigation of Ravenshollow Manor");
		return ref;
	}

	private static Map<String, Object> unwrapResult(String mcpJson) {
		Map<String, Object> outer = Json.readMap(mcpJson);
		return outer.containsKey("result") ? SceneService.map(outer.get("result")) : outer;
	}

	private static String extractText(ToolResponse resp) {
		return resp.content().stream().filter(TextContent.class::isInstance).map(c -> ((TextContent) c).text())
				.findFirst().orElse("");
	}

	private static void saveRender(ToolResponse resp, Path pngOut) throws Exception {
		assertFalse(resp.isError(), () -> "Render failed: " + extractText(resp));
		ImageContent img = resp.content().stream().filter(ImageContent.class::isInstance).map(ImageContent.class::cast)
				.findFirst().orElseThrow();
		Files.write(pngOut, Base64.getDecoder().decode(img.data()));
	}
}
