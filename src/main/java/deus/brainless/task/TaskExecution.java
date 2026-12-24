package deus.brainless.task;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * Owns the lifecycle of task runs: child creation and start, ticking,
 * cancellation, interruption checks, elapsed ticks, and conversion of runtime
 * exceptions into a failed stop. Errors are reported through the handler
 * injected into this execution scope.
 */
public final class TaskExecution {

	private final Consumer<Throwable> errorHandler;
	private final List<Child<?>> children = new ArrayList<>();

	public TaskExecution() {
		this(Throwable::printStackTrace);
	}

	public TaskExecution(Consumer<Throwable> errorHandler) {
		this.errorHandler = Objects.requireNonNull(errorHandler, "errorHandler");
	}

	public <O> Child<O> start(Task task, O origin) {
		Child<O> child = new Child<>(Objects.requireNonNull(task, "task"), origin, errorHandler);
		children.add(child);
		child.start();
		return child;
	}

	public Child<Void> start(Task task) {
		return start(task, null);
	}

	public TaskStatus tick(Child<?> child) {
		return child.tick();
	}

	public void cancel(Child<?> child) {
		child.cancel();
	}

	public void cancelAll() {
		for (Child<?> child : List.copyOf(children)) child.cancel();
	}

	public boolean canInterrupt(Child<?> child) {
		return child.canInterrupt();
	}

	public boolean canInterruptAll() {
		for (Child<?> child : children) {
			if (!child.canInterrupt()) return false;
		}
		return true;
	}

	public List<Child<?>> children() {
		return List.copyOf(children);
	}

	public static final class Child<O> {
		private final Task task;
		private final O origin;
		private final Consumer<Throwable> errorHandler;
		private long ticks = 0;
		private StopReason endedBy = null;
		private boolean started = false;

		private Child(Task task, O origin, Consumer<Throwable> errorHandler) {
			this.task = task;
			this.origin = origin;
			this.errorHandler = errorHandler;
		}

		private void start() {
			try {
				task.bindErrors(errorHandler);
				task.start();
				this.started = true;
			} catch (RuntimeException e) {
				errorHandler.accept(e);
				finish(StopReason.FAILED);
			}
		}

		private TaskStatus tick() {
			if (!isRunning()) return resultOf(endedBy);

			ticks++;
			TaskStatus status;
			try {
				status = task.tick();
			} catch (RuntimeException e) {
				errorHandler.accept(e);
				finish(StopReason.FAILED);
				return TaskStatus.FAILURE;
			}

			if (status == TaskStatus.SUCCESS) finish(StopReason.COMPLETED);
			else if (status == TaskStatus.FAILURE) finish(StopReason.FAILED);
			return status;
		}

		private void cancel() {
			if (isRunning()) finish(StopReason.CANCELLED);
		}

		private boolean canInterrupt() {
			return !isRunning() || task.interruptible();
		}

		private void finish(StopReason reason) {
			endedBy = reason;   // before stop, in case stop re-enters
			try {
				task.stop(reason);
			} catch (RuntimeException e) {
				errorHandler.accept(e);
			}
		}

		private static TaskStatus resultOf(StopReason reason) {
			return reason == StopReason.COMPLETED ? TaskStatus.SUCCESS : TaskStatus.FAILURE;
		}

		public boolean isRunning() { return endedBy == null && started; }
		public StopReason endedBy() { return endedBy; }
		public O origin() { return origin; }
		public long elapsed() { return ticks; }
	}
}
