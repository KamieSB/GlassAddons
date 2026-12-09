package dev.glassaddons.client.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.glassaddons.client.GlassConfig;
import net.minecraft.client.gui.Hud;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** "Disable cold overlay": pretend you're not freezing when the frosty powder snow overlay would be drawn. */
@Mixin(Hud.class)
public abstract class HudMixin {
	@ModifyExpressionValue(method = "extractCameraOverlays", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/player/LocalPlayer;getTicksFrozen()I"))
	private int glassaddons$noColdOverlay(int ticksFrozen) {
		GlassConfig cfg = GlassConfig.get();
		return cfg.enabled && cfg.noColdOverlay ? 0 : ticksFrozen;
	}
}
