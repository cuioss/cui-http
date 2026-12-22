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
 * <p>The analysis in {@code doc/http-security/analysis/crlf-powered-desync-analysis.adoc} listed
 * gaps GAP-1 to GAP-5. GAP-1 to GAP-4 are closed (ADR-0026), and what were characterizations of
 * an acceptance are now the rejection tests of the classes per component. {@link KnownGaps} keeps
 * the one gap left open by decision, GAP-5: it asserts the <em>current</em> acceptance, which is
 * not a statement that the behaviour is wanted, and fails the moment the behaviour changes.</p>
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
    private static final String COORDINATES_UNDER_LINE_BREAK_REJECTING_PRESETS =
            "de.cuioss.http.security.tests.CrlfDesyncAttackTest#coordinatesUnderLineBreakRejectingPresets";
    private static final String COORDINATES_UNDER_LINE_BREAK_ADMITTING_PRESETS =
            "de.cuioss.http.security.tests.CrlfDesyncAttackTest#coordinatesUnderLineBreakAdmittingPresets";
    private static final String COORDINATES_UNDER_ENCODED_LINE_BREAK_REJECTING_PRESETS =
            "de.cuioss.http.security.tests.CrlfDesyncAttackTest#coordinatesUnderEncodedLineBreakRejectingPresets";
    private static final String COORDINATES_UNDER_ENCODED_LINE_BREAK_ADMITTING_PRESETS =
            "de.cuioss.http.security.tests.CrlfDesyncAttackTest#coordinatesUnderEncodedLineBreakAdmittingPresets";
    private static final String LINE_BREAKS_UNDER_ENCODED_LINE_BREAK_REJECTING_PRESETS =
            "de.cuioss.http.security.tests.CrlfDesyncAttackTest#lineBreaksUnderEncodedLineBreakRejectingPresets";
    private static final String LINE_BREAKS_UNDER_ENCODED_LINE_BREAK_ADMITTING_PRESETS =
            "de.cuioss.http.security.tests.CrlfDesyncAttackTest#lineBreaksUnderEncodedLineBreakAdmittingPresets";
    private static final String COORDINATES_UNDER_ALL_PRESETS =
            "de.cuioss.http.security.tests.CrlfDesyncAttackTest#coordinatesUnderAllPresets";
    private static final String LINE_BREAKS_UNDER_ALL_PRESETS =
            "de.cuioss.http.security.tests.CrlfDesyncAttackTest#lineBreaksUnderAllPresets";
    private static final String MUTATION_SPELLINGS_UNDER_ALL_PRESETS =
            "de.cuioss.http.security.tests.CrlfDesyncAttackTest#mutationSpellingsUnderAllPresets";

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

        /**
         * Whether the preset keeps the form-data carve-out: a decoded CR or LF is ordinary content
         * of a parameter value under {@code default} and {@code lenient}, and rejected under
         * {@code strict} and {@code paranoid} (ADR-0026).
         */
        boolean admitsLineBreaksInParameterValues() {
            return this == DEFAULT || this == LENIENT;
        }

        /**
         * Whether the preset admits a percent-encoded CR or LF in a header or cookie, which the
         * library never decodes: only {@code lenient} does (ADR-0026).
         */
        boolean admitsEncodedLineBreaksInHeadersAndCookies() {
            return this == LENIENT;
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

    static Stream<Arguments> coordinatesUnderLineBreakRejectingPresets() {
        return Stream.of(Preset.values()).filter(preset -> !preset.admitsLineBreaksInParameterValues())
                .flatMap(CrlfDesyncAttackTest::coordinatesUnder);
    }

    static Stream<Arguments> coordinatesUnderLineBreakAdmittingPresets() {
        return Stream.of(Preset.values()).filter(Preset::admitsLineBreaksInParameterValues)
                .flatMap(CrlfDesyncAttackTest::coordinatesUnder);
    }

    static Stream<Arguments> coordinatesUnderEncodedLineBreakRejectingPresets() {
        return Stream.of(Preset.values()).filter(preset -> !preset.admitsEncodedLineBreaksInHeadersAndCookies())
                .flatMap(CrlfDesyncAttackTest::coordinatesUnder);
    }

    static Stream<Arguments> coordinatesUnderEncodedLineBreakAdmittingPresets() {
        return Stream.of(Preset.values()).filter(Preset::admitsEncodedLineBreaksInHeadersAndCookies)
                .flatMap(CrlfDesyncAttackTest::coordinatesUnder);
    }

    static Stream<Arguments> lineBreaksUnderEncodedLineBreakRejectingPresets() {
        return Stream.of(Preset.values()).filter(preset -> !preset.admitsEncodedLineBreaksInHeadersAndCookies())
                .flatMap(CrlfDesyncAttackTest::lineBreaksUnder);
    }

    static Stream<Arguments> lineBreaksUnderEncodedLineBreakAdmittingPresets() {
        return Stream.of(Preset.values()).filter(Preset::admitsEncodedLineBreaksInHeadersAndCookies)
                .flatMap(CrlfDesyncAttackTest::lineBreaksUnder);
    }

    static Stream<Arguments> coordinatesUnderAllPresets() {
        return Stream.of(Preset.values()).flatMap(CrlfDesyncAttackTest::coordinatesUnder);
    }

    private static Stream<Arguments> coordinatesUnder(Preset preset) {
        return coordinates().map(coordinate -> Arguments.of(preset, coordinate.get()[0], coordinate.get()[1],
                coordinate.get()[2]));
    }

    static Stream<Arguments> lineBreaksUnderAllPresets() {
        return Stream.of(Preset.values()).flatMap(CrlfDesyncAttackTest::lineBreaksUnder);
    }

    private static Stream<Arguments> lineBreaksUnder(Preset preset) {
        return Stream.of(LineBreak.values()).map(lineBreak -> Arguments.of(preset, lineBreak));
    }

    /** Every spelling, in lower and upper case, of every mutation. */
    static Stream<Arguments> mutationSpellingsUnderAllPresets() {
        return Stream.of(Preset.values())
                .flatMap(preset -> Stream.of(Mutation.values())
                        .flatMap(mutation -> spellingsInBothCases(mutation)
                                .map(spelling -> Arguments.of(preset, mutation, spelling))));
    }

    private static Stream<String> spellingsInBothCases(Mutation mutation) {
        return mutation.spellings().stream()
                .flatMap(spelling -> Stream.of(spelling, spelling.toUpperCase(Locale.ROOT)));
    }

    @Nested
    @DisplayName("URL path")
    class UrlPath {

        @ParameterizedTest(name = "{0}: {1} / {2} / {3}")
        @MethodSource(COORDINATES_UNDER_ALL_PRESETS)
        @DisplayName("every preset rejects every technique in every line-break spelling and encoding")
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
        @EnumSource(Preset.class)
        @DisplayName("every preset rejects every database entry")
        void shouldRejectEveryDatabaseEntry(Preset preset) {
            List<AttackTestCase> entries = new CrlfDesyncAttackDatabase().streamTestCases().toList();
            assertFalse(entries.isEmpty(), "The database must serve entries");
            for (AttackTestCase entry : entries) {
                assertRejected(counter -> new URLPathValidationPipeline(preset.configuration(), counter),
                        entry.attackString(), entry.expectedFailureType());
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
        @MethodSource(LINE_BREAKS_UNDER_ALL_PRESETS)
        @DisplayName("every preset rejects a raw line break")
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
    @DisplayName("Parameter value")
    class ParameterValue {

        @ParameterizedTest(name = "{0}: {1} / {2} / {3}")
        @MethodSource(COORDINATES_UNDER_LINE_BREAK_REJECTING_PRESETS)
        @DisplayName("strict and paranoid reject every technique as shipped")
        void shouldRejectEveryTechniqueUnderStrictAndParanoid(Preset preset, Family family, LineBreak lineBreak,
                Encoding encoding) {
            CrlfDesyncAttackGenerator generator = new CrlfDesyncAttackGenerator(Surface.PARAMETER_VALUE);
            for (int draw = 0; draw < DRAWS_PER_COORDINATE; draw++) {
                assertRejected(counter -> new URLParameterValidationPipeline(preset.configuration(), counter),
                        generator.generate(family, lineBreak, encoding), UrlSecurityFailureType.CONTROL_CHARACTERS);
            }
        }

        @ParameterizedTest(name = "{0}: {1} / {2} / {3}")
        @MethodSource(COORDINATES_UNDER_ALL_PRESETS)
        @DisplayName("every preset rejects every technique once allowLineBreaksInParameterValues is false")
        void shouldRejectEveryTechniqueInEverySpelling(Preset preset, Family family, LineBreak lineBreak,
                Encoding encoding) {
            SecurityConfiguration configuration = preset.configuration().withLineBreaksInParameterValues(false);
            CrlfDesyncAttackGenerator generator = new CrlfDesyncAttackGenerator(Surface.PARAMETER_VALUE);
            for (int draw = 0; draw < DRAWS_PER_COORDINATE; draw++) {
                assertRejected(counter -> new URLParameterValidationPipeline(configuration, counter),
                        generator.generate(family, lineBreak, encoding), UrlSecurityFailureType.CONTROL_CHARACTERS);
            }
        }

        /**
         * The form-data carve-out, kept by policy and not a gap: under {@code default} and
         * {@code lenient} a decoded line break is ordinary content of a parameter value (a
         * multi-line {@code textarea}), so these payloads are accepted and returned decoded. The
         * residual risk is the application's: it must not write such a value unescaped into a
         * response header (ADR-0026).
         */
        @ParameterizedTest(name = "{0}: {1} / {2} / {3}")
        @MethodSource(COORDINATES_UNDER_LINE_BREAK_ADMITTING_PRESETS)
        @DisplayName("default and lenient keep the form-data carve-out and return the line break decoded")
        void shouldAcceptEveryTechniqueUnderDefaultAndLenient(Preset preset, Family family, LineBreak lineBreak,
                Encoding encoding) {
            String value = new CrlfDesyncAttackGenerator(Surface.PARAMETER_VALUE).generate(family, lineBreak, encoding);
            String returned = assertAccepted(
                    counter -> new URLParameterValidationPipeline(preset.configuration(), counter), value);
            assertTrue(returned.contains(lineBreak.raw()),
                    () -> "The returned value carries the decoded line break: " + visible(returned));
        }

        @ParameterizedTest(name = "{0}: {1} / {2} / {3}")
        @MethodSource(COORDINATES_UNDER_LINE_BREAK_REJECTING_PRESETS)
        @DisplayName("strict and paranoid accept the payloads again once the carve-out is re-opened")
        void shouldAcceptEveryTechniqueOnceTheCarveOutIsReopened(Preset preset, Family family, LineBreak lineBreak,
                Encoding encoding) {
            SecurityConfiguration configuration = preset.configuration().withLineBreaksInParameterValues(true);
            String value = new CrlfDesyncAttackGenerator(Surface.PARAMETER_VALUE).generate(family, lineBreak, encoding);
            String returned = assertAccepted(counter -> new URLParameterValidationPipeline(configuration, counter),
                    value);
            assertTrue(returned.contains(lineBreak.raw()),
                    () -> "The returned value carries the decoded line break: " + visible(returned));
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
    @DisplayName("Header, content type and cookie")
    class HeaderAndCookie {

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

        /**
         * ADR-0026: the header pipeline does not decode, but a consumer behind it may. Under every
         * preset but the permissive one a percent-encoded line break therefore earns the verdict
         * of the raw one.
         */
        @ParameterizedTest(name = "{0}: {1} / {2} / {3}")
        @MethodSource(COORDINATES_UNDER_ENCODED_LINE_BREAK_REJECTING_PRESETS)
        @DisplayName("header value rejects every percent-encoded payload under default, strict and paranoid")
        void shouldRejectEncodedPayloadAsHeaderValue(Preset preset, Family family, LineBreak lineBreak,
                Encoding encoding) {
            String value = new CrlfDesyncAttackGenerator(Surface.HEADER_VALUE).generate(family, lineBreak, encoding);
            assertRejected(counter -> new HTTPHeaderValidationPipeline(preset.configuration(), counter,
                    ValidationType.HEADER_VALUE), value, UrlSecurityFailureType.INVALID_CHARACTER);
        }

        /**
         * Under RFC 9110 a percent-encoded line break is ordinary field content. {@code lenient}
         * takes that reading: the value is returned unchanged, and an application that decodes it
         * owns the result.
         */
        @ParameterizedTest(name = "{0}: {1} / {2} / {3}")
        @MethodSource(COORDINATES_UNDER_ENCODED_LINE_BREAK_ADMITTING_PRESETS)
        @DisplayName("header value accepts every percent-encoded payload, unchanged, under lenient")
        void shouldAcceptEncodedPayloadAsHeaderValueUnderLenient(Preset preset, Family family, LineBreak lineBreak,
                Encoding encoding) {
            String value = new CrlfDesyncAttackGenerator(Surface.HEADER_VALUE).generate(family, lineBreak, encoding);
            assertEquals(value, assertAccepted(counter -> new HTTPHeaderValidationPipeline(preset.configuration(),
                    counter, ValidationType.HEADER_VALUE), value));
        }

        /** The verdict follows the setting, whatever else the preset carries. */
        @ParameterizedTest(name = "{0}: {1} / {2} / {3}")
        @MethodSource(COORDINATES_UNDER_ALL_PRESETS)
        @DisplayName("header value follows the setting when a preset is derived the other way")
        void shouldFollowTheSettingForEncodedPayloadAsHeaderValue(Preset preset, Family family, LineBreak lineBreak,
                Encoding encoding) {
            String value = new CrlfDesyncAttackGenerator(Surface.HEADER_VALUE).generate(family, lineBreak, encoding);
            SecurityConfiguration rejecting = preset.configuration().withEncodedLineBreaksInHeadersAndCookies(false);
            SecurityConfiguration admitting = preset.configuration().withEncodedLineBreaksInHeadersAndCookies(true);
            assertRejected(counter -> new HTTPHeaderValidationPipeline(rejecting, counter,
                    ValidationType.HEADER_VALUE), value, UrlSecurityFailureType.INVALID_CHARACTER);
            assertEquals(value, assertAccepted(counter -> new HTTPHeaderValidationPipeline(admitting, counter,
                    ValidationType.HEADER_VALUE), value));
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

        @ParameterizedTest(name = "{0}: {1} / {2} / {3}")
        @MethodSource(COORDINATES_UNDER_ENCODED_LINE_BREAK_ADMITTING_PRESETS)
        @DisplayName("cookie value accepts every percent-encoded payload under lenient")
        void shouldAcceptEncodedPayloadAsCookieValueUnderLenient(Preset preset, Family family, LineBreak lineBreak,
                Encoding encoding) {
            String value = new CrlfDesyncAttackGenerator(Surface.COOKIE_VALUE).generate(family, lineBreak, encoding);
            CookiePrefixValidationStage stage = new CookiePrefixValidationStage(preset.configuration());
            assertDoesNotThrow(() -> stage.validateCookie(new Cookie("sess", value, "")),
                    () -> "lenient admits a percent-encoded line break in a cookie value: " + value);
        }

        @ParameterizedTest(name = "{0}: {1} / {2} / {3}")
        @MethodSource(COORDINATES_UNDER_ENCODED_LINE_BREAK_REJECTING_PRESETS)
        @DisplayName("cookie value rejects every percent-encoded payload under default, strict and paranoid")
        void shouldRejectEncodedPayloadAsCookieValue(Preset preset, Family family, LineBreak lineBreak,
                Encoding encoding) {
            String value = new CrlfDesyncAttackGenerator(Surface.COOKIE_VALUE).generate(family, lineBreak, encoding);
            CookiePrefixValidationStage stage = new CookiePrefixValidationStage(preset.configuration());
            var exception = assertThrows(UrlSecurityException.class,
                    () -> stage.validateCookie(new Cookie("sess", value, "")),
                    () -> "A cookie value with a percent-encoded line break must be rejected: " + value);
            assertEquals(UrlSecurityFailureType.CONTROL_CHARACTERS, exception.getFailureType());
        }

        @ParameterizedTest(name = "{0}: {1}")
        @MethodSource(LINE_BREAKS_UNDER_ENCODED_LINE_BREAK_ADMITTING_PRESETS)
        @DisplayName("header name, content type and cookie name accept a percent-encoded line break under lenient")
        void shouldAcceptEncodedLineBreakInNamesAndContentTypeUnderLenient(Preset preset, LineBreak lineBreak) {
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
        @MethodSource(LINE_BREAKS_UNDER_ENCODED_LINE_BREAK_REJECTING_PRESETS)
        @DisplayName("header name, content type and cookie name reject a percent-encoded line break under default, strict and paranoid")
        void shouldRejectEncodedLineBreakInNamesAndContentType(Preset preset, LineBreak lineBreak) {
            CookiePrefixValidationStage stage = new CookiePrefixValidationStage(preset.configuration());
            assertRejected(counter -> new HTTPHeaderValidationPipeline(preset.configuration(), counter,
                            ValidationType.HEADER_NAME), "X-A" + lineBreak.spelling() + "X-B",
                    UrlSecurityFailureType.INVALID_CHARACTER);
            assertRejected(counter -> new ContentTypeValidationPipeline(preset.configuration(), counter),
                    "text/html" + lineBreak.spelling() + "X-Injected:%201", UrlSecurityFailureType.INVALID_CHARACTER);
            var inCookieName = assertThrows(UrlSecurityException.class,
                    () -> stage.validateCookie(new Cookie("sess" + lineBreak.spelling() + "X", "abc", "")));
            assertEquals(UrlSecurityFailureType.CONTROL_CHARACTERS, inCookieName.getFailureType());
        }

        /**
         * Positive control for the rule above. The check is the single decoding step a consumer
         * applies: a second encoding layer is literal text after that step, and every other escape
         * is none of its business. Without this the rule could pass by rejecting every percent
         * sign.
         */
        @ParameterizedTest
        @EnumSource(Preset.class)
        @DisplayName("header value still accepts other escapes and a second encoding layer")
        void shouldStillAcceptOtherEscapesInHeaderValue(Preset preset) {
            for (String value : List.of("a%20b", "100%", "q=%22x%22", "sid=%250d%250a", "trace=%0", "%0g")) {
                assertEquals(value, assertAccepted(counter -> new HTTPHeaderValidationPipeline(
                        preset.configuration(), counter, ValidationType.HEADER_VALUE), value));
            }
        }

        @ParameterizedTest(name = "{0}: {1} / {2} / {3}")
        @MethodSource(COORDINATES_UNDER_ALL_PRESETS)
        @DisplayName("cookie value rejects every decoded payload under every preset")
        void shouldRejectDecodedPayloadAsCookieValue(Preset preset, Family family, LineBreak lineBreak,
                Encoding encoding) {
            String decoded = CrlfDesyncAttackGenerator.decode(
                    new CrlfDesyncAttackGenerator(Surface.COOKIE_VALUE).generate(family, lineBreak, encoding));
            CookiePrefixValidationStage stage = new CookiePrefixValidationStage(preset.configuration());
            assertThrows(UrlSecurityException.class, () -> stage.validateCookie(new Cookie("sess", decoded, "")),
                    () -> "A cookie value with a raw line break must be rejected: " + visible(decoded));
        }
    }

    @Nested
    @DisplayName("Mutated line breaks")
    class Mutations {

        @ParameterizedTest(name = "{0}: {1} {2}")
        @MethodSource(MUTATION_SPELLINGS_UNDER_ALL_PRESETS)
        @DisplayName("every spelling of each mutation earns its verdict in a URL path under every preset")
        void shouldJudgeMutationInPath(Preset preset, Mutation mutation, String spelling) {
            LineBreakMutationGenerator generator = new LineBreakMutationGenerator();
            for (int draw = 0; draw < DRAWS_PER_COORDINATE; draw++) {
                assertMutationVerdict(counter -> new URLPathValidationPipeline(preset.configuration(), counter),
                        mutation, spelling, generator.generate(mutation, spelling));
            }
        }

        @ParameterizedTest(name = "{0}: {1} {2}")
        @MethodSource(MUTATION_SPELLINGS_UNDER_ALL_PRESETS)
        @DisplayName("every spelling of each mutation earns its verdict in a parameter value under every preset")
        void shouldJudgeMutationInParameterValue(Preset preset, Mutation mutation, String spelling) {
            LineBreakMutationGenerator generator = new LineBreakMutationGenerator.ForParameterValue();
            for (int draw = 0; draw < DRAWS_PER_COORDINATE; draw++) {
                assertMutationVerdict(counter -> new URLParameterValidationPipeline(preset.configuration(), counter),
                        mutation, spelling, generator.generate(mutation, spelling));
            }
        }

        /**
         * ADR-0017: the raw spelling of a Unicode line terminator earns the verdict of its encoded
         * spelling, under every preset.
         */
        @ParameterizedTest
        @EnumSource(Preset.class)
        @DisplayName("a raw U+2028 or U+2029 earns the verdict of its encoded spelling")
        void shouldRejectRawUnicodeLineTerminator(Preset preset) {
            for (String separator : List.of("\u2028", "\u2029")) {
                assertRejected(counter -> new URLPathValidationPipeline(preset.configuration(), counter),
                        "/a" + separator + "X-Injected:1", UrlSecurityFailureType.INVALID_CHARACTER);
                assertRejected(counter -> new URLParameterValidationPipeline(preset.configuration(), counter),
                        "abc" + separator + "X-Injected:1", UrlSecurityFailureType.INVALID_CHARACTER);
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
                // ADR-0026: U+2028 and U+2029 are line terminators to Unicode and to every consumer
                // that follows it. The verdict is the one their raw spelling earns.
                case LINE_SEPARATOR -> assertRejected(pipeline, value, UrlSecurityFailureType.INVALID_CHARACTER);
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
     * Characterization of the one gap of
     * {@code doc/http-security/analysis/crlf-powered-desync-analysis.adoc} that is left open by
     * decision. GAP-1 to GAP-4 were closed and their tests flipped into the rejection tests of the
     * classes above. The test here asserts what the library does <em>today</em>; if GAP-5 is ever
     * closed, it fails and is flipped the same way.
     */
    @Nested
    @DisplayName("Known gaps (characterization of current behaviour)")
    class KnownGaps {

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
