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
import de.cuioss.http.client.handler.HttpHandler;
import de.cuioss.http.client.handler.RedirectPolicy;
import de.cuioss.http.client.handler.RedirectToTargetDispatcher;
import de.cuioss.http.client.handler.StalledBodyServer;
import de.cuioss.http.client.result.HttpResult;
import de.cuioss.test.mockwebserver.EnableMockWebServer;
import de.cuioss.test.mockwebserver.URIBuilder;
import de.cuioss.test.mockwebserver.dispatcher.ModuleDispatcher;
import de.cuioss.test.mockwebserver.dispatcher.ModuleDispatcherElement;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.*;

/**
 * What ends the request of an adapter call: a cancellation of the future the call returns, and
 * {@code cancel(true)} on a stage derived from that future, on the first hop and on a redirect
 * hop. Each case runs for every future of this library a caller can hold for a call. The end of a
 * request is the end of the stream its server reads.
 */
@EnableMockWebServer(useHttps = false)
@DisplayName("HttpAdapter: what ends the request in flight")
class HttpAdapterCancellationTest {

    /** The "Done when" bound: a request that was given up ends within three seconds. */
    private static final long ENDED_WITHIN_SECONDS = 3;

    /** Long enough for a cancellation that reached the request to have closed the connection. */
    private static final Duration STILL_RUNNING_FOR = Duration.ofMillis(500);

    /** Retries after 10 ms, so a retry that the cancellation failed to abandon would show at once. */
    private static final RetryConfig QUICK_RETRY = RetryConfig.builder()
            .initialDelay(Duration.ofMillis(10))
            .jitter(0.0)
            .build();

