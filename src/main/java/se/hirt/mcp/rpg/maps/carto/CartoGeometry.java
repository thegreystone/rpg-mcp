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

import se.hirt.mcp.rpg.maps.carto.CartoSchema.Unit;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Deterministic computational geometry for vector sheets in canonical sheet-relative feet
 * ({@code +X} east, {@code +Y} north, {@code [0, 0]} at sheet origin).
 * <p>
 * Strictly obeys the {@code maps.carto} determinism and D19 locality contracts:
 * <ul>
 * <li>All transcendental math uses {@link StrictMath}.</li>
 * <li>{@link #rough} keys midpoint displacement by direction-canonical integer millifeet endpoints
 * so shared stretches wobble identically regardless of traversal direction and zooming in only adds
 * finer subdivisions without moving coarser vertices.</li>
 * <li>{@link #lattice} anchors cells on a power-of-two zoom ladder in feet with SplitMix64
 * hash-rank thinning, never adapting spacing to sheet-wide stamp counts.</li>
 * </ul>
 */
public final class CartoGeometry {

	public static final double REFERENCE_LONG_SIDE = 1024.0;
	public static final double FRAME_PX = 22.0;
	public static final double ROUGH_MIN_REF_PX = 14.0;

	private CartoGeometry() {
	}

	/** Sheet or window bounds in canonical sheet-relative feet (+X east, +Y north). */
	public record ExtentFt(double west, double east, double south, double north) {
		public double width() {
			return east - west;
		}

		public double height() {
			return north - south;
		}

		public boolean contains(double xFt, double yFt, double eps) {
			return xFt >= west - eps && xFt <= east + eps && yFt >= south - eps && yFt <= north + eps;
		}

		public Map<String, Object> toUnitMap(Unit unit) {
			var m = new LinkedHashMap<String, Object>();
			m.put("west", roundUnit(unit.fromFeet(west)));
			m.put("east", roundUnit(unit.fromFeet(east)));
			m.put("south", roundUnit(unit.fromFeet(south)));
			m.put("north", roundUnit(unit.fromFeet(north)));
			return m;
		}

		public Map<String, Object> toFeetMap() {
			var m = new LinkedHashMap<String, Object>();
			m.put("west", west);
			m.put("east", east);
			m.put("south", south);
			m.put("north", north);
			return m;
		}
	}

	/** Maps canonical sheet feet (+X east, +Y north) to reference canvas pixels (+Y south). */
	public record CanvasTransform(ExtentFt viewFt, double canvasWidth, double canvasHeight, double framePx,
			double innerWidth, double innerHeight, double feetPerRefPx) {

		public static CanvasTransform forView(ExtentFt viewFt) {
			double wFt = Math.max(1e-6, viewFt.width());
			double hFt = Math.max(1e-6, viewFt.height());
			double aspect = wFt / hFt;
			double cw;
			double ch;
			if (aspect >= 1.0) {
				cw = REFERENCE_LONG_SIDE;
				double innerW = cw - 2.0 * FRAME_PX;
				double innerH = Math.max(160.0, Math.min(cw - 2.0 * FRAME_PX, innerW / aspect));
				ch = Math.round(innerH + 2.0 * FRAME_PX);
			} else {
				ch = REFERENCE_LONG_SIDE;
				double innerH = ch - 2.0 * FRAME_PX;
				double innerW = Math.max(160.0, Math.min(ch - 2.0 * FRAME_PX, innerH * aspect));
				cw = Math.round(innerW + 2.0 * FRAME_PX);
			}
			double innerW = cw - 2.0 * FRAME_PX;
			double innerH = ch - 2.0 * FRAME_PX;
			double ftPerPx = Math.max(wFt / innerW, hFt / innerH);
			return new CanvasTransform(viewFt, cw, ch, FRAME_PX, innerW, innerH, ftPerPx);
		}

		public double toScreenX(double xFt) {
			double usedW = viewFt.width() / feetPerRefPx;
			double padX = (innerWidth - usedW) * 0.5;
			return framePx + padX + (xFt - viewFt.west()) / feetPerRefPx;
		}

		public double toScreenY(double yFt) {
			double usedH = viewFt.height() / feetPerRefPx;
			double padY = (innerHeight - usedH) * 0.5;
			return framePx + padY + (viewFt.north() - yFt) / feetPerRefPx;
		}

		public double[][] toScreen(double[][] ptsFt) {
			double[][] out = new double[ptsFt.length][2];
			for (int i = 0; i < ptsFt.length; i++) {
				out[i][0] = toScreenX(ptsFt[i][0]);
				out[i][1] = toScreenY(ptsFt[i][1]);
			}
			return out;
		}

		public double fromScreenX(double sx) {
			double usedW = viewFt.width() / feetPerRefPx;
			double padX = (innerWidth - usedW) * 0.5;
			return viewFt.west() + (sx - framePx - padX) * feetPerRefPx;
		}

		public double fromScreenY(double sy) {
			double usedH = viewFt.height() / feetPerRefPx;
			double padY = (innerHeight - usedH) * 0.5;
			return viewFt.north() - (sy - framePx - padY) * feetPerRefPx;
		}
	}

	/** Result of projecting a point onto a polyline. */
	public record Projection(double distance, double fraction, int segmentIndex, double x, double y) {
	}

	/** One deterministic D19 lattice sample point in canonical sheet feet. */
	public record LatticePoint(double xFt, double yFt, double hashRank, long seed) {
	}

	/** Coast definition for building sea polygons. */
	public record CoastInput(double[][] pathFt, double landHasXFt, double landHasYFt) {
	}

	/** Computed sea outer polygons and island holes in canonical feet. */
	public record SeaGeometry(List<double[][]> seaPolygonsFt, List<double[][]> islandHolesFt) {
		public boolean isSea(double xFt, double yFt) {
			for (double[][] isl : islandHolesFt) {
				if (pointInPolygon(xFt, yFt, isl)) {
					return false;
				}
			}
			for (double[][] sea : seaPolygonsFt) {
				if (pointInPolygon(xFt, yFt, sea)) {
					return true;
				}
			}
			return false;
		}
	}

	/** Rounds clean unit values for readable JSON round-trips (eliminates float epsilon noise). */
	public static double roundUnit(double value) {
		double r = Math.rint(value * 10_000.0) / 10_000.0;
		return r == 0.0 ? 0.0 : r;
	}

	// =========================================================================
	// Centripetal Catmull-Rom spline with sharp corners
	// =========================================================================

	/**
	 * Splines {@code pts} with centripetal Catmull-Rom ({@code alpha = 0.5}), breaking tangents at
	 * {@code corners}, and flattens to a fixed tolerance in feet so check & travel curves are
	 * zoom-invariant.
	 */
	public static double[][] splineFeet(double[][] pts, boolean closed, Set<Integer> corners, double toleranceFt) {
		int n = pts.length;
		if (n < 3) {
			return copyPoints(pts);
		}
		double tol = Math.max(1e-3, toleranceFt);
		List<double[]> out = new ArrayList<>(n * 6 + 1);
		int segs = closed ? n : n - 1;
		for (int i = 0; i < segs; i++) {
			double[] p1 = pts[i];
			double[] p2 = pts[(i + 1) % n];
			double[] p0 = controlBefore(pts, i, closed, corners);
			double[] p3 = controlAfter(pts, i, closed, corners);
			double t0 = 0.0;
			double t1 = t0 + Math.sqrt(Math.max(1e-9, StrictMath.hypot(p1[0] - p0[0], p1[1] - p0[1])));
			double t2 = t1 + Math.sqrt(Math.max(1e-9, StrictMath.hypot(p2[0] - p1[0], p2[1] - p1[1])));
			double t3 = t2 + Math.sqrt(Math.max(1e-9, StrictMath.hypot(p3[0] - p2[0], p3[1] - p2[1])));
			out.add(p1);
			subdivideSpline(p0, p1, p2, p3, t0, t1, t2, t3, t1, t2, p1, p2, tol, 0, out);
		}
		if (!closed) {
			out.add(pts[n - 1]);
		}
		return out.toArray(double[][]::new);
	}

	/** Fixed-step centripetal Catmull-Rom spline for drawing paths. */
	public static double[][] splineFixed(double[][] pts, boolean closed, Set<Integer> corners, int stepsPerSeg) {
		int n = pts.length;
		if (n < 3 || stepsPerSeg <= 1) {
			return copyPoints(pts);
		}
		List<double[]> out = new ArrayList<>(n * stepsPerSeg + 1);
		int segs = closed ? n : n - 1;
		for (int i = 0; i < segs; i++) {
			double[] p1 = pts[i];
			double[] p2 = pts[(i + 1) % n];
			double[] p0 = controlBefore(pts, i, closed, corners);
			double[] p3 = controlAfter(pts, i, closed, corners);
			double t0 = 0.0;
			double t1 = t0 + Math.sqrt(Math.max(1e-9, StrictMath.hypot(p1[0] - p0[0], p1[1] - p0[1])));
			double t2 = t1 + Math.sqrt(Math.max(1e-9, StrictMath.hypot(p2[0] - p1[0], p2[1] - p1[1])));
			double t3 = t2 + Math.sqrt(Math.max(1e-9, StrictMath.hypot(p3[0] - p2[0], p3[1] - p2[1])));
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

	private static void subdivideSpline(
		double[] p0, double[] p1, double[] p2, double[] p3, double t0, double t1, double t2, double t3, double ta,
		double tb, double[] a, double[] b, double tol, int depth, List<double[]> out) {
		double tm = 0.5 * (ta + tb);
		double[] mid = evalCentripetal(p0, p1, p2, p3, t0, t1, t2, t3, tm);
		double dev = pointToSegmentDist(mid[0], mid[1], a[0], a[1], b[0], b[1]);
		if (depth >= 6 || dev <= tol) {
			if (depth > 0 && dev > tol * 0.25) {
				out.add(mid);
			}
			return;
		}
		subdivideSpline(p0, p1, p2, p3, t0, t1, t2, t3, ta, tm, a, mid, tol, depth + 1, out);
		out.add(mid);
		subdivideSpline(p0, p1, p2, p3, t0, t1, t2, t3, tm, tb, mid, b, tol, depth + 1, out);
	}

	private static double[] controlBefore(double[][] pts, int i, boolean closed, Set<Integer> corners) {
		int n = pts.length;
		double[] p1 = pts[i];
		double[] p2 = pts[(i + 1) % n];
		if ((corners != null && corners.contains(i)) || (!closed && i == 0)) {
			return new double[] {2.0 * p1[0] - p2[0], 2.0 * p1[1] - p2[1]};
		}
		return pts[(i - 1 + n) % n];
	}

	private static double[] controlAfter(double[][] pts, int i, boolean closed, Set<Integer> corners) {
		int n = pts.length;
		int next = (i + 1) % n;
		double[] p1 = pts[i];
		double[] p2 = pts[next];
		if ((corners != null && corners.contains(next)) || (!closed && next == n - 1)) {
			return new double[] {2.0 * p2[0] - p1[0], 2.0 * p2[1] - p1[1]};
		}
		return pts[(i + 2) % n];
	}

	private static double[] evalCentripetal(
		double[] p0, double[] p1, double[] p2, double[] p3, double t0, double t1, double t2, double t3, double t) {
		double[] a1 = lerp(p0, p1, (t - t0) / Math.max(1e-9, t1 - t0));
		double[] a2 = lerp(p1, p2, (t - t1) / Math.max(1e-9, t2 - t1));
		double[] a3 = lerp(p2, p3, (t - t2) / Math.max(1e-9, t3 - t2));
		double[] b1 = lerp(a1, a2, (t - t0) / Math.max(1e-9, t2 - t0));
		double[] b2 = lerp(a2, a3, (t - t1) / Math.max(1e-9, t3 - t1));
		return lerp(b1, b2, (t - t1) / Math.max(1e-9, t2 - t1));
	}

	private static double[] lerp(double[] a, double[] b, double u) {
		return new double[] {a[0] + (b[0] - a[0]) * u, a[1] + (b[1] - a[1]) * u};
	}

	// =========================================================================
	// D19 Direction-Canonical Hierarchical Roughening (integer millifeet)
	// =========================================================================

	/**
	 * Applies hierarchical midpoint displacement in canonical feet.
	 * <p>
	 * Every displaced midpoint is hashed from {@code (level, minPtMillifeet, maxPtMillifeet)} with
	 * the normal oriented canonically from {@code minPt} to {@code maxPt}. Reversing the input
	 * polyline yields the exact same vertices in reverse order, shared stretches wobble
	 * identically, control points never move, and subdividing deeper for a zoomed window preserves
	 * all coarser vertices.
	 */
	public static double[][] rough(double[][] ptsFt, boolean closed, double amp, double minSegLenFt) {
		if (ptsFt.length < 2 || amp <= 0.0 || minSegLenFt <= 0.0) {
			return copyPoints(ptsFt);
		}
		double[][] cur = ptsFt;
		for (int lv = 0; lv < 7; lv++) {
			boolean anySplit = false;
			int count = closed ? cur.length : cur.length - 1;
			List<double[]> out = new ArrayList<>(cur.length * 2);
			for (int i = 0; i < count; i++) {
				double[] a = cur[i];
				double[] b = cur[(i + 1) % cur.length];
				out.add(a);
				double dx = b[0] - a[0];
				double dy = b[1] - a[1];
				double d = StrictMath.hypot(dx, dy);
				if (d > minSegLenFt) {
					anySplit = true;
					out.add(canonicalMidpoint(a, b, lv, amp));
				}
			}
			if (!closed) {
				out.add(cur[cur.length - 1]);
			}
			cur = out.toArray(double[][]::new);
			if (!anySplit) {
				break;
			}
		}
		return cur;
	}

	private static double[] canonicalMidpoint(double[] a, double[] b, int level, double amp) {
		long ax = Math.round(a[0] * 1000.0);
		long ay = Math.round(a[1] * 1000.0);
		long bx = Math.round(b[0] * 1000.0);
		long by = Math.round(b[1] * 1000.0);
		boolean flipped = (bx < ax) || (bx == ax && by < ay);
		double[] p0 = flipped ? b : a;
		double[] p1 = flipped ? a : b;
		long k0 = flipped ? bx : ax;
		long k1 = flipped ? by : ay;
		long k2 = flipped ? ax : bx;
		long k3 = flipped ? ay : by;

		double dx = p1[0] - p0[0];
		double dy = p1[1] - p0[1];
		double d = StrictMath.hypot(dx, dy);
		long hOff = CartoMath.hashLongs(0x524F5547484F4646L, level, k0, k1, k2, k3);
		long hT = CartoMath.hashLongs(0x524F554748504152L, level, k0, k1, k2, k3);
		double off = (CartoMath.unitDouble(hOff) * 2.0 - 1.0) * amp * d;
		double t = 0.42 + 0.16 * CartoMath.unitDouble(hT);
		double nx = -dy / d;
		double ny = dx / d;
		return new double[] {p0[0] + dx * t + nx * off, p0[1] + dy * t + ny * off};
	}

	/**
	 * Conservative upper bound on perpendicular deviation introduced by {@link #rough} for
	 * zoom-invariant {@code PLACE_IN_WATER} checks.
	 */
	public static double maxRoughenBoundFt(double[][] ptsFt, boolean closed, double amp) {
		if (ptsFt.length < 2 || amp <= 0.0) {
			return 0.0;
		}
		double maxSeg = 0.0;
		int count = closed ? ptsFt.length : ptsFt.length - 1;
		for (int i = 0; i < count; i++) {
			double[] a = ptsFt[i];
			double[] b = ptsFt[(i + 1) % ptsFt.length];
			maxSeg = Math.max(maxSeg, StrictMath.hypot(b[0] - a[0], b[1] - a[1]));
		}
		// Geometric series sum across levels (amp * L * (1 + 0.6 + 0.36 + ...)) capped tightly
		return maxSeg * amp * 1.65;
	}

	// =========================================================================
	// D19 Sheet-Anchored Zoom-Ladder Lattice (feet, hash-rank thinning)
	// =========================================================================

	/**
	 * Generates deterministic stamp positions inside {@code polyFt} anchored to {@code [0, 0]} in
	 * canonical feet. Cell size is a power of two in feet chosen solely from
	 * {@code feetPerRefPx * baseSpacingRefPx}, with density normalized via hash-rank thinning
	 * ({@code keepFraction in [0.25, 1.0]}). Never depends on sheet-wide stamp counts.
	 */
	public static List<LatticePoint> lattice(
		double[][] polyFt, double feetPerRefPx, double baseSpacingRefPx, long generatorId, double jitter) {
		if (polyFt.length < 3 || feetPerRefPx <= 0.0 || baseSpacingRefPx <= 0.0) {
			return List.of();
		}
		double targetFt = feetPerRefPx * baseSpacingRefPx;
		int ladderLevel = (int) Math.floor(StrictMath.log(targetFt) / StrictMath.log(2.0));
		double cellFt = StrictMath.pow(2.0, ladderLevel);
		double ratio = cellFt / targetFt;
		double keepFraction = Math.min(1.0, Math.max(0.25, ratio * ratio));
		double rowH = cellFt * 0.8660254037844386; // staggered hex-like rows

		double[] bb = boundingBox(polyFt);
		long ix0 = (long) Math.floor(bb[0] / cellFt) - 1L;
		long ix1 = (long) Math.ceil(bb[2] / cellFt) + 1L;
		long iy0 = (long) Math.floor(bb[1] / rowH) - 1L;
		long iy1 = (long) Math.ceil(bb[3] / rowH) + 1L;

		// Guard against degenerate extreme extents causing runaway iteration
		if ((ix1 - ix0) * (iy1 - iy0) > 250_000L) {
			return List.of();
		}

		List<LatticePoint> out = new ArrayList<>();
		for (long iy = iy0; iy <= iy1; iy++) {
			double stagger = (iy & 1L) != 0L ? 0.5 : 0.0;
			for (long ix = ix0; ix <= ix1; ix++) {
				long hRank = CartoMath.hashLongs(generatorId, ladderLevel, ix, iy, 1L);
				double rank = CartoMath.unitDouble(hRank);
				if (rank >= keepFraction) {
					continue;
				}
				double jx = (CartoMath.unitDouble(CartoMath.hashLongs(generatorId, ladderLevel, ix, iy, 2L)) - 0.5)
						* 2.0 * jitter;
				double jy = (CartoMath.unitDouble(CartoMath.hashLongs(generatorId, ladderLevel, ix, iy, 3L)) - 0.5)
						* 2.0 * jitter;
				double xFt = (ix + stagger + jx) * cellFt;
				double yFt = (iy + jy) * rowH;
				if (pointInPolygon(xFt, yFt, polyFt)) {
					long seed = CartoMath.hashLongs(generatorId, ladderLevel, ix, iy, 4L);
					out.add(new LatticePoint(xFt, yFt, rank, seed));
				}
			}
		}
		return out;
	}

	// =========================================================================
	// Shapes, Coastline Extension, Snapping & Sea Polygons
	// =========================================================================

	/** Expands a blob ({@code center, size, rotate}) to an organic control ring in feet. */
	public static double[][] expandBlob(
		double cxFt, double cyFt, double widthFt, double heightFt, double rotateCwDeg, int vertices) {
		int n = Math.max(6, vertices);
		double rx = Math.max(1e-3, widthFt * 0.5);
		double ry = Math.max(1e-3, heightFt * 0.5);
		double rad = CartoMath.degToRad(rotateCwDeg);
		double c = StrictMath.cos(rad);
		double s = StrictMath.sin(rad);
		double[][] pts = new double[n][2];
		for (int i = 0; i < n; i++) {
			// Clockwise starting at north (0, +ry)
			double a = (2.0 * StrictMath.PI * i) / n;
			double lx = rx * StrictMath.sin(a);
			double ly = ry * StrictMath.cos(a);
			pts[i][0] = cxFt + lx * c + ly * s;
			pts[i][1] = cyFt - lx * s + ly * c;
		}
		return pts;
	}

	/** Expands a rectangle ({@code center, size, rotate}) to a 4-vertex clockwise ring in feet. */
	public static double[][] expandRect(double cxFt, double cyFt, double widthFt, double heightFt, double rotateCwDeg) {
		double hw = Math.max(1e-3, widthFt * 0.5);
		double hh = Math.max(1e-3, heightFt * 0.5);
		double rad = CartoMath.degToRad(rotateCwDeg);
		double c = StrictMath.cos(rad);
		double s = StrictMath.sin(rad);
		double[][] local = {{-hw, hh}, {hw, hh}, {hw, -hh}, {-hw, -hh}};
		double[][] out = new double[4][2];
		for (int i = 0; i < 4; i++) {
			double lx = local[i][0];
			double ly = local[i][1];
			out[i][0] = cxFt + lx * c + ly * s;
			out[i][1] = cyFt - lx * s + ly * c;
		}
		return out;
	}

	/**
	 * Snaps place points (e.g., {@code on} or {@code coastal}) into a polyline before roughening so
	 * the line passes directly through each snapped place with zero wobble at that control point.
	 */
	public static double[][] snapPointsToPolyline(
		double[][] ptsFt, boolean closed, List<double[]> snapPtsFt, double maxDistFt) {
		if (ptsFt.length < 2 || snapPtsFt == null || snapPtsFt.isEmpty()) {
			return copyPoints(ptsFt);
		}
		List<double[]> cur = new ArrayList<>();
		for (double[] p : ptsFt) {
			cur.add(new double[] {p[0], p[1]});
		}
		for (double[] sp : snapPtsFt) {
			double[][] arr = cur.toArray(double[][]::new);
			Projection proj = projectOntoPolyline(sp[0], sp[1], arr, closed);
			if (proj.distance() > maxDistFt) {
				continue;
			}
			// If already near an existing vertex, snap that vertex cleanly; otherwise insert
			int nearestIdx = -1;
			double bestVert = maxDistFt * 0.15;
			for (int i = 0; i < cur.size(); i++) {
				double d = StrictMath.hypot(cur.get(i)[0] - sp[0], cur.get(i)[1] - sp[1]);
				if (d < bestVert) {
					bestVert = d;
					nearestIdx = i;
				}
			}
			if (nearestIdx >= 0) {
				cur.set(nearestIdx, new double[] {sp[0], sp[1]});
			} else {
				cur.add(Math.min(cur.size(), proj.segmentIndex() + 1), new double[] {sp[0], sp[1]});
			}
		}
		return cur.toArray(double[][]::new);
	}

	/**
	 * Extends the start and end of an open coastline to the nearest edge of {@code extent}.
	 */
	public static double[][] extendCoastToEdges(double[][] ptsFt, ExtentFt extent) {
		if (ptsFt.length < 2) {
			return copyPoints(ptsFt);
		}
		double[] first = ptsFt[0];
		double[] last = ptsFt[ptsFt.length - 1];
		double[] eFirst = projectToEdge(first[0], first[1], extent);
		double[] eLast = projectToEdge(last[0], last[1], extent);
		List<double[]> out = new ArrayList<>(ptsFt.length + 2);
		if (StrictMath.hypot(eFirst[0] - first[0], eFirst[1] - first[1]) > 1e-3) {
			out.add(eFirst);
		}
		for (double[] p : ptsFt) {
			out.add(new double[] {p[0], p[1]});
		}
		if (StrictMath.hypot(eLast[0] - last[0], eLast[1] - last[1]) > 1e-3) {
			out.add(eLast);
		}
		return out.toArray(double[][]::new);
	}

	/** Distance from a point to the nearest edge of {@code extent}. */
	public static double distanceToEdge(double xFt, double yFt, ExtentFt extent) {
		double dW = Math.abs(xFt - extent.west());
		double dE = Math.abs(extent.east() - xFt);
		double dS = Math.abs(yFt - extent.south());
		double dN = Math.abs(extent.north() - yFt);
		return Math.min(Math.min(dW, dE), Math.min(dS, dN));
	}

	private static double[] projectToEdge(double xFt, double yFt, ExtentFt extent) {
		double cx = Math.max(extent.west(), Math.min(extent.east(), xFt));
		double cy = Math.max(extent.south(), Math.min(extent.north(), yFt));
		double dW = Math.abs(cx - extent.west());
		double dE = Math.abs(extent.east() - cx);
		double dS = Math.abs(cy - extent.south());
		double dN = Math.abs(extent.north() - cy);
		double m = Math.min(Math.min(dW, dE), Math.min(dS, dN));
		if (m == dW) {
			return new double[] {extent.west(), cy};
		}
		if (m == dE) {
			return new double[] {extent.east(), cy};
		}
		if (m == dN) {
			return new double[] {cx, extent.north()};
		}
		return new double[] {cx, extent.south()};
	}

	/**
	 * Builds closed sea outer polygons from open edge-to-edge coasts and {@code land_has} reference
	 * points, paired with island polygons as holes (D9).
	 * <p>
	 * When two or more coastlines partition the sheet (such as opposing shores across a strait or
	 * multiple bays around a peninsula), extracts the planar chord-partition faces of the sheet
	 * rectangle and marks only faces on the non-{@code land_has} side of their bounding coastlines
	 * as sea, preventing opposing shores' sea half-planes from unioning over the whole sheet.
	 */
	public static SeaGeometry buildSeaPolygons(ExtentFt extent, List<CoastInput> coasts, List<double[][]> islandsFt) {
		List<double[][]> safeIslands = islandsFt == null ? List.of() : List.copyOf(islandsFt);
		if (coasts == null || coasts.isEmpty()) {
			return new SeaGeometry(List.of(), safeIslands);
		}
		record PreparedCoast(CoastInput input, double[][] ext, boolean cwIsSea, double[][] seaHalf, double[][] landHalf,
				double pStart, double pEnd) {
		}
		List<PreparedCoast> valid = new ArrayList<>(coasts.size());
		for (CoastInput ci : coasts) {
			if (ci == null || ci.pathFt() == null) {
				continue;
			}
			double[][] ext = extendCoastToEdges(ci.pathFt(), extent);
			if (ext.length < 2) {
				continue;
			}
			double[][] polyCw = closeWithExtentArc(ext, extent, true);
			double[][] polyCcw = closeWithExtentArc(ext, extent, false);
			boolean landInCw = pointInPolygon(ci.landHasXFt(), ci.landHasYFt(), polyCw);
			boolean landInCcw = pointInPolygon(ci.landHasXFt(), ci.landHasYFt(), polyCcw);
			boolean cwIsSea;
			if (landInCw && !landInCcw) {
				cwIsSea = false;
			} else if (landInCcw && !landInCw) {
				cwIsSea = true;
			} else {
				double dCw = distToCentroid(ci.landHasXFt(), ci.landHasYFt(), polyCw);
				double dCcw = distToCentroid(ci.landHasXFt(), ci.landHasYFt(), polyCcw);
				cwIsSea = dCw >= dCcw;
			}
			double pStart = perimeterParam(ext[0][0], ext[0][1], extent);
			double pEnd = perimeterParam(ext[ext.length - 1][0], ext[ext.length - 1][1], extent);
			valid.add(new PreparedCoast(ci, ext, cwIsSea, cwIsSea ? polyCw : polyCcw, cwIsSea ? polyCcw : polyCw,
					pStart, pEnd));
		}
		if (valid.isEmpty()) {
			return new SeaGeometry(List.of(), safeIslands);
		}
		if (valid.size() == 1) {
			return new SeaGeometry(List.<double[][]> of(valid.get(0).seaHalf()), safeIslands);
		}

		int k = valid.size();
		double w = extent.width();
		double h = extent.height();
		double perim = 2.0 * (w + h);
		double[] nodeParam = new double[2 * k];
		double[][] nodePt = new double[2 * k][2];
		Integer[] order = new Integer[2 * k];
		for (int i = 0; i < k; i++) {
			PreparedCoast pc = valid.get(i);
			nodeParam[2 * i] = pc.pStart();
			nodePt[2 * i] = pc.ext()[0];
			nodeParam[2 * i + 1] = pc.pEnd();
			nodePt[2 * i + 1] = pc.ext()[pc.ext().length - 1];
			order[2 * i] = 2 * i;
			order[2 * i + 1] = 2 * i + 1;
		}
		java.util.Arrays.sort(order,
				Comparator.comparingDouble((Integer id) -> nodeParam[id]).thenComparingInt(id -> id));
		int[] pos = new int[2 * k];
		for (int idx = 0; idx < 2 * k; idx++) {
			pos[order[idx]] = idx;
		}

		// Verify chords are non-crossing on both the perimeter and interior
		boolean crossing = false;
		for (int i = 0; i < k && !crossing; i++) {
			if (Math.abs(valid.get(i).pStart() - valid.get(i).pEnd()) <= 1e-6) {
				crossing = true;
				break;
			}
			int a0 = Math.min(pos[2 * i], pos[2 * i + 1]);
			int a1 = Math.max(pos[2 * i], pos[2 * i + 1]);
			for (int j = i + 1; j < k; j++) {
				int b0 = Math.min(pos[2 * j], pos[2 * j + 1]);
				int b1 = Math.max(pos[2 * j], pos[2 * j + 1]);
				if ((a0 < b0 && b0 < a1 && a1 < b1) || (b0 < a0 && a0 < b1 && b1 < a1)
						|| !polylineIntersections(valid.get(i).ext(), valid.get(j).ext(), false).isEmpty()) {
					crossing = true;
					break;
				}
			}
		}

		if (!crossing) {
			double[][] corners = {{extent.west(), extent.north()}, {extent.east(), extent.north()},
					{extent.east(), extent.south()}, {extent.west(), extent.south()}};
			double[] cornerParams = {0.0, w, w + h, 2.0 * w + h};
			int[] faceOfHalfEdge = new int[2 * k];
			java.util.Arrays.fill(faceOfHalfEdge, -1);
			List<double[][]> faces = new ArrayList<>(k + 1);

			for (int startH = 0; startH < 2 * k; startH++) {
				if (faceOfHalfEdge[startH] >= 0) {
					continue;
				}
				int faceId = faces.size();
				List<double[]> poly = new ArrayList<>();
				int curH = startH;
				int guard = 0;
				do {
					faceOfHalfEdge[curH] = faceId;
					int chordIdx = curH / 2;
					boolean forward = (curH % 2) == 0;
					double[][] cPts = valid.get(chordIdx).ext();
					if (forward) {
						for (double[] pt : cPts) {
							appendDistinctPt(poly, pt);
						}
					} else {
						for (int p = cPts.length - 1; p >= 0; p--) {
							appendDistinctPt(poly, cPts[p]);
						}
					}
					int arriveNode = curH ^ 1;
					int departNode = order[(pos[arriveNode] + 1) % (2 * k)];
					double pArr = nodeParam[arriveNode];
					double pDep = nodeParam[departNode];
					double span = mod(pDep - pArr, perim);
					if (span <= 1e-6 && arriveNode != departNode && pos[departNode] < pos[arriveNode]) {
						span = perim;
					}
					List<double[]> passed = new ArrayList<>(4);
					for (int c = 0; c < 4; c++) {
						double delta = mod(cornerParams[c] - pArr, perim);
						if (delta > 1e-6 && delta < span - 1e-6) {
							passed.add(new double[] {delta, corners[c][0], corners[c][1]});
						}
					}
					passed.sort(Comparator.comparingDouble(a -> a[0]));
					for (double[] cp : passed) {
						appendDistinctPt(poly, new double[] {cp[1], cp[2]});
					}
					if (departNode != startH) {
						appendDistinctPt(poly, nodePt[departNode]);
					}
					curH = departNode;
				} while (curH != startH && ++guard <= 4 * k);

				if (poly.size() >= 2 && StrictMath.hypot(poly.get(0)[0] - poly.get(poly.size() - 1)[0],
						poly.get(0)[1] - poly.get(poly.size() - 1)[1]) <= 1e-3) {
					poly.remove(poly.size() - 1);
				}
				faces.add(poly.toArray(double[][]::new));
			}

			int[] seaVotes = new int[faces.size()];
			int[] landVotes = new int[faces.size()];
			for (int i = 0; i < k; i++) {
				int fCw = faceOfHalfEdge[2 * i];
				int fCcw = faceOfHalfEdge[2 * i + 1];
				if (fCw >= 0 && fCcw >= 0) {
					if (valid.get(i).cwIsSea()) {
						seaVotes[fCw]++;
						landVotes[fCcw]++;
					} else {
						landVotes[fCw]++;
						seaVotes[fCcw]++;
					}
				}
			}
			List<double[][]> seaPolys = new ArrayList<>();
			for (int f = 0; f < faces.size(); f++) {
				double[][] face = faces.get(f);
				if (face.length < 3) {
					continue;
				}
				boolean hasExplicitLand = false;
				for (PreparedCoast pc : valid) {
					if (pointInPolygon(pc.input().landHasXFt(), pc.input().landHasYFt(), face)) {
						hasExplicitLand = true;
						break;
					}
				}
				if (!hasExplicitLand && seaVotes[f] > landVotes[f]) {
					seaPolys.add(face);
				}
			}
			return new SeaGeometry(seaPolys, safeIslands);
		}

		// Fallback for degenerate intersecting coastlines: exclude any sea half-plane that swallows another coast's land_has
		List<double[][]> seaPolys = new ArrayList<>();
		for (int i = 0; i < k; i++) {
			double[][] cand = valid.get(i).seaHalf();
			boolean swallowsOtherLand = false;
			for (int j = 0; j < k; j++) {
				if (i != j
						&& pointInPolygon(valid.get(j).input().landHasXFt(), valid.get(j).input().landHasYFt(), cand)) {
					swallowsOtherLand = true;
					break;
				}
			}
			if (!swallowsOtherLand) {
				seaPolys.add(cand);
			}
		}
		return new SeaGeometry(seaPolys, safeIslands);
	}

	private static void appendDistinctPt(List<double[]> poly, double[] pt) {
		if (!poly.isEmpty()) {
			double[] last = poly.get(poly.size() - 1);
			if (StrictMath.hypot(last[0] - pt[0], last[1] - pt[1]) <= 1e-3) {
				return;
			}
		}
		poly.add(new double[] {pt[0], pt[1]});
	}

	private static double[][] closeWithExtentArc(double[][] coast, ExtentFt ext, boolean clockwise) {
		double pStart = perimeterParam(coast[0][0], coast[0][1], ext);
		double pEnd = perimeterParam(coast[coast.length - 1][0], coast[coast.length - 1][1], ext);
		double w = ext.width();
		double h = ext.height();
		double perim = 2.0 * (w + h);
		double[][] corners = {{ext.west(), ext.north()}, {ext.east(), ext.north()}, {ext.east(), ext.south()},
				{ext.west(), ext.south()}};
		double[] cornerParams = {0.0, w, w + h, 2.0 * w + h};

		List<double[]> poly = new ArrayList<>(coast.length + 5);
		for (double[] pt : coast) {
			poly.add(pt);
		}

		// Walk perimeter from pEnd to pStart in chosen direction, adding passed corners in order
		List<double[]> passed = new ArrayList<>();
		for (int i = 0; i < 4; i++) {
			double cp = cornerParams[i];
			if (clockwise) {
				double delta = mod(cp - pEnd, perim);
				double span = mod(pStart - pEnd, perim);
				if (delta > 1e-6 && delta < span - 1e-6) {
					passed.add(new double[] {delta, corners[i][0], corners[i][1]});
				}
			} else {
				double delta = mod(pEnd - cp, perim);
				double span = mod(pEnd - pStart, perim);
				if (delta > 1e-6 && delta < span - 1e-6) {
					passed.add(new double[] {delta, corners[i][0], corners[i][1]});
				}
			}
		}
		passed.sort(Comparator.comparingDouble(a -> a[0]));
		for (double[] c : passed) {
			poly.add(new double[] {c[1], c[2]});
		}
		return poly.toArray(double[][]::new);
	}

	/** Clockwise perimeter parameter starting at NW corner (west, north) in [0, 2*(w+h)). */
	private static double perimeterParam(double x, double y, ExtentFt ext) {
		double w = ext.width();
		double h = ext.height();
		double eps = Math.max(1e-3, Math.max(w, h) * 1e-5);
		if (Math.abs(y - ext.north()) <= eps) {
			return Math.max(0.0, Math.min(w, x - ext.west()));
		}
		if (Math.abs(x - ext.east()) <= eps) {
			return w + Math.max(0.0, Math.min(h, ext.north() - y));
		}
		if (Math.abs(y - ext.south()) <= eps) {
			return w + h + Math.max(0.0, Math.min(w, ext.east() - x));
		}
		return 2.0 * w + h + Math.max(0.0, Math.min(h, y - ext.south()));
	}

	private static double mod(double v, double m) {
		double r = v % m;
		return r < 0.0 ? r + m : r;
	}

	private static double distToCentroid(double x, double y, double[][] poly) {
		double cx = 0;
		double cy = 0;
		for (double[] p : poly) {
			cx += p[0];
			cy += p[1];
		}
		cx /= poly.length;
		cy /= poly.length;
		return StrictMath.hypot(x - cx, y - cy);
	}

	/**
	 * Offsets a polyline or closed ring by {@code dist} along its unit normal, oriented
	 * automatically toward the sea side (probed against {@code sea}).
	 */
	public static double[][] offsetTowardSea(double[][] ptsFt, double distFt, boolean closed, SeaGeometry sea) {
		double[][] plus = offsetPolyline(ptsFt, distFt, closed);
		double[][] minus = offsetPolyline(ptsFt, -distFt, closed);
		if (sea == null) {
			return plus;
		}
		int plusHits = 0;
		int minusHits = 0;
		int step = Math.max(1, ptsFt.length / 16);
		for (int i = 0; i < ptsFt.length; i += step) {
			if (sea.isSea(plus[i][0], plus[i][1])) {
				plusHits++;
			}
			if (sea.isSea(minus[i][0], minus[i][1])) {
				minusHits++;
			}
		}
		return plusHits >= minusHits ? plus : minus;
	}

	/**
	 * Offsets a closed polygon inward by {@code distFt} along its unit normal (probed against
	 * {@link #pointInPolygon}). Used for inward concentric lake waterlines.
	 */
	public static double[][] offsetTowardInterior(double[][] polyFt, double distFt) {
		double[][] plus = offsetPolyline(polyFt, distFt, true);
		double[][] minus = offsetPolyline(polyFt, -distFt, true);
		int plusHits = 0;
		int minusHits = 0;
		int step = Math.max(1, polyFt.length / 16);
		for (int i = 0; i < polyFt.length; i += step) {
			if (pointInPolygon(plus[i][0], plus[i][1], polyFt)) {
				plusHits++;
			}
			if (pointInPolygon(minus[i][0], minus[i][1], polyFt)) {
				minusHits++;
			}
		}
		return plusHits >= minusHits ? plus : minus;
	}

	/** Returns the arithmetic centroid {@code [x, y]} of a polygon ring. */
	public static double[] polygonCentroid(double[][] poly) {
		if (poly == null || poly.length == 0) {
			return new double[] {0.0, 0.0};
		}
		double sx = 0.0;
		double sy = 0.0;
		for (double[] p : poly) {
			sx += p[0];
			sy += p[1];
		}
		return new double[] {sx / poly.length, sy / poly.length};
	}

	public static double[][] offsetPolyline(double[][] pts, double dist, boolean closed) {
		int n = pts.length;
		double[][] out = new double[n][2];
		for (int i = 0; i < n; i++) {
			double[] prev = closed ? pts[(i - 1 + n) % n] : pts[Math.max(0, i - 1)];
			double[] next = closed ? pts[(i + 1) % n] : pts[Math.min(n - 1, i + 1)];
			double dx = next[0] - prev[0];
			double dy = next[1] - prev[1];
			double len = StrictMath.hypot(dx, dy);
			if (len < 1e-9) {
				out[i][0] = pts[i][0];
				out[i][1] = pts[i][1];
			} else {
				out[i][0] = pts[i][0] - (dy / len) * dist;
				out[i][1] = pts[i][1] + (dx / len) * dist;
			}
		}
		return out;
	}

	// =========================================================================
	// Geometry Predicates (Checks, Travel & Label Placement)
	// =========================================================================

	public static boolean pointInPolygon(double x, double y, double[][] poly) {
		if (poly == null || poly.length < 3) {
			return false;
		}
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

	public static double distanceToPolyline(double x, double y, double[][] pts, boolean closed) {
		return projectOntoPolyline(x, y, pts, closed).distance();
	}

	public static Projection projectOntoPolyline(double px, double py, double[][] pts, boolean closed) {
		if (pts == null || pts.length == 0) {
			return new Projection(Double.POSITIVE_INFINITY, 0.0, 0, px, py);
		}
		if (pts.length == 1) {
			return new Projection(StrictMath.hypot(px - pts[0][0], py - pts[0][1]), 0.0, 0, pts[0][0], pts[0][1]);
		}
		double totalLen = polylineLength(pts, closed);
		double bestDist = Double.POSITIVE_INFINITY;
		double bestAlong = 0.0;
		int bestSeg = 0;
		double bestX = pts[0][0];
		double bestY = pts[0][1];
		double accum = 0.0;
		int count = closed ? pts.length : pts.length - 1;
		for (int i = 0; i < count; i++) {
			double[] a = pts[i];
			double[] b = pts[(i + 1) % pts.length];
			double vx = b[0] - a[0];
			double vy = b[1] - a[1];
			double l2 = vx * vx + vy * vy;
			double segLen = Math.sqrt(l2);
			double u = l2 < 1e-12 ? 0.0 : Math.max(0.0, Math.min(1.0, ((px - a[0]) * vx + (py - a[1]) * vy) / l2));
			double qx = a[0] + u * vx;
			double qy = a[1] + u * vy;
			double d = StrictMath.hypot(px - qx, py - qy);
			if (d < bestDist) {
				bestDist = d;
				bestAlong = accum + u * segLen;
				bestSeg = i;
				bestX = qx;
				bestY = qy;
			}
			accum += segLen;
		}
		double frac = totalLen > 1e-9 ? bestAlong / totalLen : 0.0;
		return new Projection(bestDist, Math.max(0.0, Math.min(1.0, frac)), bestSeg, bestX, bestY);
	}

	public static double polylineLength(double[][] pts, boolean closed) {
		if (pts == null || pts.length < 2) {
			return 0.0;
		}
		double sum = 0.0;
		int count = closed ? pts.length : pts.length - 1;
		for (int i = 0; i < count; i++) {
			double[] a = pts[i];
			double[] b = pts[(i + 1) % pts.length];
			sum += StrictMath.hypot(b[0] - a[0], b[1] - a[1]);
		}
		return sum;
	}

	public static double[] pointAtFraction(double[][] pts, double fraction) {
		if (pts.length == 0) {
			return new double[] {0.0, 0.0};
		}
		if (pts.length == 1 || fraction <= 0.0) {
			return new double[] {pts[0][0], pts[0][1]};
		}
		if (fraction >= 1.0) {
			return new double[] {pts[pts.length - 1][0], pts[pts.length - 1][1]};
		}
		double target = polylineLength(pts, false) * fraction;
		double accum = 0.0;
		for (int i = 0; i < pts.length - 1; i++) {
			double seg = StrictMath.hypot(pts[i + 1][0] - pts[i][0], pts[i + 1][1] - pts[i][1]);
			if (accum + seg >= target && seg > 1e-9) {
				double u = (target - accum) / seg;
				return new double[] {pts[i][0] + (pts[i + 1][0] - pts[i][0]) * u,
						pts[i][1] + (pts[i + 1][1] - pts[i][1]) * u};
			}
			accum += seg;
		}
		return new double[] {pts[pts.length - 1][0], pts[pts.length - 1][1]};
	}

	/** Slices an open polyline between normalized fractions {@code f0} and {@code f1}. */
	public static double[][] slicePolyline(double[][] pts, double f0, double f1) {
		if (pts.length < 2) {
			return copyPoints(pts);
		}
		double a = Math.max(0.0, Math.min(1.0, Math.min(f0, f1)));
		double b = Math.max(0.0, Math.min(1.0, Math.max(f0, f1)));
		double total = polylineLength(pts, false);
		if (total < 1e-9) {
			return new double[][] {{pts[0][0], pts[0][1]}, {pts[pts.length - 1][0], pts[pts.length - 1][1]}};
		}
		double d0 = a * total;
		double d1 = b * total;
		List<double[]> out = new ArrayList<>();
		out.add(pointAtFraction(pts, a));
		double accum = 0.0;
		for (int i = 0; i < pts.length - 1; i++) {
			double seg = StrictMath.hypot(pts[i + 1][0] - pts[i][0], pts[i + 1][1] - pts[i][1]);
			double next = accum + seg;
			if (next > d0 + 1e-6 && next < d1 - 1e-6) {
				out.add(new double[] {pts[i + 1][0], pts[i + 1][1]});
			}
			accum = next;
		}
		out.add(pointAtFraction(pts, b));
		double[][] result = out.toArray(double[][]::new);
		if (f0 > f1) {
			reverseInPlace(result);
		}
		return result;
	}

	public static double[] segmentIntersection(
		double ax, double ay, double bx, double by, double cx, double cy, double dx, double dy) {
		double rX = bx - ax;
		double rY = by - ay;
		double sX = dx - cx;
		double sY = dy - cy;
		double denom = rX * sY - rY * sX;
		if (Math.abs(denom) < 1e-12) {
			return null;
		}
		double qpx = cx - ax;
		double qpy = cy - ay;
		double t = (qpx * sY - qpy * sX) / denom;
		double u = (qpx * rY - qpy * rX) / denom;
		if (t >= 0.0 && t <= 1.0 && u >= 0.0 && u <= 1.0) {
			return new double[] {ax + t * rX, ay + t * rY};
		}
		return null;
	}

	public static List<double[]> polylineIntersections(double[][] a, double[][] b, boolean bClosed) {
		List<double[]> hits = new ArrayList<>();
		if (a.length < 2 || b.length < 2) {
			return hits;
		}
		int bCount = bClosed ? b.length : b.length - 1;
		for (int i = 0; i < a.length - 1; i++) {
			for (int j = 0; j < bCount; j++) {
				double[] p = segmentIntersection(a[i][0], a[i][1], a[i + 1][0], a[i + 1][1], b[j][0], b[j][1],
						b[(j + 1) % b.length][0], b[(j + 1) % b.length][1]);
				if (p != null) {
					hits.add(p);
				}
			}
		}
		return hits;
	}

	/**
	 * Ray-casting check for {@code side_of}: returns true if any ray cast from {@code (ox, oy)} in
	 * the compass octant {@code direction} (within ±45°) meets {@code targetPts}.
	 */
	public static boolean rayMeetsGeometry(
		double ox, double oy, String direction, double[][] targetPts, boolean closed) {
		double centerAzDeg = directionToAzimuthDeg(direction);
		if (Double.isNaN(centerAzDeg) || targetPts == null || targetPts.length == 0) {
			return false;
		}
		if (targetPts.length == 1) {
			return octantDistance(octantBearing(ox, oy, targetPts[0][0], targetPts[0][1]),
					normalizeOctant(direction)) <= 1;
		}
		int count = closed ? targetPts.length : targetPts.length - 1;
		double rayLen = 1.0e9;
		for (int step = -2; step <= 2; step++) {
			double az = CartoMath.degToRad(centerAzDeg + step * 10.0);
			double rx = ox + StrictMath.sin(az) * rayLen;
			double ry = oy + StrictMath.cos(az) * rayLen;
			for (int i = 0; i < count; i++) {
				double[] p = segmentIntersection(ox, oy, rx, ry, targetPts[i][0], targetPts[i][1],
						targetPts[(i + 1) % targetPts.length][0], targetPts[(i + 1) % targetPts.length][1]);
				if (p != null) {
					return true;
				}
			}
		}
		return false;
	}

	/** Compass azimuth in degrees clockwise from north (+Y): N=0, E=90, S=180, W=270. */
	public static double azimuthDeg(double fromX, double fromY, double toX, double toY) {
		double deg = StrictMath.toDegrees(StrictMath.atan2(toX - fromX, toY - fromY));
		return deg < 0.0 ? deg + 360.0 : deg;
	}

	private static final String[] OCTANTS = {"N", "NE", "E", "SE", "S", "SW", "W", "NW"};

	public static String octantBearing(double fromX, double fromY, double toX, double toY) {
		double az = azimuthDeg(fromX, fromY, toX, toY);
		int idx = (int) Math.floor(((az + 22.5) % 360.0) / 45.0);
		return OCTANTS[idx & 7];
	}

	public static String normalizeOctant(String dir) {
		if (dir == null) {
			return "";
		}
		return switch (dir.trim().toUpperCase(Locale.ROOT).replace('-', '_').replace(" ", "")) {
		case "N", "NORTH" -> "N";
		case "NE", "NORTHEAST", "NORTH_EAST" -> "NE";
		case "E", "EAST" -> "E";
		case "SE", "SOUTHEAST", "SOUTH_EAST" -> "SE";
		case "S", "SOUTH" -> "S";
		case "SW", "SOUTHWEST", "SOUTH_WEST" -> "SW";
		case "W", "WEST" -> "W";
		case "NW", "NORTHWEST", "NORTH_WEST" -> "NW";
		default -> "";
		};
	}

	public static double directionToAzimuthDeg(String dir) {
		String norm = normalizeOctant(dir);
		for (int i = 0; i < OCTANTS.length; i++) {
			if (OCTANTS[i].equals(norm)) {
				return i * 45.0;
			}
		}
		return Double.NaN;
	}

	/** Circular distance between two octants (0 = identical, 1 = adjacent, ..., 4 = opposite). */
	public static int octantDistance(String a, String b) {
		int ia = -1;
		int ib = -1;
		for (int i = 0; i < OCTANTS.length; i++) {
			if (OCTANTS[i].equals(a)) {
				ia = i;
			}
			if (OCTANTS[i].equals(b)) {
				ib = i;
			}
		}
		if (ia < 0 || ib < 0) {
			return 4;
		}
		int d = Math.abs(ia - ib);
		return Math.min(d, 8 - d);
	}

	/**
	 * Approximate pole of inaccessibility (deepest interior point) for placing area labels cleanly
	 * inside concave polygons.
	 */
	public static double[] poleOfInaccessibility(double[][] poly) {
		if (poly == null || poly.length == 0) {
			return new double[] {0.0, 0.0};
		}
		double[] bb = boundingBox(poly);
		double w = bb[2] - bb[0];
		double h = bb[3] - bb[1];
		double bestX = 0.5 * (bb[0] + bb[2]);
		double bestY = 0.5 * (bb[1] + bb[3]);
		double bestDist = pointInPolygon(bestX, bestY, poly) ? distanceToPolyline(bestX, bestY, poly, true) : -1.0;

		int grid = 12;
		for (int iy = 0; iy <= grid; iy++) {
			double y = bb[1] + (h * iy) / grid;
			for (int ix = 0; ix <= grid; ix++) {
				double x = bb[0] + (w * ix) / grid;
				if (!pointInPolygon(x, y, poly)) {
					continue;
				}
				double d = distanceToPolyline(x, y, poly, true);
				if (d > bestDist) {
					bestDist = d;
					bestX = x;
					bestY = y;
				}
			}
		}
		// Two local refinement passes
		double stepX = w / grid;
		double stepY = h / grid;
		for (int pass = 0; pass < 2; pass++) {
			stepX *= 0.4;
			stepY *= 0.4;
			double cx = bestX;
			double cy = bestY;
			for (int dy = -2; dy <= 2; dy++) {
				for (int dx = -2; dx <= 2; dx++) {
					double tx = cx + dx * stepX;
					double ty = cy + dy * stepY;
					if (!pointInPolygon(tx, ty, poly)) {
						continue;
					}
					double d = distanceToPolyline(tx, ty, poly, true);
					if (d > bestDist) {
						bestDist = d;
						bestX = tx;
						bestY = ty;
					}
				}
			}
		}
		return new double[] {bestX, bestY};
	}

	/** Returns {@code [minX, minY, maxX, maxY]}. */
	public static double[] boundingBox(double[][] pts) {
		double minX = Double.POSITIVE_INFINITY;
		double minY = Double.POSITIVE_INFINITY;
		double maxX = Double.NEGATIVE_INFINITY;
		double maxY = Double.NEGATIVE_INFINITY;
		for (double[] p : pts) {
			minX = Math.min(minX, p[0]);
			minY = Math.min(minY, p[1]);
			maxX = Math.max(maxX, p[0]);
			maxY = Math.max(maxY, p[1]);
		}
		return new double[] {minX, minY, maxX, maxY};
	}

	public static double signedArea(double[][] poly) {
		if (poly == null || poly.length < 3) {
			return 0.0;
		}
		double sum = 0.0;
		for (int i = 0; i < poly.length; i++) {
			double[] a = poly[i];
			double[] b = poly[(i + 1) % poly.length];
			sum += (a[0] * b[1] - b[0] * a[1]);
		}
		return sum * 0.5;
	}

	public static double pointToSegmentDist(double px, double py, double ax, double ay, double bx, double by) {
		double vx = bx - ax;
		double vy = by - ay;
		double l2 = vx * vx + vy * vy;
		double u = l2 < 1e-12 ? 0.0 : Math.max(0.0, Math.min(1.0, ((px - ax) * vx + (py - ay) * vy) / l2));
		return StrictMath.hypot(px - (ax + u * vx), py - (ay + u * vy));
	}

	public static double[][] copyPoints(double[][] pts) {
		double[][] out = new double[pts.length][2];
		for (int i = 0; i < pts.length; i++) {
			out[i][0] = pts[i][0];
			out[i][1] = pts[i][1];
		}
		return out;
	}

	public static void reverseInPlace(double[][] pts) {
		for (int i = 0, j = pts.length - 1; i < j; i++, j--) {
			double[] tmp = pts[i];
			pts[i] = pts[j];
			pts[j] = tmp;
		}
	}
}
