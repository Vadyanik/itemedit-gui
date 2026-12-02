package dev.itemeditgui.gui.pages;

import dev.itemeditgui.CommandQueue;
import dev.itemeditgui.Config;
import dev.itemeditgui.Ie;
import dev.itemeditgui.gui.EditorScreen;
import dev.itemeditgui.gui.Toolbar;
import dev.itemeditgui.gui.Ui;
import dev.itemeditgui.text.Fmt;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.input.KeyEvent;

import java.util.List;

/** Lore: a list of lines with editing, reordering, gradients, a smart apply and every /ie lore subcommand. */
public class LorePage extends EditorScreen.Page {
	private static int selected = 0;
	private static double scroll;
	private EditBox line;
	private EditBox copyFile, replFrom, replTo;
	private static String copyFileV = "", replFromV = "", replToV = "";
	private int lx, ly, lw, lh;

	public LorePage(EditorScreen s) {
		super(s);
	}

	private List<String> lore() {
		return Config.get().draftLore;
	}

	@Override
	public void init() {
		lx = x + 6;
		ly = y + 20;
		lw = w - 12 - 112;
		lh = Math.max(40, h - 20 - 122);
		clampSel();
		int ey = ly + lh + 6;
		line = box(lx, ey, lw, lore().isEmpty() ? "Нажмите «+ строка»" : "Текст строки " + (selected + 1), lore().isEmpty() ? "" : lore().get(selected), 4096, v -> {
			if (!lore().isEmpty() && selected < lore().size()) lore().set(selected, v);
		});
		line.setEditable(!lore().isEmpty());
		Toolbar.colors(s, lx, ey + 24, () -> line);

		int rx = x + w - 112, rw = 104, ry = ly;
		btn(rx, ry, rw, "@plus строка", Ui.Style.ACCENT, b -> {
			int at = lore().isEmpty() ? 0 : selected + 1;
			lore().add(at, "");
			selected = at;
			s.rebuild();
			s.setFocused(line);
		}).tip("Новая строка после выбранной");
		btn(rx, ry += 18, rw, "Вставить выше", Ui.Style.FILLED, b -> {
			lore().add(Math.min(selected, lore().size()), "");
			s.rebuild();
		});
		btn(rx, ry += 18, rw, "Дублировать", Ui.Style.FILLED, b -> {
			if (lore().isEmpty()) return;
			lore().add(selected + 1, lore().get(selected));
			selected++;
			s.rebuild();
		});
		btn(rx, ry += 18, 51, "@up", Ui.Style.FILLED, b -> move(-1)).tip("Выше (Alt+↑)");
		btn(rx + 53, ry, 51, "@down", Ui.Style.FILLED, b -> move(1)).tip("Ниже (Alt+↓)");
		btn(rx, ry += 18, rw, "Удалить строку", Ui.Style.DANGER, b -> {
			if (lore().isEmpty()) return;
			lore().remove(selected);
			clampSel();
			s.rebuild();
		});
		btn(rx, ry += 22, rw, "Градиент строке", Ui.Style.FILLED, b -> {
			if (lore().isEmpty()) return;
			Config c = Config.get();
			lore().set(selected, Fmt.gradient(lore().get(selected), c.gradientStops, c.gradientFormats, c.gradientStep));
			s.rebuild();
		}).tip("Градиент с вкладки «Название»");
		btn(rx, ry += 18, rw, "Радуга строке", Ui.Style.FILLED, b -> {
			if (lore().isEmpty()) return;
			lore().set(selected, Fmt.gradient(lore().get(selected), Fmt.rainbow(7), Config.get().gradientFormats, Config.get().gradientStep));
			s.rebuild();
		});
		btn(rx, ry += 18, rw, "Градиент на всё", Ui.Style.FILLED, b -> {
			// one gradient running through all lines top to bottom
			Config c = Config.get();
			int n = lore().size();
			for (int i = 0; i < n; i++) {
				float t0 = n == 1 ? 0 : i / (float) n, t1 = n == 1 ? 1 : (i + 1) / (float) n;
				lore().set(i, Fmt.gradient(lore().get(i), List.of(Fmt.sample(c.gradientStops, t0), Fmt.sample(c.gradientStops, t1)), c.gradientFormats, c.gradientStep));
			}
			s.rebuild();
		}).tip("Один градиент сверху вниз через все строки");
		btn(rx, ry += 22, rw, "Из предмета", Ui.Style.FILLED, b -> {
			lore().clear();
			lore().addAll(Ie.loreOf(dev.itemeditgui.Target.stack()));
			selected = 0;
			s.rebuild();
			s.toast("§aЗагружено строк: " + lore().size());
		}).tip("Загрузить описание предмета в руке");
		btn(rx, ry += 18, rw, "Очистить список", Ui.Style.DANGER, b -> {
			lore().clear();
			selected = 0;
			s.rebuild();
		}).tip("Только в редакторе, предмет не меняется");
		btn(rx, ry += 18, rw, "В пресет", Ui.Style.FILLED, b -> {
			PresetsPage.newFromEditor(false, true, false);
			s.switchTo(EditorScreen.Tab.PRESETS);
		});

		// native ItemEdit subcommands
		int ny = y + h - 42;
		int nx = lx;
		btn(nx, ny, 56, "Copy", Ui.Style.FILLED, b -> send(Ie.loreCopy())).tip("/ie lore copy — скопировать описание предмета на сервере");
		btn(nx += 58, ny, 56, "Paste", Ui.Style.FILLED, b -> send(Ie.lorePaste())).tip("/ie lore paste — вставить скопированное описание");
		btn(nx += 58, ny, 66, "CopyBook", Ui.Style.FILLED, b -> send(Ie.loreCopyBook())).tip("/ie lore copybook — взять описание из страниц книги в руке");
		copyFile = box(nx += 68, ny, 70, "путь", copyFileV, 200, v -> copyFileV = v);
		btn(nx += 72, ny, 56, "CopyFile", Ui.Style.FILLED, b -> {
			if (copyFileV.isBlank()) s.toast("§cУкажите путь из loreCopy.yml");
			else send(Ie.loreCopyFile(copyFileV));
		}).tip("/ie lore copyfile <путь> — описание из файла loreCopy.yml на сервере");
		replFrom = box(nx += 60, ny, 60, "что", replFromV, 200, v -> replFromV = v);
		replTo = box(nx += 62, ny, 60, "на что", replToV, 200, v -> replToV = v);
		btn(nx += 62, ny, 58, "Replace", Ui.Style.FILLED, b -> {
			if (replFromV.isEmpty()) s.toast("§cЧто заменить?");
			else send(Ie.loreReplace(replFromV, replToV));
		}).tip("/ie lore replace <что> <на что> — заменить все вхождения в описании предмета");

		int ay = y + h - 22;
		btn(lx, ay, 120, "@check Применить", Ui.Style.ACCENT, b -> apply(false))
			.tip("Отправить только изменённые строки (set/add/remove)");
		btn(lx + 122, ay, 110, "Перезаписать всё", Ui.Style.FILLED, b -> apply(true)).tip("/ie lore reset, затем add каждой строки");
		btn(lx + 234, ay, 100, "Строку: add", Ui.Style.FILLED, b -> {
			if (!lore().isEmpty()) send(Ie.loreAdd(lore().get(selected)));
		}).tip("Добавить выбранную строку в конец описания предмета");
		btn(lx + 336, ay, 100, "Строку: set", Ui.Style.FILLED, b -> {
			if (!lore().isEmpty()) send(Ie.loreSet(selected, lore().get(selected)));
		}).tip("Заменить строку с этим номером у предмета");
		btn(lx + 438, ay, 70, "Reset", Ui.Style.DANGER, b -> send(Ie.loreReset())).tip("/ie lore reset — удалить всё описание у предмета");
	}

