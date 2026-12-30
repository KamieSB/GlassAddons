package dev.glassaddons.client;

import com.mojang.blaze3d.platform.NativeImage;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Stream;
import javax.imageio.ImageIO;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;

/**
 * Your own pictures instead of the rank letters (D, C, B, A, S, ...) on the combo, style and hardstone meters: folders
 * in config/glassaddons/iconpacks with rank_s.png, combo_pristine.png, style_tasss.png, ... Example packs are put there
 * the first time. Pictures are shrunk to the exact size they're shown at, so they stay sharp.
 */
public final class CustomIcons {
	private CustomIcons() {}

	public static final Path DIR = FabricLoader.getInstance().getConfigDir().resolve("glassaddons").resolve("iconpacks");
	private static final int MAX_SIDE = 4096;

	private static final String[] SHARED = {"d", "c", "b", "a", "s", "ss", "sss"};
	/** Every picture name a pack can use. */
	public static final List<String> NAMES = buildNames();

	private static List<String> buildNames() {
		List<String> n = new ArrayList<>();
		for (String r : SHARED) n.add("rank_" + r);
		for (String r : SHARED) n.add("combo_" + r);
		n.add("combo_pristine");
		for (String r : SHARED) if (!r.equals("sss")) n.add("style_" + r);
		n.add("style_tasss");
		for (String r : SHARED) n.add("powder_" + r);
		n.add("chest");
		return List.copyOf(n);
	}

	public record Pack(String name, Map<String, Path> files, List<String> unknown) {}

	/** A picture on the graphics card at one size. */
	private record Icon(Identifier id, int w, int h) {}

	private static volatile List<Pack> packs = List.of();
	private static final Map<Path, BufferedImage> IMAGES = new HashMap<>();
	private static final Map<Path, String> ERRORS = new HashMap<>();
	private static final Map<String, Icon> ICONS = new HashMap<>();
	private static int nextId;
	private static int drawn;

	// ---------------------------------------------------------------- packs

	public static void reload() {
		try {
			Files.createDirectories(DIR);
			Path readme = DIR.resolve("README.txt");
			if (!Files.exists(readme)) {
				// First time: put the examples there (delete them and they stay deleted).
				copyExamples();
				Files.writeString(readme, readme());
			}
		} catch (IOException e) {
			GlassAddonsClient.LOGGER.warn("Could not create {}", DIR, e);
		}
		List<Pack> found = new ArrayList<>();
		try (Stream<Path> dirs = Files.list(DIR)) {
			for (Path d : dirs.filter(Files::isDirectory)
					.sorted(Comparator.comparing(p -> p.getFileName().toString().toLowerCase(Locale.ROOT))).toList()) {
				Pack p = scan(d);
				if (!p.files().isEmpty() || !p.unknown().isEmpty()) found.add(p);
			}
		} catch (IOException e) {
			GlassAddonsClient.LOGGER.warn("Could not read {}", DIR, e);
		}
		packs = List.copyOf(found);
		IMAGES.clear();
		ERRORS.clear();
		dropIcons();
	}

	/** Copies the example packs out of the mod's jar (files that are already there stay as they are). */
	public static void copyExamples() throws IOException {
		Path src = FabricLoader.getInstance().getModContainer("glassaddons").flatMap(m -> m.findPath("glassaddons_examples/iconpacks")).orElse(null);
		if (src == null) return;
		try (Stream<Path> files = Files.walk(src)) {
			for (Path f : files.filter(Files::isRegularFile).toList()) {
				Path to = DIR.resolve(src.relativize(f).toString());
				if (Files.exists(to)) continue;
				Files.createDirectories(to.getParent());
				Files.write(to, Files.readAllBytes(f));
			}
		}
	}

	private static Pack scan(Path dir) throws IOException {
		Map<String, Path> files = new LinkedHashMap<>();
		List<String> unknown = new ArrayList<>();
		try (Stream<Path> list = Files.list(dir)) {
			for (Path f : list.filter(Files::isRegularFile).sorted().toList()) {
				String file = f.getFileName().toString();
				int dot = file.lastIndexOf('.');
				if (dot <= 0) continue;
				String base = file.substring(0, dot).toLowerCase(Locale.ROOT).trim();
				if (NAMES.contains(base) && List.of(CustomTextures.EXTENSIONS).contains(file.substring(dot + 1).toLowerCase(Locale.ROOT))) {
					files.putIfAbsent(base, f);
				} else if (!file.equalsIgnoreCase("readme.txt")) {
					unknown.add(file);
				}
			}
		}
		return new Pack(dir.getFileName().toString(), files, unknown);
	}

