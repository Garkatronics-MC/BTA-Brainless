package deus.brainless.task.flow;

import deus.brainless.task.Task;
import deus.brainless.task.TaskExecution;

import java.util.Objects;
import java.util.function.Consumer;

/** Shared execution/error-handling scope for flow combinators; subclasses only add scheduling policy. */
abstract class FlowTask implements Task {

	protected Consumer<Throwable> errorHandler = Throwable::printStackTrace;
	protected TaskExecution execution = new TaskExecution();

	@Override
	public void bindErrors(Consumer<Throwable> errorHandler) {
		this.errorHandler = Objects.requireNonNull(errorHandler, "errorHandler");
	}

	protected void beginExecution() {
		execution = new TaskExecution(errorHandler);
	}
}
