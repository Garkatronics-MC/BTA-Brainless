package deus.brainless.llm;

import java.util.List;
import java.util.Objects;

/**
 * Failure of a tool loop after it started, carrying the partial transcript,
 * tool executions and accumulated usage collected before the failure.
 */
public class LlmToolLoopException extends LlmException {

	private final List<LlmRequest.Message> messages;
	private final List<LlmToolResult.ToolExecution> executions;
	private final LlmResponse.Usage usage;

	public LlmToolLoopException(String message, List<LlmRequest.Message> messages,
	                            List<LlmToolResult.ToolExecution> executions,
	                            LlmResponse.Usage usage, Throwable cause) {
		super(message, cause);
		Objects.requireNonNull(messages, "messages");
		Objects.requireNonNull(executions, "executions");
		Objects.requireNonNull(usage, "usage");
		this.messages = List.copyOf(messages);
		this.executions = List.copyOf(executions);
		this.usage = usage;
	}

	public LlmToolLoopException(String message, List<LlmRequest.Message> messages,
	                            List<LlmToolResult.ToolExecution> executions,
	                            LlmResponse.Usage usage) {
		this(message, messages, executions, usage, null);
	}

	public List<LlmRequest.Message> messages() {
		return messages;
	}

	public List<LlmToolResult.ToolExecution> executions() {
		return executions;
	}

	public LlmResponse.Usage usage() {
		return usage;
	}
}
