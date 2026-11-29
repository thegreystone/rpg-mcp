/*
 * Copyright (C) 2026 Marcus Hirt
 * SPDX-License-Identifier: BSD-3-Clause
 */
package se.hirt.mcp.rpg.maps.carto;

import se.hirt.mcp.rpg.maps.carto.CartoChecker.ElementModel;
import se.hirt.mcp.rpg.maps.carto.CartoChecker.Finding;
import se.hirt.mcp.rpg.maps.carto.CartoChecker.Level;
import se.hirt.mcp.rpg.maps.carto.CartoChecker.ResolvedSheet;
import se.hirt.mcp.rpg.maps.carto.CartoGeometry.CoastInput;
import se.hirt.mcp.rpg.maps.carto.CartoGeometry.ExtentFt;
import se.hirt.mcp.rpg.maps.carto.CartoGeometry.SeaGeometry;
import se.hirt.mcp.rpg.maps.carto.CartoSchema.Unit;
import se.hirt.mcp.rpg.persistence.Row;
import se.hirt.mcp.rpg.persistence.Tx;
import se.hirt.mcp.rpg.protocol.Json;
import se.hirt.mcp.rpg.protocol.Ref;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;

/**
 * Multi-tile overland world placement, cross-tile edge handoff discovery, seam continuity checks,
 * parent-to-settlement geographic context extraction, and stitched multi-tile World Overview
 * composition.
 * <p>
 * Pure deterministic math ({@link StrictMath}); zero AWT or non-deterministic collections.
 */
public final class WorldTileOverview {

	private static final double FEET_PER_METER = 1.0 / 0.3048;
	private static final double SEAM_MATCH_TOL_FT = 3.5 * 5280.0; // 3.5 miles

	public record TilePlacement(Row sheet, String sheetRef, String title, String status, double offsetXFt,
			double offsetYFt, ExtentFt localExtentFt, ExtentFt worldExtentFt) {
	}

	public record OverviewSpec(List<TilePlacement> tiles, List<ExtentFt> unchartedRectsFt, SeaGeometry precomputedSea,
			boolean showTileGrid) {
		public boolean isUncharted(double wxFt, double wyFt) {
			for (ExtentFt u : unchartedRectsFt) {
				if (u.contains(wxFt, wyFt, 1.0)) {
					return true;
				}
			}
			return false;
		}
	}

	public record ComposedOverview(ResolvedSheet resolvedSheet, OverviewSpec spec, List<TilePlacement> tiles) {
	}

	private WorldTileOverview() {
	}

	// =========================================================================
	// 1. Tile Relative Placement & Neighbor Offset Computation
	// =========================================================================

	/**
	 * Computes `[offsetXFt, offsetYFt]` for a new or updated tile placed {@code side} (`NORTH`,
	 * `SOUTH`, `EAST`, `WEST`) of {@code neighborSheet}.
	 */
	public static double[] computeAdjacentOffsetFt(
		Tx tx, long cid, Row neighborSheet, String side, ExtentFt newExtentFt) {
		List<Row> allCountry = tx.query(
				"SELECT * FROM world_sheet WHERE campaign_id = ? AND scale IN ('COUNTRY','LOCAL') ORDER BY id", cid);
		Map<Long, TilePlacement> placements = indexById(resolveTilePlacements(tx, cid, allCountry));
		TilePlacement np = placements.get(neighborSheet.id());
		double nOx = np != null ? np.offsetXFt() : readExplicitOffsetFt(neighborSheet)[0];
		double nOy = np != null ? np.offsetYFt() : readExplicitOffsetFt(neighborSheet)[1];
		ExtentFt nExt = WorldMapService.readExtentFt(neighborSheet);
		double nMidX = nOx + 0.5 * (nExt.west() + nExt.east());
		double nMidY = nOy + 0.5 * (nExt.south() + nExt.north());
		double newMidX = 0.5 * (newExtentFt.west() + newExtentFt.east());
		double newMidY = 0.5 * (newExtentFt.south() + newExtentFt.north());

		return switch (side.trim().toUpperCase(Locale.ROOT)) {
		case "EAST", "E" -> new double[] {(nOx + nExt.east()) - newExtentFt.west(), nMidY - newMidY};
		case "WEST", "W" -> new double[] {(nOx + nExt.west()) - newExtentFt.east(), nMidY - newMidY};
		case "NORTH", "N" -> new double[] {nMidX - newMidX, (nOy + nExt.north()) - newExtentFt.south()};
		case "SOUTH", "S" -> new double[] {nMidX - newMidX, (nOy + nExt.south()) - newExtentFt.north()};
		default -> new double[] {nOx, nOy};
		};
	}

	/**
	 * Derives `[latitude, longitude]` for a tile shifted by `(dxFt, dyFt)` from a neighbor with
	 * known lat/lon.
	 */
	public static double[] deriveLatLon(Row neighborSheet, double dxFt, double dyFt) {
		if (neighborSheet.isNull("origin_latitude") || neighborSheet.isNull("origin_longitude")) {
			return null;
		}
		double baseLat = ((Number) neighborSheet.get("origin_latitude")).doubleValue();
		double baseLon = ((Number) neighborSheet.get("origin_longitude")).doubleValue();
		double radiusM = neighborSheet.isNull("world_radius_m") ? 6_371_000.0
				: ((Number) neighborSheet.get("world_radius_m")).doubleValue();
		double radiusFt = Math.max(1000.0, radiusM * FEET_PER_METER);
		double dLatDeg = StrictMath.toDegrees(dyFt / radiusFt);
		double newLat = Math.max(-84.5, Math.min(84.5, baseLat + dLatDeg));
		double cosLat = Math.max(0.1, StrictMath.cos(StrictMath.toRadians(0.5 * (baseLat + newLat))));
		double dLonDeg = StrictMath.toDegrees(dxFt / (radiusFt * cosLat));
		double newLon = baseLon + dLonDeg;
		while (newLon > 180.0) {
			newLon -= 360.0;
		}
		while (newLon < -180.0) {
			newLon += 360.0;
		}
		return new double[] {CartoGeometry.roundUnit(newLat), CartoGeometry.roundUnit(newLon)};
	}

	public static double[] readExplicitOffsetFt(Row sheet) {
		Map<String, Object> style = sheet.map("style_json");
		if (style.get("world_offset_ft") instanceof List<?> l && l.size() == 2 && l.get(0) instanceof Number ox
				&& l.get(1) instanceof Number oy) {
			return new double[] {ox.doubleValue(), oy.doubleValue()};
		}
		return new double[] {0.0, 0.0};
	}

	public static boolean hasExplicitOffset(Row sheet) {
		Map<String, Object> style = sheet.map("style_json");
		return style.get("world_offset_ft") instanceof List<?> l && l.size() == 2;
	}

