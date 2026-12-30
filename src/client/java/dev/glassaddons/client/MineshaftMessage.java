package dev.glassaddons.client;

import java.util.Locale;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.world.scores.DisplaySlot;
import net.minecraft.world.scores.Objective;
import net.minecraft.world.scores.PlayerScoreEntry;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.Scoreboard;

/**
 * Optional auto message: once each time you enter a Glacite Mineshaft, send a chat message (or a command, if it
 * starts with "/", e.g. "/pc Entered a mineshaft!"). The area is read from the sidebar ("⏣ Glacite Mineshafts")
 * or the tab list ("Area: Mineshaft"). Off by default: this is the one feature that sends something to the server.
 */
public final class MineshaftMessage {
	private MineshaftMessage() {}

	/** Wait this long after entering before sending (so the server is ready for chat). */
	private static final long DELAY = 1500;
	/** Never send more often than this. */
	private static final long MIN_GAP = 10_000;

	private static boolean inside;
	private static long enteredAt;
	private static boolean sent;
	private static int poll;
	private static Object level;
	private static long lastSentAt;
	private static int sentCount;
	private static String lastSent = "";
	/** For tests: pretend this is the sidebar location line (null = read the real one). */
	public static String testArea;

	public static int sentCount() {
		return sentCount;
	}

	public static String lastSent() {
		return lastSent;
	}

	public static boolean inside() {
		return inside;
	}

	/** Whether a sidebar / tab line says you're in a mineshaft. */
	public static boolean isMineshaftLine(String line) {
		if (line == null) return false;
		String s = line.replaceAll("§.", "").trim();
		String low = s.toLowerCase(Locale.ROOT);
		if (!low.contains("mineshaft")) return false;
		return s.contains("⏣") || s.contains("ф") || low.startsWith("area:");
	}

	private static boolean detect(Minecraft mc) {
		if (testArea != null) return isMineshaftLine(testArea);
		if (mc.level == null) return false;
		Scoreboard sb = mc.level.getScoreboard();
		Objective side = sb.getDisplayObjective(DisplaySlot.SIDEBAR);
		if (side != null) {
			for (PlayerScoreEntry e : sb.listPlayerScores(side)) {
				PlayerTeam team = sb.getPlayersTeam(e.owner());
				if (isMineshaftLine(PlayerTeam.formatNameForTeam(team, e.ownerName()).getString())) return true;
			}
		}
		if (mc.getConnection() != null) {
			for (PlayerInfo info : mc.getConnection().getListedOnlinePlayers()) {
				var name = info.getTabListDisplayName();
				if (name != null && isMineshaftLine(name.getString())) return true;
			}
		}
		return false;
	}

	public static void tick(Minecraft mc) {
		GlassConfig cfg = GlassConfig.get();
		if (mc.level != level) {
			level = mc.level;
			inside = false; // a mineshaft is its own server: a world change means you left (or just arrived)
		}
		if (!cfg.enabled || !cfg.mineshaftMessage || mc.level == null) {
			inside = false;
			return;
		}
		long now = System.currentTimeMillis();
		if (++poll >= 10) {
			poll = 0;
			boolean in = detect(mc);
			if (in && !inside) {
				inside = true;
				enteredAt = now;
				sent = false;
			} else if (!in) {
				inside = false;
			}
		}
		if (inside && !sent && now - enteredAt >= DELAY) {
			sent = true;
			send(mc, cfg.mineshaftText);
		}
	}

	private static void send(Minecraft mc, String text) {
		if (text == null || text.isBlank() || mc.getConnection() == null) return;
		long now = System.currentTimeMillis();
		if (now - lastSentAt < MIN_GAP) return;
		lastSentAt = now;
		String msg = text.trim();
		if (msg.startsWith("/")) mc.getConnection().sendCommand(msg.substring(1));
		else mc.getConnection().sendChat(msg);
		sentCount++;
		lastSent = msg;
	}

	/** For tests: allow the next message right away. */
	public static void resetCooldown() {
		lastSentAt = 0;
	}
}
