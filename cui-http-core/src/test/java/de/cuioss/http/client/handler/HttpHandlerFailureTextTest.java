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
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.URI;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.logging.LogRecord;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The text the handler package writes about a request or redirect target: no query string, no
 * fragment, bounded, control characters replaced. The exception keeps the complete URIs.
 */
@EnableTestLogger
@EnableMockWebServer(useHttps = false)
@DisplayName("HttpHandler failure text")
class HttpHandlerFailureTextTest {

    /** Stands for a credential in the query string or the user information of a handler's own URI. */
    private static final String OWN_SECRET = "own-secret";

    private final QueryRedirectDispatcher dispatcher = new QueryRedirectDispatcher();

    public ModuleDispatcherElement getModuleDispatcher() {
        return dispatcher;
    }

    @Test
    @DisplayName("An exception without a message is reported as the text null")
    void missingMessageIsReportedAsText() {
        assertEquals("null", HttpHandler.sanitizeForMessage(null));
    }

    @ParameterizedTest(name = "{0} is reported as {1}")
    @CsvSource(nullValues = "EMPTY", value = {
            "https://api.example.org/data?access_token=secret, https://api.example.org/data",
            "https://api.example.org/cb#access_token=secret,   https://api.example.org/cb",
            "https://api.example.org/data?a=1#frag?b=2,        https://api.example.org/data",
            "https://api.example.org/data,                     https://api.example.org/data",
            "/relative/path?state=secret,                      /relative/path",
            "https://user:pass@api.example.org/data?a=1,       https://api.example.org/data",
            "https://user@api.example.org:8443/data,           https://api.example.org:8443/data",
            "https://api.example.org/mail/a@b.example,         https://api.example.org/mail/a@b.example",
            "https://api.example.org//double/a@b,              https://api.example.org//double/a@b",
            "https://a@b@api.example.org/data,                 https://api.example.org/data",
            "http://ex ample.org/target?code=secret,           http://ex ample.org/target"})
    void targetIsReportedWithoutQueryAndFragment(String target, String expected) {
        assertEquals(expected, HttpHandler.targetForMessage(target));
    }

    @Test
    @DisplayName("A target that is only a query is reported as empty text")
    void targetOfOnlyAQueryIsEmpty() {
        assertEquals("", HttpHandler.targetForMessage("?access_token=secret"));
    }

    @Test
    @DisplayName("A target keeps the bounding and the neutralising of the failure text")
    void targetIsBoundedAndNeutralised() {
        String target = "https://api.example.org/\r\n" + "a".repeat(400) + "?access_token=secret";

        String reported = HttpHandler.targetForMessage(target);

        assertAll("target",
                () -> assertTrue(reported.startsWith("https://api.example.org/??aaa"), reported),
                () -> assertTrue(reported.endsWith("...[truncated]"), reported),
                () -> assertFalse(reported.contains("secret"), reported));
    }

    @Test
    @DisplayName("A refusal names its targets without query strings and keeps the complete URIs")
    void refusalMessageLeavesQueryStringsOut() {
        URI from = URI.create("https://api.example.org/start?session=own-secret");
        URI to = URI.create("https://other.example.net/target?access_token=target-secret#state");

        RedirectNotAllowedException refusal = new RedirectNotAllowedException(from, to,
                RedirectPolicy.RedirectRefusal.CROSS_ORIGIN);

        assertAll("refusal",
                () -> assertEquals("Refusing to follow redirect from https://api.example.org/start"
                        + " to https://other.example.net/target: CROSS_ORIGIN", refusal.getMessage()),
                () -> assertEquals(from, refusal.getFrom()),
                () -> assertEquals(to, refusal.getTo()));
    }

    @Test
    @DisplayName("HTTP-117 names the refused hop without query strings")
    @ModuleDispatcher
    void refusedPingIsLoggedWithoutQueryStrings(URIBuilder uriBuilder) {
        HttpStatusFamily family;
        try (HttpHandler handler = HttpHandler.builder()
                     .url(uriBuilder.addPathSegments("handler-failure-text", "start")
                             .addQueryParameter("session", OWN_SECRET).build().toString())
                     .allowInsecureHttp(true)
                     .build()) {
            family = handler.pingGet();
        }

        String logged = singleLogMessage("HTTP-117");
        assertAll("HTTP-117",
                () -> assertEquals(HttpStatusFamily.UNKNOWN, family),
                () -> assertTrue(logged.contains("/handler-failure-text/start to "
                        + QueryRedirectDispatcher.TARGET_WITHOUT_QUERY + ": CROSS_ORIGIN"), logged),
                () -> assertNoRecordContains(OWN_SECRET),
                () -> assertNoRecordContains(QueryRedirectDispatcher.TARGET_SECRET));
    }

