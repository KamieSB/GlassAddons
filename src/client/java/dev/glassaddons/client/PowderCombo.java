package dev.glassaddons.client;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

/**
 * Hardstone combo for powder mining, separate from the gemstone combo: +1 for every hard stone you break in the Crystal
 * Hollows. Also counts the treasure chests you dig up, how many blocks it has been since the last one, and the powder
 * from them. Makes no sounds. Also knows when you're powder mining, to hide highlights and the gemstone meters.
 */
public final class PowderCombo {
	private PowderCombo() {}

	private static final String[] RANK_LETTER = {"D", "C", "B", "A", "S", "SS", "SSS"};
	/** Combo needed for each rank (hard stone breaks fast: a few hundred a minute or more). */
	private static final int[] RANK_AT = {0, 100, 300, 750, 1500, 3000, 6000};
	private static final int[] RANK_COLOR = {0xFFA8A8A8, 0xFF5EC8FF, 0xFF6BE58A, 0xFFFFD84D, 0xFFFF9A3C, 0xFFFF4F6A,
			0xFFFF6BF0};
	private static final int TOP = RANK_AT.length - 1;
	private static final int PINK = 0xFFFF7BF5, GOLD = 0xFFFFD700;
	private static final int W = 150, H = 62;

	private static int combo, chests, sinceChest;
	private static long powder;
	private static boolean beatBest;
	private static long lastHitAt, bumpAt, rankAt, chestAt, openedAt;
	/** A chest was dug up and not opened yet. */
	private static boolean waiting;
	private static int ended;
	private static long endedAt;

	/** Blocks you were hitting lately, and when (the server breaks them a moment later, you may be on the next one). */
	private static final Map<Long, Long> TARGETS = new LinkedHashMap<>();
	/** Blocks counted lately (one break can be seen twice). */
	private static final Map<Long, Long> COUNTED = new LinkedHashMap<>();

	public static int combo() {
		return combo;
	}

	public static int chests() {
		return chests;
	}

	public static int sinceChest() {
		return sinceChest;
	}

	public static long powder() {
		return powder;
	}

	public static boolean waiting() {
		return waiting;
	}

	private static int rankOf(int c) {
		int r = 0;
		for (int i = 0; i < RANK_AT.length; i++) if (c >= RANK_AT[i]) r = i;
		return r;
	}

	private static boolean active() {
		return GlassConfig.get().enabled && GlassConfig.get().powderCombo && Powder.inHollows();
	}

	/** Hard stone breaks are followed for the combo, and to know that you're powder mining. */
	private static boolean watching() {
		GlassConfig cfg = GlassConfig.get();
		return cfg.enabled && Powder.inHollows() && (cfg.powderCombo || cfg.powderNoHighlights || cfg.powderNoGemMeters);
	}

	// ---------------------------------------------------------------- are you powder mining?

	/** This many hard stone blocks within MINING_WINDOW = powder mining (not just digging to a vein). */
	private static final int MINING_BLOCKS = 20;
	private static final long MINING_WINDOW = 10_000;
	/** You're done when you haven't broken hard stone or found a chest for this long. */
	private static final long MINING_LASTS = 15_000;
	private static final java.util.ArrayDeque<Long> MINED = new java.util.ArrayDeque<>();
	private static long miningUntil;

	public static boolean powderMining() {
		return Powder.inHollows() && System.currentTimeMillis() < miningUntil;
	}

	/** Whether boxes, block counts and the path are hidden right now (setting). */
	public static boolean hidesHighlights() {
		return GlassConfig.get().powderNoHighlights && powderMining();
	}

	/** Whether the gemstone combo and style meters are off right now (setting). */
	public static boolean hidesGemMeters() {
		return GlassConfig.get().powderNoGemMeters && powderMining();
	}

	private static void mined(long t) {
		MINED.add(t);
		while (!MINED.isEmpty() && t - MINED.peek() > MINING_WINDOW) MINED.poll();
		if (MINED.size() >= MINING_BLOCKS || t < miningUntil) miningUntil = t + MINING_LASTS;
	}

	/** For tests: as if you stopped a while ago. */
	public static void stopMiningNow() {
		MINED.clear();
		miningUntil = 0;
	}

	/** Hard stone in the Crystal Hollows: stone and cyan terracotta. */
	public static boolean isHardstone(BlockState s) {
		if (s == null) return false;
		return switch (BuiltInRegistries.BLOCK.getKey(s.getBlock()).getPath()) {
			case "stone", "infested_stone", "cyan_terracotta" -> true;
			default -> false;
		};
	}

	// ---------------------------------------------------------------- breaks

	/** You started hitting this block. */
	public static void onTarget(BlockPos pos) {
		if (!watching()) return;
		TARGETS.put(pos.asLong(), System.currentTimeMillis());
	}

	/** You broke a block yourself (client side; hard stone you can instamine breaks this way). */
	public static void onBroken(BlockPos pos, BlockState state) {
		if (watching() && isHardstone(state)) count(pos.asLong());
	}

