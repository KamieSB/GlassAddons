package dev.glassaddons.client;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemLore;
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
 * Powder mining in the Crystal Hollows: whether you're there, your Gemstone Powder buff, the 2x Powder event, and the
 * treasure chests you dig up. When a chest is opened, its Gemstone Powder is divided by your buffs to find out which
 * roll of the loot table it was (80-240 common, 240-1,200 uncommon, 1,200-4,800 rare, per the Hypixel SkyBlock wiki),
 * and the chest bursts into coins and crystals, bigger the more powder it had. Only reads chat, the tab list, the boss
 * bar and menus you open; the chest is only hidden on your screen.
 */
public final class Powder {
	private Powder() {}

	// ---------------------------------------------------------------- loot table

	/** Smallest powder roll there is, before buffs. */
	public static final double MIN_ROLL = 80;
	/** Top of the common / uncommon rolls, before buffs. The rare roll goes up to 4,800. */
	private static final double COMMON_MAX = 240, UNCOMMON_MAX = 1200;
	public static final String[] RARITIES = {"Common", "Uncommon", "Rare"};
	/** Chance per chest (generic Crystal Hollows loot, 5.15 rolls per chest). */
	private static final String[] CHANCES = {"73% of chests", "21% of chests", "2.3% of chests"};

	/** Which roll this much powder (before buffs) is: 0 common, 1 uncommon, 2 rare. Half a powder of rounding is fine. */
	public static int rarity(double base) {
		return base <= COMMON_MAX + 0.75 ? 0 : base <= UNCOMMON_MAX + 0.75 ? 1 : 2;
	}

	/** Effect size 1-5 for this much powder (before buffs): common, uncommon (low / high half), rare (low / high half). */
	public static int level(double base) {
		return switch (rarity(base)) {
			case 0 -> 1;
			case 1 -> base <= 720 ? 2 : 3;
			default -> base <= 3000 ? 4 : 5;
		};
	}

	// ---------------------------------------------------------------- where you are

	private static final Pattern FORMATTING = Pattern.compile("§.");
	private static final Set<String> SPOTS = Set.of("crystal hollows", "jungle", "jungle temple", "mithril deposits",
			"mines of divan", "goblin holdout", "goblin queen's den", "precursor remnants", "lost precursor city",
			"crystal nucleus", "magma fields", "khazad-dûm", "fairy grotto", "dragon's lair");

	/** For tests: pretend this is the tab list's area line (null = read the real one). */
	public static String testArea;
	private static boolean inHollows;
	/** A treasure chest message came: only the Crystal Hollows have those, whatever the tab list says. */
	private static boolean chestSeen;
	private static Object level;
	private static int poll;

	public static boolean inHollows() {
		return inHollows;
	}

	static String clean(String s) {
		return FORMATTING.matcher(s).replaceAll("").strip();
	}

	/** Whether a sidebar line ("⏣ Magma Fields") is a place in the Crystal Hollows. */
	public static boolean isHollowsSpot(String line) {
		String s = clean(line);
		if (!s.contains("⏣")) return false;
		// Hypixel hides an emoji in the middle of sidebar lines: keep only what names are made of.
		return SPOTS.contains(s.replaceAll("[^\\p{L}' -]", "").strip().toLowerCase(Locale.ROOT));
	}

	private static boolean detectArea(Minecraft mc, String tabArea) {
		if (tabArea != null) return tabArea.toLowerCase(Locale.ROOT).contains("crystal hollows");
		Scoreboard sb = mc.level.getScoreboard();
		Objective side = sb.getDisplayObjective(DisplaySlot.SIDEBAR);
		if (side == null) return false;
		for (PlayerScoreEntry e : sb.listPlayerScores(side)) {
			PlayerTeam team = sb.getPlayersTeam(e.owner());
			if (isHollowsSpot(PlayerTeam.formatNameForTeam(team, e.ownerName()).getString())) return true;
		}
		return false;
	}

	// ---------------------------------------------------------------- 2x Powder event

