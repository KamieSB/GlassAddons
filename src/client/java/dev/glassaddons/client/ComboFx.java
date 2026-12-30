package dev.glassaddons.client;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.gizmos.GizmoStyle;
import net.minecraft.gizmos.Gizmos;
import net.minecraft.gizmos.TextGizmo;
import net.minecraft.util.RandomSource;

/**
 * "Fun": gemstone combo. Every gemstone you break (your own, the ones Gemstone Spread breaks with it, and bonus for
 * PRISTINE! procs, more for bigger ones) adds to the combo; stop breaking for a few seconds and it drops.
 * A style meter ranks how fast you're going, milestones pop up big text and sounds, every 250 is special, every
 * 1000 is super special, and beating your best combo gets its own celebration (once per combo).
 */
public final class ComboFx {
	private ComboFx() {}

	private static final RandomSource RANDOM = RandomSource.create();

	/** Combo added by a PRISTINE! proc of size 1x..5x (on top of the block itself). */
	private static final int[] PROC_BONUS = {0, 2, 5, 10, 20, 40};
	/** Style meter added by a proc of size 1x..5x. */
	private static final double[] PROC_STYLE = {0, 0.25, 0.5, 0.8, 1.2, 2.0};

	public static final int[] STEPS = {25, 50, 75, 100};

	/** Rank letters and the rest of their word, gem-themed. The last rank is spelled out in full. */
	private static final String[] RANK_LETTER = {"D", "C", "B", "A", "S", "SS", "SSS", "PRISTINE"};
	private static final String[] RANK_WORD = {"ull", "hipped", "rilliant", "stonishing", "himmering", "parkling",
			"hattering", ""};
	private static final int[] RANK_COLOR = {0xFF9AA0A6, 0xFF4FC3F7, 0xFF66E07A, 0xFFFFD54F, 0xFFFF9E40, 0xFFFF5252,
			0xFFE040FB, 0xFFFFFFFF};
	private static final int TOP_RANK = RANK_LETTER.length - 1;

	// ---------------------------------------------------------------- state

	private static int combo;
	/** Style meter: whole part = rank, fraction = progress to the next rank. */
	private static double style;
	private static long lastHitAt;
	private static boolean pbThisCombo;
	/** Combo just ended: shown fading out. */
	private static int endedCombo;
	private static long endedAt;
	private static int shownRank;
	private static long rankChangedAt;
	private static long bumpAt;
	private static long lastFrame;

	public static int combo() {
		return combo;
	}

	public static int rank() {
		return Math.min(TOP_RANK, (int) style);
	}

	/** For tests: popups currently showing, and how many PB celebrations happened. */
	public static int popups() {
		return POPUPS.size();
	}

	private static int pbCelebrations;

	public static int pbCelebrations() {
		return pbCelebrations;
	}

	/** Recently counted positions, so one block isn't counted twice (own break + spread detection). */
	private static final java.util.LinkedHashMap<Long, Long> RECENT = new java.util.LinkedHashMap<>();

	private static boolean fresh(long pos, long now) {
		// Only catches the same break seen twice (own break + block update), not a block broken again later.
		RECENT.values().removeIf(t -> now - t > 150);
		if (RECENT.containsKey(pos)) return false;
		RECENT.put(pos, now);
		return true;
	}

	// ---------------------------------------------------------------- input

	/** You broke a gemstone (any detection path). */
	public static void onBreak(long pos) {
		long now = System.currentTimeMillis();
		if (!active() || !fresh(pos, now)) return;
		add(1, 0.1 + RANDOM.nextDouble() * 0.02);
	}

	/** A gemstone broke right next to your last break: Gemstone Spread. */
	public static void onSpread(long pos) {
		long now = System.currentTimeMillis();
		if (!active() || !fresh(pos, now)) return;
		add(1, 0.07);
		feed("SPREAD", 0xFF7FE0FF);
	}

	private static final int[] PROC_COLORS = {0, 0xFFFFD700, 0xFF55FF55, 0xFF55FFFF, 0xFFD070FF, 0xFFFF70C0};

	/** A PRISTINE! proc: bigger procs push the combo and the style meter further. */
	public static void onProc(int mult) {
		if (!active() || combo == 0) return;
		int m = Math.clamp(mult, 1, 5);
		feed("PRISTINE " + (m >= 5 ? "5x+" : m + "x"), PROC_COLORS[m]);
		// "Blocks only": the proc's block already counted +1; the proc just fills the style meter.
		add(GlassConfig.get().comboBlocksOnly ? 0 : PROC_BONUS[m], PROC_STYLE[m]);
	}

	private static final java.util.regex.Pattern ABILITY =
			java.util.regex.Pattern.compile("You used your (.+?) Pickaxe Ability!");

	/** Chat (formatting stripped): mining abilities show up in the feed and give the style meter a push. */
	public static void onChat(String text) {
		if (!active()) return;
		java.util.regex.Matcher ex = ABILITY_EXPIRED.matcher(text);
		if (ex.find() && abilityUntil > 0) {
			abilityUntil = 0;
			return;
		}
		java.util.regex.Matcher m = ABILITY.matcher(text);
		if (!m.find()) return;
		String name = m.group(1).trim().toUpperCase(Locale.ROOT);
		abilities++;
		// Active until the server says it expired (fallback: 30 s, in case that message never comes).
		abilityUntil = System.currentTimeMillis() + 30_000;
		if (combo == 0) return;
		feed(name, 0xFFFFC040);
		lastHitAt = System.currentTimeMillis(); // using your ability doesn't cost you the combo
		add(0, 0.6);
	}

	private static final java.util.regex.Pattern ABILITY_EXPIRED =
			java.util.regex.Pattern.compile("Your (.+?) has expired!");
	/** A mining ability is active until then (ms), 0 = none. */
	private static long abilityUntil;

	/** For tests: whether an ability is active (rainbow border). */
	public static boolean abilityActive() {
		return System.currentTimeMillis() < abilityUntil;
	}

	private static int abilities;

	/** For tests: abilities seen in chat. */
	public static int abilities() {
		return abilities;
	}

	// ---------------------------------------------------------------- feed (under the meter)

	private static final class FeedLine {
		final String text;
		final int color;
		int count = 1;
		long at = System.currentTimeMillis();

		FeedLine(String text, int color) {
			this.text = text;
			this.color = color;
		}
	}

	private static final List<FeedLine> FEED = new ArrayList<>();
	private static final int FEED_MAX = 6;
	private static final long FEED_LIFE = 3500;

	/** Adds "+ TEXT" under the meter; the same thing again soon after just counts up ("+ SPREAD x4"). */
	private static void feed(String text, int color) {
		long now = System.currentTimeMillis();
		if (!FEED.isEmpty()) {
			FeedLine last = FEED.getLast();
			if (last.text.equals(text) && now - last.at < 2000) {
				last.count++;
				last.at = now;
				return;
			}
		}
		FEED.add(new FeedLine(text, color));
		while (FEED.size() > FEED_MAX) FEED.removeFirst();
	}

