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

/**
 * Deterministic hashing and locale-free numeric formatting for the vector cartography pipeline.
 * <p>
 * Every transcendental function in {@code maps.carto} uses {@link StrictMath}, every hash uses a
 * fixed 64-bit SplitMix64 integer mix, and every SVG number is formatted via integer arithmetic so
 * output bytes are identical across platforms and locales.
 */
public final class CartoMath {

	private static final char[] HEX = "0123456789abcdef".toCharArray();

	private CartoMath() {
	}

	/** SplitMix64 finalizer. */
	public static long mix64(long z) {
		z = (z ^ (z >>> 30)) * 0xbf58476d1ce4e5b9L;
		z = (z ^ (z >>> 27)) * 0x94d049bb133111ebL;
		return z ^ (z >>> 31);
	}

	/** Deterministic 64-bit hash over an integer tuple. */
	public static long hashLongs(long ... values) {
		long h = 0x9e3779b97f4a7c15L;
		for (long v : values) {
			h = mix64(h ^ (v + 0x9e3779b97f4a7c15L + (h << 6) + (h >>> 2)));
		}
		return mix64(h);
	}

	/** Deterministic 64-bit hash of an ASCII/UTF-16 string (independent of String.hashCode). */
	public static long hashString(String s) {
		long h = 0x517cc1b727220a95L;
		if (s != null) {
			for (int i = 0; i < s.length(); i++) {
				h = mix64(h ^ (s.charAt(i) + 0x9e3779b97f4a7c15L));
			}
		}
		return mix64(h);
	}

	/** Maps any 64-bit hash to a deterministic uniform double in {@code [0, 1)}. */
	public static double unitDouble(long hash) {
		return (hash >>> 11) * (1.0 / (1L << 53));
	}

	/** Formats a number to at most 1 decimal place using integer arithmetic (no locale). */
	public static String fmt1(double v) {
		return fmtFixed(v, 10, 1);
	}

	/** Formats a number to at most 2 decimal places using integer arithmetic (no locale). */
	public static String fmt2(double v) {
		return fmtFixed(v, 100, 2);
	}

	/** Formats a number to at most 4 decimal places using integer arithmetic (no locale). */
	public static String fmt4(double v) {
		return fmtFixed(v, 10000, 4);
	}

	private static String fmtFixed(double v, long scale, int decimals) {
		if (!Double.isFinite(v)) {
			return "0";
		}
		long scaled = Math.round(v * scale);
		if (scaled == 0) {
			return "0";
		}
		StringBuilder sb = new StringBuilder(16);
		if (scaled < 0) {
			sb.append('-');
			scaled = -scaled;
		}
		long whole = scaled / scale;
		long frac = scaled % scale;
		sb.append(whole);
		if (frac != 0) {
			sb.append('.');
			String f = Long.toString(frac);
			for (int i = f.length(); i < decimals; i++) {
				sb.append('0');
			}
			int end = f.length();
			while (end > 0 && f.charAt(end - 1) == '0') {
				end--;
			}
			sb.append(f, 0, end);
		}
		return sb.toString();
	}

	/** Formats a 24-bit RGB colour as {@code #rrggbb}. */
	public static String hexColor(int rgb) {
		char[] out = new char[7];
		out[0] = '#';
		out[1] = HEX[(rgb >>> 20) & 0xF];
		out[2] = HEX[(rgb >>> 16) & 0xF];
		out[3] = HEX[(rgb >>> 12) & 0xF];
		out[4] = HEX[(rgb >>> 8) & 0xF];
		out[5] = HEX[(rgb >>> 4) & 0xF];
		out[6] = HEX[rgb & 0xF];
		return new String(out);
	}

	public static double degToRad(double degrees) {
		return degrees * (Math.PI / 180.0);
	}

	public static double radToDeg(double radians) {
		return radians * (180.0 / Math.PI);
	}
}
