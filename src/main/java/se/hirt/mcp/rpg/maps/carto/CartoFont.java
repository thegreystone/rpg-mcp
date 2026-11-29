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

import se.hirt.mcp.rpg.maps.carto.DrawingList.GlyphRun;
import se.hirt.mcp.rpg.maps.carto.DrawingList.PathData;
import se.hirt.mcp.rpg.maps.carto.DrawingList.PlacedGlyph;
import se.hirt.mcp.rpg.protocol.Json;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Bundled serif outline font ({@code carto/serif-outlines.json}) for deterministic lettering in
 * both SVG and PNG renders, with zero runtime font parser or desktop toolkit dependencies.
 */
public final class CartoFont {

	public static final String RESOURCE_PATH = "carto/serif-outlines.json";
	public static final String NOTDEF_KEY = "notdef";
	/** Em-unit stroke width added around regular outlines to synthesize semibold weight. */
	public static final double SEMIBOLD_EM_STROKE = 28.0;

	public enum Align {
		LEFT, CENTER, RIGHT
	}

	/** One parsed glyph in Y-down em units (ready to scale by {@code fontSize / unitsPerEm}). */
	public record Glyph(String key, int advance, PathData outline) {
	}

	/** Regular or Italic face metrics, glyphs and kerning tables. */
	public static final class Face {
		private final boolean italic;
		private final int unitsPerEm;
		private final int coordScale;
		private final int ascender;
		private final int descender;
		private final int capHeight;
		private final int xHeight;
		private final Glyph notdef;
		private final Map<Integer, Glyph> glyphs;
		private final Map<String, Glyph> glyphsByKey;
		private final Map<Long, Integer> pairKerns;
		private final Map<Integer, Integer> leftClass;
		private final Map<Integer, Integer> rightClass;
		private final int[][] classMatrix;

		private Face(boolean italic, int unitsPerEm, int coordScale, int ascender, int descender, int capHeight,
				int xHeight, Glyph notdef, Map<Integer, Glyph> glyphs, Map<String, Glyph> glyphsByKey,
				Map<Long, Integer> pairKerns, Map<Integer, Integer> leftClass, Map<Integer, Integer> rightClass,
				int[][] classMatrix) {
			this.italic = italic;
			this.unitsPerEm = unitsPerEm;
			this.coordScale = coordScale;
			this.ascender = ascender;
			this.descender = descender;
			this.capHeight = capHeight;
			this.xHeight = xHeight;
			this.notdef = notdef;
			this.glyphs = Collections.unmodifiableMap(glyphs);
			this.glyphsByKey = Collections.unmodifiableMap(glyphsByKey);
			this.pairKerns = Collections.unmodifiableMap(pairKerns);
			this.leftClass = Collections.unmodifiableMap(leftClass);
			this.rightClass = Collections.unmodifiableMap(rightClass);
			this.classMatrix = classMatrix;
		}

		public boolean italic() {
			return italic;
		}

		public int unitsPerEm() {
			return unitsPerEm;
		}

		public int coordScale() {
			return coordScale;
		}

		public int ascender() {
			return ascender;
		}

		public int descender() {
			return descender;
		}

		public int capHeight() {
			return capHeight;
		}

		public int xHeight() {
			return xHeight;
		}

		public Glyph notdef() {
			return notdef;
		}

		public boolean hasGlyph(int codePoint) {
			return glyphs.containsKey(codePoint);
		}

		public Glyph glyph(int codePoint) {
			return glyphs.getOrDefault(codePoint, notdef);
		}

		public Glyph glyphByKey(String key) {
			return glyphsByKey.getOrDefault(key, notdef);
		}

		/** Kerning adjustment in em units between two consecutive code points (0 if none). */
		public int kerning(int leftCp, int rightCp) {
			if (!pairKerns.isEmpty()) {
				Integer p = pairKerns.get(((long) leftCp << 32) | (rightCp & 0xFFFFFFFFL));
				if (p != null) {
					return p;
				}
			}
			Integer lc = leftClass.get(leftCp);
			if (lc == null || lc < 0 || lc >= classMatrix.length) {
				return 0;
			}
			Integer rc = rightClass.get(rightCp);
			if (rc == null) {
				return 0;
			}
			int[] row = classMatrix[lc];
			return rc < row.length ? row[rc] : 0;
		}
	}