    /** Far beyond every wait of a test, so the deadline itself never ends a call. */
    private static final Duration DISTANT_DEADLINE = Duration.ofSeconds(30);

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
        return dispatcher;
    }

    /** The futures of this library a caller can hold for one GET. */
    enum Call {
        ETAG_AWARE(HttpAdapter::get),
        RESILIENT(adapter -> ResilientHttpAdapter.wrap(adapter, QUICK_RETRY).get()),
        WITH_DEADLINE(adapter -> HttpAdapter.withDeadline(adapter.get(), DISTANT_DEADLINE)),
        RESILIENT_WITH_DEADLINE(adapter -> HttpAdapter.withDeadline(
                ResilientHttpAdapter.wrap(adapter, QUICK_RETRY).get(), DISTANT_DEADLINE));

        private final Function<HttpAdapter<String>, CompletableFuture<HttpResult<String>>> start;

        Call(Function<HttpAdapter<String>, CompletableFuture<HttpResult<String>>> start) {
            this.start = start;
        }
    }

    @ParameterizedTest(name = "cancel(true) on a derived stage ends the request while the body stalls ({0})")
    @EnumSource(Call.class)
    void cancellingDerivedStageEndsTheRequest(Call call) throws Exception {
        try (StalledBodyServer server = new StalledBodyServer()) {
            CompletableFuture<HttpResult<String>> future = call.start.apply(adapterFor(server.url()));
            CompletableFuture<Boolean> derived = future.thenApply(HttpResult::isSuccess);
            assertTrue(server.headersSent.await(ENDED_WITHIN_SECONDS, TimeUnit.SECONDS), "the body is stalling");

            boolean cancelled = derived.cancel(true);

            assertAll("derived cancellation",
                    () -> assertTrue(cancelled, "the derived stage reports its cancellation"),
                    () -> assertTrue(derived.isCancelled(), "the derived stage is cancelled"),
                    () -> assertTrue(server.closedByClient.get(ENDED_WITHIN_SECONDS, TimeUnit.SECONDS),
                            "the server reads the end of the stream"));
            assertNoFurtherAttempt(server);
        }
    }

    @ParameterizedTest(name = "cancel(false) on a derived stage completes that stage only, and the request runs on ({0})")
    @EnumSource(Call.class)
    void cancellingDerivedStageWithoutInterruptLeavesTheRequest(Call call) throws Exception {
        try (StalledBodyServer server = new StalledBodyServer()) {
            CompletableFuture<HttpResult<String>> future = call.start.apply(adapterFor(server.url()));
            CompletableFuture<Boolean> derived = future.thenApply(HttpResult::isSuccess);
            assertTrue(server.headersSent.await(ENDED_WITHIN_SECONDS, TimeUnit.SECONDS), "the body is stalling");

            assertTrue(derived.cancel(false), "the derived stage reports its cancellation");

            await().during(STILL_RUNNING_FOR).atMost(Duration.ofSeconds(2))
                    .until(() -> !future.isDone() && !server.closedByClient.isDone());
            future.cancel(true);
            assertTrue(server.closedByClient.get(ENDED_WITHIN_SECONDS, TimeUnit.SECONDS),
                    "the returned future itself still ends the request");
        }
    }

    @ParameterizedTest(name = "cancel(true) on a derived stage that is done already leaves the request alone ({0})")
    @EnumSource(Call.class)
    void cancellingCompletedDerivedStageLeavesTheRequest(Call call) throws Exception {
        try (StalledBodyServer server = new StalledBodyServer()) {
            CompletableFuture<HttpResult<String>> future = call.start.apply(adapterFor(server.url()));
            CompletableFuture<Boolean> derived = future.thenApply(HttpResult::isSuccess);
            assertTrue(server.headersSent.await(ENDED_WITHIN_SECONDS, TimeUnit.SECONDS), "the body is stalling");
            derived.complete(false);

            assertFalse(derived.cancel(true), "a completed stage is not cancelled");

            await().during(STILL_RUNNING_FOR).atMost(Duration.ofSeconds(2))
                    .until(() -> !future.isDone() && !server.closedByClient.isDone());
            future.cancel(true);
            assertTrue(server.closedByClient.get(ENDED_WITHIN_SECONDS, TimeUnit.SECONDS),
                    "the returned future itself still ends the request");
        }
    }

    @ParameterizedTest(name = "Cancelling after a redirect was followed ends the second hop ({0})")
    @EnumSource(Call.class)
    @ModuleDispatcher
    void cancellingAfterTheRedirectEndsTheSecondHop(Call call, URIBuilder uriBuilder) throws Exception {
        try (StalledBodyServer target = new StalledBodyServer()) {
            dispatcher.redirectTo(target.url());
            CompletableFuture<HttpResult<String>> future = call.start.apply(
                    adapterFor(redirectingUrl(uriBuilder, RedirectToTargetDispatcher.PATH_AT_ONCE)));
            assertTrue(target.headersSent.await(ENDED_WITHIN_SECONDS, TimeUnit.SECONDS),
                    "the redirect was followed and the second hop is stalling");

            future.cancel(true);

            assertTrue(target.closedByClient.get(ENDED_WITHIN_SECONDS, TimeUnit.SECONDS),
                    "the server of the second hop reads the end of the stream");
            assertNoFurtherAttempt(target);
        }
    }

    @ParameterizedTest(name = "cancel(true) on a derived stage after a redirect was followed ends the second hop ({0})")
    @EnumSource(Call.class)
    @ModuleDispatcher
    void cancellingDerivedStageAfterTheRedirectEndsTheSecondHop(Call call, URIBuilder uriBuilder) throws Exception {
        try (StalledBodyServer target = new StalledBodyServer()) {
            dispatcher.redirectTo(target.url());
            CompletableFuture<Optional<String>> derived = call.start
                    .apply(adapterFor(redirectingUrl(uriBuilder, RedirectToTargetDispatcher.PATH_AT_ONCE)))
                    .thenApply(HttpResult::getContent);
            assertTrue(target.headersSent.await(ENDED_WITHIN_SECONDS, TimeUnit.SECONDS),
                    "the redirect was followed and the second hop is stalling");

            derived.cancel(true);

            assertTrue(target.closedByClient.get(ENDED_WITHIN_SECONDS, TimeUnit.SECONDS),
                    "the server of the second hop reads the end of the stream");
            assertNoFurtherAttempt(target);
        }
    }

    @ParameterizedTest(name = "A call cancelled before the redirect response arrives follows no redirect ({0})")
    @EnumSource(Call.class)
    @ModuleDispatcher
    void cancellingBeforeTheRedirectResponseFollowsNoRedirect(Call call, URIBuilder uriBuilder) throws Exception {
        try (StalledBodyServer target = new StalledBodyServer()) {
            dispatcher.redirectTo(target.url());
            CompletableFuture<HttpResult<String>> future = call.start.apply(
                    adapterFor(redirectingUrl(uriBuilder, RedirectToTargetDispatcher.PATH_HELD)));
            assertTrue(dispatcher.heldRequestArrived.await(ENDED_WITHIN_SECONDS, TimeUnit.SECONDS),
                    "the first hop is waiting for its response");

            future.cancel(true);
            dispatcher.releaseHeld.countDown();

            assertTrue(future.isCancelled(), "the call is cancelled");
            await().during(STILL_RUNNING_FOR).atMost(Duration.ofSeconds(2))
                    .until(() -> target.connections.get() == 0);
        }
    }

    /** A retry would follow its pause of 10 ms; none may arrive for many times that long. */
    private static void assertNoFurtherAttempt(StalledBodyServer server) {
        await().during(STILL_RUNNING_FOR).atMost(Duration.ofSeconds(2))
                .until(() -> server.connections.get() == 1);
    }

    private static String redirectingUrl(URIBuilder uriBuilder, String path) {
        return uriBuilder.addPathSegments(RedirectToTargetDispatcher.BASE.substring(1), path).build().toString();
    }

    private HttpAdapter<String> adapterFor(String url) {
        handler = HttpHandler.builder()
                .url(url)
                .allowInsecureHttp(true)
                .redirectPolicy(RedirectPolicy.builder().allowedHosts(List.of(StalledBodyServer.HOST)).build())
                .build();
        return ETagAwareHttpAdapter.<String>builder()
                .httpHandler(handler)
                .responseConverter(new StringResponseConverter())
                .build();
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
