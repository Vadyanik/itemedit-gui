package dev.itemeditgui.art;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.itemeditgui.text.Fmt;

import java.io.InputStream;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * Pixel art for lore: loads a player's skin (or any picture), cuts the head / bust / full figure out
 * of it and writes every pixel as a colored glyph. Same colors in a row share one code.
 */
public final class PixelArt {
	private PixelArt() {
	}

	public static final HttpClient HTTP = HttpClient.newBuilder()
		.connectTimeout(Duration.ofSeconds(8))
		.followRedirects(HttpClient.Redirect.NORMAL)
		.build();

	/** ARGB pixels, [y][x]. Alpha 0 = transparent. */
	public record Picture(int[][] px) {
		public int w() {
			return px.length == 0 ? 0 : px[0].length;
		}

		public int h() {
			return px.length;
		}
	}

	public enum Source {
		FACE("Голова"), FACE_FLAT("Голова без слоя"), BUST("Бюст"), BODY("В полный рост"), IMAGE("Картинка");

		public final String title;

		Source(String t) {
			title = t;
		}
	}

	public enum Colors {
		HEX("Точные HEX"), REDUCED("Сжатые HEX"), VANILLA("16 цветов MC");

		public final String title;

		Colors(String t) {
			title = t;
		}
	}

	public enum Transparent {
		BG("Цвет фона"), SPACE("Пробелы"), SKIP("Обрезать");

		public final String title;

		Transparent(String t) {
			title = t;
		}
	}

	// ------------------------------------------------------------------ loading

