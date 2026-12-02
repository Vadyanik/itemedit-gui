package dev.itemeditgui;

import dev.itemeditgui.text.Fmt;
import net.minecraft.client.Minecraft;
import net.minecraft.world.item.ItemStack;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Variables in preset names and lore, filled in when the preset is applied:
 * <pre>
 * {ник}               your nickname
 * {дата} {дата:формат} today, e.g. {дата:dd MMMM yyyy}
 * {время}             HH:mm
 * {предмет}           the item's own name ("Тотем бессмертия")
 * {общий[:формат]}    number among everything you ever edited
 * {серия[:формат]}    number among items with this exact design
 * {id[:формат]}       random code never given twice: {id} 6 digits, {id:8}, {id:hex}, {id:код}
 * {редкость[:общий]}  a badge for special numbers (1, 7, 777, 100, 121...), empty otherwise
 * number formats: 000 (zero padded), рим, круг, степень
 * </pre>
 * A lore line that holds only {редкость} disappears when the number isn't special.
 */
public final class Templates {
	private Templates() {
	}

	public static final Pattern VAR = Pattern.compile("\\{(ник|nick|дата|date|время|time|предмет|item|общий|total|серия|series|id|редкость|rarity)(?::([^}]*))?}");

	public static boolean has(String s) {
		return s != null && VAR.matcher(s).find();
	}

	public static boolean has(Config.Preset p) {
		if (p.setName && !p.clearName && has(p.name)) return true;
		if (p.setLore) for (String l : p.lore) if (has(l)) return true;
		return false;
	}

	/** Design key: the same name and lore templates make the same series. */
	public static String seriesKey(Config.Preset p) {
		StringBuilder b = new StringBuilder();
		if (p.setName) b.append(p.clearName ? "" : Fmt.strip(p.name).trim());
		b.append('\u0001');
		if (p.setLore) for (String l : p.lore) b.append(Fmt.strip(l).trim()).append('\u0002');
		return Integer.toHexString(b.toString().hashCode()) + ":" + b.length();
	}

	// ------------------------------------------------------------------ filling in

	public static String resolve(String s, Ledger.Issue is, ItemStack item) {
		if (s == null || !has(s)) return s;
		Matcher m = VAR.matcher(s);
		StringBuilder out = new StringBuilder();
		while (m.find()) {
			String name = m.group(1), arg = m.group(2) == null ? "" : m.group(2).trim();
			m.appendReplacement(out, Matcher.quoteReplacement(value(name, arg, is, item)));
		}
		m.appendTail(out);
		return out.toString();
	}

	private static String value(String name, String arg, Ledger.Issue is, ItemStack item) {
		Minecraft mc = Minecraft.getInstance();
		LocalDateTime now = LocalDateTime.now();
		Locale ru = Locale.forLanguageTag("ru");
		return switch (name) {
			case "ник", "nick" -> mc.getUser().getName();
			case "дата", "date" -> {
				try {
					yield now.format(DateTimeFormatter.ofPattern(arg.isEmpty() ? "dd.MM.yyyy" : arg, ru));
				} catch (Exception e) {
					yield now.format(DateTimeFormatter.ofPattern("dd.MM.yyyy"));
				}
			}
			case "время", "time" -> now.format(DateTimeFormatter.ofPattern(arg.isEmpty() ? "HH:mm" : arg, ru));
			case "предмет", "item" -> item == null || item.isEmpty() ? "" : item.getItemName().getString();
			case "общий", "total" -> number(is.total, arg);
			case "серия", "series" -> number(is.series, arg);
			case "id" -> is.id(arg);
			case "редкость", "rarity" -> rarity(arg.equals("общий") || arg.equals("total") ? is.total : is.series);
			default -> "";
		};
	}

	public static String number(int n, String format) {
		String f = format.toLowerCase(Locale.ROOT);
		if (!f.isEmpty() && f.chars().allMatch(c -> c == '0')) return String.format("%0" + f.length() + "d", n);
		return switch (f) {
			case "рим", "roman" -> roman(n);
			case "круг", "circle" -> n >= 1 && n <= 20 ? String.valueOf((char) (0x2460 + n - 1)) : String.valueOf(n);
			case "степень", "sup" -> superscript(n);
			default -> String.valueOf(n);
		};
	}

	private static String roman(int n) {
		if (n <= 0 || n >= 4000) return String.valueOf(n);
		int[] v = {1000, 900, 500, 400, 100, 90, 50, 40, 10, 9, 5, 4, 1};
		String[] r = {"M", "CM", "D", "CD", "C", "XC", "L", "XL", "X", "IX", "V", "IV", "I"};
		StringBuilder b = new StringBuilder();
		for (int i = 0; i < v.length; i++) while (n >= v[i]) {
			b.append(r[i]);
			n -= v[i];
		}
		return b.toString();
	}

	private static String superscript(int n) {
		String sup = "⁰¹²³⁴⁵⁶⁷⁸⁹";
		StringBuilder b = new StringBuilder();
		for (char c : String.valueOf(n).toCharArray()) b.append(sup.charAt(c - '0'));
		return b.toString();
	}

	/** Badge for a special number, "" for an ordinary one. */
	public static String rarity(int n) {
		String s = String.valueOf(n);
		if (n == 1) return "&c&l✦ Первый экземпляр ✦";
		if (n >= 7 && s.chars().allMatch(c -> c == '7')) return "&6&l✦ Счастливый номер ✦";
		if (s.length() >= 2 && s.chars().distinct().count() == 1) return "&6✦ Легендарный номер";
		if (n >= 10 && s.matches("[1-9]0+")) return "&d✦ Юбилейный номер";
		if (s.length() >= 3 && new StringBuilder(s).reverse().toString().equals(s)) return "&b✦ Зеркальный номер";
		if (n <= 10) return "&e✦ Ранний экземпляр";
		return "";
	}

