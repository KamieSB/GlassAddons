package dev.glassaddons.client;

import java.util.ArrayList;
import java.util.List;
import java.util.function.IntConsumer;
import java.util.function.IntFunction;
import java.util.function.IntSupplier;
import java.util.function.IntUnaryOperator;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.ContainerObjectSelectionList;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.narration.NarratableEntry;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

/**
 * Opened with /glassaddons. Tabs along the top, settings grouped under section headers, and dropdowns that pop
 * out every choice at once (instead of clicking through them one by one).
 */
public final class GlassConfigScreen extends Screen {
	private static final int WHITE = 0xFFFFFFFF;
	private static final int GRAY = 0xFFA0A0A0;
	private static final int RED = 0xFFFF6060;
	private static final int GREEN = 0xFF60FF60;
	private static final int YELLOW = 0xFFFFD060;
	private static final int GOLD = 0xFFFFD700;
	private static final int ACCENT = 0xFF6FB8FF;

	private final Screen parent;
	private final GlassConfig cfg = GlassConfig.get();
	private BlockList list;
	private EditBox addBox;
	private String status = "";
	private int statusColor = GRAY;
	private boolean blocksChanged;

	private static final int HIGHLIGHTS = 0, BLOCKS = 1, CORPSES = 2, FUN = 3, COMBO = 4, STYLE = 5, POWDER = 6,
			MISC = 7, PACKS = 8, HELP = 9;
	private static final String[] TABS = {"Highlights", "Blocks", "Path", "Coins", "Combo", "Style", "Powder",
			"Misc", "Packs", "Help"};
	/** Remembered while the game runs, so the menu reopens on the last tab. */
	private static int lastPage = HIGHLIGHTS;
	private int page = lastPage;

	/** Section headers of the current tab: label and y. */
	private final List<Object[]> sections = new ArrayList<>();
	private final List<Dropdown> dropdowns = new ArrayList<>();
	/** The dropdown that's popped open, or null. */
	private Dropdown open;
	private final Button[] tabButtons = new Button[TABS.length];

	private static final int FULL = 308;
	private static final int ROW = 22;
	private int left, bw, half;

	public GlassConfigScreen(Screen parent) {
		super(Component.literal("Glass Addons"));
		this.parent = parent;
	}

	@Override
	protected void init() {
		sections.clear();
		notes.clear();
		helpLines.clear();
		dropdowns.clear();
		open = null;
		list = null;
		addBox = null;
		left = width / 2 - FULL / 2;
		bw = (FULL - 8) / 3;
		half = (FULL - 4) / 2;
		initTabs();
		switch (page) {
			case BLOCKS -> initBlocksPage();
			case CORPSES -> initCorpsesPage();
			case FUN -> initFunPage();
			case MISC -> initMiscPage();
			case COMBO -> initComboPage();
			case STYLE -> initStylePage();
			case POWDER -> initPowderPage();
			case PACKS -> initPacksPage();
			case HELP -> initHelpPage();
			default -> initHighlightsPage();
		}
		fitContent();
		fixed.clear();
	}

	/** How far the current page scrolls (pages taller than the window scroll with the mouse wheel). */
	private static int pageScroll;
	private int maxScroll;

	/** Hide widgets scrolled out of the content area and work out how far the page can scroll. */
	private void fitContent() {
		maxScroll = 0;
		if (page == BLOCKS || page == HELP) return;
		int top = 30, bottom = height - 30;
		int lowest = 0;
		for (var c : children()) {
			if (!(c instanceof net.minecraft.client.gui.components.AbstractWidget w)) continue;
			if (w.getY() == 6 || fixed.contains(w)) continue; // tabs and the bottom bar stay put
			lowest = Math.max(lowest, w.getY() + w.getHeight() + pageScroll);
			if (w.getY() < top || w.getY() + w.getHeight() > bottom) w.visible = false;
		}
		for (Object[] n : notes) lowest = Math.max(lowest, (int) n[3] + 10 + pageScroll);
		maxScroll = Math.max(0, lowest + 4 - bottom);
		if (pageScroll > maxScroll) {
			pageScroll = maxScroll;
			rebuildWidgets();
		}
	}

	private void initTabs() {
		// Shrink the tabs (less padding, then shorter names) until they fit the window.
		String[] names = TABS;
		int pad = 14, gap = 3;
		int total = tabsWidth(names, pad, gap);
		if (total > width - 8) {
			pad = 8;
			gap = 2;
			total = tabsWidth(names, pad, gap);
		}
		if (total > width - 8) {
			names = SHORT_TABS;
			pad = 6;
			total = tabsWidth(names, pad, gap);
		}
		int x = width / 2 - total / 2;
		for (int i = 0; i < names.length; i++) {
			int p = i;
			int w = font.width(names[i]) + pad;
			Component label = i == page ? Component.literal(names[i]).withColor(GOLD) : Component.literal(names[i]);
			tabButtons[i] = addRenderableWidget(Button.builder(label, b -> showPage(p)).bounds(x, 6, w, 20).build());
			x += w + gap;
		}
	}

	private static final String[] SHORT_TABS = {"Boxes", "Blocks", "Path", "Coins", "Combo", "Style", "Powder",
			"Misc", "Packs", "Help"};

	private int tabsWidth(String[] names, int pad, int gap) {
		int total = gap * (names.length - 1);
		for (String t : names) total += font.width(t) + pad;
		return total;
	}

	private void section(String label, int y) {
		sections.add(new Object[] {label, y});
	}

	/** Column x for a 3-column grid. */
	private int c3(int i) {
		return left + i * (bw + 4);
	}

	private int c2(int i) {
		return left + i * (half + 4);
	}

	/** Bottom bar: Reset on the left, Done on the right, status text in between. */
	/** Widgets of the bottom bar (Reset / Done): they don't scroll with the page. */
	private final java.util.Set<Object> fixed = new java.util.HashSet<>();

	private void bottomBar(boolean reset) {
		int before = children().size();
		bottomBarWidgets(reset);
		fixed.addAll(children().subList(before, children().size()));
	}

	private void bottomBarWidgets(boolean reset) {
		if (reset) {
			addRenderableWidget(Button.builder(Component.literal("Reset all"), b -> resetDefaults())
					.bounds(left, height - 26, 70, 20)
					.tooltip(Tooltip.create(Component.literal("Restore the default glass list and every setting.")))
					.build());
		}
		addRenderableWidget(Button.builder(Component.literal("Done"), b -> onClose())
				.bounds(left + FULL - 70, height - 26, 70, 20).build());
	}

	// ---------------------------------------------------------------- tabs

	private void initHighlightsPage() {
		int y = 32 - pageScroll;
		section("On / off", y);
		y += 11;
		addRenderableWidget(toggle(c2(0), y, half, "Whole mod (G key)", () -> cfg.enabled, GlassAddonsClient::setEnabled,
				"Turn everything Glass Addons does on or off. Same as pressing G (you can change the key in Minecraft's Controls)."));
		addRenderableWidget(toggle(c2(1), y, half, "Highlights", () -> cfg.highlights, GlassAddonsClient::setHighlights,
				"Just the colored boxes around blocks and their block counts. Combos, procs, the path and everything else keep "
						+ "working without them."));

		y += ROW + 4;
		section("Look", y);
		y += 11;
		addRenderableWidget(new IntSlider(c2(0), y, half, "Box fill", 0, 100, 5, cfg.fillOpacity, v -> v + "%",
				v -> { cfg.fillOpacity = v; GlassAddonsClient.onStyleChanged(); }));
		addRenderableWidget(new IntSlider(c2(1), y, half, "Box outline", 0, 100, 5, cfg.outlineOpacity, v -> v + "%",
				v -> { cfg.outlineOpacity = v; GlassAddonsClient.onStyleChanged(); }));
		y += ROW;
		addRenderableWidget(new IntSlider(c2(0), y, half, "Outline width", 5, 60, 5, cfg.lineWidth,
				v -> String.format("%.1f", v / 10f), v -> { cfg.lineWidth = v; GlassAddonsClient.onStyleChanged(); }));
		tipped(new IntSlider(c2(1), y, half, "Most boxes", 500, 50_000, 500, cfg.maxBoxes, Integer::toString,
				v -> { cfg.maxBoxes = v; GlassAddonsClient.onStyleChanged(); }),
				"Never draw more highlight boxes than this at once. Lower it if you lose FPS.");

		y += ROW + 4;
		section("Display", y);
		y += 11;
		addRenderableWidget(toggle(c3(0), y, bw, "Merge boxes", () -> cfg.cluster, v -> cfg.cluster = v,
				"Draw one box around touching blocks of the same type instead of one per block. Much faster too."));
		addRenderableWidget(toggle(c3(1), y, bw, "Only in view", () -> cfg.onlyInView, v -> cfg.onlyInView = v,
				"Skip boxes outside your camera's view."));
		addRenderableWidget(toggle(c3(2), y, bw, "Block counts", () -> cfg.showCounts, v -> cfg.showCounts = v,
				"Show how many blocks are in each box."));
		y += ROW;
		addRenderableWidget(toggle(c3(0), y, bw, "Shade by size", () -> cfg.shadeBySize,
				v -> { cfg.shadeBySize = v; GlassAddonsClient.onStyleChanged(); },
				"Bigger veins get a deeper shade of their color."));
		addRenderableWidget(toggle(c3(1), y, bw, "Fade far", () -> cfg.fade, v -> cfg.fade = v,
				"Highlights get more see-through the farther away they are. Set the distances below."));

		y += ROW + 4;
		section("Distance & veins", y);
		y += 11;
		tipped(new IntSlider(c3(0), y, bw, "Fades from", 0, 256, 4, cfg.fadeStart, v -> v + "m",
				v -> cfg.fadeStart = v), "With \"Fade far\" ON: highlights closer than this many blocks stay solid.");
		tipped(new IntSlider(c3(1), y, bw, "Gone at", 8, 512, 8, cfg.fadeEnd, v -> v + "m",
				v -> cfg.fadeEnd = v), "With \"Fade far\" ON: highlights this many blocks away or more aren't drawn at all.");
		IntSlider hideSlider = new IntSlider(c3(2), y, bw, "Hide within", 0, 16, 1, cfg.hideNear,
				v -> v == 0 ? "off" : v + "m", v -> { cfg.hideNear = v; GlassAddonsClient.onStyleChanged(); });
		hideSlider.setTooltip(Tooltip.create(Component.literal(
				"Don't highlight blocks within this many blocks of you, so what you're mining looks normal.")));
		addRenderableWidget(hideSlider);
		y += ROW;
		IntSlider veins = new IntSlider(c3(0), y, bw, "Show", 0, 50, 1, cfg.nearestVeins,
				v -> v == 0 ? "all veins" : v + " nearest", v -> { cfg.nearestVeins = v; GlassAddonsClient.onStyleChanged(); });
		veins.setTooltip(Tooltip.create(Component.literal(
				"Only highlight this many of the closest veins (touching blocks of the same color).")));
		addRenderableWidget(veins);
		IntSlider minSize = new IntSlider(c3(1), y, bw, "Vein size", 1, 32, 1, cfg.minVeinSize,
				v -> v == 1 ? "any" : v + "+", v -> { cfg.minVeinSize = v; GlassAddonsClient.onStyleChanged(); });
		minSize.setTooltip(Tooltip.create(Component.literal(
				"Ignore veins with fewer blocks than this: no highlight and no path to them.")));
		addRenderableWidget(minSize);
		addRenderableWidget(toggle(c3(2), y, bw, "Hide mined", () -> cfg.hideReached,
				v -> { cfg.hideReached = v; GlassAddonsClient.onStyleChanged(); },
				"Stop highlighting a vein once you mine a block from it. Press G twice to bring them back."));

		bottomBar(true);
	}

	private static final String[] PATH_NAMES = {"Off", "Veins"};
	private static final int[] PATH_COLORS = {RED, GREEN};
	private static final String[] DIG_NAMES = {"Never", "Avoid", "Allowed"};
	private static final int[] DIG_COLORS = {GREEN, YELLOW, RED};
	private static final String[] CORPSE_MODES = {"Ignored", "Highlight only", "Highlight + path"};
	private static final int[] CORPSE_COLORS = {RED, YELLOW, GREEN};

	private void initCorpsesPage() {
		int y = 32 - pageScroll;
		section("Pathfinding", y);
		y += 11;
		dropdown(c2(0), y, half, "Path to", PATH_NAMES, PATH_COLORS,
				() -> cfg.pathTarget == PathFinder.VEINS ? 1 : 0, v -> cfg.pathTarget = v == 1 ? PathFinder.VEINS : PathFinder.OFF,
				"Draw a route to the nearest vein you allowed (blocks with P on in the Blocks tab).");
		dropdown(c2(1), y, half, "Dig blocks", DIG_NAMES, DIG_COLORS, () -> cfg.pathDigging, v -> cfg.pathDigging = v,
				"How the path treats blocks in the way.\n"
						+ "Never: only routes through open space (walk, climb, drop).\n"
						+ "Avoid: takes long detours to avoid digging, digs only when there's no sensible way around.\n"
						+ "Allowed: digs whenever that's a bit shorter.");
		bottomBar(true);
	}

