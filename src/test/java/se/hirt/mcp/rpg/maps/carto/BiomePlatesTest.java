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
import se.hirt.mcp.rpg.maps.carto.Cartographer.RenderResult;
import se.hirt.mcp.rpg.maps.carto.SvgWriter.TextMode;
import se.hirt.mcp.rpg.protocol.Ref;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static se.hirt.mcp.rpg.TestCampaigns.*;

/**
 * Showcase biome, lake, lake-island, political frontier and landmark motif tests:
 * <ul>
 * <li><strong>The Sunscorch Wastes</strong>: desert dunes, salt flat, volcanic range, volcano,
 * oasis, mine, port, crater, desert salt lake with island obelisk, and crimson frontier.</li>
 * <li><strong>The Frostmarch Reaches</strong>: tundra, glacier, snow-dusted taiga forest with
 * portal glade, dramatic fjords, cliff escarpment, glacial lake with castle island &amp; ferry,
 * mine, port, and indigo frontier.</li>
 * <li><strong>Lake checks</strong>: verifies {@code PLACE_IN_WATER} and {@code WAY_OVER_WATER}
 * against lakes and exemption for places on lake islands.</li>
 * </ul>
 */
class BiomePlatesTest {

	@Test
	void sunscorchWastesDesertAndVolcanicPlatePassesChecksAndJsvgAgreement() throws Exception {
		try (Engine engine = engine(tempDb("desert-plate"))) {
			String campaign = committedCampaign(engine);
			engine.sessions().bootstrap(op(), campaign, null);

			String sheetRef = buildSunscorchWastes(engine, campaign);
			verifyAndWritePlate(engine, campaign, sheetRef, "desert",
					List.of("s-dune-broad", "s-icon-volcano", "s-icon-oasis", "s-icon-mine", "s-icon-port"));
		}
	}

	@Test
	void frostmarchReachesTundraGlacierAndLakeIslandPlatePassesChecksAndJsvgAgreement() throws Exception {
		try (Engine engine = engine(tempDb("arctic-plate"))) {
			String campaign = committedCampaign(engine);
			engine.sessions().bootstrap(op(), campaign, null);

			String sheetRef = buildFrostmarchReaches(engine, campaign);
			verifyAndWritePlate(engine, campaign, sheetRef, "arctic",
					List.of("s-tree-pine-snow", "s-ice-crevasse", "s-tundra-tuft", "s-icon-keep", "s-icon-port"));
		}
	}

	@Test
	void goldenReachJungleSavannahSteppeBadlandsAndAshlandPlatePassesChecksAndJsvgAgreement() throws Exception {
		try (Engine engine = engine(tempDb("tropical-plate"))) {
			String campaign = committedCampaign(engine);
			engine.sessions().bootstrap(op(), campaign, null);

			String sheetRef = buildGoldenReach(engine, campaign);
			verifyAndWritePlate(engine, campaign, sheetRef, "tropical", List.of("s-tree-jungle", "s-tree-palm",
					"s-tree-acacia", "s-steppe-grass", "s-mesa-broad", "s-ash-crag", "s-ash-fissure"));
		}
	}

	@Test
	void lakeChecksFlagSunkenPlacesAndUnbridgedRoadsWhileAllowingLakeIslands() throws Exception {
		try (Engine engine = engine(tempDb("lake-checks"))) {
			String campaign = committedCampaign(engine);
			engine.sessions().bootstrap(op(), campaign, null);
			WorldMapService wm = engine.worldMaps();
			String regionRef = (String) engine.world()
					.materialize(op(), campaign, null, map("name", "Lakeland", "kind", "REGION"), "GM").get("ref");
			String sheet = (String) wm.sheet(op(), campaign,
					map("location_ref", regionRef, "scale", "COUNTRY", "unit", "MILE", "origin", "Lakeland", "extent",
							map("west", -30, "east", 30, "south", -20, "north", 20), "status", "LIVE"))
					.get("sheet");

			wm.put(op(), campaign, map("sheet", sheet, "elements",
					List.of(map("key", "big-lake", "kind", "LAKE", "name", "Silvermere", "origin", "ESTABLISHED",
							"outline", List.of(List.of(-12, 8), List.of(12, 8), List.of(12, -8), List.of(-12, -8))),
							map("key", "west-town", "kind", "TOWN", "name", "Westshore", "at", List.of(-18, 0),
									"population", 900, "origin", "ESTABLISHED"),
							map("key", "east-town", "kind", "TOWN", "name", "Eastshore", "at", List.of(18, 0),
									"population", 900, "origin", "ESTABLISHED"),
							map("key", "sunken-keep", "kind", "CASTLE", "name", "Sunken Keep", "at", List.of(0, 0),
									"origin", "ESTABLISHED"),
							map("key", "wet-road", "kind", "ROAD", "name", "Wet Road", "via",
									List.of("west-town", "east-town"), "origin", "ESTABLISHED"))));

			Map<String, Object> check1 = wm.check(campaign, map("sheet", sheet));
			String findings1 = check1.get("findings").toString();
			assertTrue(findings1.contains("PLACE_IN_WATER"), "Expected PLACE_IN_WATER for sunken keep: " + findings1);
			assertTrue(findings1.contains("WAY_OVER_WATER"),
					"Expected WAY_OVER_WATER for road across lake: " + findings1);

			// Add a lake island under the keep and route the road around the southern shore
			wm.put(op(), campaign,
					map("sheet", sheet, "elements",
							List.of(map("key", "keep-isle", "kind", "ISLAND", "origin", "ESTABLISHED", "outline",
									List.of(List.of(-3, 3), List.of(3, 3), List.of(3, -3), List.of(-3, -3))),
									map("key", "wet-road", "kind", "ROAD", "name", "Lakeshore Road", "via",
											List.of("west-town", List.of(-10, -12), List.of(10, -12), "east-town"),
											"origin", "ESTABLISHED"))));

			Map<String, Object> check2 = wm.check(campaign, map("sheet", sheet));
			assertEquals(0, ((Number) check2.get("warn_count")).intValue(),
					"Lake island and lakeshore road should clear all lake warnings: " + check2);
		}
	}

