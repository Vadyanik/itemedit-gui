package dev.itemeditgui.test;

import dev.itemeditgui.Batch;
import dev.itemeditgui.CommandQueue;
import dev.itemeditgui.Config;
import dev.itemeditgui.Ie;
import dev.itemeditgui.gui.EditorScreen;
import dev.itemeditgui.models.PackScan;
import dev.itemeditgui.text.Fmt;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.gametest.v1.screenshot.TestScreenshotOptions;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.inventory.ContainerScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.item.ItemStack;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Opens every tab with sample data and screenshots it, then checks the real flows against a fake
 * ItemEdit on the integrated server: a preset on the held item and a mass rename of a barrel.
 * Screenshots: build/tour/*.png
 */
public class TourTest implements FabricClientGameTest {
	private static final Path OUT = Path.of(System.getProperty("tour.dir", "tour")).toAbsolutePath();

	private static void shot(ClientGameTestContext ctx, String name) {
		ctx.waitTicks(4);
		ctx.takeScreenshot(TestScreenshotOptions.of(name).withDestinationDir(OUT).disableCounterPrefix());
	}

	private static void check(boolean ok, String what) {
		if (!ok) throw new AssertionError(what);
		System.out.println("[tour] OK: " + what);
	}

	@Override
	public void runTest(ClientGameTestContext ctx) {
		// No window resize or resource reload: on this machine (niri + NVIDIA) Vulkan loses the device on those.
		ctx.waitForScreen(TitleScreen.class);
		ctx.runOnClient(mc -> {
			mc.options.guiScale().set(2);
			mc.resizeGui();
		});

		try (TestSingleplayerContext sp = ctx.worldBuilder().create()) {
			sp.getConnection().waitForChunksRender();
			var srv = sp.getServer();
			srv.runCommand("time set 1000");
			srv.runCommand("gamerule advance_time false");
			srv.runCommand("fill -4 99 -4 4 99 4 minecraft:stone");
			srv.runCommand("tp @p 0 100 0 0 30");
			srv.runCommand("clear @p");
			srv.runCommand("item replace entity @p hotbar.0 with minecraft:totem_of_undying");
			srv.runCommand("item replace entity @p hotbar.1 with minecraft:diamond_sword");
			for (int i = 0; i < 4; i++) srv.runCommand("item replace entity @p inventory." + i + " with minecraft:totem_of_undying");
			StringBuilder items = new StringBuilder();
			for (int i = 0; i < 12; i++) items.append(i == 0 ? "" : ",").append("{Slot:").append(i).append("b,id:\"minecraft:totem_of_undying\",count:1}");
			items.append(",{Slot:20b,id:\"minecraft:cobblestone\",count:32}");
			srv.runCommand("setblock 2 100 0 minecraft:barrel{Items:[" + items + "]}");
			ctx.waitTicks(20);

			ctx.runOnClient(mc -> {
				Config c = Config.get();
				c.draftName = Fmt.gradient("Тотем vadyanik", List.of(0xFF5F6D, 0xFFC371), "&l", 1);
				c.draftLore.clear();
				c.draftLore.add("&7Реклама от &6&lvadyanik");
				c.draftLore.add(Fmt.gradient("Заходи на склад у спавна!", List.of(0x00FF87, 0x60EFFF), "", 1));
				c.draftLore.add("");
				c.draftLore.add("&8#1 продавец тотемов");
				// a heart on the canvas
				String[] heart = {
					"........",
					".RR..RR.",
					"RWRRRRRR",
					"RRRRRRRR",
					"RRRRRRRR",
					".RRRRRR.",
					"..RRRR..",
					"...RR..."};
				c.canvasW = 8;
				c.canvasH = 8;
				for (int y = 0; y < 8; y++) for (int x = 0; x < 8; x++) {
					char ch = heart[y].charAt(x);
					c.canvas[y * 8 + x] = ch == 'R' ? 0xFFE0303A : ch == 'W' ? 0xFFFFFFFF : 0;
				}
			});

			check(ctx.computeOnClient(mc -> PackScan.available()), "resource pack models found");
			check(ctx.computeOnClient(mc -> PackScan.get().containsKey("test_gem_alt")), "array 'when' cases are read");

			// the editor fills its fields from the item; the tour wants the sample drafts
			ctx.runOnClient(mc -> Config.get().loadFromItem = false);
			for (EditorScreen.Tab t : EditorScreen.Tab.values()) {
				ctx.setScreen(() -> new EditorScreen(t, null));
				shot(ctx, "tab_" + t.ordinal() + "_" + t.name().toLowerCase());
			}

			// ---- apply name + lore + model from a preset to the held totem
			ctx.runOnClient(mc -> {
				Config.Preset p = new Config.Preset();
				p.title = "Тотем рекламы";
				p.setName = true;
				p.name = Config.get().draftName;
				p.setLore = true;
				p.lore = new ArrayList<>(Config.get().draftLore);
				p.setModel = true;
				p.model = "test_crown";
				Config.get().presets.clear();
				Config.get().presets.add(p);
				Config.get().quickPreset = 0;
				mc.gui.setScreen(null);
				Ie.applyToHand(p);
			});
			ctx.waitFor(mc -> !CommandQueue.busy(), 600);
			ctx.waitTicks(10);
			check(ctx.computeOnClient(mc -> Fmt.strip(Ie.nameOf(Ie.held())).equals("Тотем vadyanik")), "preset renamed the held item");
			check(ctx.computeOnClient(mc -> Ie.loreOf(Ie.held()).size() == 4), "preset wrote 4 lore lines");
			check(ctx.computeOnClient(mc -> Ie.modelOf(Ie.held()).equals("test_crown")), "preset put the model on");
			ctx.setScreen(() -> new EditorScreen(EditorScreen.Tab.PRESETS, null));
			shot(ctx, "after_preset_applied");

			// smart lore: change one line -> exactly one command
			ctx.runOnClient(mc -> Config.get().loadFromItem = true);
			int sentBefore = FakeItemEdit.commands;
			ctx.runOnClient(mc -> {
				List<String> want = new ArrayList<>(Ie.loreOf(Ie.held()));
				want.set(3, "&cизменено");
				for (String c : Ie.lorePlan(Ie.loreOf(Ie.held()), want)) CommandQueue.command(c);
			});
			ctx.waitFor(mc -> !CommandQueue.busy(), 600);
			ctx.waitTicks(10);
			check(FakeItemEdit.commands - sentBefore == 1, "changing one lore line sends one command (" + (FakeItemEdit.commands - sentBefore) + ")");

			// ---- pixel art into lore
			ctx.runOnClient(mc -> {
				CommandQueue.command(Ie.loreReset());
				for (String l : dev.itemeditgui.gui.pages.ArtPage.lines()) CommandQueue.command(Ie.loreAdd(l));
			});
			ctx.waitFor(mc -> !CommandQueue.busy(), 1200);
			ctx.waitTicks(10);
			check(ctx.computeOnClient(mc -> Ie.loreOf(Ie.held()).size() == 8), "pixel art added 8 lore lines");
			ctx.setScreen(() -> new EditorScreen(EditorScreen.Tab.ART, null));
			ctx.getInput().setCursorPos(900, 300);
			shot(ctx, "art_in_lore");
			ctx.setScreen(() -> null);
			ctx.runOnClient(mc -> mc.gui.setScreen(new net.minecraft.client.gui.screens.inventory.InventoryScreen(mc.player)));
			ctx.waitTicks(5);
			ctx.getInput().setCursorPos(640 - 72 * 2 + 0, 380 + 0);
			shot(ctx, "inventory");
			ctx.setScreen(() -> null);

			// ---- edit an item that is not in the hand (inventory slot 9 = first main slot)
			ctx.runOnClient(mc -> {
				mc.player.getInventory().setSelectedSlot(1);
				dev.itemeditgui.Target.set(9);
				dev.itemeditgui.Target.apply(List.of(Ie.rename("&bИз инвентаря"), Ie.loreAdd("&7строка")), "тест");
			});
			ctx.waitFor(mc -> !CommandQueue.busy(), 1200);
			ctx.waitTicks(10);
			check(ctx.computeOnClient(mc -> Fmt.strip(Ie.nameOf(mc.player.getInventory().getItem(9))).equals("Из инвентаря")), "item in an inventory slot renamed");
			check(ctx.computeOnClient(mc -> mc.player.getMainHandItem().getItem() == net.minecraft.world.item.Items.DIAMOND_SWORD), "hand item back after slot edit");
			// opening the editor on it loads its current name and lore
			ctx.setScreen(() -> new EditorScreen(EditorScreen.Tab.LORE, null));
			ctx.waitTicks(3);
			check(ctx.computeOnClient(mc -> Fmt.strip(Config.get().draftName).equals("Из инвентаря") && Config.get().draftLore.size() == 1), "editor loads the item's name and lore");
			shot(ctx, "target_slot_lore");
			ctx.setScreen(() -> null);
			ctx.runOnClient(mc -> dev.itemeditgui.Target.set(-1));

			// ---- mass rename of the barrel
			ctx.runOnClient(mc -> {
				Config.Batch b = Config.get().batch;
				Config.Preset nick = new Config.Preset();
				nick.title = "Ник на тотемы";
				nick.setName = true;
				nick.name = "&6&lvadyanik";
				nick.icon = "minecraft:totem_of_undying";
				Config.get().presets.add(nick);
				b.presetId = nick.id;
				b.itemFilter = "minecraft:totem_of_undying";
				b.skipDone = true;
				b.auto = false;
				b.autoClose = false;
				b.includeInventory = false;
				mc.player.getInventory().setSelectedSlot(1); // the sword is in the hand during the job
			});
			ctx.waitTicks(5);
			srv.runOnServer(s -> {
				ServerPlayer pl = s.getPlayerList().getPlayers().getFirst();
				var be = pl.level().getBlockEntity(new BlockPos(2, 100, 0));
				pl.openMenu((MenuProvider) be);
			});
			ctx.waitForScreen(ContainerScreen.class);
			ctx.waitTicks(10);
			shot(ctx, "barrel_before");
			ctx.runOnClient(mc -> System.out.println("[tour] batch: " + Batch.start()));
			ctx.waitTicks(30);
			shot(ctx, "barrel_running");
			ctx.waitFor(mc -> !Batch.running() && !CommandQueue.busy(), 2400);
			ctx.waitTicks(10);
			shot(ctx, "barrel_done");
			int renamed = srv.computeOnServer(s -> {
				Container c = (Container) s.overworld().getBlockEntity(new BlockPos(2, 100, 0));
				int n = 0;
				for (int i = 0; i < c.getContainerSize(); i++) {
					ItemStack st = c.getItem(i);
					if (st.getCustomName() != null && st.getCustomName().getString().equals("vadyanik")) n++;
				}
				return n;
			});
			check(renamed == 12, "all 12 totems in the barrel renamed (" + renamed + ")");
			boolean cobbleOk = srv.computeOnServer(s -> {
				Container c = (Container) s.overworld().getBlockEntity(new BlockPos(2, 100, 0));
				return c.getItem(20).getCount() == 32 && c.getItem(20).getCustomName() == null;
			});
			check(cobbleOk, "other items untouched");
			check(ctx.computeOnClient(mc -> mc.player.getMainHandItem().getItem() == net.minecraft.world.item.Items.DIAMOND_SWORD), "hand item restored");

			// ---- second run skips everything already done
			int before = FakeItemEdit.commands;
			ctx.runOnClient(mc -> System.out.println("[tour] batch again: " + Batch.start()));
			ctx.waitTicks(40);
			check(FakeItemEdit.commands == before, "already renamed items are skipped");
			ctx.setScreen(() -> null);
		}
	}
}
