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
import de.cuioss.http.client.result.HttpErrorCategory;
import de.cuioss.http.client.result.HttpResult;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import javax.net.ssl.SSLHandshakeException;
import java.io.IOException;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Tests for {@link ResilientHttpAdapter}.
 */
@Timeout(60)
class ResilientHttpAdapterTest {

    /**
     * Test retry on NETWORK_ERROR.
     */
    @Test
    void retryOnNetworkError() {
        AtomicInteger attemptCount = new AtomicInteger(0);

        // Mock adapter that fails twice with NETWORK_ERROR, then succeeds
        HttpAdapter<String> mockAdapter = new MockAdapter<>(attemptCount, 2,
                HttpResult.failure("Network timeout", null, HttpErrorCategory.NETWORK_ERROR),
                HttpResult.success("Success after retry", null, 200));

        RetryConfig config = RetryConfig.builder()
                .maxAttempts(3)
                .initialDelay(Duration.ofMillis(10))
                .multiplier(2.0)
                .build();

        HttpAdapter<String> resilient = ResilientHttpAdapter.wrap(mockAdapter, config);

        HttpResult<String> result = resilient.getBlocking();

        // Should succeed on third attempt
        assertTrue(result.isSuccess());
        assertEquals("Success after retry", result.getContent().orElse(null));
        assertEquals(3, attemptCount.get());
    }

    /**
     * Test retry on SERVER_ERROR (5xx).
     */
    @Test
    void retryOnServerError() {
        AtomicInteger attemptCount = new AtomicInteger(0);

        // Mock adapter that fails once with SERVER_ERROR, then succeeds
        HttpAdapter<String> mockAdapter = new MockAdapter<>(attemptCount, 1,
                HttpResult.failure("Server error 503", null, HttpErrorCategory.SERVER_ERROR),
                HttpResult.success("Success after retry", null, 200));

        RetryConfig config = RetryConfig.builder()
                .maxAttempts(2)
                .initialDelay(Duration.ofMillis(10))
                .build();

        HttpAdapter<String> resilient = ResilientHttpAdapter.wrap(mockAdapter, config);

        HttpResult<String> result = resilient.getBlocking();

        // Should succeed on second attempt
        assertTrue(result.isSuccess());
        assertEquals("Success after retry", result.getContent().orElse(null));
        assertEquals(2, attemptCount.get());
    }

    /**
     * Test no retry on CLIENT_ERROR (4xx).
     */
    @Test
    void noRetryOnClientError() {
        AtomicInteger attemptCount = new AtomicInteger(0);

        // Mock adapter that fails with CLIENT_ERROR (should NOT retry)
        HttpAdapter<String> mockAdapter = new MockAdapter<>(attemptCount, 1,
                HttpResult.failure("Not found 404", null, HttpErrorCategory.CLIENT_ERROR),
                HttpResult.success("Should not reach", null, 200));

        RetryConfig config = RetryConfig.builder()
                .maxAttempts(3)
                .initialDelay(Duration.ofMillis(10))
                .build();

        HttpAdapter<String> resilient = ResilientHttpAdapter.wrap(mockAdapter, config);

        HttpResult<String> result = resilient.getBlocking();

        // Should NOT retry CLIENT_ERROR
        assertFalse(result.isSuccess());
        assertEquals(HttpErrorCategory.CLIENT_ERROR, result.getErrorCategory().orElse(null));
        assertEquals(1, attemptCount.get());
    }

    /**
     * Test max attempts respected.
     */
    @Test
    void maxAttemptsRespected() {
        AtomicInteger attemptCount = new AtomicInteger(0);

        // Mock adapter that always fails with NETWORK_ERROR
        HttpAdapter<String> mockAdapter = new MockAdapter<>(attemptCount, 10,
                HttpResult.failure("Network error", null, HttpErrorCategory.NETWORK_ERROR),
                null); // Never succeeds

        RetryConfig config = RetryConfig.builder()
                .maxAttempts(3)
                .initialDelay(Duration.ofMillis(10))
                .build();

        HttpAdapter<String> resilient = ResilientHttpAdapter.wrap(mockAdapter, config);

        HttpResult<String> result = resilient.getBlocking();

        // Should try exactly 3 times
        assertFalse(result.isSuccess());
        assertEquals(3, attemptCount.get());
    }

