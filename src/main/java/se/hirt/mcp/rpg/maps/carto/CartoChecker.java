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

import se.hirt.mcp.rpg.maps.carto.CartoGeometry.CoastInput;
import se.hirt.mcp.rpg.maps.carto.CartoGeometry.ExtentFt;
import se.hirt.mcp.rpg.maps.carto.CartoGeometry.Projection;
import se.hirt.mcp.rpg.maps.carto.CartoGeometry.SeaGeometry;
import se.hirt.mcp.rpg.maps.carto.CartoSchema.GeometryForm;
import se.hirt.mcp.rpg.maps.carto.CartoSchema.KindClass;
import se.hirt.mcp.rpg.maps.carto.CartoSchema.KindSpec;
import se.hirt.mcp.rpg.maps.carto.CartoSchema.Scale;
import se.hirt.mcp.rpg.maps.carto.CartoSchema.Unit;
import se.hirt.mcp.rpg.persistence.Row;
import se.hirt.mcp.rpg.persistence.Tx;
import se.hirt.mcp.rpg.protocol.Json;
import se.hirt.mcp.rpg.protocol.Ref;
import se.hirt.mcp.rpg.session.GameTime;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Resolves a {@code world_sheet} into zoom-invariant canonical-feet geometry, maps per-leg way
 * stretches onto campaign {@code location_connection}s, and runs all Phase 1 geographic,
 * topological, fact and campaign-consistency checks.
 */
public final class CartoChecker {

	public enum Level {
		WARN, NOTE
	}

	public record Finding(String rule, Level level, List<String> keys, String message, String fix) {
		public Map<String, Object> toMap() {
			var m = new LinkedHashMap<String, Object>();
			m.put("rule", rule);
			m.put("level", level.name());
			m.put("keys", keys);
			m.put("message", message);
			m.put("fix", fix);
			return m;
		}
	}

	/** One resolved connection stretch along a way element (shared with WorldGeography). */
	public record ResolvedLeg(long connectionId, String wayKey, String wayKind, long startLocationId,
			long endLocationId, double[][] pointsFt, double lengthFt, Double recordedMiles, Double widthFt) {
	}

	/** Resolved geometry & metadata for one element on a sheet. */
	public static final class ElementModel {
		public final Row row;
		public final String key;
		public final String kind;
		public final KindSpec kindSpec;
		public final String name;
		public final String shortName;
		public final GeometryForm form;
		public final Map<String, Object> geomFt;
		public final Map<String, Object> props;
		public final Map<String, Object> label;
		public final Long locationId;
		public final Long connectionId;
		public final String origin;
		public final List<String> sources;
		public final int rank;
		public final String visibility;
		public final Integer population;
		public final String status;
		public final Integer sinceDay;
		public final Integer untilDay;
		public final Integer dueDay;
		public final String dueLabel;
		public final boolean existedAsOf;
		public final List<Map<String, Object>> facts;
		public final Set<String> accept;
		public final String curve;
		public final Set<Integer> corners;
		public final double roughen;

		public double[] atFt;
		public double[][] rawPtsFt;
		public double[][] curveFt;
		public List<double[][]> partsFt = List.of();
		/**
		 * Per-part rectangle metadata {@code [widthFt, heightFt, cxFt, cyFt, rotCwDeg]} when
		 * RECT/PARTS.
		 */
		public List<double[]> partBoxesFt = List.of();
		public List<String> nodeKeys = List.of();
		public boolean closed;

		ElementModel(Row row) {
			this(row, row.str("status"), row.integer("population"), row.integer("since_day"), row.integer("until_day"),
					true);
		}

		ElementModel(Row row, String effectiveStatus, Integer effectivePopulation, Integer effectiveSinceDay,
				Integer effectiveUntilDay, boolean existedAsOf) {
			this.row = row;
			this.key = row.str("element_key");
			this.kind = row.str("kind");
			this.kindSpec = CartoSchema.kind(kind);
			this.name = row.str("name");
			this.shortName = row.str("short_name");
			this.form = GeometryForm.valueOf(row.str("geometry_form"));
			this.geomFt = row.map("geometry_ft_json");
			this.props = row.map("properties_json");
			this.label = row.map("label_json");
			this.locationId = row.lng("location_id");
			this.connectionId = row.lng("connection_id");
			this.origin = row.str("origin");
			this.sources = readStrings(row.str("sources_json"));
			this.rank = row.intOr("rank", kindSpec != null ? kindSpec.defaultRank() : 3);
			this.visibility = row.str("visibility");
			this.population = effectivePopulation;
			this.status = effectiveStatus;
			this.sinceDay = effectiveSinceDay;
			this.untilDay = effectiveUntilDay;
			this.dueDay = row.integer("due_day");
			this.dueLabel = row.str("due_label");
			this.existedAsOf = existedAsOf;
			this.facts = readMaps(row.str("facts_json"));
			var acc = new LinkedHashSet<String>();
			for (String s : readStrings(row.str("accept_json"))) {
				acc.add(s.trim().toUpperCase(Locale.ROOT));
			}
			this.accept = Collections.unmodifiableSet(acc);
			String defCurve = kindSpec != null ? kindSpec.defaultCurve() : "SPLINE";
			Object cObj = geomFt.get("curve");
			this.curve = cObj instanceof String s ? s.trim().toUpperCase(Locale.ROOT) : defCurve;
			var corns = new LinkedHashSet<Integer>();
			if (geomFt.get("corners") instanceof List<?> cl) {
				for (Object o : cl) {
					if (o instanceof Number n) {
						corns.add(n.intValue());
					}
				}
			}
			this.corners = Collections.unmodifiableSet(corns);
			double defRough = kindSpec != null ? kindSpec.defaultRoughness() : 0.0;
			this.roughen = geomFt.get("roughen") instanceof Number n ? n.doubleValue() : defRough;
		}

		public String displayName() {
			if (shortName != null && !shortName.isBlank()) {
				return shortName;
			}
			return name != null && !name.isBlank() ? name : key;
		}

		public boolean accepts(String rule) {
			return accept.contains(rule.toUpperCase(Locale.ROOT));
		}
	}

	/** Complete resolved sheet snapshot (used by checker, cartographer and WorldGeography). */
	public static final class ResolvedSheet {
		public final Row sheet;
		public final long campaignId;
		public final long locationId;
		public final Scale scale;
		public final Unit unit;
		public final ExtentFt extentFt;
		public final Map<String, ElementModel> byKey;
		public final Map<Long, List<ElementModel>> byLocationId;
		public final SeaGeometry sea;
		public final double coastRoughMarginFt;
		public final Map<Long, List<ResolvedLeg>> legsByConnectionId;
		public final List<Finding> resolutionFindings;
		public final Map<Long, List<Row>> locationFactsByLocId;

		ResolvedSheet(Row sheet, ExtentFt extentFt, Map<String, ElementModel> byKey,
				Map<Long, List<ElementModel>> byLocationId, SeaGeometry sea, double coastRoughMarginFt,
				Map<Long, List<ResolvedLeg>> legsByConnectionId, List<Finding> resolutionFindings,
				Map<Long, List<Row>> locationFactsByLocId) {
			this.sheet = sheet;
			this.campaignId = sheet.lng("campaign_id");
			this.locationId = sheet.lng("location_id");
			this.scale = Scale.valueOf(sheet.str("scale"));
			this.unit = Unit.valueOf(sheet.str("unit"));
			this.extentFt = extentFt;
			this.byKey = byKey;
			this.byLocationId = byLocationId;
			this.sea = sea;
			this.coastRoughMarginFt = coastRoughMarginFt;
			this.legsByConnectionId = legsByConnectionId;
			this.resolutionFindings = resolutionFindings;
			this.locationFactsByLocId = locationFactsByLocId;
		}

		/** Best deterministic leg for a connection (lowest wayKey wins on duplicates). */
		public ResolvedLeg primaryLeg(long connectionId) {
			List<ResolvedLeg> list = legsByConnectionId.get(connectionId);
			if (list == null || list.isEmpty()) {
				return null;
			}
			return list.stream().min(Comparator.comparing(ResolvedLeg::wayKey)).orElse(null);
		}
	}

	private CartoChecker() {
	}

	// =========================================================================
	// Sheet Resolution (zoom-invariant feet)
	// =========================================================================

	public static ResolvedSheet resolve(Tx tx, Row sheet) {
		return resolve(tx, sheet, null);
	}

	/**
	 * Resolves a sheet's geometry and metadata in canonical feet. When {@code asOfDay} is non-null,
	 * each element's status and population are projected from {@code world_element_history}
	 * intervals active on {@code asOfDay} (shapes themselves are not dated).
	 */
	public static ResolvedSheet resolve(Tx tx, Row sheet, Integer asOfDay) {
		long cid = sheet.lng("campaign_id");
		ExtentFt extentFt = WorldMapService.readExtentFt(sheet);
		double splineTolFt = Math.max(25.0, Math.max(extentFt.width(), extentFt.height()) * 0.0015);

		List<Row> rows = tx.query("SELECT * FROM world_element WHERE sheet_id = ? ORDER BY id", sheet.id());
		Map<String, List<Row>> historyByKey = Collections.emptyMap();
		if (asOfDay != null) {
			historyByKey = new LinkedHashMap<>();
			for (Row h : tx.query("SELECT * FROM world_element_history WHERE sheet_id = ? "
					+ "AND change_kind IN ('CREATED','STATUS','POPULATION','GONE') ORDER BY id", sheet.id())) {
				historyByKey.computeIfAbsent(h.str("element_key"), k -> new ArrayList<>()).add(h);
			}
		}
		Map<String, ElementModel> byKey = new LinkedHashMap<>();
		Map<Long, List<ElementModel>> byLocationId = new LinkedHashMap<>();
		for (Row r : rows) {
			ElementModel m = asOfDay == null ? new ElementModel(r)
					: resolveElementAsOf(r, historyByKey.get(r.str("element_key")), asOfDay);
			byKey.put(m.key, m);
			if (m.locationId != null) {
				byLocationId.computeIfAbsent(m.locationId, k -> new ArrayList<>()).add(m);
			}
		}

		// Load location_fact rows for campaign locations
		Map<Long, List<Row>> locationFactsByLocId = new LinkedHashMap<>();
		for (Row lf : tx.query("SELECT * FROM location_fact WHERE campaign_id = ? ORDER BY id", cid)) {
			locationFactsByLocId.computeIfAbsent(lf.lng("location_id"), k -> new ArrayList<>()).add(lf);
		}

		// Pass 1: resolve point elements (`AT`) first
		for (ElementModel m : byKey.values()) {
			if (m.form == GeometryForm.AT) {
				m.atFt = readPt(m.geomFt.get("at"));
				if (m.atFt != null) {
					m.rawPtsFt = new double[][] {{m.atFt[0], m.atFt[1]}};
					m.curveFt = m.rawPtsFt;
				}
			}
		}

		// Collect snapping points per target line key (`on` facts and `coastal` facts)
		Map<String, List<double[]>> snapsByLine = new LinkedHashMap<>();
		List<double[]> coastalPoints = new ArrayList<>();
		for (ElementModel m : byKey.values()) {
			if (m.atFt == null) {
				continue;
			}
			for (Map<String, Object> f : m.facts) {
				if (f.get("on") instanceof String targetKey) {
					snapsByLine.computeIfAbsent(targetKey, k -> new ArrayList<>()).add(m.atFt);
				}
				if (Boolean.TRUE.equals(f.get("coastal")) || "coastal".equalsIgnoreCase(str(f, "type"))) {
					coastalPoints.add(m.atFt);
				}
			}
		}

		// Pass 2a: resolve area & path elements first so BUILDING/SQUARE/PIER/DOCK shapes are ready for VIA nodes
		double snapTolFt = Math.max(5280.0 * 1.5, Math.max(extentFt.width(), extentFt.height()) * 0.025);
		for (ElementModel m : byKey.values()) {
			if (m.form == GeometryForm.AT || m.form == GeometryForm.VIA || m.form == GeometryForm.PASSES) {
				continue;
			}
			resolveNonPoint(m, byKey, snapsByLine, coastalPoints, snapTolFt, splineTolFt);
		}
		// Pass 2b: resolve VIA and PASSES ways/rivers referencing point or area nodes
		for (ElementModel m : byKey.values()) {
			if (m.form == GeometryForm.VIA || m.form == GeometryForm.PASSES) {
				resolveNonPoint(m, byKey, snapsByLine, coastalPoints, snapTolFt, splineTolFt);
			}
		}

		// Pass 3: build SeaGeometry from COAST + ISLAND elements
		List<CoastInput> coasts = new ArrayList<>();
		double maxMargin = 0.0;
		for (ElementModel m : byKey.values()) {
			if (!"COAST".equals(m.kind) || m.curveFt == null || m.curveFt.length < 2) {
				continue;
			}
			double[] landPt = resolveLandHas(m, byKey, extentFt);
			if (landPt != null) {
				coasts.add(new CoastInput(m.curveFt, landPt[0], landPt[1]));
				maxMargin = Math.max(maxMargin, CartoGeometry.maxRoughenBoundFt(m.rawPtsFt, false, m.roughen));
			}
		}
		List<double[][]> islands = new ArrayList<>();
		for (ElementModel m : byKey.values()) {
			if ("ISLAND".equals(m.kind) && m.curveFt != null && m.curveFt.length >= 3) {
				islands.add(m.curveFt);
			}
		}
		SeaGeometry sea = CartoGeometry.buildSeaPolygons(extentFt, coasts, islands);

		// Pass 4: per-leg connection resolution (shared with WorldGeography)
		Map<Long, List<ResolvedLeg>> legsByConn = new LinkedHashMap<>();
		List<Finding> resFindings = new ArrayList<>();
		resolveConnections(tx, cid, byKey, legsByConn, resFindings);

		return new ResolvedSheet(sheet, extentFt, Collections.unmodifiableMap(byKey), byLocationId, sea, maxMargin,
				legsByConn, resFindings, locationFactsByLocId);
	}

	private static ElementModel resolveElementAsOf(Row r, List<Row> intervals, int asOfDay) {
		if (intervals != null && !intervals.isEmpty()) {
			Row matched = null;
			for (Row h : intervals) {
				Integer since = h.integer("since_day");
				Integer until = h.integer("until_day");
				if ((since == null || asOfDay >= since) && (until == null || asOfDay < until)) {
					matched = h;
				}
			}
			if (matched != null) {
				return new ElementModel(r, matched.str("status"), matched.integer("population"),
						matched.integer("since_day"), matched.integer("until_day"), true);
			}
			return new ElementModel(r, "GONE", r.integer("population"), r.integer("since_day"), r.integer("until_day"),
					false);
		}
		Integer since = r.integer("since_day");
		Integer until = r.integer("until_day");
		boolean inRange = (since == null || asOfDay >= since) && (until == null || asOfDay < until);
		return new ElementModel(r, inRange ? r.str("status") : "GONE", r.integer("population"), since, until, inRange);
	}

