package deus.brainless.limbic;

import deus.brainless.drive.Drive;

import java.util.List;

/**
 * One compiled declaration: sensor at {@code sensorIndex} in {@code [min, max]}
 * speaks for {@code drive}. {@code maxInclusive} controls whether {@code max} counts.
 */
public final class DriveBinding {

	private final String name;
	private final int sensorIndex;
	private final double min;
	private final double max;
	private final boolean maxInclusive;
	private final Drive drive;
	private final List<Cancellation> cancellations;

	DriveBinding(String name, int sensorIndex, double min, double max,
	             boolean maxInclusive, Drive drive, List<Cancellation> cancellations) {
		this.name = name;
		this.sensorIndex = sensorIndex;
		this.min = min;
		this.max = max;
		this.maxInclusive = maxInclusive;
		this.drive = drive;
		this.cancellations = List.copyOf(cancellations);
	}

	public String name() { return name; }
	public int sensorIndex() { return sensorIndex; }
	public double min() { return min; }
	public double max() { return max; }
	public boolean maxInclusive() { return maxInclusive; }
	public Drive drive() { return drive; }

	public boolean matches(double value) {
		return value >= min && (maxInclusive ? value <= max : value < max);
	}

	public boolean silenced(double value, Urges urges) {
		for (Cancellation c : cancellations) {
			if (value >= c.min() && value <= c.max() && urges.get(c.inhibitor()) >= c.threshold()) return true;
		}
		return false;
	}

	public String describe() {
		return name + "[" + min + "," + (maxInclusive ? "" : "<") + max + "] -> " + drive.id();
	}
}
