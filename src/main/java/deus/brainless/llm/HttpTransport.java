package deus.brainless.llm;

import java.io.IOException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;

/** Thin seam over the JDK HTTP client so tests can fake transport responses. */
interface HttpTransport {

	HttpResponse<String> send(HttpRequest request) throws IOException, InterruptedException;

	CompletableFuture<HttpResponse<String>> sendAsync(HttpRequest request);

	static HttpTransport jdk(HttpClient client) {
		Objects.requireNonNull(client, "client");
		return new HttpTransport() {
			@Override
			public HttpResponse<String> send(HttpRequest request) throws IOException, InterruptedException {
				return client.send(request, HttpResponse.BodyHandlers.ofString());
			}

			@Override
			public CompletableFuture<HttpResponse<String>> sendAsync(HttpRequest request) {
				return client.sendAsync(request, HttpResponse.BodyHandlers.ofString());
			}
		};
	}
}
