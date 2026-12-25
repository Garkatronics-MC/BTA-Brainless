package deus.brainless.llm;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * The assistant reply, any requested tool calls, the usage the provider
 * reported and opaque metadata from the assistant message.
 */
public record LlmResponse(String text, String model, Usage usage, List<LlmToolCall> toolCalls,
                          Map<String, Object> metadata) {

	private static final Set<String> RESERVED_METADATA_KEYS =
		Set.of("role", "content", "tool_calls", "tool_call_id");

	public LlmResponse {
		Objects.requireNonNull(text, "text");
		if (model == null || model.isBlank()) throw new IllegalArgumentException("model must not be blank");
		usage = usage == null ? Usage.ZERO : usage;
		Objects.requireNonNull(toolCalls, "toolCalls");
		toolCalls = List.copyOf(toolCalls);
		if (metadata == null) throw new LlmException("Malformed response metadata: must not be null");
		try {
			metadata = JsonValues.copyObject(metadata);
		} catch (IllegalArgumentException e) {
			throw new LlmException("Malformed response metadata: " + e.getMessage(), e);
		}
		for (String key : metadata.keySet()) {
			if (RESERVED_METADATA_KEYS.contains(key)) {
				throw new LlmException("Malformed response metadata: key '" + key + "' is reserved");
			}
		}
	}

	public LlmResponse(String text, String model, Usage usage, List<LlmToolCall> toolCalls) {
		this(text, model, usage, toolCalls, Map.of());
	}

	public LlmResponse(String text, String model, Usage usage) {
		this(text, model, usage, List.of(), Map.of());
	}

	public LlmResponse(String text, String model) {
		this(text, model, Usage.ZERO, List.of(), Map.of());
	}

	public record Usage(int inputTokens, int outputTokens) {

		public static final Usage ZERO = new Usage(0, 0);

		public Usage {
			if (inputTokens < 0 || outputTokens < 0) {
				throw new IllegalArgumentException("token counts must not be negative");
			}
		}
	}
}
