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

/**
 * Resolves declarative architectural authoring shorthands on behalf of the GM/narrator model during
 * {@code map_preparation:BEGIN} and {@code map_preparation:REVISE}:
 * <ul>
 * <li>Structural shell inheritance across floors ({@code over_room}, {@code under_room},
 * {@code shell_of}, optional {@code jetty_ft})</li>
 * <li>Shared-wall doorway sizing/positioning ({@code along}, {@code offset_ft}, {@code width_ft},
 * {@code swing}) and aligned multi-floor stair/ladder/trapdoor portals</li>
 * <li>Relational wall, corner, room-center, counter-aisle and {@code relative_to} prop placement
 * with automatic room-facing {@code rotation_deg} and doorway avoidance</li>
 * <li>Automatic upper-story masonry {@code chimney_flue} stack projection above indoor hearths</li>
 * <li>Automatic {@code geometry.bounds_ft} calculation when all rooms have shapes</li>
 * </ul>
 */
public final class MapLayoutHelpers {

	private MapLayoutHelpers() {
	}

	public static void expandProposal(Map<String, Object> proposal) {
		if (proposal == null) {
			return;
		}
		String kind = str(proposal.get("kind")).toUpperCase(Locale.ROOT);
		String stage = str(proposal.getOrDefault("stage", "SCENE")).toUpperCase(Locale.ROOT);
		if ("REGION".equals(kind) || "REGION".equals(stage) || "BLUEPRINT".equals(stage)) {
			return;
		}

		// 1. Structural shell inheritance (over_room / under_room / shell_of + optional jetty_ft)
		resolveShellInheritance(proposal);

		// 2. Shared-wall connections, inline wall doors & aligned multi-floor portals
		resolveConnections(proposal);
		resolveInlineDoors(proposal);

		// 3. Composable room furnishing kits (expands room.furnish aware of room shapes, doors & stairs)
		MapBuildingGrammars.expandRoomFurnishings(proposal);

		// 4. Relational placement for objects, decor, rewards & lights + chimney stack projection
		resolveRelationalPlacements(proposal);
		projectChimneyStacks(proposal);
		reconcileKitExteriorWindows(proposal);

		// 5. Auto-compute geometry.bounds_ft when omitted and rooms have concrete shapes
		ensureBoundsIfRealized(proposal);
	}

	/**
	 * Clears helper-computed coordinates on anchored rooms, connections, props, and auto-bounds
	 * prior to re-expansion during {@code map_preparation:REVISE} (unless {@code incoming}
	 * explicitly pinned concrete coordinates), so editing {@code wall}/{@code along}/{@code corner}
	 * or adding new rooms/doors re-flows anchored items cleanly.
	 */
	public static void prepareRevision(Map<String, Object> merged, Map<String, Object> incoming) {
		if (merged == null) {
			return;
		}
		Map<String, Object> inc = incoming == null ? Map.of() : incoming;

		// 1. Rooms with over_room / under_room / shell_of
		if (merged.containsKey("rooms")) {
			Map<String, Map<String, Object>> incRooms = indexByKey(maps(inc.get("rooms")));
			List<Map<String, Object>> rooms = maps(merged.get("rooms"));
			boolean changed = false;
			for (Map<String, Object> r : rooms) {
				Map<String, Object> ir = incRooms.get(str(r.get("key")));
				if (ir != null && (ir.containsKey("rect_ft") || ir.containsKey("polygon_ft"))) {
					r.remove("shell_resolved");
					changed = true;
				} else if (Boolean.TRUE.equals(r.get("shell_resolved"))) {
					r.remove("rect_ft");
					changed = true;
				}
			}
			if (changed) {
				merged.put("rooms", rooms);
			}
		}

		// 2. Connections with helper-computed door spans or portal coordinates
		if (merged.containsKey("connections")) {
			Map<String, Map<String, Object>> incEdges = indexByKey(maps(inc.get("connections")));
			List<Map<String, Object>> edges = maps(merged.get("connections"));
			boolean changed = false;
			for (Map<String, Object> e : edges) {
				Map<String, Object> ie = incEdges.get(str(e.get("key")));
				boolean explicitCoords = ie != null
						&& (ie.containsKey("from_ft") || ie.containsKey("to_ft") || ie.containsKey("from_position_ft")
								|| ie.containsKey("to_position_ft") || ie.containsKey("position_ft"));
				if (explicitCoords) {
					e.remove("anchor_resolved");
					changed = true;
				} else if (Boolean.TRUE.equals(e.get("anchor_resolved"))) {
					e.remove("from_ft");
					e.remove("to_ft");
					e.remove("from_position_ft");
					e.remove("to_position_ft");
					changed = true;
				}
			}
			if (changed) {
				merged.put("connections", edges);
			}
		}

		// 3. Anchored objects, decor, rewards & lights
		for (String layer : List.of("objects", "decor", "rewards", "lights")) {
			if (!merged.containsKey(layer)) {
				continue;
			}
			Map<String, Map<String, Object>> incItems = indexByKey(maps(inc.get(layer)));
			List<Map<String, Object>> items = maps(merged.get(layer));
			boolean changed = false;
			for (Map<String, Object> item : items) {
				Map<String, Object> ii = incItems.get(str(item.get("key")));
				if (ii != null && ii.containsKey("rotation_deg")) {
					item.remove("auto_rotation");
					changed = true;
				}
				if (ii != null && hasExplicitPosition(ii)) {
					item.remove("anchor_resolved");
					item.remove("auto_rotation");
					changed = true;
				} else if (Boolean.TRUE.equals(item.get("anchor_resolved"))) {
					item.remove("rect_ft");
					item.remove("position_ft");
					item.remove("x_ft");
					item.remove("y_ft");
					if (Boolean.TRUE.equals(item.get("auto_rotation"))) {
						item.remove("rotation_deg");
					}
					changed = true;
				}
			}
			if (changed) {
				merged.put(layer, items);
			}
		}

		// 4. Auto-computed geometry.bounds_ft
		Map<String, Object> geom = new LinkedHashMap<>(obj(merged.get("geometry")));
		Map<String, Object> incGeom = obj(inc.get("geometry"));
		if (inc.containsKey("bounds_ft") || incGeom.containsKey("bounds_ft")) {
			geom.remove("auto_bounds");
			merged.put("geometry", geom);
		} else if (Boolean.TRUE.equals(geom.get("auto_bounds"))) {
			geom.remove("bounds_ft");
			merged.put("geometry", geom);
		}
	}

	private static Map<String, Map<String, Object>> indexByKey(List<Map<String, Object>> list) {
		Map<String, Map<String, Object>> out = new LinkedHashMap<>();
		for (Map<String, Object> m : list) {
			String k = str(m.get("key"));
			if (!k.isBlank()) {
				out.put(k, m);
			}
		}
		return out;
	}

	// =========================================================================
	// 1. Shell / Footprint Inheritance Across Floors
	// =========================================================================

	private static void resolveShellInheritance(Map<String, Object> p) {
		List<Map<String, Object>> rooms = maps(p.get("rooms"));
		if (rooms.isEmpty()) {
			return;
		}
		boolean changed = false;
		for (Map<String, Object> room : rooms) {
			if (roomRect(p, room) != null || !points(roomShape(p, room).get("polygon_ft")).isEmpty()) {
				continue;
			}
			List<String> refs = new ArrayList<>();
			for (String field : List.of("over_room", "under_room", "shell_of")) {
				Object v = room.get(field);
				if (v instanceof String s && !s.isBlank()) {
					refs.add(s.trim());
				} else if (v instanceof List<?> list) {
					for (Object item : list) {
						if (item != null && !item.toString().isBlank()) {
							refs.add(item.toString().trim());
						}
					}
				}
			}
			if (refs.isEmpty()) {
				continue;
			}
			double minX = Double.POSITIVE_INFINITY, minY = Double.POSITIVE_INFINITY;
			double maxX = Double.NEGATIVE_INFINITY, maxY = Double.NEGATIVE_INFINITY;
			for (String refKey : refs) {
				Map<String, Object> target = findByKey(rooms, refKey);
				double[] r = target == null ? null : roomRect(p, target);
				if (r != null) {
					minX = Math.min(minX, r[0]);
					minY = Math.min(minY, r[1]);
					maxX = Math.max(maxX, r[0] + r[2]);
					maxY = Math.max(maxY, r[1] + r[3]);
				}
			}
			if (!Double.isFinite(minX) || maxX <= minX || maxY <= minY) {
				continue;
			}
			double jetty = num(room.get("jetty_ft"), 0.0);
			if (jetty != 0.0) {
				minX -= jetty;
				minY -= jetty;
				maxX += jetty;
				maxY += jetty;
			}
			room.put("rect_ft", List.of(minX, minY, maxX - minX, maxY - minY));
			room.put("shell_resolved", true);
			changed = true;
		}
		if (changed) {
			p.put("rooms", rooms);
		}
	}

