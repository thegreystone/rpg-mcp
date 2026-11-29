/*
 * Copyright (C) 2026 Marcus Hirt
 * SPDX-License-Identifier: BSD-3-Clause
 */
package se.hirt.mcp.rpg.maps;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Queue;
import java.util.Set;

import static se.hirt.mcp.rpg.maps.MapLayoutHelpers.*;

/**
 * Advisory architectural realism linter for tactical {@code SCENE} (and surface building)
 * preparations. Surfaces concrete, coordinate-specific feedback on cross-floor chimney/wall
 * alignment, furniture facing into walls, blocked counter/stall/door clearances, public-vs-service
 * circulation leaks, indoor/outdoor mismatches, and room proportion anomalies — without blocking
 * intentionally surreal or magical sites.
 */
public final class MapArchitectureLinter {

	public record LintNote(String code, String target, String message) {
		public Map<String, Object> toMap() {
			Map<String, Object> m = new LinkedHashMap<>();
			m.put("code", code);
			m.put("target", target);
			m.put("message", message);
			return m;
		}
	}

	private record ResolvedProp(String key, String layer, String propId, String roomKey, int level, double cx,
			double cy, double localW, double localH, double worldW, double worldH, double rotDeg, boolean flat) {
	}

	private record DoorLine(String key, int level, String fromRoom, String toRoom, double x1, double y1, double x2,
			double y2) {
		double midX() {
			return (x1 + x2) * 0.5;
		}

		double midY() {
			return (y1 + y2) * 0.5;
		}
	}

	private MapArchitectureLinter() {
	}

	public static List<LintNote> lint(Map<String, Object> proposal) {
		if (proposal == null || Boolean.TRUE.equals(proposal.get("accept_architecture"))) {
			return List.of();
		}
		String kind = str(proposal.get("kind")).toUpperCase(Locale.ROOT);
		String stage = str(proposal.getOrDefault("stage", "SCENE")).toUpperCase(Locale.ROOT);
		if (!"SCENE".equals(stage) || "REGION".equals(kind)) {
			return List.of();
		}
		boolean dungeon = "DUNGEON".equals(kind);
		Set<String> suppressed = new HashSet<>();
		if (proposal.get("accepted_architecture_codes") instanceof List<?> codes) {
			for (Object c : codes) {
				if (c != null) {
					suppressed.add(c.toString().trim().toUpperCase(Locale.ROOT));
				}
			}
		}

		List<Map<String, Object>> rooms = maps(proposal.get("rooms"));
		if (rooms.isEmpty()) {
			return List.of();
		}
		int defaultLevel = firstLevel(proposal);
		Map<String, double[]> roomRects = new LinkedHashMap<>();
		Map<String, Map<String, Object>> roomByKey = new LinkedHashMap<>();
		for (Map<String, Object> r : rooms) {
			String k = str(r.get("key"));
			double[] rect = roomRect(proposal, r);
			if (!k.isBlank() && rect != null) {
				roomRects.put(k, rect);
				roomByKey.put(k, r);
			}
		}
		if (roomRects.isEmpty()) {
			return List.of();
		}

		List<ResolvedProp> props = collectProps(proposal, roomByKey, roomRects, defaultLevel);
		List<DoorLine> doors = collectDoors(proposal, roomByKey, roomRects, defaultLevel);
		List<LintNote> raw = new ArrayList<>();

		if (!dungeon) {
			checkVerticalAlignment(proposal, rooms, roomRects, props, doors, defaultLevel, raw);
			checkCirculationAndProgram(proposal, rooms, roomByKey, roomRects, props, defaultLevel, raw);
			checkIndoorOutdoorAndWindows(proposal, rooms, roomByKey, roomRects, props, defaultLevel, raw);
		}
		checkWallOrientationAndClearance(roomByKey, roomRects, props, doors, defaultLevel, raw);

		List<LintNote> filtered = new ArrayList<>();
		Set<String> dedup = new LinkedHashSet<>();
		for (LintNote note : raw) {
			if (!suppressed.contains(note.code) && dedup.add(note.code + "|" + note.target)) {
				filtered.add(note);
			}
		}
		return filtered;
	}

	// =========================================================================
	// 1. Cross-Floor Chimneys, Flues & Structural Support
	// =========================================================================

