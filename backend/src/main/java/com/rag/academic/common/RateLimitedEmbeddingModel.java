package com.rag.academic.common;

import dev.langchain4j.model.embedding.EmbeddingModel;
import dev.langchain4j.model.embedding.request.EmbeddingRequest;
import dev.langchain4j.model.embedding.response.EmbeddingResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Duration;
import java.util.concurrent.locks.LockSupport;

/**
 * Process-local paced wrapper for a Gemini embedding model.
 * The interval is charged per input item (including items in a batch), which
 * is conservative for free-tier quotas that count embedded contents.
 */
public final class RateLimitedEmbeddingModel implements EmbeddingModel {

    private static final Logger log = LoggerFactory.getLogger(RateLimitedEmbeddingModel.class);

    private final EmbeddingModel delegate;
    private final long intervalNanosPerItem;
    private long nextAllowedNanos;

    public RateLimitedEmbeddingModel(EmbeddingModel delegate, int maxItemsPerMinute) {
        if (maxItemsPerMinute < 1) {
            throw new IllegalArgumentException("maxItemsPerMinute must be at least 1.");
        }
        this.delegate = delegate;
        this.intervalNanosPerItem = Duration.ofMinutes(1).toNanos() / maxItemsPerMinute;
    }

    @Override
    public EmbeddingResponse doEmbed(EmbeddingRequest request) {
        int itemCount = request.inputs() == null ? 1 : Math.max(1, request.inputs().size());
        awaitPermit(itemCount);
        return delegate.doEmbed(request);
    }

    private void awaitPermit(int itemCount) {
        long waitNanos;
        synchronized (this) {
            long now = System.nanoTime();
            long startAt = Math.max(now, nextAllowedNanos);
            long reservationNanos = Math.multiplyExact(intervalNanosPerItem, itemCount);
            nextAllowedNanos = startAt + reservationNanos;
            waitNanos = startAt - now;
        }

        if (waitNanos > 0) {
            log.debug("Embedding quota limiter delaying request by {} ms ({} input items)",
                    Duration.ofNanos(waitNanos).toMillis(), itemCount);
            LockSupport.parkNanos(waitNanos);
            if (Thread.currentThread().isInterrupted()) {
                throw new IllegalStateException("Interrupted while waiting for embedding rate limit.");
            }
        }
    }
}
