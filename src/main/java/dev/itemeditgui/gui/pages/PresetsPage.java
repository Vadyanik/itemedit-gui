package dev.itemeditgui.gui.pages;

import dev.itemeditgui.Config;
import dev.itemeditgui.Config.Preset;
import dev.itemeditgui.Ie;
import dev.itemeditgui.gui.EditorScreen;
import dev.itemeditgui.gui.Ui;
import dev.itemeditgui.text.Fmt;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.ArrayList;
import java.util.List;

/**
 * Saved looks: name + lore + model in one click. Double click a preset to put it on the held item,
 * ★ makes it the quick preset for the hotkey, "Для массовой" picks it for the mass rename.
 */
public class PresetsPage extends EditorScreen.Page {
	private static int selected = -1;
	private static double scroll;
	private static long lastClick;
	private int lx, ly, lw, lh;
	private static final int ROW = 24;

	public PresetsPage(EditorScreen s) {
		super(s);
	}

	private static List<Preset> presets() {
		return Config.get().presets;
	}

	/** Makes a preset from the editor drafts and selects it. */
	public static void newFromEditor(boolean name, boolean lore, boolean model) {
		Config c = Config.get();
		Preset p = new Preset();
		p.setName = name && !c.draftName.isBlank();
		p.name = c.draftName;
		p.setLore = lore;
		p.lore = new ArrayList<>(c.draftLore);
		p.setModel = model;
		p.model = c.draftModel;
		String t = Fmt.strip(c.draftName).trim();
		p.title = !t.isEmpty() && name ? t : model && !c.draftModel.isEmpty() ? c.draftModel : "Пресет " + (c.presets.size() + 1);
		ItemStack held = dev.itemeditgui.Target.stack();
		if (!held.isEmpty()) p.icon = BuiltInRegistries.ITEM.getKey(held.getItem()).toString();
		c.presets.add(p);
		selected = c.presets.size() - 1;
		Config.save();
	}

	/** Makes a preset that copies the held item's name, lore and model. */
	public static void newFromHeld() {
		ItemStack h = dev.itemeditgui.Target.stack();
		Preset p = new Preset();
		p.setName = true;
		p.clearName = h.getCustomName() == null;
		p.name = Ie.nameOf(h);
		p.setLore = true;
		p.lore = new ArrayList<>(Ie.loreOf(h));
		String m = Ie.modelOf(h);
		p.setModel = !m.isEmpty();
		p.model = m;
		String t = Fmt.strip(p.name).trim();
		p.title = t.isEmpty() ? "Как " + h.getHoverName().getString() : t;
		if (!h.isEmpty()) p.icon = BuiltInRegistries.ITEM.getKey(h.getItem()).toString();
		Config.get().presets.add(p);
		selected = Config.get().presets.size() - 1;
		Config.save();
	}

	private Preset sel() {
		return selected >= 0 && selected < presets().size() ? presets().get(selected) : null;
	}

