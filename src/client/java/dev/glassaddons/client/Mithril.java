package dev.glassaddons.client;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gizmos.Gizmos;
import net.minecraft.gizmos.TextGizmo;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.scores.DisplaySlot;
import net.minecraft.world.scores.Objective;
import net.minecraft.world.scores.PlayerScoreEntry;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.Scoreboard;

/**
 * Rough Mithril Powder per block. Hypixel never says what one block gave, only your total (sidebar / tab list). So: every
 * mithril block that breaks because of you is counted, Mining Spread included, and whenever the total goes up the gain is
 * shared out over the blocks broken since. The kinds of mithril are worth different amounts (1, 2 or 5 before buffs, per
 * the Hypixel SkyBlock wiki) and some perks add a flat bit to every block, so powder = perBase x worth + perBlock, and
 * those two numbers are fitted to your last few hundred blocks.
 */
public final class Mithril {
	private Mithril() {}

	// ---------------------------------------------------------------- blocks

	/** Powder before buffs; 0 = not mithril. Gray wool and cyan terracotta are just hard stone in the Crystal Hollows. */
	public static int worth(BlockState s, boolean hollows) {
		if (s == null) return 0;
		return switch (BuiltInRegistries.BLOCK.getKey(s.getBlock()).getPath()) {
			case "gray_wool", "cyan_terracotta" -> hollows ? 0 : 1;
			case "prismarine", "prismarine_bricks", "dark_prismarine" -> 2;
			case "light_blue_wool" -> 5;
			default -> 0;
		};
	}

	private static boolean titanium(BlockState s) {
		return s != null && BuiltInRegistries.BLOCK.getKey(s.getBlock()).getPath().equals("polished_diorite");
	}

	/** On an island with mithril (tab list area; without one: your powder total is on screen). */
	private static boolean onIsland, hollows;

	private static boolean active() {
		return GlassConfig.get().enabled && wanted() && onIsland;
	}

	private static boolean wanted() {
		return GlassConfig.get().mithrilPopups || GlassConfig.get().mithrilSound;
	}

	// ---------------------------------------------------------------- which breaks are yours

	private static final long TARGET_MS = 1500;
	/** Mining Spread breaks blocks close to yours, at about the same moment (a bit before or after). */
	private static final int SPREAD_RANGE = 6;
	private static final long SPREAD_MS = 600;

	private record Gone(BlockPos pos, int worth, boolean own, long at) {}

	private static final Map<Long, Long> TARGETS = new HashMap<>();
	/** Mithril that vanished and may be yours. */
	private static final List<Gone> VANISHED = new ArrayList<>();
	/** Your own recent breaks. */
	private static final List<Gone> OWN = new ArrayList<>();
	private static final Map<Long, Long> COUNTED = new HashMap<>();
	private static int counted;

	/** For tests: blocks counted so far (yours + spread). */
	public static int counted() {
		return counted;
	}

	private static long now() {
		return System.currentTimeMillis();
	}

	/** You're hitting this block. */
	public static void onTarget(BlockPos pos) {
		if (active()) TARGETS.put(pos.asLong(), now());
	}

	/** Every client-side block change comes through here. */
	public static void onBlockChanged(BlockPos pos, BlockState oldState, BlockState newState) {
		if (!active()) return;
		int worth = worth(oldState, hollows);
		if (worth == 0 || worth(newState, hollows) > 0 || titanium(newState)) return;
		long t = now();
		Long seen = COUNTED.get(pos.asLong());
		if (seen != null && t - seen < 1000) return; // one break seen twice
		Long hit = TARGETS.get(pos.asLong());
		Gone g = new Gone(pos.immutable(), worth, hit != null && t - hit <= TARGET_MS, t);
		VANISHED.add(g);
		if (g.own()) OWN.add(g);
	}

	private static void sortOut(long t) {
		OWN.removeIf(g -> t - g.at() > SPREAD_MS * 2);
		for (Iterator<Gone> it = VANISHED.iterator(); it.hasNext();) {
			Gone g = it.next();
			boolean mine = g.own();
			for (int i = 0; i < OWN.size() && !mine; i++) {
				Gone o = OWN.get(i);
				mine = Math.abs(o.at() - g.at()) <= SPREAD_MS && o.pos().distChessboard(g.pos()) <= SPREAD_RANGE;
			}
			if (mine) {
				it.remove();
				count(g, t);
			} else if (t - g.at() > SPREAD_MS) {
				it.remove(); // somebody else's
			}
		}
	}

