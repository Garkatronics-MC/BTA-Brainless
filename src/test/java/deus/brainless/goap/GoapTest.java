package deus.brainless.goap;

import deus.brainless.task.behaviour.Wait;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class GoapTest {

	private static GoapState state(String key, float value) {
		return new GoapState().set(key, value);
	}

	@Test
	void plannerFindsCheapestSequenceToSatisfyGoal() {
		GoapAction cheap = new GoapAction("step",
			s -> s.get("x") < 2f,
			s -> s.set("x", s.get("x") + 1f),
			s -> 1.0, body -> Wait.ofTicks(1));
		GoapAction expensive = new GoapAction("jump",
			s -> s.get("x") < 2f,
			s -> s.set("x", 2f),
			s -> 5.0, body -> Wait.ofTicks(1));
		GoapPlanner planner = new GoapPlanner();

		Goal goal = Goal.of(s -> s.get("x") >= 2f, state("x", 0f));
		Optional<List<GoapAction>> plan = planner.compute(goal, List.of(expensive, cheap));

		assertTrue(plan.isPresent());
		assertEquals(List.of(cheap, cheap), plan.get());
	}

	@Test
	void plannerHonorsHeuristicAndStartState() {
		GoapAction toHigh = new GoapAction("high",
			s -> s.get("x") == 0f,
			s -> s.set("x", 2f),
			s -> 4.0, body -> Wait.ofTicks(1));
		GoapAction toLow = new GoapAction("low",
			s -> s.get("x") == 0f,
			s -> s.set("x", 1f),
			s -> 1.0, body -> Wait.ofTicks(1));
		GoapPlanner planner = new GoapPlanner();
		List<GoapAction> available = List.of(toHigh, toLow);

		Goal preferLow = Goal.of(
			s -> s.get("x") >= 1f,
			s -> s.get("x") >= 1f ? 0.0 : 10.0,
			state("x", 0f));
		assertEquals(List.of(toLow), planner.compute(preferLow, available).orElseThrow());

		Goal alreadyDone = Goal.of(s -> s.get("x") >= 1f, state("x", 1f));
		assertTrue(planner.compute(alreadyDone, available).orElseThrow().isEmpty());
	}

	@Test
	void plannerReturnsEmptyWhenNoActionCanReachGoal() {
		GoapAction stuck = new GoapAction("stuck",
			s -> true,
			s -> s.set("x", s.get("x") + 1f),
			s -> 1.0, body -> Wait.ofTicks(1));
		GoapPlanner planner = new GoapPlanner();

		Optional<List<GoapAction>> plan = planner.compute(
			Goal.of(s -> s.get("x") >= 5f, state("x", 0f)), List.of(stuck));

		assertTrue(plan.isPresent());
		assertEquals(5, plan.get().size());

		GoapPlanner empty = new GoapPlanner();
		assertTrue(empty.compute(Goal.of(s -> s.get("x") >= 5f, state("x", 0f)), List.of()).isEmpty());
	}

	@Test
	void copyOwnsRangeData() {
		GoapState original = new GoapState().range("hp", 0f, 1f).set("hp", 0.5f);
		GoapState copy = original.copy();
		copy.range("hp", 0f, 5f).set("hp", 3f);

		original.set("hp", 3f);

		assertEquals(1f, original.get("hp"), 1e-6f);
		assertEquals(3f, copy.get("hp"), 1e-6f);
	}

	@Test
	void plannerReplansFromNewStartState() {
		GoapAction increment = new GoapAction("increment",
			s -> s.get("x") < 2f,
			s -> s.set("x", s.get("x") + 1f),
			s -> 1.0, body -> Wait.ofTicks(1));
		GoapPlanner planner = new GoapPlanner();
		List<GoapAction> available = List.of(increment);

		List<GoapAction> fromZero = planner.compute(Goal.of(s -> s.get("x") >= 2f, state("x", 0f)), available).orElseThrow();
		List<GoapAction> fromOne = planner.compute(Goal.of(s -> s.get("x") >= 2f, state("x", 1f)), available).orElseThrow();

		assertEquals(2, fromZero.size());
		assertEquals(1, fromOne.size());
	}

	@Test
	void withTaskKeepsThePlannerSpecAndSwapsOnlyTheTask() {
		GoapAction base = actionForTest("smelt");
		Wait marker = Wait.ofTicks(3);

		GoapAction overridden = base.withTask(body -> marker);

		assertEquals("smelt", overridden.id());
		assertSame(marker, overridden.createTask(null));
		assertTrue(overridden.canApply(new GoapState()));
		assertEquals(1f, overridden.apply(new GoapState()).get("smelted"));
	}

	@Test
	void duplicateActionIdsInCandidatesAreRejected() {
		GoapAction primary = actionForTest("smelt");
		GoapAction conflicting = actionForTest("smelt");
		GoapPlanner planner = new GoapPlanner();
		Goal goal = Goal.of(s -> s.get("smelted") >= 1f, new GoapState());

		assertThrows(IllegalArgumentException.class, () -> planner.compute(goal, List.of(primary, conflicting)));
	}

	private static GoapAction actionForTest(String id) {
		return new GoapAction(id, s -> true, s -> s.set("smelted", 1f), s -> 1.0, body -> Wait.ofTicks(1));
	}

	@Test
	void goalFactoryDefaultsHeuristicToZero() {
		Goal goal = Goal.of(s -> s.get("ok") >= 1f, state("ok", 0f));
		assertEquals(0.0, goal.heuristic().applyAsDouble(state("ok", 0f)), 1e-9);
	}
}
