package deus.brainless.agent;

import deus.brainless.drive.Drive;
import deus.brainless.drive.Drives;
import deus.brainless.goap.Goal;
import deus.brainless.goap.GoapAction;
import deus.brainless.goap.GoapPlanner;
import deus.brainless.limbic.Psyche;
import deus.brainless.limbic.Temperament;
import deus.brainless.task.StopReason;
import deus.brainless.task.Task;
import deus.brainless.task.TaskStatus;
import deus.brainless.utils.Timer;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static deus.brainless.agent.Agent.Planning;
import static deus.brainless.agent.Agent.TaskOutcome;
import static org.junit.jupiter.api.Assertions.*;

class AgentTest {

	private static final class TaskSpec {
		int ticks = 10;
		TaskStatus result = TaskStatus.RUNNING;
		boolean interruptible = true;
		final List<String> log = new ArrayList<>();
	}

	private static final class ScriptedTask implements Task {
		private final TaskSpec spec;
		private final int ticksToFinish;
		private final TaskStatus result;
		private final boolean interruptible;
		private int ticks;

		ScriptedTask(TaskSpec spec) {
			this.spec = spec;
			this.ticksToFinish = spec.ticks;
			this.result = spec.result;
			this.interruptible = spec.interruptible;
		}

		@Override public void start() { spec.log.add("start:act"); }

		@Override public TaskStatus tick() {
			ticks++;
			spec.log.add("tick:act:" + ticks);
			if (ticks < ticksToFinish) return TaskStatus.RUNNING;
			return result == TaskStatus.RUNNING ? TaskStatus.RUNNING : result;
		}

		@Override public void stop(StopReason reason) { spec.log.add("stop:act:" + reason); }

		@Override public boolean interruptible() { return interruptible; }
	}

	private static Temperament drivesTemperament() {
		Temperament t = new Temperament();
		t.inputs(in -> in.declare("hunger", 0.0).declare("fear", 0.0));
		t.layer("drives", layer -> {
			layer.mix("hungerDrive").bias(0.0).add("hunger", 1.0).onHigh(Drives.HUNGER);
			layer.mix("fearDrive").bias(0.0).add("fear", 1.0).onHigh(Drives.FEAR);
		});
		return t;
	}

	private static GoapPlanner planner() {
		return new GoapPlanner();
	}

	private static GoapAction action(TaskSpec spec) {
		return new GoapAction("act",
			s -> s.get("done") < 1f,
			s -> s.set("done", 1f),
			s -> 1.0,
			body -> new ScriptedTask(spec));
	}

	private static DriveGoals goalsForBoth() {
		return (drive, world) -> Optional.of(Goal.of(s -> s.get("done") >= 1f, world));
	}

	private static Snapshot senses(double hunger, double fear) {
		return Snapshot.builder().set("hunger", hunger).set("fear", fear).build();
	}

	private static Agent agent(Temperament t, DriveGoals goals, GoapPlanner planner, TaskSpec spec, Timer timer) {
		Psyche psyche = new Psyche(t.compile());
		return new Agent(psyche, null, planner, goals, timer, world -> List.of(action(spec)));
	}

	@Test
	void tickGatesPlanningWithTimerAndOwnsTaskAdvance() {
		TaskSpec spec = new TaskSpec();
		Agent agent = agent(drivesTemperament(), goalsForBoth(), planner(), spec, Timer.fromTicks(2));

		Agent.TickResult first = agent.tick(senses(0.9, 0.0));
		assertEquals(Planning.SKIPPED_TIMER, first.planning());
		assertEquals(TaskOutcome.NONE, first.task());
		assertTrue(agent.currentPlan().isEmpty());
		assertTrue(spec.log.isEmpty());

		Agent.TickResult second = agent.tick(senses(0.9, 0.0));
		assertEquals(Planning.PLANNED, second.planning());
		assertEquals(TaskOutcome.RUNNING, second.task());
		assertEquals(Optional.of(Drives.HUNGER), agent.currentDrive());
		assertTrue(agent.currentPlan().isPresent());
		assertEquals(List.of("start:act", "tick:act:1"), spec.log);

		Agent.TickResult third = agent.tick(senses(0.9, 0.0));
		assertEquals(Planning.SKIPPED_TIMER, third.planning());
		assertEquals(TaskOutcome.RUNNING, third.task());
		assertEquals(List.of("start:act", "tick:act:1", "tick:act:2"), spec.log);
	}