	private static void count(Gone g, long t) {
		counted++;
		COUNTED.put(g.pos().asLong(), g.at());
		WAITING.add(g);
		lastBreakAt = t;
		sound(g);
		if (!GlassConfig.get().mithrilPopups) return;
		POPUPS.add(new Popup(Vec3.atCenterOf(g.pos()), "+" + format(estimate(g.worth())), color(g.worth()), System.nanoTime()));
		while (POPUPS.size() > MAX_POPUPS) POPUPS.removeFirst();
	}

	// ---------------------------------------------------------------- break sounds

	private static final int MAX_SPREAD_SOUNDS = 6;
	/** Mining Spread breaks everything at once: its sounds are played one per tick, climbing a little. */
	private static final ArrayDeque<BlockPos> SPREAD_SOUNDS = new ArrayDeque<>();
	private static int spreadStep;

	private static void sound(Gone g) {
		GlassConfig cfg = GlassConfig.get();
		if (!cfg.mithrilSound) return;
		if (g.own()) {
			spreadStep = 0;
			PristineFx.mithrilSound(Vec3.atCenterOf(g.pos()), 1f, 1f);
		} else if (cfg.mithrilSoundSpread && SPREAD_SOUNDS.size() < MAX_SPREAD_SOUNDS) {
			SPREAD_SOUNDS.add(g.pos());
		}
	}

	private static void spreadSound() {
		BlockPos p = SPREAD_SOUNDS.poll();
		if (p != null) PristineFx.mithrilSound(Vec3.atCenterOf(p), 0.6f, 1 + 0.06f * Math.min(++spreadStep, 6));
	}

	/** Whether a block breaking here is mithril of yours, so its normal sound is replaced. */
	public static boolean replacesSound(BlockPos pos) {
		if (!active()) return false;
		long key = pos.asLong();
		Minecraft mc = Minecraft.getInstance();
		boolean there = mc.level != null && worth(mc.level.getBlockState(pos), hollows) > 0;
		if (!there && !COUNTED.containsKey(key) && VANISHED.stream().noneMatch(g -> g.pos().equals(pos))) return false;
		if (TARGETS.containsKey(key) || COUNTED.containsKey(key)) return true;
		long t = now();
		return OWN.stream().anyMatch(o -> t - o.at() <= SPREAD_MS && o.pos().distChessboard(pos) <= SPREAD_RANGE);
	}

	// ---------------------------------------------------------------- your total

	private static final Pattern TOTAL = Pattern.compile("(?:᠅ ?)?Mithril(?: Powder)?: ?(?:᠅ ?)?([\\d,]+)");
	private static long total = -1;
	private static long totalSeenAt;

	/** A sidebar / tab list line: your Mithril Powder total, or -1. */
	public static long parseTotal(String line) {
		// Hypixel hides emojis in the middle of sidebar lines: keep only what the line is made of.
		String s = Powder.clean(line).replaceAll("[^\\p{L}\\p{N}᠅:, ]", "").strip();
		Matcher m = TOTAL.matcher(s);
		if (!m.matches()) return -1;
		try {
			return Long.parseLong(m.group(1).replace(",", ""));
		} catch (NumberFormatException e) {
			return -1;
		}
	}

	private static void read(Minecraft mc) {
		String area = Powder.testArea;
		long found = -1;
		if (mc.getConnection() != null) {
			for (PlayerInfo info : mc.getConnection().getListedOnlinePlayers()) {
				Component name = info.getTabListDisplayName();
				if (name == null) continue;
				String s = Powder.clean(name.getString());
				if (area == null && s.toLowerCase(Locale.ROOT).startsWith("area:")) area = s;
				if (found < 0) found = parseTotal(s);
			}
		}
		// The sidebar updates more often than the tab list: prefer it.
		Scoreboard sb = mc.level.getScoreboard();
		Objective side = sb.getDisplayObjective(DisplaySlot.SIDEBAR);
		if (side != null) {
			for (PlayerScoreEntry e : sb.listPlayerScores(side)) {
				long v = parseTotal(PlayerTeam.formatNameForTeam(sb.getPlayersTeam(e.owner()), e.ownerName()).getString());
				if (v >= 0) found = v;
			}
		}
		long t = now();
		if (found >= 0) totalSeenAt = t;
		String a = area == null ? null : area.toLowerCase(Locale.ROOT);
		hollows = a != null ? a.contains("crystal hollows") : Powder.inHollows();
		onIsland = a != null ? hollows || a.contains("dwarven mines") || a.contains("glacite")
				: hollows || t - totalSeenAt < 10_000;
		if (found >= 0) onTotal(found, t);
	}

	// ---------------------------------------------------------------- learning