	private static void checkVerticalAlignment(
		Map<String, Object> p, List<Map<String, Object>> rooms, Map<String, double[]> roomRects,
		List<ResolvedProp> props, List<DoorLine> doors, int defaultLevel, List<LintNote> out) {
		List<Integer> lvls = declaredLevels(p);
		if (lvls.size() < 2) {
			return;
		}
		Set<Integer> levelSet = new HashSet<>(lvls);

		for (ResolvedProp h : props) {
			if (!"hearth".equals(h.propId)) {
				continue;
			}
			// Check support underneath upper-story hearths
			if (h.level >= 1 && levelSet.contains(h.level - 1)) {
				boolean supported = false;
				for (ResolvedProp lower : props) {
					if (lower.level == h.level - 1
							&& ("hearth".equals(lower.propId) || "chimney_flue".equals(lower.propId)
									|| "pillar_square".equals(lower.propId))
							&& StrictMath.hypot(lower.cx - h.cx, lower.cy - h.cy) <= 4.0) {
						supported = true;
						break;
					}
				}
				if (!supported) {
					// Also accept sitting directly over a load-bearing ground-floor wall within 2 ft
					for (Map<String, Object> gr : rooms) {
						if (intVal(gr.get("level"), defaultLevel) != h.level - 1 || MapPropCatalog.isOutdoorRoom(gr)) {
							continue;
						}
						double[] r = roomRects.get(str(gr.get("key")));
						if (r != null && nearRectPerimeter(r, h.cx, h.cy, 2.2) && props.stream()
								.noneMatch(lp -> lp.level == h.level - 1 && "hearth".equals(lp.propId))) {
							supported = true;
							break;
						}
					}
				}
				if (!supported) {
					out.add(new LintNote("UNSTACKED_HEARTH", h.key, "Upper-floor hearth '" + h.key + "' at ["
							+ fmt(h.cx) + ", " + fmt(h.cy) + "] (level " + h.level
							+ ") is not aligned above a lower-floor hearth or chimney support; use stack_with or align hearths vertically."));
				}
			}

			// Check rising chimney flue obstruction on level + 1
			if (levelSet.contains(h.level + 1)) {
				for (ResolvedProp upper : props) {
					if (upper.level != h.level + 1 || upper.flat || "hearth".equals(upper.propId)
							|| "chimney_flue".equals(upper.propId) || "chandelier".equals(upper.propId)
							|| "window".equals(upper.propId) || "torch_sconce".equals(upper.propId)
							|| "lantern".equals(upper.propId)) {
						continue;
					}
					if (boxesOverlap(h.cx - 1.1, h.cy - 1.1, h.cx + 1.1, h.cy + 1.1, upper.cx - upper.worldW * 0.5,
							upper.cy - upper.worldH * 0.5, upper.cx + upper.worldW * 0.5,
							upper.cy + upper.worldH * 0.5)) {
						out.add(new LintNote("FLUE_OBSTRUCTED", upper.key,
								"Upper-floor prop '" + upper.key + "' overlaps the rising chimney flue from hearth '"
										+ h.key + "' at [" + fmt(h.cx) + ", " + fmt(h.cy)
										+ "]; shift furniture clear of the chimney stack."));
					}
				}
				for (DoorLine d : doors) {
					if (d.level == h.level + 1 && distToSegment(h.cx, h.cy, d.x1, d.y1, d.x2, d.y2) < 1.5) {
						out.add(new LintNote("FLUE_OBSTRUCTED", d.key,
								"Upper-floor doorway '" + d.key + "' cuts across the rising chimney flue from hearth '"
										+ h.key + "' at [" + fmt(h.cx) + ", " + fmt(h.cy) + "]."));
					}
				}
			}
		}

		// Check upper-story indoor rooms overhanging >3 ft beyond lower enclosed/pillared support
		for (Map<String, Object> ur : rooms) {
			int lvl = intVal(ur.get("level"), defaultLevel);
			if (lvl < 1 || !levelSet.contains(lvl - 1) || MapPropCatalog.isOutdoorRoom(ur)) {
				continue;
			}
			double[] b = roomRects.get(str(ur.get("key")));
			if (b == null) {
				continue;
			}
			int supportedSamples = 0, totalSamples = 9;
			for (int iy = 0; iy < 3; iy++) {
				double sy = b[1] + b[3] * (0.2 + 0.3 * iy);
				for (int ix = 0; ix < 3; ix++) {
					double sx = b[0] + b[2] * (0.2 + 0.3 * ix);
					boolean ok = false;
					for (Map<String, Object> lr : rooms) {
						if (intVal(lr.get("level"), defaultLevel) != lvl - 1 || MapPropCatalog.isOutdoorRoom(lr)) {
							continue;
						}
						double[] lb = roomRects.get(str(lr.get("key")));
						// Allow up to 3 ft timber jettying beyond ground-floor walls
						if (lb != null && sx >= lb[0] - 3.0 && sx <= lb[0] + lb[2] + 3.0 && sy >= lb[1] - 3.0
								&& sy <= lb[1] + lb[3] + 3.0) {
							ok = true;
							break;
						}
					}
					if (ok) {
						supportedSamples++;
					}
				}
			}
			if (supportedSamples < 6) {
				out.add(new LintNote("FLOATING_UPPER_ROOM", str(ur.get("key")), "Upper-story room '"
						+ str(ur.get("key")) + "' (level " + lvl
						+ ") extends largely unsupported beyond enclosed rooms on level " + (lvl - 1)
						+ "; align upper stories over ground-floor load-bearing rooms (over_room / shell_of)."));
			}
		}
	}

