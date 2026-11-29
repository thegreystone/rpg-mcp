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
package se.hirt.mcp.rpg.maps;

import se.hirt.mcp.rpg.maps.carto.CartoChecker;
import se.hirt.mcp.rpg.maps.carto.CartoChecker.ElementModel;
import se.hirt.mcp.rpg.maps.carto.CartoChecker.ResolvedLeg;
import se.hirt.mcp.rpg.maps.carto.CartoChecker.ResolvedSheet;
import se.hirt.mcp.rpg.maps.carto.CartoGeometry;
import se.hirt.mcp.rpg.persistence.Row;
import se.hirt.mcp.rpg.persistence.Tx;
import se.hirt.mcp.rpg.protocol.Ref;
import se.hirt.mcp.rpg.world.WorldService;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * Single read-only facade between semantic travel / regional anchoring and saved geographic shapes.
 * <p>
 * {@code LIVE} declarative {@code world_sheet} records answer first — ordered from finest scale
 * ({@code SITE < SETTLEMENT < LOCAL < COUNTRY}) then lowest {@code sheet.id}. Legacy
 * {@code map_feature} rows answer only when no {@code LIVE} sheet resolves the request. Every
 * answer names its coordinate frame ({@code sheet:N} or {@code atlas:N}) and reports coordinates in
 * that frame's feet.
 */
public final class WorldGeography {

	/** Resolved route stretch for a campaign {@code location_connection}. */
	public record RouteResult(String frameRef, boolean isSheet, long frameId, String sourceRef, long startLocationId,
			List<List<Double>> pathFt, double widthFt, String precision) {
	}

	/**
	 * Resolved point placement for a campaign {@code location} (or its nearest mapped ancestor).
	 */
	public record PlaceResult(String frameRef, boolean isSheet, long frameId, String sourceRef, List<Double> positionFt,
			String precision) {
	}

	/** Terrain cover polygon or linear watercourse near a coordinate box in a named frame. */
	public record TerrainFeature(String kind, boolean isPath, List<List<Double>> pointsFt, Double widthFt) {
		public Map<String, Object> toLocalFeature(double ox, double oy) {
			List<List<Double>> local = pointsFt.stream().map(p -> List.of(p.get(0) - ox, p.get(1) - oy)).toList();
			var item = new LinkedHashMap<String, Object>();
			item.put("kind", kind);
			item.put("material", kind);
			item.put(isPath ? "path_ft" : "polygon_ft", local);
			if (widthFt != null) {
				item.put("width_ft", widthFt);
			}
			return item;
		}
	}

	private WorldGeography() {
	}

	// =========================================================================
	// Route lookup (connection -> splined unroughened polyline in frame feet)
	// =========================================================================

	public static Optional<RouteResult> route(Tx tx, long campaignId, long connectionId) {
		for (Row sheet : liveSheetsOrdered(tx, campaignId)) {
			ResolvedSheet rs = CartoChecker.resolve(tx, sheet);
			ResolvedLeg leg = rs.primaryLeg(connectionId);
			if (leg != null && leg.pointsFt() != null && leg.pointsFt().length >= 2) {
				List<List<Double>> pts = toPointList(leg.pointsFt());
				double width = leg.widthFt() != null && leg.widthFt() > 0.0 ? leg.widthFt()
						: defaultWayWidthFt(leg.wayKind());
				return Optional.of(new RouteResult(Ref.of(Ref.SHEET, sheet.id()), true, sheet.id(),
						Ref.of(Ref.SHEET, sheet.id()) + "#" + leg.wayKey(), leg.startLocationId(), pts, width,
						"GEOMETRIC"));
			}
		}

		// Legacy map_feature fallback when no LIVE sheet resolves this connection
		Optional<Row> legacy = MapAuthoringService.regionalFeature(tx, campaignId,
				Ref.of(Ref.CONNECTION, connectionId));
		if (legacy.isEmpty()) {
			return Optional.empty();
		}
		Row feature = legacy.get();
		List<List<Double>> pts = extractCoordinates(feature.map("geometry_json").get("coordinates"));
		if (pts.size() < 2) {
			return Optional.empty();
		}
		Row edge = tx.get("location_connection", connectionId);
		Map<String, Object> props = feature.map("properties_json");
		long startLocId = edge.lng("location_a_id");
		if (props.get("from_location_ref") instanceof String s && s.startsWith(Ref.LOCATION + ":")) {
			try {
				startLocId = Ref.id(s, Ref.LOCATION);
			} catch (RuntimeException ignored) {
			}
		}
		double width = SceneService.number(props, "width_ft", 10.0).doubleValue();
		String precision = props.get("coordinate_precision") == null ? "GEOMETRIC"
				: String.valueOf(props.get("coordinate_precision"));
		long atlasId = feature.lng("atlas_id");
		return Optional.of(new RouteResult("atlas:" + atlasId, false, atlasId, "map_feature:" + feature.id(),
				startLocId, pts, width, precision));
	}

