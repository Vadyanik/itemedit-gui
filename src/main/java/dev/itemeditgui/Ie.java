package dev.itemeditgui;

import dev.itemeditgui.text.Fmt;
import net.minecraft.client.Minecraft;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomModelData;
import net.minecraft.world.item.component.ItemLore;

import java.util.ArrayList;
import java.util.List;

/** Builds ItemEdit (/ie) and model commands and reads what the held item currently has. */
public final class Ie {
	private Ie() {
	}

	public static String root() {
		String r = Config.get().ieRoot.trim();
		if (r.startsWith("/")) r = r.substring(1);
		return r.isEmpty() ? "ie" : r;
	}

	private static String line(int index0) {
		return Integer.toString(index0 + Config.get().lineBase);
	}

	private static String text(String t) {
		t = Fmt.forSending(t == null ? "" : t);
		return t.isEmpty() ? Config.get().emptyLine : t;
	}

	public static String rename(String name) {
		return root() + " rename " + text(name);
	}

	public static String renameClear() {
		return root() + " rename -clear";
	}

	public static String renameCopy() {
		return root() + " rename -copy";
	}

	public static String renamePaste() {
		return root() + " rename -paste";
	}

	public static String loreAdd(String t) {
		return root() + " lore add " + text(t);
	}

	public static String loreSet(int index0, String t) {
		return root() + " lore set " + line(index0) + " " + text(t);
	}

	public static String loreInsert(int index0, String t) {
		return root() + " lore insert " + line(index0) + " " + text(t);
	}

	public static String loreRemove(int index0) {
		return root() + " lore remove " + line(index0);
	}

	public static String loreReset() {
		return root() + " lore reset";
	}

	public static String loreCopy() {
		return root() + " lore copy";
	}

	public static String loreCopyBook() {
		return root() + " lore copybook";
	}

	public static String loreCopyFile(String path) {
		return root() + " lore copyfile " + path.trim();
	}

	public static String lorePaste() {
		return root() + " lore paste";
	}

	public static String loreReplace(String from, String to) {
		return root() + " lore replace " + Fmt.forSending(from) + " " + Fmt.forSending(to);
	}

	public static String help() {
		return root() + " help";
	}

	public static String model(String model) {
		if (model == null || model.isBlank()) return modelClear();
		return Config.get().modelCommand.replace("{model}", model.trim());
	}

	public static String modelClear() {
		String c = Config.get().modelClearCommand.trim();
		return c.startsWith("/") ? c.substring(1) : c;
	}

	// ------------------------------------------------------------------ held item

	public static ItemStack held() {
		Minecraft mc = Minecraft.getInstance();
		return mc.player == null ? ItemStack.EMPTY : mc.player.getMainHandItem();
	}

	public static String nameOf(ItemStack s) {
		Component c = s.getCustomName();
		return c == null ? "" : Fmt.toLegacy(c);
	}

	public static List<String> loreOf(ItemStack s) {
		List<String> out = new ArrayList<>();
		ItemLore lore = s.get(DataComponents.LORE);
		if (lore != null) for (Component c : lore.lines()) out.add(Fmt.toLegacy(c));
		return out;
	}

	public static String modelOf(ItemStack s) {
		CustomModelData d = s.get(DataComponents.CUSTOM_MODEL_DATA);
		return d == null || d.strings().isEmpty() ? "" : d.strings().getFirst();
	}

	// ------------------------------------------------------------------ plans