	// =========================================================================
	// 2. Wall Orientation, Floating Wall Fixtures & Ergonomic Clearances
	// =========================================================================

	private static final Set<String> DIRECTIONAL_PROPS = Set.of("wardrobe", "bookshelf", "hearth", "stage",
			"stable_stall", "privy", "washstand", "weapon_rack");

	private static void checkWallOrientationAndClearance(
		Map<String, Map<String, Object>> roomByKey, Map<String, double[]> roomRects, List<ResolvedProp> props,
		List<DoorLine> doors, int defaultLevel, List<LintNote> out) {
		for (ResolvedProp pr : props) {
			double[] r = findContainingRoomRect(pr, roomByKey, roomRects, defaultLevel);
			if (r == null) {
				continue;
			}

			// Directional props whose front faces straight into a solid wall
			if (DIRECTIONAL_PROPS.contains(pr.propId)) {
				double frontRad = Math.toRadians(pr.rotDeg + 180.0);
				double fx = StrictMath.sin(frontRad);
				double fy = StrictMath.cos(frontRad);
				double frontHalf = Math.abs(fx) > 0.5 ? pr.worldW * 0.5 : pr.worldH * 0.5;
				double frontProbeX = pr.cx + fx * (frontHalf + 1.1);
				double frontProbeY = pr.cy + fy * (frontHalf + 1.1);
				double backProbeX = pr.cx - fx * (frontHalf + 1.5);
				double backProbeY = pr.cy - fy * (frontHalf + 1.5);
				boolean frontHitsWall = !insideRect(r, frontProbeX, frontProbeY)
						&& doors.stream().noneMatch(d -> d.level == pr.level
								&& distToSegment(frontProbeX, frontProbeY, d.x1, d.y1, d.x2, d.y2) < 2.2);
				boolean backIsOpen = insideRect(r, backProbeX, backProbeY);
				if (frontHitsWall && backIsOpen) {
					String wallHit = nearestWallName(r, frontProbeX, frontProbeY);
					double fixRot = MapLayoutHelpers.autoWallRotation(pr.propId, wallHit);
					out.add(new LintNote("FACING_INTO_WALL", pr.key,
							"Prop '" + pr.key + "' (" + pr.propId + ") faces " + wallHit + " into a wall; set wall: '"
									+ wallHit + "' or rotation_deg: " + (int) fixRot
									+ " so its front faces into the room."));
				}
			}

			// Floating windows or sconces, and interior windows between two indoor rooms
			if ("window".equals(pr.propId) || "torch_sconce".equals(pr.propId)) {
				if (!nearRectPerimeter(r, pr.cx, pr.cy, 1.75)) {
					out.add(new LintNote("FLOATING_WALL_PROP", pr.key,
							"Wall fixture '" + pr.key + "' (" + pr.propId + ") at [" + fmt(pr.cx) + ", " + fmt(pr.cy)
									+ "] floats away from room walls; anchor with {room: '" + pr.roomKey
									+ "', wall: 'NORTH'|'SOUTH'|'EAST'|'WEST'}."));
				} else if ("window".equals(pr.propId)) {
					// Probe 1.5 ft across the wall outside this room: if inside another indoor room, it's an interior partition!
					String wName = nearestWallName(r, pr.cx, pr.cy);
					double outX = pr.cx + ("EAST".equals(wName) ? 1.5 : "WEST".equals(wName) ? -1.5 : 0.0);
					double outY = pr.cy + ("NORTH".equals(wName) ? 1.5 : "SOUTH".equals(wName) ? -1.5 : 0.0);
					for (var entry : roomByKey.entrySet()) {
						Map<String, Object> other = entry.getValue();
						if (intVal(other.get("level"), defaultLevel) != pr.level || MapPropCatalog.isOutdoorRoom(other)
								|| entry.getKey().equals(pr.roomKey)) {
							continue;
						}
						double[] or = roomRects.get(entry.getKey());
						if (or != null && insideRect(or, outX, outY)) {
							out.add(new LintNote("INTERIOR_WINDOW", pr.key,
									"Window '" + pr.key + "' lies on an interior partition wall between '" + pr.roomKey
											+ "' and indoor room '" + entry.getKey()
											+ "'; move windows to exterior walls."));
							break;
						}
					}
				}
			}

			// Bar counter trapped bartender aisle (< 3.2 ft behind counter)
			if ("bar_counter".equals(pr.propId)) {
				double backRad = Math.toRadians(pr.rotDeg);
				double bx = StrictMath.sin(backRad);
				double by = StrictMath.cos(backRad);
				double halfDepth = Math.abs(bx) > 0.5 ? pr.worldW * 0.5 : pr.worldH * 0.5;
				double clearBehind = clearanceToRoomWall(r, pr.cx, pr.cy, bx, by) - halfDepth;
				if (clearBehind > 0.25 && clearBehind < 3.2) {
					out.add(new LintNote("TRAPPED_COUNTER_AISLE", pr.key, "Bar/counter '" + pr.key + "' leaves only "
							+ fmt(clearBehind)
							+ " ft behind it; leave a 4–5 ft working aisle (aisle_ft: 4.5) for the bartender/shopkeeper."));
				}
			}

			// Stable stall blocked front gate (< 5 ft clear aisle in front of gate)
			if ("stable_stall".equals(pr.propId)) {
				double frontRad = Math.toRadians(pr.rotDeg + 180.0);
				double fx = StrictMath.sin(frontRad);
				double fy = StrictMath.cos(frontRad);
				double halfDepth = Math.abs(fx) > 0.5 ? pr.worldW * 0.5 : pr.worldH * 0.5;
				double gateX = pr.cx + fx * (halfDepth + 2.5);
				double gateY = pr.cy + fy * (halfDepth + 2.5);
				boolean stallBlocked = !insideRect(r, gateX, gateY);
				if (!stallBlocked) {
					for (ResolvedProp other : props) {
						if (other == pr || other.level != pr.level || other.flat) {
							continue;
						}
						if (boxesOverlap(gateX - 1.5, gateY - 1.5, gateX + 1.5, gateY + 1.5,
								other.cx - other.worldW * 0.5, other.cy - other.worldH * 0.5,
								other.cx + other.worldW * 0.5, other.cy + other.worldH * 0.5)) {
							stallBlocked = true;
							break;
						}
					}
				}
				if (stallBlocked) {
					out.add(new LintNote("BLOCKED_STALL_AISLE", pr.key, "Horse stall '" + pr.key
							+ "' has < 5 ft clear aisle in front of its gate; arrange stalls side-by-side facing an 8–10 ft stable aisle."));
				}
			}

			// Solid furniture blocking a doorway opening
			if ("objects".equals(pr.layer) && !pr.flat && !"window".equals(pr.propId)) {
				for (DoorLine d : doors) {
					if (d.level != pr.level) {
						continue;
					}
					if (boxesOverlap(d.midX() - 1.2, d.midY() - 1.2, d.midX() + 1.2, d.midY() + 1.2,
							pr.cx - pr.worldW * 0.5, pr.cy - pr.worldH * 0.5, pr.cx + pr.worldW * 0.5,
							pr.cy + pr.worldH * 0.5)) {
						out.add(new LintNote("DOORWAY_BLOCKED", pr.key, "Object '" + pr.key + "' obstructs doorway '"
								+ d.key + "'; keep a clear landing at door thresholds."));
					}
				}
			}
		}
	}