	private void send(String c) {
		Ie.send(c);
		s.toast("§d§7/" + c);
	}

	private void apply(boolean full) {
		String warn = dev.itemeditgui.ServerReplies.loreWarning(lore().size());
		if (warn != null) {
			s.toast("§c" + warn + " — удалите лишние строки");
			return;
		}
		List<String> cmds;
		if (full) {
			cmds = new java.util.ArrayList<>();
			cmds.add(Ie.loreReset());
			for (String l : lore()) cmds.add(Ie.loreAdd(l));
		} else {
			cmds = Ie.lorePlan(Ie.loreOf(dev.itemeditgui.Target.stack()), lore());
		}
		if (cmds.isEmpty()) {
			s.toast("§7Описание уже такое");
			return;
		}
		dev.itemeditgui.Target.apply(cmds, "описание");
		s.toast("§dОтправляется команд: " + cmds.size());
	}

	private void move(int d) {
		int to = selected + d;
		if (lore().isEmpty() || to < 0 || to >= lore().size()) return;
		String t = lore().remove(selected);
		lore().add(to, t);
		selected = to;
		s.rebuild();
	}

	private void clampSel() {
		if (selected >= lore().size()) selected = Math.max(0, lore().size() - 1);
	}

	@Override
	public void render(GuiGraphicsExtractor g, int mx, int my, float a) {
		Ui.title(g, "Описание (лор)", lx, y + 6);
		int maxLines = Config.get().maxLoreLines;
		String count = maxLines > 0 ? (lore().size() > maxLines ? "§c" : "§7") + lore().size() + "§8/" + maxLines : "§7" + lore().size();
		g.text(s.getFont(), Fmt.parse("§8строк: " + count + " §8· клик — выбрать, колесо — прокрутка"), lx + 90, y + 6, 0xFFFFFFFF, false);
		Ui.tooltipBox(g, lx, ly, lw, lh);
		int rowH = 11;
		int max = Math.max(0, lore().size() * rowH - (lh - 6));
		scroll = Math.max(0, Math.min(scroll, max));
		g.enableScissor(lx + 2, ly + 2, lx + lw - 2, ly + lh - 2);
		int ry = ly + 4 - (int) scroll;
		for (int i = 0; i < lore().size(); i++) {
			if (ry + rowH >= ly && ry <= ly + lh) {
				if (i == selected) g.fill(lx + 2, ry - 1, lx + lw - 2, ry + rowH - 1, 0x40C77DFF);
				else if (Ui.in(mx, my, lx, ry - 1, lw, rowH)) g.fill(lx + 2, ry - 1, lx + lw - 2, ry + rowH - 1, 0x14FFFFFF);
				g.text(s.getFont(), String.valueOf(i + Config.get().lineBase), lx + 4, ry + 1, Ui.FAINT, false);
				String t = lore().get(i);
				if (Fmt.strip(t).isEmpty()) g.text(s.getFont(), "·", lx + 20, ry + 1, Ui.FAINT, false);
				else g.text(s.getFont(), Fmt.parse(t, 0xAA00AA), lx + 20, ry + 1, 0xFFFFFFFF, true);
			}
			ry += rowH;
		}
		g.disableScissor();
		if (lore().isEmpty()) g.centeredText(s.getFont(), "Описание пустое", lx + lw / 2, ly + lh / 2 - 4, Ui.FAINT);

		if (!lore().isEmpty()) {
			int len = ("/" + Ie.loreSet(selected, lore().get(selected))).length();
			g.text(s.getFont(), Fmt.parse(Ui.lengthTag(len, Config.get().warnLength)), lx + lw - 50, ly + lh + 26 + 4, 0xFFFFFFFF, false);
		}
		Ui.label(g, "Команды ItemEdit:", lx, y + h - 54);
	}

