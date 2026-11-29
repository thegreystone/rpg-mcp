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

import se.hirt.mcp.rpg.maps.carto.DrawingList.Fill;
import se.hirt.mcp.rpg.maps.carto.DrawingList.PathData;
import se.hirt.mcp.rpg.maps.carto.DrawingList.Primitive;
import se.hirt.mcp.rpg.maps.carto.DrawingList.Stroke;
import se.hirt.mcp.rpg.maps.carto.DrawingList.SymbolDef;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Built-in {@code atlas-1} overland palette, reusable terrain stamps, ringed place markers and
 * curated classic D&D landmark pictograms, all constructed strictly from {@link Fill} and
 * {@link Stroke} primitives.
 */
public final class CartoSymbols {

	// Core atlas-1 overland palette (warm parchment-sage fantasy atlas)
	public static final int INK = 0x2B241C;
	public static final int HALO = 0xFAF6EB;
	public static final int LAND_BASE = 0xDDDDB9;
	public static final int FOREST_FLOOR = 0xB9CA94;
	public static final int SEA_BASE = 0x76AFC4;
	public static final int SEA_DEEP = 0x67A1B8;
	public static final int SHORE_BAND = 0xE7F4F6;
	public static final int WAVE_INK = 0x3D748E;
	public static final int RIVER_BLUE = 0x3A7FA8;
	public static final int RIVER_LIGHT = 0x7EBAD4;
	public static final int WATER_LABEL = 0x1B506E;

	// Varied woodland greens (sunlit NW, mid canopy, deep SE shadow)
	public static final int TREE_OAK_LIGHT = 0x6AA36A;
	public static final int TREE_OAK_MID = 0x4E8A58;
	public static final int TREE_OAK_SHADE = 0x356942;
	public static final int TREE_PINE_LIGHT = 0x4E8861;
	public static final int TREE_PINE_MID = 0x3B724E;
	public static final int TREE_PINE_SHADE = 0x295439;
	public static final int TREE_WARM_MID = 0x669658;
	public static final int TREE_WARM_SHADE = 0x47733E;
	public static final int TREE_INK = 0x223E29;
	public static final int TRUNK_INK = 0x4E3926;
	public static final int FOREST_LABEL = 0x1C4529;

	public static final int MARSH_FILL = 0xB3CBA4;
	public static final int MARSH_POOL = 0x86B5B8;
	public static final int MARSH_INK = 0x3D6247;
	public static final int MOOR_INK = 0x6A5839;
	public static final int GRASS_INK = 0x768A4A;

	public static final int HILL_FILL = 0xDFC47B;
	public static final int HILL_LIGHT = 0xEBD698;
	public static final int HILL_SHADE = 0xBF9E52;
	public static final int HILL_INK = 0x564328;

	public static final int PEAK_LIGHT = 0xEFEAE0;
	public static final int PEAK_MID = 0xCEC7B8;
	public static final int PEAK_SHADE = 0x9B9486;
	public static final int PEAK_INK = 0x2B251F;

	// Biome & glacial tokens (desert dunes, arctic tundra, snow-dusted pines, glacier crevasses)
	public static final int DUNE_LIGHT = 0xF3E4B8;
	public static final int DUNE_SHADE = 0xCEAE69;
	public static final int DUNE_INK = 0x8F6832;
	public static final int SNOW_CAP = 0xF3F7F9;
	public static final int TUNDRA_INK = 0x62736C;
	public static final int ICE_SHADE = 0xA8C8DB;
	public static final int ICE_CREVASSE = 0x4E7C99;
	public static final int PALM_GREEN = 0x458A4D;
	public static final int PALM_DARK = 0x285B33;
	public static final int JUNGLE_LIGHT = 0x55A854;
	public static final int JUNGLE_MID = 0x2E7D44;
	public static final int JUNGLE_SHADE = 0x1B522D;
	public static final int ACACIA_LIGHT = 0x8EA353;
	public static final int ACACIA_MID = 0x69823C;
	public static final int ACACIA_SHADE = 0x475E28;
	public static final int SAVANNAH_INK = 0x997932;
	public static final int STEPPE_INK = 0x7C7A3D;
	public static final int MESA_TOP = 0xE8B888;
	public static final int MESA_FACE = 0xC9784E;
	public static final int MESA_SHADE = 0x9B4F2E;
	public static final int MESA_INK = 0x572D1A;
	public static final int ASH_ROCK_LIGHT = 0x827C75;
	public static final int ASH_ROCK_DARK = 0x4E4946;
	public static final int ASH_EMBER = 0xC44925;
	public static final int VOLCANO_ASH = 0x6B6460;

	// Landmark material tokens (shared with future custom pictograms)
	public static final int STONE_LIGHT = 0xDDD6C4;
	public static final int STONE_MID = 0xB3AA98;
	public static final int STONE_DARK = 0x767066;
	public static final int OBSIDIAN = 0x454048;
	public static final int OBSIDIAN_LIGHT = 0x6A6370;
	public static final int ROOF_SLATE = 0x5B6E7D;
	public static final int ROOF_TILE = 0xB35638;
	public static final int TIMBER = 0x8E643B;
	public static final int TIMBER_DARK = 0x5E4025;
	public static final int CANVAS = 0xF3E7C8;
	public static final int CANVAS_SHADE = 0xD2C19A;
	public static final int GOLD = 0xE4B645;
	public static final int FLAME = 0xDF6A26;
	public static final int CRIMSON = 0xB52922;
	public static final int ARCANE = 0x6B58B8;
	public static final int ARCANE_GLOW = 0xB4A9EE;
	public static final int SCORCH = 0x63574A;

	public static final int ROAD_RED = 0xB12B21;
	public static final int ROAD_CASING = 0xF0E6CA;
	public static final int ROAD_LABEL = 0x6D361C;
	public static final int REGION_LABEL = 0x7A2C1D;
	public static final int FRAME_BAND = 0xEAE0C4;
	public static final int CARTOUCHE_BG = 0xF3EBD2;
	public static final int SUBTITLE_INK = 0x574832;

	// Celestial navy & burnished brass compass palette
	public static final int COMPASS_NAVY = 0x183144;
	public static final int COMPASS_NAVY_DEEP = 0x0E1F2D;
	public static final int COMPASS_GOLD_LIGHT = 0xF6D97E;
	public static final int COMPASS_GOLD_MID = 0xDCA83E;
	public static final int COMPASS_BRONZE = 0x946A22;
	public static final int COMPASS_BRONZE_DARK = 0x573D14;

	private static final Map<String, SymbolDef> OVERLAND = buildOverland();

	private CartoSymbols() {
	}

	public static Map<String, SymbolDef> overland() {
		return OVERLAND;
	}

	private static Map<String, SymbolDef> buildOverland() {
		Map<String, SymbolDef> m = new LinkedHashMap<>();
		// Inkarnate-style overlapping tree brush variants
		put(m, treeOak());
		put(m, treeOakWarm());
		put(m, treePine());
		put(m, treePineSnow());
		// Varied ochre hills
		put(m, hillBroad());
		put(m, hillTwin());
		put(m, hillSmall());
		// Varied craggy mountain peaks
		put(m, peakTall());
		put(m, peakTwin());
		put(m, peakSpire());
		put(m, peakSmall());
		// Ground, biome & water textures
		put(m, marshReed());
		put(m, marshPool());
		put(m, moorTuft());
		put(m, grassTick());
		put(m, seaWave());
		put(m, duneBroad());
		put(m, duneSmall());
		put(m, treeJungle());
		put(m, treeJungleBroad());
		put(m, treePalm());
		put(m, treeAcacia());
		put(m, savannahGrass());
		put(m, steppeGrass());
		put(m, mesaBroad());
		put(m, mesaSpire());
		put(m, badlandsCrack());
		put(m, ashCrag());
		put(m, ashFissure());
		put(m, tundraTuft());
		put(m, snowDrift());
		put(m, iceCrevasse());
		// Ringed place dots (rank hierarchy)
		put(m, placeCityDot());
		put(m, placeTownDot());
		put(m, placeSiteDot());
		// 21 classic D&D landmark motifs
		put(m, iconAltar());
		put(m, iconObelisk());
		put(m, iconRuin());
		put(m, iconTower());
		put(m, iconCave());
		put(m, iconShrine());
		put(m, iconStandingStones());
		put(m, iconBarrow());
		put(m, iconKeep());
		put(m, iconAbbey());
		put(m, iconLighthouse());
		put(m, iconShipwreck());
		put(m, iconPortal());
		put(m, iconCamp());
		put(m, iconStatue());
		put(m, iconCrater());
		put(m, iconInn());
		put(m, iconVolcano());
		put(m, iconOasis());
		put(m, iconMine());
		put(m, iconPort());
		// Cartographic ornaments
		put(m, compassOrnate());
		// Plan-view settlement & site architectural stamps
		put(m, planCrown());
		put(m, planCrownSmall());
		put(m, wallTower());
		put(m, wallGate());
		return Collections.unmodifiableMap(m);
	}

	private static void put(Map<String, SymbolDef> m, SymbolDef def) {
		m.put(def.id(), def);
	}

	// =========================================================================
	// Terrain & Settlement Base Stamps
	// =========================================================================

	private static SymbolDef treeOak() {
		PathData shadow = PathData.ellipse(1.6, 3.8, 4.6, 1.8);
		PathData trunk = PathData.builder().moveTo(-0.7, 0.8).lineTo(-1.0, 4.0).lineTo(1.0, 4.0).lineTo(0.7, 0.8)
				.close().build();
		PathData crown = PathData.builder().moveTo(-4.8, 0.2).quadTo(-5.8, -3.2, -3.0, -4.6)
				.quadTo(-1.4, -7.2, 1.4, -6.4).quadTo(4.6, -5.6, 5.2, -2.4).quadTo(5.8, 0.6, 3.0, 1.4)
				.quadTo(0.2, 2.2, -2.4, 1.4).quadTo(-4.6, 1.2, -4.8, 0.2).close().build();
		PathData shade = PathData.builder().moveTo(1.2, -5.8).quadTo(4.5, -5.2, 5.0, -2.2).quadTo(5.4, 0.4, 2.8, 1.2)
				.quadTo(0.0, 1.8, -2.2, 1.0).quadTo(1.0, 0.2, 1.8, -2.0).quadTo(2.4, -4.0, 1.2, -5.8).close().build();
		PathData highlight = PathData.builder().moveTo(-3.2, -3.2).quadTo(-1.4, -5.2, 0.6, -4.6).build();
		return new SymbolDef("tree-oak",
				List.of(new Fill(shadow, INK, 0.20, false), new Fill(trunk, TRUNK_INK, 1.0, false),
						new Fill(crown, TREE_OAK_MID, 1.0, false), new Fill(shade, TREE_OAK_SHADE, 0.85, false),
						new Stroke(highlight, TREE_OAK_LIGHT, 0.85, 0.9), new Stroke(crown, TREE_INK, 0.95, 0.72)));
	}

	private static SymbolDef treeOakWarm() {
		PathData shadow = PathData.ellipse(1.5, 3.6, 4.2, 1.6);
		PathData trunk = PathData.builder().moveTo(-0.6, 0.6).lineTo(-0.8, 3.6).lineTo(0.8, 3.6).lineTo(0.6, 0.6)
				.close().build();
		PathData crown = PathData.builder().moveTo(-4.4, 0.0).quadTo(-5.0, -2.8, -2.4, -4.2)
				.quadTo(0.2, -6.2, 2.8, -4.2).quadTo(5.2, -2.6, 4.4, 0.4).quadTo(2.0, 1.8, -0.6, 1.4)
				.quadTo(-3.6, 1.6, -4.4, 0.0).close().build();
		PathData shade = PathData.builder().moveTo(1.6, -4.4).quadTo(4.8, -2.8, 4.2, 0.2).quadTo(1.8, 1.5, -0.6, 1.2)
				.quadTo(1.6, -0.2, 1.8, -2.2).close().build();
		return new SymbolDef("tree-warm",
				List.of(new Fill(shadow, INK, 0.18, false), new Fill(trunk, TRUNK_INK, 1.0, false),
						new Fill(crown, TREE_WARM_MID, 1.0, false), new Fill(shade, TREE_WARM_SHADE, 0.82, false),
						new Stroke(crown, TREE_INK, 0.95, 0.7)));
	}

	private static SymbolDef treePine() {
		PathData shadow = PathData.ellipse(1.4, 4.0, 3.6, 1.4);
		PathData trunk = PathData.builder().moveTo(-0.6, 1.8).lineTo(-0.8, 4.2).lineTo(0.8, 4.2).lineTo(0.6, 1.8)
				.close().build();
		PathData body = PathData.builder().moveTo(0.0, -7.8).lineTo(2.4, -3.8).lineTo(1.4, -3.6).lineTo(3.8, -0.4)
				.lineTo(2.2, -0.2).lineTo(4.4, 2.4).quadTo(0.0, 3.2, -4.4, 2.4).lineTo(-2.2, -0.2).lineTo(-3.8, -0.4)
				.lineTo(-1.4, -3.6).lineTo(-2.4, -3.8).close().build();
		PathData shade = PathData.builder().moveTo(0.0, -7.8).lineTo(2.4, -3.8).lineTo(1.4, -3.6).lineTo(3.8, -0.4)
				.lineTo(2.2, -0.2).lineTo(4.4, 2.4).quadTo(2.0, 2.8, 0.0, 2.8).close().build();
		return new SymbolDef("tree-pine",
				List.of(new Fill(shadow, INK, 0.20, false), new Fill(trunk, TRUNK_INK, 1.0, false),
						new Fill(body, TREE_PINE_LIGHT, 1.0, false), new Fill(shade, TREE_PINE_SHADE, 0.78, false),
						new Stroke(body, TREE_INK, 0.95, 0.68)));
	}

	private static SymbolDef treePineSnow() {
		PathData shadow = PathData.ellipse(1.4, 4.0, 3.6, 1.4);
		PathData trunk = PathData.builder().moveTo(-0.6, 1.8).lineTo(-0.8, 4.2).lineTo(0.8, 4.2).lineTo(0.6, 1.8)
				.close().build();
		PathData body = PathData.builder().moveTo(0.0, -7.8).lineTo(2.4, -3.8).lineTo(1.4, -3.6).lineTo(3.8, -0.4)
				.lineTo(2.2, -0.2).lineTo(4.4, 2.4).quadTo(0.0, 3.2, -4.4, 2.4).lineTo(-2.2, -0.2).lineTo(-3.8, -0.4)
				.lineTo(-1.4, -3.6).lineTo(-2.4, -3.8).close().build();
		PathData shade = PathData.builder().moveTo(0.0, -7.8).lineTo(2.4, -3.8).lineTo(1.4, -3.6).lineTo(3.8, -0.4)
				.lineTo(2.2, -0.2).lineTo(4.4, 2.4).quadTo(2.0, 2.8, 0.0, 2.8).close().build();
		PathData snowTop = PathData.builder().moveTo(0.0, -7.8).lineTo(2.0, -4.4).quadTo(0.0, -3.6, -2.0, -4.4).close()
				.build();
		PathData snowMid = PathData.builder().moveTo(-2.8, -1.6).quadTo(0.0, -2.6, 2.6, -1.6)
				.quadTo(0.2, -0.6, -2.8, -1.6).close().build();
		return new SymbolDef("tree-pine-snow",
				List.of(new Fill(shadow, ICE_CREVASSE, 0.22, false), new Fill(trunk, TRUNK_INK, 1.0, false),
						new Fill(body, TREE_PINE_MID, 1.0, false), new Fill(shade, TREE_PINE_SHADE, 0.72, false),
						new Fill(snowTop, SNOW_CAP, 0.94, false), new Fill(snowMid, SNOW_CAP, 0.85, false),
						new Stroke(body, TREE_INK, 0.9, 0.65)));
	}

