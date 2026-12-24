package deus.brainless.limbic;

import deus.brainless.drive.Proposal;

import java.util.List;

/**
 * A compiled {@link Temperament} plus this agent's own state. Evaluating is
 * pure; the world reaches the psyche through {@link #set(String, double)}
 * before {@link #proposals()}.
 */
public final class Psyche {

	private final CompiledTemperament plan;
	private final Temperament template;
	private final Urges urges;
	private final DrivePolicy policy;

	public Psyche(Temperament template) {
		this(template.compile(), template, new AbsoluteThresholdPolicy());
	}

	public Psyche(Temperament template, DrivePolicy policy) {
		this(template.compile(), template, policy);
	}

	public Psyche(Temperament template, Urges urges, DrivePolicy policy) {
		this(template.compile(), template, urges, policy);
	}

	private Psyche(CompiledTemperament plan, Temperament template, DrivePolicy policy) {
		this(plan, template, plan.newState(), policy);
	}

	private Psyche(CompiledTemperament plan, Temperament template, Urges urges, DrivePolicy policy) {
		this.plan = plan;
		this.template = template;
		this.urges = urges;
		this.policy = policy;
	}

	public List<Proposal> proposals() {
		plan.evaluate(urges);
		return policy.evaluate(urges, plan.driveBindings());
	}

	public void reset() {
		for (int i = 0; i < plan.sensorCount(); i++) {
			urges.set(i, plan.initialValue(i));
		}
	}

	public Urges copyState() {
		return this.urges.copy();
	}

	public Psyche cloneAgent() {
		return new Psyche(plan, template, plan.newState(), policy);
	}

	public double get(String name) {
		return urges.get(plan.indexOf(name));
	}

	public Psyche set(String name, double value) {
		urges.set(plan.indexOf(name), value);
		return this;
	}

	public Temperament template() {
		return template;
	}

	public Urges state() {
		return urges;
	}

	public DrivePolicy policy() {
		return policy;
	}
}