	// =========================================================================
	// 2. Shared-Wall Doors & Aligned Multi-Floor Portals
	// =========================================================================

	static void resolveConnections(Map<String, Object> p) {
		List<Map<String, Object>> rooms = maps(p.get("rooms"));
		List<Map<String, Object>> connections = maps(p.get("connections"));
		if (rooms.isEmpty() || connections.isEmpty()) {
			return;
		}
		int defaultLevel = firstLevel(p);
		boolean changed = false;
		for (Map<String, Object> edge : connections) {
			String rawEdgeKind = str(edge.get("kind")).trim().toUpperCase(Locale.ROOT);
			if ("GATE".equals(rawEdgeKind) || "DOUBLE_DOOR".equals(rawEdgeKind) || "DOUBLE".equals(rawEdgeKind)) {
				edge.put("kind", "DOOR");
				edge.putIfAbsent("variant", rawEdgeKind);
				edge.putIfAbsent("width_ft", 10.0);
				changed = true;
			} else if ("LADDER".equals(rawEdgeKind) || "TRAPDOOR".equals(rawEdgeKind) || "HATCH".equals(rawEdgeKind)) {
				edge.put("kind", "STAIRS");
				edge.putIfAbsent("variant", rawEdgeKind);
				changed = true;
			}
			Map<String, Object> a = findByKey(rooms, str(edge.get("from")));
			Map<String, Object> b = findByKey(rooms, str(edge.get("to")));
			if (a == null || b == null) {
				continue;
			}
			int al = intVal(a.get("level"), defaultLevel);
			int bl = intVal(b.get("level"), defaultLevel);
			String kind = (str(edge.getOrDefault("kind", al != bl ? "STAIRS" : "DOOR")) + " "
					+ str(edge.getOrDefault("variant", ""))).toUpperCase(Locale.ROOT);
			boolean crossLevel = al != bl || kind.contains("PORTAL") || kind.contains("STAIRS")
					|| kind.contains("LADDER") || kind.contains("TRAPDOOR") || kind.contains("HATCH")
					|| edge.containsKey("from_position_ft") || edge.containsKey("to_position_ft")
					|| edge.containsKey("position_ft");
			if (crossLevel) {
				double[] shared = pair(edge.get("position_ft"));
				double[] fromPt = pair(edge.get("from_position_ft"));
				double[] toPt = pair(edge.get("to_position_ft"));
				if (shared != null) {
					if (fromPt == null) {
						fromPt = shared;
					}
					if (toPt == null) {
						toPt = shared;
					}
				} else if (fromPt != null && toPt == null) {
					toPt = fromPt;
				} else if (toPt != null && fromPt == null) {
					fromPt = toPt;
				} else if (fromPt == null) {
					double[] aligned = findAlignedPortalCell(p, a, b, edge);
					if (aligned != null) {
						fromPt = aligned;
						toPt = aligned;
					}
				}
				if (fromPt != null && !edge.containsKey("from_position_ft")) {
					edge.put("from_position_ft", List.of(fromPt[0], fromPt[1]));
					edge.put("anchor_resolved", true);
					changed = true;
				}
				if (toPt != null && !edge.containsKey("to_position_ft")) {
					edge.put("to_position_ft", List.of(toPt[0], toPt[1]));
					edge.put("anchor_resolved", true);
					changed = true;
				}
				continue;
			}

			// Same-level doorway with optional along / offset_ft / width_ft
			if (pair(edge.get("from_ft")) != null && pair(edge.get("to_ft")) != null) {
				continue;
			}
			Map<String, Object> geom = obj(edge.get("geometry"));
			if (pair(geom.get("from_ft")) != null && pair(geom.get("to_ft")) != null) {
				continue;
			}
			boolean hasDoorHints = edge.containsKey("along") || edge.containsKey("offset_ft")
					|| edge.containsKey("width_ft") || edge.containsKey("swing");
			if (!hasDoorHints) {
				continue; // Default centered 5ft shared-wall opening in MapAuthoringService handles plain edges
			}
			double[] ar = roomRect(p, a);
			double[] br = roomRect(p, b);
			if (ar == null || br == null) {
				continue;
			}
			double widthFt = Math.max(5.0, Math.rint(num(edge.get("width_ft"), 5.0) / 5.0) * 5.0);
			double[][] seg = sharedWallDoorSegment(ar, br, widthFt, edge);
			if (seg != null) {
				edge.put("from_ft", List.of(seg[0][0], seg[0][1]));
				edge.put("to_ft", List.of(seg[1][0], seg[1][1]));
				edge.put("anchor_resolved", true);
				changed = true;
			}
		}
		if (changed) {
			p.put("connections", connections);
		}
	}

	private static void resolveInlineDoors(Map<String, Object> p) {
		if (!p.containsKey("doors")) {
			return;
		}
		List<Map<String, Object>> rooms = maps(p.get("rooms"));
		List<Map<String, Object>> doors = maps(p.get("doors"));
		boolean changed = false;
		int defaultLevel = firstLevel(p);
		for (Map<String, Object> door : doors) {
			if (pair(door.get("from_ft")) != null && pair(door.get("to_ft")) != null) {
				continue;
			}
			Map<String, Object> room = findByKey(rooms, str(door.get("room")));
			String wall = normalizeWall(door.get("wall"));
			double[] r = room == null ? null : roomRect(p, room);
			if (r == null || wall.isEmpty()) {
				continue;
			}
			door.putIfAbsent("level", intVal(room.get("level"), defaultLevel));
			double widthFt = Math.max(3.0, num(door.get("width_ft"), 5.0));
			boolean horizontal = "NORTH".equals(wall) || "SOUTH".equals(wall);
			double low = horizontal ? r[0] : r[1];
			double high = horizontal ? r[0] + r[2] : r[1] + r[3];
			double start = spanStart(low, high, widthFt, door, true);
			if (!Double.isFinite(start)) {
				continue;
			}
			if (horizontal) {
				double y = "NORTH".equals(wall) ? r[1] + r[3] : r[1];
				door.put("from_ft", List.of(start, y));
				door.put("to_ft", List.of(start + widthFt, y));
			} else {
				double x = "EAST".equals(wall) ? r[0] + r[2] : r[0];
				door.put("from_ft", List.of(x, start));
				door.put("to_ft", List.of(x, start + widthFt));
			}
			changed = true;
		}
		if (changed) {
			p.put("doors", doors);
		}
	}

	private static double[][] sharedWallDoorSegment(
		double[] ar, double[] br, double widthFt, Map<String, Object> edge) {
		double lowY = Math.max(ar[1], br[1]);
		double highY = Math.min(ar[1] + ar[3], br[1] + br[3]);
		if (highY - lowY >= widthFt - 1e-6 && (close(ar[0] + ar[2], br[0]) || close(br[0] + br[2], ar[0]))) {
			double x = close(ar[0] + ar[2], br[0]) ? br[0] : ar[0];
			double y = spanStart(lowY, highY, widthFt, edge, true);
			if (Double.isFinite(y)) {
				return new double[][] {{x, y}, {x, y + widthFt}};
			}
		}
		double lowX = Math.max(ar[0], br[0]);
		double highX = Math.min(ar[0] + ar[2], br[0] + br[2]);
		if (highX - lowX >= widthFt - 1e-6 && (close(ar[1] + ar[3], br[1]) || close(br[1] + br[3], ar[1]))) {
			double y = close(ar[1] + ar[3], br[1]) ? br[1] : ar[1];
			double x = spanStart(lowX, highX, widthFt, edge, true);
			if (Double.isFinite(x)) {
				return new double[][] {{x, y}, {x + widthFt, y}};
			}
		}
		return null;
	}

