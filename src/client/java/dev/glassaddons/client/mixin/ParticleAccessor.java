package dev.glassaddons.client.mixin;

import net.minecraft.client.particle.Particle;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(Particle.class)
public interface ParticleAccessor {
	@Accessor("x")
	double glassaddons$getX();

	@Accessor("y")
	double glassaddons$getY();

	@Accessor("z")
	double glassaddons$getZ();
}
