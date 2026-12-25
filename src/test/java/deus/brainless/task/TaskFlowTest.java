package deus.brainless.task;

import deus.brainless.task.flow.Fallback;
import deus.brainless.task.flow.Parallel;
import deus.brainless.task.flow.Retry;
import deus.brainless.task.flow.Sequence;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class TaskFlowTest {

	private static final class CountingTask implements Task {
		private final List<String> log;
		private final String name;
		private final int ticksToFinish;
		private final TaskStatus result;
		private final boolean interruptible;
		private int ticks;
		private StopReason stopped;

		CountingTask(List<String> log, String name, int ticksToFinish, TaskStatus result) {
			this(log, name, ticksToFinish, result, true);
		}

		CountingTask(List<String> log, String name, int ticksToFinish, TaskStatus result, boolean interruptible) {
			this.log = log;
			this.name = name;
			this.ticksToFinish = ticksToFinish;
			this.result = result;
			this.interruptible = interruptible;
		}

		@Override public void start() { log.add("start:" + name); }

		@Override public TaskStatus tick() {
			ticks++;
			if (ticks < ticksToFinish) return TaskStatus.RUNNING;
			return result;
		}

		@Override public void stop(StopReason reason) { stopped = reason; log.add("stop:" + name + ":" + reason); }

		@Override public boolean interruptible() { return interruptible; }
	}

	private static void runToCompletion(TaskController controller, int maxTicks) {
		for (int i = 0; i < maxTicks && controller.current().isPresent(); i++) controller.tick();
	}

	@Test
	void sequenceRunsStepsInOrderAndCompletes() {
		List<String> log = new ArrayList<>();
		TaskController<String> controller = new TaskController<>(t -> {});

		assertTrue(controller.setCurrent(new Sequence(List.of(
			() -> new CountingTask(log, "one", 1, TaskStatus.SUCCESS),
			() -> new CountingTask(log, "two", 2, TaskStatus.SUCCESS)
		)), "origin"));

		runToCompletion(controller, 10);

		assertEquals(List.of("start:one", "stop:one:COMPLETED", "start:two", "stop:two:COMPLETED"), log);
		assertTrue(controller.current().isEmpty());
	}

	@Test
	void fallbackMovesToNextOptionWhenOneFails() {
		List<String> log = new ArrayList<>();
		TaskController<String> controller = new TaskController<>(t -> {});

		controller.setCurrent(new Fallback(List.of(
			() -> new CountingTask(log, "bad", 1, TaskStatus.FAILURE),
			() -> new CountingTask(log, "good", 1, TaskStatus.SUCCESS)
		)), "origin");

		runToCompletion(controller, 10);

		assertEquals(List.of("start:bad", "stop:bad:FAILED", "start:good", "stop:good:COMPLETED"), log);
	}

	@Test
	void retryRepeatsUntilSuccessOrAttemptsRunOut() {
		List<String> log = new ArrayList<>();
		AtomicInteger created = new AtomicInteger();
		TaskController<String> controller = new TaskController<>(t -> {});

		Retry retry = new Retry(() -> {
			int attempt = created.incrementAndGet();
			return new CountingTask(log, "try" + attempt, 1, attempt < 3 ? TaskStatus.FAILURE : TaskStatus.SUCCESS);
		}, 3);

		controller.setCurrent(retry, "origin");
		runToCompletion(controller, 10);

		assertEquals(3, created.get());
		assertTrue(log.contains("start:try3"));
		assertTrue(log.contains("stop:try3:COMPLETED"));
	}

	@Test
	void parallelAnySucceedsAndCancelsRemainingChildren() {
		List<String> log = new ArrayList<>();
		TaskController<String> controller = new TaskController<>(t -> {});

		Parallel parallel = Parallel.any(
			() -> new CountingTask(log, "winner", 1, TaskStatus.SUCCESS),
			() -> new CountingTask(log, "slow", 10, TaskStatus.SUCCESS)
		);
		controller.setCurrent(parallel, "origin");
		runToCompletion(controller, 1);

		assertTrue(log.contains("start:winner"));
		assertTrue(log.contains("stop:winner:COMPLETED"));
		assertTrue(log.contains("stop:slow:CANCELLED"));
		assertTrue(controller.current().isEmpty());
	}

	@Test
	void parallelAllFailsWhenOneChildFailsAndStopsOther() {
		List<String> log = new ArrayList<>();
		TaskController<String> controller = new TaskController<>(t -> {});

		controller.setCurrent(Parallel.all(
			() -> new CountingTask(log, "fail", 1, TaskStatus.FAILURE),
			() -> new CountingTask(log, "slow", 10, TaskStatus.SUCCESS)
		), "origin");
		runToCompletion(controller, 1);

		assertTrue(log.contains("stop:fail:FAILED"));
		assertTrue(log.contains("stop:slow:CANCELLED"));
	}

	@Test
	void injectedErrorHandlerCoversNestedChildrenAndWrongHandlerIsNotCalled() {
		List<Throwable> errors = new ArrayList<>();
		List<Throwable> otherErrors = new ArrayList<>();
		List<String> log = new ArrayList<>();
		TaskController<String> controller = new TaskController<>(errors::add);
		TaskController<String> other = new TaskController<>(otherErrors::add);

		Task boom = new Task() {
			@Override public void start() {}
			@Override public TaskStatus tick() { throw new IllegalStateException("boom"); }
			@Override public void stop(StopReason reason) { log.add("stop:" + reason); }
		};

		controller.setCurrent(Sequence.of(() -> boom), "origin");
		runToCompletion(controller, 5);
		other.setCurrent(Sequence.of(() -> new CountingTask(log, "ok", 1, TaskStatus.SUCCESS)), "origin");
		runToCompletion(other, 5);

		assertEquals(1, errors.size());
		assertInstanceOf(IllegalStateException.class, errors.get(0));
		assertTrue(otherErrors.isEmpty());
		assertTrue(log.contains("stop:FAILED"));
		assertFalse(log.contains("stop:COMPLETED"));
	}

	@Test
	void sequenceFailureStopsFollowingSteps() {
		List<String> log = new ArrayList<>();
		TaskController<String> controller = new TaskController<>(t -> {});
		controller.setCurrent(new Sequence(List.of(
			() -> new CountingTask(log, "bad", 1, TaskStatus.FAILURE),
			() -> new CountingTask(log, "never", 1, TaskStatus.SUCCESS)
		)), "origin");

		runToCompletion(controller, 5);

		assertEquals(List.of("start:bad", "stop:bad:FAILED"), log);
		assertTrue(controller.current().isEmpty());
	}

	@Test
	void retryExhaustionFailsAfterMaxAttempts() {
		List<String> log = new ArrayList<>();
		AtomicInteger created = new AtomicInteger();
		TaskController<String> controller = new TaskController<>(t -> {});
		Retry retry = new Retry(() -> {
			int attempt = created.incrementAndGet();
			return new CountingTask(log, "try" + attempt, 1, TaskStatus.FAILURE);
		}, 2);

		controller.setCurrent(retry, "origin");
		runToCompletion(controller, 10);

		assertEquals(2, created.get());
		assertTrue(log.contains("stop:try2:FAILED"));
		assertTrue(controller.current().isEmpty());
	}

	@Test
	void combinatorsDelegateInterruptibilityToActiveChildren() {
		List<String> log = new ArrayList<>();
		Sequence sequence = Sequence.of(() -> new CountingTask(log, "locked", 10, TaskStatus.SUCCESS, false));
		sequence.start();
		assertFalse(sequence.interruptible());
		sequence.stop(StopReason.CANCELLED);

		Parallel parallel = Parallel.all(
			() -> new CountingTask(log, "free", 10, TaskStatus.SUCCESS, true),
			() -> new CountingTask(log, "locked2", 10, TaskStatus.SUCCESS, false));
		parallel.start();
		assertFalse(parallel.interruptible());
		parallel.stop(StopReason.CANCELLED);
	}

	@Test
	void nonInterruptibleCurrentTaskRejectsReplacement() {
		List<String> log = new ArrayList<>();
		TaskController<String> controller = new TaskController<>(t -> {});
		CountingTask blocking = new CountingTask(log, "blocking", 10, TaskStatus.SUCCESS, false);
		CountingTask replacement = new CountingTask(log, "replacement", 1, TaskStatus.SUCCESS);

		assertTrue(controller.setCurrent(blocking, "origin"));
		assertFalse(controller.setCurrent(replacement, "other"));
		assertEquals(List.of("start:blocking"), log);
	}

	@Test
	void sequenceStopCancelsActiveChild() {
		List<String> log = new ArrayList<>();
		TaskController<String> controller = new TaskController<>(t -> {});
		controller.setCurrent(Sequence.of(() -> new CountingTask(log, "slow", 10, TaskStatus.SUCCESS)), "origin");
		controller.clear();

		assertTrue(log.contains("stop:slow:CANCELLED"));
		assertTrue(controller.current().isEmpty());
	}

	@Test
	void tickBeforeStartReturnsFailureWithoutCreatingChildren() {
		List<String> log = new ArrayList<>();
		Sequence sequence = Sequence.of(() -> new CountingTask(log, "one", 1, TaskStatus.SUCCESS));
		Fallback fallback = Fallback.of(() -> new CountingTask(log, "one", 1, TaskStatus.SUCCESS));
		Retry retry = new Retry(() -> new CountingTask(log, "one", 1, TaskStatus.SUCCESS), 2);

		assertEquals(TaskStatus.FAILURE, sequence.tick());
		assertEquals(TaskStatus.FAILURE, fallback.tick());
		assertEquals(TaskStatus.FAILURE, retry.tick());
		assertTrue(log.isEmpty(), "no child may start before start()");
	}

	@Test
	void emptyCombinatorsReturnTheirDefinedResult() {
		Sequence sequence = new Sequence(List.of());
		sequence.start();
		assertEquals(TaskStatus.SUCCESS, sequence.tick());

		Fallback fallback = new Fallback(List.of());
		fallback.start();
		assertEquals(TaskStatus.FAILURE, fallback.tick());
	}

	@Test
	void controllerHoldsOnlyTheCurrentRunAndReleasesItBeforeNotifying() {
		List<String> log = new ArrayList<>();
		List<String> finished = new ArrayList<>();
		TaskController<String> controller = new TaskController<>(t -> {});
		controller.onFinished(run -> {
			assertTrue(controller.current().isEmpty(), "listener must see an empty controller");
			controller.clear(); // re-entering is a no-op, not recursion
			finished.add(run.origin() + ":" + run.endedBy());
		});

		assertTrue(controller.setCurrent(new CountingTask(log, "one", 1, TaskStatus.SUCCESS), "first"));
		controller.tick();
		assertTrue(controller.current().isEmpty());
		assertTrue(controller.setCurrent(new CountingTask(log, "two", 1, TaskStatus.SUCCESS), "second"));
		controller.tick();

		assertEquals(List.of("first:COMPLETED", "second:COMPLETED"), finished);
		assertTrue(controller.current().isEmpty());
	}

	@Test
	void originKeepsItsDeclaredType() {
		List<String> log = new ArrayList<>();
		List<Integer> seen = new ArrayList<>();
		TaskController<Integer> controller = new TaskController<>(t -> {});
		controller.onFinished(run -> seen.add(run.origin()));
		controller.setCurrent(new CountingTask(log, "one", 1, TaskStatus.SUCCESS), 42);
		controller.tick();

		assertEquals(List.of(42), seen);
	}
}
