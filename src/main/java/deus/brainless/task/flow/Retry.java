package deus.brainless.task.flow;

import deus.brainless.task.Task;
import deus.brainless.task.TaskStatus;

import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.function.Supplier;

/** Repeats a task until it succeeds or the attempts run out. */
public class Retry extends Stepwise {

	private final List<Supplier<Task>> attempts;

	public Retry(Supplier<Task> factory, int maxAttempts) {
		if (maxAttempts < 1) throw new IllegalArgumentException("maxAttempts must be >= 1");
		this.attempts = List.copyOf(Collections.nCopies(maxAttempts, Objects.requireNonNull(factory, "factory")));
	}

	@Override
	protected List<Supplier<Task>> steps() {
		return attempts;
	}

	@Override
	protected TaskStatus continueOn() {
		return TaskStatus.FAILURE;
	}

	@Override
	protected TaskStatus emptyResult() {
		return TaskStatus.FAILURE;
	}
}