	private static SymbolDef hillBroad() {
		PathData base = PathData.builder().moveTo(-12.5, 4.2).quadTo(-6.8, -5.8, -0.4, -5.6)
				.quadTo(6.2, -5.2, 12.5, 4.2).quadTo(0.0, 5.6, -12.5, 4.2).close().build();
		PathData light = PathData.builder().moveTo(-11.2, 3.6).quadTo(-6.2, -4.8, -0.6, -5.0)
				.quadTo(-1.8, 0.2, -3.5, 4.0).close().build();
		PathData shade = PathData.builder().moveTo(0.8, -5.0).quadTo(6.5, -4.2, 11.8, 3.8).quadTo(5.6, 4.6, 1.4, 4.0)
				.quadTo(2.0, -0.6, 0.8, -5.0).close().build();
		PathData ridge = PathData.builder().moveTo(-12.5, 4.2).quadTo(-6.8, -5.8, -0.4, -5.6)
				.quadTo(6.2, -5.2, 12.5, 4.2).build();
		PathData hatch = PathData.builder().moveTo(1.8, -3.8).quadTo(3.4, -0.6, 4.2, 3.2).moveTo(4.6, -2.6)
				.quadTo(6.2, 0.2, 7.0, 3.4).moveTo(7.4, -0.8).quadTo(8.8, 1.2, 9.6, 3.5).moveTo(-4.8, 2.2)
				.quadTo(-1.0, 1.4, 2.6, 2.4).build();
		return new SymbolDef("hill-broad",
				List.of(new Fill(base, HILL_FILL, 0.96, false), new Fill(light, HILL_LIGHT, 0.55, false),
						new Fill(shade, HILL_SHADE, 0.65, false), new Stroke(hatch, HILL_INK, 0.72, 0.58),
						new Stroke(ridge, HILL_INK, 0.95, 0.92)));
	}

	private static SymbolDef hillTwin() {
		PathData base = PathData.builder().moveTo(-13.0, 3.6).quadTo(-8.2, -3.6, -3.8, -2.8)
				.quadTo(-1.0, -2.2, 0.8, -4.4).quadTo(5.6, -5.6, 11.5, 3.6).quadTo(0.0, 4.8, -13.0, 3.6).close()
				.build();
		PathData shade = PathData.builder().moveTo(2.4, -4.6).quadTo(6.6, -3.8, 11.0, 3.4).quadTo(5.2, 4.0, 2.0, 3.2)
				.close().build();
		PathData ridge = PathData.builder().moveTo(-13.0, 3.6).quadTo(-8.2, -3.6, -3.8, -2.8)
				.quadTo(-1.0, -2.2, 0.8, -4.4).quadTo(5.6, -5.6, 11.5, 3.6).build();
		PathData hatch = PathData.builder().moveTo(-4.6, -2.0).lineTo(-3.2, 2.6).moveTo(3.4, -3.4).lineTo(5.2, 2.8)
				.moveTo(6.2, -1.6).lineTo(7.8, 3.0).build();
		return new SymbolDef("hill-twin",
				List.of(new Fill(base, HILL_FILL, 0.95, false), new Fill(shade, HILL_SHADE, 0.62, false),
						new Stroke(hatch, HILL_INK, 0.72, 0.55), new Stroke(ridge, HILL_INK, 0.92, 0.88)));
	}

	private static SymbolDef hillSmall() {
		PathData base = PathData.builder().moveTo(-7.2, 2.6).quadTo(-3.6, -3.4, 0.2, -3.2).quadTo(3.8, -3.0, 7.2, 2.6)
				.quadTo(0.0, 3.4, -7.2, 2.6).close().build();
		PathData shade = PathData.builder().moveTo(1.2, -2.8).quadTo(4.4, -2.2, 6.8, 2.4).quadTo(3.2, 2.8, 1.2, 2.2)
				.close().build();
		PathData ridge = PathData.builder().moveTo(-7.2, 2.6).quadTo(-3.6, -3.4, 0.2, -3.2).quadTo(3.8, -3.0, 7.2, 2.6)
				.build();
		PathData hatch = PathData.builder().moveTo(2.0, -1.8).lineTo(3.2, 1.8).moveTo(4.0, -0.6).lineTo(4.8, 1.9)
				.build();
		return new SymbolDef("hill-small",
				List.of(new Fill(base, HILL_FILL, 0.92, false), new Fill(shade, HILL_SHADE, 0.6, false),
						new Stroke(hatch, HILL_INK, 0.7, 0.55), new Stroke(ridge, HILL_INK, 0.9, 0.85)));
	}

	private static SymbolDef peakTall() {
		PathData light = PathData.builder().moveTo(-16.5, 8.2).lineTo(-10.0, 1.2).lineTo(-6.2, -3.4).lineTo(-1.2, -13.8)
				.lineTo(0.4, -6.2).lineTo(-1.4, 0.6).lineTo(-0.4, 8.2).close().build();
		PathData shade = PathData.builder().moveTo(-1.2, -13.8).lineTo(3.2, -6.6).lineTo(6.6, -9.8).lineTo(11.0, -1.0)
				.lineTo(16.8, 8.2).lineTo(-0.4, 8.2).lineTo(-1.4, 0.6).lineTo(0.4, -6.2).close().build();
		PathData snow = PathData.builder().moveTo(-1.2, -13.8).lineTo(1.6, -9.2).lineTo(0.1, -7.4).lineTo(-3.6, -8.8)
				.close().build();
		PathData outline = PathData.builder().moveTo(-16.5, 8.2).lineTo(-10.0, 1.2).lineTo(-6.2, -3.4)
				.lineTo(-1.2, -13.8).lineTo(3.2, -6.6).lineTo(6.6, -9.8).lineTo(11.0, -1.0).lineTo(16.8, 8.2)
				.moveTo(-1.2, -13.8).lineTo(0.4, -6.2).lineTo(-1.4, 0.6).lineTo(-0.4, 8.2).moveTo(6.6, -9.8)
				.lineTo(7.4, -2.0).lineTo(9.0, 7.8).build();
		PathData hatch = PathData.builder().moveTo(1.4, -4.4).lineTo(4.6, 6.2).moveTo(3.6, -4.8).lineTo(6.8, 6.5)
				.moveTo(8.6, -3.0).lineTo(12.2, 6.6).moveTo(10.8, 0.2).lineTo(14.0, 6.8).moveTo(-6.2, -3.4)
				.lineTo(-7.8, 4.4).build();
		return new SymbolDef("peak-tall",
				List.of(new Fill(light, PEAK_LIGHT, 1.0, false), new Fill(shade, PEAK_SHADE, 0.96, false),
						new Fill(snow, HALO, 0.75, false), new Stroke(hatch, PEAK_INK, 0.65, 0.58),
						new Stroke(outline, PEAK_INK, 1.0, 1.05)));
	}

	private static SymbolDef peakTwin() {
		PathData light = PathData.builder().moveTo(-14.0, 6.8).lineTo(-8.2, -1.4).lineTo(-4.8, -9.6).lineTo(-2.6, -2.2)
				.lineTo(-3.6, 6.8).close().build();
		PathData mid = PathData.builder().moveTo(-4.8, -9.6).lineTo(-0.4, -3.4).lineTo(4.2, -11.2).lineTo(5.0, -2.8)
				.lineTo(4.0, 6.8).lineTo(-3.6, 6.8).lineTo(-2.6, -2.2).close().build();
		PathData shade = PathData.builder().moveTo(4.2, -11.2).lineTo(9.0, -2.0).lineTo(14.5, 6.8).lineTo(4.0, 6.8)
				.lineTo(5.0, -2.8).close().build();
		PathData outline = PathData.builder().moveTo(-14.0, 6.8).lineTo(-8.2, -1.4).lineTo(-4.8, -9.6)
				.lineTo(-0.4, -3.4).lineTo(4.2, -11.2).lineTo(9.0, -2.0).lineTo(14.5, 6.8).moveTo(-4.8, -9.6)
				.lineTo(-2.6, -2.2).lineTo(-3.6, 6.8).moveTo(4.2, -11.2).lineTo(5.0, -2.8).lineTo(4.0, 6.8).build();
		PathData hatch = PathData.builder().moveTo(-2.0, -2.8).lineTo(0.2, 5.4).moveTo(6.2, -5.2).lineTo(9.2, 5.4)
				.moveTo(8.4, -1.4).lineTo(11.6, 5.6).build();
		return new SymbolDef("peak-twin",
				List.of(new Fill(light, PEAK_LIGHT, 1.0, false), new Fill(mid, PEAK_MID, 0.96, false),
						new Fill(shade, PEAK_SHADE, 0.96, false), new Stroke(hatch, PEAK_INK, 0.65, 0.55),
						new Stroke(outline, PEAK_INK, 1.0, 0.98)));
	}

	private static SymbolDef peakSpire() {
		PathData light = PathData.builder().moveTo(-11.0, 6.2).lineTo(-5.4, -2.4).lineTo(-0.6, -11.8).lineTo(0.2, -3.2)
				.lineTo(-1.0, 6.2).close().build();
		PathData shade = PathData.builder().moveTo(-0.6, -11.8).lineTo(4.6, -2.6).lineTo(11.2, 6.2).lineTo(-1.0, 6.2)
				.lineTo(0.2, -3.2).close().build();
		PathData outline = PathData.builder().moveTo(-11.0, 6.2).lineTo(-5.4, -2.4).lineTo(-0.6, -11.8)
				.lineTo(4.6, -2.6).lineTo(11.2, 6.2).moveTo(-0.6, -11.8).lineTo(0.2, -3.2).lineTo(-1.0, 6.2).build();
		PathData hatch = PathData.builder().moveTo(1.6, -4.8).lineTo(4.4, 4.8).moveTo(4.2, -1.8).lineTo(7.4, 5.0)
				.build();
		return new SymbolDef("peak-spire",
				List.of(new Fill(light, PEAK_LIGHT, 1.0, false), new Fill(shade, PEAK_SHADE, 0.96, false),
						new Stroke(hatch, PEAK_INK, 0.65, 0.55), new Stroke(outline, PEAK_INK, 1.0, 0.95)));
	}

	private static SymbolDef peakSmall() {
		PathData light = PathData.builder().moveTo(-8.2, 4.4).lineTo(-3.6, -1.6).lineTo(-0.4, -7.0).lineTo(0.0, 4.4)
				.close().build();
		PathData shade = PathData.builder().moveTo(-0.4, -7.0).lineTo(3.8, -1.0).lineTo(8.4, 4.4).lineTo(0.0, 4.4)
				.close().build();
		PathData outline = PathData.builder().moveTo(-8.2, 4.4).lineTo(-3.6, -1.6).lineTo(-0.4, -7.0).lineTo(3.8, -1.0)
				.lineTo(8.4, 4.4).moveTo(-0.4, -7.0).lineTo(0.0, 4.4).build();
		PathData hatch = PathData.builder().moveTo(1.4, -2.6).lineTo(3.6, 3.4).moveTo(3.8, -0.2).lineTo(5.6, 3.5)
				.build();
		return new SymbolDef("peak-small",
				List.of(new Fill(light, PEAK_LIGHT, 1.0, false), new Fill(shade, PEAK_SHADE, 0.94, false),
						new Stroke(hatch, PEAK_INK, 0.62, 0.52), new Stroke(outline, PEAK_INK, 0.98, 0.9)));
	}

	private static SymbolDef marshReed() {
		PathData p = PathData.builder().moveTo(-5.2, 2.0).lineTo(5.2, 2.0).moveTo(-3.0, 2.0)
				.quadTo(-3.6, -0.4, -4.2, -2.4).moveTo(-1.0, 2.0).lineTo(-1.2, -3.8).moveTo(1.2, 2.0)
				.quadTo(1.4, -1.0, 1.8, -4.4).moveTo(3.2, 2.0).quadTo(3.8, 0.0, 4.2, -2.0).build();
		return new SymbolDef("reed", List.of(new Stroke(p, MARSH_INK, 0.9, 0.72)));
	}

	private static SymbolDef marshPool() {
		PathData p = PathData.ellipse(0.0, 0.0, 7.5, 2.2);
		PathData ripple = PathData.builder().moveTo(-4.8, 0.4).lineTo(3.8, 0.4).build();
		return new SymbolDef("marsh-pool",
				List.of(new Fill(p, MARSH_POOL, 0.65, false), new Stroke(ripple, WAVE_INK, 0.45, 0.6)));
	}

	private static SymbolDef moorTuft() {
		PathData p = PathData.builder().moveTo(-4.0, 1.4).quadTo(-2.2, -3.2, -0.4, 1.4).quadTo(1.2, -2.6, 2.6, 1.4)
				.quadTo(3.6, -1.6, 4.4, 1.4).build();
		return new SymbolDef("tuft", List.of(new Stroke(p, MOOR_INK, 0.82, 0.65)));
	}

	private static SymbolDef grassTick() {
		PathData p = PathData.builder().moveTo(-2.8, 1.0).quadTo(-1.5, -2.2, -0.2, 1.0).quadTo(1.2, -2.4, 2.6, 1.0)
				.build();
		return new SymbolDef("grass", List.of(new Stroke(p, GRASS_INK, 0.72, 0.6)));
	}

	private static SymbolDef seaWave() {
		PathData p = PathData.builder().moveTo(-8.5, 0.2).quadTo(-4.2, -1.8, 0.0, 0.0).quadTo(4.2, 1.8, 8.5, -0.2)
				.build();
		return new SymbolDef("wave", List.of(new Stroke(p, WAVE_INK, 0.55, 0.72)));
	}

