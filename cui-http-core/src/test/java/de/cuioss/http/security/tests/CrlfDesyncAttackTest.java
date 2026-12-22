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
package de.cuioss.http.security.tests;

import de.cuioss.http.security.config.SecurityConfiguration;
import de.cuioss.http.security.core.HttpSecurityValidator;
import de.cuioss.http.security.core.UrlSecurityFailureType;
import de.cuioss.http.security.core.ValidationType;
import de.cuioss.http.security.data.Cookie;
import de.cuioss.http.security.database.AttackTestCase;
import de.cuioss.http.security.database.CrlfDesyncAttackDatabase;
import de.cuioss.http.security.exceptions.UrlSecurityException;
import de.cuioss.http.security.generators.cookie.ValidCookieGenerator;
import de.cuioss.http.security.generators.encoding.LineBreakMutationGenerator;
import de.cuioss.http.security.generators.encoding.LineBreakMutationGenerator.Mutation;
import de.cuioss.http.security.generators.header.ValidHTTPHeaderValueGenerator;
import de.cuioss.http.security.generators.injection.CrlfDesyncAttackGenerator;
import de.cuioss.http.security.generators.injection.CrlfDesyncAttackGenerator.Encoding;
import de.cuioss.http.security.generators.injection.CrlfDesyncAttackGenerator.Family;
import de.cuioss.http.security.generators.injection.CrlfDesyncAttackGenerator.LineBreak;
import de.cuioss.http.security.generators.injection.CrlfDesyncAttackGenerator.Surface;
import de.cuioss.http.security.generators.url.ValidURLParameterStringGenerator;
import de.cuioss.http.security.generators.url.ValidURLPathGenerator;
import de.cuioss.http.security.monitoring.SecurityEventCounter;
import de.cuioss.http.security.pipeline.ContentTypeValidationPipeline;
import de.cuioss.http.security.pipeline.HTTPHeaderValidationPipeline;
import de.cuioss.http.security.pipeline.URLParameterNameValidationPipeline;
import de.cuioss.http.security.pipeline.URLParameterValidationPipeline;
import de.cuioss.http.security.pipeline.URLPathValidationPipeline;
import de.cuioss.http.security.validation.CookiePrefixValidationStage;
import de.cuioss.test.generator.junit.EnableGeneratorController;
import de.cuioss.test.generator.junit.parameterized.TypeGeneratorSource;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.ArgumentsSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Tests for the attack class of the PortSwigger research "CRLF-Powered Desync Attacks: Beheading
 * HTTP Streams": a percent-encoded line break that a decoding front-end writes into an upstream
 * HTTP/1.1 request, where it ends the request line, injects a header or starts a second request.
 *
 * <h3>Structure</h3>
 * <p>One nested class per HTTP component. The payloads come from
 * {@link CrlfDesyncAttackGenerator}, whose {@code generate(Family, LineBreak, Encoding)} builds a
 * payload from fixed coordinates, so the tests iterate over <em>every</em> combination of
 * technique, line-break spelling and encoding instead of sampling for it. No test filters its
 * input, so none can pass by asserting nothing.</p>
 *
 * <h3>Known gaps</h3>
 * <p>{@link KnownGaps} is a characterization of what the library accepts today although the
 * analysis lists it as a gap. Each test there asserts the <em>current</em> acceptance. It is not
 * a statement that the behaviour is wanted: when a gap is closed, its test fails and is flipped
 * to a rejection in the same change. The gap identifiers are those of
 * {@code doc/http-security/analysis/crlf-powered-desync-analysis.adoc}.</p>
 *
 * <h3>Scope</h3>
 * <p>The library validates HTTP components. The desync itself - framing conflict, response
 * over-read, connection reuse - happens between two intermediaries and is not tested here.</p>
 *
 * @see <a href="https://portswigger.net/research/crlf-powered-desync-attacks">CRLF-Powered Desync Attacks</a>
 * @since 1.0
 */
@EnableGeneratorController
@DisplayName("CRLF-Powered Desync Attack Tests")
class CrlfDesyncAttackTest {

    /** Payloads drawn for each combination of family, line break and encoding. */
    private static final int DRAWS_PER_COORDINATE = 3;

