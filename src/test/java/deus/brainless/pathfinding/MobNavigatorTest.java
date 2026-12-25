package deus.brainless.pathfinding;

import deus.brainless.body.MobBody;
import net.minecraft.core.world.pos.TilePos;
import org.junit.jupiter.api.Test;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

class MobNavigatorTest {

	private static final Logger LOGGER = LoggerFactory.getLogger(MobNavigatorTest.class);

	private static final class FakeNavMob implements MobBody {
		double x, y, z;
		float yaw;
		boolean onGround = true;

		@Override public Target target() { return null; }
		@Override public double posX() { return x; }
		@Override public double posY() { return y; }
		@Override public double posZ() { return z; }
		@Override public float yaw() { return yaw; }
		@Override public boolean isOnGround() { return onGround; }
		@Override public void navigateTo(double tx, double ty, double tz) {}
		@Override public void stopMoving() {}
		@Override public void face(Target target) {}
		@Override public void attack(Target target, float distance) {}
		@Override public Random random() { return new Random(1); }
	}

	private static final class StraightLineNavigator extends MobNavigator {
		StraightLineNavigator(MobBody body) {
			super(body, LOGGER, List::of);
		}

		@Override protected void pathThinking() {
			// exercise straight-line intent without async pathfinder/world
		}
	}

	private static final class SyncNavigator extends MobNavigator {
		SyncNavigator(MobBody body) {
			super(body, LOGGER, List::of);
			this.async = false;
		}
	}

	@Test
	void straightLineIntentAimsForwardAndLatchesJumpUntilGrounded() {
		FakeNavMob mob = new FakeNavMob();
		StraightLineNavigator nav = new StraightLineNavigator(mob);
		nav.setTarget(new TilePos(10, 2, 0));

		MobNavigator.Intent first = nav.think();
		assertEquals(1f, first.forward(), 1e-6f);
		assertTrue(first.jumping());
		assertTrue(first.yRot() < 0 && first.yRot() > -90);

		mob.onGround = false;
		assertTrue(nav.think().jumping(), "jump latch survives leaving ground");

		mob.onGround = true;
		nav.setTarget(new TilePos(10, 0, 0));
		assertFalse(nav.think().jumping(), "a grounded level target clears the latch");
	}

	@Test
	void coordinatesTargetFloorsNegativeAxesLikeThePathStart() {
		FakeNavMob mob = new FakeNavMob();
		StraightLineNavigator nav = new StraightLineNavigator(mob);

		nav.setTarget(-3.5, 0.2, 2.9);

		assertEquals(new TilePos(-4, 0, 2), nav.getTargetTilePos().orElseThrow());
	}

	@Test
	void pathFollowingComputesAPathAndSteersTowardsTheTarget() {
		FakeNavMob mob = new FakeNavMob();
		mob.x = 0.5;
		mob.y = 0.0;
		mob.z = 0.5;
		double startDistance = 3.0;
		SyncNavigator nav = new SyncNavigator(mob);
		nav.setTarget(3.5, 0.0, 0.5);

		boolean sawPath = false;
		int firstForward = 0;
		for (int tick = 0; tick < 40; tick++) {
			MobNavigator.Intent intent = nav.think();
			sawPath |= nav.hasPath();
			if (tick == 0) firstForward = (int) Math.signum(intent.forward());
			mob.yaw = intent.yRot();
			double yawRad = Math.toRadians(intent.yRot());
			mob.x += -Math.sin(yawRad) * 0.3 * intent.forward();
			mob.z += Math.cos(yawRad) * 0.3 * intent.forward();
		}

		assertTrue(sawPath, "the navigator must compute and follow a path");
		assertEquals(1, firstForward);
		double remaining = Math.hypot(3.5 - mob.x, 0.5 - mob.z);
		assertTrue(remaining < startDistance * 0.35,
			"mob should walk towards the target, remaining=" + remaining);
	}
}
