package dev.glassaddons.client;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.block.BeaconBeamBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

/** Saved settings, stored in config/glassaddons.json. */
public final class GlassConfig {
	public static final class BlockEntry {
		public String id;
		/** RRGGBB hex */
		public String color;
		public boolean enabled = true;
		/** Pathfinding may lead to veins of this block. */
		public boolean path = true;

		public BlockEntry() {}

		public BlockEntry(String id, int rgb) {
			this.id = id;
			this.color = String.format("%06X", rgb & 0xFFFFFF);
		}
	}

	/** The whole mod (G). */
	public boolean enabled = true;
	/** Just the boxes and block counts; everything else has its own settings. */
	public boolean highlights = true;
	/** Percent, 0-100. */
	public int fillOpacity = 10;
	/** Percent, 0-100. */
	public int outlineOpacity = 40;
	/** Tenths of a pixel, 5-60. */
	public int lineWidth = 20;
	/** Hard cap on drawn boxes (closest first). */
	public int maxBoxes = 6000;
	/** Merge touching blocks of the same type into one box. */
	public boolean cluster = true;
	/** Skip boxes outside the camera's view. */
	public boolean onlyInView = true;
	/** Draw each cluster's block count on it. */
	public boolean showCounts = true;
	/** Bigger clusters get a deeper shade of their color. */
	public boolean shadeBySize = true;
	/** Fade highlights out with distance. */
	public boolean fade = false;
	/** Blocks: full strength closer than this. */
	public int fadeStart = 0;
	/** Blocks: fully faded (and not drawn) beyond this. */
	public int fadeEnd = 48;
	/** Blocks: don't highlight anything this close to you (0 = off), so blocks you're mining look normal. */
	public int hideNear = 2;
	/** Only highlight this many nearest veins (same-color groups); 0 = all. */
	public int nearestVeins = 10;
	/** Veins with fewer blocks than this aren't highlighted (or counted toward nearestVeins, or pathed to). */
	public int minVeinSize = 8;
	/** Stop highlighting a vein once you mine a block from it. */
	public boolean hideReached = true;
	/** Blocks: don't draw particles this close to your eyes (0 = off). */
	public int particleRadius = 3;
	/** Don't draw the frosty powder snow overlay. */
	public boolean noColdOverlay = true;
	/** Don't draw the flames over your screen while burning. */
	public boolean noFireOverlay = true;
	/** Send a chat message (or command, starting with /) each time you enter a Glacite Mineshaft. Off by default. */
	public boolean mineshaftMessage = false;
	public String mineshaftText = "/pc Entered a Mineshaft!";
	/** Glass names for Glass Addons contributors. */
	public boolean contributorCosmetics = true;
	/** Last known name of the contributor (names can change; learned in game). */
	public String contributorName = "";
	/** Last known contributor names by UUID (names can change; learned in game). */
	public java.util.Map<String, String> contributorNames = new java.util.HashMap<>();
	/** Last seen Hypixel rank "+" color code per contributor UUID (picks their name's look). */
	public java.util.Map<String, String> contributorPlus = new java.util.HashMap<>();
	/** What pathfinding leads to: 0 off, 2 veins (see {@link PathFinder}). */
	public int pathTarget = 0;
	/** Path digging: 0 = never dig, 1 = avoid digging (prefer open routes), 2 = allowed. */
	public int pathDigging = 0;
	/** Fun: coin burst + sounds on PRISTINE! procs. */
	public boolean funPristine = true;
	public boolean funSounds = true;
	public boolean funText = true;
	/** Percent, 0-100. */
	public int funVolume = 100;
	/** Each proc soon after the last plays its sounds higher. */
	public boolean procPitch = true;
	/** Pitch added per consecutive proc, in percent. */
	public int procPitchStep = 8;
	/** Highest pitch boost, in percent (100 = an octave up). */
	public int procPitchMax = 70;
	/** A proc more than this many seconds after the last one starts again at normal pitch. */
	public int procPitchWindow = 20;
	/** What counts as "in a row": 0 = within the reset time, 1 = back-to-back gemstones (no proc-less gem between). */
	public int procPitchMode = 1;
	/** Back-to-back: gemstones without a proc allowed between two procs before it resets (0 = strict). */
	public int procPitchMisses = 0;
	/** 0 Classic, 1 Arcade, 2 Chimes, 3 Casino, 4 Bricks, 5 Winter. */
	public int funSoundProfile = 4;
	/** Look preset: 0 Gems &amp; Coins, 1 Coin Rain, 2 Crystals, 3 Blocky (see PristineFx.LOOKS). */
	public int funLook = 3;
	/** Coins: 0 Classic (crossed boxes), 1 Round 3D. */
	public int funCoinStyle = 1;
	/** Coin hue shift in degrees (0 = gold). */
	public int funCoinHue = 0;
	/** Percent. */
	public int funCoinOpacity = 100;
	public int funCoinSize = 100;
	public int funGemOpacity = 90;
	/** Replace the glass break sound near you with the sound profile's break sound. */
	public boolean funBreakSound = true;
	/** Never play Minecraft's own glass break sound. */
	public boolean muteGlassBreak = false;
	/** Custom sound pack (folder name in config/glassaddons/soundpacks), empty = built-in sounds. */
	public String funSoundPack = "";
	/** Combo sound pack; empty = the combo sound profile (or, on Match Fun, the Fun pack). */
	public String comboSoundPack = "";
	/** Custom coin / gem pictures (folder in config/glassaddons/texturepacks), empty = off. */
	public String texturePack = "";
	/** Custom pictures are shrunk to this many pixels (longest side). */
	public int textureDetail = 16;
	/** Your own rank pictures (folder in config/glassaddons/iconpacks), empty = letters. */
	public String iconPack = "";
	/** Smallest pristine proc seen (learned), 0 = unknown. */
	public int pristineBase = 0;
	/** Pristine tracker HUD. */
	public boolean trackerHud = true;
	/** Show the tracker even before anything was counted. */
	public boolean trackerAlways = false;
	/** Tracker position, top-left corner as a fraction of the screen. */
	public float trackerX = 0f;
	public float trackerY = 0.584f;
	public float trackerScale = 1f;
	/** Tracker counts: procCounts[1..5] = 1x..5x+ procs. */
	public int[] procCounts = new int[6];
	public int gemBreaks = 0;
	public long procCoins = 0;
	/** Gemstones broken by Gemstone Spread, how many of your breaks spread, and your breaks since that's counted. */
	public int spreadGems = 0;
	public int spreadProcs = 0;
	public int spreadBreaks = 0;
	/** Gemstone combo (Fun). */
	public boolean comboEnabled = true;
	/** Milestone every 25/50/75/100: index into ComboFx.STEPS. */
	public int comboStep = 1;
	/** Seconds without breaking a gemstone before the combo drops. */
	public int comboTimeout = 6;
	public boolean comboHud = true;
	/** Combo meter look: 0 Classic (style meter), 1 Counter (big bouncing number). */
	public int comboMeterStyle = 1;
	/** Milestone popups float in the world above the block (else on screen). */
	public boolean comboWorld = true;
	/** Only blocks count toward the combo; procs just fill the style meter. */
	public boolean comboBlocksOnly = true;
	/** 0 = match the Fun sound profile, 1..4 = Classic, Arcade, Chimes, Casino. */
	public int comboSoundProfile = 0;
	/** Popup text hue in degrees, 0 = automatic colors. */
	public int comboTextHue = 0;
	/** Popup text size, percent. */
	public int comboTextSize = 180;
	/** Popups get bigger the higher the combo. */
	public boolean comboTextGrow = true;
	/** Rainbow popup text: 0 off, 1 flowing, 2 cycling, 3 sparkle (see ComboFx.RAINBOW_MODES). */
	public int comboRainbow = 0;
	/** Percent. */
	public int comboRainbowSpeed = 100;
	/** How far apart in color neighboring letters are, percent. */
	public int comboRainbowSpread = 100;
	/** Combo popup duration, percent. */
	public int comboDuration = 200;
	/** Pristine coin text: hue (0 = automatic), size %, duration %, rainbow mode/speed/spread. */
	public int funTextHue = 0;
	public int funTextSize = 130;
	public int funTextDuration = 130;
	public int funRainbow = 0;
	public int funRainbowSpeed = 100;
	public int funRainbowSpread = 100;
	/** Rainbow border around the combo meter while a mining ability (Mining Speed Boost, ...) is active. */
	public boolean comboAbilityBorder = true;
	public float comboX = 0.432f;
	public float comboY = 0.068f;
	public float comboScale = 1f;
	/** Highest combo ever (kept until reset). */
	public int comboBest = 0;
	/** Style meter: rates how cleanly you mine (see StyleFx). */
	public boolean styleEnabled = true;
	public boolean styleSounds = true;
	/** Which block categories it times: StyleFx.CATEGORIES (Gemstones, Umber, Tungsten, ...). */
	public boolean[] styleBlocks = {true, false, false, false, false, false, false};
	/** Mining speed set by hand; 0 = read it from the tab list. */
	public int styleSpeed = 0;
	/** Efficiency is measured over this many seconds; 0 = the whole session. */
	public int styleWindow = 0;
	/** A session ends after this many seconds without mining. */
	public int styleSessionEnd = 90;
	/** Your own rank words, comma separated (empty = default). */
	public String styleRankNames = "";
	public float styleX = 0.587f;
	public float styleY = 0.164f;
	public float styleScale = 0.9f;
	/** Best session's points. */
	public long styleBest = 0;
	/** One finished style session (for the history screen). */
	public static final class StyleSession {
		/** When it ended (epoch ms). */
		public long at;
		public int minutes;
		public long blocks, points, perfects;
		public int topRank, bestChain;
		/** Efficiency = ideal / spent (ms totals). */
		public double ideal, spent;
	}

