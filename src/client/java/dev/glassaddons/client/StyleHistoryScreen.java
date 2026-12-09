package dev.glassaddons.client;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** Style meter history: totals for today / the last 7 days / all time, and every past session. */
public final class StyleHistoryScreen extends Screen {
	private static final int TOP = 74;
	private static final int ROW = 11;
	private static final DateTimeFormatter WHEN = DateTimeFormatter.ofPattern("MMM d  HH:mm", Locale.ROOT);
	private final Screen parent;
	private int scroll;
	private boolean confirmClear;

	public StyleHistoryScreen(Screen parent) {
		super(Component.literal("Style history"));
		this.parent = parent;
	}

	@Override
	protected void init() {
		int w = 96;
		int x = width / 2 - (3 * w + 8) / 2;
		addRenderableWidget(Button.builder(Component.literal("Reset best"), b -> {
					GlassConfig.get().styleBest = 0;
					b.setMessage(Component.literal("Best reset"));
				})
				.bounds(x, height - 26, w, 20).build());
		addRenderableWidget(Button.builder(Component.literal("Clear history"), b -> {
					if (!confirmClear) {
						confirmClear = true;
						b.setMessage(Component.literal("Click to confirm").withColor(0xFFFF6060));
						return;
					}
					GlassConfig.get().styleHistory.clear();
					GlassConfig.get().save();
					confirmClear = false;
					b.setMessage(Component.literal("Cleared"));
				})
				.bounds(x + w + 4, height - 26, w, 20).build());
		addRenderableWidget(Button.builder(Component.literal("Back"), b -> onClose())
				.bounds(x + 2 * (w + 4), height - 26, w, 20).build());
	}

	/** Totals over sessions that ended at or after since (epoch ms): "12 sessions · 4,210 blocks · 86% · 3.2 h". */
	public static String totals(List<GlassConfig.StyleSession> all, long since) {
		int n = 0, minutes = 0;
		long blocks = 0;
		double ideal = 0, spent = 0;
		for (GlassConfig.StyleSession s : all) {
			if (s.at < since) continue;
			n++;
			minutes += s.minutes;
			blocks += s.blocks;
			ideal += s.ideal;
			spent += s.spent;
		}
		if (n == 0) return "nothing yet";
		String time = minutes < 60 ? minutes + " min" : String.format(Locale.ROOT, "%.1f h", minutes / 60.0);
		return String.format(Locale.ROOT, "%d %s · %,d blocks · %d%% · %s", n, n == 1 ? "session" : "sessions",
				blocks, Math.round(spent > 0 ? Math.min(1, ideal / spent) * 100 : 0), time);
	}

	private int visibleRows() {
		return Math.max(1, (height - 32 - TOP) / ROW);
	}

	@Override
	public boolean mouseScrolled(double mx, double my, double sx, double sy) {
		int max = Math.max(0, GlassConfig.get().styleHistory.size() - visibleRows());
		scroll = Math.clamp(scroll - (int) Math.signum(sy) * 3, 0, max);
		return true;
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
		super.extractRenderState(g, mouseX, mouseY, partialTick);
		List<GlassConfig.StyleSession> all = GlassConfig.get().styleHistory;
		int left = width / 2 - 160;
		g.centeredText(font, "Style history", width / 2, 8, 0xFFFFD700);
		long today = LocalDate.now().atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli();
		long week = today - 6L * 24 * 3600 * 1000;
		g.text(font, "Today: " + totals(all, today), left, 24, 0xFFFFFFFF, true);
		g.text(font, "7 days: " + totals(all, week), left, 35, 0xFFD0D0D0, true);
		g.text(font, "All time: " + totals(all, 0), left, 46, 0xFFB0B0B0, true);
		g.text(font, StyleFx.bestText(), left, 57, 0xFF909090, true);

		int y = TOP;
		g.fill(left - 4, y - 3, left + 324, y - 2, 0x60FFFFFF);
		if (all.isEmpty()) {
			g.text(font, "No sessions yet. A session ends after you stop mining for a while.", left, y + 2, 0xFF909090, true);
			return;
		}
		int rows = visibleRows();
		scroll = Math.clamp(scroll, 0, Math.max(0, all.size() - rows));
		for (int i = 0; i < rows && scroll + i < all.size(); i++) {
			GlassConfig.StyleSession s = all.get(all.size() - 1 - scroll - i); // newest first
			String when = WHEN.format(Instant.ofEpochMilli(s.at).atZone(ZoneId.systemDefault()));
			int eff = (int) Math.round(s.spent > 0 ? Math.min(1, s.ideal / s.spent) * 100 : 0);
			int effCol = eff >= 90 ? 0xFF6BE58A : eff >= 75 ? 0xFFFFD84D : 0xFFFF6A5A;
			int x = left;
			g.text(font, when, x, y, 0xFFA0A0A0, true);
			x += 70;
			g.text(font, StyleFx.rankLetter(s.topRank), x, y, StyleFx.rankColor(s.topRank), true);
			x += 24;
			g.text(font, eff + "%", x, y, effCol, true);
			x += 30;
			g.text(font, String.format(Locale.ROOT, "%,d blocks · %d min · %,d pts", s.blocks, s.minutes,
					s.points), x, y, 0xFFD0D0D0, true);
			y += ROW;
		}
		if (all.size() > rows) {
			String more = String.format(Locale.ROOT, "%d-%d of %d (scroll)", scroll + 1, Math.min(all.size(), scroll + rows),
					all.size());
			g.text(font, more, left + 320 - font.width(more), 8, 0xFF707070, true);
		}
	}

	@Override
	public void onClose() {
		minecraft.gui.setScreen(parent);
	}

	@Override
	public void removed() {
		GlassConfig.get().save();
	}
}
