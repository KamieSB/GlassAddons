package dev.glassaddons.test;

import dev.glassaddons.client.*;
import java.util.List;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** What's new in 1.0.1: powder chests, buff and 2x detection, hardstone combo, rank icons, Winter, no glass sound. */
final class PowderTest {
	private PowderTest() {}

	private static final Logger LOG = LoggerFactory.getLogger("glassaddons-test");
	private static final StringBuilder BAD = new StringBuilder();

	private static void check(String what, Object got, Object want) {
		LOG.info("[1.0.1] {}: {}{}", what, got, String.valueOf(got).equals(String.valueOf(want)) ? "" : "  WANTED " + want);
		if (!String.valueOf(got).equals(String.valueOf(want))) BAD.append(what).append("=").append(got).append(" not ").append(want).append("; ");
	}

	private static String chest(Powder.Chest c) {
		return c.powder() + "/" + Math.round(c.base()) + "/" + c.rarity() + "/" + c.level();
	}

	private static void say(TestSingleplayerContext w, String... lines) {
		for (String l : lines) w.getServer().runCommand("tellraw @a \"" + l + "\"");
	}

	/** A chest in front of you is opened: the messages as Hypixel sends them. */
	private static void open(TestSingleplayerContext w, String... rewards) {
		String bar = "§e§l" + "▬".repeat(64);
		say(w, bar, "  §r§6§lCHEST LOCKPICKED ", " ", "  §r§a§lREWARDS");
		for (String r : rewards) say(w, "    " + r);
		say(w, bar);
	}

