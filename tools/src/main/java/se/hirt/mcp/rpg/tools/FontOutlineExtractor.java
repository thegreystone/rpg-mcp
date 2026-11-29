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
package se.hirt.mcp.rpg.tools;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.fontbox.ttf.CmapLookup;
import org.apache.fontbox.ttf.GlyphData;
import org.apache.fontbox.ttf.HorizontalMetricsTable;
import org.apache.fontbox.ttf.KerningSubtable;
import org.apache.fontbox.ttf.KerningTable;
import org.apache.fontbox.ttf.OS2WindowsMetricsTable;
import org.apache.fontbox.ttf.TTFParser;
import org.apache.fontbox.ttf.TTFTable;
import org.apache.fontbox.ttf.TrueTypeFont;
import org.apache.pdfbox.io.RandomAccessReadBufferedFile;

import java.awt.geom.GeneralPath;
import java.awt.geom.PathIterator;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * Extracts quadratic glyph outlines, metrics and kerning from the pinned EB Garamond static TTF
 * files into {@code src/main/resources/carto/serif-outlines.json} and copies the pinned
 * {@code OFL.txt} beside it.
 * <p>
 * Coordinates are stored in integer half-em units ({@code coord_scale = 2}) with Y pointing up, so
 * TrueType's implicit midpoints between consecutive off-curve points remain exact integers and the
 * curves never need flattening at build time.
 */
public final class FontOutlineExtractor {

	public static final String FAMILY = "EB Garamond";
	public static final String COMMIT = "106a4a6d377987459ae5e68673a4570f13b957fb";
	public static final String VERSION = "octaviopardo/EBGaramond12@" + COMMIT;
	public static final String REGULAR_URL = "https://raw.githubusercontent.com/octaviopardo/EBGaramond12/" + COMMIT
			+ "/fonts/ttf/EBGaramond-Regular.ttf";
	public static final String ITALIC_URL = "https://raw.githubusercontent.com/octaviopardo/EBGaramond12/" + COMMIT
			+ "/fonts/ttf/EBGaramond-Italic.ttf";
	public static final String OFL_URL = "https://raw.githubusercontent.com/octaviopardo/EBGaramond12/" + COMMIT
			+ "/OFL.txt";

	public static final String REGULAR_SHA256 = "2028dc06d3c130b4761693481436a32a8e35ed500bf58c25c53de004106125b8";
	public static final String ITALIC_SHA256 = "d4ad1d0a9390d26d6d3f176117a1d121441edb8c8632bfca52cfad084b9059cb";
	public static final String OFL_SHA256 = "058611bd968817d532cedeab6acaa055e882d365a88523df00e7917ad7a0f704";

	private static final int COORD_SCALE = 1;

	private FontOutlineExtractor() {
	}

