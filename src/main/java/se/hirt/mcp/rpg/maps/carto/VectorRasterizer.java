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

import se.hirt.mcp.rpg.maps.PngCodec.Raster;
import se.hirt.mcp.rpg.maps.carto.CartoFont.Face;
import se.hirt.mcp.rpg.maps.carto.CartoFont.Glyph;
import se.hirt.mcp.rpg.maps.carto.DrawingList.ClipGroup;
import se.hirt.mcp.rpg.maps.carto.DrawingList.ElementGroup;
import se.hirt.mcp.rpg.maps.carto.DrawingList.Fill;
import se.hirt.mcp.rpg.maps.carto.DrawingList.GlyphRun;
import se.hirt.mcp.rpg.maps.carto.DrawingList.PathData;
import se.hirt.mcp.rpg.maps.carto.DrawingList.PlacedGlyph;
import se.hirt.mcp.rpg.maps.carto.DrawingList.Primitive;
import se.hirt.mcp.rpg.maps.carto.DrawingList.Stamp;
import se.hirt.mcp.rpg.maps.carto.DrawingList.Stroke;
import se.hirt.mcp.rpg.maps.carto.DrawingList.SymbolDef;
import se.hirt.mcp.rpg.maps.carto.DrawingList.TextureFill;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Pure-Java scanline vector rasterizer with 4×4 subpixel coverage accumulation (no full-screen
 * supersampled buffer, no {@code java.awt} or {@code javax.imageio}).
 * <p>
 * {@link Fill} paths honour their {@code evenOdd} flag (supporting multi-ring holes).
 * {@link Stroke} paths are expanded to oriented segment rectangles plus round cap/join disks and
 * filled with non-zero winding in one coverage pass so acute hairpin bends never punch holes and
 * translucent strokes composite once. Compositing is performed in sRGB to match SVG viewers.
 */
public final class VectorRasterizer {

	public static final int DEFAULT_LONG_SIDE = 1024;
	public static final int MAX_LONG_SIDE = 2048;

	private static final double FLATTEN_TOLERANCE_PX = 0.1;
	private static final int MAX_SUBDIV_DEPTH = 10;
	private static final int SUBPIXELS = 4;

	private VectorRasterizer() {
	}

	/**
	 * Renders {@code list} at a raster size whose long side is {@code longSidePx} (up to
	 * {@value #MAX_LONG_SIDE}).
	 */
	public static Raster rasterize(DrawingList list, CartoFont font, int longSidePx) {
		if (longSidePx < 16 || longSidePx > MAX_LONG_SIDE) {
			throw new IllegalArgumentException("width_px must be between 16 and " + MAX_LONG_SIDE + ".");
		}
		double longRef = Math.max(list.width(), list.height());
		double scale = longSidePx / longRef;
		int w = Math.max(1, (int) Math.round(list.width() * scale));
		int h = Math.max(1, (int) Math.round(list.height() * scale));
		return rasterizeExact(list, font, w, h, scale);
	}

	/**
	 * Renders {@code list} into an exact {@code width x height} pixel buffer using uniform
	 * reference coordinate multiplier {@code scale}.
	 */
	public static Raster rasterizeExact(DrawingList list, CartoFont font, int width, int height, double scale) {
		Canvas canvas = new Canvas(Math.max(1, width), Math.max(1, height), scale);
		for (ElementGroup g : list.groups()) {
			for (Primitive p : g.primitives()) {
				canvas.draw(p, list, font);
			}
		}
		return new Raster(canvas.width, canvas.height, canvas.pixels);
	}

	private static final class Canvas {
		final int width;
		final int height;
		final double scale;
		final int[] pixels;
		final byte[] rowCov;
		List<double[]> activeClipPx;

		// Scratch arrays for scanline intersections, grown on demand.
		double[] hitX = new double[64];
		byte[] hitDir = new byte[64];

		Canvas(int width, int height, double scale) {
			this.width = width;
			this.height = height;
			this.scale = scale;
			this.pixels = new int[width * height];
			Arrays.fill(this.pixels, 0xFFFFFFFF);
			this.rowCov = new byte[width];
		}

