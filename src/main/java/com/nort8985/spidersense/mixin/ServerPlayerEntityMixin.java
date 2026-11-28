package com.nort8985.spidersense.mixin;

import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.entity.mob.SlimeEntity;
import net.minecraft.entity.mob.HostileEntity;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;
import net.minecraft.world.GameMode;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Environment(EnvType.SERVER)
@Mixin(ServerPlayerEntity.class)
public abstract class ServerPlayerEntityMixin extends Entity {
    private static final int GLOW_DURATION = 40;          // 2 seconds
    private static final int GLOW_REFRESH_THRESHOLD = 20; // only re-apply when the glow is about to run out

    public ServerPlayerEntityMixin(EntityType<?> type, World world) { super(type, world); }

    @Inject(method = "tick", at = @At("HEAD"))
    void highlight(CallbackInfo ci) {
        ServerPlayerEntity player = (ServerPlayerEntity) (Object) this;
        World world = player.getEntityWorld();
        if (world != null && player.getGameMode() == GameMode.SURVIVAL) {
            var pos = new Vec3d(player.getX(), player.getY(), player.getZ());
            var entities = world.getEntitiesByClass(MobEntity.class, new Box(pos.getX() - 16, pos.getY() - 8, pos.getZ() - 16, pos.getX() + 16, pos.getY() + 8, pos.getZ() + 16), e -> (e instanceof HostileEntity && ((HostileEntity) e).canSee(player)) || (e instanceof SlimeEntity && e.canSee(player)));
            for (MobEntity entity : entities) {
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
}
