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

import de.cuioss.http.client.ContentType;
import de.cuioss.http.client.converter.HttpResponseConverter;
import de.cuioss.http.client.handler.CallbackThread;
import de.cuioss.http.client.handler.HttpHandler;
import de.cuioss.http.client.handler.RedirectPolicy;
import de.cuioss.http.client.handler.RedirectToTargetDispatcher;
import de.cuioss.http.client.handler.StalledBodyServer;
import de.cuioss.http.client.result.HttpErrorCategory;
import de.cuioss.http.client.result.HttpResult;
import de.cuioss.test.juli.LogAsserts;
import de.cuioss.test.juli.TestLogLevel;
import de.cuioss.test.juli.junit5.EnableTestLogger;
import de.cuioss.test.mockwebserver.EnableMockWebServer;
import de.cuioss.test.mockwebserver.URIBuilder;
import de.cuioss.test.mockwebserver.dispatcher.HttpMethodMapper;
import de.cuioss.test.mockwebserver.dispatcher.ModuleDispatcher;
import de.cuioss.test.mockwebserver.dispatcher.ModuleDispatcherElement;
import mockwebserver3.MockResponse;
import mockwebserver3.RecordedRequest;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;

import java.io.IOException;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.stream.Stream;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.*;

/**
 * What ends the request of an adapter call: a cancellation of the future the call returns, and
 * {@code cancel(true)} on a stage derived from that future, on the first hop and on a redirect
 * hop. Each case runs for every future of this library a caller can hold for a call. The end of a
 * request is the end of the stream its server reads.
 */
@EnableMockWebServer(useHttps = false)
@EnableTestLogger
@DisplayName("HttpAdapter: what ends the request in flight")
class HttpAdapterCancellationTest {

    /** The "Done when" bound: a request that was given up ends within three seconds. */
    private static final long ENDED_WITHIN_SECONDS = 3;

    /** For what a test needs before it acts and what is no bound of its own: reached on a stalled machine alone. */
    private static final long SETUP_SECONDS = 10;

    /** Longer than {@link #OBSERVED_AT_MOST}, so the latch outlasts the observation of a held callback. */
    private static final long CALLBACK_HELD_AT_MOST_SECONDS = 20;

    private static final String BODY_IS_STALLING = "the body is stalling";

    private static final String SERVER_SAW_THE_END = "the server sees the client end the connection";

    private static final String SECOND_HOP_SAW_THE_END = "the server of the second hop sees the client end the connection";

    private static final String ROOT_STILL_ENDS_IT = "the returned future itself still ends the request";

    private static final String REDIRECT_WAS_FOLLOWED = "the redirect was followed and the second hop is stalling";

    private static final String DERIVED_REPORTS_CANCELLATION = "the derived stage reports its cancellation";

    /** Long enough for a cancellation that reached the request to have closed the connection. */
    private static final Duration STILL_RUNNING_FOR = Duration.ofMillis(500);

    /** How long an observation of {@link #STILL_RUNNING_FOR} may take on a stalled machine. */
    private static final Duration OBSERVED_AT_MOST = Duration.ofSeconds(10);

    /** For a test that waits for the retry. */
    private static final RetryConfig SHORT_PAUSE = pausing(Duration.ofMillis(400)).build();

    /** For a test that cancels inside the pause: a machine has to stall this long to outlast it. */
    private static final Duration LONG_PAUSE = Duration.ofSeconds(3);

    /** Far beyond every wait of a test, so the deadline itself never ends a call. */
    private static final Duration DISTANT_DEADLINE = Duration.ofSeconds(30);

    private final RedirectToTargetDispatcher dispatcher = new RedirectToTargetDispatcher();

    private final UnavailableDispatcher unavailable = new UnavailableDispatcher();

    /** The handlers of the running test, closed after it so their clients do not outlive the test. */
    private final List<HttpHandler> handlers = new ArrayList<>();

    @AfterEach
    void closeHandlers() {
        handlers.forEach(HttpHandler::close);
    }

    /**
     * Both dispatchers of the running test. The library asks this method on the test instance that
     * runs, and a method a {@code providerMethod} names on an instance of its own, whose dispatcher
     * the test could not reach.
     */
    public ModuleDispatcherElement getModuleDispatcher() {
        return new BothDispatchers();
    }