	private static final String[] TEST_NAMES = {"1x", "2x", "3x", "4x", "5x"};
	private static final int[] TEST_COLORS = {GOLD, 0xFF55FF55, 0xFF55FFFF, 0xFFD070FF, 0xFFFF70D0};

	private void initFunPage() {
		int y = 32 - pageScroll;
		section("When you get a PRISTINE! proc", y);
		y += 11;
		addRenderableWidget(toggle(c3(0), y, bw, "Coin burst", () -> cfg.funPristine, v -> cfg.funPristine = v,
				"When a PRISTINE! message shows up, coins and gems pop out of the block you mined, with their coin "
						+ "value (NPC sell price). 2x, 3x, ... procs throw out better gem cuts, bigger text and fancier sounds."));
		addRenderableWidget(toggle(c3(1), y, bw, "Coin text", () -> cfg.funText, v -> cfg.funText = v,
				"Show \"+7,680 coins\" (and \"3x PRISTINE!\") above the block, tilted a little."));
		dropdown(c3(2), y, bw, "Look", PristineFx.LOOKS, null, () -> cfg.funLook, v -> cfg.funLook = v,
				"What pops out.\nGems & Coins: coins plus 3D gems in your gemstone's color. Bigger procs add better cuts: "
						+ "Rough, Flawed (2x), Fine (3x), Flawless (4x) and a big Perfect gem on 5x.\n"
						+ "Coin Rain: lots of coins, big ones on 3x+.\nCrystals: only gems, twice as many.\n"
						+ "Blocky: the original box coins and gems.");

		y += ROW + 4;
		section("Coins and gems that pop out", y);
		y += 11;
		dropdown(c3(0), y, bw, "Coins", PristineFx.COIN_STYLES, null, () -> cfg.funCoinStyle, v -> cfg.funCoinStyle = v,
				"Classic: the spinning box coins. Round 3D: shiny round coins with a rim.");
		addRenderableWidget(new IntSlider(c3(1), y, bw, "Coin hue", 0, 355, 5, cfg.funCoinHue,
				v -> v == 0 ? "gold" : "+" + v + "°", v -> cfg.funCoinHue = v,
				v -> 0xFF000000 | GemModels.hueShift(0xFFD21E, v)));
		addRenderableWidget(new IntSlider(c3(2), y, bw, "Coin opacity", 10, 100, 5, cfg.funCoinOpacity, v -> v + "%",
				v -> cfg.funCoinOpacity = v));
		y += ROW;
		addRenderableWidget(new IntSlider(c3(0), y, bw, "Coin size", 50, 200, 10, cfg.funCoinSize, v -> v + "%",
				v -> cfg.funCoinSize = v));
		addRenderableWidget(new IntSlider(c3(1), y, bw, "Gem opacity", 20, 100, 5, cfg.funGemOpacity, v -> v + "%",
				v -> cfg.funGemOpacity = v));
		Dropdown test = dropdown(c3(2), y, bw, "Test proc", TEST_NAMES, TEST_COLORS, null, v -> {
			onClose();
			PristineFx.trigger(v + 1, 7_680L * (v + 1));
		}, "Close the menu and play a proc on the block you're looking at (random gemstone color).");
		test.button.setMessage(Component.literal("Test proc ▾"));

		y += ROW + 4;
		section("Coin text", y);
		y += 11;
		y = textSettings(y, "the coin text", () -> cfg.funTextHue, v -> cfg.funTextHue = v, () -> cfg.funTextSize,
				v -> cfg.funTextSize = v, () -> cfg.funTextDuration, v -> cfg.funTextDuration = v, () -> cfg.funRainbow,
				v -> cfg.funRainbow = v, () -> cfg.funRainbowSpeed, v -> cfg.funRainbowSpeed = v,
				() -> cfg.funRainbowSpread, v -> cfg.funRainbowSpread = v) - ROW;

		y += ROW + 4;
		section("Proc sounds", y);
		y += 11;
		addRenderableWidget(toggle(c3(0), y, bw, "Proc sounds", () -> cfg.funSounds, v -> cfg.funSounds = v,
				"Play a sound for every PRISTINE! proc, louder and fancier for bigger ones. Only you hear them."));
		funSoundDropdown(c3(1), y, bw, "Style");
		tipped(new IntSlider(c3(2), y, bw, "Volume", 0, 100, 5, cfg.funVolume, v -> v + "%",
				v -> cfg.funVolume = v), "How loud the mod's sounds are: procs, combo and gemstone breaks. Chests have their own (Powder tab).");
		y += ROW;
		addRenderableWidget(toggle(c3(0), y, bw, "Rising pitch", () -> cfg.procPitch, v -> cfg.procPitch = v,
				"Procs in a row (a streak) sound higher and higher. "
						+ "What counts as a streak is set below. Works with sound packs too."));
		IntSlider step = new IntSlider(c3(1), y, bw, "Each proc", 1, 25, 1, cfg.procPitchStep, v -> "+" + v + "%",
				v -> cfg.procPitchStep = v);
		step.setTooltip(Tooltip.create(Component.literal("How much higher each proc in a row gets. "
				+ "About 6% is one semitone, 12% two.")));
		addRenderableWidget(step);
		IntSlider max = new IntSlider(c3(2), y, bw, "Highest", 5, 100, 5, cfg.procPitchMax, v -> "+" + v + "%",
				v -> cfg.procPitchMax = v);
		max.setTooltip(Tooltip.create(Component.literal("The highest it goes. +100% = an octave up.")));
		addRenderableWidget(max);
		y += ROW;
		dropdown(c3(0), y, bw, "Streak by", PITCH_MODES, null, () -> cfg.procPitchMode, v -> {
			cfg.procPitchMode = v;
			rebuildWidgets();
		}, "What keeps the pitch rising.\nTime: the next proc comes soon enough, no matter how many "
				+ "gemstones you broke between.\nGems: the next gemstone procs too; one "
				+ "without a proc starts over (or a few, if you allow misses).");
		if (cfg.procPitchMode == 1) {
			IntSlider misses = new IntSlider(c3(1), y, bw, "Allow misses", 0, 10, 1, cfg.procPitchMisses,
					v -> Integer.toString(v), v -> cfg.procPitchMisses = v);
			misses.setTooltip(Tooltip.create(Component.literal("Gemstones without a proc allowed between two procs "
					+ "before it starts low again.")));
			addRenderableWidget(misses);
		} else {
			IntSlider window = new IntSlider(c3(1), y, bw, "Resets after", 2, 120, 1, cfg.procPitchWindow,
					v -> v + "s", v -> cfg.procPitchWindow = v);
			window.setTooltip(Tooltip.create(Component.literal("A proc more than this long after the last one "
					+ "starts again at normal pitch.")));
			addRenderableWidget(window);
		}
		addRenderableWidget(Button.builder(Component.literal("Test rising pitch"), b -> {
					onClose();
					PristineFx.previewStreak();
				})
				.bounds(c3(2), y, bw, 20)
				.tooltip(Tooltip.create(Component.literal("Close the menu and play 8 procs in a row, so you hear the pitch go up.")))
				.build());
		y += ROW + 4;
		section("Gemstone break sound", y);
		y += 11;
		addRenderableWidget(toggle(c2(0), y, half, "Custom break sound", () -> cfg.funBreakSound, v -> cfg.funBreakSound = v,
				"ON: gemstones you break play a sound from Glass Addons that matches your proc sound style.\nOFF: they sound like "
						+ "they normally do on Hypixel."));
		addRenderableWidget(toggle(c2(1), y, half, "Mute vanilla glass", () -> cfg.muteGlassBreak, v -> cfg.muteGlassBreak = v,
				"ON: you never hear Minecraft's own glass breaking sound, from any glass block.\nCustom break sound still plays."));

		y += ROW + 4;
		section("Pristine tracker (box on your screen)", y);
		y += 11;
		addRenderableWidget(toggle(c3(0), y, bw, "Show tracker", () -> cfg.trackerHud, v -> cfg.trackerHud = v,
				"A box on your screen that counts:\n- all gemstones mined (yours + Gemstone Spread)\n- procs by size (1x .. 5x+) and "
						+ "breaks without one, each with its % of the gemstones you broke yourself\n- how often Gemstone Spread "
						+ "went off, and the gemstones it broke\n- the coins your procs were worth"));
		addRenderableWidget(Button.builder(Component.literal("Move / resize HUD"),
						b -> minecraft.gui.setScreen(new TrackerEditScreen(this)))
				.bounds(c3(1), y, bw, 20)
				.tooltip(Tooltip.create(Component.literal("Drag the tracker where you want it; scroll over it to resize.")))
				.build());
		addRenderableWidget(Button.builder(Component.literal("Reset counts"), b -> {
					ProcTracker.reset();
					setStatus("Tracker counts reset", GREEN);
				})
				.bounds(c3(2), y, bw, 20)
				.tooltip(Tooltip.create(Component.literal("Set every number in the tracker back to zero.")))
				.build());
		y += ROW;
		double normal = PristineFx.normalAmount();
		String learned = normal > 0
				? String.format(java.util.Locale.ROOT, "Normal proc now: ~%.1f gemstones.", normal)
				: "Not learned yet (needs a Flawed PRISTINE! proc).";
		addRenderableWidget(Button.builder(Component.literal("Relearn 1x procs"), b -> {
					PristineFx.forgetNormal();
					setStatus("Will learn the normal proc size from your next procs", GREEN);
				})
				.bounds(c3(0), y, bw, 20)
				.tooltip(Tooltip.create(Component.literal(
						"The mod learns what a normal (1x) proc is from the smallest ones you get; bigger ones count as "
								+ "2x, 3x, ... Use this after your Pristine stat changes.\n" + learned)))
				.build());
		bottomBar(false);
	}

	private static final String[] PITCH_MODES = {"Time", "Gems"};
	private static final String[] METER_NAMES = {"Off", "Classic", "Counter"};
	private static final int[] METER_COLORS = {RED, GREEN, 0xFFFF80C0};
	private static final String[] STEP_NAMES = {"25", "50", "75", "100"};
	private static final String[] COMBO_TESTS = {"Milestone", "Every 250", "Every 1000", "New best", "Combo over",
			"Almost best"};
	private static final int[] COMBO_TEST_COLORS = {0xFF66E07A, GOLD, 0xFFE040FB, 0xFFFFFFFF, 0xFFD0D0D0, 0xFF60E0FF};