	/**
	 * Resolves global planar `[offsetXFt, offsetYFt]` for every regional (`COUNTRY`/`LOCAL`) tile
	 * using: (1) explicit `world_offset_ft`, (2) `adjacent_to` links, (3) shared `location_id`
	 * anchors across sheets, and (4) `origin_latitude`/`origin_longitude` spherical offsets.
	 */
	public static List<TilePlacement> resolveTilePlacements(Tx tx, long cid, List<Row> tiles) {
		if (tiles.isEmpty()) {
			return List.of();
		}
		Map<Long, Row> byId = new LinkedHashMap<>();
		Map<Long, ExtentFt> localExt = new LinkedHashMap<>();
		Map<Long, double[]> resolvedOff = new LinkedHashMap<>();
		for (Row t : tiles) {
			byId.put(t.id(), t);
			localExt.put(t.id(), WorldMapService.readExtentFt(t));
			if (hasExplicitOffset(t)) {
				resolvedOff.put(t.id(), readExplicitOffsetFt(t));
			}
		}
		// Any root tile referenced as an `adjacent_to` base without its own offset/adjacent_to anchors at [0, 0]
		for (Row t : tiles) {
			Map<String, Object> st = t.map("style_json");
			if (st.get("adjacent_to") instanceof Map<?, ?> adj && adj.get("sheet") instanceof String sref) {
				Long baseId = parseSheetId(sref);
				if (baseId != null && byId.containsKey(baseId) && !resolvedOff.containsKey(baseId)
						&& !(byId.get(baseId).map("style_json").get("adjacent_to") instanceof Map<?, ?>)) {
					resolvedOff.put(baseId, new double[] {0.0, 0.0});
				}
			}
		}
		if (resolvedOff.isEmpty()) {
			resolvedOff.put(tiles.get(0).id(), new double[] {0.0, 0.0});
		}

		// Preload point element positions by (sheet_id -> location_id -> [xFt, yFt]) for shared-anchor alignment
		Map<Long, Map<Long, double[]>> locAnchors = new LinkedHashMap<>();
		for (Row t : tiles) {
			Map<Long, double[]> map = new LinkedHashMap<>();
			for (Row el : tx.query(
					"SELECT location_id, geometry_form, geometry_ft_json FROM world_element WHERE sheet_id = ? AND location_id IS NOT NULL ORDER BY id",
					t.id())) {
				if ("AT".equals(el.str("geometry_form"))) {
					Map<String, Object> g = el.map("geometry_ft_json");
					if (g.get("at") instanceof List<?> pt && pt.size() == 2 && pt.get(0) instanceof Number x
							&& pt.get(1) instanceof Number y) {
						map.putIfAbsent(el.lng("location_id"), new double[] {x.doubleValue(), y.doubleValue()});
					}
				}
			}
			locAnchors.put(t.id(), map);
		}

		// Propagate offsets iteratively across adjacent_to, shared location_id, and lat/lon
		boolean progress = true;
		while (progress && resolvedOff.size() < tiles.size()) {
			progress = false;
			for (Row t : tiles) {
				if (resolvedOff.containsKey(t.id())) {
					continue;
				}
				Map<String, Object> style = t.map("style_json");
				if (style.get("adjacent_to") instanceof Map<?, ?> adj && adj.get("sheet") instanceof String sref
						&& adj.get("side") instanceof String side) {
					Long targetId = parseSheetId(sref);
					if (targetId != null && resolvedOff.containsKey(targetId) && byId.containsKey(targetId)) {
						double[] nOff = resolvedOff.get(targetId);
						ExtentFt nExt = localExt.get(targetId);
						ExtentFt mExt = localExt.get(t.id());
						double nMidX = nOff[0] + 0.5 * (nExt.west() + nExt.east());
						double nMidY = nOff[1] + 0.5 * (nExt.south() + nExt.north());
						double mMidX = 0.5 * (mExt.west() + mExt.east());
						double mMidY = 0.5 * (mExt.south() + mExt.north());
						double[] off = switch (side.trim().toUpperCase(Locale.ROOT)) {
						case "EAST", "E" -> new double[] {(nOff[0] + nExt.east()) - mExt.west(), nMidY - mMidY};
						case "WEST", "W" -> new double[] {(nOff[0] + nExt.west()) - mExt.east(), nMidY - mMidY};
						case "NORTH", "N" -> new double[] {nMidX - mMidX, (nOff[1] + nExt.north()) - mExt.south()};
						default -> new double[] {nMidX - mMidX, (nOff[1] + nExt.south()) - mExt.north()};
						};
						resolvedOff.put(t.id(), off);
						progress = true;
						continue;
					}
				}
				// Shared location_id anchor
				Map<Long, double[]> myAnchors = locAnchors.getOrDefault(t.id(), Collections.emptyMap());
				for (var placedEntry : resolvedOff.entrySet()) {
					Map<Long, double[]> otherAnchors = locAnchors.getOrDefault(placedEntry.getKey(),
							Collections.emptyMap());
					for (var myLoc : myAnchors.entrySet()) {
						double[] otherPt = otherAnchors.get(myLoc.getKey());
						if (otherPt != null) {
							double[] baseOff = placedEntry.getValue();
							resolvedOff.put(t.id(), new double[] {baseOff[0] + otherPt[0] - myLoc.getValue()[0],
									baseOff[1] + otherPt[1] - myLoc.getValue()[1]});
							progress = true;
							break;
						}
					}
					if (resolvedOff.containsKey(t.id())) {
						break;
					}
				}
				if (resolvedOff.containsKey(t.id())) {
					continue;
				}
				// Lat/lon projection relative to any already-placed tile with lat/lon
				if (!t.isNull("origin_latitude") && !t.isNull("origin_longitude")) {
					double myLat = ((Number) t.get("origin_latitude")).doubleValue();
					double myLon = ((Number) t.get("origin_longitude")).doubleValue();
					for (var placedEntry : resolvedOff.entrySet()) {
						Row other = byId.get(placedEntry.getKey());
						if (other != null && !other.isNull("origin_latitude") && !other.isNull("origin_longitude")) {
							double oLat = ((Number) other.get("origin_latitude")).doubleValue();
							double oLon = ((Number) other.get("origin_longitude")).doubleValue();
							double radM = other.isNull("world_radius_m") ? 6_371_000.0
									: ((Number) other.get("world_radius_m")).doubleValue();
							double radFt = Math.max(1000.0, radM * FEET_PER_METER);
							double dyFt = StrictMath.toRadians(myLat - oLat) * radFt;
							double cos = Math.max(0.1, StrictMath.cos(StrictMath.toRadians(0.5 * (myLat + oLat))));
							double dxFt = StrictMath.toRadians(myLon - oLon) * radFt * cos;
							double[] oOff = placedEntry.getValue();
							resolvedOff.put(t.id(), new double[] {oOff[0] + dxFt, oOff[1] + dyFt});
							progress = true;
							break;
						}
					}
				}
			}
			// Fallback if disconnected: place to the east of current maxEastFt
			if (!progress && resolvedOff.size() < tiles.size()) {
				double maxEast = Double.NEGATIVE_INFINITY;
				double refMidY = 0.0;
				for (var e : resolvedOff.entrySet()) {
					ExtentFt ext = localExt.get(e.getKey());
					maxEast = Math.max(maxEast, e.getValue()[0] + ext.east());
					refMidY = e.getValue()[1] + 0.5 * (ext.south() + ext.north());
				}
				for (Row t : tiles) {
					if (!resolvedOff.containsKey(t.id())) {
						ExtentFt mExt = localExt.get(t.id());
						resolvedOff.put(t.id(),
								new double[] {maxEast - mExt.west(), refMidY - 0.5 * (mExt.south() + mExt.north())});
						progress = true;
						break;
					}
				}
			}
		}

		List<TilePlacement> out = new ArrayList<>(tiles.size());
		for (Row t : tiles) {
			double[] off = resolvedOff.getOrDefault(t.id(), new double[] {0.0, 0.0});
			ExtentFt le = localExt.get(t.id());
			ExtentFt we = new ExtentFt(le.west() + off[0], le.east() + off[0], le.south() + off[1],
					le.north() + off[1]);
			Map<String, Object> titleJson = t.map("title_json");
			String title = titleJson.get("text") instanceof String s && !s.isBlank() ? s : Ref.of(Ref.SHEET, t.id());
			out.add(new TilePlacement(t, Ref.of(Ref.SHEET, t.id()), title, t.str("status"), off[0], off[1], le, we));
		}
		return out;
	}

