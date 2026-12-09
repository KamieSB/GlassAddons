package dev.glassaddons.client.mixin;

import com.llamalad7.mixinextras.injector.WrapWithCondition;
import dev.glassaddons.client.GlassConfig;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.particle.QuadParticleGroup;
import net.minecraft.client.particle.SingleQuadParticle;
import net.minecraft.client.renderer.state.level.QuadParticleRenderState;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** "Hide particles near me": skip drawing particles within the configured radius of the player's eyes. */
@Mixin(QuadParticleGroup.class)
public abstract class QuadParticleGroupMixin {
	@WrapWithCondition(method = "extractRenderState", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/particle/SingleQuadParticle;extract(Lnet/minecraft/client/renderer/state/level/QuadParticleRenderState;Lnet/minecraft/client/Camera;F)V"))
	private boolean glassaddons$hideNearbyParticles(SingleQuadParticle particle, QuadParticleRenderState state,
			Camera camera, float partialTick) {
		GlassConfig cfg = GlassConfig.get();
		int radius = cfg.particleRadius;
		if (radius <= 0 || !cfg.enabled) return true; // mod toggled off (G): particles look normal
		Minecraft mc = Minecraft.getInstance();
		if (mc.player == null) return true;
		Vec3 eye = mc.player.getEyePosition(partialTick);
		ParticleAccessor p = (ParticleAccessor) particle;
		double dx = p.glassaddons$getX() - eye.x;
		double dy = p.glassaddons$getY() - eye.y;
		double dz = p.glassaddons$getZ() - eye.z;
		return dx * dx + dy * dy + dz * dz > (double) radius * radius;
	}
}
