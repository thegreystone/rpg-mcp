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

import se.hirt.mcp.rpg.maps.carto.CartoGeometry.SeaGeometry;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * D19 strictly-local procedural urban house generator in canonical sheet feet.
 * <p>
 * Every generated house is keyed deterministically by its own local origin:
 * <ul>
 * <li>Street frontage lots: {@code ("st", streetKey, slot, side)} placed along every {@code STREET}
 * in deterministic {@code (rank, streetKey)} order.</li>
 * <li>Block-interior infill: {@code ("fill", ix, iy)} on a sheet-anchored foot lattice centered at
 * {@code [0, 0]} inside the closed {@code WALL} (or inside {@code DISTRICT} polygons when
 * unwalled).</li>
 * <li>Gate suburbs: {@code ("sub", roadKey, gateKey, slot, side)} ribboning out along {@code ROAD}
 * stretches departing a {@code GATE} outside the wall.</li>
 * </ul>
 * Because geometry lives entirely in canonical feet and never depends on a running random stream or
 * viewport size, zooming in enlarges the exact same houses without shifting them, pinning a new
 * {@code BUILDING} removes only overlapping houses without moving any survivor, and changing one
 * {@code DISTRICT}'s density affects zero houses outside that district.
 */
public final class SettlementFabric {

	public static final int MAX_GENERATED_HOUSES = 5_000;

	// Plot dimensions in canonical feet (medieval/classical town tenements & courtyard lots)
	public static final double STREET_PITCH_FT = 45.0;
	public static final double INFILL_CELL_FT = 52.0;
	public static final double SUBURB_LIMIT_FT = 480.0;
	public static final double SUBURB_ROAD_HALF_WIDTH_FT = 18.0;

	// Curated historic roof palettes (balanced mix + optional district-dominant palettes)
	private static final int[] ROOF_PALETTE = {0xB5583A, 0xC26A45, 0x9C4A34, 0xA85A3C, 0x6C7B88, 0x868C92, 0x9E9688,
			0x7A6857, 0xC6A26A, 0x96553C};
	private static final int[] SLATE_PALETTE = {0x5E6F80, 0x6D7D8C, 0x526170, 0x7A8894, 0x647280, 0x4E5C6B};
	private static final int[] TILE_PALETTE = {0xB5583A, 0xC26A45, 0x9C4A34, 0xA85A3C, 0x8E4B35, 0xBC6241};
	private static final int[] SHINGLE_PALETTE = {0x7E6855, 0x6E5B4B, 0x8C745F, 0x615042, 0x766251};
	private static final int[] THATCH_PALETTE = {0xC6A26A, 0xB8945C, 0xCFAF77, 0xAE8C58};

	public enum HouseShape {
		RECT, L_WING, COURTYARD, FLAT_TERRACE
	}

	public record StreetInput(String key, int rank, double[][] curveFt, double halfWidthFt) {
	}

	public record WallInput(double[][] curveFt, boolean closed) {
	}

	public record DistrictInput(String key, String density, String roofPalette, double[][] polyFt) {
		public DistrictInput(String key, String density, double[][] polyFt) {
			this(key, density, null, polyFt);
		}
	}

	private record ResolvedDistrict(DistrictInput input, double[][] enclosingWallFt) {
	}

	public record SuburbRoadInput(String key, double[][] curveFt, double halfWidthFt) {
	}

	public record RiverInput(double[][] curveFt, double halfWidthFt) {
	}

	public record GeneratedHouse(String id, double cxFt, double cyFt, double widthFt, double depthFt, double rotCwDeg,
			int roofRgb, double hashRank, HouseShape shape, long shapeSeed) {
	}

	public record FabricResult(List<GeneratedHouse> houses, boolean capped) {
	}

	private record StreetSeg(double ax, double ay, double bx, double by, double halfWidthFt, String key) {
	}

	private record OccupiedCircle(double x, double y, double radiusFt) {
	}

	private SettlementFabric() {
	}