	@Test
	void taskCompletionFinishesAndClearsCurrentPlan() {
		TaskSpec spec = new TaskSpec();
		spec.ticks = 1;
		spec.result = TaskStatus.SUCCESS;
		Agent agent = agent(drivesTemperament(), goalsForBoth(), planner(), spec, Timer.fromTicks(2));

		assertEquals(Planning.SKIPPED_TIMER, agent.tick(senses(0.9, 0.0)).planning());
		Agent.TickResult advanced = agent.tick(senses(0.9, 0.0));

		assertEquals(Planning.PLANNED, advanced.planning());
		assertEquals(TaskOutcome.COMPLETED, advanced.task());
		assertTrue(agent.currentPlan().isEmpty());
		assertTrue(agent.currentDrive().isEmpty());
		assertTrue(spec.log.contains("stop:act:COMPLETED"));
	}

	@Test
	void taskFailureClearsCurrentPlan() {
		TaskSpec spec = new TaskSpec();
		spec.ticks = 1;
		spec.result = TaskStatus.FAILURE;
		Agent agent = agent(drivesTemperament(), goalsForBoth(), planner(), spec, Timer.fromTicks(2));

		assertEquals(Planning.SKIPPED_TIMER, agent.tick(senses(0.9, 0.0)).planning());
		Agent.TickResult advanced = agent.tick(senses(0.9, 0.0));

		assertEquals(Planning.PLANNED, advanced.planning());
		assertEquals(TaskOutcome.FAILED, advanced.task());
		assertTrue(agent.currentPlan().isEmpty());
		assertTrue(agent.currentDrive().isEmpty());
		assertTrue(spec.log.contains("stop:act:FAILED"));
	}

	@Test
	void timerResetsAndRepeatedThinkingReportsSameDrive() {
		TaskSpec spec = new TaskSpec();
		spec.ticks = 100;
		Agent agent = agent(drivesTemperament(), goalsForBoth(), planner(), spec, Timer.fromTicks(1));

		assertEquals(Planning.PLANNED, agent.tick(senses(0.9, 0.0)).planning());
		Agent.TickResult second = agent.tick(senses(0.9, 0.0));
		assertEquals(Planning.SAME_DRIVE, second.planning());
		assertEquals(TaskOutcome.RUNNING, second.task());
		assertEquals(2, spec.log.stream().filter(e -> e.startsWith("tick:act:")).count());
		assertTrue(agent.currentPlan().isPresent());
	}

	@Test
	void tickReportsNoDriveNoGoalAndNoPlanWithoutThrowing() {
		TaskSpec spec = new TaskSpec();
		Agent noDrive = agent(drivesTemperament(), goalsForBoth(), planner(), spec, Timer.fromTicks(1));
		assertEquals(Planning.NO_DRIVE, noDrive.tick(senses(0.0, 0.0)).planning());

		Agent noGoal = agent(drivesTemperament(), (drive, world) -> Optional.empty(), planner(), spec, Timer.fromTicks(1));
		assertEquals(Planning.NO_GOAL, noGoal.tick(senses(0.9, 0.0)).planning());

		Agent noPlan = agent(drivesTemperament(),
			(drive, world) -> Optional.of(Goal.of(s -> s.get("impossible") >= 1f, world)),
			planner(), spec, Timer.fromTicks(1));
		Agent.TickResult result = noPlan.tick(senses(0.9, 0.0));
		assertEquals(Planning.NO_PLAN, result.planning());
		assertTrue(noPlan.currentPlan().isEmpty());
	}

	@Test
	void nonInterruptibleTaskBlocksReplacementByAnotherDrive() {
		TaskSpec spec = new TaskSpec();
		spec.ticks = 100;
		spec.interruptible = false;
		Agent agent = agent(drivesTemperament(), goalsForBoth(), planner(), spec, Timer.fromTicks(1));
		assertEquals(Planning.PLANNED, agent.tick(senses(0.9, 0.0)).planning());
		Agent.Plan firstPlan = agent.currentPlan().orElseThrow();

		Agent.TickResult result = agent.tick(senses(0.0, 0.9));

		assertEquals(Planning.BLOCKED, result.planning());
		assertEquals(Optional.of(Drives.HUNGER), agent.currentDrive());
		assertEquals(firstPlan, agent.currentPlan().orElseThrow());
		assertFalse(spec.log.contains("stop:act:CANCELLED"));
	}

	@Test
	void proposalBelowTheFloorFallsBackToTheFallbackDrive() {
		TaskSpec idleSpec = new TaskSpec();
		Temperament t = drivesTemperament();
		Psyche psyche = new Psyche(t.compile());
		Drive idle = Drive.of("idle");
		Agent fallback = new Agent(
			psyche,
			null,
			planner(),
			(drive, world) -> Optional.of(Goal.of(s -> s.get("done") >= 1f, world)),
			Timer.fromTicks(1),
			world -> List.of(action(idleSpec))
		).fallbackDrive(idle);

		Agent.TickResult result = fallback.tick(senses(0.2, 0.0));

		assertTrue(result.planned());
		assertEquals(Optional.of(idle), fallback.currentDrive());
	}

