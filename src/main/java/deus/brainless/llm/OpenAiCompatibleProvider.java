package deus.brainless.llm;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executor;

/**
 * Chat-completion provider for any service exposing an OpenAI-compatible
 * {@code /chat/completions} endpoint. Connection, base URL and key are passed
 * explicitly; the API key is never included in errors. Transient failures
 * (HTTP 429 and 5xx) are retried according to the configured {@link RetryPolicy}.
 */
public class OpenAiCompatibleProvider implements LlmProvider {

	private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(5);
	private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(30);

	private final URI endpoint;
	private final String apiKey;
	private final Map<String, String> extraHeaders;
	private final RetryPolicy retryPolicy;
	private final HttpTransport transport;
	private final Delay delay;

	public OpenAiCompatibleProvider(String baseUrl, String apiKey) {
		this(baseUrl, apiKey, Map.of());
	}

	public OpenAiCompatibleProvider(String baseUrl, String apiKey, Map<String, String> extraHeaders) {
		this(baseUrl, apiKey, extraHeaders, RetryPolicy.DEFAULT);
	}

	public OpenAiCompatibleProvider(String baseUrl, String apiKey, Map<String, String> extraHeaders,
	                                RetryPolicy retryPolicy) {
		this(baseUrl, apiKey, extraHeaders, retryPolicy,
			HttpTransport.jdk(HttpClient.newBuilder().connectTimeout(CONNECT_TIMEOUT).build()), Delay.SYSTEM);
	}

	OpenAiCompatibleProvider(String baseUrl, String apiKey, Map<String, String> extraHeaders,
	                         RetryPolicy retryPolicy, HttpTransport transport, Delay delay) {
		if (baseUrl == null || baseUrl.isBlank()) throw new LlmException("Missing base URL");
		if (apiKey == null || apiKey.isBlank()) throw new LlmException("Missing API key");
		String base = baseUrl.trim();
		while (base.endsWith("/")) base = base.substring(0, base.length() - 1);
		if (base.isEmpty()) throw new LlmException("Missing base URL");
		this.endpoint = URI.create(base + "/chat/completions");
		this.apiKey = apiKey.trim();
		this.extraHeaders = Map.copyOf(Objects.requireNonNull(extraHeaders, "extraHeaders"));
		this.retryPolicy = Objects.requireNonNull(retryPolicy, "retryPolicy");
		this.transport = Objects.requireNonNull(transport, "transport");
		this.delay = Objects.requireNonNull(delay, "delay");
	}

	/** The full chat-completions endpoint this provider posts to. */
	public URI endpoint() {
		return endpoint;
	}

	@Override
	public LlmResponse complete(LlmRequest request) {
		HttpRequest httpRequest = buildRequest(request);
		for (int attempt = 1; ; attempt++) {
			try {
				HttpResponse<String> response = transport.send(httpRequest);
				int status = response.statusCode();
				if (isSuccess(status)) return parseSuccess(response.body(), request);
				if (!isRetryable(status) || attempt >= retryPolicy.maxAttempts()) {
					throw httpError(status, response.body());
				}
				delay.sleep(retryPolicy.delayMillis(attempt));
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
				throw new LlmException("Request interrupted", e);
			} catch (IOException e) {
				throw new LlmException("Request failed: " + e.getMessage(), e);
			}
		}
	}

	@Override
	public CompletableFuture<LlmResponse> completeAsync(LlmRequest request, Executor executor) {
		Objects.requireNonNull(executor, "executor");
		HttpRequest httpRequest;
		try {
			httpRequest = buildRequest(request);
		} catch (RuntimeException e) {
			return CompletableFuture.failedFuture(e);
		}
		return attemptAsync(httpRequest, request, 1, executor)
			.exceptionallyCompose(error -> CompletableFuture.failedFuture(mapAsyncError(error)));
	}

	private CompletableFuture<LlmResponse> attemptAsync(HttpRequest httpRequest, LlmRequest request,
	                                                    int attempt, Executor executor) {
		return transport.sendAsync(httpRequest)
			.thenComposeAsync(response -> {
				int status = response.statusCode();
				if (isSuccess(status)) {
					try {
						return CompletableFuture.completedFuture(parseSuccess(response.body(), request));
					} catch (LlmException e) {
						return CompletableFuture.<LlmResponse>failedFuture(e);
					}
				}
				if (!isRetryable(status) || attempt >= retryPolicy.maxAttempts()) {
					return CompletableFuture.<LlmResponse>failedFuture(httpError(status, response.body()));
				}
				return delay.delay(retryPolicy.delayMillis(attempt), executor)
					.thenComposeAsync(ignored -> attemptAsync(httpRequest, request, attempt + 1, executor), executor);
			}, executor);
	}

