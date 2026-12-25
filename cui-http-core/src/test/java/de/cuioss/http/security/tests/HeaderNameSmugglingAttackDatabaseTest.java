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
import de.cuioss.http.security.core.ValidationType;
import de.cuioss.http.security.database.AttackTestCase;
import de.cuioss.http.security.database.HeaderNameSmugglingAttackDatabase;
import de.cuioss.http.security.exceptions.UrlSecurityException;
import de.cuioss.http.security.monitoring.SecurityEventCounter;
import de.cuioss.http.security.pipeline.HTTPHeaderValidationPipeline;
import de.cuioss.http.security.validation.HeaderNameFold;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.ArgumentsSource;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Header-name smuggling tests using the structured attack database.
 *
 * <p>Drives the hand-curated {@link AttackTestCase} records of
 * {@link HeaderNameSmugglingAttackDatabase} against a header-name pipeline whose block-list names
 * the managed headers, and asserts the structural claim of the database on every payload.</p>
 */
@DisplayName("Header Name Smuggling Attack Database Tests")
class HeaderNameSmugglingAttackDatabaseTest {

    /** The token characters of RFC 9110, Section 5.6.2. */
    private static final Pattern TOKEN = Pattern.compile("[!#$%&'*+\\-.^_`|~0-9A-Za-z]+");

    private static final Set<String> MANAGED = HeaderNameSmugglingAttackDatabase.managedHeaderNames();

    private HTTPHeaderValidationPipeline pipeline;
    private SecurityEventCounter eventCounter;

    @BeforeEach
    void setUp() {
        eventCounter = new SecurityEventCounter();
        pipeline = new HTTPHeaderValidationPipeline(
                SecurityConfiguration.builder().blockedHeaderNames(MANAGED).build(), eventCounter,
                ValidationType.HEADER_NAME);
    }

    @ParameterizedTest
    @ArgumentsSource(HeaderNameSmugglingAttackDatabase.ArgumentsProvider.class)
    @DisplayName("Underscore spellings of a blocked header name should be rejected with the declared failure type")
    void shouldRejectSmuggledHeaderNamesWithCorrectFailureTypes(AttackTestCase testCase) {
        String attackString = testCase.attackString();

        var exception = assertThrows(UrlSecurityException.class, () -> pipeline.validate(attackString),
                () -> "Smuggled header name should be rejected: %s%nAttack Description: %s".formatted(
                        attackString, testCase.attackDescription()));

        assertAll(testCase.getCompactSummary(),
                () -> assertEquals(testCase.expectedFailureType(), exception.getFailureType(),
                        testCase.detectionRationale()),
                () -> assertEquals(ValidationType.HEADER_NAME, exception.getValidationType()),
                () -> assertEquals(attackString, exception.getOriginalInput(),
                        "Original header name should be preserved in exception"),
                () -> assertEquals(1, eventCounter.getCount(UrlSecurityFailureType.INVALID_INPUT),
                        "Security event should be recorded"));
    }

    /**
     * The entry is an attack only against a list that names the hyphen spelling. Without lists
     * the same name is a well-formed token and passes, which shows that the fold of the lists is
     * the mechanism that rejects it and nothing else.
     */
    @ParameterizedTest
    @ArgumentsSource(HeaderNameSmugglingAttackDatabase.ArgumentsProvider.class)
    @DisplayName("Without a block-list every entry is an accepted header name")
    void shouldAcceptTheEntriesWithoutLists(AttackTestCase testCase) {
        HTTPHeaderValidationPipeline withoutLists = new HTTPHeaderValidationPipeline(SecurityConfiguration.strict(),
                eventCounter, ValidationType.HEADER_NAME);

        assertEquals(Optional.of(testCase.attackString()), withoutLists.validate(testCase.attackString()));
    }

    /**
     * Structural claim of the database (ADR-0009): every entry is an underscore spelling of a
     * managed name and nothing else. The payload carries an underscore, consists of token
     * characters only, folds to the folded form of a managed name and is not that name in
     * another letter case. The claim is asserted on the payload itself and holds whatever stage
     * order a pipeline runs.
     *
     * @param constantName the name of the database constant
     * @param payload the attack string of that constant
     */
    @ParameterizedTest(name = "{0}")
    @MethodSource("databaseEntries")
    @DisplayName("Every entry is an underscore spelling of a managed name and a well-formed token")
    void shouldBeAnUnderscoreSpellingOfAManagedName(String constantName, String payload) {
        Set<String> foldedManaged = MANAGED.stream().map(HeaderNameFold::fold).collect(Collectors.toSet());

        assertAll(constantName,
                () -> assertTrue(payload.contains("_"), () -> "Entry must carry an underscore: " + payload),
                () -> assertTrue(TOKEN.matcher(payload).matches(),
                        () -> "Entry must consist of token characters only: " + payload),
                () -> assertTrue(foldedManaged.contains(HeaderNameFold.fold(payload)),
                        () -> "Entry must fold to one of " + foldedManaged + " but was: " + payload),
                () -> assertTrue(HeaderNameFold.isOtherSpellingOfAny(MANAGED, payload),
                        () -> "Entry must be another spelling of a managed name, not the name itself: " + payload));
    }

    @Test
    @DisplayName("The database serves every declared entry, and the smuggling spellings the corpus is named for")
    void shouldServeEveryDeclaredEntry() {
        Set<String> declared = databaseEntries().map(arguments -> (String) arguments.get()[1])
                .collect(Collectors.toSet());
        Set<String> served = new HeaderNameSmugglingAttackDatabase().streamTestCases()
                .map(AttackTestCase::attackString).collect(Collectors.toSet());

        assertAll(
                () -> assertEquals(declared, served),
                () -> assertTrue(served.containsAll(Set.of("X_Forwarded_For", "X_User_Id", "x_http_method_override"))),
                () -> assertTrue(MANAGED.stream().allMatch(name -> !name.contains("_")),
                        "A managed name is the hyphen spelling"));
    }

    static Stream<Arguments> databaseEntries() {
        return AttackDatabaseEntries.declaredEntries(HeaderNameSmugglingAttackDatabase.class);
    }
}
