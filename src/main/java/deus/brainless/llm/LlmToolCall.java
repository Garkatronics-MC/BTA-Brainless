package deus.brainless.llm;

import java.util.Map;

/** One tool call requested by the model: an id, a tool name and parsed JSON arguments. */
public record LlmToolCall(String id, String name, Map<String, Object> arguments) {

	public LlmToolCall {
		String idLabel = id == null || id.isBlank() ? "<unnamed>" : id;
		String nameLabel = name == null || name.isBlank() ? "<unnamed>" : name;
		if (id == null || id.isBlank()) {
			throw new LlmException("Malformed tool call '" + idLabel + "': id must not be blank");
		}
		if (name == null || name.isBlank()) {
			throw new LlmException("Malformed tool call '" + idLabel + "': tool name must not be blank");
		}
		if (arguments == null) {
			throw new LlmException("Malformed tool call '" + idLabel + "' ('" + nameLabel + "'): arguments must be a JSON object");
		}
		try {
			arguments = JsonValues.copyObject(arguments);
		} catch (IllegalArgumentException e) {
			throw new LlmException("Malformed tool call '" + idLabel + "' ('" + nameLabel + "'): arguments " + e.getMessage(), e);
		}
	}
}
