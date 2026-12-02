package dev.itemeditgui.gui.pages;

import dev.itemeditgui.CommandQueue;
import dev.itemeditgui.Config;
import dev.itemeditgui.Ie;
import dev.itemeditgui.art.FileDialog;
import dev.itemeditgui.art.ImageConvert;
import dev.itemeditgui.art.ImageConvert.Dither;
import dev.itemeditgui.art.ImageConvert.Fit;
import dev.itemeditgui.art.ImageConvert.Palette;
import dev.itemeditgui.art.ImageConvert.Prepared;
import dev.itemeditgui.art.PixelArt;
import dev.itemeditgui.art.PixelArt.Colors;
import dev.itemeditgui.art.PixelArt.Picture;
import dev.itemeditgui.art.PixelArt.Transparent;
import dev.itemeditgui.gui.EditorScreen;
import dev.itemeditgui.gui.Ui;
import dev.itemeditgui.text.Fmt;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.IntConsumer;
import java.util.function.IntSupplier;

/**
 * Any picture → pixel art for the lore. The picture comes from the system file dialog, a file
 * dragged onto the game window, a path / link (or the clipboard). The size is picked so the art
 * fits what ItemEdit and the chat allow: lines ≤ the server's lore limit, each command ≤ 256
 * characters, the tooltip no wider than the screen; the glyph's shape is taken into account so
 * the proportions stay right. Colors can be reduced (own palette, 16 Minecraft colors, gray) with
 * dithering; the background can be removed and empty edges cropped.
 */
public class ImagePage extends EditorScreen.Page {
	private enum Section { SIZE("Размер"), COLORS("Цвета"), BACKGROUND("Фон и вид");
		final String t;

		Section(String t) {
			this.t = t;
		}
	}

	private static final String[] GLYPHS = {"█", "■", "▉", "⬛", "●", "▌", "◆", "♥"};
	private static final int L = 176;

	// ---------------------------------------------------------------- loaded picture (kept between openings)
	private static Prepared source;
	private static String sourceName = "";
	private static String status = "";
	private static boolean loading;
	private static Section section = Section.SIZE;

	// ---------------------------------------------------------------- conversion cache
	private static Picture croppedPic;
	private static String croppedKey = "";
	private static ImageConvert.Result result;
	private static String resultKey = "";
	private static List<String> resultLines = List.of();
	/** Size follows "Авто" until the player sets the width / height by hand. */
	private static boolean autoMode = true;
	private static String autoKey = "";

	private record Step(int x, int y, String label, int labelW, IntSupplier get, IntConsumer set, int min, int max, int step, String zero) {
	}

	private final List<Step> steps = new ArrayList<>();
	private EditBox pathBox;

	public ImagePage(EditorScreen s) {
		super(s);
	}

	private static Config cfg() {
		return Config.get();
	}

	// ------------------------------------------------------------------ loading

	/** Opens a file in the converter (dragged onto the window, picked in the dialog). */
	public static void loadFile(Path file) {
		cfg().imgLastPath = file.toString();
		loadAsync(PixelArt.loadImage(file.toString()), file.getFileName() != null ? file.getFileName().toString() : file.toString());
	}

	/** Opens an already loaded picture in the converter. */
	public static void load(Picture raw, String name) {
		loadAsync(CompletableFuture.completedFuture(raw), name);
	}

	private static void loadAsync(CompletableFuture<Picture> f, String name) {
		loading = true;
		status = "§7Открываю " + shortName(name) + "…";
		f.thenApplyAsync(ImageConvert::prepare).whenComplete((p, err) -> Minecraft.getInstance().execute(() -> {
			loading = false;
			if (err != null) {
				Throwable c = err;
				while (c.getCause() != null && (c instanceof java.util.concurrent.CompletionException || c.getMessage() == null)) c = c.getCause();
				status = "§c" + c.getMessage();
			} else {
				source = p;
				sourceName = shortName(name);
				croppedKey = resultKey = "";
				applyDefaults();
				status = "§a" + sourceName;
			}
			refresh();
		}));
	}

	private static String shortName(String name) {
		if (name == null) return "";
		String n = name.replace('\\', '/');
		int i = n.lastIndexOf('/');
		if (i >= 0 && i < n.length() - 1) n = n.substring(i + 1);
		int q = n.indexOf('?');
		return q > 0 ? n.substring(0, q) : n;
	}

