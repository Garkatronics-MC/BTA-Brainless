package deus.brainless.task.flow;

import deus.brainless.task.StopReason;
import deus.brainless.task.Task;
import deus.brainless.task.TaskExecution;
import deus.brainless.task.TaskStatus;

import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** Tries options in order until one succeeds. */
public class Fallback implements Task {
	private final List<Supplier<Task>> options;
	private Consumer<Throwable> errorHandler = Throwable::printStackTrace;
	private TaskExecution execution = new TaskExecution();
	private int index;
	private TaskExecution.Child<?> current;

	public Fallback(List<Supplier<Task>> options) {
		this.options = List.copyOf(options);
	}

	@SafeVarargs
	public static Fallback of(Supplier<Task>... options) {
		return new Fallback(List.of(options));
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
		if (!options.isEmpty()) startOption();
	}

	@Override
	public TaskStatus tick() {
		if (current == null) return TaskStatus.FAILURE;

		TaskStatus s = execution.tick(current);
		if (s == TaskStatus.SUCCESS) return TaskStatus.SUCCESS;
		if (s == TaskStatus.FAILURE) {
			if (++index >= options.size()) return TaskStatus.FAILURE;
			startOption();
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

	private void startOption() {
		current = execution.start(options.get(index).get());
	}
}
