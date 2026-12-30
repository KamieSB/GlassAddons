package dev.glassaddons.client;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Style meter: how cleanly you mine, scored like a character-action game's style rank. Every block you break is
 * timed (start hitting it -> it's gone) and compared with how fast it can break at your Mining Speed (read from the
 * tab list). Breaking at full speed and starting the next block right away earns points and fills the meter
 * (D, C, B, A, S, SS, TASSS); slow breaks, letting go of a block and dawdling between blocks drain it.
 * Underneath: your efficiency in % over the last minute (break speed x flow between blocks).
 */
public final class StyleFx {
	private StyleFx() {}

	private static final RandomSource RANDOM = RandomSource.create();

	// ---------------------------------------------------------------- blocks

	public static final String[] CATEGORIES = {"Gemstones", "Umber", "Tungsten", "Glacite", "Mithril", "Titanium",
			"Hard stone"};

	/** What kind of block it is: name (for learning), category, block strength. */
	public record Kind(String name, int category, int strength) {}

	private static final Map<String, String> GEM_NAMES = Map.ofEntries(
			Map.entry("red", "Ruby"), Map.entry("orange", "Amber"), Map.entry("purple", "Amethyst"),
			Map.entry("lime", "Jade"), Map.entry("light_blue", "Sapphire"), Map.entry("yellow", "Topaz"),
			Map.entry("magenta", "Jasper"), Map.entry("white", "Opal"), Map.entry("black", "Onyx"),
			Map.entry("blue", "Aquamarine"), Map.entry("brown", "Citrine"), Map.entry("green", "Peridot"));
	/** Block strengths (approximate; the meter corrects them from your fastest breaks). */
	private static final Map<String, Integer> GEM_STRENGTH = Map.ofEntries(
			Map.entry("Ruby", 2300), Map.entry("Amber", 3000), Map.entry("Amethyst", 3000), Map.entry("Jade", 3000),
			Map.entry("Sapphire", 3000), Map.entry("Opal", 3000), Map.entry("Topaz", 3800), Map.entry("Jasper", 4800),
			Map.entry("Onyx", 5200), Map.entry("Aquamarine", 5200), Map.entry("Citrine", 5200), Map.entry("Peridot", 5200));

	/** The block's kind, or null if it isn't a mining block the meter knows. */
	public static Kind kindOf(BlockState state) {
		if (state == null || state.isAir()) return null;
		String path = BuiltInRegistries.BLOCK.getKey(state.getBlock()).getPath();
		if (path.endsWith("_stained_glass") || path.endsWith("_stained_glass_pane")) {
			String color = path.substring(0, path.indexOf("_stained_glass"));
			String name = GEM_NAMES.getOrDefault(color, "Gemstone");
			return new Kind(name, 0, GEM_STRENGTH.getOrDefault(name, 3000));
		}
		return switch (path) {
			case "terracotta", "brown_terracotta", "smooth_red_sandstone" -> new Kind("Umber", 1, 5600);
			case "clay", "infested_cobblestone", "cobblestone" -> new Kind("Tungsten", 2, 5600);
			case "packed_ice" -> new Kind("Glacite", 3, 6000);
			case "gray_wool", "cyan_terracotta" -> new Kind("Mithril (gray)", 4, 500);
			case "prismarine", "prismarine_bricks", "dark_prismarine" -> new Kind("Mithril (green)", 4, 800);
			case "light_blue_wool" -> new Kind("Mithril (blue)", 4, 1500);
			case "polished_diorite" -> new Kind("Titanium", 5, 2000);
			case "stone", "infested_stone" -> new Kind("Hard stone", 6, 50);
			default -> null;
		};
	}

	/** A block the meter should time (its category is switched on). */
	private static Kind selected(BlockState state) {
		Kind k = kindOf(state);
		if (k == null) return null;
		boolean[] on = GlassConfig.get().styleBlocks;
		return k.category() < on.length && on[k.category()] ? k : null;
	}

	/**
	 * Server ticks to break a block: 30 x strength / mining speed, rounded, never under 4 ticks, unless your speed
	 * is at least 60 x the strength (instant).
	 */
	public static int idealTicks(int speed, int strength) {
		if (speed <= 0) return -1;
		if (speed >= 60L * strength) return 1;
		return (int) Math.max(4, Math.round(30.0 * strength / speed));
	}

	// ---------------------------------------------------------------- mining speed from the tab list

	private static final Pattern SPEED = Pattern.compile("Mining Speed:\\s*[^\\d]*?([\\d,]+(?:\\.\\d+)?)");
	private static final Pattern FORMATTING = Pattern.compile("§.");

	/** "Mining Speed: ⸕8,794" -> 8794; anything else -> -1. */
	public static int parseSpeed(String line) {
		if (line == null) return -1;
		Matcher m = SPEED.matcher(FORMATTING.matcher(line).replaceAll(""));
		if (!m.find()) return -1;
		try {
			return (int) Math.round(Double.parseDouble(m.group(1).replace(",", "")));
		} catch (NumberFormatException e) {
			return -1;
		}
	}

	private static int tabSpeed = -1;
	private static long tabSpeedAt;
	private static int speedPoll;

	private static void readTabList(Minecraft mc) {
		if (++speedPoll < 10 || mc.getConnection() == null) return;
		speedPoll = 0;
		for (PlayerInfo info : mc.getConnection().getListedOnlinePlayers()) {
			var name = info.getTabListDisplayName();
			if (name == null) continue;
			int s = parseSpeed(name.getString());
			if (s > 0) {
				tabSpeed = s;
				tabSpeedAt = System.currentTimeMillis();
				return;
			}
		}
	}