	private static void refresh() {
		var mc = Minecraft.getInstance();
		if (mc.gui.screen() instanceof EditorScreen e) e.rebuild();
	}

	/** Pixel art keeps its own pixels 1:1; photos and drawings get the biggest size that fits. */
	private static void applyDefaults() {
		cfg().imgHeight = 0;
		autoKey = autoKey();
		if (source.pixelArt()) {
			cfg().imgAspectFix = false;
			autoKey = autoKey();
			Picture c = cropped();
			cfg().imgWidth = c.w();
			autoMode = false;
			if (ImageConvert.heightFor(c, c.w(), 1) > maxLines() || c.w() > screenCols()) autoSize();
		} else {
			cfg().imgAspectFix = true;
			autoSize();
		}
	}

	private void openDialog() {
		Path start = null;
		try {
			if (!cfg().imgLastPath.isBlank() && !cfg().imgLastPath.startsWith("http")) start = Path.of(cfg().imgLastPath);
		} catch (Exception ignored) {
		}
		if (start == null) start = Path.of(System.getProperty("user.home"));
		status = "§7Выберите картинку в открывшемся окне…";
		FileDialog.openImage(start, ImagePage::loadFile, err -> {
			status = "§cНе открылось окно выбора: " + err + " §7— перетащите файл в окно игры или вставьте путь";
			refresh();
		});
	}

	private void fromClipboard() {
		String clip = Minecraft.getInstance().keyboardHandler.getClipboard();
		if (clip == null || clip.isBlank()) {
			s.toast("§cВ буфере обмена пусто — скопируйте файл картинки, путь или ссылку");
			return;
		}
		String first = clip.strip().lines().findFirst().orElse("").strip();
		openWhere(first);
	}

	private void openWhere(String where) {
		if (where.isBlank()) {
			s.toast("§cВставьте путь к файлу или ссылку на картинку");
			return;
		}
		cfg().imgLastPath = where;
		if (pathBox != null) pathBox.setValue(where);
		loadAsync(PixelArt.loadImage(where), where);
		s.rebuild();
	}

	// ------------------------------------------------------------------ conversion

	private static Font font() {
		return Minecraft.getInstance().font;
	}

	private static int glyphW() {
		return Math.max(1, font().width(cfg().artGlyph));
	}

	/** Width / height of one lore "pixel": the glyph's advance against the 10 px tooltip line. */
	private static float cellAspect() {
		return cfg().imgAspectFix ? glyphW() / 10f : 1f;
	}

	private static int spaces() {
		return Math.max(1, Math.round(glyphW() / (float) Math.max(1, font().width(" "))));
	}

	private static Transparent transparent() {
		try {
			return Transparent.valueOf(cfg().artTransparent);
		} catch (Exception e) {
			return Transparent.BG;
		}
	}

	private static <E extends Enum<E>> E enumOf(Class<E> c, String name, E def) {
		try {
			return Enum.valueOf(c, name);
		} catch (Exception e) {
			return def;
		}
	}

	private static int commandLimit() {
		return cfg().warnLength > 0 ? cfg().warnLength : 256;
	}

	/** Lines the art may take: the server's limit when known, else the setting. */
	private static int maxLines() {
		int m = cfg().imgMaxLines;
		return cfg().maxLoreLines > 0 ? Math.min(m, cfg().maxLoreLines) : m;
	}

	/** Glyphs that fit across the screen in a tooltip. */
	private static int screenCols() {
		int sw = Minecraft.getInstance().getWindow().getGuiScaledWidth();
		return Math.max(4, (sw - 24) / glyphW());
	}

	/** Length of the longest command that can carry this line (lore insert with a 3-digit line number). */
	private static int lineCost(String line) {
		return ("/" + Ie.loreInsert(998, line)).length();
	}

	private static int rowCost(int[] row) {
		List<String> l = PixelArt.toLines(new Picture(new int[][]{row}), cfg().artGlyph, Colors.HEX, transparent(), cfg().artBgColor, spaces());
		return l.isEmpty() ? 0 : lineCost(l.getFirst());
	}

