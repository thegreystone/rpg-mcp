/*
 * Copyright (C) 2026 Marcus Hirt
 * SPDX-License-Identifier: BSD-3-Clause
 */
package se.hirt.mcp.rpg.maps;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Curated catalog of general tabletop props, material finishes, prop variants, lighting presets and
 * interior layout archetypes shared by authoring guidance, validation and deterministic vector
 * top-down rendering.
 */
public final class MapPropCatalog {

	public record PropSpec(String id, String category, double defaultWidthFt, double defaultHeightFt, boolean flat,
			boolean decorativeDefault, double lightRadiusFt, int lightColor, String description, List<String> aliases,
			List<String> variants) {
		public PropSpec(String id, String category, double defaultWidthFt, double defaultHeightFt, boolean flat,
				boolean decorativeDefault, double lightRadiusFt, int lightColor, String description,
				List<String> aliases) {
			this(id, category, defaultWidthFt, defaultHeightFt, flat, decorativeDefault, lightRadiusFt, lightColor,
					description, aliases, List.of());
		}
	}

	public record LightPreset(String id, double defaultRadiusFt, int color, double intensity, String description) {
	}

	private static final Map<String, PropSpec> PROPS = buildProps();
	private static final Map<String, String> ALIASES = buildAliases(PROPS);
	private static final Map<String, LightPreset> LIGHTS = buildLights();
	private static final List<String> MATERIALS = List.of("STONE", "ROUGH_STONE", "DAMP_STONE", "COBBLESTONE",
			"DECORATIVE_TILE", "MARBLE", "GRANITE", "SANDSTONE", "BASALT", "OBSIDIAN", "WOOD", "OAK", "MAHOGANY",
			"WALNUT", "DARK_WOOD", "SPRUCE", "PINE", "WEATHERED_WOOD", "EBONY", "CARPET", "EARTH", "MUD", "SAND",
			"GRASS", "FOREST", "JUNGLE", "SAVANNAH", "STEPPE", "MARSH", "MOOR", "HEATH", "DESERT", "BADLANDS",
			"ASHLAND", "TUNDRA", "GLACIER", "WATER", "ICE", "SNOW", "VOID");

	private MapPropCatalog() {
	}

	public static PropSpec prop(String id) {
		if (id == null || id.isBlank()) {
			return null;
		}
		String normalized = normalize(id);
		PropSpec direct = PROPS.get(normalized);
		if (direct != null) {
			return direct;
		}
		String aliased = ALIASES.get(normalized);
		return aliased == null ? null : PROPS.get(aliased);
	}

	/**
	 * Resolve a prop specification from explicit visual fields or natural naming fallbacks.
	 * <p>
	 * Structural identity fields ({@code prop}, {@code kind}, {@code name}, {@code key}) are
	 * checked first using whole-word token matching; {@code label} is consulted only when neither
	 * {@code prop} nor {@code name} is provided so lore captions (e.g. a deeds press labelled with
	 * {@code "Hearth"}) never hijack an object into an unrelated light-emitting fixture.
	 */
	public static PropSpec resolve(Map<String, Object> item) {
		if (item == null) {
			return null;
		}
		for (String field : List.of("prop", "kind")) {
			Object raw = item.get(field);
			if (raw != null) {
				PropSpec match = prop(raw.toString());
				if (match != null) {
					return match;
				}
			}
		}
		PropSpec primary = matchNaturalProp(joinFields(item, "prop", "kind", "name", "key"));
		if (primary != null) {
			return primary;
		}
		if (isBlankField(item, "prop") && isBlankField(item, "name")) {
			return matchNaturalProp(joinFields(item, "label"));
		}
		return null;
	}