	static void run(ClientGameTestContext ctx, TestSingleplayerContext world) {
		var server = world.getServer();
		ctx.runOnClient(mc -> {
			GlassAddonsClientTest.testSettings();
			GlassConfig cfg = GlassConfig.get();
			cfg.powderBuff = 71;
			check("common", chest(Powder.work(List.of(274L), 71, false, false)), "274/160/0/1");
			check("uncommon", chest(Powder.work(List.of(1642L), 71, false, false)), "1642/960/1/3");
			check("rare", chest(Powder.work(List.of(7182L), 71, false, false)), "7182/4200/2/5");
			check("2x in chat", chest(Powder.work(List.of(3283L), 71, true, false)), "3283/960/1/3");
			cfg.powderChatDoubled = false;
			check("2x not in chat", chest(Powder.work(List.of(1642L), 71, true, false)), "3284/960/1/3");
			cfg.powderChatDoubled = true;
			check("serendipity", chest(Powder.work(List.of(3283L), 71, false, true)), "3283/960/1/3");
			check("edge 240", chest(Powder.work(List.of(410L), 71, false, false)), "410/240/0/1");
			check("edge 1200", chest(Powder.work(List.of(2052L), 71, false, false)), "2052/1200/1/3");
			check("buff too high", chest(Powder.work(List.of(100L), 71, false, false)), "100/80/0/1");
			check("two rolls", chest(Powder.work(List.of(274L, 1642L), 71, false, false)), "1916/1120/1/3");
			check("no powder", chest(Powder.work(List.of(), 71, false, false)), "0/0/-1/0");
			check("perk", Powder.parsePerk(List.of("§7Level 50§8/50", "§7Gain §a50% §7more Mithril and Gemstone Powder.")), 50);
			check("perk locked", Powder.parsePerk(List.of("Level 1/50", "Gain 1% more", "Cost", "1 Token of the Mountain")), 0);
			check("spot", Powder.isHollowsSpot("§7⏣ §5Goblin Hol\uD83C\uDF82dout"), true);
			check("not a spot", Powder.isHollowsSpot("§7⏣ §bGlacite Tunnels"), false);
			Powder.readPet(Component.literal("[Lvl 100] §6Scatha"));
			check("legendary scatha", cfg.powderScatha, 100);
			Powder.readPet(Component.literal("[Lvl 100] §5Scatha"));
			check("epic scatha", cfg.powderScatha, 0);
			check("drill", Powder.drillBuff("Auspicious Jasper Drill X ✪"), 20);
			check("jungle key isn't", Powder.drillBuff("Mithril Drill SX-R226"), 0);

			// Winter style and the glass sound.
			cfg.funSoundProfile = 5;
			PristineFx.previewSound(1);
			check("winter proc", CustomSounds.lastSlot(), "proc1");
			PristineFx.comboSound(2, 1000);
			check("winter combo", CustomSounds.lastSlot(), "combo_1000");
			var pack = CustomSounds.find(CustomSounds.WINTER);
			check("winter files", pack == null ? 0 : pack.fileCount(), 21);
			int ok = 0;
			if (pack != null) for (var l : pack.slots().values()) for (var f : l) {
				try {
					if (CustomSounds.decodeSeconds(f) > 0.1) ok++;
				} catch (Exception e) {
					LOG.error("winter", e);
				}
			}
			check("winter decoded", ok, 21);
			var p = mc.player.position();
			var glass = new net.minecraft.client.resources.sounds.SimpleSoundInstance(net.minecraft.sounds.SoundEvents.GLASS_BREAK,
					net.minecraft.sounds.SoundSource.BLOCKS, 1f, 1f, net.minecraft.util.RandomSource.create(), p.x, p.y, p.z);
			StringBuilder s = new StringBuilder();
			for (int i = 0; i < 4; i++) {
				cfg.funBreakSound = i >= 2;
				cfg.muteGlassBreak = i % 2 == 1;
				s.append(PristineFx.replaceBreakSound(glass) ? 'x' : '-');
			}
			check("plain glass skipped (off, mute, custom, both)", s, "-x-x");
			cfg.muteGlassBreak = false;
			check("example packs", String.join(",", CustomIcons.names()), "Example Crystal,Example Icicle");
		});

		gemSound(ctx, world);

		// Where: only the Crystal Hollows count.
		server.runCommand("fill -4 -60 -4 4 -58 -3 stone");
		server.runCommand("fill -4 -60 -9 4 -60 -5 stone");
		server.runCommand("gamemode creative @a");
		world.getConnection().waitForClientboundPackets();
		ctx.waitTicks(12);
		breakBlock(ctx, new BlockPos(-4, -58, -3));
		check("outside", ctx.computeOnClient(mc -> PowderCombo.combo()), 0);
		ctx.runOnClient(mc -> {
			Powder.testArea = "Area: Crystal Hollows";
			Powder.resetForTests();
		});
		ctx.waitTicks(3);
		for (int i = -3; i <= 3; i++) breakBlock(ctx, new BlockPos(i, -58, -3));
		check("broke 7", ctx.computeOnClient(mc -> PowderCombo.combo()), 7);
		// The server breaks it for you.
		ctx.runOnClient(mc -> PowderCombo.onTarget(new BlockPos(2, -59, -3)));
		server.runCommand("setblock 2 -59 -3 air");
		server.runCommand("setblock 3 -59 -3 air"); // somebody else's
		world.getConnection().waitForClientboundPackets();
		ctx.waitTicks(3);
		check("server break", ctx.computeOnClient(mc -> PowderCombo.combo()), 8);

		// G: the whole mod off, then on again.
		ctx.runOnClient(mc -> GlassAddonsClient.setEnabled(false));
		ctx.waitTicks(3);
		breakBlock(ctx, new BlockPos(-2, -59, -3));
		check("mod off", ctx.computeOnClient(mc -> PowderCombo.combo()), 0);
		ctx.runOnClient(mc -> GlassAddonsClient.setEnabled(true));
		ctx.waitTicks(3);
		for (int x = -8; x < 0; x++) {
			int n = x;
			ctx.runOnClient(mc -> PowderCombo.onBroken(new BlockPos(n, 0, 0), net.minecraft.world.level.block.Blocks.STONE.defaultBlockState()));
		}
		// Everything from here on with highlights off: nothing else may care.
		ctx.runOnClient(mc -> GlassAddonsClient.setHighlights(false));
		ctx.waitTicks(3);
		check("combo without highlights", ctx.computeOnClient(mc -> PowderCombo.combo()), 8);
		breakBlock(ctx, new BlockPos(-3, -59, -3));
		check("combo counts without highlights", ctx.computeOnClient(mc -> PowderCombo.combo()), 9);

		// Event: boss bar on, then off; chat on, then off; players can't fake it.
		server.runCommand("bossbar add t:e \"§e§lPASSIVE EVENT §b§l2X POWDER §e§lRUNNING FOR §a§l10:00\"");
		server.runCommand("bossbar set t:e players @a");
		ctx.waitTicks(15);
		check("2x boss bar", ctx.computeOnClient(mc -> Powder.doubled()), true);
		server.runCommand("bossbar remove t:e");
		world.getConnection().waitForClientboundPackets();
		ctx.runOnClient(mc -> Powder.resetForTests());
		ctx.waitTicks(3);
		check("2x over", ctx.computeOnClient(mc -> Powder.doubled()), false);
		say(world, "[MVP+] Bob: 2X POWDER STARTED!");
		ctx.waitTicks(3);
		check("2x faked", ctx.computeOnClient(mc -> Powder.doubled()), false);
		say(world, "       §r§b§l2X POWDER STARTED!");
		ctx.waitTicks(3);
		check("2x chat", ctx.computeOnClient(mc -> Powder.doubled()), true);
		say(world, "       §r§b§l2X POWDER ENDED!");
		ctx.waitTicks(3);
		check("2x chat over", ctx.computeOnClient(mc -> Powder.doubled()), false);

		// The /hotm menu.
		server.runCommand("setblock 0 -60 6 chest{CustomName:\"Heart of the Mountain\",Items:[{Slot:4b,id:\"minecraft:emerald\",count:1,"
				+ "components:{\"minecraft:custom_name\":\"§aPowder Buff\",\"minecraft:lore\":[\"§7Level 42\",\"§7Gain §a42% §7more Powder.\"]}}]}");
		server.runOnServer(s -> {
			var pl = s.getPlayerList().getPlayers().getFirst();
			pl.openMenu((net.minecraft.world.MenuProvider) s.overworld().getBlockEntity(new BlockPos(0, -60, 6)));
		});
		world.getConnection().waitForClientboundPackets();
		ctx.waitTicks(15);
		check("perk from menu", ctx.computeOnClient(mc -> {
			mc.player.closeContainer();
			return GlassConfig.get().powderPerk;
		}), 42);

		// Chests: found, opened, gone, burst.
		String[][] rewards = {{"§r§dGemstone Powder §r§8x274", "§r§f❈ Rough Amethyst Gemstone §r§8x24"},
			{"§r§dGemstone Powder §r§8x1,642"}, {"§r§dGemstone Powder §r§8x7,182"}, {"§r§f❈ Rough Ruby Gemstone §r§8x8"}};
		String[] want = {"+274 powder|null", "+1,642 powder|UNCOMMON POWDER!", "+7,182 powder|RARE POWDER!!!", "|null"};
		server.runCommand("tp @a 0.5 -60 12.5 0 5");
		BlockPos at = new BlockPos(0, -60, 16);
		for (int i = 0; i < rewards.length; i++) {
			server.runCommand("setblock 0 -60 16 chest[facing=north]");
			say(world, "§aYou uncovered a treasure chest!");
			world.getConnection().waitForClientboundPackets();
			ctx.waitTicks(8);
			if (i == 0) {
				check("waiting", ctx.computeOnClient(mc -> PowderCombo.waiting()), true);
				ctx.takeScreenshot("v101-chest-found");
			}
			open(world, rewards[i]);
			world.getConnection().waitForClientboundPackets();
			ctx.waitTicks(10);
			check("burst " + i, ctx.computeOnClient(mc -> PristineFx.lastBurst()), want[i]);
			check("hidden " + i, ctx.computeOnClient(mc -> Powder.isHidden(at)), true);
			ctx.takeScreenshot("v101-burst-" + i);
			ctx.waitTicks(100);
			server.runCommand("setblock 0 -60 16 air");
			world.getConnection().waitForClientboundPackets();
			ctx.waitTicks(2);
			check("unhidden " + i, ctx.computeOnClient(mc -> Powder.isHidden(at)), false);
		}
		twoAtOnce(ctx, world);

		// The other looks, through the menu's test. Chests have their own settings: the procs' look stays the same.
		for (int look = 0; look < 3; look++) {
			int l = look;
			ctx.runOnClient(mc -> {
				GlassConfig.get().burstStyle(true).look = l;
				GlassConfig.get().burstStyle(true).textHue = l == 1 ? 120 : 0;
				Powder.preview(l == 0 ? 5 : l == 1 ? 3 : 4);
				check("chest look " + l, PristineFx.lastLook() + " procs " + GlassConfig.get().funLook, l + " procs 3");
			});
			ctx.waitTicks(10);
			ctx.takeScreenshot("v101-look-" + look);
			ctx.waitTicks(90);
		}
		check("opened", ctx.computeOnClient(mc -> Powder.opened()), 6);
		check("combo chests/powder", ctx.computeOnClient(mc -> PowderCombo.chests() + "/" + PowderCombo.powder()), "6/9551");
		ctx.runOnClient(mc -> PowderCombo.expireNow());
		ctx.waitTicks(2);
		check("combo over", ctx.computeOnClient(mc -> PowderCombo.combo()), 0);

		// Chest sounds: own switch, style and volume.
		ctx.runOnClient(mc -> {
			GlassConfig cfg = GlassConfig.get();
			var s = cfg.burstStyle(true);
			s.soundProfile = 1;
			cfg.funSoundProfile = 4;
			PristineFx.previewChestSound(3);
			int on = PristineFx.queuedSounds();
			s.sounds = false;
			PristineFx.previewChestSound(3);
			check("chest sounds on/off", (on > 1) + "/" + PristineFx.queuedSounds(), "true/0");
			cfg.copyProcsToChests();
			check("copied from Coins", cfg.chestStyle.soundProfile + "/" + cfg.chestStyle.sounds, "4/true");
		});
		// The area is known from the chest message alone too.
		ctx.runOnClient(mc -> {
			Powder.testArea = "Area: Unknown";
			Powder.resetForTests();
		});
		ctx.waitTicks(3);
		boolean before2 = ctx.computeOnClient(mc -> Powder.inHollows());
		say(world, "§aYou uncovered a treasure chest!");
		ctx.waitTicks(14);
		check("area from chest", before2 + "/" + ctx.computeOnClient(mc -> Powder.inHollows()), "false/true");
		gems(ctx, world);
		ctx.runOnClient(mc -> GlassAddonsClient.setHighlights(true));
		ctx.waitTicks(3);
		mithril(ctx, world);

		spawnSound(ctx, world);
		noHighlights(ctx, world);

		// Meters: letters, both example packs, both combo looks.
		for (String pack : new String[] {"", "Example Crystal", "Example Icicle"}) {
			for (int look = 0; look < 2; look++) {
				int l = look;
				ctx.runOnClient(mc -> {
					GlassConfig.get().iconPack = pack;
					GlassConfig.get().comboMeterStyle = l;
				});
				int before = ctx.computeOnClient(mc -> CustomIcons.drawn());
				ctx.setScreen(() -> new TrackerEditScreen(null));
				ctx.waitTicks(5);
				ctx.takeScreenshot("v101-meters-" + (pack.isEmpty() ? "letters" : pack.substring(8).toLowerCase()) + "-" + look);
				check("icons drawn " + pack + look, ctx.computeOnClient(mc -> CustomIcons.drawn()) > before, !pack.isEmpty());
			}
		}
		// Menus.
		ctx.setScreen(() -> new GlassConfigScreen(null));
		ctx.waitTicks(2);
		for (String tab : new String[] {"Powder", "Packs", "Coins"}) {
			ctx.clickScreenButton(tab);
			ctx.waitTicks(3);
			ctx.takeScreenshot("v101-menu-" + tab.toLowerCase());
			if (tab.equals("Powder")) {
				for (int i = 2; i <= 4; i++) {
					ctx.runOnClient(mc -> mc.gui.screen().mouseScrolled(10, 100, 0, -8));
					ctx.waitTicks(3);
					ctx.takeScreenshot("v101-menu-powder" + i);
				}
			}
			if (tab.equals("Coins")) {
				ctx.runOnClient(mc -> mc.gui.screen().mouseScrolled(10, 100, 0, -20));
				ctx.waitTicks(3);
				ctx.takeScreenshot("v101-menu-coins2");
			}
		}
		tip(ctx);
		ctx.setScreen(() -> null);
		ctx.runOnClient(mc -> {
			Powder.testArea = null;
			GlassAddonsClientTest.testSettings();
			GlassConfig.get().powderPerk = -1;
		});
		if (!BAD.isEmpty()) throw new AssertionError(BAD.toString());
		LOG.info("[1.0.1] ALL OK");
	}

