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
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BiConsumer;
import java.util.function.Supplier;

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
 * <p>A {@code *Blocking()} method that takes no deadline has <strong>no time limit of its own</strong>:
 * it waits until the exchange ends. The only bound is then the read timeout of the
 * {@link de.cuioss.http.client.handler.HttpHandler} behind the adapter ({@code readTimeoutSeconds}),
 * which is the request timeout of the JDK client. What that covers depends on the Java version the
 * client runs on:
 *
 * <ul>
 *   <li><b>Up to Java 25</b> it covers the wait for the response <em>headers</em> only. A server
 *       that sends the headers and then stops sending the body holds the calling thread without
 *       end: measured on Java 25 with a read timeout of one second, the call was still waiting
 *       three seconds after it began and ended only when the server resumed.</li>
 *   <li><b>From Java 26</b> it also covers the body: the same call fails after the read timeout
 *       with a {@code NETWORK_ERROR}.</li>
 * </ul>
 *
 * <p>A caller that must not wait longer than a known time, on any Java version, names a
 * <a href="#deadline">deadline</a>.
 *
 * <h3 id="deadline">Deadline</h3>
 *
 * <p>A deadline bounds one whole call, from sending the request to the complete response, including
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
 * <p>When the deadline passes, the exchange is cancelled and the caller gets a failure result rather
 * than an exception: its message names the timeout, its cause is a {@link HttpTimeoutException} and
 * its category is the retryable {@link HttpErrorCategory#NETWORK_ERROR}, like any other lost
 * exchange. See {@link #withDeadline(CompletableFuture, Duration)} for what the cancellation
 * releases.
 *
 * <p>The deadline lies outside the adapter it bounds. A retrying adapter never sees the timeout:
 * its attempts and pauses all run inside the one deadline, and when that passes the call is
 * cancelled as a whole. So a timeout is never retried by the adapter, although its result answers
 * {@link HttpResult#isRetryable()} with {@code true}; that answer is for the caller, who may start
 * a new call with a new deadline.
 *
 * <h3 id="cancellation">Cancellation</h3>
 *
 * <p>A caller gives up on a call through the future it holds. For the adapters of this library
 * ({@link ETagAwareHttpAdapter}, {@link ResilientHttpAdapter}) and for the future of
 * {@link #withDeadline(CompletableFuture, Duration)}:
 *
 * <ul>
 *   <li><b>The returned future.</b> Every completion of it ends the request in flight, on
 *       whichever redirect hop the exchange is, and on a retrying adapter the pending pause and
 *       every further attempt: {@code cancel(..)} with either argument, {@code complete(..)},
 *       {@code completeExceptionally(..)}, and so {@code orTimeout(..)} and
 *       {@code completeOnTimeout(..)} as well.</li>
 *   <li><b>A stage derived from it</b>, directly or over further stages, such as the result of
 *       {@code thenApply}, {@code thenCompose} or {@code handle}: {@code cancel(true)} ends the
 *       call in the same way, for every other stage derived from the same future too.
 *       {@code cancel(false)} and every other completion of a derived stage, an
 *       {@code orTimeout(..)} on it included, complete that stage only, and the call runs on.
 *       A stage that is done stays out of it for good: {@code cancel(true)} on a stage that
 *       {@code cancel(false)} ended before changes nothing.
 *       Bound such a chain with a deadline, or keep the returned future and complete that.</li>
 * </ul>
 *
 * <p>A derived stage is one the returned future, or a stage derived from it, created: the result
 * of a method called on it. A stage that only takes the future as an argument, such as
 * {@code other.thenCombine(future, ..)}, {@code CompletableFuture.allOf(future)} or
 * {@code anyOf(future)}, and the future of {@code minimalCompletionStage().toCompletableFuture()}
 * do not pass a cancellation on.
 *
 * <p>A cancellation reaches the call the stage was derived from, and no other. A call that is
 * started inside the chain, such as the second one of
 * {@code adapter.get().thenCompose(first -> adapter.post(body))}, belongs to a future of its own:
 * {@code cancel(true)} on the composed stage ends the first call while that is running and leaves
 * the second one alone. Keep the future of the inner call, or bound the chain with a deadline for
 * each call, where the inner call must end too.
 *
 * <p>A call that was ended through a derived stage leaves the returned future cancelled, as a
 * cancellation of that future itself does: {@code isCancelled()} answers {@code true}. A
 * cancellation is a decision of the caller, so it is neither logged nor turned into a failure
 * result. Up to 3.3 an {@link ETagAwareHttpAdapter} call that was ended through a derived stage
 * completed normally instead, with a failure result of the category
 * {@link HttpErrorCategory#CONFIGURATION_ERROR} whose cause was the cancellation, and the adapter
 * logged it as HTTP-200.
 *
 * <p>{@code cancel(true)} on a derived stage completes that stage first, which runs what is
 * chained to it on the calling thread, and cancels the call after that. What is chained to a
 * derived stage must therefore not block, and above all not wait for the returned future: the call
 * is told to stop only once it has returned.
 *
 * <p>The same holds for the returned future itself. What ends the request in flight is an action
 * the adapter chained to that future before it handed it out, and a completion of the future runs
 * its actions one after the other on the completing thread, those of the caller first. A callback
 * of the caller that blocks therefore delays the end of the request for as long as it blocks.
 * Chain a callback that may block with an {@code *Async} method, which leaves the completing
 * thread at once.
 *
 * <pre>{@code
 * CompletableFuture<Optional<User>> user = adapter.get().thenApply(HttpResult::getContent);
 * // Ends the request in flight, although only the derived stage is held
 * user.cancel(true);
 * }</pre>
 *
 * <p>Another implementation of this interface decides this for itself.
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
     * sending the request, waiting for the headers, every redirect hop, receiving the body and, for
     * the future of a retrying adapter, every further attempt and the pauses between them. See
     * <a href="#blocking">Blocking and interruption</a> for why the read timeout of the handler is
     * not such a bound.
     *
     * <p>When the deadline passes first:
     * <ul>
     *   <li>{@code exchange} is cancelled. The adapters of this library pass a cancellation on to
     *       the JDK request in flight, and a pending retry is abandoned. For that request the JDK
     *       client closes the connection (HTTP/1.1) or resets the stream (HTTP/2); it gives no
     *       guarantee about the moment. A redirect hop or a retry attempt that is being started at
     *       the very moment of the cancellation may still go out; it is cancelled as soon as it has
     *       been started.</li>
     *   <li>the returned future then completes <em>normally</em> with a failure result whose
     *       message names the timeout and the deadline, whose cause is a
     *       {@link HttpTimeoutException} and whose category is
     *       {@link HttpErrorCategory#NETWORK_ERROR}, so {@link HttpResult#isRetryable()} answers
     *       {@code true}.</li>
     * </ul>
     *
     * <p>That order holds for the future passed in. Where it is a stage derived from a call, such
     * as {@code adapter.get().thenApply(..)}, the stage is cancelled first, the timeout failure is
     * reported, and the call the stage was derived from is cancelled right after that, as the
     * section on cancellation says for every derived stage.
     *
     * <p>The body is covered as far as the exchange receives it. A response converter whose body
     * handler collects the body ({@code BodyHandlers.ofString()}, {@code ofByteArray()},
     * {@code discarding()}) completes the exchange only with the complete body, so the deadline
     * covers it. A converter whose body handler hands out a stream
     * ({@code BodyHandlers.ofInputStream()}) completes the exchange with the headers; what is read
     * from that stream afterwards is outside the exchange and outside the deadline.
     *
     * <p>Cancelling the returned future cancels {@code exchange} in the same way, and so does every
     * other completion of it and {@code cancel(true)} on a stage derived from it; see
     * <a href="#cancellation">Cancellation</a>. An exchange that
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
     * <p>The exchange passed in is already running, so a deadline this method rejects does not
     * stop it. The {@code *Blocking} variants that take a deadline check it before they send. They
     * start the deadline once the asynchronous method has returned the exchange: what that method
     * does on the calling thread, serialising the request body above all, is not counted.
     *
     * <p>A timeout failure is not a statement about the server: the request may have arrived and
     * taken effect. And after a timeout, what is chained to the returned future runs on the thread
     * on which the JDK fires its timers, as it does for an outcome that arrives just as the
     * deadline passes; keep it short, or chain it with an {@code *Async} method.
     *
     * <p>The same thread ends the exchange when the deadline passes, and that runs what the caller
     * chained to the exchange itself before it reports the timeout. A callback on the exchange
     * that blocks therefore delays the timeout failure for as long as it blocks; chain such a
     * callback with an {@code *Async} method as well.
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
        requirePositive(deadline);

        CompletableFuture<HttpResult<T>> bounded = ExchangeFuture.ofCall();
        AtomicBoolean deadlinePassed = new AtomicBoolean();
        BiConsumer<@Nullable HttpResult<T>, @Nullable Throwable> deliverOutcome = (result, throwable) -> {
            if (throwable == null) {
                bounded.complete(result);
            } else if (deadlinePassed.get() && exchange.isCancelled()) {
                bounded.complete(deadlineExceeded(deadline));
            } else {
                bounded.completeExceptionally(throwable);
            }
        };
        exchange.whenComplete(deliverOutcome);
        // orTimeout removes its scheduled task as soon as the timer completes, so a call that ends
        // in time leaves nothing behind that would keep its result reachable until the deadline.
        // The timer references neither the exchange nor the result.
        CompletableFuture<Void> timer = new CompletableFuture<Void>()
                .orTimeout(timerNanos(deadline), TimeUnit.NANOSECONDS);
        // The timer ends with a TimeoutException when the deadline passes, and with a cancellation
        // when the bounded future ended first. Only the first is the deadline. It is enforced
        // right here, where the timer fires, and not handed to an executor whose backlog would
        // delay it.
        timer.whenComplete((ignoredResult, timerEnd) -> {
            if (timerEnd instanceof TimeoutException) {
                // Cancel first: the completion of the exchange is what completes the bounded
                // future, so a caller is released only once the exchange has been cancelled. That
                // is the future passed in: a call behind a derived stage is cancelled after it.
                deadlinePassed.set(true);
                exchange.cancel(true);
                // An exchange that is done and not cancelled finished by itself at this very
                // moment. Its outcome stands: the timeout must not overtake a result that is
                // already there. It is delivered right here, since the delivery chained above
                // may still wait behind another callback of the exchange; chained to a finished
                // exchange, it runs at once on this thread.
                if (exchange.isCancelled() || !exchange.isDone()) {
                    bounded.complete(deadlineExceeded(deadline));
                } else {
                    exchange.whenComplete(deliverOutcome);
                }
            }
        });
        // However the bounded future ends, nothing may be left running: after an outcome in time
        // the exchange is done and the timer is removed; after a cancellation by the caller the
        // exchange is still in flight and is cancelled.
        bounded.whenComplete((ignoredResult, ignoredFailure) -> {
            timer.cancel(false);
            exchange.cancel(true);
        });
        return bounded;
    }

    /**
     * Rejects a deadline that is missing, zero or negative.
     *
     * @param deadline the deadline to check
     * @throws NullPointerException     if {@code deadline} is {@code null}
     * @throws IllegalArgumentException if {@code deadline} is zero or negative
     */
    private static void requirePositive(Duration deadline) {
        Objects.requireNonNull(deadline, "deadline");
        if (deadline.isZero() || deadline.isNegative()) {
            throw new IllegalArgumentException("deadline must be positive, but was " + deadline);
        }
    }

    /**
     * The deadline in nanoseconds for the timer, at most half the range of nanoseconds (about 146
     * years). The timer of the JDK adds the delay to the current nano time without guarding the
     * sum, so a delay near {@link Long#MAX_VALUE} can overflow and fire at once (read in the
     * sources of Java 25).
     *
     * @param deadline a positive deadline
     * @return the deadline in nanoseconds, at most {@code Long.MAX_VALUE / 2}
     */
    private static long timerNanos(Duration deadline) {
        long longest = Long.MAX_VALUE / 2;
        try {
            return Math.min(deadline.toNanos(), longest);
        } catch (ArithmeticException ignored) {
            return longest;
        }
    }

    /**
     * The failure a call ends with when its deadline passes: retryable, like any lost exchange.
     *
     * @param <T>      Response body type
     * @param deadline the deadline that passed
     * @return the timeout failure
     */
    private static <T> HttpResult<T> deadlineExceeded(Duration deadline) {
        String message = "Request timed out: no complete response within the deadline of " + deadline;
        return HttpResult.failure(message, new HttpTimeoutException(message), HttpErrorCategory.NETWORK_ERROR);
    }

    /**
     * Checks the deadline, then starts the call and awaits it within the deadline. The check comes
     * first so that a rejected deadline sends nothing.
     *
     * @param <T>      Response body type
     * @param deadline the longest time to wait
     * @param call     starts the exchange
     * @return the outcome of the exchange, or the timeout failure
     * @throws IllegalArgumentException if {@code deadline} is zero or negative
     */
    private static <T> HttpResult<T> awaitWithin(Duration deadline, Supplier<CompletableFuture<HttpResult<T>>> call) {
        requirePositive(deadline);
        return await(withDeadline(call.get(), deadline));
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
     * @throws IllegalArgumentException if {@code deadline} is zero or negative; nothing is sent then
     * @since 3.4
     */
    default HttpResult<T> getBlocking(Map<String, String> additionalHeaders, Duration deadline) {
        return awaitWithin(deadline, () -> get(additionalHeaders));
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
     * @throws IllegalArgumentException if {@code deadline} is zero or negative; nothing is sent then
     * @since 3.4
     */
    default HttpResult<T> getBlocking(Duration deadline) {
        return awaitWithin(deadline, this::get);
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
     * @throws IllegalArgumentException if {@code deadline} is zero or negative; nothing is sent then
     * @since 3.4
     */
    default HttpResult<T> postBlocking(@Nullable T requestBody, Map<String, String> additionalHeaders, Duration deadline) {
        return awaitWithin(deadline, () -> post(requestBody, additionalHeaders));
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
     * @throws IllegalArgumentException if {@code deadline} is zero or negative; nothing is sent then
     * @since 3.4
     */
    default HttpResult<T> postBlocking(@Nullable T requestBody, Duration deadline) {
        return awaitWithin(deadline, () -> post(requestBody));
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
     * @throws IllegalArgumentException if {@code deadline} is zero or negative; nothing is sent then
     * @since 3.4
     */
    default HttpResult<T> putBlocking(@Nullable T requestBody, Map<String, String> additionalHeaders, Duration deadline) {
        return awaitWithin(deadline, () -> put(requestBody, additionalHeaders));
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
     * @throws IllegalArgumentException if {@code deadline} is zero or negative; nothing is sent then
     * @since 3.4
     */
    default HttpResult<T> putBlocking(@Nullable T requestBody, Duration deadline) {
        return awaitWithin(deadline, () -> put(requestBody));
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
     * @throws IllegalArgumentException if {@code deadline} is zero or negative; nothing is sent then
     * @since 3.4
     */
    default HttpResult<T> patchBlocking(@Nullable T requestBody, Map<String, String> additionalHeaders, Duration deadline) {
        return awaitWithin(deadline, () -> patch(requestBody, additionalHeaders));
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
     * @throws IllegalArgumentException if {@code deadline} is zero or negative; nothing is sent then
     * @since 3.4
     */
    default HttpResult<T> patchBlocking(@Nullable T requestBody, Duration deadline) {
        return awaitWithin(deadline, () -> patch(requestBody));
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
     * @throws IllegalArgumentException if {@code deadline} is zero or negative; nothing is sent then
     * @since 3.4
     */
    default HttpResult<T> deleteBlocking(Map<String, String> additionalHeaders, Duration deadline) {
        return awaitWithin(deadline, () -> delete(additionalHeaders));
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
     * @throws IllegalArgumentException if {@code deadline} is zero or negative; nothing is sent then
     * @since 3.4
     */
    default HttpResult<T> deleteBlocking(Duration deadline) {
        return awaitWithin(deadline, this::delete);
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
     * @throws IllegalArgumentException if {@code deadline} is zero or negative; nothing is sent then
     * @since 3.4
     */
    default HttpResult<T> headBlocking(Map<String, String> additionalHeaders, Duration deadline) {
        return awaitWithin(deadline, () -> head(additionalHeaders));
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
     * @throws IllegalArgumentException if {@code deadline} is zero or negative; nothing is sent then
     * @since 3.4
     */
    default HttpResult<T> headBlocking(Duration deadline) {
        return awaitWithin(deadline, this::head);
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
     * @throws IllegalArgumentException if {@code deadline} is zero or negative; nothing is sent then
     * @since 3.4
     */
    default HttpResult<T> optionsBlocking(Map<String, String> additionalHeaders, Duration deadline) {
        return awaitWithin(deadline, () -> options(additionalHeaders));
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
     * @throws IllegalArgumentException if {@code deadline} is zero or negative; nothing is sent then
     * @since 3.4
     */
    default HttpResult<T> optionsBlocking(Duration deadline) {
        return awaitWithin(deadline, this::options);
    }
}
