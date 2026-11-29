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

import java.util.Locale;
import java.util.Map;

/**
 * Versioned style configuration ({@code atlas-1}) and centralized procedural generator spacing
 * table (in reference pixels on the 1,024-long-side canvas).
 * <p>
 * Spacings are chosen so even a sheet covered edge-to-edge by the densest cover stays under
 * {@value #MAX_STAMPS} stamps without sheet-wide spacing adaptation.
 */
public final class CartoStyle {

	public static final String RENDERER_VERSION = "vector-1";
	public static final String STYLE_VERSION = "atlas-1";
	public static final int MAX_STAMPS = 6_000;

	public static final int PNG_TARGET_BYTES = 1_500_000;
	public static final int PNG_HARD_CAP_BYTES = 4_000_000;

	// Centralized base lattice spacings in reference pixels (1,024-long-side canvas)
	public static final double FOREST_SPACING_PX = 12.6;
	public static final double FOREST_FRINGE_SPACING_PX = 17.5;
	public static final double MARSH_REED_SPACING_PX = 19.5;
	public static final double MARSH_POOL_SPACING_PX = 31.0;
	public static final double MOOR_TUFT_SPACING_PX = 21.5;
	public static final double HEATH_TUFT_SPACING_PX = 22.5;
	public static final double FARMLAND_STRIP_SPACING_PX = 27.0;
	public static final double HILL_SPACING_PX = 22.0;
	public static final double MOUNTAIN_SPACING_PX = 23.0;
	public static final double OPEN_GRASS_SPACING_PX = 58.0;
	public static final double SEA_WAVE_SPACING_PX = 46.0;
	public static final double LAKE_WAVE_SPACING_PX = 34.0;
	public static final double DESERT_DUNE_SPACING_PX = 27.0;
	public static final double SAVANNAH_TREE_SPACING_PX = 32.0;
	public static final double SAVANNAH_GRASS_SPACING_PX = 22.0;
	public static final double JUNGLE_SPACING_PX = 12.2;
	public static final double JUNGLE_FRINGE_SPACING_PX = 17.0;
	public static final double STEPPE_GRASS_SPACING_PX = 21.0;
	public static final double BADLANDS_MESA_SPACING_PX = 28.5;
	public static final double ASHLAND_SPACING_PX = 27.5;
	public static final double TUNDRA_TUFT_SPACING_PX = 24.0;
	public static final double GLACIER_MARK_SPACING_PX = 28.0;

	// Extra atlas-1 cover colors for farmland, salt flats, biomes and borders
	public static final int FARM_GREEN_A = 0xC6D48A;
	public static final int FARM_STRAW = 0xDFD48E;
	public static final int FARM_GREEN_B = 0xB4C77B;
	public static final int FARM_FURROW = 0x8F9A60;
	public static final int SALT_FLAT_FILL = 0xEBE5D3;
	public static final int SALT_FLAT_INK = 0xB8AF96;
	public static final int HEATH_FILL = 0xD2D49E;
	public static final int MOOR_FILL = 0xC9CC9B;
	public static final int DESERT_FILL = 0xE6D199;
	public static final int DESERT_LABEL = 0x7A4918;
	public static final int SAVANNAH_FILL = 0xE2CC84;
	public static final int SAVANNAH_LABEL = 0x6F4A16;
	public static final int JUNGLE_FLOOR = 0x8EBD78;
	public static final int JUNGLE_LABEL = 0x134224;
	public static final int STEPPE_FILL = 0xD5D19A;
	public static final int STEPPE_LABEL = 0x5B4C23;
	public static final int BADLANDS_FILL = 0xDDAE81;
	public static final int BADLANDS_LABEL = 0x7A2F19;
	public static final int ASHLAND_FILL = 0xBEB8AE;
	public static final int ASHLAND_EDGE = 0x7A736A;
	public static final int ASHLAND_LABEL = 0x3D3734;
	public static final int TUNDRA_FILL = 0xD9E1D6;
	public static final int TUNDRA_LABEL = 0x35505E;
	public static final int GLACIER_FILL = 0xE5F0F5;
	public static final int GLACIER_EDGE = 0x8AB0C6;
	public static final int GLACIER_LABEL = 0x1F506D;

