package deus.brainless.task;


import java.util.function.Consumer;

public interface Task {

	void start();

	TaskStatus tick();

	void stop(StopReason reason);

	default boolean interruptible() {
		return true;
	}

	/** Called by the execution scope before this task starts; composites forward it to children. */
	default void bindErrors(Consumer<Throwable> errorHandler) {}
}
