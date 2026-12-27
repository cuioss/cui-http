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
package de.cuioss.http.client.handler;

import de.cuioss.test.mockwebserver.EnableMockWebServer;
import de.cuioss.test.mockwebserver.URIBuilder;
import de.cuioss.test.mockwebserver.dispatcher.ModuleDispatcher;
import de.cuioss.test.mockwebserver.dispatcher.ModuleDispatcherElement;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Isolated;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.net.Proxy;
import java.net.ProxySelector;
import java.net.SocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpHeaders;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.UnaryOperator;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.*;

/**
 * What ends the request of {@link HttpHandler#sendAsync}: every completion of the future it
 * returns, and {@code cancel(true)} on a stage derived from that future, on the first hop and on a
 * redirect hop. The end of a request is the end of the stream its server reads.
 */
@Isolated("replaces the default ProxySelector of the JVM")
@EnableMockWebServer(useHttps = false)
@DisplayName("HttpHandler.sendAsync: what ends the request in flight")
class HttpHandlerCancellationTest {

    /** The "Done when" bound: a request that was given up ends within three seconds. */
    private static final long ENDED_WITHIN_SECONDS = 3;

    /** For what a test needs before it acts and what is no bound of its own: reached on a stalled machine alone. */
    private static final long SETUP_SECONDS = 10;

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

    private final RedirectToTargetDispatcher dispatcher = new RedirectToTargetDispatcher();

    /** The handler of the running test, closed after it so its client does not outlive the test. */
    private @Nullable HttpHandler handler;

    @AfterEach
    void closeHandler() {
        if (handler != null) {
            handler.close();
        }
    }

    public ModuleDispatcherElement getModuleDispatcher() {
        return dispatcher.element();
    }

    /** The ways a caller derives a stage from the future of {@code sendAsync}. */
    enum Derivation {
        THEN_APPLY(exchange -> exchange.thenApply(response -> response)),
        THEN_COMPOSE(exchange -> exchange.thenCompose(CompletableFuture::completedFuture)),
        SECOND_STAGE(exchange -> exchange.handle((response, ignored) -> response).thenApply(response -> response)),
        ASYNC_STAGE(exchange -> exchange.thenApplyAsync(response -> response)),
        COPY(CompletableFuture::copy);

        private final UnaryOperator<CompletableFuture<HttpResponse<String>>> derive;

        Derivation(UnaryOperator<CompletableFuture<HttpResponse<String>>> derive) {
            this.derive = derive;
        }
    }

    /** The ways the returned future itself can end before the response is there. */
    enum Completion {
        CANCEL_WITH_INTERRUPT(exchange -> exchange.cancel(true)),
        CANCEL_WITHOUT_INTERRUPT(exchange -> exchange.cancel(false)),
        COMPLETE(exchange -> exchange.complete(null)),
        COMPLETE_EXCEPTIONALLY(exchange -> exchange.completeExceptionally(new IllegalStateException("given up"))),
        OR_TIMEOUT(exchange -> exchange.orTimeout(100, TimeUnit.MILLISECONDS)),
        COMPLETE_ON_TIMEOUT(exchange -> exchange.completeOnTimeout(null, 100, TimeUnit.MILLISECONDS));

        private final Consumer<CompletableFuture<HttpResponse<String>>> end;

        Completion(Consumer<CompletableFuture<HttpResponse<String>>> end) {
            this.end = end;
        }
    }

    @ParameterizedTest(name = "cancel(true) on a derived stage ends the request while the body stalls ({0})")
    @EnumSource(Derivation.class)
    void cancellingDerivedStageEndsTheRequest(Derivation derivation) throws Exception {
        try (StalledBodyServer server = new StalledBodyServer()) {
            CompletableFuture<HttpResponse<String>> exchange = sendAsync(server.url());
            CompletableFuture<HttpResponse<String>> derived = derivation.derive.apply(exchange);
            assertTrue(server.headersSent().await(SETUP_SECONDS, TimeUnit.SECONDS), BODY_IS_STALLING);

            boolean cancelled = derived.cancel(true);

            assertAll("derived cancellation",
                    () -> assertTrue(cancelled, DERIVED_REPORTS_CANCELLATION),
                    () -> assertTrue(derived.isCancelled(), "the derived stage is cancelled"),
                    () -> assertTrue(exchange.isCancelled(), "the exchange is cancelled with it"),
                    () -> assertTrue(server.endedByClient().get(ENDED_WITHIN_SECONDS, TimeUnit.SECONDS),
                            SERVER_SAW_THE_END));
        }
    }

