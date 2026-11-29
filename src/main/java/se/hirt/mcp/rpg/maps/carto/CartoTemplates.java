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

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Reusable library of canonical multi-wing building silhouettes and vessel proportions.
 * <p>
 * Allows a GM to place rich civic, sacred, commercial and maritime landmarks with a single point
 * {@code at: [x, y]} plus {@code use} (and optional {@code plan}, {@code rotate}, {@code scale})
 * without hand-computing multi-wing {@code parts} coordinates.
 */
public final class CartoTemplates {

	public record ExpandedBuilding(String plan, String geomForm, Map<String, Object> geomFt) {
	}

	private CartoTemplates() {
	}

	/**
	 * Resolves the canonical architectural {@code plan} for a building placed via {@code at} (or an
	 * explicitly declared {@code plan}).
	 */
	public static String resolvePlan(String use, String explicitPlan) {
		if (explicitPlan != null && !explicitPlan.isBlank() && !"AUTO".equalsIgnoreCase(explicitPlan.trim())) {
			return explicitPlan.trim().toUpperCase(Locale.ROOT);
		}
		String u = use == null ? "OTHER" : use.trim().toUpperCase(Locale.ROOT);
		return switch (u) {
		case "CATHEDRAL", "CHURCH" -> "CRUCIFORM";
		case "TEMPLE" -> "ROTUNDA";
		case "SHRINE" -> "OCTAGON";
		case "COURT", "PALACE", "BARRACKS" -> "QUADRANGLE";
		case "KEEP" -> "BASTION_KEEP";
		case "THEATER" -> "AMPHITHEATER";
		case "ARENA" -> "ARENA";
		case "GUILDHALL", "MARKET_HALL" -> "L_WING";
		case "INN", "TAVERN" -> "U_WING";
		case "MANOR" -> "H_WING";
		case "TOWER", "LIGHTHOUSE" -> "ROUND_TOWER";
		case "MILL" -> "WINDMILL";
		case "WAREHOUSE" -> "TWIN_GABLE";
		default -> "RECT";
		};
	}

	/**
	 * Infers the visual plan for an existing building stored with explicit {@code rect} or
	 * {@code parts} when no explicit {@code plan} was set (preserves explicit rectangular
	 * footprints cleanly while activating bespoke architectural renderers for signature uses).
	 */
	public static String effectiveRenderPlan(
		String use, String explicitPlan, String roofStyle, boolean singleRect, double aspectRatio) {
		if (explicitPlan != null && !explicitPlan.isBlank() && !"AUTO".equalsIgnoreCase(explicitPlan.trim())) {
			return explicitPlan.trim().toUpperCase(Locale.ROOT);
		}
		String u = use == null ? "" : use.trim().toUpperCase(Locale.ROOT);
		String rs = roofStyle == null ? "" : roofStyle.trim().toUpperCase(Locale.ROOT);
		if ("TIERED".equals(rs)) {
			return "ARENA".equals(u) ? "ARENA" : "AMPHITHEATER";
		}
		if ("COURTYARD".equals(rs)) {
			return "QUADRANGLE";
		}
		if ("CRENELLATED".equals(rs)) {
			return "KEEP".equals(u) ? "BASTION_KEEP" : "CRENELLATED";
		}
		return switch (u) {
		case "THEATER" -> "AMPHITHEATER";
		case "ARENA" -> "ARENA";
		case "KEEP" -> "BASTION_KEEP";
		case "COURT", "PALACE", "BARRACKS" -> "QUADRANGLE";
		case "TEMPLE" -> singleRect && aspectRatio <= 1.32 ? "ROTUNDA" : "RECT";
		case "SHRINE" -> "OCTAGON";
		case "LIGHTHOUSE" -> "ROUND_TOWER";
		case "TOWER" -> singleRect && aspectRatio <= 1.32 ? "ROUND_TOWER" : "CRENELLATED";
		default -> "RECT";
		};
	}

	/** Sensible default roof material for a {@code BUILDING} {@code use} when omitted. */
	public static String defaultRoof(String use) {
		String u = use == null ? "OTHER" : use.trim().toUpperCase(Locale.ROOT);
		return switch (u) {
		case "TEMPLE" -> "COPPER";
		case "CATHEDRAL", "CHURCH", "CHAPEL" -> "LEAD";
		case "COURT", "PALACE", "GUILDHALL", "MARKET_HALL", "HALL", "MANOR", "SCHOOL" -> "SLATE";
		case "KEEP", "TOWER", "LIGHTHOUSE", "SHRINE", "GATEHOUSE", "BARRACKS" -> "STONE";
		case "THEATER", "ARENA", "INN", "TAVERN", "KITCHEN" -> "TILE";
		case "WAREHOUSE", "MILL" -> "SHINGLE";
		case "COT", "BARN", "STABLE" -> "THATCH";
		default -> "TILE";
		};
	}