    /**
     * Test idempotentOnly=true skips POST retry.
     */
    @Test
    void idempotentOnlySkipsPost() {
        AtomicInteger attemptCount = new AtomicInteger(0);

        // Mock adapter that fails with NETWORK_ERROR
        HttpAdapter<String> mockAdapter = new MockAdapter<>(attemptCount, 1,
                HttpResult.failure("Network error", null, HttpErrorCategory.NETWORK_ERROR),
                HttpResult.success("Should not reach", null, 200));

        RetryConfig config = RetryConfig.builder()
                .maxAttempts(3)
                .initialDelay(Duration.ofMillis(10))
                .idempotentOnly(true) // Default, POST should NOT be retried
                .build();

        HttpAdapter<String> resilient = ResilientHttpAdapter.wrap(mockAdapter, config);

        HttpResult<String> result = resilient.postBlocking("request body");

        // POST should NOT be retried (non-idempotent)
        assertFalse(result.isSuccess());
        assertEquals(1, attemptCount.get());
    }

    /**
     * Test idempotentOnly=true skips PATCH retry.
     */
    @Test
    void idempotentOnlySkipsPatch() {
        AtomicInteger attemptCount = new AtomicInteger(0);

        // Mock adapter that fails with NETWORK_ERROR
        HttpAdapter<String> mockAdapter = new MockAdapter<>(attemptCount, 1,
                HttpResult.failure("Network error", null, HttpErrorCategory.NETWORK_ERROR),
                HttpResult.success("Should not reach", null, 200));

        RetryConfig config = RetryConfig.builder()
                .maxAttempts(3)
                .initialDelay(Duration.ofMillis(10))
                .idempotentOnly(true)
                .build();

        HttpAdapter<String> resilient = ResilientHttpAdapter.wrap(mockAdapter, config);

        HttpResult<String> result = resilient.patchBlocking("request body");

        // PATCH should NOT be retried (non-idempotent)
        assertFalse(result.isSuccess());
        assertEquals(1, attemptCount.get());
    }

    /**
     * Test idempotentOnly=false retries POST.
     */
    @Test
    void idempotentOnlyFalseRetriesPost() {
        AtomicInteger attemptCount = new AtomicInteger(0);

        // Mock adapter that fails once, then succeeds
        HttpAdapter<String> mockAdapter = new MockAdapter<>(attemptCount, 1,
                HttpResult.failure("Network error", null, HttpErrorCategory.NETWORK_ERROR),
                HttpResult.success("Success after retry", null, 200));

        RetryConfig config = RetryConfig.builder()
                .maxAttempts(3)
                .initialDelay(Duration.ofMillis(10))
                .idempotentOnly(false) // Explicitly enable POST retry
                .build();

        HttpAdapter<String> resilient = ResilientHttpAdapter.wrap(mockAdapter, config);

        HttpResult<String> result = resilient.postBlocking("request body");

        // POST SHOULD be retried when idempotentOnly=false
        assertTrue(result.isSuccess());
        assertEquals(2, attemptCount.get());
    }

    /**
     * Test idempotentOnly=false retries PATCH.
     */
    @Test
    void idempotentOnlyFalseRetriesPatch() {
        AtomicInteger attemptCount = new AtomicInteger(0);

        // Mock adapter that fails once, then succeeds
        HttpAdapter<String> mockAdapter = new MockAdapter<>(attemptCount, 1,
                HttpResult.failure("Network error", null, HttpErrorCategory.NETWORK_ERROR),
                HttpResult.success("Success after retry", null, 200));

        RetryConfig config = RetryConfig.builder()
                .maxAttempts(3)
                .initialDelay(Duration.ofMillis(10))
                .idempotentOnly(false)
                .build();

        HttpAdapter<String> resilient = ResilientHttpAdapter.wrap(mockAdapter, config);

        HttpResult<String> result = resilient.patchBlocking("request body");

        // PATCH SHOULD be retried when idempotentOnly=false
        assertTrue(result.isSuccess());
        assertEquals(2, attemptCount.get());
    }

