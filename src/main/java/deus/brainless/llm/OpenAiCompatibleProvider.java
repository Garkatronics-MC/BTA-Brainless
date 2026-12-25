package deus.brainless.llm;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.ForkJoinPool;

/**
 * Chat-completion provider for any service exposing an OpenAI-compatible
 * {@code /chat/completions} endpoint. Connection, base URL and key are passed
 * explicitly; the API key is never included in errors.
 */
public class OpenAiCompatibleProvider implements LlmProvider {

	private static final ObjectMapper MAPPER = new ObjectMapper();
	private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(5);
	private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(30);

	private final URI endpoint;
	private final String apiKey;
	private final Map<String, String> extraHeaders;
	private final HttpClient client;

	public OpenAiCompatibleProvider(String baseUrl, String apiKey) {
		this(baseUrl, apiKey, Map.of());
	}

	public OpenAiCompatibleProvider(String baseUrl, String apiKey, Map<String, String> extraHeaders) {
		this(baseUrl, apiKey, extraHeaders,
			HttpClient.newBuilder().connectTimeout(CONNECT_TIMEOUT).build());
	}

	OpenAiCompatibleProvider(String baseUrl, String apiKey, Map<String, String> extraHeaders, HttpClient client) {
		if (baseUrl == null || baseUrl.isBlank()) throw new LlmException("Missing base URL");
		if (apiKey == null || apiKey.isBlank()) throw new LlmException("Missing API key");
		String base = baseUrl.trim();
		while (base.endsWith("/")) base = base.substring(0, base.length() - 1);
		if (base.isEmpty()) throw new LlmException("Missing base URL");
		this.endpoint = URI.create(base + "/chat/completions");
		this.apiKey = apiKey.trim();
		this.extraHeaders = Map.copyOf(Objects.requireNonNull(extraHeaders, "extraHeaders"));
		this.client = Objects.requireNonNull(client, "client");
	}

	/** The full chat-completions endpoint this provider posts to. */
	public URI endpoint() {
		return endpoint;
	}

	@Override
	public LlmResponse complete(LlmRequest request) {
		HttpRequest httpRequest = buildRequest(request);
		try {
			HttpResponse<String> response = client.send(httpRequest, HttpResponse.BodyHandlers.ofString());
			return parseResponse(response, request);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new LlmException("Request interrupted", e);
		} catch (IOException e) {
			throw new LlmException("Request failed: " + e.getMessage(), e);
		}
	}

	@Override
	public CompletableFuture<LlmResponse> completeAsync(LlmRequest request) {
		return completeAsync(request, ForkJoinPool.commonPool());
	}

	@Override
	public CompletableFuture<LlmResponse> completeAsync(LlmRequest request, Executor executor) {
		Objects.requireNonNull(executor, "executor");
		HttpRequest httpRequest;
		try {
			httpRequest = buildRequest(request);
		} catch (LlmException e) {
			return CompletableFuture.failedFuture(e);
		}
		return client.sendAsync(httpRequest, HttpResponse.BodyHandlers.ofString())
			.thenApplyAsync(response -> parseResponse(response, request), executor);
	}

	private HttpRequest buildRequest(LlmRequest request) {
		Objects.requireNonNull(request, "request");
		ObjectNode body = MAPPER.createObjectNode();
		body.put("model", request.model());
		ArrayNode messages = body.putArray("messages");
		for (LlmRequest.Message message : request.messages()) {
			ObjectNode node = messages.addObject();
			node.put("role", message.role());
			node.put("content", message.content());
		}

		String json;
		try {
			json = MAPPER.writeValueAsString(body);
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

	private static LlmResponse parseResponse(HttpResponse<String> response, LlmRequest request) {
		int status = response.statusCode();
		if (status < 200 || status >= 300) {
			throw new LlmException("HTTP " + status + ": " + response.body());
		}
		try {
			JsonNode root = MAPPER.readTree(response.body());
			if (root == null || !root.isObject()) {
				throw new LlmException("Bad response: not a JSON object");
			}
			JsonNode choices = root.path("choices");
			if (!choices.isArray() || choices.isEmpty()) {
				throw new LlmException("Bad response: missing choices");
			}
			JsonNode content = choices.get(0).path("message").path("content");
			if (content.isMissingNode() || content.isNull()) {
				throw new LlmException("Bad response: missing message content");
			}
			String model = root.path("model").isTextual() && !root.path("model").asText().isBlank()
				? root.path("model").asText()
				: request.model();
			JsonNode usage = root.path("usage");
			LlmResponse.Usage parsedUsage = new LlmResponse.Usage(
				usage.path("prompt_tokens").asInt(0),
				usage.path("completion_tokens").asInt(0)
			);
			return new LlmResponse(content.asText(), model, parsedUsage);
		} catch (LlmException e) {
			throw e;
		} catch (IOException e) {
			throw new LlmException("Bad response: " + e.getMessage(), e);
		}
	}
}
