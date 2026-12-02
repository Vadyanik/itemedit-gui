package dev.itemeditgui.art;

import dev.itemeditgui.art.PixelArt.Picture;
import dev.itemeditgui.text.Fmt;
import org.lwjgl.stb.STBImage;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.nio.IntBuffer;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.ToIntFunction;

/**
 * Turns any picture into pixel art that fits lore: crop / background removal, resampling to a
 * given number of glyphs (taking into account that a glyph is not square), color adjustments,
 * palette reduction with optional dithering, and finally simplifying rows whose command would be
 * longer than the chat allows.
 */
public final class ImageConvert {
	private ImageConvert() {
	}

	public enum Fit {
		FIT("Вписать"), FILL("Заполнить"), STRETCH("Растянуть");

		public final String title;

		Fit(String t) {
			title = t;
		}
	}

	public enum Palette {
		EXACT("Все цвета"), LIMITED("Свои N цветов"), VANILLA("16 цветов MC"), GRAY("Оттенки серого");

		public final String title;

		Palette(String t) {
			title = t;
		}
	}

	public enum Dither {
		NONE("Без сглаживания"), FLOYD("Флойд–Стейнберг"), BAYER("Узор 4×4");

		public final String title;

		Dither(String t) {
			title = t;
		}
	}

	public static final class Params {
		/** Output size in glyphs. height 0 = from the picture's proportions. */
		public int width = 24, height = 0;
		public Fit fit = Fit.FIT;
		public Palette palette = Palette.EXACT;
		public int colors = 16;
		public Dither dither = Dither.NONE;
		/** -100..100 */
		public int brightness, contrast, saturation;
		public boolean removeBg;
		public int bgTolerance = 30;
		public boolean trim = true;
		/** Glyph width / line height: how wide one "pixel" of the lore is compared to its height. */
		public float cellAspect = 1;
		public boolean mirror;
	}

	/** Picture ready for conversion: possibly shrunk, with the pixel-art scale detected. */
	public record Prepared(Picture pic, int origW, int origH, int pixelScale) {
		public boolean pixelArt() {
			return pixelScale > 1 || (origW <= 64 && origH <= 64);
		}
	}

	public record Result(Picture pic, int colors, int simplifiedRows, int overflowRows) {
	}

	// ------------------------------------------------------------------ decoding

	/** Decodes PNG, JPEG, BMP, GIF (first frame), TGA, PSD. */
	public static Picture decode(byte[] data) throws Exception {
		ByteBuffer buf = MemoryUtil.memAlloc(data.length);
		try (MemoryStack st = MemoryStack.stackPush()) {
			buf.put(data).flip();
			IntBuffer w = st.mallocInt(1), h = st.mallocInt(1), ch = st.mallocInt(1);
			ByteBuffer px = STBImage.stbi_load_from_memory(buf, w, h, ch, 4);
			if (px == null) {
				String why = STBImage.stbi_failure_reason();
				throw new Exception("формат не поддерживается (PNG, JPG, BMP, GIF, TGA)" + (why != null ? " — " + why : ""));
			}
			try {
				int W = w.get(0), H = h.get(0);
				if ((long) W * H > 40_000_000L) throw new Exception("картинка слишком большая: " + W + "×" + H);
				int[][] out = new int[H][W];
				for (int y = 0; y < H; y++) {
					for (int x = 0; x < W; x++) {
						int i = (y * W + x) * 4;
						int r = px.get(i) & 255, g = px.get(i + 1) & 255, b = px.get(i + 2) & 255, a = px.get(i + 3) & 255;
						out[y][x] = a << 24 | r << 16 | g << 8 | b;
					}
				}
				return new Picture(out);
			} finally {
				STBImage.stbi_image_free(px);
			}
		} finally {
			MemoryUtil.memFree(buf);
		}
	}

	// ------------------------------------------------------------------ preparing

	private static final int WORK_SIZE = 512;

