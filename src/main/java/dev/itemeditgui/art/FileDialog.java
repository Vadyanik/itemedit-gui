package dev.itemeditgui.art;

import dev.itemeditgui.ItemEditGui;
import net.minecraft.client.Minecraft;
import org.lwjgl.sdl.SDLDialog;
import org.lwjgl.sdl.SDLError;
import org.lwjgl.sdl.SDL_DialogFileCallback;
import org.lwjgl.sdl.SDL_DialogFileFilter;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.function.Consumer;

/** The system "open file" window (SDL3, the same library the game window uses). */
public final class FileDialog {
	private FileDialog() {
	}

	private static boolean open;

	public static boolean isOpen() {
		return open;
	}

	/**
	 * Shows the dialog. {@code onPick} gets the chosen file on the game thread, {@code onError} a
	 * message when the dialog could not be shown; cancelling calls neither.
	 */
	public static void openImage(Path start, Consumer<Path> onPick, Consumer<String> onError) {
		if (open) return;
		ByteBuffer name = MemoryUtil.memUTF8("Картинки");
		ByteBuffer pattern = MemoryUtil.memUTF8("png;jpg;jpeg;bmp;gif;tga;psd");
		ByteBuffer allName = MemoryUtil.memUTF8("Все файлы");
		ByteBuffer allPattern = MemoryUtil.memUTF8("*");
		SDL_DialogFileFilter.Buffer filters = SDL_DialogFileFilter.calloc(2);
		filters.get(0).name(name).pattern(pattern);
		filters.get(1).name(allName).pattern(allPattern);
		String loc = null;
		if (start != null) {
			Path dir = Files.isDirectory(start) ? start : start.getParent();
			if (dir != null && Files.isDirectory(dir)) loc = dir.toAbsolutePath() + java.io.File.separator;
		}
		ByteBuffer location = loc != null ? MemoryUtil.memUTF8(loc) : null;
		SDL_DialogFileCallback[] self = new SDL_DialogFileCallback[1];
		Runnable free = () -> {
			open = false;
			if (self[0] != null) self[0].free();
			filters.free();
			MemoryUtil.memFree(name);
			MemoryUtil.memFree(pattern);
			MemoryUtil.memFree(allName);
			MemoryUtil.memFree(allPattern);
			if (location != null) MemoryUtil.memFree(location);
		};
		self[0] = SDL_DialogFileCallback.create((userdata, filelist, filter) -> {
			String path = null, err = null;
			if (filelist == 0) err = SDLError.SDL_GetError();
			else {
				long first = MemoryUtil.memGetAddress(filelist);
				if (first != 0) path = MemoryUtil.memUTF8(first);
			}
			String p = path, e = err;
			Minecraft.getInstance().execute(() -> {
				free.run();
				if (p != null) onPick.accept(Path.of(p));
				else if (e != null) onError.accept(e.isBlank() ? "системное окно выбора файла недоступно" : e);
			});
		});
		try {
			open = true;
			long window = Minecraft.getInstance().getWindow().handle();
			SDLDialog.SDL_ShowOpenFileDialog(self[0], 0, window, filters, location, false);
		} catch (Throwable t) {
			ItemEditGui.LOGGER.warn("File dialog failed", t);
			free.run();
			onError.accept("системное окно выбора файла недоступно: " + t.getMessage());
		}
	}
}