    /**
     * Test that the configured retry delay is actually applied between attempts.
     *
     * <p>The retry itself is asserted through the attempt count, which is independent of
     * wall-clock timing. The elapsed-time check is a lower bound only: a monotonic clock cannot
     * under-report a real sleep, so a 50 ms configured delay can never elapse in under 40 ms.
     * An upper bound would be a flaky assertion on a shared CI machine and is deliberately
     * absent.</p>
     */
    @Test
    void appliesConfiguredRetryDelay() {
        AtomicInteger attemptCount = new AtomicInteger(0);

        // Mock adapter that fails once with NETWORK_ERROR
        HttpAdapter<String> mockAdapter = new MockAdapter<>(attemptCount, 1,
                HttpResult.failure("Network error", null, HttpErrorCategory.NETWORK_ERROR),
                HttpResult.success("Success", null, 200));

        RetryConfig config = RetryConfig.builder()
                .maxAttempts(2)
                .initialDelay(Duration.ofMillis(50)) // 50ms delay
                .build();

        HttpAdapter<String> resilient = ResilientHttpAdapter.wrap(mockAdapter, config);

        // System.nanoTime is monotonic: unlike System.currentTimeMillis it cannot be moved
        // backwards by an NTP adjustment mid-test, which would make the lower bound below fail
        // even though the delay was genuinely applied.
        long startNanos = System.nanoTime();
        HttpResult<String> result = resilient.getBlocking();
        long elapsedMillis = Duration.ofNanos(System.nanoTime() - startNanos).toMillis();

        // Should succeed after delay
        assertTrue(result.isSuccess());
        // The retry actually happened - time-independent observable
        assertEquals(2, attemptCount.get(), "Expected exactly one retry after the initial failure");
        // Should take at least 40ms due to delay (allowing for CI timing variations)
        assertTrue(elapsedMillis >= 40, "Expected delay of at least 40ms, but took " + elapsedMillis + "ms");
    }

    /**
     * Test success on first attempt (no retry).
     */
    @Test
    void successOnFirstAttempt() {
        AtomicInteger attemptCount = new AtomicInteger(0);

        // Mock adapter that succeeds immediately
        HttpAdapter<String> mockAdapter = new MockAdapter<>(attemptCount, 0,
                null,
                HttpResult.success("Success", null, 200));

        HttpAdapter<String> resilient = ResilientHttpAdapter.wrap(mockAdapter);

        HttpResult<String> result = resilient.getBlocking();

        // Should succeed on first attempt
        assertTrue(result.isSuccess());
        assertEquals("Success", result.getContent().orElse(null));
        assertEquals(1, attemptCount.get());
    }

    /**
     * Test success on retry attempt.
     */
    @Test
    void successOnRetryAttempt() {
        AtomicInteger attemptCount = new AtomicInteger(0);

        // Mock adapter that fails twice, succeeds on third
        HttpAdapter<String> mockAdapter = new MockAdapter<>(attemptCount, 2,
                HttpResult.failure("Network error", null, HttpErrorCategory.NETWORK_ERROR),
                HttpResult.success("Success on retry", null, 200));

        RetryConfig config = RetryConfig.builder()
                .maxAttempts(5)
                .initialDelay(Duration.ofMillis(10))
                .build();

        HttpAdapter<String> resilient = ResilientHttpAdapter.wrap(mockAdapter, config);

        HttpResult<String> result = resilient.getBlocking();

        // Should succeed on third attempt
        assertTrue(result.isSuccess());
        assertEquals("Success on retry", result.getContent().orElse(null));
        assertEquals(3, attemptCount.get());
    }

    /**
     * Test no retry on INVALID_CONTENT error.
     */
    @Test
    void noRetryOnInvalidContent() {
        AtomicInteger attemptCount = new AtomicInteger(0);

        // Mock adapter that fails with INVALID_CONTENT (non-retryable)
        HttpAdapter<String> mockAdapter = new MockAdapter<>(attemptCount, 1,
                HttpResult.failure("Invalid JSON", null, HttpErrorCategory.INVALID_CONTENT),
                null);

        HttpAdapter<String> resilient = ResilientHttpAdapter.wrap(mockAdapter);

        HttpResult<String> result = resilient.getBlocking();

        // Should NOT retry INVALID_CONTENT
        assertFalse(result.isSuccess());
        assertEquals(HttpErrorCategory.INVALID_CONTENT, result.getErrorCategory().orElse(null));
        assertEquals(1, attemptCount.get());
    }

    /**
     * Test no retry on CONFIGURATION_ERROR.
     */
    @Test
    void noRetryOnConfigurationError() {
        AtomicInteger attemptCount = new AtomicInteger(0);

        // Mock adapter that fails with CONFIGURATION_ERROR (non-retryable)
        HttpAdapter<String> mockAdapter = new MockAdapter<>(attemptCount, 1,
                HttpResult.failure("Invalid URL", null, HttpErrorCategory.CONFIGURATION_ERROR),
                null);

        HttpAdapter<String> resilient = ResilientHttpAdapter.wrap(mockAdapter);

        HttpResult<String> result = resilient.getBlocking();

        // Should NOT retry CONFIGURATION_ERROR
        assertFalse(result.isSuccess());
        assertEquals(HttpErrorCategory.CONFIGURATION_ERROR, result.getErrorCategory().orElse(null));
        assertEquals(1, attemptCount.get());
    }

