package dev.glassaddons.client;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FontDescription;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.Identifier;
import net.minecraft.util.ARGB;

/**
 * Contributor cosmetics: contributors' names are drawn as glass (sharp pastel letters, a color flow and a white shine
 * sweeping across), optionally followed by an emoji.
 *
 * <h2>Adding a contributor</h2>
 * Add one line to {@link #CONTRIBUTORS}:
 * <pre>
 * new Contributor("their-uuid", Look.PRISM, Emoji.DOG),
 * </pre>
 * Looks: {@code Look.PRISM} (rainbow), {@code Look.glass(0x55CCFF)} (one color of glass),
 * {@code Look.gradient(0xFF5599, 0x66CCFF, ...)} (colors flowing through the name),
 * {@code Look.solid(0x0000AA)} (one plain color, no animation).
 * Emoji: {@code Emoji.NONE} or any in {@link Emoji} (each is a picture in assets/glassaddons/textures/font/emoji).
 *
 * <p>Names are marked with the glassaddons:glass font (the normal font under another name, so it looks and measures
 * the same) and the name itself as insertion; the text renderer recolors marked letters every frame
 * (see FontPreparedTextMixin).
 */
public final class ContributorCosmetics {
	private ContributorCosmetics() {}

	/**
	 * How a contributor's name is colored. No colors = rainbow; one = glass in that color; more = they flow through.
	 * Still = one plain color, no shine or animation.
	 */
	public record Look(boolean still, boolean byPlus, int... colors) {
		public static final Look PRISM = new Look(false, false);
		/** Follows the player's Hypixel rank "+" color (see PLUS_LOOKS); black / unknown = PRISM. */
		public static final Look BY_PLUS = new Look(false, true);

		public static Look glass(int rgb) {
			return new Look(false, false, rgb);
		}

		public static Look gradient(int... rgbs) {
			return new Look(false, false, rgbs);
		}

		public static Look solid(int rgb) {
			return new Look(true, false, rgb);
		}
	}

	/** A "+" color's look, with its name (for previews). Keyed by Minecraft's color code letter of the "+". */
	public record PlusLook(String name, Look look) {}

	public static final Map<Character, PlusLook> PLUS_LOOKS = Map.ofEntries(
			Map.entry('0', new PlusLook("Clear prism", Look.PRISM)),
			Map.entry('c', new PlusLook("Bloody red-gold", Look.gradient(0xE0102A, 0xFF3B3B, 0xFFC21A))),
			Map.entry('6', new PlusLook("Gold-white", Look.gradient(0xFFB000, 0xFFDD33, 0xFFF6C8))),
			Map.entry('a', new PlusLook("Lime mint", Look.gradient(0x5CFF3A, 0xB6FF6E, 0x1EE88A))),
			Map.entry('e', new PlusLook("Honey lemon", Look.gradient(0xFFD000, 0xFFF35A, 0xFF9E00))),
			Map.entry('d', new PlusLook("Sakura", Look.gradient(0xFF4FB0, 0xFF9AD5, 0xFF2D8A))),
			Map.entry('f', new PlusLook("Pearl", Look.gradient(0xFFFDF5, 0xA8D4FF, 0xFFB8F0))),
			Map.entry('9', new PlusLook("Sky ice", Look.gradient(0x3D9BFF, 0x8FD3FF, 0x1F5CFF))),
			Map.entry('2', new PlusLook("Emerald", Look.gradient(0x00D45A, 0x3DFF8E, 0x00B874))),
			Map.entry('4', new PlusLook("Ruby wine", Look.gradient(0xE8103E, 0xFF4D7A, 0xC8003C))),
			Map.entry('3', new PlusLook("Deep sea", Look.gradient(0x00C8C8, 0x3DF5E8, 0x00A0D0))),
			Map.entry('5', new PlusLook("Amethyst", Look.gradient(0x9B30FF, 0xC77DFF, 0xE6B3FF))),
			Map.entry('8', new PlusLook("Smoke steel", Look.gradient(0xA7B8D0, 0xE2EBF8, 0x8EA0BC))),
			Map.entry('1', new PlusLook("Sapphire night", Look.gradient(0x3355FF, 0x6B85FF, 0xA3B5FF))));

	/** Hypixel's "+" colors in the Rank Color menu order (for previews). */
	public static final String PLUS_ORDER = "c6aedf924358" + "01";

	/**
	 * Emoji shown after a name. Each one is a picture (assets/glassaddons/textures/font/emoji/NAME.png, 32x32, drawn at
	 * text height). The dog is Twemoji (the emoji Discord uses), (c) Twitter, CC-BY 4.0: https://github.com/twitter/twemoji
	 */
	public enum Emoji {
		NONE(""),
		DOG("\uE000"),
		CAT("\uE001");