	private static SymbolDef duneBroad() {
		PathData body = PathData.builder().moveTo(-13.2, 3.0).quadTo(-5.8, -4.2, 1.4, -3.4).quadTo(7.4, -2.6, 13.0, 3.0)
				.quadTo(2.4, 1.4, -1.4, 3.2).quadTo(-7.8, 3.8, -13.2, 3.0).close().build();
		PathData shade = PathData.builder().moveTo(1.2, -3.4).quadTo(7.4, -2.6, 13.0, 3.0).quadTo(5.6, 1.8, 0.2, 2.8)
				.quadTo(2.2, -0.6, 1.2, -3.4).close().build();
		PathData crest = PathData.builder().moveTo(-13.2, 3.0).quadTo(-5.8, -4.2, 1.4, -3.4)
				.quadTo(7.4, -2.6, 13.0, 3.0).moveTo(1.2, -3.2).quadTo(2.4, -0.4, 0.2, 2.8).build();
		PathData ripples = PathData.builder().moveTo(3.4, -1.4).quadTo(6.0, -0.2, 7.6, 1.6).moveTo(6.2, -0.2)
				.quadTo(8.2, 0.8, 9.8, 2.0).moveTo(-7.8, 1.4).quadTo(-4.8, 0.2, -2.2, 1.2).build();
		return new SymbolDef("dune-broad",
				List.of(new Fill(body, DUNE_LIGHT, 0.88, false), new Fill(shade, DUNE_SHADE, 0.76, false),
						new Stroke(ripples, DUNE_INK, 0.52, 0.52), new Stroke(crest, DUNE_INK, 0.85, 0.78)));
	}

	private static SymbolDef duneSmall() {
		PathData body = PathData.builder().moveTo(-8.0, 2.0).quadTo(-3.2, -2.8, 1.2, -2.2).quadTo(4.8, -1.6, 8.2, 2.0)
				.quadTo(1.4, 1.2, -8.0, 2.0).close().build();
		PathData shade = PathData.builder().moveTo(1.0, -2.2).quadTo(4.8, -1.6, 8.2, 2.0).quadTo(3.6, 1.4, 0.6, 1.8)
				.close().build();
		PathData crest = PathData.builder().moveTo(-8.0, 2.0).quadTo(-3.2, -2.8, 1.2, -2.2).quadTo(4.8, -1.6, 8.2, 2.0)
				.build();
		return new SymbolDef("dune-small", List.of(new Fill(body, DUNE_LIGHT, 0.84, false),
				new Fill(shade, DUNE_SHADE, 0.70, false), new Stroke(crest, DUNE_INK, 0.80, 0.70)));
	}

	private static SymbolDef treeJungle() {
		PathData shadow = PathData.ellipse(1.6, 4.0, 5.2, 1.9);
		PathData trunk = PathData.builder().moveTo(-0.8, 0.8).lineTo(-1.3, 4.2).lineTo(1.3, 4.2).lineTo(0.8, 0.8)
				.close().build();
		PathData lower = PathData.builder().moveTo(-5.6, 0.6).quadTo(-6.2, -2.4, -3.4, -3.4)
				.quadTo(0.0, -4.4, 3.6, -3.4).quadTo(6.4, -2.2, 5.6, 0.8).quadTo(2.4, 2.2, -0.4, 1.8)
				.quadTo(-3.6, 2.2, -5.6, 0.6).close().build();
		PathData upper = PathData.builder().moveTo(-4.4, -2.2).quadTo(-5.0, -5.4, -2.0, -6.6)
				.quadTo(0.6, -7.8, 3.2, -5.8).quadTo(5.2, -4.2, 4.2, -1.8).quadTo(1.4, -0.6, -1.4, -1.0)
				.quadTo(-3.6, -1.0, -4.4, -2.2).close().build();
		PathData shade = PathData.builder().moveTo(1.4, -6.2).quadTo(4.8, -4.6, 5.4, -1.2).quadTo(5.8, 1.0, 2.4, 1.8)
				.quadTo(-0.4, 2.0, -2.4, 1.4).quadTo(1.2, 0.2, 2.0, -2.2).quadTo(2.6, -4.2, 1.4, -6.2).close().build();
		PathData highlight = PathData.builder().moveTo(-3.0, -4.6).quadTo(-0.8, -6.4, 1.4, -5.4).moveTo(-4.0, -1.4)
				.quadTo(-2.2, -2.6, -0.4, -2.2).build();
		return new SymbolDef("tree-jungle",
				List.of(new Fill(shadow, INK, 0.24, false), new Fill(trunk, TRUNK_INK, 1.0, false),
						new Fill(lower, JUNGLE_MID, 1.0, false), new Fill(upper, JUNGLE_MID, 1.0, false),
						new Fill(shade, JUNGLE_SHADE, 0.82, false), new Stroke(highlight, JUNGLE_LIGHT, 0.9, 0.9),
						new Stroke(lower, TREE_INK, 0.92, 0.68), new Stroke(upper, TREE_INK, 0.95, 0.70)));
	}

	private static SymbolDef treeJungleBroad() {
		PathData shadow = PathData.ellipse(1.8, 4.2, 5.8, 2.0);
		PathData trunk = PathData.builder().moveTo(-1.0, 0.6).lineTo(-1.6, 4.4).lineTo(1.6, 4.4).lineTo(1.0, 0.6)
				.close().build();
		PathData crown = PathData.builder().moveTo(-6.2, -1.0).quadTo(-6.6, -4.8, -3.2, -6.2)
				.quadTo(0.2, -7.8, 3.8, -6.0).quadTo(6.8, -4.4, 6.2, -0.8).quadTo(5.4, 1.4, 2.2, 1.8)
				.quadTo(-0.4, 2.2, -3.0, 1.6).quadTo(-5.8, 1.2, -6.2, -1.0).close().build();
		PathData shade = PathData.builder().moveTo(1.6, -6.4).quadTo(6.4, -4.6, 6.0, -0.8).quadTo(5.2, 1.4, 2.0, 1.8)
				.quadTo(-0.8, 2.0, -2.4, 1.4).quadTo(1.8, 0.2, 2.6, -2.4).close().build();
		PathData tuft = PathData.builder().moveTo(-4.4, -3.4).quadTo(-2.4, -5.6, 0.0, -5.2).quadTo(1.8, -5.0, 2.8, -3.8)
				.build();
		return new SymbolDef("tree-jungle-broad",
				List.of(new Fill(shadow, INK, 0.24, false), new Fill(trunk, TRUNK_INK, 1.0, false),
						new Fill(crown, JUNGLE_MID, 1.0, false), new Fill(shade, JUNGLE_SHADE, 0.84, false),
						new Stroke(tuft, JUNGLE_LIGHT, 0.88, 0.95), new Stroke(crown, TREE_INK, 0.95, 0.72)));
	}

	private static SymbolDef treePalm() {
		PathData shadow = PathData.ellipse(1.8, 4.2, 4.0, 1.4);
		PathData trunk = PathData.builder().moveTo(-0.4, 4.2).quadTo(-1.4, 0.4, 0.4, -4.6).build();
		PathData fronds = PathData.builder().moveTo(0.4, -4.6).quadTo(-3.4, -7.6, -5.8, -4.2).moveTo(0.4, -4.6)
				.quadTo(-4.0, -4.6, -5.2, -1.2).moveTo(0.4, -4.6).quadTo(0.2, -8.8, -2.4, -7.8).moveTo(0.4, -4.6)
				.quadTo(3.8, -8.0, 6.0, -4.6).moveTo(0.4, -4.6).quadTo(4.4, -4.4, 5.4, -1.0).build();
		PathData frondsHi = PathData.builder().moveTo(0.4, -4.6).quadTo(-2.8, -7.2, -4.8, -4.6).moveTo(0.4, -4.6)
				.quadTo(3.2, -7.4, 5.0, -5.0).build();
		return new SymbolDef("tree-palm",
				List.of(new Fill(shadow, INK, 0.20, false), new Stroke(trunk, TIMBER_DARK, 1.0, 1.5),
						new Stroke(fronds, PALM_DARK, 1.0, 1.75), new Stroke(frondsHi, JUNGLE_LIGHT, 0.95, 0.95)));
	}

	private static SymbolDef treeAcacia() {
		PathData shadow = PathData.ellipse(1.2, 4.0, 6.2, 1.6);
		PathData trunk = PathData.builder().moveTo(-0.4, 4.0).lineTo(-0.3, 0.2).lineTo(-3.2, -2.6).moveTo(-0.3, 0.4)
				.lineTo(2.8, -2.4).moveTo(0.2, 4.0).lineTo(0.3, 0.6).build();
		PathData canopy = PathData.builder().moveTo(-7.6, -2.2).quadTo(-8.0, -4.8, -4.0, -5.4)
				.quadTo(0.0, -6.2, 4.2, -5.4).quadTo(8.0, -4.6, 7.6, -2.2).quadTo(4.0, -1.4, 0.0, -1.8)
				.quadTo(-4.0, -1.4, -7.6, -2.2).close().build();
		PathData shade = PathData.builder().moveTo(0.8, -5.4).quadTo(7.4, -4.6, 7.2, -2.2).quadTo(3.6, -1.6, -0.4, -2.0)
				.close().build();
		PathData hi = PathData.builder().moveTo(-5.8, -4.0).quadTo(-1.8, -5.2, 2.2, -4.6).build();
		return new SymbolDef("tree-acacia",
				List.of(new Fill(shadow, INK, 0.20, false), new Stroke(trunk, TRUNK_INK, 0.98, 1.05),
						new Fill(canopy, ACACIA_MID, 1.0, false), new Fill(shade, ACACIA_SHADE, 0.78, false),
						new Stroke(hi, ACACIA_LIGHT, 0.85, 0.8), new Stroke(canopy, TREE_INK, 0.92, 0.68)));
	}

	private static SymbolDef savannahGrass() {
		PathData p = PathData.builder().moveTo(-4.6, 1.8).quadTo(-5.2, -0.8, -6.0, -2.0).moveTo(-2.2, 1.8)
				.quadTo(-2.4, -1.4, -2.8, -3.2).moveTo(0.2, 1.8).quadTo(0.6, -1.6, 1.2, -3.4).moveTo(2.6, 1.8)
				.quadTo(3.4, -0.8, 4.4, -2.2).moveTo(-4.8, 2.0).lineTo(3.8, 2.0).build();
		return new SymbolDef("savannah-grass", List.of(new Stroke(p, SAVANNAH_INK, 0.82, 0.65)));
	}

	private static SymbolDef steppeGrass() {
		PathData p = PathData.builder().moveTo(-6.4, 1.6).quadTo(-3.4, -1.4, -1.2, -2.0).moveTo(-2.8, 1.6)
				.quadTo(0.0, -1.8, 2.4, -2.4).moveTo(0.8, 1.6).quadTo(3.2, -1.2, 5.6, -1.6).moveTo(-6.8, 2.0)
				.lineTo(4.6, 2.0).build();
		return new SymbolDef("steppe-grass", List.of(new Stroke(p, STEPPE_INK, 0.78, 0.62)));
	}

	private static SymbolDef mesaBroad() {
		PathData shadow = PathData.ellipse(2.2, 4.4, 12.2, 2.4);
		PathData body = PathData.builder().moveTo(-12.4, 4.2).lineTo(-9.6, 0.6).lineTo(-8.0, -4.6).lineTo(7.4, -4.6)
				.lineTo(9.2, 0.4).lineTo(12.6, 4.2).quadTo(0.0, 5.2, -12.4, 4.2).close().build();
		PathData top = PathData.builder().moveTo(-8.0, -4.6).lineTo(-5.4, -5.8).lineTo(5.6, -5.8).lineTo(7.4, -4.6)
				.lineTo(5.2, -3.4).lineTo(-5.8, -3.4).close().build();
		PathData shade = PathData.builder().moveTo(2.2, -3.4).lineTo(7.4, -4.6).lineTo(9.2, 0.4).lineTo(12.6, 4.2)
				.lineTo(3.2, 4.4).lineTo(2.6, 0.2).close().build();
		PathData hatch = PathData.builder().moveTo(-8.6, 0.4).lineTo(8.4, 0.4).moveTo(4.4, -3.4).lineTo(5.2, 3.6)
				.moveTo(6.8, -3.6).lineTo(8.2, 3.6).moveTo(-4.8, -3.0).lineTo(-5.8, 3.2).build();
		return new SymbolDef("mesa-broad",
				List.of(new Fill(shadow, INK, 0.20, false), new Fill(body, MESA_FACE, 0.96, false),
						new Fill(shade, MESA_SHADE, 0.85, false), new Fill(top, MESA_TOP, 1.0, false),
						new Stroke(hatch, MESA_INK, 0.68, 0.56), new Stroke(body, MESA_INK, 0.95, 0.85),
						new Stroke(top, MESA_INK, 0.92, 0.72)));
	}

	private static SymbolDef mesaSpire() {
		PathData shadow = PathData.ellipse(1.6, 4.4, 7.2, 1.8);
		PathData body = PathData.builder().moveTo(-7.0, 4.2).lineTo(-4.6, -0.4).lineTo(-3.4, -6.2).lineTo(2.6, -6.2)
				.lineTo(4.2, -0.2).lineTo(7.2, 4.2).quadTo(0.0, 4.8, -7.0, 4.2).close().build();
		PathData top = PathData.builder().moveTo(-3.4, -6.2).lineTo(-2.0, -7.2).lineTo(1.8, -7.2).lineTo(2.6, -6.2)
				.lineTo(1.6, -5.4).lineTo(-2.2, -5.4).close().build();
		PathData shade = PathData.builder().moveTo(0.4, -5.4).lineTo(2.6, -6.2).lineTo(4.2, -0.2).lineTo(7.2, 4.2)
				.lineTo(1.2, 4.4).close().build();
		PathData strata = PathData.builder().moveTo(-4.2, -0.8).lineTo(3.8, -0.8).moveTo(2.4, -4.6).lineTo(3.4, 3.2)
				.build();
		return new SymbolDef("mesa-spire",
				List.of(new Fill(shadow, INK, 0.20, false), new Fill(body, MESA_FACE, 0.96, false),
						new Fill(shade, MESA_SHADE, 0.84, false), new Fill(top, MESA_TOP, 1.0, false),
						new Stroke(strata, MESA_INK, 0.68, 0.52), new Stroke(body, MESA_INK, 0.95, 0.82),
						new Stroke(top, MESA_INK, 0.92, 0.68)));
	}

	private static SymbolDef badlandsCrack() {
		PathData p = PathData.builder().moveTo(-6.8, 1.4).lineTo(-2.4, -0.8).lineTo(1.8, 0.8).lineTo(6.6, -1.2)
				.moveTo(-2.4, -0.8).lineTo(-0.8, 2.2).build();
		return new SymbolDef("badlands-crack", List.of(new Stroke(p, MESA_INK, 0.65, 0.65)));
	}

	private static SymbolDef ashCrag() {
		PathData shadow = PathData.ellipse(1.6, 4.0, 7.6, 1.8);
		PathData left = PathData.builder().moveTo(-7.6, 3.8).lineTo(-4.2, -1.8).lineTo(-1.2, -7.4).lineTo(0.2, 3.8)
				.close().build();
		PathData right = PathData.builder().moveTo(-1.2, -7.4).lineTo(2.2, -2.6).lineTo(4.6, -4.8).lineTo(7.8, 3.8)
				.lineTo(0.2, 3.8).close().build();
		PathData outline = PathData.builder().moveTo(-7.6, 3.8).lineTo(-4.2, -1.8).lineTo(-1.2, -7.4).lineTo(2.2, -2.6)
				.lineTo(4.6, -4.8).lineTo(7.8, 3.8).moveTo(-1.2, -7.4).lineTo(0.2, 3.8).build();
		return new SymbolDef("ash-crag",
				List.of(new Fill(shadow, INK, 0.22, false), new Fill(left, ASH_ROCK_LIGHT, 0.95, false),
						new Fill(right, ASH_ROCK_DARK, 0.95, false), new Stroke(outline, INK, 0.95, 0.82)));
	}