	private static void verifyAndWritePlate(
		Engine engine, String campaign, String sheetRef, String slug, List<String> requiredSvgTokens) throws Exception {
		WorldMapService wm = engine.worldMaps();
		Map<String, Object> check = wm.check(campaign, map("sheet", sheetRef));
		assertEquals(0, ((Number) check.get("warn_count")).intValue(), slug + " plate had WARN findings: " + check);

		long sid = Ref.id(sheetRef, Ref.SHEET);
		ResolvedSheet rs = engine.db().read(tx -> CartoChecker.resolve(tx, tx.get("world_sheet", sid)));
		CartoFont font = Cartographer.sharedFont();
		RenderResult rr = Cartographer.render(rs, "PLAYER", null, null, font);
		DrawingList dl = rr.drawingList();

		assertTrue(rr.renderFindings().stream().noneMatch(f -> "LABEL_OVERLAP".equals(f.rule())),
				slug + " plate had LABEL_OVERLAP findings: " + rr.renderFindings());
		assertTrue(rr.missingGlyphs().isEmpty(), slug + " plate missing glyphs: " + rr.missingGlyphs());

		String svg = SvgWriter.write(dl, font, TextMode.OUTLINES);
		for (String token : requiredSvgTokens) {
			assertTrue(svg.contains(token), slug + " SVG missing expected symbol token '" + token + "'");
		}

		Raster raster1024 = VectorRasterizer.rasterize(dl, font, 1024);
		Raster raster2048 = VectorRasterizer.rasterize(dl, font, 2048);
		byte[] png1024 = PngCodec.encodeRgb(raster1024);
		byte[] png2048 = PngCodec.encodeRgb(raster2048);
		assertTrue(png1024.length <= CartoStyle.PNG_TARGET_BYTES, slug + " 1024 PNG too large: " + png1024.length);
		assertTrue(png2048.length <= CartoStyle.PNG_HARD_CAP_BYTES, slug + " 2048 PNG too large: " + png2048.length);

		Raster jsvg1024 = SvgPngAgreementTest.renderWithJsvg(svg, raster1024.width(), raster1024.height());
		SvgPngAgreementTest.DiffStats stats = SvgPngAgreementTest.compare(raster1024, jsvg1024);

		Path outDir = Path.of("target/map-visual-review", slug);
		Files.createDirectories(outDir);
		writeReviewFile(outDir.resolve(slug + ".svg"), svg.getBytes(StandardCharsets.UTF_8));
		writeReviewFile(outDir.resolve(slug + "-1024.png"), png1024);
		writeReviewFile(outDir.resolve(slug + "-2048.png"), png2048);

		System.out.printf(
				"%s plate agreement (1024x%d): MAE=%.2f / 255, pixels_diff_gt_24=%.3f%%, PNG 1024=%d B, 2048=%d B, SVG=%d B%n",
				slug, raster1024.height(), stats.mae(), stats.highDiffFraction() * 100.0, png1024.length,
				png2048.length, svg.getBytes(StandardCharsets.UTF_8).length);

		assertTrue(stats.mae() < 2.5, slug + " MAE vs JSVG too high: " + stats.mae());
		assertTrue(stats.highDiffFraction() < 0.025,
				slug + " high-diff pixels vs JSVG too high: " + (stats.highDiffFraction() * 100.0) + "%");
	}

	private static void writeReviewFile(Path target, byte[] bytes) throws Exception {
		try {
			Files.write(target, bytes);
		} catch (java.nio.file.FileSystemException locked) {
			// Windows image viewer may keep the previous PNG memory-mapped; write a fresh sibling copy
			String name = target.getFileName().toString();
			int dot = name.lastIndexOf('.');
			String alt = dot > 0 ? name.substring(0, dot) + "-updated" + name.substring(dot) : name + "-updated";
			Files.write(target.resolveSibling(alt), bytes);
		}
	}

