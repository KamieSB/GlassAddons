package dev.glassaddons.client.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import dev.glassaddons.client.ContributorCosmetics;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;

/** Marks the contributor's name in nametags above heads (players, and name holograms like Hypixel's). */
@Mixin(EntityRenderer.class)
public abstract class EntityNameTagMixin {
	@Inject(method = "getNameTag", at = @At("RETURN"), cancellable = true)
	private void glassaddons$glassName(Entity entity, CallbackInfoReturnable<Component> cir) {
		if (!ContributorCosmetics.on()) return;
		Component c = cir.getReturnValue();
		Component d = ContributorCosmetics.decorate(c);
		if (d != c) cir.setReturnValue(d);
	}
}
