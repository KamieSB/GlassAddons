package dev.glassaddons.test;

import dev.glassaddons.client.GlassAddonsClient;
import dev.glassaddons.client.GlassConfig;
import dev.glassaddons.client.GlassConfigScreen;
import dev.glassaddons.client.GlassTracker;
import dev.glassaddons.client.PathFinder;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Fixed SkyBlock block list, no block adding. */
public class GlassAddonsClientTest implements FabricClientGameTest {
	private static final Logger LOG = LoggerFactory.getLogger("glassaddons-test");

	/** Defaults, but small veins and Umber / Tungsten / all gemstones are highlighted too (what the tests build). */
	static void testSettings() {
		GlassConfig cfg = GlassConfig.get();
		cfg.resetToDefaults();
		cfg.minVeinSize = 1;
		cfg.nearestVeins = 5;
		for (GlassConfig.BlockEntry e : cfg.blocks)
			e.enabled = java.util.Set.of("Gemstones", "Umber", "Tungsten").contains(GlassConfig.groupOf(e.id));
		GlassAddonsClient.onBlockListChanged();
	}

	/** The config file a new player gets: the shipped look, no settings from other builds, nobody's stats. */
	static void freshInstall(ClientGameTestContext ctx) {
		String problems = ctx.computeOnClient(mc -> {
			StringBuilder sb = new StringBuilder();
			String json;
			try {
				json = java.nio.file.Files.readString(net.fabricmc.loader.api.FabricLoader.getInstance().getConfigDir().resolve("glassaddons.json"));
			} catch (java.io.IOException e) {
				return "no config file";
			}
			var o = com.google.gson.JsonParser.parseString(json).getAsJsonObject();
			for (String key : o.keySet())
				if (key.toLowerCase().matches(".*(corpse|chatimage|shaftmob|hitbox).*")) sb.append("has " + key + ";");
			String[][] want = {{"fillOpacity", "10"}, {"outlineOpacity", "40"}, {"fade", "false"}, {"nearestVeins", "10"},
				{"minVeinSize", "8"}, {"funLook", "3"}, {"funCoinStyle", "1"}, {"funSoundProfile", "4"}, {"funVolume", "100"},
				{"procPitchMode", "1"}, {"comboMeterStyle", "1"}, {"comboTextSize", "180"}, {"styleScale", "0.9"},
				{"comboBest", "0"}, {"gemBreaks", "0"}, {"procCoins", "0"}, {"styleBest", "0"}, {"pristineBase", "0"},
				{"styleHistory", "[]"}, {"styleLearned", "{}"}, {"pathTarget", "0"}, {"mineshaftMessage", "false"}};
			for (String[] w : want)
				if (!o.has(w[0]) || !o.get(w[0]).toString().equals(w[1])) sb.append(w[0] + "=" + o.get(w[0]) + ";");
			return sb.toString();
		});
		if (!problems.isEmpty()) throw new AssertionError("fresh install: " + problems);
		LOG.info("fresh install config ok");
		ctx.setScreen(() -> new dev.glassaddons.client.TrackerEditScreen(null));
		ctx.waitTicks(5);
		ctx.takeScreenshot("glassaddons-fresh-hud");
		ctx.setScreen(() -> null);
	}

