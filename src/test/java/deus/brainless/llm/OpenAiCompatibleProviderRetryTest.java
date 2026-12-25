package deus.brainless.llm;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class OpenAiCompatibleProviderRetryTest {

	private static final String OK_BODY = """
		{"model":"m","choices":[{"message":{"role":"assistant","content":"ok"}}],"usage":{"prompt_tokens":1,"completion_tokens":2}}
		""";

	private HttpServer server;
	private final Queue<Reply> script = new ConcurrentLinkedQueue<>();
	private final AtomicInteger hits = new AtomicInteger();

	@BeforeEach
	void startServer() throws IOException {
		server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		server.createContext("/", this::handle);
		server.start();
	}

	@AfterEach
	void stopServer() {
		server.stop(0);
	}

	private void handle(HttpExchange exchange) throws IOException {
		exchange.getRequestBody().readAllBytes();
		hits.incrementAndGet();
		Reply reply = script.poll();
		if (reply == null) reply = new Reply(200, OK_BODY);
		byte[] bytes = reply.body().getBytes(StandardCharsets.UTF_8);
		exchange.getResponseHeaders().add("Content-Type", "application/json");
		exchange.sendResponseHeaders(reply.status(), bytes.length);
		try (var out = exchange.getResponseBody()) {
			out.write(bytes);
		}
	}

	private String baseUrl() {
		return "http://127.0.0.1:" + server.getAddress().getPort() + "/v1";
	}

	private static LlmRequest request() {
		return LlmRequest.of("test-model", LlmRequest.Message.user("hi"));
	}

	private OpenAiCompatibleProvider provider(RetryPolicy policy, TestDelay delay) {
		return new OpenAiCompatibleProvider(
			baseUrl(), "secret-key", Map.of(), policy, HttpClient.newHttpClient(), delay);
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
		script.add(new Reply(429, "{\"error\":\"slow down\"}"));
		script.add(new Reply(200, OK_BODY));
		TestDelay delay = new TestDelay(true);

		LlmResponse response = provider(new RetryPolicy(3, 100), delay).complete(request());

		assertEquals("ok", response.text());
		assertEquals(2, hits.get());
		assertEquals(List.of(100L), delay.sleeps);
	}

	@Test
	void serverErrorsAreRetriedWithExponentialBackoffUntilCapThenLastStatusSurfaces() {
		script.add(new Reply(500, "{\"error\":\"first\"}"));
		script.add(new Reply(502, "{\"error\":\"second\"}"));
		script.add(new Reply(503, "{\"error\":\"third\"}"));
		TestDelay delay = new TestDelay(true);

		LlmException error = assertThrows(LlmException.class,
			() -> provider(new RetryPolicy(3, 50), delay).complete(request()));

		assertTrue(error.getMessage().contains("503"), error.getMessage());
		assertTrue(error.getMessage().contains("third"), error.getMessage());
		assertEquals(3, hits.get());
		assertEquals(List.of(50L, 100L), delay.sleeps);
		assertFalse(error.getMessage().contains("secret-key"));
	}

	@Test
	void clientErrorsAreNeverRetried() {
		script.add(new Reply(401, "{\"error\":\"bad auth\"}"));
		TestDelay delay = new TestDelay(true);

		LlmException error = assertThrows(LlmException.class,
			() -> provider(new RetryPolicy(5, 100), delay).complete(request()));

		assertTrue(error.getMessage().contains("401"), error.getMessage());
		assertEquals(1, hits.get());
		assertTrue(delay.sleeps.isEmpty());
	}

	@Test
	void noRetryPolicyFailsOnFirstRetryableStatus() {
		script.add(new Reply(429, "{\"error\":\"slow down\"}"));
		TestDelay delay = new TestDelay(true);

		LlmException error = assertThrows(LlmException.class,
			() -> provider(RetryPolicy.none(), delay).complete(request()));

		assertTrue(error.getMessage().contains("429"), error.getMessage());
		assertEquals(1, hits.get());
		assertTrue(delay.sleeps.isEmpty());
	}

	@Test
	void asyncRetriesWithoutBlockingTheCallingThread() throws Exception {
		script.add(new Reply(429, "{\"error\":\"slow down\"}"));
		script.add(new Reply(200, OK_BODY));
		TestDelay delay = new TestDelay(false);

		CompletableFuture<LlmResponse> future =
			provider(new RetryPolicy(2, 250), delay).completeAsync(request());

		assertTrue(delay.delayRequested.await(5, TimeUnit.SECONDS), "the retry delay was not scheduled");
		assertFalse(future.isDone(), "the future must not complete while the retry delay is pending");
		assertTrue(delay.sleeps.isEmpty(), "async retries must not use the blocking sleeper");
		assertEquals(List.of(250L), delay.waits);
		assertEquals(1, hits.get());

		delay.pending.get(0).complete(null);
		assertEquals("ok", future.get(5, TimeUnit.SECONDS).text());
		assertEquals(2, hits.get());
	}

	@Test
	void asyncExhaustionFailsWithTheLastStatus() {
		script.add(new Reply(500, "{\"error\":\"one\"}"));
		script.add(new Reply(503, "{\"error\":\"two\"}"));
		TestDelay delay = new TestDelay(true);

		CompletableFuture<LlmResponse> future =
			provider(new RetryPolicy(2, 10), delay).completeAsync(request());

		ExecutionException thrown = assertThrows(ExecutionException.class,
			() -> future.get(5, TimeUnit.SECONDS));
		assertInstanceOf(LlmException.class, thrown.getCause());
		assertTrue(thrown.getCause().getMessage().contains("503"), thrown.getCause().getMessage());
		assertEquals(2, hits.get());
		assertEquals(List.of(10L), delay.waits);
	}

	private record Reply(int status, String body) {}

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
