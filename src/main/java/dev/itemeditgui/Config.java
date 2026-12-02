package dev.itemeditgui;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;

import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** Everything the mod remembers between launches: settings, drafts, presets and the batch task. */
public final class Config {
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
	private static Config instance;

	// ---------------------------------------------------------------- server / commands
	/** How hex colors are written: AMP_HASH (&#RRGGBB), BUKKIT (&x&R&R&G&G&B&B), MINI (<#RRGGBB>). */
	public String hexFormat = "AMP_HASH";
	/** Root of the ItemEdit command, without the slash. */
	public String ieRoot = "ie";
	/** Command that puts a resource-pack model on the held item. {model} is replaced by the model id. */
	public String modelCommand = "custommodel {model}";
	/** Command that removes the model. */
	public String modelClearCommand = "model clear";
	/** Lore line numbering used by /ie lore set/remove/insert. */
	public int lineBase = 1;
	/** Warn when a command is longer than this (vanilla chat box limit). 0 = never. */
	public int warnLength = 256;
	/** Throttle commands the way Spigot/Paper count spam: +20 per command, -1 per tick, kick at 200. */
	public boolean antiSpam = true;
	public int spamThreshold = 180;
	/** Minimum pause between two commands, ms. */
	public int minDelayMs = 120;
	/** How long to wait for the server to change an item in batch mode, ms. */
	public int batchTimeoutMs = 4000;
	/** Preview names and lore without the vanilla italic (ItemEdit/Bukkit removes it). */
	public boolean previewNoItalic = true;
	/** Text sent for an empty lore line. */
	public String emptyLine = "&r";
	/** Most lore lines the server allows (learned from its refusal message), 0 = unknown. */
	public int maxLoreLines = 0;
	/** Size of items in the models grid: 16 px × this. */
	public int modelGridScale = 3;
	/** Opening the editor fills the name, lore and model fields from the item. */
	public boolean loadFromItem = true;
	/** Lore apply: true = minimal set/add/remove, false = reset and add everything again. */
	public boolean smartLore = true;

	// ---------------------------------------------------------------- drafts
	public String draftName = "";
	public List<String> draftLore = new ArrayList<>();
	public String draftModel = "";
	public List<Integer> recentColors = new ArrayList<>();
	public List<Integer> gradientStops = new ArrayList<>(List.of(0xFF5F6D, 0xFFC371));
	public String gradientFormats = "";
	public int gradientStep = 1;

	// ---------------------------------------------------------------- pixel art
	public String lastNick = "";
	public String artSource = "FACE";
	public String artGlyph = "█";
	public String artColors = "HEX";
	public String artTransparent = "BG";
	public int artBgColor = 0x1A0A24;
	public int artImageWidth = 16;
	public boolean artMirror = false;
	/** The drawing canvas: ARGB pixels row by row, 0 = empty. */
	public int canvasW = 8, canvasH = 8;
	public int[] canvas = new int[64];
	public int brushColor = 0xFFFF5555;
	public List<SavedArt> arts = new ArrayList<>();

	// ---------------------------------------------------------------- picture → pixel art
	public String imgLastPath = "";
	public int imgWidth = 24;
	/** 0 = from the picture's proportions. */
	public int imgHeight = 0;
	public String imgFit = "FIT";
	public String imgPalette = "EXACT";
	public int imgColors = 16;
	public String imgDither = "NONE";
	public int imgBrightness = 0, imgContrast = 0, imgSaturation = 0;
	public boolean imgRemoveBg = false;
	public int imgBgTolerance = 30;
	public boolean imgTrim = true;
	/** Take into account that a glyph is narrower than a lore line is tall. */
	public boolean imgAspectFix = true;
	/** Simplify rows whose command would not fit the chat limit. */
	public boolean imgFitCommand = true;
	/** Most lines "Авто" makes when the server limit is unknown. */
	public int imgMaxLines = 32;

	public static final class SavedArt {
		public String title = "Рисунок";
		public int w, h;
		public int[] px;
	}

	// ---------------------------------------------------------------- models
	public List<String> favoriteModels = new ArrayList<>();

	// ---------------------------------------------------------------- presets / batch
	public List<Preset> presets = new ArrayList<>();
	/** Index of the preset used by the quick-preset key, -1 = none. */
	public int quickPreset = -1;
	public Batch batch = new Batch();

	public static final class Preset {
		/** Stable id, so the batch keeps its preset when presets are renamed or moved. */
		public String id = java.util.UUID.randomUUID().toString();
		public String title = "Пресет";
		public boolean setName = true;
		public String name = "";
		/** Reset the name to vanilla instead of setting it. */
		public boolean clearName = false;
		public boolean setLore = false;
		public List<String> lore = new ArrayList<>();
		public boolean setModel = false;
		/** Empty = remove the model. */
		public String model = "";
		/** Item id shown as the icon. */
		public String icon = "minecraft:name_tag";