	/** Past sessions, oldest first (at most 300). */
	public List<StyleSession> styleHistory = new ArrayList<>();
	/** Learned real break time per block, as a ratio to the formula time (lag included). */
	public java.util.Map<String, Double> styleLearned = new java.util.HashMap<>();
	/** Treasure chests you dig up in the Crystal Hollows burst into coins and crystals when opened. */
	public boolean chestBurst = true;
	/** How a burst looks and sounds. Treasure chests have their own; procs use the fun* settings. */
	public static final class BurstStyle {
		public int look, coinStyle, coinHue, coinOpacity, coinSize, gemOpacity;
		public boolean text, sounds;
		public int textHue, textSize, textDuration, rainbow, rainbowSpeed, rainbowSpread;
		public int volume, soundProfile;
		public String soundPack;
	}

	/** Chest burst settings; missing (older config) = start as a copy of your pristine ones. */
	public BurstStyle chestStyle;
	private transient BurstStyle procStyle;

	private void copyProcStyle(BurstStyle s) {
		s.look = funLook;
		s.coinStyle = funCoinStyle;
		s.coinHue = funCoinHue;
		s.coinOpacity = funCoinOpacity;
		s.coinSize = funCoinSize;
		s.gemOpacity = funGemOpacity;
		s.text = funText;
		s.textHue = funTextHue;
		s.textSize = funTextSize;
		s.textDuration = funTextDuration;
		s.rainbow = funRainbow;
		s.rainbowSpeed = funRainbowSpeed;
		s.rainbowSpread = funRainbowSpread;
		s.sounds = funSounds;
		s.volume = funVolume;
		s.soundProfile = funSoundProfile;
		s.soundPack = funSoundPack;
	}