	private static volatile CartoFont instance;

	private final String family;
	private final String version;
	private final String license;
	private final String copyright;
	private final Face regular;
	private final Face italic;

	private CartoFont(String family, String version, String license, String copyright, Face regular, Face italic) {
		this.family = family;
		this.version = version;
		this.license = license;
		this.copyright = copyright;
		this.regular = regular;
		this.italic = italic;
	}

	public static CartoFont load() {
		CartoFont current = instance;
		if (current != null) {
			return current;
		}
		synchronized (CartoFont.class) {
			if (instance == null) {
				instance = loadFromClasspath();
			}
			return instance;
		}
	}

	public String family() {
		return family;
	}

	public String version() {
		return version;
	}

	public String license() {
		return license;
	}

	public String copyright() {
		return copyright;
	}

	public Face face(boolean italicFace) {
		return italicFace ? italic : regular;
	}

	public Face regular() {
		return regular;
	}

	public Face italic() {
		return italic;
	}

	/** Measures the horizontal advance width of {@code text} in reference pixels. */
	public double measureWidth(String text, boolean italicFace, double fontSize, double letterSpacing) {
		if (text == null || text.isEmpty()) {
			return 0.0;
		}
		Face face = face(italicFace);
		double scale = fontSize / face.unitsPerEm();
		double total = 0.0;
		int prev = -1;
		int i = 0;
		while (i < text.length()) {
			int cp = text.codePointAt(i);
			i += Character.charCount(cp);
			if (prev != -1) {
				total += face.kerning(prev, cp) * scale + letterSpacing;
			}
			total += face.glyph(cp).advance() * scale;
			prev = cp;
		}
		return total;
	}

	/**
	 * Lays out a straight (optionally rotated) text run. {@code x, y} is the baseline anchor in
	 * reference pixels.
	 */
	public GlyphRun layoutHorizontal(
		String text, boolean italicFace, boolean semibold, double x, double y, double fontSize, double letterSpacing,
		Align align, double rotationDeg, int fillRgb, int haloRgb, double haloWidth, double haloOpacity,
		Set<Integer> missingOut) {
		Face face = face(italicFace);
		double scale = fontSize / face.unitsPerEm();
		double width = measureWidth(text, italicFace, fontSize, letterSpacing);
		double startOffset = switch (align) {
		case LEFT -> 0.0;
		case CENTER -> -width * 0.5;
		case RIGHT -> -width;
		};
		double rad = CartoMath.degToRad(rotationDeg);
		double cos = rotationDeg == 0.0 ? 1.0 : StrictMath.cos(rad);
		double sin = rotationDeg == 0.0 ? 0.0 : StrictMath.sin(rad);

		List<PlacedGlyph> placed = new ArrayList<>(text.length());
		double pen = startOffset;
		int prev = -1;
		int i = 0;
		while (i < text.length()) {
			int cp = text.codePointAt(i);
			i += Character.charCount(cp);
			if (prev != -1) {
				pen += face.kerning(prev, cp) * scale + letterSpacing;
			}
			boolean present = face.hasGlyph(cp);
			if (!present && missingOut != null) {
				missingOut.add(cp);
			}
			Glyph g = face.glyph(cp);
			if (!g.outline().isEmpty()) {
				double gx = x + pen * cos;
				double gy = y + pen * sin;
				placed.add(new PlacedGlyph(g.key(), gx, gy, rotationDeg));
			}
			pen += g.advance() * scale;
			prev = cp;
		}
		return new GlyphRun(text, italicFace, semibold, fontSize, letterSpacing, fillRgb, haloRgb, haloWidth,
				haloOpacity, x, y, rotationDeg, false, placed);
	}

