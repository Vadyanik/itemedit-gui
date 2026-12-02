package dev.itemeditgui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Mass renaming. ItemEdit only edits the item in the main hand, so for every matching item in an
 * open chest/barrel (or in the inventory) the job swaps it into the selected hotbar slot with a
 * hotbar-swap click, sends the commands, waits until the server has changed it and swaps it back.
 * Whatever was in the hand goes back where it was. In auto mode this starts by itself for every
 * container you open, so renaming a hundred barrels of totems is: open, wait, next.
 */
public final class Batch {
	private Batch() {
	}

	private static boolean running;
	private static int done, failed, skipped, total;
	/** Estimated commands per item, in processing order, and how many items have been planned. */
	private static int[] est = new int[0];
	private static int planned;
	private static long startedAt;
	private static int lockedSlot = -1;
	private static int containerId = -1;
	/** Auto mode: container id waiting for its contents to arrive, and ticks left. */
	private static int pendingAuto = -1;
	private static int pendingTicks;

	public static boolean running() {
		return running;
	}

	public static String progress() {
		if (!running) return "";
		return "Массово: " + done + "/" + total + (failed > 0 ? " §c(" + failed + " ошибок)" : "");
	}

	public static int left() {
		return running ? Math.max(0, total - done - failed - skipped) : 0;
	}

	/** Seconds until the mass rename is done: measured speed once a few items are finished, else an estimate. */
	public static int etaSeconds() {
		if (!running) return 0;
		int processed = done + failed + skipped;
		int left = left();
		if (left == 0) return 0;
		double elapsed = (System.currentTimeMillis() - startedAt) / 1000.0;
		int cmds = CommandQueue.pending();
		for (int i = planned; i < est.length; i++) cmds += est[i];
		Config c = Config.get();
		// every item also waits for the server and swaps in and out of the hand
		double guess = Math.max(CommandQueue.etaSeconds(cmds), cmds * c.minDelayMs / 1000.0 + left * 0.4);
		if (processed >= 3 && elapsed > 1) {
			double measured = elapsed / processed * left;
			// trust the measured pace more as more items get done
			double w = Math.min(1, processed / 10.0);
			return (int) Math.ceil(measured * w + guess * (1 - w));
		}
		return (int) Math.ceil(guess);
	}

	/** "осталось 34 шт · ~1 мин 10 с" */
	public static String leftText() {
		return "осталось §f" + left() + "§7 шт · ~§f" + CommandQueue.time(etaSeconds());
	}

	public static boolean matches(ItemStack s, Config.Batch b) {
		if (s.isEmpty()) return false;
		String f = b.itemFilter == null ? "" : b.itemFilter.trim().toLowerCase(Locale.ROOT);
		if (!f.isEmpty() && !f.equals("*")) {
			String id = BuiltInRegistries.ITEM.getKey(s.getItem()).toString();
			boolean any = false;
			for (String part : f.split("[,;\\s]+")) {
				if (part.isEmpty()) continue;
				String p = part.contains(":") ? part : "minecraft:" + part;
				if (p.endsWith("*") ? id.startsWith(p.substring(0, p.length() - 1)) : id.equals(p)) {
					any = true;
					break;
				}
			}
			if (!any) return false;
		}
		if (b.onlyUnnamed && s.getCustomName() != null) return false;
		return true;
	}

	/** Slots of the open menu the job would touch (not counting skips). */
	public static List<Slot> targets(AbstractContainerMenu menu, Config.Batch b, boolean containerSlots, boolean inventorySlots) {
		List<Slot> out = new ArrayList<>();
		Config.Preset task = b.task();
		if (task == null) return out;
		for (Slot slot : menu.slots) {
			boolean inv = slot.container instanceof Inventory;
			if (inv && !inventorySlots) continue;
			if (!inv && !containerSlots) continue;
			if (inv && slot.getContainerSlot() >= Inventory.INVENTORY_SIZE) continue; // armor, offhand
			ItemStack s = slot.getItem();
			if (!matches(s, b)) continue;
			if (b.skipDone && Ie.done(task, s)) continue;
			out.add(slot);
		}
		return out;
	}

	public static int countIn(Screen screen) {
		Config.Batch b = Config.get().batch;
		if (screen instanceof AbstractContainerScreen<?> cs && !(screen instanceof CreativeModeInventoryScreen)) {
			boolean playerOnly = isPlayerInventory(cs.getMenu());
			return targets(cs.getMenu(), b, !playerOnly, playerOnly || b.includeInventory).size();
		}
		return 0;
	}