	/** Mining speed in use: the manual setting, else the tab list (if seen in the last minute), else -1. */
	public static int speed() {
		int manual = GlassConfig.get().styleSpeed;
		if (manual > 0) return manual;
		if (tabSpeed > 0 && System.currentTimeMillis() - tabSpeedAt < 60_000) return tabSpeed;
		return -1;
	}

	/** For the menu: "Mining Speed 8,794 (tab list)" or what's wrong. */
	public static String speedStatus() {
		int manual = GlassConfig.get().styleSpeed;
		if (manual > 0) return String.format(Locale.ROOT, "Mining Speed %,d (set by hand)", manual);
		if (speed() > 0) return String.format(Locale.ROOT, "Mining Speed %,d (read from your tab list)", tabSpeed);
		return "No Mining Speed in your tab list: add the Stats widget";
	}

	// ---------------------------------------------------------------- learning (real break times)

	/**
	 * How long blocks really take is learned from your own breaks: while you hold click on a block the server breaks
	 * it in a fixed time, so your quicker breaks show the real time (lag included). Stored as a ratio to the formula
	 * time, so it still fits after your Mining Speed changes. Works both ways: a block that breaks slower or faster
	 * than the formula says is corrected after a few breaks.
	 */
	private static final Map<String, ArrayDeque<Double>> SAMPLES = new HashMap<>();
	/** Breaks in a row much faster than usual (an ability the chat didn't tell us about?), per block. */
	private static final Map<String, Integer> FAST_RUN = new HashMap<>();
	private static boolean abilityWasActive;
	/** Lag assumed before anything is learned, ms. */
	private static final double DEFAULT_LAG = 100;
	/** Which of your breaks counts as the real time: 30% of breaks are at least this quick. */
	private static final double QUICK = 0.3;
	/** A break up to one tick over the expected time is as good as perfect (times are measured in ticks). */
	private static final double TICK_SLACK = 50;

	private static String key(String name, boolean ability) {
		return ability ? name + "#a" : name;
	}

	/** Formula time at your Mining Speed (no lag), ms, or -1 when the speed is unknown. */
	private static double formulaMs(Kind k) {
		int t = idealTicks(speed(), k.strength());
		return t < 0 ? -1 : t * 50.0;
	}

	/** Learned real time / formula time for this block, or -1 if not learned yet. */
	private static double ratio(String name, boolean ability) {
		ArrayDeque<Double> s = SAMPLES.get(key(name, ability));
		if (s != null && s.size() >= 5) return percentile(s, QUICK);
		if (!ability) {
			Double saved = GlassConfig.get().styleLearned.get(name);
			if (saved != null && saved > 0) return saved;
		}
		return -1;
	}

	/** Expected break time with lag, ms, or -1 when the mining speed is unknown. */
	private static double idealMs(Kind k, boolean ability) {
		double f = formulaMs(k);
		if (f < 0) return -1;
		double r = ratio(k.name(), ability);
		return r > 0 ? r * f : f + DEFAULT_LAG;
	}

	private static void learn(Kind k, double measured, boolean ability) {
		double f = formulaMs(k);
		if (f < 0) return;
		double x = measured / f;
		String key = key(k.name(), ability);
		ArrayDeque<Double> s = SAMPLES.computeIfAbsent(key, n -> new ArrayDeque<>());
		if (!ability && s.size() >= 5 && x < percentile(s, QUICK) * 0.6) {
			// Way faster than this block ever breaks: probably a boost. Only believe it if it keeps happening.
			int run = FAST_RUN.merge(key, 1, Integer::sum);
			if (run < 6) return;
			s.clear();
		}
		FAST_RUN.remove(key);
		s.add(x);
		while (s.size() > 20) s.removeFirst();
		if (!ability && s.size() >= 5) {
			GlassConfig.get().styleLearned.put(k.name(), Math.round(percentile(s, QUICK) * 1000) / 1000.0);
		}
	}

	private static double percentile(java.util.Collection<Double> values, double p) {
		List<Double> s = new ArrayList<>(values);
		s.sort(null);
		return s.get(Math.min(s.size() - 1, (int) Math.floor(p * s.size())));
	}

	/** Forget learned break times. */
	public static void forgetLearned() {
		GlassConfig.get().styleLearned.clear();
		SAMPLES.clear();
		FAST_RUN.clear();
	}

	/** For the menu: learned break times at your current speed, e.g. "Jade 0.55s, Ruby 0.45s". */
	public static String learnedText() {
		Map<String, Double> m = GlassConfig.get().styleLearned;
		if (m.isEmpty()) return "Break times: not learned yet (formula + 0.1s lag)";
		List<String> parts = new ArrayList<>();
		for (Map.Entry<String, Double> e : new java.util.TreeMap<>(m).entrySet()) {
			Kind k = kindByName(e.getKey());
			double f = k == null ? -1 : formulaMs(k);
			parts.add(f > 0 ? String.format(Locale.ROOT, "%s %.2fs", e.getKey(), e.getValue() * f / 1000)
					: String.format(Locale.ROOT, "%s x%.2f", e.getKey(), e.getValue()));
		}
		return "Learned: " + String.join(", ", parts);
	}

	private static Kind kindByName(String name) {
		Integer s = GEM_STRENGTH.get(name);
		if (s != null) return new Kind(name, 0, s);
		for (String id : new String[] {"terracotta", "clay", "packed_ice", "gray_wool", "prismarine", "light_blue_wool",
				"polished_diorite", "stone"}) {
			Kind k = kindOf(GlassConfig.resolveBlock(id).defaultBlockState());
			if (k != null && k.name().equals(name)) return k;
		}
		return null;
	}

	private static String lastBlock = "";

