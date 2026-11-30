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

import se.hirt.mcp.rpg.protocol.Json;
import se.hirt.mcp.rpg.protocol.RpgException;
import se.hirt.mcp.rpg.protocol.Violation;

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
 * Authoritative declarative schema registry for {@code world_map} sheets and elements.
 * <p>
 * Covers all Phase 1 overland kinds, curated D&D landmark icons, and Phase 2 settlement/site kinds
 * as structured data served by {@code world_map:SCHEMA}, together with strict validation and
 * Levenshtein nearest-kind suggestions.
 */
public final class CartoSchema {

	public enum Scale {
		COUNTRY(Unit.MILE), LOCAL(Unit.MILE), SETTLEMENT(Unit.YARD), SITE(Unit.FOOT);

		private final Unit defaultUnit;

		Scale(Unit defaultUnit) {
			this.defaultUnit = defaultUnit;
		}

		public Unit defaultUnit() {
			return defaultUnit;
		}
	}

	public enum Unit {
		FOOT(1.0), YARD(3.0), MILE(5280.0), METER(1.0 / 0.3048), KM(1000.0 / 0.3048);

		private final double feetPerUnit;

		Unit(double feetPerUnit) {
			this.feetPerUnit = feetPerUnit;
		}

		public double feetPerUnit() {
			return feetPerUnit;
		}

		public double toFeet(double value) {
			return value * feetPerUnit;
		}

		public double fromFeet(double feet) {
			return feet / feetPerUnit;
		}
	}

	public enum KindClass {
		PLACE, CROSSING, WATER, WAY, COVER, RELIEF, NAME_ONLY, FABRIC, BUILDING
	}

	public enum GeometryForm {
		AT("at"),
		VIA("via"),
		PATH("path"),
		PASSES("passes"),
		OUTLINE("outline"),
		BLOB("blob"),
		RECT("rect"),
		PARTS("parts");

		private final String field;

		GeometryForm(String field) {
			this.field = field;
		}

		public String field() {
			return field;
		}
	}

	public record KindSpec(String name, KindClass kindClass, List<GeometryForm> forms, int defaultRank,
			String defaultCurve, double defaultRoughness, boolean requiresName, List<String> requiredFields,
			List<String> optionalFields, String defaultIcon, String summary, String exampleJson) {

		public boolean isPoint() {
			return forms.size() == 1 && forms.get(0) == GeometryForm.AT;
		}

		public boolean isPlaceOrCrossing() {
			return kindClass == KindClass.PLACE || kindClass == KindClass.CROSSING;
		}

		public boolean isArea() {
			return forms.contains(GeometryForm.OUTLINE) || forms.contains(GeometryForm.BLOB)
					|| forms.contains(GeometryForm.RECT) || forms.contains(GeometryForm.PARTS);
		}
	}

	public static final int MAX_PUT_ELEMENTS = 40;
	public static final int MAX_PUT_CHARS = 8_000;
	public static final int MAX_MUTATION_REPLY_CHARS = 2_000;
	public static final int MAX_READ_PAGE_CHARS = 8_000;
	public static final int MAX_RENDER_TEXT_CHARS = 2_000;
	public static final int MAX_INLINE_SVG_BYTES = 60_000;
	public static final int MAX_MUTATION_FINDINGS = 10;

	public static final List<String> ORIGINS = List.of("ESTABLISHED", "ASSUMED", "INVENTED");
	public static final List<String> VISIBILITIES = List.of("PARTY_KNOWN", "GM_ONLY");
	public static final List<String> STATUSES = List.of("PLANNED", "FOOTINGS", "BUILDING", "STANDING", "DAMAGED",
			"RUINED", "GONE");
	public static final List<String> SHEET_STATUSES = List.of("DRAFT", "LIVE");
	public static final List<String> CURVES = List.of("SPLINE", "STRAIGHT");
	public static final List<String> POSITIONS = List.of("TOP_LEFT", "TOP", "TOP_RIGHT", "LEFT", "RIGHT", "BOTTOM_LEFT",
			"BOTTOM", "BOTTOM_RIGHT", "AUTO", "NONE");
	public static final List<String> SCALE_BAR_POSITIONS = List.of("IN_TITLE", "TOP_LEFT", "TOP", "TOP_RIGHT", "LEFT",
			"RIGHT", "BOTTOM_LEFT", "BOTTOM", "BOTTOM_RIGHT", "AUTO", "NONE");
	public static final List<String> DENSITIES = List.of("LOW", "MEDIUM", "HIGH");
	public static final List<String> SURFACES = List.of("COBBLE", "PAVED", "GRAVEL", "EARTH");
	public static final List<String> ROOFS = List.of("SLATE", "TILE", "THATCH", "LEAD", "SHINGLE", "STONE", "COPPER",
			"GOLD");
	public static final List<String> ROOF_STYLES = List.of("GABLED", "HIPPED", "DOMED", "COURTYARD", "CRENELLATED",
			"TIERED", "FLAT");
	public static final List<String> BUILDING_PLANS = List.of("AUTO", "RECT", "CRUCIFORM", "ROTUNDA", "OCTAGON",
			"QUADRANGLE", "BASTION_KEEP", "AMPHITHEATER", "ARENA", "L_WING", "U_WING", "H_WING", "ROUND_TOWER",
			"WINDMILL", "TWIN_GABLE");
	public static final List<String> VESSEL_TYPES = List.of("CARRACK", "GALLEY", "SLOOP", "BARGE");
	public static final List<String> BORDER_COLORS = List.of("PLUM", "CRIMSON", "INDIGO", "AMBER", "EMERALD");
	public static final List<String> BUILDING_USES = List.of("HALL", "HOUSE", "COT", "CHURCH", "CHAPEL", "CATHEDRAL",
			"TEMPLE", "SHRINE", "COURT", "PALACE", "GUILDHALL", "MARKET_HALL", "THEATER", "ARENA", "BARN", "STABLE",
			"KITCHEN", "GATEHOUSE", "TOWER", "LIGHTHOUSE", "KEEP", "BARRACKS", "MANOR", "SCHOOL", "INN", "TAVERN",
			"MILL", "WAREHOUSE", "OTHER");
	public static final List<String> FACT_TYPES = List.of("on", "upstream_of", "downstream_of", "side_of",
			"bearing_from", "within", "at_edge_of", "coastal", "same_as", "faces", "size");
	public static final List<String> DIRECTIONS = List.of("N", "NE", "E", "SE", "S", "SW", "W", "NW", "NORTH",
			"NORTHEAST", "EAST", "SOUTHEAST", "SOUTH", "SOUTHWEST", "WEST", "NORTHWEST");

