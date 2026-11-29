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
import java.util.Objects;

import static se.hirt.mcp.rpg.maps.MapLayoutHelpers.*;

/**
 * Structured architectural grammars (privacy/circulation spines, room proportion dials, scale
 * tiers) and composable room-furnishing kits ({@code furnish}) that expand idempotently into
 * ordinary, editable keyed {@code objects} and {@code decor} on behalf of the GM/narrator model.
 */
public final class MapBuildingGrammars {

	private MapBuildingGrammars() {
	}

	/** Machine-readable architectural grammars surfaced via {@code rpg://maps/catalog}. */
	public static Map<String, Object> grammars() {
		var out = new LinkedHashMap<String, Object>();
		out.put("inn", Map.of("privacy_spine",
				"Street/Road -> Entry/Taproom (public: bar_counter + 4.5 ft server aisle, hearth, dining tables, visible guest stairs) -> Service Spine (Kitchen -> Larder & Cellar stairs -> Rear Yard Door; guests never walk through kitchen) -> Upper 5-6 ft Landing Corridor -> Private Bedrooms / Suite / Bunkroom / Innkeeper Office.",
				"scale_tiers",
				Map.of("VILLAGE_TAVERN",
						"1 floor (or 1 + small loft): Taproom (25x25 ft) + Kitchen/Backroom (15x18 ft) + Innkeeper room + 2 modest guest rooms.",
						"TOWN_INN",
						"2-3 floors + cellar (level -1): Taproom (30x30 ft), Kitchen, Larder, Cellar, 5-6 ft upper corridor, 4-8 bedrooms/suite + Innkeeper office, small rear yard & privy.",
						"COACHING_INN",
						"2-3 floors + cellar + walled courtyard: L- or U-shaped wings around an enclosed COBBLESTONE yard with 10 ft double carriage gate, roofed Stable (side-by-side stalls facing 8-10 ft aisle), well & trough, woodpile by kitchen door, detached privy in far corner."),
				"proportions_and_clearances",
				List.of("Corridors/landings: 5-6 ft wide (<20% of upper floor), never wider than bedrooms.",
						"Bedrooms: single 10x10 to 12x12 ft; double 12x14 ft; suite 15x16 to 18x18 ft; bunkroom ~40 sq ft per cot.",
						"Taproom seating: ~1 table (4-6 seats) per 110-140 sq ft of open floor with 5 ft main walkways.",
						"Working clearances: 4.5-5 ft behind bar_counter with open pass-through end; 8-10 ft aisle in front of stable_stall gates.",
						"Vertical continuity: stack hearths/chimney flues and stairs at matching [x,y] across floors.")));

		out.put("shop_or_artisan", Map.of("privacy_spine",
				"Street Shopfront (public counter + display shelves) -> Back Workshop/Forge/Bakehouse (hearth/forge, workbench/anvil, supply storage, rear yard door) -> Upper Family Flat (stairs from back hall -> parlor + bedrooms).",
				"proportions_and_clearances", List.of("Shopfront 18x18 to 24x20 ft with 4-4.5 ft behind sales counter.",
						"Workshop/Forge 20x20 ft with stone/earth floor, FORGE/COOKING hearth on exterior wall, rear service exit for fuel/deliveries.")));

		out.put("manor_or_townhouse", Map.of("privacy_spine",
				"Entry Vestibule -> Great Hall / Receiving Parlor (semi-public) -> Service Wing (Buttery/Larder, Kitchen, Cellar, servants' stair) -> Upper Solar/Study & Master Bedchambers (private, CANOPY beds, MARBLE washstands, stacked hearths).",
				"proportions_and_clearances", List.of("Vestibule 10x12 ft buffers street from Great Hall (25x35+ ft).",
						"Keep kitchens and servants' stairs buffered from noble parlors via a buttery/pantry passage.")));

		out.put("temple_or_shrine", Map.of("privacy_spine",
				"Forecourt -> Narthex (vestibule) -> Nave (colonnade pillars, central runner, bench pews) -> Sanctuary/Chancel (raised altar, braziers, sacred statue) -> Vestry/Sacristy (locked robes/relics) + Crypt (level -1).",
				"proportions_and_clearances",
				List.of("Central processional aisle >= 8-10 ft wide aligned with the main doors and altar.",
						"Side aisles 5 ft wide outside pillar rows; Vestry connects off Chancel, never blocking the altar.")));

		out.put("guardhouse_or_keep", Map.of("privacy_spine",
				"Sally Port / Double Gate -> Duty Guardroom (desk, hearth, weapon racks) -> Controlled Zone (locked Armory + isolated Holding Cells) -> Upper Barracks & Officer Quarters -> Roof/Parapet.",
				"proportions_and_clearances",
				List.of("Holding cells 8x10 ft with locked doors facing a guard corridor, never with exterior windows at ground level.",
						"Armory locked behind Duty Guardroom, never directly accessible from public entry.")));
		return out;
	}

	/** Summary of supported {@code room.furnish} kits surfaced in {@code rpg://maps/catalog}. */
	public static Map<String, String> furnishKits() {
		var kits = new LinkedHashMap<String, String>();
		kits.put("INN_TAPROOM",
				"Bar counter + 4.5 ft server aisle + casks + stools, stone hearth + rug, chandelier, scaled dining tables with 5 ft aisles, exterior windows.");
		kits.put("INN_KITCHEN",
				"Stone floor, COOKING hearth on exterior wall, prep table with clutter, barrels, crates & exterior window.");
		kits.put("INN_LARDER", "Cool stone pantry with shelves, ale/food barrels and supply crates.");
		kits.put("INN_CELLAR",
				"Damp-stone vault with casks, supply crates, locked chest, lantern and subtle floor details.");
		kits.put("INN_BEDROOM",
				"Private guest room with single bed, locked foot-chest, wardrobe, washstand, rug, lantern & exterior window.");
		kits.put("INN_BEDROOM_DOUBLE",
				"Double guest chamber with double bed, wardrobe, washstand, writing desk + chair, rug & exterior window.");
		kits.put("INN_SUITE",
				"Luxury corner suite with mahogany/marble finishes, canopy bed, stacked hearth + ornate rug, desk, wardrobe, washstand & exterior windows.");
		kits.put("INN_BUNKROOM",
				"Common drovers' bunkroom or barracks with neat rows of cots, footlockers, shared table, lantern & exterior window.");
		kits.put("INN_OFFICE",
				"Innkeeper's counting room with study desk + chair, locked strongbox, ledger bookshelf, rug & window.");
		kits.put("UPPER_CORRIDOR", "Hallway runner along corridor axis plus warm wall sconces/lanterns.");
		kits.put("STABLE",
				"Roofed stable with side-by-side horse stalls facing a clear 8+ ft aisle, hay bales and water barrel.");
		kits.put("PRIVY", "Scrubbed timber privy bench against back wall.");
		kits.put("SHOPFRONT",
				"Merchant shopfront with sales counter + 4 ft aisle, display shelves/tables, crates & street window.");
		kits.put("SMITHY_FORGE",
				"Blacksmith workshop with FORGE hearth, anvil, quench trough/barrel, weapon rack & fuel stack.");
		kits.put("APOTHECARY",
				"Herbalist/alchemist shop with APOTHECARY bottle shelves, counter, study table, cauldron & window.");
		kits.put("GREAT_HALL",
				"Manor/guild hall with ORNATE hearth + fur/ornate rug, FEAST banquet tables, chandelier, stage & banners.");
		kits.put("VESTIBULE",
				"Formal entry hall/foyer with decorative tile/marble floor, central ornate runner, twin corner statues/braziers & overhead lantern/chandelier.");
		kits.put("PARLOR",
				"Noble receiving parlor/salon with marble/ornate hearth, woven rug, cushioned tea table group, walnut bookcase, chandelier & windows.");
		kits.put("DINING_ROOM",
				"Formal state dining room with long mahogany FEAST table + cushioned chairs, ornate rug, sideboard credenza, chandelier & windows.");
		kits.put("STUDY", "Scholar's library/solar with bookshelves, STUDY desk + cushioned chair, rug & window.");
		kits.put("TEMPLE_SANCTUARY",
				"Sacred nave & chancel with central runner, pew benches, raised altar, braziers & optional pillars.");
		kits.put("GUARDROOM", "Watch post duty room with desk, weapon racks, mess table + benches & hearth/brazier.");
		kits.put("ARMORY", "Secured vault lined with weapon racks, supply crates and locked strongbox.");
		kits.put("HOLDING_CELL", "Rough-stone cell with corner cot and weathered floor details.");
		return kits;
	}