	/** Make chests look and sound like pristine procs again. */
	public void copyProcsToChests() {
		chestStyle = new BurstStyle();
		copyProcStyle(chestStyle);
	}

	/** The settings a chest burst / a proc burst uses right now. */
	public BurstStyle burstStyle(boolean chest) {
		if (chest) {
			if (chestStyle == null) copyProcsToChests();
			return chestStyle;
		}
		if (procStyle == null) procStyle = new BurstStyle();
		copyProcStyle(procStyle);
		return procStyle;
	}

	/** Sound when a treasure chest spawns: 0 ours in the chests' sound style, 1 Hypixel's own, 2 none. */
	public int chestSpawnSound = 0;
	/** Hide highlights, block counts and the path while you're powder mining. */
	public boolean powderNoHighlights = false;
	/** Turn the gemstone combo and style meters off while powder mining. */
	public boolean powderNoGemMeters = true;
	/** Rough Mithril Powder popups above the mithril you break. */
	public boolean mithrilPopups = true;
	/** Percent. */
	public int mithrilPopupSize = 100;
	/** Our own sound when mithril breaks, instead of the normal one. */
	public boolean mithrilSound = false;
	/** Like funSoundProfile / funSoundPack, but for mithril. */
	public int mithrilSoundProfile = 2;
	public String mithrilSoundPack = "";
	/** Percent. */
	public int mithrilSoundVolume = 70;
	public int mithrilSoundPitch = 100;
	/** Blocks broken by Mining Spread make a sound too. */
	public boolean mithrilSoundSpread = true;
	/** Learned Mithril Powder: per point of block worth, plus a flat part per block (see Mithril), without 2x Powder. */
	public float mithrilPerBase = 0;
	public float mithrilPerBlock = 0;
	/** Blocks that was learned from. */
	public int mithrilLearned = 0;
	/** The big TIP beside the settings. */
	public boolean showHint = true;
	/** Gemstone Powder buff in percent, typed in; -1 = detect it. */
	public int powderBuff = -1;
	/** 2x Powder event: 0 detect, 1 always on, 2 always off. */
	public int powderEvent = 0;
	/** During 2x Powder, the amount in chat is already doubled. */
	public boolean powderChatDoubled = true;
	/** Detected: Powder Buff perk percent (-1 = not seen yet), powder accessory percent, legendary Scatha level. */
	public int powderPerk = -1;
	public float powderAccessory = 0;
	public int powderScatha = 0;
	/** Hardstone combo (Crystal Hollows). */
	public boolean powderCombo = true;
	/** Seconds without breaking hard stone before it drops. */
	public int powderComboTimeout = 8;
	public int powderComboBest = 0;
	public float powderX = 0.012f;
	public float powderY = 0.24f;
	public float powderScale = 1f;
	public List<BlockEntry> blocks = new ArrayList<>();

	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("glassaddons.json");
	private static final int PLAIN_GLASS = 0xCFF3FF;
	private static final int TINTED_GLASS = 0x6B4F8C;

