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
import de.cuioss.http.security.core.UrlSecurityFailureType;
import de.cuioss.http.security.core.ValidationType;
import de.cuioss.http.security.database.AttackTestCase;
import de.cuioss.http.security.database.HeaderValuePatternAttackDatabase;
import de.cuioss.http.security.exceptions.UrlSecurityException;
import de.cuioss.http.security.monitoring.SecurityEventCounter;
import de.cuioss.http.security.pipeline.HTTPHeaderValidationPipeline;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.ArgumentsSource;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Header-value pattern tests using the structured attack database.
 *
 * <p>Drives the hand-curated {@link AttackTestCase} records of
 * {@link HeaderValuePatternAttackDatabase} against the header-value pipeline of the presets that
 * enforce the script-scheme check, and asserts the structural claim of the database on every
 * payload.</p>
 */
@DisplayName("Header Value Pattern Attack Database Tests")
class HeaderValuePatternAttackDatabaseTest {

    private SecurityEventCounter eventCounter;

    @BeforeEach
    void setUp() {
        eventCounter = new SecurityEventCounter();
    }

    private HTTPHeaderValidationPipeline pipeline(SecurityConfiguration config) {
        return new HTTPHeaderValidationPipeline(config, eventCounter, ValidationType.HEADER_VALUE);
    }

    static Stream<Arguments> enforcingPresetsAndEntries() {
        List<SecurityConfiguration> presets = List.of(SecurityConfiguration.strict(), SecurityConfiguration.paranoid());
        return presets.stream().flatMap(preset -> new HeaderValuePatternAttackDatabase().streamTestCases()
                .map(testCase -> Arguments.of(preset.isStrict() && preset.blockedPathPatterns().isEmpty()
                        ? "strict" : "paranoid", preset, testCase)));
    }

    @ParameterizedTest(name = "{0}: {2}")
    @MethodSource("enforcingPresetsAndEntries")
    @DisplayName("Script-scheme header values should be rejected under strict() and paranoid()")
    void shouldRejectScriptSchemeValuesWithCorrectFailureTypes(String presetName, SecurityConfiguration preset,
            AttackTestCase testCase) {
        HTTPHeaderValidationPipeline enforcing = pipeline(preset);
        String attackString = testCase.attackString();

        var exception = assertThrows(UrlSecurityException.class, () -> enforcing.validate(attackString),
                () -> "Header value should be rejected under %s: %s%nAttack Description: %s".formatted(
                        presetName, attackString, testCase.attackDescription()));

        assertAll(testCase.getCompactSummary(),
                () -> assertEquals(testCase.expectedFailureType(), exception.getFailureType(),
                        testCase.detectionRationale()),
                () -> assertEquals(ValidationType.HEADER_VALUE, exception.getValidationType()),
                () -> assertEquals(attackString, exception.getOriginalInput(),
                        "Original header value should be preserved in exception"),
                () -> assertEquals(1, eventCounter.getCount(UrlSecurityFailureType.SUSPICIOUS_PATTERN_DETECTED),
                        "Security event should be recorded"));
    }

    /**
     * The presets that do not set {@code failOnSuspiciousPatterns} accept the same values, and
     * do not observe the match. The acceptance also shows that the scheme is the only property
     * an entry can be rejected for.
     */
    @ParameterizedTest
    @ArgumentsSource(HeaderValuePatternAttackDatabase.ArgumentsProvider.class)
    @DisplayName("defaults() and lenient() accept every entry silently")
    void shouldAcceptTheEntriesWhereSuspiciousPatternsPass(AttackTestCase testCase) {
        String value = testCase.attackString();

        assertAll(testCase.getCompactSummary(),
                () -> assertEquals(Optional.of(value), pipeline(SecurityConfiguration.defaults()).validate(value)),
                () -> assertEquals(Optional.of(value), pipeline(SecurityConfiguration.lenient()).validate(value)),
                () -> assertEquals(0, eventCounter.getTotalCount(), "A permitted match is not counted"));
    }

    /**
     * Structural claim of the database (ADR-0009): every entry is a script-scheme value and
     * nothing else. The payload, read the way a URL parser reads it - tabs removed, leading
     * spaces skipped, letter case ignored - starts with one of the enforced
     * {@link SecurityDefaults#HEADER_VALUE_SCRIPT_SCHEMES}, and it carries no character another
     * mechanism could reject: visible ASCII, spaces and tabs only.
     *
     * @param constantName the name of the database constant
     * @param payload the attack string of that constant
     */
    @ParameterizedTest(name = "{0}")
    @MethodSource("databaseEntries")
    @DisplayName("Every entry starts with an enforced script scheme and carries no co-trigger")
    void shouldStartWithAScriptSchemeAndCarryNoCoTrigger(String constantName, String payload) {
        String parserView = payload.replace("\t", "").stripLeading().toLowerCase(Locale.ROOT);

        assertAll(constantName,
                () -> assertTrue(SecurityDefaults.HEADER_VALUE_SCRIPT_SCHEMES.stream().anyMatch(parserView::startsWith),
                        () -> "Entry must start with one of " + SecurityDefaults.HEADER_VALUE_SCRIPT_SCHEMES
                                + " but was: " + payload),
                () -> assertTrue(payload.chars()
                        .allMatch(character -> character == '\t' || character >= ' ' && character < 0x7F),
                        () -> "Entry must carry visible ASCII, spaces and tabs only: " + payload));
    }

    @Test
    @DisplayName("The database serves every declared entry and covers both schemes")
    void shouldServeEveryDeclaredEntry() {
        Set<String> declared = databaseEntries().map(arguments -> (String) arguments.get()[1])
                .collect(Collectors.toSet());
        Set<String> served = new HeaderValuePatternAttackDatabase().streamTestCases()
                .map(AttackTestCase::attackString).collect(Collectors.toSet());

        assertAll(
                () -> assertEquals(declared, served),
                () -> assertTrue(served.contains("javascript:alert(1)")),
                () -> assertTrue(served.contains("vbscript:msgbox(1)")));
    }

    static Stream<Arguments> databaseEntries() {
        return AttackDatabaseEntries.declaredEntries(HeaderValuePatternAttackDatabase.class);
    }
}
