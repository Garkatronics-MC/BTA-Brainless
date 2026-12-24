package deus.brainless.goap;

import java.util.*;

public class GoapPlanner {

	private final Set<GoapAction> actions = new LinkedHashSet<>();

	public GoapPlanner() {}

	public GoapPlanner(Collection<GoapAction> actions) {
		this.actions.addAll(actions);
	}

	public GoapPlanner addAction(GoapAction action) {
		actions.add(Objects.requireNonNull(action));
		return this;
	}

	public GoapPlanner addAction(Set<GoapAction> actions) {
		actions.addAll(Objects.requireNonNull(actions));
		return this;
	}

	public GoapPlanner removeAction(GoapAction action) {
		actions.remove(action);
		return this;
	}

	public boolean hasAction(GoapAction action) {
		return actions.contains(action);
	}

	public List<GoapAction> actions() {
		return List.copyOf(actions);
	}

	private List<GoapAction> planFrom(StateNode node) {
		List<GoapAction> plan = new ArrayList<>();

		for (StateNode current = node; current.parent != null; current = current.parent) {
			plan.add(current.action);
		}

		Collections.reverse(plan);
		return plan;
	}

	public Optional<List<GoapAction>> compute(Goal goal) {
		return compute(goal, List.of());
	}

	public Optional<List<GoapAction>> compute(Goal goal, Collection<GoapAction> additionalActions) {
		Objects.requireNonNull(goal, "goal");
		Map<String, GoapAction> candidates = new LinkedHashMap<>();
		for (GoapAction action : actions) addCandidate(candidates, action);
		if (additionalActions != null) {
			for (GoapAction action : additionalActions) {
				if (action != null) addCandidate(candidates, action);
			}
		}
		Collection<GoapAction> available = candidates.values();
		GoapState start = goal.start();

		PriorityQueue<StateNode> open = new PriorityQueue<>();
		Map<String, Double> bestG = new HashMap<>();

		StateNode root = new StateNode(start.toKey(), start);
		root.f = goal.heuristic().applyAsDouble(start);

		bestG.put(root.id, 0.0);
		open.add(root);

		while (!open.isEmpty()) {
			StateNode current = open.poll();

			if (current.g > bestG.getOrDefault(
				current.id, Double.POSITIVE_INFINITY)) {
				continue;
			}

			if (goal.satisfied().test(current.state)) {
				return Optional.of(planFrom(current));
			}

			for (GoapAction action : available) {
				if (!action.canApply(current.state)) {
					continue;
				}

				GoapState state = action.apply(current.state.copy());
				StateNode next = new StateNode(state.toKey(), state);
				next.g = current.g + action.cost(current.state);

				if (bestG.getOrDefault(
					next.id, Double.POSITIVE_INFINITY) <= next.g) {
					continue;
				}

				next.parent = current;
				next.action = action;
				next.f = next.g + goal.heuristic().applyAsDouble(state);

				bestG.put(next.id, next.g);
				open.add(next);
			}
		}

		return Optional.empty();
	}

	private static void addCandidate(Map<String, GoapAction> candidates, GoapAction action) {
		GoapAction existing = candidates.get(action.id());
		if (existing == null) {
			candidates.put(action.id(), action);
		} else if (existing != action) {
			throw new IllegalArgumentException("Duplicate GOAP action id: " + action.id());
		}
	}
}