	/** Detects upscaled pixel art (blocks of N×N equal pixels) and shrinks big pictures to a working size. */
	public static Prepared prepare(Picture raw) {
		int s = pixelScale(raw);
		Picture p = raw;
		if (s > 1) p = nearest(raw, raw.w() / s, raw.h() / s);
		else if (Math.max(raw.w(), raw.h()) > WORK_SIZE) {
			float k = WORK_SIZE / (float) Math.max(raw.w(), raw.h());
			p = area(raw, 0, 0, raw.w(), raw.h(), Math.max(1, Math.round(raw.w() * k)), Math.max(1, Math.round(raw.h() * k)));
		}
		return new Prepared(p, raw.w(), raw.h(), s);
	}

	private static int gcd(int a, int b) {
		while (b != 0) {
			int t = a % b;
			a = b;
			b = t;
		}
		return a;
	}

	/** Size of the blocks an upscaled pixel art is made of, 1 when it is not one. */
	static int pixelScale(Picture p) {
		int w = p.w(), h = p.h();
		if (w < 4 || h < 4) return 1;
		int g = 0;
		int rowStep = Math.max(1, h / 96), colStep = Math.max(1, w / 96);
		for (int y = 0; y < h && g != 1; y += rowStep) {
			int run = 1;
			for (int x = 1; x <= w; x++) {
				if (x < w && p.px()[y][x] == p.px()[y][x - 1]) run++;
				else {
					g = gcd(g, run);
					run = 1;
				}
			}
		}
		for (int x = 0; x < w && g != 1; x += colStep) {
			int run = 1;
			for (int y = 1; y <= h; y++) {
				if (y < h && p.px()[y][x] == p.px()[y - 1][x]) run++;
				else {
					g = gcd(g, run);
					run = 1;
				}
			}
		}
		if (g < 2 || w % g != 0 || h % g != 0 || w / g < 2 || h / g < 2) return 1;
		return g;
	}

	// ------------------------------------------------------------------ helpers

	private static int alpha(int c) {
		return (c >>> 24) & 255;
	}

	private static int clamp(int v) {
		return v < 0 ? 0 : v > 255 ? 255 : v;
	}

	/** Perceptual-ish color distance ("redmean"). */
	public static int dist(int a, int b) {
		int r1 = (a >> 16) & 255, g1 = (a >> 8) & 255, b1 = a & 255;
		int r2 = (b >> 16) & 255, g2 = (b >> 8) & 255, b2 = b & 255;
		int rm = (r1 + r2) >> 1;
		int dr = r1 - r2, dg = g1 - g2, db = b1 - b2;
		return (((512 + rm) * dr * dr) >> 8) + 4 * dg * dg + (((767 - rm) * db * db) >> 8);
	}

	private static Picture nearest(Picture in, int w, int h) {
		int[][] out = new int[h][w];
		for (int y = 0; y < h; y++) {
			int sy = Math.min(in.h() - 1, (int) ((y + 0.5) * in.h() / h));
			for (int x = 0; x < w; x++) out[y][x] = in.px()[sy][Math.min(in.w() - 1, (int) ((x + 0.5) * in.w() / w))];
		}
		return new Picture(out);
	}

