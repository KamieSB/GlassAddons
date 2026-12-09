package dev.glassaddons.client.mixin;

import dev.glassaddons.client.PristineFx;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.SoundEngine;
import net.minecraft.client.sounds.SoundManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** "Custom break sound": swap the glass break sound near you for the chosen sound profile's break sound. */
@Mixin(SoundManager.class)
public abstract class SoundManagerMixin {
	@Inject(method = "play", at = @At("HEAD"), cancellable = true)
	private void glassaddons$replaceGlassBreak(SoundInstance sound, CallbackInfoReturnable<SoundEngine.PlayResult> cir) {
		if (PristineFx.replaceBreakSound(sound)) cir.setReturnValue(SoundEngine.PlayResult.NOT_STARTED);
	}
}