	private void initComboPage() {
		int y = 32 - pageScroll;
		section("Gemstone combo", y);
		y += 11;
		addRenderableWidget(toggle(c3(0), y, bw, "Gem combo", () -> cfg.comboEnabled, v -> {
			cfg.comboEnabled = v;
			if (!v) ComboFx.clear();
		}, "Every gemstone you break adds to your combo, including the ones Gemstone Spread breaks with it.  "
				+ "Stop breaking gemstones for a few seconds and it ends."));
		dropdown(c3(1), y, bw, "Meter", METER_NAMES, METER_COLORS, () -> cfg.comboHud ? 1 + cfg.comboMeterStyle : 0, v -> {
			cfg.comboHud = v > 0;
			if (v > 0) cfg.comboMeterStyle = v - 1;
		}, "How the combo shows on your screen.\nClassic: a style meter with a rank (D ... SSS, PRISTINE) that goes up "
				+ "the faster you break gemstones, the combo, your best and a timer bar.\nCounter: a big combo number in the "
				+ "corner that bounces on every gemstone, with an echo that pops off it (rhythm-game style).\nOff: no meter.");
		dropdown(c3(2), y, bw, "Popup every", STEP_NAMES, null, () -> cfg.comboStep, v -> cfg.comboStep = v,
				"Show your combo in big text with a sound each time it grows by this many gemstones. Every 250 is special, "
						+ "every 1000 is super special.");
		y += ROW;
		tipped(new IntSlider(c3(0), y, bw, "Ends after", 2, 30, 1, cfg.comboTimeout, v -> v + "s",
				v -> cfg.comboTimeout = v), "Your combo ends when you don't break a gemstone for this long.");
		addRenderableWidget(Button.builder(Component.literal("Move / resize HUD"),
						b -> minecraft.gui.setScreen(new TrackerEditScreen(this)))
				.bounds(c3(1), y, bw, 20)
				.tooltip(Tooltip.create(Component.literal("Drag the combo meter (and tracker) where you want them; scroll to resize.")))
				.build());
		addRenderableWidget(Button.builder(Component.literal("Reset best"), b -> {
					cfg.comboBest = 0;
					setStatus("Best combo reset", GREEN);
				})
				.bounds(c3(2), y, bw, 20)
				.tooltip(Tooltip.create(Component.literal(String.format(java.util.Locale.ROOT,
						"Forget your highest combo (now %,d).", cfg.comboBest))))
				.build());

		y += ROW;
		addRenderableWidget(toggle(c3(0), y, bw, "3D popups", () -> cfg.comboWorld, v -> cfg.comboWorld = v,
				"Combo popups float above the block you mined, big and tilted, with light rays and shards "
						+ "(rings and a light pillar for the big ones). OFF: they pop up on your screen instead."));
		addRenderableWidget(toggle(c3(1), y, bw, "Proc bonus", () -> !cfg.comboBlocksOnly, v -> cfg.comboBlocksOnly = !v,
				"ON: PRISTINE! procs add extra combo (1x +2, 2x +5, 3x +10, 4x +20, 5x +40).\nOFF: every gemstone is just +1. "
						+ "Procs push your rank up either way."));
		comboSoundDropdown(c3(2), y, bw, "Sound");

		y += ROW;
		addRenderableWidget(toggle(c3(0), y, bw, "Ability glow", () -> cfg.comboAbilityBorder, v -> cfg.comboAbilityBorder = v,
				"While a mining ability (Mining Speed Boost, ...) is active, the meter gets a flowing rainbow border. "
						+ "Turns off when chat says it expired."));
		addRenderableWidget(toggle(c3(1), y, bw, "Popups grow", () -> cfg.comboTextGrow, v -> cfg.comboTextGrow = v,
				"Popups get bigger the higher your combo is (up to about twice as big)."));
		Dropdown test = dropdown(c3(2), y, bw, "Test", COMBO_TESTS, COMBO_TEST_COLORS, null, v -> {
			onClose();
			ComboFx.preview(v);
		}, "Close the menu and show a combo popup with its sound.");
		test.button.setMessage(Component.literal("Test popup ▾"));

		y += ROW + 4;
		section("Popup text", y);
		y += 11;
		textSettings(y, "combo popups", () -> cfg.comboTextHue, v -> cfg.comboTextHue = v, () -> cfg.comboTextSize,
				v -> cfg.comboTextSize = v, () -> cfg.comboDuration, v -> cfg.comboDuration = v, () -> cfg.comboRainbow,
				v -> cfg.comboRainbow = v, () -> cfg.comboRainbowSpeed, v -> cfg.comboRainbowSpeed = v,
				() -> cfg.comboRainbowSpread, v -> cfg.comboRainbowSpread = v);
		bottomBar(false);
	}

	private static final String[] WINDOW_NAMES = {"30 s", "1 min", "2 min", "5 min", "10 min", "30 min", "1 hour",
			"Session"};
	private static final int[] WINDOW_SECONDS = {30, 60, 120, 300, 600, 1800, 3600, 0};

	private static final int[] SPEED_STEPS = {0, 500, 1000, 1500, 2000, 2500, 3000, 3500, 4000, 5000, 6000, 7000, 8000,
			9000, 10000, 11000, 12000, 14000, 16000, 18000, 20000, 25000, 30000};

	private void initStylePage() {
		int y = 32 - pageScroll;
		section("Style meter", y);
		y += 11;
		addRenderableWidget(toggle(c3(0), y, bw, "Style meter", () -> cfg.styleEnabled, v -> {
			cfg.styleEnabled = v;
			if (!v) StyleFx.clear();
		}, "Rates how cleanly you mine. Every block is timed from your first hit until it breaks and compared with how "
				+ "fast it can break at your Mining Speed. Full-speed breaks and starting the next block right away fill the "
				+ "meter (D, C, B, A, S, SS, TASSS) and earn points; slow breaks, letting go and dawdling drain it."));
		addRenderableWidget(toggle(c3(1), y, bw, "Rank sounds", () -> cfg.styleSounds, v -> cfg.styleSounds = v,
				"Play the combo rank-up sound when your style rank goes up."));
		addRenderableWidget(Button.builder(Component.literal("Move / resize HUD"),
						b -> minecraft.gui.setScreen(new TrackerEditScreen(this)))
				.bounds(c3(2), y, bw, 20)
				.tooltip(Tooltip.create(Component.literal("Drag the style meter where you want it; scroll over it to resize.")))
				.build());
		y += ROW;
		dropdown(c3(0), y, bw, "Avg of", WINDOW_NAMES, null, () -> {
					int best = 0;
					for (int i = 0; i < WINDOW_SECONDS.length; i++) if (WINDOW_SECONDS[i] == cfg.styleWindow) best = i;
					return best;
				}, v -> cfg.styleWindow = WINDOW_SECONDS[v],
				"Which stretch of mining the efficiency % is for: the last 30 seconds up to the last hour, or your whole session. "
						+ "Past sessions are kept in History.");
		IntSlider end = new IntSlider(c3(1), y, bw, "Session ends", 10, 300, 10, cfg.styleSessionEnd, v -> v + "s",
				v -> cfg.styleSessionEnd = v);
		end.setTooltip(Tooltip.create(Component.literal("After this long without mining, the session ends and you get a "
				+ "summary (points, top rank, efficiency). Until then, time not mining counts as downtime.")));
		addRenderableWidget(end);
		addRenderableWidget(Button.builder(Component.literal("History..."),
						b -> minecraft.gui.setScreen(new StyleHistoryScreen(this)))
				.bounds(c3(2), y, bw, 20)
				.tooltip(Tooltip.create(Component.literal("Every past session (efficiency, blocks, points, top rank), "
						+ "with totals for today, the last 7 days and all time.\n" + StyleFx.bestText())))
				.build());

		y += ROW + 4;
		section("Blocks it rates", y);
		y += 11;
		int qw = (FULL - 12) / 4;
		for (int i = 0; i < StyleFx.CATEGORIES.length; i++) {
			int c = i;
			String name = StyleFx.CATEGORIES[i];
			Button b = Button.builder(Component.literal(name).withColor(cfg.styleBlocks[c] ? GREEN : RED), btn -> {
						cfg.styleBlocks[c] = !cfg.styleBlocks[c];
						btn.setMessage(Component.literal(name).withColor(cfg.styleBlocks[c] ? GREEN : RED));
					})
					.bounds(left + (i % 4) * (qw + 4), y + (i / 4) * ROW, qw, 20)
					.tooltip(Tooltip.create(Component.literal((switch (i) {
						case 0 -> "Gemstone blocks and panes (stained glass).";
						case 1 -> "Umber: terracotta, brown terracotta, smooth red sandstone.";
						case 2 -> "Tungsten: clay and cobblestone.";
						case 3 -> "Glacite: packed ice.";
						case 4 -> "Mithril: gray wool, cyan terracotta, prismarine, light blue wool.";
						case 5 -> "Titanium: polished diorite.";
						default -> "Hard stone: stone.";
					}) + "\nGreen = rated, red = ignored.")))
					.build();
			addRenderableWidget(b);
		}
		y += 2 * ROW + 4;
		section("Mining speed", y);
		y += 11;
		int si = 0;
		for (int i = 0; i < SPEED_STEPS.length; i++) if (SPEED_STEPS[i] <= cfg.styleSpeed) si = i;
		IntSlider speed = new IntSlider(c3(0), y, bw, "Speed", 0, SPEED_STEPS.length - 1, 1, si,
				v -> v == 0 ? "tab list" : String.format(java.util.Locale.ROOT, "%,d", SPEED_STEPS[v]),
				v -> cfg.styleSpeed = SPEED_STEPS[v]);
		speed.setTooltip(Tooltip.create(Component.literal("tab list: read Mining Speed from your tab list (the Stats "
				+ "widget), so pickaxe swaps and boosts count by themselves. Or set it by hand.")));
		addRenderableWidget(speed);
		EditBox names = new EditBox(font, c3(1), y, bw * 2 + 4, 20, Component.literal("Rank words"));
		names.setMaxLength(200);
		names.setHint(Component.literal("Rank words: " + String.join(", ", StyleFx.DEFAULT_WORDS)).withColor(GRAY));
		names.setValue(cfg.styleRankNames);
		names.setResponder(v -> cfg.styleRankNames = v);
		names.setTooltip(Tooltip.create(Component.literal("Your own words for D, C, B, A, S, SS, TASSS, separated by "
				+ "commas. Leave empty for the default ones.")));
		addRenderableWidget(names);
		y += ROW + 2;
		note(StyleFx.speedStatus(), StyleFx.speed() > 0 ? GREEN : YELLOW, y);
		y += 10;
		note(StyleFx.learnedText(), GRAY, y);
		y += 10;
		note(StyleFx.lastBlockText(), GRAY, y);
		addRenderableWidget(Button.builder(Component.literal("Relearn times"), b -> {
					StyleFx.forgetLearned();
					rebuildWidgets();
					setStatus("Will learn break times again", GREEN);
				})
				.bounds(left, height - 26, 80, 20)
				.tooltip(Tooltip.create(Component.literal("The meter learns how long each block really takes (lag included) "
						+ "from your quicker breaks, and keeps adjusting both ways. Start over, e.g. after changing servers.")))
				.build());
		bottomBar(false);
	}

	private static final int[] RAINBOW_COLORS = {GRAY, 0xFFFF6060, 0xFF60FF90, 0xFF70B0FF};

	/** One block of text settings: Color, Size, Duration / Rainbow, Speed, Spread. */
	private int textSettings(int y, String what, IntSupplier hue, IntConsumer setHue, IntSupplier size, IntConsumer setSize,
			IntSupplier dur, IntConsumer setDur, IntSupplier rb, IntConsumer setRb, IntSupplier speed, IntConsumer setSpeed,
			IntSupplier spread, IntConsumer setSpread) {
		IntSlider color = new IntSlider(c3(0), y, bw, "Text color", 0, 360, 5, hue.getAsInt(), v -> v == 0 ? "auto" : v + "°",
				setHue, v -> v == 0 ? GOLD : 0xFF000000 | java.awt.Color.HSBtoRGB(v / 360f, 0.75f, 1f));
		color.setTooltip(Tooltip.create(Component.literal("Color of " + what + ". auto = the normal colors (they change "
				+ "with proc size / milestone). Any other value keeps the shines and flashes, in your color.")));
		addRenderableWidget(color);
		tipped(new IntSlider(c3(1), y, bw, "Text size", 50, 250, 10, size.getAsInt(), v -> v + "%", setSize), "How big " + what + " is.");
		IntSlider d = new IntSlider(c3(2), y, bw, "Stays for", 50, 300, 10, dur.getAsInt(), v -> v + "%", setDur);
		d.setTooltip(Tooltip.create(Component.literal("How long " + what + " stays visible. 100% = normal.")));
		addRenderableWidget(d);
		y += ROW;
		dropdown(c3(0), y, bw, "Rainbow", ComboFx.RAINBOW_MODES, RAINBOW_COLORS, rb, setRb,
				"Rainbow " + what + " (overrides Color).\nFlowing: colors flow across the letters.\n"
						+ "Cycling: the whole text shifts through the colors together.\n"
						+ "Sparkle: every letter flickers to random colors, with white glints.");
		tipped(new IntSlider(c3(1), y, bw, "Color speed", 10, 400, 10, speed.getAsInt(), v -> v + "%", setSpeed),
				"With Rainbow on: how fast the colors move.");
		IntSlider sp = new IntSlider(c3(2), y, bw, "Color mix", 0, 300, 10, spread.getAsInt(), v -> v + "%", setSpread);
		sp.setTooltip(Tooltip.create(Component.literal("With Rainbow on: how different the colors of letters next to each other are. 0% = all letters the same color.")));
		addRenderableWidget(sp);
		return y + ROW;
	}

	private static final String[] CHEST_TESTS = {"160: common", "480: uncommon", "960: uncommon", "2,100: rare", "4,200: rare"};
	private static final String[] EVENT_NAMES = {"Detect", "Always on", "Off"};
	private static final int[] EVENT_COLORS = {GREEN, 0xFFFF7BF5, RED};
	private static final String[] SPAWN_SOUNDS = {"Glass Addons sound", "Hypixel's sound", "No sound"};
	private static final int[] SPAWN_COLORS = {GREEN, YELLOW, RED};

