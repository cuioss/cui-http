/*
 * Copyright © 2025-present CUI-OpenSource-Software (info@cuioss.de)
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package de.cuioss.http.client.adapter;

import de.cuioss.http.client.converter.HttpRequestConverter;
import de.cuioss.http.client.result.HttpResult;
import org.jspecify.annotations.Nullable;

import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Counts the GET calls that reach another adapter, which it passes every call on to, and tells when
 * the first of them has been dealt with. It shows both for a retrying adapter in front of it.
 */
final class CountingAdapter implements HttpAdapter<String> {

    private final HttpAdapter<String> delegate;

    private final AtomicInteger attempts = new AtomicInteger();

    /** Released when everything that follows on the outcome of the first GET has run. */
    private final CountDownLatch outcomeHandled = new CountDownLatch(1);

    CountingAdapter(HttpAdapter<String> delegate) {
        this.delegate = delegate;
    }

    int attempts() {
        return attempts.get();
    }

    /**
     * Waits until the retrying adapter in front has dealt with the outcome of the first GET. After
     * a failure that is retried its pause has begun then. The record about the retry does not show
     * that, as it is written before the pause is scheduled, and neither does the server, which
     * counts a request before it answers.
     * <p>
     * To be called by the thread that started the GET, once the retrying adapter has returned.
     */
    void awaitOutcomeHandled() throws InterruptedException {
        assertTrue(outcomeHandled.await(10, TimeUnit.SECONDS), "the first attempt has an outcome");
    }

    @Override
    public CompletableFuture<HttpResult<String>> get(Map<String, String> additionalHeaders) {
        attempts.incrementAndGet();
        CompletableFuture<HttpResult<String>> call = delegate.get(additionalHeaders);
        // Completed here and not by the delegate: a completion runs the stages that depend on it
        // before it returns, or the thread that adds such a stage runs it.
        CompletableFuture<HttpResult<String>> passedOn = new CompletableFuture<>();
        passedOn.whenComplete((ignoredResult, ignoredFailure) -> call.cancel(true));
        call.whenComplete((result, failure) -> {
            if (failure == null) {
                passedOn.complete(result);
            } else {
                passedOn.completeExceptionally(failure);
            }
            outcomeHandled.countDown();
        });
        return passedOn;
    }

    @Override
    public CompletableFuture<HttpResult<String>> head(Map<String, String> additionalHeaders) {
        return delegate.head(additionalHeaders);
    }

    @Override
    public CompletableFuture<HttpResult<String>> options(Map<String, String> additionalHeaders) {
        return delegate.options(additionalHeaders);
    }

    @Override
    public CompletableFuture<HttpResult<String>> delete(Map<String, String> additionalHeaders) {
        return delegate.delete(additionalHeaders);
    }

    @Override
    public CompletableFuture<HttpResult<String>> post(@Nullable String requestBody,
            Map<String, String> additionalHeaders) {
        return delegate.post(requestBody, additionalHeaders);
    }

    @Override
    public CompletableFuture<HttpResult<String>> put(@Nullable String requestBody,
            Map<String, String> additionalHeaders) {
        return delegate.put(requestBody, additionalHeaders);
    }

    @Override
    public CompletableFuture<HttpResult<String>> patch(@Nullable String requestBody,
            Map<String, String> additionalHeaders) {
        return delegate.patch(requestBody, additionalHeaders);
    }

    @Override
    public CompletableFuture<HttpResult<String>> delete(@Nullable String requestBody,
            Map<String, String> additionalHeaders) {
        return delegate.delete(requestBody, additionalHeaders);
    }

    @Override
    public <R> CompletableFuture<HttpResult<String>> post(HttpRequestConverter<R> requestConverter,
            @Nullable R requestBody, Map<String, String> additionalHeaders) {
        return delegate.post(requestConverter, requestBody, additionalHeaders);
    }

    @Override
    public <R> CompletableFuture<HttpResult<String>> put(HttpRequestConverter<R> requestConverter,
            @Nullable R requestBody, Map<String, String> additionalHeaders) {
        return delegate.put(requestConverter, requestBody, additionalHeaders);
    }

    @Override
    public <R> CompletableFuture<HttpResult<String>> patch(HttpRequestConverter<R> requestConverter,
            @Nullable R requestBody, Map<String, String> additionalHeaders) {
        return delegate.patch(requestConverter, requestBody, additionalHeaders);
    }

    @Override
    public <R> CompletableFuture<HttpResult<String>> delete(HttpRequestConverter<R> requestConverter,
            @Nullable R requestBody, Map<String, String> additionalHeaders) {
        return delegate.delete(requestConverter, requestBody, additionalHeaders);
    }
}
