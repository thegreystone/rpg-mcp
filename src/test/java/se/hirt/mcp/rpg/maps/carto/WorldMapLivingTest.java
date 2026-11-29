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
import se.hirt.mcp.rpg.maps.carto.CartoChecker.ElementModel;
import se.hirt.mcp.rpg.maps.carto.CartoChecker.ResolvedSheet;
import se.hirt.mcp.rpg.maps.carto.WorldMapService.SheetRenderResponse;
import se.hirt.mcp.rpg.protocol.Json;
import se.hirt.mcp.rpg.protocol.Ref;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static se.hirt.mcp.rpg.TestCampaigns.*;

/**
 * Phase 3 living-document &amp; temporal rendering tests:
 * <ul>
 * <li>Status &amp; date interval history on {@code PUT} ({@code PLANNED -> FOOTINGS -> BUILDING ->
 * STANDING -> RUINED -> GONE}), auto-dated from the campaign clock or explicit {@code since}.</li>
 * <li>Temporal rendering ({@code render_map(..., options: {as_of: ...})}) across historical dates,
 * dashed footings, scaffolding under construction, broken ruins, omitted {@code PLANNED}/{@code
 * GONE}, dated auto-subtitle, and distinct export filenames per date.</li>
 * <li>{@code GET {sheet, changed_since}} reporting added, altered, and {@code GONE} elements while
 * omitting corrections made via {@code REMOVE}.</li>
 * <li>Dated population intervals on settlement/place elements.</li>
 * <li>All 4 Phase 3 life-cycle checks: {@code OVERDUE_WORK}, {@code BUILT_ON_OCCUPIED},
 * {@code UNDATED_CHANGE}, and {@code DRAWING_STALE} (population drift, connection state drift,
 * child-sheet staleness).</li>
 * <li>Checkpoint create/restore round-trip rewinding {@code world_element_history}.</li>
 * </ul>
 */
class WorldMapLivingTest {

	private static final int MINUTES_PER_DAY = 24 * 60;

