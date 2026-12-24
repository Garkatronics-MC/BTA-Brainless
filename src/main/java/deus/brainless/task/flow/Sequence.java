package deus.brainless.task.flow;

import deus.brainless.task.StopReason;
import deus.brainless.task.Task;
import deus.brainless.task.TaskExecution;
import deus.brainless.task.TaskStatus;

import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Supplier;

public class Sequence implements Task {
	private final List<Supplier<Task>> steps;
	private Consumer<Throwable> errorHandler = Throwable::printStackTrace;
	private TaskExecution execution = new TaskExecution();
	private int index;
	private TaskExecution.Child<?> current;

	public Sequence(List<Supplier<Task>> steps) {
		this.steps = List.copyOf(steps);
	}

	@SafeVarargs
	public static Sequence of(Supplier<Task>... steps) {
		return new Sequence(List.of(steps));
	}

	@Override
	public void bindErrors(Consumer<Throwable> errorHandler) {
		this.errorHandler = Objects.requireNonNull(errorHandler, "errorHandler");
	}

	@Override
	public void start() {
		execution = new TaskExecution(errorHandler);
		index = 0;
		current = null;
		if (!steps.isEmpty()) startStep();
	}

	@Override
	public TaskStatus tick() {
		if (current == null) return TaskStatus.SUCCESS;   // sin pasos

		TaskStatus s = execution.tick(current);
		if (s == TaskStatus.FAILURE) return TaskStatus.FAILURE;
		if (s == TaskStatus.SUCCESS) {
			if (++index >= steps.size()) return TaskStatus.SUCCESS;
			startStep();
		}
		return TaskStatus.RUNNING;
	}

	@Override
	public void stop(StopReason reason) {
		execution.cancelAll();
	}

	@Override
	public boolean interruptible() {
		return current == null || execution.canInterrupt(current);
	}

	private void startStep() {
		current = execution.start(steps.get(index).get());
	}
}
