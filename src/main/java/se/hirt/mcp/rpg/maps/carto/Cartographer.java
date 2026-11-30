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

import se.hirt.mcp.rpg.maps.carto.CartoChecker.ElementModel;
import se.hirt.mcp.rpg.maps.carto.CartoChecker.Finding;
import se.hirt.mcp.rpg.maps.carto.CartoChecker.Level;
import se.hirt.mcp.rpg.maps.carto.CartoChecker.ResolvedSheet;
import se.hirt.mcp.rpg.maps.carto.CartoFont.Align;
import se.hirt.mcp.rpg.maps.carto.CartoGeometry.CanvasTransform;
import se.hirt.mcp.rpg.maps.carto.CartoGeometry.CoastInput;
import se.hirt.mcp.rpg.maps.carto.CartoGeometry.ExtentFt;
import se.hirt.mcp.rpg.maps.carto.CartoGeometry.LatticePoint;
import se.hirt.mcp.rpg.maps.carto.CartoGeometry.SeaGeometry;
import se.hirt.mcp.rpg.maps.carto.CartoSchema.KindClass;
import se.hirt.mcp.rpg.maps.carto.CartoSchema.Scale;
import se.hirt.mcp.rpg.maps.carto.CartoStyle.LabelMode;
import se.hirt.mcp.rpg.maps.carto.CartoStyle.ScaleBarSpec;
import se.hirt.mcp.rpg.maps.carto.CartoStyle.StyleConfig;
import se.hirt.mcp.rpg.maps.carto.DrawingList.Fill;
import se.hirt.mcp.rpg.maps.carto.DrawingList.GlyphRun;
import se.hirt.mcp.rpg.maps.carto.DrawingList.PathData;
import se.hirt.mcp.rpg.maps.carto.DrawingList.Primitive;
import se.hirt.mcp.rpg.maps.carto.DrawingList.Stamp;
import se.hirt.mcp.rpg.maps.carto.DrawingList.Stroke;
import se.hirt.mcp.rpg.maps.carto.SettlementFabric.DistrictInput;
import se.hirt.mcp.rpg.maps.carto.SettlementFabric.FabricResult;
import se.hirt.mcp.rpg.maps.carto.SettlementFabric.GeneratedHouse;
import se.hirt.mcp.rpg.maps.carto.SettlementFabric.HouseShape;
import se.hirt.mcp.rpg.maps.carto.SettlementFabric.RiverInput;
import se.hirt.mcp.rpg.maps.carto.SettlementFabric.StreetInput;
import se.hirt.mcp.rpg.maps.carto.SettlementFabric.SuburbRoadInput;
import se.hirt.mcp.rpg.maps.carto.SettlementFabric.WallInput;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Full Phase 1 declarative cartographer turning a {@link ResolvedSheet} into a single
 * 1,024-reference-pixel {@link DrawingList} consumed identically by {@link SvgWriter} and
 * {@link VectorRasterizer}, plus deterministic spatial prose for {@code summary} and
 * {@code world_map:DESCRIBE}.
 * <p>
 * Enforces:
 * <ul>
 * <li>Strict audience filtering ({@code GM_ONLY} stripped before any stamp or clearing generation
 * so hidden in-forest landmarks never spoil a {@code PLAYER} forest).</li>
 * <li>Fixed 12-layer drawing order (D10) with sea painted over land.</li>
 * <li>D19 local-hash Inkarnate tree-brush forests with automatic glade clearings around visible
 * landmarks, spine-weighted mountain chains, outward bay-safe coastal waterlines, shared road
 * stretch deduplication, and a hard 6,000-stamp cap by hash rank.</li>
 * <li>Greedy 8-position rank-ordered labeling with explicit overrides and drop/overlap
 * reports.</li>
 * </ul>
 */
public final class Cartographer {

	private static volatile CartoFont SHARED_FONT;

	public static CartoFont sharedFont() {
		CartoFont f = SHARED_FONT;
		if (f == null) {
			f = CartoFont.load();
			SHARED_FONT = f;
		}
		return f;
	}

	public record RenderResult(DrawingList drawingList, CanvasTransform transform,
			List<Map<String, Object>> placedLabels, List<Map<String, Object>> droppedLabels,
			List<Finding> renderFindings, Set<Integer> missingGlyphs, String summary, boolean detailThinned,
			List<GeneratedHouse> generatedHouses) {
	}

	private record KeyEntry(int number, String key, String label, double sx, double sy, double bx0, double by0,
			double bx1, double by1) {
	}

	private record RectBox(double x0, double y0, double x1, double y1) {
		boolean overlaps(RectBox o) {
			return x0 < o.x1 && x1 > o.x0 && y0 < o.y1 && y1 > o.y0;
		}

		boolean inside(double minX, double minY, double maxX, double maxY) {
			return x0 >= minX && y0 >= minY && x1 <= maxX && y1 <= maxY;
		}
	}

	private record Clearing(double xFt, double yFt, double radiusPx, boolean drawGlade) {
	}

	private record RankedStamp(String groupId, String kind, int rank, String title, Stamp stamp, double hashRank,
			double sortY) {
	}

	private Cartographer() {
	}

	// =========================================================================
	// Primary Render Entry Point
	// =========================================================================

	public static RenderResult render(
		ResolvedSheet rs, String audienceRaw, ExtentFt windowFt, Integer asOfDay, CartoFont font) {
		return render(rs, audienceRaw, windowFt, asOfDay, font, null);
	}