	/** The big tip: on Combo, Blocks and Coins, also in a big window; clicking it opens Packs. */
	private static void tip(ClientGameTestContext ctx) {
		int[] size = ctx.computeOnClient(mc -> new int[] {mc.getWindow().getScreenWidth(), mc.getWindow().getScreenHeight()});
		for (int big = 0; big < 2; big++) {
			if (big == 1) ctx.getInput().resizeWindow(1920, 1017);
			ctx.waitTicks(3);
			for (String tab : new String[] {"Combo", "Blocks", "Coins", "Powder"}) {
				ctx.clickScreenButton(tab);
				ctx.waitTicks(3);
				ctx.takeScreenshot("v101-tip-" + tab.toLowerCase() + big);
				check("labels fit on " + tab, ctx.computeOnClient(mc -> ((GlassConfigScreen) mc.gui.screen()).longLabels()), "");
				check("tip on " + tab, ctx.computeOnClient(mc -> ((GlassConfigScreen) mc.gui.screen()).tipBox() != null), !tab.equals("Powder"));
			}
			ctx.clickScreenButton("Combo");
			ctx.waitTicks(3);
			double[] at = ctx.computeOnClient(mc -> {
				int[] b = ((GlassConfigScreen) mc.gui.screen()).tipBox();
				double s = mc.getWindow().getGuiScale();
				return new double[] {(b[0] + b[2] / 2.0) * s, (b[1] + b[3] / 2.0) * s};
			});
			ctx.getInput().setCursorPos(at[0], at[1]);
			ctx.getInput().pressMouse(0);
			ctx.waitTicks(3);
			check("clicking the tip", ctx.computeOnClient(mc -> ((GlassConfigScreen) mc.gui.screen()).tabName()), "Packs");
			ctx.takeScreenshot("v101-packs" + big);
			ctx.clickScreenButton("Disable hint");
			ctx.waitTicks(3);
			ctx.clickScreenButton("Coins");
			ctx.waitTicks(3);
			check("hint disabled", ctx.computeOnClient(mc -> ((GlassConfigScreen) mc.gui.screen()).tipBox() == null), true);
			ctx.clickScreenButton("Packs");
			ctx.waitTicks(3);
			ctx.clickScreenButton("Enable hint");
			for (String tab : new String[] {"Highlights", "Path", "Style", "Misc", "Packs"}) {
				ctx.runOnClient(mc -> ((GlassConfigScreen) mc.gui.screen()).openTab(tab));
				ctx.waitTicks(3);
				ctx.takeScreenshot("v101-tab-" + tab.toLowerCase() + big);
				check("labels fit on " + tab, ctx.computeOnClient(mc -> ((GlassConfigScreen) mc.gui.screen()).longLabels()), "");
			}
		}
		ctx.getInput().resizeWindow(size[0], size[1]);
		ctx.waitTicks(3);
	}