		/** The character drawn with the emoji font (see assets/glassaddons/font/emoji.json). */
		public final String glyph;

		Emoji(String glyph) {
			this.glyph = glyph;
		}
	}

	public record Contributor(UUID uuid, Look look, Emoji emoji) {
		public Contributor(String uuid, Look look, Emoji emoji) {
			this(UUID.fromString(uuid), look, emoji);
		}
	}

	/** Everyone with cosmetics (baked in). */
	public static final List<Contributor> CONTRIBUTORS = List.of(
			// Kamiu
			new Contributor("f1a7f542-f0fa-442b-a658-364f330d0217", Look.BY_PLUS, Emoji.DOG),
			// KiciaKotka
			new Contributor("0e05d1fe-0b67-4631-82bb-06eb2ffd3bf7", Look.glass(0xFFD23C), Emoji.CAT),
			// TYTBunBun
			new Contributor("04a7cd89-7587-41b6-8660-c2693239cbc3", Look.solid(0x0000AA), Emoji.NONE),
			// jjhenus
			new Contributor("2d094fc1-15f0-4b16-afc0-8e0f7e670d52", Look.glass(0xFF8C1A), Emoji.NONE)
	);

	/** Marker font for names: the normal font under another name. */
	public static final FontDescription GLASS_FONT =
			new FontDescription.Resource(Identifier.fromNamespaceAndPath("glassaddons", "glass"));
	/** Font with the emoji pictures. */
	public static final FontDescription EMOJI_FONT =
			new FontDescription.Resource(Identifier.fromNamespaceAndPath("glassaddons", "emoji"));

	/** Current names, learned from the game (tab list / players) or Mojang's profile lookup. */
	private static final Map<UUID, String> NAMES = new ConcurrentHashMap<>();
	/** Name -> contributor, for the renderer (rebuilt when a name changes). */
	private static volatile Map<String, Contributor> byName = Map.of();
	private static boolean loaded;
	private static boolean lookupStarted;
	private static int tickCounter;

	public static boolean on() {
		return GlassConfig.get().enabled && GlassConfig.get().contributorCosmetics;
	}

	private static void loadSaved() {
		if (loaded) return;
		loaded = true;
		GlassConfig cfg = GlassConfig.get();
		if (cfg.contributorNames != null) {
			for (Contributor c : CONTRIBUTORS) {
				String n = cfg.contributorNames.get(c.uuid().toString());
				if (n != null && n.matches("[A-Za-z0-9_]{1,16}")) NAMES.putIfAbsent(c.uuid(), n);
			}
		}
		if (cfg.contributorPlus != null) {
			for (Contributor c : CONTRIBUTORS) {
				String p = cfg.contributorPlus.get(c.uuid().toString());
				if (p != null && p.length() == 1 && PLUS_LOOKS.containsKey(p.charAt(0))) PLUS.putIfAbsent(c.uuid(), p.charAt(0));
			}
		}
		// Older config: one name for the first contributor.
		if (cfg.contributorName != null && cfg.contributorName.matches("[A-Za-z0-9_]{1,16}")) {
			NAMES.putIfAbsent(CONTRIBUTORS.getFirst().uuid(), cfg.contributorName);
		}
		reindex();
	}

	private static void reindex() {
		Map<String, Contributor> m = new HashMap<>();
		for (Contributor c : CONTRIBUTORS) {
			String n = NAMES.get(c.uuid());
			if (n != null) m.put(n, c);
		}
		byName = m;
	}

	/** The first contributor's name, or null if not known yet. */
	public static String name() {
		return nameOf(CONTRIBUTORS.getFirst());
	}

	public static String nameOf(Contributor c) {
		loadSaved();
		return NAMES.get(c.uuid());
	}

	/** Whether any contributor's name is known (so chat needs checking). */
	public static boolean anyKnown() {
		loadSaved();
		return !byName.isEmpty();
	}

	/** For tests: pretend the first contributor has this name. */
	public static void testName(String n) {
		testName(0, n);
	}

	/** For tests: pretend contributor number i (in CONTRIBUTORS) has this name. */
	public static void testName(int i, String n) {
		loadSaved();
		NAMES.put(CONTRIBUTORS.get(i).uuid(), n);
		reindex();
	}

