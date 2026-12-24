package deus.brainless.agent;

import deus.brainless.drive.Drive;
import deus.brainless.drive.Proposal;
import deus.brainless.goap.Goal;
import deus.brainless.goap.GoapAction;
import deus.brainless.goap.GoapActionSource;
import deus.brainless.goap.GoapPlanner;
import deus.brainless.goap.GoapState;
import deus.brainless.goap.arbitration.GoapArbiter;
import deus.brainless.limbic.Psyche;
import deus.brainless.task.StopReason;
import deus.brainless.task.Task;
import deus.brainless.task.TaskController;
import deus.brainless.task.TaskExecution;
import deus.brainless.task.TaskFactory;
import deus.brainless.task.flow.Sequence;
import deus.brainless.utils.Timer;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * One tick: senses -> drives -> plan -> tasks on the controller.
 * Planning and doing stay separate — a {@link GoapAction} says what would be
 * true after it; the {@link Task} touches the real world.
 */
public final class Agent {

	private final Psyche psyche;
	private final GoapArbiter arbiter;
	private final GoapPlanner planner;
	private final DriveGoals goals;
	private final TaskFactory<GoapAction> tasks;
	private final TaskController taskController;
	private final Timer updateTimer;
	private final GoapActionSource actionSource;

	private final List<Proposal> proposed = new ArrayList<>();
	private Drive currentDrive;
	private Optional<Plan> currentPlan = Optional.empty();

	/**
	 * @param tasks provides a fresh {@link Task} per action when a plan starts
	 * @param timer gates how often tick may re-think
	 */
	public Agent(Psyche psyche,
	             GoapArbiter arbiter,
	             GoapPlanner planner,
	             DriveGoals goals,
	             TaskFactory<GoapAction> tasks,
	             Timer timer) {
		this(psyche, arbiter, planner, goals, tasks, timer, GoapActionSource.NONE);
	}

	public Agent(Psyche psyche,
	             GoapArbiter arbiter,
	             GoapPlanner planner,
	             DriveGoals goals,
	             TaskFactory<GoapAction> tasks,
	             Timer timer,
	             GoapActionSource actionSource) {
		this.psyche = psyche;
		this.arbiter = arbiter;
		this.planner = planner;
		this.goals = goals;
		this.tasks = tasks;
		this.taskController = new TaskController();
		this.updateTimer = timer;
		this.actionSource = actionSource;

		taskController.onFinished(run -> {
			if (run.origin() == currentDrive) finishCurrent();
		});
	}

	public Agent sense(String node, double value) {
		psyche.set(node, value);
		return this;
	}

	/** Advances the current task and, when the timer elapses, re-thinks and maybe starts a plan. */
	public TickResult tick(GoapState world) {
		TaskOutcome taskOutcome = advanceTask();

		updateTimer.tick();
		if (!updateTimer.hasElapsed()) {
			return new TickResult(Planning.SKIPPED_TIMER, taskOutcome, Optional.empty());
		}
		updateTimer.reset();

		return think(world, taskOutcome);
	}

	private TaskOutcome advanceTask() {
		Optional<TaskExecution.Child<?>> current = taskController.current();
		if (current.isEmpty()) return TaskOutcome.NONE;

		TaskExecution.Child<?> run = current.get();
		taskController.tick();
		if (run.isRunning()) return TaskOutcome.RUNNING;

		StopReason reason = run.endedBy();
		if (reason == null) return TaskOutcome.NONE;
		return switch (reason) {
			case COMPLETED -> TaskOutcome.COMPLETED;
			case FAILED -> TaskOutcome.FAILED;
			case CANCELLED -> TaskOutcome.CANCELLED;
		};
	}

	private TickResult think(GoapState world, TaskOutcome taskOutcome) {
		proposed.clear();
		proposed.addAll(psyche.proposals());
		proposed.forEach(arbiter::propose);

		Optional<Drive> wanted = arbiter.resolve();
		if (wanted.isEmpty()) return new TickResult(Planning.NO_DRIVE, taskOutcome, Optional.empty());

		if (wanted.get().equals(currentDrive)) {
			return new TickResult(Planning.SAME_DRIVE, taskOutcome, Optional.empty());
		}

		Optional<Goal> goal = goals.goalFor(wanted.get(), world);
		if (goal.isEmpty()) return new TickResult(Planning.NO_GOAL, taskOutcome, Optional.empty());

		Optional<List<GoapAction>> actions = planner.compute(goal.get(), actionSource.actions(world));
		if (actions.isEmpty()) return new TickResult(Planning.NO_PLAN, taskOutcome, Optional.empty());

		Plan plan = new Plan(wanted.get(), List.copyOf(actions.get()));
		if (!taskController.setCurrent(sequenceFor(plan), plan.drive())) {
			return new TickResult(Planning.BLOCKED, taskOutcome, Optional.empty());
		}

		currentDrive = plan.drive();
		currentPlan = Optional.of(plan);
		return new TickResult(Planning.PLANNED, taskOutcome, currentPlan);
	}

	private void finishCurrent() {
		currentDrive = null;
		currentPlan = Optional.empty();
		taskController.clear();
	}

	private Task sequenceFor(Plan plan) {
		List<Supplier<Task>> steps = new ArrayList<>(plan.actions().size());
		for (GoapAction action : plan.actions()) {
			steps.add(() -> tasks.create(action));
		}
		return new Sequence(steps);
	}

	public Psyche psyche() { return psyche; }

	public Optional<Drive> currentDrive() { return Optional.ofNullable(currentDrive); }

	public Optional<Plan> currentPlan() { return currentPlan; }

	public List<Proposal> proposed() { return List.copyOf(proposed); }

	public record Plan(Drive drive, List<GoapAction> actions) {}

	public record TickResult(Planning planning, TaskOutcome task, Optional<Plan> activatedPlan) {
		public TickResult {
			activatedPlan = activatedPlan == null ? Optional.empty() : activatedPlan;
		}
		public boolean planned() { return planning == Planning.PLANNED; }
	}

	public enum Planning {
		SKIPPED_TIMER,
		NO_DRIVE,
		SAME_DRIVE,
		NO_GOAL,
		NO_PLAN,
		BLOCKED,
		PLANNED
	}

	public enum TaskOutcome {
		NONE,
		RUNNING,
		COMPLETED,
		FAILED,
		CANCELLED
	}
}
