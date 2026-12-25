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
import de.cuioss.http.security.data.CanonicalPath;
import de.cuioss.http.security.database.CanonicalPathDatabase;
import de.cuioss.http.security.database.CanonicalPathTestCase;
import de.cuioss.http.security.monitoring.SecurityEventCounter;
import de.cuioss.http.security.pipeline.URLPathValidationPipeline;
import de.cuioss.http.security.validation.CharacterValidationConstants;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.ArgumentsSource;
import org.junit.jupiter.params.provider.MethodSource;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Tests driven by {@link CanonicalPathDatabase}: every case is accepted under every preset, in
 * its wire form and in its decoded form, with the same result.
 *
 * <p>The structural tests read the cases themselves and never consult a pipeline (ADR-0009). They
 * decode with {@link URLDecoder}, which is independent of the production decoder, so a case
 * cannot agree with the pipeline by sharing its mistake.</p>
 */
@DisplayName("Canonical Path Database Tests")
class CanonicalPathDatabaseTest {

    private static final Pattern ESCAPE = Pattern.compile("%[0-9a-fA-F]{2}");
    private static final Pattern UPPER_CASE_ESCAPE = Pattern.compile("%[0-9A-F]{2}");

    private static final Map<String, SecurityConfiguration> PRESETS = Map.of(
            "defaults", SecurityConfiguration.defaults(),
            "strict", SecurityConfiguration.strict(),
            "paranoid", SecurityConfiguration.paranoid(),
            "lenient", SecurityConfiguration.lenient());

    static Stream<Arguments> casesUnderEveryPreset() {
        List<Arguments> arguments = new ArrayList<>();
        for (String preset : PRESETS.keySet()) {
            for (CanonicalPathTestCase testCase : new CanonicalPathDatabase().getTestCases()) {
                arguments.add(Arguments.of(preset, testCase));
            }
        }
        return arguments.stream();
    }

    private static URLPathValidationPipeline pipeline(String preset) {
        return new URLPathValidationPipeline(PRESETS.get(preset), new SecurityEventCounter());
    }

    /** Decodes a wire form as a path: a plus sign stands for itself, which URLDecoder would read as a space. */
    private static String decodePath(String wire) {
        return URLDecoder.decode(wire.replace("+", "%2B"), StandardCharsets.UTF_8);
    }

    @ParameterizedTest(name = "{0}: {1}")
    @MethodSource("casesUnderEveryPreset")
    @DisplayName("The wire form yields the declared decoded form and canonical wire form")
    void shouldReturnBothFormsForTheWireForm(String preset, CanonicalPathTestCase testCase) {
        CanonicalPath path = pipeline(preset).validateWirePath(testCase.wirePath()).orElseThrow();

        assertEquals(new CanonicalPath(testCase.decodedPath(), testCase.canonicalWirePath()), path,
                testCase.acceptanceRationale());
    }

    @ParameterizedTest(name = "{0}: {1}")
    @MethodSource("casesUnderEveryPreset")
    @DisplayName("The decoded form yields the same result as the wire form")
    void shouldReturnTheSameResultForTheDecodedForm(String preset, CanonicalPathTestCase testCase) {
        CanonicalPath path = pipeline(preset).validateDecodedPath(testCase.decodedPath()).orElseThrow();

        assertEquals(new CanonicalPath(testCase.decodedPath(), testCase.canonicalWirePath()), path,
                testCase.acceptanceRationale());
    }

    @ParameterizedTest(name = "{0}: {1}")
    @MethodSource("casesUnderEveryPreset")
    @DisplayName("The plain validate call returns the declared decoded form")
    void shouldAgreeWithThePlainValidateCall(String preset, CanonicalPathTestCase testCase) {
        assertEquals(testCase.decodedPath(), pipeline(preset).validate(testCase.wirePath()).orElseThrow());
    }

