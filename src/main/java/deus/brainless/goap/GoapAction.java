package deus.brainless.goap;

import deus.brainless.body.MobBody;
import deus.brainless.task.Task;

import java.util.Objects;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.ToDoubleFunction;

/**
 * One action an agent can plan and perform: the planner's view of it
 * (precondition, effect, cost) and how to build the {@link Task} that carries it
 * out for a given body.
 */
public class GoapAction {

	private final String id;
	private final ToDoubleFunction<GoapState> cost;
	private final Predicate<GoapState> precondition;
	private final Function<GoapState, GoapState> apply;
	private final Function<MobBody, Task> task;

	public GoapAction(String id, Predicate<GoapState> precondition, Function<GoapState, GoapState> apply, ToDoubleFunction<GoapState> cost, Function<MobBody, Task> task) {
		this.id = Objects.requireNonNull(id, "id");
		this.precondition = Objects.requireNonNull(precondition, "precondition");
		this.apply = Objects.requireNonNull(apply, "apply");
		this.cost = Objects.requireNonNull(cost, "cost");
		this.task = Objects.requireNonNull(task, "task");
	}

	/** Builds the task that performs this action on {@code body}. */
	public Task createTask(MobBody body) {
		Task created = task.apply(body);
		return Objects.requireNonNull(created, "action '" + id + "' created no task");
	}

	/** The same planner specification paired with a different task builder. */
	public GoapAction withTask(Function<MobBody, Task> otherTask) {
		return new GoapAction(id, precondition, apply, cost, Objects.requireNonNull(otherTask, "task"));
	}

	public boolean canApply(GoapState state) {
		return precondition.test(state);
	}

	public GoapState apply(GoapState state) {
		return apply.apply(state.copy());
	}

	public double cost(GoapState state) {
		return (double) cost.applyAsDouble(state);
	}

	public String id() {
		return id;
	}
}