	private static ImageConvert.Params params() {
		Config c = cfg();
		ImageConvert.Params p = new ImageConvert.Params();
		p.width = c.imgWidth;
		p.height = c.imgHeight;
		p.fit = enumOf(Fit.class, c.imgFit, Fit.FIT);
		p.palette = enumOf(Palette.class, c.imgPalette, Palette.EXACT);
		p.colors = c.imgColors;
		p.dither = enumOf(Dither.class, c.imgDither, Dither.NONE);
		p.brightness = c.imgBrightness;
		p.contrast = c.imgContrast;
		p.saturation = c.imgSaturation;
		p.removeBg = c.imgRemoveBg;
		p.bgTolerance = c.imgBgTolerance;
		p.trim = c.imgTrim;
		p.cellAspect = cellAspect();
		p.mirror = c.artMirror;
		return p;
	}

	private static Picture cropped() {
		String key = System.identityHashCode(source) + "|" + cfg().imgRemoveBg + "|" + cfg().imgBgTolerance + "|" + cfg().imgTrim;
		if (croppedPic == null || !key.equals(croppedKey)) {
			croppedPic = ImageConvert.cropped(source, params());
			croppedKey = key;
		}
		return croppedPic;
	}

	private static ImageConvert.Result convert(ImageConvert.Params p) {
		return ImageConvert.convert(cropped(), p, cfg().imgFitCommand ? ImagePage::rowCost : null, commandLimit());
	}

	/** The converted art for the current settings (cached). */
	private static ImageConvert.Result result() {
		if (source == null) return null;
		Config c = cfg();
		// settings that change what fits (palette, background, glyph…) re-run "Авто"
		String ak = autoKey();
		if (!ak.equals(autoKey)) {
			autoKey = ak;
			if (autoMode) autoSize();
		}
		String key = System.identityHashCode(source) + "|" + c.imgWidth + "|" + c.imgHeight + "|" + c.imgFit + "|" + c.imgPalette + "|" + c.imgColors
			+ "|" + c.imgDither + "|" + c.imgBrightness + "|" + c.imgContrast + "|" + c.imgSaturation + "|" + c.imgRemoveBg + "|" + c.imgBgTolerance
			+ "|" + c.imgTrim + "|" + c.imgAspectFix + "|" + c.imgFitCommand + "|" + c.artGlyph + "|" + c.artTransparent + "|" + c.artBgColor
			+ "|" + c.artMirror + "|" + c.hexFormat + "|" + c.ieRoot + "|" + commandLimit();
		if (result == null || !key.equals(resultKey)) {
			result = convert(params());
			resultKey = key;
			resultLines = PixelArt.toLines(result.pic(), c.artGlyph, Colors.HEX, transparent(), c.artBgColor, spaces());
		}
		return result;
	}

	private static String autoKey() {
		Config c = cfg();
		return System.identityHashCode(source) + "|" + c.imgPalette + "|" + c.imgColors + "|" + c.imgDither + "|" + c.imgRemoveBg + "|" + c.imgBgTolerance
			+ "|" + c.imgTrim + "|" + c.imgAspectFix + "|" + c.imgFitCommand + "|" + c.imgMaxLines + "|" + c.maxLoreLines + "|" + c.artGlyph
			+ "|" + c.artTransparent + "|" + c.hexFormat + "|" + commandLimit();
	}

	public static List<String> lines() {
		return result() == null ? List.of() : resultLines;
	}

	/**
	 * The biggest width that still fits: height ≤ the line limit, tooltip ≤ the screen, and rows
	 * mostly short enough for a command without simplifying the colors.
	 */
	private static void autoSize() {
		if (source == null) return;
		Picture c = cropped();
		float a = cellAspect();
		int w = Math.min(ImageConvert.widthFor(c, maxLines(), a), screenCols());
		if (source.pixelArt()) w = Math.min(w, c.w());
		w = Math.max(1, Math.min(200, w));
		ImageConvert.Params p = params();
		p.height = 0;
		while (w > 4) {
			p.width = w;
			if (ImageConvert.heightFor(c, w, a) <= maxLines()) {
				ImageConvert.Result r = ImageConvert.convert(c, p, ImagePage::rowCost, commandLimit());
				if (r.overflowRows() == 0 && r.simplifiedRows() * 5 <= r.pic().h()) break;
			}
			w = Math.max(4, Math.min(w - 1, w * 9 / 10));
		}
		cfg().imgWidth = w;
		cfg().imgHeight = 0;
		autoMode = true;
	}

