package dev.itemeditgui.gui.pages;

import dev.itemeditgui.Config;
import dev.itemeditgui.Ie;
import dev.itemeditgui.gui.EditorScreen;
import dev.itemeditgui.gui.Ui;
import dev.itemeditgui.models.ModelPreview;
import dev.itemeditgui.models.Models;
import dev.itemeditgui.models.PackScan;
import dev.itemeditgui.text.Fmt;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomModelData;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Models of the installed resource pack. The list comes from the pack itself (only models that
 * really exist, on the items they really fit); the wiki adds categories and seasons. The big view
 * on the right is the real model with the pack's textures: drag to turn it, scroll to zoom.
 */
public class ModelsPage extends EditorScreen.Page {
	private static String search = "";
	private static String category = "";
	private static String season = "";
	private static boolean onlyHeld = false;
	private static boolean onlyFav = false;
	private static String selected = "";
	private static double scroll;
	private static long lastClick;
	private static String lastClicked = "";
	private static float rotX = 25, rotY = -35, zoom = 1;
	private static boolean spin = true;

	private record View(String name, PackScan.Entry entry, Models.Model wiki) {
		String haystack() {
			StringBuilder b = new StringBuilder(name);
			if (wiki != null) b.append(' ').append(wiki.search());
			for (Item i : entry.items) b.append(' ').append(new ItemStack(i).getHoverName().getString());
			return b.toString().toLowerCase(Locale.ROOT);
		}
	}

	private static int scaleK() {
		return Math.max(1, Math.min(8, Config.get().modelGridScale));
	}

	/** Grid cell size; items are drawn at 16 × scale. */
	private static int cell() {
		return 16 * scaleK() + 6;
	}
	private final ItemStackRenderState renderState = new ItemStackRenderState();
	private String renderedFor = "";
	private List<View> all = List.of();
	private List<View> shown = List.of();
	private int gx, gy, gw, gh;
	private int vx, vy, vw, vh;
	private boolean dragging;
	private double lastX, lastY;
	private long lastFrame;

	public ModelsPage(EditorScreen s) {
		super(s);
	}

	private void load() {
		List<View> l = new ArrayList<>();
		for (PackScan.Entry e : PackScan.get().values()) l.add(new View(e.name, e, Models.byName(e.name)));
		l.sort((a, b) -> a.name.compareToIgnoreCase(b.name));
		all = l;
	}