	/**
	 * Expands {@code furnish} on any realized room into ordinary, editable keyed {@code objects}
	 * and {@code decor} (marked {@code helper_generated: true} and recorded in
	 * {@code furnished_by_kit} so subsequent {@code REVISE} calls remain idempotent).
	 */
	public static void expandRoomFurnishings(Map<String, Object> proposal) {
		if (proposal == null) {
			return;
		}
		List<Map<String, Object>> rooms = maps(proposal.get("rooms"));
		if (rooms.isEmpty()) {
			return;
		}
		List<Map<String, Object>> objects = new ArrayList<>(maps(proposal.get("objects")));
		List<Map<String, Object>> decor = new ArrayList<>(maps(proposal.get("decor")));
		int defaultLevel = firstLevel(proposal);
		boolean changed = false;

		for (Map<String, Object> room : rooms) {
			String rawKit = str(room.get("furnish")).trim().toUpperCase(Locale.ROOT);
			if (rawKit.isEmpty()) {
				continue;
			}
			boolean refurnish = Boolean.TRUE.equals(room.remove("refurnish"));
			if (!refurnish && rawKit.equalsIgnoreCase(str(room.get("furnished_by_kit")))) {
				continue;
			}
			double[] r = roomRect(proposal, room);
			if (r == null || r[2] < 4.0 || r[3] < 4.0) {
				continue;
			}
			String roomKey = str(room.get("key"));
			int level = intVal(room.get("level"), defaultLevel);
			String wealth = resolveWealth(proposal, room, rawKit);
			String woodFinish = switch (wealth) {
			case "WEALTHY" -> "MAHOGANY";
			case "RUSTIC" -> "SPRUCE";
			default -> "OAK";
			};

			List<String> extWalls = findExteriorWalls(proposal, rooms, room, r, level, defaultLevel);
			List<double[]> avoidZones = collectOpeningsInRoom(proposal, rooms, r, level, defaultLevel);

			KitContext ctx = new KitContext(proposal, rooms, room, roomKey, level, r, wealth, woodFinish, extWalls,
					avoidZones, objects, decor, defaultLevel);
			applyKit(rawKit, ctx);
			room.put("furnished_by_kit", rawKit);
			changed = true;
		}

		if (changed) {
			proposal.put("rooms", rooms);
			proposal.put("objects", objects);
			proposal.put("decor", decor);
		}
	}

	private record KitContext(Map<String, Object> proposal, List<Map<String, Object>> rooms, Map<String, Object> room,
			String roomKey, int level, double[] r, String wealth, String woodFinish, List<String> extWalls,
			List<double[]> avoidZones, List<Map<String, Object>> objects, List<Map<String, Object>> decor,
			int defaultLevel) {

		boolean hasProp(String propId) {
			for (List<Map<String, Object>> list : List.of(objects, decor)) {
				for (Map<String, Object> item : list) {
					if (roomKey.equals(str(item.get("room")))) {
						MapPropCatalog.PropSpec s = MapPropCatalog.resolve(item);
						if (s != null && propId.equals(s.id())) {
							return true;
						}
					}
				}
			}
			return false;
		}

		void defaultFloor(String mat) {
			String cur = str(room.get("material")).trim();
			if (cur.isEmpty() || "STONE".equalsIgnoreCase(cur)) {
				room.put("material", mat);
			}
		}

		String firstExtWall(String fallback) {
			return extWalls.isEmpty() ? fallback : extWalls.getFirst();
		}

		String clearWallPreferring(List<String> preferred) {
			for (String w : preferred) {
				if (extWalls.contains(w)) {
					return w;
				}
			}
			return preferred.getFirst();
		}

		void addObj(String suffix, Map<String, Object> fields) {
			Map<String, Object> m = new LinkedHashMap<>();
			m.put("key", roomKey + "-" + suffix);
			m.put("room", roomKey);
			m.put("level", level);
			m.putAll(fields);
			m.putIfAbsent("blocks_movement", true);
			m.put("helper_generated", true);
			upsertByKey(objects, m);
		}

		void addDecor(String suffix, Map<String, Object> fields) {
			Map<String, Object> m = new LinkedHashMap<>();
			m.put("key", roomKey + "-" + suffix);
			m.put("room", roomKey);
			m.put("level", level);
			m.putAll(fields);
			m.put("helper_generated", true);
			upsertByKey(decor, m);
		}

		boolean isExteriorWindowSegment(String w, double along) {
			boolean horiz = "NORTH".equals(w) || "SOUTH".equals(w);
			double len = horiz ? r[2] : r[3];
			double avail = Math.max(0.0, len - 4.0);
			double posAlong = (horiz ? r[0] : r[1]) + 2.0 + avail * along;
			double wx = horiz ? posAlong : ("EAST".equals(w) ? r[0] + r[2] : r[0]);
			double wy = horiz ? ("NORTH".equals(w) ? r[1] + r[3] : r[1]) : posAlong;
			if (overlapsAvoidZone(avoidZones, wx, wy, 2.2)) {
				return false;
			}
			// Never punch a window straight through a hearth, tall bookcase/wardrobe, or rising chimney breast!
			for (Map<String, Object> objItem : objects) {
				MapPropCatalog.PropSpec spec = MapPropCatalog.resolve(objItem);
				if (spec == null) {
					continue;
				}
				String pid = spec.id();
				boolean sameRoomTall = roomKey.equals(str(objItem.get("room")))
						&& ("hearth".equals(pid) || "bookshelf".equals(pid) || "wardrobe".equals(pid));
				boolean chimneyStack = "hearth".equals(pid);
				if (!sameRoomTall && !chimneyStack) {
					continue;
				}
				double[] hc = estimateItemCenterAndLevel(objItem, proposal, rooms, defaultLevel);
				if (hc == null) {
					continue;
				}
				int itemLvl = (int) hc[2];
				if (sameRoomTall && StrictMath.hypot(wx - hc[0], wy - hc[1]) < 4.2) {
					return false;
				}
				if (chimneyStack && itemLvl <= level && StrictMath.hypot(wx - hc[0], wy - hc[1]) < 4.5) {
					return false;
				}
			}
			double ox = wx + ("EAST".equals(w) ? 1.5 : "WEST".equals(w) ? -1.5 : 0.0);
			double oy = wy + ("NORTH".equals(w) ? 1.5 : "SOUTH".equals(w) ? -1.5 : 0.0);
			for (double delta : new double[] {-1.5, 0.0, 1.5}) {
				double px = horiz ? ox + delta : ox;
				double py = horiz ? oy : oy + delta;
				for (Map<String, Object> other : rooms) {
					if (other == room || Objects.equals(other.get("key"), room.get("key"))) {
						continue;
					}
					if (intVal(other.get("level"), defaultLevel) != level || MapPropCatalog.isOutdoorRoom(other)) {
						continue;
					}
					double[] or = roomRect(proposal, other);
					if (or != null && px >= or[0] - 0.1 && px <= or[0] + or[2] + 0.1 && py >= or[1] - 0.1
							&& py <= or[1] + or[3] + 0.1) {
						return false;
					}
				}
			}
			return true;
		}

		void addExteriorWindows(int maxCount) {
			if (level < 0 || extWalls.isEmpty() || hasProp("window")) {
				return;
			}
			int count = 0;
			for (String w : extWalls) {
				double len = ("NORTH".equals(w) || "SOUTH".equals(w)) ? r[2] : r[3];
				if (len < 8.0) {
					continue;
				}
				double[] candidates = (len >= 22.0 && maxCount - count >= 2) ? new double[] {0.28, 0.72, 0.18, 0.82}
						: new double[] {0.5, 0.25, 0.75};
				int wallAdded = 0;
				int wallCap = (len >= 22.0 && maxCount - count >= 2) ? 2 : 1;
				for (double along : candidates) {
					if (!isExteriorWindowSegment(w, along)) {
						continue;
					}
					String suffix = wallCap > 1 ? "win-" + w.toLowerCase(Locale.ROOT) + "-" + (wallAdded + 1)
							: "win-" + w.toLowerCase(Locale.ROOT);
					addDecor(suffix, Map.of("prop", "window", "wall", w, "along", along, "finish", woodFinish));
					wallAdded++;
					count++;
					if (wallAdded >= wallCap || count >= maxCount) {
						break;
					}
				}
				if (count >= maxCount) {
					break;
				}
			}
		}
	}

