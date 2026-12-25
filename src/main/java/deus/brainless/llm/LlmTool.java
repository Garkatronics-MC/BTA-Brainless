package deus.brainless.llm;

import java.util.Map;
import java.util.regex.Pattern;

/** A function tool a model may call; parameters is a JSON schema object. */
public record LlmTool(String name, String description, Map<String, Object> parameters) {

	private static final Pattern NAME = Pattern.compile("[a-zA-Z0-9_-]{1,64}");

	public LlmTool {
		String label = name == null || name.isBlank() ? "<unnamed>" : name;
		if (name == null || !NAME.matcher(name).matches()) {
			throw new LlmException("Malformed tool '" + label + "': name must match [a-zA-Z0-9_-]{1,64}");
		}
		if (description == null) {
			throw new LlmException("Malformed tool '" + label + "': description must not be null");
		}
		if (parameters == null) {
			throw new LlmException("Malformed tool '" + label + "': parameters must be a JSON object");
		}
		try {
			parameters = JsonValues.copyObject(parameters);
		} catch (IllegalArgumentException e) {
			throw new LlmException("Malformed tool '" + label + "': parameters " + e.getMessage(), e);
		}
	}
}
