package deus.brainless.llm;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Package-private JSON value validation/copying shared by the LLM model types. */
final class JsonValues {

	static final ObjectMapper MAPPER = new ObjectMapper()
		.enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
	static final Set<String> MESSAGE_RESERVED_METADATA_KEYS =
		Set.of("role", "content", "tool_calls", "tool_call_id");
	static final Set<String> MESSAGE_RESPONSE_FIELDS = Set.of("role", "content", "tool_calls");
	static final Set<String> TOOL_CALL_RESERVED_METADATA_KEYS = Set.of("id", "type", "function");

	private JsonValues() {}

	static Map<String, Object> copyObject(Map<String, ?> source) {
		if (source == null) throw new IllegalArgumentException("must be a JSON object");
		IdentityHashMap<Object, Boolean> visiting = new IdentityHashMap<>();
		Object copied = copy(source, visiting);
		@SuppressWarnings("unchecked")
		Map<String, Object> object = (Map<String, Object>) copied;
		return object;
	}

	static Object copyJson(Object value) {
		return copy(value, new IdentityHashMap<>());
	}

	static Map<String, Object> copyMetadata(Map<String, ?> metadata, Set<String> reservedKeys) {
		if (metadata == null) throw new IllegalArgumentException("must not be null");
		Map<String, Object> copied = copyObject(metadata);
		for (String key : copied.keySet()) {
			if (reservedKeys.contains(key)) {
				throw new IllegalArgumentException("key '" + key + "' is reserved");
			}
		}
		return copied;
	}

	static Map<String, Object> parseJsonObject(String json) {
		if (json == null || json.isBlank()) throw new IllegalArgumentException("must be a JSON object");
		try {
			Object parsed = MAPPER.readValue(json, Object.class);
			if (!(parsed instanceof Map<?, ?> map)) throw new IllegalArgumentException("must be a JSON object");
			@SuppressWarnings("unchecked")
			Map<String, ?> source = (Map<String, ?>) map;
			return copyObject(source);
		} catch (JsonProcessingException e) {
			throw new IllegalArgumentException("must be valid JSON: " + e.getOriginalMessage(), e);
		}
	}

	static String writeJson(Object value) {
		try {
			return MAPPER.writeValueAsString(value);
		} catch (JsonProcessingException e) {
			throw new IllegalArgumentException("could not be serialized", e);
		}
	}

	private static Object copy(Object value, IdentityHashMap<Object, Boolean> visiting) {
		if (value == null || value instanceof String || value instanceof Boolean) return value;
		if (value instanceof Integer || value instanceof Long || value instanceof Short || value instanceof Byte
			|| value instanceof BigInteger || value instanceof BigDecimal) {
			return value;
		}
		if (value instanceof Double number) {
			if (!Double.isFinite(number)) throw new IllegalArgumentException("contains a non-finite number");
			return number;
		}
		if (value instanceof Float number) {
			if (!Float.isFinite(number)) throw new IllegalArgumentException("contains a non-finite number");
			return number;
		}
		if (value instanceof Map<?, ?> map) {
			if (visiting.put(map, Boolean.TRUE) != null) {
				throw new IllegalArgumentException("contains a reference cycle");
			}
			try {
				LinkedHashMap<String, Object> copy = new LinkedHashMap<>();
				for (Map.Entry<?, ?> entry : map.entrySet()) {
					if (!(entry.getKey() instanceof String key)) {
						throw new IllegalArgumentException("must have string object keys");
					}
					copy.put(key, copy(entry.getValue(), visiting));
				}
				return Collections.unmodifiableMap(copy);
			} finally {
				visiting.remove(map);
			}
		}
		if (value instanceof List<?> list) {
			if (visiting.put(list, Boolean.TRUE) != null) {
				throw new IllegalArgumentException("contains a reference cycle");
			}
			try {
				ArrayList<Object> copy = new ArrayList<>(list.size());
				for (Object item : list) copy.add(copy(item, visiting));
				return Collections.unmodifiableList(copy);
			} finally {
				visiting.remove(list);
			}
		}
		throw new IllegalArgumentException("contains unsupported value type " + value.getClass().getSimpleName());
	}
}