	public static void run(Path sourceDir, Path cartoDir) throws IOException {
		Path regularPath = sourceDir.resolve("EBGaramond-Regular.ttf");
		Path italicPath = sourceDir.resolve("EBGaramond-Italic.ttf");
		Path oflPath = sourceDir.resolve("OFL.txt");

		verifyHash(regularPath, REGULAR_SHA256);
		verifyHash(italicPath, ITALIC_SHA256);
		verifyHash(oflPath, OFL_SHA256);

		String oflText = Files.readString(oflPath, StandardCharsets.UTF_8);
		List<String> copyrightLines = oflText.lines().takeWhile(l -> !l.isBlank()).map(String::trim)
				.filter(l -> l.startsWith("Copyright")).toList();
		String copyright = String.join("; ", copyrightLines);

		List<Integer> codePoints = targetCodePoints();
		Map<String, Object> regular = extractFace(regularPath, codePoints);
		Map<String, Object> italic = extractFace(italicPath, codePoints);

		Map<String, Object> source = new LinkedHashMap<>();
		source.put("family", FAMILY);
		source.put("version", VERSION);
		source.put("license", "SIL OFL 1.1");
		source.put("copyright", copyright);
		source.put("reserved_font_names", List.of());
		source.put("regular_url", REGULAR_URL);
		source.put("regular_sha256", REGULAR_SHA256);
		source.put("italic_url", ITALIC_URL);
		source.put("italic_sha256", ITALIC_SHA256);
		source.put("ofl_url", OFL_URL);
		source.put("ofl_sha256", OFL_SHA256);

		Map<String, Object> faces = new LinkedHashMap<>();
		faces.put("regular", regular);
		faces.put("italic", italic);

		Map<String, Object> root = new LinkedHashMap<>();
		root.put("format", "carto-font-1");
		root.put("source", source);
		root.put("faces", faces);

		ObjectMapper mapper = new ObjectMapper();
		Files.createDirectories(cartoDir);
		Path outJson = cartoDir.resolve("serif-outlines.json");
		byte[] bytes = mapper.writeValueAsBytes(root);
		Files.write(outJson, bytes);
		Files.writeString(cartoDir.resolve("OFL.txt"), oflText, StandardCharsets.UTF_8);

		System.out.printf("Wrote %s (%d bytes, %.1f KB) and OFL.txt%n", outJson, bytes.length, bytes.length / 1024.0);
		printFaceStats(mapper, "Regular", regular);
		printFaceStats(mapper, "Italic ", italic);
	}

	private static void printFaceStats(ObjectMapper mapper, String label, Map<String, Object> face) throws IOException {
		int glyphBytes = mapper.writeValueAsBytes(face.get("glyphs")).length;
		int kernBytes = mapper.writeValueAsBytes(face.get("kern_classes")).length
				+ mapper.writeValueAsBytes(face.get("kern_pairs")).length;
		Map<?, ?> kc = (Map<?, ?>) face.get("kern_classes");
		System.out.printf(
				"%s: %d glyphs (%d B), upm=%s, asc=%s, desc=%s, cap=%s, x=%s, kern=%s (%d B, %d left/%d right chars, %d rows)%n",
				label, ((Map<?, ?>) face.get("glyphs")).size(), glyphBytes, face.get("units_per_em"),
				face.get("ascender"), face.get("descender"), face.get("cap_height"), face.get("x_height"),
				face.get("kern_source"), kernBytes, ((Map<?, ?>) kc.get("left")).size(),
				((Map<?, ?>) kc.get("right")).size(), ((List<?>) kc.get("rows")).size());
	}

	private static List<Integer> targetCodePoints() {
		Set<Integer> cps = new LinkedHashSet<>();
		for (int cp = 0x0020; cp <= 0x007E; cp++) {
			cps.add(cp);
		}
		for (int cp = 0x00A0; cp <= 0x00FF; cp++) {
			if (cp != 0x00AD) { // skip soft hyphen
				cps.add(cp);
			}
		}
		for (int cp = 0x0100; cp <= 0x017F; cp++) {
			cps.add(cp);
		}
		// Cartographic punctuation: en-dash, em-dash, curly quotes, ellipsis
		for (int cp : new int[] {0x2013, 0x2014, 0x2018, 0x2019, 0x201C, 0x201D, 0x2026}) {
			cps.add(cp);
		}
		return List.copyOf(cps);
	}