	/** Highlights off: the gem combo and tracker still count. Spread, percentages, and the meters while powder mining. */
	private static void gems(ClientGameTestContext ctx, TestSingleplayerContext world) {
		var gem = net.minecraft.world.level.block.Blocks.AIR.defaultBlockState();
		ctx.runOnClient(mc -> {
			GlassConfig cfg = GlassConfig.get();
			cfg.comboEnabled = true;
			cfg.powderNoGemMeters = true;
			PowderCombo.stopMiningNow();
			ComboFx.clear();
			ProcTracker.reset();
		});
		var glass = ctx.computeOnClient(mc -> net.minecraft.core.registries.BuiltInRegistries.BLOCK
				.getValue(net.minecraft.resources.Identifier.withDefaultNamespace("red_stained_glass")).defaultBlockState());
		ctx.runOnClient(mc -> {
			ProcTracker.onBlockChanged(new BlockPos(41, 0, 0), glass, gem); // spread, just before yours
			ProcTracker.onBlockBroken(new BlockPos(40, 0, 0), glass);
			ProcTracker.onBlockChanged(new BlockPos(40, 0, 0), glass, gem); // yours again
			ProcTracker.onBlockChanged(new BlockPos(40, 1, 0), glass, gem);
			ProcTracker.onBlockChanged(new BlockPos(60, 0, 0), glass, gem); // someone else's
			check("combo without highlights + spread", ComboFx.combo(), 3);
			ProcTracker.onBlockBroken(new BlockPos(50, 0, 0), glass);
			ProcTracker.onBlockBroken(new BlockPos(70, 0, 0), glass);
			ProcTracker.onBlockBroken(new BlockPos(80, 0, 0), glass);
			ProcTracker.onProc(2, 1000);
			check("tracker", ProcTracker.text(), "Pristine Tracker|Gems mined: 6|Procs: 1 (25.0%)|No proc: 3 (75.0%)|1x: 0 (0.0%)|"
					+ "2x: 1 (25.0%)|3x: 0 (0.0%)|4x: 0 (0.0%)|5x+: 0 (0.0%)|Spread: 1 (25.0%)|Spread gems: +2|Coins: "
					+ PristineFx.formatCoins(1000) + "|");
		});
		ctx.waitTicks(3);
		ctx.takeScreenshot("v101-tracker");
		ctx.runOnClient(mc -> {
			var stone = net.minecraft.world.level.block.Blocks.STONE.defaultBlockState();
			for (int i = 0; i < 30; i++) PowderCombo.onBroken(new BlockPos(i, 5, 0), stone);
		});
		ctx.waitTicks(3);
		ctx.runOnClient(mc -> {
			ProcTracker.onBlockBroken(new BlockPos(90, 0, 0), glass);
			check("powder mining: gem combo off, tracker on", ComboFx.combo() + " " + ProcTracker.totalMined(), "0 7");
		});
		ctx.waitTicks(3);
		ctx.takeScreenshot("v101-gem-meters-hidden");
		ctx.runOnClient(mc -> {
			GlassConfig.get().powderNoGemMeters = false;
			ProcTracker.onBlockBroken(new BlockPos(100, 0, 0), glass);
			check("setting off: gem combo on", ComboFx.combo(), 1);
			GlassConfig.get().powderNoGemMeters = true;
			PowderCombo.stopMiningNow();
			ComboFx.clear();
			ProcTracker.reset();
		});
	}

