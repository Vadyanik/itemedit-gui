package dev.itemeditgui;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.ItemStack;

import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The numbers behind the templates, kept forever in config/itemeditgui:
 * <ul>
 *   <li>total — every item ever edited through the mod gets the next number;</li>
 *   <li>series — per design (same name and lore templates): the 6th identical totem is number 6;</li>
 *   <li>ids — random codes that are never handed out twice.</li>
 * </ul>
 * Every edited item is also appended to a journal (journal.jsonl), so an id can be looked up later.
 */
public final class Ledger {
	private Ledger() {
	}

	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
	private static final SecureRandom RANDOM = new SecureRandom();

	private static final class Data {
		int total;
		Map<String, Integer> series = new HashMap<>();
		Set<String> ids = new HashSet<>();
	}

	private static Data data;

	/** Numbers an item would get if it were edited now; nothing is stored until {@link #commit}. */
	public static final class Issue {
		public final int total;
		public final int series;
		public final String seriesKey;
		/** Ids generated for this item, by format ("" = default), so one item shows one id per format. */
		public final Map<String, String> ids = new LinkedHashMap<>();
		/** Preview issues show sample ids and are never committed. */
		public final boolean preview;

		Issue(int total, int series, String seriesKey, boolean preview) {
			this.total = total;
			this.series = series;
			this.seriesKey = seriesKey;
			this.preview = preview;
		}

		public String id(String format) {
			return ids.computeIfAbsent(format == null ? "" : format, f -> preview ? sampleId(f, seriesKey) : newId(f, this));
		}
	}

	private static Path dir() {
		return Config.dir();
	}

	private static Data data() {
		if (data == null) {
			Path f = dir().resolve("ledger.json");
			try {
				if (Files.exists(f)) {
					try (Reader r = Files.newBufferedReader(f, StandardCharsets.UTF_8)) {
						data = GSON.fromJson(r, Data.class);
					}
				}
			} catch (Exception e) {
				ItemEditGui.LOGGER.warn("Ledger unreadable", e);
			}
			if (data == null) data = new Data();
			if (data.series == null) data.series = new HashMap<>();
			if (data.ids == null) data.ids = new HashSet<>();
		}
		return data;
	}

	public static int total() {
		return data().total;
	}

	public static int seriesCount(String key) {
		return data().series.getOrDefault(key, 0);
	}

	public static Issue peek(String seriesKey) {
		Data d = data();
		return new Issue(d.total + 1, d.series.getOrDefault(seriesKey, 0) + 1, seriesKey, false);
	}

	public static Issue preview(String seriesKey) {
		Data d = data();
		return new Issue(d.total + 1, d.series.getOrDefault(seriesKey, 0) + 1, seriesKey, true);
	}

	/** Stores the numbers of an edited item and writes it to the journal. */
	public static void commit(Issue is, Config.Preset resolved, ItemStack item) {
		if (is.preview) return;
		Data d = data();
		d.total = Math.max(d.total, is.total);
		d.series.merge(is.seriesKey, 1, Integer::sum);
		for (var e : is.ids.entrySet()) d.ids.add(e.getKey() + ":" + e.getValue());
		save();
		JsonObject j = new JsonObject();
		j.addProperty("time", System.currentTimeMillis());
		j.addProperty("total", is.total);
		j.addProperty("series", is.series);
		j.addProperty("design", is.seriesKey);
		JsonObject ids = new JsonObject();
		for (var e : is.ids.entrySet()) ids.addProperty(e.getKey().isEmpty() ? "default" : e.getKey(), e.getValue());
		j.add("ids", ids);
		if (resolved.setName) j.addProperty("name", resolved.clearName ? "" : resolved.name);
		if (resolved.setLore) j.add("lore", GSON.toJsonTree(resolved.lore));
		if (!item.isEmpty()) j.addProperty("item", BuiltInRegistries.ITEM.getKey(item.getItem()).toString());
		ServerData sd = Minecraft.getInstance().getCurrentServer();
		if (sd != null) j.addProperty("server", sd.ip);
		try {
			Files.createDirectories(dir());
			Files.writeString(dir().resolve("journal.jsonl"), new Gson().toJson(j) + "\n", StandardCharsets.UTF_8,
				StandardOpenOption.CREATE, StandardOpenOption.APPEND);
		} catch (Exception e) {
			ItemEditGui.LOGGER.warn("Journal write failed", e);
		}
	}

	private static void save() {
		try {
			Files.createDirectories(dir());
			try (Writer w = Files.newBufferedWriter(dir().resolve("ledger.json"), StandardCharsets.UTF_8)) {
				GSON.toJson(data(), w);
			}
		} catch (Exception e) {
			ItemEditGui.LOGGER.warn("Ledger save failed", e);
		}
	}

	/** Journal entries whose ids contain the text (case-insensitive), newest first. */
	public static List<JsonObject> find(String id) {
		List<JsonObject> out = new ArrayList<>();
		Path f = dir().resolve("journal.jsonl");
		if (!Files.exists(f) || id.isBlank()) return out;
		String q = id.trim().toUpperCase();
		try {
			for (String line : Files.readAllLines(f, StandardCharsets.UTF_8)) {
				if (line.isBlank()) continue;
				JsonObject j = com.google.gson.JsonParser.parseString(line).getAsJsonObject();
				if (!j.has("ids")) continue;
				for (var e : j.getAsJsonObject("ids").entrySet()) {
					if (e.getValue().getAsString().toUpperCase().equals(q)) {
						out.addFirst(j);
						break;
					}
				}
			}
		} catch (Exception e) {
			ItemEditGui.LOGGER.warn("Journal read failed", e);
		}
		return out;
	}

	// ------------------------------------------------------------------ ids

	/** Letters and digits that can't be mixed up (no 0/O, 1/I/L). */
	private static final String CODE = "ABCDEFGHJKMNPQRSTUVWXYZ23456789";

	private static String render(String format, long r) {
		String f = format == null ? "" : format.trim().toLowerCase();
		r = Math.abs(r);
		switch (f) {
			case "hex": {
				return String.format("%06X", r % 0x1000000L);
			}
			case "код": case "code": {
				StringBuilder b = new StringBuilder();
				for (int i = 0; i < 8; i++) {
					if (i == 4) b.append('-');
					b.append(CODE.charAt((int) (r % CODE.length())));
					r /= CODE.length();
				}
				return b.toString();
			}
			default: {
				int digits = 6;
				try {
					if (!f.isEmpty()) digits = Math.max(3, Math.min(12, Integer.parseInt(f)));
				} catch (NumberFormatException ignored) {
				}
				long min = (long) Math.pow(10, digits - 1), span = 9 * min;
				return Long.toString(min + r % span);
			}
		}
	}

	private static String newId(String format, Issue is) {
		Data d = data();
		for (int attempt = 0; attempt < 10000; attempt++) {
			String v = render(format, RANDOM.nextLong());
			String key = format + ":" + v;
			if (!d.ids.contains(key) && !is.ids.containsValue(v)) return v;
		}
		// the short format is full: fall back to a longer one
		return render("12", RANDOM.nextLong());
	}

	private static String sampleId(String format, String seed) {
		return render(format, new java.util.Random(seed.hashCode() * 31L + format.hashCode()).nextLong());
	}
}