		void draw(Primitive p, DrawingList list, CartoFont font) {
			if (p instanceof Fill f) {
				if (f.path().isEmpty() || f.opacity() <= 0.0) {
					return;
				}
				List<double[]> rings = flattenPath(f.path(), scale, true);
				fillRings(rings, f.rgb(), f.opacity(), f.evenOdd());
			} else if (p instanceof Stroke st) {
				if (st.path().isEmpty() || st.opacity() <= 0.0 || st.width() <= 0.0) {
					return;
				}
				double radius = st.width() * scale * 0.5;
				List<double[]> polylines = flattenPath(st.path(), scale, false);
				if (st.dashes() != null) {
					polylines = applyDashes(polylines, st.dashes(), scale);
				}
				List<double[]> strokeShapes = expandStroke(polylines, radius);
				fillRings(strokeShapes, st.rgb(), st.opacity(), false);
			} else if (p instanceof Stamp st) {
				SymbolDef sym = list.symbols().get(st.symbolId());
				if (sym == null) {
					return;
				}
				for (Primitive sp : sym.primitives()) {
					if (sp instanceof Fill f) {
						PathData tp = f.path().transformed(st.x(), st.y(), st.scale(), st.rotationDeg());
						draw(new Fill(tp, f.rgb(), f.opacity(), f.evenOdd()), list, font);
					} else if (sp instanceof Stroke stroke) {
						PathData tp = stroke.path().transformed(st.x(), st.y(), st.scale(), st.rotationDeg());
						double[] scaledDashes = null;
						if (stroke.dashes() != null) {
							scaledDashes = new double[stroke.dashes().length];
							for (int i = 0; i < scaledDashes.length; i++) {
								scaledDashes[i] = stroke.dashes()[i] * st.scale();
							}
						}
						draw(new Stroke(tp, stroke.rgb(), stroke.opacity(), stroke.width() * st.scale(), scaledDashes),
								list, font);
					}
				}
			} else if (p instanceof GlyphRun run) {
				drawGlyphRun(run, font);
			} else if (p instanceof ClipGroup cg) {
				List<double[]> prev = activeClipPx;
				List<double[]> scaled = new ArrayList<>(cg.clipRects().size());
				for (double[] r : cg.clipRects()) {
					scaled.add(new double[] {r[0] * scale, r[1] * scale, r[2] * scale, r[3] * scale});
				}
				activeClipPx = scaled;
				try {
					for (Primitive child : cg.primitives()) {
						draw(child, list, font);
					}
				} finally {
					activeClipPx = prev;
				}
			} else if (p instanceof TextureFill tf) {
				if (tf.path().isEmpty() || tf.tile() == null || tf.repeatRefPx() <= 0.0) {
					return;
				}
				List<double[]> rings = flattenPath(tf.path(), scale, true);
				fillRingsTextured(rings, tf);
			}
		}

		private void drawGlyphRun(GlyphRun run, CartoFont font) {
			if (run.glyphs().isEmpty()) {
				return;
			}
			Face face = font.face(run.italic());
			double glyphScale = run.fontSize() / face.unitsPerEm();
			List<double[]> fillContours = new ArrayList<>(run.glyphs().size() * 2);
			List<double[]> strokeContours = new ArrayList<>(run.glyphs().size() * 2);
			boolean needStroke = (run.haloWidth() > 0.0 && run.haloOpacity() > 0.0) || run.semibold();
			for (PlacedGlyph pg : run.glyphs()) {
				Glyph g = face.glyphByKey(pg.glyphKey());
				if (g.outline().isEmpty()) {
					continue;
				}
				PathData tp = g.outline().transformed(pg.x(), pg.y(), glyphScale, pg.rotationDeg());
				fillContours.addAll(flattenPath(tp, scale, true));
				if (needStroke) {
					strokeContours.addAll(flattenPath(tp, scale, false));
				}
			}
			if (fillContours.isEmpty()) {
				return;
			}
			// Pass 1: halo behind all glyphs in the run.
			if (run.haloWidth() > 0.0 && run.haloOpacity() > 0.0) {
				double totalHaloRef = run.haloWidth()
						+ (run.semibold() ? CartoFont.SEMIBOLD_EM_STROKE * glyphScale : 0.0);
				List<double[]> haloShapes = expandStroke(strokeContours, totalHaloRef * scale * 0.5);
				fillRings(haloShapes, run.haloRgb(), run.haloOpacity(), false);
			}
			// Pass 2: glyph fills (and thin emboldening stroke drawn after fill, matching SVG paint order).
			fillRings(fillContours, run.fillRgb(), 1.0, false);
			if (run.semibold()) {
				double semiRadius = CartoFont.SEMIBOLD_EM_STROKE * glyphScale * scale * 0.5;
				fillRings(expandStroke(strokeContours, semiRadius), run.fillRgb(), 1.0, false);
			}
		}