	private static final Map<String, String> LANDMARK_ICONS = buildLandmarkIcons();
	private static final Map<String, KindSpec> KINDS = buildKinds();

	private CartoSchema() {
	}

	public static Map<String, KindSpec> kinds() {
		return KINDS;
	}

	public static KindSpec kind(String name) {
		return name == null ? null : KINDS.get(name.trim().toUpperCase(Locale.ROOT));
	}

	public static Map<String, String> landmarkIcons() {
		return LANDMARK_ICONS;
	}

	public static String symbolForIcon(String iconName) {
		if (iconName == null || iconName.isBlank()) {
			return null;
		}
		return LANDMARK_ICONS.get(iconName.trim().toUpperCase(Locale.ROOT));
	}

	public static Scale parseScale(String raw, List<Violation> violations, String path) {
		if (raw == null || raw.isBlank()) {
			violations
					.add(new Violation(path, "REQUIRED", "scale is required; use COUNTRY, LOCAL, SETTLEMENT or SITE."));
			return null;
		}
		try {
			return Scale.valueOf(raw.trim().toUpperCase(Locale.ROOT));
		} catch (IllegalArgumentException e) {
			violations.add(new Violation(path, "INVALID_ENUM",
					"Unknown scale '" + raw + "'; use COUNTRY, LOCAL, SETTLEMENT or SITE."));
			return null;
		}
	}

	public static Unit parseUnit(String raw, Scale fallbackScale, List<Violation> violations, String path) {
		if (raw == null || raw.isBlank()) {
			return fallbackScale != null ? fallbackScale.defaultUnit() : Unit.MILE;
		}
		try {
			return Unit.valueOf(raw.trim().toUpperCase(Locale.ROOT));
		} catch (IllegalArgumentException e) {
			violations.add(new Violation(path, "INVALID_ENUM",
					"Unknown unit '" + raw + "'; use MILE, YARD, FOOT, KM or METER."));
			return null;
		}
	}

	public static String validatePosition(
		Object raw, String defaultPos, boolean allowInTitle, List<Violation> violations, String path) {
		if (raw == null) {
			return defaultPos;
		}
		if (raw instanceof String s) {
			String norm = s.trim().toUpperCase(Locale.ROOT);
			List<String> legal = allowInTitle ? SCALE_BAR_POSITIONS : POSITIONS;
			if (!legal.contains(norm)) {
				violations.add(new Violation(path, "INVALID_POSITION",
						"Unknown position '" + s + "'; use one of " + legal + " or {\"at\": [x, y]}."));
				return defaultPos;
			}
			return norm;
		}
		if (raw instanceof Map<?, ?> m) {
			Object at = m.get("at");
			if (!(at instanceof List<?> pt) || pt.size() != 2 || !(pt.get(0) instanceof Number)
					|| !(pt.get(1) instanceof Number)) {
				violations.add(new Violation(path, "INVALID_POSITION",
						"Object position must be {\"at\": [x, y]} with two finite numbers."));
				return defaultPos;
			}
			double x = ((Number) pt.get(0)).doubleValue();
			double y = ((Number) pt.get(1)).doubleValue();
			if (!Double.isFinite(x) || !Double.isFinite(y)) {
				violations.add(new Violation(path, "INVALID_POSITION", "Position coordinates must be finite."));
				return defaultPos;
			}
			Map<String, Object> norm = new LinkedHashMap<>();
			norm.put("at", List.of(x, y));
			return Json.write(norm);
		}
		violations.add(new Violation(path, "INVALID_POSITION", "Position must be a token ("
				+ (allowInTitle ? SCALE_BAR_POSITIONS : POSITIONS) + ") or {\"at\": [x, y]}."));
		return defaultPos;
	}

	/** Top-k closest known kinds by Levenshtein edit distance. */
	public static List<String> nearestKinds(String raw, int limit) {
		String query = raw == null ? "" : raw.trim().toUpperCase(Locale.ROOT);
		List<String> all = new ArrayList<>(KINDS.keySet());
		all.sort(Comparator.comparingInt((String k) -> levenshtein(query, k)).thenComparing(Comparator.naturalOrder()));
		return all.subList(0, Math.min(limit, all.size()));
	}

	public static int levenshtein(String a, String b) {
		int m = a.length();
		int n = b.length();
		int[] prev = new int[n + 1];
		int[] curr = new int[n + 1];
		for (int j = 0; j <= n; j++) {
			prev[j] = j;
		}
		for (int i = 1; i <= m; i++) {
			curr[0] = i;
			char ca = a.charAt(i - 1);
			for (int j = 1; j <= n; j++) {
				int cost = ca == b.charAt(j - 1) ? 0 : 1;
				curr[j] = Math.min(Math.min(curr[j - 1] + 1, prev[j] + 1), prev[j - 1] + cost);
			}
			int[] tmp = prev;
			prev = curr;
			curr = tmp;
		}
		return prev[n];
	}

	/** Compact schema overview guaranteed well under 4,000 characters. */
	public static Map<String, Object> overview() {
		var out = new LinkedHashMap<String, Object>();
		out.put("renderer", "vector-1");
		out.put("style", "atlas-1");
		out.put("scales", List.of("COUNTRY", "LOCAL", "SETTLEMENT", "SITE"));
		out.put("units", List.of("MILE", "YARD", "FOOT", "KM", "METER"));
		out.put("coordinates", "Flat north-up sheet frame (+X east, +Y north, [0,0] at sheet origin) in sheet.unit.");

		var byClass = new LinkedHashMap<String, List<String>>();
		for (KindSpec ks : KINDS.values()) {
			byClass.computeIfAbsent(ks.kindClass().name(), k -> new ArrayList<>()).add(ks.name());
		}
		out.put("kinds", byClass);
		out.put("landmark_icons", new ArrayList<>(LANDMARK_ICONS.keySet()));

		var forms = new LinkedHashMap<String, String>();
		forms.put("at", "[x,y] point (places, crossings, gates)");
		forms.put("via", "[place_key|[x,y],...] ways & sea lanes");
		forms.put("path", "[[x,y],...] coasts, rivers, ridges, walls");
		forms.put("passes", "{source,passes:[place_key,...],mouth} rivers");
		forms.put("outline", "[[x,y],...] areas");
		forms.put("blob", "{center:[x,y],size:[w,h],rotate?} approximate areas");
		forms.put("rect", "{center:[x,y],size:[w,h],rotate?} buildings");
		forms.put("parts", "[{center,size,rotate?},...] multi-wing buildings");
		out.put("geometry_forms", forms);

		out.put("origins", ORIGINS);
		out.put("visibilities", VISIBILITIES);
		out.put("statuses", STATUSES);
		out.put("facts", FACT_TYPES);

		var limits = new LinkedHashMap<String, Object>();
		limits.put("put_max_elements", MAX_PUT_ELEMENTS);
		limits.put("put_max_chars", MAX_PUT_CHARS);
		limits.put("mutation_reply_max_chars", MAX_MUTATION_REPLY_CHARS);
		limits.put("read_page_max_chars", MAX_READ_PAGE_CHARS);
		limits.put("inline_svg_max_bytes", MAX_INLINE_SVG_BYTES);
		out.put("limits", limits);
		out.put("hint", "Call world_map:SCHEMA {kind} for fields, defaults and a worked example of any kind.");
		return out;
	}