	// ------------------------------------------------------------------ widgets

	private void stepper(int sx, int sy, String label, int labelW, IntSupplier get, IntConsumer set, int min, int max, int step, String zero, String tip) {
		Step st = new Step(sx, sy, label, labelW, get, set, min, max, step, zero);
		steps.add(st);
		add(new Ui.Btn(sx + labelW, sy, 14, 16, "@minus", Ui.Style.FILLED, b -> change(st, -1))).tip(tip);
		add(new Ui.Btn(sx + labelW + 42, sy, 14, 16, "@plus", Ui.Style.FILLED, b -> change(st, 1))).tip(tip);
	}

	private void change(Step st, int dir) {
		int v = st.get().getAsInt() + dir * st.step();
		st.set().accept(Math.max(st.min(), Math.min(st.max(), v)));
	}

	private Ui.Btn toggle(int bx, int by, int bw, String label, boolean on, Runnable flip, String tip) {
		return btn(bx, by, bw, label, Ui.Style.FILLED, b -> {
			flip.run();
			s.rebuild();
		}).sel(on).tip(tip);
	}

	@Override
	public void init() {
		steps.clear();
		int lx = x + 6;
		Config c = cfg();
		btn(lx, y + 18, 104, "@image Выбрать файл…", Ui.Style.ACCENT, b -> openDialog())
			.tip("Открыть системное окно выбора файла.\nPNG, JPG, BMP, GIF, TGA.\n§8Можно просто перетащить файл в окно игры.");
		btn(lx + 106, y + 18, L - 106, "@copy Из буфера", Ui.Style.FILLED, b -> fromClipboard())
			.tip("Путь к файлу или ссылка из буфера обмена\n(скопированный в проводнике файл тоже подойдёт).\n§8Ctrl+V на этой вкладке делает то же самое.");
		pathBox = box(lx, y + 36, L - 52, "Путь к файлу или ссылка", c.imgLastPath, 2048, v -> c.imgLastPath = v);
		btn(lx + L - 50, y + 36, 50, "Открыть", Ui.Style.FILLED, b -> openWhere(c.imgLastPath.trim()));

		int sx = lx;
		for (Section sec : Section.values()) {
			int bw = sec == Section.BACKGROUND ? L - 2 * 56 - 4 : 56;
			btn(sx, y + 66, bw, sec.t, Ui.Style.GHOST, b -> {
				section = sec;
				s.rebuild();
			}).sel(section == sec);
			sx += bw + 2;
		}

		int ry = y + 88;
		final int R = 18;
		switch (section) {
			case SIZE -> {
				stepper(lx, ry, "Ширина", 46, () -> c.imgWidth, v -> {
					c.imgWidth = v;
					autoMode = false;
				}, 1, 200, 1, null,
					"Сколько знаков в строке.\n§8Колесо мыши над числом тоже меняет.");
				btn(lx + 106, ry, L - 106, "@refresh Авто", Ui.Style.FILLED, b -> {
					autoSize();
					s.rebuild();
				}).tip("Самый большой размер, который влезает:\n• строк не больше " + maxLines() + (c.maxLoreLines > 0 ? " (лимит сервера " + c.maxLoreLines + ")" : "")
					+ "\n• каждая команда ≤ " + commandLimit() + " символов\n• подсказка не шире экрана");
				ry += R;
				stepper(lx, ry, "Высота", 46, () -> c.imgHeight > 0 ? c.imgHeight : currentH(), v -> {
					c.imgHeight = Math.max(1, v);
					autoMode = false;
				}, 1, 256, 1, null,
					"Сколько строк. Пока выбрано «По пропорции» — считается само.");
				toggle(lx + 106, ry, L - 106, "Пропорц.", c.imgHeight == 0, () -> {
						c.imgHeight = c.imgHeight == 0 ? currentH() : 0;
						autoMode = false;
					},
					"Высота по пропорциям картинки.\nВыключите, чтобы задать свою высоту.");
				ry += R;
				Fit fit = enumOf(Fit.class, c.imgFit, Fit.FIT);
				btn(lx, ry, 70, fit.title, Ui.Style.FILLED, b -> {
					Fit[] v = Fit.values();
					c.imgFit = v[(enumOf(Fit.class, c.imgFit, Fit.FIT).ordinal() + 1) % v.length].name();
					b.label(enumOf(Fit.class, c.imgFit, Fit.FIT).title);
				}).tip("Когда высота задана вручную:\nВписать — целиком, по краям пусто\nЗаполнить — обрезать лишнее по краям\nРастянуть — исказить пропорции").active = c.imgHeight > 0;
				toggle(lx + 72, ry, L - 72, "Форма знака", c.imgAspectFix, () -> c.imgAspectFix = !c.imgAspectFix,
					"Знак «" + c.artGlyph + "» шириной " + glyphW() + " px, а строка подсказки — 10 px.\nВключено — картинка не сплющивается.\nВыключено — 1 пиксель картинки = 1 знак (для готового пиксель-арта).");
				ry += R;
				stepper(lx, ry, "Строк", 46, () -> c.imgMaxLines, v -> c.imgMaxLines = v, 1, 256, 1, null,
					"Сколько строк максимум даёт «Авто».\n" + (c.maxLoreLines > 0 ? "Сервер разрешает " + c.maxLoreLines + " — больше не будет." : "Лимит сервера пока неизвестен — мод узнает его при первом отказе."));
				ry += R;
				toggle(lx, ry, L, "Укладывать в " + commandLimit() + " символов", c.imgFitCommand, () -> c.imgFitCommand = !c.imgFitCommand,
					"Если команда строки длиннее лимита чата, похожие соседние цвета\nв этой строке объединяются, пока не влезет.\nВыключено — длинные строки сервер не примет.");
				ry += R;
				if (source != null) {
					Picture cp = cropped();
					btn(lx, ry, L, "1:1 — " + cp.w() + "×" + cp.h() + (source.pixelScale() > 1 ? " (было ×" + source.pixelScale() + ")" : ""), Ui.Style.FILLED, b -> {
						c.imgWidth = Math.min(200, cp.w());
						c.imgHeight = 0;
						c.imgAspectFix = false;
						autoKey = autoKey();
						autoMode = false;
						s.rebuild();
					}).tip("Каждый пиксель картинки — один знак.\nДля готового пиксель-арта" + (source.pixelScale() > 1 ? " (найдено увеличение ×" + source.pixelScale() + ", уже убрано)" : "") + ".");
				}
			}
			case COLORS -> {
				Palette pal = enumOf(Palette.class, c.imgPalette, Palette.EXACT);
				btn(lx, ry, L, "Палитра: " + pal.title, Ui.Style.FILLED, b -> {
					Palette[] v = Palette.values();
					c.imgPalette = v[(enumOf(Palette.class, c.imgPalette, Palette.EXACT).ordinal() + 1) % v.length].name();
					s.rebuild();
				}).tip("Все цвета — как на картинке.\nСвои N цветов — мод сам подберёт лучшие N.\n16 цветов MC — самые короткие команды (&a вместо &#55FF55).\nОттенки серого — N градаций.");
				ry += R;
				if (pal == Palette.LIMITED || pal == Palette.GRAY) {
					stepper(lx, ry, "Цветов", 46, () -> c.imgColors, v -> c.imgColors = v, 2, pal == Palette.GRAY ? 16 : 64, 1, null, "Сколько разных цветов в арте");
					ry += R;
				}
				Dither d = enumOf(Dither.class, c.imgDither, Dither.NONE);
				btn(lx, ry, L, "Смешивание: " + d.title, Ui.Style.FILLED, b -> {
					Dither[] v = Dither.values();
					c.imgDither = v[(enumOf(Dither.class, c.imgDither, Dither.NONE).ordinal() + 1) % v.length].name();
					b.label("Смешивание: " + enumOf(Dither.class, c.imgDither, Dither.NONE).title);
				}).tip("Как передать оттенки, которых нет в палитре:\nточками вперемешку (Флойд–Стейнберг) или ровным узором.\nРаботает с ограниченной палитрой.").active = pal != Palette.EXACT;
				ry += R;
				stepper(lx, ry, "Яркость", 58, () -> c.imgBrightness, v -> c.imgBrightness = v, -100, 100, 5, null, "Ярче / темнее");
				ry += R;
				stepper(lx, ry, "Контраст", 58, () -> c.imgContrast, v -> c.imgContrast = v, -100, 100, 5, null, "Контраст");
				ry += R;
				stepper(lx, ry, "Насыщ.", 58, () -> c.imgSaturation, v -> c.imgSaturation = v, -100, 100, 5, null, "Насыщенность (−100 — чёрно-белое)");
				btn(lx + 118, ry - 2 * R, L - 118, "Сброс", Ui.Style.FILLED, b -> {
					c.imgBrightness = c.imgContrast = c.imgSaturation = 0;
				}).tip("Яркость, контраст и насыщенность — на 0");
			}
			case BACKGROUND -> {
				toggle(lx, ry, 88, "Убрать фон", c.imgRemoveBg, () -> c.imgRemoveBg = !c.imgRemoveBg,
					"Сделать прозрачным фон: цвет по краям картинки\nи всё похожее на него, что касается краёв.");
				toggle(lx + 90, ry, L - 90, "Обрезать края", c.imgTrim, () -> c.imgTrim = !c.imgTrim,
					"Убрать пустые (прозрачные) поля вокруг картинки");
				ry += R;
				stepper(lx, ry, "Допуск", 46, () -> c.imgBgTolerance, v -> c.imgBgTolerance = v, 1, 150, 5, null,
					"Насколько цвет может отличаться от фона,\nчтобы тоже стать прозрачным");
				ry += R;
				btn(lx, ry, 44, "Знак " + c.artGlyph, Ui.Style.FILLED, b -> {
					int i = 0;
					while (i < GLYPHS.length && !GLYPHS[i].equals(c.artGlyph)) i++;
					c.artGlyph = GLYPHS[(i + 1) % GLYPHS.length];
					s.rebuild();
				}).tip("Символ одного пикселя");
				btn(lx + 46, ry, 82, "Пусто: " + transparent().title, Ui.Style.FILLED, b -> {
					Transparent[] v = Transparent.values();
					c.artTransparent = v[(transparent().ordinal() + 1) % v.length].name();
					b.label("Пусто: " + transparent().title);
				}).tip("Прозрачные пиксели: цветом фона подсказки,\nпробелами или обрезать пустые строки");
				add(new Ui.Btn(lx + 130, ry + 1, 14, 14, "", Ui.Style.GHOST, b -> s.pickColor(c.artBgColor, col -> c.artBgColor = col))
					.swatch(c.artBgColor).tip("Цвет фона для прозрачных пикселей"));
				ry += R;
				toggle(lx, ry, 88, "Зеркало", c.artMirror, () -> c.artMirror = !c.artMirror, "Отразить по горизонтали");
				btn(lx + 90, ry, L - 90, "@reset Всё по умолч.", Ui.Style.DANGER, b -> {
					Config d = new Config();
					c.imgFit = d.imgFit;
					c.imgPalette = d.imgPalette;
					c.imgColors = d.imgColors;
					c.imgDither = d.imgDither;
					c.imgBrightness = c.imgContrast = c.imgSaturation = 0;
					c.imgRemoveBg = d.imgRemoveBg;
					c.imgBgTolerance = d.imgBgTolerance;
					c.imgTrim = d.imgTrim;
					c.imgFitCommand = d.imgFitCommand;
					c.artMirror = false;
					if (source != null) {
						croppedKey = "";
						applyDefaults();
					}
					s.rebuild();
				}).tip("Сбросить все настройки конвертера");
			}
		}

		int ay = y + h - 22;
		boolean has = source != null;
		btn(lx, ay, 100, "@check В описание", Ui.Style.ACCENT, b -> ArtPage.sendLines(s, lines(), false, "картинка"))
			.tip("Добавить арт в конец описания предмета").active = has;
		btn(lx + 102, ay, 84, "Заменить всё", Ui.Style.DANGER, b -> ArtPage.sendLines(s, lines(), true, "картинка"))
			.tip("Удалить описание и вставить только арт").active = has;
		btn(lx + 188, ay, 80, "В редактор", Ui.Style.FILLED, b -> {
			Config.get().draftLore.addAll(lines());
			s.switchTo(EditorScreen.Tab.LORE);
		}).tip("Добавить строки в редактор описания, чтобы дописать текст рядом").active = has;
		btn(lx + 270, ay, 74, "Сохранить", Ui.Style.FILLED, b -> saveArt())
			.tip("В сохранённые рисунки вкладки «Пиксель-арт»").active = has && result() != null && result().pic().w() <= 64 && result().pic().h() <= 64;
	}

