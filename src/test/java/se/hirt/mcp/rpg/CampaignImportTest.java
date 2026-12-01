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
package se.hirt.mcp.rpg;

import io.quarkiverse.mcp.server.TextContent;
import io.quarkiverse.mcp.server.ToolResponse;
import org.junit.jupiter.api.Test;
import se.hirt.mcp.rpg.dice.ScriptedRollService;
import se.hirt.mcp.rpg.protocol.Json;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static se.hirt.mcp.rpg.TestCampaigns.*;

/**
 * End-to-end tests for cross-campaign character, party, and world import during setup, including
 * level/gear/custom-item preservation, world history carry-over with a new epic adventure loop,
 * estate recurring cash flows, solved-chapter lore retirement, companion/relationship intimacy goal
 * evolution, PEGI content filtering, and checkpoint rewind safety.
 */
class CampaignImportTest {

	@SuppressWarnings("unchecked")
	private static Map<String, Object> m(Object o) {
		return (Map<String, Object>) o;
	}

	@SuppressWarnings("unchecked")
	private static List<Map<String, Object>> listOfMaps(Object o) {
		return (List<Map<String, Object>>) o;
	}

	@SuppressWarnings("unchecked")
	private static String mapped(Map<String, Object> importResult, String type, String srcRef) {
		Map<String, Object> refMap = (Map<String, Object>) importResult.get("ref_map");
		Map<String, Object> byType = (Map<String, Object>) refMap.get(type);
		return byType == null ? null : (String) byType.get(srcRef);
	}

	@SuppressWarnings("unchecked")
	private static Map<String, Object> ok(ToolResponse response) {
		assertFalse(response.isError(), () -> ((TextContent) response.firstContent()).text());
		return (Map<String, Object>) Json.readMap(((TextContent) response.firstContent()).text()).get("result");
	}

	@SuppressWarnings("unchecked")
	private static Map<String, Object> err(ToolResponse response) {
		assertTrue(response.isError(), "Expected error response");
		return (Map<String, Object>) Json.readMap(((TextContent) response.firstContent()).text()).get("error");
	}

	@Test
	void importSingleCharacterPreservesLevelsSpellsCustomItemsMoneyAndBiographyWants() throws Exception {
		try (Engine engine = engine(tempDb("import-single-char"))) {
			ScriptedRollService dice = (ScriptedRollService) engine.roller();
			RpgTools rpg = new RpgTools();
			rpg.engine = engine;

			// 1. Build a source campaign and advance Richard Greystone to level 2 with custom loot & biography wants.
			String sourceCampaign = committedCampaign(engine);
			ok(rpg.session("BOOTSTRAP", sourceCampaign, op(), null));
			String sourcePc = "character:1";

			ok(rpg.character("AWARD_XP", sourceCampaign, op(),
					map("amount", 350, "reason", "Sealed the lesser rift", "source", "QUEST")));
			dice.queue(5);
			Map<String, Object> begun = ok(rpg.levelUp("BEGIN", sourceCampaign, op(), map("character", sourcePc)));
			String luTx = (String) m(begun.get("transaction")).get("ref");
			ok(rpg.levelUp("UPDATE", sourceCampaign, op(), map("transaction", luTx, "choices",
					map("metamagic", List.of("Empowered Spell", "Quickened Spell")))));
			ok(rpg.levelUp("COMMIT", sourceCampaign, op(), map("transaction", luTx)));

			Map<String, Object> defined = ok(rpg.rules("DEFINE", sourceCampaign, op(),
					map("name", "Signet of the Broken Ward", "kind", "ITEM", "item_type", "GEAR", "cost",
							Map.of("gp", 75), "description", "Warm silver ring etched with a broken sigil.")));
			String customItemRef = (String) defined.get("content");
			ok(rpg.inventory("GRANT_LOOT", sourceCampaign, op(),
					map("to", sourcePc, "items", List.of(map("item", customItemRef, "quantity", 1)), "money",
							Map.of("gp", 45), "source", "QUEST", "reason", "Recovered family heirloom")));

			String npc = (String) ok(
					rpg.character("MATERIALIZE", sourceCampaign, op(), map("source", "Guard", "name", "Captain Vane")))
					.get("character");
			ok(rpg.character("UPDATE", sourceCampaign, op(),
					map("character", sourcePc, "changes",
							map("biography",
									map("timeline", List.of(map("note", "Spoke with " + npc + " at the river gate.")),
											"wants",
											List.of(map("note", "Uncover who shattered the eastern ward")))))));

			Map<String, Object> srcSheet = ok(
					rpg.character("SHEET", sourceCampaign, null, map("character", sourcePc, "detail", "FULL")));
			int expectedMaxHp = ((Number) m(srcSheet.get("hp")).get("max")).intValue();
			int expectedMoneyCp = ((Number) m(srcSheet.get("money")).get("total_cp")).intValue();

			// 2. Start a second campaign: verify SetupDecisions surfaces 'import' now that a committed campaign exists.
			String newCampaign = (String) ok(rpg.session("CREATE", null, op(), map("title", "Northern Frontier")))
					.get("campaign");
			ok(rpg.campaignSetup("UPDATE", newCampaign, op(), map("changes", map("player_age", 35))));
			Map<String, Object> afterProfile = ok(
					rpg.campaignSetup("UPDATE", newCampaign, op(), map("changes", map("content_profile", "PEGI_18"))));
			List<String> decisionIds = listOfMaps(afterProfile.get("decisions")).stream().map(d -> (String) d.get("id"))
					.toList();
			assertEquals("import", decisionIds.getFirst(),
					"Expected import decision right after content_profile: " + decisionIds);

			// 3. Inspect IMPORT_OPTIONS globally and for sourceCampaign.
			Map<String, Object> listOpts = ok(rpg.campaignSetup("IMPORT_OPTIONS", newCampaign, null, null));
			assertEquals(1, listOfMaps(listOpts.get("available_campaigns")).size());
			Map<String, Object> detailOpts = ok(
					rpg.campaignSetup("IMPORT_OPTIONS", newCampaign, null, map("source_campaign", sourceCampaign)));
			assertEquals(sourceCampaign, m(detailOpts.get("source_campaign")).get("ref"));
			assertFalse(listOfMaps(detailOpts.get("party")).isEmpty());
			assertFalse(listOfMaps(detailOpts.get("characters")).isEmpty());

			// 4. Import Richard Greystone as a single CHARACTER into the new campaign.
			Map<String, Object> imported = ok(rpg.campaignSetup("IMPORT", newCampaign, op(),
					map("source_campaign", sourceCampaign, "mode", "CHARACTER", "characters", List.of(sourcePc))));
			String newPc = (String) imported.get("player_character");
			assertNotNull(newPc);
			assertEquals(newPc, mapped(imported, "character", sourcePc));
			assertNotNull(mapped(imported, "content", customItemRef),
					"Custom item definition should be copied and remapped: " + imported);
			assertTrue(m(imported.get("ref_map")).containsKey("want"),
					"Character want identity should be copied and remapped: " + imported);

			// Setup decisions should now prompt for optional redactions, and NOT ask to draft a new PC.
			Map<String, Object> setupAfterImport = ok(rpg.campaignSetup("GET", newCampaign, null, null));
			List<String> idsAfterImport = listOfMaps(setupAfterImport.get("decisions")).stream()
					.map(d -> (String) d.get("id")).toList();
			assertTrue(idsAfterImport.contains("import.redactions"), "Expected import.redactions in " + idsAfterImport);
			assertFalse(idsAfterImport.contains("player_character"),
					"Imported PC should satisfy PC requirement without player_character decision: " + idsAfterImport);

			// Even during SETUP before COMMIT, character:SHEET shows the imported character's real inventory!
			Map<String, Object> setupSheet = ok(
					rpg.character("SHEET", newCampaign, null, map("character", newPc, "detail", "FULL")));
			assertTrue(Json.write(setupSheet.get("inventory")).contains("Signet of the Broken Ward"));
			// Un-imported NPC ref in biography timeline should have been cleanly replaced with 'Captain Vane'.
			String bioJson = Json.write(setupSheet.get("biography"));
			assertTrue(bioJson.contains("Captain Vane"), bioJson);
			assertFalse(bioJson.contains(npc), "Dangling source NPC ref should be resolved to name: " + bioJson);

			// Confirm no redactions needed, finish setup with a brand-new world, commit, and bootstrap.
			ok(rpg.campaignSetup("UPDATE", newCampaign, op(), map("changes",
					map("import", map("redactions_reviewed", true), "experience", Map.of(), "rules", Map.of(),
							"continuation", "CHECKPOINT", "party", map("authorship", "SURPRISE_ME"), "adventure",
							map("premise", "Strange aurora storms freeze the northern passes.", "background_truth",
									"An elder frost giant jarl is reforging a winter crown.", "opening_location",
									map("name", "Frostwatch Hold", "kind", "SETTLEMENT", "description",
											"Border fortress above the timberline."),
									"immediate_goal", "Present your letter to Commander Hilda at Frostwatch Hold.")))));
			ok(rpg.campaignSetup("COMMIT", newCampaign, op(), null));
			ok(rpg.session("BOOTSTRAP", newCampaign, op(), null));

			// 5. Verify level 2, HP, XP, metamagic, custom item, and gold survived commit untouched!
			Map<String, Object> finalSheet = ok(
					rpg.character("SHEET", newCampaign, null, map("character", newPc, "detail", "FULL")));
			assertEquals(2, ((Number) finalSheet.get("level")).intValue());
			assertEquals(350, ((Number) finalSheet.get("xp")).intValue());
			assertEquals(expectedMaxHp, ((Number) m(finalSheet.get("hp")).get("max")).intValue());
			assertEquals(expectedMaxHp, ((Number) m(finalSheet.get("hp")).get("current")).intValue());
			assertEquals(expectedMoneyCp, ((Number) m(finalSheet.get("money")).get("total_cp")).intValue());
			assertTrue(Json.write(finalSheet).contains("Quickened Spell"), Json.write(finalSheet));
			assertTrue(Json.write(finalSheet.get("inventory")).contains("Signet of the Broken Ward"),
					Json.write(finalSheet.get("inventory")));

			// Source campaign remains completely untouched.
			Map<String, Object> srcAfter = ok(
					rpg.character("SHEET", sourceCampaign, null, map("character", sourcePc, "detail", "PLAY")));
			assertEquals("Richard Greystone", srcAfter.get("name"));
		}
	}

