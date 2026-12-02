package dev.itemeditgui.gui.pages;

import dev.itemeditgui.Batch;
import dev.itemeditgui.CommandQueue;
import dev.itemeditgui.Config;
import dev.itemeditgui.Ie;
import dev.itemeditgui.gui.EditorScreen;
import dev.itemeditgui.gui.Ui;
import dev.itemeditgui.text.Fmt;
import net.minecraft.client.Minecraft;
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
 * Mass rename: pick a preset (it already holds the name, lore and model), choose which items to
 * touch, run it on the inventory or on chests/barrels.
 */
public class BatchPage extends EditorScreen.Page {
	private static final int ROW = 22;
	private static double scroll;
	private int lx, ly, lw, lh;

	public BatchPage(EditorScreen s) {
		super(s);
	}

	private static Config.Batch b() {
		return Config.get().batch;
	}

	private static List<Config.Preset> presets() {
		return Config.get().presets;
	}

	@Override
	public void init() {
		lx = x + 6;
		ly = y + 30;
		lw = Math.min(230, w / 2 - 10);
		lh = h - 30 - 30;
		btn(lx, y + h - 22, lw, "@star Создать пресет…", Ui.Style.FILLED, b -> s.switchTo(EditorScreen.Tab.PRESETS))
			.tip("Пресеты создаются и меняются во вкладке «Пресеты»");

		int cx = lx + lw + 12, cw = x + w - 6 - cx;
		int yy = y + 30;
		box(cx, yy, cw - 120, "id предметов через запятую, пусто = любые", b().itemFilter, 512, v -> b().itemFilter = v);
		btn(cx + cw - 118, yy, 40, "Тотемы", Ui.Style.FILLED, b -> {
			b().itemFilter = "minecraft:totem_of_undying";
			s.rebuild();
		});
		btn(cx + cw - 76, yy, 40, "Как цель", Ui.Style.FILLED, b -> {
			ItemStack h = dev.itemeditgui.Target.stack();
			if (!h.isEmpty()) b().itemFilter = BuiltInRegistries.ITEM.getKey(h.getItem()).toString();
			s.rebuild();
		}).tip("Такие же предметы, как выбранный в редакторе");
		btn(cx + cw - 34, yy, 34, "Все", Ui.Style.FILLED, b -> {
			b().itemFilter = "";
			s.rebuild();
		});
		yy += 24;
		int hw = (cw - 4) / 2;
		toggle(cx, yy, hw, "Пропускать готовые", b().skipDone, v -> b().skipDone = v, "Не трогать предметы, которые уже как в пресете");
		toggle(cx + hw + 4, yy, hw, "Только без имени", b().onlyUnnamed, v -> b().onlyUnnamed = v, "Пропускать предметы, у которых уже есть любое имя");
		yy += 18;
		toggle(cx, yy, hw, "Авто при открытии", b().auto, v -> b().auto = v,
			"Каждый открытый сундук, бочка или шалкер обрабатывается сам.\nОткрыли, дождались, следующий.");
		toggle(cx + hw + 4, yy, hw, "Закрывать после", b().autoClose, v -> b().autoClose = v, "Закрыть контейнер, когда всё готово");
		yy += 18;
		toggle(cx, yy, hw, "+ свой инвентарь", b().includeInventory, v -> b().includeInventory = v,
			"При обработке контейнера захватывать и предметы в инвентаре");
		yy += 26;
		btn(cx, yy, hw, "@play Обработать инвентарь", Ui.Style.ACCENT, b -> {
			Config.save();
			s.toast(Batch.start());
		}).tip("Прямо сейчас: подходящие предметы в вашем инвентаре.\nДля сундука откройте его и нажмите «Обработать» вверху экрана.");
		btn(cx + hw + 4, yy, hw, "@stop Стоп", Ui.Style.DANGER, b -> {
			s.toast(Batch.stopAll());
		});
	}

	private void toggle(int x, int y, int w, String label, boolean v, java.util.function.Consumer<Boolean> set, String tip) {
		btn(x, y, w, (v ? "@box_checked " : "@box ") + label, Ui.Style.FILLED, b -> {
			set.accept(!v);
			Config.save();
			s.rebuild();
		}).sel(v).tip(tip);
	}

	private static ItemStack icon(Config.Preset p) {
		return PresetsPage.icon(p);
	}

	private static String parts(Config.Preset p) {
		List<String> l = new ArrayList<>();
		if (p.setName) l.add(p.clearName ? "сброс имени" : "имя");
		if (p.setLore) l.add("описание " + p.lore.size());
		if (p.setModel) l.add(p.model.isBlank() ? "снять модель" : "модель");
		return l.isEmpty() ? "§cпустой" : String.join(" · ", l);
	}

