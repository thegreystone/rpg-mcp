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

import se.hirt.mcp.rpg.maps.PngCodec;
import se.hirt.mcp.rpg.maps.carto.CartoFont.Face;
import se.hirt.mcp.rpg.maps.carto.CartoFont.Glyph;
import se.hirt.mcp.rpg.maps.carto.DrawingList.ClipGroup;
import se.hirt.mcp.rpg.maps.carto.DrawingList.ElementGroup;
import se.hirt.mcp.rpg.maps.carto.DrawingList.Fill;
import se.hirt.mcp.rpg.maps.carto.DrawingList.GlyphRun;
import se.hirt.mcp.rpg.maps.carto.DrawingList.PathData;
import se.hirt.mcp.rpg.maps.carto.DrawingList.PlacedGlyph;
import se.hirt.mcp.rpg.maps.carto.DrawingList.Primitive;
import se.hirt.mcp.rpg.maps.carto.DrawingList.Stamp;
import se.hirt.mcp.rpg.maps.carto.DrawingList.Stroke;
import se.hirt.mcp.rpg.maps.carto.DrawingList.SymbolDef;
import se.hirt.mcp.rpg.maps.carto.DrawingList.TextureFill;

import java.util.ArrayList;
import java.util.Base64;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/**
 * Deterministic UTF-8 SVG writer consuming a {@link DrawingList}.
 * <p>
 * Symbols and used glyph outlines (as true quadratic curves) are emitted once in {@code <defs>} and
 * placed via {@code <use>}. In default {@link TextMode#OUTLINES} mode the SVG contains zero
 * {@code <text>} elements while preserving every label string in {@code <title>} and
 * {@code aria-label}.
 */
public final class SvgWriter {

	public enum TextMode {
		OUTLINES, LIVE_TEXT
	}

	private static final String LIVE_FONT_STACK = "'EB Garamond', 'Cormorant Garamond', 'Palatino Linotype', Georgia, serif";

	private SvgWriter() {
	}