	private static Map<String, Object> extractFace(Path ttfPath, List<Integer> codePoints) throws IOException {
		byte[] rawBytes = Files.readAllBytes(ttfPath);
		try (var raf = new RandomAccessReadBufferedFile(ttfPath.toFile());
				TrueTypeFont ttf = new TTFParser().parse(raf)) {
			int unitsPerEm = ttf.getUnitsPerEm();
			int ascender = ttf.getHorizontalHeader().getAscender();
			int descender = ttf.getHorizontalHeader().getDescender();
			OS2WindowsMetricsTable os2 = ttf.getOS2Windows();
			int capHeight = os2 != null && os2.getCapHeight() > 0 ? os2.getCapHeight()
					: (int) Math.round(ascender * 0.7);
			int xHeight = os2 != null && os2.getHeight() > 0 ? os2.getHeight() : (int) Math.round(ascender * 0.45);

			CmapLookup cmap = ttf.getUnicodeCmapLookup(true);
			HorizontalMetricsTable hmtx = ttf.getHorizontalMetrics();

			Map<Integer, String> gidToChar = new LinkedHashMap<>();
			Map<String, Object> glyphs = new LinkedHashMap<>();
			Map<String, Object> notdef = extractGlyph(ttf, hmtx, 0);

			for (int cp : codePoints) {
				int gid = cmap.getGlyphId(cp);
				if (gid <= 0) {
					continue;
				}
				String ch = Character.toString(cp);
				gidToChar.putIfAbsent(gid, ch);
				glyphs.put(ch, extractGlyph(ttf, hmtx, gid));
			}

			// Extract kerning: prefer legacy kern table if present and non-empty, otherwise parse GPOS kern feature.
			KernData kern = extractLegacyKern(ttf, gidToChar);
			String kernSource = "kern";
			if (kern.isEmpty()) {
				kern = extractGposKern(ttf, rawBytes, gidToChar);
				kernSource = kern.isEmpty() ? "none" : "GPOS";
			}

			Map<String, Object> face = new LinkedHashMap<>();
			face.put("units_per_em", unitsPerEm);
			face.put("coord_scale", COORD_SCALE);
			face.put("ascender", ascender);
			face.put("descender", descender);
			face.put("cap_height", capHeight);
			face.put("x_height", xHeight);
			face.put("kern_source", kernSource);
			face.put("notdef", notdef);
			face.put("glyphs", glyphs);
			face.put("kern_pairs", kern.pairs);
			face.put("kern_classes", kern.toClassMap());
			return face;
		}
	}

	private static Map<String, Object> extractGlyph(TrueTypeFont ttf, HorizontalMetricsTable hmtx, int gid)
			throws IOException {
		int advance = hmtx.getAdvanceWidth(gid);
		GlyphData gd = ttf.getGlyph().getGlyph(gid);
		String d = "";
		if (gd != null) {
			GeneralPath path = gd.getPath();
			d = encodePath(path);
		}
		Map<String, Object> m = new LinkedHashMap<>();
		m.put("w", advance);
		if (!d.isEmpty()) {
			m.put("d", d);
		}
		return m;
	}

