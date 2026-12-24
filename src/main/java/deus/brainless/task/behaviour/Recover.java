package deus.brainless.task.behaviour;

import deus.brainless.body.MobBody;
import deus.brainless.task.StopReason;
import deus.brainless.task.Task;
import deus.brainless.task.TaskStatus;
import deus.brainless.utils.Timer;
import org.slf4j.Logger;

/**
 * Rests for a fixed duration. Aborts early if the target closes in.
 */
public class Recover implements Task {

	private final MobBody mob;
	private final Logger logger;
	private final Timer duration;

	public Recover(MobBody mob, long ticks, Logger logger) {
		this.mob = mob;
		this.logger = logger;
		this.duration = Timer.fromTicks(ticks);
	}

	@Override
	public void start() {
		duration.reset();
	}

	@Override
	public TaskStatus tick() {
		MobBody.Target target = mob.target();
		if (target != null && target.alive() && mob.distanceTo(target) < dangerDistance()) {
			logger.debug("[brainless] recover cancelled, target close");
			return TaskStatus.FAILURE;
		}
		duration.tick();
		return duration.hasElapsed() ? TaskStatus.SUCCESS : TaskStatus.RUNNING;
	}

	/** How close is "not safe to rest". Override per mob. */
	protected float dangerDistance() {
		return 6.0f;
	}

	@Override
	public void stop(StopReason reason) {}
}