	private static final Pattern DOUBLE = Pattern.compile("2x powder", Pattern.CASE_INSENSITIVE);
	/** Seen in the tab list / boss bar this recently = running. */
	private static final long EVENT_SEEN = 5000;
	/** The event lasts 15 minutes (used when only chat told us it started). */
	private static final long EVENT_LENGTH = 15 * 60_000;
	private static long eventSeenAt = Long.MIN_VALUE / 2;
	private static long eventUntil;

	private static long now() {
		return System.currentTimeMillis();
	}

	/** Whether the 2x Powder event is on (setting: detect, always on, always off). */
	public static boolean doubled() {
		int mode = GlassConfig.get().powderEvent;
		if (mode != 0) return mode == 1;
		return now() - eventSeenAt < EVENT_SEEN || now() < eventUntil;
	}

	/** For tests / the tab and boss bar readers: a line that may announce the running event. */
	public static void readEventLine(String line) {
		String s = clean(line);
		if (DOUBLE.matcher(s).find() && !s.toLowerCase(Locale.ROOT).contains("next")) eventSeenAt = now();
	}

	// ---------------------------------------------------------------- powder buff

	private static final Pattern PERCENT = Pattern.compile("(\\d+(?:\\.\\d+)?)%");
	private static final Pattern PET = Pattern.compile("\\[Lvl (\\d+)] (?:\\[[^]]*] )?([A-Za-z' -]+)");

	/** Extra Gemstone Powder from the drill you hold, percent. */
	public static int drillBuff(String itemName) {
		String s = itemName.toLowerCase(Locale.ROOT);
		return s.contains("ruby drill tx-15") ? 5 : s.contains("gemstone drill lt-522") ? 10
				: s.contains("topaz drill kgr-12") ? 15 : s.contains("jasper drill x") ? 20 : 0;
	}

	private static double accessoryBuff(String itemName) {
		String s = itemName.toLowerCase(Locale.ROOT);
		return s.contains("powder of the people") ? 10 : s.contains("powder of the many") ? 7.5
				: s.contains("powder of the few") ? 5 : 0;
	}

	private static int heldDrill;

	/** What the mod found out by itself, percent. */
	public static double detectedBuff() {
		GlassConfig cfg = GlassConfig.get();
		return Math.max(0, cfg.powderPerk) + cfg.powderAccessory + heldDrill + cfg.powderScatha * 0.2;
	}

	/** The buff in use, percent (71 = 1.71x powder): typed in, or detected. The 2x event isn't part of it. */
	public static double buff() {
		int manual = GlassConfig.get().powderBuff;
		return manual >= 0 ? manual : detectedBuff();
	}

	private static String num(double v) {
		return v == Math.rint(v) ? String.valueOf((long) v) : String.format(Locale.ROOT, "%.1f", v);
	}

	/** For the menu. */
	public static String buffStatus() {
		GlassConfig cfg = GlassConfig.get();
		if (cfg.powderBuff >= 0) return "Powder buff: +" + cfg.powderBuff + "% (typed in)";
		if (!buffKnown()) return "Powder Buff perk not seen yet: open /hotm once (or type your buff in).";
		StringBuilder sb = new StringBuilder("Detected +" + num(detectedBuff()) + "%: perk " + cfg.powderPerk);
		if (heldDrill > 0) sb.append(" + drill ").append(heldDrill);
		if (cfg.powderAccessory > 0) sb.append(" + accessory ").append(num(cfg.powderAccessory));
		if (cfg.powderScatha > 0) sb.append(" + Scatha ").append(num(cfg.powderScatha * 0.2));
		return sb.toString();
	}

	public static boolean buffKnown() {
		return GlassConfig.get().powderBuff >= 0 || GlassConfig.get().powderPerk >= 0;
	}

	/** The Powder Buff perk's percent from its /hotm item lore; 0 if it isn't unlocked or is switched off; -1 = unclear. */
	public static int parsePerk(java.util.List<String> lore) {
		String all = clean(String.join("\n", lore)).toLowerCase(Locale.ROOT);
		if (all.contains("token of the mountain") || all.contains("disabled")) return 0;
		Matcher m = PERCENT.matcher(all);
		return m.find() ? (int) Math.round(Double.parseDouble(m.group(1))) : -1;
	}