	/** For the menu: the last timed block, e.g. "Last: Jade took 0.55s, expected 0.50s". */
	public static String lastBlockText() {
		return lastBlock.isEmpty() ? "Last block: none timed yet" : lastBlock;
	}
	// ---------------------------------------------------------------- ranks

	private static final String[] RANK_LETTER = {"D", "C", "B", "A", "S", "SS", "TASSS"};
	public static final String[] DEFAULT_WORDS = {"Dusty", "Crisp", "Brisk", "Ace", "Slick", "Surgical", "Seamless"};
	private static final int[] RANK_COLOR = {0xFFA8A8A8, 0xFF5EC8FF, 0xFF6BE58A, 0xFFFFD84D, 0xFFFF9A3C,
			0xFFFF4F6A, 0xFFE24BFF};
	private static final int TOP = RANK_LETTER.length - 1;

	/** Rank words: your own (comma separated, in the menu) or the default ones. */
	public static String word(int r) {
		String custom = GlassConfig.get().styleRankNames;
		if (custom != null && !custom.isBlank()) {
			String[] parts = custom.split(",");
			if (r < parts.length && !parts[r].isBlank()) return parts[r].trim();
		}
		return DEFAULT_WORDS[r];
	}

	// ---------------------------------------------------------------- state

	/** Meter: whole part = rank, fraction = progress to the next one. */
	private static double style;
	private static int shownRank;
	private static long rankChangedAt;
	private static long rankDroppedAt;
	private static long bumpAt;
	private static int chain;
	/** A session runs from your first timed block until you stop for a while. */
	private static boolean session;
	private static long points, blocks, perfects, sessionStart;
	private static int bestChain, topRank;
	private static double sumIdeal, sumSpent;
	private static long lastActivity;
	private static long lastDrain;
	/** Expected time per block (with lag + a quick switch), for the drain speed. */
	private static double unitMs = 600;

	/** The block you're hitting. */
	private static long digPos = Long.MIN_VALUE;
	private static long digStart;
	private static Kind digKind;
	private static BlockState digState;
	private static int releasedTicks;
	private static long lastBreakAt;
	private static long lastBreakPos = Long.MIN_VALUE;

	/** One entry per timed block (or block you let go of). */
	private record Entry(long at, double ideal, double spent, double gap) {}

	private static final ArrayDeque<Entry> WINDOW = new ArrayDeque<>();

	/** Session summary shown when a session ends. */
	private static String[] summary;
	private static long summaryAt;
	private static int summaryRank;

	/** For tests: hold the attack key. */
	public static boolean testHold;

	public static int rank() {
		return Math.min(TOP, (int) style);
	}

	public static long points() {
		return points;
	}

	public static long blocks() {
		return blocks;
	}

	public static boolean inSession() {
		return session;
	}

	private static boolean active() {
		GlassConfig cfg = GlassConfig.get();
		return cfg.enabled && cfg.styleEnabled && !PowderCombo.hidesGemMeters();
	}

	private static long now() {
		return System.nanoTime() / 1_000_000L;
	}

	// ---------------------------------------------------------------- feed

	private static final class FeedLine {
		final String text;
		final int color;
		long pts;
		int count = 1;
		long at = now();

		FeedLine(String text, int color, long pts) {
			this.text = text;
			this.color = color;
			this.pts = pts;
		}
	}

	private static final List<FeedLine> FEED = new ArrayList<>();
	private static final long FEED_LIFE = 2500;

	private static void feed(String text, int color, long pts) {
		long t = now();
		if (!FEED.isEmpty()) {
			FeedLine last = FEED.getLast();
			if (last.text.equals(text) && t - last.at < 1500) {
				last.count++;
				last.pts += pts;
				last.at = t;
				return;
			}
		}
		FEED.add(new FeedLine(text, color, pts));
		while (FEED.size() > 5) FEED.removeFirst();
	}

	/** For tests: the feed as shown. */
	public static List<String> feedLines() {
		List<String> out = new ArrayList<>();
		for (FeedLine f : FEED) out.add(f.text + (f.count > 1 ? " x" + f.count : ""));
		return out;
	}

	// ---------------------------------------------------------------- input

	/** You started hitting a block (attack callback or the tick check). */
	public static void onAttack(BlockPos pos, BlockState state) {
		if (!active()) return;
		long p = pos.asLong();
		if (p == digPos) return;
		long t = now();
		if (digPos != Long.MIN_VALUE) abandon(t);
		PENDING.removeIf(x -> x.pos() == p); // back on a block you flicked off: it's a fresh start
		Kind k = selected(state);
		if (k == null) {
			digPos = Long.MIN_VALUE;
			return;
		}
		digPos = p;
		digStart = t;
		digKind = k;
		digState = state;
		releasedTicks = 0;
		lastActivity = t;
	}

	/** A block changed: if it's the one you're hitting (or just flicked off), it broke. */
	public static void onBlockChanged(BlockPos pos, BlockState oldState, BlockState newState) {
		long p = pos.asLong();
		if (p == digPos) {
			if (newState != null && digState != null && newState.getBlock() == digState.getBlock()) return;
			broke(now());
			return;
		}
		Pending pending = pendingAt(p);
		if (pending == null) return;
		if (newState != null && newState.getBlock() == pending.state().getBlock()) return;
		brokeAfterFlick(pending, now());
	}

	/** You broke a block yourself (client side). */
	public static void onBroken(BlockPos pos) {
		long p = pos.asLong();
		if (digPos != Long.MIN_VALUE && p == digPos) {
			broke(now());
			return;
		}
		Pending pending = pendingAt(p);
		if (pending != null) brokeAfterFlick(pending, now());
	}