	public static String write(DrawingList list, CartoFont font, TextMode textMode) {
		Set<String> usedSymbols = new LinkedHashSet<>();
		Set<String> usedRegularGlyphs = new TreeSet<>();
		Set<String> usedItalicGlyphs = new TreeSet<>();
		List<ClipGroup> clipGroups = new ArrayList<>();
		IdentityHashMap<ClipGroup, String> clipIds = new IdentityHashMap<>();
		List<TextureFill> textureFills = new ArrayList<>();
		IdentityHashMap<TextureFill, String> patternIds = new IdentityHashMap<>();

		for (ElementGroup g : list.groups()) {
			collectRefs(g.primitives(), textMode, usedSymbols, usedRegularGlyphs, usedItalicGlyphs, clipGroups, clipIds,
					textureFills, patternIds);
		}

		StringBuilder sb = new StringBuilder(32_768);
		sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n");
		sb.append(
				"<svg xmlns=\"http://www.w3.org/2000/svg\" xmlns:xlink=\"http://www.w3.org/1999/xlink\" viewBox=\"0 0 ")
				.append(CartoMath.fmt1(list.width())).append(' ').append(CartoMath.fmt1(list.height()))
				.append("\" width=\"").append(CartoMath.fmt1(list.width())).append("\" height=\"")
				.append(CartoMath.fmt1(list.height())).append("\" data-renderer=\"")
				.append(escapeAttr(list.rendererVersion())).append("\" data-style=\"")
				.append(escapeAttr(list.styleVersion())).append("\">\n");

		if (list.title() != null && !list.title().isBlank()) {
			sb.append("<title>").append(escapeText(list.title())).append("</title>\n");
		}
		if (list.subtitle() != null && !list.subtitle().isBlank()) {
			sb.append("<desc>").append(escapeText(list.subtitle())).append("</desc>\n");
		}

		if (!usedSymbols.isEmpty() || !usedRegularGlyphs.isEmpty() || !usedItalicGlyphs.isEmpty()
				|| !clipGroups.isEmpty() || !textureFills.isEmpty()) {
			sb.append("<defs>\n");
			for (var entry : list.symbols().entrySet()) {
				if (!usedSymbols.contains(entry.getKey())) {
					continue;
				}
				SymbolDef sym = entry.getValue();
				sb.append("<g id=\"s-").append(escapeAttr(sym.id())).append("\">");
				for (Primitive p : sym.primitives()) {
					emitPrimitive(sb, p, font, textMode, clipIds, patternIds);
				}
				sb.append("</g>\n");
			}
			emitGlyphDefs(sb, font.regular(), usedRegularGlyphs, "r");
			emitGlyphDefs(sb, font.italic(), usedItalicGlyphs, "i");
			for (ClipGroup cg : clipGroups) {
				sb.append("<clipPath id=\"").append(clipIds.get(cg)).append("\">");
				for (double[] r : cg.clipRects()) {
					sb.append("<rect x=\"").append(CartoMath.fmt1(r[0])).append("\" y=\"").append(CartoMath.fmt1(r[1]))
							.append("\" width=\"").append(CartoMath.fmt1(Math.max(0.0, r[2] - r[0])))
							.append("\" height=\"").append(CartoMath.fmt1(Math.max(0.0, r[3] - r[1]))).append("\"/>");
				}
				sb.append("</clipPath>\n");
			}
			for (TextureFill tf : textureFills) {
				String b64 = Base64.getEncoder().encodeToString(PngCodec.encode(tf.tile()));
				sb.append("<pattern id=\"").append(patternIds.get(tf)).append("\" patternUnits=\"userSpaceOnUse\" x=\"")
						.append(CartoMath.fmt1(tf.originX())).append("\" y=\"").append(CartoMath.fmt1(tf.originY()))
						.append("\" width=\"").append(CartoMath.fmt2(tf.repeatRefPx())).append("\" height=\"")
						.append(CartoMath.fmt2(tf.repeatRefPx())).append("\"><image width=\"")
						.append(CartoMath.fmt2(tf.repeatRefPx())).append("\" height=\"")
						.append(CartoMath.fmt2(tf.repeatRefPx())).append("\" href=\"data:image/png;base64,").append(b64)
						.append("\"/></pattern>\n");
			}
			sb.append("</defs>\n");
		}

		for (ElementGroup g : list.groups()) {
			sb.append("<g");
			if (g.elementKey() != null && !g.elementKey().isBlank()) {
				sb.append(" data-key=\"").append(escapeAttr(g.elementKey())).append('"');
			}
			if (g.kind() != null && !g.kind().isBlank()) {
				sb.append(" data-kind=\"").append(escapeAttr(g.kind())).append('"');
			}
			if (g.rank() > 0) {
				sb.append(" data-rank=\"").append(g.rank()).append('"');
			}
			sb.append('>');
			if (g.title() != null && !g.title().isBlank()) {
				sb.append("<title>").append(escapeText(g.title())).append("</title>");
			}
			for (Primitive p : g.primitives()) {
				emitPrimitive(sb, p, font, textMode, clipIds, patternIds);
			}
			sb.append("</g>\n");
		}

		sb.append("</svg>\n");
		return sb.toString();
	}

	private static void collectRefs(
		List<Primitive> primitives, TextMode textMode, Set<String> usedSymbols, Set<String> usedRegularGlyphs,
		Set<String> usedItalicGlyphs, List<ClipGroup> clipGroups, IdentityHashMap<ClipGroup, String> clipIds,
		List<TextureFill> textureFills, IdentityHashMap<TextureFill, String> patternIds) {
		for (Primitive p : primitives) {
			if (p instanceof Stamp st) {
				usedSymbols.add(st.symbolId());
			} else if (p instanceof GlyphRun run && textMode == TextMode.OUTLINES) {
				Set<String> target = run.italic() ? usedItalicGlyphs : usedRegularGlyphs;
				for (PlacedGlyph pg : run.glyphs()) {
					target.add(pg.glyphKey());
				}
			} else if (p instanceof ClipGroup cg) {
				if (!clipIds.containsKey(cg)) {
					clipIds.put(cg, "clip-" + (clipGroups.size() + 1));
					clipGroups.add(cg);
				}
				collectRefs(cg.primitives(), textMode, usedSymbols, usedRegularGlyphs, usedItalicGlyphs, clipGroups,
						clipIds, textureFills, patternIds);
			} else if (p instanceof TextureFill tf) {
				if (!patternIds.containsKey(tf)) {
					patternIds.put(tf, "pat-" + (textureFills.size() + 1));
					textureFills.add(tf);
				}
			}
		}
	}