	private static SymbolDef ashFissure() {
		PathData glow = PathData.builder().moveTo(-7.4, 1.6).lineTo(-2.2, -1.4).lineTo(2.4, 0.6).lineTo(7.6, -1.8)
				.build();
		PathData crack = PathData.builder().moveTo(-7.4, 1.6).lineTo(-2.2, -1.4).lineTo(2.4, 0.6).lineTo(7.6, -1.8)
				.moveTo(-2.2, -1.4).lineTo(-0.2, 2.4).moveTo(2.4, 0.6).lineTo(4.6, 2.4).build();
		return new SymbolDef("ash-fissure",
				List.of(new Stroke(glow, ASH_EMBER, 0.42, 2.0), new Stroke(crack, ASH_ROCK_DARK, 0.88, 0.78)));
	}

	private static SymbolDef tundraTuft() {
		PathData p = PathData.builder().moveTo(-4.4, 1.4).quadTo(-2.4, -2.0, -0.6, 1.4).quadTo(1.2, -1.6, 2.8, 1.4)
				.moveTo(-5.0, 1.8).lineTo(4.4, 1.8).build();
		return new SymbolDef("tundra-tuft", List.of(new Stroke(p, TUNDRA_INK, 0.75, 0.62)));
	}

	private static SymbolDef snowDrift() {
		PathData body = PathData.builder().moveTo(-10.0, 2.0).quadTo(-3.8, -2.6, 3.0, -1.2).quadTo(7.4, -0.2, 10.4, 2.0)
				.quadTo(0.0, 2.8, -10.0, 2.0).close().build();
		PathData rim = PathData.builder().moveTo(-9.6, 1.8).quadTo(-3.8, -2.4, 3.0, -1.1).quadTo(7.2, -0.2, 10.0, 1.8)
				.build();
		return new SymbolDef("snow-drift",
				List.of(new Fill(body, SNOW_CAP, 0.78, false), new Stroke(rim, ICE_SHADE, 0.80, 0.68)));
	}

	private static SymbolDef iceCrevasse() {
		PathData glint = PathData.builder().moveTo(-9.0, 2.2).lineTo(-3.2, -2.4).lineTo(2.4, -0.6).lineTo(8.8, -3.2)
				.lineTo(3.4, 1.4).lineTo(-2.6, 0.0).close().build();
		PathData crack = PathData.builder().moveTo(-8.8, 2.0).lineTo(-3.0, -2.2).lineTo(2.6, -0.4).lineTo(8.6, -3.0)
				.moveTo(-3.0, -2.2).lineTo(-0.8, 2.8).moveTo(2.6, -0.4).lineTo(5.4, 2.6).build();
		return new SymbolDef("ice-crevasse",
				List.of(new Fill(glint, ICE_SHADE, 0.58, false), new Stroke(crack, ICE_CREVASSE, 0.78, 0.72)));
	}

	private static SymbolDef placeCityDot() {
		return new SymbolDef("dot-city",
				List.of(new Fill(PathData.circle(0, 0, 5.4), HALO, 0.96, false),
						new Fill(PathData.circle(0, 0, 3.8), INK, 1.0, false),
						new Stroke(PathData.circle(0, 0, 5.4), INK, 0.92, 0.85)));
	}

	private static SymbolDef placeTownDot() {
		return new SymbolDef("dot-town", List.of(new Fill(PathData.circle(0, 0, 4.0), HALO, 0.96, false),
				new Fill(PathData.circle(0, 0, 2.7), INK, 1.0, false)));
	}

	private static SymbolDef placeSiteDot() {
		return new SymbolDef("dot-site", List.of(new Fill(PathData.circle(0, 0, 3.0), HALO, 0.94, false),
				new Fill(PathData.circle(0, 0, 1.9), INK, 1.0, false)));
	}

	// =========================================================================
	// 16 Classic D&D Landmark Motifs (hand-inked atlas-1 style, ~[-11..+11] ref px)
	// =========================================================================

	/**
	 * ALTAR: Stepped dark-stone dais with slab altar, horned/brazier glow and twin ritual pillars.
	 */
	private static SymbolDef iconAltar() {
		PathData shadow = PathData.ellipse(1.5, 5.4, 10.2, 3.2);
		PathData dais = PathData.builder().moveTo(-9.5, 5.0).lineTo(-7.8, 2.2).lineTo(7.8, 2.2).lineTo(9.5, 5.0).close()
				.build();
		PathData plinth = PathData.builder().moveTo(-5.8, 2.2).lineTo(-5.2, -1.8).lineTo(5.2, -1.8).lineTo(5.8, 2.2)
				.close().build();
		PathData slab = PathData.builder().moveTo(-7.0, -1.8).lineTo(-5.8, -3.8).lineTo(5.8, -3.8).lineTo(7.0, -1.8)
				.close().build();
		PathData leftPillar = PathData.builder().moveTo(-9.2, 2.4).lineTo(-8.8, -5.6).lineTo(-6.8, -5.6)
				.lineTo(-6.6, 2.4).close().build();
		PathData rightPillar = PathData.builder().moveTo(6.6, 2.4).lineTo(6.8, -5.6).lineTo(8.8, -5.6).lineTo(9.2, 2.4)
				.close().build();
		PathData glow = PathData.builder().moveTo(0.0, -9.2).quadTo(2.4, -6.6, 1.8, -4.0).quadTo(0.0, -3.0, -1.8, -4.0)
				.quadTo(-2.4, -6.6, 0.0, -9.2).close().build();
		PathData flameCore = PathData.builder().moveTo(0.0, -7.4).quadTo(1.0, -5.6, 0.7, -4.2)
				.quadTo(0.0, -3.8, -0.7, -4.2).quadTo(-1.0, -5.6, 0.0, -7.4).close().build();
		PathData detail = PathData.builder().moveTo(-4.0, 0.2).lineTo(4.0, 0.2).moveTo(-7.8, 3.6).lineTo(7.8, 3.6)
				.build();
		return new SymbolDef("icon-altar",
				List.of(new Fill(shadow, INK, 0.24, false), new Fill(leftPillar, STONE_DARK, 1.0, false),
						new Fill(rightPillar, OBSIDIAN, 1.0, false), new Fill(dais, STONE_MID, 1.0, false),
						new Fill(plinth, OBSIDIAN, 1.0, false), new Fill(slab, OBSIDIAN_LIGHT, 1.0, false),
						new Fill(glow, CRIMSON, 0.95, false), new Fill(flameCore, GOLD, 0.95, false),
						new Stroke(leftPillar, INK, 1.0, 0.8), new Stroke(rightPillar, INK, 1.0, 0.8),
						new Stroke(dais, INK, 1.0, 0.85), new Stroke(plinth, INK, 1.0, 0.85),
						new Stroke(slab, INK, 1.0, 0.85), new Stroke(detail, INK, 0.65, 0.6)));
	}

	/** OBELISK: Tapering carved dark-stone monolith with pyramidion cap and long cast shadow. */
	private static SymbolDef iconObelisk() {
		PathData castShadow = PathData.builder().moveTo(1.8, 5.2).lineTo(10.8, 3.2).lineTo(9.2, 6.2).lineTo(-1.6, 6.2)
				.close().build();
		PathData base = PathData.builder().moveTo(-5.2, 6.0).lineTo(-4.0, 3.6).lineTo(4.0, 3.6).lineTo(5.2, 6.0).close()
				.build();
		PathData leftFace = PathData.builder().moveTo(-2.6, 3.8).lineTo(-1.6, -7.2).lineTo(0.0, -11.0).lineTo(0.0, 3.8)
				.close().build();
		PathData rightFace = PathData.builder().moveTo(0.0, -11.0).lineTo(1.6, -7.2).lineTo(2.6, 3.8).lineTo(0.0, 3.8)
				.close().build();
		PathData highlight = PathData.builder().moveTo(-1.9, 2.8).lineTo(-1.1, -7.0).lineTo(-0.2, -9.8).build();
		PathData outline = PathData.builder().moveTo(-2.6, 3.8).lineTo(-1.6, -7.2).lineTo(0.0, -11.0).lineTo(1.6, -7.2)
				.lineTo(2.6, 3.8).moveTo(0.0, -11.0).lineTo(0.0, 3.8).moveTo(-1.6, -7.2).lineTo(0.0, -6.6)
				.lineTo(1.6, -7.2).moveTo(-1.4, -3.2).lineTo(0.0, -2.8).moveTo(-1.8, 0.2).lineTo(0.0, 0.5).build();
		return new SymbolDef("icon-obelisk",
				List.of(new Fill(castShadow, INK, 0.22, false), new Fill(base, STONE_MID, 1.0, false),
						new Fill(leftFace, OBSIDIAN_LIGHT, 1.0, false), new Fill(rightFace, OBSIDIAN, 1.0, false),
						new Stroke(highlight, STONE_LIGHT, 0.45, 0.7), new Stroke(base, INK, 1.0, 0.85),
						new Stroke(outline, INK, 1.0, 0.85)));
	}

	/** RUIN: Half-collapsed crenellated tower, fractured arch wall and scattered rubble. */
	private static SymbolDef iconRuin() {
		PathData shadow = PathData.ellipse(1.2, 5.2, 9.8, 2.6);
		PathData wall = PathData.builder().moveTo(-8.8, 4.8).lineTo(-8.8, -7.6).lineTo(-6.4, -7.6).lineTo(-6.4, -5.6)
				.lineTo(-4.6, -5.6).lineTo(-4.6, -7.8).lineTo(-2.2, -5.4).lineTo(-0.6, -1.6).lineTo(1.8, -2.6)
				.lineTo(3.8, -4.6).lineTo(6.2, -3.4).lineTo(7.4, -0.4).lineTo(7.4, 4.8).close().build();
		PathData shade = PathData.builder().moveTo(-2.2, -5.4).lineTo(-0.6, -1.6).lineTo(1.8, -2.6).lineTo(3.8, -4.6)
				.lineTo(6.2, -3.4).lineTo(7.4, -0.4).lineTo(7.4, 4.8).lineTo(-2.2, 4.8).close().build();
		PathData arch = PathData.builder().moveTo(-1.2, 4.8).lineTo(-1.2, 1.0).quadTo(0.8, -1.0, 2.8, 1.0)
				.lineTo(2.8, 4.8).close().build();
		PathData rubble1 = PathData.ellipse(8.8, 4.8, 1.7, 1.0);
		PathData rubble2 = PathData.ellipse(-5.2, 5.5, 1.6, 0.95);
		PathData cracks = PathData.builder().moveTo(-6.0, -2.4).lineTo(-4.4, 0.8).lineTo(-5.2, 3.0).moveTo(4.6, -1.4)
				.lineTo(5.4, 1.6).build();
		return new SymbolDef("icon-ruin",
				List.of(new Fill(shadow, INK, 0.22, false), new Fill(wall, STONE_LIGHT, 1.0, false),
						new Fill(shade, STONE_MID, 0.9, false), new Fill(arch, INK, 0.85, false),
						new Fill(rubble1, STONE_MID, 1.0, false), new Fill(rubble2, STONE_DARK, 1.0, false),
						new Stroke(wall, INK, 1.0, 0.88), new Stroke(rubble1, INK, 0.9, 0.65),
						new Stroke(rubble2, INK, 0.9, 0.65), new Stroke(cracks, INK, 0.75, 0.6)));
	}

	/**
	 * TOWER: Tall stone watch/wizard tower with corbeled parapet, conical slate roof and pennant.
	 */
	private static SymbolDef iconTower() {
		PathData shadow = PathData.ellipse(2.0, 6.2, 6.2, 2.0);
		PathData body = PathData.builder().moveTo(-4.4, 6.0).lineTo(-3.4, -3.2).lineTo(3.4, -3.2).lineTo(4.4, 6.0)
				.close().build();
		PathData bodyShade = PathData.builder().moveTo(0.4, -3.2).lineTo(3.4, -3.2).lineTo(4.4, 6.0).lineTo(0.8, 6.0)
				.close().build();
		PathData parapet = PathData.rect(-4.4, -5.0, 8.8, 2.0);
		PathData roof = PathData.builder().moveTo(-5.0, -5.0).lineTo(0.0, -12.0).lineTo(5.0, -5.0).close().build();
		PathData roofShade = PathData.builder().moveTo(0.0, -12.0).lineTo(5.0, -5.0).lineTo(0.8, -5.0).close().build();
		PathData flag = PathData.builder().moveTo(0.0, -12.0).lineTo(0.0, -14.8).lineTo(4.2, -13.8).lineTo(0.0, -12.8)
				.build();
		PathData door = PathData.builder().moveTo(-1.3, 6.0).lineTo(-1.3, 2.8).quadTo(0.0, 1.4, 1.3, 2.8)
				.lineTo(1.3, 6.0).close().build();
		PathData slit = PathData.builder().moveTo(-1.2, -1.2).lineTo(-1.2, 0.6).build();
		return new SymbolDef("icon-tower",
				List.of(new Fill(shadow, INK, 0.24, false), new Fill(body, STONE_LIGHT, 1.0, false),
						new Fill(bodyShade, STONE_MID, 0.9, false), new Fill(parapet, STONE_MID, 1.0, false),
						new Fill(roof, ROOF_SLATE, 1.0, false), new Fill(roofShade, OBSIDIAN, 0.45, false),
						new Fill(door, INK, 0.9, false), new Fill(flag, CRIMSON, 1.0, false),
						new Stroke(body, INK, 1.0, 0.85), new Stroke(parapet, INK, 1.0, 0.8),
						new Stroke(roof, INK, 1.0, 0.85), new Stroke(flag, INK, 0.9, 0.6),
						new Stroke(slit, INK, 0.9, 0.85)));
	}

