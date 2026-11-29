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
import se.hirt.mcp.rpg.maps.carto.CartoGeometry.CanvasTransform;
import se.hirt.mcp.rpg.maps.carto.CartoGeometry.ExtentFt;
import se.hirt.mcp.rpg.maps.carto.Cartographer.RenderResult;
import se.hirt.mcp.rpg.maps.carto.DrawingList.ElementGroup;
import se.hirt.mcp.rpg.maps.carto.DrawingList.Primitive;
import se.hirt.mcp.rpg.maps.carto.DrawingList.Stamp;
import se.hirt.mcp.rpg.protocol.Ref;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static se.hirt.mcp.rpg.TestCampaigns.*;

/**
 * Verifies the D19 locality contract measured in canonical feet:
 * <ul>
 * <li>Enlarging one forest moves zero stamps in any other element.</li>
 * <li>Adding a landmark inside a forest carves a local glade without moving any outside tree.</li>
 * <li>Editing one coast control point reshapes only its adjacent stretches.</li>
 * <li>Within a zoom ladder level, a scale change only adds or removes stamps (never moves
 * one).</li>
 * <li>Zooming in with {@code window} keeps coarser coast vertices and only adds finer wobbles.</li>
 * <li>Worst-case heavily overlapping covers stay strictly at or below
 * {@value CartoStyle#MAX_STAMPS} stamps and report {@code DETAIL_THINNED}.</li>
 * </ul>
 */
class LocalityTest {

	@Test
	void enlargingOneWoodAndAddingInForestLandmarkDoNotMoveOtherStampsInFeet() throws Exception {
		try (Engine engine = engine(tempDb("locality-woods"))) {
			String campaign = committedCampaign(engine);
			engine.sessions().bootstrap(op(), campaign, null);
			WorldMapService wm = engine.worldMaps();

			String regionRef = (String) engine.world()
					.materialize(op(), campaign, null, map("name", "Twin Woods Shire", "kind", "REGION"), "GM")
					.get("ref");
			String sheet = (String) wm
					.sheet(op(), campaign, map("location_ref", regionRef, "scale", "COUNTRY", "unit", "MILE", "origin",
							"Crossroads", "extent", map("west", -40, "east", 40, "south", -30, "north", 30)))
					.get("sheet");

			wm.put(op(), campaign,
					map("sheet", sheet, "elements",
							List.of(map("key", "west-wood", "kind", "FOREST", "name", "West Wood", "origin", "INVENTED",
									"blob", map("center", List.of(-20, 0), "size", List.of(16, 14))),
									map("key", "east-wood", "kind", "FOREST", "name", "East Wood", "origin", "INVENTED",
											"blob", map("center", List.of(20, 0), "size", List.of(16, 14))),
									map("key", "north-hills", "kind", "HILLS", "origin", "INVENTED", "blob",
											map("center", List.of(0, 18), "size", List.of(18, 8))))));

			RenderResult r1 = render(engine, sheet, "GM", null);
			List<String> eastBefore = stampFeetKeys(r1, "east-wood");
			List<String> hillsBefore = stampFeetKeys(r1, "north-hills");
			assertFalse(eastBefore.isEmpty(), "Expected tree stamps in east-wood");
			assertFalse(hillsBefore.isEmpty(), "Expected hill stamps in north-hills");

			// 1. Enlarge west-wood dramatically — east-wood and north-hills stamps must stay bit-for-bit identical in feet
			wm.put(op(), campaign,
					map("sheet", sheet, "elements",
							List.of(map("key", "west-wood", "kind", "FOREST", "name", "West Wood", "origin", "INVENTED",
									"blob", map("center", List.of(-18, 0), "size", List.of(28, 22))))));

			RenderResult r2 = render(engine, sheet, "GM", null);
			assertEquals(eastBefore, stampFeetKeys(r2, "east-wood"),
					"Enlarging west-wood must not move or re-space any stamp in east-wood");
			assertEquals(hillsBefore, stampFeetKeys(r2, "north-hills"),
					"Enlarging west-wood must not move or re-space any stamp in north-hills");

			// 2. Place a landmark ("Altar of Doom") in the centre of east-wood:
			//    trees inside the clearing disappear, and EVERY remaining tree in east-wood stays at the exact same feet!
			wm.put(op(), campaign,
					map("sheet", sheet, "elements", List.of(map("key", "altar-of-doom", "kind", "LANDMARK", "name",
							"The Altar of Doom", "icon", "ALTAR", "at", List.of(20, 0), "origin", "ESTABLISHED"))));

			RenderResult r3 = render(engine, sheet, "GM", null);
			List<String> eastAfter = stampFeetKeys(r3, "east-wood");
			assertTrue(eastAfter.size() < eastBefore.size(), "Altar inside east-wood must clear local trees (before="
					+ eastBefore.size() + ", after=" + eastAfter.size() + ")");
			assertTrue(new LinkedHashSet<>(eastBefore).containsAll(eastAfter),
					"Placing an in-forest landmark must only remove cleared trees and never move outside trees");
		}
	}