	private static int currentH() {
		ImageConvert.Result r = result();
		return r != null ? r.pic().h() : Math.max(1, cfg().imgWidth);
	}

	private void saveArt() {
		ImageConvert.Result r = result();
		if (r == null) return;
		Picture p = r.pic();
		Config.SavedArt a = new Config.SavedArt();
		a.w = p.w();
		a.h = p.h();
		a.px = new int[a.w * a.h];
		for (int yy = 0; yy < a.h; yy++) for (int xx = 0; xx < a.w; xx++) a.px[yy * a.w + xx] = p.px()[yy][xx];
		a.title = sourceName.isEmpty() ? "Картинка" : sourceName;
		cfg().arts.add(a);
		Config.save();
		s.toast("§aСохранено в «Пиксель-арт»");
	}

	// ------------------------------------------------------------------ drawing

	@Override
	public void render(GuiGraphicsExtractor g, int mx, int my, float a) {
		int lx = x + 6;
		Font f = s.getFont();
		Ui.title(g, "Картинка → пиксель-арт", lx, y + 6);
		String st = loading ? "§7Загрузка…" : FileDialog.isOpen() ? "§7Ждём выбора файла…" : status.isEmpty() ? "§8Перетащите картинку в окно игры" : status;
		g.text(f, Fmt.parse(Ui.ellipsize(f, st, L + 2)), lx, y + 55, 0xFFFFFFFF, false);
		// stepper values
		for (Step stp : steps) {
			g.text(f, stp.label(), stp.x(), stp.y() + 4, Ui.DIM, false);
			int v = stp.get().getAsInt();
			String t = stp.zero() != null && v == 0 ? stp.zero() : String.valueOf(v);
			int cx = stp.x() + stp.labelW() + 28;
			g.centeredText(f, t, cx, stp.y() + 4, Ui.TEXT);
		}

		int rx = x + 6 + L + 12, rw = x + w - 6 - rx;
		Ui.title(g, "Как будет в подсказке", rx, y + 6);
		if (source == null) {
			Ui.card(g, rx, y + 20, rw, Math.min(120, h - 70));
			int cy = y + 20 + Math.min(120, h - 70) / 2;
			g.centeredText(f, Fmt.parse("§7Выберите файл кнопкой слева"), rx + rw / 2, cy - 14, 0xFFFFFFFF);
			g.centeredText(f, Fmt.parse("§7или перетащите картинку в окно"), rx + rw / 2, cy - 4, 0xFFFFFFFF);
			g.centeredText(f, Fmt.parse("§8PNG · JPG · BMP · GIF · TGA"), rx + rw / 2, cy + 10, 0xFFFFFFFF);
			return;
		}
		ImageConvert.Result r = result();
		Picture out = r.pic();
		// original thumbnail and facts
		Picture cp = cropped();
		int th = 34;
		int tw = Math.max(1, Math.min(60, Math.round(th * cp.w() / (float) cp.h())));
		if (tw == 60) th = Math.max(1, Math.round(60 * cp.h() / (float) cp.w()));
		int tx = x + w - 6 - tw, ty = y + 4;
		Ui.checker(g, tx, ty, tw, th, 4);
		drawPicture(g, cp, tx, ty, tw, th);
		Ui.border(g, tx - 1, ty - 1, tw + 2, th + 2, Ui.BORDER_STRONG);
		int infoW = tx - rx - 4;
		g.text(f, Fmt.parse(Ui.ellipsize(f, "§7" + sourceName, infoW)), rx, y + 18, 0xFFFFFFFF, false);
		String orig = "§8" + source.origW() + "×" + source.origH() + (source.pixelScale() > 1 ? " · пиксель-арт ×" + source.pixelScale() : "");
		g.text(f, Fmt.parse(Ui.ellipsize(f, orig, infoW)), rx, y + 28, 0xFFFFFFFF, false);

		// tooltip preview, scaled to fit
		List<String> l = resultLines;
		List<Component> comps = new ArrayList<>();
		var held = dev.itemeditgui.Target.stack();
		comps.add(held.isEmpty() ? Component.literal("Предмет") : held.getHoverName());
		for (String line : l) comps.add(Fmt.parse(line, 0xAA00AA));
		int natW = 0;
		for (Component cm : comps) natW = Math.max(natW, f.width(cm));
		natW += 8;
		int natH = comps.size() * 10 + 8;
		int py = y + 42, ph = y + h - 48 - py;
		float sc = Math.min(1f, Math.min(rw / (float) natW, ph / (float) natH));
		var pose = g.pose();
		pose.pushMatrix();
		pose.translate(rx, py);
		pose.scale(sc, sc);
		Ui.tooltipBox(g, 0, 0, natW, natH);
		int ly = 4;
		for (int i = 0; i < comps.size(); i++) {
			g.text(f, comps.get(i), 4, ly, 0xFFFFFFFF, true);
			ly += i == 0 ? 12 : 10;
		}
		pose.popMatrix();
		if (sc < 0.999f) g.text(f, Fmt.parse("§8уменьшено до " + Math.round(sc * 100) + "%"), rx, py + Math.round(natH * sc) + 2, 0xFFFFFFFF, false);

		// facts and warnings
		int maxLen = 0;
		for (String line : l) maxLen = Math.max(maxLen, lineCost(line));
		int maxL = cfg().maxLoreLines;
		String size = "§7" + out.w() + "×" + out.h() + " §8· цветов §7" + r.colors();
		String linesTag = "§8строк: " + (maxL > 0 ? (l.size() > maxL ? "§c" : "§7") + l.size() + "§8/" + maxL : "§7" + l.size());
		String cmd = "§8команда до " + Ui.lengthTag(maxLen, commandLimit());
		String eta = l.isEmpty() ? "" : " §8≈" + CommandQueue.etaSeconds(l.size()) + " с";
		int iy = y + h - 34;
		g.text(f, Fmt.parse(Ui.ellipsize(f, size + "  " + linesTag + "  " + cmd + eta, x + w - 6 - lx)), lx, iy, 0xFFFFFFFF, false);
		String warn = r.overflowRows() > 0 ? "§c" + r.overflowRows() + " стр. не влезают в " + commandLimit() + " симв. — уменьшите ширину"
			: r.simplifiedRows() > 0 ? "§e" + r.simplifiedRows() + " стр. упрощены, чтобы влезть в " + commandLimit() + " симв."
			: out.w() > screenCols() ? "§eШире экрана — подсказка не поместится" : "";
		if (!warn.isEmpty()) g.text(f, Fmt.parse(Ui.ellipsize(f, warn, x + w - 6 - lx)), lx, iy - 10, 0xFFFFFFFF, false);
	}

	/** Draws a picture scaled into a box (nearest sampling, at most one fill per screen pixel). */
	private static void drawPicture(GuiGraphicsExtractor g, Picture p, int bx, int by, int bw, int bh) {
		for (int yy = 0; yy < bh; yy++) {
			int sy = Math.min(p.h() - 1, yy * p.h() / bh);
			for (int xx = 0; xx < bw; xx++) {
				int c = p.px()[sy][Math.min(p.w() - 1, xx * p.w() / bw)];
				if ((c >>> 24) >= 64) g.fill(bx + xx, by + yy, bx + xx + 1, by + yy + 1, 0xFF000000 | c);
			}
		}
	}

	// ------------------------------------------------------------------ input

	@Override
	public boolean scroll(double mx, double my, double dy) {
		for (Step st : steps) {
			if (Ui.in(mx, my, st.x(), st.y(), st.labelW() + 56, 16)) {
				change(st, dy > 0 ? 1 : -1);
				return true;
			}
		}
		return false;
	}

	@Override
	public boolean key(KeyEvent e) {
		if (e.isPaste() && (pathBox == null || !pathBox.isFocused())) {
			fromClipboard();
			return true;
		}
		return false;
	}

	@Override
	public void leave() {
		Config.save();
	}
}