	/** The total on screen is a moment behind the blocks. */
	private static final long TOTAL_LAG = 700;
	/** Look at the gain once this many blocks went into it: single blocks are too noisy. */
	private static final int SAMPLE_BLOCKS = 12;
	/** Older blocks slowly stop counting (roughly the last few hundred matter), so new buffs show up. */
	private static final double KEEP = 0.93;
	/** How strongly to hold on to the starting guess. */
	private static final double PRIOR = 30;
	/** No mithril block gives more than this, even with every buff. */
	private static final double MAX_PER_BLOCK = 60;

	private static final ArrayDeque<Gone> WAITING = new ArrayDeque<>();
	private static long lastBreakAt;
	private static int sampleWorth, sampleBlocks;
	private static long sampleGain;
	private static int oddSamples;
	/** Sums for the fit: worth x worth, worth x blocks, blocks x blocks, worth x gain, blocks x gain. */
	private static double ww, wn, nn, wg, ng;
	/** Starting guess of this session; -1 = not set yet. */
	private static double guessBase = -1, guessBlock;

	private static void startGuess() {
		if (guessBase >= 0) return;
		GlassConfig cfg = GlassConfig.get();
		if (cfg.mithrilLearned > 0) {
			guessBase = cfg.mithrilPerBase;
			guessBlock = cfg.mithrilPerBlock;
		} else { // your powder buff, and +1 base powder from Core of the Mountain
			guessBase = guessBlock = 1 + Powder.buff() / 100;
			cfg.mithrilPerBase = (float) guessBase;
			cfg.mithrilPerBlock = (float) guessBlock;
		}
	}

	/** Estimated powder for a block of this worth, right now (2x Powder included). */
	public static double estimate(int worth) {
		startGuess();
		GlassConfig cfg = GlassConfig.get();
		return Math.max(1, cfg.mithrilPerBase * worth + cfg.mithrilPerBlock) * (Powder.doubled() ? 2 : 1);
	}

	private static void onTotal(long v, long t) {
		while (!WAITING.isEmpty() && t - WAITING.peek().at() > TOTAL_LAG) {
			sampleWorth += WAITING.poll().worth();
			sampleBlocks++;
		}
		long gain = total < 0 ? 0 : v - total;
		total = v;
		if (gain == 0) {
			if (sampleBlocks > 0 && t - lastBreakAt > 10_000) dropSample(); // you stopped
			return;
		}
		// Spent on a perk, or a reward while you weren't mining.
		if (gain < 0 || t - lastBreakAt > 4000) {
			dropSample();
			return;
		}
		sampleGain += gain;
		if (sampleBlocks < SAMPLE_BLOCKS) return;
		sample(sampleWorth, sampleBlocks, sampleGain);
		dropSample();
	}

	private static void dropSample() {
		sampleWorth = sampleBlocks = 0;
		sampleGain = 0;
	}

	/** These blocks together gave this much powder: adjust the estimate. */
	public static void sample(int worth, int blocks, long gain) {
		startGuess();
		GlassConfig cfg = GlassConfig.get();
		double g = gain / (Powder.doubled() ? 2.0 : 1.0);
		if (g / blocks > MAX_PER_BLOCK) return; // a commission or an event reward in between
		double expected = cfg.mithrilPerBase * worth + cfg.mithrilPerBlock * blocks;
		if (cfg.mithrilLearned >= 60 && (g > expected * 2.5 || g < expected * 0.4)) {
			// Something else gave (or took) powder. Again and again = your buffs really changed: start over from here.
			if (++oddSamples < 4) return;
			guessBase = cfg.mithrilPerBase * g / expected;
			guessBlock = cfg.mithrilPerBlock * g / expected;
			ww = wn = nn = wg = ng = 0;
		}
		oddSamples = 0;
		ww = ww * KEEP + (double) worth * worth;
		wn = wn * KEEP + (double) worth * blocks;
		nn = nn * KEEP + (double) blocks * blocks;
		wg = wg * KEEP + worth * g;
		ng = ng * KEEP + blocks * g;
		double a = ww + PRIOR, d = nn + PRIOR, e = wg + PRIOR * guessBase, f = ng + PRIOR * guessBlock;
		double det = a * d - wn * wn;
		double perBase = (e * d - wn * f) / det, perBlock = (a * f - wn * e) / det;
		// Neither part can be negative: give it all to the other one.
		if (perBlock < 0) {
			perBlock = 0;
			perBase = e / a;
		} else if (perBase < 0) {
			perBase = 0;
			perBlock = f / d;
		}
		cfg.mithrilPerBase = (float) perBase;
		cfg.mithrilPerBlock = (float) perBlock;
		cfg.mithrilLearned = Math.min(1_000_000, cfg.mithrilLearned + blocks);
	}

