package deus.brainless.llm;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class OpenAiCompatibleMetadataTest {

	private static final ObjectMapper MAPPER = new ObjectMapper();
	private static final String BASE_URL = "https://llm.example/v1";

	private FakeHttpTransport transport;

	@BeforeEach
	void setUp() {
		transport = new FakeHttpTransport();
	}

	private OpenAiCompatibleProvider provider() {
		return new OpenAiCompatibleProvider(
			BASE_URL, "secret-key", Map.of(), RetryPolicy.none(), transport, Delay.SYSTEM);
	}

	private static LlmTool weatherTool() {
		return new LlmTool("get_weather", "Looks up the weather", Map.of("type", "object"));
	}

	@Test
	void roundTripsDeepSeekReasoningContentIntoFollowUpAssistantTurn() throws Exception {
		transport.reply(200, """
			{"model":"deepseek-v4.1-flash","choices":[{"message":{
			  "role":"assistant",
			  "content":null,
			  "reasoning_content":"I should check the weather first.",
			  "tool_calls":[{"id":"call_1","type":"function","function":{"name":"get_weather","arguments":"{\\"city\\":\\"Rosario\\"}"}}]
			}}],"usage":{"prompt_tokens":5,"completion_tokens":2}}
			""");

		LlmRequest first = new LlmRequest("deepseek-v4.1-flash", List.of(LlmRequest.Message.user("weather?")),
			List.of(weatherTool()), LlmToolChoice.AUTO);
		LlmResponse response = provider().complete(first);

		assertEquals("I should check the weather first.", response.metadata().get("reasoning_content"));
		assertEquals(List.of("reasoning_content"), List.copyOf(response.metadata().keySet()));
		LlmToolCall call = response.toolCalls().get(0);
		assertEquals(Map.of(), call.metadata());

		LlmRequest followUp = new LlmRequest("deepseek-v4.1-flash", List.of(
			LlmRequest.Message.user("weather?"),
			LlmRequest.Message.assistantToolCalls(null, response.toolCalls(), response.metadata()),
			LlmRequest.Message.tool("call_1", "{\"temp\":21}")
		), List.of(weatherTool()), LlmToolChoice.AUTO);
		transport.reply(200, "{\"choices\":[{\"message\":{\"content\":\"21C\"}}]}");
		provider().complete(followUp);

		JsonNode sent = MAPPER.readTree(transport.lastBody());
		JsonNode assistant = sent.path("messages").get(1);
		assertEquals("assistant", assistant.path("role").asText());
		assertTrue(assistant.path("content").isNull());
		assertEquals("I should check the weather first.", assistant.path("reasoning_content").asText());
		assertEquals("call_1", assistant.path("tool_calls").get(0).path("id").asText());
	}

	@Test
	void preservesOpenRouterReasoningAndReasoningDetailsInOrder() throws Exception {
		transport.reply(200, """
			{"choices":[{"message":{
			  "role":"assistant",
			  "content":"",
			  "reasoning":"plan",
			  "reasoning_details":[{"type":"reasoning.text","text":"plan"},null],
			  "tool_calls":[{"id":"call_1","type":"function","function":{"name":"get_weather","arguments":"{}"}}]
			}}]}
			""");

		LlmResponse response = provider().complete(new LlmRequest("openrouter/model",
			List.of(LlmRequest.Message.user("hi")), List.of(weatherTool()), null));

		assertEquals(List.of("reasoning", "reasoning_details"), List.copyOf(response.metadata().keySet()));
		assertEquals("plan", response.metadata().get("reasoning"));
		assertEquals(2, ((List<?>) response.metadata().get("reasoning_details")).size());
		assertNull(((List<?>) response.metadata().get("reasoning_details")).get(1));

		Map<String, Object> metadata = new LinkedHashMap<>();
		metadata.put("reasoning", "plan");
		metadata.put("reasoning_details", List.of(Map.of("type", "reasoning.text")));
		metadata.put("unknown_flag", null);
		LlmRequest followUp = new LlmRequest("openrouter/model", List.of(
			LlmRequest.Message.user("hi"),
			LlmRequest.Message.assistantToolCalls("", response.toolCalls(), metadata),
			LlmRequest.Message.tool("call_1", "done")
		), List.of(weatherTool()), LlmToolChoice.AUTO);
		transport.reply(200, "{\"choices\":[{\"message\":{\"content\":\"ok\"}}]}");
		provider().complete(followUp);

		JsonNode assistant = MAPPER.readTree(transport.lastBody()).path("messages").get(1);
		java.util.List<String> metadataFields = new java.util.ArrayList<>();
		assistant.fieldNames().forEachRemaining(name -> {
			if (!java.util.Set.of("role", "content", "tool_calls").contains(name)) metadataFields.add(name);
		});
		assertEquals(List.of("reasoning", "reasoning_details", "unknown_flag"), metadataFields);
		assertTrue(assistant.has("unknown_flag"));
		assertTrue(assistant.path("unknown_flag").isNull());
		assertEquals("plan", assistant.path("reasoning").asText());
	}

	@Test
	void roundTripsGeminiThoughtSignatureOnToolCalls() throws Exception {
		transport.reply(200, """
			{"choices":[{"message":{
			  "role":"assistant",
			  "content":null,
			  "tool_calls":[{
			    "id":"call_g",
			    "type":"function",
			    "extra_content":{"google":{"thought_signature":"sig-123"}},
			    "function":{"name":"get_weather","arguments":"{}"}
			  }]
			}}]}
			""");

		LlmResponse response = provider().complete(new LlmRequest("gemini-3-pro",
			List.of(LlmRequest.Message.user("weather?")), List.of(weatherTool()), LlmToolChoice.AUTO));

		LlmToolCall call = response.toolCalls().get(0);
		assertEquals(List.of("extra_content"), List.copyOf(call.metadata().keySet()));
		Map<?, ?> extra = (Map<?, ?>) call.metadata().get("extra_content");
		Map<?, ?> google = (Map<?, ?>) extra.get("google");
		assertEquals("sig-123", google.get("thought_signature"));

		LlmRequest followUp = new LlmRequest("gemini-3-pro", List.of(
			LlmRequest.Message.user("weather?"),
			LlmRequest.Message.assistantToolCalls(null, response.toolCalls()),
			LlmRequest.Message.tool("call_g", "{}")
		), List.of(weatherTool()), null);
		transport.reply(200, "{\"choices\":[{\"message\":{\"content\":\"ok\"}}]}");
		provider().complete(followUp);

		JsonNode sentCall = MAPPER.readTree(transport.lastBody())
			.path("messages").get(1).path("tool_calls").get(0);
		assertEquals("sig-123",
			sentCall.path("extra_content").path("google").path("thought_signature").asText());
		assertEquals("get_weather", sentCall.path("function").path("name").asText());
		assertEquals("call_g", sentCall.path("id").asText());
	}

	@Test
	void metadataValidatesJsonCompatibilityCyclesAndReservedKeys() {
		Map<String, Object> cyclic = new LinkedHashMap<>();
		cyclic.put("self", cyclic);

		assertThrows(IllegalArgumentException.class,
			() -> LlmRequest.Message.user("hi").withMetadata(Map.of("role", "system")));
		assertThrows(IllegalArgumentException.class,
			() -> LlmRequest.Message.user("hi").withMetadata(Map.of("content", "x")));
		assertThrows(IllegalArgumentException.class,
			() -> LlmRequest.Message.user("hi").withMetadata(Map.of("tool_calls", List.of())));
		assertThrows(IllegalArgumentException.class,
			() -> LlmRequest.Message.user("hi").withMetadata(Map.of("tool_call_id", "x")));
		assertThrows(IllegalArgumentException.class,
			() -> LlmRequest.Message.user("hi").withMetadata(cyclic));
		assertThrows(IllegalArgumentException.class,
			() -> LlmRequest.Message.user("hi").withMetadata(Map.of("bad", new Object())));

		LlmException callReserved = assertThrows(LlmException.class,
			() -> new LlmToolCall("c1", "t", Map.of(), Map.of("function", Map.of())));
		assertTrue(callReserved.getMessage().contains("c1"), callReserved.getMessage());
		assertThrows(LlmException.class,
			() -> new LlmToolCall("c1", "t", Map.of(), cyclic));
		assertThrows(LlmException.class,
			() -> new LlmResponse("ok", "m", LlmResponse.Usage.ZERO, List.of(), Map.of("content", "x")));
		assertThrows(LlmException.class,
			() -> new LlmResponse("ok", "m", LlmResponse.Usage.ZERO, List.of(), cyclic));

		LlmToolCall call = new LlmToolCall("c1", "t", Map.of());
		assertTrue(call.metadata().isEmpty());
		LlmRequest.Message withMetadata = LlmRequest.Message.user("hi").withMetadata(Map.of("tag", "v"));
		assertEquals(Map.of("tag", "v"), withMetadata.metadata());
		assertThrows(UnsupportedOperationException.class, () -> withMetadata.metadata().put("x", "y"));
	}
}
