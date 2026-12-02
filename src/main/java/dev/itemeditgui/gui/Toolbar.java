package dev.itemeditgui.gui;

import dev.itemeditgui.Config;
import dev.itemeditgui.text.Fmt;
import net.minecraft.client.gui.components.EditBox;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * The formatting row shared by the name and lore pages: 16 colors, formats, a free hex color and
 * a gradient block. Codes go in at the cursor of the given text field.
 */
public final class Toolbar {
	private Toolbar() {
	}

	public record Gradient(String name, List<Integer> stops) {
	}

	public static final List<Gradient> GRADIENTS = List.of(
		new Gradient("Закат", List.of(0xFF5F6D, 0xFFC371)),
		new Gradient("Океан", List.of(0x2193B0, 0x6DD5ED)),
		new Gradient("Огонь", List.of(0xFF0000, 0xFF8C00, 0xFFE100)),
		new Gradient("Золото", List.of(0xFFD700, 0xFFF4B0, 0xD4A017)),
		new Gradient("Токсик", List.of(0x00FF87, 0x60EFFF)),
		new Gradient("Фиалка", List.of(0x8E2DE2, 0xF000FF)),
		new Gradient("Лёд", List.of(0xE0FFFF, 0x7FDBFF, 0x0074D9)),
		new Gradient("Кровь", List.of(0x8B0000, 0xFF2E2E)),
		new Gradient("Розовый", List.of(0xFF9A9E, 0xFAD0C4, 0xFF6FD8)),
		new Gradient("Изумруд", List.of(0x11998E, 0x38EF7D)),
		new Gradient("Неон", List.of(0xFC00FF, 0x00DBDE)),
		new Gradient("Радуга", Fmt.rainbow(7))
	);

	public static void insert(EditorScreen s, EditBox box, String code) {
		if (box == null) return;
		box.insertText(code);
		s.setFocused(box);
		box.setFocused(true);
	}

	/** Colors and formats in one row; returns the x after the last button. */
	public static int colors(EditorScreen s, int x, int y, Supplier<EditBox> target) {
		for (int i = 0; i < 16; i++) {
			int idx = i;
			s.add(new Ui.Btn(x + i * 11, y, 10, 10, "", Ui.Style.GHOST, b -> insert(s, target.get(), "&" + Fmt.CODES[idx]))
				.swatch(Fmt.RGB[i]).tip(Fmt.COLOR_NAMES[i] + " §8&" + Fmt.CODES[i]));
		}
		int fx = x + 16 * 11 + 4;
		String[][] f = {{"l", "§lB", "Жирный &l"}, {"o", "§oI", "Курсив &o"}, {"n", "§nU", "Подчёркнутый &n"},
			{"m", "§mS", "Зачёркнутый &m"}, {"k", "§k?", "Мигающий &k"}, {"r", "R", "Сброс &r"}};
		for (String[] it : f) {
			s.add(new Ui.Btn(fx, y - 3, 14, 16, it[1], Ui.Style.FILLED, b -> insert(s, target.get(), "&" + it[0])).tip(it[2]));
			fx += 15;
		}
		s.add(new Ui.Btn(fx + 2, y - 3, 30, 16, "HEX", Ui.Style.FILLED, b -> {
			EditBox box = target.get();
			int last = Config.get().recentColors.isEmpty() ? 0xC77DFF : Config.get().recentColors.getFirst();
			s.pickColor(last, c -> {
				// the screen rebuilds after the picker: re-resolve the field
				EditBox nb = target.get();
				insert(s, nb != null ? nb : box, Fmt.hex(c));
			});
		}).tip("Любой цвет: " + Fmt.hex(0xC77DFF) + "§8 (формат меняется в настройках)"));
		return fx + 34;
	}