		private void fillRings(List<double[]> rings, int rgb, double opacity, boolean evenOdd) {
			if (rings.isEmpty() || opacity <= 0.0) {
				return;
			}
			// Build edge list in pixel coordinates.
			int edgeCap = 0;
			for (double[] ring : rings) {
				edgeCap += ring.length / 2;
			}
			if (edgeCap == 0) {
				return;
			}
			double[] ey0 = new double[edgeCap];
			double[] ey1 = new double[edgeCap];
			double[] ex0 = new double[edgeCap];
			double[] einvSlope = new double[edgeCap];
			byte[] edir = new byte[edgeCap];
			int edgeCount = 0;

			double minY = Double.POSITIVE_INFINITY;
			double maxY = Double.NEGATIVE_INFINITY;
			double minX = Double.POSITIVE_INFINITY;
			double maxX = Double.NEGATIVE_INFINITY;

			for (double[] ring : rings) {
				int n = ring.length / 2;
				if (n < 3) {
					continue;
				}
				for (int i = 0; i < n; i++) {
					int j = (i + 1) % n;
					double x0 = ring[i * 2];
					double y0 = ring[i * 2 + 1];
					double x1 = ring[j * 2];
					double y1 = ring[j * 2 + 1];
					if (y0 == y1) {
						continue;
					}
					byte dir;
					if (y0 < y1) {
						dir = 1;
					} else {
						dir = -1;
						double tx = x0;
						x0 = x1;
						x1 = tx;
						double ty = y0;
						y0 = y1;
						y1 = ty;
					}
					if (y1 <= 0.0 || y0 >= height) {
						continue;
					}
					if (y0 < minY) {
						minY = y0;
					}
					if (y1 > maxY) {
						maxY = y1;
					}
					double loX = Math.min(x0, x1);
					double hiX = Math.max(x0, x1);
					if (loX < minX) {
						minX = loX;
					}
					if (hiX > maxX) {
						maxX = hiX;
					}
					ey0[edgeCount] = y0;
					ey1[edgeCount] = y1;
					ex0[edgeCount] = x0;
					einvSlope[edgeCount] = (x1 - x0) / (y1 - y0);
					edir[edgeCount] = dir;
					edgeCount++;
				}
			}

			if (edgeCount == 0 || maxX <= 0.0 || minX >= width) {
				return;
			}

			int pyStart = Math.max(0, (int) Math.floor(minY));
			int pyEnd = Math.min(height - 1, (int) Math.ceil(maxY));
			int pxLo = Math.max(0, (int) Math.floor(minX));
			int pxHi = Math.min(width - 1, (int) Math.ceil(maxX));

			int srcR = (rgb >>> 16) & 0xFF;
			int srcG = (rgb >>> 8) & 0xFF;
			int srcB = rgb & 0xFF;

			for (int py = pyStart; py <= pyEnd; py++) {
				int touchedLo = width;
				int touchedHi = -1;

				for (int sy = 0; sy < SUBPIXELS; sy++) {
					double y = py + (sy + 0.5) * (1.0 / SUBPIXELS);
					int hits = 0;
					for (int e = 0; e < edgeCount; e++) {
						if (y >= ey0[e] && y < ey1[e]) {
							if (hits == hitX.length) {
								hitX = Arrays.copyOf(hitX, hitX.length * 2);
								hitDir = Arrays.copyOf(hitDir, hitDir.length * 2);
							}
							double x = ex0[e] + (y - ey0[e]) * einvSlope[e];
							// Insertion sort by x
							int k = hits;
							while (k > 0 && hitX[k - 1] > x) {
								hitX[k] = hitX[k - 1];
								hitDir[k] = hitDir[k - 1];
								k--;
							}
							hitX[k] = x;
							hitDir[k] = edir[e];
							hits++;
						}
					}
					if (hits < 2) {
						continue;
					}

					int winding = 0;
					boolean inside = false;
					double spanStart = 0.0;
					for (int h = 0; h < hits; h++) {
						winding += hitDir[h];
						boolean nowInside = evenOdd ? (winding & 1) != 0 : winding != 0;
						if (!inside && nowInside) {
							spanStart = hitX[h];
							inside = true;
						} else if (inside && !nowInside) {
							double spanEnd = hitX[h];
							if (spanEnd > 0.0 && spanStart < width && spanEnd > spanStart) {
								int sx0 = Math.max(0, (int) Math.ceil(spanStart * SUBPIXELS - 0.5));
								int sx1 = Math.min(width * SUBPIXELS - 1, (int) Math.floor(spanEnd * SUBPIXELS - 0.5));
								if (sx0 <= sx1) {
									int p0 = sx0 >>> 2;
									int p1 = sx1 >>> 2;
									if (p0 < touchedLo) {
										touchedLo = p0;
									}
									if (p1 > touchedHi) {
										touchedHi = p1;
									}
									if (p0 == p1) {
										rowCov[p0] += (byte) (sx1 - sx0 + 1);
									} else {
										rowCov[p0] += (byte) (SUBPIXELS - (sx0 & 3));
										for (int px = p0 + 1; px < p1; px++) {
											rowCov[px] += SUBPIXELS;
										}
										rowCov[p1] += (byte) ((sx1 & 3) + 1);
									}
								}
							}
							inside = false;
						}
					}
				}

				if (touchedLo <= touchedHi) {
					int lo = Math.max(pxLo, touchedLo);
					int hi = Math.min(pxHi, touchedHi);
					int rowOffset = py * width;
					for (int px = lo; px <= hi; px++) {
						int cov = rowCov[px] & 0xFF;
						if (cov == 0) {
							continue;
						}
						rowCov[px] = 0;
						if (activeClipPx != null && !insideClip(px, py)) {
							continue;
						}
						double alpha = (cov * (1.0 / (SUBPIXELS * SUBPIXELS))) * opacity;
						if (alpha >= 0.9999) {
							pixels[rowOffset + px] = 0xFF000000 | (srcR << 16) | (srcG << 8) | srcB;
						} else {
							int dst = pixels[rowOffset + px];
							int dstR = (dst >>> 16) & 0xFF;
							int dstG = (dst >>> 8) & 0xFF;
							int dstB = dst & 0xFF;
							double inv = 1.0 - alpha;
							int r = (int) Math.round(srcR * alpha + dstR * inv);
							int g = (int) Math.round(srcG * alpha + dstG * inv);
							int b = (int) Math.round(srcB * alpha + dstB * inv);
							pixels[rowOffset + px] = 0xFF000000 | (r << 16) | (g << 8) | b;
						}
					}
				}
			}
		}

