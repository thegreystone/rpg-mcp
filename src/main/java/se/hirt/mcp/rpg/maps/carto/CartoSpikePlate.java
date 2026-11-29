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

import se.hirt.mcp.rpg.maps.carto.CartoFont.Align;
import se.hirt.mcp.rpg.maps.carto.DrawingList.Fill;
import se.hirt.mcp.rpg.maps.carto.DrawingList.PathData;
import se.hirt.mcp.rpg.maps.carto.DrawingList.Primitive;
import se.hirt.mcp.rpg.maps.carto.DrawingList.Stamp;
import se.hirt.mcp.rpg.maps.carto.DrawingList.Stroke;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;

/**
 * Step 1.0 rendering spike plate: exercises the bundled serif font, organic roughened coastlines
 * with concentric broken waterlines, Inkarnate-style dense overlapping tree-brush forests that
 * automatically part to make clearings for in-forest landmarks, spine-weighted multi-silhouette
 * mountain & hill chains, smoothly splined tapered rivers, stitched crimson roads, and all 16
 * classic D&D landmark motifs both in situ on the map and in a specimen gallery.
 */
public final class CartoSpikePlate {

	public static final double WIDTH = 1024.0;
	public static final double HEIGHT = 768.0;
	private static final double FRAME = 22.0;

	private CartoSpikePlate() {
	}

