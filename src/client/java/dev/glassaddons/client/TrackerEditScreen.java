package dev.glassaddons.client;

import com.mojang.blaze3d.platform.InputConstants;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

/**
 * Move and resize the HUD boxes (Pristine tracker, combo, style and hardstone meters): drag a box to move it, drag the
 * handle on its corner (or scroll over it) to resize it. Each box shows its name and size.
 */
public final class TrackerEditScreen extends Screen {
	private static final int TRACKER = 0, COMBO = 1, STYLE = 2, POWDER = 3;
	private final Screen parent;
	/** Box being dragged, or -1. */
	private int dragging = -1;
	private double grabX, grabY;
	/** Whether the tracker has real data (otherwise show sample numbers). */
	private final boolean sample;

	public TrackerEditScreen(Screen parent) {
		super(Component.literal("Move / resize HUD"));
		this.parent = parent;
		GlassConfig cfg = GlassConfig.get();
		this.sample = cfg.gemBreaks == 0 && ProcTracker.totalProcs() == 0;
	}

	@Override
	protected void init() {
		int w = 100;
		addRenderableWidget(Button.builder(Component.literal("Reset positions"), b -> {
					GlassConfig cfg = GlassConfig.get(), d = new GlassConfig();
					cfg.trackerX = d.trackerX;
					cfg.trackerY = d.trackerY;
					cfg.trackerScale = d.trackerScale;
					cfg.comboX = d.comboX;
					cfg.comboY = d.comboY;
					cfg.comboScale = d.comboScale;
					cfg.styleX = d.styleX;
					cfg.styleY = d.styleY;
					cfg.styleScale = d.styleScale;
					cfg.powderX = d.powderX;
					cfg.powderY = d.powderY;
					cfg.powderScale = d.powderScale;
				})
				.bounds(width / 2 - w - 2, height - 26, w, 20).build());
		addRenderableWidget(Button.builder(Component.literal("Done"), b -> onClose())
				.bounds(width / 2 + 2, height - 26, w, 20).build());
	}

	private boolean shown(int box) {
		GlassConfig cfg = GlassConfig.get();
		return switch (box) {
			case TRACKER -> cfg.trackerHud;
			case COMBO -> cfg.comboEnabled && cfg.comboHud;
			case STYLE -> cfg.styleEnabled;
			default -> cfg.powderCombo;
		};
	}

	private int[] pos(int box) {
		return switch (box) {
			case TRACKER -> ProcTracker.position(width, height, sample);
			case COMBO -> ComboFx.position(width, height);
			case STYLE -> StyleFx.position(width, height);
			default -> PowderCombo.position(width, height);
		};
	}

	private static final String[] NAMES = {"Pristine tracker", "Combo meter", "Style meter", "Hardstone combo"};
	/** Box being resized by its corner handle, or -1. */
	private int resizing = -1;
	private float startScale;
	private int startW;

	private float scaleOf(int box) {
		GlassConfig cfg = GlassConfig.get();
		return switch (box) {
			case TRACKER -> cfg.trackerScale;
			case COMBO -> cfg.comboScale;
			case STYLE -> cfg.styleScale;
			default -> cfg.powderScale;
		};
	}

	private void setScale(int box, float v) {
		GlassConfig cfg = GlassConfig.get();
		v = Math.clamp(Math.round(v * 20) / 20f, 0.5f, 3f); // 5% steps
		switch (box) {
			case TRACKER -> cfg.trackerScale = v;
			case COMBO -> cfg.comboScale = v;
			case STYLE -> cfg.styleScale = v;
			default -> cfg.powderScale = v;
		}
	}

	/** The resize handle: a small square on the box's bottom-right corner. */
	private int handleAt(double mx, double my) {
		for (int b = POWDER; b >= TRACKER; b--) {
			if (!shown(b)) continue;
			int[] p = pos(b);
			int hx = p[0] + p[2], hy = p[1] + p[3];
			if (mx >= hx - 7 && mx <= hx + 4 && my >= hy - 7 && my <= hy + 4) return b;
		}
		return -1;
	}

	private void startResize(int box) {
		resizing = box;
		startScale = scaleOf(box);
		startW = Math.max(1, pos(box)[2]);
	}

	/** Resize so the box's right edge follows the mouse. */
	private void resizeTo(double mx) {
		int[] p = pos(resizing);
		setScale(resizing, (float) (startScale * Math.max(10, mx - p[0]) / startW));
	}

	/** For tests: drag this box's corner handle to (x, y), as the mouse would. */
	public void dragHandle(int box, double x, double y) {
		startResize(box);
		resizeTo(x);
		resizing = -1;
	}

	public float scale(int box) {
		return scaleOf(box);
	}

