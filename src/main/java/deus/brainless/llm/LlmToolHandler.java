package deus.brainless.llm;

import java.util.Map;

/** Executes one tool call with the parsed, immutable JSON arguments. */
@FunctionalInterface
public interface LlmToolHandler {

	Object handle(Map<String, Object> arguments) throws Exception;
}