	private HttpRequest buildRequest(LlmRequest request) {
		Objects.requireNonNull(request, "request");
		ObjectNode body = JsonValues.MAPPER.createObjectNode();
		body.put("model", request.model());
		ArrayNode messages = body.putArray("messages");
		for (LlmRequest.Message message : request.messages()) {
			writeMessage(messages.addObject(), message);
		}
		if (!request.tools().isEmpty()) {
			ArrayNode tools = body.putArray("tools");
			for (LlmTool tool : request.tools()) {
				ObjectNode toolNode = tools.addObject();
				toolNode.put("type", "function");
				ObjectNode function = toolNode.putObject("function");
				function.put("name", tool.name());
				function.put("description", tool.description());
				function.set("parameters", JsonValues.MAPPER.valueToTree(tool.parameters()));
			}
			if (request.toolChoice() != null) {
				writeToolChoice(body, request.toolChoice());
			}
		}

		String json;
		try {
			json = JsonValues.MAPPER.writeValueAsString(body);
		} catch (IOException e) {
			throw new LlmException("Could not serialize request: " + e.getMessage(), e);
		}

		HttpRequest.Builder builder = HttpRequest.newBuilder(endpoint)
			.timeout(REQUEST_TIMEOUT)
			.header("Authorization", "Bearer " + apiKey)
			.header("Content-Type", "application/json")
			.POST(HttpRequest.BodyPublishers.ofString(json, StandardCharsets.UTF_8));
		extraHeaders.forEach(builder::header);
		return builder.build();
	}

	private static void writeMessage(ObjectNode node, LlmRequest.Message message) {
		node.put("role", message.role());
		if ("tool".equals(message.role())) {
			node.put("tool_call_id", message.toolCallId());
			node.put("content", message.content());
		} else if (!message.toolCalls().isEmpty()) {
			if (message.content() == null) {
				node.putNull("content");
			} else {
				node.put("content", message.content());
			}
			ArrayNode calls = node.putArray("tool_calls");
			for (LlmToolCall call : message.toolCalls()) {
				ObjectNode callNode = calls.addObject();
				callNode.put("id", call.id());
				callNode.put("type", "function");
				ObjectNode function = callNode.putObject("function");
				function.put("name", call.name());
				try {
					function.put("arguments", JsonValues.writeJson(call.arguments()));
				} catch (IllegalArgumentException e) {
					throw new LlmException("Could not serialize arguments for tool call '" + call.id()
						+ "' ('" + call.name() + "')", e);
				}
				writeMetadata(callNode, call.metadata());
			}
		} else {
			node.put("content", message.content());
		}
		writeMetadata(node, message.metadata());
	}

	private static void writeMetadata(ObjectNode node, Map<String, Object> metadata) {
		for (Map.Entry<String, Object> entry : metadata.entrySet()) {
			node.set(entry.getKey(), JsonValues.MAPPER.valueToTree(entry.getValue()));
		}
	}

	private static void writeToolChoice(ObjectNode body, LlmToolChoice choice) {
		switch (choice.mode()) {
			case AUTO -> body.put("tool_choice", "auto");
			case NONE -> body.put("tool_choice", "none");
			case REQUIRED -> body.put("tool_choice", "required");
			case NAMED -> {
				ObjectNode node = body.putObject("tool_choice");
				node.put("type", "function");
				node.putObject("function").put("name", choice.toolName());
			}
		}
	}

	private static LlmResponse parseSuccess(String body, LlmRequest request) {
		try {
			JsonNode root = JsonValues.MAPPER.readTree(body);
			if (root == null || !root.isObject()) {
				throw new LlmException("Bad response: not a JSON object");
			}
			JsonNode choices = root.path("choices");
			if (!choices.isArray() || choices.isEmpty()) {
				throw new LlmException("Bad response: missing choices");
			}
			JsonNode choice = choices.get(0);
			JsonNode message = choice.path("message");
			JsonNode content = message.path("content");
			String text;
			if (content.isTextual()) {
				text = content.asText();
			} else if (content.isMissingNode() || content.isNull()) {
				text = null;
			} else {
				throw new LlmException("Bad response: message content must be textual");
			}
			String finishReason = choice.path("finish_reason").isTextual()
				? choice.path("finish_reason").asText()
				: null;
			List<LlmToolCall> toolCalls = parseToolCalls(message.path("tool_calls"), finishReason);
			if (text == null) {
				if (toolCalls.isEmpty()) throw new LlmException("Bad response: missing message content");
				text = "";
			}
			String model = root.path("model").isTextual() && !root.path("model").asText().isBlank()
				? root.path("model").asText()
				: request.model();
			JsonNode usage = root.path("usage");
			LlmResponse.Usage parsedUsage = new LlmResponse.Usage(
				usage.path("prompt_tokens").asInt(0),
				usage.path("completion_tokens").asInt(0)
			);
			Map<String, Object> metadata = readMetadata(message, JsonValues.MESSAGE_RESPONSE_FIELDS);
			return new LlmResponse(text, model, parsedUsage, toolCalls, metadata);
		} catch (LlmException e) {
			throw e;
		} catch (IOException e) {
			throw new LlmException("Bad response: " + e.getMessage(), e);
		}
	}

