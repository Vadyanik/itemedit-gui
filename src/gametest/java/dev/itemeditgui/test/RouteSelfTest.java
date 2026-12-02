package dev.itemeditgui.test;

import dev.itemeditgui.Ie;
import dev.itemeditgui.Route;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;

import java.util.ArrayList;
import java.util.List;

/** -Ditemeditgui.selftest=route: checks the route planner without a world. */
public class RouteSelfTest implements ClientModInitializer {
	private int ticks;

	@Override
	public void onInitializeClient() {
		if (!"route".equals(System.getProperty("itemeditgui.selftest"))) return;
		ClientTickEvents.END_CLIENT_TICK.register(this::tick);
	}

	private static void check(String what, List<String> cur, List<String> want) {
		List<String> cmds = Ie.lorePlan(cur, want);
		Route.Plan p = Route.optimize(cmds, cur, -1);
		System.out.println("[routetest] " + what + ": direct " + cmds.size() + " -> " + p.commands().size() + " pasted=" + p.pasted());
		for (String c : p.commands()) System.out.println("[routetest]    /" + c);
		List<String> sim = invokeSim(cur, p.commands());
		boolean ok = sim != null && sim.size() == want.size();
		if (ok) for (int i = 0; i < want.size(); i++) ok &= Ie.same(sim.get(i), want.get(i));
		System.out.println("[routetest]    result " + (ok ? "OK" : "WRONG " + sim));
	}

	@SuppressWarnings("unchecked")
	private static List<String> invokeSim(List<String> cur, List<String> cmds) {
		try {
			var m = Route.class.getDeclaredMethod("simulate", List.class, List.class);
			m.setAccessible(true);
			return (List<String>) m.invoke(null, cur, cmds);
		} catch (Exception e) {
			return null;
		}
	}

	private void tick(Minecraft mc) {
		if (++ticks < 40) return;
		List<String> want = new ArrayList<>();
		for (int i = 0; i < 9; i++) want.add("&#FF" + i + "0AA Строка номер " + i);
		Ie.forgetClipboard();
		check("no clipboard, empty item", List.of(), want);
		Ie.clipLore = new ArrayList<>(want);
		check("same lore in clipboard, empty item", List.of(), want);
		check("same lore in clipboard, item has 3 other lines", List.of("&7a", "&7b", "&7c"), want);
		List<String> similar = new ArrayList<>(want);
		similar.set(4, "&cДругая строка");
		Ie.clipLore = similar;
		check("similar lore in clipboard (1 line differs)", List.of(), want);
		check("item already almost right (no clipboard win)", new ArrayList<>(want.subList(0, 8)), want);
		System.out.println("[routetest] DONE");
		mc.stop();
	}
}
