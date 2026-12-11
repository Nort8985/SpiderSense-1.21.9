package com.nort8985.spidersense;

import com.nort8985.spidersense.util.RenderGuard;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.util.math.Box;
import net.minecraft.world.GameMode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Client-side per-tick scan that feeds {@link MonsterHighlighter}.
 *
 * <p>Runs from {@code MinecraftClient#tick} (see {@code MinecraftClientMixin}) instead of from a
 * {@code ClientPlayerEntity#tick} injection: in Minecraft 1.21.11 {@code ClientPlayerEntity} does
 * not declare {@code tick()} any more - it inherits it - and Mixin selects targets by scanning the
 * methods <em>present in the target class</em>, so an injection into an inherited method never
 * applies and the mod crashes while the game is starting. {@code MinecraftClient#tick()} is
 * declared, runs once per client tick on the client thread and happens after the player has been
 * ticked, so it gives the same cadence and fresher positions.
 */
@Environment(EnvType.CLIENT)
public final class HighlightScanner {
	/** Horizontal / vertical reach of the scan, in blocks. */
	private static final double RANGE_XZ = 16.0D;
	private static final double RANGE_Y = 8.0D;

	private static final Logger LOGGER = LoggerFactory.getLogger("spidersense");
	private static final RenderGuard GUARD = new RenderGuard("spidersense-scan");

	/**
	 * The world the previous tick saw. Replaced every tick, so it never keeps an old world alive;
	 * it only exists to notice "the world object changed" (rejoin, dimension change, singleplayer
	 * host migration).
	 */
	private static ClientWorld lastWorld;

	private HighlightScanner() {
	}

	/** Called once per client tick, after the world and the player have ticked. */
	public static void onClientTick(MinecraftClient client) {
		try {
			scanSafely(client);
		} catch (RuntimeException | LinkageError e) {
			// A failed scan must never reach the client tick loop: there the game answers with a
			// crash screen instead of a missing overlay.
			MonsterHighlighter.clear();
			GUARD.fail(LOGGER, "SpiderSense scan failed, highlight state reset", e);
		}
	}

	private static void scanSafely(MinecraftClient client) {
		ClientWorld world = client.world;
		if (world != lastWorld) {
			// Leaving a world, joining one, or changing dimension: nothing carried over is valid.
			lastWorld = world;
			MonsterHighlighter.onWorldChange();
			GUARD.reset();
		}
		ClientPlayerEntity player = client.player;
		if (world == null || player == null || client.interactionManager == null) {
			MonsterHighlighter.clear();
			return;
		}
		if (client.interactionManager.getCurrentGameMode() != GameMode.SURVIVAL) {
			MonsterHighlighter.expire();
			return;
		}

		Box area = new Box(
				player.getX() - RANGE_XZ, player.getY() - RANGE_Y, player.getZ() - RANGE_XZ,
				player.getX() + RANGE_XZ, player.getY() + RANGE_Y, player.getZ() + RANGE_XZ);
		MonsterHighlighter.scan(world, player, area);
	}

	/** How many scans failed without being reported. Useful in diagnostics and tests. */
	public static int suppressedFailures() {
		return GUARD.suppressedFailures();
	}
}