	private static void emitGlyphDefs(StringBuilder sb, Face face, Set<String> keys, String prefix) {
		for (String key : keys) {
			Glyph g = face.glyphByKey(key);
			if (g.outline().isEmpty()) {
				continue;
			}
			sb.append("<path id=\"g-").append(prefix).append('-').append(escapeAttr(key)).append("\" d=\"");
			appendPath(sb, g.outline(), true);
			sb.append("\"/>\n");
		}
	}

	private static void emitPrimitive(
		StringBuilder sb, Primitive p, CartoFont font, TextMode textMode, IdentityHashMap<ClipGroup, String> clipIds,
		IdentityHashMap<TextureFill, String> patternIds) {
		if (p instanceof Fill f) {
			if (f.path().isEmpty() || f.opacity() <= 0.0) {
				return;
			}
			sb.append("<path d=\"");
			appendPath(sb, f.path(), false);
			sb.append("\" fill=\"").append(CartoMath.hexColor(f.rgb())).append('"');
			if (f.opacity() < 0.999) {
				sb.append(" fill-opacity=\"").append(CartoMath.fmt2(f.opacity())).append('"');
			}
			if (f.evenOdd()) {
				sb.append(" fill-rule=\"evenodd\"");
			}
			sb.append("/>");
		} else if (p instanceof Stroke st) {
			if (st.path().isEmpty() || st.opacity() <= 0.0 || st.width() <= 0.0) {
				return;
			}
			sb.append("<path d=\"");
			appendPath(sb, st.path(), false);
			sb.append("\" fill=\"none\" stroke=\"").append(CartoMath.hexColor(st.rgb())).append("\" stroke-width=\"")
					.append(CartoMath.fmt2(st.width())).append("\" stroke-linecap=\"round\" stroke-linejoin=\"round\"");
			if (st.opacity() < 0.999) {
				sb.append(" stroke-opacity=\"").append(CartoMath.fmt2(st.opacity())).append('"');
			}
			if (st.dashes() != null) {
				sb.append(" stroke-dasharray=\"");
				for (int i = 0; i < st.dashes().length; i++) {
					if (i > 0) {
						sb.append(' ');
					}
					sb.append(CartoMath.fmt2(st.dashes()[i]));
				}
				sb.append('"');
			}
			sb.append("/>");
		} else if (p instanceof Stamp st) {
			sb.append("<use href=\"#s-").append(escapeAttr(st.symbolId())).append('"');
			if (Math.abs(st.scale() - 1.0) < 1e-4 && Math.abs(st.rotationDeg()) < 1e-3) {
				sb.append(" x=\"").append(CartoMath.fmt1(st.x())).append("\" y=\"").append(CartoMath.fmt1(st.y()))
						.append("\"/>");
			} else {
				sb.append(" transform=\"translate(").append(CartoMath.fmt1(st.x())).append(',')
						.append(CartoMath.fmt1(st.y())).append(')');
				if (Math.abs(st.rotationDeg()) >= 1e-3) {
					sb.append(" rotate(").append(CartoMath.fmt1(st.rotationDeg())).append(')');
				}
				if (Math.abs(st.scale() - 1.0) >= 1e-4) {
					sb.append(" scale(").append(CartoMath.fmt4(st.scale())).append(')');
				}
				sb.append("\"/>");
			}
		} else if (p instanceof GlyphRun run) {
			emitGlyphRun(sb, run, font, textMode);
		} else if (p instanceof ClipGroup cg) {
			sb.append("<g clip-path=\"url(#").append(clipIds.get(cg)).append(")\">");
			for (Primitive child : cg.primitives()) {
				emitPrimitive(sb, child, font, textMode, clipIds, patternIds);
			}
			sb.append("</g>");
		} else if (p instanceof TextureFill tf) {
			if (tf.path().isEmpty()) {
				return;
			}
			sb.append("<path d=\"");
			appendPath(sb, tf.path(), false);
			sb.append("\" fill=\"url(#").append(patternIds.get(tf)).append(")\"");
			if (tf.evenOdd()) {
				sb.append(" fill-rule=\"evenodd\"");
			}
			sb.append("/>");
		}
	}