	private static void resolveNonPoint(
		ElementModel m, Map<String, ElementModel> byKey, Map<String, List<double[]>> snapsByLine,
		List<double[]> coastalPoints, double snapTolFt, double splineTolFt) {
		switch (m.form) {
		case PATH -> {
			m.rawPtsFt = readPtList(m.geomFt.get("path"));
			m.closed = false;
		}
		case OUTLINE -> {
			m.rawPtsFt = readPtList(m.geomFt.get("outline"));
			m.closed = true;
			if (m.rawPtsFt.length >= 3) {
				m.partsFt = List.<double[][]> of(m.rawPtsFt);
			}
		}
		case BLOB -> {
			m.rawPtsFt = expandBox(m.geomFt.get("blob"), true);
			m.closed = true;
		}
		case RECT -> {
			m.rawPtsFt = expandBox(m.geomFt.get("rect"), false);
			m.closed = true;
			if (m.rawPtsFt.length >= 3) {
				m.partsFt = List.<double[][]> of(m.rawPtsFt);
			}
			double[] meta = readBoxMeta(m.geomFt.get("rect"));
			if (meta != null) {
				m.partBoxesFt = List.<double[]> of(meta);
			}
		}
		case PARTS -> {
			if (m.geomFt.get("parts") instanceof List<?> parts && !parts.isEmpty()) {
				List<double[][]> polys = new ArrayList<>(parts.size());
				List<double[]> boxes = new ArrayList<>(parts.size());
				for (Object po : parts) {
					double[][] poly = expandBox(po, false);
					if (poly.length >= 3) {
						polys.add(poly);
					}
					double[] meta = readBoxMeta(po);
					if (meta != null) {
						boxes.add(meta);
					}
				}
				m.partsFt = Collections.unmodifiableList(polys);
				m.partBoxesFt = Collections.unmodifiableList(boxes);
				m.rawPtsFt = polys.isEmpty() ? new double[0][2] : polys.get(0);
			} else {
				m.rawPtsFt = new double[0][2];
			}
			m.closed = true;
		}
		case VIA -> {
			List<double[]> pts = new ArrayList<>();
			List<String> nodes = new ArrayList<>();
			if (m.geomFt.get("via") instanceof List<?> list) {
				for (Object item : list) {
					if (item instanceof String k) {
						nodes.add(k);
						double[] anchor = nodeAnchorFt(byKey.get(k));
						if (anchor != null) {
							pts.add(anchor);
						}
					} else {
						double[] pt = readPt(item);
						if (pt != null) {
							pts.add(pt);
						}
					}
				}
			}
			m.nodeKeys = Collections.unmodifiableList(nodes);
			m.rawPtsFt = pts.toArray(double[][]::new);
			m.closed = false;
		}
		case PASSES -> {
			List<double[]> pts = new ArrayList<>();
			List<String> nodes = new ArrayList<>();
			double[] src = readPt(m.geomFt.get("source"));
			if (src != null) {
				pts.add(src);
			}
			if (m.geomFt.get("passes") instanceof List<?> list) {
				for (Object item : list) {
					if (item instanceof String k) {
						nodes.add(k);
						double[] anchor = nodeAnchorFt(byKey.get(k));
						if (anchor != null) {
							pts.add(anchor);
						}
					}
				}
			}
			Object mouthObj = m.geomFt.get("mouth");
			if (mouthObj instanceof String mk) {
				double[] anchor = nodeAnchorFt(byKey.get(mk));
				if (anchor != null) {
					pts.add(anchor);
				}
			} else {
				double[] mPt = readPt(mouthObj);
				if (mPt != null) {
					pts.add(mPt);
				}
			}
			m.nodeKeys = Collections.unmodifiableList(nodes);
			m.rawPtsFt = pts.toArray(double[][]::new);
			m.closed = false;
		}
		default -> {
			m.rawPtsFt = new double[0][2];
			m.closed = false;
		}
		}

		// Snap `on` / `coastal` place points before splining (only within snapTolFt)
		if (m.rawPtsFt.length >= 2) {
			List<double[]> toSnap = new ArrayList<>();
			List<double[]> directSnaps = snapsByLine.get(m.key);
			if (directSnaps != null) {
				toSnap.addAll(directSnaps);
			}
			if ("COAST".equals(m.kind)) {
				toSnap.addAll(coastalPoints);
			}
			if (!toSnap.isEmpty()) {
				m.rawPtsFt = CartoGeometry.snapPointsToPolyline(m.rawPtsFt, m.closed, toSnap, snapTolFt);
			}
			if ("STRAIGHT".equals(m.curve) || m.rawPtsFt.length < 3) {
				m.curveFt = CartoGeometry.copyPoints(m.rawPtsFt);
			} else {
				m.curveFt = CartoGeometry.splineFeet(m.rawPtsFt, m.closed, m.corners, splineTolFt);
			}
		} else {
			m.curveFt = m.rawPtsFt;
		}
	}

	private static double[] nodeAnchorFt(ElementModel target) {
		if (target == null) {
			return null;
		}
		if (target.atFt != null) {
			return new double[] {target.atFt[0], target.atFt[1]};
		}
		if (target.partsFt != null && !target.partsFt.isEmpty()) {
			double sx = 0.0;
			double sy = 0.0;
			int n = 0;
			for (double[][] part : target.partsFt) {
				if (part != null && part.length >= 3) {
					double[] c = CartoGeometry.polygonCentroid(part);
					sx += c[0];
					sy += c[1];
					n++;
				}
			}
			if (n > 0) {
				return new double[] {sx / n, sy / n};
			}
		}
		if (target.curveFt != null && target.curveFt.length >= 3) {
			return CartoGeometry.polygonCentroid(target.curveFt);
		}
		if (target.curveFt != null && target.curveFt.length == 2) {
			return CartoGeometry.pointAtFraction(target.curveFt, 0.5);
		}
		return null;
	}

	private static double[] resolveLandHas(ElementModel coast, Map<String, ElementModel> byKey, ExtentFt ext) {
		if (coast.props.get("land_has_ft") instanceof List<?> pt) {
			return readPt(pt);
		}
		if (coast.props.get("land_has") instanceof String key) {
			double[] anchor = nodeAnchorFt(byKey.get(key));
			if (anchor != null) {
				return anchor;
			}
		}
		return new double[] {0.5 * (ext.west() + ext.east()), 0.5 * (ext.south() + ext.north())};
	}

	private static void resolveConnections(
		Tx tx, long cid, Map<String, ElementModel> byKey, Map<Long, List<ResolvedLeg>> legsByConn,
		List<Finding> findings) {
		List<Row> allConns = tx.query("SELECT * FROM location_connection WHERE campaign_id = ? ORDER BY id", cid);
		Map<Long, Row> connById = new LinkedHashMap<>();
		Map<String, List<Row>> connsByPair = new LinkedHashMap<>();
		for (Row c : allConns) {
			connById.put(c.id(), c);
			String pairKey = pairKey(c.lng("location_a_id"), c.lng("location_b_id"));
			connsByPair.computeIfAbsent(pairKey, k -> new ArrayList<>()).add(c);
		}

		for (ElementModel way : byKey.values()) {
			if (!isWayOrWaterRoute(way.kind) || way.curveFt == null || way.curveFt.length < 2) {
				continue;
			}
			Double widthFt = way.props.get("width_ft") instanceof Number n ? n.doubleValue() : null;

			// Build list of bound place nodes in order along the way
			List<ElementModel> boundNodes = new ArrayList<>();
			for (String nk : way.nodeKeys) {
				ElementModel node = byKey.get(nk);
				if (node != null && node.locationId != null && node.atFt != null) {
					boundNodes.add(node);
				}
			}

			// Explicit per-leg overrides: legs: [{"to": "place-key", "connection_ref": "connection:N"}]
			Map<String, Long> legOverrideByToKey = new LinkedHashMap<>();
			if (way.props.get("legs") instanceof List<?> legList) {
				for (Object o : legList) {
					if (o instanceof Map<?, ?> lm && lm.get("to") instanceof String toKey
							&& lm.get("connection_ref") instanceof String cref) {
						try {
							legOverrideByToKey.put(toKey, Ref.id(cref, Ref.CONNECTION));
						} catch (RuntimeException ignored) {
						}
					}
				}
			}

			// Explicit element-level connection_ref binds first bound node to last bound node (or whole polyline)
			if (way.connectionId != null && connById.containsKey(way.connectionId)) {
				Row c = connById.get(way.connectionId);
				long startLoc = c.lng("location_a_id");
				long endLoc = c.lng("location_b_id");
				double[][] pts = way.curveFt;
				if (boundNodes.size() >= 2) {
					ElementModel first = boundNodes.get(0);
					ElementModel last = boundNodes.get(boundNodes.size() - 1);
					if ((first.locationId == startLoc && last.locationId == endLoc)
							|| (first.locationId == endLoc && last.locationId == startLoc)) {
						startLoc = first.locationId;
						endLoc = last.locationId;
						pts = sliceBetween(way.curveFt, first.atFt, last.atFt);
					}
				}
				addResolvedLeg(legsByConn, c, way, startLoc, endLoc, pts, widthFt);
			}

			// Per-leg resolution across every consecutive (and non-consecutive) pair of bound nodes
			Set<Long> matchedConnsOnWay = new LinkedHashSet<>();
			if (way.connectionId != null) {
				matchedConnsOnWay.add(way.connectionId);
			}
			for (int i = 0; i < boundNodes.size() - 1; i++) {
				ElementModel a = boundNodes.get(i);
				ElementModel b = boundNodes.get(i + 1);
				if (a.locationId.equals(b.locationId)) {
					continue;
				}
				Long overrideConnId = legOverrideByToKey.get(b.key);
				Row chosen = null;
				if (overrideConnId != null && connById.containsKey(overrideConnId)) {
					chosen = connById.get(overrideConnId);
				} else {
					List<Row> pairConns = connsByPair.getOrDefault(pairKey(a.locationId, b.locationId), List.of());
					for (Row cand : pairConns) {
						if (connectionKindMatchesWay(cand.str("kind"), way.kind)) {
							chosen = cand;
							break;
						}
					}
				}
				if (chosen != null) {
					if (matchedConnsOnWay.add(chosen.id())) {
						double[][] legPts = sliceBetween(way.curveFt, a.atFt, b.atFt);
						addResolvedLeg(legsByConn, chosen, way, a.locationId, b.locationId, legPts, widthFt);
					}
				} else if (("ROAD".equals(way.kind) || "TRACK".equals(way.kind) || "SEA_LANE".equals(way.kind))
						&& !way.accepts("UNBOUND_LEG")) {
					findings.add(new Finding("UNBOUND_LEG", Level.NOTE, List.of(way.key, a.key, b.key),
							"Leg from " + a.displayName() + " to " + b.displayName() + " on '" + way.key
									+ "' has no matching campaign connection.",
							"Add a connection between " + Ref.of(Ref.LOCATION, a.locationId) + " and "
									+ Ref.of(Ref.LOCATION, b.locationId)
									+ ", supply connection_ref/legs, or accept UNBOUND_LEG."));
				}
			}
		}

		// Flag connections resolved by more than one way
		for (var entry : legsByConn.entrySet()) {
			List<ResolvedLeg> legs = entry.getValue();
			if (legs.size() > 1) {
				List<String> keys = legs.stream().map(ResolvedLeg::wayKey).distinct().sorted().toList();
				if (keys.size() > 1 && !allAccept(keys, byKey, "DUPLICATE_CONNECTION")) {
					findings.add(new Finding("DUPLICATE_CONNECTION", Level.WARN, keys,
							Ref.of(Ref.CONNECTION, entry.getKey()) + " is resolved by multiple ways: " + keys
									+ "; travel will use '" + keys.get(0) + "'.",
							"Use explicit connection_ref/legs or remove the duplicate stretch."));
				}
			}
		}
	}

	private static void addResolvedLeg(
		Map<Long, List<ResolvedLeg>> legsByConn, Row conn, ElementModel way, long startLocId, long endLocId,
		double[][] ptsFt, Double widthFt) {
		Map<String, Object> dist = conn.map("distance_json");
		Double miles = dist.get("distance_miles") instanceof Number n ? n.doubleValue() : null;
		double lenFt = CartoGeometry.polylineLength(ptsFt, false);
		legsByConn.computeIfAbsent(conn.id(), k -> new ArrayList<>())
				.add(new ResolvedLeg(conn.id(), way.key, way.kind, startLocId, endLocId, ptsFt, lenFt, miles, widthFt));
	}

	private static double[][] sliceBetween(double[][] curveFt, double[] ptA, double[] ptB) {
		Projection pa = CartoGeometry.projectOntoPolyline(ptA[0], ptA[1], curveFt, false);
		Projection pb = CartoGeometry.projectOntoPolyline(ptB[0], ptB[1], curveFt, false);
		return CartoGeometry.slicePolyline(curveFt, pa.fraction(), pb.fraction());
	}

	private static boolean isWayOrWaterRoute(String kind) {
		return "ROAD".equals(kind) || "TRACK".equals(kind) || "RIVER".equals(kind) || "STREAM".equals(kind)
				|| "SEA_LANE".equals(kind) || "STREET".equals(kind);
	}

	private static boolean connectionKindMatchesWay(String connKind, String wayKind) {
		String ck = connKind == null ? "PATH" : connKind.trim().toUpperCase(Locale.ROOT);
		return switch (wayKind) {
		case "ROAD", "TRACK", "STREET" -> List.of("ROAD", "PATH", "TRAIL", "STREET", "OTHER").contains(ck);
		case "RIVER", "STREAM" -> "RIVER".equals(ck);
		case "SEA_LANE" -> "SEA_ROUTE".equals(ck);
		default -> false;
		};
	}

	// =========================================================================
	// Phase 1 Checks
	// =========================================================================

	public static List<Finding> check(Tx tx, Row sheet) {
		ResolvedSheet rs = resolve(tx, sheet);
		return checkResolved(tx, rs);
	}

