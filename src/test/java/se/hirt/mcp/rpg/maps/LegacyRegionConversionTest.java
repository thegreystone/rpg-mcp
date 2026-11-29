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
import se.hirt.mcp.rpg.protocol.Json;
import se.hirt.mcp.rpg.protocol.Ref;
import se.hirt.mcp.rpg.protocol.RpgException;
import se.hirt.mcp.rpg.session.GameTime;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static se.hirt.mcp.rpg.TestCampaigns.*;

/**
 * Step 1.6 tests: retirement of 0.3.0 {@code REGION} authoring/import entry points, idempotent
 * legacy conversion (published {@code map_scene} -> {@code LIVE} sheet and unpublished
 * {@code map_preparation} -> {@code DRAFT} sheet, skipping {@code DRAFT_APPROXIMATION} spokes,
 * origin-shifting, preserving lat/lon/climate, zero clock/position side effects), bootstrap resume,
 * and {@code adventure.world_map} in campaign setup.
 */
class LegacyRegionConversionTest {

	@Test
	void retiredRegionEntryPointsRefuseAndPointToWorldMap() throws Exception {
		try (Engine engine = engine(tempDb("region-retired"))) {
			String campaign = committedCampaign(engine);
			engine.sessions().bootstrap(op(), campaign, null);
			long cid = Ref.id(campaign, Ref.CAMPAIGN);

			// 1. BEGIN(REGION) refused pointing to world_map
			RpgException beginEx = assertThrows(RpgException.class,
					() -> engine.maps().begin(op(), campaign, "REGION", map("name", "Old Region")));
			assertTrue(beginEx.toErrorMap().toString().contains("world_map"), beginEx.toErrorMap().toString());

			// Seed a legacy unpublished REGION preparation directly in DB to test REVISE/VALIDATE/PUBLISH refusal
			long prepId = engine.db().mutate(Database.Mutation.of("seed_legacy_prep", cid, op(), "GM", Map.of()),
					tx -> Map.of("id", tx.insert("map_preparation",
							map("campaign_id", cid, "kind", "REGION", "stage", "REGION", "status", "DRAFT", "name",
									"Old Draft", "payload_json", Json.write(map("kind", "REGION", "name", "Old Draft")),
									"source_revisions_json", "{}"))))
					.get("id") instanceof Number n ? n.longValue() : -1L;
			String prepRef = Ref.of(Ref.PREPARATION, prepId);

			// BEGIN now mentions from_legacy for the existing draft
			RpgException beginWithDraft = assertThrows(RpgException.class,
					() -> engine.maps().begin(op(), campaign, "REGION", map("name", "Another Region")));
			assertTrue(beginWithDraft.toErrorMap().toString().contains(prepRef));

			// REVISE, VALIDATE and PUBLISH refuse REGION drafts pointing to from_legacy
			assertTrue(assertThrows(RpgException.class,
					() -> engine.maps().revise(op(), campaign, prepRef, null, map("name", "X"))).toErrorMap().toString()
					.contains("from_legacy"));
			assertTrue(assertThrows(RpgException.class, () -> engine.maps().validate(campaign, prepRef)).toErrorMap()
					.toString().contains("from_legacy"));
			assertTrue(assertThrows(RpgException.class, () -> engine.maps().publish(op(), campaign, prepRef, null))
					.toErrorMap().toString().contains("from_legacy"));

			// Export of a legacy REGION map still works, while IMPORT_BUNDLE refuses REGION bundles
			String regionRef = (String) engine.world()
					.materialize(op(), campaign, null, map("name", "Legacy Shire", "kind", "REGION"), "GM").get("ref");
			String townRef = (String) engine.world().materialize(op(), campaign, null,
					map("name", "Oldtown", "kind", "SETTLEMENT", "parent", regionRef), "GM").get("ref");
			Map<String, Object> legacyPub = engine.db().mutate(
					Database.Mutation.of("seed_legacy_scene", cid, op(), "GM", Map.of()),
					tx -> engine.maps().publishRegionInTx(tx, cid,
							map("name", "Legacy Shire", "location_ref", regionRef, "geometry",
									map("bounds_ft", List.of(0, 0, 52800, 52800)), "rooms",
									List.of(map("key", "oldtown", "name", "Oldtown", "location_ref", townRef,
											"point_ft", List.of(10560, 15840))))));
			String mapRef = (String) legacyPub.get("map_ref");

			var bundles = new MapBundleService(engine.db(), engine.maps(), engine.mapAssets(),
					engine.db().file().toAbsolutePath().getParent());
			Map<String, Object> exported = bundles.exportMap(campaign, mapRef);
			Path bundlePath = Path.of(String.valueOf(exported.get("path")));
			assertTrue(bundlePath.toFile().exists(), "Exporting a legacy REGION bundle must still work");

			RpgException importEx = assertThrows(RpgException.class,
					() -> bundles.importBundle(op(), campaign, bundlePath, Map.of()));
			assertTrue(importEx.toErrorMap().toString().contains("world_map"), importEx.toErrorMap().toString());
		}
	}

