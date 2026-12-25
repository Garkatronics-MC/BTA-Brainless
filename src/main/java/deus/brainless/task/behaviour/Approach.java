package deus.brainless.task.behaviour;

import deus.brainless.body.MobBody;
import deus.brainless.task.TaskStatus;
import org.slf4j.Logger;

/**
 * Walks to the current target. Fails on timeout so the agent re-plans.
 */
public class Approach extends MoveTo {

	private static final long TIMEOUT_TICKS = 160;

	private final Logger logger;

	public Approach(MobBody mob, Logger logger) {
		super(mob, TIMEOUT_TICKS);
		this.logger = logger;
	}

	@Override
	protected TaskStatus check() {
		MobBody.Target target = mob().liveTarget();
		if (target == null) return TaskStatus.SUCCESS;
		if (mob().distanceTo(target) <= REACH) {
			logger.debug("[brainless] approach reached target");
			return TaskStatus.SUCCESS;
		}
		return null;
	}

	@Override
	protected Waypoint destination() {
		MobBody.Target target = mob().liveTarget();
		return target == null ? null : new Waypoint(target.x(), target.y(), target.z());
	}

	@Override
	protected TaskStatus onTimeout() {
		logger.debug("[brainless] approach gave up after {}", timeout());
		return TaskStatus.FAILURE;
	}
}
