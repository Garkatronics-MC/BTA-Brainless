package deus.brainless.task.behaviour;

import deus.brainless.body.MobBody;
import deus.brainless.task.StopReason;
import deus.brainless.task.Task;
import deus.brainless.task.TaskStatus;
import deus.brainless.utils.Timer;
import org.slf4j.Logger;

/**
 * Walks to the current target. Fails on timeout so the agent re-plans.
 */
public class Approach implements Task {

	private static final float REACH = 2.5f;
	private static final long TIMEOUT_TICKS = 160;

	private final MobBody mob;
	private final Logger logger;
	private final Timer timeout = Timer.fromTicks(TIMEOUT_TICKS);

	public Approach(MobBody mob, Logger logger) {
		this.mob = mob;
		this.logger = logger;
	}

	@Override
	public void start() {
		timeout.reset();
		MobBody.Target target = mob.target();
		if (target == null || !target.alive()) {
			mob.stopMoving();
			return;
		}
		mob.navigateTo(target.x(), target.y(), target.z());
	}

	@Override
	public TaskStatus tick() {
		timeout.tick();

		MobBody.Target target = mob.target();
		if (target == null || !target.alive()) {
			mob.stopMoving();
			return TaskStatus.SUCCESS;
		}
		if (mob.distanceTo(target) <= REACH) {
			mob.stopMoving();
			logger.debug("[brainless] approach reached target");
			return TaskStatus.SUCCESS;
		}

		// Re-aim as the target moves. Cheap: the navigator ignores a destination
		// that barely drifted, so this does not throw the path away every tick.
		mob.navigateTo(target.x(), target.y(), target.z());

		if (timeout.hasElapsed()) {
			mob.stopMoving();
			logger.debug("[brainless] approach gave up after {}", timeout);
			return TaskStatus.FAILURE;
		}
		return TaskStatus.RUNNING;
	}

	@Override
	public void stop(StopReason reason) {
		mob.stopMoving();
	}
}