    @Test
    @DisplayName("HTTP-106 names the pinged URI without its query string")
    void failedPingIsLoggedWithoutQueryString() throws Exception {
        int closedPort;
        try (ServerSocket reserved = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            closedPort = reserved.getLocalPort();
        }
        HttpStatusFamily family;
        try (HttpHandler handler = HttpHandler.builder()
                     .url("http://user:" + OWN_SECRET + "@127.0.0.1:" + closedPort + "/ping?api_key=" + OWN_SECRET)
                     .allowInsecureHttp(true)
                     .connectionTimeoutSeconds(2)
                     .build()) {
            family = handler.pingHead();
        }

        String logged = singleLogMessage("HTTP-106");
        String builtCleartext = singleLogMessage("HTTP-115");
        assertAll("HTTP-106 and HTTP-115",
                () -> assertEquals(HttpStatusFamily.UNKNOWN, family),
                () -> assertTrue(logged.contains("URI http://127.0.0.1:" + closedPort + "/ping:"), logged),
                () -> assertTrue(builtCleartext.contains("for http://127.0.0.1:" + closedPort + "/ping "),
                        builtCleartext),
                () -> assertNoRecordContains(OWN_SECRET));
    }

    @Test
    @DisplayName("HTTP-107 names the pinged URI without its query string")
    void interruptedPingIsLoggedWithoutQueryString() throws Exception {
        HttpStatusFamily family;
        // Accepts the connection in its backlog and never answers, so the ping is still waiting
        // when it meets the interrupt.
        try (ServerSocket silent = new ServerSocket(0, 1, InetAddress.getLoopbackAddress());
             HttpHandler handler = HttpHandler.builder()
                     .url("http://127.0.0.1:" + silent.getLocalPort() + "/ping?api_key=" + OWN_SECRET)
                     .allowInsecureHttp(true)
                     .build()) {
            family = pingWhileInterrupted(handler);
        }

        String logged = singleLogMessage("HTTP-107");
        assertAll("HTTP-107",
                () -> assertEquals(HttpStatusFamily.UNKNOWN, family),
                () -> assertTrue(logged.contains("/ping: "), logged),
                () -> assertNoRecordContains(OWN_SECRET));
    }

    /** Pings with the interrupt flag set, and clears the flag again so it does not reach the next test. */
    private static HttpStatusFamily pingWhileInterrupted(HttpHandler handler) {
        Thread.currentThread().interrupt();
        try {
            return handler.pingHead();
        } finally {
            assertTrue(Thread.interrupted(), "the ping restores the interrupt flag");
        }
    }

    private static void assertNoRecordContains(String secret) {
        List<String> leaking = TestLoggerFactory.getTestHandler().getRecords().stream()
                .map(LogRecord::getMessage)
                .filter(message -> message.contains(secret))
                .toList();
        assertEquals(List.of(), leaking, "no log record names " + secret);
    }

    private static String singleLogMessage(String identifier) {
        List<LogRecord> records = TestLoggerFactory.getTestHandler()
                .resolveLogMessagesContaining(TestLogLevel.WARN, identifier);
        assertEquals(1, records.size(), "exactly one " + identifier + " record is written");
        return records.getFirst().getMessage();
    }

    /** Redirects to another host with a query string, which the default redirect policy refuses. */
    static final class QueryRedirectDispatcher implements ModuleDispatcherElement {

        static final String TARGET_WITHOUT_QUERY = "http://off-server.example.org/target";
        static final String TARGET_SECRET = "target-secret";

        @Override
        public Optional<MockResponse> handleGet(@NonNull RecordedRequest request) {
            return Optional.of(new MockResponse(302, new Headers.Builder()
                    .add("Location", TARGET_WITHOUT_QUERY + "?access_token=" + TARGET_SECRET).build(), ""));
        }

        @Override
        public String getBaseUrl() {
            return "/handler-failure-text";
        }

        @Override
        public @NonNull Set<HttpMethodMapper> supportedMethods() {
            return Set.of(HttpMethodMapper.GET);
        }
    }
}