    @ParameterizedTest
    @ArgumentsSource(CanonicalPathDatabase.ArgumentsProvider.class)
    @DisplayName("Every case is consistent in itself: both wire forms decode to the decoded form")
    void everyCaseIsConsistentInItself(CanonicalPathTestCase testCase) {
        String canonicalWithoutEscapes = ESCAPE.matcher(testCase.canonicalWirePath()).replaceAll("");
        String wireWithoutEscapes = ESCAPE.matcher(testCase.wirePath()).replaceAll("");
        // The two declared normalisations of a wire form: single-dot segments and empty segments
        String normalisedWireDecoding = decodePath(testCase.wirePath()).replace("/./", "/").replace("//", "/");

        assertAll(testCase.toString(),
                () -> assertEquals(testCase.decodedPath(), decodePath(testCase.canonicalWirePath()),
                        "decoding the canonical wire form once yields the decoded form"),
                () -> assertEquals(testCase.decodedPath(), normalisedWireDecoding,
                        "decoding the wire form once yields the decoded form"),
                () -> assertNotEquals(testCase.decodedPath(), testCase.wirePath(),
                        "the decoded form and the wire form differ, or the case shows nothing"),
                () -> assertTrue(canonicalWithoutEscapes.chars().allMatch(CharacterValidationConstants.RFC3986_PATH_CHARS)
                        && wireWithoutEscapes.chars().allMatch(CharacterValidationConstants.RFC3986_PATH_CHARS),
                        "outside their escapes both wire forms hold RFC 3986 path characters only"),
                () -> assertEquals(ESCAPE.matcher(testCase.canonicalWirePath()).results().count(),
                        UPPER_CASE_ESCAPE.matcher(testCase.canonicalWirePath()).results().count(),
                        "the canonical wire form writes its escapes with upper-case hex digits"));
    }

    @ParameterizedTest
    @ArgumentsSource(CanonicalPathDatabase.ArgumentsProvider.class)
    @DisplayName("Every case holds nothing a configuration refuses")
    void everyCaseHoldsNothingAConfigurationRefuses(CanonicalPathTestCase testCase) {
        String decoded = testCase.decodedPath();

        assertAll(testCase.toString(),
                () -> assertTrue(decoded.startsWith("/"), "a path starts with a slash"),
                () -> assertFalse(decoded.contains(".."), "no two dots, so no dot-dot segment"),
                () -> assertFalse(decoded.contains(";"), "no path parameter"),
                () -> assertFalse(decoded.contains("\\"), "no backslash"),
                () -> assertFalse(ESCAPE.matcher(decoded).find(), "no percent sign followed by two hex digits"),
                () -> assertTrue(decoded.codePoints().noneMatch(Character::isISOControl), "no control character"),
                () -> assertEquals(decoded.chars().filter(character -> character == '/').count(),
                        testCase.canonicalWirePath().chars().filter(character -> character == '/').count(),
                        "no separator is escaped: both forms hold the same segments"));
    }

    @Test
    @DisplayName("The database covers each character class whose two forms differ, and a non-canonical wire form")
    void shouldCoverEveryCharacterClass() {
        List<CanonicalPathTestCase> cases = new CanonicalPathDatabase().getTestCases();

        assertAll(
                () -> assertTrue(cases.stream().anyMatch(c -> c.decodedPath().contains(" ")), "a space"),
                () -> assertTrue(cases.stream().anyMatch(c -> c.decodedPath().contains("%")), "a percent sign"),
                () -> assertTrue(cases.stream().anyMatch(c -> c.decodedPath().contains("|")), "a pipe"),
                () -> assertTrue(cases.stream().anyMatch(c -> c.decodedPath().contains("+")), "a plus sign"),
                () -> assertTrue(cases.stream().anyMatch(c -> c.decodedPath().contains("\u00FC")), "an umlaut"),
                () -> assertTrue(cases.stream().anyMatch(c -> c.decodedPath().codePoints()
                        .anyMatch(Character::isSupplementaryCodePoint)), "a supplementary character"),
                () -> assertTrue(CanonicalPathDatabase.SPACE_PERCENT_PIPE_UMLAUT.isCanonicalOnTheWire(),
                        "a wire form that is canonical as sent"),
                () -> assertFalse(CanonicalPathDatabase.LOWERCASE_HEX_ESCAPES.isCanonicalOnTheWire(),
                        "a wire form that is valid without being canonical"));
    }
}
