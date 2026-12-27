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
import de.cuioss.http.client.handler.StalledBodyServer;
import de.cuioss.http.client.result.HttpErrorCategory;
import de.cuioss.http.client.result.HttpResult;
import de.cuioss.test.mockwebserver.EnableMockWebServer;
import de.cuioss.test.mockwebserver.URIBuilder;
import de.cuioss.test.mockwebserver.dispatcher.HttpMethodMapper;
import de.cuioss.test.mockwebserver.dispatcher.ModuleDispatcher;
import de.cuioss.test.mockwebserver.dispatcher.ModuleDispatcherElement;
import mockwebserver3.MockResponse;
import mockwebserver3.MockResponseBody;
import mockwebserver3.RecordedRequest;
import okio.BufferedSink;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.EnabledForJreRange;
import org.junit.jupiter.api.condition.JRE;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static org.junit.jupiter.api.Assertions.*;

/**
 * A response whose body stalls after the headers: a call with a deadline gives up within the limit
 * and releases the connection, and a call without one is bounded only by what the read timeout
 * covers on the running Java version.
 * <p>
 * The timing is measured against MockWebServer, the release of the connection against
 * {@link StalledBodyServer}, which says why. What ended a call is read from the text of its
 * failure, which names the deadline, and not from the time the call took: a stalled machine
 * lengthens that without any fault of the adapter.
 */
@EnableMockWebServer(useHttps = false)
@DisplayName("HttpAdapter deadline against a stalled response body")
@Timeout(60)
class HttpAdapterDeadlineTest {

    private static final Duration DEADLINE = Duration.ofSeconds(1);

    /** For a call whose deadline runs before the test has seen the headers arrive. */
    private static final Duration DEADLINE_WITH_REQUEST = Duration.ofSeconds(3);

    /** For what a test waits for and does not measure: reached on a stalled machine alone. */
    private static final long WAIT_SECONDS = 15;

    private static final int READ_TIMEOUT_SECONDS = 2;

    /** Retries after 10 ms, so a retry that the deadline failed to abandon would show at once. */
    private static final Duration QUICK_PAUSE = Duration.ofMillis(10);

    /** Two seconds after the read timeout has passed. */
    private static final long STILL_WAITING_AFTER_SECONDS = READ_TIMEOUT_SECONDS + 2L;

    private static final String HEADERS_HAD_BEEN_SENT = "the headers had been sent, so the wait is for the body";

    private final StalledBodyDispatcher dispatcher = new StalledBodyDispatcher();

    /** The handlers of the running test, closed after it so their clients do not outlive the test. */
    private final List<HttpHandler> handlers = new ArrayList<>();

    @AfterEach
    void endTheStallAndCloseHandlers() {
        dispatcher.body.resume.countDown();
        handlers.forEach(HttpHandler::close);
    }

    public ModuleDispatcherElement getModuleDispatcher() {
        return dispatcher;
    }

    @Test
    @DisplayName("A blocking GET with a deadline returns a timeout failure within the limit")
    @ModuleDispatcher
    void blockingGetWithDeadlineGivesUp(URIBuilder uriBuilder) throws Exception {
        HttpAdapter<String> adapter = adapterFor(stalledUrl(uriBuilder), HttpHandler.DEFAULT_READ_TIMEOUT_SECONDS);

        long started = System.nanoTime();
        HttpResult<String> result = adapter.getBlocking(DEADLINE_WITH_REQUEST);
        Duration elapsed = Duration.ofNanos(System.nanoTime() - started);

        assertTimeoutFailure(result, DEADLINE_WITH_REQUEST, elapsed);
        assertTrue(dispatcher.body.headersSent.await(WAIT_SECONDS, TimeUnit.SECONDS), HEADERS_HAD_BEEN_SENT);
    }

    @Test
    @DisplayName("An asynchronous GET with a deadline completes with a timeout failure within the limit")
    @ModuleDispatcher
    void asyncGetWithDeadlineGivesUp(URIBuilder uriBuilder) throws Exception {
        CompletableFuture<HttpResult<String>> exchange = adapterFor(stalledUrl(uriBuilder),
                HttpHandler.DEFAULT_READ_TIMEOUT_SECONDS).get();
        assertTrue(dispatcher.body.headersSent.await(WAIT_SECONDS, TimeUnit.SECONDS), HEADERS_HAD_BEEN_SENT);

        long started = System.nanoTime();
        HttpResult<String> result = HttpAdapter.withDeadline(exchange, DEADLINE).get(WAIT_SECONDS, TimeUnit.SECONDS);
        Duration elapsed = Duration.ofNanos(System.nanoTime() - started);

        assertTimeoutFailure(result, DEADLINE, elapsed);
    }