	public static RenderResult render(
		ResolvedSheet rs, String audienceRaw, ExtentFt windowFt, Integer asOfDay, CartoFont font,
		WorldTileOverview.OverviewSpec overviewSpec) {
		String audience = CartoStyle.normalizeAudience(audienceRaw);
		ExtentFt viewFt = windowFt != null ? windowFt : rs.extentFt;
		CanvasTransform xf = CanvasTransform.forView(viewFt);
		double ftPerPx = xf.feetPerRefPx();
		double roughMinFt = CartoGeometry.ROUGH_MIN_REF_PX * ftPerPx;

		// 1. Strict audience, status & same_as filtering BEFORE any procedural detail generation
		List<ElementModel> visible = new ArrayList<>();
		Set<String> suppressedDuplicates = new LinkedHashSet<>();
		for (ElementModel m : rs.byKey.values()) {
			if (!isElementVisible(m, audience, asOfDay)) {
				continue;
			}
			for (Map<String, Object> f : m.facts) {
				if (f.get("same_as") instanceof String target && rs.byKey.containsKey(target)) {
					suppressedDuplicates.add(m.key);
				}
			}
		}
		for (ElementModel m : rs.byKey.values()) {
			if (!isElementVisible(m, audience, asOfDay)) {
				continue;
			}
			if (suppressedDuplicates.contains(m.key)) {
				continue;
			}
			visible.add(m);
		}

		// Partition visible elements by layer category
		List<ElementModel> places = new ArrayList<>();
		List<ElementModel> crossings = new ArrayList<>();
		List<ElementModel> coasts = new ArrayList<>();
		List<ElementModel> islands = new ArrayList<>();
		List<ElementModel> lakes = new ArrayList<>();
		List<ElementModel> rivers = new ArrayList<>();
		List<ElementModel> streams = new ArrayList<>();
		List<ElementModel> seaLanes = new ArrayList<>();
		List<ElementModel> roads = new ArrayList<>();
		List<ElementModel> tracks = new ArrayList<>();
		List<ElementModel> covers = new ArrayList<>();
		List<ElementModel> hills = new ArrayList<>();
		List<ElementModel> mountains = new ArrayList<>();
		List<ElementModel> ridges = new ArrayList<>();
		List<ElementModel> regions = new ArrayList<>();
		List<ElementModel> borders = new ArrayList<>();
		// Phase 2 settlement & site partitions
		List<ElementModel> walls = new ArrayList<>();
		List<ElementModel> gates = new ArrayList<>();
		List<ElementModel> districts = new ArrayList<>();
		List<ElementModel> streets = new ArrayList<>();
		List<ElementModel> squares = new ArrayList<>();
		List<ElementModel> greens = new ArrayList<>();
		List<ElementModel> gardens = new ArrayList<>();
		List<ElementModel> cemeteries = new ArrayList<>();
		List<ElementModel> orchards = new ArrayList<>();
		List<ElementModel> yards = new ArrayList<>();
		List<ElementModel> precincts = new ArrayList<>();
		List<ElementModel> fields = new ArrayList<>();
		List<ElementModel> piersDocks = new ArrayList<>();
		List<ElementModel> ships = new ArrayList<>();
		List<ElementModel> ornaments = new ArrayList<>();
		List<ElementModel> buildings = new ArrayList<>();

		for (ElementModel m : visible) {
			if (m.kindSpec == null) {
				continue;
			}
			switch (m.kind) {
			case "COAST" -> coasts.add(m);
			case "ISLAND" -> islands.add(m);
			case "LAKE" -> lakes.add(m);
			case "RIVER" -> rivers.add(m);
			case "STREAM" -> streams.add(m);
			case "SEA_LANE" -> seaLanes.add(m);
			case "ROAD" -> roads.add(m);
			case "TRACK" -> tracks.add(m);
			case "HILLS" -> hills.add(m);
			case "MOUNTAINS" -> mountains.add(m);
			case "RIDGE", "CLIFF" -> ridges.add(m);
			case "REGION" -> regions.add(m);
			case "BORDER" -> borders.add(m);
			case "WALL" -> walls.add(m);
			case "GATE" -> gates.add(m);
			case "DISTRICT" -> districts.add(m);
			case "STREET" -> streets.add(m);
			case "SQUARE" -> squares.add(m);
			case "GREEN" -> greens.add(m);
			case "GARDEN" -> gardens.add(m);
			case "CEMETERY" -> cemeteries.add(m);
			case "ORCHARD" -> orchards.add(m);
			case "YARD" -> yards.add(m);
			case "PRECINCT" -> precincts.add(m);
			case "FIELD" -> fields.add(m);
			case "PIER", "DOCK" -> piersDocks.add(m);
			case "SHIP" -> ships.add(m);
			case "FOUNTAIN", "MONUMENT" -> ornaments.add(m);
			case "BUILDING" -> buildings.add(m);
			default -> {
				if (m.kindSpec.kindClass() == KindClass.PLACE) {
					places.add(m);
				} else if (m.kindSpec.kindClass() == KindClass.CROSSING) {
					crossings.add(m);
				} else if (m.kindSpec.kindClass() == KindClass.COVER) {
					covers.add(m);
				}
			}
			}
		}

		boolean isSiteScale = (rs.scale == Scale.SETTLEMENT || rs.scale == Scale.SITE);
		boolean hasSettlementElements = !walls.isEmpty() || !gates.isEmpty() || !districts.isEmpty()
				|| !streets.isEmpty() || !squares.isEmpty() || !greens.isEmpty() || !gardens.isEmpty()
				|| !cemeteries.isEmpty() || !orchards.isEmpty() || !yards.isEmpty() || !precincts.isEmpty()
				|| !fields.isEmpty() || !piersDocks.isEmpty() || !ships.isEmpty() || !ornaments.isEmpty()
				|| !buildings.isEmpty();
		StyleConfig styleCfg = StyleConfig.fromMap(rs.sheet.map("style_json"));

		// Precompute organic drawn curves/polygons for water, cover, relief & settlement fabric
		// On SETTLEMENT/SITE sheets, anchor roughening to canonical sheet extent so coastlines, rivers
		// and urban fabric remain 100% zoom-invariant across cropped quarter & street-level renders.
		double geomRoughMinFt = isSiteScale
				? CartoGeometry.ROUGH_MIN_REF_PX * CanvasTransform.forView(rs.extentFt).feetPerRefPx() : roughMinFt;
		Map<String, double[][]> drawnGeomFt = new LinkedHashMap<>();
		for (ElementModel m : visible) {
			if (m.rawPtsFt == null || m.rawPtsFt.length < 2) {
				continue;
			}
			double[][] pts = m.rawPtsFt;
			if ("COAST".equals(m.kind)) {
				if (overviewSpec == null) {
					pts = CartoGeometry.extendCoastToEdges(pts, rs.extentFt);
				}
			} else if (m.closed && m.kindSpec != null
					&& (m.kindSpec.kindClass() == KindClass.COVER || m.kindSpec.kindClass() == KindClass.RELIEF)) {
				pts = bleedBoundaryEdgesPastExtent(pts, rs.extentFt);
			}
			boolean smoothWall = "WALL".equals(m.kind) && !m.geomFt.containsKey("curve") && pts.length >= 8;
			boolean smoothPrecinctOrOrchard = ("PRECINCT".equals(m.kind) || "ORCHARD".equals(m.kind))
					&& !m.geomFt.containsKey("curve") && pts.length >= 6;
			if (m.roughen > 0.0 && !"STRAIGHT".equals(m.curve) && !(isSiteScale && "FARMLAND".equals(m.kind))) {
				pts = CartoGeometry.rough(pts, m.closed, m.roughen, geomRoughMinFt);
			}
			if ((!"STRAIGHT".equals(m.curve) || smoothWall || smoothPrecinctOrOrchard) && pts.length >= 3) {
				int steps = (smoothWall || smoothPrecinctOrOrchard) ? 4 : (m.closed ? 3 : 4);
				pts = CartoGeometry.splineFixed(pts, m.closed, m.corners, steps);
			}
			drawnGeomFt.put(m.key, pts);
		}

		// Build roughened SeaGeometry for rendering
		List<CoastInput> drawnCoastInputs = new ArrayList<>();
		for (ElementModel c : coasts) {
			double[][] pts = drawnGeomFt.get(c.key);
			if (pts == null || pts.length < 2) {
				continue;
			}
			double[] landPt = resolveLandHasVisible(c, rs, viewFt);
			drawnCoastInputs.add(new CoastInput(pts, landPt[0], landPt[1]));
		}
		// Separate sea islands from islands sitting inside a LAKE so lake fills punch out lake-islands cleanly
		Map<String, double[][]> drawnLakePolys = new LinkedHashMap<>();
		for (ElementModel lk : lakes) {
			double[][] pts = drawnGeomFt.get(lk.key);
			if (pts != null && pts.length >= 3) {
				drawnLakePolys.put(lk.key, pts);
			}
		}
		List<double[][]> drawnIslands = new ArrayList<>();
		Map<String, List<double[][]>> lakeIslandsByLake = new LinkedHashMap<>();
		List<double[][]> allLakeIslands = new ArrayList<>();
		for (ElementModel isl : islands) {
			double[][] pts = drawnGeomFt.get(isl.key);
			if (pts == null || pts.length < 3) {
				continue;
			}
			double[] cen = CartoGeometry.polygonCentroid(pts);
			String enclosingLakeKey = null;
			for (var le : drawnLakePolys.entrySet()) {
				if (CartoGeometry.pointInPolygon(cen[0], cen[1], le.getValue())) {
					enclosingLakeKey = le.getKey();
					break;
				}
			}
			if (enclosingLakeKey != null) {
				lakeIslandsByLake.computeIfAbsent(enclosingLakeKey, k -> new ArrayList<>()).add(pts);
				allLakeIslands.add(pts);
			} else {
				drawnIslands.add(pts);
			}
		}
		SeaGeometry drawnSea = overviewSpec != null ? overviewSpec.precomputedSea()
				: CartoGeometry.buildSeaPolygons(rs.extentFt, drawnCoastInputs, drawnIslands);
		List<double[][]> lakePolyList = new ArrayList<>(drawnLakePolys.values());
		List<double[][]> coldCoverPolys = new ArrayList<>();
		for (ElementModel c : covers) {
			if ("TUNDRA".equals(c.kind) || "GLACIER".equals(c.kind)) {
				double[][] pts = drawnGeomFt.get(c.key);
				if (pts != null && pts.length >= 3) {
					coldCoverPolys.add(pts);
				}
			}
		}

		// Collect visible clearings for forests & hills (GM_ONLY was already stripped above!)
		List<Clearing> clearings = new ArrayList<>();
		for (ElementModel p : places) {
			if (p.atFt == null) {
				continue;
			}
			String sym = CartoStyle.symbolForPlace(p.kind, p.props, p.rank);
			boolean isIcon = CartoStyle.isLandmarkPictogram(sym);
			double radPx;
			if (p.props.get("clearing_ft") instanceof Number cf) {
				radPx = cf.doubleValue() / ftPerPx;
			} else if (isIcon) {
				radPx = 22.0;
			} else {
				radPx = p.rank <= 1 ? 17.0 : p.rank <= 3 ? 13.5 : 10.5;
			}
			if (radPx > 0.0) {
				clearings.add(new Clearing(p.atFt[0], p.atFt[1], radPx, isIcon));
			}
		}
		for (ElementModel cr : crossings) {
			if (cr.atFt != null) {
				clearings.add(new Clearing(cr.atFt[0], cr.atFt[1], 10.5, false));
			}
		}

		// Collect linear corridors (rivers & roads) so trees/hills don't grow directly on top of them
		List<double[][]> riverCorridors = new ArrayList<>();
		for (ElementModel r : rivers) {
			double[][] pts = drawnGeomFt.get(r.key);
			if (pts != null && pts.length >= 2) {
				riverCorridors.add(pts);
			}
		}
		List<double[][]> roadCorridors = new ArrayList<>();
		for (ElementModel r : roads) {
			if (r.curveFt != null && r.curveFt.length >= 2) {
				roadCorridors.add(r.curveFt);
			}
		}

		// Determine title cartouche, scale bar & compass placement FIRST so labels & open detail respect them
		Map<String, Object> titleMap = rs.sheet.map("title_json");
		String titleText = titleMap.get("text") instanceof String s && !s.isBlank() ? s : "World Map";
		String subtitleText = titleMap.get("subtitle") instanceof String s && !s.isBlank() ? s
				: (asOfDay != null ? "as it stood on Day " + asOfDay : null);
		String titlePos = titleMap.get("position") instanceof String s ? s : "AUTO";
		String compassPos = rs.sheet.str("compass");
		String scaleBarPos = rs.sheet.str("scale_bar");

		List<double[]> placeScreenPts = new ArrayList<>();
		for (ElementModel p : places) {
			if (p.atFt != null) {
				placeScreenPts.add(new double[] {xf.toScreenX(p.atFt[0]), xf.toScreenY(p.atFt[1])});
			}
		}
		if (hasSettlementElements) {
			for (ElementModel b : buildings) {
				double[] bc = buildingCentroidFt(b);
				if (bc != null) {
					placeScreenPts.add(new double[] {xf.toScreenX(bc[0]), xf.toScreenY(bc[1])});
				}
			}
			for (ElementModel w : walls) {
				if (w.rawPtsFt != null) {
					for (double[] wp : w.rawPtsFt) {
						placeScreenPts.add(new double[] {xf.toScreenX(wp[0]), xf.toScreenY(wp[1])});
					}
				}
			}
			for (ElementModel g : gates) {
				if (g.atFt != null) {
					placeScreenPts.add(new double[] {xf.toScreenX(g.atFt[0]), xf.toScreenY(g.atFt[1])});
				}
			}
		}

		ScaleBarSpec scaleBarSpec = CartoStyle.chooseScaleBar(ftPerPx, rs.unit, 112.0);
		boolean embedScale = "IN_TITLE".equalsIgnoreCase(scaleBarPos);
		double titleW = Math.min(320.0, Math.max(210.0, font.measureWidth(titleText, false, 19.5, 0.7) + 46.0));
		double titleH = (subtitleText != null ? 68.0 : 50.0) + (embedScale ? 32.0 : 0.0);

		List<RectBox> reservedBoxes = new ArrayList<>();
		RectBox titleBox = !"NONE".equalsIgnoreCase(titlePos) ? placeCornerOrnament(titlePos, titleW, titleH, xf,
				placeScreenPts, drawnSea, overviewSpec, reservedBoxes, false) : null;
		if (titleBox != null) {
			reservedBoxes.add(titleBox);
		}
		RectBox compassBox = !"NONE".equalsIgnoreCase(compassPos) ? placeCornerOrnament(compassPos, 118.0, 126.0, xf,
				placeScreenPts, drawnSea, overviewSpec, reservedBoxes, true) : null;
		if (compassBox != null) {
			reservedBoxes.add(compassBox);
		}
		RectBox standaloneScaleBox = (!"NONE".equalsIgnoreCase(scaleBarPos) && !embedScale)
				? placeCornerOrnament(scaleBarPos, scaleBarSpec.widthPx() + 44.0, 34.0, xf, placeScreenPts, drawnSea,
						overviewSpec, reservedBoxes, false)
				: null;
		if (standaloneScaleBox != null) {
			reservedBoxes.add(standaloneScaleBox);
		}

		// =====================================================================
		// Collect all generated terrain stamps to enforce the 6,000 hard cap cleanly
		// =====================================================================
		List<RankedStamp> allGenStamps = new ArrayList<>();
		Map<String, List<Primitive>> coverBasePrims = new LinkedHashMap<>();

		// Cover polygons for open-land exclusion
		List<double[][]> occupiedPolysFt = new ArrayList<>();

		// Layer 2: Cover fills + procedural stamps (climate/ground belts -> cultivated/wetland -> dense canopies)
		List<String> coverOrder = List.of("DESERT", "SAVANNAH", "STEPPE", "BADLANDS", "ASHLAND", "TUNDRA", "GLACIER",
				"FARMLAND", "SALT_FLAT", "HEATH", "MOOR", "MARSH", "FOREST", "JUNGLE");
		for (String targetKind : coverOrder) {
			for (ElementModel m : covers) {
				if (!targetKind.equals(m.kind)) {
					continue;
				}
				double[][] polyFt = drawnGeomFt.get(m.key);
				if (polyFt == null || polyFt.length < 3 || !intersectsView(polyFt, viewFt)) {
					continue;
				}
				occupiedPolysFt.add(polyFt);
				PathData polyScreen = PathData.polyline(xf.toScreen(polyFt), true);
				List<Primitive> base = new ArrayList<>();
				long genKey = CartoMath.hashLongs(0x434F564552L, m.kind.hashCode());

				switch (m.kind) {
				case "DESERT" -> {
					base.add(new Fill(polyScreen, CartoStyle.DESERT_FILL, 0.84, false));
					for (LatticePoint lp : CartoGeometry.lattice(polyFt, ftPerPx, CartoStyle.DESERT_DUNE_SPACING_PX,
							genKey ^ 51L, 0.38)) {
						if (!viewFt.contains(lp.xFt(), lp.yFt(), ftPerPx * 18)) {
							continue;
						}
						if (isClearedForFeature(lp.xFt(), lp.yFt(), ftPerPx, clearings, riverCorridors, roadCorridors)
								|| isInLakeWater(lp.xFt(), lp.yFt(), lakePolyList, allLakeIslands, 4.0 * ftPerPx)) {
							continue;
						}
						double sx = xf.toScreenX(lp.xFt());
						double sy = xf.toScreenY(lp.yFt());
						String sym = CartoMath.unitDouble(lp.seed()) < 0.58 ? "dune-broad" : "dune-small";
						double sc = 0.86 + 0.24 * CartoMath.unitDouble(CartoMath.mix64(lp.seed() ^ 7L));
						allGenStamps.add(new RankedStamp(m.key, m.kind, m.rank, m.displayName(),
								new Stamp(sym, sx, sy, sc, 0.0), lp.hashRank(), sy));
					}
				}
				case "SAVANNAH" -> {
					base.add(new Fill(polyScreen, CartoStyle.SAVANNAH_FILL, 0.78, false));
					for (LatticePoint lp : CartoGeometry.lattice(polyFt, ftPerPx, CartoStyle.SAVANNAH_GRASS_SPACING_PX,
							genKey ^ 53L, 0.40)) {
						if (!viewFt.contains(lp.xFt(), lp.yFt(), ftPerPx * 14)) {
							continue;
						}
						if (isClearedForFeature(lp.xFt(), lp.yFt(), ftPerPx, clearings, riverCorridors, roadCorridors)
								|| isInLakeWater(lp.xFt(), lp.yFt(), lakePolyList, allLakeIslands, 4.0 * ftPerPx)) {
							continue;
						}
						double sx = xf.toScreenX(lp.xFt());
						double sy = xf.toScreenY(lp.yFt());
						allGenStamps.add(new RankedStamp(m.key, m.kind, m.rank, m.displayName(),
								new Stamp("savannah-grass", sx, sy, 0.92, 0.0), lp.hashRank() + 0.15, sy - 500.0));
					}
					for (LatticePoint lp : CartoGeometry.lattice(polyFt, ftPerPx, CartoStyle.SAVANNAH_TREE_SPACING_PX,
							genKey ^ 54L, 0.42)) {
						if (!viewFt.contains(lp.xFt(), lp.yFt(), ftPerPx * 16)) {
							continue;
						}
						if (isClearedForFeature(lp.xFt(), lp.yFt(), ftPerPx, clearings, riverCorridors, roadCorridors)
								|| isInLakeWater(lp.xFt(), lp.yFt(), lakePolyList, allLakeIslands, 5.0 * ftPerPx)) {
							continue;
						}
						double sx = xf.toScreenX(lp.xFt());
						double sy = xf.toScreenY(lp.yFt());
						double sc = 0.86 + 0.28 * CartoMath.unitDouble(CartoMath.mix64(lp.seed() ^ 19L));
						allGenStamps.add(new RankedStamp(m.key, m.kind, m.rank, m.displayName(),
								new Stamp("tree-acacia", sx, sy, sc, 0.0), lp.hashRank(), sy));
					}
				}
				case "STEPPE" -> {
					base.add(new Fill(polyScreen, CartoStyle.STEPPE_FILL, 0.66, false));
					for (LatticePoint lp : CartoGeometry.lattice(polyFt, ftPerPx, CartoStyle.STEPPE_GRASS_SPACING_PX,
							genKey ^ 56L, 0.42)) {
						if (!viewFt.contains(lp.xFt(), lp.yFt(), ftPerPx * 14)) {
							continue;
						}
						if (isClearedForFeature(lp.xFt(), lp.yFt(), ftPerPx, clearings, riverCorridors, roadCorridors)
								|| isInLakeWater(lp.xFt(), lp.yFt(), lakePolyList, allLakeIslands, 4.0 * ftPerPx)) {
							continue;
						}
						double sx = xf.toScreenX(lp.xFt());
						double sy = xf.toScreenY(lp.yFt());
						String sym = CartoMath.unitDouble(lp.seed()) < 0.78 ? "steppe-grass" : "tuft";
						allGenStamps.add(new RankedStamp(m.key, m.kind, m.rank, m.displayName(),
								new Stamp(sym, sx, sy, 0.94, 0.0), lp.hashRank(), sy));
					}
				}
				case "BADLANDS" -> {
					base.add(new Fill(polyScreen, CartoStyle.BADLANDS_FILL, 0.78, false));
					for (LatticePoint lp : CartoGeometry.lattice(polyFt, ftPerPx, CartoStyle.BADLANDS_MESA_SPACING_PX,
							genKey ^ 58L, 0.38)) {
						if (!viewFt.contains(lp.xFt(), lp.yFt(), ftPerPx * 18)) {
							continue;
						}
						if (isClearedForFeature(lp.xFt(), lp.yFt(), ftPerPx, clearings, riverCorridors, roadCorridors)
								|| isInLakeWater(lp.xFt(), lp.yFt(), lakePolyList, allLakeIslands, 5.0 * ftPerPx)) {
							continue;
						}
						double sx = xf.toScreenX(lp.xFt());
						double sy = xf.toScreenY(lp.yFt());
						double r = CartoMath.unitDouble(lp.seed());
						String sym = r < 0.42 ? "mesa-broad" : (r < 0.74 ? "mesa-spire" : "badlands-crack");
						double sc = 0.85 + 0.24 * CartoMath.unitDouble(CartoMath.mix64(lp.seed() ^ 23L));
						allGenStamps.add(new RankedStamp(m.key, m.kind, m.rank, m.displayName(),
								new Stamp(sym, sx, sy, sc, 0.0), lp.hashRank(), sy));
					}
				}
				case "ASHLAND" -> {
					base.add(new Fill(polyScreen, CartoStyle.ASHLAND_FILL, 0.84, false));
					base.add(new Stroke(polyScreen, CartoStyle.ASHLAND_EDGE, 0.48, 1.1));
					for (LatticePoint lp : CartoGeometry.lattice(polyFt, ftPerPx, CartoStyle.ASHLAND_SPACING_PX,
							genKey ^ 59L, 0.38)) {
						if (!viewFt.contains(lp.xFt(), lp.yFt(), ftPerPx * 16)) {
							continue;
						}
						if (isClearedForFeature(lp.xFt(), lp.yFt(), ftPerPx, clearings, riverCorridors, roadCorridors)
								|| isInLakeWater(lp.xFt(), lp.yFt(), lakePolyList, allLakeIslands, 4.5 * ftPerPx)) {
							continue;
						}
						double sx = xf.toScreenX(lp.xFt());
						double sy = xf.toScreenY(lp.yFt());
						String sym = CartoMath.unitDouble(lp.seed()) < 0.56 ? "ash-crag" : "ash-fissure";
						double sc = 0.86 + 0.26 * CartoMath.unitDouble(CartoMath.mix64(lp.seed() ^ 29L));
						allGenStamps.add(new RankedStamp(m.key, m.kind, m.rank, m.displayName(),
								new Stamp(sym, sx, sy, sc, 0.0), lp.hashRank(), sy));
					}
				}
				case "TUNDRA" -> {
					base.add(new Fill(polyScreen, CartoStyle.TUNDRA_FILL, 0.78, false));
					for (LatticePoint lp : CartoGeometry.lattice(polyFt, ftPerPx, CartoStyle.TUNDRA_TUFT_SPACING_PX,
							genKey ^ 61L, 0.40)) {
						if (!viewFt.contains(lp.xFt(), lp.yFt(), ftPerPx * 16)) {
							continue;
						}
						if (isClearedForFeature(lp.xFt(), lp.yFt(), ftPerPx, clearings, riverCorridors, roadCorridors)
								|| isInLakeWater(lp.xFt(), lp.yFt(), lakePolyList, allLakeIslands, 4.0 * ftPerPx)) {
							continue;
						}
						double sx = xf.toScreenX(lp.xFt());
						double sy = xf.toScreenY(lp.yFt());
						String sym = CartoMath.unitDouble(lp.seed()) < 0.36 ? "snow-drift" : "tundra-tuft";
						allGenStamps.add(new RankedStamp(m.key, m.kind, m.rank, m.displayName(),
								new Stamp(sym, sx, sy, 0.92, 0.0), lp.hashRank(), sy));
					}
				}
				case "GLACIER" -> {
					base.add(new Fill(polyScreen, CartoStyle.GLACIER_FILL, 0.90, false));
					base.add(new Stroke(polyScreen, CartoStyle.GLACIER_EDGE, 0.75, 1.35));
					for (LatticePoint lp : CartoGeometry.lattice(polyFt, ftPerPx, CartoStyle.GLACIER_MARK_SPACING_PX,
							genKey ^ 71L, 0.36)) {
						if (!viewFt.contains(lp.xFt(), lp.yFt(), ftPerPx * 16)) {
							continue;
						}
						if (isClearedForFeature(lp.xFt(), lp.yFt(), ftPerPx, clearings, riverCorridors, List.of())
								|| isInLakeWater(lp.xFt(), lp.yFt(), lakePolyList, allLakeIslands, 4.0 * ftPerPx)) {
							continue;
						}
						double sx = xf.toScreenX(lp.xFt());
						double sy = xf.toScreenY(lp.yFt());
						String sym = CartoMath.unitDouble(lp.seed()) < 0.62 ? "ice-crevasse" : "snow-drift";
						allGenStamps.add(new RankedStamp(m.key, m.kind, m.rank, m.displayName(),
								new Stamp(sym, sx, sy, 0.94, 0.0), lp.hashRank(), sy));
					}
				}
				case "FARMLAND" -> {
					base.add(new Fill(polyScreen, CartoStyle.FARM_GREEN_A, isSiteScale ? 0.36 : 0.45, false));
					double farmSpacing = isSiteScale ? CartoStyle.SITE_FARMLAND_SPACING_PX
							: CartoStyle.FARMLAND_STRIP_SPACING_PX;
					List<LatticePoint> pts = CartoGeometry.lattice(polyFt, ftPerPx, farmSpacing, genKey ^ 11L,
							isSiteScale ? 0.22 : 0.32);
					int[] colors = {CartoStyle.FARM_GREEN_A, CartoStyle.FARM_STRAW, CartoStyle.FARM_GREEN_B};
					for (LatticePoint lp : pts) {
						if (!viewFt.contains(lp.xFt(), lp.yFt(), ftPerPx * (isSiteScale ? 45 : 20))) {
							continue;
						}
						double sx = xf.toScreenX(lp.xFt());
						double sy = xf.toScreenY(lp.yFt());
						double rot = (CartoMath.unitDouble(lp.seed()) - 0.5) * 48.0;
						double sw = isSiteScale ? (32.0 + 18.0 * CartoMath.unitDouble(CartoMath.mix64(lp.seed() ^ 1L)))
								: (12.0 + 7.0 * CartoMath.unitDouble(CartoMath.mix64(lp.seed() ^ 1L)));
						double sh = isSiteScale ? (20.0 + 12.0 * CartoMath.unitDouble(CartoMath.mix64(lp.seed() ^ 2L)))
								: (7.0 + 4.0 * CartoMath.unitDouble(CartoMath.mix64(lp.seed() ^ 2L)));
						int col = colors[(int) Long.remainderUnsigned(lp.seed(), colors.length)];
						PathData patch = PathData.rect(-sw * 0.5, -sh * 0.5, sw, sh).transformed(sx, sy, 1.0, rot);
						PathData furrows = PathData.builder().moveTo(-sw * 0.4, -sh * 0.2).lineTo(sw * 0.4, -sh * 0.2)
								.moveTo(-sw * 0.4, sh * 0.15).lineTo(sw * 0.4, sh * 0.15).build()
								.transformed(sx, sy, 1.0, rot);
						base.add(new Fill(patch, col, 0.72, false));
						if (isSiteScale) {
							base.add(new Stroke(patch, CartoStyle.FARM_FURROW, 0.48, 0.6));
						}
						base.add(new Stroke(furrows, CartoStyle.FARM_FURROW, 0.52, 0.55));
					}
				}
				case "SALT_FLAT" -> {
					base.add(new Fill(polyScreen, CartoStyle.SALT_FLAT_FILL, 0.85, false));
					base.add(new Stroke(polyScreen, CartoStyle.SALT_FLAT_INK, 0.55, 0.75, new double[] {4.0, 4.0}));
				}
				case "HEATH", "MOOR" -> {
					base.add(new Fill(polyScreen, "MOOR".equals(m.kind) ? CartoStyle.MOOR_FILL : CartoStyle.HEATH_FILL,
							0.38, false));
					double sp = "MOOR".equals(m.kind) ? CartoStyle.MOOR_TUFT_SPACING_PX
							: CartoStyle.HEATH_TUFT_SPACING_PX;
					for (LatticePoint lp : CartoGeometry.lattice(polyFt, ftPerPx, sp, genKey ^ 22L, 0.40)) {
						if (!viewFt.contains(lp.xFt(), lp.yFt(), ftPerPx * 14)) {
							continue;
						}
						double sx = xf.toScreenX(lp.xFt());
						double sy = xf.toScreenY(lp.yFt());
						String sym = ("MOOR".equals(m.kind) && CartoMath.unitDouble(lp.seed()) < 0.16) ? "hill-small"
								: "tuft";
						allGenStamps.add(new RankedStamp(m.key, m.kind, m.rank, m.displayName(),
								new Stamp(sym, sx, sy, 0.9, 0.0), lp.hashRank(), sy));
					}
				}
				case "MARSH" -> {
					base.add(new Fill(polyScreen, CartoSymbols.MARSH_FILL, 0.76, false));
					for (LatticePoint lp : CartoGeometry.lattice(polyFt, ftPerPx, CartoStyle.MARSH_POOL_SPACING_PX,
							genKey ^ 31L, 0.36)) {
						if (!viewFt.contains(lp.xFt(), lp.yFt(), ftPerPx * 16)) {
							continue;
						}
						double sx = xf.toScreenX(lp.xFt());
						double sy = xf.toScreenY(lp.yFt());
						allGenStamps.add(new RankedStamp(m.key, m.kind, m.rank, m.displayName(),
								new Stamp("marsh-pool", sx, sy, 0.9, 0.0), lp.hashRank(), sy - 1000.0));
					}
					for (LatticePoint lp : CartoGeometry.lattice(polyFt, ftPerPx, CartoStyle.MARSH_REED_SPACING_PX,
							genKey ^ 32L, 0.40)) {
						if (!viewFt.contains(lp.xFt(), lp.yFt(), ftPerPx * 14)) {
							continue;
						}
						double sx = xf.toScreenX(lp.xFt());
						double sy = xf.toScreenY(lp.yFt());
						allGenStamps.add(new RankedStamp(m.key, m.kind, m.rank, m.displayName(),
								new Stamp("reed", sx, sy, 0.92, 0.0), lp.hashRank(), sy));
					}
				}
				case "FOREST" -> {
					boolean lowDensity = "LOW".equalsIgnoreCase(String.valueOf(m.props.get("density")));
					base.add(new Fill(polyScreen, CartoSymbols.FOREST_FLOOR, lowDensity ? 0.46 : 0.70, false));
					// Paint soft sunlit glade floor under any visible landmark inside this forest
					for (Clearing cl : clearings) {
						if (cl.drawGlade && CartoGeometry.pointInPolygon(cl.xFt, cl.yFt, polyFt)) {
							double gsx = xf.toScreenX(cl.xFt);
							double gsy = xf.toScreenY(cl.yFt);
							base.add(new Fill(PathData.ellipse(gsx, gsy + 2.5, cl.radiusPx * 0.88, cl.radiusPx * 0.74),
									CartoSymbols.LAND_BASE, 0.62, false));
						}
					}
					double baseSp = isSiteScale ? (CartoStyle.SITE_FOREST_CROWN_SPACING_FT / ftPerPx)
							: CartoStyle.FOREST_SPACING_PX;
					if (lowDensity) {
						baseSp *= isSiteScale ? 2.25 : 1.85;
					}
					String[] treeKinds = isSiteScale ? new String[] {"crown", "crown", "crown-small"}
							: new String[] {"tree-oak", "tree-oak", "tree-warm", "tree-pine", "tree-pine"};
					String[] coldTreeKinds = {"tree-pine-snow", "tree-pine-snow", "tree-pine", "tree-pine-snow"};
					List<LatticePoint> treePts = new ArrayList<>(
							CartoGeometry.lattice(polyFt, ftPerPx, baseSp, 0x54524545L, 0.42));
					// Soft natural tree-line feathering outside the forest floor boundary (overland forests)
					if (!isSiteScale) {
						double[][] expanded = expandFromCentroid(polyFt, 1.06);
						for (LatticePoint lp : CartoGeometry.lattice(expanded, ftPerPx,
								CartoStyle.FOREST_FRINGE_SPACING_PX, 0x54524546L, 0.44)) {
							if (!CartoGeometry.pointInPolygon(lp.xFt(), lp.yFt(), polyFt)
									&& CartoMath.unitDouble(lp.seed()) < 0.42) {
								treePts.add(lp);
							}
						}
					}
					double siteTreeBaseScale = isSiteScale ? clamp((22.0 / ftPerPx) / 14.0, 0.48, 1.48) : 1.0;
					for (LatticePoint lp : treePts) {
						if (!viewFt.contains(lp.xFt(), lp.yFt(), ftPerPx * 14)) {
							continue;
						}
						if (isClearedForFeature(lp.xFt(), lp.yFt(), ftPerPx, clearings, riverCorridors, roadCorridors)
								|| isInLakeWater(lp.xFt(), lp.yFt(), lakePolyList, allLakeIslands, 4.5 * ftPerPx)) {
							continue;
						}
						if (isSiteScale && isInsideSettlementClearZone(lp.xFt(), lp.yFt(), walls, buildings, squares,
								yards, streets, drawnGeomFt)) {
							continue;
						}
						double sx = xf.toScreenX(lp.xFt());
						double sy = xf.toScreenY(lp.yFt());
						boolean inCold = false;
						if (!isSiteScale) {
							for (double[][] cp : coldCoverPolys) {
								if (CartoGeometry.pointInPolygon(lp.xFt(), lp.yFt(), cp)) {
									inCold = true;
									break;
								}
							}
						}
						String[] palette = inCold ? coldTreeKinds : treeKinds;
						String kindSym = palette[(int) Long.remainderUnsigned(lp.seed(), palette.length)];
						double sc = siteTreeBaseScale
								* (0.82 + 0.30 * CartoMath.unitDouble(CartoMath.mix64(lp.seed() ^ 0x99L)));
						allGenStamps.add(new RankedStamp(m.key, m.kind, m.rank, m.displayName(),
								new Stamp(kindSym, sx, sy, sc, 0.0), lp.hashRank(), sy));
					}
				}
				case "JUNGLE" -> {
					base.add(new Fill(polyScreen, CartoStyle.JUNGLE_FLOOR, 0.78, false));
					for (Clearing cl : clearings) {
						if (cl.drawGlade && CartoGeometry.pointInPolygon(cl.xFt, cl.yFt, polyFt)) {
							double gsx = xf.toScreenX(cl.xFt);
							double gsy = xf.toScreenY(cl.yFt);
							base.add(new Fill(PathData.ellipse(gsx, gsy + 2.5, cl.radiusPx * 0.90, cl.radiusPx * 0.76),
									CartoSymbols.LAND_BASE, 0.64, false));
						}
					}
					String[] jungleKinds = {"tree-jungle", "tree-jungle", "tree-jungle-broad", "tree-jungle-broad",
							"tree-palm"};
					List<LatticePoint> treePts = new ArrayList<>(
							CartoGeometry.lattice(polyFt, ftPerPx, CartoStyle.JUNGLE_SPACING_PX, 0x4A554E47L, 0.42));
					double[][] expanded = expandFromCentroid(polyFt, 1.05);
					for (LatticePoint lp : CartoGeometry.lattice(expanded, ftPerPx, CartoStyle.JUNGLE_FRINGE_SPACING_PX,
							0x4A554E48L, 0.44)) {
						if (!CartoGeometry.pointInPolygon(lp.xFt(), lp.yFt(), polyFt)
								&& CartoMath.unitDouble(lp.seed()) < 0.40) {
							treePts.add(lp);
						}
					}
					for (LatticePoint lp : treePts) {
						if (!viewFt.contains(lp.xFt(), lp.yFt(), ftPerPx * 14)) {
							continue;
						}
						if (isClearedForFeature(lp.xFt(), lp.yFt(), ftPerPx, clearings, riverCorridors, roadCorridors)
								|| isInLakeWater(lp.xFt(), lp.yFt(), lakePolyList, allLakeIslands, 4.5 * ftPerPx)) {
							continue;
						}
						double sx = xf.toScreenX(lp.xFt());
						double sy = xf.toScreenY(lp.yFt());
						String kindSym = jungleKinds[(int) Long.remainderUnsigned(lp.seed(), jungleKinds.length)];
						double sc = 0.84 + 0.30 * CartoMath.unitDouble(CartoMath.mix64(lp.seed() ^ 0xA7L));
						allGenStamps.add(new RankedStamp(m.key, m.kind, m.rank, m.displayName(),
								new Stamp(kindSym, sx, sy, sc, 0.0), lp.hashRank(), sy));
					}
				}
				default -> {
				}
				}
				coverBasePrims.put(m.key, base);
			}
		}

		// Layer 3: Relief fills + procedural hill & spine-weighted mountain stamps
		Map<String, List<Primitive>> reliefBasePrims = new LinkedHashMap<>();
		for (ElementModel m : hills) {
			double[][] polyFt = drawnGeomFt.get(m.key);
			if (polyFt == null || polyFt.length < 3 || !intersectsView(polyFt, viewFt)) {
				continue;
			}
			occupiedPolysFt.add(polyFt);
			List<Primitive> base = new ArrayList<>();
			base.add(new Fill(PathData.polyline(xf.toScreen(polyFt), true), CartoSymbols.HILL_FILL, 0.26, false));
			reliefBasePrims.put(m.key, base);
			String[] hillKinds = {"hill-broad", "hill-twin", "hill-small"};
			for (LatticePoint lp : CartoGeometry.lattice(polyFt, ftPerPx, CartoStyle.HILL_SPACING_PX, 0x48494C4CL,
					0.38)) {
				if (!viewFt.contains(lp.xFt(), lp.yFt(), ftPerPx * 18)) {
					continue;
				}
				if (isClearedForFeature(lp.xFt(), lp.yFt(), ftPerPx, clearings, riverCorridors, List.of())
						|| isInLakeWater(lp.xFt(), lp.yFt(), lakePolyList, allLakeIslands, 4.0 * ftPerPx)) {
					continue;
				}
				double sx = xf.toScreenX(lp.xFt());
				double sy = xf.toScreenY(lp.yFt());
				String hk = hillKinds[(int) Long.remainderUnsigned(lp.seed(), hillKinds.length)];
				allGenStamps.add(new RankedStamp(m.key, m.kind, m.rank, m.displayName(),
						new Stamp(hk, sx, sy, 0.96, 0.0), lp.hashRank(), sy));
			}
		}
		for (ElementModel m : mountains) {
			double[][] polyFt = drawnGeomFt.get(m.key);
			if (polyFt == null || polyFt.length < 3 || !intersectsView(polyFt, viewFt)) {
				continue;
			}
			occupiedPolysFt.add(polyFt);
			double[] mCen = CartoGeometry.polygonCentroid(m.curveFt != null ? m.curveFt : polyFt);
			boolean coldRange = false;
			for (double[][] cp : coldCoverPolys) {
				if (CartoGeometry.pointInPolygon(mCen[0], mCen[1], cp)) {
					coldRange = true;
					break;
				}
			}
			List<Primitive> base = new ArrayList<>();
			base.add(new Fill(PathData.polyline(xf.toScreen(polyFt), true),
					coldRange ? CartoSymbols.ICE_SHADE : CartoSymbols.PEAK_MID, coldRange ? 0.36 : 0.40, false));
			reliefBasePrims.put(m.key, base);
			for (LatticePoint lp : CartoGeometry.lattice(polyFt, ftPerPx, CartoStyle.MOUNTAIN_SPACING_PX, 0x4D544E53L,
					0.36)) {
				if (!viewFt.contains(lp.xFt(), lp.yFt(), ftPerPx * 20)) {
					continue;
				}
				if (isClearedForFeature(lp.xFt(), lp.yFt(), ftPerPx, clearings, List.of(), List.of())
						|| isInLakeWater(lp.xFt(), lp.yFt(), lakePolyList, allLakeIslands, 4.0 * ftPerPx)) {
					continue;
				}
				double sx = xf.toScreenX(lp.xFt());
				double sy = xf.toScreenY(lp.yFt());
				// Spine-weighted silhouette: deeper interior = taller massif, flanks = spurs/small peaks
				double edgeDistPx = CartoGeometry.distanceToPolyline(lp.xFt(), lp.yFt(), polyFt, true) / ftPerPx;
				String pk;
				if (edgeDistPx > 18.0) {
					pk = (lp.seed() & 1L) == 0L ? "peak-tall" : "peak-twin";
				} else if (edgeDistPx > 9.0) {
					pk = (lp.seed() & 1L) == 0L ? "peak-spire" : "peak-twin";
				} else {
					pk = "peak-small";
				}
				allGenStamps.add(new RankedStamp(m.key, m.kind, m.rank, m.displayName(),
						new Stamp(pk, sx, sy, 0.96, 0.0), lp.hashRank(), sy));
			}
		}

		// Open-country subtle grass ticks (omitted on SITE/SETTLEMENT architectural plans)
		double[][] viewPolyFt = {{viewFt.west(), viewFt.north()}, {viewFt.east(), viewFt.north()},
				{viewFt.east(), viewFt.south()}, {viewFt.west(), viewFt.south()}};
		if (!isSiteScale) {
			for (LatticePoint lp : CartoGeometry.lattice(viewPolyFt, ftPerPx, CartoStyle.OPEN_GRASS_SPACING_PX,
					0x47524153L, 0.42)) {
				if (drawnSea.isSea(lp.xFt(), lp.yFt())
						|| (overviewSpec != null && overviewSpec.isUncharted(lp.xFt(), lp.yFt()))) {
					continue;
				}
				boolean inCover = false;
				for (double[][] poly : occupiedPolysFt) {
					if (CartoGeometry.pointInPolygon(lp.xFt(), lp.yFt(), poly)) {
						inCover = true;
						break;
					}
				}
				if (inCover
						|| isClearedForFeature(lp.xFt(), lp.yFt(), ftPerPx, clearings, riverCorridors, roadCorridors)
						|| isInLakeWater(lp.xFt(), lp.yFt(), lakePolyList, allLakeIslands, 3.0 * ftPerPx)) {
					continue;
				}
				double sx = xf.toScreenX(lp.xFt());
				double sy = xf.toScreenY(lp.yFt());
				String sym = CartoMath.unitDouble(lp.seed()) < 0.18 ? "tuft" : "grass";
				allGenStamps.add(new RankedStamp("open-country", "LAND", 0, "", new Stamp(sym, sx, sy, 0.95, 0.0),
						lp.hashRank() + 0.5, sy)); // slightly lower priority if global cap triggers
			}
		}

		// Gentle open-water ripples inside larger lakes (clear of shores and lake-islands)
		for (ElementModel lk : lakes) {
			double[][] lakePoly = drawnLakePolys.get(lk.key);
			if (lakePoly == null || lakePoly.length < 3 || !intersectsView(lakePoly, viewFt)) {
				continue;
			}
			List<double[][]> myIslands = lakeIslandsByLake.getOrDefault(lk.key, List.of());
			for (LatticePoint lp : CartoGeometry.lattice(lakePoly, ftPerPx, CartoStyle.LAKE_WAVE_SPACING_PX,
					0x4C414B45L, 0.35)) {
				if (!viewFt.contains(lp.xFt(), lp.yFt(), ftPerPx * 12)) {
					continue;
				}
				if (CartoGeometry.distanceToPolyline(lp.xFt(), lp.yFt(), lakePoly, true) < 15.0 * ftPerPx) {
					continue;
				}
				boolean nearIsl = false;
				for (double[][] isl : myIslands) {
					if (CartoGeometry.pointInPolygon(lp.xFt(), lp.yFt(), isl)
							|| CartoGeometry.distanceToPolyline(lp.xFt(), lp.yFt(), isl, true) < 13.0 * ftPerPx) {
						nearIsl = true;
						break;
					}
				}
				if (!nearIsl) {
					double sx = xf.toScreenX(lp.xFt());
					double sy = xf.toScreenY(lp.yFt());
					allGenStamps.add(new RankedStamp("lake-waves:" + lk.key, "LAKE", lk.rank, lk.displayName(),
							new Stamp("wave", sx, sy, 0.82, 0.0), lp.hashRank() + 0.35, sy));
				}
			}
		}

		// Open-sea gentle waves
		if (!drawnSea.seaPolygonsFt().isEmpty()) {
			for (LatticePoint lp : CartoGeometry.lattice(viewPolyFt, ftPerPx, CartoStyle.SEA_WAVE_SPACING_PX,
					0x57415645L, 0.36)) {
				if (!drawnSea.isSea(lp.xFt(), lp.yFt())) {
					continue;
				}
				double sx = xf.toScreenX(lp.xFt());
				double sy = xf.toScreenY(lp.yFt());
				if (compassBox != null && compassBox.overlaps(new RectBox(sx - 10, sy - 6, sx + 10, sy + 6))) {
					continue;
				}
				if (titleBox != null && titleBox.overlaps(new RectBox(sx - 10, sy - 6, sx + 10, sy + 6))) {
					continue;
				}
				boolean nearShore = false;
				for (CoastInput ci : drawnCoastInputs) {
					if (CartoGeometry.distanceToPolyline(lp.xFt(), lp.yFt(), ci.pathFt(), false) < 22.0 * ftPerPx) {
						nearShore = true;
						break;
					}
				}
				for (double[][] isl : drawnIslands) {
					if (CartoGeometry.distanceToPolyline(lp.xFt(), lp.yFt(), isl, true) < 20.0 * ftPerPx) {
						nearShore = true;
						break;
					}
				}
				if (!nearShore) {
					allGenStamps.add(new RankedStamp("sea-waves", "SEA", 0, "", new Stamp("wave", sx, sy, 0.95, 0.0),
							lp.hashRank() + 0.4, sy));
				}
			}
		}

		// Enforce global 6,000 stamp cap by hashRank (D19-safe, no spacing drift)
		boolean detailThinned = false;
		if (allGenStamps.size() > CartoStyle.MAX_STAMPS) {
			detailThinned = true;
			allGenStamps.sort(Comparator.comparingDouble(RankedStamp::hashRank));
			allGenStamps = new ArrayList<>(allGenStamps.subList(0, CartoStyle.MAX_STAMPS));
		}

		// Group kept stamps back by element key and sort N->S (ascending screenY) within each group
		Map<String, List<RankedStamp>> stampsByGroup = new LinkedHashMap<>();
		for (RankedStamp st : allGenStamps) {
			stampsByGroup.computeIfAbsent(st.groupId(), k -> new ArrayList<>()).add(st);
		}
		for (List<RankedStamp> grp : stampsByGroup.values()) {
			grp.sort(Comparator.comparingDouble(RankedStamp::sortY));
		}

		// =====================================================================
		// Assemble DrawingList in fixed 12-layer order (D10)
		// =====================================================================
		DrawingList.Builder dl = new DrawingList.Builder(xf.canvasWidth(), xf.canvasHeight())
				.versions(CartoStyle.RENDERER_VERSION, CartoStyle.STYLE_VERSION).title(titleText, subtitleText);
		CartoSymbols.overland().values().forEach(dl::symbol);

		// Layer 1: Land base + subtle open-country grass ticks
		List<Primitive> landBasePrims = new ArrayList<>();
		landBasePrims.add(new Fill(PathData.rect(0, 0, xf.canvasWidth(), xf.canvasHeight()), CartoSymbols.LAND_BASE));
		for (RankedStamp st : stampsByGroup.getOrDefault("open-country", List.of())) {
			landBasePrims.add(st.stamp());
		}
		dl.group("land-base", "LAND", 0, "", landBasePrims);

		// Layer 1b: Enclosed settlement/manor ground tint inside closed walls (drawn beneath rivers/lakes/sea)
		if (hasSettlementElements) {
			for (ElementModel w : walls) {
				if (w.closed) {
					double[][] poly = drawnGeomFt.getOrDefault(w.key, w.curveFt);
					if (poly != null && poly.length >= 3) {
						int interiorRgb = (rs.scale == Scale.SETTLEMENT || !districts.isEmpty())
								? CartoStyle.TOWN_INTERIOR_FILL : CartoStyle.MANOR_INTERIOR_FILL;
						dl.group(w.key + "-interior", "WALL_INTERIOR", w.rank, "",
								List.of(new Fill(PathData.polyline(xf.toScreen(poly), true), interiorRgb, 1.0, false)));
					}
				}
			}
		}

		// Layer 2: Cover (FARMLAND, SALT_FLAT, HEATH, MOOR, MARSH, FOREST)
		for (String targetKind : coverOrder) {
			for (ElementModel m : covers) {
				if (!targetKind.equals(m.kind)) {
					continue;
				}
				List<Primitive> base = coverBasePrims.get(m.key);
				if (base == null) {
					continue;
				}
				List<Primitive> prims = new ArrayList<>(base);
				for (RankedStamp st : stampsByGroup.getOrDefault(m.key, List.of())) {
					prims.add(st.stamp());
				}
				dl.group(m.key, m.kind, m.rank, m.displayName(), prims);
			}
		}

		// Layer 3: Relief (HILLS, MOUNTAINS, RIDGE, CLIFF)
		for (ElementModel m : hills) {
			List<Primitive> base = reliefBasePrims.get(m.key);
			if (base == null) {
				continue;
			}
			List<Primitive> prims = new ArrayList<>(base);
			for (RankedStamp st : stampsByGroup.getOrDefault(m.key, List.of())) {
				prims.add(st.stamp());
			}
			dl.group(m.key, m.kind, m.rank, m.displayName(), prims);
		}
		for (ElementModel m : mountains) {
			List<Primitive> base = reliefBasePrims.get(m.key);
			if (base == null) {
				continue;
			}
			List<Primitive> prims = new ArrayList<>(base);
			for (RankedStamp st : stampsByGroup.getOrDefault(m.key, List.of())) {
				prims.add(st.stamp());
			}
			dl.group(m.key, m.kind, m.rank, m.displayName(), prims);
		}
		for (ElementModel m : ridges) {
			double[][] pts = drawnGeomFt.get(m.key);
			if (pts == null || pts.length < 2) {
				continue;
			}
			double[][] scPts = xf.toScreen(pts);
			List<Primitive> prims = new ArrayList<>();
			prims.add(new Stroke(PathData.polyline(scPts, false), CartoSymbols.PEAK_INK, 0.9,
					"CLIFF".equals(m.kind) ? 1.45 : 1.15));
			// Hachure ticks along ridge/cliff
			double totalPx = CartoGeometry.polylineLength(scPts, false);
			int ticks = Math.max(2, (int) (totalPx / 8.0));
			PathData.Builder hach = PathData.builder();
			for (int t = 1; t < ticks; t++) {
				double frac = t / (double) ticks;
				double[] p0 = CartoGeometry.pointAtFraction(scPts, Math.max(0.0, frac - 0.01));
				double[] p1 = CartoGeometry.pointAtFraction(scPts, Math.min(1.0, frac + 0.01));
				double dx = p1[0] - p0[0];
				double dy = p1[1] - p0[1];
				double len = StrictMath.hypot(dx, dy);
				if (len > 1e-6) {
					double[] mid = CartoGeometry.pointAtFraction(scPts, frac);
					double nx = -dy / len;
					double ny = dx / len;
					double tickLen = "CLIFF".equals(m.kind) ? 5.2 : 3.8;
					hach.moveTo(mid[0], mid[1]).lineTo(mid[0] + nx * tickLen, mid[1] + ny * tickLen);
				}
			}
			prims.add(new Stroke(hach.build(), CartoSymbols.PEAK_INK, 0.65, 0.65));
			dl.group(m.key, m.kind, m.rank, m.displayName(), prims);
		}

		// Layer 4: Sea over land (D10) — with bay-safe outward broken waterlines + rhumb lines + waves
		if (!drawnSea.seaPolygonsFt().isEmpty()) {
			List<Primitive> seaPrims = new ArrayList<>();
			for (double[][] seaPoly : drawnSea.seaPolygonsFt()) {
				PathData.Builder seaPath = PathData.builder().append(PathData.polyline(xf.toScreen(seaPoly), true));
				for (double[][] isl : drawnSea.islandHolesFt()) {
					double[] ic = CartoGeometry.polygonCentroid(isl);
					if (CartoGeometry.pointInPolygon(ic[0], ic[1], seaPoly)) {
						seaPath.append(PathData.polyline(xf.toScreen(isl), true));
					}
				}
				seaPrims.add(new Fill(seaPath.build(), CartoSymbols.SEA_BASE, 1.0, true));
			}

			// Faint 16-wind portolan rhumb lines if compass sits over open sea
			if (compassBox != null) {
				double rcx = 0.5 * (compassBox.x0 + compassBox.x1);
				double rcy = 0.5 * (compassBox.y0 + compassBox.y1);
				if (drawnSea.isSea(xf.fromScreenX(rcx), xf.fromScreenY(rcy))) {
					for (int i = 0; i < 16; i++) {
						double rad = CartoMath.degToRad(i * 22.5);
						double dx = StrictMath.cos(rad);
						double dy = StrictMath.sin(rad);
						double maxD = 0.0;
						for (double d = 56.0; d <= 900.0; d += 8.0) {
							double tx = rcx + dx * d;
							double ty = rcy + dy * d;
							if (tx <= xf.framePx() || tx >= xf.canvasWidth() - xf.framePx() || ty <= xf.framePx()
									|| ty >= xf.canvasHeight() - xf.framePx()) {
								break;
							}
							if (!drawnSea.isSea(xf.fromScreenX(tx), xf.fromScreenY(ty))) {
								break;
							}
							maxD = d;
						}
						if (maxD > 66.0) {
							seaPrims.add(new Stroke(
									PathData.polyline(new double[][] {{rcx + dx * 56.0, rcy + dy * 56.0},
											{rcx + dx * maxD, rcy + dy * maxD}}, false),
									CartoSymbols.SHORE_BAND, (i % 4 == 0) ? 0.25 : 0.14, (i % 4 == 0) ? 0.6 : 0.42));
						}
					}
				}
			}

			// Stepped pale shore bands along coasts & islands
			for (double[] band : new double[][] {{18.0, 0.16}, {10.0, 0.26}, {4.2, 0.42}}) {
				for (CoastInput ci : drawnCoastInputs) {
					seaPrims.add(new Stroke(PathData.polyline(xf.toScreen(ci.pathFt()), false), CartoSymbols.SHORE_BAND,
							band[1], band[0]));
				}
				for (double[][] isl : drawnIslands) {
					seaPrims.add(new Stroke(PathData.polyline(xf.toScreen(isl), true), CartoSymbols.SHORE_BAND, band[1],
							band[0]));
				}
			}

			// Bay-safe outward concentric broken coastal waterlines (clamped strictly to sea!)
			for (double[] wl : new double[][] {{5.5, 0.48, 17.0, 8.0}, {11.5, 0.32, 12.0, 13.0},
					{18.0, 0.19, 9.0, 17.0}}) {
				double distFt = wl[0] * ftPerPx;
				for (CoastInput ci : drawnCoastInputs) {
					double[][] off = CartoGeometry.offsetTowardSea(ci.pathFt(), distFt, false, drawnSea);
					addSeaClippedWaterline(seaPrims, off, false, drawnSea, drawnCoastInputs, drawnIslands, distFt, xf,
							wl[1], new double[] {wl[2], wl[3]});
				}
				for (double[][] isl : drawnIslands) {
					double[][] off = CartoGeometry.offsetTowardSea(isl, distFt, true, drawnSea);
					addSeaClippedWaterline(seaPrims, off, true, drawnSea, drawnCoastInputs, drawnIslands, distFt, xf,
							wl[1], new double[] {wl[2] * 0.75, wl[3]});
				}
			}

			// Crisp dark coastal ink outlines
			for (CoastInput ci : drawnCoastInputs) {
				seaPrims.add(
						new Stroke(PathData.polyline(xf.toScreen(ci.pathFt()), false), CartoSymbols.INK, 1.0, 1.3));
			}
			for (double[][] isl : drawnIslands) {
				seaPrims.add(new Stroke(PathData.polyline(xf.toScreen(isl), true), CartoSymbols.INK, 1.0, 1.2));
			}

			// Open-sea wave stamps
			for (RankedStamp st : stampsByGroup.getOrDefault("sea-waves", List.of())) {
				seaPrims.add(st.stamp());
			}
			dl.group("sea", "SEA", 1, "Sea", seaPrims);
		}

		// Layer 5: Tapered rivers & streams first, then lakes (so river mouths/outlets meet lake shores flush)
		for (ElementModel m : streams) {
			double[][] pts = drawnGeomFt.get(m.key);
			if (pts == null || pts.length < 2) {
				continue;
			}
			PathData sp = PathData.polyline(xf.toScreen(pts), false);
			dl.group(m.key, m.kind, m.rank, m.displayName(), List.of(new Stroke(sp, CartoSymbols.SHORE_BAND, 0.4, 2.2),
					new Stroke(sp, CartoSymbols.RIVER_BLUE, 0.9, 1.05)));
		}
		List<RiverInput> wideRiversForFabric = new ArrayList<>();
		for (ElementModel m : rivers) {
			double[][] pts = drawnGeomFt.get(m.key);
			if (pts == null || pts.length < 2) {
				continue;
			}
			double[][] scPts = xf.toScreen(pts);
			List<Primitive> rPrims = new ArrayList<>();
			double explicitWidthFt = m.props.get("width_ft") instanceof Number wn ? wn.doubleValue() : 0.0;
			if (explicitWidthFt >= 24.0) {
				wideRiversForFabric.add(new RiverInput(pts, explicitWidthFt * 0.5));
			}
			double explicitWidthPx = explicitWidthFt > 0.0 ? explicitWidthFt / ftPerPx : 0.0;
			if (explicitWidthPx > 8.0) {
				PathData full = PathData.polyline(scPts, false);
				rPrims.add(new Stroke(full, CartoSymbols.SHORE_BAND, 0.48, explicitWidthPx + 14.0));
				rPrims.add(new Stroke(full, CartoSymbols.WAVE_INK, 0.94, explicitWidthPx + 3.2));
				rPrims.add(new Stroke(full, CartoSymbols.SEA_BASE, 1.0, explicitWidthPx));
				rPrims.add(new Stroke(full, CartoSymbols.SHORE_BAND, 0.18, explicitWidthPx * 0.40));
				double lenPx = CartoGeometry.polylineLength(scPts, false);
				int rippleCount = Math.max(2, (int) (lenPx / 42.0));
				long rHash = CartoMath.hashString(m.key);
				for (int j = 1; j < rippleCount; j++) {
					double frac = j / (double) rippleCount;
					double[] p = CartoGeometry.pointAtFraction(scPts, frac);
					double ox = (CartoMath.unitDouble(CartoMath.hashLongs(rHash, j, 1L)) - 0.5) * explicitWidthPx
							* 0.45;
					double oy = (CartoMath.unitDouble(CartoMath.hashLongs(rHash, j, 2L)) - 0.5) * explicitWidthPx
							* 0.35;
					rPrims.add(new Stamp("wave", p[0] + ox, p[1] + oy, 0.85, 0.0));
				}
			} else {
				int segs = 6;
				for (int s = 0; s < segs; s++) {
					int i0 = (s * (scPts.length - 1)) / segs;
					int i1 = ((s + 1) * (scPts.length - 1)) / segs;
					if (i1 <= i0) {
						continue;
					}
					double[][] slice = sliceIndex(scPts, i0, i1);
					double frac = (s + 0.5) / segs;
					double w = 1.1 + 2.7 * frac;
					PathData sp = PathData.polyline(slice, false);
					rPrims.add(new Stroke(sp, CartoSymbols.SHORE_BAND, 0.48, w + 2.4));
					rPrims.add(new Stroke(sp, CartoSymbols.RIVER_BLUE, 1.0, w));
					if (w >= 2.2) {
						rPrims.add(new Stroke(sp, CartoSymbols.RIVER_LIGHT, 0.45, w * 0.36));
					}
				}
			}
			dl.group(m.key, m.kind, m.rank, m.displayName(), rPrims);
		}
		for (ElementModel m : lakes) {
			double[][] pts = drawnLakePolys.get(m.key);
			if (pts == null || pts.length < 3) {
				continue;
			}
			List<double[][]> myIslands = lakeIslandsByLake.getOrDefault(m.key, List.of());
			List<Primitive> lakePrims = new ArrayList<>();
			PathData.Builder lakeWaterPath = PathData.builder().append(PathData.polyline(xf.toScreen(pts), true));
			for (double[][] isl : myIslands) {
				lakeWaterPath.append(PathData.polyline(xf.toScreen(isl), true));
			}
			lakePrims.add(new Fill(lakeWaterPath.build(), CartoSymbols.SEA_BASE, 0.97, !myIslands.isEmpty()));

			// Stepped pale shore bands along the lake perimeter and any lake-islands
			PathData rimScreen = PathData.polyline(xf.toScreen(pts), true);
			for (double[] band : new double[][] {{7.5, 0.22}, {3.6, 0.42}}) {
				lakePrims.add(new Stroke(rimScreen, CartoSymbols.SHORE_BAND, band[1], band[0]));
				for (double[][] isl : myIslands) {
					lakePrims.add(new Stroke(PathData.polyline(xf.toScreen(isl), true), CartoSymbols.SHORE_BAND,
							band[1], band[0]));
				}
			}

			// Inward concentric broken waterlines clipped strictly inside the lake & outside lake-islands
			for (double[] wl : new double[][] {{4.5, 0.44, 13.0, 7.0}, {9.5, 0.25, 9.0, 12.0}}) {
				double distFt = wl[0] * ftPerPx;
				double[][] off = CartoGeometry.offsetTowardInterior(pts, distFt);
				addLakeClippedWaterline(lakePrims, off, pts, myIslands, distFt, xf, wl[1], new double[] {wl[2], wl[3]});
				for (double[][] isl : myIslands) {
					double[][] islOff = offsetAwayFromPolygon(isl, distFt);
					addLakeClippedWaterline(lakePrims, islOff, pts, myIslands, distFt, xf, wl[1] * 0.9,
							new double[] {wl[2] * 0.75, wl[3]});
				}
			}

			// Gentle wave ripples in open lake interiors
			for (RankedStamp st : stampsByGroup.getOrDefault("lake-waves:" + m.key, List.of())) {
				lakePrims.add(st.stamp());
			}

			// Crisp shoreline ink around lake & lake-islands
			lakePrims.add(new Stroke(rimScreen, CartoSymbols.WAVE_INK, 0.96, 1.15));
			for (double[][] isl : myIslands) {
				lakePrims.add(new Stroke(PathData.polyline(xf.toScreen(isl), true), CartoSymbols.INK, 0.95, 1.1));
			}
			dl.group(m.key, m.kind, m.rank, m.displayName(), lakePrims);
		}

		// Layer 6: Sea lanes (dotted white)
		for (ElementModel m : seaLanes) {
			double[][] pts = drawnGeomFt.get(m.key);
			if (pts == null || pts.length < 2) {
				continue;
			}
			PathData sp = PathData.polyline(xf.toScreen(pts), false);
			dl.group(m.key, m.kind, m.rank, m.displayName(),
					List.of(new Stroke(sp, CartoSymbols.WAVE_INK, 0.32, 2.2, new double[] {1.8, 4.4}),
							new Stroke(sp, CartoSymbols.HALO, 0.88, 1.15, new double[] {1.8, 4.4})));
		}

		// Layer 7: Roads & tracks (deduplicating shared consecutive stretches BEFORE roughening!) + crossings
		Set<String> drawnWayStretches = new LinkedHashSet<>();
		drawDeduplicatedWays(dl, roads, true, isSiteScale, drawnWayStretches, roughMinFt, xf);
		drawDeduplicatedWays(dl, tracks, false, isSiteScale, drawnWayStretches, roughMinFt, xf);

		if (!(isSiteScale && hasSettlementElements)) {
			renderCrossings(dl, rs, crossings, isSiteScale, roads, tracks, streets, xf, ftPerPx);
		}

		// Layer 7.5: Political / territorial frontiers (BORDER)
		for (ElementModel bd : borders) {
			double[][] pts = drawnGeomFt.get(bd.key);
			if (pts == null || pts.length < 2) {
				continue;
			}
			int tint = CartoStyle.borderColor(bd.props.get("color") instanceof String s ? s : null);
			PathData bp = PathData.polyline(xf.toScreen(pts), bd.closed);
			dl.group(bd.key, bd.kind, bd.rank, bd.displayName(), List.of(new Stroke(bp, tint, 0.22, 5.4),
					new Stroke(bp, tint, 0.84, 1.25, new double[] {8.5, 3.5, 1.8, 3.5})));
		}

		// Layer 8: Settlement & site architectural fabric (walls, streets, squares, piers/docks,
		//          D19 procedural houses, stored buildings, precincts/orchards & gates)
		List<GeneratedHouse> generatedHouses = List.of();
		boolean fabricCapped = false;
		Map<String, double[]> symbolRadiusByKey = new LinkedHashMap<>();
		if (hasSettlementElements) {
			SettlementLayerResult slr = renderSettlementLayer(dl, rs, xf, viewFt, drawnGeomFt, drawnSea, lakePolyList,
					wideRiversForFabric, walls, gates, districts, streets, squares, greens, gardens, cemeteries,
					orchards, yards, precincts, fields, piersDocks, ships, ornaments, buildings, roads,
					symbolRadiusByKey, reservedBoxes);
			generatedHouses = slr.houses();
			fabricCapped = slr.capped();
			if (isSiteScale) {
				renderCrossings(dl, rs, crossings, true, roads, tracks, streets, xf, ftPerPx);
			}
		}

		// Layer 9: Place symbols (landmark motifs & ringed dots)
		for (ElementModel p : places) {
			if (p.atFt == null) {
				continue;
			}
			double sx = xf.toScreenX(p.atFt[0]);
			double sy = xf.toScreenY(p.atFt[1]);
			String sym = CartoStyle.symbolForPlace(p.kind, p.props, p.rank);
			double sc = CartoStyle.isLandmarkPictogram(sym) ? 0.94 : 1.0;
			double hitR = CartoStyle.isLandmarkPictogram(sym) ? 11.0 : (p.rank <= 1 ? 6.0 : 4.5);
			symbolRadiusByKey.put(p.key, new double[] {sx, sy, hitR});
			reservedBoxes.add(new RectBox(sx - hitR, sy - hitR, sx + hitR, sy + hitR));
			dl.group(p.key, p.kind, p.rank, p.displayName(), List.of(new Stamp(sym, sx, sy, sc, 0.0)));
		}
		for (ElementModel cr : crossings) {
			if (cr.atFt != null) {
				double sx = xf.toScreenX(cr.atFt[0]);
				double sy = xf.toScreenY(cr.atFt[1]);
				symbolRadiusByKey.put(cr.key,
						new double[] {sx, sy, isSiteScale && "BRIDGE".equals(cr.kind) ? 9.0 : 5.0});
				reservedBoxes.add(new RectBox(sx - 5.0, sy - 5.0, sx + 5.0, sy + 5.0));
			}
		}

		// Layer 10: Greedy rank-ordered labeling (DIRECT or NUMBERED_KEY marginal legend)
		Set<Integer> missingGlyphs = new LinkedHashSet<>();
		List<Map<String, Object>> placedLabels = new ArrayList<>();
		List<Map<String, Object>> droppedLabels = new ArrayList<>();
		List<Finding> renderFindings = new ArrayList<>();
		if (detailThinned) {
			renderFindings.add(new Finding("DETAIL_THINNED", Level.NOTE, List.of(),
					"Generated stamps exceeded the " + CartoStyle.MAX_STAMPS
							+ " cap and lowest-ranked stamps were thinned.",
					"Normal for very dense overlapping covers; zoom with window for full detail."));
		}
		if (fabricCapped) {
			detailThinned = true;
			renderFindings.add(new Finding(
					"DETAIL_THINNED", Level.NOTE, List.of(), "Generated settlement houses reached the "
							+ SettlementFabric.MAX_GENERATED_HOUSES + " cap and lowest-ranked houses were thinned.",
					"Zoom with window for dense quarters."));
		}

		List<KeyEntry> legendEntries = List.of();
		RectBox legendBox = null;
		List<RectBox> ornamentBoxes = new ArrayList<>();
		if (titleBox != null) {
			ornamentBoxes.add(titleBox);
		}
		if (standaloneScaleBox != null) {
			ornamentBoxes.add(standaloneScaleBox);
		}
		if (compassBox != null) {
			ornamentBoxes.add(compassBox);
		}
		if (styleCfg.labelMode() == LabelMode.NUMBERED_KEY) {
			legendEntries = collectNumberedKeyEntries(visible, places, crossings, gates, buildings, squares, precincts,
					gardens, cemeteries, piersDocks, ships, ornaments, xf, symbolRadiusByKey);
			if (!legendEntries.isEmpty()) {
				double[] dims = measureLegendBox(legendEntries, font);
				legendBox = placeCornerOrnament("AUTO", dims[0], dims[1], xf, placeScreenPts, drawnSea, overviewSpec,
						reservedBoxes, false);
				reservedBoxes.add(legendBox);
				ornamentBoxes.add(legendBox);
			}
		}

		placeAllLabels(dl, font, xf, isSiteScale, visible, places, crossings, gates, buildings, piersDocks, ships,
				ornaments, drawnGeomFt, symbolRadiusByKey, styleCfg.labelMode(), legendEntries, ornamentBoxes,
				reservedBoxes, placedLabels, droppedLabels, renderFindings, missingGlyphs);

		if (overviewSpec != null) {
			renderOverviewOverlays(dl, font, xf, overviewSpec, ornamentBoxes, reservedBoxes, missingGlyphs);
		}

		if (!missingGlyphs.isEmpty()) {
			renderFindings.add(new Finding("GLYPH_MISSING", Level.NOTE, List.of(),
					missingGlyphs.size() + " character(s) were not in the bundled serif font and rendered as .notdef.",
					"Use standard Latin, Latin-1 or Latin Extended-A characters in map labels."));
		}

		// Layer 11: Title cartouche, marginal numbered key legend, scale bar & ornate celestial compass rose
		if (titleBox != null) {
			buildCartouche(dl, font, titleBox.x0, titleBox.y0, titleBox.x1 - titleBox.x0, titleBox.y1 - titleBox.y0,
					titleText, subtitleText, embedScale ? scaleBarSpec : null, missingGlyphs);
		}
		if (legendBox != null && !legendEntries.isEmpty()) {
			buildMarginalKeyLegend(dl, font, legendBox, legendEntries, missingGlyphs);
		}
		if (standaloneScaleBox != null) {
			buildStandaloneScaleBar(dl, font, standaloneScaleBox, scaleBarSpec, missingGlyphs);
		}
		if (compassBox != null) {
			double cx = 0.5 * (compassBox.x0 + compassBox.x1);
			double cy = 0.5 * (compassBox.y0 + compassBox.y1) + 4.0;
			buildOrnateCompass(dl, font, cx, cy, 0.90, missingGlyphs);
		}

		// Layer 12: Opaque map frame with double ink rule (masks anything running off sheet edge)
		double cw = xf.canvasWidth();
		double ch = xf.canvasHeight();
		double fr = xf.framePx();
		PathData frameBand = PathData.builder().append(PathData.rect(0, 0, cw, ch))
				.append(PathData.rect(fr, fr, cw - 2 * fr, ch - 2 * fr)).build();
		dl.group("frame", "FRAME", 0, "",
				List.of(new Fill(frameBand, CartoSymbols.FRAME_BAND, 1.0, true),
						new Stroke(PathData.rect(11, 11, cw - 22, ch - 22), CartoSymbols.INK, 1.0, 2.3),
						new Stroke(PathData.rect(fr, fr, cw - 2 * fr, ch - 2 * fr), CartoSymbols.INK, 1.0, 1.0)));

		String summary = buildSummary(rs, viewFt, visible, places, covers, rivers, roads, buildings, districts);
		return new RenderResult(dl.build(), xf, placedLabels, droppedLabels, renderFindings, missingGlyphs, summary,
				detailThinned, generatedHouses);
	}

