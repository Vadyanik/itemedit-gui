package dev.itemeditgui.gui.pages;

import dev.itemeditgui.CommandQueue;
import dev.itemeditgui.Config;
import dev.itemeditgui.Ie;
import dev.itemeditgui.art.PixelArt;
import dev.itemeditgui.art.PixelArt.Colors;
import dev.itemeditgui.art.PixelArt.Picture;
import dev.itemeditgui.art.PixelArt.Source;
import dev.itemeditgui.art.PixelArt.Transparent;
import dev.itemeditgui.gui.EditorScreen;
import dev.itemeditgui.gui.Ui;
import dev.itemeditgui.text.Fmt;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * Pixel art for the lore. Left: a canvas up to 8×8 to draw on (brush, eraser, fill, picker).
 * Right: load ready art — a player's head/bust/full figure from the skin, a PNG by link or from a
 * file, or a saved drawing. Small pictures land on the canvas to be touched up; bigger ones are
 * used as they are. The result goes into the item's lore or into the lore editor.
 */
public class ArtPage extends EditorScreen.Page {
	private enum Tool { BRUSH("Кисть"), ERASER("Ластик"), FILL("Заливка"), PICK("Пипетка");
		final String t;

		Tool(String t) {
			this.t = t;
		}
	}

	private static final String[] GLYPHS = {"█", "■", "▉", "⬛", "●", "▌", "◆", "♥"};

	private static Tool tool = Tool.BRUSH;
	/** Loaded art bigger than the canvas; used instead of the canvas while {@link #useBig} is on. */
	private static Picture big;
	private static boolean useBig;
	private static String status = "";
	private static String imageWhere = "";
	private static boolean loading;
	private static boolean painting;
	private static int paintColor;

	private int cell, gx, gy;
	private int rx;
	private int thumbsY;

	public ArtPage(EditorScreen s) {
		super(s);
	}

	private static Config cfg() {
		return Config.get();
	}

	// ------------------------------------------------------------------ canvas model

	private static int px(int x, int y) {
		return cfg().canvas[y * 8 + x];
	}

	private static void setPx(int x, int y, int c) {
		cfg().canvas[y * 8 + x] = c;
	}

	private static Picture canvasPicture() {
		int[][] p = new int[cfg().canvasH][cfg().canvasW];
		for (int y = 0; y < cfg().canvasH; y++) for (int x = 0; x < cfg().canvasW; x++) p[y][x] = px(x, y);
		return new Picture(p);
	}

	private static void toCanvas(Picture p) {
		Picture q = p.w() > 8 || p.h() > 8 ? fit8(p) : p;
		java.util.Arrays.fill(cfg().canvas, 0);
		cfg().canvasW = Math.max(1, q.w());
		cfg().canvasH = Math.max(1, Math.min(8, q.h()));
		for (int y = 0; y < cfg().canvasH; y++) for (int x = 0; x < cfg().canvasW; x++) setPx(x, y, q.px()[y][x]);
		useBig = false;
	}

	private static Picture fit8(Picture p) {
		int w = p.w() >= p.h() ? 8 : Math.max(1, Math.round(8f * p.w() / p.h()));
		Picture r = PixelArt.resize(p, w);
		if (r.h() > 8) {
			int[][] c = new int[8][];
			System.arraycopy(r.px(), 0, c, 0, 8);
			r = new Picture(c);
		}
		return r;
	}

	private static Picture art() {
		Picture p = useBig && big != null ? big : canvasPicture();
		return cfg().artMirror ? PixelArt.mirror(p) : p;
	}

	private static Colors colors() {
		try {
			return Colors.valueOf(cfg().artColors);
		} catch (Exception e) {
			return Colors.HEX;
		}
	}

	private static Transparent transparent() {
		try {
			return Transparent.valueOf(cfg().artTransparent);
		} catch (Exception e) {
			return Transparent.BG;
		}
	}

	public static List<String> lines() {
		var f = Minecraft.getInstance().font;
		int sp = Math.max(1, Math.round(f.width(cfg().artGlyph) / (float) Math.max(1, f.width(" "))));
		return PixelArt.toLines(art(), cfg().artGlyph, colors(), transparent(), cfg().artBgColor, sp);
	}

	// ------------------------------------------------------------------ widgets