	@Test
	void coastEditIsLocalAndZoomLadderOnlyAddsOrRemovesWithinLevel() {
		// 1. Editing one coast control point changes only its two adjacent stretches
		double[][] coastA = {{-40 * 5280.0, -10 * 5280.0}, {-15 * 5280.0, -12 * 5280.0}, {10 * 5280.0, -8 * 5280.0},
				{35 * 5280.0, -11 * 5280.0}};
		double[][] coastB = {{-40 * 5280.0, -10 * 5280.0}, {-15 * 5280.0, -12 * 5280.0}, {10 * 5280.0, -8 * 5280.0},
				{35 * 5280.0, -2 * 5280.0}}; // only last point moved

		double minSegFt = 14.0 * (80.0 * 5280.0 / 988.0);
		double[][] roughA = CartoGeometry.rough(coastA, false, 0.14, minSegFt);
		double[][] roughB = CartoGeometry.rough(coastB, false, 0.14, minSegFt);

		// Stretch 0 (pt0->pt1) and Stretch 1 (pt1->pt2) must have identical vertices in feet
		int idxPt2A = findPoint(roughA, coastA[2]);
		int idxPt2B = findPoint(roughB, coastB[2]);
		assertTrue(idxPt2A > 2, "Expected subdivided vertices before pt2");
		assertEquals(idxPt2A, idxPt2B, "Unedited stretches must subdivide identically");
		for (int i = 0; i <= idxPt2A; i++) {
			assertEquals(roughA[i][0], roughB[i][0], 1e-6, "Unedited coast vertex x shifted at " + i);
			assertEquals(roughA[i][1], roughB[i][1], 1e-6, "Unedited coast vertex y shifted at " + i);
		}

		// 2. Zooming in (smaller minSegFt) keeps every coarse vertex and only adds finer ones
		double[][] roughZoom = CartoGeometry.rough(coastA, false, 0.14, minSegFt * 0.25);
		assertTrue(roughZoom.length > roughA.length, "Zoomed rough curve should have finer subdivisions");
		for (double[] coarsePt : roughA) {
			assertTrue(findPoint(roughZoom, coarsePt) >= 0,
					"Coarse vertex (" + coarsePt[0] + ", " + coarsePt[1] + ") disappeared when zooming in");
		}

		// 3. Within a single power-of-two zoom ladder level, changing render scale only adds/removes lattice cells
		double[][] boxPoly = {{-20 * 5280.0, -20 * 5280.0}, {20 * 5280.0, -20 * 5280.0}, {20 * 5280.0, 20 * 5280.0},
				{-20 * 5280.0, 20 * 5280.0}};
		double ftPerPxA = 400.0; // targetSpacingFt = 5040 -> cell = 4096 ft
		double ftPerPxB = 500.0; // targetSpacingFt = 6300 -> cell = 4096 ft (same ladder level!)
		List<CartoGeometry.LatticePoint> ptsA = CartoGeometry.lattice(boxPoly, ftPerPxA, CartoStyle.FOREST_SPACING_PX,
				0x464F52455354L, 0.35);
		List<CartoGeometry.LatticePoint> ptsB = CartoGeometry.lattice(boxPoly, ftPerPxB, CartoStyle.FOREST_SPACING_PX,
				0x464F52455354L, 0.35);
		assertFalse(ptsA.isEmpty());
		assertFalse(ptsB.isEmpty());
		assertTrue(ptsA.size() > ptsB.size(), "Finer scale should keep more cells within the same ladder level");
		Set<String> setA = new LinkedHashSet<>();
		for (var p : ptsA) {
			setA.add(p.seed() + "@" + Math.round(p.xFt()) + "," + Math.round(p.yFt()));
		}
		for (var p : ptsB) {
			String key = p.seed() + "@" + Math.round(p.xFt()) + "," + Math.round(p.yFt());
			assertTrue(setA.contains(key),
					"Scale change within a ladder level moved or created cell outside superset: " + key);
		}
	}

