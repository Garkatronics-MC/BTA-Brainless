package deus.brainless.task;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * Owns the lifecycle of one task run ({@link Child}): child creation and start,
 * ticking, cancellation, interruption checks, elapsed ticks, and conversion of
 * runtime exceptions into a failed stop. Errors are reported through the handler
 * injected into this scope.
 *
 * <p>A {@code TaskExecution} is the multi-child scope of flow combinators. A
 * single-run owner ({@link TaskController}) holds one {@link Child} directly.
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

	/** Starts a child task and remembers it in this scope. */
	public Child<Void> start(Task task) {
		Child<Void> child = Child.start(task, null, errorHandler);
		children.add(child);
		return child;
	}

	public void cancelAll() {
		for (Child<?> child : List.copyOf(children)) child.cancel();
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

	/** One task run: start once, tick until it ends, then report how it ended. */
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

		static <O> Child<O> start(Task task, O origin, Consumer<Throwable> errorHandler) {
			Child<O> child = new Child<>(Objects.requireNonNull(task, "task"), origin, errorHandler);
			child.begin();
			return child;
		}

		private void begin() {
			try {
				task.bindErrors(errorHandler);
				task.start();
				this.started = true;
			} catch (RuntimeException e) {
				errorHandler.accept(e);
				finish(StopReason.FAILED);
			}
		}

		/** Advances the task by one tick; returns the task's status or its final result. */
		public TaskStatus tick() {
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

		/** Cancels the run if it is still running. */
		public void cancel() {
			if (isRunning()) finish(StopReason.CANCELLED);
		}

		public boolean canInterrupt() {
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
