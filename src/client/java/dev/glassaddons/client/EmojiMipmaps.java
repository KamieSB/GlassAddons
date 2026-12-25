package dev.glassaddons.client;

import java.lang.reflect.Field;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.textures.GpuTexture;

import net.minecraft.util.ARGB;

/**
 * Smaller copies (mipmaps) of the emoji pictures, so they look clean at every size: 128 px up close, and averaged
 * down instead of skipping pixels when small. Minecraft's font code only fills in the full-size picture; this fills in
 * the rest. The glyph's picture is read from the bitmap font glyph (Minecraft's own classes aren't public here, so
 * the fields are read by name).
 */
public final class EmojiMipmaps {
	private EmojiMipmaps() {}

	/** 128 px down to 1 px. */
	public static final int LEVELS = 8;

	private static Field outer, imageData, offsetX, offsetY, width, height, image;
	private static boolean broken;
	/** Pictures given smaller copies so far (for tests). */
	public static int uploaded;

	private static Field field(Class<?> c, String name) throws NoSuchFieldException {
		Field f = c.getDeclaredField(name);
		f.setAccessible(true);
		return f;
	}

	/** {@code bitmap} is the GlyphBitmap Minecraft just uploaded at (x, y) in {@code texture} (mip level 0). */
	public static void upload(Object bitmap, int x, int y, GpuTexture texture) {
		if (broken) return;
		try {
			if (outer == null) {
				outer = field(bitmap.getClass(), "this$0");
				Class<?> glyph = outer.getType();
				imageData = field(glyph, "imageData");
				offsetX = field(glyph, "offsetX");
				offsetY = field(glyph, "offsetY");
				width = field(glyph, "width");
				height = field(glyph, "height");
				image = field(imageData.getType(), "image");
			}
			Object g = outer.get(bitmap);
			NativeImage src = (NativeImage) image.get(imageData.get(g));
			int ox = offsetX.getInt(g), oy = offsetY.getInt(g), w = width.getInt(g), h = height.getInt(g);

			// Premultiplied colors, so see-through edge pixels don't darken the average.
			float[] r = new float[w * h], gr = new float[w * h], b = new float[w * h], a = new float[w * h];
			for (int j = 0; j < h; j++) {
				for (int i = 0; i < w; i++) {
					int p = src.getPixel(ox + i, oy + j);
					float al = ARGB.alpha(p) / 255f;
					int k = j * w + i;
					a[k] = al;
					r[k] = ARGB.red(p) * al;
					gr[k] = ARGB.green(p) * al;
					b[k] = ARGB.blue(p) * al;
				}
			}
			CommandEncoder enc = RenderSystem.getDevice().createCommandEncoder();
			int levels = Math.min(LEVELS, texture.getMipLevels());
			for (int level = 1; level < levels; level++) {
				int nw = w / 2, nh = h / 2;
				if (nw < 1 || nh < 1) break;
				float[] r2 = new float[nw * nh], g2 = new float[nw * nh], b2 = new float[nw * nh], a2 = new float[nw * nh];
				for (int j = 0; j < nh; j++) {
					for (int i = 0; i < nw; i++) {
						int k = j * nw + i;
						int k00 = (2 * j) * w + 2 * i, k01 = k00 + 1, k10 = k00 + w, k11 = k10 + 1;
						r2[k] = (r[k00] + r[k01] + r[k10] + r[k11]) / 4f;
						g2[k] = (gr[k00] + gr[k01] + gr[k10] + gr[k11]) / 4f;
						b2[k] = (b[k00] + b[k01] + b[k10] + b[k11]) / 4f;
						a2[k] = (a[k00] + a[k01] + a[k10] + a[k11]) / 4f;
					}
				}
				r = r2; gr = g2; b = b2; a = a2; w = nw; h = nh;
				try (NativeImage out = new NativeImage(w, h, false)) {
					for (int j = 0; j < h; j++) {
						for (int i = 0; i < w; i++) {
							int k = j * w + i;
							float al = a[k];
							int ia = Math.round(al * 255f);
							int cr = al > 0 ? Math.min(255, Math.round(r[k] / al)) : 0;
							int cg = al > 0 ? Math.min(255, Math.round(gr[k] / al)) : 0;
							int cb = al > 0 ? Math.min(255, Math.round(b[k] / al)) : 0;
							out.setPixel(i, j, ARGB.color(ia, cr, cg, cb));
						}
					}
					enc.writeToTexture(texture, out, level, 0, x >> level, y >> level);
				}
			}
			uploaded++;
		} catch (ReflectiveOperationException | RuntimeException e) {
			// Minecraft changed: keep the full-size picture only (still smooth, just not mipmapped).
			broken = true;
			GlassAddonsClient.LOGGER.warn("Glass Addons: emoji mipmaps off ({})", e.toString());
		}
	}
}
