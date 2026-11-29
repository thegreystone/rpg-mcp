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

import se.hirt.mcp.rpg.maps.AssetService;
import se.hirt.mcp.rpg.maps.MapPropCatalog;
import se.hirt.mcp.rpg.maps.PngCodec;
import se.hirt.mcp.rpg.maps.carto.CartoFont.Align;
import se.hirt.mcp.rpg.maps.carto.DrawingList.ClipGroup;
import se.hirt.mcp.rpg.maps.carto.DrawingList.ElementGroup;
import se.hirt.mcp.rpg.maps.carto.DrawingList.Fill;
import se.hirt.mcp.rpg.maps.carto.DrawingList.GlyphRun;
import se.hirt.mcp.rpg.maps.carto.DrawingList.PathData;
import se.hirt.mcp.rpg.maps.carto.DrawingList.Primitive;
import se.hirt.mcp.rpg.maps.carto.DrawingList.Stroke;
import se.hirt.mcp.rpg.maps.carto.DrawingList.SymbolDef;
import se.hirt.mcp.rpg.maps.carto.DrawingList.TextureFill;
import se.hirt.mcp.rpg.protocol.RpgException;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Declarative vector renderer for tactical {@code SCENE} and {@code DUNGEON} maps, compiling an
 * audience-filtered tactical scene projection into a {@link DrawingList} consumed identically by
 * {@link SvgWriter} and {@link VectorRasterizer}.
 * <p>
 * Supports Fog of War ({@code visible_cells}/{@code explored_cells}, party tokens rendered above
 * fog), {@code observed_rects_ft} partial-observation prop clipping via {@link ClipGroup}, custom
 * imported {@code asset:N} repeating textures via {@link TextureFill}, contiguous road/river
 * fragment stitching, full wood/stone/overland-biome floor materials, architectural walls/doors/
 * stairs, and 2D wall-occluded visibility-polygon light pools.
 * <p>
 * Pure deterministic math ({@link StrictMath} + {@link CartoMath}); zero AWT or raster shaders.
 */
public final class TacticalCartographer {

	public static final String RENDERER_VERSION = "vector-tactical-1";
	public static final String STYLE_VERSION = "tactical-folio-1";

	private static final int INK = 0x241d16;
	private static final int SHADOW = 0x16120d;
	private static final int FOG_UNEXPLORED = 0x141a20;
	private static final int FOG_EXPLORED = 0x252b32;
	private static final double FOG_EXPLORED_ALPHA = 170.0 / 255.0; // matches 0xaa252b32

	public record Rendered(byte[] png, String svg, int width, int height, Map<String, Object> transform,
			DrawingList drawingList) {
	}

	private record WallSeg(double x1, double y1, double x2, double y2) {
	}

	private record LightSource(double x, double y, double radiusFt, int rgb, double intensity) {
	}

	private record WaySegment(String kind, double widthFt, List<double[]> pts) {
	}

	private record OccupiedBox(double minX, double minY, double maxX, double maxY, int weight) {
		boolean intersects(double x0, double y0, double x1, double y1) {
			return x0 < maxX && x1 > minX && y0 < maxY && y1 > minY;
		}
	}

	private static double rand(long h, long salt) {
		return TacticalProps.rand(h, salt);
	}

	private TacticalCartographer() {
	}

	/** Compiles a tactical scene without custom textures. */
	public static DrawingList layout(Map<String, Object> scene, Map<String, Object> options, CartoFont font) {
		return layout(scene, options, font, Collections.emptyMap());
	}

	/**
	 * Compiles a tactical scene map (same schema as {@code MapRenderer}) into a {@link DrawingList}
	 * on a reference canvas whose long side is {@link DrawingList#REFERENCE_LONG_SIDE}.
	 */
	public static DrawingList layout(
		Map<String, Object> scene, Map<String, Object> options, CartoFont font,
		Map<String, AssetService.Texture> textures) {
		if (scene == null) {
			throw RpgException.invalidArgument("A saved, filtered map scene is required.");
		}
		Map<String, Object> opts = options == null ? Collections.emptyMap() : options;
		Map<String, AssetService.Texture> texMap = textures == null ? Collections.emptyMap() : textures;
		double[] bounds = numbers(scene.get("bounds_ft"), 4);
		if (bounds == null || bounds[2] <= 0 || bounds[3] <= 0) {
			throw RpgException.invalidArgument("bounds_ft must contain positive [x,y,width,height].");
		}
		double gridFt = number(opts.get("grid_ft"), number(scene.get("grid_ft"), 5.0));
		String style = String.valueOf(opts.getOrDefault("style", "DEFAULT")).toUpperCase(Locale.ROOT);
		boolean parchment = "PARCHMENT".equals(style);
		boolean contrast = "HIGH_CONTRAST".equals(style);
		boolean showGrid = !Boolean.FALSE.equals(opts.get("show_grid"));
		boolean showLabels = !Boolean.FALSE.equals(opts.get("show_labels"));
		Object level = renderLevel(scene, opts);
		List<Map<String, Object>> levelRooms = entries(scene.get("rooms")).stream().filter(r -> onLevel(r, level))
				.toList();
		if (Boolean.TRUE.equals(opts.get("crop_to_level")) && !levelRooms.isEmpty()) {
			bounds = cropBoundsToLevel(bounds, levelRooms, gridFt);
		}
		Fog fog = new Fog(object(scene.get("visibility")), bounds);

		double longFt = Math.max(bounds[2], bounds[3]);
		double ppf = DrawingList.REFERENCE_LONG_SIDE / longFt;
		double canvasW = Math.max(16.0, bounds[2] * ppf);
		double canvasH = Math.max(16.0, bounds[3] * ppf);
		double line = Math.max(0.8, Math.min(1.7, ppf * 0.055));

		Frame frame = new Frame(bounds, ppf, canvasW, canvasH, parchment, contrast);
		List<ElementGroup> groups = new ArrayList<>();
		Map<String, SymbolDef> symbols = new LinkedHashMap<>();

		// 1. Background / cutaway ground
		String rawBgMat = String.valueOf(scene.getOrDefault("background_material", "VOID"));
		List<Primitive> bgPrims = new ArrayList<>();
		drawBackground(bgPrims, frame, rawBgMat, texMap);
		groups.add(new ElementGroup("background", "BACKGROUND", 0, null, bgPrims));

		// 2. Rooms & floor textures (plus lower-elevation courtyard & roof context on upper stories)
		drawLowerElevationContext(groups, frame, scene, opts, level, levelRooms, texMap, line);
		String dominantGround = rawBgMat.toUpperCase(Locale.ROOT);
		for (int i = 0; i < levelRooms.size(); i++) {
			Map<String, Object> room = levelRooms.get(i);
			String key = String.valueOf(room.getOrDefault("key", "room-" + i));
			String rawMat = String.valueOf(room.getOrDefault("material", "STONE"));
			if (i == 0 && "VOID".equals(dominantGround)) {
				dominantGround = rawMat.toUpperCase(Locale.ROOT);
			}
			List<Primitive> prims = new ArrayList<>();
			drawRoomOrTerrain(prims, frame, room, rawMat, false, texMap, CartoMath.hashString("room:" + key));
			if (!prims.isEmpty()) {
				groups.add(new ElementGroup(key, "ROOM", 1, str(room.get("name")), prims));
			}
		}

		// 3. Terrain & polygon features (woodland floor, marsh, desert dunes, water, etc.)
		for (String layer : List.of("terrain", "features")) {
			List<Map<String, Object>> items = entries(scene.get(layer));
			for (int i = 0; i < items.size(); i++) {
				Map<String, Object> feat = items.get(i);
				if (!onLevel(feat, level) || Boolean.TRUE.equals(feat.get("hidden"))) {
					continue;
				}
				if (feat.get("polygon_ft") == null && feat.get("rect_ft") == null) {
					continue;
				}
				String rawMat = String.valueOf(feat.getOrDefault("material", feat.getOrDefault("kind", "GRASS")));
				String key = String.valueOf(feat.getOrDefault("key", layer + "-" + i));
				List<Primitive> prims = new ArrayList<>();
				drawRoomOrTerrain(prims, frame, feat, rawMat, true, texMap, CartoMath.hashString(layer + ":" + key));
				if (!prims.isEmpty()) {
					groups.add(new ElementGroup(key, "TERRAIN", 2, str(feat.get("name")), prims));
				}
			}
		}

		// 4. Organic roads & rivers (contiguous fragments merged so cell-clipped paths match continuous ones)
		List<WaySegment> rawWays = new ArrayList<>();
		for (String layer : List.of("features", "roads", "rivers")) {
			for (Map<String, Object> path : entries(scene.get(layer))) {
				if (!onLevel(path, level) || Boolean.TRUE.equals(path.get("hidden"))) {
					continue;
				}
				List<double[]> pts = points(path.getOrDefault("path_ft", path.get("points_ft")));
				if (pts.size() < 2) {
					continue;
				}
				String kind = String.valueOf(path.getOrDefault("kind", layer.equals("rivers") ? "RIVER" : "ROAD"))
						.toUpperCase(Locale.ROOT);
				double widthFt = number(path.get("width_ft"), kind.contains("RIVER") ? 10.0 : 8.0);
				rawWays.add(new WaySegment(kind, widthFt, pts));
			}
		}
		List<WaySegment> mergedWays = mergeContiguousWays(rawWays);
		if (!mergedWays.isEmpty()) {
			List<Primitive> wayPrims = new ArrayList<>();
			for (WaySegment way : mergedWays) {
				long seed = wayGeometrySeed(way.kind(), way.widthFt(), way.pts());
				if (way.kind().contains("RIVER") || way.kind().contains("STREAM")) {
					drawOrganicRiver(wayPrims, frame, way.pts(), way.widthFt(), seed);
				} else {
					drawOrganicRoad(wayPrims, frame, way.pts(), way.widthFt(), dominantGround, seed);
				}
			}
			groups.add(new ElementGroup("ways", "WAYS", 3, null, wayPrims));
		}

		// 5. Tactical 5 ft / 10 ft grid
		if (showGrid && gridFt * ppf >= 6.0) {
			List<Primitive> gridPrims = new ArrayList<>();
			drawGrid(gridPrims, frame, gridFt);
			groups.add(new ElementGroup("grid", "GRID", 4, null, gridPrims));
		}

		// 6. Wall cast drop shadows (beneath furniture & walls)
		List<Map<String, Object>> levelWalls = entries(scene.get("walls")).stream()
				.filter(w -> onLevel(w, level) && !"DESTROYED".equalsIgnoreCase(String.valueOf(w.get("state"))))
				.toList();
		if (!contrast && !levelWalls.isEmpty()) {
			List<Primitive> shadowPrims = new ArrayList<>();
			for (Map<String, Object> wall : levelWalls) {
				double[] a = numbers(wall.get("from_ft"), 2);
				double[] b = numbers(wall.get("to_ft"), 2);
				if (a != null && b != null) {
					drawWallShadow(shadowPrims, frame, a, b, number(wall.get("width_ft"), 0.7));
				}
			}
			groups.add(new ElementGroup("wall-shadows", "SHADOWS", 5, null, shadowPrims));
		}

		// 7. Flat floor details & rugs (under walls & elevated props)
		List<OccupiedBox> occupied = new ArrayList<>();
		List<Primitive> flatPrims = new ArrayList<>();
		for (String layer : List.of("decor", "objects")) {
			boolean isDecor = "decor".equals(layer);
			List<Map<String, Object>> items = entries(scene.get(layer));
			for (int i = 0; i < items.size(); i++) {
				Map<String, Object> item = items.get(i);
				if (!onLevel(item, level) || Boolean.TRUE.equals(item.get("hidden"))) {
					continue;
				}
				MapPropCatalog.PropSpec spec = MapPropCatalog.resolve(item);
				if (spec != null && spec.flat()) {
					emitProp(flatPrims, frame, item, spec, isDecor, i, null);
				}
			}
		}
		if (!flatPrims.isEmpty()) {
			groups.add(new ElementGroup("flat-props", "DECOR", 6, null, flatPrims));
		}

		// 8. Architectural walls, doors & stairs/portals
		List<Map<String, Object>> levelDoors = entries(scene.get("doors")).stream()
				.filter(d -> onLevel(d, level) && !Boolean.TRUE.equals(d.get("hidden"))).toList();
		if (!levelWalls.isEmpty()) {
			List<Primitive> wallPrims = new ArrayList<>();
			drawWalls(wallPrims, frame, levelWalls, line);
			groups.add(new ElementGroup("walls", "WALLS", 7, null, wallPrims));
		}
		if (!levelDoors.isEmpty()) {
			List<Primitive> doorPrims = new ArrayList<>();
			for (int i = 0; i < levelDoors.size(); i++) {
				drawDoor(doorPrims, frame, levelDoors.get(i), levelRooms, levelWalls, line);
			}
			groups.add(new ElementGroup("doors", "DOORS", 8, null, doorPrims));
		}
		List<Map<String, Object>> levelPortals = entries(scene.get("portals"));
		List<Primitive> portalPrims = new ArrayList<>();
		for (Map<String, Object> portal : levelPortals) {
			if (Boolean.TRUE.equals(portal.get("hidden"))) {
				continue;
			}
			double[] pos = portalPosition(portal, level);
			if (pos != null && fog.known(pos[0], pos[1])) {
				drawPortal(portalPrims, frame, portal, pos, level, line);
				double phw = number(portal.get("width_ft"), 4.3) * 0.5 + 0.25;
				double phh = number(portal.get("height_ft"), 4.3) * 0.5 + 0.25;
				occupied.add(new OccupiedBox(pos[0] - phw, pos[1] - phh, pos[0] + phw, pos[1] + phh, 3));
			}
		}
		if (!portalPrims.isEmpty()) {
			groups.add(new ElementGroup("portals", "PORTALS", 8, null, portalPrims));
		}

		// 9. Elevated props & furnishings (decor then tactical objects)
		for (String layer : List.of("decor", "objects")) {
			boolean isDecor = "decor".equals(layer);
			List<Map<String, Object>> items = entries(scene.get(layer));
			for (int i = 0; i < items.size(); i++) {
				Map<String, Object> item = items.get(i);
				if (!onLevel(item, level) || Boolean.TRUE.equals(item.get("hidden"))) {
					continue;
				}
				MapPropCatalog.PropSpec spec = MapPropCatalog.resolve(item);
				if (spec != null && spec.flat()) {
					continue;
				}
				List<Primitive> propPrims = new ArrayList<>();
				emitProp(propPrims, frame, item, spec, isDecor, i, occupied);
				if (!propPrims.isEmpty()) {
					String key = String.valueOf(item.getOrDefault("key", layer + "-" + i));
					groups.add(new ElementGroup(key, "PROP", 9, str(item.get("name")), propPrims));
				}
			}
		}

		// 10. Atmospheric room lighting & 2D wall-occluded visibility-polygon light pools
		if (!contrast) {
			List<Primitive> lightPrims = new ArrayList<>();
			drawLighting(lightPrims, frame, scene, levelRooms, levelWalls, levelDoors, level, fog);
			if (!lightPrims.isEmpty()) {
				groups.add(new ElementGroup("lighting", "LIGHTING", 10, null, lightPrims));
			}
		}

		// 11. Permitted visible actors (party members always shown; others gated by Fog of War)
		List<Map<String, Object>> visibleActors = new ArrayList<>();
		for (Map<String, Object> actor : entries(scene.get("actors"))) {
			if (!onLevel(actor, level) || Boolean.TRUE.equals(actor.get("hidden"))) {
				continue;
			}
			double[] pos = actorPosition(actor);
			if (pos == null) {
				continue;
			}
			if (Boolean.TRUE.equals(actor.get("party_member")) || fog.visible(pos[0], pos[1])) {
				visibleActors.add(actor);
				double rFt = actorRadiusFt(actor);
				occupied.add(new OccupiedBox(pos[0] - rFt - 0.8, pos[1] - rFt - 0.8, pos[0] + rFt + 0.8,
						pos[1] + rFt + 0.8, 12));
			}
		}

		// 12. Room labels (CartoFont serif with smart anti-overlap nudging, gated by Fog of War)
		if (showLabels && font != null) {
			List<Primitive> labelPrims = new ArrayList<>();
			for (Map<String, Object> room : levelRooms) {
				String name = str(room.get("name"));
				if (name == null || name.isBlank()) {
					continue;
				}
				drawRoomLabel(labelPrims, frame, font, room, name, occupied, fog);
			}
			if (!labelPrims.isEmpty()) {
				groups.add(new ElementGroup("room-labels", "LABELS", 11, null, labelPrims));
			}
		}

		// 13. Non-party actors (below Fog of War)
		List<Primitive> nonPartyTokens = new ArrayList<>();
		for (int i = 0; i < visibleActors.size(); i++) {
			Map<String, Object> actor = visibleActors.get(i);
			if (!Boolean.TRUE.equals(actor.get("party_member"))) {
				drawActorToken(nonPartyTokens, frame, font, actor, i + 1, showLabels);
			}
		}
		if (!nonPartyTokens.isEmpty()) {
			groups.add(new ElementGroup("actors-nonparty", "ACTORS", 12, null, nonPartyTokens));
		}

		// 14. Fog of War overlay (merged horizontal cell spans for explored-dim and unexplored-dark)
		if (fog.enabled) {
			List<Primitive> fogPrims = new ArrayList<>();
			drawFogOfWar(fogPrims, frame, fog);
			if (!fogPrims.isEmpty()) {
				groups.add(new ElementGroup("fog-of-war", "FOG", 13, null, fogPrims));
			}
		}

		// 15. Party tokens rendered ABOVE fog so known party figurines always remain visible in darkness
		List<Primitive> partyTokens = new ArrayList<>();
		for (int i = 0; i < visibleActors.size(); i++) {
			Map<String, Object> actor = visibleActors.get(i);
			if (Boolean.TRUE.equals(actor.get("party_member"))) {
				drawActorToken(partyTokens, frame, font, actor, i + 1, showLabels);
			}
		}
		if (!partyTokens.isEmpty()) {
			groups.add(new ElementGroup("actors-party", "ACTORS", 14, null, partyTokens));
		}

		// 16. Subtle folio border & compact serif legend plaque (suppressed when show_labels == false)
		if (showLabels) {
			List<Primitive> chromePrims = new ArrayList<>();
			drawBorderAndLegend(chromePrims, frame, font, gridFt, levelDoors, levelPortals, visibleActors, level, fog);
			if (!chromePrims.isEmpty()) {
				groups.add(new ElementGroup("chrome", "CHROME", 15, null, chromePrims));
			}
		}

		String title = str(scene.get("name"));
		return new DrawingList(canvasW, canvasH, title == null ? "Tactical Map" : title, null, RENDERER_VERSION,
				STYLE_VERSION, symbols, groups);
	}

	/**
	 * Renders both deterministic SVG and 4×4 antialiased PNG from one shared {@link DrawingList}.
	 */
	public static Rendered render(Map<String, Object> scene, Map<String, Object> options) {
		return render(scene, options, Collections.emptyMap(), true);
	}

	/**
	 * Renders tactical PNG (and optionally SVG) at exact {@code MapRenderer} pixel-grid dimensions
	 * so {@code world_to_pixel} aligns to the exact pixel across every resolution.
	 */
	public static Rendered render(
		Map<String, Object> scene, Map<String, Object> options, Map<String, AssetService.Texture> textures,
		boolean includeSvg) {
		CartoFont font = CartoFont.load();
		Map<String, Object> opts = options == null ? Collections.emptyMap() : options;
		double[] bounds = numbers(scene == null ? null : scene.get("bounds_ft"), 4);
		if (bounds == null || bounds[2] <= 0 || bounds[3] <= 0) {
			throw RpgException.invalidArgument("bounds_ft must contain positive [x,y,width,height].");
		}
		int maxPixels = (int) number(opts.get("max_pixels"), 1024);
		maxPixels = Math.max(64, Math.min(VectorRasterizer.MAX_LONG_SIDE, maxPixels));

		double gridFt = number(opts.get("grid_ft"), number(scene.get("grid_ft"), 5.0));
		Object level = renderLevel(scene, opts);
		List<Map<String, Object>> levelRooms = entries(scene.get("rooms")).stream().filter(r -> onLevel(r, level))
				.toList();
		if (Boolean.TRUE.equals(opts.get("crop_to_level")) && !levelRooms.isEmpty()) {
			bounds = cropBoundsToLevel(bounds, levelRooms, gridFt);
		}
		int outScaleMax = maxPixels;
		double outScale = (outScaleMax - 1.0) / Math.max(bounds[2], bounds[3]);
		int outWidth = Math.min(maxPixels, Math.max(1, (int) Math.ceil(bounds[2] * outScale) + 1));
		int outHeight = Math.min(maxPixels, Math.max(1, (int) Math.ceil(bounds[3] * outScale) + 1));
		boolean showGrid = !Boolean.FALSE.equals(opts.get("show_grid")) && gridFt * outScale >= 3.0;

		// Pass resolved grid visibility into layout if grid is too fine to render
		Map<String, Object> layoutOpts = opts;
		if (!showGrid && !Boolean.FALSE.equals(opts.get("show_grid"))) {
			Map<String, Object> copy = new LinkedHashMap<>(opts);
			copy.put("show_grid", false);
			layoutOpts = copy;
		}

		DrawingList list = layout(scene, layoutOpts, font, textures);
		String svg = includeSvg ? SvgWriter.write(list, font, SvgWriter.TextMode.OUTLINES) : null;
		double refPpf = DrawingList.REFERENCE_LONG_SIDE / Math.max(bounds[2], bounds[3]);
		PngCodec.Raster raster = VectorRasterizer.rasterizeExact(list, font, outWidth, outHeight, outScale / refPpf);
		byte[] png = PngCodec.encode(raster);

		String style = String.valueOf(opts.getOrDefault("style", "DEFAULT")).toUpperCase(Locale.ROOT);
		Map<String, Object> transform = new LinkedHashMap<>();
		transform.put("origin_ft", List.of(bounds[0], bounds[1]));
		transform.put("bounds_ft", List.of(bounds[0], bounds[1], bounds[2], bounds[3]));
		transform.put("pixels_per_foot", outScale);
		transform.put("pixel_origin", "TOP_LEFT");
		transform.put("world_axes", "X_EAST_Y_NORTH");
		transform.put("world_to_pixel",
				List.of(outScale, 0, -bounds[0] * outScale, 0, -outScale, (bounds[1] + bounds[3]) * outScale));
		transform.put("grid_visible", showGrid);
		if (showGrid) {
			transform.put("grid_ft", gridFt);
		}
		transform.put("renderer_version", RENDERER_VERSION);
		transform.put("style", style);
		if (level != null) {
			transform.put("level", level);
		}
		return new Rendered(png, svg, raster.width(), raster.height(), transform, list);
	}

	// =========================================================================
	// Background & Floor Materials
	// =========================================================================

	private static void drawBackground(
		List<Primitive> out, Frame f, String rawMaterial, Map<String, AssetService.Texture> textures) {
		// Pad background slightly past canvasW/canvasH so the +1 exact-edge raster pixel is always filled
		double pad = Math.max(16.0, f.ppf * 2.0);
		PathData full = PathData.rect(-2.0, -2.0, f.canvasW + pad, f.canvasH + pad);
		AssetService.Texture custom = textures.get(rawMaterial);
		if (custom != null && !f.contrast) {
			out.add(new TextureFill(full, custom.raster(), f.px(0), f.py(0), custom.repeatFeet() * f.ppf, false));
			return;
		}
		String mat = rawMaterial.toUpperCase(Locale.ROOT);
		int bg = f.contrast ? 0x202020 : materialBaseRgb(mat, f.parchment, false);
		out.add(new Fill(full, bg, 1.0));
		if (!f.contrast && ("VOID".equals(mat) || "PIT".equals(mat))) {
			double step = Math.max(12.0, f.ppf * 1.15);
			for (double d = -f.canvasH; d < f.canvasW + f.canvasH; d += step) {
				out.add(new Stroke(PathData.builder().moveTo(d, 0).lineTo(d + f.canvasH, f.canvasH).build(), 0x181512,
						0.35, 0.75));
			}
		}
	}