	// =========================================================================
	// 2. Edge Handoff Discovery & Cross-Tile Seam Checks
	// =========================================================================

	/**
	 * Extracts features touching {@code neighborSide} of {@code neighborSheet} and translates their
	 * border crossing coordinates directly into the new adjacent tile's local `[x, y]` units!
	 */
	public static List<Map<String, Object>> computeEdgeHandoffs(
		Tx tx, Row neighborSheet, String sideRaw, double[] neighborOffFt, double[] newTileOffFt, Unit newUnit) {
		ResolvedSheet rs = CartoChecker.resolve(tx, neighborSheet);
		String side = sideRaw.trim().toUpperCase(Locale.ROOT);
		ExtentFt nExt = rs.extentFt;
		double tolFt = Math.max(2640.0, Math.min(nExt.width(), nExt.height()) * 0.03);
		List<Map<String, Object>> handoffs = new ArrayList<>();

		for (ElementModel m : rs.byKey.values()) {
			if ("PLANNED".equals(m.status) || "GONE".equals(m.status)) {
				continue;
			}
			double[][] pts = m.curveFt != null ? m.curveFt : m.rawPtsFt;
			if ("COAST".equals(m.kind) && pts != null && pts.length >= 2) {
				pts = CartoGeometry.extendCoastToEdges(pts, nExt);
			}
			if (pts == null || pts.length == 0) {
				continue;
			}
			List<double[]> edgeHits = findEdgeContacts(pts, m.closed, nExt, side, tolFt);
			if (edgeHits.isEmpty()) {
				continue;
			}
			var item = new LinkedHashMap<String, Object>();
			item.put("key", m.key);
			item.put("kind", m.kind);
			if (m.name != null && !m.name.isBlank()) {
				item.put("name", m.name);
			}
			if (edgeHits.size() == 1 || !m.closed) {
				double[] hit = edgeHits.get(0);
				double wx = hit[0] + neighborOffFt[0];
				double wy = hit[1] + neighborOffFt[1];
				item.put("at_shared_edge", List.of(CartoGeometry.roundUnit(newUnit.fromFeet(wx - newTileOffFt[0])),
						CartoGeometry.roundUnit(newUnit.fromFeet(wy - newTileOffFt[1]))));
			} else {
				double minAlong = Double.POSITIVE_INFINITY, maxAlong = Double.NEGATIVE_INFINITY;
				boolean verticalSeam = "EAST".equals(side) || "WEST".equals(side);
				double fixedWorld = verticalSeam
						? (("EAST".equals(side) ? nExt.east() : nExt.west()) + neighborOffFt[0])
						: (("NORTH".equals(side) ? nExt.north() : nExt.south()) + neighborOffFt[1]);
				for (double[] h : edgeHits) {
					double v = verticalSeam ? (h[1] + neighborOffFt[1]) : (h[0] + neighborOffFt[0]);
					minAlong = Math.min(minAlong, v);
					maxAlong = Math.max(maxAlong, v);
				}
				if (verticalSeam) {
					double lx = CartoGeometry.roundUnit(newUnit.fromFeet(fixedWorld - newTileOffFt[0]));
					item.put("span_on_shared_edge", List.of(
							List.of(lx, CartoGeometry.roundUnit(newUnit.fromFeet(minAlong - newTileOffFt[1]))),
							List.of(lx, CartoGeometry.roundUnit(newUnit.fromFeet(maxAlong - newTileOffFt[1])))));
				} else {
					double ly = CartoGeometry.roundUnit(newUnit.fromFeet(fixedWorld - newTileOffFt[1]));
					item.put("span_on_shared_edge", List.of(
							List.of(CartoGeometry.roundUnit(newUnit.fromFeet(minAlong - newTileOffFt[0])), ly),
							List.of(CartoGeometry.roundUnit(newUnit.fromFeet(maxAlong - newTileOffFt[0])), ly)));
				}
			}
			handoffs.add(item);
		}
		return handoffs;
	}

