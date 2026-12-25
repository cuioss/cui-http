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
import de.cuioss.http.client.converter.HttpRequestConverter;
import de.cuioss.http.client.converter.HttpResponseConverter;
import de.cuioss.http.client.handler.HttpHandler;
import de.cuioss.http.client.result.HttpErrorCategory;
import de.cuioss.http.client.result.HttpResult;
import de.cuioss.test.generator.Generators;
import de.cuioss.test.generator.junit.EnableGeneratorController;
import de.cuioss.test.juli.TestLogLevel;
import de.cuioss.test.juli.TestLoggerFactory;
import de.cuioss.test.juli.junit5.EnableTestLogger;
import de.cuioss.test.mockwebserver.EnableMockWebServer;
import de.cuioss.test.mockwebserver.URIBuilder;
import de.cuioss.test.mockwebserver.dispatcher.HttpMethodMapper;
import de.cuioss.test.mockwebserver.dispatcher.ModuleDispatcher;
import de.cuioss.test.mockwebserver.dispatcher.ModuleDispatcherElement;
import lombok.NonNull;
import mockwebserver3.MockResponse;
import mockwebserver3.RecordedRequest;
import okhttp3.Headers;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.io.IOException;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Flow;
import java.util.logging.LogRecord;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The text of a failed exchange reaches the log records HTTP-114 and HTTP-200 and the message of
 * the failure result bounded in length, with every control character replaced and without the
 * query string of a request or redirect target.
 */
@EnableTestLogger
@EnableGeneratorController
@EnableMockWebServer(useHttps = false)
@DisplayName("ETagAwareHttpAdapter failure text")
class ETagAwareHttpAdapterFailureTextTest {

    /** Escape, bell, carriage return and line feed: the characters that reshape a log line. */
    private static final String CONTROL_CHARACTERS = "\u001b\u0007\r\n";

    private static final String FORGED_LINE = "HTTP-999: forged entry";

    /** The longest text the adapter keeps of a failure message, before the truncation marker. */
    private static final int MAX_FAILURE_TEXT_LENGTH = 256;

    private static final String TRUNCATION_MARKER = "...[truncated]";

    private final TestApiDispatcher dispatcher = new TestApiDispatcher();

    private final QueryRedirectDispatcher queryRedirectDispatcher = new QueryRedirectDispatcher();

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

    public ModuleDispatcherElement getQueryRedirectDispatcher() {
        return queryRedirectDispatcher;
    }

    static Stream<Arguments> hostileFailures() {
        String hostileText = "boom" + CONTROL_CHARACTERS + FORGED_LINE
                + Generators.letterStrings(400, 500).next();
        return Stream.of(
                Arguments.of(new FailingBodyConverter(new IOException(hostileText)), TestLogLevel.WARN, "HTTP-114",
                        HttpErrorCategory.NETWORK_ERROR),
                Arguments.of(new FailingConversion(hostileText), TestLogLevel.ERROR, "HTTP-200",
                        HttpErrorCategory.CONFIGURATION_ERROR));
    }

    @ParameterizedTest(name = "{2} and the failure result carry the neutralised, bounded text")
    @MethodSource("hostileFailures")
    @ModuleDispatcher
    void failureTextIsNeutralisedAndBounded(HttpResponseConverter<String> converter, TestLogLevel level,
            String identifier, HttpErrorCategory category, URIBuilder uriBuilder) {
        dispatcher.withSuccessAndETag("{}", "\"etag-failure-text\"");
        HttpAdapter<String> adapter = adapterFor(uriBuilder.addPathSegments("api", "data").build().toString(),
                converter);

        HttpResult<String> result = adapter.getBlocking();

        String resultMessage = result.getErrorMessage().orElseThrow();
        String logged = singleLogMessage(level, identifier);
        assertAll("failure text of " + identifier,
                () -> assertFalse(result.isSuccess(), "the exchange fails"),
                () -> assertEquals(Optional.of(category), result.getErrorCategory()),
                () -> assertFreeOfControlCharacters(resultMessage),
                () -> assertFreeOfControlCharacters(logged),
                () -> assertTrue(resultMessage.contains("boom"), "the readable part is kept: " + resultMessage),
                () -> assertTrue(logged.contains("boom"), "the readable part is kept: " + logged),
                () -> assertTrue(resultMessage.endsWith(TRUNCATION_MARKER),
                        "the cut is marked in the result: " + resultMessage),
                () -> assertTrue(logged.endsWith(TRUNCATION_MARKER), "the cut is marked in the log: " + logged),
                () -> assertTrue(resultMessage.length()
                        <= "Request failed: ".length() + MAX_FAILURE_TEXT_LENGTH + TRUNCATION_MARKER.length(),
                        "the result message is bounded, but has " + resultMessage.length() + " characters"),
                () -> assertTrue(logged.length() <= 2 * MAX_FAILURE_TEXT_LENGTH,
                        "the log message is bounded, but has " + logged.length() + " characters"));
    }