	@Override
	public boolean click(double mx, double my, int button) {
		if (Ui.in(mx, my, lx, ly, lw, lh)) {
			int i = (int) ((my - ly - 3 + scroll) / 11);
			if (i >= 0 && i < lore().size()) {
				selected = i;
				s.rebuild();
				s.setFocused(line);
			}
			return true;
		}
		return false;
	}

	@Override
	public boolean scroll(double mx, double my, double dy) {
		if (Ui.in(mx, my, lx, ly, lw, lh)) {
			scroll -= dy * 22;
			return true;
		}
		return false;
	}

	@Override
	public boolean key(KeyEvent e) {
		if (e.hasAltDown() && e.isUp()) {
			move(-1);
			return true;
		}
		if (e.hasAltDown() && e.isDown()) {
			move(1);
			return true;
		}
		if (line != null && line.isFocused() && e.isConfirmation()) {
			lore().add(selected + 1, "");
			selected++;
			s.rebuild();
			s.setFocused(line);
			return true;
		}
		if (line != null && line.isFocused() && (e.isUp() || e.isDown()) && !lore().isEmpty()) {
			selected = Math.max(0, Math.min(lore().size() - 1, selected + (e.isUp() ? -1 : 1)));
			s.rebuild();
			s.setFocused(line);
			return true;
		}
		return false;
	}
}