    /**
     * Test wrap factory method with defaults.
     */
    @Test
    void wrapFactoryWithDefaults() {
        HttpAdapter<String> mockAdapter = new MockAdapter<>(new AtomicInteger(0), 0,
                null, HttpResult.success("Success", null, 200));

        HttpAdapter<String> resilient = ResilientHttpAdapter.wrap(mockAdapter);

        assertNotNull(resilient);
        assertInstanceOf(ResilientHttpAdapter.class, resilient);
    }

    /**
     * Test wrap factory method with custom config.
     */
    @Test
    void wrapFactoryWithCustomConfig() {
        RetryConfig config = RetryConfig.builder()
                .maxAttempts(2)
                .build();

        HttpAdapter<String> mockAdapter = new MockAdapter<>(new AtomicInteger(0), 0,
                null, HttpResult.success("Success", null, 200));

        HttpAdapter<String> resilient = ResilientHttpAdapter.wrap(mockAdapter, config);

        assertNotNull(resilient);
        assertInstanceOf(ResilientHttpAdapter.class, resilient);
    }

    /**
     * Test constructor validation (null delegate).
     */
    @Test
    void constructorNullDelegate() {
        RetryConfig config = RetryConfig.defaults();

        assertThrows(NullPointerException.class, () -> {
            new ResilientHttpAdapter<>(null, config);
        });
    }

    /**
     * Test constructor validation (null config).
     */
    @Test
    void constructorNullConfig() {
        HttpAdapter<String> mockAdapter = new MockAdapter<>(new AtomicInteger(0), 0,
                null, HttpResult.success("Success", null, 200));

        assertThrows(NullPointerException.class, () -> {
            new ResilientHttpAdapter<>(mockAdapter, null);
        });
    }

    /**
     * Test idempotent methods are retried by default (GET, PUT, DELETE, HEAD, OPTIONS).
     */
    @Test
    void idempotentMethodsRetriedByDefault() {
        // Test GET
        AtomicInteger getAttempts = new AtomicInteger(0);
        HttpAdapter<String> getMock = new MockAdapter<>(getAttempts, 1,
                HttpResult.failure("Network error", null, HttpErrorCategory.NETWORK_ERROR),
                HttpResult.success("Success", null, 200));
        HttpAdapter<String> getResilient = ResilientHttpAdapter.wrap(getMock);
        assertTrue(getResilient.getBlocking().isSuccess());
        assertEquals(2, getAttempts.get());

        // Test PUT
        AtomicInteger putAttempts = new AtomicInteger(0);
        HttpAdapter<String> putMock = new MockAdapter<>(putAttempts, 1,
                HttpResult.failure("Network error", null, HttpErrorCategory.NETWORK_ERROR),
                HttpResult.success("Success", null, 200));
        HttpAdapter<String> putResilient = ResilientHttpAdapter.wrap(putMock);
        assertTrue(putResilient.putBlocking("body").isSuccess());
        assertEquals(2, putAttempts.get());

        // Test DELETE
        AtomicInteger deleteAttempts = new AtomicInteger(0);
        HttpAdapter<String> deleteMock = new MockAdapter<>(deleteAttempts, 1,
                HttpResult.failure("Network error", null, HttpErrorCategory.NETWORK_ERROR),
                HttpResult.success("Success", null, 200));
        HttpAdapter<String> deleteResilient = ResilientHttpAdapter.wrap(deleteMock);
        assertTrue(deleteResilient.deleteBlocking().isSuccess());
        assertEquals(2, deleteAttempts.get());

        // Test HEAD
        AtomicInteger headAttempts = new AtomicInteger(0);
        HttpAdapter<String> headMock = new MockAdapter<>(headAttempts, 1,
                HttpResult.failure("Network error", null, HttpErrorCategory.NETWORK_ERROR),
                HttpResult.success("Success", null, 200));
        HttpAdapter<String> headResilient = ResilientHttpAdapter.wrap(headMock);
        assertTrue(headResilient.headBlocking().isSuccess());
        assertEquals(2, headAttempts.get());

        // Test OPTIONS
        AtomicInteger optionsAttempts = new AtomicInteger(0);
        HttpAdapter<String> optionsMock = new MockAdapter<>(optionsAttempts, 1,
                HttpResult.failure("Network error", null, HttpErrorCategory.NETWORK_ERROR),
                HttpResult.success("Success", null, 200));
        HttpAdapter<String> optionsResilient = ResilientHttpAdapter.wrap(optionsMock);
        assertTrue(optionsResilient.optionsBlocking().isSuccess());
        assertEquals(2, optionsAttempts.get());
    }