	private static PropSpec matchNaturalProp(String text) {
		if (text.isBlank()) {
			return null;
		}
		List<String> words = wordTokens(text);
		if (words.isEmpty()) {
			return null;
		}
		if (hasAnyWord(words, "chimney", "flue")) {
			return PROPS.get("chimney_flue");
		}
		if (hasAnyWord(words, "privy", "outhouse", "latrine", "garderobe")) {
			return PROPS.get("privy");
		}
		if (hasAnyWord(words, "trapdoor") || hasSequence(words, "trap", "door") || hasSequence(words, "cellar", "hatch")
				|| hasSequence(words, "floor", "hatch")) {
			return PROPS.get("trapdoor");
		}
		if (hasAnyWord(words, "trap", "tripwire") || hasSequence(words, "pressure", "plate")) {
			return PROPS.get("trap_plate");
		}
		if (hasAnyWord(words, "window", "casement", "shutter")) {
			return PROPS.get("window");
		}
		if (hasAnyWord(words, "chandelier") || hasSequence(words, "hanging", "wheel")
				|| hasSequence(words, "candle", "wheel")) {
			return PROPS.get("chandelier");
		}
		if (hasWord(words, "spiral") && (hasWord(words, "stair") || hasWord(words, "stairs"))) {
			return PROPS.get("stairs_spiral");
		}
		if (hasWord(words, "stage") || hasSequence(words, "bard", "platform")
				|| hasSequence(words, "musician", "platform")) {
			return PROPS.get("stage");
		}
		if (hasAnyWord(words, "wardrobe", "armoire", "cupboard", "dresser", "press")) {
			return PROPS.get("wardrobe");
		}
		if (hasAnyWord(words, "bookshelf", "bookcase", "shelf", "shelves", "cabinet", "apothecary")) {
			return PROPS.get("bookshelf");
		}
		if (hasAnyWord(words, "chest", "strongbox", "coffer", "trunk")) {
			return PROPS.get("chest");
		}
		if (hasAnyWord(words, "washstand", "washbasin") || hasSequence(words, "wash", "basin")) {
			return PROPS.get("washstand");
		}
		if (hasAnyWord(words, "desk", "lectern") || hasSequence(words, "writing", "table")) {
			return PROPS.get("desk");
		}
		if (hasAnyWord(words, "stable", "manger") || hasSequence(words, "horse", "stall")) {
			return PROPS.get("stable_stall");
		}
		if (hasAnyWord(words, "hay", "fodder") || hasSequence(words, "straw", "bale")) {
			return PROPS.get("hay_bale");
		}
		if (hasWord(words, "trough") || hasSequence(words, "horse", "water")) {
			return PROPS.get("trough");
		}
		if (hasAnyWord(words, "woodpile", "firewood") || hasSequence(words, "log", "stack")) {
			return PROPS.get("woodpile");
		}
		if (hasAnyWord(words, "rowboat", "skiff", "dinghy", "boat")) {
			return PROPS.get("rowboat");
		}
		if (hasWord(words, "round") && hasAnyWord(words, "table", "tables")) {
			return PROPS.get("table_round");
		}
		if (hasWord(words, "bar") || hasWord(words, "counter")) {
			return PROPS.get("bar_counter");
		}
		if (hasAnyWord(words, "table", "tables", "workbench")) {
			return PROPS.get("table_rect");
		}
		if (hasAnyWord(words, "stool", "stools")) {
			return PROPS.get("stool");
		}
		if (hasAnyWord(words, "bench", "benches", "pew", "pews")) {
			return PROPS.get("bench");
		}
		if (hasAnyWord(words, "chair", "chairs", "armchair", "throne")) {
			return PROPS.get("chair");
		}
		if (hasAnyWord(words, "hearth", "fireplace", "stove", "oven")) {
			return PROPS.get("hearth");
		}
		if (hasAnyWord(words, "campfire", "bonfire", "firepit")) {
			return PROPS.get("campfire");
		}
		if (hasWord(words, "brazier") || hasSequence(words, "fire", "bowl")) {
			return PROPS.get("brazier");
		}
		if (hasAnyWord(words, "torch", "sconce")) {
			return PROPS.get("torch_sconce");
		}
		if (hasAnyWord(words, "lantern", "candle", "lamp")) {
			return PROPS.get("lantern");
		}
		if (hasAnyWord(words, "barrel", "barrels", "cask", "casks", "keg", "kegs")) {
			return PROPS.get("barrel");
		}
		if (hasAnyWord(words, "crate", "crates", "box", "boxes")) {
			return PROPS.get("crate");
		}
		if (hasAnyWord(words, "bed", "beds", "cot", "cots", "bunk", "bunks")) {
			return PROPS.get("bed");
		}
		if (hasWord(words, "runner")) {
			return PROPS.get("carpet_runner");
		}
		if (hasAnyWord(words, "rug", "carpet", "pelt", "bearskin", "wolfskin")) {
			return PROPS.get("rug");
		}
		if (hasAnyWord(words, "altar", "shrine", "dais")) {
			return PROPS.get("altar");
		}
		if (hasAnyWord(words, "sarcophagus", "tomb", "coffin")) {
			return PROPS.get("sarcophagus");
		}
		if (hasWord(words, "well")) {
			return PROPS.get("well");
		}
		if (hasAnyWord(words, "fountain", "basin")) {
			return PROPS.get("fountain");
		}
		if (hasAnyWord(words, "statue", "idol")) {
			return PROPS.get("statue");
		}
		if (hasAnyWord(words, "column", "pillar")) {
			return hasWord(words, "square") ? PROPS.get("pillar_square") : PROPS.get("pillar_round");
		}
		if (hasAnyWord(words, "rubble", "debris", "rocks")) {
			return PROPS.get("rubble");
		}
		if (hasAnyWord(words, "pit", "chasm", "shaft")) {
			return PROPS.get("pit");
		}
		if (hasAnyWord(words, "weapon", "weapons", "rack", "armory")) {
			return PROPS.get("weapon_rack");
		}
		if (hasAnyWord(words, "anvil", "forge")) {
			return PROPS.get("anvil");
		}
		if (hasAnyWord(words, "cauldron", "kettle")) {
			return PROPS.get("cauldron");
		}
		if (hasAnyWord(words, "pine", "spruce", "fir", "conifer")) {
			return PROPS.get("pine_tree");
		}
		if (hasAnyWord(words, "stump", "stumps")) {
			return PROPS.get("stump");
		}
		if (hasAnyWord(words, "tree", "trees", "oak", "willow", "palm")) {
			return PROPS.get("tree");
		}
		if (hasAnyWord(words, "bush", "bushes", "shrub", "hedge", "bramble")) {
			return PROPS.get("bush");
		}
		if (hasAnyWord(words, "boulder", "boulders", "rock") || hasSequence(words, "stone", "pile")) {
			return PROPS.get("boulder");
		}
		if (hasAnyWord(words, "wagon", "cart", "carriage")) {
			return PROPS.get("wagon");
		}
		if (hasAnyWord(words, "tent", "pavilion")) {
			return PROPS.get("tent");
		}
		if (hasAnyWord(words, "puddle", "pool")) {
			return PROPS.get("puddle");
		}
		if (hasAnyWord(words, "crack", "cracks", "fissure")) {
			return PROPS.get("cracks");
		}
		if (hasAnyWord(words, "scorch", "burn", "ash")) {
			return PROPS.get("scorch_mark");
		}
		if (hasAnyWord(words, "blood", "bloodstain")) {
			return PROPS.get("bloodstain");
		}
		if (hasAnyWord(words, "banner", "banners", "flag", "tapestry")) {
			return PROPS.get("banner");
		}
		return null;
	}

	/**
	 * Resolves the optional visual {@code variant} (e.g. {@code ORNATE}, {@code FUR},
	 * {@code COVERED}, {@code COOKING}, {@code CANOPY}, {@code SNOWY}, {@code PALM}, {@code DEAD})
	 * from the explicit {@code variant} field or natural naming cues.
	 */
	public static String resolveVariant(Map<String, Object> item) {
		if (item == null) {
			return "";
		}
		Object explicit = item.get("variant");
		if (explicit != null && !explicit.toString().isBlank()) {
			return normalize(explicit.toString()).toUpperCase(Locale.ROOT);
		}
		String state = String.valueOf(item.getOrDefault("state", "")).toUpperCase(Locale.ROOT);
		if ("DESTROYED".equals(state) || "BROKEN".equals(state)) {
			return "BROKEN";
		}
		String text = combinedHints(item);
		if (text.contains("bearskin") || text.contains("wolfskin") || text.contains("pelt") || text.contains("fur")) {
			return "FUR";
		}
		if (text.contains("tattered") || text.contains("frayed") || text.contains("worn")) {
			return "TATTERED";
		}
		if (text.contains("canopy") || text.contains("four poster") || text.contains("four-poster")) {
			return "CANOPY";
		}
		if (text.contains("double bed")) {
			return "DOUBLE";
		}
		if (text.contains("cot") || text.contains("pallet") || text.contains("bunk")) {
			return "COT";
		}
		if (text.contains("cooking") || text.contains("kitchen") || text.contains("stove") || text.contains("oven")) {
			return "COOKING";
		}
		if (text.contains("forge")) {
			return "FORGE";
		}
		if (text.contains("feast") || text.contains("banquet")) {
			return "FEAST";
		}
		if (text.contains("study") || text.contains("ledger") || text.contains("writing")) {
			return "STUDY";
		}
		if (text.contains("overturned") || text.contains("broken") || text.contains("smashed")
				|| text.contains("shattered")) {
			return "BROKEN";
		}
		if (text.contains("throne")) {
			return "THRONE";
		}
		if (text.contains("cushioned") || text.contains("upholstered") || text.contains("armchair")) {
			return "CUSHIONED";
		}
		if (text.contains("apothecary") || text.contains("alchemy") || text.contains("potion")) {
			return "APOTHECARY";
		}
		if (text.contains("scroll")) {
			return "SCROLLS";
		}
		if (text.contains("sparse") || text.contains("empty") || text.contains("dusty")) {
			return "SPARSE";
		}
		if (text.contains("strongbox") || text.contains("iron chest") || text.contains("safe")) {
			return "STRONGBOX";
		}
		if (text.contains("covered") || text.contains("canvas wagon")) {
			return "COVERED";
		}
		if (text.contains("pavilion")) {
			return "PAVILION";
		}
		if (text.contains("lean-to") || text.contains("lean to")) {
			return "LEAN_TO";
		}
		if (text.contains("snowy") || text.contains("frosted") || text.contains("winter")) {
			return "SNOWY";
		}
		if (text.contains("autumn") || text.contains("fall ") || text.contains("golden oak")) {
			return "AUTUMN";
		}
		if (text.contains("willow")) {
			return "WILLOW";
		}
		if (text.contains("palm")) {
			return "PALM";
		}
		if (text.contains("dead") || text.contains("gnarled") || text.contains("withered")
				|| text.contains("blighted")) {
			return "DEAD";
		}
		if (text.contains("blood")) {
			return "BLOOD";
		}
		if (text.contains("arcane") || text.contains("rune") || text.contains("magical")) {
			return "ARCANE";
		}
		if (text.contains("ornate") || text.contains("gilded") || text.contains("noble") || text.contains("carved")
				|| text.contains("luxury")) {
			return "ORNATE";
		}
		if (text.contains("rustic") || text.contains("rough") || text.contains("crude")) {
			return "RUSTIC";
		}
		return "";
	}