	@Test
	void legacyPublishedRegionAndDraftConvertIdempotentlyWithoutTouchingClockOrPosition() throws Exception {
		try (Engine engine = engine(tempDb("legacy-convert"))) {
			String campaign = committedCampaign(engine);
			long cid = Ref.id(campaign, Ref.CAMPAIGN);

			String regionRef = (String) engine.world()
					.materialize(op(), campaign, null, map("name", "Old Realm", "kind", "REGION"), "GM").get("ref");
			String homeRef = (String) engine.world().materialize(op(), campaign, null,
					map("name", "Homehaven", "kind", "SETTLEMENT", "parent", regionRef), "GM").get("ref");
			String portRef = (String) engine.world().materialize(op(), campaign, null,
					map("name", "Saltport", "kind", "SETTLEMENT", "parent", regionRef, "connections",
							List.of(map("to", homeRef, "kind", "ROAD", "distance_miles", 4, "travel_minutes", 80))),
					"GM").get("ref");
			String approxRef = (String) engine.world().materialize(op(), campaign, null,
					map("name", "Rumored Keep", "kind", "SITE", "parent", regionRef), "GM").get("ref");
			long connId = engine.db().read(tx -> tx
					.queryOne("SELECT id FROM location_connection WHERE campaign_id = ? ORDER BY id DESC LIMIT 1", cid)
					.orElseThrow().id());

			// Seed a published legacy REGION scene with real features + one DRAFT_APPROXIMATION spoke
			Map<String, Object> pubProposal = map("name", "Old Realm", "location_ref", regionRef, "geometry",
					map("bounds_ft", List.of(0, 0, 52800, 52800)), "atlas",
					map("origin_latitude", 45.2, "origin_longitude", 5.5, "world_radius_m", 6371000), "climate",
					map("band", "TEMPERATE"), "rooms",
					List.of(map("key", "homehaven", "name", "Homehaven", "location_ref", homeRef, "point_ft",
							List.of(10560, 10560)),
							map("key", "saltport", "name", "Saltport", "location_ref", portRef, "point_ft",
									List.of(31680, 10560))),
					"connections",
					List.of(map("key", "main-road", "from", "homehaven", "to", "saltport", "connection_ref",
							"connection:" + connId)),
					"features",
					List.of(map("key", "main-road", "kind", "ROAD", "name", "King's Track", "graph_ref", "main-road",
							"path_ft", List.of(List.of(10560, 10560), List.of(31680, 10560))),
							map("key", "old-wood", "kind", "FOREST", "name", "Old Wood", "polygon_ft",
									List.of(List.of(15840, 15840), List.of(26400, 15840), List.of(26400, 26400),
											List.of(15840, 26400))),
							map("key", "existing-99", "kind", "SITE", "name", "Rumored Keep", "point_ft",
									List.of(40000, 40000), "approximate", true, "coordinate_precision",
									"DRAFT_APPROXIMATION")));
			Map<String, Object> pubResult = engine.db().mutate(
					Database.Mutation.of("seed_pub_region", cid, op(), "GM", Map.of()),
					tx -> engine.maps().publishRegionInTx(tx, cid, pubProposal));
			String legacyMapRef = (String) pubResult.get("map_ref");

			// Also seed an unpublished REGION draft preparation
			long draftPrepId = engine.db().mutate(Database.Mutation.of("seed_draft_region", cid, op(), "GM", Map.of()),
					tx -> Map.of("id", tx.insert("map_preparation", map("campaign_id", cid, "kind", "REGION", "stage",
							"REGION", "status", "DRAFT", "location_id", Ref.id(regionRef, Ref.LOCATION), "name",
							"Draft Borderland", "payload_json",
							Json.write(map("kind", "REGION", "name", "Draft Borderland", "geometry",
									map("bounds_ft", List.of(0, 0, 52800, 52800)), "rooms",
									List.of(map("key", "outpost", "name", "Outpost", "point_ft", List.of(5280, 5280)),
											map("key", "existing-77", "name", "Fake Spoke", "point_ft",
													List.of(20000, 20000), "coordinate_precision",
													"DRAFT_APPROXIMATION")))),
							"source_revisions_json", "{}"))))
					.get("id") instanceof Number n ? n.longValue() : -1L;
			String draftPrepRef = Ref.of(Ref.PREPARATION, draftPrepId);

			long clockBefore = engine.db().read(tx -> GameTime.currentSeq(tx, cid));
			Long locBefore = engine.db().read(tx -> tx.get("campaign", cid).lng("current_location_id"));

			// Bootstrap resume converts both idempotently on first run
			Map<String, Object> boot = engine.sessions().bootstrap(op(), campaign, null);
			@SuppressWarnings("unchecked")
			Map<String, Object> wmBoot = (Map<String, Object>) boot.get("world_maps");
			assertEquals("AVAILABLE", wmBoot.get("status"));
			assertEquals(Boolean.TRUE, wmBoot.get("converted_from_legacy"));
			@SuppressWarnings("unchecked")
			List<Map<String, Object>> sheets = (List<Map<String, Object>>) wmBoot.get("sheets");
			assertEquals(2, sheets.size(),
					"Expected 1 LIVE sheet from map_scene and 1 DRAFT sheet from map_preparation");
			assertEquals("LIVE", sheets.get(0).get("status"));
			assertEquals("DRAFT", sheets.get(1).get("status"));

			// Clock and party position completely untouched
			long clockAfter = engine.db().read(tx -> GameTime.currentSeq(tx, cid));
			assertEquals(clockBefore, clockAfter);
			assertEquals(locBefore, engine.db().read(tx -> tx.get("campaign", cid).lng("current_location_id")));

			// Verify origin shift, STRAIGHT ASSUMED elements, preserved lat/lon/climate, skipped DRAFT_APPROXIMATION
			String liveSheetRef = (String) sheets.get(0).get("sheet");
			Map<String, Object> got = engine.worldMaps().get(campaign, map("sheet", liveSheetRef));
			String gotJson = Json.write(got);
			assertTrue(gotJson.contains("Homehaven"));
			assertTrue(gotJson.contains("Old Wood"));
			assertTrue(gotJson.contains("STRAIGHT"));
			assertFalse(gotJson.contains("Rumored Keep"),
					"DRAFT_APPROXIMATION spoke must be skipped during conversion");

			// Latitude/longitude/climate copied onto world_sheet
			long liveSheetId = Ref.id(liveSheetRef, Ref.SHEET);
			engine.db().read(tx -> {
				var row = tx.get("world_sheet", liveSheetId);
				assertEquals(45.2, ((Number) row.get("origin_latitude")).doubleValue(), 1e-6);
				assertEquals(5.5, ((Number) row.get("origin_longitude")).doubleValue(), 1e-6);
				assertEquals("TEMPERATE", row.map("climate_json").get("band"));
				return null;
			});

			// Explicit from_legacy is idempotent (returns already_converted: true without creating duplicates)
			WorldMapService wm = engine.worldMaps();
			Map<String, Object> repeat1 = wm.sheet(op(), campaign, map("from_legacy", legacyMapRef));
			assertEquals(Boolean.TRUE, repeat1.get("already_converted"));
			assertEquals(liveSheetRef, repeat1.get("sheet"));

			Map<String, Object> repeat2 = wm.sheet(op(), campaign, map("from_legacy", draftPrepRef));
			assertEquals(Boolean.TRUE, repeat2.get("already_converted"));
			assertEquals(sheets.get(1).get("sheet"), repeat2.get("sheet"));

			// Unplaced DRAFT_APPROXIMATION location surfaces in FACTS as a gap!
			Map<String, Object> facts = wm.facts(campaign, map("location", regionRef));
			assertTrue(Json.write(facts).contains("Rumored Keep"),
					"Skipped DRAFT_APPROXIMATION location should surface in FACTS gaps");
		}
	}