	private static void applyKit(String kit, KitContext c) {
		switch (kit) {
		case "INN_TAPROOM", "TAPROOM", "TAVERN_COMMON" -> furnishTaproom(c);
		case "INN_KITCHEN", "KITCHEN" -> furnishKitchen(c);
		case "INN_LARDER", "LARDER", "PANTRY" -> furnishLarder(c);
		case "INN_CELLAR", "CELLAR" -> furnishCellar(c);
		case "INN_BEDROOM", "INN_BEDROOM_MODEST", "INN_BEDROOM_SINGLE", "BEDROOM" -> furnishBedroom(c, "SINGLE");
		case "INN_BEDROOM_DOUBLE", "BEDROOM_DOUBLE" -> furnishBedroom(c, "DOUBLE");
		case "INN_SUITE", "INN_SUITE_WEALTHY", "MASTER_BEDROOM" -> furnishSuite(c);
		case "INN_BUNKROOM", "BUNKROOM", "BARRACKS" -> furnishBunkroom(c);
		case "INN_OFFICE", "OFFICE", "COUNTING_ROOM" -> furnishOffice(c);
		case "UPPER_CORRIDOR", "CORRIDOR", "HALLWAY" -> furnishCorridor(c);
		case "STABLE", "STABLE_ROW" -> furnishStable(c);
		case "PRIVY" -> furnishPrivy(c);
		case "SHOPFRONT", "SHOP" -> furnishShopfront(c);
		case "SMITHY_FORGE", "SMITHY", "FORGE" -> furnishSmithy(c);
		case "APOTHECARY", "APOTHECARY_SHOP" -> furnishApothecary(c);
		case "GREAT_HALL", "BANQUET_HALL" -> furnishGreatHall(c);
		case "VESTIBULE", "FOYER", "ENTRY_HALL", "NARTHEX" -> furnishVestibule(c);
		case "PARLOR", "DRAWING_ROOM", "SITTING_ROOM", "SALON" -> furnishParlor(c);
		case "DINING_ROOM", "STATE_DINING", "BANQUET_ROOM" -> furnishDiningRoom(c);
		case "STUDY", "STUDY_LIBRARY", "LIBRARY" -> furnishStudy(c);
		case "TEMPLE_SANCTUARY", "TEMPLE_NAVE", "TEMPLE", "SHRINE" -> furnishTemple(c);
		case "GUARDROOM", "WATCHPOST" -> furnishGuardroom(c);
		case "ARMORY" -> furnishArmory(c);
		case "HOLDING_CELL", "CELL" -> furnishCell(c);
		default -> {
			// Unknown kit name: leave untouched so future custom hints degrade gracefully
		}
		}
	}

	private static void furnishTaproom(KitContext c) {
		c.defaultFloor(c.woodFinish);
		// Prefer placing bar_counter along the wall shared with kitchen/larder/backroom
		String barWall = findSharedServiceWall(c, "NORTH");
		double wallSpan = ("NORTH".equals(barWall) || "SOUTH".equals(barWall)) ? c.r[2] : c.r[3];
		double barLen = clamp(Math.floor((wallSpan - 8.0) / 2.0) * 2.0, 8.0, 14.0);
		if (!c.hasProp("bar_counter")) {
			c.addObj("bar",
					Map.of("prop", "bar_counter", "name", "Ale & Mead Bar", "wall", barWall, "aisle_ft", 4.5,
							"width_ft", barLen, "height_ft", 3.2, "finish", c.woodFinish, "variant",
							"WEALTHY".equals(c.wealth) ? "ORNATE" : "RUSTIC"));
			c.addObj("cask-1",
					Map.of("prop", "barrel", "name", "Mead Cask", "wall", barWall, "along", 0.14, "finish", "OAK"));
			c.addObj("cask-2",
					Map.of("prop", "barrel", "name", "Ale Cask", "wall", barWall, "along", 0.28, "finish", "OAK"));
			int stools = Math.max(3, Math.min(5, (int) Math.round(barLen / 3.0)));
			for (int i = 0; i < stools; i++) {
				double lat = -barLen * 0.36 + (barLen * 0.72 * i) / Math.max(1, stools - 1);
				c.addDecor("stool-" + (i + 1), Map.of("prop", "stool", "relative_to", c.roomKey + "-bar", "side",
						"FRONT", "gap_ft", 0.65, "lateral_ft", lat, "finish", c.woodFinish));
			}
		}

		// Stone hearth on an orthogonal/opposite wall + rug in front (aligning under an upper suite if present!)
		String hearthWall = oppositeOrPerpendicularWall(barWall, c.extWalls);
		if (!c.hasProp("hearth")) {
			double hearthAlong = findUpperSuiteWallAlong(c, hearthWall, 0.5);
			c.addObj("hearth",
					Map.of("prop", "hearth", "name", "Taproom Hearth", "wall", hearthWall, "along", hearthAlong,
							"width_ft", 6.5, "height_ft", 3.0, "variant",
							"WEALTHY".equals(c.wealth) ? "ORNATE" : "STONE"));
			c.addDecor("hearth-rug",
					Map.of("prop", "rug", "relative_to", c.roomKey + "-hearth", "side", "FRONT", "gap_ft", 0.4,
							"width_ft", 7.5, "height_ft", 4.8, "variant", "WEALTHY".equals(c.wealth) ? "ORNATE" : "FUR",
							"tint", "CRIMSON"));
		}

		if (!"RUSTIC".equals(c.wealth) && c.r[2] >= 20.0 && c.r[3] >= 20.0 && !c.hasProp("chandelier")) {
			c.addDecor("chandelier", Map.of("prop", "chandelier", "anchor", "CENTER"));
		}

		// Auto-layout dining tables in the clear interior seating zone (~1 table per 130 sq ft)
		double x0 = c.r[0] + ("WEST".equals(barWall) ? 9.5 : "WEST".equals(hearthWall) ? 5.5 : 4.5);
		double x1 = c.r[0] + c.r[2] - ("EAST".equals(barWall) ? 9.5 : "EAST".equals(hearthWall) ? 5.5 : 4.5);
		double y0 = c.r[1] + ("SOUTH".equals(barWall) ? 9.5 : "SOUTH".equals(hearthWall) ? 5.5 : 4.5);
		double y1 = c.r[1] + c.r[3] - ("NORTH".equals(barWall) ? 9.5 : "NORTH".equals(hearthWall) ? 5.5 : 4.5);
		if (x1 - x0 >= 7.0 && y1 - y0 >= 7.0 && !c.hasProp("table_round") && !c.hasProp("table_rect")) {
			int cols = Math.max(1, Math.min(3, (int) Math.floor((x1 - x0 + 2.0) / 10.0)));
			int rows = Math.max(1, Math.min(3, (int) Math.floor((y1 - y0 + 2.0) / 9.5)));
			int idx = 1;
			for (int ry = 0; ry < rows; ry++) {
				double ty = rows == 1 ? (y0 + y1) * 0.5 : y0 + 2.5 + ((y1 - y0 - 5.0) * ry) / (rows - 1);
				for (int cxIdx = 0; cxIdx < cols; cxIdx++) {
					double tx = cols == 1 ? (x0 + x1) * 0.5 : x0 + 2.5 + ((x1 - x0 - 5.0) * cxIdx) / (cols - 1);
					if (overlapsAvoidZone(c.avoidZones, tx, ty, 3.8)) {
						continue;
					}
					boolean banquet = (ry == 0 && cols >= 2 && cxIdx == cols - 1 && (x1 - x0) >= 14.0);
					if (banquet) {
						c.addObj("table-" + idx,
								Map.of("prop", "table_rect", "name", "Trestle Dining Table", "rect_ft",
										List.of(tx - 3.5, ty - 1.5, 7.0, 3.0), "width_ft", 7.0, "height_ft", 3.0,
										"seating", "benches", "clutter", true, "finish", c.woodFinish, "variant",
										"WEALTHY".equals(c.wealth) ? "FEAST" : "RUSTIC"));
					} else {
						c.addObj("table-" + idx,
								Map.of("prop", "table_round", "name", "Patron Table", "rect_ft",
										List.of(tx - 2.0, ty - 2.0, 4.0, 4.0), "width_ft", 4.0, "height_ft", 4.0,
										"seats", 4, "clutter", true, "finish", c.woodFinish));
					}
					idx++;
				}
			}
		}
		c.addExteriorWindows(3);
	}