	// =========================================================================
	// Place lookup (location + ancestor walk -> point in frame feet)
	// =========================================================================

	public static Optional<PlaceResult> place(Tx tx, long campaignId, long locationId) {
		List<Long> lineage = WorldService.lineage(tx, locationId);
		List<Row> liveSheets = liveSheetsOrdered(tx, campaignId);

		// LIVE sheets answer first (finest scale -> lowest sheet id) across self then ancestors
		if (!liveSheets.isEmpty()) {
			List<ResolvedSheet> resolved = new ArrayList<>(liveSheets.size());
			for (Row s : liveSheets) {
				resolved.add(CartoChecker.resolve(tx, s));
			}
			for (long candId : lineage) {
				for (ResolvedSheet rs : resolved) {
					List<ElementModel> matches = rs.byLocationId.get(candId);
					if (matches == null || matches.isEmpty()) {
						continue;
					}
					for (ElementModel m : matches) {
						if ("PLANNED".equals(m.status) || "GONE".equals(m.status)) {
							continue;
						}
						double[] pt = anchorOf(m);
						if (pt != null) {
							String prec = candId == locationId ? "GEOMETRIC" : "PARENT_AREA";
							return Optional.of(new PlaceResult(Ref.of(Ref.SHEET, rs.sheet.id()), true, rs.sheet.id(),
									Ref.of(Ref.SHEET, rs.sheet.id()) + "#" + m.key, List.of(pt[0], pt[1]), prec));
						}
					}
				}
			}
		}

		// Legacy map_feature fallback walking the same lineage
		for (long candId : lineage) {
			Optional<Row> found = MapAuthoringService.regionalFeature(tx, campaignId, Ref.of(Ref.LOCATION, candId));
			if (found.isEmpty()) {
				continue;
			}
			Row f = found.get();
			List<Double> pt = extractPoint(f.map("geometry_json").get("coordinates"));
			if (pt != null) {
				long atlasId = f.lng("atlas_id");
				String prec = candId == locationId ? "GEOMETRIC" : "PARENT_AREA";
				return Optional
						.of(new PlaceResult("atlas:" + atlasId, false, atlasId, "map_feature:" + f.id(), pt, prec));
			}
		}
		return Optional.empty();
	}

	// =========================================================================
	// Terrain query (named frame + bounds -> travel biome vocabulary)
	// =========================================================================

	public static List<TerrainFeature> terrainNear(
		Tx tx, long campaignId, String frameRef, double minXFt, double minYFt, double maxXFt, double maxYFt) {
		if (frameRef == null || frameRef.isBlank()) {
			return List.of();
		}
		if (frameRef.startsWith(Ref.SHEET + ":")) {
			long sheetId = Ref.id(frameRef, Ref.SHEET);
			Row sheet = tx.find("world_sheet", sheetId).orElse(null);
			if (sheet == null || sheet.lng("campaign_id") != campaignId) {
				return List.of();
			}
			ResolvedSheet rs = CartoChecker.resolve(tx, sheet);
			return terrainFromSheet(rs, minXFt, minYFt, maxXFt, maxYFt);
		}
		if (frameRef.startsWith("atlas:")) {
			long atlasId = Ref.id(frameRef, "atlas");
			return terrainFromLegacyAtlas(tx, campaignId, atlasId, minXFt, minYFt, maxXFt, maxYFt);
		}
		return List.of();
	}