    @Test
    @DisplayName("cancel(false) on a derived stage completes that stage only, and the request runs on")
    void cancellingDerivedStageWithoutInterruptLeavesTheRequest() throws Exception {
        try (StalledBodyServer server = new StalledBodyServer()) {
            CompletableFuture<HttpResponse<String>> exchange = sendAsync(server.url());
            CompletableFuture<Integer> derived = exchange.thenApply(HttpResponse::statusCode);
            assertTrue(server.headersSent().await(SETUP_SECONDS, TimeUnit.SECONDS), BODY_IS_STALLING);

            assertTrue(derived.cancel(false), DERIVED_REPORTS_CANCELLATION);

            await().during(STILL_RUNNING_FOR).atMost(OBSERVED_AT_MOST)
                    .until(() -> !exchange.isDone() && !server.endedByClient().isDone());
            exchange.cancel(true);
            assertTrue(server.endedByClient().get(ENDED_WITHIN_SECONDS, TimeUnit.SECONDS),
                    ROOT_STILL_ENDS_IT);
        }
    }

    @Test
    @DisplayName("cancel(true) on a derived stage that is done already leaves the request alone")
    void cancellingCompletedDerivedStageLeavesTheRequest() throws Exception {
        try (StalledBodyServer server = new StalledBodyServer()) {
            CompletableFuture<HttpResponse<String>> exchange = sendAsync(server.url());
            CompletableFuture<Integer> derived = exchange.thenApply(HttpResponse::statusCode);
            assertTrue(server.headersSent().await(SETUP_SECONDS, TimeUnit.SECONDS), BODY_IS_STALLING);
            derived.complete(200);

            assertFalse(derived.cancel(true), "a completed stage is not cancelled");

            await().during(STILL_RUNNING_FOR).atMost(OBSERVED_AT_MOST)
                    .until(() -> !exchange.isDone() && !server.endedByClient().isDone());
            exchange.cancel(true);
            assertTrue(server.endedByClient().get(ENDED_WITHIN_SECONDS, TimeUnit.SECONDS),
                    ROOT_STILL_ENDS_IT);
        }
    }

    @ParameterizedTest(name = "cancel(true) on a derived stage that is cancelled already leaves the request, and a sibling stage receives the response ({0})")
    @EnumSource(Derivation.class)
    void cancellingCancelledDerivedStageLeavesTheRequest(Derivation derivation) throws Exception {
        try (StalledBodyServer server = new StalledBodyServer()) {
            CompletableFuture<HttpResponse<String>> exchange = sendAsync(server.url());
            CompletableFuture<HttpResponse<String>> derived = derivation.derive.apply(exchange);
            CompletableFuture<String> sibling = exchange.thenApply(HttpResponse::body);
            assertTrue(server.headersSent().await(SETUP_SECONDS, TimeUnit.SECONDS), BODY_IS_STALLING);
            assertTrue(derived.cancel(false), DERIVED_REPORTS_CANCELLATION);

            boolean cancelledAgain = derived.cancel(true);

            assertTrue(cancelledAgain, "a cancelled stage answers a further cancellation with true");
            assertFalse(exchange.isDone(), "the exchange runs on");
            server.completeBody();
            assertEquals(StalledBodyServer.BODY, sibling.get(ENDED_WITHIN_SECONDS, TimeUnit.SECONDS),
                    "the sibling stage receives the response");
        }
    }

