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

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Deterministic pre-modern settlement demographic &amp; built-area derivation model.
 * <p>
 * Converts a recorded {@code population} and settlement kind ({@code CITY}, {@code TOWN},
 * {@code VILLAGE}, {@code HAMLET}, {@code MANOR}) — plus optional per-element {@code dials}
 * ({@code household_size}, {@code crowding}, {@code non_residential}, {@code density}) — into
 * expected households, buildings, built-up acreage and atlas rank. Always tags default-derived
 * numbers explicitly with {@code basis: "HOUSE_DEFAULT"} so GMs can distinguish house assumptions
 * from established campaign truth.
 */
public final class PopulationModel {

	public static final double SQ_FT_PER_ACRE = 43_560.0;
	public static final double DEFAULT_HOUSEHOLD_SIZE = 4.75;
	public static final double DEFAULT_NON_RESIDENTIAL_RATIO = 0.15;

	public record Derived(int population, int households, int buildings, double builtAreaAcres, int rank,
			String basis) {

		public double builtAreaSqFt() {
			return builtAreaAcres * SQ_FT_PER_ACRE;
		}

		public Map<String, Object> toMap() {
			var m = new LinkedHashMap<String, Object>();
			m.put("households", households);
			m.put("buildings", buildings);
			m.put("built_area_acres", CartoGeometry.roundUnit(builtAreaAcres));
			m.put("rank", rank);
			m.put("basis", basis);
			return m;
		}
	}

	private PopulationModel() {
	}

	public static Derived derive(int population, String kind, Map<?, ?> dials) {
		int pop = Math.max(0, population);
		String k = kind == null ? "TOWN" : kind.trim().toUpperCase(Locale.ROOT);

		double hhSize = DEFAULT_HOUSEHOLD_SIZE;
		double crowding = defaultCrowding(k);
		double nonRes = DEFAULT_NON_RESIDENTIAL_RATIO;
		double densityPerAcre = defaultDensityPerAcre(k, pop);
		boolean custom = false;

		if (dials != null && !dials.isEmpty()) {
			Double v = positiveDouble(dials.get("household_size"));
			if (v != null) {
				hhSize = v;
				custom = true;
			}
			v = positiveDouble(dials.get("crowding"));
			if (v != null) {
				crowding = v;
				custom = true;
			}
			v = nonNegativeDouble(dials.get("non_residential"));
			if (v != null) {
				nonRes = v;
				custom = true;
			}
			v = positiveDouble(dials.get("density"));
			if (v != null) {
				densityPerAcre = v;
				custom = true;
			}
		}

		int households = pop == 0 ? 0 : Math.max(1, (int) Math.round(pop / hhSize));
		int dwellings = pop == 0 ? 0 : Math.max(1, (int) Math.round(households / crowding));
		int buildings = pop == 0 ? 0 : Math.max(1, (int) Math.round(dwellings * (1.0 + nonRes)));
		double acres = pop == 0 ? 0.0 : Math.max(0.25, pop / densityPerAcre);
		int rank = rankForPopulation(pop);
		return new Derived(pop, households, buildings, acres, rank, custom ? "CUSTOM_DIALS" : "HOUSE_DEFAULT");
	}

	public static int rankForPopulation(int population) {
		if (population >= 8_000) {
			return 1;
		}
		if (population >= 1_500) {
			return 2;
		}
		if (population >= 300) {
			return 3;
		}
		if (population >= 60) {
			return 4;
		}
		return 5;
	}

	private static double defaultCrowding(String kind) {
		return switch (kind) {
		case "CITY" -> 1.25;
		case "TOWN" -> 1.08;
		default -> 1.0;
		};
	}

	private static double defaultDensityPerAcre(String kind, int pop) {
		return switch (kind) {
		case "CITY" -> 110.0;
		case "TOWN" -> 65.0;
		case "VILLAGE" -> 25.0;
		case "HAMLET" -> 15.0;
		case "MANOR" -> 10.0;
		default -> pop >= 8_000 ? 110.0 : pop >= 1_500 ? 65.0 : pop >= 300 ? 25.0 : 15.0;
		};
	}

	private static Double positiveDouble(Object raw) {
		if (raw instanceof Number n) {
			double d = n.doubleValue();
			if (Double.isFinite(d) && d > 0.0) {
				return d;
			}
		}
		return null;
	}

	private static Double nonNegativeDouble(Object raw) {
		if (raw instanceof Number n) {
			double d = n.doubleValue();
			if (Double.isFinite(d) && d >= 0.0) {
				return d;
			}
		}
		return null;
	}
}