	/**
	 * Encodes a FontBox TrueType {@link GeneralPath} into a compact relative {@code m/l/h/v/q/t/z}
	 * command string in integer {@code COORD_SCALE}-scaled em units (Y up). TrueType's implicit
	 * midpoints between consecutive off-curve points are exact smooth quadratics ({@code t}).
	 */
	private static String encodePath(GeneralPath path) {
		StringBuilder sb = new StringBuilder();
		float[] c = new float[6];
		PathIterator it = path.getPathIterator(null);
		char lastCmd = 0;
		int curX = 0;
		int curY = 0;
		int startX = 0;
		int startY = 0;
		int prevQcx = 0;
		int prevQcy = 0;
		while (!it.isDone()) {
			int type = it.currentSegment(c);
			switch (type) {
			case PathIterator.SEG_MOVETO -> {
				int x = sc(c[0]);
				int y = sc(c[1]);
				sb.append('m');
				appendPair(sb, x - curX, y - curY, false);
				curX = startX = x;
				curY = startY = y;
				lastCmd = 'm';
			}
			case PathIterator.SEG_LINETO -> {
				int x = sc(c[0]);
				int y = sc(c[1]);
				int dx = x - curX;
				int dy = y - curY;
				if (dx == 0 && dy == 0) {
					break;
				}
				if (dy == 0) {
					if (lastCmd != 'h') {
						sb.append('h');
					} else if (dx >= 0) {
						sb.append(' ');
					}
					sb.append(dx);
					lastCmd = 'h';
				} else if (dx == 0) {
					if (lastCmd != 'v') {
						sb.append('v');
					} else if (dy >= 0) {
						sb.append(' ');
					}
					sb.append(dy);
					lastCmd = 'v';
				} else {
					if (lastCmd != 'l') {
						sb.append('l');
					}
					appendPair(sb, dx, dy, lastCmd == 'l');
					lastCmd = 'l';
				}
				curX = x;
				curY = y;
			}
			case PathIterator.SEG_QUADTO -> {
				int cx = sc(c[0]);
				int cy = sc(c[1]);
				int x = sc(c[2]);
				int y = sc(c[3]);
				boolean smooth = (lastCmd == 'q' || lastCmd == 't') && cx == 2 * curX - prevQcx
						&& cy == 2 * curY - prevQcy;
				if (smooth) {
					if (lastCmd != 't') {
						sb.append('t');
					}
					appendPair(sb, x - curX, y - curY, lastCmd == 't');
					lastCmd = 't';
				} else {
					if (lastCmd != 'q') {
						sb.append('q');
					}
					appendPair(sb, cx - curX, cy - curY, lastCmd == 'q');
					appendPair(sb, x - curX, y - curY, true);
					lastCmd = 'q';
				}
				prevQcx = cx;
				prevQcy = cy;
				curX = x;
				curY = y;
			}
			case PathIterator.SEG_CUBICTO ->
				throw new IllegalStateException("Unexpected cubic curve in TrueType glyph.");
			case PathIterator.SEG_CLOSE -> {
				sb.append('z');
				curX = startX;
				curY = startY;
				lastCmd = 'z';
			}
			default -> throw new IllegalStateException("Unknown path segment type: " + type);
			}
			it.next();
		}
		return sb.toString();
	}

	private static void appendPair(StringBuilder sb, int dx, int dy, boolean spaceBeforePositive) {
		if (spaceBeforePositive && dx >= 0) {
			sb.append(' ');
		}
		sb.append(dx);
		if (dy >= 0) {
			sb.append(',');
		}
		sb.append(dy);
	}

	private static int sc(float v) {
		return Math.round(v * COORD_SCALE);
	}

	private static KernData extractLegacyKern(TrueTypeFont ttf, Map<Integer, String> gidToChar) throws IOException {
		KernData out = new KernData();
		KerningTable kt = ttf.getKerning();
		if (kt == null) {
			return out;
		}
		KerningSubtable sub = kt.getHorizontalKerningSubtable();
		if (sub == null) {
			return out;
		}
		List<Integer> gids = List.copyOf(gidToChar.keySet());
		for (int left : gids) {
			for (int right : gids) {
				int k = sub.getKerning(left, right);
				if (k != 0) {
					out.pairs.put(gidToChar.get(left) + gidToChar.get(right), k);
				}
			}
		}
		return out;
	}