	/** CAVE: Craggy faceted rock bluff framing a deep jagged pitch-black cavern mouth. */
	private static SymbolDef iconCave() {
		PathData shadow = PathData.ellipse(1.0, 5.2, 11.0, 2.4);
		PathData rock = PathData.builder().moveTo(-11.2, 5.0).lineTo(-9.2, -0.4).lineTo(-6.4, -4.6).lineTo(-3.4, -5.8)
				.lineTo(-0.4, -8.8).lineTo(3.6, -6.2).lineTo(7.4, -4.2).lineTo(9.8, 0.2).lineTo(11.2, 5.0).close()
				.build();
		PathData rockShade = PathData.builder().moveTo(-0.4, -8.8).lineTo(3.6, -6.2).lineTo(7.4, -4.2).lineTo(9.8, 0.2)
				.lineTo(11.2, 5.0).lineTo(3.8, 5.0).lineTo(3.2, -1.6).lineTo(0.8, -4.2).close().build();
		PathData mouth = PathData.builder().moveTo(-4.8, 5.0).lineTo(-4.4, 0.2).lineTo(-2.4, -2.8).lineTo(0.4, -3.4)
				.lineTo(3.2, -2.0).lineTo(4.6, 0.8).lineTo(4.8, 5.0).close().build();
		PathData teeth = PathData.builder().moveTo(-2.4, -2.8).lineTo(-1.6, -0.6).lineTo(-0.8, -3.1).moveTo(0.8, -3.2)
				.lineTo(1.6, -1.0).lineTo(2.4, -2.4).build();
		PathData ridges = PathData.builder().moveTo(-0.4, -8.8).lineTo(0.8, -4.2).moveTo(-6.4, -4.6).lineTo(-7.6, 2.8)
				.moveTo(7.4, -4.2).lineTo(8.4, 3.2).moveTo(5.6, -1.4).lineTo(6.8, 3.6).build();
		return new SymbolDef("icon-cave",
				List.of(new Fill(shadow, INK, 0.22, false), new Fill(rock, PEAK_LIGHT, 1.0, false),
						new Fill(rockShade, PEAK_SHADE, 0.96, false), new Fill(mouth, INK, 0.98, false),
						new Fill(teeth, STONE_MID, 0.9, false), new Stroke(ridges, PEAK_INK, 0.7, 0.62),
						new Stroke(rock, PEAK_INK, 1.0, 0.92)));
	}

	/** SHRINE: Wayside gabled stone sanctuary sheltering a golden brazier/flame. */
	private static SymbolDef iconShrine() {
		PathData shadow = PathData.ellipse(1.4, 5.4, 7.6, 2.2);
		PathData steps = PathData.builder().moveTo(-7.4, 5.2).lineTo(-6.4, 3.2).lineTo(6.4, 3.2).lineTo(7.4, 5.2)
				.close().build();
		PathData back = PathData.rect(-4.6, -2.8, 9.2, 6.0);
		PathData leftCol = PathData.rect(-5.4, -3.0, 1.6, 6.2);
		PathData rightCol = PathData.rect(3.8, -3.0, 1.6, 6.2);
		PathData roof = PathData.builder().moveTo(-7.6, -2.8).lineTo(0.0, -8.8).lineTo(7.6, -2.8).close().build();
		PathData roofShade = PathData.builder().moveTo(0.0, -8.8).lineTo(7.6, -2.8).lineTo(1.2, -2.8).close().build();
		PathData innerFlame = PathData.builder().moveTo(0.0, -1.6).quadTo(1.8, 0.6, 1.2, 2.4)
				.quadTo(0.0, 3.0, -1.2, 2.4).quadTo(-1.8, 0.6, 0.0, -1.6).close().build();
		return new SymbolDef("icon-shrine",
				List.of(new Fill(shadow, INK, 0.20, false), new Fill(back, STONE_DARK, 0.85, false),
						new Fill(innerFlame, GOLD, 1.0, false), new Fill(leftCol, STONE_LIGHT, 1.0, false),
						new Fill(rightCol, STONE_MID, 1.0, false), new Fill(steps, STONE_MID, 1.0, false),
						new Fill(roof, ROOF_TILE, 1.0, false), new Fill(roofShade, TIMBER_DARK, 0.35, false),
						new Stroke(steps, INK, 1.0, 0.8), new Stroke(leftCol, INK, 1.0, 0.75),
						new Stroke(rightCol, INK, 1.0, 0.75), new Stroke(roof, INK, 1.0, 0.88)));
	}

	/** STANDING_STONES: Ancient trilithon arch flanked by weathered leaning menhirs in a circle. */
	private static SymbolDef iconStandingStones() {
		PathData turf = PathData.ellipse(0.0, 3.8, 11.4, 3.8);
		PathData leftOuter = PathData.builder().moveTo(-10.4, 3.2).lineTo(-9.6, -3.4).lineTo(-7.4, -3.0)
				.lineTo(-7.8, 3.2).close().build();
		PathData rightOuter = PathData.builder().moveTo(7.8, 3.2).lineTo(8.2, -3.6).lineTo(10.4, -2.8).lineTo(9.6, 3.2)
				.close().build();
		PathData leftPost = PathData.builder().moveTo(-4.6, 3.2).lineTo(-4.2, -5.2).lineTo(-1.8, -5.2).lineTo(-2.0, 3.2)
				.close().build();
		PathData rightPost = PathData.builder().moveTo(1.8, 3.2).lineTo(1.8, -5.2).lineTo(4.2, -5.2).lineTo(4.6, 3.2)
				.close().build();
		PathData lintel = PathData.builder().moveTo(-5.8, -5.0).lineTo(-5.4, -7.8).lineTo(5.4, -7.8).lineTo(5.8, -5.0)
				.close().build();
		PathData frontL = PathData.builder().moveTo(-5.2, 6.2).lineTo(-4.8, 2.8).lineTo(-3.0, 3.0).lineTo(-3.2, 6.2)
				.close().build();
		PathData frontR = PathData.builder().moveTo(3.2, 6.2).lineTo(3.4, 2.8).lineTo(5.2, 3.2).lineTo(5.0, 6.2).close()
				.build();
		return new SymbolDef("icon-stones",
				List.of(new Fill(turf, FOREST_FLOOR, 0.58, false), new Fill(leftOuter, STONE_MID, 1.0, false),
						new Fill(rightOuter, STONE_DARK, 1.0, false), new Fill(leftPost, STONE_LIGHT, 1.0, false),
						new Fill(rightPost, STONE_MID, 1.0, false), new Fill(lintel, STONE_LIGHT, 1.0, false),
						new Fill(frontL, STONE_LIGHT, 1.0, false), new Fill(frontR, STONE_MID, 1.0, false),
						new Stroke(leftOuter, INK, 0.95, 0.78), new Stroke(rightOuter, INK, 0.95, 0.78),
						new Stroke(leftPost, INK, 1.0, 0.8), new Stroke(rightPost, INK, 1.0, 0.8),
						new Stroke(lintel, INK, 1.0, 0.85), new Stroke(frontL, INK, 0.95, 0.75),
						new Stroke(frontR, INK, 0.95, 0.75)));
	}

	/**
	 * BARROW: Grassy earthen burial mound with recessed stone-lintel tomb entrance and capstone.
	 */
	private static SymbolDef iconBarrow() {
		PathData shadow = PathData.ellipse(1.0, 4.6, 11.2, 2.4);
		PathData mound = PathData.builder().moveTo(-11.4, 4.4).quadTo(-7.2, -5.8, 0.0, -5.8)
				.quadTo(7.2, -5.8, 11.4, 4.4).quadTo(0.0, 5.4, -11.4, 4.4).close().build();
		PathData shade = PathData.builder().moveTo(2.0, -5.4).quadTo(7.6, -4.6, 11.0, 4.2).quadTo(5.0, 4.8, 2.0, 4.4)
				.close().build();
		PathData hatch = PathData.builder().moveTo(4.4, -3.2).quadTo(5.8, -0.4, 6.4, 3.2).moveTo(7.0, -1.6)
				.quadTo(8.2, 0.8, 8.8, 3.4).moveTo(-6.8, -1.4).quadTo(-7.8, 0.8, -8.4, 3.2).build();
		PathData lintel = PathData.rect(-3.6, -1.6, 7.2, 1.8);
		PathData jambL = PathData.rect(-3.2, 0.2, 1.2, 4.2);
		PathData jambR = PathData.rect(2.0, 0.2, 1.2, 4.2);
		PathData doorway = PathData.rect(-2.0, 0.2, 4.0, 4.2);
		PathData capstone = PathData.builder().moveTo(-1.0, -5.4).lineTo(-0.4, -8.4).lineTo(1.0, -8.2).lineTo(1.2, -5.4)
				.close().build();
		return new SymbolDef("icon-barrow",
				List.of(new Fill(shadow, INK, 0.20, false), new Fill(capstone, STONE_MID, 1.0, false),
						new Fill(mound, TREE_WARM_MID, 0.85, false), new Fill(shade, TREE_WARM_SHADE, 0.45, false),
						new Stroke(hatch, TREE_INK, 0.55, 0.55), new Fill(doorway, INK, 0.95, false),
						new Fill(jambL, STONE_LIGHT, 1.0, false), new Fill(jambR, STONE_MID, 1.0, false),
						new Fill(lintel, STONE_LIGHT, 1.0, false), new Stroke(capstone, INK, 0.95, 0.75),
						new Stroke(mound, INK, 0.95, 0.88), new Stroke(lintel, INK, 1.0, 0.75),
						new Stroke(jambL, INK, 1.0, 0.7), new Stroke(jambR, INK, 1.0, 0.7)));
	}

	/**
	 * KEEP: Square crenellated stone fortress with flanking corner turrets, gate and crimson
	 * banner.
	 */
	private static SymbolDef iconKeep() {
		PathData shadow = PathData.ellipse(1.6, 6.0, 10.4, 2.6);
		PathData curtain = PathData.builder().moveTo(-6.2, 5.6).lineTo(-6.2, -3.4).lineTo(-4.4, -3.4).lineTo(-4.4, -1.8)
				.lineTo(-2.6, -1.8).lineTo(-2.6, -3.4).lineTo(-0.8, -3.4).lineTo(-0.8, -1.8).lineTo(0.8, -1.8)
				.lineTo(0.8, -3.4).lineTo(2.6, -3.4).lineTo(2.6, -1.8).lineTo(4.4, -1.8).lineTo(4.4, -3.4)
				.lineTo(6.2, -3.4).lineTo(6.2, 5.6).close().build();
		PathData leftTurret = PathData.builder().moveTo(-9.6, 5.6).lineTo(-9.6, -7.2).lineTo(-7.8, -7.2)
				.lineTo(-7.8, -5.6).lineTo(-6.6, -5.6).lineTo(-6.6, -7.2).lineTo(-5.0, -7.2).lineTo(-5.0, 5.6).close()
				.build();
		PathData rightTurret = PathData.builder().moveTo(5.0, 5.6).lineTo(5.0, -7.2).lineTo(6.6, -7.2).lineTo(6.6, -5.6)
				.lineTo(7.8, -5.6).lineTo(7.8, -7.2).lineTo(9.6, -7.2).lineTo(9.6, 5.6).close().build();
		PathData gate = PathData.builder().moveTo(-2.2, 5.6).lineTo(-2.2, 1.6).quadTo(0.0, -0.4, 2.2, 1.6)
				.lineTo(2.2, 5.6).close().build();
		PathData banner = PathData.builder().moveTo(-7.2, -7.2).lineTo(-7.2, -11.4).lineTo(-2.4, -10.2)
				.lineTo(-7.2, -9.0).build();
		return new SymbolDef("icon-keep",
				List.of(new Fill(shadow, INK, 0.24, false), new Fill(curtain, STONE_LIGHT, 1.0, false),
						new Fill(leftTurret, STONE_LIGHT, 1.0, false), new Fill(rightTurret, STONE_MID, 1.0, false),
						new Fill(gate, INK, 0.92, false), new Fill(banner, CRIMSON, 1.0, false),
						new Stroke(curtain, INK, 1.0, 0.85), new Stroke(leftTurret, INK, 1.0, 0.85),
						new Stroke(rightTurret, INK, 1.0, 0.85), new Stroke(banner, INK, 0.95, 0.65)));
	}

	/** ABBEY: Steeply pitched slate-roofed chapel nave with central bell-tower and cross spire. */
	private static SymbolDef iconAbbey() {
		PathData shadow = PathData.ellipse(1.4, 5.6, 9.6, 2.4);
		PathData nave = PathData.rect(-8.6, -0.4, 17.2, 5.8);
		PathData naveRoof = PathData.builder().moveTo(-9.4, -0.4).lineTo(-6.6, -4.4).lineTo(6.6, -4.4).lineTo(9.4, -0.4)
				.close().build();
		PathData tower = PathData.rect(-3.0, -7.8, 6.0, 13.2);
		PathData towerShade = PathData.rect(0.4, -7.8, 2.6, 13.2);
		PathData spire = PathData.builder().moveTo(-3.6, -7.8).lineTo(0.0, -12.6).lineTo(3.6, -7.8).close().build();
		PathData cross = PathData.builder().moveTo(0.0, -12.4).lineTo(0.0, -15.4).moveTo(-1.4, -14.2).lineTo(1.4, -14.2)
				.build();
		PathData door = PathData.builder().moveTo(-1.3, 5.4).lineTo(-1.3, 2.0).quadTo(0.0, 0.6, 1.3, 2.0)
				.lineTo(1.3, 5.4).close().build();
		PathData rose = PathData.circle(0.0, -2.0, 1.3);
		return new SymbolDef("icon-abbey",
				List.of(new Fill(shadow, INK, 0.22, false), new Fill(nave, STONE_LIGHT, 1.0, false),
						new Fill(naveRoof, ROOF_SLATE, 1.0, false), new Fill(tower, STONE_LIGHT, 1.0, false),
						new Fill(towerShade, STONE_MID, 0.85, false), new Fill(spire, ROOF_SLATE, 1.0, false),
						new Fill(door, INK, 0.9, false), new Fill(rose, GOLD, 0.85, false),
						new Stroke(nave, INK, 1.0, 0.82), new Stroke(naveRoof, INK, 1.0, 0.82),
						new Stroke(tower, INK, 1.0, 0.85), new Stroke(spire, INK, 1.0, 0.85),
						new Stroke(rose, INK, 0.9, 0.65), new Stroke(cross, INK, 1.0, 0.9)));
	}

	/** LIGHTHOUSE: Tapered coastal beacon with crimson band, gallery and glowing golden lantern. */
	private static SymbolDef iconLighthouse() {
		PathData shadow = PathData.ellipse(1.6, 6.6, 5.8, 2.0);
		PathData rays = PathData.builder().moveTo(4.0, -8.4).lineTo(9.8, -10.8).moveTo(4.4, -7.2).lineTo(10.6, -7.2)
				.moveTo(4.0, -6.0).lineTo(9.4, -3.8).moveTo(-4.0, -8.4).lineTo(-9.8, -10.8).moveTo(-4.4, -7.2)
				.lineTo(-10.6, -7.2).build();
		PathData tower = PathData.builder().moveTo(-4.0, 6.4).lineTo(-2.4, -5.0).lineTo(2.4, -5.0).lineTo(4.0, 6.4)
				.close().build();
		PathData stripe = PathData.builder().moveTo(-3.2, 0.8).lineTo(-2.8, -2.0).lineTo(2.8, -2.0).lineTo(3.2, 0.8)
				.close().build();
		PathData gallery = PathData.rect(-3.8, -5.8, 7.6, 1.4);
		PathData lantern = PathData.rect(-2.2, -9.2, 4.4, 3.4);
		PathData dome = PathData.builder().moveTo(-2.8, -9.2).quadTo(0.0, -12.6, 2.8, -9.2).close().build();
		return new SymbolDef("icon-lighthouse",
				List.of(new Fill(shadow, INK, 0.22, false), new Stroke(rays, GOLD, 0.88, 1.15),
						new Fill(tower, HALO, 1.0, false), new Fill(stripe, CRIMSON, 0.92, false),
						new Fill(lantern, GOLD, 1.0, false), new Fill(gallery, STONE_DARK, 1.0, false),
						new Fill(dome, CRIMSON, 1.0, false), new Stroke(tower, INK, 1.0, 0.85),
						new Stroke(gallery, INK, 1.0, 0.78), new Stroke(lantern, INK, 1.0, 0.78),
						new Stroke(dome, INK, 1.0, 0.82)));
	}