	@Test
	void importCharacterSetPreservesPartyRelationshipsAndAppliesSheetAndRelationshipRedactions() throws Exception {
		try (Engine engine = engine(tempDb("import-party-redact"))) {
			RpgTools rpg = new RpgTools();
			rpg.engine = engine;

			// 1. Source campaign with PC + 2 companions and mutual relationships.
			String src = committedCampaign(engine);
			ok(rpg.session("BOOTSTRAP", src, op(), null));
			String srcPc = "character:1";

			String srcComp1 = (String) ok(rpg.character("MATERIALIZE", src, op(),
					map("source", "Knight", "name", "Seraphina Thorne", "personality", "Stern but fiercely loyal")))
					.get("character");
			String srcComp2 = (String) ok(rpg.character("MATERIALIZE", src, op(),
					map("source", "Spy", "name", "Corvus", "personality", "Dry wit and quick fingers")))
					.get("character");
			ok(rpg.character("MEMBERSHIP", src, op(), map("character", srcComp1, "change", "JOIN")));
			ok(rpg.character("MEMBERSHIP", src, op(), map("character", srcComp2, "change", "JOIN")));

			ok(rpg.character("AWARD_XP", src, op(),
					map("characters", List.of(srcPc), "amount", 950, "reason", "Act I finale", "source", "QUEST")));
			ScriptedRollService dice = (ScriptedRollService) engine.roller();
			dice.queue(4);
			String lu1 = (String) m(ok(rpg.levelUp("BEGIN", src, op(), map("character", srcPc))).get("transaction"))
					.get("ref");
			ok(rpg.levelUp("UPDATE", src, op(),
					map("transaction", lu1, "choices", map("metamagic", List.of("Subtle Spell", "Twinned Spell")))));
			ok(rpg.levelUp("COMMIT", src, op(), map("transaction", lu1)));
			dice.queue(5);
			String lu2 = (String) m(ok(rpg.levelUp("BEGIN", src, op(), map("character", srcPc))).get("transaction"))
					.get("ref");
			ok(rpg.levelUp("COMMIT", src, op(), map("transaction", lu2)));

			ok(rpg.narrative("UPDATE_RELATIONSHIP", src, op(),
					map("from", srcPc, "to", srcComp1, "dimensions", map("trust", 4, "affection", 4, "attraction", 4),
							"summary", "Fell in love during the siege of Bellhaven.", "reason", "Siege bond", "mutual",
							true)));
			ok(rpg.narrative("UPDATE_RELATIONSHIP", src, op(),
					map("from", srcPc, "to", srcComp2, "dimensions", map("trust", -2, "resentment", 4), "summary",
							"Bitter argument over the stolen ledger.", "reason", "Ledger dispute", "mutual", true)));

			// 2. Create target campaign and import all 3 characters via mode: CHARACTERS.
			String dst = (String) ok(rpg.session("CREATE", null, op(), map("title", "Across the Sea"))).get("campaign");
			ok(rpg.campaignSetup("UPDATE", dst, op(),
					map("changes", map("player_age", 30, "content_profile", "PEGI_18"))));

			Map<String, Object> imp = ok(rpg.campaignSetup("IMPORT", dst, op(),
					map("source_campaign", src, "mode", "CHARACTERS", "characters", List.of(srcPc, srcComp1, srcComp2),
							"player_character", srcPc, "party_characters", List.of(srcPc, srcComp1, srcComp2))));
			String dstPc = mapped(imp, "character", srcPc);
			String dstComp1 = mapped(imp, "character", srcComp1);
			String dstComp2 = mapped(imp, "character", srcComp2);

			// 3. Redact in the new campaign:
			//    - Reset PC from level 3 down to level 2 and set money to 25 gp
			//    - Edit PC<->Seraphina relationship so attraction hasn't happened yet (trust stays 4, attraction -> 0)
			//    - Remove the bitter PC<->Corvus grudge completely
			ok(rpg.campaignSetup("REDACT", dst, op(),
					map("reason", "Fresh chapter before the siege romance", "redactions",
							map("edit_characters", List.of(map("character", dstPc, "reset_level", 2, "money_cp", 2500,
									"backstory", "Seasoned mage sailing east with old companions.")),
									"edit_relationships",
									List.of(map("from", dstPc, "to", dstComp1, "mutual", true, "dimensions",
											map("attraction", 0), "summary", "Sworn comrades with unspoken warmth.")),
									"remove_relationships", List.of(map("a", dstPc, "b", dstComp2))))));

			// 4. Finish setup and commit.
			ok(rpg.campaignSetup("UPDATE", dst, op(),
					map("changes",
							map("experience", Map.of(), "rules", Map.of(), "continuation", "CHECKPOINT", "party",
									map("authorship", "COLLABORATIVE"), "adventure",
									map("premise", "Pirates blockaded the spice archipelago.", "background_truth",
											"The admiral secretly funds the corsair fleet.", "opening_location",
											map("name", "Port Sabre", "kind", "SETTLEMENT", "description",
													"Sun-bleached harbour of white limestone."),
											"immediate_goal", "Secure berth passage from Harbourmaster Lysa.")))));
			ok(rpg.campaignSetup("COMMIT", dst, op(), null));
			ok(rpg.session("BOOTSTRAP", dst, op(), null));

			// 5. Verify party has all 3 imported characters active at Port Sabre, PC is level 2 with 25 gp,
			//    and relationships reflect the redactions!
			Map<String, Object> party = ok(rpg.character("PARTY", dst, null, map("detail", "PLAY")));
			List<Map<String, Object>> members = listOfMaps(party.get("members"));
			assertEquals(3, members.size(), "All 3 imported characters should be active party members: " + members);

			Map<String, Object> pcSheet = ok(
					rpg.character("SHEET", dst, null, map("character", dstPc, "detail", "FULL")));
			assertEquals(2, ((Number) pcSheet.get("level")).intValue());
			assertEquals(300, ((Number) pcSheet.get("xp")).intValue(), "XP floor for level 2 should be 300");
			assertEquals(2500, ((Number) m(pcSheet.get("money")).get("total_cp")).intValue());
			assertEquals("Seasoned mage sailing east with old companions.", pcSheet.get("backstory"));

			Map<String, Object> relSeraphina = ok(
					rpg.narrative("GET_RELATIONSHIP", dst, null, map("a", dstPc, "b", dstComp1)));
			String relSeraJson = Json.write(relSeraphina);
			assertTrue(relSeraJson.contains("Sworn comrades with unspoken warmth."), relSeraJson);
			Map<String, Object> forwardDims = m(m(relSeraphina.get("a_to_b")).get("dimensions"));
			assertEquals(4, ((Number) m(forwardDims.get("trust")).get("value")).intValue());
			assertEquals(0, ((Number) m(forwardDims.get("attraction")).get("value")).intValue());

			Map<String, Object> relCorvus = ok(
					rpg.narrative("GET_RELATIONSHIP", dst, null, map("a", dstPc, "b", dstComp2)));
			assertNull(relCorvus.get("a_to_b"), "Removed relationship should be null: " + relCorvus);
			assertNull(relCorvus.get("b_to_a"), "Removed reverse relationship should be null: " + relCorvus);

			// Source campaign PC is still level 3!
			Map<String, Object> srcPcSheet = ok(
					rpg.character("SHEET", src, null, map("character", srcPc, "detail", "PLAY")));
			assertEquals(3, ((Number) srcPcSheet.get("level")).intValue());
		}
	}