	/** For tests: the feed's lines as shown. */
	public static List<String> feedLines() {
		List<String> out = new ArrayList<>();
		for (FeedLine f : FEED) out.add("+ " + f.text + (f.count > 1 ? " x" + f.count : ""));
		return out;
	}

	/**
	 * How much of a style gain counts at this rank. S and up get much harder to fill: you need to keep breaking
	 * fast (spread and procs help) or the meter sinks back, without the combo itself dropping.
	 */
	private static double gainFactor(int r) {
		return 1 / (1 + 0.12 * r + 0.3 * Math.max(0, r - 3));
	}

	/** Style drained per second at this rank (steeper from S up). */
	private static double drainRate(int r) {
		return 0.05 + 0.035 * r + 0.1 * Math.max(0, r - 3);
	}

	private static boolean active() {
		GlassConfig cfg = GlassConfig.get();
		return cfg.enabled && cfg.comboEnabled && !PowderCombo.hidesGemMeters();
	}

	private static void add(int amount, double styleGain) {
		GlassConfig cfg = GlassConfig.get();
		long now = System.currentTimeMillis();
		// Higher ranks are harder to fill.
		style = Math.min(TOP_RANK + 0.999, style + styleGain * gainFactor(rank()));
		updateRank(now);
		if (amount <= 0) return;
		int before = combo;
		combo += amount;
		lastHitAt = now;
		bumpAt = now;
		endedCombo = 0;

		// Milestones: the biggest one crossed wins (a 5x proc can jump over several).
		int step = STEPS[Math.clamp(cfg.comboStep, 0, STEPS.length - 1)];
		int level = -1;
		int value = 0;
		if (crossed(before, combo, step)) { level = 0; value = combo / step * step; }
		if (crossed(before, combo, 250)) { level = 1; value = combo / 250 * 250; }
		if (crossed(before, combo, 1000)) { level = 2; value = combo / 1000 * 1000; }

		boolean pb = false;
		if (!pbThisCombo && cfg.comboBest >= 10 && combo > cfg.comboBest) {
			pbThisCombo = true;
			pb = true;
		}
		int previousBest = cfg.comboBest;
		if (combo > cfg.comboBest) cfg.comboBest = combo;

		if (pb) {
			pbCelebrations++;
			popup(3, combo, previousBest);
			PristineFx.comboSound(3, combo);
			feed("NEW BEST", 0xFFFFE070);
		}
		if (level >= 0) {
			popup(level, value, 0);
			if (!pb) PristineFx.comboSound(level, value);
			feed(String.format(Locale.ROOT, "%,d COMBO", value), level >= 1 ? 0xFFFFD700 : 0xFFFFFFFF);
		}
		if (!pb && level < 0) maybeNudge();
	}

	/** "Only 12 more to beat your best!" nudges: at most two per combo, and not every time. */
	private static boolean nudgedNear, nudgedClose;

	private static void maybeNudge() {
		GlassConfig cfg = GlassConfig.get();
		if (pbThisCombo || cfg.comboBest < 50 || combo >= cfg.comboBest) return;
		int left = cfg.comboBest - combo;
		if (!nudgedClose && left <= 5) {
			nudgedClose = true;
			nudgedNear = true;
			if (RANDOM.nextFloat() < 0.6f) nudge(left);
		} else if (!nudgedNear && left <= Math.max(10, cfg.comboBest / 10)) {
			nudgedNear = true;
			if (RANDOM.nextFloat() < 0.7f) nudge(left);
		}
	}

	private static void nudge(int left) {
		nudges++;
		showPopup(5, "ONLY " + left + " MORE", "to beat your best!", 1.5f, 1.8, 8, combo);
		PristineFx.comboSound(5, left);
	}

	private static int nudges;

	/** For tests. */
	public static int nudges() {
		return nudges;
	}

	private static boolean crossed(int before, int after, int every) {
		return after / every > before / every;
	}

	private static void updateRank(long now) {
		int r = rank();
		if (r != shownRank) {
			if (r > shownRank && combo > 0) PristineFx.comboSound(-1, r);
			shownRank = r;
			rankChangedAt = now;
		}
	}

	/** Combo timeout in ms. */
	private static long timeout() {
		return GlassConfig.get().comboTimeout * 1000L;
	}

	/** Every client tick. */
	public static void tick() {
		long now = System.currentTimeMillis();
		if (combo > 0 && !active()) end(now, false);
		if (combo > 0 && now - lastHitAt > timeout()) end(now, true);
		FEED.removeIf(f -> now - f.at > FEED_LIFE);
		// Style drains over time, faster at high ranks (like a style meter should).
		if (combo > 0) {
			style = Math.max(0, style - 0.05 * drainRate(rank()));
			updateRank(now);
		}
	}

	/** The combo ran out (summary = show what you reached). */
	private static void end(long now, boolean summary) {
		if (combo >= 5) {
			endedCombo = combo;
			endedAt = now;
		}
		if (summary && combo >= 5) {
			GlassConfig cfg = GlassConfig.get();
			String text = pbThisCombo ? String.format(Locale.ROOT, "NEW RECORD: %,d", combo) : "COMBO OVER";
			String sub = pbThisCombo ? "your best combo ever!"
					: String.format(Locale.ROOT, "reached %,d  -  best %,d", combo, cfg.comboBest);
			showPopup(4, text, sub, pbThisCombo ? 2.2f : 1.8f, 2.6, pbThisCombo ? 30 : 6, combo);
			PristineFx.comboSound(4, combo);
			lastSummary = text + " / " + sub;
		}
		combo = 0;
		style = 0;
		pbThisCombo = false;
		nudgedNear = false;
		nudgedClose = false;
		shownRank = 0;
		FEED.clear();
		GlassConfig.get().save();
	}

	private static String lastSummary = "";

	/** For tests: the last combo-over popup. */
	public static String lastSummary() {
		return lastSummary;
	}

	/** For tests: make the combo time out right now. */
	public static void expireNow() {
		lastHitAt = 0;
	}

	public static void clear() {
		combo = 0;
		style = 0;
		pbThisCombo = false;
		nudgedNear = false;
		nudgedClose = false;
		endedCombo = 0;
		FEED.clear();
		POPUPS.clear();
		SHARDS.clear();
		WSHARDS.clear();
	}

	// ---------------------------------------------------------------- popups

	/** level 0 = milestone, 1 = every 250, 2 = every 1000, 3 = new personal best. */
	private record Popup(int level, String text, String sub, long start, float scale, float tilt, double life,
			net.minecraft.world.phys.Vec3 origin, int side) {}

	private static final List<Popup> POPUPS = new ArrayList<>();