	public static DrawingList build(CartoFont font, Set<Integer> missingOut) {
		DrawingList.Builder b = new DrawingList.Builder(WIDTH, HEIGHT).title("The Western Marches",
				"Rendering Spike · atlas-1 · vector-1");
		CartoSymbols.overland().values().forEach(b::symbol);

		// 1. Land base
		b.group("land-base", "LAND", 0, "", new Fill(PathData.rect(0, 0, WIDTH, HEIGHT), CartoSymbols.LAND_BASE));

		// Shared curved geometry for road, river, and in-forest clearing anchor
		double[][] riverCtrl = {{592, 118}, {546, 150}, {502, 188}, {456, 224}, {404, 256}, {352, 266}, {296, 258},
				{248, 248}, {224, 248}};
		double[][] riverPts = spline(roughen(riverCtrl, false, 0.08, 2, 18.0), false, 5);
		double[][] roadCtrl = {{232, 178}, {276, 204}, {322, 244}, {358, 268}, {408, 314}, {468, 352}, {552, 364},
				{648, 358}, {744, 344}};
		double[][] roadPts = spline(roughen(roadCtrl, false, 0.06, 1, 24.0), false, 5);

		// In-forest landmark coordinates (forest parts automatically around this glade!)
		double altarX = 388.0;
		double altarY = 170.0;
		double altarClearingRadius = 24.0;

		// 2. Organic forest painted with dense overlapping tree brush, automatically parting for The Altar of Doom
		double[][] forestCtrl = {{304, 114}, {354, 92}, {418, 98}, {468, 130}, {486, 180}, {456, 230}, {402, 246},
				{344, 240}, {296, 204}, {286, 156}};
		double[][] forestPoly = spline(roughen(forestCtrl, true, 0.14, 2, 16.0), true, 4);
		List<Primitive> forestPrims = new ArrayList<>();
		forestPrims.add(new Fill(PathData.polyline(forestPoly, true), CartoSymbols.FOREST_FLOOR, 0.72, false));
		// Subtle lighter glade floor inside the forest clearing around The Altar of Doom
		forestPrims.add(
				new Fill(PathData.ellipse(altarX, altarY + 3.0, altarClearingRadius * 0.92, altarClearingRadius * 0.78),
						CartoSymbols.LAND_BASE, 0.65, false));

		List<double[]> trees = scatterInPolygon(forestPoly, 10.5, 101L, 0.92, 0.42);
		double[][] forestOuter = expandFromCentroid(forestPoly, 1.08);
		for (double[] pt : scatterInPolygon(forestOuter, 15.0, 102L, 0.35, 0.45)) {
			if (!pointInPoly(pt[0], pt[1], forestPoly)) {
				trees.add(pt);
			}
		}
		trees.sort(Comparator.comparingDouble(p -> p[1]));
		String[] treeKinds = {"tree-oak", "tree-oak", "tree-warm", "tree-pine", "tree-pine"};
		for (double[] pt : trees) {
			if (StrictMath.hypot(pt[0] - altarX, pt[1] - altarY) < altarClearingRadius) {
				continue;
			}
			if (distToPolyline(pt[0], pt[1], riverPts) < 9.0 || distToPolyline(pt[0], pt[1], roadPts) < 8.5) {
				continue;
			}
			long h = CartoMath.hashLongs(201L, Math.round(pt[0] * 10), Math.round(pt[1] * 10));
			String kind = treeKinds[(int) Long.remainderUnsigned(h, treeKinds.length)];
			double sc = 0.82 + 0.34 * CartoMath.unitDouble(CartoMath.mix64(h ^ 0x99L));
			forestPrims.add(new Stamp(kind, pt[0], pt[1], sc, 0.0));
		}
		b.group("elder-wood", "FOREST", 2, "Elder Wood", forestPrims);

		// 3. Organic coastal marsh with soft uneven boundary, water pools & reeds
		double[][] marshCtrl = {{248, 294}, {296, 282}, {350, 298}, {372, 338}, {346, 380}, {292, 392}, {244, 370},
				{232, 330}};
		double[][] marshPoly = spline(roughen(marshCtrl, true, 0.14, 2, 16.0), true, 4);
		List<Primitive> marshPrims = new ArrayList<>();
		marshPrims.add(new Fill(PathData.polyline(marshPoly, true), CartoSymbols.MARSH_FILL, 0.78, false));
		for (double[] pt : scatterInPolygon(marshPoly, 26.0, 301L, 0.65, 0.38)) {
			marshPrims.add(new Stamp("marsh-pool", pt[0], pt[1], 0.9, 0.0));
		}
		for (double[] pt : scatterInPolygon(marshPoly, 17.5, 302L, 0.78, 0.42)) {
			marshPrims.add(new Stamp("reed", pt[0], pt[1], 0.95, 0.0));
		}
		b.group("sedge-fen", "MARSH", 3, "Sedge Fen", marshPrims);

		// 4. Relief: overlapping mountain massif + warm ochre foothills (cleared around Cave & Barrow)
		List<Primitive> reliefPrims = new ArrayList<>();
		double[][] hillCtrl = {{506, 152}, {556, 134}, {622, 148}, {648, 194}, {602, 242}, {534, 250}, {494, 206}};
		double[][] hillPoly = spline(roughen(hillCtrl, true, 0.10, 1, 20.0), true, 4);
		reliefPrims.add(new Fill(PathData.polyline(hillPoly, true), CartoSymbols.HILL_FILL, 0.28, false));
		List<double[]> hillPts = scatterInPolygon(hillPoly, 19.5, 401L, 0.88, 0.38);
		hillPts.sort(Comparator.comparingDouble(p -> p[1]));
		String[] hillKinds = {"hill-broad", "hill-twin", "hill-small"};
		for (double[] pt : hillPts) {
			if (distToPolyline(pt[0], pt[1], riverPts) < 12.0 || StrictMath.hypot(pt[0] - 586, pt[1] - 208) < 20.0) {
				continue;
			}
			long h = CartoMath.hashLongs(402L, Math.round(pt[0] * 10), Math.round(pt[1] * 10));
			String kind = hillKinds[(int) Long.remainderUnsigned(h, hillKinds.length)];
			reliefPrims.add(new Stamp(kind, pt[0], pt[1], 1.0, 0.0));
		}
		double[][] mtnBaseCtrl = {{526, 114}, {556, 82}, {612, 74}, {664, 100}, {666, 134}, {614, 148}, {550, 138}};
		double[][] mtnBase = spline(roughen(mtnBaseCtrl, true, 0.09, 1, 18.0), true, 3);
		reliefPrims.add(new Fill(PathData.polyline(mtnBase, true), CartoSymbols.PEAK_MID, 0.42, false));
		Object[][] peakPlacements = {{564, 84, "peak-small"}, {590, 78, "peak-spire"}, {618, 82, "peak-spire"},
				{644, 92, "peak-small"}, {544, 98, "peak-spire"}, {568, 94, "peak-tall"}, {598, 94, "peak-tall"},
				{628, 98, "peak-twin"}, {654, 108, "peak-small"}, {532, 112, "peak-small"}, {556, 110, "peak-twin"},
				{584, 110, "peak-tall"}, {612, 112, "peak-tall"}, {638, 116, "peak-spire"}, {548, 124, "peak-small"},
				{574, 126, "peak-spire"}, {602, 128, "peak-twin"}};
		for (Object[] pp : peakPlacements) {
			reliefPrims.add(new Stamp((String) pp[2], ((Number) pp[0]).doubleValue(), ((Number) pp[1]).doubleValue(),
					1.0, 0.0));
		}
		b.group("grey-crags", "MOUNTAINS", 2, "Grey Crags", reliefPrims);

		// Open-land subtle grass ticks & moor tufts
		List<Primitive> openPrims = new ArrayList<>();
		double[][] openBox = {{222, 42}, {978, 42}, {978, 405}, {222, 405}};
		for (double[] pt : scatterInPolygon(openBox, 32.0, 501L, 0.56, 0.42)) {
			if (pointInPoly(pt[0], pt[1], forestOuter) || pointInPoly(pt[0], pt[1], marshPoly)
					|| pointInPoly(pt[0], pt[1], hillPoly) || (pt[1] < 160 && pt[0] > 515)) {
				continue;
			}
			if (distToPolyline(pt[0], pt[1], riverPts) < 14.0 || distToPolyline(pt[0], pt[1], roadPts) < 14.0) {
				continue;
			}
			long h = CartoMath.hashLongs(502L, Math.round(pt[0] * 10), Math.round(pt[1] * 10));
			double r = CartoMath.unitDouble(h);
			if (r < 0.18) {
				openPrims.add(new Stamp("tuft", pt[0], pt[1]));
			} else {
				openPrims.add(new Stamp("grass", pt[0], pt[1]));
			}
		}
		b.group("open-country", "LAND", 0, "", openPrims);

		// 5. Organic roughened sea coastline + archipelago islets + properly oriented outward broken waterlines
		double[][] coastCtrl = {{204, 14}, {210, 66}, {198, 120}, {228, 178}, {244, 214}, {226, 250}, {210, 304},
				{192, 356}, {204, 414}, {234, 476}, {224, 548}, {206, 636}, {214, 756}};
		double[][] coastPts = spline(roughen(coastCtrl, false, 0.15, 3, 10.0), false, 3);
		double[][] island1Ctrl = {{88, 246}, {122, 236}, {148, 258}, {146, 294}, {114, 314}, {78, 302}, {68, 272}};
		double[][] island1 = spline(roughen(island1Ctrl, true, 0.14, 2, 10.0), true, 3);
		double[][] isletCtrl = {{146, 314}, {158, 310}, {162, 322}, {150, 328}, {140, 322}};
		double[][] islet = spline(roughen(isletCtrl, true, 0.12, 1, 8.0), true, 3);

		PathData coastPath = PathData.polyline(coastPts, false);
		PathData island1Path = PathData.polyline(island1, true);
		PathData isletPath = PathData.polyline(islet, true);

		PathData.Builder seaBuilder = PathData.builder().moveTo(10, 10).lineTo(coastPts[0][0], coastPts[0][1]);
		for (int i = 1; i < coastPts.length; i++) {
			seaBuilder.lineTo(coastPts[i][0], coastPts[i][1]);
		}
		seaBuilder.lineTo(10, 756).close().append(island1Path).append(isletPath);

		List<Primitive> seaPrims = new ArrayList<>();
		seaPrims.add(new Fill(seaBuilder.build(), CartoSymbols.SEA_BASE, 1.0, true));

		// Subtle 16-wind portolan compass rhumb lines in open sea aligned with the ornate compass rose
		double rcx = 106.0;
		double rcy = 652.0;
		for (int i = 0; i < 16; i++) {
			double rad = CartoMath.degToRad(i * 22.5);
			double dx = StrictMath.cos(rad);
			double dy = StrictMath.sin(rad);
			double maxDist = 0.0;
			for (double d = 58.0; d <= 680.0; d += 6.0) {
				double tx = rcx + dx * d;
				double ty = rcy + dy * d;
				if (tx <= 24.0 || ty <= 24.0 || ty >= 744.0 || distToPolyline(tx, ty, coastPts) < 12.0 || tx >= 216.0
						|| pointInPoly(tx, ty, island1) || distToPolyline(tx, ty, island1) < 12.0
						|| pointInPoly(tx, ty, islet)) {
					break;
				}
				maxDist = d;
			}
			if (maxDist > 64.0) {
				double x1 = rcx + dx * 58.0;
				double y1 = rcy + dy * 58.0;
				double x2 = rcx + dx * maxDist;
				double y2 = rcy + dy * maxDist;
				seaPrims.add(new Stroke(PathData.polyline(new double[][] {{x1, y1}, {x2, y2}}, false),
						CartoSymbols.SHORE_BAND, (i % 4 == 0) ? 0.28 : 0.16, (i % 4 == 0) ? 0.62 : 0.44));
			}
		}

		for (double[] band : new double[][] {{20.0, 0.18}, {11.0, 0.28}, {4.5, 0.44}}) {
			seaPrims.add(new Stroke(coastPath, CartoSymbols.SHORE_BAND, band[1], band[0]));
			seaPrims.add(new Stroke(island1Path, CartoSymbols.SHORE_BAND, band[1], band[0]));
			seaPrims.add(new Stroke(isletPath, CartoSymbols.SHORE_BAND, band[1], band[0]));
		}
		// Outward sea-side broken coastal waterlines (mainland coast offset -d = west, CW island offset +d = outward)
		for (double[] wl : new double[][] {{5.5, 0.50, 18.0, 8.0}, {11.5, 0.34, 13.0, 13.0}, {18.5, 0.20, 9.0, 17.0}}) {
			PathData offCoast = PathData.polyline(offsetPolyline(coastPts, -wl[0], false), false);
			PathData offIsland = PathData.polyline(offsetPolyline(island1, wl[0], true), true);
			seaPrims.add(new Stroke(offCoast, CartoSymbols.WAVE_INK, wl[1], 0.7, new double[] {wl[2], wl[3]}));
			seaPrims.add(new Stroke(offIsland, CartoSymbols.WAVE_INK, wl[1], 0.7, new double[] {wl[2] * 0.7, wl[3]}));
		}
		seaPrims.add(new Stroke(coastPath, CartoSymbols.INK, 1.0, 1.35));
		seaPrims.add(new Stroke(island1Path, CartoSymbols.INK, 1.0, 1.25));
		seaPrims.add(new Stroke(isletPath, CartoSymbols.INK, 1.0, 1.05));

		double[][] seaBox = {{34, 42}, {182, 42}, {182, 608}, {34, 608}};
		for (double[] pt : scatterInPolygon(seaBox, 40.0, 601L, 0.58, 0.36)) {
			if (!pointInPoly(pt[0], pt[1], island1) && !pointInPoly(pt[0], pt[1], islet)
					&& distToPolyline(pt[0], pt[1], island1) > 18.0 && distToPolyline(pt[0], pt[1], coastPts) > 22.0
					&& StrictMath.hypot(pt[0] - 134, pt[1] - 388) > 26.0) {
				seaPrims.add(new Stamp("wave", pt[0], pt[1]));
			}
		}
		b.group("western-sea", "SEA", 1, "Western Sea", seaPrims);

		// 6. Tapered, smoothly splined river widening from mountain source to estuary mouth
		List<Primitive> riverPrims = new ArrayList<>();
		int segs = 6;
		for (int s = 0; s < segs; s++) {
			int i0 = (s * (riverPts.length - 1)) / segs;
			int i1 = ((s + 1) * (riverPts.length - 1)) / segs;
			double[][] slice = slicePolyline(riverPts, i0, i1);
			double frac = (s + 0.5) / segs;
			double w = 1.0 + 3.0 * frac;
			PathData sp = PathData.polyline(slice, false);
			riverPrims.add(new Stroke(sp, CartoSymbols.SHORE_BAND, 0.50, w + 2.6));
			riverPrims.add(new Stroke(sp, CartoSymbols.RIVER_BLUE, 1.0, w));
			if (w >= 2.4) {
				riverPrims.add(new Stroke(sp, CartoSymbols.RIVER_LIGHT, 0.45, w * 0.38));
			}
		}
		riverPrims.add(font.layoutAlongPolyline("River Avel", true, false, riverPts, 0.50, -7.5, 11.5, 0.5,
				CartoSymbols.WATER_LABEL, CartoSymbols.HALO, 2.6, 0.88, missingOut));
		b.group("river-avel", "RIVER", 2, "River Avel", riverPrims);

		// 7. Winding stitched crimson road & dashed woodland track
		PathData roadPath = PathData.polyline(roadPts, false);
		double[][] trackPts = spline(
				roughen(new double[][] {{408, 314}, {456, 286}, {502, 254}, {546, 224}}, false, 0.06, 1, 22.0), false,
				4);
		PathData trackPath = PathData.polyline(trackPts, false);
		b.group("high-road", "ROAD", 2, "The High Road", new Stroke(roadPath, CartoSymbols.ROAD_CASING, 0.92, 3.8),
				new Stroke(roadPath, CartoSymbols.ROAD_RED, 1.0, 1.45),
				new Stroke(roadPath, CartoSymbols.ROAD_RED, 0.85, 3.4, new double[] {0.65, 3.4}),
				new Stroke(trackPath, CartoSymbols.ROAD_LABEL, 0.88, 1.15, new double[] {3.5, 3.0}),
				font.layoutAlongPolyline("The High Road", true, false, roadPts, 0.42, 11.5, 10.0, 0.35,
						CartoSymbols.ROAD_LABEL, CartoSymbols.HALO, 2.4, 0.88, missingOut));

		// 8. Core settlements
		b.group("port-haven", "CITY", 1, "Port Haven", new Stamp("dot-city", 228, 178),
				font.layoutHorizontal("Port Haven", false, true, 237, 182, 14.5, 0.15, Align.LEFT, 0.0,
						CartoSymbols.INK, CartoSymbols.HALO, 3.2, 0.9, missingOut));
		b.group("ashford", "TOWN", 3, "Ashford", new Stamp("dot-town", 408, 314),
				font.layoutHorizontal("Ashford", false, false, 416, 318, 11.5, 0.0, Align.LEFT, 0.0, CartoSymbols.INK,
						CartoSymbols.HALO, 2.8, 0.9, missingOut));

		// 9. All 16 classic D&D landmark motifs placed in immersive locations on the map!
		// In the carved clearing at the heart of Elder Wood:
		placeLandmark(b, font, "altar-of-doom", "icon-altar", "The Altar of Doom", altarX, altarY, 1.05, 0.0, 16.5,
				Align.CENTER, missingOut);
		// Offshore & coastal:
		placeLandmark(b, font, "stormwatch-light", "icon-lighthouse", "Stormwatch Light", 110, 266, 0.95, 0.0, 17.5,
				Align.CENTER, missingOut);
		placeLandmark(b, font, "gilded-heron", "icon-shipwreck", "The Gilded Heron", 132, 390, 1.0, 0.0, 17.0,
				Align.CENTER, missingOut);
		placeLandmark(b, font, "vaelors-watch", "icon-tower", "Vaelor’s Watch", 242, 100, 0.95, 0.0, 17.0, Align.CENTER,
				missingOut);
		// Northern downs & mountains:
		placeLandmark(b, font, "whispering-ring", "icon-stones", "Whispering Ring", 322, 62, 0.95, 0.0, 16.5,
				Align.CENTER, missingOut);
		placeLandmark(b, font, "blackspire", "icon-obelisk", "Blackspire", 464, 68, 0.95, 0.0, 16.5, Align.CENTER,
				missingOut);
		placeLandmark(b, font, "wyrmfang-cavern", "icon-cave", "Wyrmfang Cavern", 652, 134, 0.95, 0.0, 16.5,
				Align.CENTER, missingOut);
		// Foothills, track & central valley:
		placeLandmark(b, font, "halrics-barrow", "icon-barrow", "King Halric’s Barrow", 588, 208, 0.95, 0.0, 16.0,
				Align.CENTER, missingOut);
		placeLandmark(b, font, "outrider-camp", "icon-camp", "Outrider Camp", 500, 290, 0.95, 0.0, 16.0, Align.CENTER,
				missingOut);
		placeLandmark(b, font, "wayfarers-shrine", "icon-shrine", "Wayfarer’s Shrine", 560, 381, 0.95, 0.0, 16.5,
				Align.CENTER, missingOut);
		placeLandmark(b, font, "red-lantern-inn", "icon-inn", "The Red Lantern Inn", 652, 344, 0.98, 0.0, 28.0,
				Align.CENTER, missingOut);
		// Eastern march (under title cartouche, above specimen panel):
		placeLandmark(b, font, "highwall-keep", "icon-keep", "Highwall Keep", 748, 342, 1.0, 0.0, 17.0, Align.CENTER,
				missingOut);
		placeLandmark(b, font, "st-orins-abbey", "icon-abbey", "St. Orin’s Abbey", 704, 240, 0.95, 0.0, 17.0,
				Align.CENTER, missingOut);
		placeLandmark(b, font, "shattered-keep", "icon-ruin", "Shattered Keep", 812, 204, 0.95, 0.0, 16.5, Align.CENTER,
				missingOut);
		placeLandmark(b, font, "iron-sentinel", "icon-statue", "The Iron Sentinel", 864, 342, 0.95, 0.0, 17.5,
				Align.CENTER, missingOut);
		placeLandmark(b, font, "rift-of-ash", "icon-portal", "Rift of Ash", 928, 210, 0.95, 0.0, 17.0, Align.CENTER,
				missingOut);
		placeLandmark(b, font, "starfall-pit", "icon-crater", "Starfall Pit", 922, 294, 0.95, 0.0, 16.5, Align.CENTER,
				missingOut);

		// Region spaced-capitals labels
		b.group("elder-wood-label", "REGION", 2, "ELDER WOOD",
				font.layoutHorizontal("ELDER WOOD", false, true, 386, 123, 12.5, 2.6, Align.CENTER, 0.0,
						CartoSymbols.FOREST_LABEL, CartoSymbols.HALO, 3.2, 0.92, missingOut));
		b.group("grey-crags-label", "REGION", 2, "GREY CRAGS", font.layoutHorizontal("GREY CRAGS", false, false, 602,
				56, 12.0, 2.6, Align.CENTER, 0.0, CartoSymbols.REGION_LABEL, CartoSymbols.HALO, 3.0, 0.9, missingOut));
		b.group("sedge-fen-label", "REGION", 3, "SEDGE FEN", font.layoutHorizontal("SEDGE FEN", false, false, 302, 344,
				10.5, 2.0, Align.CENTER, 0.0, CartoSymbols.FOREST_LABEL, CartoSymbols.HALO, 2.6, 0.88, missingOut));

		// 10. Landmark & Typography specimen panel (bottom-right)
		buildSpecimenPanel(b, font, missingOut);

		// 11. Title cartouche with embedded scale bar (top-right)
		buildCartouche(b, font, 686, 38, 300, 102, "The Western Marches", "Rendering Spike · atlas-1", "20 miles",
				108.0, missingOut);

		// 12. Ornate celestial navy & gilded-brass astrolabe compass rose (bottom-left over sea)
		buildCompass(b, font, 106, 652, 0.98, missingOut);

		// 13. Opaque map frame with double ink rule
		PathData frameBand = PathData.builder().append(PathData.rect(0, 0, WIDTH, HEIGHT))
				.append(PathData.rect(FRAME, FRAME, WIDTH - 2 * FRAME, HEIGHT - 2 * FRAME)).build();
		b.group("frame", "FRAME", 0, "", new Fill(frameBand, CartoSymbols.FRAME_BAND, 1.0, true),
				new Stroke(PathData.rect(11, 11, WIDTH - 22, HEIGHT - 22), CartoSymbols.INK, 1.0, 2.4),
				new Stroke(PathData.rect(FRAME, FRAME, WIDTH - 2 * FRAME, HEIGHT - 2 * FRAME), CartoSymbols.INK, 1.0,
						1.0));

		return b.build();
	}

