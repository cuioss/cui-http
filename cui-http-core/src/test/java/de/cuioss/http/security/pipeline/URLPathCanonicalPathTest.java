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
package de.cuioss.http.security.pipeline;

import de.cuioss.http.security.config.SecurityConfiguration;
import de.cuioss.http.security.core.HttpSecurityValidator;
import de.cuioss.http.security.core.UrlSecurityFailureType;
import de.cuioss.http.security.core.ValidationType;
import de.cuioss.http.security.data.CanonicalPath;
import de.cuioss.http.security.exceptions.UrlSecurityException;
import de.cuioss.http.security.generators.url.DecodedURLPathGenerator;
import de.cuioss.http.security.generators.url.ValidURLPathGenerator;
import de.cuioss.http.security.monitoring.SecurityEventCounter;
import de.cuioss.test.generator.junit.EnableGeneratorController;
import de.cuioss.test.generator.junit.GeneratorSeed;
import de.cuioss.test.generator.junit.parameterized.TypeGeneratorSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.lang.reflect.Method;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The two entry points of {@link URLPathValidationPipeline} that return both forms of a path:
 * {@link URLPathValidationPipeline#validateWirePath(String)} for the path as it stood on the
 * request line, and {@link URLPathValidationPipeline#validateDecodedPath(String)} for a path that
 * is already percent-decoded.
 *
 * <p>The round-trip assertions decode with {@link URLDecoder}, which shares no code with the
 * production decoder.</p>
 */
@EnableGeneratorController
@GeneratorSeed(4711L)
@DisplayName("URL path pipeline: decoded form and wire form")
class URLPathCanonicalPathTest {

    /** U+FDFA, percent-encoded: one code point that NFKC folds to eighteen characters. */
    private static final String LIGATURE_OF_EIGHTEEN = "%EF%B7%BA";

    /** Fifteen Arabic letters of two octets each and three spaces, each octet as three characters. */
    private static final int WIRE_LENGTH_OF_ITS_FOLDED_FORM = 15 * 6 + 3 * 3;

    private SecurityEventCounter eventCounter;
    private URLPathValidationPipeline pipeline;

    @BeforeEach
    void setUp() {
        eventCounter = new SecurityEventCounter();
        pipeline = new URLPathValidationPipeline(SecurityConfiguration.strict(), eventCounter);
    }

    /** Decodes a wire form as a path: a plus sign stands for itself, which URLDecoder would read as a space. */
    private static String decodeOnce(String wire) {
        return URLDecoder.decode(wire.replace("+", "%2B"), StandardCharsets.UTF_8);
    }

    private static UrlSecurityException rejection(Executable call) {
        return assertThrows(UrlSecurityException.class, call);
    }

    /**
     * The path-parameter policy is held by the pipeline but is neither part of its rendered form
     * nor of its public API: the rendering stays free of the configuration, and the stages remain
     * the only composition the class exposes.
     */
    @Test
    @DisplayName("keeps the path-parameter policy out of toString() and out of the public API")
    void shouldKeepThePathParameterPolicyInternal() {
        String rendered = pipeline.toString();
        List<String> publicMethods = Arrays.stream(URLPathValidationPipeline.class.getMethods())
                .map(Method::getName).toList();

        assertAll(
                () -> assertTrue(rendered.contains("PatternMatchingStage"),
                        "The rendering lists the stages: " + rendered),
                () -> assertFalse(rendered.contains("SecurityConfiguration"),
                        "The rendering must not include the configuration: " + rendered),
                () -> assertFalse(rendered.contains("pathParameterPolicy"),
                        "The rendering must not include the policy field: " + rendered),
                () -> assertTrue(publicMethods.contains("getStages")),
                () -> assertFalse(publicMethods.contains("getPathParameterPolicy"),
                        "The policy field must not be exposed by a generated accessor"));
    }

    @Nested
    @DisplayName("validateWirePath")
    class WirePath {

        @Test
        @DisplayName("returns a decoded form and a wire form whose single decode equals the decoded form")
        void shouldReturnBothFormsOfAPathWithSpacePercentPipeAndUmlaut() {
            CanonicalPath path = pipeline.validateWirePath("/files/a%20b%25c%7Cd/%C3%BC").orElseThrow();

            assertAll(
                    () -> assertEquals("/files/a b%c|d/\u00FC", path.decoded()),
                    () -> assertEquals("/files/a%20b%25c%7Cd/%C3%BC", path.wire()),
                    () -> assertEquals(path.decoded(), decodeOnce(path.wire()),
                            "decoding the wire form once yields the decoded form"),
                    () -> assertEquals(Optional.of(path.decoded()), pipeline.validate(path.wire()),
                            "validating the wire form yields the same decoded form"));
        }

        @Test
        @DisplayName("returns the decoded form validate returns")
        void shouldAgreeWithValidateOnTheDecodedForm() {
            String wirePath = "/api/users/J%C3%BCrgen%20M/orders";

            assertEquals(pipeline.validate(wirePath).orElseThrow(),
                    pipeline.validateWirePath(wirePath).orElseThrow().decoded());
        }

        @ParameterizedTest
        @CsvSource(delimiter = '|', textBlock = """
                /api/users/123              | /api/users/123        | /api/users/123
                /a%2Bb                      | /a+b                  | /a+b
                /a+b                        | /a+b                  | /a+b
                /j%c3%bcrgen                | /j\u00FCrgen          | /j%C3%BCrgen
                /%7Euser                    | /~user                | /~user
                /api/./users//123           | /api/users/123        | /api/users/123
                /docs/                      | /docs/                | /docs/
                /caf%C3%A9/men%C3%BC%20f    | /caf\u00E9/men\u00FC f | /caf%C3%A9/men%C3%BC%20f
                /a%3Cb%3Ec%5Ed              | /a<b>c^d              | /a%3Cb%3Ec%5Ed
                /                           | /                     | /
                """)
        @DisplayName("writes the canonical wire form: upper-case hex, only the characters a segment does not admit")
        void shouldWriteTheCanonicalWireForm(String wirePath, String decoded, String canonicalWire) {
            assertEquals(Optional.of(new CanonicalPath(decoded, canonicalWire)), pipeline.validateWirePath(wirePath));
        }

        @Test
        @DisplayName("returns an empty path as an empty pair and null as empty")
        void shouldHandleEmptyAndNull() {
            assertAll(
                    () -> assertEquals(Optional.of(new CanonicalPath("", "")), pipeline.validateWirePath("")),
                    () -> assertEquals(Optional.empty(), pipeline.validateWirePath(null)));
        }

        @ParameterizedTest
        @TypeGeneratorSource(value = ValidURLPathGenerator.class, count = 100)
        @DisplayName("round-trips every generated valid path that validate accepts")
        void shouldRoundTripGeneratedValidPaths(String wirePath) {
            String decoded = pipeline.validate(wirePath).orElseThrow();

            CanonicalPath path = pipeline.validateWirePath(wirePath).orElseThrow();

            assertAll(wirePath,
                    () -> assertEquals(decoded, path.decoded()),
                    () -> assertEquals(decoded, decodeOnce(path.wire())),
                    () -> assertEquals(Optional.of(decoded), pipeline.validate(path.wire())));
        }

        @ParameterizedTest
        @CsvSource(delimiter = '|', textBlock = """
                /files/../etc/passwd    | PATH_TRAVERSAL_DETECTED
                /files/a%00b            | NULL_BYTE_INJECTION
                /files/a%0Ab            | CONTROL_CHARACTERS
                /files/a%252Fb          | DOUBLE_ENCODING
                /files/a%2Fb            | ENCODED_PATH_SEPARATOR
                /files/a b              | INVALID_CHARACTER
                /api;x=1/admin          | MATRIX_PARAMETER_DETECTED
                """)
        @DisplayName("rejects what validate rejects, with the same failure type, and counts it once")
        void shouldRejectWithTheFailureTypeOfValidate(String wirePath, UrlSecurityFailureType expected) {
            UrlSecurityException fromValidate = rejection(() -> pipeline.validate(wirePath));
            long countedBefore = eventCounter.getCount(expected);

            UrlSecurityException exception = rejection(() -> pipeline.validateWirePath(wirePath));

            assertAll(
                    () -> assertEquals(expected, exception.getFailureType()),
                    () -> assertEquals(fromValidate.getFailureType(), exception.getFailureType()),
                    () -> assertEquals(ValidationType.URL_PATH, exception.getValidationType()),
                    () -> assertEquals(wirePath, exception.getOriginalInput()),
                    () -> assertEquals(countedBefore + 1, eventCounter.getCount(expected)));
        }

        /**
         * {@code lenient()} admits a percent-encoded separator and returns it decoded (ADR-0029).
         * The wire form is built from the decoded form, so it holds the separator itself: the
         * configuration gave up the segment structure of the request, and the wire form says so
         * instead of restoring an escape the decoded form no longer distinguishes.
         */
        @Test
        @DisplayName("under a configuration that admits an encoded separator, the wire form holds the separator")
        void shouldForwardAnAdmittedEncodedSeparatorAsASeparator() {
            URLPathValidationPipeline lenient = new URLPathValidationPipeline(SecurityConfiguration.lenient(),
                    eventCounter);

            assertEquals(Optional.of(new CanonicalPath("/files/a/b", "/files/a/b")),
                    lenient.validateWirePath("/files/a%2Fb"));
        }

        /**
         * The decoded form does not record how a character was spelled, so an escaped semicolon
         * comes back as the character where the configuration admits path parameters (ADR-0030).
         * A next hop that strips path parameters before it decodes reads the two differently;
         * the default configuration rejects both spellings.
         */
        @Test
        @DisplayName("under a configuration that admits path parameters, the wire form holds the semicolon")
        void shouldForwardAnAdmittedEncodedSemicolonAsASemicolon() {
            URLPathValidationPipeline admitting = new URLPathValidationPipeline(
                    SecurityConfiguration.strict().withPathParameters(true), eventCounter);

            assertAll(
                    () -> assertEquals(Optional.of(new CanonicalPath("/api;x=1/admin", "/api;x=1/admin")),
                            admitting.validateWirePath("/api%3Bx=1/admin")),
                    () -> assertEquals(UrlSecurityFailureType.MATRIX_PARAMETER_DETECTED,
                            rejection(() -> pipeline.validateWirePath("/api%3Bx=1/admin")).getFailureType()));
        }

        /**
         * {@code lenient()} admits unencoded extended ASCII, which the wire form escapes: six
         * characters per two-octet letter. A path that fits {@code maxPathLength} as sent can
         * exceed it as forwarded, and is then rejected instead of being forwarded past the limit.
         */
        @Test
        @DisplayName("rejects a path whose wire form exceeds the length limit, reported against the caller's input")
        void shouldRejectAPathWhoseWireFormExceedsTheLengthLimit() {
            SecurityConfiguration lenient = SecurityConfiguration.lenient();
            URLPathValidationPipeline lenientPipeline = new URLPathValidationPipeline(lenient, eventCounter);
            String rawPath = "/" + "\u00FC".repeat(lenient.maxPathLength() / 2);

            assertEquals(Optional.of(rawPath), lenientPipeline.validate(rawPath), "the input itself is within the limit");
            UrlSecurityException exception = rejection(() -> lenientPipeline.validateWirePath(rawPath));

            assertAll(
                    () -> assertEquals(UrlSecurityFailureType.PATH_TOO_LONG, exception.getFailureType()),
                    () -> assertEquals(rawPath, exception.getOriginalInput()),
                    () -> assertEquals(1, eventCounter.getCount(UrlSecurityFailureType.PATH_TOO_LONG)));
        }

        /**
         * The second input {@code validate} accepts and this method rejects: Unicode
         * normalisation (NFKC) can make the decoded path longer than the input, and the wire form
         * of the longer path can exceed the limit the input kept. U+FDFA is one code point, nine
         * characters on the wire, and folds to eighteen characters whose wire form has
         * ninety-nine.
         */
        @Test
        @DisplayName("rejects a path whose folded form exceeds the length limit on the wire, under strict()")
        void shouldRejectAPathWhoseFoldedFormExceedsTheLengthLimitOnTheWire() {
            int maxPathLength = SecurityConfiguration.strict().maxPathLength();
            String expanding = "/" + LIGATURE_OF_EIGHTEEN.repeat(maxPathLength / WIRE_LENGTH_OF_ITS_FOLDED_FORM + 1);

            Optional<String> decoded = pipeline.validate(expanding);
            UrlSecurityException exception = rejection(() -> pipeline.validateWirePath(expanding));

            assertAll(
                    () -> assertTrue(expanding.length() < maxPathLength / 9, "the input is far within the limit"),
                    () -> assertTrue(decoded.isPresent(), "validate accepts the input"),
                    () -> assertEquals(UrlSecurityFailureType.PATH_TOO_LONG, exception.getFailureType()),
                    () -> assertEquals(expanding, exception.getOriginalInput()),
                    () -> assertEquals(1, eventCounter.getCount(UrlSecurityFailureType.PATH_TOO_LONG)));
        }

        @Test
        @DisplayName("accepts a path whose folded form still fits the length limit on the wire, under strict()")
        void shouldAcceptAPathWhoseFoldedFormFitsTheLengthLimitOnTheWire() {
            int maxPathLength = SecurityConfiguration.strict().maxPathLength();
            String expanding = "/" + LIGATURE_OF_EIGHTEEN.repeat(maxPathLength / WIRE_LENGTH_OF_ITS_FOLDED_FORM);

            CanonicalPath path = pipeline.validateWirePath(expanding).orElseThrow();

            assertAll(
                    () -> assertEquals(pipeline.validate(expanding).orElseThrow(), path.decoded()),
                    () -> assertEquals(1 + WIRE_LENGTH_OF_ITS_FOLDED_FORM * (maxPathLength / WIRE_LENGTH_OF_ITS_FOLDED_FORM),
                            path.wire().length()),
                    () -> assertEquals(path.decoded(), decodeOnce(path.wire())));
        }

        /**
         * An input that bears a scheme is not a path component, and the pipeline does not rewrite
         * it (ADR-0016): its single-dot and empty segments stay in both forms, where a path loses
         * them. Its escapes are resolved, and a dot-dot segment is rejected, as in a path. The
         * scheme itself is rejected only where it is one of the protocol-handler schemes, which
         * {@code strict()} checks.
         */
        @Test
        @DisplayName("returns a scheme-bearing input decoded but not dot-segment-normalised")
        void shouldNotNormaliseASchemeBearingInput() {
            CanonicalPath schemeBearing = pipeline.validateWirePath("http://example.com/a%20b/./c//d").orElseThrow();
            CanonicalPath path = pipeline.validateWirePath("/a%20b/./c//d").orElseThrow();
            UrlSecurityException exception = rejection(
                    () -> pipeline.validateWirePath("http://example.com/a/b/../c"));
            UrlSecurityException protocolHandler = rejection(() -> pipeline.validateWirePath("file://host/a/./b"));

            assertAll(
                    () -> assertEquals(UrlSecurityFailureType.SUSPICIOUS_PATTERN_DETECTED,
                            protocolHandler.getFailureType()),
                    () -> assertEquals(new CanonicalPath("http://example.com/a b/./c//d", "http://example.com/a%20b/./c//d"),
                            schemeBearing),
                    () -> assertEquals(new CanonicalPath("/a b/c/d", "/a%20b/c/d"), path),
                    () -> assertEquals(UrlSecurityFailureType.PATH_TRAVERSAL_DETECTED, exception.getFailureType()));
        }

        /**
         * Which preset rejects an input for its scheme: a scheme of the protocol handlers under
         * the two presets that fail on a suspicious pattern, and {@code http} under none.
         */
        @ParameterizedTest(name = "{0}: http passes, file is rejected: {2}")
        @MethodSource("presetsWithTheirAnswerToAProtocolHandler")
        @DisplayName("rejects a protocol-handler scheme under the presets that fail on a suspicious pattern")
        void shouldRejectAProtocolHandlerSchemeWhereThePresetFailsOnSuspiciousPatterns(String preset,
                SecurityConfiguration configuration, boolean rejectsProtocolHandler) {
            URLPathValidationPipeline underPreset = new URLPathValidationPipeline(configuration,
                    new SecurityEventCounter());

            assertEquals(rejectsProtocolHandler, configuration.failOnSuspiciousPatterns(),
                    "the setting of " + preset + "()");
            assertEquals(new CanonicalPath("http://example.com/a/./b", "http://example.com/a/./b"),
                    underPreset.validateWirePath("http://example.com/a/./b").orElseThrow());
            if (rejectsProtocolHandler) {
                assertEquals(UrlSecurityFailureType.SUSPICIOUS_PATTERN_DETECTED,
                        rejection(() -> underPreset.validateWirePath("file://host/a")).getFailureType());
            } else {
                assertEquals(new CanonicalPath("file://host/a", "file://host/a"),
                        underPreset.validateWirePath("file://host/a").orElseThrow());
            }
        }

        /**
         * The four presets, each with the answer its Javadoc and that of {@link CanonicalPath}
         * state for a protocol-handler scheme. The answers are written out and not read from
         * the configuration: they are what the documents promise.
         */
        static Stream<Arguments> presetsWithTheirAnswerToAProtocolHandler() {
            return Stream.of(
                    Arguments.of("strict", SecurityConfiguration.strict(), true),
                    Arguments.of("paranoid", SecurityConfiguration.paranoid(), true),
                    Arguments.of("defaults", SecurityConfiguration.defaults(), false),
                    Arguments.of("lenient", SecurityConfiguration.lenient(), false));
        }

        /**
         * The fold rewrites the path that is forwarded: a full-width letter comes back as the
         * ASCII letter, in both forms. A caller that routes on the decoded form and forwards the
         * wire form sends the next hop the path it authorised.
         */
        @Test
        @DisplayName("forwards the folded path: a full-width letter comes back as the ASCII letter")
        void shouldForwardTheFoldedPath() {
            CanonicalPath path = pipeline.validateWirePath("/%EF%BD%81dmin").orElseThrow();

            assertEquals(new CanonicalPath("/admin", "/admin"), path);
        }
    }

    @Nested
    @DisplayName("validateDecodedPath")
    class DecodedPath {

        static Stream<Arguments> decodedPathsWithTheirEncodedSpelling() {
            return Stream.of(
                    Arguments.of("/files/../etc", "/files/../etc", UrlSecurityFailureType.PATH_TRAVERSAL_DETECTED),
                    Arguments.of("/files/a/..", "/files/a/..", UrlSecurityFailureType.PATH_TRAVERSAL_DETECTED),
                    Arguments.of("/files/a\u0000b", "/files/a%00b", UrlSecurityFailureType.NULL_BYTE_INJECTION),
                    Arguments.of("/files/a\u0001b", "/files/a%01b", UrlSecurityFailureType.CONTROL_CHARACTERS),
                    Arguments.of("/files/a\nb", "/files/a%0Ab", UrlSecurityFailureType.CONTROL_CHARACTERS),
                    Arguments.of("/files/a%2Fb", "/files/a%252Fb", UrlSecurityFailureType.DOUBLE_ENCODING),
                    Arguments.of("/files/a\\b", "/files/a%5Cb", UrlSecurityFailureType.ENCODED_PATH_SEPARATOR),
                    Arguments.of("/files/a?b", "/files/a%3Fb", UrlSecurityFailureType.INVALID_CHARACTER),
                    Arguments.of("/files/a\u200Bb", "/files/a%E2%80%8Bb", UrlSecurityFailureType.INVALID_CHARACTER),
                    Arguments.of("/files/a\uFF0Fb", "/files/a%EF%BC%8Fb",
                            UrlSecurityFailureType.UNICODE_NORMALIZATION_CHANGED),
                    Arguments.of("/api;x=1/admin", "/api%3Bx=1/admin", UrlSecurityFailureType.MATRIX_PARAMETER_DETECTED));
        }

        @Test
        @DisplayName("accepts a decoded path with a space, a literal percent sign, a pipe and an umlaut")
        void shouldAcceptADecodedPathWithSpacePercentPipeAndUmlaut() {
            CanonicalPath path = pipeline.validateDecodedPath("/files/a b%c|d/\u00FC").orElseThrow();

            assertAll(
                    () -> assertEquals("/files/a b%c|d/\u00FC", path.decoded(), "the value is not decoded again"),
                    () -> assertEquals("/files/a%20b%25c%7Cd/%C3%BC", path.wire()),
                    () -> assertEquals(Optional.of(path), pipeline.validateWirePath(path.wire()),
                            "the wire form validates to the same pair"));
        }

        @Test
        @DisplayName("rejects a decoded path with a dot-dot segment as the traversal its encoded form is")
        void shouldRejectADecodedTraversal() {
            UrlSecurityException exception = rejection(() -> pipeline.validateDecodedPath("/files/../etc"));

            assertAll(
                    () -> assertEquals(rejection(() -> pipeline.validate("/files/../etc")).getFailureType(),
                            exception.getFailureType()),
                    () -> assertEquals(UrlSecurityFailureType.PATH_TRAVERSAL_DETECTED, exception.getFailureType()),
                    () -> assertEquals("/files/../etc", exception.getOriginalInput()));
        }

        /**
         * Each row is a decoded path and the encoded spelling of the same path. The decoded entry
         * must reject with the failure type the encoded spelling receives.
         */
        @ParameterizedTest(name = "{1}")
        @MethodSource("decodedPathsWithTheirEncodedSpelling")
        @DisplayName("rejects with the failure type the encoded spelling of the same path receives")
        void shouldRejectWithTheFailureTypeOfTheEncodedSpelling(String decodedPath, String encodedSpelling,
                UrlSecurityFailureType expected) {
            UrlSecurityException encoded = rejection(() -> pipeline.validate(encodedSpelling));
            long countedBefore = eventCounter.getCount(expected);

            UrlSecurityException exception = rejection(() -> pipeline.validateDecodedPath(decodedPath));

            assertAll(
                    () -> assertEquals(expected, exception.getFailureType()),
                    () -> assertEquals(encoded.getFailureType(), exception.getFailureType()),
                    () -> assertEquals(ValidationType.URL_PATH, exception.getValidationType()),
                    () -> assertEquals(decodedPath, exception.getOriginalInput(),
                            "the rejection names the value the caller passed, not the wire form derived from it"),
                    () -> assertEquals(countedBefore + 1, eventCounter.getCount(expected)));
        }

        @Test
        @DisplayName("rejects a path longer than the limit in its wire form")
        void shouldApplyTheLengthLimitToTheWireForm() {
            String decodedPath = "/" + "\u00FC".repeat(SecurityConfiguration.strict().maxPathLength() / 2);

            assertEquals(UrlSecurityFailureType.PATH_TOO_LONG,
                    rejection(() -> pipeline.validateDecodedPath(decodedPath)).getFailureType());
        }

        /**
         * A decoded path longer than the limit cannot have a wire form within it, so it is
         * rejected before a wire form is built - also where the oversized value holds something
         * that has no wire form at all.
         */
        @Test
        @DisplayName("rejects a decoded path longer than the limit before it builds a wire form")
        void shouldRejectAnOverlongDecodedPathBeforeEncodingIt() {
            String overlong = "/" + "a".repeat(SecurityConfiguration.strict().maxPathLength());
            String overlongWithSurrogate = overlong + "\uD800";

            UrlSecurityException exception = rejection(() -> pipeline.validateDecodedPath(overlong));

            assertAll(
                    () -> assertEquals(UrlSecurityFailureType.PATH_TOO_LONG, exception.getFailureType()),
                    () -> assertEquals(ValidationType.URL_PATH, exception.getValidationType()),
                    () -> assertEquals(overlong, exception.getOriginalInput()),
                    () -> assertEquals(1, eventCounter.getCount(UrlSecurityFailureType.PATH_TOO_LONG)),
                    () -> assertEquals(UrlSecurityFailureType.PATH_TOO_LONG,
                            rejection(() -> pipeline.validateDecodedPath(overlongWithSurrogate)).getFailureType()),
                    () -> assertEquals(0, eventCounter.getCount(UrlSecurityFailureType.INVALID_ENCODING)));
        }

        @Test
        @DisplayName("accepts a decoded path of exactly the maximum length")
        void shouldAcceptADecodedPathOfExactlyTheMaximumLength() {
            String atLimit = "/" + "a".repeat(SecurityConfiguration.strict().maxPathLength() - 1);

            assertEquals(Optional.of(new CanonicalPath(atLimit, atLimit)), pipeline.validateDecodedPath(atLimit));
        }

        @ParameterizedTest
        @ValueSource(strings = {"/files/a\uD800b", "/files/a\uDC00", "\uDBFF"})
        @DisplayName("rejects an unpaired surrogate, which has no UTF-8 encoding and so no wire form")
        void shouldRejectAnUnpairedSurrogate(String decodedPath) {
            UrlSecurityException exception = rejection(() -> pipeline.validateDecodedPath(decodedPath));

            assertAll(
                    () -> assertEquals(UrlSecurityFailureType.INVALID_ENCODING, exception.getFailureType()),
                    () -> assertEquals(ValidationType.URL_PATH, exception.getValidationType()),
                    () -> assertEquals(decodedPath, exception.getOriginalInput()),
                    () -> assertTrue(exception.getDetail().orElse("").startsWith("Unpaired surrogate (U+D"),
                            "the detail names the code point in escaped form: " + exception.getDetail()),
                    () -> assertEquals(1, eventCounter.getCount(UrlSecurityFailureType.INVALID_ENCODING)));
        }

        @Test
        @DisplayName("returns the normalised path: single-dot and empty segments are removed")
        void shouldReturnTheNormalisedDecodedForm() {
            assertEquals(Optional.of(new CanonicalPath("/docs/my file/v2", "/docs/my%20file/v2")),
                    pipeline.validateDecodedPath("/docs/./my file//v2"));
        }

        @Test
        @DisplayName("returns an empty path as an empty pair and null as empty")
        void shouldHandleEmptyAndNull() {
            assertAll(
                    () -> assertEquals(Optional.of(new CanonicalPath("", "")), pipeline.validateDecodedPath("")),
                    () -> assertEquals(Optional.empty(), pipeline.validateDecodedPath(null)));
        }

        @ParameterizedTest
        @TypeGeneratorSource(value = DecodedURLPathGenerator.class, count = 100)
        @DisplayName("accepts every generated decoded path, and its wire form, with one result")
        void shouldAcceptGeneratedDecodedPathsInBothForms(String decodedPath) {
            CanonicalPath fromDecoded = pipeline.validateDecodedPath(decodedPath).orElseThrow();
            CanonicalPath fromWire = pipeline.validateWirePath(DecodedURLPathGenerator.wireFormOf(decodedPath))
                    .orElseThrow();

            assertAll(decodedPath,
                    () -> assertEquals(decodedPath, fromDecoded.decoded(), "a legitimate decoded path is returned as it is"),
                    () -> assertEquals(decodedPath, decodeOnce(fromDecoded.wire())),
                    () -> assertEquals(fromDecoded, fromWire, "both inputs name the same path"),
                    () -> assertEquals(Optional.of(fromDecoded), pipeline.validateWirePath(fromDecoded.wire()),
                            "the canonical wire form is a fixed point"));
        }

        /**
         * The mistake the two method names exist to prevent: a decoded path handed to an entry
         * that expects the wire form is decoded a second time. An ordinary path is then rejected
         * for its space, and a literal {@code %41} is read as {@code A}.
         */
        @Test
        @DisplayName("differs from the wire-form entry exactly where a second decode would change the path")
        void shouldNotDecodeWhereTheWireFormEntryDoes() {
            assertAll(
                    () -> assertEquals(UrlSecurityFailureType.INVALID_CHARACTER,
                            rejection(() -> pipeline.validateWirePath("/files/a b")).getFailureType()),
                    () -> assertEquals("/files/a b", pipeline.validateDecodedPath("/files/a b").orElseThrow().decoded()),
                    () -> assertEquals("/files/A", pipeline.validateWirePath("/files/%41").orElseThrow().decoded()),
                    () -> assertEquals(UrlSecurityFailureType.DOUBLE_ENCODING,
                            rejection(() -> pipeline.validateDecodedPath("/files/%41")).getFailureType(),
                            "a literal percent sign before two hex digits has no wire form any configuration accepts"));
        }
    }

    /**
     * The stages of a pipeline built through the public constructor cannot break the round trip,
     * so these tests replace them through the package-private constructor.
     */
    @Nested
    @DisplayName("Fail-secure handling of a broken stage contract")
    class BrokenStageContract {

        private URLPathValidationPipeline pipelineOf(HttpSecurityValidator stage) {
            return new URLPathValidationPipeline(SecurityConfiguration.strict(), eventCounter, List.of(stage));
        }

        @Test
        @DisplayName("rejects a path whose wire form validates to another decoded form")
        void shouldRejectAWireFormThatDoesNotValidateToItsDecodedForm() {
            // Not idempotent: the stage decodes a space once and then lengthens what it is given
            URLPathValidationPipeline broken = pipelineOf(value -> Optional.of(value.replace("%20", " ") + " "));

            UrlSecurityException exception = rejection(() -> broken.validateWirePath("/a%20b"));

            assertAll(
                    () -> assertEquals(UrlSecurityFailureType.INVALID_ENCODING, exception.getFailureType()),
                    () -> assertEquals("/a%20b", exception.getOriginalInput()),
                    () -> assertEquals(Optional.of("Wire form of the path does not validate to the path it was built from"),
                            exception.getDetail()),
                    () -> assertEquals(1, eventCounter.getCount(UrlSecurityFailureType.INVALID_ENCODING)));
        }

        @Test
        @DisplayName("does not return a pair when a stage returns no value for a non-null path")
        void shouldNotReturnAPairWhenAStageReturnsNoValue() {
            URLPathValidationPipeline broken = pipelineOf(ignored -> Optional.empty());

            assertThrows(IllegalStateException.class, () -> broken.validateWirePath("/a"));
        }
    }
}
