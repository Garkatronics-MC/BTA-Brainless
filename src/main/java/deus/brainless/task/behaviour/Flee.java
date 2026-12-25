package deus.brainless.task.behaviour;

import deus.brainless.body.MobBody;
import deus.brainless.task.TaskStatus;
import org.slf4j.Logger;

/**
 * Runs away from the current target: picks a point away from it and re-aims
 * when the target closes in or the point is reached.
 */
public class Flee extends MoveTo {

	private static final long MAX_DURATION = 200;
	private static final float SAFE_DISTANCE = 10.0f;
	private static final double FLEE_DISTANCE = 12.0D;
	private static final float CLOSER_THAN = SAFE_DISTANCE * 0.6f;

	private final Logger logger;
	private double destinationX;
	private double destinationZ;

	public Flee(MobBody mob, Logger logger) {
		super(mob, MAX_DURATION);
		this.logger = logger;
	}

	@Override
	protected void onStart() {
		aimAwayFrom(mob().liveTarget());
		logger.debug("[brainless] flee start -> ({}, {})", destinationX, destinationZ);
	}

	@Override
	protected TaskStatus check() {
		MobBody.Target target = mob().liveTarget();
		if (target == null) return TaskStatus.SUCCESS;
		if (mob().distanceTo(target) >= SAFE_DISTANCE) {
			logger.debug("[brainless] flee done, target far");
			return TaskStatus.SUCCESS;
		}
		if (mob().distanceTo(target) < CLOSER_THAN || arrived()) {
			aimAwayFrom(target);
		}
		return null;
	}

	@Override
	protected Waypoint destination() {
		return new Waypoint(destinationX, mob().posY(), destinationZ);
	}

	@Override
	protected TaskStatus onTimeout() {
		logger.debug("[brainless] flee gave up after {}", timeout());
		return TaskStatus.FAILURE;
	}

	private boolean arrived() {
		double dx = mob().posX() - destinationX;
		double dz = mob().posZ() - destinationZ;
		return dx * dx + dz * dz < 4.0D;
	}

	private void aimAwayFrom(MobBody.Target target) {
		if (target == null) {
			destinationX = mob().posX();
			destinationZ = mob().posZ();
			return;
		}
		double dx = mob().posX() - target.x();
		double dz = mob().posZ() - target.z();
		double length = Math.hypot(dx, dz);
		if (length < 1e-4) {
			// Standing on top of it: any direction will do.
			destinationX = mob().posX() + FLEE_DISTANCE;
			destinationZ = mob().posZ();
			return;
		}
		destinationX = mob().posX() + dx / length * FLEE_DISTANCE;
		destinationZ = mob().posZ() + dz / length * FLEE_DISTANCE;
	}
}