	// Phase 2 settlement & site architectural palette
	public static final int TOWN_INTERIOR_FILL = 0xD8C9A0;
	public static final int MANOR_INTERIOR_FILL = 0xCFDC9E;
	public static final int STREET_FILL = 0xF3E9C8;
	public static final int STREET_CASING = 0x9B8864;
	public static final int SITE_ROAD_FILL = 0xEFE2B8;
	public static final int SITE_ROAD_CASING = 0x8A6A3A;
	public static final int WALL_FILL = 0xCFC7B4;
	public static final int PRECINCT_FILL = 0xBED390;
	public static final int ORCHARD_FILL = 0xB8D08B;
	public static final int YARD_FILL = 0xDCCFA6;
	public static final int GREEN_FILL = 0xBFD592;
	public static final int PIER_TIMBER = 0xA88052;
	public static final int PIER_PLANK_INK = 0x614427;
	public static final int FOOTINGS_INK = 0x7A5A2A;
	public static final int SHADOW_WARM = 0x3A2E22;

	public static final double SITE_FARMLAND_SPACING_PX = 54.0;
	public static final double SITE_FOREST_CROWN_SPACING_PX = 14.5;
	public static final double ORCHARD_CROWN_SPACING_PX = 16.5;
	public static final double PRECINCT_CROWN_SPACING_PX = 24.0;

	// World-space canonical-foot spacings for D19 zoom-invariant settlement/site trees
	public static final double SITE_FOREST_CROWN_SPACING_FT = 28.0;
	public static final double ORCHARD_CROWN_SPACING_FT = 24.0;
	public static final double PRECINCT_CROWN_SPACING_FT = 42.0;

	// Architectural accent colors (domes, cupolas, finials, market tents, harbour hulls, gardens)
	public static final int DOME_COPPER = 0x5E8C8E;
	public static final int DOME_GOLD = 0xD6A63E;
	public static final int COURTYARD_LAWN = 0xB8CE8A;
	public static final int COURTYARD_STONE = 0xDFD6BC;
	public static final int FLAT_ROOF_STONE = 0xD5CCB4;
	public static final int GARDEN_LAWN = 0xA9C679;
	public static final int GARDEN_PATH = 0xE7DEC4;
	public static final int CEMETERY_LAWN = 0xB4C494;
	public static final int CYPRESS_FILL = 0x395C3A;
	public static final int SHIP_HULL = 0x8F6740;
	public static final int SHIP_DECK = 0xB99567;
	public static final int SHIP_CABIN = 0xA47B4E;
	public static final int CARGO_CRATE = 0xB88E56;
	public static final int[] MARKET_TENT_COLORS = {0xC75B40, 0xD49E42, 0x5C849A, 0x6F9359, 0xA86982, 0xDFCFA6};

	public static int roofColor(String roof) {
		if (roof == null || roof.isBlank()) {
			return 0xA39A8C;
		}
		return switch (roof.trim().toUpperCase(Locale.ROOT)) {
		case "SLATE" -> 0x6D7B88;
		case "TILE" -> 0xB55B3E;
		case "THATCH" -> 0xC9A56B;
		case "LEAD" -> 0x8C9BA6;
		case "SHINGLE" -> 0x7E6B59;
		case "STONE" -> 0xA9A192;
		case "COPPER" -> 0x5E8C8E;
		case "GOLD" -> 0xCFA03F;
		default -> 0xA39A8C;
		};
	}

	/**
	 * Brightens (delta > 0) or darkens (delta < 0) an RGB24 color for sunlit NW / shaded SE roof
	 * planes.
	 */
	public static int shadeRgb(int rgb, double delta) {
		int r = (rgb >> 16) & 0xFF;
		int g = (rgb >> 8) & 0xFF;
		int b = rgb & 0xFF;
		if (delta >= 0.0) {
			r = (int) Math.round(r + (255 - r) * delta);
			g = (int) Math.round(g + (255 - g) * delta);
			b = (int) Math.round(b + (255 - b) * delta);
		} else {
			double f = Math.max(0.0, 1.0 + delta);
			r = (int) Math.round(r * f);
			g = (int) Math.round(g * f);
			b = (int) Math.round(b * f);
		}
		return (Math.max(0, Math.min(255, r)) << 16) | (Math.max(0, Math.min(255, g)) << 8)
				| Math.max(0, Math.min(255, b));
	}