	/** Mithril powder: whose block it was, reading the total, and learning what a block gives. */
	private static void mithril(ClientGameTestContext ctx, TestSingleplayerContext world) {
		var server = world.getServer();
		ctx.runOnClient(mc -> {
			check("total", Mithril.parseTotal("§2᠅ §fMithril: §2254,646"), 254646);
			check("total, emoji inside", Mithril.parseTotal("᠅ Mith\uD83C\uDF82ril: 1,234"), 1234);
			check("tab total", Mithril.parseTotal(" Mithril Powder: §21,234"), 1234);
			check("not a total", Mithril.parseTotal("Mithril Miner: 50%") + " " + Mithril.parseTotal("᠅ Gemstone: 5"), "-1 -1");
			// True rate: 3 x worth + 4, mixed samples, a commission in the middle, then 2x Powder.
			GlassConfig.get().powderEvent = 2;
			GlassConfig.get().powderBuff = 50;
			Mithril.relearn();
			var rnd = new java.util.Random(5);
			for (int i = 0; i < 60; i++) {
				int worth = 0, n = 12 + rnd.nextInt(8), kind = rnd.nextInt(3);
				for (int k = 0; k < n; k++) worth += rnd.nextInt(3) == 0 ? 1 : kind == 0 ? 1 : kind == 1 ? 2 : 5;
				Mithril.sample(worth, n, 3L * worth + 4L * n + (i == 40 ? 5000 : 0));
			}
			check("learned gray/green/blue", Math.round(Mithril.estimate(1)) + "/" + Math.round(Mithril.estimate(2)) + "/"
					+ Math.round(Mithril.estimate(5)), "7/10/19");
			GlassConfig.get().powderEvent = 1;
			check("2x event", Math.round(Mithril.estimate(5)), 38);
			GlassConfig.get().powderEvent = 2;
			Powder.testArea = "Area: Dwarven Mines";
			Powder.resetForTests();
		});
		server.runCommand("tp @a 0.5 -60 0.5 0 10");
		server.runCommand("fill -2 -60 5 2 -58 5 prismarine");
		server.runCommand("fill -2 -58 5 2 -58 5 light_blue_wool");
		server.runCommand("setblock -2 -60 5 gray_wool");
		server.runCommand("setblock 0 -60 20 prismarine");
		server.runCommand("setblock 0 -57 5 minecraft:diorite");
		world.getConnection().waitForClientboundPackets();
		ctx.waitTicks(8);
		int before = ctx.computeOnClient(mc -> Mithril.counted());
		int sounds = ctx.computeOnClient(mc -> {
			GlassConfig.get().mithrilSound = true;
			return PristineFx.mithrilSounds();
		});
		// You hit one; the server breaks it with four around it (Mining Spread), and someone else's far away.
		ctx.runOnClient(mc -> Mithril.onTarget(new BlockPos(0, -59, 5)));
		for (String p : new String[] {"1 -59 5", "0 -59 5", "0 -58 5", "-1 -59 5", "-2 -60 5"}) server.runCommand("setblock " + p + " bedrock");
		server.runCommand("setblock 0 -60 20 bedrock");
		server.runCommand("setblock 2 -58 5 polished_diorite"); // titanium appearing isn't a break
		world.getConnection().waitForClientboundPackets();
		ctx.waitTicks(4);
		check("normal sound replaced", ctx.computeOnClient(mc -> Mithril.replacesSound(new BlockPos(0, -59, 5)) + " "
				+ Mithril.replacesSound(new BlockPos(0, -60, 20))), "true false");
		check("popup text", ctx.computeOnClient(mc -> Mithril.lastPopup()).startsWith("+"), true);
		ctx.takeScreenshot("v101-mithril");
		ctx.waitTicks(15);
		check("sounds: own + spread", ctx.computeOnClient(mc -> PristineFx.mithrilSounds()) - sounds, 5);
		ctx.runOnClient(mc -> GlassConfig.get().mithrilSound = false);
		check("own + spread", ctx.computeOnClient(mc -> Mithril.counted()) - before, 5);
		// The total on the sidebar goes up: that's learned from.
		server.runCommand("scoreboard objectives add sb dummy \"SKYBLOCK\"");
		server.runCommand("scoreboard objectives setdisplay sidebar sb");
		server.runCommand("scoreboard players set #p sb 1");
		server.runCommand("scoreboard players display name #p sb \"᠅ Mithril: 1,000\"");
		world.getConnection().waitForClientboundPackets();
		ctx.waitTicks(8);
		check("total seen", ctx.computeOnClient(mc -> Mithril.totalText()), "Your Mithril Powder: 1,000");
		int learned = ctx.computeOnClient(mc -> GlassConfig.get().mithrilLearned);
		server.runCommand("fill -4 -59 5 4 -58 5 prismarine");
		world.getConnection().waitForClientboundPackets();
		ctx.waitTicks(25);
		ctx.runOnClient(mc -> Mithril.onTarget(new BlockPos(0, -59, 5)));
		server.runCommand("fill -4 -59 5 4 -58 5 bedrock");
		world.getConnection().waitForClientboundPackets();
		ctx.waitTicks(25);
		server.runCommand("scoreboard players display name #p sb \"᠅ Mithril: 1,180\"");
		world.getConnection().waitForClientboundPackets();
		ctx.waitTicks(10);
		check("learned from the total", ctx.computeOnClient(mc -> GlassConfig.get().mithrilLearned) - learned >= 18, true);
		server.runCommand("scoreboard objectives remove sb");
		// In the Hollows gray wool is hard stone.
		ctx.runOnClient(mc -> {
			var wool = net.minecraft.core.registries.BuiltInRegistries.BLOCK
					.getValue(net.minecraft.resources.Identifier.withDefaultNamespace("gray_wool")).defaultBlockState();
			check("gray wool", Mithril.worth(wool, false) + " " + Mithril.worth(wool, true), "1 0");
			Powder.testArea = "Area: Crystal Hollows";
			Powder.resetForTests();
			GlassConfig.get().powderEvent = 0;
			GlassConfig.get().powderBuff = 71;
			Mithril.relearn();
		});
		server.runCommand("fill -4 -60 5 4 -57 5 air");
		server.runCommand("setblock 0 -60 20 air");
		ctx.waitTicks(5);
	}

