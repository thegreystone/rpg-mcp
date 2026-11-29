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
import se.hirt.mcp.rpg.maps.carto.CartoGeometry.CanvasTransform;
import se.hirt.mcp.rpg.maps.carto.CartoGeometry.CoastInput;
import se.hirt.mcp.rpg.maps.carto.CartoGeometry.SeaGeometry;
import se.hirt.mcp.rpg.maps.carto.Cartographer.RenderResult;
import se.hirt.mcp.rpg.maps.carto.DrawingList.ElementGroup;
import se.hirt.mcp.rpg.maps.carto.DrawingList.GlyphRun;
import se.hirt.mcp.rpg.maps.carto.DrawingList.Primitive;
import se.hirt.mcp.rpg.maps.carto.DrawingList.Stamp;
import se.hirt.mcp.rpg.maps.carto.SvgWriter.TextMode;
import se.hirt.mcp.rpg.protocol.Ref;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static se.hirt.mcp.rpg.TestCampaigns.*;

/**
 * Step 1.4 committed coastal plate fixture (invented geography: <em>The Saltwind Marches</em>)
 * exercising every Phase 1 feature class — sculpted headlands and a deep bay (vik), offshore
 * archipelago with lighthouse, river-mouth city, twin mountain ranges, Inkarnate tree-brush forest
 * with an in-forest altar clearing, coastal marsh, foothills, farmland, trunk roads with a roadside
 * inn, and full-sheet JSVG vs {@link VectorRasterizer} agreement.
 */
class CoastalPlateTest {