    @Test
    @DisplayName("cancel(true) on a derived stage that outlives the exchange cancels that stage alone")
    void cancellingDerivedStageAfterTheExchangeHasEnded() throws Exception {
        try (StalledBodyServer server = new StalledBodyServer()) {
            CompletableFuture<HttpResponse<String>> exchange = sendAsync(server.url());
            CompletableFuture<String> outliving = exchange.thenCompose(ignored -> new CompletableFuture<>());
            assertTrue(server.headersSent().await(SETUP_SECONDS, TimeUnit.SECONDS), BODY_IS_STALLING);
            exchange.complete(null);

            boolean cancelled = outliving.cancel(true);

            assertAll("after the exchange",
                    () -> assertTrue(cancelled, DERIVED_REPORTS_CANCELLATION),
                    () -> assertFalse(exchange.isCancelled(), "the exchange keeps the outcome it ended with"),
                    () -> assertTrue(server.endedByClient().get(ENDED_WITHIN_SECONDS, TimeUnit.SECONDS),
                            SERVER_SAW_THE_END));
        }
    }

    @Test
    @DisplayName("A timeout on a copy of the returned future ends the wait, and the request runs on")
    void timeoutOnCopyLeavesTheRequest() throws Exception {
        try (StalledBodyServer server = new StalledBodyServer()) {
            CompletableFuture<HttpResponse<String>> exchange = sendAsync(server.url());
            CompletableFuture<HttpResponse<String>> waiting = exchange.copy().orTimeout(100, TimeUnit.MILLISECONDS);
            assertTrue(server.headersSent().await(SETUP_SECONDS, TimeUnit.SECONDS), BODY_IS_STALLING);

            ExecutionException timedOut = assertThrows(ExecutionException.class,
                    () -> waiting.get(SETUP_SECONDS, TimeUnit.SECONDS));

            assertInstanceOf(TimeoutException.class, timedOut.getCause(), "the copy ends with its timeout");
            await().during(STILL_RUNNING_FOR).atMost(OBSERVED_AT_MOST)
                    .until(() -> !exchange.isDone() && !server.endedByClient().isDone());
            exchange.cancel(true);
            assertTrue(server.endedByClient().get(ENDED_WITHIN_SECONDS, TimeUnit.SECONDS),
                    ROOT_STILL_ENDS_IT);
        }
    }

    @ParameterizedTest(name = "Every completion of the returned future ends the request ({0})")
    @EnumSource(Completion.class)
    void completingTheReturnedFutureEndsTheRequest(Completion completion) throws Exception {
        try (StalledBodyServer server = new StalledBodyServer()) {
            CompletableFuture<HttpResponse<String>> exchange = sendAsync(server.url());
            assertTrue(server.headersSent().await(SETUP_SECONDS, TimeUnit.SECONDS), BODY_IS_STALLING);

            completion.end.accept(exchange);

            assertTrue(server.endedByClient().get(ENDED_WITHIN_SECONDS, TimeUnit.SECONDS),
                    SERVER_SAW_THE_END);
        }
    }

    @ParameterizedTest(name = "Cancelling after a redirect was followed ends the second hop (through a derived stage: {0})")
    @ValueSource(booleans = {false, true})
    @ModuleDispatcher
    void cancellingAfterTheRedirectEndsTheSecondHop(boolean throughDerivedStage, URIBuilder uriBuilder)
            throws Exception {
        try (StalledBodyServer target = new StalledBodyServer()) {
            dispatcher.redirectTo(target.url());
            CompletableFuture<HttpResponse<String>> exchange = sendAsync(
                    redirectingUrl(uriBuilder, RedirectToTargetDispatcher.PATH_AT_ONCE));
            CompletableFuture<?> held = throughDerivedStage ? exchange.thenApply(HttpResponse::body) : exchange;
            assertTrue(target.headersSent().await(SETUP_SECONDS, TimeUnit.SECONDS),
                    REDIRECT_WAS_FOLLOWED);

            held.cancel(true);

            assertAll("second hop",
                    () -> assertTrue(exchange.isCancelled(), "the exchange is cancelled"),
                    () -> assertTrue(target.endedByClient().get(ENDED_WITHIN_SECONDS, TimeUnit.SECONDS),
                            SECOND_HOP_SAW_THE_END));
        }
    }