	/** A block changed: hard stone you were just hitting that's gone = you broke it. */
	public static void onBlockChanged(BlockPos pos, BlockState oldState, BlockState newState) {
		if (!watching() || !isHardstone(oldState) || isHardstone(newState)) return;
		Long at = TARGETS.get(pos.asLong());
		if (at != null && System.currentTimeMillis() - at <= 1500) count(pos.asLong());
	}

	private static void count(long pos) {
		long t = System.currentTimeMillis();
		Long seen = COUNTED.get(pos);
		if (seen != null && t - seen < 1000) return;
		COUNTED.put(pos, t);
		mined(t);
		if (!active()) return;
		if (combo == 0) {
			chests = 0;
			sinceChest = 0;
			powder = 0;
			beatBest = false;
			rankAt = t;
		}
		int before = combo++;
		sinceChest++;
		lastHitAt = Math.max(lastHitAt, t); // finding a chest gives extra time: keep it
		bumpAt = t;
		GlassConfig cfg = GlassConfig.get();
		if (rankOf(combo) > rankOf(before)) rankAt = t;
		if (combo > cfg.powderComboBest) {
			beatBest = true;
			cfg.powderComboBest = combo;
		}
	}

	// ---------------------------------------------------------------- chests

	/** "You uncovered a treasure chest!" */
	public static void onChestFound() {
		long t = System.currentTimeMillis();
		miningUntil = t + MINING_LASTS;
		if (!active()) return;
		chests++;
		sinceChest = 0;
		chestAt = t;
		waiting = true;
		// Opening it takes a moment: don't lose the combo over it.
		if (combo > 0) lastHitAt = t + 10_000;
	}

	public static void onChestOpened(Powder.Chest c) {
		waiting = false;
		miningUntil = System.currentTimeMillis() + MINING_LASTS;
		if (!active()) return;
		powder += c.powder();
		openedAt = System.currentTimeMillis();
		if (combo > 0) lastHitAt = openedAt;
	}

	// ---------------------------------------------------------------- tick

	private static long timeout() {
		return GlassConfig.get().powderComboTimeout * 1000L;
	}

	public static void tick(Minecraft mc) {
		if (!watching()) {
			clear();
			stopMiningNow();
			return;
		}
		long t = System.currentTimeMillis();
		if (mc.options.keyAttack.isDown() && mc.hitResult instanceof BlockHitResult hit
				&& hit.getType() == HitResult.Type.BLOCK) {
			onTarget(hit.getBlockPos());
		}
		TARGETS.values().removeIf(at -> t - at > 1500);
		COUNTED.values().removeIf(at -> t - at > 1000);
		if (waiting && t - chestAt > 60_000) waiting = false; // it's gone
		if (combo > 0 && t - lastHitAt > timeout()) end(t);
	}

	private static void end(long t) {
		ended = combo;
		endedAt = t;
		combo = 0;
		waiting = false;
		lastHitAt = 0;
		GlassConfig.get().save();
	}

	public static void clear() {
		combo = 0;
		ended = 0;
		chests = 0;
		sinceChest = 0;
		powder = 0;
		waiting = false;
		lastHitAt = 0;
		TARGETS.clear();
		COUNTED.clear();
	}

	/** For tests: let the combo run out now. */
	public static void expireNow() {
		lastHitAt = System.currentTimeMillis() - timeout() - 1;
	}

	// ---------------------------------------------------------------- drawing

	public static int[] position(int screenW, int screenH) {
		GlassConfig cfg = GlassConfig.get();
		int w = Math.round(W * cfg.powderScale), h = Math.round(H * cfg.powderScale);
		int x = Math.clamp(Math.round(cfg.powderX * screenW), 0, Math.max(0, screenW - w));
		int y = Math.clamp(Math.round(cfg.powderY * screenH), 0, Math.max(0, screenH - h));
		return new int[] {x, y, w, h};
	}

	private static int alpha(int argb, double a) {
		return ((int) ((argb >>> 24) * Math.clamp(a, 0, 1)) << 24) | (argb & 0xFFFFFF);
	}

	/** HUD callback. */
	public static void render(GuiGraphicsExtractor g, DeltaTracker delta) {
		if (!active() || Minecraft.getInstance().gui.screen() instanceof TrackerEditScreen) return;
		draw(g, false);
	}