	@Test
	void saltwindMarchesCoastalPlatePassesChecksStructuralInvariantsAndJsvgAgreement() throws Exception {
		try (Engine engine = engine(tempDb("coastal-plate"))) {
			String campaign = committedCampaign(engine);
			engine.sessions().bootstrap(op(), campaign, null);

			String sheetRef = buildSaltwindMarches(engine, campaign);
			WorldMapService wm = engine.worldMaps();

			// 1. Zero WARN findings from world_map:CHECK
			Map<String, Object> check = wm.check(campaign, map("sheet", sheetRef));
			assertEquals(0, ((Number) check.get("warn_count")).intValue(),
					"Coastal plate must have zero WARN findings: " + check);

			// 2. Render drawing list, SVG, 1024 and 2048 PNGs
			long sid = Ref.id(sheetRef, Ref.SHEET);
			ResolvedSheet rs = engine.db().read(tx -> CartoChecker.resolve(tx, tx.get("world_sheet", sid)));
			CartoFont font = Cartographer.sharedFont();
			RenderResult rr = Cartographer.render(rs, "PLAYER", null, null, font);
			DrawingList dl = rr.drawingList();

			// All rank 1-2 labels placed with zero LABEL_OVERLAP
			assertTrue(rr.renderFindings().stream().noneMatch(f -> "LABEL_OVERLAP".equals(f.rule())),
					"Coastal plate must have zero LABEL_OVERLAP findings: " + rr.renderFindings());
			assertTrue(rr.missingGlyphs().isEmpty(), "Missing glyphs in coastal plate: " + rr.missingGlyphs());

			// 3. Structural invariants on the DrawingList
			CanvasTransform xf = rr.transform();
			// Build sea geometry for structural verification (excluding lake-islands)
			List<CoastInput> coasts = new ArrayList<>();
			List<double[][]> islands = new ArrayList<>();
			List<double[][]> lakes = new ArrayList<>();
			for (var el : rs.byKey.values()) {
				if ("LAKE".equals(el.kind) && el.curveFt != null) {
					lakes.add(el.curveFt);
				}
			}
			for (var el : rs.byKey.values()) {
				if ("COAST".equals(el.kind) && el.curveFt != null) {
					double[] lh = rs.byKey.get("saltwind").atFt;
					coasts.add(new CoastInput(CartoGeometry.extendCoastToEdges(el.curveFt, rs.extentFt), lh[0], lh[1]));
				} else if ("ISLAND".equals(el.kind) && el.curveFt != null) {
					double[] cen = CartoGeometry.polygonCentroid(el.curveFt);
					boolean inLake = lakes.stream().anyMatch(lk -> CartoGeometry.pointInPolygon(cen[0], cen[1], lk));
					if (!inLake) {
						islands.add(el.curveFt);
					}
				}
			}
			SeaGeometry sea = CartoGeometry.buildSeaPolygons(rs.extentFt, coasts, islands);
			assertFalse(sea.seaPolygonsFt().isEmpty(), "Coastal plate must produce sea geometry");

			int waveStamps = 0;
			int treeStamps = 0;
			int labelRuns = 0;
			boolean hasSeaGroup = false;
			for (ElementGroup g : dl.groups()) {
				if ("sea".equals(g.elementKey()) || "sea-waves".equals(g.elementKey())) {
					hasSeaGroup = true;
					for (Primitive p : g.primitives()) {
						if (p instanceof Stamp st && "wave".equals(st.symbolId())) {
							waveStamps++;
							double xFt = xf.fromScreenX(st.x());
							double yFt = xf.fromScreenY(st.y());
							assertTrue(sea.isSea(xFt, yFt),
									"Sea wave stamp fell on land at (" + xFt + ", " + yFt + ")");
						}
					}
				}
				if ("FOREST".equals(g.kind())) {
					for (Primitive p : g.primitives()) {
						if (p instanceof Stamp st && st.symbolId().startsWith("tree-")) {
							treeStamps++;
							double xFt = xf.fromScreenX(st.x());
							double yFt = xf.fromScreenY(st.y());
							assertFalse(sea.isSea(xFt, yFt), "Forest tree stamp fell in sea");
						}
					}
				}
				if ("LABEL".equals(g.kind())) {
					for (Primitive p : g.primitives()) {
						if (p instanceof GlyphRun gr) {
							labelRuns++;
							assertTrue(gr.haloWidth() > 0.0 && gr.haloOpacity() > 0.0,
									"Every map label must have a halo: " + gr.text());
						}
					}
				}
			}
			assertTrue(hasSeaGroup, "Expected sea layer group");
			assertTrue(waveStamps > 5, "Expected wave stamps in open sea");
			assertTrue(treeStamps > 40, "Expected Inkarnate tree-brush stamps in Elderwood");
			assertTrue(labelRuns >= 12, "Expected placed map labels; got " + labelRuns);

			// 4. Write SVG + 1024/2048 PNG and verify full-sheet JSVG vs VectorRasterizer agreement
			String svg = SvgWriter.write(dl, font, TextMode.OUTLINES);
			Raster raster1024 = VectorRasterizer.rasterize(dl, font, 1024);
			Raster raster2048 = VectorRasterizer.rasterize(dl, font, 2048);
			byte[] png1024 = PngCodec.encodeRgb(raster1024);
			byte[] png2048 = PngCodec.encodeRgb(raster2048);
			assertTrue(png1024.length <= CartoStyle.PNG_TARGET_BYTES,
					"Coastal 1024 PNG exceeded 1.5 MB: " + png1024.length);
			assertTrue(png2048.length <= CartoStyle.PNG_HARD_CAP_BYTES,
					"Coastal 2048 PNG exceeded 4 MB: " + png2048.length);

			Raster jsvg1024 = SvgPngAgreementTest.renderWithJsvg(svg, raster1024.width(), raster1024.height());
			SvgPngAgreementTest.DiffStats stats = SvgPngAgreementTest.compare(raster1024, jsvg1024);

			Path outDir = Path.of("target/map-visual-review/coastal");
			Files.createDirectories(outDir);
			writeReviewFile(outDir.resolve("coastal.svg"), svg.getBytes(StandardCharsets.UTF_8));
			writeReviewFile(outDir.resolve("coastal-1024.png"), png1024);
			writeReviewFile(outDir.resolve("coastal-2048.png"), png2048);
			writeReviewFile(outDir.resolve("coastal-1024-jsvg.png"), PngCodec.encodeRgb(jsvg1024));

			System.out.printf(
					"Coastal plate agreement (1024x%d): MAE=%.2f / 255, pixels_diff_gt_24=%.3f%%, PNG 1024=%d B, 2048=%d B, SVG=%d B%n",
					raster1024.height(), stats.mae(), stats.highDiffFraction() * 100.0, png1024.length, png2048.length,
					svg.getBytes(StandardCharsets.UTF_8).length);

			assertTrue(stats.mae() < 2.5, "Full-sheet coastal MAE vs JSVG too high: " + stats.mae());
			assertTrue(stats.highDiffFraction() < 0.025, "Full-sheet coastal high-diff pixels vs JSVG too high: "
					+ (stats.highDiffFraction() * 100.0) + "%");
		}
	}