	private static double spanStart(
		double low, double high, double widthFt, Map<String, Object> spec, boolean snap5Ft) {
		double avail = high - low - widthFt;
		if (avail < -1e-6) {
			return Double.NaN;
		}
		double raw;
		if (spec.get("offset_ft") instanceof Number off) {
			raw = low + Math.max(0.0, Math.min(avail, off.doubleValue()));
		} else {
			double along = Math.max(0.0, Math.min(1.0, num(spec.get("along"), 0.5)));
			raw = low + Math.max(0.0, avail) * along;
		}
		if (!snap5Ft) {
			return raw;
		}
		double minGrid = Math.ceil((low - 1e-6) / 5.0) * 5.0;
		double maxGrid = Math.floor((high - widthFt + 1e-6) / 5.0) * 5.0;
		if (maxGrid < minGrid) {
			return Double.NaN;
		}
		double snapped = Math.rint(raw / 5.0) * 5.0;
		return Math.max(minGrid, Math.min(maxGrid, snapped));
	}

	private static double[] findAlignedPortalCell(
		Map<String, Object> p, Map<String, Object> a, Map<String, Object> b, Map<String, Object> edge) {
		double[] ar = roomRect(p, a);
		double[] br = roomRect(p, b);
		if (ar == null || br == null) {
			return null;
		}
		double ox0 = Math.max(ar[0], br[0]);
		double oy0 = Math.max(ar[1], br[1]);
		double ox1 = Math.min(ar[0] + ar[2], br[0] + br[2]);
		double oy1 = Math.min(ar[1] + ar[3], br[1] + br[3]);
		if (ox1 - ox0 < 5.0 - 1e-6 || oy1 - oy0 < 5.0 - 1e-6) {
			return null;
		}
		double minGx = Math.ceil((ox0 - 1e-6) / 5.0) * 5.0;
		double maxGx = Math.floor((ox1 - 5.0 + 1e-6) / 5.0) * 5.0;
		double minGy = Math.ceil((oy0 - 1e-6) / 5.0) * 5.0;
		double maxGy = Math.floor((oy1 - 5.0 + 1e-6) / 5.0) * 5.0;
		if (maxGx < minGx || maxGy < minGy) {
			return null;
		}
		String corner = str(edge.get("corner")).trim().toUpperCase(Locale.ROOT);
		if ("NE".equals(corner)) {
			return new double[] {maxGx, maxGy};
		}
		if ("NW".equals(corner)) {
			return new double[] {minGx, maxGy};
		}
		if ("SE".equals(corner)) {
			return new double[] {maxGx, minGy};
		}
		if ("SW".equals(corner)) {
			return new double[] {minGx, minGy};
		}
		String wall = normalizeWall(edge.get("wall"));
		double along = Math.max(0.0, Math.min(1.0, num(edge.get("along"), 0.8)));
		if ("EAST".equals(wall)) {
			return new double[] {maxGx, snapGrid5(minGy + (maxGy - minGy) * along, minGy, maxGy)};
		}
		if ("WEST".equals(wall)) {
			return new double[] {minGx, snapGrid5(minGy + (maxGy - minGy) * along, minGy, maxGy)};
		}
		if ("NORTH".equals(wall)) {
			return new double[] {snapGrid5(minGx + (maxGx - minGx) * along, minGx, maxGx), maxGy};
		}
		if ("SOUTH".equals(wall)) {
			return new double[] {snapGrid5(minGx + (maxGx - minGx) * along, minGx, maxGx), minGy};
		}
		// Default: tuck stair cleanly into the NE corner of the shared floor overlap
		return new double[] {maxGx, maxGy};
	}

	private static double snapGrid5(double v, double lo, double hi) {
		return Math.max(lo, Math.min(hi, Math.rint(v / 5.0) * 5.0));
	}

	// =========================================================================
	// 3. Relational Wall, Corner, Center & Relative Prop Placement
	// =========================================================================

	private record DoorSpan(String wall, double from, double to) {
	}

	private record PlacedItem(String key, String roomKey, int level, double cx, double cy, double localW, double localH,
			double worldW, double worldH, double rotDeg, String propId) {
	}

	private static void resolveRelationalPlacements(Map<String, Object> p) {
		List<Map<String, Object>> rooms = maps(p.get("rooms"));
		if (rooms.isEmpty()) {
			return;
		}
		int defaultLevel = firstLevel(p);
		Map<String, List<DoorSpan>> roomDoors = collectRoomDoorSpans(p, rooms, defaultLevel);
		Map<String, PlacedItem> placedByKey = new LinkedHashMap<>();

		// Inherit level from room on all items (including explicitly positioned ones!) and index explicit placements
		for (String layer : List.of("objects", "decor", "rewards", "lights")) {
			if (!p.containsKey(layer)) {
				continue;
			}
			boolean objectLayer = "objects".equals(layer) || "rewards".equals(layer);
			List<Map<String, Object>> items = maps(p.get(layer));
			boolean levelFilled = false;
			for (Map<String, Object> item : items) {
				if (!item.containsKey("level") && item.get("room") != null) {
					Map<String, Object> r = findByKey(rooms, str(item.get("room")));
					if (r != null) {
						item.put("level", intVal(r.get("level"), defaultLevel));
						levelFilled = true;
					}
				}
				PlacedItem existing = extractExplicitPlacement(p, rooms, item, objectLayer, defaultLevel);
				if (existing != null && !existing.key.isBlank()) {
					placedByKey.put(existing.key, existing);
				}
			}
			if (levelFilled) {
				p.put(layer, items);
			}
		}

		// Pass 1: Wall, corner, center & stack_with anchors
		for (String layer : List.of("objects", "decor", "rewards", "lights")) {
			if (!p.containsKey(layer)) {
				continue;
			}
			boolean objectLayer = "objects".equals(layer) || "rewards".equals(layer);
			boolean lightLayer = "lights".equals(layer);
			List<Map<String, Object>> items = maps(p.get(layer));
			boolean changed = false;
			for (Map<String, Object> item : items) {
				if (hasExplicitPosition(item) || item.containsKey("relative_to")) {
					continue;
				}
				PlacedItem resolved = resolveRoomAnchoredItem(p, rooms, roomDoors, placedByKey, item, objectLayer,
						lightLayer, defaultLevel);
				if (resolved != null) {
					applyPlacement(item, resolved, objectLayer, lightLayer);
					if (!resolved.key.isBlank()) {
						placedByKey.put(resolved.key, resolved);
					}
					changed = true;
				}
			}
			if (changed) {
				p.put(layer, items);
			}
		}

		// Pass 2: relative_to placements (e.g. rug in front of hearth, stools in front of bar, chair at desk)
		for (String layer : List.of("objects", "decor", "rewards", "lights")) {
			if (!p.containsKey(layer)) {
				continue;
			}
			boolean objectLayer = "objects".equals(layer) || "rewards".equals(layer);
			boolean lightLayer = "lights".equals(layer);
			List<Map<String, Object>> items = maps(p.get(layer));
			boolean changed = false;
			for (Map<String, Object> item : items) {
				if (hasExplicitPosition(item) || !item.containsKey("relative_to")) {
					continue;
				}
				PlacedItem target = placedByKey.get(str(item.get("relative_to")));
				if (target == null) {
					continue;
				}
				PlacedItem resolved = resolveRelativeItem(p, rooms, target, item, objectLayer, lightLayer);
				if (resolved != null) {
					applyPlacement(item, resolved, objectLayer, lightLayer);
					if (!resolved.key.isBlank()) {
						placedByKey.put(resolved.key, resolved);
					}
					changed = true;
				}
			}
			if (changed) {
				p.put(layer, items);
			}
		}
	}