	// =========================================================================
	// 3. Circulation Graph, Proportions & Building Program Completeness
	// =========================================================================

	private static void checkCirculationAndProgram(
		Map<String, Object> p, List<Map<String, Object>> rooms, Map<String, Map<String, Object>> roomByKey,
		Map<String, double[]> roomRects, List<ResolvedProp> props, int defaultLevel, List<LintNote> out) {
		Map<String, Set<String>> adj = new HashMap<>();
		for (String k : roomByKey.keySet()) {
			adj.put(k, new LinkedHashSet<>());
		}
		for (Map<String, Object> edge : maps(p.get("connections"))) {
			String a = str(edge.get("from")), b = str(edge.get("to"));
			if (adj.containsKey(a) && adj.containsKey(b)) {
				adj.get(a).add(b);
				adj.get(b).add(a);
			}
		}

		Set<String> serviceRooms = new HashSet<>();
		Set<String> publicSeeds = new HashSet<>();
		Set<String> bedrooms = new LinkedHashSet<>();
		boolean hasBar = props.stream().anyMatch(pr -> "bar_counter".equals(pr.propId));

		for (Map<String, Object> r : rooms) {
			String key = str(r.get("key"));
			if (!roomRects.containsKey(key)) {
				continue;
			}
			String hints = (key + " " + str(r.get("name"))).toLowerCase(Locale.ROOT);
			int lvl = intVal(r.get("level"), defaultLevel);
			if (hints.contains("kitchen") || hints.contains("scullery") || hints.contains("larder")
					|| hints.contains("pantry") || hints.contains("cellar") || hints.contains("storeroom")) {
				serviceRooms.add(key);
			}
			if (hints.contains("taproom") || hints.contains("common") || hints.contains("lobby")
					|| hints.contains("vestibule") || hints.contains("entry") || hints.contains("foyer")
					|| hints.contains("shopfront") || hints.contains("nave") || MapPropCatalog.isOutdoorRoom(r)) {
				publicSeeds.add(key);
			}
			boolean staffOrCell = hints.contains("servant") || hints.contains("maid") || hints.contains("butler")
					|| hints.contains("staff") || hints.contains("cook") || hints.contains("guard")
					|| hints.contains("barracks") || hints.contains("cell");
			boolean hasBed = props.stream().anyMatch(pr -> "bed".equals(pr.propId) && key.equals(pr.roomKey));
			if (!staffOrCell && (hasBed || hints.contains("bedroom") || hints.contains("suite")
					|| hints.contains("bunkroom") || hints.contains("chamber"))) {
				bedrooms.add(key);
			}

			// Corridor width vs adjacent room width check & 5 ft placement-lattice check
			double[] b = roomRects.get(key);
			double minGx = Math.ceil((b[0] - 1e-6) / 5.0) * 5.0;
			double maxGx = Math.floor((b[0] + b[2] - 5.0 + 1e-6) / 5.0) * 5.0;
			double minGy = Math.ceil((b[1] - 1e-6) / 5.0) * 5.0;
			double maxGy = Math.floor((b[1] + b[3] - 5.0 + 1e-6) / 5.0) * 5.0;
			if (maxGx < minGx || maxGy < minGy) {
				out.add(new LintNote("OFF_LATTICE_ROOM", key, "Room '" + key
						+ "' straddles 5 ft grid lines so no 5x5 ft actor square fits inside; align room origins and corridor widths to multiples of 5 ft."));
			}
			if (hints.contains("corridor") || hints.contains("hallway") || hints.contains("landing")
					|| hints.contains("upper hall")) {
				double hallWidth = Math.min(b[2], b[3]);
				if (hallWidth >= 9.5) {
					for (String nb : adj.getOrDefault(key, Set.of())) {
						double[] nbr = roomRects.get(nb);
						if (nbr != null && bedrooms.contains(nb) && hallWidth >= Math.min(nbr[2], nbr[3]) - 1.0) {
							out.add(new LintNote("CORRIDOR_BLOAT", key, "Corridor/landing '" + key + "' is "
									+ fmt(hallWidth)
									+ " ft wide (nearly as wide as adjacent rooms); 5–6 ft corridors feel more authentic and give more space to rooms."));
							break;
						}
					}
				}
			}

			// Sparse taproom / common dining hall seating check
			if ((hints.contains("taproom") || hints.contains("common room")) && lvl == 0) {
				double area = b[2] * b[3];
				long tableCount = props.stream().filter(pr -> key.equals(pr.roomKey)
						&& ("table_round".equals(pr.propId) || "table_rect".equals(pr.propId))).count();
				if (area >= 500.0 && tableCount < 2) {
					out.add(new LintNote("SPARSE_COMMON_ROOM", key, "Taproom '" + key + "' (" + Math.round(area)
							+ " sq ft) has only " + tableCount
							+ " table(s); aim for ~1 dining table per 120–150 sq ft while preserving 5 ft aisles."));
				}
			}
		}

		// Public-to-bedroom circulation without walking through kitchen/cellar/larder
		if (!publicSeeds.isEmpty() && !bedrooms.isEmpty() && !serviceRooms.isEmpty()) {
			Set<String> reachableWithoutService = bfs(adj, publicSeeds, serviceRooms);
			Set<String> reachableAll = bfs(adj, publicSeeds, Set.of());
			for (String bedRoom : bedrooms) {
				if (reachableAll.contains(bedRoom) && !reachableWithoutService.contains(bedRoom)) {
					out.add(new LintNote("CIRCULATION_LEAK", bedRoom, "Guests can only reach bedroom '" + bedRoom
							+ "' by walking through a service room (kitchen/larder/cellar); connect guest stairs directly to the taproom or entry hall."));
				}
			}
		}

		// Multi-room inn/tavern/manor missing kitchen/backroom
		String siteHints = str(p.get("name")).toLowerCase(Locale.ROOT);
		if ((siteHints.contains("inn") || siteHints.contains("tavern")) && rooms.size() >= 3 && hasBar
				&& serviceRooms.isEmpty()) {
			out.add(new LintNote("MISSING_SERVICE_ROOM", "rooms",
					"Inn/tavern has a bar and multiple rooms but no kitchen, backroom, or cellar for food and drink service."));
		} else if ((siteHints.contains("manor") || siteHints.contains("mansion") || siteHints.contains("estate"))
				&& rooms.size() >= 6 && serviceRooms.isEmpty()) {
			out.add(new LintNote("MISSING_SERVICE_ROOM", "rooms",
					"Manor/mansion has multiple formal rooms but no kitchen, buttery/pantry, or cellar service wing."));
		}
	}