	// =========================================================================
	// DESCRIBE (deterministic spatial prose for text-only agents)
	// =========================================================================

	public static Map<String, Object> describe(
		ResolvedSheet rs, ExtentFt windowFt, String alongKey, String audienceRaw) {
		String audience = CartoStyle.normalizeAudience(audienceRaw);
		ExtentFt viewFt = windowFt != null ? windowFt : rs.extentFt;
		List<ElementModel> visible = new ArrayList<>();
		for (ElementModel m : rs.byKey.values()) {
			if (isElementVisible(m, audience, null)) {
				visible.add(m);
			}
		}

		var out = new LinkedHashMap<String, Object>();
		out.put("sheet", se.hirt.mcp.rpg.protocol.Ref.of(se.hirt.mcp.rpg.protocol.Ref.SHEET, rs.sheet.id()));
		out.put("audience", audience);

		if (alongKey != null && !alongKey.isBlank()) {
			ElementModel line = rs.byKey.get(alongKey);
			if (line == null || !isElementVisible(line, audience, null) || line.curveFt == null
					|| line.curveFt.length < 2) {
				throw se.hirt.mcp.rpg.protocol.RpgException.notFound("Linear element '" + alongKey + "' on this sheet");
			}
			out.put("along", alongKey);
			out.put("prose", describeAlong(rs, line, visible));
			return out;
		}

		out.put("prose", describeArea(rs, viewFt, visible));
		return out;
	}

	private static String describeAlong(ResolvedSheet rs, ElementModel line, List<ElementModel> visible) {
		double totalUnits = CartoGeometry
				.roundUnit(rs.unit.fromFeet(CartoGeometry.polylineLength(line.curveFt, false)));
		String unitName = CartoStyle.unitLabel(rs.unit, totalUnits);
		double tolFt = Math.max(5280.0 * 1.5, Math.max(rs.extentFt.width(), rs.extentFt.height()) * 0.03);

		record Stop(double frac, ElementModel model) {
		}
		List<Stop> stops = new ArrayList<>();
		for (ElementModel m : visible) {
			if (m.atFt == null || m.key.equals(line.key)) {
				continue;
			}
			var proj = CartoGeometry.projectOntoPolyline(m.atFt[0], m.atFt[1], line.curveFt, false);
			if (proj.distance() <= tolFt) {
				stops.add(new Stop(proj.fraction(), m));
			}
		}
		stops.sort(Comparator.comparingDouble(Stop::frac));

		StringBuilder sb = new StringBuilder();
		sb.append(line.displayName()).append(" (").append(line.kind.toLowerCase(Locale.ROOT)).append(", ")
				.append(totalUnits).append(' ').append(unitName).append(")");
		if (stops.isEmpty()) {
			sb.append(" runs through open country with no marked stops.");
		} else {
			sb.append(" passes ");
			for (int i = 0; i < stops.size(); i++) {
				Stop s = stops.get(i);
				if (i > 0) {
					double legU = CartoGeometry.roundUnit(totalUnits * (s.frac - stops.get(i - 1).frac));
					sb.append(" -> ").append(legU).append(' ').append(CartoStyle.unitLabel(rs.unit, legU))
							.append(" to ");
				}
				sb.append(s.model.displayName()).append(" (").append(s.model.kind.toLowerCase(Locale.ROOT)).append(')');
			}
			sb.append('.');
		}

		// Nearby cover/relief areas touched or bordered along the course
		List<String> nearbyAreas = new ArrayList<>();
		for (ElementModel m : visible) {
			if (m.curveFt == null || m.curveFt.length < 3 || m.kindSpec == null
					|| (m.kindSpec.kindClass() != KindClass.COVER && m.kindSpec.kindClass() != KindClass.RELIEF)) {
				continue;
			}
			boolean near = false;
			for (int s = 0; s <= 12; s++) {
				double[] pt = CartoGeometry.pointAtFraction(line.curveFt, s / 12.0);
				if (CartoGeometry.pointInPolygon(pt[0], pt[1], m.curveFt)
						|| CartoGeometry.distanceToPolyline(pt[0], pt[1], m.curveFt, true) <= tolFt * 1.5) {
					near = true;
					break;
				}
			}
			if (near) {
				nearbyAreas.add(m.displayName() + " (" + m.kind.toLowerCase(Locale.ROOT) + ")");
			}
		}
		if (!nearbyAreas.isEmpty()) {
			sb.append(" Passes near or through: ").append(String.join(", ", nearbyAreas)).append('.');
		}
		return sb.toString();
	}

	private static String describeArea(ResolvedSheet rs, ExtentFt viewFt, List<ElementModel> visible) {
		double wU = CartoGeometry.roundUnit(rs.unit.fromFeet(viewFt.width()));
		double hU = CartoGeometry.roundUnit(rs.unit.fromFeet(viewFt.height()));
		double cx = 0.5 * (viewFt.west() + viewFt.east());
		double cy = 0.5 * (viewFt.south() + viewFt.north());

		Map<String, List<String>> byQuad = new LinkedHashMap<>();
		for (String q : List.of("Centre", "North-west", "North-east", "South-west", "South-east")) {
			byQuad.put(q, new ArrayList<>());
		}
		List<ElementModel> inView = new ArrayList<>();
		for (ElementModel m : visible) {
			double[] anchor = anchorOf(m);
			if (anchor == null || !viewFt.contains(anchor[0], anchor[1], 0.0)) {
				continue;
			}
			inView.add(m);
			if (m.displayName().equals(m.key) && m.name.isBlank()) {
				continue;
			}
			String quad;
			if (Math.abs(anchor[0] - cx) <= viewFt.width() * 0.18
					&& Math.abs(anchor[1] - cy) <= viewFt.height() * 0.18) {
				quad = "Centre";
			} else if (anchor[1] >= cy) {
				quad = anchor[0] < cx ? "North-west" : "North-east";
			} else {
				quad = anchor[0] < cx ? "South-west" : "South-east";
			}
			List<String> bucket = byQuad.get(quad);
			if (bucket.size() < 8) {
				bucket.add(m.displayName());
			}
		}
		StringBuilder sb = new StringBuilder();
		sb.append(wU).append(" by ").append(hU).append(' ').append(CartoStyle.unitLabel(rs.unit, hU))
				.append(", north up. ").append(inView.size()).append(" visible elements in view.");
		for (var e : byQuad.entrySet()) {
			if (!e.getValue().isEmpty()) {
				sb.append(' ').append(e.getKey()).append(": ").append(String.join(", ", e.getValue())).append('.');
			}
		}
		return sb.toString();
	}

	private static String buildSummary(
		ResolvedSheet rs, ExtentFt viewFt, List<ElementModel> visible, List<ElementModel> places,
		List<ElementModel> covers, List<ElementModel> rivers, List<ElementModel> roads, List<ElementModel> buildings,
		List<ElementModel> districts) {
		double wU = CartoGeometry.roundUnit(rs.unit.fromFeet(viewFt.width()));
		double hU = CartoGeometry.roundUnit(rs.unit.fromFeet(viewFt.height()));
		double cx = 0.5 * (viewFt.west() + viewFt.east());
		double cy = 0.5 * (viewFt.south() + viewFt.north());

		Map<String, List<String>> quads = new LinkedHashMap<>();
		for (String q : List.of("North-west", "North-east", "Centre", "South-west", "South-east")) {
			quads.put(q, new ArrayList<>());
		}
		List<ElementModel> rankedPlaces = new ArrayList<>(places);
		if (rankedPlaces.isEmpty() && !buildings.isEmpty()) {
			rankedPlaces.addAll(buildings);
		}
		rankedPlaces.sort(Comparator.comparingInt((ElementModel m) -> m.rank).thenComparing(m -> m.key));
		for (ElementModel p : rankedPlaces) {
			double[] pt = p.atFt != null ? p.atFt : buildingCentroidFt(p);
			if (pt == null || !viewFt.contains(pt[0], pt[1], 0.0) || (p.name.isBlank() && p.shortName == null)) {
				continue;
			}
			String q;
			if (Math.abs(pt[0] - cx) <= viewFt.width() * 0.2 && Math.abs(pt[1] - cy) <= viewFt.height() * 0.2) {
				q = "Centre";
			} else if (pt[1] >= cy) {
				q = pt[0] < cx ? "North-west" : "North-east";
			} else {
				q = pt[0] < cx ? "South-west" : "South-east";
			}
			List<String> list = quads.get(q);
			if (list.size() < 3) {
				list.add(p.displayName());
			}
		}
		StringBuilder sb = new StringBuilder();
		sb.append(wU).append(" by ").append(hU).append(' ').append(CartoStyle.unitLabel(rs.unit, hU))
				.append(", north up. ");
		if (!buildings.isEmpty() || !districts.isEmpty()) {
			sb.append(buildings.size()).append(" buildings, ").append(districts.size()).append(" districts, ")
					.append(rivers.size()).append(" rivers, ").append(roads.size()).append(" roads.");
		} else {
			sb.append(places.size()).append(" places, ").append(covers.size()).append(" cover areas, ")
					.append(rivers.size()).append(" rivers, ").append(roads.size()).append(" roads.");
		}
		for (var e : quads.entrySet()) {
			if (!e.getValue().isEmpty()) {
				sb.append(' ').append(e.getKey()).append(": ").append(String.join(", ", e.getValue())).append('.');
			}
		}
		return sb.toString();
	}

	// =========================================================================
	// Phase 2 Settlement & Site Architectural Fabric Renderer (Layer 8)
	// =========================================================================

	private static void renderCrossings(
		DrawingList.Builder dl, ResolvedSheet rs, List<ElementModel> crossings, boolean isSiteScale,
		List<ElementModel> roads, List<ElementModel> tracks, List<ElementModel> streets, CanvasTransform xf,
		double ftPerPx) {
		for (ElementModel cr : crossings) {
			if (cr.atFt == null) {
				continue;
			}
			double sx = xf.toScreenX(cr.atFt[0]);
			double sy = xf.toScreenY(cr.atFt[1]);
			List<Primitive> cPrims = new ArrayList<>();
			if ("BRIDGE".equals(cr.kind)) {
				if (isSiteScale) {
					double brAng = crossingAngleDeg(cr, roads, tracks, streets, xf);
					double crossedWidthFt = 70.0;
					if (cr.props.get("crosses") instanceof String rk) {
						ElementModel rv = rs.byKey.get(rk);
						if (rv != null && rv.props.get("width_ft") instanceof Number wn && wn.doubleValue() > 0.0) {
							crossedWidthFt = wn.doubleValue() + 28.0;
						}
					}
					double brLenPx = clamp(crossedWidthFt / ftPerPx, 18.0, 96.0);
					double brWidPx = clamp(24.0 / ftPerPx, 6.2, 24.0);
					double parapetOff = brWidPx * 0.5 + 1.0;
					PathData deck = PathData.rect(-brLenPx * 0.5, -brWidPx * 0.5, brLenPx, brWidPx).transformed(sx, sy,
							1.0, brAng);
					PathData wallsP = PathData.builder().moveTo(-brLenPx * 0.54, -parapetOff)
							.lineTo(brLenPx * 0.54, -parapetOff).moveTo(-brLenPx * 0.54, parapetOff)
							.lineTo(brLenPx * 0.54, parapetOff).build().transformed(sx, sy, 1.0, brAng);
					cPrims.add(new Fill(deck, CartoStyle.SITE_ROAD_FILL, 1.0, false));
					cPrims.add(new Stroke(wallsP, CartoSymbols.INK, 1.0, clamp(2.4, 1.8, 3.6)));
					cPrims.add(new Stroke(wallsP, CartoStyle.WALL_FILL, 1.0, clamp(1.1, 0.9, 1.8)));
				} else {
					PathData br = PathData.builder().moveTo(sx - 4.5, sy - 2.6).quadTo(sx, sy - 1.2, sx + 4.5, sy - 2.6)
							.moveTo(sx - 4.5, sy + 2.6).quadTo(sx, sy + 1.2, sx + 4.5, sy + 2.6).build();
					cPrims.add(new Stroke(br, CartoSymbols.HALO, 0.9, 2.6));
					cPrims.add(new Stroke(br, CartoSymbols.INK, 1.0, 1.15));
				}
			} else if ("PASS".equals(cr.kind)) {
				PathData ps = PathData.builder().moveTo(sx - 4.2, sy - 3.6).lineTo(sx - 1.5, sy)
						.lineTo(sx - 4.2, sy + 3.6).moveTo(sx + 4.2, sy - 3.6).lineTo(sx + 1.5, sy)
						.lineTo(sx + 4.2, sy + 3.6).build();
				cPrims.add(new Stroke(ps, CartoSymbols.HALO, 0.85, 2.4));
				cPrims.add(new Stroke(ps, CartoSymbols.INK, 1.0, 1.1));
			} else {
				cPrims.add(new Stamp("dot-site", sx, sy, 1.0, 0.0));
			}
			dl.group(cr.key, cr.kind, cr.rank, cr.displayName(), cPrims);
		}
	}

	private record SettlementLayerResult(List<GeneratedHouse> houses, boolean capped) {
	}

	private static SettlementLayerResult renderSettlementLayer(
		DrawingList.Builder dl, ResolvedSheet rs, CanvasTransform xf, ExtentFt viewFt,
		Map<String, double[][]> drawnGeomFt, SeaGeometry drawnSea, List<double[][]> lakePolysFt,
		List<RiverInput> wideRivers, List<ElementModel> walls, List<ElementModel> gates, List<ElementModel> districts,
		List<ElementModel> streets, List<ElementModel> squares, List<ElementModel> greens, List<ElementModel> gardens,
		List<ElementModel> cemeteries, List<ElementModel> orchards, List<ElementModel> yards,
		List<ElementModel> precincts, List<ElementModel> fields, List<ElementModel> piersDocks,
		List<ElementModel> ships, List<ElementModel> ornaments, List<ElementModel> buildings, List<ElementModel> roads,
		Map<String, double[]> symbolRadiusByKey, List<RectBox> reservedBoxes) {

		double ftPerPx = xf.feetPerRefPx();
		List<WallInput> fabricWalls = new ArrayList<>();
		List<double[][]> closedWallPolysFt = new ArrayList<>();
		for (ElementModel w : walls) {
			double[][] poly = drawnGeomFt.getOrDefault(w.key, w.curveFt);
			if (poly != null && poly.length >= 2) {
				fabricWalls.add(new WallInput(poly, w.closed));
				if (w.closed && poly.length >= 3) {
					closedWallPolysFt.add(poly);
				}
			}
		}

		// 8b. FIELD, YARD, GREEN, PRECINCT, ORCHARD fills
		List<double[][]> blockedPolysFt = new ArrayList<>();
		for (ElementModel fld : fields) {
			double[][] polyFt = drawnGeomFt.getOrDefault(fld.key, fld.curveFt);
			if (polyFt == null || polyFt.length < 3) {
				continue;
			}
			double[][] sc = xf.toScreen(polyFt);
			int fillCol = (CartoMath.hashString(fld.key) & 1L) == 0L ? CartoStyle.FARM_GREEN_A : CartoStyle.FARM_STRAW;
			List<Primitive> fp = new ArrayList<>();
			fp.add(new Fill(PathData.polyline(sc, true), fillCol, 0.72, false));
			fp.add(new Stroke(PathData.polyline(sc, true), CartoStyle.FARM_FURROW, 0.65, 0.75));
			dl.group(fld.key, fld.kind, fld.rank, fld.displayName(), fp);
		}
		for (ElementModel yd : yards) {
			double[][] polyFt = drawnGeomFt.getOrDefault(yd.key, yd.curveFt);
			if (polyFt == null || polyFt.length < 3) {
				continue;
			}
			blockedPolysFt.add(polyFt);
			int col = yd.props.get("surface") instanceof String s ? CartoStyle.surfaceColor(s) : CartoStyle.YARD_FILL;
			dl.group(yd.key, yd.kind, yd.rank, yd.displayName(),
					List.of(new Fill(PathData.polyline(xf.toScreen(polyFt), true), col, 0.92, false)));
		}
		for (ElementModel gr : greens) {
			double[][] polyFt = drawnGeomFt.getOrDefault(gr.key, gr.curveFt);
			if (polyFt == null || polyFt.length < 3) {
				continue;
			}
			blockedPolysFt.add(polyFt);
			dl.group(gr.key, gr.kind, gr.rank, gr.displayName(), List
					.of(new Fill(PathData.polyline(xf.toScreen(polyFt), true), CartoStyle.GREEN_FILL, 0.92, false)));
		}
		for (ElementModel gd : gardens) {
			double[][] polyFt = drawnGeomFt.getOrDefault(gd.key, gd.curveFt);
			if (polyFt == null || polyFt.length < 3) {
				continue;
			}
			blockedPolysFt.add(polyFt);
			List<Primitive> gp = new ArrayList<>();
			PathData rim = PathData.polyline(xf.toScreen(polyFt), true);
			gp.add(new Fill(rim, CartoStyle.GARDEN_LAWN, 0.95, false));
			gp.add(new Stroke(rim, CartoStyle.FARM_FURROW, 0.65, 0.85));
			double[] bbFt = CartoGeometry.boundingBox(polyFt);
			double[] cFt = CartoGeometry.poleOfInaccessibility(polyFt);
			double cx = xf.toScreenX(cFt[0]);
			double cy = xf.toScreenY(cFt[1]);
			double spanPx = Math.min(bbFt[2] - bbFt[0], bbFt[3] - bbFt[1]) / ftPerPx;
			double pathW = clamp(10.0 / ftPerPx, 1.8, 7.5);
			// Crossed gravel parterre walks meeting a central circular pond/fountain
			double rWalk = clamp(spanPx * 0.38, 6.0, 70.0);
			gp.add(new Stroke(PathData.builder().moveTo(cx - rWalk, cy).lineTo(cx + rWalk, cy).moveTo(cx, cy - rWalk)
					.lineTo(cx, cy + rWalk).build(), CartoStyle.GARDEN_PATH, 0.92, pathW));
			double pondR = clamp(Math.min(spanPx * 0.14, 24.0 / ftPerPx), 3.0, 14.0);
			gp.add(new Fill(PathData.circle(cx, cy, pondR + 1.8), CartoStyle.GARDEN_PATH, 0.95, false));
			gp.add(new Fill(PathData.circle(cx, cy, pondR), CartoSymbols.SEA_BASE, 0.94, false));
			gp.add(new Stroke(PathData.circle(cx, cy, pondR), CartoSymbols.INK, 0.78, 0.75));
			gp.add(new Fill(PathData.circle(cx, cy, pondR * 0.34), CartoStyle.WALL_FILL, 0.96, false));
			gp.add(new Stroke(PathData.circle(cx, cy, pondR * 0.34), CartoSymbols.INK, 0.70, 0.55));
			// Lush ornamental trees around perimeter (world-foot zoom-invariant lattice)
			double gdSpPx = 28.0 / ftPerPx;
			double gdTreeScale = clamp((17.0 / ftPerPx) / 9.0, 0.42, 1.25);
			List<LatticePoint> gPts = new ArrayList<>(
					CartoGeometry.lattice(polyFt, ftPerPx, gdSpPx, CartoMath.hashString("gd:" + gd.key), 0.32));
			gPts.sort(Comparator.comparingDouble(lp -> xf.toScreenY(lp.yFt())));
			for (LatticePoint lp : gPts) {
				if (!viewFt.contains(lp.xFt(), lp.yFt(), ftPerPx * 10)) {
					continue;
				}
				double lpx = xf.toScreenX(lp.xFt());
				double lpy = xf.toScreenY(lp.yFt());
				if (StrictMath.hypot(lpx - cx, lpy - cy) < pondR + 6.5) {
					continue;
				}
				if (Math.abs(lpx - cx) < pathW * 0.85 || Math.abs(lpy - cy) < pathW * 0.85) {
					continue;
				}
				if (CartoGeometry.distanceToPolyline(lp.xFt(), lp.yFt(), polyFt, true) >= 12.0) {
					gp.add(new Stamp("crown-small", lpx, lpy, gdTreeScale, 0.0));
				}
			}
			dl.group(gd.key, gd.kind, gd.rank, gd.displayName(), gp);
		}
		for (ElementModel cem : cemeteries) {
			double[][] polyFt = drawnGeomFt.getOrDefault(cem.key, cem.curveFt);
			if (polyFt == null || polyFt.length < 3) {
				continue;
			}
			blockedPolysFt.add(polyFt);
			List<Primitive> cp = new ArrayList<>();
			PathData rim = PathData.polyline(xf.toScreen(polyFt), true);
			cp.add(new Fill(rim, CartoStyle.CEMETERY_LAWN, 0.94, false));
			cp.add(new Stroke(rim, CartoStyle.FARM_FURROW, 0.60, 0.8));
			// Neat rows of pale stone headstones + dark perimeter cypresses
			double stSpPx = 18.0 / ftPerPx;
			PathData.Builder stones = PathData.builder();
			List<double[]> cypresses = new ArrayList<>();
			for (LatticePoint lp : CartoGeometry.lattice(polyFt, ftPerPx, stSpPx,
					CartoMath.hashString("cem:" + cem.key), 0.14)) {
				if (!viewFt.contains(lp.xFt(), lp.yFt(), ftPerPx * 8)) {
					continue;
				}
				double dEdge = CartoGeometry.distanceToPolyline(lp.xFt(), lp.yFt(), polyFt, true);
				if (dEdge < 10.0) {
					continue;
				}
				double sx = xf.toScreenX(lp.xFt());
				double sy = xf.toScreenY(lp.yFt());
				if (dEdge < 28.0 && CartoMath.unitDouble(CartoMath.mix64(lp.seed() ^ 19L)) < 0.28) {
					cypresses.add(new double[] {sx, sy});
				} else if (CartoMath.unitDouble(CartoMath.mix64(lp.seed() ^ 23L)) < 0.72) {
					double sw = clamp(4.5 / ftPerPx, 1.4, 4.2);
					double sh = clamp(2.4 / ftPerPx, 0.9, 2.2);
					stones.append(PathData.rect(sx - sw * 0.5, sy - sh * 0.5, sw, sh));
				}
			}
			PathData sp = stones.build();
			if (!sp.isEmpty()) {
				cp.add(new Fill(sp, CartoStyle.WALL_FILL, 0.92, false));
				cp.add(new Stroke(sp, CartoSymbols.INK, 0.58, 0.55));
			}
			double cypR = clamp(7.5 / ftPerPx, 1.8, 5.2);
			for (double[] c : cypresses) {
				cp.add(new Fill(PathData.circle(c[0] + 1.0, c[1] + 1.2, cypR), CartoStyle.SHADOW_WARM, 0.30, false));
				cp.add(new Fill(PathData.circle(c[0], c[1], cypR), CartoStyle.CYPRESS_FILL, 0.96, false));
				cp.add(new Stroke(PathData.circle(c[0], c[1], cypR), CartoSymbols.INK, 0.70, 0.60));
			}
			dl.group(cem.key, cem.kind, cem.rank, cem.displayName(), cp);
		}
		for (ElementModel pr : precincts) {
			double[][] polyFt = drawnGeomFt.getOrDefault(pr.key, pr.curveFt);
			if (polyFt == null || polyFt.length < 3) {
				continue;
			}
			blockedPolysFt.add(polyFt);
			int col = pr.props.get("surface") instanceof String s ? CartoStyle.surfaceColor(s)
					: CartoStyle.PRECINCT_FILL;
			dl.group(pr.key, pr.kind, pr.rank, pr.displayName(),
					List.of(new Fill(PathData.polyline(xf.toScreen(polyFt), true), col, 0.94, false)));
		}
		for (ElementModel orch : orchards) {
			double[][] polyFt = drawnGeomFt.getOrDefault(orch.key, orch.curveFt);
			if (polyFt == null || polyFt.length < 3) {
				continue;
			}
			blockedPolysFt.add(polyFt);
			List<Primitive> op = new ArrayList<>();
			PathData rim = PathData.polyline(xf.toScreen(polyFt), true);
			op.add(new Fill(rim, CartoStyle.ORCHARD_FILL, 0.92, false));
			op.add(new Stroke(rim, CartoStyle.FARM_FURROW, 0.65, 0.8));
			// Planted regular orchard rows (world-foot D19 grid + relative-scale canopies)
			double orchSpacingPx = CartoStyle.ORCHARD_CROWN_SPACING_FT / ftPerPx;
			double orchScale = clamp((13.0 / ftPerPx) / 9.0, 0.46, 1.18);
			List<LatticePoint> rows = new ArrayList<>(
					CartoGeometry.lattice(polyFt, ftPerPx, orchSpacingPx, 0x4F524348L, 0.10));
			rows.sort(Comparator.comparingDouble(lp -> xf.toScreenY(lp.yFt())));
			for (LatticePoint lp : rows) {
				if (viewFt.contains(lp.xFt(), lp.yFt(), ftPerPx * 10)
						&& CartoGeometry.distanceToPolyline(lp.xFt(), lp.yFt(), polyFt, true) >= 10.0) {
					op.add(new Stamp("crown-small", xf.toScreenX(lp.xFt()), xf.toScreenY(lp.yFt()), orchScale, 0.0));
				}
			}
			dl.group(orch.key, orch.kind, orch.rank, orch.displayName(), op);
		}

		// Collect hard building & pier footprints early for clearances (ships, market stalls, trees, fabric)
		List<double[][]> hardBuildingPolysFt = new ArrayList<>();
		for (ElementModel b : buildings) {
			hardBuildingPolysFt.addAll(buildingPolysOf(b, drawnGeomFt));
		}
		List<double[][]> allPierPolysFt = new ArrayList<>();
		for (ElementModel pd : piersDocks) {
			allPierPolysFt.addAll(buildingPolysOf(pd, drawnGeomFt));
		}

		// 8c. Waterfront PIER & DOCK timber structures + world-scaled moored harbour ships!
		for (ElementModel pd : piersDocks) {
			List<double[][]> polys = buildingPolysOf(pd, drawnGeomFt);
			if (polys.isEmpty()) {
				continue;
			}
			List<Primitive> pPrims = new ArrayList<>();
			for (double[][] polyFt : polys) {
				blockedPolysFt.add(polyFt);
				double[][] sc = xf.toScreen(polyFt);
				double sh = clamp(6.0 / ftPerPx, 1.1, 3.2);
				pPrims.add(new Fill(PathData.polyline(offsetScreen(sc, sh, sh * 1.25), true), CartoStyle.SHADOW_WARM,
						0.30, false));
				pPrims.add(new Fill(PathData.polyline(sc, true), CartoStyle.PIER_TIMBER, 1.0, false));
				if (sc.length == 4) {
					addTimberPlanks(pPrims, sc);
					if ("DOCK".equals(pd.kind)) {
						addDockCargo(pPrims, pd.key, sc);
					}
				}
				pPrims.add(new Stroke(PathData.polyline(sc, true), CartoSymbols.INK, 0.96, 1.05));
				double pileR = clamp(5.5 / ftPerPx, 1.1, 3.0);
				for (double[] corner : sc) {
					pPrims.add(new Fill(PathData.circle(corner[0], corner[1], pileR), CartoStyle.PIER_PLANK_INK, 0.95,
							false));
				}
				if (!Boolean.FALSE.equals(pd.props.get("ships")) && polyFt.length == 4) {
					addMooredShips(pPrims, pd.key, pd.kind, polyFt, drawnSea, wideRivers, allPierPolysFt,
							hardBuildingPolysFt, xf, ftPerPx, viewFt);
				}
			}
			dl.group(pd.key, pd.kind, pd.rank, pd.displayName(), pPrims);
			double bx0 = Double.POSITIVE_INFINITY;
			double by0 = Double.POSITIVE_INFINITY;
			double bx1 = Double.NEGATIVE_INFINITY;
			double by1 = Double.NEGATIVE_INFINITY;
			for (double[][] polyFt : polys) {
				for (double[] p : xf.toScreen(polyFt)) {
					bx0 = Math.min(bx0, p[0]);
					by0 = Math.min(by0, p[1]);
					bx1 = Math.max(bx1, p[0]);
					by1 = Math.max(by1, p[1]);
				}
			}
			if (Double.isFinite(bx0)) {
				double sx = 0.5 * (bx0 + bx1);
				double sy = 0.5 * (by0 + by1);
				double halfH = Math.max(8.0, 0.5 * (by1 - by0));
				symbolRadiusByKey.put(pd.key, new double[] {sx, sy, halfH, bx0, by0, bx1, by1});
			}
		}

		// 8c+. Deterministic open-harbour anchored/sailing vessels & explicit named SHIPs
		if (drawnSea != null && !allPierPolysFt.isEmpty()) {
			List<Primitive> harborShips = new ArrayList<>();
			addAnchoredHarbourShips(harborShips, allPierPolysFt, drawnSea, wideRivers, ships, xf, ftPerPx, viewFt);
			if (!harborShips.isEmpty()) {
				dl.group("harbour-vessels", "SHIP", 5, "Harbour vessels", harborShips);
			}
		}
		for (ElementModel sh : ships) {
			if (sh.atFt == null || !viewFt.contains(sh.atFt[0], sh.atFt[1], ftPerPx * 28.0)) {
				continue;
			}
			String vessel = sh.props.get("vessel") instanceof String vs ? vs.trim().toUpperCase(Locale.ROOT)
					: "CARRACK";
			double[] defSz = CartoTemplates.defaultShipSizeFt(vessel);
			double lenFt = sh.props.get("length_ft") instanceof Number ln && ln.doubleValue() > 0.0 ? ln.doubleValue()
					: defSz[0];
			double beamFt = defSz[1] * (lenFt / defSz[0]);
			double rot = sh.props.get("rotate") instanceof Number rn ? rn.doubleValue() : -18.0;
			double sx = xf.toScreenX(sh.atFt[0]);
			double sy = xf.toScreenY(sh.atFt[1]);
			double lenPx = clamp(lenFt / ftPerPx, 9.0, 72.0);
			double beamPx = clamp(beamFt / ftPerPx, 3.2, 22.0);
			List<Primitive> sp = new ArrayList<>();
			drawShipWake(sp, sx, sy, lenPx, beamPx, rot);
			drawShipVessel(sp, sx, sy, lenPx, beamPx, rot, vessel);
			dl.group(sh.key, sh.kind, sh.rank, sh.displayName(), sp);
			double r = Math.max(lenPx, beamPx) * 0.5;
			symbolRadiusByKey.put(sh.key,
					new double[] {sx, sy, Math.max(7.0, beamPx * 0.5), sx - r, sy - r, sx + r, sy + r});
		}

		// 8d. STREET carriageways
		List<StreetInput> fabricStreets = new ArrayList<>();
		for (ElementModel st : streets) {
			double[][] ptsFt = drawnGeomFt.getOrDefault(st.key, st.curveFt);
			if (ptsFt == null || ptsFt.length < 2) {
				continue;
			}
			double widthFt = st.props.get("width_ft") instanceof Number wn && wn.doubleValue() > 0.0 ? wn.doubleValue()
					: (st.rank <= 1 ? 30.0 : st.rank == 2 ? 22.0 : 14.0);
			double widthPx = Math.max(3.4, Math.min(20.0, widthFt / ftPerPx));
			// Pure canonical-foot half-width (D19 strict zoom-invariance: never depends on viewport ftPerPx)
			fabricStreets.add(new StreetInput(st.key, st.rank, ptsFt, widthFt * 0.5));
			PathData sp = PathData.polyline(xf.toScreen(ptsFt), false);
			dl.group(st.key, st.kind, st.rank, st.displayName(),
					List.of(new Stroke(sp, CartoStyle.STREET_CASING, 0.58, widthPx + 1.8),
							new Stroke(sp, CartoStyle.STREET_FILL, 1.0, widthPx)));
		}

		// 8e. SQUARE (surface colour + cobble/paved/gravel micro-texture + optional market stalls)
		for (ElementModel sq : squares) {
			double[][] polyFt = drawnGeomFt.getOrDefault(sq.key, sq.curveFt);
			if (polyFt == null || polyFt.length < 3) {
				continue;
			}
			blockedPolysFt.add(polyFt);
			String surf = sq.props.get("surface") instanceof String s ? s.trim().toUpperCase(Locale.ROOT) : null;
			List<Primitive> sqPrims = new ArrayList<>();
			PathData rim = PathData.polyline(xf.toScreen(polyFt), true);
			sqPrims.add(new Fill(rim, CartoStyle.surfaceColor(surf), 1.0, false));
			if ("COBBLE".equals(surf) || "PAVED".equals(surf)) {
				PathData.Builder joints = PathData.builder();
				double step = "PAVED".equals(surf) ? 9.5 : 7.0;
				for (LatticePoint lp : CartoGeometry.lattice(polyFt, ftPerPx, step, 0x434F4242L, 0.16)) {
					double sx = xf.toScreenX(lp.xFt());
					double sy = xf.toScreenY(lp.yFt());
					joints.moveTo(sx - 2.2, sy).lineTo(sx + 2.2, sy);
				}
				sqPrims.add(new Stroke(joints.build(), 0x847F74, 0.55, 0.55));
			} else if ("GRAVEL".equals(surf)) {
				PathData.Builder dots = PathData.builder();
				for (LatticePoint lp : CartoGeometry.lattice(polyFt, ftPerPx, 9.0, 0x47524156L, 0.35)) {
					double sx = xf.toScreenX(lp.xFt());
					double sy = xf.toScreenY(lp.yFt());
					dots.moveTo(sx - 0.8, sy).lineTo(sx + 0.8, sy);
				}
				sqPrims.add(new Stroke(dots.build(), 0x9C8F6E, 0.50, 0.7));
			}
			sqPrims.add(new Stroke(rim, 0xA8996E, 0.9, 1.0));
			String sqNameLow = sq.name == null ? "" : sq.name.toLowerCase(Locale.ROOT);
			boolean drawStalls = Boolean.TRUE.equals(sq.props.get("market_stalls"))
					|| (!Boolean.FALSE.equals(sq.props.get("market_stalls")) && (sqNameLow.contains("market")
							|| sqNameLow.contains("bazaar") || sqNameLow.contains("fair")));
			if (drawStalls) {
				addMarketStalls(sqPrims, sq.key, polyFt, hardBuildingPolysFt, xf, ftPerPx, viewFt);
			}
			// Optional central stone fountain / market cross when center is open (never collides with buildings)
			boolean drawFountain = Boolean.TRUE.equals(sq.props.get("fountain"))
					|| (!Boolean.FALSE.equals(sq.props.get("fountain")) && drawStalls);
			if (drawFountain) {
				double[] cenFt = CartoGeometry.poleOfInaccessibility(polyFt);
				boolean centerClear = true;
				for (double[][] bp : hardBuildingPolysFt) {
					if (CartoGeometry.pointInPolygon(cenFt[0], cenFt[1], bp)
							|| CartoGeometry.distanceToPolyline(cenFt[0], cenFt[1], bp, true) < 28.0) {
						centerClear = false;
						break;
					}
				}
				if (centerClear && CartoGeometry.distanceToPolyline(cenFt[0], cenFt[1], polyFt, true) >= 34.0) {
					drawPlazaFountain(sqPrims, xf.toScreenX(cenFt[0]), xf.toScreenY(cenFt[1]),
							clamp(11.0 / ftPerPx, 2.4, 9.5));
				}
			}
			dl.group(sq.key, sq.kind, sq.rank, sq.displayName(), sqPrims);
		}

		// 8f. D19 Procedural Settlement Fabric (backlot courtyard gardens + multi-shape sunlit/shaded roofs!)
		List<GeneratedHouse> generatedHouses = List.of();
		boolean fabricCapped = false;
		List<DistrictInput> districtInputs = new ArrayList<>();
		List<ElementModel> gardenDistricts = new ArrayList<>();
		for (ElementModel d : districts) {
			double[][] polyFt = drawnGeomFt.getOrDefault(d.key, d.curveFt);
			if (polyFt != null && polyFt.length >= 3) {
				String dens = d.props.get("density") instanceof String s ? s : "MEDIUM";
				String roofPal = d.props.get("roof") instanceof String r ? r : null;
				districtInputs.add(new DistrictInput(d.key, dens, roofPal, polyFt));
				if (!Boolean.FALSE.equals(d.props.get("gardens"))) {
					gardenDistricts.add(d);
				}
			}
		}
		if ((!closedWallPolysFt.isEmpty() || !districtInputs.isEmpty())
				&& (rs.scale == Scale.SETTLEMENT || !districtInputs.isEmpty())) {
			List<SuburbRoadInput> suburbRoads = collectSuburbRoads(roads, gates, drawnGeomFt);
			FabricResult fr = SettlementFabric.generate(fabricWalls, fabricStreets, districtInputs, suburbRoads,
					blockedPolysFt, hardBuildingPolysFt, wideRivers, lakePolysFt, drawnSea);
			generatedHouses = fr.houses();
			fabricCapped = fr.capped();

			// Render lush walled backyard gardens & shade trees inside open urban block interiors
			if (!gardenDistricts.isEmpty() && !generatedHouses.isEmpty()) {
				renderDistrictBlockGardens(dl, fabricWalls, closedWallPolysFt, gardenDistricts, drawnGeomFt,
						fabricStreets, blockedPolysFt, hardBuildingPolysFt, generatedHouses, wideRivers, lakePolysFt,
						drawnSea, xf, ftPerPx, viewFt);
			}

			if (!generatedHouses.isEmpty()) {
				renderGeneratedHouseFabric(dl, generatedHouses, xf, ftPerPx, viewFt);
			}
		}

		// 8g. Stored BUILDING footprints (two-tone sunlit/shaded roofs + civic/sacred architectural detail!)
		for (ElementModel b : buildings) {
			List<double[][]> polys = buildingPolysOf(b, drawnGeomFt);
			if (polys.isEmpty()) {
				continue;
			}
			List<Primitive> bPrims = new ArrayList<>();
			if ("FOOTINGS".equals(b.status)) {
				for (double[][] polyFt : polys) {
					PathData p = PathData.polyline(xf.toScreen(polyFt), true);
					bPrims.add(new Fill(p, 0xEAE0C2, 0.34, false));
					bPrims.add(new Stroke(p, CartoStyle.FOOTINGS_INK, 0.95, 1.3, new double[] {3.6, 2.2}));
				}
			} else if ("BUILDING".equals(b.status)) {
				for (double[][] polyFt : polys) {
					double[][] sc = xf.toScreen(polyFt);
					PathData p = PathData.polyline(sc, true);
					bPrims.add(new Fill(p, 0xE2D2B0, 0.58, false));
					bPrims.add(new Stroke(p, CartoSymbols.INK, 0.72, 0.85));
					bPrims.add(new Stroke(p, CartoStyle.FOOTINGS_INK, 0.95, 1.35, new double[] {4.8, 2.4}));
				}
			} else if ("RUINED".equals(b.status)) {
				for (double[][] polyFt : polys) {
					PathData p = PathData.polyline(xf.toScreen(polyFt), true);
					bPrims.add(new Fill(p, CartoSymbols.STONE_MID, 0.45, false));
					bPrims.add(new Stroke(p, CartoSymbols.INK, 0.9, 1.2, new double[] {5.0, 2.4, 2.0, 2.4}));
				}
			} else {
				renderStandingBuilding(bPrims, b, polys, xf, ftPerPx);
				if ("DAMAGED".equals(b.status) && !polys.isEmpty()) {
					double[][] sc = xf.toScreen(polys.get(0));
					if (sc.length >= 3) {
						PathData crack = PathData.builder().moveTo(sc[0][0], sc[0][1])
								.lineTo(sc[sc.length / 2][0], sc[sc.length / 2][1]).build();
						bPrims.add(new Stroke(crack, CartoSymbols.INK, 0.85, 1.2, new double[] {2.5, 2.0}));
					}
				}
			}
			dl.group(b.key, b.kind, b.rank, b.displayName(), bPrims);
			double[] cen = buildingCentroidFt(b);
			if (cen != null) {
				double[] bb = unionScreenBounds(polys, xf);
				double sx = bb != null ? 0.5 * (bb[0] + bb[2]) : xf.toScreenX(cen[0]);
				double sy = bb != null ? 0.5 * (bb[1] + bb[3]) : xf.toScreenY(cen[1]);
				double halfH = bb != null ? Math.max(6.0, 0.5 * (bb[3] - bb[1])) : 8.0;
				if (bb != null) {
					symbolRadiusByKey.put(b.key, new double[] {sx, sy, halfH, bb[0], bb[1], bb[2], bb[3]});
				} else {
					symbolRadiusByKey.put(b.key, new double[] {sx, sy, halfH});
				}
				if (bb != null && (b.name != null && !b.name.isBlank())) {
					reservedBoxes.add(new RectBox(bb[0] - 1.5, bb[1] - 1.5, bb[2] + 1.5, bb[3] + 1.5));
				}
			}
		}

		// 8g+. Civic micro-landmarks: FOUNTAIN & MONUMENT
		for (ElementModel orn : ornaments) {
			if (orn.atFt == null || !viewFt.contains(orn.atFt[0], orn.atFt[1], ftPerPx * 14.0)) {
				continue;
			}
			double sx = xf.toScreenX(orn.atFt[0]);
			double sy = xf.toScreenY(orn.atFt[1]);
			double mult = orn.props.get("scale") instanceof Number sn && sn.doubleValue() > 0.0
					? clamp(sn.doubleValue(), 0.5, 2.2) : 1.0;
			double r = clamp((12.0 * mult) / ftPerPx, 2.8, 12.0);
			List<Primitive> op = new ArrayList<>();
			if ("FOUNTAIN".equals(orn.kind)) {
				drawPlazaFountain(op, sx, sy, r);
			} else {
				drawPlazaMonument(op, sx, sy, r);
			}
			dl.group(orn.key, orn.kind, orn.rank, orn.displayName(), op);
			symbolRadiusByKey.put(orn.key, new double[] {sx, sy, r + 2.0, sx - r, sy - r, sx + r, sy + r});
		}

		// 8h. Precinct parkland trees (world-scaled!) + walled precinct, orchard, garden & cemetery enclosures
		double encWallCorePx = clamp(5.5 / ftPerPx, 1.5, 5.0);
		double encWallInkPx = encWallCorePx + clamp(2.0, 1.4, 2.6);
		double precinctTreeScale = clamp((24.0 / ftPerPx) / 14.0, 0.50, 1.35);
		double precinctSpPx = CartoStyle.PRECINCT_CROWN_SPACING_FT / ftPerPx;
		for (ElementModel pr : precincts) {
			double[][] polyFt = drawnGeomFt.getOrDefault(pr.key, pr.curveFt);
			if (polyFt == null || polyFt.length < 3) {
				continue;
			}
			List<Primitive> prOver = new ArrayList<>();
			List<LatticePoint> pts = new ArrayList<>(
					CartoGeometry.lattice(polyFt, ftPerPx, precinctSpPx, 0x50524543L, 0.34));
			pts.sort(Comparator.comparingDouble(lp -> xf.toScreenY(lp.yFt())));
			for (LatticePoint lp : pts) {
				if (!viewFt.contains(lp.xFt(), lp.yFt(), ftPerPx * 10)) {
					continue;
				}
				if (CartoGeometry.distanceToPolyline(lp.xFt(), lp.yFt(), polyFt, true) < 22.0) {
					continue;
				}
				boolean nearBld = false;
				for (double[][] bp : hardBuildingPolysFt) {
					if (CartoGeometry.pointInPolygon(lp.xFt(), lp.yFt(), bp)
							|| CartoGeometry.distanceToPolyline(lp.xFt(), lp.yFt(), bp, true) < 24.0) {
						nearBld = true;
						break;
					}
				}
				if (!nearBld) {
					prOver.add(
							new Stamp("crown", xf.toScreenX(lp.xFt()), xf.toScreenY(lp.yFt()), precinctTreeScale, 0.0));
				}
			}
			if (Boolean.TRUE.equals(pr.props.get("walled"))) {
				PathData rim = PathData.polyline(xf.toScreen(polyFt), true);
				prOver.add(new Stroke(rim, CartoSymbols.INK, 1.0, encWallInkPx));
				prOver.add(new Stroke(rim, CartoStyle.WALL_FILL, 1.0, encWallCorePx));
			}
			if (!prOver.isEmpty()) {
				dl.group(pr.key + "-enclosure", pr.kind, pr.rank, pr.displayName(), prOver);
			}
		}
		for (ElementModel orch : orchards) {
			if (Boolean.TRUE.equals(orch.props.get("walled"))) {
				double[][] polyFt = drawnGeomFt.getOrDefault(orch.key, orch.curveFt);
				if (polyFt != null && polyFt.length >= 3) {
					PathData rim = PathData.polyline(xf.toScreen(polyFt), true);
					dl.group(orch.key + "-wall", orch.kind, orch.rank, orch.displayName(),
							List.of(new Stroke(rim, CartoSymbols.INK, 1.0, encWallInkPx),
									new Stroke(rim, CartoStyle.WALL_FILL, 1.0, encWallCorePx)));
				}
			}
		}
		for (ElementModel gd : gardens) {
			if (Boolean.TRUE.equals(gd.props.get("walled"))) {
				double[][] polyFt = drawnGeomFt.getOrDefault(gd.key, gd.curveFt);
				if (polyFt != null && polyFt.length >= 3) {
					PathData rim = PathData.polyline(xf.toScreen(polyFt), true);
					dl.group(gd.key + "-wall", gd.kind, gd.rank, gd.displayName(),
							List.of(new Stroke(rim, CartoSymbols.INK, 1.0, encWallInkPx),
									new Stroke(rim, CartoStyle.WALL_FILL, 1.0, encWallCorePx)));
				}
			}
		}
		for (ElementModel cem : cemeteries) {
			if (Boolean.TRUE.equals(cem.props.get("walled"))) {
				double[][] polyFt = drawnGeomFt.getOrDefault(cem.key, cem.curveFt);
				if (polyFt != null && polyFt.length >= 3) {
					PathData rim = PathData.polyline(xf.toScreen(polyFt), true);
					dl.group(cem.key + "-wall", cem.kind, cem.rank, cem.displayName(),
							List.of(new Stroke(rim, CartoSymbols.INK, 1.0, encWallInkPx),
									new Stroke(rim, CartoStyle.WALL_FILL, 1.0, encWallCorePx)));
				}
			}
		}

		// 8i. Fortified WALLs, circular bastion towers & oriented GATE portals (world-space relative scale!)
		double towerScale = clamp((36.0 / ftPerPx) / 14.0, 0.62, 1.55);
		double gateScale = clamp((52.0 / ftPerPx) / 20.0, 0.68, 1.55);
		record ProjectedGate(ElementModel model, double gx, double gy, double angDeg) {
		}
		List<ProjectedGate> projectedGates = new ArrayList<>(gates.size());
		List<double[]> gateScreenPts = new ArrayList<>(gates.size());
		for (ElementModel g : gates) {
			if (g.atFt == null) {
				continue;
			}
			ElementModel targetWall = null;
			if (g.props.get("wall") instanceof String wk && !wk.isBlank()) {
				for (ElementModel w : walls) {
					if (wk.equals(w.key)) {
						targetWall = w;
						break;
					}
				}
			}
			if (targetWall == null && !walls.isEmpty()) {
				double bestWallDist = Double.POSITIVE_INFINITY;
				for (ElementModel w : walls) {
					double[][] candFt = drawnGeomFt.getOrDefault(w.key, w.curveFt);
					if (candFt != null && candFt.length >= 2) {
						double d = CartoGeometry.distanceToPolyline(g.atFt[0], g.atFt[1], candFt, w.closed);
						if (d < bestWallDist) {
							bestWallDist = d;
							targetWall = w;
						}
					}
				}
			}
			double gx = xf.toScreenX(g.atFt[0]);
			double gy = xf.toScreenY(g.atFt[1]);
			double angDeg = 0.0;
			if (targetWall != null) {
				double[][] wFt = drawnGeomFt.getOrDefault(targetWall.key, targetWall.curveFt);
				if (wFt != null && wFt.length >= 2) {
					double[][] wSc = xf.toScreen(wFt);
					var proj = CartoGeometry.projectOntoPolyline(g.atFt[0], g.atFt[1], wFt, targetWall.closed);
					gx = xf.toScreenX(proj.x());
					gy = xf.toScreenY(proj.y());
					int seg = Math.max(0, Math.min(wSc.length - 1, proj.segmentIndex()));
					int nextSeg = targetWall.closed ? (seg + 1) % wSc.length : Math.min(wSc.length - 1, seg + 1);
					int nearVert = -1;
					double bestVertFt = 2.0;
					for (int cand : new int[] {seg, nextSeg}) {
						double dv = StrictMath.hypot(wFt[cand][0] - proj.x(), wFt[cand][1] - proj.y());
						if (dv <= bestVertFt) {
							bestVertFt = dv;
							nearVert = cand;
						}
					}
					if (nearVert >= 0) {
						double[] prev = targetWall.closed ? wSc[(nearVert - 1 + wSc.length) % wSc.length]
								: wSc[Math.max(0, nearVert - 1)];
						double[] next = targetWall.closed ? wSc[(nearVert + 1) % wSc.length]
								: wSc[Math.min(wSc.length - 1, nearVert + 1)];
						angDeg = CartoMath.radToDeg(StrictMath.atan2(next[1] - prev[1], next[0] - prev[0]));
					} else {
						double[] a = wSc[seg];
						double[] b = wSc[nextSeg];
						angDeg = CartoMath.radToDeg(StrictMath.atan2(b[1] - a[1], b[0] - a[0]));
					}
				}
			}
			projectedGates.add(new ProjectedGate(g, gx, gy, angDeg));
			gateScreenPts.add(new double[] {gx, gy});
		}
		for (ElementModel w : walls) {
			double[][] ptsFt = drawnGeomFt.getOrDefault(w.key, w.curveFt);
			if (ptsFt == null || ptsFt.length < 2) {
				continue;
			}
			double[][] sc = xf.toScreen(ptsFt);
			String mat = w.props.get("material") instanceof String s ? s.trim().toUpperCase(Locale.ROOT) : "STONE";
			int coreCol = ("TIMBER".equals(mat) || "WOOD".equals(mat) || "PALISADE".equals(mat)) ? CartoSymbols.TIMBER
					: CartoStyle.WALL_FILL;
			double wallFt = w.props.get("width_ft") instanceof Number wn && wn.doubleValue() > 0.0 ? wn.doubleValue()
					: (rs.scale == Scale.SETTLEMENT ? 15.0 : 6.5);
			double corePx = clamp(wallFt / ftPerPx, 2.8, 14.0);
			double inkPx = corePx + clamp(corePx * 0.65, 2.2, 3.6);
			double shOff = clamp(corePx * 0.42, 1.2, 3.2);
			List<Primitive> wPrims = new ArrayList<>();
			if ("FOOTINGS".equals(w.status)) {
				wPrims.add(new Stroke(PathData.polyline(sc, w.closed), CartoStyle.FOOTINGS_INK, 0.95,
						Math.max(1.8, corePx * 0.75), new double[] {4.2, 2.4}));
			} else if ("BUILDING".equals(w.status)) {
				wPrims.add(new Stroke(PathData.polyline(sc, w.closed), CartoSymbols.INK, 0.75, inkPx * 0.85,
						new double[] {5.5, 2.5}));
				wPrims.add(new Stroke(PathData.polyline(sc, w.closed), coreCol, 0.75, corePx * 0.80,
						new double[] {5.5, 2.5}));
			} else if ("RUINED".equals(w.status)) {
				wPrims.add(new Stroke(PathData.polyline(sc, w.closed), CartoSymbols.INK, 0.85, inkPx * 0.85,
						new double[] {6.0, 2.8, 2.2, 2.8}));
				wPrims.add(new Stroke(PathData.polyline(sc, w.closed), CartoSymbols.STONE_MID, 0.80, corePx * 0.80,
						new double[] {6.0, 2.8, 2.2, 2.8}));
			} else {
				wPrims.add(new Stroke(PathData.polyline(offsetScreen(sc, shOff, shOff * 1.25), w.closed),
						CartoStyle.SHADOW_WARM, 0.30, inkPx + 0.6));
				wPrims.add(new Stroke(PathData.polyline(sc, w.closed), CartoSymbols.INK, 1.0, inkPx));
				wPrims.add(new Stroke(PathData.polyline(sc, w.closed), coreCol, 1.0, corePx));
			}
			if (Boolean.TRUE.equals(w.props.get("towers")) && w.rawPtsFt != null) {
				for (double[] vFt : w.rawPtsFt) {
					double vx = xf.toScreenX(vFt[0]);
					double vy = xf.toScreenY(vFt[1]);
					boolean nearGate = false;
					for (double[] gp : gateScreenPts) {
						if (StrictMath.hypot(vx - gp[0], vy - gp[1]) < 14.0 * gateScale) {
							nearGate = true;
							break;
						}
					}
					if (!nearGate) {
						wPrims.add(new Stamp("wall-tower", vx, vy, towerScale, 0.0));
					}
				}
			}
			dl.group(w.key, w.kind, w.rank, w.displayName(), wPrims);
		}
		for (ProjectedGate pg : projectedGates) {
			ElementModel g = pg.model();
			double gx = pg.gx();
			double gy = pg.gy();
			dl.group(g.key, g.kind, g.rank, g.displayName(),
					List.of(new Stamp("wall-gate", gx, gy, gateScale, pg.angDeg())));
			double gHit = 9.0 * gateScale + 2.0;
			symbolRadiusByKey.put(g.key, new double[] {gx, gy, gHit});
			reservedBoxes.add(new RectBox(gx - gHit, gy - gHit, gx + gHit, gy + gHit));
		}

		return new SettlementLayerResult(generatedHouses, fabricCapped);
	}

