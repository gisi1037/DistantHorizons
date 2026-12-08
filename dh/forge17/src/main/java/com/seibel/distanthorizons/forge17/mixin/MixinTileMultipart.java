package com.seibel.distanthorizons.forge17.mixin;

import com.seibel.distanthorizons.forge17.ForgeClientProxy;
import net.minecraft.tileentity.TileEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** ForgeMultipart sends its own packets rather than vanilla tile-description packets. */
@Pseudo
@Mixin(targets = "codechicken.multipart.TileMultipart", remap = false)
public abstract class MixinTileMultipart
{
	@Inject(method = {"loadPartList", "addPart_do", "notifyPartChange"}, at = @At("RETURN"), require = 0)
	private void distanthorizons$multipartChanged(CallbackInfo ci)
	{
		ForgeClientProxy.onMultipartUpdated((TileEntity) (Object) this);
	}

	@Inject(method = "remPart_impl", at = @At("RETURN"), require = 0)
	private void distanthorizons$multipartRemoved(CallbackInfoReturnable<?> cir)
	{
		ForgeClientProxy.onMultipartUpdated((TileEntity) (Object) this);
	}
}