	@Override
	public void init() {
		lx = x + 6;
		ly = y + 40;
		if (sel() == null && !presets().isEmpty()) selected = 0;
		lw = Math.min(220, w / 2 - 10);
		lh = h - 40 - 6;
		btn(lx, y + 18, 72, "@plus Из редактора", Ui.Style.ACCENT, b -> {
			newFromEditor(true, !Config.get().draftLore.isEmpty(), !Config.get().draftModel.isEmpty());
			s.rebuild();
		}).tip("Название, описание и модель из вкладок редактора");
		btn(lx + 74, y + 18, 72, "@plus Из предмета", Ui.Style.FILLED, b -> {
			newFromHeld();
			s.rebuild();
		}).tip("Скопировать имя, описание и модель предмета в руке");
		btn(lx + 148, y + 18, 70, "@plus Пустой", Ui.Style.FILLED, b -> {
			Preset p = new Preset();
			p.title = "Пресет " + (presets().size() + 1);
			presets().add(p);
			selected = presets().size() - 1;
			s.rebuild();
		});

		Preset p = sel();
		int dx = lx + lw + 10, dw = x + w - 6 - dx;
		if (p == null) return;
		int dy = y + 18;
		box(dx, dy, dw - 60, "Название пресета", p.title, 64, v -> p.title = v);
		btn(dx + dw - 58, dy, 58, "Иконка", Ui.Style.FILLED, b -> {
			ItemStack h = dev.itemeditgui.Target.stack();
			if (!h.isEmpty()) p.icon = BuiltInRegistries.ITEM.getKey(h.getItem()).toString();
		}).tip("Иконка = предмет в руке");
		dy += 22;
		btn(dx, dy, 70, (p.setName ? "@box_checked" : "@box") + " Имя", Ui.Style.FILLED, b -> {
			p.setName = !p.setName;
			s.rebuild();
		}).sel(p.setName);
		btn(dx + 72, dy, 90, (p.clearName ? "@box_checked" : "@box") + " Ванильное", Ui.Style.FILLED, b -> {
			p.clearName = !p.clearName;
			s.rebuild();
		}).sel(p.clearName).tip("Сбросить имя (rename -clear) вместо установки");
		dy += 18;
		if (p.setName && !p.clearName) box(dx, dy, dw, "Название (&-коды)", p.name, 4096, v -> p.name = v);
		dy += 22;
		btn(dx, dy, 90, (p.setLore ? "@box_checked" : "@box") + " Описание", Ui.Style.FILLED, b -> {
			p.setLore = !p.setLore;
			s.rebuild();
		}).sel(p.setLore);
		btn(dx + 92, dy, 90, "@left из редактора", Ui.Style.FILLED, b -> {
			p.lore = new ArrayList<>(Config.get().draftLore);
			p.setLore = true;
			s.rebuild();
		}).tip("Взять строки из вкладки «Описание»");
		btn(dx + 184, dy, 80, "@right в редактор", Ui.Style.FILLED, b -> {
			Config.get().draftLore.clear();
			Config.get().draftLore.addAll(p.lore);
			s.switchTo(EditorScreen.Tab.LORE);
		});
		dy += 22;
		btn(dx, dy, 90, (p.setModel ? "@box_checked" : "@box") + " Модель", Ui.Style.FILLED, b -> {
			p.setModel = !p.setModel;
			s.rebuild();
		}).sel(p.setModel).tip("Модель ресурс-пака; пусто = снять модель");
		if (p.setModel) box(dx + 92, dy, dw - 92, "имя модели (пусто — снять)", p.model, 128, v -> p.model = v);
		dy += 22;
		String[][] vars = {{"{ник}", "Ник"}, {"{дата}", "Дата"}, {" №{серия}", "№ серии"}, {" #{общий}", "№ общий"}, {" {id}", "ID"}};
		int tx = dx;
		int tw = (dw - 4 * 2 - 18 - 2 - 96) / vars.length;
		for (String[] v : vars) {
			btn(tx, dy, tw - 2, "+" + v[1], Ui.Style.FILLED, b -> {
				if (!p.setName || p.clearName) {
					s.toast("§eВключите «Имя», чтобы вставить в название");
					return;
				}
				p.name = p.name + v[0];
				s.rebuild();
			}).tip("Добавить " + v[0].trim() + " в конец названия\n\n" + dev.itemeditgui.Templates.HELP);
			tx += tw;
		}
		btn(tx, dy, 96, "+ Строки номера", Ui.Style.FILLED, b -> {
			p.setLore = true;
			p.lore = new ArrayList<>(p.lore);
			p.lore.add("&7Экземпляр &f№{серия} &8· &7ID &f{id:код}");
			p.lore.add("{редкость}");
			p.lore.add("&8by {ник}, {дата}");
			s.rebuild();
		}).tip("Добавить в описание номер экземпляра, уникальный ID,\nметку редкого номера и подпись.\n\n" + dev.itemeditgui.Templates.HELP);
		btn(tx + 98, dy, 18, "?", Ui.Style.FILLED, b -> {
		}).tip(dev.itemeditgui.Templates.HELP);

		int ay = y + h - 58;
		btn(dx, ay, dw, "@check Применить к выбранному предмету", Ui.Style.ACCENT, b -> {
			int n = dev.itemeditgui.Target.applyPreset(p);
			s.toast(n == 0 ? "§7Предмет уже такой" : "§d«" + p.title + "»: " + n + " команд");
		});
		int bw = (dw - 4) / 3;
		btn(dx, ay + 20, bw, "В редактор", Ui.Style.FILLED, b -> {
			Config c = Config.get();
			if (p.setName) c.draftName = p.name;
			if (p.setLore) {
				c.draftLore.clear();
				c.draftLore.addAll(p.lore);
			}
			if (p.setModel) c.draftModel = p.model;
			s.toast("§aПресет загружен в редактор");
		}).tip("Разложить пресет по вкладкам «Название» и «Описание»");
		btn(dx + bw + 2, ay + 20, bw, "Для массовой", Ui.Style.FILLED, b -> {
			Config.get().batch.presetId = p.id;
			Config.save();
			s.switchTo(EditorScreen.Tab.BATCH);
		}).tip("Сделать задачей массовой обработки");
		btn(dx + 2 * bw + 4, ay + 20, bw, Config.get().quickPreset == selected ? "@star Быстрый" : "@star_empty Быстрый", Ui.Style.FILLED, b -> {
			Config.get().quickPreset = Config.get().quickPreset == selected ? -1 : selected;
			s.rebuild();
		}).sel(Config.get().quickPreset == selected).tip("Быстрый пресет — применяется клавишей (назначьте в Управлении)");
		btn(dx, ay + 38, bw, "@up", Ui.Style.FILLED, b -> move(-1));
		btn(dx + bw + 2, ay + 38, bw, "@down", Ui.Style.FILLED, b -> move(1));
		btn(dx + 2 * bw + 4, ay + 38, bw, "Удалить", Ui.Style.DANGER, b -> {
			presets().remove(selected);
			int q = Config.get().quickPreset;
			if (q == selected) Config.get().quickPreset = -1;
			else if (q > selected) Config.get().quickPreset = q - 1;
			selected = Math.min(selected, presets().size() - 1);
			Config.save();
			s.rebuild();
		});
	}