    /**
     * Test that an exceptionally-completed future whose cause is transient (IOException ->
     * NETWORK_ERROR) is retried, then succeeds.
     */
    @Test
    void retryOnExceptionallyCompletedNetworkFailure() {
        AtomicInteger attemptCount = new AtomicInteger(0);

        // First attempt completes exceptionally with an IOException; second attempt succeeds.
        HttpAdapter<String> mockAdapter = MockAdapter.exceptional(attemptCount, 1,
                new IOException("connection reset"),
                HttpResult.success("Recovered", null, 200));

        RetryConfig config = RetryConfig.builder()
                .maxAttempts(3)
                .initialDelay(Duration.ofMillis(10))
                .build();

        HttpAdapter<String> resilient = ResilientHttpAdapter.wrap(mockAdapter, config);

        HttpResult<String> result = resilient.getBlocking();

        assertTrue(result.isSuccess());
        assertEquals("Recovered", result.getContent().orElse(null));
        assertEquals(2, attemptCount.get());
    }

    /**
     * Test that an exceptionally-completed future whose cause is a non-retryable programming error
     * (IllegalArgumentException -> CONFIGURATION_ERROR) is not retried and is re-propagated rather
     * than swallowed into a null result.
     */
    @Test
    void noRetryOnExceptionallyCompletedNonRetryableFailure() {
        AtomicInteger attemptCount = new AtomicInteger(0);

        // Always completes exceptionally with a non-retryable cause.
        HttpAdapter<String> mockAdapter = MockAdapter.exceptional(attemptCount, 5,
                new IllegalArgumentException("bad request construction"),
                HttpResult.success("Should not reach", null, 200));

        RetryConfig config = RetryConfig.builder()
                .maxAttempts(3)
                .initialDelay(Duration.ofMillis(10))
                .build();

        HttpAdapter<String> resilient = ResilientHttpAdapter.wrap(mockAdapter, config);

        CompletionException thrown = assertThrows(CompletionException.class, resilient::getBlocking);

        // The original cause is preserved (re-propagated, not swallowed into a null outcome).
        Throwable cause = thrown;
        while (cause.getCause() != null && !(cause instanceof IllegalArgumentException)) {
            cause = cause.getCause();
        }
        assertInstanceOf(IllegalArgumentException.class, cause);
        // Non-retryable: exactly one attempt, no retries.
        assertEquals(1, attemptCount.get());
    }

    /**
     * A TLS handshake failure is an {@code IOException} by inheritance, so the retry chain would
     * treat it as a transient network error unless the classifier carves it out. Retrying it only
     * multiplies the handshake cost against a trust problem that will not resolve, so the adapter
     * must stop after exactly one attempt and report a non-retryable {@code CONFIGURATION_ERROR}.
     * <p>
     * The handshake failure is injected at the delegate rather than provoked against a real TLS
     * server because injection is the only deterministic way to pin the consequence under test. A
     * real server would have to be coaxed into failing the handshake on demand, and the attempt
     * count — the assertion that actually carries this test — would then depend on retry-worthy
     * transport timing rather than on the classifier. What reaches the adapter is the same
     * {@code SSLHandshakeException} either way, so injecting it loses no fidelity at this seam.
     */
    @Test
    void handshakeFailureIsNotRetried() {
        AtomicInteger attemptCount = new AtomicInteger(0);
        HttpAdapter<String> mockAdapter = MockAdapter.exceptional(attemptCount, 5,
                new SSLHandshakeException("PKIX path building failed"),
                HttpResult.success("Should not reach", null, 200));

        RetryConfig config = RetryConfig.builder()
                .maxAttempts(5)
                .initialDelay(Duration.ofMillis(10))
                .build();

        HttpAdapter<String> resilient = ResilientHttpAdapter.wrap(mockAdapter, config);

        CompletionException thrown = assertThrows(CompletionException.class, resilient::getBlocking);

        assertAll("A handshake failure is a configuration problem, not a transient one",
                () -> assertInstanceOf(SSLHandshakeException.class, thrown.getCause(),
                        "The original failure is re-propagated, not swallowed"),
                () -> assertEquals(HttpErrorCategory.CONFIGURATION_ERROR,
                        HttpErrorCategory.fromException(thrown),
                        "The chain classified it as non-retryable"),
                () -> assertEquals(1, attemptCount.get(), "Exactly one attempt, no retries"));
    }

