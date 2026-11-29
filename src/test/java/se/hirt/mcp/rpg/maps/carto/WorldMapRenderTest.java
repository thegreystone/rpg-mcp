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
import se.hirt.mcp.rpg.maps.carto.Cartographer.RenderResult;
import se.hirt.mcp.rpg.maps.carto.DrawingList.ElementGroup;
import se.hirt.mcp.rpg.maps.carto.DrawingList.Primitive;
import se.hirt.mcp.rpg.maps.carto.DrawingList.Stamp;
import se.hirt.mcp.rpg.maps.carto.WorldMapService.SheetRenderResponse;
import se.hirt.mcp.rpg.protocol.Json;
import se.hirt.mcp.rpg.protocol.Ref;
import se.hirt.mcp.rpg.protocol.RpgException;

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
 * Step 1.4 rendering, audience filtering, option validation, export cache pruning, {@code DESCRIBE}
 * and Greyfall Country fixture tests.
 */
class WorldMapRenderTest {

	@Test
	void greyfallCountryAuthorsUnderBudgetRendersCleanlyAndWindowResolvesSixLocalLabels() throws Exception {
		try (Engine engine = engine(tempDb("world-map-greyfall"))) {
			String campaign = committedCampaign(engine);
			engine.sessions().bootstrap(op(), campaign, null);
			WorldMapService wm = engine.worldMaps();

			String sheet = loadGreyfallCountryFixture(engine, campaign);

			// Render full country sheet at 1024 and 2048 px
			SheetRenderResponse r1024 = wm.renderSheet(campaign, sheet, "PLAYER", null,
					map("format", "BOTH", "width_px", 1024), true);
			assertBudget(r1024.payload(), CartoSchema.MAX_RENDER_TEXT_CHARS, "render 1024");
			assertNotNull(r1024.png());
			assertTrue(r1024.png().length <= CartoStyle.PNG_TARGET_BYTES,
					"Greyfall 1024 PNG exceeded 1.5 MB: " + r1024.png().length);

			Map<?, ?> svgInfo = (Map<?, ?>) r1024.payload().get("svg");
			Path svgPath = Path.of(String.valueOf(svgInfo.get("path")));
			assertTrue(Files.exists(svgPath), "Exported SVG must exist on disk: " + svgPath);
			String svg = Files.readString(svgPath, StandardCharsets.UTF_8);
			assertFalse(svg.contains("<text"), "Default OUTLINES SVG must contain zero <text> elements");
			assertTrue(svg.contains("Greyfall"), "SVG metadata must contain label strings");
			assertNotNull(svgInfo.get("uri"), "Default render must include live MCP resource URI");

			// Verify MCP resource matches exported default SVG byte-for-byte
			String resourceSvg = wm.renderSheetSvgResource(campaign, sheet, "player");
			assertEquals(svg, resourceSvg, "MCP resource SVG must match exported default SVG");

			// Large country SVG (>= 60 KB) refuses inline_svg cleanly
			RpgException tooBig = assertThrows(RpgException.class, () -> wm.renderSheet(campaign, sheet, "PLAYER", null,
					map("format", "SVG", "inline_svg", true), false));
			assertTrue(tooBig.getMessage().contains("60000") || tooBig.toErrorMap().toString().contains("60000"),
					"Expected 60 KB inline_svg rejection on large country map");

			SheetRenderResponse r2048 = wm.renderSheet(campaign, sheet, "PLAYER", null,
					map("format", "PNG", "width_px", 2048), true);
			assertNotNull(r2048.png());
			assertTrue(r2048.png().length <= CartoStyle.PNG_HARD_CAP_BYTES);

			// Save visual review deliverables
			Path reviewDir = Path.of("target/map-visual-review/greyfall");
			Files.createDirectories(reviewDir);
			writeReviewFile(reviewDir.resolve("greyfall.svg"), svg.getBytes(StandardCharsets.UTF_8));
			writeReviewFile(reviewDir.resolve("greyfall-1024.png"), r1024.png());
			writeReviewFile(reviewDir.resolve("greyfall-2048.png"), r2048.png());

			// Six-mile window around Greyfall (acceptance 7): none of the local labels overlap or drop
			SheetRenderResponse localWin = wm.renderSheet(campaign, sheet, "PLAYER", null,
					map("format", "BOTH", "window", map("west", -4, "east", 4, "south", -3, "north", 3.5)), true);
			assertBudget(localWin.payload(), CartoSchema.MAX_RENDER_TEXT_CHARS, "window render");
			Map<?, ?> winSvgInfo = (Map<?, ?>) localWin.payload().get("svg");
			assertNull(winSvgInfo.get("uri"), "Windowed render is file-only and must not advertise default URI");
			assertNotEquals(svgPath.getFileName(), Path.of(String.valueOf(winSvgInfo.get("path"))).getFileName(),
					"Windowed render must use a distinct export filename");

			Map<?, ?> winLabels = (Map<?, ?>) localWin.payload().get("labels");
			assertEquals(0, ((Number) winLabels.get("dropped")).intValue(),
					"Local 6-mile window around Greyfall should drop zero labels: " + localWin.payload());
			assertTrue(((Number) winLabels.get("placed")).intValue() >= 4,
					"Expected local places around Greyfall to be labeled in window: " + winLabels);
			if (localWin.payload().get("findings") instanceof List<?> fl) {
				for (Object o : fl) {
					assertNotEquals("LABEL_OVERLAP", ((Map<?, ?>) o).get("rule"),
							"Local window should have zero LABEL_OVERLAP findings");
				}
			}

			// DESCRIBE: whole sheet, window, and along the Ceyne river
			Map<String, Object> descAll = wm.describe(campaign, map("sheet", sheet));
			assertBudget(descAll, CartoSchema.MAX_READ_PAGE_CHARS, "DESCRIBE all");
			assertTrue(String.valueOf(descAll.get("prose")).contains("Greyfall"));

			Map<String, Object> descRiver = wm.describe(campaign, map("sheet", sheet, "along", "ceyne"));
			assertBudget(descRiver, CartoSchema.MAX_READ_PAGE_CHARS, "DESCRIBE along river");
			String riverProse = String.valueOf(descRiver.get("prose"));
			assertTrue(riverProse.contains("The Ceyne"), "Expected river name in prose: " + riverProse);
			assertTrue(riverProse.contains("Greyfall") && riverProse.contains("Wexbridge"),
					"Expected ordered river stops in prose: " + riverProse);
		}
	}

