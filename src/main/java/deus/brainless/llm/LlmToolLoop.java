package deus.brainless.llm;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Runs a multi-turn model/tool loop synchronously. Handlers run only for tools
 * declared in the request and registered in the registry; tool failures become
 * sanitized tool results, while provider failures and loop limits surface as
 * {@link LlmToolLoopException} carrying the partial run trace.
 */
public final class LlmToolLoop {

	public static final int DEFAULT_MAX_ITERATIONS = 5;

	private final LlmProvider provider;
	private final LlmToolRegistry registry;
	private final int maxIterations;

	public LlmToolLoop(LlmProvider provider, LlmToolRegistry registry) {
		this(provider, registry, DEFAULT_MAX_ITERATIONS);
	}

	public LlmToolLoop(LlmProvider provider, LlmToolRegistry registry, int maxIterations) {
		this.provider = Objects.requireNonNull(provider, "provider");
		this.registry = Objects.requireNonNull(registry, "registry");
		if (maxIterations < 1) throw new IllegalArgumentException("maxIterations must be >= 1");
		this.maxIterations = maxIterations;
	}

	public LlmToolResult run(LlmRequest request) {
		Objects.requireNonNull(request, "request");
		RunState state = new RunState(request);
		for (int step = 1; step <= maxIterations; step++) {
			LlmRequest turn = state.nextTurn(step);
			LlmResponse response;
			try {
				response = provider.complete(turn);
			} catch (RuntimeException e) {
				throw state.failure("Provider call failed on step " + step + ": " + describeError(e), e);
			}
			state.recordUsage(response);
			if (response.toolCalls().isEmpty()) {
				state.appendFinalAssistant(response);
				return state.result(response);
			}
			if (turn.toolChoice() == LlmToolChoice.NONE) {
				throw state.failure("Model returned tool calls while tool_choice=NONE: "
					+ describeCalls(response.toolCalls()), null);
			}
			if (step >= maxIterations) {
				throw state.failure("Tool loop reached maxIterations=" + maxIterations
					+ " with pending tool calls: " + describeCalls(response.toolCalls()), null);
			}
			state.appendAssistantToolCalls(response);
			for (LlmToolCall call : response.toolCalls()) {
				state.executeTool(step, call);
			}
		}
		throw new IllegalStateException("loop ended without a final response");
	}

	private final class RunState {

		private final String model;
		private final List<LlmTool> tools;
		private final LlmToolChoice initialToolChoice;
		private final Set<String> declaredToolNames;
		private final List<LlmRequest.Message> transcript;
		private final List<LlmToolResult.ToolExecution> executions = new ArrayList<>();
		private LlmResponse.Usage usage = LlmResponse.Usage.ZERO;

		private RunState(LlmRequest request) {
			this.model = request.model();
			this.tools = request.tools();
			this.initialToolChoice = request.toolChoice();
			this.declaredToolNames = new HashSet<>();
			for (LlmTool tool : request.tools()) declaredToolNames.add(tool.name());
			this.transcript = new ArrayList<>(request.messages());
		}

		private LlmRequest nextTurn(int step) {
			LlmToolChoice choice;
			if (step == 1) {
				choice = initialToolChoice;
			} else if (tools.isEmpty()) {
				choice = null;
			} else {
				choice = LlmToolChoice.AUTO;
			}
			return new LlmRequest(model, transcript, tools, choice);
		}

		private void recordUsage(LlmResponse response) {
			usage = addUsage(usage, response.usage());
		}

		private void appendAssistantToolCalls(LlmResponse response) {
			String content = response.text().isEmpty() ? null : response.text();
			transcript.add(LlmRequest.Message.assistantToolCalls(content, response.toolCalls(), response.metadata()));
		}

		private void appendFinalAssistant(LlmResponse response) {
			transcript.add(LlmRequest.Message.assistant(response.text()).withMetadata(response.metadata()));
		}

		private void executeTool(int step, LlmToolCall call) {
			String result;
			boolean error;
			if (!declaredToolNames.contains(call.name())) {
				result = errorResult("Tool not declared: " + call.name());
				error = true;
			} else {
				var handler = registry.handler(call.name());
				if (handler.isEmpty()) {
					result = errorResult("Unknown tool: " + call.name());
					error = true;
				} else {
					Object value;
					try {
						value = handler.get().handle(call.arguments());
					} catch (InterruptedException e) {
						Thread.currentThread().interrupt();
						throw failure("Tool '" + call.name() + "' was interrupted", e);
					} catch (Exception e) {
						result = errorResult("Tool '" + call.name() + "' failed");
						error = true;
						transcript.add(LlmRequest.Message.tool(call.id(), result));
						executions.add(new LlmToolResult.ToolExecution(step, call, result, true));
						return;
					}
					try {
						result = normalizeResult(value);
						error = false;
					} catch (IllegalArgumentException e) {
						result = errorResult("Tool '" + call.name() + "' result could not be serialized");
						error = true;
					}
				}
			}
			transcript.add(LlmRequest.Message.tool(call.id(), result));
			executions.add(new LlmToolResult.ToolExecution(step, call, result, error));
		}

		private LlmToolResult result(LlmResponse response) {
			return new LlmToolResult(response, transcript, executions, usage);
		}

		private LlmToolLoopException failure(String message, Throwable cause) {
			return new LlmToolLoopException(message, transcript, executions, usage, cause);
		}
	}

	private static String normalizeResult(Object value) {
		if (value == null) return "null";
		if (value instanceof String text) return text;
		Object copied = JsonValues.copyJson(value);
		return JsonValues.writeJson(copied);
	}

	private static String errorResult(String message) {
		Map<String, Object> error = new LinkedHashMap<>();
		error.put("error", message);
		return JsonValues.writeJson(error);
	}

	private static LlmResponse.Usage addUsage(LlmResponse.Usage total, LlmResponse.Usage next) {
		long input = (long) total.inputTokens() + next.inputTokens();
		long output = (long) total.outputTokens() + next.outputTokens();
		return new LlmResponse.Usage(
			(int) Math.min(input, Integer.MAX_VALUE),
			(int) Math.min(output, Integer.MAX_VALUE)
		);
	}

	private static String describeCalls(List<LlmToolCall> calls) {
		List<String> described = new ArrayList<>();
		for (LlmToolCall call : calls) described.add(call.name() + " (" + call.id() + ")");
		return String.join(", ", described);
	}

	private static String describeError(Throwable error) {
		return error.getMessage() == null ? error.getClass().getSimpleName() : error.getMessage();
	}
}
