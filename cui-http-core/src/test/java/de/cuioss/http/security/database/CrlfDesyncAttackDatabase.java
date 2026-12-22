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
package de.cuioss.http.security.database;

import de.cuioss.http.security.core.UrlSecurityFailureType;

import java.util.List;

/**
 * Database of the path-shaped attack vectors from the PortSwigger research "CRLF-Powered Desync
 * Attacks: Beheading HTTP Streams" (Tom Stacey and Tobia Righi, 2026).
 *
 * <p>The root cause the article describes is a front-end that percent-decodes the request path and
 * writes the decoded result into the HTTP/1.1 request it sends upstream - the Nginx
 * {@code proxy_pass http://backend$uri;} configuration is the canonical case. A percent-encoded
 * line break in the path then ends the request line, injects a header, or starts a second
 * request.</p>
 *
 * <h3>Provenance</h3>
 * <p>The article publishes no CVE identifier and anonymises its targets. Each entry reproduces the
 * <em>structure</em> of one technique - request-line terminator, line breaks, the injected
 * header and the pad header - as the article describes it; the entries are not byte-for-byte
 * copies of its request listings. The article section an entry is modelled on is named in its
 * description.</p>
 *
 * <h3>URL-path layer only</h3>
 * <p>Every entry is driven through {@code URLPathValidationPipeline}. Its wire form holds path
 * characters and well-formed percent-escapes only, so the verdict is reached in the decoding
 * stage, which finds the decoded control character. The entries verify that rejection alone: the
 * desync itself - framing conflict, response over-read, connection reuse - happens between two
 * intermediaries and has no expression at this layer.</p>
 *
 * <p>The applicability analysis, with the measured verdict of every pipeline and preset, is
 * {@code doc/http-security/analysis/crlf-powered-desync-analysis.adoc}.</p>
 *
 * @see <a href="https://portswigger.net/research/crlf-powered-desync-attacks">CRLF-Powered Desync Attacks</a>
 * @since 1.0
 */
public class CrlfDesyncAttackDatabase implements AttackDatabase {

    private static final String DECODED_LINE_BREAK_RATIONALE =
            "CONTROL_CHARACTERS is expected because the wire form is clean - path characters and well-formed percent-escapes - and DecodingStage finds the decoded CR, which is forbidden in a URL path.";

    public static final AttackTestCase REQUEST_LINE_HEADER_INJECTION = new AttackTestCase(
            "/%20HTTP/1.1%0d%0aContent-Length:%20X%0d%0aX:%20x",
            UrlSecurityFailureType.CONTROL_CHARACTERS,
            "Request Header Injection: an encoded space and version token end the upstream request line, the encoded CRLF starts an attacker-chosen header, and the pad header absorbs the rest of the original request line. The invalid Content-Length makes a vulnerable back-end answer 400.",
            DECODED_LINE_BREAK_RATIONALE
    );

    public static final AttackTestCase INVALID_VERSION_PROBE = new AttackTestCase(
            "/%20HTTP/13.37%0d%0aFoo:%20bar",
            UrlSecurityFailureType.CONTROL_CHARACTERS,
            "Detecting Request Header Injection: the injected request line carries an unsupported version token, so a back-end that received the decoded bytes answers 505 Version Not Supported.",
            DECODED_LINE_BREAK_RATIONALE
    );

    public static final AttackTestCase TRANSFER_ENCODING_PROBE = new AttackTestCase(
            "/%20HTTP/1.1%0d%0aTransfer-Encoding:%20x%0d%0aX:%20x",
            UrlSecurityFailureType.CONTROL_CHARACTERS,
            "Detecting Request Header Injection: an injected Transfer-Encoding with an unknown coding makes a vulnerable back-end answer 501 Not Implemented.",
            DECODED_LINE_BREAK_RATIONALE
    );

    public static final AttackTestCase EXPECT_PROBE = new AttackTestCase(
            "/%20HTTP/1.1%0d%0aExpect:%20asdf%0d%0aX:%20x",
            UrlSecurityFailureType.CONTROL_CHARACTERS,
            "AI-Generated Detection Techniques: an injected Expect header with an unknown expectation makes a vulnerable back-end answer 417 Expectation Failed and close the connection.",
            DECODED_LINE_BREAK_RATIONALE
    );

    public static final AttackTestCase REQUEST_SPLITTING_TRACE = new AttackTestCase(
            "/%20HTTP/1.1%0d%0aHost:%20example.com%0d%0a%0d%0aTRACE%20/%20HTTP/1.1%0d%0aX:%20x",
            UrlSecurityFailureType.CONTROL_CHARACTERS,
            "HTTP Request Splitting: two CRLF sequences in a row end the header block, so the bytes behind them are a complete second request. The article points out that this is a regular request boundary, not a parser discrepancy, and uses it for response queue poisoning.",
            DECODED_LINE_BREAK_RATIONALE
    );