    private static RetryConfig.Builder pausing(Duration pause) {
        return RetryConfig.builder().initialDelay(pause).jitter(0.0);
    }

    /** The futures of this library a caller can hold for one GET. */
    enum Call {
        ETAG_AWARE(false, false, (adapter, ignored) -> adapter.get()),
        RESILIENT(true, false, (adapter, retry) -> ResilientHttpAdapter.wrap(adapter, retry).get()),
        WITH_DEADLINE(false, true, (adapter, ignored) -> HttpAdapter.withDeadline(adapter.get(), DISTANT_DEADLINE)),
        RESILIENT_WITH_DEADLINE(true, true, (adapter, retry) -> HttpAdapter.withDeadline(
                ResilientHttpAdapter.wrap(adapter, retry).get(), DISTANT_DEADLINE));

        private final boolean retrying;

        private final boolean bounded;

        private final BiFunction<HttpAdapter<String>, RetryConfig, CompletableFuture<HttpResult<String>>> starter;

        Call(boolean retrying, boolean bounded,
                BiFunction<HttpAdapter<String>, RetryConfig, CompletableFuture<HttpResult<String>>> starter) {
            this.retrying = retrying;
            this.bounded = bounded;
            this.starter = starter;
        }

        CompletableFuture<HttpResult<String>> start(HttpAdapter<String> adapter) {
            return starter.apply(adapter, SHORT_PAUSE);
        }
    }

    static Stream<Call> retryingCalls() {
        return Arrays.stream(Call.values()).filter(call -> call.retrying);
    }

    /** The ways the returned future itself can end before the result is there, cancel(true) aside. */
    enum Completion {
        CANCEL_WITHOUT_INTERRUPT(future -> future.cancel(false)),
        COMPLETE(future -> future.complete(HttpResult.failure("given up", new IllegalStateException("given up"), HttpErrorCategory.NETWORK_ERROR))),
        COMPLETE_EXCEPTIONALLY(future -> future.completeExceptionally(new IllegalStateException("given up"))),
        OR_TIMEOUT(future -> future.orTimeout(100, TimeUnit.MILLISECONDS));

        private final Consumer<CompletableFuture<HttpResult<String>>> end;

        Completion(Consumer<CompletableFuture<HttpResult<String>>> end) {
            this.end = end;
        }
    }

    static Stream<Arguments> callsAndCompletions() {
        return Arrays.stream(Call.values())
                .flatMap(call -> Arrays.stream(Completion.values()).map(completion -> Arguments.of(call, completion)));
    }

    @ParameterizedTest(name = "Every completion of the returned future ends the request ({0}, {1})")
    @MethodSource("callsAndCompletions")
    void completingTheReturnedFutureEndsTheRequest(Call call, Completion completion) throws Exception {
        try (StalledBodyServer server = new StalledBodyServer()) {
            CompletableFuture<HttpResult<String>> future = call.start(adapterFor(server.url()));
            assertTrue(server.headersSent().await(SETUP_SECONDS, TimeUnit.SECONDS), BODY_IS_STALLING);

            completion.end.accept(future);

            assertTrue(server.endedByClient().get(ENDED_WITHIN_SECONDS, TimeUnit.SECONDS), SERVER_SAW_THE_END);
        }
    }

    @ParameterizedTest(name = "cancel(true) on a derived stage ends the request while the body stalls ({0})")
    @EnumSource(Call.class)
    void cancellingDerivedStageEndsTheRequest(Call call) throws Exception {
        try (StalledBodyServer server = new StalledBodyServer()) {
            CompletableFuture<HttpResult<String>> future = call.start(adapterFor(server.url()));
            CompletableFuture<Boolean> derived = future.thenApply(HttpResult::isSuccess);
            assertTrue(server.headersSent().await(SETUP_SECONDS, TimeUnit.SECONDS), BODY_IS_STALLING);

            boolean cancelled = derived.cancel(true);

            assertAll("derived cancellation",
                    () -> assertTrue(cancelled, DERIVED_REPORTS_CANCELLATION),
                    () -> assertTrue(derived.isCancelled(), "the derived stage is cancelled"),
                    () -> assertTrue(server.endedByClient().get(ENDED_WITHIN_SECONDS, TimeUnit.SECONDS),
                            SERVER_SAW_THE_END));
            assertTrue(future.isCancelled(), "the returned future is cancelled and holds no result");
            // Nothing to wait for: the cancellation completes the exchange, and with it every stage
            // of the adapter, on this thread before it returns.
            LogAsserts.assertNoLogMessagePresent(TestLogLevel.ERROR, ETagAwareHttpAdapter.class);
            LogAsserts.assertNoLogMessagePresent(TestLogLevel.WARN, ETagAwareHttpAdapter.class);
        }
    }

