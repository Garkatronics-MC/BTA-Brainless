package deus.brainless.agent;

import deus.brainless.goap.GoapState;
import deus.brainless.limbic.Fact;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Facts an agent senses in one tick, keyed by {@link Fact}. A snapshot is the
 * single input to {@link Agent#tick(Snapshot)}: its values feed the psyche, and
 * the same names (with any declared ranges) seed the planner's world state.
 * Facts the planner invents as action effects stay outside the snapshot and
 * read as zero until an action sets them.
 */
public final class Snapshot {

	private final Map<Fact, Double> values;
	private final Map<Fact, float[]> ranges;

	private Snapshot(Builder builder) {
		this.values = Collections.unmodifiableMap(new LinkedHashMap<>(builder.values));
		Map<Fact, float[]> copied = new LinkedHashMap<>();
		builder.ranges.forEach((fact, range) -> copied.put(fact, range.clone()));
		this.ranges = Collections.unmodifiableMap(copied);
	}

	public static Builder builder() {
		return new Builder();
	}

	/** A snapshot holding a single fact. */
	public static Snapshot of(String fact, double value) {
		return builder().set(fact, value).build();
	}

	public static Snapshot of(Fact fact, double value) {
		return builder().set(fact, value).build();
	}

	public Map<Fact, Double> values() {
		return values;
	}

	/** Planner world state seeded with this snapshot's values and ranges. */
	public GoapState toGoapState() {
		GoapState state = new GoapState();
		for (Map.Entry<Fact, float[]> entry : ranges.entrySet()) {
			float[] range = entry.getValue();
			state.range(entry.getKey().key(), range[0], range[1]);
		}
		for (Map.Entry<Fact, Double> entry : values.entrySet()) {
			state.set(entry.getKey().key(), entry.getValue().floatValue());
		}
		return state;
	}

	public static final class Builder {
		private final Map<Fact, Double> values = new LinkedHashMap<>();
		private final Map<Fact, float[]> ranges = new LinkedHashMap<>();

		private Builder() {}

		public Builder set(Fact fact, double value) {
			values.put(Objects.requireNonNull(fact, "fact"), value);
			return this;
		}

		public Builder set(String fact, double value) {
			return set(Fact.of(fact), value);
		}

		/** Planner range for a fact; applied before its value is normalised. */
		public Builder range(Fact fact, float min, float max) {
			ranges.put(Objects.requireNonNull(fact, "fact"), new float[]{min, max});
			return this;
		}

		public Builder range(String fact, float min, float max) {
			return range(Fact.of(fact), min, max);
		}

		public Snapshot build() {
			return new Snapshot(this);
		}
	}
}
