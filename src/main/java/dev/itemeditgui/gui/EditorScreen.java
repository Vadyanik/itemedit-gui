package dev.itemeditgui.gui;

import dev.itemeditgui.Batch;
import dev.itemeditgui.CommandQueue;
import dev.itemeditgui.Config;
import dev.itemeditgui.Ie;
import dev.itemeditgui.gui.pages.ArtPage;
import dev.itemeditgui.gui.pages.BatchPage;
import dev.itemeditgui.gui.pages.LorePage;
import dev.itemeditgui.gui.pages.ModelsPage;
import dev.itemeditgui.gui.pages.NamePage;
import dev.itemeditgui.gui.pages.PresetsPage;
import dev.itemeditgui.gui.pages.SettingsPage;
import dev.itemeditgui.text.Fmt;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import org.jspecify.annotations.Nullable;

import java.util.function.IntConsumer;

/** The editor: tabs on the left, the page on the right, a color picker on top when needed. */
public class EditorScreen extends Screen {
	public enum Tab {
		NAME("Название", "name"), LORE("Описание", "lore"), ART("Пиксель-арт", "art"), IMAGE("Картинка", "image"), MODELS("Модели", "models"),
		PRESETS("Пресеты", "star"), BATCH("Массово", "batch"), SETTINGS("Настройки", "settings");

		public final String title, icon;

		Tab(String t, String i) {
			title = t;
			icon = i;
		}
	}

	private static Tab lastTab = Tab.NAME;
	private final @Nullable Screen parent;
	private Tab tab;
	private final Page[] pages = new Page[Tab.values().length];

	// slot picker
	private boolean slots;

	// color picker
	private boolean picker;
	private float pH, pS, pV;
	private IntConsumer pickCb;
	private EditBox pickHex;
	private boolean dragSV, dragH;

	public EditorScreen(@Nullable Tab tab, @Nullable Screen parent) {
		super(Component.literal("ItemEdit GUI"));
		Tab t = tab != null ? tab : lastTab;
		if (t == Tab.MODELS && !dev.itemeditgui.models.PackScan.available()) t = Tab.NAME;
		this.tab = t;
		this.parent = parent;
		// every opening starts on the item in the hand; another slot is picked with "Выбрать предмет"
		dev.itemeditgui.Target.set(-1);
		syncFromTarget(false);
	}

	public Page page(Tab t) {
		int i = t.ordinal();
		if (pages[i] == null) {
			pages[i] = switch (t) {
				case NAME -> new NamePage(this);
				case LORE -> new LorePage(this);
				case ART -> new ArtPage(this);
				case IMAGE -> new dev.itemeditgui.gui.pages.ImagePage(this);
				case MODELS -> new ModelsPage(this);
				case PRESETS -> new PresetsPage(this);
				case BATCH -> new BatchPage(this);
				case SETTINGS -> new SettingsPage(this);
			};
		}
		return pages[i];
	}

	public Page page() {
		return page(tab);
	}

	public void switchTo(Tab t) {
		page().leave();
		tab = t;
		lastTab = t;
		rebuild();
	}

	public void rebuild() {
		rebuildWidgets();
	}

	public <T extends AbstractWidget> T add(T w) {
		return addRenderableWidget(w);
	}

	public int contentX() {
		return 112;
	}

	@Override
	protected void init() {
		if (picker) {
			initPicker();
			return;
		}
		if (slots) {
			initSlots();
			return;
		}
		add(new Ui.Btn(8, height - 102, 96, 16, "@slot Выбрать предмет", Ui.Style.FILLED, b -> {
			slots = true;
			rebuild();
		}).tip("Редактировать любой предмет из инвентаря, а не только в руке.\nМод сам возьмёт его в руку и положит обратно."));
		int y = 30;
		boolean pack = dev.itemeditgui.models.PackScan.available();
		if (tab == Tab.MODELS && !pack) tab = Tab.NAME;
		int count = Tab.values().length - (pack ? 0 : 1);
		// tabs squeeze together on small screens so they never run into the item card below
		int step = Math.max(14, Math.min(20, (height - 102 - 4 - y) / count));
		for (Tab t : Tab.values()) {
			if (t == Tab.MODELS && !pack) continue;
			add(new Ui.Btn(8, y, 96, Math.min(18, step - 1), "@" + t.icon + " " + t.title, Ui.Style.GHOST, b -> switchTo(t)).sel(t == tab));
			y += step;
		}
		Page p = page();
		p.x = contentX();
		p.y = 8;
		p.w = width - p.x - 8;
		p.h = height - 16;
		p.init();
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float a) {
		g.fill(0, 0, width, height, Ui.BG);
		// rail
		Ui.rect(g, 4, 4, 104, height - 8, Ui.PANEL);
		Ui.icon(g, "name", 12, 12, Ui.ACCENT);
		g.text(font, Fmt.parse("&fItemEdit &7GUI"), 25, 13, 0xFFFFFFFF, false);
		drawHeld(g, 8, height - 82);
		if (!picker && !slots) {
			Page p = page();
			Ui.rect(g, p.x - 2, 4, p.w + 6, height - 8, 0xFF130F1A);
			p.render(g, mx, my, a);
		}
		if (slots) {
			super.extractRenderState(g, mx, my, a);
			renderSlots(g, mx, my);
			return;
		}
		super.extractRenderState(g, mx, my, a);
		if (!picker) page().renderOver(g, mx, my, a);
		if (picker) {
			g.nextStratum();
			renderPicker(g, mx, my);
		}
	}