	private static GlassConfig instance;

	public static GlassConfig get() {
		if (instance == null) instance = load();
		return instance;
	}

	/** Whether the world is searched for blocks: highlights and the path both need that. */
	public boolean searches() {
		return enabled && (highlights || pathTarget != PathFinder.OFF);
	}

	private static GlassConfig load() {
		if (Files.exists(FILE)) {
			try (Reader r = Files.newBufferedReader(FILE)) {
				GlassConfig c = GSON.fromJson(r, GlassConfig.class);
				if (c != null) {
					c.blocks = allowedBlocksOnly(c.blocks);
					c.clamp();
					return c;
				}
			} catch (Exception e) {
				GlassAddonsClient.LOGGER.warn("Could not read {}, using defaults", FILE, e);
			}
		}
		GlassConfig c = new GlassConfig();
		c.blocks = defaultBlocks();
		c.save();
		return c;
	}

	public void save() {
		clamp();
		try {
			Files.createDirectories(FILE.getParent());
			try (Writer w = Files.newBufferedWriter(FILE)) {
				GSON.toJson(this, w);
			}
		} catch (IOException e) {
			GlassAddonsClient.LOGGER.warn("Could not save {}", FILE, e);
		}
	}

	private void clamp() {
		fillOpacity = Math.clamp(fillOpacity, 0, 100);
		outlineOpacity = Math.clamp(outlineOpacity, 0, 100);
		lineWidth = Math.clamp(lineWidth, 5, 60);
		maxBoxes = Math.clamp(maxBoxes, 500, 50_000);
		fadeStart = Math.clamp(fadeStart, 0, 256);
		hideNear = Math.clamp(hideNear, 0, 16);
		nearestVeins = Math.clamp(nearestVeins, 0, 100);
		minVeinSize = Math.clamp(minVeinSize, 1, 64);
		particleRadius = Math.clamp(particleRadius, 0, 8);
		fadeEnd = Math.clamp(fadeEnd, 8, 512);
		if (fadeEnd < fadeStart + 8) fadeEnd = fadeStart + 8;
		pathTarget = Math.clamp(pathTarget, 0, 3);
		pathDigging = Math.clamp(pathDigging, 0, 2);
		funVolume = Math.clamp(funVolume, 0, 100);
		procPitchStep = Math.clamp(procPitchStep, 1, 25);
		procPitchMax = Math.clamp(procPitchMax, 5, 100);
		procPitchWindow = Math.clamp(procPitchWindow, 2, 120);
		procPitchMode = Math.clamp(procPitchMode, 0, 1);
		procPitchMisses = Math.clamp(procPitchMisses, 0, 10);
		funLook = Math.clamp(funLook, 0, PristineFx.LOOKS.length - 1);
		funCoinStyle = Math.clamp(funCoinStyle, 0, PristineFx.COIN_STYLES.length - 1);
		funCoinHue = Math.floorMod(funCoinHue, 360);
		funCoinOpacity = Math.clamp(funCoinOpacity, 10, 100);
		funCoinSize = Math.clamp(funCoinSize, 50, 200);
		funGemOpacity = Math.clamp(funGemOpacity, 20, 100);
		funSoundProfile = Math.clamp(funSoundProfile, 0, PristineFx.SOUND_PROFILES.length - 1);
		pristineBase = Math.max(0, pristineBase);
		if (funSoundPack == null) funSoundPack = "";
		if (comboSoundPack == null) comboSoundPack = "";
		if (texturePack == null) texturePack = "";
		textureDetail = Math.clamp(textureDetail, 8, 32);
		if (iconPack == null) iconPack = "";
		powderBuff = Math.clamp(powderBuff, -1, 1000);
		powderEvent = Math.clamp(powderEvent, 0, 2);
		powderPerk = Math.clamp(powderPerk, -1, 200);
		powderAccessory = Math.clamp(powderAccessory, 0f, 50f);
		powderScatha = Math.clamp(powderScatha, 0, 100);
		chestSpawnSound = Math.clamp(chestSpawnSound, 0, 2);
		powderComboTimeout = Math.clamp(powderComboTimeout, 2, 30);
		powderComboBest = Math.max(0, powderComboBest);
		powderX = Math.clamp(powderX, 0f, 1f);
		powderY = Math.clamp(powderY, 0f, 1f);
		powderScale = Math.clamp(powderScale, 0.5f, 3f);
		if (procCounts == null || procCounts.length != 6) procCounts = new int[6];
		mithrilSoundProfile = Math.clamp(mithrilSoundProfile, 0, PristineFx.SOUND_PROFILES.length - 1);
		if (mithrilSoundPack == null) mithrilSoundPack = "";
		mithrilSoundVolume = Math.clamp(mithrilSoundVolume, 0, 100);
		mithrilSoundPitch = Math.clamp(mithrilSoundPitch, 50, 200);
		mithrilPopupSize = Math.clamp(mithrilPopupSize, 50, 250);
		mithrilPerBase = Math.clamp(mithrilPerBase, 0f, 100f);
		mithrilPerBlock = Math.clamp(mithrilPerBlock, 0f, 100f);
		if (mithrilPerBase + mithrilPerBlock <= 0) mithrilLearned = 0;
		trackerX = Math.clamp(trackerX, 0f, 1f);
		trackerY = Math.clamp(trackerY, 0f, 1f);
		trackerScale = Math.clamp(trackerScale, 0.5f, 3f);
		comboStep = Math.clamp(comboStep, 0, ComboFx.STEPS.length - 1);
		comboMeterStyle = Math.clamp(comboMeterStyle, 0, 1);
		comboTimeout = Math.clamp(comboTimeout, 2, 30);
		comboX = Math.clamp(comboX, 0f, 1f);
		comboY = Math.clamp(comboY, 0f, 1f);
		comboScale = Math.clamp(comboScale, 0.5f, 3f);
		comboBest = Math.max(0, comboBest);
		comboSoundProfile = Math.clamp(comboSoundProfile, 0, PristineFx.COMBO_SOUND_PROFILES.length - 1);
		comboTextHue = Math.clamp(comboTextHue, 0, 360);
		comboTextSize = Math.clamp(comboTextSize, 50, 250);
		comboRainbow = Math.clamp(comboRainbow, 0, ComboFx.RAINBOW_MODES.length - 1);
		comboRainbowSpeed = Math.clamp(comboRainbowSpeed, 10, 400);
		comboRainbowSpread = Math.clamp(comboRainbowSpread, 0, 300);
		comboDuration = Math.clamp(comboDuration, 50, 300);
		funTextHue = Math.clamp(funTextHue, 0, 360);
		funTextSize = Math.clamp(funTextSize, 50, 250);
		funTextDuration = Math.clamp(funTextDuration, 50, 300);
		funRainbow = Math.clamp(funRainbow, 0, ComboFx.RAINBOW_MODES.length - 1);
		funRainbowSpeed = Math.clamp(funRainbowSpeed, 10, 400);
		funRainbowSpread = Math.clamp(funRainbowSpread, 0, 300);
		if (chestStyle == null) copyProcsToChests();
		BurstStyle cs = chestStyle;
		cs.look = Math.clamp(cs.look, 0, PristineFx.LOOKS.length - 1);
		cs.coinStyle = Math.clamp(cs.coinStyle, 0, PristineFx.COIN_STYLES.length - 1);
		cs.coinHue = Math.floorMod(cs.coinHue, 360);
		cs.coinOpacity = Math.clamp(cs.coinOpacity, 10, 100);
		cs.coinSize = Math.clamp(cs.coinSize, 50, 200);
		cs.gemOpacity = Math.clamp(cs.gemOpacity, 20, 100);
		cs.textHue = Math.clamp(cs.textHue, 0, 360);
		cs.textSize = Math.clamp(cs.textSize, 50, 250);
		cs.textDuration = Math.clamp(cs.textDuration, 50, 300);
		cs.rainbow = Math.clamp(cs.rainbow, 0, ComboFx.RAINBOW_MODES.length - 1);
		cs.rainbowSpeed = Math.clamp(cs.rainbowSpeed, 10, 400);
		cs.rainbowSpread = Math.clamp(cs.rainbowSpread, 0, 300);
		cs.volume = Math.clamp(cs.volume, 0, 100);
		cs.soundProfile = Math.clamp(cs.soundProfile, 0, PristineFx.SOUND_PROFILES.length - 1);
		if (cs.soundPack == null) cs.soundPack = "";
		// The path only leads to veins.
		pathTarget = pathTarget >= PathFinder.VEINS ? PathFinder.VEINS : PathFinder.OFF;
		boolean[] sb = new boolean[StyleFx.CATEGORIES.length];
		sb[0] = true;
		if (styleBlocks != null) System.arraycopy(styleBlocks, 0, sb, 0, Math.min(sb.length, styleBlocks.length));
		styleBlocks = sb;
		styleSpeed = Math.clamp(styleSpeed, 0, 100_000);
		styleWindow = styleWindow == 0 ? 0 : Math.clamp(styleWindow, 15, 3600);
		if (styleHistory == null) styleHistory = new ArrayList<>();
		styleHistory.removeIf(java.util.Objects::isNull);
		while (styleHistory.size() > 300) styleHistory.removeFirst();
		styleSessionEnd = Math.clamp(styleSessionEnd, 10, 300);
		if (styleRankNames == null) styleRankNames = "";
		if (mineshaftText == null) mineshaftText = "";
		if (contributorName == null || !contributorName.matches("[A-Za-z0-9_]{0,16}")) contributorName = "";
		if (contributorNames == null) contributorNames = new java.util.HashMap<>();
		if (contributorPlus == null) contributorPlus = new java.util.HashMap<>();
		contributorNames.entrySet().removeIf(e -> e.getKey() == null || e.getValue() == null
				|| !e.getValue().matches("[A-Za-z0-9_]{1,16}"));
		if (mineshaftText.length() > 256) mineshaftText = mineshaftText.substring(0, 256);
		styleX = Math.clamp(styleX, 0f, 1f);
		styleY = Math.clamp(styleY, 0f, 1f);
		styleScale = Math.clamp(styleScale, 0.5f, 3f);
		styleBest = Math.max(0, styleBest);
		if (styleLearned == null) styleLearned = new java.util.HashMap<>();
	}

