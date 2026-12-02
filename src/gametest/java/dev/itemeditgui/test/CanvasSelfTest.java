package dev.itemeditgui.test;

import dev.itemeditgui.Config;
import dev.itemeditgui.gui.EditorScreen;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.MouseButtonInfo;

import java.io.File;

/** -Ditemeditgui.selftest=canvas: opens the pixel-art tab and clicks/drags on the canvas like a player. */
public class CanvasSelfTest implements ClientModInitializer {
	private static final File OUT = new File(System.getProperty("itemeditgui.selftestDir", "selftest"));
	private int ticks, step = -1, wait;

	@Override
	public void onInitializeClient() {
		if (!"canvas".equals(System.getProperty("itemeditgui.selftest"))) return;
		OUT.mkdirs();
		ClientTickEvents.END_CLIENT_TICK.register(this::tick);
	}

	private static int field(Object o, String name) throws Exception {
		var f = o.getClass().getDeclaredField(name);
		f.setAccessible(true);
		return f.getInt(o);
	}

	private void shot(Minecraft mc, String name) {
		Screenshot.takeScreenshot(mc.gameRenderer.mainRenderTarget(), img -> {
			try (img) {
				img.writeToFile(new File(OUT, name));
			} catch (Exception ignored) {
			}
		});
	}

	private void tick(Minecraft mc) {
		ticks++;
		if (wait > 0) {
			wait--;
			return;
		}
		try {
			if (step == -1) {
				if (mc.level != null || mc.gui.screen() == null || ticks < 200) return;
				mc.options.guiScale().set(2);
				mc.resizeGui();
				java.util.Arrays.fill(Config.get().canvas, 0);
				Config.get().canvasW = 8;
				Config.get().canvasH = 8;
				Config.get().brushColor = 0xFFFF0000;
				mc.gui.setScreen(new EditorScreen(EditorScreen.Tab.ART, null));
				step = 0;
				wait = 10;
				return;
			}
			EditorScreen s = (EditorScreen) mc.gui.screen();
			var pf = EditorScreen.class.getDeclaredMethod("page");
			pf.setAccessible(true);
			Object page = pf.invoke(s);
			int gx = field(page, "gx"), gy = field(page, "gy"), cell = field(page, "cell");
			if (step == 0) {
				System.out.println("[canvastest] page=" + page.getClass().getSimpleName() + " gx=" + gx + " gy=" + gy + " cell=" + cell);
				double cx = gx + cell * 1.5, cy = gy + cell * 1.5;
				var info = new MouseButtonInfo(com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_LEFT, 0);
				boolean r = s.mouseClicked(new MouseButtonEvent(cx, cy, info), false);
				System.out.println("[canvastest] click handled=" + r + " focused=" + s.getFocused() + " childAt=" + s.getChildAt(cx, cy));
				s.mouseDragged(new MouseButtonEvent(cx + cell * 3, cy, info), cell * 3, 0);
				s.mouseReleased(new MouseButtonEvent(cx + cell * 3, cy, info));
				int painted = 0;
				for (int v : Config.get().canvas) if ((v >>> 24) != 0) painted++;
				System.out.println("[canvastest] painted pixels=" + painted);
				step = 1;
				wait = 5;
				return;
			}
			if (step == 1) {
				shot(mc, "canvas.png");
				step = 2;
				wait = 10;
				return;
			}
			System.out.println("[canvastest] DONE");
			mc.stop();
		} catch (Exception e) {
			System.out.println("[canvastest] FAILED " + e);
			e.printStackTrace(System.out);
			mc.stop();
		}
	}
}
