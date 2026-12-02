package dev.itemeditgui.test;

import com.mojang.blaze3d.platform.NativeImage;
import dev.itemeditgui.Config;
import dev.itemeditgui.Ie;
import dev.itemeditgui.gui.EditorScreen;
import dev.itemeditgui.gui.pages.ImagePage;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import org.lwjgl.stb.STBImageWrite;
import org.lwjgl.system.MemoryUtil;

import java.io.File;
import java.nio.ByteBuffer;
import java.util.List;
import java.util.function.Consumer;

/**
 * -Ditemeditgui.selftest=image: makes test pictures (a JPG "photo", a PNG on a white background,
 * an upscaled pixel art), opens each in the "Картинка" tab with different settings, prints the
 * result (size, lines, longest command) and saves screenshots.
 */
public class ImageSelfTest implements ClientModInitializer {
	private static final File OUT = new File(System.getProperty("itemeditgui.selftestDir", "selftest"));
	private int ticks, step = -1, wait;

	private record Case(String name, String file, Consumer<Config> setup) {
	}

	private static final List<Case> CASES = List.of(
		new Case("photo_auto", "photo.jpg", c -> {
		}),
		new Case("photo_vanilla_floyd", "photo.jpg", c -> {
			c.imgPalette = "VANILLA";
			c.imgDither = "FLOYD";
		}),
		new Case("photo_8colors_bayer", "photo.jpg", c -> {
			c.imgPalette = "LIMITED";
			c.imgColors = 8;
			c.imgDither = "BAYER";
		}),
		new Case("photo_wide_fit", "photo.jpg", c -> {
			c.imgWidth = 60;
			c.imgHeight = 0;
		}),
		new Case("heart_removebg", "heart.png", c -> c.imgRemoveBg = true),
		new Case("pixelart_x12", "pixel.png", c -> {
		}),
		new Case("photo_gray_fill", "photo.jpg", c -> {
			c.imgPalette = "GRAY";
			c.imgColors = 6;
			c.imgHeight = 10;
			c.imgFit = "FILL";
		})
	);

