package dev.glassaddons.client.mixin;

import dev.glassaddons.client.PristineFx;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.SoundEngine;
import net.minecraft.client.sounds.SoundManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Swaps the sounds of gemstones breaking and treasure chests spawning for the mod's own. */
@Mixin(SoundManager.class)
public abstract class SoundManagerMixin {
	@Inject(method = "play", at = @At("HEAD"), cancellable = true)
	private void glassaddons$replaceGlassBreak(SoundInstance sound, CallbackInfoReturnable<SoundEngine.PlayResult> cir) {
		if (dev.glassaddons.client.Powder.holdSpawnSound(sound) || PristineFx.replaceBreakSound(sound)) cir.setReturnValue(SoundEngine.PlayResult.NOT_STARTED);
	}
}