	private static double gapBefore(long start) {
		// Any time between blocks in a session is downtime (a gap long enough to end the session starts a new one).
		if (!session || lastBreakAt <= 0 || start - lastBreakAt > GlassConfig.get().styleSessionEnd * 1000L) return -1;
		return Math.max(0, start - lastBreakAt);
	}

	private static void broke(long t) {
		Kind k = digKind;
		long measured = Math.max(1, t - digStart);
		double gap = gapBefore(digStart);
		lastBreakPos = digPos;
		digPos = Long.MIN_VALUE;
		digKind = null;
		lastBreakAt = Math.max(lastBreakAt, t);
		if (k != null) score(k, measured, measured, gap, t, false);
	}

	/**
	 * A block you moved off before it broke. Flicking to the next block early is a tech: the server still breaks the
	 * last one a couple of ticks later. So it only counts as LET GO if it's still there after GRACE ms.
	 */
	private record Pending(long pos, Kind kind, BlockState state, long start, long left, double gap) {}

	private static final List<Pending> PENDING = new ArrayList<>();
	/** How long a block you moved off may still break and count (ms). */
	private static final long GRACE = 400;

	private static Pending pendingAt(long pos) {
		for (Pending p : PENDING) if (p.pos() == pos) return p;
		return null;
	}

	/** You let go of a block (or looked away) before it broke: wait and see if it breaks anyway. */
	private static void abandon(long t) {
		long spent = t - digStart;
		Kind k = digKind;
		long pos = digPos;
		digPos = Long.MIN_VALUE;
		digKind = null;
		if (k == null) return;
		double ideal = idealMs(k, ComboFx.abilityActive());
		double ref = ideal > 0 ? ideal : 400;
		// Brushing over a block on the way to another isn't a mistake; giving up halfway through one is.
		if (spent < Math.max(120, ref * 0.35)) return;
		PENDING.removeIf(p -> p.pos() == pos);
		PENDING.add(new Pending(pos, k, digState, digStart, t, gapBefore(digStart)));
	}

	/** The block you flicked off broke after all: counts as a break (you moved on early, nice). */
	private static void brokeAfterFlick(Pending p, long t) {
		PENDING.remove(p);
		long measured = Math.max(1, t - p.start());
		lastBreakPos = p.pos();
		lastBreakAt = Math.max(lastBreakAt, t);
		// Only the time until you moved on counts toward efficiency; after that you were already on the next block.
		score(p.kind(), measured, Math.max(1, p.left() - p.start()), p.gap(), t, true);
	}

	/** Still there after the grace time: you really gave up on it. */
	private static void letGo(Pending p, long t) {
		PENDING.remove(p);
		long spent = p.left() - p.start();
		ensureSession(t);
		WINDOW.add(new Entry(t, 0, spent, 0));
		sumSpent += spent;
		chain = 0;
		changeStyle(-0.3, t);
		recent(0, t);
		feed("LET GO", 0xFFFF7060, 0);
	}

	// ---------------------------------------------------------------- scoring

	/**
	 * Score one break: measured ms from first hit to gone, spent = ms of it that count toward efficiency (less than
	 * measured if you flicked to the next block early), gap ms since the last break (-1 = after a pause).
	 */
	private static void score(Kind k, double measured, double spent, double gap, long t, boolean early) {
		ensureSession(t);
		drain(t);
		boolean ability = ComboFx.abilityActive();
		// Judge this break by what was known before it, then learn from it.
		double ideal = idealMs(k, ability);
		if (ideal > 0) {
			learn(k, measured, ability);
		} else {
			// No mining speed: compare with your own fastest recent breaks of this block.
			ArrayDeque<Double> r = SAMPLES.computeIfAbsent(k.name() + "#raw", x -> new ArrayDeque<>());
			r.add(measured);
			while (r.size() > 12) r.removeFirst();
			ideal = r.size() >= 3 ? percentile(r, 0.2) : measured;
		}
		// Up to a tick over counts as full speed: times are only measured in ticks.
		double credited = Math.min(measured, ideal + TICK_SLACK);
		double eff = credited / measured;
		lastBlock = String.format(Locale.ROOT, "Last: %s took %.2fs, expected %.2fs%s", k.name(), measured / 1000.0,
				ideal / 1000.0, ability ? " (ability)" : "");
		double breakQ = Math.clamp((eff - 0.5) / 0.45, 0, 1);
		double switchQ = gap < 0 ? 0.6 : Math.clamp((700 - gap) / 550, 0, 1);
		boolean perfect = measured <= ideal + 60;
		boolean flick = gap >= 0 && gap <= 150;
		unitMs = ideal + 150;

		if (eff >= 0.85 && (gap < 0 || gap <= 350)) chain++;
		else chain = 0;
		bestChain = Math.max(bestChain, chain);

		recent(credited / (spent + Math.max(0, gap - 100)), t);
		double q = 0.6 * breakQ + 0.4 * switchQ;
		double gain = 0.45 * q - 0.12;
		if (gain > 0) gain *= gainFactor(rank()) * (1 + 0.02 * Math.min(chain, 10));
		changeStyle(gain, t);

		double chainMult = 1 + Math.min(chain, 20) * 0.05;
		long pts = Math.round((60 * breakQ + 40 * switchQ) * chainMult * (1 + 0.25 * rank()));
		if (perfect) pts += 50;
		points += pts;
		blocks++;
		if (perfect) perfects++;
		sumIdeal += credited;
		sumSpent += spent + Math.max(0, gap - 100);
		WINDOW.add(new Entry(t, credited, spent, gap));
		lastActivity = t;
		bumpAt = t;

		if (perfect) feed("PERFECT", 0xFFFFE060, pts);
		else if (eff >= 0.85) feed("CLEAN", 0xFF9FE8FF, pts);
		else if (eff < 0.6) feed("SLOW", 0xFFFF6060, pts);
		else feed("OK", 0xFFB0B0B0, pts);
		if (flick) feed("FLICK", 0xFF80FFB0, 0);
		if (early) {
			points += 20;
			feed("EARLY FLICK", 0xFF60FFE0, 20);
		}
		if (chain > 0 && (chain == 5 || chain % 10 == 0)) feed("CHAIN " + chain, 0xFFFFA040, 0);
	}

