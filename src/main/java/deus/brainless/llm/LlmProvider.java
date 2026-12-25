package deus.brainless.llm;

import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.ForkJoinPool;

/** A chat-completion provider: one synchronous call and a non-blocking counterpart. */
public interface LlmProvider {

	LlmResponse complete(LlmRequest request);

	default CompletableFuture<LlmResponse> completeAsync(LlmRequest request) {
		return completeAsync(request, ForkJoinPool.commonPool());
	}

	default CompletableFuture<LlmResponse> completeAsync(LlmRequest request, Executor executor) {
		Objects.requireNonNull(request, "request");
		Objects.requireNonNull(executor, "executor");
		return CompletableFuture.supplyAsync(() -> complete(request), executor);
	}
}