	/** Forget the learned rate (menu). */
	public static void relearn() {
		GlassConfig cfg = GlassConfig.get();
		cfg.mithrilPerBase = cfg.mithrilPerBlock = 0;
		cfg.mithrilLearned = 0;
		guessBase = -1;
		ww = wn = nn = wg = ng = 0;
		oddSamples = 0;
		dropSample();
		startGuess();
	}

	private static String format(double v) {
		return String.format(Locale.ROOT, "%,d", Math.round(v));
	}

	/** For the menu. */
	public static String rateText() {
		int n = GlassConfig.get().mithrilLearned;
		return "Per block: gray +" + format(estimate(1)) + ", green +" + format(estimate(2)) + ", blue +" + format(estimate(5))
				+ (n == 0 ? " (guess)" : String.format(Locale.ROOT, " (%,d mined)", n));
	}

	public static boolean totalKnown() {
		return now() - totalSeenAt < 10_000;
	}

	public static String totalText() {
		return totalKnown() ? String.format(Locale.ROOT, "Your Mithril Powder: %,d", total)
				: "Can't see your Mithril Powder: turn on Powders in /widget.";
	}

	// ---------------------------------------------------------------- tick

	private static Object level;
	private static int poll;

	public static void tick(Minecraft mc) {
		if (mc.level != level) {
			level = mc.level;
			clear();
		}
		if (mc.level == null || mc.player == null) return;
		if (!GlassConfig.get().enabled || !wanted()) {
			if (onIsland) clear();
			return;
		}
		if (++poll >= 4) {
			poll = 0;
			read(mc);
		}
		if (!active()) return;
		if (mc.options.keyAttack.isDown() && mc.hitResult instanceof BlockHitResult hit
				&& hit.getType() == HitResult.Type.BLOCK) {
			onTarget(hit.getBlockPos());
		}
		spreadSound();
		long t = now();
		TARGETS.values().removeIf(at -> t - at > TARGET_MS);
		COUNTED.values().removeIf(at -> t - at > 1000);
		sortOut(t);
	}

	private static void clear() {
		onIsland = false;
		total = -1;
		totalSeenAt = 0;
		TARGETS.clear();
		VANISHED.clear();
		OWN.clear();
		COUNTED.clear();
		WAITING.clear();
		POPUPS.clear();
		SPREAD_SOUNDS.clear();
		dropSample();
	}

	// ---------------------------------------------------------------- popups

	private static final int MAX_POPUPS = 80;
	private static final double POPUP_LIFE = 0.6;

	private record Popup(Vec3 at, String text, int color, long born) {}

	private static final List<Popup> POPUPS = new ArrayList<>();

	private static int color(int worth) {
		return worth >= 5 ? 0x6FE3FF : worth >= 2 ? 0x62FFA0 : 0xD5E8D8;
	}

	/** For tests. */
	public static String lastPopup() {
		return POPUPS.isEmpty() ? null : POPUPS.getLast().text();
	}

	public static boolean hasActive() {
		return !POPUPS.isEmpty();
	}

	/** Call inside a gizmo collection, every frame: the amounts pop up above their blocks and fade. */
	public static void draw(Camera camera) {
		long n = System.nanoTime();
		POPUPS.removeIf(p -> (n - p.born()) / 1e9 > POPUP_LIFE);
		float size = GlassConfig.get().mithrilPopupSize / 100f;
		for (Popup p : POPUPS) {
			double k = (n - p.born()) / 1e9 / POPUP_LIFE;
			double fade = k < 0.55 ? 1 : (1 - k) / 0.45;
			// Pops in slightly too big, then settles.
			double pop = k < 0.12 ? 0.5 + 0.7 * k / 0.12 : k < 0.28 ? 1.2 - 0.2 * (k - 0.12) / 0.16 : 1;
			Vec3 at = p.at().add(0, 0.55 + 0.15 * (1 - (1 - k) * (1 - k)), 0);
			// Farther popups grow a bit, so they stay readable.
			float scale = TextGizmo.Style.DEFAULT_SCALE * 2.2f * size * (float) Math.clamp(at.distanceTo(camera.position()) / 5, 0.7, 3) * (float) pop;
			int alpha = Math.max(16, (int) (255 * fade));
			Gizmos.billboardText(p.text(), at, TextGizmo.Style.forColorAndCentered(alpha << 24 | p.color()).withScale(scale))
					.setAlwaysOnTop();
		}
	}
}