    /** Enough races for a cancellation to pass between the check and the completion of another. */
    private static final int RACES_FOR_THE_STAGE = 200;

    /**
     * The case of interest is the cancellation that finds the stage pending and is overtaken before
     * it completes it. No test can force it, see {@link RacingCompletions}, so the test does not
     * claim to have met it: it repeats the race and asserts what must hold whoever wins.
     */
    @Test
    @DisplayName("A cancel(true) reaches the exchange only when it was the one that ended the derived stage")
    void cancellationThatDidNotEndTheStageLeavesTheExchange() throws Exception {
        try (StalledBodyServer server = new StalledBodyServer(); RacingCompletions race = new RacingCompletions()) {
            HttpHandler stalled = handlerFor(server.url());
            CompletableFuture<HttpResponse<String>> exchange = sendAsync(stalled);
            for (int repetition = 0; repetition < RACES_FOR_THE_STAGE; repetition++) {
                boolean endedElsewhere = race.otherCompletionEnded(exchange.thenApply(HttpResponse::body));

                assertEquals(!endedElsewhere, exchange.isCancelled(),
                        "the exchange is cancelled by the cancellation that ended the stage alone, repetition " + repetition);
                if (exchange.isDone()) {
                    exchange = sendAsync(stalled);
                }
            }
            exchange.cancel(true);
        }
    }

    /**
     * Two things keep the redirect from being followed, and either alone would: the cancellation
     * reaches the first hop, whose response then never arrives, and an exchange that has ended
     * issues no further hop. The test shows the first: once the server of the first hop has seen
     * the end of the connection, no redirect response can reach the client any more.
     */
    @ParameterizedTest(name = "An exchange cancelled before the redirect response arrives follows no redirect (through a derived stage: {0})")
    @ValueSource(booleans = {false, true})
    void cancellingBeforeTheRedirectResponseFollowsNoRedirect(boolean throughDerivedStage) throws Exception {
        try (StalledBodyServer target = new StalledBodyServer();
             StalledBodyServer firstHop = StalledBodyServer.withholdingTheResponse()) {
            CompletableFuture<HttpResponse<String>> exchange = sendAsync(firstHop.url());
            CompletableFuture<?> held = throughDerivedStage ? exchange.thenApply(HttpResponse::body) : exchange;
            assertTrue(firstHop.requestArrived().await(SETUP_SECONDS, TimeUnit.SECONDS),
                    "the first hop is waiting for its response");

            held.cancel(true);

            assertTrue(exchange.isCancelled(), "the exchange is cancelled");
            assertTrue(firstHop.endedByClient().get(ENDED_WITHIN_SECONDS, TimeUnit.SECONDS), SERVER_SAW_THE_END);
            firstHop.redirectToIfStillConnected(target.url());
            assertEquals(0, target.connectionsSoFar(), "the redirect is not followed");
        }
    }

    /** The counterpart: the same first hop, whose redirect response the client receives. */
    @Test
    @DisplayName("An exchange that is not cancelled follows the redirect the first hop answers with")
    void exchangeThatRunsOnFollowsTheRedirectOfTheFirstHop() throws Exception {
        try (StalledBodyServer target = new StalledBodyServer();
             StalledBodyServer firstHop = StalledBodyServer.withholdingTheResponse()) {
            CompletableFuture<HttpResponse<String>> exchange = sendAsync(firstHop.url());
            assertTrue(firstHop.requestArrived().await(SETUP_SECONDS, TimeUnit.SECONDS),
                    "the first hop is waiting for its response");

            firstHop.redirectTo(target.url());

            assertTrue(target.headersSent().await(SETUP_SECONDS, TimeUnit.SECONDS), REDIRECT_WAS_FOLLOWED);
            assertEquals(1, target.connectionsSoFar(), "the redirect is followed once");
            exchange.cancel(true);
        }
    }

