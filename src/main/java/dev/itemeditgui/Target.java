package dev.itemeditgui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

import java.util.List;

/**
 * Which item the editor works on. ItemEdit only changes the item in the main hand, so for any other
 * inventory slot the commands are wrapped: swap the item into the hand, send, wait until the server
 * has changed it, swap it back. The item that was in the hand returns to the hand.
 */
public final class Target {
	private Target() {
	}

	/** Inventory slot (0-8 hotbar, 9-35 main, 40 offhand), or -1 = whatever is in the hand. */
	private static int slot = -1;

	public static int slot() {
		return slot;
	}

	public static void set(int s) {
		slot = s;
	}

	public static boolean isHand() {
		LocalPlayer p = Minecraft.getInstance().player;
		return slot < 0 || p == null || slot == p.getInventory().getSelectedSlot();
	}

	/** The item being edited. */
	public static ItemStack stack() {
		LocalPlayer p = Minecraft.getInstance().player;
		if (p == null) return ItemStack.EMPTY;
		if (isHand()) return p.getMainHandItem();
		return p.getInventory().getItem(slot);
	}

	public static String describe() {
		if (isHand()) return "в руке";
		if (slot < 9) return "хотбар " + (slot + 1);
		if (slot == 40) return "левая рука";
		return "инвентарь " + (slot - 8);
	}

	/** Menu slot index of an inventory slot in the open menu, -1 if not there. */
	private static int menuIndex(LocalPlayer p, int invSlot) {
		for (Slot s : p.containerMenu.slots) {
			if (s.container instanceof Inventory && s.getContainerSlot() == invSlot) return s.index;
		}
		return -1;
	}

	private static void swap(int invSlot) {
		Minecraft mc = Minecraft.getInstance();
		LocalPlayer p = mc.player;
		if (p == null || mc.gameMode == null) return;
		int idx = menuIndex(p, invSlot);
		if (idx < 0) return;
		mc.gameMode.handleContainerInput(p.containerMenu.containerId, idx, p.getInventory().getSelectedSlot(), ContainerInput.SWAP, p);
	}

	/** Sends commands for the target item. Returns how many were queued. */
	public static int apply(List<String> cmds, String label) {
		return applyTo(isHand() ? -1 : slot, cmds, label);
	}

	/** Sends commands for the item in the hand, whatever the editor target is. */
	public static int applyHand(List<String> cmds, String label) {
		return applyTo(-1, cmds, label);
	}

	private static void swapMenu(int menuSlot) {
		Minecraft mc = Minecraft.getInstance();
		LocalPlayer p = mc.player;
		if (p == null || mc.gameMode == null || menuSlot < 0) return;
		mc.gameMode.handleContainerInput(p.containerMenu.containerId, menuSlot, p.getInventory().getSelectedSlot(), ContainerInput.SWAP, p);
	}

