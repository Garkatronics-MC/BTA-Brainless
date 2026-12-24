package deus.brainless.utils;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class TimerTest {

	@Test
	void tickTimerElapsesAfterRequestedTicksAndResets() {
		Timer timer = Timer.fromTicks(3);
		assertFalse(timer.hasElapsed());

		timer.tick().tick();
		assertFalse(timer.hasElapsed());

		timer.tick();
		assertTrue(timer.hasElapsed());

		timer.reset();
		assertFalse(timer.hasElapsed());
		timer.tick();
		assertFalse(timer.hasElapsed());
	}

	@Test
	void secondsTimerRoundsUpToTicks() {
		Timer timer = Timer.fromSecs(0.15);
		timer.tick().tick();
		assertFalse(timer.hasElapsed());
		timer.tick();
		assertTrue(timer.hasElapsed());
	}

	@Test
	void zeroAndInfiniteDurationsBehave() {
		assertTrue(Timer.fromTicks(0).hasElapsed());
		Timer never = Timer.fromSecs(Double.POSITIVE_INFINITY);
		for (int i = 0; i < 100; i++) never.tick();
		assertFalse(never.hasElapsed());
	}

	@Test
	void invalidDurationsAreRejected() {
		assertThrows(IllegalArgumentException.class, () -> Timer.fromTicks(-1));
		assertThrows(IllegalArgumentException.class, () -> Timer.fromSecs(-0.1));
		assertThrows(IllegalArgumentException.class, () -> Timer.fromSecs(Double.NaN));
	}

	@Test
	void toStringReportsRequestedAndElapsedTicks() {
		Timer timer = Timer.fromTicks(4);
		timer.tick().tick();
		assertTrue(timer.toString().contains("4t requested"));
		assertTrue(timer.toString().contains("2t elapsed"));
	}
}