	/** Reads the Powder Buff perk from an open /hotm menu, and powder accessories from your accessory bag. */
	private static void readMenu(Minecraft mc) {
		if (!(mc.gui.screen() instanceof AbstractContainerScreen<?> screen)) return;
		GlassConfig cfg = GlassConfig.get();
		String title = clean(screen.getTitle().getString()).toLowerCase(Locale.ROOT);
		boolean hotm = title.contains("heart of the mountain"), bag = title.contains("accessory bag");
		if (!hotm && !bag) return;
		for (Slot slot : screen.getMenu().slots) {
			ItemStack stack = slot.getItem();
			if (stack.isEmpty()) continue;
			String name = clean(stack.getHoverName().getString());
			if (hotm && name.equalsIgnoreCase("Powder Buff")) {
				ItemLore lore = stack.get(DataComponents.LORE);
				if (lore == null) continue;
				int v = parsePerk(lore.lines().stream().map(Component::getString).toList());
				if (v >= 0) cfg.powderPerk = v;
			} else if (bag && accessoryBuff(name) > 0) {
				cfg.powderAccessory = (float) accessoryBuff(name);
			}
		}
	}

	/** A pet line ("[Lvl 100] Scatha"): only a legendary Scatha gives powder (0.2% per level). */
	public static void readPet(Component line) {
		String s = clean(line.getString());
		Matcher m = PET.matcher(s);
		if (!m.find()) return;
		boolean scatha = m.group(2).strip().startsWith("Scatha");
		GlassConfig.get().powderScatha = scatha && legendary(line) ? Math.clamp(Integer.parseInt(m.group(1)), 1, 100) : 0;
	}

	/** Whether "Scatha" is written in a color other than epic purple / rare blue. */
	private static boolean legendary(Component line) {
		String raw = line.getString();
		int at = raw.indexOf("Scatha");
		if (at >= 2 && raw.charAt(at - 2) == '§') return raw.charAt(at - 1) != '5' && raw.charAt(at - 1) != '9';
		return line.visit((Style style, String text) -> {
			if (!text.contains("Scatha")) return Optional.<Boolean>empty();
			int rgb = style.getColor() == null ? 0xFFAA00 : style.getColor().getValue();
			return Optional.of(rgb != 0xAA00AA && rgb != 0x5555FF);
		}, Style.EMPTY).orElse(true);
	}

	// ---------------------------------------------------------------- tick

	public static void tick(Minecraft mc) {
		if (mc.level != level) {
			level = mc.level;
			inHollows = false;
			chestSeen = false;
			CLICKED.clear();
			HELD.clear();
			eventUntil = 0;
			CHESTS.clear();
			HIDDEN.clear();
			lookedChest = null;
			reading = false;
			finishIn = -1;
			poll = 10; // look right away
		}
		if (mc.level == null || mc.player == null) return;
		releaseHeld(mc);
		if (++poll >= 10) {
			poll = 0;
			String area = testArea;
			if (mc.getConnection() != null) {
				for (PlayerInfo info : mc.getConnection().getListedOnlinePlayers()) {
					Component name = info.getTabListDisplayName();
					if (name == null) continue;
					String s = clean(name.getString());
					if (area == null && s.toLowerCase(Locale.ROOT).startsWith("area:")) area = s;
					readEventLine(s);
					if (s.startsWith("[Lvl ")) readPet(name);
				}
			}
			boolean in = chestSeen || detectArea(mc, area);
			if (in && !inHollows) GlassAddonsClient.LOGGER.info("Crystal Hollows: powder features on ({})", area);
			inHollows = in;
			for (var bar : ((dev.glassaddons.client.mixin.BossHealthOverlayAccessor) mc.gui.hud.getBossOverlay()).glassaddons$events().values()) {
				readEventLine(bar.getName().getString());
			}
			heldDrill = drillBuff(clean(mc.player.getMainHandItem().getHoverName().getString()));
			readMenu(mc);
			long t = now();
			HIDDEN.values().removeIf(until -> t > until);
			CHESTS.values().removeIf(at -> t - at > CHEST_LIFE);
			CLICKED.values().removeIf(at -> t - at > 5000);
		}
		// The chest you're picking / opening is the one you look at.
		if (mc.hitResult instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK
				&& isChest(mc.level.getBlockState(hit.getBlockPos())) && !isHidden(hit.getBlockPos())) {
			lookedChest = hit.getBlockPos().immutable();
			lookedAt = now();
		}
		if (reading && now() - blockAt > 1500) endBlock(); // no closing bar came
		if (finishIn >= 0 && finishIn-- == 0) open(mc);
	}