	private static void placeLandmark(
		DrawingList.Builder b, CartoFont font, String key, String symId, String label, double x, double y, double scale,
		double dx, double dy, Align align, Set<Integer> missingOut) {
		b.group(key, "LANDMARK", 3, label, new Stamp(symId, x, y, scale, 0.0), font.layoutHorizontal(label, true, false,
				x + dx, y + dy, 9.8, 0.0, align, 0.0, CartoSymbols.INK, CartoSymbols.HALO, 2.5, 0.92, missingOut));
	}

	private static void buildSpecimenPanel(DrawingList.Builder b, CartoFont font, Set<Integer> missingOut) {
		double px = 258.0;
		double py = 414.0;
		double pw = 728.0;
		double ph = 320.0;
		List<Primitive> prims = new ArrayList<>();
		prims.add(new Fill(PathData.roundedRect(px + 2.0, py + 2.5, pw, ph, 8.0), CartoSymbols.INK, 0.16, false));
		prims.add(new Fill(PathData.roundedRect(px, py, pw, ph, 8.0), CartoSymbols.CARTOUCHE_BG, 0.96, false));
		prims.add(new Stroke(PathData.roundedRect(px, py, pw, ph, 8.0), CartoSymbols.INK, 0.9, 1.1));
		prims.add(new Stroke(PathData.roundedRect(px + 4, py + 4, pw - 8, ph - 8, 5.0), CartoSymbols.INK, 0.45, 0.6));

		prims.add(font.layoutHorizontal("CLASSIC D&D LANDMARK MOTIFS  (1.15× CLOSE-UP)", false, true, px + 18, py + 24,
				11.0, 1.5, Align.LEFT, 0.0, CartoSymbols.REGION_LABEL, 0, 0.0, 0.0, missingOut));

		// Two balanced rows showcasing all 17 motifs (9 + 8 centered)
		String[][] row1 = {{"icon-altar", "ALTAR"}, {"icon-obelisk", "OBELISK"}, {"icon-ruin", "RUIN"},
				{"icon-tower", "TOWER"}, {"icon-cave", "CAVE"}, {"icon-shrine", "SHRINE"}, {"icon-stones", "STONES"},
				{"icon-barrow", "BARROW"}, {"icon-keep", "KEEP"}};
		String[][] row2 = {{"icon-abbey", "ABBEY"}, {"icon-lighthouse", "LIGHTHOUSE"}, {"icon-shipwreck", "SHIPWRECK"},
				{"icon-portal", "PORTAL"}, {"icon-camp", "CAMP"}, {"icon-statue", "STATUE"}, {"icon-crater", "CRATER"},
				{"icon-inn", "INN"}};

		double sx0 = px + 44;
		double spacing = (pw - 88) / 8.0;
		for (int i = 0; i < row1.length; i++) {
			double sx = sx0 + i * spacing;
			prims.add(new Stamp(row1[i][0], sx, py + 56, 1.15, 0.0));
			prims.add(font.layoutHorizontal(row1[i][1], false, false, sx, py + 80, 8.2, 0.5, Align.CENTER, 0.0,
					CartoSymbols.INK, 0, 0.0, 0.0, missingOut));
		}
		double sx2 = sx0 + spacing * 0.5;
		for (int i = 0; i < row2.length; i++) {
			double sx = sx2 + i * spacing;
			prims.add(new Stamp(row2[i][0], sx, py + 114, 1.15, 0.0));
			prims.add(font.layoutHorizontal(row2[i][1], false, false, sx, py + 138, 8.2, 0.5, Align.CENTER, 0.0,
					CartoSymbols.INK, 0, 0.0, 0.0, missingOut));
		}

		prims.add(new Stroke(PathData.polyline(new double[][] {{px + 18, py + 152}, {px + pw - 18, py + 152}}, false),
				CartoSymbols.INK, 0.3, 0.7));

		// Compact lettering & kerning specimen below
		double tx = px + 22;
		double ty = py + 178;
		prims.add(font.layoutHorizontal("Rank 1 City (Semibold 15.5 px):  Greyfall & Wexbridge — AV To We", false, true,
				tx, ty, 15.5, 0.1, Align.LEFT, 0.0, CartoSymbols.INK, CartoSymbols.HALO, 2.8, 0.85, missingOut));
		ty += 27;
		prims.add(font.layoutHorizontal("Rank 2–3 Town (Regular 12.5 px):  Dunmore · Blackford Crossing — VA Yo Ta",
				false, false, tx, ty, 12.5, 0.0, Align.LEFT, 0.0, CartoSymbols.INK, CartoSymbols.HALO, 2.4, 0.85,
				missingOut));
		ty += 24;
		prims.add(font.layoutHorizontal("Rank 4 Village (Italic 11 px):  Hob’s Ford, Gant’s Bend — fi, fl, VA, To, We",
				true, false, tx, ty, 11.0, 0.0, Align.LEFT, 0.0, CartoSymbols.INK, CartoSymbols.HALO, 2.2, 0.85,
				missingOut));
		ty += 24;
		prims.add(font.layoutHorizontal("REGION & COVER (SPACED CAPS 12.5 PX):  THE WEEPING FEN · MERE", false, false,
				tx, ty, 12.5, 2.0, Align.LEFT, 0.0, CartoSymbols.REGION_LABEL, CartoSymbols.HALO, 2.4, 0.85,
				missingOut));
		ty += 24;
		prims.add(font.layoutHorizontal("Water Italic (11.5 px):  The Ceyne · Sea of Glass — Étoile, Øresund, Łódź",
				true, false, tx, ty, 11.5, 0.3, Align.LEFT, 0.0, CartoSymbols.WATER_LABEL, CartoSymbols.HALO, 2.4, 0.85,
				missingOut));
		ty += 22;
		prims.add(font.layoutHorizontal("Road Italic (10 px):  Drovers’ Road — Latin-1 & Ext-A: Ångström, Crème, Žižka",
				true, false, tx, ty, 10.0, 0.2, Align.LEFT, 0.0, CartoSymbols.ROAD_LABEL, CartoSymbols.HALO, 2.0, 0.85,
				missingOut));

		b.group("specimen-panel", "SPECIMEN", 0, "Landmark motif and lettering specimen", prims);
	}