	/**
	 * Resolves a named surface finish (wood, stone or fabric) from {@code material},
	 * {@code finish}, {@code tint} or natural-language cues in {@code prop}/{@code name} (e.g.
	 * {@code "mahogany table"} -> {@code "MAHOGANY"}, {@code "spruce bench"} -> {@code "SPRUCE"}).
	 */
	public static String resolveFinish(Map<String, Object> item) {
		if (item == null) {
			return "";
		}
		for (String field : List.of("finish", "material", "tint")) {
			Object raw = item.get(field);
			if (raw != null && !raw.toString().isBlank()) {
				String norm = normalize(raw.toString()).toUpperCase(Locale.ROOT);
				if (isKnownFinish(norm)) {
					return norm;
				}
			}
		}
		String text = combinedHints(item);
		if (text.contains("mahogany")) {
			return "MAHOGANY";
		}
		if (text.contains("walnut")) {
			return "WALNUT";
		}
		if (text.contains("ebony") || text.contains("lacquered")) {
			return "EBONY";
		}
		if (text.contains("spruce")) {
			return "SPRUCE";
		}
		if (text.contains("birch")) {
			return "BIRCH";
		}
		if (text.contains("pine") && !text.contains("pine tree") && !text.contains("pine_tree")) {
			return "PINE";
		}
		if (text.contains("driftwood") || text.contains("weathered")) {
			return "WEATHERED_WOOD";
		}
		if (text.contains("oak") && !text.contains("oak tree") && !text.contains("oak_tree")) {
			return "OAK";
		}
		if (text.contains("marble")) {
			return "MARBLE";
		}
		if (text.contains("obsidian")) {
			return "OBSIDIAN";
		}
		if (text.contains("basalt")) {
			return "BASALT";
		}
		if (text.contains("sandstone")) {
			return "SANDSTONE";
		}
		if (text.contains("granite")) {
			return "GRANITE";
		}
		return "";
	}

	private static boolean isKnownFinish(String norm) {
		return switch (norm) {
		case "OAK", "MAHOGANY", "WALNUT", "DARK_WOOD", "SPRUCE", "PINE", "BIRCH", "WEATHERED_WOOD", "DRIFTWOOD",
				"EBONY", "LIMESTONE", "STONE", "GRANITE", "MARBLE", "SANDSTONE", "BASALT", "OBSIDIAN", "DAMP_STONE",
				"ROUGH_STONE" ->
			true;
		default -> false;
		};
	}

	private static String joinFields(Map<String, Object> item, String ... fields) {
		StringBuilder sb = new StringBuilder();
		for (String field : fields) {
			Object raw = item.get(field);
			if (raw != null) {
				String s = raw.toString().trim();
				if (!s.isEmpty()) {
					if (sb.length() > 0) {
						sb.append(' ');
					}
					sb.append(s.toLowerCase(Locale.ROOT));
				}
			}
		}
		return sb.toString();
	}

	private static boolean isBlankField(Map<String, Object> item, String field) {
		Object raw = item.get(field);
		return raw == null || raw.toString().isBlank();
	}

	private static List<String> wordTokens(String text) {
		String[] parts = text.toLowerCase(Locale.ROOT).split("[^a-z0-9]+");
		List<String> out = new ArrayList<>(parts.length);
		for (String p : parts) {
			if (!p.isEmpty()) {
				out.add(p);
			}
		}
		return out;
	}

	private static boolean hasWord(List<String> words, String target) {
		return words.contains(target);
	}

	private static boolean hasAnyWord(List<String> words, String ... targets) {
		for (String target : targets) {
			if (words.contains(target)) {
				return true;
			}
		}
		return false;
	}

	private static boolean hasSequence(List<String> words, String first, String second) {
		for (int i = 0; i + 1 < words.size(); i++) {
			if (words.get(i).equals(first) && words.get(i + 1).equals(second)) {
				return true;
			}
		}
		return false;
	}

	private static String combinedHints(Map<String, Object> item) {
		if (!isBlankField(item, "prop") || !isBlankField(item, "name")) {
			return ' ' + joinFields(item, "prop", "kind", "name", "key");
		}
		return ' ' + joinFields(item, "prop", "kind", "name", "label", "key");
	}

	public static LightPreset lightPreset(String name) {
		if (name == null || name.isBlank()) {
			return LIGHTS.get("TORCH");
		}
		return LIGHTS.getOrDefault(name.trim().toUpperCase(Locale.ROOT), LIGHTS.get("TORCH"));
	}

	public static boolean isLightEmitting(Map<String, Object> item) {
		if (item == null) {
			return false;
		}
		String state = String.valueOf(item.getOrDefault("state", "INTACT")).toUpperCase(Locale.ROOT);
		if ("DESTROYED".equals(state) || "REMOVED".equals(state) || "EXTINGUISHED".equals(state)
				|| "OFF".equals(state)) {
			return false;
		}
		if (item.get("light_radius_ft") instanceof Number n && n.doubleValue() > 0) {
			return true;
		}
		PropSpec spec = resolve(item);
		return spec != null && spec.lightRadiusFt() > 0;
	}

