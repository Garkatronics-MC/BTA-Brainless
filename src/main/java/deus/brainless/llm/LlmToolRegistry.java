package deus.brainless.llm;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/** Immutable registry of tool definitions and their handlers. */
public final class LlmToolRegistry {

	private final List<LlmTool> tools;
	private final Map<String, LlmToolHandler> handlers;

	private LlmToolRegistry(List<LlmTool> tools, Map<String, LlmToolHandler> handlers) {
		this.tools = List.copyOf(tools);
		this.handlers = Collections.unmodifiableMap(new LinkedHashMap<>(handlers));
	}

	public static Builder builder() {
		return new Builder();
	}

	/** Tool definitions in registration order. */
	public List<LlmTool> tools() {
		return tools;
	}

	public Optional<LlmToolHandler> handler(String name) {
		return Optional.ofNullable(handlers.get(name));
	}

	public static final class Builder {

		private final Map<String, LlmTool> tools = new LinkedHashMap<>();
		private final Map<String, LlmToolHandler> handlers = new LinkedHashMap<>();

		public Builder register(LlmTool tool, LlmToolHandler handler) {
			Objects.requireNonNull(tool, "tool");
			Objects.requireNonNull(handler, "handler");
			if (tools.containsKey(tool.name())) {
				throw new IllegalArgumentException("duplicate tool name '" + tool.name() + "'");
			}
			tools.put(tool.name(), tool);
			handlers.put(tool.name(), handler);
			return this;
		}

		public LlmToolRegistry build() {
			return new LlmToolRegistry(List.copyOf(tools.values()), handlers);
		}
	}
}
