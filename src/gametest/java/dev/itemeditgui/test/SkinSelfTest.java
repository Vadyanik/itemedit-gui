package dev.itemeditgui.test;

import com.mojang.blaze3d.platform.NativeImage;
import dev.itemeditgui.Config;
import dev.itemeditgui.art.PixelArt;
import dev.itemeditgui.gui.EditorScreen;
import dev.itemeditgui.gui.pages.ArtPage;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.TitleScreen;

import java.io.File;
import java.util.List;

/**
 * Dev check in a normal client: with -Ditemeditgui.selftest=nick it downloads that skin, shows the
 * pixel-art tab for each head mode, saves a screenshot of each and the art pixels scaled up
 * (with and without the second layer), then closes the game.
 */
public class SkinSelfTest implements ClientModInitializer {
	private static final String NICK = System.getProperty("itemeditgui.selftest");
	private static final File OUT = new File(System.getProperty("itemeditgui.selftestDir", "selftest"));
	private static final List<PixelArt.Source> MODES = List.of(PixelArt.Source.FACE, PixelArt.Source.FACE_FLAT, PixelArt.Source.BUST, PixelArt.Source.BODY);

	private int ticks, step = -1, wait;
	private PixelArt.Picture skin;
	private String error;

	@Override
	public void onInitializeClient() {
		if (NICK == null || NICK.isBlank() || NICK.equals("canvas") || NICK.equals("route") || NICK.equals("image")) return;
		OUT.mkdirs();
		ClientTickEvents.END_CLIENT_TICK.register(this::tick);
	}

	private void tick(Minecraft mc) {
		ticks++;
		if (step == -1) {
			if (mc.level != null || mc.gui.screen() == null || ticks < 60) return;
			step = 0;
			mc.options.guiScale().set(2);
			mc.resizeGui();
			PixelArt.loadSkin(NICK).whenComplete((p, e) -> mc.execute(() -> {
				if (e != null) error = String.valueOf(e);
				skin = p;
			}));
			return;
		}
		if (error != null) {
			System.out.println("[selftest] FAILED to load skin: " + error);
			mc.stop();
			return;
		}
		if (skin == null) return;
		if (wait > 0) {
			wait--;
			return;
		}
		if (step < MODES.size() * 2) {
			PixelArt.Source mode = MODES.get(step / 2);
			if (step % 2 == 0) {
				Config c = Config.get();
				c.lastNick = NICK;
				c.artSource = mode.name();
				c.artTransparent = "BG";
				c.artColors = "HEX";
				PixelArt.Picture pic = PixelArt.cut(skin, mode, 16);
				ArtPage.applyPicture(pic);
				saveScaled(pic, NICK + "_" + mode.name().toLowerCase() + "_pixels.png");
				System.out.println("[selftest] " + mode + " " + pic.w() + "x" + pic.h() + ", lore lines: " + ArtPage.lines().size());
				for (String l : ArtPage.lines()) System.out.println("[selftest]   " + l);
				mc.gui.setScreen(new EditorScreen(EditorScreen.Tab.ART, null));
				wait = 15;
			} else {
				String name = NICK + "_" + mode.name().toLowerCase() + "_screen.png";
				Screenshot.takeScreenshot(mc.gameRenderer.mainRenderTarget(), img -> {
					try (img) {
						img.writeToFile(new File(OUT, name));
						System.out.println("[selftest] saved " + name);
					} catch (Exception ex) {
						System.out.println("[selftest] screenshot failed " + ex);
					}
				});
				wait = 5;
			}
			step++;
			return;
		}
		if (step == MODES.size() * 2) {
			step++;
			wait = 20;
			return;
		}
		System.out.println("[selftest] DONE");
		mc.stop();
	}

	/** The art itself, 24× bigger, transparent pixels as a checkerboard. */
	private static void saveScaled(PixelArt.Picture p, String name) {
		int k = 24;
		try (NativeImage img = new NativeImage(p.w() * k, p.h() * k, false)) {
			for (int y = 0; y < p.h() * k; y++) {
				for (int x = 0; x < p.w() * k; x++) {
					int c = p.px()[y / k][x / k];
					if ((c >>> 24) == 0) c = ((x / 12 + y / 12) & 1) == 0 ? 0xFF3A3346 : 0xFF2A2433;
					img.setPixel(x, y, 0xFF000000 | c);
				}
			}
			img.writeToFile(new File(OUT, name));
		} catch (Exception e) {
			System.out.println("[selftest] save failed " + e);
		}
	}
}