	private static void levelUp(TestSingleplayerContext world, String pitch) {
		world.getServer().runCommand("playsound minecraft:entity.player.levelup master @a 0.5 -59 0.5 1 " + pitch);
	}

	/** Hypixel's level up sound is swapped for ours when a chest spawns, and only then. */
	private static void spawnSound(ClientGameTestContext ctx, TestSingleplayerContext world) {
		String found = "§aYou uncovered a treasure chest!";
		int[][] want = {{1, 1, 0}, {1, 1, 0}, {0, 0, 1}, {0, 0, 0}, {0, 0, 0}, {0, 1, 0}};
		String[] what = {"sound, then message", "message, then sound", "level up without a chest", "other pitch", "Hypixel's", "silent"};
		for (int i = 0; i < want.length; i++) {
			int mode = i == 4 ? 1 : i == 5 ? 2 : 0;
			ctx.runOnClient(mc -> GlassConfig.get().chestSpawnSound = mode);
			ctx.waitTicks(15);
			String[] a = ctx.computeOnClient(mc -> Powder.spawnStats()).split("/");
			if (i == 1) say(world, found);
			levelUp(world, i == 3 ? "1.3" : "1");
			if (i == 0 || i >= 4) say(world, found);
			world.getConnection().waitForClientboundPackets();
			ctx.waitTicks(15);
			String[] b = ctx.computeOnClient(mc -> Powder.spawnStats()).split("/");
			StringBuilder got = new StringBuilder(), exp = new StringBuilder();
			for (int k = 0; k < 3; k++) {
				got.append(Integer.parseInt(b[k]) - Integer.parseInt(a[k])).append(' ');
				exp.append(want[i][k]).append(' ');
			}
			check("spawn: " + what[i], got, exp);
		}
		ctx.runOnClient(mc -> GlassConfig.get().chestSpawnSound = 0);
	}