		public Preset copy() {
			Preset p = GSON.fromJson(GSON.toJson(this), Preset.class);
			if (p.lore == null) p.lore = new ArrayList<>();
			p.id = java.util.UUID.randomUUID().toString();
			return p;
		}

		public boolean isEmpty() {
			return !setName && !setLore && !setModel;
		}
	}

	public static final class Batch {
		/** Id of the preset the batch applies (name, lore and model all come from it). */
		public String presetId = "";
		/** Item ids to touch, comma-separated; empty = any item. */
		public String itemFilter = "minecraft:totem_of_undying";
		/** Skip items that already look like the task result. */
		public boolean skipDone = true;
		/** Skip items that already have any custom name. */
		public boolean onlyUnnamed = false;
		/** Start automatically whenever a container is opened. */
		public boolean auto = false;
		/** Close the container when it is done (auto mode: go to the next barrel). */
		public boolean autoClose = false;
		/** Also process the player's own inventory together with the container. */
		public boolean includeInventory = false;

		/** The chosen preset, or null when none is chosen (or it was deleted). */
		public Preset task() {
			for (Preset p : Config.get().presets) if (p.id.equals(presetId)) return p;
			return null;
		}
	}

	public static Config get() {
		if (instance == null) load();
		return instance;
	}

	public static Path dir() {
		return FabricLoader.getInstance().getConfigDir().resolve("itemeditgui");
	}

	private static Path file() {
		return dir().resolve("config.json");
	}

	public static void load() {
		Path f = file();
		Config c = null;
		if (Files.exists(f)) {
			try (Reader r = Files.newBufferedReader(f, StandardCharsets.UTF_8)) {
				c = GSON.fromJson(r, Config.class);
			} catch (Exception e) {
				ItemEditGui.LOGGER.warn("Failed to read config, using defaults", e);
			}
		}
		instance = c != null ? c : new Config();
		instance.fix();
	}

	private void fix() {
		if (draftLore == null) draftLore = new ArrayList<>();
		if (recentColors == null) recentColors = new ArrayList<>();
		if (gradientStops == null || gradientStops.size() < 2) gradientStops = new ArrayList<>(List.of(0xFF5F6D, 0xFFC371));
		if (favoriteModels == null) favoriteModels = new ArrayList<>();
		if (presets == null) presets = new ArrayList<>();
		for (Preset p : presets) if (p.lore == null) p.lore = new ArrayList<>();
		if (batch == null) batch = new Batch();
		for (Preset p : presets) if (p.id == null || p.id.isEmpty()) p.id = java.util.UUID.randomUUID().toString();
		if (batch.presetId == null) batch.presetId = "";
		if (gradientFormats == null) gradientFormats = "";
		if (draftName == null) draftName = "";
		if (draftModel == null) draftModel = "";
		if (gradientStep < 1) gradientStep = 1;
		if (artImageWidth < 4) artImageWidth = 16;
		if (canvas == null || canvas.length != 64) canvas = new int[64];
		canvasW = Math.max(1, Math.min(8, canvasW));
		canvasH = Math.max(1, Math.min(8, canvasH));
		if (arts == null) arts = new ArrayList<>();
		if (imgLastPath == null) imgLastPath = "";
		// the old default only removed the model on some servers; clearing is "/model clear"
		if (modelClearCommand == null || modelClearCommand.isBlank() || modelClearCommand.trim().replaceFirst("^/", "").equals("custommodel")) modelClearCommand = "model clear";
		imgWidth = Math.max(1, Math.min(200, imgWidth));
		imgHeight = Math.max(0, Math.min(256, imgHeight));
		imgColors = Math.max(2, Math.min(64, imgColors));
		imgMaxLines = Math.max(1, Math.min(256, imgMaxLines));
		arts.removeIf(a -> a == null || a.px == null || a.px.length < a.w * a.h);
	}

	public static void save() {
		try {
			Files.createDirectories(dir());
			try (Writer w = Files.newBufferedWriter(file(), StandardCharsets.UTF_8)) {
				GSON.toJson(get(), w);
			}
		} catch (Exception e) {
			ItemEditGui.LOGGER.warn("Failed to save config", e);
		}
	}

	public void pushRecentColor(int rgb) {
		recentColors.remove(Integer.valueOf(rgb));
		recentColors.addFirst(rgb);
		while (recentColors.size() > 12) recentColors.removeLast();
	}
}
