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

import org.junit.jupiter.api.Test;
import se.hirt.mcp.rpg.maps.carto.CartoFont.Align;
import se.hirt.mcp.rpg.maps.carto.DrawingList.GlyphRun;

import java.util.LinkedHashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class CartoFontTest {

	@Test
	void loadsBundledFontMetricsCoverageAndGposKerning() {
		CartoFont font = CartoFont.load();
		assertEquals("EB Garamond", font.family());
		assertEquals("SIL OFL 1.1", font.license());
		assertTrue(font.copyright().contains("EB Garamond Project Authors"), font.copyright());

		assertEquals(1000, font.regular().unitsPerEm());
		assertTrue(font.regular().ascender() > 500);
		assertTrue(font.regular().descender() < 0);
		assertTrue(font.regular().capHeight() > 500);
		assertTrue(font.regular().xHeight() > 300);

		// Basic Latin, Latin-1 Supplement, Latin Extended-A, and cartographic punctuation
		for (int cp : new int[] {'A', 'z', '0', 'é', 'Ø', 'Å', 'Ł', 'Ž', '–', '—', '·', '’', '‘', '“', '”'}) {
			assertTrue(font.regular().hasGlyph(cp), "Regular missing U+" + Integer.toHexString(cp));
			assertTrue(font.italic().hasGlyph(cp), "Italic missing U+" + Integer.toHexString(cp));
		}

		// GPOS kerning extracted for both Regular and Italic (classic tightening pairs)
		int regAv = font.regular().kerning('A', 'V');
		int regTo = font.regular().kerning('T', 'o');
		int italVa = font.italic().kerning('V', 'A');
		int italTo = font.italic().kerning('T', 'o');
		assertTrue(regAv < 0, "Expected negative regular AV kerning, got " + regAv);
		assertTrue(regTo < 0, "Expected negative regular To kerning, got " + regTo);
		assertTrue(italVa < 0, "Expected negative italic VA kerning, got " + italVa);
		assertTrue(italTo < 0, "Expected negative italic To kerning, got " + italTo);

		// Kerning actually tightens measured width vs sum of individual advances
		double pairWidth = font.measureWidth("AV", false, 20.0, 0.0);
		double sumWidth = font.measureWidth("A", false, 20.0, 0.0) + font.measureWidth("V", false, 20.0, 0.0);
		assertTrue(pairWidth < sumWidth - 0.1, "Kerning should narrow AV: " + pairWidth + " vs " + sumWidth);
	}

	@Test
	void laysOutAlongCurveUprightAndReportsMissingGlyphs() {
		CartoFont font = CartoFont.load();
		Set<Integer> missing = new LinkedHashSet<>();

		// Polyline drawn right-to-left: layoutAlongPolyline must flip it so text still reads left-to-right.
		double[][] rtlCurve = {{400, 200}, {320, 185}, {240, 195}, {160, 210}};
		GlyphRun curved = font.layoutAlongPolyline("River Avel", true, false, rtlCurve, 0.5, -6.0, 12.0, 0.4, 0x1D5573,
				0xFAF6EB, 2.4, 0.85, missing);
		assertTrue(missing.isEmpty());
		assertTrue(curved.curved());
		assertEquals(9, curved.glyphs().size()); // 10 chars minus space
		assertTrue(curved.glyphs().getFirst().x() < curved.glyphs().getLast().x(),
				"Curved label should read left-to-right even on right-to-left polyline");
		for (var pg : curved.glyphs()) {
			assertTrue(Math.abs(pg.rotationDeg()) < 90.0, "Glyph should stay upright: " + pg.rotationDeg());
		}

		// Missing glyph falls back to .notdef and records code point for GLYPH_MISSING.
		GlyphRun withMissing = font.layoutHorizontal("A\u2603B", false, false, 100, 100, 14.0, 0.0, Align.LEFT, 0.0,
				0x000000, 0, 0.0, 0.0, missing);
		assertEquals(Set.of(0x2603), missing);
		assertEquals(3, withMissing.glyphs().size());
		assertEquals(CartoFont.NOTDEF_KEY, withMissing.glyphs().get(1).glyphKey());
	}
}