	/**
	 * Area-average resampling of the source rectangle (sx, sy, sw, sh) to ow×oh. Colors are weighted by
	 * alpha so transparent pixels do not darken edges. Upscaling falls back to nearest neighbour.
	 */
	static Picture area(Picture in, double sx, double sy, double sw, double sh, int ow, int oh) {
		int[][] out = new int[oh][ow];
		double kx = sw / ow, ky = sh / oh;
		int[][] src = in.px();
		for (int y = 0; y < oh; y++) {
			double y0 = sy + y * ky, y1 = y0 + ky;
			for (int x = 0; x < ow; x++) {
				double x0 = sx + x * kx, x1 = x0 + kx;
				if (kx <= 1 && ky <= 1) {
					int px = (int) Math.min(in.w() - 1, Math.max(0, Math.floor((x0 + x1) / 2)));
					int py = (int) Math.min(in.h() - 1, Math.max(0, Math.floor((y0 + y1) / 2)));
					out[y][x] = src[py][px];
					continue;
				}
				double a = 0, r = 0, g = 0, b = 0, n = 0;
				int iy0 = (int) Math.floor(y0), iy1 = (int) Math.ceil(y1), ix0 = (int) Math.floor(x0), ix1 = (int) Math.ceil(x1);
				for (int yy = Math.max(0, iy0); yy < Math.min(in.h(), iy1); yy++) {
					double wy = Math.min(yy + 1, y1) - Math.max(yy, y0);
					if (wy <= 0) continue;
					for (int xx = Math.max(0, ix0); xx < Math.min(in.w(), ix1); xx++) {
						double wx = Math.min(xx + 1, x1) - Math.max(xx, x0);
						if (wx <= 0) continue;
						double wgt = wx * wy;
						int c = src[yy][xx];
						double al = alpha(c) * wgt;
						a += al;
						r += ((c >> 16) & 255) * al;
						g += ((c >> 8) & 255) * al;
						b += (c & 255) * al;
						n += wgt;
					}
				}
				if (a <= 0 || n <= 0) {
					out[y][x] = 0;
					continue;
				}
				int A = (int) Math.round(a / n);
				out[y][x] = clamp(A) << 24 | clamp((int) Math.round(r / a)) << 16 | clamp((int) Math.round(g / a)) << 8 | clamp((int) Math.round(b / a));
			}
		}
		return new Picture(out);
	}

	// ------------------------------------------------------------------ background and cropping

	/** Makes the background transparent: flood fill from the edges over colors close to the most common edge color. */
	static Picture removeBackground(Picture in, int tolerance) {
		int w = in.w(), h = in.h();
		Map<Integer, Integer> count = new HashMap<>();
		for (int x = 0; x < w; x++) {
			countEdge(count, in.px()[0][x]);
			countEdge(count, in.px()[h - 1][x]);
		}
		for (int y = 0; y < h; y++) {
			countEdge(count, in.px()[y][0]);
			countEdge(count, in.px()[y][w - 1]);
		}
		int bg = -1, best = 0;
		for (var e : count.entrySet()) {
			if (e.getValue() > best) {
				best = e.getValue();
				bg = e.getKey();
			}
		}
		int[][] out = new int[h][];
		for (int y = 0; y < h; y++) out[y] = in.px()[y].clone();
		if (bg == -1) return new Picture(out); // edges already transparent
		int bgRgb = bg;
		long tol = (long) tolerance * tolerance * 9;
		boolean[] seen = new boolean[w * h];
		ArrayDeque<Integer> q = new ArrayDeque<>();
		for (int x = 0; x < w; x++) {
			q.add(x);
			q.add((h - 1) * w + x);
		}
		for (int y = 0; y < h; y++) {
			q.add(y * w);
			q.add(y * w + w - 1);
		}
		while (!q.isEmpty()) {
			int i = q.poll();
			if (seen[i]) continue;
			seen[i] = true;
			int x = i % w, y = i / w;
			int c = out[y][x];
			if (alpha(c) >= 16 && dist(c & 0xFFFFFF, bgRgb) > tol) continue;
			out[y][x] = 0;
			if (x > 0) q.add(i - 1);
			if (x < w - 1) q.add(i + 1);
			if (y > 0) q.add(i - w);
			if (y < h - 1) q.add(i + w);
		}
		return new Picture(out);
	}

	private static void countEdge(Map<Integer, Integer> count, int c) {
		if (alpha(c) < 16) return;
		count.merge(c & 0xF8F8F8, 1, Integer::sum);
	}

