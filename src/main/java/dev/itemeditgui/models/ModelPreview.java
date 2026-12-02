package dev.itemeditgui.models;

import com.mojang.blaze3d.platform.Lighting;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.render.pip.PictureInPictureRenderer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.renderer.state.gui.pip.PictureInPictureRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import org.jspecify.annotations.Nullable;

/** A rotatable 3D view of an item model, drawn into its own texture like the vanilla player skin preview. */
public final class ModelPreview {
	private ModelPreview() {
	}

	public record State(ItemStackRenderState item, float rotX, float rotY, float zoom,
						int x0, int y0, int x1, int y1, float scale,
						@Nullable ScreenRectangle scissorArea, @Nullable ScreenRectangle bounds) implements PictureInPictureRenderState {
	}

	/** Model of the stack as it would be displayed with no transform (the raw model, centered later). */
	public static ItemStackRenderState resolve(ItemStack stack, ItemStackRenderState reuse) {
		Minecraft mc = Minecraft.getInstance();
		mc.getItemModelResolver().updateForTopItem(reuse, stack, ItemDisplayContext.NONE, mc.level, null, 0);
		return reuse;
	}

	public static void draw(GuiGraphicsExtractor g, ItemStackRenderState item, float rotX, float rotY, float zoom, int x0, int y0, int x1, int y1) {
		if (item.isEmpty()) return;
		float scale = Math.min(x1 - x0, y1 - y0) * 0.62f * zoom;
		g.guiRenderState.addPicturesInPictureState(new State(item, rotX, rotY, zoom, x0, y0, x1, y1, scale,
			g.scissorStack.peek(), PictureInPictureRenderState.getBounds(x0, y0, x1, y1, g.scissorStack.peek())));
	}

	public static final class Renderer extends PictureInPictureRenderer<State> {
		@Override
		public Class<State> getRenderStateClass() {
			return State.class;
		}

		@Override
		protected void renderToTexture(State s, PoseStack pose, SubmitNodeCollector out) {
			pose.scale(1f, -1f, -1f);
			pose.rotateDegrees(Axis.XP, s.rotX());
			pose.rotateDegrees(Axis.YP, s.rotY());
			AABB box = s.item().getModelBoundingBox();
			double size = Math.max(box.getXsize(), Math.max(box.getYsize(), box.getZsize()));
			float k = size > 1e-4 ? (float) (1.0 / size) : 1f;
			pose.scale(k, k, k);
			pose.translate(-(box.minX + box.maxX) / 2, -(box.minY + box.maxY) / 2, -(box.minZ + box.maxZ) / 2);
			Minecraft.getInstance().gameRenderer.lighting().setupFor(Lighting.Entry.ITEMS_3D);
			s.item().submit(pose, out, 15728880, OverlayTexture.NO_OVERLAY, 0);
		}

		@Override
		protected float getTranslateY(int height, int guiScale) {
			return height / 2f;
		}

		@Override
		protected String getTextureLabel() {
			return "itemeditgui model preview";
		}
	}
}
