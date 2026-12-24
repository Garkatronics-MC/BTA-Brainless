package deus.brainless.limbic;

/** Value range where a sensor is silenced while the inhibitor stays at or above its threshold. */
record Cancellation(double min, double max, int inhibitor, double threshold) {

	boolean applies(double value, Urges urges) {
		return value >= min && value <= max && urges.get(inhibitor) >= threshold;
	}
}
