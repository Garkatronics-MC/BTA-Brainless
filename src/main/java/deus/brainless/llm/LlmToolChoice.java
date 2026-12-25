package deus.brainless.llm;

/** How the model may choose among the request's declared tools. */
public record LlmToolChoice(Mode mode, String toolName) {

	public enum Mode {
		AUTO, NONE, REQUIRED, NAMED
	}

	public static final LlmToolChoice AUTO = new LlmToolChoice(Mode.AUTO, null);
	public static final LlmToolChoice NONE = new LlmToolChoice(Mode.NONE, null);
	public static final LlmToolChoice REQUIRED = new LlmToolChoice(Mode.REQUIRED, null);

	public LlmToolChoice {
		if (mode == null) throw new IllegalArgumentException("tool choice mode must not be null");
		if (mode == Mode.NAMED) {
			if (toolName == null || toolName.isBlank()) {
				throw new IllegalArgumentException("named tool choice requires a non-blank tool name");
			}
		} else if (toolName != null) {
			throw new IllegalArgumentException("tool choice " + mode + " does not take a tool name");
		}
	}

	public static LlmToolChoice named(String toolName) {
		return new LlmToolChoice(Mode.NAMED, toolName);
	}
}