	public static List<Finding> checkResolved(Tx tx, ResolvedSheet rs) {
		List<Finding> findings = new ArrayList<>(rs.resolutionFindings);
		double extentSpan = Math.max(rs.extentFt.width(), rs.extentFt.height());
		double unitTolFt = Math.max(5280.0 * 0.5, extentSpan * 0.02);
		double dupTolFt = Math.max(200.0, extentSpan * 0.005);

		// Build same_as equivalence set (key -> set of suppressed keys/location_refs)
		Map<String, Set<String>> sameAs = new LinkedHashMap<>();
		for (ElementModel m : rs.byKey.values()) {
			for (Map<String, Object> f : m.facts) {
				if (f.get("same_as") instanceof String target) {
					sameAs.computeIfAbsent(m.key, k -> new LinkedHashSet<>()).add(target);
					sameAs.computeIfAbsent(target, k -> new LinkedHashSet<>()).add(m.key);
				}
			}
		}

		// 1. UNPLACED_LOCATION (descendant locations under sheet.location_id with no bound element)
		checkUnplacedLocations(tx, rs, sameAs, findings);

		// 2. DUPLICATE_PLACE
		checkDuplicatePlaces(rs, dupTolFt, sameAs, findings);

		// 3. Per-element checks: MISSING_POPULATION, UNSOURCED, PLACE_IN_WATER, OPEN_RIVER,
		//    unknown crossings/land_has, and all element-level + resolved location_fact rules!
		List<ElementModel> rivers = new ArrayList<>();
		List<ElementModel> lakes = new ArrayList<>();
		List<ElementModel> coasts = new ArrayList<>();
		List<ElementModel> crossings = new ArrayList<>();
		List<double[][]> lakeIslands = new ArrayList<>();
		for (ElementModel m : rs.byKey.values()) {
			if ("RIVER".equals(m.kind)) {
				rivers.add(m);
			} else if ("LAKE".equals(m.kind)) {
				lakes.add(m);
			} else if ("COAST".equals(m.kind)) {
				coasts.add(m);
			} else if ("FORD".equals(m.kind) || "BRIDGE".equals(m.kind) || "FERRY".equals(m.kind)) {
				crossings.add(m);
			}
		}
		for (ElementModel m : rs.byKey.values()) {
			if ("ISLAND".equals(m.kind) && m.curveFt != null && m.curveFt.length >= 3) {
				double[] cen = CartoGeometry.polygonCentroid(m.curveFt);
				for (ElementModel lake : lakes) {
					if (lake.curveFt != null && lake.curveFt.length >= 3
							&& CartoGeometry.pointInPolygon(cen[0], cen[1], lake.curveFt)) {
						lakeIslands.add(m.curveFt);
						break;
					}
				}
			}
		}

		for (ElementModel m : rs.byKey.values()) {
			// MISSING_POPULATION
			if (List.of("CITY", "TOWN", "VILLAGE", "HAMLET").contains(m.kind) && m.population == null
					&& !hasLocationPopulation(rs, m.locationId) && !m.accepts("MISSING_POPULATION")) {
				findings.add(new Finding("MISSING_POPULATION", Level.NOTE, List.of(m.key),
						m.displayName() + " is a " + m.kind + " with no recorded population.",
						"Add population, or accept MISSING_POPULATION to keep the default rank " + m.rank + "."));
			}

			// UNSOURCED
			if ("ESTABLISHED".equals(m.origin) && m.sources.isEmpty() && m.locationId == null && m.connectionId == null
					&& !m.accepts("UNSOURCED")) {
				findings.add(new Finding("UNSOURCED", Level.NOTE, List.of(m.key),
						m.displayName() + " is marked ESTABLISHED and has no source or campaign reference.",
						"Add sources (event/location/map refs), bind location_ref/connection_ref, change origin to ASSUMED/INVENTED, or accept UNSOURCED."));
			}

			// UNKNOWN_KEY on kind-specific references (crosses, wall, land_has)
			checkKindRefKey(m, "crosses", rs, findings);
			checkKindRefKey(m, "wall", rs, findings);
			if (m.props.get("land_has") instanceof String lhKey && !rs.byKey.containsKey(lhKey)
					&& !m.accepts("UNKNOWN_KEY")) {
				findings.add(new Finding("UNKNOWN_KEY", Level.WARN, List.of(m.key),
						m.displayName() + " land_has refers to '" + lhKey + "', which is not on the sheet yet.",
						"Add '" + lhKey + "' or supply a [x, y] point for land_has."));
			}

			// PLACE_IN_WATER (tested on unroughened sea and lake polygons with shoreline margin)
			if (m.atFt != null && m.kindSpec != null && m.kindSpec.isPlaceOrCrossing() && !isWaterAllowedPlace(m)
					&& !m.accepts("PLACE_IN_WATER")) {
				if (rs.sea.isSea(m.atFt[0], m.atFt[1])) {
					double distCoast = minDistanceToCoasts(m.atFt[0], m.atFt[1], coasts, rs.sea.islandHolesFt());
					double margin = Math.max(rs.coastRoughMarginFt, extentSpan * 0.005);
					if (distCoast > margin) {
						findings.add(new Finding("PLACE_IN_WATER", Level.WARN, List.of(m.key),
								m.displayName() + " lies in the sea.", "Move " + m.displayName()
										+ " onto land, add an ISLAND under it, or adjust the COAST."));
					}
				} else {
					ElementModel enclosingLake = findEnclosingLakeWater(m.atFt[0], m.atFt[1], lakes, lakeIslands);
					if (enclosingLake != null) {
						double distShore = CartoGeometry.distanceToPolyline(m.atFt[0], m.atFt[1], enclosingLake.curveFt,
								true);
						double margin = Math.max(
								CartoGeometry.maxRoughenBoundFt(enclosingLake.rawPtsFt, true, enclosingLake.roughen),
								extentSpan * 0.006);
						if (distShore > margin) {
							findings.add(new Finding("PLACE_IN_WATER", Level.WARN, List.of(m.key, enclosingLake.key),
									m.displayName() + " lies inside " + enclosingLake.displayName() + ".",
									"Move " + m.displayName() + " to the lakeshore or add an ISLAND under it."));
						}
					}
				}
			}

			// OPEN_RIVER (RIVER only, never STREAM)
			if ("RIVER".equals(m.kind) && m.curveFt != null && m.curveFt.length >= 2 && !m.accepts("OPEN_RIVER")) {
				double[] mouth = m.curveFt[m.curveFt.length - 1];
				boolean endsCleanly = rs.sea.isSea(mouth[0], mouth[1])
						|| CartoGeometry.distanceToEdge(mouth[0], mouth[1], rs.extentFt) <= unitTolFt
						|| minDistanceToCoasts(mouth[0], mouth[1], coasts, rs.sea.islandHolesFt()) <= unitTolFt;
				if (!endsCleanly) {
					for (ElementModel lake : lakes) {
						if (lake.curveFt != null
								&& (CartoGeometry.pointInPolygon(mouth[0], mouth[1], lake.curveFt) || CartoGeometry
										.distanceToPolyline(mouth[0], mouth[1], lake.curveFt, true) <= unitTolFt)) {
							endsCleanly = true;
							break;
						}
					}
				}
				if (!endsCleanly) {
					for (ElementModel other : rivers) {
						if (!other.key.equals(m.key) && other.curveFt != null && CartoGeometry
								.distanceToPolyline(mouth[0], mouth[1], other.curveFt, false) <= unitTolFt) {
							endsCleanly = true;
							break;
						}
					}
				}
				if (!endsCleanly) {
					findings.add(new Finding("OPEN_RIVER", Level.WARN, List.of(m.key), m.displayName()
							+ " ends in open country rather than reaching sea, a lake, another river or the sheet edge.",
							"Extend " + m.displayName() + "'s mouth to a coast, lake, confluence or sheet edge."));
				}
			}

			// Element-level facts
			for (Map<String, Object> fact : m.facts) {
				checkFact(m, fact, false, rs, coasts, rivers, unitTolFt, findings);
			}

			// Location-level facts resolved onto this sheet element
			if (m.locationId != null) {
				for (Row lf : rs.locationFactsByLocId.getOrDefault(m.locationId, List.of())) {
					Map<String, Object> resolvedFact = resolveLocationFactToElementFact(lf, rs);
					if (resolvedFact != null) {
						checkFact(m, resolvedFact, true, rs, coasts, rivers, unitTolFt, findings);
					}
				}
			}
		}

		// 4. WAY_OVER_WATER & ROAD_ONLY_BY_SEA
		checkWaysOverWater(rs, rivers, lakes, lakeIslands, crossings, extentSpan, unitTolFt, findings);

		// 5. LONGER_THAN_ROAD & MUCH_SHORTER_THAN_ROAD
		checkRoadDistances(rs, findings);

		// 6. Phase 3 Life-cycle checks (OVERDUE_WORK, BUILT_ON_OCCUPIED, UNDATED_CHANGE, DRAWING_STALE)
		Set<String> occupiedPairs = checkLifecycleRules(tx, rs, sameAs, findings);

		// 7. Phase 2 Settlement & Site checks (SIZE_MISMATCH, ENTRANCE_NOT_FACING, SIZE_CONTRADICTED,
		//    BUILDING_OVERLAP, STREET_THROUGH_WALL, SURFACE_UNSTATED, EMPTY_OPEN_SPACE, REGULAR_WALL,
		//    BUILDING_SCALE, DOCK_UNCONNECTED, GATE_UNCONNECTED)
		checkSettlementAndSiteRules(tx, rs, extentSpan, sameAs, occupiedPairs, findings);

		findings.sort(Comparator.comparing((Finding f) -> f.level() == Level.WARN ? 0 : 1).thenComparing(Finding::rule)
				.thenComparing(f -> f.keys().isEmpty() ? "" : f.keys().get(0)));
		return findings;
	}

	private static void checkUnplacedLocations(
		Tx tx, ResolvedSheet rs, Map<String, Set<String>> sameAs, List<Finding> findings) {
		List<Row> descendants = collectDescendants(tx, rs.campaignId, rs.locationId);
		Set<Long> placed = new LinkedHashSet<>(rs.byLocationId.keySet());
		// Also treat location:N mentioned in same_as as placed
		for (Set<String> targets : sameAs.values()) {
			for (String t : targets) {
				if (t.startsWith(Ref.LOCATION + ":")) {
					try {
						placed.add(Ref.id(t, Ref.LOCATION));
					} catch (RuntimeException ignored) {
					}
				}
			}
		}
		for (Row loc : descendants) {
			if (loc.id() == rs.locationId || placed.contains(loc.id())) {
				continue;
			}
			// Only flag region-level places on COUNTRY/LOCAL sheets (skip interior rooms/areas)
			String locKind = loc.str("kind");
			if ((rs.scale == Scale.COUNTRY || rs.scale == Scale.LOCAL)
					&& ("AREA".equals(locKind) || "BUILDING".equals(locKind) || "DISTRICT".equals(locKind))) {
				continue;
			}
			String lref = Ref.of(Ref.LOCATION, loc.id());
			findings.add(new Finding("UNPLACED_LOCATION", Level.NOTE, List.of(lref),
					loc.str("name") + " (" + lref + ") belongs to this region and is not placed on the sheet.",
					"PUT an element bound to " + lref + " or link it with same_as if it shares a symbol."));
		}
	}

	private static void checkDuplicatePlaces(
		ResolvedSheet rs, double dupTolFt, Map<String, Set<String>> sameAs, List<Finding> findings) {
		List<ElementModel> places = new ArrayList<>();
		for (ElementModel m : rs.byKey.values()) {
			if (m.atFt != null && m.kindSpec != null && m.kindSpec.kindClass() == KindClass.PLACE) {
				places.add(m);
			}
		}
		for (int i = 0; i < places.size(); i++) {
			ElementModel a = places.get(i);
			for (int j = i + 1; j < places.size(); j++) {
				ElementModel b = places.get(j);
				if (isSameAs(a, b, sameAs) || (a.accepts("DUPLICATE_PLACE") && b.accepts("DUPLICATE_PLACE"))) {
					continue;
				}
				boolean sameLoc = a.locationId != null && a.locationId.equals(b.locationId);
				double dist = StrictMath.hypot(a.atFt[0] - b.atFt[0], a.atFt[1] - b.atFt[1]);
				if (sameLoc || dist <= dupTolFt) {
					findings.add(new Finding("DUPLICATE_PLACE", Level.WARN, List.of(a.key, b.key),
							"'" + a.displayName() + "' and '" + b.displayName() + "' occupy the same place"
									+ (sameLoc ? " (same location_ref)" : "") + ".",
							"Mark one same_as the other, remove the duplicate, or move them apart."));
				}
			}
		}
	}

	private static boolean isSameAs(ElementModel a, ElementModel b, Map<String, Set<String>> sameAs) {
		Set<String> sa = sameAs.getOrDefault(a.key, Collections.emptySet());
		if (sa.contains(b.key)) {
			return true;
		}
		if (b.locationId != null && sa.contains(Ref.of(Ref.LOCATION, b.locationId))) {
			return true;
		}
		Set<String> sb = sameAs.getOrDefault(b.key, Collections.emptySet());
		if (sb.contains(a.key)) {
			return true;
		}
		return a.locationId != null && sb.contains(Ref.of(Ref.LOCATION, a.locationId));
	}

	private static void checkKindRefKey(ElementModel m, String prop, ResolvedSheet rs, List<Finding> findings) {
		if (m.props.get(prop) instanceof String target && !target.isBlank() && !rs.byKey.containsKey(target)
				&& !m.accepts("UNKNOWN_KEY")) {
			findings.add(new Finding("UNKNOWN_KEY", Level.WARN, List.of(m.key),
					m.displayName() + " " + prop + " refers to '" + target + "', which is not on the sheet yet.",
					"Add '" + target + "' to the sheet."));
		}
	}