	private static final class Shard {
		double x, y, vx, vy;
		final int color;
		final double size, spin;

		Shard(double x, double y, int color, double speed) {
			this.x = x;
			this.y = y;
			double a = RANDOM.nextDouble() * Math.PI * 2;
			double s = speed * (0.4 + RANDOM.nextDouble() * 0.8);
			vx = Math.cos(a) * s;
			vy = Math.sin(a) * s - speed * 0.4;
			this.color = color;
			size = 1.5 + RANDOM.nextDouble() * 2.5;
			spin = RANDOM.nextDouble() * 10 - 5;
		}
	}

	private static final List<Shard> SHARDS = new ArrayList<>();
	/** Shards are spawned at the next frame, when the screen size is known. */
	private static int pendingShards;
	private static int pendingShardLevel;

	private static final String[] SUBS_250 = {"UNSTOPPABLE", "ON FIRE", "GEM FRENZY", "RELENTLESS", "CRYSTAL CRUSHER"};

	/** Text size multiplier from the settings: base size, and (optionally) bigger the higher the combo. */
	static float sizeFor(int value) {
		GlassConfig cfg = GlassConfig.get();
		float s = cfg.comboTextSize / 100f;
		if (cfg.comboTextGrow) s *= (float) Math.min(2.2, 1 + 0.25 * Math.log(1 + value / 100.0));
		return s;
	}

	/**
	 * Shows a popup. level: 0 milestone, 1 every 250, 2 every 1000, 3 new best, 4 combo over, 5 "only N more".
	 * value = combo it's about (for the grow-with-combo size).
	 */
	private static void showPopup(int level, String text, String sub, float baseScale, double life, int shards, int value) {
		long now = System.currentTimeMillis();
		life *= GlassConfig.get().comboDuration / 100.0;
		// Older popups get out of the way quickly.
		for (int i = 0; i < POPUPS.size(); i++) {
			Popup p = POPUPS.get(i);
			double age = (now - p.start()) / 1000.0;
			double cut = age + 0.25; // gone within a quarter second
			POPUPS.set(i, new Popup(p.level(), p.text(), p.sub(), p.start(), p.scale(), p.tilt(), Math.min(p.life(), cut),
					p.origin(), p.side()));
		}
		float scale = baseScale * (0.88f + RANDOM.nextFloat() * 0.3f) * sizeFor(value);
		float tilt = (float) Math.toRadians((RANDOM.nextFloat() * 2 - 1) * (level == 0 || level >= 4 ? 7 : 10));
		Minecraft mc = Minecraft.getInstance();
		net.minecraft.world.phys.Vec3 origin = mc.player == null ? null : PristineFx.effectOrigin(mc);
		int side;
		if (level == 4 && mc.player != null) {
			// Combo over: you've stopped mining by now and may be looking anywhere, so put it right in front of
			// you, centered, a little above the crosshair (the text floats TEXT_LIFT above its origin).
			origin = mc.player.getEyePosition().add(mc.player.getLookAngle().scale(3.2)).subtract(0, TEXT_LIFT - 0.25, 0);
			side = 0;
		} else {
			nextSide = -nextSide;
			side = nextSide;
		}
		POPUPS.add(new Popup(level, text, sub, now, scale, tilt, life, origin, side));
		if (origin != null) spawnWorldShards(origin, level, shards);
		pendingShards += shards;
		pendingShardLevel = Math.max(pendingShardLevel, level);
	}

	private static void popup(int level, int value, int previousBest) {
		float baseScale = switch (level) {
			case 0 -> 1.7f;
			case 1 -> 2.4f;
			case 2 -> 3.2f;
			default -> 2.6f;
		};
		String text = switch (level) {
			case 3 -> "NEW BEST!";
			default -> String.format(Locale.ROOT, "%,d COMBO%s", value, level == 2 ? "!!!" : level == 1 ? "!!" : "!");
		};
		String sub = switch (level) {
			case 1 -> SUBS_250[RANDOM.nextInt(SUBS_250.length)];
			case 2 -> "GEMSTONE GOD";
			case 3 -> String.format(Locale.ROOT, "%,d  (was %,d)", value, previousBest);
			default -> null;
		};
		double life = switch (level) {
			case 0 -> 1.5;
			case 1 -> 2.3;
			case 2 -> 3.4;
			default -> 2.8;
		};
		int shards = switch (level) {
			case 0 -> 16;
			case 1 -> 40;
			case 2 -> 110;
			default -> 70;
		};
		showPopup(level, text, sub, baseScale, life, shards, value);
	}

	// ---------------------------------------------------------------- drawing

	private static int rgbRank(int r, double t) {
		return r >= TOP_RANK ? 0xFF000000 | hsv((t * 0.5), 0.6f, 1f) : RANK_COLOR[r];
	}

	/** Hue in turns; done in double so big clock-based hues (seconds since 1970) keep their fraction. */
	private static int hsv(double h, float s, float v) {
		return java.awt.Color.HSBtoRGB((float) (h - Math.floor(h)), s, v) & 0xFFFFFF;
	}

	private static int alpha(int argb, double a) {
		int base = (argb >>> 24) == 0 ? 255 : argb >>> 24;
		return ((int) (base * Math.clamp(a, 0, 1)) << 24) | (argb & 0xFFFFFF);
	}

	/** HUD callback. */
	public static void render(GuiGraphicsExtractor g, DeltaTracker delta) {
		GlassConfig cfg = GlassConfig.get();
		Minecraft mc = Minecraft.getInstance();
		long nowNs = System.nanoTime();
		double dt = lastFrame == 0 ? 0 : Math.min(0.05, (nowNs - lastFrame) / 1e9);
		lastFrame = nowNs;
		if (!active()) return;
		long now = System.currentTimeMillis();
		if (cfg.comboHud && !(mc.gui.screen() instanceof TrackerEditScreen)) drawMeter(g, false, now);
		drawPopups(g, now, dt, !cfg.comboWorld);
	}

	/** Meter size in unscaled GUI pixels. */
	public static int[] size() {
		return GlassConfig.get().comboMeterStyle == 1 ? new int[] {124, 50} : new int[] {132, 52};
	}

	public static int[] position(int screenW, int screenH) {
		GlassConfig cfg = GlassConfig.get();
		int[] s = size();
		int w = Math.round(s[0] * cfg.comboScale), h = Math.round(s[1] * cfg.comboScale);
		int x = (int) Math.round(cfg.comboX * screenW);
		int y = (int) Math.round(cfg.comboY * screenH);
		x = Math.clamp(x, 0, Math.max(0, screenW - w));
		y = Math.clamp(y, 0, Math.max(0, screenH - h));
		return new int[] {x, y, w, h};
	}

