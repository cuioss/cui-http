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
import org.jspecify.annotations.Nullable;

import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;

/**
 * Adapter for sending HTTP requests and receiving structured results.
 * Provides method-specific operations following HTTP semantics.
 *
 * <p><b>Async-First Design:</b> All methods return {@code CompletableFuture<HttpResult<T>>}
 * for non-blocking operation. For synchronous usage prefer the {@code *Blocking()} convenience
 * methods, which are interrupt-aware — see <a href="#blocking">Blocking and interruption</a>.
 *
 * <p>The adapter is configured with a HttpResponseConverter&lt;T&gt; for responses.
 * Request bodies can be sent using:
 * <ul>
 *   <li>Same type T (if adapter has request converter configured)</li>
 *   <li>Different type R with explicit HttpRequestConverter&lt;R&gt;</li>
 * </ul>
 *
 * <h2>Method Naming Convention</h2>
 *
 * <p>This API uses an <b>async-first design philosophy</b> where non-blocking operation
 * is the default, primary behavior. The naming convention reflects this priority:
 *
 * <ul>
 *   <li><b>Primary methods</b> ({@code get()}, {@code post()}, etc.) return
 *       {@code CompletableFuture<HttpResult<T>>} - non-blocking by default</li>
 *   <li><b>Convenience methods</b> ({@code getBlocking()}, {@code postBlocking()}, etc.)
 *       add the {@code Blocking} suffix to indicate deviation from the default</li>
 * </ul>
 *
 * <h3>Design Rationale</h3>
 *
 * <ul>
 *   <li>Modern HTTP clients are inherently async - {@code java.net.http.HttpClient}
 *       uses {@code sendAsync()} as the foundation</li>
 *   <li>Most use cases benefit from async - reduces thread blocking, improves scalability,
 *       better resource utilization</li>
 *   <li>Blocking is the exception, not the rule - mark the less-common pattern
 *       (blocking) with a suffix</li>
 *   <li>Consistency with reactive patterns - reactive frameworks (Project Reactor, RxJava)
 *       use blocking suffix: {@code .block()}, {@code .toBlocking()}</li>
 *   <li>API guidance - method names guide developers toward better practices (async-first)</li>
 *   <li>CompletableFuture is explicit - return type makes async nature unmistakable</li>
 * </ul>
 *
 * <h3>Usage Pattern</h3>
 *
 * <pre>{@code
 * // Primary async pattern (recommended)
 * CompletableFuture<HttpResult<User>> future = adapter.get();
 * future.thenAccept(result -> {
 *     if (result.isSuccess()) {
 *         processUser(result.getContent().orElseThrow());
 *     }
 * });
 *
 * // Blocking convenience (simple synchronous cases)
 * HttpResult<User> result = adapter.getBlocking();
 * if (result.isSuccess()) {
 *     processUser(result.getContent().orElseThrow());
 * }
 * }</pre>
 *
 * <p><b>Important:</b> Always check return types. If you see {@code CompletableFuture<T>},
 * you're working with async code and must handle it appropriately ({@code .thenAccept()},
 * {@code .thenApply()}, {@code .exceptionally()}, etc.). Do not await a returned future by hand
 * unless you specifically need blocking behavior — when you do, use the {@code *Blocking()}
 * convenience methods below rather than an ad-hoc wait, so interruption is handled correctly.
 *
 * <h3 id="blocking">Blocking and interruption</h3>
 *
 * <p>Every {@code *Blocking()} method waits on the underlying future in an interrupt-aware way:
 *
 * <ul>
 *   <li>If the request fails, the failure is reported as a {@link CompletionException} wrapping the
 *       original cause — the same shape a caller awaiting the future by hand would observe.</li>
 *   <li>If the <em>calling</em> thread is interrupted while waiting, the thread's interrupt flag is
 *       restored, the in-flight request is cancelled, and a {@link CompletionException} wrapping the
 *       {@link InterruptedException} is thrown. Interruption is therefore neither swallowed nor left
 *       to leak an orphaned request — which is precisely what a bare wait would do.</li>
 * </ul>
 *
 * <h3 id="deadline">Waiting without a bound, and the deadline</h3>
 *
 * <p>A {@code *Blocking()} method without a time limit waits until the exchange ends, however long
 * that takes. Nothing in this interface bounds that wait. The only bound is the read timeout of the
 * {@link de.cuioss.http.client.handler.HttpHandler} behind the adapter
 * ({@code readTimeoutSeconds}), and what that covers depends on the Java version the client runs
 * on, because it is the request timeout of the JDK client:
 *
 * <ul>
 *   <li><b>Up to Java 25</b> it covers the wait for the response <em>headers</em> only. A server
 *       that sends the headers and then stops sending the body holds the calling thread without
 *       end: measured on Java 25 with a read timeout of one second, the call was still waiting
 *       three seconds later and ended only when the server resumed.</li>
 *   <li><b>From Java 26</b> it also covers the body: the same call fails after the read timeout
 *       with a {@code NETWORK_ERROR}.</li>
 * </ul>
 *
 * <p>A caller that must not wait longer than a known time, on any Java version, names a deadline.
 * The deadline bounds one whole call, from sending the request to the fully read body, including
 * every redirect hop and, on a retrying adapter, every attempt and every pause between attempts:
 *
 * <pre>{@code
 * // Blocking: every *Blocking method has a variant that takes the deadline last
 * HttpResult<User> result = adapter.getBlocking(Duration.ofSeconds(5));
 *
 * // Asynchronous: the same limit for any call
 * CompletableFuture<HttpResult<User>> future =
 *     HttpAdapter.withDeadline(adapter.get(), Duration.ofSeconds(5));
 * }</pre>
 *
 * <p>When the deadline passes, the request in flight is cancelled, which releases its connection,
 * and the caller gets a failure result rather than an exception: its message names the timeout, its
 * cause is a {@link HttpTimeoutException} and its category is the retryable
 * {@link HttpErrorCategory#NETWORK_ERROR}, like any other lost exchange. See
 * {@link #withDeadline(CompletableFuture, Duration)}.
 *
 * @param <T> Response body type
 * @since 1.0
 */
