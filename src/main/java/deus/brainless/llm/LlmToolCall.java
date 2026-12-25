package deus.brainless.llm;

import java.util.Map;
import java.util.Set;

/**
 * One tool call requested by the model: an id, a tool name, parsed JSON
 * arguments and opaque provider metadata preserved from the response.
 */
public record LlmToolCall(String id, String name, Map<String, Object> arguments, Map<String, Object> metadata) {

	private static final Set<String> RESERVED_METADATA_KEYS = Set.of("id", "type", "function");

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
		if (metadata == null) {
			throw new LlmException("Malformed tool call '" + idLabel + "' ('" + nameLabel + "'): metadata must not be null");
		}
		try {
			metadata = JsonValues.copyObject(metadata);
		} catch (IllegalArgumentException e) {
			throw new LlmException("Malformed tool call '" + idLabel + "' ('" + nameLabel + "'): metadata " + e.getMessage(), e);
		}
		for (String key : metadata.keySet()) {
			if (RESERVED_METADATA_KEYS.contains(key)) {
				throw new LlmException("Malformed tool call '" + idLabel + "' ('" + nameLabel
					+ "'): metadata key '" + key + "' is reserved");
			}
		}
	}

	public LlmToolCall(String id, String name, Map<String, Object> arguments) {
		this(id, name, arguments, Map.of());
	}
}
