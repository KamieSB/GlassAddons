package dev.glassaddons.client;

import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrays;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * Keeps a per-chunk cache of every highlighted block the client has loaded, and merges
 * touching blocks of the same type and shape into larger boxes ("clusters").
 */
public final class GlassTracker {
	/** One highlighted block: its block type and its shape's bounds inside the block (0..1). */
	public record Cell(Block block, double x0, double y0, double z0, double x1, double y1, double z1) {
		boolean spansX() { return x0 <= 0 && x1 >= 1; }
		boolean spansY() { return y0 <= 0 && y1 >= 1; }
		boolean spansZ() { return z0 <= 0 && z1 >= 1; }
	}

	/** A merged box of touching cells of the same type. */
	public record Cluster(AABB box, Block block, int count) {}

	private static final class ChunkData {
		final Long2ObjectOpenHashMap<Cell> cells = new Long2ObjectOpenHashMap<>();
		List<Cluster> clusters = List.of();
		boolean dirty = true;
	}

	private static final Long2ObjectOpenHashMap<ChunkData> CHUNKS = new Long2ObjectOpenHashMap<>();
	private static final Long2ObjectOpenHashMap<LevelChunk> LOADED = new Long2ObjectOpenHashMap<>();
	private static ClientLevel currentLevel;
	/** Bumped whenever the set of clusters changes. */
	private static int version;
	private static boolean anyDirty;
	private static boolean lastClusterSetting = true;

	private GlassTracker() {}

	public static int version() {
		return version;
	}

	private static boolean checkLevel(ClientLevel level) {
		if (level != currentLevel) {
			CHUNKS.clear();
			LOADED.clear();
			currentLevel = level;
			version++;
		}
		return level != null;
	}

	public static void clear() {
		if (currentLevel == null && CHUNKS.isEmpty() && LOADED.isEmpty()) return;
		CHUNKS.clear();
		LOADED.clear();
		currentLevel = null;
		version++;
	}

	public static void onChunkLoad(ClientLevel level, LevelChunk chunk) {
		if (!checkLevel(level)) return;
		// Always remember loaded chunks (cheap) so turning highlights back on can rescan them.
		LOADED.put(chunk.getPos().pack(), chunk);
		if (GlassConfig.get().searches()) scanChunk(level, chunk);
	}

	public static void onChunkUnload(ClientLevel level, LevelChunk chunk) {
		if (level != currentLevel) return;
		long key = chunk.getPos().pack();
		LOADED.remove(key);
		if (CHUNKS.remove(key) != null) version++;
	}

	/** Re-scan every loaded chunk, e.g. after blocks were added to / removed from the list. */
	public static void rescanAll() {
		CHUNKS.clear();
		version++;
		if (currentLevel == null || !GlassConfig.get().searches()) return;
		for (LevelChunk chunk : LOADED.values()) scanChunk(currentLevel, chunk);
		version++;
	}

	private static void scanChunk(ClientLevel level, LevelChunk chunk) {
		ChunkPos cp = chunk.getPos();
		ChunkData data = new ChunkData();
		LevelChunkSection[] sections = chunk.getSections();
		int baseX = cp.getMinBlockX();
		int baseZ = cp.getMinBlockZ();
		BlockPos.MutableBlockPos mpos = new BlockPos.MutableBlockPos();

		for (int i = 0; i < sections.length; i++) {
			LevelChunkSection section = sections[i];
			if (section == null || section.hasOnlyAir() || !section.maybeHas(GlassColors::isTracked)) continue;
			int baseY = SectionPos.sectionToBlockCoord(chunk.getSectionYFromSectionIndex(i));
			for (int y = 0; y < 16; y++) {
				for (int z = 0; z < 16; z++) {
					for (int x = 0; x < 16; x++) {
						BlockState state = section.getBlockState(x, y, z);
						if (!GlassColors.isTracked(state)) continue;
						mpos.set(baseX + x, baseY + y, baseZ + z);
						data.cells.put(mpos.asLong(), makeCell(level, mpos, state));
					}
				}
			}
		}

		long key = cp.pack();
		if (data.cells.isEmpty()) {
			if (CHUNKS.remove(key) != null) version++;
		} else {
			CHUNKS.put(key, data);
			anyDirty = true;
		}
	}

	/** Drop all cached glass data (used when highlights are turned off). Loaded-chunk list is kept. */
	public static void dropCaches() {
		CHUNKS.clear();
		anyDirty = false;
		version++;
	}