	@Override
	public void init() {
		load();
		int lx = x + 6;
		int pw = Math.max(150, Math.min(220, w * 2 / 5));
		int listW = w - pw - 18;
		box(lx, y + 18, Math.min(150, listW - 140), "Поиск", search, 64, v -> {
			search = v;
			scroll = 0;
			filter();
		});
		int bx = lx + Math.min(150, listW - 140) + 2;
		btn(bx, y + 18, 56, "В руке", Ui.Style.FILLED, b -> {
			onlyHeld = !onlyHeld;
			b.sel(onlyHeld);
			filter();
		}).sel(onlyHeld).tip("Только модели для предмета в руке");
		btn(bx + 58, y + 18, 40, "@star", Ui.Style.FILLED, b -> {
			onlyFav = !onlyFav;
			b.sel(onlyFav);
			filter();
		}).sel(onlyFav).tip("Только избранные (ПКМ по модели)");
		btn(bx + 100, y + 18, 40, "@refresh", Ui.Style.FILLED, b -> {
			PackScan.invalidate();
			Models.refresh();
			s.rebuild();
		}).tip("Пересканировать ресурс-пак и обновить описания с pplpack.wiki");

		// chips from the wiki data of models that are in the pack
		Set<String> cats = new LinkedHashSet<>(), seas = new LinkedHashSet<>();
		for (View v : all) {
			if (v.wiki == null) continue;
			cats.addAll(v.wiki.categories());
			if (!v.wiki.season().isEmpty()) seas.add(v.wiki.season());
		}
		int maxX = lx + listW;
		int cy = y + 38;
		cy = chips(lx, cy, maxX, "Все", cats, category, c -> category = c);
		cy = chips(lx, cy, maxX, "Все сезоны", seas, season, c -> season = c);
		gx = lx;
		gy = cy + 2;
		gw = listW;
		gh = y + h - 6 - gy;

		vx = x + w - pw - 6;
		vy = y + 18;
		vw = pw;
		vh = Math.max(90, Math.min(pw, h / 2 - 10));
		int by = vy + vh + 2;
		btn(vx, by, 40, spin ? "@pause" : "@play", Ui.Style.FILLED, b -> {
			spin = !spin;
			b.label(spin ? "@pause" : "@play");
		}).tip("Автовращение");
		btn(vx + 42, by, 40, "@reset", Ui.Style.FILLED, b -> {
			rotX = 25;
			rotY = -35;
			zoom = 1;
		}).tip("Сбросить вид");
		btn(vx + 84, by, 20, "@minus", Ui.Style.FILLED, b -> zoom = Math.max(0.3f, zoom / 1.2f));
		btn(vx + 106, by, 20, "@plus", Ui.Style.FILLED, b -> zoom = Math.min(4f, zoom * 1.2f));

		int ay = y + h - 40;
		int hw = (vw - 2) / 2;
		btn(vx, ay, vw, "@check Надеть модель", Ui.Style.ACCENT, b -> apply()).tip("/" + Config.get().modelCommand.replace("{model}", "<модель>"));
		btn(vx, ay + 18, hw, "Снять", Ui.Style.DANGER, b -> {
			Ie.send(Ie.modelClear());
			s.toast("§d§7/" + Ie.modelClear());
		}).tip("/" + Config.get().modelClearCommand);
		btn(vx + hw + 2, ay + 18, hw, "@star Избранное", Ui.Style.FILLED, b -> {
			if (selected.isEmpty()) return;
			if (Minecraft.getInstance().hasShiftDown()) {
				Config.get().draftModel = selected;
				PresetsPage.newFromEditor(false, false, true);
				s.switchTo(EditorScreen.Tab.PRESETS);
			} else {
				toggleFav(selected);
			}
		}).tip("Клик — в избранное\nShift+клик — новый пресет с этой моделью");
		btn(vx, ay - 18, hw, "В пресет массовой", Ui.Style.FILLED, b -> {
			if (selected.isEmpty()) return;
			Config.Preset t = Config.get().batch.task();
			if (t == null) {
				s.toast("§cСначала выберите пресет во вкладке «Массово»");
				return;
			}
			t.setModel = true;
			t.model = selected;
			Config.save();
			s.toast("§aМодель добавлена в пресет «" + t.title + "»");
		});
		btn(vx + hw + 2, ay - 18, hw, "Копировать имя", Ui.Style.FILLED, b -> {
			if (!selected.isEmpty()) Minecraft.getInstance().keyboardHandler.setClipboard(selected);
		});
		filter();
		if (selected.isEmpty() && !shown.isEmpty()) selected = shown.getFirst().name;
	}

	private int chips(int x0, int cy, int maxX, String allLabel, Set<String> values, String current, java.util.function.Consumer<String> set) {
		if (values.isEmpty()) return cy;
		List<String> list = new ArrayList<>();
		list.add("");
		list.addAll(values);
		int cx = x0;
		for (String c : list) {
			String label = c.isEmpty() ? allLabel : c;
			int bw = s.getFont().width(label) + 10;
			if (cx + bw > maxX) break;
			btn(cx, cy, bw, label, Ui.Style.GHOST, b -> {
				set.accept(c);
				scroll = 0;
				s.rebuild();
			}).sel(current.equals(c));
			cx += bw + 2;
		}
		return cy + 17;
	}

	private void filter() {
		String q = search.toLowerCase(Locale.ROOT).trim();
		ItemStack held = dev.itemeditgui.Target.stack();
		List<View> out = new ArrayList<>();
		for (View v : all) {
			if (!category.isEmpty() && (v.wiki == null || !v.wiki.categories().contains(category))) continue;
			if (!season.isEmpty() && (v.wiki == null || !v.wiki.season().equals(season))) continue;
			if (onlyFav && !Config.get().favoriteModels.contains(v.name)) continue;
			if (onlyHeld && (held.isEmpty() || !v.entry.items.contains(held.getItem()))) continue;
			if (!q.isEmpty() && !v.haystack().contains(q)) continue;
			out.add(v);
		}
		out.sort((a, b) -> Boolean.compare(Config.get().favoriteModels.contains(b.name), Config.get().favoriteModels.contains(a.name)));
		shown = out;
	}

	private static ItemStack stack(PackScan.Entry e, ItemStack held) {
		ItemStack base = !held.isEmpty() && e.items.contains(held.getItem()) ? held.copyWithCount(1) : new ItemStack(e.items.iterator().next());
		base.set(DataComponents.CUSTOM_MODEL_DATA, new CustomModelData(List.of(), List.of(), List.of(e.name), List.of()));
		return base;
	}

