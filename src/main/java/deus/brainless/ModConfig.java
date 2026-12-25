package deus.brainless;

import turniplabs.halplibe.util.TomlConfigHandler;
import turniplabs.halplibe.util.toml.Toml;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Declares the mod configuration file's provider settings once and loads them
 * into a {@link ProviderConfig}. The reusable provider packages receive the
 * resulting values explicitly.
 */
public final class ModConfig {

	private static final List<String> KEYS = List.of(
		ProviderConfig.KEY_LLM_PROVIDER,
		ProviderConfig.KEY_LLM_URL,
		ProviderConfig.KEY_LLM_API_KEY,
		ProviderConfig.KEY_LLM_MODEL,
		ProviderConfig.KEY_LLM_REFERER,
		ProviderConfig.KEY_LLM_TITLE,
		ProviderConfig.KEY_SYSTEM_ONE_URL,
		ProviderConfig.KEY_SYSTEM_ONE_API_KEY
	);

	private ModConfig() {}

	/** Loads the mod config file and returns the typed provider settings. */
	public static ProviderConfig load() {
		TomlConfigHandler handler = Holder.HANDLER;
		Map<String, String> values = new LinkedHashMap<>();
		for (String key : KEYS) {
			values.put(key, handler.getString(key));
		}
		return ProviderConfig.from(values);
	}

	private static Toml defaults() {
		Toml toml = new Toml(Brainless.MOD_ID.toUpperCase(Locale.ROOT));
		toml.addCategory("LLM")
			.addEntry("provider", ProviderConfig.DEFAULT_LLM_PROVIDER)
			.addEntry("url", ProviderConfig.DEFAULT_LLM_URL)
			.addEntry("api_key", ProviderConfig.DEFAULT_LLM_API_KEY)
			.addEntry("model", ProviderConfig.DEFAULT_LLM_MODEL)
			.addEntry("referer", ProviderConfig.DEFAULT_LLM_REFERER)
			.addEntry("title", ProviderConfig.DEFAULT_LLM_TITLE);
		toml.addCategory("SystemOne")
			.addEntry("url", ProviderConfig.DEFAULT_SYSTEM_ONE_URL)
			.addEntry("api_key", ProviderConfig.DEFAULT_SYSTEM_ONE_API_KEY);
		return toml;
	}

	private static final class Holder {
		private static final TomlConfigHandler HANDLER = new TomlConfigHandler(Brainless.MOD_ID, defaults());
	}
}
