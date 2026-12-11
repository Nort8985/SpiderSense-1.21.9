package com.nort8985.spidersense.mixin;

import com.nort8985.spidersense.MonsterHighlighter;
import com.nort8985.spidersense.util.RenderGuard;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.world.World;
import net.minecraft.util.math.Box;
import net.minecraft.world.GameMode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Server side half of the feature: gives the mobs that can see a player the glowing effect, so the
 * highlight is also visible to other players on a dedicated server.
 *
 * <p>Targets {@code ServerPlayerEntity#playerTick()} ({@code method_14226}). {@code tick()} is
 * <em>not</em> declared by {@code ServerPlayerEntity} in Minecraft 1.21.11 - it is inherited from
 * {@code Entity} - and Mixin only matches methods that exist in the target class, so a
 * {@code method = "tick"} injection here fails to resolve and crashes the server while mixins are
 * being applied. {@code playerTick()} is the per-player tick callback {@code ServerWorld} invokes
 * for every {@code ServerPlayerEntity}, which is exactly the intended cadence.
 *
 * <p>The world comes from a {@code @Shadow} of {@code Entity#world} ({@code field_6002}). In
 * 1.21.11 there is no usable getter: {@code Entity.getWorld()} was dropped (only {@code setWorld}
 * is mapped) and {@code ServerPlayerEntity.getServerWorld()} exists in the mappings but is not
 * public, so {@code player.getServerWorld()} is a compile error. Shadowing the field is what Mixin
 * is for: the mixin is merged into the target class, so the field is reachable, and the refmap keeps
 * the name correct across remapping.
 *
 * <p>Applied only when a dedicated server loads the mod (the {@code server} section of
 * {@code spidersense.mixins.json}); it is not used in singleplayer, where the client side mixin
 * already draws the outline locally.
 */
@Environment(EnvType.SERVER)
@Mixin(ServerPlayerEntity.class)
public abstract class ServerPlayerEntityMixin {
    /** {@code Entity#world}; always a {@link ServerWorld} for a server player. */
    @Shadow
    protected World world;
    private static final int GLOW_DURATION = 40;          // 2 seconds
    private static final int GLOW_REFRESH_THRESHOLD = 20; // only re-apply when the glow is about to run out
    /** Horizontal / vertical reach of the scan, in blocks. Mirrors {@code HighlightScanner}. */
    private static final double RANGE_XZ = 16.0D;
    private static final double RANGE_Y = 8.0D;

    private static final Logger LOGGER = LoggerFactory.getLogger("spidersense");
    private static final RenderGuard GUARD = new RenderGuard("spidersense-server-glow");

    @Inject(method = "playerTick", at = @At("TAIL"))
    void highlight(CallbackInfo ci) {
        try {
            glowNearbyMobs();
        } catch (RuntimeException | LinkageError e) {
            // An exception thrown from a player tick aborts the whole server tick and disconnects
            // everyone; a missing glow effect is not worth that.
            GUARD.fail(LOGGER, "SpiderSense server glow scan failed, skipped", e);
        }
    }

    private void glowNearbyMobs() {
        ServerPlayerEntity player = (ServerPlayerEntity) (Object) this;
        if (!(world instanceof ServerWorld serverWorld)) {
            return;
        }
        if (player.getGameMode() != GameMode.SURVIVAL) {
            return;
        }
        Box area = new Box(
                player.getX() - RANGE_XZ, player.getY() - RANGE_Y, player.getZ() - RANGE_XZ,
                player.getX() + RANGE_XZ, player.getY() + RANGE_Y, player.getZ() + RANGE_XZ);
        for (MobEntity entity : serverWorld.getEntitiesByClass(MobEntity.class, area,
                mob -> mob.isAlive() && MonsterHighlighter.isTracked(mob, player))) {
            // Refresh a short glow instead of a 60-second one every tick:
            // it stays on while the mob sees you and fades ~2s after it loses sight.
            // Skip the call when the effect still has enough time to avoid resending packets every tick.
            StatusEffectInstance current = entity.getStatusEffect(StatusEffects.GLOWING);
            if (current == null || current.getDuration() < GLOW_REFRESH_THRESHOLD) {
                entity.addStatusEffect(new StatusEffectInstance(StatusEffects.GLOWING, GLOW_DURATION));
            }
        }
    }
}