	public void resetToDefaults() {
		GlassConfig d = new GlassConfig();
		enabled = d.enabled;
		highlights = d.highlights;
		d.copyProcsToChests();
		chestStyle = d.chestStyle;
		fillOpacity = d.fillOpacity;
		outlineOpacity = d.outlineOpacity;
		lineWidth = d.lineWidth;
		maxBoxes = d.maxBoxes;
		cluster = d.cluster;
		onlyInView = d.onlyInView;
		showCounts = d.showCounts;
		shadeBySize = d.shadeBySize;
		fade = d.fade;
		fadeStart = d.fadeStart;
		fadeEnd = d.fadeEnd;
		hideNear = d.hideNear;
		nearestVeins = d.nearestVeins;
		minVeinSize = d.minVeinSize;
		hideReached = d.hideReached;
		particleRadius = d.particleRadius;
		noColdOverlay = d.noColdOverlay;
		noFireOverlay = d.noFireOverlay;
		mineshaftMessage = d.mineshaftMessage;
		mineshaftText = d.mineshaftText;
		contributorCosmetics = d.contributorCosmetics;
		pathTarget = d.pathTarget;
		pathDigging = d.pathDigging;
		funPristine = d.funPristine;
		funSounds = d.funSounds;
		funText = d.funText;
		funVolume = d.funVolume;
		procPitch = d.procPitch;
		procPitchStep = d.procPitchStep;
		procPitchMax = d.procPitchMax;
		procPitchWindow = d.procPitchWindow;
		procPitchMode = d.procPitchMode;
		procPitchMisses = d.procPitchMisses;
		funSoundProfile = d.funSoundProfile;
		funLook = d.funLook;
		funCoinStyle = d.funCoinStyle;
		funCoinHue = d.funCoinHue;
		funCoinOpacity = d.funCoinOpacity;
		funCoinSize = d.funCoinSize;
		funGemOpacity = d.funGemOpacity;
		funBreakSound = d.funBreakSound;
		funSoundPack = d.funSoundPack;
		comboSoundPack = d.comboSoundPack;
		texturePack = d.texturePack;
		textureDetail = d.textureDetail;
		muteGlassBreak = d.muteGlassBreak;
		iconPack = d.iconPack;
		chestBurst = d.chestBurst;
		chestSpawnSound = d.chestSpawnSound;
		powderBuff = d.powderBuff;
		powderEvent = d.powderEvent;
		powderChatDoubled = d.powderChatDoubled;
		powderCombo = d.powderCombo;
		powderNoHighlights = d.powderNoHighlights;
		powderNoGemMeters = d.powderNoGemMeters;
		mithrilPopups = d.mithrilPopups;
		mithrilPopupSize = d.mithrilPopupSize;
		mithrilSound = d.mithrilSound;
		mithrilSoundProfile = d.mithrilSoundProfile;
		mithrilSoundPack = d.mithrilSoundPack;
		mithrilSoundVolume = d.mithrilSoundVolume;
		mithrilSoundPitch = d.mithrilSoundPitch;
		mithrilSoundSpread = d.mithrilSoundSpread;
		showHint = d.showHint;
		powderComboTimeout = d.powderComboTimeout;
		comboEnabled = d.comboEnabled;
		comboStep = d.comboStep;
		comboTimeout = d.comboTimeout;
		comboHud = d.comboHud;
		comboMeterStyle = d.comboMeterStyle;
		comboWorld = d.comboWorld;
		comboBlocksOnly = d.comboBlocksOnly;
		comboSoundProfile = d.comboSoundProfile;
		comboTextHue = d.comboTextHue;
		comboTextSize = d.comboTextSize;
		comboTextGrow = d.comboTextGrow;
		comboRainbow = d.comboRainbow;
		comboRainbowSpeed = d.comboRainbowSpeed;
		comboRainbowSpread = d.comboRainbowSpread;
		comboDuration = d.comboDuration;
		funTextHue = d.funTextHue;
		funTextSize = d.funTextSize;
		funTextDuration = d.funTextDuration;
		funRainbow = d.funRainbow;
		funRainbowSpeed = d.funRainbowSpeed;
		funRainbowSpread = d.funRainbowSpread;
		comboAbilityBorder = d.comboAbilityBorder;
		styleEnabled = d.styleEnabled;
		styleSounds = d.styleSounds;
		styleBlocks = d.styleBlocks;
		styleSpeed = d.styleSpeed;
		styleWindow = d.styleWindow;
		styleSessionEnd = d.styleSessionEnd;
		styleRankNames = d.styleRankNames;
		blocks = defaultBlocks();
	}