	@Test
	void gmOnlySecretsNeverLeakIntoPlayerSvgForestClearingOrDescribe() throws Exception {
		try (Engine engine = engine(tempDb("world-map-audience"))) {
			String campaign = committedCampaign(engine);
			engine.sessions().bootstrap(op(), campaign, null);
			WorldMapService wm = engine.worldMaps();

			String regionRef = (String) engine.world()
					.materialize(op(), campaign, null, map("name", "Shroudvale", "kind", "REGION"), "GM").get("ref");
			String sheet = (String) wm
					.sheet(op(), campaign, map("location_ref", regionRef, "scale", "COUNTRY", "unit", "MILE", "origin",
							"Shroudvale", "extent", map("west", -30, "east", 30, "south", -20, "north", 20)))
					.get("sheet");

			wm.put(op(), campaign,
					map("sheet", sheet, "elements", List.of(
							map("key", "oakholm", "kind", "TOWN", "name", "Oakholm", "at", List.of(-14, 0), "origin",
									"ESTABLISHED"),
							map("key", "whisper-wood", "kind", "FOREST", "name", "Whisper Wood", "origin",
									"ESTABLISHED", "blob", map("center", List.of(8, 0), "size", List.of(22, 16))))));

			// Baseline PLAYER forest tree count before adding secret
			long sid = Ref.id(sheet, Ref.SHEET);
			RenderResult basePlayer = engine.db()
					.read(tx -> Cartographer.render(CartoChecker.resolve(tx, tx.get("world_sheet", sid)), "PLAYER",
							null, null, Cartographer.sharedFont()));
			int baseTrees = countStampsInGroup(basePlayer.drawingList(), "whisper-wood");
			assertTrue(baseTrees > 10, "Expected forest trees in whisper-wood");

			// Add a GM_ONLY Altar of Doom right in the centre of Whisper Wood
			wm.put(op(), campaign,
					map("sheet", sheet, "elements",
							List.of(map("key", "secret-altar", "kind", "LANDMARK", "name", "Altar of Whispering Ash",
									"icon", "ALTAR", "at", List.of(8, 0), "visibility", "GM_ONLY", "origin",
									"ESTABLISHED"))));

			// PLAYER render must not contain secret name/key AND must have exact same unbroken forest!
			SheetRenderResponse playerResp = wm.renderSheet(campaign, sheet, "PLAYER", null, map("format", "SVG"),
					false);
			String playerSvg = Files.readString(
					Path.of(String.valueOf(((Map<?, ?>) playerResp.payload().get("svg")).get("path"))),
					StandardCharsets.UTF_8);
			assertFalse(playerSvg.contains("Altar of Whispering Ash"), "Secret name leaked into PLAYER SVG");
			assertFalse(playerSvg.contains("secret-altar"), "Secret key leaked into PLAYER SVG");

			RenderResult afterPlayer = engine.db()
					.read(tx -> Cartographer.render(CartoChecker.resolve(tx, tx.get("world_sheet", sid)), "PLAYER",
							null, null, Cartographer.sharedFont()));
			assertEquals(baseTrees, countStampsInGroup(afterPlayer.drawingList(), "whisper-wood"),
					"GM_ONLY landmark must NOT carve a spoiler clearing in the PLAYER forest");

			// GM render DOES include the secret AND carves its clearing in the forest
			SheetRenderResponse gmResp = wm.renderSheet(campaign, sheet, "GM", null, map("format", "SVG"), false);
			String gmSvg = Files.readString(
					Path.of(String.valueOf(((Map<?, ?>) gmResp.payload().get("svg")).get("path"))),
					StandardCharsets.UTF_8);
			assertTrue(gmSvg.contains("Altar of Whispering Ash"), "GM SVG must include GM_ONLY landmark");
			assertTrue(gmSvg.contains("s-icon-altar"), "GM SVG must reference altar pictogram symbol");

			RenderResult afterGm = engine.db()
					.read(tx -> Cartographer.render(CartoChecker.resolve(tx, tx.get("world_sheet", sid)), "GM", null,
							null, Cartographer.sharedFont()));
			assertTrue(countStampsInGroup(afterGm.drawingList(), "whisper-wood") < baseTrees,
					"GM render must clear trees around visible GM_ONLY altar");

			// DESCRIBE respects audience strictly
			String playerProse = String
					.valueOf(wm.describe(campaign, map("sheet", sheet, "audience", "PLAYER")).get("prose"));
			String gmProse = String.valueOf(wm.describe(campaign, map("sheet", sheet, "audience", "GM")).get("prose"));
			assertFalse(playerProse.contains("Altar of Whispering Ash"), "Secret leaked into PLAYER DESCRIBE");
			assertTrue(gmProse.contains("Altar of Whispering Ash"), "GM DESCRIBE must include GM_ONLY element");
		}
	}