    public static final AttackTestCase UPSTREAM_HOST_HEADER_INJECTION = new AttackTestCase(
            "/%0d%0aHost:%20x",
            UrlSecurityFailureType.CONTROL_CHARACTERS,
            "Header Injection via Custom Upstream Header: the front-end copies the decoded path into a header such as X-Original-Url, so the line break needs no request-line terminator - it leaves the header value and starts a new header.",
            DECODED_LINE_BREAK_RATIONALE
    );

    public static final AttackTestCase CHUNKED_TRANSFER_ENCODING_INJECTION = new AttackTestCase(
            "/%20HTTP/1.1%0d%0aTransfer-Encoding:%20chunked%0d%0aX:%20x",
            UrlSecurityFailureType.CONTROL_CHARACTERS,
            "CRLF-Powered CL.TE Desync Attacks: the front-end frames the request by its Content-Length while the injected Transfer-Encoding makes the back-end read it as chunked - a classic CL.TE desync reached without any header-parsing discrepancy.",
            DECODED_LINE_BREAK_RATIONALE
    );

    public static final AttackTestCase CONTENT_LENGTH_INJECTION = new AttackTestCase(
            "/images/%20HTTP/1.1%0d%0aContent-Length:%207%0d%0aX:%20x",
            UrlSecurityFailureType.CONTROL_CHARACTERS,
            "Browser-Powered 0.CL: the front-end sees no body while the injected Content-Length makes the back-end wait for one, so the start of the next request on the connection is consumed as that body.",
            DECODED_LINE_BREAK_RATIONALE
    );

    public static final AttackTestCase EXPECT_CONTINUE_TUNNELLING = new AttackTestCase(
            "/%20HTTP/1.1%0d%0aExpect:%20100-continue%0d%0a%0d%0aTRACE%20/%20HTTP/1.1%0d%0aX:%20x",
            UrlSecurityFailureType.CONTROL_CHARACTERS,
            "Bypassing Blind Request Tunnelling: the injected Expect: 100-continue draws an interim response the front-end does not expect, after which it reads until the connection closes and returns the response of the tunnelled request as well.",
            DECODED_LINE_BREAK_RATIONALE
    );

    public static final AttackTestCase ALLOWED_PREFIX_TUNNELLING = new AttackTestCase(
            "/robots.txt%20HTTP/1.1%0d%0aExpect:%20100-continue%0d%0a%0d%0aGET%20/config%20HTTP/1.1%0d%0aX:%20x",
            UrlSecurityFailureType.CONTROL_CHARACTERS,
            "Bypassing Access Controls via Request Tunnelling: the front-end authorises the request by its allowed path prefix, while the tunnelled request behind the empty line targets a path the front-end blocks.",
            DECODED_LINE_BREAK_RATIONALE
    );

    public static final AttackTestCase HEAD_RANGE_OVERREAD = new AttackTestCase(
            "/%20HTTP/1.1%0d%0aRange:%20bytes=1-2%0d%0a%0d%0aHEAD%20/%20HTTP/1.1%0d%0aRange:%20bytes=1-650%0d%0aX:%20x",
            UrlSecurityFailureType.CONTROL_CHARACTERS,
            "Browser-Powered Request Splitting - HEAD + Range: a HEAD response announces a Content-Length without a body, and Range sets that length freely, so the front-end over-reads exactly as far into the next response as the attacker chooses.",
            DECODED_LINE_BREAK_RATIONALE
    );

    public static final AttackTestCase HTTP2_DOWNGRADE_TUNNELLING = new AttackTestCase(
            "/%20HTTP/2%0d%0aExpect:%20100-continue%0d%0a%0d%0aGET%20/%20HTTP/2%0d%0aX:%20x",
            UrlSecurityFailureType.CONTROL_CHARACTERS,
            "Browser-Powered IP-Locked Desyncs: the same injection against an HTTP/2 front-end that downgrades to HTTP/1.1 upstream; the injected request line carries the HTTP/2 token of the original one.",
            DECODED_LINE_BREAK_RATIONALE
    );

    public static final AttackTestCase RESPONSE_HEADER_INJECTION = new AttackTestCase(
            "/%0d%0aX-In-Hdr:%201%0d%0a%0d%0a",
            UrlSecurityFailureType.CONTROL_CHARACTERS,
            "Response Header Injection: a redirect built from the decoded path, as in Nginx return 302 https://example.com$uri, writes the line break into the Location header, so the bytes behind it are a response header of their own.",
            DECODED_LINE_BREAK_RATIONALE
    );

