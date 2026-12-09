package dev.glassaddons.client;

import it.unimi.dsi.fastutil.longs.Long2DoubleOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.PriorityQueue;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.gizmos.Gizmos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Optional pathfinding to the nearest wanted corpse / vein. Purely client side: it only reads blocks the
 * game already has loaded. Walks, steps up 1, drops up to 3, and digs through breakable blocks when that's
 * the only (or much shorter) way; blocks to dig are outlined red. The A* search runs a few thousand nodes
 * per tick so long searches never freeze the game.
 */
public final class PathFinder {
	public static final int OFF = 0, CORPSES = 1, VEINS = 2, BOTH = 3;

	/** Something to path to. */
	public record Goal(AABB box, int rgb) {}

	private static final int BUDGET_PER_TICK = 3000;
	private static final int MAX_NODES = 60_000;
	/** Done when your eyes are this close to the target (blocks). */
	private static final double REACH = 3.5;
	/** Digging setting: 0 = never dig, 1 = avoid (long detours win), 2 = allowed (short detours win). */
	public static final int DIG_NEVER = 0, DIG_AVOID = 1, DIG_ALLOWED = 2;
	/** Extra cost per block that has to be dug through, per digging setting. */
	private static final double[] DIG_COSTS = {-1, 30, 4};

	private static Goal goal;
	private static List<BlockPos> path = List.of();
	private static List<BlockPos> digs = List.of();
	private static boolean failed;
	private static Search search;
	private static BlockPos searchStart;
	private static AABB searchGoal;
	private static int ticks = 1000;
	private static int searchDig = -1;

	private PathFinder() {}

	public static void clear() {
		goal = null;
		path = List.of();
		digs = List.of();
		failed = false;
		search = null;
		searchStart = null;
		searchGoal = null;
	}

	/** For tests: current path length (blocks), or 0. */
	public static int pathLength() {
		return path.size();
	}

	public static int digCount() {
		return digs.size();
	}

	public static boolean failed() {
		return failed;
	}

	/** For tests: the current goal's color, or -1. */
	public static int goalRgb() {
		return goal == null ? -1 : goal.rgb();
	}

	public static void tick(Minecraft mc) {
		GlassConfig cfg = GlassConfig.get();
		if (cfg.pathTarget == OFF || mc.player == null || mc.level == null) {
			clear();
			return;
		}
		if (++ticks >= 10) {
			ticks = 0;
			Goal g = pickGoal(mc, cfg);
			// The nearest block of a vein shifts as you walk; keep the old goal if it's basically the same
			// spot, so the search isn't restarted all the time.
			if (g == null || goal == null || g.rgb() != goal.rgb()
					|| g.box().getCenter().distanceToSqr(goal.box().getCenter()) > 9) {
				goal = g;
			}
		}
		if (goal == null) {
			path = List.of();
			digs = List.of();
			failed = false;
			search = null;
			searchGoal = null;
			return;
		}

		BlockPos start = mc.player.blockPosition();
		boolean goalChanged = searchGoal == null || !searchGoal.equals(goal.box()) || searchDig != cfg.pathDigging;
		boolean moved = searchStart == null || start.distManhattan(searchStart) >= 2;
		if (goalChanged || (search == null && moved)) {
			search = new Search(mc.level, start, goal.box(), DIG_COSTS[Math.clamp(cfg.pathDigging, 0, 2)]);
			searchDig = cfg.pathDigging;
			searchStart = start;
			searchGoal = goal.box();
		}
		if (search != null && search.step(BUDGET_PER_TICK)) {
			path = search.path;
			digs = search.digs;
			failed = search.failed;
			search = null;
		}
	}

	private static Goal pickGoal(Minecraft mc, GlassConfig cfg) {
		Vec3 eye = mc.player.getEyePosition();
		Goal best = null;
		double bestD = Double.MAX_VALUE;
		if (cfg.pathTarget == VEINS || cfg.pathTarget == BOTH) {
			Goal v = GlassAddonsClient.nearestPathVein(eye);
			if (v != null && v.box().distanceToSqr(eye) < bestD) best = v;
		}
		return best;
	}

	/** Draw the path (call inside a gizmo collection). */
	public static void draw() {
		Goal g = goal;
		List<BlockPos> p = path;
		if (g == null || p.isEmpty()) return;
		int color = 0xFF000000 | g.rgb();
		for (int i = 0; i + 1 < p.size(); i++) {
			Gizmos.line(center(p.get(i)), center(p.get(i + 1)), color, 3f).setAlwaysOnTop();
		}
		// Last stretch to the target itself (dim and thin if no full route was found).
		Gizmos.line(center(p.get(p.size() - 1)), g.box().getCenter(),
				failed ? 0x80000000 | g.rgb() : color, failed ? 1.5f : 3f).setAlwaysOnTop();
	}

	private static Vec3 center(BlockPos p) {
		return new Vec3(p.getX() + 0.5, p.getY() + 0.1, p.getZ() + 0.5);
	}

	// ---------------------------------------------------------------- A*

	private record QNode(long key, double f) {}

	private static final class Search {
		final ClientLevel level;
		final AABB goal;
		final Long2DoubleOpenHashMap g = new Long2DoubleOpenHashMap();
		final Long2LongOpenHashMap from = new Long2LongOpenHashMap();
		final LongOpenHashSet closed = new LongOpenHashSet();
		final PriorityQueue<QNode> open = new PriorityQueue<>((a, b) -> Double.compare(a.f, b.f));
		final BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
		long bestKey;
		double bestH = Double.MAX_VALUE;
		int expanded;
		List<BlockPos> path = List.of();
		List<BlockPos> digs = List.of();
		boolean failed;