	/** Invented desert, salt-flat, oasis, volcanic and coastal spice-port plate. */
	static String buildSunscorchWastes(Engine engine, String campaign) {
		WorldMapService wm = engine.worldMaps();
		String regionRef = (String) engine.world()
				.materialize(op(), campaign, null, map("name", "The Sunscorch Wastes", "kind", "REGION"), "GM")
				.get("ref");
		String saffronRef = (String) engine.world().materialize(op(), campaign, null,
				map("name", "Saffron Quay", "kind", "SETTLEMENT", "parent", regionRef, "population", 16200), "GM")
				.get("ref");
		String qasrRef = (String) engine.world().materialize(op(), campaign, null,
				map("name", "Qasr al-Rimal", "kind", "SETTLEMENT", "parent", regionRef, "population", 4200), "GM")
				.get("ref");
		String alMinaRef = (String) engine.world()
				.materialize(op(), campaign, null,
						map("name", "Al-Mina", "kind", "SETTLEMENT", "parent", regionRef, "population", 3600), "GM")
				.get("ref");

		String sheet = (String) wm.sheet(op(), campaign,
				map("location_ref", regionRef, "scale", "COUNTRY", "unit", "MILE", "origin", saffronRef, "extent",
						map("west", -48, "east", 58, "south", -40, "north", 40), "origin_latitude", 24.5,
						"origin_longitude", 22.0, "climate", map("band", "ARID"), "title",
						map("text", "The Sunscorch Wastes", "subtitle", "Northern Gulf, Dunes & the Cinderfangs",
								"position", "TOP_LEFT"),
						"compass", "TOP_RIGHT", "scale_bar", "IN_TITLE", "status", "LIVE"))
				.get("sheet");

		// Pass 1: Northern Gulf of Brass coastline, Amber Cay island, and Miragesea desert lake + island
		wm.put(op(), campaign, map("sheet", sheet, "elements", List.of(
				map("key", "north-coast", "kind", "COAST", "land_has", List.of(0, -10), "origin", "ESTABLISHED", "path",
						List.of(List.of(-48, 16), List.of(-36, 18), List.of(-26, 24), List.of(-14, 19), List.of(-4, 14),
								List.of(6, 17), List.of(14, 23), List.of(24, 23), List.of(36, 18), List.of(48, 22),
								List.of(58, 17))),
				map("key", "amber-cay", "kind", "ISLAND", "name", "Amber Cay", "origin", "ESTABLISHED", "outline",
						List.of(List.of(-24, 28), List.of(-16, 27), List.of(-12, 32), List.of(-17, 36),
								List.of(-25, 34))),
				map("key", "miragesea", "kind", "LAKE", "name", "The Miragesea", "origin", "ESTABLISHED", "outline",
						List.of(List.of(-4, -2), List.of(5, 2), List.of(14, -1), List.of(15, -10), List.of(8, -14),
								List.of(-1, -13), List.of(-6, -8)),
						"label", map("at", List.of(5, 1))),
				map("key", "obelisk-cay", "kind", "ISLAND", "origin", "ESTABLISHED", "outline",
						List.of(List.of(3.4, -4.2), List.of(6.8, -4.4), List.of(7.2, -7.2), List.of(5.0, -8.2),
								List.of(2.8, -6.6))),
				map("key", "gulf-brass", "kind", "REGION", "name", "Gulf of Brass", "water", true, "origin",
						"ESTABLISHED", "at", List.of(10, 32), "label", map("size", 13.0)))));

		// Pass 2: Latitudinal southern desert belt (sweeping coast-to-edge across the entire south, bleeding
		// cleanly under the southern, western and eastern map frame), salt flat, fertile northern delta,
		// dry transitional foothills & volcanic Cinderfang massif
		wm.put(op(), campaign, map("sheet", sheet, "elements", List.of(
				map("key", "great-erg", "kind", "DESERT", "name", "The Great Erg", "origin", "ESTABLISHED", "outline",
						List.of(List.of(-48, 4), List.of(-32, 6), List.of(-16, 2), List.of(-4, 0), List.of(10, -2),
								List.of(26, 2), List.of(42, 4), List.of(58, 2), List.of(58, -40), List.of(-48, -40)),
						"label", map("at", List.of(-26, -12))),
				map("key", "white-pan", "kind", "SALT_FLAT", "name", "The White Pan", "origin", "ESTABLISHED", "blob",
						map("center", List.of(-30, -27), "size", List.of(20, 10), "rotate", -6), "label",
						map("at", List.of(-25, -25))),
				map("key", "saffron-groves", "kind", "FARMLAND", "origin", "INVENTED", "blob",
						map("center", List.of(-4, 9), "size", List.of(16, 7))),
				map("key", "copper-hills", "kind", "HILLS", "name", "Copper Hills", "origin", "ESTABLISHED", "blob",
						map("center", List.of(22, 10), "size", List.of(20, 8), "rotate", -10)),
				map("key", "cinderfangs", "kind", "MOUNTAINS", "name", "The Cinderfangs", "origin", "ESTABLISHED",
						"outline", List.of(List.of(34, -4), List.of(54, -4), List.of(56, -32), List.of(42, -36),
								List.of(32, -20))))));

		// Pass 3: Northern coastal cities & port, desert town, oases, volcano, mine, crater, obelisk, ruin, camp & inn
		wm.put(op(), campaign,
				map("sheet", sheet, "elements", List.of(
						map("key", "saffron-quay", "kind", "CITY", "name", "Saffron Quay", "location_ref", saffronRef,
								"at", List.of(-4, 13.5), "population", 16200, "rank", 1, "origin", "ESTABLISHED",
								"facts", List.of(map("coastal", true))),
						map("key", "qasr-rimal", "kind", "TOWN", "name", "Qasr al-Rimal", "location_ref", qasrRef, "at",
								List.of(-36, -6), "population", 4200, "rank", 2, "origin", "ESTABLISHED"),
						map("key", "al-mina", "kind", "TOWN", "name", "Al-Mina", "location_ref", alMinaRef, "icon",
								"PORT", "at", List.of(24, 22.5), "population", 3600, "rank", 2, "origin", "ESTABLISHED",
								"facts", List.of(map("coastal", true))),
						map("key", "emerald-well", "kind", "LANDMARK", "name", "Emerald Well", "icon", "OASIS", "at",
								List.of(-16, -15), "rank", 3, "origin", "ESTABLISHED"),
						map("key", "three-palms", "kind", "LANDMARK", "name", "Three Palms", "icon", "OASIS", "at",
								List.of(20, -14), "rank", 3, "origin", "ESTABLISHED"),
						map("key", "mount-ashveil", "kind", "LANDMARK", "name", "Mount Ashveil", "icon", "VOLCANO",
								"at", List.of(45, -18), "rank", 2, "origin", "ESTABLISHED"),
						map("key", "starfall-basin", "kind", "LANDMARK", "name", "Starfall Basin", "icon", "CRATER",
								"at", List.of(-4, -29), "rank", 3, "origin", "ESTABLISHED"),
						map("key", "copperdeep", "kind", "LANDMARK", "name", "Copperdeep Mine", "icon", "MINE", "at",
								List.of(34, -4), "rank", 3, "origin", "ESTABLISHED"),
						map("key", "sun-obelisk", "kind", "LANDMARK", "name", "Sun Obelisk", "icon", "OBELISK", "at",
								List.of(5.0, -6.1), "rank", 3, "origin", "ESTABLISHED"),
						map("key", "sunken-ziggurat", "kind", "LANDMARK", "name", "Sunken Ziggurat", "icon", "RUIN",
								"at", List.of(-35, -28), "rank", 4, "origin", "ESTABLISHED"),
						map("key", "sandstrider-camp", "kind", "LANDMARK", "name", "Sandstrider Camp", "icon", "CAMP",
								"at", List.of(18, -30), "rank", 4, "origin", "ESTABLISHED"),
						map("key", "sun-caravanserai", "kind", "INN", "name", "Sun Caravanserai", "at", List.of(12, 13),
								"rank", 3, "origin", "ESTABLISHED"),
						map("key", "brass-light", "kind", "LANDMARK", "name", "Brass Light", "icon", "LIGHTHOUSE", "at",
								List.of(-18.5, 31.5), "rank", 4, "origin", "ESTABLISHED"))));

		// Pass 4: Rivers, caravan roads/tracks, sea lane & Sultanate crimson frontier
		wm.put(op(), campaign, map("sheet", sheet, "elements", List.of(
				map("key", "zahra-river", "kind", "RIVER", "name", "River Zahra", "origin", "ESTABLISHED", "path",
						List.of(List.of(22, 6), List.of(15, 3), List.of(11, 0), List.of(9, -2))),
				map("key", "zahra-ford", "kind", "FORD", "name", "Zahra Ford", "crosses", "zahra-river", "at",
						List.of(21.3, 5.7), "rank", 4, "origin", "ESTABLISHED"),
				map("key", "brass-river", "kind", "RIVER", "name", "Brass River", "origin", "ESTABLISHED", "path",
						List.of(List.of(3, 1), List.of(1, 5), List.of(-1, 9), List.of(-4, 13.5), List.of(-5, 16))),
				map("key", "spice-road", "kind", "ROAD", "name", "The Spice Road", "origin", "ESTABLISHED", "via",
						List.of("saffron-quay", List.of(4, 12), "sun-caravanserai", List.of(18, 17), "al-mina")),
				map("key", "dune-track", "kind", "TRACK", "name", "Dune Caravan Track", "origin", "ESTABLISHED", "via",
						List.of("qasr-rimal", List.of(-26, -10), "emerald-well", List.of(-11, 0), "saffron-quay")),
				map("key", "mine-track", "kind", "TRACK", "origin", "ASSUMED", "via",
						List.of("sun-caravanserai", List.of(26, 2), "copperdeep", List.of(28, -10), "three-palms")),
				map("key", "gulf-lane", "kind", "SEA_LANE", "origin", "ASSUMED", "via",
						List.of("saffron-quay", List.of(6, 26), "al-mina")),
				map("key", "sultanate-border", "kind", "BORDER", "name", "Sultanate Frontier", "color", "CRIMSON",
						"origin", "ESTABLISHED", "path", List.of(List.of(38, 19), List.of(34, 8), List.of(30, -4),
								List.of(28, -18), List.of(30, -30), List.of(32, -40))))));

		return sheet;
	}

