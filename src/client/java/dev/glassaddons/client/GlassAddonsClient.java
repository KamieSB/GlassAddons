package dev.glassaddons.client;

import com.mojang.blaze3d.platform.InputConstants;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import java.util.Comparator;
import java.util.List;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientChunkEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.fabricmc.fabric.api.event.client.player.ClientPlayerBlockBreakEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.gizmos.GizmoStyle;
import net.minecraft.gizmos.Gizmos;
import net.minecraft.gizmos.TextGizmo;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.lwjgl.glfw.GLFW;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class GlassAddonsClient implements ClientModInitializer {
	public static final Logger LOGGER = LoggerFactory.getLogger("glassaddons");

	/** While over the box cap, re-pick the closest boxes this often (ticks). */
	private static final int RESORT_INTERVAL = 20;
	/** Minimum ticks between rebuilds caused by world changes (5 ticks = 4x per second). */
	private static final int MIN_REBUILD_INTERVAL = 5;

	private static AABB[] boxes = new AABB[0];
	/** Per box: style key without the fade level (see makeStyle). */
	private static int[] keys = new int[0];
	private static AABB[] labelBoxes = new AABB[0];
	private static String[] labelTexts = new String[0];
	private static int[] labelCounts = new int[0];
	private static final Int2ObjectOpenHashMap<GizmoStyle> STYLE_CACHE = new Int2ObjectOpenHashMap<>();
	private static int builtVersion = -1;
	private static int styleVersion;
	private static int builtStyleVersion = -1;
	private static boolean overCap;
	private static int tickCounter;
	private static int worldTicks;
	private static boolean openScreen;

	private static KeyMapping toggleKey;

	@Override
	public void onInitializeClient() {
		CustomSounds.reload();
		CustomTextures.reload();
		CustomIcons.reload();
		KeyMapping.Category category = KeyMapping.Category.register(
				Identifier.fromNamespaceAndPath("glassaddons", "main"));
		toggleKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
				"key.glassaddons.toggle", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_G, category));

		ClientChunkEvents.CHUNK_LOAD.register(GlassTracker::onChunkLoad);
		ClientChunkEvents.CHUNK_UNLOAD.register(GlassTracker::onChunkUnload);

		ClientCommandRegistrationCallback.EVENT.register((dispatcher, ctx) ->
				dispatcher.register(ClientCommands.literal("glassaddons").executes(c -> {
					// Open next tick: the chat screen is still closing right now.
					openScreen = true;
					return 1;
				})));

		ClientTickEvents.END_CLIENT_TICK.register(GlassAddonsClient::onTick);
		// Contributor names in item tooltips (e.g. Hypixel's "Visit player island" player list).
		net.fabricmc.fabric.api.client.item.v1.ItemTooltipCallback.EVENT.register((stack, context, flag, lines) -> {
			if (!ContributorCosmetics.on() || !ContributorCosmetics.anyKnown()) return;
			lines.replaceAll(ContributorCosmetics::decorate);
		});
		net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry.addLast(
				Identifier.fromNamespaceAndPath("glassaddons", "pristine_tracker"), ProcTracker::render);
		net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry.addLast(
				Identifier.fromNamespaceAndPath("glassaddons", "combo"), ComboFx::render);
		net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry.addLast(
				Identifier.fromNamespaceAndPath("glassaddons", "style"), StyleFx::render);
		net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry.addLast(
				Identifier.fromNamespaceAndPath("glassaddons", "hardstone_combo"), PowderCombo::render);
		net.fabricmc.fabric.api.event.player.AttackBlockCallback.EVENT.register((player, level, hand, pos, dir) -> {
			if (level.isClientSide()) {
				StyleFx.onAttack(pos, level.getBlockState(pos));
				PowderCombo.onTarget(pos);
				Mithril.onTarget(pos);
			}
			return net.minecraft.world.InteractionResult.PASS;
		});
		net.fabricmc.fabric.api.event.player.UseBlockCallback.EVENT.register((player, level, hand, hit) -> {
			if (level.isClientSide()) Powder.onClick(hit.getBlockPos());
			return net.minecraft.world.InteractionResult.PASS;
		});
		ClientPlayerBlockBreakEvents.AFTER.register((level, player, pos, state) -> {
			PristineFx.onBlockBroken(pos);
			StyleFx.onBroken(pos);
			PowderCombo.onBroken(pos, state);
			if (GlassConfig.get().enabled) ProcTracker.onBlockBroken(pos, state);
			onPlayerMined(pos, state);
		});
		// Contributor names in chat.
		net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents.MODIFY_GAME.register(
				(message, overlay) -> overlay ? message : ContributorCosmetics.decorate(message));
		// Signed player chat (vanilla servers) can't be modified: show our own copy instead.
		net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents.ALLOW_CHAT.register(
				(message, signed, sender, params, time) -> {
					if (!ContributorCosmetics.anyKnown()) return true;
					Component shown = params.decorate(message);
					Component changed = ContributorCosmetics.decorate(shown);
					if (changed == shown) return true;
					Minecraft.getInstance().gui.hud.getChat().addClientSystemMessage(changed);
					return false;
				});
		net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents.GAME.register((message, overlay) -> {
			if (overlay) return;
			Powder.onChat(message);
			PristineFx.onMessage(message);
		});
		// Other mods may hide the chest reward messages: they still count.
		net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents.GAME_CANCELED.register((message, overlay) -> {
			if (!overlay) Powder.onChat(message);
		});
		LevelRenderEvents.END_EXTRACTION.register(ctx -> drawHighlights(ctx.levelRenderer(),
				ctx.levelState().cameraRenderState.cullFrustum, ctx.camera()));
	}

	/** Turn the whole mod on/off (G). */
	public static void setEnabled(boolean on) {
		GlassConfig.get().enabled = on;
		updateSearching();
	}

	/** Turn just the highlights on/off. */
	public static void setHighlights(boolean on) {
		GlassConfig.get().highlights = on;
		updateSearching();
		builtVersion = -1;
	}

	/** Whether the world is being searched for blocks; null = not started yet. */
	private static Boolean searching;

	/** After the mod, highlights or the path were switched: off drops every cache, on rescans the loaded chunks once. */
	private static void updateSearching() {
		boolean on = GlassConfig.get().searches();
		if (searching == null) searching = on;
		if (searching == on) return;
		searching = on;
		if (on) {
			forgetReached();
			GlassTracker.rescanAll();
		} else {
			GlassTracker.dropCaches();
			boxes = new AABB[0];
			keys = new int[0];
			labelBoxes = new AABB[0];
			labelTexts = new String[0];
			labelCounts = new int[0];
		}
		builtVersion = -1;
	}

	/** Call after any setting that changes colors / opacity / line width. */
	public static void onStyleChanged() {
		styleVersion++;
	}

	/** Call after blocks were added, removed, enabled or disabled. */
	public static void onBlockListChanged() {
		GlassColors.rebuild();
		GlassTracker.rescanAll();
		styleVersion++;
	}

	/** Number of fade steps between full strength and invisible. */
	private static final int FADE_STEPS = 8;
	/**
	 * A group's count label is hidden beyond SMALL_LABEL_RANGE * sqrt(blocks): 1 block -> 16,
	 * 9 blocks -> 48, 100 blocks -> 160. Keeps far-away small clusters from cluttering the screen.
	 */
	private static final double SMALL_LABEL_RANGE = 16;
	/** Count labels further than this (blocks) are skipped when fading is off. */
	private static final double LABEL_DISTANCE = 96;

	/**
	 * Fade level for something at the given squared distance: FADE_STEPS = full strength,
	 * 1 = faintest, 0 = too far, don't draw.
	 */
	private static int fadeLevel(GlassConfig cfg, double distSq) {
		if (!cfg.fade) return FADE_STEPS;
		double start = cfg.fadeStart, end = Math.max(cfg.fadeEnd, cfg.fadeStart + 8);
		if (distSq <= start * start) return FADE_STEPS;
		if (distSq >= end * end) return 0;
		double f = 1.0 - (Math.sqrt(distSq) - start) / (end - start);
		return Math.max(1, (int) Math.ceil(f * FADE_STEPS));
	}

	private static GizmoStyle styleFor(int key, int level) {
		return STYLE_CACHE.computeIfAbsent(key | (level << 27), GlassAddonsClient::makeStyle);
	}

	private static void drawHighlights(net.minecraft.client.renderer.LevelRenderer levelRenderer, Frustum frustum,
			net.minecraft.client.Camera camera) {
		GlassConfig cfg = GlassConfig.get();
		// Turned off (G): only effects tested from the menu.
		if (camera == null || !cfg.enabled && !PristineFx.hasActive() && !Mithril.hasActive()) return;
		boolean noHighlights = PowderCombo.hidesHighlights(), hide = noHighlights || !cfg.highlights;
		boolean path = !noHighlights && PathFinder.pathLength() > 0;
		boolean fun = PristineFx.hasActive(), mithril = Mithril.hasActive();
		if ((hide || boxes.length == 0 && labelBoxes.length == 0) && !path && !fun && !mithril) return;
		boolean cull = cfg.onlyInView && frustum != null;
		Vec3 cam = camera.position();
		AABB[] b = boxes;
		int[] k = keys;
		try (Gizmos.TemporaryCollection ignored = levelRenderer.collectPerFrameRenderThreadGizmos()) {
			for (int i = 0; i < b.length && !hide; i++) {
				// Distance to the nearest point of the box, so a big wall you stand next to stays solid.
				int level = fadeLevel(cfg, b[i].distanceToSqr(cam));
				if (level == 0) continue;
				if (cull && !frustum.isVisible(b[i])) continue;
				GizmoStyle style = styleFor(k[i], level);
				if (style != null) Gizmos.cuboid(b[i], style).setAlwaysOnTop();
			}
			if (cfg.showCounts && !hide) drawLabels(cfg, frustum, cull, camera);
			if (path) PathFinder.draw();
			if (fun) PristineFx.draw(camera);
			if (mithril) Mithril.draw(camera);
		}
	}

	private static void drawLabels(GlassConfig cfg, Frustum frustum, boolean cull, net.minecraft.client.Camera camera) {
		AABB[] lb = labelBoxes;
		String[] lt = labelTexts;
		int[] lc = labelCounts;
		Vec3 cam = camera.position();
		org.joml.Vector3fc up = camera.upVector();
		for (int i = 0; i < lb.length; i++) {
			Vec3 center = lb[i].getCenter();
			double distSq = center.distanceToSqr(cam);
			int level = fadeLevel(cfg, distSq);
			if (level == 0 || (!cfg.fade && distSq > LABEL_DISTANCE * LABEL_DISTANCE)) continue;
			double sizeRange = SMALL_LABEL_RANGE * Math.sqrt(lc[i]);
			if (distSq > sizeRange * sizeRange) continue;
			if (cull && !frustum.isVisible(lb[i])) continue;
			double dist = Math.sqrt(distSq);
			// Grow the text with distance so it stays about the same size on screen.
			float scale = TextGizmo.Style.DEFAULT_SCALE * (float) Math.max(0.6, dist / 5.0);
			// Text is drawn hanging down from its anchor (digits are ~7 font pixels tall, 1 px = scale/16 blocks),
			// so lift the anchor by half the text height along the camera's up axis to center it in the block.
			double lift = 3.5 * scale / 16.0;
			Vec3 pos = center.add(up.x() * lift, up.y() * lift, up.z() * lift);
			int alpha = Math.max(16, 255 * level / FADE_STEPS);
			Gizmos.billboardText(lt[i], pos,
					TextGizmo.Style.forColorAndCentered((alpha << 24) | 0xFFFFFF).withScale(scale)).setAlwaysOnTop();
		}
	}
	private static void onTick(Minecraft mc) {
		if (openScreen) {
			openScreen = false;
			mc.gui.setScreen(new GlassConfigScreen(mc.gui.screen()));
		}

		if (mc.level != reachedLevel) {
			reachedLevel = mc.level;
			forgetReached();
		}
		if (mc.level == null) {
			GlassTracker.clear();
			PathFinder.clear();
			pathCandidates = List.of();
			boxes = new AABB[0];
			keys = new int[0];
			labelBoxes = new AABB[0];
			labelTexts = new String[0];
			labelCounts = new int[0];
			builtVersion = -1;
			return;
		}

		while (toggleKey.consumeClick()) {
			GlassConfig cfg = GlassConfig.get();
			setEnabled(!cfg.enabled);
			cfg.save();
			if (mc.player != null) {
				mc.player.sendOverlayMessage(Component.literal("Glass Addons: "
						+ (!cfg.enabled ? "OFF" : cfg.highlights ? "ON (" + GlassTracker.blockCount() + " blocks)" : "ON (highlights off)")));
			}
		}

		updateSearching();
		MineshaftMessage.tick(mc);
		ContributorCosmetics.tick(mc);

		// Turned off (G): nothing is shown, played or counted. Powder only keeps up with where you are and your buffs.
		if (!GlassConfig.get().enabled) {
			PathFinder.clear();
			PristineFx.clearProcs();
			ComboFx.clear();
			StyleFx.clear();
			PristineFx.tick(mc);
			Powder.tick(mc);
			PowderCombo.tick(mc);
			Mithril.tick(mc);
			return;
		}
		PristineFx.tick(mc);
		ProcTracker.tick();
		ComboFx.tick();
		StyleFx.tick(mc);
		Powder.tick(mc);
		PowderCombo.tick(mc);
		Mithril.tick(mc);
		if (!GlassConfig.get().searches()) {
			PathFinder.clear();
			return;
		}

		tickCounter++;
		worldTicks++;
		// World changes (chunks loading, blocks placed) are batched: regroup at most every
		// MIN_REBUILD_INTERVAL ticks instead of every tick, so flying through new chunks doesn't stutter.
		boolean worldChanged = worldTicks >= MIN_REBUILD_INTERVAL;
		if (worldChanged) {
			worldTicks = 0;
			GlassTracker.flush();
		}
		boolean regrouped = collectGroups();
		if (regrouped
				|| (worldChanged && GlassTracker.version() != builtVersion)
				|| styleVersion != builtStyleVersion
					|| (overCap && tickCounter >= RESORT_INTERVAL)
				|| movedForHideNear(mc)) {
			tickCounter = 0;
			rebuild(mc);
		}
		PathFinder.tick(mc);
	}

	/** Veins pathfinding may lead to: not yet mined from, and with at least one block type that has path on. */
	private static List<GlassTracker.Group> pathCandidates = List.of();

	/** The nearest block of the nearest vein pathfinding may lead to, or null. */
	public static PathFinder.Goal nearestPathVein(Vec3 eye) {
		AABB bestBox = null;
		int bestRgb = 0;
		double bestD = Double.MAX_VALUE;
		for (GlassTracker.Group g : pathCandidates) {
			for (AABB b : g.boxes()) {
				double d = b.distanceToSqr(eye);
				if (d < bestD) { bestD = d; bestBox = b; bestRgb = g.rgb(); }
			}
		}
		if (bestBox == null) return null;
		// The single block of that box closest to you.
		int x = (int) Math.floor(Math.clamp(eye.x, bestBox.minX, bestBox.maxX - 1e-4));
		int y = (int) Math.floor(Math.clamp(eye.y, bestBox.minY, bestBox.maxY - 1e-4));
		int z = (int) Math.floor(Math.clamp(eye.z, bestBox.minZ, bestBox.maxZ - 1e-4));
		return new PathFinder.Goal(bestBox.intersect(new AABB(x, y, z, x + 1, y + 1, z + 1)), bestRgb);
	}

	/** Eye position at the last rebuild, for the "hide nearby" cutout. */
	private static Vec3 lastRebuildEye;
	/** Groups are cached so moving around (hide-nearby cutout) doesn't redo the flood fill. */
	private static List<GlassTracker.Group> cachedGroups = List.of();
	private static int groupsVersion = -1;
	private static int groupsStyleVersion = -1;
	/** Grouping runs here, off the game thread (it can take 50 ms with lots of common blocks highlighted). */
	private static final java.util.concurrent.ExecutorService GROUPER = java.util.concurrent.Executors.newSingleThreadExecutor(r -> {
		Thread t = new Thread(r, "Glass Addons grouping");
		t.setDaemon(true);
		return t;
	});
	private static java.util.concurrent.Future<List<GlassTracker.Group>> groupJob;
	private static int groupJobVersion, groupJobStyle;

	/** Takes finished groups from the background thread. Returns true if new groups arrived. */
	private static boolean collectGroups() {
		if (groupJob == null || !groupJob.isDone()) return false;
		List<GlassTracker.Group> result;
		try {
			result = groupJob.get();
		} catch (Exception e) {
			LOGGER.warn("Grouping failed", e);
			groupJob = null;
			return false;
		}
		groupJob = null;
		cachedGroups = result;
		groupsVersion = groupJobVersion;
		groupsStyleVersion = groupJobStyle;
		// Carry "reached" over to the regrouped veins (e.g. a vein you're mining keeps being hidden).
		groupReached = new boolean[cachedGroups.size()];
		for (int i = 0; i < groupReached.length; i++) {
			for (long p : cachedGroups.get(i).cells()) {
				if (REACHED.contains(p)) { groupReached[i] = true; break; }
			}
		}
		return true;
	}

	/** Test hook: wait for any grouping in progress (and pick it up). */
	public static void finishGrouping() {
		if (groupJob == null) return;
		try {
			groupJob.get();
		} catch (Exception ignored) {
			// collectGroups logs it
		}
		collectGroups();
	}

	/** Blocks of every vein you've mined from ("Hide mined veins"); cleared on world change or G off/on. */
	private static final it.unimi.dsi.fastutil.longs.LongOpenHashSet REACHED = new it.unimi.dsi.fastutil.longs.LongOpenHashSet();
	/** Per cached group: already reached? */
	private static boolean[] groupReached = new boolean[0];
	private static net.minecraft.client.multiplayer.ClientLevel reachedLevel;
	/** Colors of the veins currently highlighted (after proximity filtering). */
	private static int[] shownVeins = new int[0];

	public static int[] shownVeins() {
		return shownVeins.clone();
	}

	/**
	 * You mined a block: if it belonged to a highlighted vein, that whole vein counts as reached and
	 * stops being highlighted (the rest of it stays hidden while you keep mining it).
	 */
	private static void onPlayerMined(BlockPos pos, BlockState state) {
		GlassConfig cfg = GlassConfig.get();
		if (!cfg.enabled || !cfg.hideReached || !GlassColors.isTracked(state)) return;
		long p = pos.asLong();
		for (int i = 0; i < cachedGroups.size(); i++) {
			long[] cells = cachedGroups.get(i).cells();
			for (long c : cells) {
				if (c == p) {
					for (long q : cells) REACHED.add(q);
					groupReached[i] = true;
					styleVersion++; // rebuild right away
					return;
				}
			}
		}
	}

	/** Forget which veins were reached (so they get highlighted again). */
	public static void forgetReached() {
		REACHED.clear();
		groupsVersion = -1;
	}

	private static double distSqToGroup(GlassTracker.Group g, Vec3 eye) {
		double best = Double.MAX_VALUE;
		for (AABB b : g.boxes()) best = Math.min(best, b.distanceToSqr(eye));
		return best;
	}

	/** With "hide nearby" / proximity settings on, re-check once you've moved half a block. */
	private static boolean movedForHideNear(Minecraft mc) {
		GlassConfig cfg = GlassConfig.get();
		if ((cfg.hideNear <= 0 && cfg.nearestVeins <= 0) || mc.player == null) return false;
		Vec3 eye = mc.player.getEyePosition();
		return lastRebuildEye == null || eye.distanceToSqr(lastRebuildEye) > 0.25;
	}

	/** Adds the box, or, if it reaches into the hidden zone around the player, only its block-sized pieces outside it. */
	private static void addOutsideHiddenZone(java.util.List<AABB> out, AABB box, Vec3 eye, double r2) {
		if (eye == null || box.distanceToSqr(eye) >= r2) {
			out.add(box);
			return;
		}
		int x0 = (int) Math.floor(box.minX), x1 = (int) Math.ceil(box.maxX);
		int y0 = (int) Math.floor(box.minY), y1 = (int) Math.ceil(box.maxY);
		int z0 = (int) Math.floor(box.minZ), z1 = (int) Math.ceil(box.maxZ);
		for (int x = x0; x < x1; x++) {
			for (int y = y0; y < y1; y++) {
				for (int z = z0; z < z1; z++) {
					// Every block in a cluster has the same shape, so cutting the cluster at block
					// boundaries gives back exactly that block's outline.
					AABB piece = box.intersect(new AABB(x, y, z, x + 1, y + 1, z + 1));
					if (piece.distanceToSqr(eye) >= r2) out.add(piece);
				}
			}
		}
	}

	private static void rebuild(Minecraft mc) {
		GlassConfig cfg = GlassConfig.get();
		builtVersion = GlassTracker.version();
		if (builtStyleVersion != styleVersion) {
			STYLE_CACHE.clear();
			builtStyleVersion = styleVersion;
		}

		if ((groupsVersion != GlassTracker.version() || groupsStyleVersion != styleVersion) && groupJob == null) {
			// Regroup in the background; until it's done the previous groups stay on screen.
			GlassTracker.Snapshot snap = GlassTracker.snapshot();
			groupJobVersion = snap.version();
			groupJobStyle = styleVersion;
			groupJob = GROUPER.submit(() -> GlassTracker.groups(snap));
		}
		Vec3 eye = mc.player != null ? mc.player.getEyePosition() : null;
		lastRebuildEye = eye;

		// --- Proximity: drop reached veins, keep only the nearest N ---
		List<GlassTracker.Group> groups = new java.util.ArrayList<>(cachedGroups.size());
		List<GlassTracker.Group> candidates = new java.util.ArrayList<>();
		it.unimi.dsi.fastutil.doubles.DoubleArrayList dists = new it.unimi.dsi.fastutil.doubles.DoubleArrayList();
		for (int i = 0; i < cachedGroups.size(); i++) {
			GlassTracker.Group g = cachedGroups.get(i);
			// Small veins are skipped entirely, so they don't use up the "nearest veins" slots.
			if (g.count() < cfg.minVeinSize) continue;
			if (g.pathTarget() && !groupReached[i] && g.rgb() != -1) candidates.add(g);
			if (cfg.hideReached && groupReached[i]) continue;
			// Only needed to pick the nearest veins.
			double d = eye != null && cfg.nearestVeins > 0 ? distSqToGroup(g, eye) : 0;
			groups.add(g);
			dists.add(d);
		}
		pathCandidates = candidates;
		if (cfg.nearestVeins > 0 && groups.size() > cfg.nearestVeins && eye != null) {
			Integer[] order = new Integer[groups.size()];
			for (int i = 0; i < order.length; i++) order[i] = i;
			java.util.Arrays.sort(order, Comparator.comparingDouble(dists::getDouble));
			List<GlassTracker.Group> nearest = new java.util.ArrayList<>(cfg.nearestVeins);
			for (int i = 0; i < cfg.nearestVeins; i++) nearest.add(groups.get(order[i]));
			groups = nearest;
		}
		int[] rgbs = new int[groups.size()];
		for (int i = 0; i < rgbs.length; i++) rgbs[i] = groups.get(i).rgb();
		shownVeins = rgbs;
		double hide = cfg.hideNear;
		double hide2 = hide > 0 ? hide * hide : -1;
		List<AABB> pieces = new java.util.ArrayList<>();
		record Item(AABB box, int key) {}
		List<Item> items = new java.util.ArrayList<>();
		List<AABB> newLabelBoxes = new java.util.ArrayList<>(groups.size());
		List<String> newLabelTexts = new java.util.ArrayList<>(groups.size());
		it.unimi.dsi.fastutil.ints.IntArrayList newLabelCounts = new it.unimi.dsi.fastutil.ints.IntArrayList(groups.size());
		for (GlassTracker.Group g : groups) {
			if (g.rgb() == -1) continue;
			int shade = cfg.shadeBySize ? sizeBucket(g.count()) : 0;
			int key = (shade << 24) | g.rgb();
			if (styleFor(key, FADE_STEPS) == null) continue; // both opacities at 0
			for (AABB box : g.boxes()) {
				if (hide2 < 0) {
					items.add(new Item(box, key));
				} else {
					pieces.clear();
					addOutsideHiddenZone(pieces, box, eye, hide2);
					for (AABB p : pieces) items.add(new Item(p, key));
				}
			}
			if (hide2 >= 0 && eye != null && g.labelCell().distanceToSqr(eye) < hide2) continue;
			newLabelBoxes.add(g.labelCell());
			newLabelTexts.add(Integer.toString(g.count()));
			newLabelCounts.add(g.count());
		}

		overCap = items.size() > cfg.maxBoxes;
		if (overCap && eye != null) {
			// Keep the nearest maxBoxes: each distance worked out once, then sort indexes by it.
			int n = items.size();
			double[] dist = new double[n];
			int[] order = new int[n];
			for (int i = 0; i < n; i++) {
				dist[i] = items.get(i).box().distanceToSqr(eye);
				order[i] = i;
			}
			it.unimi.dsi.fastutil.ints.IntArrays.quickSort(order, (a, b) -> Double.compare(dist[a], dist[b]));
			List<Item> nearest = new java.util.ArrayList<>(cfg.maxBoxes);
			for (int i = 0; i < cfg.maxBoxes; i++) nearest.add(items.get(order[i]));
			items = nearest;
		}

		AABB[] newBoxes = new AABB[items.size()];
		int[] newKeys = new int[items.size()];
		for (int i = 0; i < newBoxes.length; i++) {
			newBoxes[i] = items.get(i).box();
			newKeys[i] = items.get(i).key();
		}
		boxes = newBoxes;
		keys = newKeys;
		labelBoxes = newLabelBoxes.toArray(new AABB[0]);
		labelTexts = newLabelTexts.toArray(new String[0]);
		labelCounts = newLabelCounts.toIntArray();
	}
	/** 0 for a single block, up to 7 for 128+ blocks (log2 steps). */
	private static int sizeBucket(int count) {
		return Math.min(7, 31 - Integer.numberOfLeadingZeros(Math.max(1, count)));
	}

	/**
	 * key = (fade level << 27) | (size bucket << 24) | rgb. Bigger clusters are drawn in a deeper shade;
	 * farther ones (lower fade level) more transparent.
	 */
	private static GizmoStyle makeStyle(int key) {
		GlassConfig cfg = GlassConfig.get();
		int rgb = shade(key & 0xFFFFFF, 1f - ((key >>> 24) & 0x7) * 0.08f);
		int level = (key >>> 27) & 0xF;
		float fade = level == 0 ? 1f : level / (float) FADE_STEPS;
		int fillA = Math.round(cfg.fillOpacity * 255 / 100f * fade);
		int lineA = Math.round(cfg.outlineOpacity * 255 / 100f * fade);
		float width = cfg.lineWidth / 10f;
		if (fillA == 0 && lineA == 0) return null;
		if (fillA == 0) return GizmoStyle.stroke((lineA << 24) | rgb, width);
		if (lineA == 0) return GizmoStyle.fill((fillA << 24) | rgb);
		return GizmoStyle.strokeAndFill((lineA << 24) | rgb, width, (fillA << 24) | rgb);
	}

	private static int shade(int rgb, float f) {
		int r = Math.round(((rgb >> 16) & 0xFF) * f);
		int g = Math.round(((rgb >> 8) & 0xFF) * f);
		int b = Math.round((rgb & 0xFF) * f);
		return (r << 16) | (g << 8) | b;
	}
}