    @Test
    @DisplayName("A refused redirect is reported without the query string of its target")
    @ModuleDispatcher(providerMethod = "getQueryRedirectDispatcher")
    void refusedRedirectIsReportedWithoutQueryString(URIBuilder uriBuilder) {
        HttpAdapter<String> adapter = adapterFor(
                uriBuilder.addPathSegments("failure-text-redirect", "start").addQueryParameter("session", "own-secret")
                        .build().toString(),
                new FailingBodyConverter(new IOException("not reached")));

        HttpResult<String> result = adapter.getBlocking();

        String resultMessage = result.getErrorMessage().orElseThrow();
        String logged = singleLogMessage(TestLogLevel.ERROR, "HTTP-200");
        assertAll("refused redirect",
                () -> assertEquals(Optional.of(HttpErrorCategory.CONFIGURATION_ERROR), result.getErrorCategory()),
                () -> assertTrue(resultMessage.contains(QueryRedirectDispatcher.TARGET_WITHOUT_QUERY),
                        "the target is still named: " + resultMessage),
                () -> assertFalse(resultMessage.contains(QueryRedirectDispatcher.TARGET_SECRET),
                        "the query of the redirect target is left out of the result: " + resultMessage),
                () -> assertFalse(resultMessage.contains("own-secret"),
                        "the query of the request target is left out of the result: " + resultMessage),
                () -> assertFalse(logged.contains(QueryRedirectDispatcher.TARGET_SECRET),
                        "the query of the redirect target is left out of the log: " + logged),
                () -> assertFalse(logged.contains("own-secret"),
                        "the query of the request target is left out of the log: " + logged));
    }

    private HttpAdapter<String> adapterFor(String url, HttpResponseConverter<String> converter) {
        handler = HttpHandler.builder().url(url).allowInsecureHttp(true).build();
        return ETagAwareHttpAdapter.<String>builder()
                .httpHandler(handler)
                .responseConverter(converter)
                .build();
    }

    @Test
    @DisplayName("HTTP-201 and the failure result carry the neutralised text of a request that cannot be built")
    @ModuleDispatcher
    void requestBuildFailureIsNeutralised(URIBuilder uriBuilder) {
        HttpAdapter<String> adapter = adapterFor(uriBuilder.addPathSegments("api", "data").build().toString(),
                new FailingBodyConverter(new IOException()));

        // The JDK rejects the header name and repeats it in the message of its exception.
        HttpResult<String> result = adapter.getBlocking(Map.of("boom" + CONTROL_CHARACTERS + FORGED_LINE, "value"));

        assertNeutralised(result, singleLogMessage(TestLogLevel.ERROR, "HTTP-201"));
    }

    @Test
    @DisplayName("HTTP-108 and the failure result carry the neutralised text of a body that cannot be serialised")
    @ModuleDispatcher
    void serializationFailureIsNeutralised(URIBuilder uriBuilder) {
        handler = HttpHandler.builder()
                .url(uriBuilder.addPathSegments("api", "data").build().toString())
                .allowInsecureHttp(true)
                .build();
        HttpAdapter<String> adapter = ETagAwareHttpAdapter.<String>builder()
                .httpHandler(handler)
                .responseConverter(new FailingBodyConverter(new IOException()))
                .requestConverter(new FailingRequestConverter("boom" + CONTROL_CHARACTERS + FORGED_LINE))
                .build();

        HttpResult<String> result = adapter.postBlocking(Generators.nonBlankStrings().next());

        assertAll("HTTP-108",
                () -> assertEquals(Optional.of(HttpErrorCategory.INVALID_CONTENT), result.getErrorCategory()),
                () -> assertNeutralised(result, singleLogMessage(TestLogLevel.WARN, "HTTP-108")));
    }

