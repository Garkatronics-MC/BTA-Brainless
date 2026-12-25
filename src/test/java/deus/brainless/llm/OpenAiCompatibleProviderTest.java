package deus.brainless.llm;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.*;

class OpenAiCompatibleProviderTest {

	private static final ObjectMapper MAPPER = new ObjectMapper();

	private HttpServer server;
	private final List<Captured> requests = new CopyOnWriteArrayList<>();
	private volatile Function<Captured, Reply> responder = request -> new Reply(200, "{}");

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
		byte[] body = exchange.getRequestBody().readAllBytes();
		Captured captured = new Captured(
			exchange.getRequestMethod(),
			exchange.getRequestURI().getPath(),
			exchange.getRequestHeaders(),
			new String(body, StandardCharsets.UTF_8)
		);
		requests.add(captured);
		Reply reply = responder.apply(captured);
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
		return new LlmRequest("test-model", List.of(
			LlmRequest.Message.system("be brief"),
			LlmRequest.Message.user("hello")
		));
	}

	private static final String OK_BODY = """
		{
		  "model": "response-model",
		  "choices": [{"index": 0, "message": {"role": "assistant", "content": "Hi there"}}],
		  "usage": {"prompt_tokens": 12, "completion_tokens": 3}
		}
		""";

	@Test
	void completesSynchronouslySendingOpenAiShapeAndParsingUsage() throws Exception {
		responder = r -> new Reply(200, OK_BODY);
		OpenAiCompatibleProvider provider = new OpenAiCompatibleProvider(baseUrl(), "secret-key");

		LlmResponse response = provider.complete(request());

		assertEquals("Hi there", response.text());
		assertEquals("response-model", response.model());
		assertEquals(new LlmResponse.Usage(12, 3), response.usage());

		Captured sent = requests.get(0);
		assertEquals("POST", sent.method());
		assertEquals("/v1/chat/completions", sent.path());
		assertEquals("Bearer secret-key", sent.header("Authorization"));
		assertTrue(sent.header("Content-Type").startsWith("application/json"));

		JsonNode json = MAPPER.readTree(sent.body());
		assertEquals("test-model", json.get("model").asText());
		assertEquals(2, json.get("messages").size());
		assertEquals("system", json.get("messages").get(0).get("role").asText());
		assertEquals("be brief", json.get("messages").get(0).get("content").asText());
		assertEquals("user", json.get("messages").get(1).get("role").asText());
		assertEquals("hello", json.get("messages").get(1).get("content").asText());
	}

	@Test
	void completesAsynchronously() throws Exception {
		responder = r -> new Reply(200, OK_BODY);
		OpenAiCompatibleProvider provider = new OpenAiCompatibleProvider(baseUrl(), "secret-key");

		CompletableFuture<LlmResponse> future = provider.completeAsync(request());
		LlmResponse response = future.get(5, TimeUnit.SECONDS);

		assertEquals("Hi there", response.text());
		assertEquals(1, requests.size());
	}

	@Test
	void providerSeamProvidesDefaultAsyncDelegation() throws Exception {
		LlmProvider fake = request -> new LlmResponse("ok", request.model(), new LlmResponse.Usage(0, 0));

		LlmResponse response = fake.completeAsync(request()).get(5, TimeUnit.SECONDS);

		assertEquals("ok", response.text());
		assertEquals("test-model", response.model());
	}

	@Test
	void blankApiKeyFailsVisiblyBeforeAnyRequest() {
		LlmException error = assertThrows(LlmException.class,
			() -> new OpenAiCompatibleProvider(baseUrl(), "   "));

		assertTrue(error.getMessage().toLowerCase().contains("api key"), error.getMessage());
		assertTrue(requests.isEmpty());
	}

	@Test
	void nonSuccessResponseBecomesProviderErrorWithoutLeakingKey() {
		responder = r -> new Reply(401, "{\"error\":\"invalid key\"}");
		OpenAiCompatibleProvider provider = new OpenAiCompatibleProvider(baseUrl(), "top-secret-key");

		LlmException error = assertThrows(LlmException.class, () -> provider.complete(request()));

		assertTrue(error.getMessage().contains("401"), error.getMessage());
		assertTrue(error.getMessage().contains("invalid key"), error.getMessage());
		assertFalse(error.getMessage().contains("top-secret-key"), error.getMessage());
		assertFalse(error.getMessage().contains("Bearer"), error.getMessage());
	}

	@Test
	void unparseableOrEmptyResponseBecomesProviderError() {
		responder = r -> new Reply(200, "not json");
		OpenAiCompatibleProvider provider = new OpenAiCompatibleProvider(baseUrl(), "secret-key");
		LlmException badJson = assertThrows(LlmException.class, () -> provider.complete(request()));
		assertTrue(badJson.getMessage().toLowerCase().contains("response"), badJson.getMessage());

		responder = r -> new Reply(200, "{\"choices\":[]}");
		LlmException noChoices = assertThrows(LlmException.class, () -> provider.complete(request()));
		assertTrue(noChoices.getMessage().toLowerCase().contains("response"), noChoices.getMessage());
	}

	@Test
	void missingBaseUrlFailsVisibly() {
		assertThrows(LlmException.class, () -> new OpenAiCompatibleProvider("  ", "key"));
	}

	private record Captured(String method, String path, Map<String, List<String>> headers, String body) {
		String header(String name) {
			return headers.entrySet().stream()
				.filter(e -> e.getKey().equalsIgnoreCase(name))
				.findFirst()
				.map(e -> String.join(",", e.getValue()))
				.orElse(null);
		}
	}

	private record Reply(int status, String body) {}

}
