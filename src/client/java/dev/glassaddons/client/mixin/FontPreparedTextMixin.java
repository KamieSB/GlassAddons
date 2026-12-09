package dev.glassaddons.client.mixin;

import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;

import dev.glassaddons.client.ContributorCosmetics;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.TextColor;

/** Recolors contributor names (glass font) and emoji as they are laid out, every frame. */
@Mixin(targets = "net.minecraft.client.gui.Font$PreparedTextBuilder")
public abstract class FontPreparedTextMixin {
	@Shadow private float x;
	@Shadow @Final private int color;

	@WrapOperation(method = "accept(ILnet/minecraft/network/chat/Style;Lnet/minecraft/client/gui/font/glyphs/BakedGlyph;)Z",
			at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/Font$PreparedTextBuilder;getTextColor(Lnet/minecraft/network/chat/TextColor;)I"))
	private int glassaddons$letter(@Coerce Object self, TextColor textColor, Operation<Integer> op,
			@Local(argsOnly = true) Style style) {
		int c = op.call(self, textColor);
		if (ContributorCosmetics.isEmoji(style)) return ContributorCosmetics.emojiColor(color);
		return ContributorCosmetics.isGlass(style) && ContributorCosmetics.on()
				? ContributorCosmetics.letterColor(style, x, color) : c;
	}

	@WrapOperation(method = "accept(ILnet/minecraft/network/chat/Style;Lnet/minecraft/client/gui/font/glyphs/BakedGlyph;)Z",
			at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/Font$PreparedTextBuilder;getShadowColor(Lnet/minecraft/network/chat/Style;I)I"))
	private int glassaddons$shadow(@Coerce Object self, Style style, int textColor, Operation<Integer> op) {
		int s = op.call(self, style, textColor);
		if (ContributorCosmetics.isEmoji(style)) return 0;
		return s != 0 && ContributorCosmetics.isGlass(style) && ContributorCosmetics.on()
				? ContributorCosmetics.shadowColor(style, x, color) : s;
	}
}
