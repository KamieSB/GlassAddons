package dev.glassaddons.client.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.glassaddons.client.GlassConfig;
import net.minecraft.client.renderer.ScreenEffectRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** "Disable fire overlay": don't draw the flames over your screen while you're burning. */
@Mixin(ScreenEffectRenderer.class)
public abstract class ScreenEffectRendererMixin {
	@ModifyExpressionValue(method = "submit", at = @At(value = "FIELD",
			target = "Lnet/minecraft/client/renderer/state/level/PlayerRenderState;isOnFire:Z"))
	private boolean glassaddons$noFireOverlay(boolean onFire) {
		GlassConfig cfg = GlassConfig.get();
		return onFire && !(cfg.enabled && cfg.noFireOverlay);
	}
}
