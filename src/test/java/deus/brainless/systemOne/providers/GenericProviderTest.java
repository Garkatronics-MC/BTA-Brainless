package deus.brainless.systemOne.providers;

import deus.brainless.systemOne.SystemOne;
import deus.brainless.systemOne.SystemOneException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class GenericProviderTest {

	@Test
	void providerUsesExplicitCredentialsWithoutModConfig() {
		GenericProvider provider = new GenericProvider("http://127.0.0.1:1", "");
		SystemOne.Request request = SystemOne.request("state", "model");

		SystemOneException error = assertThrows(SystemOneException.class, () -> provider.send(request));
		assertTrue(error.getMessage().contains("Missing API key"));
	}
}