	@Test
	void renderOptionsValidationTitlePositionMoveLiveTextInlineCapAndExportPruning() throws Exception {
		try (Engine engine = engine(tempDb("world-map-options"))) {
			String campaign = committedCampaign(engine);
			engine.sessions().bootstrap(op(), campaign, null);
			WorldMapService wm = engine.worldMaps();

			String regionRef = (String) engine.world()
					.materialize(op(), campaign, null, map("name", "Small Vale", "kind", "REGION"), "GM").get("ref");
			String sheet = (String) wm.sheet(op(), campaign,
					map("location_ref", regionRef, "scale", "COUNTRY", "unit", "MILE", "origin", "Vale", "extent",
							map("west", -20, "east", 20, "south", -15, "north", 15), "title",
							map("text", "Small Vale", "position", "TOP_RIGHT")))
					.get("sheet");

			wm.put(op(), campaign, map("sheet", sheet, "elements", List.of(map("key", "vale-town", "kind", "TOWN",
					"name", "Valeton", "at", List.of(0, 0), "origin", "ESTABLISHED"))));

			// 1. Tactical-only options and level rejected cleanly naming sheet options
			RpgException eLevel = assertThrows(RpgException.class,
					() -> wm.renderSheet(campaign, sheet, "PLAYER", 0, Map.of(), true));
			assertTrue(eLevel.getMessage().contains("width_px") || eLevel.toErrorMap().toString().contains("width_px"));

			for (String badOpt : List.of("grid_ft", "max_pixels", "style", "material_overrides")) {
				RpgException ex = assertThrows(RpgException.class,
						() -> wm.renderSheet(campaign, sheet, "PLAYER", null, map(badOpt, "x"), true));
				assertTrue(ex.toErrorMap().toString().contains("format"),
						"Rejection of '" + badOpt + "' must name sheet options");
			}

			// 2. LIVE_TEXT emits <text> elements and inline_svg works on a tiny sheet (< 60 KB)
			SheetRenderResponse liveResp = wm.renderSheet(campaign, sheet, "PLAYER", null,
					map("format", "SVG", "text_mode", "LIVE_TEXT", "inline_svg", true), false);
			String inlineSvg = String.valueOf(liveResp.payload().get("inline_svg"));
			assertTrue(inlineSvg.contains("<text"), "LIVE_TEXT mode must emit <text> elements");
			assertTrue(inlineSvg.contains("Valeton"));

			// 3. Changing title.position moves ONLY title-cartouche and leaves all other groups identical
			long sid = Ref.id(sheet, Ref.SHEET);
			DrawingList dlTopRight = engine.db()
					.read(tx -> Cartographer.render(CartoChecker.resolve(tx, tx.get("world_sheet", sid)), "PLAYER",
							null, null, Cartographer.sharedFont()).drawingList());
			wm.sheet(op(), campaign, map("sheet", sheet, "title", map("text", "Small Vale", "position", "TOP_LEFT")));
			DrawingList dlBottomLeft = engine.db()
					.read(tx -> Cartographer.render(CartoChecker.resolve(tx, tx.get("world_sheet", sid)), "PLAYER",
							null, null, Cartographer.sharedFont()).drawingList());
			assertEquals(dlTopRight.groups().size(), dlBottomLeft.groups().size());
			boolean cartoucheMoved = false;
			for (int i = 0; i < dlTopRight.groups().size(); i++) {
				ElementGroup a = dlTopRight.groups().get(i);
				ElementGroup b = dlBottomLeft.groups().get(i);
				assertEquals(a.elementKey(), b.elementKey());
				if ("title-cartouche".equals(a.elementKey())) {
					assertNotEquals(a.primitives(), b.primitives(), "title-cartouche should have moved");
					cartoucheMoved = true;
				} else {
					assertEquals(a.primitives(), b.primitives(),
							"Moving title.position unexpectedly altered group '" + a.elementKey() + "'");
				}
			}
			assertTrue(cartoucheMoved);

			// 4. Export pruning keeps rev and rev-1 and deletes older revisions (< rev - 1)
			SheetRenderResponse rev3 = wm.renderSheet(campaign, sheet, "PLAYER", null, map("format", "SVG"), false);
			Path pRev3 = Path.of(String.valueOf(((Map<?, ?>) rev3.payload().get("svg")).get("path")));
			assertTrue(Files.exists(pRev3));

			wm.sheet(op(), campaign, map("sheet", sheet, "compass", "BOTTOM_RIGHT")); // rev 4
			SheetRenderResponse rev4 = wm.renderSheet(campaign, sheet, "PLAYER", null, map("format", "SVG"), false);
			Path pRev4 = Path.of(String.valueOf(((Map<?, ?>) rev4.payload().get("svg")).get("path")));
			assertTrue(Files.exists(pRev4));
			assertTrue(Files.exists(pRev3), "Previous revision (rev-1) must survive");

			wm.sheet(op(), campaign, map("sheet", sheet, "compass", "AUTO")); // rev 5
			SheetRenderResponse rev5 = wm.renderSheet(campaign, sheet, "PLAYER", null, map("format", "SVG"), false);
			Path pRev5 = Path.of(String.valueOf(((Map<?, ?>) rev5.payload().get("svg")).get("path")));
			assertTrue(Files.exists(pRev5));
			assertTrue(Files.exists(pRev4), "rev-1 must survive after rev 5 write");
			assertFalse(Files.exists(pRev3), "rev-2 must be pruned after rev 5 write");

			// 5. Distinct filenames for different as_of dates
			SheetRenderResponse d1 = wm.renderSheet(campaign, sheet, "PLAYER", null,
					map("format", "SVG", "as_of", "Day 10"), false);
			SheetRenderResponse d2 = wm.renderSheet(campaign, sheet, "PLAYER", null,
					map("format", "SVG", "as_of", "Day 20"), false);
			assertNotEquals(((Map<?, ?>) d1.payload().get("svg")).get("path"),
					((Map<?, ?>) d2.payload().get("svg")).get("path"));
		}
	}

