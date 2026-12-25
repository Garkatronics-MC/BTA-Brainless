package deus.brainless.llm;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Ready-made presets for services that expose an OpenAI-compatible chat
 * completions API. The model is chosen per request; the base URL can be
 * overridden per preset.
 */
public final class LlmProviders {

	public static final String OPENAI_BASE_URL = "https://api.openai.com/v1";
	public static final String OPENROUTER_BASE_URL = "https://openrouter.ai/api/v1";
	public static final String OPENCODE_BASE_URL = "https://opencode.ai/inference/openai/v1";

	private LlmProviders() {}

	public static OpenAiCompatibleProvider openAi(String apiKey) {
		return openAi(apiKey, OPENAI_BASE_URL);
	}

	public static OpenAiCompatibleProvider openAi(String apiKey, String baseUrl) {
		return new OpenAiCompatibleProvider(baseUrl, apiKey);
	}

	public static OpenAiCompatibleProvider openRouter(String apiKey) {
		return openRouter(apiKey, OPENROUTER_BASE_URL, null, null);
	}

	/**
	 * OpenRouter preset. {@code referer} and {@code title} are optional
	 * attribution headers; blank values are not sent.
	 */
	public static OpenAiCompatibleProvider openRouter(String apiKey, String baseUrl, String referer, String title) {
		Map<String, String> headers = new LinkedHashMap<>();
		if (referer != null && !referer.isBlank()) headers.put("HTTP-Referer", referer);
		if (title != null && !title.isBlank()) headers.put("X-Title", title);
		return new OpenAiCompatibleProvider(baseUrl, apiKey, headers);
	}

	public static OpenAiCompatibleProvider openCode(String apiKey) {
		return openCode(apiKey, OPENCODE_BASE_URL);
	}

	public static OpenAiCompatibleProvider openCode(String apiKey, String baseUrl) {
		return new OpenAiCompatibleProvider(baseUrl, apiKey);
	}
}