	public static FabricResult generate(
		double[][] wallPolyFt, List<StreetInput> streets, List<DistrictInput> districts,
		List<SuburbRoadInput> suburbRoads, List<double[][]> blockedPolysFt, List<double[][]> hardBuildingPolysFt,
		List<RiverInput> wideRivers, List<double[][]> lakePolysFt, SeaGeometry sea) {
		List<WallInput> walls = (wallPolyFt != null && wallPolyFt.length >= 3)
				? List.of(new WallInput(wallPolyFt, true)) : List.of();
		return generate(walls, streets, districts, suburbRoads, blockedPolysFt, hardBuildingPolysFt, wideRivers,
				lakePolysFt, sea);
	}

	public static FabricResult generate(
		List<WallInput> walls, List<StreetInput> streets, List<DistrictInput> districts,
		List<SuburbRoadInput> suburbRoads, List<double[][]> blockedPolysFt, List<double[][]> hardBuildingPolysFt,
		List<RiverInput> wideRivers, List<double[][]> lakePolysFt, SeaGeometry sea) {

		List<WallInput> allWalls = new ArrayList<>();
		List<double[][]> closedWalls = new ArrayList<>();
		if (walls != null) {
			for (WallInput w : walls) {
				if (w != null && w.curveFt() != null && w.curveFt().length >= 2) {
					allWalls.add(w);
					if (w.closed() && w.curveFt().length >= 3) {
						closedWalls.add(w.curveFt());
					}
				}
			}
		}
		List<DistrictInput> safeDistricts = districts == null ? List.of() : districts;
		if (closedWalls.isEmpty() && safeDistricts.isEmpty()) {
			return new FabricResult(List.of(), false);
		}

		// Pair each district with its smallest enclosing closed wall (if intramural), or null when extramural/unwalled
		List<ResolvedDistrict> resolvedDistricts = new ArrayList<>(safeDistricts.size());
		List<double[][]> urbanClosedWalls = new ArrayList<>();
		for (DistrictInput d : safeDistricts) {
			if (d.polyFt() == null || d.polyFt().length < 3) {
				continue;
			}
			double[] pole = CartoGeometry.poleOfInaccessibility(d.polyFt());
			double[][] encWall = smallestEnclosingWall(pole[0], pole[1], closedWalls);
			resolvedDistricts.add(new ResolvedDistrict(d, encWall));
			if (encWall != null && !urbanClosedWalls.contains(encWall)) {
				urbanClosedWalls.add(encWall);
			}
		}
		// When no districts are authored, every closed wall acts as an urban town enclosure
		if (safeDistricts.isEmpty()) {
			urbanClosedWalls.addAll(closedWalls);
		}

		// Spatial index of street segments for O(1) cross-street clearance checks
		double streetGridCell = 150.0;
		Map<Long, List<StreetSeg>> streetGrid = new LinkedHashMap<>();
		for (StreetInput st : streets) {
			if (st.curveFt() == null || st.curveFt().length < 2) {
				continue;
			}
			for (int i = 0; i < st.curveFt().length - 1; i++) {
				double[] a = st.curveFt()[i];
				double[] b = st.curveFt()[i + 1];
				StreetSeg seg = new StreetSeg(a[0], a[1], b[0], b[1], st.halfWidthFt(), st.key());
				int ix0 = (int) Math.floor(Math.min(a[0], b[0]) / streetGridCell) - 1;
				int ix1 = (int) Math.floor(Math.max(a[0], b[0]) / streetGridCell) + 1;
				int iy0 = (int) Math.floor(Math.min(a[1], b[1]) / streetGridCell) - 1;
				int iy1 = (int) Math.floor(Math.max(a[1], b[1]) / streetGridCell) + 1;
				for (int ix = ix0; ix <= ix1; ix++) {
					for (int iy = iy0; iy <= iy1; iy++) {
						streetGrid.computeIfAbsent(packCell(ix, iy), k -> new ArrayList<>()).add(seg);
					}
				}
			}
		}

		// Precompute bounding boxes for blocked & hard building polygons for fast rejection
		List<double[]> blockedBbs = new ArrayList<>(blockedPolysFt.size());
		for (double[][] poly : blockedPolysFt) {
			blockedBbs.add(CartoGeometry.boundingBox(poly));
		}
		List<double[]> hardBbs = new ArrayList<>(hardBuildingPolysFt.size());
		for (double[][] poly : hardBuildingPolysFt) {
			hardBbs.add(CartoGeometry.boundingBox(poly));
		}
		List<double[]> lakeBbs = new ArrayList<>(lakePolysFt.size());
		for (double[][] poly : lakePolysFt) {
			lakeBbs.add(CartoGeometry.boundingBox(poly));
		}

		double occCell = 64.0;
		Map<Long, List<OccupiedCircle>> occGrid = new LinkedHashMap<>();
		List<GeneratedHouse> acc = new ArrayList<>();

		// 1. Street-frontage lots in deterministic (rank, key) order
		List<StreetInput> sortedStreets = new ArrayList<>(streets);
		sortedStreets.sort(Comparator.comparingInt(StreetInput::rank).thenComparing(StreetInput::key));
		for (StreetInput st : sortedStreets) {
			generateAlongLine(st.key(), "st:" + st.key(), st.curveFt(), st.halfWidthFt(), true, null,
					Double.POSITIVE_INFINITY, allWalls, closedWalls, urbanClosedWalls, resolvedDistricts,
					blockedPolysFt, blockedBbs, hardBuildingPolysFt, hardBbs, wideRivers, lakePolysFt, lakeBbs, sea,
					streetGrid, streetGridCell, occGrid, occCell, acc);
		}

		// 2. Sheet-anchored foot lattice infill inside urban closed walls and extramural districts
		List<double[][]> fillRegions = new ArrayList<>(urbanClosedWalls);
		for (ResolvedDistrict rd : resolvedDistricts) {
			if (rd.enclosingWallFt() == null) {
				fillRegions.add(rd.input().polyFt());
			}
		}
		double minX = Double.POSITIVE_INFINITY;
		double minY = Double.POSITIVE_INFINITY;
		double maxX = Double.NEGATIVE_INFINITY;
		double maxY = Double.NEGATIVE_INFINITY;
		for (double[][] reg : fillRegions) {
			double[] bb = CartoGeometry.boundingBox(reg);
			minX = Math.min(minX, bb[0]);
			minY = Math.min(minY, bb[1]);
			maxX = Math.max(maxX, bb[2]);
			maxY = Math.max(maxY, bb[3]);
		}
		if (Double.isFinite(minX)) {
			long ix0 = (long) Math.floor(minX / INFILL_CELL_FT);
			long ix1 = (long) Math.ceil(maxX / INFILL_CELL_FT);
			long iy0 = (long) Math.floor(minY / INFILL_CELL_FT);
			long iy1 = (long) Math.ceil(maxY / INFILL_CELL_FT);
			if ((ix1 - ix0 + 1L) * (iy1 - iy0 + 1L) <= 200_000L) {
				for (long iy = iy0; iy <= iy1; iy++) {
					for (long ix = ix0; ix <= ix1; ix++) {
						long seedBase = CartoMath.hashLongs(0x46494C4C484F5553L, ix, iy);
						double jx = (CartoMath.unitDouble(CartoMath.mix64(seedBase ^ 11L)) - 0.5) * 0.42;
						double jy = (CartoMath.unitDouble(CartoMath.mix64(seedBase ^ 22L)) - 0.5) * 0.42;
						double px = (ix + 0.5 + jx) * INFILL_CELL_FT;
						double py = (iy + 0.5 + jy) * INFILL_CELL_FT;
						if (!inUrbanBounds(px, py, closedWalls, urbanClosedWalls, resolvedDistricts)) {
							continue;
						}
						DistrictInput hitDist = findDistrict(px, py, resolvedDistricts);
						double keepProb = probsForDensity(hitDist != null ? hitDist.density() : "MEDIUM")[1];
						double kRank = CartoMath.unitDouble(CartoMath.mix64(seedBase ^ 33L));
						if (kRank >= keepProb) {
							continue;
						}
						HouseShape shape = pickInfillShape(CartoMath.mix64(seedBase ^ 99L));
						double wFt = (shape == HouseShape.COURTYARD ? 34.0 : 26.0)
								+ 18.0 * CartoMath.unitDouble(CartoMath.mix64(seedBase ^ 44L));
						double dFt = (shape == HouseShape.COURTYARD ? 30.0 : 22.0)
								+ 14.0 * CartoMath.unitDouble(CartoMath.mix64(seedBase ^ 55L));
						double rad = Math.max(wFt, dFt) * 0.5;
						if (!isAllowed(px, py, rad + 6.5, null, true, allWalls, closedWalls, urbanClosedWalls,
								resolvedDistricts, blockedPolysFt, blockedBbs, hardBuildingPolysFt, hardBbs, wideRivers,
								lakePolysFt, lakeBbs, sea, streetGrid, streetGridCell)) {
							continue;
						}
						if (!isFreeOfHouses(px, py, rad, occGrid, occCell)) {
							continue;
						}
						double baseOri = CartoMath.unitDouble(CartoMath.mix64(seedBase ^ 66L)) < 0.5 ? 90.0 : 0.0;
						double rotDeg = baseOri + (CartoMath.unitDouble(CartoMath.mix64(seedBase ^ 77L)) - 0.5) * 38.0;
						int roofRgb = pickRoof(CartoMath.mix64(seedBase ^ 88L),
								hitDist != null ? hitDist.roofPalette() : null);
						addHouse("fill:" + ix + ":" + iy, px, py, wFt, dFt, rotDeg, roofRgb, kRank + 0.1, shape,
								CartoMath.mix64(seedBase ^ 123L), occGrid, occCell, acc);
					}
				}
			}
		}

		// 3. Suburbs ribboning outside gates along departing ROAD stretches
		if (!allWalls.isEmpty() && suburbRoads != null && !suburbRoads.isEmpty()) {
			List<SuburbRoadInput> sortedSubs = new ArrayList<>(suburbRoads);
			sortedSubs.sort(Comparator.comparing(SuburbRoadInput::key));
			for (SuburbRoadInput sr : sortedSubs) {
				generateAlongLine(null, "sub:" + sr.key(), sr.curveFt(), sr.halfWidthFt(), false, 0.62, SUBURB_LIMIT_FT,
						allWalls, closedWalls, urbanClosedWalls, resolvedDistricts, blockedPolysFt, blockedBbs,
						hardBuildingPolysFt, hardBbs, wideRivers, lakePolysFt, lakeBbs, sea, streetGrid, streetGridCell,
						occGrid, occCell, acc);
			}
		}

		boolean capped = false;
		if (acc.size() > MAX_GENERATED_HOUSES) {
			capped = true;
			acc.sort(Comparator.comparingDouble(GeneratedHouse::hashRank).thenComparing(GeneratedHouse::id));
			acc = new ArrayList<>(acc.subList(0, MAX_GENERATED_HOUSES));
		}
		return new FabricResult(acc, capped);
	}