	/** The meter. sample = made-up numbers (for the move screen). */
	public static void draw(GuiGraphicsExtractor g, boolean sample) {
		GlassConfig cfg = GlassConfig.get();
		Font font = Minecraft.getInstance().font;
		long t = System.currentTimeMillis();
		int shown = sample ? 824 : combo;
		double fade = 1;
		boolean over = !sample && combo == 0;
		if (over) {
			if (ended == 0) return;
			double age = (t - endedAt) / 1000.0;
			if (age > 2) {
				ended = 0;
				return;
			}
			fade = Math.clamp((2 - age) / 0.6, 0, 1);
			shown = ended;
		}
		int r = rankOf(shown);
		int col = r >= TOP ? 0xFF000000 | java.awt.Color.HSBtoRGB((float) (t % 2000 / 2000.0), 0.55f, 1f) : RANK_COLOR[r];
		int[] p = position(g.guiWidth(), g.guiHeight());
		g.pose().pushMatrix();
		g.pose().translate(p[0], p[1]);
		g.pose().scale(cfg.powderScale, cfg.powderScale);

		g.fill(0, 0, W, H, alpha(0x90000000, fade));
		g.fill(0, 0, 2, H, alpha(col, fade));
		double sinceChestFound = (t - chestAt) / 1000.0, sinceOpened = (t - openedAt) / 1000.0;
		if (!sample && sinceChestFound < 0.6) g.fill(0, 0, W, H, alpha(GOLD, 0.45 * (1 - sinceChestFound / 0.6)));
		if (!sample && sinceOpened < 0.6) g.fill(0, 0, W, H, alpha(PINK, 0.4 * (1 - sinceOpened / 0.6)));

		// Rank letter (or your own picture), popping in.
		double sinceRank = sample ? 1 : (t - rankAt) / 1000.0;
		float pop = sinceRank < 0.2 ? (float) (1 + (0.2 - sinceRank) * 3) : 1f;
		String letter = RANK_LETTER[r];
		int lw = CustomIcons.draw(g, "powder", letter, 7, 4, 26, 44, pop, cfg.powderScale, fade);
		if (lw == 0) {
			float big = letter.length() >= 3 ? 2.2f : 3f;
			g.pose().pushMatrix();
			g.pose().translate(8, letter.length() >= 3 ? 8 : 6);
			g.pose().scale(big * pop, big * pop);
			g.text(font, letter, 0, 0, alpha(col, fade), true);
			g.pose().popMatrix();
			lw = (int) (font.width(letter) * big);
		}
		int x = 8 + Math.max(lw, 18) + 6;

		// Count, bouncing on every block.
		g.text(font, over ? "HARDSTONE ENDED" : "HARDSTONE", x, 5, alpha(0xFFB0B0B0, fade), true);
		if (sample || Powder.doubled()) {
			g.text(font, "2x", W - 5 - font.width("2x"), 5, alpha(PINK, fade), true);
		}
		String count = String.format(Locale.ROOT, "%,dx", shown);
		double sinceBump = sample ? 1 : (t - bumpAt) / 1000.0;
		float cs = 1.7f * (sinceBump < 0.1 ? (float) (1 + 0.18 * (1 - sinceBump / 0.1)) : 1f);
		g.pose().pushMatrix();
		g.pose().translate(x, 16);
		g.pose().scale(cs, cs);
		g.text(font, count, 0, 0, alpha(0xFFFFFFFF, fade), true);
		g.pose().popMatrix();

		// Progress to the next rank.
		double frac = r >= TOP ? 1 : (shown - RANK_AT[r]) / (double) (RANK_AT[r + 1] - RANK_AT[r]);
		g.fill(8, 34, W - 8, 36, alpha(0x60FFFFFF, fade));
		g.fill(8, 34, 8 + (int) ((W - 16) * Math.clamp(frac, 0, 1)), 36, alpha(col, fade));

		// Chests.
		int nChests = sample ? 6 : chests;
		long nPowder = sample ? 4_310 : powder;
		if (!sample && waiting) {
			int icon = CustomIcons.drawSingle(g, "chest", 8, 38, 11, cfg.powderScale, fade);
			boolean flash = t / 250 % 2 == 0;
			g.text(font, "TREASURE CHEST!", 8 + (icon > 0 ? icon + 3 : 0), 40, alpha(flash ? 0xFFFFFFFF : GOLD, fade), true);
		} else {
			int icon = CustomIcons.drawSingle(g, "chest", 8, 38, 11, cfg.powderScale, fade);
			String cs1 = nChests + (icon > 0 ? "" : nChests == 1 ? " chest" : " chests");
			int cx = 8 + (icon > 0 ? icon + 3 : 0);
			g.text(font, cs1, cx, 40, alpha(GOLD, fade), true);
			if (nPowder > 0) {
				g.text(font, "+" + PristineFx.formatCoins(nPowder) + " powder", cx + font.width(cs1) + 6, 40, alpha(PINK, fade), true);
			}
		}
		String since = String.format(Locale.ROOT, "%,d since chest", sample ? 57 : sinceChest);
		g.text(font, since, 8, 50, alpha(0xFF909090, fade), true);
		String best = String.format(Locale.ROOT, "best %,d", sample ? Math.max(cfg.powderComboBest, 1_290) : cfg.powderComboBest);
		if (font.width(since) + font.width(best) + 20 <= W) {
			g.text(font, best, W - 6 - font.width(best), 50, alpha(beatBest && !over ? GOLD : 0xFF707070, fade), true);
		}

		// Time left.
		double left = sample ? 0.7 : over ? 0 : 1 - Math.clamp((t - lastHitAt) / (double) timeout(), 0, 1);
		g.fill(2, H - 2, 2 + (int) ((W - 2) * left), H, alpha(left < 0.3 ? 0xFFFF5050 : col, 0.9 * fade));
		g.pose().popMatrix();
	}
}