	public static void onBlockChanged(ClientLevel level, BlockPos pos, BlockState state) {
		if (!GlassConfig.get().searches()) return;
		if (!checkLevel(level)) return;
		long chunkKey = ChunkPos.pack(SectionPos.blockToSectionCoord(pos.getX()), SectionPos.blockToSectionCoord(pos.getZ()));
		long posKey = pos.asLong();
		ChunkData data = CHUNKS.get(chunkKey);

		if (!GlassColors.isTracked(state)) {
			if (data != null && data.cells.remove(posKey) != null) {
				if (data.cells.isEmpty()) {
					CHUNKS.remove(chunkKey);
					version++;
				} else {
					data.dirty = true;
					anyDirty = true;
				}
			}
			return;
		}
		if (data == null) {
			data = new ChunkData();
			CHUNKS.put(chunkKey, data);
		}
		data.cells.put(posKey, makeCell(level, pos, state));
		data.dirty = true;
		anyDirty = true;
	}

	private static Cell makeCell(ClientLevel level, BlockPos pos, BlockState state) {
		Block block = state.getBlock();
		try {
			VoxelShape shape = state.getShape(level, pos);
			if (!shape.isEmpty()) {
				AABB b = shape.bounds();
				return new Cell(block, b.minX, b.minY, b.minZ, b.maxX, b.maxY, b.maxZ);
			}
		} catch (RuntimeException ignored) {
			// fall through to a full block
		}
		return new Cell(block, 0, 0, 0, 1, 1, 1);
	}

	/** Rebuild clusters for chunks that changed. Call once per tick. */
	public static void flush() {
		boolean clusterSetting = GlassConfig.get().cluster;
		if (clusterSetting != lastClusterSetting) {
			lastClusterSetting = clusterSetting;
			for (ChunkData d : CHUNKS.values()) d.dirty = true;
			anyDirty = true;
		}
		if (!anyDirty) return;
		anyDirty = false;
		for (ChunkData d : CHUNKS.values()) {
			if (d.dirty) {
				d.clusters = clusterSetting ? buildClusters(d.cells) : singleBoxes(d.cells);
				d.dirty = false;
			}
		}
		version++;
	}

	private static List<Cluster> singleBoxes(Long2ObjectOpenHashMap<Cell> cells) {
		List<Cluster> out = new ArrayList<>(cells.size());
		for (Long2ObjectMap.Entry<Cell> e : cells.long2ObjectEntrySet()) {
			long p = e.getLongKey();
			Cell c = e.getValue();
			int x = BlockPos.getX(p), y = BlockPos.getY(p), z = BlockPos.getZ(p);
			out.add(new Cluster(new AABB(x + c.x0, y + c.y0, z + c.z0, x + c.x1, y + c.y1, z + c.z1), c.block, 1));
		}
		return out;
	}

	/**
	 * Greedy box merging: start at the lowest unvisited cell, grow along X, then Z, then Y
	 * as long as every cell in the next slice has the same block and shape. A shape can only
	 * grow along an axis it fully spans (so a pane running east-west merges east-west and up,
	 * but never sideways into a parallel pane).
	 */
	private static List<Cluster> buildClusters(Long2ObjectOpenHashMap<Cell> cells) {
		long[] keys = cells.keySet().toLongArray();
		LongArrays.quickSort(keys, (a, b) -> {
			int c = Integer.compare(BlockPos.getY(a), BlockPos.getY(b));
			if (c != 0) return c;
			c = Integer.compare(BlockPos.getZ(a), BlockPos.getZ(b));
			if (c != 0) return c;
			return Integer.compare(BlockPos.getX(a), BlockPos.getX(b));
		});
		LongOpenHashSet visited = new LongOpenHashSet(keys.length);
		List<Cluster> out = new ArrayList<>();

		for (long key : keys) {
			if (visited.contains(key)) continue;
			Cell c = cells.get(key);
			int x = BlockPos.getX(key), y = BlockPos.getY(key), z = BlockPos.getZ(key);

			int lx = 1;
			if (c.spansX()) {
				while (matches(cells, visited, c, x + lx, y, z)) lx++;
			}
			int lz = 1;
			if (c.spansZ()) {
				grow:
				while (true) {
					for (int i = 0; i < lx; i++) {
						if (!matches(cells, visited, c, x + i, y, z + lz)) break grow;
					}
					lz++;
				}
			}
			int ly = 1;
			if (c.spansY()) {
				grow:
				while (true) {
					for (int i = 0; i < lx; i++) {
						for (int k = 0; k < lz; k++) {
							if (!matches(cells, visited, c, x + i, y + ly, z + k)) break grow;
						}
					}
					ly++;
				}
			}

			for (int i = 0; i < lx; i++) {
				for (int j = 0; j < ly; j++) {
					for (int k = 0; k < lz; k++) {
						visited.add(BlockPos.asLong(x + i, y + j, z + k));
					}
				}
			}
			out.add(new Cluster(new AABB(
					x + c.x0, y + c.y0, z + c.z0,
					x + lx - 1 + c.x1, y + ly - 1 + c.y1, z + lz - 1 + c.z1), c.block, lx * ly * lz));
		}
		return out;
	}