	public static Integer parseColor(Object value) {
		if (value == null) {
			return null;
		}
		String raw = value.toString().trim();
		if (raw.isEmpty()) {
			return null;
		}
		String upper = normalize(raw).toUpperCase(Locale.ROOT);
		Integer named = switch (upper) {
		case "OAK", "WOOD", "WARM_WOOD" -> 0xff9a6e42;
		case "MAHOGANY", "CHERRY" -> 0xff6e3226;
		case "WALNUT", "DARK_WOOD" -> 0xff5a3c24;
		case "EBONY" -> 0xff302825;
		case "SPRUCE", "PINE", "PALE_WOOD", "BIRCH" -> 0xffcaa46e;
		case "WEATHERED_WOOD", "DRIFTWOOD" -> 0xff8d877c;
		case "STONE", "LIMESTONE", "GREY", "GRAY" -> 0xff9d988c;
		case "GRANITE", "DARK_STONE", "SLATE" -> 0xff696c70;
		case "SANDSTONE" -> 0xffc49c68;
		case "BASALT" -> 0xff494b50;
		case "OBSIDIAN" -> 0xff2b2934;
		case "MARBLE", "IVORY", "CREAM", "WHITE", "LINEN" -> 0xffe2dcd0;
		case "BURLAP", "CANVAS" -> 0xffbba882;
		case "IRON", "STEEL" -> 0xff585e66;
		case "SILVER" -> 0xffc6ccd4;
		case "BRASS", "GOLD", "AMBER", "OCHRE" -> 0xffcfa042;
		case "COPPER", "BRONZE" -> 0xffb36c3e;
		case "CRIMSON", "RED", "BURGUNDY" -> 0xff963434;
		case "BLUE", "NAVY", "INDIGO", "ROYAL_BLUE" -> 0xff355780;
		case "GREEN", "EMERALD", "FOREST" -> 0xff3e6b43;
		case "PURPLE", "VIOLET", "PLUM", "ARCANE" -> 0xff7b52ab;
		case "TEAL", "CYAN", "ICE" -> 0xff4b97a8;
		case "WARM", "TORCH", "FIRE", "ORANGE" -> 0xffffa94d;
		case "COOL", "MOONLIGHT" -> 0xff8cb4e8;
		case "SUNLIGHT", "DAYLIGHT" -> 0xffffefc4;
		default -> null;
		};
		if (named != null) {
			return named;
		}
		String hex = raw.startsWith("#") ? raw.substring(1)
				: raw.startsWith("0x") || raw.startsWith("0X") ? raw.substring(2) : raw;
		if (hex.matches("[0-9a-fA-F]{6}")) {
			return 0xff000000 | Integer.parseInt(hex, 16);
		}
		return null;
	}

	/** Compact catalog surfaced through rpg://maps/catalog for AI authoring. */
	public static Map<String, Object> catalog() {
		var propsByCategory = new LinkedHashMap<String, List<Map<String, Object>>>();
		for (PropSpec spec : PROPS.values()) {
			var entry = new LinkedHashMap<String, Object>();
			entry.put("prop", spec.id());
			entry.put("default_size_ft", List.of(spec.defaultWidthFt(), spec.defaultHeightFt()));
			if (spec.flat()) {
				entry.put("flat", true);
			}
			if (spec.lightRadiusFt() > 0) {
				entry.put("light_radius_ft", spec.lightRadiusFt());
			}
			if (!spec.variants().isEmpty()) {
				entry.put("variants", spec.variants());
			}
			entry.put("description", spec.description());
			propsByCategory.computeIfAbsent(spec.category(), ignored -> new ArrayList<>()).add(entry);
		}
		var lightList = new ArrayList<Map<String, Object>>();
		for (LightPreset preset : LIGHTS.values()) {
			lightList.add(Map.of("preset", preset.id(), "default_radius_ft", preset.defaultRadiusFt(), "description",
					preset.description()));
		}
		var materialGroups = new LinkedHashMap<String, List<String>>();
		materialGroups.put("woods",
				List.of("WOOD", "OAK", "MAHOGANY", "WALNUT", "DARK_WOOD", "SPRUCE", "PINE", "WEATHERED_WOOD", "EBONY"));
		materialGroups.put("stones", List.of("STONE", "ROUGH_STONE", "DAMP_STONE", "COBBLESTONE", "DECORATIVE_TILE",
				"MARBLE", "GRANITE", "SANDSTONE", "BASALT", "OBSIDIAN"));
		materialGroups.put("grounds_and_biomes",
				List.of("CARPET", "EARTH", "MUD", "SAND", "GRASS", "FOREST", "JUNGLE", "SAVANNAH", "STEPPE", "MARSH",
						"MOOR", "HEATH", "DESERT", "BADLANDS", "ASHLAND", "TUNDRA", "GLACIER", "WATER", "ICE", "SNOW",
						"VOID"));
		materialGroups.put("textiles_and_metals", List.of("CRIMSON", "ROYAL_BLUE", "EMERALD", "PLUM", "GOLD", "IVORY",
				"BURLAP", "IRON", "BRASS", "COPPER", "SILVER"));

		var archetypes = new LinkedHashMap<String, Object>();
		archetypes.put("inn", Map.of("floors", "1-3 stories above ground (plus optional cellar level -1).",
				"ground_floor",
				"Taproom (WOOD/OAK/SPRUCE floor, bar_counter serving ale/mead with stools, stone hearth + rug, mixed table_round & table_rect with 5 ft aisles, stairs up), connected backroom/kitchen (STONE floor, cooking hearth, prep table, barrels/crates, trapdoor or cellar stairs, back service door), optional private parlor.",
				"upper_floors",
				"Aligned stairwell & chimney, 5 ft+ corridor, mix of private guest bedrooms (bed, chest, washstand/desk, lockable door, exterior window) and bunkroom cots or innkeeper office.",
				"exterior_and_cellar",
				"Optional DAMP_STONE cellar (level -1) with ale/mead casks & crates; for coaching/village inns add cobblestone/earth yard with stable_stall, hay_bale, well/trough, woodpile and privy."));
		archetypes.put("manor_or_shop",
				"Match finishes to wealth (MAHOGANY/MARBLE/CANOPY beds/ORNATE tables/chandelier for noble halls; OAK/SPRUCE/counters/crates/desk for workshops & merchants); always include a rear exit and exterior windows.");
		archetypes.put("crypt_or_dungeon",
				"DAMP_STONE/ROUGH_STONE/DECORATIVE_TILE floors, DARK default with explicit braziers/torches/arcane altar, pillars, sarcophagi, rubble, floor cracks, puddles, and multiple tactical routes.");
		archetypes.put("roadside_camp",
				"Match local world_map biome ground (GRASS/FOREST/DESERT/TUNDRA/ASHLAND/MARSH/etc.), winding road, cover boulders/wagon/trees (OAK/AUTUMN/SNOWY/PALM/DEAD), campfire and tents.");

		var result = new LinkedHashMap<String, Object>();
		result.put("materials", MATERIALS);
		result.put("material_groups", materialGroups);
		result.put("props", propsByCategory);
		result.put("light_presets", lightList);
		result.put("archetypes", archetypes);
		result.put("building_grammars", MapBuildingGrammars.grammars());
		result.put("furnish_kits", MapBuildingGrammars.furnishKits());
		result.put("placement_helpers", Map.of("room_wall_anchor",
				"{room:'key', wall:'NORTH'|'SOUTH'|'EAST'|'WEST', along?:0..1, offset_ft?:N, inset_ft?:N, aisle_ft?:N} snaps flush to the wall, avoids doorways, and auto-sets room-facing rotation_deg (bar_counter defaults to a 4.5 ft bartender aisle).",
				"corner_and_center",
				"{room:'key', corner:'NW'|'NE'|'SW'|'SE'} or {room:'key', anchor:'CENTER', dx_ft?:N, dy_ft?:N}.",
				"relative_to",
				"{relative_to:'otherKey', side?:'FRONT'|'BACK'|'LEFT'|'RIGHT', gap_ft?:N, lateral_ft?:N} places rugs in front of hearths, stools along bars, or chairs at desks.",
				"vertical_cores",
				"Upper rooms support over_room / shell_of (+ optional jetty_ft). Cross-level STAIRS connections auto-align [x,y] across floors; indoor hearths auto-project masonry chimney_flue piers onto upper floors (or pair via stack_with).",
				"room_furnish",
				"Set furnish:'INN_TAPROOM'|'INN_KITCHEN'|'INN_BEDROOM'|'INN_SUITE'|'INN_BUNKROOM'|'STABLE'|... (plus optional wealth:'RUSTIC'|'MODEST'|'WEALTHY') on a room to expand editable keyed furnishings automatically."));
		result.put("prop_options", Map.of("variant",
				"Optional visual variant (e.g. RUSTIC, ORNATE, FEAST, STUDY, BROKEN, COOKING, CANOPY, COT, FUR, COVERED, PAVILION, AUTUMN, SNOWY, PALM, DEAD, APOTHECARY, ARCANE, BLOOD); also inferred from natural prop names.",
				"finish",
				"Optional wood or stone finish (OAK, MAHOGANY, WALNUT, SPRUCE, PINE, WEATHERED_WOOD, EBONY, MARBLE, GRANITE, SANDSTONE, BASALT, OBSIDIAN); also accepted in material or tint.",
				"rotation_deg", "Orientation in degrees (0-360, clockwise from north).", "tint",
				"Optional named tint (OAK, MAHOGANY, SPRUCE, CRIMSON, ROYAL_BLUE, EMERALD, PLUM, GOLD, MARBLE, ARCANE) or #RRGGBB.",
				"seats", "Optional integer chair count on table_round or table_rect (auto-places tucked chairs).",
				"seating", "Optional 'chairs' or 'benches' on table_rect.", "clutter",
				"Optional true to draw small tabletop accents (mugs/plates/parchment)."));
		result.put("layer_guidance", Map.of("objects",
				"Tactical/interactive furnishings with collision, cover, state or canonical loot (bar counters, heavy tables, pillars, chests, boulders, wagons).",
				"decor",
				"Non-blocking visual set dressing that never impedes movement or clutters combat summaries (rugs, tucked chairs, wall sconces, windows, trapdoors, chandeliers, floor cracks, bushes, banners).",
				"lights",
				"Purely visual mood light pools ({key, position_ft:[x,y], level, preset|color, radius_ft, intensity}). Mechanical vision still uses map/room illumination."));
		return result;
	}

