package deus.brainless.llm;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executor;

/**
 * Runs a multi-turn model/tool loop, synchronously or asynchronously. Handlers
 * run only for tools declared in the request and registered in the registry;
 * tool failures become sanitized tool results, while provider failures and loop
 * limits surface as {@link LlmToolLoopException} carrying the partial run trace.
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
			StepOutcome outcome = state.acceptResponse(step, turn, response);
			if (outcome == StepOutcome.FINAL) return state.result(response);
			for (LlmToolCall call : response.toolCalls()) {
				try {
					state.executeTool(step, call);
				} catch (InterruptedException e) {
					Thread.currentThread().interrupt();
					throw state.failure("Tool '" + call.name() + "' was interrupted", e);
				}
			}
		}
		throw new IllegalStateException("loop ended without a final response");
	}

	/**
	 * Non-blocking variant. Provider calls use the provider's async path, and
	 * tool handlers (plus response processing) run on {@code toolExecutor}.
	 * Cancelling or timing out the returned future stops any further provider
	 * requests and handlers.
	 */
	public CompletableFuture<LlmToolResult> runAsync(LlmRequest request, Executor toolExecutor) {
		Objects.requireNonNull(toolExecutor, "toolExecutor");
		if (request == null) {
			return CompletableFuture.failedFuture(new NullPointerException("request"));
		}
		CompletableFuture<LlmToolResult> result = new CompletableFuture<>();
		RunState state = new RunState(request);
		startAsyncTurn(result, state, 1, toolExecutor);
		return result;
	}

	private void startAsyncTurn(CompletableFuture<LlmToolResult> result, RunState state,
	                            int step, Executor toolExecutor) {
		if (result.isDone()) return;
		LlmRequest turn = state.nextTurn(step);
		CompletableFuture<LlmResponse> providerFuture;
		try {
			providerFuture = provider.completeAsync(turn);
		} catch (RuntimeException e) {
			if (!result.isDone()) {
				result.completeExceptionally(state.failure(
					"Provider call failed on step " + step + ": " + describeError(e), e));
			}
			return;
		}
		providerFuture.whenComplete((response, error) -> {
			if (result.isDone()) return;
			if (error != null) {
				Throwable cause = unwrap(error);
				if (!result.isDone()) {
					result.completeExceptionally(state.failure(
						"Provider call failed on step " + step + ": " + describeError(cause), cause));
				}
				return;
			}
			state.recordUsage(response);
			submitTask(result, state, toolExecutor, () -> {
				if (result.isDone()) return;
				StepOutcome outcome;
				try {
					outcome = state.acceptResponse(step, turn, response);
				} catch (LlmToolLoopException e) {
					if (!result.isDone()) result.completeExceptionally(e);
					return;
				}
				if (outcome == StepOutcome.FINAL) {
					if (!result.isDone()) result.complete(state.result(response));
					return;
				}
				for (LlmToolCall call : response.toolCalls()) {
					if (result.isDone()) return;
					try {
						state.executeTool(step, call);
					} catch (InterruptedException e) {
						Thread.currentThread().interrupt();
						if (!result.isDone()) {
							result.completeExceptionally(state.failure(
								"Tool '" + call.name() + "' was interrupted", e));
						}
						return;
					}
					if (result.isDone()) return;
				}
				if (!result.isDone()) startAsyncTurn(result, state, step + 1, toolExecutor);
			});
		});
	}

	private static void submitTask(CompletableFuture<LlmToolResult> result, RunState state,
	                               Executor executor, Runnable task) {
		if (result.isDone()) return;
		Runnable guarded = () -> {
			if (result.isDone()) return;
			try {
				task.run();
			} catch (RuntimeException e) {
				if (!result.isDone()) {
					result.completeExceptionally(state.failure(
						"Tool loop failed: " + describeError(e), e));
				}
			}
		};
		try {
			executor.execute(guarded);
		} catch (RuntimeException e) {
			if (!result.isDone()) {
				result.completeExceptionally(state.failure(
					"Tool executor rejected task: " + describeError(e), e));
			}
		}
	}

	private enum StepOutcome {
		FINAL, EXECUTE_TOOLS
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

		private StepOutcome acceptResponse(int step, LlmRequest turn, LlmResponse response) {
			if (response.toolCalls().isEmpty() || tools.isEmpty()) {
				appendFinalAssistant(response);
				return StepOutcome.FINAL;
			}
			if (turn.toolChoice() != null && turn.toolChoice().mode() == LlmToolChoice.Mode.NONE) {
				throw failure("Model returned tool calls while tool_choice=NONE: "
					+ describeCalls(response.toolCalls()), null);
			}
			if (step >= maxIterations) {
				throw failure("Tool loop reached maxIterations=" + maxIterations
					+ " with pending tool calls: " + describeCalls(response.toolCalls()), null);
			}
			appendAssistantToolCalls(response);
			return StepOutcome.EXECUTE_TOOLS;
		}

		private void appendAssistantToolCalls(LlmResponse response) {
			String content = response.text().isEmpty() ? null : response.text();
			transcript.add(LlmRequest.Message.assistantToolCalls(content, response.toolCalls(), response.metadata()));
		}

		private void appendFinalAssistant(LlmResponse response) {
			transcript.add(LlmRequest.Message.assistant(response.text()).withMetadata(response.metadata()));
		}

		private void executeTool(int step, LlmToolCall call) throws InterruptedException {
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
						throw e;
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

	private static Throwable unwrap(Throwable error) {
		Throwable cause = error;
		while ((cause instanceof CompletionException || cause instanceof ExecutionException)
			&& cause.getCause() != null) {
			cause = cause.getCause();
		}
		return cause;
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