	@Override
	public void render(GuiGraphicsExtractor g, int mx, int my, float a) {
		var font = s.getFont();
		Ui.title(g, "Массовое переименование", lx, y + 5);
		g.text(font, Fmt.parse("§8Выберите пресет: имя, описание и модель берутся из него"), lx, y + 17, 0xFFFFFFFF, false);

		// preset list
		Ui.card(g, lx, ly, lw, lh);
		Config.Preset chosen = b().task();
		double max = Math.max(0, presets().size() * ROW - (lh - 4));
		scroll = Math.max(0, Math.min(scroll, max));
		g.enableScissor(lx + 1, ly + 1, lx + lw - 1, ly + lh - 1);
		int ry = ly + 2 - (int) scroll;
		for (Config.Preset p : presets()) {
			if (ry + ROW >= ly && ry <= ly + lh) {
				boolean sel = p == chosen;
				boolean hot = Ui.in(mx, my, lx, ry, lw, ROW) && Ui.in(mx, my, lx, ly, lw, lh);
				if (sel) Ui.rect(g, lx + 2, ry, lw - 4, ROW - 1, Ui.ACCENT_SOFT);
				else if (hot) Ui.rect(g, lx + 2, ry, lw - 4, ROW - 1, 0x14FFFFFF);
				g.item(icon(p), lx + 5, ry + 3);
				g.text(font, Ui.ellipsize(font, p.title, lw - 44), lx + 25, ry + 3, Ui.TEXT, false);
				g.text(font, Fmt.parse("§8" + parts(p)), lx + 25, ry + 12, 0xFFFFFFFF, false);
				Ui.icon(g, sel ? "box_checked" : "box", lx + lw - 14, ry + 6, sel ? Ui.ACCENT : Ui.FAINT);
			}
			ry += ROW;
		}
		g.disableScissor();
		if (presets().isEmpty()) {
			g.centeredText(font, "Пресетов пока нет", lx + lw / 2, ly + lh / 2 - 10, Ui.FAINT);
			g.centeredText(font, "Создайте во вкладке «Пресеты»", lx + lw / 2, ly + lh / 2 + 2, Ui.FAINT);
		}

		int cx = lx + lw + 12, cw = x + w - 6 - cx;

		// result preview and stats
		int py = y + 152;
		Minecraft mc = Minecraft.getInstance();
		if (chosen == null) {
			g.text(font, Fmt.parse("§eСлева выберите пресет"), cx, py, 0xFFFFFFFF, false);
		} else {
			Ui.label(g, "Предметы станут такими:", cx, py);
			Config.Preset raw = chosen;
			chosen = dev.itemeditgui.Templates.preview(chosen, ItemStack.EMPTY).resolved();
			List<Component> lines = new ArrayList<>();
			lines.add(chosen.setName && !chosen.clearName && !Fmt.strip(chosen.name).isEmpty() ? Fmt.parse(chosen.name, 0xFFFFFF)
				: Component.literal(chosen.setName ? "(ванильное имя)" : "(имя не меняется)").withStyle(net.minecraft.ChatFormatting.GRAY));
			if (chosen.setLore) for (String l : chosen.lore) lines.add(Fmt.parse(l, 0xAA00AA));
			int bh = Ui.drawTooltipPreview(g, lines, cx, py + 12, cw, 6);
			int sy = py + 18 + bh;
			int per = Math.max(1, Ie.plan(chosen, ItemStack.EMPTY).size());
			if (dev.itemeditgui.Templates.has(raw)) {
				g.text(font, Fmt.parse("§8номера идут дальше: в серии уже §d" + dev.itemeditgui.Ledger.seriesCount(dev.itemeditgui.Templates.seriesKey(raw))
					+ "§8, каждый предмет получит свой №/ID"), cx, sy, 0xFFFFFFFF, false);
				sy += 11;
			}
			int inInv = mc.player == null ? 0 : Batch.targets(mc.player.inventoryMenu, b(), false, true).size();
			g.text(font, Fmt.parse("§7В инвентаре подходит: §f" + inInv + " §8· команд на предмет: §7~" + per
				+ " §8· ≈" + CommandQueue.time(CommandQueue.etaSeconds(per * Math.max(1, inInv)) + (int) (inInv * 0.4))), cx, sy, 0xFFFFFFFF, false);
			if (Batch.running()) g.text(font, Fmt.parse("§d" + Batch.progress() + " §7· " + Batch.leftText()), cx, sy + 11, 0xFFFFFFFF, false);
		}

		String[] how = {
			"§fБочки с тотемами: пресет с ником, фильтр «Тотемы», включите «Авто при открытии» и «Закрывать после», затем открывайте бочки по очереди.",
			"§8Сервер кикает за ~10 команд подряд, поэтому дальше идёт ~1 команда в секунду (настраивается)."
		};
		List<net.minecraft.util.FormattedCharSequence> wrapped = new ArrayList<>();
		for (String l : how) wrapped.addAll(font.split(Fmt.parse(l), cw));
		int hy = y + h - wrapped.size() * 10 - 4;
		for (var l : wrapped) {
			g.text(font, l, cx, hy, 0xFFFFFFFF, false);
			hy += 10;
		}
	}

	@Override
	public boolean click(double mx, double my, int button) {
		if (!Ui.in(mx, my, lx, ly, lw, lh)) return false;
		int i = (int) ((my - ly - 2 + scroll) / ROW);
		if (i >= 0 && i < presets().size()) {
			Config.Preset p = presets().get(i);
			b().presetId = b().presetId.equals(p.id) ? "" : p.id;
			Config.save();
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