	/** The preset with every variable filled in (lines that become empty rarity lines are dropped). */
	public static Config.Preset resolve(Config.Preset p, Ledger.Issue is, ItemStack item) {
		Config.Preset r = p.copy();
		r.id = p.id;
		if (r.setName && !r.clearName) r.name = resolve(p.name, is, item);
		if (r.setLore) {
			List<String> lore = new ArrayList<>();
			for (String l : p.lore) {
				String v = resolve(l, is, item);
				if (has(l) && onlyRarity(l) && Fmt.strip(v).isBlank()) continue;
				lore.add(v);
			}
			r.lore = lore;
		}
		return r;
	}

	private static boolean onlyRarity(String line) {
		String rest = VAR.matcher(line).replaceAll(mr -> mr.group(1).startsWith("ред") || mr.group(1).equals("rarity") ? "" : "X");
		return Fmt.strip(rest).isBlank();
	}

	// ------------------------------------------------------------------ recognizing

	/** A regex that matches any text the template can turn into (codes stripped). */
	private static Pattern pattern(String template) {
		String t = Fmt.strip(template);
		Matcher m = VAR.matcher(t);
		StringBuilder re = new StringBuilder();
		int last = 0;
		while (m.find()) {
			re.append(Pattern.quote(t.substring(last, m.start()))).append(".*?");
			last = m.end();
		}
		re.append(Pattern.quote(t.substring(last)));
		return Pattern.compile(re.toString(), Pattern.DOTALL);
	}

	/** True when {@code text} (with codes) could have come from {@code template}. */
	public static boolean matches(String template, String text) {
		if (!has(template)) return Fmt.strip(template).equals(Fmt.strip(text));
		return pattern(template).matcher(Fmt.strip(text)).matches();
	}

	/** Lore check that allows rarity-only lines to be missing. */
	public static boolean loreMatches(List<String> template, List<String> lore) {
		StringBuilder re = new StringBuilder();
		for (String l : template) {
			if (has(l) && onlyRarity(l)) re.append("(?:[^\\n]*\\n)?");
			else re.append(has(l) ? pattern(l).pattern() : Pattern.quote(Fmt.strip(l))).append("\\n");
		}
		StringBuilder text = new StringBuilder();
		for (String l : lore) text.append(Fmt.strip(l)).append('\n');
		return Pattern.compile(re.toString(), Pattern.DOTALL).matcher(text).matches();
	}

	// ------------------------------------------------------------------ applying

	/** What applying a preset to an item would do. */
	public record Prepared(Config.Preset resolved, List<String> commands, Ledger.Issue issue) {
	}

	public static Prepared prepare(Config.Preset p, ItemStack item) {
		Ledger.Issue is = Ledger.peek(seriesKey(p));
		Config.Preset r = resolve(p, is, item);
		return new Prepared(r, Ie.plan(r, item), is);
	}

	public static Prepared preview(Config.Preset p, ItemStack item) {
		Ledger.Issue is = Ledger.preview(seriesKey(p));
		Config.Preset r = resolve(p, is, item);
		return new Prepared(r, Ie.plan(r, item), is);
	}

	/** Records the numbers when the prepared commands are about to be sent. */
	public static void commit(Prepared prep, ItemStack item) {
		if (prep.commands().isEmpty()) return;
		boolean renames = false;
		for (String c : prep.commands()) if (c.contains(" rename ") || c.contains(" lore ")) renames = true;
		if (renames) Ledger.commit(prep.issue(), prep.resolved(), item);
	}

	/** Fills in variables typed straight into the name/lore tabs (not through a preset). */
	public static List<String> resolveCommands(List<String> cmds, ItemStack item) {
		boolean any = false;
		for (String c : cmds) any |= has(c);
		if (!any) return cmds;
		Config.Preset pseudo = new Config.Preset();
		pseudo.setLore = true;
		pseudo.lore = new ArrayList<>(cmds);
		Ledger.Issue is = Ledger.peek(seriesKey(pseudo));
		List<String> out = new ArrayList<>();
		for (String c : cmds) out.add(resolve(c, is, item));
		Config.Preset done = new Config.Preset();
		done.setLore = true;
		done.lore = out;
		Ledger.commit(is, done, item);
		return out;
	}

	public static final String HELP = """
		§fПеременные (в названии и описании пресета):
		§d{ник} §7— твой ник
		§d{дата} §7— 02.12.2026, §d{дата:dd MMMM yyyy} §7— 02 декабря 2026
		§d{время} §7— 14:05
		§d{предмет} §7— ванильное имя предмета
		§d{общий} §7— номер среди всех твоих переименований
		§d{серия} §7— номер среди предметов с этим же оформлением
		§d{id} §7— уникальный код из 6 цифр, никогда не повторяется
		§d{id:8} {id:hex} {id:код} §7— 8 цифр, A3F91C, K7QM-29XA
		§d{редкость} §7— метка для особых номеров серии (1, 7, 777, 100, 121…)
		§fФорматы номера: §d{серия:000} §7→ 007, §d:рим §7→ VII, §d:круг §7→ ⑦, §d:степень §7→ ⁷""";
}