    private static final String COORDINATES = "de.cuioss.http.security.tests.CrlfDesyncAttackTest#coordinates";
    private static final String COORDINATES_UNDER_REJECTING_PRESETS =
            "de.cuioss.http.security.tests.CrlfDesyncAttackTest#coordinatesUnderRejectingPresets";
    private static final String COORDINATES_UNDER_ALL_PRESETS =
            "de.cuioss.http.security.tests.CrlfDesyncAttackTest#coordinatesUnderAllPresets";
    private static final String LINE_BREAKS_UNDER_REJECTING_PRESETS =
            "de.cuioss.http.security.tests.CrlfDesyncAttackTest#lineBreaksUnderRejectingPresets";
    private static final String LINE_BREAKS_UNDER_ALL_PRESETS =
            "de.cuioss.http.security.tests.CrlfDesyncAttackTest#lineBreaksUnderAllPresets";
    private static final String SETTLED_MUTATION_SPELLINGS_UNDER_ALL_PRESETS =
            "de.cuioss.http.security.tests.CrlfDesyncAttackTest#settledMutationSpellingsUnderAllPresets";
    private static final String LINE_SEPARATOR_SPELLINGS_UNDER_ALL_PRESETS =
            "de.cuioss.http.security.tests.CrlfDesyncAttackTest#lineSeparatorSpellingsUnderAllPresets";

    /** The four presets of {@link SecurityConfiguration}. */
    enum Preset {
        STRICT, DEFAULT, PARANOID, LENIENT;

        SecurityConfiguration configuration() {
            return switch (this) {
                case STRICT -> SecurityConfiguration.strict();
                case DEFAULT -> SecurityConfiguration.defaults();
                case PARANOID -> SecurityConfiguration.paranoid();
                case LENIENT -> SecurityConfiguration.lenient();
            };
        }

        /** Whether the preset forbids control characters, and with them a line break in a URL path. */
        boolean rejectsLineBreakInPath() {
            return this != LENIENT;
        }
    }

    static Stream<Arguments> coordinates() {
        List<Arguments> coordinates = new ArrayList<>();
        for (Family family : Family.values()) {
            for (LineBreak lineBreak : LineBreak.values()) {
                for (Encoding encoding : Encoding.values()) {
                    coordinates.add(Arguments.of(family, lineBreak, encoding));
                }
            }
        }
        return coordinates.stream();
    }

    static Stream<Arguments> coordinatesUnderRejectingPresets() {
        return Stream.of(Preset.values()).filter(Preset::rejectsLineBreakInPath)
                .flatMap(CrlfDesyncAttackTest::coordinatesUnder);
    }

    static Stream<Arguments> coordinatesUnderAllPresets() {
        return Stream.of(Preset.values()).flatMap(CrlfDesyncAttackTest::coordinatesUnder);
    }

    private static Stream<Arguments> coordinatesUnder(Preset preset) {
        return coordinates().map(coordinate -> Arguments.of(preset, coordinate.get()[0], coordinate.get()[1],
                coordinate.get()[2]));
    }

    static Stream<Arguments> lineBreaksUnderRejectingPresets() {
        return Stream.of(Preset.values()).filter(Preset::rejectsLineBreakInPath)
                .flatMap(CrlfDesyncAttackTest::lineBreaksUnder);
    }

    static Stream<Arguments> lineBreaksUnderAllPresets() {
        return Stream.of(Preset.values()).flatMap(CrlfDesyncAttackTest::lineBreaksUnder);
    }

    private static Stream<Arguments> lineBreaksUnder(Preset preset) {
        return Stream.of(LineBreak.values()).map(lineBreak -> Arguments.of(preset, lineBreak));
    }

    /**
     * Every spelling, in lower and upper case, of every mutation whose verdict is settled.
     * {@link Mutation#LINE_SEPARATOR} is left out: its acceptance is GAP-4 and is asserted by
     * {@link KnownGaps}.
     */
    static Stream<Arguments> settledMutationSpellingsUnderAllPresets() {
        return Stream.of(Preset.values())
                .flatMap(preset -> Stream.of(Mutation.values())
                        .filter(mutation -> mutation != Mutation.LINE_SEPARATOR)
                        .flatMap(mutation -> spellingsInBothCases(mutation)
                                .map(spelling -> Arguments.of(preset, mutation, spelling))));
    }