	private static PlacedItem resolveRoomAnchoredItem(
		Map<String, Object> p, List<Map<String, Object>> rooms, Map<String, List<DoorSpan>> roomDoors,
		Map<String, PlacedItem> placedByKey, Map<String, Object> item, boolean objectLayer, boolean lightLayer,
		int defaultLevel) {
		String stackKey = str(item.get("stack_with"));
		if (!stackKey.isBlank() && placedByKey.containsKey(stackKey)) {
			PlacedItem base = placedByKey.get(stackKey);
			Map<String, Object> room = findByKey(rooms, str(item.get("room")));
			int lvl = room != null ? intVal(room.get("level"), defaultLevel)
					: intVal(item.get("level"), base.level + 1);
			MapPropCatalog.PropSpec spec = MapPropCatalog.resolve(item);
			String propId = spec != null ? spec.id() : str(item.get("prop"));
			double localW = num(item.get("width_ft"), spec != null ? spec.defaultWidthFt() : base.localW);
			double localH = num(item.get("height_ft"), spec != null ? spec.defaultHeightFt() : base.localH);
			double rot = item.containsKey("rotation_deg") ? num(item.get("rotation_deg"), base.rotDeg) : base.rotDeg;
			boolean qt = isQuarterTurn(rot);
			double worldW = qt ? localH : localW;
			double worldH = qt ? localW : localH;
			double cx = base.cx, cy = base.cy;
			double[] r = room == null ? null : roomRect(p, room);
			if (r != null && objectLayer) {
				cx = clamp(cx, r[0] + worldW * 0.5, r[0] + r[2] - worldW * 0.5);
				cy = clamp(cy, r[1] + worldH * 0.5, r[1] + r[3] - worldH * 0.5);
			}
			return new PlacedItem(str(item.get("key")), room == null ? base.roomKey : str(room.get("key")), lvl, cx, cy,
					localW, localH, worldW, worldH, rot, propId);
		}

		Map<String, Object> room = findByKey(rooms, str(item.get("room")));
		if (room == null) {
			return null;
		}
		String wall = normalizeWall(item.get("wall"));
		String corner = str(item.get("corner")).trim().toUpperCase(Locale.ROOT);
		String anchor = str(item.get("anchor")).trim().toUpperCase(Locale.ROOT);
		if (wall.isEmpty() && corner.isEmpty() && anchor.isEmpty() && !item.containsKey("aisle_ft")) {
			return null;
		}
		double[] r = roomRect(p, room);
		if (r == null) {
			return null;
		}
		String roomKey = str(room.get("key"));
		int level = intVal(item.get("level"), intVal(room.get("level"), defaultLevel));
		MapPropCatalog.PropSpec spec = lightLayer ? null : MapPropCatalog.resolve(item);
		String propId = spec != null ? spec.id() : str(item.get("prop")).toLowerCase(Locale.ROOT);
		double localW = lightLayer ? 1.0 : num(item.get("width_ft"), spec != null ? spec.defaultWidthFt() : 3.0);
		double localH = lightLayer ? 1.0 : num(item.get("height_ft"), spec != null ? spec.defaultHeightFt() : 3.0);

		// Resolve effective wall when corner or aisle_ft is supplied without wall
		String effectiveWall = wall;
		if (effectiveWall.isEmpty() && !corner.isEmpty()) {
			effectiveWall = corner.startsWith("N") ? "NORTH" : corner.startsWith("S") ? "SOUTH" : "";
		}
		if (effectiveWall.isEmpty() && "NORTH".equals(anchor)) {
			effectiveWall = "NORTH";
		} else if (effectiveWall.isEmpty() && "SOUTH".equals(anchor)) {
			effectiveWall = "SOUTH";
		} else if (effectiveWall.isEmpty() && "EAST".equals(anchor)) {
			effectiveWall = "EAST";
		} else if (effectiveWall.isEmpty() && "WEST".equals(anchor)) {
			effectiveWall = "WEST";
		}

		double rotDeg;
		if (item.containsKey("rotation_deg")) {
			rotDeg = num(item.get("rotation_deg"), 0.0);
		} else if (!effectiveWall.isEmpty()) {
			rotDeg = autoWallRotation(propId, effectiveWall);
		} else {
			rotDeg = 0.0;
		}
		boolean qt = isQuarterTurn(rotDeg);
		double worldW = qt ? localH : localW;
		double worldH = qt ? localW : localH;

		double cx = r[0] + r[2] * 0.5;
		double cy = r[1] + r[3] * 0.5;

		if (!corner.isEmpty()) {
			double inset = num(item.get("inset_ft"), 0.38);
			boolean west = corner.endsWith("W");
			boolean north = corner.startsWith("N");
			String horizWall = north ? "NORTH" : "SOUTH";
			String vertWall = west ? "WEST" : "EAST";
			cx = west ? r[0] + worldW * 0.5 + inset : r[0] + r[2] - worldW * 0.5 - inset;
			cy = north ? r[1] + r[3] - worldH * 0.5 - inset : r[1] + worldH * 0.5 + inset;
			// Slide clear of any doorway on EITHER wall meeting at this corner
			List<DoorSpan> spans = roomDoors.getOrDefault(roomKey, List.of());
			cx = avoidDoorways(cx, worldW, r[0] + inset, r[0] + r[2] - inset, horizWall, spans);
			double vertWallX = west ? r[0] : r[0] + r[2];
			if (Math.abs(cx - vertWallX) < worldW * 0.5 + 2.6) {
				boolean hitsVertDoor = false;
				for (DoorSpan ds : spans) {
					if (vertWall.equals(ds.wall) && cy + worldH * 0.5 + 1.4 > ds.from
							&& cy - worldH * 0.5 - 1.4 < ds.to) {
						hitsVertDoor = true;
						break;
					}
				}
				if (hitsVertDoor) {
					if (r[2] >= r[3] && r[2] >= worldW + 8.0) {
						cx = west ? Math.max(cx, r[0] + 3.6 + worldW * 0.5)
								: Math.min(cx, r[0] + r[2] - 3.6 - worldW * 0.5);
						cx = avoidDoorways(cx, worldW, r[0] + inset, r[0] + r[2] - inset, horizWall, spans);
					} else {
						cy = avoidDoorways(cy, worldH, r[1] + inset, r[1] + r[3] - inset, vertWall, spans);
					}
				}
			}
		} else if (!effectiveWall.isEmpty()) {
			boolean horizontal = "NORTH".equals(effectiveWall) || "SOUTH".equals(effectiveWall);
			double spanLen = horizontal ? worldW : worldH;
			double depthLen = horizontal ? worldH : worldW;
			double wallPad = (!objectLayer && "window".equals(propId)) ? 0.0 : 0.38;
			double wallLow = (horizontal ? r[0] : r[1]) + wallPad;
			double wallHigh = (horizontal ? r[0] + r[2] : r[1] + r[3]) - wallPad;

			// Determine perpendicular inset from wall centerline (0.38 ft clears half the 0.72 ft wall thickness)
			double inset;
			if (!objectLayer && "window".equals(propId)) {
				inset = -depthLen * 0.5; // Centered right on the architectural wall line
			} else if (!objectLayer && ("torch_sconce".equals(propId) || "banner".equals(propId))) {
				inset = 0.25;
			} else if ("bar_counter".equals(propId) && !item.containsKey("inset_ft")) {
				double maxAisle = Math.max(0.38, (horizontal ? r[3] : r[2]) - depthLen - 4.0);
				inset = Math.min(maxAisle, num(item.get("aisle_ft"), 4.5));
			} else if (item.containsKey("aisle_ft")) {
				inset = num(item.get("aisle_ft"), 4.0);
			} else {
				inset = num(item.get("inset_ft"), 0.38);
			}

			// Determine position along the wall (leaving bartender pass-through at one end of bar_counter!)
			double marginLow = wallLow + spanLen * 0.5;
			double marginHigh = wallHigh - spanLen * 0.5;
			if ("bar_counter".equals(propId) && !item.containsKey("along") && !item.containsKey("offset_ft")
					&& (wallHigh - wallLow) >= spanLen + 4.0) {
				// Anchor near one end so a clear >=4 ft server opening remains at the other end
				marginLow = wallLow + spanLen * 0.5 + 0.5;
				marginHigh = Math.max(marginLow, wallHigh - spanLen * 0.5 - 4.0);
			}
			double alongCoord;
			if (marginHigh <= marginLow) {
				alongCoord = (wallLow + wallHigh) * 0.5;
			} else if (item.get("offset_ft") instanceof Number off) {
				alongCoord = clamp(wallLow + spanLen * 0.5 + off.doubleValue(), marginLow, marginHigh);
			} else {
				double along = clamp(num(item.get("along"), "bar_counter".equals(propId) ? 0.15 : 0.5), 0.0, 1.0);
				alongCoord = marginLow + (marginHigh - marginLow) * along;
			}
			// Automatically slide clear of doorways on this wall (and opposite-wall 5 ft landings in shallow rooms!)
			if (!item.containsKey("offset_ft")) {
				double roomDepth = horizontal ? r[3] : r[2];
				List<DoorSpan> wallSpans = new ArrayList<>(roomDoors.getOrDefault(roomKey, List.of()));
				if (objectLayer && roomDepth - (depthLen + inset) < 5.2) {
					String opp = "NORTH".equals(effectiveWall) ? "SOUTH"
							: "SOUTH".equals(effectiveWall) ? "NORTH" : "EAST".equals(effectiveWall) ? "WEST" : "EAST";
					for (DoorSpan ds : roomDoors.getOrDefault(roomKey, List.of())) {
						if (opp.equals(ds.wall)) {
							wallSpans.add(new DoorSpan(effectiveWall, ds.from, ds.to));
						}
					}
				}
				alongCoord = avoidDoorways(alongCoord, spanLen, wallLow, wallHigh, effectiveWall, wallSpans);
			}

			if ("NORTH".equals(effectiveWall)) {
				cx = alongCoord;
				cy = r[1] + r[3] - depthLen * 0.5 - inset;
			} else if ("SOUTH".equals(effectiveWall)) {
				cx = alongCoord;
				cy = r[1] + depthLen * 0.5 + inset;
			} else if ("EAST".equals(effectiveWall)) {
				cx = r[0] + r[2] - depthLen * 0.5 - inset;
				cy = alongCoord;
			} else {
				cx = r[0] + depthLen * 0.5 + inset;
				cy = alongCoord;
			}
		} else {
			// anchor: CENTER (with optional dx_ft, dy_ft)
			cx = r[0] + r[2] * 0.5 + num(item.get("dx_ft"), 0.0);
			cy = r[1] + r[3] * 0.5 + num(item.get("dy_ft"), 0.0);
		}

		if (objectLayer) {
			cx = clamp(cx, r[0] + worldW * 0.5, r[0] + r[2] - worldW * 0.5);
			cy = clamp(cy, r[1] + worldH * 0.5, r[1] + r[3] - worldH * 0.5);
		}
		return new PlacedItem(str(item.get("key")), roomKey, level, cx, cy, localW, localH, worldW, worldH, rotDeg,
				propId);
	}