	@Test
	void importWorldCopiesHistoryMapsAssetsFactionsSupersedesOldLoopSupportsRedactionsAndRunsNewEpicLoop()
			throws Exception {
		Path texFile = Files.createTempFile("hearthstone-tex-", ".png");
		BufferedImage img = new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
		img.setRGB(0, 0, 0xFF886644);
		ImageIO.write(img, "png", texFile.toFile());

		try (Engine engine = engine(tempDb("import-world-full"))) {
			RpgTools rpg = new RpgTools();
			rpg.engine = engine;
			MapTools maps = new MapTools();
			maps.engine = engine;
			EconomyTools econ = new EconomyTools();
			econ.engine = engine;
			LivingWorldTools world = new LivingWorldTools();
			world.engine = engine;

			// 1. Build a rich source world: locations, world_sheet, tactical map + PNG asset, NPC, faction,
			//    economy account + cash flow, completed & open quests, open beat & seed, events, and chronicles.
			String src = committedCampaign(engine);
			ok(rpg.session("BOOTSTRAP", src, op(), null));
			String srcPc = "character:1";
			String bellhaven = engine.db().read(tx -> "location:" + tx.get("campaign", 1L).lng("current_location_id"));

			String watchtower = (String) ok(
					world.worldTravel("MATERIALIZE_LOCATION", src, op(),
							map("spec",
									map("name", "Old River Watchtower", "kind", "SITE", "parent", bellhaven,
											"description", "Mossy stone tower overlooking the silver river."))))
					.get("ref");
			String mayor = (String) ok(rpg.character("MATERIALIZE", src, op(),
					map("source", "Noble", "name", "Mayor Elspeth", "location", bellhaven))).get("character");
			String factionRef = (String) ok(rpg.narrative("UPSERT", src, op(),
					map("kind", "FACTION_STATE", "changes", map("name", "Silver River Guild", "disposition", 35,
							"goals", "Keep river trade flowing", "leader", mayor))))
					.get("ref");

			// World map sheet
			String srcSheetRef = (String) ok(maps.worldMap("SHEET", src, op(),
					map("location_ref", bellhaven, "scale", "COUNTRY", "extent",
							map("west", -30, "east", 30, "south", -30, "north", 30), "title", "The Bellhaven Reach",
							"origin_latitude", 48.0, "climate", "FOREST")))
					.get("sheet");
			ok(maps.worldMap("PUT", src, op(),
					map("sheet", srcSheetRef, "elements",
							List.of(map("key", "bellhaven", "kind", "TOWN", "name", "Bellhaven", "at", List.of(0, 0),
									"location_ref", bellhaven, "origin", "ESTABLISHED"),
									map("key", "watchtower", "kind", "RUIN", "name", "Old River Watchtower", "at",
											List.of(8, 5), "location_ref", watchtower, "origin", "ESTABLISHED")))));

			// Tactical map + PNG texture asset
			String srcAsset = (String) ok(maps.mapPreparation("IMPORT_ASSET", src, op(),
					map("source_path", texFile.toString(), "repeat_ft", 5.0))).get("asset_ref");
			String prep = (String) ok(maps.mapPreparation("BEGIN", src, op(), map("kind", "SCENE", "proposal", map(
					"name", "Watchtower Courtyard", "geometry", map("bounds_ft", List.of(0, 0, 40, 40)), "rooms",
					List.of(map("key", "yard", "name", "Courtyard", "location_ref", watchtower, "material", srcAsset,
							"polygon_ft", List.of(List.of(0, 0), List.of(40, 0), List.of(40, 40), List.of(0, 40))))))))
					.get("preparation");
			String srcMap = (String) ok(maps.mapPreparation("PUBLISH", src, op(), map("preparation", prep)))
					.get("map_ref");

			// Economy account & recurring cash flow
			String srcAcct = (String) ok(econ.economy("CREATE_ACCOUNT", src, op(), map("name", "Bellhaven Charter Fund",
					"owner_kind", "FACTION", "owner", factionRef, "money", Map.of("gp", 250)))).get("account");
			ok(econ.economy("DEFINE_CASH_FLOW", src, op(),
					map("spec", map("name", "River Toll", "from", "WORLD", "to", srcAcct, "amount", Map.of("gp", 10),
							"schedule", map("kind", "WEEKLY", "weekday", "Monday", "time", "08:00")))));

			// Completed quest (history) + Accepted quest (unfinished old loop) + Open beat & seed (unfinished old loop)
			String doneQuest = (String) ok(rpg.narrative("UPSERT", src, op(),
					map("kind", "QUEST", "changes",
							map("title", "Seal the South Gate Rift", "status", "ACCEPTED", "issuer", mayor))))
					.get("ref");
			ok(rpg.narrative("UPSERT", src, op(),
					map("kind", "QUEST", "ref", doneQuest, "changes", map("status", "COMPLETED"))));
			ok(rpg.narrative("UPSERT", src, op(), map("kind", "QUEST", "changes",
					map("title", "Fetch Herbs for the Apothecary", "status", "ACCEPTED", "issuer", mayor))));
			ok(rpg.narrative("UPSERT", src, op(), map("kind", "STORY_BEAT", "changes", map("title",
					"Old Unfinished Cult Ambush", "state", "AVAILABLE", "gm_brief", "Cultists attack tonight."))));
			ok(rpg.narrative("UPSERT", src, op(),
					map("kind", "STORY_SEED", "changes", map("intention", "Old Campaign Villain Escape"))));

			// Historical events + embarrassing filler event we will redact + chapter & synopsis chronicles
			ok(rpg.chronicle("RECORD_MEMORY", src, op(),
					map("type", "WORLD_LANDMARK", "summary",
							"Richard Greystone and Mayor Elspeth sealed the South Gate Rift.", "participants",
							List.of(srcPc, mayor), "location", bellhaven, "importance", "CRITICAL")));
			ok(rpg.chronicle("RECORD_MEMORY", src, op(),
					map("type", "TAVERN_GOSSIP", "summary", "Embarrassing pie-eating mishap at the festival.",
							"participants", List.of(srcPc), "location", bellhaven, "importance", "MINOR")));
			ok(rpg.chronicle("WRITE", src, op(), map("kind", "CHAPTER", "title", "The Failing Boundary", "summary",
					"The South Gate Rift was closed with Mayor Elspeth's aid.")));
			ok(rpg.chronicle("WRITE", src, op(), map("kind", "SYNOPSIS", "title", "Campaign I", "summary",
					"Bellhaven survived the Boundary Crisis, though rumors lingered.")));

			// Advance time in Campaign 1 so source clock > Day 1
			ok(rpg.restTime("ADVANCE", src, op(), map("minutes", 60 * 24 * 10, "reason", "Ten days of peace")));

			// 2. Create Campaign 2 and import the entire WORLD, creating a brand-new hero!
			String dst = (String) ok(rpg.session("CREATE", null, op(), map("title", "Echoes of Bellhaven")))
					.get("campaign");
			ok(rpg.campaignSetup("UPDATE", dst, op(),
					map("changes", map("player_age", 40, "content_profile", "PEGI_18"))));

			Map<String, Object> worldImport = ok(
					rpg.campaignSetup("IMPORT", dst, op(), map("source_campaign", src, "mode", "WORLD")));
			String dstBellhaven = mapped(worldImport, "location", bellhaven);
			String dstWatchtower = mapped(worldImport, "location", watchtower);
			String dstMayor = mapped(worldImport, "character", mayor);
			String dstSheet = mapped(worldImport, "sheet", srcSheetRef);
			String dstMap = mapped(worldImport, "map", srcMap);
			String dstFormerPc = mapped(worldImport, "character", srcPc);
			assertNotNull(dstBellhaven);
			assertNotNull(dstWatchtower);
			assertNotNull(dstSheet);
			assertNotNull(dstMap);

			// Because mode: WORLD was called without player_character, SetupDecisions asks us to create a new PC!
			Map<String, Object> afterWorldImport = ok(rpg.campaignSetup("GET", dst, null, null));
			List<String> dstDecisionIds = listOfMaps(afterWorldImport.get("decisions")).stream()
					.map(d -> (String) d.get("id")).toList();
			assertTrue(dstDecisionIds.contains("import.redactions"), dstDecisionIds.toString());
			assertTrue(dstDecisionIds.contains("player_character"),
					"Expected player_character decision when importing world for a new hero: " + dstDecisionIds);

			// 3. Redact world history & NPC state in Campaign 2:
			//    - Remove the pie-eating mishap event by matching text
			//    - Update the SYNOPSIS chronicle to reflect the five-year peace
			//    - Update Richard Greystone (now an elder NPC mentor in this world!) and Mayor Elspeth
			List<Map<String, Object>> dstChronicles = engine.db()
					.read(tx -> tx
							.query("SELECT id, kind FROM chronicle WHERE campaign_id = ?",
									se.hirt.mcp.rpg.protocol.Ref.id(dst, "campaign"))
							.stream().map(r -> map("ref", "chronicle:" + r.id(), "kind", r.str("kind"))).toList());
			String synopsisRef = dstChronicles.stream().filter(c -> "SYNOPSIS".equals(c.get("kind")))
					.map(c -> (String) c.get("ref")).findFirst().orElseThrow();

			Map<String, Object> redactRes = ok(rpg.campaignSetup("REDACT", dst, op(), map("reason",
					"Trim festival gag and set up five-year timeskip", "redactions",
					map("remove_events_matching", map("text", "pie-eating mishap"), "edit_chronicles",
							List.of(map("chronicle", synopsisRef, "summary",
									"Bellhaven enjoyed five years of peace after Richard sealed the Rift.")),
							"edit_characters",
							List.of(map("character", dstFormerPc, "description", "Archmage-in-residence of Bellhaven"),
									map("character", dstMayor, "description", "Veteran Lord Mayor of the Reach"))))));
			assertTrue(((Number) m(redactRes.get("applied")).get("events_removed")).intValue() >= 1,
					redactRes.toString());

			// 4. Draft a brand-new PC for Campaign 2 and author a NEW epic adventure loop in the imported world!
			ok(rpg.campaignSetup("UPDATE", dst, op(),
					map("changes", map("experience", Map.of(), "rules", map("ability_generation", "STANDARD_ARRAY"),
							"continuation", "CHECKPOINT", "party", map("authorship", "SURPRISE_ME")))));
			String newHero = (String) ok(rpg.characterDraft("CREATE", dst, op(), map("initial",
					map("species", "Human", "class", "Fighter", "presentation", "female"), "player_controlled", true)))
					.get("character");
			ok(rpg.characterDraft("GENERATE_ABILITIES", dst, op(), map("character", newHero)));
			ok(rpg.characterDraft("UPDATE", dst, op(), map("character", newHero, "changes", map("name",
					"Lyra Dawnstrider", "ability_scores",
					map("DEX", 15, "CON", 14, "WIS", 13, "STR", 12, "CHA", 10, "INT", 8), "background", "Sage",
					"background_ability_scores", map("CON", 2, "WIS", 1), "skills", List.of("Acrobatics", "Perception"),
					"species_skill", "Stealth", "origin_feat", "Alert", "feat_choices",
					map("feat", "Magic Initiate", "ability", "INT", "cantrips", List.of("Light", "Mage Hand"), "spell",
							"Detect Magic"),
					"personality", "Vigilant ranger-knight sworn to the Watchtower.", "backstory",
					"Trained under Mayor Elspeth's river guard after the Boundary Crisis.", "appearance",
					"Copper-armored sentinel with a silver-strung longbow.", "alignment", "Lawful Good"))));
			ok(rpg.characterDraft("COMMIT", dst, op(), map("character", newHero)));

			// Author the NEW epic adventure loop anchored at the imported Old River Watchtower, advancing time to Day 1825!
			ok(rpg.campaignSetup("UPDATE", dst, op(), map("changes", map("adventure",
					map("premise", "Five years after the Rift was sealed, stars are vanishing above the Silver River.",
							"background_truth",
							"An astral leviathan is drinking the river's ley-line from beneath the Watchtower.",
							"opening_location", dstWatchtower, "immediate_goal",
							"Inspect the cracked ley-stone in the Watchtower Courtyard and report to Mayor Elspeth.",
							"start_time", "Day 1825, 09:00")))));

			Map<String, Object> committed = ok(rpg.campaignSetup("COMMIT", dst, op(), null));
			assertEquals("AVAILABLE", m(m(committed.get("initial_narrative_state")).get("world_map")).get("status"),
					"Imported world_sheet should immediately satisfy world_map without SHEET_NEEDED: " + committed);

			// 5. Bootstrap Campaign 2 and verify:
			//    - New epic adventure loop is active; old open beat, open seed, and open quest are SUPERSEDED/ABANDONED
			//    - Completed quest, redacted synopsis, historical Rift event, factions, economy accounts,
			//      world_map sheet, and tactical map + copied PNG texture all work seamlessly!
			Map<String, Object> boot = ok(rpg.session("BOOTSTRAP", dst, op(), null));
			String bootJson = Json.write(boot);
			assertTrue(Json.write(boot.get("story_beats")).contains("Inspect the cracked ley-stone"), bootJson);
			assertFalse(Json.write(boot.get("story_beats")).contains("Old Unfinished Cult Ambush"),
					"Old campaign's unfinished AVAILABLE beat must be superseded: " + boot.get("story_beats"));
			assertTrue(listOfMaps(boot.get("active_quests")).isEmpty(),
					"Old campaign's open quest must be abandoned, not active: " + boot.get("active_quests"));
			assertTrue(bootJson.contains("five years of peace"),
					"Redacted synopsis should appear in bootstrap recap: " + bootJson);

			Map<String, Object> dirCtx = ok(
					rpg.narrative("DIRECTOR_CONTEXT", dst, null, map("scope", "SESSION_START")));
			String dirJson = Json.write(dirCtx);
			assertTrue(dirJson.contains("astral leviathan"), dirJson);
			assertFalse(dirJson.contains("Old Campaign Villain Escape"),
					"Old campaign's OPEN director seed must be SUPERSEDED: " + dirJson);

			Map<String, Object> timeline = ok(rpg.chronicle("QUERY_TIMELINE", dst, null, map("limit", 50)));
			String tlJson = Json.write(timeline);
			assertTrue(tlJson.contains("sealed the South Gate Rift"), tlJson);
			assertFalse(tlJson.contains("pie-eating mishap"), "Redacted event should be absent: " + tlJson);

			// World map & tactical map with copied PNG texture render cleanly in Campaign 2!
			Map<String, Object> wmGet = ok(maps.worldMap("GET", dst, null, map("sheet", dstSheet)));
			assertTrue(Json.write(wmGet).contains(dstBellhaven), Json.write(wmGet));
			ToolResponse renderedTactical = maps.render(dst, dstMap, java.util.Optional.of("GM"),
					java.util.Optional.of(0), java.util.Optional.empty(), java.util.Optional.of(true));
			assertFalse(renderedTactical.isError(), () -> ((TextContent) renderedTactical.firstContent()).text());

			// Economy accounts & rebased cash flows carried over cleanly across the 5-year jump!
			Map<String, Object> accts = ok(econ.economy("GET_ACCOUNTS", dst, null, null));
			assertTrue(Json.write(accts).contains("Bellhaven Charter Fund"), Json.write(accts));
			Map<String, Object> flows = ok(econ.economy("LIST_CASH_FLOWS", dst, null, null));
			assertTrue(Json.write(flows).contains("River Toll"), Json.write(flows));
			// Advancing 10 minutes on Day 1825 must NOT fire 1,800 backlogged weekly tolls!
			ok(rpg.restTime("ADVANCE", dst, op(), map("minutes", 10, "reason", "Walk across courtyard")));

			// 6. Mechanical character redactions are blocked during active play (must use apply_gm_override),
			//    whereas narrative/history redactions remain allowed!
			Map<String, Object> mechBlocked = err(rpg.campaignSetup("REDACT", dst, op(),
					map("redactions", map("edit_characters", List.of(map("character", newHero, "reset_level", 5))))));
			assertEquals("OPERATION_NOT_ALLOWED", mechBlocked.get("code"));

			ok(rpg.campaignSetup("REDACT", dst, op(),
					map("reason", "Clarify archmage title", "redactions", map("edit_characters",
							List.of(map("character", dstFormerPc, "description", "High Archmage of Bellhaven"))))));

			// 7. Checkpoint restore to campaign_start rewinds post-bootstrap changes WITHOUT wiping imported world!
			ok(rpg.chronicle("RECORD_MEMORY", dst, op(),
					map("type", "POST_START", "summary", "Post-bootstrap temporary note")));
			String startCp = (String) committed.get("checkpoint_created");
			assertNotNull(startCp);
			ok(rpg.restoreCheckpoint(op(), dst, startCp, "Rewind to start of Campaign 2"));
			ok(rpg.session("BOOTSTRAP", dst, op(), null));

			Map<String, Object> tlAfterRewind = ok(rpg.chronicle("QUERY_TIMELINE", dst, null, map("limit", 50)));
			String rewindJson = Json.write(tlAfterRewind);
			assertFalse(rewindJson.contains("Post-bootstrap temporary note"), rewindJson);
			assertTrue(rewindJson.contains("sealed the South Gate Rift"),
					"Imported pre-campaign history must survive restore_checkpoint: " + rewindJson);
		} finally {
			Files.deleteIfExists(texFile);
		}
	}