	static double[][] smallestEnclosingWall(double xFt, double yFt, List<double[][]> closedWalls) {
		double[][] best = null;
		double bestArea = Double.POSITIVE_INFINITY;
		for (double[][] w : closedWalls) {
			if (CartoGeometry.pointInPolygon(xFt, yFt, w)) {
				double area = Math.abs(CartoGeometry.signedArea(w));
				if (area < bestArea) {
					bestArea = area;
					best = w;
				}
			}
		}
		return best;
	}

	private static void generateAlongLine(
		String ownStreetKey, String idPrefix, double[][] pts, double halfWidthFt, boolean insideWall, Double fixedKeep,
		double maxDistFt, List<WallInput> allWalls, List<double[][]> closedWalls, List<double[][]> urbanClosedWalls,
		List<ResolvedDistrict> districts, List<double[][]> blockedPolysFt, List<double[]> blockedBbs,
		List<double[][]> hardPolysFt, List<double[]> hardBbs, List<RiverInput> wideRivers, List<double[][]> lakePolysFt,
		List<double[]> lakeBbs, SeaGeometry sea, Map<Long, List<StreetSeg>> streetGrid, double streetGridCell,
		Map<Long, List<OccupiedCircle>> occGrid, double occCell, List<GeneratedHouse> acc) {
		if (pts == null || pts.length < 2) {
			return;
		}
		long keyHash = CartoMath.hashString(idPrefix);
		double sAcc = 0.0;
		int slot = 0;
		double nxt = STREET_PITCH_FT * 0.5;
		for (int i = 0; i < pts.length - 1; i++) {
			double[] a = pts[i];
			double[] b = pts[i + 1];
			double dx = b[0] - a[0];
			double dy = b[1] - a[1];
			double len = StrictMath.hypot(dx, dy);
			if (len < 1e-3) {
				continue;
			}
			// Screen-clockwise rotation matching +X east, +Y north -> screen angle atan2(-dy, dx)
			double angDeg = CartoMath.radToDeg(StrictMath.atan2(-dy, dx));
			double nx = -dy / len;
			double ny = dx / len;
			while (nxt <= sAcc + len && nxt <= maxDistFt) {
				double u = (nxt - sAcc) / len;
				double sx = a[0] + dx * u;
				double sy = a[1] + dy * u;
				for (int side : new int[] {1, -1}) {
					long seed = CartoMath.hashLongs(keyHash, slot, side);
					HouseShape shape = insideWall ? pickStreetShape(CartoMath.mix64(seed ^ 9L)) : HouseShape.RECT;
					double wFt = STREET_PITCH_FT - 3.0 - 9.0 * CartoMath.unitDouble(CartoMath.mix64(seed ^ 1L));
					double dFt = (shape == HouseShape.COURTYARD ? 32.0 : 26.0)
							+ 14.0 * CartoMath.unitDouble(CartoMath.mix64(seed ^ 2L));
					double off = halfWidthFt + dFt * 0.5 + 3.2;
					double px = sx + nx * off * side;
					double py = sy + ny * off * side;
					double rad = Math.max(wFt, dFt) * 0.5;
					DistrictInput hitDist = insideWall ? findDistrict(px, py, districts) : null;
					double keepProb = fixedKeep != null ? fixedKeep
							: probsForDensity(hitDist != null ? hitDist.density() : "MEDIUM")[0];
					double kRank = CartoMath.unitDouble(CartoMath.mix64(seed ^ 3L));
					if (kRank < keepProb
							&& isAllowed(px, py, rad, ownStreetKey, insideWall, allWalls, closedWalls, urbanClosedWalls,
									districts, blockedPolysFt, blockedBbs, hardPolysFt, hardBbs, wideRivers,
									lakePolysFt, lakeBbs, sea, streetGrid, streetGridCell)
							&& isFreeOfHouses(px, py, rad, occGrid, occCell)) {
						double rotDeg = angDeg + (CartoMath.unitDouble(CartoMath.mix64(seed ^ 4L)) - 0.5) * 6.5;
						int roofRgb = pickRoof(CartoMath.mix64(seed ^ 5L),
								hitDist != null ? hitDist.roofPalette() : null);
						addHouse(idPrefix + ":" + slot + ":" + side, px, py, wFt, dFt, rotDeg, roofRgb, kRank, shape,
								CartoMath.mix64(seed ^ 11L), occGrid, occCell, acc);
					}
				}
				slot++;
				nxt += STREET_PITCH_FT;
			}
			sAcc += len;
		}
	}