	public static List<Pack> packs() {
		return packs;
	}

	public static String[] names() {
		return packs.stream().map(Pack::name).toArray(String[]::new);
	}

	public static Pack find(String name) {
		if (name == null || name.isEmpty()) return null;
		for (Pack p : packs) if (p.name().equals(name)) return p;
		return null;
	}

	public static String error(Path file) {
		return ERRORS.get(file);
	}

	// ---------------------------------------------------------------- pictures

	private static void dropIcons() {
		if (ICONS.isEmpty()) return;
		var textures = Minecraft.getInstance().getTextureManager();
		for (Icon i : ICONS.values()) textures.release(i.id());
		ICONS.clear();
	}

	/** Reads a picture and cuts off its empty borders. */
	private static BufferedImage load(Path f) throws IOException {
		if (Files.size(f) > 32L * 1024 * 1024) throw new IOException("file is too big (over 32 MB)");
		BufferedImage img;
		try (var in = Files.newInputStream(f)) {
			img = ImageIO.read(in);
		}
		if (img == null) throw new IOException("not a picture this game can read");
		int w = img.getWidth(), h = img.getHeight();
		if (w > MAX_SIDE || h > MAX_SIDE) throw new IOException("picture is too big (over " + MAX_SIDE + " pixels)");
		int x0 = w, y0 = h, x1 = -1, y1 = -1;
		for (int y = 0; y < h; y++) {
			for (int x = 0; x < w; x++) {
				if ((img.getRGB(x, y) >>> 24) < 8) continue;
				x0 = Math.min(x0, x);
				x1 = Math.max(x1, x);
				y0 = Math.min(y0, y);
				y1 = Math.max(y1, y);
			}
		}
		if (x1 < 0) throw new IOException("picture is empty (fully see-through)");
		return img.getSubimage(x0, y0, x1 - x0 + 1, y1 - y0 + 1);
	}

	/** Shrinks to w x h by averaging the pixels under each new one. */
	private static NativeImage shrink(BufferedImage img, int w, int h) {
		NativeImage out = new NativeImage(w, h, false);
		int sw = img.getWidth(), sh = img.getHeight();
		for (int y = 0; y < h; y++) {
			double sy0 = (double) y * sh / h, sy1 = (double) (y + 1) * sh / h;
			for (int x = 0; x < w; x++) {
				double sx0 = (double) x * sw / w, sx1 = (double) (x + 1) * sw / w;
				double a = 0, r = 0, g = 0, b = 0, area = 0;
				for (int j = (int) sy0; j < Math.min(sh, Math.ceil(sy1)); j++) {
					double wy = Math.min(sy1, j + 1) - Math.max(sy0, j);
					for (int i = (int) sx0; i < Math.min(sw, Math.ceil(sx1)); i++) {
						double k = wy * (Math.min(sx1, i + 1) - Math.max(sx0, i));
						int c = img.getRGB(i, j);
						double al = (c >>> 24) * k;
						a += al;
						r += ((c >> 16) & 0xFF) * al;
						g += ((c >> 8) & 0xFF) * al;
						b += (c & 0xFF) * al;
						area += k;
					}
				}
				int c = 0;
				if (a > 0 && area > 0) {
					c = ((int) Math.round(a / area) << 24) | (channel(r / a) << 16) | (channel(g / a) << 8) | channel(b / a);
				}
				out.setPixel(x, y, c);
			}
		}
		return out;
	}

	private static int channel(double v) {
		return Math.clamp(Math.round(v), 0, 255);
	}