	/**
	 * Your recent efficiency (per block, quickly following changes). Each rank needs at least this much: you can't
	 * climb above what it supports, and when it falls below your rank the meter drops fast.
	 */
	private static double recentEff = 0.7;
	private static final double RECENT_WEIGHT = 0.18;
	private static final double[] RANK_NEEDS = {0, 0.45, 0.60, 0.72, 0.82, 0.90, 0.95};

	/** Highest meter value your recent efficiency supports. */
	private static double cap() {
		int r = 0;
		for (int i = 0; i < RANK_NEEDS.length; i++) if (recentEff >= RANK_NEEDS[i]) r = i;
		return r + 0.999;
	}

	public static double recentEfficiency() {
		return recentEff;
	}

	/** A block (or let-go) with this efficiency: update recent efficiency, drop fast if the rank is now too high. */
	private static void recent(double blockEff, long t) {
		recentEff += RECENT_WEIGHT * (Math.clamp(blockEff, 0, 1) - recentEff);
		double cap = cap();
		if (style > cap) {
			style = Math.max(cap, style - Math.max(0.3, (style - cap) * 0.6));
			updateRank(t);
		}
	}

	/** Gains count less the higher you are: S and up need near-perfect mining to hold. */
	private static double gainFactor(int r) {
		return 1 / (1 + 0.15 * r);
	}

	/** Meter lost per block-time at this rank. */
	private static double drainPerUnit(int r) {
		return 0.03 + 0.02 * r;
	}

	private static void changeStyle(double d, long t) {
		double next = style + d;
		if (d > 0) next = Math.min(next, Math.max(style, cap())); // gains stop at what you're earning
		style = Math.clamp(next, 0, TOP + 0.999);
		updateRank(t);
	}

	private static void updateRank(long t) {
		int r = rank();
		if (r == shownRank) return;
		if (r > shownRank) {
			rankChangedAt = t;
			topRank = Math.max(topRank, r);
			if (GlassConfig.get().styleSounds) PristineFx.comboSound(-1, r);
		} else {
			rankDroppedAt = t;
		}
		shownRank = r;
	}

	/** The meter drains with time, faster when you're not mining at all. */
	private static void drain(long t) {
		long dt = Math.min(3000, Math.max(0, t - lastDrain));
		lastDrain = t;
		if (!session) return;
		changeStyle(-drainPerUnit(rank()) * dt / unitMs, t);
		// Standing around: lose about half a rank a second on top.
		if (digPos == Long.MIN_VALUE && t - lastActivity > 1500) changeStyle(-0.5 * dt / 1000.0, t);
		// Above what your recent efficiency supports: slide down quickly (about a rank a second).
		double cap = cap();
		if (style > cap) {
			style = Math.max(cap, style - 1.2 * dt / 1000.0);
			updateRank(t);
		}
	}

	private static void ensureSession(long t) {
		if (session) return;
		session = true;
		summary = null;
		style = 0;
		shownRank = 0;
		topRank = 0;
		chain = 0;
		bestChain = 0;
		points = 0;
		blocks = 0;
		perfects = 0;
		sumIdeal = 0;
		sumSpent = 0;
		sessionStart = t;
		recentEff = 0.7;
		lastDrain = t;
		rankChangedAt = t;
	}

	/** End the session and show its summary. */
	public static void endSession() {
		if (!session) return;
		session = false;
		GlassConfig cfg = GlassConfig.get();
		boolean best = points > cfg.styleBest && blocks >= 10;
		if (points > cfg.styleBest) cfg.styleBest = points;
		if (blocks >= 5) {
			long mins = Math.max(1, (lastActivity - sessionStart) / 60_000);
			summary = new String[] {
					best ? "NEW BEST SESSION" : "SESSION OVER",
					String.format(Locale.ROOT, "%,d pts · top %s", points, RANK_LETTER[topRank]),
					String.format(Locale.ROOT, "%d%% efficient · %,d blocks", Math.round(sessionEfficiency() * 100), blocks),
					String.format(Locale.ROOT, "%,d perfect · chain %d · %d min", perfects, bestChain, mins)};
			summaryAt = now();
			summaryRank = topRank;
		}
		lastSummary = summary == null ? "" : String.join(" / ", summary);
		if (blocks >= 5) {
			GlassConfig.StyleSession rec = new GlassConfig.StyleSession();
			rec.at = System.currentTimeMillis();
			rec.minutes = (int) Math.max(1, Math.round((lastActivity - sessionStart) / 60_000.0));
			rec.blocks = blocks;
			rec.points = points;
			rec.perfects = perfects;
			rec.topRank = topRank;
			rec.bestChain = bestChain;
			rec.ideal = sumIdeal;
			rec.spent = sumSpent;
			cfg.styleHistory.add(rec);
			while (cfg.styleHistory.size() > 300) cfg.styleHistory.removeFirst();
		}
		style = 0;
		shownRank = 0;
		chain = 0;
		FEED.clear();
		cfg.save();
	}

	private static String lastSummary = "";

	public static String lastSummary() {
		return lastSummary;
	}

	public static double sessionEfficiency() {
		return sumSpent <= 0 ? 0 : Math.min(1, sumIdeal / sumSpent);
	}