		private boolean insideClip(int px, int py) {
			double cx = px + 0.5;
			double cy = py + 0.5;
			for (double[] r : activeClipPx) {
				if (cx >= r[0] && cx <= r[2] && cy >= r[1] && cy <= r[3]) {
					return true;
				}
			}
			return false;
		}

		private void fillRingsTextured(List<double[]> rings, TextureFill tf) {
			if (rings.isEmpty()) {
				return;
			}
			int edgeCap = 0;
			for (double[] ring : rings) {
				edgeCap += ring.length / 2;
			}
			if (edgeCap == 0) {
				return;
			}
			double[] ey0 = new double[edgeCap];
			double[] ey1 = new double[edgeCap];
			double[] ex0 = new double[edgeCap];
			double[] einvSlope = new double[edgeCap];
			byte[] edir = new byte[edgeCap];
			int edgeCount = 0;

			double minY = Double.POSITIVE_INFINITY, maxY = Double.NEGATIVE_INFINITY;
			double minX = Double.POSITIVE_INFINITY, maxX = Double.NEGATIVE_INFINITY;
			for (double[] ring : rings) {
				int n = ring.length / 2;
				if (n < 3) {
					continue;
				}
				for (int i = 0; i < n; i++) {
					int j = (i + 1) % n;
					double x0 = ring[i * 2], y0 = ring[i * 2 + 1];
					double x1 = ring[j * 2], y1 = ring[j * 2 + 1];
					if (y0 == y1) {
						continue;
					}
					byte dir = y0 < y1 ? (byte) 1 : (byte) -1;
					if (dir < 0) {
						double tx = x0;
						x0 = x1;
						x1 = tx;
						double ty = y0;
						y0 = y1;
						y1 = ty;
					}
					if (y1 <= 0.0 || y0 >= height) {
						continue;
					}
					minY = Math.min(minY, y0);
					maxY = Math.max(maxY, y1);
					minX = Math.min(minX, Math.min(x0, x1));
					maxX = Math.max(maxX, Math.max(x0, x1));
					ey0[edgeCount] = y0;
					ey1[edgeCount] = y1;
					ex0[edgeCount] = x0;
					einvSlope[edgeCount] = (x1 - x0) / (y1 - y0);
					edir[edgeCount] = dir;
					edgeCount++;
				}
			}
			if (edgeCount == 0 || maxX <= 0.0 || minX >= width) {
				return;
			}
			Raster tile = tf.tile();
			int tw = tile.width(), th = tile.height();
			int[] tpx = tile.pixels();
			double factorX = tw / (tf.repeatRefPx() * scale);
			double factorY = th / (tf.repeatRefPx() * scale);
			double orgX = tf.originX() * scale;
			double orgY = tf.originY() * scale;

			int pyStart = Math.max(0, (int) Math.floor(minY));
			int pyEnd = Math.min(height - 1, (int) Math.ceil(maxY));
			int pxLo = Math.max(0, (int) Math.floor(minX));
			int pxHi = Math.min(width - 1, (int) Math.ceil(maxX));

			for (int py = pyStart; py <= pyEnd; py++) {
				int touchedLo = width, touchedHi = -1;
				for (int sy = 0; sy < SUBPIXELS; sy++) {
					double y = py + (sy + 0.5) * (1.0 / SUBPIXELS);
					int hits = 0;
					for (int e = 0; e < edgeCount; e++) {
						if (y >= ey0[e] && y < ey1[e]) {
							if (hits == hitX.length) {
								hitX = Arrays.copyOf(hitX, hitX.length * 2);
								hitDir = Arrays.copyOf(hitDir, hitDir.length * 2);
							}
							double x = ex0[e] + (y - ey0[e]) * einvSlope[e];
							int k = hits;
							while (k > 0 && hitX[k - 1] > x) {
								hitX[k] = hitX[k - 1];
								hitDir[k] = hitDir[k - 1];
								k--;
							}
							hitX[k] = x;
							hitDir[k] = edir[e];
							hits++;
						}
					}
					if (hits < 2) {
						continue;
					}
					int winding = 0;
					boolean inside = false;
					double spanStart = 0.0;
					for (int h = 0; h < hits; h++) {
						winding += hitDir[h];
						boolean nowInside = tf.evenOdd() ? (winding & 1) != 0 : winding != 0;
						if (!inside && nowInside) {
							spanStart = hitX[h];
							inside = true;
						} else if (inside && !nowInside) {
							double spanEnd = hitX[h];
							if (spanEnd > 0.0 && spanStart < width && spanEnd > spanStart) {
								int sx0 = Math.max(0, (int) Math.ceil(spanStart * SUBPIXELS - 0.5));
								int sx1 = Math.min(width * SUBPIXELS - 1, (int) Math.floor(spanEnd * SUBPIXELS - 0.5));
								if (sx0 <= sx1) {
									int p0 = sx0 >>> 2, p1 = sx1 >>> 2;
									if (p0 < touchedLo) {
										touchedLo = p0;
									}
									if (p1 > touchedHi) {
										touchedHi = p1;
									}
									if (p0 == p1) {
										rowCov[p0] += (byte) (sx1 - sx0 + 1);
									} else {
										rowCov[p0] += (byte) (SUBPIXELS - (sx0 & 3));
										for (int px = p0 + 1; px < p1; px++) {
											rowCov[px] += SUBPIXELS;
										}
										rowCov[p1] += (byte) ((sx1 & 3) + 1);
									}
								}
							}
							inside = false;
						}
					}
				}
				if (touchedLo <= touchedHi) {
					int lo = Math.max(pxLo, touchedLo);
					int hi = Math.min(pxHi, touchedHi);
					int rowOffset = py * width;
					int ty = Math.floorMod((int) Math.floor((py - orgY) * factorY), th);
					for (int px = lo; px <= hi; px++) {
						int cov = rowCov[px] & 0xFF;
						if (cov == 0) {
							continue;
						}
						rowCov[px] = 0;
						if (activeClipPx != null && !insideClip(px, py)) {
							continue;
						}
						int tx = Math.floorMod((int) Math.floor((px - orgX) * factorX), tw);
						int sample = tpx[ty * tw + tx];
						double sampleA = ((sample >>> 24) & 0xFF) / 255.0;
						double alpha = (cov * (1.0 / (SUBPIXELS * SUBPIXELS))) * sampleA;
						int srcR = (sample >>> 16) & 0xFF;
						int srcG = (sample >>> 8) & 0xFF;
						int srcB = sample & 0xFF;
						if (alpha >= 0.9999) {
							pixels[rowOffset + px] = 0xFF000000 | (srcR << 16) | (srcG << 8) | srcB;
						} else if (alpha > 0.0) {
							int dst = pixels[rowOffset + px];
							int dstR = (dst >>> 16) & 0xFF, dstG = (dst >>> 8) & 0xFF, dstB = dst & 0xFF;
							double inv = 1.0 - alpha;
							int r = (int) Math.round(srcR * alpha + dstR * inv);
							int g = (int) Math.round(srcG * alpha + dstG * inv);
							int b = (int) Math.round(srcB * alpha + dstB * inv);
							pixels[rowOffset + px] = 0xFF000000 | (r << 16) | (g << 8) | b;
						}
					}
				}
			}
		}
	}

