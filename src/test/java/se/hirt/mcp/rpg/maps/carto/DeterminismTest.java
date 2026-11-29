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
import se.hirt.mcp.rpg.Engine;
import se.hirt.mcp.rpg.maps.PngCodec.Raster;
import se.hirt.mcp.rpg.maps.carto.CartoChecker.ResolvedSheet;
import se.hirt.mcp.rpg.maps.carto.SvgWriter.TextMode;
import se.hirt.mcp.rpg.protocol.Json;
import se.hirt.mcp.rpg.protocol.Ref;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashSet;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.*;
import static se.hirt.mcp.rpg.TestCampaigns.*;

/**
 * Verifies deterministic byte-for-byte SVG and decoded raster pixel SHA-256 repeatability across
 * repeated renders against frozen golden hashes in
 * {@code src/test/resources/carto/golden.properties} for both Phase 1 (spike, coastal, greyfall)
 * and Phase 2 (dunmore, manor, harbour) plates.
 */
class DeterminismTest {

	@Test
	void spikeCoastalAndGreyfallRendersAreBitForBitDeterministic() throws Exception {
		CartoFont font = Cartographer.sharedFont();
		Properties golden = loadGoldenIfPresent();

		// 1. Spike plate
		DrawingList sp1 = CartoSpikePlate.build(font, new LinkedHashSet<>());
		DrawingList sp2 = CartoSpikePlate.build(font, new LinkedHashSet<>());
		assertDeterministic("spike", sp1, sp2, font, golden);

		// 2. Coastal plate
		try (Engine e1 = engine(tempDb("det-coastal-1")); Engine e2 = engine(tempDb("det-coastal-2"))) {
			String c1 = committedCampaign(e1);
			e1.sessions().bootstrap(op(), c1, null);
			String s1 = CoastalPlateTest.buildSaltwindMarches(e1, c1);

			String c2 = committedCampaign(e2);
			e2.sessions().bootstrap(op(), c2, null);
			String s2 = CoastalPlateTest.buildSaltwindMarches(e2, c2);

			DrawingList dl1 = renderDrawingList(e1, s1, font);
			DrawingList dl2 = renderDrawingList(e2, s2, font);
			assertDeterministic("coastal", dl1, dl2, font, golden);
		}

		// 3. Greyfall country
		try (Engine e1 = engine(tempDb("det-greyfall-1")); Engine e2 = engine(tempDb("det-greyfall-2"))) {
			String c1 = committedCampaign(e1);
			e1.sessions().bootstrap(op(), c1, null);
			String s1 = WorldMapRenderTest.loadGreyfallCountryFixture(e1, c1);

			String c2 = committedCampaign(e2);
			e2.sessions().bootstrap(op(), c2, null);
			String s2 = WorldMapRenderTest.loadGreyfallCountryFixture(e2, c2);

			DrawingList dl1 = renderDrawingList(e1, s1, font);
			DrawingList dl2 = renderDrawingList(e2, s2, font);
			assertDeterministic("greyfall", dl1, dl2, font, golden);
		}
	}

