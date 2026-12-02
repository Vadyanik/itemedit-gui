package dev.itemeditgui.gui.pages;

import dev.itemeditgui.Config;
import dev.itemeditgui.Ie;
import dev.itemeditgui.gui.EditorScreen;
import dev.itemeditgui.gui.Toolbar;
import dev.itemeditgui.gui.Ui;
import dev.itemeditgui.text.Fmt;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;

/** Item name: codes, colors, gradients, live preview, /ie rename and its -clear/-copy/-paste. */
public class NamePage extends EditorScreen.Page {
	private EditBox box;

	public NamePage(EditorScreen s) {
		super(s);
	}

	private Config cfg() {
		return Config.get();
	}

	@Override
	public void init() {
		int bx = x + 6, bw = w - 12;
		box = box(bx, y + 20, bw, "Новое название, например &6&lМеч &#FF5F6Dзаката", cfg().draftName, 4096, v -> cfg().draftName = v);
		Toolbar.colors(s, bx, y + 54, () -> box);
		Toolbar.gradientRow(s, bx, y + 86, bw, () -> {
		});
		int gy = y + 106;
		btn(bx, gy, 120, "Градиент на текст", Ui.Style.FILLED, b -> applyGradient(cfg().gradientStops))
			.tip("Берёт текст поля без кодов и раскрашивает его градиентом выше");
		btn(bx + 122, gy, 60, "Радуга", Ui.Style.FILLED, b -> applyGradient(Fmt.rainbow(7)));
		btn(bx + 184, gy, 70, "Шаг: " + cfg().gradientStep, Ui.Style.FILLED, b -> {
			cfg().gradientStep = cfg().gradientStep >= 6 ? 1 : cfg().gradientStep + 1;
			b.label("Шаг: " + cfg().gradientStep);
		}).tip("Сколько букв подряд получают один цвет.\nБольше шаг — короче команда.");
		btn(bx + 256, gy, 80, "Уместить", Ui.Style.FILLED, b -> fit())
			.tip("Подобрать шаг градиента так, чтобы команда влезла в " + cfg().warnLength + " символов");
		btn(bx + 338, gy, 60, "Убрать коды", Ui.Style.FILLED, b -> box.setValue(Fmt.strip(box.getValue())));

		int ay = y + h - 22;
		btn(bx, ay, 90, "@check Применить", Ui.Style.ACCENT, b -> apply()).tip("/" + cfg().ieRoot + " rename <название>");
		btn(bx + 92, ay, 70, "Сбросить", Ui.Style.DANGER, b -> send(Ie.renameClear())).tip("/ie rename -clear — вернуть ванильное имя");
		btn(bx + 164, ay, 74, "Копировать", Ui.Style.FILLED, b -> send(Ie.renameCopy())).tip("/ie rename -copy — запомнить имя предмета на сервере");
		btn(bx + 240, ay, 66, "Вставить", Ui.Style.FILLED, b -> send(Ie.renamePaste())).tip("/ie rename -paste — вставить скопированное");
		btn(bx + 308, ay, 74, "Из предмета", Ui.Style.FILLED, b -> {
			ItemStack h = dev.itemeditgui.Target.stack();
			box.setValue(Ie.nameOf(h));
			s.toast(h.getCustomName() == null ? "§7У предмета ванильное имя" : "§aИмя загружено из предмета");
		}).tip("Загрузить текущее имя предмета в руке (с цветами)");
		btn(bx + 384, ay, 60, "В пресет", Ui.Style.FILLED, b -> {
			PresetsPage.newFromEditor(true, false, false);
			s.switchTo(EditorScreen.Tab.PRESETS);
		}).tip("Сохранить это название как пресет");
	}

	private void send(String c) {
		Ie.send(c);
		s.toast("§d§7/" + c);
	}

	private void applyGradient(List<Integer> stops) {
		String plain = Fmt.strip(box.getValue());
		if (plain.isBlank()) {
			s.toast("§cСначала напишите текст");
			return;
		}
		box.setValue(Fmt.gradient(plain, stops, cfg().gradientFormats, cfg().gradientStep));
	}

	private void fit() {
		String plain = Fmt.strip(box.getValue());
		int max = cfg().warnLength > 0 ? cfg().warnLength : 256;
		String prefix = "/" + Ie.rename("");
		prefix = prefix.substring(0, prefix.length() - cfg().emptyLine.length());
		int step = Fmt.fitStep(prefix, plain, cfg().gradientStops, cfg().gradientFormats, max);
		cfg().gradientStep = step;
		box.setValue(Fmt.gradient(plain, cfg().gradientStops, cfg().gradientFormats, step));
		s.rebuild();
		s.toast("§aШаг градиента: " + step);
	}

	private void apply() {
		String v = box.getValue();
		if (Fmt.strip(v).isBlank()) {
			s.toast("§cПустое название — для сброса нажмите «Сбросить»");
			return;
		}
		if (Ie.same(Ie.nameOf(dev.itemeditgui.Target.stack()), v)) {
			s.toast("§7Название уже такое");
			return;
		}
		send(Ie.rename(v));
	}

	@Override
	public void render(GuiGraphicsExtractor g, int mx, int my, float a) {
		int bx = x + 6;
		Ui.title(g, "Название предмета", bx, y + 6);
		g.text(s.getFont(), Fmt.ui("§8& или § — коды цветов, &#RRGGBB — любой цвет"), bx + 110, y + 6, 0xFFFFFFFF, false);
		Ui.label(g, "Цвета и форматы", bx, y + 41);
		Ui.label(g, "Градиент", bx, y + 74);
		Toolbar.drawStops(g, bx + 60, y + 77, 80, 3);

		// preview
		int py = y + 132;
		Ui.label(g, "Предпросмотр", bx, py);
		ItemStack held = dev.itemeditgui.Target.stack();
		g.item(held.isEmpty() ? new ItemStack(net.minecraft.world.item.Items.NAME_TAG) : held, bx, py + 14);
		List<Component> lines = new ArrayList<>();
		String v = box == null ? cfg().draftName : box.getValue();
		lines.add(v.isEmpty() ? (held.isEmpty() ? Component.literal("Бирка") : held.getItemName()) : Fmt.parse(v, 0xFFFFFF));
		for (String l : Ie.loreOf(held)) lines.add(Fmt.parse(l, 0xAA00AA));
		Ui.drawTooltipPreview(g, lines, bx + 22, py + 10, w - 40, 8);

		String cmd = "/" + Ie.rename(v);
		int len = cmd.length();
		int ly = y + h - 40;
		g.text(s.getFont(), Fmt.parse("§8Команда: " + Ui.lengthTag(len, cfg().warnLength) + "  §8символов в тексте: §7" + Fmt.strip(v).length()), bx, ly, 0xFFFFFFFF, false);
		if (cfg().warnLength > 0 && len > cfg().warnLength) {
			g.text(s.getFont(), Fmt.parse("§cДлиннее " + cfg().warnLength + " — сервер может не принять. Увеличьте шаг градиента или «Уместить»."), bx, ly - 11, 0xFFFFFFFF, false);
		}
	}

	@Override
	public void leave() {
		if (box != null) cfg().draftName = box.getValue();
	}
}