	@Override
	public void init() {
		int lx = x + 6;
		cell = Math.max(10, Math.min(16, (h - 150) / 8));
		gx = lx;
		gy = y + 38;
		// size
		btn(lx + 18, y + 20, 14, "@minus", Ui.Style.FILLED, b -> resize(-1, 0));
		btn(lx + 46, y + 20, 14, "@plus", Ui.Style.FILLED, b -> resize(1, 0));
		btn(lx + 82, y + 20, 14, "@minus", Ui.Style.FILLED, b -> resize(0, -1));
		btn(lx + 110, y + 20, 14, "@plus", Ui.Style.FILLED, b -> resize(0, 1));

		int tx = gx + cell * 8 + 6, ty = gy;
		for (Tool t : Tool.values()) {
			btn(tx, ty, 62, t.t, Ui.Style.FILLED, b -> {
				tool = t;
				s.rebuild();
			}).sel(tool == t);
			ty += 18;
		}
		add(new Ui.Btn(tx, ty + 2, 20, 20, "", Ui.Style.GHOST, b -> s.pickColor(cfg().brushColor & 0xFFFFFF, c -> cfg().brushColor = 0xFF000000 | c))
			.swatch(cfg().brushColor & 0xFFFFFF).sel(true).tip("Цвет кисти " + Fmt.hexString(cfg().brushColor) + "\n§8клик — выбрать любой"));
		btn(tx + 22, ty + 4, 40, "Цвет…", Ui.Style.FILLED, b -> s.pickColor(cfg().brushColor & 0xFFFFFF, c -> cfg().brushColor = 0xFF000000 | c));
		ty += 26;
		btn(tx, ty, 62, "Очистить", Ui.Style.DANGER, b -> {
			java.util.Arrays.fill(cfg().canvas, 0);
			useBig = false;
		});
		btn(tx, ty += 18, 62, "Отразить", Ui.Style.FILLED, b -> {
			for (int y = 0; y < cfg().canvasH; y++) {
				for (int x = 0; x < cfg().canvasW / 2; x++) {
					int a = px(x, y);
					setPx(x, y, px(cfg().canvasW - 1 - x, y));
					setPx(cfg().canvasW - 1 - x, y, a);
				}
			}
		}).tip("Отразить холст по горизонтали");
		btn(tx, ty += 18, 62, "Сохранить", Ui.Style.FILLED, b -> saveCanvas()).tip("В список сохранённых рисунков");

		// palette
		int py = gy + cell * 8 + 6;
		for (int i = 0; i < 16; i++) {
			int c = Fmt.RGB[i];
			add(new Ui.Btn(lx + (i % 8) * 12, py + (i / 8) * 12, 11, 11, "", Ui.Style.GHOST, b -> {
				cfg().brushColor = 0xFF000000 | c;
				if (tool == Tool.ERASER || tool == Tool.PICK) tool = Tool.BRUSH;
				s.rebuild();
			}).swatch(c).sel((cfg().brushColor & 0xFFFFFF) == c).tip(Fmt.COLOR_NAMES[i]));
		}
		var recent = cfg().recentColors;
		for (int i = 0; i < Math.min(8, recent.size()); i++) {
			int c = recent.get(i);
			add(new Ui.Btn(lx + 100 + (i % 4) * 12, py + (i / 4) * 12, 11, 11, "", Ui.Style.GHOST, b -> {
				cfg().brushColor = 0xFF000000 | c;
				s.rebuild();
			}).swatch(c).tip(Fmt.hexString(c)));
		}

		// ---------------------------------------------------------- right side: loading and output
		rx = Math.max(gx + cell * 8 + 76, x + 200);
		int rw = x + w - 6 - rx;
		int ry = y + 20;
		box(rx, ry, 92, "Ник игрока", cfg().lastNick, 32, v -> cfg().lastNick = v);
		btn(rx + 94, ry, 44, "Я", Ui.Style.FILLED, b -> {
			cfg().lastNick = Minecraft.getInstance().getUser().getName();
			s.rebuild();
		}).tip("Подставить свой ник");
		int sx = rx;
		ry += 18;
		for (Source src : new Source[]{Source.FACE, Source.FACE_FLAT, Source.BUST, Source.BODY}) {
			int bw = src == Source.FACE_FLAT ? 70 : src == Source.BODY ? 64 : 46;
			btn(sx, ry, bw, src.title, Ui.Style.FILLED, b -> loadSkin(src)).sel(cfg().artSource.equals(src.name()))
				.tip(switch (src) {
					case FACE -> "Лицо 8×8 со вторым слоем (шлемом) — на холст для правки";
					case FACE_FLAT -> "Лицо 8×8 без второго слоя";
					case BUST -> "Голова и плечи 16×16 (готовый арт)";
					default -> "Весь игрок спереди 16×32 (готовый арт)";
				});
			sx += bw + 2;
		}
		ry += 22;
		box(rx, ry, Math.max(80, rw - 104), "PNG: ссылка или путь к файлу", imageWhere, 1024, v -> imageWhere = v);
		btn(rx + Math.max(80, rw - 104) + 2, ry, 54, "Открыть", Ui.Style.FILLED, b -> loadImage())
			.tip("Готовый пиксель-арт или любая картинка.\nДо 8×8 — попадёт на холст, больше — откроется в конвертере (вкладка «Картинка»).");
		btn(rx + Math.max(80, rw - 104) + 58, ry, 46, "Ш:" + cfg().artImageWidth, Ui.Style.FILLED, b -> {
			int[] opts = {8, 12, 16, 20, 24, 32};
			int i = 0;
			while (i < opts.length && opts[i] != cfg().artImageWidth) i++;
			cfg().artImageWidth = opts[(i + 1) % opts.length];
			b.label("Ш:" + cfg().artImageWidth);
		}).tip("Ширина, до которой уменьшается большая картинка");
		ry += 20;
		thumbsY = ry + 12;
		ry = thumbsY + 22;

		// output options
		btn(rx, ry, 40, "Знак " + cfg().artGlyph, Ui.Style.FILLED, b -> {
			int i = 0;
			while (i < GLYPHS.length && !GLYPHS[i].equals(cfg().artGlyph)) i++;
			cfg().artGlyph = GLYPHS[(i + 1) % GLYPHS.length];
			b.label("Знак " + cfg().artGlyph);
		}).tip("Символ одного пикселя");
		btn(rx + 42, ry, 76, colors().title, Ui.Style.FILLED, b -> {
			Colors[] v = Colors.values();
			cfg().artColors = v[(colors().ordinal() + 1) % v.length].name();
			b.label(colors().title);
		}).tip("Точные HEX — как на скине.\nСжатые — меньше разных цветов, короче команды.\n16 цветов MC — самые короткие команды.");
		btn(rx + 120, ry, 70, transparent().title, Ui.Style.FILLED, b -> {
			Transparent[] v = Transparent.values();
			cfg().artTransparent = v[(transparent().ordinal() + 1) % v.length].name();
			b.label(transparent().title);
		}).tip("Прозрачные пиксели: цветом фона подсказки, пробелами или обрезать пустые края");
		add(new Ui.Btn(rx + 192, ry + 1, 14, 14, "", Ui.Style.GHOST, b -> s.pickColor(cfg().artBgColor, c -> cfg().artBgColor = c))
			.swatch(cfg().artBgColor).tip("Цвет фона для прозрачных пикселей"));
		btn(rx + 208, ry, 50, "Зеркало", Ui.Style.FILLED, b -> {
			cfg().artMirror = !cfg().artMirror;
			b.sel(cfg().artMirror);
		}).sel(cfg().artMirror).tip("Отразить при вставке");
		if (big != null) {
			btn(rx + 260, ry, 66, useBig ? "Загруж." : "Холст", Ui.Style.FILLED, b -> {
				useBig = !useBig;
				s.rebuild();
			}).sel(useBig).tip("Что вставлять: загруженный арт " + big.w() + "×" + big.h() + " или холст");
		}

		int ay = y + h - 22;
		btn(rx, ay, 100, "@check В описание", Ui.Style.ACCENT, b -> sendLore(false)).tip("Добавить строки арта в конец описания предмета (/ie lore add)");
		btn(rx + 102, ay, 84, "Заменить всё", Ui.Style.DANGER, b -> sendLore(true)).tip("Удалить описание и вставить только арт");
		btn(rx + 188, ay, 84, "В редактор", Ui.Style.FILLED, b -> {
			Config.get().draftLore.addAll(lines());
			s.switchTo(EditorScreen.Tab.LORE);
		}).tip("Добавить в редактор описания, чтобы дописать текст рядом");
	}