	/**
	 * Stutter check: a 128x128x10 area with a random mix of cobblestone / terracotta / clay / stone (like SkyBlock
	 * mining areas, lots of small separate patches), then time what runs on the game thread.
	 */
	static void perfTest(ClientGameTestContext ctx, TestSingleplayerContext world) {
		ctx.runOnClient(mc -> testSettings());
		world.getServer().runOnServer(server -> {
			var level = server.overworld();
			java.util.Random rnd = new java.util.Random(7);
			net.minecraft.world.level.block.state.BlockState[] mix = {
				net.minecraft.world.level.block.Blocks.COBBLESTONE.defaultBlockState(),
				net.minecraft.world.level.block.Blocks.TERRACOTTA.defaultBlockState(),
				net.minecraft.world.level.block.Blocks.CLAY.defaultBlockState(),
				net.minecraft.world.level.block.Blocks.STONE.defaultBlockState(),
				net.minecraft.world.level.block.Blocks.STONE.defaultBlockState(),
				net.minecraft.world.level.block.Blocks.ANDESITE.defaultBlockState()};
			for (int x = -64; x < 64; x++)
				for (int z = -64; z < 64; z++)
					for (int y = -70; y < -60; y++)
						level.setBlock(new net.minecraft.core.BlockPos(x, y, z), mix[rnd.nextInt(mix.length)], 2);
		});
		world.getServer().runCommand("tp @a 0 -59 0");
		world.getConnection().waitForClientboundPackets();
		ctx.waitTicks(40);
		world.getConnection().waitForChunksRender();
		ctx.waitTicks(40);
		String r = ctx.computeOnClient(mc -> {
			try {
				GlassTracker.rescanAll();
				long t0 = System.nanoTime();
				GlassTracker.flush();
				long t1 = System.nanoTime();
				int groups = GlassTracker.groups().size();
				long t2 = System.nanoTime();
				GlassTracker.groups();
				long t3 = System.nanoTime();
				var rebuild = GlassAddonsClient.class.getDeclaredMethod("rebuild", net.minecraft.client.Minecraft.class);
				rebuild.setAccessible(true);
				var gv = GlassAddonsClient.class.getDeclaredField("groupsVersion");
				gv.setAccessible(true);
				gv.setInt(null, -1);
				long t4 = System.nanoTime();
				rebuild.invoke(null, mc); // after a block change: game thread only snapshots, grouping runs in background
				long t5 = System.nanoTime();
				GlassAddonsClient.finishGrouping();
				long t5b = System.nanoTime();
				rebuild.invoke(null, mc); // after walking half a block: rebuild only
				long t6 = System.nanoTime();
				t5 = t5 + (t5b - t5) * 0 ; // keep t5 = change cost
				long moveNs = t6 - t5b;
				LOG.info("perf move rebuild={}ms", String.format("%.1f", moveNs / 1e6));
				var snapT0 = System.nanoTime();
				GlassTracker.snapshot();
				double snapMs = (System.nanoTime() - snapT0) / 1e6;
				var gv2 = gv.getInt(null);
				if (gv2 != GlassTracker.version()) throw new AssertionError("groups not picked up: " + gv2 + " vs " + GlassTracker.version());
				LOG.info("perf snapshot={}ms", String.format("%.1f", snapMs));
				return String.format("blocks=%d groups=%d flush=%.1fms groups=%.1fms/%.1fms rebuildAfterChange=%.1fms rebuildAfterMove=%.1fms",
						GlassTracker.blockCount(), groups, (t1 - t0) / 1e6, (t2 - t1) / 1e6, (t3 - t2) / 1e6,
						(t5 - t4) / 1e6, (t6 - t5) / 1e6);
			} catch (ReflectiveOperationException e) {
				throw new RuntimeException(e);
			}
		});
		LOG.info("perf: {}", r);
		ctx.takeScreenshot("glassaddons-perf");
		// Frame time with highlights on vs off (render thread busy time).
		for (boolean on : new boolean[] {true, false, true}) {
			ctx.runOnClient(mc -> { GlassConfig.get().enabled = on; GlassAddonsClient.setEnabled(on); });
			ctx.waitTicks(40);
			long[] frames = new long[1];
			long t = System.nanoTime();
			for (int i = 0; i < 60; i++) {
				ctx.runOnClient(mc -> frames[0]++);
				ctx.waitFor(mc -> true);
			}
			int fps = ctx.computeOnClient(mc -> net.minecraft.client.Minecraft.getInstance().getFps());
			int boxes = ctx.computeOnClient(mc -> {
				try {
					var f = GlassAddonsClient.class.getDeclaredField("boxes");
					f.setAccessible(true);
					return ((Object[]) f.get(null)).length;
				} catch (ReflectiveOperationException e) {
					return -1;
				}
			});
			LOG.info("perf frames: highlights {} fps={} boxes={}", on ? "on" : "off", fps, boxes);
		}
	}

