package deus.brainless.task.behaviour;

import deus.brainless.body.MobBody;
import deus.brainless.task.TaskStatus;
import org.slf4j.Logger;

/**
 * Walks to a random nearby point for a while, then stops.
 */
public class Wander extends MoveTo {

	private static final long DURATION_TICKS = 60;
	private static final double RADIUS = 8.0D;

	private final Logger logger;
	private double targetX;
	private double targetZ;

	public Wander(MobBody mob, Logger logger) {
		super(mob, DURATION_TICKS);
		this.logger = logger;
	}

	@Override
	protected void onStart() {
		double angle = mob().random().nextDouble() * Math.PI * 2.0;
		targetX = mob().posX() + Math.cos(angle) * radius();
		targetZ = mob().posZ() + Math.sin(angle) * radius();
		logger.debug("[brainless] wander -> ({}, {})", targetX, targetZ);
	}

	@Override
	protected Waypoint destination() {
		return new Waypoint(targetX, mob().posY(), targetZ);
	}

	@Override
	protected TaskStatus onTimeout() {
		return TaskStatus.SUCCESS;
	}

	protected double radius() {
		return RADIUS;
	}
}