    /**
     * Cancelling the returned future must reach the request underneath it. A retry chain built from
     * derived stages would swallow the cancellation, leaving the delegate call running with nobody
     * waiting for it.
     */
    @Test
    void cancellingReturnedFutureCancelsInFlightDelegateCall() {
        AtomicInteger attemptCount = new AtomicInteger(0);
        AtomicReference<CompletableFuture<HttpResult<String>>> inFlight = new AtomicReference<>();
        HttpAdapter<String> resilient = ResilientHttpAdapter.wrap(
                MockAdapter.pending(attemptCount, inFlight), RetryConfig.defaults());

        CompletableFuture<HttpResult<String>> controller = resilient.get();
        CompletableFuture<HttpResult<String>> delegateCall = inFlight.get();

        assertAll("The delegate call is in flight before cancellation",
                () -> assertEquals(1, attemptCount.get()),
                () -> assertFalse(delegateCall.isDone()));

        assertTrue(controller.cancel(true), "The returned future must be cancellable");

        assertAll("Cancellation propagates to the in-flight call",
                () -> assertTrue(delegateCall.isCancelled(), "Delegate call is cancelled"),
                () -> assertEquals(1, attemptCount.get(), "No further attempt is started"));
    }

    /**
     * Cancelling while the chain is waiting out its backoff must abandon the scheduled attempt, not
     * merely detach the caller from a chain that keeps retrying in the background.
     */
    @Test
    void cancellingDuringBackoffPreventsFurtherAttempts() throws Exception {
        AtomicInteger attemptCount = new AtomicInteger(0);
        HttpAdapter<String> alwaysFailing = new MockAdapter<>(attemptCount, Integer.MAX_VALUE,
                HttpResult.failure("Network timeout", null, HttpErrorCategory.NETWORK_ERROR),
                HttpResult.success("Should not reach", null, 200));
        // Long enough for the cancellation to come inside it on a slow machine as well.
        Duration pause = Duration.ofSeconds(3);
        RetryConfig.Builder retry = RetryConfig.builder().initialDelay(pause).multiplier(1.0).jitter(0.0);

        CompletableFuture<HttpResult<String>> controller =
                ResilientHttpAdapter.wrap(alwaysFailing, retry.maxAttempts(5).build()).get();

        assertEquals(1, attemptCount.get(),
                "The first attempt completes synchronously, leaving the chain in backoff");
        assertTrue(controller.cancel(true), "The returned future must be cancellable during backoff");

        // A chain that starts now and pauses longer retries after the cancelled one would have.
        // When it has ended, a retry that was not abandoned is due as well.
        HttpResult<String> later = ResilientHttpAdapter.wrap(alwaysFailing,
                retry.initialDelay(pause.plusMillis(250)).maxAttempts(2).build()).get()
                .get(pause.toSeconds() + 10, TimeUnit.SECONDS);
        assertFalse(later.isSuccess(), "The later chain has used up its attempts");
        DueAttempts.awaitMade();
        assertEquals(3, attemptCount.get(), "One attempt of the cancelled chain and two of the later one");
    }

    /**
     * A {@code *Blocking()} call must be interruptible: {@code join()} would neither observe nor
     * restore the interrupt flag and would leave the request running after the caller gave up.
     */
    @Test
    void blockingCallOnInterruptedThreadRestoresFlagAndCancelsRequest() {
        AtomicInteger attemptCount = new AtomicInteger(0);
        AtomicReference<CompletableFuture<HttpResult<String>>> inFlight = new AtomicReference<>();
        HttpAdapter<String> resilient = ResilientHttpAdapter.wrap(
                MockAdapter.pending(attemptCount, inFlight), RetryConfig.defaults());

        try {
            Thread.currentThread().interrupt();

            CompletionException thrown = assertThrows(CompletionException.class, resilient::getBlocking);

            assertAll("Interruption is reported, the flag restored, and the request abandoned",
                    () -> assertInstanceOf(InterruptedException.class, thrown.getCause(),
                            "Interruption surfaces as the cause rather than being swallowed"),
                    () -> assertTrue(Thread.currentThread().isInterrupted(),
                            "The interrupt flag is restored for the caller"),
                    () -> assertTrue(inFlight.get().isCancelled(),
                            "Giving up on the wait cancels the in-flight request"));
        } finally {
            // Clear the flag so it cannot leak into sibling tests on this thread.
            Thread.interrupted();
        }
    }