	/**
	 * Checks seam continuity (`SEAM_UNMATCHED`) between {@code sheet} and any abutting regional
	 * tiles in the campaign for major linear elements (`COAST`, `RIVER`, `ROAD`).
	 */
	public static List<Finding> checkTileSeams(Tx tx, Row sheet, ResolvedSheet rs) {
		String sc = sheet.str("scale");
		if (!"COUNTRY".equals(sc) && !"LOCAL".equals(sc)) {
			return List.of();
		}
		long cid = sheet.lng("campaign_id");
		List<Row> allTiles = tx.query("SELECT * FROM world_sheet WHERE campaign_id = ? AND scale = ? ORDER BY id", cid,
				sc);
		if (allTiles.size() < 2 || rs.byKey.isEmpty()) {
			return List.of();
		}
		List<TilePlacement> placements = resolveTilePlacements(tx, cid, allTiles);
		Map<Long, TilePlacement> byId = indexById(placements);
		TilePlacement self = byId.get(sheet.id());
		if (self == null) {
			return List.of();
		}

		List<Finding> findings = new ArrayList<>();
		Unit selfUnit = rs.unit;

		for (TilePlacement other : placements) {
			if (other.sheet().id() == sheet.id()) {
				continue;
			}
			// Only compare against LIVE sheets (or DRAFT if self is also DRAFT)
			if ("LIVE".equals(self.status()) && !"LIVE".equals(other.status())) {
				continue;
			}
			String sharedSideOnOther = sharedSeamSideOnOther(self.worldExtentFt(), other.worldExtentFt());
			if (sharedSideOnOther == null) {
				continue;
			}
			ResolvedSheet ors = CartoChecker.resolve(tx, other.sheet());
			if (ors.byKey.isEmpty()) {
				continue;
			}
			double tolFt = Math.max(2640.0, Math.min(ors.extentFt.width(), ors.extentFt.height()) * 0.03);
			for (ElementModel om : ors.byKey.values()) {
				if (!List.of("COAST", "RIVER", "ROAD").contains(om.kind) || "PLANNED".equals(om.status)
						|| "GONE".equals(om.status)) {
					continue;
				}
				double[][] opts = om.curveFt != null ? om.curveFt : om.rawPtsFt;
				if ("COAST".equals(om.kind) && opts != null && opts.length >= 2) {
					opts = CartoGeometry.extendCoastToEdges(opts, ors.extentFt);
				}
				List<double[]> hits = findEdgeContacts(opts, false, ors.extentFt, sharedSideOnOther, tolFt);
				for (double[] h : hits) {
					double wx = h[0] + other.offsetXFt();
					double wy = h[1] + other.offsetYFt();
					if (!self.worldExtentFt().contains(wx, wy, SEAM_MATCH_TOL_FT)) {
						continue;
					}
					double localX = wx - self.offsetXFt();
					double localY = wy - self.offsetYFt();
					boolean matched = false;
					for (ElementModel sm : rs.byKey.values()) {
						if (sm.accepts("SEAM_UNMATCHED")) {
							matched = true;
							break;
						}
						if (!om.kind.equals(sm.kind) || "PLANNED".equals(sm.status) || "GONE".equals(sm.status)) {
							continue;
						}
						double[][] spts = sm.curveFt != null ? sm.curveFt : sm.rawPtsFt;
						if ("COAST".equals(sm.kind) && spts != null && spts.length >= 2) {
							spts = CartoGeometry.extendCoastToEdges(spts, rs.extentFt);
						}
						if (spts != null
								&& CartoGeometry.distanceToPolyline(localX, localY, spts, false) <= SEAM_MATCH_TOL_FT) {
							matched = true;
							break;
						}
					}
					if (!matched) {
						double ux = CartoGeometry.roundUnit(selfUnit.fromFeet(localX));
						double uy = CartoGeometry.roundUnit(selfUnit.fromFeet(localY));
						findings.add(new Finding("SEAM_UNMATCHED", Level.WARN, List.of(om.key),
								om.kind + " '" + om.displayName() + "' on neighboring tile " + other.sheetRef() + " ("
										+ other.title() + ") crosses the shared border at [" + ux + ", " + uy + "] "
										+ selfUnit.name() + " with no matching " + om.kind + " within 3.5 miles.",
								"Continue the " + om.kind + " from [" + ux + ", " + uy
										+ "] on this sheet, or add 'SEAM_UNMATCHED' to accept on an element if it stops at the border."));
					}
				}
			}
		}
		return findings;
	}

	// =========================================================================
	// 3. Parent World Context for Settlement/Site Sheets (`world_map:FACTS`)
	// =========================================================================

	public static Map<String, Object> extractParentWorldContext(Tx tx, long cid, long targetLocId) {
		for (Row sh : tx.query(
				"SELECT * FROM world_sheet WHERE campaign_id = ? AND scale IN ('COUNTRY','LOCAL') ORDER BY CASE WHEN status='LIVE' THEN 0 ELSE 1 END, id",
				cid)) {
			OptionalElement match = findPlaceOnSheet(tx, sh, targetLocId);
			if (match == null) {
				continue;
			}
			ResolvedSheet rs = match.rs();
			ElementModel place = match.el();
			var ctx = new LinkedHashMap<String, Object>();
			ctx.put("parent_sheet", Ref.of(Ref.SHEET, sh.id()));
			ctx.put("place_key", place.key);
			ctx.put("place_kind", place.kind);
			if (place.population != null) {
				ctx.put("population", place.population);
				Map<?, ?> dials = place.props.get("dials") instanceof Map<?, ?> dm ? dm : null;
				ctx.put("derived_settlement_targets",
						PopulationModel.derive(place.population, place.kind, dials).toMap());
			}
			boolean coastal = place.facts.stream().anyMatch(f -> Boolean.TRUE.equals(f.get("coastal")));
			if (!coastal && place.atFt != null && !rs.sea.seaPolygonsFt().isEmpty()) {
				for (double[][] sp : rs.sea.seaPolygonsFt()) {
					if (CartoGeometry.distanceToPolyline(place.atFt[0], place.atFt[1], sp, true) <= 2.5 * 5280.0) {
						coastal = true;
						break;
					}
				}
			}
			ctx.put("coastal", coastal);
			if (coastal && place.atFt != null && !rs.sea.seaPolygonsFt().isEmpty()) {
				// Probe 8 compass directions 3 miles out to report which side the open sea lies on!
				List<String> seaDirs = new ArrayList<>();
				String[] octs = {"N", "NE", "E", "SE", "S", "SW", "W", "NW"};
				for (int i = 0; i < 8; i++) {
					double rad = CartoMath.degToRad(i * 45.0);
					double px = place.atFt[0] + StrictMath.sin(rad) * 3.0 * 5280.0;
					double py = place.atFt[1] + StrictMath.cos(rad) * 3.0 * 5280.0;
					if (rs.sea.isSea(px, py)) {
						seaDirs.add(octs[i]);
					}
				}
				if (!seaDirs.isEmpty()) {
					ctx.put("sea_bearings", seaDirs);
				}
			}
			// Find incoming ROAD, TRACK, RIVER, STREAM bearings within 2.5 miles of the settlement!
			if (place.atFt != null) {
				List<Map<String, Object>> approaches = new ArrayList<>();
				double probeRadiusFt = 2.5 * 5280.0;
				double sampleOutFt = 5.0 * 5280.0;
				for (ElementModel line : rs.byKey.values()) {
					if (!List.of("ROAD", "TRACK", "RIVER", "STREAM").contains(line.kind) || line.curveFt == null
							|| line.curveFt.length < 2) {
						continue;
					}
					CartoGeometry.Projection proj = CartoGeometry.projectOntoPolyline(place.atFt[0], place.atFt[1],
							line.curveFt, false);
					if (proj.distance() > probeRadiusFt) {
						continue;
					}
					double totalLen = Math.max(1.0, CartoGeometry.polylineLength(line.curveFt, false));
					double df = Math.min(0.45, sampleOutFt / totalLen);
					List<String> dirs = new ArrayList<>();
					if (proj.fraction() > 0.04) {
						double[] prevPt = CartoGeometry.pointAtFraction(line.curveFt,
								Math.max(0.0, proj.fraction() - df));
						dirs.add(CartoGeometry.octantBearing(place.atFt[0], place.atFt[1], prevPt[0], prevPt[1]));
					}
					if (proj.fraction() < 0.96) {
						double[] nextPt = CartoGeometry.pointAtFraction(line.curveFt,
								Math.min(1.0, proj.fraction() + df));
						String b = CartoGeometry.octantBearing(place.atFt[0], place.atFt[1], nextPt[0], nextPt[1]);
						if (!dirs.contains(b)) {
							dirs.add(b);
						}
					}
					var app = new LinkedHashMap<String, Object>();
					app.put("key", line.key);
					app.put("kind", line.kind);
					if (line.name != null && !line.name.isBlank()) {
						app.put("name", line.name);
					}
					app.put("bearings_from_settlement", dirs);
					approaches.add(app);
				}
				if (!approaches.isEmpty()) {
					ctx.put("approaches", approaches);
				}
			}
			return ctx;
		}
		return null;
	}

