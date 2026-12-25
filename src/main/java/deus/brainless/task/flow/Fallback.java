package deus.brainless.task.flow;

import deus.brainless.task.Task;
import deus.brainless.task.TaskStatus;

import java.util.List;
import java.util.function.Supplier;

/** Tries options in order until one succeeds. */
public class Fallback extends Stepwise {

	private final List<Supplier<Task>> options;

	public Fallback(List<Supplier<Task>> options) {
		this.options = List.copyOf(options);
	}

	@SafeVarargs
	public static Fallback of(Supplier<Task>... options) {
		return new Fallback(List.of(options));
	}

	@Override
	protected List<Supplier<Task>> steps() {
		return options;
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