    @ParameterizedTest(name = "The deadline releases the connection (behind a retrying adapter: {0})")
    @ValueSource(booleans = {false, true})
    @ModuleDispatcher
    void deadlineReleasesTheConnection(boolean behindRetryingAdapter, URIBuilder uriBuilder) throws Exception {
        try (StalledBodyServer server = new StalledBodyServer()) {
            HttpAdapter<String> plain = adapterFor(server.url(), HttpHandler.DEFAULT_READ_TIMEOUT_SECONDS);
            CountingAdapter retried = new CountingAdapter(plain);
            HttpAdapter<String> adapter = behindRetryingAdapter
                    ? ResilientHttpAdapter.wrap(retried, quickRetry().build())
                    : plain;
            CompletableFuture<HttpResult<String>> exchange = adapter.get();
            assertTrue(server.headersSent().await(WAIT_SECONDS, TimeUnit.SECONDS), HEADERS_HAD_BEEN_SENT);

            HttpResult<String> result = HttpAdapter.withDeadline(exchange, DEADLINE).get(WAIT_SECONDS, TimeUnit.SECONDS);

            assertAll("release",
                    () -> assertEquals(Optional.of(deadlinePassedMessage(DEADLINE)), result.getErrorMessage(),
                            "the deadline ended the call, and not the read timeout"),
                    () -> assertEquals(Optional.of(HttpErrorCategory.NETWORK_ERROR), result.getErrorCategory()),
                    () -> assertTrue(server.endedByClient().get(3, TimeUnit.SECONDS),
                            "the server reads the end of the stream once the deadline has passed"));
            // A call that starts now and pauses longer retries after the abandoned one would have.
            // When it has ended, a retry that was not abandoned is due as well.
            HttpResult<String> later = ResilientHttpAdapter.wrap(
                    adapterFor(url(uriBuilder, StalledBodyDispatcher.PATH_UNAVAILABLE), READ_TIMEOUT_SECONDS),
                    quickRetry().initialDelay(QUICK_PAUSE.plusMillis(250)).maxAttempts(2).build()).get()
                    .get(WAIT_SECONDS, TimeUnit.SECONDS);
            assertFalse(later.isSuccess(), "the later call has used up its attempts");
            DueAttempts.awaitMade();
            assertAll("the call the deadline ended",
                    () -> assertEquals(behindRetryingAdapter ? 1 : 0, retried.attempts(),
                            "the retrying adapter made one attempt"),
                    () -> assertEquals(1, server.connectionsSoFar(), "it opened one connection"));
        }
    }

    @Test
    @EnabledForJreRange(max = JRE.JAVA_25)
    @DisplayName("Up to Java 25 a blocking GET without a deadline still waits after the read timeout has passed")
    @ModuleDispatcher
    void blockingGetWithoutDeadlineOutlastsTheReadTimeoutUpToJava25(URIBuilder uriBuilder) throws Exception {
        HttpAdapter<String> adapter = adapterFor(stalledUrl(uriBuilder), READ_TIMEOUT_SECONDS);

        CompletableFuture<HttpResult<String>> blockingCall = CompletableFuture.supplyAsync(adapter::getBlocking);

        assertTrue(dispatcher.body.headersSent.await(WAIT_SECONDS, TimeUnit.SECONDS), HEADERS_HAD_BEEN_SENT);
        assertThrows(TimeoutException.class,
                () -> blockingCall.get(STILL_WAITING_AFTER_SECONDS, TimeUnit.SECONDS),
                "the read timeout does not bound the wait for a stalled body");
        dispatcher.body.resume.countDown();
        HttpResult<String> result = blockingCall.get(WAIT_SECONDS, TimeUnit.SECONDS);
        assertAll("the call ends only when the server resumes the body",
                () -> assertTrue(result.isSuccess(), "the resumed body completes the exchange"),
                () -> assertEquals(Optional.of(StalledBody.CONTENT), result.getContent()));
    }

