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
import net.minecraft.client.render.RenderTickCounter;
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
    /** After this many failures the overlay stays off for the rest of the session. */
    private static final int MAX_FAILURES = 5;
    /** Set when the overlay gave up; the HUD keeps working without it. */
    private static boolean disabledAfterError;

    @Inject(method = "render", at = @At("TAIL"))
    void renderMonsterOverlay(DrawContext context, RenderTickCounter tickCounter, CallbackInfo ci) {
        if (disabledAfterError) {
            return;
        }
        try {
            renderSafely(context, tickCounter);
        } catch (RuntimeException | LinkageError e) {
            if (GUARD.totalFailures() + 1 >= MAX_FAILURES) {
                disabledAfterError = true;
            }
            GUARD.fail(LOGGER, "SpiderSense HUD overlay failed and is skipped", e);
        }
    }

    private void renderSafely(DrawContext context, RenderTickCounter tickCounter) {
        if (client.player == null || client.world == null || client.interactionManager == null
                || client.interactionManager.getCurrentGameMode() != net.minecraft.world.GameMode.SURVIVAL
                || client.options.hudHidden || client.currentScreen != null) {
            return;
        }
        if (MonsterHighlighter.closestMob == null || !MonsterHighlighter.closestMob.isAlive()) {
            return;
        }
        String mobName = MonsterHighlighter.closestMob.getType().getName().getString();
        String text = mobName + " (" + String.format("%.0f", MonsterHighlighter.closestDistance) + "m)";

        // Compass arrow pointing from the player to the closest mob.
        double relative = DirectionHelper.relativeAngle(
                client.player.getYaw(),
                client.player.getX(), client.player.getZ(),
                MonsterHighlighter.closestMob.getX(), MonsterHighlighter.closestMob.getZ());
        String arrow = DirectionHelper.arrowFor(relative);

        String displayText = arrow + " " + text;

        TextRenderer textRenderer = client.textRenderer;
        int screenWidth = client.getWindow().getScaledWidth();
        int x = screenWidth / 2 - textRenderer.getWidth(displayText) / 2;
        int y = client.getWindow().getScaledHeight() - 50;

        context.fill(x - 2, y - 2, x + textRenderer.getWidth(displayText) + 2, y + textRenderer.fontHeight + 2, 0x80000000);
        context.drawText(textRenderer, displayText, x, y, 0xFFFF0000, false);
    }
}
