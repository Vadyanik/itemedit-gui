package dev.itemeditgui;

import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.function.BooleanSupplier;

/**
 * Sends commands one after another without getting kicked for spam. Spigot and Paper add 20 to a
 * counter for every command, take 1 away every tick and kick at 200; the queue keeps its own copy
 * of that counter below {@link Config#spamThreshold}, so short bursts go out at once and long runs
 * settle at about one command per second.
 *
 * <p>Besides commands the queue holds actions (inventory clicks) and waits (for the server to change
 * the item), so a batch job is just a list of steps.
 */
public final class CommandQueue {
	private CommandQueue() {
	}

	public interface Step {
		/** Returns true when the step is finished and the next one may run. */
		boolean run(Minecraft mc);
	}

	private static final Deque<Step> STEPS = new ArrayDeque<>();
	private static double spam;
	private static long lastSend;
	private static int totalCommands;
	private static int sentCommands;
	private static String label = "";
	private static Runnable onEmpty;

	public static void command(String cmd) {
		STEPS.add(commandStep(cmd));
	}

	/** A step that sends one command (counted in the progress as soon as it is created). */
	public static Step commandStep(String cmd) {
		String c = cmd.startsWith("/") ? cmd.substring(1) : cmd;
		totalCommands++;
		return new Step() {
			@Override
			public boolean run(Minecraft mc) {
				Config cfg = Config.get();
				long now = System.currentTimeMillis();
				if (now - lastSend < cfg.minDelayMs) return false;
				if (cfg.antiSpam && spam + 20 > cfg.spamThreshold) return false;
				if (mc.getConnection() == null) {
					clear();
					return false;
				}
				mc.getConnection().sendCommand(c);
				spam += 20;
				lastSend = now;
				sentCommands++;
				return true;
			}

			@Override
			public String toString() {
				return "/" + c;
			}
		};
	}

	/** Puts steps in front of everything else (used by a running step to expand itself). */
	public static void insertFront(java.util.List<Step> steps) {
		for (int i = steps.size() - 1; i >= 0; i--) STEPS.addFirst(steps.get(i));
	}

	public static Step waitStep(BooleanSupplier cond, long timeoutMs, java.util.function.Consumer<Boolean> result) {
		long[] start = {-1};
		return mc -> {
			long now = System.currentTimeMillis();
			if (start[0] < 0) start[0] = now;
			if (cond.getAsBoolean()) {
				if (result != null) result.accept(true);
				return true;
			}
			if (now - start[0] > timeoutMs) {
				if (result != null) result.accept(false);
				return true;
			}
			return false;
		};
	}

	public static void action(Runnable r) {
		STEPS.add(mc -> {
			r.run();
			return true;
		});
	}

	/** Waits until the condition holds or the timeout passes; {@code onTimeout} runs in the latter case. */
	public static void waitFor(BooleanSupplier cond, long timeoutMs, Runnable onTimeout) {
		long[] start = {-1};
		STEPS.add(mc -> {
			long now = System.currentTimeMillis();
			if (start[0] < 0) start[0] = now;
			if (cond.getAsBoolean()) return true;
			if (now - start[0] > timeoutMs) {
				if (onTimeout != null) onTimeout.run();
				return true;
			}
			return false;
		});
	}

	public static void pause(long ms) {
		waitFor(() -> false, ms, null);
	}

	public static void step(Step s) {
		STEPS.add(s);
	}

	public static void setLabel(String l) {
		label = l;
	}

	public static void onEmpty(Runnable r) {
		onEmpty = r;
	}

	public static void tick(Minecraft mc) {
		if (spam > 0) spam = Math.max(0, spam - 1);
		int guard = 0;
		while (!STEPS.isEmpty() && guard++ < 64) {
			Step s = STEPS.peekFirst();
			boolean done;
			try {
				done = s.run(mc);
			} catch (Exception e) {
				ItemEditGui.LOGGER.error("Queue step failed", e);
				done = true;
			}
			if (!done) break;
			STEPS.remove(s);
		}
		if (STEPS.isEmpty() && totalCommands > 0) {
			totalCommands = 0;
			sentCommands = 0;
			label = "";
			Runnable r = onEmpty;
			onEmpty = null;
			if (r != null) r.run();
		}
	}

	/** Drops queued commands matching the filter (actions and waits stay). Returns how many. */
	public static int removeCommands(java.util.function.Predicate<String> filter) {
		int n = 0;
		var it = STEPS.iterator();
		while (it.hasNext()) {
			Step s = it.next();
			String t = s.toString();
			if (t.startsWith("/") && filter.test(t)) {
				it.remove();
				n++;
			}
		}
		totalCommands = Math.max(sentCommands, totalCommands - n);
		return n;
	}

	/** Milliseconds since the last command went to the server. */
	public static long sinceLastSend() {
		return System.currentTimeMillis() - lastSend;
	}

	public static void clear() {
		STEPS.clear();
		totalCommands = 0;
		sentCommands = 0;
		label = "";
		onEmpty = null;
	}

	public static boolean busy() {
		return !STEPS.isEmpty();
	}

	public static int pending() {
		return totalCommands - sentCommands;
	}

	public static int sent() {
		return sentCommands;
	}

	public static int total() {
		return totalCommands;
	}

	public static String label() {
		return label;
	}

	/** Rough seconds left for {@code commands} more commands at the current spam level. */
	public static int etaSeconds(int commands) {
		Config cfg = Config.get();
		if (!cfg.antiSpam) return (int) Math.ceil(commands * cfg.minDelayMs / 1000.0);
		double burst = Math.max(0, (cfg.spamThreshold - spam) / 20.0);
		double rest = Math.max(0, commands - burst);
		// past the burst the counter allows one command per 20 ticks
		return (int) Math.ceil(Math.max(rest, commands * cfg.minDelayMs / 1000.0));
	}

	/** "45 с", "3 мин 10 с", "1 ч 05 мин". */
	public static String time(int sec) {
		if (sec < 60) return Math.max(0, sec) + " с";
		if (sec < 3600) return sec / 60 + " мин" + (sec % 60 == 0 ? "" : " " + sec % 60 + " с");
		return sec / 3600 + " ч " + String.format("%02d", sec % 3600 / 60) + " мин";
	}

	/** Time left for what is queued now (the mass rename adds its own estimate). */
	public static int etaAll() {
		return Batch.running() ? Batch.etaSeconds() : etaSeconds(pending());
	}

	public static Component status() {
		if (!busy()) return Component.empty();
		String l = label.isEmpty() ? "ItemEdit" : label;
		return Component.literal("§d" + l + " §7— команд §f" + sentCommands + "§7/§f" + totalCommands
			+ " §8(~" + time(etaAll()) + ")");
	}
}
