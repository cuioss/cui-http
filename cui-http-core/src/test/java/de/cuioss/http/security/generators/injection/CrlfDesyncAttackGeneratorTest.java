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

import de.cuioss.http.security.config.SecurityConfiguration;
import de.cuioss.http.security.core.UrlSecurityFailureType;
import de.cuioss.http.security.core.ValidationType;
import de.cuioss.http.security.data.Cookie;
import de.cuioss.http.security.exceptions.UrlSecurityException;
import de.cuioss.http.security.generators.injection.CrlfDesyncAttackGenerator.Encoding;
import de.cuioss.http.security.generators.injection.CrlfDesyncAttackGenerator.Family;
import de.cuioss.http.security.generators.injection.CrlfDesyncAttackGenerator.LineBreak;
import de.cuioss.http.security.generators.injection.CrlfDesyncAttackGenerator.Surface;
import de.cuioss.http.security.monitoring.SecurityEventCounter;
import de.cuioss.http.security.pipeline.HTTPHeaderValidationPipeline;
import de.cuioss.http.security.pipeline.URLParameterValidationPipeline;
import de.cuioss.http.security.pipeline.URLPathValidationPipeline;
import de.cuioss.http.security.validation.CharacterValidationConstants;
import de.cuioss.http.security.validation.CookiePrefixValidationStage;
import de.cuioss.test.generator.junit.EnableGeneratorController;
import de.cuioss.test.generator.junit.GeneratorSeed;
import de.cuioss.test.generator.junit.parameterized.TypeGeneratorSource;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.IntPredicate;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static de.cuioss.http.security.generators.GeneratorContractAssertions.assertPipelineRejects;
import static de.cuioss.http.security.generators.GeneratorContractAssertions.preview;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Contract test for {@link CrlfDesyncAttackGenerator}.
 *
 * <p>The defining property of this generator is that every emitted value is the content of one
 * HTTP component whose wire form is admissible for that component and whose percent-decoded form
 * carries a line break followed by an injected header or request. The three fingerprints -
 * family, line-break spelling and encoding - are checked against
 * {@link CrlfDesyncAttackGenerator#generate(Family, LineBreak, Encoding)}, which builds a payload
 * from known coordinates, so the fingerprints are not verified against themselves.</p>
 */
@EnableGeneratorController
@GeneratorSeed(4711L)
@DisplayName("CrlfDesyncAttackGenerator Contract Tests")
class CrlfDesyncAttackGeneratorTest {

    private static final int AGGREGATE_DRAWS = 4000;
    private static final int DRAWS_PER_COORDINATE = 8;

    private static final Pattern ESCAPE = Pattern.compile("%[0-9a-fA-F]{2}");

    /** A header line directly behind a line break: a token, a colon and a space. */
    private static final Pattern INJECTED_HEADER_LINE = Pattern.compile("[\\r\\n][A-Za-z][A-Za-z0-9_-]*: ");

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

    @ParameterizedTest
    @TypeGeneratorSource(value = CrlfDesyncAttackGenerator.class, count = 150)
    @DisplayName("Every path-shaped value is a wire-clean path that the path pipeline rejects for its decoded line break")
    void shouldGeneratePathShapedValue(String generatedValue) {
        assertTrue(generatedValue.startsWith("/"),
                () -> "A path-shaped payload starts with a slash. Value: <" + preview(generatedValue) + ">");
        assertWireForm(generatedValue, CharacterValidationConstants.RFC3986_PATH_CHARS, "RFC 3986 path");
        assertDecodesToInjectedHeader(generatedValue);

        assertPipelineRejects(new URLPathValidationPipeline(SecurityConfiguration.defaults(), new SecurityEventCounter()),
                generatedValue, UrlSecurityFailureType.CONTROL_CHARACTERS);
    }

    @ParameterizedTest
    @TypeGeneratorSource(value = CrlfDesyncAttackGenerator.ForParameterValue.class, count = 150)
    @DisplayName("Every parameter-shaped value holds query characters only and is rejected once the line-break carve-out is closed")
    void shouldGenerateParameterShapedValue(String generatedValue) {
        assertWireForm(generatedValue, CharacterValidationConstants.RFC3986_QUERY_CHARS, "RFC 3986 query");
        assertDecodesToInjectedHeader(generatedValue);

        assertPipelineRejects(
                new URLParameterValidationPipeline(
                        SecurityConfiguration.builder().allowLineBreaksInParameterValues(false).build(),
                        new SecurityEventCounter()),
                generatedValue, UrlSecurityFailureType.CONTROL_CHARACTERS);
    }

    @ParameterizedTest
    @TypeGeneratorSource(value = CrlfDesyncAttackGenerator.ForHeaderValue.class, count = 150)
    @DisplayName("Every header-shaped value is a legal header value whose decoded form the header pipeline rejects")
    void shouldGenerateHeaderShapedValue(String generatedValue) {
        assertWireForm(generatedValue, CharacterValidationConstants.RFC7230_HEADER_CHARS, "RFC 7230 header value");
        assertDecodesToInjectedHeader(generatedValue);

        assertPipelineRejects(
                new HTTPHeaderValidationPipeline(SecurityConfiguration.defaults(), new SecurityEventCounter(),
                        ValidationType.HEADER_VALUE),
                CrlfDesyncAttackGenerator.decode(generatedValue), UrlSecurityFailureType.INVALID_CHARACTER);
    }

    @ParameterizedTest
    @TypeGeneratorSource(value = CrlfDesyncAttackGenerator.ForCookieValue.class, count = 150)
    @DisplayName("Every cookie-shaped value holds cookie octets only and its decoded form is rejected as a cookie value")
    void shouldGenerateCookieShapedValue(String generatedValue) {
        assertWireForm(generatedValue, CharacterValidationConstants.RFC6265_COOKIE_OCTET, "RFC 6265 cookie-octet");
        assertDecodesToInjectedHeader(generatedValue);

        Cookie decodedCookie = new Cookie("sess", CrlfDesyncAttackGenerator.decode(generatedValue), "");
        CookiePrefixValidationStage stage = new CookiePrefixValidationStage();
        assertThrows(UrlSecurityException.class, () -> stage.validateCookie(decodedCookie),
                () -> "The decoded cookie value must be rejected. Value: <" + preview(generatedValue) + ">");
    }

    @ParameterizedTest(name = "{0} / {1} / {2}")
    @MethodSource("coordinates")
    @DisplayName("A payload built from known coordinates reports exactly those coordinates")
    void shouldReportTheCoordinatesAPayloadWasBuiltFrom(Family family, LineBreak lineBreak, Encoding encoding) {
        for (Surface surface : Surface.values()) {
            CrlfDesyncAttackGenerator generator = new CrlfDesyncAttackGenerator(surface);
            for (int draw = 0; draw < DRAWS_PER_COORDINATE; draw++) {
                String payload = generator.generate(family, lineBreak, encoding);
                String context = surface + " payload <" + payload + ">";
                assertAll(context,
                        () -> assertEquals(family, CrlfDesyncAttackGenerator.familyOf(payload), "family"),
                        () -> assertEquals(lineBreak, CrlfDesyncAttackGenerator.lineBreakOf(payload), "line break"),
                        () -> assertEquals(encoding, CrlfDesyncAttackGenerator.encodingOf(payload), "encoding"),
                        () -> assertTrue(payload.contains(lineBreak.spelling()), "line-break spelling"),
                        () -> assertTrue(CrlfDesyncAttackGenerator.decode(payload).contains(lineBreak.raw()),
                                "decoded line break"));
            }
        }
    }

    @ParameterizedTest
    @EnumSource(Surface.class)
    @DisplayName("Should reach every combination of family, line break and encoding by random draws")
    void shouldReachEveryCoordinateByRandomDraws(Surface surface) {
        CrlfDesyncAttackGenerator generator = new CrlfDesyncAttackGenerator(surface);
        Set<List<Object>> reached = new HashSet<>();
        for (int draw = 0; draw < AGGREGATE_DRAWS; draw++) {
            String payload = generator.next();
            reached.add(List.of(CrlfDesyncAttackGenerator.familyOf(payload),
                    CrlfDesyncAttackGenerator.lineBreakOf(payload), CrlfDesyncAttackGenerator.encodingOf(payload)));
        }

        Set<List<Object>> expected = new HashSet<>();
        coordinates().forEach(arguments -> expected.add(List.of(arguments.get())));
        assertEquals(expected, reached,
                "Every coordinate must be reachable within " + AGGREGATE_DRAWS + " draws for " + surface);
    }

    @Test
    @DisplayName("Each shaped generator reports the surface it is shaped for")
    void shouldReportItsSurface() {
        assertAll(
                () -> assertEquals(Surface.URL_PATH, new CrlfDesyncAttackGenerator().getSurface()),
                () -> assertEquals(Surface.PARAMETER_VALUE,
                        new CrlfDesyncAttackGenerator.ForParameterValue().getSurface()),
                () -> assertEquals(Surface.HEADER_VALUE, new CrlfDesyncAttackGenerator.ForHeaderValue().getSurface()),
                () -> assertEquals(Surface.COOKIE_VALUE, new CrlfDesyncAttackGenerator.ForCookieValue().getSurface()));
    }

    @Test
    @DisplayName("The fingerprints refuse a value that is no payload of this generator")
    void shouldRefuseForeignValues() {
        assertAll(
                () -> assertThrows(IllegalArgumentException.class,
                        () -> CrlfDesyncAttackGenerator.lineBreakOf("/api/users")),
                () -> assertThrows(IllegalArgumentException.class,
                        () -> CrlfDesyncAttackGenerator.familyOf("/api/users")),
                () -> assertThrows(IllegalArgumentException.class,
                        () -> CrlfDesyncAttackGenerator.encodingOf("/api/users")),
                () -> assertThrows(IllegalArgumentException.class,
                        () -> CrlfDesyncAttackGenerator.lineBreakOf("/api%20users")));
    }

    @ParameterizedTest
    @ValueSource(strings = {"/a%", "/a%0", "/a%zz", "/a%0g", "/a%0d%0aX:%2"})
    @DisplayName("Should refuse a malformed percent-escape when decoding")
    void shouldRefuseMalformedPercentEscape(String malformed) {
        var exception = assertThrows(IllegalArgumentException.class, () -> CrlfDesyncAttackGenerator.decode(malformed));
        assertTrue(exception.getMessage().contains("malformed percent-escape"),
                () -> "The refusal must name its reason: " + exception.getMessage());
    }

    @Test
    @DisplayName("Should return correct type")
    void shouldReturnCorrectType() {
        assertEquals(String.class, new CrlfDesyncAttackGenerator().getType(), "Generator should return String.class");
    }

    /** The wire form holds admitted characters and well-formed percent-escapes only - no raw line break. */
    private static void assertWireForm(String payload, IntPredicate admitted, String grammar) {
        String withoutEscapes = ESCAPE.matcher(payload).replaceAll("");
        assertTrue(withoutEscapes.chars().allMatch(character -> character != '%' && character > 0x1F
                        && admitted.test(character)),
                () -> "Besides percent-escapes the payload holds " + grammar + " characters only. Value: <"
                        + preview(payload) + ">");
    }

    /** The decoded form is what makes the value an attack: a line break that starts a header line. */
    private static void assertDecodesToInjectedHeader(String payload) {
        String decoded = CrlfDesyncAttackGenerator.decode(payload);
        assertTrue(INJECTED_HEADER_LINE.matcher(decoded).find(),
                () -> "The decoded payload carries a header line behind a line break. Value: <" + preview(payload)
                        + ">");
    }
}