	private static void learn(UUID uuid, String n) {
		if (n == null || !n.matches("[A-Za-z0-9_]{1,16}") || n.equals(NAMES.get(uuid))) return;
		NAMES.put(uuid, n);
		reindex();
		GlassConfig cfg = GlassConfig.get();
		if (cfg.contributorNames == null) cfg.contributorNames = new HashMap<>();
		cfg.contributorNames.put(uuid.toString(), n);
		cfg.save();
	}

	/** Every client tick: keep names up to date (they can change). */
	public static void tick(Minecraft mc) {
		if (!on() || ++tickCounter % 40 != 0) return;
		loadSaved();
		for (Contributor c : CONTRIBUTORS) {
			if (mc.player != null && c.uuid().equals(mc.player.getUUID())) learn(c.uuid(), mc.player.getGameProfile().name());
			if (mc.getConnection() != null) {
				PlayerInfo info = mc.getConnection().getPlayerInfo(c.uuid());
				if (info != null) learn(c.uuid(), info.getProfile().name());
			}
		}
		if (!lookupStarted && CONTRIBUTORS.stream().anyMatch(c -> !NAMES.containsKey(c.uuid()))) {
			// Same profile lookup the game does for skins; once per game start, only while cosmetics are on.
			lookupStarted = true;
			Thread t = new Thread(() -> {
				for (Contributor c : CONTRIBUTORS) {
					if (NAMES.containsKey(c.uuid())) continue;
					try {
						var result = mc.services().sessionService().fetchProfile(c.uuid(), false);
						if (result != null) {
							String n = result.profile().name();
							mc.execute(() -> learn(c.uuid(), n));
						}
					} catch (Throwable ignored) {
						// Offline: try again next game start.
					}
				}
			}, "Glass Addons name lookup");
			t.setDaemon(true);
			t.start();
		}
	}

	public static boolean isGlass(Style style) {
		return style != null && GLASS_FONT.equals(style.getFont());
	}

	public static boolean isEmoji(Style style) {
		return style != null && EMOJI_FONT.equals(style.getFont());
	}