	private static boolean inUrbanBounds(
		double px, double py, List<double[][]> closedWalls, List<double[][]> urbanClosedWalls,
		List<ResolvedDistrict> districts) {
		// Reject points inside private/non-residential closed enclosures (e.g. an undistricted cathedral close)
		for (double[][] cw : closedWalls) {
			if (!urbanClosedWalls.contains(cw) && CartoGeometry.pointInPolygon(px, py, cw)) {
				return false;
			}
		}
		for (ResolvedDistrict rd : districts) {
			if (CartoGeometry.pointInPolygon(px, py, rd.input().polyFt())) {
				if (rd.enclosingWallFt() == null || CartoGeometry.pointInPolygon(px, py, rd.enclosingWallFt())) {
					return true;
				}
			}
		}
		for (double[][] uw : urbanClosedWalls) {
			if (CartoGeometry.pointInPolygon(px, py, uw)) {
				return true;
			}
		}
		return false;
	}

	private static boolean isAllowed(
		double px, double py, double radFt, String ownStreetKey, boolean insideWall, List<WallInput> allWalls,
		List<double[][]> closedWalls, List<double[][]> urbanClosedWalls, List<ResolvedDistrict> districts,
		List<double[][]> blockedPolysFt, List<double[]> blockedBbs, List<double[][]> hardPolysFt,
		List<double[]> hardBbs, List<RiverInput> wideRivers, List<double[][]> lakePolysFt, List<double[]> lakeBbs,
		SeaGeometry sea, Map<Long, List<StreetSeg>> streetGrid, double streetGridCell) {

		if (insideWall) {
			if (!inUrbanBounds(px, py, closedWalls, urbanClosedWalls, districts)) {
				return false;
			}
			for (WallInput w : allWalls) {
				if (CartoGeometry.distanceToPolyline(px, py, w.curveFt(), w.closed()) < radFt + 28.0) {
					return false;
				}
			}
		} else {
			for (double[][] cw : closedWalls) {
				if (CartoGeometry.pointInPolygon(px, py, cw)) {
					return false;
				}
			}
			for (WallInput w : allWalls) {
				if (CartoGeometry.distanceToPolyline(px, py, w.curveFt(), w.closed()) < radFt + 40.0) {
					return false;
				}
			}
		}

		if (sea != null && sea.isSea(px, py)) {
			return false;
		}
		for (int i = 0; i < lakePolysFt.size(); i++) {
			double[] bb = lakeBbs.get(i);
			double pad = radFt + 18.0;
			if (px >= bb[0] - pad && px <= bb[2] + pad && py >= bb[1] - pad && py <= bb[3] + pad) {
				double[][] poly = lakePolysFt.get(i);
				if (CartoGeometry.pointInPolygon(px, py, poly)
						|| CartoGeometry.distanceToPolyline(px, py, poly, true) < pad) {
					return false;
				}
			}
		}
		for (RiverInput rv : wideRivers) {
			if (CartoGeometry.distanceToPolyline(px, py, rv.curveFt(), false) < rv.halfWidthFt() + radFt + 56.0) {
				return false;
			}
		}
		for (int i = 0; i < blockedPolysFt.size(); i++) {
			double[] bb = blockedBbs.get(i);
			double pad = radFt + 12.0;
			if (px >= bb[0] - pad && px <= bb[2] + pad && py >= bb[1] - pad && py <= bb[3] + pad) {
				double[][] poly = blockedPolysFt.get(i);
				if (CartoGeometry.pointInPolygon(px, py, poly)
						|| CartoGeometry.distanceToPolyline(px, py, poly, true) < pad) {
					return false;
				}
			}
		}
		for (int i = 0; i < hardPolysFt.size(); i++) {
			double[] bb = hardBbs.get(i);
			double pad = radFt + 14.0;
			if (px >= bb[0] - pad && px <= bb[2] + pad && py >= bb[1] - pad && py <= bb[3] + pad) {
				double[][] poly = hardPolysFt.get(i);
				if (CartoGeometry.pointInPolygon(px, py, poly)
						|| CartoGeometry.distanceToPolyline(px, py, poly, true) < pad) {
					return false;
				}
			}
		}
		// Check cross-street clearance via grid
		int gx = (int) Math.floor(px / streetGridCell);
		int gy = (int) Math.floor(py / streetGridCell);
		List<StreetSeg> segs = streetGrid.get(packCell(gx, gy));
		if (segs != null) {
			for (StreetSeg s : segs) {
				if (ownStreetKey != null && ownStreetKey.equals(s.key())) {
					continue;
				}
				if (CartoGeometry.pointToSegmentDist(px, py, s.ax(), s.ay(), s.bx(), s.by()) < s.halfWidthFt()
						+ radFt) {
					return false;
				}
			}
		}
		return true;
	}

