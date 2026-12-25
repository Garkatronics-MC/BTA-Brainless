package deus.brainless.llm;

import java.util.List;
import java.util.Objects;

/** One chat-completion request: the model to use and the ordered messages. */
public record LlmRequest(String model, List<Message> messages) {

	public LlmRequest {
		if (model == null || model.isBlank()) throw new IllegalArgumentException("model must not be blank");
		Objects.requireNonNull(messages, "messages");
		if (messages.isEmpty()) throw new IllegalArgumentException("messages must not be empty");
		messages = List.copyOf(messages);
	}

	public static LlmRequest of(String model, Message... messages) {
		return new LlmRequest(model, List.of(messages));
	}

	public record Message(String role, String content) {

		public Message {
			if (role == null || role.isBlank()) throw new IllegalArgumentException("message role must not be blank");
			Objects.requireNonNull(content, "message content");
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
	}
}