	private static List<SuburbRoadInput> collectSuburbRoads(
		List<ElementModel> roads, List<ElementModel> gates, Map<String, double[][]> drawnGeomFt) {
		if (roads.isEmpty() || gates.isEmpty()) {
			return List.of();
		}
		Set<String> gateKeys = new LinkedHashSet<>();
		for (ElementModel g : gates) {
			gateKeys.add(g.key);
		}
		List<SuburbRoadInput> out = new ArrayList<>();
		for (ElementModel r : roads) {
			double[][] pts = drawnGeomFt.getOrDefault(r.key, r.curveFt);
			if (pts == null || pts.length < 2) {
				continue;
			}
			if (!r.nodeKeys.isEmpty()) {
				String first = r.nodeKeys.get(0);
				String last = r.nodeKeys.get(r.nodeKeys.size() - 1);
				if (gateKeys.contains(first)) {
					out.add(new SuburbRoadInput(r.key + ":" + first, pts, SettlementFabric.SUBURB_ROAD_HALF_WIDTH_FT));
				} else if (gateKeys.contains(last)) {
					double[][] rev = CartoGeometry.copyPoints(pts);
					CartoGeometry.reverseInPlace(rev);
					out.add(new SuburbRoadInput(r.key + ":" + last, rev, SettlementFabric.SUBURB_ROAD_HALF_WIDTH_FT));
				}
			}
		}
		return out;
	}

	private static void renderDistrictBlockGardens(
		DrawingList.Builder dl, List<WallInput> fabricWalls, List<double[][]> closedWallPolysFt,
		List<ElementModel> gardenDistricts, Map<String, double[][]> drawnGeomFt, List<StreetInput> fabricStreets,
		List<double[][]> blockedPolysFt, List<double[][]> hardBuildingPolysFt, List<GeneratedHouse> generatedHouses,
		List<RiverInput> wideRivers, List<double[][]> lakePolysFt, SeaGeometry drawnSea, CanvasTransform xf,
		double ftPerPx, ExtentFt viewFt) {
		// Spatial bucket of generated houses for fast O(1) backyard pocket checks
		double hCell = 72.0;
		Map<Long, List<GeneratedHouse>> hGrid = new LinkedHashMap<>();
		for (GeneratedHouse h : generatedHouses) {
			long gx = (long) Math.floor(h.cxFt() / hCell);
			long gy = (long) Math.floor(h.cyFt() / hCell);
			hGrid.computeIfAbsent((gx << 32) ^ (gy & 0xffffffffL), k -> new ArrayList<>()).add(h);
		}
		List<Primitive> gardenPrims = new ArrayList<>();
		List<Stamp> treeStamps = new ArrayList<>();
		double spPx = 46.0 / ftPerPx;
		double treeScale = clamp((18.0 / ftPerPx) / 9.0, 0.40, 1.32);
		for (ElementModel d : gardenDistricts) {
			double[][] polyFt = drawnGeomFt.getOrDefault(d.key, d.curveFt);
			if (polyFt == null || polyFt.length < 3) {
				continue;
			}
			double[] dPole = CartoGeometry.poleOfInaccessibility(polyFt);
			double[][] encWall = SettlementFabric.smallestEnclosingWall(dPole[0], dPole[1], closedWallPolysFt);
			for (LatticePoint lp : CartoGeometry.lattice(polyFt, ftPerPx, spPx,
					CartoMath.hashString("backlot:" + d.key), 0.30)) {
				double xFt = lp.xFt();
				double yFt = lp.yFt();
				if (!viewFt.contains(xFt, yFt, ftPerPx * 18.0)) {
					continue;
				}
				if (CartoMath.unitDouble(CartoMath.mix64(lp.seed() ^ 5L)) > 0.52) {
					continue;
				}
				if (encWall != null && !CartoGeometry.pointInPolygon(xFt, yFt, encWall)) {
					continue;
				}
				boolean wallBlocked = false;
				for (double[][] cw : closedWallPolysFt) {
					if (cw != encWall && CartoGeometry.pointInPolygon(xFt, yFt, cw)) {
						wallBlocked = true;
						break;
					}
				}
				if (!wallBlocked) {
					for (WallInput w : fabricWalls) {
						if (CartoGeometry.distanceToPolyline(xFt, yFt, w.curveFt(), w.closed()) < 28.0) {
							wallBlocked = true;
							break;
						}
					}
				}
				if (wallBlocked) {
					continue;
				}
				if (drawnSea != null && drawnSea.isSea(xFt, yFt)) {
					continue;
				}
				boolean blocked = false;
				for (StreetInput st : fabricStreets) {
					if (CartoGeometry.distanceToPolyline(xFt, yFt, st.curveFt(), false) < st.halfWidthFt() + 18.0) {
						blocked = true;
						break;
					}
				}
				if (blocked) {
					continue;
				}
				for (double[][] bp : blockedPolysFt) {
					if (CartoGeometry.pointInPolygon(xFt, yFt, bp)
							|| CartoGeometry.distanceToPolyline(xFt, yFt, bp, true) < 16.0) {
						blocked = true;
						break;
					}
				}
				if (blocked) {
					continue;
				}
				for (double[][] bp : hardBuildingPolysFt) {
					if (CartoGeometry.pointInPolygon(xFt, yFt, bp)
							|| CartoGeometry.distanceToPolyline(xFt, yFt, bp, true) < 18.0) {
						blocked = true;
						break;
					}
				}
				if (blocked) {
					continue;
				}
				for (RiverInput rv : wideRivers) {
					if (CartoGeometry.distanceToPolyline(xFt, yFt, rv.curveFt(), false) < rv.halfWidthFt() + 26.0) {
						blocked = true;
						break;
					}
				}
				if (blocked) {
					continue;
				}
				for (double[][] lk : lakePolysFt) {
					if (CartoGeometry.pointInPolygon(xFt, yFt, lk)) {
						blocked = true;
						break;
					}
				}
				if (blocked) {
					continue;
				}
				long gx = (long) Math.floor(xFt / hCell);
				long gy = (long) Math.floor(yFt / hCell);
				for (long ix = gx - 1; ix <= gx + 1 && !blocked; ix++) {
					for (long iy = gy - 1; iy <= gy + 1 && !blocked; iy++) {
						List<GeneratedHouse> near = hGrid.get((ix << 32) ^ (iy & 0xffffffffL));
						if (near == null) {
							continue;
						}
						for (GeneratedHouse h : near) {
							double hRad = Math.max(h.widthFt(), h.depthFt()) * 0.5;
							if (StrictMath.hypot(xFt - h.cxFt(), yFt - h.cyFt()) < hRad + 11.0) {
								blocked = true;
								break;
							}
						}
					}
				}
				if (blocked) {
					continue;
				}
				double sx = xf.toScreenX(xFt);
				double sy = xf.toScreenY(yFt);
				double gwFt = 22.0 + 16.0 * CartoMath.unitDouble(CartoMath.mix64(lp.seed() ^ 11L));
				double gdFt = 18.0 + 14.0 * CartoMath.unitDouble(CartoMath.mix64(lp.seed() ^ 13L));
				double gw = clamp(gwFt / ftPerPx, 3.2, 26.0);
				double gd = clamp(gdFt / ftPerPx, 2.8, 22.0);
				double rot = (CartoMath.unitDouble(CartoMath.mix64(lp.seed() ^ 17L)) - 0.5) * 40.0;
				int lawnCol = (lp.seed() & 1L) == 0L ? CartoStyle.COURTYARD_LAWN : CartoStyle.GARDEN_LAWN;
				PathData plot = PathData.roundedRect(-gw * 0.5, -gd * 0.5, gw, gd, Math.min(gw, gd) * 0.38)
						.transformed(sx, sy, 1.0, rot);
				gardenPrims.add(new Fill(plot, lawnCol, 0.62, false));
				gardenPrims.add(new Stroke(plot, CartoStyle.FARM_FURROW, 0.26, 0.55));
				if (CartoMath.unitDouble(CartoMath.mix64(lp.seed() ^ 23L)) < 0.62) {
					treeStamps.add(new Stamp("crown-small", sx, sy, treeScale, 0.0));
				}
			}
		}
		if (!gardenPrims.isEmpty() || !treeStamps.isEmpty()) {
			treeStamps.sort(Comparator.comparingDouble(Stamp::y));
			gardenPrims.addAll(treeStamps);
			dl.group("settlement-gardens", "FABRIC", 5, "Backlot gardens", gardenPrims);
		}
	}

	private static void renderGeneratedHouseFabric(
		DrawingList.Builder dl, List<GeneratedHouse> generatedHouses, CanvasTransform xf, double ftPerPx,
		ExtentFt viewFt) {
		PathData.Builder shadows = PathData.builder();
		Map<Integer, PathData.Builder> litRoofsByColor = new LinkedHashMap<>();
		Map<Integer, PathData.Builder> shadedRoofsByColor = new LinkedHashMap<>();
		PathData.Builder flatOuter = PathData.builder();
		PathData.Builder flatInner = PathData.builder();
		PathData.Builder courtStone = PathData.builder();
		PathData.Builder courtLawn = PathData.builder();
		PathData.Builder outlines = PathData.builder();
		PathData.Builder ridges = PathData.builder();
		PathData.Builder ribs = PathData.builder();
		double houseShPx = clamp(8.0 / ftPerPx, 1.1, 3.8);

		for (GeneratedHouse h : generatedHouses) {
			if (!viewFt.contains(h.cxFt(), h.cyFt(), ftPerPx * 24.0)) {
				continue;
			}
			double sx = xf.toScreenX(h.cxFt());
			double sy = xf.toScreenY(h.cyFt());
			double sw = Math.max(2.6, h.widthFt() / ftPerPx);
			double sd = Math.max(2.2, h.depthFt() / ftPerPx);
			double rot = h.rotCwDeg();
			HouseShape shape = h.shape() != null ? h.shape() : HouseShape.RECT;

			if (shape == HouseShape.FLAT_TERRACE) {
				PathData outer = PathData.rect(-sw * 0.5, -sd * 0.5, sw, sd).transformed(sx, sy, 1.0, rot);
				shadows.append(PathData.rect(-sw * 0.5, -sd * 0.5, sw, sd).transformed(sx + houseShPx,
						sy + houseShPx * 1.25, 1.0, rot));
				flatOuter.append(outer);
				outlines.append(outer);
				if (Math.min(sw, sd) >= 5.5) {
					PathData inner = PathData.rect(-sw * 0.34, -sd * 0.34, sw * 0.68, sd * 0.68).transformed(sx, sy,
							1.0, rot);
					flatInner.append(inner);
					ridges.append(inner);
				}
				continue;
			}

			if (shape == HouseShape.COURTYARD && Math.min(sw, sd) >= 7.0) {
				PathData outer = PathData.rect(-sw * 0.5, -sd * 0.5, sw, sd).transformed(sx, sy, 1.0, rot);
				shadows.append(PathData.rect(-sw * 0.5, -sd * 0.5, sw, sd).transformed(sx + houseShPx,
						sy + houseShPx * 1.25, 1.0, rot));
				appendSplitPitchedRect(sx, sy, 0.0, 0.0, sw, sd, rot, h.roofRgb(), litRoofsByColor, shadedRoofsByColor,
						ridges, ribs);
				outlines.append(outer);
				double cw = sw * 0.44;
				double cd = sd * 0.44;
				PathData court = PathData.rect(-cw * 0.5, -cd * 0.5, cw, cd).transformed(sx, sy, 1.0, rot);
				if ((h.shapeSeed() & 1L) == 0L) {
					courtLawn.append(court);
				} else {
					courtStone.append(court);
				}
				outlines.append(court);
				continue;
			}

			if (shape == HouseShape.L_WING && Math.min(sw, sd) >= 5.5) {
				double flipX = (h.shapeSeed() & 1L) == 0L ? 1.0 : -1.0;
				double hw = sw * 0.5;
				double hd = sd * 0.5;
				double mainD = sd * 0.52;
				double wingW = sw * 0.48;
				double ySplit = -hd + mainD;
				double xSplit = flipX > 0.0 ? (hw - wingW) : (-hw + wingW);
				// Single seamless 6-vertex L-silhouette for shadow & outline (no crossing inner seam!)
				double[][] lPoly = flipX > 0.0
						? new double[][] {{-hw, -hd}, {hw, -hd}, {hw, hd}, {xSplit, hd}, {xSplit, ySplit},
								{-hw, ySplit}}
						: new double[][] {{-hw, -hd}, {hw, -hd}, {hw, ySplit}, {xSplit, ySplit}, {xSplit, hd},
								{-hw, hd}};
				PathData lShape = PathData.polyline(lPoly, true);
				shadows.append(lShape.transformed(sx + houseShPx, sy + houseShPx * 1.25, 1.0, rot));
				outlines.append(lShape.transformed(sx, sy, 1.0, rot));
				double mLy = -hd + mainD * 0.5;
				double wLx = flipX > 0.0 ? (hw - wingW * 0.5) : (-hw + wingW * 0.5);
				double wLy = 0.5 * (ySplit + hd);
				double wingRemD = hd - ySplit;
				appendSplitPitchedRect(sx, sy, 0.0, mLy, sw, mainD, rot, h.roofRgb(), litRoofsByColor,
						shadedRoofsByColor, ridges, ribs);
				appendSplitPitchedRect(sx, sy, wLx, wLy, wingW, wingRemD, rot, h.roofRgb(), litRoofsByColor,
						shadedRoofsByColor, ridges, ribs);
				continue;
			}

			// Default pitched RECT townhouse
			shadows.append(PathData.rect(-sw * 0.5, -sd * 0.5, sw, sd).transformed(sx + houseShPx,
					sy + houseShPx * 1.25, 1.0, rot));
			appendSplitPitchedRect(sx, sy, 0.0, 0.0, sw, sd, rot, h.roofRgb(), litRoofsByColor, shadedRoofsByColor,
					ridges, ribs);
			outlines.append(PathData.rect(-sw * 0.5, -sd * 0.5, sw, sd).transformed(sx, sy, 1.0, rot));
		}

		List<Primitive> fabricPrims = new ArrayList<>();
		PathData shadowPath = shadows.build();
		if (!shadowPath.isEmpty()) {
			fabricPrims.add(new Fill(shadowPath, CartoStyle.SHADOW_WARM, 0.36, false));
		}
		for (Integer baseCol : litRoofsByColor.keySet()) {
			PathData lp = litRoofsByColor.get(baseCol).build();
			PathData sp = shadedRoofsByColor.get(baseCol).build();
			if (!lp.isEmpty()) {
				fabricPrims.add(new Fill(lp, CartoStyle.shadeRgb(baseCol, 0.14), 1.0, false));
			}
			if (!sp.isEmpty()) {
				fabricPrims.add(new Fill(sp, CartoStyle.shadeRgb(baseCol, -0.15), 1.0, false));
			}
		}
		PathData foPath = flatOuter.build();
		if (!foPath.isEmpty()) {
			fabricPrims.add(new Fill(foPath, CartoStyle.FLAT_ROOF_STONE, 1.0, false));
		}
		PathData fiPath = flatInner.build();
		if (!fiPath.isEmpty()) {
			fabricPrims.add(new Fill(fiPath, CartoStyle.shadeRgb(CartoStyle.FLAT_ROOF_STONE, -0.10), 1.0, false));
		}
		PathData csPath = courtStone.build();
		if (!csPath.isEmpty()) {
			fabricPrims.add(new Fill(csPath, CartoStyle.COURTYARD_STONE, 1.0, false));
		}
		PathData clPath = courtLawn.build();
		if (!clPath.isEmpty()) {
			fabricPrims.add(new Fill(clPath, CartoStyle.COURTYARD_LAWN, 1.0, false));
		}
		PathData ribPath = ribs.build();
		if (!ribPath.isEmpty()) {
			fabricPrims.add(new Stroke(ribPath, CartoSymbols.INK, 0.16, 0.45));
		}
		PathData outlinePath = outlines.build();
		if (!outlinePath.isEmpty()) {
			fabricPrims.add(new Stroke(outlinePath, CartoSymbols.INK, 0.90, clamp(3.5 / ftPerPx, 0.55, 1.15)));
		}
		PathData ridgePath = ridges.build();
		if (!ridgePath.isEmpty()) {
			fabricPrims.add(new Stroke(ridgePath, CartoSymbols.INK, 0.44, clamp(2.6 / ftPerPx, 0.42, 0.92)));
		}
		dl.group("settlement-fabric", "FABRIC", 4, "Town buildings", fabricPrims);
	}

	private static void appendSplitPitchedRect(
		double sx, double sy, double lx, double ly, double sw, double sd, double rot, int roofRgb,
		Map<Integer, PathData.Builder> litRoofsByColor, Map<Integer, PathData.Builder> shadedRoofsByColor,
		PathData.Builder ridges, PathData.Builder ribs) {
		double rad = CartoMath.degToRad(rot);
		double cos = StrictMath.cos(rad);
		double sin = StrictMath.sin(rad);
		PathData halfA;
		PathData halfB;
		double nDotSun;
		if (sw >= sd) {
			halfA = PathData.rect(lx - sw * 0.5, ly - sd * 0.5, sw, sd * 0.5).transformed(sx, sy, 1.0, rot);
			halfB = PathData.rect(lx - sw * 0.5, ly, sw, sd * 0.5).transformed(sx, sy, 1.0, rot);
			nDotSun = -sin + cos;
		} else {
			halfA = PathData.rect(lx - sw * 0.5, ly - sd * 0.5, sw * 0.5, sd).transformed(sx, sy, 1.0, rot);
			halfB = PathData.rect(lx, ly - sd * 0.5, sw * 0.5, sd).transformed(sx, sy, 1.0, rot);
			nDotSun = cos + sin;
		}
		PathData lit = nDotSun >= 0.0 ? halfA : halfB;
		PathData shaded = nDotSun >= 0.0 ? halfB : halfA;
		litRoofsByColor.computeIfAbsent(roofRgb, k -> PathData.builder()).append(lit);
		shadedRoofsByColor.computeIfAbsent(roofRgb, k -> PathData.builder()).append(shaded);
		if (Math.max(sw, sd) >= 4.5) {
			PathData ridge = sw >= sd ? PathData.builder().moveTo(lx - sw * 0.44, ly).lineTo(lx + sw * 0.44, ly).build()
					: PathData.builder().moveTo(lx, ly - sd * 0.44).lineTo(lx, ly + sd * 0.44).build();
			ridges.append(ridge.transformed(sx, sy, 1.0, rot));
		}
		// Zoom-adaptive roof shingle/tile rib hatching when zoomed in to quarter / street scale!
		if (Math.min(sw, sd) >= 12.0 && Math.max(sw, sd) >= 18.0) {
			int steps = Math.min(10, Math.max(3, (int) (Math.max(sw, sd) / 5.5)));
			PathData.Builder localRibs = PathData.builder();
			for (int i = 1; i < steps; i++) {
				double u = -0.5 + i / (double) steps;
				if (sw >= sd) {
					localRibs.moveTo(lx + sw * u, ly - sd * 0.48).lineTo(lx + sw * u, ly + sd * 0.48);
				} else {
					localRibs.moveTo(lx - sw * 0.48, ly + sd * u).lineTo(lx + sw * 0.48, ly + sd * u);
				}
			}
			ribs.append(localRibs.build().transformed(sx, sy, 1.0, rot));
		}
	}

	private static void drawPlazaFountain(List<Primitive> out, double sx, double sy, double r) {
		out.add(new Fill(PathData.circle(sx + 1.0, sy + 1.2, r), CartoStyle.SHADOW_WARM, 0.30, false));
		out.add(new Fill(PathData.circle(sx, sy, r), CartoStyle.WALL_FILL, 1.0, false));
		out.add(new Stroke(PathData.circle(sx, sy, r), CartoSymbols.INK, 0.90, 0.85));
		out.add(new Fill(PathData.circle(sx, sy, r * 0.72), CartoSymbols.SEA_BASE, 0.95, false));
		out.add(new Stroke(PathData.circle(sx, sy, r * 0.72), CartoSymbols.INK, 0.65, 0.55));
		out.add(new Fill(PathData.circle(sx, sy, Math.max(1.2, r * 0.28)), CartoStyle.COURTYARD_STONE, 1.0, false));
		out.add(new Stroke(PathData.circle(sx, sy, Math.max(1.2, r * 0.28)), CartoSymbols.INK, 0.72, 0.50));
		out.add(new Fill(PathData.circle(sx, sy, Math.max(0.7, r * 0.12)), CartoStyle.DOME_GOLD, 1.0, false));
	}

	private static void drawPlazaMonument(List<Primitive> out, double sx, double sy, double r) {
		double s = r * 1.6;
		out.add(new Fill(PathData.rect(sx - s * 0.5 + 1.4, sy - s * 0.5 + 1.8, s, s), CartoStyle.SHADOW_WARM, 0.32,
				false));
		out.add(new Fill(PathData.rect(sx - s * 0.5, sy - s * 0.5, s, s), CartoStyle.WALL_FILL, 1.0, false));
		out.add(new Stroke(PathData.rect(sx - s * 0.5, sy - s * 0.5, s, s), CartoSymbols.INK, 0.92, 0.85));
		double inner = s * 0.58;
		out.add(new Fill(PathData.rect(sx - inner * 0.5, sy - inner * 0.5, inner, inner),
				CartoStyle.shadeRgb(CartoStyle.WALL_FILL, 0.14), 1.0, false));
		out.add(new Stroke(PathData.rect(sx - inner * 0.5, sy - inner * 0.5, inner, inner), CartoSymbols.INK, 0.75,
				0.65));
		out.add(new Fill(PathData.circle(sx, sy, Math.max(1.4, r * 0.28)), CartoStyle.DOME_GOLD, 1.0, false));
		out.add(new Stroke(PathData.circle(sx, sy, Math.max(1.4, r * 0.28)), CartoSymbols.INK, 0.85, 0.55));
	}