public interface HttpAdapter<T> {

    // ========== NO-BODY METHODS (ASYNC) ==========

    /**
     * Sends GET request to retrieve resource (async).
     * GET requests do not have a body (RFC 7231).
     *
     * @param additionalHeaders Additional HTTP headers
     * @return CompletableFuture containing result with response or error information
     */
    CompletableFuture<HttpResult<T>> get(Map<String, String> additionalHeaders);

    /**
     * Sends GET request to retrieve resource (async).
     * GET requests do not have a body (RFC 7231).
     *
     * @return CompletableFuture containing result with response or error information
     */
    default CompletableFuture<HttpResult<T>> get() {
        return get(Map.of());
    }

    /**
     * Sends HEAD request to retrieve headers only (async, no body in response).
     * <p>
     * See {@link #head()} for how this relates to
     * {@link de.cuioss.http.client.handler.HttpHandler}'s ping methods.
     *
     * @param additionalHeaders Additional HTTP headers
     * @return CompletableFuture containing result with response metadata
     */
    CompletableFuture<HttpResult<T>> head(Map<String, String> additionalHeaders);

    /**
     * Sends HEAD request to retrieve headers only (async, no body in response).
     *
     * <h4>Choosing between {@code head()} and {@code HttpHandler.pingGet()}/{@code pingHead()}</h4>
     *
     * <p>The library offers two ways to probe an endpoint without fetching a body. They are not
     * interchangeable — pick by what you need back:
     * <ul>
     *   <li><b>Use {@code head()}</b> when you are already working with an adapter and want a
     *       structured {@link de.cuioss.http.client.result.HttpResult}: it preserves the ETag, the
     *       HTTP status, and — on failure — a
     *       {@link de.cuioss.http.client.result.HttpErrorCategory} plus the originating exception,
     *       so a transport failure is distinguishable from a 4xx and a retry decision is possible.</li>
     *   <li><b>Use {@link de.cuioss.http.client.handler.HttpHandler#pingGet()} or
     *       {@link de.cuioss.http.client.handler.HttpHandler#pingHead()}</b> for a bare liveness
     *       check with no adapter in play. They return only an
     *       {@link de.cuioss.http.client.handler.HttpStatusFamily} and <strong>swallow IO
     *       errors</strong>, reporting them as
     *       {@link de.cuioss.http.client.handler.HttpStatusFamily#UNKNOWN} — so an unreachable host
     *       and a malformed response are indistinguishable, and no exception reaches the caller.
     *       That loss of detail is the trade for the simpler call.</li>
     * </ul>
     *
     * @return CompletableFuture containing result with response metadata
     */
    default CompletableFuture<HttpResult<T>> head() {
        return head(Map.of());
    }

    /**
     * Sends OPTIONS request to query supported methods (async).
     *
     * @param additionalHeaders Additional HTTP headers
     * @return CompletableFuture containing result with server capabilities
     */
    CompletableFuture<HttpResult<T>> options(Map<String, String> additionalHeaders);

    /**
     * Sends OPTIONS request to query supported methods (async).
     *
     * @return CompletableFuture containing result with server capabilities
     */
    default CompletableFuture<HttpResult<T>> options() {
        return options(Map.of());
    }

    /**
     * Sends DELETE request to remove resource (async, no body).
     * Most DELETE requests don't have a body.
     *
     * @param additionalHeaders Additional HTTP headers
     * @return CompletableFuture containing result with response or error information
     */
    CompletableFuture<HttpResult<T>> delete(Map<String, String> additionalHeaders);

