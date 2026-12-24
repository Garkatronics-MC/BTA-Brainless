package deus.brainless.task.behaviour;

import deus.brainless.body.MobBody;
import deus.brainless.task.StopReason;
import deus.brainless.task.Task;
import deus.brainless.task.TaskStatus;
import deus.brainless.utils.Timer;
import org.slf4j.Logger;

/**
 * Runs away from the current target. Destination is chosen once, not re-aimed.
 */
public class Flee implements Task {

	private static final long MAX_DURATION = 200;
	private static final float SAFE_DISTANCE = 10.0f;
	private static final double FLEE_DISTANCE = 12.0D;
	private static final float CLOSER_THAN = SAFE_DISTANCE * 0.6f;

	private final MobBody mob;
	private final Logger logger;
	private final Timer duration = Timer.fromTicks(MAX_DURATION);

	private double destinationX;
	private double destinationZ;

	public Flee(MobBody mob, Logger logger) {
		this.mob = mob;
		this.logger = logger;
	}

	@Override
	public void start() {
		duration.reset();
		MobBody.Target target = mob.target();
		aimAwayFrom(target != null && target.alive() ? target : null);
		logger.debug("[brainless] flee start -> ({}, {})", destinationX, destinationZ);
	}

	@Override
	public TaskStatus tick() {
		duration.tick();

		MobBody.Target target = mob.target();
		if (target == null || !target.alive()) {
			mob.stopMoving();
			return TaskStatus.SUCCESS;
		}

		if (mob.distanceTo(target) >= SAFE_DISTANCE) {
			mob.stopMoving();
			logger.debug("[brainless] flee done, target far");
			return TaskStatus.SUCCESS;
		}

		if (mob.distanceTo(target) < CLOSER_THAN || arrived()) {
			aimAwayFrom(target);
		}

		mob.navigateTo(destinationX, destinationZ);

		if (duration.hasElapsed()) {
			mob.stopMoving();
			logger.debug("[brainless] flee gave up after {}", duration);
			return TaskStatus.FAILURE;
		}
		return TaskStatus.RUNNING;
	}

	private boolean arrived() {
		double dx = mob.posX() - destinationX;
		double dz = mob.posZ() - destinationZ;
		return dx * dx + dz * dz < 4.0D;
	}

	private void aimAwayFrom(MobBody.Target target) {
		if (target == null) {
			destinationX = mob.posX();
			destinationZ = mob.posZ();
			return;
		}
		double dx = mob.posX() - target.x();
		double dz = mob.posZ() - target.z();
		double length = Math.hypot(dx, dz);
		if (length < 1e-4) {
			// Standing on top of it: any direction will do.
			destinationX = mob.posX() + FLEE_DISTANCE;
			destinationZ = mob.posZ();
			return;
		}
		destinationX = mob.posX() + dx / length * FLEE_DISTANCE;
		destinationZ = mob.posZ() + dz / length * FLEE_DISTANCE;
	}

	@Override
	public void stop(StopReason reason) {
		mob.stopMoving();
	}
}