	/**
	 * SHIPWRECK: Listing broken wooden hull in whitewater foam with snapped mast and tattered sail.
	 */
	private static SymbolDef iconShipwreck() {
		PathData foam = PathData.ellipse(0.0, 4.6, 10.2, 2.4);
		PathData hull = PathData.builder().moveTo(-8.8, 0.6).lineTo(-6.2, 4.6).lineTo(6.4, 4.6).lineTo(9.2, -1.2)
				.lineTo(3.8, 0.4).lineTo(1.2, 2.2).lineTo(-1.4, 0.4).close().build();
		PathData hullShade = PathData.builder().moveTo(-6.2, 4.6).lineTo(6.4, 4.6).lineTo(8.0, 1.2).lineTo(-7.2, 2.6)
				.close().build();
		PathData mast = PathData.builder().moveTo(-2.0, 1.2).lineTo(-4.8, -9.2).moveTo(-7.4, -5.8).lineTo(1.2, -7.8)
				.moveTo(4.2, 0.4).lineTo(6.2, -5.2).build();
		PathData sail = PathData.builder().moveTo(-6.6, -5.8).lineTo(0.4, -7.4).lineTo(-1.2, -2.4).lineTo(-3.2, -3.6)
				.lineTo(-4.8, -2.0).close().build();
		PathData ripples = PathData.builder().moveTo(-9.6, 4.8).quadTo(-4.8, 3.6, 0.0, 4.8).quadTo(4.8, 6.0, 9.6, 4.8)
				.build();
		return new SymbolDef("icon-shipwreck",
				List.of(new Fill(foam, SHORE_BAND, 0.7, false), new Fill(sail, CANVAS, 0.95, false),
						new Fill(hull, TIMBER, 1.0, false), new Fill(hullShade, TIMBER_DARK, 0.8, false),
						new Stroke(sail, INK, 0.9, 0.72), new Stroke(mast, TIMBER_DARK, 1.0, 1.25),
						new Stroke(hull, INK, 1.0, 0.88), new Stroke(ripples, WAVE_INK, 0.8, 0.75)));
	}

	/** PORTAL: Cracked rune-carved stone arch framing a swirling arcane vortex core. */
	private static SymbolDef iconPortal() {
		PathData shadow = PathData.ellipse(1.2, 5.8, 8.6, 2.4);
		PathData vortexOuter = PathData.ellipse(0.0, -0.4, 4.8, 6.0);
		PathData vortexCore = PathData.ellipse(0.0, -0.4, 2.4, 3.2);
		PathData archRing = PathData.builder().moveTo(-7.2, 5.6).lineTo(-7.4, -1.6).quadTo(-6.8, -9.2, 0.0, -9.2)
				.quadTo(6.8, -9.2, 7.4, -1.6).lineTo(7.2, 5.6).lineTo(4.2, 5.6).lineTo(4.2, -1.2)
				.quadTo(3.8, -6.0, 0.0, -6.0).quadTo(-3.8, -6.0, -4.2, -1.2).lineTo(-4.2, 5.6).close().build();
		PathData swirl = PathData.builder().moveTo(-1.8, -2.6).quadTo(2.4, -1.4, 0.8, 1.8).quadTo(-1.4, 2.6, -2.0, 0.2)
				.build();
		PathData cracks = PathData.builder().moveTo(-6.4, -3.2).lineTo(-4.2, -2.4).moveTo(4.2, -4.0).lineTo(6.2, -5.2)
				.moveTo(0.0, -9.0).lineTo(0.0, -6.4).build();
		return new SymbolDef("icon-portal",
				List.of(new Fill(shadow, INK, 0.22, false), new Fill(vortexOuter, ARCANE, 0.88, false),
						new Fill(vortexCore, ARCANE_GLOW, 0.92, false), new Stroke(swirl, HALO, 0.85, 0.8),
						new Fill(archRing, STONE_MID, 1.0, false), new Stroke(archRing, INK, 1.0, 0.88),
						new Stroke(cracks, INK, 0.75, 0.6)));
	}

	/** CAMP: Pair of pitched canvas pavilions with pennant and warm glowing campfire. */
	private static SymbolDef iconCamp() {
		PathData shadow = PathData.ellipse(0.8, 5.0, 10.2, 2.6);
		PathData tentL = PathData.builder().moveTo(-9.6, 4.4).lineTo(-4.8, -5.2).lineTo(0.2, 4.4).close().build();
		PathData tentLShade = PathData.builder().moveTo(-4.8, -5.2).lineTo(0.2, 4.4).lineTo(-3.2, 4.4).close().build();
		PathData tentLDoor = PathData.builder().moveTo(-6.2, 4.4).lineTo(-4.8, 0.4).lineTo(-3.4, 4.4).close().build();
		PathData tentR = PathData.builder().moveTo(0.8, 3.8).lineTo(5.2, -3.8).lineTo(9.6, 3.8).close().build();
		PathData tentRShade = PathData.builder().moveTo(5.2, -3.8).lineTo(9.6, 3.8).lineTo(6.6, 3.8).close().build();
		PathData fireOuter = PathData.builder().moveTo(0.2, 0.8).quadTo(2.4, 3.2, 1.8, 5.4).quadTo(0.2, 6.2, -1.4, 5.4)
				.quadTo(-2.0, 3.2, 0.2, 0.8).close().build();
		PathData fireCore = PathData.circle(0.2, 4.4, 1.0);
		PathData pennant = PathData.builder().moveTo(-4.8, -5.2).lineTo(-4.8, -7.8).lineTo(-1.4, -7.0)
				.lineTo(-4.8, -6.2).close().build();
		PathData poles = PathData.builder().moveTo(5.2, -3.8).lineTo(5.2, -5.4).moveTo(-9.6, 4.4).lineTo(-11.0, 4.8)
				.moveTo(9.6, 3.8).lineTo(10.8, 4.2).build();
		return new SymbolDef("icon-camp",
				List.of(new Fill(shadow, INK, 0.20, false), new Fill(tentR, CANVAS, 1.0, false),
						new Fill(tentRShade, CANVAS_SHADE, 0.9, false), new Fill(tentL, CANVAS, 1.0, false),
						new Fill(tentLShade, CANVAS_SHADE, 0.9, false), new Fill(tentLDoor, INK, 0.88, false),
						new Fill(pennant, CRIMSON, 1.0, false), new Stroke(tentR, INK, 1.0, 0.82),
						new Stroke(tentL, INK, 1.0, 0.85), new Stroke(pennant, INK, 0.9, 0.58),
						new Stroke(poles, TIMBER_DARK, 1.0, 0.8), new Fill(fireOuter, FLAME, 0.96, false),
						new Fill(fireCore, GOLD, 1.0, false)));
	}

	/**
	 * STATUE: Stepped pedestal topped by a cloaked sentinel monument holding a planted greatsword.
	 */
	private static SymbolDef iconStatue() {
		PathData shadow = PathData.ellipse(1.8, 6.8, 7.2, 2.2);
		PathData stepBase = PathData.builder().moveTo(-7.2, 6.6).lineTo(-6.2, 4.2).lineTo(6.2, 4.2).lineTo(7.2, 6.6)
				.close().build();
		PathData plinth = PathData.rect(-4.6, 1.6, 9.2, 2.6);
		PathData cloak = PathData.builder().moveTo(-4.0, 1.6).lineTo(-4.8, -5.2).lineTo(-2.2, -7.2).lineTo(2.2, -7.2)
				.lineTo(4.8, -5.2).lineTo(4.0, 1.6).close().build();
		PathData cloakShade = PathData.builder().moveTo(0.4, -7.2).lineTo(2.2, -7.2).lineTo(4.8, -5.2).lineTo(4.0, 1.6)
				.lineTo(0.6, 1.6).close().build();
		PathData helm = PathData.builder().moveTo(-1.8, -7.2).lineTo(-2.0, -9.8).quadTo(0.0, -12.0, 2.0, -9.8)
				.lineTo(1.8, -7.2).close().build();
		PathData blade = PathData.builder().moveTo(0.0, -6.2).lineTo(0.0, 1.2).moveTo(-2.6, -4.6).lineTo(2.6, -4.6)
				.build();
		PathData folds = PathData.builder().moveTo(-2.4, -4.8).lineTo(-2.8, 1.0).moveTo(2.4, -4.8).lineTo(2.8, 1.0)
				.build();
		return new SymbolDef("icon-statue",
				List.of(new Fill(shadow, INK, 0.22, false), new Fill(stepBase, STONE_MID, 1.0, false),
						new Fill(plinth, STONE_LIGHT, 1.0, false), new Fill(cloak, STONE_LIGHT, 1.0, false),
						new Fill(cloakShade, STONE_MID, 0.9, false), new Fill(helm, STONE_LIGHT, 1.0, false),
						new Stroke(stepBase, INK, 1.0, 0.85), new Stroke(plinth, INK, 1.0, 0.82),
						new Stroke(cloak, INK, 1.0, 0.88), new Stroke(helm, INK, 1.0, 0.85),
						new Stroke(folds, STONE_DARK, 0.7, 0.65), new Stroke(blade, OBSIDIAN, 1.0, 1.2)));
	}

	/**
	 * CRATER: Jagged blasted impact rim with deep shaded NW cliff wall, terraced rock hachures and
	 * scorched pit.
	 */
	private static SymbolDef iconCrater() {
		PathData rim = PathData.builder().moveTo(-10.8, 0.8).lineTo(-9.2, -3.4).lineTo(-4.8, -5.8).lineTo(0.8, -6.2)
				.lineTo(6.4, -4.8).lineTo(10.6, -1.6).lineTo(11.0, 2.4).lineTo(7.4, 5.8).lineTo(1.2, 6.8)
				.lineTo(-5.8, 5.8).lineTo(-9.8, 3.6).close().build();
		PathData bowl = PathData.builder().moveTo(-7.8, 0.6).lineTo(-6.2, -2.4).lineTo(-2.4, -4.0).lineTo(2.4, -4.0)
				.lineTo(6.6, -2.2).lineTo(7.8, 1.2).lineTo(5.2, 3.8).lineTo(-0.4, 4.4).lineTo(-5.6, 3.4).close()
				.build();
		PathData innerCliff = PathData.builder().moveTo(-7.8, 0.6).lineTo(-6.2, -2.4).lineTo(-2.4, -4.0)
				.lineTo(2.4, -4.0).lineTo(6.6, -2.2).lineTo(5.4, -0.6).lineTo(1.2, -1.8).lineTo(-3.4, -1.0)
				.lineTo(-5.6, 1.8).close().build();
		PathData scorch = PathData.builder().moveTo(-2.8, 1.0).quadTo(0.2, -0.6, 3.4, 0.8).quadTo(1.8, 2.8, -1.4, 2.6)
				.close().build();
		PathData boulder1 = PathData.ellipse(-11.2, -3.2, 1.4, 0.85);
		PathData boulder2 = PathData.ellipse(10.4, 4.6, 1.5, 0.9);
		PathData hatch = PathData.builder().moveTo(-5.2, -2.4).lineTo(-4.2, -0.2).moveTo(-2.0, -3.8).lineTo(-1.6, -1.4)
				.moveTo(1.6, -3.8).lineTo(1.4, -1.6).moveTo(4.6, -2.8).lineTo(3.8, -1.0).moveTo(-8.8, 3.6)
				.lineTo(-10.8, 5.0).moveTo(8.4, -3.8).lineTo(10.6, -5.0).build();
		return new SymbolDef("icon-crater",
				List.of(new Fill(rim, HILL_FILL, 0.92, false), new Fill(bowl, PEAK_MID, 0.98, false),
						new Fill(innerCliff, SCORCH, 0.78, false), new Fill(scorch, OBSIDIAN, 0.65, false),
						new Fill(boulder1, STONE_DARK, 0.95, false), new Fill(boulder2, STONE_MID, 0.95, false),
						new Stroke(rim, HILL_INK, 0.98, 0.95), new Stroke(bowl, INK, 0.82, 0.7),
						new Stroke(hatch, INK, 0.72, 0.62), new Stroke(boulder1, INK, 0.85, 0.6),
						new Stroke(boulder2, INK, 0.85, 0.6)));
	}