	private record OptionalElement(ResolvedSheet rs, ElementModel el) {
	}

	private static OptionalElement findPlaceOnSheet(Tx tx, Row sheet, long targetLocId) {
		OptionalCount check = new OptionalCount(tx.count(
				"SELECT COUNT(*) FROM world_element WHERE sheet_id = ? AND location_id = ?", sheet.id(), targetLocId));
		if (check.count == 0) {
			return null;
		}
		ResolvedSheet rs = CartoChecker.resolve(tx, sheet);
		List<ElementModel> list = rs.byLocationId.get(targetLocId);
		return (list == null || list.isEmpty()) ? null : new OptionalElement(rs, list.get(0));
	}

	private record OptionalCount(long count) {
	}

	// =========================================================================
	// 4. Stitched Multi-Tile World Overview Composition
	// =========================================================================

	/**
	 * Selects the campaign's regional (`COUNTRY`) tiles for an overview render (or an explicit
	 * `sheetRefs` subset when provided), resolves their unified world offsets, stitches cross-seam
	 * coastlines/rivers/roads, computes per-tile sea fills and uncharted *Terra Incognita*
	 * quadrants, and returns a composite {@link ResolvedSheet} ready for {@link Cartographer}.
	 */
	public static ComposedOverview composeOverview(
		Tx tx, Row campaign, List<String> explicitSheetRefs, String audience, Integer asOfDay, boolean showTileGrid) {
		long cid = campaign.id();
		List<Row> allCountry = tx
				.query("SELECT * FROM world_sheet WHERE campaign_id = ? AND scale = 'COUNTRY' ORDER BY id", cid);
		if (allCountry.isEmpty()) {
			allCountry = tx.query("SELECT * FROM world_sheet WHERE campaign_id = ? AND scale = 'LOCAL' ORDER BY id",
					cid);
		}
		List<TilePlacement> allPlacements = resolveTilePlacements(tx, cid, allCountry);
		List<TilePlacement> selected = new ArrayList<>();
		if (explicitSheetRefs != null && !explicitSheetRefs.isEmpty()) {
			Set<String> wanted = new LinkedHashSet<>(explicitSheetRefs);
			for (TilePlacement tp : allPlacements) {
				if (wanted.contains(tp.sheetRef())) {
					selected.add(tp);
				}
			}
		} else {
			boolean anyLive = allPlacements.stream().anyMatch(tp -> "LIVE".equals(tp.status()));
			for (TilePlacement tp : allPlacements) {
				if ("LIVE".equals(tp.status())) {
					selected.add(tp);
				} else if ("GM".equalsIgnoreCase(audience) || !anyLive) {
					// Include DRAFT expansion tiles for GM (or when all tiles are still in DRAFT)
					boolean shadowedByLive = allPlacements.stream().anyMatch(o -> o != tp && "LIVE".equals(o.status())
							&& boxesSubstantiallyOverlap(tp.worldExtentFt(), o.worldExtentFt()));
					if (!shadowedByLive) {
						selected.add(tp);
					}
				}
			}
		}
		if (selected.isEmpty()) {
			throw se.hirt.mcp.rpg.protocol.RpgException
					.notFound("No COUNTRY or LOCAL world_map sheets exist in " + Ref.of(Ref.CAMPAIGN, cid) + ".");
		}

		double minW = Double.POSITIVE_INFINITY, maxE = Double.NEGATIVE_INFINITY;
		double minS = Double.POSITIVE_INFINITY, maxN = Double.NEGATIVE_INFINITY;
		for (TilePlacement tp : selected) {
			minW = Math.min(minW, tp.worldExtentFt().west());
			maxE = Math.max(maxE, tp.worldExtentFt().east());
			minS = Math.min(minS, tp.worldExtentFt().south());
			maxN = Math.max(maxN, tp.worldExtentFt().north());
		}
		ExtentFt compositeExtent = new ExtentFt(minW, maxE, minS, maxN);
		CanvasTransformInfo cxf = new CanvasTransformInfo(
				CartoGeometry.ROUGH_MIN_REF_PX * CartoGeometry.CanvasTransform.forView(compositeExtent).feetPerRefPx());

		Map<String, ElementModel> mergedByKey = new LinkedHashMap<>();
		Map<Long, List<ElementModel>> mergedByLocId = new LinkedHashMap<>();
		Set<Long> seenPlaceLocIds = new LinkedHashSet<>();
		List<double[][]> allSeaPolys = new ArrayList<>();
		List<double[][]> allSeaIslandHoles = new ArrayList<>();
		Map<Long, List<Row>> mergedLocFacts = new LinkedHashMap<>();

		for (int tIdx = 0; tIdx < selected.size(); tIdx++) {
			TilePlacement tp = selected.get(tIdx);
			ResolvedSheet trs = CartoChecker.resolve(tx, tp.sheet(), asOfDay);
			mergedLocFacts.putAll(trs.locationFactsByLocId);
			String prefix = "t" + (tIdx + 1) + "_";

			// Build this tile's roughened sea polygons in its own rectangular tile frame (with tiny 4ft seam pad
			// on shared internal edges so abutting sea tiles join with zero antialiasing hairline!)
			List<CoastInput> tileCoasts = new ArrayList<>();
			List<double[][]> tileSeaIslands = new ArrayList<>();
			for (ElementModel m : trs.byKey.values()) {
				if ("PLAYER".equalsIgnoreCase(audience) && "GM_ONLY".equals(m.visibility)) {
					continue;
				}
				if (!m.existedAsOf || "PLANNED".equals(m.status) || "GONE".equals(m.status)) {
					continue;
				}
				if ("COAST".equals(m.kind) && m.rawPtsFt != null && m.rawPtsFt.length >= 2) {
					double[][] extPts = CartoGeometry.extendCoastToEdges(m.rawPtsFt, trs.extentFt);
					if (m.roughen > 0.0 && !"STRAIGHT".equals(m.curve)) {
						extPts = CartoGeometry.rough(extPts, false, m.roughen, cxf.roughMinFt);
					}
					if (!"STRAIGHT".equals(m.curve) && extPts.length >= 3) {
						extPts = CartoGeometry.splineFixed(extPts, false, m.corners, 4);
					}
					double[] landHas = resolveTileLandHas(m, trs);
					tileCoasts.add(new CoastInput(extPts, landHas[0], landHas[1]));
				} else if ("ISLAND".equals(m.kind) && m.curveFt != null && m.curveFt.length >= 3) {
					tileSeaIslands.add(m.curveFt);
				}
			}
			if (!tileCoasts.isEmpty()) {
				SeaGeometry tSea = CartoGeometry.buildSeaPolygons(trs.extentFt, tileCoasts, tileSeaIslands);
				for (double[][] sp : tSea.seaPolygonsFt()) {
					allSeaPolys.add(shiftAndPadInternalSeamPoly(sp, trs.extentFt, tp, selected));
				}
				for (double[][] ih : tSea.islandHolesFt()) {
					allSeaIslandHoles.add(shiftPoints(ih, tp.offsetXFt(), tp.offsetYFt()));
				}
			}

			// Translate elements into unified world feet
			for (ElementModel m : trs.byKey.values()) {
				if (m.kindSpec != null && m.kindSpec.isPlaceOrCrossing() && m.locationId != null
						&& !seenPlaceLocIds.add(m.locationId)) {
					continue; // Deduplicate border place bound to the same campaign location
				}
				String mergedKey = mergedByKey.containsKey(m.key) ? prefix + m.key : m.key;
				ElementModel shifted = shiftElement(m, mergedKey, tp.offsetXFt(), tp.offsetYFt(), trs.extentFt);
				mergedByKey.put(mergedKey, shifted);
				if (shifted.locationId != null) {
					mergedByLocId.computeIfAbsent(shifted.locationId, k -> new ArrayList<>()).add(shifted);
				}
			}
		}

		// Stitch contiguous cross-seam COAST, RIVER, STREAM, ROAD, TRACK & BORDER polylines
		stitchCrossTilePolylines(mergedByKey, selected);

		// Compute uncharted rectangles inside compositeExtent not covered by any selected tile
		List<ExtentFt> uncharted = computeUnchartedRectangles(compositeExtent, selected);

		// Build synthetic overview Row header
		Row first = selected.get(0).sheet();
		var titleJson = new LinkedHashMap<String, Object>();
		titleJson.put("text", campaign.str("name") != null && !campaign.str("name").isBlank() ? campaign.str("name")
				: "World Overview");
		titleJson.put("subtitle", selected.size() + " Regional Tiles");
		titleJson.put("position", "AUTO");

		var rowMap = new LinkedHashMap<String, Object>();
		rowMap.put("id", first.id());
		rowMap.put("campaign_id", cid);
		rowMap.put("location_id", first.lng("location_id"));
		rowMap.put("scale", "COUNTRY");
		rowMap.put("unit", first.str("unit"));
		rowMap.put("origin_location_id", first.get("origin_location_id"));
		rowMap.put("origin_name", first.str("origin_name"));
		rowMap.put("extent_ft_json", Json.write(compositeExtent.toFeetMap()));
		rowMap.put("title_json", Json.write(titleJson));
		rowMap.put("compass", "AUTO");
		rowMap.put("scale_bar", "IN_TITLE");
		rowMap.put("style_json", "{}");
		rowMap.put("status", selected.stream().allMatch(t -> "LIVE".equals(t.status())) ? "LIVE" : "DRAFT");
		long revSum = selected.stream().mapToLong(t -> t.sheet().lng("revision")).sum();
		rowMap.put("revision", revSum);
		Row syntheticSheet = new Row(rowMap);

		SeaGeometry unionSea = new SeaGeometry(allSeaPolys, allSeaIslandHoles);
		ResolvedSheet compositeRs = new ResolvedSheet(syntheticSheet, compositeExtent,
				Collections.unmodifiableMap(mergedByKey), mergedByLocId, unionSea, 0.0, Collections.emptyMap(),
				List.of(), mergedLocFacts);
		OverviewSpec spec = new OverviewSpec(selected, uncharted, unionSea, showTileGrid);
		return new ComposedOverview(compositeRs, spec, selected);
	}