	private void drawHeld(GuiGraphicsExtractor g, int x, int y) {
		ItemStack h = dev.itemeditgui.Target.stack();
		Ui.rect(g, x, y, 96, 74, Ui.PANEL_2);
		g.text(font, "Цель: " + dev.itemeditgui.Target.describe(), x + 4, y + 4, Ui.FAINT, false);
		g.item(h, x + 4, y + 15);
		String name = h.isEmpty() ? "§8пусто" : null;
		if (name != null) g.text(font, Fmt.parse(name), x + 24, y + 19, 0xFFFFFFFF, false);
		else {
			Component n = h.getHoverName();
			g.enableScissor(x + 23, y + 14, x + 94, y + 32);
			g.text(font, n, x + 24, y + 19, 0xFFFFFFFF, false);
			g.disableScissor();
		}
		int ly = y + 36;
		if (CommandQueue.busy()) {
			g.text(font, Fmt.parse("§dОчередь: §f" + CommandQueue.pending()), x + 4, ly, 0xFFFFFFFF, false);
			g.text(font, Fmt.parse("§7осталось ~§f" + CommandQueue.time(CommandQueue.etaAll())), x + 4, ly + 10, 0xFFFFFFFF, false);
			if (Batch.running()) g.text(font, Fmt.parse("§7" + Ui.ellipsize(font, Fmt.strip(Batch.progress()) + ", ещё " + Batch.left(), 88)), x + 4, ly + 20, 0xFFFFFFFF, false);
		} else {
			g.text(font, Fmt.parse("§8Очередь пуста"), x + 4, ly, 0xFFFFFFFF, false);
			g.text(font, Fmt.parse("§8/" + Config.get().ieRoot + " готов"), x + 4, ly + 10, 0xFFFFFFFF, false);
		}
	}

	// ------------------------------------------------------------------ input

	@Override
	public boolean mouseClicked(MouseButtonEvent e, boolean dbl) {
		if (slots) {
			if (super.mouseClicked(e, dbl)) return true;
			int s = slotAt(e.x(), e.y());
			if (s >= 0 && !minecraft.player.getInventory().getItem(s).isEmpty()) {
				dev.itemeditgui.Target.set(s);
				syncFromTarget(false);
				slots = false;
				rebuild();
			}
			return true;
		}
		if (picker) {
			if (pickerClick(e.x(), e.y())) return true;
			return super.mouseClicked(e, dbl);
		}
		// the page's own areas (canvas, lists, 3D view) come first: no widget may swallow those clicks
		if (page().clickFirst(e.x(), e.y(), button(e))) return true;
		if (super.mouseClicked(e, dbl)) return true;
		return page().click(e.x(), e.y(), button(e));
	}

	/**
	 * Pages use 0 = left, 1 = right, 2 = middle. Minecraft 26.3 numbers the buttons 1 = left,
	 * 2 = middle, 3 = right (InputConstants.MOUSE_BUTTON_*), so translate here.
	 */
	static int button(MouseButtonEvent e) {
		return switch (e.button()) {
			case com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_LEFT -> 0;
			case com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_RIGHT -> 1;
			case com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_MIDDLE -> 2;
			default -> e.button() + 10;
		};
	}

	@Override
	public boolean mouseDragged(MouseButtonEvent e, double dx, double dy) {
		if (picker && (dragSV || dragH)) {
			pickerDrag(e.x(), e.y());
			return true;
		}
		if (!picker && page().drag(e.x(), e.y(), button(e))) return true;
		return super.mouseDragged(e, dx, dy);
	}

