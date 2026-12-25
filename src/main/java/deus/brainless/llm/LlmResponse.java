package deus.brainless.llm;

import java.util.Objects;

/** The assistant reply and the usage the provider reported. */
public record LlmResponse(String text, String model, Usage usage) {

	public LlmResponse {
		Objects.requireNonNull(text, "text");
		if (model == null || model.isBlank()) throw new IllegalArgumentException("model must not be blank");
		usage = usage == null ? Usage.ZERO : usage;
	}

	public LlmResponse(String text, String model) {
		this(text, model, Usage.ZERO);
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