    /**
     * A {@code 5xx} that never clears must consume exactly the configured attempt budget and then
     * surface the server failure itself — not a synthetic "retries exhausted" error that loses the
     * status class the caller needs in order to decide what to do next.
     */
    @Test
    void serverErrorExhaustsTheAttemptBudgetAndPreservesTheFailure() {
        AtomicInteger attemptCount = new AtomicInteger(0);
        HttpAdapter<String> alwaysUnavailable = new MockAdapter<>(attemptCount, Integer.MAX_VALUE,
                HttpResult.failureWithFallback("HTTP 503: GET", null, null,
                        HttpErrorCategory.SERVER_ERROR, null, 503),
                HttpResult.success("Should not reach", null, 200));

        RetryConfig config = RetryConfig.builder()
                .maxAttempts(4)
                .initialDelay(Duration.ofMillis(10))
                .multiplier(1.0)
                .jitter(0.0)
                .build();

        HttpResult<String> result = ResilientHttpAdapter.wrap(alwaysUnavailable, config).getBlocking();

        assertAll("A persistent 5xx exhausts the budget and reports itself",
                () -> assertFalse(result.isSuccess(), "The exhausted chain is a failure"),
                () -> assertEquals(4, attemptCount.get(),
                        "Exactly maxAttempts attempts are made - no more, and no fewer"),
                () -> assertEquals(HttpErrorCategory.SERVER_ERROR, result.getErrorCategory().orElse(null),
                        "The server's own classification survives exhaustion"),
                () -> assertEquals(503, result.getHttpStatus().orElse(null),
                        "The observed status survives exhaustion"),
                () -> assertTrue(result.isRetryable(),
                        "The category stays retryable - the budget ran out, the condition did not change"));
    }

    /**
     * A request timeout is the canonical transient failure, so it is retried; and when every attempt
     * times out the original {@link HttpTimeoutException} is what reaches the caller, rather than a
     * wrapper that hides which failure actually occurred.
     */
    @Test
    void timeoutIsRetriedAndTheTimeoutSurvivesExhaustion() {
        AtomicInteger attemptCount = new AtomicInteger(0);
        HttpAdapter<String> alwaysTimingOut = MockAdapter.exceptional(attemptCount, Integer.MAX_VALUE,
                new HttpTimeoutException("request timed out"),
                HttpResult.success("Should not reach", null, 200));

        RetryConfig config = RetryConfig.builder()
                .maxAttempts(3)
                .initialDelay(Duration.ofMillis(10))
                .multiplier(1.0)
                .jitter(0.0)
                .build();

        CompletionException thrown = assertThrows(CompletionException.class,
                ResilientHttpAdapter.wrap(alwaysTimingOut, config)::getBlocking);

        assertAll("A timeout is transient: retried, then reported as itself",
                () -> assertInstanceOf(HttpTimeoutException.class, thrown.getCause(),
                        "The timeout is re-propagated, not swallowed"),
                () -> assertEquals(HttpErrorCategory.NETWORK_ERROR, HttpErrorCategory.fromException(thrown),
                        "A timeout classifies as a retryable network error"),
                () -> assertEquals(3, attemptCount.get(),
                        "Every attempt in the budget is spent before giving up"));
    }

    /**
     * An unparseable response body is a property of what the server sent, not of the connection:
     * retrying would re-fetch the same malformed representation. The adapter must stop after one
     * attempt and preserve {@code INVALID_CONTENT} along with the status the response carried.
     */
    @Test
    void malformedResponseIsNotRetried() {
        AtomicInteger attemptCount = new AtomicInteger(0);
        HttpAdapter<String> malformed = new MockAdapter<>(attemptCount, Integer.MAX_VALUE,
                HttpResult.failureWithFallback("Failed to convert response body (HTTP 200)", null, null,
                        HttpErrorCategory.INVALID_CONTENT, "\"etag-malformed\"", 200),
                HttpResult.success("Should not reach", null, 200));

        RetryConfig config = RetryConfig.builder()
                .maxAttempts(5)
                .initialDelay(Duration.ofMillis(10))
                .build();

        HttpResult<String> result = ResilientHttpAdapter.wrap(malformed, config).getBlocking();

        assertAll("A malformed body is not a transient condition",
                () -> assertFalse(result.isSuccess(), "The conversion failure is a failure"),
                () -> assertEquals(1, attemptCount.get(), "Exactly one attempt, no retries"),
                () -> assertEquals(HttpErrorCategory.INVALID_CONTENT, result.getErrorCategory().orElse(null),
                        "The content classification is preserved"),
                () -> assertFalse(result.isRetryable(), "INVALID_CONTENT is never retryable"),
                () -> assertEquals(200, result.getHttpStatus().orElse(null),
                        "The status the malformed response carried is preserved"));
    }