	/** Concise tactical brief injected into SCENE/DUNGEON preparations. */
	public static Map<String, Object> tacticalBrief() {
		return Map.of("purpose",
				"Author believable, playable architecture first, then run a final graphics and mood pass with fitting finishes, prop variants and lighting so the map reads clearly and feels alive.",
				"workflow",
				List.of("1. Establish logical rooms (privacy spine: public entry/taproom -> service kitchen/larder/cellar -> upper 5-6 ft corridor -> private bedrooms), doors, aligned multi-floor stairs, lighting level (BRIGHT/DIM/DARK), challenges and loot.",
						"2. Let authoring helpers do coordinate math for you: set room furnish kits (e.g. furnish:'INN_TAPROOM'|'INN_KITCHEN'|'INN_BEDROOM'|'INN_SUITE'|'INN_BUNKROOM'|'INN_OFFICE'|'STABLE'|'SHOPFRONT'|'GREAT_HALL', wealth:'RUSTIC'|'MODEST'|'WEALTHY') or anchor props declaratively with {room, wall:'NORTH'|'SOUTH'|'EAST'|'WEST', along}, {room, corner:'NW'}, or {relative_to:'hearth', side:'FRONT'}.",
						"3. Review architectural_notes / optional_gaps from VALIDATE (unstacked chimneys, facing-into-wall, blocked bar/stall aisles, circulation through kitchen, missing windows) and customize finishes/variants.",
						"4. Call render_map on this preparation:N with audience GM to inspect each floor (upper stories automatically show lower roofs and dimmed courtyards) before calling map_preparation:PUBLISH."),
				"common_props",
				Map.of("interior", List.of(
						"table_rect (variants: RUSTIC|ORNATE|FEAST|STUDY|BROKEN; seating:'chairs'|'benches', seats:N, clutter:true)",
						"table_round (variants: RUSTIC|ORNATE|FEAST|BROKEN; seats:N, clutter:true)",
						"bar_counter (RUSTIC|ORNATE)", "hearth (STONE|COOKING|ORNATE|FORGE)",
						"bed (COT|SINGLE|DOUBLE|CANOPY)", "rug (WOVEN|ORNATE|FUR|TATTERED)",
						"chair (RUSTIC|CUSHIONED|THRONE)", "stool", "bench", "desk", "wardrobe", "washstand",
						"bookshelf (FULL|SPARSE|SCROLLS|APOTHECARY)", "chandelier", "stage", "window", "trapdoor",
						"stairs_spiral", "crate", "barrel", "chest (WOODEN|ORNATE|STRONGBOX)"), "dungeon",
						List.of("pillar_round", "pillar_square", "altar (STONE|ARCANE|BLOOD|SHATTERED)", "brazier",
								"torch_sconce", "lantern", "statue", "fountain", "sarcophagus", "rubble", "pit",
								"weapon_rack", "anvil", "cauldron"),
						"outdoor",
						List.of("tree (OAK|AUTUMN|SNOWY|WILLOW|PALM|DEAD)", "pine_tree (GREEN|SNOWY|DEAD)", "bush",
								"boulder", "stump", "campfire", "tent (RIDGE|PAVILION|LEAN_TO)",
								"wagon (OPEN|COVERED|BROKEN)", "well", "trough", "hay_bale", "stable_stall", "woodpile",
								"rowboat"),
						"ground_detail", List.of("carpet_runner (WOVEN|ORNATE|TATTERED)", "puddle", "cracks",
								"scorch_mark", "bloodstain", "banner", "trap_plate")),
				"catalog_resource", "rpg://maps/catalog");
	}