	private void resize(int dw, int dh) {
		cfg().canvasW = Math.max(1, Math.min(8, cfg().canvasW + dw));
		cfg().canvasH = Math.max(1, Math.min(8, cfg().canvasH + dh));
		useBig = false;
	}

	private void saveCanvas() {
		Config.SavedArt a = new Config.SavedArt();
		a.w = cfg().canvasW;
		a.h = cfg().canvasH;
		a.px = new int[a.w * a.h];
		for (int y = 0; y < a.h; y++) for (int x = 0; x < a.w; x++) a.px[y * a.w + x] = px(x, y);
		a.title = "Рисунок " + (cfg().arts.size() + 1);
		cfg().arts.add(a);
		Config.save();
		s.toast("§aРисунок сохранён");
	}

	/** Puts a loaded picture where the page uses it: on the canvas when it fits 8×8, else as the big art. */
	public static void applyPicture(Picture p) {
		if (p.w() <= 8 && p.h() <= 8) toCanvas(p);
		else {
			big = p;
			useBig = true;
		}
	}

	private void loadSkin(Source src) {
		String nick = cfg().lastNick.trim();
		if (nick.isEmpty()) {
			s.toast("§cВведите ник");
			return;
		}
		cfg().artSource = src.name();
		status = "§7Загружаю скин " + nick + "…";
		run(PixelArt.loadSkin(nick), skin -> {
			Picture p = PixelArt.cut(skin, src, cfg().artImageWidth);
			if (p.w() <= 8 && p.h() <= 8) toCanvas(p);
			else {
				big = p;
				useBig = true;
			}
			status = "§aСкин " + nick + ": " + p.w() + "×" + p.h();
		});
		s.rebuild();
	}

