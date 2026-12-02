package dev.itemeditgui;

import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.minecraft.network.chat.Component;

import java.util.Locale;

/**
 * Reads ItemEdit's answers in chat. When the server refuses more lore lines ("Вы не можете добавить
 * больше строк описания этому предмету") the remaining lore lines of the job are dropped instead of
 * being sent for nothing, and the limit is remembered so the editor can warn before sending.
 */
public final class ServerReplies {
	private ServerReplies() {
	}

	private static long lastLimitAt;

	public static void init() {
		ClientReceiveMessageEvents.GAME.register((msg, overlay) -> {
			if (!overlay) onMessage(msg);
		});
	}

	static boolean isLoreLimit(String text) {
		String t = text.toLowerCase(Locale.ROOT);
		return (t.contains("больше строк") && t.contains("описани")) || (t.contains("more") && t.contains("lore") && t.contains("line"));
	}

	private static void onMessage(Component msg) {
		String text = msg.getString();
		if (!isLoreLimit(text)) return;
		int dropped = CommandQueue.removeCommands(c -> c.contains(" lore add ") || c.contains(" lore insert "));
		int lines = Ie.loreOf(Ie.held()).size();
		Config cfg = Config.get();
		if (lines > 0 && (cfg.maxLoreLines == 0 || lines < cfg.maxLoreLines || cfg.maxLoreLines != lines)) {
			cfg.maxLoreLines = lines;
			Config.save();
		}
		long now = System.currentTimeMillis();
		if (now - lastLimitAt > 3000 || dropped > 0) {
			ItemEditGui.say("§eСервер разрешает не больше §f" + cfg.maxLoreLines + "§e строк описания"
				+ (dropped > 0 ? ", лишние строки не отправлены (" + dropped + ")" : "")
				+ ". §7Лимит запомнен, редактор будет предупреждать заранее.");
		}
		lastLimitAt = now;
	}

	/** Warning for a lore of {@code lines} lines, or null when it fits (or the limit is unknown). */
	public static String loreWarning(int lines) {
		int max = Config.get().maxLoreLines;
		if (max <= 0 || lines <= max) return null;
		return "Сервер разрешает не больше " + max + " строк описания, а здесь " + lines;
	}
}