	/** Bounding box of the visible pixels: x, y, w, h. The whole picture when nothing is visible. */
	static int[] bounds(Picture p) {
		int x0 = p.w(), y0 = p.h(), x1 = -1, y1 = -1;
		for (int y = 0; y < p.h(); y++) {
			for (int x = 0; x < p.w(); x++) {
				if (alpha(p.px()[y][x]) < 64) continue;
				x0 = Math.min(x0, x);
				x1 = Math.max(x1, x);
				y0 = Math.min(y0, y);
				y1 = Math.max(y1, y);
			}
		}
		if (x1 < 0) return new int[]{0, 0, p.w(), p.h()};
		return new int[]{x0, y0, x1 - x0 + 1, y1 - y0 + 1};
	}

	/** The part of the picture that will be converted (background removed and edges cropped as asked). */
	public static Picture cropped(Prepared src, Params p) {
		Picture pic = src.pic();
		if (p.removeBg) pic = removeBackground(pic, p.bgTolerance);
		if (p.trim) {
			int[] b = bounds(pic);
			if (b[2] != pic.w() || b[3] != pic.h()) {
				int[][] out = new int[b[3]][b[2]];
				for (int y = 0; y < b[3]; y++) System.arraycopy(pic.px()[b[1] + y], b[0], out[y], 0, b[2]);
				pic = new Picture(out);
			}
		}
		return pic;
	}

	/** Height in glyphs that keeps the proportions for the given width. */
	public static int heightFor(Picture cropped, int width, float cellAspect) {
		return Math.max(1, Math.round(width * cropped.h() / (float) cropped.w() * cellAspect));
	}

	/** Width in glyphs that keeps the proportions for the given height. */
	public static int widthFor(Picture cropped, int height, float cellAspect) {
		return Math.max(1, (int) Math.floor(height * cropped.w() / (cropped.h() * cellAspect)));
	}

	// ------------------------------------------------------------------ converting

	public static Result convert(Picture cropped, Params p, ToIntFunction<int[]> rowCost, int rowLimit) {
		int w = Math.max(1, p.width);
		boolean auto = p.height <= 0;
		int h = auto ? heightFor(cropped, w, p.cellAspect) : p.height;
		Picture img;
		if (auto || p.fit == Fit.STRETCH) {
			img = area(cropped, 0, 0, cropped.w(), cropped.h(), w, h);
		} else if (p.fit == Fit.FILL) {
			// crop the source to the target proportions, centered
			double want = (w / (double) h) / p.cellAspect; // source w / h that fills the box
			double sw = cropped.w(), sh = cropped.h();
			if (sw / sh > want) sw = sh * want;
			else sh = sw / want;
			img = area(cropped, (cropped.w() - sw) / 2, (cropped.h() - sh) / 2, sw, sh, w, h);
		} else {
			int cw = w, ch = heightFor(cropped, w, p.cellAspect);
			if (ch > h) {
				ch = h;
				cw = Math.max(1, Math.min(w, widthFor(cropped, h, p.cellAspect)));
			}
			Picture inner = area(cropped, 0, 0, cropped.w(), cropped.h(), cw, ch);
			int[][] out = new int[h][w];
			int ox = (w - cw) / 2, oy = (h - ch) / 2;
			for (int y = 0; y < ch; y++) System.arraycopy(inner.px()[y], 0, out[oy + y], ox, cw);
			img = new Picture(out);
		}
		if (p.mirror) img = PixelArt.mirror(img);
		int[][] px = img.px();
		// alpha: either fully visible or empty
		for (int[] row : px) for (int x = 0; x < row.length; x++) row[x] = alpha(row[x]) >= 128 ? row[x] | 0xFF000000 : 0;
		adjust(px, p);
		quantize(px, p);
		int simplified = 0, overflow = 0;
		if (rowCost != null && rowLimit > 0) {
			for (int[] row : px) {
				int r = fitRow(row, rowCost, rowLimit);
				if (r > 0) simplified++;
				if (r == 2) overflow++;
			}
		}
		java.util.Set<Integer> used = new java.util.HashSet<>();
		for (int[] row : px) for (int c : row) if (alpha(c) != 0) used.add(c & 0xFFFFFF);
		return new Result(new Picture(px), used.size(), simplified, overflow);
	}