	private static Map<String, Object> readMetadata(JsonNode node, Set<String> excluded) {
		Map<String, Object> metadata = new LinkedHashMap<>();
		if (node == null || !node.isObject()) return metadata;
		for (Iterator<Map.Entry<String, JsonNode>> fields = node.fields(); fields.hasNext(); ) {
			Map.Entry<String, JsonNode> entry = fields.next();
			if (excluded.contains(entry.getKey())) continue;
			try {
				metadata.put(entry.getKey(), JsonValues.MAPPER.treeToValue(entry.getValue(), Object.class));
			} catch (JsonProcessingException e) {
				throw new LlmException("Bad response: invalid metadata field '" + entry.getKey() + "'", e);
			}
		}
		return metadata;
	}

	private static List<LlmToolCall> parseToolCalls(JsonNode node, String finishReason) {
		if (node == null || node.isMissingNode() || node.isNull()) return List.of();
		if (!node.isArray()) throw new LlmException("Bad response: tool_calls must be an array");
		if (node.isEmpty()) return List.of();
		List<LlmToolCall> calls = new ArrayList<>();
		HashSet<String> ids = new HashSet<>();
		for (JsonNode callNode : node) {
			if (!callNode.isObject()) {
				throw new LlmException(withFinishReason("Bad response: tool call must be an object", finishReason));
			}
			JsonNode idNode = callNode.path("id");
			JsonNode function = callNode.path("function");
			JsonNode nameNode = function.path("name");
			String id = idNode.isTextual() && !idNode.asText().isBlank() ? idNode.asText() : null;
			String name = nameNode.isTextual() && !nameNode.asText().isBlank() ? nameNode.asText() : null;
			if (id == null) {
				throw new LlmException(withFinishReason("Bad response: tool call missing id"
					+ (name != null ? " (tool '" + name + "')" : ""), finishReason));
			}
			if (name == null) {
				throw new LlmException(withFinishReason("Bad response: tool call '" + id
					+ "' missing function name", finishReason));
			}
			JsonNode typeNode = callNode.path("type");
			if (!typeNode.isMissingNode() && !typeNode.isNull()
				&& !(typeNode.isTextual() && "function".equals(typeNode.asText()))) {
				throw new LlmException(withFinishReason("Bad response: tool call '" + id + "' ('" + name
					+ "') has unsupported type", finishReason));
			}
			JsonNode argumentsNode = function.path("arguments");
			if (!argumentsNode.isTextual()) {
				throw toolCallError("arguments must be a JSON string", id, name, finishReason);
			}
			Map<String, Object> arguments;
			try {
				arguments = JsonValues.parseJsonObject(argumentsNode.asText());
			} catch (IllegalArgumentException e) {
				throw toolCallError("invalid arguments: " + e.getMessage(), id, name, finishReason);
			}
			if (!ids.add(id)) {
				throw new LlmException(withFinishReason("Bad response: duplicate tool call id '" + id + "'",
					finishReason));
			}
			Map<String, Object> metadata = readMetadata(callNode, JsonValues.TOOL_CALL_RESERVED_METADATA_KEYS);
			calls.add(new LlmToolCall(id, name, arguments, metadata));
		}
		return List.copyOf(calls);
	}

	private static LlmException toolCallError(String reason, String id, String name, String finishReason) {
		return new LlmException(withFinishReason("Bad response: tool call '" + id + "' ('" + name + "') " + reason,
			finishReason));
	}

	private static String withFinishReason(String message, String finishReason) {
		if (finishReason == null || finishReason.isBlank()) return message;
		return message + " (finish_reason=" + finishReason + ")";
	}

	private static boolean isSuccess(int status) {
		return status >= 200 && status < 300;
	}

	private static boolean isRetryable(int status) {
		return status == 429 || (status >= 500 && status < 600);
	}

	private static LlmException httpError(int status, String body) {
		return new LlmException("HTTP " + status + ": " + (body == null ? "" : body));
	}

	private static LlmException mapAsyncError(Throwable error) {
		Throwable cause = error;
		while ((cause instanceof CompletionException || cause instanceof ExecutionException)
			&& cause.getCause() != null) {
			cause = cause.getCause();
		}
		if (cause instanceof LlmException llm) return llm;
		if (cause instanceof IOException io) {
			return new LlmException("Request failed: " + io.getMessage(), io);
		}
		return new LlmException("Request failed: " + cause.getMessage(), cause);
	}
}
