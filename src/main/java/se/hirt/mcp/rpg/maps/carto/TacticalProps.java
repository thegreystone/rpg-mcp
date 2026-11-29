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

import se.hirt.mcp.rpg.maps.MapPropCatalog;
import se.hirt.mcp.rpg.maps.carto.DrawingList.Fill;
import se.hirt.mcp.rpg.maps.carto.DrawingList.PathData;
import se.hirt.mcp.rpg.maps.carto.DrawingList.Primitive;
import se.hirt.mcp.rpg.maps.carto.DrawingList.Stroke;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Hand-inked top-down vector props for tactical maps, emitting strictly {@link Fill} and
 * {@link Stroke} primitives in local prop feet transformed into canvas reference pixels.
 * <p>
 * Supports orthogonal surface finishes ({@code OAK}, {@code MAHOGANY}, {@code WALNUT},
 * {@code SPRUCE}, {@code PINE}, {@code WEATHERED_WOOD}, {@code EBONY}, {@code MARBLE},
 * {@code GRANITE}, {@code SANDSTONE}, {@code BASALT}, {@code OBSIDIAN}), visual prop
 * {@code variant}s ({@code RUSTIC}, {@code ORNATE}, {@code FEAST}, {@code STUDY}, {@code BROKEN},
 * {@code COOKING}, {@code FORGE}, {@code COT}, {@code DOUBLE}, {@code CANOPY}, {@code FUR},
 * {@code TATTERED}, {@code SCROLLS}, {@code APOTHECARY}, {@code CUSHIONED}, {@code THRONE},
 * {@code STRONGBOX}, {@code ARCANE}, {@code BLOOD}, {@code AUTUMN}, {@code SNOWY}, {@code WILLOW},
 * {@code PALM}, {@code DEAD}, {@code COVERED}, {@code PAVILION}, {@code LEAN_TO}), and
 * {@code last_known} memory ghosting.
 * <p>
 * Pure deterministic math ({@link StrictMath} + {@link CartoMath}); zero AWT or raster shaders.
 */
final class TacticalProps {

	private static final int INK = 0x261e17;
	private static final int SHADOW = 0x1a1510;
	private static final int WOOD_MID = 0x8e633b;
	private static final int WOOD_DARK = 0x5d3d23;
	private static final int STONE_MID = 0x999488;
	private static final int STONE_DARK = 0x67635a;
	private static final int IRON = 0x43484e;
	private static final int BRASS = 0xc89a3f;
	private static final int MEMORY_SLATE = 0x586878;

	private TacticalProps() {
	}

	/**
	 * Renders one prop centered at canvas {@code (cx, cy)} with pixel-per-foot {@code ppf}, world
	 * dimensions {@code (wFt, hFt)}, clockwise rotation {@code rotDeg}, optional tint RGB, and full
	 * raw item map for options ({@code finish}, {@code variant}, {@code seats}, {@code seating},
	 * {@code clutter}, {@code state}, {@code last_known}).
	 */
	static void emit(
		List<Primitive> out, String propId, double cx, double cy, double ppf, double wFt, double hFt, double rotDeg,
		Integer tintRgb, boolean contrast, Map<String, Object> item, long seed) {
		String id = propId == null ? "" : propId.toLowerCase(Locale.ROOT);
		double hw = Math.max(0.4, wFt * 0.5);
		double hh = Math.max(0.4, hFt * 0.5);
		String state = String.valueOf(item.getOrDefault("state", "INTACT")).toUpperCase(Locale.ROOT);
		boolean lit = !("EXTINGUISHED".equals(state) || "OFF".equals(state) || "DESTROYED".equals(state));
		boolean clutter = Boolean.TRUE.equals(item.get("clutter"));
		boolean lastKnown = Boolean.TRUE.equals(item.get("last_known"));
		int seats = item.get("seats") instanceof Number n ? Math.max(0, Math.min(12, n.intValue())) : 0;
		String seating = item.get("seating") == null ? "" : item.get("seating").toString().toLowerCase(Locale.ROOT);
		int tint = tintRgb == null ? -1 : (tintRgb & 0xffffff);
		String finish = MapPropCatalog.resolveFinish(item);
		String variant = MapPropCatalog.resolveVariant(item);
		int clothTint = resolveClothTint(item, tint, finish);

		List<Primitive> target = lastKnown ? new ArrayList<>() : out;
		Xf xf = new Xf(cx, cy, ppf, rotDeg);
		double line = Math.max(0.75, Math.min(1.6, ppf * 0.055));

		switch (id) {
		case "bar_counter" -> drawBarCounter(target, xf, hw, hh, tint, finish, variant, line, contrast, seed);
		case "hearth" -> drawHearth(target, xf, hw, hh, finish, variant, lit, line, contrast, seed);
		case "table_round" -> drawTableRound(target, xf, Math.min(hw, hh), tint, clothTint, finish, variant, seats,
				clutter, line, contrast, seed);
		case "table_rect" -> drawTableRect(target, xf, hw, hh, tint, clothTint, finish, variant, seats, seating,
				clutter, line, contrast, seed);
		case "chair" -> drawChair(target, xf, hw, hh, tint, clothTint, finish, variant, line, contrast);
		case "stool" -> drawStool(target, xf, Math.min(hw, hh), tint, finish, line, contrast);
		case "bench" -> drawBench(target, xf, hw, hh, tint, finish, line, contrast);
		case "bed" -> drawBed(target, xf, hw, hh, clothTint, finish, variant, line, contrast);
		case "desk" -> drawDesk(target, xf, hw, hh, tint, clothTint, finish, seats, line, contrast, seed);
		case "wardrobe" -> drawWardrobe(target, xf, hw, hh, tint, finish, line, contrast, seed);
		case "washstand" -> drawWashstand(target, xf, hw, hh, tint, finish, line, contrast);
		case "bookshelf" -> drawBookshelf(target, xf, hw, hh, tint, finish, variant, line, contrast, seed);
		case "chandelier" -> drawChandelier(target, xf, Math.min(hw, hh), lit, line, contrast);
		case "stage" -> drawStage(target, xf, hw, hh, tint, finish, clutter, line, contrast, seed);
		case "window" -> drawWindow(target, xf, hw, hh, finish, line, contrast);
		case "trapdoor" -> drawTrapdoor(target, xf, hw, hh, tint, finish, state, line, contrast, seed);
		case "stairs_spiral" -> drawSpiralStairs(target, xf, Math.min(hw, hh), finish, line, contrast);
		case "chimney_flue" -> drawChimneyFlue(target, xf, hw, hh, tint, finish, line, contrast, seed);
		case "privy" -> drawPrivy(target, xf, hw, hh, tint, finish, line, contrast);
		case "rug" -> drawRug(target, xf, hw, hh, tint >= 0 ? tint : 0x8e3232, false, variant, line, contrast, seed);
		case "carpet_runner" ->
			drawRug(target, xf, hw, hh, tint >= 0 ? tint : 0x6f3e8c, true, variant, line, contrast, seed);
		case "crate" -> drawCrate(target, xf, hw, hh, tint, finish, line, contrast);
		case "barrel" -> drawBarrel(target, xf, Math.min(hw, hh), tint, finish, line, contrast, seed);
		case "chest" -> drawChest(target, xf, hw, hh, tint, finish, variant, state, line, contrast);
		case "pillar_round" -> drawPillarRound(target, xf, Math.min(hw, hh), tint, finish, line, contrast, seed);
		case "pillar_square" -> drawPillarSquare(target, xf, hw, hh, tint, finish, line, contrast, seed);
		case "altar" -> drawAltar(target, xf, hw, hh, clothTint, finish, variant, line, contrast, seed);
		case "brazier" -> drawBrazier(target, xf, Math.min(hw, hh), lit, line, contrast, seed);
		case "torch_sconce" -> drawTorchSconce(target, xf, Math.min(hw, hh), lit, line, contrast);
		case "lantern" -> drawLantern(target, xf, Math.min(hw, hh), lit, line, contrast);
		case "statue" -> drawStatue(target, xf, Math.min(hw, hh), tint, finish, line, contrast);
		case "fountain" -> drawFountain(target, xf, Math.min(hw, hh), finish, line, contrast, seed);
		case "sarcophagus" -> drawSarcophagus(target, xf, hw, hh, tint, finish, line, contrast, seed);
		case "rubble" -> drawRubble(target, xf, hw, hh, finish, line, contrast, seed);
		case "pit" -> drawPit(target, xf, hw, hh, line, contrast);
		case "weapon_rack" -> drawWeaponRack(target, xf, hw, hh, finish, line, contrast);
		case "anvil" -> drawAnvil(target, xf, hw, hh, line, contrast);
		case "cauldron" -> drawCauldron(target, xf, Math.min(hw, hh), tint, line, contrast);
		case "tree" -> drawBroadleafTree(target, xf, hw, hh, tint, variant, line, contrast, seed);
		case "pine_tree" -> drawPineTree(target, xf, hw, hh, tint, variant, line, contrast, seed);
		case "bush" -> drawBush(target, xf, hw, hh, tint, line, contrast, seed);
		case "boulder" -> drawBoulder(target, xf, hw, hh, finish, line, contrast, seed);
		case "stump" -> drawStump(target, xf, Math.min(hw, hh), line, contrast, seed);
		case "campfire" -> drawCampfire(target, xf, Math.min(hw, hh), lit, line, contrast, seed);
		case "tent" -> drawTent(target, xf, hw, hh, clothTint, variant, line, contrast);
		case "wagon" -> drawWagon(target, xf, hw, hh, tint, finish, variant, line, contrast, seed);
		case "well" -> drawWell(target, xf, Math.min(hw, hh), finish, line, contrast);
		case "trough" -> drawTrough(target, xf, hw, hh, finish, line, contrast);
		case "hay_bale" -> drawHayBale(target, xf, hw, hh, line, contrast, seed);
		case "stable_stall" -> drawStableStall(target, xf, hw, hh, finish, line, contrast, seed);
		case "woodpile" -> drawWoodpile(target, xf, hw, hh, finish, line, contrast, seed);
		case "rowboat" -> drawRowboat(target, xf, hw, hh, tint, finish, line, contrast);
		case "puddle" -> drawPuddle(target, xf, hw, hh, contrast, seed);
		case "cracks" -> drawCracks(target, xf, hw, hh, line, contrast, seed);
		case "scorch_mark" -> drawScorch(target, xf, hw, hh, contrast, seed);
		case "bloodstain" -> drawBloodstain(target, xf, hw, hh, contrast, seed);
		case "banner" -> drawBanner(target, xf, hw, hh, clothTint, line, contrast);
		case "trap_plate" -> drawTrapPlate(target, xf, hw, hh, line, contrast);
		default -> drawGenericObject(target, xf, hw, hh, tint, finish, line, contrast);
		}

		if (lastKnown) {
			for (Primitive p : target) {
				if (p instanceof Fill f) {
					out.add(new Fill(f.path(), mixRgb(f.rgb(), MEMORY_SLATE, 0.50), f.opacity() * 0.78, f.evenOdd()));
				} else if (p instanceof Stroke s) {
					out.add(new Stroke(s.path(), mixRgb(s.rgb(), MEMORY_SLATE, 0.45), s.opacity() * 0.80, s.width(),
							s.dashes()));
				} else {
					out.add(p);
				}
			}
		}
	}

	/** Maps a named or hex tint onto a wood/cloth/stone base, preserving contrast mode cleanly. */
	static int tintOr(int tint, int fallback, boolean contrast) {
		if (contrast) {
			return 0xdcd9d0;
		}
		return tint >= 0 ? tint : fallback;
	}

	/**
	 * Resolves a wood-surface base colour from an explicit or natural-language finish, falling back
	 * to {@code tint} and then {@code defaultBase}.
	 */
	static int woodColor(String finish, int tint, int defaultBase, boolean contrast) {
		if (contrast) {
			return 0xdcd9d0;
		}
		int byFinish = switch (finish == null ? "" : finish) {
		case "OAK" -> 0x9b6d3f;
		case "MAHOGANY" -> 0x6c3024;
		case "WALNUT", "DARK_WOOD" -> 0x583a22;
		case "SPRUCE" -> 0xc9a56e;
		case "PINE", "BIRCH" -> 0xd5b682;
		case "WEATHERED_WOOD", "DRIFTWOOD" -> 0x8b8479;
		case "EBONY" -> 0x2f2825;
		default -> -1;
		};
		if (byFinish >= 0) {
			return byFinish;
		}
		return tint >= 0 ? tint : defaultBase;
	}

	/**
	 * Resolves a stone-surface base colour from an explicit or natural-language finish, falling
	 * back to {@code tint} and then {@code defaultBase}.
	 */
	static int stoneColor(String finish, int tint, int defaultBase, boolean contrast) {
		if (contrast) {
			return 0xd8d5cc;
		}
		int byFinish = switch (finish == null ? "" : finish) {
		case "MARBLE" -> 0xe2ddd2;
		case "GRANITE" -> 0x727579;
		case "SANDSTONE" -> 0xc79e6a;
		case "BASALT" -> 0x4a4d52;
		case "OBSIDIAN" -> 0x2b2736;
		case "DAMP_STONE" -> 0x767c74;
		case "STONE", "LIMESTONE", "ROUGH_STONE" -> 0x999488;
		default -> -1;
		};
		if (byFinish >= 0) {
			return byFinish;
		}
		return tint >= 0 ? tint : defaultBase;
	}

