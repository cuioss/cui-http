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

import de.cuioss.http.security.generators.encoding.DotDotSegmentGenerator.DotSpelling;
import de.cuioss.http.security.generators.encoding.DotDotSegmentGenerator.Separator;
import de.cuioss.http.security.generators.encoding.DotDotSegmentGenerator.Shape;
import de.cuioss.http.security.generators.encoding.DotDotSegmentGenerator.Surface;
import de.cuioss.http.security.validation.CharacterValidationConstants;
import de.cuioss.test.generator.junit.EnableGeneratorController;
import de.cuioss.test.generator.junit.GeneratorSeed;
import de.cuioss.test.generator.junit.parameterized.TypeGeneratorSource;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.function.IntPredicate;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static de.cuioss.http.security.generators.GeneratorContractAssertions.preview;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Contract test for {@link DotDotSegmentGenerator}.
 *
 * <p>The defining property of this generator is that every emitted value is the content of one
 * HTTP component whose wire form is admissible for that component and whose percent-decoded form
 * holds a complete {@code ..} path segment. That property is checked with
 * {@link #holdsDotDotSegment(String)}, which reads the decoded value by the rules of RFC 3986
 * Section 5.2.4 and of a Servlet container and shares no code with the generator. The three
 * fingerprints - shape, dot spelling and separator - are checked against
 * {@link DotDotSegmentGenerator#generate(Shape, DotSpelling, Separator)}, which builds a payload
 * from known coordinates, so the fingerprints are not verified against themselves.</p>
 */
@EnableGeneratorController
@GeneratorSeed(4711L)
@DisplayName("DotDotSegmentGenerator Contract Tests")
class DotDotSegmentGeneratorTest {

    private static final int AGGREGATE_DRAWS = 2000;
    private static final int DRAWS_PER_COORDINATE = 8;

    private static final Pattern ESCAPE = Pattern.compile("%[0-9a-fA-F]{2}");
    private static final Pattern RAW_SEPARATOR = Pattern.compile("[/\\\\]");

    static Stream<Arguments> coordinates() {
        List<Arguments> coordinates = new ArrayList<>();
        for (Surface surface : Surface.values()) {
            for (Shape shape : Shape.values()) {
                for (DotSpelling dotSpelling : DotSpelling.values()) {
                    for (Separator separator : Separator.values()) {
                        coordinates.add(Arguments.of(surface, shape, dotSpelling, separator));
                    }
                }
            }
        }
        return coordinates.stream();
    }

    /**
     * Whether a decoded value holds a complete {@code ..} segment: a segment between separators,
     * or between a separator and either end of the value, that equals {@code ..} once a
     * {@code ;} path parameter is taken off it.
     */
    static boolean holdsDotDotSegment(String decoded) {
        for (String segment : RAW_SEPARATOR.split(decoded, -1)) {
            int parameter = segment.indexOf(';');
            if ("..".equals(parameter < 0 ? segment : segment.substring(0, parameter))) {
                return true;
            }
        }
        return false;
    }

    @ParameterizedTest
    @TypeGeneratorSource(value = DotDotSegmentGenerator.class, count = 150)
    @DisplayName("Every path-shaped value is a wire-clean path whose decoded form holds a dot-dot segment")
    void shouldGeneratePathShapedValue(String generatedValue) {
        assertTrue(generatedValue.startsWith("/"),
                () -> "A path-shaped payload starts with a slash. Value: <" + preview(generatedValue) + ">");
        assertWireForm(generatedValue, CharacterValidationConstants.RFC3986_PATH_CHARS, "RFC 3986 path");
        assertTrue(holdsDotDotSegment(DotDotSegmentGenerator.decode(generatedValue)),
                () -> "The decoded value must hold a complete dot-dot segment. Value: <" + preview(generatedValue) + ">");
    }

    @ParameterizedTest
    @TypeGeneratorSource(value = DotDotSegmentGenerator.ForParameterValue.class, count = 150)
    @DisplayName("Every parameter-shaped value holds query characters only and decodes to a dot-dot segment")
    void shouldGenerateParameterShapedValue(String generatedValue) {
        assertWireForm(generatedValue, CharacterValidationConstants.RFC3986_QUERY_CHARS, "RFC 3986 query");
        assertTrue(holdsDotDotSegment(DotDotSegmentGenerator.decode(generatedValue)),
                () -> "The decoded value must hold a complete dot-dot segment. Value: <" + preview(generatedValue) + ">");
    }

    @ParameterizedTest(name = "{0} {1} {2} {3}")
    @MethodSource("coordinates")
    @DisplayName("A payload built from known coordinates reports exactly those coordinates")
    void shouldReportTheCoordinatesItWasBuiltFrom(Surface surface, Shape shape, DotSpelling dotSpelling,
            Separator separator) {
        DotDotSegmentGenerator generator = new DotDotSegmentGenerator(surface);
        for (int draw = 0; draw < DRAWS_PER_COORDINATE; draw++) {
            String payload = generator.generate(shape, dotSpelling, separator);

            assertAll(payload,
                    () -> assertEquals(shape, DotDotSegmentGenerator.shapeOf(payload), "shape"),
                    () -> assertEquals(dotSpelling, DotDotSegmentGenerator.dotSpellingOf(payload), "dot spelling"),
                    () -> assertEquals(separator, DotDotSegmentGenerator.separatorOf(payload), "separator"),
                    () -> assertTrue(payload.contains(dotSpelling.spelling()), "the payload carries the dot spelling"),
                    () -> assertTrue(payload.contains(separator.spelling()), "the payload carries the separator"));
        }
    }

    @ParameterizedTest(name = "{0} {1} {2} {3}")
    @MethodSource("coordinates")
    @DisplayName("The decoded form has the structure its shape names")
    void shouldDecodeToTheStructureOfItsShape(Surface surface, Shape shape, DotSpelling dotSpelling,
            Separator separator) {
        DotDotSegmentGenerator generator = new DotDotSegmentGenerator(surface);
        for (int draw = 0; draw < DRAWS_PER_COORDINATE; draw++) {
            String payload = generator.generate(shape, dotSpelling, separator);
            String decoded = DotDotSegmentGenerator.decode(payload);
            boolean followedBySeparator = decoded.contains("../") || decoded.contains("..\\");

            assertTrue(holdsDotDotSegment(decoded), () -> "a complete dot-dot segment: " + payload);
            switch (shape) {
                case INTERIOR -> assertTrue(followedBySeparator && !decoded.contains("..;"),
                        () -> "an interior segment is followed by a separator: " + payload);
                case TERMINAL -> assertTrue(
                        decoded.endsWith(separator.raw() + "..") && !followedBySeparator && !decoded.contains("..;"),
                        () -> "a terminal segment ends the value and is the only one: " + payload);
                case PATH_PARAMETER -> assertTrue(decoded.contains("..;") && !followedBySeparator,
                        () -> "a path-parameter segment is followed by a semicolon, never by a separator: " + payload);
            }
        }
    }

    @ParameterizedTest
    @EnumSource(Surface.class)
    @DisplayName("Random draws reach every shape, dot spelling and separator")
    void shouldReachEveryCoordinateValue(Surface surface) {
        DotDotSegmentGenerator generator = new DotDotSegmentGenerator(surface);
        Set<Shape> shapes = EnumSet.noneOf(Shape.class);
        Set<DotSpelling> dotSpellings = EnumSet.noneOf(DotSpelling.class);
        Set<Separator> separators = EnumSet.noneOf(Separator.class);

        for (int draw = 0; draw < AGGREGATE_DRAWS; draw++) {
            String payload = generator.next();
            shapes.add(DotDotSegmentGenerator.shapeOf(payload));
            dotSpellings.add(DotDotSegmentGenerator.dotSpellingOf(payload));
            separators.add(DotDotSegmentGenerator.separatorOf(payload));
        }

        assertAll(
                () -> assertEquals(EnumSet.allOf(Shape.class), shapes),
                () -> assertEquals(EnumSet.allOf(DotSpelling.class), dotSpellings),
                () -> assertEquals(EnumSet.allOf(Separator.class), separators));
    }

    @Test
    @DisplayName("The subclass and the no-argument constructor report their surfaces")
    void shouldReportItsSurface() {
        assertEquals(Surface.URL_PATH, new DotDotSegmentGenerator().getSurface());
        assertEquals(Surface.PARAMETER_VALUE, new DotDotSegmentGenerator.ForParameterValue().getSurface());
        assertEquals(String.class, new DotDotSegmentGenerator().getType());
    }

    @Test
    @DisplayName("A value that is no payload of this generator is refused by every fingerprint")
    void shouldRefuseForeignValues() {
        assertThrows(IllegalArgumentException.class, () -> DotDotSegmentGenerator.shapeOf("/files/report.pdf"));
        assertThrows(IllegalArgumentException.class, () -> DotDotSegmentGenerator.dotSpellingOf("/files/report.pdf"));
        assertThrows(IllegalArgumentException.class, () -> DotDotSegmentGenerator.separatorOf(".."));
        assertThrows(IllegalArgumentException.class, () -> DotDotSegmentGenerator.decode("/a%2"));
    }

    @Test
    @DisplayName("The oracle tells a dot-dot segment from a name that merely contains two dots")
    void oracleSeparatesSegmentsFromNames() {
        assertAll(
                () -> assertTrue(holdsDotDotSegment("..")),
                () -> assertTrue(holdsDotDotSegment("x/..")),
                () -> assertTrue(holdsDotDotSegment("x\\..")),
                () -> assertTrue(holdsDotDotSegment("../admin")),
                () -> assertTrue(holdsDotDotSegment("..;x=1/admin")),
                () -> assertFalse(holdsDotDotSegment("a..")),
                () -> assertFalse(holdsDotDotSegment("..config")),
                () -> assertFalse(holdsDotDotSegment("v1..v2/x")),
                () -> assertFalse(holdsDotDotSegment("x/...")),
                () -> assertFalse(holdsDotDotSegment("x;..")));
    }

    private static void assertWireForm(String value, IntPredicate literalCharacters, String description) {
        String withoutEscapes = ESCAPE.matcher(value).replaceAll("");
        assertFalse(withoutEscapes.contains("%"),
                () -> "Every percent sign must open a well-formed escape. Value: <" + preview(value) + ">");
        assertTrue(withoutEscapes.chars().allMatch(literalCharacters),
                () -> "Outside its escapes the value must hold " + description + " characters only. Value: <"
                        + preview(value) + ">");
    }
}