    /**
     * Mock adapter for testing. Supports normal completion (failureResult/successResult), pending
     * futures via {@link MockAdapter#pending}, and, via the {@code exceptionalCause} constructor,
     * exceptionally-completed futures.
     */
    private static class MockAdapter<T> implements HttpAdapter<T> {
        private final AtomicInteger attemptCount;
        private final int failuresBeforeSuccess;
        private final HttpResult<T> failureResult;
        private final HttpResult<T> successResult;
        private final Throwable exceptionalCause;
        private final AtomicReference<CompletableFuture<HttpResult<T>>> pendingSink;

        MockAdapter(AtomicInteger attemptCount, int failuresBeforeSuccess,
                HttpResult<T> failureResult, HttpResult<T> successResult) {
            this(attemptCount, failuresBeforeSuccess, failureResult, successResult, null, null);
        }

        private MockAdapter(AtomicInteger attemptCount, int failuresBeforeSuccess,
                HttpResult<T> failureResult, HttpResult<T> successResult, Throwable exceptionalCause,
                AtomicReference<CompletableFuture<HttpResult<T>>> pendingSink) {
            this.attemptCount = attemptCount;
            this.failuresBeforeSuccess = failuresBeforeSuccess;
            this.failureResult = failureResult;
            this.successResult = successResult;
            this.exceptionalCause = exceptionalCause;
            this.pendingSink = pendingSink;
        }

        /**
         * Creates a mock whose first {@code failuresBeforeSuccess} attempts complete exceptionally
         * with {@code cause}, then succeed with {@code successResult}.
         */
        static <T> MockAdapter<T> exceptional(AtomicInteger attemptCount, int failuresBeforeSuccess,
                Throwable cause, HttpResult<T> successResult) {
            return new MockAdapter<>(attemptCount, failuresBeforeSuccess, null, successResult, cause, null);
        }

        /**
         * Creates a mock whose every call returns a fresh future that never completes on its own,
         * publishing it into {@code pendingSink} so a test can inspect what the adapter did to the
         * call that was in flight.
         */
        static <T> MockAdapter<T> pending(AtomicInteger attemptCount,
                AtomicReference<CompletableFuture<HttpResult<T>>> pendingSink) {
            return new MockAdapter<>(attemptCount, 0, null, null, null, pendingSink);
        }

        private CompletableFuture<HttpResult<T>> executeRequest() {
            int attempt = attemptCount.incrementAndGet();
            if (pendingSink != null) {
                CompletableFuture<HttpResult<T>> pending = new CompletableFuture<>();
                pendingSink.set(pending);
                return pending;
            }
            if (attempt <= failuresBeforeSuccess) {
                if (exceptionalCause != null) {
                    return CompletableFuture.failedFuture(exceptionalCause);
                }
                return CompletableFuture.completedFuture(failureResult);
            }
            return CompletableFuture.completedFuture(successResult);
        }

        @Override
        public CompletableFuture<HttpResult<T>> get(Map<String, String> additionalHeaders) {
            return executeRequest();
        }

        @Override
        public CompletableFuture<HttpResult<T>> post(T requestBody, Map<String, String> additionalHeaders) {
            return executeRequest();
        }

        @Override
        public CompletableFuture<HttpResult<T>> put(T requestBody, Map<String, String> additionalHeaders) {
            return executeRequest();
        }

        @Override
        public CompletableFuture<HttpResult<T>> patch(T requestBody, Map<String, String> additionalHeaders) {
            return executeRequest();
        }

        @Override
        public CompletableFuture<HttpResult<T>> delete(Map<String, String> additionalHeaders) {
            return executeRequest();
        }

        @Override
        public CompletableFuture<HttpResult<T>> delete(T requestBody, Map<String, String> additionalHeaders) {
            return executeRequest();
        }

        @Override
        public CompletableFuture<HttpResult<T>> head(Map<String, String> additionalHeaders) {
            return executeRequest();
        }

        @Override
        public CompletableFuture<HttpResult<T>> options(Map<String, String> additionalHeaders) {
            return executeRequest();
        }

        @Override
        public <R> CompletableFuture<HttpResult<T>> post(HttpRequestConverter<R> requestConverter, R requestBody, Map<String, String> additionalHeaders) {
            return executeRequest();
        }

        @Override
        public <R> CompletableFuture<HttpResult<T>> put(HttpRequestConverter<R> requestConverter, R requestBody, Map<String, String> additionalHeaders) {
            return executeRequest();
        }

        @Override
        public <R> CompletableFuture<HttpResult<T>> patch(HttpRequestConverter<R> requestConverter, R requestBody, Map<String, String> additionalHeaders) {
            return executeRequest();
        }

        @Override
        public <R> CompletableFuture<HttpResult<T>> delete(HttpRequestConverter<R> requestConverter, R requestBody, Map<String, String> additionalHeaders) {
            return executeRequest();
        }
    }
}