	private static void furnishKitchen(KitContext c) {
		c.defaultFloor("STONE");
		String cookWall = c.firstExtWall("NORTH");
		if (!c.hasProp("hearth")) {
			c.addObj("cooking-hearth", Map.of("prop", "hearth", "name", "Kitchen Cooking Hearth", "wall", cookWall,
					"along", 0.35, "width_ft", 6.5, "height_ft", 3.2, "variant", "COOKING"));
		}
		if (!c.hasProp("table_rect")) {
			c.addObj("prep-table", Map.of("prop", "table_rect", "name", "Butcher's Prep Table", "anchor", "CENTER",
					"width_ft", Math.min(6.5, c.r[2] * 0.42), "height_ft", 2.8, "clutter", true, "finish", "OAK"));
		}
		String sideWall = "NORTH".equals(cookWall) ? "WEST" : "NORTH";
		c.addObj("barrel-1", Map.of("prop", "barrel", "wall", sideWall, "along", 0.25, "finish", "OAK"));
		c.addObj("crate-1", Map.of("prop", "crate", "wall", sideWall, "along", 0.72, "finish", "SPRUCE"));
		c.addExteriorWindows(1);
	}

	private static void furnishLarder(KitContext c) {
		c.defaultFloor("ROUGH_STONE");
		c.addObj("shelves", Map.of("prop", "bookshelf", "name", "Provision Shelves", "wall", "NORTH", "along", 0.5,
				"variant", "SPARSE", "finish", "SPRUCE"));
		c.addObj("barrel-1", Map.of("prop", "barrel", "corner", "SW", "finish", "OAK"));
		c.addObj("crate-1", Map.of("prop", "crate", "corner", "SE", "finish", "SPRUCE"));
	}

	private static void furnishCellar(KitContext c) {
		c.defaultFloor("DAMP_STONE");
		String caskWall = c.r[2] >= c.r[3] ? "NORTH" : "WEST";
		int casks = Math.max(2,
				Math.min(5, (int) Math.floor((("NORTH".equals(caskWall) ? c.r[2] : c.r[3]) - 4.0) / 3.5)));
		for (int i = 0; i < casks; i++) {
			double along = casks == 1 ? 0.5 : 0.16 + (0.68 * i) / (casks - 1);
			c.addObj("cask-" + (i + 1), Map.of("prop", "barrel", "name", (i % 2 == 0 ? "Ale" : "Mead") + " Cask",
					"wall", caskWall, "along", along, "finish", "OAK"));
		}
		String oppWall = "NORTH".equals(caskWall) ? "SOUTH" : "EAST";
		c.addObj("crate-1", Map.of("prop", "crate", "wall", oppWall, "along", 0.30, "finish", "SPRUCE"));
		c.addObj("crate-2", Map.of("prop", "crate", "wall", oppWall, "along", 0.55, "finish", "SPRUCE"));
		if (!c.hasProp("chest")) {
			c.addObj("reserve-chest",
					Map.of("prop", "chest", "corner", "SE", "state", "LOCKED", "variant", "STRONGBOX"));
		}
		c.addDecor("lantern", Map.of("prop", "lantern", "anchor", "CENTER"));
		c.addDecor("cracks", Map.of("prop", "cracks", "anchor", "CENTER", "dx_ft", -2.0, "dy_ft", 1.5));
	}

	private static void furnishBedroom(KitContext c, String bedVariant) {
		c.defaultFloor(c.woodFinish);
		boolean doubleBed = "DOUBLE".equals(bedVariant);
		String headWall = c.firstExtWall("NORTH");
		if (!c.hasProp("bed")) {
			c.addObj("bed",
					Map.of("prop", "bed", "wall", headWall, "along", 0.28, "width_ft", doubleBed ? 4.8 : 3.5,
							"height_ft", 6.5, "variant", "RUSTIC".equals(c.wealth) && !doubleBed ? "COT" : bedVariant,
							"finish", c.woodFinish, "tint", doubleBed ? "ROYAL_BLUE" : "EMERALD"));
			c.addObj("chest", Map.of("prop", "chest", "relative_to", c.roomKey + "-bed", "side", "FRONT", "gap_ft",
					0.35, "width_ft", 2.8, "height_ft", 1.6, "state", "LOCKED", "finish", c.woodFinish));
		}
		String oppWall = oppositeWall(headWall);
		String perpWall = perpendicularWall(headWall);
		if (!c.hasProp("wardrobe")) {
			c.addObj("wardrobe", Map.of("prop", "wardrobe", "wall", perpWall, "along", 0.65, "finish", c.woodFinish));
		}
		if (!c.hasProp("washstand")) {
			c.addDecor("washstand",
					Map.of("prop", "washstand", "wall", oppWall, "along", 0.72, "finish", c.woodFinish));
		}
		if ((doubleBed || c.r[2] * c.r[3] >= 130.0) && !c.hasProp("desk")) {
			c.addObj("desk", Map.of("prop", "desk", "wall", headWall, "along", 0.78, "width_ft", 4.0, "height_ft", 2.2,
					"seats", 1, "finish", c.woodFinish));
		}
		c.addDecor("rug", Map.of("prop", "rug", "anchor", "CENTER", "width_ft", Math.min(6.0, c.r[2] * 0.48),
				"height_ft", Math.min(4.0, c.r[3] * 0.36), "variant", "WOVEN", "tint", "CRIMSON"));
		c.addDecor("lantern", Map.of("prop", "lantern", "wall", perpWall, "along", 0.25, "inset_ft", 0.8));
		c.addExteriorWindows(1);
	}

