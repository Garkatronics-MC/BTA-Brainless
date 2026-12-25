package deus.brainless.task.behaviour;

import deus.brainless.body.MobBody;
import deus.brainless.task.StopReason;
import deus.brainless.task.Task;
import deus.brainless.task.TaskStatus;
import deus.brainless.utils.Timer;

/**
 * Moves a {@link MobBody} towards a destination each tick, stops it on every
 * exit and gives up when the timeout elapses (by default: failure). Subclasses
 * choose the destination and decide when the move ends.
 */
public abstract class MoveTo implements Task {

	/** Distance at which a mob has reached its target; shared with melee tasks. */
	public static final float REACH = 2.5f;

	/** A point to walk to this tick. */
	public record Waypoint(double x, double y, double z) {}

	private final MobBody mob;
	private final Timer timeout;

	protected MoveTo(MobBody mob, long timeoutTicks) {
		this.mob = mob;
		this.timeout = Timer.fromTicks(timeoutTicks);
	}

	protected final MobBody mob() { return mob; }

	protected final Timer timeout() { return timeout; }

	/** Destination for this tick; {@code null} stops moving for this step. */
	protected abstract Waypoint destination();

	/** Result that ends the move now, or {@code null} to keep moving. */
	protected TaskStatus check() { return null; }

	/** Called once when the task starts, after the timeout is reset. */
	protected void onStart() {}

	/** Result when the timeout elapses. */
	protected TaskStatus onTimeout() { return TaskStatus.FAILURE; }

	@Override
	public void start() {
		timeout.reset();
		onStart();
		steer();
	}

	@Override
	public final TaskStatus tick() {
		timeout.tick();
		TaskStatus done = check();
		if (done != null) return finish(done);
		steer();
		if (timeout.hasElapsed()) return finish(onTimeout());
		return TaskStatus.RUNNING;
	}

	private void steer() {
		Waypoint waypoint = destination();
		if (waypoint == null) {
			mob.stopMoving();
			return;
		}
		mob.navigateTo(waypoint.x(), waypoint.y(), waypoint.z());
	}

	private TaskStatus finish(TaskStatus status) {
		mob.stopMoving();
		return status;
	}

	@Override
	public void stop(StopReason reason) {
		mob.stopMoving();
	}
}
