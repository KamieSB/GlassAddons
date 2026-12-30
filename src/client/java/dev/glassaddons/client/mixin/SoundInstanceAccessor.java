package dev.glassaddons.client.mixin;

import net.minecraft.client.resources.sounds.AbstractSoundInstance;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Volume and pitch as the server sent them (the getters only work once a sound file was picked). */
@Mixin(AbstractSoundInstance.class)
public interface SoundInstanceAccessor {
	@Accessor("volume")
	float glassaddons$volume();

	@Accessor("pitch")
	float glassaddons$pitch();
}
