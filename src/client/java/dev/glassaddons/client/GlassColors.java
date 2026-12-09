package dev.glassaddons.client;

import it.unimi.dsi.fastutil.objects.Reference2IntOpenHashMap;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

/** Fast lookup of which blocks are highlighted and in what color, built from {@link GlassConfig}. */
public final class GlassColors {
	private static volatile Reference2IntOpenHashMap<Block> colors;
	private static volatile Set<Block> pathTargets;

	private GlassColors() {}

	/** Rebuild after the config's block list or colors change. */
	public static void rebuild() {
		Reference2IntOpenHashMap<Block> m = new Reference2IntOpenHashMap<>();
		Set<Block> p = Collections.newSetFromMap(new IdentityHashMap<>());
		m.defaultReturnValue(-1);
		for (GlassConfig.BlockEntry e : GlassConfig.get().blocks) {
			if (!e.enabled) continue;
			Block block = GlassConfig.resolveBlock(e.id);
			int rgb = GlassConfig.parseColor(e.color);
			if (block == null) continue;
			if (rgb == -1) rgb = GlassConfig.defaultColorFor(block);
			m.put(block, rgb);
			if (e.path) p.add(block);
		}
		pathTargets = p;
		colors = m;
	}

	/** The current color table (replaced, never changed, so another thread may keep reading it). */
	public static Reference2IntOpenHashMap<Block> colorMap() {
		return map();
	}

	/** The current path-target set (replaced, never changed). */
	public static Set<Block> pathSet() {
		map();
		return pathTargets;
	}

	/** Whether pathfinding may lead to veins of this block. */
	public static boolean isPathTarget(Block block) {
		map();
		return pathTargets.contains(block);
	}

	private static Reference2IntOpenHashMap<Block> map() {
		if (colors == null) rebuild();
		return colors;
	}

	/** @return RGB color, or -1 if the block isn't highlighted. */
	public static int colorOf(Block block) {
		return map().getInt(block);
	}

	public static boolean isTracked(BlockState state) {
		return map().containsKey(state.getBlock());
	}
}