	/** The style meter box. sample = show a made-up combo (for the move screen). */
	public static void drawMeter(GuiGraphicsExtractor g, boolean sample, long now) {
		GlassConfig cfg = GlassConfig.get();
		if (cfg.comboMeterStyle == 1) {
			drawCounter(g, sample, now);
			return;
		}
		Font font = Minecraft.getInstance().font;
		int shownCombo = sample ? 137 : combo;
		double shownStyle = sample ? 4.6 : style;
		double fadeOut = 1;
		if (!sample && shownCombo == 0) {
			if (endedCombo == 0) return;
			double age = (now - endedAt) / 1000.0;
			if (age > 1.6) {
				endedCombo = 0;
				return;
			}
			fadeOut = Math.clamp((1.6 - age) / 0.6, 0, 1);
			shownCombo = endedCombo;
			shownStyle = 0;
		}
		double t = now / 1000.0;
		int r = Math.min(TOP_RANK, (int) shownStyle);
		int col = rgbRank(r, t);
		int[] p = position(g.guiWidth(), g.guiHeight());
		int[] s = size();
		g.pose().pushMatrix();
		g.pose().translate(p[0], p[1]);
		g.pose().scale(cfg.comboScale, cfg.comboScale);

		// little shake right after a hit at high ranks
		double sinceBump = (now - bumpAt) / 1000.0;
		if (!sample && r >= 4 && sinceBump < 0.12) {
			float k = (float) ((0.12 - sinceBump) * 10 * (r - 3) * 0.4);
			g.pose().translate((RANDOM.nextFloat() - 0.5f) * k, (RANDOM.nextFloat() - 0.5f) * k);
		}

		g.fill(0, 0, s[0], s[1], alpha(0x90000000, fadeOut));
		g.fill(0, 0, 2, s[1], alpha(col, fadeOut));
		if ((sample || abilityActive()) && cfg.comboAbilityBorder) drawRainbowBorder(g, s[0], s[1], t, fadeOut);

		// Rank: big letter(s) popping in, the rest of the word small next to them.
		double sinceRank = sample ? 1 : (now - rankChangedAt) / 1000.0;
		float pop = sinceRank < 0.2 ? (float) (1 + (0.2 - sinceRank) * 3) : 1f;
		String letter = RANK_LETTER[r];
		float big = r == TOP_RANK ? 2.0f : 3.0f;
		int wordX;
		int iconW = CustomIcons.draw(g, "combo", letter, 6, 2, 31, 80, pop, cfg.comboScale, fadeOut);
		if (iconW > 0) {
			wordX = 6 + iconW;
		} else {
			g.pose().pushMatrix();
			g.pose().translate(8, 6);
			g.pose().scale(big * pop, big * pop);
			g.text(font, letter, 0, 0, alpha(col, fadeOut), true);
			g.pose().popMatrix();
			wordX = 8 + (int) (font.width(letter) * big) + 2;
		}
		if (!RANK_WORD[r].isEmpty()) {
			g.text(font, RANK_WORD[r].toUpperCase(Locale.ROOT), wordX, 6 + (int) (8 * big) - 9,
					alpha(col, fadeOut * 0.85), true);
		}

		// Style bar: progress to the next rank.
		double frac = r >= TOP_RANK ? 1 : shownStyle - r;
		int barY = 6 + (int) (8 * 3.0f) + 3;
		g.fill(8, barY, s[0] - 8, barY + 3, alpha(0x60FFFFFF, fadeOut));
		g.fill(8, barY, 8 + (int) ((s[0] - 16) * Math.clamp(frac, 0, 1)), barY + 3, alpha(col, fadeOut));

		// Combo count + timer.
		String count = "x" + String.format(Locale.ROOT, "%,d", shownCombo);
		g.pose().pushMatrix();
		float cs = sinceBump < 0.12 && !sample ? (float) (1.5 + (0.12 - sinceBump) * 2.5) : 1.5f;
		g.pose().translate(8, barY + 6);
		g.pose().scale(cs, cs);
		g.text(font, count, 0, 0, alpha(0xFFFFFFFF, fadeOut), true);
		g.pose().popMatrix();
		int cw = (int) (font.width(count) * 1.5f);
		g.text(font, combo == 0 && !sample ? "ENDED" : "COMBO", 8 + cw + 3, barY + 9, alpha(0xFFB0B0B0, fadeOut), true);
		String best = "Best " + String.format(Locale.ROOT, "%,d", sample ? Math.max(cfg.comboBest, 412) : cfg.comboBest);
		g.text(font, best, s[0] - 6 - font.width(best), barY + 9, alpha(0xFF808080, fadeOut), true);
		if (!sample && combo > 0) {
			double left = 1 - Math.clamp((System.currentTimeMillis() - lastHitAt) / (double) timeout(), 0, 1);
			int tc = left < 0.3 ? 0xFFFF5050 : 0xFFFFFFFF;
			g.fill(2, s[1] - 2, 2 + (int) ((s[0] - 2) * left), s[1], alpha(tc, 0.8));
		}

		// Feed: "+ PRISTINE 3x", "+ SPREAD x4", "+ MINING SPEED BOOST", newest at the bottom.
		List<FeedLine> lines = FEED;
		if (sample) {
			lines = new ArrayList<>();
			lines.add(new FeedLine("SPREAD", 0xFF7FE0FF));
			lines.getLast().count = 4;
			lines.add(new FeedLine("PRISTINE 3x", PROC_COLORS[3]));
			lines.add(new FeedLine("MINING SPEED BOOST", 0xFFFFC040));
		}
		int fy = s[1] + 2;
		for (FeedLine f : lines) {
			double age = (now - f.at) / 1000.0;
			double a = sample ? 1 : Math.clamp((FEED_LIFE / 1000.0 - age) / 0.6, 0, 1) * fadeOut;
			if (a <= 0.02) continue;
			// slide in from the left when new
			int slide = sample ? 0 : (int) Math.max(0, (0.12 - age) * 120);
			String cnt = f.count > 1 ? " x" + f.count : "";
			int w = font.width("+ " + f.text + cnt) + 8;
			g.fill(-slide, fy, w - slide, fy + 10, alpha(0x80000000, a));
			int x = 4 - slide;
			g.text(font, "+ ", x, fy + 1, alpha(0xFFFFFFFF, a), true);
			x += font.width("+ ");
			g.text(font, f.text, x, fy + 1, alpha(f.color, a), true);
			x += font.width(f.text);
			if (!cnt.isEmpty()) g.text(font, cnt, x, fy + 1, alpha(0xFFFFD700, a), true);
			fy += 11;
		}
		g.pose().popMatrix();
	}