	/** Efficiency over the window: {overall, break speed, flow, average switch ms}; overall -1 = nothing yet. */
	public static double[] efficiency() {
		double ideal = 0, spentBreak = 0, idealBreak = 0, gaps = 0, gapSum = 0;
		int gapN = 0;
		long t = now();
		long w = GlassConfig.get().styleWindow * 1000L;
		for (Entry e : WINDOW) {
			if (w > 0 ? t - e.at() > w : e.at() < sessionStart) continue;
			idealBreak += e.ideal();
			spentBreak += e.spent();
			ideal += e.ideal();
			if (e.gap() >= 0) {
				gaps += Math.max(0, e.gap() - 100);
				gapSum += e.gap();
				gapN++;
			}
		}
		// The downtime going on right now (since your last break) counts too.
		if (session && lastBreakAt > 0 && (w <= 0 || t - lastBreakAt <= w)) {
			long until = digPos != Long.MIN_VALUE ? digStart : t;
			gaps += Math.max(0, until - lastBreakAt - 100);
		}
		if (spentBreak <= 0) return new double[] {-1, 0, 0, 0};
		// A switch of up to 100 ms (about 2 ticks) is as quick as it gets, so only time beyond that counts.
		double overall = Math.min(1, ideal / (spentBreak + gaps));
		return new double[] {overall, Math.min(1, idealBreak / spentBreak), spentBreak / (spentBreak + gaps),
				gapN == 0 ? 0 : gapSum / gapN};
	}

	// ---------------------------------------------------------------- tick

	public static void tick(Minecraft mc) {
		if (!active()) {
			if (session) endSession();
			digPos = Long.MIN_VALUE;
			return;
		}
		readTabList(mc);
		long t = now();
		boolean ability = ComboFx.abilityActive();
		if (abilityWasActive && !ability) SAMPLES.keySet().removeIf(k -> k.endsWith("#a"));
		abilityWasActive = ability;

		// Keep track of the block you're hitting (in case the attack callback didn't fire).
		boolean holding = testHold || mc.options.keyAttack.isDown();
		if (mc.level != null && holding && mc.hitResult instanceof net.minecraft.world.phys.BlockHitResult bhr
				&& bhr.getType() == net.minecraft.world.phys.HitResult.Type.BLOCK && !testHold) {
			BlockPos pos = bhr.getBlockPos();
			if (pos.asLong() != digPos) onAttack(pos, mc.level.getBlockState(pos));
		}
		if (digPos != Long.MIN_VALUE) {
			releasedTicks = holding ? 0 : releasedTicks + 1;
			if (releasedTicks >= 3) abandon(t);
		}
		for (Pending p : new ArrayList<>(PENDING)) if (t - p.left() > GRACE) letGo(p, t);

		drain(t);
		long window = GlassConfig.get().styleWindow * 1000L;
		while (!WINDOW.isEmpty() && (window > 0 ? t - WINDOW.peekFirst().at() > window
				: WINDOW.peekFirst().at() < sessionStart || WINDOW.size() > 50_000)) {
			WINDOW.removeFirst();
		}
		FEED.removeIf(f -> t - f.at > FEED_LIFE);
		if (session && digPos == Long.MIN_VALUE && PENDING.isEmpty() && t - lastActivity > GlassConfig.get().styleSessionEnd * 1000L) {
			endSession();
		}
	}

	public static void clear() {
		if (session) endSession();
		digPos = Long.MIN_VALUE;
		PENDING.clear();
		FEED.clear();
	}

	// ---------------------------------------------------------------- tests

	/** For tests: score a break of this block as if it took digMs, gapMs after the last one (-1 = first). */
	public static void simulate(BlockState state, long digMs, long gapMs) {
		Kind k = kindOf(state);
		long t = now();
		ensureSession(t);
		// Pretend the time passed: drain for it, as the meter would have while you mined.
		lastDrain = t - digMs - Math.max(0, gapMs);
		lastActivity = t;
		drain(t);
		score(k, digMs, digMs, gapMs, t, false);
		lastBreakAt = t;
	}

	/** For tests: give up on a block after spentMs (and it never breaks). */
	public static void simulateLetGo(BlockState state, long spentMs) {
		long t = now();
		digPos = 1;
		digKind = kindOf(state);
		digState = state;
		digStart = t - spentMs;
		abandon(t);
		Pending p = pendingAt(1);
		if (p != null) letGo(p, t);
	}

	/** For tests: how many blocks you moved off are waiting to see if they break. */
	public static int pending() {
		return PENDING.size();
	}


	// ---------------------------------------------------------------- drawing

	private static final int W = 160, H = 64;

	public static int[] size() {
		return new int[] {W, H};
	}

	public static int[] position(int screenW, int screenH) {
		GlassConfig cfg = GlassConfig.get();
		int w = Math.round(W * cfg.styleScale), h = Math.round(H * cfg.styleScale);
		int x = (int) Math.round(cfg.styleX * screenW);
		int y = (int) Math.round(cfg.styleY * screenH);
		x = Math.clamp(x, 0, Math.max(0, screenW - w));
		y = Math.clamp(y, 0, Math.max(0, screenH - h));
		return new int[] {x, y, w, h};
	}

	private static int alpha(int argb, double a) {
		int base = (argb >>> 24) == 0 ? 255 : argb >>> 24;
		return ((int) (base * Math.clamp(a, 0, 1)) << 24) | (argb & 0xFFFFFF);
	}

	private static int hsv(double h, float s, float v) {
		return java.awt.Color.HSBtoRGB((float) (h - Math.floor(h)), s, v) & 0xFFFFFF;
	}