	/**
	 * Flattens a {@link PathData} into pixel-space rings/polylines at
	 * {@value #FLATTEN_TOLERANCE_PX} pixel tolerance.
	 */
	private static List<double[]> flattenPath(PathData path, double scale, boolean closeOpenSubpaths) {
		List<double[]> out = new ArrayList<>();
		DoubleBuf cur = new DoubleBuf();
		double curX = 0.0;
		double curY = 0.0;
		double startX = 0.0;
		double startY = 0.0;
		boolean hasSubpath = false;

		int ops = path.opCount();
		int ci = 0;
		for (int i = 0; i < ops; i++) {
			byte op = path.op(i);
			switch (op) {
			case PathData.MOVE -> {
				if (hasSubpath) {
					flushSubpath(out, cur, closeOpenSubpaths, false);
				}
				curX = startX = path.coord(ci++) * scale;
				curY = startY = path.coord(ci++) * scale;
				cur.add(curX, curY);
				hasSubpath = true;
			}
			case PathData.LINE -> {
				double nx = path.coord(ci++) * scale;
				double ny = path.coord(ci++) * scale;
				if (!hasSubpath) {
					curX = startX = nx;
					curY = startY = ny;
					cur.add(nx, ny);
					hasSubpath = true;
				} else {
					cur.add(nx, ny);
					curX = nx;
					curY = ny;
				}
			}
			case PathData.QUAD -> {
				double cx = path.coord(ci++) * scale;
				double cy = path.coord(ci++) * scale;
				double nx = path.coord(ci++) * scale;
				double ny = path.coord(ci++) * scale;
				if (!hasSubpath) {
					curX = startX = nx;
					curY = startY = ny;
					cur.add(nx, ny);
					hasSubpath = true;
				} else {
					flattenQuad(curX, curY, cx, cy, nx, ny, 0, cur);
					curX = nx;
					curY = ny;
				}
			}
			case PathData.CLOSE -> {
				if (hasSubpath) {
					if (!closeOpenSubpaths) {
						// For strokes, explicitly close back to the start point so the closing edge is stroked.
						cur.add(startX, startY);
					}
					flushSubpath(out, cur, true, !closeOpenSubpaths);
					hasSubpath = false;
					curX = startX;
					curY = startY;
				}
			}
			default -> throw new IllegalStateException("Unknown op: " + op);
			}
		}
		if (hasSubpath) {
			flushSubpath(out, cur, closeOpenSubpaths, false);
		}
		return out;
	}