	private static void checkFact(
		ElementModel m, Map<String, Object> fact, boolean fromLocationFact, ResolvedSheet rs, List<ElementModel> coasts,
		List<ElementModel> rivers, double tolFt, List<Finding> findings) {
		// 1. on
		if (fact.get("on") instanceof String targetKey) {
			ElementModel target = rs.byKey.get(targetKey);
			if (target == null) {
				if (!fromLocationFact && !m.accepts("UNKNOWN_KEY")) {
					unknownKeyFinding(m, targetKey, findings);
				}
			} else if (m.atFt != null && target.curveFt != null && target.curveFt.length >= 2
					&& !m.accepts("OFF_LINE")) {
				double d = CartoGeometry.distanceToPolyline(m.atFt[0], m.atFt[1], target.curveFt, target.closed);
				if (d > tolFt) {
					double du = CartoGeometry.roundUnit(rs.unit.fromFeet(d));
					findings.add(new Finding("OFF_LINE", Level.WARN, List.of(m.key, targetKey),
							m.displayName() + " is recorded as on " + target.displayName() + " and is " + du + " "
									+ CartoStyle.unitLabel(rs.unit, du) + " away.",
							"Move " + m.displayName() + " onto " + target.displayName()
									+ " or bend the line through it."));
				}
			}
		}

		// 2. coastal
		if ((Boolean.TRUE.equals(fact.get("coastal")) || "coastal".equalsIgnoreCase(str(fact, "type")))
				&& m.atFt != null && !coasts.isEmpty() && !m.accepts("NOT_ON_COAST")) {
			double d = minDistanceToCoasts(m.atFt[0], m.atFt[1], coasts, rs.sea.islandHolesFt());
			if (d > tolFt) {
				double du = CartoGeometry.roundUnit(rs.unit.fromFeet(d));
				findings.add(new Finding("NOT_ON_COAST", Level.WARN, List.of(m.key),
						m.displayName() + " is recorded as coastal and is " + du + " "
								+ CartoStyle.unitLabel(rs.unit, du) + " from the coast.",
						"Move " + m.displayName() + " to the coastline or pull the coast to it."));
			}
		}

		// 3. upstream_of / downstream_of
		checkRiverOrder(m, fact, "upstream_of", true, fromLocationFact, rs, rivers, tolFt, findings);
		checkRiverOrder(m, fact, "downstream_of", false, fromLocationFact, rs, rivers, tolFt, findings);

		// 4. side_of (ray casting for lines/areas!)
		if (fact.get("side_of") instanceof String targetKey) {
			ElementModel target = rs.byKey.get(targetKey);
			String dir = str(fact, "direction");
			if (dir == null) {
				dir = str(fact, "side");
			}
			if (target == null) {
				if (!fromLocationFact && !m.accepts("UNKNOWN_KEY")) {
					unknownKeyFinding(m, targetKey, findings);
				}
			} else if (dir != null && !CartoGeometry.normalizeOctant(dir).isEmpty() && !m.accepts("WRONG_SIDE")) {
				boolean ok;
				double[] targetAnchor = elementAnchorFt(target);
				double[] selfAnchor = elementAnchorFt(m);
				if (targetAnchor != null && m.curveFt != null && m.curveFt.length > 0) {
					ok = CartoGeometry.rayMeetsGeometry(targetAnchor[0], targetAnchor[1], dir, m.curveFt, m.closed);
				} else if (selfAnchor != null && target.curveFt != null && target.curveFt.length > 0) {
					ok = CartoGeometry.rayMeetsGeometry(selfAnchor[0], selfAnchor[1], oppositeOctant(dir),
							target.curveFt, target.closed);
				} else {
					ok = true;
				}
				if (!ok) {
					findings.add(new Finding("WRONG_SIDE", Level.WARN, List.of(m.key, targetKey),
							m.displayName() + " is recorded as " + dir + " of " + target.displayName()
									+ "; nothing of it lies that way.",
							"Reposition " + m.displayName() + " or " + target.displayName() + " so it lies to the "
									+ dir + "."));
				}
			}
		}

		// 5. bearing_from (octant with 1 octant of slack)
		if (fact.get("bearing_from") instanceof String targetKey) {
			ElementModel target = rs.byKey.get(targetKey);
			String dir = str(fact, "direction");
			if (target == null) {
				if (!fromLocationFact && !m.accepts("UNKNOWN_KEY")) {
					unknownKeyFinding(m, targetKey, findings);
				}
			} else if (dir != null && m.atFt != null && target.atFt != null && !m.accepts("WRONG_BEARING")) {
				String expected = CartoGeometry.normalizeOctant(dir);
				String actual = CartoGeometry.octantBearing(target.atFt[0], target.atFt[1], m.atFt[0], m.atFt[1]);
				if (!expected.isEmpty() && CartoGeometry.octantDistance(expected, actual) > 1) {
					findings.add(new Finding("WRONG_BEARING", Level.WARN, List.of(m.key, targetKey),
							m.displayName() + " is recorded as " + expected + " of " + target.displayName()
									+ " but is drawn " + actual + ".",
							"Move " + m.displayName() + " toward bearing " + expected + " from " + target.displayName()
									+ "."));
				}
			}
		}

		// 6. within & at_edge_of
		if (fact.get("within") instanceof String areaKey) {
			ElementModel area = rs.byKey.get(areaKey);
			if (area == null) {
				if (!fromLocationFact && !m.accepts("UNKNOWN_KEY")) {
					unknownKeyFinding(m, areaKey, findings);
				}
			} else if (m.atFt != null && area.curveFt != null && area.curveFt.length >= 3 && !m.accepts("NOT_WITHIN")) {
				if (!CartoGeometry.pointInPolygon(m.atFt[0], m.atFt[1], area.curveFt)) {
					findings.add(new Finding("NOT_WITHIN", Level.WARN, List.of(m.key, areaKey),
							m.displayName() + " is recorded as within " + area.displayName() + " but lies outside it.",
							"Move " + m.displayName() + " inside " + area.displayName() + " or widen the area."));
				}
			}
		}
		if (fact.get("at_edge_of") instanceof String areaKey) {
			ElementModel area = rs.byKey.get(areaKey);
			if (area == null) {
				if (!fromLocationFact && !m.accepts("UNKNOWN_KEY")) {
					unknownKeyFinding(m, areaKey, findings);
				}
			} else if (m.atFt != null && area.curveFt != null && area.curveFt.length >= 3 && !m.accepts("NOT_WITHIN")) {
				double d = CartoGeometry.distanceToPolyline(m.atFt[0], m.atFt[1], area.curveFt, true);
				if (d > tolFt * 1.5) {
					findings.add(new Finding("NOT_WITHIN", Level.WARN, List.of(m.key, areaKey),
							m.displayName() + " is recorded as at the edge of " + area.displayName()
									+ " but sits far from its boundary.",
							"Move " + m.displayName() + " to the edge of " + area.displayName() + "."));
				}
			}
		}
	}

	private static void checkRiverOrder(
		ElementModel m, Map<String, Object> fact, String field, boolean expectUpstream, boolean fromLocationFact,
		ResolvedSheet rs, List<ElementModel> rivers, double tolFt, List<Finding> findings) {
		if (!(fact.get(field) instanceof String targetKey)) {
			return;
		}
		ElementModel target = rs.byKey.get(targetKey);
		if (target == null) {
			if (!fromLocationFact && !m.accepts("UNKNOWN_KEY")) {
				unknownKeyFinding(m, targetKey, findings);
			}
			return;
		}
		if (m.atFt == null || target.atFt == null || m.accepts("WRONG_ORDER_ON_RIVER")) {
			return;
		}
		// Find shared river (by explicit `river` hint, `passes`, or nearest river to both)
		ElementModel shared = null;
		if (fact.get("river") instanceof String rk) {
			shared = rs.byKey.get(rk);
		}
		if (shared == null) {
			double bestSum = Double.POSITIVE_INFINITY;
			for (ElementModel r : rivers) {
				if (r.curveFt == null || r.curveFt.length < 2) {
					continue;
				}
				double da = CartoGeometry.distanceToPolyline(m.atFt[0], m.atFt[1], r.curveFt, false);
				double db = CartoGeometry.distanceToPolyline(target.atFt[0], target.atFt[1], r.curveFt, false);
				if (da <= tolFt * 2.5 && db <= tolFt * 2.5 && da + db < bestSum) {
					bestSum = da + db;
					shared = r;
				}
			}
		}
		if (shared == null || shared.curveFt == null || shared.curveFt.length < 2) {
			return;
		}
		double fm = CartoGeometry.projectOntoPolyline(m.atFt[0], m.atFt[1], shared.curveFt, false).fraction();
		double ft = CartoGeometry.projectOntoPolyline(target.atFt[0], target.atFt[1], shared.curveFt, false).fraction();
		boolean wrong = expectUpstream ? (fm > ft + 0.005) : (fm < ft - 0.005);
		if (wrong) {
			findings.add(new Finding("WRONG_ORDER_ON_RIVER", Level.WARN, List.of(m.key, targetKey, shared.key),
					m.displayName() + " is recorded as " + (expectUpstream ? "upstream" : "downstream") + " of "
							+ target.displayName() + " on " + shared.displayName() + " but is drawn "
							+ (expectUpstream ? "downstream." : "upstream."),
					"Swap their order along " + shared.displayName() + " or reverse the river source/mouth."));
		}
	}

	private static void checkWaysOverWater(
		ResolvedSheet rs, List<ElementModel> rivers, List<ElementModel> lakes, List<double[][]> lakeIslands,
		List<ElementModel> crossings, double extentSpan, double tolFt, List<Finding> findings) {
		double crossTol = Math.max(5280.0 * 0.6, extentSpan * 0.025);
		for (ElementModel way : rs.byKey.values()) {
			if ((!"ROAD".equals(way.kind) && !"TRACK".equals(way.kind)) || way.curveFt == null
					|| way.curveFt.length < 2) {
				continue;
			}
			// ROAD_ONLY_BY_SEA: endpoints separated by sea
			if (!way.accepts("ROAD_ONLY_BY_SEA")) {
				double[] start = way.curveFt[0];
				double[] end = way.curveFt[way.curveFt.length - 1];
				boolean hitsDeepSea = false;
				for (int s = 1; s < 16; s++) {
					double[] pt = CartoGeometry.pointAtFraction(way.curveFt, s / 16.0);
					if (rs.sea.isSea(pt[0], pt[1]) && !hasNearbyCrossing(pt[0], pt[1], crossings, crossTol)) {
						hitsDeepSea = true;
						break;
					}
				}
				if (hitsDeepSea) {
					boolean separated = !rs.sea.isSea(start[0], start[1]) && !rs.sea.isSea(end[0], end[1]);
					findings.add(new Finding(separated ? "ROAD_ONLY_BY_SEA" : "WAY_OVER_WATER", Level.WARN,
							List.of(way.key),
							way.displayName() + " (" + way.kind + ") crosses open sea with no ferry or bridge.",
							"Change kind to SEA_LANE, route around the bay on land, or place a FERRY/BRIDGE crossing."));
				}
			}
			// WAY_OVER_WATER: crosses a RIVER (never STREAM!) or LAKE without a nearby FORD/BRIDGE/FERRY
			if (!way.accepts("WAY_OVER_WATER")) {
				for (ElementModel river : rivers) {
					if (river.curveFt == null || river.curveFt.length < 2) {
						continue;
					}
					List<double[]> hits = CartoGeometry.polylineIntersections(way.curveFt, river.curveFt, false);
					for (double[] hit : hits) {
						if (!hasNearbyCrossing(hit[0], hit[1], crossings, crossTol)
								&& !hasNearbyPlaceOnRiver(hit[0], hit[1], rs, crossTol)) {
							double ux = CartoGeometry.roundUnit(rs.unit.fromFeet(hit[0]));
							double uy = CartoGeometry.roundUnit(rs.unit.fromFeet(hit[1]));
							findings.add(new Finding("WAY_OVER_WATER", Level.WARN, List.of(way.key, river.key),
									way.displayName() + " crosses " + river.displayName()
											+ " with no ford, bridge or ferry near [" + ux + ", " + uy + "].",
									"Place a FORD, BRIDGE or FERRY crossing near [" + ux + ", " + uy
											+ "] or accept WAY_OVER_WATER."));
							break; // one finding per (way, river) pair
						}
					}
				}
				for (ElementModel lake : lakes) {
					if (lake.curveFt == null || lake.curveFt.length < 3) {
						continue;
					}
					double shoreMargin = extentSpan * 0.006;
					for (int s = 1; s < 16; s++) {
						double[] pt = CartoGeometry.pointAtFraction(way.curveFt, s / 16.0);
						if (isInsideLakeOnly(pt[0], pt[1], lake, lakeIslands)
								&& CartoGeometry.distanceToPolyline(pt[0], pt[1], lake.curveFt, true) > shoreMargin
								&& !hasNearbyCrossing(pt[0], pt[1], crossings, crossTol)) {
							findings.add(new Finding("WAY_OVER_WATER", Level.WARN, List.of(way.key, lake.key),
									way.displayName() + " crosses " + lake.displayName() + " with no bridge or ferry.",
									"Route " + way.displayName() + " around " + lake.displayName()
											+ ", or place a BRIDGE/FERRY crossing."));
							break;
						}
					}
				}
			}
		}
	}

	private static ElementModel findEnclosingLakeWater(
		double x, double y, List<ElementModel> lakes, List<double[][]> lakeIslands) {
		for (ElementModel lake : lakes) {
			if (isInsideLakeOnly(x, y, lake, lakeIslands)) {
				return lake;
			}
		}
		return null;
	}

	private static boolean isInsideLakeOnly(double x, double y, ElementModel lake, List<double[][]> lakeIslands) {
		if (lake.curveFt == null || lake.curveFt.length < 3 || !CartoGeometry.pointInPolygon(x, y, lake.curveFt)) {
			return false;
		}
		for (double[][] isl : lakeIslands) {
			if (CartoGeometry.pointInPolygon(x, y, isl)) {
				return false;
			}
		}
		return true;
	}

	private static boolean hasNearbyCrossing(double x, double y, List<ElementModel> crossings, double tolFt) {
		for (ElementModel c : crossings) {
			if (c.atFt != null && StrictMath.hypot(c.atFt[0] - x, c.atFt[1] - y) <= tolFt) {
				return true;
			}
		}
		return false;
	}

	private static boolean hasNearbyPlaceOnRiver(double x, double y, ResolvedSheet rs, double tolFt) {
		for (ElementModel m : rs.byKey.values()) {
			if (m.atFt == null || (!"CITY".equals(m.kind) && !"TOWN".equals(m.kind))) {
				continue;
			}
			double r = "CITY".equals(m.kind) ? tolFt * 1.1 : tolFt * 0.75;
			if (StrictMath.hypot(m.atFt[0] - x, m.atFt[1] - y) <= r) {
				return true; // towns/cities astride a river imply a town bridge
			}
		}
		return false;
	}

