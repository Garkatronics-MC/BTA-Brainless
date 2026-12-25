package deus.brainless.smartObjects;

import deus.brainless.agent.Agent;
import deus.brainless.agent.DriveGoals;
import deus.brainless.drive.Drives;
import deus.brainless.goap.Goal;
import deus.brainless.goap.GoapAction;
import deus.brainless.goap.GoapPlanner;
import deus.brainless.goap.GoapState;
import deus.brainless.goap.arbitration.ArbiterConfig;
import deus.brainless.goap.arbitration.GoapArbiter;
import deus.brainless.goap.arbitration.HighestPriorityProposalSelector;
import deus.brainless.limbic.Psyche;
import deus.brainless.limbic.Temperament;
import deus.brainless.task.TaskFactory;
import deus.brainless.task.behaviour.Wait;
import deus.brainless.utils.Timer;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;

class SmartObjectsTest {

	private static Interactable object(GoapAction... actions) {
		return () -> {
			Set<GoapAction> set = new LinkedHashSet<>(List.of(actions));
			return set;
		};
	}

	private static GoapAction action(String id, String effectKey) {
		return new GoapAction(id,
			s -> s.get(effectKey) < 1f,
			s -> s.set(effectKey, 1f),
			s -> 1.0);
	}

	@Test
	void actionsFromBlockAndEntityObjectsContributesEachActionOnce() {
		GoapAction smelt = action("smelt", "smelted");
		GoapAction talk = action("talk", "talked");
		GoapAction conflictingSmelt = action("smelt", "smelted");

		List<Interactable> nearby = List.of(
			object(smelt),
			object(smelt, talk)
		);
		List<GoapAction> actions = SmartObjects.actionsFrom(nearby);

		assertEquals(List.of("smelt", "talk"), actions.stream().map(GoapAction::id).toList());
		assertSame(smelt, actions.get(0));
		assertSame(talk, actions.get(1));
		assertThrows(IllegalArgumentException.class,
			() -> SmartObjects.actionsFrom(List.of(object(smelt), object(conflictingSmelt))));
	}

	@Test
	void discoveryUsesBothBlockAndEntitySourcesFromScanner() {
		GoapAction smelt = action("smelt", "smelted");
		GoapAction talk = action("talk", "talked");
		Interactable blockObject = object(smelt);
		Interactable entityObject = object(talk);
		SmartObjectScanner fakeWorld = new SmartObjectScanner() {
			@Override public Iterable<Interactable> blocksNear(double x, double y, double z, double radius) {
				return List.of(blockObject);
			}
			@Override public Iterable<Interactable> entitiesNear(double x, double y, double z, double radius) {
				return List.of(entityObject);
			}
		};

		assertEquals(List.of(blockObject, entityObject), SmartObjects.find(fakeWorld, 0, 0, 0, 4));
		assertEquals(List.of("smelt", "talk"),
			SmartObjects.actionsNear(fakeWorld, 0, 0, 0, 4).stream().map(GoapAction::id).toList());
	}

	@Test
	void plannerUsesSmartObjectActionsOnlyWhenSuppliedAsAvailable() {
		GoapAction smelt = action("smelt", "smelted");
		GoapPlanner planner = new GoapPlanner();
		Goal goal = Goal.of(s -> s.get("smelted") >= 1f, new GoapState());

		assertTrue(planner.compute(goal).isEmpty());
		assertTrue(planner.compute(goal, List.of()).isEmpty());

		List<GoapAction> available = SmartObjects.actionsFrom(List.of(object(smelt)));
		assertEquals(List.of(smelt), planner.compute(goal, available).orElseThrow());
	}

	@Test
	void agentPlanningIncludesNearbySmartObjectActionsAndSkipsThemWhenOutOfRange() {
		GoapAction smelt = action("smelt", "smelted");
		List<GoapAction> available = SmartObjects.actionsFrom(List.of(object(smelt)));

		AtomicBoolean inRange = new AtomicBoolean(true);
		List<String> created = new ArrayList<>();

		Temperament temperament = new Temperament();
		temperament.inputs(in -> in.declare("hunger", 0.0));
		temperament.layer("drives", layer -> layer.mix("hungry")
			.bias(0.0).add("hunger", 1.0).onHigh(Drives.HUNGER));
		Psyche psyche = new Psyche(temperament.compile());
		GoapArbiter arbiter = new GoapArbiter(
			new HighestPriorityProposalSelector(),
			new ArbiterConfig(0.0, null));
		DriveGoals goals = (drive, world) -> Optional.of(
			Goal.of(s -> s.get("smelted") >= 1f, world));
		TaskFactory<GoapAction> tasks = action -> {
			created.add(action.id());
			return Wait.ofTicks(1);
		};
		Agent agent = new Agent(
			psyche, arbiter, new GoapPlanner(), goals, tasks, Timer.fromTicks(1),
			world -> inRange.get() ? available : List.of());

		agent.sense("hunger", 0.9);
		Agent.TickResult planned = agent.tick(new GoapState());
		assertTrue(planned.planned());
		assertEquals(List.of("smelt"), planned.activatedPlan().orElseThrow().actions().stream()
			.map(GoapAction::id).toList());

		Agent outOfRange = new Agent(
			psyche, arbiter, new GoapPlanner(), goals, tasks, Timer.fromTicks(1),
			world -> List.of());
		outOfRange.sense("hunger", 0.9);
		Agent.TickResult missing = outOfRange.tick(new GoapState());
		assertEquals(Agent.Planning.NO_PLAN, missing.planning());
		assertTrue(missing.activatedPlan().isEmpty());
	}
}