	/** Terrain kind names covering a single point inside the named frame (for regionalAnchor). */
	public static List<String> terrainKindsAtPoint(Tx tx, long campaignId, String frameRef, double xFt, double yFt) {
		var kinds = new ArrayList<String>();
		if (frameRef.startsWith(Ref.SHEET + ":")) {
			Row sheet = tx.find("world_sheet", Ref.id(frameRef, Ref.SHEET)).orElse(null);
			if (sheet == null || sheet.lng("campaign_id") != campaignId) {
				return kinds;
			}
			ResolvedSheet rs = CartoChecker.resolve(tx, sheet);
			for (ElementModel m : rs.byKey.values()) {
				if ("PLANNED".equals(m.status) || "GONE".equals(m.status)) {
					continue;
				}
				String mapped = mapCoverOrWaterKind(m.kind);
				if (mapped == null || m.curveFt == null || m.curveFt.length < 3 || !m.closed) {
					continue;
				}
				if (CartoGeometry.pointInPolygon(xFt, yFt, m.curveFt)) {
					kinds.add(mapped);
				}
			}
			if (rs.sea.isSea(xFt, yFt)) {
				kinds.add("WATER");
			}
			return kinds;
		}
		if (frameRef.startsWith("atlas:")) {
			long atlasId = Ref.id(frameRef, "atlas");
			for (Row feature : tx.query(
					"SELECT * FROM map_feature WHERE campaign_id=? AND atlas_id=? ORDER BY id LIMIT 10000", campaignId,
					atlasId)) {
				Map<String, Object> shape = feature.map("geometry_json");
				if ("POLYGON".equalsIgnoreCase(String.valueOf(shape.get("type")))) {
					List<List<Double>> pts = extractCoordinates(shape.get("coordinates"));
					if (pts.size() >= 3 && CartoGeometry.pointInPolygon(xFt, yFt, toArray(pts))) {
						kinds.add(feature.str("kind"));
					}
				}
			}
		}
		return kinds;
	}

	/** Optional sheet metadata (latitude, longitude, radius, climate) when frame is a sheet. */
	public static Optional<Row> sheetRow(Tx tx, long campaignId, String frameRef) {
		if (frameRef == null || !frameRef.startsWith(Ref.SHEET + ":")) {
			return Optional.empty();
		}
		return tx.find("world_sheet", Ref.id(frameRef, Ref.SHEET)).filter(r -> r.lng("campaign_id") == campaignId);
	}

	// =========================================================================
	// Internal helpers
	// =========================================================================

	private static List<TerrainFeature> terrainFromSheet(
		ResolvedSheet rs, double minX, double minY, double maxX, double maxY) {
		var out = new ArrayList<TerrainFeature>();
		for (ElementModel m : rs.byKey.values()) {
			if ("PLANNED".equals(m.status) || "GONE".equals(m.status)) {
				continue;
			}
			if (m.curveFt == null || m.curveFt.length < 2) {
				continue;
			}
			boolean isWaterLine = "RIVER".equals(m.kind) || "STREAM".equals(m.kind);
			String mapped = isWaterLine ? "RIVER" : mapCoverOrWaterKind(m.kind);
			if (mapped == null) {
				continue;
			}
			double[] bb = CartoGeometry.boundingBox(m.curveFt);
			double pad = isWaterLine ? 60.0 : 0.0;
			if (bb[2] + pad < minX || bb[0] - pad > maxX || bb[3] + pad < minY || bb[1] - pad > maxY) {
				continue;
			}
			if (isWaterLine) {
				double w = m.props.get("width_ft") instanceof Number n && n.doubleValue() > 0.0 ? n.doubleValue()
						: ("RIVER".equals(m.kind) ? 20.0 : 8.0);
				out.add(new TerrainFeature("RIVER", true, toPointList(m.curveFt), w));
			} else if (m.curveFt.length >= 3) {
				out.add(new TerrainFeature(mapped, false, toPointList(m.curveFt), null));
			}
		}
		// Sea -> WATER when the local box actually touches sea (subtracting island holes)
		if (!rs.sea.seaPolygonsFt().isEmpty() && boxTouchesSea(rs, minX, minY, maxX, maxY)) {
			for (double[][] seaPoly : rs.sea.seaPolygonsFt()) {
				double[] bb = CartoGeometry.boundingBox(seaPoly);
				if (bb[2] >= minX && bb[0] <= maxX && bb[3] >= minY && bb[1] <= maxY) {
					out.add(new TerrainFeature("WATER", false, toPointList(seaPoly), null));
				}
			}
		}
		return out;
	}

	private static boolean boxTouchesSea(ResolvedSheet rs, double minX, double minY, double maxX, double maxY) {
		double cx = 0.5 * (minX + maxX);
		double cy = 0.5 * (minY + maxY);
		return rs.sea.isSea(cx, cy) || rs.sea.isSea(minX, minY) || rs.sea.isSea(maxX, minY) || rs.sea.isSea(maxX, maxY)
				|| rs.sea.isSea(minX, maxY);
	}