	/**
	 * The only blocks that can be highlighted (SkyBlock mining blocks, per the Hypixel SkyBlock wiki).
	 * The list is fixed: blocks can be turned on/off and recolored, but not added or removed.
	 */
	public static final String[] ALLOWED_BLOCKS = {
		// Gemstones: stained glass and panes (Ruby, Amber, Topaz, Jade, Peridot, Sapphire, Aquamarine, Amethyst,
		// Jasper, Opal, Onyx, Citrine)
		"red_stained_glass", "red_stained_glass_pane", "orange_stained_glass", "orange_stained_glass_pane",
		"yellow_stained_glass", "yellow_stained_glass_pane", "lime_stained_glass", "lime_stained_glass_pane",
		"green_stained_glass", "green_stained_glass_pane", "light_blue_stained_glass", "light_blue_stained_glass_pane",
		"blue_stained_glass", "blue_stained_glass_pane", "purple_stained_glass", "purple_stained_glass_pane",
		"magenta_stained_glass", "magenta_stained_glass_pane", "white_stained_glass", "white_stained_glass_pane",
		"black_stained_glass", "black_stained_glass_pane", "brown_stained_glass", "brown_stained_glass_pane",
		// Umber: hardened clay, brown hardened clay, red sandstone
		"terracotta", "brown_terracotta", "red_sandstone", "smooth_red_sandstone", "cut_red_sandstone",
		// Tungsten: cobblestone (and its slab / stairs in mineshafts), clay
		"cobblestone", "cobblestone_slab", "cobblestone_stairs", "clay",
		// Mithril
		"gray_wool", "light_blue_wool", "cyan_terracotta", "prismarine", "prismarine_bricks", "dark_prismarine",
		// Titanium
		"polished_diorite",
		// Glacite
		"packed_ice",
		// Ores
		"coal_ore", "iron_ore", "gold_ore", "redstone_ore", "lapis_ore", "diamond_ore", "emerald_ore",
		"nether_quartz_ore",
		// Pure ores
		"coal_block", "iron_block", "gold_block", "redstone_block", "lapis_block", "diamond_block", "emerald_block",
		"quartz_block",
	};