	public static List<String> materials() {
		return MATERIALS;
	}

	/**
	 * Determines whether a room or zone represents an unroofed outdoor space (yard, street, garden,
	 * balcony, wilderness) rather than an enclosed roofed building interior. Explicit
	 * {@code outdoor} or {@code roofed}/{@code roof} flags always win.
	 */
	public static boolean isOutdoorRoom(Map<String, Object> room) {
		if (room == null) {
			return false;
		}
		if (room.get("outdoor") instanceof Boolean b) {
			return b;
		}
		if (room.get("roofed") instanceof Boolean b) {
			return !b;
		}
		Object roof = room.get("roof");
		if (roof != null && !roof.toString().isBlank()) {
			return "NONE".equalsIgnoreCase(roof.toString().trim()) || "OPEN".equalsIgnoreCase(roof.toString().trim());
		}
		String hints = (String.valueOf(room.getOrDefault("key", "")) + " "
				+ String.valueOf(room.getOrDefault("name", "")) + " " + String.valueOf(room.getOrDefault("kind", "")))
				.toLowerCase(Locale.ROOT);
		// Indoor room head-nouns ("Courtyard Room", "Garden Suite", "Roadside Taproom") are always indoor
		if (hints.contains("room") || hints.contains("chamber") || hints.contains("suite") || hints.contains("parlor")
				|| hints.contains("parlour") || hints.contains("office") || hints.contains("study")
				|| hints.contains("hall") || hints.contains("corridor") || hints.contains("landing")
				|| hints.contains("vestibule") || hints.contains("taproom") || hints.contains("cellar")
				|| hints.contains("vault") || hints.contains("larder") || hints.contains("pantry")
				|| hints.contains("scullery") || hints.contains("privy") || hints.contains("outhouse")
				|| hints.contains("armory") || hints.contains("sanctuary") || hints.contains("nave")
				|| hints.contains("crypt")) {
			return false;
		}
		if (hints.contains("yard") || hints.contains("courtyard") || hints.contains("street") || hints.contains("road")
				|| hints.contains("alley") || hints.contains("garden") || hints.contains("plaza")
				|| hints.contains("square") || hints.contains("paddock") || hints.contains("exterior")
				|| hints.contains("outside") || hints.contains("clearing") || hints.contains("balcony")
				|| hints.contains("terrace") || hints.contains("rooftop") || hints.contains("camp")) {
			return true;
		}
		if (hints.contains("stable") || hints.contains("barn") || hints.contains("shed")
				|| hints.contains("coach house") || hints.contains("coachhouse") || hints.contains("kitchen")) {
			return false;
		}
		String mat = String.valueOf(room.getOrDefault("material", "STONE")).trim().toUpperCase(Locale.ROOT);
		return switch (mat) {
		case "GRASS", "FOREST", "WOODLAND", "JUNGLE", "SAVANNAH", "STEPPE", "MARSH", "SWAMP", "MOOR", "HEATH", "DESERT",
				"BADLANDS", "ASHLAND", "TUNDRA", "GLACIER", "SNOW", "WATER", "SHALLOW_WATER", "LAKE", "ICE" ->
			true;
		default -> false;
		};
	}