	@Test
	void adventureWorldMapAcceptsNewDeclarativeFormAndRejects030RegionForm() throws Exception {
		// 1. New {sheet, elements} form commits cleanly during campaign_setup
		try (Engine engine = engine(tempDb("setup-new-world-map"))) {
			String campaign = prepareSetupWithWorldMap(engine,
					map("sheet", map("scale", "COUNTRY", "unit", "MILE", "extent",
							map("west", -20, "east", 20, "south", -15, "north", 15), "title", "Harborwatch Coast"),
							"elements", List.of(map("key", "harborwatch", "kind", "TOWN", "name", "Harborwatch", "at",
									List.of(0, 0), "origin", "ESTABLISHED"))));
			Map<String, Object> committed = engine.campaigns().commitSetup(op(), campaign, null);
			@SuppressWarnings("unchecked")
			Map<String, Object> init = (Map<String, Object>) committed.get("initial_narrative_state");
			@SuppressWarnings("unchecked")
			Map<String, Object> wmInit = (Map<String, Object>) init.get("world_map");
			assertNotNull(wmInit.get("sheet"), "Setup commit should create vector world_sheet: " + wmInit);
			assertEquals("LIVE", wmInit.get("status"));
			assertEquals(1, ((Number) wmInit.get("elements_added")).intValue());
		}

		// 2. Legacy 0.3.0 region payload in adventure.world_map is rejected clearly
		try (Engine engine = engine(tempDb("setup-legacy-world-map"))) {
			String campaign = prepareSetupWithWorldMap(engine,
					map("name", "Old Region", "geometry", map("bounds_ft", List.of(0, 0, 52800, 52800)), "rooms",
							List.of(map("key", "oldkeep", "name", "Oldkeep", "opening", true, "point_ft",
									List.of(5280, 5280)))));
			RpgException ex = assertThrows(RpgException.class,
					() -> engine.campaigns().commitSetup(op(), campaign, null));
			assertTrue(ex.toErrorMap().toString().contains("sheet"),
					"Legacy adventure.world_map rejection must name the {sheet, elements} form: " + ex.toErrorMap());
		}
	}