	private static void flushSubpath(List<double[]> out, DoubleBuf cur, boolean closedRing, boolean strokeClosed) {
		if (cur.size() >= (closedRing && !strokeClosed ? 6 : 2)) {
			out.add(cur.toArray());
		}
		cur.clear();
	}

	private static void flattenQuad(
		double x0, double y0, double cx, double cy, double x1, double y1, int depth, DoubleBuf out) {
		double mx = (x0 + x1) * 0.5;
		double my = (y0 + y1) * 0.5;
		double dx = cx - mx;
		double dy = cy - my;
		// Maximum deviation of a quadratic Bezier from its chord is 0.5 * hypot(dx, dy).
		if (depth >= MAX_SUBDIV_DEPTH || (dx * dx + dy * dy) <= (4.0 * FLATTEN_TOLERANCE_PX * FLATTEN_TOLERANCE_PX)) {
			out.add(x1, y1);
			return;
		}
		double q0x = (x0 + cx) * 0.5;
		double q0y = (y0 + cy) * 0.5;
		double q1x = (cx + x1) * 0.5;
		double q1y = (cy + y1) * 0.5;
		double midX = (q0x + q1x) * 0.5;
		double midY = (q0y + q1y) * 0.5;
		flattenQuad(x0, y0, q0x, q0y, midX, midY, depth + 1, out);
		flattenQuad(midX, midY, q1x, q1y, x1, y1, depth + 1, out);
	}

