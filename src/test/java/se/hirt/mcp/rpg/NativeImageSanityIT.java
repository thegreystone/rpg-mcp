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
package se.hirt.mcp.rpg;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import se.hirt.mcp.rpg.protocol.Json;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Sanity test for the native image binary: starts the executable against a temporary data
 * directory, performs the MCP handshake over STDIO, lists tools, loads modular protocol guides, and
 * calls session:STATE (which exercises SQLite, migrations and the seed import inside the native
 * image).
 * <p>
 * Skipped unless {@code native.image.path} is set, e.g.
 * {@code mvn test-compile failsafe:integration-test failsafe:verify -Dnative.image.path=target/<binary>.exe}.
 */
class NativeImageSanityIT {

	@Test
	@EnabledIfSystemProperty(named = "native.image.path", matches = ".+")
	void nativeBinaryRespondsToMcp() throws Exception {
		Path binary = Path.of(System.getProperty("native.image.path"));
		assertTrue(Files.exists(binary), "Native binary not found at: " + binary);
		Path dataDir = Files.createTempDirectory("rpg-mcp-native-it");

		ProcessBuilder pb = new ProcessBuilder(binary.toAbsolutePath().toString(),
				"-Drpg.data-dir=" + dataDir.toAbsolutePath(),
				"-Dquarkus.log.file.path=" + dataDir.resolve("native.log"), "-Dquarkus.mcp.server.stdio.enabled=true");
		pb.redirectErrorStream(false);
		Process process = pb.start();
		try {
			OutputStream stdin = process.getOutputStream();
			InputStream stdout = process.getInputStream();

			send(stdin, "{\"method\":\"initialize\",\"params\":{\"protocolVersion\":\"2025-11-25\",\"capabilities\":{},"
					+ "\"clientInfo\":{\"name\":\"sanity-test\",\"version\":\"1.0\"}},\"jsonrpc\":\"2.0\",\"id\":0}");
			String init = readResponse(stdout, 15_000);
			assertNotNull(init, "No initialize response");
			assertTrue(init.contains("rpg-mcp-server"), init);

			send(stdin, "{\"method\":\"notifications/initialized\",\"jsonrpc\":\"2.0\"}");
			send(stdin, "{\"method\":\"tools/list\",\"params\":{},\"jsonrpc\":\"2.0\",\"id\":1}");
			String tools = readResponse(stdout, 15_000);
			assertNotNull(tools, "No tools/list response");
			assertTrue(tools.contains("\"session\""), tools);
			assertTrue(tools.contains("\"campaign_setup\""), tools);
			assertTrue(tools.contains("\"render_map\""), tools);
			assertTrue(tools.contains("\"world_map\""), tools);
			assertTrue(tools.contains("\"patrols\""), tools);
			assertTrue(tools.contains("\"character\""), tools);
			assertTrue(tools.contains("\"restore_checkpoint\""), tools);
			assertTrue(tools.contains("\"complete_campaign\""), tools);
			Map<String, Object> toolsResult = cast(Json.readMap(tools).get("result"));
			assertTrue(!toolsResult.containsKey("nextCursor"),
					"Desktop hosts must discover the complete tool surface on the first page");
			List<?> toolDefs = (List<?>) toolsResult.get("tools");
			assertTrue(toolDefs.size() == 25, "Expected 25 consolidated tools, got " + toolDefs.size());
			for (Object definition : toolDefs) {
				var tool = cast(definition);
				for (var parameter : cast(cast(tool.get("inputSchema")).get("properties")).entrySet())
					assertTrue(!String.valueOf(cast(parameter.getValue()).getOrDefault("description", "")).isBlank(),
							tool.get("name") + ": " + parameter.getKey() + " needs usable parameter documentation");
			}

			send(stdin,
					"{\"method\":\"tools/call\",\"params\":{\"name\":\"session\",\"arguments\":{\"action\":\"STATE\"}},\"jsonrpc\":\"2.0\",\"id\":2}");
			String state = readResponse(stdout, 20_000);
			assertNotNull(state, "No session:STATE response");
			assertTrue(state.contains("CAMPAIGN_SELECTION"), state);
			assertTrue(state.contains("srd5e:5.2.1"), state);

			// Exercise modular protocol guide resources packaged inside the native image.
			Map<String, Object> coreGuide = call(stdin, stdout, 20, "get_instructions", Map.of());
			assertTrue("CORE".equals(coreGuide.get("topic")), coreGuide.toString());
			assertTrue(String.valueOf(coreGuide.get("guide")).contains("engine owns the truth"), coreGuide.toString());
			Map<String, Object> mapsGuide = call(stdin, stdout, 21, "get_instructions", Map.of("topic", "MAPS"));
			assertTrue("MAPS".equals(mapsGuide.get("topic")), mapsGuide.toString());
			assertTrue(String.valueOf(mapsGuide.get("guide")).contains("Final graphics & mood pass"),
					mapsGuide.toString());
			Map<String, Object> allGuide = call(stdin, stdout, 22, "get_instructions", Map.of("topic", "ALL"));
			assertTrue("ALL".equals(allGuide.get("topic")), allGuide.toString());
			assertTrue(String.valueOf(allGuide.get("guide")).contains("Audited GM Overrides"), allGuide.toString());

			// Exercise the actual MCP image/text contract and renderer in the native executable.
			Map<String, Object> created = call(stdin, stdout, 3, "session", Map.of("action", "CREATE", "operation_id",
					"native-map-campaign", "params", Map.of("title", "Native map playtest")));
			String campaign = (String) created.get("campaign");
			Map<String, Object> control = call(stdin, stdout, 32, "character",
					Map.of("action", "TACTICAL_CONTROL", "operation_id", "native-companion-control", "campaign",
							campaign, "params", Map.of("controller", "PLAYER", "scope", "UNTIL_RELEASED")));
			assertTrue("UNTIL_RELEASED".equals(control.get("scope")), control.toString());
			Path texture = dataDir.resolve("native-floor.png");
			Files.write(texture, se.hirt.mcp.rpg.maps.PngCodec.encode(new se.hirt.mcp.rpg.maps.PngCodec.Raster(2, 2,
					new int[] {0xff999988, 0xff777766, 0xff777766, 0xff999988})));
			Map<String, Object> imported = call(stdin, stdout, 30, "map_preparation",
					Map.of("action", "IMPORT_ASSET", "operation_id", "native-map-texture", "campaign", campaign,
							"params", Map.of("source_path", texture.toString(), "repeat_ft", 5)));
			String asset = (String) cast(imported.get("asset")).get("ref");
			Files.delete(texture);
			Map<String, Object> proposal = Map.of("name", "Native two-room fixture", "room_count", 2, "geometry",
					Map.of("bounds_ft", List.of(0, 0, 40, 20)), "rooms",
					List.of(Map.of("key", "hall", "rect_ft", List.of(0, 0, 20, 20), "material", asset), Map.of("key",
							"vault", "polygon_ft",
							List.of(List.of(20, 0), List.of(40, 0), List.of(40, 20), List.of(20, 20)), "holes_ft",
							List.of(List.of(List.of(30, 10), List.of(35, 10), List.of(35, 15), List.of(30, 15))))),
					"connections",
					List.of(Map.of("key", "door", "from", "hall", "to", "vault", "from_ft", List.of(20, 5), "to_ft",
							List.of(20, 10)),
							Map.of("key", "second-door", "from", "hall", "to", "vault", "from_ft", List.of(20, 15),
									"to_ft", List.of(20, 20))),
					"actors",
					List.of(Map.of("key", "lookout", "room", "hall", "creature_ref", "Bandit", "x_ft", 5, "y_ft", 5)));
			Map<String, Object> draft = call(stdin, stdout, 4, "map_preparation",
					Map.of("action", "BEGIN", "operation_id", "native-map-draft", "campaign", campaign, "params",
							Map.of("kind", "SCENE", "proposal", proposal)));
			Map<String, Object> published = call(stdin, stdout, 5, "map_preparation",
					Map.of("action", "PUBLISH", "operation_id", "native-map-publish", "campaign", campaign, "params",
							Map.of("preparation", draft.get("preparation"))));
			String map = (String) published.get("map_ref");
			Map<String, Object> geometryContext = call(stdin, stdout, 33, "map_play", Map.of("action", "CONTEXT",
					"campaign", campaign, "params", Map.of("reference", map, "audience", "GM")));
			Map<String, Object> corrected = call(stdin, stdout, 34, "map_play", Map.of("action", "CORRECT_GEOMETRY",
					"operation_id", "native-door-correction", "campaign", campaign, "params",
					Map.of("map", map, "expected_revision", geometryContext.get("map_revision"), "patch",
							Map.of("doors",
									List.of(Map.of("key", "door", "from_ft", List.of(20, 0), "to_ft", List.of(20, 5)))),
							"reason", "Correct the office doorway to the southern grid cell without republishing.")));
			assertTrue(Boolean.TRUE.equals(corrected.get("corrected")), corrected.toString());
			assertTrue(map.equals(corrected.get("map")), corrected.toString());
			String lookout = (String) cast(published.get("references")).get("actor:lookout");
			Map<String, Object> preview = call(stdin, stdout, 31, "map_play",
					Map.of("action", "PREVIEW_ACTION", "campaign", campaign, "params",
							Map.of("map", map, "character", lookout, "x_ft", 10, "y_ft", 5, "audience", "GM")));
			assertTrue("FOUND".equals(preview.get("status")), preview.toString());
			assertTrue(((Number) preview.get("cost_ft")).doubleValue() == 5, preview.toString());
			Map<String, Object> arguments = Map.of("campaign", campaign, "map", map, "audience", "GM", "options",
					Map.of("max_pixels", 128));
			send(stdin, Json.write(Map.of("method", "tools/call", "params",
					Map.of("name", "render_map", "arguments", arguments), "jsonrpc", "2.0", "id", 6)));
			Map<String, Object> response = Json.readMap(readResponse(stdout, 20000));
			Map<String, Object> rendered = cast(response.get("result"));
			assertTrue(!Boolean.TRUE.equals(rendered.get("isError")), response.toString());
			List<?> content = (List<?>) rendered.get("content");
			assertTrue(content.stream().anyMatch(v -> "text".equals(cast(v).get("type"))),
					"Text alternative is mandatory");
			Map<String, Object> png = content.stream().map(NativeImageSanityIT::cast)
					.filter(v -> "image".equals(v.get("type"))).findFirst().orElseThrow();
			byte[] bytes = java.util.Base64.getDecoder().decode((String) png.get("data"));
			assertTrue(bytes.length > 8 && bytes[0] == (byte) 137 && bytes[1] == 80,
					"Native tool must return actual PNG content");
			Path evidence = Path.of("target/map-playtests/06-native-map.png");
			Files.createDirectories(evidence.getParent());
			Files.write(evidence, bytes);
			var textOnly = new java.util.LinkedHashMap<>(arguments);
			textOnly.put("include_image", false);
			Map<String, Object> text = call(stdin, stdout, 7, "render_map", textOnly);
			assertTrue(String.valueOf(text.get("text")).contains("north is up"), text.toString());

			process.destroyForcibly();
			process.waitFor();
			process = pb.start();
			stdin = process.getOutputStream();
			stdout = process.getInputStream();
			send(stdin,
					Json.write(Map.of(
							"method", "initialize", "params", Map.of("protocolVersion", "2025-11-25", "capabilities",
									Map.of(), "clientInfo", Map.of("name", "reload-test", "version", "1.0")),
							"jsonrpc", "2.0", "id", 0)));
			assertNotNull(readResponse(stdout, 15000), "No initialize response after native restart");
			send(stdin, "{\"method\":\"notifications/initialized\",\"jsonrpc\":\"2.0\"}");
			Map<String, Object> reloaded = call(stdin, stdout, 8, "render_map", textOnly);
			assertTrue(text.get("text").equals(reloaded.get("text")), reloaded.toString());
			Map<String, Object> party = call(stdin, stdout, 9, "character",
					Map.of("action", "PARTY", "campaign", campaign));
			assertTrue(Json.write(party.get("tactical_control")).contains("UNTIL_RELEASED"), party.toString());

			// Exercise Phase 1 vector world_map end-to-end inside the native image:
			// SCHEMA, SHEET, PUT, CHECK, DESCRIBE, render_map(sheet:N), and @ResourceTemplate SVG,
			// confirming bit-for-bit identical SVG & PNG output and bundled font/license packaging.
			Map<String, Object> schema = call(stdin, stdout, 40, "world_map", Map.of("action", "SCHEMA"));
			assertTrue(Json.write(schema).contains("FOREST"), schema.toString());

			String regionRef = (String) cast(published.get("references")).get("site");
			assertNotNull(regionRef, "Expected site location reference from published fixture");
			Map<String, Object> sheetAck = call(stdin, stdout, 42, "world_map", Map.of("action", "SHEET",
					"operation_id", "native-sheet-create", "campaign", campaign, "params",
					Map.of("location_ref", regionRef, "scale", "COUNTRY", "unit", "MILE", "origin", "Native Vale",
							"extent", Map.of("west", -20, "east", 20, "south", -15, "north", 15), "title",
							Map.of("text", "Native Vale", "position", "TOP_RIGHT"), "status", "LIVE")));
			String sheetRef = (String) sheetAck.get("sheet");
			call(stdin, stdout, 43, "world_map", Map.of("action", "PUT", "operation_id", "native-sheet-put", "campaign",
					campaign, "params",
					Map.of("sheet", sheetRef, "elements", List.of(
							Map.of("key", "vale-town", "kind", "TOWN", "name", "Valeton", "at", List.of(0, 0), "origin",
									"ESTABLISHED"),
							Map.of("key", "vale-wood", "kind", "FOREST", "name", "Greenwood", "origin", "INVENTED",
									"blob", Map.of("center", List.of(-8, 3), "size", List.of(12, 8))),
							Map.of("key", "vale-altar", "kind", "LANDMARK", "name", "Altar of Dawn", "icon", "ALTAR",
									"at", List.of(-8, 3), "origin", "ESTABLISHED")))));
			Map<String, Object> checkAck = call(stdin, stdout, 44, "world_map",
					Map.of("action", "CHECK", "campaign", campaign, "params", Map.of("sheet", sheetRef)));
			assertTrue(((Number) checkAck.get("warn_count")).intValue() == 0, checkAck.toString());
			Map<String, Object> descAck = call(stdin, stdout, 45, "world_map",
					Map.of("action", "DESCRIBE", "campaign", campaign, "params", Map.of("sheet", sheetRef)));
			assertTrue(String.valueOf(descAck.get("prose")).contains("Valeton"), descAck.toString());

			send(stdin,
					Json.write(Map.of("method", "tools/call", "params",
							Map.of("name", "render_map", "arguments", Map.of("campaign", campaign, "map", sheetRef,
									"audience", "PLAYER", "options", Map.of("format", "BOTH", "width_px", 512))),
							"jsonrpc", "2.0", "id", 46)));
			Map<String, Object> sheetRenderResp = Json.readMap(readResponse(stdout, 20000));
			Map<String, Object> sheetRendered = cast(sheetRenderResp.get("result"));
			assertTrue(!Boolean.TRUE.equals(sheetRendered.get("isError")), sheetRenderResp.toString());
			List<?> sheetContent = (List<?>) sheetRendered.get("content");
			Map<String, Object> sheetTextWrap = cast(
					Json.readMap((String) cast(sheetContent.getFirst()).get("text")).get("result"));
			Map<String, Object> sheetPngPart = sheetContent.stream().map(NativeImageSanityIT::cast)
					.filter(v -> "image".equals(v.get("type"))).findFirst().orElseThrow();
			byte[] sheetPngBytes = java.util.Base64.getDecoder().decode((String) sheetPngPart.get("data"));
			assertTrue(sheetPngBytes.length > 8 && sheetPngBytes[0] == (byte) 137 && sheetPngBytes[1] == 80,
					"Native world_map render must return valid PNG");
			String svgUri = (String) cast(sheetTextWrap.get("svg")).get("uri");
			assertNotNull(svgUri, "Default sheet render must include MCP SVG resource URI");
			String exportedSvg = Files.readString(Path.of((String) cast(sheetTextWrap.get("svg")).get("path")),
					StandardCharsets.UTF_8);

			// Read live SVG via @ResourceTemplate and verify byte-identical match with exported file
			send(stdin, Json.write(
					Map.of("method", "resources/read", "params", Map.of("uri", svgUri), "jsonrpc", "2.0", "id", 47)));
			String resLine = readResponse(stdout, 20000);
			assertNotNull(resLine, "No resources/read response for " + svgUri);
			Map<String, Object> resResp = Json.readMap(resLine);
			List<?> resContents = (List<?>) cast(resResp.get("result")).get("contents");
			String resourceSvg = (String) cast(resContents.getFirst()).get("text");
			assertTrue(exportedSvg.equals(resourceSvg), "Resource template SVG diverged from exported file SVG");
			assertTrue(resourceSvg.contains("Valeton") && resourceSvg.contains("s-icon-altar")
					&& !resourceSvg.contains("<text"), "Expected outlined SVG with labels and altar symbol");

			// Verify native SVG determinism against the JVM engine reading the exact same SQLite DB
			try (Engine jvmEngine = new Engine(dataDir.resolve("rpg.db"), null, "native-it")) {
				String jvmSvg = jvmEngine.worldMaps().renderSheetSvgResource(campaign, sheetRef, "player");
				assertTrue(
						Json.hashBytes(jvmSvg.getBytes(StandardCharsets.UTF_8))
								.equals(Json.hashBytes(resourceSvg.getBytes(StandardCharsets.UTF_8))),
						"Native sheet SVG hash diverged from JVM");
				var jvmRender = jvmEngine.worldMaps().renderSheet(campaign, sheetRef, "PLAYER", null,
						Map.of("format", "PNG", "width_px", 512), true);
				assertTrue(Json.hashBytes(jvmRender.png()).equals(Json.hashBytes(sheetPngBytes)),
						"Native sheet PNG hash diverged from JVM");
			}
		} finally {
			process.destroyForcibly();
			process.waitFor();
		}
	}