	// =========================================================================
	// 4. Indoor/Outdoor Mismatch & Habitable Room Fenestration
	// =========================================================================

	private static final Set<String> STRICT_INDOOR_PROPS = Set.of("bed", "wardrobe", "bookshelf", "desk", "rug",
			"carpet_runner", "chandelier", "stable_stall");

	private static void checkIndoorOutdoorAndWindows(
		Map<String, Object> p, List<Map<String, Object>> rooms, Map<String, Map<String, Object>> roomByKey,
		Map<String, double[]> roomRects, List<ResolvedProp> props, int defaultLevel, List<LintNote> out) {
		List<Map<String, Object>> terrainPatches = new ArrayList<>();
		terrainPatches.addAll(maps(p.get("terrain")));
		terrainPatches.addAll(maps(p.get("features")));

		for (ResolvedProp pr : props) {
			Map<String, Object> room = findContainingRoom(pr, roomByKey, roomRects, defaultLevel);
			if (room == null) {
				continue;
			}
			boolean outdoor = MapPropCatalog.isOutdoorRoom(room);
			if (outdoor && STRICT_INDOOR_PROPS.contains(pr.propId)) {
				out.add(new LintNote("WEATHER_EXPOSED_PROP", pr.key,
						"Prop '" + pr.key + "' (" + pr.propId + ") sits in unroofed outdoor area '"
								+ str(room.get("key"))
								+ "'; place interior furnishings and horse stalls inside roofed rooms."));
			}
			if ("tree".equals(pr.propId) || "pine_tree".equals(pr.propId)) {
				if (!outdoor) {
					out.add(new LintNote("INDOOR_TREE", pr.key,
							"Tree '" + pr.key + "' sits inside enclosed indoor room '" + str(room.get("key")) + "'."));
				} else {
					String mat = str(room.getOrDefault("material", "STONE")).toUpperCase(Locale.ROOT);
					if ("COBBLESTONE".equals(mat) || "STONE".equals(mat) || "DECORATIVE_TILE".equals(mat)) {
						boolean hasSoil = terrainPatches.stream().anyMatch(tp -> {
							double[] tr = rect(tp.get("rect_ft"));
							return tr != null && insideRect(tr, pr.cx, pr.cy);
						});
						if (!hasSoil) {
							out.add(new LintNote("PAVED_TREE", pr.key,
									"Tree '" + pr.key + "' grows directly out of paved " + mat
											+ " without an EARTH or GRASS planter/patch beneath it."));
						}
					}
				}
			}
		}

		// Habitable above-ground bedrooms with exterior wall exposure but zero windows
		for (Map<String, Object> r : rooms) {
			String key = str(r.get("key"));
			int lvl = intVal(r.get("level"), defaultLevel);
			if (lvl < 0 || MapPropCatalog.isOutdoorRoom(r) || !roomRects.containsKey(key)) {
				continue;
			}
			boolean hasBed = props.stream().anyMatch(pr -> "bed".equals(pr.propId) && key.equals(pr.roomKey));
			if (!hasBed) {
				continue;
			}
			double[] b = roomRects.get(key);
			boolean hasExteriorEdge = hasExteriorWall(b, lvl, key, roomByKey, roomRects, defaultLevel);
			boolean hasWindow = props.stream().anyMatch(
					pr -> "window".equals(pr.propId) && pr.level == lvl && nearRectPerimeter(b, pr.cx, pr.cy, 2.0));
			if (hasExteriorEdge && !hasWindow && !props.isEmpty()) {
				out.add(new LintNote("WINDOWLESS_BEDROOM", key, "Above-ground bedroom '" + key
						+ "' has exterior wall exposure but no window; add an exterior window for natural light and tactical entry/escape."));
			}
		}
	}