	/** On by default: every gemstone. Everything else is in the list but off. */
	private static boolean onByDefault(String path) {
		return path.contains("stained_glass");
	}

	public static List<BlockEntry> defaultBlocks() {
		List<BlockEntry> list = new ArrayList<>();
		for (String path : ALLOWED_BLOCKS) {
			Block block = resolveBlock("minecraft:" + path);
			if (block == null) continue;
			BlockEntry e = new BlockEntry("minecraft:" + path, defaultColorFor(block));
			e.enabled = onByDefault(path);
			list.add(e);
		}
		return list;
	}

	/** Keeps only allowed blocks (your on/off, colors and P settings stay), adds any missing ones, in list order. */
	private static List<BlockEntry> allowedBlocksOnly(List<BlockEntry> saved) {
		Map<String, BlockEntry> byId = new HashMap<>();
		if (saved != null) for (BlockEntry e : saved) if (e != null && e.id != null) byId.putIfAbsent(e.id, e);
		List<BlockEntry> out = new ArrayList<>();
		for (BlockEntry d : defaultBlocks()) out.add(byId.getOrDefault(d.id, d));
		return out;
	}

	/** Block groups in the Blocks tab, in this order (every block falls in exactly one). */
	public static final String[] BLOCK_GROUPS = {"Gemstones", "Mithril", "Titanium", "Umber", "Tungsten", "Glacite", "Ores",
			"Pure ores", "Other glass", "Other"};