	private static boolean isPlayerInventory(AbstractContainerMenu menu) {
		LocalPlayer p = Minecraft.getInstance().player;
		return p != null && menu == p.inventoryMenu;
	}

	/** Starts on the open container (or the inventory when none is open). Returns a message for the player. */
	public static String start() {
		Minecraft mc = Minecraft.getInstance();
		LocalPlayer player = mc.player;
		if (player == null || mc.gameMode == null) return "Нет игрока";
		if (running) return "Уже идёт обработка";
		Config.Batch b = Config.get().batch;
		Config.Preset chosen = b.task();
		if (chosen == null) return "Выберите пресет во вкладке «Массово» (/iegui batch)";
		if (chosen.isEmpty()) return "В пресете «" + chosen.title + "» ничего не включено (имя, описание или модель)";
		if (chosen.setName && !chosen.clearName && chosen.name.isBlank()) return "В пресете «" + chosen.title + "» пустое название";
		if (chosen.setLore) {
			String warn = ServerReplies.loreWarning(chosen.lore.size());
			if (warn != null) return warn + " (пресет «" + chosen.title + "»)";
		}
		final Config.Preset task = chosen.copy();
		if (!player.containerMenu.getCarried().isEmpty()) return "Сначала положите предмет из курсора";

		AbstractContainerMenu menu = player.containerMenu;
		boolean playerOnly = menu == player.inventoryMenu;
		List<Slot> slots = targets(menu, b, !playerOnly, playerOnly || b.includeInventory);
		if (slots.isEmpty()) return "Подходящих предметов нет";

		Inventory inv = player.getInventory();
		int hand = inv.getSelectedSlot();
		int handMenuSlot = -1;
		for (Slot s : menu.slots) {
			if (s.container == inv && s.getContainerSlot() == hand) handMenuSlot = s.index;
		}

		running = true;
		done = failed = skipped = 0;
		planned = 0;
		startedAt = System.currentTimeMillis();
		est = new int[slots.size()];
		for (int i = 0; i < slots.size(); i++) est[i] = Templates.preview(task, slots.get(i).getItem()).commands().size();
		total = slots.size();
		lockedSlot = hand;
		containerId = menu.containerId;
		CommandQueue.setLabel("массово: " + task.title);
		String donor = copyFromReady(menu, task, slots, hand, handMenuSlot);

		for (Slot slot : slots) {
			int idx = slot.index;
			boolean isHand = idx == handMenuSlot;
			if (!isHand) {
				CommandQueue.action(() -> {
					click(idx, hand);
					int cid = containerId;
					swappedIn(() -> {
						LocalPlayer pl = Minecraft.getInstance().player;
						if (pl != null && pl.containerMenu.containerId == cid) click(idx, hand);
					});
				});
				CommandQueue.waitFor(() -> matches(Ie.held(), b), 1500, null);
			}
			CommandQueue.step(new CommandQueue.Step() {
				boolean queued;

				@Override
				public boolean run(Minecraft m) {
					if (!alive()) return abort("контейнер закрыт");
					// Plan against what is actually in the hand now and insert the commands right here.
					if (!queued) {
						queued = true;
						planned++;
						ItemStack h = Ie.held();
						if (!matches(h, b)) {
							failed++;
							return true;
						}
						Templates.Prepared prep = Templates.prepare(task, h);
						List<String> cmds = prep.commands();
						if (cmds.isEmpty()) {
							skipped++;
							return true;
						}
						Templates.commit(prep, h);
						Config.Preset want = prep.resolved();
						List<CommandQueue.Step> steps = new ArrayList<>();
						for (String c : cmds) steps.add(CommandQueue.commandStep(c));
						boolean pasted = cmds.contains(Ie.lorePaste()) || cmds.contains(Ie.renamePaste());
						steps.add(CommandQueue.waitStep(() -> Ie.done(want, Ie.held()), Config.get().batchTimeoutMs, ok -> {
							if (ok) done++;
							else failed++;
							if (!ok && pasted) {
								// the clipboard isn't what we think: back to plain commands
								Ie.forgetClipboard();
								return;
							}
							if (ok) copyForNext(want);
						}));
						CommandQueue.insertFront(steps);
						return true;
					}
					return true;
				}
			});
			if (!isHand) {
				CommandQueue.action(() -> {
					swappedBack();
					if (alive()) click(idx, hand);
				});
				CommandQueue.pause(60);
			}
		}
		CommandQueue.action(Batch::finish);
		return "Обработка: " + total + " шт." + (donor == null ? "" : " Образец: " + donor + " — копирую с него.");
	}

