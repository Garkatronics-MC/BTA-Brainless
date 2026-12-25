package deus.brainless.limbic;

import deus.brainless.drive.Proposal;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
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
		this(plan, new BandPolicy());
	}

	public Psyche(CompiledTemperament plan, DrivePolicy policy) {
		this.plan = Objects.requireNonNull(plan, "plan");
		this.urges = plan.newState();
		this.policy = Objects.requireNonNull(policy, "policy");
	}

	/**
	 * Applies one tick's sensed values. Every declared input must be present and
	 * no unknown fact is accepted; either mismatch fails with
	 * {@link IllegalArgumentException} instead of reading as zero.
	 */
	public void apply(Map<Fact, Double> values) {
		Objects.requireNonNull(values, "values");
		Map<String, Integer> inputs = plan.inputs();
		Map<String, Double> byName = new HashMap<>();
		for (Map.Entry<Fact, Double> entry : values.entrySet()) {
			byName.put(Objects.requireNonNull(entry.getKey(), "fact").key(),
				Objects.requireNonNull(entry.getValue(), "value"));
		}
		for (String name : inputs.keySet()) {
			if (!byName.containsKey(name)) throw new IllegalArgumentException("Missing sensed fact: " + name);
		}
		for (Map.Entry<String, Double> entry : byName.entrySet()) {
			Integer index = inputs.get(entry.getKey());
			if (index == null) throw new IllegalArgumentException("Unknown sensed fact: " + entry.getKey());
			urges.set(index, entry.getValue());
		}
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
