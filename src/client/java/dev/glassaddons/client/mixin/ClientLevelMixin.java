package dev.glassaddons.client.mixin;

import dev.glassaddons.client.GlassTracker;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Every client-side block change goes through sendBlockUpdated, so we keep the glass cache in sync here. */
@Mixin(ClientLevel.class)
public abstract class ClientLevelMixin {
	@Inject(method = "sendBlockUpdated", at = @At("HEAD"))
	private void glassaddons$onBlockUpdated(BlockPos pos, BlockState oldState, BlockState newState, int flags, CallbackInfo ci) {
		GlassTracker.onBlockChanged((ClientLevel) (Object) this, pos, newState);
		dev.glassaddons.client.ProcTracker.onBlockChanged(pos, oldState, newState);
		dev.glassaddons.client.StyleFx.onBlockChanged(pos, oldState, newState);
		dev.glassaddons.client.PowderCombo.onBlockChanged(pos, oldState, newState);
		dev.glassaddons.client.Powder.onBlockChanged(pos, oldState, newState);
		dev.glassaddons.client.Mithril.onBlockChanged(pos, oldState, newState);
	}
}