    /**
     * Sends DELETE request to remove resource (async, no body).
     * Most DELETE requests don't have a body.
     *
     * @return CompletableFuture containing result with response or error information
     */
    default CompletableFuture<HttpResult<T>> delete() {
        return delete(Map.of());
    }

    // ========== BODY METHODS (T → T, uses configured request converter) ==========

    /**
     * Sends POST request with body of type T (async).
     * Requires adapter to have a request converter configured for type T.
     *
     * @param requestBody Request body content, may be null
     * @param additionalHeaders Additional HTTP headers
     * @return CompletableFuture containing result with created resource or error
     * @throws IllegalStateException if no request converter configured for type T
     */
    CompletableFuture<HttpResult<T>> post(@Nullable T requestBody, Map<String, String> additionalHeaders);

    /**
     * Sends POST request with body of type T (async).
     * Requires adapter to have a request converter configured for type T.
     *
     * @param requestBody Request body content, may be null
     * @return CompletableFuture containing result with created resource or error
     * @throws IllegalStateException if no request converter configured for type T
     */
    default CompletableFuture<HttpResult<T>> post(@Nullable T requestBody) {
        return post(requestBody, Map.of());
    }

    /**
     * Sends PUT request with body of type T (async).
     * Requires adapter to have a request converter configured for type T.
     *
     * @param requestBody Request body content, may be null
     * @param additionalHeaders Additional HTTP headers
     * @return CompletableFuture containing result with updated resource or error
     * @throws IllegalStateException if no request converter configured for type T
     */
    CompletableFuture<HttpResult<T>> put(@Nullable T requestBody, Map<String, String> additionalHeaders);

    /**
     * Sends PUT request with body of type T (async).
     * Requires adapter to have a request converter configured for type T.
     *
     * @param requestBody Request body content, may be null
     * @return CompletableFuture containing result with updated resource or error
     * @throws IllegalStateException if no request converter configured for type T
     */
    default CompletableFuture<HttpResult<T>> put(@Nullable T requestBody) {
        return put(requestBody, Map.of());
    }

    /**
     * Sends PATCH request with body of type T (async).
     * Requires adapter to have a request converter configured for type T.
     *
     * @param requestBody Request body content, may be null
     * @param additionalHeaders Additional HTTP headers
     * @return CompletableFuture containing result with updated resource or error
     * @throws IllegalStateException if no request converter configured for type T
     */
    CompletableFuture<HttpResult<T>> patch(@Nullable T requestBody, Map<String, String> additionalHeaders);

    /**
     * Sends PATCH request with body of type T (async).
     * Requires adapter to have a request converter configured for type T.
     *
     * @param requestBody Request body content, may be null
     * @return CompletableFuture containing result with updated resource or error
     * @throws IllegalStateException if no request converter configured for type T
     */
    default CompletableFuture<HttpResult<T>> patch(@Nullable T requestBody) {
        return patch(requestBody, Map.of());
    }

    /**
     * Sends DELETE request with body of type T (async).
     * Requires adapter to have a request converter configured for type T.
     *
     * @param requestBody Request body content, may be null
     * @param additionalHeaders Additional HTTP headers
     * @return CompletableFuture containing result with response or error
     * @throws IllegalStateException if no request converter configured for type T
     */
    CompletableFuture<HttpResult<T>> delete(@Nullable T requestBody, Map<String, String> additionalHeaders);

    /**
     * Sends DELETE request with body of type T (async).
     * Requires adapter to have a request converter configured for type T.
     *
     * @param requestBody Request body content, may be null
     * @return CompletableFuture containing result with response or error
     * @throws IllegalStateException if no request converter configured for type T
     */
    default CompletableFuture<HttpResult<T>> delete(@Nullable T requestBody) {
        return delete(requestBody, Map.of());
    }

    // ========== BODY METHODS (R → T, explicit request converter) ==========

    /**
     * Sends POST request with explicit request converter for different type (async).
     * Use when request type differs from response type.
     *
     * @param <R> Request body type
     * @param requestConverter Converter for request body serialization
     * @param requestBody Request body content, may be null
     * @param additionalHeaders Additional HTTP headers
     * @return CompletableFuture containing result with created resource (type T) or error
     */
    <R> CompletableFuture<HttpResult<T>> post(HttpRequestConverter<R> requestConverter,
            @Nullable R requestBody,
            Map<String, String> additionalHeaders);

    /**
     * Sends POST request with explicit request converter for different type (async).
     * Use when request type differs from response type.
     *
     * @param <R> Request body type
     * @param requestConverter Converter for request body serialization
     * @param requestBody Request body content, may be null
     * @return CompletableFuture containing result with created resource (type T) or error
     */
    default <R> CompletableFuture<HttpResult<T>> post(HttpRequestConverter<R> requestConverter,
            @Nullable R requestBody) {
        return post(requestConverter, requestBody, Map.of());
    }