	/**
	 * When rendering an above-ground upper story ({@code level >= 1}), draws lower-elevation
	 * outdoor courtyards/roads softly hazed below and renders pitched roofs over single-story
	 * ground-floor wings and outbuildings so upper stories sit in real architectural context.
	 */
	private static void drawLowerElevationContext(
		List<ElementGroup> groups, Frame f, Map<String, Object> scene, Map<String, Object> opts, Object level,
		List<Map<String, Object>> upperRooms, Map<String, AssetService.Texture> texMap, double line) {
		Integer lvl = intLevelObj(level);
		if (lvl == null || lvl < 1 || Boolean.FALSE.equals(opts.get("show_lower_context"))
				|| "DUNGEON".equalsIgnoreCase(str(scene.get("kind")))) {
			return;
		}
		Map<String, Object> lower = object(scene.get("lower_context"));
		List<Map<String, Object>> groundRooms;
		List<Map<String, Object>> groundWalls;
		List<Map<String, Object>> groundDoors;
		List<Map<String, Object>> groundTerrain;
		List<Map<String, Object>> groundFeatures;
		List<Map<String, Object>> groundRoads;
		List<Map<String, Object>> groundRivers;
		List<Map<String, Object>> groundDecor;
		List<Map<String, Object>> groundObjects;
		if (!lower.isEmpty()) {
			groundRooms = entries(lower.get("rooms"));
			groundWalls = entries(lower.get("walls"));
			groundDoors = entries(lower.get("doors"));
			groundTerrain = entries(lower.get("terrain"));
			groundFeatures = entries(lower.get("features"));
			groundRoads = entries(lower.get("roads"));
			groundRivers = entries(lower.get("rivers"));
			groundDecor = entries(lower.get("decor"));
			groundObjects = entries(lower.get("objects"));
		} else {
			groundRooms = entries(scene.get("rooms")).stream()
					.filter(r -> r.containsKey("level") && Integer.valueOf(0).equals(intLevelObj(r.get("level"))))
					.toList();
			if (groundRooms.isEmpty()) {
				return;
			}
			groundWalls = entries(scene.get("walls")).stream()
					.filter(w -> Integer.valueOf(0).equals(intLevelObj(w.getOrDefault("level", 0)))).toList();
			groundDoors = entries(scene.get("doors")).stream()
					.filter(d -> Integer.valueOf(0).equals(intLevelObj(d.getOrDefault("level", 0)))).toList();
			groundTerrain = entries(scene.get("terrain")).stream()
					.filter(t -> Integer.valueOf(0).equals(intLevelObj(t.getOrDefault("level", 0)))).toList();
			groundFeatures = entries(scene.get("features")).stream()
					.filter(feat -> Integer.valueOf(0).equals(intLevelObj(feat.getOrDefault("level", 0)))).toList();
			groundRoads = entries(scene.get("roads")).stream()
					.filter(r -> Integer.valueOf(0).equals(intLevelObj(r.getOrDefault("level", 0)))).toList();
			groundRivers = entries(scene.get("rivers")).stream()
					.filter(r -> Integer.valueOf(0).equals(intLevelObj(r.getOrDefault("level", 0)))).toList();
			groundDecor = entries(scene.get("decor")).stream()
					.filter(d -> Integer.valueOf(0).equals(intLevelObj(d.getOrDefault("level", 0)))).toList();
			groundObjects = entries(scene.get("objects")).stream()
					.filter(o -> Integer.valueOf(0).equals(intLevelObj(o.getOrDefault("level", 0)))).toList();
		}
		if (groundRooms.isEmpty()) {
			return;
		}

		List<Map<String, Object>> outdoorRooms = new ArrayList<>();
		List<Map<String, Object>> roofedRooms = new ArrayList<>();
		for (Map<String, Object> r : groundRooms) {
			if (MapPropCatalog.isOutdoorRoom(r)) {
				outdoorRooms.add(r);
			} else {
				roofedRooms.add(r);
			}
		}

		List<Primitive> lowerGround = new ArrayList<>();
		String domGround = "GRASS";
		for (int i = 0; i < outdoorRooms.size(); i++) {
			Map<String, Object> r = outdoorRooms.get(i);
			String key = String.valueOf(r.getOrDefault("key", "lower-yard-" + i));
			String rawMat = String.valueOf(r.getOrDefault("material", "COBBLESTONE"));
			if (i == 0) {
				domGround = rawMat.toUpperCase(Locale.ROOT);
			}
			drawRoomOrTerrain(lowerGround, f, r, rawMat, false, texMap, CartoMath.hashString("lower-room:" + key));
		}
		for (Map<String, Object> feat : groundTerrain) {
			if (feat.get("polygon_ft") != null || feat.get("rect_ft") != null) {
				String rawMat = String.valueOf(feat.getOrDefault("material", feat.getOrDefault("kind", "GRASS")));
				drawRoomOrTerrain(lowerGround, f, feat, rawMat, true, texMap,
						CartoMath.hashString("lower-terrain:" + feat.get("key")));
			}
		}
		for (Map<String, Object> feat : groundFeatures) {
			if (feat.get("polygon_ft") != null || feat.get("rect_ft") != null) {
				String rawMat = String.valueOf(feat.getOrDefault("material", feat.getOrDefault("kind", "GRASS")));
				drawRoomOrTerrain(lowerGround, f, feat, rawMat, true, texMap,
						CartoMath.hashString("lower-feat:" + feat.get("key")));
			}
		}
		List<WaySegment> ways = new ArrayList<>();
		for (List<Map<String, Object>> src : List.of(groundFeatures, groundRoads, groundRivers)) {
			for (Map<String, Object> path : src) {
				List<double[]> pts = points(path.getOrDefault("path_ft", path.get("points_ft")));
				if (pts.size() >= 2) {
					String kind = String.valueOf(path.getOrDefault("kind", "ROAD")).toUpperCase(Locale.ROOT);
					double widthFt = number(path.get("width_ft"), kind.contains("RIVER") ? 10.0 : 8.0);
					ways.add(new WaySegment(kind, widthFt, pts));
				}
			}
		}
		for (WaySegment way : mergeContiguousWays(ways)) {
			long seed = wayGeometrySeed(way.kind(), way.widthFt(), way.pts());
			if (way.kind().contains("RIVER") || way.kind().contains("STREAM")) {
				drawOrganicRiver(lowerGround, f, way.pts(), way.widthFt(), seed);
			} else {
				drawOrganicRoad(lowerGround, f, way.pts(), way.widthFt(), domGround, seed);
			}
		}

		// Courtyard perimeter walls, gates & strictly outdoor yard props (never indoor ground contents)
		if (!groundWalls.isEmpty()) {
			drawWalls(lowerGround, f, groundWalls, line * 0.85);
		}
		for (Map<String, Object> door : groundDoors) {
			if (!Boolean.TRUE.equals(door.get("hidden"))
					&& !"SECRET".equalsIgnoreCase(String.valueOf(door.get("state")))) {
				double[] mid = segmentMidpoint(door);
				if (mid != null && roomAtPoint(roofedRooms, mid[0], mid[1]) == null) {
					drawDoor(lowerGround, f, door, groundRooms, groundWalls, line * 0.85);
				}
			}
		}
		for (int pass = 0; pass < 2; pass++) {
			List<Map<String, Object>> items = pass == 0 ? groundDecor : groundObjects;
			boolean isDecor = pass == 0;
			for (int i = 0; i < items.size(); i++) {
				Map<String, Object> item = items.get(i);
				if (Boolean.TRUE.equals(item.get("hidden")) || Boolean.TRUE.equals(item.get("concealed"))) {
					continue;
				}
				MapPropCatalog.PropSpec spec = MapPropCatalog.resolve(item);
				double wFt = number(item.get("width_ft"), spec != null ? spec.defaultWidthFt() : 3.0);
				double hFt = number(item.get("height_ft"), spec != null ? spec.defaultHeightFt() : 3.0);
				double[] center = objectCenter(item, wFt, hFt);
				if (center == null || roomAtPoint(roofedRooms, center[0], center[1]) != null) {
					continue;
				}
				if (spec != null && ("window".equals(spec.id()) || "torch_sconce".equals(spec.id()))) {
					continue;
				}
				emitProp(lowerGround, f, item, spec, isDecor, i, null);
			}
		}
		if (!lowerGround.isEmpty()) {
			double pad = Math.max(16.0, f.ppf * 2.0);
			int veil = f.contrast ? 0xffffff : (f.parchment ? 0xc8bba0 : 0x161c24);
			double veilAlpha = f.contrast ? 0.35 : 0.30;
			lowerGround.add(new Fill(PathData.rect(-2.0, -2.0, f.canvasW + pad, f.canvasH + pad), veil, veilAlpha));
			groups.add(new ElementGroup("lower-context", "LOWER_CONTEXT", 1, null, lowerGround));
		}

		// Pitched roofs over single-story enclosed ground rooms not fully covered by the upper floor
		List<Primitive> roofPrims = new ArrayList<>();
		for (int i = 0; i < roofedRooms.size(); i++) {
			Map<String, Object> r = roofedRooms.get(i);
			if (isFullyCoveredByUpperStory(r, upperRooms)) {
				continue;
			}
			String key = String.valueOf(r.getOrDefault("key", "roof-" + i));
			drawPitchedRoof(roofPrims, f, r, upperRooms, line, CartoMath.hashString("roof:" + key));
		}
		if (!roofPrims.isEmpty()) {
			groups.add(new ElementGroup("lower-roofs", "LOWER_ROOFS", 1, null, roofPrims));
		}
	}

	private static double[] cropBoundsToLevel(
		double[] fullBounds, List<Map<String, Object>> levelRooms, double gridFt) {
		double minX = Double.POSITIVE_INFINITY, minY = Double.POSITIVE_INFINITY;
		double maxX = Double.NEGATIVE_INFINITY, maxY = Double.NEGATIVE_INFINITY;
		for (Map<String, Object> r : levelRooms) {
			double[] b = roomBounds(r);
			if (b != null) {
				minX = Math.min(minX, b[0]);
				minY = Math.min(minY, b[1]);
				maxX = Math.max(maxX, b[0] + b[2]);
				maxY = Math.max(maxY, b[1] + b[3]);
			}
		}
		if (!Double.isFinite(minX) || maxX <= minX || maxY <= minY) {
			return fullBounds;
		}
		double step = Math.max(1.0, gridFt);
		double pad = step;
		double x0 = Math.max(fullBounds[0], StrictMath.floor((minX - pad) / step) * step);
		double y0 = Math.max(fullBounds[1], StrictMath.floor((minY - pad) / step) * step);
		double x1 = Math.min(fullBounds[0] + fullBounds[2], StrictMath.ceil((maxX + pad) / step) * step);
		double y1 = Math.min(fullBounds[1] + fullBounds[3], StrictMath.ceil((maxY + pad) / step) * step);
		return (x1 > x0 && y1 > y0) ? new double[] {x0, y0, x1 - x0, y1 - y0} : fullBounds;
	}

	private static boolean isFullyCoveredByUpperStory(Map<String, Object> room, List<Map<String, Object>> upperRooms) {
		double[] b = roomBounds(room);
		if (b == null || upperRooms.isEmpty()) {
			return false;
		}
		int covered = 0, total = 0;
		for (int iy = 0; iy < 3; iy++) {
			double py = b[1] + b[3] * (0.18 + 0.32 * iy);
			for (int ix = 0; ix < 3; ix++) {
				double px = b[0] + b[2] * (0.18 + 0.32 * ix);
				total++;
				if (roomAtPoint(upperRooms, px, py) != null) {
					covered++;
				}
			}
		}
		return covered == total;
	}

	private static void drawPitchedRoof(
		List<Primitive> out, Frame f, Map<String, Object> room, List<Map<String, Object>> upperRooms, double line,
		long seed) {
		double[] b = roomBounds(room);
		if (b == null || b[2] < 2.0 || b[3] < 2.0) {
			return;
		}
		double rx = b[0], ry = b[1], rw = b[2], rh = b[3];
		double midX = rx + rw * 0.5, midY = ry + rh * 0.5;
		double ovW = roomAtPoint(upperRooms, rx - 0.6, midY) == null ? 0.45 : 0.0;
		double ovE = roomAtPoint(upperRooms, rx + rw + 0.6, midY) == null ? 0.45 : 0.0;
		double ovS = roomAtPoint(upperRooms, midX, ry - 0.6) == null ? 0.45 : 0.0;
		double ovN = roomAtPoint(upperRooms, midX, ry + rh + 0.6) == null ? 0.45 : 0.0;

		double x0 = Math.max(f.bounds[0], rx - ovW);
		double x1 = Math.min(f.bounds[0] + f.bounds[2], rx + rw + ovE);
		double y0 = Math.max(f.bounds[1], ry - ovS);
		double y1 = Math.min(f.bounds[1] + f.bounds[3], ry + rh + ovN);
		double w = x1 - x0, h = y1 - y0;
		if (w < 1.5 || h < 1.5) {
			return;
		}

		String roofStyle = String.valueOf(room.getOrDefault("roof", "")).trim().toUpperCase(Locale.ROOT);
		if (roofStyle.isEmpty()) {
			String mat = String.valueOf(room.getOrDefault("material", "STONE")).toUpperCase(Locale.ROOT);
			roofStyle = ("MARBLE".equals(mat) || "GRANITE".equals(mat) || "DECORATIVE_TILE".equals(mat)) ? "SLATE"
					: "SHINGLE";
		}
		int base = switch (roofStyle) {
		case "SLATE" -> 0x525d69;
		case "TILE", "TERRACOTTA" -> 0x91543d;
		case "THATCH" -> 0x99804b;
		default -> 0x6b5039;
		};
		if (f.contrast) {
			base = 0xaaaaaa;
		} else if (f.parchment) {
			base = TacticalProps.mixRgb(base, 0x8f7c5e, 0.25);
		}
		int sunSlope = TacticalProps.adjustRgb(base, 1.13);
		int shadeSlope = TacticalProps.adjustRgb(base, 0.79);
		int sunHip = TacticalProps.adjustRgb(base, 1.04);
		int shadeHip = TacticalProps.adjustRgb(base, 0.73);
		int courseCol = TacticalProps.adjustRgb(base, 0.56);
		int ridgeCol = TacticalProps.adjustRgb(base, 1.26);

		if (!f.contrast) {
			out.add(new Fill(f.worldRect(x0 + 0.55, y0 - 0.65, w, h), SHADOW, 0.26));
		}

		boolean horizontal = w >= h;
		double courseStep = "THATCH".equals(roofStyle) ? 1.75 : 1.35;
		if (horizontal) {
			double cy = (y0 + y1) * 0.5;
			double halfSpan = Math.max(0.5, (y1 - y0) * 0.5);
			double hipW = ovW > 0 ? Math.min(halfSpan * 0.82, w * 0.28) : 0.0;
			double hipE = ovE > 0 ? Math.min(halfSpan * 0.82, w * 0.28) : 0.0;
			double rx0 = x0 + hipW, rx1 = Math.max(rx0 + 0.2, x1 - hipE);

			out.add(new Fill(worldPoly(f, new double[][] {{x0, y1}, {x1, y1}, {rx1, cy}, {rx0, cy}}), sunSlope, 1.0));
			out.add(new Fill(worldPoly(f, new double[][] {{x0, y0}, {rx0, cy}, {rx1, cy}, {x1, y0}}), shadeSlope, 1.0));
			if (hipW > 0.1) {
				out.add(new Fill(worldPoly(f, new double[][] {{x0, y0}, {x0, y1}, {rx0, cy}}), sunHip, 1.0));
			}
			if (hipE > 0.1) {
				out.add(new Fill(worldPoly(f, new double[][] {{x1, y0}, {rx1, cy}, {x1, y1}}), shadeHip, 1.0));
			}
			if (!f.contrast) {
				int row = 0;
				for (double d = courseStep; d < halfSpan - 0.25; d += courseStep, row++) {
					double frac = d / halfSpan;
					double lx = x0 + hipW * frac;
					double rxLine = x1 - hipE * frac;
					if (rxLine - lx > 0.6) {
						out.add(new Stroke(f.worldLine(lx, y1 - d, rxLine, y1 - d), courseCol, 0.36, line * 0.65));
						out.add(new Stroke(f.worldLine(lx, y0 + d, rxLine, y0 + d), courseCol, 0.42, line * 0.65));
						if (!"THATCH".equals(roofStyle) && f.ppf >= 12.0) {
							double shingleW = 1.6;
							double off = (row % 2 == 0) ? 0.0 : shingleW * 0.5;
							for (double sx = lx + 0.8 + off; sx < rxLine - 0.6; sx += shingleW) {
								if (rand(CartoMath.hashLongs(seed, row, (long) (sx * 4)), 1) < 0.55) {
									out.add(new Stroke(
											f.worldLine(sx, y1 - d, sx, Math.min(y1, y1 - d + courseStep * 0.75)),
											courseCol, 0.25, line * 0.5));
									out.add(new Stroke(
											f.worldLine(sx, y0 + d, sx, Math.max(y0, y0 + d - courseStep * 0.75)),
											courseCol, 0.28, line * 0.5));
								}
							}
						}
					}
				}
			}
			if (hipW > 0.1) {
				out.add(new Stroke(f.worldLine(x0, y0, rx0, cy), INK, 0.72, line * 0.9));
				out.add(new Stroke(f.worldLine(x0, y1, rx0, cy), INK, 0.72, line * 0.9));
			}
			if (hipE > 0.1) {
				out.add(new Stroke(f.worldLine(x1, y0, rx1, cy), INK, 0.72, line * 0.9));
				out.add(new Stroke(f.worldLine(x1, y1, rx1, cy), INK, 0.72, line * 0.9));
			}
			out.add(new Stroke(f.worldLine(rx0, cy, rx1, cy), INK, 0.88, line * 1.9));
			out.add(new Stroke(f.worldLine(rx0, cy, rx1, cy), ridgeCol, 0.92, line * 0.95));
		} else {
			double cx = (x0 + x1) * 0.5;
			double halfSpan = Math.max(0.5, (x1 - x0) * 0.5);
			double hipS = ovS > 0 ? Math.min(halfSpan * 0.82, h * 0.28) : 0.0;
			double hipN = ovN > 0 ? Math.min(halfSpan * 0.82, h * 0.28) : 0.0;
			double ry0 = y0 + hipS, ry1 = Math.max(ry0 + 0.2, y1 - hipN);

			out.add(new Fill(worldPoly(f, new double[][] {{x0, y0}, {x0, y1}, {cx, ry1}, {cx, ry0}}), sunSlope, 1.0));
			out.add(new Fill(worldPoly(f, new double[][] {{x1, y0}, {cx, ry0}, {cx, ry1}, {x1, y1}}), shadeSlope, 1.0));
			if (hipN > 0.1) {
				out.add(new Fill(worldPoly(f, new double[][] {{x0, y1}, {x1, y1}, {cx, ry1}}), sunHip, 1.0));
			}
			if (hipS > 0.1) {
				out.add(new Fill(worldPoly(f, new double[][] {{x0, y0}, {cx, ry0}, {x1, y0}}), shadeHip, 1.0));
			}
			if (!f.contrast) {
				for (double d = courseStep; d < halfSpan - 0.25; d += courseStep) {
					double frac = d / halfSpan;
					double by = y0 + hipS * frac;
					double ty = y1 - hipN * frac;
					if (ty - by > 0.6) {
						out.add(new Stroke(f.worldLine(x0 + d, by, x0 + d, ty), courseCol, 0.36, line * 0.65));
						out.add(new Stroke(f.worldLine(x1 - d, by, x1 - d, ty), courseCol, 0.42, line * 0.65));
					}
				}
			}
			if (hipS > 0.1) {
				out.add(new Stroke(f.worldLine(x0, y0, cx, ry0), INK, 0.72, line * 0.9));
				out.add(new Stroke(f.worldLine(x1, y0, cx, ry0), INK, 0.72, line * 0.9));
			}
			if (hipN > 0.1) {
				out.add(new Stroke(f.worldLine(x0, y1, cx, ry1), INK, 0.72, line * 0.9));
				out.add(new Stroke(f.worldLine(x1, y1, cx, ry1), INK, 0.72, line * 0.9));
			}
			out.add(new Stroke(f.worldLine(cx, ry0, cx, ry1), INK, 0.88, line * 1.9));
			out.add(new Stroke(f.worldLine(cx, ry0, cx, ry1), ridgeCol, 0.92, line * 0.95));
		}
		out.add(new Stroke(f.worldRect(x0, y0, w, h), INK, 0.88, line * 1.1));
	}

	private static PathData worldPoly(Frame f, double[][] worldPts) {
		PathData.Builder b = PathData.builder();
		for (int i = 0; i < worldPts.length; i++) {
			double px = f.px(worldPts[i][0]), py = f.py(worldPts[i][1]);
			if (i == 0) {
				b.moveTo(px, py);
			} else {
				b.lineTo(px, py);
			}
		}
		return b.close().build();
	}

	private static double[] roomBounds(Map<String, Object> room) {
		double[] rect = numbers(room.get("rect_ft"), 4);
		if (rect != null && rect[2] > 0 && rect[3] > 0) {
			return rect;
		}
		List<double[]> poly = points(room.get("polygon_ft"));
		if (poly.size() < 3) {
			return null;
		}
		double minX = Double.POSITIVE_INFINITY, minY = Double.POSITIVE_INFINITY;
		double maxX = Double.NEGATIVE_INFINITY, maxY = Double.NEGATIVE_INFINITY;
		for (double[] p : poly) {
			minX = Math.min(minX, p[0]);
			minY = Math.min(minY, p[1]);
			maxX = Math.max(maxX, p[0]);
			maxY = Math.max(maxY, p[1]);
		}
		return new double[] {minX, minY, maxX - minX, maxY - minY};
	}

	private static Map<String, Object> roomAtPoint(List<Map<String, Object>> rooms, double wx, double wy) {
		if (rooms == null) {
			return null;
		}
		for (Map<String, Object> r : rooms) {
			double[] rect = numbers(r.get("rect_ft"), 4);
			if (rect != null) {
				if (wx >= rect[0] - 1e-4 && wx <= rect[0] + rect[2] + 1e-4 && wy >= rect[1] - 1e-4
						&& wy <= rect[1] + rect[3] + 1e-4) {
					return r;
				}
				continue;
			}
			List<double[]> poly = points(r.get("polygon_ft"));
			if (poly.size() >= 3 && pointInPoly(poly, wx, wy)) {
				return r;
			}
		}
		return null;
	}

	private static double roomAreaSqFt(Map<String, Object> room) {
		double[] rect = numbers(room.get("rect_ft"), 4);
		if (rect != null) {
			return Math.max(0.0, rect[2] * rect[3]);
		}
		List<double[]> poly = points(room.get("polygon_ft"));
		if (poly.size() < 3) {
			return 0.0;
		}
		double sum = 0.0;
		for (int i = 0; i < poly.size(); i++) {
			double[] a = poly.get(i), b = poly.get((i + 1) % poly.size());
			sum += a[0] * b[1] - b[0] * a[1];
		}
		return Math.abs(sum) * 0.5;
	}