	private static boolean isFreeOfHouses(
		double px, double py, double radFt, Map<Long, List<OccupiedCircle>> occGrid, double occCell) {
		int gx = (int) Math.floor(px / occCell);
		int gy = (int) Math.floor(py / occCell);
		for (int ix = gx - 1; ix <= gx + 1; ix++) {
			for (int iy = gy - 1; iy <= gy + 1; iy++) {
				List<OccupiedCircle> list = occGrid.get(packCell(ix, iy));
				if (list == null) {
					continue;
				}
				for (OccupiedCircle q : list) {
					if (StrictMath.hypot(px - q.x(), py - q.y()) <= (radFt + q.radiusFt()) * 0.97) {
						return false;
					}
				}
			}
		}
		return true;
	}

	private static void addHouse(
		String id, double px, double py, double wFt, double dFt, double rotDeg, int roofRgb, double hashRank,
		HouseShape shape, long shapeSeed, Map<Long, List<OccupiedCircle>> occGrid, double occCell,
		List<GeneratedHouse> acc) {
		double rad = Math.max(wFt, dFt) * 0.5;
		int gx = (int) Math.floor(px / occCell);
		int gy = (int) Math.floor(py / occCell);
		occGrid.computeIfAbsent(packCell(gx, gy), k -> new ArrayList<>()).add(new OccupiedCircle(px, py, rad));
		acc.add(new GeneratedHouse(id, px, py, wFt, dFt, rotDeg, roofRgb, hashRank, shape, shapeSeed));
	}