	private void move(int d) {
		int to = selected + d;
		if (sel() == null || to < 0 || to >= presets().size()) return;
		Preset p = presets().remove(selected);
		presets().add(to, p);
		Config c = Config.get();
		if (c.quickPreset == selected) c.quickPreset = to;
		else if (c.quickPreset == to) c.quickPreset = selected;
		selected = to;
		s.rebuild();
	}

	public static ItemStack icon(Preset p) {
		Identifier id = Identifier.tryParse(p.icon == null ? "" : p.icon);
		Item it = id == null ? null : BuiltInRegistries.ITEM.getValue(id);
		ItemStack st = new ItemStack(it == null || it == Items.AIR ? Items.NAME_TAG : it);
		if (p.setModel && !p.model.isBlank()) {
			st.set(net.minecraft.core.component.DataComponents.CUSTOM_MODEL_DATA,
				new net.minecraft.world.item.component.CustomModelData(List.of(), List.of(), List.of(p.model.trim()), List.of()));
		}
		return st;
	}

	@Override
	public void render(GuiGraphicsExtractor g, int mx, int my, float a) {
		var font = s.getFont();
		Ui.title(g, "Пресеты", lx, y + 5);
		g.text(font, Fmt.parse("§8двойной клик — применить к руке · /iegui preset <имя>"), lx + 50, y + 5, 0xFFFFFFFF, false);
		Ui.card(g, lx, ly, lw, lh);
		double max = Math.max(0, presets().size() * ROW - (lh - 4));
		scroll = Math.max(0, Math.min(scroll, max));
		g.enableScissor(lx + 1, ly + 1, lx + lw - 1, ly + lh - 1);
		int ry = ly + 2 - (int) scroll;
		for (int i = 0; i < presets().size(); i++, ry += ROW) {
			if (ry + ROW < ly || ry > ly + lh) continue;
			Preset p = presets().get(i);
			boolean hot = Ui.in(mx, my, lx, ry, lw, ROW) && Ui.in(mx, my, lx, ly, lw, lh);
			if (i == selected) Ui.rect(g, lx + 2, ry, lw - 4, ROW - 1, Ui.ACCENT_SOFT);
			else if (hot) Ui.rect(g, lx + 2, ry, lw - 4, ROW - 1, 0x14FFFFFF);
			g.item(icon(p), lx + 5, ry + 3);
			g.text(font, Ui.ellipsize(font, p.title, lw - 40), lx + 25, ry + 3, Ui.TEXT, false);
			String sub = (p.setName ? (p.clearName ? "§7ванильное имя" : p.name) : "§8имя не меняется");
			g.enableScissor(lx + 25, ry + 12, lx + lw - 12, ry + ROW - 1);
			g.text(font, Fmt.parse(sub, 0xFFFFFF), lx + 25, ry + 13, 0xFFFFFFFF, false);
			g.disableScissor();
			if (Config.get().quickPreset == i) Ui.icon(g, "star", lx + lw - 13, ry + 3, Ui.WARN);
		}
		g.disableScissor();
		if (presets().isEmpty()) {
			g.centeredText(font, "Пресетов пока нет", lx + lw / 2, ly + lh / 2 - 10, Ui.FAINT);
			g.centeredText(font, "Создайте кнопками сверху", lx + lw / 2, ly + lh / 2 + 2, Ui.FAINT);
		}

		Preset p = sel();
		int dx = lx + lw + 10, dw = x + w - 6 - dx;
		if (p == null) {
			g.centeredText(font, "Выберите пресет слева", dx + dw / 2, y + h / 2, Ui.FAINT);
			return;
		}
		// preview of the result
		int py = y + 152;
		Ui.label(g, "Так будет выглядеть:", dx, py - 12);
		List<Component> lines = new ArrayList<>();
		ItemStack held = dev.itemeditgui.Target.stack();
		dev.itemeditgui.Templates.Prepared prep = dev.itemeditgui.Templates.preview(p, held);
		Preset raw = p;
		p = prep.resolved();
		if (p.setName && !p.clearName) lines.add(Fmt.parse(p.name, 0xFFFFFF));
		else if (p.setName) lines.add(held.isEmpty() ? Component.literal("Предмет") : held.getItemName());
		else lines.add(held.isEmpty() ? Component.literal("Предмет") : held.getHoverName());
		List<String> lore = p.setLore ? p.lore : Ie.loreOf(held);
		for (String l : lore) lines.add(Fmt.parse(l, 0xAA00AA));
		int maxLines = Math.max(2, (y + h - 64 - py) / 10);
		Ui.drawTooltipPreview(g, lines, dx, py, dw, maxLines);
		if (p.setModel) g.text(font, Fmt.parse("§8модель: §7" + (p.model.isBlank() ? "снять" : p.model)), dx, y + h - 70, 0xFFFFFFFF, false);
		int n = prep.commands().size();
		g.text(font, Fmt.parse("§8для предмета в руке: §7" + n + " команд"), dx + dw / 2, y + h - 70, 0xFFFFFFFF, false);
		if (dev.itemeditgui.Templates.has(raw)) {
			int made = dev.itemeditgui.Ledger.seriesCount(dev.itemeditgui.Templates.seriesKey(raw));
			g.text(font, Fmt.parse("§8сделано в серии: §d" + made + " §8· всего переименований: §d" + dev.itemeditgui.Ledger.total()
				+ " §8· ID в превью — пример"), dx, y + h - 80, 0xFFFFFFFF, false);
		}
	}

	@Override
	public boolean click(double mx, double my, int button) {
		if (!Ui.in(mx, my, lx, ly, lw, lh)) return false;
		int i = (int) ((my - ly - 2 + scroll) / ROW);
		if (i < 0 || i >= presets().size()) return true;
		long now = System.currentTimeMillis();
		if (i == selected && now - lastClick < 350) {
			int n = dev.itemeditgui.Target.applyPreset(presets().get(i));
			s.toast(n == 0 ? "§7Предмет уже такой" : "§d«" + presets().get(i).title + "»: " + n + " команд");
		}
		lastClick = now;
		if (selected != i) {
			selected = i;
			s.rebuild();
		}
		return true;
	}

	@Override
	public boolean scroll(double mx, double my, double dy) {
		if (Ui.in(mx, my, lx, ly, lw, lh)) {
			scroll -= dy * ROW;
			return true;
		}
		return false;
	}

	@Override
	public void leave() {
		Config.save();
	}
}
