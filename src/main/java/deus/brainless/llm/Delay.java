package deus.brainless.llm;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;

/** Waiting seam so retries can be tested without wall-clock sleeps. */
interface Delay {

	void sleep(long millis) throws InterruptedException;

	CompletableFuture<Void> delay(long millis, Executor executor);

	Delay SYSTEM = new Delay() {
		@Override
		public void sleep(long millis) throws InterruptedException {
			Thread.sleep(millis);
		}

		@Override
		public CompletableFuture<Void> delay(long millis, Executor executor) {
			Executor delayed = CompletableFuture.delayedExecutor(millis, TimeUnit.MILLISECONDS, executor);
			return CompletableFuture.runAsync(() -> {}, delayed);
		}
	};
}