	private static PlacedItem resolveRelativeItem(
		Map<String, Object> p, List<Map<String, Object>> rooms, PlacedItem target, Map<String, Object> item,
		boolean objectLayer, boolean lightLayer) {
		MapPropCatalog.PropSpec spec = lightLayer ? null : MapPropCatalog.resolve(item);
		String propId = spec != null ? spec.id() : str(item.get("prop")).toLowerCase(Locale.ROOT);
		double localW = lightLayer ? 1.0 : num(item.get("width_ft"), spec != null ? spec.defaultWidthFt() : 2.5);
		double localH = lightLayer ? 1.0 : num(item.get("height_ft"), spec != null ? spec.defaultHeightFt() : 2.5);

		String side = str(item.getOrDefault("side", "FRONT")).trim().toUpperCase(Locale.ROOT);
		// Target's front unit vector in world space: at rot=0, standard props face SOUTH (0, -1), chair faces NORTH (0, +1)
		double targetFrontRad = Math.toRadians("chair".equals(target.propId) ? target.rotDeg : target.rotDeg + 180.0);
		double fx = StrictMath.sin(targetFrontRad);
		double fy = StrictMath.cos(targetFrontRad);
		// Right vector (90 deg clockwise from front)
		double rxVec = fy;
		double ryVec = -fx;

		double dirX, dirY;
		switch (side) {
		case "BACK", "BEHIND" -> {
			dirX = -fx;
			dirY = -fy;
		}
		case "RIGHT" -> {
			dirX = rxVec;
			dirY = ryVec;
		}
		case "LEFT" -> {
			dirX = -rxVec;
			dirY = -ryVec;
		}
		default -> {
			dirX = fx;
			dirY = fy;
		}
		}

		double defaultRot = target.rotDeg;
		if ("chair".equals(propId) && "FRONT".equals(side)) {
			// Face toward the target desk/table!
			defaultRot = (target.rotDeg) % 360.0;
		}
		double rotDeg = item.containsKey("rotation_deg") ? num(item.get("rotation_deg"), defaultRot) : defaultRot;
		boolean qt = isQuarterTurn(rotDeg);
		double worldW = qt ? localH : localW;
		double worldH = qt ? localW : localH;

		double defaultGap = "rug".equals(propId) ? 0.35 : 0.75;
		double gap = num(item.get("gap_ft"), defaultGap);
		double lateral = num(item.get("lateral_ft"), 0.0);
		double targetHalf = Math.abs(dirX) > 0.5 ? target.worldW * 0.5 : target.worldH * 0.5;
		double selfHalf = Math.abs(dirX) > 0.5 ? worldW * 0.5 : worldH * 0.5;
		double dist = targetHalf + gap + selfHalf;

		double cx = target.cx + dirX * dist + rxVec * lateral;
		double cy = target.cy + dirY * dist + ryVec * lateral;
		String roomKey = str(item.getOrDefault("room", target.roomKey));
		Map<String, Object> room = findByKey(rooms, roomKey);
		int level = intVal(item.get("level"), room != null ? intVal(room.get("level"), target.level) : target.level);
		double[] r = room == null ? null : roomRect(p, room);
		if (r != null && objectLayer) {
			cx = clamp(cx, r[0] + worldW * 0.5, r[0] + r[2] - worldW * 0.5);
			cy = clamp(cy, r[1] + worldH * 0.5, r[1] + r[3] - worldH * 0.5);
		}
		return new PlacedItem(str(item.get("key")), roomKey, level, cx, cy, localW, localH, worldW, worldH, rotDeg,
				propId);
	}

	private static void applyPlacement(
		Map<String, Object> item, PlacedItem placed, boolean objectLayer, boolean lightLayer) {
		item.putIfAbsent("level", placed.level);
		if (!placed.roomKey.isBlank()) {
			item.putIfAbsent("room", placed.roomKey);
		}
		item.put("anchor_resolved", true);
		if (lightLayer) {
			item.put("position_ft", List.of(placed.cx, placed.cy));
			return;
		}
		item.putIfAbsent("width_ft", placed.localW);
		item.putIfAbsent("height_ft", placed.localH);
		if (!item.containsKey("rotation_deg")) {
			item.put("auto_rotation", true);
			if (Math.abs(placed.rotDeg) > 1e-4) {
				item.put("rotation_deg", placed.rotDeg);
			}
		}
		if (objectLayer) {
			item.put("rect_ft", List.of(placed.cx - placed.worldW * 0.5, placed.cy - placed.worldH * 0.5, placed.worldW,
					placed.worldH));
		} else {
			item.put("position_ft", List.of(placed.cx, placed.cy));
		}
	}

	private static PlacedItem extractExplicitPlacement(
		Map<String, Object> p, List<Map<String, Object>> rooms, Map<String, Object> item, boolean objectLayer,
		int defaultLevel) {
		if (!hasExplicitPosition(item)) {
			return null;
		}
		MapPropCatalog.PropSpec spec = MapPropCatalog.resolve(item);
		String propId = spec != null ? spec.id() : str(item.get("prop")).toLowerCase(Locale.ROOT);
		double rot = num(item.get("rotation_deg"), 0.0);
		boolean qt = isQuarterTurn(rot);
		double[] rect = rect(item.get("rect_ft"));
		double localW = num(item.get("width_ft"),
				rect != null ? (qt ? rect[3] : rect[2]) : (spec != null ? spec.defaultWidthFt() : 3.0));
		double localH = num(item.get("height_ft"),
				rect != null ? (qt ? rect[2] : rect[3]) : (spec != null ? spec.defaultHeightFt() : 3.0));
		double worldW = rect != null ? rect[2] : (qt ? localH : localW);
		double worldH = rect != null ? rect[3] : (qt ? localW : localH);
		double cx, cy;
		double[] pt = pair(item.get("position_ft"));
		if (pt != null) {
			cx = pt[0];
			cy = pt[1];
		} else if (rect != null) {
			cx = rect[0] + rect[2] * 0.5;
			cy = rect[1] + rect[3] * 0.5;
		} else {
			cx = num(item.get("x_ft"), 0.0) + (objectLayer ? worldW * 0.5 : 0.0);
			cy = num(item.get("y_ft"), 0.0) + (objectLayer ? worldH * 0.5 : 0.0);
		}
		Map<String, Object> room = findByKey(rooms, str(item.get("room")));
		int lvl = intVal(item.get("level"), room != null ? intVal(room.get("level"), defaultLevel) : defaultLevel);
		return new PlacedItem(str(item.get("key")), str(item.get("room")), lvl, cx, cy, localW, localH, worldW, worldH,
				rot, propId);
	}

