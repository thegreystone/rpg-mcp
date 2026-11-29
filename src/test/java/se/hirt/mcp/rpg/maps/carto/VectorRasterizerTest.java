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
import se.hirt.mcp.rpg.maps.PngCodec;
import se.hirt.mcp.rpg.maps.PngCodec.Raster;
import se.hirt.mcp.rpg.maps.carto.DrawingList.Fill;
import se.hirt.mcp.rpg.maps.carto.DrawingList.PathData;
import se.hirt.mcp.rpg.maps.carto.DrawingList.Stamp;
import se.hirt.mcp.rpg.maps.carto.DrawingList.Stroke;
import se.hirt.mcp.rpg.maps.carto.DrawingList.SymbolDef;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class VectorRasterizerTest {

	@Test
	void evenOddHolesHairpinStrokesDashesAndStampTransformsWork() {
		DrawingList.Builder b = new DrawingList.Builder(200, 200);
		// Background white
		b.group("bg", "BG", 0, "", new Fill(PathData.rect(0, 0, 200, 200), 0xFFFFFF));

		// Even-odd square with inner hole: (10..90) minus (30..70)
		PathData ring = PathData.builder().append(PathData.rect(10, 10, 80, 80)).append(PathData.rect(30, 30, 40, 40))
				.build();
		b.group("ring", "AREA", 0, "", new Fill(ring, 0x2060A0, 1.0, true));

		// Acute hairpin stroke: non-zero winding must fill the sharp bend solid with zero dropout hole.
		PathData hairpin = PathData.polyline(new double[][] {{120, 90}, {150, 25}, {162, 90}}, false);
		b.group("hairpin", "ROAD", 0, "", new Stroke(hairpin, 0xC02020, 1.0, 16.0));

		// Dashed line along y = 140 from x = 20 to x = 180
		PathData dashed = PathData.polyline(new double[][] {{20, 140}, {180, 140}}, false);
		b.group("dash", "TRACK", 0, "", new Stroke(dashed, 0x101010, 1.0, 6.0, new double[] {12.0, 12.0}));

		// Rotated & scaled stamp at (100, 175)
		b.symbol(new SymbolDef("bar", List.of(new Fill(PathData.rect(-10, -3, 20, 6), 0x208030, 1.0, false))));
		b.group("stamp", "PLACE", 0, "", new Stamp("bar", 100, 175, 1.5, 90.0));

		Raster r = VectorRasterizer.rasterize(b.build(), CartoFont.load(), 200);
		assertEquals(200, r.width());
		assertEquals(200, r.height());

		// Ring interior is blue, hole centre is white
		assertEquals(0xFF2060A0, pixel(r, 20, 50));
		assertEquals(0xFFFFFFFF, pixel(r, 50, 50));

		// Hairpin apex and inner overlap directly below apex must be solid red (no even-odd dropout hole)
		assertEquals(0xFFC02020, pixel(r, 150, 26));
		assertEquals(0xFFC02020, pixel(r, 150, 34));

		// Dashed line alternates dark and white
		assertEquals(0xFF101010, pixel(r, 26, 140));
		assertEquals(0xFFFFFFFF, pixel(r, 38, 140));
		assertEquals(0xFF101010, pixel(r, 50, 140));

		// Stamp rotated 90 deg and scaled 1.5x extends vertically from y=160..190 at x=100, not horizontally at x=112
		assertEquals(0xFF208030, pixel(r, 100, 164));
		assertEquals(0xFFFFFFFF, pixel(r, 112, 175));
	}

	@Test
	void translucentStrokeCompositesOnceWithoutDoubleBlendingAtJoins() {
		DrawingList.Builder b = new DrawingList.Builder(120, 120);
		b.group("bg", "BG", 0, "", new Fill(PathData.rect(0, 0, 120, 120), 0x000000));
		PathData bent = PathData.polyline(new double[][] {{20, 60}, {60, 60}, {90, 90}}, false);
		b.group("band", "SHORE", 0, "", new Stroke(bent, 0xFFFFFF, 0.5, 20.0));

		Raster r = VectorRasterizer.rasterize(b.build(), CartoFont.load(), 120);
		int midSeg = pixel(r, 40, 60) & 0xFF;
		int atJoin = pixel(r, 60, 60) & 0xFF;
		// Both the straight segment and the bend join should be ~128 (blended once at 0.5, NOT ~192)
		assertTrue(Math.abs(midSeg - 128) <= 2, "Expected ~128 at segment, got " + midSeg);
		assertEquals(midSeg, atJoin, "Join must not double-blend translucent stroke");
	}

	@Test
	void rgbAdaptivePngRoundTripsLosslesslyAndCompressesBetterThanRgba() {
		DrawingList spike = CartoSpikePlate.build(CartoFont.load(), null);
		Raster r = VectorRasterizer.rasterize(spike, CartoFont.load(), 512);

		byte[] rgba = PngCodec.encode(r);
		byte[] rgb = PngCodec.encodeRgb(r);
		assertTrue(rgb.length < rgba.length,
				"RGB adaptive PNG (" + rgb.length + ") should be smaller than unfiltered RGBA (" + rgba.length + ")");

		Raster decoded = PngCodec.decode(rgb);
		assertEquals(r.width(), decoded.width());
		assertEquals(r.height(), decoded.height());
		assertArrayEquals(r.pixels(), decoded.pixels());
	}

	private static int pixel(Raster r, int x, int y) {
		return r.pixels()[y * r.width() + x];
	}
}