	private static boolean alive() {
		LocalPlayer p = Minecraft.getInstance().player;
		return running && p != null && p.containerMenu.containerId == containerId;
	}

	private static boolean abort(String why) {
		Ie.forgetClipboard();
		CommandQueue.clear();
		if (swapBack != null) {
			Runnable undo = swapBack;
			CommandQueue.waitFor(() -> CommandQueue.sinceLastSend() > 600, 2000, null);
			CommandQueue.action(undo);
		}
		swapBack = null;
		running = false;
		lockedSlot = -1;
		say("§cМассовая обработка остановлена: " + why + ". Готово " + done + " из " + total + ".");
		return true;
	}

	public static void stop() {
		if (running) abort("вручную");
	}

	/** Swap that has to be undone if the work is cut short (item taken into the hand). */
	private static Runnable swapBack;

	public static void swappedIn(Runnable undo) {
		swapBack = undo;
	}

	public static void swappedBack() {
		swapBack = null;
	}

	/** The stop button: cancels everything, puts the item back, unlocks the hand. Returns a message. */
	public static String stopAll() {
		int left = CommandQueue.pending();
		boolean wasBatch = running;
		boolean swapped = swapBack != null;
		CommandQueue.clear();
		Ie.forgetClipboard();
		running = false;
		pendingAuto = -1;
		if (swapBack != null) {
			// let commands already sent reach the item before it goes back
			Runnable undo = swapBack;
			swapBack = null;
			CommandQueue.waitFor(() -> CommandQueue.sinceLastSend() > 600, 2000, null);
			CommandQueue.action(() -> {
				try {
					undo.run();
				} catch (Exception e) {
					ItemEditGui.LOGGER.warn("Swap back failed", e);
				}
				lockedSlot = -1;
			});
		} else {
			lockedSlot = -1;
		}
		if (wasBatch) return "§cМассовая обработка остановлена. Готово " + done + " из " + total + "." + (swapped ? " Предмет возвращён на место." : "");
		if (left > 0 || swapped) return "§cОстановлено, отменено команд: " + left + (swapped ? ". Предмет возвращён на место." : "");
		return "§7Нечего останавливать";
	}

	/**
	 * Looks for an item that already looks like the preset (in the open container or the inventory).
	 * If there is one, its lore and name go into the server clipboard first, so even the first target
	 * gets "paste". Returns the donor's name for the message, or null.
	 */
	private static String copyFromReady(AbstractContainerMenu menu, Config.Preset task, List<Slot> targets, int hand, int handMenuSlot) {
		boolean lore = task.setLore && task.lore.size() >= 2;
		boolean name = task.setName && !task.clearName && !task.name.isEmpty();
		if (!lore && !name) return null;
		Slot donor = null;
		for (Slot slot : menu.slots) {
			if (slot.container instanceof Inventory && slot.getContainerSlot() >= Inventory.INVENTORY_SIZE) continue;
			ItemStack it = slot.getItem();
			if (it.isEmpty() || !Ie.done(task, it)) continue;
			if (lore && Ie.loreOf(it).isEmpty()) continue;
			// prefer one already in the hand: no swapping needed
			if (donor == null || slot.index == handMenuSlot) donor = slot;
		}
		if (donor == null) return null;
		int idx = donor.index;
		boolean isHand = idx == handMenuSlot;
		ItemStack sample = donor.getItem().copy();
		if (!isHand) {
			CommandQueue.action(() -> {
				click(idx, hand);
				int cid = containerId;
				swappedIn(() -> {
					LocalPlayer pl = Minecraft.getInstance().player;
					if (pl != null && pl.containerMenu.containerId == cid) click(idx, hand);
				});
			});
			CommandQueue.waitFor(() -> ItemStack.isSameItemSameComponents(Ie.held(), sample), 1500, null);
		}
		CommandQueue.step(mc -> {
			if (!alive()) return abort("контейнер закрыт");
			ItemStack h = Ie.held();
			if (!ItemStack.isSameItemSameComponents(h, sample)) return true; // didn't arrive: first item goes the normal way
			List<CommandQueue.Step> steps = new ArrayList<>();
			if (lore) {
				List<String> l = Ie.loreOf(h);
				steps.add(CommandQueue.commandStep(Ie.loreCopy()));
				steps.add(m -> {
					Ie.clipLore = l;
					return true;
				});
			}
			if (name && h.getCustomName() != null) {
				String n = Ie.nameOf(h);
				steps.add(CommandQueue.commandStep(Ie.renameCopy()));
				steps.add(m -> {
					Ie.clipName = n;
					return true;
				});
			}
			steps.add(CommandQueue.waitStep(() -> CommandQueue.sinceLastSend() > 250, 1000, null));
			CommandQueue.insertFront(steps);
			return true;
		});
		if (!isHand) {
			CommandQueue.action(() -> {
				swappedBack();
				if (alive()) click(idx, hand);
			});
			CommandQueue.pause(60);
		}
		return sample.getHoverName().getString();
	}