	// =========================================================================
	// Geometry & Graph Helpers
	// =========================================================================

	private static boolean hasExteriorWall(
		double[] b, int lvl, String selfKey, Map<String, Map<String, Object>> roomByKey,
		Map<String, double[]> roomRects, int defaultLevel) {
		double[][] probes = {{b[0] + b[2] * 0.5, b[1] + b[3] + 1.0}, {b[0] + b[2] * 0.5, b[1] - 1.0},
				{b[0] + b[2] + 1.0, b[1] + b[3] * 0.5}, {b[0] - 1.0, b[1] + b[3] * 0.5}};
		for (double[] pt : probes) {
			boolean hitsIndoor = false;
			for (var entry : roomByKey.entrySet()) {
				if (entry.getKey().equals(selfKey)) {
					continue;
				}
				Map<String, Object> other = entry.getValue();
				if (intVal(other.get("level"), defaultLevel) != lvl || MapPropCatalog.isOutdoorRoom(other)) {
					continue;
				}
				double[] or = roomRects.get(entry.getKey());
				if (or != null && insideRect(or, pt[0], pt[1])) {
					hitsIndoor = true;
					break;
				}
			}
			if (!hitsIndoor) {
				return true;
			}
		}
		return false;
	}

	private static Set<String> bfs(Map<String, Set<String>> adj, Set<String> seeds, Set<String> blocked) {
		Set<String> visited = new HashSet<>();
		Queue<String> q = new ArrayDeque<>();
		for (String s : seeds) {
			if (!blocked.contains(s) && visited.add(s)) {
				q.add(s);
			}
		}
		while (!q.isEmpty()) {
			String cur = q.poll();
			for (String nb : adj.getOrDefault(cur, Set.of())) {
				if (!blocked.contains(nb) && visited.add(nb)) {
					q.add(nb);
				}
			}
		}
		return visited;
	}

