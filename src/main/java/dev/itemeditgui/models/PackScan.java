package dev.itemeditgui.models;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.itemeditgui.ItemEditGui;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;

import java.io.Reader;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Reads the enabled resource packs: every item definition (assets/x/items/*.json) that selects on
 * custom_model_data strings tells which model names exist, on which items, and which model files
 * they use. With no such pack the list is empty and the Models tab is hidden.
 */
public final class PackScan {
	private PackScan() {
	}

	public static final class Entry {
		public final String name;
		public final Set<Item> items = new LinkedHashSet<>();
		public final Set<Identifier> modelFiles = new LinkedHashSet<>();
		public final Set<String> packs = new LinkedHashSet<>();
		private Info info;

		Entry(String name) {
			this.name = name;
		}

		/** Textures and size of the model files, read on first use. */
		public Info info() {
			if (info == null) info = readInfo(modelFiles);
			return info;
		}
	}

	public record Info(List<String> textures, int elements, List<String> parents) {
	}

	private static Map<String, Entry> entries = Map.of();
	private static String key;

	/**
	 * Models found in the enabled packs, by name. Rescanned after every resource reload (F3+T, a pack
	 * turned on or off, an updated server pack): packs are reopened on reload, so the key changes.
	 */
	public static Map<String, Entry> get() {
		Minecraft mc = Minecraft.getInstance();
		StringBuilder kb = new StringBuilder(String.join("|", mc.getResourcePackRepository().getSelectedIds()));
		mc.getResourceManager().listPacks().forEach(p -> kb.append('#').append(System.identityHashCode(p)));
		String k = kb.toString();
		if (!k.equals(key)) {
			key = k;
			try {
				entries = scan(mc.getResourceManager());
			} catch (Exception e) {
				ItemEditGui.LOGGER.warn("Resource pack scan failed", e);
				entries = Map.of();
			}
		}
		return entries;
	}

	public static void invalidate() {
		key = null;
	}

	public static boolean available() {
		return !get().isEmpty();
	}

	public static Entry entry(String name) {
		return get().get(name);
	}

	private static Map<String, Entry> scan(ResourceManager rm) {
		Map<String, Entry> out = new LinkedHashMap<>();
		Map<Identifier, Resource> found = rm.listResources("items", id -> id.getPath().endsWith(".json"));
		for (var e : found.entrySet()) {
			Identifier file = e.getKey();
			String path = file.getPath().substring("items/".length(), file.getPath().length() - ".json".length());
			Item item = BuiltInRegistries.ITEM.getValue(Identifier.fromNamespaceAndPath(file.getNamespace(), path));
			if (item == null || item == Items.AIR) continue;
			try (Reader r = e.getValue().openAsReader()) {
				walk(JsonParser.parseReader(r), item, e.getValue().sourcePackId(), out);
			} catch (Exception ex) {
				ItemEditGui.LOGGER.debug("Skip item definition {}", file, ex);
			}
		}
		ItemEditGui.LOGGER.info("Resource pack models found: {}", out.size());
		return Collections.unmodifiableMap(out);
	}

	private static void walk(JsonElement el, Item item, String pack, Map<String, Entry> out) {
		if (el == null) return;
		if (el.isJsonArray()) {
			for (JsonElement c : el.getAsJsonArray()) walk(c, item, pack, out);
			return;
		}
		if (!el.isJsonObject()) return;
		JsonObject o = el.getAsJsonObject();
		String prop = o.has("property") && o.get("property").isJsonPrimitive() ? o.get("property").getAsString() : "";
		if (prop.endsWith("custom_model_data") && o.has("cases") && o.get("cases").isJsonArray()) {
			for (JsonElement c : o.getAsJsonArray("cases")) {
				if (!c.isJsonObject()) continue;
				JsonObject cs = c.getAsJsonObject();
				List<String> names = new ArrayList<>();
				JsonElement when = cs.get("when");
				if (when == null) continue;
				if (when.isJsonArray()) {
					for (JsonElement w : when.getAsJsonArray()) if (w.isJsonPrimitive() && w.getAsJsonPrimitive().isString()) names.add(w.getAsString());
				} else if (when.isJsonPrimitive() && when.getAsJsonPrimitive().isString()) {
					names.add(when.getAsString());
				}
				Set<Identifier> files = new LinkedHashSet<>();
				models(cs.get("model"), files);
				for (String n : names) {
					Entry en = out.computeIfAbsent(n, Entry::new);
					en.items.add(item);
					en.modelFiles.addAll(files);
					en.packs.add(pack);
				}
			}
		}
		for (var v : o.entrySet()) walk(v.getValue(), item, pack, out);
	}

	/** Model file ids referenced by an item model tree ({"type":"model","model":"ns:item/x"}). */
	private static void models(JsonElement el, Set<Identifier> out) {
		if (el == null) return;
		if (el.isJsonArray()) {
			for (JsonElement c : el.getAsJsonArray()) models(c, out);
			return;
		}
		if (!el.isJsonObject()) return;
		JsonObject o = el.getAsJsonObject();
		String type = o.has("type") && o.get("type").isJsonPrimitive() ? o.get("type").getAsString() : "";
		if ((type.equals("model") || type.equals("minecraft:model")) && o.has("model") && o.get("model").isJsonPrimitive()) {
			Identifier id = Identifier.tryParse(o.get("model").getAsString());
			if (id != null) out.add(id);
		}
		for (var v : o.entrySet()) if (!v.getKey().equals("model") || !v.getValue().isJsonPrimitive()) models(v.getValue(), out);
	}

	private static Info readInfo(Set<Identifier> files) {
		ResourceManager rm = Minecraft.getInstance().getResourceManager();
		Set<String> textures = new LinkedHashSet<>();
		List<String> parents = new ArrayList<>();
		int elements = 0;
		for (Identifier f : files) {
			Identifier cur = f;
			for (int depth = 0; depth < 6 && cur != null; depth++) {
				Optional<Resource> res = rm.getResource(Identifier.fromNamespaceAndPath(cur.getNamespace(), "models/" + cur.getPath() + ".json"));
				if (res.isEmpty()) break;
				Identifier next = null;
				try (Reader r = res.get().openAsReader()) {
					JsonObject o = JsonParser.parseReader(r).getAsJsonObject();
					if (o.has("textures") && o.get("textures").isJsonObject()) {
						for (var t : o.getAsJsonObject("textures").entrySet()) {
							if (t.getValue().isJsonPrimitive()) {
								String v = t.getValue().getAsString();
								if (!v.startsWith("#")) textures.add(v);
							}
						}
					}
					if (o.has("elements") && o.get("elements").isJsonArray() && depth == 0) elements += o.getAsJsonArray("elements").size();
					if (o.has("parent")) {
						String p = o.get("parent").getAsString();
						if (depth == 0) parents.add(p);
						next = Identifier.tryParse(p);
					}
				} catch (Exception ex) {
					break;
				}
				cur = next;
			}
		}
		return new Info(new ArrayList<>(textures), elements, parents);
	}
}
