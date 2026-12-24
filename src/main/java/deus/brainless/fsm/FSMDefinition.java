package deus.brainless.fsm;

import java.util.*;
import java.util.function.BiConsumer;

public final class FSMDefinition<C> {
	private final Map<FSMState, FSMTransition<C>> transitions;
	private final Map<FSMState, List<FSMRule<C>>> scoped;
	private final List<FSMRule<C>> global;
	private final Map<FSMState, BiConsumer<C, FSMState>> onEnter;
	private final Map<FSMState, BiConsumer<C, FSMState>> onExit;

	private FSMDefinition(Builder<C> b) {
		this.transitions = Map.copyOf(b.transitions);

		Map<FSMState, List<FSMRule<C>>> scopedCopy = new HashMap<>();
		b.scoped.forEach((state, rules) -> scopedCopy.put(state, List.copyOf(rules)));
		this.scoped = Map.copyOf(scopedCopy);

		this.global = List.copyOf(b.global);
		this.onEnter = Map.copyOf(b.onEnter);
		this.onExit = Map.copyOf(b.onExit);
	}

	FSMState resolve(C context, FSMState from) {
		FSMTransition<C> t = transitions.get(from);
		return t == null ? null : t.apply(context);
	}

	BiConsumer<C, FSMState> onEnter(FSMState state) {
		return onEnter.get(state);
	}

	BiConsumer<C, FSMState> onExit(FSMState state) {
		return onExit.get(state);
	}

	public static <C> Builder<C> builder() { return new Builder<>(); }

	FSMState evaluate(C context, FSMState current) {
		for (FSMRule<C> r : scoped.getOrDefault(current, List.of()))
			if (r.condition().test(context)) return r.target();
		for (FSMRule<C> r : global)
			if (r.condition().test(context)) return r.target();
		return null;
	}

	public static final class Builder<C> {
		private final Map<FSMState, FSMTransition<C>> transitions = new HashMap<>();
		private final Map<FSMState, List<FSMRule<C>>> scoped = new HashMap<>();
		private final List<FSMRule<C>> global = new ArrayList<>();
		private final Map<FSMState, BiConsumer<C, FSMState>> onEnter = new HashMap<>();
		private final Map<FSMState, BiConsumer<C, FSMState>> onExit = new HashMap<>();

		/** Declares the transition taken when the machine is currently in {@code from}. */
		public Builder<C> transition(FSMState from, FSMTransition<C> t) {
			transitions.put(Objects.requireNonNull(from, "from"), Objects.requireNonNull(t, "transition"));
			return this;
		}

		public Builder<C> whileIn(FSMState s, FSMCondition<C> c, FSMState target) {
			scoped.computeIfAbsent(s, k -> new ArrayList<>()).add(new FSMRule<>(c, target));
			return this;
		}

		public Builder<C> always(FSMCondition<C> c, FSMState target) {
			global.add(new FSMRule<>(c, target));
			return this;
		}

		public Builder<C> onEnter(FSMState state, BiConsumer<C, FSMState> handler) {
			onEnter.put(state, handler);
			return this;
		}

		public Builder<C> onExit(FSMState state, BiConsumer<C, FSMState> handler) {
			onExit.put(state, handler);
			return this;
		}

		public FSMDefinition<C> build() {
			return new FSMDefinition<>(this);
		}
	}
}