	/**
	 * Lays out text centered along a polyline at {@code centerFraction} (0..1 of arc length),
	 * automatically orienting left-to-right so glyphs read upright.
	 */
	public GlyphRun layoutAlongPolyline(
		String text, boolean italicFace, boolean semibold, double[][] polyline, double centerFraction,
		double normalOffset, double fontSize, double letterSpacing, int fillRgb, int haloRgb, double haloWidth,
		double haloOpacity, Set<Integer> missingOut) {
		if (polyline.length < 2) {
			double x = polyline.length == 1 ? polyline[0][0] : 0.0;
			double y = polyline.length == 1 ? polyline[0][1] : 0.0;
			return layoutHorizontal(text, italicFace, semibold, x, y, fontSize, letterSpacing, Align.CENTER, 0.0,
					fillRgb, haloRgb, haloWidth, haloOpacity, missingOut);
		}

		// Orient polyline left-to-right across the label span so characters are upright.
		double[][] pts = polyline;
		double[] cum = cumulativeLengths(pts);
		double totalLen = cum[cum.length - 1];
		double textWidth = measureCurvedWidth(text, italicFace, fontSize, letterSpacing);
		double midS = Math.max(0.0, Math.min(totalLen, totalLen * centerFraction));
		double startS = Math.max(0.0, Math.min(totalLen - textWidth, midS - textWidth * 0.5));
		double endS = Math.min(totalLen, startS + textWidth);

		double[] pStart = samplePolyline(pts, cum, startS);
		double[] pEnd = samplePolyline(pts, cum, endS);
		if (pEnd[0] < pStart[0]) {
			pts = reverse(pts);
			cum = cumulativeLengths(pts);
			midS = totalLen - midS;
			startS = Math.max(0.0, Math.min(totalLen - textWidth, midS - textWidth * 0.5));
		}

		// Smooth tangent/baseline window prevents glyph splay or kinks around river/road vertices.
		double smoothWin = Math.max(fontSize * 0.95, 10.0);

		Face face = face(italicFace);
		double scale = fontSize / face.unitsPerEm();
		List<PlacedGlyph> placed = new ArrayList<>(text.length());
		double pen = startS;
		int prev = -1;
		int i = 0;
		while (i < text.length()) {
			int cp = text.codePointAt(i);
			i += Character.charCount(cp);
			if (prev != -1) {
				pen += face.kerning(prev, cp) * scale + letterSpacing;
			}
			boolean present = face.hasGlyph(cp);
			if (!present && missingOut != null) {
				missingOut.add(cp);
			}
			Glyph g = face.glyph(cp);
			double adv = g.advance() * scale;
			if (cp == ' ') {
				adv *= 1.45;
			}
			if (!g.outline().isEmpty()) {
				double mid = Math.max(0.0, Math.min(totalLen, pen + adv * 0.5));
				double[] sample = sampleSmoothed(pts, cum, totalLen, mid, smoothWin);
				double deg = CartoMath.radToDeg(sample[2]);
				double cos = StrictMath.cos(sample[2]);
				double sin = StrictMath.sin(sample[2]);
				// Offset along upward normal (-sin, cos) in Y-down canvas (so negative normalOffset lifts above line),
				// and pull back half an advance along tangent to get the glyph origin.
				double gx = sample[0] - adv * 0.5 * cos - sin * normalOffset;
				double gy = sample[1] - adv * 0.5 * sin + cos * normalOffset;
				placed.add(new PlacedGlyph(g.key(), gx, gy, deg));
			}
			pen += adv;
			prev = cp;
		}
		double[] midSample = sampleSmoothed(pts, cum, totalLen, midS, smoothWin);
		return new GlyphRun(text, italicFace, semibold, fontSize, letterSpacing, fillRgb, haloRgb, haloWidth,
				haloOpacity, midSample[0], midSample[1], CartoMath.radToDeg(midSample[2]), true, placed);
	}

	private double measureCurvedWidth(String text, boolean italicFace, double fontSize, double letterSpacing) {
		if (text == null || text.isEmpty()) {
			return 0.0;
		}
		Face face = face(italicFace);
		double scale = fontSize / face.unitsPerEm();
		double total = 0.0;
		int prev = -1;
		int i = 0;
		while (i < text.length()) {
			int cp = text.codePointAt(i);
			i += Character.charCount(cp);
			if (prev != -1) {
				total += face.kerning(prev, cp) * scale + letterSpacing;
			}
			double adv = face.glyph(cp).advance() * scale;
			if (cp == ' ') {
				adv *= 1.45;
			}
			total += adv;
			prev = cp;
		}
		return total;
	}