	private static Integer intLevelObj(Object value) {
		if (value instanceof Number n) {
			return n.intValue();
		}
		if (value instanceof String s && !s.isBlank()) {
			try {
				return Integer.parseInt(s.trim());
			} catch (NumberFormatException ignored) {
				return null;
			}
		}
		return null;
	}

	private static void drawRoomOrTerrain(
		List<Primitive> out, Frame f, Map<String, Object> area, String rawMaterial, boolean organicEdge,
		Map<String, AssetService.Texture> textures, long seed) {
		double[] rect = numbers(area.get("rect_ft"), 4);
		List<double[]> outer = points(area.get("polygon_ft"));
		boolean isRect = false;
		if (outer.isEmpty() && rect != null) {
			if (rect[2] <= 0 || rect[3] <= 0) {
				throw RpgException.invalidArgument("Room rectangles need positive dimensions.");
			}
			isRect = true;
			outer = List.of(new double[] {rect[0], rect[1]}, new double[] {rect[0] + rect[2], rect[1]},
					new double[] {rect[0] + rect[2], rect[1] + rect[3]}, new double[] {rect[0], rect[1] + rect[3]});
		}
		if (outer.size() < 3) {
			return;
		}
		List<List<double[]>> holes = new ArrayList<>();
		if (area.get("holes_ft") instanceof List<?> rings) {
			if (rings.size() > 128) {
				throw RpgException.invalidArgument("A polygon may have at most 128 holes per render.");
			}
			for (Object ring : rings) {
				List<double[]> h = points(ring);
				if (h.size() < 3) {
					throw RpgException.invalidArgument("Polygon holes need at least three vertices.");
				}
				holes.add(h);
			}
		}

		String material = rawMaterial.toUpperCase(Locale.ROOT);
		List<double[]> drawPoly = outer;
		boolean organicBiome = "FOREST".equals(material) || "WOODLAND".equals(material) || "JUNGLE".equals(material)
				|| "MARSH".equals(material) || "SWAMP".equals(material) || "WATER".equals(material)
				|| "SHALLOW_WATER".equals(material) || "LAKE".equals(material) || "GLACIER".equals(material)
				|| "SNOW".equals(material);
		if (organicEdge && organicBiome && holes.isEmpty()) {
			drawPoly = scallopInteriorEdges(outer, f.bounds, "WATER".equals(material) ? 1.8 : 1.35, seed);
		}

		PathData polyPath = buildPolyPath(f, drawPoly, holes);
		// Custom imported PNG tile repeats in world coordinates across adjacent room pieces
		AssetService.Texture custom = textures.get(rawMaterial);
		if (custom != null && !f.contrast) {
			out.add(new TextureFill(polyPath, custom.raster(), f.px(0), f.py(0), custom.repeatFeet() * f.ppf, true));
			return;
		}

		int baseColor = materialBaseRgb(material, f.parchment, f.contrast);
		out.add(new Fill(polyPath, baseColor, 1.0, true));
		if (f.contrast) {
			return;
		}

		double minX = Double.POSITIVE_INFINITY, maxX = Double.NEGATIVE_INFINITY;
		double minY = Double.POSITIVE_INFINITY, maxY = Double.NEGATIVE_INFINITY;
		for (double[] pt : drawPoly) {
			minX = Math.min(minX, pt[0]);
			maxX = Math.max(maxX, pt[0]);
			minY = Math.min(minY, pt[1]);
			maxY = Math.max(maxY, pt[1]);
		}

		boolean simpleRect = isRect && holes.isEmpty();
		switch (material) {
		case "WOOD", "TIMBER", "OAK", "MAHOGANY", "WALNUT", "DARK_WOOD", "SPRUCE", "PINE", "BIRCH", "WEATHERED_WOOD",
				"DRIFTWOOD", "EBONY" ->
			drawWoodPlanks(out, f, minX, minY, maxX, maxY, drawPoly, holes, simpleRect, baseColor, material, seed);
		case "STONE", "LIMESTONE", "ROUGH_STONE", "DAMP_STONE", "MOSS", "CAVE", "ROCK", "SANDSTONE", "GRANITE",
				"BASALT" ->
			drawAshlarStone(out, f, minX, minY, maxX, maxY, drawPoly, holes, simpleRect, baseColor,
					material.contains("DAMP") || "MOSS".equals(material),
					material.contains("ROUGH") || "CAVE".equals(material), "GRANITE".equals(material), seed);
		case "MARBLE", "OBSIDIAN" -> drawVeinedStoneFloor(out, f, minX, minY, maxX, maxY, drawPoly, holes, simpleRect,
				baseColor, "OBSIDIAN".equals(material), seed);
		case "DECORATIVE_TILE", "TILE" ->
			drawDecorativeTiles(out, f, minX, minY, maxX, maxY, drawPoly, holes, simpleRect, baseColor, seed);
		case "COBBLESTONE" ->
			drawCobblestone(out, f, minX, minY, maxX, maxY, drawPoly, holes, simpleRect, baseColor, seed);
		case "CARPET" -> drawCarpetFloor(out, f, minX, minY, maxX, maxY, drawPoly, holes, simpleRect, baseColor, seed);
		case "GRASS", "GRASSLAND", "MEADOW", "FIELD" ->
			drawGrassTexture(out, f, minX, minY, maxX, maxY, drawPoly, holes, simpleRect, baseColor, false, seed);
		case "SAVANNAH", "STEPPE" ->
			drawGrassTexture(out, f, minX, minY, maxX, maxY, drawPoly, holes, simpleRect, baseColor, true, seed);
		case "MOOR", "HEATH" ->
			drawMoorHeathTexture(out, f, minX, minY, maxX, maxY, drawPoly, holes, simpleRect, baseColor, seed);
		case "FOREST", "WOODLAND", "JUNGLE" -> drawForestUnderstory(out, f, minX, minY, maxX, maxY, drawPoly, holes,
				baseColor, "JUNGLE".equals(material), seed);
		case "MARSH", "SWAMP" -> drawMarshTexture(out, f, minX, minY, maxX, maxY, drawPoly, holes, baseColor, seed);
		case "DESERT", "SAND" ->
			drawDesertDunes(out, f, minX, minY, maxX, maxY, drawPoly, holes, simpleRect, baseColor, seed);
		case "BADLANDS" ->
			drawBadlandsStrata(out, f, minX, minY, maxX, maxY, drawPoly, holes, simpleRect, baseColor, seed);
		case "ASHLAND" ->
			drawAshlandTexture(out, f, minX, minY, maxX, maxY, drawPoly, holes, simpleRect, baseColor, seed);
		case "TUNDRA" ->
			drawTundraTexture(out, f, minX, minY, maxX, maxY, drawPoly, holes, simpleRect, baseColor, seed);
		case "GLACIER", "ICE", "SNOW" -> drawSnowIceTexture(out, f, minX, minY, maxX, maxY, drawPoly, holes, simpleRect,
				baseColor, "SNOW".equals(material), seed);
		case "WATER", "SHALLOW_WATER", "RIVER", "LAKE" ->
			drawWaterRipples(out, f, minX, minY, maxX, maxY, drawPoly, holes, seed);
		case "EARTH", "DIRT", "MUD" ->
			drawEarthPebbles(out, f, minX, minY, maxX, maxY, drawPoly, holes, baseColor, seed);
		default -> drawAshlarStone(out, f, minX, minY, maxX, maxY, drawPoly, holes, simpleRect, baseColor, false, false,
				false, seed);
		}
	}

	private static int materialBaseRgb(String mat, boolean parchment, boolean contrast) {
		if (contrast) {
			return ("VOID".equals(mat) || "PIT".equals(mat)) ? 0x202020 : 0xeeeeea;
		}
		int c = switch (mat) {
		case "WOOD", "TIMBER", "OAK" -> 0xb68c5a;
		case "MAHOGANY" -> 0x7b3c2d;
		case "WALNUT", "DARK_WOOD" -> 0x69482e;
		case "SPRUCE" -> 0xcfa972;
		case "PINE", "BIRCH" -> 0xd9b886;
		case "WEATHERED_WOOD", "DRIFTWOOD" -> 0x948c80;
		case "EBONY" -> 0x3b3330;
		case "STONE", "LIMESTONE" -> 0xb6b0a2;
		case "ROUGH_STONE", "CAVE", "ROCK" -> 0x9b968a;
		case "DAMP_STONE", "MOSS" -> 0x8e9987;
		case "MARBLE" -> 0xe3ded3;
		case "GRANITE" -> 0x7d8186;
		case "SANDSTONE" -> 0xc9a370;
		case "BASALT" -> 0x52555c;
		case "OBSIDIAN" -> 0x322d3d;
		case "DECORATIVE_TILE", "TILE" -> 0xcfc4ac;
		case "COBBLESTONE" -> 0x9d988d;
		case "CARPET" -> 0x8f3a3a;
		case "GRASS", "GRASSLAND", "MEADOW", "FIELD" -> 0x9eb274;
		case "FOREST", "WOODLAND" -> 0x627e4c;
		case "JUNGLE" -> 0x486e3f;
		case "SAVANNAH" -> 0xc4b370;
		case "STEPPE" -> 0xb3a874;
		case "MARSH", "SWAMP" -> 0x697c5b;
		case "MOOR", "HEATH" -> 0x838461;
		case "DESERT", "SAND" -> 0xd9c28e;
		case "BADLANDS" -> 0xb97c56;
		case "ASHLAND" -> 0x595450;
		case "TUNDRA" -> 0x9fa89d;
		case "GLACIER", "ICE" -> 0xc4dfe6;
		case "SNOW" -> 0xe6ecee;
		case "EARTH", "DIRT" -> 0xa68e66;
		case "MUD" -> 0x7c684b;
		case "WATER", "SHALLOW_WATER", "RIVER", "LAKE" -> 0x5c8ea3;
		case "VOID", "PIT" -> 0x262320;
		default -> 0xb2aca0;
		};
		return parchment ? TacticalProps.mixRgb(c, 0xd8c39b, 0.30) : c;
	}

	private static void drawWoodPlanks(
		List<Primitive> out, Frame f, double minX, double minY, double maxX, double maxY, List<double[]> poly,
		List<List<double[]>> holes, boolean simpleRect, int baseRgb, String material, long seed) {
		double plankH = 0.78;
		int seamCol = "EBONY".equals(material) ? 0x1e1917 : TacticalProps.adjustRgb(baseRgb, 0.56);
		int darkWash = TacticalProps.adjustRgb(baseRgb, 0.72);
		int lightWash = TacticalProps.adjustRgb(baseRgb, "EBONY".equals(material) ? 1.38 : 1.24);
		double seamW = Math.max(0.55, f.ppf * 0.032);
		boolean knotty = !"MAHOGANY".equals(material) && !"EBONY".equals(material);

		int row = 0;
		for (double y = minY; y < maxY - 0.05; y += plankH, row++) {
			double y1 = Math.min(maxY, y + plankH);
			long rowHash = CartoMath.hashLongs(seed, row, 11L);
			double offset = CartoMath.unitDouble(rowHash) * 5.5;
			double x = minX - offset;
			int col = 0;
			while (x < maxX - 0.02) {
				long h = CartoMath.hashLongs(rowHash, col, 29L);
				double len = 4.6 + CartoMath.unitDouble(h) * 4.4;
				double x0 = Math.max(minX, x);
				double x1 = Math.min(maxX, x + len);
				if (x1 - x0 > 0.15) {
					if (simpleRect || rectInsideWithHoles(poly, holes, x0, y, x1, y1)) {
						double tone = rand(h, 1);
						if (tone < 0.36) {
							out.add(new Fill(f.worldRect(x0, y, x1 - x0, y1 - y), darkWash,
									0.10 + (0.36 - tone) * 0.25));
						} else if (tone > 0.64) {
							out.add(new Fill(f.worldRect(x0, y, x1 - x0, y1 - y), lightWash,
									0.08 + (tone - 0.64) * 0.22));
						}
						if (x1 - x0 > 2.0 && rand(h, 2) < 0.62) {
							double gy = y + (y1 - y) * (0.28 + 0.44 * rand(h, 3));
							double gx0 = x0 + 0.35;
							double gx1 = x1 - 0.35;
							double midGx = (gx0 + gx1) * 0.5;
							double wave = (rand(h, 4) - 0.5) * (y1 - y) * 0.32;
							PathData grain = PathData.builder().moveTo(f.px(gx0), f.py(gy))
									.quadTo(f.px(midGx), f.py(gy + wave), f.px(gx1), f.py(gy)).build();
							out.add(new Stroke(grain, seamCol, 0.16, seamW * 0.72));
							if (knotty && rand(h, 5) < 0.16 && f.ppf >= 14.0) {
								double kx = gx0 + (gx1 - gx0) * (0.25 + 0.5 * rand(h, 6));
								out.add(new Stroke(f.worldEllipse(kx, gy, 0.22, 0.10), seamCol, 0.22, seamW * 0.65));
							}
						}
						if (x > minX + 0.08) {
							out.add(new Stroke(f.worldLine(x0, y, x0, y1), seamCol, 0.48, seamW * 0.95));
							if (f.ppf >= 14.0 && x1 - x0 > 0.6) {
								double nx = x0 + 0.18;
								out.add(new Fill(f.worldCircle(nx, y + (y1 - y) * 0.28, 0.055), seamCol, 0.55));
								out.add(new Fill(f.worldCircle(nx, y + (y1 - y) * 0.72, 0.055), seamCol, 0.55));
							}
						}
					}
				}
				x += len;
				col++;
			}
			if (y > minY + 0.05 && simpleRect) {
				out.add(new Stroke(f.worldLine(minX, y, maxX, y), seamCol, 0.42, seamW));
			}
		}
	}

	private static void drawAshlarStone(
		List<Primitive> out, Frame f, double minX, double minY, double maxX, double maxY, List<double[]> poly,
		List<List<double[]>> holes, boolean simpleRect, int baseRgb, boolean damp, boolean rough, boolean granite,
		long seed) {
		double courseH = rough ? 1.65 : 1.85;
		int mortar = TacticalProps.adjustRgb(baseRgb, 0.58);
		int darkTone = TacticalProps.adjustRgb(baseRgb, 0.76);
		int lightTone = TacticalProps.adjustRgb(baseRgb, 1.18);
		double mortarW = Math.max(0.65, f.ppf * 0.036);

		int row = 0;
		for (double y = minY; y < maxY - 0.05; y += courseH, row++) {
			double y1 = Math.min(maxY, y + courseH);
			long rowHash = CartoMath.hashLongs(seed, row, 43L);
			double x = minX - (row % 2 == 0 ? 0.0 : 1.15) - CartoMath.unitDouble(rowHash) * 0.8;
			int col = 0;
			while (x < maxX - 0.02) {
				long h = CartoMath.hashLongs(rowHash, col, 67L);
				double w = (rough ? 1.8 : 2.1) + CartoMath.unitDouble(h) * 1.45;
				double x0 = Math.max(minX, x);
				double x1 = Math.min(maxX, x + w);
				if (x1 - x0 > 0.25) {
					if (simpleRect || rectInsideWithHoles(poly, holes, x0, y, x1, y1)) {
						double tone = rand(h, 1);
						if (tone < 0.38) {
							out.add(new Fill(f.worldRect(x0 + 0.04, y + 0.04, x1 - x0 - 0.08, y1 - y - 0.08), darkTone,
									0.12 + (0.38 - tone) * 0.28));
						} else if (tone > 0.62) {
							out.add(new Fill(f.worldRect(x0 + 0.04, y + 0.04, x1 - x0 - 0.08, y1 - y - 0.08), lightTone,
									0.10 + (tone - 0.62) * 0.24));
						}
						if (x1 - x0 > 0.6 && y1 - y > 0.5) {
							out.add(new Stroke(f.worldLine(x0 + 0.10, y1 - 0.10, x1 - 0.10, y1 - 0.10), lightTone, 0.26,
									mortarW * 0.7));
							if (granite && rand(h, 7) < 0.65) {
								double fx = x0 + (x1 - x0) * (0.2 + 0.6 * rand(h, 8));
								double fy = y + (y1 - y) * (0.2 + 0.6 * rand(h, 9));
								out.add(new Fill(f.worldCircle(fx, fy, 0.09), 0xd8dce0, 0.35));
							} else if (rand(h, 2) < 0.18 && x1 - x0 > 1.2) {
								double cx = x0 + (x1 - x0) * (0.25 + 0.5 * rand(h, 3));
								double cy = y + (y1 - y) * (0.25 + 0.5 * rand(h, 4));
								double ang = rand(h, 5) * Math.PI;
								double clen = 0.35 + 0.45 * rand(h, 6);
								out.add(new Stroke(f.worldLine(cx, cy, cx + StrictMath.cos(ang) * clen,
										cy + StrictMath.sin(ang) * clen), mortar, 0.30, mortarW * 0.65));
							}
						}
						if (x > minX + 0.08) {
							out.add(new Stroke(f.worldLine(x0, y, x0, y1), mortar, 0.52, mortarW));
						}
					}
				}
				x += w;
				col++;
			}
			if (y > minY + 0.05 && simpleRect) {
				out.add(new Stroke(f.worldLine(minX, y, maxX, y), mortar, 0.52, mortarW));
			}
		}

		if (damp) {
			int patches = Math.max(5, (int) Math.round(((maxX - minX) * (maxY - minY)) / 80.0));
			for (int i = 0; i < patches; i++) {
				long h = CartoMath.hashLongs(seed, i, 409L);
				double px = minX + 1.2 + rand(h, 1) * Math.max(0.5, maxX - minX - 2.4);
				double py = minY + 1.2 + rand(h, 2) * Math.max(0.5, maxY - minY - 2.4);
				double r = 1.5 + rand(h, 3) * 2.4;
				if (!simpleRect && !rectInsideWithHoles(poly, holes, px - r, py - r, px + r, py + r)) {
					continue;
				}
				TacticalProps.Xf pxf = new TacticalProps.Xf(f.px(px), f.py(py), f.ppf, 0);
				out.add(new Fill(pxf.scallopedCrown(0, 0, r, 6, h), 0x4c6848, 0.17));
				out.add(new Fill(pxf.scallopedCrown(0.2, -0.15, r * 0.55, 5, h ^ 0x22L), 0x3f593b, 0.13));
			}
		}
	}

	private static void drawVeinedStoneFloor(
		List<Primitive> out, Frame f, double minX, double minY, double maxX, double maxY, List<double[]> poly,
		List<List<double[]>> holes, boolean simpleRect, int baseRgb, boolean obsidian, long seed) {
		double slab = 2.5;
		int seam = obsidian ? 0x1c1824 : 0xada89e;
		int vein = obsidian ? 0x7e72a4 : 0xb2ada4;
		double seamW = Math.max(0.55, f.ppf * 0.03);
		int ix0 = (int) Math.floor(minX / slab), iy0 = (int) Math.floor(minY / slab);
		int ix1 = (int) Math.ceil(maxX / slab), iy1 = (int) Math.ceil(maxY / slab);
		for (int iy = iy0; iy < iy1; iy++) {
			for (int ix = ix0; ix < ix1; ix++) {
				double x0 = Math.max(minX, ix * slab), y0 = Math.max(minY, iy * slab);
				double x1 = Math.min(maxX, (ix + 1) * slab), y1 = Math.min(maxY, (iy + 1) * slab);
				if (x1 - x0 < 0.25 || y1 - y0 < 0.25) {
					continue;
				}
				if (!simpleRect && !rectInsideWithHoles(poly, holes, x0, y0, x1, y1)) {
					continue;
				}
				long h = CartoMath.hashLongs(seed, ix, iy);
				double v = rand(h, 1);
				if (v < 0.35) {
					out.add(new Fill(f.worldRect(x0, y0, x1 - x0, y1 - y0), TacticalProps.adjustRgb(baseRgb, 0.92),
							0.30));
				}
				// Delicate curved mineral vein or obsidian specular sheen
				if (x1 - x0 > 1.2 && y1 - y0 > 1.2 && rand(h, 2) < 0.72) {
					double vx0 = x0 + (x1 - x0) * (0.1 + 0.3 * rand(h, 3));
					double vy0 = y0 + (y1 - y0) * (0.1 + 0.3 * rand(h, 4));
					double vcx = x0 + (x1 - x0) * (0.35 + 0.3 * rand(h, 5));
					double vcy = y0 + (y1 - y0) * (0.35 + 0.3 * rand(h, 6));
					double vx1 = x0 + (x1 - x0) * (0.65 + 0.28 * rand(h, 7));
					double vy1 = y0 + (y1 - y0) * (0.65 + 0.28 * rand(h, 8));
					out.add(new Stroke(
							PathData.builder().moveTo(f.px(vx0), f.py(vy0))
									.quadTo(f.px(vcx), f.py(vcy), f.px(vx1), f.py(vy1)).build(),
							vein, obsidian ? 0.34 : 0.38, seamW * 0.85));
				}
			}
		}
		if (simpleRect) {
			for (int ix = ix0 + 1; ix < ix1; ix++) {
				double x = ix * slab;
				if (x > minX && x < maxX) {
					out.add(new Stroke(f.worldLine(x, minY, x, maxY), seam, 0.42, seamW));
				}
			}
			for (int iy = iy0 + 1; iy < iy1; iy++) {
				double y = iy * slab;
				if (y > minY && y < maxY) {
					out.add(new Stroke(f.worldLine(minX, y, maxX, y), seam, 0.42, seamW));
				}
			}
		}
	}

	private static void drawDecorativeTiles(
		List<Primitive> out, Frame f, double minX, double minY, double maxX, double maxY, List<double[]> poly,
		List<List<double[]>> holes, boolean simpleRect, int baseRgb, long seed) {
		double tile = 2.5;
		int altRgb = TacticalProps.mixRgb(baseRgb, 0x7e796e, 0.52);
		int grout = TacticalProps.adjustRgb(baseRgb, 0.58);
		int inlay = TacticalProps.adjustRgb(baseRgb, 1.12);
		double groutW = Math.max(0.6, f.ppf * 0.032);

		int ix0 = (int) Math.floor(minX / tile);
		int iy0 = (int) Math.floor(minY / tile);
		int ix1 = (int) Math.ceil(maxX / tile);
		int iy1 = (int) Math.ceil(maxY / tile);
		for (int iy = iy0; iy < iy1; iy++) {
			for (int ix = ix0; ix < ix1; ix++) {
				double x0 = Math.max(minX, ix * tile);
				double y0 = Math.max(minY, iy * tile);
				double x1 = Math.min(maxX, (ix + 1) * tile);
				double y1 = Math.min(maxY, (iy + 1) * tile);
				if (x1 - x0 < 0.15 || y1 - y0 < 0.15) {
					continue;
				}
				if (!simpleRect && !rectInsideWithHoles(poly, holes, x0, y0, x1, y1)) {
					continue;
				}
				boolean dark = ((ix + iy) & 1) == 1;
				if (dark) {
					out.add(new Fill(f.worldRect(x0, y0, x1 - x0, y1 - y0), altRgb, 0.92));
				}
				long h = CartoMath.hashLongs(seed, ix, iy);
				double v = CartoMath.unitDouble(h);
				if (v < 0.30) {
					out.add(new Fill(f.worldRect(x0, y0, x1 - x0, y1 - y0), 0x4b463e, 0.08));
				} else if (v > 0.72) {
					out.add(new Fill(f.worldRect(x0, y0, x1 - x0, y1 - y0), inlay, 0.12));
				}
				if (x1 - x0 > 1.8 && y1 - y0 > 1.8) {
					double m = 0.22;
					out.add(new Stroke(f.worldRect(x0 + m, y0 + m, x1 - x0 - m * 2, y1 - y0 - m * 2),
							dark ? baseRgb : grout, 0.16, groutW * 0.65));
				}
			}
		}
		if (simpleRect) {
			for (int ix = ix0 + 1; ix < ix1; ix++) {
				double x = ix * tile;
				if (x > minX && x < maxX) {
					out.add(new Stroke(f.worldLine(x, minY, x, maxY), grout, 0.42, groutW));
				}
			}
			for (int iy = iy0 + 1; iy < iy1; iy++) {
				double y = iy * tile;
				if (y > minY && y < maxY) {
					out.add(new Stroke(f.worldLine(minX, y, maxX, y), grout, 0.42, groutW));
				}
			}
			if (maxX - minX > 6.0 && maxY - minY > 6.0) {
				out.add(new Stroke(f.worldRect(minX + 1.25, minY + 1.25, maxX - minX - 2.5, maxY - minY - 2.5),
						0x6c6352, 0.32, groutW * 1.6));
			}
		}
	}