	@Test
	void greyfallEstateWorldImportWithSolvedHearthsLoreAndUpdatedCompanionIntimacy() throws Exception {
		try (Engine engine = engine(tempDb("import-greyfall-estate"))) {
			RpgTools rpg = new RpgTools();
			rpg.engine = engine;
			EconomyTools econ = new EconomyTools();
			econ.engine = engine;

			// 1. Build the Greyfall campaign: Richard Greystone + two wives/romantic companions (Aveline & Celia),
			//    Greyfall Estate account + recurring income & costs, and active Cold Hearths plot threads.
			String greyfall = committedCampaign(engine);
			engine.db().mutate(
					se.hirt.mcp.rpg.persistence.Database.Mutation.of("rename_greyfall", 1L, op(), "GM", Map.of()),
					tx -> {
						tx.update("campaign", 1L, Map.of("title", "Greyfall"));
						return Map.of();
					});
			ok(rpg.session("BOOTSTRAP", greyfall, op(), null));
			String richard = "character:1";
			String estateLoc = engine.db().read(tx -> "location:" + tx.get("campaign", 1L).lng("current_location_id"));

			String aveline = (String) ok(rpg.character("MATERIALIZE", greyfall, op(), map("source", "Noble", "name",
					"Aveline Greystone", "personality", "Warm, curious and perceptive", "location", estateLoc)))
					.get("character");
			String celia = (String) ok(rpg.character("MATERIALIZE", greyfall, op(), map("source", "Mage", "name",
					"Celia Vane", "personality", "Playful, inventive and bold", "location", estateLoc)))
					.get("character");
			ok(rpg.character("MEMBERSHIP", greyfall, op(), map("character", aveline, "change", "JOIN")));
			ok(rpg.character("MEMBERSHIP", greyfall, op(), map("character", celia, "change", "JOIN")));

			// Old hearth-era intimate wants & relationships
			ok(rpg.character("UPDATE", greyfall, op(),
					map("character", aveline, "changes", map("intimacy", map("household_terms",
							List.of("First wife of Greyfall House"), "wants",
							List.of(map("note", "Steal one quiet night once the Cold Hearths stop spreading")))))));
			ok(rpg.character("UPDATE", greyfall, op(),
					map("character", celia, "changes",
							map("intimacy", map("household_terms", List.of("Sworn partner of the House"), "wants",
									List.of(map("note", "Unwind together after the hearth-wards are repaired")))))));
			ok(rpg.narrative("UPDATE_RELATIONSHIP", greyfall, op(),
					map("from", richard, "to", aveline, "dimensions",
							map("love".equals("x") ? "affection" : "affection", 5, "trust", 5, "attraction", 5),
							"summary", "Married at Greyfall Manor.", "reason", "Marriage", "mutual", true)));
			ok(rpg.narrative("UPDATE_RELATIONSHIP", greyfall, op(),
					map("from", richard, "to", celia, "dimensions", map("affection", 5, "trust", 5, "attraction", 5),
							"summary", "Devoted romantic partner at Greyfall.", "reason", "Devotion", "mutual", true)));

			// Greyfall estate treasury + recurring weekly rents (income) and household wages (cost)
			ok(econ.economy("SET_CALENDAR", greyfall, op(), map("year", 1492, "month", 4, "day", 1)));
			String estateAccount = (String) ok(
					econ.economy("CREATE_ACCOUNT", greyfall, op(), map("name", "Greyfall Estate Treasury", "owner_kind",
							"ESTATE", "owner", estateLoc, "money", Map.of("gp", 500))))
					.get("account");
			ok(econ.economy("DEFINE_CASH_FLOW", greyfall, op(),
					map("spec",
							map("name", "Greyfall Tenant Rents", "from", "WORLD", "to", estateAccount, "amount",
									Map.of("gp", 40), "schedule",
									map("kind", "WEEKLY", "weekday", "Monday", "time", "09:00")))));
			ok(econ.economy("DEFINE_CASH_FLOW", greyfall, op(),
					map("spec",
							map("name", "Greyfall Household & Guard Upkeep", "from", estateAccount, "to", "WORLD",
									"amount", Map.of("gp", 15), "schedule",
									map("kind", "WEEKLY", "weekday", "Friday", "time", "18:00")))));

			// Old Cold Hearths plot material in Greyfall
			String hearthQuest = (String) ok(rpg.narrative("UPSERT", greyfall, op(),
					map("kind", "QUEST", "changes", map("title", "Rekindle the Cold Hearths", "status", "ACCEPTED"))))
					.get("ref");
			String hearthRumor = (String) ok(rpg.narrative("UPSERT", greyfall, op(),
					map("kind", "WORLD_EVENT", "changes", map("title", "Ash-Frost Creeping from the Cold Hearths",
							"channels", List.of("RUMOR"), "locations", List.of(estateLoc)))))
					.get("ref");
			ok(rpg.chronicle("RECORD_MEMORY", greyfall, op(), map("type", "CLIMAX", "summary",
					"Richard, Aveline and Celia kindled the Sovereign Flame and healed the Cold Hearths forever.",
					"participants", List.of(richard, aveline, celia), "location", estateLoc, "importance",
					"CRITICAL")));

			// 2. Start Campaign 2: inspect IMPORT_OPTIONS, then import Richard + the entire Greyfall world!
			String nextCamp = (String) ok(rpg.session("CREATE", null, op(), map("title", "Greyfall: Beyond the Sea")))
					.get("campaign");
			ok(rpg.campaignSetup("UPDATE", nextCamp, op(),
					map("changes", map("player_age", 45, "content_profile", "PEGI_18"))));

			Map<String, Object> opts = ok(
					rpg.campaignSetup("IMPORT_OPTIONS", nextCamp, null, map("source_campaign", greyfall)));
			assertEquals(2, listOfMaps(m(opts.get("world")).get("cash_flows")).size(),
					"IMPORT_OPTIONS should expose both Greyfall recurring cash flows: " + opts);
			assertTrue(Json.write(opts.get("party")).contains("open_intimate_wants"),
					"IMPORT_OPTIONS should show companions' open_intimate_wants under PEGI_18: " + opts);

			// Import WORLD with player_character = Richard (omitting party_characters: Aveline & Celia stay in party!)
			Map<String, Object> imp = ok(rpg.campaignSetup("IMPORT", nextCamp, op(),
					map("source_campaign", greyfall, "mode", "WORLD", "player_character", richard)));
			String dstRichard = mapped(imp, "character", richard);
			String dstAveline = mapped(imp, "character", aveline);
			String dstCelia = mapped(imp, "character", celia);
			String dstEstateLoc = mapped(imp, "location", estateLoc);
			String dstHearthQuest = mapped(imp, "quest", hearthQuest);
			String dstHearthRumor = mapped(imp, "world_event", hearthRumor);

			// 3. Apply the player's exact wishes via REDACT:
			//    - Seal the Cold Hearths arc into a solved CHAPTER & SYNOPSIS, mark quest COMPLETED & rumor RESOLVED,
			//      and retire the hearths theme so it never comes back
			//    - Close the old wartime intimate wants on Aveline & Celia and set new intimate wants focused on
			//      exploring each other's bodies and innovative ways to pleasure each other, in pairs and all together,
			//      including the Aveline <-> Celia relationship!
			ok(rpg.campaignSetup("REDACT", nextCamp, op(), map("reason",
					"Seal Cold Hearths as solved lore and evolve Aveline & Celia's intimate goals", "redactions",
					map("retire_themes", List.of("The Cold Hearths / failing hearth-wards threat"), "resolved_lore",
							"The Cold Hearths crisis was permanently solved by Richard, Aveline and Celia; it is settled lore and must never return.",
							"edit_quests",
							List.of(map("quest", dstHearthQuest, "status", "COMPLETED", "resolution",
									"The Sovereign Flame restored every hearth across the Ceyne Country.")),
							"edit_world_events", List.of(map("world_event", dstHearthRumor, "status", "RESOLVED")),
							"add_chronicles",
							List.of(map("kind", "CHAPTER", "title", "The Healing of the Hearths", "summary",
									"Richard, Aveline and Celia restored the Cold Hearths once and for all."),
									map("kind", "SYNOPSIS", "title", "Book I: The Hearths Restored", "summary",
											"House Greystone healed the Cold Hearths, securing lasting peace across Greyfall.")),
							"edit_characters",
							List.of(map("character", dstAveline, "close_intimate_wants",
									List.of("Steal one quiet night once the Cold Hearths stop spreading"), "intimacy",
									map("wants", List.of(map("note",
											"Slowly map and explore every sensitivity of Richard's and Celia's bodies in unhurried, inventive ways"),
											map("note",
													"Share evenings both in intimate pairs and all three together in the manor suite")))),
									map("character", dstCelia, "close_intimate_wants",
											List.of("Unwind together after the hearth-wards are repaired"), "intimacy",
											map("wants", List.of(map("note",
													"Devise playful, innovative ways to pleasure Richard and Aveline — one-on-one and all three together"))))),
							"edit_relationships",
							List.of(map("from", dstAveline, "to", dstCelia, "mutual", true, "dimensions",
									map("affection", 5, "trust", 5, "attraction", 4), "summary",
									"Co-wives and lovers eager to explore each other in pairs and together with Richard.",
									"profile", map("terms",
											List.of("Shared nights in pairs and all three together at Greyfall"))))))));

			// 4. Author the new epic adventure loop at Greyfall Estate and commit!
			ok(rpg.campaignSetup("UPDATE", nextCamp, op(), map("changes", map("experience", Map.of(), "rules", Map.of(),
					"continuation", "CHECKPOINT", "party", map("authorship", "COLLABORATIVE"), "adventure",
					map("premise",
							"An imperial envoy arrives at Greyfall seeking passage to a newly risen sunken city beyond the Narrows.",
							"background_truth",
							"Rival maritime houses race to claim pre-imperial sky-ship vaults beneath the strait.",
							"opening_location", dstEstateLoc, "immediate_goal",
							"Receive Envoy Cassian in the Great Hall of Greyfall.")))));
			ok(rpg.campaignSetup("COMMIT", nextCamp, op(), null));

			// 5. Simulate fresh post-setup conversation: call session:BOOTSTRAP and verify every requirement!
			Map<String, Object> boot = ok(rpg.session("BOOTSTRAP", nextCamp, op(), null));
			String bootJson = Json.write(boot);
			assertTrue(bootJson.contains("Receive Envoy Cassian"), bootJson);
			assertTrue(bootJson.contains("Book I: The Hearths Restored") || bootJson.contains("securing lasting peace"),
					bootJson);
			assertTrue(bootJson.contains("permanently solved"),
					"Bootstrap adventure block must carry resolved_lore: " + bootJson);
			assertTrue(bootJson.contains("The Cold Hearths / failing hearth-wards threat"),
					"Bootstrap adventure block must carry retired_themes: " + bootJson);

			// Active party automatically kept Richard + Aveline + Celia!
			Map<String, Object> party = ok(rpg.character("PARTY", nextCamp, null, map("detail", "SUMMARY")));
			assertEquals(3, listOfMaps(party.get("members")).size(), Json.write(party));

			// Resolved Cold Hearths world_event no longer surfaces in diegetic rumors!
			Map<String, Object> rumors = ok(rpg.narrative("DIEGETIC", nextCamp, null, map("channel", "RUMOR")));
			assertFalse(Json.write(rumors).contains("Ash-Frost"),
					"Resolved hearth world_event must not surface as live rumor: " + Json.write(rumors));

			// Director context carries retired_themes, resolved_lore, guidance rule, AND the new open_intimate_wants!
			Map<String, Object> dir = ok(
					rpg.narrative("DIRECTOR_CONTEXT", nextCamp, null, map("scope", "SESSION_START")));
			String dirJson = Json.write(dir);
			assertTrue(dirJson.contains("never re-open, foreshadow or resurrect"), dirJson);
			String openIntimateJson = Json.write(
					listOfMaps(dir.get("companion_wants")).stream().map(w -> w.get("open_intimate_wants")).toList());
			assertTrue(openIntimateJson.contains("innovative ways to pleasure Richard and Aveline"), openIntimateJson);
			assertFalse(openIntimateJson.contains("Steal one quiet night once the Cold Hearths"),
					"Closed hearth-era intimate want should no longer be in open_intimate_wants: " + openIntimateJson);

			// Pairwise Aveline <-> Celia relationship is live!
			Map<String, Object> aveCeliaRel = ok(
					rpg.narrative("GET_RELATIONSHIP", nextCamp, null, map("a", dstAveline, "b", dstCelia)));
			assertTrue(Json.write(aveCeliaRel).contains("in pairs and together with Richard"), Json.write(aveCeliaRel));

			// Advance time 8 days: verify Greyfall Estate recurring rents (+40 gp) and upkeep (-15 gp) both fire!
			Map<String, Object> advance = ok(
					rpg.restTime("ADVANCE", nextCamp, op(), map("minutes", 60 * 24 * 8, "reason", "Week at Greyfall")));
			String advJson = Json.write(advance);
			assertTrue(advJson.contains("Greyfall Tenant Rents"), "Expected recurring estate income: " + advJson);
			assertTrue(advJson.contains("Greyfall Household & Guard Upkeep"),
					"Expected recurring estate cost: " + advJson);
			Map<String, Object> accts = ok(econ.economy("GET_ACCOUNTS", nextCamp, null, null));
			// Sunday Day 1 16:40 -> Monday Day 9 16:40 crosses Monday Day 2 (+40 gp), Friday Day 6 (-15 gp), Monday Day 9 (+40 gp) = 565 gp
			assertEquals(56500L,
					((Number) m(listOfMaps(accts.get("accounts")).getFirst().get("money")).get("total_cp")).longValue(),
					Json.write(accts));
		}
	}