	// ---------------------------------------------------------------- Hypixel's chest spawn sound

	/** What Hypixel plays when a treasure chest spawns: the level up sound at normal pitch and full volume. */
	private static final net.minecraft.resources.Identifier SPAWN_SOUND = net.minecraft.sounds.SoundEvents.PLAYER_LEVELUP.location();
	/** The sound and the chest (or its message) arrive about together, in any order. */
	private static final long SPAWN_WINDOW = 400;

	private record Held(net.minecraft.client.resources.sounds.SoundInstance sound, long at) {}

	/** Level up sounds waiting to see whether a chest comes with them. Without one they're played after all. */
	private static final java.util.List<Held> HELD = new java.util.ArrayList<>();
	private static long spawnedAt, spawnSoundAt;
	private static boolean releasing;
	private static int spawnSounds, mutedSpawns, releasedSounds;

	/** A treasure chest spawned: level up sounds around now are its. */
	private static void chestSpawned() {
		spawnedAt = now();
		mutedSpawns += HELD.size();
		HELD.clear();
	}

	/** Every sound about to play comes through here; true = don't play it (now). */
	public static boolean holdSpawnSound(net.minecraft.client.resources.sounds.SoundInstance sound) {
		if (releasing || !inHollows || !GlassConfig.get().enabled || GlassConfig.get().chestSpawnSound == 1 || !SPAWN_SOUND.equals(sound.getIdentifier())
				|| sound.isRelative() // the mod's own
				|| !(sound instanceof dev.glassaddons.client.mixin.SoundInstanceAccessor s)
				|| Math.abs(s.glassaddons$pitch() - 1) > 0.01f || Math.abs(s.glassaddons$volume() - 1) > 0.01f) return false;
		if (now() - spawnedAt <= SPAWN_WINDOW) mutedSpawns++;
		else HELD.add(new Held(sound, now()));
		return true;
	}

	private static void releaseHeld(Minecraft mc) {
		if (HELD.isEmpty()) return;
		long t = now();
		releasing = true;
		try {
			HELD.removeIf(h -> {
				if (t - h.at() <= SPAWN_WINDOW) return false;
				releasedSounds++;
				mc.getSoundManager().play(h.sound());
				return true;
			});
		} finally {
			releasing = false;
		}
	}

	/** For tests: our spawn sounds / Hypixel's muted / level ups that weren't a chest. */
	public static String spawnStats() {
		return spawnSounds + "/" + mutedSpawns + "/" + releasedSounds;
	}

	// ---------------------------------------------------------------- chests in the world

	/** A dug up chest disappears after a minute. */
	private static final long CHEST_LIFE = 65_000;
	/** Chests that appeared near you (and when), newest last. */
	private static final Map<BlockPos, Long> CHESTS = new LinkedHashMap<>();
	/** Opened chests not drawn any more (until when). */
	private static final Map<BlockPos, Long> HIDDEN = new HashMap<>();
	private static BlockPos lookedChest;
	private static long lookedAt;

	private static boolean isChest(BlockState s) {
		return BuiltInRegistries.BLOCK.getKey(s.getBlock()).getPath().endsWith("chest");
	}