	/**
	 * Counter look: a big combo number that bounces on every gemstone, with a bigger see-through echo of it that
	 * swells and fades (rhythm-game style). Rank and best sit above it, the timer under it.
	 */
	private static void drawCounter(GuiGraphicsExtractor g, boolean sample, long now) {
		GlassConfig cfg = GlassConfig.get();
		Font font = Minecraft.getInstance().font;
		int shownCombo = sample ? 137 : combo;
		double shownStyle = sample ? 4.6 : style;
		double fadeOut = 1;
		if (!sample && shownCombo == 0) {
			if (endedCombo == 0) return;
			double age = (now - endedAt) / 1000.0;
			if (age > 1.6) {
				endedCombo = 0;
				return;
			}
			fadeOut = Math.clamp((1.6 - age) / 0.6, 0, 1);
			shownCombo = endedCombo;
			shownStyle = 0;
		}
		double t = now / 1000.0;
		int r = Math.min(TOP_RANK, (int) shownStyle);
		int col = rgbRank(r, t);
		int[] p = position(g.guiWidth(), g.guiHeight());
		int[] s = size();
		g.pose().pushMatrix();
		g.pose().translate(p[0], p[1]);
		g.pose().scale(cfg.comboScale, cfg.comboScale);

		// Soft shadow behind the number so it reads on any background.
		g.fill(0, 11, s[0], s[1], alpha(0x50000000, fadeOut));
		if ((sample || abilityActive()) && cfg.comboAbilityBorder) {
			g.pose().pushMatrix();
			g.pose().translate(0, 11);
			drawRainbowBorder(g, s[0], s[1] - 11, t, fadeOut);
			g.pose().popMatrix();
		}

		// Top line: rank, best on the right.
		String rank = RANK_LETTER[r] + RANK_WORD[r].toLowerCase(Locale.ROOT);
		g.text(font, rank, 2, 0, alpha(col, fadeOut), true);
		String best = "best " + String.format(Locale.ROOT, "%,d", sample ? Math.max(cfg.comboBest, 412) : cfg.comboBest);
		g.text(font, best, s[0] - 2 - font.width(best), 0, alpha(0xFF909090, fadeOut), true);

		// Your own rank picture, on the right of the box.
		double sinceRank = sample ? 1 : (now - rankChangedAt) / 1000.0;
		float iconPop = sinceRank < 0.2 ? (float) (1 + (0.2 - sinceRank) * 3) : 1f;
		int iconW = CustomIcons.width("combo", RANK_LETTER[r], 32, 50, cfg.comboScale);
		if (iconW > 0) {
			CustomIcons.draw(g, "combo", RANK_LETTER[r], s[0] - 3 - iconW, 14, 32, 50, iconPop, cfg.comboScale, fadeOut);
		}

		// The number: anchored bottom-left, pops on each hit; an echo swells out of it and fades.
		String num = String.format(Locale.ROOT, "%,dx", shownCombo);
		double since = sample ? 0.15 : (now - bumpAt) / 1000.0;
		float base = 3.2f;
		// Long numbers shrink so they stay in the box.
		base = Math.min(base, (s[0] - 8f - (iconW > 0 ? iconW + 3 : 0)) / Math.max(1, font.width(num)));
		float popScale = since < 0.1 ? (float) (base * (1 + 0.2 * (1 - since / 0.1))) : base;
		int baseY = s[1] - 5;
		if (since < 0.4 && shownCombo > 0) {
			double k = since / 0.4;
			float es = (float) (base * (1 + 0.5 * k));
			g.pose().pushMatrix();
			g.pose().translate(4, baseY - 8 * es);
			g.pose().scale(es, es);
			g.text(font, num, 0, 0, alpha(col, fadeOut * 0.55 * (1 - k)), false);
			g.pose().popMatrix();
		}
		g.pose().pushMatrix();
		g.pose().translate(4, baseY - 8 * popScale);
		g.pose().scale(popScale, popScale);
		g.text(font, num, 0, 0, alpha(0xFFFFFFFF, fadeOut), true);
		g.pose().popMatrix();

		// Timer: thin line along the bottom, in the rank color (red when it's about to run out).
		if (!sample && combo > 0) {
			double left = 1 - Math.clamp((System.currentTimeMillis() - lastHitAt) / (double) timeout(), 0, 1);
			g.fill(0, s[1] - 2, (int) (s[0] * left), s[1], alpha(left < 0.3 ? 0xFFFF5050 : col, 0.9 * fadeOut));
		} else if (sample) {
			g.fill(0, s[1] - 2, (int) (s[0] * 0.7), s[1], col);
		}

		// Feed under it, like the classic meter.
		List<FeedLine> lines = FEED;
		if (sample) {
			lines = new ArrayList<>();
			lines.add(new FeedLine("SPREAD", 0xFF7FE0FF));
			lines.getLast().count = 4;
			lines.add(new FeedLine("PRISTINE 3x", PROC_COLORS[3]));
		}
		int fy = s[1] + 2;
		for (FeedLine f : lines) {
			double age = (now - f.at) / 1000.0;
			double a = sample ? 1 : Math.clamp((FEED_LIFE / 1000.0 - age) / 0.6, 0, 1) * fadeOut;
			if (a <= 0.02) continue;
			String text = "+ " + f.text + (f.count > 1 ? " x" + f.count : "");
			g.text(font, text, 2, fy, alpha(f.color, a), true);
			fy += 10;
		}
		g.pose().popMatrix();
	}

	/** Flowing rainbow border around the meter (mining ability active), with a soft outer glow. */
	private static void drawRainbowBorder(GuiGraphicsExtractor g, int w, int h, double t, double fade) {
		int perim = 2 * (w + h);
		int seg = 3;
		for (int d = 0; d < perim; d += seg) {
			double hue = (double) d / perim * 2 - t * 0.6;
			int col = 0xFF000000 | hsv(hue, 0.8f, 1f);
			int x, y, sw, sh;
			if (d < w) { x = d; y = -2; sw = Math.min(seg, w - d); sh = 2; }
			else if (d < w + h) { x = w; y = d - w; sw = 2; sh = Math.min(seg, w + h - d); }
			else if (d < 2 * w + h) { x = w - (d - w - h) - seg; y = h; sw = seg; sh = 2; }
			else { x = -2; y = h - (d - 2 * w - h) - seg; sw = 2; sh = seg; }
			g.fill(x, y, x + sw, y + sh, alpha(col, fade));
			// glow
			int gx = x < 0 ? x - 1 : x >= w ? x + 1 : x, gy = y < 0 ? y - 1 : y >= h ? y + 1 : y;
			g.fill(gx, gy, gx + sw, gy + sh, alpha(col, fade * (0.3 + 0.15 * Math.sin(t * 6 + d * 0.05))));
		}
	}