	/**
	 * Computes the room-facing rotation_deg for a prop mounted on {@code wall}. In
	 * {@code TacticalProps}, standard wall-backed props have their back along local {@code +Y} and
	 * front along {@code -Y} at {@code rot=0} (so NORTH=0, EAST=90, SOUTH=180, WEST=270), whereas
	 * {@code chair} has its backrest along {@code -Y} and faces {@code +Y} (rotated 180 deg).
	 */
	public static double autoWallRotation(String propId, String wall) {
		double base = switch (wall) {
		case "NORTH" -> 0.0;
		case "EAST" -> 90.0;
		case "SOUTH" -> 180.0;
		case "WEST" -> 270.0;
		default -> 0.0;
		};
		if ("chair".equals(propId)) {
			return (base + 180.0) % 360.0;
		}
		return base;
	}

	private static double avoidDoorways(
		double desiredCenter, double spanLen, double wallLow, double wallHigh, String wall, List<DoorSpan> doors) {
		double half = spanLen * 0.5;
		double minC = wallLow + half;
		double maxC = wallHigh - half;
		if (maxC <= minC) {
			return (wallLow + wallHigh) * 0.5;
		}
		boolean blocked = false;
		for (DoorSpan d : doors) {
			if (d.wall.equals(wall) && desiredCenter + half > d.from - 0.45 && desiredCenter - half < d.to + 0.45) {
				blocked = true;
				break;
			}
		}
		if (!blocked) {
			return clamp(desiredCenter, minC, maxC);
		}
		// Search outward in 0.5 ft steps for the closest doorway-free center on the same wall
		for (double delta = 0.5; delta <= (wallHigh - wallLow); delta += 0.5) {
			for (double sign : new double[] {1.0, -1.0}) {
				double cand = desiredCenter + sign * delta;
				if (cand < minC - 1e-6 || cand > maxC + 1e-6) {
					continue;
				}
				boolean hit = false;
				for (DoorSpan d : doors) {
					if (d.wall.equals(wall) && cand + half > d.from - 0.45 && cand - half < d.to + 0.45) {
						hit = true;
						break;
					}
				}
				if (!hit) {
					return clamp(cand, minC, maxC);
				}
			}
		}
		return clamp(desiredCenter, minC, maxC);
	}

	private static Map<String, List<DoorSpan>> collectRoomDoorSpans(
		Map<String, Object> p, List<Map<String, Object>> rooms, int defaultLevel) {
		Map<String, List<DoorSpan>> out = new LinkedHashMap<>();
		List<double[][]> doorSegs = new ArrayList<>();
		List<Integer> doorLevels = new ArrayList<>();
		for (Map<String, Object> edge : maps(p.get("connections"))) {
			Map<String, Object> a = findByKey(rooms, str(edge.get("from")));
			Map<String, Object> b = findByKey(rooms, str(edge.get("to")));
			double[] p1 = pair(edge.get("from_ft"));
			double[] p2 = pair(edge.get("to_ft"));
			int lvl = a != null ? intVal(a.get("level"), defaultLevel) : defaultLevel;
			if (p1 != null && p2 != null) {
				doorSegs.add(new double[][] {p1, p2});
				doorLevels.add(lvl);
			} else if (a != null && b != null
					&& intVal(a.get("level"), defaultLevel) == intVal(b.get("level"), defaultLevel)) {
				double[] ar = roomRect(p, a), br = roomRect(p, b);
				if (ar != null && br != null) {
					double[][] seg = sharedWallDoorSegment(ar, br, 5.0, Map.of());
					if (seg != null) {
						doorSegs.add(seg);
						doorLevels.add(lvl);
					}
				}
			}
		}
		for (Map<String, Object> d : maps(p.get("doors"))) {
			double[] p1 = pair(d.get("from_ft")), p2 = pair(d.get("to_ft"));
			if (p1 != null && p2 != null) {
				doorSegs.add(new double[][] {p1, p2});
				doorLevels.add(intVal(d.get("level"), defaultLevel));
			}
		}
		// Also collect 5x5 ft stair/portal cells so wall-anchored objects never block a stair landing!
		List<double[]> portalCells = new ArrayList<>();
		List<Integer> portalLevels = new ArrayList<>();
		for (Map<String, Object> edge : maps(p.get("connections"))) {
			Map<String, Object> a = findByKey(rooms, str(edge.get("from")));
			Map<String, Object> b = findByKey(rooms, str(edge.get("to")));
			double[] fp = pair(edge.get("from_position_ft"));
			double[] tp = pair(edge.get("to_position_ft"));
			if (fp != null && a != null) {
				portalCells.add(fp);
				portalLevels.add(intVal(a.get("level"), defaultLevel));
			}
			if (tp != null && b != null) {
				portalCells.add(tp);
				portalLevels.add(intVal(b.get("level"), defaultLevel));
			}
		}
		for (Map<String, Object> room : rooms) {
			double[] r = roomRect(p, room);
			if (r == null) {
				continue;
			}
			int rLvl = intVal(room.get("level"), defaultLevel);
			List<DoorSpan> spans = new ArrayList<>();
			for (int i = 0; i < doorSegs.size(); i++) {
				if (doorLevels.get(i) != rLvl) {
					continue;
				}
				double[] a = doorSegs.get(i)[0], b = doorSegs.get(i)[1];
				if (close(a[1], b[1])) {
					double lo = Math.min(a[0], b[0]), hi = Math.max(a[0], b[0]);
					if (hi > r[0] && lo < r[0] + r[2]) {
						if (close(a[1], r[1] + r[3])) {
							spans.add(new DoorSpan("NORTH", lo, hi));
						} else if (close(a[1], r[1])) {
							spans.add(new DoorSpan("SOUTH", lo, hi));
						}
					}
				} else if (close(a[0], b[0])) {
					double lo = Math.min(a[1], b[1]), hi = Math.max(a[1], b[1]);
					if (hi > r[1] && lo < r[1] + r[3]) {
						if (close(a[0], r[0] + r[2])) {
							spans.add(new DoorSpan("EAST", lo, hi));
						} else if (close(a[0], r[0])) {
							spans.add(new DoorSpan("WEST", lo, hi));
						}
					}
				}
			}
			for (int i = 0; i < portalCells.size(); i++) {
				if (portalLevels.get(i) != rLvl) {
					continue;
				}
				double px = portalCells.get(i)[0], py = portalCells.get(i)[1];
				if (px + 5.0 <= r[0] || px >= r[0] + r[2] || py + 5.0 <= r[1] || py >= r[1] + r[3]) {
					continue;
				}
				if (py + 5.0 >= r[1] + r[3] - 3.5) {
					spans.add(new DoorSpan("NORTH", px, px + 5.0));
				}
				if (py <= r[1] + 3.5) {
					spans.add(new DoorSpan("SOUTH", px, px + 5.0));
				}
				if (px + 5.0 >= r[0] + r[2] - 3.5) {
					spans.add(new DoorSpan("EAST", py, py + 5.0));
				}
				if (px <= r[0] + 3.5) {
					spans.add(new DoorSpan("WEST", py, py + 5.0));
				}
			}
			out.put(str(room.get("key")), spans);
		}
		return out;
	}

	// =========================================================================
	// 4. Vertical Chimney Flue Stack Projection & Kit Window Reconciliation
	// =========================================================================