	private static void adjust(int[][] px, Params p) {
		if (p.brightness == 0 && p.contrast == 0 && p.saturation == 0) return;
		double br = p.brightness * 2.55;
		double c = p.contrast * 2.55;
		double cf = (259 * (c + 255)) / (255 * (259 - c));
		double sat = 1 + p.saturation / 100.0;
		for (int[] row : px) {
			for (int x = 0; x < row.length; x++) {
				int v = row[x];
				if (alpha(v) == 0) continue;
				double r = (v >> 16) & 255, g = (v >> 8) & 255, b = v & 255;
				double l = 0.299 * r + 0.587 * g + 0.114 * b;
				r = l + (r - l) * sat;
				g = l + (g - l) * sat;
				b = l + (b - l) * sat;
				r = cf * (r - 128) + 128 + br;
				g = cf * (g - 128) + 128 + br;
				b = cf * (b - 128) + 128 + br;
				row[x] = 0xFF000000 | clamp((int) Math.round(r)) << 16 | clamp((int) Math.round(g)) << 8 | clamp((int) Math.round(b));
			}
		}
	}

	// ------------------------------------------------------------------ palette

	private static final int[][] BAYER = {{0, 8, 2, 10}, {12, 4, 14, 6}, {3, 11, 1, 9}, {15, 7, 13, 5}};

	private static void quantize(int[][] px, Params p) {
		int[] pal = switch (p.palette) {
			case EXACT -> null;
			case VANILLA -> Fmt.RGB.clone();
			case GRAY -> gray(px, Math.max(2, Math.min(16, p.colors)));
			case LIMITED -> medianCut(px, Math.max(2, Math.min(64, p.colors)));
		};
		if (pal == null || pal.length == 0) return;
		Map<Integer, Integer> cache = new HashMap<>();
		int h = px.length, w = h == 0 ? 0 : px[0].length;
		if (p.dither == Dither.FLOYD) {
			float[][] er = new float[h][w], eg = new float[h][w], eb = new float[h][w];
			for (int y = 0; y < h; y++) {
				boolean rtl = (y & 1) == 1; // serpentine
				for (int i = 0; i < w; i++) {
					int x = rtl ? w - 1 - i : i;
					int c = px[y][x];
					if (alpha(c) == 0) continue;
					int r = clamp(Math.round(((c >> 16) & 255) + er[y][x]));
					int g = clamp(Math.round(((c >> 8) & 255) + eg[y][x]));
					int b = clamp(Math.round((c & 255) + eb[y][x]));
					int want = r << 16 | g << 8 | b;
					int got = nearest(pal, want, cache);
					px[y][x] = 0xFF000000 | got;
					float dr = r - ((got >> 16) & 255), dg = g - ((got >> 8) & 255), db = b - (got & 255);
					int d = rtl ? -1 : 1;
					spread(px, er, eg, eb, x + d, y, dr, dg, db, 7 / 16f);
					spread(px, er, eg, eb, x - d, y + 1, dr, dg, db, 3 / 16f);
					spread(px, er, eg, eb, x, y + 1, dr, dg, db, 5 / 16f);
					spread(px, er, eg, eb, x + d, y + 1, dr, dg, db, 1 / 16f);
				}
			}
			return;
		}
		float amp = p.dither == Dither.BAYER ? 255f / (float) Math.max(2, Math.cbrt(pal.length)) * 0.6f : 0;
		for (int y = 0; y < h; y++) {
			for (int x = 0; x < w; x++) {
				int c = px[y][x];
				if (alpha(c) == 0) continue;
				int rgb = c & 0xFFFFFF;
				if (amp > 0) {
					float o = (BAYER[y & 3][x & 3] / 16f - 0.5f) * amp;
					int r = clamp(Math.round(((rgb >> 16) & 255) + o)), g = clamp(Math.round(((rgb >> 8) & 255) + o)), b = clamp(Math.round((rgb & 255) + o));
					rgb = r << 16 | g << 8 | b;
				}
				px[y][x] = 0xFF000000 | nearest(pal, rgb, cache);
			}
		}
	}