	private static void drawPopups(GuiGraphicsExtractor g, long now, double dt, boolean onScreen) {
		Font font = Minecraft.getInstance().font;
		int cx = g.guiWidth() / 2;
		int cy = (int) (g.guiHeight() * 0.3);
		if (!onScreen) pendingShards = 0; // in-world popups throw their own 3D shards
		if (pendingShards > 0) {
			for (int i = 0; i < pendingShards; i++) {
				int c = shardColor(pendingShardLevel, i);
				SHARDS.add(new Shard(cx + RANDOM.nextDouble() * 60 - 30, cy, c, 60 + 60 * Math.min(pendingShardLevel, 2)));
			}
			pendingShards = 0;
			pendingShardLevel = 0;
		}
		double t = now / 1000.0;

		// Big flash around the screen edges for 1000s and new bests.
		for (Popup p : POPUPS) {
			double age = (now - p.start()) / 1000.0;
			if ((p.level() == 2 || p.level() == 3) && age < 0.6) {
				int c = p.level() == 2 ? 0xFF000000 | hsv((t * 2), 0.7f, 1f) : 0xFFFFD700;
				double a = 0.55 * (1 - age / 0.6);
				int w = g.guiWidth(), h = g.guiHeight(), b = 6;
				g.fill(0, 0, w, b, alpha(c, a));
				g.fill(0, h - b, w, h, alpha(c, a));
				g.fill(0, 0, b, h, alpha(c, a));
				g.fill(w - b, 0, w, h, alpha(c, a));
			}
		}

		for (Iterator<Shard> it = SHARDS.iterator(); it.hasNext(); ) {
			Shard s = it.next();
			s.vy += 220 * dt;
			s.x += s.vx * dt;
			s.y += s.vy * dt;
			if (s.y > g.guiHeight() + 10) {
				it.remove();
				continue;
			}
			int sz = (int) Math.round(s.size);
			g.fill((int) s.x, (int) s.y, (int) s.x + sz, (int) s.y + sz, s.color);
		}

		for (Iterator<Popup> it = POPUPS.iterator(); it.hasNext(); ) {
			Popup p = it.next();
			double age = (now - p.start()) / 1000.0;
			if (age > p.life()) {
				it.remove();
				continue;
			}
			if (!onScreen && p.origin() != null) continue; // drawn in the world instead
			double fade = Math.clamp((p.life() - age) / 0.4, 0, 1);
			// Pop in big, settle, drift up a little.
			double pop = age < 0.15 ? 1 + (0.15 - age) * (p.level() >= 2 ? 6 : 3.5) : 1 + 0.03 * Math.sin(age * 8);
			float scale = (float) (p.scale() * pop);
			float shakeX = 0, shakeY = 0;
			if (p.level() >= 1 && p.level() <= 3 && age < 0.7) {
				float k = (float) ((0.7 - age) * (p.level() == 2 ? 8 : 4));
				shakeX = (RANDOM.nextFloat() - 0.5f) * k;
				shakeY = (RANDOM.nextFloat() - 0.5f) * k;
			}
			float tilt = p.level() == 2 ? (float) (p.tilt() * Math.cos(age * 3)) : p.tilt();
			g.pose().pushMatrix();
			g.pose().translate(cx + shakeX, (float) (cy - age * 6) + shakeY);
			g.pose().rotate(tilt);
			g.pose().scale(scale, scale);
			drawFancy(g, font, p, p.text(), 0, age, t, fade);
			if (p.sub() != null) {
				g.pose().scale(0.5f, 0.5f);
				drawFancy(g, font, p, p.sub(), 22, age, t, fade * Math.clamp((age - 0.15) / 0.2, 0, 1));
			}
			g.pose().popMatrix();
		}
	}

	/** Text centered at x = 0, one character at a time so it can be colored and waved per letter. */
	private static void drawFancy(GuiGraphicsExtractor g, Font font, Popup p, String s, int y, double age, double t,
			double fade) {
		if (fade <= 0.02) return;
		int total = font.width(s);
		int x = -total / 2;
		int n = s.length();
		for (int i = 0; i < n; i++) {
			String ch = String.valueOf(s.charAt(i));
			int col = charColor(p, i, n, age, t);
			double wave = p.level() == 0 || p.level() == 4 ? 0 : (p.level() == 2 ? 2.2 : 1.2) * Math.sin(age * 10 - i * 0.6);
			g.text(font, ch, x, (int) Math.round(y - 4 + wave), alpha(col, fade), true);
			x += font.width(ch);
		}
	}

	public static final String[] RAINBOW_MODES = {"Off", "Flowing", "Cycling", "Sparkle"};

	/** Rainbow color for letter i of n, or 0 if rainbow is off. */
	private static int rainbow(int i, double t) {
		GlassConfig cfg = GlassConfig.get();
		return rainbowColor(cfg.comboRainbow, cfg.comboRainbowSpeed, cfg.comboRainbowSpread, i, t);
	}

	/** Rainbow color (ARGB) for letter i in a rainbow mode (0 = off: returns 0). Shared with the Pristine text. */
	public static int rainbowColor(int mode, int speedPct, int spreadPct, int i, double t) {
		if (mode == 0) return 0;
		double speed = speedPct / 100.0;
		double spread = spreadPct / 100.0;
		double h = switch (mode) {
			case 2 -> t * 0.5 * speed + i * 0.015 * spread; // whole text shifts color together
			case 3 -> { // sparkle: every letter jumps to a new color now and then, with white glints
				long step = (long) Math.floor(t * 7 * speed + i * 0.37);
				long hash = (step * 0x9E3779B97F4A7C15L + i * 0xC2B2AE3D27D4EB4FL);
				hash ^= hash >>> 29;
				if ((hash & 7) == 0) yield -1.0;
				yield (hash >>> 11) % 1000 / 1000.0;
			}
			default -> t * 0.6 * speed + i * 0.07 * spread; // colors flow across the letters
		};
		return h < 0 ? 0xFFFFFFFF : 0xFF000000 | hsv(h, 0.75f, 1f);
	}

	private static int charColor(Popup p, int i, int n, double age, double t) {
		int rb = rainbow(i, t);
		if (rb != 0) {
			// New best still flashes white so it stands out.
			return p.level() == 3 && ((int) (age * 8)) % 2 == 0 ? 0xFFFFFFFF : rb;
		}
		int hue = GlassConfig.get().comboTextHue;
		if (hue > 0) {
			// Custom color: same animations, in your color.
			int base = 0xFF000000 | hsv(hue / 360f, 0.75f, 1f);
			return switch (p.level()) {
				case 1 -> blend(base, 0xFF000000 | GemModels.hueShift(base & 0xFFFFFF, 35),
						(double) i / Math.max(1, n - 1) * 0.8 + 0.2 * Math.sin(age * 7));
				case 2 -> 0xFF000000 | hsv((hue / 360.0 + 0.08 * Math.sin(t * 3 + i * 0.4)), 0.75f, 1f);
				case 3 -> ((int) (age * 8)) % 2 == 0 ? 0xFFFFFFFF : base;
				default -> {
					double sweep = (age * 2.2 % 1.6) * n - i;
					yield blend(base, 0xFFFFFFFF, 1 - Math.abs(sweep) / 2.0);
				}
			};
		}
		return switch (p.level()) {
			case 4 -> {
				double sweep = (age * 1.5 % 1.6) * n - i;
				yield blend(0xFFD8D8D8, 0xFFFFFFFF, 1 - Math.abs(sweep) / 2.0);
			}
			case 5 -> blend(0xFF60E0FF, 0xFFFFFFFF, 0.5 + 0.5 * Math.sin(age * 9 - i * 0.5));
			case 0 -> {
				int base = RANK_COLOR[Math.min(TOP_RANK - 1, rank())];
				double sweep = (age * 2.2 % 1.6) * n - i;
				yield blend(base, 0xFFFFFFFF, 1 - Math.abs(sweep) / 2.0);
			}
			case 1 -> blend(0xFFFFD700, 0xFFFF8020, (double) i / Math.max(1, n - 1) * 0.8 + 0.2 * Math.sin(age * 7));
			case 2 -> 0xFF000000 | hsv((t * 0.8 + i * 0.07), 0.75f, 1f);
			default -> ((int) (age * 8)) % 2 == 0 ? 0xFFFFFFFF : 0xFFFFD700;
		};
	}

