package deus.brainless.task.flow;

import deus.brainless.task.Task;
import deus.brainless.task.TaskStatus;

import java.util.List;
import java.util.function.Supplier;

public class Sequence extends Stepwise {

	private final List<Supplier<Task>> steps;

	public Sequence(List<Supplier<Task>> steps) {
		this.steps = List.copyOf(steps);
	}

	@SafeVarargs
	public static Sequence of(Supplier<Task>... steps) {
		return new Sequence(List.of(steps));
	}

	@Override
	protected List<Supplier<Task>> steps() {
		return steps;
	}

	@Override
	protected TaskStatus continueOn() {
		return TaskStatus.SUCCESS;
	}

	@Override
	protected TaskStatus emptyResult() {
		return TaskStatus.SUCCESS;
	}
}