	private record CanvasTransformInfo(double roughMinFt) {
	}

	private static ElementModel shiftElement(
		ElementModel src, String newKey, double dxFt, double dyFt, ExtentFt srcTileExtent) {
		var rowVals = new LinkedHashMap<String, Object>();
		rowVals.put("id", src.row.get("id"));
		rowVals.put("campaign_id", src.row.get("campaign_id"));
		rowVals.put("sheet_id", src.row.get("sheet_id"));
		rowVals.put("element_key", newKey);
		rowVals.put("kind", src.kind);
		rowVals.put("name", src.name);
		rowVals.put("short_name", src.shortName);
		rowVals.put("geometry_form", src.form.name());
		rowVals.put("geometry_ft_json", src.row.get("geometry_ft_json"));

		// Shift properties containing feet coordinates (land_has_ft)
		Map<String, Object> props = new LinkedHashMap<>(src.props);
		if (props.get("land_has_ft") instanceof List<?> lh && lh.size() == 2 && lh.get(0) instanceof Number lx
				&& lh.get(1) instanceof Number ly) {
			props.put("land_has_ft", List.of(lx.doubleValue() + dxFt, ly.doubleValue() + dyFt));
		}
		rowVals.put("properties_json", Json.write(props));

		Map<String, Object> label = new LinkedHashMap<>(src.label);
		if (label.get("at_ft") instanceof List<?> la && la.size() == 2 && la.get(0) instanceof Number ax
				&& la.get(1) instanceof Number ay) {
			label.put("at_ft", List.of(ax.doubleValue() + dxFt, ay.doubleValue() + dyFt));
		}
		rowVals.put("label_json", Json.write(label));

		rowVals.put("location_id", src.locationId);
		rowVals.put("connection_id", src.connectionId);
		rowVals.put("origin", src.origin);
		rowVals.put("sources_json", Json.write(src.sources));
		rowVals.put("rank", src.rank);
		rowVals.put("visibility", src.visibility);
		rowVals.put("population", src.population);
		rowVals.put("status", src.status);
		rowVals.put("since_day", src.sinceDay);
		rowVals.put("until_day", src.untilDay);
		rowVals.put("due_day", src.dueDay);
		rowVals.put("due_label", src.dueLabel);
		rowVals.put("facts_json", Json.write(src.facts));
		rowVals.put("accept_json", Json.write(new ArrayList<>(src.accept)));
		rowVals.put("revision", src.row.get("revision"));

		ElementModel out = new ElementModel(new Row(rowVals), src.status, src.population, src.sinceDay, src.untilDay,
				src.existedAsOf);
		if (src.atFt != null) {
			out.atFt = new double[] {src.atFt[0] + dxFt, src.atFt[1] + dyFt};
		}
		if (src.rawPtsFt != null) {
			double[][] baseRaw = "COAST".equals(src.kind) && src.rawPtsFt.length >= 2
					? CartoGeometry.extendCoastToEdges(src.rawPtsFt, srcTileExtent) : src.rawPtsFt;
			out.rawPtsFt = shiftPoints(baseRaw, dxFt, dyFt);
		}
		if (src.curveFt != null) {
			out.curveFt = shiftPoints(src.curveFt, dxFt, dyFt);
		}
		if (!src.partsFt.isEmpty()) {
			List<double[][]> pList = new ArrayList<>(src.partsFt.size());
			for (double[][] p : src.partsFt) {
				pList.add(shiftPoints(p, dxFt, dyFt));
			}
			out.partsFt = pList;
		}
		if (!src.partBoxesFt.isEmpty()) {
			List<double[]> bList = new ArrayList<>(src.partBoxesFt.size());
			for (double[] b : src.partBoxesFt) {
				bList.add(new double[] {b[0], b[1], b[2] + dxFt, b[3] + dyFt, b[4]});
			}
			out.partBoxesFt = bList;
		}
		out.closed = src.closed;
		return out;
	}