	private static void buildCartouche(
		DrawingList.Builder b, CartoFont font, double x, double y, double w, double h, String title, String subtitle,
		String scaleLabel, double barWidth, Set<Integer> missingOut) {
		List<Primitive> prims = new ArrayList<>();
		prims.add(new Fill(PathData.roundedRect(x + 2.5, y + 3.0, w, h, 9.0), CartoSymbols.INK, 0.22, false));
		prims.add(new Fill(PathData.roundedRect(x, y, w, h, 9.0), CartoSymbols.CARTOUCHE_BG, 0.96, false));
		prims.add(new Stroke(PathData.roundedRect(x, y, w, h, 9.0), CartoSymbols.INK, 1.0, 1.25));
		prims.add(new Stroke(PathData.roundedRect(x + 4.5, y + 4.5, w - 9.0, h - 9.0, 6.0), CartoSymbols.INK, 0.55,
				0.65));

		double cx = x + w * 0.5;
		prims.add(font.layoutHorizontal(title, false, true, cx, y + 32, 20.5, 0.8, Align.CENTER, 0.0, CartoSymbols.INK,
				0, 0.0, 0.0, missingOut));
		if (subtitle != null && !subtitle.isBlank()) {
			prims.add(font.layoutHorizontal(subtitle, true, false, cx, y + 51, 11.0, 0.4, Align.CENTER, 0.0,
					CartoSymbols.SUBTITLE_INK, 0, 0.0, 0.0, missingOut));
		}

		double bx = cx - barWidth * 0.5;
		double by = y + h - 20.0;
		double half = barWidth * 0.5;
		prims.add(new Fill(PathData.rect(bx, by, half, 4.5), CartoSymbols.INK, 1.0, false));
		prims.add(new Fill(PathData.rect(bx + half, by, half, 4.5), CartoSymbols.CARTOUCHE_BG, 1.0, false));
		prims.add(new Stroke(PathData.rect(bx, by, barWidth, 4.5), CartoSymbols.INK, 1.0, 0.8));
		prims.add(font.layoutHorizontal("0", false, false, bx, by - 4.0, 9.5, 0.0, Align.CENTER, 0.0, CartoSymbols.INK,
				0, 0.0, 0.0, missingOut));
		prims.add(font.layoutHorizontal(scaleLabel, false, false, bx + barWidth, by - 4.0, 9.5, 0.0, Align.CENTER, 0.0,
				CartoSymbols.INK, 0, 0.0, 0.0, missingOut));

		b.group("title-cartouche", "TITLE", 0, title, prims);
	}

