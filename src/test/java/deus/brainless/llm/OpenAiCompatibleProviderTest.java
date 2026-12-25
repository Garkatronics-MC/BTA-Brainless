package deus.brainless.llm;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.net.http.HttpRequest;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

class OpenAiCompatibleProviderTest {

	private static final ObjectMapper MAPPER = new ObjectMapper();
	private static final String BASE_URL = "https://llm.example/v1";
	private static final String OK_BODY = """
		{
		  "model": "response-model",
		  "choices": [{"index": 0, "message": {"role": "assistant", "content": "Hi there"}}],
		  "usage": {"prompt_tokens": 12, "completion_tokens": 3}
		}
		""";

	private FakeHttpTransport transport;

	@BeforeEach
	void setUp() {
		transport = new FakeHttpTransport();
	}

	private OpenAiCompatibleProvider provider(String apiKey) {
		return new OpenAiCompatibleProvider(
			BASE_URL, apiKey, Map.of(), RetryPolicy.none(), transport, Delay.SYSTEM);
	}

	private static LlmRequest request() {
		return new LlmRequest("test-model", List.of(
			LlmRequest.Message.system("be brief"),
			LlmRequest.Message.user("hello")
		));
	}

	@Test
	void completesSynchronouslySendingOpenAiShapeAndParsingUsage() throws Exception {
		transport.reply(200, OK_BODY);

		LlmResponse response = provider("secret-key").complete(request());

		assertEquals("Hi there", response.text());
		assertEquals("response-model", response.model());
		assertEquals(new LlmResponse.Usage(12, 3), response.usage());

		HttpRequest sent = transport.lastRequest();
		assertEquals("POST", sent.method());
		assertEquals("/v1/chat/completions", sent.uri().getPath());
		assertEquals("Bearer secret-key", transport.header(sent, "Authorization"));
		assertTrue(transport.header(sent, "Content-Type").startsWith("application/json"));

		JsonNode json = MAPPER.readTree(transport.lastBody());
		assertEquals("test-model", json.get("model").asText());
		assertEquals(2, json.get("messages").size());
		assertEquals("system", json.get("messages").get(0).get("role").asText());
		assertEquals("be brief", json.get("messages").get(0).get("content").asText());
		assertEquals("user", json.get("messages").get(1).get("role").asText());
		assertEquals("hello", json.get("messages").get(1).get("content").asText());
	}

	@Test
	void completesAsynchronously() throws Exception {
		transport.reply(200, OK_BODY);

		LlmResponse response = provider("secret-key").completeAsync(request()).get(5, TimeUnit.SECONDS);

		assertEquals("Hi there", response.text());
		assertEquals(1, transport.hits());
	}

	@Test
	void asyncRejectsNullRequestAsFailedFuture() {
		CompletableFuture<LlmResponse> future = provider("secret-key").completeAsync(null);

		assertTrue(future.isCompletedExceptionally());
		assertThrows(ExecutionException.class, () -> future.get(1, TimeUnit.SECONDS));
		assertEquals(0, transport.hits());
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
		LlmException error = assertThrows(LlmException.class, () -> provider("   "));

		assertTrue(error.getMessage().toLowerCase().contains("api key"), error.getMessage());
		assertEquals(0, transport.hits());
	}

	@Test
	void nonSuccessResponseBecomesProviderErrorWithoutLeakingKey() {
		transport.reply(401, "{\"error\":\"invalid key\"}");
		OpenAiCompatibleProvider provider = provider("top-secret-key");

		LlmException error = assertThrows(LlmException.class, () -> provider.complete(request()));

		assertTrue(error.getMessage().contains("401"), error.getMessage());
		assertTrue(error.getMessage().contains("invalid key"), error.getMessage());
		assertFalse(error.getMessage().contains("top-secret-key"), error.getMessage());
		assertFalse(error.getMessage().contains("Bearer"), error.getMessage());
	}

	@Test
	void unparseableOrEmptyResponseBecomesProviderError() {
		transport.reply(200, "not json");
		LlmException badJson = assertThrows(LlmException.class, () -> provider("secret-key").complete(request()));
		assertTrue(badJson.getMessage().toLowerCase().contains("response"), badJson.getMessage());

		transport.reply(200, "{\"choices\":[]}");
		LlmException noChoices = assertThrows(LlmException.class, () -> provider("secret-key").complete(request()));
		assertTrue(noChoices.getMessage().toLowerCase().contains("response"), noChoices.getMessage());
	}

	@Test
	void transportFailureBecomesProviderErrorWithoutLeakingKey() {
		transport.fail(new java.io.IOException("connection reset"));

		LlmException error = assertThrows(LlmException.class, () -> provider("secret-key").complete(request()));

		assertTrue(error.getMessage().contains("connection reset"), error.getMessage());
		assertFalse(error.getMessage().contains("secret-key"), error.getMessage());
	}

	@Test
	void missingBaseUrlFailsVisibly() {
		assertThrows(LlmException.class, () -> new OpenAiCompatibleProvider("  ", "key"));
	}

	@Test
	void responseWithoutUsageDefaultsTokensToZero() {
		transport.reply(200, "{\"choices\":[{\"message\":{\"content\":\"plain\"}}]}");

		LlmResponse response = provider("secret-key").complete(request());

		assertEquals("plain", response.text());
		assertEquals("test-model", response.model());
		assertEquals(new LlmResponse.Usage(0, 0), response.usage());
	}
}
