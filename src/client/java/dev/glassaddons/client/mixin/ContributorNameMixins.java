package dev.glassaddons.client.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import dev.glassaddons.client.ContributorCosmetics;
import net.minecraft.client.gui.components.PlayerTabOverlay;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.network.chat.Component;

/** Marks the contributor's name in the tab list. */
@Mixin(PlayerTabOverlay.class)
public abstract class ContributorNameMixins {
	@Inject(method = "getNameForDisplay", at = @At("RETURN"), cancellable = true)
	private void glassaddons$glassName(PlayerInfo info, CallbackInfoReturnable<Component> cir) {
		if (!ContributorCosmetics.on()) return;
		Component c = cir.getReturnValue();
		Component d = ContributorCosmetics.decorate(c);
		if (d != c) cir.setReturnValue(d);
	}
}