	/** Detailed schema and example for one kind. */
	public static Map<String, Object> describeKind(String rawKind) {
		KindSpec ks = kind(rawKind);
		if (ks == null) {
			List<String> near = nearestKinds(rawKind, 3);
			throw RpgException.validation(List.of(new Violation("kind", "UNKNOWN_KIND",
					"Unknown kind '" + rawKind + "'. Nearest known kinds: " + near + ".")));
		}
		var out = new LinkedHashMap<String, Object>();
		out.put("kind", ks.name());
		out.put("class", ks.kindClass().name());
		out.put("summary", ks.summary());
		out.put("geometry_forms", ks.forms().stream().map(GeometryForm::field).toList());
		out.put("default_rank", ks.defaultRank());
		out.put("default_curve", ks.defaultCurve());
		out.put("default_roughen", ks.defaultRoughness());
		out.put("name_required", ks.requiresName());
		if (ks.defaultIcon() != null) {
			out.put("default_icon", ks.defaultIcon());
		}
		var req = new ArrayList<String>();
		req.add("key");
		req.add("kind");
		req.add("origin");
		if (ks.requiresName()) {
			req.add("name (or bound location_ref)");
		}
		req.addAll(ks.requiredFields());
		out.put("required_fields", req);

		var opt = new ArrayList<String>(List.of("name", "short_name", "location_ref", "connection_ref", "sources",
				"rank", "visibility", "facts", "label", "status", "since", "until", "due", "due_label", "replaces",
				"extends", "character", "accept"));
		opt.addAll(ks.optionalFields());
		out.put("optional_fields", opt);
		if (ks.kindClass() == KindClass.PLACE) {
			out.put("landmark_icons", new ArrayList<>(LANDMARK_ICONS.keySet()));
		}
		if ("BUILDING".equals(ks.name())) {
			out.put("uses", BUILDING_USES);
			out.put("plans", BUILDING_PLANS);
			out.put("roofs", ROOFS);
			out.put("roof_styles", ROOF_STYLES);
		} else if ("SHIP".equals(ks.name())) {
			out.put("vessel_types", VESSEL_TYPES);
		} else if ("DISTRICT".equals(ks.name())) {
			out.put("densities", DENSITIES);
			out.put("roofs", ROOFS);
		}
		out.put("example", Json.readMap(ks.exampleJson()));
		return out;
	}

	private static Map<String, String> buildLandmarkIcons() {
		var m = new LinkedHashMap<String, String>();
		m.put("ALTAR", "icon-altar");
		m.put("OBELISK", "icon-obelisk");
		m.put("RUIN", "icon-ruin");
		m.put("TOWER", "icon-tower");
		m.put("CAVE", "icon-cave");
		m.put("SHRINE", "icon-shrine");
		m.put("STANDING_STONES", "icon-stones");
		m.put("BARROW", "icon-barrow");
		m.put("KEEP", "icon-keep");
		m.put("ABBEY", "icon-abbey");
		m.put("LIGHTHOUSE", "icon-lighthouse");
		m.put("SHIPWRECK", "icon-shipwreck");
		m.put("PORTAL", "icon-portal");
		m.put("CAMP", "icon-camp");
		m.put("STATUE", "icon-statue");
		m.put("CRATER", "icon-crater");
		m.put("INN", "icon-inn");
		m.put("VOLCANO", "icon-volcano");
		m.put("OASIS", "icon-oasis");
		m.put("MINE", "icon-mine");
		m.put("PORT", "icon-port");
		return Collections.unmodifiableMap(m);
	}