	private static void checkRoadDistances(ResolvedSheet rs, List<Finding> findings) {
		for (var entry : rs.legsByConnectionId.entrySet()) {
			ResolvedLeg leg = rs.primaryLeg(entry.getKey());
			if (leg == null || leg.recordedMiles() == null || leg.recordedMiles() <= 0.0) {
				continue;
			}
			ElementModel way = rs.byKey.get(leg.wayKey());
			double recorded = leg.recordedMiles();
			double drawnMiles = leg.lengthFt() / 5280.0;
			double straightMiles = leg.pointsFt().length >= 2
					? StrictMath.hypot(leg.pointsFt()[leg.pointsFt().length - 1][0] - leg.pointsFt()[0][0],
							leg.pointsFt()[leg.pointsFt().length - 1][1] - leg.pointsFt()[0][1]) / 5280.0
					: drawnMiles;

			if ((straightMiles > recorded * 1.15 + 0.5 || drawnMiles > recorded * 1.35 + 1.0)
					&& (way == null || !way.accepts("LONGER_THAN_ROAD"))) {
				findings.add(new Finding("LONGER_THAN_ROAD", Level.WARN, List.of(leg.wayKey()),
						Ref.of(Ref.CONNECTION, leg.connectionId()) + " on '" + leg.wayKey() + "' is "
								+ CartoGeometry.roundUnit(recorded) + " recorded road miles, but drawn "
								+ CartoGeometry.roundUnit(drawnMiles) + " miles ("
								+ CartoGeometry.roundUnit(straightMiles) + " straight).",
						"Move the endpoints closer, tighten the road curve, or update the connection's distance_miles."));
			} else if (drawnMiles < recorded * 0.60 - 1.0 && (way == null || !way.accepts("MUCH_SHORTER_THAN_ROAD"))) {
				findings.add(new Finding("MUCH_SHORTER_THAN_ROAD", Level.NOTE, List.of(leg.wayKey()),
						Ref.of(Ref.CONNECTION, leg.connectionId()) + " on '" + leg.wayKey() + "' is "
								+ CartoGeometry.roundUnit(recorded) + " recorded road miles, but only "
								+ CartoGeometry.roundUnit(drawnMiles) + " miles on the sheet.",
						"Check the connection distance or route the road with more winding bends."));
			}
		}
	}

	// =========================================================================
	// Phase 3 Life-Cycle Checks
	// =========================================================================

	private static Set<String> checkLifecycleRules(
		Tx tx, ResolvedSheet rs, Map<String, Set<String>> sameAs, List<Finding> findings) {
		Set<String> occupiedPairs = new LinkedHashSet<>();
		int currentDay = tx.queryOne("SELECT seq FROM game_clock WHERE campaign_id = ?", rs.campaignId)
				.map(r -> (int) (r.lng("seq") / GameTime.MINUTES_PER_DAY + 1L)).orElse(1);

		List<ElementModel> nonGoneBuildings = new ArrayList<>();
		for (ElementModel m : rs.byKey.values()) {
			// 1. OVERDUE_WORK: in-progress element whose numeric due_day has been passed by the campaign clock
			if (WorldMapService.isInProgressStatus(m.status) && m.dueDay != null && currentDay > m.dueDay
					&& !m.accepts("OVERDUE_WORK")) {
				String dueSuffix = m.dueLabel != null && !m.dueLabel.isBlank() ? " (" + m.dueLabel + ")" : "";
				findings.add(new Finding("OVERDUE_WORK", Level.WARN, List.of(m.key),
						m.displayName() + " is still " + m.status + " past its due date of Day " + m.dueDay + dueSuffix
								+ " (campaign clock is Day " + currentDay + ").",
						"Update '" + m.key + "' status to STANDING (or extend its due date), or accept OVERDUE_WORK."));
			}

			// 2. UNDATED_CHANGE: transient lifecycle status or lineage (replaces/extends) lacking a `since` day
			boolean transientStatus = "PLANNED".equals(m.status) || "FOOTINGS".equals(m.status)
					|| "BUILDING".equals(m.status) || "DAMAGED".equals(m.status) || "GONE".equals(m.status);
			String repKey = str(m.props, "replaces");
			String extKey = str(m.props, "extends");
			boolean hasLineage = (repKey != null && !repKey.isBlank()) || (extKey != null && !extKey.isBlank());
			if ((transientStatus || hasLineage) && m.sinceDay == null && !m.accepts("UNDATED_CHANGE")) {
				findings.add(new Finding("UNDATED_CHANGE", Level.NOTE, List.of(m.key),
						m.displayName() + " has status " + m.status + (hasLineage ? " with lineage" : "")
								+ " but no 'since' game day recorded.",
						"Supply since: 'Day N' on '" + m.key
								+ "' so temporal renders (as_of) place it accurately, or accept UNDATED_CHANGE."));
			}

			// Lineage reference checks (UNKNOWN_KEY & BUILT_ON_OCCUPIED for replaces)
			if (repKey != null && !repKey.isBlank()) {
				ElementModel target = rs.byKey.get(repKey);
				if (target == null) {
					if (!m.accepts("UNKNOWN_KEY")) {
						findings.add(new Finding("UNKNOWN_KEY", Level.WARN, List.of(m.key),
								m.displayName() + " replaces '" + repKey + "', which is not on the sheet.",
								"Add '" + repKey + "' (with status: GONE) or correct replaces on '" + m.key + "'."));
					}
				} else if (!"GONE".equals(m.status) && !"GONE".equals(target.status)
						&& !m.accepts("BUILT_ON_OCCUPIED")) {
					occupiedPairs.add(pairKey(m.key, target.key));
					findings.add(new Finding("BUILT_ON_OCCUPIED", Level.WARN, List.of(m.key, target.key),
							m.displayName() + " declares replaces '" + target.key + "', which still has status "
									+ target.status + ".",
							"Set '" + target.key
									+ "' status to GONE (with since/until date), or accept BUILT_ON_OCCUPIED."));
				}
			}
			if (extKey != null && !extKey.isBlank() && !rs.byKey.containsKey(extKey) && !m.accepts("UNKNOWN_KEY")) {
				findings.add(new Finding("UNKNOWN_KEY", Level.WARN, List.of(m.key),
						m.displayName() + " extends '" + extKey + "', which is not on the sheet.",
						"Add '" + extKey + "' or correct extends on '" + m.key + "'."));
			}

			if ("BUILDING".equals(m.kind) && !"GONE".equals(m.status)) {
				nonGoneBuildings.add(m);
			}
		}

		// 3. BUILT_ON_OCCUPIED (geometric): PLANNED/FOOTINGS/BUILDING structure overlapping another non-GONE building
		for (int i = 0; i < nonGoneBuildings.size(); i++) {
			ElementModel a = nonGoneBuildings.get(i);
			for (int j = i + 1; j < nonGoneBuildings.size(); j++) {
				ElementModel b = nonGoneBuildings.get(j);
				boolean aInProg = WorldMapService.isInProgressStatus(a.status);
				boolean bInProg = WorldMapService.isInProgressStatus(b.status);
				if (!aInProg && !bInProg) {
					continue;
				}
				String pk = pairKey(a.key, b.key);
				if (occupiedPairs.contains(pk) || isSameAs(a, b, sameAs)
						|| (a.accepts("BUILT_ON_OCCUPIED") && b.accepts("BUILT_ON_OCCUPIED"))) {
					continue;
				}
				if (buildingsOverlap(a, b)) {
					ElementModel builder = aInProg ? a : b;
					ElementModel occupant = aInProg ? b : a;
					if (builder.accepts("BUILT_ON_OCCUPIED")) {
						continue;
					}
					occupiedPairs.add(pk);
					findings.add(new Finding("BUILT_ON_OCCUPIED", Level.WARN, List.of(builder.key, occupant.key),
							builder.displayName() + " (" + builder.status + ") is sited on ground occupied by "
									+ occupant.displayName() + " (" + occupant.status + ").",
							"Set '" + occupant.key + "' status to GONE and name it in '" + builder.key
									+ "'.replaces, relocate '" + builder.key + "', or accept BUILT_ON_OCCUPIED."));
				}
			}
		}

		// 4. DRAWING_STALE: campaign facts, connection states or child sheets advanced past this sheet
		checkDrawingStale(tx, rs, findings);
		return occupiedPairs;
	}

	private static String pairKey(String a, String b) {
		return a.compareTo(b) <= 0 ? a + "\0" + b : b + "\0" + a;
	}

	private static void checkDrawingStale(Tx tx, ResolvedSheet rs, List<Finding> findings) {
		// 4a. Recorded location_fact POPULATION differs from placed element's population
		for (ElementModel m : rs.byKey.values()) {
			if (m.locationId == null || m.population == null || "GONE".equals(m.status) || m.accepts("DRAWING_STALE")) {
				continue;
			}
			List<Row> lfs = rs.locationFactsByLocId.get(m.locationId);
			if (lfs == null || lfs.isEmpty()) {
				continue;
			}
			Row latestPopRow = null;
			for (Row lf : lfs) {
				if (!"POPULATION".equalsIgnoreCase(lf.str("fact_type"))) {
					continue;
				}
				if (latestPopRow == null || lf.intOr("since_day", 0) > latestPopRow.intOr("since_day", 0)
						|| (lf.intOr("since_day", 0) == latestPopRow.intOr("since_day", 0)
								&& lf.id() > latestPopRow.id())) {
					latestPopRow = lf;
				}
			}
			if (latestPopRow != null) {
				Map<String, Object> fj = latestPopRow.map("fact_json");
				if (fj.get("population") instanceof Number n) {
					int factPop = n.intValue();
					if (factPop != m.population) {
						findings.add(new Finding("DRAWING_STALE", Level.NOTE, List.of(m.key),
								m.displayName() + " shows population " + m.population
										+ ", but campaign facts record population " + factPop + ".",
								"Update '" + m.key + "' population to " + factPop
										+ " via world_map:PUT, or accept DRAWING_STALE."));
					}
				}
			}
		}

		// 4b. Bound campaign location_connection is DESTROYED/RUINED/BLOCKED while drawn element is still STANDING
		for (ElementModel m : rs.byKey.values()) {
			if (m.connectionId == null || !"STANDING".equals(m.status) || m.accepts("DRAWING_STALE")) {
				continue;
			}
			var connOpt = tx.find("location_connection", m.connectionId);
			if (connOpt.isEmpty()) {
				continue;
			}
			Map<String, Object> state = connOpt.get().map("state_json");
			if (state.get("state") instanceof String cs) {
				String upper = cs.trim().toUpperCase(Locale.ROOT);
				if (List.of("DESTROYED", "RUINED", "COLLAPSED", "BLOCKED").contains(upper)) {
					findings.add(new Finding("DRAWING_STALE", Level.NOTE, List.of(m.key),
							m.displayName() + " is drawn STANDING, but campaign connection "
									+ Ref.of(Ref.CONNECTION, m.connectionId) + " has state " + upper + ".",
							"Update '" + m.key + "' status to RUINED, DAMAGED or GONE, or accept DRAWING_STALE."));
				}
			}
		}

		// 4c. Child/finer-scale sheet within this location tree was updated on a later game day
		int sheetLatestDay = tx
				.queryOne("SELECT MAX(recorded_day) AS d FROM world_element_history WHERE sheet_id = ?", rs.sheet.id())
				.map(r -> r.intOr("d", 0)).orElse(0);
		if (sheetLatestDay <= 0) {
			return;
		}
		List<Row> descendants = collectDescendants(tx, rs.campaignId, rs.locationId);
		Set<Long> descIds = new LinkedHashSet<>();
		for (Row d : descendants) {
			descIds.add(d.id());
		}
		int myScaleOrder = scaleOrder(rs.scale);
		for (Row other : tx.query("SELECT * FROM world_sheet WHERE campaign_id = ? AND id <> ? ORDER BY id",
				rs.campaignId, rs.sheet.id())) {
			long otherLoc = other.lng("location_id");
			if (!descIds.contains(otherLoc)) {
				continue;
			}
			Scale otherScale = Scale.valueOf(other.str("scale"));
			boolean isChildSheet = otherLoc != rs.locationId || scaleOrder(otherScale) > myScaleOrder;
			if (!isChildSheet) {
				continue;
			}
			int childLatestDay = tx
					.queryOne("SELECT MAX(recorded_day) AS d FROM world_element_history WHERE sheet_id = ?", other.id())
					.map(r -> r.intOr("d", 0)).orElse(0);
			if (childLatestDay > sheetLatestDay) {
				List<ElementModel> bound = rs.byLocationId.getOrDefault(otherLoc, List.of());
				boolean accepted = !bound.isEmpty() && bound.stream().allMatch(e -> e.accepts("DRAWING_STALE"));
				if (accepted) {
					continue;
				}
				List<String> keys = new ArrayList<>();
				for (ElementModel e : bound) {
					keys.add(e.key);
				}
				String childRef = Ref.of(Ref.SHEET, other.id());
				findings.add(new Finding("DRAWING_STALE", Level.NOTE, keys,
						"Child sheet " + childRef + " (" + otherScale.name() + ") was updated on Day " + childLatestDay
								+ ", after this sheet's last change on Day " + sheetLatestDay + ".",
						"Inspect changes on " + childRef + " with world_map:GET {changed_since: 'Day " + sheetLatestDay
								+ "'} and update this sheet if needed."));
			}
		}
	}

	private static int scaleOrder(Scale s) {
		return switch (s) {
		case COUNTRY -> 0;
		case LOCAL -> 1;
		case SETTLEMENT -> 2;
		case SITE -> 3;
		};
	}

	// =========================================================================
	// Phase 2 Settlement & Site Checks
	// =========================================================================

