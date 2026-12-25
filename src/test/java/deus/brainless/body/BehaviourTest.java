package deus.brainless.body;

import deus.brainless.task.StopReason;
import deus.brainless.task.TaskStatus;
import deus.brainless.task.behaviour.Approach;
import deus.brainless.task.behaviour.Attack;
import deus.brainless.task.behaviour.Flee;
import deus.brainless.task.behaviour.Recover;
import deus.brainless.task.behaviour.Wander;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

class BehaviourTest {

	private static final Logger LOGGER = LoggerFactory.getLogger(BehaviourTest.class);

	private static final class FakeMob implements MobBody {
		double x, y, z;
		float yaw;
		boolean onGround = true;
		Target target;
		double navX, navY, navZ;
		int navCount, stopCount, faceCount, attackCount;
		final Random random = new Random(7);

		@Override public Target target() { return target; }
		@Override public double posX() { return x; }
		@Override public double posY() { return y; }
		@Override public double posZ() { return z; }
		@Override public float yaw() { return yaw; }
		@Override public boolean isOnGround() { return onGround; }
		@Override public void navigateTo(double tx, double ty, double tz) { navX = tx; navY = ty; navZ = tz; navCount++; }
		@Override public void stopMoving() { stopCount++; }
		@Override public void face(Target target) { faceCount++; }
		@Override public void attack(Target target, float distance) { attackCount++; }
		@Override public Random random() { return random; }
	}

	@Test
	void approachNavigatesToTargetAndSucceedsInReach() {
		FakeMob mob = new FakeMob();
		mob.target = new MobBody.Target(10, 0, 0, true, "zombie");
		Approach task = new Approach(mob, LOGGER);

		task.start();
		assertEquals(10.0, mob.navX);
		assertEquals(TaskStatus.RUNNING, task.tick());

		mob.x = 8.0;
		assertEquals(TaskStatus.SUCCESS, task.tick());
		assertTrue(mob.stopCount > 0);
	}

	@Test
	void attackFacesAndStrikesInReachButFailsWhenTargetEscapes() {
		FakeMob mob = new FakeMob();
		mob.target = new MobBody.Target(2, 0, 0, true, "zombie");
		Attack task = new Attack(mob, LOGGER);
		task.start();
		assertEquals(TaskStatus.SUCCESS, task.tick());
		assertEquals(1, mob.faceCount);
		assertEquals(1, mob.attackCount);

		FakeMob far = new FakeMob();
		far.target = new MobBody.Target(10, 0, 0, true, "zombie");
		Attack farTask = new Attack(far, LOGGER);
		farTask.start();
		assertEquals(TaskStatus.FAILURE, farTask.tick());
		assertEquals(0, far.attackCount);
	}

	@Test
	void fleePicksPointAwayFromTargetAndSucceedsOnceFar() {
		FakeMob mob = new FakeMob();
		mob.target = new MobBody.Target(5, 0, 0, true, "zombie");
		Flee task = new Flee(mob, LOGGER);
		task.start();
		assertEquals(TaskStatus.RUNNING, task.tick());
		assertTrue(mob.navX < mob.x);
		assertEquals(0.0, mob.navZ, 1e-9);

		mob.target = new MobBody.Target(30, 0, 0, true, "zombie");
		assertEquals(TaskStatus.SUCCESS, task.tick());
	}

	@Test
	void recoverCompletesAfterDurationAndAbortsNearTarget() {
		FakeMob mob = new FakeMob();
		Recover task = new Recover(mob, 2, LOGGER);
		task.start();
		assertEquals(TaskStatus.RUNNING, task.tick());
		assertEquals(TaskStatus.SUCCESS, task.tick());

		FakeMob threatened = new FakeMob();
		threatened.target = new MobBody.Target(3, 0, 0, true, "zombie");
		Recover abort = new Recover(threatened, 5, LOGGER);
		abort.start();
		assertEquals(TaskStatus.FAILURE, abort.tick());
	}

	@Test
	void wanderNavigatesWithinRadius() {
		FakeMob mob = new FakeMob();
		Wander task = new Wander(mob, LOGGER);
		task.start();
		assertEquals(TaskStatus.RUNNING, task.tick());
		assertTrue(mob.navCount > 0);
		double distance = Math.hypot(mob.navX - mob.x, mob.navZ - mob.z);
		assertTrue(distance <= 8.0 + 1e-9);
	}

	@Test
	void approachGivesUpAfterTimeout() {
		FakeMob mob = new FakeMob();
		mob.target = new MobBody.Target(100, 0, 0, true, "zombie");
		Approach task = new Approach(mob, LOGGER);
		task.start();

		for (int tick = 1; tick < 160; tick++) {
			assertEquals(TaskStatus.RUNNING, task.tick());
		}
		assertEquals(TaskStatus.FAILURE, task.tick());
		assertTrue(mob.stopCount > 0);
	}

	@Test
	void fleeGivesUpAfterTimeout() {
		FakeMob mob = new FakeMob();
		mob.target = new MobBody.Target(0.5, 0, 0, true, "zombie");
		Flee task = new Flee(mob, LOGGER);
		task.start();

		for (int tick = 1; tick < 200; tick++) {
			assertEquals(TaskStatus.RUNNING, task.tick());
		}
		assertEquals(TaskStatus.FAILURE, task.tick());
		assertTrue(mob.stopCount > 0);
	}

	@Test
	void wanderCompletesAfterItsDuration() {
		FakeMob mob = new FakeMob();
		Wander task = new Wander(mob, LOGGER);
		task.start();

		for (int tick = 1; tick < 60; tick++) {
			assertEquals(TaskStatus.RUNNING, task.tick());
		}
		assertEquals(TaskStatus.SUCCESS, task.tick());
		assertTrue(mob.stopCount > 0);
	}

	@Test
	void absentOrDeadTargetEndsMovementAndAttackWithoutActing() {
		FakeMob mob = new FakeMob();
		mob.target = new MobBody.Target(10, 0, 0, false, "zombie");

		Approach approach = new Approach(mob, LOGGER);
		approach.start();
		assertEquals(TaskStatus.SUCCESS, approach.tick());
		assertEquals(0, mob.navCount);

		Flee flee = new Flee(mob, LOGGER);
		flee.start();
		assertEquals(TaskStatus.SUCCESS, flee.tick());

		Attack attack = new Attack(mob, LOGGER);
		attack.start();
		assertEquals(TaskStatus.SUCCESS, attack.tick());
		assertEquals(0, mob.attackCount);
	}

	@Test
	void stopReasonsDoNotLeak() {
		FakeMob mob = new FakeMob();
		Wander task = new Wander(mob, LOGGER);
		task.start();
		task.stop(StopReason.CANCELLED);
		assertTrue(mob.stopCount > 0);
	}
}