	private static int rankColor(int r, double t) {
		return r >= TOP ? 0xFF000000 | hsv(t * 0.45, 0.65f, 1f) : RANK_COLOR[r];
	}

	private static int effColor(double e) {
		return e >= 0.9 ? 0xFF6BE58A : e >= 0.75 ? 0xFFFFD84D : 0xFFFF6A5A;
	}

	/** HUD callback. */
	public static void render(GuiGraphicsExtractor g, DeltaTracker delta) {
		if (!active()) return;
		if (Minecraft.getInstance().gui.screen() instanceof TrackerEditScreen) return;
		draw(g, false);
	}

	/** The meter. sample = made-up numbers (for the move screen). */
	public static void draw(GuiGraphicsExtractor g, boolean sample) {
		GlassConfig cfg = GlassConfig.get();
		Font font = Minecraft.getInstance().font;
		long t = now();
		double secs = System.currentTimeMillis() / 1000.0;
		boolean showSummary = !sample && !session && summary != null && t - summaryAt < 10_000;
		if (!sample && !session && !showSummary) return;
		double fade = 1;
		if (showSummary) fade = Math.clamp((10_000 - (t - summaryAt)) / 1000.0, 0, 1);

		int[] p = position(g.guiWidth(), g.guiHeight());
		g.pose().pushMatrix();
		g.pose().translate(p[0], p[1]);
		g.pose().scale(cfg.styleScale, cfg.styleScale);

		if (showSummary) {
			drawSummary(g, font, secs, fade);
			g.pose().popMatrix();
			return;
		}

		double shown = sample ? 5.55 : style;
		int r = Math.min(TOP, (int) shown);
		int col = rankColor(r, secs);
		double sinceRank = sample ? 1 : (t - rankChangedAt) / 1000.0;
		double sinceBump = sample ? 1 : (t - bumpAt) / 1000.0;

		// Shake on hits at S and up.
		if (!sample && r >= 4 && sinceBump < 0.1) {
			float k = (float) ((0.1 - sinceBump) * 12 * (r - 3) * 0.35);
			g.pose().translate((RANDOM.nextFloat() - 0.5f) * k, (RANDOM.nextFloat() - 0.5f) * k);
		}

		// Panel: dark, slanted right edge, rank color stripe on the left.
		for (int y = 0; y < H; y++) {
			int slant = (H - y) / 4;
			g.fill(0, y, W - slant, y + 1, alpha(0xA0000000, fade));
		}
		g.fill(0, 0, 3, H, alpha(col, fade));
		if (sinceRank < 0.35) { // flash on rank up
			g.fill(0, 0, W, H, alpha(col, fade * 0.35 * (1 - sinceRank / 0.35)));
		}

		// Big rank letter, slanted, popping in.
		float pop = sinceRank < 0.22 ? (float) (1 + (0.22 - sinceRank) * 3.5) : 1f;
		String letter = RANK_LETTER[r];
		float big = letter.length() >= 5 ? 1.6f : letter.length() >= 3 ? 2.6f : 3.2f;
		int iconW = CustomIcons.draw(g, "style", letter, 6, 1, 33, 62, pop, cfg.styleScale, fade);
		if (iconW == 0) {
		g.pose().pushMatrix();
		g.pose().translate(10, 5);
		g.pose().mul(new org.joml.Matrix3x2f(1, 0, -0.22f, 1, 0, 0));
		g.pose().scale(big * pop, big * pop);
		// glow / shadow layer
		g.text(font, letter, 1, 1, alpha(0xFF000000 | ((col & 0xFEFEFE) >> 1), fade), false);
		g.text(font, letter, 0, 0, alpha(col, fade), false);
		g.pose().popMatrix();
		}
		int lw = iconW > 0 ? iconW + 11 : (int) (font.width(letter) * big) + 22;

		// Rank word, italic.
		String w = word(r).toUpperCase(Locale.ROOT) + "!";
		g.pose().pushMatrix();
		g.pose().translate(lw, 9);
		g.pose().mul(new org.joml.Matrix3x2f(1, 0, -0.25f, 1, 0, 0));
		float ws = Math.min(1.25f, (W - 12f - lw) / font.width(w));
		g.pose().scale(ws, ws);
		g.text(font, w, 0, 0, alpha(col, fade), true);
		g.pose().popMatrix();
		// Points.
		long pts = sample ? 48_250 : points;
		String ps = String.format(Locale.ROOT, "%,d", pts);
		g.text(font, ps, lw, 23, alpha(0xFFFFFFFF, fade), true);
		g.text(font, "pts", lw + font.width(ps) + 2, 23, alpha(0xFF909090, fade), true);
		int ch = sample ? 14 : chain;
		if (ch >= 3) {
			String cs = "x" + ch;
			int cx = lw + font.width(ps) + 2 + font.width("pts") + 6;
			g.text(font, cs, cx, 23, alpha(0xFFFFA040, fade), true);
		}

		// Gauge: progress to the next rank, with a shine running along it.
		double frac = r >= TOP ? shown - TOP : shown - r;
		int gx = 8, gy = 35, gw = W - 26;
		g.fill(gx, gy, gx + gw, gy + 4, alpha(0x50FFFFFF, fade));
		int fw = (int) (gw * Math.clamp(frac, 0, 1));
		g.fill(gx, gy, gx + fw, gy + 4, alpha(col, fade));
		int shine = (int) ((secs * 90) % (gw + 30)) - 15;
		if (shine > 0 && shine < fw) g.fill(gx + shine, gy, gx + Math.min(fw, shine + 6), gy + 4, alpha(0x90FFFFFF, fade));
		if (!sample && t - rankDroppedAt < 400) {
			g.fill(gx, gy, gx + gw, gy + 4, alpha(0xFFFF4040, fade * (1 - (t - rankDroppedAt) / 400.0) * 0.6));
		}

		// Efficiency.
		double[] e = sample ? new double[] {0.91, 0.96, 0.94, 120} : efficiency();
		int ey = 44;
		if (e[0] < 0) {
			g.text(font, "Efficiency: mine a few blocks", 8, ey, alpha(0xFF909090, fade), true);
		} else {
			String pct = Math.round(e[0] * 100) + "%";
			g.pose().pushMatrix();
			g.pose().translate(8, ey);
			g.pose().scale(1.5f, 1.5f);
			g.text(font, pct, 0, 0, alpha(effColor(e[0]), fade), true);
			g.pose().popMatrix();
			int px = 8 + (int) (font.width(pct) * 1.5f) + 4;
			g.text(font, "efficient", px, ey + 3, alpha(0xFFB0B0B0, fade), true);
			String wl = sample ? "1m" : windowLabel(cfg.styleWindow);
			g.text(font, wl, px + font.width("efficient "), ey + 3, alpha(0xFF707070, fade), true);
			String detail = String.format(Locale.ROOT, "break %d%% · flow %d%% · %.2fs", Math.round(e[1] * 100),
					Math.round(e[2] * 100), e[3] / 1000.0);
			g.pose().pushMatrix();
			g.pose().translate(8, ey + 13);
			g.pose().scale(0.75f, 0.75f);
			g.text(font, detail, 0, 0, alpha(0xFF8A8A8A, fade), true);
			g.pose().popMatrix();
		}
		if (!sample && speed() <= 0) {
			g.pose().pushMatrix();
			g.pose().translate(W - 60, ey + 13);
			g.pose().scale(0.75f, 0.75f);
			g.text(font, "no speed in tab", 0, 0, alpha(0xFFFF9060, fade), true);
			g.pose().popMatrix();
		}

		// Feed under the panel: "PERFECT +170", "FLICK x4", newest at the bottom.
		List<FeedLine> lines = FEED;
		if (sample) {
			lines = new ArrayList<>();
			lines.add(new FeedLine("PERFECT", 0xFFFFE060, 512));
			lines.getLast().count = 3;
			lines.add(new FeedLine("FLICK", 0xFF80FFB0, 0));
			lines.getLast().count = 2;
			lines.add(new FeedLine("CHAIN 10", 0xFFFFA040, 0));
		}
		int fy = H + 2;
		for (FeedLine f : lines) {
			double age = (t - f.at) / 1000.0;
			double a = sample ? 1 : Math.clamp((FEED_LIFE / 1000.0 - age) / 0.5, 0, 1) * fade;
			if (a <= 0.02) continue;
			int slide = sample ? 0 : (int) Math.max(0, (0.1 - age) * 140);
			String cnt = f.count > 1 ? " x" + f.count : "";
			String pt = f.pts > 0 ? String.format(Locale.ROOT, " +%,d", f.pts) : "";
			int tw = font.width(f.text + cnt + pt) + 8;
			g.fill(slide, fy, tw + slide, fy + 10, alpha(0x80000000, a));
			int x = 4 + slide;
			g.text(font, f.text, x, fy + 1, alpha(f.color, a), true);
			x += font.width(f.text);
			if (!cnt.isEmpty()) {
				g.text(font, cnt, x, fy + 1, alpha(0xFFFFFFFF, a), true);
				x += font.width(cnt);
			}
			if (!pt.isEmpty()) g.text(font, pt, x, fy + 1, alpha(0xFFB0B0B0, a), true);
			fy += 11;
		}
		g.pose().popMatrix();
	}