	private static DistrictInput findDistrict(double px, double py, List<ResolvedDistrict> districts) {
		if (districts != null) {
			for (ResolvedDistrict rd : districts) {
				if (CartoGeometry.pointInPolygon(px, py, rd.input().polyFt()) && (rd.enclosingWallFt() == null
						|| CartoGeometry.pointInPolygon(px, py, rd.enclosingWallFt()))) {
					return rd.input();
				}
			}
		}
		return null;
	}

	private static double[] probsForDensity(String density) {
		String norm = density == null ? "MEDIUM" : density.trim().toUpperCase(Locale.ROOT);
		return switch (norm) {
		case "HIGH" -> new double[] {0.96, 0.90};
		case "LOW" -> new double[] {0.58, 0.28};
		default -> new double[] {0.88, 0.66};
		};
	}

	private static HouseShape pickStreetShape(long hash) {
		double u = CartoMath.unitDouble(hash);
		if (u < 0.56) {
			return HouseShape.RECT;
		}
		if (u < 0.83) {
			return HouseShape.L_WING;
		}
		if (u < 0.93) {
			return HouseShape.COURTYARD;
		}
		return HouseShape.FLAT_TERRACE;
	}

	private static HouseShape pickInfillShape(long hash) {
		double u = CartoMath.unitDouble(hash);
		if (u < 0.36) {
			return HouseShape.RECT;
		}
		if (u < 0.64) {
			return HouseShape.L_WING;
		}
		if (u < 0.88) {
			return HouseShape.COURTYARD;
		}
		return HouseShape.FLAT_TERRACE;
	}

	private static int pickRoof(long hash, String districtPalette) {
		if (districtPalette != null && !districtPalette.isBlank()
				&& CartoMath.unitDouble(CartoMath.mix64(hash ^ 0x5A5AL)) < 0.78) {
			int[] sub = switch (districtPalette.trim().toUpperCase(Locale.ROOT)) {
			case "SLATE", "LEAD" -> SLATE_PALETTE;
			case "TILE" -> TILE_PALETTE;
			case "SHINGLE" -> SHINGLE_PALETTE;
			case "THATCH" -> THATCH_PALETTE;
			default -> null;
			};
			if (sub != null) {
				return sub[(int) Long.remainderUnsigned(hash, sub.length)];
			}
		}
		return ROOF_PALETTE[(int) Long.remainderUnsigned(hash, ROOF_PALETTE.length)];
	}

	private static long packCell(int ix, int iy) {
		return (((long) ix) << 32) ^ (iy & 0xffffffffL);
	}
}
