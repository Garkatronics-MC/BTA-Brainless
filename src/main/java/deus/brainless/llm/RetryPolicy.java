package deus.brainless.llm;

/**
 * Retry policy for transient provider failures: at most {@code maxAttempts}
 * attempts, waiting {@code initialDelayMillis * 2^(failedAttempt-1)} between
 * them.
 */
public record RetryPolicy(int maxAttempts, long initialDelayMillis) {

	public static final RetryPolicy DEFAULT = new RetryPolicy(3, 500);

	public RetryPolicy {
		if (maxAttempts < 1) throw new IllegalArgumentException("maxAttempts must be >= 1");
		if (initialDelayMillis < 0) throw new IllegalArgumentException("initialDelayMillis must be >= 0");
	}

	/** No retry: a single attempt. */
	public static RetryPolicy none() {
		return new RetryPolicy(1, 0);
	}

	/** Delay after the given failed attempt (1-based), doubling each time. */
	long delayMillis(int failedAttempt) {
		int shift = Math.min(Math.max(failedAttempt - 1, 0), 30);
		long delay = initialDelayMillis * (1L << shift);
		return delay < 0 ? Long.MAX_VALUE : delay;
	}
}