	// ---------------------------------------------------------------- in the world

	/** How high above the mined block the combo text floats (the coin text sits lower). */
	private static final double TEXT_LIFT = 1.35;
	/** Sideways shift (camera right), so the combo text sits beside the coin text instead of on top of it. */
	private static final double TEXT_SIDE = 1.15;
	/** Which side the next popup goes to. */
	private static int nextSide = 1;

	private static final class WShard {
		double x, y, z, vx, vy, vz;
		final int color;
		final double size;
		final long born = System.currentTimeMillis();

		WShard(net.minecraft.world.phys.Vec3 o, int color, double speed) {
			x = o.x;
			y = o.y;
			z = o.z;
			double a = RANDOM.nextDouble() * Math.PI * 2;
			double up = RANDOM.nextDouble() * 2 - 1;
			double h = Math.sqrt(1 - up * up);
			double s = speed * (0.5 + RANDOM.nextDouble() * 0.7);
			vx = Math.cos(a) * h * s;
			vz = Math.sin(a) * h * s;
			vy = up * s + speed * 0.5;
			this.color = color;
			size = 0.03 + RANDOM.nextDouble() * 0.05;
		}
	}

	private static final List<WShard> WSHARDS = new ArrayList<>();
	private static long lastWorldFrame;

	private static void spawnWorldShards(net.minecraft.world.phys.Vec3 origin, int level, int n) {
		if (!GlassConfig.get().comboWorld) return;
		net.minecraft.world.phys.Vec3 c = origin.add(0, TEXT_LIFT, 0);
		for (int i = 0; i < n && WSHARDS.size() < 400; i++) {
			WShard s = new WShard(c, shardColor(level, i), 2.5 + 1.3 * Math.min(level, 2));
			WSHARDS.add(s);
		}
	}

	/** Shard colors: follow the custom text color if one is set. */
	private static int shardColor(int level, int i) {
		if (GlassConfig.get().comboRainbow > 0) return 0xFF000000 | hsv(RANDOM.nextFloat(), 0.75f, 1f);
		int hue = GlassConfig.get().comboTextHue;
		if (hue > 0) {
			int base = 0xFF000000 | hsv(hue / 360f, 0.75f, 1f);
			return i % 3 == 0 ? 0xFFFFFFFF : base;
		}
		return switch (level) {
			case 0 -> RANK_COLOR[Math.min(TOP_RANK - 1, rank())];
			case 1 -> i % 2 == 0 ? 0xFFFFD700 : 0xFFFF9020;
			case 3 -> i % 3 == 0 ? 0xFFFFFFFF : 0xFFFFD700;
			case 4 -> i % 2 == 0 ? 0xFFFFFFFF : 0xFFB0B0B0;
			case 5 -> i % 2 == 0 ? 0xFF60E0FF : 0xFFFFFFFF;
			default -> 0xFF000000 | hsv(RANDOM.nextFloat(), 0.75f, 1f);
		};
	}

	/** Combo popups or shards to draw in the world. */
	public static boolean hasWorld() {
		if (!GlassConfig.get().comboWorld || PowderCombo.hidesGemMeters()) return false;
		if (!WSHARDS.isEmpty()) return true;
		for (Popup p : POPUPS) if (p.origin() != null) return true;
		return false;
	}

