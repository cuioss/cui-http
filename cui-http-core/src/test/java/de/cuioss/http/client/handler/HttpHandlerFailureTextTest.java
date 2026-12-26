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

import de.cuioss.test.juli.LogAsserts;
import de.cuioss.test.juli.TestLogLevel;
import de.cuioss.test.juli.TestLoggerFactory;
import de.cuioss.test.juli.junit5.EnableTestLogger;
import de.cuioss.test.mockwebserver.EnableMockWebServer;
import de.cuioss.test.mockwebserver.URIBuilder;
import de.cuioss.test.mockwebserver.dispatcher.HttpMethodMapper;
import de.cuioss.test.mockwebserver.dispatcher.ModuleDispatcher;
import de.cuioss.test.mockwebserver.dispatcher.ModuleDispatcherElement;
import mockwebserver3.MockResponse;
import mockwebserver3.RecordedRequest;
import okhttp3.Headers;
import org.jspecify.annotations.NonNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import javax.net.ssl.SSLContext;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.URI;
import java.security.NoSuchAlgorithmException;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;
import java.util.logging.LogRecord;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The text the handler package writes about a request or redirect target: no query string, no
 * fragment, bounded, control characters replaced. The exception keeps the complete URIs.
 */
@EnableTestLogger(debug = HttpHandler.class)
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
            "http://ex ample.org/target?code=secret,           http://ex ample.org/target",
            "//user:pass@api.example.org/data,                 //api.example.org/data",
            "/relative/a@b.example,                            /relative/a@b.example",
            "relative/a:b@c.example,                           relative/a:b@c.example",
            "urn:isbn:0451450523,                              urn:isbn:0451450523",
            "x-app:user:secret@api.example.org/cb?code=secret, x-app:",
            "mailto:someone@example.org,                       mailto:",
            "ftp:/user:secret@api.example.org/data,            ftp:",
            "https:/user:secret@api.example.org/data,          https:",
            "https:user:secret@api.example.org/da ta?k=secret, https:",
            "https:user:secret@api.example.org//da ta,         https:",
            "x-app:user:secret@api.example.org//cb,            x-app:",
            "' https:user:secret@api.example.org//cb',         //cb",
            "urn:example:a//b,                                 urn:example:a//b",
            "user:se?cret@api.example.org/cb,                  user:",
            "mailto:joe?cc=a@b.example,                        mailto:",
            "https:/user:se#cret@api.example.org/data,         https:",
            "http:///user:secret@api.example.org/data,         http://",
            "file:///etc/hosts,                                file:///etc/hosts",
            "https://user:se?cret@api.example.org/data,        https://",
            "https://user:se#cret@api.example.org/data,        https://",
            "https://api.example.org?mail=a@b.example,         https://",
            "https://api.example.org?page=2,                   https://api.example.org",
            "https:// http:/user:secret@api.example.org/data,  https://",
            "https://user:pa/ss@api.example.org/data,          https://",
            "https://api.example.org:8443/mail/a@b.example,    https://api.example.org:8443/mail/a@b.example",
            "https://[::1]:8443/mail/a@b.example,              https://[::1]:8443/mail/a@b.example",
            "https://user:pass@[::1]:8443/data,                https://[::1]:8443/data"})
    void targetIsReportedWithoutQueryAndFragment(String target, String expected) {
        assertEquals(expected, HttpHandler.targetForMessage(target));
    }

    @Test
    @DisplayName("A target whose authority holds a control character is not reported behind its scheme")
    void targetWithAControlCharacterInItsAuthorityIsNamedByItsScheme() {
        assertEquals("https://", HttpHandler.targetForMessage("https://ht\ttp:/user:secret@api.example.org/data"));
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

    /** The longest text the sanitiser keeps of a value, before the truncation marker. */
    private static final int MAX_SANITISED_LENGTH = 256;

    /** A character outside the Basic Multilingual Plane: two {@code char} values, one code point. */
    private static final String SUPPLEMENTARY = new String(Character.toChars(0x1F600));

    @ParameterizedTest(name = "U+{0} is replaced: a line separator or a bidirectional control reshapes what a reader sees")
    @ValueSource(ints = {0x2028, 0x2029, 0x061C, 0x200E, 0x200F, 0x202A, 0x202B, 0x202C, 0x202D, 0x202E, 0x2066,
            0x2067, 0x2068, 0x2069})
    void lineSeparatorsAndBidirectionalControlsAreReplaced(int codePoint) {
        String sanitized = HttpHandler.sanitizeForMessage("before" + Character.toString(codePoint) + "after");

        assertEquals("before?after", sanitized);
    }

    @ParameterizedTest(name = "U+{0} is kept: it reshapes nothing")
    @ValueSource(ints = {0x00E9, 0x20AC, 0x2027, 0x202F, 0x2060, 0x206A, 0xFEFF})
    void otherCharactersAreKept(int codePoint) {
        String value = "before" + Character.toString(codePoint) + "after";

        assertEquals(value, HttpHandler.sanitizeForMessage(value));
    }

    @Test
    @DisplayName("A supplementary character across the cut is left out whole, and nothing that reshapes a line is returned")
    void cutNeverSplitsASurrogatePair() {
        String hostile = "\u2028\u2029\u202E\u2066";
        String value = hostile + "a".repeat(MAX_SANITISED_LENGTH - hostile.length() - 1) + SUPPLEMENTARY + "tail";

        String sanitized = HttpHandler.sanitizeForMessage(value);

        assertAll("cut inside a surrogate pair",
                () -> assertEquals("????" + "a".repeat(MAX_SANITISED_LENGTH - hostile.length() - 1) + "...[truncated]",
                        sanitized),
                () -> assertEquals(List.of(), unpairedSurrogates(sanitized), "no half of a pair is returned"));
    }

    @Test
    @DisplayName("A supplementary character that ends before the cut is kept")
    void supplementaryCharacterBeforeTheCutIsKept() {
        String kept = "a".repeat(MAX_SANITISED_LENGTH - 2) + SUPPLEMENTARY;

        String sanitized = HttpHandler.sanitizeForMessage(kept + "tail");

        assertEquals(kept + "...[truncated]", sanitized);
    }

    @ParameterizedTest(name = "A surrogate without its other half is replaced (U+{0})")
    @ValueSource(ints = {0xD83D, 0xDE00})
    void unpairedSurrogateIsReplaced(int half) {
        String sanitized = HttpHandler.sanitizeForMessage("before" + (char) half + "after");

        assertEquals("before?after", sanitized);
    }

    private static List<Integer> unpairedSurrogates(String text) {
        return IntStream.range(0, text.length())
                .filter(index -> Character.isSurrogate(text.charAt(index)))
                .filter(index -> Character.isHighSurrogate(text.charAt(index))
                        ? index + 1 >= text.length() || !Character.isLowSurrogate(text.charAt(index + 1))
                        : index == 0 || !Character.isHighSurrogate(text.charAt(index - 1)))
                .boxed().toList();
    }

    /** A URI with a credential in its user information and in its query, for each scheme a builder meets. */
    private static String uriWithSecrets(String scheme) {
        return scheme + "://user:" + OWN_SECRET + "@api.example.org/data?api_key=" + OWN_SECRET;
    }

    static Stream<Arguments> rejectedBuilds() {
        return Stream.of(
                rejected("cleartext without the opt-in", () -> HttpHandler.builder().url(uriWithSecrets("http")),
                        "http://api.example.org/data"),
                rejected("unsupported scheme", () -> HttpHandler.builder().url(uriWithSecrets("ftp")),
                        "ftp://api.example.org/data"),
                rejected("cleartext with an SSL context", () -> HttpHandler.builder().url(uriWithSecrets("http"))
                        .allowInsecureHttp(true).sslContext(defaultSslContext()), "http://api.example.org/data"),
                rejected("cleartext without hostname verification", () -> HttpHandler.builder()
                                .url(uriWithSecrets("http")).allowInsecureHttp(true).verifyHostname(false),
                        "http://api.example.org/data"),
                rejected("cleartext with TLS versions", () -> HttpHandler.builder().url(uriWithSecrets("http"))
                                .allowInsecureHttp(true).tlsVersions(new SecureSSLContextProvider()),
                        "http://api.example.org/data"),
                rejected("URL string that is no URI", () -> HttpHandler.builder()
                                .url("https://user:" + OWN_SECRET + "@api.example.org/da ta?api_key=" + OWN_SECRET),
                        "Invalid URL: https://api.example.org/da ta"),
                rejected("URL string that is no URI and may hold user information behind its scheme",
                        () -> HttpHandler.builder()
                                .url("user:" + OWN_SECRET + "@api.example.org/da ta?api_key=" + OWN_SECRET),
                        "Invalid URL: user:"),
                rejected("cleartext URI whose authority is missing a slash", () -> HttpHandler.builder()
                        .url("http:/user:" + OWN_SECRET + "@api.example.org/data"), " http:; "),
                rejected("cleartext URI without an authority whose password holds a question mark",
                        () -> HttpHandler.builder().url("http:user:se?" + OWN_SECRET + "@api.example.org/data"),
                        " http:; "),
                rejected("URL string without an authority and with a doubled slash in its path",
                        () -> HttpHandler.builder().url("https:user:" + OWN_SECRET + "@api.example.org//da ta"),
                        "Invalid URL: https:"),
                rejected("cleartext URI with an empty authority", () -> HttpHandler.builder()
                        .url("http:///user:" + OWN_SECRET + "@api.example.org/data"), " http://; "),
                rejected("URL string with a blank in front", () -> HttpHandler.builder()
                        .url(" http:/user:" + OWN_SECRET + "@api.example.org/data"), "Invalid URL: https://"),
                rejected("host and port without a scheme that are no URI", () -> HttpHandler.builder()
                                .url("api.example.org:8443/da ta?api_key=" + OWN_SECRET),
                        "Invalid URL: https://api.example.org:8443/da ta"));
    }

    private static Arguments rejected(String name,
            Supplier<HttpHandler.HttpHandlerBuilder> builder, String namedAs) {
        return Arguments.of(name, builder, namedAs);
    }

    private static SSLContext defaultSslContext() {
        try {
            return SSLContext.getDefault();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    @ParameterizedTest(name = "A rejected build names its URI without user information and query ({0})")
    @MethodSource("rejectedBuilds")
    void rejectedBuildNamesTheUriWithoutCredentials(String name, Supplier<HttpHandler.HttpHandlerBuilder> builder,
            String namedAs) {
        HttpHandler.HttpHandlerBuilder rejectedBuilder = builder.get();

        IllegalArgumentException thrown = assertThrows(IllegalArgumentException.class, rejectedBuilder::build);

        assertAll(name,
                () -> assertTrue(thrown.getMessage().contains(namedAs), thrown.getMessage()),
                () -> assertFalse(thrown.getMessage().contains(OWN_SECRET), thrown.getMessage()));
    }

    @Test
    @DisplayName("An opaque URI that may hold user information is named by its scheme alone")
    void opaqueUriIsNamedByItsScheme() {
        HttpHandler.HttpHandlerBuilder builder = HttpHandler.builder().url("user:" + OWN_SECRET + "@api.example.org/data");

        // An opaque URI names no protocol handler, which the build reports before the scheme.
        IllegalStateException thrown = assertThrows(IllegalStateException.class, builder::build);

        assertAll("opaque URI",
                () -> assertTrue(thrown.getMessage().endsWith(": user:"), thrown.getMessage()),
                () -> assertFalse(thrown.getMessage().contains(OWN_SECRET), thrown.getMessage()));
    }

    @Test
    @DisplayName("An opaque URI without user information is named as it is")
    void opaqueUriWithoutUserInformationIsNamed() {
        HttpHandler.HttpHandlerBuilder builder = HttpHandler.builder().uri(URI.create("urn:isbn:0451450523"));

        IllegalStateException thrown = assertThrows(IllegalStateException.class, builder::build);

        assertTrue(thrown.getMessage().endsWith(": urn:isbn:0451450523"), thrown.getMessage());
    }

    @Test
    @DisplayName("The DEBUG line about a missing scheme names the URL without its query")
    void missingSchemeIsLoggedWithoutQuery() {
        try (HttpHandler handler = HttpHandler.builder().url("api.example.org/data?api_key=" + OWN_SECRET).build()) {
            assertEquals("https://api.example.org/data?api_key=" + OWN_SECRET, handler.getUri().toString());
        }

        assertAll("DEBUG line",
                () -> LogAsserts.assertSingleLogMessagePresentContaining(TestLogLevel.DEBUG, "URL missing scheme"),
                () -> LogAsserts.assertLogMessagePresentContaining(TestLogLevel.DEBUG,
                        "prepending https://: https://api.example.org/data"),
                () -> assertNoRecordContains(OWN_SECRET));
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
    @DisplayName("A refusal names a target without an authority that may hold a credential by its scheme alone")
    void refusalMessageNamesATargetWithoutAuthorityByItsScheme() {
        URI from = URI.create("https://api.example.org/start");
        URI to = URI.create("x-app:user:" + OWN_SECRET + "@api.example.org/callback");

        RedirectNotAllowedException refusal = new RedirectNotAllowedException(from, to,
                RedirectPolicy.RedirectRefusal.CROSS_ORIGIN);

        assertAll("refusal",
                () -> assertEquals("Refusing to follow redirect from https://api.example.org/start"
                        + " to x-app:: CROSS_ORIGIN", refusal.getMessage()),
                () -> assertEquals(to, refusal.getTo()));
    }

    @Test
    @DisplayName("HTTP-117 names the refused hop without query strings")
    @ModuleDispatcher
    void refusedPingIsLoggedWithoutQueryStrings(URIBuilder uriBuilder) {
        HttpStatusFamily family;
        String startWithoutQuery;
        try (HttpHandler handler = HttpHandler.builder()
                     .url(uriBuilder.addPathSegments("handler-failure-text", "start")
                             .addQueryParameter("session", OWN_SECRET).build().toString())
                     .allowInsecureHttp(true)
                     .build()) {
            URI start = handler.getUri();
            startWithoutQuery = start.getScheme() + "://" + start.getRawAuthority() + start.getRawPath();
            family = handler.pingGet();
        }

        assertAll("HTTP-117",
                () -> assertEquals(HttpStatusFamily.UNKNOWN, family),
                () -> LogAsserts.assertSingleLogMessagePresentContaining(TestLogLevel.WARN,
                        "HTTP-117: Refusing to follow redirect from " + startWithoutQuery + " to "
                                + QueryRedirectDispatcher.TARGET_WITHOUT_QUERY + ": CROSS_ORIGIN"),
                () -> assertNoRecordContains(OWN_SECRET),
                () -> assertNoRecordContains(QueryRedirectDispatcher.TARGET_SECRET));
    }

    @Test
    @DisplayName("HTTP-116 names the URI of the handler without user information and query")
    void relaxedHostnameVerificationIsLoggedWithItsUri() {
        try (HttpHandler handler = HttpHandler.builder().url(uriWithSecrets("https")).verifyHostname(false).build()) {
            assertFalse(handler.isVerifyHostname(), "the handler is built without hostname verification");
        }

        assertAll("HTTP-116",
                () -> LogAsserts.assertSingleLogMessagePresentContaining(TestLogLevel.WARN,
                        "HTTP-116: TLS hostname verification disabled for https://api.example.org/data (verifyHostname=false)"),
                () -> assertNoRecordContains(OWN_SECRET));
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

        assertAll("HTTP-106 and HTTP-115",
                () -> assertEquals(HttpStatusFamily.UNKNOWN, family),
                () -> LogAsserts.assertSingleLogMessagePresentContaining(TestLogLevel.WARN,
                        "HTTP-106: IO error while pinging URI http://127.0.0.1:" + closedPort + "/ping:"),
                () -> LogAsserts.assertSingleLogMessagePresentContaining(TestLogLevel.WARN,
                        "HTTP-115: Using cleartext HTTP for http://127.0.0.1:" + closedPort + "/ping "),
                () -> assertNoRecordContains(OWN_SECRET));
    }

    @Test
    @DisplayName("HTTP-107 names the pinged URI without its query string")
    void interruptedPingIsLoggedWithoutQueryString() throws Exception {
        HttpStatusFamily family;
        int silentPort;
        // Accepts the connection in its backlog and never answers, so the ping is still waiting
        // when it meets the interrupt.
        try (ServerSocket silent = new ServerSocket(0, 1, InetAddress.getLoopbackAddress());
             HttpHandler handler = HttpHandler.builder()
                     .url("http://127.0.0.1:" + silent.getLocalPort() + "/ping?api_key=" + OWN_SECRET)
                     .allowInsecureHttp(true)
                     .build()) {
            silentPort = silent.getLocalPort();
            family = pingWhileInterrupted(handler);
        }

        assertAll("HTTP-107",
                () -> assertEquals(HttpStatusFamily.UNKNOWN, family),
                () -> LogAsserts.assertSingleLogMessagePresentContaining(TestLogLevel.WARN,
                        "HTTP-107: Interrupted while pinging URI http://127.0.0.1:" + silentPort + "/ping: "),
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
