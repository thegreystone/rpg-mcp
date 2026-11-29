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
import se.hirt.mcp.rpg.maps.carto.SvgWriter.TextMode;

import java.util.LinkedHashSet;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

class SvgWriterTest {

	@Test
	void outlinesModeHasNoTextTagsKeepsMetadataDefinesGlyphsOnceAndIsDeterministic() {
		CartoFont font = CartoFont.load();
		Set<Integer> missing = new LinkedHashSet<>();
		DrawingList plate = CartoSpikePlate.build(font, missing);
		assertTrue(missing.isEmpty(), "Spike plate should have zero missing glyphs: " + missing);

		String svg1 = SvgWriter.write(plate, font, TextMode.OUTLINES);
		String svg2 = SvgWriter.write(plate, font, TextMode.OUTLINES);
		assertEquals(svg1, svg2, "Repeated SVG writes must be byte-identical");

		assertFalse(svg1.contains("<text"), "OUTLINES mode must contain zero <text> elements");
		assertTrue(svg1.contains("<title>The Western Marches</title>"));
		assertTrue(svg1.contains("<desc>Rendering Spike · atlas-1 · vector-1</desc>"));
		assertTrue(svg1.contains("aria-label=\"Port Haven\""));
		assertTrue(svg1.contains("<title>River Avel</title>"));
		assertTrue(svg1.contains("data-key=\"port-haven\" data-kind=\"CITY\" data-rank=\"1\""));

		// Every glyph def id appears exactly once and uses quadratic curves (Q)
		Matcher m = Pattern.compile("id=\"(g-[ri]-[^\"]+)\"").matcher(svg1);
		Set<String> seen = new LinkedHashSet<>();
		while (m.find()) {
			assertTrue(seen.add(m.group(1)), "Duplicate glyph def: " + m.group(1));
		}
		assertTrue(seen.size() > 40, "Expected many unique glyph defs, got " + seen.size());
		assertTrue(svg1.contains("Q"), "Glyph outlines must keep quadratic curves");

		// LIVE_TEXT emits selectable <text> elements
		String live = SvgWriter.write(plate, font, TextMode.LIVE_TEXT);
		assertTrue(live.contains("<text "), "LIVE_TEXT mode should emit <text> elements");
	}
}
