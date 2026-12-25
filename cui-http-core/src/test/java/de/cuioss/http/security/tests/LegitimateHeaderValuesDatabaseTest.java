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
import de.cuioss.http.security.config.SecurityDefaults;
import de.cuioss.http.security.core.ValidationType;
import de.cuioss.http.security.database.LegitimateHeaderValuesDatabase;
import de.cuioss.http.security.database.LegitimateTestCase;
import de.cuioss.http.security.monitoring.SecurityEventCounter;
import de.cuioss.http.security.pipeline.HTTPHeaderValidationPipeline;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ArgumentsSource;

import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * False-positive guard for the header-value pipeline: every value of
 * {@link LegitimateHeaderValuesDatabase} is accepted under every preset.
 *
 * <p>The values are accepted because none of them starts with a script scheme, the one pattern
 * the header-value check refuses. A value that mentions a scheme elsewhere, or that is a
 * {@code data:} or {@code file:} URI, is not decidable as an attack from the header value
 * alone.</p>
 */
@DisplayName("Legitimate Header Values Database Tests")
class LegitimateHeaderValuesDatabaseTest {

    private static HTTPHeaderValidationPipeline pipeline(SecurityConfiguration config, SecurityEventCounter counter) {
        return new HTTPHeaderValidationPipeline(config, counter, ValidationType.HEADER_VALUE);
    }

    @ParameterizedTest
    @ArgumentsSource(LegitimateHeaderValuesDatabase.ArgumentsProvider.class)
    @DisplayName("strict(), paranoid(), lenient() and defaults() accept every legitimate header value unchanged")
    void shouldAcceptLegitimateHeaderValuesUnderEveryPreset(LegitimateTestCase testCase) {
        SecurityEventCounter eventCounter = new SecurityEventCounter();
        String value = testCase.legitimatePattern();
        Optional<String> expected = Optional.of(value);

        assertAll(testCase.getCompactSummary() + " - " + testCase.acceptanceRationale(),
                () -> assertEquals(expected, pipeline(SecurityConfiguration.strict(), eventCounter).validate(value)),
                () -> assertEquals(expected, pipeline(SecurityConfiguration.paranoid(), eventCounter).validate(value)),
                () -> assertEquals(expected, pipeline(SecurityConfiguration.lenient(), eventCounter).validate(value)),
                () -> assertEquals(expected, pipeline(SecurityConfiguration.defaults(), eventCounter).validate(value)),
                () -> assertEquals(0, eventCounter.getTotalCount(),
                        "No security event should be recorded for a legitimate header value"));
    }

    @Test
    @DisplayName("The database holds the values closest to the script-scheme check")
    void shouldHoldTheNearMisses() {
        List<String> values = new LegitimateHeaderValuesDatabase().streamTestCases()
                .map(LegitimateTestCase::legitimatePattern).toList();

        assertAll(
                () -> assertTrue(values.stream().anyMatch(value -> value.contains("?next=javascript:")),
                        "A Referer whose query string carries a script URI"),
                () -> assertTrue(values.stream().anyMatch(value -> value.startsWith("data:")), "A data: URI"),
                () -> assertTrue(values.stream().anyMatch(value -> value.startsWith("file:")), "A file: URI"),
                () -> assertTrue(values.stream().anyMatch(value -> value.startsWith("Bearer ")), "A bearer token"),
                () -> assertTrue(values.stream().noneMatch(LegitimateHeaderValuesDatabaseTest::startsWithScriptScheme),
                        "No legitimate value starts with a script scheme"));
    }

    private static boolean startsWithScriptScheme(String value) {
        String parserView = value.replace("\t", "").stripLeading().toLowerCase(Locale.ROOT);
        return SecurityDefaults.HEADER_VALUE_SCRIPT_SCHEMES.stream().anyMatch(parserView::startsWith);
    }

    @Test
    @DisplayName("The database serves every declared entry")
    void shouldServeEveryDeclaredEntry() {
        Set<String> declared = AttackDatabaseEntries.declaredLegitimatePatterns(LegitimateHeaderValuesDatabase.class);
        Set<String> served = new LegitimateHeaderValuesDatabase().streamTestCases().map(LegitimateTestCase::legitimatePattern)
                .collect(Collectors.toSet());

        assertAll(
                () -> assertEquals(17, declared.size()),
                () -> assertEquals(declared, served));
    }
}