	@Test
	void phase2SettlementAndSitePlatesAreBitForBitDeterministic() throws Exception {
		CartoFont font = Cartographer.sharedFont();
		Properties golden = loadGoldenIfPresent();

		// 4. Dunmore settlement
		try (Engine e1 = engine(tempDb("det-dunmore-1")); Engine e2 = engine(tempDb("det-dunmore-2"))) {
			String c1 = committedCampaign(e1);
			e1.sessions().bootstrap(op(), c1, null);
			String s1 = WorldMapSettlementTest.loadProtoFixture(e1, c1, "docs/examples/proto/dunmore.json", "Dunmore",
					"SETTLEMENT", 12);

			String c2 = committedCampaign(e2);
			e2.sessions().bootstrap(op(), c2, null);
			String s2 = WorldMapSettlementTest.loadProtoFixture(e2, c2, "docs/examples/proto/dunmore.json", "Dunmore",
					"SETTLEMENT", 12);

			assertDeterministic("dunmore", renderDrawingList(e1, s1, font), renderDrawingList(e2, s2, font), font,
					golden);
		}

		// 5. Greyfall Manor site
		try (Engine e1 = engine(tempDb("det-manor-1")); Engine e2 = engine(tempDb("det-manor-2"))) {
			String c1 = committedCampaign(e1);
			e1.sessions().bootstrap(op(), c1, null);
			String s1 = WorldMapSettlementTest.loadProtoFixture(e1, c1, "docs/examples/proto/greyfall-manor.json",
					"Greyfall Manor", "SITE", 12);

			String c2 = committedCampaign(e2);
			e2.sessions().bootstrap(op(), c2, null);
			String s2 = WorldMapSettlementTest.loadProtoFixture(e2, c2, "docs/examples/proto/greyfall-manor.json",
					"Greyfall Manor", "SITE", 12);

			assertDeterministic("manor", renderDrawingList(e1, s1, font), renderDrawingList(e2, s2, font), font,
					golden);
		}

		// 6. Saltwind Harbour walled river-mouth port
		try (Engine e1 = engine(tempDb("det-harbour-1")); Engine e2 = engine(tempDb("det-harbour-2"))) {
			String c1 = committedCampaign(e1);
			e1.sessions().bootstrap(op(), c1, null);
			String s1 = WorldMapSettlementTest.buildSaltwindHarbour(e1, c1);

			String c2 = committedCampaign(e2);
			e2.sessions().bootstrap(op(), c2, null);
			String s2 = WorldMapSettlementTest.buildSaltwindHarbour(e2, c2);

			assertDeterministic("harbour", renderDrawingList(e1, s1, font), renderDrawingList(e2, s2, font), font,
					golden);
		}
	}

	private static DrawingList renderDrawingList(Engine engine, String sheetRef, CartoFont font) {
		long sid = Ref.id(sheetRef, Ref.SHEET);
		ResolvedSheet rs = engine.db().read(tx -> CartoChecker.resolve(tx, tx.get("world_sheet", sid)));
		return Cartographer.render(rs, "PLAYER", null, null, font).drawingList();
	}

	private static void assertDeterministic(
		String name, DrawingList dl1, DrawingList dl2, CartoFont font, Properties golden) {
		String svg1 = SvgWriter.write(dl1, font, TextMode.OUTLINES);
		String svg2 = SvgWriter.write(dl2, font, TextMode.OUTLINES);
		String svgHash1 = Json.hashBytes(svg1.getBytes(StandardCharsets.UTF_8));
		String svgHash2 = Json.hashBytes(svg2.getBytes(StandardCharsets.UTF_8));
		assertEquals(svgHash1, svgHash2, name + " SVG hash is non-deterministic");

		Raster r1 = VectorRasterizer.rasterize(dl1, font, 1024);
		Raster r2 = VectorRasterizer.rasterize(dl2, font, 1024);
		String pixHash1 = rasterHash(r1);
		String pixHash2 = rasterHash(r2);
		assertEquals(pixHash1, pixHash2, name + " raster pixel hash is non-deterministic");

		System.out.printf("Determinism [%s]: svg_sha256=%s raster_sha256=%s%n", name, svgHash1, pixHash1);

		String expectedSvg = golden.getProperty(name + ".svg_sha256");
		if (expectedSvg != null && !expectedSvg.isBlank()) {
			assertEquals(expectedSvg.trim(), svgHash1, name + " SVG deviated from frozen golden hash");
		}
		String expectedPix = golden.getProperty(name + ".raster_sha256");
		if (expectedPix != null && !expectedPix.isBlank()) {
			assertEquals(expectedPix.trim(), pixHash1, name + " raster deviated from frozen golden hash");
		}
	}

	private static String rasterHash(Raster r) {
		byte[] bytes = new byte[r.pixels().length * 4];
		for (int i = 0; i < r.pixels().length; i++) {
			int px = r.pixels()[i];
			bytes[i * 4] = (byte) (px >>> 24);
			bytes[i * 4 + 1] = (byte) (px >>> 16);
			bytes[i * 4 + 2] = (byte) (px >>> 8);
			bytes[i * 4 + 3] = (byte) px;
		}
		return Json.hashBytes(bytes);
	}

	private static Properties loadGoldenIfPresent() throws Exception {
		Properties p = new Properties();
		try (InputStream in = DeterminismTest.class.getClassLoader().getResourceAsStream("carto/golden.properties")) {
			if (in != null) {
				p.load(in);
			}
		}
		return p;
	}
}