	/**
	 * Default real-world canonical footprint {@code [widthFt, depthFt]} for a {@code BUILDING}
	 * {@code use} when the GM specifies only a point {@code at} or omits {@code rect.size}.
	 */
	public static double[] defaultBuildingSizeFt(String use) {
		String u = use == null ? "OTHER" : use.trim().toUpperCase(Locale.ROOT);
		return switch (u) {
		case "COT" -> new double[] {26.0, 18.0};
		case "HOUSE" -> new double[] {38.0, 26.0};
		case "KITCHEN", "STABLE" -> new double[] {46.0, 28.0};
		case "GATEHOUSE" -> new double[] {38.0, 32.0};
		case "TOWER", "LIGHTHOUSE" -> new double[] {36.0, 36.0};
		case "SHRINE" -> new double[] {48.0, 48.0};
		case "MILL" -> new double[] {46.0, 46.0};
		case "TAVERN" -> new double[] {58.0, 36.0};
		case "INN", "SCHOOL", "BARN", "WAREHOUSE" -> new double[] {74.0, 44.0};
		case "CHAPEL" -> new double[] {54.0, 28.0};
		case "CHURCH" -> new double[] {118.0, 52.0};
		case "TEMPLE" -> new double[] {104.0, 104.0};
		case "COURT", "BARRACKS" -> new double[] {124.0, 96.0};
		case "GUILDHALL", "MARKET_HALL" -> new double[] {104.0, 68.0};
		case "HALL", "MANOR" -> new double[] {118.0, 62.0};
		case "KEEP" -> new double[] {112.0, 104.0};
		case "THEATER" -> new double[] {156.0, 122.0};
		case "ARENA" -> new double[] {188.0, 148.0};
		case "PALACE" -> new double[] {172.0, 124.0};
		case "CATHEDRAL" -> new double[] {220.0, 126.0};
		default -> new double[] {48.0, 32.0};
		};
	}

	/**
	 * Plausible longest-span range {@code [minFt, maxFt]} for relative-scale sanity checks
	 * ({@code BUILDING_SCALE} NOTE) on a {@code BUILDING} {@code use}.
	 */
	public static double[] plausibleBuildingSpanFt(String use) {
		String u = use == null ? "OTHER" : use.trim().toUpperCase(Locale.ROOT);
		return switch (u) {
		case "COT" -> new double[] {12.0, 75.0};
		case "HOUSE" -> new double[] {16.0, 220.0};
		case "KITCHEN", "STABLE", "GATEHOUSE" -> new double[] {16.0, 160.0};
		case "TOWER", "LIGHTHOUSE" -> new double[] {14.0, 140.0};
		case "SHRINE" -> new double[] {18.0, 160.0};
		case "INN", "TAVERN", "SCHOOL", "MILL", "BARN", "WAREHOUSE" -> new double[] {22.0, 280.0};
		case "CHAPEL" -> new double[] {22.0, 180.0};
		case "CHURCH" -> new double[] {40.0, 360.0};
		case "TEMPLE" -> new double[] {42.0, 400.0};
		case "COURT", "BARRACKS", "GUILDHALL", "MARKET_HALL", "HALL", "MANOR" -> new double[] {38.0, 460.0};
		case "KEEP" -> new double[] {38.0, 360.0};
		case "THEATER", "ARENA" -> new double[] {55.0, 560.0};
		case "PALACE" -> new double[] {65.0, 620.0};
		case "CATHEDRAL" -> new double[] {90.0, 720.0};
		default -> new double[] {10.0, 800.0};
		};
	}

	public static int surfaceColor(String surface) {
		if (surface == null || surface.isBlank()) {
			return 0xE2D6B4;
		}
		return switch (surface.trim().toUpperCase(Locale.ROOT)) {
		case "COBBLE" -> 0xBCB7AA;
		case "PAVED" -> 0xC7C2B5;
		case "GRAVEL" -> 0xE2D6B4;
		case "EARTH" -> 0xDCCFA6;
		default -> 0xE2D6B4;
		};
	}

	public static int borderColor(String token) {
		if (token == null || token.isBlank()) {
			return 0x7D3549; // muted royal plum
		}
		return switch (token.trim().toUpperCase(Locale.ROOT)) {
		case "CRIMSON" -> 0x9E2B25;
		case "INDIGO" -> 0x324B7D;
		case "AMBER" -> 0x9A631D;
		case "EMERALD" -> 0x2D6B4F;
		default -> 0x7D3549;
		};
	}

	public enum Palette {
		LUSH
	}

	public enum MarkerStyle {
		RINGED_DOTS
	}