	/**
	 * Reads OpenType GPOS {@code kern} feature (PairPos lookup type 2, formats 1 and 2, plus
	 * extension lookup type 9) directly from the raw TTF bytes, scoped to our extracted glyphs.
	 */
	private static KernData extractGposKern(TrueTypeFont ttf, byte[] raw, Map<Integer, String> gidToChar)
			throws IOException {
		KernData out = new KernData();
		TTFTable gposTable = ttf.getTableMap().get("GPOS");
		if (gposTable == null) {
			return out;
		}
		int base = (int) gposTable.getOffset();
		ByteBuffer buf = ByteBuffer.wrap(raw).order(ByteOrder.BIG_ENDIAN);
		int major = u16(buf, base);
		if (major != 1) {
			return out;
		}
		int featureListOffset = base + u16(buf, base + 6);
		int lookupListOffset = base + u16(buf, base + 8);

		// Collect lookup indices belonging to any 'kern' feature.
		Set<Integer> kernLookups = new LinkedHashSet<>();
		int featureCount = u16(buf, featureListOffset);
		for (int i = 0; i < featureCount; i++) {
			int rec = featureListOffset + 2 + i * 6;
			String tag = new String(raw, rec, 4, StandardCharsets.US_ASCII);
			if (!"kern".equals(tag)) {
				continue;
			}
			int featureOffset = featureListOffset + u16(buf, rec + 4);
			int lookupIndexCount = u16(buf, featureOffset + 2);
			for (int j = 0; j < lookupIndexCount; j++) {
				kernLookups.add(u16(buf, featureOffset + 4 + j * 2));
			}
		}
		if (kernLookups.isEmpty()) {
			return out;
		}

		// Accumulate effective pair values across subtables/lookups following OpenType semantics
		// (within one lookup, first matching subtable wins for a pair; across lookups, values sum).
		Map<Long, Integer> totalAdjustments = new LinkedHashMap<>();
		for (int lookupIdx : kernLookups) {
			int lookupOffset = lookupListOffset + u16(buf, lookupListOffset + 2 + lookupIdx * 2);
			int lookupType = u16(buf, lookupOffset);
			int subTableCount = u16(buf, lookupOffset + 4);
			Map<Long, Integer> lookupPairs = new LinkedHashMap<>();
			for (int s = 0; s < subTableCount; s++) {
				int subOffset = lookupOffset + u16(buf, lookupOffset + 6 + s * 2);
				int effectiveType = lookupType;
				if (effectiveType == 9) {
					int extFormat = u16(buf, subOffset);
					if (extFormat != 1) {
						continue;
					}
					effectiveType = u16(buf, subOffset + 2);
					subOffset = subOffset + buf.getInt(subOffset + 4);
				}
				if (effectiveType == 2) {
					parsePairPosSubtable(buf, subOffset, gidToChar.keySet(), lookupPairs);
				}
			}
			for (var entry : lookupPairs.entrySet()) {
				totalAdjustments.merge(entry.getKey(), entry.getValue(), Integer::sum);
			}
		}

		// Compress into compact left/right equivalence classes + exception pairs.
		// Group left glyphs by their identical right-adjustment maps, and right glyphs symmetrically.
		Map<Integer, Map<Integer, Integer>> byLeft = new TreeMap<>();
		for (var entry : totalAdjustments.entrySet()) {
			int val = entry.getValue();
			if (val == 0) {
				continue;
			}
			int left = (int) (entry.getKey() >>> 32);
			int right = (int) (entry.getKey() & 0xFFFFFFFFL);
			byLeft.computeIfAbsent(left, k -> new TreeMap<>()).put(right, val);
		}
		if (byLeft.isEmpty()) {
			return out;
		}

		// Deduplicate right columns first, then left rows, for a tiny lossless class matrix.
		Map<Integer, Map<Integer, Integer>> byRight = new TreeMap<>();
		for (var le : byLeft.entrySet()) {
			for (var re : le.getValue().entrySet()) {
				byRight.computeIfAbsent(re.getKey(), k -> new TreeMap<>()).put(le.getKey(), re.getValue());
			}
		}

		Map<Map<Integer, Integer>, Integer> rightSignatureToClass = new LinkedHashMap<>();
		Map<Integer, Integer> rightGidToClass = new LinkedHashMap<>();
		for (var re : byRight.entrySet()) {
			int cls = rightSignatureToClass.computeIfAbsent(re.getValue(), k -> rightSignatureToClass.size());
			rightGidToClass.put(re.getKey(), cls);
		}

		Map<Map<Integer, Integer>, Integer> leftSignatureToClass = new LinkedHashMap<>();
		Map<Integer, Integer> leftGidToClass = new LinkedHashMap<>();
		List<Map<Integer, Integer>> leftClassRows = new ArrayList<>();
		for (var le : byLeft.entrySet()) {
			Map<Integer, Integer> compactRow = new TreeMap<>();
			for (var re : le.getValue().entrySet()) {
				compactRow.put(rightGidToClass.get(re.getKey()), re.getValue());
			}
			Integer existing = leftSignatureToClass.get(compactRow);
			if (existing == null) {
				int cls = leftClassRows.size();
				leftSignatureToClass.put(compactRow, cls);
				leftClassRows.add(compactRow);
				leftGidToClass.put(le.getKey(), cls);
			} else {
				leftGidToClass.put(le.getKey(), existing);
			}
		}

		for (var e : leftGidToClass.entrySet()) {
			out.leftClass.put(gidToChar.get(e.getKey()), e.getValue());
		}
		for (var e : rightGidToClass.entrySet()) {
			out.rightClass.put(gidToChar.get(e.getKey()), e.getValue());
		}
		for (Map<Integer, Integer> row : leftClassRows) {
			List<Integer> sparse = new ArrayList<>(row.size() * 2);
			for (var cell : row.entrySet()) {
				sparse.add(cell.getKey());
				sparse.add(cell.getValue());
			}
			out.rows.add(sparse);
		}
		return out;
	}