	/**
	 * Samples a C1-smoothed baseline position and tangent across {@code [s - window, s + window]}
	 * so curved labels flow gracefully past sharp polyline elbows without splaying letters.
	 */
	private static double[] sampleSmoothed(double[][] pts, double[] cum, double totalLen, double s, double window) {
		double s0 = Math.max(0.0, s - window);
		double s1 = Math.min(totalLen, s + window);
		double[] pPrev = samplePolyline(pts, cum, s0);
		double[] pMid = samplePolyline(pts, cum, s);
		double[] pNext = samplePolyline(pts, cum, s1);
		double x = 0.25 * pPrev[0] + 0.50 * pMid[0] + 0.25 * pNext[0];
		double y = 0.25 * pPrev[1] + 0.50 * pMid[1] + 0.25 * pNext[1];
		double dx = pNext[0] - pPrev[0];
		double dy = pNext[1] - pPrev[1];
		double ang = (dx * dx + dy * dy > 1e-9) ? StrictMath.atan2(dy, dx) : pMid[2];
		return new double[] {x, y, ang};
	}

	private static double[] cumulativeLengths(double[][] pts) {
		double[] cum = new double[pts.length];
		for (int i = 1; i < pts.length; i++) {
			cum[i] = cum[i - 1] + StrictMath.hypot(pts[i][0] - pts[i - 1][0], pts[i][1] - pts[i - 1][1]);
		}
		return cum;
	}

	private static double[][] reverse(double[][] pts) {
		double[][] out = new double[pts.length][2];
		for (int i = 0; i < pts.length; i++) {
			out[i] = pts[pts.length - 1 - i];
		}
		return out;
	}

	/** Returns {@code [x, y, tangentRadians]} at arc-length {@code s} along {@code pts}. */
	private static double[] samplePolyline(double[][] pts, double[] cum, double s) {
		int idx = 0;
		while (idx < cum.length - 2 && cum[idx + 1] < s) {
			idx++;
		}
		double segLen = cum[idx + 1] - cum[idx];
		double t = segLen > 1e-9 ? (s - cum[idx]) / segLen : 0.0;
		double x = pts[idx][0] + (pts[idx + 1][0] - pts[idx][0]) * t;
		double y = pts[idx][1] + (pts[idx + 1][1] - pts[idx][1]) * t;
		double ang = StrictMath.atan2(pts[idx + 1][1] - pts[idx][1], pts[idx + 1][0] - pts[idx][0]);
		return new double[] {x, y, ang};
	}

	@SuppressWarnings("unchecked")
	private static CartoFont loadFromClasspath() {
		try (InputStream in = CartoFont.class.getClassLoader().getResourceAsStream(RESOURCE_PATH)) {
			if (in == null) {
				throw new IllegalStateException("Missing bundled font outline resource: " + RESOURCE_PATH);
			}
			String text = new String(in.readAllBytes(), StandardCharsets.UTF_8);
			Map<String, Object> root = Json.readMap(text);
			Map<String, Object> source = (Map<String, Object>) root.get("source");
			Map<String, Object> faces = (Map<String, Object>) root.get("faces");
			Face regular = parseFace(false, (Map<String, Object>) faces.get("regular"));
			Face italic = parseFace(true, (Map<String, Object>) faces.get("italic"));
			return new CartoFont(String.valueOf(source.get("family")), String.valueOf(source.get("version")),
					String.valueOf(source.get("license")), String.valueOf(source.get("copyright")), regular, italic);
		} catch (IOException e) {
			throw new IllegalStateException("Failed to load bundled font outlines: " + RESOURCE_PATH, e);
		}
	}