	private static void addDockCargo(List<Primitive> out, String dockKey, double[][] sc) {
		double e01 = StrictMath.hypot(sc[1][0] - sc[0][0], sc[1][1] - sc[0][1]);
		double e12 = StrictMath.hypot(sc[2][0] - sc[1][0], sc[2][1] - sc[1][1]);
		if (Math.min(e01, e12) < 9.0) {
			return;
		}
		boolean along01 = e01 >= e12;
		double[] a = along01 ? sc[0] : sc[1];
		double[] b = along01 ? sc[1] : sc[2];
		double[] c = along01 ? sc[3] : sc[0];
		double len = Math.max(e01, e12);
		double wid = Math.min(e01, e12);
		double angDeg = CartoMath.radToDeg(StrictMath.atan2(b[1] - a[1], b[0] - a[0]));
		long kh = CartoMath.hashString("cargo:" + dockKey);
		int clusters = Math.min(8, Math.max(2, (int) (len / 52.0)));
		for (int i = 0; i < clusters; i++) {
			long seed = CartoMath.hashLongs(kh, i);
			double u = 0.08 + 0.84 * ((i + 0.35 + 0.3 * CartoMath.unitDouble(seed)) / clusters);
			double v = 0.24 + 0.52 * CartoMath.unitDouble(CartoMath.mix64(seed ^ 7L));
			double px = a[0] + (b[0] - a[0]) * u + (c[0] - a[0]) * v;
			double py = a[1] + (b[1] - a[1]) * u + (c[1] - a[1]) * v;
			double cw = clamp(wid * 0.24, 2.2, 6.2);
			double cd = clamp(wid * 0.18, 1.8, 4.8);
			out.add(new Fill(PathData.rect(-cw * 0.5, -cd * 0.5, cw, cd).transformed(px + 0.6, py + 0.7, 1.0, angDeg),
					CartoStyle.SHADOW_WARM, 0.28, false));
			out.add(new Fill(PathData.rect(-cw * 0.5, -cd * 0.5, cw, cd).transformed(px, py, 1.0, angDeg),
					CartoStyle.CARGO_CRATE, 0.95, false));
			out.add(new Stroke(PathData.rect(-cw * 0.5, -cd * 0.5, cw, cd).transformed(px, py, 1.0, angDeg),
					CartoSymbols.INK, 0.75, 0.50));
		}
	}

	private static void renderStandingBuilding(
		List<Primitive> out, ElementModel b, List<double[][]> polysFt, CanvasTransform xf, double ftPerPx) {
		String use = b.props.get("use") instanceof String s ? s.trim().toUpperCase(Locale.ROOT) : "OTHER";
		String roofRaw = b.props.get("roof") instanceof String s ? s.trim().toUpperCase(Locale.ROOT) : null;
		String roofStyle = b.props.get("roof_style") instanceof String s ? s.trim().toUpperCase(Locale.ROOT) : null;
		String planRaw = b.props.get("plan") instanceof String s ? s.trim().toUpperCase(Locale.ROOT) : null;
		int roofRgb = CartoStyle.roofColor(roofRaw != null ? roofRaw : CartoTemplates.defaultRoof(use));

		boolean monumental = "CATHEDRAL".equals(use) || "TEMPLE".equals(use) || "PALACE".equals(use)
				|| "COURT".equals(use) || "KEEP".equals(use) || "TOWER".equals(use) || "LIGHTHOUSE".equals(use)
				|| "THEATER".equals(use) || "ARENA".equals(use);
		double shOff = clamp((monumental ? 14.0 : 9.5) / ftPerPx, 1.6, 5.2);

		List<double[][]> scPolys = new ArrayList<>(polysFt.size());
		for (double[][] polyFt : polysFt) {
			scPolys.add(xf.toScreen(polyFt));
		}
		boolean singleRect = scPolys.size() == 1 && scPolys.get(0).length == 4;
		double aspectRatio = 1.0;
		if (singleRect) {
			double[][] p0 = scPolys.get(0);
			double e01 = StrictMath.hypot(p0[1][0] - p0[0][0], p0[1][1] - p0[0][1]);
			double e12 = StrictMath.hypot(p0[2][0] - p0[1][0], p0[2][1] - p0[1][1]);
			aspectRatio = Math.max(e01, e12) / Math.max(1e-3, Math.min(e01, e12));
		}
		String plan = CartoTemplates.effectiveRenderPlan(use, planRaw, roofStyle, singleRect, aspectRatio);

		// 1. Special full-body architectural renderers (self-shadowed organic/circular/polygonal silhouettes)
		if (singleRect) {
			double[][] sc0 = scPolys.get(0);
			if ("AMPHITHEATER".equals(plan)) {
				renderAmphitheater(out, sc0, roofRgb, shOff);
				return;
			}
			if ("ARENA".equals(plan)) {
				renderArena(out, sc0, shOff);
				return;
			}
			if ("ROTUNDA".equals(plan)) {
				int domeRgb = (roofRaw == null || "STONE".equals(roofRaw)) ? CartoStyle.DOME_COPPER : roofRgb;
				renderRotundaTemple(out, sc0, domeRgb, shOff);
				return;
			}
			if ("OCTAGON".equals(plan)) {
				int octRgb = (roofRaw == null) ? CartoStyle.DOME_GOLD : roofRgb;
				renderOctagonShrine(out, sc0, octRgb, shOff);
				return;
			}
			if ("ROUND_TOWER".equals(plan)) {
				renderRoundTower(out, sc0, roofRgb, "LIGHTHOUSE".equals(use), shOff);
				return;
			}
			if ("WINDMILL".equals(plan)) {
				renderWindmill(out, sc0, roofRgb, shOff);
				return;
			}
		}

		// 2. Paint all SE drop shadows beneath all wings first so multi-wing complexes unify cleanly
		for (double[][] sc : scPolys) {
			out.add(new Fill(PathData.polyline(offsetScreen(sc, shOff, shOff * 1.22), true), CartoStyle.SHADOW_WARM,
					monumental ? 0.42 : 0.36, false));
		}

		// 3. Special full-body renderer: COURTYARD quadrangle (COURT / PALACE / BARRACKS or explicit QUADRANGLE)
		if (singleRect && "QUADRANGLE".equals(plan)) {
			double[][] sc = scPolys.get(0);
			double e01 = StrictMath.hypot(sc[1][0] - sc[0][0], sc[1][1] - sc[0][1]);
			double e12 = StrictMath.hypot(sc[2][0] - sc[1][0], sc[2][1] - sc[1][1]);
			if (Math.min(e01, e12) >= 16.0) {
				renderCourtyardBuilding(out, sc, use, roofRgb);
				return;
			}
		}

		// 4. Special full-body renderer: BASTION_KEEP / CRENELLATED stone fortification (KEEP / GATEHOUSE)
		if ("BASTION_KEEP".equals(plan) || "CRENELLATED".equals(plan)
				|| (roofStyle == null && "GATEHOUSE".equals(use) && (roofRaw == null || "STONE".equals(roofRaw)))) {
			for (double[][] sc : scPolys) {
				renderCrenellatedWing(out, sc, roofRgb, "BASTION_KEEP".equals(plan) || "KEEP".equals(use));
			}
			return;
		}

		// 5. Standard pitched two-tone sunlit/shaded roof wings (for all halls, cathedrals, temples, houses, etc.)
		for (double[][] sc : scPolys) {
			if (sc.length == 4) {
				addTwoTonePitchedRoof(out, sc, roofRgb, monumental);
			} else {
				PathData p = PathData.polyline(sc, true);
				out.add(new Fill(p, roofRgb, 1.0, false));
				out.add(new Stroke(p, CartoSymbols.INK, 1.0, 1.1));
			}
		}

		// 6. Monumental / civic / sacred architectural crowns scaled cleanly to the real footprint!
		double[][] primary = scPolys.get(0);
		if (primary.length == 4) {
			double e01 = StrictMath.hypot(primary[1][0] - primary[0][0], primary[1][1] - primary[0][1]);
			double e12 = StrictMath.hypot(primary[2][0] - primary[1][0], primary[2][1] - primary[1][1]);
			double minDim = Math.min(e01, e12);
			double maxDim = Math.max(e01, e12);
			double cx = 0.25 * (primary[0][0] + primary[1][0] + primary[2][0] + primary[3][0]);
			double cy = 0.25 * (primary[0][1] + primary[1][1] + primary[2][1] + primary[3][1]);

			if ("TEMPLE".equals(use) || "DOMED".equals(roofStyle)) {
				int domeRgb = (roofRaw == null || "STONE".equals(roofRaw)) ? CartoStyle.DOME_COPPER : roofRgb;
				double domeR = clamp(minDim * 0.44, 4.2, 42.0);
				addRibbedDome(out, cx, cy, domeR, domeRgb, CartoStyle.DOME_GOLD);
				if (maxDim > minDim * 1.18 && minDim >= 10.0) {
					addClassicalPortico(out, primary, e01 >= e12);
				}
			} else if ("CATHEDRAL".equals(use) || "CHURCH".equals(use) || "CHAPEL".equals(use)) {
				if (scPolys.size() >= 2 || "CATHEDRAL".equals(use)) {
					// Semicircular apse lobe at east end of nave + ribbed crossing dome + buttresses
					addApseLobe(out, primary, e01 >= e12, roofRgb);
					double[][] crossWing = scPolys.size() >= 2 ? scPolys.get(1) : primary;
					double ccx = 0.25 * (crossWing[0][0] + crossWing[1][0] + crossWing[2][0] + crossWing[3][0]);
					double ccy = 0.25 * (crossWing[0][1] + crossWing[1][1] + crossWing[2][1] + crossWing[3][1]);
					double cupR = clamp(minDim * 0.38, 3.6, 16.0);
					addRibbedDome(out, ccx, ccy, cupR, CartoStyle.shadeRgb(roofRgb, 0.06), CartoStyle.DOME_GOLD);
					if (maxDim >= 24.0) {
						addButtressTicks(out, primary, e01 >= e12);
					}
				} else if (maxDim >= 12.0) {
					addEndBellTower(out, primary, e01 >= e12, roofRgb);
				}
			} else if ("COURT".equals(use) || "PALACE".equals(use) || "GUILDHALL".equals(use)
					|| "MARKET_HALL".equals(use)) {
				double cupR = clamp(minDim * 0.26, 2.8, 12.0);
				addRibbedDome(out, cx, cy, cupR, CartoStyle.shadeRgb(roofRgb, 0.08), CartoStyle.DOME_GOLD);
				if (minDim >= 10.0) {
					addClassicalPortico(out, primary, e01 >= e12);
				}
			}
		}
	}

	private static void addTwoTonePitchedRoof(List<Primitive> out, double[][] sc, int roofRgb) {
		addTwoTonePitchedRoof(out, sc, roofRgb, false);
	}

	private static void addTwoTonePitchedRoof(List<Primitive> out, double[][] sc, int roofRgb, boolean monumental) {
		double e01 = StrictMath.hypot(sc[1][0] - sc[0][0], sc[1][1] - sc[0][1]);
		double e12 = StrictMath.hypot(sc[2][0] - sc[1][0], sc[2][1] - sc[1][1]);
		double[] m0;
		double[] m1;
		double[][] slopeA;
		double[][] slopeB;
		if (e01 >= e12) {
			m0 = new double[] {0.5 * (sc[0][0] + sc[3][0]), 0.5 * (sc[0][1] + sc[3][1])};
			m1 = new double[] {0.5 * (sc[1][0] + sc[2][0]), 0.5 * (sc[1][1] + sc[2][1])};
			slopeA = new double[][] {sc[0], sc[1], m1, m0};
			slopeB = new double[][] {m0, m1, sc[2], sc[3]};
		} else {
			m0 = new double[] {0.5 * (sc[0][0] + sc[1][0]), 0.5 * (sc[0][1] + sc[1][1])};
			m1 = new double[] {0.5 * (sc[3][0] + sc[2][0]), 0.5 * (sc[3][1] + sc[2][1])};
			slopeA = new double[][] {sc[0], m0, m1, sc[3]};
			slopeB = new double[][] {m0, sc[1], sc[2], m1};
		}
		// Pick sunlit NW slope vs shaded SE slope by comparing centroid offset against sun direction (-1, -1)
		double[] cA = CartoGeometry.polygonCentroid(slopeA);
		double[] cB = CartoGeometry.polygonCentroid(slopeB);
		boolean aSunlit = (cA[0] + cA[1]) <= (cB[0] + cB[1]);
		int colLit = CartoStyle.shadeRgb(roofRgb, 0.14);
		int colShade = CartoStyle.shadeRgb(roofRgb, -0.15);
		out.add(new Fill(PathData.polyline(aSunlit ? slopeA : slopeB, true), colLit, 1.0, false));
		out.add(new Fill(PathData.polyline(aSunlit ? slopeB : slopeA, true), colShade, 1.0, false));

		// Crisp hip-end triangles when building is substantial
		double minDim = Math.min(e01, e12);
		double maxDim = Math.max(e01, e12);
		if (maxDim >= 10.0) {
			double insetFrac = clamp((minDim * 0.22) / maxDim, 0.06, 0.18);
			double r0x = m0[0] + (m1[0] - m0[0]) * insetFrac;
			double r0y = m0[1] + (m1[1] - m0[1]) * insetFrac;
			double r1x = m1[0] - (m1[0] - m0[0]) * insetFrac;
			double r1y = m1[1] - (m1[1] - m0[1]) * insetFrac;
			PathData.Builder lines = PathData.builder().moveTo(r0x, r0y).lineTo(r1x, r1y);
			if (minDim >= 12.0) {
				if (e01 >= e12) {
					lines.moveTo(sc[0][0], sc[0][1]).lineTo(r0x, r0y).moveTo(sc[3][0], sc[3][1]).lineTo(r0x, r0y);
					lines.moveTo(sc[1][0], sc[1][1]).lineTo(r1x, r1y).moveTo(sc[2][0], sc[2][1]).lineTo(r1x, r1y);
				} else {
					lines.moveTo(sc[0][0], sc[0][1]).lineTo(r0x, r0y).moveTo(sc[1][0], sc[1][1]).lineTo(r0x, r0y);
					lines.moveTo(sc[3][0], sc[3][1]).lineTo(r1x, r1y).moveTo(sc[2][0], sc[2][1]).lineTo(r1x, r1y);
				}
			}
			out.add(new Stroke(lines.build(), CartoSymbols.INK, 0.52, clamp(minDim * 0.032, 0.65, 1.25)));
			if (monumental && minDim >= 14.0) {
				out.add(new Stroke(PathData.builder().moveTo(r0x, r0y).lineTo(r1x, r1y).build(), CartoStyle.DOME_GOLD,
						0.62, clamp(minDim * 0.036, 0.75, 1.4)));
			}
		}
		// Subtle roof-slate/tile rib hatching on large roofs (visible at manor, quarter & street-level zoom)
		if (minDim >= 13.0 && maxDim >= 20.0) {
			PathData.Builder ribs = PathData.builder();
			int steps = Math.min(20, Math.max(4, (int) (maxDim / 6.0)));
			for (int i = 1; i < steps; i++) {
				double u = i / (double) steps;
				if (e01 >= e12) {
					double ax = sc[0][0] + (sc[1][0] - sc[0][0]) * u;
					double ay = sc[0][1] + (sc[1][1] - sc[0][1]) * u;
					double bx = sc[3][0] + (sc[2][0] - sc[3][0]) * u;
					double by = sc[3][1] + (sc[2][1] - sc[3][1]) * u;
					ribs.moveTo(ax, ay).lineTo(bx, by);
				} else {
					double ax = sc[0][0] + (sc[3][0] - sc[0][0]) * u;
					double ay = sc[0][1] + (sc[3][1] - sc[0][1]) * u;
					double bx = sc[1][0] + (sc[2][0] - sc[1][0]) * u;
					double by = sc[1][1] + (sc[2][1] - sc[1][1]) * u;
					ribs.moveTo(ax, ay).lineTo(bx, by);
				}
			}
			out.add(new Stroke(ribs.build(), CartoSymbols.INK, 0.17, 0.50));
		}
		out.add(new Stroke(PathData.polyline(sc, true), CartoSymbols.INK, 1.0, 1.15));
		// Zoom-adaptive projecting gable dormers on long pitched roofs at street/quarter zoom
		if (minDim >= 18.0 && maxDim >= 44.0) {
			double[] eA1 = e01 >= e12 ? sc[0] : sc[1];
			double[] eB1 = e01 >= e12 ? sc[1] : sc[2];
			double[] eA2 = e01 >= e12 ? sc[3] : sc[0];
			double[] eB2 = e01 >= e12 ? sc[2] : sc[3];
			double ux = (eB1[0] - eA1[0]) / maxDim;
			double uy = (eB1[1] - eA1[1]) / maxDim;
			double nx = (eA1[0] - eA2[0]) / minDim;
			double ny = (eA1[1] - eA2[1]) / minDim;
			int dormers = Math.min(4, Math.max(2, (int) (maxDim / 24.0)));
			double dw = clamp(maxDim * 0.08, 3.2, 6.2);
			double dd = clamp(minDim * 0.14, 2.4, 4.8);
			for (int i = 1; i <= dormers; i++) {
				double u = (i - 0.5) / dormers;
				if (u < 0.18 || u > 0.82) {
					continue;
				}
				for (int side : new int[] {1, -1}) {
					double[] sa = side > 0 ? eA1 : eA2;
					double[] sb = side > 0 ? eB1 : eB2;
					double mx = sa[0] + (sb[0] - sa[0]) * u;
					double my = sa[1] + (sb[1] - sa[1]) * u;
					double ox = side * nx;
					double oy = side * ny;
					double[][] dq = {{mx - ux * dw * 0.5 - ox * dd * 0.6, my - uy * dw * 0.5 - oy * dd * 0.6},
							{mx + ux * dw * 0.5 - ox * dd * 0.6, my + uy * dw * 0.5 - oy * dd * 0.6},
							{mx + ux * dw * 0.5 + ox * dd * 0.4, my + uy * dw * 0.5 + oy * dd * 0.4},
							{mx - ux * dw * 0.5 + ox * dd * 0.4, my - uy * dw * 0.5 + oy * dd * 0.4}};
					out.add(new Fill(PathData.polyline(dq, true), side > 0 ? colLit : colShade, 1.0, false));
					out.add(new Stroke(PathData.polyline(dq, true), CartoSymbols.INK, 0.82, 0.65));
				}
			}
		}
	}

	private static void renderCourtyardBuilding(List<Primitive> out, double[][] sc, String use, int roofRgb) {
		double cx = 0.25 * (sc[0][0] + sc[1][0] + sc[2][0] + sc[3][0]);
		double cy = 0.25 * (sc[0][1] + sc[1][1] + sc[2][1] + sc[3][1]);
		double[][] inner = new double[4][2];
		for (int i = 0; i < 4; i++) {
			inner[i][0] = cx + (sc[i][0] - cx) * 0.48;
			inner[i][1] = cy + (sc[i][1] - cy) * 0.48;
		}
		// Render four mitered wing roofs around the central courtyard
		for (int i = 0; i < 4; i++) {
			int j = (i + 1) % 4;
			double[][] wing = {sc[i], sc[j], inner[j], inner[i]};
			addTwoTonePitchedRoof(out, wing, roofRgb);
		}
		// Recessed central courtyard (stone for COURT, lawn for PALACE) + inner NW shadow
		int courtCol = "PALACE".equals(use) ? CartoStyle.COURTYARD_LAWN : CartoStyle.COURTYARD_STONE;
		out.add(new Fill(PathData.polyline(inner, true), courtCol, 1.0, false));
		double[] innerN = {inner[0][0], inner[0][1]};
		double[] innerE = {inner[1][0], inner[1][1]};
		double[] innerW = {inner[3][0], inner[3][1]};
		double sh = 2.2;
		out.add(new Stroke(PathData.builder().moveTo(innerW[0] + sh * 0.4, innerW[1])
				.lineTo(innerN[0] + sh * 0.4, innerN[1] + sh * 0.4).lineTo(innerE[0], innerE[1] + sh * 0.4).build(),
				CartoStyle.SHADOW_WARM, 0.26, 2.2));
		out.add(new Stroke(PathData.polyline(inner, true), CartoSymbols.INK, 0.90, 0.95));
		// Central fountain (COURT) or garden ornament (PALACE)
		double e01 = StrictMath.hypot(sc[1][0] - sc[0][0], sc[1][1] - sc[0][1]);
		double e12 = StrictMath.hypot(sc[2][0] - sc[1][0], sc[2][1] - sc[1][1]);
		double ornamentR = clamp(Math.min(e01, e12) * 0.08, 1.8, 5.5);
		out.add(new Fill(PathData.circle(cx, cy, ornamentR), "PALACE".equals(use) ? 0x3E6B38 : CartoSymbols.SEA_BASE,
				0.85, false));
		out.add(new Stroke(PathData.circle(cx, cy, ornamentR), CartoSymbols.INK, 0.75, 0.65));
		// Grand portico on front facade + small gold-capped cupola on main wing
		addClassicalPortico(out, sc, e01 >= e12);
		double mx = 0.5 * (0.5 * (sc[0][0] + sc[1][0]) + 0.5 * (inner[0][0] + inner[1][0]));
		double my = 0.5 * (0.5 * (sc[0][1] + sc[1][1]) + 0.5 * (inner[0][1] + inner[1][1]));
		addRibbedDome(out, mx, my, clamp(Math.min(e01, e12) * 0.14, 2.6, 7.5), CartoStyle.shadeRgb(roofRgb, 0.08),
				CartoStyle.DOME_GOLD);
	}

	private static void renderCrenellatedWing(List<Primitive> out, double[][] sc, int roofRgb, boolean cornerTurrets) {
		double cx = 0.25 * (sc[0][0] + sc[1][0] + sc[2][0] + sc[3][0]);
		double cy = 0.25 * (sc[0][1] + sc[1][1] + sc[2][1] + sc[3][1]);
		double e01 = StrictMath.hypot(sc[1][0] - sc[0][0], sc[1][1] - sc[0][1]);
		double e12 = StrictMath.hypot(sc[2][0] - sc[1][0], sc[2][1] - sc[1][1]);
		double minDim = Math.min(e01, e12);

		PathData outer = PathData.polyline(sc, true);
		out.add(new Fill(outer, CartoStyle.shadeRgb(roofRgb, 0.14), 1.0, false));
		out.add(new Stroke(outer, CartoSymbols.INK, 1.0, 1.25));
		if (minDim >= 8.0) {
			double[][] deck = new double[4][2];
			double inset = cornerTurrets && minDim >= 18.0 ? 0.66 : 0.68;
			for (int i = 0; i < 4; i++) {
				deck[i][0] = cx + (sc[i][0] - cx) * inset;
				deck[i][1] = cy + (sc[i][1] - cy) * inset;
			}
			PathData deckPath = PathData.polyline(deck, true);
			int deckCol = cornerTurrets && minDim >= 18.0 ? CartoStyle.COURTYARD_STONE
					: CartoStyle.shadeRgb(roofRgb, -0.10);
			out.add(new Fill(deckPath, deckCol, 1.0, false));
			if (cornerTurrets && minDim >= 18.0) {
				// Cast inner NW parapet shadow across bailey courtyard + pitched slate lean-to barracks roofs
				out.add(new Stroke(PathData.builder().moveTo(deck[3][0] + 1.4, deck[3][1])
						.lineTo(deck[0][0] + 1.4, deck[0][1] + 1.4).lineTo(deck[1][0], deck[1][1] + 1.4).build(),
						CartoStyle.SHADOW_WARM, 0.28, 2.6));
				double[][] leanTo = {
						{deck[3][0] + (deck[2][0] - deck[3][0]) * 0.14, deck[3][1] + (deck[2][1] - deck[3][1]) * 0.14},
						{deck[3][0] + (deck[2][0] - deck[3][0]) * 0.86, deck[3][1] + (deck[2][1] - deck[3][1]) * 0.86},
						{deck[3][0] + (deck[2][0] - deck[3][0]) * 0.86 + (deck[0][0] - deck[3][0]) * 0.22,
								deck[3][1] + (deck[2][1] - deck[3][1]) * 0.86 + (deck[0][1] - deck[3][1]) * 0.22},
						{deck[3][0] + (deck[2][0] - deck[3][0]) * 0.14 + (deck[0][0] - deck[3][0]) * 0.22,
								deck[3][1] + (deck[2][1] - deck[3][1]) * 0.14 + (deck[0][1] - deck[3][1]) * 0.22}};
				out.add(new Fill(PathData.polyline(leanTo, true), CartoStyle.roofColor("SLATE"), 0.94, false));
				out.add(new Stroke(PathData.polyline(leanTo, true), CartoSymbols.INK, 0.78, 0.65));
			}
			out.add(new Stroke(deckPath, CartoSymbols.INK, 0.78, 0.85));
		}
		if (cornerTurrets && minDim >= 12.0) {
			double tr = clamp(minDim * 0.22, 3.0, 11.0);
			for (int i = 0; i < sc.length; i++) {
				double[] c = sc[i];
				boolean master = (i == 0); // NW master keep drum slightly larger with collared slate roof rim
				double r = master ? tr * 1.18 : tr;
				out.add(new Fill(PathData.circle(c[0] + 1.2, c[1] + 1.5, r), CartoStyle.SHADOW_WARM, 0.36, false));
				if (master) {
					out.add(new Fill(PathData.circle(c[0], c[1], r), CartoStyle.roofColor("SLATE"), 1.0, false));
					out.add(new Stroke(PathData.circle(c[0], c[1], r), CartoSymbols.INK, 0.96, 1.0));
					out.add(new Fill(PathData.circle(c[0], c[1], r * 0.70), CartoStyle.shadeRgb(roofRgb, 0.18), 1.0,
							false));
					out.add(new Stroke(PathData.circle(c[0], c[1], r * 0.70), CartoSymbols.INK, 0.80, 0.75));
				} else {
					out.add(new Fill(PathData.circle(c[0], c[1], r), CartoStyle.shadeRgb(roofRgb, 0.16), 1.0, false));
					out.add(new Stroke(PathData.circle(c[0], c[1], r), CartoSymbols.INK, 0.96, 0.95));
					out.add(new Fill(PathData.circle(c[0], c[1], r * 0.62), CartoStyle.shadeRgb(roofRgb, -0.04), 1.0,
							false));
					out.add(new Stroke(PathData.circle(c[0], c[1], r * 0.62), CartoSymbols.INK, 0.55, 0.55));
				}
			}
		} else if (!cornerTurrets && minDim >= 7.0) {
			double capR = clamp(minDim * 0.24, 1.8, 5.5);
			out.add(new Fill(PathData.circle(cx, cy, capR), CartoStyle.shadeRgb(roofRgb, 0.18), 1.0, false));
			out.add(new Stroke(PathData.circle(cx, cy, capR), CartoSymbols.INK, 0.75, 0.70));
		}
	}

	private static void renderRotundaTemple(List<Primitive> out, double[][] sc, int domeRgb, double shOff) {
		double cx = 0.25 * (sc[0][0] + sc[1][0] + sc[2][0] + sc[3][0]);
		double cy = 0.25 * (sc[0][1] + sc[1][1] + sc[2][1] + sc[3][1]);
		double e01 = StrictMath.hypot(sc[1][0] - sc[0][0], sc[1][1] - sc[0][1]);
		double e12 = StrictMath.hypot(sc[2][0] - sc[1][0], sc[2][1] - sc[1][1]);
		double ang = StrictMath.atan2(sc[1][1] - sc[0][1], sc[1][0] - sc[0][0]);
		double rPlinth = Math.max(6.5, Math.min(e01, e12) * 0.49);

		// Rectangular stepped marble entry portico projecting toward front facade (+90 deg)
		double px = cx + StrictMath.cos(ang + StrictMath.PI * 0.5) * (rPlinth * 0.92);
		double py = cy + StrictMath.sin(ang + StrictMath.PI * 0.5) * (rPlinth * 0.92);
		double[][] steps = rotatedQuadScreen(px, py, rPlinth * 0.88, Math.max(3.2, rPlinth * 0.34), ang);
		out.add(new Fill(PathData.polyline(offsetScreen(steps, shOff * 0.8, shOff), true), CartoStyle.SHADOW_WARM, 0.32,
				false));
		out.add(new Fill(PathData.polyline(steps, true), CartoStyle.WALL_FILL, 1.0, false));
		out.add(new Stroke(PathData.polyline(steps, true), CartoSymbols.INK, 0.90, 0.85));

		// Circular stepped stone plinth & colonnade ring
		out.add(new Fill(PathData.circle(cx + shOff, cy + shOff * 1.2, rPlinth), CartoStyle.SHADOW_WARM, 0.40, false));
		out.add(new Fill(PathData.circle(cx, cy, rPlinth), CartoStyle.WALL_FILL, 1.0, false));
		out.add(new Stroke(PathData.circle(cx, cy, rPlinth), CartoSymbols.INK, 0.95, 1.05));
		if (rPlinth >= 9.0) {
			int cols = rPlinth >= 16.0 ? 12 : 8;
			double colR = rPlinth * 0.89;
			for (int i = 0; i < cols; i++) {
				double a = ang + (2.0 * StrictMath.PI * i) / cols;
				out.add(new Fill(PathData.circle(cx + StrictMath.cos(a) * colR, cy + StrictMath.sin(a) * colR,
						clamp(rPlinth * 0.055, 0.75, 1.6)), CartoSymbols.INK, 0.75, false));
			}
		}
		// Ribbed circular dome with gleaming golden finial
		addRibbedDome(out, cx, cy, rPlinth * 0.78, domeRgb, CartoStyle.DOME_GOLD);
	}

	private static void renderOctagonShrine(List<Primitive> out, double[][] sc, int roofRgb, double shOff) {
		double cx = 0.25 * (sc[0][0] + sc[1][0] + sc[2][0] + sc[3][0]);
		double cy = 0.25 * (sc[0][1] + sc[1][1] + sc[2][1] + sc[3][1]);
		double e01 = StrictMath.hypot(sc[1][0] - sc[0][0], sc[1][1] - sc[0][1]);
		double e12 = StrictMath.hypot(sc[2][0] - sc[1][0], sc[2][1] - sc[1][1]);
		double ang = StrictMath.atan2(sc[1][1] - sc[0][1], sc[1][0] - sc[0][0]);
		double r = Math.max(5.5, Math.min(e01, e12) * 0.48);

		double[][] oct = new double[8][2];
		for (int i = 0; i < 8; i++) {
			double a = ang + StrictMath.PI / 8.0 + (2.0 * StrictMath.PI * i) / 8.0;
			oct[i][0] = cx + StrictMath.cos(a) * r;
			oct[i][1] = cy + StrictMath.sin(a) * r;
		}
		out.add(new Fill(PathData.polyline(offsetScreen(oct, shOff, shOff * 1.2), true), CartoStyle.SHADOW_WARM, 0.36,
				false));
		// 8 faceted triangular roof planes shaded cleanly by NW sun direction (-1, -1)
		for (int i = 0; i < 8; i++) {
			int j = (i + 1) % 8;
			double[][] tri = {{cx, cy}, oct[i], oct[j]};
			double[] tc = CartoGeometry.polygonCentroid(tri);
			double dot = -((tc[0] - cx) + (tc[1] - cy)) / Math.max(1e-3, r);
			int col = CartoStyle.shadeRgb(roofRgb, clamp(dot * 0.22, -0.20, 0.20));
			out.add(new Fill(PathData.polyline(tri, true), col, 1.0, false));
		}
		PathData.Builder ribs = PathData.builder();
		for (int i = 0; i < 8; i++) {
			ribs.moveTo(cx, cy).lineTo(oct[i][0], oct[i][1]);
		}
		out.add(new Stroke(ribs.build(), CartoSymbols.INK, 0.55, 0.65));
		out.add(new Stroke(PathData.polyline(oct, true), CartoSymbols.INK, 0.98, 1.05));
		double finR = clamp(r * 0.22, 1.4, 4.0);
		out.add(new Fill(PathData.circle(cx, cy, finR), CartoStyle.DOME_GOLD, 1.0, false));
		out.add(new Stroke(PathData.circle(cx, cy, finR), CartoSymbols.INK, 0.88, 0.65));
	}

	private static void renderRoundTower(
		List<Primitive> out, double[][] sc, int roofRgb, boolean isLighthouse, double shOff) {
		double cx = 0.25 * (sc[0][0] + sc[1][0] + sc[2][0] + sc[3][0]);
		double cy = 0.25 * (sc[0][1] + sc[1][1] + sc[2][1] + sc[3][1]);
		double e01 = StrictMath.hypot(sc[1][0] - sc[0][0], sc[1][1] - sc[0][1]);
		double e12 = StrictMath.hypot(sc[2][0] - sc[1][0], sc[2][1] - sc[1][1]);
		double r = Math.max(4.5, Math.min(e01, e12) * 0.48);

		out.add(new Fill(PathData.circle(cx + shOff * 1.1, cy + shOff * 1.3, r), CartoStyle.SHADOW_WARM, 0.40, false));
		out.add(new Fill(PathData.circle(cx, cy, r), CartoStyle.WALL_FILL, 1.0, false));
		out.add(new Stroke(PathData.circle(cx, cy, r), CartoSymbols.INK, 0.98, 1.05));
		if (isLighthouse) {
			// Concentric masonry tower drum + glowing golden-amber lantern gallery
			out.add(new Fill(PathData.circle(cx, cy, r * 0.72), CartoStyle.shadeRgb(CartoStyle.WALL_FILL, 0.14), 1.0,
					false));
			out.add(new Stroke(PathData.circle(cx, cy, r * 0.72), CartoSymbols.INK, 0.75, 0.70));
			out.add(new Fill(PathData.circle(cx, cy, r * 0.46), 0xE8B43C, 1.0, false));
			out.add(new Fill(PathData.circle(cx, cy, r * 0.24), 0xFFF2B8, 1.0, false));
			out.add(new Stroke(PathData.circle(cx, cy, r * 0.46), CartoSymbols.INK, 0.85, 0.65));
		} else {
			// Conical radially-ribbed slate/stone roof tower
			int capRgb = roofRgb == CartoStyle.roofColor("STONE") ? CartoStyle.roofColor("SLATE") : roofRgb;
			addRibbedDome(out, cx, cy, r * 0.82, capRgb, CartoStyle.DOME_GOLD);
		}
	}

	private static void renderWindmill(List<Primitive> out, double[][] sc, int roofRgb, double shOff) {
		double cx = 0.25 * (sc[0][0] + sc[1][0] + sc[2][0] + sc[3][0]);
		double cy = 0.25 * (sc[0][1] + sc[1][1] + sc[2][1] + sc[3][1]);
		double e01 = StrictMath.hypot(sc[1][0] - sc[0][0], sc[1][1] - sc[0][1]);
		double e12 = StrictMath.hypot(sc[2][0] - sc[1][0], sc[2][1] - sc[1][1]);
		double ang = StrictMath.atan2(sc[1][1] - sc[0][1], sc[1][0] - sc[0][0]);
		double r = Math.max(4.8, Math.min(e01, e12) * 0.36);
		double sailLen = r * 1.95;

		// Octagonal stone mill body + conical roof
		renderOctagonShrine(out, rotatedQuadScreen(cx, cy, r * 2.0, r * 2.0, ang), roofRgb, shOff * 0.85);

		// 4 crossed timber lattice windmill sails rotated 35 deg + cast shadow
		double sailAng = ang + 0.62;
		double bladeW = clamp(r * 0.38, 1.8, 5.2);
		for (int i = 0; i < 4; i++) {
			double a = sailAng + i * (StrictMath.PI * 0.5);
			double cos = StrictMath.cos(a);
			double sin = StrictMath.sin(a);
			double px = -sin;
			double py = cos;
			double x0 = cx + cos * (r * 0.35);
			double y0 = cy + sin * (r * 0.35);
			double x1 = cx + cos * sailLen;
			double y1 = cy + sin * sailLen;
			double[][] vane = {{x0, y0}, {x1, y1}, {x1 + px * bladeW, y1 + py * bladeW},
					{x0 + px * bladeW, y0 + py * bladeW}};
			out.add(new Fill(PathData.polyline(offsetScreen(vane, shOff * 0.8, shOff), true), CartoStyle.SHADOW_WARM,
					0.24, false));
			out.add(new Fill(PathData.polyline(vane, true), CartoSymbols.HALO, 0.90, false));
			out.add(new Stroke(PathData.polyline(vane, true), CartoSymbols.INK, 0.82, 0.65));
			out.add(new Stroke(PathData.builder().moveTo(cx, cy).lineTo(x1, y1).build(), CartoStyle.PIER_PLANK_INK,
					0.95, clamp(r * 0.14, 0.8, 1.8)));
		}
		out.add(new Fill(PathData.circle(cx, cy, clamp(r * 0.18, 1.1, 2.4)), CartoSymbols.INK, 0.95, false));
	}

	private static void renderArena(List<Primitive> out, double[][] sc, double shOff) {
		double cx = 0.25 * (sc[0][0] + sc[1][0] + sc[2][0] + sc[3][0]);
		double cy = 0.25 * (sc[0][1] + sc[1][1] + sc[2][1] + sc[3][1]);
		double e01 = StrictMath.hypot(sc[1][0] - sc[0][0], sc[1][1] - sc[0][1]);
		double e12 = StrictMath.hypot(sc[2][0] - sc[1][0], sc[2][1] - sc[1][1]);
		double ang = StrictMath.atan2(sc[1][1] - sc[0][1], sc[1][0] - sc[0][0]);
		double rx = Math.max(8.0, e01 * 0.50);
		double ry = Math.max(7.0, e12 * 0.50);

		double[][] outer = buildEllipsePts(cx, cy, rx, ry, ang, 32);
		double[][] inner = buildEllipsePts(cx, cy, rx * 0.52, ry * 0.52, ang, 28);
		out.add(new Fill(PathData.polyline(offsetScreen(outer, shOff, shOff * 1.25), true), CartoStyle.SHADOW_WARM,
				0.38, false));
		out.add(new Fill(PathData.polyline(outer, true), CartoStyle.WALL_FILL, 1.0, false));
		// Concentric elliptical stone seating tiers + 8 radial stair aisles
		PathData.Builder tiers = PathData.builder();
		int rings = Math.max(3, Math.min(6, (int) (Math.min(rx, ry) / 4.0)));
		for (int ri = 1; ri < rings; ri++) {
			double f = 0.52 + 0.48 * (ri / (double) rings);
			tiers.append(PathData.polyline(buildEllipsePts(cx, cy, rx * f, ry * f, ang, 28), true));
		}
		double cos = StrictMath.cos(ang);
		double sin = StrictMath.sin(ang);
		for (int ai = 0; ai < 8; ai++) {
			double a = (2.0 * StrictMath.PI * ai) / 8.0;
			double lx0 = rx * 0.52 * StrictMath.cos(a);
			double ly0 = ry * 0.52 * StrictMath.sin(a);
			double lx1 = rx * StrictMath.cos(a);
			double ly1 = ry * StrictMath.sin(a);
			tiers.moveTo(cx + lx0 * cos - ly0 * sin, cy + lx0 * sin + ly0 * cos).lineTo(cx + lx1 * cos - ly1 * sin,
					cy + lx1 * sin + ly1 * cos);
		}
		out.add(new Stroke(tiers.build(), CartoSymbols.INK, 0.44, 0.58));
		out.add(new Stroke(PathData.polyline(outer, true), CartoSymbols.INK, 0.98, 1.15));
		// Warm sandy elliptical arena floor
		out.add(new Fill(PathData.polyline(inner, true), 0xE5D8B2, 1.0, false));
		out.add(new Stroke(PathData.polyline(inner, true), CartoSymbols.INK, 0.92, 0.95));
	}