	@Test
	void greyfallManorLifecycleTransitionsRenderHistoricallyTrackChangedSinceAndReportOverdueWork() throws Exception {
		try (Engine engine = engine(tempDb("living-manor"))) {
			String campaign = committedCampaign(engine);
			engine.sessions().bootstrap(op(), campaign, null);
			WorldMapService wm = engine.worldMaps();

			String sheet = WorldMapSettlementTest.loadProtoFixture(engine, campaign,
					"docs/examples/proto/greyfall-manor.json", "Greyfall Manor", "SITE", 12);

			// Clear fixed subtitle so as_of auto-generates "as it stood on Day N"
			wm.sheet(op(), campaign, map("sheet", sheet, "title", map("text", "GREYFALL", "position", "AUTO")));

			// Advance clock from Day 1 to Day 190
			engine.sessions().advanceTime(op(), campaign, 189 * MINUTES_PER_DAY, "spring arrival");

			// Add a PLANNED granary due on Day 205 (and a mistaken element to REMOVE later)
			Map<String, Object> planAck = wm.put(op(), campaign,
					map("sheet", sheet, "elements", List.of(
							map("key", "new-granary", "kind", "BUILDING", "use", "BARN", "name", "New Granary", "roof",
									"TILE", "status", "PLANNED", "since", "Day 190", "due", "Day 205", "due_label",
									"Lammas", "rank", 3, "origin", "ESTABLISHED", "rect",
									map("center", List.of(325, 215), "size", List.of(52, 26), "rotate", 0)),
							map("key", "mistaken-shed", "kind", "BUILDING", "use", "OTHER", "name", "Mistake", "roof",
									"THATCH", "status", "STANDING", "since", "Day 190", "origin", "INVENTED", "rect",
									map("center", List.of(-200, -150), "size", List.of(20, 16), "rotate", 0)))));
			assertBudget(planAck, CartoSchema.MAX_MUTATION_REPLY_CHARS, "plan granary");

			// Day 190 <= Day 205 -> NOT overdue yet
			assertFalse(hasRule(checkFindings(wm, campaign, sheet), "OVERDUE_WORK"),
					"Planned work must not be overdue on Day 190 before due Day 205");

			// Advance clock to Day 206 -> passes due Day 205 -> OVERDUE_WORK WARN!
			engine.sessions().advanceTime(op(), campaign, 16 * MINUTES_PER_DAY, "past Lammas");
			List<Map<String, Object>> day206Findings = checkFindings(wm, campaign, sheet);
			assertTrue(hasRuleWithLevel(day206Findings, "OVERDUE_WORK", "WARN"),
					"Advancing clock to Day 206 past due Day 205 must raise OVERDUE_WORK WARN: " + day206Findings);

			// FACTS also reports planned_work with overdue: true
			String rootLoc = wm.get(campaign, map("sheet", sheet)).get("sheet") instanceof Map<?, ?> sm
					? (String) sm.get("location_ref") : null;
			assertNotNull(rootLoc);
			Map<String, Object> facts = wm.facts(campaign, map("location", rootLoc, "section", "PLANNED_WORK"));
			assertBudget(facts, CartoSchema.MAX_READ_PAGE_CHARS, "facts planned_work");
			@SuppressWarnings("unchecked")
			List<Map<String, Object>> plannedItems = (List<Map<String, Object>>) facts.get("items");
			assertTrue(
					plannedItems.stream()
							.anyMatch(p -> "new-granary".equals(p.get("key")) && Boolean.TRUE.equals(p.get("overdue"))),
					"FACTS PLANNED_WORK must mark new-granary overdue: " + plannedItems);

			// Advance to Day 210:
			// - Finish new-cot-1..6 (FOOTINGS -> STANDING, relying on campaign clock Day 210 with no explicit `since`)
			// - Start building new-granary (PLANNED -> BUILDING, extending due to Day 225)
			// - REMOVE mistaken-shed (correction — must NOT appear in changed_since)
			engine.sessions().advanceTime(op(), campaign, 4 * MINUTES_PER_DAY, "Day 210");
			Map<String, Object> day210Ack = wm.put(op(), campaign, map("sheet", sheet, "elements", List.of(
					map("key", "new-cot-1", "status", "STANDING"), map("key", "new-cot-2", "status", "STANDING"),
					map("key", "new-cot-3", "status", "STANDING"), map("key", "new-cot-4", "status", "STANDING"),
					map("key", "new-cot-5", "status", "STANDING"), map("key", "new-cot-6", "status", "STANDING"),
					map("key", "new-granary", "status", "BUILDING", "due", "Day 225"))));
			assertBudget(day210Ack, CartoSchema.MAX_MUTATION_REPLY_CHARS, "day 210 transitions");

			Map<String, Object> rmAck = wm.remove(op(), campaign,
					map("sheet", sheet, "keys", List.of("mistaken-shed"), "reason", "Drafting error"));
			assertBudget(rmAck, CartoSchema.MAX_MUTATION_REPLY_CHARS, "remove mistake");

			// OVERDUE_WORK cleared now that due is Day 225
			assertFalse(hasRule(checkFindings(wm, campaign, sheet), "OVERDUE_WORK"),
					"Extending due to Day 225 on Day 210 must clear OVERDUE_WORK");

			// Advance to Day 225: finish new-granary (BUILDING -> STANDING, due auto-clears)
			engine.sessions().advanceTime(op(), campaign, 15 * MINUTES_PER_DAY, "Day 225");
			wm.put(op(), campaign,
					map("sheet", sheet, "elements", List.of(map("key", "new-granary", "status", "STANDING"))));

			// Advance to Day 235: fire ruins the old barn (STANDING -> RUINED)
			engine.sessions().advanceTime(op(), campaign, 10 * MINUTES_PER_DAY, "Day 235");
			wm.put(op(), campaign, map("sheet", sheet, "elements", List.of(map("key", "barn", "status", "RUINED"))));
			// Verify completed granary does NOT re-trigger OVERDUE_WORK even well past Day 225
			assertFalse(hasRule(checkFindings(wm, campaign, sheet), "OVERDUE_WORK"),
					"Completed STANDING granary must never re-trigger OVERDUE_WORK");

			// Advance to Day 240: demolish ruined barn (RUINED -> GONE) and erect replacement new-barn on same site
			engine.sessions().advanceTime(op(), campaign, 5 * MINUTES_PER_DAY, "Day 240");
			wm.put(op(), campaign, map("sheet", sheet, "elements",
					List.of(map("key", "barn", "status", "GONE"), map("key", "new-barn", "kind", "BUILDING", "use",
							"BARN", "name", "Stone Barn", "roof", "SLATE", "status", "STANDING", "since", "Day 240",
							"replaces", "barn", "rank", 3, "origin", "ESTABLISHED", "parts",
							List.of(map("center", List.of(156.0, 137.0), "size", List.of(100, 38), "rotate", -4))))));

			List<Map<String, Object>> finalFindings = checkFindings(wm, campaign, sheet);
			List<Map<String, Object>> finalWarns = finalFindings.stream().filter(f -> "WARN".equals(f.get("level")))
					.toList();
			assertTrue(finalWarns.isEmpty(),
					"Demolishing barn to GONE and replacing with new-barn should leave 0 WARN, got: " + finalWarns);

			// --- Temporal rendering verification across 5 historical dates ---
			Path reviewDir = Path.of("target/map-visual-review/living");
			Files.createDirectories(reviewDir);

			// 1. Day 180 (accepted as "Day 180, 08:00" format too): ancient buildings stand; cots/granary/new-barn absent
			SheetRenderResponse r180 = wm.renderSheet(campaign, sheet, "PLAYER", null,
					map("format", "BOTH", "as_of", "Day 180, 08:00", "width_px", 1024), true);
			String svg180 = readExportedSvg(r180);
			assertEquals("Day 180", r180.payload().get("as_of"));
			assertTrue(svg180.contains("as it stood on Day 180"), "Expected auto dated subtitle for Day 180");
			assertTrue(svg180.contains("data-key=\"hall\""), "Undated ancient hall must appear on Day 180");
			assertTrue(svg180.contains("data-key=\"barn\""), "Undated ancient barn must appear on Day 180");
			assertFalse(svg180.contains("data-key=\"new-cot-1\""), "Cots (since Day 184) must be absent on Day 180");
			assertFalse(svg180.contains("data-key=\"new-granary\""), "Granary must be absent on Day 180");
			assertFalse(svg180.contains("data-key=\"new-barn\""), "Replacement barn must be absent on Day 180");
			writeReviewFile(reviewDir.resolve("manor-day180.png"), r180.png());

			// 2. Day 200: new-cot-1..6 are FOOTINGS (dashed 3.6 2.2), new-granary is PLANNED (omitted), barn is SOLID
			SheetRenderResponse r200 = wm.renderSheet(campaign, sheet, "PLAYER", null,
					map("format", "BOTH", "as_of", "Day 200", "width_px", 1024), true);
			String svg200 = readExportedSvg(r200);
			assertTrue(svg200.contains("as it stood on Day 200"), "Expected auto dated subtitle for Day 200");
			String cot200Group = extractElementGroup(svg200, "new-cot-1");
			assertNotNull(cot200Group, "new-cot-1 must be drawn on Day 200");
			assertTrue(cot200Group.contains("stroke-dasharray=\"3.6 2.2\""),
					"new-cot-1 must render dashed FOOTINGS on Day 200: " + cot200Group);
			assertFalse(svg200.contains("data-key=\"new-granary\""), "PLANNED granary must be omitted on Day 200");
			String barn200Group = extractElementGroup(svg200, "barn");
			assertNotNull(barn200Group, "barn must stand on Day 200");
			assertFalse(barn200Group.contains("stroke-dasharray="),
					"barn must render solid STANDING on Day 200: " + barn200Group);
			writeReviewFile(reviewDir.resolve("manor-day200.png"), r200.png());

			// 3. Day 215 (integer day format): new-cot-1..6 are STANDING (solid!), new-granary is BUILDING (dashed 4.8 2.4)
			SheetRenderResponse r215 = wm.renderSheet(campaign, sheet, "PLAYER", null,
					map("format", "BOTH", "as_of", 215, "width_px", 1024), true);
			String svg215 = readExportedSvg(r215);
			assertTrue(svg215.contains("as it stood on Day 215"));
			String cot215Group = extractElementGroup(svg215, "new-cot-1");
			assertNotNull(cot215Group, "new-cot-1 must be drawn on Day 215");
			assertFalse(cot215Group.contains("stroke-dasharray="),
					"new-cot-1 must render solid STANDING on Day 215: " + cot215Group);
			String granary215Group = extractElementGroup(svg215, "new-granary");
			assertNotNull(granary215Group, "new-granary must be drawn under construction on Day 215");
			assertTrue(granary215Group.contains("stroke-dasharray=\"4.8 2.4\""),
					"new-granary must render BUILDING scaffolding dashes on Day 215: " + granary215Group);
			writeReviewFile(reviewDir.resolve("manor-day215.png"), r215.png());

			// 4. Day 237: barn is RUINED (broken outline 5.0 2.4 2.0 2.4), new-granary is STANDING (solid)
			SheetRenderResponse r237 = wm.renderSheet(campaign, sheet, "PLAYER", null,
					map("format", "BOTH", "as_of", "Day 237", "width_px", 1024), true);
			String svg237 = readExportedSvg(r237);
			String barn237Group = extractElementGroup(svg237, "barn");
			assertNotNull(barn237Group, "barn must appear RUINED on Day 237");
			assertTrue(barn237Group.contains("stroke-dasharray=\"5 2.4 2 2.4\""),
					"barn must render broken RUINED outline on Day 237: " + barn237Group);
			String granary237Group = extractElementGroup(svg237, "new-granary");
			assertNotNull(granary237Group);
			assertFalse(granary237Group.contains("stroke-dasharray="),
					"new-granary must render solid STANDING on Day 237");
			writeReviewFile(reviewDir.resolve("manor-day237.png"), r237.png());

			// 5. Day 242: old barn is GONE (omitted), new-barn is STANDING (solid)
			SheetRenderResponse r242 = wm.renderSheet(campaign, sheet, "PLAYER", null,
					map("format", "BOTH", "as_of", "Day 242", "width_px", 1024), true);
			String svg242 = readExportedSvg(r242);
			assertFalse(svg242.contains("data-key=\"barn\""), "GONE barn must be omitted on Day 242");
			String newBarn242 = extractElementGroup(svg242, "new-barn");
			assertNotNull(newBarn242, "Replacement new-barn must stand on Day 242");
			assertFalse(newBarn242.contains("stroke-dasharray="), "new-barn must render solid on Day 242");
			writeReviewFile(reviewDir.resolve("manor-day242.png"), r242.png());

			// Distinct export filenames for different as_of dates
			@SuppressWarnings("unchecked")
			String path200 = (String) ((Map<String, Object>) r200.payload().get("svg")).get("path");
			@SuppressWarnings("unchecked")
			String path215 = (String) ((Map<String, Object>) r215.payload().get("svg")).get("path");
			assertNotEquals(path200, path215, "Different as_of dates must write distinct SVG export files");

			// --- GET {changed_since} verification: GONE present, REMOVE absent, untouched ancient absent ---
			Map<String, Object> diff = wm.get(campaign, map("sheet", sheet, "changed_since", "Day 210"));
			assertBudget(diff, CartoSchema.MAX_READ_PAGE_CHARS, "GET changed_since");
			assertEquals("Day 210", diff.get("changed_since"));
			@SuppressWarnings("unchecked")
			List<Map<String, Object>> changedEls = (List<Map<String, Object>>) diff.get("elements");
			Map<String, Map<String, Object>> changedByKey = new LinkedHashMap<>();
			for (Map<String, Object> e : changedEls) {
				changedByKey.put((String) e.get("key"), e);
			}
			assertTrue(changedByKey.containsKey("new-cot-1"), "Completed cot must appear in changed_since Day 210");
			assertTrue(changedByKey.containsKey("new-granary"), "Granary must appear in changed_since Day 210");
			assertTrue(changedByKey.containsKey("barn"), "GONE barn must appear in changed_since Day 210");
			assertEquals("GONE", changedByKey.get("barn").get("status"));
			assertTrue(changedByKey.containsKey("new-barn"),
					"Replacement new-barn must appear in changed_since Day 210");
			assertFalse(changedByKey.containsKey("mistaken-shed"),
					"REMOVE'd correction must NEVER appear in changed_since");
			assertFalse(changedByKey.containsKey("hall"),
					"Untouched Day-1 hall must not appear in changed_since Day 210");
			assertNotNull(changedByKey.get("barn").get("changes"), "changed_since entries must include change history");
		}
	}

