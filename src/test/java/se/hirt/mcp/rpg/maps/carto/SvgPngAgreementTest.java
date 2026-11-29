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

import com.github.weisj.jsvg.SVGDocument;
import com.github.weisj.jsvg.parser.DocumentLimits;
import com.github.weisj.jsvg.parser.LoaderContext;
import com.github.weisj.jsvg.parser.SVGLoader;
import org.junit.jupiter.api.Test;
import se.hirt.mcp.rpg.maps.PngCodec;
import se.hirt.mcp.rpg.maps.PngCodec.Raster;
import se.hirt.mcp.rpg.maps.carto.SvgWriter.TextMode;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Verifies that {@link VectorRasterizer} agrees with an independent SVG renderer (JSVG, test scope
 * only) on the Step 1.0 spike plate, and writes the spike plate deliverables to
 * {@code target/map-visual-review/spike/} for visual inspection.
 */
class SvgPngAgreementTest {

	private static final int MAX_1024_PNG_BYTES = 1_500_000;
	private static final int MAX_HARD_PNG_BYTES = 4_000_000;

	@Test
	void spikePlateSvgAndPngAgreeAndMeetByteBudget() throws Exception {
		CartoFont font = CartoFont.load();
		Set<Integer> missing = new LinkedHashSet<>();
		DrawingList plate = CartoSpikePlate.build(font, missing);
		assertTrue(missing.isEmpty(), "Missing glyphs in spike plate: " + missing);

		String svg = SvgWriter.write(plate, font, TextMode.OUTLINES);
		Raster raster1024 = VectorRasterizer.rasterize(plate, font, 1024);
		Raster raster2048 = VectorRasterizer.rasterize(plate, font, 2048);

		byte[] png1024 = PngCodec.encodeRgb(raster1024);
		byte[] png2048 = PngCodec.encodeRgb(raster2048);
		assertTrue(png1024.length <= MAX_1024_PNG_BYTES,
				"1024 px PNG exceeded 1.5 MB budget: " + png1024.length + " bytes");
		assertTrue(png2048.length <= MAX_HARD_PNG_BYTES,
				"2048 px PNG exceeded 4 MB hard cap: " + png2048.length + " bytes");

		// Independent SVG rasterization via JSVG at 1024 px
		Raster jsvg1024 = renderWithJsvg(svg, raster1024.width(), raster1024.height());

		// Write deliverables for manual visual inspection (tolerate Windows viewer file locks)
		Path outDir = Path.of("target/map-visual-review/spike");
		Files.createDirectories(outDir);
		writeReviewFile(outDir.resolve("spike.svg"), svg.getBytes(StandardCharsets.UTF_8));
		writeReviewFile(outDir.resolve("spike-1024.png"), png1024);
		writeReviewFile(outDir.resolve("spike-2048.png"), png2048);
		writeReviewFile(outDir.resolve("spike-1024-jsvg.png"), PngCodec.encodeRgb(jsvg1024));

		// Compare pixel-by-pixel between VectorRasterizer and JSVG
		DiffStats stats = compare(raster1024, jsvg1024);
		System.out.printf(
				"Spike plate agreement (1024x%d): MAE=%.2f / 255, pixels_diff_gt_24=%.3f%%, PNG 1024=%d B, 2048=%d B, SVG=%d B%n",
				raster1024.height(), stats.mae(), stats.highDiffFraction() * 100.0, png1024.length, png2048.length,
				svg.getBytes(StandardCharsets.UTF_8).length);

		assertTrue(stats.mae() < 2.5, "Mean absolute channel error vs JSVG too high: " + stats.mae());
		assertTrue(stats.highDiffFraction() < 0.025,
				"Too many pixels differ by >24/255 vs JSVG: " + (stats.highDiffFraction() * 100.0) + "%");
	}

	private static void writeReviewFile(Path path, byte[] bytes) throws Exception {
		try {
			Files.write(path, bytes);
		} catch (java.nio.file.FileSystemException locked) {
			System.out.println("Skipped overwriting locked review file " + path + ": " + locked.getMessage());
		}
	}

	static Raster renderWithJsvg(String svg, int width, int height) {
		SVGLoader loader = new SVGLoader();
		LoaderContext ctx = LoaderContext.builder()
				.documentLimits(new DocumentLimits(DocumentLimits.DEFAULT_MAX_NESTING_DEPTH,
						DocumentLimits.DEFAULT_MAX_USE_NESTING_DEPTH, 200_000))
				.build();
		SVGDocument doc = loader.load(new ByteArrayInputStream(svg.getBytes(StandardCharsets.UTF_8)), null, ctx);
		assertNotNull(doc, "JSVG failed to parse generated SVG");
		BufferedImage img = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
		Graphics2D g = img.createGraphics();
		try {
			g.setColor(Color.WHITE);
			g.fillRect(0, 0, width, height);
			g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
			g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
			var size = doc.size();
			g.scale(width / size.getWidth(), height / size.getHeight());
			doc.render(null, g);
		} finally {
			g.dispose();
		}
		int[] pixels = new int[width * height];
		img.getRGB(0, 0, width, height, pixels, 0, width);
		for (int i = 0; i < pixels.length; i++) {
			pixels[i] |= 0xFF000000;
		}
		return new Raster(width, height, pixels);
	}

	record DiffStats(double mae, double highDiffFraction) {
	}

	static DiffStats compare(Raster a, Raster b) {
		assertEquals(a.width(), b.width());
		assertEquals(a.height(), b.height());
		int n = a.pixels().length;
		long sumErr = 0;
		int highDiff = 0;
		for (int i = 0; i < n; i++) {
			int pa = a.pixels()[i];
			int pb = b.pixels()[i];
			int dr = Math.abs(((pa >>> 16) & 0xFF) - ((pb >>> 16) & 0xFF));
			int dg = Math.abs(((pa >>> 8) & 0xFF) - ((pb >>> 8) & 0xFF));
			int db = Math.abs((pa & 0xFF) - (pb & 0xFF));
			sumErr += dr + dg + db;
			if (Math.max(dr, Math.max(dg, db)) > 24) {
				highDiff++;
			}
		}
		return new DiffStats(sumErr / (3.0 * n), highDiff / (double) n);
	}
}