	private static void drawCarpetFloor(
		List<Primitive> out, Frame f, double minX, double minY, double maxX, double maxY, List<double[]> poly,
		List<List<double[]>> holes, boolean simpleRect, int baseRgb, long seed) {
		int border = TacticalProps.adjustRgb(baseRgb, 0.68);
		int gold = 0xd2a854;
		if (simpleRect && maxX - minX > 4.0 && maxY - minY > 4.0) {
			out.add(new Stroke(f.worldRect(minX + 0.9, minY + 0.9, maxX - minX - 1.8, maxY - minY - 1.8), gold, 0.55,
					Math.max(1.0, f.ppf * 0.08)));
			out.add(new Stroke(f.worldRect(minX + 1.4, minY + 1.4, maxX - minX - 2.8, maxY - minY - 2.8), border, 0.45,
					Math.max(0.7, f.ppf * 0.05)));
		}
		double step = 3.0;
		for (double y = minY + 1.5; y < maxY - 1.2; y += step) {
			for (double x = minX + 1.5; x < maxX - 1.2; x += step) {
				if (!simpleRect && !insideWithHoles(poly, holes, x, y)) {
					continue;
				}
				TacticalProps.Xf pxf = new TacticalProps.Xf(f.px(x), f.py(y), f.ppf, 0);
				out.add(new Stroke(pxf.polygon(new double[][] {{0, 0.55}, {0.55, 0}, {0, -0.55}, {-0.55, 0}}), gold,
						0.22, Math.max(0.6, f.ppf * 0.03)));
			}
		}
	}

	private static void drawCobblestone(
		List<Primitive> out, Frame f, double minX, double minY, double maxX, double maxY, List<double[]> poly,
		List<List<double[]>> holes, boolean simpleRect, int baseRgb, long seed) {
		double step = 1.25;
		int mortar = TacticalProps.adjustRgb(baseRgb, 0.56);
		double lineW = Math.max(0.55, f.ppf * 0.03);
		int row = 0;
		for (double y = minY + 0.5; y < maxY - 0.3; y += step, row++) {
			double xOff = (row % 2 == 0) ? 0.0 : step * 0.5;
			for (double x = minX + 0.5 + xOff; x < maxX - 0.3; x += step) {
				long h = CartoMath.hashLongs(seed, (long) (x * 10), (long) (y * 10));
				double cx = x + (rand(h, 1) - 0.5) * 0.28;
				double cy = y + (rand(h, 2) - 0.5) * 0.25;
				double rx = 0.42 + rand(h, 3) * 0.16;
				double ry = 0.34 + rand(h, 4) * 0.14;
				if (!simpleRect && !rectInsideWithHoles(poly, holes, cx - rx, cy - ry, cx + rx, cy + ry)) {
					continue;
				}
				int shade = TacticalProps.adjustRgb(baseRgb, 0.86 + rand(h, 5) * 0.26);
				out.add(new Fill(f.worldEllipse(cx, cy, rx, ry), shade, 0.9));
				out.add(new Stroke(f.worldEllipse(cx, cy, rx, ry), mortar, 0.48, lineW));
			}
		}
	}

	private static void drawGrassTexture(
		List<Primitive> out, Frame f, double minX, double minY, double maxX, double maxY, List<double[]> poly,
		List<List<double[]>> holes, boolean simpleRect, int baseRgb, boolean arid, long seed) {
		double area = (maxX - minX) * (maxY - minY);
		int warmPatch = arid ? TacticalProps.mixRgb(baseRgb, 0xd8c284, 0.45)
				: TacticalProps.mixRgb(baseRgb, 0xc9c47e, 0.48);
		int coolPatch = arid ? TacticalProps.mixRgb(baseRgb, 0x9c8e58, 0.40)
				: TacticalProps.mixRgb(baseRgb, 0x6f8d4e, 0.42);
		int tuftInk = TacticalProps.adjustRgb(baseRgb, 0.54);
		double line = Math.max(0.65, f.ppf * 0.045);

		int drifts = Math.min(26, Math.max(8, (int) Math.round(area / 280.0)));
		for (int i = 0; i < drifts; i++) {
			long h = CartoMath.hashLongs(seed, i, 701L);
			double px = minX + rand(h, 1) * (maxX - minX);
			double py = minY + rand(h, 2) * (maxY - minY);
			double r = 5.5 + rand(h, 3) * 9.5;
			if (!simpleRect && !rectInsideWithHoles(poly, holes, px - r, py - r, px + r, py + r)) {
				continue;
			}
			int col = (i % 2 == 0) ? warmPatch : coolPatch;
			TacticalProps.Xf pxf = new TacticalProps.Xf(f.px(px), f.py(py), f.ppf, 0);
			out.add(new Fill(pxf.scallopedCrown(0, 0, r, 7, h), col, 0.22));
		}

		int tufts = Math.min(95, Math.max(20, (int) Math.round(area / 72.0)));
		for (int i = 0; i < tufts; i++) {
			long h = CartoMath.hashLongs(seed, i, 811L);
			double px = minX + 1.8 + rand(h, 1) * Math.max(1.0, maxX - minX - 3.6);
			double py = minY + 1.8 + rand(h, 2) * Math.max(1.0, maxY - minY - 3.6);
			if (!simpleRect && !insideWithHoles(poly, holes, px, py)) {
				continue;
			}
			double sz = 0.52 + rand(h, 3) * 0.42;
			double cx = f.px(px);
			double cy = f.py(py);
			double r = sz * f.ppf;
			PathData tuft = PathData.builder().moveTo(cx - r * 0.65, cy - r * 0.35).lineTo(cx, cy + r * 0.35)
					.lineTo(cx + r * 0.08, cy - r * 0.65).moveTo(cx, cy + r * 0.35).lineTo(cx + r * 0.68, cy - r * 0.30)
					.build();
			out.add(new Stroke(tuft, tuftInk, 0.38, line));
			if (!arid && rand(h, 4) < 0.22) {
				int flower = rand(h, 5) < 0.65 ? 0xf2e8be : 0xe4bcc0;
				out.add(new Fill(PathData.circle(cx + r * 0.45, cy - r * 0.18, Math.max(1.1, f.ppf * 0.11)), flower,
						0.78));
			}
		}
	}

	private static void drawMoorHeathTexture(
		List<Primitive> out, Frame f, double minX, double minY, double maxX, double maxY, List<double[]> poly,
		List<List<double[]>> holes, boolean simpleRect, int baseRgb, long seed) {
		drawGrassTexture(out, f, minX, minY, maxX, maxY, poly, holes, simpleRect, baseRgb, true, seed);
		double area = (maxX - minX) * (maxY - minY);
		int patches = Math.min(28, Math.max(8, (int) Math.round(area / 220.0)));
		for (int i = 0; i < patches; i++) {
			long h = CartoMath.hashLongs(seed, i, 853L);
			double px = minX + 2.0 + rand(h, 1) * Math.max(1.0, maxX - minX - 4.0);
			double py = minY + 2.0 + rand(h, 2) * Math.max(1.0, maxY - minY - 4.0);
			double r = 2.0 + rand(h, 3) * 3.5;
			if (!simpleRect && !rectInsideWithHoles(poly, holes, px - r, py - r, px + r, py + r)) {
				continue;
			}
			TacticalProps.Xf pxf = new TacticalProps.Xf(f.px(px), f.py(py), f.ppf, 0);
			out.add(new Fill(pxf.scallopedCrown(0, 0, r, 7, h), (i % 2 == 0) ? 0x7c5a76 : 0x5c4f42, 0.20));
		}
	}

	private static void drawForestUnderstory(
		List<Primitive> out, Frame f, double minX, double minY, double maxX, double maxY, List<double[]> poly,
		List<List<double[]>> holes, int baseRgb, boolean jungle, long seed) {
		int deepMoss = TacticalProps.adjustRgb(baseRgb, 0.72);
		int sunlitMoss = TacticalProps.adjustRgb(baseRgb, 1.18);
		int fernInk = TacticalProps.adjustRgb(baseRgb, 0.50);
		double line = Math.max(0.65, f.ppf * 0.048);

		out.add(new Stroke(buildPolyPath(f, poly, holes), deepMoss, 0.45, Math.max(2.0, f.ppf * 0.42)));

		int pools = 22;
		for (int i = 0; i < pools; i++) {
			long h = CartoMath.hashLongs(seed, i, 907L);
			double px = minX + rand(h, 1) * (maxX - minX);
			double py = minY + rand(h, 2) * (maxY - minY);
			double r = 3.0 + rand(h, 3) * 5.2;
			if (!insideWithHoles(poly, holes, px, py)) {
				continue;
			}
			TacticalProps.Xf pxf = new TacticalProps.Xf(f.px(px), f.py(py), f.ppf, 0);
			out.add(new Fill(pxf.scallopedCrown(0, 0, r, 7, h), (i % 3 == 0) ? sunlitMoss : deepMoss, 0.26));
		}

		int brush = 16;
		for (int i = 0; i < brush; i++) {
			long h = CartoMath.hashLongs(seed, i, 929L);
			double px = minX + 2.0 + rand(h, 1) * Math.max(1.0, maxX - minX - 4.0);
			double py = minY + 2.0 + rand(h, 2) * Math.max(1.0, maxY - minY - 4.0);
			if (!insideWithHoles(poly, holes, px, py)) {
				continue;
			}
			double r = 1.4 + rand(h, 3) * 2.0;
			TacticalProps.Xf bxf = new TacticalProps.Xf(f.px(px), f.py(py), f.ppf, 0);
			out.add(new Fill(bxf.scallopedCrown(0, 0, r, 7, h), deepMoss, 0.24));
			out.add(new Stroke(bxf.arc(0, 0, r * 0.85, -135, -20), fernInk, 0.28, line * 0.8));
		}

		int ferns = jungle ? 54 : 42;
		for (int i = 0; i < ferns; i++) {
			long h = CartoMath.hashLongs(seed, i, 941L);
			double px = minX + 1.5 + rand(h, 1) * Math.max(1.0, maxX - minX - 3.0);
			double py = minY + 1.5 + rand(h, 2) * Math.max(1.0, maxY - minY - 3.0);
			if (!insideWithHoles(poly, holes, px, py)) {
				continue;
			}
			double r = (jungle ? 1.05 : 0.85) + rand(h, 3) * 0.65;
			TacticalProps.Xf fxf = new TacticalProps.Xf(f.px(px), f.py(py), f.ppf, rand(h, 4) * 360.0);
			if (!jungle && rand(h, 5) < 0.24) {
				out.add(new Stroke(fxf.line(-r * 0.8, 0, r * 0.8, r * 0.12), 0x4f3d28, 0.45, line * 1.1));
				out.add(new Stroke(fxf.line(r * 0.15, r * 0.03, r * 0.55, r * 0.45), 0x4f3d28, 0.40, line * 0.8));
			} else {
				int fronds = jungle ? 5 : 3;
				for (int k = 0; k < fronds; k++) {
					double rad = CartoMath.degToRad((360.0 * k) / fronds + (rand(h, 6 + k) - 0.5) * 28.0);
					double ex = StrictMath.cos(rad) * r;
					double ey = StrictMath.sin(rad) * r;
					double nx = -StrictMath.sin(rad) * r * 0.22;
					double ny = StrictMath.cos(rad) * r * 0.22;
					double[] p0 = fxf.pt(0, 0);
					double[] pm = fxf.pt(ex * 0.55 + nx, ey * 0.55 + ny);
					double[] pe = fxf.pt(ex, ey);
					out.add(new Stroke(
							PathData.builder().moveTo(p0[0], p0[1]).quadTo(pm[0], pm[1], pe[0], pe[1]).build(), fernInk,
							0.44, line * 0.9));
				}
				if (jungle && rand(h, 12) < 0.28) {
					out.add(new Fill(fxf.circle(0, 0, 0.16), (i % 2 == 0) ? 0xe86b42 : 0xf2cf4a, 0.78));
				}
			}
		}
	}

	private static void drawMarshTexture(
		List<Primitive> out, Frame f, double minX, double minY, double maxX, double maxY, List<double[]> poly,
		List<List<double[]>> holes, int baseRgb, long seed) {
		double area = (maxX - minX) * (maxY - minY);
		double line = Math.max(0.65, f.ppf * 0.045);
		int pools = Math.min(24, Math.max(6, (int) Math.round(area / 260.0)));
		for (int i = 0; i < pools; i++) {
			long h = CartoMath.hashLongs(seed, i, 967L);
			double px = minX + 2.5 + rand(h, 1) * Math.max(1.0, maxX - minX - 5.0);
			double py = minY + 2.5 + rand(h, 2) * Math.max(1.0, maxY - minY - 5.0);
			if (!insideWithHoles(poly, holes, px, py)) {
				continue;
			}
			double r = 2.4 + rand(h, 3) * 4.2;
			TacticalProps.Xf pxf = new TacticalProps.Xf(f.px(px), f.py(py), f.ppf, 0);
			out.add(new Fill(pxf.scallopedCrown(0, 0, r, 7, h), 0x4b6e78, 0.42));
			out.add(new Stroke(pxf.arc(-r * 0.18, r * 0.16, r * 0.42, 115, 180), 0xb8dce6, 0.45, line));
		}
		int reeds = Math.min(64, Math.max(16, (int) Math.round(area / 95.0)));
		int ink = TacticalProps.adjustRgb(baseRgb, 0.48);
		for (int i = 0; i < reeds; i++) {
			long h = CartoMath.hashLongs(seed, i, 977L);
			double px = minX + 1.5 + rand(h, 1) * Math.max(1.0, maxX - minX - 3.0);
			double py = minY + 1.5 + rand(h, 2) * Math.max(1.0, maxY - minY - 3.0);
			if (!insideWithHoles(poly, holes, px, py)) {
				continue;
			}
			double cx = f.px(px), cy = f.py(py), r = (0.65 + rand(h, 3) * 0.45) * f.ppf;
			out.add(new Stroke(
					PathData.builder().moveTo(cx - r * 0.4, cy + r * 0.3).lineTo(cx - r * 0.55, cy - r * 0.5)
							.moveTo(cx, cy + r * 0.35).lineTo(cx + r * 0.05, cy - r * 0.65)
							.moveTo(cx + r * 0.4, cy + r * 0.3).lineTo(cx + r * 0.55, cy - r * 0.45).build(),
					ink, 0.52, line));
		}
	}

	private static void drawDesertDunes(
		List<Primitive> out, Frame f, double minX, double minY, double maxX, double maxY, List<double[]> poly,
		List<List<double[]>> holes, boolean simpleRect, int baseRgb, long seed) {
		int duneShade = TacticalProps.adjustRgb(baseRgb, 0.84);
		int duneSun = TacticalProps.adjustRgb(baseRgb, 1.12);
		int ripple = TacticalProps.adjustRgb(baseRgb, 0.72);
		double line = Math.max(0.65, f.ppf * 0.045);
		double area = (maxX - minX) * (maxY - minY);

		// Soft broad wind-sculpted sand-dune bands (low opacity so dunes breathe naturally)
		int dunes = Math.min(18, Math.max(6, (int) Math.round(area / 360.0)));
		for (int i = 0; i < dunes; i++) {
			long h = CartoMath.hashLongs(seed, i, 1009L);
			double px = minX + rand(h, 1) * (maxX - minX);
			double py = minY + rand(h, 2) * (maxY - minY);
			double rx = 8.0 + rand(h, 3) * 11.0;
			double ry = 2.8 + rand(h, 4) * 3.8;
			if (!simpleRect && !insideWithHoles(poly, holes, px, py)) {
				continue;
			}
			TacticalProps.Xf dxf = new TacticalProps.Xf(f.px(px), f.py(py), f.ppf, -14.0 + rand(h, 5) * 14.0);
			out.add(new Fill(dxf.ellipse(0, 0, rx, ry), (i % 2 == 0) ? duneSun : duneShade, 0.14));
			out.add(new Fill(dxf.ellipse(0, ry * 0.15, rx * 0.72, ry * 0.55), (i % 2 == 0) ? duneSun : duneShade,
					0.10));
			// Twin parallel S-curved wind-rippled sand crest strokes
			for (int k = 0; k < 2; k++) {
				double yOff = (k - 0.5) * 1.15;
				double[] p0 = dxf.pt(-rx * 0.78, yOff);
				double[] c1 = dxf.pt(-rx * 0.25, yOff + ry * 0.34);
				double[] mid = dxf.pt(0, yOff);
				double[] c2 = dxf.pt(rx * 0.25, yOff - ry * 0.26);
				double[] p1 = dxf.pt(rx * 0.78, yOff + 0.12);
				out.add(new Stroke(
						PathData.builder().moveTo(p0[0], p0[1]).quadTo(c1[0], c1[1], mid[0], mid[1])
								.quadTo(c2[0], c2[1], p1[0], p1[1]).build(),
						ripple, k == 0 ? 0.36 : 0.24, line * (k == 0 ? 1.05 : 0.75)));
			}
		}
		int pebbles = Math.min(48, Math.max(12, (int) Math.round(area / 140.0)));
		for (int i = 0; i < pebbles; i++) {
			long h = CartoMath.hashLongs(seed, i, 1019L);
			double px = minX + 1.2 + rand(h, 1) * Math.max(1.0, maxX - minX - 2.4);
			double py = minY + 1.2 + rand(h, 2) * Math.max(1.0, maxY - minY - 2.4);
			if (!simpleRect && !insideWithHoles(poly, holes, px, py)) {
				continue;
			}
			out.add(new Fill(f.worldCircle(px, py, 0.14 + rand(h, 3) * 0.16), 0x9b7e52, 0.45));
		}
	}

	private static void drawBadlandsStrata(
		List<Primitive> out, Frame f, double minX, double minY, double maxX, double maxY, List<double[]> poly,
		List<List<double[]>> holes, boolean simpleRect, int baseRgb, long seed) {
		int strataDark = TacticalProps.adjustRgb(baseRgb, 0.74);
		int strataOchre = TacticalProps.mixRgb(baseRgb, 0xd9a86c, 0.45);
		double line = Math.max(0.7, f.ppf * 0.048);
		double area = (maxX - minX) * (maxY - minY);
		int patches = Math.min(20, Math.max(6, (int) Math.round(area / 300.0)));
		for (int i = 0; i < patches; i++) {
			long h = CartoMath.hashLongs(seed, i, 1031L);
			double px = minX + rand(h, 1) * (maxX - minX);
			double py = minY + rand(h, 2) * (maxY - minY);
			if (!simpleRect && !insideWithHoles(poly, holes, px, py)) {
				continue;
			}
			double r = 4.0 + rand(h, 3) * 7.5;
			TacticalProps.Xf pxf = new TacticalProps.Xf(f.px(px), f.py(py), f.ppf, 0);
			out.add(new Fill(pxf.irregularPoly(0, 0, r, 7, h), (i % 2 == 0) ? strataDark : strataOchre, 0.25));
		}
		// Sun-baked alkali fissure cracks
		int cracks = Math.min(28, Math.max(8, (int) Math.round(area / 220.0)));
		for (int i = 0; i < cracks; i++) {
			long h = CartoMath.hashLongs(seed, i, 1039L);
			double px = minX + 2.0 + rand(h, 1) * Math.max(1.0, maxX - minX - 4.0);
			double py = minY + 2.0 + rand(h, 2) * Math.max(1.0, maxY - minY - 4.0);
			if (!simpleRect && !insideWithHoles(poly, holes, px, py)) {
				continue;
			}
			double ang = rand(h, 3) * Math.PI;
			double len = 1.6 + rand(h, 4) * 2.8;
			out.add(new Stroke(f.worldLine(px, py, px + StrictMath.cos(ang) * len, py + StrictMath.sin(ang) * len),
					0x6b3f28, 0.36, line));
		}
	}

	private static void drawAshlandTexture(
		List<Primitive> out, Frame f, double minX, double minY, double maxX, double maxY, List<double[]> poly,
		List<List<double[]>> holes, boolean simpleRect, int baseRgb, long seed) {
		double area = (maxX - minX) * (maxY - minY);
		double line = Math.max(0.7, f.ppf * 0.048);
		int drifts = Math.min(24, Math.max(8, (int) Math.round(area / 260.0)));
		for (int i = 0; i < drifts; i++) {
			long h = CartoMath.hashLongs(seed, i, 1061L);
			double px = minX + rand(h, 1) * (maxX - minX);
			double py = minY + rand(h, 2) * (maxY - minY);
			if (!simpleRect && !insideWithHoles(poly, holes, px, py)) {
				continue;
			}
			double r = 4.0 + rand(h, 3) * 7.5;
			TacticalProps.Xf pxf = new TacticalProps.Xf(f.px(px), f.py(py), f.ppf, 0);
			out.add(new Fill(pxf.scallopedCrown(0, 0, r, 7, h), (i % 2 == 0) ? 0x3b3837 : 0x76706b, 0.28));
		}
		// Jagged volcanic basalt cracks & rare smoldering ember fissures
		int cracks = Math.min(26, Math.max(8, (int) Math.round(area / 240.0)));
		for (int i = 0; i < cracks; i++) {
			long h = CartoMath.hashLongs(seed, i, 1069L);
			double px = minX + 2.0 + rand(h, 1) * Math.max(1.0, maxX - minX - 4.0);
			double py = minY + 2.0 + rand(h, 2) * Math.max(1.0, maxY - minY - 4.0);
			if (!simpleRect && !insideWithHoles(poly, holes, px, py)) {
				continue;
			}
			double ang = rand(h, 3) * Math.PI;
			double len = 2.0 + rand(h, 4) * 3.2;
			double c = StrictMath.cos(ang), s = StrictMath.sin(ang);
			double nx = -s, ny = c;
			double m1x = px + c * len * 0.35 + nx * (rand(h, 6) - 0.5) * 0.85;
			double m1y = py + s * len * 0.35 + ny * (rand(h, 6) - 0.5) * 0.85;
			double m2x = px + c * len * 0.70 + nx * (rand(h, 7) - 0.5) * 0.85;
			double m2y = py + s * len * 0.70 + ny * (rand(h, 7) - 0.5) * 0.85;
			double ex = px + c * len, ey = py + s * len;
			PathData jag = PathData.builder().moveTo(f.px(px), f.py(py)).lineTo(f.px(m1x), f.py(m1y))
					.lineTo(f.px(m2x), f.py(m2y)).lineTo(f.px(ex), f.py(ey)).build();
			out.add(new Stroke(jag, 0x221f1e, 0.52, line * 1.1));
			if (rand(h, 5) < 0.24) {
				PathData ember = PathData.builder().moveTo(f.px(m1x), f.py(m1y)).lineTo(f.px(m2x), f.py(m2y)).build();
				out.add(new Stroke(ember, 0xd4521e, 0.62, line * 0.7));
			}
		}
	}