	private void initPowderPage() {
		int y = 32 - pageScroll;
		section("Treasure chests (Crystal Hollows)", y);
		y += 11;
		addRenderableWidget(toggle(c2(0), y, half, "Chest burst", () -> cfg.chestBurst, v -> cfg.chestBurst = v,
				"When you open a treasure chest you dug up, it disappears and bursts into coins and crystals with its Gemstone "
						+ "Powder on top. The burst and its sound grow with the powder. Its look, text and sound are set below."));
		Dropdown test = dropdown(c2(1), y, half, "Test chest", CHEST_TESTS, TEST_COLORS, null, v -> {
			onClose();
			Powder.preview(v + 1);
		}, "Close the menu and burst a pretend chest with this much powder (before your buff) on the block you look at.");
		test.button.setMessage(Component.literal("Test chest ▾"));

		y += ROW + 4;
		section("Chest look", y);
		y += 11;
		GlassConfig.BurstStyle cs = cfg.burstStyle(true);
		dropdown(c3(0), y, bw, "Look", PristineFx.LOOKS, null, () -> cs.look, v -> cs.look = v,
				"What chests burst into, separate from pristine procs.\nGems & Coins: both. Coin Rain: only coins. "
						+ "Crystals: only gems. Blocky: the box coins and gems.");
		dropdown(c3(1), y, bw, "Coins", PristineFx.COIN_STYLES, null, () -> cs.coinStyle, v -> cs.coinStyle = v,
				"Classic: the spinning box coins. Round 3D: shiny round coins with a rim.");
		addRenderableWidget(new IntSlider(c3(2), y, bw, "Coin hue", 0, 355, 5, cs.coinHue,
				v -> v == 0 ? "gold" : "+" + v + "°", v -> cs.coinHue = v,
				v -> 0xFF000000 | GemModels.hueShift(0xFFD21E, v)));
		y += ROW;
		addRenderableWidget(new IntSlider(c3(0), y, bw, "Coin size", 50, 200, 10, cs.coinSize, v -> v + "%",
				v -> cs.coinSize = v));
		addRenderableWidget(new IntSlider(c3(1), y, bw, "Coin opacity", 10, 100, 5, cs.coinOpacity, v -> v + "%",
				v -> cs.coinOpacity = v));
		addRenderableWidget(new IntSlider(c3(2), y, bw, "Gem opacity", 20, 100, 5, cs.gemOpacity, v -> v + "%",
				v -> cs.gemOpacity = v));

		y += ROW + 4;
		section("Chest text", y);
		y += 11;
		y = textSettings(y, "the powder text", () -> cs.textHue, v -> cs.textHue = v, () -> cs.textSize,
				v -> cs.textSize = v, () -> cs.textDuration, v -> cs.textDuration = v, () -> cs.rainbow,
				v -> cs.rainbow = v, () -> cs.rainbowSpeed, v -> cs.rainbowSpeed = v,
				() -> cs.rainbowSpread, v -> cs.rainbowSpread = v);
		addRenderableWidget(toggle(c3(0), y, bw, "Powder text", () -> cs.text, v -> cs.text = v,
				"Show \"+1,642 powder\" (and \"UNCOMMON POWDER!\") above the chest."));
		addRenderableWidget(Button.builder(Component.literal("Copy from Coins tab"), b -> {
					cfg.copyProcsToChests();
					rebuildWidgets();
					setStatus("Chests now look and sound like your pristine procs", GREEN);
				})
				.bounds(c3(1), y, bw * 2 + 4, 20)
				.tooltip(Tooltip.create(Component.literal("Set every chest look, text and sound setting here to what you have on the "
						+ "Coins tab.")))
				.build());

		y += ROW + 4;
		section("Chest sounds", y);
		y += 11;
		addRenderableWidget(toggle(c3(0), y, bw, "Burst sounds", () -> cs.sounds, v -> cs.sounds = v,
				"Sounds when a chest bursts, fancier the more powder it had. Only you hear them."));
		String[] packs = CustomSounds.names();
		int builtIn = PristineFx.SOUND_PROFILES.length;
		dropdown(c3(1), y, bw, "Style", withPacks(PristineFx.SOUND_PROFILES, packs), packColors(builtIn, packs.length, null),
				() -> packIndex(cs.soundPack, packs, builtIn, cs.soundProfile), v -> {
					if (v < builtIn) {
						cs.soundProfile = v;
						cs.soundPack = "";
					} else {
						cs.soundPack = packs[v - builtIn];
						CustomSounds.preload(cs.soundPack);
					}
					PristineFx.previewChestSound(2);
				}, "The sound style of chests, separate from pristine procs.\n♪ = your own sound packs (see the Help tab).");
		addRenderableWidget(new IntSlider(c3(2), y, bw, "Volume", 0, 100, 5, cs.volume, v -> v + "%", v -> cs.volume = v));
		y += ROW;
		dropdown(left, y, FULL, "When a chest spawns", SPAWN_SOUNDS, SPAWN_COLORS, () -> cfg.chestSpawnSound, v -> {
			cfg.chestSpawnSound = v;
			if (v == 0) PristineFx.chestFoundSound();
		}, "The sound you hear when a treasure chest spawns.\nGlass Addons sound: a jingle in the chest sound style above, instead "
				+ "of Hypixel's.\nHypixel's sound: the normal level up sound.\nNo sound: silent.");

		y += ROW + 4;
		section("Powder buff", y);
		y += 11;
		EditBox buff = new EditBox(font, c3(0), y, bw, 20, Component.literal("Powder buff %"));
		buff.setMaxLength(4);
		buff.setHint(Component.literal("Buff %: detect").withColor(GRAY));
		buff.setValue(cfg.powderBuff < 0 ? "" : Integer.toString(cfg.powderBuff));
		buff.setResponder(v -> {
			String digits = v.replaceAll("[^0-9]", "");
			cfg.powderBuff = digits.isEmpty() ? -1 : Math.min(1000, Integer.parseInt(digits));
			if (buffNote != null) buffNote[0] = fit(Powder.buffStatus());
		});
		buff.setTooltip(Tooltip.create(Component.literal("Your extra Gemstone Powder in %, e.g. 71. Used to work out how rare a "
				+ "chest's powder was before your buffs.\nEmpty = detect: the Powder Buff perk (open /hotm once), your drill, "
				+ "a powder accessory (open your Accessory Bag once) and a legendary Scatha (pet in the tab list, or "
				+ "Autopet).\nDon't count the 2x event in.")));
		addRenderableWidget(buff);
		dropdown(c3(1), y, bw, "2x event", EVENT_NAMES, EVENT_COLORS, () -> cfg.powderEvent, v -> cfg.powderEvent = v,
				"The 2x Powder mining event.\nDetect: from chat, the boss bar and the tab list.");
		addRenderableWidget(toggle(c3(2), y, bw, "Chat shows 2x", () -> cfg.powderChatDoubled, v -> cfg.powderChatDoubled = v,
				"During 2x Powder: ON if the amount in the chest's chat message is already doubled. If chests look too rare or "
						+ "too small during the event, switch this."));
		y += ROW + 1;
		note(Powder.buffStatus(), Powder.buffKnown() ? GREEN : YELLOW, y);
		buffNote = notes.getLast();
		y += 10;
		note((Powder.inHollows() ? "You're in the Crystal Hollows. " : "You're not in the Crystal Hollows. ")
				+ (Powder.doubled() ? "2x Powder is on." : "2x Powder is off."), GRAY, y);
		y += 10;
		note(Powder.lastChestText(), GRAY, y);

		y += 14;
		section("While you powder mine (Crystal Hollows)", y);
		y += 11;
		addRenderableWidget(toggle(c2(0), y, half, "Hardstone combo", () -> cfg.powderCombo, v -> {
			cfg.powderCombo = v;
			if (!v) PowderCombo.clear();
		}, "A combo meter just for powder mining: +1 for every hard stone you break. Shows the chests you dug up, their powder "
				+ "and how many blocks since the last one. Separate from the gemstone combo, and silent."));
		tipped(new IntSlider(c2(1), y, half, "Combo ends after", 2, 30, 1, cfg.powderComboTimeout, v -> v + "s",
				v -> cfg.powderComboTimeout = v), "The hardstone combo ends when you don't break hard stone for this long.");
		y += ROW;
		addRenderableWidget(toggle(c2(0), y, half, "Hide gem meters", () -> cfg.powderNoGemMeters, v -> cfg.powderNoGemMeters = v,
				"Turn the gemstone combo and the style meter off while you're powder mining: no meters, popups or sounds from them.\n"
						+ "Starts after 20 hardstone in 10 seconds or when a treasure chest spawns, and ends 15 seconds after your last "
						+ "hardstone or chest."));
		addRenderableWidget(toggle(c2(1), y, half, "Hide highlights", () -> cfg.powderNoHighlights, v -> cfg.powderNoHighlights = v,
				"Hide gemstone highlights, block counts and the path while you're powder mining.\nStarts after 20 hardstone in 10 "
						+ "seconds or when a treasure chest spawns. They come back 15 seconds after your last hardstone or chest."));
		y += ROW;
		addRenderableWidget(Button.builder(Component.literal("Move / resize HUD"),
						b -> minecraft.gui.setScreen(new TrackerEditScreen(this)))
				.bounds(c3(0), y, bw, 20)
				.tooltip(Tooltip.create(Component.literal("Drag the hardstone combo where you want it; scroll over it to resize.")))
				.build());
		addRenderableWidget(Button.builder(Component.literal("Reset best"), b -> {
					cfg.powderComboBest = 0;
					setStatus("Best hardstone combo reset", GREEN);
				})
				.bounds(c3(1), y, bw, 20)
				.tooltip(Tooltip.create(Component.literal(String.format(java.util.Locale.ROOT,
						"Forget your highest hardstone combo (now %,d).", cfg.powderComboBest))))
				.build());

		y += ROW + 4;
		section("Mithril powder", y);
		y += 11;
		addRenderableWidget(toggle(c3(0), y, bw, "Popups", () -> cfg.mithrilPopups, v -> {
			cfg.mithrilPopups = v;
			rebuildWidgets();
		}, "Show about how much Mithril Powder each mithril block gave you, above the block. Blocks broken by Mining Spread count "
				+ "too.\nIt's an estimate: Hypixel only shows your total, so the mod shares what you gained over the blocks you "
				+ "broke lately. Blue mithril is worth more than green, green more than gray."));
		tipped(new IntSlider(c3(1), y, bw, "Text size", 50, 250, 10, cfg.mithrilPopupSize, v -> v + "%",
				v -> cfg.mithrilPopupSize = v), "How big the powder numbers above the blocks are.");
		addRenderableWidget(Button.builder(Component.literal("Relearn powder"), b -> {
					Mithril.relearn();
					rebuildWidgets();
					setStatus("Will learn from the next blocks you break", GREEN);
				})
				.bounds(c3(2), y, bw, 20)
				.tooltip(Tooltip.create(Component.literal("Forget what was learned and start again, e.g. after big changes to your "
						+ "gear or Heart of the Mountain. Small changes are picked up by themselves.")))
				.build());
		y += ROW + 1;
		note(Mithril.rateText(), WHITE, y);
		y += 10;
		if (cfg.mithrilPopups) {
			note(Mithril.totalText(), Mithril.totalKnown() ? GREEN : GRAY, y);
			y += 12;
		}
		y += 4;
		section("Mithril break sound", y);
		y += 11;
		addRenderableWidget(toggle(c2(0), y, half, "Custom break sound", () -> cfg.mithrilSound, v -> {
			cfg.mithrilSound = v;
			if (v) mithrilPreview();
		}, "Play one of the mod's sounds when you break mithril, instead of the normal block sound."));
		mithrilSoundDropdown(c2(1), y, half);
		y += ROW;
		tipped(new IntSlider(c3(0), y, bw, "Volume", 0, 100, 5, cfg.mithrilSoundVolume, v -> v + "%", v -> {
			cfg.mithrilSoundVolume = v;
			mithrilPreview();
		}), "How loud the mithril break sound is.");
		tipped(new IntSlider(c3(1), y, bw, "Pitch", 50, 200, 5, cfg.mithrilSoundPitch, v -> v + "%", v -> {
			cfg.mithrilSoundPitch = v;
			mithrilPreview();
		}), "Lower = deeper, higher = brighter. 100% is the normal pitch of the style.");
		addRenderableWidget(toggle(c3(2), y, bw, "On spread", () -> cfg.mithrilSoundSpread, v -> cfg.mithrilSoundSpread = v,
				"Blocks broken by Mining Spread make the sound too: quieter, one after another, each a little higher."));
		bottomBar(false);
	}

	/** The powder buff line, updated while you type. */
	private Object[] buffNote;