	/**
	 * Builds the invented <em>Saltwind Marches</em> coastal plate entirely through public services.
	 */
	static String buildSaltwindMarches(Engine engine, String campaign) {
		WorldMapService wm = engine.worldMaps();
		String regionRef = (String) engine.world()
				.materialize(op(), campaign, null, map("name", "The Saltwind Marches", "kind", "REGION"), "GM")
				.get("ref");
		String saltwindRef = (String) engine.world()
				.materialize(op(), campaign, null,
						map("name", "Saltwind", "kind", "SETTLEMENT", "parent", regionRef, "population", 14500), "GM")
				.get("ref");
		String hrafnvikRef = (String) engine.world()
				.materialize(op(), campaign, null,
						map("name", "Hrafnvik", "kind", "SETTLEMENT", "parent", regionRef, "population", 2200), "GM")
				.get("ref");
		String oakfordRef = (String) engine.world()
				.materialize(op(), campaign, null,
						map("name", "Oakford", "kind", "SETTLEMENT", "parent", regionRef, "population", 1400), "GM")
				.get("ref");
		String ironwatchRef = (String) engine.world()
				.materialize(op(), campaign, null,
						map("name", "Ironwatch", "kind", "SETTLEMENT", "parent", regionRef, "population", 3100), "GM")
				.get("ref");
		String miretonRef = (String) engine.world()
				.materialize(op(), campaign, null,
						map("name", "Mireton", "kind", "SETTLEMENT", "parent", regionRef, "population", 650), "GM")
				.get("ref");

		String sheet = (String) wm
				.sheet(op(), campaign, map("location_ref", regionRef, "scale", "COUNTRY", "unit", "MILE", "origin",
						saltwindRef, "extent", map("west", -46, "east", 62, "south", -42, "north", 42), "title",
						map("text", "The Saltwind Marches", "subtitle", "Coast, Elderwood & Frostfang Borders",
								"position", "AUTO"),
						"compass", "AUTO", "scale_bar", "IN_TITLE", "status", "LIVE"))
				.get("sheet");

		// Pass 1: Sculpted western coastline with headlands & deep sheltered bay (Hrafnvik) + offshore archipelago
		wm.put(op(), campaign, map("sheet", sheet, "elements", List.of(
				map("key", "west-coast", "kind", "COAST", "land_has", List.of(25, 0), "origin", "ESTABLISHED", "path",
						List.of(List.of(-14, 42), List.of(-17, 34), List.of(-23, 29), // northern headland
								List.of(-18, 25), List.of(-8, 23), List.of(-6, 19), List.of(-15, 16), // deep Hrafnvik bay (vik)
								List.of(-22, 13), List.of(-17, 7), List.of(-10, 2), List.of(-4, 0), // Saltwind estuary mouth
								List.of(-11, -3), List.of(-18, -8), List.of(-14, -15), List.of(-7, -21), // southern cove
								List.of(-15, -26), List.of(-21, -33), List.of(-16, -42))),
				map("key", "lantern-isle", "kind", "ISLAND", "name", "Lantern Isle", "origin", "ESTABLISHED", "outline",
						List.of(List.of(-34, 8), List.of(-28, 10), List.of(-25, 5), List.of(-27, -2), List.of(-33, -4),
								List.of(-37, 2))),
				map("key", "gull-skerry", "kind", "ISLAND", "origin", "INVENTED", "outline",
						List.of(List.of(-30, -14), List.of(-26, -13), List.of(-25, -17), List.of(-29, -18))),
				map("key", "mirror-loch", "kind", "LAKE", "name", "Mirror Loch", "origin", "ESTABLISHED", "outline",
						List.of(List.of(3, 35), List.of(10, 38), List.of(19, 37), List.of(22, 32), List.of(18, 28),
								List.of(9, 28), List.of(3, 30)),
						"label", map("at", List.of(12, 37))),
				map("key", "moon-isle", "kind", "ISLAND", "origin", "ESTABLISHED", "outline",
						List.of(List.of(11.4, 34.0), List.of(14.8, 34.2), List.of(15.4, 31.8), List.of(13.2, 30.8),
								List.of(10.8, 32.0))),
				map("key", "grey-sea", "kind", "REGION", "name", "The Grey Sea", "water", true, "origin", "ESTABLISHED",
						"at", List.of(-34, 27), "label", map("size", 13.0)))));

		// Pass 2: Cover & relief (Elderwood forest, coastal marsh, farmland, foothills, twin mountain ranges)
		wm.put(op(), campaign, map("sheet", sheet, "elements", List.of(
				map("key", "elderwood", "kind", "FOREST", "name", "The Elderwood", "origin", "ESTABLISHED", "outline",
						List.of(List.of(8, 24), List.of(24, 27), List.of(35, 18), List.of(33, 5), List.of(20, 2),
								List.of(9, 9), List.of(6, 17)),
						"label", map("at", List.of(21, 21))),
				map("key", "south-wood", "kind", "FOREST", "origin", "INVENTED", "blob",
						map("center", List.of(24, -22), "size", List.of(22, 14), "rotate", -15)),
				map("key", "reedmere", "kind", "MARSH", "name", "The Reedmere", "origin", "ESTABLISHED", "outline",
						List.of(List.of(-10, -14), List.of(4, -15), List.of(7, -24), List.of(-2, -30),
								List.of(-12, -26))),
				map("key", "vale-farms", "kind", "FARMLAND", "origin", "INVENTED", "blob",
						map("center", List.of(5, -3), "size", List.of(14, 9))),
				map("key", "copperdowns", "kind", "HILLS", "name", "The Copperdowns", "origin", "ESTABLISHED", "blob",
						map("center", List.of(14, -10), "size", List.of(18, 9), "rotate", 18)),
				map("key", "frostfangs", "kind", "MOUNTAINS", "name", "The Frostfangs", "origin", "ESTABLISHED",
						"outline",
						List.of(List.of(28, 36), List.of(48, 38), List.of(56, 26), List.of(50, 14), List.of(38, 16),
								List.of(32, 26))),
				map("key", "ashspire", "kind", "MOUNTAINS", "name", "Ashspire Crags", "origin", "ESTABLISHED",
						"outline", List.of(List.of(36, -4), List.of(54, -2), List.of(58, -18), List.of(46, -26),
								List.of(34, -16))))));

		// Pass 3: Places & classic D&D motifs (including in-forest altar and roadside inn)
		wm.put(op(), campaign,
				map("sheet", sheet, "elements", List.of(
						map("key", "saltwind", "kind", "CITY", "name", "Saltwind", "location_ref", saltwindRef, "at",
								List.of(-3, 0), "population", 14500, "rank", 1, "origin", "ESTABLISHED", "facts",
								List.of(map("coastal", true))),
						map("key", "hrafnvik", "kind", "TOWN", "name", "Hrafnvik", "location_ref", hrafnvikRef, "at",
								List.of(-6.5, 19.5), "population", 2200, "rank", 2, "origin", "ESTABLISHED", "facts",
								List.of(map("coastal", true))),
						map("key", "oakford", "kind", "TOWN", "name", "Oakford", "location_ref", oakfordRef, "at",
								List.of(18, 1), "population", 1400, "rank", 2, "origin", "ESTABLISHED"),
						map("key", "ironwatch", "kind", "TOWN", "name", "Ironwatch", "location_ref", ironwatchRef, "at",
								List.of(38, 8), "population", 3100, "rank", 2, "origin", "ESTABLISHED"),
						map("key", "mireton", "kind", "VILLAGE", "name", "Mireton", "location_ref", miretonRef, "at",
								List.of(8, -24), "population", 650, "rank", 3, "origin", "ESTABLISHED"),
						map("key", "broken-wheel", "kind", "INN", "name", "The Broken Wheel", "at", List.of(29, 4),
								"rank", 3, "origin", "ESTABLISHED"),
						map("key", "altar-hollow", "kind", "LANDMARK", "name", "Altar of the Hollow", "icon", "ALTAR",
								"at", List.of(20, 14), "rank", 3, "origin", "ESTABLISHED"),
						map("key", "lantern-beacon", "kind", "LANDMARK", "name", "Lantern Beacon", "icon", "LIGHTHOUSE",
								"at", List.of(-31, 4), "rank", 3, "origin", "ESTABLISHED"),
						map("key", "drowned-caravel", "kind", "LANDMARK", "name", "Wreck of the Gull", "icon",
								"SHIPWRECK", "at", List.of(-23, -15), "rank", 4, "origin", "ESTABLISHED"),
						map("key", "grey-keep", "kind", "LANDMARK", "name", "Wolfcrag Keep", "icon", "KEEP", "at",
								List.of(30, -14), "rank", 3, "origin", "ESTABLISHED"),
						map("key", "thorn-abbey", "kind", "LANDMARK", "name", "Thorn Abbey", "icon", "ABBEY", "at",
								List.of(-1, 13), "rank", 4, "origin", "ESTABLISHED"),
						map("key", "moonwell-shrine", "kind", "LANDMARK", "name", "Moonwell Shrine", "icon", "SHRINE",
								"at", List.of(13.1, 32.5), "rank", 4, "origin", "ESTABLISHED"),
						map("key", "old-stones", "kind", "LANDMARK", "name", "Ring of Seven", "icon", "STANDING_STONES",
								"at", List.of(14, -34), "rank", 4, "origin", "ESTABLISHED"))));

		// Pass 4: Rivers, streams, political frontier, sea lanes & roads
		wm.put(op(), campaign, map("sheet", sheet, "elements", List.of(
				map("key", "salt-river", "kind", "RIVER", "name", "River Salt", "origin", "ESTABLISHED", "path",
						List.of(List.of(48, 22), List.of(41, 16), List.of(33, 11), List.of(25, 6), List.of(21, 2.5),
								List.of(18, 1), List.of(8, -0.5), List.of(-3, 0), List.of(-5, 0))),
				map("key", "frost-beck", "kind", "STREAM", "origin", "INVENTED", "path",
						List.of(List.of(32, 34), List.of(26, 34), List.of(20, 33))),
				map("key", "north-brook", "kind", "STREAM", "origin", "INVENTED", "path",
						List.of(List.of(5, 30), List.of(1, 26), List.of(-3, 22), List.of(-6.5, 19.5))),
				map("key", "iron-march", "kind", "BORDER", "name", "The Iron March", "color", "PLUM", "origin",
						"ESTABLISHED", "path",
						List.of(List.of(26, 41), List.of(29, 28), List.of(35, 18), List.of(35, 9), List.of(33, -4),
								List.of(34, -20), List.of(38, -32), List.of(42, -41))),
				map("key", "oakford-bridge", "kind", "BRIDGE", "name", "Oakford Bridge", "crosses", "salt-river", "at",
						List.of(21.0, 2.5), "rank", 4, "origin", "ESTABLISHED"),
				map("key", "high-road", "kind", "ROAD", "name", "The King's Causeway", "origin", "ESTABLISHED", "via",
						List.of("saltwind", List.of(7, 2), "oakford", "oakford-bridge", "broken-wheel", "ironwatch")),
				map("key", "vik-road", "kind", "ROAD", "name", "Hrafnvik Way", "origin", "ESTABLISHED", "via",
						List.of("saltwind", List.of(-4, 7), "thorn-abbey", List.of(-4, 16), "hrafnvik")),
				map("key", "fen-road", "kind", "ROAD", "name", "Mire Road", "origin", "ESTABLISHED", "via",
						List.of("oakford", List.of(16, -9), List.of(13, -18), "mireton")),
				map("key", "keep-track", "kind", "TRACK", "origin", "INVENTED", "via",
						List.of("oakford", List.of(24, -6), "grey-keep")),
				map("key", "vik-lane", "kind", "SEA_LANE", "origin", "ESTABLISHED", "via",
						List.of("saltwind", List.of(-20, 4), List.of(-26, 16), List.of(-16, 20), "hrafnvik")))));

		return sheet;
	}

	private static void writeReviewFile(Path path, byte[] bytes) throws Exception {
		try {
			Files.write(path, bytes);
		} catch (java.nio.file.FileSystemException locked) {
			System.out.println("Skipped overwriting locked review file " + path + ": " + locked.getMessage());
		}
	}
}