	private static String normalize(String raw) {
		return raw.trim().toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "_").replaceAll("^_+|_+$", "");
	}

	private static Map<String, PropSpec> buildProps() {
		var map = new LinkedHashMap<String, PropSpec>();
		add(map, new PropSpec("table_rect", "interior", 6.0, 3.0, false, false, 0, 0,
				"Rectangular wooden table; supports finish (OAK/MAHOGANY/SPRUCE...), variant, seats:N, seating:'chairs'|'benches', clutter:true.",
				List.of("rectangular_wooden_table", "rectangular_table", "wooden_table", "table", "banquet_table",
						"dining_table", "workbench"),
				List.of("RUSTIC", "ORNATE", "FEAST", "STUDY", "BROKEN")));
		add(map, new PropSpec("table_round", "interior", 4.0, 4.0, false, false, 0, 0,
				"Round wooden table; supports finish (OAK/MAHOGANY/SPRUCE...), variant, seats:N and clutter:true.",
				List.of("round_wooden_table", "round_table", "tavern_table", "circular_table"),
				List.of("RUSTIC", "ORNATE", "FEAST", "BROKEN")));
		add(map, new PropSpec("chair", "interior", 2.0, 2.0, false, true, 0, 0,
				"Wooden chair with backrest (orient with rotation_deg).", List.of("wooden_chair", "armchair", "throne"),
				List.of("RUSTIC", "CUSHIONED", "THRONE")));
		add(map, new PropSpec("stool", "interior", 1.5, 1.5, false, true, 0, 0, "Round wooden bar/tavern stool.",
				List.of("wooden_stool", "bar_stool", "barstool")));
		add(map, new PropSpec("bench", "interior", 5.0, 1.5, false, false, 0, 0, "Long wooden bench or pew.",
				List.of("wooden_bench", "pew")));
		add(map, new PropSpec("bar_counter", "interior", 10.0, 3.0, false, false, 0, 0,
				"Heavy timber tavern bar or shop counter serving ale, mead and drinks.",
				List.of("bar", "counter", "tavern_bar", "shop_counter"), List.of("RUSTIC", "ORNATE")));
		add(map, new PropSpec("hearth", "interior", 6.0, 3.0, false, false, 18.0, 0xffff9e44,
				"Stone hearth/fireplace with glowing fire and warm ambient pool.",
				List.of("fireplace", "stone_hearth", "forge_hearth", "cooking_hearth", "kitchen_hearth", "stove"),
				List.of("STONE", "COOKING", "ORNATE", "FORGE")));
		add(map, new PropSpec("bed", "interior", 3.5, 6.5, false, false, 0, 0,
				"Wooden bed with pillow and tinted blanket (COT for bunkrooms, CANOPY/DOUBLE for luxury suites).",
				List.of("cot", "bunk", "double_bed", "canopy_bed"), List.of("COT", "SINGLE", "DOUBLE", "CANOPY")));
		add(map, new PropSpec("desk", "interior", 4.5, 2.5, false, false, 0, 0,
				"Writing desk with open ledger, parchment and inkwell (innkeeper office or study).",
				List.of("writing_desk", "writing_table", "study_desk")));
		add(map, new PropSpec("wardrobe", "interior", 4.0, 2.0, false, false, 0, 0,
				"Timber bedroom wardrobe, deeds/linen press or storage cupboard with paneled doors.",
				List.of("armoire", "cupboard", "dresser", "press", "deeds_press", "linen_press")));
		add(map, new PropSpec("washstand", "interior", 2.5, 1.8, false, true, 0, 0,
				"Guestroom timber stand with ceramic water pitcher and basin.",
				List.of("washbasin", "wash_basin", "basin_stand")));
		add(map, new PropSpec("bookshelf", "interior", 5.0, 1.5, false, false, 0, 0,
				"Timber shelf lined with books, scrolls or apothecary jars.",
				List.of("bookcase", "shelf", "shelves", "cabinet", "apothecary_shelf"),
				List.of("FULL", "SPARSE", "SCROLLS", "APOTHECARY")));
		add(map, new PropSpec("chandelier", "interior", 4.0, 4.0, false, true, 20.0, 0xffffc25e,
				"Overhead wrought-iron or brass candle wheel casting broad warm hall light.",
				List.of("candle_wheel", "hanging_chandelier")));
		add(map, new PropSpec("stage", "interior", 10.0, 6.0, true, true, 0, 0,
				"Raised timber bard/musician performance platform with front step.",
				List.of("bard_stage", "platform", "dais_wood")));
		add(map, new PropSpec("window", "interior", 4.0, 1.0, false, true, 0, 0,
				"Wall-mounted glazed casement window with sill and shutters.",
				List.of("casement", "shuttered_window", "wall_window")));
		add(map, new PropSpec("trapdoor", "interior", 3.5, 3.5, true, true, 0, 0,
				"Floor-mounted plank cellar hatch with iron strap hinges and pull ring.",
				List.of("cellar_hatch", "floor_hatch", "hatch")));
		add(map, new PropSpec("stairs_spiral", "interior", 5.0, 5.0, true, false, 0, 0,
				"Compact circular stone or timber spiral staircase around a central newel post.",
				List.of("spiral_stairs", "spiral_staircase")));
		add(map, new PropSpec("chimney_flue", "interior", 2.5, 2.5, false, false, 0, 0,
				"Masonry chimney stack pier carrying a lower-floor hearth flue up through an upper story.",
				List.of("chimney", "chimney_stack", "flue", "masonry_flue")));
		add(map, new PropSpec("privy", "interior", 3.5, 2.0, false, false, 0, 0,
				"Scrubbed timber privy bench with wooden seat lid and lime bucket.",
				List.of("privy_bench", "outhouse_seat", "latrine", "garderobe")));
		add(map, new PropSpec("rug", "interior", 8.0, 5.0, true, true, 0, 0,
				"Woven floor rug or bearskin/wolfskin hearth pelt.",
				List.of("carpet", "woven_rug", "floor_rug", "bearskin_rug", "fur_rug"),
				List.of("WOVEN", "ORNATE", "FUR", "TATTERED")));
		add(map, new PropSpec("crate", "interior", 3.0, 3.0, false, false, 0, 0, "Cross-braced wooden cargo crate.",
				List.of("wooden_crate", "box", "supply_crate")));
		add(map, new PropSpec("barrel", "interior", 2.5, 2.5, false, false, 0, 0, "Iron-hooped oak ale/mead cask.",
				List.of("cask", "keg", "wooden_barrel", "ale_cask", "mead_cask")));
		add(map, new PropSpec("chest", "interior", 3.0, 2.0, false, false, 0, 0,
				"Iron-banded chest or strongbox (shows OPEN/LOCKED/DESTROYED state).",
				List.of("treasure_chest", "strongbox", "coffer", "wooden_chest", "trunk"),
				List.of("WOODEN", "ORNATE", "STRONGBOX")));

		add(map, new PropSpec("pillar_round", "dungeon", 3.0, 3.0, false, false, 0, 0,
				"Carved cylindrical stone column with drop shadow.", List.of("column", "round_pillar", "pillar")));
		add(map, new PropSpec("pillar_square", "dungeon", 3.0, 3.0, false, false, 0, 0,
				"Hewn square stone pillar with chamfered bevels.", List.of("square_pillar", "stone_pillar")));
		add(map, new PropSpec("altar", "dungeon", 6.0, 3.0, false, false, 0, 0,
				"Stepped stone altar with draped cloth or inscribed sigils.",
				List.of("shrine", "stone_altar", "arcane_altar", "blood_altar"),
				List.of("STONE", "ARCANE", "BLOOD", "SHATTERED")));
		add(map, new PropSpec("brazier", "dungeon", 2.5, 2.5, false, false, 16.0, 0xffff9638,
				"Iron fire brazier with embers and warm glow.", List.of("fire_brazier", "iron_brazier")));
		add(map, new PropSpec("torch_sconce", "dungeon", 1.2, 1.2, false, true, 14.0, 0xffffa648,
				"Mounted torch sconce casting warm firelight.", List.of("torch", "sconce", "wall_torch")));
		add(map, new PropSpec("lantern", "dungeon", 1.2, 1.2, false, true, 12.0, 0xffffcc66,
				"Brass hanging or standing lantern with golden glow.", List.of("lamp", "candle", "candelabra")));
		add(map, new PropSpec("statue", "dungeon", 3.5, 3.5, false, false, 0, 0,
				"Carved stone statue on a square plinth.", List.of("stone_statue", "idol")));
		add(map, new PropSpec("fountain", "dungeon", 6.0, 6.0, false, false, 0, 0,
				"Circular stone water fountain with central tier.", List.of("stone_fountain", "water_basin")));
		add(map, new PropSpec("sarcophagus", "dungeon", 3.5, 7.0, false, false, 0, 0,
				"Carved stone tomb/sarcophagus lid.", List.of("tomb", "coffin")));
		add(map, new PropSpec("rubble", "dungeon", 4.5, 4.0, true, false, 0, 0,
				"Cluster of angular fallen masonry and dust.", List.of("debris", "fallen_stone", "rock_pile")));
		add(map, new PropSpec("pit", "dungeon", 5.0, 5.0, true, false, 0, 0,
				"Recessed dark floor shaft with crumbled stone lip.", List.of("pit_trap", "floor_pit", "shaft")));
		add(map, new PropSpec("weapon_rack", "dungeon", 4.0, 1.5, false, false, 0, 0,
				"Timber rack holding blades and polearms.", List.of("armor_rack", "weapons_rack")));
		add(map, new PropSpec("anvil", "dungeon", 3.0, 2.0, false, false, 0, 0,
				"Iron smithing anvil mounted on a timber block.", List.of("smith_anvil", "forge_anvil")));
		add(map, new PropSpec("cauldron", "dungeon", 2.5, 2.5, false, false, 0, 0,
				"Cast-iron cauldron with tinted bubbling brew.", List.of("kettle", "alchemical_vat")));

		add(map, new PropSpec("tree", "outdoor", 9.0, 9.0, false, false, 0, 0,
				"Broadleaf tree canopy (supports OAK, AUTUMN, SNOWY, WILLOW, PALM, DEAD).",
				List.of("broadleaf_tree", "oak_tree", "forest_tree", "palm_tree", "willow_tree", "dead_tree"),
				List.of("OAK", "AUTUMN", "SNOWY", "WILLOW", "PALM", "DEAD")));
		add(map, new PropSpec("pine_tree", "outdoor", 7.5, 7.5, false, false, 0, 0,
				"Layered evergreen conifer canopy (supports GREEN, SNOWY, DEAD).",
				List.of("pine", "evergreen", "conifer", "snowy_pine"), List.of("GREEN", "SNOWY", "DEAD")));
		add(map, new PropSpec("bush", "outdoor", 4.0, 4.0, false, true, 0, 0,
				"Leafy undergrowth shrub with soft shadow.", List.of("shrub", "hedge", "bramble", "foliage")));
		add(map, new PropSpec("boulder", "outdoor", 4.5, 4.0, false, false, 0, 0,
				"Faceted natural boulder with sunlit ridge and shadow.", List.of("rock", "large_rock", "stone")));
		add(map, new PropSpec("stump", "outdoor", 2.5, 2.5, false, true, 0, 0,
				"Cut tree stump showing bark and growth rings.", List.of("tree_stump", "log")));
		add(map, new PropSpec("campfire", "outdoor", 3.5, 3.5, false, false, 18.0, 0xffff9638,
				"Stone-ringed campfire with charred logs and warm firelight.", List.of("firepit", "bonfire")));
		add(map, new PropSpec("tent", "outdoor", 7.0, 5.0, false, false, 0, 0,
				"Pitched canvas tent (RIDGE A-frame, PAVILION tourney tent, or LEAN_TO tarp).",
				List.of("camp_tent", "pavilion", "lean_to"), List.of("RIDGE", "PAVILION", "LEAN_TO")));
		add(map, new PropSpec("wagon", "outdoor", 10.0, 5.0, false, false, 0, 0,
				"Wooden supply wagon/cart (OPEN bed, COVERED canvas hoops, or BROKEN wreck).",
				List.of("cart", "carriage", "covered_wagon"), List.of("OPEN", "COVERED", "BROKEN")));
		add(map, new PropSpec("well", "outdoor", 4.5, 4.5, false, false, 0, 0,
				"Stone courtyard well with timber roof-beam windlass and bucket.",
				List.of("stone_well", "courtyard_well", "water_well")));
		add(map, new PropSpec("trough", "outdoor", 5.5, 2.0, false, false, 0, 0,
				"Water-filled timber or stone horse watering trough.", List.of("water_trough", "horse_trough")));
		add(map, new PropSpec("hay_bale", "outdoor", 4.0, 3.0, false, false, 0, 0,
				"Bundled golden hay bale or straw pile for stables and barns.",
				List.of("hay", "straw_bale", "haystack")));
		add(map, new PropSpec("stable_stall", "outdoor", 8.0, 6.0, false, false, 0, 0,
				"Timber horse stall partition with straw bedding and feed manger.",
				List.of("horse_stall", "stall", "manger")));
		add(map, new PropSpec("woodpile", "outdoor", 5.0, 2.2, false, true, 0, 0,
				"Stacked split firewood logs beside a hearth or kitchen door.", List.of("firewood", "log_stack")));
		add(map, new PropSpec("rowboat", "outdoor", 11.0, 4.5, false, false, 0, 0,
				"Clinker-built wooden skiff or rowboat with thwarts and oars.", List.of("boat", "skiff", "dinghy")));

		add(map, new PropSpec("carpet_runner", "ground_detail", 10.0, 3.5, true, true, 0, 0,
				"Long woven hall runner with gold edge trim.", List.of("runner", "hall_runner"),
				List.of("WOVEN", "ORNATE", "TATTERED")));
		add(map, new PropSpec("puddle", "ground_detail", 4.0, 3.0, true, true, 0, 0,
				"Irregular reflective ground puddle.", List.of("water_puddle", "spill")));
		add(map, new PropSpec("cracks", "ground_detail", 4.0, 4.0, true, true, 0, 0,
				"Branching floor cracks for aged stone or ruins.", List.of("floor_cracks", "fissure")));
		add(map, new PropSpec("scorch_mark", "ground_detail", 5.0, 5.0, true, true, 0, 0,
				"Charred soot radial mark on floor or ground.", List.of("scorch", "burn_mark", "soot")));
		add(map, new PropSpec("bloodstain", "ground_detail", 3.0, 3.0, true, true, 0, 0, "Organic crimson floor stain.",
				List.of("blood", "splatter")));
		add(map, new PropSpec("banner", "ground_detail", 3.5, 1.5, true, true, 0, 0,
				"Tinted wall or floor heraldic banner.", List.of("tapestry", "flag")));
		add(map, new PropSpec("trap_plate", "ground_detail", 4.0, 4.0, true, false, 0, 0,
				"Visible mechanical pressure plate or floor trap.", List.of("trap", "pressure_plate", "tripwire")));
		return Map.copyOf(map);
	}

	private static void add(Map<String, PropSpec> map, PropSpec spec) {
		map.put(spec.id(), spec);
	}

	private static Map<String, String> buildAliases(Map<String, PropSpec> props) {
		var aliases = new LinkedHashMap<String, String>();
		for (PropSpec spec : props.values()) {
			aliases.put(spec.id(), spec.id());
			for (String alias : spec.aliases()) {
				aliases.put(normalize(alias), spec.id());
			}
		}
		return Map.copyOf(aliases);
	}

	private static Map<String, LightPreset> buildLights() {
		var map = new LinkedHashMap<String, LightPreset>();
		map.put("TORCH", new LightPreset("TORCH", 16.0, 0xffffa648, 0.72, "Warm flickering torchlight."));
		map.put("BRAZIER", new LightPreset("BRAZIER", 18.0, 0xffff9238, 0.78, "Deep orange-amber coal glow."));
		map.put("HEARTH", new LightPreset("HEARTH", 22.0, 0xffff9d42, 0.80, "Broad cozy tavern fireplace warmth."));
		map.put("CHANDELIER",
				new LightPreset("CHANDELIER", 20.0, 0xffffc25e, 0.76, "Overhead hall chandelier candlelight."));
		map.put("CAMPFIRE", new LightPreset("CAMPFIRE", 20.0, 0xffff9236, 0.80, "Outdoor warm orange firelight."));
		map.put("LANTERN", new LightPreset("LANTERN", 14.0, 0xffffcf70, 0.65, "Steady golden brass-lantern pool."));
		map.put("CANDLE", new LightPreset("CANDLE", 7.0, 0xffffd88a, 0.50, "Soft intimate candlelight."));
		map.put("ARCANE", new LightPreset("ARCANE", 14.0, 0xff9b78ff, 0.68, "Eerie violet-blue magical glow."));
		map.put("SUNLIGHT", new LightPreset("SUNLIGHT", 18.0, 0xfffff2cc, 0.55, "Bright window or skylight shaft."));
		map.put("MOONLIGHT", new LightPreset("MOONLIGHT", 18.0, 0xff8cb8ef, 0.45, "Cool silver-blue moonlight wash."));
		return Map.copyOf(map);
	}
}
