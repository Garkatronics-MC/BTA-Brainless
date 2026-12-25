package deus.brainless.llm;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.*;

class LlmProvidersTest {

	private static final String OK_BODY = """
		{"model":"m","choices":[{"message":{"role":"assistant","content":"ok"}}],"usage":{"prompt_tokens":1,"completion_tokens":2}}
		""";

	private HttpServer server;
	private final List<Captured> requests = new CopyOnWriteArrayList<>();
	private final Map<String, String> lastHeaders = new HashMap<>();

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
		lastHeaders.clear();
		exchange.getRequestHeaders().forEach((key, values) ->
			lastHeaders.put(key.toLowerCase(), String.join(",", values)));
		requests.add(new Captured(exchange.getRequestMethod(), exchange.getRequestURI().getPath()));
		byte[] bytes = OK_BODY.getBytes(StandardCharsets.UTF_8);
		exchange.getResponseHeaders().add("Content-Type", "application/json");
		exchange.sendResponseHeaders(200, bytes.length);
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

	@Test
	void presetsDefaultToEachServiceEndpointAndPostChatCompletions() {
		assertEquals(URI.create("https://api.openai.com/v1/chat/completions"),
			LlmProviders.openAi("k").endpoint());
		assertEquals(URI.create("https://openrouter.ai/api/v1/chat/completions"),
			LlmProviders.openRouter("k").endpoint());
		assertEquals(URI.create("https://opencode.ai/inference/openai/v1/chat/completions"),
			LlmProviders.openCode("k").endpoint());
	}

	@Test
	void openAiPresetSendsBearerAuthToOverriddenBaseUrl() {
		LlmProviders.openAi("key", baseUrl()).complete(request());

		assertEquals("Bearer key", lastHeaders.get("authorization"));
		assertEquals("POST", requests.get(0).method());
		assertEquals("/v1/chat/completions", requests.get(0).path());
	}

	@Test
	void openRouterPresetSendsAttributionHeadersWhenProvided() {
		LlmProviders.openRouter("key", baseUrl(), "https://paperwork.example", "Paperwork")
			.complete(request());

		assertEquals("Bearer key", lastHeaders.get("authorization"));
		assertEquals("https://paperwork.example", lastHeaders.get("http-referer"));
		assertEquals("Paperwork", lastHeaders.get("x-title"));
		assertEquals("/v1/chat/completions", requests.get(0).path());
	}

	@Test
	void openRouterPresetOmitsBlankAttributionHeaders() {
		LlmProviders.openRouter("key", baseUrl(), "  ", null).complete(request());

		assertEquals("Bearer key", lastHeaders.get("authorization"));
		assertFalse(lastHeaders.containsKey("http-referer"));
		assertFalse(lastHeaders.containsKey("x-title"));
	}

	@Test
	void openCodePresetSendsBearerAuthToOverriddenBaseUrl() {
		LlmProviders.openCode("key", baseUrl()).complete(request());

		assertEquals("Bearer key", lastHeaders.get("authorization"));
		assertEquals("/v1/chat/completions", requests.get(0).path());
	}

	@Test
	void presetsStillRejectBlankApiKey() {
		assertThrows(LlmException.class, () -> LlmProviders.openAi(" "));
		assertThrows(LlmException.class, () -> LlmProviders.openRouter(""));
		assertThrows(LlmException.class, () -> LlmProviders.openCode("  "));
	}

	private record Captured(String method, String path) {}

}