    @Test
    @DisplayName("cancel(true) on a derived stage while the response is converted cancels the call for every stage")
    @ModuleDispatcher
    void cancellingDerivedStageWhileTheResponseIsConverted(URIBuilder uriBuilder) throws Exception {
        String url = uriBuilder.addPathSegments(UnavailableDispatcher.BASE.substring(1), UnavailableDispatcher.PATH_OK)
                .build().toString();
        HeldConverter converter = new HeldConverter();
        CompletableFuture<HttpResult<String>> future = adapterFor(url, converter).get();
        CompletableFuture<Boolean> sibling = future.thenApply(HttpResult::isSuccess);
        CompletableFuture<Optional<String>> derived = future.thenApply(HttpResult::getContent);
        unavailable.answerOk.countDown();
        assertTrue(converter.converting.await(SETUP_SECONDS, TimeUnit.SECONDS), "the response is there");

        boolean cancelled = derived.cancel(true);
        converter.proceed.countDown();

        assertTrue(converter.converted.await(SETUP_SECONDS, TimeUnit.SECONDS), "the conversion ran to its end");
        assertAll("call given up during the conversion",
                () -> assertTrue(cancelled, DERIVED_REPORTS_CANCELLATION),
                () -> assertTrue(future.isCancelled(), "the returned future is cancelled"),
                () -> assertTrue(sibling.isCompletedExceptionally(), "no other stage receives the result"));
    }

    @ParameterizedTest(name = "cancel(true) on a derived stage during the pause before a retry abandons the retry ({0})")
    @MethodSource("retryingCalls")
    @ModuleDispatcher
    void cancellingDerivedStageDuringThePauseAbandonsTheRetry(Call call, URIBuilder uriBuilder) throws Exception {
        String url = uriBuilder.addPathSegments(UnavailableDispatcher.BASE.substring(1), "resource").build().toString();
        CountingAdapter adapter = new CountingAdapter(adapterFor(url));
        CompletableFuture<Boolean> derived = call.starter.apply(adapter, pausing(LONG_PAUSE).build())
                .thenApply(HttpResult::isSuccess);
        adapter.awaitOutcomeHandled();

        assertTrue(derived.cancel(true), DERIVED_REPORTS_CANCELLATION);

        // A call that starts now and pauses longer retries after the cancelled one would have.
        // When it has ended, a retry that was not abandoned is due as well.
        HttpResult<String> later = ResilientHttpAdapter
                .wrap(adapter, pausing(LONG_PAUSE.plusMillis(250)).maxAttempts(2).build()).get()
                .get(LONG_PAUSE.toSeconds() + SETUP_SECONDS, TimeUnit.SECONDS);
        assertFalse(later.isSuccess(), "the later call has used up its attempts");
        DueAttempts.awaitMade();
        assertEquals(3, adapter.attempts(), "one attempt of the cancelled call and two of the later one");
    }

    @ParameterizedTest(name = "Without a cancellation the retry follows its pause ({0})")
    @MethodSource("retryingCalls")
    @ModuleDispatcher
    void retryFollowsThePauseWithoutCancellation(Call call, URIBuilder uriBuilder) {
        String url = uriBuilder.addPathSegments(UnavailableDispatcher.BASE.substring(1), "resource").build().toString();

        CompletableFuture<HttpResult<String>> future = call.start(adapterFor(url));

        await().atMost(OBSERVED_AT_MOST).until(() -> unavailable.requests.get() >= 2);
        assertTrue(future.cancel(true), "the call was still retrying");
    }

