package dev.itemeditgui.gui;

import dev.itemeditgui.text.Fmt;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.input.InputWithModifiers;
import net.minecraft.network.chat.Component;

import java.util.List;
import java.util.function.Consumer;

/** Colors, drawing helpers and the flat button used by every page. */
public final class Ui {
	private Ui() {
	}

	public static final int BG = 0xF00E0B14;
	public static final int PANEL = 0xFF17131F;
	public static final int PANEL_2 = 0xFF201A2B;
	public static final int PANEL_3 = 0xFF2B2339;
	public static final int BORDER = 0x22FFFFFF;
	public static final int BORDER_STRONG = 0x44FFFFFF;
	public static final int TEXT = 0xFFEDE9F5;
	public static final int DIM = 0xFFA79FB8;
	public static final int FAINT = 0xFF6C6480;
	public static final int ACCENT = 0xFFC77DFF;
	public static final int ACCENT_SOFT = 0x40C77DFF;
	public static final int GOOD = 0xFF6EE7A0;
	public static final int WARN = 0xFFFFC75A;
	public static final int BAD = 0xFFFF6B7A;

	/** A white 9×9 pixel-art icon (textures/gui/sprites/icon), tinted when drawn. */
	public static net.minecraft.resources.Identifier icon(String name) {
		return net.minecraft.resources.Identifier.fromNamespaceAndPath("itemeditgui", "icon/" + name);
	}

	public static void icon(GuiGraphicsExtractor g, String name, int x, int y, int color) {
		g.blitSprite(net.minecraft.client.renderer.RenderPipelines.GUI_TEXTURED, icon(name), x, y, 9, 9, color);
	}

	public static void rect(GuiGraphicsExtractor g, int x, int y, int w, int h, int c) {
		if (w <= 2 || h <= 2) {
			g.fill(x, y, x + w, y + h, c);
			return;
		}
		g.fill(x + 1, y, x + w - 1, y + 1, c);
		g.fill(x, y + 1, x + w, y + h - 1, c);
		g.fill(x + 1, y + h - 1, x + w - 1, y + h, c);
	}

	public static void border(GuiGraphicsExtractor g, int x, int y, int w, int h, int c) {
		g.fill(x + 1, y, x + w - 1, y + 1, c);
		g.fill(x + 1, y + h - 1, x + w - 1, y + h, c);
		g.fill(x, y + 1, x + 1, y + h - 1, c);
		g.fill(x + w - 1, y + 1, x + w, y + h - 1, c);
	}

	public static void card(GuiGraphicsExtractor g, int x, int y, int w, int h) {
		rect(g, x, y, w, h, PANEL);
		border(g, x, y, w, h, BORDER);
	}

	/** A box that looks like the vanilla item tooltip. */
	public static void tooltipBox(GuiGraphicsExtractor g, int x, int y, int w, int h) {
		int bg = 0xF0100010;
		g.fill(x + 1, y, x + w - 1, y + h, bg);
		g.fill(x, y + 1, x + w, y + h - 1, bg);
		g.fillGradient(x + 1, y + 1, x + 2, y + h - 1, 0x505000FF, 0x5028007F);
		g.fillGradient(x + w - 2, y + 1, x + w - 1, y + h - 1, 0x505000FF, 0x5028007F);
		g.fill(x + 2, y + 1, x + w - 2, y + 2, 0x505000FF);
		g.fill(x + 2, y + h - 2, x + w - 2, y + h - 1, 0x5028007F);
	}

	public static void checker(GuiGraphicsExtractor g, int x, int y, int w, int h, int cell) {
		for (int yy = 0; yy < h; yy += cell) {
			for (int xx = 0; xx < w; xx += cell) {
				int c = ((xx / cell + yy / cell) & 1) == 0 ? 0xFF3A3346 : 0xFF2A2433;
				g.fill(x + xx, y + yy, x + Math.min(w, xx + cell), y + Math.min(h, yy + cell), c);
			}
		}
	}

	public static String ellipsize(Font f, String s, int w) {
		if (w <= 0) return "";
		if (f.width(s) <= w) return s;
		return f.plainSubstrByWidth(s, Math.max(0, w - f.width("…"))) + "…";
	}

	public static Font font() {
		return Minecraft.getInstance().font;
	}

	public static boolean in(double mx, double my, int x, int y, int w, int h) {
		return mx >= x && mx < x + w && my >= y && my < y + h;
	}

	public static void label(GuiGraphicsExtractor g, String s, int x, int y) {
		g.text(font(), s, x, y, DIM, false);
	}

	public static void title(GuiGraphicsExtractor g, String s, int x, int y) {
		g.text(font(), s, x, y, TEXT, false);
	}

	public static Tooltip tip(String s) {
		return Tooltip.create(Fmt.ui(s));
	}

	/** Length counter text, red above the warning limit. */
	public static String lengthTag(int len, int warn) {
		if (warn <= 0) return "§7" + len + " симв.";
		return (len > warn ? "§c" : len > warn * 0.85 ? "§e" : "§7") + len + "§8/" + warn;
	}

	// ------------------------------------------------------------------ button

	public enum Style { GHOST, FILLED, ACCENT, DANGER }