    /** Every spelling of {@link Mutation#LINE_SEPARATOR}, in lower and upper case. */
    static Stream<Arguments> lineSeparatorSpellingsUnderAllPresets() {
        return Stream.of(Preset.values())
                .flatMap(preset -> spellingsInBothCases(Mutation.LINE_SEPARATOR)
                        .map(spelling -> Arguments.of(preset, spelling)));
    }

    private static Stream<String> spellingsInBothCases(Mutation mutation) {
        return mutation.spellings().stream()
                .flatMap(spelling -> Stream.of(spelling, spelling.toUpperCase(Locale.ROOT)));
    }

    @Nested
    @DisplayName("URL path")
    class UrlPath {

        @ParameterizedTest(name = "{0}: {1} / {2} / {3}")
        @MethodSource(COORDINATES_UNDER_REJECTING_PRESETS)
        @DisplayName("rejects every technique in every line-break spelling and encoding")
        void shouldRejectEveryTechniqueInEverySpelling(Preset preset, Family family, LineBreak lineBreak,
                Encoding encoding) {
            CrlfDesyncAttackGenerator generator = new CrlfDesyncAttackGenerator(Surface.URL_PATH);
            for (int draw = 0; draw < DRAWS_PER_COORDINATE; draw++) {
                String path = generator.generate(family, lineBreak, encoding);
                assertEquals(PathWireForm.WIRE_CLEAN, PathWireForm.of(path),
                        () -> "The payload must reach the decoding stage, so its wire form must be clean: " + path);
                assertRejected(counter -> new URLPathValidationPipeline(preset.configuration(), counter), path,
                        UrlSecurityFailureType.CONTROL_CHARACTERS);
            }
        }

        @ParameterizedTest
        @TypeGeneratorSource(value = CrlfDesyncAttackGenerator.class, count = 200)
        @DisplayName("rejects randomly drawn path payloads at the default configuration")
        void shouldRejectRandomlyDrawnPayloads(String path) {
            assertRejected(counter -> new URLPathValidationPipeline(SecurityConfiguration.defaults(), counter), path,
                    UrlSecurityFailureType.CONTROL_CHARACTERS);
        }

        @ParameterizedTest(name = "{0}: {1}")
        @MethodSource(LINE_BREAKS_UNDER_REJECTING_PRESETS)
        @DisplayName("rejects a raw line break wherever control characters are forbidden")
        void shouldRejectRawLineBreak(Preset preset, LineBreak lineBreak) {
            assertRejected(counter -> new URLPathValidationPipeline(preset.configuration(), counter),
                    "/a" + lineBreak.raw() + "X-Injected:1", UrlSecurityFailureType.CONTROL_CHARACTERS);
        }
    }

    @Nested
    @DisplayName("Parameter name")
    class ParameterName {

        @ParameterizedTest(name = "{0}: {1}")
        @MethodSource(LINE_BREAKS_UNDER_ALL_PRESETS)
        @DisplayName("rejects an encoded line break under every preset")
        void shouldRejectEncodedLineBreak(Preset preset, LineBreak lineBreak) {
            assertRejected(counter -> new URLParameterNameValidationPipeline(preset.configuration(), counter),
                    "q" + lineBreak.spelling() + "X-Injected:1", UrlSecurityFailureType.CONTROL_CHARACTERS);
        }

        @ParameterizedTest(name = "{0}: {1}")
        @MethodSource(LINE_BREAKS_UNDER_ALL_PRESETS)
        @DisplayName("rejects a raw line break under every preset")
        void shouldRejectRawLineBreak(Preset preset, LineBreak lineBreak) {
            assertRejected(counter -> new URLParameterNameValidationPipeline(preset.configuration(), counter),
                    "q" + lineBreak.raw() + "X-Injected:1", UrlSecurityFailureType.CONTROL_CHARACTERS);
        }
    }

    @Nested
    @DisplayName("Parameter value with the line-break carve-out closed")
    class ParameterValue {

