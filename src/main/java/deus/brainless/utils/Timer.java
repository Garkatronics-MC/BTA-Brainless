package deus.brainless.utils;

/** Tick-domain timer; durations round up. */
public final class Timer {

	private static final long TICKS_PER_SECOND = 20;
	private static final long NANOS_PER_TICK = 50_000_000L;
	private static final long NANOS_PER_SECOND = TICKS_PER_SECOND * NANOS_PER_TICK;

	private final long durationNanos;
	private long elapsedNanos;

	private Timer(long durationNanos) {
		this.durationNanos = durationNanos;
	}

	/** @throws IllegalArgumentException if negative */
	public static Timer fromTicks(long ticks) {
		if (ticks < 0) throw new IllegalArgumentException("ticks must be >= 0, was " + ticks);
		return new Timer(Math.multiplyExact(ticks, NANOS_PER_TICK));
	}

	/** Infinity means "never". @throws IllegalArgumentException if negative or NaN */
	public static Timer fromSecs(double seconds) {
		if (Double.isNaN(seconds) || seconds < 0)
			throw new IllegalArgumentException("seconds must be >= 0, was " + seconds);
		if (Double.isInfinite(seconds)) return new Timer(Long.MAX_VALUE);
		return new Timer(Math.round(seconds * NANOS_PER_SECOND));
	}

	public Timer reset() {
		elapsedNanos = 0;
		return this;
	}

	public Timer tick() {
		if (elapsedNanos > Long.MAX_VALUE - NANOS_PER_TICK) elapsedNanos = Long.MAX_VALUE;
		else elapsedNanos += NANOS_PER_TICK;
		return this;
	}

	public boolean hasElapsed() {
		return elapsedNanos >= durationNanos;
	}

	private static long ticksCeil(long nanos) {
		if (nanos <= 0) return 0;
		long whole = nanos / NANOS_PER_TICK;
		return nanos % NANOS_PER_TICK == 0 ? whole : whole + 1;
	}

	@Override
	public String toString() {
		return "Timer[" + ticksCeil(durationNanos) + "t requested, "
			+ elapsedNanos / NANOS_PER_TICK + "t elapsed]";
	}
}