	/** Invented arctic fjord, tundra, glacier, snow-dusted taiga & castle-lake-island plate. */
	static String buildFrostmarchReaches(Engine engine, String campaign) {
		WorldMapService wm = engine.worldMaps();
		String regionRef = (String) engine.world()
				.materialize(op(), campaign, null, map("name", "The Frostmarch Reaches", "kind", "REGION"), "GM")
				.get("ref");
		String vinterRef = (String) engine.world()
				.materialize(op(), campaign, null,
						map("name", "Vinterhavn", "kind", "SETTLEMENT", "parent", regionRef, "population", 8800), "GM")
				.get("ref");
		String skaldvikRef = (String) engine.world()
				.materialize(op(), campaign, null,
						map("name", "Skaldvik", "kind", "SETTLEMENT", "parent", regionRef, "population", 2400), "GM")
				.get("ref");

		String sheet = (String) wm.sheet(op(), campaign,
				map("location_ref", regionRef, "scale", "COUNTRY", "unit", "MILE", "origin", vinterRef, "extent",
						map("west", -48, "east", 58, "south", -40, "north", 40), "origin_latitude", 66.5,
						"origin_longitude", 14.0, "climate", map("band", "SUBARCTIC"), "title",
						map("text", "The Frostmarch Reaches", "subtitle", "Fjords, Arctic Tundra & Polar Icecap",
								"position", "TOP_LEFT"),
						"compass", "BOTTOM_LEFT", "scale_bar", "IN_TITLE", "status", "LIVE"))
				.get("sheet");

		// Pass 1: Deep northern fjords (vikar), skerries, and glacial Loch Wyrm with Frostholm Isle
		wm.put(op(), campaign, map("sheet", sheet, "elements", List.of(
				map("key", "fjord-coast", "kind", "COAST", "land_has", List.of(24, 0), "origin", "ESTABLISHED", "path",
						List.of(List.of(-14, 40), List.of(-20, 32), List.of(-28, 28), List.of(-18, 24),
								List.of(-10, 22), List.of(-18, 18), // Skaldvik deep fjord (vik)
								List.of(-26, 13), List.of(-18, 8), List.of(-24, 2), List.of(-22, -6), List.of(-14, -10),
								List.of(-22, -16), List.of(-14, -20), // Vinterhavn fjord
								List.of(-24, -24), List.of(-20, -32), List.of(-14, -40))),
				map("key", "walrus-isle", "kind", "ISLAND", "name", "Walrus Skerry", "origin", "ESTABLISHED", "outline",
						List.of(List.of(-38, 12), List.of(-32, 13), List.of(-30, 8), List.of(-34, 4), List.of(-39, 7))),
				map("key", "loch-wyrm", "kind", "LAKE", "name", "Loch Wyrm", "origin", "ESTABLISHED", "outline",
						List.of(List.of(8, 3), List.of(19, 5), List.of(26, -2), List.of(23, -13), List.of(12, -15),
								List.of(4, -7)),
						"label", map("at", List.of(16, 2))),
				map("key", "frostholm-isle", "kind", "ISLAND", "origin", "ESTABLISHED", "outline",
						List.of(List.of(12.6, -2.8), List.of(17.8, -3.0), List.of(18.2, -7.8), List.of(14.4, -8.8),
								List.of(11.8, -5.8))),
				map("key", "rime-sea", "kind", "REGION", "name", "The Rime Sea", "water", true, "origin", "ESTABLISHED",
						"at", List.of(-36, -6), "label", map("size", 13.0)))));

		// Pass 2: Latitudinal arctic bands (polar icecap & tundra spanning west-to-east across the north,
		// dipping slightly south over the cold eastern highlands and receding slightly along the warmer fjord coast),
		// boreal Rimewood forest straddling the treeline (auto snow-dusted over tundra), mountains, cliff & moor
		wm.put(op(), campaign, map("sheet", sheet, "elements", List.of(
				map("key", "white-steppe", "kind", "TUNDRA", "name", "The White Steppe", "origin", "ESTABLISHED",
						"outline",
						List.of(List.of(-26, 40), List.of(58, 40), List.of(58, 5), List.of(42, 7), List.of(26, 9),
								List.of(12, 10), List.of(-4, 13), List.of(-18, 16), List.of(-26, 22)),
						"label", map("at", List.of(6, 23))),
				map("key", "great-icefield", "kind", "GLACIER", "name", "The Polar Icecap", "origin", "ESTABLISHED",
						"outline",
						List.of(List.of(-24, 40), List.of(58, 40), List.of(58, 20), List.of(44, 21), List.of(32, 24),
								List.of(18, 28), List.of(4, 30), List.of(-10, 32), List.of(-24, 34)),
						"label", map("at", List.of(24, 34))),
				map("key", "rimewood", "kind", "FOREST", "name", "Rimewood", "origin", "ESTABLISHED", "outline",
						List.of(List.of(-14, 17), List.of(4, 18), List.of(6, 2), List.of(-2, -7), List.of(-16, -4),
								List.of(-18, 8)),
						"label", map("at", List.of(-6, 15))),
				map("key", "winter-spine", "kind", "MOUNTAINS", "name", "Spine of Winter", "origin", "ESTABLISHED",
						"outline",
						List.of(List.of(32, 14), List.of(54, 14), List.of(54, -18), List.of(38, -22), List.of(28, -4))),
				map("key", "icewall-cliff", "kind", "CLIFF", "name", "Icewall Cliffs", "origin", "ESTABLISHED", "path",
						List.of(List.of(18, 27), List.of(28, 24), List.of(38, 20))),
				map("key", "coldmoor", "kind", "MOOR", "name", "Coldmoor", "origin", "ESTABLISHED", "blob",
						map("center", List.of(14, -28), "size", List.of(26, 12))))));

		// Pass 3: Fjord port, capital, castle on lake island, portal in snowy taiga, mine, inn, tower & barrow
		wm.put(op(), campaign,
				map("sheet", sheet, "elements",
						List.of(map("key", "vinterhavn", "kind", "CITY", "name", "Vinterhavn", "location_ref",
								vinterRef, "at", List.of(-14, -19.5), "population", 8800, "rank", 1, "origin",
								"ESTABLISHED", "facts", List.of(map("coastal", true))),
								map("key", "skaldvik", "kind", "TOWN", "name", "Skaldvik", "location_ref", skaldvikRef,
										"icon", "PORT", "at", List.of(-10.5, 22), "population", 2400, "rank", 2,
										"origin", "ESTABLISHED", "facts", List.of(map("coastal", true))),
								map("key", "castle-frostholm", "kind", "CASTLE", "name", "Castle Frostholm", "at",
										List.of(15.0, -5.4), "rank", 2, "origin", "ESTABLISHED"),
								map("key", "frostgate", "kind", "LANDMARK", "name", "The Frostgate", "icon", "PORTAL",
										"at", List.of(-7, 6), "rank", 3, "origin", "ESTABLISHED"),
								map("key", "hearthstone", "kind", "INN", "name", "The Hearthstone", "at",
										List.of(0, -21), "rank", 3, "origin", "ESTABLISHED"),
								map("key", "ironvein-delve", "kind", "LANDMARK", "name", "Ironvein Delve", "icon",
										"MINE", "at", List.of(32, -16), "rank", 3, "origin", "ESTABLISHED"),
								map("key", "north-watch", "kind", "LANDMARK", "name", "Northwatch", "icon", "TOWER",
										"at", List.of(10, 20), "rank", 3, "origin", "ESTABLISHED"),
								map("key", "jarls-barrow", "kind", "LANDMARK", "name", "Jarl's Barrow", "icon",
										"BARROW", "at", List.of(16, -28), "rank", 4, "origin", "ESTABLISHED"),
								map("key", "drowned-longship", "kind", "LANDMARK", "name", "Drowned Longship", "icon",
										"SHIPWRECK", "at", List.of(-29, -12), "rank", 4, "origin", "ESTABLISHED"))));

		// Pass 4: Glacial rivers, lake ferry, roads, indigo Jarl's frontier & fjord sea lane
		wm.put(op(), campaign, map("sheet", sheet, "elements", List.of(
				map("key", "glacier-run", "kind", "RIVER", "name", "Glacier Run", "origin", "ESTABLISHED", "path",
						List.of(List.of(34, 22), List.of(26, 15), List.of(20, 9), List.of(16, 4))),
				map("key", "wyrmwater", "kind", "RIVER", "name", "Wyrmwater", "origin", "ESTABLISHED", "path",
						List.of(List.of(6, -9), List.of(-1, -13), List.of(-8, -16), List.of(-14, -19.5),
								List.of(-17, -20.5))),
				map("key", "wyrm-ferry", "kind", "FERRY", "name", "Frostholm Ferry", "crosses", "loch-wyrm", "at",
						List.of(8.2, -7.8), "rank", 4, "origin", "ESTABLISHED"),
				map("key", "south-road", "kind", "ROAD", "name", "The Jarl's Way", "origin", "ESTABLISHED", "via",
						List.of("vinterhavn", List.of(-7, -21), "hearthstone", List.of(10, -21), List.of(22, -18),
								"ironvein-delve")),
				map("key", "north-track", "kind", "TRACK", "name", "Tundra Trail", "origin", "ASSUMED", "via",
						List.of("skaldvik", List.of(0, 23), "north-watch")),
				map("key", "fjord-lane", "kind", "SEA_LANE", "origin", "ASSUMED", "via",
						List.of("skaldvik", List.of(-26, 20), List.of(-32, -2), "vinterhavn")),
				map("key", "jarls-march", "kind", "BORDER", "name", "The Jarl's March", "color", "INDIGO", "origin",
						"ESTABLISHED", "path", List.of(List.of(18, 39), List.of(16, 24), List.of(15, 10),
								List.of(27, -4), List.of(34, -22), List.of(38, -38))))));

		return sheet;
	}