	private static double[][] buildEllipsePts(double cx, double cy, double rx, double ry, double angRad, int segs) {
		double cos = StrictMath.cos(angRad);
		double sin = StrictMath.sin(angRad);
		double[][] pts = new double[segs][2];
		for (int i = 0; i < segs; i++) {
			double a = (2.0 * StrictMath.PI * i) / segs;
			double lx = rx * StrictMath.cos(a);
			double ly = ry * StrictMath.sin(a);
			pts[i][0] = cx + lx * cos - ly * sin;
			pts[i][1] = cy + lx * sin + ly * cos;
		}
		return pts;
	}

	private static void addApseLobe(List<Primitive> out, double[][] sc, boolean along01, int roofRgb) {
		double[] a = along01 ? sc[1] : sc[3];
		double[] b = along01 ? sc[2] : sc[2];
		double w = StrictMath.hypot(b[0] - a[0], b[1] - a[1]);
		if (w < 6.0) {
			return;
		}
		double mx = 0.5 * (a[0] + b[0]);
		double my = 0.5 * (a[1] + b[1]);
		double cx = 0.25 * (sc[0][0] + sc[1][0] + sc[2][0] + sc[3][0]);
		double cy = 0.25 * (sc[0][1] + sc[1][1] + sc[2][1] + sc[3][1]);
		double dir = StrictMath.atan2(my - cy, mx - cx);
		double r = w * 0.44;
		double[][] semi = buildArcPts(mx, my, r, dir - StrictMath.PI * 0.5, dir + StrictMath.PI * 0.5, 10);
		PathData apse = PathData.polyline(semi, true);
		out.add(new Fill(apse, CartoStyle.shadeRgb(roofRgb, -0.06), 1.0, false));
		PathData.Builder ribs = PathData.builder();
		for (int i = 1; i < 4; i++) {
			double ra = dir - StrictMath.PI * 0.5 + StrictMath.PI * (i / 4.0);
			ribs.moveTo(mx, my).lineTo(mx + StrictMath.cos(ra) * r, my + StrictMath.sin(ra) * r);
		}
		out.add(new Stroke(ribs.build(), CartoSymbols.INK, 0.42, 0.55));
		out.add(new Stroke(apse, CartoSymbols.INK, 0.96, 1.0));
	}

	private static void renderAmphitheater(List<Primitive> out, double[][] sc, int roofRgb, double shOff) {
		double cx = 0.25 * (sc[0][0] + sc[1][0] + sc[2][0] + sc[3][0]);
		double cy = 0.25 * (sc[0][1] + sc[1][1] + sc[2][1] + sc[3][1]);
		double e01 = StrictMath.hypot(sc[1][0] - sc[0][0], sc[1][1] - sc[0][1]);
		double e12 = StrictMath.hypot(sc[2][0] - sc[1][0], sc[2][1] - sc[1][1]);
		double ang = StrictMath.atan2(sc[1][1] - sc[0][1], sc[1][0] - sc[0][0]);
		double rOuter = Math.max(7.0, Math.min(e01, e12) * 0.50);
		double rStage = rOuter * 0.36;

		// Outer shadow & tiered stone cavea (semicircular seating bowl spanning 210 deg)
		double[][] bowl = buildAnnularArcPoly(cx, cy, rOuter, rStage, ang - StrictMath.PI * 1.08,
				ang + StrictMath.PI * 0.08, 22);
		out.add(new Fill(PathData.polyline(offsetScreen(bowl, shOff, shOff * 1.2), true), CartoStyle.SHADOW_WARM, 0.36,
				false));
		out.add(new Fill(PathData.polyline(bowl, true), CartoStyle.WALL_FILL, 1.0, false));
		// Concentric stepped seating tiers & radial aisles
		PathData.Builder tiers = PathData.builder();
		int rings = Math.max(3, Math.min(7, (int) (rOuter / 3.2)));
		for (int ri = 1; ri < rings; ri++) {
			double rr = rStage + (rOuter - rStage) * (ri / (double) rings);
			double[][] arc = buildArcPts(cx, cy, rr, ang - StrictMath.PI * 1.06, ang + StrictMath.PI * 0.06, 18);
			tiers.append(PathData.polyline(arc, false));
		}
		for (int ai = 1; ai <= 5; ai++) {
			double a = ang - StrictMath.PI * 1.06 + (StrictMath.PI * 1.12) * (ai / 6.0);
			tiers.moveTo(cx + StrictMath.cos(a) * rStage, cy + StrictMath.sin(a) * rStage)
					.lineTo(cx + StrictMath.cos(a) * rOuter, cy + StrictMath.sin(a) * rOuter);
		}
		out.add(new Stroke(tiers.build(), CartoSymbols.INK, 0.45, 0.60));
		out.add(new Stroke(PathData.polyline(bowl, true), CartoSymbols.INK, 0.96, 1.1));
		// Circular stone orchestra / arena floor
		out.add(new Fill(PathData.circle(cx, cy, rStage), CartoStyle.COURTYARD_STONE, 1.0, false));
		out.add(new Stroke(PathData.circle(cx, cy, rStage), CartoSymbols.INK, 0.85, 0.85));
		// Small pitched stage-house (skene) opposite the seating bowl
		double sx = cx + StrictMath.cos(ang + StrictMath.PI * 0.5) * (rStage + rOuter * 0.24);
		double sy = cy + StrictMath.sin(ang + StrictMath.PI * 0.5) * (rStage + rOuter * 0.24);
		double skW = rOuter * 0.92;
		double skD = Math.max(3.5, rOuter * 0.26);
		double[][] skQuad = rotatedQuadScreen(sx, sy, skW, skD, ang);
		out.add(new Fill(PathData.polyline(offsetScreen(skQuad, shOff * 0.7, shOff * 0.85), true),
				CartoStyle.SHADOW_WARM, 0.32, false));
		addTwoTonePitchedRoof(out, skQuad, roofRgb);
	}

	private static void addRibbedDome(List<Primitive> out, double cx, double cy, double r, int domeRgb, int finialRgb) {
		if (r < 2.2) {
			return;
		}
		// Subtle SE shadow cast by dome onto roof below
		out.add(new Fill(PathData.circle(cx + r * 0.18, cy + r * 0.22, r * 1.02), CartoStyle.SHADOW_WARM, 0.34, false));
		// Base shaded dome & sunlit NW highlight disk
		out.add(new Fill(PathData.circle(cx, cy, r), CartoStyle.shadeRgb(domeRgb, -0.08), 1.0, false));
		out.add(new Fill(PathData.circle(cx - r * 0.16, cy - r * 0.16, r * 0.74), CartoStyle.shadeRgb(domeRgb, 0.18),
				0.82, false));
		// Radial architectural dome ribs
		int ribs = r >= 7.0 ? 12 : 8;
		PathData.Builder ribPath = PathData.builder();
		double innerR = r * 0.26;
		for (int i = 0; i < ribs; i++) {
			double a = (2.0 * StrictMath.PI * i) / ribs;
			ribPath.moveTo(cx + StrictMath.cos(a) * innerR, cy + StrictMath.sin(a) * innerR)
					.lineTo(cx + StrictMath.cos(a) * r, cy + StrictMath.sin(a) * r);
		}
		out.add(new Stroke(ribPath.build(), CartoSymbols.INK, 0.48, clamp(r * 0.055, 0.45, 0.85)));
		out.add(new Stroke(PathData.circle(cx, cy, r), CartoSymbols.INK, 0.96, clamp(r * 0.09, 0.75, 1.3)));
		if (r >= 6.0) {
			out.add(new Stroke(PathData.circle(cx, cy, r * 0.64), CartoSymbols.INK, 0.35, 0.55));
		}
		// Gleaming oculus cupola / lantern finial at crown
		double finR = Math.max(1.4, r * 0.26);
		out.add(new Fill(PathData.circle(cx, cy, finR), finialRgb, 1.0, false));
		out.add(new Stroke(PathData.circle(cx, cy, finR), CartoSymbols.INK, 0.90, 0.70));
	}

	private static void addClassicalPortico(List<Primitive> out, double[][] sc, boolean along01) {
		double[] a = along01 ? sc[2] : sc[1];
		double[] b = along01 ? sc[3] : sc[2];
		double mx = 0.5 * (a[0] + b[0]);
		double my = 0.5 * (a[1] + b[1]);
		double dx = b[0] - a[0];
		double dy = b[1] - a[1];
		double edgeLen = StrictMath.hypot(dx, dy);
		if (edgeLen < 10.0) {
			return;
		}
		double ux = dx / edgeLen;
		double uy = dy / edgeLen;
		double cx = 0.25 * (sc[0][0] + sc[1][0] + sc[2][0] + sc[3][0]);
		double cy = 0.25 * (sc[0][1] + sc[1][1] + sc[2][1] + sc[3][1]);
		double nx = -uy;
		double ny = ux;
		if ((mx - cx) * nx + (my - cy) * ny < 0.0) {
			nx = -nx;
			ny = -ny;
		}
		double stepW = Math.min(edgeLen * 0.44, 22.0);
		double stepD = clamp(edgeLen * 0.14, 2.4, 6.0);
		double[][] steps = {{mx - ux * stepW * 0.5, my - uy * stepW * 0.5},
				{mx + ux * stepW * 0.5, my + uy * stepW * 0.5},
				{mx + ux * stepW * 0.5 + nx * stepD, my + uy * stepW * 0.5 + ny * stepD},
				{mx - ux * stepW * 0.5 + nx * stepD, my - uy * stepW * 0.5 + ny * stepD}};
		out.add(new Fill(PathData.polyline(steps, true), CartoStyle.WALL_FILL, 0.96, false));
		out.add(new Stroke(PathData.polyline(steps, true), CartoSymbols.INK, 0.85, 0.75));
		// Stepped terrace line + column dots
		double midD = stepD * 0.5;
		out.add(new Stroke(
				PathData.builder().moveTo(mx - ux * stepW * 0.48 + nx * midD, my - uy * stepW * 0.48 + ny * midD)
						.lineTo(mx + ux * stepW * 0.48 + nx * midD, my + uy * stepW * 0.48 + ny * midD).build(),
				CartoSymbols.INK, 0.48, 0.50));
		int cols = Math.max(3, Math.min(6, (int) (stepW / 3.8)));
		for (int i = 0; i < cols; i++) {
			double t = cols == 1 ? 0.0 : (-0.40 + 0.80 * (i / (double) (cols - 1)));
			double px = mx + ux * stepW * t + nx * (stepD * 0.25);
			double py = my + uy * stepW * t + ny * (stepD * 0.25);
			out.add(new Fill(PathData.circle(px, py, 0.95), CartoSymbols.INK, 0.75, false));
		}
	}

	private static void addButtressTicks(List<Primitive> out, double[][] sc, boolean along01) {
		double[] a1 = along01 ? sc[0] : sc[1];
		double[] b1 = along01 ? sc[1] : sc[2];
		double[] a2 = along01 ? sc[3] : sc[0];
		double[] b2 = along01 ? sc[2] : sc[3];
		double len = StrictMath.hypot(b1[0] - a1[0], b1[1] - a1[1]);
		int bays = Math.max(3, Math.min(8, (int) (len / 7.5)));
		double nx = (a1[0] - a2[0]);
		double ny = (a1[1] - a2[1]);
		double nl = StrictMath.hypot(nx, ny);
		if (nl < 1e-3) {
			return;
		}
		nx = (nx / nl) * 1.8;
		ny = (ny / nl) * 1.8;
		PathData.Builder ticks = PathData.builder();
		for (int i = 1; i < bays; i++) {
			double u = i / (double) bays;
			double p1x = a1[0] + (b1[0] - a1[0]) * u;
			double p1y = a1[1] + (b1[1] - a1[1]) * u;
			double p2x = a2[0] + (b2[0] - a2[0]) * u;
			double p2y = a2[1] + (b2[1] - a2[1]) * u;
			ticks.moveTo(p1x, p1y).lineTo(p1x + nx, p1y + ny).moveTo(p2x, p2y).lineTo(p2x - nx, p2y - ny);
		}
		out.add(new Stroke(ticks.build(), CartoSymbols.INK, 0.72, 1.0));
	}

	private static void addEndBellTower(List<Primitive> out, double[][] sc, boolean along01, int roofRgb) {
		double[] a = along01 ? sc[0] : sc[0];
		double[] b = along01 ? sc[3] : sc[1];
		double[] c = along01 ? sc[1] : sc[3];
		double w = StrictMath.hypot(b[0] - a[0], b[1] - a[1]);
		double l = StrictMath.hypot(c[0] - a[0], c[1] - a[1]);
		if (w < 4.5 || l < 10.0) {
			return;
		}
		double frac = clamp((w * 0.85) / l, 0.16, 0.34);
		double tx = a[0] + (c[0] - a[0]) * frac;
		double ty = a[1] + (c[1] - a[1]) * frac;
		double ux = b[0] + (c[0] - a[0]) * frac;
		double uy = b[1] + (c[1] - a[1]) * frac;
		double[][] tower = {a, {tx, ty}, {ux, uy}, b};
		double tcx = 0.25 * (tower[0][0] + tower[1][0] + tower[2][0] + tower[3][0]);
		double tcy = 0.25 * (tower[0][1] + tower[1][1] + tower[2][1] + tower[3][1]);
		out.add(new Fill(PathData.polyline(tower, true), CartoStyle.shadeRgb(roofRgb, 0.08), 1.0, false));
		out.add(new Stroke(PathData.polyline(tower, true), CartoSymbols.INK, 0.96, 1.0));
		out.add(new Stroke(
				PathData.builder().moveTo(tower[0][0], tower[0][1]).lineTo(tower[2][0], tower[2][1])
						.moveTo(tower[1][0], tower[1][1]).lineTo(tower[3][0], tower[3][1]).build(),
				CartoSymbols.INK, 0.65, 0.72));
		out.add(new Fill(PathData.circle(tcx, tcy, 1.25), CartoStyle.DOME_GOLD, 0.95, false));
	}

	private static void addMarketStalls(
		List<Primitive> out, String squareKey, double[][] polyFt, List<double[][]> hardBuildingPolysFt,
		CanvasTransform xf, double ftPerPx, ExtentFt viewFt) {
		double spacingPx = 36.0 / ftPerPx;
		long seedKey = CartoMath.hashString("stalls:" + squareKey);
		double[] cenFt = CartoGeometry.poleOfInaccessibility(polyFt);
		for (LatticePoint lp : CartoGeometry.lattice(polyFt, ftPerPx, spacingPx, seedKey, 0.28)) {
			if (!viewFt.contains(lp.xFt(), lp.yFt(), ftPerPx * 10.0)) {
				continue;
			}
			if (CartoMath.unitDouble(CartoMath.mix64(lp.seed() ^ 7L)) > 0.65) {
				continue;
			}
			if (CartoGeometry.distanceToPolyline(lp.xFt(), lp.yFt(), polyFt, true) < 20.0) {
				continue;
			}
			// Keep clear of central square fountain apron
			if (StrictMath.hypot(lp.xFt() - cenFt[0], lp.yFt() - cenFt[1]) < 24.0) {
				continue;
			}
			boolean blocked = false;
			for (double[][] bp : hardBuildingPolysFt) {
				if (CartoGeometry.pointInPolygon(lp.xFt(), lp.yFt(), bp)
						|| CartoGeometry.distanceToPolyline(lp.xFt(), lp.yFt(), bp, true) < 20.0) {
					blocked = true;
					break;
				}
			}
			if (blocked) {
				continue;
			}
			double sx = xf.toScreenX(lp.xFt());
			double sy = xf.toScreenY(lp.yFt());
			int col = CartoStyle.MARKET_TENT_COLORS[(int) Long.remainderUnsigned(lp.seed(),
					CartoStyle.MARKET_TENT_COLORS.length)];
			boolean roundPavilion = CartoMath.unitDouble(CartoMath.mix64(lp.seed() ^ 29L)) < 0.26;
			if (roundPavilion) {
				double radFt = 8.0 + 4.5 * CartoMath.unitDouble(CartoMath.mix64(lp.seed() ^ 11L));
				double r = clamp(radFt / ftPerPx, 2.2, 11.0);
				out.add(new Fill(PathData.circle(sx + 1.0, sy + 1.2, r), CartoStyle.SHADOW_WARM, 0.30, false));
				out.add(new Fill(PathData.circle(sx, sy, r), col, 0.96, false));
				if (r >= 4.0) {
					PathData.Builder seams = PathData.builder();
					for (int i = 0; i < 6; i++) {
						double a = (2.0 * StrictMath.PI * i) / 6.0;
						seams.moveTo(sx, sy).lineTo(sx + StrictMath.cos(a) * r, sy + StrictMath.sin(a) * r);
					}
					out.add(new Stroke(seams.build(), CartoSymbols.HALO, 0.55, 0.55));
				}
				out.add(new Stroke(PathData.circle(sx, sy, r), CartoSymbols.INK, 0.82, 0.65));
				out.add(new Fill(PathData.circle(sx, sy, Math.max(0.8, r * 0.20)), CartoStyle.DOME_GOLD, 0.95, false));
			} else {
				double wFt = 14.0 + 7.5 * CartoMath.unitDouble(CartoMath.mix64(lp.seed() ^ 11L));
				double dFt = 10.0 + 5.0 * CartoMath.unitDouble(CartoMath.mix64(lp.seed() ^ 13L));
				double sw = clamp(wFt / ftPerPx, 2.5, 16.0);
				double sd = clamp(dFt / ftPerPx, 1.9, 11.5);
				double rot = (CartoMath.unitDouble(CartoMath.mix64(lp.seed() ^ 17L)) - 0.5) * 18.0;
				out.add(new Fill(PathData.rect(-sw * 0.5, -sd * 0.5, sw, sd).transformed(sx + 0.9, sy + 1.1, 1.0, rot),
						CartoStyle.SHADOW_WARM, 0.28, false));
				out.add(new Fill(PathData.rect(-sw * 0.5, -sd * 0.5, sw, sd).transformed(sx, sy, 1.0, rot), col, 0.95,
						false));
				out.add(new Stroke(PathData.rect(-sw * 0.5, -sd * 0.5, sw, sd).transformed(sx, sy, 1.0, rot),
						CartoSymbols.INK, 0.78, 0.58));
				out.add(new Stroke(PathData.builder().moveTo(-sw * 0.42, 0.0).lineTo(sw * 0.42, 0.0).build()
						.transformed(sx, sy, 1.0, rot), CartoSymbols.HALO, 0.52, 0.50));
				// Zoom-adaptive crate/barrel stack tucked beside the market awning
				if (sw >= 7.5) {
					double cr = clamp(sw * 0.22, 1.6, 3.2);
					double cx0 = sx + sw * 0.55;
					double cy0 = sy + sd * 0.35;
					out.add(new Fill(PathData.rect(cx0, cy0, cr, cr), CartoStyle.CARGO_CRATE, 0.95, false));
					out.add(new Stroke(PathData.rect(cx0, cy0, cr, cr), CartoSymbols.INK, 0.72, 0.45));
				}
			}
		}
	}

	private static void addMooredShips(
		List<Primitive> out, String pierKey, String pierKind, double[][] polyFt, SeaGeometry drawnSea,
		List<RiverInput> wideRivers, List<double[][]> allPierPolysFt, List<double[][]> hardBuildingPolysFt,
		CanvasTransform xf, double ftPerPx, ExtentFt viewFt) {
		double e01 = StrictMath.hypot(polyFt[1][0] - polyFt[0][0], polyFt[1][1] - polyFt[0][1]);
		double e12 = StrictMath.hypot(polyFt[2][0] - polyFt[1][0], polyFt[2][1] - polyFt[1][1]);
		int[][] longEdges = e01 >= e12 ? new int[][] {{0, 1}, {2, 3}} : new int[][] {{1, 2}, {3, 0}};
		double cx = 0.25 * (polyFt[0][0] + polyFt[1][0] + polyFt[2][0] + polyFt[3][0]);
		double cy = 0.25 * (polyFt[0][1] + polyFt[1][1] + polyFt[2][1] + polyFt[3][1]);
		long keyHash = CartoMath.hashString("ships:" + pierKey);

		for (int side = 0; side < longEdges.length; side++) {
			double[] a = polyFt[longEdges[side][0]];
			double[] b = polyFt[longEdges[side][1]];
			double dx = b[0] - a[0];
			double dy = b[1] - a[1];
			double edgeLen = StrictMath.hypot(dx, dy);
			if (edgeLen < 78.0) {
				continue;
			}
			double ux = dx / edgeLen;
			double uy = dy / edgeLen;
			double nx = -uy;
			double ny = ux;
			double mx = 0.5 * (a[0] + b[0]);
			double my = 0.5 * (a[1] + b[1]);
			if ((mx - cx) * nx + (my - cy) * ny < 0.0) {
				nx = -nx;
				ny = -ny;
			}
			double pitchFt = 96.0;
			int slots = (int) ((edgeLen - 44.0) / pitchFt);
			for (int slot = 0; slot <= slots; slot++) {
				long seed = CartoMath.hashLongs(keyHash, side, slot);
				if (CartoMath.unitDouble(seed) > 0.62) {
					continue;
				}
				double alongFt = 44.0 + slot * pitchFt
						+ (CartoMath.unitDouble(CartoMath.mix64(seed ^ 3L)) - 0.5) * 14.0;
				if (alongFt > edgeLen - 34.0) {
					continue;
				}
				// Pick varied realistic vessel archetypes by berth type & deterministic hash
				double vt = CartoMath.unitDouble(CartoMath.mix64(seed ^ 19L));
				String vessel;
				if ("DOCK".equals(pierKind) || edgeLen >= 340.0) {
					vessel = vt < 0.52 ? "CARRACK" : vt < 0.78 ? "BARGE" : "SLOOP";
				} else if (edgeLen < 240.0) {
					vessel = vt < 0.68 ? "SLOOP" : "BARGE";
				} else {
					vessel = vt < 0.45 ? "CARRACK" : vt < 0.68 ? "GALLEY" : "SLOOP";
				}
				double[] defSz = CartoTemplates.defaultShipSizeFt(vessel);
				double sc = 0.85 + 0.25 * CartoMath.unitDouble(CartoMath.mix64(seed ^ 5L));
				double shipLenFt = defSz[0] * sc;
				double beamFt = defSz[1] * sc;
				double bxFt = a[0] + ux * alongFt + nx * (beamFt * 0.5 + 11.0);
				double byFt = a[1] + uy * alongFt + ny * (beamFt * 0.5 + 11.0);
				if (!viewFt.contains(bxFt, byFt, ftPerPx * 24.0)) {
					continue;
				}
				double bowX = bxFt + ux * shipLenFt * 0.5;
				double bowY = byFt + uy * shipLenFt * 0.5;
				double stnX = bxFt - ux * shipLenFt * 0.5;
				double stnY = byFt - uy * shipLenFt * 0.5;
				double openDistFt = beamFt * 2.2 + 28.0;
				if (!isNavigableWater(bxFt, byFt, drawnSea, wideRivers)
						|| !isNavigableWater(bowX, bowY, drawnSea, wideRivers)
						|| !isNavigableWater(stnX, stnY, drawnSea, wideRivers)
						|| !isNavigableWater(bxFt + nx * openDistFt, byFt + ny * openDistFt, drawnSea, wideRivers)
						|| !isNavigableWater(bowX + nx * openDistFt, bowY + ny * openDistFt, drawnSea, wideRivers)
						|| !isNavigableWater(stnX + nx * openDistFt, stnY + ny * openDistFt, drawnSea, wideRivers)) {
					continue;
				}
				boolean foul = false;
				for (double[][] op : allPierPolysFt) {
					if (CartoGeometry.pointInPolygon(bxFt, byFt, op)
							|| CartoGeometry.distanceToPolyline(bxFt, byFt, op, true) < beamFt * 0.5 + 4.0
							|| CartoGeometry.pointInPolygon(bowX, bowY, op)
							|| CartoGeometry.pointInPolygon(stnX, stnY, op)) {
						foul = true;
						break;
					}
				}
				if (!foul) {
					for (double[][] bp : hardBuildingPolysFt) {
						if (CartoGeometry.pointInPolygon(bxFt, byFt, bp)
								|| CartoGeometry.distanceToPolyline(bxFt, byFt, bp, true) < beamFt + 6.0) {
							foul = true;
							break;
						}
					}
				}
				if (foul) {
					continue;
				}
				double sx = xf.toScreenX(bxFt);
				double sy = xf.toScreenY(byFt);
				double lenPx = clamp(shipLenFt / ftPerPx, 7.5, 62.0);
				double beamPx = clamp(beamFt / ftPerPx, 2.5, 19.0);
				double rotDeg = CartoMath.radToDeg(StrictMath.atan2(-uy, ux));
				drawShipVessel(out, sx, sy, lenPx, beamPx, rotDeg, vessel);
			}
		}
	}

	private static void addAnchoredHarbourShips(
		List<Primitive> out, List<double[][]> allPierPolysFt, SeaGeometry drawnSea, List<RiverInput> wideRivers,
		List<ElementModel> explicitShips, CanvasTransform xf, double ftPerPx, ExtentFt viewFt) {
		// Place 2-4 deterministic vessels underway / at anchor in open sea near the piers
		double minX = Double.POSITIVE_INFINITY;
		double minY = Double.POSITIVE_INFINITY;
		double maxX = Double.NEGATIVE_INFINITY;
		double maxY = Double.NEGATIVE_INFINITY;
		for (double[][] p : allPierPolysFt) {
			double[] bb = CartoGeometry.boundingBox(p);
			minX = Math.min(minX, bb[0]);
			minY = Math.min(minY, bb[1]);
			maxX = Math.max(maxX, bb[2]);
			maxY = Math.max(maxY, bb[3]);
		}
		if (!Double.isFinite(minX)) {
			return;
		}
		double pcx = 0.5 * (minX + maxX);
		double pcy = 0.5 * (minY + maxY);
		double span = Math.max(400.0, Math.max(maxX - minX, maxY - minY));
		double[][] offsets = {{-0.55, -0.42}, {0.58, -0.46}, {-0.26, -0.76}, {0.32, -0.78}};
		String[] types = {"CARRACK", "SLOOP", "GALLEY", "CARRACK"};
		double[] rots = {-28.0, 22.0, -14.0, 34.0};
		for (int i = 0; i < offsets.length; i++) {
			double xFt = pcx + offsets[i][0] * span;
			double yFt = pcy + offsets[i][1] * span;
			if (!viewFt.contains(xFt, yFt, -ftPerPx * 28.0)) {
				continue;
			}
			// Require generous open sea radius around the vessel
			boolean clear = drawnSea.isSea(xFt, yFt) && drawnSea.isSea(xFt + 75.0, yFt)
					&& drawnSea.isSea(xFt - 75.0, yFt) && drawnSea.isSea(xFt, yFt + 75.0)
					&& drawnSea.isSea(xFt, yFt - 75.0);
			if (!clear) {
				continue;
			}
			for (double[][] op : allPierPolysFt) {
				if (CartoGeometry.distanceToPolyline(xFt, yFt, op, true) < 110.0) {
					clear = false;
					break;
				}
			}
			for (ElementModel es : explicitShips) {
				if (es.atFt != null && StrictMath.hypot(xFt - es.atFt[0], yFt - es.atFt[1]) < 120.0) {
					clear = false;
					break;
				}
			}
			if (!clear) {
				continue;
			}
			String vessel = types[i];
			double[] defSz = CartoTemplates.defaultShipSizeFt(vessel);
			double sx = xf.toScreenX(xFt);
			double sy = xf.toScreenY(yFt);
			double lenPx = clamp(defSz[0] / ftPerPx, 8.5, 64.0);
			double beamPx = clamp(defSz[1] / ftPerPx, 2.8, 19.0);
			drawShipWake(out, sx, sy, lenPx, beamPx, rots[i]);
			drawShipVessel(out, sx, sy, lenPx, beamPx, rots[i], vessel);
		}
	}

	private static void drawShipWake(
		List<Primitive> out, double sx, double sy, double lenPx, double beamPx, double rotDeg) {
		double hl = lenPx * 0.5;
		double hb = beamPx * 0.5;
		PathData wake = PathData.builder().moveTo(-hl * 0.95, -hb * 0.35).lineTo(-hl * 1.85, -hb * 1.10)
				.moveTo(-hl * 0.95, hb * 0.35).lineTo(-hl * 1.85, hb * 1.10).build().transformed(sx, sy, 1.0, rotDeg);
		out.add(new Stroke(wake, CartoSymbols.SHORE_BAND, 0.44, clamp(beamPx * 0.16, 0.65, 1.4),
				new double[] {3.5, 2.5}));
	}

	private static boolean isNavigableWater(double xFt, double yFt, SeaGeometry drawnSea, List<RiverInput> wideRivers) {
		if (drawnSea != null && drawnSea.isSea(xFt, yFt)) {
			return true;
		}
		for (RiverInput rv : wideRivers) {
			if (CartoGeometry.distanceToPolyline(xFt, yFt, rv.curveFt(), false) < rv.halfWidthFt() * 0.85) {
				return true;
			}
		}
		return false;
	}

	private static void drawShipVessel(
		List<Primitive> out, double sx, double sy, double lenPx, double beamPx, double rotDeg, String vessel) {
		double hl = lenPx * 0.5;
		double hb = beamPx * 0.5;
		boolean isGalley = "GALLEY".equals(vessel);
		boolean isBarge = "BARGE".equals(vessel);
		boolean isCarrack = "CARRACK".equals(vessel);

		// Oars along both sides for GALLEY warships (drawn beneath hull)
		if (isGalley && lenPx >= 9.0) {
			int oars = Math.max(4, Math.min(9, (int) (lenPx / 3.8)));
			PathData.Builder oarPath = PathData.builder();
			for (int i = 0; i < oars; i++) {
				double ox = -hl * 0.48 + (hl * 0.96) * (i / (double) Math.max(1, oars - 1));
				oarPath.moveTo(ox, -hb * 0.85).lineTo(ox - hl * 0.08, -hb * 1.95).moveTo(ox, hb * 0.85)
						.lineTo(ox - hl * 0.08, hb * 1.95);
			}
			out.add(new Stroke(oarPath.build().transformed(sx, sy, 1.0, rotDeg), CartoStyle.PIER_PLANK_INK, 0.72,
					clamp(beamPx * 0.10, 0.45, 0.85)));
		}

		PathData hull;
		PathData deck;
		PathData shHull;
		if (isBarge) {
			hull = PathData.roundedRect(-hl, -hb, lenPx, beamPx, hb * 0.55).transformed(sx, sy, 1.0, rotDeg);
			deck = PathData.roundedRect(-hl * 0.80, -hb * 0.72, lenPx * 0.80, beamPx * 0.72, hb * 0.30).transformed(sx,
					sy, 1.0, rotDeg);
			shHull = PathData.roundedRect(-hl, -hb, lenPx, beamPx, hb * 0.55).transformed(sx + 1.0, sy + 1.2, 1.0,
					rotDeg);
		} else {
			double bowTip = isGalley ? hl * 1.12 : hl;
			double sternCtrl = isCarrack ? -hl * 0.86 : -hl * 0.55;
			hull = PathData.builder().moveTo(-hl, -hb * (isCarrack ? 0.48 : 0.0)).quadTo(sternCtrl, -hb, 0.0, -hb)
					.quadTo(hl * 0.62, -hb, bowTip, 0.0).quadTo(hl * 0.62, hb, 0.0, hb)
					.quadTo(sternCtrl, hb, -hl, hb * (isCarrack ? 0.48 : 0.0)).close().build()
					.transformed(sx, sy, 1.0, rotDeg);
			deck = PathData.builder().moveTo(-hl * 0.74, 0.0).quadTo(-hl * 0.35, -hb * 0.68, 0.0, -hb * 0.68)
					.quadTo(hl * 0.48, -hb * 0.68, hl * 0.76, 0.0).quadTo(hl * 0.48, hb * 0.68, 0.0, hb * 0.68)
					.quadTo(-hl * 0.35, hb * 0.68, -hl * 0.74, 0.0).close().build().transformed(sx, sy, 1.0, rotDeg);
			shHull = PathData.builder().moveTo(-hl, -hb * (isCarrack ? 0.48 : 0.0)).quadTo(sternCtrl, -hb, 0.0, -hb)
					.quadTo(hl * 0.62, -hb, bowTip, 0.0).quadTo(hl * 0.62, hb, 0.0, hb)
					.quadTo(sternCtrl, hb, -hl, hb * (isCarrack ? 0.48 : 0.0)).close().build()
					.transformed(sx + 1.0, sy + 1.2, 1.0, rotDeg);
		}

		out.add(new Stroke(hull, CartoSymbols.SHORE_BAND, 0.38, 2.2));
		out.add(new Fill(shHull, CartoStyle.SHADOW_WARM, 0.30, false));
		out.add(new Fill(hull, CartoStyle.SHIP_HULL, 1.0, false));
		out.add(new Fill(deck, CartoStyle.SHIP_DECK, 0.96, false));

		// Raised stern quarterdeck & cargo hatch on merchantmen / galleys at quarter/street zoom
		if (isCarrack && lenPx >= 14.0) {
			PathData qDeck = PathData.rect(-hl * 0.94, -hb * 0.58, hl * 0.42, hb * 1.16).transformed(sx, sy, 1.0,
					rotDeg);
			out.add(new Fill(qDeck, CartoStyle.SHIP_CABIN, 0.96, false));
			out.add(new Stroke(qDeck, CartoSymbols.INK, 0.72, 0.55));
			PathData hatch = PathData.rect(-hl * 0.16, -hb * 0.32, hl * 0.38, hb * 0.64).transformed(sx, sy, 1.0,
					rotDeg);
			out.add(new Fill(hatch, CartoStyle.PIER_PLANK_INK, 0.72, false));
		} else if (isBarge && lenPx >= 10.0) {
			PathData cargo = PathData.rect(-hl * 0.48, -hb * 0.44, hl * 0.96, hb * 0.88).transformed(sx, sy, 1.0,
					rotDeg);
			out.add(new Fill(cargo, CartoStyle.CARGO_CRATE, 0.95, false));
			out.add(new Stroke(cargo, CartoSymbols.INK, 0.72, 0.55));
		}

		out.add(new Stroke(hull, CartoSymbols.INK, 0.94, 0.75));
		// Bowsprit spar projecting from bow
		if (!isBarge) {
			PathData bowsprit = PathData.builder().moveTo(hl * 0.82, 0.0).lineTo(hl * 1.28, 0.0).build().transformed(sx,
					sy, 1.0, rotDeg);
			out.add(new Stroke(bowsprit, CartoSymbols.INK, 0.88, clamp(beamPx * 0.12, 0.55, 1.1)));
		}
		// Masts, crossed yardarms & furled cream canvas sails
		if (!isBarge) {
			PathData mainSpar = PathData.builder().moveTo(0.0, -hb * 1.24).lineTo(0.0, hb * 1.24).build()
					.transformed(sx, sy, 1.0, rotDeg);
			PathData.Builder spars = PathData.builder().append(mainSpar);
			PathData.Builder sails = PathData.builder().append(mainSpar);
			if (isCarrack && lenPx >= 12.0) {
				PathData foreSpar = PathData.builder().moveTo(hl * 0.38, -hb * 0.86).lineTo(hl * 0.38, hb * 0.86)
						.build().transformed(sx, sy, 1.0, rotDeg);
				PathData mizSpar = PathData.builder().moveTo(-hl * 0.46, -hb * 0.72).lineTo(-hl * 0.46, hb * 0.72)
						.build().transformed(sx, sy, 1.0, rotDeg);
				spars.append(foreSpar).append(mizSpar);
				sails.append(foreSpar);
			} else if (lenPx >= 13.0 && !isGalley) {
				PathData secSpar = PathData.builder().moveTo(-hl * 0.34, -hb * 0.76).lineTo(-hl * 0.34, hb * 0.76)
						.build().transformed(sx, sy, 1.0, rotDeg);
				spars.append(secSpar);
			}
			out.add(new Stroke(sails.build(), CartoSymbols.HALO, 0.90, clamp(beamPx * 0.34, 1.3, 3.2)));
			out.add(new Stroke(spars.build(), CartoSymbols.INK, 0.90, 0.82));
			out.add(new Fill(PathData.circle(sx, sy, Math.max(0.85, beamPx * 0.14)), CartoSymbols.INK, 0.95, false));
		}
	}

	private static double[][] buildAnnularArcPoly(
		double cx, double cy, double rOut, double rIn, double a0, double a1, int segs) {
		double[][] pts = new double[(segs + 1) * 2][2];
		for (int i = 0; i <= segs; i++) {
			double a = a0 + (a1 - a0) * (i / (double) segs);
			pts[i][0] = cx + StrictMath.cos(a) * rOut;
			pts[i][1] = cy + StrictMath.sin(a) * rOut;
		}
		for (int i = 0; i <= segs; i++) {
			double a = a1 - (a1 - a0) * (i / (double) segs);
			pts[segs + 1 + i][0] = cx + StrictMath.cos(a) * rIn;
			pts[segs + 1 + i][1] = cy + StrictMath.sin(a) * rIn;
		}
		return pts;
	}