	@Override
	public void onInitializeClient() {
		if (!"image".equals(System.getProperty("itemeditgui.selftest"))) return;
		OUT.mkdirs();
		ClientTickEvents.END_CLIENT_TICK.register(this::tick);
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
				makePictures();
				Config.get().maxLoreLines = 0;
				Config.get().imgMaxLines = 32;
				mc.gui.setScreen(new EditorScreen(EditorScreen.Tab.IMAGE, null));
				shot(mc, "image_empty.png");
				step = 0;
				wait = 10;
				return;
			}
			int i = step / 2;
			if (i >= CASES.size()) {
				System.out.println("[selftest] DONE");
				mc.stop();
				return;
			}
			Case cs = CASES.get(i);
			if (step % 2 == 0) {
				Config c = Config.get();
				Config d = new Config();
				c.imgPalette = d.imgPalette;
				c.imgColors = d.imgColors;
				c.imgDither = d.imgDither;
				c.imgRemoveBg = false;
				c.imgFit = d.imgFit;
				c.artTransparent = "SPACE";
				ImagePage.loadFile(new File(OUT, cs.file()).toPath());
				step++;
				wait = 40; // loading runs in the background, then the defaults are applied
				pending = cs;
				return;
			}
			if (pending != null) {
				pending.setup().accept(Config.get());
				pending = null;
				mc.gui.setScreen(new EditorScreen(EditorScreen.Tab.IMAGE, null));
				wait = 10;
				return;
			}
			List<String> lines = ImagePage.lines();
			int max = 0;
			for (String l : lines) max = Math.max(max, ("/" + Ie.loreInsert(998, l)).length());
			Config c = Config.get();
			System.out.println("[selftest] " + cs.name() + ": width " + c.imgWidth + " height " + c.imgHeight + ", lines " + lines.size() + ", longest command " + max);
			shot(mc, "image_" + cs.name() + ".png");
			step++;
			wait = 5;
		} catch (Throwable t) {
			t.printStackTrace();
			System.out.println("[selftest] FAILED " + t);
			mc.stop();
		}
	}

	private Case pending;

	private void shot(Minecraft mc, String name) {
		Screenshot.takeScreenshot(mc.gameRenderer.mainRenderTarget(), img -> {
			try (img) {
				img.writeToFile(new File(OUT, name));
				System.out.println("[selftest] saved " + name);
			} catch (Exception ignored) {
			}
		});
	}

	private static void makePictures() throws Exception {
		// "photo": sky gradient, sun, hills, a tree; JPEG so the STB decoder is used
		int w = 900, h = 600;
		ByteBuffer rgb = MemoryUtil.memAlloc(w * h * 3);
		for (int y = 0; y < h; y++) {
			for (int x = 0; x < w; x++) {
				float t = y / (float) h;
				int r = (int) (60 + 120 * t), g = (int) (120 + 90 * t), b = (int) (230 - 40 * t);
				double ds = Math.hypot(x - 680, y - 150);
				if (ds < 70) {
					r = 255;
					g = 220;
					b = 80;
				} else if (ds < 90) {
					r = (r + 255) / 2;
					g = (g + 220) / 2;
					b = (b + 120) / 2;
				}
				double hill = 380 + 60 * Math.sin(x / 140.0) + 25 * Math.sin(x / 37.0);
				if (y > hill) {
					r = 40 + (int) (30 * Math.sin(x / 11.0));
					g = 140 + (int) (40 * ((y - hill) / 200));
					b = 50;
				}
				if (Math.abs(x - 250) < 14 && y > 260 && y < 420) {
					r = 110;
					g = 70;
					b = 30;
				}
				if (Math.hypot(x - 250, y - 240) < 75) {
					r = 30;
					g = 110 + (int) (30 * Math.sin(x / 7.0 + y / 9.0));
					b = 40;
				}
				int i = (y * w + x) * 3;
				rgb.put(i, (byte) r).put(i + 1, (byte) g).put(i + 2, (byte) b);
			}
		}
		STBImageWrite.stbi_write_jpg(new File(OUT, "photo.jpg").getAbsolutePath(), w, h, 3, rgb, 90);
		MemoryUtil.memFree(rgb);

		// red heart on a white background
		try (NativeImage img = new NativeImage(400, 360, false)) {
			for (int y = 0; y < 360; y++) {
				for (int x = 0; x < 400; x++) {
					double X = (x - 200) / 150.0, Y = -(y - 170) / 150.0;
					double v = Math.pow(X * X + Y * Y - 1, 3) - X * X * Y * Y * Y;
					img.setPixel(x, y, v <= 0 ? (y < 120 && x < 170 ? 0xFFFF8080 : 0xFFE02030) : 0xFFFFFFFF);
				}
			}
			img.writeToFile(new File(OUT, "heart.png"));
		}

		// 16×16 pixel art scaled ×12
		int[] pal = {0, 0xFF3B2A1A, 0xFFE0B080, 0xFF2050C0, 0xFFFFFFFF};
		String[] art = {
			"0000011111100000", "0000111111110000", "0001222222221000", "0001242222421000",
			"0001232222321000", "0001222222221000", "0000122112210000", "0000012222100000",
			"0000333333330000", "0003333333333000", "0023333333333200", "0022333333332200",
			"0000333333330000", "0000330000330000", "0000110000110000", "0001110000111000"};
		try (NativeImage img = new NativeImage(16 * 12, 16 * 12, false)) {
			for (int y = 0; y < 16 * 12; y++) {
				for (int x = 0; x < 16 * 12; x++) img.setPixel(x, y, pal[art[y / 12].charAt(x / 12) - '0']);
			}
			img.writeToFile(new File(OUT, "pixel.png"));
		}
	}
}
