package deus.brainless.task.flow;

import deus.brainless.task.StopReason;
import deus.brainless.task.Task;
import deus.brainless.task.TaskExecution;
import deus.brainless.task.TaskStatus;

import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** Runs tasks in parallel; ALL needs every success, ANY needs one. */
public class Parallel implements Task {

	public enum Policy { ALL, ANY }

	private final List<Supplier<Task>> children;
	private final Policy policy;
	private Consumer<Throwable> errorHandler = Throwable::printStackTrace;
	private TaskExecution execution = new TaskExecution();

	public Parallel(Policy policy, List<Supplier<Task>> children) {
		this.policy = policy;
		this.children = List.copyOf(children);
	}

	@SafeVarargs
	public static Parallel all(Supplier<Task>... children) {
		return new Parallel(Policy.ALL, List.of(children));
	}

	@SafeVarargs
	public static Parallel any(Supplier<Task>... children) {
		return new Parallel(Policy.ANY, List.of(children));
	}

	@Override
	public void bindErrors(Consumer<Throwable> errorHandler) {
		this.errorHandler = Objects.requireNonNull(errorHandler, "errorHandler");
	}

	@Override
	public void start() {
		execution = new TaskExecution(errorHandler);
		for (Supplier<Task> c : children) {
			execution.start(c.get());
		}
	}

	@Override
	public TaskStatus tick() {
		List<TaskExecution.Child<?>> runs = execution.children();
		if (runs.isEmpty()) return TaskStatus.SUCCESS;

		int succeeded = 0, failed = 0;
		for (TaskExecution.Child<?> run : runs) {
			TaskStatus s = execution.tick(run);   // already-finished children return their result
			if (s == TaskStatus.SUCCESS) succeeded++;
			else if (s == TaskStatus.FAILURE) failed++;
		}

		if (policy == Policy.ALL) {
			if (failed > 0) return TaskStatus.FAILURE;
			if (succeeded == runs.size()) return TaskStatus.SUCCESS;
		} else {
			if (succeeded > 0) return TaskStatus.SUCCESS;
			if (failed == runs.size()) return TaskStatus.FAILURE;
		}
		return TaskStatus.RUNNING;
	}

	@Override
	public void stop(StopReason reason) {
		execution.cancelAll();
	}

	@Override
	public boolean interruptible() {
		return execution.canInterruptAll();
	}
}