	/**
	 * INN: Half-timbered roadside coaching inn with pitched terracotta roof, smoking hearth
	 * chimney, glowing windows and hanging wooden signboard.
	 */
	private static SymbolDef iconInn() {
		PathData shadow = PathData.ellipse(1.2, 5.8, 9.8, 2.4);
		PathData sideWall = PathData.builder().moveTo(4.0, 5.4).lineTo(4.0, -1.2).lineTo(8.2, -2.0).lineTo(8.2, 4.2)
				.close().build();
		PathData frontWall = PathData.builder().moveTo(-7.0, 5.4).lineTo(-7.0, -1.2).lineTo(-1.5, -6.2)
				.lineTo(4.0, -1.2).lineTo(4.0, 5.4).close().build();
		PathData roofSlope = PathData.builder().moveTo(-1.5, -6.2).lineTo(3.2, -7.0).lineTo(9.0, -1.6).lineTo(4.4, -0.8)
				.close().build();
		PathData roofShade = PathData.builder().moveTo(1.2, -6.6).lineTo(3.2, -7.0).lineTo(9.0, -1.6).lineTo(4.4, -0.8)
				.close().build();
		PathData gableEave = PathData.builder().moveTo(-8.0, -0.6).lineTo(-1.5, -6.8).lineTo(4.8, -0.6).build();
		PathData chimney = PathData.rect(4.2, -9.8, 2.4, 4.8);
		PathData chimneyCap = PathData.rect(3.8, -10.4, 3.2, 0.9);
		PathData smoke = PathData.builder().moveTo(5.4, -10.8).quadTo(4.2, -12.4, 6.2, -13.2)
				.quadTo(7.8, -13.9, 6.8, -15.4).build();
		PathData timber = PathData.builder().moveTo(-7.0, -1.2).lineTo(4.0, -1.2).moveTo(-4.0, -1.2).lineTo(-4.0, 5.4)
				.moveTo(1.0, -1.2).lineTo(1.0, 5.4).build();
		PathData winL = PathData.rect(-6.0, 0.4, 1.8, 2.0);
		PathData winR = PathData.rect(1.5, 0.4, 1.8, 2.0);
		PathData winAttic = PathData.circle(-1.5, -3.2, 1.1);
		PathData door = PathData.builder().moveTo(-2.6, 5.4).lineTo(-2.6, 2.0).quadTo(-1.5, 0.8, -0.4, 2.0)
				.lineTo(-0.4, 5.4).close().build();
		PathData signBracket = PathData.builder().moveTo(-7.0, -0.2).lineTo(-11.0, -0.2).moveTo(-7.0, 1.1)
				.lineTo(-8.6, -0.2).moveTo(-10.2, -0.2).lineTo(-10.2, 0.6).moveTo(-8.4, -0.2).lineTo(-8.4, 0.6).build();
		PathData signBoard = PathData.rect(-10.8, 0.6, 3.0, 2.5);
		return new SymbolDef("icon-inn",
				List.of(new Fill(shadow, INK, 0.22, false), new Stroke(smoke, STONE_DARK, 0.62, 1.15),
						new Fill(chimney, STONE_MID, 1.0, false), new Fill(chimneyCap, STONE_DARK, 1.0, false),
						new Fill(sideWall, CANVAS_SHADE, 1.0, false), new Fill(frontWall, CANVAS, 1.0, false),
						new Fill(roofSlope, ROOF_TILE, 1.0, false), new Fill(roofShade, TIMBER_DARK, 0.28, false),
						new Fill(door, TIMBER_DARK, 0.95, false), new Fill(winL, GOLD, 1.0, false),
						new Fill(winR, GOLD, 1.0, false), new Fill(winAttic, GOLD, 0.95, false),
						new Fill(signBoard, GOLD, 1.0, false), new Stroke(chimney, INK, 0.95, 0.72),
						new Stroke(chimneyCap, INK, 0.95, 0.7), new Stroke(sideWall, INK, 1.0, 0.82),
						new Stroke(frontWall, INK, 1.0, 0.85), new Stroke(timber, TIMBER_DARK, 0.85, 0.65),
						new Stroke(roofSlope, INK, 1.0, 0.85), new Stroke(gableEave, TIMBER_DARK, 1.0, 1.35),
						new Stroke(winL, INK, 0.9, 0.6), new Stroke(winR, INK, 0.9, 0.6),
						new Stroke(winAttic, INK, 0.9, 0.6), new Stroke(signBracket, INK, 0.95, 0.78),
						new Stroke(signBoard, INK, 0.95, 0.72)));
	}

	/**
	 * VOLCANO: Jagged obsidian cone with glowing caldera, molten lava fissure and drifting ash
	 * plume.
	 */
	private static SymbolDef iconVolcano() {
		PathData shadow = PathData.ellipse(1.2, 6.2, 11.4, 2.4);
		PathData plumeOuter = PathData.builder().moveTo(-1.8, -7.4).quadTo(-4.2, -11.4, -0.6, -13.4)
				.quadTo(3.4, -15.6, 8.4, -13.6).quadTo(11.6, -12.2, 9.8, -9.8).quadTo(6.4, -10.8, 3.2, -9.4)
				.quadTo(1.8, -8.4, 1.8, -7.4).close().build();
		PathData coneLeft = PathData.builder().moveTo(-11.4, 6.0).lineTo(-6.2, -1.6).lineTo(-3.4, -7.2)
				.lineTo(0.2, -6.2).lineTo(-1.2, 6.0).close().build();
		PathData coneRight = PathData.builder().moveTo(0.2, -6.2).lineTo(3.4, -7.2).lineTo(6.4, -1.4).lineTo(11.6, 6.0)
				.lineTo(-1.2, 6.0).close().build();
		PathData caldera = PathData.ellipse(0.0, -7.0, 3.4, 1.3);
		PathData lavaCore = PathData.ellipse(0.0, -7.0, 2.0, 0.75);
		PathData lavaFlow = PathData.builder().moveTo(-0.8, -6.4).lineTo(-2.2, -2.4).lineTo(-0.6, 0.8).lineTo(-2.6, 4.4)
				.moveTo(1.4, -6.4).lineTo(3.0, -2.0).lineTo(2.0, 1.2).build();
		PathData outline = PathData.builder().moveTo(-11.4, 6.0).lineTo(-6.2, -1.6).lineTo(-3.4, -7.2)
				.quadTo(0.0, -5.8, 3.4, -7.2).lineTo(6.4, -1.4).lineTo(11.6, 6.0).moveTo(-6.2, -1.6).lineTo(-7.6, 4.6)
				.moveTo(6.4, -1.4).lineTo(8.2, 4.8).build();
		return new SymbolDef("icon-volcano",
				List.of(new Fill(shadow, INK, 0.24, false), new Fill(plumeOuter, VOLCANO_ASH, 0.56, false),
						new Fill(coneLeft, OBSIDIAN_LIGHT, 1.0, false), new Fill(coneRight, OBSIDIAN, 1.0, false),
						new Fill(caldera, FLAME, 1.0, false), new Fill(lavaCore, GOLD, 1.0, false),
						new Stroke(lavaFlow, FLAME, 0.95, 1.25), new Stroke(outline, INK, 1.0, 0.92)));
	}

	/**
	 * OASIS: Sun-warmed sand basin holding a turquoise desert spring framed by swaying date-palms.
	 */
	private static SymbolDef iconOasis() {
		PathData sand = PathData.ellipse(0.0, 4.0, 10.8, 4.2);
		PathData pool = PathData.ellipse(0.0, 4.0, 7.6, 2.7);
		PathData sheen = PathData.builder().moveTo(-4.4, 3.8).quadTo(-1.0, 2.8, 2.8, 3.6).build();
		PathData trunks = PathData.builder().moveTo(-5.8, 2.8).quadTo(-7.2, -1.6, -5.2, -5.4).moveTo(5.8, 2.6)
				.quadTo(7.4, -1.4, 5.4, -5.0).moveTo(-1.6, 1.8).quadTo(-2.4, -2.2, -0.4, -6.8).build();
		PathData fronds = PathData.builder()
				// left palm
				.moveTo(-5.2, -5.4).quadTo(-8.8, -6.8, -10.2, -4.0).moveTo(-5.2, -5.4).quadTo(-7.6, -8.6, -4.4, -8.8)
				.moveTo(-5.2, -5.4).quadTo(-2.2, -7.2, -1.8, -4.4)
				// center tall palm
				.moveTo(-0.4, -6.8).quadTo(-4.4, -8.8, -5.2, -6.2).moveTo(-0.4, -6.8).quadTo(0.2, -10.4, 3.2, -9.2)
				.moveTo(-0.4, -6.8).quadTo(3.2, -7.8, 4.0, -5.0)
				// right palm
				.moveTo(5.4, -5.0).quadTo(2.4, -6.8, 1.8, -4.0).moveTo(5.4, -5.0).quadTo(6.6, -8.4, 9.6, -7.2)
				.moveTo(5.4, -5.0).quadTo(9.2, -5.8, 10.4, -3.0).build();
		return new SymbolDef("icon-oasis",
				List.of(new Fill(sand, DUNE_LIGHT, 0.85, false), new Fill(pool, RIVER_BLUE, 0.92, false),
						new Stroke(pool, WAVE_INK, 0.88, 0.72), new Stroke(sheen, SHORE_BAND, 0.75, 0.75),
						new Stroke(trunks, TIMBER_DARK, 1.0, 1.35), new Stroke(fronds, PALM_DARK, 0.95, 1.65),
						new Stroke(fronds, PALM_GREEN, 0.92, 0.95)));
	}

	/**
	 * MINE: Heavy timber-framed dark adit portal cut into a craggy hill with rails and ore heap.
	 */
	private static SymbolDef iconMine() {
		PathData shadow = PathData.ellipse(0.8, 5.6, 10.6, 2.4);
		PathData hill = PathData.builder().moveTo(-10.8, 5.2).lineTo(-8.2, -1.2).lineTo(-3.4, -6.4).lineTo(2.4, -7.0)
				.lineTo(7.8, -2.4).lineTo(10.8, 5.2).close().build();
		PathData hillShade = PathData.builder().moveTo(2.4, -7.0).lineTo(7.8, -2.4).lineTo(10.8, 5.2).lineTo(3.6, 5.2)
				.lineTo(3.4, -2.2).close().build();
		PathData adit = PathData.rect(-3.6, -1.6, 7.2, 6.8);
		PathData timber = PathData.builder().moveTo(-4.4, 5.2).lineTo(-4.4, -2.2).lineTo(4.4, -2.2).lineTo(4.4, 5.2)
				.moveTo(-5.0, -2.2).lineTo(5.0, -2.2).build();
		PathData rails = PathData.builder().moveTo(-1.8, 5.2).lineTo(-3.2, 8.2).moveTo(1.8, 5.2).lineTo(3.2, 8.2)
				.moveTo(-2.4, 6.4).lineTo(2.4, 6.4).moveTo(-2.8, 7.6).lineTo(2.8, 7.6).build();
		PathData oreHeap = PathData.builder().moveTo(5.4, 5.4).lineTo(7.6, 2.4).lineTo(10.2, 5.4).close().build();
		PathData pick = PathData.builder().moveTo(-8.6, 4.6).lineTo(-5.8, -0.8).moveTo(-8.6, -0.4)
				.quadTo(-6.2, -1.8, -4.8, 0.4).build();
		return new SymbolDef("icon-mine",
				List.of(new Fill(shadow, INK, 0.22, false), new Fill(hill, PEAK_LIGHT, 1.0, false),
						new Fill(hillShade, PEAK_SHADE, 0.94, false), new Fill(adit, INK, 0.96, false),
						new Fill(oreHeap, STONE_DARK, 1.0, false), new Stroke(hill, PEAK_INK, 1.0, 0.9),
						new Stroke(timber, TIMBER, 1.0, 1.8), new Stroke(timber, TIMBER_DARK, 0.95, 0.72),
						new Stroke(rails, OBSIDIAN, 0.92, 0.85), new Stroke(oreHeap, INK, 0.9, 0.7),
						new Stroke(pick, TIMBER_DARK, 0.95, 0.95)));
	}

	/**
	 * PORT: Heraldic maritime anchor over gentle harbor wave ripples for major ports and naval
	 * anchorages.
	 */
	private static SymbolDef iconPort() {
		PathData ripples = PathData.builder().moveTo(-9.2, 6.4).quadTo(-4.6, 5.0, 0.0, 6.4).quadTo(4.6, 7.8, 9.2, 6.4)
				.build();
		PathData ring = PathData.circle(0.0, -7.8, 1.8);
		PathData stock = PathData.builder().moveTo(-5.2, -4.4).lineTo(5.2, -4.4).build();
		PathData shank = PathData.builder().moveTo(0.0, -6.0).lineTo(0.0, 5.4).build();
		PathData arms = PathData.builder().moveTo(-6.8, 0.8).quadTo(-5.4, 5.8, 0.0, 5.4).quadTo(5.4, 5.8, 6.8, 0.8)
				.build();
		PathData flukeL = PathData.builder().moveTo(-7.2, 0.0).lineTo(-8.4, 2.8).lineTo(-5.4, 2.0).close().build();
		PathData flukeR = PathData.builder().moveTo(7.2, 0.0).lineTo(8.4, 2.8).lineTo(5.4, 2.0).close().build();
		return new SymbolDef("icon-port",
				List.of(new Stroke(ripples, SHORE_BAND, 0.85, 2.4), new Stroke(ripples, WAVE_INK, 0.88, 0.9),
						new Stroke(arms, HALO, 0.88, 3.4), new Stroke(shank, HALO, 0.88, 3.2),
						new Stroke(stock, HALO, 0.88, 3.0), new Stroke(arms, COMPASS_NAVY_DEEP, 1.0, 1.85),
						new Stroke(shank, COMPASS_NAVY_DEEP, 1.0, 1.85), new Stroke(stock, TIMBER_DARK, 1.0, 1.75),
						new Stroke(ring, COMPASS_NAVY_DEEP, 1.0, 1.45), new Fill(flukeL, COMPASS_NAVY_DEEP, 1.0, false),
						new Fill(flukeR, COMPASS_NAVY_DEEP, 1.0, false)));
	}

	// =========================================================================
	// Ornate Celestial Navy & Gilded-Brass Astrolabe Compass Rose
	// =========================================================================