	private void initMiscPage() {
		int y = 32 - pageScroll;
		section("Particles & screen overlays", y);
		y += 11;
		IntSlider particles = new IntSlider(c3(0), y, bw, "Particles", 0, 8, 1, cfg.particleRadius,
				v -> v == 0 ? "all" : "hide " + v + "m", v -> cfg.particleRadius = v);
		particles.setTooltip(Tooltip.create(Component.literal(
				"Don't draw particles (block breaking, smoke, ...) this close to you.")));
		addRenderableWidget(particles);
		addRenderableWidget(toggle(c3(1), y, bw, "Hide frost", () -> cfg.noColdOverlay, v -> cfg.noColdOverlay = v,
				"Hide the frosty overlay you get when freezing in powder snow."));
		addRenderableWidget(toggle(c3(2), y, bw, "Hide fire", () -> cfg.noFireOverlay, v -> cfg.noFireOverlay = v,
				"Hide the flames over your screen while you're on fire."));

		y += ROW + 4;
		section("Auto message", y);
		y += 11;
		addRenderableWidget(toggle(c3(0), y, bw, "Mineshaft msg", () -> cfg.mineshaftMessage, v -> cfg.mineshaftMessage = v,
				"Each time you enter a Glacite Mineshaft, send the message on the right once (1.5 s after you arrive). "
						+ "Start it with / for a command, e.g. /pc for party chat. This really sends it, so follow the server's rules."));
		EditBox msg = new EditBox(font, c3(1), y, bw * 2 + 4, 20, Component.literal("Mineshaft message"));
		msg.setMaxLength(256);
		msg.setHint(Component.literal("/pc Entered a Mineshaft!").withColor(GRAY));
		msg.setValue(cfg.mineshaftText);
		msg.setResponder(v -> cfg.mineshaftText = v);
		msg.setTooltip(Tooltip.create(Component.literal("The message sent when you enter a mineshaft. /pc ... = party chat, "
				+ "/gc ... = guild chat, no / = normal chat.")));
		addRenderableWidget(msg);
		y += ROW + 1;
		note(cfg.mineshaftMessage ? (MineshaftMessage.inside() ? "You're in a mineshaft now." : "Waiting for a mineshaft.")
				+ (MineshaftMessage.sentCount() > 0 ? " Last sent: " + MineshaftMessage.lastSent() : "")
				: "Off: nothing is sent.", cfg.mineshaftMessage ? GREEN : GRAY, y);

		y += 14;
		section("Cosmetics", y);
		y += 11;
		addRenderableWidget(toggle(c3(0), y, bw * 2 + 4, "Contributor Cosmetics", () -> cfg.contributorCosmetics,
				v -> cfg.contributorCosmetics = v,
				"Show Glass Addons contributors' names as see-through prism glass in chat, the tab list and nametags. "
						+ "Only changes how they look for you."));
		List<String> known = new java.util.ArrayList<>();
		for (ContributorCosmetics.Contributor c : ContributorCosmetics.CONTRIBUTORS) {
			String n = ContributorCosmetics.nameOf(c);
			if (n != null) known.add(n);
		}
		Component sample = known.isEmpty()
				? Component.literal("Contributor").withStyle(s -> s.withFont(ContributorCosmetics.GLASS_FONT))
				: ContributorCosmetics.decorate(Component.literal(String.join("  ", known)).withColor(WHITE));
		notes.add(new Object[] {Component.literal(cfg.contributorCosmetics ? "Looks like: " : "Off: ").append(sample),
				GRAY, left, y + ROW + 1});
		bottomBar(true);
	}

	/** The highlighted block list, colors, add/remove. */
	private void initBlocksPage() {
		int listTop = 30;
		int listBottom = height - 32;
		list = new BlockList(minecraft, width, Math.max(24, listBottom - listTop), listTop, 24);
		fillRows();
		addRenderableWidget(list);


		addRenderableWidget(Button.builder(Component.literal("Enable all"), b -> setAll(true))
				.bounds(left, height - 26, 70, 20).build());
		addRenderableWidget(Button.builder(Component.literal("Disable all"), b -> setAll(false))
				.bounds(left + 74, height - 26, 70, 20).build());
		bottomBar(false);
	}

	// ---------------------------------------------------------------- packs

	private static final int PACK_COLOR = 0xFF80E0FF;

	/** Built-in styles followed by your own packs (marked with a note). */
	private static String[] withPacks(String[] builtIn, String[] packs) {
		String[] all = java.util.Arrays.copyOf(builtIn, builtIn.length + packs.length);
		for (int i = 0; i < packs.length; i++) all[builtIn.length + i] = "♪ " + packs[i];
		return all;
	}

	private static int[] packColors(int builtIn, int packs, int[] builtInColors) {
		int[] c = new int[builtIn + packs];
		for (int i = 0; i < c.length; i++) c[i] = i < builtIn ? (builtInColors == null ? GOLD : builtInColors[i]) : PACK_COLOR;
		return c;
	}

	private static int packIndex(String pack, String[] packs, int builtIn, int fallback) {
		for (int i = 0; i < packs.length; i++) if (packs[i].equals(pack)) return builtIn + i;
		return fallback;
	}

	private void funSoundDropdown(int x, int y, int w, String label) {
		String[] packs = CustomSounds.names();
		int n = PristineFx.SOUND_PROFILES.length;
		dropdown(x, y, w, label, withPacks(PristineFx.SOUND_PROFILES, packs), packColors(n, packs.length, null),
				() -> packIndex(cfg.funSoundPack, packs, n, cfg.funSoundProfile), v -> {
					if (v < n) {
						cfg.funSoundProfile = v;
						cfg.funSoundPack = "";
					} else {
						cfg.funSoundPack = packs[v - n];
						CustomSounds.preload(cfg.funSoundPack);
					}
					PristineFx.previewSound(1);
					if (page == PACKS) rebuildWidgets();
				}, "Classic: coin clinks + chimes. Arcade: 8-bit blips and fanfares. Chimes: soft bells and amethyst. "
						+ "Casino: coin waterfalls and a jackpot. Bricks: plastic bricks. Winter: icicles, frost and sleigh bells. 4x and 5x get their own big "
						+ "sounds in every style.\n♪ = your own sound packs (see the Help tab).");
	}

	private static long previewedAt;

	/** Hear the mithril break sound (not on every pixel of a slider). */
	private void mithrilPreview() {
		long now = System.currentTimeMillis();
		if (now - previewedAt < 120 || minecraft.player == null) return;
		previewedAt = now;
		PristineFx.mithrilSound(minecraft.player.getEyePosition(), 1f, 1f);
	}

	private void mithrilSoundDropdown(int x, int y, int w) {
		String[] packs = CustomSounds.names();
		int n = PristineFx.SOUND_PROFILES.length;
		dropdown(x, y, w, "Sound", withPacks(PristineFx.SOUND_PROFILES, packs), packColors(n, packs.length, null),
				() -> packIndex(cfg.mithrilSoundPack, packs, n, cfg.mithrilSoundProfile), v -> {
					if (v < n) {
						cfg.mithrilSoundProfile = v;
						cfg.mithrilSoundPack = "";
					} else {
						cfg.mithrilSoundPack = packs[v - n];
						CustomSounds.preload(cfg.mithrilSoundPack);
					}
					mithrilPreview();
				}, "The break sound of this style. ♪ = your own sound packs: they need a \"break\" file (see the Help tab).");
	}

	private void comboSoundDropdown(int x, int y, int w, String label) {
		String[] packs = CustomSounds.names();
		int n = PristineFx.COMBO_SOUND_PROFILES.length;
		dropdown(x, y, w, label, withPacks(PristineFx.COMBO_SOUND_PROFILES, packs), packColors(n, packs.length, null),
				() -> packIndex(cfg.comboSoundPack, packs, n, cfg.comboSoundProfile), v -> {
					if (v < n) {
						cfg.comboSoundProfile = v;
						cfg.comboSoundPack = "";
					} else {
						cfg.comboSoundPack = packs[v - n];
						CustomSounds.preload(cfg.comboSoundPack);
					}
					PristineFx.comboSound(0, 50);
					if (page == PACKS) rebuildWidgets();
				}, "Combo sounds. Match Coins: same as your Coins sound (style or pack). Classic: amethyst and chimes. "
						+ "Arcade: 8-bit jingles with drums. Chimes: bells. Casino: coins, cowbells and a jackpot siren. Winter: icicles and sleigh bells.\n"
						+ "♪ = your own sound packs (see the Help tab).");
	}

	/** Small text lines drawn on the page: text, color, x, y. */
	private final List<Object[]> notes = new ArrayList<>();

	private void note(String text, int color, int y) {
		notes.add(new Object[] {fit(text), color, left, y});
	}

	private String fit(String s) {
		return font.width(s) <= FULL ? s : font.plainSubstrByWidth(s, FULL - font.width("...")) + "...";
	}

	private void initPacksPage() {
		int y = 32 - pageScroll;
		addRenderableWidget(Button.builder(Component.literal(cfg.showHint ? "Disable hint" : "Enable hint")
						.withColor(cfg.showHint ? YELLOW : GREEN), b -> {
					cfg.showHint = !cfg.showHint;
					rebuildWidgets();
				})
				.bounds(left, y, FULL, 26)
				.tooltip(Tooltip.create(Component.literal("The big \"TIP\" text next to the Blocks, Coins and Combo settings.")))
				.build());
		y += 32;
		section("Sound packs", y);
		y += 11;
		funSoundDropdown(c3(0), y, bw, "Coins");
		comboSoundDropdown(c3(1), y, bw, "Combo");
		addRenderableWidget(Button.builder(Component.literal("Open folder"), b -> openFolder(CustomSounds.DIR))
				.bounds(c3(2), y, bw, 20)
				.tooltip(Tooltip.create(Component.literal("Open config/glassaddons/soundpacks. Make a folder in there for "
						+ "each pack and put your sound files in it (see the Help tab).")))
				.build());
		y += ROW + 1;
		List<CustomSounds.Pack> sp = CustomSounds.packs();
		if (sp.isEmpty()) {
			note("No sound packs yet. Make a folder in soundpacks with your .ogg/.mp3/.wav files.", GRAY, y);
			y += 10;
		} else {
			note(sp.size() + (sp.size() == 1 ? " sound pack: " : " sound packs: ")
					+ String.join(", ", CustomSounds.names()), GRAY, y);
			y += 10;
			java.util.LinkedHashSet<String> shown = new java.util.LinkedHashSet<>();
			shown.add(cfg.funSoundPack);
			shown.add(cfg.comboSoundPack);
			shown.add(cfg.mithrilSoundPack);
			for (String name : shown) {
				CustomSounds.Pack p = CustomSounds.find(name);
				if (p == null) continue;
				note(p.name() + ": " + p.fileCount() + " files for " + String.join(", ", p.slots().keySet()), PACK_COLOR, y);
				y += 10;
				List<String> problems = new ArrayList<>(p.unknown());
				for (List<java.nio.file.Path> l : p.slots().values()) {
					for (java.nio.file.Path f : l) {
						String err = CustomSounds.error(f);
						if (err != null) problems.add(f.getFileName() + " (" + err + ")");
					}
				}
				if (!p.unknown().isEmpty() || !problems.isEmpty()) {
					note("Not used: " + String.join(", ", problems), YELLOW, y);
					y += 10;
				}
			}
		}

		y += 4;
		section("Coin & gem pictures", y);
		y += 11;
		String[] tp = CustomTextures.names();
		String[] texOptions = new String[tp.length + 1];
		texOptions[0] = "Off";
		for (int i = 0; i < tp.length; i++) texOptions[i + 1] = tp[i];
		int[] texColors = packColors(1, tp.length, new int[] {GRAY});
		dropdown(c3(0), y, bw, "Pictures", texOptions, texColors,
				() -> packIndex(cfg.texturePack, tp, 1, 0), v -> {
					cfg.texturePack = v == 0 ? "" : tp[v - 1];
					rebuildWidgets();
				}, "Draw your own pictures instead of the 3D coins / gems (see the Help tab).");
		IntSlider detail = new IntSlider(c3(1), y, bw, "Detail", 8, 32, 4, cfg.textureDetail, v -> v + " px",
				v -> cfg.textureDetail = v);
		detail.setTooltip(Tooltip.create(Component.literal("Pictures are drawn as pixel art this many pixels big. "
				+ "More looks sharper but is slower with lots of coins.")));
		addRenderableWidget(detail);
		addRenderableWidget(Button.builder(Component.literal("Open folder"), b -> openFolder(CustomTextures.DIR))
				.bounds(c3(2), y, bw, 20)
				.tooltip(Tooltip.create(Component.literal("Open config/glassaddons/texturepacks. Make a folder in there "
						+ "for each pack with coin.png, gem.png, ... (see the Help tab).")))
				.build());
		y += ROW + 1;
		List<CustomTextures.Pack> tps = CustomTextures.packs();
		CustomTextures.Pack cur = CustomTextures.find(cfg.texturePack);
		if (tps.isEmpty()) {
			note("No picture packs yet. Make a folder in texturepacks with coin.png / gem.png.", GRAY, y);
			y += 10;
		} else if (cur != null) {
			note(cur.name() + ": " + String.join(", ", cur.files().keySet()), PACK_COLOR, y);
			y += 10;
			List<String> problems = new ArrayList<>(cur.unknown());
			for (java.nio.file.Path f : cur.files().values()) {
				try {
					CustomTextures.load(f, cfg.textureDetail);
				} catch (Exception e) {
					problems.add(f.getFileName() + " (" + e.getMessage() + ")");
				}
			}
			if (!problems.isEmpty()) {
				note("Not used: " + String.join(", ", problems), YELLOW, y);
				y += 10;
			}
		} else {
			note(tps.size() + (tps.size() == 1 ? " picture pack: " : " picture packs: ")
					+ String.join(", ", tp), GRAY, y);
			y += 10;
		}

		y += 4;
		section("Rank icons", y);
		y += 11;
		String[] ip = CustomIcons.names();
		String[] iconOptions = new String[ip.length + 1];
		iconOptions[0] = "Letters";
		System.arraycopy(ip, 0, iconOptions, 1, ip.length);
		dropdown(c3(0), y, bw * 2 + 4, "Icons", iconOptions, packColors(1, ip.length, new int[] {GRAY}),
				() -> packIndex(cfg.iconPack, ip, 1, 0), v -> {
					cfg.iconPack = v == 0 ? "" : ip[v - 1];
					rebuildWidgets();
				}, "Your own .png pictures instead of the rank letters (D, C, B, A, S, ...) on the combo, style and hardstone "
						+ "meters. Two examples are included; copy one to start your own (see the Help tab).");
		addRenderableWidget(Button.builder(Component.literal("Open folder"), b -> openFolder(CustomIcons.DIR))
				.bounds(c3(2), y, bw, 20)
				.tooltip(Tooltip.create(Component.literal("Open config/glassaddons/iconpacks. Make a folder in there for each "
						+ "pack with rank_d.png ... rank_sss.png.")))
				.build());
		y += ROW + 1;
		CustomIcons.Pack icons = CustomIcons.find(cfg.iconPack);
		if (icons == null) {
			note("Pick an example to see it on your meters, or add your own .png files.", GRAY, y);
		} else {
			note(icons.name() + ": " + String.join(", ", icons.files().keySet()), PACK_COLOR, y);
			List<String> problems = new ArrayList<>(icons.unknown());
			for (java.nio.file.Path f : icons.files().values()) {
				if (CustomIcons.error(f) != null) problems.add(f.getFileName() + " (" + CustomIcons.error(f) + ")");
			}
			if (!problems.isEmpty()) {
				y += 10;
				note("Not used: " + String.join(", ", problems), YELLOW, y);
			}
		}
		y += 10;

		y += 4;
		section("Packs", y);
		y += 11;
		addRenderableWidget(Button.builder(Component.literal("Reload packs"), b -> {
					CustomSounds.reload();
					CustomTextures.reload();
					CustomIcons.reload();
					rebuildWidgets();
					setStatus("Packs reloaded: " + CustomSounds.packs().size() + " sound, "
							+ CustomTextures.packs().size() + " picture, " + CustomIcons.packs().size() + " icon", GREEN);
				})
				.bounds(c3(0), y, bw, 20)
				.tooltip(Tooltip.create(Component.literal("Look for new or changed packs (after you add files).")))
				.build());
		Dropdown test = dropdown(c3(1), y, bw, "Test proc", TEST_NAMES, TEST_COLORS, null, v -> {
			onClose();
			PristineFx.trigger(v + 1, 7_680L * (v + 1));
		}, "Close the menu and play a proc on the block you're looking at.");
		test.button.setMessage(Component.literal("Test proc ▾"));
		addRenderableWidget(Button.builder(Component.literal("How to make one"), b -> showPage(HELP))
				.bounds(c3(2), y, bw, 20).build());
		bottomBar(false);
	}