	private void loadImage() {
		if (imageWhere.isBlank()) {
			s.toast("§cВставьте ссылку на PNG или путь к файлу");
			return;
		}
		status = "§7Открываю картинку…";
		run(PixelArt.loadImage(imageWhere), img -> {
			if (img.w() <= 8 && img.h() <= 8) {
				toCanvas(img);
				status = "§aАрт " + img.w() + "×" + img.h() + " на холсте";
			} else {
				// anything bigger goes through the converter: size, colors, command limits
				status = "§aКартинка " + img.w() + "×" + img.h() + " открыта во вкладке «Картинка»";
				ImagePage.load(img, imageWhere.trim());
				if (Minecraft.getInstance().gui.screen() == s) s.switchTo(EditorScreen.Tab.IMAGE);
			}
		});
	}

	private void run(CompletableFuture<Picture> f, java.util.function.Consumer<Picture> ok) {
		loading = true;
		f.whenComplete((p, err) -> Minecraft.getInstance().execute(() -> {
			loading = false;
			if (err != null) {
				Throwable c = err.getCause() != null ? err.getCause() : err;
				status = "§c" + c.getMessage();
			} else {
				ok.accept(p);
			}
			if (Minecraft.getInstance().gui.screen() == s) s.rebuild();
		}));
	}

	private void sendLore(boolean replace) {
		sendLines(s, lines(), replace, "пиксель-арт");
	}

	/** Puts art lines into the target item's lore: after the current lore, or instead of it. */
	public static void sendLines(EditorScreen s, List<String> l, boolean replace, String what) {
		if (l.isEmpty()) {
			s.toast("§cАрт пустой");
			return;
		}
		List<String> cur = Ie.loreOf(dev.itemeditgui.Target.stack());
		int have = replace ? 0 : cur.size();
		String warn = dev.itemeditgui.ServerReplies.loreWarning(have + l.size());
		if (warn != null) {
			s.toast("§c" + warn + (replace ? " — уменьшите высоту арта" : " — нажмите «Заменить всё» или уменьшите арт"));
			return;
		}
		List<String> want = new ArrayList<>(replace ? List.of() : cur);
		want.addAll(l);
		List<String> cmds = Ie.lorePlan(cur, want);
		if (cmds.isEmpty()) {
			s.toast("§7Арт уже такой");
			return;
		}
		dev.itemeditgui.Target.apply(cmds, what);
		s.toast("§dСтрок арта: " + l.size() + " §8· команд: " + cmds.size());
	}

	// ------------------------------------------------------------------ drawing

