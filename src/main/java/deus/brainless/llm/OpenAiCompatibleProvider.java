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
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executor;
import java.util.concurrent.ForkJoinPool;

/**
 * Chat-completion provider for any service exposing an OpenAI-compatible
 * {@code /chat/completions} endpoint. Connection, base URL and key are passed
 * explicitly; the API key is never included in errors. Transient failures
 * (HTTP 429 and 5xx) are retried according to the configured {@link RetryPolicy}.
 */
public class OpenAiCompatibleProvider implements LlmProvider {

	private static final ObjectMapper MAPPER = new ObjectMapper();
	private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(5);
	private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(30);

	private final URI endpoint;
	private final String apiKey;
	private final Map<String, String> extraHeaders;
	private final RetryPolicy retryPolicy;
	private final HttpClient client;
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
			HttpClient.newBuilder().connectTimeout(CONNECT_TIMEOUT).build(), Delay.SYSTEM);
	}

	OpenAiCompatibleProvider(String baseUrl, String apiKey, Map<String, String> extraHeaders,
	                         RetryPolicy retryPolicy, HttpClient client, Delay delay) {
		if (baseUrl == null || baseUrl.isBlank()) throw new LlmException("Missing base URL");
		if (apiKey == null || apiKey.isBlank()) throw new LlmException("Missing API key");
		String base = baseUrl.trim();
		while (base.endsWith("/")) base = base.substring(0, base.length() - 1);
		if (base.isEmpty()) throw new LlmException("Missing base URL");
		this.endpoint = URI.create(base + "/chat/completions");
		this.apiKey = apiKey.trim();
		this.extraHeaders = Map.copyOf(Objects.requireNonNull(extraHeaders, "extraHeaders"));
		this.retryPolicy = Objects.requireNonNull(retryPolicy, "retryPolicy");
		this.client = Objects.requireNonNull(client, "client");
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
				HttpResponse<String> response = client.send(httpRequest, HttpResponse.BodyHandlers.ofString());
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
		return attemptAsync(httpRequest, request, 1, executor)
			.exceptionallyCompose(error -> CompletableFuture.failedFuture(mapAsyncError(error)));
	}

	private CompletableFuture<LlmResponse> attemptAsync(HttpRequest httpRequest, LlmRequest request,
	                                                    int attempt, Executor executor) {
		return client.sendAsync(httpRequest, HttpResponse.BodyHandlers.ofString())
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

	private static LlmResponse parseSuccess(String body, LlmRequest request) {
		try {
			JsonNode root = MAPPER.readTree(body);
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
