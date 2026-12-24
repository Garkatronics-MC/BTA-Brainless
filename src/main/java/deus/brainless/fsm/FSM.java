package deus.brainless.fsm;

import java.util.function.BiConsumer;

public final class FSM<C> {
	private final FSMDefinition<C> definition;
	private FSMState current;
	private FSMState previous;

	public FSM(FSMDefinition<C> definition, FSMState initial) {
		this.definition = definition;
		this.current = initial;
	}

	/** Applies the transition declared for the current state. */
	public boolean dispatch(C context) {
		FSMState next = definition.resolve(context, current);
		return next != null && transitionTo(context, next);
	}

	public void forceState(C context, FSMState state) {
		if (state == null || sameState(current, state)) return;
		transitionTo(context, state);
	}

	public boolean update(C context) {
		FSMState target = definition.evaluate(context, current);
		if (target == null || sameState(current, target)) return false;
		return transitionTo(context, target);
	}

	private boolean transitionTo(C context, FSMState next) {
		if (sameState(current, next)) return false;

		BiConsumer<C, FSMState> exit = definition.onExit(current);
		if (exit != null) exit.accept(context, next);

		previous = current;
		current = next;

		BiConsumer<C, FSMState> enter = definition.onEnter(current);
		if (enter != null) enter.accept(context, previous);
		return true;
	}

	private static boolean sameState(FSMState a, FSMState b) {
		return a == b || (a != null && a.equals(b));
	}

	public FSMState current()  { return current; }
	public FSMState previous() { return previous; }
}