	public static final class Btn extends AbstractButton {
		private final Consumer<Btn> onPress;
		private Style style;
		public boolean selected;
		/** Color swatch instead of a label (-1 = none). */
		public int swatch = -1;

		/** Icon name, or null. Set with a label that starts with "@name ". */
		public String icon;

		public Btn(int x, int y, int w, int h, String label, Style style, Consumer<Btn> onPress) {
			super(x, y, w, h, Component.empty());
			this.style = style;
			this.onPress = onPress;
			label(label);
		}

		public Btn tip(String t) {
			setTooltip(Ui.tip(t));
			return this;
		}

		public Btn sel(boolean s) {
			selected = s;
			return this;
		}

		public Btn label(String s) {
			icon = null;
			if (s.startsWith("@")) {
				int sp = s.indexOf(' ');
				icon = sp < 0 ? s.substring(1) : s.substring(1, sp);
				s = sp < 0 ? "" : s.substring(sp + 1);
			}
			setMessage(Fmt.ui(s));
			return this;
		}

		public Btn style(Style s) {
			style = s;
			return this;
		}

		public Btn swatch(int rgb) {
			swatch = rgb;
			return this;
		}

		@Override
		public void onPress(InputWithModifiers input) {
			onPress.accept(this);
		}

		@Override
		protected void extractContents(GuiGraphicsExtractor g, int mx, int my, float a) {
			int x = getX(), y = getY(), w = getWidth(), h = getHeight();
			boolean hot = isHoveredOrFocused() && active;
			if (swatch >= 0) {
				g.fill(x, y, x + w, y + h, selected || hot ? 0xFFFFFFFF : 0xFF000000);
				g.fill(x + 1, y + 1, x + w - 1, y + h - 1, 0xFF000000 | swatch);
				if (selected) g.fill(x + 2, y + 2, x + w - 2, y + h - 2, 0xFF000000 | swatch);
				return;
			}
			int bg, fg;
			switch (style) {
				case ACCENT -> {
					bg = hot ? 0xFFD89BFF : ACCENT;
					fg = 0xFF1A0F24;
				}
				case DANGER -> {
					bg = hot ? 0x66FF6B7A : 0x33FF6B7A;
					fg = BAD;
				}
				case FILLED -> {
					bg = selected ? ACCENT_SOFT : hot ? PANEL_3 : PANEL_2;
					fg = selected ? ACCENT : TEXT;
				}
				default -> {
					bg = selected ? ACCENT_SOFT : hot ? 0x18FFFFFF : 0;
					fg = selected ? ACCENT : hot ? TEXT : DIM;
				}
			}
			if (!active) fg = FAINT;
			if (bg != 0) rect(g, x, y, w, h, bg);
			if (style == Style.FILLED) border(g, x, y, w, h, selected ? ACCENT : BORDER);
			Font f = font();
			Component msg = getMessage();
			int tw = f.width(msg);
			if (icon != null) {
				boolean text = !msg.getString().isEmpty();
				int avail = w - 4 - 9 - (text ? 4 : 0);
				String s = text ? ellipsize(f, msg.getString(), avail) : "";
				int sw = text ? (s.equals(msg.getString()) ? tw : f.width(s)) : 0;
				int total = 9 + (text ? 4 + sw : 0);
				int ix = x + (w - total) / 2;
				Ui.icon(g, icon, ix, y + (h - 9) / 2, fg);
				if (text) {
					if (s.equals(msg.getString())) g.text(f, msg, ix + 13, y + (h - 8) / 2, fg, false);
					else g.text(f, s, ix + 13, y + (h - 8) / 2, fg, false);
				}
				return;
			}
			if (tw > w - 4) {
				String s = ellipsize(f, msg.getString(), w - 4);
				g.text(f, s, x + (w - f.width(s)) / 2, y + (h - 8) / 2, fg, false);
			} else {
				g.text(f, msg, x + (w - tw) / 2, y + (h - 8) / 2 + (h > 12 ? 0 : 0), fg, false);
			}
		}

		@Override
		protected void updateWidgetNarration(NarrationElementOutput out) {
			defaultButtonNarrationText(out);
		}
	}

	/** Lines of formatted text inside a vanilla-looking tooltip box; returns the box height. */
	public static int drawTooltipPreview(GuiGraphicsExtractor g, List<Component> lines, int x, int y, int maxW, int maxLines) {
		Font f = font();
		int w = 0;
		int n = Math.min(lines.size(), maxLines);
		for (int i = 0; i < n; i++) w = Math.max(w, f.width(lines.get(i)));
		w = Math.min(w, maxW - 8);
		int h = n == 0 ? 12 : (n * 10 + (n > 1 ? 2 : 0) + 6);
		tooltipBox(g, x, y, w + 8, h);
		g.enableScissor(x + 3, y + 2, x + w + 6, y + h - 2);
		int ly = y + 4;
		for (int i = 0; i < n; i++) {
			g.text(f, lines.get(i), x + 4, ly, 0xFFFFFFFF, true);
			ly += i == 0 ? 12 : 10;
		}
		g.disableScissor();
		if (lines.size() > maxLines) g.text(f, "… ещё " + (lines.size() - maxLines), x + w + 12, y + h - 10, FAINT, false);
		return h;
	}
}