	@SuppressWarnings("unchecked")
	private static Face parseFace(boolean italicFace, Map<String, Object> m) {
		int upm = ((Number) m.get("units_per_em")).intValue();
		int coordScale = ((Number) m.getOrDefault("coord_scale", 1)).intValue();
		int asc = ((Number) m.get("ascender")).intValue();
		int desc = ((Number) m.get("descender")).intValue();
		int cap = ((Number) m.get("cap_height")).intValue();
		int xh = ((Number) m.get("x_height")).intValue();

		Map<String, Object> notdefMap = (Map<String, Object>) m.get("notdef");
		Glyph notdef = parseGlyph(NOTDEF_KEY, notdefMap, coordScale);

		Map<Integer, Glyph> glyphs = new LinkedHashMap<>();
		Map<String, Glyph> glyphsByKey = new LinkedHashMap<>();
		glyphsByKey.put(NOTDEF_KEY, notdef);

		Map<String, Object> rawGlyphs = (Map<String, Object>) m.get("glyphs");
		for (var entry : rawGlyphs.entrySet()) {
			int cp = entry.getKey().codePointAt(0);
			String key = "u" + Integer.toHexString(cp);
			Glyph g = parseGlyph(key, (Map<String, Object>) entry.getValue(), coordScale);
			glyphs.put(cp, g);
			glyphsByKey.put(key, g);
		}

		Map<Long, Integer> pairKerns = new LinkedHashMap<>();
		Map<String, Object> rawPairs = (Map<String, Object>) m.get("kern_pairs");
		if (rawPairs != null) {
			for (var e : rawPairs.entrySet()) {
				String pair = e.getKey();
				int left = pair.codePointAt(0);
				int right = pair.codePointAt(Character.charCount(left));
				pairKerns.put(((long) left << 32) | (right & 0xFFFFFFFFL), ((Number) e.getValue()).intValue());
			}
		}

		Map<Integer, Integer> leftClass = new LinkedHashMap<>();
		Map<Integer, Integer> rightClass = new LinkedHashMap<>();
		int[][] classMatrix = new int[0][0];
		Map<String, Object> kc = (Map<String, Object>) m.get("kern_classes");
		if (kc != null) {
			Map<String, Object> rawLeft = (Map<String, Object>) kc.get("left");
			Map<String, Object> rawRight = (Map<String, Object>) kc.get("right");
			int maxRight = -1;
			if (rawLeft != null) {
				for (var e : rawLeft.entrySet()) {
					leftClass.put(e.getKey().codePointAt(0), ((Number) e.getValue()).intValue());
				}
			}
			if (rawRight != null) {
				for (var e : rawRight.entrySet()) {
					int c = ((Number) e.getValue()).intValue();
					rightClass.put(e.getKey().codePointAt(0), c);
					if (c > maxRight) {
						maxRight = c;
					}
				}
			}
			List<List<Number>> rows = (List<List<Number>>) kc.get("rows");
			if (rows != null && maxRight >= 0) {
				classMatrix = new int[rows.size()][maxRight + 1];
				for (int r = 0; r < rows.size(); r++) {
					List<Number> sparse = rows.get(r);
					for (int j = 0; j + 1 < sparse.size(); j += 2) {
						int col = sparse.get(j).intValue();
						int val = sparse.get(j + 1).intValue();
						if (col >= 0 && col <= maxRight) {
							classMatrix[r][col] = val;
						}
					}
				}
			}
		}

		return new Face(italicFace, upm, coordScale, asc, desc, cap, xh, notdef, glyphs, glyphsByKey, pairKerns,
				leftClass, rightClass, classMatrix);
	}

	private static Glyph parseGlyph(String key, Map<String, Object> m, int coordScale) {
		int advance = ((Number) m.get("w")).intValue();
		String d = m.get("d") instanceof String s ? s : "";
		return new Glyph(key, advance, parseRelativeOutline(d, coordScale));
	}