	@Test
	void builtOnOccupiedUndatedChangeDrawingStalePopulationHistoryAndCheckpointRewind() throws Exception {
		try (Engine engine = engine(tempDb("living-checks"))) {
			String campaign = committedCampaign(engine);
			engine.sessions().bootstrap(op(), campaign, null);
			WorldMapService wm = engine.worldMaps();

			// Create Country -> Settlement -> Site hierarchy
			String regionRef = (String) engine.world()
					.materialize(op(), campaign, null, map("name", "Oakhaven Shire", "kind", "REGION"), "GM")
					.get("ref");
			String townRef = (String) engine.world().materialize(op(), campaign, null,
					map("name", "Oakhaven", "kind", "SETTLEMENT", "parent", regionRef, "population", 1200), "GM")
					.get("ref");
			String villageRef = (String) engine.world().materialize(op(), campaign, null,
					map("name", "Millbrook", "kind", "SETTLEMENT", "parent", regionRef, "population", 250), "GM")
					.get("ref");
			// Create a road connection between Oakhaven and Millbrook
			Map<String, Object> matConn = engine.world().materialize(op(), campaign, townRef, map("extend", true,
					"connections", List.of(map("to", villageRef, "kind", "ROAD", "distance_miles", 8))), "GM");
			assertNotNull(matConn);
			long connId = engine.db()
					.read(tx -> tx.queryOne(
							"SELECT id FROM location_connection WHERE campaign_id = ? ORDER BY id DESC LIMIT 1",
							Ref.id(campaign, Ref.CAMPAIGN)).orElseThrow().id());
			String connRef = Ref.of(Ref.CONNECTION, connId);

			// 1. Country sheet on Day 1
			String countrySheet = (String) wm.sheet(op(), campaign,
					map("location_ref", regionRef, "scale", "COUNTRY", "unit", "MILE", "origin", townRef, "extent",
							map("west", -20, "east", 20, "south", -15, "north", 15), "title",
							map("text", "Oakhaven Shire"), "status", "LIVE"))
					.get("sheet");
			wm.put(op(), campaign,
					map("sheet", countrySheet, "elements", List.of(
							map("key", "oakhaven", "kind", "TOWN", "name", "Oakhaven", "location_ref", townRef,
									"population", 1200, "at", List.of(0, 0), "origin", "ESTABLISHED"),
							map("key", "millbrook", "kind", "VILLAGE", "name", "Millbrook", "location_ref", villageRef,
									"population", 250, "at", List.of(8, 0), "origin", "ESTABLISHED"),
							map("key", "mill-road", "kind", "ROAD", "name", "Mill Road", "connection_ref", connRef,
									"via", List.of("oakhaven", "millbrook"), "origin", "ESTABLISHED"))));

			// 2. Site sheet for Oakhaven keep on Day 1
			String siteSheet = (String) wm.sheet(op(), campaign,
					map("location_ref", townRef, "scale", "SITE", "unit", "FOOT", "origin", "old-mill", "extent",
							map("west", -200, "east", 200, "south", -150, "north", 150), "title",
							map("text", "Oakhaven Yard"), "status", "LIVE"))
					.get("sheet");
			wm.put(op(), campaign,
					map("sheet", siteSheet, "elements",
							List.of(map("key", "old-mill", "kind", "BUILDING", "use", "MILL", "name", "Old Mill",
									"roof", "THATCH", "origin", "ESTABLISHED", "rect",
									map("center", List.of(0, 0), "size", List.of(40, 28), "rotate", 0)))));

			// --- UNDATED_CHANGE & BUILT_ON_OCCUPIED ---
			// Add a PLANNED new mill on top of standing old-mill WITHOUT `since`
			wm.put(op(), campaign, map("sheet", siteSheet, "elements",
					List.of(map("key", "stone-mill", "kind", "BUILDING", "use", "MILL", "name", "Stone Mill", "roof",
							"SLATE", "status", "PLANNED", "replaces", "old-mill", "origin", "ESTABLISHED", "rect",
							map("center", List.of(0, 0), "size", List.of(44, 30), "rotate", 0)))));

			List<Map<String, Object>> siteFindings = checkFindings(wm, campaign, siteSheet);
			assertTrue(hasRuleWithLevel(siteFindings, "BUILT_ON_OCCUPIED", "WARN"),
					"Planned replacement on standing old-mill must fire BUILT_ON_OCCUPIED WARN: " + siteFindings);
			assertFalse(hasRule(siteFindings, "BUILDING_OVERLAP"),
					"BUILT_ON_OCCUPIED pair must not duplicate as BUILDING_OVERLAP: " + siteFindings);
			assertTrue(hasRuleWithLevel(siteFindings, "UNDATED_CHANGE", "NOTE"),
					"PLANNED element with replaces and no since must fire UNDATED_CHANGE NOTE: " + siteFindings);

			// Also test geometric BUILT_ON_OCCUPIED (FOOTINGS overlapping standing building WITHOUT `replaces`)
			wm.put(op(), campaign,
					map("sheet", siteSheet, "elements",
							List.of(map("key", "clash-shed", "kind", "BUILDING", "use", "OTHER", "name", "Clash Shed",
									"roof", "THATCH", "status", "FOOTINGS", "since", "Day 10", "origin", "INVENTED",
									"rect", map("center", List.of(5, 0), "size", List.of(26, 20), "rotate", 0)))));
			List<Map<String, Object>> clashFindings = checkFindings(wm, campaign, siteSheet);
			assertTrue(
					clashFindings.stream()
							.anyMatch(f -> "BUILT_ON_OCCUPIED".equals(f.get("rule"))
									&& f.get("keys").toString().contains("clash-shed")),
					"FOOTINGS overlapping standing old-mill must fire geometric BUILT_ON_OCCUPIED: " + clashFindings);

			// Remove clash-shed, demolish old-mill (GONE since Day 20), date stone-mill -> clears both!
			wm.remove(op(), campaign, map("sheet", siteSheet, "keys", List.of("clash-shed")));
			engine.sessions().advanceTime(op(), campaign, 19 * MINUTES_PER_DAY, "Day 20");
			wm.put(op(), campaign,
					map("sheet", siteSheet, "elements",
							List.of(map("key", "old-mill", "status", "GONE", "since", "Day 20"),
									map("key", "stone-mill", "status", "STANDING", "since", "Day 20"))));
			List<Map<String, Object>> clearedSite = checkFindings(wm, campaign, siteSheet);
			assertFalse(hasRule(clearedSite, "BUILT_ON_OCCUPIED"),
					"Demolishing old-mill to GONE must clear BUILT_ON_OCCUPIED: " + clearedSite);
			assertFalse(hasRule(clearedSite, "UNDATED_CHANGE"),
					"Dating both elements to Day 20 must clear UNDATED_CHANGE: " + clearedSite);

			// --- DRAWING_STALE (all 3 triggers) ---
			// Trigger C: Child siteSheet was updated on Day 20 while countrySheet's last history row was Day 1!
			List<Map<String, Object>> countryAfterChild = checkFindings(wm, campaign, countrySheet);
			assertTrue(
					countryAfterChild.stream()
							.anyMatch(f -> "DRAWING_STALE".equals(f.get("rule"))
									&& f.get("message").toString().contains("Child sheet")),
					"Updating child sheet on Day 20 must trigger DRAWING_STALE on parent sheet: " + countryAfterChild);

			// Trigger A: Update Oakhaven's campaign population fact to 1500 -> DRAWING_STALE on oakhaven
			engine.world().materialize(op(), campaign, townRef, map("extend", true, "population", 1500), "GM");
			// Trigger B: Mark Mill Road connection DESTROYED -> DRAWING_STALE on mill-road
			engine.db().mutate(se.hirt.mcp.rpg.persistence.Database.Mutation.of("test_destroy_conn",
					Ref.id(campaign, Ref.CAMPAIGN), op(), "GM", map("conn", connId)), tx -> {
						tx.update("location_connection", connId,
								map("state_json", Json.write(map("state", "DESTROYED"))));
						return map("ok", true);
					});
			List<Map<String, Object>> staleFindings = checkFindings(wm, campaign, countrySheet);
			assertTrue(
					staleFindings.stream()
							.anyMatch(f -> "DRAWING_STALE".equals(f.get("rule"))
									&& f.get("message").toString().contains("population 1500")),
					"Population fact drift must trigger DRAWING_STALE: " + staleFindings);
			assertTrue(
					staleFindings.stream()
							.anyMatch(f -> "DRAWING_STALE".equals(f.get("rule"))
									&& f.get("message").toString().contains("DESTROYED")),
					"Destroyed campaign connection must trigger DRAWING_STALE: " + staleFindings);

			// Update oakhaven population on Day 20 (1200 -> 1500) and mark mill-road RUINED -> clears all DRAWING_STALE!
			// Also capture a checkpoint BEFORE the Day 20 country update to verify history rewind!
			String cpRef = (String) engine.checkpoints().create(op(), campaign, "before-growth").get("checkpoint");
			wm.put(op(), campaign,
					map("sheet", countrySheet, "elements", List.of(map("key", "oakhaven", "population", 1500),
							map("key", "mill-road", "status", "RUINED", "since", "Day 20"))));
			List<Map<String, Object>> refreshedCountry = checkFindings(wm, campaign, countrySheet);
			assertFalse(hasRule(refreshedCountry, "DRAWING_STALE"),
					"Updating population, road status, and parent timestamp must clear all DRAWING_STALE: "
							+ refreshedCountry);

			// Verify dated population intervals via CartoChecker.resolve(..., asOfDay)
			long countryId = Ref.id(countrySheet, Ref.SHEET);
			ResolvedSheet day10 = engine.db()
					.read(tx -> CartoChecker.resolve(tx, tx.get("world_sheet", countryId), 10));
			ResolvedSheet day25 = engine.db()
					.read(tx -> CartoChecker.resolve(tx, tx.get("world_sheet", countryId), 25));
			ElementModel oak10 = day10.byKey.get("oakhaven");
			ElementModel oak25 = day25.byKey.get("oakhaven");
			assertEquals(1200, oak10.population, "Oakhaven population as of Day 10 must be 1200");
			assertEquals(1500, oak25.population, "Oakhaven population as of Day 25 must be 1500");

			// Verify GET changed_since reports POPULATION change
			Map<String, Object> countryDiff = wm.get(campaign, map("sheet", countrySheet, "changed_since", "Day 15"));
			assertTrue(Json.write(countryDiff).contains("\"change_kind\":\"POPULATION\""),
					"changed_since must include POPULATION change record: " + countryDiff);

			// Verify checkpoint restore rewinds world_element AND world_element_history cleanly!
			engine.checkpoints().restore(op(), campaign, cpRef, "rewind growth");
			ResolvedSheet afterRewind = engine.db()
					.read(tx -> CartoChecker.resolve(tx, tx.get("world_sheet", countryId), 25));
			assertEquals(1200, afterRewind.byKey.get("oakhaven").population,
					"Restoring checkpoint must rewind population history back to 1200");
			assertEquals("STANDING", afterRewind.byKey.get("mill-road").status,
					"Restoring checkpoint must rewind mill-road status back to STANDING");
		}
	}

