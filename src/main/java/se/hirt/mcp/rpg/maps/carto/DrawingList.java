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

import se.hirt.mcp.rpg.maps.PngCodec;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Immutable scene graph consumed identically by {@link SvgWriter} and {@link VectorRasterizer}.
 * <p>
 * Holds exactly four primitives ({@link Fill}, {@link Stroke}, {@link Stamp}, {@link GlyphRun}) in
 * reference pixels on a canvas whose long side is {@value #REFERENCE_LONG_SIDE}. No filters,
 * gradients, blurs or clipping paths exist in this representation.
 */
public record DrawingList(double width, double height, String title, String subtitle, String rendererVersion,
		String styleVersion, Map<String, SymbolDef> symbols, List<ElementGroup> groups) {

	public static final double REFERENCE_LONG_SIDE = 1024.0;
	public static final String RENDERER_VERSION = "vector-1";
	public static final String STYLE_VERSION = "atlas-1";

	public DrawingList {
		if (!(width > 0) || !(height > 0)) {
			throw new IllegalArgumentException("Canvas dimensions must be positive.");
		}
		symbols = Collections.unmodifiableMap(new LinkedHashMap<>(symbols));
		groups = List.copyOf(groups);
	}

	/** A reusable symbol built strictly from {@link Fill} and {@link Stroke} primitives. */
	public record SymbolDef(String id, List<Primitive> primitives) {
		public SymbolDef {
			Objects.requireNonNull(id, "id");
			for (Primitive p : primitives) {
				if (!(p instanceof Fill) && !(p instanceof Stroke)) {
					throw new IllegalArgumentException("Symbol primitives must be Fill or Stroke only.");
				}
			}
			primitives = List.copyOf(primitives);
		}
	}

	/** Primitives belonging to one semantic sheet element, carrying metadata for SVG groups. */
	public record ElementGroup(String elementKey, String kind, int rank, String title, List<Primitive> primitives) {
		public ElementGroup {
			primitives = List.copyOf(primitives);
		}
	}

	/** The complete set of vector drawing primitives. */
	public sealed interface Primitive permits Fill, Stroke, Stamp, GlyphRun, ClipGroup, TextureFill {
	}

	/**
	 * Clips all nested primitives strictly to the union of {@code clipRects}
	 * ({@code [x0, y0, x1, y1]} in reference canvas pixels). Used by tactical maps for partially
	 * observed props.
	 */
	public record ClipGroup(List<double[]> clipRects, List<Primitive> primitives) implements Primitive {
		public ClipGroup {
			List<double[]> copied = new ArrayList<>(clipRects.size());
			for (double[] r : clipRects) {
				copied.add(Arrays.copyOf(r, 4));
			}
			clipRects = Collections.unmodifiableList(copied);
			primitives = List.copyOf(primitives);
		}
	}

	/**
	 * World-anchored repeating raster texture fill for user-imported custom PNG floor assets
	 * ({@code asset:N}).
	 */
	public record TextureFill(PathData path, PngCodec.Raster tile, double originX, double originY, double repeatRefPx,
			boolean evenOdd) implements Primitive {
	}

	/** Filled path (multi-ring holes supported via even-odd when {@code evenOdd} is true). */
	public record Fill(PathData path, int rgb, double opacity, boolean evenOdd) implements Primitive {
		public Fill(PathData path, int rgb, double opacity) {
			this(path, rgb, opacity, true);
		}

		public Fill(PathData path, int rgb) {
			this(path, rgb, 1.0, true);
		}
	}

	/** Stroked path, always with round caps and round joins. */
	public record Stroke(PathData path, int rgb, double opacity, double width, double[] dashes) implements Primitive {
		public Stroke {
			dashes = dashes == null || dashes.length == 0 ? null : Arrays.copyOf(dashes, dashes.length);
		}

		public Stroke(PathData path, int rgb, double width) {
			this(path, rgb, 1.0, width, null);
		}

		public Stroke(PathData path, int rgb, double opacity, double width) {
			this(path, rgb, opacity, width, null);
		}

		@Override
		public boolean equals(Object o) {
			if (this == o) {
				return true;
			}
			if (!(o instanceof Stroke other)) {
				return false;
			}
			return rgb == other.rgb && Double.compare(opacity, other.opacity) == 0
					&& Double.compare(width, other.width) == 0 && Objects.equals(path, other.path)
					&& Arrays.equals(dashes, other.dashes);
		}

		@Override
		public int hashCode() {
			int h = Objects.hash(path, rgb, opacity, width);
			return 31 * h + Arrays.hashCode(dashes);
		}
	}

	/** Placement of a reusable {@link SymbolDef} in reference pixels. */
	public record Stamp(String symbolId, double x, double y, double scale, double rotationDeg) implements Primitive {
		public Stamp(String symbolId, double x, double y) {
			this(symbolId, x, y, 1.0, 0.0);
		}
	}

	/** One positioned glyph inside a {@link GlyphRun}. */
	public record PlacedGlyph(String glyphKey, double x, double y, double rotationDeg) {
	}

	/**
	 * Positioned text run. Both writers draw the halo for the whole run beneath the fills so
	 * kerned/italic glyphs never paint halo over neighbouring glyphs.
	 */
	public record GlyphRun(String text, boolean italic, boolean semibold, double fontSize, double letterSpacing,
			int fillRgb, int haloRgb, double haloWidth, double haloOpacity, double anchorX, double anchorY,
			double runRotationDeg, boolean curved, List<PlacedGlyph> glyphs) implements Primitive {
		public GlyphRun {
			Objects.requireNonNull(text, "text");
			glyphs = List.copyOf(glyphs);
		}
	}

	/**
	 * Compact immutable path holding Move, Line, Quadratic Bezier and Close commands.
	 */
	public static final class PathData {
		public static final byte MOVE = 0;
		public static final byte LINE = 1;
		public static final byte QUAD = 2;
		public static final byte CLOSE = 3;

		private final byte[] ops;
		private final double[] coords;

		private PathData(byte[] ops, double[] coords) {
			this.ops = ops;
			this.coords = coords;
		}

		public int opCount() {
			return ops.length;
		}

		public byte op(int index) {
			return ops[index];
		}

		public double coord(int index) {
			return coords[index];
		}

		public boolean isEmpty() {
			return ops.length == 0;
		}

		public static Builder builder() {
			return new Builder();
		}

		public static PathData rect(double x, double y, double w, double h) {
			return builder().moveTo(x, y).lineTo(x + w, y).lineTo(x + w, y + h).lineTo(x, y + h).close().build();
		}

		/** Rounded rectangle built strictly from lines and quadratic corners. */
		public static PathData roundedRect(double x, double y, double w, double h, double r) {
			double rr = Math.min(r, Math.min(w, h) * 0.5);
			if (rr <= 0) {
				return rect(x, y, w, h);
			}
			return builder().moveTo(x + rr, y).lineTo(x + w - rr, y).quadTo(x + w, y, x + w, y + rr)
					.lineTo(x + w, y + h - rr).quadTo(x + w, y + h, x + w - rr, y + h).lineTo(x + rr, y + h)
					.quadTo(x, y + h, x, y + h - rr).lineTo(x, y + rr).quadTo(x, y, x + rr, y).close().build();
		}

		/** Circle approximated with 8 quadratic Bezier segments (radial error < 0.002 * r). */
		public static PathData circle(double cx, double cy, double r) {
			return ellipse(cx, cy, r, r);
		}

		/** Axis-aligned ellipse built with 8 quadratic Bezier segments. */
		public static PathData ellipse(double cx, double cy, double rx, double ry) {
			// Exact 8-segment quadratic Bezier approximation: tan(pi/8) = sqrt(2) - 1.
			double k = Math.sqrt(2.0) - 1.0;
			double s = Math.sqrt(0.5);
			Builder b = builder();
			b.moveTo(cx + rx, cy);
			b.quadTo(cx + rx, cy + ry * k, cx + rx * s, cy + ry * s);
			b.quadTo(cx + rx * k, cy + ry, cx, cy + ry);
			b.quadTo(cx - rx * k, cy + ry, cx - rx * s, cy + ry * s);
			b.quadTo(cx - rx, cy + ry * k, cx - rx, cy);
			b.quadTo(cx - rx, cy - ry * k, cx - rx * s, cy - ry * s);
			b.quadTo(cx - rx * k, cy - ry, cx, cy - ry);
			b.quadTo(cx + rx * k, cy - ry, cx + rx * s, cy - ry * s);
			b.quadTo(cx + rx, cy - ry * k, cx + rx, cy);
			return b.close().build();
		}

		public static PathData polyline(double[][] points, boolean closed) {
			Builder b = builder();
			if (points.length > 0) {
				b.moveTo(points[0][0], points[0][1]);
				for (int i = 1; i < points.length; i++) {
					b.lineTo(points[i][0], points[i][1]);
				}
				if (closed) {
					b.close();
				}
			}
			return b.build();
		}

		/** Transforms every coordinate by translate(tx, ty) * rotate(deg) * scale(s). */
		public PathData transformed(double tx, double ty, double scale, double rotationDeg) {
			if (tx == 0 && ty == 0 && scale == 1.0 && rotationDeg == 0.0) {
				return this;
			}
			double rad = CartoMath.degToRad(rotationDeg);
			double cos = rotationDeg == 0.0 ? 1.0 : StrictMath.cos(rad);
			double sin = rotationDeg == 0.0 ? 0.0 : StrictMath.sin(rad);
			double[] out = new double[coords.length];
			for (int i = 0; i < coords.length; i += 2) {
				double x = coords[i] * scale;
				double y = coords[i + 1] * scale;
				out[i] = tx + x * cos - y * sin;
				out[i + 1] = ty + x * sin + y * cos;
			}
			return new PathData(ops, out);
		}

		@Override
		public boolean equals(Object o) {
			if (this == o) {
				return true;
			}
			if (!(o instanceof PathData other)) {
				return false;
			}
			return Arrays.equals(ops, other.ops) && Arrays.equals(coords, other.coords);
		}

		@Override
		public int hashCode() {
			return 31 * Arrays.hashCode(ops) + Arrays.hashCode(coords);
		}

		public static final class Builder {
			private byte[] ops = new byte[16];
			private int opLen = 0;
			private double[] coords = new double[32];
			private int coordLen = 0;

			public Builder moveTo(double x, double y) {
				addOp(MOVE);
				addCoords(x, y);
				return this;
			}

			public Builder lineTo(double x, double y) {
				addOp(LINE);
				addCoords(x, y);
				return this;
			}

			public Builder quadTo(double cx, double cy, double x, double y) {
				addOp(QUAD);
				addCoords(cx, cy);
				addCoords(x, y);
				return this;
			}

			public Builder close() {
				addOp(CLOSE);
				return this;
			}

			public Builder append(PathData other) {
				for (int i = 0, ci = 0; i < other.ops.length; i++) {
					byte op = other.ops[i];
					switch (op) {
					case MOVE -> {
						moveTo(other.coords[ci], other.coords[ci + 1]);
						ci += 2;
					}
					case LINE -> {
						lineTo(other.coords[ci], other.coords[ci + 1]);
						ci += 2;
					}
					case QUAD -> {
						quadTo(other.coords[ci], other.coords[ci + 1], other.coords[ci + 2], other.coords[ci + 3]);
						ci += 4;
					}
					case CLOSE -> close();
					default -> throw new IllegalStateException("Unknown op: " + op);
					}
				}
				return this;
			}

			public PathData build() {
				return new PathData(Arrays.copyOf(ops, opLen), Arrays.copyOf(coords, coordLen));
			}

			private void addOp(byte op) {
				if (opLen == ops.length) {
					ops = Arrays.copyOf(ops, ops.length * 2);
				}
				ops[opLen++] = op;
			}

			private void addCoords(double x, double y) {
				if (coordLen + 2 > coords.length) {
					coords = Arrays.copyOf(coords, Math.max(coords.length * 2, coordLen + 2));
				}
				coords[coordLen++] = x;
				coords[coordLen++] = y;
			}
		}
	}

	/** Convenience builder for assembling a {@link DrawingList}. */
	public static final class Builder {
		private final double width;
		private final double height;
		private String title = "";
		private String subtitle = "";
		private String rendererVersion = RENDERER_VERSION;
		private String styleVersion = STYLE_VERSION;
		private final Map<String, SymbolDef> symbols = new LinkedHashMap<>();
		private final List<ElementGroup> groups = new ArrayList<>();

		public Builder(double width, double height) {
			this.width = width;
			this.height = height;
		}

		public Builder title(String title, String subtitle) {
			this.title = title == null ? "" : title;
			this.subtitle = subtitle == null ? "" : subtitle;
			return this;
		}

		public Builder versions(String rendererVersion, String styleVersion) {
			this.rendererVersion = rendererVersion;
			this.styleVersion = styleVersion;
			return this;
		}

		public Builder symbol(SymbolDef symbol) {
			symbols.put(symbol.id(), symbol);
			return this;
		}

		public Builder group(String elementKey, String kind, int rank, String title, List<Primitive> primitives) {
			if (!primitives.isEmpty()) {
				groups.add(new ElementGroup(elementKey, kind, rank, title, primitives));
			}
			return this;
		}

		public Builder group(String elementKey, String kind, int rank, String title, Primitive ... primitives) {
			return group(elementKey, kind, rank, title, List.of(primitives));
		}

		public DrawingList build() {
			return new DrawingList(width, height, title, subtitle, rendererVersion, styleVersion, symbols, groups);
		}
	}
}
