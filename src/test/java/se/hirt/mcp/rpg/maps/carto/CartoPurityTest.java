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

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Guards the GraalVM native-image and cross-platform determinism contracts:
 * <ul>
 * <li>No {@code java.awt} or {@code javax.imageio} anywhere under {@code src/main/java}.</li>
 * <li>No {@code java.util.Random} or non-strict transcendental {@code Math.*} calls under
 * {@code se.hirt.mcp.rpg.maps.carto}.</li>
 * </ul>
 */
class CartoPurityTest {

	private static final Pattern FORBIDDEN_AWT = Pattern.compile("\\b(java\\.awt|javax\\.imageio)\\b");
	private static final Pattern FORBIDDEN_RANDOM = Pattern
			.compile("\\bjava\\.util\\.Random\\b|\\bnew\\s+Random\\s*\\(");
	private static final Pattern FORBIDDEN_NONSTRICT_MATH = Pattern.compile(
			"(?<!Strict)Math\\.(sin|cos|tan|asin|acos|atan|atan2|pow|exp|log|log10|hypot|toRadians|toDegrees)\\s*\\(");
	private static final Pattern FORBIDDEN_UNORDERED_COLLECTION = Pattern
			.compile("\\b(Map|Set)\\.(copyOf|of)\\s*\\(|\\bnew\\s+Hash(Map|Set)\\s*[<(]");

	@Test
	void srcMainHasNoAwtOrImageIoAndCartoUsesStrictDeterministicMath() throws Exception {
		Path srcMain = Path.of("src/main/java");
		assertTrue(Files.isDirectory(srcMain), "Expected src/main/java");

		List<String> violations = new ArrayList<>();
		try (Stream<Path> files = Files.walk(srcMain)) {
			for (Path p : files.filter(f -> f.toString().endsWith(".java")).toList()) {
				String code = stripComments(Files.readString(p, StandardCharsets.UTF_8));
				String rel = srcMain.relativize(p).toString().replace('\\', '/');
				if (FORBIDDEN_AWT.matcher(code).find()) {
					violations.add(rel + ": forbidden java.awt/javax.imageio reference");
				}
				if (rel.startsWith("se/hirt/mcp/rpg/maps/carto/")) {
					if (FORBIDDEN_RANDOM.matcher(code).find()) {
						violations.add(rel + ": forbidden java.util.Random in maps.carto");
					}
					var m = FORBIDDEN_NONSTRICT_MATH.matcher(code);
					if (m.find()) {
						violations.add(rel + ": use StrictMath." + m.group(1) + " instead of Math." + m.group(1));
					}
					var u = FORBIDDEN_UNORDERED_COLLECTION.matcher(code);
					if (u.find()) {
						violations.add(rel + ": avoid unordered/salt-randomized collection '" + u.group().trim()
								+ "' in maps.carto (use LinkedHashMap/TreeMap/LinkedHashSet/TreeSet)");
					}
				}
			}
		}
		assertTrue(violations.isEmpty(), "Carto purity violations:\n" + String.join("\n", violations));
	}

	@Test
	void noticeAndOflResourcesAreAvailableOnClasspath() throws Exception {
		ClassLoader cl = CartoFont.class.getClassLoader();
		try (var notice = cl.getResourceAsStream("NOTICE"); var ofl = cl.getResourceAsStream("carto/OFL.txt")) {
			assertNotNull(notice, "Root NOTICE must be packaged on classpath");
			assertNotNull(ofl, "carto/OFL.txt must be packaged on classpath");
			String noticeText = new String(notice.readAllBytes(), StandardCharsets.UTF_8);
			String oflText = new String(ofl.readAllBytes(), StandardCharsets.UTF_8);
			assertTrue(noticeText.contains("EB Garamond"), "NOTICE must attribute EB Garamond");
			assertTrue(noticeText.contains("SIL Open Font License"), "NOTICE must mention SIL OFL 1.1");
			assertTrue(oflText.contains("SIL OPEN FONT LICENSE Version 1.1"), "OFL.txt must contain full OFL 1.1 text");
		}
	}

	private static String stripComments(String src) {
		String noBlock = src.replaceAll("/\\*(?s:.*?)\\*/", " ");
		return noBlock.replaceAll("//[^\\n]*", " ");
	}
}