        @ParameterizedTest(name = "{0}: {1} / {2} / {3}")
        @MethodSource(COORDINATES_UNDER_ALL_PRESETS)
        @DisplayName("every preset rejects every technique once allowLineBreaksInParameterValues is false")
        void shouldRejectEveryTechniqueInEverySpelling(Preset preset, Family family, LineBreak lineBreak,
                Encoding encoding) {
            SecurityConfiguration configuration = withLineBreakCarveOutClosed(preset.configuration());
            CrlfDesyncAttackGenerator generator = new CrlfDesyncAttackGenerator(Surface.PARAMETER_VALUE);
            for (int draw = 0; draw < DRAWS_PER_COORDINATE; draw++) {
                assertRejected(counter -> new URLParameterValidationPipeline(configuration, counter),
                        generator.generate(family, lineBreak, encoding), UrlSecurityFailureType.CONTROL_CHARACTERS);
            }
        }

        @ParameterizedTest
        @TypeGeneratorSource(value = CrlfDesyncAttackGenerator.ForParameterValue.class, count = 200)
        @DisplayName("rejects randomly drawn parameter payloads once the carve-out is closed")
        void shouldRejectRandomlyDrawnPayloads(String value) {
            assertRejected(counter -> new URLParameterValidationPipeline(lineBreakRejectingConfiguration(), counter),
                    value, UrlSecurityFailureType.CONTROL_CHARACTERS);
        }
    }

    @Nested
    @DisplayName("Header, content type and cookie with the line break decoded")
    class RawHeaderAndCookie {

        @ParameterizedTest(name = "{0}: {1} / {2} / {3}")
        @MethodSource(COORDINATES_UNDER_ALL_PRESETS)
        @DisplayName("header value rejects every decoded payload under every preset")
        void shouldRejectDecodedPayloadAsHeaderValue(Preset preset, Family family, LineBreak lineBreak,
                Encoding encoding) {
            String decoded = CrlfDesyncAttackGenerator.decode(
                    new CrlfDesyncAttackGenerator(Surface.HEADER_VALUE).generate(family, lineBreak, encoding));
            assertRejected(counter -> new HTTPHeaderValidationPipeline(preset.configuration(), counter,
                    ValidationType.HEADER_VALUE), decoded, UrlSecurityFailureType.INVALID_CHARACTER);
        }

        @ParameterizedTest(name = "{0}: {1}")
        @MethodSource(LINE_BREAKS_UNDER_ALL_PRESETS)
        @DisplayName("header name rejects a raw line break under every preset")
        void shouldRejectRawLineBreakInHeaderName(Preset preset, LineBreak lineBreak) {
            assertRejected(counter -> new HTTPHeaderValidationPipeline(preset.configuration(), counter,
                            ValidationType.HEADER_NAME), "X-A" + lineBreak.raw() + "X-B",
                    UrlSecurityFailureType.INVALID_CHARACTER);
        }

        @ParameterizedTest(name = "{0}: {1}")
        @MethodSource(LINE_BREAKS_UNDER_ALL_PRESETS)
        @DisplayName("content type rejects a raw line break under every preset")
        void shouldRejectRawLineBreakInContentType(Preset preset, LineBreak lineBreak) {
            assertRejected(counter -> new ContentTypeValidationPipeline(preset.configuration(), counter),
                    "text/html" + lineBreak.raw() + "X-Injected: 1", UrlSecurityFailureType.INVALID_CHARACTER);
        }

        @ParameterizedTest(name = "{0}: {1}")
        @MethodSource(LINE_BREAKS_UNDER_ALL_PRESETS)
        @DisplayName("cookie name and value reject a raw line break under every preset")
        void shouldRejectRawLineBreakInCookie(Preset preset, LineBreak lineBreak) {
            CookiePrefixValidationStage stage = new CookiePrefixValidationStage(preset.configuration());
            var inValue = assertThrows(UrlSecurityException.class,
                    () -> stage.validateCookie(new Cookie("sess", "abc" + lineBreak.raw() + "X-Injected:1", "")));
            var inName = assertThrows(UrlSecurityException.class,
                    () -> stage.validateCookie(new Cookie("sess" + lineBreak.raw() + "X", "abc", "")));
            assertAll(
                    () -> assertEquals(UrlSecurityFailureType.CONTROL_CHARACTERS, inValue.getFailureType()),
                    () -> assertEquals(UrlSecurityFailureType.CONTROL_CHARACTERS, inName.getFailureType()));
        }