	private static void furnishSuite(KitContext c) {
		c.defaultFloor("MAHOGANY");
		// If a lower-floor hearth sits directly beneath this suite, stack an ornate hearth on it!
		double[] lowerHearth = findLowerHearthUnderRoom(c);
		String hearthWall = "";
		double hearthX = c.r[0] + c.r[2] * 0.5;
		if (!c.hasProp("hearth")) {
			if (lowerHearth != null) {
				String stackedHearthKey = findLowerHearthKeyUnderRoom(c);
				hearthX = lowerHearth[0];
				hearthWall = nearestRoomWall(c.r, lowerHearth[0], lowerHearth[1]);
				c.addObj("hearth", Map.of("prop", "hearth", "name", "Suite Marble Hearth", "stack_with",
						stackedHearthKey, "finish", "MARBLE", "variant", "ORNATE", "width_ft", 5.5, "height_ft", 2.8));
				c.addDecor("hearth-rug", Map.of("prop", "rug", "relative_to", c.roomKey + "-hearth", "side", "FRONT",
						"gap_ft", 0.5, "width_ft", 8.0, "height_ft", 5.0, "variant", "ORNATE", "tint", "ROYAL_BLUE"));
			} else if (c.level <= 0) {
				hearthWall = c.firstExtWall("WEST");
				c.addObj("hearth", Map.of("prop", "hearth", "name", "Suite Marble Hearth", "wall", hearthWall, "along",
						0.55, "finish", "MARBLE", "variant", "ORNATE", "width_ft", 5.5, "height_ft", 2.8));
				c.addDecor("hearth-rug", Map.of("prop", "rug", "relative_to", c.roomKey + "-hearth", "side", "FRONT",
						"gap_ft", 0.5, "width_ft", 8.0, "height_ft", 5.0, "variant", "ORNATE", "tint", "ROYAL_BLUE"));
			} else {
				c.addDecor("suite-rug", Map.of("prop", "rug", "anchor", "CENTER", "width_ft", 8.0, "height_ft", 5.0,
						"variant", "ORNATE", "tint", "ROYAL_BLUE"));
				c.addDecor("chandelier", Map.of("prop", "chandelier", "anchor", "CENTER"));
			}
		}
		boolean hearthOnNorth = "NORTH".equals(hearthWall);
		String bedWall = hearthOnNorth ? "WEST" : "NORTH";
		double bedAlong = hearthOnNorth ? 0.55 : 0.45;
		if (!c.hasProp("bed")) {
			c.addObj("bed", Map.of("prop", "bed", "name", "Four-Poster Canopy Bed", "wall", bedWall, "along", bedAlong,
					"width_ft", 5.5, "height_ft", 6.8, "variant", "CANOPY", "finish", "MAHOGANY", "tint", "CRIMSON"));
		}
		if (!c.hasProp("desk")) {
			double deskAlong = hearthOnNorth && hearthX > c.r[0] + c.r[2] * 0.55 ? 0.14 : 0.86;
			c.addObj("desk",
					Map.of("prop", "desk", "wall", "NORTH", "along", deskAlong, "seats", 1, "finish", "MAHOGANY"));
		}
		if (!c.hasProp("wardrobe")) {
			String wardWall = "EAST".equals(hearthWall) ? "SOUTH" : "EAST";
			c.addObj("wardrobe", Map.of("prop", "wardrobe", "wall", wardWall, "along", 0.55, "finish", "MAHOGANY"));
		}
		c.addDecor("washstand", Map.of("prop", "washstand", "corner", "SE", "finish", "MARBLE"));
		c.addObj("chest",
				Map.of("prop", "chest", "corner", "SW", "variant", "ORNATE", "state", "LOCKED", "finish", "MAHOGANY"));
		c.addExteriorWindows(2);
	}

	private static void furnishBunkroom(KitContext c) {
		c.defaultFloor("SPRUCE");
		boolean wide = c.r[2] >= c.r[3];
		String wallA = wide ? "NORTH" : "WEST";
		String wallB = wide ? "SOUTH" : "EAST";
		double span = wide ? c.r[2] : c.r[3];
		int perWall = Math.max(2, Math.min(4, (int) Math.floor((span - 2.0) / 5.2)));
		int cotIdx = 1;
		for (String w : List.of(wallA, wallB)) {
			for (int i = 0; i < perWall; i++) {
				double along = perWall == 1 ? 0.5 : 0.16 + (0.68 * i) / (perWall - 1);
				c.addObj("cot-" + cotIdx, Map.of("prop", "bed", "variant", "COT", "wall", w, "along", along, "width_ft",
						3.2, "height_ft", 6.2, "finish", "SPRUCE"));
				cotIdx++;
			}
			if ((wide ? c.r[3] : c.r[2]) < 15.0) {
				break; // Narrow bunkroom: single row of cots so a 5 ft walkway remains!
			}
		}
		c.addObj("locker-1",
				Map.of("prop", "chest", "corner", "NE", "width_ft", 2.6, "height_ft", 1.6, "finish", "SPRUCE"));
		c.addObj("locker-2",
				Map.of("prop", "chest", "corner", "NW", "width_ft", 2.6, "height_ft", 1.6, "finish", "SPRUCE"));
		if (c.r[2] >= 14.0 && c.r[3] >= 15.0 && !c.hasProp("table_round")) {
			c.addObj("common-table", Map.of("prop", "table_round", "anchor", "CENTER", "width_ft", 3.6, "height_ft",
					3.6, "seats", 4, "clutter", true, "finish", "SPRUCE"));
		}
		c.addDecor("lantern", Map.of("prop", "lantern", "anchor", "CENTER", "dx_ft", 0.5));
		c.addExteriorWindows(2);
	}

	private static void furnishOffice(KitContext c) {
		c.defaultFloor(c.woodFinish);
		c.addObj("desk", Map.of("prop", "desk", "name", "Innkeeper's Ledger Desk", "wall", c.firstExtWall("NORTH"),
				"along", 0.5, "seats", 1, "finish", c.woodFinish));
		c.addObj("strongbox", Map.of("prop", "chest", "name", "Iron Strongbox", "corner", "NE", "variant", "STRONGBOX",
				"state", "LOCKED"));
		c.addObj("ledgers", Map.of("prop", "bookshelf", "wall", "WEST", "along", 0.5, "variant", "SCROLLS", "finish",
				c.woodFinish));
		c.addDecor("rug", Map.of("prop", "rug", "anchor", "CENTER", "width_ft", Math.min(6.0, c.r[2] * 0.55),
				"height_ft", Math.min(4.0, c.r[3] * 0.45), "variant", "WOVEN"));
		c.addDecor("lantern", Map.of("prop", "lantern", "corner", "NW", "inset_ft", 0.8));
		c.addExteriorWindows(1);
	}

	private static void furnishCorridor(KitContext c) {
		c.defaultFloor(c.woodFinish);
		boolean horiz = c.r[2] >= c.r[3];
		double len = Math.max(6.0, (horiz ? c.r[2] : c.r[3]) - 5.0);
		double wid = Math.min(3.2, (horiz ? c.r[3] : c.r[2]) * 0.55);
		c.addDecor("runner",
				Map.of("prop", "carpet_runner", "anchor", "CENTER", "width_ft", len, "height_ft", wid, "rotation_deg",
						horiz ? 0.0 : 90.0, "variant", "WEALTHY".equals(c.wealth) ? "ORNATE" : "WOVEN", "tint",
						"CRIMSON"));
		c.addDecor("sconce-1", Map.of("prop", "lantern", "anchor", "CENTER"));
	}

	private static void furnishStable(KitContext c) {
		c.defaultFloor("EARTH");
		boolean horiz = c.r[2] >= c.r[3];
		String stallWall = horiz ? "NORTH" : "EAST";
		double span = horiz ? c.r[2] : c.r[3];
		int stalls = Math.max(1, Math.min(4, (int) Math.floor((span - 2.0) / 8.2)));
		for (int i = 0; i < stalls; i++) {
			double offset = 1.0 + i * 8.2;
			c.addObj("stall-" + (i + 1), Map.of("prop", "stable_stall", "wall", stallWall, "offset_ft", offset,
					"width_ft", 8.0, "height_ft", 6.0, "finish", "OAK"));
		}
		String fodderCorner = horiz ? "SW" : "NW";
		c.addObj("hay-1", Map.of("prop", "hay_bale", "corner", fodderCorner));
		c.addObj("water-barrel", Map.of("prop", "barrel", "corner", horiz ? "SE" : "SW", "finish", "OAK"));
	}

