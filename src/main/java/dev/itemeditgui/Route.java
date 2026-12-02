package dev.itemeditgui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;

/**
 * Finds the shortest way to give an item the lore it should end up with. Besides editing the
 * current lore line by line, it considers the server clipboard of ItemEdit:
 * <ul>
 *   <li>what is already in the clipboard: reset (if needed) + paste + fix the differences;</li>
 *   <li>any other item in the inventory or the open container: copy its lore first
 *       (the item goes into the hand for a moment and back), then paste and fix.</li>
 * </ul>
 * Every route is counted in commands and the shortest one wins; on a tie plain editing is used.
 */
public final class Route {
	private Route() {
	}

	/**
	 * @param commands the commands to send (lore ones replaced by the best route)
	 * @param donor    menu slot whose lore has to be copied first, -1 = none
	 * @param want     the lore the item should end with, null when the commands couldn't be followed
	 * @param pasted   whether the route relies on the clipboard
	 */
	public record Plan(List<String> commands, int donor, List<String> want, boolean pasted) {
	}

	private static String lorePrefix() {
		return Ie.root() + " lore ";
	}

	/** Plays the lore commands on {@code cur}; null if a command can't be followed. */
	static List<String> simulate(List<String> cur, List<String> cmds) {
		List<String> l = new ArrayList<>(cur);
		String pre = lorePrefix();
		int base = Config.get().lineBase;
		try {
			for (String c : cmds) {
				String s = c.startsWith("/") ? c.substring(1) : c;
				if (!s.startsWith(pre)) continue;
				String rest = s.substring(pre.length());
				String op = rest.contains(" ") ? rest.substring(0, rest.indexOf(' ')) : rest;
				String arg = rest.contains(" ") ? rest.substring(rest.indexOf(' ') + 1) : "";
				switch (op) {
					case "add" -> l.add(arg);
					case "reset" -> l.clear();
					case "set", "insert" -> {
						int sp = arg.indexOf(' ');
						int n = Integer.parseInt(sp < 0 ? arg : arg.substring(0, sp)) - base;
						String t = sp < 0 ? "" : arg.substring(sp + 1);
						if (op.equals("set")) l.set(n, t);
						else l.add(n, t);
					}
					case "remove" -> l.remove(Integer.parseInt(arg.trim()) - base);
					case "paste" -> {
						// only our own routes paste, always onto an empty lore
						if (Ie.clipLore == null || !l.isEmpty()) return null;
						l.addAll(Ie.clipLore);
					}
					default -> {
						return null;
					}
				}
			}
		} catch (RuntimeException e) {
			return null;
		}
		return l;
	}

	private static boolean isLore(String c) {
		String s = c.startsWith("/") ? c.substring(1) : c;
		return s.startsWith(lorePrefix());
	}

	/** Reset (if there is lore) + paste + edit the pasted lore into {@code want}. */
	private static List<String> viaPaste(List<String> cur, List<String> source, List<String> want) {
		List<String> r = new ArrayList<>();
		if (!cur.isEmpty()) r.add(Ie.loreReset());
		r.add(Ie.lorePaste());
		r.addAll(Ie.lorePlan(source, want));
		return r;
	}

	/**
	 * @param cur        the target item's lore now
	 * @param targetMenu menu slot of the target item (it can't be its own donor), -1 = unknown
	 */
	public static Plan optimize(List<String> cmds, List<String> cur, int targetMenu) {
		boolean anyLore = false;
		for (String c : cmds) anyLore |= isLore(c);
		if (!anyLore) return new Plan(cmds, -1, null, false);
		List<String> want = simulate(cur, cmds);
		if (want == null) return new Plan(cmds, -1, null, false);

		List<String> best = Ie.lorePlan(cur, want);
		int donor = -1;
		boolean pasted = false;
		if (!want.isEmpty() && best.size() > 1) {
			if (Ie.clipLore != null && !Ie.clipLore.isEmpty()) {
				List<String> r = viaPaste(cur, Ie.clipLore, want);
				if (r.size() < best.size()) {
					best = r;
					pasted = true;
				}
			}
			LocalPlayer p = Minecraft.getInstance().player;
			if (p != null) {
				for (Slot slot : p.containerMenu.slots) {
					if (slot.index == targetMenu) continue;
					if (slot.container instanceof Inventory && slot.getContainerSlot() >= Inventory.INVENTORY_SIZE) continue;
					ItemStack it = slot.getItem();
					if (it.isEmpty()) continue;
					List<String> lore = Ie.loreOf(it);
					if (lore.isEmpty()) continue;
					List<String> r = viaPaste(cur, lore, want);
					if (r.size() + 1 < best.size()) { // +1 for the copy
						best = r;
						donor = slot.index;
						pasted = true;
					}
				}
			}
		}

		// lore commands go where the first one was, the others keep their order
		List<String> out = new ArrayList<>();
		boolean placed = false;
		for (String c : cmds) {
			if (isLore(c)) {
				if (!placed) out.addAll(best);
				placed = true;
			} else {
				out.add(c);
			}
		}
		return new Plan(out, donor, want, pasted);
	}

	/** Menu slot of the hand item in the open menu. */
	public static int handMenuSlot() {
		LocalPlayer p = Minecraft.getInstance().player;
		if (p == null) return -1;
		int hand = p.getInventory().getSelectedSlot();
		for (Slot s : p.containerMenu.slots) {
			if (s.container == p.getInventory() && s.getContainerSlot() == hand) return s.index;
		}
		return -1;
	}
}