	private static void spread(int[][] px, float[][] er, float[][] eg, float[][] eb, int x, int y, float dr, float dg, float db, float k) {
		if (y >= px.length || x < 0 || x >= px[0].length || alpha(px[y][x]) == 0) return;
		er[y][x] += dr * k;
		eg[y][x] += dg * k;
		eb[y][x] += db * k;
	}

	private static int nearest(int[] pal, int rgb, Map<Integer, Integer> cache) {
		Integer c = cache.get(rgb);
		if (c != null) return c;
		int best = pal[0], bd = Integer.MAX_VALUE;
		for (int q : pal) {
			int d = dist(q, rgb);
			if (d < bd) {
				bd = d;
				best = q;
			}
		}
		cache.put(rgb, best);
		return best;
	}

	private static int[] gray(int[][] px, int n) {
		// gray levels spread between the darkest and the lightest pixel
		int lo = 255, hi = 0;
		for (int[] row : px) {
			for (int c : row) {
				if (alpha(c) == 0) continue;
				int l = luma(c);
				lo = Math.min(lo, l);
				hi = Math.max(hi, l);
			}
		}
		if (hi < lo) return new int[0];
		// gray pixels first, so the image is mapped by brightness
		for (int[] row : px) {
			for (int x = 0; x < row.length; x++) {
				if (alpha(row[x]) == 0) continue;
				int l = luma(row[x]);
				row[x] = 0xFF000000 | l << 16 | l << 8 | l;
			}
		}
		int[] pal = new int[n];
		for (int i = 0; i < n; i++) {
			int l = hi == lo ? lo : lo + Math.round((hi - lo) * i / (float) (n - 1));
			pal[i] = l << 16 | l << 8 | l;
		}
		return pal;
	}

	private static int luma(int c) {
		return clamp((int) Math.round(0.299 * ((c >> 16) & 255) + 0.587 * ((c >> 8) & 255) + 0.114 * (c & 255)));
	}

	/** Median cut to n colors, refined by a few k-means passes. */
	private static int[] medianCut(int[][] px, int n) {
		List<Integer> all = new ArrayList<>();
		for (int[] row : px) for (int c : row) if (alpha(c) != 0) all.add(c & 0xFFFFFF);
		if (all.isEmpty()) return new int[0];
		java.util.Set<Integer> distinct = new java.util.LinkedHashSet<>(all);
		if (distinct.size() <= n) return distinct.stream().mapToInt(Integer::intValue).toArray();
		List<int[]> boxes = new ArrayList<>();
		boxes.add(all.stream().mapToInt(Integer::intValue).toArray());
		while (boxes.size() < n) {
			// split the box with the widest channel range (weighted by size)
			int bi = -1, bch = 0;
			long bscore = -1;
			for (int i = 0; i < boxes.size(); i++) {
				int[] b = boxes.get(i);
				if (b.length < 2) continue;
				for (int ch = 0; ch < 3; ch++) {
					int sh = 16 - ch * 8, lo = 255, hi = 0;
					for (int c : b) {
						int v = (c >> sh) & 255;
						lo = Math.min(lo, v);
						hi = Math.max(hi, v);
					}
					long score = (long) (hi - lo) * (ch == 1 ? 4 : ch == 0 ? 3 : 2) * (long) Math.sqrt(b.length);
					if (hi > lo && score > bscore) {
						bscore = score;
						bi = i;
						bch = ch;
					}
				}
			}
			if (bi < 0) break;
			int[] b = boxes.remove(bi);
			int sh = 16 - bch * 8;
			Integer[] boxed = java.util.Arrays.stream(b).boxed().toArray(Integer[]::new);
			java.util.Arrays.sort(boxed, java.util.Comparator.comparingInt(c -> (c >> sh) & 255));
			int mid = boxed.length / 2;
			boxes.add(java.util.Arrays.stream(boxed, 0, mid).mapToInt(Integer::intValue).toArray());
			boxes.add(java.util.Arrays.stream(boxed, mid, boxed.length).mapToInt(Integer::intValue).toArray());
		}
		int[] pal = new int[boxes.size()];
		for (int i = 0; i < pal.length; i++) pal[i] = mean(boxes.get(i));
		int[] pts = all.stream().mapToInt(Integer::intValue).toArray();
		for (int it = 0; it < 6; it++) {
			long[] sr = new long[pal.length], sg = new long[pal.length], sb = new long[pal.length], cnt = new long[pal.length];
			for (int c : pts) {
				int k = 0, bd = Integer.MAX_VALUE;
				for (int j = 0; j < pal.length; j++) {
					int d = dist(pal[j], c);
					if (d < bd) {
						bd = d;
						k = j;
					}
				}
				sr[k] += (c >> 16) & 255;
				sg[k] += (c >> 8) & 255;
				sb[k] += c & 255;
				cnt[k]++;
			}
			for (int j = 0; j < pal.length; j++) {
				if (cnt[j] > 0) pal[j] = (int) (sr[j] / cnt[j]) << 16 | (int) (sg[j] / cnt[j]) << 8 | (int) (sb[j] / cnt[j]);
			}
		}
		return java.util.Arrays.stream(pal).distinct().toArray();
	}