	private static void furnishPrivy(KitContext c) {
		c.defaultFloor("WOOD");
		c.addObj("seat", Map.of("prop", "privy", "wall", c.firstExtWall("NORTH"), "along", 0.5, "finish", "SPRUCE"));
	}

	private static void furnishShopfront(KitContext c) {
		c.defaultFloor(c.woodFinish);
		c.addObj("counter", Map.of("prop", "bar_counter", "name", "Merchant Counter", "wall", "NORTH", "aisle_ft", 4.2,
				"width_ft", Math.min(10.0, c.r[2] - 5.0), "height_ft", 2.8, "finish", c.woodFinish));
		c.addObj("shelves-w", Map.of("prop", "bookshelf", "wall", "WEST", "along", 0.5, "finish", c.woodFinish));
		c.addObj("display-table", Map.of("prop", "table_rect", "anchor", "CENTER", "dy_ft", -2.0, "width_ft", 5.5,
				"height_ft", 2.8, "clutter", true, "finish", c.woodFinish));
		c.addObj("crate-1", Map.of("prop", "crate", "corner", "NE", "finish", "SPRUCE"));
		c.addExteriorWindows(2);
	}

	private static void furnishSmithy(KitContext c) {
		c.defaultFloor("ROUGH_STONE");
		String forgeWall = c.firstExtWall("NORTH");
		c.addObj("forge", Map.of("prop", "hearth", "name", "Blacksmith Forge", "wall", forgeWall, "along", 0.45,
				"variant", "FORGE", "finish", "BASALT"));
		c.addObj("anvil", Map.of("prop", "anvil", "relative_to", c.roomKey + "-forge", "side", "FRONT", "gap_ft", 2.2));
		c.addObj("trough", Map.of("prop", "trough", "relative_to", c.roomKey + "-forge", "side", "RIGHT", "gap_ft", 1.5,
				"finish", "STONE"));
		c.addObj("rack", Map.of("prop", "weapon_rack", "wall", oppositeWall(forgeWall), "along", 0.3, "finish", "OAK"));
		c.addDecor("fuel", Map.of("prop", "woodpile", "corner", "NW"));
	}

	private static void furnishApothecary(KitContext c) {
		c.defaultFloor("DARK_WOOD");
		c.addObj("herb-shelf-1", Map.of("prop", "bookshelf", "wall", "NORTH", "along", 0.3, "variant", "APOTHECARY",
				"finish", "WALNUT"));
		c.addObj("herb-shelf-2", Map.of("prop", "bookshelf", "wall", "NORTH", "along", 0.72, "variant", "APOTHECARY",
				"finish", "WALNUT"));
		c.addObj("worktable", Map.of("prop", "table_rect", "anchor", "CENTER", "variant", "STUDY", "finish", "WALNUT"));
		c.addObj("cauldron", Map.of("prop", "cauldron", "corner", "NW", "tint", "EMERALD"));
		c.addExteriorWindows(2);
	}

	private static void furnishGreatHall(KitContext c) {
		c.defaultFloor("OAK");
		String hearthWall = c.firstExtWall("NORTH");
		c.addObj("hearth", Map.of("prop", "hearth", "wall", hearthWall, "along", 0.5, "width_ft", 8.0, "height_ft", 3.4,
				"variant", "ORNATE", "finish", "MARBLE"));
		c.addDecor("rug", Map.of("prop", "rug", "relative_to", c.roomKey + "-hearth", "side", "FRONT", "width_ft", 9.0,
				"height_ft", 5.5, "variant", "ORNATE", "tint", "CRIMSON"));
		boolean horiz = c.r[2] >= c.r[3];
		double tableLen = clamp((horiz ? c.r[2] : c.r[3]) * 0.52, 8.0, 13.0);
		c.addObj("feast-table", Map.of("prop", "table_rect", "anchor", "CENTER", "width_ft", tableLen, "height_ft", 3.6,
				"rotation_deg", horiz ? 0.0 : 90.0, "variant", "FEAST", "seating", "benches", "finish", "MAHOGANY"));
		c.addDecor("chandelier", Map.of("prop", "chandelier", "anchor", "CENTER"));
		c.addExteriorWindows(3);
	}

	private static void furnishVestibule(KitContext c) {
		c.defaultFloor("WEALTHY".equals(c.wealth) ? "MARBLE" : "DECORATIVE_TILE");
		boolean horiz = c.r[2] > c.r[3] * 1.4;
		double runLen = Math.max(5.5, (horiz ? c.r[2] : c.r[3]) - 2.5);
		c.addDecor("runner", Map.of("prop", "carpet_runner", "anchor", "CENTER", "width_ft", runLen, "height_ft", 3.6,
				"rotation_deg", horiz ? 0.0 : 90.0, "variant", "ORNATE", "tint", "CRIMSON"));
		if (c.r[2] >= 14.0 && c.r[3] >= 9.0) {
			c.addObj("brazier-nw", Map.of("prop", "brazier", "corner", "NW", "inset_ft", 1.1));
			c.addObj("brazier-ne", Map.of("prop", "brazier", "corner", "NE", "inset_ft", 1.1));
		}
		c.addDecor("lantern",
				Map.of("prop", "WEALTHY".equals(c.wealth) ? "chandelier" : "lantern", "anchor", "CENTER"));
	}

	private static void furnishParlor(KitContext c) {
		c.defaultFloor("WALNUT");
		String hearthWall = c.firstExtWall("WEST");
		if (!c.hasProp("hearth")) {
			c.addObj("hearth", Map.of("prop", "hearth", "wall", hearthWall, "along", 0.5, "width_ft", 6.0, "height_ft",
					2.8, "variant", "ORNATE", "finish", "MARBLE"));
		}
		c.addDecor("rug", Map.of("prop", "rug", "anchor", "CENTER", "width_ft", Math.min(10.0, c.r[2] - 6.0),
				"height_ft", Math.min(8.0, c.r[3] - 6.0), "variant", "ORNATE", "tint", "EMERALD"));
		c.addObj("tea-table", Map.of("prop", "table_round", "anchor", "CENTER", "width_ft", 3.6, "height_ft", 3.6,
				"seats", 4, "variant", "ORNATE", "clutter", true, "finish", "MAHOGANY"));
		String bookWall = "WEST".equals(hearthWall) || "EAST".equals(hearthWall) ? "NORTH" : "WEST";
		c.addObj("bookcase",
				Map.of("prop", "bookshelf", "wall", bookWall, "along", 0.76, "variant", "FULL", "finish", "WALNUT"));
		c.addDecor("chandelier", Map.of("prop", "chandelier", "anchor", "CENTER"));
		c.addExteriorWindows(2);
	}

	private static void furnishDiningRoom(KitContext c) {
		c.defaultFloor("MAHOGANY");
		boolean horiz = c.r[2] >= c.r[3];
		double longSpan = horiz ? c.r[2] : c.r[3];
		double shortSpan = horiz ? c.r[3] : c.r[2];
		double tableLen = clamp(longSpan - 11.0, 7.5, 14.0);
		int seats = Math.max(6, Math.min(10, ((int) Math.round(tableLen / 2.2)) * 2));
		c.addDecor("rug",
				Map.of("prop", "rug", "anchor", "CENTER", "width_ft", Math.min(longSpan - 5.0, tableLen + 3.5),
						"height_ft", Math.min(shortSpan - 4.5, 7.5), "rotation_deg", horiz ? 0.0 : 90.0, "variant",
						"ORNATE", "tint", "CRIMSON"));
		c.addObj("banquet-table",
				Map.of("prop", "table_rect", "name", "State Dining Table", "anchor", "CENTER", "width_ft", tableLen,
						"height_ft", 3.6, "rotation_deg", horiz ? 0.0 : 90.0, "variant", "FEAST", "seating", "chairs",
						"seats", seats, "finish", "MAHOGANY"));
		String credenzaWall = horiz ? "NORTH" : "EAST";
		c.addObj("credenza", Map.of("prop", "table_rect", "name", "Silverware Sideboard", "wall", credenzaWall, "along",
				0.22, "width_ft", 5.0, "height_ft", 1.8, "clutter", true, "finish", "MAHOGANY"));
		c.addDecor("chandelier", Map.of("prop", "chandelier", "anchor", "CENTER"));
		c.addExteriorWindows(2);
	}