    /**
     * Sends PUT request with explicit request converter for different type (async).
     *
     * @param <R> Request body type
     * @param requestConverter Converter for request body serialization
     * @param requestBody Request body content, may be null
     * @param additionalHeaders Additional HTTP headers
     * @return CompletableFuture containing result with updated resource (type T) or error
     */
    <R> CompletableFuture<HttpResult<T>> put(HttpRequestConverter<R> requestConverter,
            @Nullable R requestBody,
            Map<String, String> additionalHeaders);

    /**
     * Sends PUT request with explicit request converter for different type (async).
     *
     * @param <R> Request body type
     * @param requestConverter Converter for request body serialization
     * @param requestBody Request body content, may be null
     * @return CompletableFuture containing result with updated resource (type T) or error
     */
    default <R> CompletableFuture<HttpResult<T>> put(HttpRequestConverter<R> requestConverter,
            @Nullable R requestBody) {
        return put(requestConverter, requestBody, Map.of());
    }

    /**
     * Sends PATCH request with explicit request converter for different type (async).
     *
     * @param <R> Request body type
     * @param requestConverter Converter for request body serialization
     * @param requestBody Request body content, may be null
     * @param additionalHeaders Additional HTTP headers
     * @return CompletableFuture containing result with updated resource (type T) or error
     */
    <R> CompletableFuture<HttpResult<T>> patch(HttpRequestConverter<R> requestConverter,
            @Nullable R requestBody,
            Map<String, String> additionalHeaders);

    /**
     * Sends PATCH request with explicit request converter for different type (async).
     *
     * @param <R> Request body type
     * @param requestConverter Converter for request body serialization
     * @param requestBody Request body content, may be null
     * @return CompletableFuture containing result with updated resource (type T) or error
     */
    default <R> CompletableFuture<HttpResult<T>> patch(HttpRequestConverter<R> requestConverter,
            @Nullable R requestBody) {
        return patch(requestConverter, requestBody, Map.of());
    }

    /**
     * Sends DELETE request with explicit request converter for different type (async).
     *
     * @param <R> Request body type
     * @param requestConverter Converter for request body serialization
     * @param requestBody Request body content, may be null
     * @param additionalHeaders Additional HTTP headers
     * @return CompletableFuture containing result with response or error
     */
    <R> CompletableFuture<HttpResult<T>> delete(HttpRequestConverter<R> requestConverter,
            @Nullable R requestBody,
            Map<String, String> additionalHeaders);

    /**
     * Sends DELETE request with explicit request converter for different type (async).
     *
     * @param <R> Request body type
     * @param requestConverter Converter for request body serialization
     * @param requestBody Request body content, may be null
     * @return CompletableFuture containing result with response or error
     */
    default <R> CompletableFuture<HttpResult<T>> delete(HttpRequestConverter<R> requestConverter,
            @Nullable R requestBody) {
        return delete(requestConverter, requestBody, Map.of());
    }

    // ========== DEADLINE ==========

    /**
     * Bounds one exchange by a deadline: the returned future completes with the outcome of
     * {@code exchange} if that arrives in time, and otherwise with a timeout failure.
     *
     * <p>The deadline runs from this call. It covers everything {@code exchange} still has to do:
     * sending the request, waiting for the headers, every redirect hop, reading the body to its end
     * and, for the future of a retrying adapter, every further attempt and the pauses between them.
     * See <a href="#deadline">Waiting without a bound, and the deadline</a> for why the read timeout
     * of the handler is not such a bound.
     *
     * <p>When the deadline passes first:
     * <ul>
     *   <li>the returned future completes <em>normally</em> with a failure result whose message
     *       names the timeout and the deadline, whose cause is a {@link HttpTimeoutException} and
     *       whose category is {@link HttpErrorCategory#NETWORK_ERROR}, so
     *       {@link HttpResult#isRetryable()} answers {@code true};</li>
     *   <li>{@code exchange} is cancelled. The adapters of this library pass a cancellation on to
     *       the request in flight, which closes its connection; a pending retry is abandoned.</li>
     * </ul>
     *
     * <p>Cancelling the returned future cancels {@code exchange} in the same way. An exchange that
     * fails by itself is reported as it is: the returned future completes with the same result, or
     * exceptionally with the same exception.
     *
     * <pre>{@code
     * CompletableFuture<HttpResult<User>> bounded =
     *     HttpAdapter.withDeadline(adapter.get(), Duration.ofSeconds(5));
     * bounded.thenAccept(result -> {
     *     if (!result.isSuccess() && result.isRetryable()) {
     *         scheduleRetry();
     *     }
     * });
     * }</pre>
     *
     * @param <T>      Response body type
     * @param exchange the future of a call of this interface, such as {@code adapter.get()};
     *                 cancelled when the deadline passes or the returned future is cancelled
     * @param deadline the longest time to wait for the outcome, counted from this call; positive
     * @return a future that completes no later than shortly after the deadline
     * @throws NullPointerException     if {@code exchange} or {@code deadline} is {@code null}
     * @throws IllegalArgumentException if {@code deadline} is zero or negative
     * @since 3.4
     */
    static <T> CompletableFuture<HttpResult<T>> withDeadline(CompletableFuture<HttpResult<T>> exchange,
            Duration deadline) {
        Objects.requireNonNull(exchange, "exchange");
        Objects.requireNonNull(deadline, "deadline");
        if (deadline.isZero() || deadline.isNegative()) {
            throw new IllegalArgumentException("deadline must be positive, but was " + deadline);
        }

        CompletableFuture<HttpResult<T>> bounded = new CompletableFuture<>();
        exchange.whenComplete((result, throwable) -> {
            if (throwable != null) {
                bounded.completeExceptionally(throwable);
            } else {
                bounded.complete(result);
            }
        });
        // The timer runs on the common pool, not on the scheduler thread of the JDK, so whatever a
        // caller chains to the returned future cannot hold up other timers.
        CompletableFuture<Void> timer = CompletableFuture.runAsync(
                () -> bounded.complete(deadlineExceeded(deadline)),
                CompletableFuture.delayedExecutor(deadline.toMillis(), TimeUnit.MILLISECONDS));
        // However the bounded future ends, nothing may be left running: after an outcome in time
        // the exchange is done and only the timer is dropped; after the deadline or a cancellation
        // the exchange is still in flight and is cancelled.
        bounded.whenComplete((_, _) -> {
            timer.cancel(false);
            exchange.cancel(true);
        });
        return bounded;
    }