	@Test
	void proposalAtOrAboveTheFloorWinsOverFallback() {
		Temperament t = drivesTemperament();
		Psyche psyche = new Psyche(t.compile());
		TaskSpec spec = new TaskSpec();
		Agent agent = new Agent(
			psyche,
			null,
			planner(),
			goalsForBoth(),
			Timer.fromTicks(1),
			world -> List.of(action(spec))
		).fallbackDrive(Drive.of("idle")).minPriority(0.1);

		Agent.TickResult result = agent.tick(senses(0.2, 0.0));

		assertTrue(result.planned());
		assertEquals(Optional.of(Drives.HUNGER), agent.currentDrive());
	}

	@Test
	void highestPriorityProposalAtOrAboveTheFloorWins() {
		Temperament t = drivesTemperament();
		Psyche psyche = new Psyche(t.compile());
		TaskSpec spec = new TaskSpec();
		Agent agent = new Agent(
			psyche,
			null,
			planner(),
			goalsForBoth(),
			Timer.fromTicks(1),
			world -> List.of(action(spec))
		).fallbackDrive(Drive.of("idle"));

		Agent.TickResult result = agent.tick(senses(0.8, 0.9));

		assertTrue(result.planned());
		assertEquals(Optional.of(Drives.FEAR), agent.currentDrive());
	}

	@Test
	void interruptibleTaskIsCancelledWhenANewDrivePlans() {
		TaskSpec spec = new TaskSpec();
		spec.ticks = 100;
		Agent agent = agent(drivesTemperament(), goalsForBoth(), planner(), spec, Timer.fromTicks(1));
		assertTrue(agent.tick(senses(0.9, 0.0)).planned());

		Agent.TickResult result = agent.tick(senses(0.0, 0.9));

		assertEquals(Planning.PLANNED, result.planning());
		assertEquals(Optional.of(Drives.FEAR), agent.currentDrive());
		assertTrue(spec.log.contains("stop:act:CANCELLED"));
	}

	@Test
	void cancelCurrentStopsTaskAndClearsPlan() {
		TaskSpec spec = new TaskSpec();
		spec.ticks = 100;
		Agent agent = agent(drivesTemperament(), goalsForBoth(), planner(), spec, Timer.fromTicks(1));

		assertTrue(agent.tick(senses(0.9, 0.0)).planned());
		agent.cancelCurrent();

		assertTrue(agent.currentPlan().isEmpty());
		assertTrue(agent.currentDrive().isEmpty());
		assertTrue(spec.log.contains("stop:act:CANCELLED"));
		assertTrue(agent.tick(senses(0.9, 0.0)).planned(), "a fresh plan can start after cancelling");
	}

	@Test
	void plannerEffectKeysDefaultToZeroWhenAbsentFromSnapshot() {
		TaskSpec spec = new TaskSpec();
		Agent agent = agent(drivesTemperament(), goalsForBoth(), planner(), spec, Timer.fromTicks(1));

		// The snapshot carries only sensed facts; the goal reads "done", which is an
		// effect key set by the action during planning and never sensed.
		Agent.TickResult result = agent.tick(senses(0.9, 0.0));

		assertEquals(Planning.PLANNED, result.planning());
		assertEquals(1, result.activatedPlan().orElseThrow().actions().size());
	}

	@Test
	void unknownSensedFactFailsVisibly() {
		TaskSpec spec = new TaskSpec();
		Agent agent = agent(drivesTemperament(), goalsForBoth(), planner(), spec, Timer.fromTicks(1));

		IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
			() -> agent.tick(Snapshot.builder().set("hunger", 0.9).set("fear", 0.0).set("bogus", 1.0).build()));

		assertTrue(error.getMessage().contains("bogus"), error.getMessage());
	}

	@Test
	void missingSensedFactFailsVisibly() {
		TaskSpec spec = new TaskSpec();
		Agent agent = agent(drivesTemperament(), goalsForBoth(), planner(), spec, Timer.fromTicks(1));

		IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
			() -> agent.tick(Snapshot.builder().set("hunger", 0.9).build()));

		assertTrue(error.getMessage().contains("fear"), error.getMessage());
		assertTrue(spec.log.isEmpty(), "a rejected snapshot must not start a task");
	}
}
