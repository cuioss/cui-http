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
package de.cuioss.http.security.generators.header;

import de.cuioss.http.security.config.SecurityConfiguration;
import de.cuioss.http.security.config.SecurityDefaults;
import de.cuioss.http.security.core.UrlSecurityFailureType;
import de.cuioss.http.security.core.ValidationType;
import de.cuioss.http.security.exceptions.UrlSecurityException;
import de.cuioss.http.security.monitoring.SecurityEventCounter;
import de.cuioss.http.security.pipeline.HTTPHeaderValidationPipeline;
import de.cuioss.test.generator.junit.EnableGeneratorController;
import de.cuioss.test.generator.junit.GeneratorSeed;
import de.cuioss.test.generator.junit.parameterized.TypeGeneratorSource;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;

import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import static de.cuioss.http.security.generators.GeneratorContractAssertions.assertPipelineAccepts;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Contract test for {@link HeaderValueScriptSchemeAttackGenerator}.
 *
 * <p>The defining property of this generator is that every value starts with a script scheme
 * once its leading spaces and tabs are skipped, and that the scheme is the only property a
 * pipeline can refuse it for: the presets that set {@code failOnSuspiciousPatterns} refuse it,
 * the others accept it.</p>
 */
@EnableGeneratorController
@GeneratorSeed(4711L)
@DisplayName("HeaderValueScriptSchemeAttackGenerator Contract Tests")
class HeaderValueScriptSchemeAttackGeneratorTest {

    private static final int AGGREGATE_DRAWS = 400;

    private static HTTPHeaderValidationPipeline pipeline(SecurityConfiguration config, SecurityEventCounter counter) {
        return new HTTPHeaderValidationPipeline(config, counter, ValidationType.HEADER_VALUE);
    }

    private static String schemeOf(String value) {
        String parserView = value.stripLeading().toLowerCase(Locale.ROOT);
        return SecurityDefaults.HEADER_VALUE_SCRIPT_SCHEMES.stream().filter(parserView::startsWith).findFirst()
                .orElse("");
    }

    @ParameterizedTest
    @TypeGeneratorSource(value = HeaderValueScriptSchemeAttackGenerator.class, count = 200)
    @DisplayName("Every value starts with a script scheme and carries nothing else to refuse")
    void shouldStartWithAScriptScheme(String generatedValue) {
        assertAll(generatedValue,
                () -> assertNotEquals("", schemeOf(generatedValue),
                        "A value must start with one of " + SecurityDefaults.HEADER_VALUE_SCRIPT_SCHEMES),
                () -> assertTrue(generatedValue.chars()
                                .allMatch(character -> character == '\t' || character >= ' ' && character < 0x7F),
                        "A value must carry visible ASCII, spaces and tabs only"));
    }

    @ParameterizedTest
    @TypeGeneratorSource(value = HeaderValueScriptSchemeAttackGenerator.class, count = 200)
    @DisplayName("Every value is refused under strict() and paranoid() with SUSPICIOUS_PATTERN_DETECTED")
    void shouldBeRefusedWhereSuspiciousPatternsFail(String generatedValue) {
        for (SecurityConfiguration preset : List.of(SecurityConfiguration.strict(), SecurityConfiguration.paranoid())) {
            SecurityEventCounter eventCounter = new SecurityEventCounter();
            HTTPHeaderValidationPipeline pipeline = pipeline(preset, eventCounter);

            UrlSecurityException exception = assertThrows(UrlSecurityException.class,
                    () -> pipeline.validate(generatedValue));

            assertAll(generatedValue,
                    () -> assertEquals(UrlSecurityFailureType.SUSPICIOUS_PATTERN_DETECTED,
                            exception.getFailureType()),
                    () -> assertEquals(generatedValue, exception.getOriginalInput()),
                    () -> assertEquals(1,
                            eventCounter.getCount(UrlSecurityFailureType.SUSPICIOUS_PATTERN_DETECTED)));
        }
    }

    /**
     * Without {@code failOnSuspiciousPatterns} the scheme match is permitted, and the value has
     * no other property to refuse: the acceptance shows that the scheme alone decides.
     */
    @ParameterizedTest
    @TypeGeneratorSource(value = HeaderValueScriptSchemeAttackGenerator.class, count = 200)
    @DisplayName("Every value is accepted under defaults() and lenient()")
    void shouldBeAcceptedWhereSuspiciousPatternsPass(String generatedValue) {
        for (SecurityConfiguration preset : List.of(SecurityConfiguration.defaults(),
                SecurityConfiguration.lenient())) {
            assertPipelineAccepts(pipeline(preset, new SecurityEventCounter()), generatedValue);
        }
    }

    @Test
    @DisplayName("Should reach both schemes, a mixed-case spelling and leading whitespace")
    void shouldReachEveryVariant() {
        HeaderValueScriptSchemeAttackGenerator generator = new HeaderValueScriptSchemeAttackGenerator();
        Set<String> schemes = new HashSet<>();
        boolean mixedCase = false;
        boolean leadingWhitespace = false;
        boolean leadingTab = false;

        for (int i = 0; i < AGGREGATE_DRAWS; i++) {
            String value = generator.next();
            schemes.add(schemeOf(value));
            mixedCase |= !value.stripLeading().startsWith(schemeOf(value));
            leadingWhitespace |= value.startsWith(" ");
            leadingTab |= value.startsWith("\t");
        }

        assertEquals(SecurityDefaults.HEADER_VALUE_SCRIPT_SCHEMES, schemes, "Both schemes must be reachable");
        assertTrue(mixedCase, "A scheme in another letter case must be reachable");
        assertTrue(leadingWhitespace, "A leading space must be reachable");
        assertTrue(leadingTab, "A leading tab must be reachable");
    }

    @Test
    @DisplayName("Should return correct type")
    void shouldReturnCorrectType() {
        assertEquals(String.class, new HeaderValueScriptSchemeAttackGenerator().getType(),
                "Generator should return String.class");
    }
}