	private static void emitGlyphRun(StringBuilder sb, GlyphRun run, CartoFont font, TextMode textMode) {
		if (textMode == TextMode.LIVE_TEXT && !run.curved()) {
			emitLiveText(sb, run);
			return;
		}
		if (run.glyphs().isEmpty()) {
			return;
		}
		Face face = font.face(run.italic());
		double scale = run.fontSize() / face.unitsPerEm();
		String prefix = run.italic() ? "i" : "r";

		sb.append("<g aria-label=\"").append(escapeAttr(run.text())).append("\"><title>").append(escapeText(run.text()))
				.append("</title>");

		// Pass 1: halo strokes for the entire run beneath the fills.
		if (run.haloWidth() > 0.0 && run.haloOpacity() > 0.0) {
			double haloEmWidth = run.haloWidth() / scale + (run.semibold() ? CartoFont.SEMIBOLD_EM_STROKE : 0.0);
			sb.append("<g fill=\"none\" stroke=\"").append(CartoMath.hexColor(run.haloRgb()))
					.append("\" stroke-width=\"").append(CartoMath.fmt1(haloEmWidth))
					.append("\" stroke-linejoin=\"round\" stroke-linecap=\"round\"");
			if (run.haloOpacity() < 0.999) {
				sb.append(" stroke-opacity=\"").append(CartoMath.fmt2(run.haloOpacity())).append('"');
			}
			sb.append('>');
			for (PlacedGlyph pg : run.glyphs()) {
				emitGlyphUse(sb, prefix, pg, scale);
			}
			sb.append("</g>");
		}

		// Pass 2: fills (plus thin same-colour stroke when semibold).
		sb.append("<g fill=\"").append(CartoMath.hexColor(run.fillRgb())).append('"');
		if (run.semibold()) {
			sb.append(" stroke=\"").append(CartoMath.hexColor(run.fillRgb())).append("\" stroke-width=\"")
					.append(CartoMath.fmt1(CartoFont.SEMIBOLD_EM_STROKE))
					.append("\" stroke-linejoin=\"round\" stroke-linecap=\"round\"");
		}
		sb.append('>');
		for (PlacedGlyph pg : run.glyphs()) {
			emitGlyphUse(sb, prefix, pg, scale);
		}
		sb.append("</g></g>");
	}

	private static void emitGlyphUse(StringBuilder sb, String prefix, PlacedGlyph pg, double scale) {
		sb.append("<use href=\"#g-").append(prefix).append('-').append(escapeAttr(pg.glyphKey()))
				.append("\" transform=\"translate(").append(CartoMath.fmt1(pg.x())).append(',')
				.append(CartoMath.fmt1(pg.y())).append(')');
		if (Math.abs(pg.rotationDeg()) >= 1e-3) {
			sb.append(" rotate(").append(CartoMath.fmt1(pg.rotationDeg())).append(')');
		}
		sb.append(" scale(").append(CartoMath.fmt4(scale)).append(")\"/>");
	}

	private static void emitLiveText(StringBuilder sb, GlyphRun run) {
		String common = buildLiveTextAttrs(run);
		if (run.haloWidth() > 0.0 && run.haloOpacity() > 0.0) {
			sb.append("<text").append(common).append(" fill=\"none\" stroke=\"")
					.append(CartoMath.hexColor(run.haloRgb())).append("\" stroke-width=\"")
					.append(CartoMath.fmt2(run.haloWidth())).append("\" stroke-linejoin=\"round\"");
			if (run.haloOpacity() < 0.999) {
				sb.append(" stroke-opacity=\"").append(CartoMath.fmt2(run.haloOpacity())).append('"');
			}
			sb.append('>').append(escapeText(run.text())).append("</text>");
		}
		sb.append("<text").append(common).append(" fill=\"").append(CartoMath.hexColor(run.fillRgb())).append("\">")
				.append(escapeText(run.text())).append("</text>");
	}

