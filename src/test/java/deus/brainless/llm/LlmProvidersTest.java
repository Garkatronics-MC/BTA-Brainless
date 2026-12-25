package deus.brainless.llm;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;

class LlmProvidersTest {

	private static final String OK_BODY = """
		{"model":"m","choices":[{"message":{"role":"assistant","content":"ok"}}],"usage":{"prompt_tokens":1,"completion_tokens":2}}
		""";
	private static final String LOCAL_BASE = "https://llm.example/v1";

	private FakeHttpTransport transport;

	@BeforeEach
	void setUp() {
		transport = new FakeHttpTransport();
	}

	private static LlmRequest request() {
		return LlmRequest.of("test-model", LlmRequest.Message.user("hi"));
	}

	@Test
	void presetsDefaultToEachServiceEndpoint() {
		assertEquals(URI.create("https://api.openai.com/v1/chat/completions"),
			LlmProviders.openAi("k").endpoint());
		assertEquals(URI.create("https://openrouter.ai/api/v1/chat/completions"),
			LlmProviders.openRouter("k").endpoint());
		assertEquals(URI.create("https://opencode.ai/inference/openai/v1/chat/completions"),
			LlmProviders.openCode("k").endpoint());
	}

	@Test
	void presetsAllowOverridingTheBaseUrl() {
		assertEquals(URI.create("https://llm.example/v1/chat/completions"),
			LlmProviders.openAi("k", "https://llm.example/v1").endpoint());
		assertEquals(URI.create("https://llm.example/v1/chat/completions"),
			LlmProviders.openCode("k", "https://llm.example/v1").endpoint());
		assertEquals(URI.create("https://llm.example/v1/chat/completions"),
			LlmProviders.openRouter("k", "https://llm.example/v1", null, null).endpoint());
	}

	@Test
	void openAiPresetSendsBearerAuthAndRequest() {
		transport.reply(200, OK_BODY);

		LlmProviders.openAi("key", LOCAL_BASE, transport).complete(request());

		assertEquals("POST", transport.lastRequest().method());
		assertEquals("/v1/chat/completions", transport.lastRequest().uri().getPath());
		assertEquals("Bearer key", transport.header(transport.lastRequest(), "Authorization"));
		assertEquals("application/json", transport.header(transport.lastRequest(), "Content-Type"));
		assertTrue(transport.lastBody().contains("\"model\":\"test-model\""));
	}

	@Test
	void openRouterPresetSendsAttributionHeadersWhenProvided() {
		transport.reply(200, OK_BODY);

		LlmProviders.openRouter("key", LOCAL_BASE, "https://paperwork.example", "Paperwork", transport)
			.complete(request());

		assertEquals("Bearer key", transport.header(transport.lastRequest(), "Authorization"));
		assertEquals("https://paperwork.example", transport.header(transport.lastRequest(), "HTTP-Referer"));
		assertEquals("Paperwork", transport.header(transport.lastRequest(), "X-Title"));
		assertEquals("/v1/chat/completions", transport.lastRequest().uri().getPath());
	}

	@Test
	void openRouterPresetOmitsBlankAttributionHeaders() {
		transport.reply(200, OK_BODY);

		LlmProviders.openRouter("key", LOCAL_BASE, "  ", null, transport).complete(request());

		assertEquals("Bearer key", transport.header(transport.lastRequest(), "Authorization"));
		assertNull(transport.header(transport.lastRequest(), "HTTP-Referer"));
		assertNull(transport.header(transport.lastRequest(), "X-Title"));
	}

	@Test
	void openRouterOverloadWithAttributionKeepsDefaultEndpoint() {
		assertEquals(URI.create("https://openrouter.ai/api/v1/chat/completions"),
			LlmProviders.openRouter("key", "https://ref.example", "Title").endpoint());
	}

	@Test
	void openCodePresetSendsBearerAuthToOverriddenBaseUrl() {
		transport.reply(200, OK_BODY);

		LlmProviders.openCode("key", LOCAL_BASE, transport).complete(request());

		assertEquals("Bearer key", transport.header(transport.lastRequest(), "Authorization"));
		assertEquals("/v1/chat/completions", transport.lastRequest().uri().getPath());
	}

	@Test
	void presetsStillRejectBlankApiKey() {
		assertThrows(LlmException.class, () -> LlmProviders.openAi(" "));
		assertThrows(LlmException.class, () -> LlmProviders.openRouter(""));
		assertThrows(LlmException.class, () -> LlmProviders.openCode("  "));
	}
}