	private void openFolder(java.nio.file.Path dir) {
		try {
			java.nio.file.Files.createDirectories(dir);
		} catch (java.io.IOException ignored) {
		}
		net.minecraft.util.Util.getPlatform().openPath(dir);
	}

	// ---------------------------------------------------------------- help

	/** Help text lines: text, color. */
	private final List<Object[]> helpLines = new ArrayList<>();
	private static int helpScroll;
	private static final int HELP_TOP = 32;
	private static final int LINE = 10;

	private void help(String text, int color) {
		if (text.isEmpty()) {
			helpLines.add(new Object[] {"", color});
			return;
		}
		// Keep the indent of indented lines when wrapping.
		String indent = text.startsWith("  ") ? "      " : "";
		StringBuilder line = new StringBuilder();
		for (String word : text.split(" ", -1)) {
			String next = line.isEmpty() ? word : line + " " + word;
			if (font.width(next) > FULL && !line.isEmpty()) {
				helpLines.add(new Object[] {line.toString(), color});
				line = new StringBuilder(indent + word);
			} else {
				line = new StringBuilder(next);
			}
		}
		helpLines.add(new Object[] {line.toString(), color});
	}

	private void heading(String text) {
		if (!helpLines.isEmpty()) help("", WHITE);
		helpLines.add(new Object[] {"§" + text, ACCENT});
	}

	private void initHelpPage() {
		heading("Your own sound packs");
		help("1. Press \"Open sound folder\" below (it's .minecraft/config/glassaddons/soundpacks).", WHITE);
		help("2. Make a folder in there. Its name is your pack's name, e.g. \"My Pack\".", WHITE);
		help("3. Put sound files in it, named after when they should play (list below).", WHITE);
		help("4. Packs tab: press \"Reload packs\", then pick your pack (♪) as the Coins or Combo sound.", WHITE);
		help("Formats: .ogg, .mp3, .wav (also .aiff, .au). Sounds longer than 12 seconds are cut off. Volume "
				+ "follows the Coins Volume slider and Minecraft's Master volume.", GRAY);
		help("", WHITE);
		help("File names:", GOLD);
		for (String[] s : CustomSounds.SLOTS) help("  " + s[0] + "  -  " + s[1], WHITE);
		help("", WHITE);
		help("More files for one moment play at random: proc1.ogg, proc1_2.ogg, proc1 (3).mp3 ...", GRAY);
		help("Missing proc sizes use the next smaller one (proc4 -> proc3 -> ... -> proc). combo_1000 falls back "
				+ "to combo_250, then combo_milestone; combo_best to combo_milestone; chest_found to combo_250.", GRAY);
		help("Anything else that's missing plays the built-in sound style you had picked before, so a pack with "
				+ "only proc sounds still has combo sounds.", GRAY);

		heading("Your own coin & gem pictures");
		help("1. Press \"Open picture folder\" below (.minecraft/config/glassaddons/texturepacks).", WHITE);
		help("2. Make a folder in there for your pack and put pictures in it:", WHITE);
		help("  coin.png  -  the coins", WHITE);
		help("  gem.png  -  every gem, tinted in the gemstone's color (draw it white / light gray)", WHITE);
		help("  gem_ruby.png, gem_jade.png, ...  -  one gemstone type, used as it is (not tinted)", WHITE);
		help("3. Packs tab: press \"Reload packs\" and pick it under Pictures.", WHITE);
		help("Formats: .png (keeps transparency), .jpg, .gif, .bmp. Pictures become small pixel art (Detail: 8-32 "
				+ "pixels), so bold, simple pictures with a transparent background look best. Empty borders are cut "
				+ "off. Coin hue, size and opacity (Coins tab) still work. Anything missing stays the normal 3D model.",
				GRAY);
		help("Gem types: " + String.join(", ", GemModels.GEM_TYPES).toLowerCase(java.util.Locale.ROOT) + ".", GRAY);

		heading("Your own rank icons");
		help("Swap the rank letters on the combo, style and hardstone meters for .png pictures.", WHITE);
		help("1. Packs tab, Rank icons: press \"Open folder\" (.minecraft/config/glassaddons/iconpacks).", WHITE);
		help("2. Copy one of the Example folders, rename it, and swap the pictures for yours.", WHITE);
		help("  rank_d, rank_c, rank_b, rank_a, rank_s, rank_ss, rank_sss  -  used on every meter", WHITE);
		help("  combo_..., style_..., powder_...  -  just for one meter (e.g. combo_pristine.png, style_tasss.png)", WHITE);
		help("  chest  -  treasure chests on the hardstone combo", WHITE);
		help("3. Packs tab: press \"Reload packs\" and pick it under Icons.", WHITE);
		help("Any size works; 128 to 512 pixels with a see-through background looks best. Ranks without a picture keep "
				+ "their letter.", GRAY);

		heading("Example");
		help("  config/glassaddons/soundpacks/My Pack/  break.ogg, proc1.mp3, proc1_2.mp3, proc5.wav, combo_1000.mp3",
				WHITE);
		help("  config/glassaddons/texturepacks/Emerald/  coin.png, gem.png, gem_ruby.png", WHITE);
		help("Each folder also has a README.txt with this list.", GRAY);

		heading("Style meter");
		help("Rates how cleanly you mine the blocks you pick on the Style tab (gemstones by default).", WHITE);
		help("Every block is timed from your first hit until it breaks, and compared with how fast it can break: "
				+ "30 x block strength / Mining Speed ticks (at least 4), read from your tab list's Stats widget.", WHITE);
		help("  PERFECT: broke as fast as possible. CLEAN: close to it. SLOW: well under full speed.", GRAY);
		help("  FLICK: started the next block almost right away. CHAIN: clean blocks in a row (more points).", GRAY);
		help("  EARLY FLICK: you moved to the next block before the last one broke, and it still broke (a tech, "
				+ "bonus points). LET GO: a block you moved off is still there 0.4 s later. Drains the meter.", GRAY);
		help("Ranks go D, C, B, A, S, SS, TASSS. Each rank needs a recent efficiency (last few blocks): C 45%, "
				+ "B 60%, A 72%, S 82%, SS 90%, TASSS 95%. You can't climb past what you're earning, and if you slip below "
				+ "your rank it drops fast.", WHITE);
		help("Efficiency % = the time blocks should take / the time they took (break + switch), over the last minute (or up to an hour, or the whole session). History keeps every session. "
				+ "break = how fast each block broke, flow = how little time went between blocks.", WHITE);
		help("How long each block really takes (lag included) is learned from your quicker breaks and keeps adjusting, "
				+ "so ping and formula errors don't count against you; up to 1 tick over counts as full speed. "
				+ "Time you spend not mining during a session is downtime: it lowers the % and drains the meter. "
				+ "Stop for longer than \"Session ends\" and the session ends with a summary.", GRAY);

		heading("Powder mining");
		help("In the Crystal Hollows, the treasure chests you dig up burst into coins and crystals when you open them.", WHITE);
		help("The powder in chat is divided by your powder buff (and 2x Powder) to see which roll it was: common 80-240, "
				+ "uncommon 240-1,200, rare 1,200-4,800. Bigger rolls get bigger bursts and sounds.", WHITE);
		help("Your buff is detected, or type it in on the Powder tab. To detect it, open /hotm once.", GRAY);

		heading("Mithril powder");
		help("The +number above a mithril block is about how much Mithril Powder it gave you, Mining Spread included.", WHITE);
		help("Hypixel only shows your total, so the mod shares what you gained over the blocks you broke lately. It needs to see "
				+ "your total: turn on the Powders widget with /widget. The more you mine, the closer it gets. Until then it's a "
				+ "guess from the block type and your powder buff.", GRAY);

		heading("The other tabs");
		help("Highlights / Blocks: which blocks get boxes and how they look. Turn the boxes off with Highlights; everything else keeps working. G turns the whole mod on or off.", GRAY);
		help("Path: a route to the nearest vein.", GRAY);
		help("Coins: coin bursts, coin text, sounds and the proc tracker. Combo: the gemstone combo meter and its popups. "
				+ "Style: the mining style meter. Misc: particles, overlays and the mineshaft message.", GRAY);
		help("Long tabs scroll with the mouse wheel. Move / resize HUD: drag a box to move it, drag its corner "
				+ "(or scroll over it) to resize.", GRAY);
		help("Hover over any button for what it does.", GRAY);

		helpScroll = Math.clamp(helpScroll, 0, helpMax());
		int bwh = 110;
		addRenderableWidget(Button.builder(Component.literal("Open sound folder"), b -> openFolder(CustomSounds.DIR))
				.bounds(left, height - 26, bwh, 20).build());
		addRenderableWidget(Button.builder(Component.literal("Open picture folder"), b -> openFolder(CustomTextures.DIR))
				.bounds(left + bwh + 4, height - 26, bwh, 20).build());
		bottomBar(false);
	}

	private int helpBottom() {
		return height - 32;
	}

	private int helpMax() {
		return Math.max(0, helpLines.size() * LINE - (helpBottom() - HELP_TOP));
	}

	/** For tests. */
	public int helpLineCount() {
		return helpLines.size();
	}

