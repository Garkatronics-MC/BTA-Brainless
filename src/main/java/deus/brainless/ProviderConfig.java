package deus.brainless;

import deus.brainless.llm.LlmProviders;
import deus.brainless.llm.LlmRequest;
import deus.brainless.llm.OpenAiCompatibleProvider;
import deus.brainless.systemOne.SystemOneProvider;
import deus.brainless.systemOne.providers.GenericProvider;

import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * Typed provider settings loaded from the mod configuration. Pure data: it can
 * be built and tested without Minecraft, and it turns itself into configured
 * provider instances with explicit values.
 */
public record ProviderConfig(
	String llmProvider,
	String llmBaseUrl,
	String llmApiKey,
	String llmModel,
	String llmReferer,
	String llmTitle,
	String systemOneUrl,
	String systemOneApiKey
) {

	public static final String KEY_LLM_PROVIDER = "LLM.provider";
	public static final String KEY_LLM_URL = "LLM.url";
	public static final String KEY_LLM_API_KEY = "LLM.api_key";
	public static final String KEY_LLM_MODEL = "LLM.model";
	public static final String KEY_LLM_REFERER = "LLM.referer";
	public static final String KEY_LLM_TITLE = "LLM.title";
	public static final String KEY_SYSTEM_ONE_URL = "SystemOne.url";
	public static final String KEY_SYSTEM_ONE_API_KEY = "SystemOne.api_key";

	public static final String PROVIDER_OPENAI = "openai";
	public static final String PROVIDER_OPENROUTER = "openrouter";
	public static final String PROVIDER_OPENCODE = "opencode";

	public static final String DEFAULT_LLM_PROVIDER = PROVIDER_OPENAI;
	public static final String DEFAULT_LLM_URL = "";
	public static final String DEFAULT_LLM_API_KEY = "";
	public static final String DEFAULT_LLM_MODEL = "gpt-4o-mini";
	public static final String DEFAULT_LLM_REFERER = "";
	public static final String DEFAULT_LLM_TITLE = "";
	public static final String DEFAULT_SYSTEM_ONE_URL = "https://api.typesafe.ai/v1/systemone";
	public static final String DEFAULT_SYSTEM_ONE_API_KEY = "";

	public ProviderConfig {
		llmProvider = normalizeProvider(llmProvider);
		llmBaseUrl = optional(llmBaseUrl);
		llmApiKey = optional(llmApiKey);
		if (llmModel == null || llmModel.isBlank()) {
			throw new IllegalArgumentException("LLM model must not be blank");
		}
		llmModel = llmModel.trim();
		llmReferer = optional(llmReferer);
		llmTitle = optional(llmTitle);
		if (systemOneUrl == null || systemOneUrl.isBlank()) {
			throw new IllegalArgumentException("SystemOne URL must not be blank");
		}
		systemOneUrl = systemOneUrl.trim();
		systemOneApiKey = optional(systemOneApiKey);
	}

	public static ProviderConfig defaults() {
		return new ProviderConfig(
			DEFAULT_LLM_PROVIDER,
			DEFAULT_LLM_URL,
			DEFAULT_LLM_API_KEY,
			DEFAULT_LLM_MODEL,
			DEFAULT_LLM_REFERER,
			DEFAULT_LLM_TITLE,
			DEFAULT_SYSTEM_ONE_URL,
			DEFAULT_SYSTEM_ONE_API_KEY
		);
	}

	/**
	 * Builds the typed view from flat configuration keys; missing keys use the
	 * defaults, present values are validated.
	 */
	public static ProviderConfig from(Map<String, String> values) {
		Objects.requireNonNull(values, "values");
		return new ProviderConfig(
			value(values, KEY_LLM_PROVIDER, DEFAULT_LLM_PROVIDER),
			value(values, KEY_LLM_URL, DEFAULT_LLM_URL),
			value(values, KEY_LLM_API_KEY, DEFAULT_LLM_API_KEY),
			value(values, KEY_LLM_MODEL, DEFAULT_LLM_MODEL),
			value(values, KEY_LLM_REFERER, DEFAULT_LLM_REFERER),
			value(values, KEY_LLM_TITLE, DEFAULT_LLM_TITLE),
			value(values, KEY_SYSTEM_ONE_URL, DEFAULT_SYSTEM_ONE_URL),
			value(values, KEY_SYSTEM_ONE_API_KEY, DEFAULT_SYSTEM_ONE_API_KEY)
		);
	}

	/** Builds the configured LLM preset; a blank API key fails here. */
	public OpenAiCompatibleProvider buildLlmProvider() {
		boolean hasBase = !llmBaseUrl.isBlank();
		return switch (llmProvider) {
			case PROVIDER_OPENAI -> LlmProviders.openAi(
				llmApiKey, hasBase ? llmBaseUrl : LlmProviders.OPENAI_BASE_URL);
			case PROVIDER_OPENROUTER -> LlmProviders.openRouter(
				llmApiKey, hasBase ? llmBaseUrl : LlmProviders.OPENROUTER_BASE_URL, llmReferer, llmTitle);
			case PROVIDER_OPENCODE -> LlmProviders.openCode(
				llmApiKey, hasBase ? llmBaseUrl : LlmProviders.OPENCODE_BASE_URL);
			default -> throw new IllegalArgumentException("Unknown LLM provider: " + llmProvider);
		};
	}

	/** Builds a request for the configured default model. */
	public LlmRequest request(LlmRequest.Message... messages) {
		return LlmRequest.of(llmModel, messages);
	}

	/** Builds the SystemOne provider with the configured URL and key. */
	public SystemOneProvider buildSystemOneProvider() {
		return new GenericProvider(systemOneUrl, systemOneApiKey);
	}

	@Override
	public String toString() {
		return "ProviderConfig[llmProvider=" + llmProvider
			+ ", llmBaseUrl=" + llmBaseUrl
			+ ", llmApiKey=" + mask(llmApiKey)
			+ ", llmModel=" + llmModel
			+ ", llmReferer=" + llmReferer
			+ ", llmTitle=" + llmTitle
			+ ", systemOneUrl=" + systemOneUrl
			+ ", systemOneApiKey=" + mask(systemOneApiKey) + "]";
	}

	private static String value(Map<String, String> values, String key, String fallback) {
		String found = values.get(key);
		return found == null ? fallback : found;
	}

	private static String normalizeProvider(String provider) {
		if (provider == null || provider.isBlank()) {
			throw new IllegalArgumentException(
				"LLM provider must not be blank (expected openai, openrouter or opencode)");
		}
		String normalized = provider.trim().toLowerCase(Locale.ROOT);
		if (!normalized.equals(PROVIDER_OPENAI)
			&& !normalized.equals(PROVIDER_OPENROUTER)
			&& !normalized.equals(PROVIDER_OPENCODE)) {
			throw new IllegalArgumentException(
				"Unknown LLM provider: " + provider + " (expected openai, openrouter or opencode)");
		}
		return normalized;
	}

	private static String optional(String value) {
		return value == null ? "" : value.trim();
	}

	private static String mask(String secret) {
		return secret == null || secret.isBlank() ? "" : "***";
	}
}