        @ParameterizedTest(name = "{0} / {1} / {2}")
        @MethodSource(COORDINATES)
        @DisplayName("cookie value rejects every decoded payload")
        void shouldRejectDecodedPayloadAsCookieValue(Family family, LineBreak lineBreak, Encoding encoding) {
            String decoded = CrlfDesyncAttackGenerator.decode(
                    new CrlfDesyncAttackGenerator(Surface.COOKIE_VALUE).generate(family, lineBreak, encoding));
            CookiePrefixValidationStage stage = new CookiePrefixValidationStage();
            assertThrows(UrlSecurityException.class, () -> stage.validateCookie(new Cookie("sess", decoded, "")),
                    () -> "A cookie value with a raw line break must be rejected: " + visible(decoded));
        }
    }

    @Nested
    @DisplayName("Mutated line breaks")
    class Mutations {

        @ParameterizedTest(name = "{0}: {1} {2}")
        @MethodSource(SETTLED_MUTATION_SPELLINGS_UNDER_ALL_PRESETS)
        @DisplayName("every spelling of each mutation earns its verdict in a URL path under every preset")
        void shouldJudgeMutationInPath(Preset preset, Mutation mutation, String spelling) {
            LineBreakMutationGenerator generator = new LineBreakMutationGenerator();
            for (int draw = 0; draw < DRAWS_PER_COORDINATE; draw++) {
                assertMutationVerdict(counter -> new URLPathValidationPipeline(preset.configuration(), counter),
                        mutation, spelling, generator.generate(mutation, spelling));
            }
        }

        @ParameterizedTest(name = "{0}: {1} {2}")
        @MethodSource(SETTLED_MUTATION_SPELLINGS_UNDER_ALL_PRESETS)
        @DisplayName("every spelling of each mutation earns its verdict in a parameter value under every preset")
        void shouldJudgeMutationInParameterValue(Preset preset, Mutation mutation, String spelling) {
            LineBreakMutationGenerator generator = new LineBreakMutationGenerator.ForParameterValue();
            for (int draw = 0; draw < DRAWS_PER_COORDINATE; draw++) {
                assertMutationVerdict(counter -> new URLParameterValidationPipeline(preset.configuration(), counter),
                        mutation, spelling, generator.generate(mutation, spelling));
            }
        }

        private void assertMutationVerdict(PipelineFactoryMethod pipeline, Mutation mutation, String spelling,
                String value) {
            switch (mutation) {
                case DOUBLE_ENCODED -> assertRejected(pipeline, value, UrlSecurityFailureType.DOUBLE_ENCODING);
                case NESTED_DOUBLE_ENCODED -> assertRejected(pipeline, value, UrlSecurityFailureType.DOUBLE_ENCODING);
                case OVERLONG_UTF8 -> assertRejected(pipeline, value, UrlSecurityFailureType.INVALID_ENCODING);
                case NEXT_LINE -> assertRejected(pipeline, value, UrlSecurityFailureType.CONTROL_CHARACTERS);
                case TRUNCATION_LOOKALIKE -> {
                    // ADR-0011: legitimate international text. Both code points of the pair must come
                    // back whole and in order, never truncated to the line break their low bytes spell.
                    String lookAlikePair = URLDecoder.decode(spelling, StandardCharsets.UTF_8);
                    String returned = assertAccepted(pipeline, value);
                    assertFalse(carriesLineBreak(returned),
                            () -> "A look-alike must never be returned as a line break: " + visible(returned));
                    assertTrue(returned.contains(lookAlikePair),
                            () -> "Both look-alike code points %s must be returned whole and in order: %s"
                                    .formatted(visible(lookAlikePair), visible(returned)));
                }
                case LINE_SEPARATOR ->
                    fail("LINE_SEPARATOR has no settled verdict; it is GAP-4 and belongs to KnownGaps");
            }
        }
    }

    @Nested
    @DisplayName("Legitimate input is still accepted")
    class FalsePositives {

        @ParameterizedTest
        @TypeGeneratorSource(value = ValidURLPathGenerator.class, count = 100)
        @DisplayName("valid URL paths pass the strict path pipeline")
        void shouldAcceptValidPath(String path) {
            assertAccepted(counter -> new URLPathValidationPipeline(SecurityConfiguration.strict(), counter), path);
        }

        @ParameterizedTest
        @TypeGeneratorSource(value = ValidURLParameterStringGenerator.class, count = 100)
        @DisplayName("valid parameter values pass with the line-break carve-out closed")
        void shouldAcceptValidParameterValue(String value) {
            assertAccepted(counter -> new URLParameterValidationPipeline(lineBreakRejectingConfiguration(), counter),
                    value);
        }

