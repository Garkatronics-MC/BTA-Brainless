package deus.brainless.llm;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

class OpenAiCompatibleProviderRetryTest {

	private static final String OK_BODY = """
		{"model":"m","choices":[{"message":{"role":"assistant","content":"ok"}}],"usage":{"prompt_tokens":1,"completion_tokens":2}}
		""";
	private static final String BASE_URL = "https://llm.example/v1";

	private FakeHttpTransport transport;

	@BeforeEach
	void setUp() {
		transport = new FakeHttpTransport();
	}

	private static LlmRequest request() {
		return LlmRequest.of("test-model", LlmRequest.Message.user("hi"));
	}

	private OpenAiCompatibleProvider provider(RetryPolicy policy, TestDelay delay) {
		return new OpenAiCompatibleProvider(
			BASE_URL, "secret-key", Map.of(), policy, transport, delay);
	}

	@Test
	void retryPolicyRejectsInvalidValuesAndNoneDisablesRetries() {
		assertThrows(IllegalArgumentException.class, () -> new RetryPolicy(0, 100));
		assertThrows(IllegalArgumentException.class, () -> new RetryPolicy(1, -1));
		assertEquals(1, RetryPolicy.none().maxAttempts());
		assertEquals(0, RetryPolicy.none().initialDelayMillis());
	}

	@Test
	void rateLimitThenSuccessRetriesAfterConfiguredDelay() {
		transport.reply(429, "{\"error\":\"slow down\"}");
		transport.reply(200, OK_BODY);
		TestDelay delay = new TestDelay(true);

		LlmResponse response = provider(new RetryPolicy(3, 100), delay).complete(request());

		assertEquals("ok", response.text());
		assertEquals(2, transport.hits());
		assertEquals(List.of(100L), delay.sleeps);
	}

	@Test
	void serverErrorsAreRetriedWithExponentialBackoffUntilCapThenLastStatusSurfaces() {
		transport.reply(500, "{\"error\":\"first\"}");
		transport.reply(502, "{\"error\":\"second\"}");
		transport.reply(503, "{\"error\":\"third\"}");
		TestDelay delay = new TestDelay(true);

		LlmException error = assertThrows(LlmException.class,
			() -> provider(new RetryPolicy(3, 50), delay).complete(request()));

		assertTrue(error.getMessage().contains("503"), error.getMessage());
		assertTrue(error.getMessage().contains("third"), error.getMessage());
		assertEquals(3, transport.hits());
		assertEquals(List.of(50L, 100L), delay.sleeps);
		assertFalse(error.getMessage().contains("secret-key"));
	}

	@Test
	void clientErrorsAreNeverRetried() {
		transport.reply(401, "{\"error\":\"bad auth\"}");
		TestDelay delay = new TestDelay(true);

		LlmException error = assertThrows(LlmException.class,
			() -> provider(new RetryPolicy(5, 100), delay).complete(request()));

		assertTrue(error.getMessage().contains("401"), error.getMessage());
		assertEquals(1, transport.hits());
		assertTrue(delay.sleeps.isEmpty());
	}

	@Test
	void noRetryPolicyFailsOnFirstRetryableStatus() {
		transport.reply(429, "{\"error\":\"slow down\"}");
		TestDelay delay = new TestDelay(true);

		LlmException error = assertThrows(LlmException.class,
			() -> provider(RetryPolicy.none(), delay).complete(request()));

		assertTrue(error.getMessage().contains("429"), error.getMessage());
		assertEquals(1, transport.hits());
		assertTrue(delay.sleeps.isEmpty());
	}

	@Test
	void asyncRetriesWithoutBlockingTheCallingThread() throws Exception {
		transport.reply(429, "{\"error\":\"slow down\"}");
		transport.reply(200, OK_BODY);
		TestDelay delay = new TestDelay(false);

		CompletableFuture<LlmResponse> future =
			provider(new RetryPolicy(2, 250), delay).completeAsync(request());

		assertTrue(delay.delayRequested.await(5, TimeUnit.SECONDS), "the retry delay was not scheduled");
		assertFalse(future.isDone(), "the future must not complete while the retry delay is pending");
		assertTrue(delay.sleeps.isEmpty(), "async retries must not use the blocking sleeper");
		assertEquals(List.of(250L), delay.waits);
		assertEquals(1, transport.hits());

		delay.pending.get(0).complete(null);
		assertEquals("ok", future.get(5, TimeUnit.SECONDS).text());
		assertEquals(2, transport.hits());
	}

	@Test
	void asyncExhaustionFailsWithTheLastStatus() {
		transport.reply(500, "{\"error\":\"one\"}");
		transport.reply(503, "{\"error\":\"two\"}");
		TestDelay delay = new TestDelay(true);

		CompletableFuture<LlmResponse> future =
			provider(new RetryPolicy(2, 10), delay).completeAsync(request());

		ExecutionException thrown = assertThrows(ExecutionException.class,
			() -> future.get(5, TimeUnit.SECONDS));
		assertInstanceOf(LlmException.class, thrown.getCause());
		assertTrue(thrown.getCause().getMessage().contains("503"), thrown.getCause().getMessage());
		assertEquals(2, transport.hits());
		assertEquals(List.of(10L), delay.waits);
	}

	private static final class TestDelay implements Delay {
		final List<Long> sleeps = new CopyOnWriteArrayList<>();
		final List<Long> waits = new CopyOnWriteArrayList<>();
		final List<CompletableFuture<Void>> pending = new CopyOnWriteArrayList<>();
		final CountDownLatch delayRequested = new CountDownLatch(1);
		private final boolean completeImmediately;

		TestDelay(boolean completeImmediately) {
			this.completeImmediately = completeImmediately;
		}

		@Override
		public void sleep(long millis) {
			sleeps.add(millis);
		}

		@Override
		public CompletableFuture<Void> delay(long millis, Executor executor) {
			waits.add(millis);
			CompletableFuture<Void> future = new CompletableFuture<>();
			pending.add(future);
			if (completeImmediately) future.complete(null);
			delayRequested.countDown();
			return future;
		}
	}
}
