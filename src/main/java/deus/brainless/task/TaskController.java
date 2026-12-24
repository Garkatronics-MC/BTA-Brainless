package deus.brainless.task;

import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;

public class TaskController {

	private final TaskExecution execution;
	private TaskExecution.Child<?> current = null;
	private Consumer<TaskExecution.Child<?>> onFinished = run -> {};

	public TaskController() {
		this(Throwable::printStackTrace);
	}

	public TaskController(Consumer<Throwable> errorHandler) {
		this.execution = new TaskExecution(errorHandler);
	}

	public boolean setCurrent(Task task, Object origin) {
		if (current != null && !execution.canInterrupt(current)) return false;
		if (current != null) finish(current, true);

		current = execution.start(task, origin);
		return true;
	}

	public void tick() {
		if (current == null) return;
		execution.tick(current);
		if (!current.isRunning()) finish(current, false);
	}

	public void clear() {
		if (current != null) finish(current, true);
	}

	public Optional<TaskExecution.Child<?>> current() {
		return Optional.ofNullable(current);
	}

	public void onFinished(Consumer<TaskExecution.Child<?>> listener) {
		this.onFinished = Objects.requireNonNull(listener, "listener");
	}

	private void finish(TaskExecution.Child<?> run, boolean cancel) {
		if (cancel) execution.cancel(run);
		if (current == run) current = null;
		onFinished.accept(run);
	}
}