	private static void reconcileKitExteriorWindows(Map<String, Object> p) {
		if (!p.containsKey("decor")) {
			return;
		}
		List<Map<String, Object>> rooms = maps(p.get("rooms"));
		List<Map<String, Object>> objects = maps(p.get("objects"));
		List<Map<String, Object>> decor = new ArrayList<>(maps(p.get("decor")));
		int defaultLevel = firstLevel(p);
		boolean changed = false;

		for (int i = decor.size() - 1; i >= 0; i--) {
			Map<String, Object> item = decor.get(i);
			if (!Boolean.TRUE.equals(item.get("helper_generated"))
					|| !"window".equalsIgnoreCase(str(item.get("prop")))) {
				continue;
			}
			double[] pt = pair(item.get("position_ft"));
			Map<String, Object> room = findByKey(rooms, str(item.get("room")));
			double[] r = room == null ? null : roomRect(p, room);
			if (pt == null || r == null) {
				continue;
			}
			int lvl = intVal(item.get("level"), intVal(room.get("level"), defaultLevel));
			String w = normalizeWall(item.get("wall"));
			if (w.isEmpty()) {
				continue;
			}
			if (isClearExteriorWindowPoint(p, rooms, objects, decor, item, r, lvl, w, pt[0], pt[1], defaultLevel)) {
				continue;
			}
			// Obstructed by a newly attached indoor wing, hearth, or projected chimney flue: relocate or prune!
			boolean relocated = false;
			outer: for (String altWall : List.of(w, "WEST", "EAST", "SOUTH", "NORTH")) {
				boolean horiz = "NORTH".equals(altWall) || "SOUTH".equals(altWall);
				double span = horiz ? r[2] : r[3];
				if (span < 8.0) {
					continue;
				}
				for (double along : new double[] {0.5, 0.25, 0.75}) {
					double avail = Math.max(0.0, span - 4.0);
					double posAlong = (horiz ? r[0] : r[1]) + 2.0 + avail * along;
					double wx = horiz ? posAlong : ("EAST".equals(altWall) ? r[0] + r[2] : r[0]);
					double wy = horiz ? ("NORTH".equals(altWall) ? r[1] + r[3] : r[1]) : posAlong;
					if (isClearExteriorWindowPoint(p, rooms, objects, decor, item, r, lvl, altWall, wx, wy,
							defaultLevel)) {
						item.put("wall", altWall);
						item.put("along", along);
						item.put("position_ft", List.of(wx, wy));
						item.put("rotation_deg", autoWallRotation("window", altWall));
						relocated = true;
						changed = true;
						break outer;
					}
				}
			}
			if (!relocated) {
				decor.remove(i);
				changed = true;
			}
		}
		if (changed) {
			p.put("decor", decor);
		}
	}

	private static boolean isClearExteriorWindowPoint(
		Map<String, Object> p, List<Map<String, Object>> rooms, List<Map<String, Object>> objects,
		List<Map<String, Object>> decor, Map<String, Object> selfWin, double[] r, int lvl, String w, double wx,
		double wy, int defaultLevel) {
		double ox = wx + ("EAST".equals(w) ? 1.5 : "WEST".equals(w) ? -1.5 : 0.0);
		double oy = wy + ("NORTH".equals(w) ? 1.5 : "SOUTH".equals(w) ? -1.5 : 0.0);
		if (findIndoorRoomContaining(p, rooms, lvl, ox, oy, defaultLevel) != null) {
			return false;
		}
		for (Map<String, Object> objItem : objects) {
			MapPropCatalog.PropSpec spec = MapPropCatalog.resolve(objItem);
			if (spec == null) {
				continue;
			}
			String pid = spec.id();
			if (!"hearth".equals(pid) && !"bookshelf".equals(pid) && !"wardrobe".equals(pid)) {
				continue;
			}
			PlacedItem pl = extractExplicitPlacement(p, rooms, objItem, true, defaultLevel);
			if (pl != null && pl.level == lvl && StrictMath.hypot(pl.cx - wx, pl.cy - wy) < 3.8) {
				return false;
			}
		}
		for (Map<String, Object> decItem : decor) {
			if (decItem == selfWin) {
				continue;
			}
			String pid = str(decItem.get("prop")).toLowerCase(Locale.ROOT);
			if (!"chimney_flue".equals(pid) && !"window".equals(pid)) {
				continue;
			}
			PlacedItem pl = extractExplicitPlacement(p, rooms, decItem, false, defaultLevel);
			if (pl != null && pl.level == lvl && StrictMath.hypot(pl.cx - wx, pl.cy - wy) < 3.8) {
				return false;
			}
		}
		return true;
	}

	private static void projectChimneyStacks(Map<String, Object> p) {
		List<Integer> lvls = declaredLevels(p);
		if (lvls.size() < 2) {
			return;
		}
		List<Map<String, Object>> rooms = maps(p.get("rooms"));
		List<Map<String, Object>> objects = maps(p.get("objects"));
		List<Map<String, Object>> decor = new ArrayList<>(maps(p.get("decor")));
		int defaultLevel = lvls.getFirst();
		boolean changed = decor.removeIf(d -> Boolean.TRUE.equals(d.get("helper_generated"))
				&& "chimney_flue".equalsIgnoreCase(str(d.get("prop"))));

		for (Map<String, Object> objItem : objects) {
			if (Boolean.FALSE.equals(objItem.get("chimney_stack"))) {
				continue;
			}
			MapPropCatalog.PropSpec spec = MapPropCatalog.resolve(objItem);
			if (spec == null || !"hearth".equals(spec.id())) {
				continue;
			}
			PlacedItem hearth = extractExplicitPlacement(p, rooms, objItem, true, defaultLevel);
			if (hearth == null) {
				continue;
			}
			for (int upperLevel : lvls) {
				if (upperLevel <= hearth.level) {
					continue;
				}
				Map<String, Object> upperRoom = findIndoorRoomContaining(p, rooms, upperLevel, hearth.cx, hearth.cy,
						defaultLevel);
				if (upperRoom == null || Boolean.FALSE.equals(upperRoom.get("chimney_stack"))) {
					continue;
				}
				if (hasNearbyStackElement(p, rooms, objects, decor, upperLevel, hearth.cx, hearth.cy, defaultLevel)) {
					continue;
				}
				double[] ur = roomRect(p, upperRoom);
				double fx = ur == null ? hearth.cx : clamp(hearth.cx, ur[0] + 1.25, ur[0] + ur[2] - 1.25);
				double fy = ur == null ? hearth.cy : clamp(hearth.cy, ur[1] + 1.25, ur[1] + ur[3] - 1.25);
				String flueKey = (hearth.key.isBlank() ? "hearth" : hearth.key) + "-flue-L" + upperLevel;
				Map<String, Object> flue = new LinkedHashMap<>();
				flue.put("key", flueKey);
				flue.put("prop", "chimney_flue");
				flue.put("name", "Masonry Chimney Flue");
				flue.put("room", upperRoom.get("key"));
				flue.put("level", upperLevel);
				flue.put("position_ft", List.of(fx, fy));
				flue.put("width_ft", 2.5);
				flue.put("height_ft", 2.5);
				flue.put("helper_generated", true);
				upsertByKey(decor, flue);
				changed = true;
			}
		}
		if (changed) {
			p.put("decor", decor);
		}
	}

	private static Map<String, Object> findIndoorRoomContaining(
		Map<String, Object> p, List<Map<String, Object>> rooms, int level, double wx, double wy, int defaultLevel) {
		for (Map<String, Object> r : rooms) {
			if (intVal(r.get("level"), defaultLevel) != level || MapPropCatalog.isOutdoorRoom(r)) {
				continue;
			}
			double[] rect = roomRect(p, r);
			if (rect != null && wx >= rect[0] - 0.5 && wx <= rect[0] + rect[2] + 0.5 && wy >= rect[1] - 0.5
					&& wy <= rect[1] + rect[3] + 0.5) {
				return r;
			}
		}
		return null;
	}

	private static boolean hasNearbyStackElement(
		Map<String, Object> p, List<Map<String, Object>> rooms, List<Map<String, Object>> objects,
		List<Map<String, Object>> decor, int level, double wx, double wy, int defaultLevel) {
		for (int pass = 0; pass < 2; pass++) {
			List<Map<String, Object>> list = pass == 0 ? objects : decor;
			boolean objLayer = pass == 0;
			for (Map<String, Object> item : list) {
				MapPropCatalog.PropSpec spec = MapPropCatalog.resolve(item);
				if (spec == null || (!"hearth".equals(spec.id()) && !"chimney_flue".equals(spec.id()))) {
					continue;
				}
				PlacedItem pl = extractExplicitPlacement(p, rooms, item, objLayer, defaultLevel);
				if (pl != null && pl.level == level && StrictMath.hypot(pl.cx - wx, pl.cy - wy) <= 4.0) {
					return true;
				}
			}
		}
		return false;
	}