	/** The picture for this file at this height in real screen pixels, or null if it can't be read. */
	private static Icon icon(Path f, int pixels) {
		if (ERRORS.containsKey(f)) return null;
		try {
			BufferedImage img = IMAGES.get(f);
			if (img == null) IMAGES.put(f, img = load(f));
			int h = Math.clamp(pixels, 1, img.getHeight()); // small pixel art isn't blown up here: the game does it, crisp
			int w = Math.max(1, (int) Math.round((double) img.getWidth() * h / img.getHeight()));
			String key = f + "|" + h;
			Icon icon = ICONS.get(key);
			if (icon == null) {
				if (ICONS.size() > 200) dropIcons(); // e.g. after dragging the size around a lot
				Identifier id = Identifier.fromNamespaceAndPath("glassaddons", "icon/" + nextId++);
				NativeImage px = shrink(img, w, h);
				Minecraft.getInstance().getTextureManager().register(id, new DynamicTexture(() -> "Glass Addons icon", px));
				ICONS.put(key, icon = new Icon(id, w, h));
			}
			return icon;
		} catch (IOException | RuntimeException e) {
			ERRORS.put(f, e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
			GlassAddonsClient.LOGGER.warn("Glass Addons: could not read picture {}: {}", f, e.toString());
			return null;
		}
	}

	private static Path file(String... names) {
		Pack p = find(GlassConfig.get().iconPack);
		if (p == null) return null;
		for (String n : names) {
			Path f = p.files().get(n);
			if (f != null && !ERRORS.containsKey(f)) return f;
		}
		return null;
	}

	/**
	 * Draws the picture for a rank instead of its letter.
	 *
	 * @param meter "combo", "style" or "powder" (its own picture first, then the shared rank_ one)
	 * @param height height in GUI pixels; wide pictures get smaller so they're at most maxWidth wide
	 * @param pop size multiplier while the rank pops in (around the picture's middle)
	 * @param hudScale the meter's own size setting (so the picture is made for the size it ends up at)
	 * @return the width used, or 0 if there's no picture (draw the letter then)
	 */
	public static int draw(GuiGraphicsExtractor g, String meter, String rank, float x, float y, float height,
			float maxWidth, float pop, float hudScale, double alpha) {
		String r = rank.toLowerCase(Locale.ROOT);
		return draw(g, file(meter + "_" + r, "rank_" + r), x, y, height, maxWidth, pop, hudScale, alpha);
	}

	/** The width draw() would use (GUI pixels), 0 if there's no picture. */
	public static int width(String meter, String rank, float height, float maxWidth, float hudScale) {
		String r = rank.toLowerCase(Locale.ROOT);
		Path f = file(meter + "_" + r, "rank_" + r);
		if (f == null) return 0;
		Icon i = icon(f, (int) Math.round(height * Minecraft.getInstance().getWindow().getGuiScale() * hudScale));
		return i == null ? 0 : Math.round(Math.min(maxWidth, height * i.w() / i.h()));
	}

	/** Draws a picture that isn't a rank ("chest"); returns its width, 0 if there is none. */
	public static int drawSingle(GuiGraphicsExtractor g, String name, float x, float y, float height, float hudScale,
			double alpha) {
		return draw(g, file(name), x, y, height, height * 2, 1, hudScale, alpha);
	}

	private static int draw(GuiGraphicsExtractor g, Path f, float x, float y, float height, float maxWidth, float pop,
			float hudScale, double alpha) {
		if (f == null) return 0;
		double real = Minecraft.getInstance().getWindow().getGuiScale() * hudScale;
		Icon i = icon(f, (int) Math.round(height * real));
		if (i == null) return 0;
		float h = height, w = height * i.w() / i.h();
		if (w > maxWidth) {
			h *= maxWidth / w;
			w = maxWidth;
			i = icon(f, (int) Math.round(h * real));
			if (i == null) return 0;
		}
		int a = (int) (255 * Math.clamp(alpha, 0, 1));
		drawn++;
		g.pose().pushMatrix();
		g.pose().translate(x + w / 2, y + height / 2);
		g.pose().scale(w * pop / i.w(), h * pop / i.h());
		g.pose().translate(-i.w() / 2f, -i.h() / 2f);
		g.blit(RenderPipelines.GUI_TEXTURED, i.id(), 0, 0, 0f, 0f, i.w(), i.h(), i.w(), i.h(), i.w(), i.h(),
				(a << 24) | 0xFFFFFF);
		g.pose().popMatrix();
		return Math.round(w);
	}

	/** For tests: pictures drawn so far. */
	public static int drawn() {
		return drawn;
	}

	public static String readme() {
		return """
				Glass Addons - custom rank icons
				================================

				Swap the rank letters (D, C, B, A, S, ...) on the combo, style and hardstone meters for your own pictures.

				1. Make a folder in here. Its name is the pack's name. The "Example" folders show how it's done.
				2. Put .png pictures in it (see the names below). Best with a see-through background.
				3. In the Glass Addons menu, Packs tab: press "Reload packs" and pick it under Icons.

				File names:
				  rank_d  rank_c  rank_b  rank_a  rank_s  rank_ss  rank_sss    used on every meter
				  combo_d ... combo_sss  combo_pristine                         only the gemstone combo
				  style_d ... style_ss  style_tasss                             only the style meter
				  powder_d ... powder_sss                                       only the hardstone combo
				  chest                                                         treasure chests on the hardstone combo

				A meter's own picture wins over the shared rank_ one. Ranks without a picture keep their letter.
				Any size works (128 to 512 pixels looks sharp); empty borders are cut off. Small pixel art stays crisp.
				""";
	}
}