	private static final java.util.Set<String> MITHRIL = java.util.Set.of("gray_wool", "light_blue_wool", "cyan_terracotta",
			"prismarine", "prismarine_bricks", "dark_prismarine");
	private static final java.util.Set<String> UMBER = java.util.Set.of("terracotta", "brown_terracotta", "red_sandstone",
			"smooth_red_sandstone", "cut_red_sandstone");
	private static final java.util.Set<String> PURE_ORES = java.util.Set.of("coal_block", "iron_block", "gold_block",
			"redstone_block", "lapis_block", "diamond_block", "emerald_block", "quartz_block");

	/** Which group a block id ("minecraft:red_stained_glass") belongs to: its SkyBlock mining resource. */
	public static String groupOf(String id) {
		String path = id == null ? "" : id.substring(id.indexOf(':') + 1);
		if (path.contains("stained_glass")) return "Gemstones";
		if (MITHRIL.contains(path)) return "Mithril";
		if (path.equals("polished_diorite")) return "Titanium";
		if (UMBER.contains(path)) return "Umber";
		if (path.equals("cobblestone") || path.equals("cobblestone_slab") || path.equals("cobblestone_stairs")
				|| path.equals("clay")) return "Tungsten";
		if (path.equals("packed_ice")) return "Glacite";
		if (path.endsWith("_ore")) return "Ores";
		if (PURE_ORES.contains(path)) return "Pure ores";
		if (path.contains("glass")) return "Other glass";
		return "Other";
	}

	public static int defaultColorFor(Block block) {
		if (block instanceof BeaconBeamBlock beam) return beam.getColor().getTextureDiffuseColor() & 0xFFFFFF;
		String path = BuiltInRegistries.BLOCK.getKey(block).getPath();
		if (path.contains("tinted")) return TINTED_GLASS;
		if (path.contains("glass")) return PLAIN_GLASS;
		int col = block.defaultMapColor().col;
		return col == 0 ? 0xFFFFFF : col;
	}

	/** @return the block for an id like "diamond_ore" or "minecraft:diamond_ore", or null. */
	public static Block resolveBlock(String id) {
		if (id == null) return null;
		Identifier ident = Identifier.tryParse(id.trim().toLowerCase());
		if (ident == null) return null;
		return BuiltInRegistries.BLOCK.getOptional(ident).filter(b -> b != Blocks.AIR).orElse(null);
	}

	public static int parseColor(String hex) {
		if (hex == null) return -1;
		String h = hex.trim();
		if (h.startsWith("#")) h = h.substring(1);
		if (!h.matches("[0-9a-fA-F]{6}")) return -1;
		return Integer.parseInt(h, 16);
	}
}