	private static SymbolDef compassOrnate() {
		List<Primitive> p = new ArrayList<>();

		// 1. Delicate concentric outer astrolabe rings (open over the sea)
		p.add(new Stroke(PathData.circle(0, 0, 57.5), COMPASS_NAVY_DEEP, 0.88, 1.05));
		p.add(new Stroke(PathData.circle(0, 0, 56.3), SHORE_BAND, 0.28, 0.65));
		p.add(new Stroke(PathData.circle(0, 0, 55.1), COMPASS_NAVY_DEEP, 0.62, 0.6));
		p.add(new Stroke(PathData.circle(0, 0, 39.2), COMPASS_NAVY_DEEP, 0.34, 0.5));

		// Subtle 45° diagonal astrolabe hairlines + filigree diamond knots on the outer ring
		for (int deg : new int[] {45, 135, 225, 315}) {
			PathData ray = PathData.builder().moveTo(0, -39.5).lineTo(0, -61.0).build().transformed(0, 0, 1.0, deg);
			PathData knot = PathData.builder().moveTo(0, -61.8).lineTo(2.4, -56.3).lineTo(0, -51.4).lineTo(-2.4, -56.3)
					.close().build().transformed(0, 0, 1.0, deg);
			PathData arcL = PathData.builder().moveTo(-5.8, -55.0).quadTo(-3.0, -58.8, 0.0, -56.3).build()
					.transformed(0, 0, 1.0, deg);
			PathData arcR = PathData.builder().moveTo(5.8, -55.0).quadTo(3.0, -58.8, 0.0, -56.3).build().transformed(0,
					0, 1.0, deg);
			PathData pearl = PathData.circle(0, -56.3, 1.1).transformed(0, 0, 1.0, deg);
			p.add(new Stroke(ray, COMPASS_NAVY_DEEP, 0.52, 0.55));
			p.add(new Stroke(arcL, COMPASS_NAVY_DEEP, 0.55, 0.55));
			p.add(new Stroke(arcR, COMPASS_NAVY_DEEP, 0.55, 0.55));
			p.add(new Fill(knot, COMPASS_NAVY_DEEP, 0.9, false));
			p.add(new Fill(pearl, COMPASS_GOLD_LIGHT, 0.95, false));
		}

		// Tiny 4-point celestial starlets along the 22.5° intervals inside the astrolabe ring
		for (int k = 0; k < 8; k++) {
			double deg = 22.5 + k * 45.0;
			PathData starlet = PathData.builder().moveTo(0, -49.2).lineTo(0.85, -47.5).lineTo(2.4, -46.8)
					.lineTo(0.85, -46.1).lineTo(0, -44.4).lineTo(-0.85, -46.1).lineTo(-2.4, -46.8).lineTo(-0.85, -47.5)
					.close().build().transformed(0, 0, 1.0, deg);
			p.add(new Fill(starlet, COMPASS_NAVY_DEEP, 0.62, false));
		}

		// Crown arrow finial atop the outer astrolabe ring at North & subtle tail marker at South
		PathData northCrown = PathData.builder().moveTo(0, -64.4).lineTo(3.2, -57.8).lineTo(0, -59.2)
				.lineTo(-3.2, -57.8).close().build();
		PathData southTail = PathData.builder().moveTo(0, 62.0).lineTo(2.4, 57.6).lineTo(-2.4, 57.6).close().build();
		p.add(new Fill(northCrown, COMPASS_GOLD_MID, 1.0, false));
		p.add(new Stroke(northCrown, COMPASS_NAVY_DEEP, 0.95, 0.72));
		p.add(new Fill(southTail, COMPASS_NAVY_DEEP, 0.78, false));

		// 2. Soft drop shadow beneath the central midnight-navy & gold medallion
		p.add(new Fill(PathData.circle(1.8, 2.2, 31.4), COMPASS_NAVY_DEEP, 0.24, false));

		// 3. Outer razor-sharp navy spires with gilded flared shoulders piercing from the bezel
		for (int deg : new int[] {45, 135, 225, 315}) {
			PathData spire = PathData.builder().moveTo(0, -41.2).lineTo(2.1, -30.0).lineTo(0, -28.0).lineTo(-2.1, -30.0)
					.close().build().transformed(0, 0, 1.0, deg);
			PathData shoulder = PathData.builder().moveTo(0, -35.8).lineTo(3.2, -30.6).lineTo(0, -29.2)
					.lineTo(-3.2, -30.6).close().build().transformed(0, 0, 1.0, deg);
			p.add(new Fill(shoulder, COMPASS_GOLD_MID, 1.0, false));
			p.add(new Stroke(shoulder, COMPASS_NAVY_DEEP, 0.9, 0.6));
			p.add(new Fill(spire, COMPASS_NAVY_DEEP, 1.0, false));
			p.add(new Stroke(PathData.builder().moveTo(0, -39.2).lineTo(0, -30.5).build().transformed(0, 0, 1.0, deg),
					COMPASS_GOLD_LIGHT, 0.7, 0.55));
		}
		for (int deg : new int[] {0, 90, 180, 270}) {
			double tip = deg == 0 ? -44.6 : -43.2;
			PathData shoulder = PathData.builder().moveTo(0, -37.2).lineTo(4.0, -30.4).lineTo(0, -29.0)
					.lineTo(-4.0, -30.4).close().build().transformed(0, 0, 1.0, deg);
			PathData spire = PathData.builder().moveTo(0, tip).lineTo(2.5, -29.8).lineTo(0, -28.0).lineTo(-2.5, -29.8)
					.close().build().transformed(0, 0, 1.0, deg);
			PathData centerLine = PathData.builder().moveTo(0, tip + 2.2).lineTo(0, -30.2).build().transformed(0, 0,
					1.0, deg);
			p.add(new Fill(shoulder, COMPASS_GOLD_MID, 1.0, false));
			p.add(new Stroke(shoulder, COMPASS_NAVY_DEEP, 0.92, 0.65));
			p.add(new Fill(spire, COMPASS_NAVY_DEEP, 1.0, false));
			p.add(new Stroke(centerLine, COMPASS_GOLD_LIGHT, 0.78, 0.62));
		}

		// 4. Deep midnight-navy enamel dial + burnished antique-gold double bezel ring
		p.add(new Fill(PathData.circle(0, 0, 27.6), COMPASS_NAVY, 1.0, false));
		// Subtle recessed dark-navy outer shadow rim inside the enamel disc
		PathData innerRimShade = PathData.builder().append(PathData.circle(0, 0, 27.4))
				.append(PathData.circle(0, 0, 24.4)).build();
		p.add(new Fill(innerRimShade, COMPASS_NAVY_DEEP, 0.52, true));

		// Fine engraved golden astronomical hairlines & ticks inside the navy dial
		p.add(new Stroke(PathData.circle(0, 0, 24.4), COMPASS_GOLD_MID, 0.82, 0.62));
		p.add(new Stroke(PathData.circle(0, 0, 12.0), COMPASS_GOLD_LIGHT, 0.85, 0.62));
		PathData.Builder innerTicks = PathData.builder();
		for (int i = 0; i < 32; i++) {
			double rad = CartoMath.degToRad(i * 11.25);
			double c = StrictMath.cos(rad);
			double s = StrictMath.sin(rad);
			double r0 = (i & 1) == 0 ? 22.6 : 23.3;
			innerTicks.moveTo(c * r0, s * r0).lineTo(c * 24.4, s * 24.4);
		}
		p.add(new Stroke(innerTicks.build(), COMPASS_GOLD_MID, 0.68, 0.52));

		// Burnished antique-gold bezel ring (annulus r=27.2..30.6) with subtle outer degree ticks
		PathData bezel = PathData.builder().append(PathData.circle(0, 0, 30.6)).append(PathData.circle(0, 0, 27.2))
				.build();
		p.add(new Fill(bezel, COMPASS_GOLD_MID, 1.0, true));
		p.add(new Stroke(PathData.circle(0, 0, 29.3), COMPASS_GOLD_LIGHT, 0.75, 0.85));
		p.add(new Stroke(PathData.circle(0, 0, 30.6), COMPASS_NAVY_DEEP, 1.0, 0.92));
		p.add(new Stroke(PathData.circle(0, 0, 27.2), COMPASS_NAVY_DEEP, 1.0, 0.88));
		PathData.Builder bezelTicks = PathData.builder();
		for (int i = 0; i < 32; i++) {
			double rad = CartoMath.degToRad(i * 11.25);
			double c = StrictMath.cos(rad);
			double s = StrictMath.sin(rad);
			double r1 = (i & 1) == 0 ? 32.6 : 31.8;
			bezelTicks.moveTo(c * 30.6, s * 30.6).lineTo(c * r1, s * r1);
		}
		p.add(new Stroke(bezelTicks.build(), COMPASS_NAVY_DEEP, 0.65, 0.58));

		// 5. Eight delicate gleaming golden sun-ray spikes peeking out from the inner celestial ring
		for (int k = 0; k < 8; k++) {
			double deg = 22.5 + k * 45.0;
			PathData rayL = PathData.builder().moveTo(0, -14.8).lineTo(0, 0).lineTo(-1.8, -8.8).close().build()
					.transformed(0, 0, 1.0, deg);
			PathData rayR = PathData.builder().moveTo(0, -14.8).lineTo(1.8, -8.8).lineTo(0, 0).close().build()
					.transformed(0, 0, 1.0, deg);
			p.add(new Fill(rayL, COMPASS_BRONZE, 0.95, false));
			p.add(new Fill(rayR, COMPASS_GOLD_LIGHT, 0.95, false));
			p.add(new Stroke(PathData.builder().moveTo(0, -14.8).lineTo(1.8, -8.8).lineTo(0, 0).lineTo(-1.8, -8.8)
					.close().build().transformed(0, 0, 1.0, deg), COMPASS_BRONZE_DARK, 0.85, 0.45));
		}

		// 6. Faceted burnished-gold 4-point intercardinal star (45°, 135°, 225°, 315°)
		for (int deg : new int[] {45, 135, 225, 315}) {
			PathData sh = PathData.builder().moveTo(0, -21.8).lineTo(3.4, -4.6).lineTo(0, 0).lineTo(-3.4, -4.6).close()
					.build().transformed(0.7, 0.9, 1.0, deg);
			PathData shaded = PathData.builder().moveTo(0, -21.8).lineTo(0, 0).lineTo(-3.4, -4.6).close().build()
					.transformed(0, 0, 1.0, deg);
			PathData sunlit = PathData.builder().moveTo(0, -21.8).lineTo(3.4, -4.6).lineTo(0, 0).close().build()
					.transformed(0, 0, 1.0, deg);
			PathData outline = PathData.builder().moveTo(0, -21.8).lineTo(3.4, -4.6).lineTo(0, 0).lineTo(-3.4, -4.6)
					.close().moveTo(0, -21.8).lineTo(0, 0).build().transformed(0, 0, 1.0, deg);
			p.add(new Fill(sh, COMPASS_NAVY_DEEP, 0.55, false));
			p.add(new Fill(shaded, COMPASS_BRONZE, 1.0, false));
			p.add(new Fill(sunlit, COMPASS_GOLD_LIGHT, 1.0, false));
			p.add(new Stroke(outline, COMPASS_BRONZE_DARK, 0.92, 0.62));
		}

		// 7. Hero gleaming faceted burnished-gold 4-point cardinal star (N, E, S, W)
		for (int deg : new int[] {0, 90, 180, 270}) {
			double tip = deg == 0 ? -28.4 : -27.4;
			PathData sh = PathData.builder().moveTo(0, tip).lineTo(4.6, -5.6).lineTo(0, 0).lineTo(-4.6, -5.6).close()
					.build().transformed(0.9, 1.1, 1.0, deg);
			PathData shaded = PathData.builder().moveTo(0, tip).lineTo(0, 0).lineTo(-4.6, -5.6).close().build()
					.transformed(0, 0, 1.0, deg);
			PathData sunlit = PathData.builder().moveTo(0, tip).lineTo(4.6, -5.6).lineTo(0, 0).close().build()
					.transformed(0, 0, 1.0, deg);
			PathData ridgeGlint = PathData.builder().moveTo(0.45, tip * 0.85).lineTo(0.45, -2.0).build().transformed(0,
					0, 1.0, deg);
			PathData outline = PathData.builder().moveTo(0, tip).lineTo(4.6, -5.6).lineTo(0, 0).lineTo(-4.6, -5.6)
					.close().moveTo(0, tip).lineTo(0, 0).build().transformed(0, 0, 1.0, deg);
			p.add(new Fill(sh, COMPASS_NAVY_DEEP, 0.62, false));
			p.add(new Fill(shaded, COMPASS_BRONZE, 1.0, false));
			p.add(new Fill(sunlit, COMPASS_GOLD_LIGHT, 1.0, false));
			p.add(new Stroke(ridgeGlint, HALO, 0.62, 0.55));
			p.add(new Stroke(outline, COMPASS_BRONZE_DARK, 0.95, 0.7));
		}

		// Crisp tiny gleaming brass center vertex dot tying all 8 star crests together
		p.add(new Fill(PathData.circle(0, 0, 1.4), COMPASS_GOLD_LIGHT, 1.0, false));
		p.add(new Stroke(PathData.circle(0, 0, 1.4), COMPASS_BRONZE_DARK, 0.85, 0.45));

		return new SymbolDef("compass-ornate", p);
	}

	// =========================================================================
	// Plan-View Settlement & Site Architectural Stamps (Phase 2)
	// =========================================================================

	/** Top-down shaded tree canopy for site/settlement woods and parkland precincts. */
	private static SymbolDef planCrown() {
		PathData shadow = PathData.circle(1.4, 1.8, 5.2);
		PathData canopy = PathData.circle(0.0, 0.0, 5.2);
		PathData shade = PathData.builder().moveTo(2.4, -4.4).quadTo(5.6, -1.2, 4.4, 2.8).quadTo(1.6, 5.4, -2.6, 4.4)
				.quadTo(1.2, 2.4, 2.2, -0.4).quadTo(2.8, -2.4, 2.4, -4.4).close().build();
		PathData hi = PathData.builder().moveTo(-3.2, -1.6).quadTo(-1.8, -3.6, 0.8, -3.0).build();
		return new SymbolDef("crown",
				List.of(new Fill(shadow, INK, 0.24, false), new Fill(canopy, TREE_OAK_MID, 1.0, false),
						new Fill(shade, TREE_OAK_SHADE, 0.72, false), new Stroke(hi, TREE_OAK_LIGHT, 0.9, 0.9),
						new Stroke(canopy, TREE_INK, 0.92, 0.72)));
	}

	/** Compact plan-view orchard tree canopy. */
	private static SymbolDef planCrownSmall() {
		PathData shadow = PathData.circle(1.1, 1.4, 3.8);
		PathData canopy = PathData.circle(0.0, 0.0, 3.8);
		PathData shade = PathData.builder().moveTo(1.6, -3.2).quadTo(4.0, -0.8, 3.2, 2.0).quadTo(1.0, 3.8, -1.8, 3.2)
				.quadTo(1.0, 1.6, 1.8, -0.4).close().build();
		PathData hi = PathData.builder().moveTo(-2.2, -1.0).quadTo(-1.2, -2.5, 0.6, -2.1).build();
		return new SymbolDef("crown-small",
				List.of(new Fill(shadow, INK, 0.22, false), new Fill(canopy, TREE_WARM_MID, 1.0, false),
						new Fill(shade, TREE_WARM_SHADE, 0.70, false), new Stroke(hi, TREE_OAK_LIGHT, 0.85, 0.75),
						new Stroke(canopy, TREE_INK, 0.9, 0.65)));
	}

	/** Circular masonry bastion tower anchored along a fortified curtain wall. */
	private static SymbolDef wallTower() {
		PathData shadow = PathData.circle(1.8, 2.2, 6.8);
		PathData outer = PathData.circle(0.0, 0.0, 6.6);
		PathData parapet = PathData.circle(0.0, 0.0, 3.6);
		PathData center = PathData.circle(0.0, 0.0, 1.3);
		return new SymbolDef("wall-tower",
				List.of(new Fill(shadow, INK, 0.30, false), new Fill(outer, STONE_LIGHT, 1.0, false),
						new Fill(parapet, STONE_MID, 0.85, false), new Fill(center, STONE_DARK, 0.9, false),
						new Stroke(outer, INK, 1.0, 1.25), new Stroke(parapet, INK, 0.8, 0.68)));
	}

	/** Fortified twin-turret gatehouse piercing a wall (oriented along wall tangent). */
	private static SymbolDef wallGate() {
		PathData shadow = PathData.rect(-10.0 + 1.6, -6.5 + 2.0, 20.0, 13.0);
		PathData body = PathData.rect(-10.0, -6.5, 20.0, 13.0);
		PathData turretL = PathData.circle(-8.6, 0.0, 5.4);
		PathData turretR = PathData.circle(8.6, 0.0, 5.4);
		PathData roadway = PathData.rect(-3.2, -7.2, 6.4, 14.4);
		PathData archLines = PathData.builder().moveTo(-3.2, -6.5).lineTo(-3.2, 6.5).moveTo(3.2, -6.5).lineTo(3.2, 6.5)
				.build();
		return new SymbolDef("wall-gate",
				List.of(new Fill(shadow, INK, 0.30, false), new Fill(body, STONE_MID, 1.0, false),
						new Fill(turretL, STONE_LIGHT, 1.0, false), new Fill(turretR, STONE_LIGHT, 1.0, false),
						new Stroke(body, INK, 1.0, 1.15), new Stroke(turretL, INK, 1.0, 1.1),
						new Stroke(turretR, INK, 1.0, 1.1), new Fill(roadway, CartoStyle.SITE_ROAD_FILL, 1.0, false),
						new Stroke(archLines, INK, 0.95, 0.95)));
	}
}
