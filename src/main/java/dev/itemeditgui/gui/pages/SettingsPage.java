package dev.itemeditgui.gui.pages;

import dev.itemeditgui.Config;
import dev.itemeditgui.Ie;
import dev.itemeditgui.gui.EditorScreen;
import dev.itemeditgui.gui.Ui;
import dev.itemeditgui.text.Fmt;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/** Server-specific settings: command names, hex format, line numbers, speed. */
public class SettingsPage extends EditorScreen.Page {
	private static final int ROW = 22;

	public SettingsPage(EditorScreen s) {
		super(s);
	}

	private static Config c() {
		return Config.get();
	}

	private int vx() {
		return x + 6 + Math.min(220, w / 2);
	}

	@Override
	public void init() {
		int vx = vx(), vw = Math.min(200, x + w - 6 - vx);
		int yy = y + 22;
		btn(vx, yy, vw, switch (c().hexFormat) {
			case "BUKKIT" -> "&x&R&R&G&G&B&B";
			case "MINI" -> "<#RRGGBB>";
			default -> "&#RRGGBB";
		}, Ui.Style.FILLED, b -> {
			c().hexFormat = switch (c().hexFormat) {
				case "AMP_HASH" -> "BUKKIT";
				case "BUKKIT" -> "MINI";
				default -> "AMP_HASH";
			};
			s.rebuild();
		});
		yy += ROW;
		box(vx, yy, vw, "ie", c().ieRoot, 32, v -> c().ieRoot = v);
		yy += ROW;
		box(vx, yy, vw, "custommodel {model}", c().modelCommand, 128, v -> c().modelCommand = v);
		yy += ROW;
		box(vx, yy, vw, "model clear", c().modelClearCommand, 128, v -> c().modelClearCommand = v);
		yy += ROW;
		btn(vx, yy, vw, "с " + c().lineBase, Ui.Style.FILLED, b -> {
			c().lineBase = c().lineBase == 1 ? 0 : 1;
			b.label("с " + c().lineBase);
		});
		yy += ROW;
		box(vx, yy, vw, "&r", c().emptyLine, 16, v -> c().emptyLine = v.isEmpty() ? "&r" : v);
		yy += ROW;
		btn(vx, yy, vw, "минимум команд", Ui.Style.GHOST, b -> {
		}).tip("Всегда считается самый короткий путь: оставить совпадающие строки,\nset / insert / remove / add — или reset и всё заново, если так меньше команд.");
		yy += ROW;
		btn(vx, yy, vw, c().antiSpam ? "вкл" : "выкл", Ui.Style.FILLED, b -> {
			c().antiSpam = !c().antiSpam;
			b.label(c().antiSpam ? "вкл" : "выкл").sel(c().antiSpam);
		}).sel(c().antiSpam);
		yy += ROW;
		num(vx, yy, vw, c().spamThreshold, 20, 400, 20, v -> c().spamThreshold = v);
		yy += ROW;
		num(vx, yy, vw, c().minDelayMs, 0, 3000, 50, v -> c().minDelayMs = v);
		yy += ROW;
		num(vx, yy, vw, c().batchTimeoutMs, 1000, 15000, 500, v -> c().batchTimeoutMs = v);
		yy += ROW;
		num(vx, yy, vw, c().warnLength, 0, 1024, 32, v -> c().warnLength = v);
		yy += ROW;
		num(vx, yy, vw, c().maxLoreLines, 0, 64, 1, v -> c().maxLoreLines = v);
		yy += ROW;
		btn(vx, yy, vw, c().previewNoItalic ? "без курсива" : "ванильный курсив", Ui.Style.FILLED, b -> {
			c().previewNoItalic = !c().previewNoItalic;
			b.label(c().previewNoItalic ? "без курсива" : "ванильный курсив");
		});
		yy += ROW;
		btn(vx, yy, vw, c().loadFromItem ? "@box_checked да" : "@box нет", Ui.Style.FILLED, b -> {
			c().loadFromItem = !c().loadFromItem;
			b.label(c().loadFromItem ? "@box_checked да" : "@box нет");
		}).tip("При открытии редактора подставлять текущие название, описание и модель предмета");
		yy += ROW;
		num(vx, yy, vw, c().modelGridScale, 1, 8, 1, v -> c().modelGridScale = v);
		yy += ROW + 4;
		btn(x + 6, yy, 120, "/ie help", Ui.Style.FILLED, b -> Ie.send(Ie.help())).tip("Показать справку плагина в чате");
	}

	private void num(int x, int y, int w, int value, int min, int max, int step, java.util.function.IntConsumer set) {
		int[] v = {value};
		Ui.Btn[] label = new Ui.Btn[1];
		btn(x, y, 16, "@minus", Ui.Style.FILLED, b -> {
			v[0] = Math.max(min, v[0] - step);
			set.accept(v[0]);
			label[0].label(String.valueOf(v[0]));
		});
		label[0] = btn(x + 18, y, w - 36, String.valueOf(value), Ui.Style.GHOST, b -> {
		});
		btn(x + w - 16, y, 16, "@plus", Ui.Style.FILLED, b -> {
			v[0] = Math.min(max, v[0] + step);
			set.accept(v[0]);
			label[0].label(String.valueOf(v[0]));
		});
	}

	@Override
	public void render(GuiGraphicsExtractor g, int mx, int my, float a) {
		int lx = x + 6, yy = y + 26;
		Ui.title(g, "Настройки", lx, y + 6);
		String[] labels = {
			"Формат HEX-цветов",
			"Команда ItemEdit (без /)",
			"Команда модели",
			"Команда снятия модели",
			"Нумерация строк описания",
			"Пустая строка описания",
			"Применение описания",
			"Защита от кика за спам",
			"Порог спама (кик на 200)",
			"Пауза между командами, мс",
			"Ожидание сервера, мс",
			"Предупреждать о длине >",
			"Макс. строк описания (0 — авто)",
			"Предпросмотр",
			"Загружать текст из предмета",
			"Размер иконок моделей (×16 px)"
		};
		for (String l : labels) {
			g.text(s.getFont(), l, lx, yy, Ui.DIM, false);
			yy += ROW;
		}
		g.text(s.getFont(), Fmt.ui("§8Пример цвета: §7" + Fmt.hex(0xC77DFF) + " §8· конфиг: config/itemeditgui/"), lx + 130, yy + 8, 0xFFFFFFFF, false);
		Config c = c();
		String speed = c.antiSpam
			? "§7Скорость: первые §f~" + Math.max(1, c.spamThreshold / 20) + "§7 команд идут с паузой §f" + c.minDelayMs + " мс§7, дальше сервер разрешает §f~1 команду в секунду§7"
				+ " (каждая команда +20 к счётчику спама, −1 за тик, кик на 200). Пауза быстрее не сделает — это лимит сервера."
			: "§cЗащита выключена: команды идут каждые " + c.minDelayMs + " мс. Больше ~10 подряд — кик за спам, если сервер считает команды.";
		int ty = yy + 26;
		for (var line : s.getFont().split(Fmt.ui(speed), w - 12)) {
			g.text(s.getFont(), line, lx, ty, 0xFFFFFFFF, false);
			ty += 10;
		}
	}

	@Override
	public void leave() {
		Config.save();
	}
}