	public enum LabelMode {
		DIRECT, NUMBERED_KEY
	}

	public record StyleConfig(Palette palette, MarkerStyle markers, LabelMode labelMode) {
		public static final StyleConfig DEFAULT = new StyleConfig(Palette.LUSH, MarkerStyle.RINGED_DOTS,
				LabelMode.DIRECT);

		public static StyleConfig fromMap(Map<String, Object> m) {
			if (m == null || m.isEmpty()) {
				return DEFAULT;
			}
			LabelMode lm = LabelMode.DIRECT;
			if (m.get("label_mode") instanceof String s && "NUMBERED_KEY".equalsIgnoreCase(s.trim())) {
				lm = LabelMode.NUMBERED_KEY;
			}
			return new StyleConfig(Palette.LUSH, MarkerStyle.RINGED_DOTS, lm);
		}
	}

	/** Rounded scale bar choice in sheet units and reference pixels. */
	public record ScaleBarSpec(double units, double widthPx, String label) {
	}

	private CartoStyle() {
	}

	/**
	 * Picks a clean round scale-bar length targeting {@code targetPx} reference pixels.
	 */
	public static ScaleBarSpec chooseScaleBar(double feetPerRefPx, Unit unit, double targetPx) {
		double rawUnits = unit.fromFeet(feetPerRefPx * targetPx);
		if (rawUnits <= 0.0 || !Double.isFinite(rawUnits)) {
			return new ScaleBarSpec(1.0, targetPx, "1 " + unitLabel(unit, 1.0));
		}
		double exp = Math.floor(StrictMath.log10(rawUnits));
		double base = StrictMath.pow(10.0, exp);
		double[] nice = {1.0, 2.0, 2.5, 5.0, 10.0};
		double bestVal = base;
		double bestDiff = Double.POSITIVE_INFINITY;
		for (double mult : nice) {
			double cand = base * mult;
			double px = unit.toFeet(cand) / feetPerRefPx;
			double diff = Math.abs(px - targetPx);
			if (px >= 56.0 && px <= 165.0 && diff < bestDiff) {
				bestDiff = diff;
				bestVal = cand;
			}
		}
		double widthPx = Math.max(40.0, Math.min(180.0, unit.toFeet(bestVal) / feetPerRefPx));
		String numStr = (bestVal == Math.rint(bestVal)) ? Long.toString((long) bestVal)
				: Double.toString(CartoGeometry.roundUnit(bestVal));
		return new ScaleBarSpec(bestVal, widthPx, numStr + " " + unitLabel(unit, bestVal));
	}

	private static String unitLabel(Unit unit, double val) {
		boolean plural = Math.abs(val - 1.0) > 1e-6;
		return switch (unit) {
		case MILE -> plural ? "miles" : "mile";
		case YARD -> plural ? "yards" : "yard";
		case FOOT -> plural ? "feet" : "foot";
		case KM -> "km";
		case METER -> plural ? "metres" : "metre";
		};
	}

	public static String symbolForPlace(String kind, Map<String, Object> props, int rank) {
		if (props != null && props.get("icon") instanceof String ic && !ic.isBlank()) {
			String sym = CartoSchema.symbolForIcon(ic);
			if (sym != null) {
				return sym;
			}
		}
		CartoSchema.KindSpec ks = CartoSchema.kind(kind);
		if (ks != null && ks.defaultIcon() != null) {
			String sym = CartoSchema.symbolForIcon(ks.defaultIcon());
			if (sym != null) {
				return sym;
			}
		}
		if (rank <= 1 || "CITY".equals(kind)) {
			return "dot-city";
		}
		if (rank <= 3 || "TOWN".equals(kind) || "MANOR".equals(kind)) {
			return "dot-town";
		}
		return "dot-site";
	}

	public static boolean isLandmarkPictogram(String symbolId) {
		return symbolId != null && symbolId.startsWith("icon-");
	}

	public static String normalizeAudience(String raw) {
		if (raw == null || raw.isBlank()) {
			return "PLAYER";
		}
		String norm = raw.trim().toUpperCase(Locale.ROOT);
		if (!"PLAYER".equals(norm) && !"GM".equals(norm)) {
			throw se.hirt.mcp.rpg.protocol.RpgException
					.invalidArgument("audience must be PLAYER or GM; got '" + raw + "'.");
		}
		return norm;
	}
}
