package deus.brainless.llm;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** One chat-completion request: model, ordered messages and optional tools. */
public record LlmRequest(String model, List<Message> messages, List<LlmTool> tools, LlmToolChoice toolChoice) {

	public LlmRequest {
		if (model == null || model.isBlank()) throw new IllegalArgumentException("model must not be blank");
		Objects.requireNonNull(messages, "messages");
		if (messages.isEmpty()) throw new IllegalArgumentException("messages must not be empty");
		messages = List.copyOf(messages);
		Objects.requireNonNull(tools, "tools");
		tools = List.copyOf(tools);
		Set<String> toolNames = new HashSet<>();
		for (LlmTool tool : tools) {
			if (!toolNames.add(tool.name())) {
				throw new IllegalArgumentException("duplicate tool name '" + tool.name() + "'");
			}
		}
		if (toolChoice != null) {
			if (tools.isEmpty()) {
				throw new IllegalArgumentException("tool_choice requires at least one tool");
			}
			if (toolChoice.mode() == LlmToolChoice.Mode.NAMED && !toolNames.contains(toolChoice.toolName())) {
				throw new IllegalArgumentException("tool_choice names undeclared tool '" + toolChoice.toolName() + "'");
			}
		}
	}

	public LlmRequest(String model, List<Message> messages) {
		this(model, messages, List.of(), null);
	}

	public static LlmRequest of(String model, Message... messages) {
		return new LlmRequest(model, List.of(messages));
	}

	public LlmRequest withTools(List<LlmTool> tools, LlmToolChoice toolChoice) {
		return new LlmRequest(model, messages, tools, toolChoice);
	}

	public record Message(String role, String content, List<LlmToolCall> toolCalls, String toolCallId,
	                      Map<String, Object> metadata) {

		private static final Set<String> RESERVED_METADATA_KEYS =
			Set.of("role", "content", "tool_calls", "tool_call_id");

		public Message {
			if (role == null || role.isBlank()) throw new IllegalArgumentException("message role must not be blank");
			Objects.requireNonNull(toolCalls, "toolCalls");
			toolCalls = List.copyOf(toolCalls);
			boolean toolMessage = "tool".equals(role);
			boolean assistant = "assistant".equals(role);
			if (!toolCalls.isEmpty() && !assistant) {
				throw new IllegalArgumentException("only assistant messages may carry tool calls");
			}
			if (toolMessage) {
				if (toolCallId == null || toolCallId.isBlank()) {
					throw new IllegalArgumentException("tool message requires a non-blank toolCallId");
				}
				Objects.requireNonNull(content, "content");
			} else {
				if (toolCallId != null) {
					throw new IllegalArgumentException("only tool messages may carry a toolCallId");
				}
				if (content == null && !(assistant && !toolCalls.isEmpty())) {
					throw new IllegalArgumentException("message content must not be null");
				}
			}
			Set<String> ids = new HashSet<>();
			for (LlmToolCall call : toolCalls) {
				if (!ids.add(call.id())) {
					throw new IllegalArgumentException("duplicate tool call id '" + call.id() + "'");
				}
			}
			if (metadata == null) throw new IllegalArgumentException("message metadata must not be null");
			try {
				metadata = JsonValues.copyObject(metadata);
			} catch (IllegalArgumentException e) {
				throw new IllegalArgumentException("message metadata " + e.getMessage(), e);
			}
			for (String key : metadata.keySet()) {
				if (RESERVED_METADATA_KEYS.contains(key)) {
					throw new IllegalArgumentException("message metadata key '" + key + "' is reserved");
				}
			}
		}

		public Message(String role, String content, List<LlmToolCall> toolCalls, String toolCallId) {
			this(role, content, toolCalls, toolCallId, Map.of());
		}

		public Message(String role, String content) {
			this(role, content, List.of(), null, Map.of());
		}

		public static Message system(String content) {
			return new Message("system", content);
		}

		public static Message user(String content) {
			return new Message("user", content);
		}

		public static Message assistant(String content) {
			return new Message("assistant", content);
		}

		public static Message assistantToolCalls(List<LlmToolCall> toolCalls) {
			return new Message("assistant", null, toolCalls, null, Map.of());
		}

		public static Message assistantToolCalls(String content, List<LlmToolCall> toolCalls) {
			return new Message("assistant", content, toolCalls, null, Map.of());
		}

		public static Message assistantToolCalls(String content, List<LlmToolCall> toolCalls,
		                                         Map<String, Object> metadata) {
			return new Message("assistant", content, toolCalls, null, metadata);
		}

		public static Message tool(String toolCallId, String content) {
			return new Message("tool", content, List.of(), toolCallId, Map.of());
		}

		public Message withMetadata(Map<String, Object> metadata) {
			return new Message(role, content, toolCalls, toolCallId, metadata);
		}
	}
}