	/** Every client-side block change comes through here. */
	public static void onBlockChanged(BlockPos pos, BlockState oldState, BlockState newState) {
		boolean was = oldState != null && isChest(oldState), is = newState != null && isChest(newState);
		if (was == is) return;
		HIDDEN.remove(pos); // gone, or a new chest in the same spot
		Minecraft mc = Minecraft.getInstance();
		if (is && inHollows && mc.player != null && mc.player.position().distanceToSqr(Vec3.atCenterOf(pos)) < 12 * 12) {
			CHESTS.remove(pos);
			CHESTS.put(pos.immutable(), now());
			chestSpawned();
		}
	}

	/** Whether this chest already burst (its model isn't drawn). */
	public static boolean isHidden(BlockPos pos) {
		return !HIDDEN.isEmpty() && HIDDEN.containsKey(pos);
	}

	/** Chests you right-clicked and that haven't opened yet, in that order (and when you last clicked). */
	private static final Map<BlockPos, Long> CLICKED = new LinkedHashMap<>();

	/** You right-clicked a block. */
	public static void onClick(BlockPos pos) {
		Minecraft mc = Minecraft.getInstance();
		if (mc.level == null || isHidden(pos) || !isChest(mc.level.getBlockState(pos))) return;
		CLICKED.put(pos.immutable(), now());
	}

	/**
	 * The chest just opened. Several can open within a second, so: the first one you clicked, else the one you were
	 * looking at, else the newest one that appeared near you.
	 */
	private static BlockPos openedChest(Minecraft mc) {
		for (var e : CLICKED.entrySet()) if (now() - e.getValue() < 5000 && !isHidden(e.getKey())) return e.getKey();
		if (lookedChest != null && now() - lookedAt < 5000 && !isHidden(lookedChest)) return lookedChest;
		BlockPos best = null;
		for (BlockPos p : CHESTS.keySet()) {
			if (!isHidden(p) && mc.player.position().distanceToSqr(Vec3.atCenterOf(p)) < 10 * 10) best = p;
		}
		return best;
	}

	// ---------------------------------------------------------------- chat

	private static final Pattern POWDER = Pattern.compile(
			"Gemstone Powder(?: x([\\d,]+))?|\\+?([\\d,]+)x? Gemstone Powder", Pattern.CASE_INSENSITIVE);
	private static final Pattern GEM = Pattern.compile("(?:Rough|Flawed|Fine|Flawless) (\\w+) Gemstone");

	private static boolean reading;
	private static long blockAt;
	private static final java.util.List<Long> ROLLS = new java.util.ArrayList<>();
	private static String gem;
	private static int finishIn = -1;
	private static long serendipityAt;

	/** Every chat / system message (also ones another mod hides). */
	public static void onChat(Component message) {
		String text = FORMATTING.matcher(message.getString()).replaceAll("");
		if (text.contains("Autopet equipped your")) readPet(message);
		for (String line : text.split("\n")) onLine(line.strip());
	}

	private static void onLine(String s) {
		// All of these start the line; a player typing them has their name in front.
		if (s.startsWith("2X POWDER STARTED")) {
			eventUntil = now() + EVENT_LENGTH;
		} else if (s.startsWith("2X POWDER ENDED")) {
			eventUntil = 0;
			eventSeenAt = Long.MIN_VALUE / 2;
		} else if (s.startsWith("SERENDIPITOUS!")) {
			serendipityAt = now();
		} else if (s.startsWith("You uncovered a treasure chest")) {
			chestSeen = inHollows = true;
			chestSpawned();
			if (GlassConfig.get().enabled && GlassConfig.get().chestSpawnSound == 0 && now() - spawnSoundAt > 150) { // two at once: one jingle
				spawnSoundAt = now();
				spawnSounds++;
				PristineFx.chestFoundSound();
			}
			PowderCombo.onChestFound();
		} else if (s.equals("CHEST LOCKPICKED")) {
			// The next chest already (two can open in the same tick): finish the last one first.
			if (reading || finishIn >= 0) {
				reading = false;
				finishIn = -1;
				open(Minecraft.getInstance());
			}
			chestSeen = inHollows = true;
			reading = true;
			blockAt = now();
			ROLLS.clear();
			gem = null;
		} else if (reading) {
			if (s.startsWith("▬")) {
				endBlock();
				return;
			}
			Matcher m = POWDER.matcher(s);
			if (m.find()) {
				String n = m.group(1) != null ? m.group(1) : m.group(2);
				ROLLS.add(n == null ? 1 : Long.parseLong(n.replace(",", "")));
			} else if (gem == null && (m = GEM.matcher(s)).find()) {
				gem = m.group(1);
			}
		}
	}