	private static void parsePairPosSubtable(
		ByteBuffer buf, int subOffset, Set<Integer> wantedGids, Map<Long, Integer> lookupPairs) {
		int format = u16(buf, subOffset);
		int coverageOffset = subOffset + u16(buf, subOffset + 2);
		int valueFormat1 = u16(buf, subOffset + 4);
		int valueFormat2 = u16(buf, subOffset + 6);
		int vr1Bytes = valueRecordSize(valueFormat1);
		int vr2Bytes = valueRecordSize(valueFormat2);
		int xAdv1Offset = xAdvanceOffset(valueFormat1);
		if (xAdv1Offset < 0) {
			return;
		}
		Map<Integer, Integer> coverage = readCoverage(buf, coverageOffset);
		if (format == 1) {
			int pairSetCount = u16(buf, subOffset + 8);
			for (var covEntry : coverage.entrySet()) {
				int leftGid = covEntry.getKey();
				int covIndex = covEntry.getValue();
				if (!wantedGids.contains(leftGid) || covIndex >= pairSetCount) {
					continue;
				}
				int pairSetOffset = subOffset + u16(buf, subOffset + 10 + covIndex * 2);
				int pairValueCount = u16(buf, pairSetOffset);
				int stride = 2 + vr1Bytes + vr2Bytes;
				for (int p = 0; p < pairValueCount; p++) {
					int rec = pairSetOffset + 2 + p * stride;
					int rightGid = u16(buf, rec);
					if (!wantedGids.contains(rightGid)) {
						continue;
					}
					int xAdv = s16(buf, rec + 2 + xAdv1Offset);
					long pairKey = ((long) leftGid << 32) | (rightGid & 0xFFFFFFFFL);
					lookupPairs.putIfAbsent(pairKey, xAdv);
				}
			}
		} else if (format == 2) {
			int classDef1Offset = subOffset + u16(buf, subOffset + 8);
			int classDef2Offset = subOffset + u16(buf, subOffset + 10);
			int class1Count = u16(buf, subOffset + 12);
			int class2Count = u16(buf, subOffset + 14);
			Map<Integer, Integer> classDef1 = readClassDef(buf, classDef1Offset, wantedGids);
			Map<Integer, Integer> classDef2 = readClassDef(buf, classDef2Offset, wantedGids);
			int recordSize = vr1Bytes + vr2Bytes;
			int arrayBase = subOffset + 16;
			for (int leftGid : wantedGids) {
				if (!coverage.containsKey(leftGid)) {
					continue;
				}
				int c1 = classDef1.getOrDefault(leftGid, 0);
				if (c1 >= class1Count) {
					continue;
				}
				for (int rightGid : wantedGids) {
					int c2 = classDef2.getOrDefault(rightGid, 0);
					if (c2 >= class2Count) {
						continue;
					}
					int rec = arrayBase + (c1 * class2Count + c2) * recordSize;
					int xAdv = s16(buf, rec + xAdv1Offset);
					if (xAdv != 0) {
						long pairKey = ((long) leftGid << 32) | (rightGid & 0xFFFFFFFFL);
						lookupPairs.putIfAbsent(pairKey, xAdv);
					}
				}
			}
		}
	}

