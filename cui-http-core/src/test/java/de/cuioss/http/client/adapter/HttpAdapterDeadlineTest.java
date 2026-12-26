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
import org.junit.jupiter.api.condition.EnabledForJreRange;
import org.junit.jupiter.api.condition.JRE;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.*;

/**
 * A response whose body stalls after the headers: a call with a deadline gives up within the limit
 * and releases the connection, and a call without one is bounded only by what the read timeout
 * covers on the running Java version.
 * <p>
 * The timing is measured against MockWebServer. The release of the connection is observed on a
 * plain server socket instead, because the observable is the end of the stream the client's close
 * produces, and MockWebServer gives a test no way to read from the connection it serves. A write
 * to the connection is no substitute: the JDK client closes a channel that is registered with its
 * selector in two steps, so for a moment the peer has seen the end of the stream while a write to
 * it still succeeds.
 */
@EnableMockWebServer(useHttps = false)
@DisplayName("HttpAdapter deadline against a stalled response body")
class HttpAdapterDeadlineTest {

    private static final Duration DEADLINE = Duration.ofSeconds(1);

    /** The "Done when" bound: a deadline of one second ends the call in under three. */
    private static final Duration GIVE_UP_WITHIN = Duration.ofSeconds(3);

    private static final int READ_TIMEOUT_SECONDS = 1;

    /** Retries after 10 ms, so a retry that the deadline failed to abandon would show at once. */
    private static final RetryConfig QUICK_RETRY = RetryConfig.builder()
            .initialDelay(Duration.ofMillis(10))
            .jitter(0.0)
            .build();

    /** Two seconds after the read timeout of one second has passed. */
    private static final long STILL_WAITING_AFTER_SECONDS = READ_TIMEOUT_SECONDS + 2L;

    private final StalledBodyDispatcher dispatcher = new StalledBodyDispatcher();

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

    @Test
    @DisplayName("A blocking GET with a deadline returns a timeout failure within the limit")
    @ModuleDispatcher
    void blockingGetWithDeadlineGivesUp(URIBuilder uriBuilder) throws Exception {
        HttpAdapter<String> adapter = adapterFor(stalledUrl(uriBuilder), HttpHandler.DEFAULT_READ_TIMEOUT_SECONDS);

        long started = System.nanoTime();
        HttpResult<String> result = adapter.getBlocking(DEADLINE);
        Duration elapsed = Duration.ofNanos(System.nanoTime() - started);

        assertTimeoutFailure(result, elapsed);
        assertTrue(dispatcher.body.headersSent.await(2, TimeUnit.SECONDS),
                "the headers had been sent, so the wait was for the body");
        dispatcher.body.resume.countDown();
    }

    @Test
    @DisplayName("An asynchronous GET with a deadline completes with a timeout failure within the limit")
    @ModuleDispatcher
    void asyncGetWithDeadlineGivesUp(URIBuilder uriBuilder) throws Exception {
        HttpAdapter<String> adapter = adapterFor(stalledUrl(uriBuilder), HttpHandler.DEFAULT_READ_TIMEOUT_SECONDS);

        long started = System.nanoTime();
        HttpResult<String> result = HttpAdapter.withDeadline(adapter.get(), DEADLINE)
                .get(GIVE_UP_WITHIN.toMillis(), TimeUnit.MILLISECONDS);
        Duration elapsed = Duration.ofNanos(System.nanoTime() - started);

        assertTimeoutFailure(result, elapsed);
        assertTrue(dispatcher.body.headersSent.await(2, TimeUnit.SECONDS),
                "the headers had been sent, so the wait was for the body");
        dispatcher.body.resume.countDown();
    }

    @ParameterizedTest(name = "The deadline releases the connection (behind a retrying adapter: {0})")
    @ValueSource(booleans = {false, true})
    void deadlineReleasesTheConnection(boolean behindRetryingAdapter) throws Exception {
        try (StalledSocketServer server = new StalledSocketServer()) {
            HttpAdapter<String> plain = adapterFor(server.url(), HttpHandler.DEFAULT_READ_TIMEOUT_SECONDS);
            HttpAdapter<String> adapter = behindRetryingAdapter ? ResilientHttpAdapter.wrap(plain, QUICK_RETRY) : plain;

            HttpResult<String> result = adapter.getBlocking(DEADLINE);

            assertAll("release",
                    () -> assertEquals(Optional.of(HttpErrorCategory.NETWORK_ERROR), result.getErrorCategory()),
                    () -> assertTrue(server.closedByClient.get(3, TimeUnit.SECONDS),
                            "the server reads the end of the stream once the deadline has passed"));
            // A retry would follow its pause of 10 ms; none may arrive for many times that long.
            await().during(Duration.ofMillis(500)).atMost(Duration.ofSeconds(2))
                    .until(() -> server.connections.get() == 1);
        }
    }