	/** All rewards read. Waits two ticks, in case the "SERENDIPITOUS!" line comes after them. */
	private static void endBlock() {
		reading = false;
		finishIn = 2;
	}

	// ---------------------------------------------------------------- the chest opens

	/** The last opened chest: powder you got, before buffs, rarity (-1 = no powder), effect size (0-5). */
	public record Chest(long powder, double base, int rarity, int level, boolean doubled) {}

	private static Chest last;
	private static int opened;
	private static BlockPos lastPos;

	/** For tests: where the last opened chest was. */
	public static BlockPos lastPos() {
		return lastPos;
	}

	public static Chest lastChest() {
		return last;
	}

	public static int opened() {
		return opened;
	}

	/**
	 * Works out a chest from its powder lines. Several powder rolls in one chest: the rarity is the best roll's, the
	 * effect size comes from all of it together.
	 */
	public static Chest work(java.util.List<Long> rolls, double buffPercent, boolean event, boolean doubledRewards) {
		boolean inChat = GlassConfig.get().powderChatDoubled;
		double factor = (1 + buffPercent / 100) * (event && inChat ? 2 : 1) * (doubledRewards ? 2 : 1);
		// No roll is under 80: if one would be, the buff in use is too high for this chest.
		for (long r : rolls) if (r > 0) factor = Math.min(factor, Math.max(1, r / MIN_ROLL));
		long total = 0;
		double best = 0;
		for (long r : rolls) {
			total += r;
			best = Math.max(best, r / factor);
		}
		if (total <= 0) return new Chest(0, 0, -1, 0, event);
		double base = total / factor;
		return new Chest(event && !inChat ? total * 2 : total, base, rarity(best), level(base), event);
	}

	private static void open(Minecraft mc) {
		if (mc.player == null) return;
		Chest c = work(ROLLS, buff(), doubled(), now() - serendipityAt < 3000);
		last = c;
		opened++;
		BlockPos pos = openedChest(mc);
		CHESTS.remove(pos);
		CLICKED.remove(pos);
		lookedChest = null;
		lastPos = pos;
		PowderCombo.onChestOpened(c);
		if (!GlassConfig.get().enabled || !GlassConfig.get().chestBurst) return;
		if (pos != null) HIDDEN.put(pos, now() + CHEST_LIFE);
		PristineFx.triggerChest(pos, c, gem);
	}

	/** The menu's test: a chest with a made-up amount of this effect size, on the block you look at. */
	public static void preview(int level) {
		Minecraft mc = Minecraft.getInstance();
		if (mc.player == null) return;
		double base = new double[] {160, 480, 960, 2100, 4200}[Math.clamp(level, 1, 5) - 1];
		long amount = Math.round(base * (1 + buff() / 100) * (doubled() ? 2 : 1));
		BlockPos pos = mc.hitResult instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK
				? hit.getBlockPos() : null;
		PristineFx.triggerChest(pos, new Chest(amount, base, rarity(base), level(base), doubled()), null);
	}

	/** For the menu: "Last chest: +1,642 powder = 960 before buffs, uncommon (21% of chests)". */
	public static String lastChestText() {
		if (last == null) return "Last chest: none opened yet";
		if (last.rarity() < 0) return "Last chest: no Gemstone Powder in it";
		return String.format(Locale.ROOT, "Last chest: +%,d = %,d before buffs, %s (%s)", last.powder(),
				Math.round(last.base()), RARITIES[last.rarity()].toLowerCase(Locale.ROOT), CHANCES[last.rarity()]);
	}

	/** For tests: forget the event and read the area again right away. */
	public static void resetForTests() {
		eventUntil = 0;
		eventSeenAt = Long.MIN_VALUE / 2;
		serendipityAt = 0;
		chestSeen = false;
		poll = 10;
	}
}