	/**
	 * Avoids painting cloth elements wood-brown when {@code tint} was solely used to specify a wood
	 * or stone finish (e.g. {@code tint: "MAHOGANY"} on a bed).
	 */
	private static int resolveClothTint(Map<String, Object> item, int tint, String finish) {
		if (tint < 0) {
			return -1;
		}
		Object rawTint = item.get("tint");
		if (rawTint != null && !finish.isEmpty()) {
			String normTint = rawTint.toString().trim().toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9]+", "_");
			if (normTint.equals(finish)) {
				return -1;
			}
		}
		return tint;
	}

	/**
	 * Darkens or lightens a 24-bit RGB colour by factor ({@code <1} darker, {@code >1} lighter).
	 */
	static int adjustRgb(int rgb, double factor) {
		int r = clamp255((int) Math.round(((rgb >>> 16) & 0xff) * factor));
		int g = clamp255((int) Math.round(((rgb >>> 8) & 0xff) * factor));
		int b = clamp255((int) Math.round((rgb & 0xff) * factor));
		return (r << 16) | (g << 8) | b;
	}

	/** Blends two 24-bit RGB colours ({@code t=0 -> a}, {@code t=1 -> b}). */
	static int mixRgb(int a, int b, double t) {
		double u = Math.max(0.0, Math.min(1.0, t));
		int r = clamp255((int) Math.round(((a >>> 16) & 0xff) * (1.0 - u) + ((b >>> 16) & 0xff) * u));
		int g = clamp255((int) Math.round(((a >>> 8) & 0xff) * (1.0 - u) + ((b >>> 8) & 0xff) * u));
		int bl = clamp255((int) Math.round((a & 0xff) * (1.0 - u) + (b & 0xff) * u));
		return (r << 16) | (g << 8) | bl;
	}

	private static int clamp255(int v) {
		return v < 0 ? 0 : Math.min(255, v);
	}

	/**
	 * Independent deterministic uniform {@code [0, 1)} variate derived from {@code (seed, salt)}.
	 */
	static double rand(long seed, long salt) {
		return CartoMath.unitDouble(CartoMath.mix64(seed ^ (salt * 0x9e3779b97f4a7c15L)));
	}

	/**
	 * Adds subtle finish-dependent woodgrain streaks, knots, or polished sheen to a timber surface.
	 */
	private static void addWoodGrain(
		List<Primitive> out, Xf xf, double hw, double hh, int wood, String finish, double line, boolean contrast,
		long seed) {
		if (contrast) {
			return;
		}
		int grainCol = "EBONY".equals(finish) ? adjustRgb(wood, 1.55) : adjustRgb(wood, 0.72);
		boolean glossy = "MAHOGANY".equals(finish) || "WALNUT".equals(finish) || "EBONY".equals(finish);
		boolean knotty = "SPRUCE".equals(finish) || "PINE".equals(finish) || "OAK".equals(finish)
				|| "WEATHERED_WOOD".equals(finish) || finish.isEmpty();
		int lines = Math.max(2, Math.min(5, (int) Math.round(hh * 2.2)));
		for (int i = 0; i < lines; i++) {
			long h = CartoMath.hashLongs(seed, i, 811L);
			double ly = -hh * 0.72 + (hh * 1.44 * (i + 0.5)) / lines;
			double bend = (rand(h, 1) - 0.5) * Math.min(0.32, hh * 0.35);
			PathData.Builder b = PathData.builder();
			double[] p0 = xf.pt(-hw * 0.86, ly);
			double[] ctrl = xf.pt((rand(h, 2) - 0.5) * hw * 0.5, ly + bend);
			double[] p1 = xf.pt(hw * 0.86, ly + bend * 0.35);
			b.moveTo(p0[0], p0[1]).quadTo(ctrl[0], ctrl[1], p1[0], p1[1]);
			out.add(new Stroke(b.build(), grainCol, glossy ? 0.30 : 0.36, line * 0.45));
		}
		if (knotty && hw >= 1.4) {
			long hk = CartoMath.hashLongs(seed, 907L);
			double kx = (rand(hk, 1) - 0.5) * hw * 1.1;
			double ky = (rand(hk, 2) - 0.5) * hh * 0.8;
			out.add(new Stroke(xf.ellipse(kx, ky, 0.24, 0.11), adjustRgb(wood, 0.62), 0.46, line * 0.45));
		}
		if (glossy) {
			// Crisp satin varnish highlight stripe along sunlit NW face
			out.add(new Stroke(xf.line(-hw * 0.78, hh * 0.68, hw * 0.78, hh * 0.68), adjustRgb(wood, 1.50), 0.36,
					line * 0.75));
		}
	}

	/** Adds subtle mineral veining for MARBLE or vitreous specular glints for OBSIDIAN. */
	private static void addStoneTexture(
		List<Primitive> out, Xf xf, double hw, double hh, String finish, double line, boolean contrast, long seed) {
		if (contrast) {
			return;
		}
		if ("MARBLE".equals(finish)) {
			for (int i = 0; i < 3; i++) {
				long h = CartoMath.hashLongs(seed, i, 941L);
				double x0 = -hw * 0.82 + rand(h, 1) * hw * 0.4;
				double y0 = -hh * 0.75 + rand(h, 2) * hh * 1.5;
				double cx = (rand(h, 3) - 0.5) * hw * 0.6;
				double cy = y0 + (rand(h, 4) - 0.5) * hh * 0.65;
				double x1 = hw * 0.4 + rand(h, 5) * hw * 0.42;
				double y1 = cy + (rand(h, 6) - 0.5) * hh * 0.5;
				PathData.Builder b = PathData.builder();
				double[] p0 = xf.pt(x0, y0);
				double[] pc = xf.pt(cx, cy);
				double[] p1 = xf.pt(x1, y1);
				b.moveTo(p0[0], p0[1]).quadTo(pc[0], pc[1], p1[0], p1[1]);
				out.add(new Stroke(b.build(), 0xa9a59c, 0.45, line * 0.5));
			}
		} else if ("OBSIDIAN".equals(finish)) {
			out.add(new Stroke(xf.line(-hw * 0.65, hh * 0.55, -hw * 0.15, hh * 0.75), 0xa89ec8, 0.48, line * 0.75));
			out.add(new Stroke(xf.line(hw * 0.10, -hh * 0.35, hw * 0.55, hh * 0.15), 0x867aa8, 0.34, line * 0.55));
		}
	}

	// =========================================================================
	// Interior Props
	// =========================================================================

	private static void drawBarCounter(
		List<Primitive> out, Xf xf, double hw, double hh, int tint, String finish, String variant, double line,
		boolean contrast, long seed) {
		boolean ornate = "ORNATE".equals(variant);
		int defaultBase = ornate ? 0x622e22 : 0x694326;
		int base = woodColor(finish, tint, defaultBase, contrast);
		int top = adjustRgb(base, "EBONY".equals(finish) ? 1.38 : 1.24);
		int bevel = adjustRgb(base, 0.72);
		double r = Math.min(0.32, hh * 0.25);

		if (!contrast) {
			out.add(new Fill(xf.shadowRoundedRect(-hw, -hh, hw * 2, hh * 2, r, 0.35, 0.42), SHADOW, 0.26));
		}
		out.add(new Fill(xf.roundedRect(-hw, -hh, hw * 2, hh * 2, r), base, 1.0));
		double m = Math.min(0.28, hh * 0.18);
		out.add(new Fill(xf.roundedRect(-hw + m, -hh + m, (hw - m) * 2, (hh - m) * 2, r * 0.6), top, 1.0));
		int planks = Math.max(2, (int) Math.round((hh * 2) / 0.85));
		for (int i = 1; i < planks; i++) {
			double ly = -hh + m + ((hh - m) * 2 * i) / planks;
			out.add(new Stroke(xf.line(-hw + m, ly, hw - m, ly), bevel, 0.48, line * 0.65));
		}
		addWoodGrain(out, xf, hw - m, hh - m, top, finish, line, contrast, seed);
		// Brass patron edge rail along south (front) face (double trim when ornate)
		out.add(new Stroke(xf.line(-hw + 0.35, -hh + 0.22, hw - 0.35, -hh + 0.22), BRASS, 0.88, line * 1.2));
		if (ornate) {
			out.add(new Stroke(
					xf.roundedRect(-hw + m * 0.55, -hh + m * 0.55, (hw - m * 0.55) * 2, (hh - m * 0.55) * 2, r * 0.8),
					BRASS, 0.72, line * 0.75));
		}
		out.add(new Stroke(xf.line(-hw + 0.3, hh - 0.22, hw - 0.3, hh - 0.22), adjustRgb(top, 1.22), 0.55, line * 0.7));
		// Small counter-mounted ale/mead tap keg at east end + coasters, tankards & bottles
		if (!contrast && hw >= 2.5) {
			double kegX = hw - 0.95;
			out.add(new Fill(xf.roundedRect(kegX - 0.52, -0.36, 1.04, 0.72, 0.22), 0x7c4f28, 0.96));
			out.add(new Stroke(xf.line(kegX - 0.24, -0.36, kegX - 0.24, 0.36), IRON, 0.88, line * 0.8));
			out.add(new Stroke(xf.line(kegX + 0.24, -0.36, kegX + 0.24, 0.36), IRON, 0.88, line * 0.8));
			out.add(new Fill(xf.circle(kegX - 0.58, 0, 0.12), BRASS, 0.95));
			out.add(new Stroke(xf.roundedRect(kegX - 0.52, -0.36, 1.04, 0.72, 0.22), INK, 0.88, line * 0.65));

			int items = Math.min(7, Math.max(3, (int) Math.round(hw * 0.65)));
			for (int i = 0; i < items; i++) {
				double t = (i + 0.5) / items;
				double lx = -hw + 0.85 + t * (hw * 2 - 2.6);
				long h = CartoMath.hashLongs(seed, i, 91L);
				double ly = -0.25 + rand(h, 1) * 0.65;
				int kind = (int) (Math.abs(h >>> 8) % 3);
				if (kind == 0) {
					out.add(new Fill(xf.circle(lx, ly, 0.24), ornate ? 0xd2d6dc : 0xb8b8b2, 0.95));
					out.add(new Fill(xf.circle(lx, ly, 0.16), ornate ? 0x9b2d32 : 0xd8a84a, 0.95));
					out.add(new Stroke(xf.circle(lx, ly, 0.24), INK, 0.8, line * 0.55));
				} else if (kind == 1) {
					out.add(new Fill(xf.circle(lx, ly, 0.20), ornate ? 0x4b7e92 : 0x3b6e44, 0.95));
					out.add(new Fill(xf.circle(lx - 0.04, ly + 0.04, 0.08), 0xd8eef6, 0.75));
					out.add(new Stroke(xf.circle(lx, ly, 0.20), INK, 0.75, line * 0.5));
				} else {
					out.add(new Fill(xf.circle(lx, ly, 0.22), 0xc99a44, 0.95));
					out.add(new Fill(xf.circle(lx, ly, 0.13), 0x7b3322, 0.9));
					out.add(new Stroke(xf.circle(lx, ly, 0.22), INK, 0.75, line * 0.5));
				}
			}
		}
		out.add(new Stroke(xf.roundedRect(-hw, -hh, hw * 2, hh * 2, r), INK, 0.92, line * 1.15));
	}

	private static void drawHearth(
		List<Primitive> out, Xf xf, double hw, double hh, String finish, String variant, boolean lit, double line,
		boolean contrast, long seed) {
		boolean cooking = "COOKING".equals(variant);
		boolean ornate = "ORNATE".equals(variant);
		boolean forge = "FORGE".equals(variant);
		String effectiveFinish = !finish.isEmpty() ? finish : (ornate ? "MARBLE" : forge ? "BASALT" : "STONE");
		int stone = stoneColor(effectiveFinish, -1, 0x8e897e, contrast);
		int apron = adjustRgb(stone, "MARBLE".equals(effectiveFinish) ? 0.96 : 1.14);
		int darkStone = adjustRgb(stone, 0.68);

		if (!contrast) {
			out.add(new Fill(xf.shadowRect(-hw, -hh, hw * 2, hh * 2, 0.28, 0.34), SHADOW, 0.26));
		}
		out.add(new Fill(xf.rect(-hw, -hh, hw * 2, hh * 2), stone, 1.0));
		double apronH = hh * 0.46;
		out.add(new Fill(xf.rect(-hw + 0.14, -hh + 0.12, hw * 2 - 0.28, apronH), apron, 0.96));
		addStoneTexture(out, xf, hw * 0.9, hh * 0.9, effectiveFinish, line, contrast, seed);
		out.add(new Stroke(xf.line(-hw, -hh + apronH + 0.12, hw, -hh + apronH + 0.12), darkStone, 0.72, line * 0.75));
		int stones = Math.max(4, (int) Math.round(hw * 2 / 1.35));
		for (int i = 1; i < stones; i++) {
			double lx = -hw + (hw * 2 * i) / stones;
			out.add(new Stroke(xf.line(lx, -hh, lx, -hh + apronH + 0.12), darkStone, 0.72, line * 0.7));
			out.add(new Stroke(xf.line(lx, hh * 0.42, lx, hh), darkStone, 0.72, line * 0.7));
		}
		double fw = hw * 0.72;
		double fy0 = -hh + apronH + 0.06;
		double fh = hh * 1.24;
		out.add(new Stroke(xf.line(-hw, fy0 + fh * 0.5, -fw, fy0 + fh * 0.5), darkStone, 0.72, line * 0.7));
		out.add(new Stroke(xf.line(fw, fy0 + fh * 0.5, hw, fy0 + fh * 0.5), darkStone, 0.72, line * 0.7));
		if (!contrast) {
			out.add(new Fill(xf.ellipse(0, fy0 - 0.14, fw * 0.55, apronH * 0.36), 0x2a221c, 0.22));
		}

		// Recessed firebox
		out.add(new Fill(xf.roundedRect(-fw, fy0, fw * 2, fh, 0.18), 0x221913, 1.0));
		out.add(new Fill(xf.roundedRect(-fw * 0.90, fy0 + 0.10, fw * 1.80, fh - 0.20, 0.14),
				forge ? 0x3a1812 : 0x382417, 0.88));
		out.add(new Stroke(xf.roundedRect(-fw, fy0, fw * 2, fh, 0.18), INK, 0.92, line * 0.95));

		double fcy = fy0 + fh * 0.48;
		if (!forge) {
			out.add(new Stroke(xf.line(-fw * 0.80, fcy - 0.28, fw * 0.76, fcy + 0.28), 0x4b2d19, 0.96, xf.px(0.38)));
			out.add(new Stroke(xf.line(-fw * 0.72, fcy + 0.30, fw * 0.74, fcy - 0.28), 0x3b2212, 0.96, xf.px(0.34)));
			out.add(new Stroke(xf.line(-fw * 0.36, fcy - 0.34, fw * 0.38, fcy + 0.34), 0x54341d, 0.92, xf.px(0.28)));
		}

		if (lit) {
			if (forge) {
				// White-hot coal bed & heated iron bar
				out.add(new Fill(xf.ellipse(0, fcy, fw * 0.84, fh * 0.44), 0xa61e0c, 0.88));
				out.add(new Fill(xf.scallopedCrown(0, fcy, Math.min(fw * 0.74, fh * 0.50), 9, seed), 0xe84d12, 0.92));
				out.add(new Fill(xf.ellipse(0, fcy, fw * 0.52, fh * 0.30), 0xffa824, 0.95));
				out.add(new Fill(xf.ellipse(-fw * 0.08, fcy, fw * 0.26, fh * 0.16), 0xfff8cc, 0.98));
				// Glowing forged bar protruding onto apron
				out.add(new Stroke(xf.line(fw * 0.10, fcy, fw * 0.72, -hh + 0.24), 0x3c3e42, 0.95, xf.px(0.22)));
				out.add(new Stroke(xf.line(fw * 0.10, fcy, fw * 0.36, fcy - 0.35), 0xffb830, 0.98, xf.px(0.20)));
			} else {
				out.add(new Fill(xf.ellipse(0, fcy, fw * 0.78, fh * 0.42), 0xa82e0e, 0.72));
				out.add(new Fill(xf.scallopedCrown(0, fcy, Math.min(fw * 0.68, fh * 0.52), 8, seed), 0xd44914, 0.86));
				out.add(new Fill(
						xf.scallopedCrown(-fw * 0.18, fcy + 0.04, Math.min(fw * 0.42, fh * 0.38), 6, seed ^ 0x17L),
						0xf2821e, 0.92));
				out.add(new Fill(
						xf.scallopedCrown(fw * 0.20, fcy - 0.04, Math.min(fw * 0.36, fh * 0.34), 6, seed ^ 0x41L),
						0xf79924, 0.92));
				out.add(new Fill(xf.ellipse(-fw * 0.10, fcy + 0.03, fw * 0.34, fh * 0.24), 0xffc642, 0.94));
				out.add(new Fill(xf.ellipse(fw * 0.14, fcy - 0.02, fw * 0.24, fh * 0.18), 0xffe070, 0.94));
				out.add(new Fill(xf.ellipse(0, fcy, fw * 0.20, fh * 0.14), 0xfff8d6, 0.98));
			}
		}

		if (cooking) {
			// Swinging iron crane + bubbling hanging iron stewpot + firewood tucked at left apron
			out.add(new Stroke(xf.line(-fw, fcy + 0.18, 0.05, fcy), IRON, 0.95, xf.px(0.16)));
			double potR = Math.min(fw * 0.28, fh * 0.34);
			out.add(new Fill(xf.circle(0.05, fcy, potR), 0x26282c, 0.98));
			out.add(new Fill(xf.circle(0.05, fcy, potR * 0.72), 0x8f4e22, 0.94));
			out.add(new Fill(xf.circle(-0.08, fcy + 0.08, potR * 0.18), 0xd8a85a, 0.82));
			out.add(new Stroke(xf.circle(0.05, fcy, potR), INK, 0.92, line * 0.75));
			// Small stack of split firewood at right edge of apron
			for (int k = 0; k < 3; k++) {
				double lx = hw - 0.48 - k * 0.22;
				out.add(new Fill(xf.roundedRect(lx - 0.09, -hh + 0.14, 0.18, apronH * 0.76, 0.05), 0x6f4726, 0.96));
				out.add(new Stroke(xf.roundedRect(lx - 0.09, -hh + 0.14, 0.18, apronH * 0.76, 0.05), INK, 0.75,
						line * 0.45));
			}
		} else if (ornate) {
			// Brass fireguard fender & twin decorative brass andirons
			out.add(new Stroke(xf.line(-fw * 0.92, fy0 - 0.08, fw * 0.92, fy0 - 0.08), BRASS, 0.94, line * 1.2));
			out.add(new Fill(xf.circle(-fw * 0.82, fy0 - 0.08, 0.18), BRASS, 0.98));
			out.add(new Fill(xf.circle(fw * 0.82, fy0 - 0.08, 0.18), BRASS, 0.98));
			out.add(new Stroke(xf.rect(-hw + 0.10, -hh + 0.10, hw * 2 - 0.20, hh * 2 - 0.20), BRASS, 0.65,
					line * 0.65));
		} else if (forge) {
			// Leather-and-oak blacksmith bellows beside left cheek
			PathData bellows = xf.polygon(
					new double[][] {{-hw + 0.12, -hh + 0.14}, {-fw - 0.04, fy0 + 0.10}, {-hw + 0.10, fy0 + 0.55}});
			out.add(new Fill(bellows, 0x6d4729, 0.96));
			out.add(new Stroke(bellows, INK, 0.88, line * 0.75));
		}

		out.add(new Stroke(xf.rect(-hw, -hh, hw * 2, hh * 2), INK, 0.94, line * 1.15));
	}

	private static void drawTableRound(
		List<Primitive> out, Xf xf, double r, int tint, int clothTint, String finish, String variant, int seats,
		boolean clutter, double line, boolean contrast, long seed) {
		boolean ornate = "ORNATE".equals(variant);
		boolean feast = "FEAST".equals(variant);
		boolean broken = "BROKEN".equals(variant);
		int wood = woodColor(finish, tint, WOOD_MID, contrast);
		int rim = adjustRgb(wood, 0.78);
		int hi = adjustRgb(wood, 1.16);

		if (seats > 0) {
			double chairDist = r + 0.58;
			for (int i = 0; i < seats; i++) {
				double deg = i * (360.0 / seats) + (broken && i == 0 ? 22.0 : 0.0);
				double rad = CartoMath.degToRad(deg);
				double lx = StrictMath.sin(rad) * chairDist;
				double ly = StrictMath.cos(rad) * chairDist;
				Xf chairXf = xf.child(lx, ly, deg + 180.0);
				drawChair(out, chairXf, 0.72, 0.68, adjustRgb(wood, 0.92), clothTint, finish, ornate ? "CUSHIONED" : "",
						line * 0.9, contrast);
			}
		}

		if (!contrast) {
			out.add(new Fill(xf.shadowCircle(0, 0, r, 0.32, 0.38), SHADOW, 0.26));
		}
		out.add(new Fill(xf.circle(0, 0, r), rim, 1.0));
		out.add(new Fill(xf.circle(0, 0, r * 0.89), wood, 1.0));
		for (int i = -2; i <= 2; i++) {
			double ly = i * (r * 0.36);
			if (Math.abs(ly) >= r * 0.84) {
				continue;
			}
			double span = Math.sqrt(Math.max(0.0, (r * 0.87) * (r * 0.87) - ly * ly));
			out.add(new Stroke(xf.line(-span, ly, span, ly), adjustRgb(wood, 0.76), 0.45, line * 0.55));
		}
		out.add(new Fill(xf.ellipse(-r * 0.22, r * 0.22, r * 0.45, r * 0.35), hi, 0.20));
		out.add(new Stroke(xf.circle(0, 0, r * 0.89), ornate ? BRASS : adjustRgb(wood, 0.70), ornate ? 0.85 : 0.5,
				line * (ornate ? 0.85 : 0.55)));
		if (ornate && !contrast) {
			int cloth = clothTint >= 0 ? clothTint : 0x8e3032;
			out.add(new Fill(xf.circle(0, 0, r * 0.52), cloth, 0.92));
			out.add(new Stroke(xf.circle(0, 0, r * 0.46), BRASS, 0.82, line * 0.65));
			out.add(new Fill(xf.circle(0, 0, r * 0.16), BRASS, 0.96));
			out.add(new Fill(xf.circle(0, 0, r * 0.08), 0xfff2c2, 0.98));
		}
		if (broken) {
			// Jagged crack across round top + loose wood splinters
			PathData.Builder cr = PathData.builder();
			double[] p0 = xf.pt(-r * 0.85, -r * 0.35);
			double[] p1 = xf.pt(-r * 0.15, r * 0.05);
			double[] p2 = xf.pt(r * 0.30, -r * 0.12);
			double[] p3 = xf.pt(r * 0.86, r * 0.38);
			cr.moveTo(p0[0], p0[1]).lineTo(p1[0], p1[1]).lineTo(p2[0], p2[1]).lineTo(p3[0], p3[1]);
			out.add(new Stroke(cr.build(), 0x1d1610, 0.94, line * 1.45));
			out.add(new Stroke(xf.line(r * 0.62, -r * 0.88, r * 1.18, -r * 0.64), wood, 0.95, xf.px(0.18)));
			out.add(new Stroke(xf.line(-r * 1.05, r * 0.74, -r * 0.62, r * 1.02), rim, 0.95, xf.px(0.15)));
		}
		out.add(new Stroke(xf.circle(0, 0, r), INK, 0.92, line * 1.1));

		if (feast && !contrast && !broken) {
			drawFeastSpread(out, xf, r * 0.72, r * 0.72, true, line, seed);
		} else if (clutter && !contrast && !broken) {
			drawTableClutter(out, xf, r * 0.62, r * 0.62, line, seed);
		}
	}

	private static void drawTableRect(
		List<Primitive> out, Xf xf, double hw, double hh, int tint, int clothTint, String finish, String variant,
		int seats, String seating, boolean clutter, double line, boolean contrast, long seed) {
		boolean ornate = "ORNATE".equals(variant);
		boolean feast = "FEAST".equals(variant);
		boolean study = "STUDY".equals(variant);
		boolean broken = "BROKEN".equals(variant);
		int wood = woodColor(finish, tint, WOOD_MID, contrast);
		int rim = adjustRgb(wood, 0.78);
		int hi = adjustRgb(wood, 1.15);
		double r = Math.min(0.28, Math.min(hw, hh) * 0.22);

		if ("benches".equals(seating)) {
			double bw = hw * 0.86;
			double bh = 0.52;
			drawBench(out, xf.child(0, hh + bh + 0.38, 0), bw, bh, adjustRgb(wood, 0.92), finish, line * 0.9, contrast);
			drawBench(out, xf.child(0, -(hh + bh + 0.38), 0), bw, bh, adjustRgb(wood, 0.92), finish, line * 0.9,
					contrast);
		} else if (seats > 0 || "chairs".equals(seating)) {
			int total = seats > 0 ? seats : Math.max(4, (int) Math.round(hw * 1.3) * 2);
			int perSide = Math.max(1, total / 2);
			for (int i = 0; i < perSide; i++) {
				double lx = perSide == 1 ? 0 : -hw * 0.65 + (hw * 1.3 * i) / (perSide - 1);
				drawChair(out, xf.child(lx, hh + 0.68, 180), 0.72, 0.66, adjustRgb(wood, 0.92), clothTint, finish,
						ornate ? "CUSHIONED" : "", line * 0.9, contrast);
				drawChair(out, xf.child(lx, -(hh + 0.68), 0), 0.72, 0.66, adjustRgb(wood, 0.92), clothTint, finish,
						ornate ? "CUSHIONED" : "", line * 0.9, contrast);
			}
		}

		if (!contrast) {
			out.add(new Fill(xf.shadowRoundedRect(-hw, -hh, hw * 2, hh * 2, r, 0.32, 0.38), SHADOW, 0.26));
		}
		out.add(new Fill(xf.roundedRect(-hw, -hh, hw * 2, hh * 2, r), rim, 1.0));
		double inset = Math.min(0.22, hh * 0.16);
		out.add(new Fill(xf.roundedRect(-hw + inset, -hh + inset, (hw - inset) * 2, (hh - inset) * 2, r * 0.6), wood,
				1.0));
		int planks = Math.max(2, (int) Math.round((hh * 2) / 0.75));
		for (int i = 1; i < planks; i++) {
			double ly = -hh + inset + ((hh - inset) * 2 * i) / planks;
			out.add(new Stroke(xf.line(-hw + inset, ly, hw - inset, ly), adjustRgb(wood, 0.76), 0.48, line * 0.55));
		}
		addWoodGrain(out, xf, hw - inset, hh - inset, wood, finish, line, contrast, seed);
		out.add(new Stroke(xf.line(-hw + inset, hh - inset - 0.08, hw - inset, hh - inset - 0.08), hi, 0.45,
				line * 0.65));

		if (ornate && !contrast) {
			int cloth = clothTint >= 0 ? clothTint : 0x8c2e2e;
			out.add(new Stroke(xf.roundedRect(-hw + inset, -hh + inset, (hw - inset) * 2, (hh - inset) * 2, r * 0.6),
					BRASS, 0.82, line * 0.8));
			double rh = hh * 0.46;
			out.add(new Fill(xf.rect(-hw * 0.88, -rh, hw * 1.76, rh * 2), cloth, 0.94));
			out.add(new Stroke(xf.line(-hw * 0.88, -rh + 0.12, hw * 0.88, -rh + 0.12), BRASS, 0.85, line * 0.65));
			out.add(new Stroke(xf.line(-hw * 0.88, rh - 0.12, hw * 0.88, rh - 0.12), BRASS, 0.85, line * 0.65));
			out.add(new Stroke(xf.rect(-hw * 0.88, -rh, hw * 1.76, rh * 2), INK, 0.7, line * 0.6));
			// Central brass candelabra
			out.add(new Fill(xf.circle(0, 0, 0.28), BRASS, 0.95));
			out.add(new Fill(xf.circle(0, 0, 0.13), 0xfff2c2, 0.98));
		}

		if (broken) {
			PathData.Builder cr = PathData.builder();
			double[] p0 = xf.pt(-hw * 0.28, -hh);
			double[] p1 = xf.pt(-hw * 0.08, -hh * 0.15);
			double[] p2 = xf.pt(hw * 0.18, hh * 0.22);
			double[] p3 = xf.pt(hw * 0.34, hh);
			cr.moveTo(p0[0], p0[1]).lineTo(p1[0], p1[1]).lineTo(p2[0], p2[1]).lineTo(p3[0], p3[1]);
			out.add(new Stroke(cr.build(), 0x1a130e, 0.96, line * 1.6));
			out.add(new Stroke(xf.line(-hw * 0.08, -hh * 0.15, -hw * 0.56, hh * 0.44), 0x1a130e, 0.85, line * 0.95));
			// Splinters on floor nearby
			out.add(new Stroke(xf.line(hw * 0.52, -hh - 0.45, hw * 1.05, -hh - 0.18), wood, 0.95, xf.px(0.18)));
			out.add(new Stroke(xf.line(-hw * 0.78, hh + 0.28, -hw * 0.28, hh + 0.54), rim, 0.95, xf.px(0.16)));
		}
		out.add(new Stroke(xf.roundedRect(-hw, -hh, hw * 2, hh * 2, r), INK, 0.92, line * 1.1));

		if (feast && !contrast && !broken) {
			drawFeastSpread(out, xf, hw * 0.82, hh * 0.72, false, line, seed);
		} else if (study && !contrast && !broken) {
			drawStudySpread(out, xf, hw * 0.78, hh * 0.68, line);
		} else if (clutter && !contrast && !broken) {
			drawTableClutter(out, xf, hw * 0.68, hh * 0.58, line, seed);
		}
	}

	private static void drawFeastSpread(
		List<Primitive> out, Xf xf, double rx, double ry, boolean round, double line, long seed) {
		// Central silver roast platter
		out.add(new Fill(xf.ellipse(0, 0, Math.min(0.75, rx * 0.48), Math.min(0.45, ry * 0.46)), 0xd0d4da, 0.96));
		out.add(new Stroke(xf.ellipse(0, 0, Math.min(0.75, rx * 0.48), Math.min(0.45, ry * 0.46)), INK, 0.78,
				line * 0.55));
		out.add(new Fill(xf.ellipse(0, 0, Math.min(0.48, rx * 0.30), Math.min(0.28, ry * 0.28)), 0x8f4624, 0.96));
		out.add(new Fill(xf.circle(-0.18, 0.10, 0.12), 0x568238, 0.92));
		// Plates & goblets around edges (always paired symmetrically on rectangular tables)
		int pairs = Math.max(2, Math.min(4, (int) Math.round(rx * 1.1)));
		int plates = round ? Math.max(4, Math.min(8, (int) Math.round(rx * 2.4))) : pairs * 2;
		for (int i = 0; i < plates; i++) {
			double px;
			double py;
			if (round) {
				double a = (2.0 * Math.PI * i) / plates + 0.4;
				px = StrictMath.cos(a) * rx * 0.72;
				py = StrictMath.sin(a) * ry * 0.72;
			} else {
				int side = i % 2 == 0 ? 1 : -1;
				int cols = pairs;
				int col = i / 2;
				px = cols == 1 ? 0 : -rx * 0.72 + (rx * 1.44 * col) / (cols - 1);
				py = side * ry * 0.62;
			}
			out.add(new Fill(xf.circle(px, py, 0.28), 0xe6dfd0, 0.96));
			out.add(new Stroke(xf.circle(px, py, 0.28), INK, 0.72, line * 0.45));
			double gobX = px + (px > 0 ? -0.34 : 0.34);
			out.add(new Fill(xf.circle(gobX, py * 0.85, 0.13), BRASS, 0.95));
		}
		// Twin brass candles
		double cx = Math.min(rx * 0.68, 1.35);
		for (double sx : new double[] {-cx, cx}) {
			out.add(new Fill(xf.circle(sx, 0, 0.18), BRASS, 0.95));
			out.add(new Fill(xf.circle(sx, 0, 0.09), 0xfff5c4, 0.98));
		}
	}

	private static void drawStudySpread(List<Primitive> out, Xf xf, double rx, double ry, double line) {
		// Open leather-bound folio book
		out.add(new Fill(xf.rect(-0.56, -0.34, 1.12, 0.68), 0x5a2e1e, 0.98));
		out.add(new Fill(xf.rect(-0.48, -0.28, 0.45, 0.56), 0xf0e6ce, 0.98));
		out.add(new Fill(xf.rect(0.03, -0.28, 0.45, 0.56), 0xebe0c6, 0.98));
		out.add(new Stroke(xf.line(-0.40, 0.12, -0.10, 0.12), 0x6b5c44, 0.6, line * 0.35));
		out.add(new Stroke(xf.line(-0.40, -0.02, -0.14, -0.02), 0x6b5c44, 0.6, line * 0.35));
		out.add(new Stroke(xf.line(0.11, 0.12, 0.40, 0.12), 0x6b5c44, 0.6, line * 0.35));
		out.add(new Stroke(xf.rect(-0.56, -0.34, 1.12, 0.68), INK, 0.78, line * 0.5));
		// Rolled parchment map scroll on right
		if (rx >= 1.1) {
			out.add(new Fill(xf.roundedRect(rx * 0.34, -ry * 0.42, 0.68, 0.32, 0.10), 0xe6d6b0, 0.96));
			out.add(new Stroke(xf.roundedRect(rx * 0.34, -ry * 0.42, 0.68, 0.32, 0.10), INK, 0.72, line * 0.45));
			out.add(new Stroke(xf.line(rx * 0.34 + 0.34, -ry * 0.42, rx * 0.34 + 0.34, -ry * 0.42 + 0.32), 0x8e2c2a,
					0.9, line * 0.6));
		}
		// Inkwell & white feather quill on left
		out.add(new Fill(xf.circle(-rx * 0.68, ry * 0.30, 0.14), 0x22262e, 0.96));
		out.add(new Stroke(xf.line(-rx * 0.68, ry * 0.30, -rx * 0.34, ry * 0.68), 0xf4efe4, 0.94, line * 0.9));
		// Brass candle
		out.add(new Fill(xf.circle(rx * 0.66, ry * 0.34, 0.20), BRASS, 0.95));
		out.add(new Fill(xf.circle(rx * 0.66, ry * 0.34, 0.09), 0xfff4c2, 0.98));
	}

	private static void drawTableClutter(List<Primitive> out, Xf xf, double rx, double ry, double line, long seed) {
		double px = -rx * 0.22 + (rand(seed, 1) - 0.5) * 0.25;
		double py = (rand(seed, 2) - 0.5) * ry * 0.45;
		Xf pageXf = xf.child(px, py, -8.0 + rand(seed, 3) * 16.0);
		out.add(new Fill(pageXf.rect(-0.34, -0.24, 0.68, 0.48), 0xeadfc4, 0.96));
		out.add(new Stroke(pageXf.rect(-0.34, -0.24, 0.68, 0.48), 0x857558, 0.7, line * 0.45));
		out.add(new Stroke(pageXf.line(-0.22, 0.08, 0.22, 0.08), 0x6b5c44, 0.55, line * 0.35));
		out.add(new Stroke(pageXf.line(-0.22, -0.05, 0.14, -0.05), 0x6b5c44, 0.55, line * 0.35));

		double plx = rx * 0.32;
		double ply = ry * 0.14;
		out.add(new Fill(xf.circle(plx, ply, 0.34), 0xdad4c5, 0.96));
		out.add(new Stroke(xf.circle(plx, ply, 0.24), 0xa89f8c, 0.65, line * 0.45));
		out.add(new Stroke(xf.circle(plx, ply, 0.34), INK, 0.72, line * 0.5));

		double mx = -rx * 0.46;
		double my = -ry * 0.26;
		out.add(new Fill(xf.circle(mx, my, 0.22), 0x7c7b77, 0.95));
		out.add(new Fill(xf.circle(mx, my, 0.14), 0xd9a13b, 0.95));
		out.add(new Stroke(xf.circle(mx, my, 0.22), INK, 0.8, line * 0.5));
	}

	private static void drawChair(
		List<Primitive> out, Xf xf, double hw, double hh, int tint, int clothTint, String finish, String variant,
		double line, boolean contrast) {
		boolean cushioned = "CUSHIONED".equals(variant);
		boolean throne = "THRONE".equals(variant);
		int seat = woodColor(finish, tint, throne ? 0x5c3620 : 0x825732, contrast);
		int back = adjustRgb(seat, 0.72);
		double r = Math.min(0.22, hw * 0.25);

		if (!contrast) {
			out.add(new Fill(xf.shadowRoundedRect(-hw, -hh, hw * 2, hh * 2, r, 0.18, 0.22), SHADOW, 0.22));
		}
		out.add(new Fill(xf.roundedRect(-hw, -hh, hw * 2, hh * 2, r), seat, 1.0));
		if ((cushioned || throne) && !contrast) {
			int cushion = clothTint >= 0 ? clothTint : 0x8e2e30;
			double cm = Math.min(0.18, hw * 0.18);
			out.add(new Fill(xf.roundedRect(-hw + cm, -hh + cm, (hw - cm) * 2, (hh - cm) * 2, r * 0.8), cushion, 0.96));
			out.add(new Fill(xf.circle(0, 0.08, Math.min(hw, hh) * 0.12), adjustRgb(cushion, 0.65), 0.75));
			if (throne) {
				out.add(new Stroke(xf.roundedRect(-hw + cm, -hh + cm, (hw - cm) * 2, (hh - cm) * 2, r * 0.8), BRASS,
						0.88, line * 0.75));
			}
		}
		if (cushioned || throne) {
			double armW = Math.max(0.20, hw * 0.26);
			out.add(new Fill(xf.roundedRect(-hw - 0.04, -hh, armW, hh * 1.9, r * 0.6), back, 1.0));
			out.add(new Fill(xf.roundedRect(hw - armW + 0.04, -hh, armW, hh * 1.9, r * 0.6), back, 1.0));
			out.add(new Stroke(xf.roundedRect(-hw - 0.04, -hh, armW, hh * 1.9, r * 0.6), INK, 0.85, line * 0.75));
			out.add(new Stroke(xf.roundedRect(hw - armW + 0.04, -hh, armW, hh * 1.9, r * 0.6), INK, 0.85, line * 0.75));
		}
		double backH = hh * (throne ? 0.56 : 0.46);
		out.add(new Fill(xf.roundedRect(-hw * 1.04, -hh - 0.04, hw * 2.08, backH, r * 0.7), back, 1.0));
		if (throne && !contrast) {
			out.add(new Stroke(xf.line(-hw * 0.92, -hh + backH * 0.45, hw * 0.92, -hh + backH * 0.45), BRASS, 0.92,
					line * 1.0));
			out.add(new Fill(xf.circle(-hw * 0.95, -hh + backH * 0.45, 0.16), BRASS, 0.98));
			out.add(new Fill(xf.circle(hw * 0.95, -hh + backH * 0.45, 0.16), BRASS, 0.98));
		}
		out.add(new Stroke(xf.roundedRect(-hw, -hh, hw * 2, hh * 2, r), INK, 0.88, line * 0.9));
		out.add(new Stroke(xf.roundedRect(-hw * 1.04, -hh - 0.04, hw * 2.08, backH, r * 0.7), INK, 0.9, line * 0.85));
	}

	private static void drawStool(
		List<Primitive> out, Xf xf, double r, int tint, String finish, double line, boolean contrast) {
		int wood = woodColor(finish, tint, 0x865b36, contrast);
		if (!contrast) {
			out.add(new Fill(xf.shadowCircle(0, 0, r, 0.18, 0.22), SHADOW, 0.24));
		}
		out.add(new Fill(xf.circle(0, 0, r), adjustRgb(wood, 0.82), 1.0));
		out.add(new Fill(xf.circle(0, 0, r * 0.82), wood, 1.0));
		out.add(new Fill(xf.ellipse(-r * 0.2, r * 0.2, r * 0.35, r * 0.26), adjustRgb(wood, 1.18), 0.35));
		out.add(new Stroke(xf.circle(0, 0, r), INK, 0.9, line * 0.95));
	}

	private static void drawBench(
		List<Primitive> out, Xf xf, double hw, double hh, int tint, String finish, double line, boolean contrast) {
		int wood = woodColor(finish, tint, 0x815834, contrast);
		double r = Math.min(0.18, hh * 0.35);
		if (!contrast) {
			out.add(new Fill(xf.shadowRoundedRect(-hw, -hh, hw * 2, hh * 2, r, 0.20, 0.24), SHADOW, 0.22));
		}
		out.add(new Fill(xf.roundedRect(-hw, -hh, hw * 2, hh * 2, r), wood, 1.0));
		out.add(new Stroke(xf.line(-hw + 0.15, 0, hw - 0.15, 0), adjustRgb(wood, 0.75), 0.45, line * 0.55));
		out.add(new Fill(xf.circle(-hw + 0.55, 0, 0.10), adjustRgb(wood, 0.55), 0.8));
		out.add(new Fill(xf.circle(hw - 0.55, 0, 0.10), adjustRgb(wood, 0.55), 0.8));
		out.add(new Stroke(xf.roundedRect(-hw, -hh, hw * 2, hh * 2, r), INK, 0.9, line * 0.95));
	}

	private static void drawBed(
		List<Primitive> out, Xf xf, double hw, double hh, int clothTint, String finish, String variant, double line,
		boolean contrast) {
		boolean cot = "COT".equals(variant);
		boolean doubleBed = "DOUBLE".equals(variant) || (!cot && hw >= 2.6);
		boolean canopy = "CANOPY".equals(variant);
		int frame = woodColor(finish, -1, cot ? 0x7b5e3b : WOOD_DARK, contrast);
		int blanket = tintOr(clothTint, cot ? 0x8f7e60 : (canopy ? 0x7a2b34 : 0x8e3836), contrast);

		if (!contrast) {
			out.add(new Fill(xf.shadowRoundedRect(-hw, -hh, hw * 2, hh * 2, 0.22, 0.26, 0.32), SHADOW, 0.24));
		}
		out.add(new Fill(xf.roundedRect(-hw, -hh, hw * 2, hh * 2, 0.22), frame, 1.0));
		// Sheet / straw mattress
		int sheet = cot ? 0xd9caa4 : 0xe8e0cd;
		out.add(new Fill(xf.roundedRect(-hw + 0.22, -hh + 0.22, hw * 2 - 0.44, hh * 2 - 0.44, 0.14), sheet, 1.0));
		// Pillows at north headboard
		if (doubleBed || canopy) {
			double pw = (hw * 2 - 1.10) * 0.5;
			out.add(new Fill(xf.roundedRect(-hw + 0.40, hh - 1.25, pw, 0.86, 0.24), 0xf6f1e4, 1.0));
			out.add(new Stroke(xf.roundedRect(-hw + 0.40, hh - 1.25, pw, 0.86, 0.24), 0xaba28f, 0.75, line * 0.6));
			out.add(new Fill(xf.roundedRect(0.15, hh - 1.25, pw, 0.86, 0.24), 0xf6f1e4, 1.0));
			out.add(new Stroke(xf.roundedRect(0.15, hh - 1.25, pw, 0.86, 0.24), 0xaba28f, 0.75, line * 0.6));
		} else {
			out.add(new Fill(xf.roundedRect(-hw + 0.42, hh - 1.18, hw * 2 - 0.84, 0.78, 0.24),
					cot ? 0xe8dec6 : 0xf6f1e4, 1.0));
			out.add(new Stroke(xf.roundedRect(-hw + 0.42, hh - 1.18, hw * 2 - 0.84, 0.78, 0.24), 0xaba28f, 0.75,
					line * 0.65));
		}
		// Blanket
		double blH = hh * (cot ? 1.12 : 1.26);
		out.add(new Fill(xf.roundedRect(-hw + 0.24, -hh + 0.24, hw * 2 - 0.48, blH, 0.12), blanket, 1.0));
		out.add(new Fill(xf.rect(-hw + 0.24, -hh + 0.24 + blH - 0.42, hw * 2 - 0.48, 0.42), adjustRgb(blanket, 1.22),
				0.9));
		if (canopy && !contrast) {
			// Embroidered gold hem trim + four turned canopy corner posts & tied corner drapes
			out.add(new Stroke(xf.rect(-hw + 0.40, -hh + 0.40, hw * 2 - 0.80, blH - 0.60), BRASS, 0.78, line * 0.65));
			for (double sx : new double[] {-1, 1}) {
				for (double sy : new double[] {-1, 1}) {
					double px = sx * (hw - 0.18);
					double py = sy * (hh - 0.18);
					PathData drape = xf.polygon(new double[][] {{px, py}, {px - sx * 0.72, py}, {px, py - sy * 0.72}});
					out.add(new Fill(drape, adjustRgb(blanket, 0.82), 0.88));
					out.add(new Stroke(drape, BRASS, 0.65, line * 0.55));
					out.add(new Fill(xf.circle(px, py, 0.24), adjustRgb(frame, 0.85), 1.0));
					out.add(new Fill(xf.circle(px, py, 0.11), BRASS, 0.96));
					out.add(new Stroke(xf.circle(px, py, 0.24), INK, 0.9, line * 0.7));
				}
			}
		} else if (cot) {
			// Rough burlap cross-stitch lines
			out.add(new Stroke(xf.line(-hw + 0.35, -hh + 0.75, hw - 0.35, -hh + 0.75), adjustRgb(blanket, 0.75), 0.5,
					line * 0.55));
		}
		out.add(new Stroke(xf.roundedRect(-hw, -hh, hw * 2, hh * 2, 0.22), INK, 0.92, line * 1.05));
	}

	private static void drawDesk(
		List<Primitive> out, Xf xf, double hw, double hh, int tint, int clothTint, String finish, int seats,
		double line, boolean contrast, long seed) {
		int wood = woodColor(finish, tint, 0x704628, contrast);
		int rim = adjustRgb(wood, 0.76);
		int blotter = tintOr(clothTint, 0x2e583b, contrast);
		double r = Math.min(0.20, hh * 0.18);

		if (seats > 0) {
			drawChair(out, xf.child(0, -(hh + 0.68), 0), 0.70, 0.62, adjustRgb(wood, 0.92), clothTint, finish,
					"CUSHIONED", line * 0.9, contrast);
		}
		if (!contrast) {
			out.add(new Fill(xf.shadowRoundedRect(-hw, -hh, hw * 2, hh * 2, r, 0.28, 0.34), SHADOW, 0.26));
		}
		out.add(new Fill(xf.roundedRect(-hw, -hh, hw * 2, hh * 2, r), rim, 1.0));
		double inset = 0.18;
		out.add(new Fill(xf.roundedRect(-hw + inset, -hh + inset, (hw - inset) * 2, (hh - inset) * 2, r * 0.6), wood,
				1.0));
		addWoodGrain(out, xf, hw - inset, hh - inset, wood, finish, line, contrast, seed);
		// Inlaid leather writing blotter in center
		double bw = hw * 0.58;
		double bh = hh * 0.62;
		out.add(new Fill(xf.rect(-bw, -bh, bw * 2, bh * 2), blotter, 0.95));
		out.add(new Stroke(xf.rect(-bw, -bh, bw * 2, bh * 2), BRASS, 0.78, line * 0.6));
		if (!contrast) {
			// Parchment sheet, inkwell & quill, brass candle
			out.add(new Fill(xf.rect(-bw * 0.58, -bh * 0.56, bw * 1.10, bh * 1.12), 0xefe5cc, 0.98));
			out.add(new Stroke(xf.line(-bw * 0.42, bh * 0.22, bw * 0.36, bh * 0.22), 0x6b5c44, 0.6, line * 0.35));
			out.add(new Stroke(xf.line(-bw * 0.42, -bh * 0.04, bw * 0.24, -bh * 0.04), 0x6b5c44, 0.6, line * 0.35));
			out.add(new Fill(xf.circle(hw * 0.72, hh * 0.42, 0.14), 0x22252b, 0.96));
			out.add(new Stroke(xf.line(hw * 0.72, hh * 0.42, hw * 0.46, hh * 0.72), 0xf6f1e6, 0.94, line * 0.85));
			out.add(new Fill(xf.circle(-hw * 0.74, hh * 0.42, 0.18), BRASS, 0.96));
			out.add(new Fill(xf.circle(-hw * 0.74, hh * 0.42, 0.08), 0xfff5c4, 0.98));
		}
		out.add(new Stroke(xf.roundedRect(-hw, -hh, hw * 2, hh * 2, r), INK, 0.92, line * 1.05));
	}

	private static void drawWardrobe(
		List<Primitive> out, Xf xf, double hw, double hh, int tint, String finish, double line, boolean contrast,
		long seed) {
		int wood = woodColor(finish, tint, 0x694225, contrast);
		int cornice = adjustRgb(wood, 0.78);
		int top = adjustRgb(wood, 1.12);
		// Tall piece -> slightly stronger drop shadow
		if (!contrast) {
			out.add(new Fill(xf.shadowRect(-hw, -hh, hw * 2, hh * 2, 0.36, 0.42), SHADOW, 0.30));
		}
		out.add(new Fill(xf.rect(-hw, -hh, hw * 2, hh * 2), cornice, 1.0));
		double m = Math.min(0.22, hh * 0.22);
		out.add(new Fill(xf.rect(-hw + m, -hh + m, (hw - m) * 2, (hh - m) * 2), top, 1.0));
		addWoodGrain(out, xf, hw - m, hh - m, top, finish, line, contrast, seed);
		// Corner miter molding lines & front double-door seam + brass knobs
		out.add(new Stroke(xf.line(-hw, -hh, -hw + m, -hh + m), adjustRgb(wood, 0.58), 0.75, line * 0.6));
		out.add(new Stroke(xf.line(hw, -hh, hw - m, -hh + m), adjustRgb(wood, 0.58), 0.75, line * 0.6));
		out.add(new Stroke(xf.line(hw, hh, hw - m, hh - m), adjustRgb(wood, 0.58), 0.75, line * 0.6));
		out.add(new Stroke(xf.line(-hw, hh, -hw + m, hh - m), adjustRgb(wood, 0.58), 0.75, line * 0.6));
		out.add(new Stroke(xf.line(0, -hh, 0, -hh + m * 1.4), INK, 0.72, line * 0.7));
		out.add(new Fill(xf.circle(-0.22, -hh - 0.04, 0.09), BRASS, 0.95));
		out.add(new Fill(xf.circle(0.22, -hh - 0.04, 0.09), BRASS, 0.95));
		out.add(new Stroke(xf.rect(-hw + m, -hh + m, (hw - m) * 2, (hh - m) * 2), INK, 0.65, line * 0.65));
		out.add(new Stroke(xf.rect(-hw, -hh, hw * 2, hh * 2), INK, 0.94, line * 1.1));
	}

	private static void drawWashstand(
		List<Primitive> out, Xf xf, double hw, double hh, int tint, String finish, double line, boolean contrast) {
		int base = "MARBLE".equals(finish) ? stoneColor(finish, tint, 0xe2ddd2, contrast)
				: woodColor(finish, tint, 0x865d38, contrast);
		if (!contrast) {
			out.add(new Fill(xf.shadowRoundedRect(-hw, -hh, hw * 2, hh * 2, 0.16, 0.22, 0.26), SHADOW, 0.24));
		}
		out.add(new Fill(xf.roundedRect(-hw, -hh, hw * 2, hh * 2, 0.16), base, 1.0));
		// Glazed ceramic washbasin & water
		double br = Math.min(hw * 0.52, hh * 0.62);
		out.add(new Fill(xf.circle(-hw * 0.16, 0, br), 0xf0ece2, 0.98));
		out.add(new Fill(xf.circle(-hw * 0.16, 0, br * 0.74), contrast ? 0xdeded8 : 0x6ea4b8, 0.92));
		out.add(new Stroke(xf.arc(-hw * 0.22, 0.06, br * 0.44, 105, 175), 0xe2f5fa, 0.75, line * 0.55));
		out.add(new Stroke(xf.circle(-hw * 0.16, 0, br), INK, 0.85, line * 0.7));
		// Small ceramic pitcher & folded linen towel on right side
		out.add(new Fill(xf.circle(hw * 0.56, hh * 0.28, br * 0.34), 0xeae4d6, 0.96));
		out.add(new Stroke(xf.circle(hw * 0.56, hh * 0.28, br * 0.34), INK, 0.8, line * 0.55));
		out.add(new Fill(xf.roundedRect(hw * 0.36, -hh * 0.62, hw * 0.50, hh * 0.54, 0.08), 0xf4eee0, 0.96));
		out.add(new Stroke(xf.roundedRect(hw * 0.36, -hh * 0.62, hw * 0.50, hh * 0.54, 0.08), 0x9b9280, 0.75,
				line * 0.5));
		out.add(new Stroke(xf.roundedRect(-hw, -hh, hw * 2, hh * 2, 0.16), INK, 0.9, line));
	}

	private static void drawBookshelf(
		List<Primitive> out, Xf xf, double hw, double hh, int tint, String finish, String variant, double line,
		boolean contrast, long seed) {
		int wood = woodColor(finish, tint, WOOD_DARK, contrast);
		boolean sparse = "SPARSE".equals(variant);
		boolean scrolls = "SCROLLS".equals(variant);
		boolean apothecary = "APOTHECARY".equals(variant);
		if (!contrast) {
			out.add(new Fill(xf.shadowRect(-hw, -hh, hw * 2, hh * 2, 0.25, 0.30), SHADOW, 0.26));
		}
		out.add(new Fill(xf.rect(-hw, -hh, hw * 2, hh * 2), wood, 1.0));
		out.add(new Fill(xf.rect(-hw + 0.14, -hh + 0.14, hw * 2 - 0.28, hh * 2 - 0.28), adjustRgb(wood, 0.62), 0.95));

		double innerW = hw * 2 - 0.36;
		if (apothecary) {
			int[] potionColors = {0x3c9e52, 0xb83436, 0x3a6eb0, 0xd4962c, 0x8246a8, 0x3ea6a0};
			int bottles = Math.max(5, (int) Math.round(hw * 2 / 0.55));
			for (int i = 0; i < bottles; i++) {
				long h = CartoMath.hashLongs(seed, i, 61L);
				double bx = -hw + 0.18 + ((i + 0.5) * innerW) / bottles;
				double by = (rand(h, 1) - 0.5) * hh * 0.65;
				double br = Math.min(0.24, (innerW / bottles) * 0.38);
				int col = contrast ? 0xe0ddd4 : potionColors[(int) (Math.abs(h) % potionColors.length)];
				out.add(new Fill(xf.circle(bx, by, br), col, 0.95));
				out.add(new Fill(xf.circle(bx - br * 0.25, by + br * 0.25, br * 0.35), 0xf4f8fc, 0.72));
				out.add(new Stroke(xf.circle(bx, by, br), INK, 0.8, line * 0.5));
			}
		} else if (scrolls) {
			int rolls = Math.max(5, (int) Math.round(hw * 2 / 0.48));
			for (int i = 0; i < rolls; i++) {
				long h = CartoMath.hashLongs(seed, i, 51L);
				double bx = -hw + 0.18 + ((i + 0.5) * innerW) / rolls;
				double sr = Math.min(0.20, (innerW / rolls) * 0.36);
				out.add(new Fill(xf.roundedRect(bx - sr, -hh + 0.18, sr * 2, hh * 1.62, sr * 0.6), 0xeadbc0, 0.96));
				out.add(new Stroke(xf.line(bx - sr, 0, bx + sr, 0), (i % 2 == 0) ? 0x942e2a : 0x385c88, 0.92,
						line * 0.6));
				out.add(new Stroke(xf.roundedRect(bx - sr, -hh + 0.18, sr * 2, hh * 1.62, sr * 0.6), 0x806e52, 0.7,
						line * 0.45));
			}
		} else {
			int[] bookPalette = {0x8e2e2a, 0x35587c, 0x3f6b44, 0xa87c32, 0x6b457c, 0x7c4a2e};
			int books = Math.max(5, (int) Math.round(hw * 2 / 0.42));
			for (int i = 0; i < books; i++) {
				long h = CartoMath.hashLongs(seed, i, 33L);
				if (sparse && rand(h, 2) < 0.46) {
					continue;
				}
				double bx = -hw + 0.18 + (innerW * i) / books;
				double bw = innerW / books - 0.04;
				int col = contrast ? 0xe0ddd4 : bookPalette[(int) (Math.abs(h) % bookPalette.length)];
				double depth = hh * (1.2 + rand(h, 1) * 0.45);
				out.add(new Fill(xf.rect(bx, -hh + 0.16, bw, depth), col, 0.95));
			}
		}
		out.add(new Stroke(xf.rect(-hw, -hh, hw * 2, hh * 2), INK, 0.92, line * 1.05));
	}

	private static void drawChandelier(
		List<Primitive> out, Xf xf, double r, boolean lit, double line, boolean contrast) {
		// Subtle high-hanging floor shadow ring
		if (!contrast) {
			out.add(new Stroke(xf.shadowCircle(0, 0, r * 0.86, 0.42, 0.50), SHADOW, 0.16, xf.px(0.28)));
		}
		// Four radial iron suspension chains meeting central brass boss
		for (int i = 0; i < 4; i++) {
			double rad = CartoMath.degToRad(i * 90.0 + 45.0);
			out.add(new Stroke(xf.line(0, 0, StrictMath.cos(rad) * r * 0.86, StrictMath.sin(rad) * r * 0.86), IRON,
					0.88, line * 1.05));
		}
		// Outer wrought-iron & brass candle wheel ring
		out.add(new Stroke(xf.circle(0, 0, r * 0.86), IRON, 0.94, xf.px(0.26)));
		out.add(new Stroke(xf.circle(0, 0, r * 0.86), BRASS, 0.72, line * 0.8));
		out.add(new Fill(xf.circle(0, 0, r * 0.20), BRASS, 0.96));
		out.add(new Stroke(xf.circle(0, 0, r * 0.20), INK, 0.88, line * 0.75));
		// 8 candle cups & warm flames around the wheel
		for (int i = 0; i < 8; i++) {
			double rad = CartoMath.degToRad(i * 45.0);
			double cx = StrictMath.cos(rad) * r * 0.86;
			double cy = StrictMath.sin(rad) * r * 0.86;
			out.add(new Fill(xf.circle(cx, cy, r * 0.14), BRASS, 0.96));
			if (lit) {
				out.add(new Fill(xf.circle(cx, cy, r * 0.10), 0xffb838, 0.96));
				out.add(new Fill(xf.circle(cx, cy, r * 0.055), 0xfff8d6, 1.0));
			} else {
				out.add(new Fill(xf.circle(cx, cy, r * 0.08), 0xeee6d0, 0.95));
			}
			out.add(new Stroke(xf.circle(cx, cy, r * 0.14), INK, 0.78, line * 0.55));
		}
	}

	private static void drawStage(
		List<Primitive> out, Xf xf, double hw, double hh, int tint, String finish, boolean clutter, double line,
		boolean contrast, long seed) {
		int wood = woodColor(finish, tint, 0x9b6d41, contrast);
		int stepCol = adjustRgb(wood, 0.82);
		if (!contrast) {
			out.add(new Fill(xf.shadowRect(-hw, -hh, hw * 2, hh * 2, 0.26, 0.32), SHADOW, 0.24));
		}
		// Main raised timber platform
		out.add(new Fill(xf.rect(-hw, -hh, hw * 2, hh * 2), wood, 1.0));
		// Front access step tread along south (-Y) edge
		double stepH = Math.min(0.85, hh * 0.28);
		out.add(new Fill(xf.rect(-hw + 0.10, -hh, hw * 2 - 0.20, stepH), stepCol, 1.0));
		out.add(new Stroke(xf.line(-hw, -hh + stepH, hw, -hh + stepH), INK, 0.82, line * 0.9));
		// Plank seams running lengthwise
		int planks = Math.max(3, (int) Math.round((hh * 2 - stepH) / 0.85));
		for (int i = 1; i < planks; i++) {
			double ly = -hh + stepH + ((hh * 2 - stepH) * i) / planks;
			out.add(new Stroke(xf.line(-hw, ly, hw, ly), adjustRgb(wood, 0.74), 0.50, line * 0.6));
		}
		addWoodGrain(out, xf, hw * 0.94, hh * 0.75, wood, finish, line, contrast, seed);
		// Subtle brass footlight dots along front lip
		if (!contrast && hw >= 2.5) {
			for (double fx : new double[] {-hw * 0.55, 0.0, hw * 0.55}) {
				out.add(new Fill(xf.circle(fx, -hh + stepH + 0.26, 0.14), BRASS, 0.9));
				out.add(new Fill(xf.circle(fx, -hh + stepH + 0.26, 0.07), 0xffe494, 0.95));
			}
			// Bard's stool in rear corner
			drawStool(out, xf.child(-hw * 0.62, hh * 0.42, 0), 0.55, adjustRgb(wood, 0.85), finish, line * 0.8, false);
		}
		out.add(new Stroke(xf.rect(-hw, -hh, hw * 2, hh * 2), INK, 0.92, line * 1.1));
	}

	private static void drawWindow(
		List<Primitive> out, Xf xf, double hw, double hh, String finish, double line, boolean contrast) {
		int sill = !finish.isEmpty() ? woodColor(finish, -1, 0x7b5636, contrast) : (contrast ? 0xc8c5bc : 0x7c5c3c);
		// Recessed sill base
		out.add(new Fill(xf.rect(-hw, -hh, hw * 2, hh * 2), sill, 0.96));
		// Sky-tinted glazed window pane
		double m = Math.min(0.18, hh * 0.26);
		out.add(new Fill(xf.rect(-hw + m, -hh + m, (hw - m) * 2, (hh - m) * 2), contrast ? 0xf2f4f6 : 0xaad4e6, 0.96));
		// Diagonal glass specular highlights
		if (!contrast) {
			out.add(new Stroke(xf.line(-hw * 0.55, -hh + m, -hw * 0.20, hh - m), 0xeef8fc, 0.75, line * 0.85));
			out.add(new Stroke(xf.line(hw * 0.12, -hh + m, hw * 0.48, hh - m), 0xeef8fc, 0.65, line * 0.7));
		}
		// Mullion bars dividing panes
		out.add(new Stroke(xf.line(0, -hh, 0, hh), sill, 0.95, line * 1.1));
		out.add(new Stroke(xf.line(-hw + m, 0, hw - m, 0), sill, 0.85, line * 0.75));
		// Slightly ajar side wooden shutters
		out.add(new Stroke(xf.line(-hw, hh * 0.4, -hw - 0.55, hh * 1.15), adjustRgb(sill, 0.82), 0.92, xf.px(0.24)));
		out.add(new Stroke(xf.line(hw, hh * 0.4, hw + 0.55, hh * 1.15), adjustRgb(sill, 0.82), 0.92, xf.px(0.24)));
		out.add(new Stroke(xf.rect(-hw, -hh, hw * 2, hh * 2), INK, 0.92, line * 1.0));
	}

	private static void drawTrapdoor(
		List<Primitive> out, Xf xf, double hw, double hh, int tint, String finish, String state, double line,
		boolean contrast, long seed) {
		int wood = woodColor(finish, tint, 0x7b532e, contrast);
		// Recessed frame border
		out.add(new Fill(xf.rect(-hw, -hh, hw * 2, hh * 2), adjustRgb(wood, 0.68), 1.0));
		double b = Math.min(0.24, hw * 0.16);
		if ("OPEN".equals(state)) {
			// Dark stairwell shaft with visible descending cellar ladder/steps
			out.add(new Fill(xf.rect(-hw + b, -hh + b, (hw - b) * 2, (hh - b) * 2), 0x1a1714, 1.0));
			for (int i = 1; i <= 4; i++) {
				double ly = -hh + b + ((hh - b) * 2 * i) / 5.0;
				out.add(new Stroke(xf.line(-hw + b + 0.14, ly, hw - b - 0.14, ly), 0x5c4734, 0.88 - i * 0.12,
						line * 1.0));
			}
		} else {
			out.add(new Fill(xf.rect(-hw + b, -hh + b, (hw - b) * 2, (hh - b) * 2), wood, 1.0));
			int planks = 4;
			for (int i = 1; i < planks; i++) {
				double lx = -hw + b + ((hw - b) * 2 * i) / planks;
				out.add(new Stroke(xf.line(lx, -hh + b, lx, hh - b), adjustRgb(wood, 0.68), 0.65, line * 0.65));
			}
			// Twin wrought-iron strap hinges along north edge
			out.add(new Fill(xf.rect(-hw * 0.56, hh - b - 0.65, 0.28, 0.72), IRON, 0.96));
			out.add(new Fill(xf.rect(hw * 0.56 - 0.28, hh - b - 0.65, 0.28, 0.72), IRON, 0.96));
			// Iron pull-ring along south edge
			out.add(new Stroke(xf.circle(0, -hh + b + 0.42, 0.22), IRON, 0.95, line * 1.1));
			out.add(new Fill(xf.circle(0, -hh + b + 0.20, 0.10), IRON, 0.95));
		}
		out.add(new Stroke(xf.rect(-hw + b, -hh + b, (hw - b) * 2, (hh - b) * 2), INK, 0.8, line * 0.75));
		out.add(new Stroke(xf.rect(-hw, -hh, hw * 2, hh * 2), INK, 0.95, line * 1.1));
	}

	private static void drawSpiralStairs(
		List<Primitive> out, Xf xf, double r, String finish, double line, boolean contrast) {
		int base = (!finish.isEmpty() && isWoodFinish(finish)) ? woodColor(finish, -1, WOOD_MID, contrast)
				: stoneColor(finish, -1, 0x9b968a, contrast);
		if (!contrast) {
			out.add(new Fill(xf.shadowCircle(0, 0, r, 0.24, 0.30), SHADOW, 0.24));
		}
		out.add(new Fill(xf.circle(0, 0, r), adjustRgb(base, 0.72), 1.0));
		int steps = 11;
		double innerR = r * 0.24;
		for (int i = 0; i < steps; i++) {
			double a0 = CartoMath.degToRad(i * (330.0 / steps));
			double a1 = CartoMath.degToRad((i + 1) * (330.0 / steps));
			double shade = 0.62 + 0.52 * ((double) i / (steps - 1));
			int col = contrast ? (i % 2 == 0 ? 0xe0ddd4 : 0xd0cdc4) : adjustRgb(base, shade);
			PathData tread = xf.polygon(new double[][] {{StrictMath.cos(a0) * innerR, StrictMath.sin(a0) * innerR},
					{StrictMath.cos(a0) * r * 0.94, StrictMath.sin(a0) * r * 0.94},
					{StrictMath.cos(a1) * r * 0.94, StrictMath.sin(a1) * r * 0.94},
					{StrictMath.cos(a1) * innerR, StrictMath.sin(a1) * innerR}});
			out.add(new Fill(tread, col, 1.0));
			out.add(new Stroke(tread, INK, 0.78, line * 0.7));
		}
		// Central stone/timber newel post
		out.add(new Fill(xf.circle(0, 0, innerR), adjustRgb(base, 1.08), 1.0));
		out.add(new Stroke(xf.circle(0, 0, innerR), INK, 0.92, line * 0.95));
		// Curved direction arc indicator
		out.add(new Stroke(xf.arc(0, 0, r * 0.62, 30, 290), INK, 0.55, line * 0.85));
		out.add(new Stroke(xf.circle(0, 0, r), INK, 0.95, line * 1.25));
	}

	private static void drawChimneyFlue(
		List<Primitive> out, Xf xf, double hw, double hh, int tint, String finish, double line, boolean contrast,
		long seed) {
		int stone = stoneColor(finish, tint, STONE_MID, contrast);
		int mortar = adjustRgb(stone, 0.68);
		int cap = adjustRgb(stone, 1.12);
		if (!contrast) {
			out.add(new Fill(xf.shadowRect(-hw, -hh, hw * 2, hh * 2, 0.30, 0.36), SHADOW, 0.28));
		}
		out.add(new Fill(xf.rect(-hw, -hh, hw * 2, hh * 2), mortar, 1.0));
		double inset = Math.min(0.24, Math.min(hw, hh) * 0.18);
		out.add(new Fill(xf.rect(-hw + inset, -hh + inset, (hw - inset) * 2, (hh - inset) * 2), stone, 1.0));
		addStoneTexture(out, xf, hw - inset, hh - inset, finish, line, contrast, seed);
		// Masonry corner joints
		out.add(new Stroke(xf.line(-hw, 0, -hw + inset * 1.6, 0), INK, 0.55, line * 0.65));
		out.add(new Stroke(xf.line(hw - inset * 1.6, 0, hw, 0), INK, 0.55, line * 0.65));
		out.add(new Stroke(xf.line(0, -hh, 0, -hh + inset * 1.6), INK, 0.55, line * 0.65));
		out.add(new Stroke(xf.line(0, hh - inset * 1.6, 0, hh), INK, 0.55, line * 0.65));
		// Inner brick/stone flue collar & dark soot shaft
		double fw = hw * 0.46;
		double fh = hh * 0.46;
		out.add(new Fill(xf.rect(-fw - 0.12, -fh - 0.12, (fw + 0.12) * 2, (fh + 0.12) * 2),
				contrast ? 0xc5c2b8 : mixRgb(cap, 0x9b5a42, 0.32), 1.0));
		out.add(new Fill(xf.rect(-fw, -fh, fw * 2, fh * 2), contrast ? 0x333333 : 0x1e1915, 0.96));
		out.add(new Stroke(xf.rect(-fw - 0.12, -fh - 0.12, (fw + 0.12) * 2, (fh + 0.12) * 2), INK, 0.85, line * 0.75));
		out.add(new Stroke(xf.rect(-hw, -hh, hw * 2, hh * 2), INK, 0.95, line * 1.2));
	}

	private static void drawPrivy(
		List<Primitive> out, Xf xf, double hw, double hh, int tint, String finish, double line, boolean contrast) {
		int wood = woodColor(finish, tint, WOOD_MID, contrast);
		int rim = adjustRgb(wood, 0.76);
		if (!contrast) {
			out.add(new Fill(xf.shadowRoundedRect(-hw, -hh, hw * 2, hh * 2, 0.16, 0.22, 0.26), SHADOW, 0.24));
		}
		// Scrubbed timber bench flush against +y back wall, facing -y
		out.add(new Fill(xf.roundedRect(-hw, -hh, hw * 2, hh * 2, 0.16), wood, 1.0));
		out.add(new Stroke(xf.line(-hw + 0.15, 0, hw - 0.15, 0), rim, 0.45, line * 0.55));
		double seatX = hw >= 1.4 ? -hw * 0.22 : 0.0;
		double seatR = Math.min(0.58, Math.min(hw, hh) * 0.54);
		out.add(new Fill(xf.circle(seatX, -hh * 0.08, seatR), contrast ? 0x333333 : 0x221c16, 0.94));
		out.add(new Stroke(xf.circle(seatX, -hh * 0.08, seatR + 0.12), rim, 0.85, line * 0.75));
		// Hinged wooden lid resting upright against back wall (+y)
		out.add(new Fill(xf.ellipse(seatX, hh * 0.58, seatR * 0.95, hh * 0.24), adjustRgb(wood, 1.14), 0.96));
		out.add(new Stroke(xf.ellipse(seatX, hh * 0.58, seatR * 0.95, hh * 0.24), INK, 0.8, line * 0.6));
		// Small lime bucket + scoop on right side
		if (hw >= 1.4 && !contrast) {
			double bx = hw * 0.54;
			out.add(new Fill(xf.circle(bx, 0, 0.34), adjustRgb(wood, 0.82), 0.96));
			out.add(new Fill(xf.circle(bx, 0, 0.23), 0xe6e2d6, 0.95));
			out.add(new Stroke(xf.circle(bx, 0, 0.34), INK, 0.82, line * 0.55));
		}
		out.add(new Stroke(xf.roundedRect(-hw, -hh, hw * 2, hh * 2, 0.16), INK, 0.92, line * 1.05));
	}

	private static void drawRug(
		List<Primitive> out, Xf xf, double hw, double hh, int color, boolean runner, String variant, double line,
		boolean contrast, long seed) {
		if ("FUR".equals(variant)) {
			drawFurPeltRug(out, xf, hw, hh, color, line, contrast, seed);
			return;
		}
		boolean ornate = "ORNATE".equals(variant);
		boolean tattered = "TATTERED".equals(variant);
		int base = contrast ? 0xdad7ce : (tattered ? mixRgb(color, 0x7e7668, 0.35) : color);
		int border = adjustRgb(base, 0.68);
		int gold = contrast ? 0x555555 : 0xd3a84f;
		int inner = adjustRgb(base, 1.12);

		if (!contrast) {
			out.add(new Fill(xf.shadowRect(-hw, -hh, hw * 2, hh * 2, 0.10, 0.12), SHADOW, 0.16));
		}
		boolean horizontal = hw >= hh;
		double fringeLen = ornate ? 0.34 : 0.28;
		int tassels = Math.max(5, (int) Math.round((horizontal ? hh * 2 : hw * 2) / 0.42));
		for (int i = 0; i < tassels; i++) {
			if (tattered && rand(seed, i + 40L) < 0.42) {
				continue;
			}
			double t = (i + 0.5) / tassels;
			if (horizontal) {
				double ly = -hh + 0.15 + t * (hh * 2 - 0.30);
				out.add(new Stroke(xf.line(-hw - fringeLen, ly, -hw, ly), 0xd8c89e, 0.85, line * 0.65));
				out.add(new Stroke(xf.line(hw, ly, hw + fringeLen, ly), 0xd8c89e, 0.85, line * 0.65));
			} else {
				double lx = -hw + 0.15 + t * (hw * 2 - 0.30);
				out.add(new Stroke(xf.line(lx, -hh - fringeLen, lx, -hh), 0xd8c89e, 0.85, line * 0.65));
				out.add(new Stroke(xf.line(lx, hh, lx, hh + fringeLen), 0xd8c89e, 0.85, line * 0.65));
			}
		}

		out.add(new Fill(xf.rect(-hw, -hh, hw * 2, hh * 2), border, 0.96));
		double b1 = Math.min(0.32, Math.min(hw, hh) * 0.18);
		out.add(new Fill(xf.rect(-hw + b1, -hh + b1, (hw - b1) * 2, (hh - b1) * 2), base, 0.96));
		double b2 = b1 + Math.min(0.22, Math.min(hw, hh) * 0.12);
		out.add(new Stroke(xf.rect(-hw + b2, -hh + b2, (hw - b2) * 2, (hh - b2) * 2), gold, tattered ? 0.48 : 0.85,
				line * (ornate ? 1.15 : 0.95)));
		double b3 = b2 + Math.min(0.24, Math.min(hw, hh) * 0.12);
		if (hw > b3 + 0.3 && hh > b3 + 0.3) {
			out.add(new Stroke(xf.rect(-hw + b3, -hh + b3, (hw - b3) * 2, (hh - b3) * 2),
					ornate ? gold : adjustRgb(base, 0.58), ornate ? 0.65 : 0.55, line * 0.55));
		}

		if (!contrast) {
			int medallions = runner && hw > hh * 2.2 ? 3 : 1;
			for (int m = 0; m < medallions; m++) {
				double mx = medallions == 1 ? 0.0 : -hw * 0.58 + (hw * 1.16 * m) / (medallions - 1);
				double dx = Math.min(hw * (runner ? 0.18 : 0.36), hh * 0.65);
				double dy = Math.min(hh * 0.46, dx * 0.85);
				PathData outerDiamond = xf.polygon(new double[][] {{mx, dy}, {mx + dx, 0}, {mx, -dy}, {mx - dx, 0}});
				out.add(new Fill(outerDiamond, inner, 0.72));
				out.add(new Stroke(outerDiamond, gold, tattered ? 0.45 : 0.82, line * 0.8));
				if (ornate) {
					out.add(new Fill(xf.star(mx, 0, Math.min(dx, dy) * 0.62, Math.min(dx, dy) * 0.30, 8, 0), gold,
							0.78));
				}
				PathData innerDiamond = xf.polygon(
						new double[][] {{mx, dy * 0.48}, {mx + dx * 0.48, 0}, {mx, -dy * 0.48}, {mx - dx * 0.48, 0}});
				out.add(new Fill(innerDiamond, border, 0.8));
				out.add(new Fill(xf.circle(mx, 0, Math.min(dx, dy) * 0.18), gold, 0.9));
			}
			if (ornate) {
				for (double sx : new double[] {-1, 1}) {
					for (double sy : new double[] {-1, 1}) {
						out.add(new Fill(xf.circle(sx * (hw - b2 - 0.22), sy * (hh - b2 - 0.22), 0.14), gold, 0.82));
					}
				}
			}
			if (tattered) {
				// Threadbare worn patches & frayed dark stains
				out.add(new Fill(xf.scallopedCrown(hw * 0.32, -hh * 0.25, Math.min(hw, hh) * 0.34, 6, seed), 0x8b7e68,
						0.45));
				out.add(new Fill(xf.scallopedCrown(-hw * 0.42, hh * 0.22, Math.min(hw, hh) * 0.26, 5, seed ^ 19L),
						0x3c342b, 0.30));
			}
		}
		out.add(new Stroke(xf.rect(-hw, -hh, hw * 2, hh * 2), INK, 0.75, line * 0.75));
	}

	private static void drawFurPeltRug(
		List<Primitive> out, Xf xf, double hw, double hh, int tint, double line, boolean contrast, long seed) {
		int fur = contrast ? 0xdad7ce : (tint == 0x8e3232 ? 0x6b4e38 : tint);
		int darkFur = adjustRgb(fur, 0.70);
		int lightFur = adjustRgb(fur, 1.24);
		// Organic bearskin/wolfskin stretched pelt polygon with head, 4 splayed paws & rump
		double[][] pts = {{0, hh * 0.98}, {hw * 0.26, hh * 0.74}, {hw * 0.88, hh * 0.78}, {hw * 0.96, hh * 0.42},
				{hw * 0.62, hh * 0.12}, {hw * 0.66, -hh * 0.26}, {hw * 0.92, -hh * 0.58}, {hw * 0.74, -hh * 0.86},
				{hw * 0.30, -hh * 0.64}, {0, -hh * 0.90}, {-hw * 0.30, -hh * 0.64}, {-hw * 0.74, -hh * 0.86},
				{-hw * 0.92, -hh * 0.58}, {-hw * 0.66, -hh * 0.26}, {-hw * 0.62, hh * 0.12}, {-hw * 0.96, hh * 0.42},
				{-hw * 0.88, hh * 0.78}, {-hw * 0.26, hh * 0.74}};
		PathData pelt = xf.smoothClosed(pts);
		if (!contrast) {
			out.add(new Fill(pelt.transformed(0.14 * xf.ppf, 0.16 * xf.ppf, 1.0, 0.0), SHADOW, 0.20));
		}
		out.add(new Fill(pelt, darkFur, 0.97));
		out.add(new Fill(xf.ellipse(0, 0, hw * 0.52, hh * 0.62), fur, 0.92));
		// Dorsal ridge highlight along center spine
		out.add(new Fill(xf.ellipse(0, hh * 0.08, hw * 0.24, hh * 0.46), lightFur, 0.55));
		// Bear/wolf head & ears at north end
		out.add(new Fill(xf.circle(-hw * 0.22, hh * 0.72, Math.min(hw, hh) * 0.10), darkFur, 0.95));
		out.add(new Fill(xf.circle(hw * 0.22, hh * 0.72, Math.min(hw, hh) * 0.10), darkFur, 0.95));
		out.add(new Fill(xf.ellipse(0, hh * 0.74, hw * 0.22, hh * 0.20), fur, 0.98));
		out.add(new Fill(xf.circle(0, hh * 0.90, Math.min(hw, hh) * 0.06), 0x201a16, 0.95));
		// Subtle hand-inked fur hatch ticks
		if (!contrast) {
			for (int i = 0; i < 10; i++) {
				long h = CartoMath.hashLongs(seed, i, 877L);
				double fx = (rand(h, 1) - 0.5) * hw * 0.9;
				double fy = (rand(h, 2) - 0.5) * hh * 1.1;
				out.add(new Stroke(xf.line(fx, fy, fx + (fx >= 0 ? 0.18 : -0.18), fy - 0.20), darkFur, 0.45,
						line * 0.48));
			}
		}
		out.add(new Stroke(pelt, INK, 0.82, line * 0.85));
	}

	private static void drawCrate(
		List<Primitive> out, Xf xf, double hw, double hh, int tint, String finish, double line, boolean contrast) {
		int wood = woodColor(finish, tint, 0xa27747, contrast);
		int frame = adjustRgb(wood, 0.82);
		if (!contrast) {
			out.add(new Fill(xf.shadowRect(-hw, -hh, hw * 2, hh * 2, 0.25, 0.30), SHADOW, 0.26));
		}
		out.add(new Fill(xf.rect(-hw, -hh, hw * 2, hh * 2), frame, 1.0));
		double b = Math.min(0.28, hw * 0.22);
		out.add(new Fill(xf.rect(-hw + b, -hh + b, (hw - b) * 2, (hh - b) * 2), wood, 1.0));
		out.add(new Stroke(xf.line(-hw + b, -hh * 0.25, hw - b, -hh * 0.25), adjustRgb(wood, 0.75), 0.55, line * 0.55));
		out.add(new Stroke(xf.line(-hw + b, hh * 0.25, hw - b, hh * 0.25), adjustRgb(wood, 0.75), 0.55, line * 0.55));
		double diagW = xf.px(Math.min(0.32, hw * 0.26));
		out.add(new Stroke(xf.line(-hw + b * 0.8, -hh + b * 0.8, hw - b * 0.8, hh - b * 0.8), frame, 0.96, diagW));
		out.add(new Stroke(xf.line(-hw + b * 0.8, -hh + b * 0.8, hw - b * 0.8, hh - b * 0.8), INK, 0.45, line * 0.5));
		out.add(new Stroke(xf.rect(-hw + b, -hh + b, (hw - b) * 2, (hh - b) * 2), INK, 0.65, line * 0.65));
		out.add(new Stroke(xf.rect(-hw, -hh, hw * 2, hh * 2), INK, 0.92, line * 1.1));
	}

	private static void drawBarrel(
		List<Primitive> out, Xf xf, double r, int tint, String finish, double line, boolean contrast, long seed) {
		int wood = woodColor(finish, tint, 0x8b5f38, contrast);
		if (!contrast) {
			out.add(new Fill(xf.shadowCircle(0, 0, r, 0.22, 0.28), SHADOW, 0.26));
		}
		out.add(new Fill(xf.circle(0, 0, r), IRON, 1.0));
		out.add(new Fill(xf.circle(0, 0, r * 0.84), wood, 1.0));
		double angle = rand(seed, 5L) * 180.0;
		Xf lidXf = xf.child(0, 0, angle);
		for (int i = -1; i <= 1; i++) {
			double ly = i * r * 0.36;
			double span = Math.sqrt(Math.max(0.0, (r * 0.82) * (r * 0.82) - ly * ly));
			out.add(new Stroke(lidXf.line(-span, ly, span, ly), adjustRgb(wood, 0.68), 0.6, line * 0.55));
		}
		out.add(new Fill(lidXf.circle(r * 0.36, 0, r * 0.13), 0x452b17, 0.95));
		out.add(new Stroke(xf.circle(0, 0, r * 0.84), INK, 0.72, line * 0.65));
		out.add(new Stroke(xf.circle(0, 0, r), INK, 0.92, line * 1.05));
	}

	private static void drawChest(
		List<Primitive> out, Xf xf, double hw, double hh, int tint, String finish, String variant, String state,
		double line, boolean contrast) {
		boolean ornate = "ORNATE".equals(variant);
		boolean strongbox = "STRONGBOX".equals(variant);
		int body = strongbox ? (contrast ? 0xc0c2c6 : 0x4c525a)
				: woodColor(finish, tint, ornate ? 0x6b2f23 : 0x764c28, contrast);
		int bandColor = ornate ? BRASS : IRON;
		if (!contrast) {
			out.add(new Fill(xf.shadowRoundedRect(-hw, -hh, hw * 2, hh * 2, 0.16, 0.22, 0.26), SHADOW, 0.28));
		}
		if ("OPEN".equals(state)) {
			out.add(new Fill(xf.roundedRect(-hw, -hh, hw * 2, hh * 2, 0.16), adjustRgb(body, 0.58), 1.0));
			out.add(new Fill(xf.rect(-hw + 0.22, -hh + 0.22, hw * 2 - 0.44, hh * 1.2), 0x1e1610, 1.0));
			out.add(new Fill(xf.rect(-hw + 0.12, hh * 0.28, hw * 2 - 0.24, hh * 0.68), body, 1.0));
		} else {
			out.add(new Fill(xf.roundedRect(-hw, -hh, hw * 2, hh * 2, 0.16), body, 1.0));
			out.add(new Fill(xf.rect(-hw + 0.12, -hh * 0.28, hw * 2 - 0.24, hh * 0.56), adjustRgb(body, 1.22), 0.55));
		}
		double bandW = Math.max(0.22, hw * 0.18);
		out.add(new Fill(xf.rect(-hw * 0.62 - bandW * 0.5, -hh, bandW, hh * 2), bandColor, 0.95));
		out.add(new Fill(xf.rect(hw * 0.62 - bandW * 0.5, -hh, bandW, hh * 2), bandColor, 0.95));
		if (strongbox) {
			out.add(new Fill(xf.rect(-hw, -bandW * 0.45, hw * 2, bandW * 0.9), adjustRgb(IRON, 0.82), 0.92));
			for (double rx : new double[] {-hw * 0.62, hw * 0.62}) {
				for (double ry : new double[] {-hh * 0.65, hh * 0.65}) {
					out.add(new Fill(xf.circle(rx, ry, 0.08), 0x9aa2aa, 0.9));
				}
			}
		} else if (ornate && !contrast) {
			out.add(new Stroke(xf.roundedRect(-hw + 0.10, -hh + 0.10, hw * 2 - 0.20, hh * 2 - 0.20, 0.12), BRASS, 0.82,
					line * 0.65));
			out.add(new Fill(xf.circle(0, 0, Math.min(hw, hh) * 0.24), BRASS, 0.92));
		}
		out.add(new Fill(xf.roundedRect(-0.26, -hh - 0.04, 0.52, 0.42, 0.08), strongbox ? 0x767c84 : BRASS, 0.98));
		out.add(new Stroke(xf.roundedRect(-0.26, -hh - 0.04, 0.52, 0.42, 0.08), INK, 0.85, line * 0.6));
		if ("LOCKED".equals(state)) {
			out.add(new Fill(xf.circle(0, -hh + 0.16, 0.08), INK, 0.95));
		}
		out.add(new Stroke(xf.roundedRect(-hw, -hh, hw * 2, hh * 2, 0.16), INK, 0.94, line * 1.1));
	}

	// =========================================================================
	// Dungeon & Crypt Props
	// =========================================================================

	private static void drawPillarRound(
		List<Primitive> out, Xf xf, double r, int tint, String finish, double line, boolean contrast, long seed) {
		int stone = stoneColor(finish, tint, STONE_MID, contrast);
		if (!contrast) {
			out.add(new Fill(xf.shadowCircle(0, 0, r * 1.05, 0.45, 0.52), SHADOW, 0.30));
		}
		double pl = r * 0.96;
		out.add(new Fill(xf.roundedRect(-pl, -pl, pl * 2, pl * 2, 0.18), adjustRgb(stone, 0.80), 0.92));
		out.add(new Stroke(xf.roundedRect(-pl, -pl, pl * 2, pl * 2, 0.18), INK, 0.72, line * 0.8));
		out.add(new Fill(xf.circle(0, 0, r * 0.88), stone, 1.0));
		out.add(new Fill(xf.circle(-r * 0.08, r * 0.08, r * 0.68), adjustRgb(stone, 1.14), 0.85));
		addStoneTexture(out, xf, r * 0.65, r * 0.65, finish, line, contrast, seed);
		out.add(new Stroke(xf.circle(0, 0, r * 0.68), adjustRgb(stone, 0.70), 0.6, line * 0.65));
		for (int i = 0; i < 8; i++) {
			double rad = CartoMath.degToRad(i * 45.0);
			double c = StrictMath.cos(rad);
			double s = StrictMath.sin(rad);
			out.add(new Stroke(xf.line(c * r * 0.70, s * r * 0.70, c * r * 0.88, s * r * 0.88), adjustRgb(stone, 0.65),
					0.55, line * 0.55));
		}
		out.add(new Stroke(xf.circle(0, 0, r * 0.88), INK, 0.95, line * 1.15));
	}

	private static void drawPillarSquare(
		List<Primitive> out, Xf xf, double hw, double hh, int tint, String finish, double line, boolean contrast,
		long seed) {
		int stone = stoneColor(finish, tint, STONE_MID, contrast);
		if (!contrast) {
			out.add(new Fill(xf.shadowRect(-hw, -hh, hw * 2, hh * 2, 0.45, 0.52), SHADOW, 0.30));
		}
		out.add(new Fill(xf.rect(-hw, -hh, hw * 2, hh * 2), adjustRgb(stone, 0.82), 1.0));
		double m = Math.min(0.32, hw * 0.22);
		out.add(new Fill(xf.rect(-hw + m, -hh + m, (hw - m) * 2, (hh - m) * 2), adjustRgb(stone, 1.12), 1.0));
		addStoneTexture(out, xf, hw - m, hh - m, finish, line, contrast, seed);
		out.add(new Stroke(xf.line(-hw, -hh, -hw + m, -hh + m), adjustRgb(stone, 0.6), 0.7, line * 0.65));
		out.add(new Stroke(xf.line(hw, -hh, hw - m, -hh + m), adjustRgb(stone, 0.6), 0.7, line * 0.65));
		out.add(new Stroke(xf.line(hw, hh, hw - m, hh - m), adjustRgb(stone, 0.6), 0.7, line * 0.65));
		out.add(new Stroke(xf.line(-hw, hh, -hw + m, hh - m), adjustRgb(stone, 0.6), 0.7, line * 0.65));
		out.add(new Stroke(xf.rect(-hw + m, -hh + m, (hw - m) * 2, (hh - m) * 2), INK, 0.65, line * 0.7));
		out.add(new Stroke(xf.rect(-hw, -hh, hw * 2, hh * 2), INK, 0.95, line * 1.15));
	}

	private static void drawAltar(
		List<Primitive> out, Xf xf, double hw, double hh, int clothTint, String finish, String variant, double line,
		boolean contrast, long seed) {
		boolean arcane = "ARCANE".equals(variant);
		boolean blood = "BLOOD".equals(variant);
		boolean shattered = "SHATTERED".equals(variant) || "BROKEN".equals(variant);
		String stoneFin = !finish.isEmpty() ? finish : (blood ? "OBSIDIAN" : arcane ? "MARBLE" : "STONE");
		int stone = stoneColor(stoneFin, -1, 0xbdb7aa, contrast);
		int cloth = tintOr(clothTint, 0x6f3e8c, contrast);

		if (!contrast) {
			out.add(new Fill(xf.shadowRect(-hw, -hh, hw * 2, hh * 2, 0.38, 0.44), SHADOW, 0.28));
		}
		out.add(new Fill(xf.rect(-hw, -hh, hw * 2, hh * 2), adjustRgb(stone, 0.85), 1.0));
		out.add(new Stroke(xf.rect(-hw, -hh, hw * 2, hh * 2), INK, 0.9, line * 1.1));
		double step = Math.min(0.38, hh * 0.24);
		out.add(new Fill(xf.rect(-hw + step, -hh + step, (hw - step) * 2, (hh - step) * 2), stone, 1.0));
		addStoneTexture(out, xf, hw - step, hh - step, stoneFin, line, contrast, seed);
		out.add(new Stroke(xf.rect(-hw + step, -hh + step, (hw - step) * 2, (hh - step) * 2), adjustRgb(stone, 0.65),
				0.8, line * 0.75));

		if (arcane) {
			int rune = contrast ? 0x555555 : (clothTint >= 0 ? clothTint : 0x9b66e8);
			double sr = Math.min(hw - step, hh - step) * 0.82;
			out.add(new Stroke(xf.circle(0, 0, sr), rune, 0.92, line * 0.95));
			out.add(new Stroke(xf.star(0, 0, sr * 0.92, sr * 0.42, 6, 0), rune, 0.85, line * 0.75));
			out.add(new Fill(xf.circle(0, 0, sr * 0.28), rune, 0.88));
			out.add(new Fill(xf.circle(0, 0, sr * 0.14), 0xf0e6ff, 0.98));
		} else if (blood) {
			out.add(new Fill(xf.scallopedCrown(0, 0.05, Math.min(hw, hh) * 0.64, 7, seed), 0x6f1114, 0.92));
			out.add(new Fill(xf.circle(hw * 0.22, -hh * 0.56, 0.34), 0x7c1618, 0.88));
			out.add(new Fill(xf.circle(-hw * 0.60, 0, 0.28), IRON, 0.95));
			out.add(new Fill(xf.circle(-hw * 0.60, 0, 0.16), 0x92181a, 0.95));
			out.add(new Fill(xf.circle(hw * 0.60, 0, 0.28), IRON, 0.95));
			out.add(new Fill(xf.circle(hw * 0.60, 0, 0.16), 0x92181a, 0.95));
		} else {
			double cw = hw * 0.36;
			out.add(new Fill(xf.rect(-cw, -hh + step * 0.35, cw * 2, (hh - step * 0.35) * 2), cloth, 0.95));
			out.add(new Stroke(xf.line(-cw + 0.14, -hh + step * 0.35, -cw + 0.14, hh - step * 0.35), BRASS, 0.9,
					line * 0.75));
			out.add(new Stroke(xf.line(cw - 0.14, -hh + step * 0.35, cw - 0.14, hh - step * 0.35), BRASS, 0.9,
					line * 0.75));
			out.add(new Stroke(xf.rect(-cw, -hh + step * 0.35, cw * 2, (hh - step * 0.35) * 2), INK, 0.75,
					line * 0.65));
			double cx = hw * 0.64;
			for (double sx : new double[] {-cx, cx}) {
				out.add(new Fill(xf.circle(sx, 0, 0.32), BRASS, 0.95));
				out.add(new Fill(xf.circle(sx, 0, 0.16), 0xfff0c8, 0.95));
				out.add(new Stroke(xf.circle(sx, 0, 0.32), INK, 0.8, line * 0.6));
			}
		}

		if (shattered) {
			PathData.Builder cr = PathData.builder();
			double[] p0 = xf.pt(-hw * 0.45, -hh);
			double[] p1 = xf.pt(-hw * 0.10, -hh * 0.10);
			double[] p2 = xf.pt(hw * 0.24, hh * 0.25);
			double[] p3 = xf.pt(hw * 0.48, hh);
			cr.moveTo(p0[0], p0[1]).lineTo(p1[0], p1[1]).lineTo(p2[0], p2[1]).lineTo(p3[0], p3[1]);
			out.add(new Stroke(cr.build(), 0x1a1612, 0.95, line * 1.6));
			out.add(new Fill(xf.irregularPoly(hw * 0.86, -hh - 0.34, 0.36, 5, seed), stone, 0.96));
			out.add(new Stroke(xf.irregularPoly(hw * 0.86, -hh - 0.34, 0.36, 5, seed), INK, 0.85, line * 0.7));
		}
	}

	private static void drawBrazier(
		List<Primitive> out, Xf xf, double r, boolean lit, double line, boolean contrast, long seed) {
		if (!contrast) {
			out.add(new Fill(xf.shadowCircle(0, 0, r * 1.05, 0.28, 0.32), SHADOW, 0.28));
		}
		for (int i = 0; i < 3; i++) {
			double rad = CartoMath.degToRad(i * 120.0 + 30.0);
			out.add(new Stroke(xf.line(0, 0, StrictMath.cos(rad) * r * 1.15, StrictMath.sin(rad) * r * 1.15), IRON,
					0.95, xf.px(0.28)));
		}
		out.add(new Fill(xf.circle(0, 0, r), IRON, 1.0));
		out.add(new Fill(xf.circle(0, 0, r * 0.78), 0x2a201b, 1.0));
		if (lit) {
			out.add(new Fill(xf.circle(0, 0, r * 0.70), 0xb83610, 0.92));
			out.add(new Fill(xf.circle(0, 0, r * 0.52), 0xf07a1c, 0.95));
			out.add(new Fill(xf.circle(-r * 0.08, r * 0.06, r * 0.34), 0xffc842, 0.96));
			out.add(new Fill(xf.circle(0, 0, r * 0.18), 0xfff7cc, 0.98));
		}
		out.add(new Stroke(xf.circle(0, 0, r), INK, 0.92, line * 1.05));
		out.add(new Stroke(xf.circle(0, 0, r * 0.80), adjustRgb(IRON, 1.45), 0.55, line * 0.55));
	}

	private static void drawTorchSconce(
		List<Primitive> out, Xf xf, double r, boolean lit, double line, boolean contrast) {
		double rr = Math.max(0.45, r);
		out.add(new Fill(xf.circle(0, 0, rr), IRON, 1.0));
		if (lit) {
			out.add(new Fill(xf.circle(0, 0, rr * 0.76), 0xe86b18, 0.95));
			out.add(new Fill(xf.circle(0, 0, rr * 0.48), 0xffcf4d, 0.98));
			out.add(new Fill(xf.circle(0, 0, rr * 0.24), 0xfffbe0, 1.0));
		} else {
			out.add(new Fill(xf.circle(0, 0, rr * 0.65), 0x3b2c22, 1.0));
		}
		out.add(new Stroke(xf.circle(0, 0, rr), INK, 0.9, line * 0.9));
	}

	private static void drawLantern(List<Primitive> out, Xf xf, double r, boolean lit, double line, boolean contrast) {
		double rr = Math.max(0.48, r);
		out.add(new Fill(xf.regularPolygon(0, 0, rr, 6, 0), BRASS, 1.0));
		if (lit) {
			out.add(new Fill(xf.circle(0, 0, rr * 0.68), 0xffd264, 0.96));
			out.add(new Fill(xf.circle(0, 0, rr * 0.36), 0xfffbe2, 1.0));
		} else {
			out.add(new Fill(xf.circle(0, 0, rr * 0.62), 0x454542, 0.95));
		}
		out.add(new Stroke(xf.regularPolygon(0, 0, rr, 6, 0), INK, 0.9, line * 0.9));
	}

	private static void drawStatue(
		List<Primitive> out, Xf xf, double r, int tint, String finish, double line, boolean contrast) {
		int stone = stoneColor(finish, tint, 0xaba69a, contrast);
		if (!contrast) {
			out.add(new Fill(xf.shadowRect(-r, -r, r * 2, r * 2, 0.38, 0.45), SHADOW, 0.28));
		}
		out.add(new Fill(xf.rect(-r, -r, r * 2, r * 2), adjustRgb(stone, 0.82), 1.0));
		out.add(new Stroke(xf.rect(-r, -r, r * 2, r * 2), INK, 0.9, line));
		out.add(new Fill(xf.ellipse(0, 0, r * 0.72, r * 0.42), stone, 1.0));
		out.add(new Stroke(xf.ellipse(0, 0, r * 0.72, r * 0.42), INK, 0.85, line * 0.85));
		out.add(new Fill(xf.circle(0, r * 0.05, r * 0.34), adjustRgb(stone, 1.15), 1.0));
		out.add(new Stroke(xf.circle(0, r * 0.05, r * 0.34), INK, 0.9, line * 0.85));
	}

	private static void drawFountain(
		List<Primitive> out, Xf xf, double r, String finish, double line, boolean contrast, long seed) {
		int stone = stoneColor(finish, -1, 0xa5a094, contrast);
		if (!contrast) {
			out.add(new Fill(xf.shadowCircle(0, 0, r, 0.34, 0.40), SHADOW, 0.26));
		}
		out.add(new Fill(xf.circle(0, 0, r), stone, 1.0));
		addStoneTexture(out, xf, r * 0.9, r * 0.9, finish, line, contrast, seed);
		for (int i = 0; i < 12; i++) {
			double rad = CartoMath.degToRad(i * 30.0);
			double c = StrictMath.cos(rad);
			double s = StrictMath.sin(rad);
			out.add(new Stroke(xf.line(c * r * 0.78, s * r * 0.78, c * r, s * r), adjustRgb(stone, 0.68), 0.75,
					line * 0.65));
		}
		out.add(new Fill(xf.circle(0, 0, r * 0.78), contrast ? 0xededeb : 0x4b7f94, 1.0));
		out.add(new Fill(xf.circle(0, 0, r * 0.64), contrast ? 0xe4e4e0 : 0x5c96ab, 0.85));
		out.add(new Stroke(xf.circle(0, 0, r * 0.56), 0xb8dce8, 0.45, line * 0.6));
		out.add(new Stroke(xf.circle(0, 0, r * 0.40), 0xcceaf4, 0.55, line * 0.55));
		out.add(new Fill(xf.circle(0, 0, r * 0.28), adjustRgb(stone, 1.08), 1.0));
		out.add(new Stroke(xf.circle(0, 0, r * 0.28), INK, 0.82, line * 0.8));
		out.add(new Fill(xf.circle(0, 0, r * 0.13), 0xd8eff6, 0.95));
		out.add(new Stroke(xf.circle(0, 0, r * 0.78), INK, 0.85, line * 0.85));
		out.add(new Stroke(xf.circle(0, 0, r), INK, 0.95, line * 1.15));
	}

	private static void drawSarcophagus(
		List<Primitive> out, Xf xf, double hw, double hh, int tint, String finish, double line, boolean contrast,
		long seed) {
		int stone = stoneColor(finish, tint, 0x99958b, contrast);
		if (!contrast) {
			out.add(new Fill(xf.shadowRect(-hw, -hh, hw * 2, hh * 2, 0.34, 0.40), SHADOW, 0.28));
		}
		out.add(new Fill(xf.rect(-hw, -hh, hw * 2, hh * 2), adjustRgb(stone, 0.82), 1.0));
		double b = Math.min(0.32, hw * 0.20);
		out.add(new Fill(xf.rect(-hw + b, -hh + b, (hw - b) * 2, (hh - b) * 2), stone, 1.0));
		double b2 = b + Math.min(0.28, hw * 0.18);
		out.add(new Fill(xf.rect(-hw + b2, -hh + b2, (hw - b2) * 2, (hh - b2) * 2), adjustRgb(stone, 1.12), 1.0));
		addStoneTexture(out, xf, hw - b2, hh - b2, finish, line, contrast, seed);
		out.add(new Stroke(xf.line(-hw, -hh, -hw + b2, -hh + b2), adjustRgb(stone, 0.62), 0.7, line * 0.65));
		out.add(new Stroke(xf.line(hw, -hh, hw - b2, -hh + b2), adjustRgb(stone, 0.62), 0.7, line * 0.65));
		out.add(new Stroke(xf.line(hw, hh, hw - b2, hh - b2), adjustRgb(stone, 0.62), 0.7, line * 0.65));
		out.add(new Stroke(xf.line(-hw, hh, -hw + b2, hh - b2), adjustRgb(stone, 0.62), 0.7, line * 0.65));
		int relief = adjustRgb(stone, 1.24);
		int reliefShade = adjustRgb(stone, 0.68);
		out.add(new Stroke(xf.line(0, -hh + b2 + 0.35, 0, hh - b2 - 0.35), reliefShade, 0.75, xf.px(0.30)));
		out.add(new Stroke(xf.line(-hw * 0.45, hh * 0.24, hw * 0.45, hh * 0.24), reliefShade, 0.75, xf.px(0.28)));
		out.add(new Stroke(xf.line(-0.04, -hh + b2 + 0.38, -0.04, hh - b2 - 0.38), relief, 0.7, xf.px(0.16)));
		out.add(new Stroke(xf.line(-hw * 0.42, hh * 0.26, hw * 0.42, hh * 0.26), relief, 0.7, xf.px(0.14)));
		out.add(new Stroke(xf.rect(-hw + b, -hh + b, (hw - b) * 2, (hh - b) * 2), INK, 0.72, line * 0.7));
		out.add(new Stroke(xf.rect(-hw, -hh, hw * 2, hh * 2), INK, 0.94, line * 1.1));
	}

	private static void drawRubble(
		List<Primitive> out, Xf xf, double hw, double hh, String finish, double line, boolean contrast, long seed) {
		double r = Math.min(hw, hh);
		int stoneBase = stoneColor(finish, -1, STONE_MID, contrast);
		if (!contrast) {
			out.add(new Fill(xf.scallopedCrown(0, 0, r * 0.92, 7, seed), adjustRgb(stoneBase, 0.72), 0.22));
		}
		int rocks = 9;
		for (int i = 0; i < rocks; i++) {
			long h = CartoMath.hashLongs(seed, i, 77L);
			double ang = (2.0 * Math.PI * i) / rocks + (rand(h, 1) - 0.5) * 0.55;
			double dist = (i == 0 ? 0.10 : (0.28 + 0.50 * rand(h, 2))) * r;
			double rx = StrictMath.cos(ang) * dist;
			double ry = StrictMath.sin(ang) * dist;
			double sz = (i < 3 ? 0.34 + 0.16 * rand(h, 3) : 0.20 + 0.16 * rand(h, 3)) * r;
			int sides = 5 + (int) (Math.abs(h >>> 12) % 3);
			PathData rock = xf.irregularPoly(rx, ry, sz, sides, h);
			int shade = contrast ? 0xd0cdc5 : adjustRgb(stoneBase, 0.78 + 0.34 * rand(h, 4));
			if (!contrast) {
				out.add(new Fill(xf.shadowIrregularPoly(rx, ry, sz, sides, h, 0.16, 0.20), SHADOW, 0.24));
			}
			out.add(new Fill(rock, shade, 1.0));
			if (!contrast && i < 5) {
				out.add(new Fill(xf.irregularPoly(rx - sz * 0.14, ry + sz * 0.14, sz * 0.52, sides, h ^ 0x55L),
						adjustRgb(shade, 1.18), 0.75));
			}
			out.add(new Stroke(rock, INK, 0.88, line * 0.8));
		}
		for (int i = 0; i < 6; i++) {
			long h = CartoMath.hashLongs(seed, i, 173L);
			double ang = rand(h, 1) * 2.0 * Math.PI;
			double dist = (0.45 + 0.45 * rand(h, 2)) * r;
			double rx = StrictMath.cos(ang) * dist;
			double ry = StrictMath.sin(ang) * dist;
			out.add(new Fill(xf.circle(rx, ry, r * (0.07 + 0.05 * rand(h, 3))), adjustRgb(stoneBase, 0.68), 0.85));
		}
	}

	private static void drawPit(List<Primitive> out, Xf xf, double hw, double hh, double line, boolean contrast) {
		out.add(new Fill(xf.roundedRect(-hw, -hh, hw * 2, hh * 2, 0.35), STONE_DARK, 0.92));
		double s1 = Math.min(0.35, hw * 0.15);
		out.add(new Fill(xf.roundedRect(-hw + s1, -hh + s1, (hw - s1) * 2, (hh - s1) * 2, 0.24), 0x35322e, 1.0));
		double s2 = s1 + Math.min(0.45, hw * 0.18);
		out.add(new Fill(xf.roundedRect(-hw + s2, -hh + s2, (hw - s2) * 2, (hh - s2) * 2, 0.16), 0x161412, 1.0));
		out.add(new Stroke(xf.roundedRect(-hw, -hh, hw * 2, hh * 2, 0.35), INK, 0.95, line * 1.1));
	}

	private static void drawWeaponRack(
		List<Primitive> out, Xf xf, double hw, double hh, String finish, double line, boolean contrast) {
		int wood = woodColor(finish, -1, WOOD_DARK, contrast);
		if (!contrast) {
			out.add(new Fill(xf.shadowRect(-hw, -hh, hw * 2, hh * 2, 0.20, 0.24), SHADOW, 0.24));
		}
		out.add(new Fill(xf.rect(-hw, -hh, hw * 2, hh * 2), wood, 1.0));
		int count = 5;
		for (int i = 0; i < count; i++) {
			double lx = -hw * 0.72 + (hw * 1.44 * i) / (count - 1);
			out.add(new Stroke(xf.line(lx, -hh * 0.85, lx, hh * 0.85), 0xbec4cc, 0.95, line * 1.15));
		}
		out.add(new Stroke(xf.rect(-hw, -hh, hw * 2, hh * 2), INK, 0.9, line));
	}

	private static void drawAnvil(List<Primitive> out, Xf xf, double hw, double hh, double line, boolean contrast) {
		if (!contrast) {
			out.add(new Fill(xf.shadowRect(-hw, -hh, hw * 2, hh * 2, 0.24, 0.28), SHADOW, 0.28));
		}
		out.add(new Fill(xf.roundedRect(-hw * 0.85, -hh * 0.85, hw * 1.7, hh * 1.7, 0.2), WOOD_DARK, 1.0));
		PathData body = xf.polygon(new double[][] {{-hw * 0.78, -hh * 0.45}, {hw * 0.28, -hh * 0.45},
				{hw * 0.92, -hh * 0.14}, {hw * 0.92, hh * 0.14}, {hw * 0.28, hh * 0.45}, {-hw * 0.78, hh * 0.45}});
		out.add(new Fill(body, IRON, 1.0));
		out.add(new Stroke(body, INK, 0.95, line * 1.05));
	}

	private static void drawCauldron(List<Primitive> out, Xf xf, double r, int tint, double line, boolean contrast) {
		int brew = tintOr(tint, 0x458b4e, contrast);
		if (!contrast) {
			out.add(new Fill(xf.shadowCircle(0, 0, r, 0.24, 0.28), SHADOW, 0.26));
		}
		out.add(new Fill(xf.circle(0, 0, r), 0x2c2e32, 1.0));
		out.add(new Fill(xf.circle(0, 0, r * 0.76), brew, 0.95));
		out.add(new Fill(xf.circle(-r * 0.22, r * 0.18, r * 0.16), adjustRgb(brew, 1.45), 0.75));
		out.add(new Fill(xf.circle(r * 0.24, -r * 0.16, r * 0.11), adjustRgb(brew, 1.5), 0.75));
		out.add(new Stroke(xf.circle(0, 0, r), INK, 0.95, line * 1.05));
	}

	// =========================================================================
	// Wilderness, Yard & Outdoor Props
	// =========================================================================

	private static void drawBroadleafTree(
		List<Primitive> out, Xf xf, double hw, double hh, int tint, String variant, double line, boolean contrast,
		long seed) {
		double r = Math.min(hw, hh);
		if ("DEAD".equals(variant)) {
			drawDeadTree(out, xf, r, line, contrast, seed);
			return;
		}
		if ("PALM".equals(variant)) {
			drawPalmTree(out, xf, r, tint, line, contrast, seed);
			return;
		}
		boolean autumn = "AUTUMN".equals(variant);
		boolean snowy = "SNOWY".equals(variant);
		boolean willow = "WILLOW".equals(variant);

		int midGreen = autumn ? tintOr(tint, 0xc46b28, contrast) : willow ? tintOr(tint, 0x6f9458, contrast)
				: snowy ? tintOr(tint, 0x4b6446, contrast) : tintOr(tint, 0x4c743a, contrast);
		int deepShade = adjustRgb(midGreen, 0.64);
		int darkGreen = adjustRgb(midGreen, 0.80);
		int lightGreen = autumn ? 0xd9922c : adjustRgb(midGreen, 1.24);
		int crownHi = autumn ? 0xebbc48 : adjustRgb(midGreen, 1.44);

		if (!contrast) {
			out.add(new Fill(xf.shadowScallopedCrown(0, 0, r * 0.98, 11, seed, 0.78, 0.92), SHADOW, 0.23));
		}
		if (autumn && !contrast) {
			// Fallen golden/russet leaves scattered around drip line
			for (int f = 0; f < 9; f++) {
				long hf = CartoMath.hashLongs(seed, f, 419L);
				double a = rand(hf, 1) * 2.0 * Math.PI;
				double d = r * (0.98 + 0.28 * rand(hf, 2));
				out.add(new Fill(xf.circle(StrictMath.cos(a) * d, StrictMath.sin(a) * d, r * 0.06),
						(f % 2 == 0) ? 0xc86422 : 0xde9e34, 0.72));
			}
		}

		PathData outer = xf.scallopedCrown(0, 0, r * 0.97, 12, seed);
		out.add(new Fill(outer, deepShade, 0.98));

		if (!contrast) {
			for (int b = 0; b < 4; b++) {
				long bh = CartoMath.hashLongs(seed, b, 199L);
				double ba = (2.0 * Math.PI * b) / 4.0 + (rand(bh, 1) - 0.5) * 0.6;
				double bl = r * (0.48 + 0.18 * rand(bh, 2));
				out.add(new Stroke(xf.line(0, 0, StrictMath.cos(ba) * bl, StrictMath.sin(ba) * bl), 0x45311f, 0.45,
						xf.px(0.24)));
			}
		}

		int bunches = 8;
		for (int i = 0; i < bunches; i++) {
			long h = CartoMath.hashLongs(seed, i, 211L);
			double ang = i * (2.0 * Math.PI / bunches) + (rand(h, 1) - 0.5) * 0.42;
			double dist = r * (0.34 + 0.20 * rand(h, 2));
			double lr = r * (0.32 + 0.13 * rand(h, 3));
			double lx = StrictMath.cos(ang) * dist;
			double ly = StrictMath.sin(ang) * dist;
			double lightScore = (-lx + ly) / r;
			int col = autumn ? (i % 3 == 0 ? 0xa33d20 : lightScore > 0.15 ? lightGreen : midGreen)
					: (lightScore > 0.22 ? lightGreen : lightScore > -0.18 ? midGreen : darkGreen);
			PathData bunch = xf.scallopedCrown(lx, ly, lr, 6, h ^ 0x31L);
			out.add(new Fill(bunch, col, 0.90));
			if (!contrast) {
				out.add(new Stroke(xf.arc(lx, ly, lr * 0.88, -110, -15), deepShade, 0.42, line * 0.65));
			}
		}

		PathData crownMid = xf.scallopedCrown(-r * 0.14, r * 0.16, r * 0.48, 7, seed ^ 0x59L);
		out.add(new Fill(crownMid, lightGreen, 0.88));
		PathData crownTop = xf.scallopedCrown(-r * 0.24, r * 0.24, r * 0.28, 6, seed ^ 0x83L);
		out.add(new Fill(crownTop, crownHi, 0.72));

		if (willow && !contrast) {
			// Graceful drooping weeping-willow strands radiating past canopy edge
			for (int w = 0; w < 16; w++) {
				long hw2 = CartoMath.hashLongs(seed, w, 607L);
				double a = (2.0 * Math.PI * w) / 16.0 + (rand(hw2, 1) - 0.5) * 0.18;
				double c = StrictMath.cos(a);
				double s = StrictMath.sin(a);
				out.add(new Stroke(xf.line(c * r * 0.64, s * r * 0.64, c * r * 1.12, s * r * 1.12),
						(w % 2 == 0) ? lightGreen : midGreen, 0.74, line * 0.75));
			}
		}
		if (snowy && !contrast) {
			// Snow pillows resting across NW sunlit boughs
			out.add(new Fill(xf.scallopedCrown(-r * 0.22, r * 0.24, r * 0.50, 7, seed ^ 0x44L), 0xedf2f6, 0.92));
			out.add(new Fill(xf.scallopedCrown(r * 0.18, r * 0.28, r * 0.30, 6, seed ^ 0x66L), 0xe2ebf2, 0.88));
			out.add(new Fill(xf.scallopedCrown(-r * 0.38, -r * 0.12, r * 0.26, 6, seed ^ 0x88L), 0xe6eff5, 0.86));
		}

		if (!contrast) {
			out.add(new Stroke(xf.arc(-r * 0.14, r * 0.16, r * 0.46, -125, -10), deepShade, 0.52, line * 0.72));
			out.add(new Stroke(xf.arc(-r * 0.24, r * 0.24, r * 0.27, -115, -20), darkGreen, 0.46, line * 0.6));
			for (int s = 0; s < 10; s++) {
				long hs = CartoMath.hashLongs(seed, s, 431L);
				double a = rand(hs, 1) * 2.0 * Math.PI;
				double d = r * (0.18 + 0.58 * rand(hs, 2));
				double sx = StrictMath.cos(a) * d;
				double sy = StrictMath.sin(a) * d;
				int dotCol = (-sx + sy > 0) ? (snowy ? 0xf6fafc : crownHi) : deepShade;
				out.add(new Fill(xf.circle(sx, sy, r * (0.045 + 0.03 * rand(hs, 3))), dotCol, 0.50));
			}
		}
		out.add(new Stroke(outer, INK, 0.84, line * 1.05));
	}

	private static void drawPalmTree(
		List<Primitive> out, Xf xf, double r, int tint, double line, boolean contrast, long seed) {
		int frondBase = tintOr(tint, 0x4c8238, contrast);
		int frondHi = adjustRgb(frondBase, 1.28);
		int frondShade = adjustRgb(frondBase, 0.72);
		int fronds = 9;
		double rot0 = rand(seed, 31L) * 40.0;
		for (int i = 0; i < fronds; i++) {
			long h = CartoMath.hashLongs(seed, i, 521L);
			double deg = rot0 + (360.0 * i) / fronds + (rand(h, 1) - 0.5) * 18.0;
			double rad = CartoMath.degToRad(deg);
			double len = r * (0.86 + 0.20 * rand(h, 2));
			double fw = r * 0.21;
			double c = StrictMath.cos(rad);
			double s = StrictMath.sin(rad);
			double nx = -s;
			double ny = c;
			double[][] poly = {{0, 0}, {c * len * 0.30 + nx * fw * 0.9, s * len * 0.30 + ny * fw * 0.9},
					{c * len * 0.68 + nx * fw * 0.72, s * len * 0.68 + ny * fw * 0.72}, {c * len, s * len},
					{c * len * 0.68 - nx * fw * 0.72, s * len * 0.68 - ny * fw * 0.72},
					{c * len * 0.30 - nx * fw * 0.9, s * len * 0.30 - ny * fw * 0.9}};
			PathData frond = xf.polygon(poly);
			if (!contrast) {
				out.add(new Fill(frond.transformed(0.55 * xf.ppf, 0.68 * xf.ppf, 1.0, 0.0), SHADOW, 0.14));
			}
			int col = contrast ? 0xd8d6ce : ((-c + s) > 0.0 ? frondHi : (i % 2 == 0 ? frondBase : frondShade));
			out.add(new Fill(frond, col, 0.96));
			out.add(new Stroke(frond, INK, 0.78, line * 0.78));
			out.add(new Stroke(xf.line(0, 0, c * len * 0.92, s * len * 0.92), adjustRgb(frondBase, 1.42), 0.7,
					line * 0.55));
		}
		// Central coconut & crown cluster
		for (int k = 0; k < 3; k++) {
			double a = CartoMath.degToRad(k * 120.0 + 20.0);
			out.add(new Fill(xf.circle(StrictMath.cos(a) * r * 0.12, StrictMath.sin(a) * r * 0.12, r * 0.10), 0x5c3c20,
					0.98));
			out.add(new Stroke(xf.circle(StrictMath.cos(a) * r * 0.12, StrictMath.sin(a) * r * 0.12, r * 0.10), INK,
					0.8, line * 0.5));
		}
	}

	private static void drawDeadTree(List<Primitive> out, Xf xf, double r, double line, boolean contrast, long seed) {
		int bark = contrast ? 0x807c74 : 0x514338;
		int limbHi = adjustRgb(bark, 1.32);
		int limbs = 6;
		if (!contrast) {
			out.add(new Fill(xf.shadowCircle(0, 0, r * 0.32, 0.45, 0.55), SHADOW, 0.22));
		}
		for (int i = 0; i < limbs; i++) {
			long h = CartoMath.hashLongs(seed, i, 619L);
			double a = (2.0 * Math.PI * i) / limbs + (rand(h, 1) - 0.5) * 0.42;
			double len = r * (0.72 + 0.28 * rand(h, 2));
			double midX = StrictMath.cos(a + 0.16) * len * 0.52;
			double midY = StrictMath.sin(a + 0.16) * len * 0.52;
			double tipX = StrictMath.cos(a) * len;
			double tipY = StrictMath.sin(a) * len;
			out.add(new Stroke(xf.line(0, 0, midX, midY), bark, 0.96, xf.px(0.28)));
			out.add(new Stroke(xf.line(midX, midY, tipX, tipY), bark, 0.94, xf.px(0.16)));
			// Crooked fork twig
			double fa = a + (rand(h, 3) < 0.5 ? 0.55 : -0.55);
			double fl = len * 0.42;
			out.add(new Stroke(xf.line(midX, midY, midX + StrictMath.cos(fa) * fl, midY + StrictMath.sin(fa) * fl),
					bark, 0.90, xf.px(0.13)));
			if (!contrast) {
				out.add(new Stroke(xf.line(-0.04, 0.04, midX - 0.04, midY + 0.04), limbHi, 0.45, line * 0.5));
			}
		}
		PathData trunk = xf.irregularPoly(0, 0, r * 0.24, 7, seed);
		out.add(new Fill(trunk, adjustRgb(bark, 0.85), 1.0));
		out.add(new Stroke(trunk, INK, 0.92, line * 0.9));
	}

	private static void drawPineTree(
		List<Primitive> out, Xf xf, double hw, double hh, int tint, String variant, double line, boolean contrast,
		long seed) {
		double r = Math.min(hw, hh);
		if ("DEAD".equals(variant)) {
			drawDeadTree(out, xf, r, line, contrast, seed ^ 0x49L);
			return;
		}
		boolean snowy = "SNOWY".equals(variant);
		int baseGreen = snowy ? tintOr(tint, 0x35534a, contrast) : tintOr(tint, 0x335a38, contrast);
		int deepPine = adjustRgb(baseGreen, 0.72);
		int midGreen = snowy ? 0x62807a : adjustRgb(baseGreen, 1.22);
		int hiGreen = snowy ? 0xdce7ef : adjustRgb(baseGreen, 1.48);
		int crownTip = snowy ? 0xf3f8fc : adjustRgb(baseGreen, 1.66);
		double rot0 = rand(seed, 19L) * 40.0;

		if (!contrast) {
			out.add(new Fill(xf.shadowScallopedCrown(0, 0, r * 0.92, 11, seed, 0.65, 0.78), SHADOW, 0.23));
		}
		drawPineWhorl(out, xf, 0, 0, r * 0.98, 11, rot0, baseGreen, deepPine, INK, line, true, contrast, seed ^ 0x11L);
		drawPineWhorl(out, xf, -r * 0.04, r * 0.04, r * 0.74, 9, rot0 + 18.0, midGreen, baseGreen, deepPine,
				line * 0.82, false, contrast, seed ^ 0x37L);
		drawPineWhorl(out, xf, -r * 0.08, r * 0.08, r * 0.48, 7, rot0 + 36.0, hiGreen, snowy ? 0xb4cad8 : midGreen,
				deepPine, line * 0.7, false, contrast, seed ^ 0x73L);
		out.add(new Fill(xf.scallopedCrown(-r * 0.09, r * 0.09, r * 0.22, 6, seed ^ 0x99L), crownTip, 0.94));
		out.add(new Fill(xf.circle(-r * 0.09, r * 0.09, r * 0.075), deepPine, 0.85));
	}

	private static void drawPineWhorl(
		List<Primitive> out, Xf xf, double ox, double oy, double radius, int boughs, double startDeg, int litColor,
		int shadeColor, int inkColor, double line, boolean outerWhorl, boolean contrast, long seed) {
		for (int i = 0; i < boughs; i++) {
			long h = CartoMath.hashLongs(seed, i, 281L);
			double deg = startDeg + (360.0 * i) / boughs + (rand(h, 1) - 0.5) * (150.0 / boughs);
			double rad = CartoMath.degToRad(deg);
			double len = radius * (0.84 + 0.24 * rand(h, 2));
			double halfFan = radius * (0.20 + 0.07 * rand(h, 3));
			double c = StrictMath.cos(rad);
			double s = StrictMath.sin(rad);
			double nx = -s;
			double ny = c;

			double[][] frond = {{ox + nx * halfFan * 0.35, oy + ny * halfFan * 0.35},
					{ox + c * len * 0.45 + nx * halfFan * 0.95, oy + s * len * 0.45 + ny * halfFan * 0.95},
					{ox + c * len * 0.62 + nx * halfFan * 0.58, oy + s * len * 0.62 + ny * halfFan * 0.58},
					{ox + c * len * 0.82 + nx * halfFan * 0.72, oy + s * len * 0.82 + ny * halfFan * 0.72},
					{ox + c * len, oy + s * len},
					{ox + c * len * 0.82 - nx * halfFan * 0.72, oy + s * len * 0.82 - ny * halfFan * 0.72},
					{ox + c * len * 0.62 - nx * halfFan * 0.58, oy + s * len * 0.62 - ny * halfFan * 0.58},
					{ox + c * len * 0.45 - nx * halfFan * 0.95, oy + s * len * 0.45 - ny * halfFan * 0.95},
					{ox - nx * halfFan * 0.35, oy - ny * halfFan * 0.35}};
			boolean nwLit = (-c + s) > -0.15;
			int col = contrast ? litColor : (nwLit ? litColor : shadeColor);
			PathData p = xf.polygon(frond);
			out.add(new Fill(p, col, 0.96));
			out.add(new Stroke(p, inkColor, outerWhorl ? 0.78 : 0.48, line * (outerWhorl ? 0.88 : 0.65)));
			if (!contrast) {
				out.add(new Stroke(
						xf.line(ox + c * len * 0.14, oy + s * len * 0.14, ox + c * len * 0.82, oy + s * len * 0.82),
						shadeColor, 0.50, line * 0.55));
			}
		}
	}

	private static void drawBush(
		List<Primitive> out, Xf xf, double hw, double hh, int tint, double line, boolean contrast, long seed) {
		double r = Math.min(hw, hh);
		int green = tintOr(tint, 0x517a3b, contrast);
		int deep = adjustRgb(green, 0.72);
		int light = adjustRgb(green, 1.24);
		if (!contrast) {
			out.add(new Fill(xf.shadowScallopedCrown(0, 0, r * 0.94, 8, seed, 0.28, 0.34), SHADOW, 0.22));
		}
		PathData outer = xf.scallopedCrown(0, 0, r * 0.94, 9, seed);
		out.add(new Fill(outer, deep, 0.96));
		out.add(new Fill(xf.scallopedCrown(r * 0.18, -r * 0.14, r * 0.52, 6, seed ^ 0x13L), green, 0.90));
		out.add(new Fill(xf.scallopedCrown(-r * 0.20, r * 0.18, r * 0.54, 6, seed ^ 0x29L), light, 0.90));
		if (!contrast) {
			out.add(new Stroke(xf.arc(-r * 0.16, r * 0.14, r * 0.44, -120, -15), deep, 0.50, line * 0.65));
			out.add(new Fill(xf.circle(-r * 0.26, r * 0.26, r * 0.08), 0xeadc9e, 0.72));
			out.add(new Fill(xf.circle(r * 0.14, r * 0.10, r * 0.07), 0xd8a6a4, 0.68));
		}
		out.add(new Stroke(outer, INK, 0.80, line * 0.88));
	}

	private static void drawBoulder(
		List<Primitive> out, Xf xf, double hw, double hh, String finish, double line, boolean contrast, long seed) {
		double r = Math.min(hw, hh);
		int rock = stoneColor(finish, -1, 0x8d897f, contrast);
		boolean mossy = finish == null || finish.isEmpty() || "STONE".equals(finish) || "DAMP_STONE".equals(finish);
		if (!contrast) {
			if (mossy) {
				out.add(new Fill(xf.scallopedCrown(0.08, -0.08, r * 1.12, 8, seed ^ 0x71L), 0x4b5c3c, 0.20));
			}
			out.add(new Fill(xf.shadowIrregularPoly(0, 0, r, 8, seed, 0.36, 0.42), SHADOW, 0.28));
		}
		PathData outer = xf.irregularPoly(0, 0, r, 8, seed);
		out.add(new Fill(outer, adjustRgb(rock, 0.78), 1.0));
		PathData midFacet = xf.irregularPoly(-r * 0.08, r * 0.08, r * 0.76, 7, seed ^ 0x29L);
		out.add(new Fill(midFacet, rock, 0.94));
		PathData topFacet = xf.irregularPoly(-r * 0.20, r * 0.20, r * 0.48, 6, seed ^ 0x55aaL);
		out.add(new Fill(topFacet, adjustRgb(rock, 1.24), 0.90));
		out.add(new Stroke(xf.line(-r * 0.52, r * 0.16, r * 0.14, -r * 0.14), adjustRgb(rock, 0.52), 0.72,
				line * 0.75));
		out.add(new Stroke(xf.line(r * 0.14, -r * 0.14, r * 0.46, r * 0.26), adjustRgb(rock, 0.54), 0.62, line * 0.6));
		out.add(new Stroke(xf.line(r * 0.14, -r * 0.14, r * 0.08, -r * 0.56), adjustRgb(rock, 0.54), 0.55,
				line * 0.55));
		out.add(new Stroke(outer, INK, 0.92, line * 1.1));
	}

	private static void drawStump(List<Primitive> out, Xf xf, double r, double line, boolean contrast, long seed) {
		if (!contrast) {
			out.add(new Fill(xf.shadowCircle(0, 0, r, 0.20, 0.24), SHADOW, 0.24));
		}
		PathData bark = xf.irregularPoly(0, 0, r, 8, seed);
		out.add(new Fill(bark, 0x5b412a, 1.0));
		out.add(new Fill(xf.circle(0, 0, r * 0.74), 0xc7a372, 1.0));
		out.add(new Stroke(xf.circle(0, 0, r * 0.52), 0x8e6940, 0.6, line * 0.5));
		out.add(new Stroke(xf.circle(0, 0, r * 0.28), 0x8e6940, 0.6, line * 0.5));
		out.add(new Stroke(xf.line(0, 0, r * 0.68, r * 0.22), 0x5d4128, 0.75, line * 0.55));
		out.add(new Stroke(bark, INK, 0.9, line * 0.95));
	}

	private static void drawCampfire(
		List<Primitive> out, Xf xf, double r, boolean lit, double line, boolean contrast, long seed) {
		if (!contrast) {
			out.add(new Fill(xf.circle(0, 0, r * 1.12), 0x3b3128, 0.35));
		}
		int stones = 9;
		for (int i = 0; i < stones; i++) {
			long h = CartoMath.hashLongs(seed, i, 311L);
			double ang = i * (2.0 * Math.PI / stones) + (rand(h, 1) - 0.5) * 0.2;
			double sx = StrictMath.cos(ang) * r * 0.84;
			double sy = StrictMath.sin(ang) * r * 0.84;
			double sr = r * (0.19 + 0.08 * rand(h, 2));
			int col = adjustRgb(STONE_MID, 0.82 + 0.28 * rand(h, 3));
			out.add(new Fill(xf.circle(sx, sy, sr), col, 1.0));
			out.add(new Stroke(xf.circle(sx, sy, sr), INK, 0.85, line * 0.7));
		}
		out.add(new Stroke(xf.line(-r * 0.58, -r * 0.36, r * 0.58, r * 0.36), 0x4d311c, 0.96, xf.px(0.32)));
		out.add(new Stroke(xf.line(-r * 0.48, r * 0.44, r * 0.52, -r * 0.42), 0x3f2614, 0.96, xf.px(0.30)));
		out.add(new Stroke(xf.line(0, -r * 0.58, 0.06, r * 0.56), 0x563820, 0.92, xf.px(0.24)));

		if (lit) {
			out.add(new Fill(xf.circle(0, 0, r * 0.58), 0xc43a12, 0.85));
			out.add(new Fill(xf.star(0, 0, r * 0.54, r * 0.28, 6, 15.0), 0xf07d1d, 0.92));
			out.add(new Fill(xf.circle(-r * 0.05, r * 0.05, r * 0.30), 0xffcb47, 0.96));
			out.add(new Fill(xf.circle(0, 0, r * 0.16), 0xfff8d4, 0.98));
		}
	}

	private static void drawTent(
		List<Primitive> out, Xf xf, double hw, double hh, int clothTint, String variant, double line,
		boolean contrast) {
		if ("PAVILION".equals(variant)) {
			double r = Math.min(hw, hh);
			int accent = tintOr(clothTint, 0x8e2e30, contrast);
			int ivory = contrast ? 0xe8e5dc : 0xeee4cc;
			if (!contrast) {
				out.add(new Fill(xf.shadowCircle(0, 0, r * 1.02, 0.44, 0.50), SHADOW, 0.26));
			}
			for (int i = 0; i < 8; i++) {
				double a0 = CartoMath.degToRad(i * 45.0);
				double a1 = CartoMath.degToRad((i + 1) * 45.0);
				PathData wedge = xf.polygon(new double[][] {{0, 0}, {StrictMath.cos(a0) * r, StrictMath.sin(a0) * r},
						{StrictMath.cos(a1) * r, StrictMath.sin(a1) * r}});
				int col = (i % 2 == 0) ? accent : ivory;
				if (!contrast && (i >= 4 && i <= 6)) {
					col = adjustRgb(col, 0.84);
				}
				out.add(new Fill(wedge, col, 1.0));
				out.add(new Stroke(wedge, adjustRgb(col, 0.72), 0.6, line * 0.6));
			}
			out.add(new Stroke(xf.regularPolygon(0, 0, r, 8, 0), INK, 0.92, line * 1.1));
			out.add(new Fill(xf.circle(0, 0, r * 0.13), BRASS, 0.98));
			out.add(new Stroke(xf.circle(0, 0, r * 0.13), INK, 0.85, line * 0.7));
			return;
		}

		int canvas = tintOr(clothTint, 0xcab993, contrast);
		int sunlit = adjustRgb(canvas, 1.16);
		int shaded = adjustRgb(canvas, 0.82);

		if ("LEAN_TO".equals(variant)) {
			if (!contrast) {
				out.add(new Fill(xf.shadowRect(-hw, -hh, hw * 2, hh * 2, 0.26, 0.30), SHADOW, 0.24));
			}
			// Open front bedroll peeking at south lip
			out.add(new Fill(xf.roundedRect(-hw * 0.62, -hh - 0.15, hw * 1.24, hh * 0.65, 0.16), 0x6f4b36, 0.92));
			out.add(new Fill(xf.rect(-hw, -hh * 0.55, hw * 2, hh * 1.55), canvas, 1.0));
			out.add(new Fill(xf.rect(-hw, hh * 0.22, hw * 2, hh * 0.78), sunlit, 0.7));
			// Front forked poles
			out.add(new Stroke(xf.line(-hw, -hh * 0.55, hw, -hh * 0.55), 0x5c422a, 0.95, line * 1.3));
			out.add(new Fill(xf.circle(-hw, -hh * 0.55, 0.16), 0x4b3520, 0.96));
			out.add(new Fill(xf.circle(hw, -hh * 0.55, 0.16), 0x4b3520, 0.96));
			out.add(new Stroke(xf.rect(-hw, -hh * 0.55, hw * 2, hh * 1.55), INK, 0.90, line * 1.0));
			return;
		}

		if (!contrast) {
			out.add(new Fill(xf.shadowRect(-hw, -hh, hw * 2, hh * 2, 0.38, 0.44), SHADOW, 0.26));
		}
		double gx = hw + 0.65;
		double gy = hh + 0.55;
		for (double sx : new double[] {-1, 1}) {
			for (double sy : new double[] {-1, 1}) {
				out.add(new Stroke(xf.line(sx * hw, sy * hh, sx * gx, sy * gy), 0x76664e, 0.7, line * 0.55));
				out.add(new Fill(xf.circle(sx * gx, sy * gy, 0.11), 0x4b3826, 0.9));
			}
		}
		out.add(new Fill(xf.rect(-hw, 0, hw * 2, hh), sunlit, 1.0));
		out.add(new Fill(xf.rect(-hw, -hh, hw * 2, hh), shaded, 1.0));
		out.add(new Stroke(xf.line(-hw * 0.45, -hh, -hw * 0.45, hh), adjustRgb(canvas, 0.68), 0.35, line * 0.55));
		out.add(new Stroke(xf.line(hw * 0.45, -hh, hw * 0.45, hh), adjustRgb(canvas, 0.68), 0.35, line * 0.55));
		out.add(new Stroke(xf.line(-hw - 0.15, 0, hw + 0.15, 0), 0x5c422a, 0.95, line * 1.45));
		out.add(new Fill(xf.circle(-hw - 0.15, 0, 0.16), 0x4d3620, 0.95));
		out.add(new Fill(xf.circle(hw + 0.15, 0, 0.16), 0x4d3620, 0.95));
		out.add(new Stroke(xf.rect(-hw, -hh, hw * 2, hh * 2), INK, 0.92, line * 1.1));
	}

	private static void drawWagon(
		List<Primitive> out, Xf xf, double hw, double hh, int tint, String finish, String variant, double line,
		boolean contrast, long seed) {
		boolean covered = "COVERED".equals(variant);
		boolean broken = "BROKEN".equals(variant);
		int wood = woodColor(finish, tint, 0x8f6239, contrast);
		int rail = adjustRgb(wood, 0.72);
		double bedHw = hw * 0.78;
		double bedHh = hh * 0.76;

		if (!contrast) {
			out.add(new Fill(xf.shadowRoundedRect(-bedHw, -bedHh, bedHw * 2, bedHh * 2, 0.18, 0.34, 0.42), SHADOW,
					0.26));
		}
		out.add(new Stroke(xf.line(bedHw - 0.2, bedHh * 0.52, hw * 1.24, bedHh * 0.36), WOOD_DARK, 0.95, xf.px(0.22)));
		out.add(new Stroke(xf.line(bedHw - 0.2, -bedHh * 0.52, hw * 1.24, -bedHh * 0.36), WOOD_DARK, 0.95,
				xf.px(0.22)));
		out.add(new Stroke(xf.line(bedHw + 0.65, -bedHh * 0.55, bedHw + 0.65, bedHh * 0.55), WOOD_DARK, 0.92,
				xf.px(0.18)));

		double wx1 = -bedHw * 0.58;
		double wx2 = bedHw * 0.58;
		double wheelL = Math.min(1.65, bedHw * 0.44);
		double wheelW = Math.min(0.42, bedHh * 0.22);
		for (double wx : new double[] {wx1, wx2}) {
			for (double sy : new double[] {-1, 1}) {
				if (broken && wx == wx1 && sy == -1) {
					// Detached wheel lying flat on the ground beside rear axle
					double ox = wx - 0.55;
					double oy = -(bedHh + wheelL * 0.72);
					out.add(new Stroke(xf.circle(ox, oy, wheelL * 0.46), 0x3b2c20, 0.95, xf.px(0.18)));
					out.add(new Stroke(xf.line(ox - wheelL * 0.44, oy, ox + wheelL * 0.44, oy), 0x5c3e24, 0.85,
							line * 0.7));
					out.add(new Stroke(xf.line(ox, oy - wheelL * 0.44, ox, oy + wheelL * 0.44), 0x5c3e24, 0.85,
							line * 0.7));
					continue;
				}
				double wy = sy * (bedHh + wheelW * 0.42);
				out.add(new Fill(xf.roundedRect(wx - wheelL * 0.5, wy - wheelW * 0.5, wheelL, wheelW, 0.10), 0x3b2c20,
						1.0));
				out.add(new Stroke(xf.roundedRect(wx - wheelL * 0.5, wy - wheelW * 0.5, wheelL, wheelW, 0.10), INK, 0.9,
						line * 0.85));
			}
		}

		out.add(new Fill(xf.roundedRect(-bedHw, -bedHh, bedHw * 2, bedHh * 2, 0.16), rail, 1.0));
		double b = 0.26;
		out.add(new Fill(xf.rect(-bedHw + b, -bedHh + b, (bedHw - b) * 2, (bedHh - b) * 2), wood, 1.0));
		for (int i = 1; i < 4; i++) {
			double ly = -bedHh + b + ((bedHh - b) * 2 * i) / 4;
			out.add(new Stroke(xf.line(-bedHw + b, ly, bedHw - b, ly), adjustRgb(wood, 0.72), 0.55, line * 0.6));
		}
		out.add(new Fill(xf.rect(bedHw - 1.15, -bedHh + b, 0.78, (bedHh - b) * 2), adjustRgb(wood, 0.82), 1.0));
		out.add(new Stroke(xf.rect(bedHw - 1.15, -bedHh + b, 0.78, (bedHh - b) * 2), INK, 0.75, line * 0.7));

		if (covered) {
			// Arched ribbed canvas prairie/merchant canopy over rear 75%
			double canopyW = bedHw * 1.62;
			out.add(new Fill(xf.roundedRect(-bedHw - 0.06, -bedHh - 0.08, canopyW, (bedHh + 0.08) * 2, 0.34), 0xdad0b8,
					0.98));
			// Sunlit NW half + shaded SE half along arched crown
			out.add(new Fill(xf.roundedRect(-bedHw - 0.04, 0, canopyW - 0.04, bedHh + 0.04, 0.28), 0xede5d2, 0.72));
			out.add(new Fill(xf.roundedRect(-bedHw - 0.04, -bedHh - 0.04, canopyW - 0.04, bedHh * 0.82, 0.28), 0xafa388,
					0.45));
			// Curved timber hoop ribs under canvas
			for (int rIdx = 1; rIdx <= 3; rIdx++) {
				double rx = -bedHw + (canopyW * rIdx) / 4.0;
				out.add(new Stroke(xf.line(rx, -bedHh - 0.04, rx, bedHh + 0.04), 0x8d8068, 0.62, line * 0.85));
			}
			out.add(new Stroke(xf.roundedRect(-bedHw - 0.06, -bedHh - 0.08, canopyW, (bedHh + 0.08) * 2, 0.34), INK,
					0.92, line * 1.05));
		} else if (!contrast) {
			out.add(new Fill(xf.roundedRect(-bedHw + 0.55, -bedHh + 0.48, bedHw * 0.82, bedHh * 1.05, 0.22), 0xc7ba99,
					0.96));
			out.add(new Stroke(xf.roundedRect(-bedHw + 0.55, -bedHh + 0.48, bedHw * 0.82, bedHh * 1.05, 0.22), 0x7c7056,
					0.8, line * 0.75));
			out.add(new Stroke(xf.line(-bedHw + 0.55, 0, -bedHw + 0.55 + bedHw * 0.82, 0), 0x6b583e, 0.7, line * 0.6));
		}
		if (broken) {
			out.add(new Stroke(xf.line(-bedHw * 0.85, -bedHh, -bedHw * 0.10, bedHh * 0.5), 0x1c140e, 0.94, line * 1.4));
			drawCrate(out, xf.child(-bedHw - 0.95, -bedHh * 0.65, 24.0), 0.75, 0.65, -1, finish, line * 0.8, contrast);
		}
		out.add(new Stroke(xf.roundedRect(-bedHw, -bedHh, bedHw * 2, bedHh * 2, 0.16), INK, 0.94, line * 1.1));
	}

	private static void drawWell(List<Primitive> out, Xf xf, double r, String finish, double line, boolean contrast) {
		int stone = stoneColor(finish, -1, 0x9c978b, contrast);
		if (!contrast) {
			out.add(new Fill(xf.shadowCircle(0, 0, r, 0.32, 0.38), SHADOW, 0.26));
		}
		// Circular stone masonry parapet
		out.add(new Fill(xf.circle(0, 0, r), stone, 1.0));
		for (int i = 0; i < 10; i++) {
			double rad = CartoMath.degToRad(i * 36.0);
			double c = StrictMath.cos(rad);
			double s = StrictMath.sin(rad);
			out.add(new Stroke(xf.line(c * r * 0.68, s * r * 0.68, c * r, s * r), adjustRgb(stone, 0.65), 0.75,
					line * 0.7));
		}
		// Deep shadowed water shaft inside
		out.add(new Fill(xf.circle(0, 0, r * 0.68), contrast ? 0xe4e4e0 : 0x264858, 1.0));
		out.add(new Fill(xf.circle(-r * 0.08, r * 0.08, r * 0.50), contrast ? 0xededeb : 0x38667a, 0.82));
		out.add(new Stroke(xf.arc(-r * 0.05, r * 0.05, r * 0.34, 110, 185), 0xbfe4f2, 0.65, line * 0.6));
		out.add(new Stroke(xf.circle(0, 0, r * 0.68), INK, 0.88, line * 0.9));
		out.add(new Stroke(xf.circle(0, 0, r), INK, 0.95, line * 1.15));
		// Timber windlass crossbeam, rope coil & oak bucket resting on parapet rim
		out.add(new Stroke(xf.line(-r * 1.02, 0, r * 1.02, 0), WOOD_DARK, 0.96, xf.px(0.28)));
		out.add(new Fill(xf.roundedRect(-r * 0.36, -0.18, r * 0.72, 0.36, 0.08), 0xc2ab7d, 0.96));
		out.add(new Stroke(xf.roundedRect(-r * 0.36, -0.18, r * 0.72, 0.36, 0.08), INK, 0.78, line * 0.6));
		out.add(new Fill(xf.circle(-r * 0.96, 0, 0.22), WOOD_DARK, 1.0));
		out.add(new Fill(xf.circle(r * 0.96, 0, 0.22), WOOD_DARK, 1.0));
		out.add(new Fill(xf.circle(r * 0.44, -r * 0.68, r * 0.22), 0x865a34, 0.98));
		out.add(new Fill(xf.circle(r * 0.44, -r * 0.68, r * 0.14), 0x4b7e94, 0.92));
		out.add(new Stroke(xf.circle(r * 0.44, -r * 0.68, r * 0.22), INK, 0.88, line * 0.65));
	}

	private static void drawTrough(
		List<Primitive> out, Xf xf, double hw, double hh, String finish, double line, boolean contrast) {
		int wall = (!finish.isEmpty() && !isWoodFinish(finish)) ? stoneColor(finish, -1, STONE_MID, contrast)
				: woodColor(finish, -1, 0x7c5634, contrast);
		if (!contrast) {
			out.add(new Fill(xf.shadowRoundedRect(-hw, -hh, hw * 2, hh * 2, 0.14, 0.22, 0.26), SHADOW, 0.24));
		}
		out.add(new Fill(xf.roundedRect(-hw, -hh, hw * 2, hh * 2, 0.14), wall, 1.0));
		double b = Math.min(0.26, hh * 0.26);
		out.add(new Fill(xf.roundedRect(-hw + b, -hh + b, (hw - b) * 2, (hh - b) * 2, 0.08),
				contrast ? 0xededeb : 0x4b7e94, 0.96));
		if (!contrast) {
			out.add(new Stroke(xf.line(-hw * 0.55, hh * 0.22, hw * 0.45, hh * 0.22), 0xc4e8f4, 0.65, line * 0.65));
			out.add(new Stroke(xf.line(-hw * 0.25, -hh * 0.18, hw * 0.58, -hh * 0.18), 0xa8d8e8, 0.50, line * 0.5));
		}
		out.add(new Stroke(xf.roundedRect(-hw + b, -hh + b, (hw - b) * 2, (hh - b) * 2, 0.08), INK, 0.72, line * 0.65));
		out.add(new Stroke(xf.roundedRect(-hw, -hh, hw * 2, hh * 2, 0.14), INK, 0.92, line * 1.05));
	}

	private static void drawHayBale(
		List<Primitive> out, Xf xf, double hw, double hh, double line, boolean contrast, long seed) {
		int straw = contrast ? 0xded9c8 : 0xcfa44e;
		int darkStraw = adjustRgb(straw, 0.76);
		int lightStraw = adjustRgb(straw, 1.18);
		if (!contrast) {
			out.add(new Fill(xf.shadowRoundedRect(-hw, -hh, hw * 2, hh * 2, 0.24, 0.22, 0.26), SHADOW, 0.22));
		}
		out.add(new Fill(xf.roundedRect(-hw, -hh, hw * 2, hh * 2, 0.24), straw, 1.0));
		if (!contrast) {
			// Criss-cross golden straw texture & stray wisps
			for (int i = 0; i < 14; i++) {
				long h = CartoMath.hashLongs(seed, i, 643L);
				double sx = (rand(h, 1) - 0.5) * hw * 1.7;
				double sy = (rand(h, 2) - 0.5) * hh * 1.7;
				double a = rand(h, 3) * Math.PI;
				double len = 0.26 + 0.28 * rand(h, 4);
				out.add(new Stroke(
						xf.line(sx - StrictMath.cos(a) * len, sy - StrictMath.sin(a) * len,
								sx + StrictMath.cos(a) * len, sy + StrictMath.sin(a) * len),
						(i % 2 == 0) ? darkStraw : lightStraw, 0.72, line * 0.55));
			}
		}
		// Twin twine cinch cords
		out.add(new Stroke(xf.line(-hw * 0.42, -hh, -hw * 0.42, hh), 0x6f522a, 0.85, line * 0.9));
		out.add(new Stroke(xf.line(hw * 0.42, -hh, hw * 0.42, hh), 0x6f522a, 0.85, line * 0.9));
		out.add(new Stroke(xf.roundedRect(-hw, -hh, hw * 2, hh * 2, 0.24), INK, 0.86, line * 0.95));
	}

	private static void drawStableStall(
		List<Primitive> out, Xf xf, double hw, double hh, String finish, double line, boolean contrast, long seed) {
		int wood = woodColor(finish, -1, 0x7b5431, contrast);
		// Scattered golden straw bedding inside stall
		if (!contrast) {
			out.add(new Fill(xf.rect(-hw + 0.25, -hh + 0.25, hw * 2 - 0.50, hh * 2 - 0.50), 0xc8a454, 0.34));
			for (int i = 0; i < 14; i++) {
				long h = CartoMath.hashLongs(seed, i, 677L);
				double sx = (rand(h, 1) - 0.5) * (hw * 1.6);
				double sy = (rand(h, 2) - 0.5) * (hh * 1.6);
				double a = rand(h, 3) * Math.PI;
				out.add(new Stroke(
						xf.line(sx - StrictMath.cos(a) * 0.35, sy - StrictMath.sin(a) * 0.35,
								sx + StrictMath.cos(a) * 0.35, sy + StrictMath.sin(a) * 0.35),
						0xb88f3c, 0.62, line * 0.55));
			}
		}
		// Corner wooden hay-manger at back-right (+X, +Y)
		double mw = Math.min(2.2, hw * 0.55);
		double mh = Math.min(1.5, hh * 0.45);
		out.add(new Fill(xf.rect(hw - mw - 0.22, hh - mh - 0.22, mw, mh), adjustRgb(wood, 0.85), 0.98));
		out.add(new Fill(xf.rect(hw - mw - 0.08, hh - mh - 0.08, mw - 0.28, mh - 0.28), 0xcfa44e, 0.95));
		out.add(new Stroke(xf.rect(hw - mw - 0.22, hh - mh - 0.22, mw, mh), INK, 0.88, line * 0.8));

		// Three timber stall partition walls (west, north, east) + corner posts
		double wallT = xf.px(0.38);
		out.add(new Stroke(xf.line(-hw, -hh, -hw, hh), wood, 1.0, wallT));
		out.add(new Stroke(xf.line(-hw, hh, hw, hh), wood, 1.0, wallT));
		out.add(new Stroke(xf.line(hw, hh, hw, -hh), wood, 1.0, wallT));
		// Half-open front latch gate along south (-Y)
		out.add(new Stroke(xf.line(-hw, -hh, -hw * 0.15, -hh + 0.55), adjustRgb(wood, 1.12), 0.95, xf.px(0.24)));
		out.add(new Stroke(xf.line(hw * 0.22, -hh, hw, -hh), adjustRgb(wood, 1.12), 0.95, xf.px(0.24)));
		for (double px : new double[] {-hw, hw}) {
			for (double py : new double[] {-hh, hh}) {
				out.add(new Fill(xf.rect(px - 0.24, py - 0.24, 0.48, 0.48), adjustRgb(wood, 0.72), 1.0));
				out.add(new Stroke(xf.rect(px - 0.24, py - 0.24, 0.48, 0.48), INK, 0.92, line * 0.85));
			}
		}
	}

	private static void drawWoodpile(
		List<Primitive> out, Xf xf, double hw, double hh, String finish, double line, boolean contrast, long seed) {
		int bark = woodColor(finish, -1, 0x694527, contrast);
		if (!contrast) {
			out.add(new Fill(xf.shadowRoundedRect(-hw, -hh, hw * 2, hh * 2, 0.14, 0.20, 0.24), SHADOW, 0.24));
		}
		int rows = Math.max(3, (int) Math.round(hh * 2 / 0.52));
		int cols = Math.max(3, (int) Math.round(hw * 2 / 0.85));
		double logW = (hw * 2 - 0.24) / cols;
		double logH = (hh * 2 - 0.20) / rows;
		for (int r = 0; r < rows; r++) {
			for (int c = 0; c < cols; c++) {
				long h = CartoMath.hashLongs(seed, r * 31L + c, 709L);
				double lx = -hw + 0.12 + c * logW + (rand(h, 1) - 0.5) * 0.08;
				double ly = -hh + 0.10 + r * logH;
				int col = contrast ? 0xd4cfc4 : adjustRgb(bark, 0.80 + 0.38 * rand(h, 2));
				out.add(new Fill(xf.roundedRect(lx, ly, logW - 0.05, logH - 0.04, 0.10), col, 1.0));
				out.add(new Fill(xf.circle(lx + 0.08, ly + logH * 0.48, Math.min(0.11, logH * 0.34)), 0xd0af7e, 0.85));
				out.add(new Stroke(xf.roundedRect(lx, ly, logW - 0.05, logH - 0.04, 0.10), INK, 0.82, line * 0.65));
			}
		}
		// Retaining end stakes
		out.add(new Fill(xf.circle(-hw - 0.08, 0, 0.15), WOOD_DARK, 0.96));
		out.add(new Fill(xf.circle(hw + 0.08, 0, 0.15), WOOD_DARK, 0.96));
	}

	private static void drawRowboat(
		List<Primitive> out, Xf xf, double hw, double hh, int tint, String finish, double line, boolean contrast) {
		int wood = woodColor(finish, tint, 0x8d633b, contrast);
		int inner = adjustRgb(wood, 0.72);
		double[][] hullPts = {{hw, 0}, {hw * 0.62, hh * 0.76}, {0, hh}, {-hw * 0.76, hh * 0.78}, {-hw, hh * 0.42},
				{-hw, -hh * 0.42}, {-hw * 0.76, -hh * 0.78}, {0, -hh}, {hw * 0.62, -hh * 0.76}};
		PathData hull = xf.smoothClosed(hullPts);
		if (!contrast) {
			out.add(new Fill(hull.transformed(0.28 * xf.ppf, 0.34 * xf.ppf, 1.0, 0.0), SHADOW, 0.24));
		}
		out.add(new Fill(hull, adjustRgb(wood, 0.84), 1.0));
		double[][] bilgePts = {{hw * 0.82, 0}, {hw * 0.50, hh * 0.56}, {0, hh * 0.76}, {-hw * 0.68, hh * 0.58},
				{-hw * 0.84, hh * 0.28}, {-hw * 0.84, -hh * 0.28}, {-hw * 0.68, -hh * 0.58}, {0, -hh * 0.76},
				{hw * 0.50, -hh * 0.56}};
		out.add(new Fill(xf.smoothClosed(bilgePts), inner, 1.0));
		// Three transverse rowing benches (thwarts)
		for (double tx : new double[] {-hw * 0.52, 0.0, hw * 0.48}) {
			double th = hh * (tx == 0.0 ? 0.76 : 0.60);
			out.add(new Fill(xf.rect(tx - 0.30, -th, 0.60, th * 2), adjustRgb(wood, 1.12), 1.0));
			out.add(new Stroke(xf.rect(tx - 0.30, -th, 0.60, th * 2), INK, 0.78, line * 0.65));
		}
		// Pair of wooden oars stowed diagonally inside hull
		out.add(new Stroke(xf.line(-hw * 0.68, hh * 0.32, hw * 0.44, hh * 0.14), 0xc29864, 0.94, xf.px(0.14)));
		out.add(new Stroke(xf.line(-hw * 0.68, -hh * 0.32, hw * 0.44, -hh * 0.14), 0xc29864, 0.94, xf.px(0.14)));
		out.add(new Stroke(hull, INK, 0.94, line * 1.1));
	}

	// =========================================================================
	// Ground Details (Flat)
	// =========================================================================

	private static void drawPuddle(List<Primitive> out, Xf xf, double hw, double hh, boolean contrast, long seed) {
		double r = Math.min(hw, hh);
		PathData outer = xf.scallopedCrown(0, 0, r * 0.92, 6, seed);
		out.add(new Fill(outer, contrast ? 0xc0c8cc : 0x4a7b91, 0.42));
		PathData inner = xf.scallopedCrown(r * 0.06, -r * 0.04, r * 0.62, 5, seed ^ 0x33L);
		out.add(new Fill(inner, contrast ? 0xa8b4bc : 0x3b677c, 0.48));
		if (!contrast) {
			out.add(new Stroke(xf.arc(-r * 0.14, r * 0.16, r * 0.36, 110, 175), 0xd2edf6, 0.65, xf.px(0.11)));
		}
		out.add(new Stroke(outer, 0x2c4e60, 0.40, xf.px(0.06)));
	}

	private static void drawCracks(
		List<Primitive> out, Xf xf, double hw, double hh, double line, boolean contrast, long seed) {
		int branches = 3;
		for (int b = 0; b < branches; b++) {
			long h = CartoMath.hashLongs(seed, b, 501L);
			double ang = b * (2.0 * Math.PI / branches) + (rand(h, 1) - 0.5) * 0.7;
			double len = Math.min(hw, hh) * (0.65 + 0.32 * rand(h, 2));
			int segs = 4;
			PathData.Builder pb = PathData.builder();
			double[] p0 = xf.pt(0, 0);
			pb.moveTo(p0[0], p0[1]);
			for (int s = 1; s <= segs; s++) {
				long hs = CartoMath.hashLongs(h, s, 9L);
				double t = (double) s / segs;
				double jitter = (rand(hs, 1) - 0.5) * 0.42;
				double nx = StrictMath.cos(ang) * len * t - StrictMath.sin(ang) * jitter;
				double ny = StrictMath.sin(ang) * len * t + StrictMath.cos(ang) * jitter;
				double[] ps = xf.pt(nx, ny);
				pb.lineTo(ps[0], ps[1]);
				if (s == 2) {
					double forkAng = ang + (rand(hs, 2) < 0.5 ? 0.65 : -0.65);
					double fl = len * 0.38;
					out.add(new Stroke(
							xf.line(nx, ny, nx + StrictMath.cos(forkAng) * fl, ny + StrictMath.sin(forkAng) * fl), INK,
							0.65, line * 0.55));
				}
			}
			out.add(new Stroke(pb.build(), INK, 0.78, line * (b == 0 ? 0.95 : 0.72)));
		}
	}

	private static void drawScorch(List<Primitive> out, Xf xf, double hw, double hh, boolean contrast, long seed) {
		double r = Math.min(hw, hh);
		int soot = contrast ? 0x555555 : 0x1e1814;
		int ash = contrast ? 0x777777 : 0x3b332c;
		double[] scales = {0.98, 0.80, 0.64, 0.48, 0.32, 0.19};
		double[] alphas = {0.08, 0.10, 0.13, 0.16, 0.20, 0.26};
		for (int i = 0; i < scales.length; i++) {
			long h = CartoMath.hashLongs(seed, i, 719L);
			double ox = (rand(h, 1) - 0.5) * r * 0.22 * scales[i];
			double oy = (rand(h, 2) - 0.5) * r * 0.22 * scales[i];
			out.add(new Fill(xf.scallopedCrown(ox, oy, r * scales[i], 8 + (i % 3), h), soot, alphas[i]));
		}
		for (int i = 0; i < 3; i++) {
			long h = CartoMath.hashLongs(seed, i, 733L);
			double deg = i * 120.0 + rand(h, 1) * 55.0;
			double rad = CartoMath.degToRad(deg);
			double dist = r * (0.34 + 0.18 * rand(h, 2));
			Xf plumeXf = xf.child(StrictMath.cos(rad) * dist, StrictMath.sin(rad) * dist, -deg);
			out.add(new Fill(plumeXf.ellipse(0, 0, r * 0.44, r * 0.20), soot, 0.12));
		}
		for (int i = 0; i < 14; i++) {
			long h = CartoMath.hashLongs(seed, i, 757L);
			double ang = rand(h, 1) * 2.0 * Math.PI;
			double dist = r * (0.28 + 0.66 * rand(h, 2));
			double fr = r * (0.03 + 0.045 * rand(h, 3));
			out.add(new Fill(xf.irregularPoly(StrictMath.cos(ang) * dist, StrictMath.sin(ang) * dist, fr, 5, h),
					(i % 3 == 0) ? ash : soot, 0.36 + 0.24 * rand(h, 4)));
		}
	}

	private static void drawBloodstain(List<Primitive> out, Xf xf, double hw, double hh, boolean contrast, long seed) {
		double r = Math.min(hw, hh);
		int col = contrast ? 0x662222 : 0x7c1c1c;
		out.add(new Fill(xf.scallopedCrown(0, 0, r * 0.82, 6, seed), col, 0.65));
		out.add(new Fill(xf.circle(r * 0.55, r * 0.32, r * 0.20), col, 0.62));
		out.add(new Fill(xf.circle(-r * 0.48, -r * 0.36, r * 0.14), col, 0.58));
	}

	private static void drawBanner(
		List<Primitive> out, Xf xf, double hw, double hh, int clothTint, double line, boolean contrast) {
		int col = tintOr(clothTint, 0x8e2e2a, contrast);
		PathData cloth = xf.polygon(new double[][] {{-hw, hh}, {hw, hh}, {hw, -hh * 0.5}, {0, -hh}, {-hw, -hh * 0.5}});
		out.add(new Fill(cloth, col, 0.95));
		out.add(new Stroke(cloth, BRASS, 0.85, line * 0.85));
		out.add(new Stroke(xf.line(-hw * 1.08, hh, hw * 1.08, hh), WOOD_DARK, 0.95, line * 1.4));
	}

	private static void drawTrapPlate(List<Primitive> out, Xf xf, double hw, double hh, double line, boolean contrast) {
		out.add(new Fill(xf.rect(-hw, -hh, hw * 2, hh * 2), contrast ? 0xd0ccc4 : 0x8c8578, 0.85));
		out.add(new Stroke(xf.rect(-hw, -hh, hw * 2, hh * 2), 0x8c2a24, 0.85, line * 1.0,
				new double[] {line * 3.0, line * 2.2}));
		out.add(new Stroke(xf.line(-hw * 0.55, -hh * 0.55, hw * 0.55, hh * 0.55), 0x8c2a24, 0.72, line * 0.85));
		out.add(new Stroke(xf.line(-hw * 0.55, hh * 0.55, hw * 0.55, -hh * 0.55), 0x8c2a24, 0.72, line * 0.85));
	}

	private static void drawGenericObject(
		List<Primitive> out, Xf xf, double hw, double hh, int tint, String finish, double line, boolean contrast) {
		int col = isWoodFinish(finish) ? woodColor(finish, tint, 0x8c7b66, contrast)
				: stoneColor(finish, tint, 0x8c7b66, contrast);
		if (!contrast) {
			out.add(new Fill(xf.shadowRoundedRect(-hw, -hh, hw * 2, hh * 2, 0.2, 0.22, 0.26), SHADOW, 0.22));
		}
		out.add(new Fill(xf.roundedRect(-hw, -hh, hw * 2, hh * 2, 0.2), col, 0.95));
		out.add(new Stroke(xf.roundedRect(-hw, -hh, hw * 2, hh * 2, 0.2), INK, 0.9, line));
	}

	private static boolean isWoodFinish(String finish) {
		return switch (finish == null ? "" : finish) {
		case "OAK", "MAHOGANY", "WALNUT", "DARK_WOOD", "SPRUCE", "PINE", "BIRCH", "WEATHERED_WOOD", "DRIFTWOOD",
				"EBONY" ->
			true;
		default -> false;
		};
	}

	// =========================================================================
	// Local-Feet -> Canvas-Pixels Affine Transform Helper
	// =========================================================================

	/**
	 * Local right-handed prop coordinate system ({@code +x} east, {@code +y} north in feet) mapped
	 * to canvas Y-down pixels with clockwise rotation {@code rotDeg}.
	 */
	static final class Xf {
		final double cx;
		final double cy;
		final double ppf;
		final double rotDeg;
		final double cos;
		final double sin;

		Xf(double cx, double cy, double ppf, double rotDeg) {
			this.cx = cx;
			this.cy = cy;
			this.ppf = ppf;
			this.rotDeg = rotDeg;
			double rad = CartoMath.degToRad(rotDeg);
			this.cos = rotDeg == 0.0 ? 1.0 : StrictMath.cos(rad);
			this.sin = rotDeg == 0.0 ? 0.0 : StrictMath.sin(rad);
		}

		double px(double ft) {
			return Math.max(0.5, ft * ppf);
		}

		double[] pt(double lx, double ly) {
			double wx = lx * cos + ly * sin;
			double wy = -lx * sin + ly * cos;
			return new double[] {cx + wx * ppf, cy - wy * ppf};
		}

		Xf child(double lx, double ly, double addRotDeg) {
			double[] p = pt(lx, ly);
			return new Xf(p[0], p[1], ppf, rotDeg + addRotDeg);
		}

		PathData line(double x0, double y0, double x1, double y1) {
			double[] a = pt(x0, y0);
			double[] b = pt(x1, y1);
			return PathData.builder().moveTo(a[0], a[1]).lineTo(b[0], b[1]).build();
		}

		PathData rect(double x, double y, double w, double h) {
			return polygon(new double[][] {{x, y}, {x + w, y}, {x + w, y + h}, {x, y + h}});
		}

		PathData shadowRect(double x, double y, double w, double h, double dxFt, double dyFt) {
			return shifted(rect(x, y, w, h), dxFt * ppf, dyFt * ppf);
		}

		PathData roundedRect(double x, double y, double w, double h, double r) {
			double rr = Math.min(r, Math.min(w, h) * 0.48);
			if (rr <= 0.01) {
				return rect(x, y, w, h);
			}
			PathData.Builder b = PathData.builder();
			double[] p0 = pt(x + rr, y);
			b.moveTo(p0[0], p0[1]);
			lineTo(b, x + w - rr, y);
			quadTo(b, x + w, y, x + w, y + rr);
			lineTo(b, x + w, y + h - rr);
			quadTo(b, x + w, y + h, x + w - rr, y + h);
			lineTo(b, x + rr, y + h);
			quadTo(b, x, y + h, x, y + h - rr);
			lineTo(b, x, y + rr);
			quadTo(b, x, y, x + rr, y);
			return b.close().build();
		}

		PathData shadowRoundedRect(double x, double y, double w, double h, double r, double dxFt, double dyFt) {
			return shifted(roundedRect(x, y, w, h, r), dxFt * ppf, dyFt * ppf);
		}

		PathData circle(double lx, double ly, double r) {
			double[] c = pt(lx, ly);
			return PathData.circle(c[0], c[1], r * ppf);
		}

		PathData shadowCircle(double lx, double ly, double r, double dxFt, double dyFt) {
			double[] c = pt(lx, ly);
			return PathData.circle(c[0] + dxFt * ppf, c[1] + dyFt * ppf, r * ppf);
		}

		PathData ellipse(double lx, double ly, double rx, double ry) {
			double k = Math.sqrt(2.0) - 1.0;
			double s = Math.sqrt(0.5);
			PathData.Builder b = PathData.builder();
			double[] p0 = pt(lx + rx, ly);
			b.moveTo(p0[0], p0[1]);
			quadTo(b, lx + rx, ly + ry * k, lx + rx * s, ly + ry * s);
			quadTo(b, lx + rx * k, ly + ry, lx, ly + ry);
			quadTo(b, lx - rx * k, ly + ry, lx - rx * s, ly + ry * s);
			quadTo(b, lx - rx, ly + ry * k, lx - rx, ly);
			quadTo(b, lx - rx, ly - ry * k, lx - rx * s, ly - ry * s);
			quadTo(b, lx - rx * k, ly - ry, lx, ly - ry);
			quadTo(b, lx + rx * k, ly - ry, lx + rx * s, ly - ry * s);
			quadTo(b, lx + rx, ly - ry * k, lx + rx, ly);
			return b.close().build();
		}

		PathData polygon(double[][] pts) {
			PathData.Builder b = PathData.builder();
			double[] p0 = pt(pts[0][0], pts[0][1]);
			b.moveTo(p0[0], p0[1]);
			for (int i = 1; i < pts.length; i++) {
				double[] p = pt(pts[i][0], pts[i][1]);
				b.lineTo(p[0], p[1]);
			}
			return b.close().build();
		}

		/** Closed smooth quadratic spline passing through midpoints of consecutive vertices. */
		PathData smoothClosed(double[][] pts) {
			int n = pts.length;
			PathData.Builder b = PathData.builder();
			double[] firstMid = pt((pts[n - 1][0] + pts[0][0]) * 0.5, (pts[n - 1][1] + pts[0][1]) * 0.5);
			b.moveTo(firstMid[0], firstMid[1]);
			for (int i = 0; i < n; i++) {
				int next = (i + 1) % n;
				double[] ctrl = pt(pts[i][0], pts[i][1]);
				double[] mid = pt((pts[i][0] + pts[next][0]) * 0.5, (pts[i][1] + pts[next][1]) * 0.5);
				b.quadTo(ctrl[0], ctrl[1], mid[0], mid[1]);
			}
			return b.close().build();
		}

		PathData regularPolygon(double lx, double ly, double r, int sides, double startDeg) {
			double[][] pts = new double[sides][2];
			for (int i = 0; i < sides; i++) {
				double rad = CartoMath.degToRad(startDeg + (360.0 * i) / sides);
				pts[i][0] = lx + StrictMath.cos(rad) * r;
				pts[i][1] = ly + StrictMath.sin(rad) * r;
			}
			return polygon(pts);
		}

		PathData star(double lx, double ly, double outerR, double innerR, int points, double startDeg) {
			double[][] pts = new double[points * 2][2];
			for (int i = 0; i < points * 2; i++) {
				double rad = CartoMath.degToRad(startDeg + (180.0 * i) / points);
				double rr = (i % 2 == 0) ? outerR : innerR;
				pts[i][0] = lx + StrictMath.cos(rad) * rr;
				pts[i][1] = ly + StrictMath.sin(rad) * rr;
			}
			return polygon(pts);
		}

		PathData irregularPoly(double lx, double ly, double r, int sides, long seed) {
			double[][] pts = new double[sides][2];
			for (int i = 0; i < sides; i++) {
				long h = CartoMath.hashLongs(seed, i, 17L);
				double ang = (2.0 * Math.PI * i) / sides + (rand(h, 1) - 0.5) * (0.5 / sides);
				double rr = r * (0.76 + 0.34 * rand(h, 2));
				pts[i][0] = lx + StrictMath.cos(ang) * rr;
				pts[i][1] = ly + StrictMath.sin(ang) * rr;
			}
			return polygon(pts);
		}

		PathData shadowIrregularPoly(double lx, double ly, double r, int sides, long seed, double dxFt, double dyFt) {
			return shifted(irregularPoly(lx, ly, r, sides, seed), dxFt * ppf, dyFt * ppf);
		}

		PathData scallopedCrown(double lx, double ly, double r, int lobes, long seed) {
			double[][] valleys = new double[lobes][2];
			double[][] peaks = new double[lobes][2];
			for (int i = 0; i < lobes; i++) {
				long h = CartoMath.hashLongs(seed, i, 73L);
				double a0 = (2.0 * Math.PI * i) / lobes;
				double aMid = (2.0 * Math.PI * (i + 0.5)) / lobes;
				double rv = r * (0.74 + 0.14 * rand(h, 1));
				double rp = r * (1.06 + 0.18 * rand(h, 2));
				valleys[i][0] = lx + StrictMath.cos(a0) * rv;
				valleys[i][1] = ly + StrictMath.sin(a0) * rv;
				peaks[i][0] = lx + StrictMath.cos(aMid) * rp;
				peaks[i][1] = ly + StrictMath.sin(aMid) * rp;
			}
			PathData.Builder b = PathData.builder();
			double[] start = pt(valleys[0][0], valleys[0][1]);
			b.moveTo(start[0], start[1]);
			for (int i = 0; i < lobes; i++) {
				int next = (i + 1) % lobes;
				quadTo(b, peaks[i][0], peaks[i][1], valleys[next][0], valleys[next][1]);
			}
			return b.close().build();
		}

		PathData shadowScallopedCrown(double lx, double ly, double r, int lobes, long seed, double dxFt, double dyFt) {
			return shifted(scallopedCrown(lx, ly, r, lobes, seed), dxFt * ppf, dyFt * ppf);
		}

		PathData arc(double lx, double ly, double r, double startDeg, double endDeg) {
			int steps = Math.max(4, (int) Math.ceil(Math.abs(endDeg - startDeg) / 22.0));
			PathData.Builder b = PathData.builder();
			for (int i = 0; i <= steps; i++) {
				double deg = startDeg + ((endDeg - startDeg) * i) / steps;
				double rad = CartoMath.degToRad(deg);
				double[] p = pt(lx + StrictMath.cos(rad) * r, ly + StrictMath.sin(rad) * r);
				if (i == 0) {
					b.moveTo(p[0], p[1]);
				} else {
					b.lineTo(p[0], p[1]);
				}
			}
			return b.build();
		}

		private void lineTo(PathData.Builder b, double lx, double ly) {
			double[] p = pt(lx, ly);
			b.lineTo(p[0], p[1]);
		}

		private void quadTo(PathData.Builder b, double cxFt, double cyFt, double xFt, double yFt) {
			double[] c = pt(cxFt, cyFt);
			double[] p = pt(xFt, yFt);
			b.quadTo(c[0], c[1], p[0], p[1]);
		}

		private static PathData shifted(PathData p, double dxPx, double dyPx) {
			return p.transformed(dxPx, dyPx, 1.0, 0.0);
		}
	}
}