	private void apply() {
		if (selected.isEmpty()) {
			s.toast("§cВыберите модель");
			return;
		}
		PackScan.Entry e = PackScan.entry(selected);
		ItemStack held = dev.itemeditgui.Target.stack();
		if (e != null && !held.isEmpty() && !e.items.contains(held.getItem())) {
			s.toast("§eЭта модель для: " + itemNames(e) + " — всё равно отправляю");
		}
		Ie.send(Ie.model(selected));
		Config.get().draftModel = selected;
		s.toast("§d§7/" + Ie.model(selected));
	}

	private static String itemNames(PackScan.Entry e) {
		List<String> n = new ArrayList<>();
		for (Item i : e.items) n.add(new ItemStack(i).getHoverName().getString());
		return String.join(", ", n);
	}

	private void toggleFav(String name) {
		if (name.isEmpty()) return;
		List<String> f = Config.get().favoriteModels;
		if (!f.remove(name)) f.add(name);
		Config.save();
	}

	private int cols() {
		return Math.max(1, (gw - 4) / cell());
	}

	@Override
	public void render(GuiGraphicsExtractor g, int mx, int my, float a) {
		var font = s.getFont();
		int lx = x + 6;
		long now = System.currentTimeMillis();
		float dt = lastFrame == 0 ? 0 : Math.min(0.1f, (now - lastFrame) / 1000f);
		lastFrame = now;
		if (spin && !dragging) rotY += dt * 40;

		Ui.title(g, "Модели ресурс-пака", lx, y + 5);
		String count = "§8" + shown.size() + " из " + all.size() + " в паке · Ctrl+колесо — размер иконок";
		g.text(font, Fmt.parse(count), lx + 112, y + 5, 0xFFFFFFFF, false);

		// grid
		Ui.card(g, gx, gy, gw, gh);
		int cols = cols();
		int rows = (shown.size() + cols - 1) / cols;
		double max = Math.max(0, rows * cell() - (gh - 4));
		scroll = Math.max(0, Math.min(scroll, max));
		ItemStack held = dev.itemeditgui.Target.stack();
		View hover = null;
		g.enableScissor(gx + 1, gy + 1, gx + gw - 1, gy + gh - 1);
		for (int i = 0; i < shown.size(); i++) {
			int cx = gx + 2 + (i % cols) * cell(), cy = gy + 2 + (i / cols) * cell() - (int) scroll;
			if (cy + cell() < gy || cy > gy + gh) continue;
			View v = shown.get(i);
			boolean sel = v.name.equals(selected);
			boolean hot = Ui.in(mx, my, cx, cy, cell() - 1, cell() - 1) && Ui.in(mx, my, gx, gy, gw, gh);
			if (sel) Ui.rect(g, cx, cy, cell() - 1, cell() - 1, Ui.ACCENT_SOFT);
			else if (hot) Ui.rect(g, cx, cy, cell() - 1, cell() - 1, 0x22FFFFFF);
			if (hot) hover = v;
			int k = scaleK();
			g.pose().pushMatrix();
			g.pose().translate(cx + 3, cy + 3);
			g.pose().scale(k, k);
			g.item(stack(v.entry, held), 0, 0);
			g.pose().popMatrix();
			if (Config.get().favoriteModels.contains(v.name)) Ui.icon(g, "star", cx + cell() - 10, cy + 1, Ui.WARN);
		}
		g.disableScissor();
		if (shown.isEmpty()) g.centeredText(font, "Ничего не найдено", gx + gw / 2, gy + gh / 2 - 4, Ui.FAINT);

		// 3D view
		Ui.rect(g, vx, vy, vw, vh, 0xFF0B0910);
		Ui.border(g, vx, vy, vw, vh, Ui.BORDER);
		PackScan.Entry sel = PackScan.entry(selected);
		if (sel != null) {
			String key = selected + "|" + (held.isEmpty() ? "" : held.getItem().toString());
			if (!key.equals(renderedFor)) {
				ModelPreview.resolve(stack(sel, held), renderState);
				renderedFor = key;
			}
			g.enableScissor(vx + 1, vy + 1, vx + vw - 1, vy + vh - 1);
			ModelPreview.draw(g, renderState, rotX, rotY, zoom, vx + 1, vy + 1, vx + vw - 1, vy + vh - 1);
			g.disableScissor();
			g.text(font, Fmt.parse("§8тяни — крутить, колесо — зум"), vx + 4, vy + vh - 11, 0xFFFFFFFF, false);
		} else {
			g.centeredText(font, "Выберите модель", vx + vw / 2, vy + vh / 2 - 4, Ui.FAINT);
		}

		// info
		if (sel != null) {
			int iy = vy + vh + 22;
			int bottom = y + h - 62;
			Models.Model wiki = Models.byName(selected);
			List<String> info = new ArrayList<>();
			info.add("§f§l" + selected + (Config.get().favoriteModels.contains(selected) ? " §e(избранное)" : ""));
			if (wiki != null) {
				info.add("§7" + String.join(", ", wiki.categories()) + (wiki.season().isEmpty() ? "" : " §8· §7" + wiki.season()));
			}
			info.add("§8Предметы: §7" + itemNames(sel));
			PackScan.Info pi = sel.info();
			for (var f : sel.modelFiles) info.add("§8Модель: §7" + f);
			if (pi.elements() > 0) info.add("§8Элементов (кубов): §7" + pi.elements());
			if (!pi.parents().isEmpty()) info.add("§8Родитель: §7" + String.join(", ", pi.parents()));
			if (!pi.textures().isEmpty()) {
				info.add("§8Текстуры (" + pi.textures().size() + "):");
				for (String t : pi.textures()) info.add("§7 " + t);
			}
			info.add("§8Пак: §7" + String.join(", ", sel.packs));
			String cur = Ie.modelOf(held);
			info.add("§8На предмете в руке: §7" + (cur.isEmpty() ? "—" : cur));
			for (String l : info) {
				if (iy + 9 > bottom) break;
				g.text(font, Fmt.parse(Ui.ellipsize(font, l, vw + 40)), vx, iy, 0xFFFFFFFF, false);
				iy += 10;
			}
		}

		if (hover != null) {
			List<Component> tip = new ArrayList<>();
			tip.add(Component.literal(hover.name).withStyle(ChatFormatting.LIGHT_PURPLE));
			if (hover.wiki != null) {
				tip.add(Component.literal(String.join(", ", hover.wiki.categories()) + (hover.wiki.season().isEmpty() ? "" : " · " + hover.wiki.season())).withStyle(ChatFormatting.GRAY));
			}
			tip.add(Component.literal("Для: " + itemNames(hover.entry)).withStyle(ChatFormatting.DARK_GRAY));
			tip.add(Component.literal("Двойной клик — надеть, ПКМ — в избранное").withStyle(ChatFormatting.DARK_GRAY));
			g.setComponentTooltipForNextFrame(font, tip, mx, my);
		}
	}

