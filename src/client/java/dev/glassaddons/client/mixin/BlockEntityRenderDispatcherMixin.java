package dev.glassaddons.client.mixin;

import dev.glassaddons.client.Powder;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderDispatcher;
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState;
import net.minecraft.client.renderer.feature.ModelFeatureRenderer;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** "Chest burst": don't draw a treasure chest that already burst. Only the picture: the block stays where it is. */
@Mixin(BlockEntityRenderDispatcher.class)
public abstract class BlockEntityRenderDispatcherMixin {
	@Inject(method = "tryExtractRenderState", at = @At("HEAD"), cancellable = true)
	private void glassaddons$hideBurstChest(BlockEntity entity, float partialTick,
			ModelFeatureRenderer.CrumblingOverlay crumbling, boolean flag,
			CallbackInfoReturnable<BlockEntityRenderState> cir) {
		if (Powder.isHidden(entity.getBlockPos())) cir.setReturnValue(null);
	}
}