	private static byte[] get(String url) throws Exception {
		HttpRequest req = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(15))
			.header("User-Agent", "ItemEditGui-mod").GET().build();
		HttpResponse<byte[]> r = HTTP.send(req, HttpResponse.BodyHandlers.ofByteArray());
		if (r.statusCode() / 100 != 2) throw new Exception("HTTP " + r.statusCode() + " — " + url);
		return r.body();
	}

	/** Skin texture URL of a licensed account, or null. */
	private static String skinUrl(String nick) throws Exception {
		String n = URLEncoder.encode(nick.trim(), StandardCharsets.UTF_8);
		byte[] prof;
		try {
			prof = get("https://api.mojang.com/users/profiles/minecraft/" + n);
		} catch (Exception e) {
			return null;
		}
		String id = JsonParser.parseString(new String(prof, StandardCharsets.UTF_8)).getAsJsonObject().get("id").getAsString();
		byte[] sess = get("https://sessionserver.mojang.com/session/minecraft/profile/" + id);
		JsonObject o = JsonParser.parseString(new String(sess, StandardCharsets.UTF_8)).getAsJsonObject();
		for (var el : o.getAsJsonArray("properties")) {
			JsonObject p = el.getAsJsonObject();
			if (!"textures".equals(p.get("name").getAsString())) continue;
			String json = new String(Base64.getDecoder().decode(p.get("value").getAsString()), StandardCharsets.UTF_8);
			JsonObject t = JsonParser.parseString(json).getAsJsonObject().getAsJsonObject("textures");
			if (t != null && t.has("SKIN")) return t.getAsJsonObject("SKIN").get("url").getAsString();
		}
		return null;
	}

	/** Downloads a skin by nickname: Mojang first, then public skin mirrors (they also know offline-mode skins sometimes). */
	public static CompletableFuture<Picture> loadSkin(String nick) {
		return CompletableFuture.supplyAsync(() -> {
			Exception last = null;
			List<String> urls = new ArrayList<>();
			try {
				String u = skinUrl(nick);
				if (u != null) urls.add(u);
			} catch (Exception e) {
				last = e;
			}
			String n = URLEncoder.encode(nick.trim(), StandardCharsets.UTF_8);
			urls.add("https://mc-heads.net/skin/" + n);
			urls.add("https://minotar.net/skin/" + n);
			for (String u : urls) {
				try {
					return decode(get(u));
				} catch (Exception e) {
					last = e;
				}
			}
			throw new RuntimeException("Скин не найден" + (last != null ? ": " + last.getMessage() : ""));
		});
	}

	/** Loads a picture from a URL or a file path. */
	public static CompletableFuture<Picture> loadImage(String where) {
		return CompletableFuture.supplyAsync(() -> {
			try {
				String w = where.trim();
				if (w.startsWith("http://") || w.startsWith("https://")) return decode(get(w));
				if (w.length() > 1 && (w.startsWith("\"") && w.endsWith("\"") || w.startsWith("'") && w.endsWith("'"))) w = w.substring(1, w.length() - 1);
				Path path = w.startsWith("file:") ? Path.of(URI.create(w.replace(" ", "%20"))) : Path.of(w.startsWith("~/") ? System.getProperty("user.home") + w.substring(1) : w);
				try (InputStream in = Files.newInputStream(path)) {
					return decode(in.readAllBytes());
				}
			} catch (Exception e) {
				String why = e instanceof java.nio.file.NoSuchFileException ? "файл не найден — " + e.getMessage()
					: e instanceof java.nio.file.InvalidPathException ? "это не путь к файлу и не ссылка" : e.getMessage();
				throw new RuntimeException("Не удалось открыть картинку: " + why);
			}
		});
	}

	/** PNG, JPEG, BMP, GIF, TGA, PSD. */
	private static Picture decode(byte[] data) throws Exception {
		return ImageConvert.decode(data);
	}

	// ------------------------------------------------------------------ cutting

	private static int at(Picture skin, int x, int y) {
		int s = skin.w() / 64; // HD skins
		if (s < 1) s = 1;
		int sx = x * s, sy = y * s;
		if (sy >= skin.h() || sx >= skin.w()) return 0;
		return skin.px()[sy][sx];
	}

	private static int alpha(int c) {
		return (c >>> 24) & 255;
	}

	private static int over(int base, int top) {
		int a = alpha(top);
		if (a == 0) return base;
		if (a == 255 || alpha(base) == 0) return top;
		float t = a / 255f;
		return 0xFF000000 | Fmt.lerp(base & 0xFFFFFF, top & 0xFFFFFF, t);
	}

	/** Copies a w×h block from the skin (with an optional overlay block) to the canvas. */
	private static void part(Picture skin, int[][] out, int sx, int sy, int ox, int oy, int w, int h, int dx, int dy, boolean mirror, boolean layer) {
		for (int y = 0; y < h; y++) {
			for (int x = 0; x < w; x++) {
				int rx = mirror ? w - 1 - x : x;
				int c = at(skin, sx + rx, sy + y);
				if (alpha(c) != 0) c |= 0xFF000000;
				if (layer && ox >= 0) c = over(c, at(skin, ox + rx, oy + y));
				if (dy + y < out.length && dx + x < out[0].length) out[dy + y][dx + x] = c;
			}
		}
	}

	private static boolean slim(Picture skin) {
		if (skin.h() < skin.w()) return false;
		return alpha(at(skin, 54, 20)) == 0 && alpha(at(skin, 55, 20)) == 0;
	}

	public static Picture cut(Picture skin, Source src, int imageWidth) {
		if (src == Source.IMAGE) return resize(skin, imageWidth);
		boolean modern = skin.h() >= skin.w(); // 64x64; old 64x32 skins have no left limbs and no body layers
		boolean layer = src != Source.FACE_FLAT;
		switch (src) {
			case FACE, FACE_FLAT -> {
				int[][] out = new int[8][8];
				part(skin, out, 8, 8, 40, 8, 8, 8, 0, 0, false, layer);
				return new Picture(out);
			}
			default -> {
				boolean slim = slim(skin);
				int aw = slim ? 3 : 4;
				int h = src == Source.BUST ? 16 : 32;
				int[][] out = new int[h][16];
				part(skin, out, 8, 8, 40, 8, 8, 8, 4, 0, false, true);
				// body
				part(skin, out, 20, 20, modern ? 20 : -1, 36, 8, 12, 4, 8, false, modern);
				// right arm (viewer's left)
				part(skin, out, 44, 20, modern ? 44 : -1, 36, aw, 12, 4 - aw, 8, false, modern);
				// left arm
				if (modern) part(skin, out, 36, 52, 52, 52, aw, 12, 12, 8, false, true);
				else part(skin, out, 44, 20, -1, 0, aw, 12, 12, 8, true, false);
				if (src == Source.BODY) {
					part(skin, out, 4, 20, modern ? 4 : -1, 36, 4, 12, 4, 20, false, modern);
					if (modern) part(skin, out, 20, 52, 4, 52, 4, 12, 8, 20, false, true);
					else part(skin, out, 4, 20, -1, 0, 4, 12, 8, 20, true, false);
				}
				return new Picture(out);
			}
		}
	}

	/** Box-filter resize to the given width (height keeps the aspect ratio). */
	public static Picture resize(Picture in, int w) {
		w = Math.max(1, Math.min(w, in.w()));
		int h = Math.max(1, Math.round(in.h() * (w / (float) in.w())));
		int[][] out = new int[h][w];
		for (int y = 0; y < h; y++) {
			for (int x = 0; x < w; x++) {
				int x0 = x * in.w() / w, x1 = Math.max(x0 + 1, (x + 1) * in.w() / w);
				int y0 = y * in.h() / h, y1 = Math.max(y0 + 1, (y + 1) * in.h() / h);
				long a = 0, r = 0, g = 0, b = 0, n = 0;
				for (int yy = y0; yy < y1; yy++) {
					for (int xx = x0; xx < x1; xx++) {
						int c = in.px()[yy][xx];
						int al = alpha(c);
						a += al;
						r += (long) ((c >> 16) & 255) * al;
						g += (long) ((c >> 8) & 255) * al;
						b += (long) (c & 255) * al;
						n++;
					}
				}
				if (a == 0) {
					out[y][x] = 0;
					continue;
				}
				int A = (int) (a / n);
				out[y][x] = (A < 100 ? 0 : 0xFF000000) | (int) (r / a) << 16 | (int) (g / a) << 8 | (int) (b / a);
			}
		}
		return new Picture(out);
	}

	public static Picture mirror(Picture p) {
		int[][] out = new int[p.h()][p.w()];
		for (int y = 0; y < p.h(); y++) for (int x = 0; x < p.w(); x++) out[y][x] = p.px()[y][p.w() - 1 - x];
		return new Picture(out);
	}

	// ------------------------------------------------------------------ text

	private static int nearestVanilla(int rgb) {
		int best = 15;
		long bd = Long.MAX_VALUE;
		for (int i = 0; i < 16; i++) {
			int c = Fmt.RGB[i];
			long dr = ((c >> 16) & 255) - ((rgb >> 16) & 255), dg = ((c >> 8) & 255) - ((rgb >> 8) & 255), db = (c & 255) - (rgb & 255);
			long d = 3 * dr * dr + 4 * dg * dg + 2 * db * db;
			if (d < bd) {
				bd = d;
				best = i;
			}
		}
		return best;
	}

	private static int reduce(int rgb) {
		int r = ((rgb >> 16) & 255) / 17 * 17, g = ((rgb >> 8) & 255) / 17 * 17, b = (rgb & 255) / 17 * 17;
		return (r << 16) | (g << 8) | b;
	}

	/**
	 * Lore lines for the picture. {@code spaces} is how many spaces are as wide as one glyph
	 * (used for transparent pixels in SPACE mode).
	 */
	public static List<String> toLines(Picture p, String glyph, Colors colors, Transparent tr, int bg, int spaces) {
		List<String> lines = new ArrayList<>();
		int top = 0, bottom = p.h() - 1;
		if (tr == Transparent.SKIP) {
			while (top <= bottom && rowEmpty(p, top)) top++;
			while (bottom >= top && rowEmpty(p, bottom)) bottom--;
		}
		for (int y = top; y <= bottom; y++) {
			StringBuilder sb = new StringBuilder();
			String last = null;
			int end = p.w();
			if (tr != Transparent.BG) {
				while (end > 0 && alpha(p.px()[y][end - 1]) == 0) end--;
			}
			for (int x = 0; x < end; x++) {
				int c = p.px()[y][x];
				if (alpha(c) == 0) {
					if (tr == Transparent.BG) {
						c = bg;
					} else {
						sb.append(" ".repeat(Math.max(1, spaces)));
						continue;
					}
				}
				int rgb = c & 0xFFFFFF;
				String code = switch (colors) {
					case VANILLA -> "&" + Fmt.CODES[nearestVanilla(rgb)];
					case REDUCED -> Fmt.color(reduce(rgb));
					default -> Fmt.color(rgb);
				};
				if (!code.equals(last)) {
					sb.append(code);
					last = code;
				}
				sb.append(glyph);
			}
			lines.add(sb.toString());
		}
		return lines;
	}

	private static boolean rowEmpty(Picture p, int y) {
		for (int x = 0; x < p.w(); x++) if (alpha(p.px()[y][x]) != 0) return false;
		return true;
	}

	/** The color a pixel will actually get, for the preview. */
	public static int shown(int argb, Colors colors) {
		int rgb = argb & 0xFFFFFF;
		return switch (colors) {
			case VANILLA -> Fmt.RGB[nearestVanilla(rgb)];
			case REDUCED -> reduce(rgb);
			default -> rgb;
		};
	}
}