	@Override
	public boolean mouseReleased(MouseButtonEvent e) {
		dragSV = dragH = false;
		if (!picker) page().release();
		return super.mouseReleased(e);
	}

	@Override
	public boolean mouseScrolled(double mx, double my, double sx, double sy) {
		if (!picker && page().scroll(mx, my, sy)) return true;
		return super.mouseScrolled(mx, my, sx, sy);
	}

	@Override
	public boolean keyPressed(KeyEvent e) {
		if (slots && e.isEscape()) {
			slots = false;
			rebuild();
			return true;
		}
		if (picker) {
			if (e.isEscape()) {
				closePicker(false);
				return true;
			}
			if (e.isConfirmation()) {
				closePicker(true);
				return true;
			}
			return super.keyPressed(e);
		}
		if (page().key(e)) return true;
		return super.keyPressed(e);
	}

	/** A picture dragged onto the game window opens in the "Картинка" tab. */
	@Override
	public void onFilesDrop(java.util.List<java.nio.file.Path> files) {
		if (files.isEmpty() || picker || slots) return;
		if (tab != Tab.IMAGE) switchTo(Tab.IMAGE);
		dev.itemeditgui.gui.pages.ImagePage.loadFile(files.getFirst());
	}

	@Override
	public void tick() {
		if (!picker) page().tick();
	}

	@Override
	public void onClose() {
		for (Page p : pages) if (p != null) p.leave();
		Config.save();
		minecraft.gui.setScreen(parent);
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}

	// ------------------------------------------------------------------ loading the item into the fields

	/** What was last loaded into the fields; the same item again keeps the unsaved edits. */
	private static String loadedKey = "";

	/**
	 * Puts the target item's current name, lore and model into the editor, so editing starts from
	 * what the item already has. Skipped when it is the item loaded last time (edits in progress stay).
	 */
	public static void syncFromTarget(boolean force) {
		Config c = Config.get();
		if (!c.loadFromItem && !force) return;
		ItemStack st = dev.itemeditgui.Target.stack();
		if (st.isEmpty()) return;
		String name = Ie.nameOf(st);
		java.util.List<String> lore = Ie.loreOf(st);
		String model = Ie.modelOf(st);
		String key = dev.itemeditgui.Target.slot() + "|" + net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(st.getItem())
			+ "|" + name + "|" + String.join("\n", lore) + "|" + model;
		if (!force && key.equals(loadedKey)) return;
		loadedKey = key;
		c.draftName = name;
		c.draftLore.clear();
		c.draftLore.addAll(lore);
		c.draftModel = model;
	}

	// ------------------------------------------------------------------ slot picker

	private static final int SLOT = 20;

	private int slotsX() {
		return width / 2 - (9 * SLOT) / 2;
	}

	private int slotsY() {
		return height / 2 - 50;
	}

	/** Screen position of an inventory slot in the picker: main rows on top, hotbar below, offhand left of the hotbar. */
	private int[] slotPos(int s) {
		int x0 = slotsX(), y0 = slotsY();
		if (s == 40) return new int[]{x0 - SLOT - 8, y0 + 3 * SLOT + 6};
		if (s < 9) return new int[]{x0 + s * SLOT, y0 + 3 * SLOT + 6};
		int i = s - 9;
		return new int[]{x0 + (i % 9) * SLOT, y0 + (i / 9) * SLOT};
	}

	private int slotAt(double mx, double my) {
		for (int s = 0; s <= 40; s++) {
			if (s > 35 && s < 40) continue;
			int[] p = slotPos(s);
			if (Ui.in(mx, my, p[0], p[1], SLOT - 2, SLOT - 2)) return s;
		}
		return -1;
	}

	private void initSlots() {
		add(new Ui.Btn(slotsX(), slotsY() + 4 * SLOT + 14, 9 * SLOT / 2 - 1, 16, "@hand Предмет в руке", Ui.Style.ACCENT, b -> {
			dev.itemeditgui.Target.set(-1);
			syncFromTarget(false);
			slots = false;
			rebuild();
		}).tip("Всегда редактировать то, что сейчас в руке"));
		add(new Ui.Btn(slotsX() + 9 * SLOT / 2 + 1, slotsY() + 4 * SLOT + 14, 9 * SLOT / 2 - 1, 16, "Отмена", Ui.Style.FILLED, b -> {
			slots = false;
			rebuild();
		}));
	}

