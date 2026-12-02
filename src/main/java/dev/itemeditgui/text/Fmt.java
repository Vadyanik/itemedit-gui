package dev.itemeditgui.text;

import dev.itemeditgui.Config;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.TextColor;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Legacy formatting codes as ItemEdit understands them: {@code &a}, {@code &l}, {@code &#RRGGBB},
 * {@code &x&R&R&G&G&B&B}, {@code <#RRGGBB>}; {@code §} works everywhere {@code &} does.
 * Parses them into components for the preview, writes components back into codes, builds gradients.
 */
public final class Fmt {
	private Fmt() {
	}

	/** The 16 Minecraft colors in code order. */
	public static final char[] CODES = "0123456789abcdef".toCharArray();
	public static final String[] COLOR_NAMES = {
		"Чёрный", "Тёмно-синий", "Тёмно-зелёный", "Тёмно-бирюзовый", "Тёмно-красный", "Фиолетовый", "Золотой", "Серый",
		"Тёмно-серый", "Синий", "Зелёный", "Бирюзовый", "Красный", "Розовый", "Жёлтый", "Белый"
	};
	public static final int[] RGB = {
		0x000000, 0x0000AA, 0x00AA00, 0x00AAAA, 0xAA0000, 0xAA00AA, 0xFFAA00, 0xAAAAAA,
		0x555555, 0x5555FF, 0x55FF55, 0x55FFFF, 0xFF5555, 0xFF55FF, 0xFFFF55, 0xFFFFFF
	};

	private static final Pattern STRIP = Pattern.compile(
		"(?i)[&§]x([&§][0-9a-f]){6}|[&§]#[0-9a-f]{6}|<#[0-9a-f]{6}>|[&§][0-9a-fk-or]");

	public static boolean isHex(char c) {
		return (c >= '0' && c <= '9') || (c >= 'a' && c <= 'f') || (c >= 'A' && c <= 'F');
	}

	private static boolean isMark(char c) {
		return c == '&' || c == '§';
	}

	/** Text without any formatting codes. */
	public static String strip(String s) {
		return s == null ? "" : STRIP.matcher(s).replaceAll("");
	}

	/** § is not allowed in chat, the server takes & instead. */
	public static String forSending(String s) {
		return s.replace('§', '&');
	}

	// ------------------------------------------------------------------ parsing

	public static MutableComponent parse(String s) {
		return parse(s, null);
	}

	/** Parses codes into a component. {@code defaultColor} is used until the first color code (null = inherit). */
	public static MutableComponent parse(String s, Integer defaultColor) {
		return parse(s, defaultColor, true);
	}

	/** UI text: only § codes are applied, & stays visible (for labels that show codes). */
	public static MutableComponent ui(String s) {
		return parse(s, null, false);
	}

	public static MutableComponent parse(String s, Integer defaultColor, boolean amp) {
		Style base = Style.EMPTY;
		if (Config.get().previewNoItalic) base = base.withItalic(false);
		if (defaultColor != null) base = base.withColor(defaultColor);
		MutableComponent out = Component.empty();
		if (s == null || s.isEmpty()) return out;
		StringBuilder buf = new StringBuilder();
		Style cur = base;
		int n = s.length();
		for (int i = 0; i < n; i++) {
			char c = s.charAt(i);
			Style next = null;
			int skip = 0;
			if ((c == '§' || (amp && c == '&')) && i + 1 < n) {
				char k = Character.toLowerCase(s.charAt(i + 1));
				if (k == '#' && hex6(s, i + 2)) {
					next = base.withColor(Integer.parseInt(s.substring(i + 2, i + 8), 16));
					skip = 7;
				} else if (k == 'x' && i + 13 < n && bukkitHex(s, i + 2)) {
					StringBuilder h = new StringBuilder();
					for (int j = 0; j < 6; j++) h.append(s.charAt(i + 3 + j * 2));
					next = base.withColor(Integer.parseInt(h.toString(), 16));
					skip = 13;
				} else {
					int idx = "0123456789abcdef".indexOf(k);
					if (idx >= 0) {
						next = base.withColor(RGB[idx]);
						skip = 1;
					} else {
						switch (k) {
							case 'l' -> next = cur.withBold(true);
							case 'o' -> next = cur.withItalic(true);
							case 'n' -> next = cur.withUnderlined(true);
							case 'm' -> next = cur.withStrikethrough(true);
							case 'k' -> next = cur.withObfuscated(true);
							case 'r' -> next = base;
							default -> {
							}
						}
						if (next != null) skip = 1;
					}
				}
			} else if (amp && c == '<' && i + 8 < n && s.charAt(i + 1) == '#' && hex6(s, i + 2) && s.charAt(i + 8) == '>') {
				next = cur.withColor(Integer.parseInt(s.substring(i + 2, i + 8), 16));
				skip = 8;
			}
			if (next != null) {
				if (!buf.isEmpty()) {
					out.append(Component.literal(buf.toString()).withStyle(cur));
					buf.setLength(0);
				}
				cur = next;
				i += skip;
			} else {
				buf.append(c);
			}
		}
		if (!buf.isEmpty()) out.append(Component.literal(buf.toString()).withStyle(cur));
		return out;
	}

	private static boolean hex6(String s, int from) {
		if (from + 6 > s.length()) return false;
		for (int i = from; i < from + 6; i++) if (!isHex(s.charAt(i))) return false;
		return true;
	}

	private static boolean bukkitHex(String s, int from) {
		if (from + 12 > s.length()) return false;
		for (int j = 0; j < 6; j++) {
			if (!isMark(s.charAt(from + j * 2)) || !isHex(s.charAt(from + j * 2 + 1))) return false;
		}
		return true;
	}

	// ------------------------------------------------------------------ writing

	/** The configured way of writing a hex color. */
	public static String hex(int rgb) {
		String h = String.format(Locale.ROOT, "%06X", rgb & 0xFFFFFF);
		return switch (Config.get().hexFormat) {
			case "BUKKIT" -> {
				StringBuilder b = new StringBuilder("&x");
				for (char c : h.toCharArray()) b.append('&').append(c);
				yield b.toString();
			}
			case "MINI" -> "<#" + h + ">";
			default -> "&#" + h;
		};
	}

	/** Shortest code for a color: a vanilla code when the color is one of the 16, else hex. */
	public static String color(int rgb) {
		rgb &= 0xFFFFFF;
		for (int i = 0; i < 16; i++) if (RGB[i] == rgb) return "&" + CODES[i];
		return hex(rgb);
	}

	public static String formats(Style s) {
		StringBuilder b = new StringBuilder();
		if (s.isBold()) b.append("&l");
		if (s.isItalic()) b.append("&o");
		if (s.isUnderlined()) b.append("&n");
		if (s.isStrikethrough()) b.append("&m");
		if (s.isObfuscated()) b.append("&k");
		return b.toString();
	}

	/** Turns an item's name or lore line back into codes so it can be edited. */
	public static String toLegacy(Component c) {
		if (c == null) return "";
		StringBuilder sb = new StringBuilder();
		Style[] prev = {null};
		c.visit((style, text) -> {
			if (text.isEmpty()) return Optional.empty();
			if (prev[0] == null || !sameLook(prev[0], style)) {
				TextColor col = style.getColor();
				String codes;
				if (col != null) codes = color(col.getValue());
				else codes = prev[0] == null ? "" : "&r";
				codes += formats(style);
				sb.append(codes);
				prev[0] = style;
			}
			sb.append(text);
			return Optional.empty();
		}, Style.EMPTY);
		return sb.toString();
	}

	/**
	 * What a line looks like on screen, independent of how the codes are written: per character the
	 * color and formats. "&7", "§7", "&#AAAAAA" and the server's own JSON all give the same result;
	 * empty segments, "&r" and trailing resets don't matter.
	 */
	public static String look(Component c) {
		StringBuilder sb = new StringBuilder();
		c.visit((style, text) -> {
			if (text.isEmpty()) return Optional.empty();
			TextColor col = style.getColor();
			String st = (col == null ? "-" : Integer.toHexString(col.getValue() & 0xFFFFFF))
				+ (style.isBold() ? "b" : "") + (style.isItalic() ? "i" : "") + (style.isUnderlined() ? "u" : "")
				+ (style.isStrikethrough() ? "s" : "") + (style.isObfuscated() ? "o" : "");
			text.codePoints().forEach(cp -> {
				// a space only shows its color when underlined or struck through
				String k = cp == ' ' && !style.isUnderlined() && !style.isStrikethrough() ? "" : st;
				sb.append('[').append(k).append(']').appendCodePoint(cp);
			});
			return Optional.empty();
		}, Style.EMPTY);
		return sb.toString();
	}

	public static String look(String codes) {
		return look(parse(codes == null ? "" : codes, null));
	}

	private static boolean sameLook(Style a, Style b) {
		return java.util.Objects.equals(a.getColor(), b.getColor()) && a.isBold() == b.isBold() && a.isItalic() == b.isItalic()
			&& a.isUnderlined() == b.isUnderlined() && a.isStrikethrough() == b.isStrikethrough() && a.isObfuscated() == b.isObfuscated();
	}

	// ------------------------------------------------------------------ gradients

	public static int lerp(int a, int b, float t) {
		int r = (int) (((a >> 16) & 255) + (((b >> 16) & 255) - ((a >> 16) & 255)) * t + 0.5f);
		int g = (int) (((a >> 8) & 255) + (((b >> 8) & 255) - ((a >> 8) & 255)) * t + 0.5f);
		int bl = (int) ((a & 255) + ((b & 255) - (a & 255)) * t + 0.5f);
		return (r << 16) | (g << 8) | bl;
	}

	/** Color at position t (0..1) along the stops. */
	public static int sample(List<Integer> stops, float t) {
		if (stops.size() == 1) return stops.getFirst();
		t = Math.max(0, Math.min(1, t));
		float f = t * (stops.size() - 1);
		int i = Math.min((int) f, stops.size() - 2);
		return lerp(stops.get(i), stops.get(i + 1), f - i);
	}

	public static int hsv(float h, float s, float v) {
		h = (h % 1f + 1f) % 1f;
		float c = v * s;
		float x = c * (1 - Math.abs((h * 6) % 2 - 1));
		float m = v - c;
		float r, g, b;
		switch ((int) (h * 6)) {
			case 0 -> { r = c; g = x; b = 0; }
			case 1 -> { r = x; g = c; b = 0; }
			case 2 -> { r = 0; g = c; b = x; }
			case 3 -> { r = 0; g = x; b = c; }
			case 4 -> { r = x; g = 0; b = c; }
			default -> { r = c; g = 0; b = x; }
		}
		return (Math.round((r + m) * 255) << 16) | (Math.round((g + m) * 255) << 8) | Math.round((b + m) * 255);
	}

	/** {h, s, v} of an RGB color. */
	public static float[] toHsv(int rgb) {
		float r = ((rgb >> 16) & 255) / 255f, g = ((rgb >> 8) & 255) / 255f, b = (rgb & 255) / 255f;
		float max = Math.max(r, Math.max(g, b)), min = Math.min(r, Math.min(g, b)), d = max - min;
		float h = 0;
		if (d > 0) {
			if (max == r) h = ((g - b) / d) % 6;
			else if (max == g) h = (b - r) / d + 2;
			else h = (r - g) / d + 4;
			h /= 6;
			if (h < 0) h += 1;
		}
		return new float[]{h, max == 0 ? 0 : d / max, max};
	}

	/**
	 * Colors plain text with a gradient. Spaces get no code of their own (unless underlined or struck
	 * through), repeated colors are merged and {@code step} letters share one color, which keeps the
	 * command short. {@code formats} ("&l&o"...) is repeated after every color, because a color code resets them.
	 */
	public static String gradient(String plain, List<Integer> stops, String formats, int step) {
		plain = strip(plain);
		int[] cps = plain.codePoints().toArray();
		int visible = 0;
		for (int cp : cps) if (!Character.isWhitespace(cp)) visible++;
		boolean spacesNeedColor = formats.contains("n") || formats.contains("m");
		StringBuilder sb = new StringBuilder();
		String last = null;
		int vi = 0;
		step = Math.max(1, step);
		for (int cp : cps) {
			boolean space = Character.isWhitespace(cp);
			if (space && !spacesNeedColor) {
				sb.appendCodePoint(cp);
				continue;
			}
			int group = (vi / step) * step;
			float t = visible <= 1 ? 0 : (float) group / (visible - 1);
			String code = hex(sample(stops, t)) + formats;
			if (!code.equals(last)) {
				sb.append(code);
				last = code;
			}
			sb.appendCodePoint(cp);
			if (!space) vi++;
		}
		return sb.toString();
	}

	public static List<Integer> rainbow(int n) {
		List<Integer> l = new ArrayList<>();
		for (int i = 0; i < n; i++) l.add(hsv(i / (float) n, 0.75f, 1f));
		return l;
	}

	/** Smallest letter group that keeps {@code prefix + gradient} within {@code max} characters; 1 when it fits already. */
	public static int fitStep(String prefix, String plain, List<Integer> stops, String formats, int max) {
		if (max <= 0) return 1;
		int len = strip(plain).length();
		for (int step = 1; step <= Math.max(1, len); step++) {
			if (prefix.length() + gradient(plain, stops, formats, step).length() <= max) return step;
		}
		return Math.max(1, len);
	}

	/** Every formatting flag code from a "&l&o" string, as a lower-case set of letters. */
	public static String formatLetters(String formats) {
		StringBuilder b = new StringBuilder();
		for (int i = 0; i + 1 < formats.length(); i++) {
			if (isMark(formats.charAt(i))) b.append(Character.toLowerCase(formats.charAt(i + 1)));
		}
		return b.toString();
	}

	public static String hexString(int rgb) {
		return String.format(Locale.ROOT, "#%06X", rgb & 0xFFFFFF);
	}

	public static Integer parseHex(String s) {
		if (s == null) return null;
		s = s.trim();
		if (s.startsWith("&#")) s = s.substring(2);
		if (s.startsWith("#")) s = s.substring(1);
		if (s.length() == 3) s = "" + s.charAt(0) + s.charAt(0) + s.charAt(1) + s.charAt(1) + s.charAt(2) + s.charAt(2);
		if (s.length() != 6) return null;
		try {
			return Integer.parseInt(s, 16);
		} catch (NumberFormatException e) {
			return null;
		}
	}

	public static ChatFormatting formatting(char code) {
		return ChatFormatting.getByCode(code);
	}
}
