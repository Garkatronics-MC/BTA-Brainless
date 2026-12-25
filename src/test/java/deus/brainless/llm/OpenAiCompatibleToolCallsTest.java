package deus.brainless.llm;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

class OpenAiCompatibleToolCallsTest {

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
		Map<String, Object> properties = new LinkedHashMap<>();
		properties.put("city", Map.of("type", "string"));
		Map<String, Object> parameters = new LinkedHashMap<>();
		parameters.put("type", "object");
		parameters.put("properties", properties);
		parameters.put("required", List.of("city"));
		return new LlmTool("get_weather", "Looks up the weather", parameters);
	}

	@Test
	void sendsToolDeclarationsAndEveryToolChoiceEncodingInOpenAiShape() throws Exception {
		LlmTool tool = weatherTool();
		Object[][] choices = {
			{LlmToolChoice.AUTO, "auto"},
			{LlmToolChoice.NONE, "none"},
			{LlmToolChoice.REQUIRED, "required"}
		};
		for (Object[] choice : choices) {
			LlmRequest request = new LlmRequest("test-model", List.of(LlmRequest.Message.user("hello")),
				List.of(tool), (LlmToolChoice) choice[0]);
			transport.reply(200, "{\"choices\":[{\"message\":{\"content\":\"ok\"}}]}");

			provider().complete(request);

			JsonNode json = MAPPER.readTree(transport.lastBody());
			JsonNode sentTool = json.path("tools").get(0);
			assertEquals("function", sentTool.path("type").asText());
			assertEquals("get_weather", sentTool.path("function").path("name").asText());
			assertEquals("Looks up the weather", sentTool.path("function").path("description").asText());
			assertEquals("object", sentTool.path("function").path("parameters").path("type").asText());
			assertEquals("string", sentTool.path("function").path("parameters").path("properties").path("city").path("type").asText());
			assertEquals(choice[1], json.path("tool_choice").asText());
		}

		LlmRequest named = new LlmRequest("test-model", List.of(LlmRequest.Message.user("hello")),
			List.of(tool), LlmToolChoice.named("get_weather"));
		transport.reply(200, "{\"choices\":[{\"message\":{\"content\":\"ok\"}}]}");
		provider().complete(named);

		JsonNode namedJson = MAPPER.readTree(transport.lastBody());
		assertEquals("function", namedJson.path("tool_choice").path("type").asText());
		assertEquals("get_weather", namedJson.path("tool_choice").path("function").path("name").asText());
	}

	@Test
	void requestWithoutToolsKeepsExactWireShape() throws Exception {
		transport.reply(200, "{\"choices\":[{\"message\":{\"content\":\"ok\"}}]}");

		provider().complete(new LlmRequest("test-model", List.of(LlmRequest.Message.user("hello"))));

		JsonNode json = MAPPER.readTree(transport.lastBody());
		assertFalse(json.has("tools"));
		assertFalse(json.has("tool_choice"));
		assertEquals("user", json.path("messages").get(0).path("role").asText());
		assertEquals("hello", json.path("messages").get(0).path("content").asText());
	}

	@Test
	void parsesToolCallsWithNullContentAndUsageInSyncAndAsyncPaths() throws Exception {
		String responseBody = """
			{
			  "model": "response-model",
			  "choices": [{
			    "message": {
			      "role": "assistant",
			      "content": null,
			      "tool_calls": [{
			        "id": "call_1",
			        "type": "function",
			        "function": {"name": "get_weather", "arguments": "{\\"city\\":\\"Rosario\\",\\"note\\":null}"}
			      }]
			    }
			  }],
			  "usage": {"prompt_tokens": 10, "completion_tokens": 4}
			}
			""";

		transport.reply(200, responseBody);
		LlmRequest request = new LlmRequest("test-model", List.of(LlmRequest.Message.user("weather?")),
			List.of(weatherTool()), LlmToolChoice.AUTO);
		LlmResponse sync = provider().complete(request);

		assertEquals("", sync.text());
		assertEquals(1, sync.toolCalls().size());
		LlmToolCall call = sync.toolCalls().get(0);
		assertEquals("call_1", call.id());
		assertEquals("get_weather", call.name());
		assertEquals("Rosario", call.arguments().get("city"));
		assertTrue(call.arguments().containsKey("note"));
		assertNull(call.arguments().get("note"));
		assertEquals(new LlmResponse.Usage(10, 4), sync.usage());

		transport.reply(200, responseBody);
		LlmResponse async = provider().completeAsync(request).get(5, TimeUnit.SECONDS);
		assertEquals(call, async.toolCalls().get(0));
	}

	@Test
	void sendsAssistantToolCallTurnAndToolResultOnFollowUp() throws Exception {
		LlmToolCall call = new LlmToolCall("call_1", "get_weather", Map.of("city", "Rosario"));
		List<LlmRequest.Message> messages = List.of(
			LlmRequest.Message.user("weather?"),
			LlmRequest.Message.assistantToolCalls(null, List.of(call)),
			LlmRequest.Message.tool("call_1", "{\"temp\":21}")
		);
		transport.reply(200, "{\"choices\":[{\"message\":{\"content\":\"21C\"}}]}");

		provider().complete(new LlmRequest("test-model", messages, List.of(weatherTool()), LlmToolChoice.AUTO));

		JsonNode sent = MAPPER.readTree(transport.lastBody());
		JsonNode assistant = sent.path("messages").get(1);
		assertEquals("assistant", assistant.path("role").asText());
		assertTrue(assistant.path("content").isNull());
		JsonNode callNode = assistant.path("tool_calls").get(0);
		assertEquals("call_1", callNode.path("id").asText());
		assertEquals("function", callNode.path("type").asText());
		assertEquals("get_weather", callNode.path("function").path("name").asText());
		assertTrue(callNode.path("function").path("arguments").isTextual());
		JsonNode args = MAPPER.readTree(callNode.path("function").path("arguments").asText());
		assertEquals("Rosario", args.path("city").asText());

		JsonNode toolResult = sent.path("messages").get(2);
		assertEquals("tool", toolResult.path("role").asText());
		assertEquals("call_1", toolResult.path("tool_call_id").asText());
		assertEquals("{\"temp\":21}", toolResult.path("content").asText());
	}

	@Test
	void preservesAssistantTextAlongsideToolCalls() throws Exception {
		transport.reply(200, """
			{"choices":[{"message":{"role":"assistant","content":"Checking","tool_calls":[
			  {"id":"a","type":"function","function":{"name":"get_weather","arguments":"{}"}}
			]}}]}
			""");

		LlmResponse response = provider().complete(
			new LlmRequest("test-model", List.of(LlmRequest.Message.user("hi")), List.of(weatherTool()), null));

		assertEquals("Checking", response.text());
		assertEquals("a", response.toolCalls().get(0).id());
	}

	@Test
	void rejectsMalformedResponseToolCallsNamingCallAndFinishReason() {
		LlmRequest request = new LlmRequest("test-model", List.of(LlmRequest.Message.user("hi")),
			List.of(weatherTool()), LlmToolChoice.AUTO);

		transport.reply(200, """
			{"choices":[{"finish_reason":"length","message":{"content":null,"tool_calls":[
			  {"id":"call_9","type":"function","function":{"name":"get_weather","arguments":"{\\"city\\":"}}
			]}}]}
			""");
		LlmException truncated = assertThrows(LlmException.class, () -> provider().complete(request));
		assertTrue(truncated.getMessage().contains("call_9"), truncated.getMessage());
		assertTrue(truncated.getMessage().contains("get_weather"), truncated.getMessage());
		assertTrue(truncated.getMessage().contains("finish_reason=length"), truncated.getMessage());

		String[] badArguments = {
			"{\"city\":\"x\"} trailing",
			"{\"city\":1}{\"city\":2}",
			"null",
			"[1,2]",
			"\"text\""
		};
		for (String bad : badArguments) {
			transport.reply(200, "{\"choices\":[{\"message\":{\"content\":null,\"tool_calls\":[{\"id\":\"c\",\"function\":{\"name\":\"f\",\"arguments\":\""
				+ bad.replace("\\", "\\\\").replace("\"", "\\\"") + "\"}}]}}]}");
			LlmException error = assertThrows(LlmException.class, () -> provider().complete(request));
			assertTrue(error.getMessage().contains("c"), error.getMessage());
			assertTrue(error.getMessage().contains("f"), error.getMessage());
		}

		transport.reply(200, "{\"choices\":[{\"finish_reason\":\"length\",\"message\":{\"content\":null,\"tool_calls\":[{\"id\":\"dup\",\"function\":{\"name\":\"f\",\"arguments\":\"{}\"}},{\"id\":\"dup\",\"function\":{\"name\":\"f\",\"arguments\":\"{}\"}}]}}]}");
		LlmException duplicate = assertThrows(LlmException.class, () -> provider().complete(request));
		assertTrue(duplicate.getMessage().contains("dup"), duplicate.getMessage());
		assertTrue(duplicate.getMessage().contains("finish_reason=length"), duplicate.getMessage());

		transport.reply(200, "{\"choices\":[{\"message\":{\"content\":null,\"tool_calls\":[{\"id\":\"x\",\"type\":\"custom\",\"function\":{\"name\":\"f\",\"arguments\":\"{}\"}}]}}]}");
		LlmException type = assertThrows(LlmException.class, () -> provider().complete(request));
		assertTrue(type.getMessage().contains("x"), type.getMessage());

		transport.reply(200, "{\"choices\":[{\"finish_reason\":\"length\",\"message\":{\"content\":null,\"tool_calls\":[{\"id\":\"no_name\"}]}}]}");
		LlmException missingName = assertThrows(LlmException.class, () -> provider().complete(request));
		assertTrue(missingName.getMessage().contains("no_name"), missingName.getMessage());
		assertTrue(missingName.getMessage().contains("finish_reason=length"), missingName.getMessage());

		transport.reply(200, "{\"choices\":[{\"finish_reason\":\"length\",\"message\":{\"content\":null,\"tool_calls\":[{\"function\":{\"name\":\"f\",\"arguments\":\"{}\"}}]}}]}");
		LlmException missingId = assertThrows(LlmException.class, () -> provider().complete(request));
		assertTrue(missingId.getMessage().contains("missing id"), missingId.getMessage());
		assertTrue(missingId.getMessage().contains("finish_reason=length"), missingId.getMessage());
	}

	@Test
	void rejectsNonTextualContentWhileStillRequiringContentWithoutToolCalls() {
		LlmRequest request = new LlmRequest("test-model", List.of(LlmRequest.Message.user("hi")));

		transport.reply(200, "{\"choices\":[{\"message\":{\"content\":[" + "\"x\"" + "]}}]}");
		LlmException array = assertThrows(LlmException.class, () -> provider().complete(request));
		assertTrue(array.getMessage().toLowerCase().contains("textual"), array.getMessage());

		transport.reply(200, "{\"choices\":[{\"message\":{\"content\":{\"a\":1}}}]}");
		LlmException object = assertThrows(LlmException.class, () -> provider().complete(request));
		assertTrue(object.getMessage().toLowerCase().contains("textual"), object.getMessage());

		transport.reply(200, "{\"choices\":[{\"message\":{\"content\":null}}]}");
		LlmException missing = assertThrows(LlmException.class, () -> provider().complete(request));
		assertTrue(missing.getMessage().contains("content"), missing.getMessage());
	}

	@Test
	void toolDefinitionsAndCallsValidateAndCopyJsonSafely() {
		assertThrows(LlmException.class, () -> new LlmTool("bad name", "desc", Map.of()));
		assertThrows(LlmException.class, () -> new LlmTool("ok", null, Map.of()));
		assertThrows(LlmException.class, () -> new LlmTool("ok", "desc", Map.of("n", Double.NaN)));
		assertThrows(LlmException.class, () -> new LlmTool("ok", "desc", Map.of("n", new Object())));
		LlmException badName = assertThrows(LlmException.class, () -> new LlmTool("  ", "desc", Map.of()));
		assertTrue(badName.getMessage().contains("<unnamed>"), badName.getMessage());

		Map<String, Object> cyclic = new LinkedHashMap<>();
		cyclic.put("self", cyclic);
		LlmException cycle = assertThrows(LlmException.class, () -> new LlmTool("cycle_tool", "desc", cyclic));
		assertTrue(cycle.getMessage().contains("cycle_tool"), cycle.getMessage());

		Map<String, Object> args = new LinkedHashMap<>();
		args.put("b", null);
		args.put("a", 1);
		LlmToolCall call = new LlmToolCall("id1", "tool1", args);
		args.put("a", 2);
		assertEquals(1, call.arguments().get("a"));
		assertEquals(List.of("b", "a"), List.copyOf(call.arguments().keySet()));
		assertThrows(UnsupportedOperationException.class, () -> call.arguments().put("c", 3));
		assertThrows(LlmException.class, () -> new LlmToolCall("id1", "tool1", cyclic));
		assertThrows(LlmException.class, () -> new LlmToolCall(" ", "tool1", Map.of()));
	}

	@Test
	void requestAndMessageValidationRejectsMisuse() {
		LlmTool tool = weatherTool();
		assertThrows(IllegalArgumentException.class, () -> new LlmRequest("m", List.of(LlmRequest.Message.user("hi")),
			List.of(tool, tool), null));
		assertThrows(IllegalArgumentException.class, () -> new LlmRequest("m", List.of(LlmRequest.Message.user("hi")),
			List.of(), LlmToolChoice.AUTO));
		assertThrows(IllegalArgumentException.class, () -> new LlmRequest("m", List.of(LlmRequest.Message.user("hi")),
			List.of(tool), LlmToolChoice.named("missing")));
		assertThrows(IllegalArgumentException.class, () -> LlmToolChoice.named(" "));
		assertThrows(IllegalArgumentException.class, () -> new LlmToolChoice(LlmToolChoice.Mode.AUTO, "x"));

		LlmToolCall call = new LlmToolCall("c1", "get_weather", Map.of());
		assertThrows(IllegalArgumentException.class,
			() -> LlmRequest.Message.assistantToolCalls(List.of(call, call)));
		assertThrows(IllegalArgumentException.class,
			() -> new LlmRequest.Message("tool", "result", List.of(), null));
		assertThrows(IllegalArgumentException.class,
			() -> new LlmRequest.Message("assistant", "hi", null, null));
		assertThrows(IllegalArgumentException.class,
			() -> LlmRequest.Message.tool("c1", null));
	}
}