	private static void drawTundraTexture(
		List<Primitive> out, Frame f, double minX, double minY, double maxX, double maxY, List<double[]> poly,
		List<List<double[]>> holes, boolean simpleRect, int baseRgb, long seed) {
		double area = (maxX - minX) * (maxY - minY);
		double line = Math.max(0.65, f.ppf * 0.045);
		int drifts = Math.min(26, Math.max(8, (int) Math.round(area / 240.0)));
		for (int i = 0; i < drifts; i++) {
			long h = CartoMath.hashLongs(seed, i, 1091L);
			double px = minX + rand(h, 1) * (maxX - minX);
			double py = minY + rand(h, 2) * (maxY - minY);
			if (!simpleRect && !insideWithHoles(poly, holes, px, py)) {
				continue;
			}
			double r = 3.8 + rand(h, 3) * 6.8;
			TacticalProps.Xf pxf = new TacticalProps.Xf(f.px(px), f.py(py), f.ppf, 0);
			if (i % 3 == 0) {
				// Soft two-step feathered snowdrift
				out.add(new Fill(pxf.scallopedCrown(0, 0, r, 7, h), 0xe4ecf0, 0.16));
				out.add(new Fill(pxf.scallopedCrown(-r * 0.08, r * 0.08, r * 0.62, 6, h ^ 0x19L), 0xf0f6f8, 0.18));
			} else {
				int col = (i % 3 == 1) ? 0x808c7a : 0x767c72;
				out.add(new Fill(pxf.scallopedCrown(0, 0, r, 7, h), col, 0.19));
			}
		}
		int tufts = Math.min(48, Math.max(12, (int) Math.round(area / 130.0)));
		for (int i = 0; i < tufts; i++) {
			long h = CartoMath.hashLongs(seed, i, 1097L);
			double px = minX + 1.5 + rand(h, 1) * Math.max(1.0, maxX - minX - 3.0);
			double py = minY + 1.5 + rand(h, 2) * Math.max(1.0, maxY - minY - 3.0);
			if (!simpleRect && !insideWithHoles(poly, holes, px, py)) {
				continue;
			}
			double cx = f.px(px), cy = f.py(py), r = (0.45 + rand(h, 3) * 0.35) * f.ppf;
			out.add(new Stroke(PathData.builder().moveTo(cx - r * 0.6, cy - r * 0.25).lineTo(cx, cy + r * 0.3)
					.lineTo(cx + r * 0.55, cy - r * 0.3).build(), 0x5d6658, 0.44, line));
		}
	}

	private static void drawSnowIceTexture(
		List<Primitive> out, Frame f, double minX, double minY, double maxX, double maxY, List<double[]> poly,
		List<List<double[]>> holes, boolean simpleRect, int baseRgb, boolean snow, long seed) {
		double area = (maxX - minX) * (maxY - minY);
		double line = Math.max(0.65, f.ppf * 0.045);
		int drifts = Math.min(22, Math.max(6, (int) Math.round(area / 280.0)));
		for (int i = 0; i < drifts; i++) {
			long h = CartoMath.hashLongs(seed, i, 1117L);
			double px = minX + rand(h, 1) * (maxX - minX);
			double py = minY + rand(h, 2) * (maxY - minY);
			if (!simpleRect && !insideWithHoles(poly, holes, px, py)) {
				continue;
			}
			double rx = 5.5 + rand(h, 3) * 8.0;
			double ry = 2.4 + rand(h, 4) * 3.8;
			TacticalProps.Xf dxf = new TacticalProps.Xf(f.px(px), f.py(py), f.ppf, -12.0 + rand(h, 5) * 24.0);
			int col = snow ? ((i % 2 == 0) ? 0xcad9e4 : 0xf6fafc) : ((i % 2 == 0) ? 0x9ac0d2 : 0xe4f3f8);
			out.add(new Fill(dxf.ellipse(0, 0, rx, ry), col, 0.34));
		}
		if (!snow) {
			// Glacial ice fracture seams
			int fractures = Math.min(24, Math.max(8, (int) Math.round(area / 240.0)));
			for (int i = 0; i < fractures; i++) {
				long h = CartoMath.hashLongs(seed, i, 1129L);
				double px = minX + 2.0 + rand(h, 1) * Math.max(1.0, maxX - minX - 4.0);
				double py = minY + 2.0 + rand(h, 2) * Math.max(1.0, maxY - minY - 4.0);
				if (!simpleRect && !insideWithHoles(poly, holes, px, py)) {
					continue;
				}
				double ang = rand(h, 3) * Math.PI;
				double len = 2.0 + rand(h, 4) * 4.0;
				out.add(new Stroke(f.worldLine(px, py, px + StrictMath.cos(ang) * len, py + StrictMath.sin(ang) * len),
						0x79a4b8, 0.42, line));
				out.add(new Stroke(f.worldLine(px + 0.1, py + 0.1, px + 0.1 + StrictMath.cos(ang) * len,
						py + 0.1 + StrictMath.sin(ang) * len), 0xf4fbff, 0.48, line * 0.65));
			}
		}
	}

	private static void drawWaterRipples(
		List<Primitive> out, Frame f, double minX, double minY, double maxX, double maxY, List<double[]> poly,
		List<List<double[]>> holes, long seed) {
		double line = Math.max(0.6, f.ppf * 0.045);
		// Soft damp sandy/reedy shoreline contour around water body
		PathData shore = buildPolyPath(f, poly, holes);
		out.add(new Stroke(shore, 0x7a8a68, 0.36, Math.max(2.6, f.ppf * 0.45)));
		out.add(new Stroke(shore, 0x3b677c, 0.48, Math.max(1.2, f.ppf * 0.14)));
		for (int i = 0; i < 20; i++) {
			long h = CartoMath.hashLongs(seed, i, 613L);
			double px = minX + 1.5 + rand(h, 1) * Math.max(1.0, maxX - minX - 3.0);
			double py = minY + 1.5 + rand(h, 2) * Math.max(1.0, maxY - minY - 3.0);
			if (!insideWithHoles(poly, holes, px, py)) {
				continue;
			}
			double len = 1.6 + rand(h, 3) * 2.2;
			double cx = f.px(px);
			double cy = f.py(py);
			double half = len * 0.5 * f.ppf;
			out.add(new Stroke(
					PathData.builder().moveTo(cx - half, cy).quadTo(cx, cy - f.ppf * 0.25, cx + half, cy).build(),
					0xd4eef7, 0.35, line));
		}
	}

	private static void drawEarthPebbles(
		List<Primitive> out, Frame f, double minX, double minY, double maxX, double maxY, List<double[]> poly,
		List<List<double[]>> holes, int baseRgb, long seed) {
		int dark = TacticalProps.adjustRgb(baseRgb, 0.65);
		for (int i = 0; i < 40; i++) {
			long h = CartoMath.hashLongs(seed, i, 677L);
			double px = minX + rand(h, 1) * (maxX - minX);
			double py = minY + rand(h, 2) * (maxY - minY);
			if (!insideWithHoles(poly, holes, px, py)) {
				continue;
			}
			out.add(new Fill(f.worldCircle(px, py, 0.14 + rand(h, 3) * 0.18), dark, 0.35));
		}
	}

	// =========================================================================
	// Organic Roads & Rivers (with Contiguous Fragment Stitching)
	// =========================================================================

	/**
	 * Merges contiguous road/river fragments sharing identical {@code kind} and {@code widthFt}
	 * into single continuous polylines and simplifies strictly collinear interior points so
	 * cell-clipped road fragments render bit-for-bit identically to an unclipped road.
	 */
	private static List<WaySegment> mergeContiguousWays(List<WaySegment> segments) {
		if (segments.size() <= 1) {
			List<WaySegment> single = new ArrayList<>(segments.size());
			for (WaySegment w : segments) {
				single.add(new WaySegment(w.kind(), w.widthFt(), simplifyCollinear(w.pts())));
			}
			return single;
		}
		List<WaySegment> work = new ArrayList<>();
		for (WaySegment s : segments) {
			work.add(new WaySegment(s.kind(), s.widthFt(), new ArrayList<>(s.pts())));
		}
		boolean merged = true;
		while (merged) {
			merged = false;
			outer: for (int i = 0; i < work.size(); i++) {
				WaySegment a = work.get(i);
				for (int j = i + 1; j < work.size(); j++) {
					WaySegment b = work.get(j);
					if (!a.kind().equals(b.kind()) || Math.abs(a.widthFt() - b.widthFt()) > 1e-4) {
						continue;
					}
					List<double[]> joined = tryJoin(a.pts(), b.pts());
					if (joined != null) {
						work.set(i, new WaySegment(a.kind(), a.widthFt(), joined));
						work.remove(j);
						merged = true;
						break outer;
					}
				}
			}
		}
		List<WaySegment> out = new ArrayList<>(work.size());
		for (WaySegment w : work) {
			out.add(new WaySegment(w.kind(), w.widthFt(), simplifyCollinear(w.pts())));
		}
		return out;
	}

	private static List<double[]> tryJoin(List<double[]> a, List<double[]> b) {
		double[] a0 = a.get(0), a1 = a.get(a.size() - 1);
		double[] b0 = b.get(0), b1 = b.get(b.size() - 1);
		if (samePoint(a1, b0)) {
			List<double[]> res = new ArrayList<>(a.size() + b.size() - 1);
			res.addAll(a);
			for (int k = 1; k < b.size(); k++) {
				res.add(b.get(k));
			}
			return res;
		}
		if (samePoint(b1, a0)) {
			List<double[]> res = new ArrayList<>(a.size() + b.size() - 1);
			res.addAll(b);
			for (int k = 1; k < a.size(); k++) {
				res.add(a.get(k));
			}
			return res;
		}
		if (samePoint(a1, b1)) {
			List<double[]> res = new ArrayList<>(a.size() + b.size() - 1);
			res.addAll(a);
			for (int k = b.size() - 2; k >= 0; k--) {
				res.add(b.get(k));
			}
			return res;
		}
		if (samePoint(a0, b0)) {
			List<double[]> res = new ArrayList<>(a.size() + b.size() - 1);
			for (int k = b.size() - 1; k >= 1; k--) {
				res.add(b.get(k));
			}
			res.addAll(a);
			return res;
		}
		return null;
	}

	private static boolean samePoint(double[] p, double[] q) {
		return Math.abs(p[0] - q[0]) < 1e-4 && Math.abs(p[1] - q[1]) < 1e-4;
	}

	private static List<double[]> simplifyCollinear(List<double[]> pts) {
		if (pts.size() <= 2) {
			return pts;
		}
		List<double[]> out = new ArrayList<>(pts.size());
		out.add(pts.get(0));
		for (int i = 1; i < pts.size() - 1; i++) {
			double[] prev = out.get(out.size() - 1);
			double[] cur = pts.get(i);
			double[] next = pts.get(i + 1);
			double dx1 = cur[0] - prev[0], dy1 = cur[1] - prev[1];
			double dx2 = next[0] - cur[0], dy2 = next[1] - cur[1];
			double cross = Math.abs(dx1 * dy2 - dy1 * dx2);
			double dot = dx1 * dx2 + dy1 * dy2;
			if (cross > 1e-5 || dot < 0) {
				out.add(cur);
			}
		}
		out.add(pts.get(pts.size() - 1));
		return out;
	}

	private static long wayGeometrySeed(String kind, double widthFt, List<double[]> pts) {
		double[] a = pts.get(0);
		double[] b = pts.get(pts.size() - 1);
		return CartoMath.hashString(kind + ":" + Math.round(widthFt * 100) + ":" + Math.round(a[0] * 100) + ","
				+ Math.round(a[1] * 100) + "->" + Math.round(b[0] * 100) + "," + Math.round(b[1] * 100));
	}

	private static void drawOrganicRoad(
		List<Primitive> out, Frame f, List<double[]> rawPts, double widthFt, String groundBiome, long seed) {
		List<double[]> smooth = smoothPolyline(rawPts, 3);
		if (f.contrast) {
			PathData center = toCanvasPath(f, smooth, false);
			out.add(new Stroke(center, 0xc8c0b0, 1.0, widthFt * f.ppf));
			out.add(new Stroke(center, INK, 0.85, Math.max(1.0, f.ppf * 0.08)));
			return;
		}
		boolean desert = "DESERT".equals(groundBiome) || "SAND".equals(groundBiome) || "BADLANDS".equals(groundBiome);
		boolean snowy = "TUNDRA".equals(groundBiome) || "SNOW".equals(groundBiome) || "GLACIER".equals(groundBiome)
				|| "ICE".equals(groundBiome);
		boolean ash = "ASHLAND".equals(groundBiome);
		boolean grassy = !desert && !snowy && !ash;

		int verge = ash ? 0x45413e : snowy ? 0x9aa4a2 : desert ? 0xb59564 : (f.parchment ? 0x9b8967 : 0x7a7c4d);
		int bed = ash ? 0x6f6761 : snowy ? 0x9c8e7c : desert ? 0xc29e6c : (f.parchment ? 0xc0a376 : 0xb18e60);
		int crown = TacticalProps.adjustRgb(bed, 1.13);
		int rut = TacticalProps.adjustRgb(bed, 0.70);
		int rutDust = TacticalProps.adjustRgb(bed, 0.84);
		int centerGrass = 0x84985a;
		int tuftInk = 0x566939;

		double totalLen = polylineLength(smooth);
		List<double[]> stations = sampleRoadStations(smooth, totalLen, 2.4);

		out.add(new Fill(buildOrganicRibbon(f, stations, widthFt * 0.62, widthFt * 0.13, seed ^ 0x11L), verge, 0.34));
		out.add(new Fill(buildOrganicRibbon(f, stations, widthFt * 0.49, widthFt * 0.09, seed ^ 0x27L), bed, 0.96));
		out.add(new Fill(buildOrganicRibbon(f, stations, widthFt * 0.31, widthFt * 0.07, seed ^ 0x43L), crown, 0.46));

		double rutOff = widthFt * 0.23;
		PathData leftRut = buildWavyTrack(f, stations, rutOff, 0.26, seed ^ 0x61L);
		PathData rightRut = buildWavyTrack(f, stations, -rutOff, 0.26, seed ^ 0x89L);
		out.add(new Stroke(leftRut, rutDust, 0.38, Math.max(1.8, widthFt * 0.14 * f.ppf)));
		out.add(new Stroke(rightRut, rutDust, 0.38, Math.max(1.8, widthFt * 0.14 * f.ppf)));
		out.add(new Stroke(leftRut, rut, 0.46, Math.max(1.1, widthFt * 0.072 * f.ppf)));
		out.add(new Stroke(rightRut, rut, 0.46, Math.max(1.1, widthFt * 0.072 * f.ppf)));

		if (grassy) {
			int medianTufts = Math.min(18, Math.max(6, (int) Math.round(totalLen / 6.0)));
			for (int i = 0; i < medianTufts; i++) {
				long h = CartoMath.hashLongs(seed, i, 443L);
				double s = (i + 0.15 + 0.7 * rand(h, 1)) * (totalLen / medianTufts);
				double[] pn = samplePolylineWithNormal(smooth, s);
				double off = (rand(h, 2) - 0.5) * widthFt * 0.14;
				double px = pn[0] + pn[2] * off;
				double py = pn[1] + pn[3] * off;
				double r = 0.65 + rand(h, 3) * 0.75;
				TacticalProps.Xf mxf = new TacticalProps.Xf(f.px(px), f.py(py), f.ppf, 0);
				out.add(new Fill(mxf.scallopedCrown(0, 0, r, 6, h), centerGrass, 0.30));
				if (rand(h, 4) < 0.45) {
					double cx = f.px(px), cy = f.py(py), tr = 0.42 * f.ppf;
					out.add(new Stroke(
							PathData.builder().moveTo(cx - tr * 0.55, cy - tr * 0.3).lineTo(cx, cy + tr * 0.25)
									.lineTo(cx + tr * 0.55, cy - tr * 0.25).build(),
							tuftInk, 0.38, Math.max(0.6, f.ppf * 0.042)));
				}
			}
		}

		int pebbles = Math.min(76, Math.max(20, (int) Math.round(totalLen * 0.7)));
		for (int i = 0; i < pebbles; i++) {
			long h = CartoMath.hashLongs(seed, i, 521L);
			double s = rand(h, 1) * totalLen;
			double[] pn = samplePolylineWithNormal(smooth, s);
			double side = (rand(h, 2) < 0.5 ? 1.0 : -1.0);
			double dist = widthFt * (0.38 + 0.22 * rand(h, 3));
			double px = pn[0] + pn[2] * side * dist;
			double py = pn[1] + pn[3] * side * dist;
			if (grassy && rand(h, 4) < 0.28) {
				double cx = f.px(px), cy = f.py(py), tr = (0.45 + 0.3 * rand(h, 5)) * f.ppf;
				out.add(new Stroke(
						PathData.builder().moveTo(cx - tr * 0.6, cy - tr * 0.3).lineTo(cx, cy + tr * 0.3)
								.lineTo(cx + tr * 0.08, cy - tr * 0.55).moveTo(cx, cy + tr * 0.3)
								.lineTo(cx + tr * 0.62, cy - tr * 0.25).build(),
						tuftInk, 0.46, Math.max(0.6, f.ppf * 0.042)));
			} else {
				double pr = 0.18 + rand(h, 5) * 0.24;
				int col = ash ? 0x3b3837 : (rand(h, 6) < 0.58 ? 0x898070 : 0x6c5941);
				TacticalProps.Xf pxf = new TacticalProps.Xf(f.px(px), f.py(py), f.ppf, 0);
				out.add(new Fill(pxf.irregularPoly(0, 0, pr, 5, h), col, 0.58));
			}
		}
	}

	private static List<double[]> sampleRoadStations(List<double[]> smooth, double totalLen, double stepFt) {
		int n = Math.max(6, (int) Math.ceil(totalLen / stepFt));
		List<double[]> stations = new ArrayList<>(n + 3);
		double[] first = samplePolylineWithNormal(smooth, 0.0);
		double[] last = samplePolylineWithNormal(smooth, totalLen);
		double tx0 = first[3], ty0 = -first[2];
		stations.add(new double[] {first[0] - tx0 * 2.5, first[1] - ty0 * 2.5, first[2], first[3], -2.5});
		for (int i = 0; i <= n; i++) {
			double s = (totalLen * i) / n;
			double[] pn = samplePolylineWithNormal(smooth, s);
			stations.add(new double[] {pn[0], pn[1], pn[2], pn[3], s});
		}
		double tx1 = last[3], ty1 = -last[2];
		stations.add(new double[] {last[0] + tx1 * 2.5, last[1] + ty1 * 2.5, last[2], last[3], totalLen + 2.5});
		return stations;
	}

	private static PathData buildOrganicRibbon(
		Frame f, List<double[]> stations, double baseHalfW, double wobbleAmp, long seed) {
		int n = stations.size();
		double[][] left = new double[n][2];
		double[][] right = new double[n][2];
		double p1 = rand(seed, 1) * 6.283;
		double p2 = rand(seed, 2) * 6.283;
		double p3 = rand(seed, 3) * 6.283;
		double p4 = rand(seed, 4) * 6.283;
		for (int i = 0; i < n; i++) {
			double[] st = stations.get(i);
			double s = st[4];
			double wL = baseHalfW + wobbleAmp * (0.55 * StrictMath.sin(s * 0.21 + p1)
					+ 0.30 * StrictMath.sin(s * 0.57 + p2) + 0.15 * (rand(CartoMath.hashLongs(seed, i, 1), 1) - 0.5));
			double wR = baseHalfW + wobbleAmp * (0.55 * StrictMath.sin(s * 0.19 + p3)
					+ 0.30 * StrictMath.sin(s * 0.53 + p4) + 0.15 * (rand(CartoMath.hashLongs(seed, i, 2), 1) - 0.5));
			left[i][0] = f.px(st[0] + st[2] * wL);
			left[i][1] = f.py(st[1] + st[3] * wL);
			right[i][0] = f.px(st[0] - st[2] * wR);
			right[i][1] = f.py(st[1] - st[3] * wR);
		}
		PathData.Builder b = PathData.builder();
		b.moveTo(left[0][0], left[0][1]);
		for (int i = 1; i < n; i++) {
			b.lineTo(left[i][0], left[i][1]);
		}
		for (int i = n - 1; i >= 0; i--) {
			b.lineTo(right[i][0], right[i][1]);
		}
		return b.close().build();
	}

	private static PathData buildWavyTrack(Frame f, List<double[]> stations, double baseOff, double ampFt, long seed) {
		double ph1 = rand(seed, 1) * 6.283;
		double ph2 = rand(seed, 2) * 6.283;
		PathData.Builder b = PathData.builder();
		for (int i = 0; i < stations.size(); i++) {
			double[] st = stations.get(i);
			double s = st[4];
			double off = baseOff
					+ ampFt * (0.65 * StrictMath.sin(s * 0.18 + ph1) + 0.35 * StrictMath.sin(s * 0.49 + ph2));
			double px = f.px(st[0] + st[2] * off);
			double py = f.py(st[1] + st[3] * off);
			if (i == 0) {
				b.moveTo(px, py);
			} else {
				b.lineTo(px, py);
			}
		}
		return b.build();
	}

	private static void drawOrganicRiver(
		List<Primitive> out, Frame f, List<double[]> rawPts, double widthFt, long seed) {
		List<double[]> smooth = smoothPolyline(rawPts, 3);
		double totalLen = polylineLength(smooth);
		List<double[]> stations = sampleRoadStations(smooth, totalLen, 2.4);
		out.add(new Fill(buildOrganicRibbon(f, stations, widthFt * 0.62, widthFt * 0.11, seed ^ 0x15L), 0x8c8164,
				0.55));
		out.add(new Fill(buildOrganicRibbon(f, stations, widthFt * 0.50, widthFt * 0.08, seed ^ 0x31L), 0x4c8299,
				0.96));
		out.add(new Fill(buildOrganicRibbon(f, stations, widthFt * 0.30, widthFt * 0.06, seed ^ 0x55L), 0x6aa3ba,
				0.55));
		PathData center = toCanvasPath(f, smooth, false);
		out.add(new Stroke(center, 0xd8f0f7, 0.35, Math.max(0.8, f.ppf * 0.14),
				new double[] {f.ppf * 3.0, f.ppf * 2.5}));
	}

	// =========================================================================
	// Tactical Grid
	// =========================================================================

	private static void drawGrid(List<Primitive> out, Frame f, double spacingFt) {
		int col = f.contrast ? 0x666666 : 0x261f16;
		double alpha = f.contrast ? 0.55 : 0.19;
		double strokeW = f.contrast ? 0.9 : 0.65;
		double firstX = Math.ceil(f.bounds[0] / spacingFt) * spacingFt;
		double firstY = Math.ceil(f.bounds[1] / spacingFt) * spacingFt;
		double maxX = f.bounds[0] + f.bounds[2];
		double maxY = f.bounds[1] + f.bounds[3];

		PathData.Builder lines = PathData.builder();
		for (double x = firstX; x <= maxX + 1e-6; x += spacingFt) {
			double cx = f.px(x);
			lines.moveTo(cx, 0).lineTo(cx, f.canvasH);
		}
		for (double y = firstY; y <= maxY + 1e-6; y += spacingFt) {
			double cy = f.py(y);
			lines.moveTo(0, cy).lineTo(f.canvasW, cy);
		}
		out.add(new Stroke(lines.build(), col, alpha, strokeW));

		if (!f.contrast && spacingFt * f.ppf >= 24.0) {
			double tick = Math.min(3.2, spacingFt * f.ppf * 0.045);
			PathData.Builder ticks = PathData.builder();
			for (double x = firstX; x <= maxX + 1e-6; x += spacingFt) {
				double cx = f.px(x);
				for (double y = firstY; y <= maxY + 1e-6; y += spacingFt) {
					double cy = f.py(y);
					ticks.moveTo(cx - tick, cy).lineTo(cx + tick, cy);
					ticks.moveTo(cx, cy - tick).lineTo(cx, cy + tick);
				}
			}
			out.add(new Stroke(ticks.build(), col, 0.24, 0.85));
		}
	}