	/** Splits polylines into dash sub-polylines matching SVG {@code stroke-dasharray} semantics. */
	private static List<double[]> applyDashes(List<double[]> polylines, double[] dashesRef, double scale) {
		int patternLen = (dashesRef.length & 1) == 0 ? dashesRef.length : dashesRef.length * 2;
		double[] pattern = new double[patternLen];
		double period = 0.0;
		for (int i = 0; i < patternLen; i++) {
			pattern[i] = Math.max(0.0, dashesRef[i % dashesRef.length] * scale);
			period += pattern[i];
		}
		if (period <= 1e-6) {
			return polylines;
		}
		List<double[]> out = new ArrayList<>();
		for (double[] poly : polylines) {
			int n = poly.length / 2;
			if (n < 2) {
				continue;
			}
			int dashIdx = 0;
			boolean draw = true;
			double rem = pattern[0];
			DoubleBuf cur = new DoubleBuf();
			cur.add(poly[0], poly[1]);
			for (int i = 0; i < n - 1; i++) {
				double x0 = poly[i * 2];
				double y0 = poly[i * 2 + 1];
				double x1 = poly[(i + 1) * 2];
				double y1 = poly[(i + 1) * 2 + 1];
				double segLen = StrictMath.hypot(x1 - x0, y1 - y0);
				if (segLen < 1e-9) {
					continue;
				}
				double ux = (x1 - x0) / segLen;
				double uy = (y1 - y0) / segLen;
				double pos = 0.0;
				while (pos < segLen - 1e-9) {
					double step = Math.min(rem, segLen - pos);
					pos += step;
					rem -= step;
					double px = x0 + ux * pos;
					double py = y0 + uy * pos;
					if (draw) {
						cur.add(px, py);
					}
					if (rem <= 1e-9) {
						if (draw && cur.size() >= 2) {
							out.add(cur.toArray());
							cur.clear();
						}
						dashIdx = (dashIdx + 1) % patternLen;
						draw = (dashIdx & 1) == 0;
						rem = pattern[dashIdx];
						if (draw) {
							cur.add(px, py);
						}
					}
				}
			}
			if (draw && cur.size() >= 2) {
				out.add(cur.toArray());
			}
		}
		return out;
	}