    /**
     * The failure a call ends with when its deadline passes: retryable, like any lost exchange.
     *
     * @param <T>      Response body type
     * @param deadline the deadline that passed
     * @return the timeout failure
     */
    private static <T> HttpResult<T> deadlineExceeded(Duration deadline) {
        String message = "Request timed out: no complete response within the deadline of %s ms"
                .formatted(deadline.toMillis());
        return HttpResult.failure(message, new HttpTimeoutException(message), HttpErrorCategory.NETWORK_ERROR);
    }

    // ========== BLOCKING CONVENIENCE METHODS ==========

    /**
     * Awaits {@code future} on the calling thread, preserving interrupt semantics.
     * <p>
     * This is the single wait primitive behind every {@code *Blocking()} method. It exists because
     * {@link CompletableFuture#join()} — the obvious implementation — is <em>not</em> interruptible:
     * it neither observes nor restores the calling thread's interrupt status, and it leaves the
     * in-flight request running after the caller has given up on it. This method uses
     * {@link CompletableFuture#get()} instead and, on {@link InterruptedException}, restores the
     * interrupt flag and cancels {@code future} before reporting the failure.
     * </p>
     * <p>
     * Failures are reported as {@link CompletionException}, matching {@code join()}'s contract so
     * the observable exception shape is unchanged: an execution failure surfaces the original cause,
     * and an interruption surfaces the {@link InterruptedException}.
     * </p>
     *
     * @param <T>    Response body type
     * @param future the future to await; cancelled if the calling thread is interrupted
     * @return the completed {@link HttpResult}
     * @throws CompletionException if the future completed exceptionally, or if the calling thread was
     *                             interrupted while waiting
     */
    private static <T> HttpResult<T> await(CompletableFuture<HttpResult<T>> future) {
        try {
            return future.get();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            future.cancel(true);
            throw new CompletionException(e);
        } catch (ExecutionException e) {
            Throwable cause = e.getCause();
            throw new CompletionException(cause != null ? cause : e);
        }
    }

    /**
     * Blocking convenience method for GET.
     * Blocks until the GET completes; see <a href="#blocking">Blocking and interruption</a>.
     *
     * @param additionalHeaders Additional HTTP headers
     * @return Result containing response or error information
     */
    default HttpResult<T> getBlocking(Map<String, String> additionalHeaders) {
        return await(get(additionalHeaders));
    }

    /**
     * Blocking convenience method for GET with a deadline.
     * Blocks until the GET completes or the deadline passes, whichever comes first; see
     * <a href="#deadline">Waiting without a bound, and the deadline</a>.
     *
     * @param additionalHeaders Additional HTTP headers
     * @param deadline the longest time to wait, see {@link #withDeadline(CompletableFuture, Duration)}
     * @return Result containing response or error information, or a timeout failure of the category
     *         {@link HttpErrorCategory#NETWORK_ERROR} when the deadline passed
     * @throws IllegalArgumentException if {@code deadline} is zero or negative
     * @since 3.4
     */
    default HttpResult<T> getBlocking(Map<String, String> additionalHeaders, Duration deadline) {
        return await(withDeadline(get(additionalHeaders), deadline));
    }

    /**
     * Blocking convenience method for GET.
     * Blocks until the GET completes; see <a href="#blocking">Blocking and interruption</a>.
     *
     * @return Result containing response or error information
     */
    default HttpResult<T> getBlocking() {
        return await(get());
    }