	/**
	 * Invented tropical-to-frontier showcase plate (northern hemisphere near the tropics,
	 * {@code origin_latitude = 11.5}): lush equatorial JUNGLE coast in the south transitioning
	 * northward through golden acacia SAVANNAH into windswept STEPPE uplands, terracotta BADLANDS
	 * mesas in the dry rain-shadow, and a volcanic ASHLAND rim in the far east.
	 */
	static String buildGoldenReach(Engine engine, String campaign) {
		WorldMapService wm = engine.worldMaps();
		String regionRef = (String) engine.world()
				.materialize(op(), campaign, null, map("name", "The Golden Reach", "kind", "REGION"), "GM").get("ref");
		String portRef = (String) engine.world().materialize(op(), campaign, null,
				map("name", "Port Viridia", "kind", "SETTLEMENT", "parent", regionRef, "population", 14500), "GM")
				.get("ref");
		String kraalRef = (String) engine.world().materialize(op(), campaign, null,
				map("name", "Kora Crossing", "kind", "SETTLEMENT", "parent", regionRef, "population", 3800), "GM")
				.get("ref");
		String redfortRef = (String) engine.world().materialize(op(), campaign, null,
				map("name", "Redmesa Watch", "kind", "SETTLEMENT", "parent", regionRef, "population", 1900), "GM")
				.get("ref");

		String sheet = (String) wm.sheet(op(), campaign,
				map("location_ref", regionRef, "scale", "COUNTRY", "unit", "MILE", "origin", portRef, "extent",
						map("west", -48, "east", 58, "south", -40, "north", 40), "origin_latitude", 11.5,
						"origin_longitude", 34.0, "climate", map("band", "TROPICAL"), "title",
						map("text", "The Golden Reach", "subtitle", "Jungle Coast, Savannah, Steppe & Red Mesas",
								"position", "TOP_LEFT"),
						"compass", "BOTTOM_LEFT", "scale_bar", "IN_TITLE", "status", "LIVE"))
				.get("sheet");

		// Pass 1: Warm western sea, bay harbour, coral cay island & savannah watering lake
		wm.put(op(), campaign, map("sheet", sheet, "elements", List.of(map("key", "emerald-coast", "kind", "COAST",
				"land_has", List.of(16, 0), "origin", "ESTABLISHED", "path",
				List.of(List.of(-20, 40), List.of(-24, 28), List.of(-18, 18), List.of(-24, 8), List.of(-16, -2),
						List.of(-10, -8), List.of(-18, -14), List.of(-24, -22), List.of(-16, -30), List.of(-10, -40))),
				map("key", "palm-cay", "kind", "ISLAND", "name", "Palm Cay", "origin", "ESTABLISHED", "outline",
						List.of(List.of(-38, -2), List.of(-31, 0), List.of(-28, -6), List.of(-33, -10),
								List.of(-40, -7))),
				map("key", "sun-mere", "kind", "LAKE", "name", "Lake Solara", "origin", "ESTABLISHED", "outline",
						List.of(List.of(-4, 4), List.of(4, 7), List.of(10, 3), List.of(9, -4), List.of(1, -6),
								List.of(-6, -2)),
						"label", map("at", List.of(2, 4))),
				map("key", "jade-sea", "kind", "REGION", "name", "The Jade Sea", "water", true, "origin", "ESTABLISHED",
						"at", List.of(-36, 14), "label", map("size", 13.0)))));

		// Pass 2: Natural latitude & rain-shadow biome progression:
		// South: equatorial JUNGLE hugging the wet coast -> Central: golden acacia SAVANNAH ->
		// North-West: windswept STEPPE -> East rain-shadow: terracotta BADLANDS -> Far SE: volcanic ASHLAND
		wm.put(op(), campaign,
				map("sheet", sheet, "elements", List.of(
						map("key", "wind-steppe", "kind", "STEPPE", "name", "The Wind Steppe", "origin", "ESTABLISHED",
								"outline",
								List.of(List.of(-26, 40), List.of(30, 40), List.of(24, 20), List.of(8, 18),
										List.of(-10, 16), List.of(-26, 20)),
								"label", map("at", List.of(2, 31))),
						map("key", "golden-veldt", "kind", "SAVANNAH", "name", "The Golden Veldt", "origin",
								"ESTABLISHED", "outline",
								List.of(List.of(-24, 18), List.of(28, 19), List.of(32, -8), List.of(18, -14),
										List.of(-4, -12), List.of(-24, -8)),
								"label", map("at", List.of(-12, 10))),
						map("key", "red-mesas", "kind", "BADLANDS", "name", "The Red Mesas", "origin", "ESTABLISHED",
								"outline",
								List.of(List.of(26, 40), List.of(58, 40), List.of(58, -4), List.of(32, -4),
										List.of(24, 14)),
								"label", map("at", List.of(44, 24))),
						map("key", "cinder-scar", "kind", "ASHLAND", "name", "The Cinder Scar", "origin", "ESTABLISHED",
								"outline",
								List.of(List.of(30, -3), List.of(58, -3), List.of(58, -40), List.of(24, -40),
										List.of(26, -18)),
								"label", map("at", List.of(42, -31))),
						map("key", "emerald-wild", "kind", "JUNGLE", "name", "The Emerald Wild", "origin",
								"ESTABLISHED", "outline",
								List.of(List.of(-24, -10), List.of(6, -11), List.of(26, -16), List.of(24, -40),
										List.of(-14, -40), List.of(-24, -22)),
								"label", map("at", List.of(-4, -32))),
						map("key", "obsidian-ridge", "kind", "MOUNTAINS", "name", "Obsidian Spine", "origin",
								"ESTABLISHED", "outline",
								List.of(List.of(26, 14), List.of(36, 12), List.of(38, -16), List.of(28, -18))))));

		// Pass 3: Tropical port, savannah crossing, badlands watchtown, jungle temple glade, oasis, volcano, camp & statue
		wm.put(op(), campaign,
				map("sheet", sheet, "elements", List.of(
						map("key", "port-viridia", "kind", "CITY", "name", "Port Viridia", "location_ref", portRef,
								"icon", "PORT", "at", List.of(-10.5, -8.5), "population", 14500, "rank", 1, "origin",
								"ESTABLISHED", "facts", List.of(map("coastal", true))),
						map("key", "kora-crossing", "kind", "TOWN", "name", "Kora Crossing", "location_ref", kraalRef,
								"at", List.of(12, 4), "population", 3800, "rank", 2, "origin", "ESTABLISHED"),
						map("key", "redmesa-watch", "kind", "TOWN", "name", "Redmesa Watch", "location_ref", redfortRef,
								"at", List.of(36, 14), "population", 1900, "rank", 2, "origin", "ESTABLISHED"),
						map("key", "serpent-altar", "kind", "LANDMARK", "name", "Serpent Ziggurat", "icon", "ALTAR",
								"at", List.of(4, -22), "rank", 3, "origin", "ESTABLISHED"),
						map("key", "idol-head", "kind", "LANDMARK", "name", "Moss Colossus", "icon", "STATUE", "at",
								List.of(-12, -24), "rank", 4, "origin", "ESTABLISHED"),
						map("key", "acacia-spring", "kind", "LANDMARK", "name", "Acacia Spring", "icon", "OASIS", "at",
								List.of(18, -4), "rank", 3, "origin", "ESTABLISHED"),
						map("key", "nomad-camp", "kind", "LANDMARK", "name", "Windrider Camp", "icon", "CAMP", "at",
								List.of(-6, 26), "rank", 3, "origin", "ESTABLISHED"),
						map("key", "canyon-mine", "kind", "LANDMARK", "name", "Ochre Delve", "icon", "MINE", "at",
								List.of(48, 12), "rank", 3, "origin", "ESTABLISHED"),
						map("key", "mount-pyre", "kind", "LANDMARK", "name", "Mount Pyre", "icon", "VOLCANO", "at",
								List.of(44, -14), "rank", 2, "origin", "ESTABLISHED"),
						map("key", "cay-shrine", "kind", "LANDMARK", "name", "Tide Shrine", "icon", "SHRINE", "at",
								List.of(-34, -5), "rank", 4, "origin", "ESTABLISHED"),
						map("key", "veldt-inn", "kind", "INN", "name", "The Baobab Rest", "at", List.of(2, 16), "rank",
								3, "origin", "ESTABLISHED"))));

		// Pass 4: Rivers, pass, bridge, roads, jungle trail & emerald frontier border
		wm.put(op(), campaign, map("sheet", sheet, "elements", List.of(
				map("key", "kora-river", "kind", "RIVER", "name", "River Kora", "origin", "ESTABLISHED", "path",
						List.of(List.of(28, 6), List.of(20, 5), List.of(12, 4), List.of(9, 2))),
				map("key", "viridia-river", "kind", "RIVER", "name", "Viridia River", "origin", "ESTABLISHED", "path",
						List.of(List.of(-4, -3), List.of(-7, -6), List.of(-10.5, -8.5), List.of(-14, -10))),
				map("key", "obsidian-pass", "kind", "PASS", "name", "Obsidian Pass", "crosses", "obsidian-ridge", "at",
						List.of(30, 12), "rank", 4, "origin", "ESTABLISHED"),
				map("key", "veldt-road", "kind", "ROAD", "name", "The Ivory Road", "origin", "ESTABLISHED", "via",
						List.of("port-viridia", List.of(-8, 6), "veldt-inn", List.of(14, 15), "obsidian-pass",
								"redmesa-watch")),
				map("key", "crossing-road", "kind", "ROAD", "name", "Kora Way", "origin", "ESTABLISHED", "via",
						List.of("veldt-inn", List.of(11, 10), "kora-crossing", List.of(16, 0), "acacia-spring")),
				map("key", "jungle-track", "kind", "TRACK", "name", "Ziggurat Trail", "origin", "ASSUMED", "via",
						List.of("port-viridia", List.of(-2, -16), "serpent-altar")),
				map("key", "steppe-track", "kind", "TRACK", "origin", "ASSUMED", "via",
						List.of("veldt-inn", List.of(-2, 22), "nomad-camp")),
				map("key", "mine-track", "kind", "TRACK", "origin", "ASSUMED", "via",
						List.of("redmesa-watch", List.of(42, 13), "canyon-mine")),
				map("key", "reach-border", "kind", "BORDER", "name", "The Sunward March", "color", "EMERALD", "origin",
						"ESTABLISHED", "label", map("along", 0.22), "path", List.of(List.of(26, 39), List.of(26, 22),
								List.of(28, 6), List.of(26, -14), List.of(24, -38))))));

		return sheet;
	}
}
