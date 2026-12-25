package deus.brainless.llm;

import java.util.List;
import java.util.Objects;

/** Final answer plus the full transcript, tool executions and accumulated usage of a tool loop run. */
public record LlmToolResult(LlmResponse response, List<LlmRequest.Message> messages,
                            List<ToolExecution> executions, LlmResponse.Usage usage) {

	public LlmToolResult {
		Objects.requireNonNull(response, "response");
		Objects.requireNonNull(messages, "messages");
		Objects.requireNonNull(executions, "executions");
		Objects.requireNonNull(usage, "usage");
		messages = List.copyOf(messages);
		executions = List.copyOf(executions);
	}

	/** One tool call that was answered with a tool result (including sanitized error results). */
	public record ToolExecution(int step, LlmToolCall call, String result, boolean error) {

		public ToolExecution {
			if (step < 1) throw new IllegalArgumentException("step must be >= 1");
			Objects.requireNonNull(call, "call");
			Objects.requireNonNull(result, "result");
		}
	}
}
