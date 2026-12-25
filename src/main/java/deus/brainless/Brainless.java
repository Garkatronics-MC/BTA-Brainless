package deus.brainless;

import net.fabricmc.api.ModInitializer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import turniplabs.halplibe.HalpLibe;

public class Brainless implements ModInitializer {
	public static final String MOD_ID = HalpLibe.registerMod("brainless", true);
	public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);
	public static ProviderConfig CONFIG = ProviderConfig.defaults();

	@Override
	public void onInitialize() {
		CONFIG = ModConfig.load();
		LOGGER.info("Brainless initialized.");
	}
}