	private void drawHelp(GuiGraphicsExtractor g) {
		int top = HELP_TOP, bottom = helpBottom();
		g.fill(left - 6, top - 3, left + FULL + 6, bottom + 2, 0x60000000);
		g.enableScissor(left - 6, top - 2, left + FULL + 6, bottom + 1);
		int y = top - helpScroll;
		for (Object[] l : helpLines) {
			String s = (String) l[0];
			if (y > top - LINE && y < bottom) {
				if (s.startsWith("§")) {
					g.text(font, s.substring(1), left, y, (int) l[1], true);
					g.fill(left + font.width(s.substring(1)) + 5, y + 4, left + FULL, y + 5, 0x50FFFFFF);
				} else {
					g.text(font, s, left, y, (int) l[1], true);
				}
			}
			y += LINE;
		}
		g.disableScissor();
		int max = helpMax();
		if (max > 0) { // scroll bar
			int h = bottom - top;
			int barH = Math.max(12, h * h / (h + max));
			int barY = top + (h - barH) * helpScroll / max;
			g.fill(left + FULL + 3, barY, left + FULL + 5, barY + barH, 0xA0FFFFFF);
		}
	}

	// ---------------------------------------------------------------- tip beside the settings

	/** Where the text may wrap (after a slash too, so it fits narrow windows). */
	private static final String[] TIP = {"TIP:", "You", "can", "add", "your", "own", "sounds/", "rank", "icon", "here!"};
	/** Where the tip is drawn: x, y, width, height; null = not on this tab, or no room beside the settings. */
	private int[] tipBox;

	/** Breaks the tip into lines at most this wide (font pixels). */
	private List<String> tipLines(int max) {
		List<String> lines = new ArrayList<>();
		String line = TIP[0]; // "TIP:" gets its own line
		lines.add(line);
		line = "";
		for (int i = 1; i < TIP.length; i++) {
			String next = line.isEmpty() ? TIP[i] : line + (line.endsWith("/") ? "" : " ") + TIP[i];
			if (!line.isEmpty() && font.width(next) > max) {
				lines.add(line);
				next = TIP[i];
			}
			line = next;
		}
		lines.add(line);
		return lines;
	}

	/** Big text left of the settings on the Blocks, Coins and Combo tabs, as big as fits. Clicking it opens Packs. */
	private void drawTip(GuiGraphicsExtractor g, int mouseX, int mouseY) {
		tipBox = null;
		if (!cfg.showHint || page != BLOCKS && page != FUN && page != COMBO) return;
		int space = left - 16, top = 32, bottom = height - 32;
		int longest = 0;
		for (String w : TIP) longest = Math.max(longest, font.width(w));
		for (float scale = 3f; scale >= 1f; scale -= 0.25f) {
			if (longest * scale > space) continue;
			List<String> lines = tipLines((int) (space / scale));
			int step = font.lineHeight + 2, h = Math.round(lines.size() * step * scale);
			if (h > bottom - top) continue;
			int w = 0;
			for (String l : lines) w = Math.max(w, font.width(l));
			w = Math.round(w * scale);
			int x = Math.max(6, (left - 6 - w) / 2), y = top + (bottom - top - h) / 2;
			tipBox = new int[] {x, y, w, h};
			boolean hover = inTip(mouseX, mouseY);
			g.pose().pushMatrix();
			g.pose().translate(x, y);
			g.pose().scale(scale, scale);
			for (int i = 0; i < lines.size(); i++) {
				g.text(font, lines.get(i), 0, i * step, i == 0 ? GOLD : hover ? PACK_COLOR : WHITE, true);
			}
			g.pose().popMatrix();
			return;
		}
	}

	private boolean inTip(double x, double y) {
		return tipBox != null && x >= tipBox[0] && y >= tipBox[1] && x < tipBox[0] + tipBox[2] && y < tipBox[1] + tipBox[3];
	}

	/** For tests: the tip's box (or null) and the current tab. */
	public int[] tipBox() {
		return tipBox;
	}

	/** For tests: open the tab whose name has this in it. */
	public void openTab(String name) {
		for (int i = 0; i < TABS.length; i++) if (TABS[i].contains(name)) showPage(i);
	}

	public String tabName() {
		return TABS[page];
	}

	private void showPage(int p) {
		page = p;
		pageScroll = 0;
		lastPage = p;
		status = "";
		rebuildWidgets();
	}

	// ---------------------------------------------------------------- dropdowns

	/**
	 * A button showing "Label: Value ▾". Clicking it pops out every option in a list on top of the menu; click
	 * one to pick it, or anywhere else to close.
	 */
	private final class Dropdown {
		final String label;
		final String[] options;
		final int[] colors;
		/** Current choice, or null for an action menu (no current value). */
		final IntSupplier get;
		final IntConsumer set;
		final Button button;

		Dropdown(int x, int y, int w, String label, String[] options, int[] colors, IntSupplier get, IntConsumer set,
				String tip) {
			this.label = label;
			this.options = options;
			this.colors = colors;
			this.get = get;
			this.set = set;
			this.button = Button.builder(Component.empty(), b -> open = open == this ? null : this)
					.bounds(x, y, w, 20)
					.tooltip(Tooltip.create(Component.literal(tip)))
					.build();
			refresh();
		}

		int color(int i) {
			return colors == null ? GOLD : colors[i];
		}

		void refresh() {
			if (get == null) {
				button.setMessage(Component.literal(label + " ▾"));
				return;
			}
			int v = Math.clamp(get.getAsInt(), 0, options.length - 1);
			// Long values ("Gems & Coins") drop the "Look:" prefix so they fit the button.
			String prefix = font.width(label + ": " + options[v] + " ▾") > button.getWidth() - 10 ? "" : label + ": ";
			button.setMessage(Component.literal(prefix).append(Component.literal(options[v]).withColor(color(v)))
					.append(Component.literal(" ▾").withColor(GRAY)));
		}

		int itemH() {
			return 14;
		}

		int popupW() {
			int w = button.getWidth();
			for (String o : options) w = Math.max(w, font.width(o) + 22);
			return w;
		}

		int popupX() {
			return Math.min(button.getX(), width - popupW() - 2);
		}

		int popupY() {
			int h = options.length * itemH() + 4;
			int below = button.getY() + 21;
			return below + h > height - 2 ? button.getY() - h - 1 : below;
		}

		int optionAt(double mx, double my) {
			int x = popupX(), y = popupY() + 2;
			if (mx < x || mx >= x + popupW()) return -1;
			int i = (int) Math.floor((my - y) / itemH());
			return my >= y && i >= 0 && i < options.length ? i : -1;
		}

		void select(int i) {
			set.accept(i);
			refresh();
		}

		void draw(GuiGraphicsExtractor g, int mx, int my) {
			int x = popupX(), y = popupY(), w = popupW(), h = options.length * itemH() + 4;
			g.fill(x, y, x + w, y + h, 0xF0101016);
			g.outline(x, y, w, h, 0xFF8090A0);
			int cur = get == null ? -1 : get.getAsInt();
			int hover = optionAt(mx, my);
			for (int i = 0; i < options.length; i++) {
				int iy = y + 2 + i * itemH();
				if (i == hover) g.fill(x + 1, iy, x + w - 1, iy + itemH(), 0xFF2E3A4E);
				if (i == cur) {
					g.fill(x + 1, iy, x + 3, iy + itemH(), ACCENT);
					g.text(font, "✔", x + w - 12, iy + 3, ACCENT, true);
				}
				g.text(font, options[i], x + 8, iy + 3, color(i), true);
			}
		}
	}

	private Dropdown dropdown(int x, int y, int w, String label, String[] options, int[] colors, IntSupplier get,
			IntConsumer set, String tip) {
		Dropdown d = new Dropdown(x, y, w, label, options, colors, get, set, tip);
		dropdowns.add(d);
		addRenderableWidget(d.button);
		return d;
	}

	/** For tests: pop open the dropdown with this label (or close any, if none matches). */
	public void openDropdown(String label) {
		open = null;
		for (Dropdown d : dropdowns) if (d.label.equals(label)) open = d;
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent e, boolean doubleClick) {
		if (open != null) {
			Dropdown d = open;
			int i = d.optionAt(e.x(), e.y());
			open = null;
			if (i >= 0) d.select(i);
			// Clicking the dropdown's own button again just closes it; anything else is swallowed too.
			return true;
		}
		if (e.button() == 0 && inTip(e.x(), e.y())) {
			showPage(PACKS); // sound packs, pictures and rank icons
			return true;
		}
		return super.mouseClicked(e, doubleClick);
	}

	@Override
	public boolean mouseScrolled(double mx, double my, double sx, double sy) {
		if (open != null) return true;
		if (page == HELP) {
			helpScroll = Math.clamp(helpScroll - (int) Math.round(sy * 20), 0, helpMax());
			return true;
		}
		if (maxScroll > 0 && page != BLOCKS) {
			int next = Math.clamp(pageScroll - (int) Math.round(sy * 16), 0, maxScroll);
			if (next != pageScroll) {
				pageScroll = next;
				rebuildWidgets();
			}
			return true;
		}
		return super.mouseScrolled(mx, my, sx, sy);
	}

	// ---------------------------------------------------------------- actions

	private void blockListChanged() {
		blocksChanged = true;
		GlassAddonsClient.onBlockListChanged();
	}

	private void addBlock(String raw) {
		String text = raw == null ? "" : raw.trim().toLowerCase();
		if (text.isEmpty()) {
			setStatus("Type a block id first", RED);
			return;
		}
		Block block = GlassConfig.resolveBlock(text);
		if (block == null) {
			setStatus("Unknown block: " + text, RED);
			return;
		}
		addBlock(block);
		addBox.setValue("");
	}

	private void addBlock(Block block) {
		String id = BuiltInRegistries.BLOCK.getKey(block).toString();
		for (GlassConfig.BlockEntry e : cfg.blocks) {
			if (id.equals(e.id)) {
				if (!e.enabled) {
					e.enabled = true;
					rebuildRows();
					blockListChanged();
					setStatus("Re-enabled " + id, GREEN);
				} else {
					setStatus(id + " is already in the list", GRAY);
				}
				return;
			}
		}
		GlassConfig.BlockEntry entry = new GlassConfig.BlockEntry(id, GlassConfig.defaultColorFor(block));
		cfg.blocks.add(entry);
		FOLDED.remove(GlassConfig.groupOf(id));
		rebuildRows();
		list.scrollToBlock(id);
		blockListChanged();
		setStatus("Added " + id, GREEN);
	}

	private void addLookedAt() {
		HitResult hit = minecraft.hitResult;
		if (minecraft.level == null || !(hit instanceof BlockHitResult bhr) || hit.getType() != HitResult.Type.BLOCK) {
			setStatus("You're not looking at a block", RED);
			return;
		}
		addBlock(minecraft.level.getBlockState(bhr.getBlockPos()).getBlock());
	}

	private void removeEntry(Row row) {
		cfg.blocks.remove(row.entry);
		rebuildRows();
		blockListChanged();
		setStatus("Removed " + row.entry.id, GRAY);
	}

	/** Folded block groups (stay folded while the game runs). */
	private static final java.util.Set<String> FOLDED = new java.util.HashSet<>();

	/** The block list: a header per group (with its blocks under it unless folded). */
	private void fillRows() {
		java.util.Map<String, List<GlassConfig.BlockEntry>> byGroup = new java.util.LinkedHashMap<>();
		for (String g : GlassConfig.BLOCK_GROUPS) byGroup.put(g, new java.util.ArrayList<>());
		for (GlassConfig.BlockEntry e : cfg.blocks) byGroup.get(GlassConfig.groupOf(e.id)).add(e);
		for (var en : byGroup.entrySet()) {
			if (en.getValue().isEmpty()) continue;
			list.add(new GroupRow(en.getKey(), en.getValue()));
			if (!FOLDED.contains(en.getKey())) for (GlassConfig.BlockEntry e : en.getValue()) list.add(new Row(e));
		}
	}

	/** Turns a whole group on (if any of it is off) or off (if all of it is on). */
	public void toggleGroup(String group) {
		List<GlassConfig.BlockEntry> in = cfg.blocks.stream().filter(e -> GlassConfig.groupOf(e.id).equals(group)).toList();
		if (in.isEmpty()) return;
		boolean on = in.stream().anyMatch(e -> !e.enabled);
		for (GlassConfig.BlockEntry e : in) e.enabled = on;
		rebuildRows();
		blockListChanged();
		setStatus(group + (on ? " on" : " off"), on ? GREEN : GRAY);
	}

	/** Folds / unfolds a group's rows. */
	public void foldGroup(String group) {
		if (!FOLDED.remove(group)) FOLDED.add(group);
		rebuildRows();
	}

	/** Test hook: the group headers shown, in order. */
	public List<String> groupHeaders() {
		List<String> out = new java.util.ArrayList<>();
		if (list != null) for (Item i : list.children()) if (i instanceof GroupRow g) out.add(g.group);
		return out;
	}

	/** Test hook: how many block rows are shown. */
	public int blockRowCount() {
		return list == null ? 0 : (int) list.children().stream().filter(i -> i instanceof Row).count();
	}

	private void setAll(boolean on) {
		for (GlassConfig.BlockEntry e : cfg.blocks) e.enabled = on;
		rebuildRows();
		blockListChanged();
	}

	private void resetDefaults() {
		cfg.resetToDefaults();
		blockListChanged();
		rebuildWidgets();
		setStatus("Reset to defaults", GRAY);
	}