	private static double[][] buildArcPts(double cx, double cy, double r, double a0, double a1, int segs) {
		double[][] pts = new double[segs + 1][2];
		for (int i = 0; i <= segs; i++) {
			double a = a0 + (a1 - a0) * (i / (double) segs);
			pts[i][0] = cx + StrictMath.cos(a) * r;
			pts[i][1] = cy + StrictMath.sin(a) * r;
		}
		return pts;
	}

	private static double[][] rotatedQuadScreen(double cx, double cy, double w, double h, double angRad) {
		double hw = w * 0.5;
		double hh = h * 0.5;
		double cos = StrictMath.cos(angRad);
		double sin = StrictMath.sin(angRad);
		double[][] local = {{-hw, -hh}, {hw, -hh}, {hw, hh}, {-hw, hh}};
		double[][] out = new double[4][2];
		for (int i = 0; i < 4; i++) {
			out[i][0] = cx + local[i][0] * cos - local[i][1] * sin;
			out[i][1] = cy + local[i][0] * sin + local[i][1] * cos;
		}
		return out;
	}

	private static double clamp(double v, double lo, double hi) {
		return Math.max(lo, Math.min(hi, v));
	}

	private static void addTimberPlanks(List<Primitive> out, double[][] scQuad) {
		double edge01 = StrictMath.hypot(scQuad[1][0] - scQuad[0][0], scQuad[1][1] - scQuad[0][1]);
		double edge12 = StrictMath.hypot(scQuad[2][0] - scQuad[1][0], scQuad[2][1] - scQuad[1][1]);
		double longLen = Math.max(edge01, edge12);
		int planks = Math.max(2, (int) (longLen / 4.8));
		PathData.Builder pb = PathData.builder();
		for (int i = 1; i < planks; i++) {
			double u = i / (double) planks;
			if (edge01 >= edge12) {
				double ax = scQuad[0][0] + (scQuad[1][0] - scQuad[0][0]) * u;
				double ay = scQuad[0][1] + (scQuad[1][1] - scQuad[0][1]) * u;
				double bx = scQuad[3][0] + (scQuad[2][0] - scQuad[3][0]) * u;
				double by = scQuad[3][1] + (scQuad[2][1] - scQuad[3][1]) * u;
				pb.moveTo(ax, ay).lineTo(bx, by);
			} else {
				double ax = scQuad[0][0] + (scQuad[3][0] - scQuad[0][0]) * u;
				double ay = scQuad[0][1] + (scQuad[3][1] - scQuad[0][1]) * u;
				double bx = scQuad[1][0] + (scQuad[2][0] - scQuad[1][0]) * u;
				double by = scQuad[1][1] + (scQuad[2][1] - scQuad[1][1]) * u;
				pb.moveTo(ax, ay).lineTo(bx, by);
			}
		}
		out.add(new Stroke(pb.build(), CartoStyle.PIER_PLANK_INK, 0.62, 0.55));
	}

	private static double[][] offsetScreen(double[][] sc, double dx, double dy) {
		double[][] out = new double[sc.length][2];
		for (int i = 0; i < sc.length; i++) {
			out[i][0] = sc[i][0] + dx;
			out[i][1] = sc[i][1] + dy;
		}
		return out;
	}

	private static List<double[][]> buildingPolysOf(ElementModel m, Map<String, double[][]> drawnGeomFt) {
		if (!m.partsFt.isEmpty()) {
			return m.partsFt;
		}
		double[][] p = drawnGeomFt.getOrDefault(m.key, m.curveFt);
		if (p != null && p.length >= 3) {
			return List.<double[][]> of(p);
		}
		return List.of();
	}

	private static double[] buildingCentroidFt(ElementModel m) {
		List<double[][]> polys = !m.partsFt.isEmpty() ? m.partsFt
				: (m.curveFt != null && m.curveFt.length >= 3 ? List.<double[][]> of(m.curveFt) : List.of());
		if (polys.isEmpty()) {
			return m.atFt;
		}
		double sx = 0.0;
		double sy = 0.0;
		int cnt = 0;
		for (double[][] poly : polys) {
			for (double[] p : poly) {
				sx += p[0];
				sy += p[1];
				cnt++;
			}
		}
		return cnt == 0 ? null : new double[] {sx / cnt, sy / cnt};
	}

	private static double[] unionScreenBounds(List<double[][]> polysFt, CanvasTransform xf) {
		double minX = Double.POSITIVE_INFINITY;
		double minY = Double.POSITIVE_INFINITY;
		double maxX = Double.NEGATIVE_INFINITY;
		double maxY = Double.NEGATIVE_INFINITY;
		for (double[][] poly : polysFt) {
			for (double[] p : poly) {
				double sx = xf.toScreenX(p[0]);
				double sy = xf.toScreenY(p[1]);
				minX = Math.min(minX, sx);
				minY = Math.min(minY, sy);
				maxX = Math.max(maxX, sx);
				maxY = Math.max(maxY, sy);
			}
		}
		return Double.isFinite(minX) ? new double[] {minX, minY, maxX, maxY} : null;
	}

	private static double crossingAngleDeg(
		ElementModel cr, List<ElementModel> roads, List<ElementModel> tracks, List<ElementModel> streets,
		CanvasTransform xf) {
		double bestD = Double.POSITIVE_INFINITY;
		double bestAng = 0.0;
		List<ElementModel> ways = new ArrayList<>();
		ways.addAll(roads);
		ways.addAll(streets);
		ways.addAll(tracks);
		for (ElementModel w : ways) {
			if (w.curveFt == null || w.curveFt.length < 2) {
				continue;
			}
			var pr = CartoGeometry.projectOntoPolyline(cr.atFt[0], cr.atFt[1], w.curveFt, false);
			if (pr.distance() < bestD) {
				bestD = pr.distance();
				int i = Math.min(w.curveFt.length - 2, pr.segmentIndex());
				double[] a = new double[] {xf.toScreenX(w.curveFt[i][0]), xf.toScreenY(w.curveFt[i][1])};
				double[] b = new double[] {xf.toScreenX(w.curveFt[i + 1][0]), xf.toScreenY(w.curveFt[i + 1][1])};
				bestAng = CartoMath.radToDeg(StrictMath.atan2(b[1] - a[1], b[0] - a[0]));
			}
		}
		return bestAng;
	}

	private static boolean isInsideSettlementClearZone(
		double xFt, double yFt, List<ElementModel> walls, List<ElementModel> buildings, List<ElementModel> squares,
		List<ElementModel> yards, List<ElementModel> streets, Map<String, double[][]> drawnGeomFt) {
		for (ElementModel w : walls) {
			double[][] poly = drawnGeomFt.getOrDefault(w.key, w.curveFt);
			if (w.closed && poly != null && poly.length >= 3 && CartoGeometry.pointInPolygon(xFt, yFt, poly)) {
				return true;
			}
		}
		for (ElementModel b : buildings) {
			for (double[][] bp : buildingPolysOf(b, drawnGeomFt)) {
				if (CartoGeometry.pointInPolygon(xFt, yFt, bp)) {
					return true;
				}
			}
		}
		for (ElementModel sq : squares) {
			double[][] poly = drawnGeomFt.getOrDefault(sq.key, sq.curveFt);
			if (poly != null && poly.length >= 3 && CartoGeometry.pointInPolygon(xFt, yFt, poly)) {
				return true;
			}
		}
		for (ElementModel yd : yards) {
			double[][] poly = drawnGeomFt.getOrDefault(yd.key, yd.curveFt);
			if (poly != null && poly.length >= 3 && CartoGeometry.pointInPolygon(xFt, yFt, poly)) {
				return true;
			}
		}
		for (ElementModel st : streets) {
			double[][] line = drawnGeomFt.getOrDefault(st.key, st.curveFt);
			if (line != null && line.length >= 2 && CartoGeometry.distanceToPolyline(xFt, yFt, line, false) < 18.0) {
				return true;
			}
		}
		return false;
	}

	// =========================================================================
	// Way Stretch Deduplication, Bay-Safe Waterlines & Greedy Labeling
	// =========================================================================

	private static void drawDeduplicatedWays(
		DrawingList.Builder dl, List<ElementModel> ways, boolean isRoad, boolean isSiteScale,
		Set<String> drawnStretches, double roughMinFt, CanvasTransform xf) {
		for (ElementModel m : ways) {
			if (m.rawPtsFt == null || m.rawPtsFt.length < 2) {
				continue;
			}
			List<List<double[]>> unseenRuns = new ArrayList<>();
			List<double[]> currentRun = null;
			for (int i = 0; i < m.rawPtsFt.length - 1; i++) {
				double[] a = m.rawPtsFt[i];
				double[] b = m.rawPtsFt[i + 1];
				String sk = canonicalStretchKey(a, b);
				if (drawnStretches.add(sk)) {
					if (currentRun == null) {
						currentRun = new ArrayList<>();
						currentRun.add(a);
					}
					currentRun.add(b);
				} else if (currentRun != null) {
					unseenRuns.add(currentRun);
					currentRun = null;
				}
			}
			if (currentRun != null) {
				unseenRuns.add(currentRun);
			}
			if (unseenRuns.isEmpty()) {
				continue;
			}
			List<Primitive> prims = new ArrayList<>();
			for (List<double[]> run : unseenRuns) {
				double[][] pts = run.toArray(double[][]::new);
				if (!isSiteScale && m.roughen > 0.0 && !"STRAIGHT".equals(m.curve)) {
					pts = CartoGeometry.rough(pts, false, m.roughen, roughMinFt);
				}
				if (!"STRAIGHT".equals(m.curve) && pts.length >= 3) {
					pts = CartoGeometry.splineFixed(pts, false, null, 4);
				}
				PathData sp = PathData.polyline(xf.toScreen(pts), false);
				if (isSiteScale) {
					double rFt = m.props.get("width_ft") instanceof Number wn && wn.doubleValue() > 0.0
							? wn.doubleValue() : (isRoad ? 28.0 : 16.0);
					double rPx = clamp(rFt / xf.feetPerRefPx(), isRoad ? 3.8 : 2.6, isRoad ? 18.0 : 12.0);
					if (isRoad) {
						prims.add(new Stroke(sp, CartoStyle.SITE_ROAD_CASING, 0.92, rPx + 2.4));
						prims.add(new Stroke(sp, CartoStyle.SITE_ROAD_FILL, 1.0, rPx));
					} else {
						prims.add(new Stroke(sp, CartoStyle.SITE_ROAD_CASING, 0.72, rPx + 1.6));
						prims.add(new Stroke(sp, CartoStyle.SITE_ROAD_FILL, 0.95, rPx, new double[] {5.0, 3.0}));
					}
				} else if (isRoad) {
					prims.add(new Stroke(sp, CartoSymbols.ROAD_CASING, 0.90, 3.5));
					prims.add(new Stroke(sp, CartoSymbols.ROAD_RED, 1.0, 1.35));
					prims.add(new Stroke(sp, CartoSymbols.ROAD_RED, 0.84, 3.1, new double[] {0.65, 3.4}));
				} else {
					prims.add(new Stroke(sp, CartoSymbols.ROAD_CASING, 0.55, 2.2));
					prims.add(new Stroke(sp, CartoSymbols.ROAD_LABEL, 0.88, 1.15, new double[] {3.5, 3.0}));
				}
			}
			dl.group(m.key, m.kind, m.rank, m.displayName(), prims);
		}
	}

	private static String canonicalStretchKey(double[] a, double[] b) {
		long ax = Math.round(a[0] * 1000.0);
		long ay = Math.round(a[1] * 1000.0);
		long bx = Math.round(b[0] * 1000.0);
		long by = Math.round(b[1] * 1000.0);
		boolean flip = (bx < ax) || (bx == ax && by < ay);
		return flip ? (bx + "," + by + ":" + ax + "," + ay) : (ax + "," + ay + ":" + bx + "," + by);
	}

	private static void addSeaClippedWaterline(
		List<Primitive> seaPrims, double[][] offFt, boolean closed, SeaGeometry sea, List<CoastInput> coasts,
		List<double[][]> islands, double targetDistFt, CanvasTransform xf, double opacity, double[] dash) {
		double minSafe = targetDistFt * 0.48;
		List<double[]> seg = new ArrayList<>();
		int n = offFt.length;
		int count = closed ? n + 1 : n;
		for (int i = 0; i < count; i++) {
			double[] pt = offFt[i % n];
			boolean ok = sea.isSea(pt[0], pt[1]);
			if (ok) {
				for (CoastInput ci : coasts) {
					if (CartoGeometry.distanceToPolyline(pt[0], pt[1], ci.pathFt(), false) < minSafe) {
						ok = false;
						break;
					}
				}
			}
			if (ok) {
				for (double[][] isl : islands) {
					if (CartoGeometry.distanceToPolyline(pt[0], pt[1], isl, true) < minSafe) {
						ok = false;
						break;
					}
				}
			}
			if (ok) {
				seg.add(pt);
			} else {
				if (seg.size() >= 2) {
					seaPrims.add(new Stroke(PathData.polyline(xf.toScreen(seg.toArray(double[][]::new)), false),
							CartoSymbols.WAVE_INK, opacity, 0.7, dash));
				}
				seg.clear();
			}
		}
		if (seg.size() >= 2) {
			seaPrims.add(new Stroke(PathData.polyline(xf.toScreen(seg.toArray(double[][]::new)), false),
					CartoSymbols.WAVE_INK, opacity, 0.7, dash));
		}
	}

	private static List<KeyEntry> collectNumberedKeyEntries(
		List<ElementModel> visible, List<ElementModel> places, List<ElementModel> crossings, List<ElementModel> gates,
		List<ElementModel> buildings, List<ElementModel> squares, List<ElementModel> precincts,
		List<ElementModel> gardens, List<ElementModel> cemeteries, List<ElementModel> piersDocks,
		List<ElementModel> ships, List<ElementModel> ornaments, CanvasTransform xf,
		Map<String, double[]> symbolRadiusByKey) {
		double minX = xf.framePx() + 8.0;
		double minY = xf.framePx() + 8.0;
		double maxX = xf.canvasWidth() - xf.framePx() - 8.0;
		double maxY = xf.canvasHeight() - xf.framePx() - 8.0;

		List<ElementModel> candidates = new ArrayList<>();
		candidates.addAll(places);
		candidates.addAll(buildings);
		candidates.addAll(gates);
		candidates.addAll(crossings);
		candidates.addAll(squares);
		candidates.addAll(precincts);
		candidates.addAll(gardens);
		candidates.addAll(cemeteries);
		candidates.addAll(piersDocks);
		candidates.addAll(ships);
		candidates.addAll(ornaments);
		candidates.sort(Comparator.comparingInt((ElementModel m) -> m.rank).thenComparing(m -> m.key));

		List<KeyEntry> out = new ArrayList<>();
		int num = 1;
		for (ElementModel m : candidates) {
			if (num > 24 || (m.name.isBlank() && m.shortName == null) || Boolean.FALSE.equals(m.label.get("show"))) {
				continue;
			}
			String text = m.label.get("text") instanceof String t && !t.isBlank() ? t : m.displayName();
			if (text.isBlank()) {
				continue;
			}
			double sx;
			double sy;
			double bx0 = 0.0;
			double by0 = 0.0;
			double bx1 = 0.0;
			double by1 = 0.0;
			double[] sr = symbolRadiusByKey.get(m.key);
			if (sr != null && sr.length >= 7) {
				bx0 = sr[3];
				by0 = sr[4];
				bx1 = sr[5];
				by1 = sr[6];
			}
			boolean pinned = m.label.get("at_ft") instanceof List<?> pt0 && pt0.size() == 2
					&& pt0.get(0) instanceof Number && pt0.get(1) instanceof Number;
			if (pinned) {
				List<?> pt = (List<?>) m.label.get("at_ft");
				sx = xf.toScreenX(((Number) pt.get(0)).doubleValue());
				sy = xf.toScreenY(((Number) pt.get(1)).doubleValue());
			} else if (sr != null) {
				sx = sr[0];
				sy = sr[1];
				// Keep domed, courtyard, crenellated, tiered & tower architectural centerpieces unobstructed
				if ("BUILDING".equals(m.kind) && sr.length >= 7) {
					String use = m.props.get("use") instanceof String us ? us.toUpperCase(Locale.ROOT) : "";
					String rStyle = m.props.get("roof_style") instanceof String rs0 ? rs0.toUpperCase(Locale.ROOT) : "";
					String plan = m.props.get("plan") instanceof String pl ? pl.toUpperCase(Locale.ROOT) : "";
					double bw = bx1 - bx0;
					double bh = by1 - by0;
					boolean hasCenterpiece = "TEMPLE".equals(use) || "SHRINE".equals(use) || "COURT".equals(use)
							|| "PALACE".equals(use) || "GUILDHALL".equals(use) || "MARKET_HALL".equals(use)
							|| "THEATER".equals(use) || "ARENA".equals(use) || "KEEP".equals(use)
							|| "CATHEDRAL".equals(use) || "CHURCH".equals(use) || "MILL".equals(use)
							|| "DOMED".equals(rStyle) || "COURTYARD".equals(rStyle) || "TIERED".equals(rStyle)
							|| "CRENELLATED".equals(rStyle) || "ROTUNDA".equals(plan) || "OCTAGON".equals(plan)
							|| "WINDMILL".equals(plan) || "ARENA".equals(plan);
					if (("TOWER".equals(use) || "LIGHTHOUSE".equals(use)) && Math.max(bw, bh) < 22.0) {
						sx = bx1 + 6.5;
						sy = by1 - 1.5;
					} else if (hasCenterpiece) {
						if (Math.min(bw, bh) >= 24.0) {
							sx = bx1 - 5.5;
							sy = by1 - 5.5;
						} else if (Math.min(bw, bh) >= 13.0) {
							sx = sx + bw * 0.36;
							sy = sy + bh * 0.36;
						}
					}
				} else if (("SHIP".equals(m.kind) || "FOUNTAIN".equals(m.kind) || "MONUMENT".equals(m.kind))
						&& sr.length >= 7) {
					sx = bx1 + 5.5;
					sy = by1 - 1.0;
				}
			} else {
				double[] ptFt = m.atFt != null ? m.atFt : (m.curveFt != null && m.curveFt.length >= 3
						? CartoGeometry.poleOfInaccessibility(m.curveFt) : buildingCentroidFt(m));
				if (ptFt == null) {
					continue;
				}
				sx = xf.toScreenX(ptFt[0]);
				sy = xf.toScreenY(ptFt[1]);
				// Nudge SQUARE / GARDEN numbered badges gently off central fountains/ponds
				if ("SQUARE".equals(m.kind) || "GARDEN".equals(m.kind)) {
					sx += 13.0;
					sy += 12.0;
				}
			}
			// Keep features whose bounding box intersects the visible frame (e.g. a pier partially clipped by zoom)
			if (sx < minX || sx > maxX || sy < minY || sy > maxY) {
				if (bx1 > bx0 && by1 > by0 && bx1 >= minX && bx0 <= maxX && by1 >= minY && by0 <= maxY) {
					sx = clamp(sx, Math.max(minX, bx0 + 8.0), Math.min(maxX, bx1 - 8.0));
					sy = clamp(sy, Math.max(minY, by0 + 8.0), Math.min(maxY, by1 - 8.0));
				} else {
					continue;
				}
			}
			out.add(new KeyEntry(num++, m.key, text, sx, sy, bx0, by0, bx1, by1));
		}
		return out;
	}

	private static double[] measureLegendBox(List<KeyEntry> entries, CartoFont font) {
		int cols = entries.size() > 11 ? 2 : 1;
		int rows = (entries.size() + cols - 1) / cols;
		double maxEntryW = 86.0;
		for (KeyEntry e : entries) {
			String line = e.number + ". " + e.label;
			maxEntryW = Math.max(maxEntryW, font.measureWidth(line, false, 9.6, 0.0));
		}
		double colW = Math.min(148.0, maxEntryW + 10.0);
		double w = 22.0 + cols * colW + (cols > 1 ? 10.0 : 0.0);
		double h = 34.0 + rows * 13.5 + 8.0;
		return new double[] {w, h};
	}

	private static void buildMarginalKeyLegend(
		DrawingList.Builder b, CartoFont font, RectBox box, List<KeyEntry> entries, Set<Integer> missingOut) {
		double x = box.x0;
		double y = box.y0;
		double w = box.x1 - box.x0;
		double h = box.y1 - box.y0;
		List<Primitive> prims = new ArrayList<>();
		prims.add(new Fill(PathData.roundedRect(x + 2.2, y + 2.6, w, h, 8.0), CartoSymbols.INK, 0.22, false));
		prims.add(new Fill(PathData.roundedRect(x, y, w, h, 8.0), CartoSymbols.CARTOUCHE_BG, 0.96, false));
		prims.add(new Stroke(PathData.roundedRect(x, y, w, h, 8.0), CartoSymbols.INK, 1.0, 1.2));
		prims.add(
				new Stroke(PathData.roundedRect(x + 4.0, y + 4.0, w - 8.0, h - 8.0, 5.5), CartoSymbols.INK, 0.50, 0.6));

		double cx = x + w * 0.5;
		prims.add(font.layoutHorizontal("KEY", false, true, cx, y + 20.0, 11.2, 2.2, Align.CENTER, 0.0,
				CartoSymbols.INK, 0, 0.0, 0.0, missingOut));
		prims.add(new Stroke(PathData.builder().moveTo(x + 14.0, y + 25.0).lineTo(x + w - 14.0, y + 25.0).build(),
				CartoSymbols.INK, 0.50, 0.65));

		int cols = entries.size() > 11 ? 2 : 1;
		int rows = (entries.size() + cols - 1) / cols;
		double colW = (w - 22.0 - (cols > 1 ? 10.0 : 0.0)) / cols;
		for (int i = 0; i < entries.size(); i++) {
			KeyEntry e = entries.get(i);
			int col = i / rows;
			int row = i % rows;
			double tx = x + 12.0 + col * (colW + 10.0);
			double ty = y + 38.5 + row * 13.5;
			String numStr = e.number + ".";
			prims.add(font.layoutHorizontal(numStr, false, true, tx, ty, 9.4, 0.0, Align.LEFT, 0.0,
					CartoSymbols.REGION_LABEL, 0, 0.0, 0.0, missingOut));
			double labelMaxW = Math.max(40.0, colW - 18.0);
			double sz = 9.4;
			double lw = font.measureWidth(e.label, false, sz, 0.0);
			if (lw > labelMaxW) {
				sz = Math.max(7.6, sz * labelMaxW / lw);
			}
			prims.add(font.layoutHorizontal(e.label, false, false, tx + 17.5, ty, sz, 0.0, Align.LEFT, 0.0,
					CartoSymbols.INK, 0, 0.0, 0.0, missingOut));
		}
		b.group("key-legend", "LEGEND", 0, "Key", prims);
	}

	private static void placeAllLabels(
		DrawingList.Builder dl, CartoFont font, CanvasTransform xf, boolean isSiteScale, List<ElementModel> visible,
		List<ElementModel> places, List<ElementModel> crossings, List<ElementModel> gates, List<ElementModel> buildings,
		List<ElementModel> piersDocks, List<ElementModel> ships, List<ElementModel> ornaments,
		Map<String, double[][]> drawnGeomFt, Map<String, double[]> symbolRadiusByKey, LabelMode labelMode,
		List<KeyEntry> legendEntries, List<RectBox> ornamentBoxes, List<RectBox> reserved,
		List<Map<String, Object>> placedLabels, List<Map<String, Object>> droppedLabels, List<Finding> findings,
		Set<Integer> missingGlyphs) {
		double minX = xf.framePx() + 6.0;
		double minY = xf.framePx() + 6.0;
		double maxX = xf.canvasWidth() - xf.framePx() - 6.0;
		double maxY = xf.canvasHeight() - xf.framePx() - 6.0;

		Set<String> keyedSet = new LinkedHashSet<>();
		if (labelMode == LabelMode.NUMBERED_KEY && !legendEntries.isEmpty()) {
			List<double[]> placedBadges = new ArrayList<>();
			for (KeyEntry ke : legendEntries) {
				keyedSet.add(ke.key);
				double bx = ke.sx;
				double by = ke.sy;
				double badgeR = 6.8;
				RectBox initBox = new RectBox(bx - badgeR - 2.0, by - badgeR - 2.0, bx + badgeR + 2.0,
						by + badgeR + 2.0);
				boolean hit = overlapsBadge(bx, by, badgeR, placedBadges) || overlapsAny(initBox, ornamentBoxes);
				if (hit) {
					boolean fixed = false;
					// First try sliding cleanly along the feature's own visible screen bounding box (e.g. piers/wharves)
					if (ke.bx1 > ke.bx0 && ke.by1 > ke.by0) {
						double cx = 0.5 * (ke.bx0 + ke.bx1);
						double cy = 0.5 * (ke.by0 + ke.by1);
						double bw = ke.bx1 - ke.bx0;
						double bh = ke.by1 - ke.by0;
						List<double[]> spinePts = new ArrayList<>();
						if (bh > bw * 1.4) {
							for (double f : new double[] {0.22, 0.35, 0.12, 0.50, 0.65, 0.78, 0.88}) {
								spinePts.add(new double[] {cx, ke.by0 + bh * f});
							}
						} else if (bw > bh * 1.4) {
							for (double f : new double[] {0.22, 0.35, 0.50, 0.65, 0.78, 0.12, 0.88}) {
								spinePts.add(new double[] {ke.bx0 + bw * f, cy});
							}
						} else {
							spinePts.add(new double[] {ke.bx1 - 5.5, ke.by0 + 5.5});
							spinePts.add(new double[] {ke.bx0 + 5.5, ke.by0 + 5.5});
							spinePts.add(new double[] {ke.bx0 + 5.5, ke.by1 - 5.5});
							spinePts.add(new double[] {cx, cy});
						}
						double bestD = Double.POSITIVE_INFINITY;
						for (double[] sp : spinePts) {
							double tx = sp[0];
							double ty = sp[1];
							if (tx < minX + badgeR || tx > maxX - badgeR || ty < minY + badgeR || ty > maxY - badgeR) {
								continue;
							}
							RectBox tb = new RectBox(tx - badgeR - 2.0, ty - badgeR - 2.0, tx + badgeR + 2.0,
									ty + badgeR + 2.0);
							if (!overlapsBadge(tx, ty, badgeR, placedBadges) && !overlapsAny(tb, ornamentBoxes)) {
								double d = StrictMath.hypot(tx - ke.sx, ty - ke.sy);
								if (d < bestD) {
									bestD = d;
									bx = tx;
									by = ty;
									fixed = true;
								}
							}
						}
					}
					if (!fixed) {
						double[][] shifts = {{0, -15}, {15, 0}, {0, 15}, {-15, 0}, {11, -11}, {11, 11}, {-11, 11},
								{-11, -11}, {0, -26}, {0, 26}, {-26, 0}, {26, 0}};
						for (double[] sh : shifts) {
							double tx = ke.sx + sh[0];
							double ty = ke.sy + sh[1];
							RectBox tb = new RectBox(tx - badgeR - 2.0, ty - badgeR - 2.0, tx + badgeR + 2.0,
									ty + badgeR + 2.0);
							if (tx >= minX + badgeR && tx <= maxX - badgeR && ty >= minY + badgeR && ty <= maxY - badgeR
									&& !overlapsBadge(tx, ty, badgeR, placedBadges)
									&& !overlapsAny(tb, ornamentBoxes)) {
								bx = tx;
								by = ty;
								break;
							}
						}
					}
				}
				placedBadges.add(new double[] {bx, by});
				String numText = Integer.toString(ke.number);
				double numSize = ke.number >= 10 ? 8.2 : 9.2;
				List<Primitive> bp = List.of(
						new Fill(PathData.circle(bx + 1.0, by + 1.2, badgeR), CartoSymbols.INK, 0.25, false),
						new Fill(PathData.circle(bx, by, badgeR), CartoSymbols.CARTOUCHE_BG, 0.98, false),
						new Stroke(PathData.circle(bx, by, badgeR), CartoSymbols.INK, 1.0, 1.05),
						font.layoutHorizontal(numText, false, true, bx, by + numSize * 0.34, numSize, 0.0, Align.CENTER,
								0.0, CartoSymbols.REGION_LABEL, 0, 0.0, 0.0, missingGlyphs));
				dl.group(ke.key + "-key", "LABEL", 1, ke.number + ". " + ke.label, bp);
				reserved.add(new RectBox(bx - badgeR - 1.5, by - badgeR - 1.5, bx + badgeR + 1.5, by + badgeR + 1.5));
				placedLabels.add(labelEntry(ke.key, ke.number + ". " + ke.label, bx, by));
			}
		}

		// On SETTLEMENT/SITE plans, reserve explicit author-pinned area labels (e.g. THE SQUARE, THE CLOSE)
		// before placing building labels so buildings pick clear opposite sides instead of covering pinned titles
		if (isSiteScale) {
			for (ElementModel m : visible) {
				if (m.kindSpec == null || keyedSet.contains(m.key) || (m.name.isBlank() && m.shortName == null)
						|| Boolean.FALSE.equals(m.label.get("show"))) {
					continue;
				}
				boolean isSettlementArea = "DISTRICT".equals(m.kind) || "PRECINCT".equals(m.kind)
						|| "SQUARE".equals(m.kind) || "GREEN".equals(m.kind) || "GARDEN".equals(m.kind)
						|| "CEMETERY".equals(m.kind) || "ORCHARD".equals(m.kind);
				if (isSettlementArea && m.label.get("at_ft") instanceof List<?> pt && pt.size() == 2
						&& pt.get(0) instanceof Number ax && pt.get(1) instanceof Number ay) {
					String rawText = m.label.get("text") instanceof String t && !t.isBlank() ? t : m.displayName();
					String text = rawText.toUpperCase(Locale.ROOT);
					double sz = m.label.get("size") instanceof Number n ? n.doubleValue() : 10.6;
					double tw = font.measureWidth(text, false, sz, 1.8);
					double lx = xf.toScreenX(ax.doubleValue());
					double ly = xf.toScreenY(ay.doubleValue());
					reserved.add(labelBox(lx, ly, tw, sz * 0.95, Align.CENTER));
				}
			}
		}

		// 1. Point & architectural feature labels in rank order (1 -> 5, tie-break by key)
		List<ElementModel> pointModels = new ArrayList<>();
		pointModels.addAll(places);
		pointModels.addAll(crossings);
		pointModels.addAll(gates);
		pointModels.addAll(buildings);
		pointModels.addAll(piersDocks);
		pointModels.addAll(ships);
		pointModels.addAll(ornaments);
		pointModels.sort(Comparator.comparingInt((ElementModel m) -> m.rank).thenComparing(m -> m.key));

		for (ElementModel m : pointModels) {
			if (keyedSet.contains(m.key)) {
				continue;
			}
			if (m.name.isBlank() && m.shortName == null) {
				continue;
			}
			if (Boolean.FALSE.equals(m.label.get("show"))) {
				continue;
			}
			String text = m.label.get("text") instanceof String t && !t.isBlank() ? t : m.displayName();
			if (text.isBlank()) {
				continue;
			}
			double[] sr = symbolRadiusByKey.get(m.key);
			if (sr == null) {
				continue;
			}
			double sx = sr[0];
			double sy = sr[1];
			double r = sr[2];
			if (sx < minX || sx > maxX || sy < minY || sy > maxY) {
				continue;
			}

			boolean isArchFeature = "BUILDING".equals(m.kind) || "GATE".equals(m.kind) || "PIER".equals(m.kind)
					|| "DOCK".equals(m.kind);
			boolean semibold = m.rank <= 1 || "CITY".equals(m.kind) || ("BUILDING".equals(m.kind) && m.rank <= 2);
			boolean italic = m.rank >= 4 || m.kindSpec.kindClass() == KindClass.CROSSING || (!isArchFeature
					&& CartoStyle.isLandmarkPictogram(CartoStyle.symbolForPlace(m.kind, m.props, m.rank)));
			if (semibold) {
				italic = false;
			}
			double size = m.label.get("size") instanceof Number n ? n.doubleValue()
					: (m.rank <= 1 ? 14.5 : m.rank == 2 ? 12.0 : m.rank == 3 ? 10.8 : 9.8);
			double track = semibold ? 0.15 : 0.0;
			double w = font.measureWidth(text, italic, size, track);
			double h = size * 0.95;

			// Explicit label.at override
			if (m.label.get("at_ft") instanceof List<?> pt && pt.size() == 2 && pt.get(0) instanceof Number lx
					&& pt.get(1) instanceof Number ly) {
				double ox = xf.toScreenX(lx.doubleValue());
				double oy = xf.toScreenY(ly.doubleValue());
				double rot = m.label.get("rotate") instanceof Number rn ? rn.doubleValue() : 0.0;
				GlyphRun run = font.layoutHorizontal(text, italic, semibold, ox, oy, size, track, Align.CENTER, rot,
						CartoSymbols.INK, CartoSymbols.HALO, 2.8, 0.9, missingGlyphs);
				dl.group(m.key + "-label", "LABEL", m.rank, text, List.of(run));
				reserved.add(new RectBox(ox - w * 0.5 - 2, oy - h, ox + w * 0.5 + 2, oy + 3));
				placedLabels.add(labelEntry(m.key, text, ox, oy));
				continue;
			}

			// 8 candidate positions around the symbol: R, NE, N, NW, L, SW, S, SE
			Object[][] candidates;
			if (sr.length >= 7) {
				// True footprint-bounds placement for buildings so wide/multi-wing roofs never self-collide
				double bx0 = sr[3];
				double by0 = sr[4];
				double bx1 = sr[5];
				double by1 = sr[6];
				double pad = 4.2;
				candidates = new Object[][] {{bx1 + pad, sy + h * 0.35, Align.LEFT},
						{bx1 + pad * 0.8, by0 - pad, Align.LEFT}, {sx, by0 - pad - 1.5, Align.CENTER},
						{bx0 - pad * 0.8, by0 - pad, Align.RIGHT}, {bx0 - pad, sy + h * 0.35, Align.RIGHT},
						{bx0 - pad * 0.8, by1 + pad + h, Align.RIGHT}, {sx, by1 + pad + h, Align.CENTER},
						{bx1 + pad * 0.8, by1 + pad + h, Align.LEFT}};
			} else {
				double gap = r + 4.0;
				candidates = new Object[][] {{sx + gap, sy + h * 0.35, Align.LEFT},
						{sx + gap * 0.8, sy - gap * 0.55, Align.LEFT}, {sx, sy - gap - 2.0, Align.CENTER},
						{sx - gap * 0.8, sy - gap * 0.55, Align.RIGHT}, {sx - gap, sy + h * 0.35, Align.RIGHT},
						{sx - gap * 0.8, sy + gap + h * 0.6, Align.RIGHT}, {sx, sy + gap + h * 0.75, Align.CENTER},
						{sx + gap * 0.8, sy + gap + h * 0.6, Align.LEFT}};
			}
			// Architectural features prefer centered-below/above; overland landmark pictograms prefer below/right; dots prefer right
			int[] order = isArchFeature ? new int[] {6, 2, 0, 4, 7, 5, 1, 3}
					: (CartoStyle.isLandmarkPictogram(CartoStyle.symbolForPlace(m.kind, m.props, m.rank))
							? new int[] {6, 0, 2, 4, 7, 5, 1, 3} : new int[] {0, 1, 2, 3, 4, 5, 6, 7});

			RectBox chosenBox = null;
			double chosenX = 0;
			double chosenY = 0;
			Align chosenAlign = Align.LEFT;
			for (int idx : order) {
				double cx = ((Number) candidates[idx][0]).doubleValue();
				double cy = ((Number) candidates[idx][1]).doubleValue();
				Align al = (Align) candidates[idx][2];
				RectBox box = labelBox(cx, cy, w, h, al);
				if (!box.inside(minX, minY, maxX, maxY)) {
					continue;
				}
				if (!overlapsAny(box, reserved)) {
					chosenBox = box;
					chosenX = cx;
					chosenY = cy;
					chosenAlign = al;
					break;
				}
			}

			if (chosenBox == null) {
				if (m.rank <= 2) {
					int idx = order[0];
					chosenX = ((Number) candidates[idx][0]).doubleValue();
					chosenY = ((Number) candidates[idx][1]).doubleValue();
					chosenAlign = (Align) candidates[idx][2];
					chosenBox = labelBox(chosenX, chosenY, w, h, chosenAlign);
					if (!m.accepts("LABEL_OVERLAP")) {
						findings.add(new Finding("LABEL_OVERLAP", Level.NOTE, List.of(m.key),
								"Rank " + m.rank + " label '" + text + "' overlapped another label or symbol.",
								"Set label.at on '" + m.key + "' or zoom with window."));
					}
				} else {
					var drop = new LinkedHashMap<String, Object>();
					drop.put("key", m.key);
					drop.put("text", text);
					droppedLabels.add(drop);
					if (!m.accepts("LABEL_DROPPED")) {
						findings.add(new Finding("LABEL_DROPPED", Level.NOTE, List.of(m.key),
								"Label '" + text + "' was dropped due to crowding.",
								"Set label.at on '" + m.key + "', raise its rank, or zoom with window."));
					}
					continue;
				}
			}

			GlyphRun run = font.layoutHorizontal(text, italic, semibold, chosenX, chosenY, size, track, chosenAlign,
					0.0, CartoSymbols.INK, CartoSymbols.HALO, 2.8, 0.9, missingGlyphs);
			dl.group(m.key + "-label", "LABEL", m.rank, text, List.of(run));
			reserved.add(chosenBox);
			placedLabels.add(labelEntry(m.key, text, chosenX, chosenY));
		}

		// 2. Area, DISTRICT, PRECINCT, SQUARE, GREEN, ORCHARD & REGION labels (spaced capitals, or water italic)
		for (ElementModel m : visible) {
			if (m.kindSpec == null || keyedSet.contains(m.key)) {
				continue;
			}
			boolean isSettlementArea = "DISTRICT".equals(m.kind) || "PRECINCT".equals(m.kind) || "SQUARE".equals(m.kind)
					|| "GREEN".equals(m.kind) || "GARDEN".equals(m.kind) || "CEMETERY".equals(m.kind)
					|| "ORCHARD".equals(m.kind);
			boolean isCivicSpace = "SQUARE".equals(m.kind) || "GREEN".equals(m.kind) || "GARDEN".equals(m.kind)
					|| "PRECINCT".equals(m.kind) || "CEMETERY".equals(m.kind);
			boolean isAreaLabel = !"BORDER".equals(m.kind) && (m.kindSpec.kindClass() == KindClass.COVER
					|| m.kindSpec.kindClass() == KindClass.RELIEF || m.kindSpec.kindClass() == KindClass.NAME_ONLY
					|| "LAKE".equals(m.kind) || "ISLAND".equals(m.kind) || isSettlementArea);
			if (!isAreaLabel || (m.name.isBlank() && m.shortName == null)
					|| Boolean.FALSE.equals(m.label.get("show"))) {
				continue;
			}
			String rawText = m.label.get("text") instanceof String t && !t.isBlank() ? t : m.displayName();
			if (rawText.isBlank()) {
				continue;
			}
			boolean isWater = "LAKE".equals(m.kind) || Boolean.TRUE.equals(m.props.get("water"));
			String text = isWater ? rawText : rawText.toUpperCase(Locale.ROOT);
			boolean explicitSize = m.label.get("size") instanceof Number;
			double size = explicitSize ? ((Number) m.label.get("size")).doubleValue()
					: (isWater ? 12.0 : isSettlementArea ? 10.6 : 11.5);
			double track = isWater ? 0.6 : isSettlementArea ? 1.8 : 2.2;
			int color = isWater ? CartoSymbols.WATER_LABEL : ("FOREST".equals(m.kind) || "MARSH".equals(m.kind)
					|| "ORCHARD".equals(m.kind) || "GREEN".equals(m.kind) || "GARDEN".equals(m.kind)
							? CartoSymbols.FOREST_LABEL
							: "JUNGLE".equals(m.kind) ? CartoStyle.JUNGLE_LABEL : "DESERT".equals(m.kind)
									? CartoStyle.DESERT_LABEL
									: "SAVANNAH".equals(m.kind) ? CartoStyle.SAVANNAH_LABEL
											: "STEPPE".equals(m.kind) ? CartoStyle.STEPPE_LABEL
													: "BADLANDS".equals(m.kind) ? CartoStyle.BADLANDS_LABEL
															: "ASHLAND".equals(m.kind) ? CartoStyle.ASHLAND_LABEL
																	: "TUNDRA".equals(m.kind) ? CartoStyle.TUNDRA_LABEL
																			: "GLACIER".equals(m.kind)
																					? CartoStyle.GLACIER_LABEL
																					: CartoSymbols.REGION_LABEL);
			double rot = m.label.get("rotate") instanceof Number rn ? rn.doubleValue() : 0.0;

			double lx;
			double ly;
			boolean explicitAt = false;
			double[] polyScreenBounds = null;
			if (m.label.get("at_ft") instanceof List<?> pt && pt.size() == 2 && pt.get(0) instanceof Number ax
					&& pt.get(1) instanceof Number ay) {
				lx = xf.toScreenX(ax.doubleValue());
				ly = xf.toScreenY(ay.doubleValue());
				explicitAt = true;
			} else if (m.atFt != null) {
				lx = xf.toScreenX(m.atFt[0]);
				ly = xf.toScreenY(m.atFt[1]);
			} else {
				double[][] poly = (m.curveFt != null && m.curveFt.length >= 3) ? m.curveFt
						: drawnGeomFt.getOrDefault(m.key, m.curveFt);
				if (poly == null || poly.length < 3) {
					continue;
				}
				double[] bbFt = CartoGeometry.boundingBox(poly);
				double polyW = (bbFt[2] - bbFt[0]) / xf.feetPerRefPx();
				double polyH = (bbFt[3] - bbFt[1]) / xf.feetPerRefPx();
				double textW = font.measureWidth(text, isWater, size, track);
				double baseMinSpan = Math.min(textW * 0.60, 48.0);
				if (Math.max(polyW, polyH) < baseMinSpan) {
					if (isCivicSpace && Math.max(polyW, polyH) >= 12.0) {
						if (!explicitSize) {
							size = 9.0;
							track = 1.0;
						}
					} else {
						if (isSettlementArea) {
							recordDroppedAreaLabel(m, rawText, droppedLabels, findings,
									"Label '" + rawText + "' was dropped because the area is too small at this scale.");
						}
						continue;
					}
				}
				double[] pole = CartoGeometry.poleOfInaccessibility(poly);
				lx = xf.toScreenX(pole[0]);
				ly = xf.toScreenY(pole[1]);
				polyScreenBounds = new double[] {xf.toScreenX(bbFt[0]), xf.toScreenY(bbFt[3]), xf.toScreenX(bbFt[2]),
						xf.toScreenY(bbFt[1])};
			}
			if (lx < minX || lx > maxX || ly < minY || ly > maxY) {
				continue;
			}
			if (!explicitAt && m.atFt == null) {
				double tw = font.measureWidth(text, isWater, size, track);
				if (maxX - minX > tw + 8.0) {
					lx = clamp(lx, minX + tw * 0.5 + 4.0, maxX - tw * 0.5 - 4.0);
				}
				if (maxY - minY > size + 8.0) {
					ly = clamp(ly, minY + size + 2.0, maxY - 4.0);
				}
				RectBox areaBox = labelBox(lx, ly, tw, size * 0.95, Align.CENTER);
				if (overlapsAny(areaBox, reserved)) {
					RectBox altBox = null;
					if (isSettlementArea && polyScreenBounds != null) {
						if (isCivicSpace && !explicitSize && size > 9.0) {
							size = 9.0;
							track = 1.0;
							tw = font.measureWidth(text, isWater, size, track);
						}
						double bx0 = polyScreenBounds[0];
						double by0 = polyScreenBounds[1];
						double bx1 = polyScreenBounds[2];
						double by1 = polyScreenBounds[3];
						double h = size * 0.95;
						double spanY = Math.max(12.0, by1 - by0);
						double[][] cands = {{lx, ly}, {lx, by0 + spanY * 0.25 + h * 0.35},
								{lx, by0 + spanY * 0.75 + h * 0.35}, {lx, by0 + h + 2.0}, {lx, by1 - 2.0},
								{lx, by0 - 3.5}, {lx, by1 + h + 3.5}, {0.5 * (bx0 + bx1) - tw * 0.35, ly},
								{0.5 * (bx0 + bx1) + tw * 0.35, ly}};
						for (double[] c : cands) {
							double cx = (maxX - minX > tw + 8.0)
									? clamp(c[0], minX + tw * 0.5 + 4.0, maxX - tw * 0.5 - 4.0) : c[0];
							double cy = (maxY - minY > size + 8.0) ? clamp(c[1], minY + size + 2.0, maxY - 4.0) : c[1];
							RectBox candBox = labelBox(cx, cy, tw, h, Align.CENTER);
							if (candBox.inside(minX, minY, maxX, maxY) && !overlapsAny(candBox, reserved)) {
								altBox = candBox;
								lx = cx;
								ly = cy;
								break;
							}
						}
					}
					if (altBox == null) {
						if (isSettlementArea) {
							recordDroppedAreaLabel(m, rawText, droppedLabels, findings,
									"Label '" + rawText + "' was dropped due to crowding.");
						}
						continue;
					}
					areaBox = altBox;
				}
				reserved.add(areaBox);
			}
			GlyphRun run = font.layoutHorizontal(text, isWater, false, lx, ly, size, track, Align.CENTER, rot, color,
					CartoSymbols.HALO, 3.0, 0.9, missingGlyphs);
			dl.group(m.key + "-label", "LABEL", m.rank, rawText, List.of(run));
			placedLabels.add(labelEntry(m.key, rawText, lx, ly));
		}

		// 3. Curved line labels (rivers, named roads, tracks, streets, sea lanes & political borders)
		for (ElementModel m : visible) {
			if (!List.of("RIVER", "ROAD", "TRACK", "STREET", "SEA_LANE", "BORDER").contains(m.kind)) {
				continue;
			}
			if ((m.name.isBlank() && m.shortName == null) || Boolean.FALSE.equals(m.label.get("show"))) {
				continue;
			}
			String rawText = m.label.get("text") instanceof String t && !t.isBlank() ? t : m.displayName();
			double[][] ptsFt = drawnGeomFt.getOrDefault(m.key, m.curveFt);
			if (rawText.isBlank() || ptsFt == null || ptsFt.length < 2) {
				continue;
			}
			double[][] scPts = xf.toScreen(ptsFt);
			double lenPx = CartoGeometry.polylineLength(scPts, false);
			boolean water = "RIVER".equals(m.kind) || "SEA_LANE".equals(m.kind);
			boolean isBorder = "BORDER".equals(m.kind);
			boolean isStreet = "STREET".equals(m.kind);
			String text = isBorder ? rawText.toUpperCase(Locale.ROOT) : rawText;
			double size = m.label.get("size") instanceof Number n ? n.doubleValue()
					: (water ? 11.2 : isBorder ? 8.8 : isStreet ? 9.2 : 9.8);
			double track = isBorder ? 1.6 : 0.35;
			double w = font.measureWidth(text, true, size, track);
			if (lenPx < w + (isStreet ? 6.0 : 16.0)) {
				continue;
			}
			double along = m.label.get("along") instanceof Number n ? n.doubleValue()
					: pickStraightestFraction(scPts, w, size, reserved);
			if (isSiteScale) {
				along = clampLineLabelInsideFrame(scPts, lenPx, w, along, minX + 6.0, minY + 6.0, maxX - 6.0,
						maxY - 6.0);
			}
			int color = water ? CartoSymbols.WATER_LABEL
					: isBorder ? CartoStyle.borderColor(m.props.get("color") instanceof String s ? s : null)
							: isStreet ? CartoSymbols.INK : CartoSymbols.ROAD_LABEL;
			boolean wideRiver = "RIVER".equals(m.kind) && m.props.get("width_ft") instanceof Number wn
					&& (wn.doubleValue() / xf.feetPerRefPx()) > 12.0;
			double normalOff = wideRiver ? 3.5 : water ? -6.5 : isBorder ? -6.5 : isStreet ? -4.5 : 10.0;
			GlyphRun run = font.layoutAlongPolyline(text, true, false, scPts, along, normalOff, size, track, color,
					CartoSymbols.HALO, 2.5, 0.88, missingGlyphs);
			dl.group(m.key + "-label", "LABEL", m.rank, rawText, List.of(run));
			double[] mid = CartoGeometry.pointAtFraction(scPts, along);
			reserved.add(new RectBox(mid[0] - w * 0.45, mid[1] - size * 0.65, mid[0] + w * 0.45, mid[1] + size * 0.65));
			placedLabels.add(labelEntry(m.key, rawText, mid[0], mid[1]));
		}
	}

