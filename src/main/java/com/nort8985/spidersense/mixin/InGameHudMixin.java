package com.nort8985.spidersense.mixin;

import com.nort8985.spidersense.MonsterHighlighter;
import com.nort8985.spidersense.navigation.DirectionHelper;
import com.nort8985.spidersense.util.RenderGuard;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.hud.InGameHud;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.render.RenderTickCounter;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.world.GameMode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Environment(EnvType.CLIENT)
@Mixin(InGameHud.class)
public class InGameHudMixin {
	@Shadow @Final private MinecraftClient client;
	private static final Logger LOGGER = LoggerFactory.getLogger("spidersense");
	/** Rate limited failure reporting: logged at most once every five seconds. */
	private static final RenderGuard GUARD = new RenderGuard("spidersense-hud");
	/** After this many failures the overlay stays off until the next world. */
	private static final int MAX_FAILURES = 5;
	/** Set when the overlay gave up; the HUD keeps working without it. */
	private static boolean disabledAfterError;
	/** World generation the current failure history belongs to. */
	private static int guardedGeneration;

	/**
	 * {@code InGameHud#render} is declared by {@code InGameHud} in 1.21.11
	 * ({@code method_1753 (DrawContext, RenderTickCounter)}), so this target resolves.
	 *
	 * <p>Everything is wrapped: an exception escaping a HUD renderer aborts the whole GUI pass,
	 * which is how a mod makes the hotbar, the crosshair and the chat vanish together. Only
	 * {@code DrawContext} calls are used, so the deferred GUI render state, the pose stack and the
	 * scissor are left exactly as vanilla set them up.
	 */
	@Inject(method = "render", at = @At("TAIL"))
	void renderMonsterOverlay(DrawContext context, RenderTickCounter tickCounter, CallbackInfo ci) {
		if (guardedGeneration != MonsterHighlighter.worldGeneration()) {
			// A new world is a fresh chance: a failure in the previous world must not keep the
			// overlay switched off for the rest of the session.
			guardedGeneration = MonsterHighlighter.worldGeneration();
			disabledAfterError = false;
			GUARD.reset();
		}
		if (disabledAfterError) {
			return;
		}
		try {
			renderSafely(context);
		} catch (RuntimeException | LinkageError e) {
			if (GUARD.totalFailures() + 1 >= MAX_FAILURES) {
				disabledAfterError = true;
			}
			GUARD.fail(LOGGER, "SpiderSense HUD overlay failed and is skipped", e);
		}
	}

	private void renderSafely(DrawContext context) {
		MinecraftClient client = this.client;
		ClientPlayerEntity player = client.player;
		if (player == null || client.world == null || client.interactionManager == null
				|| client.interactionManager.getCurrentGameMode() != GameMode.SURVIVAL
				|| client.options.hudHidden || client.currentScreen != null) {
			return;
		}
		// The stored mob belongs to the current world by construction: MonsterHighlighter drops it
		// whenever the world object changes, and clear() also runs on every expired scan.
		MobEntity mob = MonsterHighlighter.closestMob();
		if (mob == null || !mob.isAlive()) {
			return;
		}

		double distance = MonsterHighlighter.closestDistance();
		String text = mob.getType().getName().getString()
				+ " (" + String.format(java.util.Locale.ROOT, "%.0f", distance) + "m)";

		// Compass arrow pointing from the player to the closest mob.
		double relative = DirectionHelper.relativeAngle(player.getYaw(),
				player.getX(), player.getZ(), mob.getX(), mob.getZ());

		String displayText = DirectionHelper.arrowFor(relative) + " " + text;

		TextRenderer textRenderer = client.textRenderer;
		// Measured once per frame instead of three times as before.
		int textWidth = textRenderer.getWidth(displayText);
		int x = client.getWindow().getScaledWidth() / 2 - textWidth / 2;
		int y = client.getWindow().getScaledHeight() - 50;

		context.fill(x - 2, y - 2, x + textWidth + 2, y + textRenderer.fontHeight + 2, 0x80000000);
		context.drawText(textRenderer, displayText, x, y, 0xFFFF0000, false);
	}
}