	@Override
	public void runTest(ClientGameTestContext ctx) {
		try (TestSingleplayerContext world = ctx.worldBuilder().create()) {
			world.getConnection().waitForChunksRender();
			ctx.runOnClient(mc -> mc.options.getSoundSourceOptionInstance(net.minecraft.sounds.SoundSource.MASTER).set(0.0));
			var server = world.getServer();
			server.runCommand("time set noon");
			server.runCommand("tp @a 0 -60 0 180 0");

			if ("perf".equals(System.getenv("GLASS_TEST_ONLY"))) {
				perfTest(ctx, world);
				return;
			}
			if ("powder".equals(System.getenv("GLASS_TEST_ONLY"))) {
				PowderTest.run(ctx, world);
				return;
			}
			freshInstall(ctx);
			// The block list: only allowed SkyBlock blocks, gemstones on.
			String list = ctx.computeOnClient(mc -> {
				GlassConfig cfg = GlassConfig.get();
				cfg.resetToDefaults();
				StringBuilder sb = new StringBuilder();
				java.util.Set<String> allowed = new java.util.HashSet<>();
				for (String p : GlassConfig.ALLOWED_BLOCKS) allowed.add("minecraft:" + p);
				int on = 0;
				for (GlassConfig.BlockEntry e : cfg.blocks) {
					if (!allowed.contains(e.id)) sb.append("not allowed " + e.id + ";");
					if (e.enabled) on++;
				}
				if (cfg.blocks.size() != GlassConfig.ALLOWED_BLOCKS.length)
					sb.append("size " + cfg.blocks.size() + "!=" + GlassConfig.ALLOWED_BLOCKS.length + ";");
				for (String id : new String[] {"red_stained_glass", "white_stained_glass_pane",
						"magenta_stained_glass", "brown_stained_glass_pane"}) {
					if (cfg.blocks.stream().noneMatch(e -> e.id.equals("minecraft:" + id) && e.enabled)) sb.append(id + " not on;");
				}
				for (String id : new String[] {"terracotta", "cobblestone", "clay", "gray_wool", "polished_diorite", "diamond_ore", "diamond_block", "packed_ice"}) {
					if (cfg.blocks.stream().noneMatch(e -> e.id.equals("minecraft:" + id) && !e.enabled)) sb.append(id + " missing/on;");
				}
				if (cfg.blocks.stream().anyMatch(e -> e.id.equals("minecraft:glass") || e.id.equals("minecraft:tinted_glass")))
					sb.append("plain glass in list;");
				// Path targets saved by other builds: cleaned up.
				cfg.pathTarget = 3;
				cfg.save();
				if (cfg.pathTarget != PathFinder.VEINS) sb.append("path 3 not cleaned;");
				cfg.pathTarget = 1;
				cfg.save();
				if (cfg.pathTarget != PathFinder.OFF) sb.append("path 1 not off;");
				if (on != 24) sb.append(on + " on, not 24;");
				LOG.info("block list: {} blocks, {} on", cfg.blocks.size(), on);
				testSettings();
				return sb.toString();
			});
			if (!list.isEmpty()) throw new AssertionError("block list: " + list);

			// Only allowed + enabled blocks get highlighted.
			server.runCommand("fill -3 -60 -8 3 -56 -8 glass");
			server.runCommand("fill 5 -60 -6 5 -55 -6 red_stained_glass");
			server.runCommand("fill -6 -60 -6 -6 -57 -2 cobblestone");
			server.runCommand("fill 8 -60 -6 9 -58 -6 brown_terracotta");
			server.runCommand("fill -9 -60 -6 -9 -58 -6 gray_wool");
			server.runCommand("setblock -2 -60 -4 tinted_glass");
			world.getConnection().waitForClientboundPackets();
			ctx.waitTicks(10);
			world.getConnection().waitForChunksRender();
			String found = ctx.computeOnClient(mc -> GlassTracker.allClusters().stream()
					.map(c -> c.block().getDescriptionId().replace("block.minecraft.", "") + "=" + c.count())
					.sorted().reduce((a, b) -> a + "," + b).orElse(""));
			LOG.info("highlighted: {}", found);
			if (!found.equals("brown_terracotta=6,cobblestone=20,red_stained_glass=6"))
				throw new AssertionError("highlighted: " + found);
			String shown = ctx.computeOnClient(mc -> java.util.Arrays.toString(GlassAddonsClient.shownVeins()));
			ctx.runOnClient(mc -> GlassAddonsClient.finishGrouping());
			ctx.waitTicks(10);
			String shownLater = ctx.computeOnClient(mc -> java.util.Arrays.stream(GlassAddonsClient.shownVeins())
					.mapToObj(c -> String.format("%06X", c)).sorted().reduce((a, b) -> a + "," + b).orElse(""));
			LOG.info("shown veins: {} -> {}", shown, shownLater);
			if (shownLater.split(",").length != 3) throw new AssertionError("shown veins: " + shownLater);
			ctx.takeScreenshot("glassaddons-world");

			ctx.setScreen(() -> new GlassConfigScreen(null));
			ctx.waitTicks(3);
			ctx.clickScreenButton("Blocks");
			ctx.waitTicks(3);
			ctx.takeScreenshot("glassaddons-menu-blocks");
			String groups = ctx.computeOnClient(mc -> {
				GlassConfigScreen s = (GlassConfigScreen) mc.gui.screen();
				GlassConfig cfg = GlassConfig.get();
				StringBuilder sb = new StringBuilder();
				String headers = String.join(",", s.groupHeaders());
				if (!headers.equals("Gemstones,Mithril,Titanium,Umber,Tungsten,Glacite,Ores,Pure ores"))
					sb.append("headers=" + headers + ";");
				s.toggleGroup("Umber");
				if (cfg.blocks.stream().anyMatch(e -> GlassConfig.groupOf(e.id).equals("Umber") && e.enabled)) sb.append("umber on;");
				s.toggleGroup("Ores");
				if (cfg.blocks.stream().anyMatch(e -> GlassConfig.groupOf(e.id).equals("Ores") && !e.enabled)) sb.append("ores off;");
				s.foldGroup("Gemstones");
				return sb.toString();
			});
			ctx.waitTicks(3);
			ctx.takeScreenshot("glassaddons-menu-groups");
			ctx.runOnClient(mc -> ((GlassConfigScreen) mc.gui.screen()).foldGroup("Gemstones"));
			if (!groups.isEmpty()) throw new AssertionError("groups: " + groups);
			ctx.clickScreenButton("Path");
			ctx.waitTicks(3);
			ctx.takeScreenshot("glassaddons-menu-path");
			// Contributor name with its dog emoji, shown in the Misc menu sample.
			String dec = ctx.computeOnClient(mc -> {
				dev.glassaddons.client.ContributorCosmetics.testName("GlassDev");
				return dev.glassaddons.client.ContributorCosmetics.decorate(
						net.minecraft.network.chat.Component.literal("<GlassDev> hi")).getString();
			});
			// Hypixel sends names with legacy color codes right before them ("§bKamiu").
			String legacy = ctx.computeOnClient(mc -> dev.glassaddons.client.ContributorCosmetics.decorate(
					net.minecraft.network.chat.Component.literal("§bGlassDev")).getString());
			if (!legacy.equals("§bGlassDev")) throw new AssertionError("legacy: " + legacy);
			LOG.info("contributor: {}", dec);
			if (!dec.equals("<GlassDev\uE000> hi")) throw new AssertionError("contributor: " + dec);
			ctx.clickScreenButton("Misc");
			ctx.waitTicks(3);
			ctx.takeScreenshot("glassaddons-menu-misc");
			// No chat-picture code in this build.
			try {
				Class.forName("dev.glassaddons.client.ChatImages");
				throw new AssertionError("ChatImages still in the jar");
			} catch (ClassNotFoundException expected) {
				// good
			}
			ctx.setScreen(() -> null);
			ctx.runOnClient(mc -> testSettings());
		}
	}
}
