package deus.brainless.llm;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class LlmToolLoopTest {

	private static final ObjectMapper MAPPER = new ObjectMapper();
	private static final String BASE_URL = "https://llm.example/v1";

	private FakeHttpTransport transport;

	@BeforeEach
	void setUp() {
		transport = new FakeHttpTransport();
	}

	private static ImmediateDelay delay() {
		return new ImmediateDelay();
	}

	private OpenAiCompatibleProvider provider() {
		return provider(RetryPolicy.none(), delay());
	}

	private OpenAiCompatibleProvider provider(RetryPolicy policy, Delay delay) {
		return new OpenAiCompatibleProvider(BASE_URL, "secret-key", Map.of(), policy, transport, delay);
	}

	private static LlmTool weatherTool() {
		Map<String, Object> parameters = new LinkedHashMap<>();
		parameters.put("type", "object");
		parameters.put("properties", Map.of("city", Map.of("type", "string")));
		return new LlmTool("get_weather", "Looks up the weather", parameters);
	}

	private static LlmTool tool(String name) {
		return new LlmTool(name, "Tool " + name, Map.of("type", "object"));
	}

	private static String json(Object value) {
		try {
			return MAPPER.writeValueAsString(value);
		} catch (Exception e) {
			throw new AssertionError(e);
		}
	}

	private static Map<String, Object> toolCallNode(String id, String name, String argumentsJson) {
		Map<String, Object> call = new LinkedHashMap<>();
		call.put("id", id);
		call.put("type", "function");
		Map<String, Object> function = new LinkedHashMap<>();
		function.put("name", name);
		function.put("arguments", argumentsJson);
		call.put("function", function);
		return call;
	}

	@SafeVarargs
	private static String toolCallResponse(int promptTokens, int completionTokens, Map<String, Object> metadata,
	                                       Map<String, Object>... calls) {
		Map<String, Object> message = new LinkedHashMap<>();
		message.put("role", "assistant");
		message.put("content", null);
		if (metadata != null) message.putAll(metadata);
		message.put("tool_calls", List.of(calls));
		Map<String, Object> choice = new LinkedHashMap<>();
		choice.put("message", message);
		choice.put("finish_reason", "tool_calls");
		Map<String, Object> usage = new LinkedHashMap<>();
		usage.put("prompt_tokens", promptTokens);
		usage.put("completion_tokens", completionTokens);
		Map<String, Object> root = new LinkedHashMap<>();
		root.put("model", "response-model");
		root.put("choices", List.of(choice));
		root.put("usage", usage);
		return json(root);
	}

	private static String finalResponse(String text, int promptTokens, int completionTokens) {
		Map<String, Object> message = new LinkedHashMap<>();
		message.put("role", "assistant");
		message.put("content", text);
		Map<String, Object> choice = new LinkedHashMap<>();
		choice.put("message", message);
		Map<String, Object> usage = new LinkedHashMap<>();
		usage.put("prompt_tokens", promptTokens);
		usage.put("completion_tokens", completionTokens);
		Map<String, Object> root = new LinkedHashMap<>();
		root.put("model", "response-model");
		root.put("choices", List.of(choice));
		root.put("usage", usage);
		return json(root);
	}

	private static LlmRequest requestWith(LlmTool tool, LlmToolChoice choice, LlmRequest.Message... messages) {
		return new LlmRequest("test-model", List.of(messages), List.of(tool), choice);
	}

	@Test
	void runsOneToolRoundAndReturnsTraceableResult() throws Exception {
		transport.reply(200, toolCallResponse(10, 4, null,
			toolCallNode("call_1", "get_weather", "{\"city\":\"Rosario\"}")));
		transport.reply(200, finalResponse("It is 21C", 20, 3));
		List<Map<String, Object>> received = new ArrayList<>();
		LlmToolRegistry registry = LlmToolRegistry.builder()
			.register(weatherTool(), arguments -> {
				received.add(arguments);
				return Map.of("temp", 21);
			})
			.build();
		LlmRequest request = requestWith(weatherTool(), LlmToolChoice.AUTO, LlmRequest.Message.user("Weather?"));

		LlmToolResult result = new LlmToolLoop(provider(), registry).run(request);

		assertEquals("It is 21C", result.response().text());
		assertEquals(new LlmResponse.Usage(30, 7), result.usage());
		assertEquals(1, result.executions().size());
		LlmToolResult.ToolExecution execution = result.executions().get(0);
		assertEquals(1, execution.step());
		assertEquals("call_1", execution.call().id());
		assertEquals("get_weather", execution.call().name());
		assertFalse(execution.error());
		assertEquals("{\"temp\":21}", execution.result());
		assertEquals(1, received.size());
		assertEquals("Rosario", received.get(0).get("city"));
		assertThrows(UnsupportedOperationException.class, () -> received.get(0).put("city", "elsewhere"));

		assertEquals(4, result.messages().size());
		assertEquals("Weather?", result.messages().get(0).content());
		LlmRequest.Message assistant = result.messages().get(1);
		assertEquals("assistant", assistant.role());
		assertNull(assistant.content());
		assertEquals(1, assistant.toolCalls().size());
		LlmRequest.Message toolMessage = result.messages().get(2);
		assertEquals("tool", toolMessage.role());
		assertEquals("call_1", toolMessage.toolCallId());
		assertEquals("{\"temp\":21}", toolMessage.content());
		LlmRequest.Message finalAssistant = result.messages().get(3);
		assertEquals("assistant", finalAssistant.role());
		assertEquals("It is 21C", finalAssistant.content());

		JsonNode firstSent = MAPPER.readTree(transport.bodies.get(0));
		assertEquals("auto", firstSent.path("tool_choice").asText());
		JsonNode secondSent = MAPPER.readTree(transport.bodies.get(1));
		assertEquals("auto", secondSent.path("tool_choice").asText());
		JsonNode sentAssistant = secondSent.path("messages").get(1);
		assertEquals("assistant", sentAssistant.path("role").asText());
		assertTrue(sentAssistant.path("content").isNull());
		JsonNode sentCall = sentAssistant.path("tool_calls").get(0);
		assertEquals("call_1", sentCall.path("id").asText());
		assertEquals("get_weather", sentCall.path("function").path("name").asText());
		JsonNode sentArgs = MAPPER.readTree(sentCall.path("function").path("arguments").asText());
		assertEquals("Rosario", sentArgs.path("city").asText());
		JsonNode sentToolResult = secondSent.path("messages").get(2);
		assertEquals("tool", sentToolResult.path("role").asText());
		assertEquals("call_1", sentToolResult.path("tool_call_id").asText());
		assertEquals("{\"temp\":21}", sentToolResult.path("content").asText());
	}

	@Test
	void executesMultipleToolCallsSequentiallyInOrder() throws Exception {
		transport.reply(200, toolCallResponse(5, 2, null,
			toolCallNode("c1", "alpha", "{\"n\":1}"),
			toolCallNode("c2", "beta", "{\"n\":2}")));
		transport.reply(200, finalResponse("done", 6, 1));
		List<String> order = new ArrayList<>();
		LlmToolRegistry registry = LlmToolRegistry.builder()
			.register(tool("alpha"), args -> {
				order.add("alpha:" + args.get("n"));
				return "A";
			})
			.register(tool("beta"), args -> {
				order.add("beta:" + args.get("n"));
				return Map.of("b", 2);
			})
			.build();
		LlmRequest request = new LlmRequest("test-model", List.of(LlmRequest.Message.user("go")),
			List.of(tool("alpha"), tool("beta")), LlmToolChoice.REQUIRED);

		LlmToolResult result = new LlmToolLoop(provider(), registry).run(request);

		assertEquals(List.of("alpha:1", "beta:2"), order);
		assertEquals(2, result.executions().size());
		assertEquals("A", result.executions().get(0).result());
		assertEquals("{\"b\":2}", result.executions().get(1).result());
		assertEquals("tool", result.messages().get(2).role());
		assertEquals("c1", result.messages().get(2).toolCallId());
		assertEquals("tool", result.messages().get(3).role());
		assertEquals("c2", result.messages().get(3).toolCallId());
		assertEquals(5, result.messages().size());
	}

	@Test
	void appliesCallerToolChoiceOnlyOnFirstRequestThenAuto() throws Exception {
		transport.reply(200, toolCallResponse(1, 1, null,
			toolCallNode("c1", "get_weather", "{}")));
		transport.reply(200, finalResponse("ok", 1, 1));
		LlmToolRegistry registry = LlmToolRegistry.builder()
			.register(weatherTool(), args -> "sunny").build();

		new LlmToolLoop(provider(), registry).run(requestWith(weatherTool(), LlmToolChoice.REQUIRED,
			LlmRequest.Message.user("hi")));

		JsonNode first = MAPPER.readTree(transport.bodies.get(0));
		JsonNode second = MAPPER.readTree(transport.bodies.get(1));
		assertEquals("required", first.path("tool_choice").asText());
		assertEquals("auto", second.path("tool_choice").asText());
	}

	@Test
	void omitsNullToolChoiceOnFirstRequestAndUsesAutoAfterToolRound() throws Exception {
		transport.reply(200, toolCallResponse(1, 1, null,
			toolCallNode("c1", "get_weather", "{}")));
		transport.reply(200, finalResponse("ok", 1, 1));
		LlmToolRegistry registry = LlmToolRegistry.builder()
			.register(weatherTool(), args -> "sunny").build();

		new LlmToolLoop(provider(), registry).run(requestWith(weatherTool(), null,
			LlmRequest.Message.user("hi")));

		JsonNode first = MAPPER.readTree(transport.bodies.get(0));
		JsonNode second = MAPPER.readTree(transport.bodies.get(1));
		assertFalse(first.has("tool_choice"));
		assertEquals("auto", second.path("tool_choice").asText());
	}

	@Test
	void requestWithoutToolsReturnsFirstResponseWithoutCallingHandlers() {
		transport.reply(200, finalResponse("plain", 3, 2));
		AtomicInteger calls = new AtomicInteger();
		LlmToolRegistry registry = LlmToolRegistry.builder()
			.register(weatherTool(), args -> calls.incrementAndGet()).build();

		LlmToolResult result = new LlmToolLoop(provider(), registry)
			.run(LlmRequest.of("test-model", LlmRequest.Message.user("hi")));

		assertEquals("plain", result.response().text());
		assertEquals(0, calls.get());
		assertTrue(result.executions().isEmpty());
		assertEquals(2, result.messages().size());
		assertEquals("plain", result.messages().get(1).content());
		assertEquals(1, transport.hits());
	}

	@Test
	void requestWithoutToolsReturnsFirstResponseEvenWhenModelRequestsToolCall() {
		transport.reply(200, toolCallResponse(4, 1, null, toolCallNode("c1", "get_weather", "{}")));
		AtomicInteger calls = new AtomicInteger();
		LlmToolRegistry registry = LlmToolRegistry.builder()
			.register(weatherTool(), args -> calls.incrementAndGet()).build();

		LlmToolResult result = new LlmToolLoop(provider(), registry)
			.run(LlmRequest.of("test-model", LlmRequest.Message.user("hi")));

		assertEquals(1, result.response().toolCalls().size());
		assertEquals(0, calls.get());
		assertTrue(result.executions().isEmpty());
		assertEquals(2, result.messages().size());
		assertEquals("assistant", result.messages().get(1).role());
		assertEquals(1, transport.hits());
		assertEquals(new LlmResponse.Usage(4, 1), result.usage());
	}

	@Test
	void neverInvokesUndeclaredToolEvenWhenRegistryHasHandler() throws Exception {
		transport.reply(200, toolCallResponse(1, 1, null, toolCallNode("c1", "beta", "{}")));
		transport.reply(200, finalResponse("handled", 1, 1));
		AtomicInteger alphaCalls = new AtomicInteger();
		AtomicInteger betaCalls = new AtomicInteger();
		LlmToolRegistry registry = LlmToolRegistry.builder()
			.register(tool("alpha"), args -> alphaCalls.incrementAndGet())
			.register(tool("beta"), args -> betaCalls.incrementAndGet())
			.build();

		LlmToolResult result = new LlmToolLoop(provider(), registry)
			.run(requestWith(tool("alpha"), LlmToolChoice.AUTO, LlmRequest.Message.user("hi")));

		assertEquals(0, alphaCalls.get());
		assertEquals(0, betaCalls.get());
		assertEquals("handled", result.response().text());
		assertEquals(1, result.executions().size());
		assertTrue(result.executions().get(0).error());
		assertEquals("{\"error\":\"Tool not declared: beta\"}", result.executions().get(0).result());
		assertEquals("{\"error\":\"Tool not declared: beta\"}", result.messages().get(2).content());
		assertEquals(2, transport.hits());
	}

	@Test
	void declaredToolWithoutRegisteredHandlerBecomesUnknownToolResult() throws Exception {
		transport.reply(200, toolCallResponse(1, 1, null, toolCallNode("c1", "alpha", "{}")));
		transport.reply(200, finalResponse("handled", 1, 1));
		LlmToolRegistry registry = LlmToolRegistry.builder()
			.register(tool("beta"), args -> "unused").build();

		LlmToolResult result = new LlmToolLoop(provider(), registry)
			.run(requestWith(tool("alpha"), LlmToolChoice.AUTO, LlmRequest.Message.user("hi")));

		assertEquals("handled", result.response().text());
		assertEquals(1, result.executions().size());
		assertTrue(result.executions().get(0).error());
		assertEquals("{\"error\":\"Unknown tool: alpha\"}", result.executions().get(0).result());
		assertEquals(2, transport.hits());
	}

	@Test
	void toolChoiceNoneViolationAbortsWithoutExecutingHandlers() {
		transport.reply(200, toolCallResponse(7, 2, null, toolCallNode("c1", "alpha", "{}")));
		AtomicInteger calls = new AtomicInteger();
		LlmToolRegistry registry = LlmToolRegistry.builder()
			.register(tool("alpha"), args -> calls.incrementAndGet()).build();

		LlmToolLoopException error = assertThrows(LlmToolLoopException.class,
			() -> new LlmToolLoop(provider(), registry).run(
				requestWith(tool("alpha"), new LlmToolChoice(LlmToolChoice.Mode.NONE, null),
					LlmRequest.Message.user("hi"))));

		assertEquals(0, calls.get());
		assertEquals(1, transport.hits());
		assertTrue(error.getMessage().contains("NONE"), error.getMessage());
		assertTrue(error.getMessage().contains("alpha"), error.getMessage());
		assertTrue(error.getMessage().contains("c1"), error.getMessage());
		assertTrue(error.executions().isEmpty());
		assertEquals(1, error.messages().size());
		assertEquals(new LlmResponse.Usage(7, 2), error.usage());
		assertNull(error.getCause());
	}

	@Test
	void handlerExceptionBecomesSanitizedToolResultWithoutLeakingMessage() throws Exception {
		transport.reply(200, toolCallResponse(1, 1, null, toolCallNode("c1", "get_weather", "{}")));
		transport.reply(200, finalResponse("recovered", 1, 1));
		LlmToolRegistry registry = LlmToolRegistry.builder()
			.register(weatherTool(), args -> {
				throw new IllegalStateException("secret-token-xyz");
			}).build();

		LlmToolResult result = new LlmToolLoop(provider(), registry)
			.run(requestWith(weatherTool(), LlmToolChoice.AUTO, LlmRequest.Message.user("hi")));

		assertEquals("recovered", result.response().text());
		LlmToolResult.ToolExecution execution = result.executions().get(0);
		assertTrue(execution.error());
		assertEquals("{\"error\":\"Tool 'get_weather' failed\"}", execution.result());
		assertFalse(execution.result().contains("secret-token-xyz"));
		JsonNode secondSent = MAPPER.readTree(transport.bodies.get(1));
		String sentContent = secondSent.path("messages").get(2).path("content").asText();
		assertEquals("{\"error\":\"Tool 'get_weather' failed\"}", sentContent);
		assertFalse(sentContent.contains("secret-token-xyz"));
	}

	@Test
	void unsupportedOrCyclicHandlerResultBecomesSerializationErrorResult() throws Exception {
		transport.reply(200, toolCallResponse(1, 1, null, toolCallNode("c1", "get_weather", "{}")));
		transport.reply(200, finalResponse("recovered", 1, 1));
		Map<String, Object> cyclic = new LinkedHashMap<>();
		cyclic.put("self", cyclic);
		LlmToolRegistry registry = LlmToolRegistry.builder()
			.register(weatherTool(), args -> cyclic).build();

		LlmToolResult result = new LlmToolLoop(provider(), registry)
			.run(requestWith(weatherTool(), LlmToolChoice.AUTO, LlmRequest.Message.user("hi")));

		assertEquals("recovered", result.response().text());
		assertTrue(result.executions().get(0).error());
		assertEquals("{\"error\":\"Tool 'get_weather' result could not be serialized\"}",
			result.executions().get(0).result());
	}

	@Test
	void normalizesStringAndNullHandlerResults() throws Exception {
		transport.reply(200, toolCallResponse(1, 1, null,
			toolCallNode("c1", "alpha", "{}"),
			toolCallNode("c2", "beta", "{}")));
		transport.reply(200, finalResponse("ok", 1, 1));
		LlmToolRegistry registry = LlmToolRegistry.builder()
			.register(tool("alpha"), args -> "plain text")
			.register(tool("beta"), args -> null)
			.build();
		LlmRequest request = new LlmRequest("test-model", List.of(LlmRequest.Message.user("go")),
			List.of(tool("alpha"), tool("beta")), LlmToolChoice.AUTO);

		LlmToolResult result = new LlmToolLoop(provider(), registry).run(request);

		assertEquals("plain text", result.executions().get(0).result());
		assertFalse(result.executions().get(0).error());
		assertEquals("null", result.executions().get(1).result());
		assertFalse(result.executions().get(1).error());
	}

	@Test
	void interruptedHandlerRestoresFlagAndAbortsWithPartialState() {
		transport.reply(200, toolCallResponse(4, 2, null, toolCallNode("c1", "get_weather", "{}")));
		LlmToolRegistry registry = LlmToolRegistry.builder()
			.register(weatherTool(), args -> {
				throw new InterruptedException("stop");
			}).build();
		try {
			LlmToolLoopException error = assertThrows(LlmToolLoopException.class,
				() -> new LlmToolLoop(provider(), registry)
					.run(requestWith(weatherTool(), LlmToolChoice.AUTO, LlmRequest.Message.user("hi"))));

			assertTrue(Thread.currentThread().isInterrupted());
			assertInstanceOf(InterruptedException.class, error.getCause());
			assertTrue(error.executions().isEmpty());
			assertEquals(2, error.messages().size());
			assertEquals(new LlmResponse.Usage(4, 2), error.usage());
			assertEquals(1, transport.hits());
		} finally {
			Thread.interrupted();
		}
	}

	@Test
	void maxIterationsStopsBeforeExecutingPendingTools() {
		transport.reply(200, toolCallResponse(1, 1, null, toolCallNode("c1", "get_weather", "{}")));
		transport.reply(200, toolCallResponse(1, 1, null, toolCallNode("c2", "get_weather", "{}")));
		AtomicInteger calls = new AtomicInteger();
		LlmToolRegistry registry = LlmToolRegistry.builder()
			.register(weatherTool(), args -> calls.incrementAndGet()).build();

		LlmToolLoopException error = assertThrows(LlmToolLoopException.class,
			() -> new LlmToolLoop(provider(), registry, 2)
				.run(requestWith(weatherTool(), LlmToolChoice.AUTO, LlmRequest.Message.user("hi"))));

		assertEquals(1, calls.get());
		assertEquals(2, transport.hits());
		assertTrue(error.getMessage().contains("maxIterations=2"), error.getMessage());
		assertTrue(error.getMessage().contains("get_weather"), error.getMessage());
		assertTrue(error.getMessage().contains("c2"), error.getMessage());
		assertEquals(1, error.executions().size());
		assertEquals(3, error.messages().size());
		assertEquals(new LlmResponse.Usage(2, 2), error.usage());
		assertNull(error.getCause());
	}

	@Test
	void providerFailureWrapsPartialTranscriptExecutionsUsageAndCause() {
		transport.reply(200, toolCallResponse(10, 4, null, toolCallNode("c1", "get_weather", "{}")));
		transport.reply(500, "{\"error\":\"server down\"}");
		LlmToolRegistry registry = LlmToolRegistry.builder()
			.register(weatherTool(), args -> "sunny").build();

		LlmToolLoopException error = assertThrows(LlmToolLoopException.class,
			() -> new LlmToolLoop(provider(), registry)
				.run(requestWith(weatherTool(), LlmToolChoice.AUTO, LlmRequest.Message.user("hi"))));

		assertEquals(2, transport.hits());
		assertInstanceOf(LlmException.class, error.getCause());
		assertEquals(1, error.executions().size());
		assertEquals(3, error.messages().size());
		assertEquals(new LlmResponse.Usage(10, 4), error.usage());
		assertTrue(error.getMessage().contains("step 2"), error.getMessage());
	}

	@Test
	void providerRetryDoesNotRepeatExecutedToolHandler() throws Exception {
		transport.reply(200, toolCallResponse(10, 4, null, toolCallNode("c1", "get_weather", "{}")));
		transport.reply(500, "{\"error\":\"temporary\"}");
		transport.reply(200, finalResponse("ok", 2, 1));
		AtomicInteger calls = new AtomicInteger();
		LlmToolRegistry registry = LlmToolRegistry.builder()
			.register(weatherTool(), args -> {
				calls.incrementAndGet();
				return "sunny";
			}).build();

		LlmToolResult result = new LlmToolLoop(provider(new RetryPolicy(2, 0), delay()), registry)
			.run(requestWith(weatherTool(), LlmToolChoice.AUTO, LlmRequest.Message.user("hi")));

		assertEquals("ok", result.response().text());
		assertEquals(1, calls.get());
		assertEquals(3, transport.hits());
		assertEquals(1, result.executions().size());
		assertEquals(new LlmResponse.Usage(12, 5), result.usage());
	}

	@Test
	void forwardsResponseMetadataIntoAssistantToolCallTurn() throws Exception {
		transport.reply(200, toolCallResponse(1, 1, Map.of("reasoning_content", "need weather"),
			toolCallNode("c1", "get_weather", "{}")));
		transport.reply(200, finalResponse("ok", 1, 1));
		LlmToolRegistry registry = LlmToolRegistry.builder()
			.register(weatherTool(), args -> "sunny").build();

		new LlmToolLoop(provider(), registry)
			.run(requestWith(weatherTool(), LlmToolChoice.AUTO, LlmRequest.Message.user("hi")));

		JsonNode secondSent = MAPPER.readTree(transport.bodies.get(1));
		JsonNode assistant = secondSent.path("messages").get(1);
		assertEquals("need weather", assistant.path("reasoning_content").asText());
		assertEquals("assistant", assistant.path("role").asText());
	}

	@Test
	void registryPreservesOrderRejectsDuplicatesAndConstructorsValidate() {
		LlmTool alpha = tool("alpha");
		LlmTool beta = tool("beta");
		LlmToolHandler alphaHandler = args -> "a";
		LlmToolHandler betaHandler = args -> "b";
		LlmToolRegistry registry = LlmToolRegistry.builder()
			.register(alpha, alphaHandler)
			.register(beta, betaHandler)
			.build();

		assertEquals(List.of(alpha, beta), registry.tools());
		assertSame(alphaHandler, registry.handler("alpha").orElseThrow());
		assertSame(betaHandler, registry.handler("beta").orElseThrow());
		assertTrue(registry.handler("missing").isEmpty());
		IllegalArgumentException duplicate = assertThrows(IllegalArgumentException.class,
			() -> LlmToolRegistry.builder().register(alpha, alphaHandler).register(alpha, betaHandler));
		assertTrue(duplicate.getMessage().contains("alpha"), duplicate.getMessage());

		LlmProvider provider = request -> new LlmResponse("ok", request.model());
		assertThrows(IllegalArgumentException.class, () -> new LlmToolLoop(provider, registry, 0));
		assertThrows(NullPointerException.class, () -> new LlmToolLoop(provider, registry).run(null));
	}

	@SafeVarargs
	private static LlmResponse toolReply(int promptTokens, int completionTokens, LlmToolCall... calls) {
		return new LlmResponse("", "response-model", new LlmResponse.Usage(promptTokens, completionTokens),
			List.of(calls), Map.of());
	}

	private static LlmResponse textReply(String text, int promptTokens, int completionTokens) {
		return new LlmResponse(text, "response-model", new LlmResponse.Usage(promptTokens, completionTokens));
	}

	@Test
	void runAsyncExecutesHandlersOnToolExecutorAndMatchesSyncResult() throws Exception {
		transport.reply(200, toolCallResponse(10, 4, Map.of("reasoning_content", "need weather"),
			toolCallNode("c1", "get_weather", "{\"city\":\"Rosario\"}")));
		transport.reply(200, finalResponse("It is 21C", 20, 3));
		AtomicReference<String> handlerThread = new AtomicReference<>();
		LlmToolRegistry registry = LlmToolRegistry.builder()
			.register(weatherTool(), args -> {
				handlerThread.set(Thread.currentThread().getName());
				return Map.of("temp", 21);
			}).build();
		LlmRequest request = requestWith(weatherTool(), LlmToolChoice.AUTO, LlmRequest.Message.user("Weather?"));
		ExecutorService toolExecutor = Executors.newSingleThreadExecutor(r -> new Thread(r, "llm-tool-exec"));
		try {
			LlmToolResult result = new LlmToolLoop(provider(), registry)
				.runAsync(request, toolExecutor).get(5, TimeUnit.SECONDS);

			assertEquals("It is 21C", result.response().text());
			assertEquals("llm-tool-exec", handlerThread.get());
			assertEquals(new LlmResponse.Usage(30, 7), result.usage());
			assertEquals(1, result.executions().size());
			assertEquals("{\"temp\":21}", result.executions().get(0).result());
			assertEquals(4, result.messages().size());
			assertEquals(2, transport.hits());
			JsonNode secondSent = MAPPER.readTree(transport.bodies.get(1));
			assertEquals("need weather", secondSent.path("messages").get(1).path("reasoning_content").asText());
		} finally {
			toolExecutor.shutdownNow();
		}
	}

	@Test
	void runAsyncSharesPermissionsAndSanitizedErrorsBehavior() throws Exception {
		ScriptedProvider fake = new ScriptedProvider();
		fake.enqueue(toolReply(1, 1,
			new LlmToolCall("c1", "beta", Map.of()),
			new LlmToolCall("c2", "alpha", Map.of())));
		fake.enqueue(textReply("recovered", 1, 1));
		AtomicInteger alphaCalls = new AtomicInteger();
		AtomicInteger betaCalls = new AtomicInteger();
		LlmToolRegistry registry = LlmToolRegistry.builder()
			.register(tool("alpha"), args -> {
				alphaCalls.incrementAndGet();
				throw new IllegalStateException("secret-value");
			})
			.register(tool("beta"), args -> betaCalls.incrementAndGet())
			.build();
		LlmRequest request = requestWith(tool("alpha"), LlmToolChoice.AUTO, LlmRequest.Message.user("hi"));

		LlmToolResult result = new LlmToolLoop(fake, registry).runAsync(request, Runnable::run)
			.get(5, TimeUnit.SECONDS);

		assertEquals("recovered", result.response().text());
		assertEquals(1, alphaCalls.get());
		assertEquals(0, betaCalls.get());
		assertEquals(2, result.executions().size());
		assertEquals("{\"error\":\"Tool not declared: beta\"}", result.executions().get(0).result());
		assertEquals("{\"error\":\"Tool 'alpha' failed\"}", result.executions().get(1).result());
		assertEquals(2, fake.calls);
		assertEquals(new LlmResponse.Usage(2, 2), result.usage());
	}

	@Test
	void runAsyncProviderFailureCompletesWithPartialLoopException() {
		transport.reply(200, toolCallResponse(10, 4, null, toolCallNode("c1", "get_weather", "{}")));
		transport.reply(500, "{\"error\":\"server down\"}");
		LlmToolRegistry registry = LlmToolRegistry.builder()
			.register(weatherTool(), args -> "sunny").build();
		LlmRequest request = requestWith(weatherTool(), LlmToolChoice.AUTO, LlmRequest.Message.user("hi"));

		ExecutionException thrown = assertThrows(ExecutionException.class,
			() -> new LlmToolLoop(provider(), registry).runAsync(request, Runnable::run).get(5, TimeUnit.SECONDS));

		LlmToolLoopException error = assertInstanceOf(LlmToolLoopException.class, thrown.getCause());
		assertInstanceOf(LlmException.class, error.getCause());
		assertEquals(1, error.executions().size());
		assertEquals(3, error.messages().size());
		assertEquals(new LlmResponse.Usage(10, 4), error.usage());
		assertEquals(2, transport.hits());
	}

	@Test
	void runAsyncRetryDoesNotRepeatExecutedToolHandler() throws Exception {
		transport.reply(200, toolCallResponse(10, 4, null, toolCallNode("c1", "get_weather", "{}")));
		transport.reply(500, "{\"error\":\"temporary\"}");
		transport.reply(200, finalResponse("ok", 2, 1));
		AtomicInteger calls = new AtomicInteger();
		LlmToolRegistry registry = LlmToolRegistry.builder()
			.register(weatherTool(), args -> {
				calls.incrementAndGet();
				return "sunny";
			}).build();
		LlmRequest request = requestWith(weatherTool(), LlmToolChoice.AUTO, LlmRequest.Message.user("hi"));

		LlmToolResult result = new LlmToolLoop(provider(new RetryPolicy(2, 0), delay()), registry)
			.runAsync(request, Runnable::run).get(5, TimeUnit.SECONDS);

		assertEquals("ok", result.response().text());
		assertEquals(1, calls.get());
		assertEquals(3, transport.hits());
		assertEquals(new LlmResponse.Usage(12, 5), result.usage());
	}

	@Test
	void nullContractsAreExplicitForRunAndRunAsync() throws Exception {
		LlmProvider provider = request -> new LlmResponse("ok", request.model());
		LlmToolRegistry registry = LlmToolRegistry.builder().build();
		LlmToolLoop loop = new LlmToolLoop(provider, registry);
		LlmRequest valid = LlmRequest.of("m", LlmRequest.Message.user("hi"));

		assertThrows(NullPointerException.class, () -> loop.run(null));
		CompletableFuture<LlmToolResult> nullRequest = loop.runAsync(null, Runnable::run);
		assertTrue(nullRequest.isCompletedExceptionally());
		ExecutionException thrown = assertThrows(ExecutionException.class,
			() -> nullRequest.get(1, TimeUnit.SECONDS));
		assertInstanceOf(NullPointerException.class, thrown.getCause());
		assertThrows(NullPointerException.class, () -> loop.runAsync(valid, null));
	}

	@Test
	void cancellationStopsQueuedHandlerBeforeItStarts() {
		ScriptedProvider fake = new ScriptedProvider();
		fake.enqueue(toolReply(1, 1, new LlmToolCall("c1", "alpha", Map.of())));
		AtomicInteger calls = new AtomicInteger();
		LlmToolRegistry registry = LlmToolRegistry.builder()
			.register(tool("alpha"), args -> calls.incrementAndGet()).build();
		LlmRequest request = requestWith(tool("alpha"), LlmToolChoice.AUTO, LlmRequest.Message.user("hi"));
		ManualExecutor executor = new ManualExecutor();

		CompletableFuture<LlmToolResult> future = new LlmToolLoop(fake, registry).runAsync(request, executor);
		assertEquals(1, executor.pending());
		future.cancel(true);
		executor.runAll();

		assertTrue(future.isCancelled());
		assertEquals(0, calls.get());
		assertEquals(1, fake.calls);
		assertEquals(0, executor.pending());
	}

	@Test
	void cancellationBetweenHandlersStopsRemainingHandlerAndNextRequest() {
		ScriptedProvider fake = new ScriptedProvider();
		fake.enqueue(toolReply(1, 1,
			new LlmToolCall("c1", "alpha", Map.of()),
			new LlmToolCall("c2", "beta", Map.of())));
		AtomicReference<CompletableFuture<LlmToolResult>> resultRef = new AtomicReference<>();
		AtomicInteger alphaCalls = new AtomicInteger();
		AtomicInteger betaCalls = new AtomicInteger();
		LlmToolRegistry registry = LlmToolRegistry.builder()
			.register(tool("alpha"), args -> {
				alphaCalls.incrementAndGet();
				resultRef.get().cancel(true);
				return "a";
			})
			.register(tool("beta"), args -> {
				betaCalls.incrementAndGet();
				return "b";
			})
			.build();
		LlmRequest request = new LlmRequest("test-model", List.of(LlmRequest.Message.user("hi")),
			List.of(tool("alpha"), tool("beta")), LlmToolChoice.AUTO);
		ManualExecutor executor = new ManualExecutor();

		CompletableFuture<LlmToolResult> future = new LlmToolLoop(fake, registry).runAsync(request, executor);
		resultRef.set(future);
		executor.runAll();

		assertTrue(future.isCancelled());
		assertEquals(1, alphaCalls.get());
		assertEquals(0, betaCalls.get());
		assertEquals(1, fake.calls);
		assertEquals(0, executor.pending());
	}

	@Test
	void timeoutStopsQueuedHandler() throws Exception {
		ScriptedProvider fake = new ScriptedProvider();
		fake.enqueue(toolReply(1, 1, new LlmToolCall("c1", "alpha", Map.of())));
		AtomicInteger calls = new AtomicInteger();
		LlmToolRegistry registry = LlmToolRegistry.builder()
			.register(tool("alpha"), args -> calls.incrementAndGet()).build();
		LlmRequest request = requestWith(tool("alpha"), LlmToolChoice.AUTO, LlmRequest.Message.user("hi"));
		ManualExecutor executor = new ManualExecutor();

		CompletableFuture<LlmToolResult> future = new LlmToolLoop(fake, registry).runAsync(request, executor);
		future.orTimeout(0, TimeUnit.MILLISECONDS);
		ExecutionException thrown = assertThrows(ExecutionException.class,
			() -> future.get(1, TimeUnit.SECONDS));
		assertInstanceOf(TimeoutException.class, thrown.getCause());
		executor.runAll();

		assertTrue(future.isCompletedExceptionally());
		assertEquals(0, calls.get());
		assertEquals(1, fake.calls);
	}

	@Test
	void executorRejectionWrapsPartialLoopState() {
		ScriptedProvider fake = new ScriptedProvider();
		fake.enqueue(textReply("final", 3, 2));
		LlmToolRegistry registry = LlmToolRegistry.builder().build();
		LlmRequest request = LlmRequest.of("test-model", LlmRequest.Message.user("hi"));
		RejectingExecutor executor = new RejectingExecutor();

		ExecutionException thrown = assertThrows(ExecutionException.class,
			() -> new LlmToolLoop(fake, registry).runAsync(request, executor).get(1, TimeUnit.SECONDS));

		LlmToolLoopException error = assertInstanceOf(LlmToolLoopException.class, thrown.getCause());
		assertInstanceOf(RejectedExecutionException.class, error.getCause());
		assertEquals(new LlmResponse.Usage(3, 2), error.usage());
		assertEquals(1, error.messages().size());
		assertTrue(error.executions().isEmpty());
	}

	private static final class ScriptedProvider implements LlmProvider {

		private final Deque<LlmResponse> script = new ArrayDeque<>();
		private int calls;

		private void enqueue(LlmResponse response) {
			script.addLast(response);
		}

		@Override
		public LlmResponse complete(LlmRequest request) {
			throw new AssertionError("sync path should not be used");
		}

		@Override
		public CompletableFuture<LlmResponse> completeAsync(LlmRequest request) {
			calls++;
			LlmResponse response = script.pollFirst();
			if (response == null) return CompletableFuture.failedFuture(new AssertionError("no scripted response"));
			return CompletableFuture.completedFuture(response);
		}
	}

	private static final class ManualExecutor implements Executor {

		private final Deque<Runnable> tasks = new ArrayDeque<>();

		@Override
		public void execute(Runnable command) {
			tasks.addLast(command);
		}

		private int pending() {
			return tasks.size();
		}

		private void runAll() {
			while (!tasks.isEmpty()) tasks.pollFirst().run();
		}
	}

	private static final class RejectingExecutor implements Executor {

		@Override
		public void execute(Runnable command) {
			throw new RejectedExecutionException("rejected");
		}
	}

	private static final class ImmediateDelay implements Delay {

		@Override
		public void sleep(long millis) {
		}

		@Override
		public CompletableFuture<Void> delay(long millis, Executor executor) {
			return CompletableFuture.completedFuture(null);
		}
	}
}