	@Override
	public void render(GuiGraphicsExtractor g, int mx, int my, float a) {
		int lx = x + 6;
		var font = s.getFont();
		Ui.title(g, "Холст (до 8×8)", lx, y + 6);
		g.text(font, "Ш", lx, y + 24, Ui.DIM, false);
		g.text(font, String.valueOf(cfg().canvasW), lx + 36, y + 24, Ui.TEXT, false);
		g.text(font, "В", lx + 68, y + 24, Ui.DIM, false);
		g.text(font, String.valueOf(cfg().canvasH), lx + 100, y + 24, Ui.TEXT, false);

		// grid
		Ui.checker(g, gx, gy, cell * 8, cell * 8, cell / 2);
		g.fill(gx + cell * cfg().canvasW, gy, gx + cell * 8, gy + cell * 8, 0xC0100C16);
		g.fill(gx, gy + cell * cfg().canvasH, gx + cell * cfg().canvasW, gy + cell * 8, 0xC0100C16);
		for (int y = 0; y < cfg().canvasH; y++) {
			for (int x = 0; x < cfg().canvasW; x++) {
				int c = px(x, y);
				if ((c >>> 24) != 0) g.fill(gx + x * cell, gy + y * cell, gx + (x + 1) * cell, gy + (y + 1) * cell, 0xFF000000 | PixelArt.shown(c, colors()));
			}
		}
		for (int i = 0; i <= 8; i++) {
			g.fill(gx + i * cell, gy, gx + i * cell + 1, gy + cell * 8, 0x22FFFFFF);
			g.fill(gx, gy + i * cell, gx + cell * 8, gy + i * cell + 1, 0x22FFFFFF);
		}
		int hx = (int) Math.floor((mx - gx) / (double) cell), hy = (int) Math.floor((my - gy) / (double) cell);
		if (hx >= 0 && hy >= 0 && hx < cfg().canvasW && hy < cfg().canvasH) Ui.border(g, gx + hx * cell, gy + hy * cell, cell + 1, cell + 1, 0xFFFFFFFF);
		if (useBig && big != null) {
			g.fill(gx, gy, gx + cell * 8, gy + cell * 8, 0x99000000);
			g.centeredText(font, "Вставляется", gx + cell * 4, gy + cell * 4 - 9, Ui.TEXT);
			g.centeredText(font, "загруженный арт", gx + cell * 4, gy + cell * 4 + 1, Ui.TEXT);
		}
		g.text(font, Fmt.parse("§8ЛКМ — рисовать, ПКМ — стереть"), lx, gy + cell * 8 + 32, 0xFFFFFFFF, false);

		// right side
		Ui.title(g, "Загрузить готовый арт", rx, y + 6);
		g.text(font, Fmt.parse(loading ? "§7Загрузка…" : status), rx, thumbsY - 12 + 0, 0xFFFFFFFF, false);
		drawThumbs(g, mx, my);

		// preview
		List<String> l = lines();
		List<Component> comps = new ArrayList<>();
		ItemStackName(comps);
		for (String line : l) comps.add(Fmt.parse(line, 0xAA00AA));
		int py = thumbsY + 46;
		int maxLines = Math.max(3, (y + h - 30 - py - 20) / 10);
		Ui.drawTooltipPreview(g, comps, rx, py, x + w - rx - 6, maxLines);
		int maxLen = 0;
		for (String line : l) maxLen = Math.max(maxLen, ("/" + Ie.loreAdd(line)).length());
		int maxL = cfg().maxLoreLines;
		g.text(font, Fmt.parse("§8строк: " + (maxL > 0 ? (l.size() > maxL ? "§c" : "§7") + l.size() + "§8/" + maxL : "§7" + l.size()) + "  §8самая длинная команда: " + Ui.lengthTag(maxLen, cfg().warnLength)
			+ (l.isEmpty() ? "" : "  §8≈" + CommandQueue.etaSeconds(l.size()) + " с")), rx, y + h - 34, 0xFFFFFFFF, false);
	}

	private static void ItemStackName(List<Component> comps) {
		var held = dev.itemeditgui.Target.stack();
		comps.add(held.isEmpty() ? Component.literal("Предмет") : held.getHoverName());
	}

	private void drawThumbs(GuiGraphicsExtractor g, int mx, int my) {
		var arts = cfg().arts;
		g.text(s.getFont(), Fmt.parse("§8Сохранённые: " + (arts.isEmpty() ? "нет (кнопка «Сохранить» под холстом)" : "ЛКМ — на холст, ПКМ — удалить")), rx, thumbsY, 0xFFFFFFFF, false);
		int tx = rx, ty = thumbsY + 10;
		for (int i = 0; i < arts.size(); i++) {
			if (tx + 18 > x + w - 6) break;
			Config.SavedArt a = arts.get(i);
			boolean hot = Ui.in(mx, my, tx, ty, 18, 18);
			g.fill(tx, ty, tx + 18, ty + 18, hot ? 0xFFFFFFFF : 0xFF2B2339);
			Ui.checker(g, tx + 1, ty + 1, 16, 16, 4);
			int c = Math.max(1, 16 / Math.max(a.w, a.h));
			for (int y = 0; y < a.h; y++) for (int x = 0; x < a.w; x++) {
				int p = a.px[y * a.w + x];
				if ((p >>> 24) != 0) g.fill(tx + 1 + x * c, ty + 1 + y * c, tx + 1 + (x + 1) * c, ty + 1 + (y + 1) * c, 0xFF000000 | p);
			}
			tx += 20;
		}
	}