	private static Map<String, KindSpec> buildKinds() {
		var m = new LinkedHashMap<String, KindSpec>();
		// Places (point)
		List<String> placeOpt = List.of("population", "icon", "clearing", "dials");
		add(m, new KindSpec("CITY", KindClass.PLACE, List.of(GeometryForm.AT), 1, "STRAIGHT", 0.0, true, List.of(),
				placeOpt, null, "Major walled city or regional capital.",
				"{\"key\":\"port-haven\",\"kind\":\"CITY\",\"name\":\"Port Haven\",\"at\":[0,0],\"population\":12000,\"origin\":\"ESTABLISHED\"}"));
		add(m, new KindSpec("TOWN", KindClass.PLACE, List.of(GeometryForm.AT), 2, "STRAIGHT", 0.0, true, List.of(),
				placeOpt, null, "Market town or regional hub.",
				"{\"key\":\"oakhaven\",\"kind\":\"TOWN\",\"name\":\"Oakhaven\",\"at\":[12,-8],\"population\":1800,\"origin\":\"ESTABLISHED\"}"));
		add(m, new KindSpec("VILLAGE", KindClass.PLACE, List.of(GeometryForm.AT), 3, "STRAIGHT", 0.0, true, List.of(),
				placeOpt, null, "Small farming or roadside village.",
				"{\"key\":\"ashford\",\"kind\":\"VILLAGE\",\"name\":\"Ashford\",\"at\":[6,-8],\"population\":240,\"origin\":\"ESTABLISHED\"}"));
		add(m, new KindSpec("HAMLET", KindClass.PLACE, List.of(GeometryForm.AT), 4, "STRAIGHT", 0.0, true, List.of(),
				placeOpt, null, "Tiny cluster of cottages or farmsteads.",
				"{\"key\":\"rushmere\",\"kind\":\"HAMLET\",\"name\":\"Rushmere\",\"at\":[-4,-11],\"population\":45,\"origin\":\"ASSUMED\"}"));
		add(m, new KindSpec("MANOR", KindClass.PLACE, List.of(GeometryForm.AT), 3, "STRAIGHT", 0.0, true, List.of(),
				placeOpt, null, "Landed estate or manor house.",
				"{\"key\":\"thornwood\",\"kind\":\"MANOR\",\"name\":\"Thornwood Hall\",\"at\":[0,0],\"rank\":1,\"origin\":\"ESTABLISHED\"}"));
		add(m, new KindSpec("CASTLE", KindClass.PLACE, List.of(GeometryForm.AT), 2, "STRAIGHT", 0.0, true, List.of(),
				placeOpt, "KEEP", "Fortified keep, citadel or castle.",
				"{\"key\":\"highwall-keep\",\"kind\":\"CASTLE\",\"name\":\"Highwall Keep\",\"at\":[28,-6],\"origin\":\"ESTABLISHED\"}"));
		add(m, new KindSpec("ABBEY", KindClass.PLACE, List.of(GeometryForm.AT), 3, "STRAIGHT", 0.0, true, List.of(),
				placeOpt, "ABBEY", "Monastery, abbey or priory.",
				"{\"key\":\"st-orins\",\"kind\":\"ABBEY\",\"name\":\"St. Orin's Abbey\",\"at\":[20,4],\"origin\":\"ESTABLISHED\"}"));
		add(m, new KindSpec("INN", KindClass.PLACE, List.of(GeometryForm.AT), 4, "STRAIGHT", 0.0, true, List.of(),
				placeOpt, "INN", "Roadside coaching inn, tavern or waystation.",
				"{\"key\":\"red-lantern\",\"kind\":\"INN\",\"name\":\"The Red Lantern Inn\",\"at\":[18,-9],\"origin\":\"ESTABLISHED\"}"));
		add(m, new KindSpec("MILL", KindClass.PLACE, List.of(GeometryForm.AT), 4, "STRAIGHT", 0.0, true, List.of(),
				placeOpt, null, "Watermill or windmill.",
				"{\"key\":\"old-mill\",\"kind\":\"MILL\",\"name\":\"Old Mill\",\"at\":[3,-2],\"origin\":\"ASSUMED\"}"));
		add(m, new KindSpec("QUARRY", KindClass.PLACE, List.of(GeometryForm.AT), 4, "STRAIGHT", 0.0, true, List.of(),
				placeOpt, "CAVE", "Stone quarry or mine working.",
				"{\"key\":\"chalk-pit\",\"kind\":\"QUARRY\",\"name\":\"Chalk Quarry\",\"at\":[-12,9],\"origin\":\"ASSUMED\"}"));
		add(m, new KindSpec("RUIN", KindClass.PLACE, List.of(GeometryForm.AT), 4, "STRAIGHT", 0.0, true, List.of(),
				placeOpt, "RUIN", "Ruined fortress, temple or lost settlement.",
				"{\"key\":\"shattered-keep\",\"kind\":\"RUIN\",\"name\":\"Shattered Keep\",\"at\":[32,8],\"origin\":\"ESTABLISHED\"}"));
		add(m, new KindSpec("BARROW", KindClass.PLACE, List.of(GeometryForm.AT), 4, "STRAIGHT", 0.0, true, List.of(),
				placeOpt, "BARROW", "Burial mound or tomb cairn.",
				"{\"key\":\"halrics-barrow\",\"kind\":\"BARROW\",\"name\":\"King Halric's Barrow\",\"at\":[15,6],\"origin\":\"ESTABLISHED\"}"));
		add(m, new KindSpec("STONE", KindClass.PLACE, List.of(GeometryForm.AT), 4, "STRAIGHT", 0.0, true, List.of(),
				placeOpt, "STANDING_STONES", "Standing stones, menhir ring or waystone.",
				"{\"key\":\"whispering-ring\",\"kind\":\"STONE\",\"name\":\"Whispering Ring\",\"at\":[-6,20],\"origin\":\"ESTABLISHED\"}"));
		add(m, new KindSpec("LIGHTHOUSE", KindClass.PLACE, List.of(GeometryForm.AT), 4, "STRAIGHT", 0.0, true,
				List.of(), placeOpt, "LIGHTHOUSE", "Coastal lighthouse or beacon tower.",
				"{\"key\":\"stormwatch\",\"kind\":\"LIGHTHOUSE\",\"name\":\"Stormwatch Light\",\"at\":[-22,-4],\"origin\":\"ESTABLISHED\"}"));
		add(m, new KindSpec("LANDMARK", KindClass.PLACE, List.of(GeometryForm.AT), 4, "STRAIGHT", 0.0, true, List.of(),
				placeOpt, null,
				"Notable D&D site or point of interest; set icon (ALTAR, OBELISK, TOWER, CAVE, SHRINE, PORTAL, CAMP, STATUE, CRATER, SHIPWRECK, INN, VOLCANO, OASIS, MINE, PORT, ...).",
				"{\"key\":\"altar-of-doom\",\"kind\":\"LANDMARK\",\"name\":\"The Altar of Doom\",\"icon\":\"ALTAR\",\"at\":[4,10],\"origin\":\"ESTABLISHED\",\"facts\":[{\"within\":\"elder-wood\"}]}"));

		// Crossings (point)
		List<String> crossReq = List.of("crosses");
		add(m, new KindSpec("FORD", KindClass.CROSSING, List.of(GeometryForm.AT), 4, "STRAIGHT", 0.0, false, crossReq,
				List.of("icon"), null, "Shallow river or stream crossing.",
				"{\"key\":\"old-ford\",\"kind\":\"FORD\",\"name\":\"Old Ford\",\"at\":[2,8],\"crosses\":\"silverstream\",\"origin\":\"ESTABLISHED\"}"));
		add(m, new KindSpec("BRIDGE", KindClass.CROSSING, List.of(GeometryForm.AT), 4, "STRAIGHT", 0.0, false, crossReq,
				List.of("icon"), null, "Bridge carrying a road over water.",
				"{\"key\":\"stone-bridge\",\"kind\":\"BRIDGE\",\"name\":\"Stone Bridge\",\"at\":[12,-8],\"crosses\":\"silverstream\",\"origin\":\"ESTABLISHED\"}"));
		add(m, new KindSpec("FERRY", KindClass.CROSSING, List.of(GeometryForm.AT), 4, "STRAIGHT", 0.0, false, crossReq,
				List.of("icon"), null, "Ferry crossing over a wide river or strait.",
				"{\"key\":\"reed-ferry\",\"kind\":\"FERRY\",\"name\":\"Reed Ferry\",\"at\":[15,-20],\"crosses\":\"silverstream\",\"origin\":\"ESTABLISHED\"}"));
		add(m, new KindSpec("PASS", KindClass.CROSSING, List.of(GeometryForm.AT), 4, "STRAIGHT", 0.0, false, crossReq,
				List.of("icon"), null, "Mountain or ridge pass.",
				"{\"key\":\"high-pass\",\"kind\":\"PASS\",\"name\":\"High Pass\",\"at\":[24,22],\"crosses\":\"grey-crags\",\"origin\":\"ESTABLISHED\"}"));

		// Water
		add(m, new KindSpec("COAST", KindClass.WATER, List.of(GeometryForm.PATH), 1, "SPLINE", 0.15, false,
				List.of("land_has"), List.of("curve", "corners", "roughen"), null,
				"Edge-to-edge coastline separating land (identified by land_has) from sea.",
				"{\"key\":\"west-coast\",\"kind\":\"COAST\",\"land_has\":\"port-haven\",\"path\":[[-20,40],[-18,0],[-22,-40]],\"origin\":\"ESTABLISHED\"}"));
		add(m, new KindSpec("ISLAND", KindClass.WATER, List.of(GeometryForm.OUTLINE, GeometryForm.BLOB), 2, "SPLINE",
				0.14, false, List.of(), List.of("curve", "corners", "roughen"), null,
				"Island landmass rising out of the sea.",
				"{\"key\":\"lantern-isle\",\"kind\":\"ISLAND\",\"name\":\"Lantern Isle\",\"outline\":[[-32,-2],[-26,-2],[-26,-8],[-32,-8]],\"origin\":\"ESTABLISHED\"}"));
		add(m, new KindSpec("LAKE", KindClass.WATER, List.of(GeometryForm.OUTLINE, GeometryForm.BLOB), 2, "SPLINE",
				0.12, false, List.of(), List.of("curve", "corners", "roughen"), null, "Inland lake or mere.",
				"{\"key\":\"silvermere\",\"kind\":\"LAKE\",\"name\":\"Silvermere\",\"blob\":{\"center\":[18,12],\"size\":[8,5]},\"origin\":\"ESTABLISHED\"}"));
		add(m, new KindSpec("RIVER", KindClass.WATER, List.of(GeometryForm.PATH, GeometryForm.PASSES), 2, "SPLINE",
				0.08, false, List.of(), List.of("curve", "corners", "roughen", "source", "mouth", "width"), null,
				"Major river from headwaters to sea, lake, another river or sheet edge.",
				"{\"key\":\"silverstream\",\"kind\":\"RIVER\",\"name\":\"The Silverstream\",\"source\":[4,36],\"passes\":[\"old-ford\",\"thornwood\",\"oakhaven\"],\"mouth\":[16,-28],\"origin\":\"ESTABLISHED\"}"));
		add(m, new KindSpec("STREAM", KindClass.WATER, List.of(GeometryForm.PATH, GeometryForm.PASSES), 4, "SPLINE",
				0.08, false, List.of(), List.of("curve", "corners", "roughen", "source", "mouth", "width"), null,
				"Minor stream or brook (forded anywhere without triggering WAY_OVER_WATER).",
				"{\"key\":\"mill-brook\",\"kind\":\"STREAM\",\"name\":\"Mill Brook\",\"path\":[[4,12],[2,5],[0,0]],\"origin\":\"ASSUMED\"}"));
		add(m, new KindSpec("SEA_LANE", KindClass.WATER, List.of(GeometryForm.VIA, GeometryForm.PATH), 3, "SPLINE", 0.0,
				false, List.of(), List.of("curve", "corners", "roughen", "legs"), null,
				"Dotted maritime shipping route.",
				"{\"key\":\"coast-lane\",\"kind\":\"SEA_LANE\",\"name\":\"Coastwise Lane\",\"via\":[\"port-haven\",[-30,-10],\"south-port\"],\"origin\":\"ASSUMED\"}"));

		// Ways
		List<String> wayOpt = List.of("curve", "corners", "roughen", "legs", "width");
		add(m, new KindSpec("ROAD", KindClass.WAY, List.of(GeometryForm.VIA, GeometryForm.PATH), 2, "SPLINE", 0.06,
				false, List.of(), wayOpt, null, "Maintained road or highway connecting places.",
				"{\"key\":\"high-road\",\"kind\":\"ROAD\",\"name\":\"The High Road\",\"via\":[\"port-haven\",\"ashford\",\"highwall-keep\"],\"origin\":\"ESTABLISHED\"}"));
		add(m, new KindSpec("TRACK", KindClass.WAY, List.of(GeometryForm.VIA, GeometryForm.PATH), 4, "SPLINE", 0.06,
				false, List.of(), wayOpt, null, "Unpaved trail, drovers' track or bridleway.",
				"{\"key\":\"wood-track\",\"kind\":\"TRACK\",\"via\":[\"ashford\",[10,4],\"halrics-barrow\"],\"origin\":\"ASSUMED\"}"));

		// Cover (areas)
		List<String> areaOpt = List.of("curve", "corners", "roughen");
		add(m, new KindSpec("FOREST", KindClass.COVER, List.of(GeometryForm.OUTLINE, GeometryForm.BLOB), 2, "SPLINE",
				0.14, false, List.of(), List.of("curve", "corners", "roughen", "density"), null,
				"Woodland painted with dense overlapping tree brush (parts automatically for landmarks).",
				"{\"key\":\"elder-wood\",\"kind\":\"FOREST\",\"name\":\"Elder Wood\",\"blob\":{\"center\":[4,10],\"size\":[18,14]},\"origin\":\"ESTABLISHED\"}"));
		add(m, new KindSpec("MARSH", KindClass.COVER, List.of(GeometryForm.OUTLINE, GeometryForm.BLOB), 2, "SPLINE",
				0.14, false, List.of(), areaOpt, null, "Fen, bog or coastal wetland with pools and reeds.",
				"{\"key\":\"sedge-fen\",\"kind\":\"MARSH\",\"name\":\"Sedge Fen\",\"blob\":{\"center\":[-4,-12],\"size\":[12,9]},\"origin\":\"ESTABLISHED\"}"));
		add(m, new KindSpec("MOOR", KindClass.COVER, List.of(GeometryForm.OUTLINE, GeometryForm.BLOB), 3, "SPLINE",
				0.12, false, List.of(), areaOpt, null, "Highland or upland moorland with tufts.",
				"{\"key\":\"black-moor\",\"kind\":\"MOOR\",\"name\":\"Black Moor\",\"blob\":{\"center\":[20,18],\"size\":[16,10]},\"origin\":\"ASSUMED\"}"));
		add(m, new KindSpec("HEATH", KindClass.COVER, List.of(GeometryForm.OUTLINE, GeometryForm.BLOB), 3, "SPLINE",
				0.12, false, List.of(), areaOpt, null, "Open scrubby heathland.",
				"{\"key\":\"gorse-heath\",\"kind\":\"HEATH\",\"name\":\"Gorse Heath\",\"blob\":{\"center\":[12,-14],\"size\":[10,8]},\"origin\":\"INVENTED\"}"));
		add(m, new KindSpec("FARMLAND", KindClass.COVER, List.of(GeometryForm.OUTLINE, GeometryForm.BLOB), 3, "SPLINE",
				0.08, false, List.of(), areaOpt, null, "Cultivated fields and valley farmsteads.",
				"{\"key\":\"vale-fields\",\"kind\":\"FARMLAND\",\"blob\":{\"center\":[8,-4],\"size\":[12,8]},\"origin\":\"INVENTED\"}"));
		add(m, new KindSpec("SALT_FLAT", KindClass.COVER, List.of(GeometryForm.OUTLINE, GeometryForm.BLOB), 3, "SPLINE",
				0.10, false, List.of(), areaOpt, null, "Tidal salt flats or alkali pan.",
				"{\"key\":\"salt-flats\",\"kind\":\"SALT_FLAT\",\"name\":\"The Salt Flats\",\"blob\":{\"center\":[16,-22],\"size\":[8,5]},\"origin\":\"ESTABLISHED\"}"));
		add(m, new KindSpec("DESERT", KindClass.COVER, List.of(GeometryForm.OUTLINE, GeometryForm.BLOB), 2, "SPLINE",
				0.12, false, List.of(), areaOpt, null, "Arid sand sea or dune desert with sculpted dune ridges.",
				"{\"key\":\"sun-wastes\",\"kind\":\"DESERT\",\"name\":\"The Sunscorch Wastes\",\"blob\":{\"center\":[12,0],\"size\":[34,24]},\"origin\":\"ESTABLISHED\"}"));
		add(m, new KindSpec("SAVANNAH", KindClass.COVER, List.of(GeometryForm.OUTLINE, GeometryForm.BLOB), 2, "SPLINE",
				0.12, false, List.of(), areaOpt, null,
				"Sun-baked golden dry grasslands dotted with umbrella acacia trees.",
				"{\"key\":\"golden-veldt\",\"kind\":\"SAVANNAH\",\"name\":\"The Golden Veldt\",\"blob\":{\"center\":[6,-8],\"size\":[32,18]},\"origin\":\"ESTABLISHED\"}"));
		add(m, new KindSpec("JUNGLE", KindClass.COVER, List.of(GeometryForm.OUTLINE, GeometryForm.BLOB), 2, "SPLINE",
				0.14, false, List.of(), areaOpt, null,
				"Dense tropical rainforest with layered broadleaf canopy and palms (parts for landmarks).",
				"{\"key\":\"emerald-wild\",\"kind\":\"JUNGLE\",\"name\":\"The Emerald Wild\",\"blob\":{\"center\":[-10,-16],\"size\":[28,20]},\"origin\":\"ESTABLISHED\"}"));
		add(m, new KindSpec("STEPPE", KindClass.COVER, List.of(GeometryForm.OUTLINE, GeometryForm.BLOB), 2, "SPLINE",
				0.12, false, List.of(), areaOpt, null, "Vast windswept dry continental grassland or highland prairie.",
				"{\"key\":\"wind-steppe\",\"kind\":\"STEPPE\",\"name\":\"The Wind Steppe\",\"blob\":{\"center\":[16,14],\"size\":[34,18]},\"origin\":\"ESTABLISHED\"}"));
		add(m, new KindSpec("BADLANDS", KindClass.COVER, List.of(GeometryForm.OUTLINE, GeometryForm.BLOB), 2, "SPLINE",
				0.11, false, List.of(), areaOpt, null, "Arid terracotta mesas, canyon buttes and red-rock spires.",
				"{\"key\":\"red-mesas\",\"kind\":\"BADLANDS\",\"name\":\"The Red Mesas\",\"blob\":{\"center\":[28,2],\"size\":[24,16]},\"origin\":\"ESTABLISHED\"}"));
		add(m, new KindSpec("ASHLAND", KindClass.COVER, List.of(GeometryForm.OUTLINE, GeometryForm.BLOB), 2, "SPLINE",
				0.11, false, List.of(), areaOpt, null,
				"Volcanic ash-plain or blighted scorched waste with basalt crags and fissures.",
				"{\"key\":\"cinder-plain\",\"kind\":\"ASHLAND\",\"name\":\"The Cinder Plain\",\"blob\":{\"center\":[36,-18],\"size\":[20,14]},\"origin\":\"ESTABLISHED\"}"));
		add(m, new KindSpec("TUNDRA", KindClass.COVER, List.of(GeometryForm.OUTLINE, GeometryForm.BLOB), 2, "SPLINE",
				0.13, false, List.of(), areaOpt, null,
				"Subarctic frost-plain or lichen tundra (forests overlapping tundra render snow-dusted pines).",
				"{\"key\":\"white-steppe\",\"kind\":\"TUNDRA\",\"name\":\"The White Steppe\",\"blob\":{\"center\":[0,14],\"size\":[32,20]},\"origin\":\"ESTABLISHED\"}"));
		add(m, new KindSpec("GLACIER", KindClass.COVER, List.of(GeometryForm.OUTLINE, GeometryForm.BLOB), 2, "SPLINE",
				0.10, false, List.of(), areaOpt, null, "Glacial icefield or permanent snowcap with crevasse marks.",
				"{\"key\":\"great-ice\",\"kind\":\"GLACIER\",\"name\":\"The Great Icefield\",\"blob\":{\"center\":[20,24],\"size\":[22,14]},\"origin\":\"ESTABLISHED\"}"));

		// Relief
		add(m, new KindSpec("HILLS", KindClass.RELIEF, List.of(GeometryForm.OUTLINE, GeometryForm.BLOB), 2, "SPLINE",
				0.10, false, List.of(), areaOpt, null, "Rolling hills, downs or foothills.",
				"{\"key\":\"amber-downs\",\"kind\":\"HILLS\",\"name\":\"Amber Downs\",\"blob\":{\"center\":[14,8],\"size\":[16,10]},\"origin\":\"ESTABLISHED\"}"));
		add(m, new KindSpec("MOUNTAINS", KindClass.RELIEF, List.of(GeometryForm.OUTLINE, GeometryForm.BLOB), 2,
				"SPLINE", 0.09, false, List.of(), areaOpt, null, "Craggy mountain range or massif.",
				"{\"key\":\"grey-crags\",\"kind\":\"MOUNTAINS\",\"name\":\"Grey Crags\",\"outline\":[[12,26],[28,28],[32,18],[14,16]],\"origin\":\"ESTABLISHED\"}"));
		add(m, new KindSpec("RIDGE", KindClass.RELIEF, List.of(GeometryForm.PATH), 3, "SPLINE", 0.08, false, List.of(),
				areaOpt, null, "Linear escarpment or watershed ridge.",
				"{\"key\":\"chalk-ridge\",\"kind\":\"RIDGE\",\"name\":\"The Chalk\",\"path\":[[-20,18],[-6,22],[8,24]],\"origin\":\"ESTABLISHED\"}"));
		add(m, new KindSpec("CLIFF", KindClass.RELIEF, List.of(GeometryForm.PATH), 3, "SPLINE", 0.08, false, List.of(),
				areaOpt, null, "Coastal cliff or sheer bluff.",
				"{\"key\":\"white-cliffs\",\"kind\":\"CLIFF\",\"path\":[[-18,12],[-16,4],[-19,-4]],\"origin\":\"ASSUMED\"}"));

		// Name only & political frontiers
		add(m, new KindSpec("REGION", KindClass.NAME_ONLY,
				List.of(GeometryForm.OUTLINE, GeometryForm.BLOB, GeometryForm.AT), 2, "SPLINE", 0.0, true, List.of(),
				List.of("water"), null, "Named region or sea label without terrain fill.",
				"{\"key\":\"western-sea\",\"kind\":\"REGION\",\"name\":\"Western Sea\",\"water\":true,\"at\":[-34,0],\"origin\":\"ESTABLISHED\"}"));
		add(m, new KindSpec("BORDER", KindClass.NAME_ONLY, List.of(GeometryForm.PATH, GeometryForm.OUTLINE), 2,
				"SPLINE", 0.04, false, List.of(), List.of("curve", "corners", "roughen", "color"), null,
				"Political or territorial frontier line (optional color: PLUM, CRIMSON, INDIGO, AMBER, EMERALD).",
				"{\"key\":\"crown-march\",\"kind\":\"BORDER\",\"name\":\"The Crown March\",\"color\":\"PLUM\",\"path\":[[10,36],[18,12],[22,-18]],\"origin\":\"ESTABLISHED\"}"));

		// Town fabric (Phase 2 settlement & site scale)
		add(m, new KindSpec("DISTRICT", KindClass.FABRIC, List.of(GeometryForm.OUTLINE, GeometryForm.BLOB), 2, "SPLINE",
				0.0, false, List.of("density"), List.of("curve", "corners", "roof", "gardens"), null,
				"Built-up urban quarter with procedural houses, courtyard blocks and backyard gardens (optional roof palette & gardens: bool).",
				"{\"key\":\"old-town\",\"kind\":\"DISTRICT\",\"name\":\"Old Town\",\"density\":\"HIGH\",\"roof\":\"SLATE\",\"outline\":[[-120,-80],[120,-80],[120,80],[-120,80]],\"origin\":\"ESTABLISHED\"}"));
		add(m, new KindSpec("STREET", KindClass.FABRIC, List.of(GeometryForm.VIA, GeometryForm.PATH), 3, "SPLINE", 0.0,
				false, List.of(), List.of("curve", "corners", "width"), null, "Town street or lane.",
				"{\"key\":\"high-street\",\"kind\":\"STREET\",\"name\":\"High Street\",\"path\":[[-100,0],[0,4],[100,-2]],\"width\":18,\"origin\":\"ESTABLISHED\"}"));
		add(m, new KindSpec("WALL", KindClass.FABRIC, List.of(GeometryForm.PATH, GeometryForm.OUTLINE), 2, "STRAIGHT",
				0.0, false, List.of(), List.of("curve", "corners", "material", "width", "towers", "closed"), null,
				"Town wall, palisade or manor enclosure (set towers: true for bastion towers).",
				"{\"key\":\"town-wall\",\"kind\":\"WALL\",\"material\":\"STONE\",\"towers\":true,\"outline\":[[-160,-120],[160,-120],[160,120],[-160,120]],\"origin\":\"ESTABLISHED\"}"));
		add(m, new KindSpec("GATE", KindClass.FABRIC, List.of(GeometryForm.AT), 3, "STRAIGHT", 0.0, false,
				List.of("wall"), List.of(), null, "Fortified town gate piercing a WALL.",
				"{\"key\":\"north-gate\",\"kind\":\"GATE\",\"name\":\"North Gate\",\"wall\":\"town-wall\",\"at\":[0,120],\"origin\":\"ESTABLISHED\"}"));
		add(m, new KindSpec("SQUARE", KindClass.FABRIC, List.of(GeometryForm.OUTLINE, GeometryForm.BLOB), 3, "STRAIGHT",
				0.0, false, List.of(), List.of("surface", "curve", "corners", "market_stalls", "fountain"), null,
				"Market square or plaza (surface: COBBLE, PAVED, GRAVEL, EARTH; market_stalls & fountain optional).",
				"{\"key\":\"market-square\",\"kind\":\"SQUARE\",\"name\":\"Market Square\",\"surface\":\"COBBLE\",\"outline\":[[-25,-20],[25,-20],[25,20],[-25,20]],\"origin\":\"ESTABLISHED\"}"));
		add(m, new KindSpec("GREEN", KindClass.FABRIC, List.of(GeometryForm.OUTLINE, GeometryForm.BLOB), 3, "SPLINE",
				0.0, false, List.of(), areaOpt, null, "Village green, common or park.",
				"{\"key\":\"village-green\",\"kind\":\"GREEN\",\"name\":\"The Green\",\"blob\":{\"center\":[0,0],\"size\":[60,40]},\"origin\":\"ESTABLISHED\"}"));
		add(m, new KindSpec("GARDEN", KindClass.FABRIC, List.of(GeometryForm.OUTLINE, GeometryForm.BLOB), 3, "SPLINE",
				0.0, false, List.of(), List.of("curve", "corners", "walled"), null,
				"Formal civic park or botanical garden with gravel walks, central pond/fountain and lush tree canopies.",
				"{\"key\":\"kings-garden\",\"kind\":\"GARDEN\",\"name\":\"King's Garden\",\"walled\":true,\"blob\":{\"center\":[-120,160],\"size\":[90,70]},\"origin\":\"ESTABLISHED\"}"));
		add(m, new KindSpec("CEMETERY", KindClass.FABRIC, List.of(GeometryForm.OUTLINE, GeometryForm.BLOB), 4,
				"STRAIGHT", 0.0, false, List.of(), List.of("curve", "corners", "walled"), null,
				"Churchyard or cemetery with stone headstone rows and dark cypresses.",
				"{\"key\":\"old-kirk-yard\",\"kind\":\"CEMETERY\",\"name\":\"Old Kirkyard\",\"walled\":true,\"outline\":[[140,180],[210,180],[210,230],[140,230]],\"origin\":\"ASSUMED\"}"));
		add(m, new KindSpec("ORCHARD", KindClass.FABRIC, List.of(GeometryForm.OUTLINE, GeometryForm.BLOB), 4,
				"STRAIGHT", 0.0, false, List.of(), List.of("curve", "corners", "walled"), null, "Planted orchard rows.",
				"{\"key\":\"south-orchard\",\"kind\":\"ORCHARD\",\"walled\":true,\"outline\":[[80,-40],[140,-40],[140,-90],[80,-90]],\"origin\":\"ASSUMED\"}"));
		add(m, new KindSpec("YARD", KindClass.FABRIC, List.of(GeometryForm.OUTLINE, GeometryForm.BLOB), 4, "STRAIGHT",
				0.0, false, List.of(), List.of("surface", "curve", "corners"), null,
				"Manor yard, churchyard or garden.",
				"{\"key\":\"stable-yard\",\"kind\":\"YARD\",\"surface\":\"GRAVEL\",\"outline\":[[40,10],[90,10],[90,50],[40,50]],\"origin\":\"ASSUMED\"}"));
		add(m, new KindSpec("PRECINCT", KindClass.FABRIC, List.of(GeometryForm.OUTLINE, GeometryForm.BLOB), 3,
				"STRAIGHT", 0.0, false, List.of(), List.of("surface", "curve", "corners", "walled"), null,
				"Cathedral close, castle bailey or walled precinct.",
				"{\"key\":\"abbey-close\",\"kind\":\"PRECINCT\",\"name\":\"Abbey Close\",\"walled\":true,\"outline\":[[-60,20],[10,20],[10,80],[-60,80]],\"origin\":\"ESTABLISHED\"}"));
		add(m, new KindSpec("FIELD", KindClass.FABRIC, List.of(GeometryForm.OUTLINE, GeometryForm.BLOB), 4, "STRAIGHT",
				0.0, false, List.of(), List.of("curve", "corners"), null,
				"Plowed field or paddock at settlement/site scale.",
				"{\"key\":\"west-field\",\"kind\":\"FIELD\",\"outline\":[[-220,-60],[-140,-60],[-140,40],[-220,40]],\"origin\":\"INVENTED\"}"));
		add(m, new KindSpec("PIER", KindClass.FABRIC,
				List.of(GeometryForm.RECT, GeometryForm.OUTLINE, GeometryForm.PATH), 4, "STRAIGHT", 0.0, false,
				List.of(), List.of("width", "ships"), null, "Harbour pier or timber jetty.",
				"{\"key\":\"east-pier\",\"kind\":\"PIER\",\"name\":\"East Pier\",\"rect\":{\"center\":[140,-20],\"size\":[60,12]},\"origin\":\"ASSUMED\"}"));
		add(m, new KindSpec("DOCK", KindClass.FABRIC,
				List.of(GeometryForm.RECT, GeometryForm.OUTLINE, GeometryForm.PATH), 4, "STRAIGHT", 0.0, false,
				List.of(), List.of("width", "ships"), null, "Quayside wharf or slipway.",
				"{\"key\":\"fish-wharf\",\"kind\":\"DOCK\",\"name\":\"Fish Wharf\",\"rect\":{\"center\":[110,-40],\"size\":[45,16]},\"origin\":\"ASSUMED\"}"));
		add(m, new KindSpec("SHIP", KindClass.FABRIC, List.of(GeometryForm.AT), 3, "STRAIGHT", 0.0, false, List.of(),
				List.of("vessel", "rotate", "length"), null,
				"World-scaled sailing vessel, warship or barge (vessel: CARRACK, GALLEY, SLOOP, BARGE).",
				"{\"key\":\"flagship\",\"kind\":\"SHIP\",\"name\":\"The Sea Swallow\",\"vessel\":\"CARRACK\",\"at\":[-80,-340],\"rotate\":-25,\"origin\":\"ESTABLISHED\"}"));
		add(m, new KindSpec("FOUNTAIN", KindClass.FABRIC, List.of(GeometryForm.AT), 4, "STRAIGHT", 0.0, false,
				List.of(), List.of("scale"), null, "Circular stone plaza fountain or well.",
				"{\"key\":\"lion-fountain\",\"kind\":\"FOUNTAIN\",\"name\":\"Lion Fountain\",\"at\":[-12,85],\"origin\":\"ASSUMED\"}"));
		add(m, new KindSpec("MONUMENT", KindClass.FABRIC, List.of(GeometryForm.AT), 4, "STRAIGHT", 0.0, false,
				List.of(), List.of("scale"), null, "Plaza statue plinth, obelisk or memorial monument.",
				"{\"key\":\"founders-pillar\",\"kind\":\"MONUMENT\",\"name\":\"Founder's Pillar\",\"at\":[-10,10],\"origin\":\"ASSUMED\"}"));

		// Building (Phase 2 — accepts explicit rect/parts/outline OR point `at` auto-expanded via architectural templates)
		add(m, new KindSpec("BUILDING", KindClass.BUILDING,
				List.of(GeometryForm.RECT, GeometryForm.PARTS, GeometryForm.OUTLINE, GeometryForm.AT), 3, "STRAIGHT",
				0.0, false, List.of("use"),
				List.of("plan", "scale", "roof", "roof_style", "walls", "faces", "height", "rotate"), null,
				"Named or pinned building with real-world footprint (`at` + `use` auto-expands into canonical multi-wing/shaped plans).",
				"{\"key\":\"st-judes\",\"kind\":\"BUILDING\",\"use\":\"CHURCH\",\"name\":\"St. Jude's\",\"at\":[195,225],\"rotate\":-12,\"origin\":\"ESTABLISHED\"}"));

		return Collections.unmodifiableMap(m);
	}

	private static void add(Map<String, KindSpec> m, KindSpec spec) {
		m.put(spec.name(), spec);
	}

	/** Helper for checking which geometry form(s) appear in an element payload. */
	public static List<GeometryForm> detectGeometryForms(Map<String, Object> elem) {
		var found = new ArrayList<GeometryForm>();
		for (GeometryForm f : GeometryForm.values()) {
			if (elem.containsKey(f.field()) && elem.get(f.field()) != null) {
				found.add(f);
			}
		}
		return found;
	}

	/** Checks whether an element key matches clean slug rules. */
	public static boolean isValidKey(String key) {
		if (key == null || key.isBlank() || key.length() > 80) {
			return false;
		}
		for (int i = 0; i < key.length(); i++) {
			char c = key.charAt(i);
			boolean ok = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9') || c == '-'
					|| c == '_' || c == '.' || c == ':';
			if (!ok) {
				return false;
			}
		}
		return true;
	}

	public static Set<String> knownKindNames() {
		return Collections.unmodifiableSet(new LinkedHashSet<>(KINDS.keySet()));
	}
}