	/** Highlights hide while powder mining (also with the combo off), and come back. The combo is silent. */
	private static void noHighlights(ClientGameTestContext ctx, TestSingleplayerContext world) {
		world.getServer().runCommand("tp @a 0.5 -60 0.5 0 10");
		world.getServer().runCommand("fill -1 -60 5 1 -59 5 minecraft:red_stained_glass");
		world.getConnection().waitForClientboundPackets();
		var stone = net.minecraft.world.level.block.Blocks.STONE.defaultBlockState();
		for (boolean combo : new boolean[] {true, false}) {
			ctx.runOnClient(mc -> {
				GlassConfig.get().powderCombo = combo;
				GlassConfig.get().powderNoHighlights = true;
				PowderCombo.stopMiningNow();
				PowderCombo.clear();
				PristineFx.previewSound(1);
				int before = PristineFx.queuedSounds();
				for (int i = 0; i < 19; i++) PowderCombo.onBroken(new BlockPos(i, 0, 0), stone);
				check("19 blocks", PowderCombo.hidesHighlights(), false);
				for (int i = 19; i < 1000; i++) PowderCombo.onBroken(new BlockPos(i, 0, 0), stone);
				check("mining hides, combo " + combo, PowderCombo.hidesHighlights() + " " + PowderCombo.combo(), "true " + (combo ? 1000 : 0));
				check("combo is silent", PristineFx.queuedSounds() - before, 0);
				GlassConfig.get().powderNoHighlights = false;
				check("setting off", PowderCombo.hidesHighlights(), false);
				GlassConfig.get().powderNoHighlights = true;
			});
			ctx.waitTicks(25);
			if (combo) ctx.takeScreenshot("v101-nohl-mining");
			ctx.runOnClient(mc -> PowderCombo.stopMiningNow());
			ctx.waitTicks(3);
			if (combo) ctx.takeScreenshot("v101-nohl-stopped");
		}
		ctx.runOnClient(mc -> {
			GlassConfig.get().powderCombo = true;
			GlassConfig.get().powderNoHighlights = false;
			PowderCombo.clear();
		});
		world.getServer().runCommand("fill -1 -60 5 1 -59 5 air");
		ctx.waitTicks(3);
	}

	/** Two chests opened in the same tick, as seen on Hypixel: the first one clicked is the first one opened. */
	private static void twoAtOnce(ClientGameTestContext ctx, TestSingleplayerContext world) {
		BlockPos a = new BlockPos(-2, -60, 16), b = new BlockPos(3, -60, 16);
		var server = world.getServer();
		server.runCommand("setblock -2 -60 16 chest[facing=north]");
		server.runCommand("setblock 3 -60 16 chest[facing=north]");
		say(world, "§aYou uncovered a treasure chest!", "§aYou uncovered a treasure chest!");
		world.getConnection().waitForClientboundPackets();
		ctx.waitTicks(5);
		ctx.runOnClient(mc -> {
			Powder.onClick(b);
			Powder.onClick(a);
			String bar = "▬".repeat(64);
			for (String l : new String[] {bar, "  CHEST LOCKPICKED ", "", "  REWARDS", "     Rough Sapphire Gemstone x40",
					"    Gemstone Powder x204", bar, bar, "  CHEST LOCKPICKED "}) Powder.onChat(Component.literal(l));
			check("first of two", Powder.lastPos() + " " + Powder.lastChest().powder(), b + " 204");
			for (String l : new String[] {"", "  REWARDS", "     Rough Sapphire Gemstone x8", "    Gold Essence x3",
					"    Gemstone Powder x249", bar}) Powder.onChat(Component.literal(l));
		});
		ctx.waitTicks(6);
		check("second of two", ctx.computeOnClient(mc -> Powder.lastPos() + " " + Powder.lastChest().powder()), a + " 249");
		check("both hidden", ctx.computeOnClient(mc -> Powder.isHidden(a) && Powder.isHidden(b)), true);
		ctx.takeScreenshot("v101-burst-two");
		ctx.waitTicks(90);
		server.runCommand("fill -2 -60 16 3 -60 16 air");
		ctx.waitTicks(3);
	}