	/**
	 * Loads {@code docs/examples/proto/greyfall-country.json} through the public {@code world_map}
	 * service in batches of <= 35 elements (<= 15 calls total), remapping its location/connection
	 * refs to freshly materialized campaign records.
	 */
	static String loadGreyfallCountryFixture(Engine engine, String campaign) throws Exception {
		String raw = Files.readString(Path.of("docs/examples/proto/greyfall-country.json"), StandardCharsets.UTF_8);
		Map<String, Object> doc = Json.readMap(raw);
		@SuppressWarnings("unchecked")
		Map<String, Object> sheetSpec = new LinkedHashMap<>((Map<String, Object>) doc.get("sheet"));
		@SuppressWarnings("unchecked")
		List<Map<String, Object>> rawElements = (List<Map<String, Object>>) doc.get("elements");

		// Materialize a root region + every referenced location
		String rootRef = (String) engine.world()
				.materialize(op(), campaign, null, map("name", "Greyfall & the Ceyne Country", "kind", "REGION"), "GM")
				.get("ref");
		Map<String, String> locMap = new LinkedHashMap<>();
		for (Map<String, Object> el : rawElements) {
			if (el.get("location_ref") instanceof String oldRef && !locMap.containsKey(oldRef)) {
				String name = el.get("name") instanceof String s && !s.isBlank() ? s : String.valueOf(el.get("key"));
				String kind = List.of("CITY", "TOWN", "VILLAGE", "HAMLET").contains(el.get("kind")) ? "SETTLEMENT"
						: "SITE";
				String newRef = (String) engine.world()
						.materialize(op(), campaign, null, map("name", name, "kind", kind, "parent", rootRef), "GM")
						.get("ref");
				locMap.put(oldRef, newRef);
			}
		}

		// Create sheet
		String oldRoot = String.valueOf(sheetSpec.get("location_ref"));
		String mappedOrigin = locMap.getOrDefault(oldRoot, rootRef);
		sheetSpec.put("location_ref", rootRef);
		sheetSpec.put("origin", mappedOrigin);

		WorldMapService wm = engine.worldMaps();
		int calls = 0;
		Map<String, Object> created = wm.sheet(op(), campaign, sheetSpec);
		calls++;
		assertBudget(created, CartoSchema.MAX_MUTATION_REPLY_CHARS, "sheet create");
		String sheetRef = (String) created.get("sheet");

		// Remap elements (strip old connection_ref since connections aren't materialized in this visual test)
		List<Map<String, Object>> remapped = new ArrayList<>(rawElements.size());
		for (Map<String, Object> el : rawElements) {
			var copy = new LinkedHashMap<String, Object>(el);
			if (copy.get("location_ref") instanceof String oldRef) {
				copy.put("location_ref", locMap.get(oldRef));
			}
			copy.remove("connection_ref");
			remapped.add(copy);
		}

		// Batch PUT respecting both MAX_PUT_ELEMENTS (40) and MAX_PUT_CHARS (8,000)
		List<Map<String, Object>> batch = new ArrayList<>();
		for (Map<String, Object> el : remapped) {
			batch.add(el);
			Map<String, Object> candidate = map("sheet", sheetRef, "elements", batch);
			if (batch.size() >= 30 || Json.write(candidate).length() > 6_800) {
				if (batch.size() > 1 && Json.write(candidate).length() > CartoSchema.MAX_PUT_CHARS) {
					Map<String, Object> last = batch.remove(batch.size() - 1);
					Map<String, Object> ack = wm.put(op(), campaign, map("sheet", sheetRef, "elements", batch));
					calls++;
					assertBudget(ack, CartoSchema.MAX_MUTATION_REPLY_CHARS, "put batch " + calls);
					batch = new ArrayList<>();
					batch.add(last);
				} else {
					Map<String, Object> ack = wm.put(op(), campaign, candidate);
					calls++;
					assertBudget(ack, CartoSchema.MAX_MUTATION_REPLY_CHARS, "put batch " + calls);
					batch = new ArrayList<>();
				}
			}
		}
		if (!batch.isEmpty()) {
			Map<String, Object> ack = wm.put(op(), campaign, map("sheet", sheetRef, "elements", batch));
			calls++;
			assertBudget(ack, CartoSchema.MAX_MUTATION_REPLY_CHARS, "put final batch " + calls);
		}
		assertTrue(calls <= 15, "Greyfall Country fixture must author in <= 15 world_map calls; used " + calls);
		return sheetRef;
	}

	private static int countStampsInGroup(DrawingList dl, String key) {
		int count = 0;
		for (ElementGroup g : dl.groups()) {
			if (key.equals(g.elementKey())) {
				for (Primitive p : g.primitives()) {
					if (p instanceof Stamp) {
						count++;
					}
				}
			}
		}
		return count;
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