    private static void assertNeutralised(HttpResult<String> result, String logged) {
        String resultMessage = result.getErrorMessage().orElseThrow();
        assertAll("failure text",
                () -> assertFalse(result.isSuccess(), "the call fails"),
                () -> assertFreeOfControlCharacters(resultMessage),
                () -> assertFreeOfControlCharacters(logged),
                () -> assertTrue(resultMessage.contains("boom"), "the readable part is kept: " + resultMessage),
                () -> assertTrue(logged.contains("boom"), "the readable part is kept: " + logged));
    }

    /** A request converter that refuses every body with the given text. */
    private record FailingRequestConverter(String failureText) implements HttpRequestConverter<String> {

        @Override
        public HttpRequest.BodyPublisher toBodyPublisher(@Nullable String content) {
            throw new IllegalArgumentException(failureText);
        }

        @Override
        public ContentType contentType() {
            return ContentType.TEXT_PLAIN;
        }
    }

    private static String singleLogMessage(TestLogLevel level, String identifier) {
        List<LogRecord> records = TestLoggerFactory.getTestHandler().resolveLogMessagesContaining(level, identifier);
        assertEquals(1, records.size(), "exactly one " + identifier + " record is written");
        return records.getFirst().getMessage();
    }

    private static void assertFreeOfControlCharacters(String text) {
        assertAll("control characters in: " + text,
                () -> assertFalse(text.contains("\u001b"), "escape"),
                () -> assertFalse(text.contains("\u0007"), "bell"),
                () -> assertFalse(text.contains("\r"), "carriage return"),
                () -> assertFalse(text.contains("\n"), "line feed"));
    }

    /**
     * A converter whose body handler fails the exchange with a given exception after the response
     * headers have arrived, which is where a remote peer decides the text of a failure.
     */
    private record FailingBodyConverter(Throwable failure) implements HttpResponseConverter<String> {

        @Override
        public Optional<String> convert(@Nullable Object rawContent) {
            return Optional.empty();
        }

        @Override
        public HttpResponse.BodyHandler<String> getBodyHandler() {
            return _ -> new FailingBodySubscriber(failure);
        }

        @Override
        public ContentType contentType() {
            return ContentType.APPLICATION_JSON;
        }
    }

    /**
     * A converter that receives the body and then refuses it with the given text. The failure is no
     * {@link IOException}, so the adapter reports it as HTTP-200. A body subscriber that fails with
     * such an exception would not do on every Java version: from Java 26 the JDK client wraps it in
     * an {@link IOException}, which the adapter reports as HTTP-114.
     */
    private record FailingConversion(String failureText) implements HttpResponseConverter<String> {

        @Override
        public Optional<String> convert(@Nullable Object rawContent) {
            throw new IllegalStateException(failureText);
        }

        @Override
        public HttpResponse.BodyHandler<String> getBodyHandler() {
            return HttpResponse.BodyHandlers.ofString();
        }

        @Override
        public ContentType contentType() {
            return ContentType.APPLICATION_JSON;
        }
    }

    private record FailingBodySubscriber(Throwable failure) implements HttpResponse.BodySubscriber<String> {

        @Override
        public CompletionStage<String> getBody() {
            return CompletableFuture.failedFuture(failure);
        }

        @Override
        public void onSubscribe(Flow.Subscription subscription) {
            subscription.request(Long.MAX_VALUE);
        }

        @Override
        public void onNext(List<ByteBuffer> item) {
            // The body is irrelevant: the exchange fails through getBody().
        }

        @Override
        public void onError(Throwable throwable) {
            // The exchange fails through getBody().
        }

        @Override
        public void onComplete() {
            // The exchange fails through getBody().
        }
    }

    /** Redirects to another host with a query string, which the default redirect policy refuses. */
    static final class QueryRedirectDispatcher implements ModuleDispatcherElement {

        static final String BASE_PATH = "/failure-text-redirect";
        static final String TARGET_WITHOUT_QUERY = "http://off-server.example.org/target";
        static final String TARGET_SECRET = "target-secret";

        @Override
        public Optional<MockResponse> handleGet(@NonNull RecordedRequest request) {
            return Optional.of(new MockResponse(302, new Headers.Builder()
                    .add("Location", TARGET_WITHOUT_QUERY + "?access_token=" + TARGET_SECRET).build(), ""));
        }

        @Override
        public String getBaseUrl() {
            return BASE_PATH;
        }

        @Override
        public @NonNull Set<HttpMethodMapper> supportedMethods() {
            return Set.of(HttpMethodMapper.GET);
        }
    }
}
