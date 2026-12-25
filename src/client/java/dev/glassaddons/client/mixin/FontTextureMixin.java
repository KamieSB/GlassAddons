package dev.glassaddons.client.mixin;

import java.util.function.Supplier;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.blaze3d.systems.SamplerCache;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuSampler;
import com.mojang.renderpearl.api.textures.GpuTexture;

import dev.glassaddons.client.EmojiMipmaps;
import net.minecraft.client.gui.font.FontTexture;

/**
 * Font textures are drawn with hard pixel edges (NEAREST) and no mipmaps. Our emoji font gets its own texture
 * (glassaddons:emoji/N), which gets mipmaps and smooth filtering instead: the 128 px pictures stay sharp up close and
 * don't shimmer when small (see EmojiMipmaps for the smaller copies).
 */
@Mixin(FontTexture.class)
public abstract class FontTextureMixin {
	private static boolean glassaddons$isEmoji(Supplier<String> name) {
		String n = name.get();
		return n != null && n.startsWith("glassaddons:emoji");
	}

	@WrapOperation(method = "<init>",
			at = @At(value = "INVOKE", target = "Lcom/mojang/renderpearl/api/device/GpuDevice;createTexture(Ljava/util/function/Supplier;ILcom/mojang/renderpearl/api/GpuFormat;IIII)Lcom/mojang/renderpearl/api/textures/GpuTexture;"))
	private GpuTexture glassaddons$emojiMips(GpuDevice device, Supplier<String> label, int usage, GpuFormat format, int w,
			int h, int depth, int mips, Operation<GpuTexture> op, @Local(argsOnly = true) Supplier<String> name) {
		return op.call(device, label, usage, format, w, h, depth, glassaddons$isEmoji(name) ? EmojiMipmaps.LEVELS : mips);
	}

	@WrapOperation(method = "<init>",
			at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/systems/SamplerCache;getRepeat(Lcom/mojang/renderpearl/api/textures/FilterMode;)Lcom/mojang/renderpearl/api/textures/GpuSampler;"))
	private GpuSampler glassaddons$smoothEmoji(SamplerCache cache, FilterMode filter, Operation<GpuSampler> op,
			@Local(argsOnly = true) Supplier<String> name) {
		return glassaddons$isEmoji(name) ? cache.getClampToEdge(FilterMode.LINEAR, true) : op.call(cache, filter);
	}
}