	private static boolean matches(Long2ObjectOpenHashMap<Cell> cells, LongOpenHashSet visited, Cell c, int x, int y, int z) {
		long k = BlockPos.asLong(x, y, z);
		return !visited.contains(k) && c.equals(cells.get(k));
	}

	public static int blockCount() {
		int n = 0;
		for (ChunkData d : CHUNKS.values()) n += d.cells.size();
		return n;
	}

	public static List<Cluster> allClusters() {
		int size = 0;
		for (ChunkData d : CHUNKS.values()) size += d.clusters.size();
		List<Cluster> out = new ArrayList<>(size);
		for (ChunkData d : CHUNKS.values()) out.addAll(d.clusters);
		if (GlassConfig.get().cluster) {
			// Clusters are built per chunk; join the ones that continue across chunk borders.
			out = mergeAlong(out, true);
			out = mergeAlong(out, false);
		}
		return out;
	}

	/**
	 * A group of touching highlighted blocks that share the same color (e.g. red glass + red panes).
	 * {@code boxes} are the drawn outlines; {@code labelCell} is the block nearest the group's
	 * middle, where the count is shown.
	 */
	/** {@code pathTarget}: pathfinding may lead here (at least one of its block types has path on). */
	public record Group(int rgb, int count, List<AABB> boxes, AABB labelCell, long[] cells, boolean pathTarget) {}

	private static Cell cellAt(long pos) {
		ChunkData d = CHUNKS.get(ChunkPos.pack(
				SectionPos.blockToSectionCoord(BlockPos.getX(pos)), SectionPos.blockToSectionCoord(BlockPos.getZ(pos))));
		return d == null ? null : d.cells.get(pos);
	}

	private static AABB cellBox(long pos, Cell c) {
		int x = BlockPos.getX(pos), y = BlockPos.getY(pos), z = BlockPos.getZ(pos);
		return new AABB(x + c.x0, y + c.y0, z + c.z0, x + c.x1, y + c.y1, z + c.z1);
	}

	/**
	 * A copy of everything grouping needs (all cells, the per-chunk boxes, the color table), so groups can be
	 * worked out on another thread while the game keeps running. Copying is fast; grouping is the slow part.
	 */
	public record Snapshot(Long2ObjectOpenHashMap<Cell> cells, List<Cluster> clusters, boolean merge,
			it.unimi.dsi.fastutil.objects.Reference2IntOpenHashMap<Block> colors, java.util.Set<Block> paths, int version) {}

	public static Snapshot snapshot() {
		int n = 0;
		for (ChunkData d : CHUNKS.values()) n += d.cells.size();
		Long2ObjectOpenHashMap<Cell> all = new Long2ObjectOpenHashMap<>(n);
		List<Cluster> clusters = new ArrayList<>();
		for (ChunkData d : CHUNKS.values()) {
			all.putAll(d.cells);
			clusters.addAll(d.clusters);
		}
		return new Snapshot(all, clusters, GlassConfig.get().cluster, GlassColors.colorMap(), GlassColors.pathSet(), version);
	}

	/** Build same-color groups (flood fill over touching blocks, across chunks) and attach the drawn boxes. */
	public static List<Group> groups() {
		return groups(snapshot());
	}