	/**
	 * Expands polylines into positively-oriented (CCW in Y-down, winding +1) rectangles and round
	 * cap/join disks so non-zero scanline filling computes their exact union with zero hairpin
	 * holes.
	 */
	private static List<double[]> expandStroke(List<double[]> polylines, double radius) {
		if (radius <= 0.0) {
			return List.of();
		}
		int diskSteps = diskSegments(radius);
		double[] unitCos = new double[diskSteps];
		double[] unitSin = new double[diskSteps];
		for (int i = 0; i < diskSteps; i++) {
			double a = (2.0 * Math.PI * i) / diskSteps;
			unitCos[i] = StrictMath.cos(a) * radius;
			unitSin[i] = StrictMath.sin(a) * radius;
		}
		List<double[]> out = new ArrayList<>();
		for (double[] poly : polylines) {
			int n = poly.length / 2;
			if (n == 0) {
				continue;
			}
			if (n == 1) {
				out.add(makeDisk(poly[0], poly[1], unitCos, unitSin));
				continue;
			}
			for (int i = 0; i < n; i++) {
				out.add(makeDisk(poly[i * 2], poly[i * 2 + 1], unitCos, unitSin));
			}
			for (int i = 0; i < n - 1; i++) {
				double x0 = poly[i * 2];
				double y0 = poly[i * 2 + 1];
				double x1 = poly[(i + 1) * 2];
				double y1 = poly[(i + 1) * 2 + 1];
				double len = StrictMath.hypot(x1 - x0, y1 - y0);
				if (len < 1e-9) {
					continue;
				}
				double nx = -(y1 - y0) / len * radius;
				double ny = (x1 - x0) / len * radius;
				// Clockwise in Y-down (same winding sign as makeDisk) so non-zero winding unions them cleanly.
				out.add(new double[] {x0 - nx, y0 - ny, x1 - nx, y1 - ny, x1 + nx, y1 + ny, x0 + nx, y0 + ny});
			}
		}
		return out;
	}

	private static int diskSegments(double radius) {
		if (radius <= 1.0) {
			return 8;
		}
		double ratio = Math.max(-1.0, Math.min(1.0, 1.0 - (FLATTEN_TOLERANCE_PX / radius)));
		double angle = StrictMath.acos(ratio);
		int n = angle > 1e-6 ? (int) Math.ceil(Math.PI / angle) : 32;
		return Math.max(8, Math.min(32, n));
	}

	private static double[] makeDisk(double cx, double cy, double[] unitCos, double[] unitSin) {
		int n = unitCos.length;
		double[] ring = new double[n * 2];
		for (int i = 0; i < n; i++) {
			ring[i * 2] = cx + unitCos[i];
			ring[i * 2 + 1] = cy + unitSin[i];
		}
		return ring;
	}

	private static final class DoubleBuf {
		private double[] data = new double[32];
		private int len = 0;

		void add(double x, double y) {
			if (len + 2 > data.length) {
				data = Arrays.copyOf(data, data.length * 2);
			}
			data[len++] = x;
			data[len++] = y;
		}

		int size() {
			return len;
		}

		double[] toArray() {
			return Arrays.copyOf(data, len);
		}

		void clear() {
			len = 0;
		}
	}
}
