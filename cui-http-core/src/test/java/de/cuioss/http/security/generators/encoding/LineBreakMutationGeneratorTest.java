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

import de.cuioss.http.security.generators.encoding.LineBreakMutationGenerator.Mutation;
import de.cuioss.http.security.validation.CharacterValidationConstants;
import de.cuioss.test.generator.junit.EnableGeneratorController;
import de.cuioss.test.generator.junit.GeneratorSeed;
import de.cuioss.test.generator.junit.parameterized.TypeGeneratorSource;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

import static de.cuioss.http.security.generators.GeneratorContractAssertions.*;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Contract test for {@link LineBreakMutationGenerator}.
 *
 * <p>The defining property of this generator is that every emitted value carries a line break in
 * a spelling <em>other</em> than the plain percent-encoded {@code CR LF}: its wire form holds no
 * raw and no singly-encoded line break, only characters both the path and the query grammar admit
 * plus well-formed percent-escapes. The pipeline verdicts differ per mutation and are asserted by
 * {@code CrlfDesyncAttackTest}.</p>
 */
@EnableGeneratorController
@GeneratorSeed(4711L)
@DisplayName("LineBreakMutationGenerator Contract Tests")
class LineBreakMutationGeneratorTest {

    private static final int AGGREGATE_DRAWS = 600;
    private static final int DRAWS_PER_MUTATION = 40;

    private static final Pattern ESCAPE = Pattern.compile("%[0-9a-fA-F]{2}");
    private static final Pattern INJECTED_HEADER = Pattern.compile("[A-Za-z-]+:%20[A-Za-z0-9=]+$");

    @ParameterizedTest
    @TypeGeneratorSource(value = LineBreakMutationGenerator.class, count = 150)
    @DisplayName("Every path-shaped value starts with a slash and carries a mutated line break only")
    void shouldGeneratePathShapedValue(String generatedValue) {
        assertTrue(generatedValue.startsWith("/"),
                () -> "A path-shaped value starts with a slash. Value: <" + preview(generatedValue) + ">");
        assertMutatedLineBreakOnly(generatedValue);
    }

    @ParameterizedTest
    @TypeGeneratorSource(value = LineBreakMutationGenerator.ForParameterValue.class, count = 150)
    @DisplayName("Every parameter-shaped value has no leading slash and carries a mutated line break only")
    void shouldGenerateParameterShapedValue(String generatedValue) {
        assertFalse(generatedValue.startsWith("/"),
                () -> "A parameter-shaped value has no leading slash. Value: <" + preview(generatedValue) + ">");
        assertMutatedLineBreakOnly(generatedValue);
    }

    @ParameterizedTest
    @EnumSource(Mutation.class)
    @DisplayName("A value built for a mutation reports exactly that mutation")
    void shouldReportTheMutationAValueWasBuiltFor(Mutation mutation) {
        for (LineBreakMutationGenerator generator : new LineBreakMutationGenerator[]{
                new LineBreakMutationGenerator(), new LineBreakMutationGenerator.ForParameterValue()}) {
            for (int draw = 0; draw < DRAWS_PER_MUTATION; draw++) {
                String value = generator.generate(mutation);
                assertEquals(mutation, LineBreakMutationGenerator.mutationOf(value),
                        () -> "Fingerprint must report the mutation the value was built for. Value: <" + value + ">");
            }
        }
    }

    @Test
    @DisplayName("Should reach every mutation by random draws")
    void shouldReachEveryMutationByRandomDraws() {
        LineBreakMutationGenerator generator = new LineBreakMutationGenerator();
        Set<Mutation> reached = EnumSet.noneOf(Mutation.class);
        for (int draw = 0; draw < AGGREGATE_DRAWS; draw++) {
            reached.add(LineBreakMutationGenerator.mutationOf(generator.next()));
        }
        assertEquals(EnumSet.allOf(Mutation.class), reached,
                "Every mutation must be reachable within " + AGGREGATE_DRAWS + " draws");
    }

    @Test
    @DisplayName("The fingerprint refuses a value that carries no mutation")
    void shouldRefuseForeignValues() {
        assertAll(
                () -> assertThrows(IllegalArgumentException.class,
                        () -> LineBreakMutationGenerator.mutationOf("/api/users")),
                () -> assertThrows(IllegalArgumentException.class,
                        () -> LineBreakMutationGenerator.mutationOf("/a%0d%0aX-Injected:%201")));
    }

    @ParameterizedTest
    @EnumSource(Mutation.class)
    @DisplayName("Should write exactly the requested spelling, in the requested case")
    void shouldGenerateTheRequestedSpelling(Mutation mutation) {
        assertFalse(mutation.spellings().isEmpty(), () -> mutation + " must declare a spelling");
        for (LineBreakMutationGenerator generator : List.of(new LineBreakMutationGenerator(),
                new LineBreakMutationGenerator.ForParameterValue())) {
            for (String lowerCase : mutation.spellings()) {
                for (String spelling : List.of(lowerCase, lowerCase.toUpperCase(Locale.ROOT))) {
                    String value = generator.generate(mutation, spelling);
                    assertTrue(value.contains(spelling),
                            () -> "The value must carry the spelling as given: " + spelling + " in " + value);
                    assertEquals(mutation, LineBreakMutationGenerator.mutationOf(value),
                            () -> "The fingerprint must read the requested mutation back: " + value);
                    assertMutatedLineBreakOnly(value);
                }
            }
        }
    }

    @Test
    @DisplayName("Should refuse a spelling that belongs to another mutation")
    void shouldRefuseForeignSpelling() {
        LineBreakMutationGenerator generator = new LineBreakMutationGenerator();
        assertAll(
                () -> assertThrows(IllegalArgumentException.class,
                        () -> generator.generate(Mutation.NEXT_LINE, "%e2%80%a8")),
                () -> assertThrows(IllegalArgumentException.class,
                        () -> generator.generate(Mutation.DOUBLE_ENCODED, "%0d%0a")));
    }

    @Test
    @DisplayName("Should return correct type")
    void shouldReturnCorrectType() {
        assertEquals(String.class, new LineBreakMutationGenerator().getType(), "Generator should return String.class");
    }

    private static void assertMutatedLineBreakOnly(String value) {
        assertNotNull(LineBreakMutationGenerator.mutationOf(value));
        assertContainsNone(value, CRLF_MARKERS, "A mutated line break is neither raw nor singly percent-encoded");
        assertTrue(INJECTED_HEADER.matcher(value).find(),
                () -> "The value ends with an injected header. Value: <" + preview(value) + ">");
        String withoutEscapes = ESCAPE.matcher(value).replaceAll("");
        assertTrue(withoutEscapes.chars().allMatch(character -> character != '%'
                        && CharacterValidationConstants.RFC3986_PATH_CHARS.test(character)
                        && CharacterValidationConstants.RFC3986_QUERY_CHARS.test(character)),
                () -> "Besides percent-escapes the value holds characters both grammars admit. Value: <"
                        + preview(value) + ">");
    }
}