    /**
     * Blocking convenience method for GET with a deadline.
     * Blocks until the GET completes or the deadline passes, whichever comes first; see
     * <a href="#deadline">Waiting without a bound, and the deadline</a>.
     *
     * @param deadline the longest time to wait, see {@link #withDeadline(CompletableFuture, Duration)}
     * @return Result containing response or error information, or a timeout failure of the category
     *         {@link HttpErrorCategory#NETWORK_ERROR} when the deadline passed
     * @throws IllegalArgumentException if {@code deadline} is zero or negative
     * @since 3.4
     */
    default HttpResult<T> getBlocking(Duration deadline) {
        return await(withDeadline(get(), deadline));
    }

    /**
     * Blocking convenience method for POST.
     * Blocks until the POST completes; see <a href="#blocking">Blocking and interruption</a>.
     *
     * @param requestBody Request body content, may be null
     * @param additionalHeaders Additional HTTP headers
     * @return Result containing created resource or error
     */
    default HttpResult<T> postBlocking(@Nullable T requestBody, Map<String, String> additionalHeaders) {
        return await(post(requestBody, additionalHeaders));
    }

    /**
     * Blocking convenience method for POST with a deadline.
     * Blocks until the POST completes or the deadline passes, whichever comes first; see
     * <a href="#deadline">Waiting without a bound, and the deadline</a>.
     *
     * @param requestBody Request body content, may be null
     * @param additionalHeaders Additional HTTP headers
     * @param deadline the longest time to wait, see {@link #withDeadline(CompletableFuture, Duration)}
     * @return Result containing created resource or error, or a timeout failure of the category
     *         {@link HttpErrorCategory#NETWORK_ERROR} when the deadline passed
     * @throws IllegalArgumentException if {@code deadline} is zero or negative
     * @since 3.4
     */
    default HttpResult<T> postBlocking(@Nullable T requestBody, Map<String, String> additionalHeaders, Duration deadline) {
        return await(withDeadline(post(requestBody, additionalHeaders), deadline));
    }

    /**
     * Blocking convenience method for POST.
     * Blocks until the POST completes; see <a href="#blocking">Blocking and interruption</a>.
     *
     * @param requestBody Request body content, may be null
     * @return Result containing created resource or error
     */
    default HttpResult<T> postBlocking(@Nullable T requestBody) {
        return await(post(requestBody));
    }

    /**
     * Blocking convenience method for POST with a deadline.
     * Blocks until the POST completes or the deadline passes, whichever comes first; see
     * <a href="#deadline">Waiting without a bound, and the deadline</a>.
     *
     * @param requestBody Request body content, may be null
     * @param deadline the longest time to wait, see {@link #withDeadline(CompletableFuture, Duration)}
     * @return Result containing created resource or error, or a timeout failure of the category
     *         {@link HttpErrorCategory#NETWORK_ERROR} when the deadline passed
     * @throws IllegalArgumentException if {@code deadline} is zero or negative
     * @since 3.4
     */
    default HttpResult<T> postBlocking(@Nullable T requestBody, Duration deadline) {
        return await(withDeadline(post(requestBody), deadline));
    }

    /**
     * Blocking convenience method for PUT.
     * Blocks until the PUT completes; see <a href="#blocking">Blocking and interruption</a>.
     *
     * @param requestBody Request body content, may be null
     * @param additionalHeaders Additional HTTP headers
     * @return Result containing updated resource or error
     */
    default HttpResult<T> putBlocking(@Nullable T requestBody, Map<String, String> additionalHeaders) {
        return await(put(requestBody, additionalHeaders));
    }

    /**
     * Blocking convenience method for PUT with a deadline.
     * Blocks until the PUT completes or the deadline passes, whichever comes first; see
     * <a href="#deadline">Waiting without a bound, and the deadline</a>.
     *
     * @param requestBody Request body content, may be null
     * @param additionalHeaders Additional HTTP headers
     * @param deadline the longest time to wait, see {@link #withDeadline(CompletableFuture, Duration)}
     * @return Result containing updated resource or error, or a timeout failure of the category
     *         {@link HttpErrorCategory#NETWORK_ERROR} when the deadline passed
     * @throws IllegalArgumentException if {@code deadline} is zero or negative
     * @since 3.4
     */
    default HttpResult<T> putBlocking(@Nullable T requestBody, Map<String, String> additionalHeaders, Duration deadline) {
        return await(withDeadline(put(requestBody, additionalHeaders), deadline));
    }

    /**
     * Blocking convenience method for PUT.
     * Blocks until the PUT completes; see <a href="#blocking">Blocking and interruption</a>.
     *
     * @param requestBody Request body content, may be null
     * @return Result containing updated resource or error
     */
    default HttpResult<T> putBlocking(@Nullable T requestBody) {
        return await(put(requestBody));
    }

