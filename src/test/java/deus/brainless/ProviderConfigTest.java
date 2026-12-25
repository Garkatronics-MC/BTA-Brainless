package deus.brainless;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import deus.brainless.llm.LlmException;
import deus.brainless.llm.LlmProviders;
import deus.brainless.llm.LlmRequest;
import deus.brainless.llm.OpenAiCompatibleProvider;
import deus.brainless.systemOne.SystemOne;
import deus.brainless.systemOne.SystemOneException;
import deus.brainless.systemOne.SystemOneProvider;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class ProviderConfigTest {

	private static Map<String, String> values(String... pairs) {
		Map<String, String> map = new HashMap<>();
		for (int i = 0; i < pairs.length; i += 2) map.put(pairs[i], pairs[i + 1]);
		return map;
	}

	@Test
	void defaultsCoverEverySetting() {
		ProviderConfig config = ProviderConfig.defaults();

		assertEquals("openai", config.llmProvider());
		assertEquals("", config.llmBaseUrl());
		assertEquals("", config.llmApiKey());
		assertEquals(ProviderConfig.DEFAULT_LLM_MODEL, config.llmModel());
		assertFalse(config.llmModel().isBlank());
		assertEquals("", config.llmReferer());
		assertEquals("", config.llmTitle());
		assertEquals(ProviderConfig.DEFAULT_SYSTEM_ONE_URL, config.systemOneUrl());
		assertEquals("", config.systemOneApiKey());
	}

	@Test
	void fromOverridesEverySettingAndNormalizesProviderName() {
		ProviderConfig config = ProviderConfig.from(values(
			ProviderConfig.KEY_LLM_PROVIDER, "  OpenRouter ",
			ProviderConfig.KEY_LLM_URL, "https://llm.example/v1",
			ProviderConfig.KEY_LLM_API_KEY, "llm-secret",
			ProviderConfig.KEY_LLM_MODEL, "vendor/model",
			ProviderConfig.KEY_LLM_REFERER, "https://app.example",
			ProviderConfig.KEY_LLM_TITLE, "Paperwork",
			ProviderConfig.KEY_SYSTEM_ONE_URL, "https://one.example/v1/systemone",
			ProviderConfig.KEY_SYSTEM_ONE_API_KEY, "one-secret"
		));

		assertEquals("openrouter", config.llmProvider());
		assertEquals("https://llm.example/v1", config.llmBaseUrl());
		assertEquals("llm-secret", config.llmApiKey());
		assertEquals("vendor/model", config.llmModel());
		assertEquals("https://app.example", config.llmReferer());
		assertEquals("Paperwork", config.llmTitle());
		assertEquals("https://one.example/v1/systemone", config.systemOneUrl());
		assertEquals("one-secret", config.systemOneApiKey());
	}

	@Test
	void fromRejectsUnknownProviderSelectionVisibly() {
		IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
			() -> ProviderConfig.from(values(ProviderConfig.KEY_LLM_PROVIDER, "mystery")));

		assertTrue(error.getMessage().contains("mystery"), error.getMessage());
	}

	@Test
	void fromRejectsBlankModelAndSystemOneUrl() {
		assertThrows(IllegalArgumentException.class,
			() -> ProviderConfig.from(values(ProviderConfig.KEY_LLM_MODEL, "  ")));
		assertThrows(IllegalArgumentException.class,
			() -> ProviderConfig.from(values(ProviderConfig.KEY_SYSTEM_ONE_URL, " ")));
	}

	@Test
	void blankLlmApiKeyFailsVisiblyWhenBuildingTheProvider() {
		LlmException error = assertThrows(LlmException.class,
			() -> ProviderConfig.defaults().buildLlmProvider());

		assertTrue(error.getMessage().toLowerCase().contains("api key"), error.getMessage());
	}

	@Test
	void buildsEachLlmPresetWithDefaultEndpointAndUrlOverride() {
		OpenAiCompatibleProvider openAi = ProviderConfig.from(values(
			ProviderConfig.KEY_LLM_API_KEY, "k")).buildLlmProvider();
		assertEquals(URI.create("https://api.openai.com/v1/chat/completions"), openAi.endpoint());

		OpenAiCompatibleProvider openRouter = ProviderConfig.from(values(
			ProviderConfig.KEY_LLM_PROVIDER, "openrouter",
			ProviderConfig.KEY_LLM_API_KEY, "k")).buildLlmProvider();
		assertEquals(URI.create("https://openrouter.ai/api/v1/chat/completions"), openRouter.endpoint());

		OpenAiCompatibleProvider openCode = ProviderConfig.from(values(
			ProviderConfig.KEY_LLM_PROVIDER, "opencode",
			ProviderConfig.KEY_LLM_API_KEY, "k")).buildLlmProvider();
		assertEquals(URI.create("https://opencode.ai/inference/openai/v1/chat/completions"), openCode.endpoint());

		OpenAiCompatibleProvider overridden = ProviderConfig.from(values(
			ProviderConfig.KEY_LLM_PROVIDER, "openrouter",
			ProviderConfig.KEY_LLM_URL, "http://localhost:9999/v1",
			ProviderConfig.KEY_LLM_API_KEY, "k")).buildLlmProvider();
		assertEquals(URI.create("http://localhost:9999/v1/chat/completions"), overridden.endpoint());
	}

	@Test
	void requestUsesTheConfiguredDefaultModel() {
		ProviderConfig defaults = ProviderConfig.defaults();
		assertEquals(ProviderConfig.DEFAULT_LLM_MODEL, defaults.request(LlmRequest.Message.user("hi")).model());

		ProviderConfig custom = ProviderConfig.from(values(ProviderConfig.KEY_LLM_MODEL, "vendor/custom-model"));
		LlmRequest request = custom.request(LlmRequest.Message.system("sys"), LlmRequest.Message.user("hi"));

		assertEquals("vendor/custom-model", request.model());
		assertEquals(2, request.messages().size());
	}

	@Test
	void systemOneProviderUsesConfiguredUrlAndKeyFromTheSameSchema() throws IOException {
		AtomicReference<String> path = new AtomicReference<>();
		AtomicReference<String> auth = new AtomicReference<>();
		HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		server.createContext("/", exchange -> {
			path.set(exchange.getRequestURI().getPath());
			auth.set(exchange.getRequestHeaders().getFirst("Authorization"));
			exchange.getRequestBody().readAllBytes();
			byte[] body = "{\"model\":\"m\",\"answers\":{},\"usage\":{\"input_tokens\":1,\"output_tokens\":2}}"
				.getBytes(StandardCharsets.UTF_8);
			exchange.getResponseHeaders().add("Content-Type", "application/json");
			exchange.sendResponseHeaders(200, body.length);
			try (var out = exchange.getResponseBody()) {
				out.write(body);
			}
		});
		server.start();
		try {
			String url = "http://127.0.0.1:" + server.getAddress().getPort() + "/v1/systemone";
			ProviderConfig config = ProviderConfig.from(values(
				ProviderConfig.KEY_SYSTEM_ONE_URL, url,
				ProviderConfig.KEY_SYSTEM_ONE_API_KEY, "sys-key"));
			SystemOneProvider provider = config.buildSystemOneProvider();

			SystemOne.Response response = provider.send(SystemOne.request("state", "m"));

			assertEquals("m", response.model());
			assertEquals("/v1/systemone", path.get());
			assertEquals("Bearer sys-key", auth.get());
		} finally {
			server.stop(0);
		}
	}

	@Test
	void blankSystemOneKeyFailsVisiblyWhenUsed() {
		SystemOneProvider provider = ProviderConfig.defaults().buildSystemOneProvider();

		assertThrows(SystemOneException.class,
			() -> provider.send(SystemOne.request("state", "m")));
	}

	@Test
	void toStringMasksApiKeys() {
		ProviderConfig config = ProviderConfig.from(values(
			ProviderConfig.KEY_LLM_API_KEY, "llm-secret-value",
			ProviderConfig.KEY_SYSTEM_ONE_API_KEY, "system-one-secret-value"));

		String text = config.toString();

		assertFalse(text.contains("llm-secret-value"), text);
		assertFalse(text.contains("system-one-secret-value"), text);
		assertTrue(text.contains("***"), text);
	}

	@Test
	void presetsUseTheSameDefaultUrlsAsProviderConfig() {
		assertEquals(LlmProviders.OPENAI_BASE_URL + "/chat/completions",
			ProviderConfig.from(values(ProviderConfig.KEY_LLM_API_KEY, "k")).buildLlmProvider().endpoint().toString());
	}
}