	/**
	 * Queues the commands for one item ({@code invSlot}, -1 = hand) along the shortest route
	 * ({@link Route}): maybe copying the lore of another item first, maybe pasting. If a paste
	 * didn't give the expected lore, the clipboard is forgotten and the rest is done line by line.
	 */
	private static int applyTo(int invSlot, List<String> cmds, String label) {
		if (cmds.isEmpty()) return 0;
		LocalPlayer p = Minecraft.getInstance().player;
		if (p == null) return 0;
		boolean hand = invSlot < 0 || invSlot == p.getInventory().getSelectedSlot();
		ItemStack target = hand ? p.getMainHandItem() : p.getInventory().getItem(invSlot);
		cmds = Templates.resolveCommands(cmds, target);
		int targetMenu = hand ? Route.handMenuSlot() : menuIndex(p, invSlot);
		Route.Plan plan = Route.optimize(cmds, Ie.loreOf(target), targetMenu);
		List<String> out = plan.commands();
		if (out.isEmpty()) return 0;
		boolean swaps = !hand || plan.donor() >= 0;
		if (swaps && !p.containerMenu.getCarried().isEmpty()) {
			ItemEditGui.say("§cСначала положите предмет из курсора");
			return 0;
		}
		if (label != null) CommandQueue.setLabel(label);
		final int hotbar = p.getInventory().getSelectedSlot();
		final int menu = p.containerMenu.containerId;
		if (swaps) CommandQueue.action(() -> Batch.lockHand(hotbar));

		// 1. copy the donor's lore into the server clipboard
		int donor = plan.donor();
		if (donor >= 0) {
			boolean donorInHand = donor == Route.handMenuSlot();
			ItemStack sample = p.containerMenu.getSlot(donor).getItem().copy();
			if (!donorInHand) {
				CommandQueue.action(() -> {
					swapMenu(donor);
					Batch.swappedIn(() -> {
						LocalPlayer pl = Minecraft.getInstance().player;
						if (pl != null && pl.containerMenu.containerId == menu) swapMenu(donor);
					});
				});
				CommandQueue.waitFor(() -> ItemStack.isSameItemSameComponents(Ie.held(), sample), 1500, null);
			}
			CommandQueue.command(Ie.loreCopy());
			List<String> donorLore = Ie.loreOf(sample);
			CommandQueue.action(() -> Ie.clipLore = donorLore);
			CommandQueue.waitFor(() -> CommandQueue.sinceLastSend() > 250, 1000, null);
			if (!donorInHand) {
				CommandQueue.action(() -> {
					Batch.swappedBack();
					swapMenu(donor);
				});
				CommandQueue.waitFor(() -> !ItemStack.isSameItemSameComponents(Ie.held(), sample) || ItemStack.isSameItemSameComponents(sample, target), 1500, null);
			}
		}

		// 2. bring the target into the hand
		final ItemStack wanted = target.copy();
		if (!hand) {
			CommandQueue.action(() -> {
				swap(invSlot);
				Batch.swappedIn(() -> {
					LocalPlayer pl = Minecraft.getInstance().player;
					if (pl != null && pl.containerMenu.containerId == menu) swap(invSlot);
				});
			});
			CommandQueue.waitFor(() -> ItemStack.isSameItemSameComponents(Ie.held(), wanted), 1500, null);
		}
		final ItemStack[] before = new ItemStack[1];
		CommandQueue.action(() -> before[0] = Ie.held().copy());
		for (String c : out) CommandQueue.command(c);

		// 3. check a paste worked; otherwise forget the clipboard and finish line by line
		List<String> want = plan.want();
		if (plan.pasted() && want != null) {
			CommandQueue.step(CommandQueue.waitStep(() -> sameLore(Ie.loreOf(Ie.held()), want), Config.get().batchTimeoutMs, ok -> {
				if (ok) return;
				Ie.forgetClipboard();
				List<String> fix = Ie.lorePlan(Ie.loreOf(Ie.held()), want);
				List<CommandQueue.Step> steps = new java.util.ArrayList<>();
				for (String c : fix) steps.add(CommandQueue.commandStep(c));
				steps.add(CommandQueue.waitStep(() -> sameLore(Ie.loreOf(Ie.held()), want), Config.get().batchTimeoutMs, null));
				CommandQueue.insertFront(steps);
			}));
		}

		// 4. done when the server has changed the item and the changes stopped coming; swap back
		if (!hand) {
			long[] lastChange = {0};
			ItemStack[] seen = new ItemStack[1];
			CommandQueue.waitFor(() -> {
				ItemStack h = Ie.held();
				long now = System.currentTimeMillis();
				if (seen[0] == null || !ItemStack.isSameItemSameComponents(seen[0], h)) {
					seen[0] = h.copy();
					lastChange[0] = now;
				}
				boolean changed = before[0] != null && !ItemStack.isSameItemSameComponents(before[0], h);
				return changed && now - lastChange[0] > 250;
			}, Config.get().batchTimeoutMs, null);
			CommandQueue.action(() -> {
				Batch.swappedBack();
				swap(invSlot);
			});
		}
		if (swaps) CommandQueue.action(() -> Batch.lockHand(-1));
		int n = out.size() + (donor >= 0 ? 1 : 0);
		if (donor >= 0 || plan.pasted()) {
			ItemEditGui.say("§7Короткий путь: " + (donor >= 0 ? "копирую описание с «" + p.containerMenu.getSlot(donor).getItem().getHoverName().getString() + "», " : "")
				+ "paste" + " §8(" + n + " команд вместо " + Ie.lorePlan(Ie.loreOf(target), want).size() + ")");
		}
		return n;
	}

	private static boolean sameLore(List<String> a, List<String> b) {
		if (a.size() != b.size()) return false;
		for (int i = 0; i < a.size(); i++) if (!Ie.same(a.get(i), b.get(i))) return false;
		return true;
	}

	public static int apply(String cmd) {
		return apply(List.of(cmd), null);
	}

	public static int applyPreset(Config.Preset p) {
		Templates.Prepared prep = Templates.prepare(p, stack());
		if (!prep.commands().isEmpty()) Templates.commit(prep, stack());
		return apply(prep.commands(), p.title);
	}
}
