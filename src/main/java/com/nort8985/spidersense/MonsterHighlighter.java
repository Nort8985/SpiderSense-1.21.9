package com.nort8985.spidersense;

import net.minecraft.entity.Entity;
import net.minecraft.entity.mob.HostileEntity;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.entity.mob.SlimeEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.util.math.Box;
import net.minecraft.world.World;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Shared highlight state and the mob selection rule.
 *
 * <p>Deliberately free of {@code net.minecraft.client} references: the same rule is used by the
 * client-side scan ({@link HighlightScanner}) and by the dedicated-server mixin
 * ({@code ServerPlayerEntityMixin}). A class that imported client classes here would fail to link
 * on a dedicated server, where {@code MinecraftClient} does not exist.
 *
 * <p>All fields are touched from a single thread on each side: the client thread on the client,
 * the server thread on a dedicated server. The client and the server instance of this class are
 * never alive at the same time inside one JVM in a way that would need synchronisation, and the
 * getters only ever read whole references, so no torn state is possible.
 */
public final class MonsterHighlighter {
	/** How many ticks a scan result stays valid after the last successful scan. */
	public static final int DURATION_TICKS = 20;

	/**
	 * Entity ids of the mobs the last scan matched.
	 *
	 * <p>Ids instead of entity references on purpose: {@code MinecraftClient#hasOutline} is asked
	 * about every visible entity every frame, so a {@code List.contains} here was an O(n) scan in
	 * the render loop, and holding {@code Entity} references kept the previous {@code ClientWorld}
	 * alive after leaving a world.
	 *
	 * <p>Not synchronised, and that is deliberate: the scan runs from {@code MinecraftClient#tick}
	 * and the lookup from {@code hasOutline}, and in 1.21.11 both are the same main/render thread.
	 * Adding a lock here would put monitor traffic on a per-entity, per-frame path for no benefit.
	 * The set is only ever mutated between frames, never during one.
	 */
	private static final Set<Integer> highlightedIds = new HashSet<>();

	private static int duration = -1;
	private static MobEntity closestMob;
	private static double closestDistance = Double.MAX_VALUE;

	/**
	 * Bumped whenever the tracked world changes. Other classes compare a remembered value against it
	 * to notice "we left that world" without holding a strong reference of their own.
	 */
	private static int worldGeneration;

	private MonsterHighlighter() {
	}

	/**
	 * The mod's selection rule: hostile mobs that can see the player, plus slimes that can see it.
	 *
	 * <p>{@code canSee} lives on {@code LivingEntity} in 1.21.11, not on {@code Entity}.
	 */
	public static boolean isTracked(Entity entity, PlayerEntity viewer) {
		if (!(entity instanceof MobEntity) || entity == viewer) {
			return false;
		}
		if (entity instanceof HostileEntity) {
			return ((HostileEntity) entity).canSee(viewer);
		}
		return entity instanceof SlimeEntity && ((MobEntity) entity).canSee(viewer);
	}

	/**
	 * One scan around {@code player}. Returns the number of matches; the result is also stored in
	 * this class for {@link #contains(Entity)} and {@link #closestMob()}.
	 */
	public static int scan(World world, PlayerEntity player, Box area) {
		List<MobEntity> found = world.getEntitiesByClass(MobEntity.class, area,
				mob -> mob.isAlive() && isTracked(mob, player));
		if (found.isEmpty()) {
			if (duration <= 0) {
				clear();
			} else {
				duration--;
			}
			return 0;
		}

		duration = DURATION_TICKS;
		highlightedIds.clear();

		MobEntity closest = null;
		double minSquared = Double.MAX_VALUE;
		double px = player.getX();
		double py = player.getY();
		double pz = player.getZ();
		for (MobEntity mob : found) {
			highlightedIds.add(mob.getId());
			double dx = mob.getX() - px;
			double dy = mob.getY() - py;
			double dz = mob.getZ() - pz;
			double squared = dx * dx + dy * dy + dz * dz;
			if (squared < minSquared) {
				minSquared = squared;
				closest = mob;
			}
		}
		closestMob = closest;
		closestDistance = closest == null ? Double.MAX_VALUE : Math.sqrt(minSquared);
		return found.size();
	}

	/** Ages the stored result by one tick when nothing was found. */
	public static void expire() {
		if (duration <= 0) {
			clear();
		} else {
			duration--;
		}
	}

	/** Whether this entity should get an outline right now. */
	public static boolean contains(Entity entity) {
		return entity != null && highlightedIds.contains(entity.getId());
	}

	/** Drops every remembered entity and marks the stored scan as empty. */
	public static void clear() {
		highlightedIds.clear();
		duration = -1;
		closestMob = null;
		closestDistance = Double.MAX_VALUE;
	}

	/** Forgets everything that belongs to a world and starts a new generation. */
	public static void onWorldChange() {
		clear();
		worldGeneration++;
	}

	public static int worldGeneration() {
		return worldGeneration;
	}

	public static MobEntity closestMob() {
		return closestMob;
	}

	public static double closestDistance() {
		return closestDistance;
	}

	public static int duration() {
		return duration;
	}
}