    @Test
    @EnabledForJreRange(max = JRE.JAVA_25)
    @DisplayName("Up to Java 25 a blocking GET without a deadline still waits after the read timeout has passed")
    @ModuleDispatcher
    void blockingGetWithoutDeadlineOutlastsTheReadTimeoutUpToJava25(URIBuilder uriBuilder) throws Exception {
        HttpAdapter<String> adapter = adapterFor(stalledUrl(uriBuilder), READ_TIMEOUT_SECONDS);

        CompletableFuture<HttpResult<String>> blockingCall = CompletableFuture.supplyAsync(adapter::getBlocking);

        assertThrows(TimeoutException.class,
                () -> blockingCall.get(STILL_WAITING_AFTER_SECONDS, TimeUnit.SECONDS),
                "the read timeout does not bound the wait for a stalled body");
        assertTrue(dispatcher.body.headersSent.await(2, TimeUnit.SECONDS), "the headers had been sent");
        dispatcher.body.resume.countDown();
        HttpResult<String> result = blockingCall.get(3, TimeUnit.SECONDS);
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
        HttpResult<String> result = blockingCall.get(STILL_WAITING_AFTER_SECONDS, TimeUnit.SECONDS);

        assertAll("the read timeout covers the body",
                () -> assertFalse(result.isSuccess(), "the stalled exchange fails"),
                () -> assertEquals(Optional.of(HttpErrorCategory.NETWORK_ERROR), result.getErrorCategory()),
                () -> assertTrue(dispatcher.body.headersSent.await(2, TimeUnit.SECONDS),
                        "the headers had been sent, so the timeout fell into the body"));
        dispatcher.body.resume.countDown();
    }

    private static void assertTimeoutFailure(HttpResult<String> result, Duration elapsed) {
        assertAll("timeout failure",
                () -> assertFalse(result.isSuccess(), "the stalled exchange fails"),
                () -> assertTrue(elapsed.compareTo(GIVE_UP_WITHIN) < 0, "gave up after " + elapsed),
                () -> assertTrue(elapsed.compareTo(DEADLINE) >= 0, "did not give up before the deadline: " + elapsed),
                () -> assertTrue(result.getErrorMessage().orElseThrow().contains("timed out"),
                        "the failure names a timeout: " + result.getErrorMessage()),
                () -> assertEquals(Optional.of(HttpErrorCategory.NETWORK_ERROR), result.getErrorCategory()),
                () -> assertTrue(result.isRetryable(), "a retrying adapter treats it as a lost exchange"),
                () -> assertInstanceOf(HttpTimeoutException.class, result.getCause().orElseThrow()));
    }

    private static String stalledUrl(URIBuilder uriBuilder) {
        return uriBuilder.addPathSegments("stalled", "body").build().toString();
    }

    private HttpAdapter<String> adapterFor(String url, int readTimeoutSeconds) {
        handler = HttpHandler.builder()
                .url(url)
                .readTimeoutSeconds(readTimeoutSeconds)
                .allowInsecureHttp(true)
                .build();
        return ETagAwareHttpAdapter.<String>builder()
                .httpHandler(handler)
                .responseConverter(new StringResponseConverter())
                .build();
    }

    /** Answers every GET with headers and a body that stalls. */
    static final class StalledBodyDispatcher implements ModuleDispatcherElement {

        final StalledBody body = new StalledBody();

        @Override
        public Optional<MockResponse> handleGet(@NonNull RecordedRequest request) {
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
        private static final long MAX_STALL_SECONDS = 5;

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
            } catch (InterruptedException _) {
                Thread.currentThread().interrupt();
            }
        }
    }

    /**
     * A server on a plain socket that answers every connection with response headers and no body,
     * and then reads until the client closes the connection or the wait runs out.
     */
    static final class StalledSocketServer implements AutoCloseable {

        private static final int MAX_WAIT_FOR_CLOSE_MILLIS = 4000;

        private static final String HEADERS = "HTTP/1.1 200 OK\r\nContent-Type: text/plain\r\nContent-Length: 100\r\n\r\n";

        /** Completes with {@code true} when the first connection was closed by the client. */
        final CompletableFuture<Boolean> closedByClient = new CompletableFuture<>();

        final AtomicInteger connections = new AtomicInteger();

        private final ServerSocket serverSocket;

        private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();

        StalledSocketServer() throws IOException {
            serverSocket = new ServerSocket(0, 10, InetAddress.getLoopbackAddress());
            executor.execute(this::acceptConnections);
        }

        String url() {
            return "http://127.0.0.1:" + serverSocket.getLocalPort() + "/stalled";
        }

        private void acceptConnections() {
            while (!serverSocket.isClosed()) {
                try {
                    Socket socket = serverSocket.accept();
                    connections.incrementAndGet();
                    executor.execute(() -> serve(socket));
                } catch (IOException _) {
                    // The server socket was closed: the test is over.
                    return;
                }
            }
        }

        private void serve(Socket connection) {
            try (connection) {
                connection.setSoTimeout(MAX_WAIT_FOR_CLOSE_MILLIS);
                InputStream requestStream = connection.getInputStream();
                readRequestHead(requestStream);
                connection.getOutputStream().write(HEADERS.getBytes(StandardCharsets.US_ASCII));
                connection.getOutputStream().flush();
                closedByClient.complete(requestStream.read() == -1);
            } catch (IOException _) {
                // A timeout of the read, or a reset: the client did not close the stream in time.
                closedByClient.complete(false);
            }
        }

        /** Reads up to the empty line that ends the request head of a GET. */
        private static void readRequestHead(InputStream requestStream) throws IOException {
            int lineBreaks = 0;
            while (lineBreaks < 2) {
                int current = requestStream.read();
                if (current == -1) {
                    throw new EOFException("connection closed inside the request head");
                }
                if (current == '\n') {
                    lineBreaks++;
                } else if (current != '\r') {
                    lineBreaks = 0;
                }
            }
        }

        @Override
        public void close() throws IOException {
            serverSocket.close();
            executor.shutdownNow();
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