	private static boolean overlapsBadge(double x, double y, double r, List<double[]> existing) {
		double minDist = r * 2.15;
		for (double[] p : existing) {
			if (StrictMath.hypot(x - p[0], y - p[1]) < minDist) {
				return true;
			}
		}
		return false;
	}

	private static double clampLineLabelInsideFrame(
		double[][] scPts, double lenPx, double textW, double desiredAlong, double minX, double minY, double maxX,
		double maxY) {
		if (lenPx <= 1e-3) {
			return desiredAlong;
		}
		double halfSpan = Math.min(0.42, (textW * 0.56) / lenPx);
		if (lineSpanInside(scPts, desiredAlong, halfSpan, minX, minY, maxX, maxY)) {
			return desiredAlong;
		}
		// Search outward from desiredAlong in small steps to find the closest fraction keeping the label in-frame
		for (int step = 1; step <= 40; step++) {
			double d = step * 0.02;
			double fLo = desiredAlong - d;
			if (fLo >= halfSpan && fLo <= 1.0 - halfSpan
					&& lineSpanInside(scPts, fLo, halfSpan, minX, minY, maxX, maxY)) {
				return fLo;
			}
			double fHi = desiredAlong + d;
			if (fHi >= halfSpan && fHi <= 1.0 - halfSpan
					&& lineSpanInside(scPts, fHi, halfSpan, minX, minY, maxX, maxY)) {
				return fHi;
			}
		}
		return desiredAlong;
	}

	private static boolean lineSpanInside(
		double[][] scPts, double f, double halfSpan, double minX, double minY, double maxX, double maxY) {
		for (double u : new double[] {Math.max(0.0, f - halfSpan), f, Math.min(1.0, f + halfSpan)}) {
			double[] p = CartoGeometry.pointAtFraction(scPts, u);
			if (p[0] < minX || p[0] > maxX || p[1] < minY || p[1] > maxY) {
				return false;
			}
		}
		return true;
	}

	private static void recordDroppedAreaLabel(
		ElementModel m, String text, List<Map<String, Object>> droppedLabels, List<Finding> findings, String message) {
		var drop = new LinkedHashMap<String, Object>();
		drop.put("key", m.key);
		drop.put("text", text);
		droppedLabels.add(drop);
		if (!m.accepts("LABEL_DROPPED")) {
			findings.add(new Finding("LABEL_DROPPED", Level.NOTE, List.of(m.key), message,
					"Set label.at on '" + m.key + "' or zoom with window."));
		}
	}

	private static double pickStraightestFraction(
		double[][] scPts, double textWidthPx, double fontSize, List<RectBox> reserved) {
		double total = CartoGeometry.polylineLength(scPts, false);
		if (total <= textWidthPx + 8.0) {
			return 0.5;
		}
		double halfSpan = (textWidthPx * 0.58) / total;
		double lo = Math.min(0.45, Math.max(0.14, halfSpan + 0.05));
		double hi = Math.max(0.55, Math.min(0.86, 1.0 - halfSpan - 0.05));
		double bestFrac = 0.5;
		double bestScore = Double.POSITIVE_INFINITY;
		int samples = 24;
		for (int i = 0; i <= samples; i++) {
			double f = lo + (hi - lo) * (i / (double) samples);
			double[][] spanPts = new double[5][];
			for (int k = 0; k < 5; k++) {
				double fk = Math.max(0.0, Math.min(1.0, f + ((k - 2) * 0.5) * halfSpan));
				spanPts[k] = CartoGeometry.pointAtFraction(scPts, fk);
			}
			double chord = StrictMath.hypot(spanPts[4][0] - spanPts[0][0], spanPts[4][1] - spanPts[0][1]);
			double maxDev = 0.0;
			if (chord > 1e-3) {
				for (int k = 1; k <= 3; k++) {
					maxDev = Math.max(maxDev, CartoGeometry.pointToSegmentDist(spanPts[k][0], spanPts[k][1],
							spanPts[0][0], spanPts[0][1], spanPts[4][0], spanPts[4][1]) / chord);
				}
			} else {
				maxDev = 2.0;
			}
			// Penalize sharp local bends along consecutive sub-chords so labels prefer gentle reaches
			double maxTurn = 0.0;
			for (int k = 0; k < 3; k++) {
				double a0 = StrictMath.atan2(spanPts[k + 1][1] - spanPts[k][1], spanPts[k + 1][0] - spanPts[k][0]);
				double a1 = StrictMath.atan2(spanPts[k + 2][1] - spanPts[k + 1][1],
						spanPts[k + 2][0] - spanPts[k + 1][0]);
				double d = Math.abs(a1 - a0);
				if (d > StrictMath.PI) {
					d = 2.0 * StrictMath.PI - d;
				}
				maxTurn = Math.max(maxTurn, d);
			}
			int hits = 0;
			double pad = fontSize * 0.65;
			for (double[] s : spanPts) {
				RectBox probe = new RectBox(s[0] - pad, s[1] - pad, s[0] + pad, s[1] + pad);
				if (overlapsAny(probe, reserved)) {
					hits++;
				}
			}
			double score = hits * 12.0 + maxDev * 2.5 + maxTurn * 1.4;
			if (score < bestScore) {
				bestScore = score;
				bestFrac = f;
			}
		}
		return bestFrac;
	}

	// =========================================================================
	// Cartouche, Scale Bar & Ornate Celestial Compass Rose
	// =========================================================================

	private static void renderOverviewOverlays(
		DrawingList.Builder dl, CartoFont font, CanvasTransform xf, WorldTileOverview.OverviewSpec spec,
		List<RectBox> ornamentBoxes, List<RectBox> reservedBoxes, Set<Integer> missingOut) {
		// 1. Uncharted Terra Incognita quadrants (masks any bleed into unmapped quadrants with aged parchment & hatch)
		if (!spec.unchartedRectsFt().isEmpty()) {
			List<Primitive> unchPrims = new ArrayList<>();
			for (ExtentFt u : spec.unchartedRectsFt()) {
				double x0 = xf.toScreenX(u.west());
				double y0 = xf.toScreenY(u.north());
				double x1 = xf.toScreenX(u.east());
				double y1 = xf.toScreenY(u.south());
				double w = x1 - x0;
				double h = y1 - y0;
				if (w < 2.0 || h < 2.0) {
					continue;
				}
				unchPrims.add(new Fill(PathData.rect(x0, y0, w, h), 0xe1d5bb, 0.97, false));
				// Subtle diagonal surveyor hatch lines clipped strictly to [x0..x1, y0..y1]
				PathData.Builder hatch = PathData.builder();
				double step = 14.0;
				for (double d = -h; d <= w + h; d += step) {
					double sx = x0 + d;
					double sy = y0;
					double ex = sx - h;
					double ey = y1;
					double[] cl = clipSegmentToRect(sx, sy, ex, ey, x0 + 1.5, y0 + 1.5, x1 - 1.5, y1 - 1.5);
					if (cl != null) {
						hatch.moveTo(cl[0], cl[1]).lineTo(cl[2], cl[3]);
					}
				}
				unchPrims.add(new Stroke(hatch.build(), CartoSymbols.SUBTITLE_INK, 0.16, 0.65));
				unchPrims.add(new Stroke(PathData.rect(x0, y0, w, h), CartoSymbols.SUBTITLE_INK, 0.48, 1.0,
						new double[] {6.0, 4.5}));

				// Place subtle italic "Uncharted Lands" caption if clear of corner ornaments
				double cx = 0.5 * (x0 + x1);
				double cy = 0.5 * (y0 + y1);
				RectBox textBox = new RectBox(cx - 65.0, cy - 12.0, cx + 65.0, cy + 12.0);
				if (w >= 130.0 && h >= 60.0 && !overlapsAny(textBox, ornamentBoxes)) {
					unchPrims.add(font.layoutHorizontal("Uncharted Lands", true, false, cx, cy + 4.0, 12.5, 0.8,
							Align.CENTER, 0.0, CartoSymbols.SUBTITLE_INK, 0xe1d5bb, 2.4, 0.72, missingOut));
				}
			}
			if (!unchPrims.isEmpty()) {
				dl.group("uncharted-tiles", "UNCHARTED", 0, "Uncharted Lands", unchPrims);
			}
		}

		// 2. Subtle dashed surveyor seam lines & tile corner captions across stitched regional tiles
		if (spec.showTileGrid() && spec.tiles().size() >= 2) {
			List<Primitive> gridPrims = new ArrayList<>();
			for (int i = 0; i < spec.tiles().size(); i++) {
				WorldTileOverview.TilePlacement t = spec.tiles().get(i);
				ExtentFt we = t.worldExtentFt();
				double x0 = xf.toScreenX(we.west());
				double y0 = xf.toScreenY(we.north());
				double x1 = xf.toScreenX(we.east());
				double y1 = xf.toScreenY(we.south());
				gridPrims.add(new Stroke(PathData.rect(x0, y0, x1 - x0, y1 - y0), CartoSymbols.SUBTITLE_INK, 0.28, 0.85,
						new double[] {7.0, 5.5}));
				// Small unobtrusive tile index/title caption tucked inside first clear corner of the tile
				String caption = t.title();
				double capW = font.measureWidth(caption, true, 8.8, 0.3);
				if ((x1 - x0) >= capW + 24.0 && (y1 - y0) >= 28.0) {
					Object[][] cornerCands = {{x0 + 8.0, y0 + 14.0, Align.LEFT}, {x1 - 8.0, y0 + 14.0, Align.RIGHT},
							{x0 + 8.0, y1 - 7.0, Align.LEFT}, {x1 - 8.0, y1 - 7.0, Align.RIGHT}};
					for (Object[] cand : cornerCands) {
						double cx = (double) cand[0];
						double cy = (double) cand[1];
						Align al = (Align) cand[2];
						RectBox capBox = labelBox(cx, cy, capW, 9.0, al);
						if (!overlapsAny(capBox, ornamentBoxes) && !overlapsAny(capBox, reservedBoxes)) {
							gridPrims.add(font.layoutHorizontal(caption, true, false, cx, cy, 8.8, 0.3, al, 0.0,
									CartoSymbols.SUBTITLE_INK, CartoSymbols.HALO, 2.0, 0.72, missingOut));
							reservedBoxes.add(capBox);
							break;
						}
					}
				}
			}
			if (!gridPrims.isEmpty()) {
				dl.group("tile-grid", "TILE_GRID", 0, "World Tiles", gridPrims);
			}
		}
	}

	private static double[] clipSegmentToRect(
		double x0, double y0, double x1, double y1, double minX, double minY, double maxX, double maxY) {
		double dx = x1 - x0, dy = y1 - y0;
		double t0 = 0.0, t1 = 1.0;
		double[] p = {-dx, dx, -dy, dy};
		double[] q = {x0 - minX, maxX - x0, y0 - minY, maxY - y0};
		for (int i = 0; i < 4; i++) {
			if (Math.abs(p[i]) < 1e-9) {
				if (q[i] < 0.0) {
					return null;
				}
			} else {
				double r = q[i] / p[i];
				if (p[i] < 0.0) {
					if (r > t1) {
						return null;
					}
					if (r > t0) {
						t0 = r;
					}
				} else {
					if (r < t0) {
						return null;
					}
					if (r < t1) {
						t1 = r;
					}
				}
			}
		}
		return t0 <= t1 ? new double[] {x0 + t0 * dx, y0 + t0 * dy, x0 + t1 * dx, y0 + t1 * dy} : null;
	}

	private static RectBox placeCornerOrnament(
		String posSpec, double w, double h, CanvasTransform xf, List<double[]> placeScreenPts, SeaGeometry sea,
		WorldTileOverview.OverviewSpec overviewSpec, List<RectBox> existing, boolean preferSea) {
		double fr = xf.framePx() + 14.0;
		double cw = xf.canvasWidth();
		double ch = xf.canvasHeight();

		if (posSpec != null && posSpec.trim().startsWith("{")) {
			Map<String, Object> obj = se.hirt.mcp.rpg.protocol.Json.readMap(posSpec);
			if (obj.get("at") instanceof List<?> pt && pt.size() == 2 && pt.get(0) instanceof Number x
					&& pt.get(1) instanceof Number y) {
				double sx = xf.toScreenX(x.doubleValue());
				double sy = xf.toScreenY(y.doubleValue());
				return new RectBox(sx - w * 0.5, sy - h * 0.5, sx + w * 0.5, sy + h * 0.5);
			}
		}

		String norm = posSpec == null ? "AUTO" : posSpec.trim().toUpperCase(Locale.ROOT);
		if (!"AUTO".equals(norm)) {
			return namedPositionBox(norm, w, h, fr, cw, ch);
		}

		// AUTO: score the 4 corners by place hits, overlap with existing ornaments, uncharted quadrants, and land vs sea
		List<String> corners = preferSea ? List.of("BOTTOM_LEFT", "BOTTOM_RIGHT", "TOP_LEFT", "TOP_RIGHT")
				: List.of("TOP_RIGHT", "TOP_LEFT", "BOTTOM_RIGHT", "BOTTOM_LEFT");
		RectBox bestBox = namedPositionBox(corners.get(0), w, h, fr, cw, ch);
		double bestScore = Double.POSITIVE_INFINITY;
		for (String c : corners) {
			RectBox box = namedPositionBox(c, w, h, fr, cw, ch);
			double score = 0.0;
			if (overlapsAny(box, existing)) {
				score += 10_000.0;
			}
			for (double[] pt : placeScreenPts) {
				if (pt[0] >= box.x0 - 12 && pt[0] <= box.x1 + 12 && pt[1] >= box.y0 - 12 && pt[1] <= box.y1 + 12) {
					score += 500.0;
				}
			}
			// Sample 9 grid points inside box for sea / uncharted vs mapped land preference
			int landHits = 0;
			int unchartedHits = 0;
			for (int iy = 0; iy < 3; iy++) {
				double sy = box.y0 + (box.y1 - box.y0) * (0.2 + 0.3 * iy);
				for (int ix = 0; ix < 3; ix++) {
					double sx = box.x0 + (box.x1 - box.x0) * (0.2 + 0.3 * ix);
					double wx = xf.fromScreenX(sx);
					double wy = xf.fromScreenY(sy);
					if (overviewSpec != null && overviewSpec.isUncharted(wx, wy)) {
						unchartedHits++;
					} else if (!sea.isSea(wx, wy)) {
						landHits++;
					}
				}
			}
			score += landHits * (preferSea ? 18.0 : 8.0) - unchartedHits * 4.0;
			if (score < bestScore) {
				bestScore = score;
				bestBox = box;
			}
		}
		return bestBox;
	}

	private static RectBox namedPositionBox(String pos, double w, double h, double fr, double cw, double ch) {
		return switch (pos) {
		case "TOP_LEFT" -> new RectBox(fr, fr, fr + w, fr + h);
		case "TOP" -> new RectBox((cw - w) * 0.5, fr, (cw + w) * 0.5, fr + h);
		case "TOP_RIGHT" -> new RectBox(cw - fr - w, fr, cw - fr, fr + h);
		case "LEFT" -> new RectBox(fr, (ch - h) * 0.5, fr + w, (ch + h) * 0.5);
		case "RIGHT" -> new RectBox(cw - fr - w, (ch - h) * 0.5, cw - fr, (ch + h) * 0.5);
		case "BOTTOM_LEFT" -> new RectBox(fr, ch - fr - h, fr + w, ch - fr);
		case "BOTTOM" -> new RectBox((cw - w) * 0.5, ch - fr - h, (cw + w) * 0.5, ch - fr);
		default -> new RectBox(cw - fr - w, ch - fr - h, cw - fr, ch - fr); // BOTTOM_RIGHT
		};
	}

	private static void buildCartouche(
		DrawingList.Builder b, CartoFont font, double x, double y, double w, double h, String title, String subtitle,
		ScaleBarSpec embeddedScale, Set<Integer> missingOut) {
		List<Primitive> prims = new ArrayList<>();
		prims.add(new Fill(PathData.roundedRect(x + 2.5, y + 3.0, w, h, 9.0), CartoSymbols.INK, 0.22, false));
		prims.add(new Fill(PathData.roundedRect(x, y, w, h, 9.0), CartoSymbols.CARTOUCHE_BG, 0.96, false));
		prims.add(new Stroke(PathData.roundedRect(x, y, w, h, 9.0), CartoSymbols.INK, 1.0, 1.25));
		prims.add(new Stroke(PathData.roundedRect(x + 4.5, y + 4.5, w - 9.0, h - 9.0, 6.0), CartoSymbols.INK, 0.55,
				0.65));

		double cx = x + w * 0.5;
		double titleSize = 19.5;
		double tw = font.measureWidth(title, false, titleSize, 0.7);
		if (tw > w - 28.0) {
			titleSize = Math.max(12.0, titleSize * (w - 28.0) / tw);
		}
		prims.add(font.layoutHorizontal(title, false, true, cx, y + 30.0, titleSize, 0.7, Align.CENTER, 0.0,
				CartoSymbols.INK, 0, 0.0, 0.0, missingOut));
		if (subtitle != null && !subtitle.isBlank()) {
			double subSize = 10.5;
			double sw = font.measureWidth(subtitle, true, subSize, 0.35);
			if (sw > w - 28.0) {
				subSize = Math.max(8.5, subSize * (w - 28.0) / sw);
			}
			prims.add(font.layoutHorizontal(subtitle, true, false, cx, y + 48.0, subSize, 0.35, Align.CENTER, 0.0,
					CartoSymbols.SUBTITLE_INK, 0, 0.0, 0.0, missingOut));
		}
		if (embeddedScale != null) {
			double bw = Math.min(w - 54.0, embeddedScale.widthPx());
			double bx = cx - bw * 0.5;
			double by = y + h - 18.0;
			double half = bw * 0.5;
			prims.add(new Fill(PathData.rect(bx, by, half, 4.5), CartoSymbols.INK, 1.0, false));
			prims.add(new Fill(PathData.rect(bx + half, by, half, 4.5), CartoSymbols.CARTOUCHE_BG, 1.0, false));
			prims.add(new Stroke(PathData.rect(bx, by, bw, 4.5), CartoSymbols.INK, 1.0, 0.8));
			prims.add(font.layoutHorizontal("0", false, false, bx, by - 4.0, 9.2, 0.0, Align.CENTER, 0.0,
					CartoSymbols.INK, 0, 0.0, 0.0, missingOut));
			prims.add(font.layoutHorizontal(embeddedScale.label(), false, false, bx + bw, by - 4.0, 9.2, 0.0,
					Align.CENTER, 0.0, CartoSymbols.INK, 0, 0.0, 0.0, missingOut));
		}
		b.group("title-cartouche", "TITLE", 0, title, prims);
	}

	private static void buildStandaloneScaleBar(
		DrawingList.Builder b, CartoFont font, RectBox box, ScaleBarSpec spec, Set<Integer> missingOut) {
		double w = box.x1 - box.x0;
		double h = box.y1 - box.y0;
		double bw = spec.widthPx();
		double bx = box.x0 + (w - bw) * 0.5;
		double by = box.y0 + h - 11.0;
		List<Primitive> prims = new ArrayList<>();
		prims.add(new Fill(PathData.roundedRect(box.x0, box.y0, w, h, 6.0), CartoSymbols.CARTOUCHE_BG, 0.92, false));
		prims.add(new Stroke(PathData.roundedRect(box.x0, box.y0, w, h, 6.0), CartoSymbols.INK, 0.85, 0.9));
		prims.add(new Fill(PathData.rect(bx, by, bw * 0.5, 4.5), CartoSymbols.INK, 1.0, false));
		prims.add(new Fill(PathData.rect(bx + bw * 0.5, by, bw * 0.5, 4.5), CartoSymbols.CARTOUCHE_BG, 1.0, false));
		prims.add(new Stroke(PathData.rect(bx, by, bw, 4.5), CartoSymbols.INK, 1.0, 0.8));
		prims.add(font.layoutHorizontal("0", false, false, bx, by - 4.0, 9.2, 0.0, Align.CENTER, 0.0, CartoSymbols.INK,
				0, 0.0, 0.0, missingOut));
		prims.add(font.layoutHorizontal(spec.label(), false, false, bx + bw, by - 4.0, 9.2, 0.0, Align.CENTER, 0.0,
				CartoSymbols.INK, 0, 0.0, 0.0, missingOut));
		b.group("scale-bar", "SCALE_BAR", 0, spec.label(), prims);
	}

	private static void buildOrnateCompass(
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

	// =========================================================================
	// Small Geometry & Filter Helpers
	// =========================================================================

	private static boolean isElementVisible(ElementModel m, String audience, Integer asOfDay) {
		if ("PLAYER".equals(audience) && "GM_ONLY".equals(m.visibility)) {
			return false;
		}
		if (!m.existedAsOf) {
			return false;
		}
		String st = m.status;
		if ("PLANNED".equals(st) || "GONE".equals(st)) {
			return false;
		}
		if (asOfDay != null) {
			Integer since = m.sinceDay;
			Integer until = m.untilDay;
			if (since != null && asOfDay < since) {
				return false;
			}
			if (until != null && asOfDay >= until) {
				return false;
			}
		}
		return true;
	}

	private static boolean isClearedForFeature(
		double xFt, double yFt, double ftPerPx, List<Clearing> clearings, List<double[][]> rivers,
		List<double[][]> roads) {
		for (Clearing cl : clearings) {
			double dPx = StrictMath.hypot(xFt - cl.xFt, yFt - cl.yFt) / ftPerPx;
			if (dPx < cl.radiusPx) {
				return true;
			}
		}
		for (double[][] rv : rivers) {
			if (CartoGeometry.distanceToPolyline(xFt, yFt, rv, false) < 8.5 * ftPerPx) {
				return true;
			}
		}
		for (double[][] rd : roads) {
			if (CartoGeometry.distanceToPolyline(xFt, yFt, rd, false) < 7.5 * ftPerPx) {
				return true;
			}
		}
		return false;
	}

	private static boolean isInLakeWater(
		double xFt, double yFt, List<double[][]> lakes, List<double[][]> lakeIslands, double rimMarginFt) {
		for (double[][] isl : lakeIslands) {
			if (CartoGeometry.pointInPolygon(xFt, yFt, isl)) {
				return false;
			}
		}
		for (double[][] lk : lakes) {
			if (CartoGeometry.pointInPolygon(xFt, yFt, lk)) {
				return true;
			}
			if (rimMarginFt > 0.0 && CartoGeometry.distanceToPolyline(xFt, yFt, lk, true) < rimMarginFt) {
				return true;
			}
		}
		return false;
	}

	private static double[][] offsetAwayFromPolygon(double[][] polyFt, double distFt) {
		double[][] plus = CartoGeometry.offsetPolyline(polyFt, distFt, true);
		double[][] minus = CartoGeometry.offsetPolyline(polyFt, -distFt, true);
		int plusOut = 0;
		int minusOut = 0;
		int step = Math.max(1, polyFt.length / 16);
		for (int i = 0; i < polyFt.length; i += step) {
			if (!CartoGeometry.pointInPolygon(plus[i][0], plus[i][1], polyFt)) {
				plusOut++;
			}
			if (!CartoGeometry.pointInPolygon(minus[i][0], minus[i][1], polyFt)) {
				minusOut++;
			}
		}
		return plusOut >= minusOut ? plus : minus;
	}

	private static void addLakeClippedWaterline(
		List<Primitive> lakePrims, double[][] offFt, double[][] lakePoly, List<double[][]> lakeIslands,
		double targetDistFt, CanvasTransform xf, double opacity, double[] dash) {
		double minSafe = targetDistFt * 0.48;
		List<double[]> seg = new ArrayList<>();
		int n = offFt.length;
		for (int i = 0; i <= n; i++) {
			double[] pt = offFt[i % n];
			boolean ok = CartoGeometry.pointInPolygon(pt[0], pt[1], lakePoly)
					&& CartoGeometry.distanceToPolyline(pt[0], pt[1], lakePoly, true) >= minSafe;
			if (ok) {
				for (double[][] isl : lakeIslands) {
					if (CartoGeometry.pointInPolygon(pt[0], pt[1], isl)
							|| CartoGeometry.distanceToPolyline(pt[0], pt[1], isl, true) < minSafe) {
						ok = false;
						break;
					}
				}
			}
			if (ok) {
				seg.add(pt);
			} else {
				if (seg.size() >= 2) {
					lakePrims.add(new Stroke(PathData.polyline(xf.toScreen(seg.toArray(double[][]::new)), false),
							CartoSymbols.WAVE_INK, opacity, 0.68, dash));
				}
				seg.clear();
			}
		}
		if (seg.size() >= 2) {
			lakePrims.add(new Stroke(PathData.polyline(xf.toScreen(seg.toArray(double[][]::new)), false),
					CartoSymbols.WAVE_INK, opacity, 0.68, dash));
		}
	}

	private static double[] resolveLandHasVisible(ElementModel coast, ResolvedSheet rs, ExtentFt fallback) {
		if (coast.props.get("land_has_ft") instanceof List<?> pt && pt.size() == 2 && pt.get(0) instanceof Number x
				&& pt.get(1) instanceof Number y) {
			return new double[] {x.doubleValue(), y.doubleValue()};
		}
		if (coast.props.get("land_has") instanceof String key) {
			ElementModel target = rs.byKey.get(key);
			if (target != null && target.atFt != null) {
				return target.atFt;
			}
		}
		return new double[] {0.5 * (fallback.west() + fallback.east()), 0.5 * (fallback.south() + fallback.north())};
	}

	private static boolean intersectsView(double[][] polyFt, ExtentFt view) {
		double[] bb = CartoGeometry.boundingBox(polyFt);
		return bb[2] >= view.west() && bb[0] <= view.east() && bb[3] >= view.south() && bb[1] <= view.north();
	}

	/**
	 * Nudges closed cover/relief vertices that already sit on the sheet boundary slightly past the
	 * extent so roughening and spline rounding bleed cleanly under the opaque map frame (Layer 12)
	 * without leaving thin background slivers along the border.
	 */
	private static double[][] bleedBoundaryEdgesPastExtent(double[][] pts, ExtentFt ext) {
		double tolX = ext.width() * 0.008;
		double tolY = ext.height() * 0.008;
		double bleedX = ext.width() * 0.08;
		double bleedY = ext.height() * 0.08;
		double[][] out = new double[pts.length][2];
		for (int i = 0; i < pts.length; i++) {
			double x = pts[i][0];
			double y = pts[i][1];
			if (Math.abs(x - ext.west()) <= tolX) {
				x = ext.west() - bleedX;
			} else if (Math.abs(x - ext.east()) <= tolX) {
				x = ext.east() + bleedX;
			}
			if (Math.abs(y - ext.south()) <= tolY) {
				y = ext.south() - bleedY;
			} else if (Math.abs(y - ext.north()) <= tolY) {
				y = ext.north() + bleedY;
			}
			out[i][0] = x;
			out[i][1] = y;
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

	private static double[][] sliceIndex(double[][] pts, int i0, int i1) {
		int len = Math.max(2, i1 - i0 + 1);
		double[][] out = new double[len][2];
		for (int k = 0; k < len; k++) {
			out[k] = pts[Math.min(pts.length - 1, i0 + k)];
		}
		return out;
	}

	private static RectBox labelBox(double x, double y, double w, double h, Align align) {
		double x0 = switch (align) {
		case LEFT -> x - 2.0;
		case CENTER -> x - w * 0.5 - 2.0;
		case RIGHT -> x - w - 2.0;
		};
		return new RectBox(x0, y - h - 1.0, x0 + w + 4.0, y + 3.0);
	}

	private static boolean overlapsAny(RectBox box, List<RectBox> others) {
		for (RectBox o : others) {
			if (box.overlaps(o)) {
				return true;
			}
		}
		return false;
	}

	private static Map<String, Object> labelEntry(String key, String text, double x, double y) {
		var m = new LinkedHashMap<String, Object>();
		m.put("key", key);
		m.put("text", text);
		m.put("x", Math.round(x * 10.0) / 10.0);
		m.put("y", Math.round(y * 10.0) / 10.0);
		return m;
	}

	private static double[] anchorOf(ElementModel m) {
		if (m.atFt != null) {
			return m.atFt;
		}
		if (m.curveFt != null && m.curveFt.length > 0) {
			if (m.closed && m.curveFt.length >= 3) {
				double[] bb = CartoGeometry.boundingBox(m.curveFt);
				return new double[] {0.5 * (bb[0] + bb[2]), 0.5 * (bb[1] + bb[3])};
			}
			return CartoGeometry.pointAtFraction(m.curveFt, 0.5);
		}
		return null;
	}
}
