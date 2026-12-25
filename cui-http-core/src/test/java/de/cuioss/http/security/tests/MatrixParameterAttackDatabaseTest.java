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
import de.cuioss.http.security.core.UrlSecurityFailureType;
import de.cuioss.http.security.database.AttackTestCase;
import de.cuioss.http.security.database.MatrixParameterAttackDatabase;
import de.cuioss.http.security.exceptions.UrlSecurityException;
import de.cuioss.http.security.monitoring.SecurityEventCounter;
import de.cuioss.http.security.pipeline.URLPathValidationPipeline;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ArgumentsSource;

import java.util.Locale;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Path-parameter (matrix-parameter) route-escape tests driven by
 * {@link MatrixParameterAttackDatabase}.
 *
 * <p>The verdict test asserts the exact failure type each entry declares. The structural test
 * reads the entry itself and never consults a pipeline (ADR-0009): it requires the path parameter
 * the database exists for, and the absence of everything else a validator rejects, so an entry
 * cannot earn its verdict from an unrelated property.</p>
 */
@DisplayName("Matrix Parameter Attack Database Tests")
class MatrixParameterAttackDatabaseTest {

    private URLPathValidationPipeline pipeline;
    private SecurityEventCounter eventCounter;

    @BeforeEach
    void setUp() {
        eventCounter = new SecurityEventCounter();
        pipeline = new URLPathValidationPipeline(SecurityConfiguration.defaults(), eventCounter);
    }

    private static boolean carriesPathParameter(String attackString) {
        return attackString.contains(";") || attackString.toLowerCase(Locale.ROOT).contains("%3b");
    }

    @ParameterizedTest
    @ArgumentsSource(MatrixParameterAttackDatabase.ArgumentsProvider.class)
    @DisplayName("Every entry is rejected with the failure type it declares, and the rejection is counted")
    void shouldRejectMatrixParameterAttacksWithCorrectFailureTypes(AttackTestCase testCase) {
        String attackString = testCase.attackString();

        var exception = assertThrows(UrlSecurityException.class, () -> pipeline.validate(attackString),
                () -> "Matrix parameter attack should be rejected: %s%nAttack Description: %s".formatted(
                        attackString, testCase.attackDescription()));

        assertAll(testCase.getCompactSummary(),
                () -> assertEquals(testCase.expectedFailureType(), exception.getFailureType(),
                        "Rationale: " + testCase.detectionRationale()),
                () -> assertEquals(attackString, exception.getOriginalInput()),
                () -> assertEquals(1, eventCounter.getCount(UrlSecurityFailureType.MATRIX_PARAMETER_DETECTED)));
    }

    /**
     * Admitting path parameters turns every entry into an accepted path, with one exception: a
     * {@code ..} segment with a path parameter stays rejected, as a traversal (ADR-0028). An entry
     * that were rejected for anything else would show up here.
     */
    @ParameterizedTest
    @ArgumentsSource(MatrixParameterAttackDatabase.ArgumentsProvider.class)
    @DisplayName("With path parameters admitted, only the dot-dot entry is still rejected")
    void shouldOweItsVerdictToThePathParameterAlone(AttackTestCase testCase) {
        String attackString = testCase.attackString();
        URLPathValidationPipeline admitting = new URLPathValidationPipeline(
                SecurityConfiguration.defaults().withPathParameters(true), eventCounter);

        if (testCase == MatrixParameterAttackDatabase.DOT_DOT_SEGMENT_ROUTE_ESCAPE) {
            var exception = assertThrows(UrlSecurityException.class, () -> admitting.validate(attackString));
            assertEquals(UrlSecurityFailureType.PATH_TRAVERSAL_DETECTED, exception.getFailureType());
        } else {
            Optional<String> accepted = admitting.validate(attackString);
            assertTrue(accepted.orElseThrow().contains(";"),
                    "the accepted path holds the path parameter, decoded: " + accepted);
        }
    }

    @ParameterizedTest
    @ArgumentsSource(MatrixParameterAttackDatabase.ArgumentsProvider.class)
    @DisplayName("Every entry carries a path parameter and nothing else a validator rejects")
    void everyEntryCarriesAPathParameterAndNothingElse(AttackTestCase testCase) {
        String attackString = testCase.attackString();

        assertAll(attackString,
                () -> assertTrue(carriesPathParameter(attackString),
                        "the entry carries a ';' or its escape, the mechanism this database covers"),
                () -> assertEquals(UrlSecurityFailureType.MATRIX_PARAMETER_DETECTED, testCase.expectedFailureType(),
                        "the entry declares the path-parameter verdict"),
                () -> assertTrue(PathWireForm.WIRE_CLEAN.isFormOf(attackString),
                        "RFC 3986 path characters and well-formed escapes only"),
                () -> assertFalse(PathWireForm.carriesListedTraversalSpelling(attackString),
                        "no listed traversal spelling, which would be rejected without the path parameter"),
                () -> assertFalse(attackString.contains("%25"), "no second encoding layer"),
                () -> assertFalse(attackString.toLowerCase(Locale.ROOT).contains("%2f")
                        || attackString.toLowerCase(Locale.ROOT).contains("%5c"),
                        "no percent-encoded separator, which has a policy of its own"));
    }
}
