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

import de.cuioss.http.security.generators.encoding.MatrixParameterGenerator.Shape;
import de.cuioss.http.security.generators.encoding.MatrixParameterGenerator.Spelling;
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
 * Contract of {@link MatrixParameterGenerator}: every value is a wire-clean path whose only
 * oddity is one path parameter, and the two fingerprints report the coordinates a value was built
 * from.
 */
@EnableGeneratorController
@GeneratorSeed(4711L)
@DisplayName("MatrixParameterGenerator Contract Tests")
class MatrixParameterGeneratorTest {

    private static final int AGGREGATE_DRAWS = 1000;
    private static final int DRAWS_PER_COORDINATE = 8;
    private static final Pattern ESCAPE = Pattern.compile("%[0-9a-fA-F]{2}");

    static Stream<Arguments> coordinates() {
        List<Arguments> coordinates = new ArrayList<>();
        for (Shape shape : Shape.values()) {
            for (Spelling spelling : Spelling.values()) {
                coordinates.add(Arguments.of(shape, spelling));
            }
        }
        return coordinates.stream();
    }

    private static long semicolonCount(String value) {
        return value.chars().filter(character -> character == ';').count();
    }

    @ParameterizedTest
    @TypeGeneratorSource(value = MatrixParameterGenerator.class, count = 150)
    @DisplayName("Every value is a wire-clean path whose decoded form holds exactly one semicolon")
    void shouldGenerateAPathWhoseOnlyOddityIsThePathParameter(String generatedValue) {
        String withoutEscapes = ESCAPE.matcher(generatedValue).replaceAll("");
        String decoded = URLDecoder.decode(generatedValue, StandardCharsets.UTF_8);

        assertAll(preview(generatedValue),
                () -> assertTrue(generatedValue.startsWith("/"), "a path starts with a slash"),
                () -> assertFalse(withoutEscapes.contains("%"), "every percent sign opens a well-formed escape"),
                () -> assertTrue(withoutEscapes.chars().allMatch(CharacterValidationConstants.RFC3986_PATH_CHARS),
                        "outside its escapes the value holds RFC 3986 path characters only"),
                () -> assertEquals(1, semicolonCount(decoded), "the decoded form holds exactly one semicolon"),
                () -> assertFalse(decoded.contains("%"), "one layer of encoding only"),
                () -> assertFalse(decoded.contains("../"), "no dot-dot segment with a separator behind it"),
                () -> assertFalse(decoded.contains("//"), "no empty segment"));
    }

    @ParameterizedTest(name = "{0} {1}")
    @MethodSource("coordinates")
    @DisplayName("A payload built from known coordinates reports exactly those coordinates")
    void shouldReportTheCoordinatesItWasBuiltFrom(Shape shape, Spelling spelling) {
        MatrixParameterGenerator generator = new MatrixParameterGenerator();
        for (int draw = 0; draw < DRAWS_PER_COORDINATE; draw++) {
            String payload = generator.generate(shape, spelling);

            assertAll(payload,
                    () -> assertEquals(shape, MatrixParameterGenerator.shapeOf(payload), "shape"),
                    () -> assertEquals(spelling, MatrixParameterGenerator.spellingOf(payload), "spelling"),
                    () -> assertTrue(payload.contains(spelling.text()), "the payload carries the spelling"),
                    () -> assertEquals(shape == Shape.DOT_DOT_SEGMENT, payload.contains(".."),
                            "only the dot-dot shape holds two dots"));
        }
    }

    @Test
    @DisplayName("Random draws reach every shape and every spelling")
    void shouldReachEveryCoordinateValue() {
        MatrixParameterGenerator generator = new MatrixParameterGenerator();
        Set<Shape> shapes = EnumSet.noneOf(Shape.class);
        Set<Spelling> spellings = EnumSet.noneOf(Spelling.class);

        for (int draw = 0; draw < AGGREGATE_DRAWS; draw++) {
            String payload = generator.next();
            shapes.add(MatrixParameterGenerator.shapeOf(payload));
            spellings.add(MatrixParameterGenerator.spellingOf(payload));
        }

        assertAll(
                () -> assertEquals(EnumSet.allOf(Shape.class), shapes),
                () -> assertEquals(EnumSet.allOf(Spelling.class), spellings));
    }

    @Test
    @DisplayName("The fingerprints refuse a value this generator does not emit")
    void shouldRefuseForeignValues() {
        assertAll(
                () -> assertThrows(IllegalArgumentException.class,
                        () -> MatrixParameterGenerator.shapeOf("/files/report")),
                () -> assertThrows(IllegalArgumentException.class,
                        () -> MatrixParameterGenerator.spellingOf("/files/report")),
                () -> assertThrows(IllegalArgumentException.class,
                        () -> MatrixParameterGenerator.shapeOf("/a;x=1/b;y=2")),
                () -> assertThrows(IllegalArgumentException.class,
                        () -> MatrixParameterGenerator.spellingOf("/a;x=1/b%3By=2")));
    }

    @Test
    @DisplayName("The generator reports its type")
    void shouldReportItsType() {
        assertEquals(String.class, new MatrixParameterGenerator().getType());
    }
}
