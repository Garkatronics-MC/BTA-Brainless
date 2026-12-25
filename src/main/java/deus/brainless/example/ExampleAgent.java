package deus.brainless.example;

import deus.brainless.agent.Agent;
import deus.brainless.agent.AgentMob;
import deus.brainless.agent.DriveGoals;
import deus.brainless.body.MobBody;
import deus.brainless.drive.Drive;
import deus.brainless.drive.Drives;
import deus.brainless.goap.Goal;
import deus.brainless.goap.GoapAction;
import deus.brainless.goap.GoapPlanner;
import deus.brainless.goap.GoapState;
import deus.brainless.limbic.CompiledTemperament;
import deus.brainless.limbic.Psyche;
import deus.brainless.limbic.Temperament;
import deus.brainless.task.Task;
import deus.brainless.task.behaviour.Approach;
import deus.brainless.task.behaviour.Attack;
import deus.brainless.task.behaviour.Flee;
import deus.brainless.task.behaviour.Recover;
import deus.brainless.task.behaviour.Wander;
import deus.brainless.utils.Timer;

import java.util.List;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.Predicate;

/** Wires the zombie's temperament, psyche, goals, planner and actions into one {@link Agent}. */
public final class ExampleAgent {

	public static final Drive WANDER = Drive.of("wander");

	private static final CompiledTemperament PLAN = buildTemperament().compile();
	private static final GoapPlanner PLANNER = new GoapPlanner();
	private static final DriveGoals GOALS = buildGoals();
	private static final List<GoapAction> ACTIONS = buildActions();

	private ExampleAgent() {}

	public static Agent build(AgentMob mob) {
		Psyche psyche = new Psyche(PLAN);
		return new Agent(
			psyche,
			mob,
			PLANNER,
			GOALS,
			Timer.fromTicks(3),
			world -> ACTIONS
		).fallbackDrive(WANDER);
	}

	static Temperament buildTemperament() {
		Temperament t = new Temperament();
		t.inputs(in -> in
			.declare(AgentMob.HEALTH, 1.0)
			.declare(AgentMob.TARGET_DIST, 1.0));

		// Mixes must live in a layer; Psyche evaluates the compiled plan's layers.
		t.layer("drives", layer -> {
			// proximity = 1 - targetDist
			layer.mix("proximity")
				.bias(1.0)
				.sub(AgentMob.TARGET_DIST, 1.0);

			// anger = proximity * health: close and healthy -> attack.
			layer.mix("anger")
				.bias(1.0)
				.mul("proximity", 1.0)
				.mul(AgentMob.HEALTH, 1.0)
				.onHigh(Drives.ANGER);

			// weak = 1 - health
			layer.mix("weak")
				.bias(1.0)
				.sub(AgentMob.HEALTH, 1.0);

			// fear = proximity * weak: close and hurt -> flee.
			layer.mix("fear")
				.bias(1.0)
				.mul("proximity", 1.0)
				.mul("weak", 1.0)
				.onHigh(Drives.FEAR);
		});

		return t;
	}

	private static GoapAction action(String id,
	                                 Predicate<GoapState> precondition,
	                                 Function<GoapState, GoapState> effect,
	                                 double cost,
	                                 Function<MobBody, Task> task) {
		return new GoapAction(id, precondition, effect, s -> cost, body -> {
			Task created = task.apply(body);
			ExampleLog.LOGGER.info("[example] action={} -> {}", id, created.getClass().getSimpleName());
			return created;
		});
	}

	private static List<GoapAction> buildActions() {
		return List.of(
			action("approach",
				s -> s.get(AgentMob.TARGET_DIST.key()) > 0.05f,
				s -> s.set(AgentMob.TARGET_DIST.key(), Math.max(0f, s.get(AgentMob.TARGET_DIST.key()) - 0.4f)),
				1.0,
				body -> new Approach(body, ExampleLog.LOGGER)),
			action("strike",
				s -> s.get(AgentMob.TARGET_DIST.key()) <= 0.05f && s.get("attacked") < 1f,
				s -> s.set("attacked", 1f),
				2.0,
				body -> new Attack(body, ExampleLog.LOGGER)),
			action("retreat",
				s -> s.get("fled") < 1f,
				s -> s.set("fled", 1f),
				1.0,
				body -> new Flee(body, ExampleLog.LOGGER)),
			action("recover",
				s -> s.get("fled") >= 1f && s.get("safe") < 1f,
				s -> s.set("safe", 1f),
				3.0,
				body -> new Recover(body, 60, ExampleLog.LOGGER)),
			action("wander",
				s -> s.get("wandered") < 1f,
				s -> s.set("wandered", 1f),
				1.0,
				body -> new Wander(body, ExampleLog.LOGGER)));
	}

	private static DriveGoals buildGoals() {
		return (drive, world) -> {
			Optional<Goal> goal;
			if (drive == Drives.ANGER) goal = Optional.of(Goal.of(s -> s.get("attacked") >= 1f, world));
			else if (drive == Drives.FEAR) goal = Optional.of(Goal.of(s -> s.get("safe") >= 1f, world));
			else if (drive == WANDER) goal = Optional.of(Goal.of(s -> s.get("wandered") >= 1f, world));
			else goal = Optional.empty();

			ExampleLog.LOGGER.info("[example] drive={} goal={}", drive.id(), goal.isPresent());
			return goal;
		};
	}
}