        @ParameterizedTest
        @TypeGeneratorSource(value = ValidHTTPHeaderValueGenerator.class, count = 100)
        @DisplayName("valid header values pass the strict header pipeline")
        void shouldAcceptValidHeaderValue(String value) {
            assertAccepted(counter -> new HTTPHeaderValidationPipeline(SecurityConfiguration.strict(), counter,
                    ValidationType.HEADER_VALUE), value);
        }

        @ParameterizedTest
        @TypeGeneratorSource(value = ValidCookieGenerator.class, count = 100)
        @DisplayName("valid cookies pass cookie validation")
        void shouldAcceptValidCookie(Cookie cookie) {
            CookiePrefixValidationStage stage = new CookiePrefixValidationStage();
            assertDoesNotThrow(() -> stage.validateCookie(cookie), () -> "A valid cookie must be accepted: " + cookie);
        }

        @ParameterizedTest
        @EnumSource(value = Preset.class, names = {"DEFAULT", "LENIENT"})
        @DisplayName("multi-line form text passes the presets that document the line-break carve-out")
        void shouldAcceptMultiLineFormText(Preset preset) {
            String returned = assertAccepted(
                    counter -> new URLParameterValidationPipeline(preset.configuration(), counter),
                    "first%20line%0d%0asecond%20line");
            assertEquals("first line\r\nsecond line", returned);
        }
    }

    /**
     * Characterization of the gaps recorded in
     * {@code doc/http-security/analysis/crlf-powered-desync-analysis.adoc}. Every test asserts what
     * the library does <em>today</em>; none of them states that the behaviour is wanted. Closing a
     * gap makes its test fail, and the test is then flipped to assert the rejection.
     */
    @Nested
    @DisplayName("Known gaps (characterization of current behaviour)")
    class KnownGaps {

        @ParameterizedTest(name = "{0} / {1} / {2}")
        @MethodSource(COORDINATES)
        @DisplayName("GAP-1: lenient accepts every path payload and returns it with a real line break")
        void shouldAcceptEveryPathPayloadUnderLenient(Family family, LineBreak lineBreak, Encoding encoding) {
            String path = new CrlfDesyncAttackGenerator(Surface.URL_PATH).generate(family, lineBreak, encoding);
            String returned = assertAccepted(
                    counter -> new URLPathValidationPipeline(SecurityConfiguration.lenient(), counter), path);
            assertTrue(returned.contains(lineBreak.raw()),
                    () -> "GAP-1: the returned path carries the decoded line break: " + visible(returned));
        }

        @ParameterizedTest
        @ArgumentsSource(CrlfDesyncAttackDatabase.ArgumentsProvider.class)
        @DisplayName("GAP-1: lenient accepts every database entry")
        void shouldAcceptEveryDatabaseEntryUnderLenient(AttackTestCase testCase) {
            String returned = assertAccepted(
                    counter -> new URLPathValidationPipeline(SecurityConfiguration.lenient(), counter),
                    testCase.attackString());
            assertTrue(carriesLineBreak(returned),
                    () -> "GAP-1: the returned path carries the decoded line break: " + visible(returned));
        }

        @ParameterizedTest
        @EnumSource(LineBreak.class)
        @DisplayName("GAP-1: lenient accepts a raw line break in a path")
        void shouldAcceptRawLineBreakInLenientPath(LineBreak lineBreak) {
            String path = "/a" + lineBreak.raw() + "X-Injected:1";
            assertEquals(path, assertAccepted(
                    counter -> new URLPathValidationPipeline(SecurityConfiguration.lenient(), counter), path));
        }

        @ParameterizedTest(name = "{0}: {1} / {2} / {3}")
        @MethodSource(COORDINATES_UNDER_ALL_PRESETS)
        @DisplayName("GAP-2: every preset accepts a parameter value and returns it with a real line break")
        void shouldAcceptEveryParameterPayloadUnderEveryPreset(Preset preset, Family family, LineBreak lineBreak,
                Encoding encoding) {
            String value = new CrlfDesyncAttackGenerator(Surface.PARAMETER_VALUE).generate(family, lineBreak, encoding);
            String returned = assertAccepted(
                    counter -> new URLParameterValidationPipeline(preset.configuration(), counter), value);
            assertTrue(returned.contains(lineBreak.raw()),
                    () -> "GAP-2: the returned value carries the decoded line break: " + visible(returned));
        }

