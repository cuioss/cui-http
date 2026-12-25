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
import de.cuioss.test.generator.Generators;
import de.cuioss.test.generator.junit.EnableGeneratorController;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.Arrays;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiFunction;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The contract of {@link HttpAdapter#withDeadline(CompletableFuture, Duration)} and of every
 * {@code *Blocking} method that takes a deadline, against an adapter whose exchange the test
 * controls.
 */
@EnableGeneratorController
@DisplayName("HttpAdapter deadline contract")
class HttpAdapterDeadlineContractTest {

    /** Long enough that an exchange which is already complete always wins. */
    private static final Duration GENEROUS = Duration.ofSeconds(30);

    /** Short, so a test of a passed deadline costs little time. */
    private static final Duration SHORT = Duration.ofMillis(50);

    private static final Map<String, String> HEADERS = Map.of("X-Test", "deadline");

    static Stream<Arguments> blockingCallsWithDeadline() {
        return Stream.of(
                call("getBlocking(headers, deadline)", (adapter, deadline) -> adapter.getBlocking(HEADERS, deadline)),
                call("getBlocking(deadline)", HttpAdapter::getBlocking),
                call("postBlocking(body, headers, deadline)",
                        (adapter, deadline) -> adapter.postBlocking("body", HEADERS, deadline)),
                call("postBlocking(body, deadline)", (adapter, deadline) -> adapter.postBlocking("body", deadline)),
                call("putBlocking(body, headers, deadline)",
                        (adapter, deadline) -> adapter.putBlocking("body", HEADERS, deadline)),
                call("putBlocking(body, deadline)", (adapter, deadline) -> adapter.putBlocking("body", deadline)),
                call("patchBlocking(body, headers, deadline)",
                        (adapter, deadline) -> adapter.patchBlocking("body", HEADERS, deadline)),
                call("patchBlocking(body, deadline)", (adapter, deadline) -> adapter.patchBlocking("body", deadline)),
                call("deleteBlocking(headers, deadline)",
                        (adapter, deadline) -> adapter.deleteBlocking(HEADERS, deadline)),
                call("deleteBlocking(deadline)", HttpAdapter::deleteBlocking),
                call("headBlocking(headers, deadline)", (adapter, deadline) -> adapter.headBlocking(HEADERS, deadline)),
                call("headBlocking(deadline)", HttpAdapter::headBlocking),
                call("optionsBlocking(headers, deadline)",
                        (adapter, deadline) -> adapter.optionsBlocking(HEADERS, deadline)),
                call("optionsBlocking(deadline)", HttpAdapter::optionsBlocking));
    }

    private static Arguments call(String name,
            BiFunction<HttpAdapter<String>, Duration, HttpResult<String>> blockingCall) {
        return Arguments.of(name, blockingCall);
    }

    @ParameterizedTest(name = "{0} returns the outcome of an exchange that ends in time")
    @MethodSource("blockingCallsWithDeadline")
    void blockingCallReturnsTheOutcomeThatArrivesInTime(String name,
            BiFunction<HttpAdapter<String>, Duration, HttpResult<String>> blockingCall) {
        HttpResult<String> outcome = HttpResult.success(Generators.nonBlankStrings().next(), null, 200);
        ControlledAdapter adapter = new ControlledAdapter(CompletableFuture.completedFuture(outcome));

        HttpResult<String> result = blockingCall.apply(adapter, GENEROUS);

        assertSame(outcome, result, name);
    }

    @ParameterizedTest(name = "{0} gives up on an exchange that does not end and cancels it")
    @MethodSource("blockingCallsWithDeadline")
    void blockingCallGivesUpWhenTheDeadlinePasses(String name,
            BiFunction<HttpAdapter<String>, Duration, HttpResult<String>> blockingCall) {
        ControlledAdapter adapter = new ControlledAdapter(new CompletableFuture<>());

        HttpResult<String> result = blockingCall.apply(adapter, SHORT);

        assertAll(name,
                () -> assertFalse(result.isSuccess(), "the call ends as a failure"),
                () -> assertEquals(Optional.of(HttpErrorCategory.NETWORK_ERROR), result.getErrorCategory()),
                () -> assertTrue(result.isRetryable(), "the timeout is retryable"),
                () -> assertEquals(
                        Optional.of("Request timed out: no complete response within the deadline of PT0.05S"),
                        result.getErrorMessage()),
                () -> assertInstanceOf(HttpTimeoutException.class, result.getCause().orElseThrow()),
                () -> assertTrue(adapter.exchange.isCancelled(), "the abandoned exchange is cancelled"));
    }

    @Test
    @DisplayName("Every *Blocking method of HttpAdapter that takes a deadline is in the list above")
    void everyBlockingVariantWithDeadlineIsListed() {
        long declared = Arrays.stream(HttpAdapter.class.getMethods())
                .filter(method -> method.getName().endsWith("Blocking"))
                .filter(method -> method.getParameterCount() > 0
                        && method.getParameterTypes()[method.getParameterCount() - 1] == Duration.class)
                .count();

        assertAll("deadline variants",
                () -> assertEquals(14, declared, "variants declared by HttpAdapter"),
                () -> assertEquals(declared, blockingCallsWithDeadline().count(),
                        "each declared variant has one entry in blockingCallsWithDeadline()"));
    }

    @ParameterizedTest(name = "{0} rejects a deadline of zero before it sends anything")
    @MethodSource("blockingCallsWithDeadline")
    void blockingCallRejectsTheDeadlineBeforeItSends(String name,
            BiFunction<HttpAdapter<String>, Duration, HttpResult<String>> blockingCall) {
        ControlledAdapter adapter = new ControlledAdapter(new CompletableFuture<>());

        assertThrows(IllegalArgumentException.class, () -> blockingCall.apply(adapter, Duration.ZERO), name);

        assertEquals(0, adapter.calls.get(), "no exchange is started for a rejected deadline");
    }

    @Test
    @DisplayName("A deadline longer than nanoseconds can hold is accepted as the longest one")
    void deadlineBeyondTheNanosecondRangeIsAccepted() {
        HttpResult<String> outcome = HttpResult.success(Generators.nonBlankStrings().next(), null, 200);
        ControlledAdapter adapter = new ControlledAdapter(CompletableFuture.completedFuture(outcome));

        HttpResult<String> result = adapter.getBlocking(Duration.ofSeconds(Long.MAX_VALUE));

        assertSame(outcome, result);
    }

    @Test
    @DisplayName("An exchange that fails by itself as the deadline passes is reported with its failure")
    void failureAsTheDeadlinePassesIsReported() {
        IllegalStateException failure = new IllegalStateException(Generators.nonBlankStrings().next());
        // Answers the cancellation of the deadline with a failure of its own, as an exchange does
        // that fails at the moment the deadline passes.
        CompletableFuture<HttpResult<String>> exchange = new CompletableFuture<>() {
            @Override
            public boolean cancel(boolean mayInterruptIfRunning) {
                return completeExceptionally(failure);
            }
        };
        CompletableFuture<HttpResult<String>> bounded = HttpAdapter.withDeadline(exchange, SHORT);

        ExecutionException thrown = assertThrows(ExecutionException.class,
                () -> bounded.get(5, TimeUnit.SECONDS));

        assertSame(failure, thrown.getCause());
    }

    @Test
    @DisplayName("An exchange that fails with an exception in time is reported with that exception")
    void failedExchangeIsReportedWithItsException() {
        IOException failure = new IOException(Generators.nonBlankStrings().next());
        CompletableFuture<HttpResult<String>> bounded = HttpAdapter.withDeadline(
                CompletableFuture.failedFuture(failure), GENEROUS);

        ExecutionException thrown = assertThrows(ExecutionException.class, () -> bounded.get(5, TimeUnit.SECONDS));

        assertSame(failure, thrown.getCause());
    }

    @Test
    @DisplayName("A blocking call reports an exchange that fails in time as a CompletionException")
    void blockingCallReportsAFailedExchange() {
        IOException failure = new IOException(Generators.nonBlankStrings().next());
        ControlledAdapter adapter = new ControlledAdapter(CompletableFuture.failedFuture(failure));

        CompletionException thrown = assertThrows(CompletionException.class, () -> adapter.getBlocking(GENEROUS));

        assertSame(failure, thrown.getCause());
    }

    @Test
    @DisplayName("Cancelling the bounded future cancels the exchange")
    void cancellingTheBoundedFutureCancelsTheExchange() {
        CompletableFuture<HttpResult<String>> exchange = new CompletableFuture<>();
        CompletableFuture<HttpResult<String>> bounded = HttpAdapter.withDeadline(exchange, GENEROUS);

        boolean cancelled = bounded.cancel(true);

        assertAll("cancellation",
                () -> assertTrue(cancelled, "the bounded future accepts the cancellation"),
                () -> assertTrue(exchange.isCancelled(), "the exchange is cancelled with it"));
    }

    @Test
    @DisplayName("An outcome that arrives after the deadline does not replace the timeout failure")
    void lateOutcomeDoesNotReplaceTheTimeoutFailure() throws Exception {
        CompletableFuture<HttpResult<String>> exchange = new CompletableFuture<>();
        CompletableFuture<HttpResult<String>> bounded = HttpAdapter.withDeadline(exchange, SHORT);

        HttpResult<String> result = bounded.get(5, TimeUnit.SECONDS);
        boolean lateOutcomeAccepted = exchange.complete(HttpResult.success("late", null, 200));

        assertAll("late outcome",
                () -> assertFalse(lateOutcomeAccepted, "the exchange had been cancelled"),
                () -> assertFalse(result.isSuccess(), "the timeout failure stands"),
                () -> assertSame(result, bounded.get(5, TimeUnit.SECONDS)));
    }

    @ParameterizedTest(name = "A deadline of {0} ms is rejected")
    @ValueSource(longs = {0, -1})
    void nonPositiveDeadlineIsRejected(long millis) {
        CompletableFuture<HttpResult<String>> exchange = new CompletableFuture<>();
        Duration deadline = Duration.ofMillis(millis);

        IllegalArgumentException thrown = assertThrows(IllegalArgumentException.class,
                () -> HttpAdapter.withDeadline(exchange, deadline));

        assertAll("rejection",
                () -> assertEquals("deadline must be positive, but was " + deadline, thrown.getMessage()),
                () -> assertFalse(exchange.isDone(), "a rejected call leaves the exchange alone"));
    }

    @Test
    @DisplayName("A missing exchange or deadline is rejected by name")
    void missingArgumentIsRejectedByName() {
        CompletableFuture<HttpResult<String>> exchange = new CompletableFuture<>();

        NullPointerException noExchange = assertThrows(NullPointerException.class,
                () -> HttpAdapter.<String>withDeadline(null, GENEROUS));
        NullPointerException noDeadline = assertThrows(NullPointerException.class,
                () -> HttpAdapter.withDeadline(exchange, null));

        assertAll("names",
                () -> assertEquals("exchange", noExchange.getMessage()),
                () -> assertEquals("deadline", noDeadline.getMessage()));
    }

    /** An adapter whose every call returns the one exchange the test handed in. */
    private static final class ControlledAdapter implements HttpAdapter<String> {

        final CompletableFuture<HttpResult<String>> exchange;

        final AtomicInteger calls = new AtomicInteger();

        ControlledAdapter(CompletableFuture<HttpResult<String>> exchange) {
            this.exchange = exchange;
        }

        private CompletableFuture<HttpResult<String>> started() {
            calls.incrementAndGet();
            return exchange;
        }

        @Override
        public CompletableFuture<HttpResult<String>> get(Map<String, String> additionalHeaders) {
            return started();
        }

        @Override
        public CompletableFuture<HttpResult<String>> head(Map<String, String> additionalHeaders) {
            return started();
        }

        @Override
        public CompletableFuture<HttpResult<String>> options(Map<String, String> additionalHeaders) {
            return started();
        }

        @Override
        public CompletableFuture<HttpResult<String>> delete(Map<String, String> additionalHeaders) {
            return started();
        }

        @Override
        public CompletableFuture<HttpResult<String>> post(@Nullable String requestBody,
                Map<String, String> additionalHeaders) {
            return started();
        }

        @Override
        public CompletableFuture<HttpResult<String>> put(@Nullable String requestBody,
                Map<String, String> additionalHeaders) {
            return started();
        }

        @Override
        public CompletableFuture<HttpResult<String>> patch(@Nullable String requestBody,
                Map<String, String> additionalHeaders) {
            return started();
        }

        @Override
        public CompletableFuture<HttpResult<String>> delete(@Nullable String requestBody,
                Map<String, String> additionalHeaders) {
            return started();
        }

        @Override
        public <R> CompletableFuture<HttpResult<String>> post(HttpRequestConverter<R> requestConverter,
                @Nullable R requestBody, Map<String, String> additionalHeaders) {
            return started();
        }

        @Override
        public <R> CompletableFuture<HttpResult<String>> put(HttpRequestConverter<R> requestConverter,
                @Nullable R requestBody, Map<String, String> additionalHeaders) {
            return started();
        }

        @Override
        public <R> CompletableFuture<HttpResult<String>> patch(HttpRequestConverter<R> requestConverter,
                @Nullable R requestBody, Map<String, String> additionalHeaders) {
            return started();
        }

        @Override
        public <R> CompletableFuture<HttpResult<String>> delete(HttpRequestConverter<R> requestConverter,
                @Nullable R requestBody, Map<String, String> additionalHeaders) {
            return started();
        }
    }
}
