package deus.brainless.task.flow;

import deus.brainless.task.StopReason;
import deus.brainless.task.Task;
import deus.brainless.task.TaskExecution;
import deus.brainless.task.TaskStatus;

import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Supplier;

public class Retry implements Task {
	private final Supplier<Task> factory;
	private final int maxAttempts;
	private Consumer<Throwable> errorHandler = Throwable::printStackTrace;
	private TaskExecution execution = new TaskExecution();
	private int attempt;
	private TaskExecution.Child<?> current;

	public Retry(Supplier<Task> factory, int maxAttempts) {
		if (maxAttempts < 1) throw new IllegalArgumentException("maxAttempts must be >= 1");
		this.factory = factory;
		this.maxAttempts = maxAttempts;
	}

	@Override
	public void bindErrors(Consumer<Throwable> errorHandler) {
		this.errorHandler = Objects.requireNonNull(errorHandler, "errorHandler");
	}

	@Override
	public void start() {
		execution = new TaskExecution(errorHandler);
		attempt = 1;
		begin();
	}

	@Override
	public TaskStatus tick() {
		TaskStatus s = execution.tick(current);
		if (s == TaskStatus.FAILURE) {
			if (attempt >= maxAttempts) return TaskStatus.FAILURE;
			attempt++;
			begin();
			return TaskStatus.RUNNING;
		}
		return s;
	}

	@Override
	public void stop(StopReason reason) {
		execution.cancelAll();
	}

	@Override
	public boolean interruptible() {
		return current == null || execution.canInterrupt(current);
	}

	private void begin() {
		current = execution.start(factory.get());
	}
}