    @Test
    @EnabledForJreRange(min = JRE.JAVA_26)
    @DisplayName("From Java 26 the read timeout ends a blocking GET without a deadline while the body stalls")
    @ModuleDispatcher
    void blockingGetWithoutDeadlineIsEndedByTheReadTimeoutFromJava26(URIBuilder uriBuilder) throws Exception {
        HttpAdapter<String> adapter = adapterFor(stalledUrl(uriBuilder), READ_TIMEOUT_SECONDS);

        CompletableFuture<HttpResult<String>> blockingCall = CompletableFuture.supplyAsync(adapter::getBlocking);
        assertTrue(dispatcher.body.headersSent.await(WAIT_SECONDS, TimeUnit.SECONDS), HEADERS_HAD_BEEN_SENT);
        HttpResult<String> result = blockingCall.get(WAIT_SECONDS, TimeUnit.SECONDS);

        assertAll("the read timeout covers the body",
                () -> assertFalse(result.isSuccess(), "the stalled exchange fails"),
                () -> assertEquals(Optional.of(HttpErrorCategory.NETWORK_ERROR), result.getErrorCategory()));
    }

    private static String deadlinePassedMessage(Duration deadline) {
        return "Request timed out: no complete response within the deadline of " + deadline;
    }

    private static void assertTimeoutFailure(HttpResult<String> result, Duration deadline, Duration elapsed) {
        assertAll("timeout failure",
                () -> assertFalse(result.isSuccess(), "the stalled exchange fails"),
                () -> assertTrue(elapsed.compareTo(deadline) >= 0, "did not give up before the deadline: " + elapsed),
                () -> assertEquals(Optional.of(deadlinePassedMessage(deadline)), result.getErrorMessage(),
                        "the deadline ended the call, and not the read timeout"),
                () -> assertEquals(Optional.of(HttpErrorCategory.NETWORK_ERROR), result.getErrorCategory()),
                () -> assertTrue(result.isRetryable(), "a retrying adapter treats it as a lost exchange"),
                () -> assertInstanceOf(HttpTimeoutException.class, result.getCause().orElseThrow()));
    }

    private static String stalledUrl(URIBuilder uriBuilder) {
        return url(uriBuilder, "body");
    }

    private static String url(URIBuilder uriBuilder, String path) {
        return uriBuilder.addPathSegments("stalled", path).build().toString();
    }

    private static RetryConfig.Builder quickRetry() {
        return RetryConfig.builder().initialDelay(QUICK_PAUSE).jitter(0.0);
    }

    private HttpAdapter<String> adapterFor(String url, int readTimeoutSeconds) {
        HttpHandler handler = HttpHandler.builder()
                .url(url)
                .readTimeoutSeconds(readTimeoutSeconds)
                .allowInsecureHttp(true)
                .build();
        handlers.add(handler);
        return ETagAwareHttpAdapter.<String>builder()
                .httpHandler(handler)
                .responseConverter(new StringResponseConverter())
                .build();
    }

    /** Answers a GET with headers and a body that stalls, or with a 503 below {@link #PATH_UNAVAILABLE}. */
    static final class StalledBodyDispatcher implements ModuleDispatcherElement {

        static final String PATH_UNAVAILABLE = "unavailable";

        final StalledBody body = new StalledBody();

        @Override
        public Optional<MockResponse> handleGet(@NonNull RecordedRequest request) {
            if (request.getUrl().encodedPath().endsWith(PATH_UNAVAILABLE)) {
                return Optional.of(new MockResponse.Builder().code(503).build());
            }
            return Optional.of(new MockResponse.Builder().code(200).body(body).build());
        }

        @Override
        public String getBaseUrl() {
            return "/stalled";
        }

        @Override
        public @NonNull Set<HttpMethodMapper> supportedMethods() {
            return Set.of(HttpMethodMapper.GET);
        }
    }

    /** A response body that sends nothing after the headers until the test resumes it. */
    static final class StalledBody implements MockResponseBody {

        static final String CONTENT = "resumed";

        /** The longest the body stalls when the test never resumes it. */
        private static final long MAX_STALL_SECONDS = 60;

        final CountDownLatch headersSent = new CountDownLatch(1);
        final CountDownLatch resume = new CountDownLatch(1);

        @Override
        public long getContentLength() {
            return CONTENT.length();
        }

        @Override
        public void writeTo(BufferedSink sink) throws IOException {
            sink.flush();
            headersSent.countDown();
            try {
                if (resume.await(MAX_STALL_SECONDS, TimeUnit.SECONDS)) {
                    sink.writeUtf8(CONTENT);
                    sink.flush();
                }
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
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
