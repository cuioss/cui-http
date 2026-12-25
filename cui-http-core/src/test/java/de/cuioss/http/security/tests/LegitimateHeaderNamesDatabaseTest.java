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
import de.cuioss.http.security.core.ValidationType;
import de.cuioss.http.security.database.HeaderNameSmugglingAttackDatabase;
import de.cuioss.http.security.database.LegitimateHeaderNamesDatabase;
import de.cuioss.http.security.database.LegitimateTestCase;
import de.cuioss.http.security.monitoring.SecurityEventCounter;
import de.cuioss.http.security.pipeline.HTTPHeaderValidationPipeline;
import de.cuioss.http.security.validation.HeaderNameFold;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ArgumentsSource;

import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

/**
 * False-positive guard for the folded header-name lists: every name of
 * {@link LegitimateHeaderNamesDatabase} is accepted by a pipeline that blocks the managed
 * identity headers.
 *
 * <p>The names are accepted because none of them folds to a managed name: the lists compare
 * whole folded names, so a prefix, an extension or another separator is another header.</p>
 */
@DisplayName("Legitimate Header Names Database Tests")
class LegitimateHeaderNamesDatabaseTest {

    private static final Set<String> MANAGED = HeaderNameSmugglingAttackDatabase.managedHeaderNames();

    @ParameterizedTest
    @ArgumentsSource(LegitimateHeaderNamesDatabase.ArgumentsProvider.class)
    @DisplayName("A pipeline that blocks the managed names accepts every legitimate header name unchanged")
    void shouldAcceptLegitimateHeaderNamesBesideABlockList(LegitimateTestCase testCase) {
        SecurityEventCounter eventCounter = new SecurityEventCounter();
        HTTPHeaderValidationPipeline pipeline = new HTTPHeaderValidationPipeline(
                SecurityConfiguration.builder().blockedHeaderNames(MANAGED).build(), eventCounter,
                ValidationType.HEADER_NAME);
        String name = testCase.legitimatePattern();

        assertAll(testCase.getCompactSummary() + " - " + testCase.acceptanceRationale(),
                () -> assertEquals(Optional.of(name), pipeline.validate(name)),
                () -> assertEquals(0, eventCounter.getTotalCount(),
                        "No security event should be recorded for a legitimate header name"));
    }

    @ParameterizedTest
    @ArgumentsSource(LegitimateHeaderNamesDatabase.ArgumentsProvider.class)
    @DisplayName("No legitimate header name folds to a managed name")
    void shouldFoldToNoManagedName(LegitimateTestCase testCase) {
        Set<String> foldedManaged = MANAGED.stream().map(HeaderNameFold::fold).collect(Collectors.toSet());
        String name = testCase.legitimatePattern();

        assertAll(name,
                () -> assertFalse(foldedManaged.contains(HeaderNameFold.fold(name))),
                () -> assertFalse(HeaderNameFold.isOtherSpellingOfAny(MANAGED, name)));
    }

    @Test
    @DisplayName("The database serves every declared entry")
    void shouldServeEveryDeclaredEntry() {
        Set<String> declared = AttackDatabaseEntries.declaredLegitimatePatterns(LegitimateHeaderNamesDatabase.class);
        Set<String> served = new LegitimateHeaderNamesDatabase().streamTestCases().map(LegitimateTestCase::legitimatePattern)
                .collect(Collectors.toSet());

        assertAll(
                () -> assertEquals(11, declared.size()),
                () -> assertEquals(declared, served));
    }
}