	// =========================================================================
	// Architectural Walls, Doors & Portals
	// =========================================================================

	private static void drawWallShadow(List<Primitive> out, Frame f, double[] rawA, double[] rawB, double widthFt) {
		double[] a = insetPoint(f, rawA);
		double[] b = insetPoint(f, rawB);
		double wPx = Math.max(4.5, Math.max(widthFt, 0.65) * f.ppf);
		PathData ao = f.worldLine(a[0], a[1], b[0], b[1]);
		out.add(new Stroke(ao, SHADOW, 0.08, wPx * 2.5));
		out.add(new Stroke(ao, SHADOW, 0.11, wPx * 1.6));
		double offX = f.ppf * 0.42;
		double offY = f.ppf * 0.48;
		PathData sh1 = PathData.builder().moveTo(f.px(a[0]) + offX, f.py(a[1]) + offY)
				.lineTo(f.px(b[0]) + offX, f.py(b[1]) + offY).build();
		out.add(new Stroke(sh1, SHADOW, 0.19, wPx * 1.15));
		PathData sh2 = PathData.builder().moveTo(f.px(a[0]) + offX * 1.65, f.py(a[1]) + offY * 1.65)
				.lineTo(f.px(b[0]) + offX * 1.65, f.py(b[1]) + offY * 1.65).build();
		out.add(new Stroke(sh2, SHADOW, 0.08, wPx * 1.55));
	}

	private static double[] insetPoint(Frame f, double[] p) {
		double pad = 0.32;
		double minX = f.bounds[0], minY = f.bounds[1];
		double maxX = minX + f.bounds[2], maxY = minY + f.bounds[3];
		double x = p[0], y = p[1];
		if (Math.abs(x - minX) < 0.05) {
			x = minX + pad;
		} else if (Math.abs(x - maxX) < 0.05) {
			x = maxX - pad;
		}
		if (Math.abs(y - minY) < 0.05) {
			y = minY + pad;
		} else if (Math.abs(y - maxY) < 0.05) {
			y = maxY - pad;
		}
		return new double[] {x, y};
	}

	private static void drawWalls(List<Primitive> out, Frame f, List<Map<String, Object>> walls, double line) {
		int casing = f.contrast ? 0x101010 : 0x221b14;
		int fill = f.contrast ? 0x444444 : f.parchment ? 0x736757 : 0x5d564d;
		int highlight = f.contrast ? 0x777777 : 0x898175;
		int joint = f.contrast ? 0x222222 : 0x3b352e;

		for (Map<String, Object> wall : walls) {
			double[] a = numbers(wall.get("from_ft"), 2);
			double[] b = numbers(wall.get("to_ft"), 2);
			if (a == null || b == null) {
				continue;
			}
			double[] ia = insetPoint(f, a), ib = insetPoint(f, b);
			double wPx = wallPixelWidth(f, number(wall.get("width_ft"), 0.72));
			out.add(new Stroke(f.worldLine(ia[0], ia[1], ib[0], ib[1]), casing, 1.0, wPx + line * 2.2));
		}
		for (Map<String, Object> wall : walls) {
			double[] a = numbers(wall.get("from_ft"), 2);
			double[] b = numbers(wall.get("to_ft"), 2);
			if (a == null || b == null) {
				continue;
			}
			double[] ia = insetPoint(f, a), ib = insetPoint(f, b);
			double wPx = wallPixelWidth(f, number(wall.get("width_ft"), 0.72));
			out.add(new Stroke(f.worldLine(ia[0], ia[1], ib[0], ib[1]), fill, 1.0, wPx));
		}
		if (!f.contrast) {
			for (Map<String, Object> wall : walls) {
				double[] a = numbers(wall.get("from_ft"), 2);
				double[] b = numbers(wall.get("to_ft"), 2);
				if (a == null || b == null) {
					continue;
				}
				double[] ia = insetPoint(f, a), ib = insetPoint(f, b);
				double wPx = wallPixelWidth(f, number(wall.get("width_ft"), 0.72));
				double x1 = f.px(ia[0]), y1 = f.py(ia[1]), x2 = f.px(ib[0]), y2 = f.py(ib[1]);
				double dx = x2 - x1, dy = y2 - y1;
				double lenPx = StrictMath.hypot(dx, dy);
				if (lenPx < 2.0) {
					continue;
				}
				double nx = -dy / lenPx, ny = dx / lenPx;
				if (nx + ny > 0) {
					nx = -nx;
					ny = -ny;
				}
				double off = wPx * 0.24;
				out.add(new Stroke(PathData.builder().moveTo(x1 + nx * off, y1 + ny * off)
						.lineTo(x2 + nx * off, y2 + ny * off).build(), highlight, 0.55, Math.max(0.9, wPx * 0.20)));

				double lenFt = StrictMath.hypot(ib[0] - ia[0], ib[1] - ia[1]);
				int blocks = Math.max(1, (int) Math.floor(lenFt / 2.2));
				double halfW = wPx * 0.46;
				for (int i = 1; i < blocks; i++) {
					double t = (double) i / blocks;
					double mx = x1 + dx * t;
					double my = y1 + dy * t;
					out.add(new Stroke(
							PathData.builder().moveTo(mx - nx * halfW, my - ny * halfW)
									.lineTo(mx + nx * halfW, my + ny * halfW).build(),
							joint, 0.72, Math.max(0.7, line * 0.7)));
				}
			}
		}
	}

	private static double wallPixelWidth(Frame f, double widthFt) {
		return Math.max(5.5, Math.max(widthFt, 0.70) * f.ppf);
	}

	private static void drawDoor(
		List<Primitive> out, Frame f, Map<String, Object> door, List<Map<String, Object>> levelRooms,
		List<Map<String, Object>> levelWalls, double line) {
		double[] rawA = numbers(door.get("from_ft"), 2);
		double[] rawB = numbers(door.get("to_ft"), 2);
		if (rawA == null || rawB == null) {
			return;
		}
		double[] wa = insetPoint(f, rawA);
		double[] wb = insetPoint(f, rawB);
		double wdx = wb[0] - wa[0], wdy = wb[1] - wa[1];
		double wlen = StrictMath.hypot(wdx, wdy);
		if (wlen < 0.25) {
			return;
		}
		double wux = wdx / wlen, wuy = wdy / wlen;
		double wnx = -wuy, wny = wux;
		double wmx = (wa[0] + wb[0]) * 0.5, wmy = (wa[1] + wb[1]) * 0.5;
		double[] resolvedN = resolveDoorSwingNormal(door, wmx, wmy, wnx, wny, levelRooms, f);
		wnx = resolvedN[0];
		wny = resolvedN[1];

		String state = String.valueOf(door.getOrDefault("state", "CLOSED")).toUpperCase(Locale.ROOT);
		String kind = (String.valueOf(door.getOrDefault("kind", "DOOR")) + " "
				+ String.valueOf(door.getOrDefault("variant", ""))).toUpperCase(Locale.ROOT);
		boolean doubleLeaf = wlen >= 6.5 || kind.contains("GATE") || kind.contains("DOUBLE");
		double x1 = f.px(wa[0]), y1 = f.py(wa[1]), x2 = f.px(wb[0]), y2 = f.py(wb[1]);
		double dx = x2 - x1, dy = y2 - y1;
		double len = StrictMath.hypot(dx, dy);
		if (len < 2.0) {
			return;
		}
		double ux = dx / len, uy = dy / len;
		double nx = -uy, ny = ux;
		double sillW = Math.max(5.0, f.ppf * 0.62);

		out.add(new Stroke(PathData.builder().moveTo(x1, y1).lineTo(x2, y2).build(), f.contrast ? 0xcccccc : 0xa59a84,
				0.65, sillW));

		double leafThick = Math.max(3.6, f.ppf * 0.28);
		String finish = MapPropCatalog.resolveFinish(door);
		boolean ironGate = kind.contains("GATE") || "IRON".equals(finish) || "STEEL".equals(finish);
		int oak = f.contrast ? 0x666666 : (ironGate ? 0x3f444b : 0x86562e);
		int oakLight = TacticalProps.adjustRgb(oak, ironGate ? 1.35 : 1.24);
		if ("OPEN".equals(state)) {
			double swingRad = CartoMath.degToRad(82.0);
			if (doubleLeaf) {
				double leafFt = wlen * 0.46;
				drawOpenDoorLeaf(out, f, wa[0], wa[1], wux, wuy, wnx, wny, leafFt, swingRad, leafThick, oak, oakLight,
						line);
				drawOpenDoorLeaf(out, f, wb[0], wb[1], -wux, -wuy, wnx, wny, leafFt, swingRad, leafThick, oak, oakLight,
						line);
			} else {
				boolean hingeAtB = preferSecondJambAsHinge(wa, wb, wux, wuy, wnx, wny, levelWalls);
				double hx = hingeAtB ? wb[0] : wa[0];
				double hy = hingeAtB ? wb[1] : wa[1];
				double tux = hingeAtB ? -wux : wux;
				double tuy = hingeAtB ? -wuy : wuy;
				drawOpenDoorLeaf(out, f, hx, hy, tux, tuy, wnx, wny, wlen * 0.88, swingRad, leafThick, oak, oakLight,
						line);
			}
		} else if (!"DESTROYED".equals(state) && !"BREACHED".equals(state)) {
			double inset = Math.min(len * 0.06, 3.0);
			double sx = x1 + ux * inset, sy = y1 + uy * inset;
			double ex = x2 - ux * inset, ey = y2 - uy * inset;
			double[] dashes = "SECRET".equals(state) ? new double[] {line * 3.0, line * 2.5} : null;
			out.add(new Stroke(PathData.builder().moveTo(sx, sy).lineTo(ex, ey).build(), INK, 0.96,
					leafThick + line * 1.5, dashes));
			out.add(new Stroke(PathData.builder().moveTo(sx, sy).lineTo(ex, ey).build(), oak, 1.0, leafThick, dashes));
			if (doubleLeaf && dashes == null) {
				double mx = (sx + ex) * 0.5, my = (sy + ey) * 0.5;
				double seamHalf = leafThick * 0.62;
				out.add(new Stroke(
						PathData.builder().moveTo(mx - nx * seamHalf, my - ny * seamHalf)
								.lineTo(mx + nx * seamHalf, my + ny * seamHalf).build(),
						INK, 0.95, Math.max(1.1, line * 1.1)));
			}
			double[] strapPositions = doubleLeaf ? new double[] {0.16, 0.36, 0.64, 0.84} : new double[] {0.26, 0.74};
			for (double t : strapPositions) {
				double bx = sx + (ex - sx) * t;
				double by = sy + (ey - sy) * t;
				double bh = leafThick * 0.56;
				out.add(new Stroke(PathData.builder().moveTo(bx - nx * bh, by - ny * bh)
						.lineTo(bx + nx * bh, by + ny * bh).build(), 0x3b4046, 0.92, Math.max(1.2, line * 1.2)));
			}
			if ("LOCKED".equals(state)) {
				double mx = (sx + ex) * 0.5, my = (sy + ey) * 0.5;
				out.add(new Fill(PathData.circle(mx, my, Math.max(3.5, f.ppf * 0.22)), 0xd4a43f, 1.0));
				out.add(new Stroke(PathData.circle(mx, my, Math.max(3.5, f.ppf * 0.22)), INK, 0.95, line * 0.8));
			}
		}

		double jambR = Math.max(3.2, sillW * 0.56);
		int jambCol = f.contrast ? 0x222222 : 0x4b4238;
		out.add(new Fill(PathData.circle(x1, y1, jambR), jambCol, 1.0));
		out.add(new Stroke(PathData.circle(x1, y1, jambR), INK, 0.95, line * 0.9));
		out.add(new Fill(PathData.circle(x2, y2, jambR), jambCol, 1.0));
		out.add(new Stroke(PathData.circle(x2, y2, jambR), INK, 0.95, line * 0.9));
	}

	private static void drawOpenDoorLeaf(
		List<Primitive> out, Frame f, double hxFt, double hyFt, double tux, double tuy, double wnx, double wny,
		double leafFt, double swingRad, double leafThick, int oak, int oakLight, double line) {
		double hx = f.px(hxFt), hy = f.py(hyFt);
		double oxFt = hxFt + (tux * StrictMath.cos(swingRad) + wnx * StrictMath.sin(swingRad)) * leafFt;
		double oyFt = hyFt + (tuy * StrictMath.cos(swingRad) + wny * StrictMath.sin(swingRad)) * leafFt;
		double ox = f.px(oxFt), oy = f.py(oyFt);

		PathData.Builder arc = PathData.builder();
		int steps = 12;
		for (int s = 0; s <= steps; s++) {
			double rad = swingRad * s / steps;
			double ax = f.px(hxFt + (tux * StrictMath.cos(rad) + wnx * StrictMath.sin(rad)) * leafFt);
			double ay = f.py(hyFt + (tuy * StrictMath.cos(rad) + wny * StrictMath.sin(rad)) * leafFt);
			if (s == 0) {
				arc.moveTo(ax, ay);
			} else {
				arc.lineTo(ax, ay);
			}
		}
		out.add(new Stroke(arc.build(), INK, 0.44, Math.max(0.75, line * 0.72), new double[] {line * 2.8, line * 2.4}));
		if (!f.contrast) {
			out.add(new Stroke(PathData.builder().moveTo(hx + 2.0, hy + 2.4).lineTo(ox + 2.0, oy + 2.4).build(), SHADOW,
					0.24, leafThick + 1.4));
		}
		out.add(new Stroke(PathData.builder().moveTo(hx, hy).lineTo(ox, oy).build(), INK, 0.95,
				leafThick + line * 1.4));
		out.add(new Stroke(PathData.builder().moveTo(hx, hy).lineTo(ox, oy).build(), oak, 1.0, leafThick));
		out.add(new Stroke(PathData.builder().moveTo(hx, hy).lineTo(ox, oy).build(), oakLight, 0.45, leafThick * 0.35));
	}

	private static double[] resolveDoorSwingNormal(
		Map<String, Object> door, double wmx, double wmy, double wnx, double wny, List<Map<String, Object>> levelRooms,
		Frame f) {
		String swing = String.valueOf(door.getOrDefault("swing", "")).trim().toUpperCase(Locale.ROOT);
		if ("NORTH".equals(swing) || "N".equals(swing)) {
			return wny >= 0 ? new double[] {wnx, wny} : new double[] {-wnx, -wny};
		}
		if ("SOUTH".equals(swing) || "S".equals(swing)) {
			return wny <= 0 ? new double[] {wnx, wny} : new double[] {-wnx, -wny};
		}
		if ("EAST".equals(swing) || "E".equals(swing)) {
			return wnx >= 0 ? new double[] {wnx, wny} : new double[] {-wnx, -wny};
		}
		if ("WEST".equals(swing) || "W".equals(swing)) {
			return wnx <= 0 ? new double[] {wnx, wny} : new double[] {-wnx, -wny};
		}
		double probe = 1.6;
		double sPlus = doorSwingRoomScore(wmx + wnx * probe, wmy + wny * probe, levelRooms);
		double sMinus = doorSwingRoomScore(wmx - wnx * probe, wmy - wny * probe, levelRooms);
		if ("OUT".equals(swing) || "OUTWARD".equals(swing)) {
			return sPlus <= sMinus ? new double[] {wnx, wny} : new double[] {-wnx, -wny};
		}
		if (Math.abs(sPlus - sMinus) > 1e-3) {
			return sPlus >= sMinus ? new double[] {wnx, wny} : new double[] {-wnx, -wny};
		}
		double toCenterX = (f.bounds[0] + f.bounds[2] * 0.5) - wmx;
		double toCenterY = (f.bounds[1] + f.bounds[3] * 0.5) - wmy;
		return (wnx * toCenterX + wny * toCenterY >= 0) ? new double[] {wnx, wny} : new double[] {-wnx, -wny};
	}

	private static double doorSwingRoomScore(double wx, double wy, List<Map<String, Object>> rooms) {
		Map<String, Object> hit = roomAtPoint(rooms, wx, wy);
		if (hit == null) {
			return -1000.0;
		}
		if (MapPropCatalog.isOutdoorRoom(hit)) {
			return -500.0;
		}
		String hints = (String.valueOf(hit.getOrDefault("key", "")) + " "
				+ String.valueOf(hit.getOrDefault("name", ""))).toLowerCase(Locale.ROOT);
		if (hints.contains("corridor") || hints.contains("hallway") || hints.contains("landing")
				|| hints.contains("passage") || hints.contains("vestibule") || hints.contains("hall")) {
			return 80.0;
		}
		return 500.0 - Math.min(400.0, roomAreaSqFt(hit) * 0.25);
	}

	private static boolean preferSecondJambAsHinge(
		double[] wa, double[] wb, double wux, double wuy, double wnx, double wny,
		List<Map<String, Object>> levelWalls) {
		if (levelWalls == null || levelWalls.isEmpty()) {
			return false;
		}
		double probeA_X = wa[0] + wnx * 1.8, probeA_Y = wa[1] + wny * 1.8;
		double probeB_X = wb[0] + wnx * 1.8, probeB_Y = wb[1] + wny * 1.8;
		double minDistA = Double.POSITIVE_INFINITY;
		double minDistB = Double.POSITIVE_INFINITY;
		for (Map<String, Object> wall : levelWalls) {
			double[] p1 = numbers(wall.get("from_ft"), 2);
			double[] p2 = numbers(wall.get("to_ft"), 2);
			if (p1 == null || p2 == null) {
				continue;
			}
			double dx = p2[0] - p1[0], dy = p2[1] - p1[1];
			double len = StrictMath.hypot(dx, dy);
			if (len < 0.5) {
				continue;
			}
			// Only consider roughly perpendicular walls so the door leaf tucks beside an adjacent corner wall
			if (Math.abs((dx / len) * wux + (dy / len) * wuy) > 0.65) {
				continue;
			}
			minDistA = Math.min(minDistA, distPointToSeg(probeA_X, probeA_Y, p1[0], p1[1], p2[0], p2[1]));
			minDistB = Math.min(minDistB, distPointToSeg(probeB_X, probeB_Y, p1[0], p1[1], p2[0], p2[1]));
		}
		return minDistB + 0.35 < minDistA;
	}

	private static double distPointToSeg(double px, double py, double x1, double y1, double x2, double y2) {
		double dx = x2 - x1, dy = y2 - y1;
		double len2 = dx * dx + dy * dy;
		if (len2 < 1e-9) {
			return StrictMath.hypot(px - x1, py - y1);
		}
		double t = Math.max(0.0, Math.min(1.0, ((px - x1) * dx + (py - y1) * dy) / len2));
		return StrictMath.hypot(px - (x1 + t * dx), py - (y1 + t * dy));
	}

	private static void drawPortal(
		List<Primitive> out, Frame f, Map<String, Object> portal, double[] pos, Object level, double line) {
		String kind = (String.valueOf(portal.getOrDefault("kind", "STAIRS")) + " "
				+ String.valueOf(portal.getOrDefault("variant", ""))).toUpperCase(Locale.ROOT);
		double cx = f.px(pos[0]);
		double cy = f.py(pos[1]);
		if (kind.contains("PORTAL")) {
			double r = f.ppf * 2.1;
			out.add(new Fill(PathData.circle(cx, cy, r), 0x5c4294, 0.35));
			out.add(new Stroke(PathData.circle(cx, cy, r), 0x8e6ee0, 0.92, line * 1.3));
			out.add(new Stroke(PathData.circle(cx, cy, r * 0.72), 0xc5b2ff, 0.85, line * 0.9,
					new double[] {line * 2.5, line * 2.0}));
			TacticalProps.Xf pxf = new TacticalProps.Xf(cx, cy, f.ppf, 0);
			out.add(new Stroke(pxf.star(0, 0, 1.45, 0.65, 8, 0), 0xd8ccff, 0.85, line * 0.8));
			return;
		}

		Integer fl = intLevelObj(portal.get("from_level"));
		Integer tl = intLevelObj(portal.get("to_level"));
		Integer cur = intLevelObj(level);
		boolean down = false;
		if (fl != null && tl != null) {
			down = (cur != null && cur.intValue() == tl.intValue()) ? (fl < tl) : (tl < fl);
		}

		double rotDeg = number(portal.get("rotation_deg"), 0.0);
		TacticalProps.Xf xf = new TacticalProps.Xf(cx, cy, f.ppf, rotDeg);
		if (kind.contains("LADDER") || kind.contains("TRAPDOOR") || kind.contains("HATCH")) {
			double hw = number(portal.get("width_ft"), 3.2) * 0.5;
			double hh = number(portal.get("height_ft"), 3.2) * 0.5;
			int wood = f.contrast ? 0x999999 : 0x7c5330;
			out.add(new Fill(xf.roundedRect(-hw, -hh, hw * 2, hh * 2, 0.15), f.contrast ? 0x444444 : 0x26201a, 0.92));
			out.add(new Stroke(xf.roundedRect(-hw, -hh, hw * 2, hh * 2, 0.15), wood, 1.0, Math.max(2.0, f.ppf * 0.18)));
			out.add(new Stroke(xf.roundedRect(-hw, -hh, hw * 2, hh * 2, 0.15), INK, 0.92, line));
			// Ladder rails & rungs rising out of the shaft
			double rw = hw * 0.52;
			out.add(new Stroke(xf.line(-rw, -hh * 0.78, -rw, hh * 0.78), wood, 1.0, Math.max(1.8, f.ppf * 0.14)));
			out.add(new Stroke(xf.line(rw, -hh * 0.78, rw, hh * 0.78), wood, 1.0, Math.max(1.8, f.ppf * 0.14)));
			for (int r = -1; r <= 1; r++) {
				double ry = r * hh * 0.44;
				out.add(new Stroke(xf.line(-rw, ry, rw, ry), TacticalProps.adjustRgb(wood, 1.18), 0.95,
						Math.max(1.3, f.ppf * 0.10)));
			}
			return;
		}

		double wFt = number(portal.get("width_ft"), 4.3);
		double hFt = number(portal.get("height_ft"), 4.3);
		double hw = Math.max(1.4, wFt * 0.5);
		double hh = Math.max(1.6, hFt * 0.5);
		String finish = MapPropCatalog.resolveFinish(portal);
		boolean wooden = "WOOD".equals(finish) || "OAK".equals(finish) || "MAHOGANY".equals(finish)
				|| "WALNUT".equals(finish) || "SPRUCE".equals(finish) || "PINE".equals(finish);
		int lightTread = wooden ? 0xb58654 : 0xc6bfb0;
		int darkTread = wooden ? 0x4d331d : 0x3d3934;
		int cheek = f.contrast ? 0x444444 : (wooden ? 0x6e4726 : 0x777064);

		out.add(new Fill(xf.rect(-hw - 0.10, -hh - 0.10, (hw + 0.10) * 2, (hh + 0.10) * 2),
				f.contrast ? 0x333333 : 0x4a433b, 1.0));
		int steps = Math.max(6, Math.min(14, (int) Math.round(hFt * 1.45)));
		double stepFt = (hh * 2.0) / steps;
		for (int i = 0; i < steps; i++) {
			// Local +y is NORTH; i=0 starts at SOUTH (-hh) and ascends to NORTH (+hh)
			double frac = down ? (double) (steps - 1 - i) / (steps - 1) : (double) i / (steps - 1);
			int treadRgb = f.contrast ? TacticalProps.mixRgb(0xe8e8e4, 0x505050, (1.0 - frac) * 0.75)
					: TacticalProps.mixRgb(darkTread, lightTread, 0.18 + frac * 0.82);
			double ly = -hh + i * stepFt;
			out.add(new Fill(xf.rect(-hw, ly, hw * 2, stepFt + 0.04), treadRgb, 1.0));
			if (i > 0) {
				out.add(new Stroke(xf.line(-hw, ly, hw, ly), INK, 0.72, Math.max(0.7, line * 0.75)));
			}
		}
		double cheekFt = Math.max(0.22, Math.min(0.38, hw * 0.14));
		out.add(new Fill(xf.rect(-hw, -hh, cheekFt, hh * 2), cheek, 1.0));
		out.add(new Fill(xf.rect(hw - cheekFt, -hh, cheekFt, hh * 2), cheek, 1.0));
		out.add(new Stroke(xf.rect(-hw, -hh, hw * 2, hh * 2), INK, 0.95, line * 1.15));

		// Local arrow along run: +y (north in default rot=0) for UP, -y (south in default rot=0) for DOWN
		double tipLy = down ? -hh * 0.56 : hh * 0.56;
		double tailLy = down ? hh * 0.56 : -hh * 0.56;
		double dir = down ? -1.0 : 1.0;
		double headFt = Math.min(0.55, hw * 0.32);
		int arrowCol = f.contrast ? 0x111111 : 0xf2ebd8;
		PathData shaft = xf.line(0, tailLy, 0, tipLy);
		PathData wingL = xf.line(-headFt, tipLy - dir * headFt, 0, tipLy);
		PathData wingR = xf.line(headFt, tipLy - dir * headFt, 0, tipLy);
		for (PathData seg : List.of(shaft, wingL, wingR)) {
			out.add(new Stroke(seg, INK, 0.78, line * 2.0));
			out.add(new Stroke(seg, arrowCol, 0.94, line * 1.0));
		}
	}