	private static void buildCompass(
		DrawingList.Builder b, CartoFont font, double cx, double cy, double scale, Set<Integer> missingOut) {
		List<Primitive> prims = new ArrayList<>();
		prims.add(new Stamp("compass-ornate", cx, cy, scale, 0.0));
		prims.add(font.layoutHorizontal("N", false, true, cx, cy - 46.2 * scale, 12.0 * scale, 0.0, Align.CENTER, 0.0,
				CartoSymbols.COMPASS_NAVY_DEEP, CartoSymbols.SHORE_BAND, 2.0, 0.68, missingOut));
		prims.add(font.layoutHorizontal("S", false, false, cx, cy + 52.8 * scale, 10.2 * scale, 0.0, Align.CENTER, 0.0,
				CartoSymbols.COMPASS_NAVY_DEEP, CartoSymbols.SHORE_BAND, 1.8, 0.64, missingOut));
		prims.add(font.layoutHorizontal("E", false, false, cx + 49.0 * scale, cy + 3.4 * scale, 10.2 * scale, 0.0,
				Align.CENTER, 0.0, CartoSymbols.COMPASS_NAVY_DEEP, CartoSymbols.SHORE_BAND, 1.8, 0.64, missingOut));
		prims.add(font.layoutHorizontal("W", false, false, cx - 49.0 * scale, cy + 3.4 * scale, 10.2 * scale, 0.0,
				Align.CENTER, 0.0, CartoSymbols.COMPASS_NAVY_DEEP, CartoSymbols.SHORE_BAND, 1.8, 0.64, missingOut));

		b.group("compass", "COMPASS", 0, "Compass", prims);
	}

