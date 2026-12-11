package com.nort8985.spidersense.mixin;

import com.nort8985.spidersense.HighlightScanner;
import com.nort8985.spidersense.MonsterHighlighter;
import net.minecraft.client.MinecraftClient;
import net.minecraft.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(MinecraftClient.class)
public class MinecraftClientMixin {
	/**
	 * Drives the highlight scan once per client tick.
	 *
	 * <p>{@code MinecraftClient#tick()} is declared by {@code MinecraftClient} itself
	 * ({@code method_1574}), which is what Mixin requires; injecting into an inherited method does
	 * not resolve.
	 */
	@Inject(method = "tick", at = @At("TAIL"))
	void tickScan(CallbackInfo ci) {
		HighlightScanner.onClientTick((MinecraftClient) (Object) this);
	}

	@Inject(method = "hasOutline", at = @At("RETURN"), cancellable = true)
	void outline(Entity entity, CallbackInfoReturnable<Boolean> cir) {
		// Runs for every visible entity on every frame: the lookup must stay O(1) and allocation
		// free, and nothing here may throw, or the frame is lost with the rest of the HUD.
		if (MonsterHighlighter.contains(entity)) {
			cir.setReturnValue(true);
		}
	}
}