	/**
	 * Commands that turn the current lore into {@code want}, as few as possible. An edit-distance
	 * table over whole lines picks, line by line, keep / set / insert / remove, so a line added in
	 * the middle costs one insert instead of rewriting everything below it. When "reset and add
	 * everything" is shorter, that is used instead.
	 */
	public static List<String> lorePlan(List<String> cur, List<String> want) {
		List<String> full = new ArrayList<>();
		if (!cur.isEmpty()) full.add(loreReset());
		for (String l : want) full.add(loreAdd(l));
		if (want.isEmpty()) return cur.isEmpty() ? List.of() : List.of(loreReset());

		int n = cur.size(), m = want.size();
		boolean[][] eq = new boolean[n][m];
		for (int i = 0; i < n; i++) for (int j = 0; j < m; j++) eq[i][j] = same(cur.get(i), want.get(j));
		// d[i][j] = commands to turn cur[i..] into want[j..]
		int[][] d = new int[n + 1][m + 1];
		for (int i = n; i >= 0; i--) {
			for (int j = m; j >= 0; j--) {
				if (i == n) d[i][j] = m - j;
				else if (j == m) d[i][j] = n - i;
				else {
					int best = eq[i][j] ? d[i + 1][j + 1] : 1 + d[i + 1][j + 1];
					best = Math.min(best, 1 + d[i + 1][j]); // remove cur[i]
					best = Math.min(best, 1 + d[i][j + 1]); // insert want[j]
					d[i][j] = best;
				}
			}
		}
		List<String> diff = new ArrayList<>();
		int i = 0, j = 0, pos = 0, size = n;
		while (i < n || j < m) {
			if (i < n && j < m && eq[i][j] && d[i][j] == d[i + 1][j + 1]) {
				i++;
				j++;
				pos++;
			} else if (i < n && j < m && d[i][j] == 1 + d[i + 1][j + 1]) {
				diff.add(loreSet(pos, want.get(j)));
				i++;
				j++;
				pos++;
			} else if (j < m && d[i][j] == 1 + d[i][j + 1]) {
				// past the last line "insert" would point outside the lore: add appends there
				diff.add(pos >= size ? loreAdd(want.get(j)) : loreInsert(pos, want.get(j)));
				j++;
				pos++;
				size++;
			} else {
				diff.add(loreRemove(pos));
				i++;
				size--;
			}
		}
		return diff.size() <= full.size() ? diff : full;
	}

	/** Two code strings that look the same on the item (however the codes are written). */
	public static boolean same(String a, String b) {
		a = a == null ? "" : a;
		b = b == null ? "" : b;
		if (a.equals(b)) return true;
		return Fmt.look(Fmt.forSending(a)).equals(Fmt.look(Fmt.forSending(b)));
	}

	/**
	 * What the server's ItemEdit clipboard holds (/ie lore copy, /ie rename -copy), as far as we know.
	 * Only the mass rename fills it, and it is forgotten when that ends, so nothing else relies on it.
	 */
	public static List<String> clipLore;
	public static String clipName;

	public static void forgetClipboard() {
		clipLore = null;
		clipName = null;
	}

	/** Commands that apply a preset to an item that looks like {@code s}. */
	public static List<String> plan(Config.Preset p, ItemStack s) {
		List<String> out = new ArrayList<>();
		if (p.setName) {
			if (p.clearName) {
				if (s.getCustomName() != null) out.add(renameClear());
			} else if (!p.name.isEmpty() && !same(nameOf(s), p.name)) {
				out.add(Batch.running() && clipName != null && same(clipName, p.name) ? renamePaste() : rename(p.name));
			}
		}
		if (p.setLore) {
			List<String> cur = loreOf(s);
			List<String> direct = lorePlan(cur, p.lore);
			if (clipLore != null && !clipLore.isEmpty() && direct.size() > 1) {
				// paste the copied lore (after a reset, in case paste appends), then fix what differs
				List<String> viaPaste = new ArrayList<>();
				if (!cur.isEmpty()) viaPaste.add(loreReset());
				viaPaste.add(lorePaste());
				viaPaste.addAll(lorePlan(clipLore, p.lore));
				if (viaPaste.size() < direct.size()) direct = viaPaste;
			}
			out.addAll(direct);
		}
		if (p.setModel && !modelOf(s).equals(p.model.trim())) out.add(model(p.model));
		return out;
	}

	/** True when the item already looks like the preset result. */
	public static boolean done(Config.Preset p, ItemStack s) {
		if (p.setName) {
			if (p.clearName) {
				if (s.getCustomName() != null) return false;
			} else if (!Templates.matches(p.name, nameOf(s))) {
				return false;
			}
		}
		if (p.setLore && !Templates.loreMatches(p.lore, loreOf(s))) return false;
		if (p.setModel && !modelOf(s).equals(p.model.trim())) return false;
		return true;
	}

	/** Queues a preset for the held item. Returns how many commands were queued. */
	public static int applyToHand(Config.Preset p) {
		Templates.Prepared prep = Templates.prepare(p, held());
		List<String> cmds = prep.commands();
		if (cmds.isEmpty()) return 0;
		Templates.commit(prep, held());
		return Target.applyHand(cmds, p.title);
	}

	/** Sends a command for the editor's target item (any inventory slot, see {@link Target}). */
	public static void send(String cmd) {
		Target.apply(cmd);
	}
}