	// ---- Local deterministic geometry helpers ----

	private static double[][] roughen(double[][] pts, boolean closed, double amp, int levels, double minLen) {
		double[][] cur = pts;
		for (int lv = 0; lv < levels; lv++) {
			List<double[]> out = new ArrayList<>(cur.length * 2);
			int count = closed ? cur.length : cur.length - 1;
			for (int i = 0; i < count; i++) {
				double[] a = cur[i];
				double[] b = cur[(i + 1) % cur.length];
				out.add(a);
				double dx = b[0] - a[0];
				double dy = b[1] - a[1];
				double d = StrictMath.hypot(dx, dy);
				if (d > minLen && amp > 0.0) {
					long ax = Math.round(a[0] * 100);
					long ay = Math.round(a[1] * 100);
					long bx = Math.round(b[0] * 100);
					long by = Math.round(b[1] * 100);
					boolean flipped = (bx < ax) || (bx == ax && by < ay);
					long k0 = flipped ? bx : ax;
					long k1 = flipped ? by : ay;
					long k2 = flipped ? ax : bx;
					long k3 = flipped ? ay : by;
					long hOff = CartoMath.hashLongs(77L, lv, k0, k1, k2, k3);
					long hT = CartoMath.hashLongs(89L, lv, k0, k1, k2, k3);
					double sign = flipped ? -1.0 : 1.0;
					double off = (CartoMath.unitDouble(hOff) * 2.0 - 1.0) * amp * d * sign;
					double t = 0.42 + 0.16 * CartoMath.unitDouble(hT);
					if (flipped) {
						t = 1.0 - t;
					}
					double mx = a[0] + dx * t - (dy / d) * off;
					double my = a[1] + dy * t + (dx / d) * off;
					out.add(new double[] {mx, my});
				}
			}
			if (!closed) {
				out.add(cur[cur.length - 1]);
			}
			cur = out.toArray(double[][]::new);
		}
		return cur;
	}