	@Test
	void pegiContentCapStripsIntimateProfilesAndWantsBothDuringImportAndWhenLoweredLater() throws Exception {
		try (Engine engine = engine(tempDb("import-pegi-filter"))) {
			RpgTools rpg = new RpgTools();
			rpg.engine = engine;

			String src = committedCampaign(engine);
			ok(rpg.session("BOOTSTRAP", src, op(), null));
			String srcPc = "character:1";
			String partner = (String) ok(
					rpg.character("MATERIALIZE", src, op(), map("source", "Noble", "name", "Lady Vivienne")))
					.get("character");

			ok(rpg.character("UPDATE", src, op(),
					map("character", srcPc, "changes",
							map("biography", map("wants", List.of(map("note", "Restore the family library"))),
									"intimacy", map("likes", List.of("Candlelit evenings"), "wants",
											List.of(map("note", "Private weekend at the coast")))))));
			ok(rpg.narrative("UPDATE_RELATIONSHIP", src, op(),
					map("from", srcPc, "to", partner, "dimensions", map("trust", 3, "attraction", 4), "reason",
							"Solstice ball", "profile", map("terms", List.of("Danced at the solstice ball"), "intimacy",
									List.of("Secret midnight tryst")))));

			// Case A: Target campaign already has PEGI_12 before IMPORT
			String dstPegi12 = (String) ok(rpg.session("CREATE", null, op(), map("title", "Teen Campaign")))
					.get("campaign");
			ok(rpg.campaignSetup("UPDATE", dstPegi12, op(),
					map("changes", map("player_age", 14, "content_profile", "PEGI_12"))));
			Map<String, Object> impA = ok(rpg.campaignSetup("IMPORT", dstPegi12, op(),
					map("source_campaign", src, "mode", "CHARACTERS", "characters", List.of(srcPc, partner))));
			String pcA = mapped(impA, "character", srcPc);
			String partnerA = mapped(impA, "character", partner);

			long cidA = se.hirt.mcp.rpg.protocol.Ref.id(dstPegi12, "campaign");
			engine.db().read(tx -> {
				var row = tx.get("character", se.hirt.mcp.rpg.protocol.Ref.id(pcA, "character"));
				assertTrue(row.isNull("intimacy_json"), "PEGI_12 import must strip intimacy_json");
				assertEquals(0,
						tx.query("SELECT id FROM want_identity WHERE character_id = ? AND kind = 'intimate'", row.id())
								.size(),
						"PEGI_12 import must not copy intimate want_identity rows");
				assertEquals(1,
						tx.query("SELECT id FROM want_identity WHERE character_id = ? AND kind = 'general'", row.id())
								.size(),
						"General biography wants must still carry over");
				var rel = tx.query(
						"SELECT profile_json FROM relationship WHERE campaign_id = ? AND from_character_id = ? AND to_character_id = ?",
						cidA, row.id(), se.hirt.mcp.rpg.protocol.Ref.id(partnerA, "character")).getFirst();
				String prof = rel.str("profile_json");
				assertTrue(prof.contains("solstice ball"), prof);
				assertFalse(prof.contains("midnight tryst"),
						"Intimate relationship profile keys must be stripped: " + prof);
				return null;
			});

			// Case B: Target campaign imports before content_profile is set, then sets PEGI_12 afterwards
			String dstLowered = (String) ok(rpg.session("CREATE", null, op(), map("title", "Lowered Later")))
					.get("campaign");
			Map<String, Object> impB = ok(rpg.campaignSetup("IMPORT", dstLowered, op(),
					map("source_campaign", src, "mode", "CHARACTER", "characters", List.of(srcPc))));
			String pcB = (String) impB.get("player_character");
			ok(rpg.campaignSetup("UPDATE", dstLowered, op(),
					map("changes", map("player_age", 12, "content_profile", "PEGI_12"))));
			engine.db().read(tx -> {
				var row = tx.get("character", se.hirt.mcp.rpg.protocol.Ref.id(pcB, "character"));
				assertTrue(row.isNull("intimacy_json"),
						"Lowering content_profile below PEGI_18 after import must purge intimacy_json");
				assertEquals(0,
						tx.query("SELECT id FROM want_identity WHERE character_id = ? AND kind = 'intimate'", row.id())
								.size());
				return null;
			});
		}
	}
}