	/**
	 * After an item came out right, copy its lore and name into the server clipboard so the next
	 * items get "/ie lore paste" and "/ie rename -paste" instead of every line again.
	 */
	private static void copyForNext(Config.Preset want) {
		if (left() <= 0) return;
		ItemStack h = Ie.held();
		List<CommandQueue.Step> steps = new ArrayList<>();
		if (want.setLore && want.lore.size() >= 2) {
			List<String> lore = Ie.loreOf(h);
			if (Ie.clipLore == null || !sameLines(Ie.clipLore, lore)) {
				steps.add(CommandQueue.commandStep(Ie.loreCopy()));
				steps.add(mc -> {
					Ie.clipLore = lore;
					return true;
				});
			}
		}
		if (want.setName && !want.clearName && !want.name.isEmpty()) {
			String name = Ie.nameOf(h);
			if (Ie.clipName == null || !Ie.same(Ie.clipName, name)) {
				steps.add(CommandQueue.commandStep(Ie.renameCopy()));
				steps.add(mc -> {
					Ie.clipName = name;
					return true;
				});
			}
		}
		if (steps.isEmpty()) return;
		// let the copies land before the item leaves the hand
		steps.add(CommandQueue.waitStep(() -> CommandQueue.sinceLastSend() > 250, 1000, null));
		CommandQueue.insertFront(steps);
	}

	private static boolean sameLines(List<String> a, List<String> b) {
		if (a.size() != b.size()) return false;
		for (int i = 0; i < a.size(); i++) if (!Ie.same(a.get(i), b.get(i))) return false;
		return true;
	}

	private static void finish() {
		running = false;
		lockedSlot = -1;
		say("§aГотово: " + done + " из " + total + (failed > 0 ? " §c(не ответил сервер: " + failed + ")" : "")
			+ (skipped > 0 ? " §7(уже были готовы: " + skipped + ")" : ""));
		Config.Batch b = Config.get().batch;
		Minecraft mc = Minecraft.getInstance();
		if (b.autoClose && mc.player != null && mc.player.containerMenu != mc.player.inventoryMenu) {
			mc.player.closeContainer();
		}
	}

	private static void click(int menuSlot, int hotbar) {
		Minecraft mc = Minecraft.getInstance();
		if (mc.player == null || mc.gameMode == null) return;
		mc.gameMode.handleContainerInput(mc.player.containerMenu.containerId, menuSlot, hotbar, ContainerInput.SWAP, mc.player);
	}

	private static void say(String s) {
		Minecraft mc = Minecraft.getInstance();
		if (mc.player != null) mc.player.sendSystemMessage(Component.literal("§d[ItemEdit GUI] §r" + s));
	}

	/** Keeps the selected hotbar slot fixed while items are swapped through the hand (-1 = release). */
	public static void lockHand(int hotbar) {
		if (!running) lockedSlot = hotbar;
	}

	public static void tick(Minecraft mc) {
		if (lockedSlot >= 0 && mc.player != null && mc.player.getInventory().getSelectedSlot() != lockedSlot) {
			mc.player.getInventory().setSelectedSlot(lockedSlot);
		}
		if (running && mc.player != null) {
			if (mc.player.containerMenu.containerId != containerId) abort("контейнер закрыт");
			else mc.player.sendOverlayMessage(Component.literal("§d" + progress() + " §7· " + leftText()));
		}
		if (pendingAuto >= 0) {
			if (mc.player == null || mc.player.containerMenu.containerId != pendingAuto) {
				pendingAuto = -1;
			} else if (--pendingTicks <= 0) {
				pendingAuto = -1;
				if (!running && !CommandQueue.busy() && countIn(mc.gui.screen()) > 0) {
					say(start());
				}
			}
		}
	}

	/** Called when a container screen opens. */
	public static void onContainerOpened(AbstractContainerScreen<?> screen) {
		if (!Config.get().batch.auto || running) return;
		Minecraft mc = Minecraft.getInstance();
		if (mc.player == null || screen.getMenu() == mc.player.inventoryMenu) return;
		pendingAuto = screen.getMenu().containerId;
		pendingTicks = 4;
	}
}
