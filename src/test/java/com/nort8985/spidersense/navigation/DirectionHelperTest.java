package com.nort8985.spidersense.navigation;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Locks down the compass-arrow maths.
 *
 * <p>These tests exist because the naive implementation (subtracting {@code -yaw} instead of
 * {@code yaw}) mirrors the arrow left-to-right: a mob to the player's right was shown as being to
 * the left. Every case below states where the player looks and where the mob is, and asserts the
 * arrow that ends up on screen.
 *
 * <p>Minecraft yaw convention: 0 = south (+Z), 90 = west (-X), -90 = east (+X), 180 = north (-Z).
 * When facing south, +X is to the left and -X is to the right.
 */
class DirectionHelperTest {
	private static final String UP = "\u2191";
	private static final String UP_RIGHT = "\u2197";
	private static final String RIGHT = "\u2192";
	private static final String DOWN_RIGHT = "\u2198";
	private static final String DOWN = "\u2193";
	private static final String DOWN_LEFT = "\u2199";
	private static final String LEFT = "\u2190";
	private static final String UP_LEFT = "\u2196";

	/** "Player at the origin looking south (+Z), mob at ..." — Minecraft yaw convention. */
	private static String arrowAhead(double yaw, double toX, double toZ) {
		return DirectionHelper.arrowFor(DirectionHelper.relativeAngle(yaw, 0, 0, toX, toZ));
	}

	@Test
	@DisplayName("bearing: +Z south, -Z north, +X east, -X west")
	void bearingFollowsMinecraftYawConvention() {
		assertEquals(0.0, DirectionHelper.bearingDegrees(0, 0, 0, 10), 1e-9, "south");
		assertEquals(180.0, Math.abs(DirectionHelper.bearingDegrees(0, 0, 0, -10)), 1e-9, "north");
		assertEquals(-90.0, DirectionHelper.bearingDegrees(0, 0, 10, 0), 1e-9, "east");
		assertEquals(90.0, DirectionHelper.bearingDegrees(0, 0, -10, 0), 1e-9, "west");
	}

	@Test
	@DisplayName("target ahead shows up arrow when looking south")
	void aheadIsUp() {
		// Mob at +Z (south), player looking south (yaw 0): straight ahead.
		assertEquals(UP, arrowAhead(0, 0, 10));
	}

	@Test
	@DisplayName("target to the player's right shows right arrow")
	void rightIsRight() {
		// Mob at -X (west). Facing south, west is to the right.
		assertEquals(RIGHT, arrowAhead(0, -10, 0));
	}

	@Test
	@DisplayName("target behind shows down arrow")
	void behindIsDown() {
		// Mob at -Z (north), player looking south: straight behind.
		assertEquals(DOWN, arrowAhead(0, 0, -10));
	}

	@Test
	@DisplayName("target to the player's left shows left arrow")
	void leftIsLeft() {
		// Mob at +X (east). Facing south, east is to the left.
		assertEquals(LEFT, arrowAhead(0, 10, 0));
	}

	@Test
	@DisplayName("diagonal targets map to diagonal arrows")
	void diagonalsMapToDiagonalArrows() {
		// Mob due south (+Z); as player yaws, the arrow rotates anticlockwise.
		assertEquals(UP_LEFT, arrowAhead(45, 0, 10));
		assertEquals(DOWN_LEFT, arrowAhead(135, 0, 10));
		assertEquals(DOWN_RIGHT, arrowAhead(-135, 0, 10));
		assertEquals(UP_RIGHT, arrowAhead(-45, 0, 10));
	}

	@Test
	@DisplayName("player turning rotates the arrow in lockstep")
	void playerTurnRotatesArrow() {
		// Mob due south of the player. As the player turns clockwise (yaw increases),
		// the relative arrow rotates anticlockwise through the sectors.
		assertEquals(UP, arrowAhead(0, 0, 10));
		assertEquals(UP_LEFT, arrowAhead(45, 0, 10));
		assertEquals(LEFT, arrowAhead(90, 0, 10));
		assertEquals(DOWN_LEFT, arrowAhead(135, 0, 10));
		assertEquals(DOWN, arrowAhead(180, 0, 10));
		assertEquals(DOWN_RIGHT, arrowAhead(-135, 0, 10));
		assertEquals(RIGHT, arrowAhead(-90, 0, 10));
		assertEquals(UP_RIGHT, arrowAhead(-45, 0, 10));
	}

	@Test
	@DisplayName("normalise clamps to [-180, 180)")
	void normalizeClamps() {
		assertEquals(0.0, DirectionHelper.normalize(0.0), 1e-9);
		assertEquals(170.0, DirectionHelper.normalize(170.0), 1e-9);
		assertEquals(-180.0, DirectionHelper.normalize(-180.0), 1e-9);
		assertEquals(-180.0, DirectionHelper.normalize(180.0), 1e-9);
		assertEquals(-170.0, DirectionHelper.normalize(190.0), 1e-9);
		assertEquals(170.0, DirectionHelper.normalize(170.0), 1e-9);
		assertEquals(0.0, DirectionHelper.normalize(360.0), 1e-9);
		assertEquals(-90.0, DirectionHelper.normalize(630.0), 1e-9);
		for (double value = -1000; value <= 1000; value += 0.5) {
			double normalised = DirectionHelper.normalize(value);
			assertTrue(normalised >= -180.0 && normalised < 180.0,
					"normalize(" + value + ") returned " + normalised);
			double turns = Math.rint((value - normalised) / 360.0);
			assertEquals(0.0, Math.abs(value - normalised - turns * 360.0), 1e-6,
					"normalize(" + value + ") changed the direction");
		}
	}

	@Test
	@DisplayName("+180 and -180 describe the same direction and show the same arrow")
	void behindIsUnambiguous() {
		assertEquals(DirectionHelper.arrowFor(-180.0), DirectionHelper.arrowFor(180.0));
		assertEquals(DOWN, DirectionHelper.arrowFor(180.0));
	}

	@Test
	@DisplayName("arrow index wraps around 8 sectors")
	void arrowIndexWraps() {
		assertEquals(0, DirectionHelper.arrowIndex(0));
		assertEquals(0, DirectionHelper.arrowIndex(22.4));
		assertEquals(1, DirectionHelper.arrowIndex(22.6));
		assertEquals(2, DirectionHelper.arrowIndex(90));
		assertEquals(4, DirectionHelper.arrowIndex(180));
		assertEquals(4, DirectionHelper.arrowIndex(-180));
		assertEquals(6, DirectionHelper.arrowIndex(-90));
		assertEquals(0, DirectionHelper.arrowIndex(359.9));
	}

	@Test
	@DisplayName("target exactly at the player does not produce NaN arrows")
	void samePositionIsSafe() {
		assertEquals(UP, arrowAhead(0, 0, 0));
	}
}