	@Test
	void pathologicalOverlappingSheetRespectsHardStampCapAndReportsDetailThinned() throws Exception {
		try (Engine engine = engine(tempDb("locality-cap"))) {
			String campaign = committedCampaign(engine);
			engine.sessions().bootstrap(op(), campaign, null);
			WorldMapService wm = engine.worldMaps();

			String regionRef = (String) engine.world()
					.materialize(op(), campaign, null, map("name", "Endless Canopy", "kind", "REGION"), "GM")
					.get("ref");
			String sheet = (String) wm.sheet(op(), campaign, map("location_ref", regionRef, "scale", "COUNTRY", "unit",
					"MILE", "origin", "Center", "extent", map("west", -50, "east", 50, "south", -40, "north", 40)))
					.get("sheet");

			// Stack 8 full-sheet overlapping high-density forests to force > 6,000 candidate stamps
			List<Map<String, Object>> covers = new ArrayList<>();
			for (int i = 0; i < 8; i++) {
				covers.add(map("key", "mega-wood-" + i, "kind", "FOREST", "density", "HIGH", "origin", "INVENTED",
						"outline", List.of(List.of(-49, -39), List.of(49, -39), List.of(49, 39), List.of(-49, 39))));
			}
			wm.put(op(), campaign, map("sheet", sheet, "elements", covers));

			RenderResult rr = render(engine, sheet, "GM", null);
			int totalCoverStamps = countCoverAndReliefStamps(rr.drawingList());
			assertTrue(totalCoverStamps <= CartoStyle.MAX_STAMPS,
					"Cover/relief stamps exceeded cap: " + totalCoverStamps + " > " + CartoStyle.MAX_STAMPS);
			assertTrue(rr.detailThinned(), "Pathological 8x stacked forest should report detailThinned");
			assertTrue(rr.renderFindings().stream().anyMatch(f -> "DETAIL_THINNED".equals(f.rule())),
					"Expected DETAIL_THINNED finding on pathological overlapping sheet");
		}
	}

	private static RenderResult render(Engine engine, String sheetRef, String audience, ExtentFt win) {
		long sid = Ref.id(sheetRef, Ref.SHEET);
		CartoChecker.ResolvedSheet rs = engine.db().read(tx -> CartoChecker.resolve(tx, tx.get("world_sheet", sid)));
		return Cartographer.render(rs, audience, win, null, Cartographer.sharedFont());
	}

	private static List<String> stampFeetKeys(RenderResult rr, String elementKey) {
		CanvasTransform xf = rr.transform();
		List<String> out = new ArrayList<>();
		for (ElementGroup g : rr.drawingList().groups()) {
			if (!elementKey.equals(g.elementKey())) {
				continue;
			}
			for (Primitive p : g.primitives()) {
				if (p instanceof Stamp st) {
					double xFt = xf.fromScreenX(st.x());
					double yFt = xf.fromScreenY(st.y());
					out.add(st.symbolId() + "@" + Math.round(xFt * 10.0) + "," + Math.round(yFt * 10.0) + "x"
							+ Math.round(st.scale() * 100.0));
				}
			}
		}
		return out;
	}

	private static int countCoverAndReliefStamps(DrawingList dl) {
		int n = 0;
		for (ElementGroup g : dl.groups()) {
			if (List.of("FOREST", "MARSH", "MOOR", "HEATH", "HILLS", "MOUNTAINS", "SEA").contains(g.kind())) {
				for (Primitive p : g.primitives()) {
					if (p instanceof Stamp) {
						n++;
					}
				}
			}
		}
		return n;
	}

	private static int findPoint(double[][] pts, double[] target) {
		for (int i = 0; i < pts.length; i++) {
			if (Math.abs(pts[i][0] - target[0]) < 1e-4 && Math.abs(pts[i][1] - target[1]) < 1e-4) {
				return i;
			}
		}
		return -1;
	}
}