	private static void furnishStudy(KitContext c) {
		c.defaultFloor("WALNUT");
		c.addObj("books-1",
				Map.of("prop", "bookshelf", "wall", "NORTH", "along", 0.32, "variant", "FULL", "finish", "WALNUT"));
		c.addObj("books-2",
				Map.of("prop", "bookshelf", "wall", "NORTH", "along", 0.72, "variant", "SCROLLS", "finish", "WALNUT"));
		c.addObj("desk", Map.of("prop", "desk", "anchor", "CENTER", "seats", 1, "finish", "MAHOGANY"));
		c.addDecor("rug", Map.of("prop", "rug", "anchor", "CENTER", "variant", "ORNATE", "tint", "ROYAL_BLUE"));
		c.addExteriorWindows(1);
	}

	private static void furnishTemple(KitContext c) {
		c.defaultFloor("MARBLE");
		boolean horiz = c.r[2] > c.r[3];
		String altarWall = horiz ? "EAST" : "NORTH";
		c.addObj("altar", Map.of("prop", "altar", "wall", altarWall, "along", 0.5, "inset_ft", 3.0, "finish", "MARBLE",
				"tint", "GOLD"));
		c.addObj("brazier-1",
				Map.of("prop", "brazier", "relative_to", c.roomKey + "-altar", "side", "LEFT", "gap_ft", 1.8));
		c.addObj("brazier-2",
				Map.of("prop", "brazier", "relative_to", c.roomKey + "-altar", "side", "RIGHT", "gap_ft", 1.8));
		c.addDecor("runner",
				Map.of("prop", "carpet_runner", "anchor", "CENTER", "width_ft",
						Math.max(8.0, (horiz ? c.r[2] : c.r[3]) * 0.58), "height_ft", 4.0, "rotation_deg",
						horiz ? 0.0 : 90.0, "variant", "ORNATE", "tint", "CRIMSON"));
		c.addExteriorWindows(3);
	}

	private static void furnishGuardroom(KitContext c) {
		c.defaultFloor("STONE");
		c.addObj("duty-desk", Map.of("prop", "desk", "wall", "NORTH", "along", 0.3, "seats", 1, "finish", "OAK"));
		c.addObj("rack", Map.of("prop", "weapon_rack", "wall", "NORTH", "along", 0.75, "finish", "OAK"));
		c.addObj("mess-table", Map.of("prop", "table_rect", "anchor", "CENTER", "dy_ft", -1.5, "seating", "benches",
				"clutter", true, "finish", "OAK"));
		c.addObj("brazier", Map.of("prop", "brazier", "corner", "SW", "inset_ft", 1.2));
		c.addExteriorWindows(1);
	}

	private static void furnishArmory(KitContext c) {
		c.defaultFloor("STONE");
		c.addObj("rack-1", Map.of("prop", "weapon_rack", "wall", "NORTH", "along", 0.3, "finish", "OAK"));
		c.addObj("rack-2", Map.of("prop", "weapon_rack", "wall", "NORTH", "along", 0.72, "finish", "OAK"));
		c.addObj("strongbox", Map.of("prop", "chest", "corner", "SE", "variant", "STRONGBOX", "state", "LOCKED"));
		c.addObj("crate", Map.of("prop", "crate", "corner", "SW", "finish", "OAK"));
	}

	private static void furnishCell(KitContext c) {
		c.defaultFloor("ROUGH_STONE");
		c.addObj("cot", Map.of("prop", "bed", "variant", "COT", "corner", "NW", "width_ft", 3.0, "height_ft", 6.0,
				"finish", "WEATHERED_WOOD"));
		c.addDecor("cracks", Map.of("prop", "cracks", "anchor", "CENTER"));
	}

	// =========================================================================
	// Spatial Context Helpers for Kits
	// =========================================================================

	private static String resolveWealth(Map<String, Object> proposal, Map<String, Object> room, String kit) {
		String explicit = str(room.getOrDefault("wealth", proposal.getOrDefault("wealth", ""))).trim()
				.toUpperCase(Locale.ROOT);
		if ("WEALTHY".equals(explicit) || "NOBLE".equals(explicit) || "LUXURY".equals(explicit) || kit.contains("SUITE")
				|| kit.contains("GREAT_HALL") || kit.contains("PARLOR") || kit.contains("DINING")) {
			return "WEALTHY";
		}
		if ("RUSTIC".equals(explicit) || "POOR".equals(explicit) || "FRONTIER".equals(explicit)
				|| kit.contains("BUNKROOM")) {
			return "RUSTIC";
		}
		return "MODEST";
	}

	private static List<String> findExteriorWalls(
		Map<String, Object> p, List<Map<String, Object>> rooms, Map<String, Object> self, double[] r, int level,
		int defaultLevel) {
		List<String> out = new ArrayList<>();
		Map<String, double[]> probes = new LinkedHashMap<>();
		probes.put("NORTH", new double[] {r[0] + r[2] * 0.5, r[1] + r[3] + 1.0});
		probes.put("SOUTH", new double[] {r[0] + r[2] * 0.5, r[1] - 1.0});
		probes.put("EAST", new double[] {r[0] + r[2] + 1.0, r[1] + r[3] * 0.5});
		probes.put("WEST", new double[] {r[0] - 1.0, r[1] + r[3] * 0.5});
		for (var entry : probes.entrySet()) {
			double px = entry.getValue()[0], py = entry.getValue()[1];
			boolean hitsIndoor = false;
			for (Map<String, Object> other : rooms) {
				if (other == self || Objects.equals(other.get("key"), self.get("key"))) {
					continue;
				}
				if (intVal(other.get("level"), defaultLevel) != level || MapPropCatalog.isOutdoorRoom(other)) {
					continue;
				}
				double[] or = roomRect(p, other);
				if (or != null && px >= or[0] - 0.1 && px <= or[0] + or[2] + 0.1 && py >= or[1] - 0.1
						&& py <= or[1] + or[3] + 0.1) {
					hitsIndoor = true;
					break;
				}
			}
			if (!hitsIndoor) {
				out.add(entry.getKey());
			}
		}
		return out;
	}

	private static String findSharedServiceWall(KitContext c, String fallback) {
		for (Map<String, Object> other : c.rooms) {
			if (other == c.room || intVal(other.get("level"), c.defaultLevel) != c.level) {
				continue;
			}
			String hints = (str(other.get("key")) + " " + str(other.get("name"))).toLowerCase(Locale.ROOT);
			if (!(hints.contains("kitchen") || hints.contains("backroom") || hints.contains("larder")
					|| hints.contains("scullery") || hints.contains("cellar"))) {
				continue;
			}
			double[] or = roomRect(c.proposal, other);
			if (or == null) {
				continue;
			}
			if (close(c.r[1] + c.r[3], or[1]) && Math.min(c.r[0] + c.r[2], or[0] + or[2]) > Math.max(c.r[0], or[0])) {
				return "NORTH";
			}
			if (close(c.r[1], or[1] + or[3]) && Math.min(c.r[0] + c.r[2], or[0] + or[2]) > Math.max(c.r[0], or[0])) {
				return "SOUTH";
			}
			if (close(c.r[0] + c.r[2], or[0]) && Math.min(c.r[1] + c.r[3], or[1] + or[3]) > Math.max(c.r[1], or[1])) {
				return "EAST";
			}
			if (close(c.r[0], or[0] + or[2]) && Math.min(c.r[1] + c.r[3], or[1] + or[3]) > Math.max(c.r[1], or[1])) {
				return "WEST";
			}
		}
		return fallback;
	}