	private int boxAt(double mx, double my) {
		for (int b = POWDER; b >= TRACKER; b--) {
			if (!shown(b)) continue;
			int[] p = pos(b);
			if (mx >= p[0] && mx < p[0] + p[2] && my >= p[1] && my < p[1] + p[3]) return b;
		}
		return -1;
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent e, boolean doubleClick) {
		if (super.mouseClicked(e, doubleClick)) return true;
		int h = handleAt(e.x(), e.y());
		if (e.button() == InputConstants.MOUSE_BUTTON_LEFT && h >= 0) {
			startResize(h);
			return true;
		}
		int b = boxAt(e.x(), e.y());
		if (e.button() == InputConstants.MOUSE_BUTTON_LEFT && b >= 0) {
			int[] p = pos(b);
			dragging = b;
			grabX = e.x() - p[0];
			grabY = e.y() - p[1];
			return true;
		}
		return false;
	}

	@Override
	public boolean mouseDragged(MouseButtonEvent e, double dx, double dy) {
		if (resizing >= 0) {
			resizeTo(e.x());
			return true;
		}
		if (dragging >= 0) {
			move(dragging, e.x() - grabX, e.y() - grabY);
			return true;
		}
		return super.mouseDragged(e, dx, dy);
	}

	@Override
	public boolean mouseReleased(MouseButtonEvent e) {
		dragging = -1;
		resizing = -1;
		return super.mouseReleased(e);
	}

	@Override
	public boolean mouseScrolled(double mx, double my, double sx, double sy) {
		int b = dragging >= 0 ? dragging : boxAt(mx, my);
		if (b >= 0) {
			setScale(b, scaleOf(b) + (float) sy * 0.1f);
			return true;
		}
		return super.mouseScrolled(mx, my, sx, sy);
	}

	/** Move the tracker's top-left corner (GUI pixels). */
	public void moveTo(double x, double y) {
		move(TRACKER, x, y);
	}

	private void move(int box, double x, double y) {
		GlassConfig cfg = GlassConfig.get();
		int[] p = pos(box);
		x = Math.clamp(x, 0, Math.max(0, width - p[2]));
		y = Math.clamp(y, 0, Math.max(0, height - p[3]));
		switch (box) {
			case TRACKER -> {
				cfg.trackerX = (float) (x / width);
				cfg.trackerY = (float) (y / height);
			}
			case COMBO -> {
				cfg.comboX = (float) (x / width);
				cfg.comboY = (float) (y / height);
			}
			case STYLE -> {
				cfg.styleX = (float) (x / width);
				cfg.styleY = (float) (y / height);
			}
			default -> {
				cfg.powderX = (float) (x / width);
				cfg.powderY = (float) (y / height);
			}
		}
	}

	@Override
	public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
		g.fill(0, 0, width, height, 0x40000000); // just a light tint, so you see the game behind it
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
		super.extractRenderState(g, mouseX, mouseY, partialTick);
		if (shown(TRACKER)) ProcTracker.draw(g, sample);
		if (shown(COMBO)) ComboFx.drawMeter(g, true, System.currentTimeMillis());
		if (shown(STYLE)) StyleFx.draw(g, true);
		if (shown(POWDER)) PowderCombo.draw(g, true);
		int hover = boxAt(mouseX, mouseY);
		int hoverHandle = handleAt(mouseX, mouseY);
		for (int b = TRACKER; b <= POWDER; b++) {
			if (!shown(b)) continue;
			int[] p = pos(b);
			boolean active = dragging == b || resizing == b || (dragging < 0 && resizing < 0 && (hover == b || hoverHandle == b));
			int col = active ? 0xFFFFFFFF : 0x80FFFFFF;
			g.outline(p[0] - 1, p[1] - 1, p[2] + 2, p[3] + 2, col);
			// Name + size tag above the box (below it if there's no room).
			String tag = NAMES[b] + "  " + Math.round(scaleOf(b) * 100) + "%";
			int tw = font.width(tag) + 6;
			int ty = p[1] >= 14 ? p[1] - 13 : p[1] + p[3] + 3;
			int tx = Math.clamp(p[0] - 1, 0, Math.max(0, width - tw));
			g.fill(tx, ty, tx + tw, ty + 11, active ? 0xE0303848 : 0xB0101018);
			g.text(font, tag, tx + 3, ty + 2, active ? 0xFFFFE060 : 0xFFD0D0D0, true);
			// Resize handle on the bottom-right corner: a little grip.
			int hx = p[0] + p[2], hy = p[1] + p[3];
			boolean grip = hoverHandle == b || resizing == b;
			int hc = grip ? 0xFFFFE060 : 0xFFFFFFFF;
			g.fill(hx - 6, hy - 6, hx + 3, hy + 3, grip ? 0xFF303848 : 0xC0000000);
			for (int i = 0; i < 3; i++) g.fill(hx - 4 + i * 3, hy + 1 - i * 3 - 2, hx - 2 + i * 3, hy + 1 - i * 3, hc);
			g.fill(hx - 4, hy - 1, hx + 1, hy + 1, hc);
			g.fill(hx - 1, hy - 4, hx + 1, hy + 1, hc);
		}
		g.centeredText(font, "Drag a box to move it · drag its corner (or scroll) to resize", width / 2, 8, 0xFFFFFFFF);
		if (hoverHandle >= 0 || resizing >= 0) {
			g.centeredText(font, "Drag to resize", width / 2, 20, 0xFFFFE060);
		}
	}

	@Override
	public boolean isPauseScreen() {
		return false;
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