	private static String prepareSetupWithWorldMap(Engine engine, Map<String, Object> worldMap) {
		String campaign = (String) engine.campaigns().create(op(), null, "srd5e").get("campaign");
		engine.campaigns().updateSetup(op(), campaign, null, map("player_age", 30, "content_profile", "PEGI_16"));
		engine.campaigns().updateSetup(op(), campaign, null,
				map("experience",
						map("authorship", "GUIDED_SURPRISE", "fantasy_style", "HIGH_FANTASY", "themes",
								List.of("EXPLORATION"), "excluded_themes", "NONE"),
						"rules", map("ability_generation", "STANDARD_ARRAY", "progression", "MILESTONE",
								"gm_override_policy", "EXPLICIT_AUDITED", "hp_progression", "AVERAGE"),
						"continuation", "CHECKPOINT"));
		String pc = (String) engine.characters().createDraft(op(), campaign,
				map("species", "Human", "class", "Sorcerer", "presentation", "female"), true).get("character");
		engine.characters().generateAbilityScores(op(), campaign, pc, null);
		engine.characters().updateDraft(op(), campaign, pc, null, map("name", "Sera", "ability_scores",
				map("CHA", 15, "CON", 14, "DEX", 13, "INT", 12, "WIS", 10, "STR", 8), "background", "Sage",
				"background_ability_scores", map("CON", 2, "INT", 1), "skills", List.of("Deception", "Persuasion"),
				"species_skill", "Insight", "origin_feat",
				map("feat", "Skilled", "proficiencies", List.of("Athletics", "Perception", "Stealth")), "feat_choices",
				map("feat", "Magic Initiate", "ability", "INT", "cantrips", List.of("Light", "Mage Hand"), "spell",
						"Detect Magic"),
				"personality", "Steady.", "backstory", "Veteran scout.", "appearance", "Cloaked.", "alignment",
				"Neutral Good"));
		engine.characters().commitDraft(op(), campaign, pc, null);
		engine.campaigns().updateSetup(op(), campaign, null, map("party",
				map("desired_roles", List.of("SCOUT"), "relationship_seeds", List.of("FRIENDSHIP"),
						"reveal_relationship_targets", false, "companion_agency", "HIGH"),
				"adventure",
				map("premise", "A coastal borderland.", "background_truth", "An ancient ward weakens.",
						"opening_location",
						map("name", "Harborwatch", "kind", "SETTLEMENT", "description", "A quiet harbor town."),
						"immediate_goal", "Inspect the beacon.", "start_time", "Day 1, 08:00", "world_map", worldMap)));
		return campaign;
	}
}
