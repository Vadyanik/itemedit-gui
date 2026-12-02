package dev.itemeditgui;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.brigadier.arguments.StringArgumentType;
import dev.itemeditgui.gui.EditorScreen;
import dev.itemeditgui.models.Models;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class ItemEditGui implements ClientModInitializer {
	public static final Logger LOGGER = LoggerFactory.getLogger("itemeditgui");
	public static final String ID = "itemeditgui";

	private static KeyMapping openKey, presetKey, batchKey;
	/** Screen to open on the next tick (commands run while the chat screen is still closing). */
	private static EditorScreen.Tab pendingOpen;

	@Override
	public void onInitializeClient() {
		Config.load();
		Models.init();
		ServerReplies.init();
		net.fabricmc.fabric.api.client.rendering.v1.PictureInPictureRendererRegistry.register(ctx -> new dev.itemeditgui.models.ModelPreview.Renderer());

		KeyMapping.Category cat = KeyMapping.Category.register(Identifier.fromNamespaceAndPath(ID, "main"));
		openKey = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.itemeditgui.open", InputConstants.Type.KEYBOARD, InputConstants.KEY_I, cat));
		presetKey = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.itemeditgui.quick_preset", InputConstants.Type.KEYBOARD, InputConstants.UNKNOWN.getValue(), cat));
		batchKey = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.itemeditgui.batch", InputConstants.Type.KEYBOARD, InputConstants.UNKNOWN.getValue(), cat));

		ClientTickEvents.END_CLIENT_TICK.register(ItemEditGui::tick);
		ClientPlayConnectionEvents.DISCONNECT.register((h, mc) -> {
			Batch.stopAll();
		});
		ClientLifecycleEvents.CLIENT_STOPPING.register(mc -> Config.save());
		ClientPlayConnectionEvents.JOIN.register((h, sender, mc) -> Ie.forgetClipboard());
		// keep track of the server clipboard, also when the player types /ie lore copy themselves
		net.fabricmc.fabric.api.client.message.v1.ClientSendMessageEvents.COMMAND.register(command -> {
			String root = Ie.root() + " ";
			if (!command.startsWith(root)) return;
			String rest = command.substring(root.length()).trim();
			if (rest.equals("lore copy")) Ie.clipLore = Ie.loreOf(Ie.held());
			else if (rest.startsWith("lore copybook") || rest.startsWith("lore copyfile")) Ie.clipLore = null;
			else if (rest.equals("rename -copy")) Ie.clipName = Ie.nameOf(Ie.held());
		});

		ClientCommandRegistrationCallback.EVENT.register((dispatcher, ctx) -> dispatcher.register(
			ClientCommands.literal("iegui")
				.executes(c -> open(EditorScreen.Tab.NAME))
				.then(ClientCommands.literal("name").executes(c -> open(EditorScreen.Tab.NAME)))
				.then(ClientCommands.literal("lore").executes(c -> open(EditorScreen.Tab.LORE)))
				.then(ClientCommands.literal("art").executes(c -> open(EditorScreen.Tab.ART)))
				.then(ClientCommands.literal("models").executes(c -> {
					if (!dev.itemeditgui.models.PackScan.available()) {
						say("§cРесурс-пак с моделями не установлен — вкладка «Модели» скрыта");
						return 0;
					}
					return open(EditorScreen.Tab.MODELS);
				}))
				.then(ClientCommands.literal("presets").executes(c -> open(EditorScreen.Tab.PRESETS)))
				.then(ClientCommands.literal("batch").executes(c -> open(EditorScreen.Tab.BATCH))
					.then(ClientCommands.literal("start").executes(c -> {
						Minecraft.getInstance().execute(() -> say(Batch.start()));
						return 1;
					}))
					.then(ClientCommands.literal("auto").executes(c -> {
						Config.Batch b = Config.get().batch;
						b.auto = !b.auto;
						Config.save();
						say("Авто-обработка контейнеров: " + (b.auto ? "§aвключена" : "§cвыключена"));
						return 1;
					})))
				.then(ClientCommands.literal("stop").executes(c -> {
					say(Batch.stopAll());
					return 1;
				}))
				.then(ClientCommands.literal("preset").then(ClientCommands.argument("title", StringArgumentType.greedyString())
					.suggests((c, b) -> {
						for (Config.Preset p : Config.get().presets) b.suggest(p.title);
						return b.buildFuture();
					})
					.executes(c -> {
						String t = StringArgumentType.getString(c, "title");
						for (Config.Preset p : Config.get().presets) {
							if (p.title.equalsIgnoreCase(t)) {
								int n = Ie.applyToHand(p);
								say(n == 0 ? "Предмет уже такой" : "Пресет «" + p.title + "»: " + n + " команд");
								return 1;
							}
						}
						say("§cНет пресета «" + t + "»");
						return 0;
					})))
		));

		ScreenEvents.AFTER_INIT.register((mc, screen, w, h) -> {
			if (!(screen instanceof AbstractContainerScreen<?> cs) || screen instanceof CreativeModeInventoryScreen) return;
			boolean inventory = screen instanceof InventoryScreen;
			if (!inventory) Batch.onContainerOpened(cs);
			var run = new dev.itemeditgui.gui.Ui.Btn(4, 4, 90, 16, "@batch Обработать", dev.itemeditgui.gui.Ui.Style.ACCENT,
				b -> say(Batch.running() ? "Уже идёт" : Batch.start()))
				.tip("Применить выбранный пресет ко всем подходящим предметам " + (inventory ? "инвентаря" : "этого контейнера")
					+ ".\nПресет выбирается во вкладке «Массово» (/iegui batch).");
			var auto = new dev.itemeditgui.gui.Ui.Btn(96, 4, 62, 16, autoLabel(), dev.itemeditgui.gui.Ui.Style.FILLED, b -> {
				Config.Batch bt = Config.get().batch;
				bt.auto = !bt.auto;
				Config.save();
				b.label(autoLabel()).sel(bt.auto);
			}).sel(Config.get().batch.auto).tip("Авто: каждый открытый сундук или бочка обрабатывается сам.\nОткрыл, подождал, следующий.");
			var stop = new dev.itemeditgui.gui.Ui.Btn(160, 4, 16, 16, "@stop", dev.itemeditgui.gui.Ui.Style.DANGER,
				b -> say(Batch.stopAll())).tip("Остановить всё: очередь команд, массовую обработку.\nВзятый в руку предмет вернётся на место.");
			var editor = new dev.itemeditgui.gui.Ui.Btn(178, 4, 16, 16, "@settings", dev.itemeditgui.gui.Ui.Style.FILLED,
				b -> mc.gui.setScreen(new EditorScreen(EditorScreen.Tab.BATCH, screen))).tip("Выбрать пресет");
			Screens.getWidgets(screen).add(run);
			Screens.getWidgets(screen).add(auto);
			Screens.getWidgets(screen).add(stop);
			Screens.getWidgets(screen).add(editor);
			ScreenEvents.afterExtract(screen).register((s, g, mouseX, mouseY, delta) -> {
				String line;
				if (Batch.running()) line = "§d" + Batch.progress() + " §7· " + Batch.leftText();
				else if (CommandQueue.busy()) line = "§dКоманд в очереди: §f" + CommandQueue.pending() + " §7· ~" + CommandQueue.time(CommandQueue.etaAll());
				else {
					int n = Batch.countIn(s);
					Config.Preset t = Config.get().batch.task();
					line = t == null ? "§7Пресет для массовой обработки не выбран §8(кнопка с шестерёнкой)"
						: "§7Подходит: §f" + n + " §8· пресет: §f" + t.title;
				}
				g.text(mc.font, dev.itemeditgui.text.Fmt.parse(line), 200, 8, 0xFFFFFFFF, true);
			});
		});
	}

	private static String autoLabel() {
		return Config.get().batch.auto ? "Авто: §aвкл" : "Авто: §7выкл";
	}

	private static int open(EditorScreen.Tab tab) {
		pendingOpen = tab;
		return 1;
	}

	public static void say(String s) {
		Minecraft mc = Minecraft.getInstance();
		if (mc.player != null) mc.player.sendSystemMessage(Component.literal("§d[ItemEdit GUI] §r" + s));
	}

	private static void tick(Minecraft mc) {
		CommandQueue.tick(mc);
		Batch.tick(mc);
		if (pendingOpen != null && mc.player != null) {
			EditorScreen.Tab t = pendingOpen;
			pendingOpen = null;
			mc.gui.setScreen(new EditorScreen(t, null));
		}
		if (mc.player == null) return;
		while (openKey.consumeClick()) {
			if (mc.gui.screen() == null) mc.gui.setScreen(new EditorScreen(null, null));
		}
		while (presetKey.consumeClick()) {
			Config cfg = Config.get();
			if (cfg.quickPreset < 0 || cfg.quickPreset >= cfg.presets.size()) {
				say("Быстрый пресет не выбран — отметьте «Быстрый» во вкладке «Пресеты»");
				continue;
			}
			Config.Preset p = cfg.presets.get(cfg.quickPreset);
			int n = Ie.applyToHand(p);
			mc.player.sendOverlayMessage(Component.literal(n == 0 ? "§7Предмет уже как в пресете «" + p.title + "»" : "§d«" + p.title + "»: " + n + " команд"));
		}
		while (batchKey.consumeClick()) {
			say(Batch.running() ? "Уже идёт" : Batch.start());
		}
		if (!Batch.running() && CommandQueue.busy()) mc.player.sendOverlayMessage(CommandQueue.status());
	}
}