    /**
     * The second of the two alone: the first hop has delivered its redirect response, so no
     * cancellation can reach it any more, and the exchange ends while the handler works out the
     * next hop. The request the test hands in ends the exchange when the handler reads its URI
     * for that hop. What keeps the redirect from being followed is then only that an exchange
     * that has ended issues no further hop.
     * <p>
     * The next hop would be started on the thread that reads the URI, so the test waits until that
     * thread has left the handler. By then the client has asked for the proxy of every hop it
     * starts, see {@link #runningExchangeFollowsTheRedirect(URIBuilder)}.
     */
    @ParameterizedTest(name = "An exchange that ends while the redirect response is processed follows no redirect ({0})")
    @EnumSource(value = Completion.class, names = {"CANCEL_WITH_INTERRUPT", "CANCEL_WITHOUT_INTERRUPT", "COMPLETE",
            "COMPLETE_EXCEPTIONALLY"})
    @ModuleDispatcher
    void endingWhileTheRedirectResponseIsProcessedFollowsNoRedirect(Completion completion, URIBuilder uriBuilder)
            throws Exception {
        ProxySelector systemSelector = ProxySelector.getDefault();
        RecordingProxySelector asked = new RecordingProxySelector(systemSelector);
        ProxySelector.setDefault(asked);
        try (StalledBodyServer target = new StalledBodyServer()) {
            dispatcher.redirectTo(target.url());
            String start = redirectingUrl(uriBuilder, RedirectToTargetDispatcher.PATH_HELD);
            HttpHandler redirecting = handlerFor(start);
            HookedRequest request = new HookedRequest(redirecting.requestBuilder().GET().build());
            CompletableFuture<HttpResponse<String>> exchange = redirecting.sendAsync(request,
                    HttpResponse.BodyHandlers.ofString());
            assertTrue(dispatcher.heldRequestArrived().await(SETUP_SECONDS, TimeUnit.SECONDS),
                    "the first hop is waiting for its response");

            request.onNextRead(() -> completion.end.accept(exchange));
            dispatcher.releaseHeld();

            assertTrue(request.hookRan.await(SETUP_SECONDS, TimeUnit.SECONDS),
                    "the handler read the request for the next hop, and the exchange ended there");
            request.reader.awaitReturn();
            assertAll("first hop alone",
                    () -> assertTrue(asked.uris().contains(URI.create(start)), "the client started the first hop"),
                    () -> assertFalse(asked.uris().contains(URI.create(target.url())),
                            "the client did not start the second"),
                    () -> assertEquals(0, target.connectionsSoFar(), "the target sees no connection"));
        } finally {
            ProxySelector.setDefault(systemSelector);
        }
    }

    /**
     * The counterpart: an exchange that runs on follows the redirect, and the proxy selector the
     * test above reads has been asked for both hops once the thread has left the handler.
     */
    @Test
    @DisplayName("An exchange that runs on follows the redirect, and the client is asked for both hops")
    @ModuleDispatcher
    void runningExchangeFollowsTheRedirect(URIBuilder uriBuilder) throws Exception {
        ProxySelector systemSelector = ProxySelector.getDefault();
        RecordingProxySelector asked = new RecordingProxySelector(systemSelector);
        ProxySelector.setDefault(asked);
        try (StalledBodyServer target = new StalledBodyServer()) {
            dispatcher.redirectTo(target.url());
            String start = redirectingUrl(uriBuilder, RedirectToTargetDispatcher.PATH_HELD);
            HttpHandler redirecting = handlerFor(start);
            HookedRequest request = new HookedRequest(redirecting.requestBuilder().GET().build());

            CompletableFuture<HttpResponse<String>> exchange = redirecting.sendAsync(request,
                    HttpResponse.BodyHandlers.ofString());

            assertTrue(dispatcher.heldRequestArrived().await(SETUP_SECONDS, TimeUnit.SECONDS),
                    "the first hop is waiting for its response");

            request.onNextRead(() -> {
                // Nothing ends the exchange: the hook only tells the thread that reads.
            });
            dispatcher.releaseHeld();

            assertTrue(request.hookRan.await(SETUP_SECONDS, TimeUnit.SECONDS),
                    "the handler read the request for the next hop");
            request.reader.awaitReturn();
            assertAll("followed redirect",
                    () -> assertFalse(exchange.isDone(), "the exchange runs on"),
                    () -> assertTrue(asked.uris().containsAll(List.of(URI.create(start), URI.create(target.url()))),
                            "the client started both hops"),
                    () -> assertTrue(target.headersSent().await(SETUP_SECONDS, TimeUnit.SECONDS),
                            REDIRECT_WAS_FOLLOWED));
            exchange.cancel(true);
        } finally {
            ProxySelector.setDefault(systemSelector);
        }
    }