	private static double[][] spline(double[][] pts, boolean closed, int stepsPerSeg) {
		int n = pts.length;
		if (n < 3) {
			return pts;
		}
		List<double[]> out = new ArrayList<>(n * stepsPerSeg + 1);
		int segs = closed ? n : n - 1;
		for (int i = 0; i < segs; i++) {
			double[] p0 = getPt(pts, i - 1, closed);
			double[] p1 = getPt(pts, i, closed);
			double[] p2 = getPt(pts, i + 1, closed);
			double[] p3 = getPt(pts, i + 2, closed);
			double t0 = 0.0;
			double t1 = t0 + Math.sqrt(Math.max(1e-6, StrictMath.hypot(p1[0] - p0[0], p1[1] - p0[1])));
			double t2 = t1 + Math.sqrt(Math.max(1e-6, StrictMath.hypot(p2[0] - p1[0], p2[1] - p1[1])));
			double t3 = t2 + Math.sqrt(Math.max(1e-6, StrictMath.hypot(p3[0] - p2[0], p3[1] - p2[1])));
			for (int s = 0; s < stepsPerSeg; s++) {
				double t = t1 + (t2 - t1) * (s / (double) stepsPerSeg);
				out.add(evalCentripetal(p0, p1, p2, p3, t0, t1, t2, t3, t));
			}
		}
		if (!closed) {
			out.add(pts[n - 1]);
		}
		return out.toArray(double[][]::new);
	}

	private static double[] evalCentripetal(
		double[] p0, double[] p1, double[] p2, double[] p3, double t0, double t1, double t2, double t3, double t) {
		double[] a1 = lerpPt(p0, p1, (t - t0) / Math.max(1e-6, t1 - t0));
		double[] a2 = lerpPt(p1, p2, (t - t1) / Math.max(1e-6, t2 - t1));
		double[] a3 = lerpPt(p2, p3, (t - t2) / Math.max(1e-6, t3 - t2));
		double[] b1 = lerpPt(a1, a2, (t - t0) / Math.max(1e-6, t2 - t0));
		double[] b2 = lerpPt(a2, a3, (t - t1) / Math.max(1e-6, t3 - t1));
		return lerpPt(b1, b2, (t - t1) / Math.max(1e-6, t2 - t1));
	}