	private static Map<String, Object> call(
		OutputStream stdin, InputStream stdout, int id, String tool, Map<String, Object> arguments) throws Exception {
		send(stdin, Json.write(Map.of("method", "tools/call", "params", Map.of("name", tool, "arguments", arguments),
				"jsonrpc", "2.0", "id", id)));
		String line = readResponse(stdout, 20000);
		assertNotNull(line, "No response to " + tool);
		Map<String, Object> response = Json.readMap(line);
		Map<String, Object> result = cast(response.get("result"));
		assertTrue(!Boolean.TRUE.equals(result.get("isError")), tool + ": " + line);
		Map<String, Object> text = cast(((List<?>) result.get("content")).getFirst());
		return cast(Json.readMap((String) text.get("text")).get("result"));
	}

	@SuppressWarnings("unchecked")
	private static Map<String, Object> cast(Object value) {
		return (Map<String, Object>) value;
	}

	private static void send(OutputStream stdin, String json) throws Exception {
		stdin.write((json + "\n").getBytes(StandardCharsets.UTF_8));
		stdin.flush();
	}

	private static String readResponse(InputStream stdout, long timeoutMs) throws Exception {
		long deadline = System.currentTimeMillis() + timeoutMs;
		StringBuilder sb = new StringBuilder();
		while (System.currentTimeMillis() < deadline) {
			if (stdout.available() > 0) {
				int b = stdout.read();
				if (b == -1) {
					break;
				}
				if (b == '\n') {
					String line = sb.toString().trim();
					if (!line.isEmpty()) {
						return line;
					}
					sb.setLength(0);
				} else {
					sb.append((char) b);
				}
			} else {
				Thread.sleep(50);
			}
		}
		String remaining = sb.toString().trim();
		return remaining.isEmpty() ? null : remaining;
	}
}
