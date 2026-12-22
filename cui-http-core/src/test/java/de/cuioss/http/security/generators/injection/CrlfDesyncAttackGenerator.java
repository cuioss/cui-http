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
package de.cuioss.http.security.generators.injection;

import de.cuioss.http.security.validation.CharacterValidationConstants;
import de.cuioss.test.generator.Generators;
import de.cuioss.test.generator.TypedGenerator;

import java.util.Objects;
import java.util.function.IntPredicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Generator for CRLF-powered desync payloads: one HTTP component that, once a front-end
 * percent-decodes it and writes it into an upstream HTTP/1.1 request, ends the request line,
 * injects a header or starts a second request.
 *
 * <p>The attack class is described in the PortSwigger research "CRLF-Powered Desync Attacks:
 * Beheading HTTP Streams". The payloads are composed from the techniques the article describes;
 * they are not byte-for-byte copies of its examples, whose targets are anonymised.</p>
 *
 * <h3>Composed, not picked</h3>
 * <p>A payload has three independent coordinates, each reported by a fingerprint that reads the
 * payload itself and never consults a pipeline:</p>
 * <ul>
 *   <li>the {@link Family} - which technique the injected block performs
 *       ({@link #familyOf(String)}),</li>
 *   <li>the {@link LineBreak} - how every line break of the block is spelled
 *       ({@link #lineBreakOf(String)}),</li>
 *   <li>the {@link Encoding} - whether the rest of the block is encoded only where the surface
 *       demands it or completely ({@link #encodingOf(String)}).</li>
 * </ul>
 * <p>{@link #next()} draws all three at random. {@link #generate(Family, LineBreak, Encoding)}
 * fixes them, so a test can cover every combination instead of sampling for it.</p>
 *
 * <h3>Component-shaped output, one surface per instance</h3>
 * <p>Every value is the content of exactly one HTTP component, chosen by the {@link Surface} the
 * instance was created for and reported by {@link #getSurface()}. Its wire form holds only
 * characters the surface admits and well-formed percent-escapes: the line breaks are always
 * percent-encoded, so nothing in the wire form is a raw control character. {@link #decode(String)}
 * yields the form an intermediary produces by percent-decoding the value.</p>
 * <ul>
 *   <li>{@link Surface#URL_PATH} (the no-argument constructor) - validate with
 *       {@code URLPathValidationPipeline}.</li>
 *   <li>{@link Surface#PARAMETER_VALUE} ({@link ForParameterValue}) - validate with
 *       {@code URLParameterValidationPipeline}.</li>
 *   <li>{@link Surface#HEADER_VALUE} ({@link ForHeaderValue}) - validate with
 *       {@code HTTPHeaderValidationPipeline} for {@code HEADER_VALUE}.</li>
 *   <li>{@link Surface#COOKIE_VALUE} ({@link ForCookieValue}) - validate with
 *       {@code CookiePrefixValidationStage.validateCookie(Cookie)}.</li>
 * </ul>
 *
 * <h3>Security Standards</h3>
 * <ul>
 *   <li>CWE-93: Improper Neutralization of CRLF Sequences</li>
 *   <li>CWE-113: Improper Neutralization of CRLF Sequences in HTTP Headers</li>
 *   <li>CWE-444: Inconsistent Interpretation of HTTP Requests</li>
 * </ul>
 *
 * @see <a href="https://portswigger.net/research/crlf-powered-desync-attacks">CRLF-Powered Desync Attacks</a>
 * @since 1.0
 */
public class CrlfDesyncAttackGenerator implements TypedGenerator<String> {

    /** The technique an injected block performs. */
    public enum Family {

        /** Ends the request line and injects one header, followed by a pad header. */
        REQUEST_HEADER_INJECTION,

        /** A probe whose invalid syntax makes a vulnerable back-end answer 505, 501 or 417. */
        DETECTION_PROBE,

        /** Ends the header block with an empty line and appends a complete second request. */
        REQUEST_SPLITTING,

        /** Injects {@code Transfer-Encoding: chunked} or a {@code Content-Length} (CL.TE, 0.CL). */
        FRAMING_HEADER,

        /** Injects {@code Expect: 100-continue} in front of a tunnelled request. */
        EXPECT_TUNNELLING,

        /** A {@code HEAD} request sized with {@code Range}, which makes a front-end over-read. */
        HEAD_RANGE_OVERREAD,

        /** Injects a routing header without ending the request line: the block lands in a header. */
        ROUTING_HEADER,

        /** Injects response headers and ends the response header block, optionally with a body. */
        RESPONSE_HEADER_INJECTION,

        /** Ends the request line with an {@code HTTP/2} token, for an HTTP/2 to HTTP/1.1 downgrade. */
        HTTP2_DOWNGRADE
    }

    /**
     * How a line break is spelled in the wire form.
     *
     * <p>The article uses the percent-encoded {@code CR LF} pair. The bare and the reversed
     * spellings go beyond it: they are the line terminators lenient parsers accept as well.</p>
     */
    public enum LineBreak {

        /** {@code %0d%0a}. */
        CRLF_LOWER("%0d%0a", "\r\n"),

        /** {@code %0D%0A}. */
        CRLF_UPPER("%0D%0A", "\r\n"),

        /** {@code %0d%0A}. */
        CRLF_MIXED("%0d%0A", "\r\n"),

        /** A line feed alone, {@code %0a}. */
        BARE_LF("%0a", "\n"),

        /** A carriage return alone, {@code %0d}. */
        BARE_CR("%0d", "\r"),

        /** Line feed before carriage return, {@code %0a%0d}. */
        REVERSED("%0a%0d", "\n\r");

        private final String spelling;
        private final String raw;

        LineBreak(String spelling, String raw) {
            this.spelling = spelling;
            this.raw = raw;
        }

        /**
         * @return the percent-encoded spelling, as it appears in a generated payload
         */
        public String spelling() {
            return spelling;
        }

        /**
         * @return the characters the spelling decodes to
         */
        public String raw() {
            return raw;
        }
    }

    /** How much of the injected block is percent-encoded. */
    public enum Encoding {

        /** Only the characters the surface does not admit are encoded. */
        MINIMAL,

        /** Every character of the injected block is encoded; the benign prefix stays literal. */
        FULL
    }

    /** The HTTP component a payload is shaped for. */
    public enum Surface {

        /** A URL path component. */
        URL_PATH(CharacterValidationConstants.RFC3986_PATH_CHARS,
            "/", "/images/", "/robots.txt", "/api/v1/items", "/static/app.js", "/docs/"),

        /** A query parameter value. */
        PARAMETER_VALUE(CharacterValidationConstants.RFC3986_QUERY_CHARS,
                "abc", "1", "search", "en-US"),

        /** A header value, such as the value of a {@code Cookie} header. */
        HEADER_VALUE(CharacterValidationConstants.RFC3986_PATH_CHARS,
                "sess=abc", "sid=42;theme=dark", "7f3a9c", "abc"),

        /** The value of one cookie. */
        COOKIE_VALUE(CharacterValidationConstants.RFC6265_COOKIE_OCTET,
                "abc", "7f3a9c", "eyJhIjoxfQ");

        private final IntPredicate literalCharacters;
        private final String[] prefixes;

        Surface(IntPredicate literalCharacters, String... prefixes) {
            this.literalCharacters = literalCharacters;
            this.prefixes = prefixes;
        }

        private boolean admitsLiterally(char character) {
            return character != '%' && literalCharacters.test(character);
        }
    }

    /** The generator for {@link Surface#PARAMETER_VALUE}. */
    public static final class ForParameterValue extends CrlfDesyncAttackGenerator {

        /** Creates a generator that emits parameter-value shaped payloads. */
        public ForParameterValue() {
            super(Surface.PARAMETER_VALUE);
        }
    }

    /** The generator for {@link Surface#HEADER_VALUE}. */
    public static final class ForHeaderValue extends CrlfDesyncAttackGenerator {

        /** Creates a generator that emits header-value shaped payloads. */
        public ForHeaderValue() {
            super(Surface.HEADER_VALUE);
        }
    }

    /** The generator for {@link Surface#COOKIE_VALUE}. */
    public static final class ForCookieValue extends CrlfDesyncAttackGenerator {

        /** Creates a generator that emits cookie-value shaped payloads. */
        public ForCookieValue() {
            super(Surface.COOKIE_VALUE);
        }
    }

    /** Stands for one line break while a block is composed; replaced by the chosen spelling. */
    private static final char BREAK = '\n';

    private static final String PAD_HEADER = "X: x";
    private static final String HTTP_1_1 = " HTTP/1.1";
    private static final String HTTP_2 = " HTTP/2";

    private static final String[] HTTP_1_VERSIONS = {HTTP_1_1, " HTTP/1.0"};
    private static final String[] INJECTED_HEADERS = {
            "Content-Length: X", "Foo: bar", "Random_header: asdf", "X-Injected: 1", "X-Forwarded-For: 127.0.0.1"};
    private static final String[] PROBES = {
            " HTTP/13.37" + BREAK + "Foo: bar",
            HTTP_1_1 + BREAK + "Transfer-Encoding: x" + BREAK + PAD_HEADER,
            HTTP_1_1 + BREAK + "Transfer-Encoding: notchunked" + BREAK + PAD_HEADER,
            HTTP_1_1 + BREAK + "Expect: asdf" + BREAK + PAD_HEADER};
    private static final String[] HOSTS = {"example.com", "localhost", "internal.example"};
    private static final String[] SPLIT_METHODS = {"TRACE", "GET", "OPTIONS", "POST"};
    private static final String[] TUNNELLED_METHODS = {"TRACE", "GET"};
    private static final String[] SECOND_REQUEST_PATHS = {"/", "/status", "/internal/metrics", "/api/account"};
    private static final String[] ROUTING_HEADERS = {
            "Host: x", "Host: localhost", "X-Original-Url: /internal", "X-Rewrite-Url: /internal",
            "X-Forwarded-Host: internal.example"};
    private static final String[] RESPONSE_HEADERS = {
            "X-In-Hdr: 1", "Set-Cookie: Sess=abc", "Content-Length: 0",
            "CDN-Cache-Control: private=\"Location\"", "Content-Type: text/html;charset=ISO-2022-JP"};
    private static final String[] RESPONSE_BODIES = {"", "<script>alert(1)</script>"};

    private static final Pattern FIRST_LINE_BREAK = Pattern.compile("(?:%0[dDaA])+");
    private static final Pattern FULLY_ENCODED_BLOCK = Pattern.compile("(?:%[0-9a-fA-F]{2})+");
    private static final Pattern REQUEST_LINE_END = Pattern.compile("^[^\\n]* HTTP/(\\d[\\d.]*)\\n");
    private static final Pattern NUMERIC_CONTENT_LENGTH = Pattern.compile("Content-Length: \\d");

    private final Surface surface;

    /** Creates a generator that emits URL-path shaped payloads. */
    public CrlfDesyncAttackGenerator() {
        this(Surface.URL_PATH);
    }

    /**
     * Creates a generator for the given surface.
     *
     * @param surface the component every generated payload is shaped for, must not be null
     */
    public CrlfDesyncAttackGenerator(Surface surface) {
        this.surface = Objects.requireNonNull(surface, "surface");
    }

    /**
     * Reports the component every value of this instance is shaped for.
     *
     * @return the target surface, never null
     */
    public Surface getSurface() {
        return surface;
    }

    @Override
    public String next() {
        return generate(pick(Family.values()), pick(LineBreak.values()), pick(Encoding.values()));
    }

    /**
     * Generates a payload with exactly the given coordinates; the remaining details - prefix,
     * header, method, numbers - are drawn at random.
     *
     * @param family the technique of the injected block, must not be null
     * @param lineBreak the spelling of every line break of the block, must not be null
     * @param encoding how much of the block is percent-encoded, must not be null
     * @return a payload shaped for {@link #getSurface()}
     */
    public String generate(Family family, LineBreak lineBreak, Encoding encoding) {
        Objects.requireNonNull(family, "family");
        Objects.requireNonNull(lineBreak, "lineBreak");
        Objects.requireNonNull(encoding, "encoding");
        return pick(surface.prefixes) + encode(blockOf(family), lineBreak, encoding);
    }

    private String blockOf(Family family) {
        return switch (family) {
            case REQUEST_HEADER_INJECTION ->
                pick(HTTP_1_VERSIONS) + BREAK + pick(INJECTED_HEADERS) + BREAK + PAD_HEADER;
            case DETECTION_PROBE -> pick(PROBES);
            case REQUEST_SPLITTING -> HTTP_1_1 + BREAK + "Host: " + pick(HOSTS) + BREAK
                    + (randomSelection(2) == 0 ? "" : "Connection: keep-alive" + BREAK)
                    + BREAK + secondRequest(pick(SPLIT_METHODS), HTTP_1_1);
            case FRAMING_HEADER -> HTTP_1_1 + BREAK
                    + (randomSelection(2) == 0 ? "Transfer-Encoding: chunked" : "Content-Length: " + number(1, 100))
                    + BREAK + PAD_HEADER;
            case EXPECT_TUNNELLING -> HTTP_1_1 + BREAK + "Expect: 100-continue" + BREAK
                    + BREAK + secondRequest(pick(TUNNELLED_METHODS), HTTP_1_1);
            case HEAD_RANGE_OVERREAD -> HTTP_1_1 + BREAK + "Range: bytes=1-2" + BREAK
                    + BREAK + "HEAD " + pick(SECOND_REQUEST_PATHS) + HTTP_1_1 + BREAK
                    + "Range: bytes=1-" + number(100, 999) + BREAK + PAD_HEADER;
            case ROUTING_HEADER ->
                BREAK + pick(ROUTING_HEADERS) + (randomSelection(2) == 0 ? "" : BREAK + PAD_HEADER);
            case RESPONSE_HEADER_INJECTION ->
                "" + BREAK + pick(RESPONSE_HEADERS) + BREAK + BREAK + pick(RESPONSE_BODIES);
            case HTTP2_DOWNGRADE -> HTTP_2 + BREAK + "Expect: 100-continue" + BREAK
                    + BREAK + secondRequest(pick(TUNNELLED_METHODS), HTTP_2);
        };
    }

    private String secondRequest(String method, String version) {
        return method + " " + pick(SECOND_REQUEST_PATHS) + version + BREAK + PAD_HEADER;
    }

    private String encode(String block, LineBreak lineBreak, Encoding encoding) {
        StringBuilder encoded = new StringBuilder(block.length() * 3);
        for (int index = 0; index < block.length(); index++) {
            char character = block.charAt(index);
            if (character == BREAK) {
                encoded.append(lineBreak.spelling());
            } else if (encoding == Encoding.FULL || !surface.admitsLiterally(character)) {
                encoded.append("%%%02x".formatted((int) character));
            } else {
                encoded.append(character);
            }
        }
        return encoded.toString();
    }

    /**
     * Reports how the line breaks of a payload are spelled, read from its first line break. Every
     * block this generator composes opens with a single line break - an empty line never comes
     * first - so the first run of line-break escapes is exactly one spelling.
     *
     * @param payload a value produced by this generator, must not be null
     * @return the line-break spelling of {@code payload}
     * @throws IllegalArgumentException if {@code payload} carries no line break this generator emits
     */
    public static LineBreak lineBreakOf(String payload) {
        Matcher firstLineBreak = FIRST_LINE_BREAK.matcher(payload);
        if (firstLineBreak.find()) {
            for (LineBreak lineBreak : LineBreak.values()) {
                if (lineBreak.spelling().equals(firstLineBreak.group())) {
                    return lineBreak;
                }
            }
        }
        throw new IllegalArgumentException("Not a payload of this generator, no known line break: " + payload);
    }

    /**
     * Reports how much of a payload's injected block is percent-encoded.
     *
     * @param payload a value produced by this generator, must not be null
     * @return {@link Encoding#FULL} when everything from the first escape on is an escape,
     *         {@link Encoding#MINIMAL} otherwise
     * @throws IllegalArgumentException if {@code payload} carries no percent-escape
     */
    public static Encoding encodingOf(String payload) {
        int blockStart = payload.indexOf('%');
        if (blockStart < 0) {
            throw new IllegalArgumentException("Not a payload of this generator, no percent-escape: " + payload);
        }
        return FULLY_ENCODED_BLOCK.matcher(payload.substring(blockStart)).matches() ? Encoding.FULL : Encoding.MINIMAL;
    }

    /**
     * Reports the technique a payload performs, read from the structure of its decoded block:
     * whether it ends the request line, with which version token, whether it holds an empty line,
     * and which header it injects.
     *
     * @param payload a value produced by this generator, must not be null
     * @return the family of {@code payload}
     * @throws IllegalArgumentException if {@code payload} carries no line break this generator emits
     */
    public static Family familyOf(String payload) {
        String lines = percentDecode(payload.replace(lineBreakOf(payload).spelling(), String.valueOf(BREAK)));
        boolean holdsEmptyLine = lines.contains("" + BREAK + BREAK);
        Matcher requestLineEnd = REQUEST_LINE_END.matcher(lines);
        if (!requestLineEnd.find()) {
            return holdsEmptyLine ? Family.RESPONSE_HEADER_INJECTION : Family.ROUTING_HEADER;
        }
        String version = requestLineEnd.group(1);
        if ("2".equals(version)) {
            return Family.HTTP2_DOWNGRADE;
        }
        if ("13.37".equals(version) || lines.contains("Transfer-Encoding: x" + BREAK)
                || lines.contains("Transfer-Encoding: notchunked") || lines.contains("Expect: asdf")) {
            return Family.DETECTION_PROBE;
        }
        if (lines.contains("Range: bytes=")) {
            return Family.HEAD_RANGE_OVERREAD;
        }
        if (lines.contains("Expect: 100-continue")) {
            return Family.EXPECT_TUNNELLING;
        }
        if (holdsEmptyLine) {
            return Family.REQUEST_SPLITTING;
        }
        if (lines.contains("Transfer-Encoding: chunked") || NUMERIC_CONTENT_LENGTH.matcher(lines).find()) {
            return Family.FRAMING_HEADER;
        }
        return Family.REQUEST_HEADER_INJECTION;
    }

    /**
     * Percent-decodes a payload the way a decoding intermediary does, so the result carries the
     * raw line breaks the wire form hides.
     *
     * @param payload a value produced by this generator, must not be null
     * @return {@code payload} with every percent-escape replaced by the character it encodes
     * @throws IllegalArgumentException if {@code payload} holds a truncated or non-hexadecimal
     *         percent-escape, which no value of this generator does
     */
    public static String decode(String payload) {
        return percentDecode(payload);
    }

    private static String percentDecode(String value) {
        StringBuilder decoded = new StringBuilder(value.length());
        int index = 0;
        while (index < value.length()) {
            char character = value.charAt(index);
            if (character == '%') {
                int high = index + 2 < value.length() ? Character.digit(value.charAt(index + 1), 16) : -1;
                int low = index + 2 < value.length() ? Character.digit(value.charAt(index + 2), 16) : -1;
                if (high < 0 || low < 0) {
                    throw new IllegalArgumentException(
                            "Not a value of this generator, malformed percent-escape at index " + index + ": " + value);
                }
                decoded.append((char) (high * 16 + low));
                index += 3;
            } else {
                decoded.append(character);
                index++;
            }
        }
        return decoded.toString();
    }

    private int number(int low, int high) {
        return Generators.integers(low, high).next();
    }

    private <T> T pick(T[] choices) {
        return choices[randomSelection(choices.length)];
    }

    /**
     * Selects a random index in the range {@code [0, max)} using the cui-test-generator
     * infrastructure, so the selection is governed by the framework seed.
     *
     * @param max exclusive upper bound (number of choices), must be positive
     * @return a pseudo-random index in {@code [0, max)}
     */
    private int randomSelection(int max) {
        return Generators.integers(0, max - 1).next();
    }

    @Override
    public Class<String> getType() {
        return String.class;
    }
}