	/**
	 * Expands a single-point {@code BUILDING} placement {@code at} into canonical feet geometry
	 * ({@code RECT} or multi-wing {@code PARTS}), respecting {@code plan}, {@code rotate}
	 * (clockwise degrees), and {@code scale}.
	 */
	public static ExpandedBuilding expandAtBuilding(
		String use, String explicitPlan, double cxFt, double cyFt, double rotateCwDeg, double scale) {
		double s = Math.max(0.45, Math.min(2.5, Double.isFinite(scale) && scale > 0.0 ? scale : 1.0));
		String plan = resolvePlan(use, explicitPlan);
		double[] base = CartoStyle.defaultBuildingSizeFt(use);
		double w = base[0] * s;
		double h = base[1] * s;

		return switch (plan) {
		case "CRUCIFORM" -> {
			List<Map<String, Object>> parts = new ArrayList<>();
			// Main nave running W-E plus crossing transept slightly east of midpoint
			parts.add(rotatedPart(cxFt, cyFt, 0.0, 0.0, w, Math.max(24.0, h * 0.44), rotateCwDeg));
			parts.add(rotatedPart(cxFt, cyFt, w * 0.08, 0.0, Math.max(24.0, w * 0.26), Math.max(48.0, h), rotateCwDeg));
			yield new ExpandedBuilding(plan, "PARTS", partsMap(parts));
		}
		case "L_WING" -> {
			List<Map<String, Object>> parts = new ArrayList<>();
			double mainD = Math.max(24.0, h * 0.48);
			double wingW = Math.max(24.0, w * 0.38);
			double wingD = Math.max(24.0, h * 0.56);
			parts.add(rotatedPart(cxFt, cyFt, 0.0, -h * 0.22, w, mainD, rotateCwDeg));
			parts.add(rotatedPart(cxFt, cyFt, (w - wingW) * 0.5, h * 0.16, wingW, wingD, rotateCwDeg));
			yield new ExpandedBuilding(plan, "PARTS", partsMap(parts));
		}
		case "U_WING" -> {
			List<Map<String, Object>> parts = new ArrayList<>();
			double backD = Math.max(18.0, h * 0.42);
			double sideW = Math.max(16.0, w * 0.30);
			double sideD = Math.max(22.0, h * 0.62);
			parts.add(rotatedPart(cxFt, cyFt, 0.0, h * 0.26, w, backD, rotateCwDeg));
			parts.add(rotatedPart(cxFt, cyFt, -(w - sideW) * 0.5, -h * 0.14, sideW, sideD, rotateCwDeg));
			parts.add(rotatedPart(cxFt, cyFt, (w - sideW) * 0.5, -h * 0.14, sideW, sideD, rotateCwDeg));
			yield new ExpandedBuilding(plan, "PARTS", partsMap(parts));
		}
		case "H_WING" -> {
			List<Map<String, Object>> parts = new ArrayList<>();
			double wingW = Math.max(20.0, w * 0.28);
			parts.add(rotatedPart(cxFt, cyFt, 0.0, 0.0, w * 0.68, Math.max(22.0, h * 0.46), rotateCwDeg));
			parts.add(rotatedPart(cxFt, cyFt, -(w - wingW) * 0.5, 0.0, wingW, h, rotateCwDeg));
			parts.add(rotatedPart(cxFt, cyFt, (w - wingW) * 0.5, 0.0, wingW, h, rotateCwDeg));
			yield new ExpandedBuilding(plan, "PARTS", partsMap(parts));
		}
		case "TWIN_GABLE" -> {
			List<Map<String, Object>> parts = new ArrayList<>();
			double bayD = Math.max(16.0, h * 0.48);
			parts.add(rotatedPart(cxFt, cyFt, 0.0, bayD * 0.49, w, bayD, rotateCwDeg));
			parts.add(rotatedPart(cxFt, cyFt, 0.0, -bayD * 0.49, w, bayD, rotateCwDeg));
			yield new ExpandedBuilding(plan, "PARTS", partsMap(parts));
		}
		case "ROTUNDA", "OCTAGON", "ROUND_TOWER", "WINDMILL" -> {
			double d = Math.max(w, h);
			yield new ExpandedBuilding(plan, "RECT", rectMap(cxFt, cyFt, d, d, rotateCwDeg));
		}
		default -> new ExpandedBuilding(plan, "RECT", rectMap(cxFt, cyFt, w, h, rotateCwDeg));
		};
	}

	/** Canonical {@code [lengthFt, beamFt]} for a {@code SHIP} vessel archetype. */
	public static double[] defaultShipSizeFt(String vessel) {
		String v = vessel == null ? "CARRACK" : vessel.trim().toUpperCase(Locale.ROOT);
		return switch (v) {
		case "GALLEY" -> new double[] {86.0, 16.0};
		case "SLOOP" -> new double[] {44.0, 13.0};
		case "BARGE" -> new double[] {52.0, 18.0};
		default -> new double[] {76.0, 22.0}; // CARRACK
		};
	}

	private static Map<String, Object> rotatedPart(
		double cxFt, double cyFt, double lxFt, double lyFt, double wFt, double hFt, double rotateCwDeg) {
		double rad = CartoMath.degToRad(rotateCwDeg);
		double c = StrictMath.cos(rad);
		double s = StrictMath.sin(rad);
		double wx = cxFt + lxFt * c + lyFt * s;
		double wy = cyFt - lxFt * s + lyFt * c;
		var part = new LinkedHashMap<String, Object>();
		part.put("center", List.of(wx, wy));
		part.put("size", List.of(wFt, hFt));
		part.put("rotate", rotateCwDeg);
		return part;
	}

	private static Map<String, Object> rectMap(double cxFt, double cyFt, double wFt, double hFt, double rotateCwDeg) {
		var box = new LinkedHashMap<String, Object>();
		box.put("center", List.of(cxFt, cyFt));
		box.put("size", List.of(wFt, hFt));
		box.put("rotate", rotateCwDeg);
		var g = new LinkedHashMap<String, Object>();
		g.put("rect", box);
		return g;
	}

	private static Map<String, Object> partsMap(List<Map<String, Object>> parts) {
		var g = new LinkedHashMap<String, Object>();
		g.put("parts", parts);
		return g;
	}
}