		/** Extra cost per dug block, or -1 if digging isn't allowed. */
		final double digCost;

		Search(ClientLevel level, BlockPos start, AABB goal, double digCost) {
			this.level = level;
			this.digCost = digCost;
			this.goal = goal;
			long s = start.asLong();
			g.defaultReturnValue(Double.MAX_VALUE);
			g.put(s, 0);
			open.add(new QNode(s, h(s)));
			bestKey = s;
		}

		/** @return true when finished */
		boolean step(int budget) {
			for (int i = 0; i < budget; i++) {
				QNode q = open.poll();
				if (q == null) { finish(bestKey, true); return true; }
				long k = q.key;
				if (!closed.add(k)) continue;
				double hk = h(k);
				if (hk < bestH) { bestH = hk; bestKey = k; }
				if (isGoal(k)) { finish(k, false); return true; }
				if (++expanded > MAX_NODES) { finish(bestKey, true); return true; }
				expand(k);
			}
			return false;
		}

		private double distToGoal(long k) {
			Vec3 eye = new Vec3(BlockPos.getX(k) + 0.5, BlockPos.getY(k) + 1.62, BlockPos.getZ(k) + 0.5);
			return Math.sqrt(goal.distanceToSqr(eye));
		}

		private boolean isGoal(long k) {
			return distToGoal(k) <= REACH;
		}

		private double h(long k) {
			return Math.max(0, distToGoal(k) - REACH);
		}

		private void add(long from, int x, int y, int z, double cost) {
			long n = BlockPos.asLong(x, y, z);
			if (closed.contains(n)) return;
			double ng = g.get(from) + cost;
			if (ng < g.get(n)) {
				g.put(n, ng);
				this.from.put(n, from);
				open.add(new QNode(n, ng + h(n)));
			}
		}

		private BlockState state(int x, int y, int z) {
			m.set(x, y, z);
			if (!level.isLoaded(m)) return null;
			return level.getBlockState(m);
		}

		/** 0 = free to walk through, digCost = has to be dug, -1 = blocked. */
		private double cellCost(int x, int y, int z) {
			BlockState s = state(x, y, z);
			if (s == null || !s.getFluidState().isEmpty()) return -1;
			if (s.getCollisionShape(level, m).isEmpty()) return 0;
			return digCost > 0 && s.getDestroySpeed(level, m) >= 0 ? digCost : -1;
		}

		private boolean free(int x, int y, int z) {
			return cellCost(x, y, z) == 0;
		}

		private boolean floor(int x, int y, int z) {
			BlockState s = state(x, y, z);
			return s != null && !s.getCollisionShape(level, m).isEmpty();
		}

		private void expand(long k) {
			int x = BlockPos.getX(k), y = BlockPos.getY(k), z = BlockPos.getZ(k);
			int[][] card = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
			for (int[] d : card) {
				int nx = x + d[0], nz = z + d[1];
				// walk (digging feet/head if needed)
				double cf = cellCost(nx, y, nz), ch = cellCost(nx, y + 1, nz);
				if (cf >= 0 && ch >= 0) {
					if (floor(nx, y - 1, nz)) {
						add(k, nx, y, nz, 1 + cf + ch);
					} else if (cf == 0 && ch == 0) {
						// drop down up to 3
						for (int drop = 1; drop <= 3; drop++) {
							if (!free(nx, y - drop, nz)) break;
							if (floor(nx, y - drop - 1, nz)) {
								add(k, nx, y - drop, nz, 1 + 0.5 * drop);
								break;
							}
						}
					}
				}
				// step up 1
				double u1 = cellCost(nx, y + 1, nz), u2 = cellCost(nx, y + 2, nz), above = cellCost(x, y + 2, z);
				if (u1 >= 0 && u2 >= 0 && above >= 0 && floor(nx, y, nz)) {
					add(k, nx, y + 1, nz, 1.5 + u1 + u2 + above);
				}
			}
			// diagonals (no digging, no corner cutting)
			int[][] diag = {{1, 1}, {1, -1}, {-1, 1}, {-1, -1}};
			for (int[] d : diag) {
				int nx = x + d[0], nz = z + d[1];
				if (free(nx, y, z) && free(nx, y + 1, z) && free(x, y, nz) && free(x, y + 1, nz)
						&& free(nx, y, nz) && free(nx, y + 1, nz) && floor(nx, y - 1, nz)) {
					add(k, nx, y, nz, 1.414);
				}
			}
			// dig straight down
			if (digCost > 0 && cellCost(x, y - 1, z) == digCost && floor(x, y - 2, z)) {
				add(k, x, y - 1, z, 1 + digCost);
			}
		}

		private void finish(long end, boolean failed) {
			this.failed = failed;
			List<BlockPos> p = new ArrayList<>();
			long k = end;
			p.add(BlockPos.of(k));
			while (from.containsKey(k)) {
				k = from.get(k);
				p.add(BlockPos.of(k));
			}
			Collections.reverse(p);
			path = p;

			// Blocks that have to be dug along the route.
			List<BlockPos> d = new ArrayList<>();
			for (int i = 0; digCost > 0 && i < p.size(); i++) {
				BlockPos b = p.get(i);
				if (cellCost(b.getX(), b.getY(), b.getZ()) == digCost) d.add(b);
				if (cellCost(b.getX(), b.getY() + 1, b.getZ()) == digCost) d.add(b.above());
				if (i > 0) {
					BlockPos a = p.get(i - 1);
					if (b.getY() == a.getY() + 1 && cellCost(a.getX(), a.getY() + 2, a.getZ()) == digCost) {
						d.add(a.above(2));
					}
				}
			}
			digs = d;
		}
	}
}