    /**
     * Blocking convenience method for PUT with a deadline.
     * Blocks until the PUT completes or the deadline passes, whichever comes first; see
     * <a href="#deadline">Waiting without a bound, and the deadline</a>.
     *
     * @param requestBody Request body content, may be null
     * @param deadline the longest time to wait, see {@link #withDeadline(CompletableFuture, Duration)}
     * @return Result containing updated resource or error, or a timeout failure of the category
     *         {@link HttpErrorCategory#NETWORK_ERROR} when the deadline passed
     * @throws IllegalArgumentException if {@code deadline} is zero or negative
     * @since 3.4
     */
    default HttpResult<T> putBlocking(@Nullable T requestBody, Duration deadline) {
        return await(withDeadline(put(requestBody), deadline));
    }

    /**
     * Blocking convenience method for PATCH.
     * Blocks until the PATCH completes; see <a href="#blocking">Blocking and interruption</a>.
     *
     * @param requestBody Request body content, may be null
     * @param additionalHeaders Additional HTTP headers
     * @return Result containing updated resource or error
     */
    default HttpResult<T> patchBlocking(@Nullable T requestBody, Map<String, String> additionalHeaders) {
        return await(patch(requestBody, additionalHeaders));
    }

    /**
     * Blocking convenience method for PATCH with a deadline.
     * Blocks until the PATCH completes or the deadline passes, whichever comes first; see
     * <a href="#deadline">Waiting without a bound, and the deadline</a>.
     *
     * @param requestBody Request body content, may be null
     * @param additionalHeaders Additional HTTP headers
     * @param deadline the longest time to wait, see {@link #withDeadline(CompletableFuture, Duration)}
     * @return Result containing updated resource or error, or a timeout failure of the category
     *         {@link HttpErrorCategory#NETWORK_ERROR} when the deadline passed
     * @throws IllegalArgumentException if {@code deadline} is zero or negative
     * @since 3.4
     */
    default HttpResult<T> patchBlocking(@Nullable T requestBody, Map<String, String> additionalHeaders, Duration deadline) {
        return await(withDeadline(patch(requestBody, additionalHeaders), deadline));
    }

    /**
     * Blocking convenience method for PATCH.
     * Blocks until the PATCH completes; see <a href="#blocking">Blocking and interruption</a>.
     *
     * @param requestBody Request body content, may be null
     * @return Result containing updated resource or error
     */
    default HttpResult<T> patchBlocking(@Nullable T requestBody) {
        return await(patch(requestBody));
    }

    /**
     * Blocking convenience method for PATCH with a deadline.
     * Blocks until the PATCH completes or the deadline passes, whichever comes first; see
     * <a href="#deadline">Waiting without a bound, and the deadline</a>.
     *
     * @param requestBody Request body content, may be null
     * @param deadline the longest time to wait, see {@link #withDeadline(CompletableFuture, Duration)}
     * @return Result containing updated resource or error, or a timeout failure of the category
     *         {@link HttpErrorCategory#NETWORK_ERROR} when the deadline passed
     * @throws IllegalArgumentException if {@code deadline} is zero or negative
     * @since 3.4
     */
    default HttpResult<T> patchBlocking(@Nullable T requestBody, Duration deadline) {
        return await(withDeadline(patch(requestBody), deadline));
    }

    /**
     * Blocking convenience method for DELETE.
     * Blocks until the DELETE completes; see <a href="#blocking">Blocking and interruption</a>.
     *
     * @param additionalHeaders Additional HTTP headers
     * @return Result containing response or error information
     */
    default HttpResult<T> deleteBlocking(Map<String, String> additionalHeaders) {
        return await(delete(additionalHeaders));
    }

    /**
     * Blocking convenience method for DELETE with a deadline.
     * Blocks until the DELETE completes or the deadline passes, whichever comes first; see
     * <a href="#deadline">Waiting without a bound, and the deadline</a>.
     *
     * @param additionalHeaders Additional HTTP headers
     * @param deadline the longest time to wait, see {@link #withDeadline(CompletableFuture, Duration)}
     * @return Result containing response or error information, or a timeout failure of the category
     *         {@link HttpErrorCategory#NETWORK_ERROR} when the deadline passed
     * @throws IllegalArgumentException if {@code deadline} is zero or negative
     * @since 3.4
     */
    default HttpResult<T> deleteBlocking(Map<String, String> additionalHeaders, Duration deadline) {
        return await(withDeadline(delete(additionalHeaders), deadline));
    }

    /**
     * Blocking convenience method for DELETE.
     * Blocks until the DELETE completes; see <a href="#blocking">Blocking and interruption</a>.
     *
     * @return Result containing response or error information
     */
    default HttpResult<T> deleteBlocking() {
        return await(delete());
    }