	// =========================================================================
	// 5. Auto-Bounds Inference When Realized Rooms Omit bounds_ft
	// =========================================================================

	private static void ensureBoundsIfRealized(Map<String, Object> p) {
		Map<String, Object> geom = new LinkedHashMap<>(obj(p.get("geometry")));
		if (rect(geom.get("bounds_ft")) != null || rect(p.get("bounds_ft")) != null) {
			return;
		}
		List<Map<String, Object>> rooms = maps(p.get("rooms"));
		if (rooms.isEmpty()) {
			return;
		}
		double minX = Double.POSITIVE_INFINITY, minY = Double.POSITIVE_INFINITY;
		double maxX = Double.NEGATIVE_INFINITY, maxY = Double.NEGATIVE_INFINITY;
		for (Map<String, Object> room : rooms) {
			Map<String, Object> s = roomShape(p, room);
			double[] r = rect(s.get("rect_ft"));
			List<double[]> poly = points(s.get("polygon_ft"));
			if (r != null) {
				minX = Math.min(minX, r[0]);
				minY = Math.min(minY, r[1]);
				maxX = Math.max(maxX, r[0] + r[2]);
				maxY = Math.max(maxY, r[1] + r[3]);
			} else if (poly.size() >= 3) {
				for (double[] pt : poly) {
					minX = Math.min(minX, pt[0]);
					minY = Math.min(minY, pt[1]);
					maxX = Math.max(maxX, pt[0]);
					maxY = Math.max(maxY, pt[1]);
				}
			} else {
				return; // Still has unrealized room(s); leave bounds_ft unset so normal validation reports it
			}
		}
		if (Double.isFinite(minX) && maxX > minX && maxY > minY) {
			geom.put("bounds_ft", List.of(minX, minY, maxX - minX, maxY - minY));
			geom.put("auto_bounds", true);
			p.put("geometry", geom);
		}
	}

	// =========================================================================
	// Shared Map & Geometry Utilities (package-visible for Grammars & Linter)
	// =========================================================================

	static void upsertByKey(List<Map<String, Object>> list, Map<String, Object> entry) {
		String key = str(entry.get("key"));
		for (int i = 0; i < list.size(); i++) {
			if (Objects.equals(str(list.get(i).get("key")), key)) {
				list.set(i, entry);
				return;
			}
		}
		list.add(entry);
	}

	static boolean hasExplicitPosition(Map<String, Object> item) {
		return pair(item.get("position_ft")) != null || rect(item.get("rect_ft")) != null
				|| (item.get("x_ft") instanceof Number && item.get("y_ft") instanceof Number);
	}

	static boolean isQuarterTurn(double rotDeg) {
		return Math.abs(StrictMath.sin(Math.toRadians(rotDeg))) > 0.707;
	}

	static String normalizeWall(Object raw) {
		if (raw == null) {
			return "";
		}
		return switch (raw.toString().trim().toUpperCase(Locale.ROOT)) {
		case "N", "NORTH", "TOP" -> "NORTH";
		case "S", "SOUTH", "BOTTOM" -> "SOUTH";
		case "E", "EAST", "RIGHT" -> "EAST";
		case "W", "WEST", "LEFT" -> "WEST";
		default -> "";
		};
	}

	static Map<String, Object> roomShape(Map<String, Object> p, Map<String, Object> room) {
		Map<String, Object> out = new LinkedHashMap<>(room);
		for (Map<String, Object> shape : maps(obj(p.get("geometry")).get("rooms"))) {
			if (Objects.equals(shape.get("key"), room.get("key"))) {
				out.putAll(shape);
			}
		}
		return out;
	}

	static double[] roomRect(Map<String, Object> p, Map<String, Object> room) {
		Map<String, Object> s = roomShape(p, room);
		double[] r = rect(s.get("rect_ft"));
		if (r != null) {
			return r;
		}
		List<double[]> poly = points(s.get("polygon_ft"));
		if (poly.size() < 3) {
			return null;
		}
		double minX = Double.POSITIVE_INFINITY, minY = Double.POSITIVE_INFINITY;
		double maxX = Double.NEGATIVE_INFINITY, maxY = Double.NEGATIVE_INFINITY;
		for (double[] pt : poly) {
			minX = Math.min(minX, pt[0]);
			minY = Math.min(minY, pt[1]);
			maxX = Math.max(maxX, pt[0]);
			maxY = Math.max(maxY, pt[1]);
		}
		return maxX > minX && maxY > minY ? new double[] {minX, minY, maxX - minX, maxY - minY} : null;
	}

	static Map<String, Object> findByKey(List<Map<String, Object>> items, String key) {
		if (key == null || key.isBlank()) {
			return null;
		}
		for (Map<String, Object> item : items) {
			if (key.equals(str(item.get("key")))) {
				return item;
			}
		}
		return null;
	}

	static int firstLevel(Map<String, Object> p) {
		List<Integer> lvls = declaredLevels(p);
		return lvls.isEmpty() ? 0 : lvls.getFirst();
	}

	static List<Integer> declaredLevels(Map<String, Object> p) {
		Object raw = p.getOrDefault("levels", 1);
		List<Integer> out = new ArrayList<>();
		if (raw instanceof List<?> list) {
			for (Object v : list) {
				if (v instanceof Number n) {
					out.add(n.intValue());
				}
			}
		} else if (raw instanceof Number n) {
			int count = Math.max(1, Math.min(64, n.intValue()));
			for (int i = 0; i < count; i++) {
				out.add(i);
			}
		}
		return out.isEmpty() ? List.of(0) : out;
	}

	@SuppressWarnings("unchecked")
	static List<Map<String, Object>> maps(Object value) {
		if (!(value instanceof List<?> list)) {
			return new ArrayList<>();
		}
		List<Map<String, Object>> out = new ArrayList<>(list.size());
		for (Object item : list) {
			if (item instanceof Map<?, ?> m) {
				out.add(new LinkedHashMap<>((Map<String, Object>) m));
			}
		}
		return out;
	}

	@SuppressWarnings("unchecked")
	static Map<String, Object> obj(Object value) {
		return value instanceof Map<?, ?> m ? (Map<String, Object>) m : Map.of();
	}

	static String str(Object value) {
		return value == null ? "" : value.toString();
	}

	static double num(Object value, double fallback) {
		return value instanceof Number n && Double.isFinite(n.doubleValue()) ? n.doubleValue() : fallback;
	}

	static int intVal(Object value, int fallback) {
		return value instanceof Number n ? n.intValue() : fallback;
	}

	static double[] rect(Object value) {
		if (!(value instanceof List<?> list) || list.size() != 4) {
			return null;
		}
		double[] out = new double[4];
		for (int i = 0; i < 4; i++) {
			if (!(list.get(i) instanceof Number n) || !Double.isFinite(n.doubleValue())) {
				return null;
			}
			out[i] = n.doubleValue();
		}
		return out[2] > 0 && out[3] > 0 ? out : null;
	}

	static double[] pair(Object value) {
		if (!(value instanceof List<?> list) || list.size() != 2) {
			return null;
		}
		if (!(list.get(0) instanceof Number x) || !(list.get(1) instanceof Number y)
				|| !Double.isFinite(x.doubleValue()) || !Double.isFinite(y.doubleValue())) {
			return null;
		}
		return new double[] {x.doubleValue(), y.doubleValue()};
	}

	static List<double[]> points(Object value) {
		if (!(value instanceof List<?> list)) {
			return List.of();
		}
		List<double[]> out = new ArrayList<>();
		for (Object item : list) {
			double[] pt = pair(item);
			if (pt == null) {
				return List.of();
			}
			out.add(pt);
		}
		return out;
	}

	static double clamp(double v, double lo, double hi) {
		return hi < lo ? (lo + hi) * 0.5 : Math.max(lo, Math.min(hi, v));
	}

	static boolean close(double a, double b) {
		return Math.abs(a - b) <= 1e-4;
	}
}