	private static boolean nameChar(char c) {
		return c == '_' || (c >= '0' && c <= '9') || (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z');
	}

	private record Span(int start, int end, Contributor who, String name, char plus) {}

	/**
	 * Marks every whole-word occurrence of a contributor's name in the text (and adds their emoji after it).
	 * Returns the same object if there are none.
	 */
	public static Component decorate(Component message) {
		loadSaved();
		Map<String, Contributor> names = byName;
		if (message == null || names.isEmpty()) return message;
		String text = message.getString();
		if (!containsAny(text, names)) return message;
		// Color of each character (for reading the rank "+" color).
		net.minecraft.network.chat.TextColor[] colorAt = new net.minecraft.network.chat.TextColor[text.length()];
		int[] at = {0};
		message.visit((style, str) -> {
			for (int k = 0; k < str.length() && at[0] < colorAt.length; k++) colorAt[at[0]++] = style.getColor();
			return Optional.empty();
		}, Style.EMPTY);
		List<Span> spans = new ArrayList<>();
		for (var en : names.entrySet()) {
			String n = en.getKey();
			int from = 0;
			while (true) {
				int i = text.indexOf(n, from);
				if (i < 0) break;
				int e = i + n.length();
				// A letter right after a § is a color code (Hypixel sends "§bKamiu"), not part of the name.
				boolean startOk = i == 0 || !nameChar(text.charAt(i - 1)) || (i >= 2 && text.charAt(i - 2) == '§');
				if (startOk && (e == text.length() || !nameChar(text.charAt(e)))) {
					// Already followed by its emoji (decorated twice): leave it.
					Emoji em = en.getValue().emoji();
					boolean done = !em.glyph.isEmpty() && text.startsWith(em.glyph, e);
					if (!done || em.glyph.isEmpty()) {
						Contributor who = en.getValue();
						char plus = plusColorBefore(text, colorAt, i);
						if (plus != 0) rememberPlus(who, plus);
						Character known = PLUS.get(who.uuid());
						spans.add(new Span(i, e, who, n, plus != 0 ? plus : known != null ? known : '0'));
					}
				}
				from = i + 1;
			}
		}
		if (spans.isEmpty()) return message;
		spans.sort(java.util.Comparator.comparingInt(Span::start));
		MutableComponent out = Component.empty();
		int[] pos = {0};
		message.visit((style, str) -> {
			int a = pos[0];
			pos[0] += str.length();
			int cut = 0;
			for (Span s : spans) {
				int lo = Math.max(s.start() - a, cut), hi = Math.min(s.end() - a, str.length());
				if (lo >= hi) continue;
				if (lo > cut) out.append(Component.literal(str.substring(cut, lo)).withStyle(style));
				out.append(Component.literal(str.substring(lo, hi))
						.withStyle(style.withFont(GLASS_FONT).withInsertion(s.name() + PLUS_SEP + s.plus())));
				cut = hi;
				if (s.end() - a == hi && !s.who().emoji().glyph.isEmpty()) {
					out.append(Component.literal(s.who().emoji().glyph).withStyle(Style.EMPTY.withFont(EMOJI_FONT)
							.withColor(0xFFFFFF).withoutShadow().withHoverEvent(style.getHoverEvent())
							.withClickEvent(style.getClickEvent())));
				}
			}
			if (cut < str.length()) out.append(Component.literal(str.substring(cut)).withStyle(style));
			return Optional.empty();
		}, Style.EMPTY);
		return out;
	}

	/** Which contributor a marked letter belongs to (from its insertion: "name" + PLUS_SEP + plus color code). */
	private static Contributor whoFor(Style style) {
		String n = style.getInsertion();
		if (n != null) {
			int s = n.indexOf(PLUS_SEP);
			if (s >= 0) n = n.substring(0, s);
		}
		Contributor c = n == null ? null : byName.get(n);
		return c != null ? c : CONTRIBUTORS.getFirst();
	}

	/** The look a marked letter is drawn with: the contributor's, or for BY_PLUS the look of their "+" color. */
	private static Look lookFor(Style style) {
		Look look = whoFor(style).look();
		if (!look.byPlus()) return look;
		String n = style.getInsertion();
		int s = n == null ? -1 : n.indexOf(PLUS_SEP);
		char plus = s >= 0 && s + 1 < n.length() ? n.charAt(s + 1) : '0';
		PlusLook pl = PLUS_LOOKS.get(plus);
		return pl != null ? pl.look() : Look.PRISM;
	}

	// --- Rank "+" color ----------------------------------------------------------------------------------------

	private static final char PLUS_SEP = '\u0001';
	/** Last seen "+" color per contributor (Hypixel tags without the rank, like nametags, use this). */
	private static final Map<UUID, Character> PLUS = new ConcurrentHashMap<>();

	private static boolean containsAny(String text, Map<String, Contributor> names) {
		for (String n : names.keySet()) if (text.contains(n)) return true;
		return false;
	}

	/** Minecraft color code letter for a text color, or 0. */
	private static char codeOf(net.minecraft.network.chat.TextColor c) {
		if (c == null) return 0;
		for (char code : PLUS_LOOKS.keySet()) {
			net.minecraft.ChatFormatting f = net.minecraft.ChatFormatting.getByCode(code);
			net.minecraft.network.chat.TextColor tc = f == null ? null : net.minecraft.network.chat.TextColor.fromLegacyFormat(f);
			if (tc != null && tc.getValue() == c.getValue()) return code;
		}
		return 0;
	}

	/**
	 * The color of the rank "+" right before a name ("[MVP+] Name", "[MVP++] Name", also with § codes), or 0 when
	 * there's no MVP+ rank there.
	 */
	static char plusColorBefore(String text, net.minecraft.network.chat.TextColor[] colorAt, int nameStart) {
		int i = nameStart - 1;
		// Skip back over the space, "]" and any § codes between the "+" and the name.
		while (i >= 0) {
			char ch = text.charAt(i);
			if (ch == ' ' || ch == ']') { i--; continue; }
			if (i >= 1 && text.charAt(i - 1) == '§') { i -= 2; continue; }
			break;
		}
		if (i < 0 || text.charAt(i) != '+') return 0;
		int plus = i;
		// Must be an MVP rank: "MVP" before the "+"s (with possible § codes in between).
		int j = plus;
		while (j >= 0) {
			char ch = text.charAt(j);
			if (ch == '+') { j--; continue; }
			if (j >= 1 && text.charAt(j - 1) == '§') { j -= 2; continue; }
			break;
		}
		if (j < 2 || !text.startsWith("MVP", j - 2)) return 0;
		// Color: a § code right before the "+" (the first one, for "++"), else the text color of the "+".
		int first = plus;
		while (first >= 1 && text.charAt(first - 1) == '+') first--;
		if (first >= 2 && text.charAt(first - 2) == '§') {
			char code = Character.toLowerCase(text.charAt(first - 1));
			return PLUS_LOOKS.containsKey(code) ? code : 0;
		}
		char code = plus < colorAt.length ? codeOf(colorAt[plus]) : 0;
		return PLUS_LOOKS.containsKey(code) ? code : 0;
	}

	private static void rememberPlus(Contributor who, char plus) {
		Character old = PLUS.put(who.uuid(), plus);
		if (old == null || old != plus) {
			GlassConfig cfg = GlassConfig.get();
			if (cfg.contributorPlus == null) cfg.contributorPlus = new HashMap<>();
			cfg.contributorPlus.put(who.uuid().toString(), String.valueOf(plus));
			cfg.save();
		}
	}

	/** For tests: forget remembered "+" colors. */
	public static void testForgetPlus() {
		PLUS.clear();
	}

	// --- Colors ---------------------------------------------------------------------------------------------------

	private static float time() {
		return (System.nanoTime() / 1_000_000L % 3_600_000L) / 1000f;
	}

	private static float hue(float x) {
		return ((time() * 55f + x * 4.7f) % 360f + 360f) % 360f;
	}

	private static int hsl(float h, float s, float l) {
		float c = (1 - Math.abs(2 * l - 1)) * s;
		float hp = h / 60f;
		float x = c * (1 - Math.abs(hp % 2 - 1));
		float r = 0, g = 0, b = 0;
		if (hp < 1) { r = c; g = x; }
		else if (hp < 2) { r = x; g = c; }
		else if (hp < 3) { g = c; b = x; }
		else if (hp < 4) { g = x; b = c; }
		else if (hp < 5) { r = x; b = c; }
		else { r = c; b = x; }
		float m = l - c / 2;
		return ARGB.color(255, Math.round((r + m) * 255), Math.round((g + m) * 255), Math.round((b + m) * 255));
	}

	private static int withAlpha(int rgb, int baseColor, float a) {
		return ARGB.color(Math.round(ARGB.alpha(baseColor) * a), rgb);
	}

	private static int mix(int a, int b, float t) {
		return ARGB.color(255,
				Math.round(ARGB.red(a) + (ARGB.red(b) - ARGB.red(a)) * t),
				Math.round(ARGB.green(a) + (ARGB.green(b) - ARGB.green(a)) * t),
				Math.round(ARGB.blue(a) + (ARGB.blue(b) - ARGB.blue(a)) * t));
	}

	/** A soft white shine that sweeps across the name every few seconds (0..1 at this x). */
	private static float glint(float x) {
		float p = (time() * 60f) % 400f - 60f; // sweep position in pixels
		return Math.max(0f, 1f - Math.abs(x - p) / 14f);
	}

	/** The look's color at this x, before the shine. */
	private static int baseRgb(Look look, float x) {
		int[] cs = look.colors();
		if (cs.length == 0) return hsl(hue(x), 0.95f, 0.78f);
		if (cs.length == 1) {
			// One color of glass: gently brighter / darker waves running through it.
			float wave = (float) Math.sin(time() * 2.2f - x * 0.18f) * 0.12f;
			return wave >= 0 ? mix(0xFF000000 | cs[0], 0xFFFFFFFF, wave) : mix(0xFF000000 | cs[0], 0xFF000000, -wave);
		}
		// Several colors flowing along the name, looping.
		float p = ((time() * 0.35f - x / 70f) % 1f + 1f) % 1f * cs.length;
		int i = (int) p;
		return mix(0xFF000000 | cs[i % cs.length], 0xFF000000 | cs[(i + 1) % cs.length], p - i);
	}

	/** A name letter: the look's color, lit up when the shine passes; barely see-through so it stays crisp. */
	public static int letterColor(Style style, float x, int baseColor) {
		Look look = lookFor(style);
		if (look.still()) return withAlpha(0xFF000000 | look.colors()[0], baseColor, 1f);
		float g = glint(x);
		// Prism keeps a hint of see-through; colored looks are solid so they pop.
		float alpha = look.colors().length == 0 ? 0.9f : 1f;
		return withAlpha(mix(baseRgb(look, x), 0xFFFFFFFF, g * 0.75f), baseColor, alpha);
	}

	/** Crisp shadow in a deep shade of the letter's color. */
	public static int shadowColor(Style style, float x, int baseColor) {
		Look look = lookFor(style);
		if (look.still()) return withAlpha(mix(0xFF000000 | look.colors()[0], 0xFF000000, 0.75f), baseColor, 1f);
		return withAlpha(mix(baseRgb(look, x), 0xFF000000, 0.78f), baseColor, 1f);
	}

	/** Emoji keep their own colors (white tint); hidden while cosmetics are off. */
	public static int emojiColor(int baseColor) {
		return on() ? ARGB.color(ARGB.alpha(baseColor), 0xFFFFFF) : 0;
	}
}