	private static double[] lerpPt(double[] a, double[] b, double u) {
		return new double[] {a[0] + (b[0] - a[0]) * u, a[1] + (b[1] - a[1]) * u};
	}

	private static double[] getPt(double[][] pts, int idx, boolean closed) {
		int n = pts.length;
		if (closed) {
			return pts[((idx % n) + n) % n];
		}
		if (idx < 0) {
			return new double[] {2 * pts[0][0] - pts[1][0], 2 * pts[0][1] - pts[1][1]};
		}
		if (idx >= n) {
			return new double[] {2 * pts[n - 1][0] - pts[n - 2][0], 2 * pts[n - 1][1] - pts[n - 2][1]};
		}
		return pts[idx];
	}

	private static double[][] offsetPolyline(double[][] pts, double dist, boolean closed) {
		int n = pts.length;
		double[][] out = new double[n][2];
		for (int i = 0; i < n; i++) {
			double[] prev = closed ? pts[(i - 1 + n) % n] : pts[Math.max(0, i - 1)];
			double[] next = closed ? pts[(i + 1) % n] : pts[Math.min(n - 1, i + 1)];
			double dx = next[0] - prev[0];
			double dy = next[1] - prev[1];
			double len = StrictMath.hypot(dx, dy);
			if (len < 1e-6) {
				out[i] = pts[i];
			} else {
				out[i][0] = pts[i][0] + (dy / len) * dist;
				out[i][1] = pts[i][1] - (dx / len) * dist;
			}
		}
		return out;
	}

	private static double[][] expandFromCentroid(double[][] poly, double factor) {
		double cx = 0;
		double cy = 0;
		for (double[] p : poly) {
			cx += p[0];
			cy += p[1];
		}
		cx /= poly.length;
		cy /= poly.length;
		double[][] out = new double[poly.length][2];
		for (int i = 0; i < poly.length; i++) {
			out[i][0] = cx + (poly[i][0] - cx) * factor;
			out[i][1] = cy + (poly[i][1] - cy) * factor;
		}
		return out;
	}

	private static List<double[]> scatterInPolygon(double[][] poly, double sp, long seed, double keep, double jitter) {
		double minX = Double.POSITIVE_INFINITY;
		double maxX = Double.NEGATIVE_INFINITY;
		double minY = Double.POSITIVE_INFINITY;
		double maxY = Double.NEGATIVE_INFINITY;
		for (double[] p : poly) {
			minX = Math.min(minX, p[0]);
			maxX = Math.max(maxX, p[0]);
			minY = Math.min(minY, p[1]);
			maxY = Math.max(maxY, p[1]);
		}
		double rowH = sp * 0.82;
		int y0 = (int) Math.floor(minY / rowH) - 1;
		int y1 = (int) Math.ceil(maxY / rowH) + 1;
		int x0 = (int) Math.floor(minX / sp) - 1;
		int x1 = (int) Math.ceil(maxX / sp) + 1;
		List<double[]> out = new ArrayList<>();
		for (int iy = y0; iy <= y1; iy++) {
			double stagger = (iy & 1) != 0 ? 0.5 : 0.0;
			for (int ix = x0; ix <= x1; ix++) {
				if (CartoMath.unitDouble(CartoMath.hashLongs(seed, 1L, ix, iy)) > keep) {
					continue;
				}
				double jx = (CartoMath.unitDouble(CartoMath.hashLongs(seed, 2L, ix, iy)) - 0.5) * 2.0 * jitter;
				double jy = (CartoMath.unitDouble(CartoMath.hashLongs(seed, 3L, ix, iy)) - 0.5) * 2.0 * jitter;
				double x = (ix + stagger + jx) * sp;
				double y = (iy + jy) * rowH;
				if (pointInPoly(x, y, poly)) {
					out.add(new double[] {x, y});
				}
			}
		}
		return out;
	}

	private static boolean pointInPoly(double x, double y, double[][] poly) {
		boolean inside = false;
		int n = poly.length;
		for (int i = 0, j = n - 1; i < n; j = i++) {
			double xi = poly[i][0];
			double yi = poly[i][1];
			double xj = poly[j][0];
			double yj = poly[j][1];
			if (((yi > y) != (yj > y)) && (x < (xj - xi) * (y - yi) / (yj - yi) + xi)) {
				inside = !inside;
			}
		}
		return inside;
	}

	private static double distToPolyline(double px, double py, double[][] pts) {
		double best = Double.POSITIVE_INFINITY;
		for (int i = 0; i < pts.length - 1; i++) {
			double ax = pts[i][0];
			double ay = pts[i][1];
			double bx = pts[i + 1][0];
			double by = pts[i + 1][1];
			double vx = bx - ax;
			double vy = by - ay;
			double l2 = vx * vx + vy * vy;
			double u = l2 < 1e-9 ? 0.0 : Math.max(0.0, Math.min(1.0, ((px - ax) * vx + (py - ay) * vy) / l2));
			double d = StrictMath.hypot(px - (ax + u * vx), py - (ay + u * vy));
			if (d < best) {
				best = d;
			}
		}
		return best;
	}

	private static double[][] slicePolyline(double[][] pts, int i0, int i1) {
		int len = Math.max(2, i1 - i0 + 1);
		double[][] out = new double[len][2];
		for (int k = 0; k < len; k++) {
			out[k] = pts[Math.min(pts.length - 1, i0 + k)];
		}
		return out;
	}
}
