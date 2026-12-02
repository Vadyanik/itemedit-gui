package dev.itemeditgui.models;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.itemeditgui.Config;
import dev.itemeditgui.ItemEditGui;
import dev.itemeditgui.art.PixelArt;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomModelData;

import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.function.Predicate;

/**
 * Catalog of the PepeLand resource pack models (pplpack.wiki). A model is a custom_model_data
 * string; the server plugin puts it on the held item with /custommodel. The catalog is downloaded
 * from the wiki API, cached on disk, and falls back to a copy shipped with the mod.
 */
public final class Models {
	private Models() {
	}

	public static final String API = "https://pplpack.wiki/api/models?page=0&take=5000";

	public record Model(int id, String name, List<String> categories, String season, List<String> items) {
		public String search() {
			return (name + " " + String.join(" ", categories) + " " + season + " " + String.join(" ", items)).toLowerCase(Locale.ROOT);
		}
	}

	private static volatile List<Model> models = List.of();
	private static volatile String status = "";
	private static volatile boolean loading;

	public static List<Model> all() {
		return models;
	}

	public static String status() {
		return status;
	}

	public static boolean loading() {
		return loading;
	}

	private static Path cache() {
		return Config.dir().resolve("models.json");
	}

	/** Loads the cache (or the bundled copy) right away and refreshes from the internet in the background. */
	public static void init() {
		try {
			if (Files.exists(cache())) {
				models = parse(Files.readString(cache(), StandardCharsets.UTF_8));
				status = "Из кэша: " + models.size();
			} else {
				try (InputStream in = Models.class.getResourceAsStream("/assets/itemeditgui/models.json")) {
					if (in != null) {
						models = parse(new String(in.readAllBytes(), StandardCharsets.UTF_8));
						status = "Встроенный список: " + models.size();
					}
				}
			}
		} catch (Exception e) {
			ItemEditGui.LOGGER.warn("Model cache unreadable", e);
		}
		refresh();
	}

	public static CompletableFuture<Void> refresh() {
		if (loading) return CompletableFuture.completedFuture(null);
		loading = true;
		return CompletableFuture.runAsync(() -> {
			try {
				HttpRequest req = HttpRequest.newBuilder(URI.create(API)).timeout(Duration.ofSeconds(20))
					.header("User-Agent", "ItemEditGui-mod").GET().build();
				HttpResponse<String> r = PixelArt.HTTP.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
				if (r.statusCode() / 100 != 2) throw new Exception("HTTP " + r.statusCode());
				List<Model> list = parse(r.body());
				if (list.isEmpty()) throw new Exception("пустой ответ");
				models = list;
				Files.createDirectories(Config.dir());
				Files.writeString(cache(), r.body(), StandardCharsets.UTF_8);
				status = "Обновлено с pplpack.wiki: " + list.size();
			} catch (Exception e) {
				status = "Не удалось обновить (" + e.getMessage() + "), " + models.size() + " в списке";
			} finally {
				loading = false;
			}
		});
	}

	private static List<Model> parse(String json) {
		JsonElement root = JsonParser.parseString(json);
		JsonArray data = root.isJsonArray() ? root.getAsJsonArray() : root.getAsJsonObject().getAsJsonArray("data");
		List<Model> out = new ArrayList<>();
		for (JsonElement el : data) {
			JsonObject o = el.getAsJsonObject();
			List<String> cats = new ArrayList<>();
			if (o.has("category") && o.get("category").isJsonArray()) {
				for (JsonElement c : o.getAsJsonArray("category")) cats.add(c.getAsJsonObject().get("name").getAsString());
			}
			String season = "";
			if (o.has("season") && o.get("season").isJsonObject()) season = o.getAsJsonObject("season").get("name").getAsString();
			List<String> items = new ArrayList<>();
			if (o.has("acceptable_items") && o.get("acceptable_items").isJsonArray()) {
				for (JsonElement c : o.getAsJsonArray("acceptable_items")) items.add(c.getAsJsonObject().get("name").getAsString());
			}
			out.add(new Model(o.has("id") ? o.get("id").getAsInt() : out.size(), o.get("name").getAsString(), cats, season, items));
		}
		return Collections.unmodifiableList(out);
	}

	public static List<String> categories() {
		Set<String> s = new LinkedHashSet<>();
		for (Model m : models) s.addAll(m.categories());
		return new ArrayList<>(s);
	}

	public static List<String> seasons() {
		Set<String> s = new LinkedHashSet<>();
		for (Model m : models) if (!m.season().isEmpty()) s.add(m.season());
		return new ArrayList<>(s);
	}

	public static Model byName(String name) {
		for (Model m : models) if (m.name().equals(name)) return m;
		return null;
	}

	// ------------------------------------------------------------------ item names from the wiki → items