	private static int mean(int[] b) {
		long r = 0, g = 0, bl = 0;
		for (int c : b) {
			r += (c >> 16) & 255;
			g += (c >> 8) & 255;
			bl += c & 255;
		}
		int n = Math.max(1, b.length);
		return (int) (r / n) << 16 | (int) (g / n) << 8 | (int) (bl / n);
	}

	// ------------------------------------------------------------------ fitting the command limit

	/**
	 * Merges runs of similar colors in the row until its command fits {@code limit}. Every new color in
	 * a row costs a color code, so fewer color changes = shorter command. Transparent pixels are kept.
	 * Returns 0 = untouched, 1 = simplified, 2 = still too long (the row has too many glyphs).
	 */
	static int fitRow(int[] row, ToIntFunction<int[]> cost, int limit) {
		if (cost.applyAsInt(row) <= limit) return 0;
		while (true) {
			// runs of equal visible colors; transparent pixels split nothing and are skipped
			List<int[]> runs = new ArrayList<>(); // {color, length, firstIndex}
			for (int x = 0; x < row.length; x++) {
				int c = row[x];
				if (alpha(c) == 0) continue;
				if (!runs.isEmpty() && runs.getLast()[0] == c) runs.getLast()[1]++;
				else runs.add(new int[]{c, 1, x});
			}
			if (runs.size() < 2) return 2;
			int bi = -1;
			long bs = Long.MAX_VALUE;
			for (int i = 0; i + 1 < runs.size(); i++) {
				int[] a = runs.get(i), b = runs.get(i + 1);
				long s = (long) dist(a[0] & 0xFFFFFF, b[0] & 0xFFFFFF) * Math.min(a[1], b[1]);
				if (s < bs) {
					bs = s;
					bi = i;
				}
			}
			int[] a = runs.get(bi), b = runs.get(bi + 1);
			int from = a[1] >= b[1] ? b[0] : a[0], to = a[1] >= b[1] ? a[0] : b[0];
			int start = a[1] >= b[1] ? b[2] : a[2];
			// recolor the shorter run (only its own pixels)
			int left = Math.min(a[1], b[1]);
			for (int x = start; x < row.length && left > 0; x++) {
				if (row[x] == from) {
					row[x] = to;
					left--;
				} else if (alpha(row[x]) != 0) break;
			}
			if (cost.applyAsInt(row) <= limit) return 1;
		}
	}
}