	@Override
	public boolean click(double mx, double my, int button) {
		if (Ui.in(mx, my, vx, vy, vw, vh)) {
			dragging = true;
			lastX = mx;
			lastY = my;
			return true;
		}
		if (!Ui.in(mx, my, gx, gy, gw, gh)) return false;
		int cols = cols();
		int col = (int) ((mx - gx - 2) / cell()), row = (int) ((my - gy - 2 + scroll) / cell());
		if (col < 0 || col >= cols) return true;
		int i = row * cols + col;
		if (i < 0 || i >= shown.size()) return true;
		String name = shown.get(i).name;
		if (button == 1) {
			toggleFav(name);
			return true;
		}
		long now = System.currentTimeMillis();
		selected = name;
		if (name.equals(lastClicked) && now - lastClick < 350) apply();
		lastClicked = name;
		lastClick = now;
		return true;
	}

	@Override
	public boolean drag(double mx, double my, int button) {
		if (!dragging) return false;
		rotY += (float) (mx - lastX) * 1.6f;
		rotX = Math.max(-90, Math.min(90, rotX + (float) (my - lastY) * 1.6f));
		lastX = mx;
		lastY = my;
		return true;
	}

	@Override
	public void release() {
		dragging = false;
	}

	@Override
	public boolean scroll(double mx, double my, double dy) {
		if (Ui.in(mx, my, vx, vy, vw, vh)) {
			zoom = (float) Math.max(0.3, Math.min(4, zoom * (dy > 0 ? 1.15 : 1 / 1.15)));
			return true;
		}
		if (Ui.in(mx, my, gx, gy, gw, gh)) {
			if ((com.mojang.blaze3d.platform.InputConstants.isKeyDown(com.mojang.blaze3d.platform.InputConstants.KEY_LCONTROL) || com.mojang.blaze3d.platform.InputConstants.isKeyDown(com.mojang.blaze3d.platform.InputConstants.KEY_RCONTROL))) {
				Config c = Config.get();
				c.modelGridScale = Math.max(1, Math.min(8, c.modelGridScale + (dy > 0 ? 1 : -1)));
				Config.save();
				return true;
			}
			scroll -= dy * cell() * 2;
			return true;
		}
		return false;
	}
}