	private static final String[][] COLORS = {
		{"светло-сер", "light_gray"}, {"бел", "white"}, {"оранжев", "orange"}, {"пурпурн", "magenta"}, {"голуб", "light_blue"},
		{"жёлт", "yellow"}, {"желт", "yellow"}, {"лаймов", "lime"}, {"розов", "pink"}, {"сер", "gray"}, {"бирюзов", "cyan"},
		{"фиолетов", "purple"}, {"син", "blue"}, {"коричнев", "brown"}, {"зелён", "green"}, {"зелен", "green"},
		{"красн", "red"}, {"чёрн", "black"}, {"черн", "black"}
	};

	private static String color(String n) {
		for (String[] c : COLORS) if (n.startsWith(c[0])) return c[1];
		return null;
	}

	/** Which items a wiki item name ("Меч", "Красная шерсть"...) stands for. */
	public static Predicate<ItemStack> itemMatcher(String ruName) {
		String n = ruName.toLowerCase(Locale.ROOT).trim();
		switch (n) {
			case "меч": return s -> s.is(ItemTags.SWORDS);
			case "кирка": return s -> s.is(ItemTags.PICKAXES);
			case "топор": return s -> s.is(ItemTags.AXES);
			case "лопата": return s -> s.is(ItemTags.SHOVELS);
			case "мотыга": return s -> s.is(ItemTags.HOES);
			case "копьё": case "копье": return s -> s.is(ItemTags.SPEARS);
			case "фонарь": return s -> id(s).endsWith("lantern");
			case "медный люк": return s -> id(s).contains("copper_trapdoor");
			default: {
				Item it = representative(ruName);
				return it == Items.AIR ? s -> false : s -> s.is(it);
			}
		}
	}

	private static String id(ItemStack s) {
		return BuiltInRegistries.ITEM.getKey(s.getItem()).getPath();
	}

	private static Item item(String path) {
		Item it = BuiltInRegistries.ITEM.getValue(Identifier.withDefaultNamespace(path));
		return it == null ? Items.AIR : it;
	}

	/** One item to draw for a wiki item name. */
	public static Item representative(String ruName) {
		String n = ruName.toLowerCase(Locale.ROOT).trim();
		String path = switch (n) {
			case "вырезанная тыква" -> "carved_pumpkin";
			case "тотем бессмертия" -> "totem_of_undying";
			case "золотая морковь" -> "golden_carrot";
			case "меч" -> "iron_sword";
			case "кирка" -> "iron_pickaxe";
			case "топор" -> "iron_axe";
			case "лопата" -> "iron_shovel";
			case "мотыга" -> "iron_hoe";
			case "копьё", "копье" -> "iron_spear";
			case "бутылочка мёда", "бутылочка меда" -> "honey_bottle";
			case "палка" -> "stick";
			case "щит" -> "shield";
			case "булава" -> "mace";
			case "лук" -> "bow";
			case "арбалет" -> "crossbow";
			case "фонарь" -> "lantern";
			case "козий рог" -> "goat_horn";
			case "книга" -> "book";
			case "книга с пером" -> "writable_book";
			case "подзорная труба" -> "spyglass";
			case "компас" -> "compass";
			case "медный люк" -> "copper_trapdoor";
			case "тыквенный пирог" -> "pumpkin_pie";
			case "заряд ветра" -> "wind_charge";
			case "бумага" -> "paper";
			case "ведро с рыхлым снегом" -> "powder_snow_bucket";
			case "сладкие ягоды" -> "sweet_berries";
			case "жареная курица" -> "cooked_chicken";
			case "ведро молока" -> "milk_bucket";
			case "хвоя" -> "spruce_leaves";
			default -> {
				String c = color(n);
				if (c != null && n.endsWith("стекло")) yield c + "_stained_glass";
				if (c != null && n.endsWith("шерсть")) yield c + "_wool";
				if (c != null && n.endsWith("краситель")) yield c + "_dye";
				yield "";
			}
		};
		return path.isEmpty() ? Items.AIR : item(path);
	}

	public static boolean fits(Model m, ItemStack s) {
		if (s.isEmpty()) return false;
		for (String i : m.items()) if (itemMatcher(i).test(s)) return true;
		return false;
	}

	/** An item that shows the model: the held item when it fits, else the first allowed item, with the model string set. */
	public static ItemStack preview(Model m, ItemStack held) {
		ItemStack base;
		if (fits(m, held)) {
			base = held.copyWithCount(1);
		} else {
			Item it = Items.AIR;
			for (String i : m.items()) {
				it = representative(i);
				if (it != Items.AIR) break;
			}
			base = new ItemStack(it == Items.AIR ? Items.PAPER : it);
		}
		base.set(DataComponents.CUSTOM_MODEL_DATA, new CustomModelData(List.of(), List.of(), List.of(m.name()), List.of()));
		return base;
	}
}