	// =========================================================================
	// Prop Placement Helper (with observed_rects_ft ClipGroup Support)
	// =========================================================================

	private static void emitProp(
		List<Primitive> out, Frame f, Map<String, Object> item, MapPropCatalog.PropSpec spec, boolean isDecor, int idx,
		List<OccupiedBox> occupied) {
		double rotDeg = number(item.get("rotation_deg"), 0.0);
		Integer tint = MapPropCatalog.parseColor(item.get("tint"));
		if (tint == null) {
			tint = MapPropCatalog.parseColor(item.get("color"));
		}
		String propId = spec != null ? spec.id() : String.valueOf(item.getOrDefault("prop", ""));
		String key = String.valueOf(item.getOrDefault("key", propId + "-" + idx));
		long seed = CartoMath.hashString("prop:" + key + ":" + idx);

		// Partial-observation clipping via observed_rects_ft (strict player Fog privacy)
		if (item.get("observed_rects_ft") instanceof List<?> parts && !parts.isEmpty()) {
			List<double[]> canvasRects = new ArrayList<>();
			double minX = Double.POSITIVE_INFINITY, minY = Double.POSITIVE_INFINITY;
			double maxX = Double.NEGATIVE_INFINITY, maxY = Double.NEGATIVE_INFINITY;
			for (Object part : parts) {
				double[] r = numbers(part, 4);
				if (r == null || r[2] <= 0 || r[3] <= 0) {
					continue;
				}
				canvasRects.add(new double[] {f.px(r[0]), f.py(r[1] + r[3]), f.px(r[0] + r[2]), f.py(r[1])});
				minX = Math.min(minX, r[0]);
				minY = Math.min(minY, r[1]);
				maxX = Math.max(maxX, r[0] + r[2]);
				maxY = Math.max(maxY, r[1] + r[3]);
			}
			if (canvasRects.isEmpty()) {
				return;
			}
			double cx = (minX + maxX) * 0.5, cy = (minY + maxY) * 0.5;
			double wFt = maxX - minX, hFt = maxY - minY;
			List<Primitive> clipped = new ArrayList<>();
			TacticalProps.emit(clipped, propId, f.px(cx), f.py(cy), f.ppf, wFt, hFt, rotDeg, tint, f.contrast, item,
					seed);
			if (!clipped.isEmpty()) {
				out.add(new ClipGroup(canvasRects, clipped));
			}
			if (occupied != null && (spec == null || !spec.flat())) {
				occupied.add(new OccupiedBox(minX, minY, maxX, maxY, 2));
			}
			return;
		}

		double[] rect = numbers(item.get("rect_ft"), 4);
		boolean quarterTurn = Math.abs(StrictMath.sin(CartoMath.degToRad(rotDeg))) > 0.707;
		double defaultW = (isDecor || (rect == null && item.get("position_ft") != null)) && spec != null
				? spec.defaultWidthFt() : 5.0;
		double defaultH = (isDecor || (rect == null && item.get("position_ft") != null)) && spec != null
				? spec.defaultHeightFt() : 5.0;
		double wFt = item.containsKey("width_ft") ? number(item.get("width_ft"), defaultW)
				: (rect != null ? (quarterTurn ? rect[3] : rect[2]) : defaultW);
		double hFt = item.containsKey("height_ft") ? number(item.get("height_ft"), defaultH)
				: (rect != null ? (quarterTurn ? rect[2] : rect[3]) : defaultH);
		double boxW = quarterTurn && rect == null ? hFt : wFt;
		double boxH = quarterTurn && rect == null ? wFt : hFt;
		double[] pos = objectCenter(item, boxW, boxH);
		if (pos == null) {
			return;
		}

		TacticalProps.emit(out, propId, f.px(pos[0]), f.py(pos[1]), f.ppf, wFt, hFt, rotDeg, tint, f.contrast, item,
				seed);
		if (occupied != null && (spec == null || !spec.flat())) {
			double radX = Math.max(wFt, hFt) * 0.5;
			occupied.add(new OccupiedBox(pos[0] - radX, pos[1] - radX, pos[0] + radX, pos[1] + radX, 2));
		}
	}

	// =========================================================================
	// Atmospheric Lighting & 2D Wall-Occluded Visibility Polygons
	// =========================================================================

	private static void drawLighting(
		List<Primitive> out, Frame f, Map<String, Object> scene, List<Map<String, Object>> rooms,
		List<Map<String, Object>> walls, List<Map<String, Object>> doors, Object level, Fog fog) {
		String defaultIllum = String.valueOf(scene.getOrDefault("illumination", "BRIGHT")).toUpperCase(Locale.ROOT);
		for (Map<String, Object> room : rooms) {
			String illum = String.valueOf(room.getOrDefault("illumination", defaultIllum)).toUpperCase(Locale.ROOT);
			double alpha = switch (illum) {
			case "DARK" -> 0.36;
			case "DIM" -> 0.17;
			default -> 0.0;
			};
			if (alpha <= 0.0) {
				continue;
			}
			PathData poly = roomPath(f, room);
			if (poly != null) {
				out.add(new Fill(poly, 0x131724, alpha, true));
			}
		}

		List<LightSource> lights = collectLights(scene, level, fog);
		if (lights.isEmpty()) {
			return;
		}
		List<WallSeg> blockers = collectBlockers(walls, doors);

		double[] ringScales = {1.00, 0.92, 0.84, 0.76, 0.68, 0.60, 0.52, 0.44, 0.36, 0.28, 0.20, 0.12};
		double[] ringAlpha = {0.022, 0.024, 0.027, 0.030, 0.033, 0.036, 0.039, 0.042, 0.046, 0.050, 0.055, 0.062};
		for (LightSource light : lights) {
			List<WallSeg> nearby = new ArrayList<>();
			double rPad = light.radiusFt * 1.15;
			for (WallSeg w : blockers) {
				if (pointToSegDist(light.x, light.y, w) <= rPad) {
					nearby.add(w);
				}
			}
			List<double[]> rays = computeVisibilityRays(light.x, light.y, light.radiusFt, nearby, f.bounds);
			if (rays.size() < 3) {
				continue;
			}
			double intensityScale = Math.max(0.3, Math.min(1.4, light.intensity));
			int warmCore = TacticalProps.mixRgb(light.rgb, 0xfff8de, 0.32);
			for (int r = 0; r < ringScales.length; r++) {
				double capDist = light.radiusFt * ringScales[r];
				PathData.Builder pb = PathData.builder();
				for (int k = 0; k < rays.size(); k++) {
					double ang = rays.get(k)[0];
					double d = Math.min(rays.get(k)[1], capDist);
					double wx = light.x + StrictMath.cos(ang) * d;
					double wy = light.y + StrictMath.sin(ang) * d;
					double px = f.px(wx);
					double py = f.py(wy);
					if (k == 0) {
						pb.moveTo(px, py);
					} else {
						pb.lineTo(px, py);
					}
				}
				pb.close();
				int col = (r >= 8) ? warmCore : light.rgb;
				double alpha = Math.min(0.16, ringAlpha[r] * intensityScale);
				out.add(new Fill(pb.build(), col, alpha, false));
			}
		}
	}

	private static List<double[]> computeVisibilityRays(
		double lx, double ly, double radius, List<WallSeg> blockers, double[] bounds) {
		List<Double> angles = new ArrayList<>(64 + blockers.size() * 6);
		int baseSteps = 56;
		for (int i = 0; i < baseSteps; i++) {
			angles.add(-Math.PI + (2.0 * Math.PI * i) / baseSteps);
		}
		double eps = 0.0008;
		for (WallSeg w : blockers) {
			double a1 = StrictMath.atan2(w.y1 - ly, w.x1 - lx);
			double a2 = StrictMath.atan2(w.y2 - ly, w.x2 - lx);
			angles.add(normalizeAngle(a1 - eps));
			angles.add(normalizeAngle(a1));
			angles.add(normalizeAngle(a1 + eps));
			angles.add(normalizeAngle(a2 - eps));
			angles.add(normalizeAngle(a2));
			angles.add(normalizeAngle(a2 + eps));
		}
		Collections.sort(angles);

		List<double[]> result = new ArrayList<>(angles.size());
		double prev = Double.NEGATIVE_INFINITY;
		double minX = bounds[0], minY = bounds[1], maxX = bounds[0] + bounds[2], maxY = bounds[1] + bounds[3];
		for (double ang : angles) {
			if (ang - prev < 1e-4) {
				continue;
			}
			prev = ang;
			double dx = StrictMath.cos(ang);
			double dy = StrictMath.sin(ang);
			double best = radius;
			if (dx > 1e-9) {
				best = Math.min(best, (maxX - lx) / dx);
			} else if (dx < -1e-9) {
				best = Math.min(best, (minX - lx) / dx);
			}
			if (dy > 1e-9) {
				best = Math.min(best, (maxY - ly) / dy);
			} else if (dy < -1e-9) {
				best = Math.min(best, (minY - ly) / dy);
			}
			for (WallSeg w : blockers) {
				double d = raySegmentHit(lx, ly, dx, dy, w);
				if (d >= 0.0 && d < best) {
					best = d;
				}
			}
			result.add(new double[] {ang, Math.max(0.0, best)});
		}
		return result;
	}

	private static double normalizeAngle(double a) {
		while (a <= -Math.PI) {
			a += 2.0 * Math.PI;
		}
		while (a > Math.PI) {
			a -= 2.0 * Math.PI;
		}
		return a;
	}

	private static double raySegmentHit(double ox, double oy, double dx, double dy, WallSeg s) {
		double sx = s.x2 - s.x1;
		double sy = s.y2 - s.y1;
		double denom = dx * sy - dy * sx;
		if (Math.abs(denom) < 1e-9) {
			return -1.0;
		}
		double qx = s.x1 - ox;
		double qy = s.y1 - oy;
		double t = (qx * sy - qy * sx) / denom;
		double u = (qx * dy - qy * dx) / denom;
		if (t >= 0.01 && u >= -1e-6 && u <= 1.0 + 1e-6) {
			return t;
		}
		return -1.0;
	}

	private static double pointToSegDist(double px, double py, WallSeg s) {
		double vx = s.x2 - s.x1, vy = s.y2 - s.y1;
		double lenSq = vx * vx + vy * vy;
		if (lenSq < 1e-9) {
			return StrictMath.hypot(px - s.x1, py - s.y1);
		}
		double t = Math.max(0.0, Math.min(1.0, ((px - s.x1) * vx + (py - s.y1) * vy) / lenSq));
		return StrictMath.hypot(px - (s.x1 + t * vx), py - (s.y1 + t * vy));
	}

	private static List<LightSource> collectLights(Map<String, Object> scene, Object level, Fog fog) {
		List<LightSource> lights = new ArrayList<>();
		for (Map<String, Object> entry : entries(scene.get("lights"))) {
			if (!onLevel(entry, level) || Boolean.TRUE.equals(entry.get("hidden"))) {
				continue;
			}
			double[] pos = objectCenter(entry, 5.0, 5.0);
			if (pos == null || (fog.enabled && !fog.known(pos[0], pos[1]))) {
				continue;
			}
			MapPropCatalog.LightPreset preset = MapPropCatalog
					.lightPreset(entry.get("preset") == null ? null : entry.get("preset").toString());
			double radius = number(entry.get("radius_ft"), preset.defaultRadiusFt());
			Integer color = MapPropCatalog.parseColor(entry.get("color"));
			double intensity = number(entry.get("intensity"), preset.intensity());
			if (radius > 0 && intensity > 0) {
				lights.add(new LightSource(pos[0], pos[1], Math.min(120.0, radius),
						(color != null ? color : preset.color()) & 0xffffff, Math.min(2.0, intensity)));
			}
		}
		for (String layer : List.of("objects", "decor")) {
			for (Map<String, Object> item : entries(scene.get(layer))) {
				if (!onLevel(item, level) || Boolean.TRUE.equals(item.get("hidden"))
						|| !MapPropCatalog.isLightEmitting(item)) {
					continue;
				}
				MapPropCatalog.PropSpec spec = MapPropCatalog.resolve(item);
				double w = number(item.get("width_ft"), spec != null ? spec.defaultWidthFt() : 5.0);
				double h = number(item.get("height_ft"), spec != null ? spec.defaultHeightFt() : 5.0);
				double[] pos = objectCenter(item, w, h);
				if (pos == null || (fog.enabled && !fog.known(pos[0], pos[1]))) {
					continue;
				}
				MapPropCatalog.LightPreset preset = item.get("light_preset") != null
						? MapPropCatalog.lightPreset(item.get("light_preset").toString()) : null;
				double defaultR = preset != null ? preset.defaultRadiusFt()
						: spec != null ? spec.lightRadiusFt() : 14.0;
				int defaultCol = preset != null ? preset.color()
						: spec != null && spec.lightColor() != 0 ? spec.lightColor() : 0xffffa648;
				double radius = number(item.get("light_radius_ft"), defaultR);
				Integer color = MapPropCatalog.parseColor(item.get("light_color"));
				double intensity = number(item.get("light_intensity"), preset != null ? preset.intensity() : 0.78);
				if (radius > 0 && intensity > 0) {
					lights.add(new LightSource(pos[0], pos[1], Math.min(120.0, radius),
							(color != null ? color : defaultCol) & 0xffffff, Math.min(2.0, intensity)));
				}
			}
		}
		return lights;
	}

	private static List<WallSeg> collectBlockers(List<Map<String, Object>> walls, List<Map<String, Object>> doors) {
		List<WallSeg> blockers = new ArrayList<>();
		for (Map<String, Object> wall : walls) {
			double[] a = numbers(wall.get("from_ft"), 2);
			double[] b = numbers(wall.get("to_ft"), 2);
			if (a != null && b != null) {
				blockers.add(new WallSeg(a[0], a[1], b[0], b[1]));
			}
		}
		for (Map<String, Object> door : doors) {
			String state = String.valueOf(door.getOrDefault("state", "CLOSED")).toUpperCase(Locale.ROOT);
			if ("OPEN".equals(state) || "DESTROYED".equals(state) || "BREACHED".equals(state)) {
				continue;
			}
			double[] a = numbers(door.get("from_ft"), 2);
			double[] b = numbers(door.get("to_ft"), 2);
			if (a != null && b != null) {
				blockers.add(new WallSeg(a[0], a[1], b[0], b[1]));
			}
		}
		return blockers;
	}

	// =========================================================================
	// Fog of War (Merged Horizontal Cell Spans)
	// =========================================================================

	private static void drawFogOfWar(List<Primitive> out, Frame f, Fog fog) {
		double minX = f.bounds[0], minY = f.bounds[1];
		double maxX = minX + f.bounds[2], maxY = minY + f.bounds[3];
		int c0 = (int) Math.floor((minX - fog.originX) / fog.spacing);
		int c1 = (int) Math.ceil((maxX - fog.originX) / fog.spacing);
		int r0 = (int) Math.floor((minY - fog.originY) / fog.spacing);
		int r1 = (int) Math.ceil((maxY - fog.originY) / fog.spacing);
		long totalCells = (long) Math.max(0, c1 - c0) * Math.max(0, r1 - r0);
		if (totalCells <= 0 || totalCells > 262_144) {
			// Fallback solid unexplored veil for unbounded extreme spans
			out.add(new Fill(PathData.rect(-2, -2, f.canvasW + 16, f.canvasH + 16), FOG_UNEXPLORED, 1.0));
			return;
		}
		double edgePad = Math.max(12.0, f.ppf * 1.5);
		for (int ry = r0; ry < r1; ry++) {
			double wy0 = Math.max(minY, fog.originY + ry * fog.spacing);
			double wy1 = Math.min(maxY, fog.originY + (ry + 1) * fog.spacing);
			if (wy1 <= wy0) {
				continue;
			}
			double cyTop = f.py(wy1);
			double cyBot = f.py(wy0) + (Math.abs(wy0 - minY) < 1e-6 ? edgePad : 0.0);
			int cx = c0;
			while (cx < c1) {
				int state = fog.cellState(cx, ry);
				if (state == 0) { // visible
					cx++;
					continue;
				}
				int runStart = cx;
				while (cx < c1 && fog.cellState(cx, ry) == state) {
					cx++;
				}
				double wx0 = Math.max(minX, fog.originX + runStart * fog.spacing);
				double wx1 = Math.min(maxX, fog.originX + cx * fog.spacing);
				if (wx1 <= wx0) {
					continue;
				}
				double cxLeft = f.px(wx0);
				double cxRight = f.px(wx1) + (Math.abs(wx1 - maxX) < 1e-6 ? edgePad : 0.0);
				PathData span = PathData.rect(cxLeft, cyTop, cxRight - cxLeft, cyBot - cyTop);
				if (state == 2) {
					out.add(new Fill(span, FOG_UNEXPLORED, 1.0));
				} else {
					out.add(new Fill(span, FOG_EXPLORED, FOG_EXPLORED_ALPHA));
				}
			}
		}
	}

	// =========================================================================
	// Typography, Tokens & Legend Chrome
	// =========================================================================

	private static String normalizeTypography(String text) {
		return text.replace('\u2018', '\'').replace('\u2019', '\'').replace('\u2013', '-').replace('\u2014', '-')
				.replace('\u2212', '-');
	}

	private static void drawRoomLabel(
		List<Primitive> out, Frame f, CartoFont font, Map<String, Object> room, String rawName,
		List<OccupiedBox> occupied, Fog fog) {
		double[] rect = numbers(room.get("rect_ft"), 4);
		double cx, cy, rw, rh;
		if (rect != null) {
			cx = rect[0] + rect[2] * 0.5;
			cy = rect[1] + rect[3] * 0.5;
			rw = rect[2];
			rh = rect[3];
		} else {
			List<double[]> poly = points(room.get("polygon_ft"));
			if (poly.isEmpty()) {
				return;
			}
			double minX = Double.POSITIVE_INFINITY, maxX = Double.NEGATIVE_INFINITY;
			double minY = Double.POSITIVE_INFINITY, maxY = Double.NEGATIVE_INFINITY;
			for (double[] p : poly) {
				minX = Math.min(minX, p[0]);
				maxX = Math.max(maxX, p[0]);
				minY = Math.min(minY, p[1]);
				maxY = Math.max(maxY, p[1]);
			}
			cx = (minX + maxX) * 0.5;
			cy = (minY + maxY) * 0.5;
			rw = maxX - minX;
			rh = maxY - minY;
		}
		if (fog.enabled && !fog.known(cx, cy)) {
			return;
		}

		String label = normalizeTypography(rawName).toUpperCase(Locale.ROOT);
		double fontSize = Math.max(12.0, Math.min(20.0, f.ppf * 0.85));
		double tracking = fontSize * 0.14;
		double textW = font.measureWidth(label, false, fontSize, tracking);
		double maxPxW = rw * f.ppf * 0.82;
		if (textW > maxPxW && textW > 1.0) {
			double scale = Math.max(0.65, maxPxW / textW);
			fontSize *= scale;
			tracking *= scale;
			textW = font.measureWidth(label, false, fontSize, tracking);
		}

		double halfWFt = (textW / f.ppf) * 0.5 + 0.5;
		double halfHFt = (fontSize / f.ppf) * 0.65 + 0.4;

		double[][] offsets = {{0, 0}, {0, rh * 0.14}, {0, -rh * 0.14}, {-rw * 0.14, 0}, {rw * 0.14, 0}, {0, rh * 0.24},
				{0, -rh * 0.24}, {0, rh * 0.34}, {0, -rh * 0.34}, {-rw * 0.18, rh * 0.18}, {rw * 0.18, rh * 0.18},
				{-rw * 0.18, -rh * 0.18}, {rw * 0.18, -rh * 0.18}, {-rw * 0.14, rh * 0.32}, {rw * 0.14, -rh * 0.32},
				{0, -rh * 0.40}, {0, rh * 0.40}};
		double bestX = cx, bestY = cy;
		int bestScore = Integer.MAX_VALUE;
		for (double[] off : offsets) {
			double tx = cx + off[0];
			double ty = cy + off[1];
			if (rect != null && (tx - halfWFt < rect[0] + 0.7 || tx + halfWFt > rect[0] + rect[2] - 0.7
					|| ty - halfHFt < rect[1] + 0.7 || ty + halfHFt > rect[1] + rect[3] - 0.7)) {
				continue;
			}
			int score = 0;
			for (OccupiedBox box : occupied) {
				if (box.intersects(tx - halfWFt, ty - halfHFt, tx + halfWFt, ty + halfHFt)) {
					score += box.weight;
				}
			}
			if (score < bestScore) {
				bestScore = score;
				bestX = tx;
				bestY = ty;
				if (score == 0) {
					break;
				}
			}
		}

		int fillRgb = f.contrast ? 0x101010 : 0x261d14;
		int haloRgb = f.contrast ? 0xffffff : 0xf4ecd8;
		double baselineY = f.py(bestY) + fontSize * 0.34;
		GlyphRun run = font.layoutHorizontal(label, false, true, f.px(bestX), baselineY, fontSize, tracking,
				Align.CENTER, 0.0, fillRgb, haloRgb, 3.2, 0.82, null);
		out.add(run);
	}