	private static List<ResolvedProp> collectProps(
		Map<String, Object> p, Map<String, Map<String, Object>> roomByKey, Map<String, double[]> roomRects,
		int defaultLevel) {
		List<ResolvedProp> out = new ArrayList<>();
		for (String layer : List.of("objects", "decor")) {
			boolean objLayer = "objects".equals(layer);
			List<Map<String, Object>> items = maps(p.get(layer));
			for (int i = 0; i < items.size(); i++) {
				Map<String, Object> item = items.get(i);
				MapPropCatalog.PropSpec spec = MapPropCatalog.resolve(item);
				String propId = spec != null ? spec.id() : str(item.get("prop")).toLowerCase(Locale.ROOT);
				double rot = num(item.get("rotation_deg"), 0.0);
				boolean qt = isQuarterTurn(rot);
				double[] r = rect(item.get("rect_ft"));
				double localW = num(item.get("width_ft"),
						r != null ? (qt ? r[3] : r[2]) : (spec != null ? spec.defaultWidthFt() : 3.0));
				double localH = num(item.get("height_ft"),
						r != null ? (qt ? r[2] : r[3]) : (spec != null ? spec.defaultHeightFt() : 3.0));
				double worldW = r != null ? r[2] : (qt ? localH : localW);
				double worldH = r != null ? r[3] : (qt ? localW : localH);
				double cx, cy;
				double[] pt = pair(item.get("position_ft"));
				if (pt != null) {
					cx = pt[0];
					cy = pt[1];
				} else if (r != null) {
					cx = r[0] + r[2] * 0.5;
					cy = r[1] + r[3] * 0.5;
				} else if (item.get("x_ft") instanceof Number && item.get("y_ft") instanceof Number) {
					cx = num(item.get("x_ft"), 0.0) + (objLayer ? worldW * 0.5 : 0.0);
					cy = num(item.get("y_ft"), 0.0) + (objLayer ? worldH * 0.5 : 0.0);
				} else {
					continue;
				}
				String roomKey = str(item.get("room"));
				Map<String, Object> room = roomByKey.get(roomKey);
				int lvl = intVal(item.get("level"),
						room != null ? intVal(room.get("level"), defaultLevel) : defaultLevel);
				if (roomKey.isBlank()) {
					for (var entry : roomByKey.entrySet()) {
						if (intVal(entry.getValue().get("level"), defaultLevel) == lvl
								&& insideRect(roomRects.get(entry.getKey()), cx, cy)) {
							roomKey = entry.getKey();
							break;
						}
					}
				}
				String key = str(item.getOrDefault("key", layer + "-" + i));
				out.add(new ResolvedProp(key, layer, propId, roomKey, lvl, cx, cy, localW, localH, worldW, worldH, rot,
						spec != null && spec.flat()));
			}
		}
		return out;
	}

	private static List<DoorLine> collectDoors(
		Map<String, Object> p, Map<String, Map<String, Object>> roomByKey, Map<String, double[]> roomRects,
		int defaultLevel) {
		List<DoorLine> out = new ArrayList<>();
		for (Map<String, Object> edge : maps(p.get("connections"))) {
			String from = str(edge.get("from")), to = str(edge.get("to"));
			Map<String, Object> a = roomByKey.get(from), b = roomByKey.get(to);
			if (a == null || b == null) {
				continue;
			}
			int al = intVal(a.get("level"), defaultLevel), bl = intVal(b.get("level"), defaultLevel);
			if (al != bl) {
				continue;
			}
			double[] p1 = pair(edge.get("from_ft")), p2 = pair(edge.get("to_ft"));
			if (p1 == null || p2 == null) {
				double[] ar = roomRects.get(from), br = roomRects.get(to);
				if (ar != null && br != null) {
					double lowY = Math.max(ar[1], br[1]), highY = Math.min(ar[1] + ar[3], br[1] + br[3]);
					if (highY - lowY >= 5.0 && (close(ar[0] + ar[2], br[0]) || close(br[0] + br[2], ar[0]))) {
						double x = close(ar[0] + ar[2], br[0]) ? br[0] : ar[0];
						double y = Math.floor((lowY + highY) / 10.0) * 5.0;
						p1 = new double[] {x, y};
						p2 = new double[] {x, y + 5.0};
					} else {
						double lowX = Math.max(ar[0], br[0]), highX = Math.min(ar[0] + ar[2], br[0] + br[2]);
						if (highX - lowX >= 5.0 && (close(ar[1] + ar[3], br[1]) || close(br[1] + br[3], ar[1]))) {
							double y = close(ar[1] + ar[3], br[1]) ? br[1] : ar[1];
							double x = Math.floor((lowX + highX) / 10.0) * 5.0;
							p1 = new double[] {x, y};
							p2 = new double[] {x + 5.0, y};
						}
					}
				}
			}
			if (p1 != null && p2 != null) {
				out.add(new DoorLine(str(edge.getOrDefault("key", from + "-" + to)), al, from, to, p1[0], p1[1], p2[0],
						p2[1]));
			}
		}
		for (Map<String, Object> d : maps(p.get("doors"))) {
			double[] p1 = pair(d.get("from_ft")), p2 = pair(d.get("to_ft"));
			if (p1 != null && p2 != null) {
				out.add(new DoorLine(str(d.getOrDefault("key", "door")), intVal(d.get("level"), defaultLevel), "", "",
						p1[0], p1[1], p2[0], p2[1]));
			}
		}
		return out;
	}