    public static final AttackTestCase SET_COOKIE_INJECTION = new AttackTestCase(
            "/%0d%0aSet-Cookie:%20Sess=abc%0d%0a%0d%0a",
            UrlSecurityFailureType.CONTROL_CHARACTERS,
            "Cookie Tossing: response header injection used to set an attacker-chosen cookie on the vulnerable domain.",
            DECODED_LINE_BREAK_RATIONALE
    );

    public static final AttackTestCase REDIRECT_BODY_INJECTION = new AttackTestCase(
            "/abc%0d%0aCDN-Cache-Control:%20private=%22Location%22%0d%0a%0d%0a%3Cscript%3Ealert(1)%3C/script%3E",
            UrlSecurityFailureType.CONTROL_CHARACTERS,
            "XSS on a Redirect Response: an injected CDN-Cache-Control header makes the CDN strip the Location header, and the empty line behind it turns the rest of the path into a response body the browser renders.",
            DECODED_LINE_BREAK_RATIONALE
    );

    public static final AttackTestCase REDIRECT_BODY_CHARSET_INJECTION = new AttackTestCase(
            "/abc%0d%0aContent-Type:%20text/html;charset=ISO-2022-JP%0d%0a%0d%0a%3Cscript%3Ealert(1)%3C/script%3E",
            UrlSecurityFailureType.CONTROL_CHARACTERS,
            "XSS on a Redirect Response: an injected Content-Type declares the ISO-2022-JP charset, whose escape sequences let a body evade a WAF that inspects it as a single-byte encoding. The entry carries the charset declaration; the escape sequences themselves are left out.",
            DECODED_LINE_BREAK_RATIONALE
    );

    public static final AttackTestCase REVERSE_DESYNC_CONTENT_LENGTH_INJECTION = new AttackTestCase(
            "/%0d%0aContent-Length:%200%0d%0a%0d%0a",
            UrlSecurityFailureType.CONTROL_CHARACTERS,
            "Reverse Desync Attacks: an injected Content-Length of zero and an empty line end the response early, so what follows is read as a second response. The article reports the technique as usually blocked by response over-read.",
            DECODED_LINE_BREAK_RATIONALE
    );

    public static final AttackTestCase FULLY_ENCODED_HEADER_INJECTION = new AttackTestCase(
            "/%20%48%54%54%50%2f%31%2e%31%0d%0a%58%3a%20%78",
            UrlSecurityFailureType.CONTROL_CHARACTERS,
            "Request Header Injection with every byte of the injected block percent-encoded, the form the article's request notation produces. No literal of the block survives in the wire form for a string-matching filter to find.",
            DECODED_LINE_BREAK_RATIONALE
    );

    private static final List<AttackTestCase> ALL_ATTACK_TEST_CASES = List.of(
            REQUEST_LINE_HEADER_INJECTION,
            INVALID_VERSION_PROBE,
            TRANSFER_ENCODING_PROBE,
            EXPECT_PROBE,
            REQUEST_SPLITTING_TRACE,
            UPSTREAM_HOST_HEADER_INJECTION,
            CHUNKED_TRANSFER_ENCODING_INJECTION,
            CONTENT_LENGTH_INJECTION,
            EXPECT_CONTINUE_TUNNELLING,
            ALLOWED_PREFIX_TUNNELLING,
            HEAD_RANGE_OVERREAD,
            HTTP2_DOWNGRADE_TUNNELLING,
            RESPONSE_HEADER_INJECTION,
            SET_COOKIE_INJECTION,
            REDIRECT_BODY_INJECTION,
            REDIRECT_BODY_CHARSET_INJECTION,
            REVERSE_DESYNC_CONTENT_LENGTH_INJECTION,
            FULLY_ENCODED_HEADER_INJECTION
    );

    @Override
    public Iterable<AttackTestCase> getAttackTestCases() {
        return ALL_ATTACK_TEST_CASES;
    }

    @Override
    public String getDatabaseName() {
        return "CRLF-Powered Desync Attack Database";
    }

    @Override
    public String getDescription() {
        return "Database of the path-shaped vectors of the PortSwigger research 'CRLF-Powered Desync Attacks': request header injection, detection probes, request splitting, framing-header injection, request tunnelling, HEAD and Range over-read, and response header injection through a percent-encoded line break";
    }

    /**
     * JUnit 5 ArgumentsProvider for parameterized tests.
     *
     * <pre>
     * &#64;ParameterizedTest
     * &#64;ArgumentsSource(CrlfDesyncAttackDatabase.ArgumentsProvider.class)
     * void shouldRejectCrlfDesyncAttacks(AttackTestCase testCase) {
     *     // ...
     * }
     * </pre>
     *
     * @since 1.0
     */
    public static class ArgumentsProvider extends AttackDatabase.ArgumentsProvider<CrlfDesyncAttackDatabase> {
        // Implementation inherited - uses reflection to create database instance
    }
}