	private void rebuildRows() {
		double scroll = list.scrollAmount();
		list.clear();
		fillRows();
		list.setScrollAmount(scroll);
	}

	private void setStatus(String text, int color) {
		status = text;
		statusColor = color;
	}


	// ---------------------------------------------------------------- screen

	@Override
	public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
		boolean popup = open != null;
		// While a dropdown is open, nothing underneath reacts to the mouse (no hover, no tooltips).
		super.extractRenderState(g, popup ? -1 : mouseX, popup ? -1 : mouseY, partialTick);
		Button tab = tabButtons[page];
		if (tab != null) g.fill(tab.getX() + 3, tab.getY() + 20, tab.getX() + tab.getWidth() - 3, tab.getY() + 22, GOLD);
		for (Object[] s : sections) {
			String label = (String) s[0];
			int y = (int) s[1];
			if (y < 28 || y > height - 32) continue;
			g.text(font, label, left, y, ACCENT, true);
			int lx = left + font.width(label) + 5;
			g.fill(lx, y + 4, left + FULL, y + 5, 0x50FFFFFF);
		}
		for (Object[] n : notes) {
			int ny = (int) n[3];
			if (ny < 28 || ny > height - 38) continue;
			if (n[0] instanceof Component c) g.text(font, c, (int) n[2], ny, (int) n[1], true);
			else g.text(font, (String) n[0], (int) n[2], ny, (int) n[1], true);
		}
		if (page == HELP) drawHelp(g);
		drawTip(g, popup ? -1 : mouseX, popup ? -1 : mouseY);
		if (maxScroll > 0) {
			// Scrollbar for pages taller than the window.
			int top = 30, bottom = height - 30, track = bottom - top;
			int barH = Math.max(12, track * track / (track + maxScroll));
			int barY = top + (track - barH) * pageScroll / maxScroll;
			g.fill(left + FULL + 4, top, left + FULL + 6, bottom, 0x30FFFFFF);
			g.fill(left + FULL + 4, barY, left + FULL + 6, barY + barH, 0xA0FFFFFF);
		}
		if (!status.isEmpty()) {
			if (page == BLOCKS) g.text(font, status, left + 152, height - 20, statusColor);
			else g.centeredText(font, status, width / 2, height - 20, statusColor);
		}
		if (popup) {
			g.nextStratum();
			open.draw(g, mouseX, mouseY);
		}
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}

	@Override
	public void onClose() {
		minecraft.gui.setScreen(parent);
	}

	@Override
	public void removed() {
		cfg.save();
	}

	// ---------------------------------------------------------------- widgets

	private Button toggle(int x, int y, int w, String label, java.util.function.BooleanSupplier get,
			java.util.function.Consumer<Boolean> set, String tip) {
		Button b = Button.builder(toggleLabel(label, get.getAsBoolean()), btn -> {
			boolean v = !get.getAsBoolean();
			set.accept(v);
			btn.setMessage(toggleLabel(label, v));
		}).bounds(x, y, w, 20).tooltip(Tooltip.create(Component.literal(tip))).build();
		return b;
	}

	private void tipped(IntSlider s, String tip) {
		s.setTooltip(Tooltip.create(Component.literal(tip)));
		addRenderableWidget(s);
	}

	/** For tests: labels too long for their button (they'd scroll). */
	public String longLabels() {
		StringBuilder sb = new StringBuilder();
		for (var c : children()) {
			if (c instanceof net.minecraft.client.gui.components.AbstractWidget w && !(c instanceof EditBox)
					&& !(c instanceof BlockList) && font.width(w.getMessage()) > w.getWidth() - 4) {
				sb.append(w.getMessage().getString()).append(" (").append(font.width(w.getMessage())).append("), ");
			}
		}
		return sb.toString();
	}

	private static Component toggleLabel(String label, boolean on) {
		return Component.literal(label + ": ").append(on
				? Component.literal("ON").withColor(GREEN)
				: Component.literal("OFF").withColor(RED));
	}

	private static final class IntSlider extends AbstractSliderButton {
		private final String label;
		private final int min, max, step;
		private final IntFunction<String> format;
		private final IntConsumer onChange;
		/** Optional color of the value text (e.g. the coin hue preview). */
		private final IntUnaryOperator valueColor;

		IntSlider(int x, int y, int w, String label, int min, int max, int step, int current,
				IntFunction<String> format, IntConsumer onChange) {
			this(x, y, w, label, min, max, step, current, format, onChange, null);
		}

		IntSlider(int x, int y, int w, String label, int min, int max, int step, int current,
				IntFunction<String> format, IntConsumer onChange, IntUnaryOperator valueColor) {
			super(x, y, w, 20, Component.empty(), (Math.clamp(current, min, max) - min) / (double) (max - min));
			this.label = label;
			this.min = min;
			this.max = max;
			this.step = step;
			this.format = format;
			this.onChange = onChange;
			this.valueColor = valueColor;
			updateMessage();
		}

		private int current() {
			int raw = min + (int) Math.round(value * (max - min));
			return Math.clamp(Math.round(raw / (float) step) * step, min, max);
		}

		@Override
		protected void updateMessage() {
			if (valueColor == null) {
				setMessage(Component.literal(label + ": " + format.apply(current())));
			} else {
				setMessage(Component.literal(label + ": ")
						.append(Component.literal(format.apply(current())).withColor(valueColor.applyAsInt(current()))));
			}
		}

		@Override
		protected void applyValue() {
			onChange.accept(current());
		}
	}

	private abstract static class Item extends ContainerObjectSelectionList.Entry<Item> {}

	private final class BlockList extends ContainerObjectSelectionList<Item> {
		BlockList(Minecraft mc, int width, int height, int y, int itemHeight) {
			super(mc, width, height, y, itemHeight);
		}

		void add(Item row) {
			addEntry(row);
		}

		void clear() {
			clearEntries();
		}

		/** Scrolls to the row of this block id, if it's shown. */
		void scrollToBlock(String id) {
			for (Item i : children()) if (i instanceof Row r && r.entry.id.equals(id)) scrollToEntry(r);
		}

		@Override
		public int getRowWidth() {
			return 308;
		}
	}

	/** A group header: on/off for the whole group, fold arrow, name and how many are on. */
	private final class GroupRow extends Item {
		final String group;
		private final List<GlassConfig.BlockEntry> entries;
		private final Button onOff;
		private final Button fold;

		GroupRow(String group, List<GlassConfig.BlockEntry> entries) {
			this.group = group;
			this.entries = entries;
			long on = entries.stream().filter(e -> e.enabled).count();
			Component label = on == entries.size() ? Component.literal("ON").withColor(GREEN)
					: on == 0 ? Component.literal("OFF").withColor(RED)
					: Component.literal(on + "/" + entries.size()).withColor(YELLOW);
			onOff = Button.builder(label, b -> toggleGroup(group)).bounds(0, 0, 32, 20)
					.tooltip(Tooltip.create(Component.literal("Turn every block in " + group + " on or off.")))
					.build();
			fold = Button.builder(Component.literal(FOLDED.contains(group) ? "+" : "-"), b -> foldGroup(group))
					.bounds(0, 0, 20, 20)
					.tooltip(Tooltip.create(Component.literal(FOLDED.contains(group) ? "Show these blocks" : "Hide these blocks")))
					.build();
		}

		@Override
		public void extractContent(GuiGraphicsExtractor g, int mouseX, int mouseY, boolean hovered, float partialTick) {
			int x = getContentX();
			int w = getContentWidth();
			int mid = getContentY() + (getContentHeight() - 20) / 2;
			onOff.setX(x);
			onOff.setY(mid);
			onOff.extractRenderState(g, mouseX, mouseY, partialTick);
			fold.setX(x + 36);
			fold.setY(mid);
			fold.extractRenderState(g, mouseX, mouseY, partialTick);
			long on = entries.stream().filter(e -> e.enabled).count();
			String text = group;
			String count = on + " of " + entries.size() + " on";
			int tx = x + 62;
			g.text(font, text, tx, mid + 6, ACCENT);
			int cx = tx + font.width(text) + 6;
			g.text(font, count, cx, mid + 6, GRAY);
			int lx = cx + font.width(count) + 6;
			if (lx < x + w) g.fill(lx, mid + 10, x + w, mid + 11, 0x50FFFFFF);
		}

		@Override
		public List<? extends GuiEventListener> children() {
			return List.of(onOff, fold);
		}

		@Override
		public List<? extends NarratableEntry> narratables() {
			return List.of(onOff, fold);
		}
	}

	private final class Row extends Item {
		final GlassConfig.BlockEntry entry;
		private final Block block;
		private final ItemStack icon;
		private final Button onOff;
		private final Button path;
		private final EditBox hex;
		private final Button remove;

		Row(GlassConfig.BlockEntry entry) {
			this.entry = entry;
			this.block = GlassConfig.resolveBlock(entry.id);
			ItemStack stack = block == null ? ItemStack.EMPTY : new ItemStack(block.asItem());
			this.icon = stack.is(Items.AIR) ? ItemStack.EMPTY : stack;

			onOff = Button.builder(onOffLabel(), b -> {
				entry.enabled = !entry.enabled;
				b.setMessage(onOffLabel());
				blockListChanged();
			}).bounds(0, 0, 32, 20).build();

			path = Button.builder(pathLabel(), b -> {
				entry.path = !entry.path;
				b.setMessage(pathLabel());
				GlassColors.rebuild();
				GlassAddonsClient.onStyleChanged();
			}).bounds(0, 0, 20, 20)
					.tooltip(Tooltip.create(Component.literal(
							"P: pathfinding may lead you to veins of this block (when \"Path to\" includes veins).")))
					.build();

			hex =new EditBox(font, 0, 0, 54, 18, Component.literal("Color"));
			hex.setMaxLength(7);
			hex.setValue(entry.color == null ? "" : entry.color);
			hex.setResponder(v -> {
				int rgb = GlassConfig.parseColor(v);
				hex.setTextColor(rgb == -1 ? RED : 0xFFE0E0E0);
				if (rgb != -1) {
					String norm = String.format("%06X", rgb);
					if (!norm.equals(entry.color)) {
						entry.color = norm;
						GlassColors.rebuild();
						GlassAddonsClient.onStyleChanged();
					}
				}
			});

			remove = Button.builder(Component.literal("X").withColor(RED), b -> removeEntry(this))
					.bounds(0, 0, 20, 20)
					.tooltip(Tooltip.create(Component.literal("Remove from list")))
					.build();
			remove.visible = false; // The block list is fixed
			remove.active = false;
		}

		private Component pathLabel() {
			return Component.literal("P").withColor(entry.path ? GREEN : 0xFF606060);
		}

		private Component onOffLabel() {
			return entry.enabled ? Component.literal("ON").withColor(GREEN) : Component.literal("OFF").withColor(RED);
		}

		@Override
		public void extractContent(GuiGraphicsExtractor g, int mouseX, int mouseY, boolean hovered, float partialTick) {
			int x = getContentX();
			int y = getContentY();
			int w = getContentWidth();
			int mid = y + (getContentHeight() - 20) / 2;

			onOff.setX(x);
			onOff.setY(mid);
			onOff.extractRenderState(g, mouseX, mouseY, partialTick);

			int ix = x + 36;
			if (!icon.isEmpty()) g.item(icon, ix, mid + 2);

			remove.setX(x + w - 20);
			remove.setY(mid);
			remove.extractRenderState(g, mouseX, mouseY, partialTick);

			int swatchX = x + w - 20 - 4 - 14;
			int rgb = GlassConfig.parseColor(entry.color);
			if (rgb == -1 && block != null) rgb = GlassConfig.defaultColorFor(block);
			g.fill(swatchX, mid + 3, swatchX + 14, mid + 17, 0xFF000000 | Math.max(rgb, 0));
			g.outline(swatchX, mid + 3, 14, 14, 0xFF000000);

			hex.setX(swatchX - 4 - 54);
			hex.setY(mid + 1);
			hex.extractRenderState(g, mouseX, mouseY, partialTick);

			path.setX(hex.getX() - 4 - 20);
			path.setY(mid);
			path.extractRenderState(g, mouseX, mouseY, partialTick);

			int textX = ix + 20;
			int textMax = path.getX() - 4 - textX;
			String name = block == null ? entry.id + " (missing)" : block.getName().getString();
			if (font.width(name) > textMax) name = font.plainSubstrByWidth(name, textMax - font.width("...")) + "...";
			int color = block == null ? RED : (entry.enabled ? WHITE : GRAY);
			g.text(font, name, textX, mid + 6, color);
		}

		@Override
		public List<? extends GuiEventListener> children() {
			return List.of(onOff, path, hex, remove);
		}

		@Override
		public List<? extends NarratableEntry> narratables() {
			return List.of(onOff, path, hex, remove);
		}
	}
}