	private static void stitchCrossTilePolylines(Map<String, ElementModel> byKey, List<TilePlacement> selectedTiles) {
		if (selectedTiles.size() < 2) {
			return;
		}
		List<String> stitchKinds = List.of("COAST", "RIVER", "STREAM", "ROAD", "TRACK", "BORDER");
		double stitchDistFt = 2.6 * 5280.0;
		boolean mergedAny = true;
		while (mergedAny) {
			mergedAny = false;
			List<ElementModel> candidates = new ArrayList<>();
			for (ElementModel m : byKey.values()) {
				if (!m.closed && stitchKinds.contains(m.kind) && m.rawPtsFt != null && m.rawPtsFt.length >= 2) {
					candidates.add(m);
				}
			}
			outer: for (int i = 0; i < candidates.size(); i++) {
				ElementModel a = candidates.get(i);
				for (int j = i + 1; j < candidates.size(); j++) {
					ElementModel b = candidates.get(j);
					if (!a.kind.equals(b.kind) || Objects.equals(a.row.get("sheet_id"), b.row.get("sheet_id"))
							|| !Objects.equals(a.visibility, b.visibility)) {
						continue;
					}
					double[][] joinedRaw = tryConcatPolylines(a.rawPtsFt, b.rawPtsFt, stitchDistFt);
					if (joinedRaw != null) {
						a.rawPtsFt = joinedRaw;
						if (a.curveFt != null && b.curveFt != null) {
							double[][] joinedCurve = tryConcatPolylines(a.curveFt, b.curveFt, stitchDistFt * 1.3);
							if (joinedCurve != null) {
								a.curveFt = joinedCurve;
							}
						}
						byKey.remove(b.key);
						mergedAny = true;
						break outer;
					}
				}
			}
		}
	}

	private static double[][] tryConcatPolylines(double[][] a, double[][] b, double tolFt) {
		double[] a0 = a[0], a1 = a[a.length - 1];
		double[] b0 = b[0], b1 = b[b.length - 1];
		if (StrictMath.hypot(a1[0] - b0[0], a1[1] - b0[1]) <= tolFt) {
			return concat(a, false, b, false);
		}
		if (StrictMath.hypot(a1[0] - b1[0], a1[1] - b1[1]) <= tolFt) {
			return concat(a, false, b, true);
		}
		if (StrictMath.hypot(a0[0] - b1[0], a0[1] - b1[1]) <= tolFt) {
			return concat(b, false, a, false);
		}
		if (StrictMath.hypot(a0[0] - b0[0], a0[1] - b0[1]) <= tolFt) {
			return concat(b, true, a, false);
		}
		return null;
	}

	private static double[][] concat(double[][] first, boolean revFirst, double[][] second, boolean revSecond) {
		double[][] f = CartoGeometry.copyPoints(first);
		if (revFirst) {
			CartoGeometry.reverseInPlace(f);
		}
		double[][] s = CartoGeometry.copyPoints(second);
		if (revSecond) {
			CartoGeometry.reverseInPlace(s);
		}
		// Fuse the meeting seam vertex smoothly at midpoint
		double mx = 0.5 * (f[f.length - 1][0] + s[0][0]);
		double my = 0.5 * (f[f.length - 1][1] + s[0][1]);
		double[][] out = new double[f.length + s.length - 1][2];
		for (int i = 0; i < f.length - 1; i++) {
			out[i] = f[i];
		}
		out[f.length - 1] = new double[] {mx, my};
		for (int i = 1; i < s.length; i++) {
			out[f.length - 1 + i] = s[i];
		}
		return out;
	}

	private static List<ExtentFt> computeUnchartedRectangles(ExtentFt composite, List<TilePlacement> tiles) {
		TreeSet<Double> xs = new TreeSet<>();
		TreeSet<Double> ys = new TreeSet<>();
		xs.add(composite.west());
		xs.add(composite.east());
		ys.add(composite.south());
		ys.add(composite.north());
		for (TilePlacement tp : tiles) {
			xs.add(tp.worldExtentFt().west());
			xs.add(tp.worldExtentFt().east());
			ys.add(tp.worldExtentFt().south());
			ys.add(tp.worldExtentFt().north());
		}
		List<Double> xList = new ArrayList<>(xs);
		List<Double> yList = new ArrayList<>(ys);
		List<ExtentFt> uncharted = new ArrayList<>();
		for (int iy = 0; iy < yList.size() - 1; iy++) {
			double y0 = yList.get(iy), y1 = yList.get(iy + 1);
			if (y1 - y0 < 528.0) {
				continue;
			}
			double cy = 0.5 * (y0 + y1);
			for (int ix = 0; ix < xList.size() - 1; ix++) {
				double x0 = xList.get(ix), x1 = xList.get(ix + 1);
				if (x1 - x0 < 528.0) {
					continue;
				}
				double cx = 0.5 * (x0 + x1);
				boolean covered = false;
				for (TilePlacement tp : tiles) {
					if (tp.worldExtentFt().contains(cx, cy, 10.0)) {
						covered = true;
						break;
					}
				}
				if (!covered) {
					uncharted.add(new ExtentFt(x0, x1, y0, y1));
				}
			}
		}
		return uncharted;
	}

