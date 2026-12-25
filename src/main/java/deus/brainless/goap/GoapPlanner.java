package deus.brainless.goap;

import java.util.*;

/** Stateless A* planner: computes a plan from a goal and the candidate actions. */
public class GoapPlanner {

	public GoapPlanner() {}

	private List<GoapAction> planFrom(StateNode node) {
		List<GoapAction> plan = new ArrayList<>();

		for (StateNode current = node; current.parent != null; current = current.parent) {
			plan.add(current.action);
		}

		Collections.reverse(plan);
		return plan;
	}

	public Optional<List<GoapAction>> compute(Goal goal, Collection<GoapAction> available) {
		Objects.requireNonNull(goal, "goal");
		Map<String, GoapAction> candidates = new LinkedHashMap<>();
		if (available != null) {
			for (GoapAction action : available) {
				if (action != null) addCandidate(candidates, action);
			}
		}
		Collection<GoapAction> actions = candidates.values();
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

			for (GoapAction action : actions) {
				if (!action.canApply(current.state)) {
					continue;
				}

				GoapState state = action.apply(current.state);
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