	private static void checkSettlementAndSiteRules(
		Tx tx, ResolvedSheet rs, double extentSpan, Map<String, Set<String>> sameAs, Set<String> occupiedPairs,
		List<Finding> findings) {
		List<ElementModel> walls = new ArrayList<>();
		List<ElementModel> gates = new ArrayList<>();
		List<ElementModel> districts = new ArrayList<>();
		List<ElementModel> buildings = new ArrayList<>();
		List<ElementModel> openSpaces = new ArrayList<>();
		List<ElementModel> yards = new ArrayList<>();
		List<ElementModel> piersDocks = new ArrayList<>();
		List<ElementModel> ways = new ArrayList<>();
		List<ElementModel> allWays = new ArrayList<>();

		for (ElementModel m : rs.byKey.values()) {
			if ("PLANNED".equals(m.status) || "GONE".equals(m.status)) {
				continue;
			}
			switch (m.kind) {
			case "WALL" -> walls.add(m);
			case "GATE" -> gates.add(m);
			case "DISTRICT" -> districts.add(m);
			case "BUILDING" -> buildings.add(m);
			case "SQUARE", "GREEN", "PRECINCT" -> openSpaces.add(m);
			case "YARD" -> yards.add(m);
			case "PIER", "DOCK" -> piersDocks.add(m);
			case "STREET", "ROAD" -> {
				ways.add(m);
				allWays.add(m);
			}
			case "TRACK" -> allWays.add(m);
			default -> {
			}
			}
		}

		// 1. SIZE_MISMATCH (recorded settlement population vs drawn walled/district area)
		if (rs.scale == Scale.SETTLEMENT) {
			checkSettlementSizeMismatch(tx, rs, walls, districts, findings);
		}

		// 2. ENTRANCE_NOT_FACING & 3. SIZE_CONTRADICTED on BUILDINGs
		double faceTolFt = Math.max(45.0, extentSpan * 0.032);
		for (ElementModel b : buildings) {
			for (Map<String, Object> f : b.facts) {
				if (f.get("faces") instanceof String targetKey) {
					checkBuildingFaces(b, targetKey, rs, buildings, faceTolFt, findings);
				}
				if (f.get("size") instanceof List<?> sz && sz.size() == 2 && sz.get(0) instanceof Number w
						&& sz.get(1) instanceof Number h) {
					double expW = rs.unit.toFeet(w.doubleValue());
					double expH = rs.unit.toFeet(h.doubleValue());
					checkBuildingSizeMatch(b, expW, expH, "declared fact size", rs, findings);
				}
			}
			// Check fixed tactical map dimensions if bound to a location or referencing a map:N source
			if (!b.accepts("SIZE_CONTRADICTED")) {
				checkBuildingAgainstSavedMaps(tx, rs, b, findings);
			}
		}

		// 4. BUILDING_OVERLAP (strict interior overlap between two distinct standing/footings buildings)
		for (int i = 0; i < buildings.size(); i++) {
			ElementModel a = buildings.get(i);
			for (int j = i + 1; j < buildings.size(); j++) {
				ElementModel b = buildings.get(j);
				if (occupiedPairs.contains(pairKey(a.key, b.key)) || isSameAs(a, b, sameAs)
						|| (a.accepts("BUILDING_OVERLAP") && b.accepts("BUILDING_OVERLAP"))) {
					continue;
				}
				if (buildingsOverlap(a, b)) {
					findings.add(new Finding("BUILDING_OVERLAP", Level.WARN, List.of(a.key, b.key),
							"Buildings '" + a.displayName() + "' and '" + b.displayName()
									+ "' have overlapping footprints.",
							"Move or resize one of the buildings so their footprints do not overlap."));
				}
			}
		}

		// 5. STREET_THROUGH_WALL (STREET or ROAD crosses THROUGH a WALL without a nearby GATE;
		//    dead-end lanes whose endpoint merely abuts the inner face of a wall do not cross through it)
		double gateTolFt = Math.max(24.0, extentSpan * 0.015);
		for (ElementModel wall : walls) {
			if (wall.curveFt == null || wall.curveFt.length < 2) {
				continue;
			}
			for (ElementModel way : ways) {
				if (way.curveFt == null || way.curveFt.length < 2 || way.accepts("STREET_THROUGH_WALL")
						|| wall.accepts("STREET_THROUGH_WALL")) {
					continue;
				}
				if (wall.closed && !wayCrossesClosedWall(way.curveFt, wall.curveFt)) {
					continue;
				}
				List<double[]> hits = CartoGeometry.polylineIntersections(way.curveFt, wall.curveFt, wall.closed);
				for (double[] hit : hits) {
					if (!wall.closed && isNearWayEndpoint(hit[0], hit[1], way.curveFt, 4.0)) {
						continue;
					}
					if (!hasNearbyGate(hit[0], hit[1], gates, gateTolFt)) {
						double ux = CartoGeometry.roundUnit(rs.unit.fromFeet(hit[0]));
						double uy = CartoGeometry.roundUnit(rs.unit.fromFeet(hit[1]));
						findings.add(new Finding("STREET_THROUGH_WALL", Level.WARN, List.of(way.key, wall.key),
								way.displayName() + " crosses " + wall.displayName() + " without a gate near [" + ux
										+ ", " + uy + "].",
								"Place a GATE on '" + wall.key + "' near [" + ux + ", " + uy
										+ "] or terminate the street inside the wall."));
						break;
					}
				}
			}
		}

		// 6. SURFACE_UNSTATED & 7. EMPTY_OPEN_SPACE
		for (ElementModel space : openSpaces) {
			String surf = str(space.props, "surface");
			if ("SQUARE".equals(space.kind) && (surf == null || surf.isBlank()) && !space.accepts("SURFACE_UNSTATED")) {
				findings.add(new Finding("SURFACE_UNSTATED", Level.NOTE, List.of(space.key),
						space.displayName() + " is a SQUARE with no surface specified.",
						"Set surface to COBBLE, PAVED, GRAVEL or EARTH (or accept SURFACE_UNSTATED)."));
			}
			if (space.curveFt != null && space.curveFt.length >= 3 && !space.accepts("EMPTY_OPEN_SPACE")) {
				double areaSqFt = Math.abs(CartoGeometry.signedArea(space.curveFt));
				boolean hasName = space.name != null && !space.name.isBlank();
				boolean hasSurface = surf != null && !surf.isBlank();
				if (areaSqFt >= 20_000.0 && !hasName && !hasSurface && !spaceHasFeature(space, buildings, rs)) {
					findings.add(new Finding("EMPTY_OPEN_SPACE", Level.NOTE, List.of(space.key),
							"Unnamed open " + space.kind.toLowerCase(Locale.ROOT) + " '" + space.key + "' ("
									+ CartoGeometry.roundUnit(areaSqFt / PopulationModel.SQ_FT_PER_ACRE)
									+ " acres) has no surface, name or buildings.",
							"Name it, set its surface, place a building/landmark in it, or accept EMPTY_OPEN_SPACE."));
				}
			}
		}

		// 8. REGULAR_WALL (overly geometric circle or axis-aligned box on a SETTLEMENT wall)
		if (rs.scale == Scale.SETTLEMENT) {
			for (ElementModel wall : walls) {
				if (!wall.closed || wall.rawPtsFt == null || wall.rawPtsFt.length < 4 || wall.accepts("REGULAR_WALL")) {
					continue;
				}
				if (isSuspiciouslyRegularWall(wall.rawPtsFt)) {
					findings.add(new Finding("REGULAR_WALL", Level.NOTE, List.of(wall.key),
							wall.displayName()
									+ " has an unusually regular geometric outline for a medieval settlement wall.",
							"Vary wall vertices slightly to follow terrain/gates, or accept REGULAR_WALL for a planned fortress."));
				}
			}
		}

		// 9. BUILDING_SCALE (relative-scale sanity check comparing drawn building span to typical range for its use)
		for (ElementModel b : buildings) {
			if (b.accepts("BUILDING_SCALE")) {
				continue;
			}
			String use = str(b.props, "use");
			if (use == null || use.isBlank() || "OTHER".equalsIgnoreCase(use)) {
				continue;
			}
			double spanFt;
			if (b.partBoxesFt.size() == 1) {
				double[] box = b.partBoxesFt.get(0);
				spanFt = Math.max(box[0], box[1]);
			} else {
				double[] ubb = unionBoundingBox(buildingPolys(b));
				if (ubb == null) {
					continue;
				}
				spanFt = Math.max(ubb[2] - ubb[0], ubb[3] - ubb[1]);
			}
			double[] range = CartoStyle.plausibleBuildingSpanFt(use);
			if (spanFt < range[0] || spanFt > range[1]) {
				double spanU = CartoGeometry.roundUnit(rs.unit.fromFeet(spanFt));
				double minU = CartoGeometry.roundUnit(rs.unit.fromFeet(range[0]));
				double maxU = CartoGeometry.roundUnit(rs.unit.fromFeet(range[1]));
				String spanUnit = CartoStyle.unitLabel(rs.unit, spanU);
				String rangeUnit = CartoStyle.unitLabel(rs.unit, maxU);
				findings.add(new Finding("BUILDING_SCALE", Level.NOTE, List.of(b.key),
						b.displayName() + " (" + use + ") spans " + spanU + " " + spanUnit
								+ ", outside the typical relative scale (" + minU + "–" + maxU + " " + rangeUnit + ").",
						"Resize " + b.displayName()
								+ " to match nearby buildings (or omit size with `at` to auto-size), or accept BUILDING_SCALE."));
			}
		}

		// 10. DOCK_UNCONNECTED (connected DOCK/PIER complex must be reached by a STREET, ROAD, TRACK, SQUARE or YARD)
		if (!piersDocks.isEmpty()) {
			checkDockConnectivity(piersDocks, allWays, openSpaces, yards, findings);
		}

		// 11. GATE_UNCONNECTED (each GATE on a closed WALL should connect traffic on both its interior & exterior sides)
		if (!gates.isEmpty() && !walls.isEmpty()) {
			checkGateConnectivity(gates, walls, allWays, openSpaces, yards, piersDocks, findings);
		}
	}

	private static void checkDockConnectivity(
		List<ElementModel> piersDocks, List<ElementModel> allWays, List<ElementModel> openSpaces,
		List<ElementModel> yards, List<Finding> findings) {
		int n = piersDocks.size();
		List<List<double[][]>> polysList = new ArrayList<>(n);
		for (ElementModel pd : piersDocks) {
			polysList.add(buildingPolys(pd));
		}
		boolean[] visited = new boolean[n];
		for (int i = 0; i < n; i++) {
			if (visited[i] || polysList.get(i).isEmpty()) {
				continue;
			}
			// BFS connected DOCK/PIER complex (touching or within 28 ft)
			List<Integer> comp = new ArrayList<>();
			var queue = new ArrayDeque<Integer>();
			visited[i] = true;
			queue.add(i);
			while (!queue.isEmpty()) {
				int cur = queue.poll();
				comp.add(cur);
				for (int j = 0; j < n; j++) {
					if (visited[j] || polysList.get(j).isEmpty()) {
						continue;
					}
					if (polyListsWithin(polysList.get(cur), polysList.get(j), 28.0)) {
						visited[j] = true;
						queue.add(j);
					}
				}
			}
			boolean allAccepted = true;
			boolean connected = false;
			ElementModel primary = piersDocks.get(comp.get(0));
			for (int idx : comp) {
				ElementModel pd = piersDocks.get(idx);
				if ("DOCK".equals(pd.kind) && !"DOCK".equals(primary.kind)) {
					primary = pd;
				}
				if (!pd.accepts("DOCK_UNCONNECTED")) {
					allAccepted = false;
				}
				if (!connected && isDockReached(polysList.get(idx), allWays, openSpaces, yards, 26.0)) {
					connected = true;
				}
			}
			if (!connected && !allAccepted) {
				List<String> keys = new ArrayList<>(comp.size());
				for (int idx : comp) {
					keys.add(piersDocks.get(idx).key);
				}
				findings.add(new Finding("DOCK_UNCONNECTED", Level.WARN, keys,
						primary.displayName() + " has no STREET, ROAD, TRACK, or SQUARE reaching its landward edge.",
						"Extend a STREET, ROAD, or paved quay apron onto " + primary.displayName()
								+ " so port traffic and wagons can reach the waterfront, or accept DOCK_UNCONNECTED."));
			}
		}
	}

	private static boolean isDockReached(
		List<double[][]> dockPolys, List<ElementModel> allWays, List<ElementModel> openSpaces, List<ElementModel> yards,
		double tolFt) {
		for (double[][] poly : dockPolys) {
			for (ElementModel way : allWays) {
				if (way.curveFt == null || way.curveFt.length < 2) {
					continue;
				}
				for (double[] p : way.curveFt) {
					if (CartoGeometry.pointInPolygon(p[0], p[1], poly)
							|| CartoGeometry.distanceToPolyline(p[0], p[1], poly, true) <= tolFt) {
						return true;
					}
				}
				if (!CartoGeometry.polylineIntersections(way.curveFt, poly, true).isEmpty()) {
					return true;
				}
			}
			for (ElementModel sp : openSpaces) {
				if (("SQUARE".equals(sp.kind) || "PRECINCT".equals(sp.kind)) && sp.curveFt != null
						&& sp.curveFt.length >= 3 && polysWithin(poly, sp.curveFt, tolFt)) {
					return true;
				}
			}
			for (ElementModel yd : yards) {
				if (yd.curveFt != null && yd.curveFt.length >= 3 && polysWithin(poly, yd.curveFt, tolFt)) {
					return true;
				}
			}
		}
		return false;
	}

	private static void checkGateConnectivity(
		List<ElementModel> gates, List<ElementModel> walls, List<ElementModel> allWays, List<ElementModel> openSpaces,
		List<ElementModel> yards, List<ElementModel> piersDocks, List<Finding> findings) {
		for (ElementModel gate : gates) {
			if (gate.atFt == null || gate.accepts("GATE_UNCONNECTED")) {
				continue;
			}
			ElementModel targetWall = null;
			String wallKey = str(gate.props, "wall");
			if (wallKey != null && !wallKey.isBlank()) {
				for (ElementModel w : walls) {
					if (wallKey.equals(w.key)) {
						targetWall = w;
						break;
					}
				}
			} else {
				double bestD = 80.0;
				for (ElementModel w : walls) {
					if (w.curveFt != null && w.curveFt.length >= 2) {
						double d = CartoGeometry.distanceToPolyline(gate.atFt[0], gate.atFt[1], w.curveFt, w.closed);
						if (d <= bestD) {
							bestD = d;
							targetWall = w;
						}
					}
				}
			}
			if (targetWall == null || !targetWall.closed || targetWall.curveFt == null
					|| targetWall.curveFt.length < 3) {
				continue;
			}
			double gx = gate.atFt[0];
			double gy = gate.atFt[1];
			double[][] wallPoly = targetWall.curveFt;
			boolean interiorOk = false;
			boolean exteriorOk = false;

			// 1. Check STREET / ROAD / TRACK along exact canonical-foot offsets from the gate on each side of the wall
			for (ElementModel way : allWays) {
				if (way.curveFt == null || way.curveFt.length < 2) {
					continue;
				}
				if (CartoGeometry.distanceToPolyline(gx, gy, way.curveFt, false) > 36.0) {
					continue;
				}
				for (int i = 0; i < way.curveFt.length - 1; i++) {
					double[] p = way.curveFt[i];
					double[] q = way.curveFt[i + 1];
					double dx = q[0] - p[0];
					double dy = q[1] - p[1];
					double segLen = StrictMath.hypot(dx, dy);
					if (segLen < 1e-3) {
						continue;
					}
					double u = Math.max(0.0, Math.min(1.0, ((gx - p[0]) * dx + (gy - p[1]) * dy) / (segLen * segLen)));
					double cx = p[0] + dx * u;
					double cy = p[1] + dy * u;
					if (StrictMath.hypot(cx - gx, cy - gy) > 36.0) {
						continue;
					}
					double ux = dx / segLen;
					double uy = dy / segLen;
					double baseAlong = u * segLen;
					for (double ds : new double[] {-70.0, -42.0, -20.0, 20.0, 42.0, 70.0}) {
						double along = baseAlong + ds;
						if (along < 0.0 || along > segLen) {
							continue;
						}
						double mx = p[0] + ux * along;
						double my = p[1] + uy * along;
						if (StrictMath.hypot(mx - gx, my - gy) >= 10.0
								&& CartoGeometry.distanceToPolyline(mx, my, wallPoly, true) > 6.0) {
							if (CartoGeometry.pointInPolygon(mx, my, wallPoly)) {
								interiorOk = true;
							} else {
								exteriorOk = true;
							}
						}
					}
				}
			}
			// 2. Adjacent interior/exterior SQUARE, PRECINCT, YARD, DOCK or PIER abutting the gate
			if (!interiorOk || !exteriorOk) {
				for (ElementModel sp : openSpaces) {
					if (sp.curveFt != null && sp.curveFt.length >= 3
							&& CartoGeometry.distanceToPolyline(gx, gy, sp.curveFt, true) <= 85.0) {
						double[] c = CartoGeometry.polygonCentroid(sp.curveFt);
						if (CartoGeometry.pointInPolygon(c[0], c[1], wallPoly)) {
							interiorOk = true;
						} else {
							exteriorOk = true;
						}
					}
				}
			}
			if (!interiorOk || !exteriorOk) {
				for (ElementModel yd : yards) {
					if (yd.curveFt != null && yd.curveFt.length >= 3
							&& CartoGeometry.distanceToPolyline(gx, gy, yd.curveFt, true) <= 85.0) {
						double[] c = CartoGeometry.polygonCentroid(yd.curveFt);
						if (CartoGeometry.pointInPolygon(c[0], c[1], wallPoly)) {
							interiorOk = true;
						} else {
							exteriorOk = true;
						}
					}
				}
			}
			if (!exteriorOk) {
				for (ElementModel pd : piersDocks) {
					for (double[][] poly : buildingPolys(pd)) {
						if (CartoGeometry.pointInPolygon(gx, gy, poly)
								|| CartoGeometry.distanceToPolyline(gx, gy, poly, true) <= 45.0) {
							exteriorOk = true;
							break;
						}
					}
					if (exteriorOk) {
						break;
					}
				}
			}
			if (!interiorOk || !exteriorOk) {
				String sideMissing = !interiorOk && !exteriorOk ? "either side"
						: (!interiorOk ? "its interior side" : "its exterior side");
				findings.add(new Finding("GATE_UNCONNECTED", Level.WARN, List.of(gate.key),
						gate.displayName() + " has no connecting street, road, track, or quay on " + sideMissing + ".",
						"Extend a STREET/ROAD/TRACK through " + gate.displayName()
								+ " to connect traffic on both sides of the wall, or accept GATE_UNCONNECTED."));
			}
		}
	}