	private static double findUpperSuiteWallAlong(KitContext c, String hearthWall, double fallback) {
		boolean horiz = "NORTH".equals(hearthWall) || "SOUTH".equals(hearthWall);
		double spanStart = horiz ? c.r[0] : c.r[1];
		double spanLen = horiz ? c.r[2] : c.r[3];
		if (spanLen <= 8.0) {
			return fallback;
		}
		for (Map<String, Object> ur : c.rooms) {
			if (intVal(ur.get("level"), c.defaultLevel) != c.level + 1) {
				continue;
			}
			String kit = str(ur.get("furnish")).toUpperCase(Locale.ROOT);
			String name = str(ur.get("name")).toLowerCase(Locale.ROOT);
			if (!kit.contains("SUITE") && !name.contains("suite")) {
				continue;
			}
			double[] ub = roomRect(c.proposal, ur);
			if (ub == null) {
				continue;
			}
			boolean sharesWall = switch (hearthWall) {
			case "WEST" -> close(ub[0], c.r[0]);
			case "EAST" -> close(ub[0] + ub[2], c.r[0] + c.r[2]);
			case "NORTH" -> close(ub[1] + ub[3], c.r[1] + c.r[3]);
			case "SOUTH" -> close(ub[1], c.r[1]);
			default -> false;
			};
			if (!sharesWall) {
				continue;
			}
			double lo = Math.max(spanStart + 3.5, (horiz ? ub[0] : ub[1]) + 3.5);
			double hi = Math.min(spanStart + spanLen - 3.5, (horiz ? ub[0] + ub[2] : ub[1] + ub[3]) - 3.5);
			if (hi >= lo) {
				double mid = (lo + hi) * 0.5;
				return clamp((mid - (spanStart + 3.25)) / Math.max(1.0, spanLen - 6.5), 0.1, 0.9);
			}
		}
		return fallback;
	}

	private static double[] estimateItemCenterAndLevel(
		Map<String, Object> objItem, Map<String, Object> p, List<Map<String, Object>> rooms, int defaultLevel) {
		Map<String, Object> r = findByKey(rooms, str(objItem.get("room")));
		int lvl = intVal(objItem.get("level"), r != null ? intVal(r.get("level"), defaultLevel) : defaultLevel);
		double[] pt = pair(objItem.get("position_ft"));
		if (pt != null) {
			return new double[] {pt[0], pt[1], lvl};
		}
		double[] rc = rect(objItem.get("rect_ft"));
		if (rc != null) {
			return new double[] {rc[0] + rc[2] * 0.5, rc[1] + rc[3] * 0.5, lvl};
		}
		if (r == null) {
			return null;
		}
		double[] lr = roomRect(p, r);
		if (lr == null) {
			return null;
		}
		String w = normalizeWall(objItem.get("wall"));
		double along = num(objItem.get("along"), 0.5);
		double hx = "WEST".equals(w) ? lr[0] + 1.5 : "EAST".equals(w) ? lr[0] + lr[2] - 1.5 : lr[0] + lr[2] * along;
		double hy = "SOUTH".equals(w) ? lr[1] + 1.5 : "NORTH".equals(w) ? lr[1] + lr[3] - 1.5 : lr[1] + lr[3] * along;
		return new double[] {hx, hy, lvl};
	}

	private static String nearestRoomWall(double[] r, double x, double y) {
		double dN = Math.abs((r[1] + r[3]) - y);
		double dS = Math.abs(y - r[1]);
		double dE = Math.abs((r[0] + r[2]) - x);
		double dW = Math.abs(x - r[0]);
		double min = Math.min(Math.min(dN, dS), Math.min(dE, dW));
		if (min == dN) {
			return "NORTH";
		}
		if (min == dS) {
			return "SOUTH";
		}
		if (min == dE) {
			return "EAST";
		}
		return "WEST";
	}

	private static double[] findLowerHearthUnderRoom(KitContext c) {
		for (Map<String, Object> objItem : c.objects) {
			MapPropCatalog.PropSpec spec = MapPropCatalog.resolve(objItem);
			if (spec == null || !"hearth".equals(spec.id())) {
				continue;
			}
			double[] hc = estimateItemCenterAndLevel(objItem, c.proposal, c.rooms, c.defaultLevel);
			if (hc == null || (int) hc[2] != c.level - 1) {
				continue;
			}
			if (hc[0] >= c.r[0] - 1.0 && hc[0] <= c.r[0] + c.r[2] + 1.0 && hc[1] >= c.r[1] - 1.0
					&& hc[1] <= c.r[1] + c.r[3] + 1.0) {
				if (!str(objItem.get("key")).isBlank()) {
					return hc;
				}
			}
		}
		return null;
	}

	private static String findLowerHearthKeyUnderRoom(KitContext c) {
		for (Map<String, Object> objItem : c.objects) {
			MapPropCatalog.PropSpec spec = MapPropCatalog.resolve(objItem);
			if (spec == null || !"hearth".equals(spec.id())) {
				continue;
			}
			double[] hc = estimateItemCenterAndLevel(objItem, c.proposal, c.rooms, c.defaultLevel);
			if (hc == null || (int) hc[2] != c.level - 1) {
				continue;
			}
			double hx = hc[0], hy = hc[1];
			if (hx >= c.r[0] - 1.0 && hx <= c.r[0] + c.r[2] + 1.0 && hy >= c.r[1] - 1.0
					&& hy <= c.r[1] + c.r[3] + 1.0) {
				String k = str(objItem.get("key"));
				if (!k.isBlank()) {
					return k;
				}
			}
		}
		return null;
	}

	private static List<double[]> collectOpeningsInRoom(
		Map<String, Object> p, List<Map<String, Object>> rooms, double[] r, int level, int defaultLevel) {
		List<double[]> zones = new ArrayList<>();
		for (Map<String, Object> edge : maps(p.get("connections"))) {
			double[] p1 = pair(edge.get("from_ft")), p2 = pair(edge.get("to_ft"));
			if (p1 != null && p2 != null) {
				double mx = (p1[0] + p2[0]) * 0.5, my = (p1[1] + p2[1]) * 0.5;
				if (mx >= r[0] - 1.0 && mx <= r[0] + r[2] + 1.0 && my >= r[1] - 1.0 && my <= r[1] + r[3] + 1.0) {
					zones.add(new double[] {mx, my, 4.5});
				}
			}
			for (String side : List.of("from", "to")) {
				double[] sp = pair(edge.get(side + "_position_ft"));
				if (sp != null) {
					double sx = sp[0] + 2.5, sy = sp[1] + 2.5;
					if (sx >= r[0] - 1.0 && sx <= r[0] + r[2] + 1.0 && sy >= r[1] - 1.0 && sy <= r[1] + r[3] + 1.0) {
						zones.add(new double[] {sx, sy, 5.2});
					}
				}
			}
		}
		return zones;
	}

	private static boolean overlapsAvoidZone(List<double[]> zones, double x, double y, double radius) {
		for (double[] z : zones) {
			if (StrictMath.hypot(x - z[0], y - z[1]) < z[2] + radius * 0.5) {
				return true;
			}
		}
		return false;
	}

	private static String oppositeWall(String w) {
		return switch (w) {
		case "NORTH" -> "SOUTH";
		case "SOUTH" -> "NORTH";
		case "EAST" -> "WEST";
		case "WEST" -> "EAST";
		default -> "SOUTH";
		};
	}

	private static String perpendicularWall(String w) {
		return ("NORTH".equals(w) || "SOUTH".equals(w)) ? "WEST" : "NORTH";
	}

	private static String oppositeOrPerpendicularWall(String barWall, List<String> extWalls) {
		for (String cand : List.of(perpendicularWall(barWall), oppositeWall(perpendicularWall(barWall)),
				oppositeWall(barWall))) {
			if (extWalls.contains(cand)) {
				return cand;
			}
		}
		return perpendicularWall(barWall);
	}
}