    /**
     * Blocking convenience method for DELETE with a deadline.
     * Blocks until the DELETE completes or the deadline passes, whichever comes first; see
     * <a href="#deadline">Waiting without a bound, and the deadline</a>.
     *
     * @param deadline the longest time to wait, see {@link #withDeadline(CompletableFuture, Duration)}
     * @return Result containing response or error information, or a timeout failure of the category
     *         {@link HttpErrorCategory#NETWORK_ERROR} when the deadline passed
     * @throws IllegalArgumentException if {@code deadline} is zero or negative
     * @since 3.4
     */
    default HttpResult<T> deleteBlocking(Duration deadline) {
        return await(withDeadline(delete(), deadline));
    }

    /**
     * Blocking convenience method for HEAD.
     * Blocks until the HEAD completes; see <a href="#blocking">Blocking and interruption</a>.
     *
     * @param additionalHeaders Additional HTTP headers
     * @return Result containing response metadata
     */
    default HttpResult<T> headBlocking(Map<String, String> additionalHeaders) {
        return await(head(additionalHeaders));
    }

    /**
     * Blocking convenience method for HEAD with a deadline.
     * Blocks until the HEAD completes or the deadline passes, whichever comes first; see
     * <a href="#deadline">Waiting without a bound, and the deadline</a>.
     *
     * @param additionalHeaders Additional HTTP headers
     * @param deadline the longest time to wait, see {@link #withDeadline(CompletableFuture, Duration)}
     * @return Result containing response metadata, or a timeout failure of the category
     *         {@link HttpErrorCategory#NETWORK_ERROR} when the deadline passed
     * @throws IllegalArgumentException if {@code deadline} is zero or negative
     * @since 3.4
     */
    default HttpResult<T> headBlocking(Map<String, String> additionalHeaders, Duration deadline) {
        return await(withDeadline(head(additionalHeaders), deadline));
    }

    /**
     * Blocking convenience method for HEAD.
     * Blocks until the HEAD completes; see <a href="#blocking">Blocking and interruption</a>.
     *
     * @return Result containing response metadata
     */
    default HttpResult<T> headBlocking() {
        return await(head());
    }

    /**
     * Blocking convenience method for HEAD with a deadline.
     * Blocks until the HEAD completes or the deadline passes, whichever comes first; see
     * <a href="#deadline">Waiting without a bound, and the deadline</a>.
     *
     * @param deadline the longest time to wait, see {@link #withDeadline(CompletableFuture, Duration)}
     * @return Result containing response metadata, or a timeout failure of the category
     *         {@link HttpErrorCategory#NETWORK_ERROR} when the deadline passed
     * @throws IllegalArgumentException if {@code deadline} is zero or negative
     * @since 3.4
     */
    default HttpResult<T> headBlocking(Duration deadline) {
        return await(withDeadline(head(), deadline));
    }

    /**
     * Blocking convenience method for OPTIONS.
     * Blocks until the OPTIONS completes; see <a href="#blocking">Blocking and interruption</a>.
     *
     * @param additionalHeaders Additional HTTP headers
     * @return Result containing server capabilities
     */
    default HttpResult<T> optionsBlocking(Map<String, String> additionalHeaders) {
        return await(options(additionalHeaders));
    }

    /**
     * Blocking convenience method for OPTIONS with a deadline.
     * Blocks until the OPTIONS completes or the deadline passes, whichever comes first; see
     * <a href="#deadline">Waiting without a bound, and the deadline</a>.
     *
     * @param additionalHeaders Additional HTTP headers
     * @param deadline the longest time to wait, see {@link #withDeadline(CompletableFuture, Duration)}
     * @return Result containing server capabilities, or a timeout failure of the category
     *         {@link HttpErrorCategory#NETWORK_ERROR} when the deadline passed
     * @throws IllegalArgumentException if {@code deadline} is zero or negative
     * @since 3.4
     */
    default HttpResult<T> optionsBlocking(Map<String, String> additionalHeaders, Duration deadline) {
        return await(withDeadline(options(additionalHeaders), deadline));
    }

    /**
     * Blocking convenience method for OPTIONS.
     * Blocks until the OPTIONS completes; see <a href="#blocking">Blocking and interruption</a>.
     *
     * @return Result containing server capabilities
     */
    default HttpResult<T> optionsBlocking() {
        return await(options());
    }

    /**
     * Blocking convenience method for OPTIONS with a deadline.
     * Blocks until the OPTIONS completes or the deadline passes, whichever comes first; see
     * <a href="#deadline">Waiting without a bound, and the deadline</a>.
     *
     * @param deadline the longest time to wait, see {@link #withDeadline(CompletableFuture, Duration)}
     * @return Result containing server capabilities, or a timeout failure of the category
     *         {@link HttpErrorCategory#NETWORK_ERROR} when the deadline passed
     * @throws IllegalArgumentException if {@code deadline} is zero or negative
     * @since 3.4
     */
    default HttpResult<T> optionsBlocking(Duration deadline) {
        return await(withDeadline(options(), deadline));
    }
}
