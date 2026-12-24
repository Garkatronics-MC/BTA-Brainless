package deus.brainless.goap;

/** A node on the planner's internal search frontier, ordered by {@link #f}. */
final class StateNode implements Comparable<StateNode> {

	final String id;
	final GoapState state;
	double g = 0.0;
	double f = 0.0;
	StateNode parent = null;
	GoapAction action = null;

	StateNode(String id, GoapState state) {
		this.id = id;
		this.state = state;
	}

	@Override
	public int compareTo(StateNode other) {
		return Double.compare(this.f, other.f);
	}
}