    /**
     * What ends the request is an action the library chained to the returned future before the
     * caller got it. A completion runs the actions of a future one after the other on the
     * completing thread, the caller's first, so the request ends only when the caller's callback
     * has returned.
     * <p>
     * The test depends on that order, last registered first, which the JDK has and does not
     * promise in its documentation. If it fails on a new JDK with the message below, the order has
     * changed there and not the adapter: the request then ends sooner than documented.
     */
    @ParameterizedTest(name = "A callback on the returned future that blocks delays the end of the request ({0})")
    @EnumSource(Call.class)
    void blockingCallbackOnTheReturnedFutureDelaysTheEndOfTheRequest(Call call) throws Exception {
        try (StalledBodyServer server = new StalledBodyServer()) {
            CompletableFuture<HttpResult<String>> future = call.start(adapterFor(server.url()));
            assertTrue(server.headersSent().await(SETUP_SECONDS, TimeUnit.SECONDS), BODY_IS_STALLING);
            CountDownLatch callbackRuns = new CountDownLatch(1);
            CountDownLatch callbackMayReturn = new CountDownLatch(1);
            future.whenComplete((ignoredResult, ignoredFailure) -> {
                callbackRuns.countDown();
                awaitQuietly(callbackMayReturn);
            });

            CompletableFuture<Boolean> cancelling = CompletableFuture.supplyAsync(() -> future.cancel(true));

            assertTrue(callbackRuns.await(SETUP_SECONDS, TimeUnit.SECONDS), "the caller's callback runs");
            await("the caller's callback holds the end of the request back, because the JDK runs the action "
                    + "registered last first").during(STILL_RUNNING_FOR).atMost(OBSERVED_AT_MOST)
                    .until(() -> !cancelling.isDone() && !server.endedByClient().isDone());
            callbackMayReturn.countDown();
            assertAll("after the callback has returned",
                    () -> assertTrue(cancelling.get(ENDED_WITHIN_SECONDS, TimeUnit.SECONDS), "the cancellation returns"),
                    () -> assertTrue(server.endedByClient().get(ENDED_WITHIN_SECONDS, TimeUnit.SECONDS),
                            SERVER_SAW_THE_END));
        }
    }