	private static Map<Integer, Integer> readCoverage(ByteBuffer buf, int offset) {
		Map<Integer, Integer> map = new LinkedHashMap<>();
		int format = u16(buf, offset);
		if (format == 1) {
			int count = u16(buf, offset + 2);
			for (int i = 0; i < count; i++) {
				map.put(u16(buf, offset + 4 + i * 2), i);
			}
		} else if (format == 2) {
			int rangeCount = u16(buf, offset + 2);
			for (int i = 0; i < rangeCount; i++) {
				int rec = offset + 4 + i * 6;
				int startGid = u16(buf, rec);
				int endGid = u16(buf, rec + 2);
				int startIdx = u16(buf, rec + 4);
				for (int g = startGid; g <= endGid; g++) {
					map.put(g, startIdx + (g - startGid));
				}
			}
		}
		return map;
	}

	private static Map<Integer, Integer> readClassDef(ByteBuffer buf, int offset, Set<Integer> wantedGids) {
		Map<Integer, Integer> map = new LinkedHashMap<>();
		int format = u16(buf, offset);
		if (format == 1) {
			int startGid = u16(buf, offset + 2);
			int count = u16(buf, offset + 4);
			for (int i = 0; i < count; i++) {
				int gid = startGid + i;
				if (wantedGids.contains(gid)) {
					map.put(gid, u16(buf, offset + 6 + i * 2));
				}
			}
		} else if (format == 2) {
			int rangeCount = u16(buf, offset + 2);
			for (int i = 0; i < rangeCount; i++) {
				int rec = offset + 4 + i * 6;
				int startGid = u16(buf, rec);
				int endGid = u16(buf, rec + 2);
				int cls = u16(buf, rec + 4);
				for (int g = startGid; g <= endGid; g++) {
					if (wantedGids.contains(g)) {
						map.put(g, cls);
					}
				}
			}
		}
		return map;
	}

	private static int valueRecordSize(int valueFormat) {
		return Integer.bitCount(valueFormat & 0xFF) * 2;
	}

	private static int xAdvanceOffset(int valueFormat) {
		if ((valueFormat & 0x0004) == 0) {
			return -1;
		}
		int offset = 0;
		if ((valueFormat & 0x0001) != 0) {
			offset += 2;
		}
		if ((valueFormat & 0x0002) != 0) {
			offset += 2;
		}
		return offset;
	}

	private static int u16(ByteBuffer buf, int offset) {
		return buf.getShort(offset) & 0xFFFF;
	}

	private static int s16(ByteBuffer buf, int offset) {
		return buf.getShort(offset);
	}

	private static void verifyHash(Path path, String expectedSha256) throws IOException {
		if (!Files.exists(path)) {
			throw new IllegalArgumentException("Missing pinned font input: " + path);
		}
		String actual = sha256(Files.readAllBytes(path));
		if (!expectedSha256.equalsIgnoreCase(actual)) {
			throw new IllegalStateException(
					"SHA-256 mismatch for " + path.getFileName() + ": expected " + expectedSha256 + ", got " + actual);
		}
	}

	private static String sha256(byte[] bytes) {
		try {
			return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
		} catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException(e);
		}
	}

	private static final class KernData {
		final Map<String, Integer> pairs = new LinkedHashMap<>();
		final Map<String, Integer> leftClass = new LinkedHashMap<>();
		final Map<String, Integer> rightClass = new LinkedHashMap<>();
		final List<List<Integer>> rows = new ArrayList<>();

		boolean isEmpty() {
			return pairs.isEmpty() && rows.isEmpty();
		}

		Map<String, Object> toClassMap() {
			Map<String, Object> m = new LinkedHashMap<>();
			m.put("left", leftClass);
			m.put("right", rightClass);
			m.put("rows", rows);
			return m;
		}
	}
}