	/** Call inside a gizmo collection, every frame: big tilted combo text above the block, rays, rings, shards. */
	public static void drawWorld(net.minecraft.client.Camera camera) {
		GlassConfig cfg = GlassConfig.get();
		long nowNs = System.nanoTime();
		double dt = lastWorldFrame == 0 ? 0 : Math.min(0.05, (nowNs - lastWorldFrame) / 1e9);
		lastWorldFrame = nowNs;
		if (!cfg.comboWorld || !cfg.comboEnabled || PowderCombo.hidesGemMeters()) return;
		long now = System.currentTimeMillis();
		double t = now / 1000.0;
		net.minecraft.world.phys.Vec3 cam = camera.position();
		org.joml.Vector3fc l = camera.leftVector();
		org.joml.Vector3fc u = camera.upVector();
		net.minecraft.world.phys.Vec3 right = new net.minecraft.world.phys.Vec3(-l.x(), -l.y(), -l.z());
		net.minecraft.world.phys.Vec3 up = new net.minecraft.world.phys.Vec3(u.x(), u.y(), u.z());
		net.minecraft.world.phys.Vec3 flatRight = new net.minecraft.world.phys.Vec3(right.x, 0, right.z);
		flatRight = flatRight.lengthSqr() < 1e-4 ? net.minecraft.world.phys.Vec3.ZERO : flatRight.normalize();

		for (Iterator<WShard> it = WSHARDS.iterator(); it.hasNext(); ) {
			WShard s = it.next();
			double age = (now - s.born) / 1000.0;
			if (age > 1.8) {
				it.remove();
				continue;
			}
			s.vy -= 9 * dt;
			s.vx *= 1 - dt * 0.8;
			s.vz *= 1 - dt * 0.8;
			s.x += s.vx * dt;
			s.y += s.vy * dt;
			s.z += s.vz * dt;
			double sz = s.size * (1 - age / 1.8 * 0.6);
			int a = (int) (255 * Math.clamp((1.8 - age) / 0.5, 0, 1));
			Gizmos.cuboid(new net.minecraft.world.phys.AABB(s.x - sz, s.y - sz, s.z - sz, s.x + sz, s.y + sz, s.z + sz),
					GizmoStyle.fill((a << 24) | (s.color & 0xFFFFFF)));
		}

		for (Popup p : POPUPS) {
			if (p.origin() == null) continue;
			double age = (now - p.start()) / 1000.0;
			if (age > p.life()) continue;
			int lv = p.level();
			double fade = Math.clamp((p.life() - age) / 0.4, 0, 1);
			double rise = Math.min(1, age / 0.5);
			rise = 1 - (1 - rise) * (1 - rise);
			net.minecraft.world.phys.Vec3 pos = p.origin().add(0, TEXT_LIFT - 0.4 + 0.4 * rise, 0)
					.add(flatRight.scale(TEXT_SIDE * p.side()));
			double dist = Math.sqrt(pos.distanceToSqr(cam));
			double pop = age < 0.18 ? 1 + (0.18 - age) * (lv == 2 || lv == 3 ? 7 : 4) : 1 + 0.04 * Math.sin(age * 8);
			float scale = (float) (TextGizmo.Style.DEFAULT_SCALE * Math.max(0.7, dist / 7.0) * p.scale() * 0.85 * pop);
			if (lv >= 1 && lv <= 3 && age < 0.7) {
				double k = (0.7 - age) * (lv == 2 ? 0.09 : 0.05) * Math.max(1, dist / 7.0);
				pos = pos.add(right.scale((RANDOM.nextDouble() - 0.5) * k)).add(up.scale((RANDOM.nextDouble() - 0.5) * k));
			}
			double tilt = lv == 2 ? p.tilt() * Math.cos(age * 3) : p.tilt();
			int alphaByte = Math.max(8, (int) (255 * fade));
			double wobble = lv == 4 ? 0 : lv == 0 ? 0.6 : lv == 2 ? 2.6 : 1.5;
			PristineFx.drawTilted(p.text(), pos, scale, tilt, camera, alphaByte,
					(i, n) -> charColor(p, i, n, age, t), i -> wobble * Math.sin(age * 10 - i * 0.6));
			if (p.sub() != null) {
				double subFade = fade * Math.clamp((age - 0.15) / 0.2, 0, 1);
				if (subFade > 0.03) {
					double lineH = scale * 11 / 16.0;
					PristineFx.drawTilted(p.sub(), pos.subtract(up.scale(lineH * 1.05)), scale * 0.5f, tilt * 0.6, camera,
							Math.max(8, (int) (255 * subFade)), (i, n) -> charColor(p, i, n, age, t), null);
				}
			}

			// Light rays bursting out behind the text (spinning), longer and more of them for bigger ones.
			double rayT = age / (lv == 0 ? 0.45 : 0.9);
			if (rayT < 1) {
				int rays = new int[] {8, 14, 22, 16, 6, 6}[lv];
				double len = (lv == 0 ? 0.55 : 0.8 + 0.3 * lv) * Math.max(0.8, dist / 7.0) * Math.sin(rayT * Math.PI);
				for (int i = 0; i < rays; i++) {
					double ang = i * Math.PI * 2 / rays + age * (lv == 2 ? 2.0 : 1.0);
					net.minecraft.world.phys.Vec3 dir = right.scale(Math.cos(ang)).add(up.scale(Math.sin(ang)));
					double inner = 0.35 * Math.max(0.8, dist / 7.0);
					int col = lv == 2 ? 0xFF000000 | hsv((t + (double) i / rays), 0.7f, 1f)
							: charColor(p, i, rays, age, t);
					int a = (int) (200 * (1 - rayT));
					Gizmos.line(pos.add(dir.scale(inner)), pos.add(dir.scale(inner + len)), (a << 24) | (col & 0xFFFFFF),
							lv >= 2 ? 4f : 2.5f).setAlwaysOnTop();
				}
			}

			// 250+ and new best: rings sweeping out along the ground.
			if (lv >= 1 && lv <= 3) {
				int rings = lv == 2 ? 3 : lv == 3 ? 2 : 1;
				for (int i = 0; i < rings; i++) {
					double rt = age - i * 0.22;
					if (rt < 0 || rt > 1.1) continue;
					double radius = 0.4 + rt * (lv == 2 ? 6 : 4);
					int a = (int) (230 * (1 - rt / 1.1));
					int col = lv == 2 ? hsv((t * 0.9 + i * 0.3), 0.7f, 1f) : lv == 3 ? 0xFFE060 : 0xFFB030;
					Gizmos.circle(p.origin().add(0, -0.45, 0), (float) radius, GizmoStyle.stroke((a << 24) | col, 3f));
				}
			}
			// 1000 and new best: a pillar of light shooting up through the text.
			if ((lv == 2 || lv == 3) && age < 1.6) {
				double beam = Math.min(1, age / 0.25) * (lv == 2 ? 18 : 12);
				int lines = lv == 2 ? 8 : 4;
				for (int i = 0; i < lines; i++) {
					double ang = age * 2.5 + i * Math.PI * 2 / lines;
					double r = 0.15 + 0.06 * Math.sin(age * 9 + i);
					net.minecraft.world.phys.Vec3 base = p.origin().add(Math.cos(ang) * r, -0.4, Math.sin(ang) * r);
					int col = lv == 2 ? hsv((t * 0.7 + (double) i / lines), 0.65f, 1f) : (i % 2 == 0 ? 0xFFD700 : 0xFFFFFF);
					int a = (int) (210 * Math.clamp((1.6 - age) / 0.6, 0, 1));
					Gizmos.line(base, base.add(0, beam, 0), (a << 24) | col, 4f);
				}
			}
		}
	}

	private static int blend(int a, int b, double f) {
		f = Math.clamp(f, 0, 1);
		int r = (int) (((a >> 16) & 0xFF) * (1 - f) + ((b >> 16) & 0xFF) * f);
		int gg = (int) (((a >> 8) & 0xFF) * (1 - f) + ((b >> 8) & 0xFF) * f);
		int bl = (int) ((a & 0xFF) * (1 - f) + (b & 0xFF) * f);
		return 0xFF000000 | (r << 16) | (gg << 8) | bl;
	}

	/** Menu preview: play a milestone of this level (0 normal, 1 = 250, 2 = 1000, 3 = new best). */
	public static void preview(int level) {
		int best = Math.max(GlassConfig.get().comboBest, 99);
		if (level == 4) {
			showPopup(4, "COMBO OVER", String.format(Locale.ROOT, "reached %,d  -  best %,d", best - 20, best), 1.8f,
					2.6, 6, best - 20);
			PristineFx.comboSound(4, best - 20);
			return;
		}
		if (level == 5) {
			showPopup(5, "ONLY 7 MORE", "to beat your best!", 1.5f, 1.8, 8, best - 7);
			PristineFx.comboSound(5, 7);
			return;
		}
		int value = switch (level) {
			case 1 -> 250;
			case 2 -> 1000;
			case 3 -> Math.max(GlassConfig.get().comboBest, 99) + 1;
			default -> STEPS[Math.clamp(GlassConfig.get().comboStep, 0, STEPS.length - 1)];
		};
		popup(level, value, Math.max(GlassConfig.get().comboBest, 99));
		PristineFx.comboSound(level, value);
	}
}
