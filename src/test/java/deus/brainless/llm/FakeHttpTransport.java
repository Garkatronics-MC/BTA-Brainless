package deus.brainless.llm;

import javax.net.ssl.SSLSession;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpHeaders;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Queue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Flow;

/** Fake transport at the HTTP seam: records requests and returns scripted responses. */
final class FakeHttpTransport implements HttpTransport {

	record Reply(int status, String body, IOException failure) {
		Reply(int status, String body) {
			this(status, body, null);
		}

		static Reply failure(IOException failure) {
			return new Reply(0, "", failure);
		}
	}

	private final Queue<Reply> script = new ConcurrentLinkedQueue<>();
	final List<HttpRequest> requests = new CopyOnWriteArrayList<>();
	final List<String> bodies = new CopyOnWriteArrayList<>();

	FakeHttpTransport reply(int status, String body) {
		script.add(new Reply(status, body));
		return this;
	}

	FakeHttpTransport fail(IOException failure) {
		script.add(Reply.failure(failure));
		return this;
	}

	@Override
	public HttpResponse<String> send(HttpRequest request) throws IOException {
		return respond(request);
	}

	@Override
	public CompletableFuture<HttpResponse<String>> sendAsync(HttpRequest request) {
		try {
			return CompletableFuture.completedFuture(respond(request));
		} catch (IOException e) {
			return CompletableFuture.failedFuture(e);
		}
	}

	private HttpResponse<String> respond(HttpRequest request) throws IOException {
		requests.add(request);
		bodies.add(bodyOf(request));
		Reply reply = script.poll();
		if (reply == null) throw new IllegalStateException("No scripted reply for " + request.uri());
		if (reply.failure() != null) throw reply.failure();
		return new FakeResponse(reply.status(), reply.body(), request);
	}

	int hits() {
		return requests.size();
	}

	HttpRequest lastRequest() {
		return requests.get(requests.size() - 1);
	}

	String lastBody() {
		return bodies.get(bodies.size() - 1);
	}

	String header(HttpRequest request, String name) {
		return request.headers().map().entrySet().stream()
			.filter(e -> e.getKey().equalsIgnoreCase(name))
			.findFirst()
			.map(e -> String.join(",", e.getValue()))
			.orElse(null);
	}

	static String bodyOf(HttpRequest request) {
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		CompletableFuture<Void> done = new CompletableFuture<>();
		HttpRequest.BodyPublisher publisher = request.bodyPublisher().orElseGet(HttpRequest.BodyPublishers::noBody);
		publisher.subscribe(new Flow.Subscriber<>() {
			@Override
			public void onSubscribe(Flow.Subscription subscription) {
				subscription.request(Long.MAX_VALUE);
			}

			@Override
			public void onNext(ByteBuffer item) {
				byte[] bytes = new byte[item.remaining()];
				item.get(bytes);
				out.writeBytes(bytes);
			}

			@Override
			public void onError(Throwable throwable) {
				done.completeExceptionally(throwable);
			}

			@Override
			public void onComplete() {
				done.complete(null);
			}
		});
		done.join();
		return out.toString(StandardCharsets.UTF_8);
	}

	private static final class FakeResponse implements HttpResponse<String> {
		private final int status;
		private final String body;
		private final HttpRequest request;

		FakeResponse(int status, String body, HttpRequest request) {
			this.status = status;
			this.body = body;
			this.request = request;
		}

		@Override public int statusCode() { return status; }
		@Override public HttpRequest request() { return request; }
		@Override public Optional<HttpResponse<String>> previousResponse() { return Optional.empty(); }
		@Override public HttpHeaders headers() {
			return HttpHeaders.of(Map.of("Content-Type", List.of("application/json")), (a, b) -> true);
		}
		@Override public String body() { return body; }
		@Override public Optional<SSLSession> sslSession() { return Optional.empty(); }
		@Override public URI uri() { return request.uri(); }
		@Override public HttpClient.Version version() { return HttpClient.Version.HTTP_1_1; }
	}
}