	private void renderSlots(GuiGraphicsExtractor g, int mx, int my) {
		g.nextStratum();
		g.fill(0, 0, width, height, 0xB0000000);
		int x0 = slotsX(), y0 = slotsY();
		Ui.card(g, x0 - SLOT - 16, y0 - 24, 9 * SLOT + SLOT + 26, 4 * SLOT + 64);
		g.text(font, "Какой предмет редактировать?", x0 - SLOT - 8, y0 - 16, Ui.TEXT, false);
		var inv = minecraft.player.getInventory();
		int hovered = slotAt(mx, my);
		for (int s = 0; s <= 40; s++) {
			if (s > 35 && s < 40) continue;
			int[] p = slotPos(s);
			ItemStack st = inv.getItem(s);
			boolean target = !dev.itemeditgui.Target.isHand() && dev.itemeditgui.Target.slot() == s
				|| dev.itemeditgui.Target.isHand() && s == inv.getSelectedSlot();
			Ui.rect(g, p[0], p[1], SLOT - 2, SLOT - 2, target ? Ui.ACCENT_SOFT : s == hovered && !st.isEmpty() ? Ui.PANEL_3 : Ui.PANEL_2);
			if (target) Ui.border(g, p[0], p[1], SLOT - 2, SLOT - 2, Ui.ACCENT);
			g.item(st, p[0] + 1, p[1] + 1);
			g.itemDecorations(font, st, p[0] + 1, p[1] + 1);
			if (s == inv.getSelectedSlot()) Ui.icon(g, "hand", p[0] + SLOT - 11, p[1] - 3, Ui.WARN);
		}
		if (hovered >= 0 && !inv.getItem(hovered).isEmpty()) g.setTooltipForNextFrame(font, inv.getItem(hovered), mx, my);
	}

	// ------------------------------------------------------------------ color picker

	public void pickColor(int initial, IntConsumer cb) {
		float[] hsv = Fmt.toHsv(initial);
		pH = hsv[0];
		pS = hsv[1];
		pV = hsv[2];
		pickCb = cb;
		picker = true;
		rebuild();
	}

	private int pickerX() {
		return width / 2 - 130;
	}

	private int pickerY() {
		return height / 2 - 85;
	}

	private int pickerColor() {
		return Fmt.hsv(pH, pS, pV);
	}

	private void initPicker() {
		int x = pickerX(), y = pickerY();
		pickHex = new EditBox(font, x + 160, y + 40, 90, 16, Component.literal("hex"));
		pickHex.setMaxLength(9);
		pickHex.setValue(Fmt.hexString(pickerColor()));
		pickHex.setResponder(s -> {
			Integer c = Fmt.parseHex(s);
			if (c != null && c != pickerColor()) {
				float[] hsv = Fmt.toHsv(c);
				pH = hsv[0];
				pS = hsv[1];
				pV = hsv[2];
			}
		});
		add(pickHex);
		add(new Ui.Btn(x + 160, y + 148, 44, 16, "OK", Ui.Style.ACCENT, b -> closePicker(true)));
		add(new Ui.Btn(x + 206, y + 148, 44, 16, "Отмена", Ui.Style.FILLED, b -> closePicker(false)));
		// vanilla colors + recent
		for (int i = 0; i < 16; i++) {
			int c = Fmt.RGB[i];
			add(new Ui.Btn(x + 160 + (i % 8) * 11, y + 66 + (i / 8) * 11, 10, 10, "", Ui.Style.GHOST, b -> setPick(c)).swatch(c)
				.tip(Fmt.COLOR_NAMES[i] + " §8&" + Fmt.CODES[i]));
		}
		var recent = Config.get().recentColors;
		for (int i = 0; i < Math.min(16, recent.size()); i++) {
			int c = recent.get(i);
			add(new Ui.Btn(x + 160 + (i % 8) * 11, y + 100 + (i / 8) * 11, 10, 10, "", Ui.Style.GHOST, b -> setPick(c)).swatch(c)
				.tip(Fmt.hexString(c)));
		}
		setInitialFocus(pickHex);
	}

	private void setPick(int c) {
		float[] hsv = Fmt.toHsv(c);
		pH = hsv[0];
		pS = hsv[1];
		pV = hsv[2];
		if (pickHex != null) pickHex.setValue(Fmt.hexString(c));
	}