	/** The break sound follows the gemstone, not the glass sound. Sounds are sent by the server, like Hypixel does. */
	private static void gemSound(ClientGameTestContext ctx, TestSingleplayerContext world) {
		var server = world.getServer();
		ctx.runOnClient(mc -> {
			GlassConfig.get().funBreakSound = true;
			GlassConfig.get().muteGlassBreak = false;
			GlassConfig.get().funSoundProfile = 4; // Bricks plays a "block.*.break" itself: must not loop
		});
		server.runCommand("tp @a 0.5 -60 0.5 0 0");
		server.runCommand("setblock 1 -60 3 minecraft:magenta_stained_glass");
		server.runCommand("setblock 2 -60 3 minecraft:red_stained_glass_pane");
		server.runCommand("setblock 3 -60 3 minecraft:stone");
		server.runCommand("setblock -1 -60 3 minecraft:glass");
		world.getConnection().waitForClientboundPackets();
		ctx.waitTicks(5);
		sound(ctx, world, "plain glass", "block.glass.break", "-0.5 -59.5 3.5", 0);
		sound(ctx, world, "stone next to it", "block.stone.break", "3.5 -59.5 3.5", 0);
		sound(ctx, world, "gem hit, not broken", "block.glass.hit", "1.5 -59.5 3.5", 0);
		sound(ctx, world, "gem, sound first", "block.glass.break", "1.5 -59.5 3.5", 1);
		sound(ctx, world, "gem, another sound", "block.stone.break", "2.5 -59.5 3.5", 1);
		server.runCommand("setblock 1 -60 3 air");
		sound(ctx, world, "gem, sound after", "block.glass.break", "1.5 -59.5 3.5", 1);
		int before = ctx.computeOnClient(mc -> PristineFx.replacedBreakSounds());
		server.runCommand("setblock 2 -60 3 air destroy");
		world.getConnection().waitForClientboundPackets();
		ctx.waitTicks(4);
		check("gem really broken", ctx.computeOnClient(mc -> PristineFx.replacedBreakSounds()) - before, 1);
		ctx.waitTicks(25);
		sound(ctx, world, "gone for a while", "block.glass.break", "1.5 -59.5 3.5", 0);
		check("gem sounds noted", ctx.computeOnClient(mc -> PristineFx.gemSounds()),
				"[minecraft:block.glass.break, minecraft:block.stone.break]");
		// What Hypixel really sends (recorded there): amethyst, twice, in the block you stand in.
		String amethyst = "block.amethyst_block.break", feet = "0.5 -59.5 0.5";
		ctx.waitTicks(45);
		sound(ctx, world, "amethyst, not mining", amethyst, feet, 0);
		server.runCommand("setblock 1 -60 3 minecraft:light_blue_stained_glass");
		server.runCommand("gamemode survival @a");
		server.runCommand("tp @a 0.5 -60 0.5 -18.4 19.5");
		world.getConnection().waitForClientboundPackets();
		ctx.waitTicks(3);
		ctx.getInput().holdKey(o -> o.keyAttack);
		ctx.waitTicks(3);
		ctx.getInput().releaseKey(o -> o.keyAttack);
		sound(ctx, world, "amethyst while hitting a gem", amethyst, feet, 1);
		sound(ctx, world, "someone else's amethyst", amethyst, "0.5 -59.5 6.5", 0);
		int pair = ctx.computeOnClient(mc -> PristineFx.replacedBreakSounds());
		for (int i = 0; i < 2; i++) server.runCommand("playsound minecraft:" + amethyst + " player @a " + feet + " 1 0.5");
		world.getConnection().waitForClientboundPackets();
		ctx.waitTicks(4);
		check("sent twice, played once", ctx.computeOnClient(mc -> PristineFx.replacedBreakSounds()) - pair, 1);
		ctx.waitTicks(45);
		sound(ctx, world, "stopped mining", amethyst, feet, 0);
		server.runCommand("gamemode creative @a");
		world.getConnection().waitForClientboundPackets();
		ctx.waitTicks(3);
		breakBlock(ctx, new BlockPos(1, -60, 3));
		sound(ctx, world, "amethyst after the break", amethyst, feet, 1);
		server.runCommand("tp @a 0.5 -60 0.5 0 0");
		server.runCommand("fill -1 -60 3 3 -60 3 air");
		ctx.waitTicks(3);
	}

	private static void sound(ClientGameTestContext ctx, TestSingleplayerContext world, String what, String id, String at, int want) {
		int before = ctx.computeOnClient(mc -> PristineFx.replacedBreakSounds());
		world.getServer().runCommand("playsound minecraft:" + id + " block @a " + at + " 1 0.79");
		world.getConnection().waitForClientboundPackets();
		ctx.waitTicks(4);
		check(what, ctx.computeOnClient(mc -> PristineFx.replacedBreakSounds()) - before, want);
	}

	private static void breakBlock(ClientGameTestContext ctx, BlockPos pos) {
		ctx.runOnClient(mc -> mc.gameMode.startDestroyBlock(pos, Direction.UP));
		ctx.waitTicks(6); // creative mode waits 5 ticks between blocks
	}
}