	/** Same as {@link #groups()}, from a snapshot: touches nothing shared, safe on any thread. */
	public static List<Group> groups(Snapshot s) {
		Long2ObjectOpenHashMap<Cell> cells = s.cells();
		var colors = s.colors();
		it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap groupOf = new it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap();
		groupOf.defaultReturnValue(-1);
		List<int[]> meta = new ArrayList<>(); // {rgb, count}
		List<AABB> labels = new ArrayList<>();
		List<long[]> cellLists = new ArrayList<>();
		List<Boolean> pathFlags = new ArrayList<>();
		it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue queue = new it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue();
		it.unimi.dsi.fastutil.longs.LongArrayList members = new it.unimi.dsi.fastutil.longs.LongArrayList();
		// All 26 neighbors: blocks touching by a face, an edge or just a corner belong to the same group.
		int[][] dirs = new int[26][];
		int di = 0;
		for (int dx = -1; dx <= 1; dx++)
			for (int dy = -1; dy <= 1; dy++)
				for (int dz = -1; dz <= 1; dz++)
					if (dx != 0 || dy != 0 || dz != 0) dirs[di++] = new int[] {dx, dy, dz};

		{
			for (Long2ObjectMap.Entry<Cell> start : cells.long2ObjectEntrySet()) {
				long sp = start.getLongKey();
				if (groupOf.get(sp) != -1) continue;
				int rgb = colors.getInt(start.getValue().block);
				int id = meta.size();
				groupOf.put(sp, id);
				queue.enqueue(sp);
				members.clear();
				double sx = 0, sy = 0, sz = 0;
				boolean path = false;
				while (!queue.isEmpty()) {
					long p = queue.dequeueLong();
					members.add(p);
					if (!path && s.paths().contains(cells.get(p).block)) path = true;
					int x = BlockPos.getX(p), y = BlockPos.getY(p), z = BlockPos.getZ(p);
					sx += x; sy += y; sz += z;
					for (int[] dir : dirs) {
						long np = BlockPos.asLong(x + dir[0], y + dir[1], z + dir[2]);
						if (groupOf.get(np) != -1) continue;
						Cell nc = cells.get(np);
						if (nc == null || colors.getInt(nc.block) != rgb) continue;
						groupOf.put(np, id);
						queue.enqueue(np);
					}
				}
				int n = members.size();
				double cx = sx / n, cy = sy / n, cz = sz / n;
				long best = sp;
				double bestD = Double.MAX_VALUE;
				for (int i = 0; i < n; i++) {
					long p = members.getLong(i);
					double dx = BlockPos.getX(p) - cx, dy = BlockPos.getY(p) - cy, dz = BlockPos.getZ(p) - cz;
					double dd = dx * dx + dy * dy + dz * dz;
					if (dd < bestD) { bestD = dd; best = p; }
				}
				meta.add(new int[] {rgb, n});
				cellLists.add(members.toLongArray());
				pathFlags.add(path);
				labels.add(cellBox(best, cells.get(best)));
			}
		}

		List<List<AABB>> boxes = new ArrayList<>(meta.size());
		for (int i = 0; i < meta.size(); i++) boxes.add(new ArrayList<>());
		List<Cluster> merged = new ArrayList<>(s.clusters());
		if (s.merge()) {
			merged = mergeAlong(merged, true);
			merged = mergeAlong(merged, false);
		}
		for (Cluster c : merged) {
			AABB b = c.box();
			int id = groupOf.get(BlockPos.asLong(
					(int) Math.floor(b.minX + 1e-6), (int) Math.floor(b.minY + 1e-6), (int) Math.floor(b.minZ + 1e-6)));
			if (id >= 0) boxes.get(id).add(b);
		}

		List<Group> out = new ArrayList<>(meta.size());
		for (int i = 0; i < meta.size(); i++) {
			out.add(new Group(meta.get(i)[0], meta.get(i)[1], boxes.get(i), labels.get(i), cellLists.get(i), pathFlags.get(i)));
		}
		return out;
	}

	/** Identifies a box face: block type, the face's position on the axis, and the box's cross-section. */
	private record FaceKey(Block block, double at, double a0, double a1, double b0, double b1) {}

	private static FaceKey minFace(Cluster c, boolean xAxis) {
		AABB b = c.box();
		return xAxis
				? new FaceKey(c.block(), b.minX, b.minY, b.maxY, b.minZ, b.maxZ)
				: new FaceKey(c.block(), b.minZ, b.minY, b.maxY, b.minX, b.maxX);
	}

	private static FaceKey maxFace(Cluster c, boolean xAxis) {
		AABB b = c.box();
		return xAxis
				? new FaceKey(c.block(), b.maxX, b.minY, b.maxY, b.minZ, b.maxZ)
				: new FaceKey(c.block(), b.maxZ, b.minY, b.maxY, b.minX, b.maxX);
	}

	/** Join boxes of the same block whose faces touch exactly (same cross-section) along one axis. */
	private static List<Cluster> mergeAlong(List<Cluster> in, boolean xAxis) {
		java.util.HashMap<FaceKey, Cluster> byMinFace = new java.util.HashMap<>(in.size() * 2);
		for (Cluster c : in) byMinFace.put(minFace(c, xAxis), c);
		in.sort(java.util.Comparator.comparingDouble(c -> xAxis ? c.box().minX : c.box().minZ));

		java.util.Set<Cluster> consumed = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
		List<Cluster> out = new ArrayList<>(in.size());
		for (Cluster c : in) {
			if (consumed.contains(c)) continue;
			Cluster cur = c;
			while (true) {
				Cluster next = byMinFace.get(maxFace(cur, xAxis));
				if (next == null || next == cur || consumed.contains(next)) break;
				consumed.add(next);
				cur = new Cluster(cur.box().minmax(next.box()), cur.block(), cur.count() + next.count());
			}
			out.add(cur);
		}
		return out;
	}
}