	/** Gradient stops editor: swatches (click = change, right part = remove), +, preset gradients. */
	public static void gradientRow(EditorScreen s, int x, int y, int w, Runnable changed) {
		Config cfg = Config.get();
		List<Integer> stops = cfg.gradientStops;
		int gx = x;
		for (int i = 0; i < stops.size(); i++) {
			int idx = i;
			s.add(new Ui.Btn(gx, y, 14, 14, "", Ui.Style.GHOST, b -> s.pickColor(stops.get(idx), c -> {
				stops.set(idx, c);
				changed.run();
			})).swatch(stops.get(i)).tip("Цвет " + (i + 1) + ": " + Fmt.hexString(stops.get(i)) + "\n§8клик — изменить"));
			gx += 16;
		}
		if (stops.size() < 6) {
			s.add(new Ui.Btn(gx, y, 14, 14, "@plus", Ui.Style.FILLED, b -> {
				stops.add(stops.getLast());
				changed.run();
				s.rebuild();
			}).tip("Добавить цвет"));
			gx += 16;
		}
		if (stops.size() > 2) {
			s.add(new Ui.Btn(gx, y, 14, 14, "@minus", Ui.Style.FILLED, b -> {
				stops.removeLast();
				changed.run();
				s.rebuild();
			}).tip("Убрать последний цвет"));
			gx += 16;
		}
		s.add(new Ui.Btn(gx, y, 14, 14, "@swap", Ui.Style.FILLED, b -> {
			java.util.Collections.reverse(stops);
			changed.run();
			s.rebuild();
		}).tip("Развернуть"));
		gx += 20;
		// formats for the gradient
		String[][] f = {{"l", "§lB"}, {"o", "§oI"}, {"n", "§nU"}, {"m", "§mS"}};
		for (String[] it : f) {
			boolean on = cfg.gradientFormats.contains("&" + it[0]);
			s.add(new Ui.Btn(gx, y, 14, 14, it[1], Ui.Style.FILLED, b -> {
				String code = "&" + it[0];
				cfg.gradientFormats = cfg.gradientFormats.contains(code) ? cfg.gradientFormats.replace(code, "") : cfg.gradientFormats + code;
				changed.run();
				s.rebuild();
			}).sel(on).tip("Формат для всего градиента"));
			gx += 15;
		}
		gx += 4;
		// presets
		int left = x + w - gx;
		int per = 16;
		int shown = Math.max(0, Math.min(GRADIENTS.size(), left / per));
		for (int i = 0; i < shown; i++) {
			Gradient gr = GRADIENTS.get(i);
			s.add(new GradBtn(gx + i * per, y, 14, 14, gr, () -> {
				stops.clear();
				stops.addAll(gr.stops());
				changed.run();
				s.rebuild();
			}));
		}
	}

	/** A small swatch showing a whole gradient. */
	public static final class GradBtn extends net.minecraft.client.gui.components.AbstractButton {
		private final Gradient gr;
		private final Runnable r;

		GradBtn(int x, int y, int w, int h, Gradient gr, Runnable r) {
			super(x, y, w, h, net.minecraft.network.chat.Component.literal(gr.name()));
			this.gr = gr;
			this.r = r;
			setTooltip(net.minecraft.client.gui.components.Tooltip.create(Fmt.parse(Fmt.gradient(gr.name(), gr.stops(), "", 1))));
		}

		@Override
		public void onPress(net.minecraft.client.input.InputWithModifiers input) {
			r.run();
		}

		@Override
		protected void extractContents(net.minecraft.client.gui.GuiGraphicsExtractor g, int mx, int my, float a) {
			int x = getX(), y = getY(), w = getWidth(), h = getHeight();
			g.fill(x, y, x + w, y + h, isHoveredOrFocused() ? 0xFFFFFFFF : 0xFF000000);
			for (int i = 1; i < w - 1; i++) {
				g.fill(x + i, y + 1, x + i + 1, y + h - 1, 0xFF000000 | Fmt.sample(gr.stops(), (i - 1) / (float) (w - 3)));
			}
		}

		@Override
		protected void updateWidgetNarration(net.minecraft.client.gui.narration.NarrationElementOutput out) {
			defaultButtonNarrationText(out);
		}
	}

	/** A preview strip of the current gradient. */
	public static void drawStops(net.minecraft.client.gui.GuiGraphicsExtractor g, int x, int y, int w, int h) {
		List<Integer> stops = Config.get().gradientStops;
		for (int i = 0; i < w; i++) g.fill(x + i, y, x + i + 1, y + h, 0xFF000000 | Fmt.sample(stops, i / (float) Math.max(1, w - 1)));
	}

	public static List<String> splitLines(String s) {
		List<String> l = new ArrayList<>();
		for (String p : s.split("\n", -1)) l.add(p);
		return l;
	}

	public static void noop(Consumer<String> c) {
	}
}