        @ParameterizedTest(name = "{0}: {1} / {2} / {3}")
        @MethodSource(COORDINATES_UNDER_ALL_PRESETS)
        @DisplayName("GAP-3: every preset accepts an encoded line break in a header value, unchanged")
        void shouldAcceptEncodedPayloadAsHeaderValue(Preset preset, Family family, LineBreak lineBreak,
                Encoding encoding) {
            String value = new CrlfDesyncAttackGenerator(Surface.HEADER_VALUE).generate(family, lineBreak, encoding);
            assertEquals(value, assertAccepted(counter -> new HTTPHeaderValidationPipeline(preset.configuration(),
                    counter, ValidationType.HEADER_VALUE), value));
        }

        @ParameterizedTest(name = "{0}: {1} / {2} / {3}")
        @MethodSource(COORDINATES_UNDER_ALL_PRESETS)
        @DisplayName("GAP-3: every preset accepts an encoded line break in a cookie value")
        void shouldAcceptEncodedPayloadAsCookieValue(Preset preset, Family family, LineBreak lineBreak,
                Encoding encoding) {
            String value = new CrlfDesyncAttackGenerator(Surface.COOKIE_VALUE).generate(family, lineBreak, encoding);
            CookiePrefixValidationStage stage = new CookiePrefixValidationStage(preset.configuration());
            assertDoesNotThrow(() -> stage.validateCookie(new Cookie("sess", value, "")),
                    () -> "GAP-3: an encoded line break passes cookie validation: " + value);
        }

        @ParameterizedTest(name = "{0}: {1}")
        @MethodSource(LINE_BREAKS_UNDER_ALL_PRESETS)
        @DisplayName("GAP-3: every preset accepts an encoded line break in a header name, a cookie name and a content type")
        void shouldAcceptEncodedLineBreakInNamesAndContentType(Preset preset, LineBreak lineBreak) {
            String headerName = "X-A" + lineBreak.spelling() + "X-B";
            String contentType = "text/html" + lineBreak.spelling() + "X-Injected:%201";
            CookiePrefixValidationStage stage = new CookiePrefixValidationStage(preset.configuration());
            assertAll(
                    () -> assertEquals(headerName, assertAccepted(counter -> new HTTPHeaderValidationPipeline(
                            preset.configuration(), counter, ValidationType.HEADER_NAME), headerName)),
                    () -> assertEquals(contentType, assertAccepted(
                            counter -> new ContentTypeValidationPipeline(preset.configuration(), counter),
                            contentType)),
                    () -> assertDoesNotThrow(() -> stage.validateCookie(
                            new Cookie("sess" + lineBreak.spelling() + "X", "abc", ""))));
        }

        @ParameterizedTest(name = "{0}: {1}")
        @MethodSource(LINE_SEPARATOR_SPELLINGS_UNDER_ALL_PRESETS)
        @DisplayName("GAP-4: every preset accepts a decoded U+2028 and a decoded U+2029 in a path and a parameter value")
        void shouldAcceptDecodedLineAndParagraphSeparator(Preset preset, String spelling) {
            String separator = URLDecoder.decode(spelling, StandardCharsets.UTF_8);
            assertTrue("\u2028".equals(separator) || "\u2029".equals(separator),
                    () -> "The spelling must encode U+2028 or U+2029: " + spelling);
            LineBreakMutationGenerator forPath = new LineBreakMutationGenerator();
            LineBreakMutationGenerator forValue = new LineBreakMutationGenerator.ForParameterValue();
            for (int draw = 0; draw < DRAWS_PER_COORDINATE; draw++) {
                String inPath = assertAccepted(
                        counter -> new URLPathValidationPipeline(preset.configuration(), counter),
                        forPath.generate(Mutation.LINE_SEPARATOR, spelling));
                String inValue = assertAccepted(
                        counter -> new URLParameterValidationPipeline(preset.configuration(), counter),
                        forValue.generate(Mutation.LINE_SEPARATOR, spelling));
                assertAll(
                        () -> assertTrue(inPath.contains(separator),
                                () -> "GAP-4: returned path carries the separator: " + visible(inPath)),
                        () -> assertTrue(inValue.contains(separator),
                                () -> "GAP-4: returned value carries the separator: " + visible(inValue)));
            }
        }