	private static List<TerrainFeature> terrainFromLegacyAtlas(
		Tx tx, long campaignId, long atlasId, double minX, double minY, double maxX, double maxY) {
		var out = new ArrayList<TerrainFeature>();
		for (Row region : tx.query(
				"SELECT * FROM map_feature WHERE campaign_id=? AND atlas_id=? AND UPPER(kind) IN ('FOREST','FIELD','GRASSLAND','WATER','LAKE','RIVER','MOUNTAIN','HILL') ORDER BY id LIMIT 128",
				campaignId, atlasId)) {
			Map<String, Object> geometry = region.map("geometry_json");
			List<List<Double>> points = extractCoordinates(geometry.get("coordinates"));
			if (points.isEmpty()) {
				continue;
			}
			boolean isPath = "PATH".equals(geometry.get("type"));
			Double w = region.map("properties_json").get("width_ft") instanceof Number n ? n.doubleValue() : null;
			out.add(new TerrainFeature(region.str("kind"), isPath, points, w));
		}
		return out;
	}

	/**
	 * Maps Phase 1 & Phase 2 world_map cover/water kinds into the terrain vocabulary travel already
	 * filters on, passing through {@code MARSH}, {@code MOOR}, {@code HEATH} and {@code SALT_FLAT}
	 * under their own names.
	 */
	static String mapCoverOrWaterKind(String kind) {
		if (kind == null) {
			return null;
		}
		return switch (kind.toUpperCase(Locale.ROOT)) {
		case "FOREST" -> "FOREST";
		case "FARMLAND", "FIELD", "ORCHARD" -> "FIELD";
		case "HILLS" -> "HILL";
		case "MOUNTAINS" -> "MOUNTAIN";
		case "LAKE" -> "LAKE";
		case "MARSH", "MOOR", "HEATH", "SALT_FLAT", "DESERT", "SAVANNAH", "JUNGLE", "STEPPE", "BADLANDS", "ASHLAND",
				"TUNDRA", "GLACIER" ->
			kind.toUpperCase(Locale.ROOT);
		default -> null;
		};
	}

	private static List<Row> liveSheetsOrdered(Tx tx, long campaignId) {
		List<Row> rows = new ArrayList<>(tx
				.query("SELECT * FROM world_sheet WHERE campaign_id = ? AND status = 'LIVE' ORDER BY id", campaignId));
		rows.sort(Comparator.comparingInt((Row r) -> scaleOrder(r.str("scale"))).thenComparingLong(Row::id));
		return rows;
	}

	private static int scaleOrder(String scale) {
		if (scale == null) {
			return 9;
		}
		return switch (scale.toUpperCase(Locale.ROOT)) {
		case "SITE" -> 0;
		case "SETTLEMENT" -> 1;
		case "LOCAL" -> 2;
		case "COUNTRY" -> 3;
		default -> 9;
		};
	}

	private static double defaultWayWidthFt(String wayKind) {
		if (wayKind == null) {
			return 10.0;
		}
		return switch (wayKind.toUpperCase(Locale.ROOT)) {
		case "ROAD" -> 12.0;
		case "STREET" -> 16.0;
		case "TRACK" -> 6.0;
		case "SEA_LANE" -> 40.0;
		default -> 10.0;
		};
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

	private static List<List<Double>> toPointList(double[][] pts) {
		var out = new ArrayList<List<Double>>(pts.length);
		for (double[] p : pts) {
			out.add(List.of(p[0], p[1]));
		}
		return out;
	}

	private static double[][] toArray(List<List<Double>> pts) {
		double[][] out = new double[pts.size()][2];
		for (int i = 0; i < pts.size(); i++) {
			out[i][0] = pts.get(i).get(0);
			out[i][1] = pts.get(i).get(1);
		}
		return out;
	}

	private static List<Double> extractPoint(Object raw) {
		if (raw instanceof List<?> list && list.size() >= 2 && list.get(0) instanceof Number x
				&& list.get(1) instanceof Number y) {
			return List.of(x.doubleValue(), y.doubleValue());
		}
		return null;
	}

	private static List<List<Double>> extractCoordinates(Object raw) {
		var out = new ArrayList<List<Double>>();
		if (raw instanceof List<?> list) {
			for (Object item : list) {
				List<Double> pt = extractPoint(item);
				if (pt != null) {
					out.add(pt);
				}
			}
		}
		return out;
	}
}