	private static void drawActorToken(
		List<Primitive> out, Frame f, CartoFont font, Map<String, Object> actor, int fallbackNum, boolean showLabels) {
		double[] pos = actorPosition(actor);
		if (pos == null) {
			return;
		}
		double rPx = actorRadiusFt(actor) * f.ppf;
		double cx = f.px(pos[0]);
		double cy = f.py(pos[1]);
		String side = String.valueOf(actor.getOrDefault("side", "PARTY")).toUpperCase(Locale.ROOT);
		boolean party = Boolean.TRUE.equals(actor.get("party_member")) || "PARTY".equals(side);
		String life = String.valueOf(actor.getOrDefault("life_state", "ALIVE")).toUpperCase(Locale.ROOT);
		boolean dead = "DEAD".equals(life);
		boolean dying = "DYING".equals(life);

		int enamel = dead ? 0x66645e : party ? 0x2876a8 : switch (side) {
		case "HOSTILE", "ENEMY" -> 0xb6473a;
		case "ALLY" -> 0x357046;
		default -> 0x7e8790;
		};
		int bezel = dying ? 0xe8962e : (f.contrast ? 0xffffff : 0xeee5cd);
		int trim = dying ? 0x9c5212 : (f.contrast ? 0x222222 : 0xc6a158);

		if (!f.contrast) {
			out.add(new Fill(PathData.circle(cx + rPx * 0.12, cy + rPx * 0.16, rPx * 1.03), SHADOW, 0.36));
		}
		out.add(new Fill(PathData.circle(cx, cy, rPx), INK, 1.0));
		out.add(new Fill(PathData.circle(cx, cy, rPx * 0.92), bezel, 1.0));
		out.add(new Stroke(PathData.circle(cx, cy, rPx * 0.82), trim, 0.9, Math.max(1.0, rPx * 0.07)));
		out.add(new Fill(PathData.circle(cx, cy, rPx * 0.77), enamel, 1.0));
		// Sunlit NW enamel crescent shifted strictly NW of dead-center so center pixel preserves exact enamel RGB
		if (!f.contrast && !dead) {
			out.add(new Fill(PathData.ellipse(cx - rPx * 0.28, cy - rPx * 0.30, rPx * 0.25, rPx * 0.17),
					TacticalProps.adjustRgb(enamel, 1.38), 0.36));
		}
		if (dead) {
			double xOff = rPx * 0.42;
			out.add(new Stroke(
					PathData.builder().moveTo(cx - xOff, cy - xOff).lineTo(cx + xOff, cy + xOff)
							.moveTo(cx - xOff, cy + xOff).lineTo(cx + xOff, cy - xOff).build(),
					0x202020, 0.92, Math.max(1.5, rPx * 0.12)));
		}

		if (showLabels && font != null) {
			String label = actor.get("label") != null ? normalizeTypography(actor.get("label").toString())
					: Integer.toString(fallbackNum);
			if (!label.isBlank()) {
				String shown = label.length() > 4 ? label.substring(0, 4) : label;
				double fontSize = Math.max(11.0, rPx * (shown.length() <= 1 ? 1.18 : 0.92));
				double capOffset = fontSize * 0.33;
				GlyphRun run = font.layoutHorizontal(shown, false, true, cx, cy + capOffset, fontSize, 0.0,
						Align.CENTER, 0.0, 0xfcf8ee, INK, Math.max(1.6, rPx * 0.08), 0.75, null);
				out.add(run);
			}
		}
	}

	private static void drawBorderAndLegend(
		List<Primitive> out, Frame f, CartoFont font, double gridFt, List<Map<String, Object>> doors,
		List<Map<String, Object>> portals, List<Map<String, Object>> actors, Object level, Fog fog) {
		out.add(new Stroke(PathData.rect(0.75, 0.75, f.canvasW - 1.5, f.canvasH - 1.5), INK, 0.55, 1.5));

		if (font == null) {
			return;
		}
		Set<String> items = new LinkedHashSet<>();
		for (Map<String, Object> d : doors) {
			double[] pos = segmentMidpoint(d);
			if (pos != null && !Boolean.TRUE.equals(d.get("observed")) && !fog.known(pos[0], pos[1])) {
				continue;
			}
			String st = String.valueOf(d.getOrDefault("state", "CLOSED")).toUpperCase(Locale.ROOT);
			if ("OPEN".equals(st)) {
				items.add("Arc = Open");
			} else if ("LOCKED".equals(st)) {
				items.add("Clasp = Locked");
			} else if ("CLOSED".equals(st)) {
				items.add("Bar = Closed");
			}
		}
		for (Map<String, Object> p : portals) {
			double[] pos = portalPosition(p, level);
			if (!Boolean.TRUE.equals(p.get("hidden")) && pos != null && fog.known(pos[0], pos[1])) {
				String k = String.valueOf(p.getOrDefault("kind", "STAIRS")).toUpperCase(Locale.ROOT);
				items.add(k.contains("PORTAL") ? "Sigil = Portal" : "Arrow = Stairs");
			}
		}

		String scaleNote = ((int) Math.rint(gridFt)) + " ft grid";
		String legendText = items.isEmpty() ? scaleNote : scaleNote + "  ·  " + String.join("  ·  ", items);
		double fontSize = 10.8;
		double textW = font.measureWidth(legendText, false, fontSize, 0.2);
		double padX = 9.0;
		double pillH = 20.0;
		double pillW = textW + padX * 2;
		double margin = 11.0;

		double[][] corners = {{margin, f.canvasH - pillH - margin},
				{f.canvasW - pillW - margin, f.canvasH - pillH - margin}, {margin, margin},
				{f.canvasW - pillW - margin, margin}};
		double x0 = corners[0][0], y0 = corners[0][1];
		int bestHits = Integer.MAX_VALUE;
		for (double[] c : corners) {
			int hits = 0;
			for (Map<String, Object> a : actors) {
				double[] pos = actorPosition(a);
				if (pos == null) {
					continue;
				}
				double ax = f.px(pos[0]), ay = f.py(pos[1]), ar = actorRadiusFt(a) * f.ppf + 6.0;
				if (ax + ar > c[0] && ax - ar < c[0] + pillW && ay + ar > c[1] && ay - ar < c[1] + pillH) {
					hits += 10;
				}
			}
			for (Map<String, Object> d : doors) {
				double[] mid = segmentMidpoint(d);
				if (mid == null) {
					continue;
				}
				double mx = f.px(mid[0]), my = f.py(mid[1]);
				if (mx + 22 > c[0] && mx - 22 < c[0] + pillW && my + 22 > c[1] && my - 22 < c[1] + pillH) {
					hits += 4;
				}
			}
			if (hits < bestHits) {
				bestHits = hits;
				x0 = c[0];
				y0 = c[1];
				if (hits == 0) {
					break;
				}
			}
		}

		out.add(new Fill(PathData.roundedRect(x0 + 1.5, y0 + 2.0, pillW, pillH, 4.0), SHADOW, 0.28));
		out.add(new Fill(PathData.roundedRect(x0, y0, pillW, pillH, 4.0), f.contrast ? 0xffffff : 0xf4ecd8, 0.88));
		out.add(new Stroke(PathData.roundedRect(x0, y0, pillW, pillH, 4.0), INK, 0.72, 0.9));
		out.add(font.layoutHorizontal(legendText, false, false, x0 + padX, y0 + 13.8, fontSize, 0.2, Align.LEFT, 0.0,
				INK, 0xf4ecd8, 0.0, 0.0, null));
	}

	// =========================================================================
	// Geometry & Polyline Helpers
	// =========================================================================

	private static List<double[]> scallopInteriorEdges(List<double[]> poly, double[] bounds, double ampFt, long seed) {
		double minX = bounds[0], minY = bounds[1], maxX = bounds[0] + bounds[2], maxY = bounds[1] + bounds[3];
		List<double[]> out = new ArrayList<>();
		int n = poly.size();
		for (int i = 0; i < n; i++) {
			double[] a = poly.get(i);
			double[] b = poly.get((i + 1) % n);
			out.add(a);
			boolean onBoundary = (Math.abs(a[0] - minX) < 0.2 && Math.abs(b[0] - minX) < 0.2)
					|| (Math.abs(a[0] - maxX) < 0.2 && Math.abs(b[0] - maxX) < 0.2)
					|| (Math.abs(a[1] - minY) < 0.2 && Math.abs(b[1] - minY) < 0.2)
					|| (Math.abs(a[1] - maxY) < 0.2 && Math.abs(b[1] - maxY) < 0.2);
			double len = StrictMath.hypot(b[0] - a[0], b[1] - a[1]);
			if (onBoundary || len < 4.0) {
				continue;
			}
			int segs = Math.max(3, (int) Math.round(len / 5.5));
			double nx = -(b[1] - a[1]) / len;
			double ny = (b[0] - a[0]) / len;
			for (int s = 1; s < segs; s++) {
				double t = (double) s / segs;
				long h = CartoMath.hashLongs(seed, i, s);
				double disp = (CartoMath.unitDouble(h) - 0.5) * 2.0 * ampFt;
				out.add(new double[] {a[0] + (b[0] - a[0]) * t + nx * disp, a[1] + (b[1] - a[1]) * t + ny * disp});
			}
		}
		return out;
	}

	private static List<double[]> smoothPolyline(List<double[]> pts, int iterations) {
		if (pts.size() <= 2) {
			return pts;
		}
		List<double[]> cur = pts;
		for (int it = 0; it < iterations; it++) {
			List<double[]> next = new ArrayList<>(cur.size() * 2);
			next.add(cur.get(0));
			for (int i = 0; i < cur.size() - 1; i++) {
				double[] a = cur.get(i);
				double[] b = cur.get(i + 1);
				if (i > 0) {
					next.add(new double[] {0.75 * a[0] + 0.25 * b[0], 0.75 * a[1] + 0.25 * b[1]});
				}
				if (i < cur.size() - 2) {
					next.add(new double[] {0.25 * a[0] + 0.75 * b[0], 0.25 * a[1] + 0.75 * b[1]});
				}
			}
			next.add(cur.get(cur.size() - 1));
			cur = next;
		}
		return cur;
	}

	private static double polylineLength(List<double[]> pts) {
		double sum = 0.0;
		for (int i = 1; i < pts.size(); i++) {
			sum += StrictMath.hypot(pts.get(i)[0] - pts.get(i - 1)[0], pts.get(i)[1] - pts.get(i - 1)[1]);
		}
		return sum;
	}

	private static double[] samplePolylineWithNormal(List<double[]> pts, double dist) {
		double rem = dist;
		for (int i = 1; i < pts.size(); i++) {
			double[] a = pts.get(i - 1);
			double[] b = pts.get(i);
			double seg = StrictMath.hypot(b[0] - a[0], b[1] - a[1]);
			if (seg > 1e-6 && (rem <= seg || i == pts.size() - 1)) {
				double t = Math.max(0.0, Math.min(1.0, rem / seg));
				double nx = -(b[1] - a[1]) / seg;
				double ny = (b[0] - a[0]) / seg;
				return new double[] {a[0] + (b[0] - a[0]) * t, a[1] + (b[1] - a[1]) * t, nx, ny};
			}
			rem -= seg;
		}
		double[] last = pts.get(pts.size() - 1);
		return new double[] {last[0], last[1], 0, 1};
	}

	private static PathData toCanvasPath(Frame f, List<double[]> pts, boolean closed) {
		PathData.Builder b = PathData.builder();
		for (int i = 0; i < pts.size(); i++) {
			double px = f.px(pts.get(i)[0]);
			double py = f.py(pts.get(i)[1]);
			if (i == 0) {
				b.moveTo(px, py);
			} else {
				b.lineTo(px, py);
			}
		}
		if (closed) {
			b.close();
		}
		return b.build();
	}

	private static PathData buildPolyPath(Frame f, List<double[]> outer, List<List<double[]>> holes) {
		PathData.Builder b = PathData.builder();
		appendRing(b, f, outer);
		for (List<double[]> hole : holes) {
			appendRing(b, f, hole);
		}
		return b.build();
	}

	private static void appendRing(PathData.Builder b, Frame f, List<double[]> ring) {
		if (ring.isEmpty()) {
			return;
		}
		b.moveTo(f.px(ring.get(0)[0]), f.py(ring.get(0)[1]));
		for (int i = 1; i < ring.size(); i++) {
			b.lineTo(f.px(ring.get(i)[0]), f.py(ring.get(i)[1]));
		}
		b.close();
	}

	private static PathData roomPath(Frame f, Map<String, Object> room) {
		double[] rect = numbers(room.get("rect_ft"), 4);
		if (rect != null) {
			List<List<double[]>> holes = new ArrayList<>();
			if (room.get("holes_ft") instanceof List<?> rings) {
				for (Object ring : rings) {
					List<double[]> h = points(ring);
					if (h.size() >= 3) {
						holes.add(h);
					}
				}
			}
			if (holes.isEmpty()) {
				return f.worldRect(rect[0], rect[1], rect[2], rect[3]);
			}
			List<double[]> outer = List.of(new double[] {rect[0], rect[1]}, new double[] {rect[0] + rect[2], rect[1]},
					new double[] {rect[0] + rect[2], rect[1] + rect[3]}, new double[] {rect[0], rect[1] + rect[3]});
			return buildPolyPath(f, outer, holes);
		}
		List<double[]> outer = points(room.get("polygon_ft"));
		if (outer.size() < 3) {
			return null;
		}
		List<List<double[]>> holes = new ArrayList<>();
		if (room.get("holes_ft") instanceof List<?> rings) {
			for (Object ring : rings) {
				List<double[]> h = points(ring);
				if (h.size() >= 3) {
					holes.add(h);
				}
			}
		}
		return buildPolyPath(f, outer, holes);
	}

	private static boolean rectInsideWithHoles(
		List<double[]> outer, List<List<double[]>> holes, double x0, double y0, double x1, double y1) {
		double mx = (x0 + x1) * 0.5, my = (y0 + y1) * 0.5;
		return insideWithHoles(outer, holes, mx, my) && insideWithHoles(outer, holes, x0, y0)
				&& insideWithHoles(outer, holes, x1, y0) && insideWithHoles(outer, holes, x1, y1)
				&& insideWithHoles(outer, holes, x0, y1);
	}

	private static boolean insideWithHoles(List<double[]> outer, List<List<double[]>> holes, double x, double y) {
		if (!pointInPoly(outer, x, y)) {
			return false;
		}
		for (List<double[]> hole : holes) {
			if (pointInPoly(hole, x, y)) {
				return false;
			}
		}
		return true;
	}

	private static boolean pointInPoly(List<double[]> poly, double x, double y) {
		boolean inside = false;
		for (int i = 0, j = poly.size() - 1; i < poly.size(); j = i++) {
			double xi = poly.get(i)[0], yi = poly.get(i)[1];
			double xj = poly.get(j)[0], yj = poly.get(j)[1];
			if (((yi > y) != (yj > y)) && (x < (xj - xi) * (y - yi) / (yj - yi) + xi)) {
				inside = !inside;
			}
		}
		return inside;
	}

	// =========================================================================
	// Scene Data Helpers (matching MapRenderer conventions)
	// =========================================================================

	private static double actorRadiusFt(Map<String, Object> actor) {
		double fp = number(actor.get("width_ft"), number(actor.get("footprint_ft"), 5.0));
		return Math.max(1.4, Math.min(8.0, fp * 0.365));
	}

	/**
	 * Matches {@code MapRenderer.position(actor)}: {@code position_ft}, else raw
	 * {@code [x_ft, y_ft]}.
	 */
	private static double[] actorPosition(Map<String, Object> actor) {
		double[] pt = numbers(actor.get("position_ft"), 2);
		if (pt != null) {
			return pt;
		}
		if (actor.containsKey("x_ft") && actor.containsKey("y_ft")) {
			return new double[] {number(actor.get("x_ft"), 0), number(actor.get("y_ft"), 0)};
		}
		return null;
	}

	private static double[] objectCenter(Map<String, Object> value, double wFt, double hFt) {
		double[] pt = numbers(value.get("position_ft"), 2);
		if (pt != null) {
			return pt;
		}
		double[] rect = numbers(value.get("rect_ft"), 4);
		if (rect != null) {
			return new double[] {rect[0] + rect[2] * 0.5, rect[1] + rect[3] * 0.5};
		}
		if (value.containsKey("x_ft") && value.containsKey("y_ft")) {
			return new double[] {number(value.get("x_ft"), 0) + wFt * 0.5, number(value.get("y_ft"), 0) + hFt * 0.5};
		}
		return segmentMidpoint(value);
	}

	private static double[] segmentMidpoint(Map<String, Object> value) {
		double[] a = numbers(value.get("from_ft"), 2);
		double[] b = numbers(value.get("to_ft"), 2);
		if (a != null && b != null) {
			return new double[] {(a[0] + b[0]) * 0.5, (a[1] + b[1]) * 0.5};
		}
		return null;
	}

	private static double[] portalPosition(Map<String, Object> portal, Object level) {
		boolean gridOrigin = Boolean.TRUE.equals(portal.get("grid_origin")) || portal.get("connection_ref") != null;
		for (String side : List.of("from", "to")) {
			if (level == null || String.valueOf(level).equals(String.valueOf(portal.get(side + "_level")))) {
				double[] vis = numbers(portal.get(side + "_visual_ft"), 2);
				if (vis != null) {
					return vis;
				}
				double[] pt = numbers(portal.get(side + "_position_ft"), 2);
				if (pt != null) {
					return gridOrigin ? new double[] {pt[0] + 2.5, pt[1] + 2.5} : pt;
				}
			}
		}
		return null;
	}

	private static Object renderLevel(Map<String, Object> scene, Map<String, Object> options) {
		Object level = options.getOrDefault("level", scene.get("level"));
		if (level != null) {
			return level;
		}
		for (Map<String, Object> r : entries(scene.get("rooms"))) {
			if (r.containsKey("level")) {
				return r.get("level");
			}
		}
		return null;
	}

	private static boolean onLevel(Map<String, Object> value, Object level) {
		return level == null || !value.containsKey("level")
				|| String.valueOf(level).equals(String.valueOf(value.get("level")));
	}

	private static String str(Object value) {
		return value == null ? null : value.toString();
	}

	@SuppressWarnings("unchecked")
	private static Map<String, Object> object(Object value) {
		return value instanceof Map<?, ?> m ? (Map<String, Object>) m : Collections.emptyMap();
	}

	@SuppressWarnings("unchecked")
	private static List<Map<String, Object>> entries(Object value) {
		if (!(value instanceof List<?> list)) {
			return List.of();
		}
		if (list.size() > 65_536) {
			throw RpgException.invalidArgument("Render a bounded scene with at most 65536 entries per layer.");
		}
		List<Map<String, Object>> out = new ArrayList<>(list.size());
		for (Object item : list) {
			if (!(item instanceof Map<?, ?> m)) {
				throw RpgException.invalidArgument("Map scene layers must contain objects.");
			}
			out.add((Map<String, Object>) m);
		}
		return out;
	}

	private static double number(Object value, double fallback) {
		if (!(value instanceof Number n)) {
			return fallback;
		}
		double d = n.doubleValue();
		if (!Double.isFinite(d)) {
			throw RpgException.invalidArgument("Map coordinates and dimensions must be finite.");
		}
		return d;
	}

	private static double[] numbers(Object value, int length) {
		if (!(value instanceof List<?> list) || list.size() != length) {
			return null;
		}
		double[] out = new double[length];
		for (int i = 0; i < length; i++) {
			if (!(list.get(i) instanceof Number)) {
				throw RpgException.invalidArgument("Map coordinates must be numeric.");
			}
			out[i] = number(list.get(i), 0.0);
		}
		return out;
	}

	private static List<double[]> points(Object value) {
		if (!(value instanceof List<?> list)) {
			return List.of();
		}
		if (list.size() > 8192) {
			throw RpgException.invalidArgument("A rendered path/polygon may have at most 8192 vertices.");
		}
		List<double[]> out = new ArrayList<>(list.size());
		for (Object item : list) {
			double[] pair = numbers(item, 2);
			if (pair == null) {
				throw RpgException.invalidArgument("A path/polygon needs [x,y] coordinates.");
			}
			out.add(pair);
		}
		return out;
	}

	// =========================================================================
	// Fog of War Model (matching MapRenderer.Fog)
	// =========================================================================

	private static final class Fog {
		final boolean enabled;
		final double spacing;
		final double originX;
		final double originY;
		final Set<Long> visible;
		final Set<Long> explored;

		Fog(Map<String, Object> data, double[] bounds) {
			this.enabled = !data.isEmpty() && !"ALL".equalsIgnoreCase(String.valueOf(data.get("mode")));
			this.spacing = number(data.get("cell_ft"), 5.0);
			if (this.spacing <= 0) {
				throw RpgException.invalidArgument("Visibility cell_ft must be positive.");
			}
			double[] origin = numbers(data.get("origin_ft"), 2);
			this.originX = origin == null ? bounds[0] : origin[0];
			this.originY = origin == null ? bounds[1] : origin[1];
			this.visible = cells(data.getOrDefault("visible_cells", data.get("visible")));
			this.explored = cells(data.getOrDefault("explored_cells", data.get("explored")));
		}

		boolean visible(double x, double y) {
			return !enabled || visible.contains(key(x, y));
		}

		boolean known(double x, double y) {
			return visible(x, y) || explored.contains(key(x, y));
		}

		/** 0 = visible, 1 = explored-not-visible, 2 = unexplored. */
		int cellState(int cx, int cy) {
			long k = cell(cx, cy);
			if (visible.contains(k)) {
				return 0;
			}
			return explored.contains(k) ? 1 : 2;
		}

		long key(double x, double y) {
			return cell((int) Math.floor((x - originX) / spacing), (int) Math.floor((y - originY) / spacing));
		}

		private static Set<Long> cells(Object value) {
			if (!(value instanceof List<?> list)) {
				return Collections.emptySet();
			}
			if (list.size() > 262_144) {
				throw RpgException.invalidArgument("Render a bounded visibility window.");
			}
			Set<Long> result = new LinkedHashSet<>(list.size() * 2);
			for (Object entry : list) {
				double[] pair = numbers(entry, 2);
				if (pair == null || pair[0] != Math.rint(pair[0]) || pair[1] != Math.rint(pair[1])) {
					throw RpgException.invalidArgument("Visibility cells must be integer [column,row] pairs.");
				}
				result.add(cell((int) pair[0], (int) pair[1]));
			}
			return result;
		}

		private static long cell(int x, int y) {
			return ((long) x << 32) | (y & 0xffffffffL);
		}
	}

	// =========================================================================
	// World-to-Canvas Coordinate Frame
	// =========================================================================

	private static final class Frame {
		final double[] bounds;
		final double ppf;
		final double canvasW;
		final double canvasH;
		final boolean parchment;
		final boolean contrast;

		Frame(double[] bounds, double ppf, double canvasW, double canvasH, boolean parchment, boolean contrast) {
			this.bounds = bounds;
			this.ppf = ppf;
			this.canvasW = canvasW;
			this.canvasH = canvasH;
			this.parchment = parchment;
			this.contrast = contrast;
		}

		double px(double wx) {
			return (wx - bounds[0]) * ppf;
		}

		double py(double wy) {
			return (bounds[1] + bounds[3] - wy) * ppf;
		}

		PathData worldLine(double x0, double y0, double x1, double y1) {
			return PathData.builder().moveTo(px(x0), py(y0)).lineTo(px(x1), py(y1)).build();
		}

		PathData worldRect(double wx, double wy, double ww, double wh) {
			return PathData.rect(px(wx), py(wy + wh), ww * ppf, wh * ppf);
		}

		PathData worldCircle(double wx, double wy, double rFt) {
			return PathData.circle(px(wx), py(wy), rFt * ppf);
		}

		PathData worldEllipse(double wx, double wy, double rxFt, double ryFt) {
			return PathData.ellipse(px(wx), py(wy), rxFt * ppf, ryFt * ppf);
		}
	}
}