	// =========================================================================
	// Small Geometry Helpers
	// =========================================================================

	private static double[][] shiftPoints(double[][] pts, double dx, double dy) {
		double[][] out = new double[pts.length][2];
		for (int i = 0; i < pts.length; i++) {
			out[i][0] = pts[i][0] + dx;
			out[i][1] = pts[i][1] + dy;
		}
		return out;
	}

	private static double[][] shiftAndPadInternalSeamPoly(
		double[][] seaPolyLocal, ExtentFt localExt, TilePlacement self, List<TilePlacement> all) {
		double padFt = 60.0; // tiny ~60 ft overlap across shared multi-mile ocean borders eliminates subpixel seams
		boolean hasEastNeighbor = all.stream()
				.anyMatch(o -> o != self && Math.abs(o.worldExtentFt().west() - self.worldExtentFt().east()) < 500.0);
		boolean hasNorthNeighbor = all.stream()
				.anyMatch(o -> o != self && Math.abs(o.worldExtentFt().south() - self.worldExtentFt().north()) < 500.0);
		double[][] out = new double[seaPolyLocal.length][2];
		for (int i = 0; i < seaPolyLocal.length; i++) {
			double x = seaPolyLocal[i][0];
			double y = seaPolyLocal[i][1];
			if (hasEastNeighbor && Math.abs(x - localExt.east()) < 5.0) {
				x += padFt;
			}
			if (hasNorthNeighbor && Math.abs(y - localExt.north()) < 5.0) {
				y += padFt;
			}
			out[i][0] = x + self.offsetXFt();
			out[i][1] = y + self.offsetYFt();
		}
		return out;
	}

	private static double[] resolveTileLandHas(ElementModel coast, ResolvedSheet rs) {
		if (coast.props.get("land_has_ft") instanceof List<?> pt && pt.size() == 2 && pt.get(0) instanceof Number x
				&& pt.get(1) instanceof Number y) {
			return new double[] {x.doubleValue(), y.doubleValue()};
		}
		if (coast.props.get("land_has") instanceof String key) {
			ElementModel ref = rs.byKey.get(key);
			if (ref != null && ref.atFt != null) {
				return ref.atFt;
			}
		}
		return new double[] {0.5 * (rs.extentFt.west() + rs.extentFt.east()),
				0.5 * (rs.extentFt.south() + rs.extentFt.north())};
	}

	private static List<double[]> findEdgeContacts(
		double[][] pts, boolean closed, ExtentFt ext, String side, double tolFt) {
		List<double[]> hits = new ArrayList<>();
		if (pts == null || pts.length == 0) {
			return hits;
		}
		if (!closed) {
			// Check start and end vertices first for open linear features
			for (double[] endPt : new double[][] {pts[0], pts[pts.length - 1]}) {
				if (isNearSide(endPt[0], endPt[1], ext, side, tolFt)) {
					hits.add(endPt);
				}
			}
			if (!hits.isEmpty()) {
				return hits;
			}
		}
		for (double[] p : pts) {
			if (isNearSide(p[0], p[1], ext, side, tolFt)) {
				hits.add(p);
			}
		}
		return hits;
	}

	private static boolean isNearSide(double x, double y, ExtentFt ext, String side, double tolFt) {
		return switch (side) {
		case "EAST", "E" -> Math.abs(x - ext.east()) <= tolFt && y >= ext.south() - tolFt && y <= ext.north() + tolFt;
		case "WEST", "W" -> Math.abs(x - ext.west()) <= tolFt && y >= ext.south() - tolFt && y <= ext.north() + tolFt;
		case "NORTH", "N" -> Math.abs(y - ext.north()) <= tolFt && x >= ext.west() - tolFt && x <= ext.east() + tolFt;
		case "SOUTH", "S" -> Math.abs(y - ext.south()) <= tolFt && x >= ext.west() - tolFt && x <= ext.east() + tolFt;
		default -> false;
		};
	}

	private static String sharedSeamSideOnOther(ExtentFt self, ExtentFt other) {
		double tol = 1000.0; // ~0.2 mile tolerance
		boolean overlapY = Math.min(self.north(), other.north()) - Math.max(self.south(), other.south()) > tol;
		boolean overlapX = Math.min(self.east(), other.east()) - Math.max(self.west(), other.west()) > tol;
		if (overlapY && Math.abs(self.west() - other.east()) <= tol) {
			return "EAST"; // self is EAST of other -> touches other's EAST edge
		}
		if (overlapY && Math.abs(self.east() - other.west()) <= tol) {
			return "WEST"; // self is WEST of other -> touches other's WEST edge
		}
		if (overlapX && Math.abs(self.south() - other.north()) <= tol) {
			return "NORTH"; // self is NORTH of other -> touches other's NORTH edge
		}
		if (overlapX && Math.abs(self.north() - other.south()) <= tol) {
			return "SOUTH"; // self is SOUTH of other -> touches other's SOUTH edge
		}
		return null;
	}

	private static boolean boxesSubstantiallyOverlap(ExtentFt a, ExtentFt b) {
		double ox = Math.min(a.east(), b.east()) - Math.max(a.west(), b.west());
		double oy = Math.min(a.north(), b.north()) - Math.max(a.south(), b.south());
		if (ox <= 0.0 || oy <= 0.0) {
			return false;
		}
		double minArea = Math.min(a.width() * a.height(), b.width() * b.height());
		return (ox * oy) > 0.5 * minArea;
	}

	private static Map<Long, TilePlacement> indexById(List<TilePlacement> list) {
		Map<Long, TilePlacement> out = new LinkedHashMap<>();
		for (TilePlacement tp : list) {
			out.put(tp.sheet().id(), tp);
		}
		return out;
	}

	private static Long parseSheetId(String ref) {
		if (ref != null && ref.startsWith(Ref.SHEET + ":")) {
			try {
				return Ref.id(ref, Ref.SHEET);
			} catch (RuntimeException ignored) {
			}
		}
		return null;
	}
}