	// ------------------------------------------------------------------ input

	private boolean paintAt(double mx, double my, boolean erase) {
		int cx = (int) Math.floor((mx - gx) / (double) cell), cy = (int) Math.floor((my - gy) / (double) cell);
		if (cx < 0 || cy < 0 || cx >= cfg().canvasW || cy >= cfg().canvasH) return false;
		useBig = false;
		if (erase) {
			setPx(cx, cy, 0);
			return true;
		}
		switch (tool) {
			case BRUSH -> setPx(cx, cy, paintColor);
			case ERASER -> setPx(cx, cy, 0);
			case FILL -> flood(cx, cy, px(cx, cy), paintColor);
			case PICK -> {
				int c = px(cx, cy);
				if ((c >>> 24) != 0) {
					cfg().brushColor = c;
					tool = Tool.BRUSH;
					s.rebuild();
				}
			}
		}
		return true;
	}

	private void flood(int x, int y, int from, int to) {
		if (from == to) return;
		java.util.ArrayDeque<int[]> q = new java.util.ArrayDeque<>();
		q.add(new int[]{x, y});
		while (!q.isEmpty()) {
			int[] p = q.poll();
			if (p[0] < 0 || p[1] < 0 || p[0] >= cfg().canvasW || p[1] >= cfg().canvasH || px(p[0], p[1]) != from) continue;
			setPx(p[0], p[1], to);
			q.add(new int[]{p[0] + 1, p[1]});
			q.add(new int[]{p[0] - 1, p[1]});
			q.add(new int[]{p[0], p[1] + 1});
			q.add(new int[]{p[0], p[1] - 1});
		}
	}

	private static double lastPX, lastPY;

	@Override
	public boolean clickFirst(double mx, double my, int button) {
		if (!Ui.in(mx, my, gx, gy, cell * 8, cell * 8) || (button != 0 && button != 1)) return false;
		paintColor = cfg().brushColor | 0xFF000000;
		painting = tool == Tool.BRUSH || tool == Tool.ERASER || button == 1;
		paintErase = button == 1;
		paintAt(mx, my, button == 1);
		lastPX = mx;
		lastPY = my;
		return true;
	}

	@Override
	public boolean click(double mx, double my, int button) {
		// saved thumbnails
		int tx = rx, ty = thumbsY + 10;
		for (int i = 0; i < cfg().arts.size(); i++) {
			if (tx + 18 > x + w - 6) break;
			if (Ui.in(mx, my, tx, ty, 18, 18)) {
				Config.SavedArt a = cfg().arts.get(i);
				if (button == 1) {
					cfg().arts.remove(i);
					Config.save();
				} else {
					int[][] p = new int[a.h][a.w];
					for (int y = 0; y < a.h; y++) for (int x = 0; x < a.w; x++) p[y][x] = a.px[y * a.w + x];
					toCanvas(new Picture(p));
					s.rebuild();
				}
				return true;
			}
			tx += 20;
		}
		return false;
	}

	private static boolean paintErase;

	@Override
	public boolean drag(double mx, double my, int button) {
		if (painting) {
			// fill every cell along the way, so a quick stroke has no gaps
			int steps = (int) Math.ceil(Math.max(Math.abs(mx - lastPX), Math.abs(my - lastPY)) / Math.max(1, cell / 2.0));
			for (int i = 1; i <= Math.max(1, steps); i++) {
				double t = i / (double) Math.max(1, steps);
				paintAt(lastPX + (mx - lastPX) * t, lastPY + (my - lastPY) * t, paintErase);
			}
			lastPX = mx;
			lastPY = my;
			return true;
		}
		return false;
	}

	@Override
	public void release() {
		painting = false;
	}

	@Override
	public void leave() {
		Config.save();
	}
}