	private static String buildLiveTextAttrs(GlyphRun run) {
		StringBuilder sb = new StringBuilder();
		sb.append(" x=\"").append(CartoMath.fmt1(run.anchorX())).append("\" y=\"").append(CartoMath.fmt1(run.anchorY()))
				.append("\" font-family=\"").append(LIVE_FONT_STACK).append("\" font-size=\"")
				.append(CartoMath.fmt2(run.fontSize())).append('"');
		if (run.italic()) {
			sb.append(" font-style=\"italic\"");
		}
		if (run.semibold()) {
			sb.append(" font-weight=\"600\"");
		}
		if (Math.abs(run.letterSpacing()) > 1e-3) {
			sb.append(" letter-spacing=\"").append(CartoMath.fmt2(run.letterSpacing())).append('"');
		}
		if (Math.abs(run.runRotationDeg()) >= 1e-3) {
			sb.append(" transform=\"rotate(").append(CartoMath.fmt1(run.runRotationDeg())).append(' ')
					.append(CartoMath.fmt1(run.anchorX())).append(' ').append(CartoMath.fmt1(run.anchorY()))
					.append(")\"");
		}
		return sb.toString();
	}

	private static void appendPath(StringBuilder sb, PathData path, boolean integerCoords) {
		int ops = path.opCount();
		int ci = 0;
		byte last = -1;
		for (int i = 0; i < ops; i++) {
			byte op = path.op(i);
			switch (op) {
			case PathData.MOVE -> {
				sb.append('M');
				appendCoord(sb, path.coord(ci++), integerCoords);
				sb.append(',');
				appendCoord(sb, path.coord(ci++), integerCoords);
				last = op;
			}
			case PathData.LINE -> {
				sb.append(last == PathData.LINE ? ' ' : 'L');
				appendCoord(sb, path.coord(ci++), integerCoords);
				sb.append(',');
				appendCoord(sb, path.coord(ci++), integerCoords);
				last = op;
			}
			case PathData.QUAD -> {
				sb.append(last == PathData.QUAD ? ' ' : 'Q');
				appendCoord(sb, path.coord(ci++), integerCoords);
				sb.append(',');
				appendCoord(sb, path.coord(ci++), integerCoords);
				sb.append(' ');
				appendCoord(sb, path.coord(ci++), integerCoords);
				sb.append(',');
				appendCoord(sb, path.coord(ci++), integerCoords);
				last = op;
			}
			case PathData.CLOSE -> {
				sb.append('Z');
				last = op;
			}
			default -> throw new IllegalStateException("Unknown op: " + op);
			}
		}
	}

	private static void appendCoord(StringBuilder sb, double v, boolean integerCoords) {
		if (integerCoords) {
			sb.append(Math.round(v));
		} else {
			sb.append(CartoMath.fmt1(v));
		}
	}

	private static String escapeText(String s) {
		StringBuilder sb = new StringBuilder(s.length());
		for (int i = 0; i < s.length(); i++) {
			char c = s.charAt(i);
			switch (c) {
			case '&' -> sb.append("&amp;");
			case '<' -> sb.append("&lt;");
			case '>' -> sb.append("&gt;");
			default -> sb.append(c);
			}
		}
		return sb.toString();
	}

	private static String escapeAttr(String s) {
		StringBuilder sb = new StringBuilder(s.length());
		for (int i = 0; i < s.length(); i++) {
			char c = s.charAt(i);
			switch (c) {
			case '&' -> sb.append("&amp;");
			case '<' -> sb.append("&lt;");
			case '>' -> sb.append("&gt;");
			case '"' -> sb.append("&quot;");
			default -> sb.append(c);
			}
		}
		return sb.toString();
	}
}