    /**
     * A request that hands every question on to the one it wraps, and runs a hook the first time
     * its URI is read after the hook was set. The JDK client reads a request while {@code sendAsync}
     * is being called; the handler reads it again when it builds the next hop of a redirect.
     */
    private static final class HookedRequest extends HttpRequest {

        private final HttpRequest delegate;

        private final AtomicReference<@Nullable Runnable> nextRead = new AtomicReference<>();

        /** Released when the hook has run. */
        private final CountDownLatch hookRan = new CountDownLatch(1);

        /** The thread that read the URI when the hook ran. */
        private final CallbackThread reader = new CallbackThread();

        HookedRequest(HttpRequest delegate) {
            this.delegate = delegate;
        }

        void onNextRead(Runnable hook) {
            nextRead.set(hook);
        }

        @Override
        public URI uri() {
            Runnable hook = nextRead.getAndSet(null);
            if (hook != null) {
                reader.entered();
                hook.run();
                hookRan.countDown();
            }
            return delegate.uri();
        }

        @Override
        public Optional<BodyPublisher> bodyPublisher() {
            return delegate.bodyPublisher();
        }

        @Override
        public String method() {
            return delegate.method();
        }

        @Override
        public Optional<Duration> timeout() {
            return delegate.timeout();
        }

        @Override
        public boolean expectContinue() {
            return delegate.expectContinue();
        }

        @Override
        public Optional<HttpClient.Version> version() {
            return delegate.version();
        }

        @Override
        public HttpHeaders headers() {
            return delegate.headers();
        }
    }

    /** Records every URI the JDK client asks a proxy for, which it does for each request it starts. */
    private static final class RecordingProxySelector extends ProxySelector {

        private final ProxySelector delegate;

        private final List<URI> uris = new CopyOnWriteArrayList<>();

        RecordingProxySelector(ProxySelector delegate) {
            this.delegate = delegate;
        }

        List<URI> uris() {
            return List.copyOf(uris);
        }

        @Override
        public List<Proxy> select(URI uri) {
            uris.add(uri);
            return delegate.select(uri);
        }

        @Override
        public void connectFailed(URI uri, SocketAddress address, IOException failure) {
            delegate.connectFailed(uri, address, failure);
        }
    }

    private static String redirectingUrl(URIBuilder uriBuilder, String path) {
        return uriBuilder.addPathSegments(RedirectToTargetDispatcher.BASE.substring(1), path).build().toString();
    }

    private CompletableFuture<HttpResponse<String>> sendAsync(String url) {
        return sendAsync(handlerFor(url));
    }

    private static CompletableFuture<HttpResponse<String>> sendAsync(HttpHandler built) {
        return built.sendAsync(built.requestBuilder().GET().build(), HttpResponse.BodyHandlers.ofString());
    }

    /** Builds the handler of the running test, which {@link #closeHandler()} closes after it. */
    private HttpHandler handlerFor(String url) {
        HttpHandler built = HttpHandler.builder()
                .url(url)
                .allowInsecureHttp(true)
                .redirectPolicy(RedirectPolicy.builder().allowedHosts(List.of(StalledBodyServer.HOST)).build())
                .build();
        handler = built;
        return built;
    }
}
