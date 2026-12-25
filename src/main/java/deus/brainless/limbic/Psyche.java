package deus.brainless.limbic;

import deus.brainless.drive.Proposal;

import java.util.List;
import java.util.Objects;

/**
 * A compiled {@link Temperament} plus this agent's own state. The compiled plan
 * is immutable and can be shared by many psyches. Evaluating is pure; the world
 * reaches the psyche through {@link #set(String, double)} before
 * {@link #proposals()}.
 */
public final class Psyche {

	private final CompiledTemperament plan;
	private final Urges urges;
	private final DrivePolicy policy;

	public Psyche(CompiledTemperament plan) {
		this(plan, new AbsoluteThresholdPolicy());
	}

	public Psyche(CompiledTemperament plan, DrivePolicy policy) {
		this.plan = Objects.requireNonNull(plan, "plan");
		this.urges = plan.newState();
		this.policy = Objects.requireNonNull(policy, "policy");
	}

	public List<Proposal> proposals() {
		plan.evaluate(urges);
		return policy.evaluate(urges, plan.driveBindings());
	}

	public double get(String name) {
		return urges.get(plan.indexOf(name));
	}

	public Psyche set(String name, double value) {
		urges.set(plan.indexOf(name), value);
		return this;
	}
}