	private static Map<String, Object> findContainingRoom(
		ResolvedProp pr, Map<String, Map<String, Object>> roomByKey, Map<String, double[]> roomRects,
		int defaultLevel) {
		if (!pr.roomKey.isBlank() && roomByKey.containsKey(pr.roomKey)) {
			return roomByKey.get(pr.roomKey);
		}
		for (var e : roomByKey.entrySet()) {
			if (intVal(e.getValue().get("level"), defaultLevel) == pr.level
					&& insideRect(roomRects.get(e.getKey()), pr.cx, pr.cy)) {
				return e.getValue();
			}
		}
		return null;
	}

	private static double[] findContainingRoomRect(
		ResolvedProp pr, Map<String, Map<String, Object>> roomByKey, Map<String, double[]> roomRects,
		int defaultLevel) {
		if (!pr.roomKey.isBlank() && roomRects.containsKey(pr.roomKey)) {
			return roomRects.get(pr.roomKey);
		}
		for (var e : roomByKey.entrySet()) {
			if (intVal(e.getValue().get("level"), defaultLevel) == pr.level
					&& insideRect(roomRects.get(e.getKey()), pr.cx, pr.cy)) {
				return roomRects.get(e.getKey());
			}
		}
		return null;
	}

	private static boolean insideRect(double[] r, double x, double y) {
		return r != null && x >= r[0] - 0.15 && x <= r[0] + r[2] + 0.15 && y >= r[1] - 0.15 && y <= r[1] + r[3] + 0.15;
	}

	private static boolean nearRectPerimeter(double[] r, double x, double y, double tol) {
		if (x < r[0] - tol || x > r[0] + r[2] + tol || y < r[1] - tol || y > r[1] + r[3] + tol) {
			return false;
		}
		double d = Math.min(Math.min(Math.abs(x - r[0]), Math.abs(x - (r[0] + r[2]))),
				Math.min(Math.abs(y - r[1]), Math.abs(y - (r[1] + r[3]))));
		return d <= tol;
	}

	private static String nearestWallName(double[] r, double x, double y) {
		double dN = Math.abs(y - (r[1] + r[3]));
		double dS = Math.abs(y - r[1]);
		double dE = Math.abs(x - (r[0] + r[2]));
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

	private static double clearanceToRoomWall(double[] r, double cx, double cy, double dx, double dy) {
		if (Math.abs(dx) > 0.5) {
			return dx > 0 ? (r[0] + r[2]) - cx : cx - r[0];
		}
		return dy > 0 ? (r[1] + r[3]) - cy : cy - r[1];
	}

	private static boolean boxesOverlap(
		double ax0, double ay0, double ax1, double ay1, double bx0, double by0, double bx1, double by1) {
		return ax0 < bx1 && ax1 > bx0 && ay0 < by1 && ay1 > by0;
	}

	private static double distToSegment(double px, double py, double x1, double y1, double x2, double y2) {
		double dx = x2 - x1, dy = y2 - y1;
		double len2 = dx * dx + dy * dy;
		if (len2 < 1e-9) {
			return StrictMath.hypot(px - x1, py - y1);
		}
		double t = Math.max(0.0, Math.min(1.0, ((px - x1) * dx + (py - y1) * dy) / len2));
		return StrictMath.hypot(px - (x1 + t * dx), py - (y1 + t * dy));
	}

	private static String fmt(double v) {
		return v == Math.rint(v) ? String.valueOf((long) v) : String.format(Locale.ROOT, "%.1f", v);
	}
}