	private static void drawSummary(GuiGraphicsExtractor g, Font font, double secs, double fade) {
		int col = rankColor(summaryRank, secs);
		g.fill(0, 0, W, H, alpha(0xB0000000, fade));
		g.fill(0, 0, 3, H, alpha(col, fade));
		boolean best = summary[0].startsWith("NEW");
		int y = 5;
		g.pose().pushMatrix();
		g.pose().translate(9, y);
		g.pose().mul(new org.joml.Matrix3x2f(1, 0, -0.2f, 1, 0, 0));
		g.pose().scale(1.3f, 1.3f);
		g.text(font, summary[0], 0, 0, alpha(best ? 0xFF000000 | hsv(secs * 0.6, 0.6f, 1f) : 0xFFFFFFFF, fade), true);
		g.pose().popMatrix();
		y += 17;
		for (int i = 1; i < summary.length; i++) {
			// Shrink a line only if it doesn't fit.
			float s = Math.min(1f, (W - 14f) / font.width(summary[i]));
			g.pose().pushMatrix();
			g.pose().translate(9, y);
			g.pose().scale(s, s);
			g.text(font, summary[i], 0, 0, alpha(i == 1 ? col : 0xFFC0C0C0, fade), true);
			g.pose().popMatrix();
			y += 12;
		}
	}

	/** "30s", "5m", "1h", "session". */
	public static String windowLabel(int seconds) {
		if (seconds <= 0) return "session";
		if (seconds < 60) return seconds + "s";
		if (seconds < 3600) return seconds / 60 + "m";
		return seconds / 3600 + "h";
	}

	public static String rankLetter(int r) {
		return RANK_LETTER[Math.clamp(r, 0, TOP)];
	}

	public static int rankColor(int r) {
		return RANK_COLOR[Math.clamp(r, 0, TOP)];
	}

	/** For the menu: "Best session 123,456 pts". */
	public static String bestText() {
		long best = GlassConfig.get().styleBest;
		return best <= 0 ? "No best session yet" : String.format(Locale.ROOT, "Best session %,d pts", best);
	}


}
