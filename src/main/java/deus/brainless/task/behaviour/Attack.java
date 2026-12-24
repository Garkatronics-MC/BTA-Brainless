package deus.brainless.task.behaviour;

import deus.brainless.body.MobBody;
import deus.brainless.task.StopReason;
import deus.brainless.task.Task;
import deus.brainless.task.TaskStatus;
import org.slf4j.Logger;

/**
 * Swings at the current target once it is in reach. Fails if target walks out of range.
 */
public class Attack implements Task {

	private static final float REACH = 2.5f;
	private static final float GIVE_UP_BEYOND = 4.0f;

	private final MobBody mob;
	private final Logger logger;

	public Attack(MobBody mob, Logger logger) {
		this.mob = mob;
		this.logger = logger;
	}

	@Override
	public void start() {}

	@Override
	public TaskStatus tick() {
		MobBody.Target target = mob.target();
		if (target == null || !target.alive()) return TaskStatus.SUCCESS;

		float distance = (float) mob.distanceTo(target);
		mob.face(target);

		if (distance <= REACH) {
			mob.attack(target, distance);
			logger.debug("[brainless] strike hit {} dist={}", target.name(), distance);
			return TaskStatus.SUCCESS;
		}

		if (distance > GIVE_UP_BEYOND) {
			logger.debug("[brainless] strike lost target dist={}", distance);
			return TaskStatus.FAILURE;
		}
		return TaskStatus.RUNNING;
	}

	@Override
	public void stop(StopReason reason) {}
}
