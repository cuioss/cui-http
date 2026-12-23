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
package de.cuioss.http.security.generators.encoding;

import de.cuioss.http.security.generators.encoding.EncodedPathSeparatorGenerator.Placement;
import de.cuioss.http.security.generators.encoding.EncodedPathSeparatorGenerator.Separator;
import de.cuioss.http.security.validation.CharacterValidationConstants;
import de.cuioss.test.generator.junit.EnableGeneratorController;
import de.cuioss.test.generator.junit.GeneratorSeed;
import de.cuioss.test.generator.junit.parameterized.TypeGeneratorSource;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static de.cuioss.http.security.generators.GeneratorContractAssertions.preview;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Contract test for {@link EncodedPathSeparatorGenerator}.
 *
 * <p>The defining property of this generator is that an encoded separator is the <em>only</em>
 * thing a validator could object to: the wire form is a well-formed RFC 3986 path without a
 * dot, and decoding it yields more separators than the wire form holds. Decoding is done here
 * with {@link URLDecoder}, which shares no code with the generator. The two fingerprints are
 * checked against {@link EncodedPathSeparatorGenerator#generate(Placement, Separator)}, which
 * builds a payload from known coordinates, so they are not verified against themselves.</p>
 */
@EnableGeneratorController
@GeneratorSeed(4711L)
@DisplayName("EncodedPathSeparatorGenerator Contract Tests")
class EncodedPathSeparatorGeneratorTest {

    private static final int AGGREGATE_DRAWS = 1000;
    private static final int DRAWS_PER_COORDINATE = 8;

    private static final Pattern ESCAPE = Pattern.compile("%[0-9a-fA-F]{2}");

    static Stream<Arguments> coordinates() {
        List<Arguments> coordinates = new ArrayList<>();
        for (Placement placement : Placement.values()) {
            for (Separator separator : Separator.values()) {
                coordinates.add(Arguments.of(placement, separator));
            }
        }
        return coordinates.stream();
    }

    private static long separatorCount(String value) {
        return value.chars().filter(character -> character == '/' || character == '\\').count();
    }

    @ParameterizedTest
    @TypeGeneratorSource(value = EncodedPathSeparatorGenerator.class, count = 150)
    @DisplayName("Every value is a wire-clean path without a dot whose decoded form gains a separator")
    void shouldGenerateAPathWhoseOnlyOddityIsTheEncodedSeparator(String generatedValue) {
        String withoutEscapes = ESCAPE.matcher(generatedValue).replaceAll("");
        String decoded = URLDecoder.decode(generatedValue, StandardCharsets.UTF_8);

        assertAll(preview(generatedValue),
                () -> assertTrue(generatedValue.startsWith("/"), "a path starts with a slash"),
                () -> assertFalse(withoutEscapes.contains("%"), "every percent sign opens a well-formed escape"),
                () -> assertTrue(withoutEscapes.chars().allMatch(CharacterValidationConstants.RFC3986_PATH_CHARS),
                        "outside its escapes the value holds RFC 3986 path characters only"),
                () -> assertFalse(decoded.contains("."), "no dot, so no dot segment and no traversal"),
                () -> assertFalse(decoded.contains("%"), "one layer of encoding only"),
                () -> assertTrue(separatorCount(decoded) > separatorCount(generatedValue),
                        "decoding yields more separators than the wire form holds"));
    }

    @ParameterizedTest(name = "{0} {1}")
    @MethodSource("coordinates")
    @DisplayName("A payload built from known coordinates reports exactly those coordinates")
    void shouldReportTheCoordinatesItWasBuiltFrom(Placement placement, Separator separator) {
        EncodedPathSeparatorGenerator generator = new EncodedPathSeparatorGenerator();
        long expectedOccurrences = placement == Placement.REPEATED ? 2 : 1;
        for (int draw = 0; draw < DRAWS_PER_COORDINATE; draw++) {
            String payload = generator.generate(placement, separator);
            String decoded = URLDecoder.decode(payload, StandardCharsets.UTF_8);

            assertAll(payload,
                    () -> assertEquals(placement, EncodedPathSeparatorGenerator.placementOf(payload), "placement"),
                    () -> assertEquals(separator, EncodedPathSeparatorGenerator.separatorOf(payload), "separator"),
                    () -> assertTrue(payload.contains(separator.spelling()), "the payload carries the spelling"),
                    () -> assertEquals(expectedOccurrences, separatorCount(decoded) - separatorCount(payload),
                            "decoding adds one separator per encoded occurrence"),
                    () -> assertTrue(decoded.indexOf(separator.raw()) >= 0, "the decoded form holds the raw separator"));
        }
    }

    @Test
    @DisplayName("Random draws reach every placement and every separator spelling")
    void shouldReachEveryCoordinateValue() {
        EncodedPathSeparatorGenerator generator = new EncodedPathSeparatorGenerator();
        Set<Placement> placements = EnumSet.noneOf(Placement.class);
        Set<Separator> separators = EnumSet.noneOf(Separator.class);

        for (int draw = 0; draw < AGGREGATE_DRAWS; draw++) {
            String payload = generator.next();
            placements.add(EncodedPathSeparatorGenerator.placementOf(payload));
            separators.add(EncodedPathSeparatorGenerator.separatorOf(payload));
        }

        assertAll(
                () -> assertEquals(EnumSet.allOf(Placement.class), placements),
                () -> assertEquals(EnumSet.allOf(Separator.class), separators));
    }

    @Test
    @DisplayName("The fingerprints refuse a value this generator does not emit")
    void shouldRefuseForeignValues() {
        assertAll(
                () -> assertThrows(IllegalArgumentException.class,
                        () -> EncodedPathSeparatorGenerator.placementOf("/files/report")),
                () -> assertThrows(IllegalArgumentException.class,
                        () -> EncodedPathSeparatorGenerator.separatorOf("/files/report")),
                () -> assertThrows(IllegalArgumentException.class,
                        () -> EncodedPathSeparatorGenerator.placementOf("/a%2Fb/c%2Fd")),
                () -> assertThrows(IllegalArgumentException.class,
                        () -> EncodedPathSeparatorGenerator.separatorOf("/files/a%2Fb%5Cc")));
    }

    @Test
    @DisplayName("The generator reports its type")
    void shouldReportItsType() {
        assertEquals(String.class, new EncodedPathSeparatorGenerator().getType());
    }
}