	private static boolean polyListsWithin(List<double[][]> a, List<double[][]> b, double tolFt) {
		for (double[][] pa : a) {
			for (double[][] pb : b) {
				if (polysWithin(pa, pb, tolFt)) {
					return true;
				}
			}
		}
		return false;
	}

	private static boolean polysWithin(double[][] a, double[][] b, double tolFt) {
		double[] bbA = CartoGeometry.boundingBox(a);
		double[] bbB = CartoGeometry.boundingBox(b);
		if (bbA[2] + tolFt < bbB[0] || bbB[2] + tolFt < bbA[0] || bbA[3] + tolFt < bbB[1] || bbB[3] + tolFt < bbA[1]) {
			return false;
		}
		for (double[] p : a) {
			if (CartoGeometry.pointInPolygon(p[0], p[1], b)
					|| CartoGeometry.distanceToPolyline(p[0], p[1], b, true) <= tolFt) {
				return true;
			}
		}
		for (double[] p : b) {
			if (CartoGeometry.pointInPolygon(p[0], p[1], a)
					|| CartoGeometry.distanceToPolyline(p[0], p[1], a, true) <= tolFt) {
				return true;
			}
		}
		return !CartoGeometry.polylineIntersections(a, b, true).isEmpty();
	}

	private static void checkSettlementSizeMismatch(
		Tx tx, ResolvedSheet rs, List<ElementModel> walls, List<ElementModel> districts, List<Finding> findings) {
		Integer pop = findSettlementPopulation(tx, rs);
		if (pop == null || pop <= 0) {
			return;
		}
		double drawnSqFt = 0.0;
		ElementModel primary = null;
		for (ElementModel w : walls) {
			if (w.closed && w.curveFt != null && w.curveFt.length >= 3) {
				double a = Math.abs(CartoGeometry.signedArea(w.curveFt));
				if (a > drawnSqFt) {
					drawnSqFt = a;
					primary = w;
				}
			}
		}
		if (drawnSqFt <= 0.0) {
			for (ElementModel d : districts) {
				if (d.curveFt != null && d.curveFt.length >= 3) {
					drawnSqFt += Math.abs(CartoGeometry.signedArea(d.curveFt));
					if (primary == null) {
						primary = d;
					}
				}
			}
		}
		if (drawnSqFt <= 0.0 || (primary != null && primary.accepts("SIZE_MISMATCH"))) {
			return;
		}
		String kindGuess = pop >= 8_000 ? "CITY" : pop >= 1_500 ? "TOWN" : pop >= 300 ? "VILLAGE" : "HAMLET";
		PopulationModel.Derived est = PopulationModel.derive(pop, kindGuess, null);
		double expectedSqFt = est.builtAreaSqFt();
		if (expectedSqFt <= 0.0) {
			return;
		}
		double ratio = drawnSqFt / expectedSqFt;
		if (ratio > 3.0 || ratio < 0.33) {
			double drawnAcres = CartoGeometry.roundUnit(drawnSqFt / PopulationModel.SQ_FT_PER_ACRE);
			double expAcres = CartoGeometry.roundUnit(est.builtAreaAcres());
			String key = primary != null ? primary.key : "sheet";
			findings.add(new Finding("SIZE_MISMATCH", Level.WARN, List.of(key),
					"Recorded population (" + pop + ") implies ~" + expAcres + " built acres (HOUSE_DEFAULT), but "
							+ "the drawn settlement footprint is " + drawnAcres + " acres ("
							+ CartoGeometry.roundUnit(ratio) + "x).",
					"Resize the wall/districts, adjust population/dials, or accept SIZE_MISMATCH on '" + key + "'."));
		}
	}

	private static Integer findSettlementPopulation(Tx tx, ResolvedSheet rs) {
		for (Row lf : rs.locationFactsByLocId.getOrDefault(rs.locationId, List.of())) {
			if ("POPULATION".equalsIgnoreCase(lf.str("fact_type"))) {
				Map<String, Object> fj = lf.map("fact_json");
				for (String k : List.of("population", "value", "count")) {
					if (fj.get(k) instanceof Number n && n.intValue() > 0) {
						return n.intValue();
					}
				}
			}
		}
		// Fallback: population recorded on any world_element bound to this settlement location
		List<Row> els = tx.query(
				"SELECT population FROM world_element WHERE campaign_id = ? AND location_id = ? AND population IS NOT NULL ORDER BY id LIMIT 1",
				rs.campaignId, rs.locationId);
		if (!els.isEmpty()) {
			return els.get(0).integer("population");
		}
		return null;
	}

	private static void checkBuildingFaces(
		ElementModel b, String targetKey, ResolvedSheet rs, List<ElementModel> allBuildings, double tolFt,
		List<Finding> findings) {
		ElementModel target = rs.byKey.get(targetKey);
		if (target == null) {
			if (!b.accepts("UNKNOWN_KEY")) {
				unknownKeyFinding(b, targetKey, findings);
			}
			return;
		}
		if (b.accepts("ENTRANCE_NOT_FACING")) {
			return;
		}
		List<double[][]> bPolys = buildingPolys(b);
		if (bPolys.isEmpty() || target.curveFt == null || target.curveFt.length < 2) {
			return;
		}
		double minDist = Double.POSITIVE_INFINITY;
		double[] bestFrom = null;
		double[] bestTo = null;
		for (double[][] poly : bPolys) {
			for (double[] v : poly) {
				if (target.closed && CartoGeometry.pointInPolygon(v[0], v[1], target.curveFt)) {
					minDist = 0.0;
					bestFrom = v;
					bestTo = v;
					break;
				}
				Projection pr = CartoGeometry.projectOntoPolyline(v[0], v[1], target.curveFt, target.closed);
				if (pr.distance() < minDist) {
					minDist = pr.distance();
					bestFrom = v;
					bestTo = new double[] {pr.x(), pr.y()};
				}
			}
		}
		boolean blocked = false;
		if (minDist <= tolFt && minDist > 2.0 && bestFrom != null && bestTo != null) {
			double[][] sight = new double[][] {bestFrom, bestTo};
			for (ElementModel other : allBuildings) {
				if (other.key.equals(b.key) || other.key.equals(targetKey)) {
					continue;
				}
				for (double[][] op : buildingPolys(other)) {
					if (!CartoGeometry.polylineIntersections(sight, op, true).isEmpty()) {
						blocked = true;
						break;
					}
				}
				if (blocked) {
					break;
				}
			}
		}
		if (minDist > tolFt || blocked) {
			double distU = CartoGeometry.roundUnit(rs.unit.fromFeet(minDist));
			findings.add(new Finding("ENTRANCE_NOT_FACING", Level.WARN, List.of(b.key, targetKey),
					b.displayName() + " is recorded as facing " + target.displayName()
							+ (blocked ? " but another building sits between them."
									: (" but sits " + distU + " " + CartoStyle.unitLabel(rs.unit, distU) + " away.")),
					"Move " + b.displayName() + " to front directly onto " + target.displayName()
							+ " or clear the obstruction."));
		}
	}

	private static void checkBuildingSizeMatch(
		ElementModel b, double expWFt, double expHFt, String sourceLabel, ResolvedSheet rs, List<Finding> findings) {
		if (b.accepts("SIZE_CONTRADICTED") || expWFt <= 0.0 || expHFt <= 0.0) {
			return;
		}
		double expMax = Math.max(expWFt, expHFt);
		double expMin = Math.min(expWFt, expHFt);

		// Check if ANY single wing matches (common when a named wing is part of a complex)
		for (double[] box : b.partBoxesFt) {
			double bMax = Math.max(box[0], box[1]);
			double bMin = Math.min(box[0], box[1]);
			if (dimsMatch(bMax, expMax) && dimsMatch(bMin, expMin)) {
				return;
			}
		}
		// Also check union bounding box of all parts
		double[] ubb = unionBoundingBox(buildingPolys(b));
		if (ubb != null) {
			double uMax = Math.max(ubb[2] - ubb[0], ubb[3] - ubb[1]);
			double uMin = Math.min(ubb[2] - ubb[0], ubb[3] - ubb[1]);
			if (dimsMatch(uMax, expMax) && dimsMatch(uMin, expMin)) {
				return;
			}
			findings.add(new Finding("SIZE_CONTRADICTED", Level.WARN, List.of(b.key),
					b.displayName() + " is drawn " + CartoGeometry.roundUnit(rs.unit.fromFeet(uMax)) + "x"
							+ CartoGeometry.roundUnit(rs.unit.fromFeet(uMin)) + " " + CartoStyle.unitLabel(rs.unit, 2)
							+ " but " + sourceLabel + " specifies " + CartoGeometry.roundUnit(rs.unit.fromFeet(expMax))
							+ "x" + CartoGeometry.roundUnit(rs.unit.fromFeet(expMin)) + ".",
					"Resize " + b.displayName() + " to match " + sourceLabel + " or accept SIZE_CONTRADICTED."));
		}
	}

	private static void checkBuildingAgainstSavedMaps(Tx tx, ResolvedSheet rs, ElementModel b, List<Finding> findings) {
		List<Row> scenes = new ArrayList<>();
		if (b.locationId != null) {
			scenes.addAll(tx.query(
					"SELECT id, name, document_json FROM map_scene WHERE campaign_id = ? AND location_id = ? AND kind IN ('SCENE','DUNGEON') ORDER BY id LIMIT 4",
					rs.campaignId, b.locationId));
		}
		for (Object src : b.row.list("sources_json")) {
			if (src instanceof String s && s.startsWith("map:")) {
				try {
					long mid = Ref.id(s, Ref.MAP);
					List<Row> direct = tx.query(
							"SELECT id, name, document_json FROM map_scene WHERE campaign_id = ? AND id = ? AND kind IN ('SCENE','DUNGEON')",
							rs.campaignId, mid);
					scenes.addAll(direct);
				} catch (RuntimeException ignored) {
				}
			}
		}
		for (Row sc : scenes) {
			Map<String, Object> doc = sc.map("document_json");
			Object rawBounds = doc.get("bounds_ft");
			if (rawBounds == null && doc.get("geometry") instanceof Map<?, ?> geom) {
				rawBounds = geom.get("bounds_ft");
			}
			if (rawBounds instanceof List<?> arr && arr.size() == 4 && arr.get(2) instanceof Number w
					&& arr.get(3) instanceof Number h) {
				checkBuildingSizeMatch(b, w.doubleValue(), h.doubleValue(), "saved map " + Ref.of(Ref.MAP, sc.id()), rs,
						findings);
				return;
			}
		}
	}

	private static boolean dimsMatch(double drawn, double expected) {
		double tol = Math.max(4.0, expected * 0.12);
		return Math.abs(drawn - expected) <= tol;
	}

	private static boolean buildingsOverlap(ElementModel a, ElementModel b) {
		List<double[][]> pa = buildingPolys(a);
		List<double[][]> pb = buildingPolys(b);
		for (double[][] polyA : pa) {
			double[] bbA = CartoGeometry.boundingBox(polyA);
			for (double[][] polyB : pb) {
				double[] bbB = CartoGeometry.boundingBox(polyB);
				if (bbA[2] <= bbB[0] + 0.5 || bbA[0] >= bbB[2] - 0.5 || bbA[3] <= bbB[1] + 0.5
						|| bbA[1] >= bbB[3] - 0.5) {
					continue;
				}
				if (polygonsStrictlyOverlap(polyA, polyB)) {
					return true;
				}
			}
		}
		return false;
	}

	private static boolean polygonsStrictlyOverlap(double[][] a, double[][] b) {
		// Inset slightly toward centroid (up to ~3 ft masonry party-wall thickness, capped at 14% of width)
		// so abutting attached wings sharing a stone wall do not false-positive as overlapping buildings
		double[][] sa = insetForPartyWall(a);
		double[][] sb = insetForPartyWall(b);
		for (double[] p : sa) {
			if (CartoGeometry.pointInPolygon(p[0], p[1], sb)) {
				return true;
			}
		}
		for (double[] p : sb) {
			if (CartoGeometry.pointInPolygon(p[0], p[1], sa)) {
				return true;
			}
		}
		double[] ca = CartoGeometry.polygonCentroid(sa);
		if (CartoGeometry.pointInPolygon(ca[0], ca[1], sb)) {
			return true;
		}
		double[] cb = CartoGeometry.polygonCentroid(sb);
		if (CartoGeometry.pointInPolygon(cb[0], cb[1], sa)) {
			return true;
		}
		return !CartoGeometry.polylineIntersections(sa, sb, true).isEmpty();
	}

