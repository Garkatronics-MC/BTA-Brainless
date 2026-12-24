package deus.brainless.task.behaviour;

import deus.brainless.body.MobBody;
import deus.brainless.task.StopReason;
import deus.brainless.task.Task;
import deus.brainless.task.TaskStatus;
import deus.brainless.utils.Timer;
import org.slf4j.Logger;

/**
 * Walks to a random nearby point for a while, then stops.
 */
public class Wander implements Task {

	private static final long DURATION_TICKS = 60;
	private static final double RADIUS = 8.0D;

	private final MobBody mob;
	private final Logger logger;
	private final Timer duration = Timer.fromTicks(DURATION_TICKS);

	private double targetX;
	private double targetZ;

	public Wander(MobBody mob, Logger logger) {
		this.mob = mob;
		this.logger = logger;
	}

	@Override
	public void start() {
		duration.reset();
		double angle = mob.random().nextDouble() * Math.PI * 2.0;
		targetX = mob.posX() + Math.cos(angle) * radius();
		targetZ = mob.posZ() + Math.sin(angle) * radius();
		logger.debug("[brainless] wander -> ({}, {})", targetX, targetZ);
	}

	@Override
	public TaskStatus tick() {
		duration.tick();
		if (duration.hasElapsed()) {
			mob.stopMoving();
			return TaskStatus.SUCCESS;
		}
		mob.navigateTo(targetX, targetZ);
		return TaskStatus.RUNNING;
	}

	protected double radius() {
		return RADIUS;
	}

	@Override
	public void stop(StopReason reason) {
		mob.stopMoving();
	}
}