	/**
	 * Parses the compact {@code m/l/h/v/q/t/z} Y-up em-unit outline string into a Y-down
	 * {@link PathData} (ready for SVG and raster placement).
	 */
	static PathData parseRelativeOutline(String d, int coordScale) {
		PathData.Builder b = PathData.builder();
		if (d == null || d.isEmpty()) {
			return b.build();
		}
		double inv = 1.0 / coordScale;
		int len = d.length();
		int[] pos = {0};
		char cmd = 0;
		char prevCmd = 0;
		int curX = 0;
		int curY = 0;
		int startX = 0;
		int startY = 0;
		int prevQcx = 0;
		int prevQcy = 0;

		while (pos[0] < len) {
			skipSep(d, pos);
			if (pos[0] >= len) {
				break;
			}
			char ch = d.charAt(pos[0]);
			if (isCmd(ch)) {
				cmd = ch;
				pos[0]++;
			}
			switch (cmd) {
			case 'm', 'M' -> {
				int dx = readInt(d, pos);
				int dy = readInt(d, pos);
				curX = cmd == 'm' ? curX + dx : dx;
				curY = cmd == 'm' ? curY + dy : dy;
				startX = curX;
				startY = curY;
				b.moveTo(curX * inv, -curY * inv);
				prevCmd = cmd;
				cmd = cmd == 'm' ? 'l' : 'L';
			}
			case 'l', 'L' -> {
				int dx = readInt(d, pos);
				int dy = readInt(d, pos);
				curX = cmd == 'l' ? curX + dx : dx;
				curY = cmd == 'l' ? curY + dy : dy;
				b.lineTo(curX * inv, -curY * inv);
				prevCmd = cmd;
			}
			case 'h', 'H' -> {
				int dx = readInt(d, pos);
				curX = cmd == 'h' ? curX + dx : dx;
				b.lineTo(curX * inv, -curY * inv);
				prevCmd = cmd;
			}
			case 'v', 'V' -> {
				int dy = readInt(d, pos);
				curY = cmd == 'v' ? curY + dy : dy;
				b.lineTo(curX * inv, -curY * inv);
				prevCmd = cmd;
			}
			case 'q', 'Q' -> {
				int dcx = readInt(d, pos);
				int dcy = readInt(d, pos);
				int dx = readInt(d, pos);
				int dy = readInt(d, pos);
				int cx = cmd == 'q' ? curX + dcx : dcx;
				int cy = cmd == 'q' ? curY + dcy : dcy;
				curX = cmd == 'q' ? curX + dx : dx;
				curY = cmd == 'q' ? curY + dy : dy;
				b.quadTo(cx * inv, -cy * inv, curX * inv, -curY * inv);
				prevQcx = cx;
				prevQcy = cy;
				prevCmd = cmd;
			}
			case 't', 'T' -> {
				int dx = readInt(d, pos);
				int dy = readInt(d, pos);
				boolean wasQuad = prevCmd == 'q' || prevCmd == 'Q' || prevCmd == 't' || prevCmd == 'T';
				int cx = wasQuad ? 2 * curX - prevQcx : curX;
				int cy = wasQuad ? 2 * curY - prevQcy : curY;
				curX = cmd == 't' ? curX + dx : dx;
				curY = cmd == 't' ? curY + dy : dy;
				b.quadTo(cx * inv, -cy * inv, curX * inv, -curY * inv);
				prevQcx = cx;
				prevQcy = cy;
				prevCmd = cmd;
			}
			case 'z', 'Z' -> {
				b.close();
				curX = startX;
				curY = startY;
				prevCmd = cmd;
			}
			default -> throw new IllegalStateException("Unsupported outline command '" + cmd + "' at index " + pos[0]);
			}
		}
		return b.build();
	}

	private static boolean isCmd(char c) {
		return switch (c) {
		case 'm', 'M', 'l', 'L', 'h', 'H', 'v', 'V', 'q', 'Q', 't', 'T', 'z', 'Z' -> true;
		default -> false;
		};
	}

	private static void skipSep(String s, int[] pos) {
		int len = s.length();
		while (pos[0] < len) {
			char c = s.charAt(pos[0]);
			if (c == ' ' || c == ',' || c == '\t' || c == '\n' || c == '\r') {
				pos[0]++;
			} else {
				break;
			}
		}
	}

	private static int readInt(String s, int[] pos) {
		skipSep(s, pos);
		int len = s.length();
		if (pos[0] >= len) {
			throw new IllegalStateException("Unexpected end of outline path.");
		}
		int sign = 1;
		char c = s.charAt(pos[0]);
		if (c == '-') {
			sign = -1;
			pos[0]++;
		} else if (c == '+') {
			pos[0]++;
		}
		int val = 0;
		int start = pos[0];
		while (pos[0] < len) {
			char d = s.charAt(pos[0]);
			if (d >= '0' && d <= '9') {
				val = val * 10 + (d - '0');
				pos[0]++;
			} else {
				break;
			}
		}
		if (pos[0] == start) {
			throw new IllegalStateException("Expected integer in outline path at index " + pos[0]);
		}
		return sign * val;
	}
}
