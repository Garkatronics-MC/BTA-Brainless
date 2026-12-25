package deus.brainless.task.flow;

import deus.brainless.task.StopReason;
import deus.brainless.task.Task;
import deus.brainless.task.TaskExecution;
import deus.brainless.task.TaskStatus;

import java.util.List;
import java.util.function.Supplier;

/**
 * One execution path for tasks that run a list of steps one at a time.
 * Subclasses choose the steps, which child status moves on to the next step,
 * and the result of starting with no steps.
 */
abstract class Stepwise extends FlowTask {

	private int index;
	private TaskExecution.Child<?> current;
	private boolean started = false;

	/** Steps in order, created lazily when reached. */
	protected abstract List<Supplier<Task>> steps();

	/** Child result that advances to the next step; any other result ends this task. */
	protected abstract TaskStatus continueOn();

	/** Result when started with no steps. */
	protected abstract TaskStatus emptyResult();

	@Override
	public final void start() {
		beginExecution();
		index = 0;
		current = null;
		started = true;
		if (!steps().isEmpty()) startCurrent();
	}

	@Override
	public final TaskStatus tick() {
		if (!started) return TaskStatus.FAILURE;
		if (current == null) return emptyResult();

		TaskStatus ended = current.tick();
		if (ended == TaskStatus.RUNNING) return TaskStatus.RUNNING;
		if (ended != continueOn()) return ended;

		index++;
		if (index >= steps().size()) return ended;
		startCurrent();
		return TaskStatus.RUNNING;
	}

	@Override
	public final void stop(StopReason reason) {
		execution.cancelAll();
	}

	@Override
	public final boolean interruptible() {
		return current == null || current.canInterrupt();
	}

	private void startCurrent() {
		current = execution.start(steps().get(index).get());
	}
}