	private static List<Map<String, Object>> checkFindings(WorldMapService wm, String campaign, String sheet) {
		Map<String, Object> check = wm.check(campaign, map("sheet", sheet));
		assertBudget(check, CartoSchema.MAX_READ_PAGE_CHARS, "CHECK");
		@SuppressWarnings("unchecked")
		List<Map<String, Object>> findings = (List<Map<String, Object>>) check.get("findings");
		return findings;
	}

	private static boolean hasRule(List<Map<String, Object>> findings, String rule) {
		return findings.stream().anyMatch(f -> rule.equals(f.get("rule")));
	}

	private static boolean hasRuleWithLevel(List<Map<String, Object>> findings, String rule, String level) {
		return findings.stream().anyMatch(f -> rule.equals(f.get("rule")) && level.equals(f.get("level")));
	}

	@SuppressWarnings("unchecked")
	private static String readExportedSvg(SheetRenderResponse resp) throws Exception {
		Map<String, Object> svgInfo = (Map<String, Object>) resp.payload().get("svg");
		assertNotNull(svgInfo, "Expected svg info in render payload: " + resp.payload());
		return Files.readString(Path.of((String) svgInfo.get("path")), StandardCharsets.UTF_8);
	}

	private static String extractElementGroup(String svg, String elementKey) {
		String marker = "data-key=\"" + elementKey + "\"";
		int idx = svg.indexOf(marker);
		if (idx < 0) {
			return null;
		}
		int start = svg.lastIndexOf("<g", idx);
		int end = svg.indexOf("</g>", idx);
		if (start < 0 || end < 0) {
			return null;
		}
		return svg.substring(start, end + 4);
	}

	private static void assertBudget(Map<String, Object> reply, int maxChars, String label) {
		int len = Json.write(reply).length();
		assertTrue(len <= maxChars, label + " exceeded budget: " + len + " > " + maxChars + " chars");
	}

	private static void writeReviewFile(Path path, byte[] bytes) throws Exception {
		try {
			Files.write(path, bytes);
		} catch (java.nio.file.FileSystemException locked) {
			System.out.println("Skipped overwriting locked review file " + path + ": " + locked.getMessage());
		}
	}
}