	private static double[][] insetForPartyWall(double[][] poly) {
		double[] c = CartoGeometry.polygonCentroid(poly);
		double[] bb = CartoGeometry.boundingBox(poly);
		double minDim = Math.min(bb[2] - bb[0], bb[3] - bb[1]);
		double insetFt = Math.min(2.8, minDim * 0.14);
		double[][] out = new double[poly.length][2];
		for (int i = 0; i < poly.length; i++) {
			double dx = poly[i][0] - c[0];
			double dy = poly[i][1] - c[1];
			double len = StrictMath.hypot(dx, dy);
			double f = len > 1e-6 ? Math.max(0.5, (len - insetFt) / len) : 0.9;
			out[i][0] = c[0] + dx * f;
			out[i][1] = c[1] + dy * f;
		}
		return out;
	}

	private static boolean wayCrossesClosedWall(double[][] wayFt, double[][] wallFt) {
		boolean anyIn = false;
		boolean anyOut = false;
		for (int i = 0; i < wayFt.length; i++) {
			double[] p = wayFt[i];
			if (CartoGeometry.distanceToPolyline(p[0], p[1], wallFt, true) > 3.0) {
				if (CartoGeometry.pointInPolygon(p[0], p[1], wallFt)) {
					anyIn = true;
				} else {
					anyOut = true;
				}
			}
			if (i + 1 < wayFt.length) {
				double mx = 0.5 * (p[0] + wayFt[i + 1][0]);
				double my = 0.5 * (p[1] + wayFt[i + 1][1]);
				if (CartoGeometry.distanceToPolyline(mx, my, wallFt, true) > 3.0) {
					if (CartoGeometry.pointInPolygon(mx, my, wallFt)) {
						anyIn = true;
					} else {
						anyOut = true;
					}
				}
			}
			if (anyIn && anyOut) {
				return true;
			}
		}
		return false;
	}

	private static boolean isNearWayEndpoint(double x, double y, double[][] wayFt, double tolFt) {
		double[] first = wayFt[0];
		double[] last = wayFt[wayFt.length - 1];
		return StrictMath.hypot(x - first[0], y - first[1]) <= tolFt
				|| StrictMath.hypot(x - last[0], y - last[1]) <= tolFt;
	}

	private static boolean hasNearbyGate(double x, double y, List<ElementModel> gates, double tolFt) {
		for (ElementModel g : gates) {
			if (g.atFt != null && StrictMath.hypot(g.atFt[0] - x, g.atFt[1] - y) <= tolFt) {
				return true;
			}
		}
		return false;
	}

	private static boolean spaceHasFeature(ElementModel space, List<ElementModel> buildings, ResolvedSheet rs) {
		for (ElementModel b : buildings) {
			double[] c = elementAnchorFt(b);
			if (c != null && (CartoGeometry.pointInPolygon(c[0], c[1], space.curveFt)
					|| CartoGeometry.distanceToPolyline(c[0], c[1], space.curveFt, true) <= 20.0)) {
				return true;
			}
		}
		for (ElementModel m : rs.byKey.values()) {
			if (m.atFt != null && m.kindSpec != null && m.kindSpec.isPlaceOrCrossing()
					&& CartoGeometry.pointInPolygon(m.atFt[0], m.atFt[1], space.curveFt)) {
				return true;
			}
		}
		return false;
	}

	private static boolean isSuspiciouslyRegularWall(double[][] pts) {
		int n = pts.length;
		if (n == 4) {
			// Flag an exact rectangular box around a medieval town (all 4 corners ~90 deg)
			for (int i = 0; i < 4; i++) {
				double[] prev = pts[(i + 3) % 4];
				double[] cur = pts[i];
				double[] next = pts[(i + 1) % 4];
				double ax = prev[0] - cur[0];
				double ay = prev[1] - cur[1];
				double bx = next[0] - cur[0];
				double by = next[1] - cur[1];
				double la = StrictMath.hypot(ax, ay);
				double lb = StrictMath.hypot(bx, by);
				if (la < 1e-6 || lb < 1e-6) {
					return false;
				}
				double cos = Math.abs((ax * bx + ay * by) / (la * lb));
				if (cos > 0.12) { // more than ~7 deg away from 90 deg
					return false;
				}
			}
			return true;
		}
		if (n >= 8) {
			double[] c = CartoGeometry.polygonCentroid(pts);
			double mean = 0.0;
			double[] rs = new double[n];
			for (int i = 0; i < n; i++) {
				rs[i] = StrictMath.hypot(pts[i][0] - c[0], pts[i][1] - c[1]);
				mean += rs[i];
			}
			mean /= n;
			if (mean < 1e-6) {
				return false;
			}
			double var = 0.0;
			for (double r : rs) {
				double d = r - mean;
				var += d * d;
			}
			double cv = Math.sqrt(var / n) / mean;
			return cv < 0.035;
		}
		return false;
	}

	private static List<double[][]> buildingPolys(ElementModel m) {
		if (!m.partsFt.isEmpty()) {
			return m.partsFt;
		}
		if (m.curveFt != null && m.curveFt.length >= 3) {
			return List.<double[][]> of(m.curveFt);
		}
		return List.of();
	}

	private static double[] elementAnchorFt(ElementModel m) {
		if (m.atFt != null) {
			return m.atFt;
		}
		if (!m.partsFt.isEmpty()) {
			double sx = 0.0;
			double sy = 0.0;
			int cnt = 0;
			for (double[][] poly : m.partsFt) {
				for (double[] p : poly) {
					sx += p[0];
					sy += p[1];
					cnt++;
				}
			}
			if (cnt > 0) {
				return new double[] {sx / cnt, sy / cnt};
			}
		}
		if (m.curveFt != null && m.curveFt.length > 0) {
			return m.closed ? CartoGeometry.polygonCentroid(m.curveFt) : CartoGeometry.pointAtFraction(m.curveFt, 0.5);
		}
		return null;
	}

	private static double[] unionBoundingBox(List<double[][]> polys) {
		if (polys.isEmpty()) {
			return null;
		}
		double minX = Double.POSITIVE_INFINITY;
		double minY = Double.POSITIVE_INFINITY;
		double maxX = Double.NEGATIVE_INFINITY;
		double maxY = Double.NEGATIVE_INFINITY;
		for (double[][] poly : polys) {
			for (double[] p : poly) {
				minX = Math.min(minX, p[0]);
				minY = Math.min(minY, p[1]);
				maxX = Math.max(maxX, p[0]);
				maxY = Math.max(maxY, p[1]);
			}
		}
		return Double.isFinite(minX) ? new double[] {minX, minY, maxX, maxY} : null;
	}

	private static double[] readBoxMeta(Object raw) {
		if (!(raw instanceof Map<?, ?> m)) {
			return null;
		}
		double[] c = readPt(m.get("center"));
		double[] sz = readPt(m.get("size"));
		if (c == null || sz == null) {
			return null;
		}
		double rot = m.get("rotate") instanceof Number n ? n.doubleValue() : 0.0;
		return new double[] {sz[0], sz[1], c[0], c[1], rot};
	}

	// =========================================================================
	// Location Fact Resolution & Helpers
	// =========================================================================

	static Map<String, Object> resolveLocationFactToElementFact(Row lf, ResolvedSheet rs) {
		String type = lf.str("fact_type").toLowerCase(Locale.ROOT);
		if ("population".equals(type)) {
			return null;
		}
		String targetRef = lf.str("target_ref");
		Map<String, Object> payload = lf.map("fact_json");
		var out = new LinkedHashMap<String, Object>(payload);
		if (targetRef != null && !targetRef.isBlank()) {
			String targetKey = resolveTargetRefToKey(targetRef, rs);
			if (targetKey == null) {
				return null; // unplaced target -> skipped here and reported in FACTS gaps
			}
			out.put(type, targetKey);
		} else if ("coastal".equals(type)) {
			out.put("coastal", true);
		}
		return out;
	}

	private static String resolveTargetRefToKey(String targetRef, ResolvedSheet rs) {
		if (targetRef.startsWith(Ref.LOCATION + ":")) {
			try {
				long id = Ref.id(targetRef, Ref.LOCATION);
				List<ElementModel> list = rs.byLocationId.get(id);
				return list != null && !list.isEmpty() ? list.get(0).key : null;
			} catch (RuntimeException e) {
				return null;
			}
		}
		if (rs.byKey.containsKey(targetRef)) {
			return targetRef;
		}
		for (ElementModel m : rs.byKey.values()) {
			if (m.name != null && m.name.equalsIgnoreCase(targetRef)) {
				return m.key;
			}
		}
		return null;
	}

	private static boolean hasLocationPopulation(ResolvedSheet rs, Long locationId) {
		if (locationId == null) {
			return false;
		}
		for (Row lf : rs.locationFactsByLocId.getOrDefault(locationId, List.of())) {
			if ("POPULATION".equalsIgnoreCase(lf.str("fact_type"))) {
				return true;
			}
		}
		return false;
	}

	private static boolean isWaterAllowedPlace(ElementModel m) {
		if ("LIGHTHOUSE".equals(m.kind) || "FERRY".equals(m.kind) || "BRIDGE".equals(m.kind) || "FORD".equals(m.kind)) {
			return true;
		}
		if ("SHIPWRECK".equalsIgnoreCase(str(m.props, "icon")) || "LIGHTHOUSE".equalsIgnoreCase(str(m.props, "icon"))) {
			return true;
		}
		for (Map<String, Object> f : m.facts) {
			if (Boolean.TRUE.equals(f.get("coastal"))) {
				return true;
			}
		}
		return false;
	}

	private static double minDistanceToCoasts(double x, double y, List<ElementModel> coasts, List<double[][]> islands) {
		double best = Double.POSITIVE_INFINITY;
		for (ElementModel c : coasts) {
			if (c.curveFt != null && c.curveFt.length >= 2) {
				best = Math.min(best, CartoGeometry.distanceToPolyline(x, y, c.curveFt, false));
			}
		}
		for (double[][] isl : islands) {
			if (isl != null && isl.length >= 3) {
				best = Math.min(best, CartoGeometry.distanceToPolyline(x, y, isl, true));
			}
		}
		return best;
	}

	private static void unknownKeyFinding(ElementModel m, String targetKey, List<Finding> findings) {
		findings.add(new Finding("UNKNOWN_KEY", Level.WARN, List.of(m.key),
				"Fact on '" + m.key + "' refers to '" + targetKey + "', which is not on the sheet yet.",
				"Add '" + targetKey + "' to the sheet; the fact is kept."));
	}

	private static boolean allAccept(List<String> keys, Map<String, ElementModel> byKey, String rule) {
		for (String k : keys) {
			ElementModel m = byKey.get(k);
			if (m == null || !m.accepts(rule)) {
				return false;
			}
		}
		return true;
	}

	private static String oppositeOctant(String dir) {
		return switch (CartoGeometry.normalizeOctant(dir)) {
		case "N" -> "S";
		case "NE" -> "SW";
		case "E" -> "W";
		case "SE" -> "NW";
		case "S" -> "N";
		case "SW" -> "NE";
		case "W" -> "E";
		case "NW" -> "SE";
		default -> "";
		};
	}

	static List<Row> collectDescendants(Tx tx, long campaignId, long rootLocationId) {
		List<Row> allLocs = tx.query("SELECT * FROM location WHERE campaign_id = ? ORDER BY id", campaignId);
		Map<Long, List<Row>> childrenByParent = new LinkedHashMap<>();
		Row root = null;
		for (Row l : allLocs) {
			if (l.id() == rootLocationId) {
				root = l;
			}
			Long pid = l.lng("parent_id");
			if (pid != null) {
				childrenByParent.computeIfAbsent(pid, k -> new ArrayList<>()).add(l);
			}
		}
		List<Row> out = new ArrayList<>();
		Set<Long> seen = new LinkedHashSet<>();
		var queue = new ArrayDeque<Row>();
		if (root != null) {
			queue.add(root);
			seen.add(root.id());
		}
		while (!queue.isEmpty()) {
			Row cur = queue.poll();
			out.add(cur);
			for (Row child : childrenByParent.getOrDefault(cur.id(), List.of())) {
				if (seen.add(child.id())) {
					queue.add(child);
				}
			}
		}
		return out;
	}

	private static String pairKey(long a, long b) {
		return Math.min(a, b) + ":" + Math.max(a, b);
	}

	private static double[] readPt(Object raw) {
		if (raw instanceof List<?> pt && pt.size() == 2 && pt.get(0) instanceof Number x
				&& pt.get(1) instanceof Number y) {
			return new double[] {x.doubleValue(), y.doubleValue()};
		}
		return null;
	}

	private static double[][] readPtList(Object raw) {
		if (!(raw instanceof List<?> list)) {
			return new double[0][2];
		}
		List<double[]> out = new ArrayList<>(list.size());
		for (Object item : list) {
			double[] pt = readPt(item);
			if (pt != null) {
				out.add(pt);
			}
		}
		return out.toArray(double[][]::new);
	}

	private static double[][] expandBox(Object raw, boolean isBlob) {
		if (!(raw instanceof Map<?, ?> m)) {
			return new double[0][2];
		}
		double[] c = readPt(m.get("center"));
		double[] sz = readPt(m.get("size"));
		if (c == null || sz == null) {
			return new double[0][2];
		}
		double rot = m.get("rotate") instanceof Number n ? n.doubleValue() : 0.0;
		return isBlob ? CartoGeometry.expandBlob(c[0], c[1], sz[0], sz[1], rot, 12)
				: CartoGeometry.expandRect(c[0], c[1], sz[0], sz[1], rot);
	}

	private static String str(Map<String, Object> m, String key) {
		Object v = m.get(key);
		return v instanceof String s ? s : null;
	}

	private static List<String> readStrings(String json) {
		if (json == null || json.isBlank()) {
			return List.of();
		}
		List<Object> raw = Json.readList(json);
		var out = new ArrayList<String>(raw.size());
		for (Object o : raw) {
			if (o != null) {
				out.add(String.valueOf(o));
			}
		}
		return out;
	}

	private static List<Map<String, Object>> readMaps(String json) {
		if (json == null || json.isBlank()) {
			return List.of();
		}
		List<Object> raw = Json.readList(json);
		var out = new ArrayList<Map<String, Object>>(raw.size());
		for (Object o : raw) {
			if (o instanceof Map<?, ?> m) {
				var copy = new LinkedHashMap<String, Object>();
				for (var e : m.entrySet()) {
					copy.put(String.valueOf(e.getKey()), e.getValue());
				}
				out.add(copy);
			}
		}
		return out;
	}
}