    /** Waits for a latch the test releases, for a bounded time, so that a failed test leaves no thread blocked. */
    private static boolean awaitQuietly(CountDownLatch latch) {
        try {
            return latch.await(CALLBACK_HELD_AT_MOST_SECONDS, TimeUnit.SECONDS);
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    @ParameterizedTest(name = "cancel(false) on a derived stage completes that stage only, and the request runs on ({0})")
    @EnumSource(Call.class)
    void cancellingDerivedStageWithoutInterruptLeavesTheRequest(Call call) throws Exception {
        try (StalledBodyServer server = new StalledBodyServer()) {
            CompletableFuture<HttpResult<String>> future = call.start(adapterFor(server.url()));
            CompletableFuture<Boolean> derived = future.thenApply(HttpResult::isSuccess);
            assertTrue(server.headersSent().await(SETUP_SECONDS, TimeUnit.SECONDS), BODY_IS_STALLING);

            assertTrue(derived.cancel(false), DERIVED_REPORTS_CANCELLATION);

            await().during(STILL_RUNNING_FOR).atMost(OBSERVED_AT_MOST)
                    .until(() -> !future.isDone() && !server.endedByClient().isDone());
            future.cancel(true);
            assertTrue(server.endedByClient().get(ENDED_WITHIN_SECONDS, TimeUnit.SECONDS),
                    ROOT_STILL_ENDS_IT);
        }
    }

    @ParameterizedTest(name = "cancel(true) on a derived stage that is cancelled already leaves the request, and a sibling stage receives the response ({0})")
    @EnumSource(Call.class)
    void cancellingCancelledDerivedStageLeavesTheRequest(Call call) throws Exception {
        try (StalledBodyServer server = new StalledBodyServer()) {
            CompletableFuture<HttpResult<String>> future = call.start(adapterFor(server.url()));
            CompletableFuture<Boolean> derived = future.thenApply(HttpResult::isSuccess);
            CompletableFuture<Optional<String>> sibling = future.thenApply(HttpResult::getContent);
            assertTrue(server.headersSent().await(SETUP_SECONDS, TimeUnit.SECONDS), BODY_IS_STALLING);
            assertTrue(derived.cancel(false), DERIVED_REPORTS_CANCELLATION);

            boolean cancelledAgain = derived.cancel(true);

            assertTrue(cancelledAgain, "a cancelled stage answers a further cancellation with true");
            assertFalse(future.isDone(), "the call runs on");
            server.completeBody();
            assertEquals(Optional.of(StalledBodyServer.BODY), sibling.get(ENDED_WITHIN_SECONDS, TimeUnit.SECONDS),
                    "the sibling stage receives the response");
        }
    }

    /** The adapters whose future a caller derives a stage from before it bounds that stage. */
    static Stream<Call> callsWithoutDeadline() {
        return Arrays.stream(Call.values()).filter(call -> !call.bounded);
    }

    @ParameterizedTest(name = "cancel(false) on a derived stage handed to withDeadline leaves the request ({0})")
    @MethodSource("callsWithoutDeadline")
    void cancellingDerivedStageUnderADeadlineWithoutInterruptLeavesTheRequest(Call call) throws Exception {
        try (StalledBodyServer server = new StalledBodyServer()) {
            CompletableFuture<HttpResult<String>> future = call.start(adapterFor(server.url()));
            CompletableFuture<HttpResult<String>> derived = future.thenApply(Function.identity());
            CompletableFuture<HttpResult<String>> bounded = HttpAdapter.withDeadline(derived, DISTANT_DEADLINE);
            assertTrue(server.headersSent().await(SETUP_SECONDS, TimeUnit.SECONDS), BODY_IS_STALLING);

            assertTrue(derived.cancel(false), DERIVED_REPORTS_CANCELLATION);

            assertTrue(bounded.isCompletedExceptionally(), "the bounded future reports the end of its exchange");
            assertFalse(future.isDone(), "the call runs on");
            server.completeBody();
            assertEquals(Optional.of(StalledBodyServer.BODY),
                    future.get(ENDED_WITHIN_SECONDS, TimeUnit.SECONDS).getContent(),
                    "the call completes with the response");
        }
    }

    @ParameterizedTest(name = "A deadline that passes on a derived stage ends the request ({0})")
    @MethodSource("callsWithoutDeadline")
    void deadlineOnDerivedStageEndsTheRequest(Call call) throws Exception {
        try (StalledBodyServer server = new StalledBodyServer()) {
            CompletableFuture<HttpResult<String>> future = call.start(adapterFor(server.url()));
            assertTrue(server.headersSent().await(SETUP_SECONDS, TimeUnit.SECONDS), BODY_IS_STALLING);
            // The deadline starts once the body is stalling, so a slow start of the request is
            // not taken for it.
            CompletableFuture<HttpResult<String>> bounded = HttpAdapter.withDeadline(
                    future.thenApply(Function.identity()), STILL_RUNNING_FOR);

            HttpResult<String> result = bounded.get(SETUP_SECONDS, TimeUnit.SECONDS);

            // The thread that reports the timeout cancels the derived stage first and the call
            // after it, so the call is waited for and not read at once.
            assertAll("deadline on a derived stage",
                    () -> assertEquals(Optional.of(HttpErrorCategory.NETWORK_ERROR), result.getErrorCategory()),
                    () -> assertThrows(CancellationException.class,
                            () -> future.get(ENDED_WITHIN_SECONDS, TimeUnit.SECONDS), "the call is cancelled"),
                    () -> assertTrue(server.endedByClient().get(ENDED_WITHIN_SECONDS, TimeUnit.SECONDS),
                            SERVER_SAW_THE_END));
        }
    }

    /**
     * A failure of the converter and the record the adapter writes for it while the call is still
     * wanted.
     */
    record ConversionFailure(String identifier, TestLogLevel level, RuntimeException failure) {

        @Override
        public String toString() {
            return identifier;
        }
    }

    static Stream<ConversionFailure> conversionFailures() {
        return Stream.of(
                new ConversionFailure("HTTP-114", TestLogLevel.WARN,
                        new CompletionException(new IOException("conversion lost the stream"))),
                new ConversionFailure("HTTP-200", TestLogLevel.ERROR, new IllegalStateException("conversion failed")));
    }

    @ParameterizedTest(name = "A call given up while the response is converted is not logged as {0}")
    @MethodSource("conversionFailures")
    @ModuleDispatcher
    void callGivenUpWhileTheConverterRunsIsNotLogged(ConversionFailure conversion, URIBuilder uriBuilder)
            throws Exception {
        String url = uriBuilder.addPathSegments(UnavailableDispatcher.BASE.substring(1), UnavailableDispatcher.PATH_OK)
                .build().toString();
        HeldConverter converter = new HeldConverter(conversion.failure());
        CompletableFuture<HttpResult<String>> future = adapterFor(url, converter).get();
        unavailable.answerOk.countDown();
        assertTrue(converter.converting.await(SETUP_SECONDS, TimeUnit.SECONDS), "the response is there");

        assertTrue(future.cancel(true), "the caller gives the call up");
        converter.proceed.countDown();

        assertTrue(converter.converted.await(SETUP_SECONDS, TimeUnit.SECONDS), "the conversion ran to its end");
        converter.thread.awaitReturn();
        LogAsserts.assertNoLogMessagePresent(conversion.level(), ETagAwareHttpAdapter.class);
    }

    @ParameterizedTest(name = "A conversion that fails for a call nobody gave up is logged as {0}")
    @MethodSource("conversionFailures")
    @ModuleDispatcher
    void failedConversionOfARunningCallIsLogged(ConversionFailure conversion, URIBuilder uriBuilder) throws Exception {
        String url = uriBuilder.addPathSegments(UnavailableDispatcher.BASE.substring(1), UnavailableDispatcher.PATH_OK)
                .build().toString();
        HeldConverter converter = new HeldConverter(conversion.failure());
        converter.proceed.countDown();
        unavailable.answerOk.countDown();

        HttpResult<String> result = adapterFor(url, converter).get().get(SETUP_SECONDS, TimeUnit.SECONDS);

        assertFalse(result.isSuccess(), "the call fails");
        LogAsserts.assertSingleLogMessagePresentContaining(conversion.level(), conversion.identifier());
    }

    @ParameterizedTest(name = "cancel(true) on a derived stage that outlives the call cancels that stage alone ({0})")
    @EnumSource(Call.class)
    void cancellingDerivedStageAfterTheCallHasEnded(Call call) throws Exception {
        try (StalledBodyServer server = new StalledBodyServer()) {
            CompletableFuture<HttpResult<String>> future = call.start(adapterFor(server.url()));
            CompletableFuture<String> outliving = future.thenCompose(ignored -> new CompletableFuture<>());
            assertTrue(server.headersSent().await(SETUP_SECONDS, TimeUnit.SECONDS), BODY_IS_STALLING);
            future.complete(HttpResult.failure("given up", new IllegalStateException("given up"),
                    HttpErrorCategory.NETWORK_ERROR));

            boolean cancelled = outliving.cancel(true);

            assertAll("after the call",
                    () -> assertTrue(cancelled, DERIVED_REPORTS_CANCELLATION),
                    () -> assertFalse(future.isCancelled(), "the call keeps the outcome it ended with"),
                    () -> assertTrue(server.endedByClient().get(ENDED_WITHIN_SECONDS, TimeUnit.SECONDS),
                            SERVER_SAW_THE_END));
        }
    }

    @ParameterizedTest(name = "cancel(true) on a derived stage that is done already leaves the request alone ({0})")
    @EnumSource(Call.class)
    void cancellingCompletedDerivedStageLeavesTheRequest(Call call) throws Exception {
        try (StalledBodyServer server = new StalledBodyServer()) {
            CompletableFuture<HttpResult<String>> future = call.start(adapterFor(server.url()));
            CompletableFuture<Boolean> derived = future.thenApply(HttpResult::isSuccess);
            assertTrue(server.headersSent().await(SETUP_SECONDS, TimeUnit.SECONDS), BODY_IS_STALLING);
            derived.complete(false);

            assertFalse(derived.cancel(true), "a completed stage is not cancelled");

            await().during(STILL_RUNNING_FOR).atMost(OBSERVED_AT_MOST)
                    .until(() -> !future.isDone() && !server.endedByClient().isDone());
            future.cancel(true);
            assertTrue(server.endedByClient().get(ENDED_WITHIN_SECONDS, TimeUnit.SECONDS),
                    ROOT_STILL_ENDS_IT);
        }
    }

    @ParameterizedTest(name = "Cancelling after a redirect was followed ends the second hop ({0})")
    @EnumSource(Call.class)
    @ModuleDispatcher
    void cancellingAfterTheRedirectEndsTheSecondHop(Call call, URIBuilder uriBuilder) throws Exception {
        try (StalledBodyServer target = new StalledBodyServer()) {
            dispatcher.redirectTo(target.url());
            CompletableFuture<HttpResult<String>> future = call.start(
                    adapterFor(redirectingUrl(uriBuilder, RedirectToTargetDispatcher.PATH_AT_ONCE)));
            assertTrue(target.headersSent().await(SETUP_SECONDS, TimeUnit.SECONDS),
                    REDIRECT_WAS_FOLLOWED);

            future.cancel(true);

            assertTrue(target.endedByClient().get(ENDED_WITHIN_SECONDS, TimeUnit.SECONDS),
                    SECOND_HOP_SAW_THE_END);
        }
    }

    @ParameterizedTest(name = "cancel(true) on a derived stage after a redirect was followed ends the second hop ({0})")
    @EnumSource(Call.class)
    @ModuleDispatcher
    void cancellingDerivedStageAfterTheRedirectEndsTheSecondHop(Call call, URIBuilder uriBuilder) throws Exception {
        try (StalledBodyServer target = new StalledBodyServer()) {
            dispatcher.redirectTo(target.url());
            CompletableFuture<Optional<String>> derived = call.start(adapterFor(redirectingUrl(uriBuilder, RedirectToTargetDispatcher.PATH_AT_ONCE)))
                    .thenApply(HttpResult::getContent);
            assertTrue(target.headersSent().await(SETUP_SECONDS, TimeUnit.SECONDS),
                    REDIRECT_WAS_FOLLOWED);

            derived.cancel(true);

            assertTrue(target.endedByClient().get(ENDED_WITHIN_SECONDS, TimeUnit.SECONDS),
                    SECOND_HOP_SAW_THE_END);
        }
    }

    /**
     * Two things keep the redirect from being followed, and either alone would: the cancellation
     * reaches the first hop, whose response then never arrives, and an exchange that has ended
     * issues no further hop. The test shows the first: once the server of the first hop has seen
     * the end of the connection, no redirect response can reach the client any more.
     */
    @ParameterizedTest(name = "A call cancelled before the redirect response arrives follows no redirect ({0})")
    @EnumSource(Call.class)
    void cancellingBeforeTheRedirectResponseFollowsNoRedirect(Call call) throws Exception {
        try (StalledBodyServer target = new StalledBodyServer();
             StalledBodyServer firstHop = StalledBodyServer.withholdingTheResponse()) {
            CompletableFuture<HttpResult<String>> future = call.start(adapterFor(firstHop.url()));
            assertTrue(firstHop.requestArrived().await(SETUP_SECONDS, TimeUnit.SECONDS),
                    "the first hop is waiting for its response");

            future.cancel(true);

            assertTrue(future.isCancelled(), "the call is cancelled");
            assertTrue(firstHop.endedByClient().get(ENDED_WITHIN_SECONDS, TimeUnit.SECONDS), SERVER_SAW_THE_END);
            firstHop.redirectToIfStillConnected(target.url());
            assertEquals(0, target.connectionsSoFar(), "the redirect is not followed");
        }
    }

    private static String redirectingUrl(URIBuilder uriBuilder, String path) {
        return uriBuilder.addPathSegments(RedirectToTargetDispatcher.BASE.substring(1), path).build().toString();
    }

    private HttpAdapter<String> adapterFor(String url) {
        return adapterFor(url, new StringResponseConverter());
    }

    private HttpAdapter<String> adapterFor(String url, HttpResponseConverter<String> converter) {
        HttpHandler handler = HttpHandler.builder()
                .url(url)
                .allowInsecureHttp(true)
                .redirectPolicy(RedirectPolicy.builder().allowedHosts(List.of(StalledBodyServer.HOST)).build())
                .build();
        handlers.add(handler);
        return ETagAwareHttpAdapter.<String>builder()
                .httpHandler(handler)
                .responseConverter(converter)
                .build();
    }

    /** Hands a request on to the dispatcher it is for. */
    private final class BothDispatchers implements ModuleDispatcherElement {

        @Override
        public Optional<MockResponse> handleGet(RecordedRequest request) {
            return request.getUrl().encodedPath().startsWith(UnavailableDispatcher.BASE)
                    ? unavailable.handleGet(request)
                    : dispatcher.element().handleGet(request);
        }

        @Override
        public String getBaseUrl() {
            return "/";
        }

        @Override
        public Set<HttpMethodMapper> supportedMethods() {
            return Set.of(HttpMethodMapper.GET);
        }
    }

    /**
     * Answers a GET with a 503, or with a 200 and a body below {@link #PATH_OK}, and counts the
     * requests. The 200 waits for {@link #answerOk}: a response that is there before the adapter has
     * chained its conversion is converted on the thread of the test.
     */
    static final class UnavailableDispatcher implements ModuleDispatcherElement {

        static final String BASE = "/unavailable";

        static final String PATH_OK = "ok";

        final AtomicInteger requests = new AtomicInteger();

        final CountDownLatch answerOk = new CountDownLatch(1);

        @Override
        public Optional<MockResponse> handleGet(RecordedRequest request) {
            requests.incrementAndGet();
            if (request.getUrl().encodedPath().endsWith(PATH_OK) && awaitQuietly(answerOk)) {
                return Optional.of(new MockResponse.Builder().code(200).body("content").build());
            }
            return Optional.of(new MockResponse.Builder().code(503).build());
        }

        @Override
        public String getBaseUrl() {
            return BASE;
        }

        @Override
        public Set<HttpMethodMapper> supportedMethods() {
            return Set.of(HttpMethodMapper.GET);
        }
    }

    /** Holds the conversion of a response back until the test lets it proceed. */
    private static final class HeldConverter implements HttpResponseConverter<String> {

        final CountDownLatch converting = new CountDownLatch(1);
        final CountDownLatch proceed = new CountDownLatch(1);
        final CountDownLatch converted = new CountDownLatch(1);

        /** The thread the adapter converts on, which also writes the record of a failed conversion. */
        final CallbackThread thread = new CallbackThread();

        /** What the conversion ends with once it may proceed, or {@code null} for the content. */
        private final @Nullable RuntimeException failure;

        HeldConverter() {
            this(null);
        }

        HeldConverter(@Nullable RuntimeException failure) {
            this.failure = failure;
        }

        @Override
        public Optional<String> convert(@Nullable Object rawContent) {
            thread.entered();
            converting.countDown();
            try {
                if (!proceed.await(CALLBACK_HELD_AT_MOST_SECONDS, TimeUnit.SECONDS)) {
                    return Optional.empty();
                }
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            } finally {
                converted.countDown();
            }
            if (failure != null) {
                throw failure;
            }
            return Optional.ofNullable(rawContent).map(Object::toString);
        }

        @Override
        public HttpResponse.BodyHandler<String> getBodyHandler() {
            return HttpResponse.BodyHandlers.ofString();
        }

        @Override
        public ContentType contentType() {
            return ContentType.TEXT_PLAIN;
        }
    }

    private static final class StringResponseConverter implements HttpResponseConverter<String> {

        @Override
        public Optional<String> convert(@Nullable Object rawContent) {
            return rawContent == null ? Optional.empty() : Optional.of(rawContent.toString());
        }

        @Override
        public HttpResponse.BodyHandler<String> getBodyHandler() {
            return HttpResponse.BodyHandlers.ofString();
        }

        @Override
        public ContentType contentType() {
            return ContentType.TEXT_PLAIN;
        }
    }
}
