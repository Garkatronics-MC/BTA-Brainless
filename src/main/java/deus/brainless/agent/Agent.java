package deus.brainless.agent;

import deus.brainless.drive.Drive;
import deus.brainless.drive.Proposal;
import deus.brainless.goap.Goal;
import deus.brainless.goap.GoapAction;
import deus.brainless.goap.GoapActionSource;
import deus.brainless.goap.GoapPlanner;
import deus.brainless.goap.GoapState;
import deus.brainless.limbic.Psyche;
import deus.brainless.task.StopReason;
import deus.brainless.task.Task;
import deus.brainless.task.TaskController;
import deus.brainless.task.TaskExecution;
import deus.brainless.task.TaskFactory;
import deus.brainless.task.flow.Sequence;
import deus.brainless.utils.Timer;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * One tick: senses -> drives -> plan -> tasks on the controller.
 * Planning and doing stay separate — a {@link GoapAction} says what would be
 * true after it; the {@link Task} touches the real world.
 */
public final class Agent {

	/** Default urgency a proposal needs for its drive to be pursued. */
	public static final double DEFAULT_MIN_PRIORITY = 0.30;

	private final Psyche psyche;
	private final GoapPlanner planner;
	private final DriveGoals goals;
	private final TaskFactory<GoapAction> tasks;
	private final TaskController<Drive> taskController;
	private final Timer updateTimer;
	private GoapActionSource actionSource;
	private double minPriority = DEFAULT_MIN_PRIORITY;
	private Drive fallbackDrive;

	private final List<Proposal> proposed = new ArrayList<>();
	private Drive currentDrive;
	private Optional<Plan> currentPlan = Optional.empty();

	/**
	 * @param tasks provides a fresh {@link Task} per action when a plan starts
	 * @param timer gates how often tick may re-think
	 */
	public Agent(Psyche psyche,
	             GoapPlanner planner,
	             DriveGoals goals,
	             TaskFactory<GoapAction> tasks,
	             Timer timer) {
		this(psyche, planner, goals, tasks, timer, GoapActionSource.NONE);
	}

	public Agent(Psyche psyche,
	             GoapPlanner planner,
	             DriveGoals goals,
	             TaskFactory<GoapAction> tasks,
	             Timer timer,
	             GoapActionSource actionSource) {
		this.psyche = psyche;
		this.planner = planner;
		this.goals = goals;
		this.tasks = tasks;
		this.taskController = new TaskController<>();
		this.updateTimer = timer;
		this.actionSource = Objects.requireNonNull(actionSource, "actionSource");

		taskController.onFinished(run -> {
			if (run.origin() == currentDrive) finishCurrent();
		});
	}

	/** Lowest proposal priority that may be pursued; below it the fallback drive is used. */
	public Agent minPriority(double minPriority) {
		this.minPriority = minPriority;
		return this;
	}

	/** Drive pursued when no proposal clears {@link #minPriority(double)}, or {@code null} for none. */
	public Agent fallbackDrive(Drive fallbackDrive) {
		this.fallbackDrive = fallbackDrive;
		return this;
	}

	/** Adds another source of available actions (e.g. SmartObjects) to this agent. */
	public Agent addActionSource(GoapActionSource extra) {
		Objects.requireNonNull(extra, "extra");
		GoapActionSource current = this.actionSource;
		this.actionSource = world -> {
			List<GoapAction> combined = new ArrayList<>(current.actions(world));
			combined.addAll(extra.actions(world));
			return combined;
		};
		return this;
	}

	public Agent sense(String node, double value) {
		psyche.set(node, value);
		return this;
	}

	/** Advances the current task and, when the timer elapses, re-thinks and maybe starts a plan. */
	public TickResult tick(GoapState world) {
		updateTimer.tick();
		Planning planning = Planning.SKIPPED_TIMER;
		Optional<Plan> activatedPlan = Optional.empty();
		if (updateTimer.hasElapsed()) {
			updateTimer.reset();
			ThinkResult thought = think(world);
			planning = thought.planning();
			activatedPlan = thought.plan();
		}

		TaskOutcome taskOutcome = advanceTask();
		return new TickResult(planning, taskOutcome, activatedPlan);
	}

	private TaskOutcome advanceTask() {
		Optional<TaskExecution.Child<Drive>> current = taskController.current();
		if (current.isEmpty()) return TaskOutcome.NONE;

		TaskExecution.Child<Drive> run = current.get();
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

	private ThinkResult think(GoapState world) {
		proposed.clear();
		proposed.addAll(psyche.proposals());

		Optional<Drive> wanted = selectDrive();
		if (wanted.isEmpty()) return new ThinkResult(Planning.NO_DRIVE, Optional.empty());

		if (wanted.get().equals(currentDrive)) {
			return new ThinkResult(Planning.SAME_DRIVE, Optional.empty());
		}

		Optional<Goal> goal = goals.goalFor(wanted.get(), world);
		if (goal.isEmpty()) return new ThinkResult(Planning.NO_GOAL, Optional.empty());

		Optional<List<GoapAction>> actions = planner.compute(goal.get(), actionSource.actions(world));
		if (actions.isEmpty()) return new ThinkResult(Planning.NO_PLAN, Optional.empty());

		Plan plan = new Plan(wanted.get(), List.copyOf(actions.get()));
		if (!taskController.setCurrent(sequenceFor(plan), plan.drive())) {
			return new ThinkResult(Planning.BLOCKED, Optional.empty());
		}

		currentDrive = plan.drive();
		currentPlan = Optional.of(plan);
		return new ThinkResult(Planning.PLANNED, currentPlan);
	}

	/** Highest-priority proposal at or above the floor, else the fallback drive. */
	private Optional<Drive> selectDrive() {
		return proposed.stream()
			.filter(p -> p.priority() >= minPriority)
			.max(Comparator.comparingDouble(Proposal::priority))
			.map(Proposal::drive)
			.or(() -> Optional.ofNullable(fallbackDrive));
	}

	private void finishCurrent() {
		// The controller has already released the finished run; only bookkeeping stays.
		currentDrive = null;
		currentPlan = Optional.empty();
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

	private record ThinkResult(Planning planning, Optional<Plan> plan) {}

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
