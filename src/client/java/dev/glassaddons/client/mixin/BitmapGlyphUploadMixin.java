package dev.glassaddons.client.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import com.mojang.renderpearl.api.textures.GpuTexture;

import dev.glassaddons.client.EmojiMipmaps;

/** After a bitmap-font picture is put in a texture that has mipmaps (only our emoji's), fill in its smaller copies. */
@Mixin(targets = "net.minecraft.client.gui.font.providers.BitmapProvider$Glyph$1")
public abstract class BitmapGlyphUploadMixin {
	@Inject(method = "upload", at = @At("TAIL"))
	private void glassaddons$mips(int x, int y, GpuTexture texture, CallbackInfo ci) {
		if (texture.getMipLevels() > 1) EmojiMipmaps.upload(this, x, y, texture);
	}
}