	private void renderPicker(GuiGraphicsExtractor g, int mx, int my) {
		int x = pickerX(), y = pickerY();
		g.fill(0, 0, width, height, 0x99000000);
		Ui.card(g, x - 6, y - 6, 268, 182);
		g.text(font, "Выбор цвета", x, y - 1, Ui.TEXT, false);
		int sx = x, sy = y + 12, size = 128;
		// SV square drawn in strips
		for (int i = 0; i < size; i += 2) {
			float s = i / (float) (size - 1);
			int top = 0xFF000000 | Fmt.hsv(pH, s, 1);
			g.fillGradient(sx + i, sy, sx + i + 2, sy + size, top, 0xFF000000);
		}
		int cx = sx + Math.round(pS * (size - 1)), cy = sy + Math.round((1 - pV) * (size - 1));
		Ui.border(g, cx - 3, cy - 3, 7, 7, 0xFFFFFFFF);
		// hue bar
		int hx = sx + size + 6;
		for (int i = 0; i < size; i++) g.fill(hx, sy + i, hx + 12, sy + i + 1, 0xFF000000 | Fmt.hsv(i / (float) size, 1, 1));
		int hy = sy + Math.round(pH * size);
		g.fill(hx - 2, hy - 1, hx + 14, hy + 1, 0xFFFFFFFF);
		// preview
		int c = pickerColor();
		g.fill(x + 160, y + 12, x + 250, y + 34, 0xFF000000 | c);
		g.text(font, Fmt.parse(Fmt.hex(c) + "Пример"), x + 165, y + 19, 0xFFFFFFFF, true);
		g.text(font, "Последние:", x + 160, y + 90, Ui.FAINT, false);
		g.text(font, Fmt.parse("§8Enter — OK, Esc — отмена"), x, y + 152, 0xFFFFFFFF, false);
	}

	private boolean pickerClick(double mx, double my) {
		int x = pickerX(), y = pickerY();
		if (Ui.in(mx, my, x, y + 12, 128, 128)) {
			dragSV = true;
			pickerDrag(mx, my);
			return true;
		}
		if (Ui.in(mx, my, x + 134, y + 12, 12, 128)) {
			dragH = true;
			pickerDrag(mx, my);
			return true;
		}
		return false;
	}

	private void pickerDrag(double mx, double my) {
		int x = pickerX(), y = pickerY() + 12;
		if (dragSV) {
			pS = (float) Math.max(0, Math.min(1, (mx - x) / 127.0));
			pV = (float) Math.max(0, Math.min(1, 1 - (my - y) / 127.0));
		} else if (dragH) {
			pH = (float) Math.max(0, Math.min(0.999, (my - y) / 128.0));
		}
		if (pickHex != null) pickHex.setValue(Fmt.hexString(pickerColor()));
	}

	private void closePicker(boolean ok) {
		picker = false;
		int c = pickerColor();
		IntConsumer cb = pickCb;
		pickCb = null;
		if (ok) {
			Config.get().pushRecentColor(c);
			if (cb != null) cb.accept(c);
		}
		rebuild();
	}

	// ------------------------------------------------------------------ helpers for pages

	public void toast(String s) {
		if (minecraft.player != null) minecraft.player.sendOverlayMessage(Fmt.parse(s));
	}

	public static abstract class Page {
		protected final EditorScreen s;
		public int x, y, w, h;

		protected Page(EditorScreen s) {
			this.s = s;
		}

		public abstract void init();

		public void render(GuiGraphicsExtractor g, int mx, int my, float a) {
		}

		/** Drawn after the widgets (tooltips, overlays). */
		public void renderOver(GuiGraphicsExtractor g, int mx, int my, float a) {
		}

		public boolean click(double mx, double my, int button) {
			return false;
		}

		public boolean drag(double mx, double my, int button) {
			return false;
		}

		public void release() {
		}

		public boolean scroll(double mx, double my, double dy) {
			return false;
		}

		public boolean key(KeyEvent e) {
			return false;
		}

		public void tick() {
		}

		/** Leaving the page or closing the screen: store drafts. */
		public void leave() {
		}

		protected <T extends AbstractWidget> T add(T w) {
			return s.add(w);
		}

		/** Called before widgets get the click; return true to take it. */
		public boolean clickFirst(double mx, double my, int button) {
			return false;
		}

		protected Ui.Btn btn(int x, int y, int w, String label, Ui.Style st, java.util.function.Consumer<Ui.Btn> r) {
			return add(new Ui.Btn(x, y, w, 16, label, st, r));
		}

		protected EditBox box(int x, int y, int w, String hint, String value, int max, java.util.function.Consumer<String> r) {
			EditBox b = new EditBox(s.font, x, y, w, 16, Component.literal(hint));
			b.setMaxLength(max);
			b.setValue(value == null ? "" : value);
			b.setHint(Component.literal(hint).withStyle(net.minecraft.ChatFormatting.DARK_GRAY));
			b.setResponder(r);
			return add(b);
		}
	}
}