        @ParameterizedTest
        @EnumSource(Preset.class)
        @DisplayName("GAP-5: every preset accepts a request-line terminator that carries no line break")
        void shouldAcceptRequestLineTerminatorWithoutLineBreak(Preset preset) {
            assertEquals("/ HTTP/1.1", assertAccepted(
                    counter -> new URLPathValidationPipeline(preset.configuration(), counter), "/%20HTTP/1.1"));
        }
    }

    /** Builds the pipeline under test around the event counter of one assertion. */
    @FunctionalInterface
    private interface PipelineFactoryMethod {
        HttpSecurityValidator create(SecurityEventCounter eventCounter);
    }

    private static SecurityConfiguration lineBreakRejectingConfiguration() {
        return SecurityConfiguration.builder().allowLineBreaksInParameterValues(false).build();
    }

    /**
     * Copies a preset with {@code allowLineBreaksInParameterValues} set to {@code false} and every
     * other setting untouched, so the verdict is attributable to that one flag.
     */
    private static SecurityConfiguration withLineBreakCarveOutClosed(SecurityConfiguration base) {
        return new SecurityConfiguration(
                base.maxPathLength(), base.allowDoubleEncoding(),
                base.maxParameterNameLength(), base.maxParameterValueLength(),
                base.maxHeaderNameLength(), base.maxHeaderValueLength(),
                base.maxCookieNameLength(), base.maxCookieValueLength(),
                base.maxBodySize(),
                base.allowNullBytes(), base.allowControlCharacters(), false,
                base.allowExtendedAscii(), base.normalizeUnicode(),
                base.caseSensitiveComparison(), base.failOnSuspiciousPatterns(),
                base.requireSecureCookies(), base.requireHttpOnlyCookies(),
                base.maxParameterCount(), base.maxHeaderCount(), base.maxCookieCount(),
                base.allowedHeaderNames(), base.blockedHeaderNames(),
                base.allowedContentTypes(), base.blockedContentTypes(),
                base.blockedPathPatterns(), base.blockedParameterNames());
    }

    /**
     * Asserts the rejection, its exact failure type, the preserved input and the single recorded
     * event.
     */
    private static void assertRejected(PipelineFactoryMethod pipeline, String input,
            UrlSecurityFailureType expectedFailureType) {
        SecurityEventCounter eventCounter = new SecurityEventCounter();
        HttpSecurityValidator validator = pipeline.create(eventCounter);
        var exception = assertThrows(UrlSecurityException.class, () -> validator.validate(input),
                () -> "Input should be rejected: " + visible(input));
        assertAll(
                () -> assertEquals(expectedFailureType, exception.getFailureType(),
                        () -> "Unexpected verdict for: " + visible(input)),
                () -> assertEquals(input, exception.getOriginalInput(),
                        "Original input should be preserved in exception"),
                () -> assertEquals(1, eventCounter.getTotalCount(), "Exactly one security event should be recorded"));
    }

    /**
     * Asserts that the input is accepted without recording a security event.
     *
     * @return the value the pipeline handed back
     */
    private static String assertAccepted(PipelineFactoryMethod pipeline, String input) {
        SecurityEventCounter eventCounter = new SecurityEventCounter();
        HttpSecurityValidator validator = pipeline.create(eventCounter);
        Optional<String> result = assertDoesNotThrow(() -> validator.validate(input),
                () -> "Input should be accepted: " + visible(input));
        assertTrue(result.isPresent(), () -> "An accepted input must be returned: " + visible(input));
        assertEquals(0, eventCounter.getTotalCount(), "An accepted input records no security event");
        return result.get();
    }

    private static boolean carriesLineBreak(String value) {
        return value.indexOf('\r') >= 0 || value.indexOf('\n') >= 0;
    }

    /** Renders a value with every code point outside printable ASCII spelled out. */
    private static String visible(String value) {
        StringBuilder builder = new StringBuilder(value.length());
        value.codePoints().forEach(codePoint -> {
            if (codePoint >= 0x20 && codePoint < 0x7F) {
                builder.appendCodePoint(codePoint);
            } else {
                builder.append("{U+%04X}".formatted(codePoint));
            }
        });
        return builder.toString();
    }
}
