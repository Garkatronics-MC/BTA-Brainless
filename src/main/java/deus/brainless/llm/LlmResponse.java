package deus.brainless.llm;

import java.util.List;
import java.util.Objects;

/** The assistant reply, any requested tool calls and the usage the provider reported. */
public record LlmResponse(String text, String model, Usage usage, List<LlmToolCall> toolCalls) {

	public LlmResponse {
		Objects.requireNonNull(text, "text");
		if (model == null || model.isBlank()) throw new IllegalArgumentException("model must not be blank");
		usage = usage == null ? Usage.ZERO : usage;
		Objects.requireNonNull(toolCalls, "toolCalls");
		toolCalls = List.copyOf(toolCalls);
	}

	public LlmResponse(String text, String model) {
		this(text, model, Usage.ZERO, List.of());
	}

	public LlmResponse(String text, String model, Usage usage) {
		this(text, model, usage, List.of());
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
