package deus.brainless.limbic;

import java.util.Objects;

/**
 * Name of a fact an agent senses (health, target distance…). Declared once and
 * shared by temperament inputs and the planner's state keys.
 */
public final class Fact {

	private final String key;

	private Fact(String key) {
		this.key = Objects.requireNonNull(key, "fact key");
		if (key.isBlank()) throw new IllegalArgumentException("fact key must not be blank");
	}

	public static Fact of(String key) {
		return new Fact(key);
	}

	public String key() {
		return key;
	}

	@Override
	public boolean equals(Object o) {
		return this == o || (o instanceof Fact other && key.equals(other.key));
	}

	@Override
	public int hashCode() {
		return key.hashCode();
	}

	@Override
	public String toString() {
		return key;
	}
}
