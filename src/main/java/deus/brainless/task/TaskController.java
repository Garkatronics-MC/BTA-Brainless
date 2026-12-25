package deus.brainless.task;

import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;

/**
 * Owns the single run it currently advances and releases it when it ends.
 * {@code O} is the caller's origin tag, handed back on finish.
 */
public class TaskController<O> {

	private final Consumer<Throwable> errorHandler;
	private TaskExecution.Child<O> current = null;
	private Consumer<TaskExecution.Child<O>> onFinished = run -> {};

	public TaskController() {
		this(Throwable::printStackTrace);
	}

	public TaskController(Consumer<Throwable> errorHandler) {
		this.errorHandler = Objects.requireNonNull(errorHandler, "errorHandler");
	}

	/** Starts {@code task} as the current run; refuses when the current run cannot be interrupted. */
	public boolean setCurrent(Task task, O origin) {
		if (current != null && !current.canInterrupt()) return false;
		if (current != null) finish(current, true);

		current = TaskExecution.Child.start(task, origin, errorHandler);
		return true;
	}

	public void tick() {
		if (current == null) return;
		current.tick();
		if (!current.isRunning()) finish(current, false);
	}

	public void clear() {
		if (current != null) finish(current, true);
	}

	public Optional<TaskExecution.Child<O>> current() {
		return Optional.ofNullable(current);
	}

	public void onFinished(Consumer<TaskExecution.Child<O>> listener) {
		this.onFinished = Objects.requireNonNull(listener, "listener");
	}

	private void finish(TaskExecution.Child<O> run, boolean cancel) {
		// Release the run before stopping and notifying, so a re-entrant call
		// from a task's stop() or from the listener sees an empty controller.
		if (current == run) current = null;
		if (cancel) run.cancel();
		onFinished.accept(run);
	}
}
