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
package de.cuioss.http.security.generators.url;

import de.cuioss.http.security.generators.url.DecodedURLPathGenerator.Feature;
import de.cuioss.http.security.validation.CharacterValidationConstants;
import de.cuioss.test.generator.junit.EnableGeneratorController;
import de.cuioss.test.generator.junit.GeneratorSeed;
import de.cuioss.test.generator.junit.parameterized.TypeGeneratorSource;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.EnumSet;
import java.util.Set;
import java.util.regex.Pattern;

import static de.cuioss.http.security.generators.GeneratorContractAssertions.preview;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Contract of {@link DecodedURLPathGenerator}: every value is a decoded path that differs from
 * its wire form and gives no validator a reason to object, and the wire form it writes decodes to
 * the value again.
 */
@EnableGeneratorController
@GeneratorSeed(4711L)
@DisplayName("DecodedURLPathGenerator Contract Tests")
class DecodedURLPathGeneratorTest {

    private static final int AGGREGATE_DRAWS = 500;
    private static final int DRAWS_PER_FEATURE = 8;
    private static final Pattern ESCAPE = Pattern.compile("%[0-9a-fA-F]{2}");

    /**
     * Decodes a wire form as a path, in which a plus sign stands for itself. {@link URLDecoder}
     * reads form encoding, so the plus is escaped before it sees the value.
     */
    private static String decodePath(String wire) {
        return URLDecoder.decode(wire.replace("+", "%2B"), StandardCharsets.UTF_8);
    }

    @ParameterizedTest
    @TypeGeneratorSource(value = DecodedURLPathGenerator.class, count = 150)
    @DisplayName("Every value is a decoded path that no validation rule has a reason to reject")
    void shouldGenerateALegitimateDecodedPath(String generatedValue) {
        assertAll(preview(generatedValue),
                () -> assertTrue(generatedValue.startsWith("/"), "a path starts with a slash"),
                () -> assertFalse(generatedValue.contains("."), "no dot, so no dot segment"),
                () -> assertFalse(generatedValue.contains(";"), "no path parameter"),
                () -> assertFalse(generatedValue.contains("//"), "no empty segment"),
                () -> assertFalse(ESCAPE.matcher(generatedValue).find(),
                        "no percent sign that is followed by two hex digits"),
                () -> assertTrue(generatedValue.codePoints().noneMatch(Character::isISOControl),
                        "no control character"),
                () -> assertEquals(generatedValue, Normalizer.normalize(generatedValue, Normalizer.Form.NFKC),
                        "unchanged by NFKC, the normalisation a URL path receives"),
                () -> assertFalse(generatedValue.chars().allMatch(CharacterValidationConstants.RFC3986_PATH_CHARS),
                        "holds a character a path segment does not admit unescaped"));
    }

    @ParameterizedTest
    @TypeGeneratorSource(value = DecodedURLPathGenerator.class, count = 150)
    @DisplayName("The wire form holds path characters and escapes only and decodes to the value")
    void shouldWriteAWireFormThatDecodesToTheValue(String generatedValue) {
        String wire = DecodedURLPathGenerator.wireFormOf(generatedValue);
        String withoutEscapes = ESCAPE.matcher(wire).replaceAll("");

        assertAll(preview(generatedValue),
                () -> assertNotEquals(generatedValue, wire, "the two forms differ"),
                () -> assertFalse(withoutEscapes.contains("%"), "every percent sign opens a well-formed escape"),
                () -> assertTrue(withoutEscapes.chars().allMatch(CharacterValidationConstants.RFC3986_PATH_CHARS),
                        "outside its escapes the wire form holds RFC 3986 path characters only"),
                () -> assertEquals(generatedValue, decodePath(wire), "decoding the wire form once yields the value"));
    }

    @ParameterizedTest
    @EnumSource(Feature.class)
    @DisplayName("A value built for a feature reports that feature")
    void shouldReportTheFeatureItWasBuiltFor(Feature feature) {
        DecodedURLPathGenerator generator = new DecodedURLPathGenerator();
        for (int draw = 0; draw < DRAWS_PER_FEATURE; draw++) {
            String value = generator.generate(feature);

            assertEquals(feature, DecodedURLPathGenerator.featureOf(value), value);
        }
    }

    @Test
    @DisplayName("Random draws reach every feature")
    void shouldReachEveryFeature() {
        DecodedURLPathGenerator generator = new DecodedURLPathGenerator();
        Set<Feature> features = EnumSet.noneOf(Feature.class);

        for (int draw = 0; draw < AGGREGATE_DRAWS; draw++) {
            features.add(DecodedURLPathGenerator.featureOf(generator.next()));
        }

        assertEquals(EnumSet.allOf(Feature.class), features);
    }

    @Test
    @DisplayName("The wire form writes a space, a percent sign, a pipe, a plus and an umlaut as their escapes")
    void shouldEscapeEachFeatureCharacter() {
        assertEquals("/a%20b/100%25/x%7Cy/1%2B1/%C3%BC",
                DecodedURLPathGenerator.wireFormOf("/a b/100%/x|y/1+1/\u00FC"));
    }

    @Test
    @DisplayName("The fingerprint refuses a value this generator does not emit")
    void shouldRefuseForeignValues() {
        assertThrows(IllegalArgumentException.class, () -> DecodedURLPathGenerator.featureOf("/files/report"));
    }

    @Test
    @DisplayName("The generator reports its type")
    void shouldReportItsType() {
        assertEquals(String.class, new DecodedURLPathGenerator().getType());
    }
}
