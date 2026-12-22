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
import de.cuioss.http.security.database.AttackTestCase;
import de.cuioss.http.security.database.CrlfDesyncAttackDatabase;
import de.cuioss.http.security.exceptions.UrlSecurityException;
import de.cuioss.http.security.monitoring.SecurityEventCounter;
import de.cuioss.http.security.pipeline.URLPathValidationPipeline;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.ArgumentsSource;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import static de.cuioss.http.security.tests.AttackNameClaims.*;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Test class for {@link CrlfDesyncAttackDatabase}.
 *
 * <h3>What each test verifies</h3>
 * <p>{@link #shouldRejectCrlfDesyncAttacksWithCorrectFailureTypes} verifies the pipeline verdict
 * under every preset that forbids control characters in a URL path - {@code strict},
 * {@code default} and {@code paranoid}. The {@code lenient} preset accepts these entries; that is
 * a recorded gap, pinned by {@code CrlfDesyncAttackTest.KnownGaps}, and is not asserted here.
 * {@link #shouldCarryTheFeatureItsNameClaims} verifies, on the payload itself, that each entry
 * carries the feature its constant name claims.</p>
 *
 * @see <a href="https://portswigger.net/research/crlf-powered-desync-attacks">CRLF-Powered Desync Attacks</a>
 */
@DisplayName("CRLF-Powered Desync Attack Database Tests")
class CrlfDesyncAttackDatabaseTest {

    /**
     * What the words of a {@link CrlfDesyncAttackDatabase} constant name claim about its payload.
     */
    private static final AttackNameClaims NAME_CLAIMS = new AttackNameClaims(
            Map.ofEntries(
                    claim("REQUEST_LINE", pattern("%20HTTP/1\\.1%0d%0a")),
                    claim("HEADER_INJECTION", pattern("(?i)%0d%0a(?:[a-z-]+:|(?:%[0-9a-f]{2})+%3a)")),
                    claim("INJECTION", literal("%0d%0a")),
                    claim("INVALID_VERSION", literal("%20HTTP/13.37%0d%0a")),
                    claim("TRANSFER_ENCODING", literal("%0d%0aTransfer-Encoding:%20")),
                    claim("EXPECT", literal("%0d%0aExpect:%20")),
                    claim("REQUEST_SPLITTING", pattern("%0d%0a%0d%0a[A-Z]+%20/")),
                    claim("TRACE", literal("%0d%0aTRACE%20/")),
                    claim("HOST", literal("%0d%0aHost:%20")),
                    claim("CHUNKED", literal(":%20chunked")),
                    claim("CONTENT_LENGTH", pattern("%0d%0aContent-Length:%20\\d")),
                    claim("CONTINUE", literal(":%20100-continue")),
                    claim("TUNNELLING", pattern("%0d%0a%0d%0a(?:GET|TRACE)%20/")),
                    claim("ALLOWED_PREFIX", pattern("^/robots\\.txt%20HTTP/")),
                    claim("HEAD", literal("%0d%0aHEAD%20/")),
                    claim("RANGE", literal("%0d%0aRange:%20bytes=")),
                    claim("OVERREAD", pattern("Range:%20bytes=1-\\d{3}")),
                    claim("HTTP2", literal("%20HTTP/2%0d%0a")),
                    claim("RESPONSE", pattern("^/[a-z]*%0d%0a")),
                    claim("SET_COOKIE", literal("%0d%0aSet-Cookie:%20")),
                    claim("REDIRECT_BODY", pattern("%0d%0a%0d%0a%3C")),
                    claim("CHARSET", literal("charset=ISO-2022-JP")),
                    claim("REVERSE_DESYNC", pattern("Content-Length:%200%0d%0a%0d%0a$")),
                    claim("FULLY_ENCODED", pattern("^/(?:%[0-9a-fA-F]{2})+$"))),
            Set.of("PROBE", "UPSTREAM", "DOWNGRADE"));

    /** The presets under which a decoded line break in a URL path is rejected. */
    private static final Map<String, SecurityConfiguration> REJECTING_PRESETS = Map.of(
            "strict", SecurityConfiguration.strict(),
            "default", SecurityConfiguration.defaults(),
            "paranoid", SecurityConfiguration.paranoid());

    static Stream<Arguments> entriesUnderEveryRejectingPreset() {
        List<AttackTestCase> entries = new CrlfDesyncAttackDatabase().streamTestCases().toList();
        return REJECTING_PRESETS.keySet().stream().sorted()
                .flatMap(preset -> entries.stream().map(entry -> Arguments.of(preset, entry)));
    }

    /**
     * Every entry is rejected with its expected failure type, reports the attack as its original
     * input and records exactly one security event.
     *
     * @param preset the name of the preset the pipeline is built from
     * @param testCase the database entry
     */
    @ParameterizedTest(name = "{0}: {1}")
    @MethodSource("entriesUnderEveryRejectingPreset")
    @DisplayName("CRLF desync vectors should be rejected with correct failure types")
    void shouldRejectCrlfDesyncAttacksWithCorrectFailureTypes(String preset, AttackTestCase testCase) {
        SecurityEventCounter eventCounter = new SecurityEventCounter();
        URLPathValidationPipeline pipeline = new URLPathValidationPipeline(REJECTING_PRESETS.get(preset), eventCounter);
        String attackString = testCase.attackString();

        assertEquals(PathWireForm.WIRE_CLEAN, PathWireForm.of(attackString),
                () -> "The entry must reach the decoding stage, so its wire form must be clean: " + attackString);
        var exception = assertThrows(UrlSecurityException.class, () -> pipeline.validate(attackString),
                () -> "CRLF desync vector should be rejected under %s: %s%nAttack Description: %s".formatted(
                        preset, attackString, testCase.attackDescription()));

        assertEquals(testCase.expectedFailureType(), exception.getFailureType(),
                () -> "Expected failure type %s under %s for: %s%nRationale: %s".formatted(
                        testCase.expectedFailureType(), preset, attackString, testCase.detectionRationale()));
        assertEquals(attackString, exception.getOriginalInput(),
                "Original attack string should be preserved in exception");
        assertEquals(1, eventCounter.getTotalCount(), "Exactly one security event should be recorded");
    }

    /**
     * The parameterized provider of the database yields exactly its declared entries.
     *
     * @param testCase the database entry
     */
    @ParameterizedTest
    @ArgumentsSource(CrlfDesyncAttackDatabase.ArgumentsProvider.class)
    @DisplayName("The arguments provider yields well-formed entries")
    void shouldProvideWellFormedEntries(AttackTestCase testCase) {
        assertTrue(testCase.attackString().startsWith("/"),
                () -> "Every entry is a URL path: " + testCase.attackString());
        assertFalse(testCase.attackString().chars().anyMatch(character -> character <= 0x20),
                () -> "The wire form holds no raw whitespace or control character: " + testCase.attackString());
    }

    /**
     * Structural claim of the database (ADR-0009): the payload of every entry carries the
     * feature its constant name claims. An entry whose payload is edited to drop that feature
     * fails here, whatever the pipeline verdict is.
     *
     * @param constantName the name of the database constant
     * @param payload the attack string of that constant
     */
    @ParameterizedTest(name = "{0}")
    @MethodSource("declaredEntries")
    @DisplayName("Each entry's payload carries the feature its name claims")
    void shouldCarryTheFeatureItsNameClaims(String constantName, String payload) {
        NAME_CLAIMS.assertCarriedBy(constantName, payload);
    }

    static Stream<Arguments> declaredEntries() {
        return AttackDatabaseEntries.declaredEntries(CrlfDesyncAttackDatabase.class);
    }

    /**
     * The database serves exactly its declared constants. A constant that is declared but left out
     * of the served collection would otherwise skip every pipeline test without a failure.
     */
    @Test
    @DisplayName("The database serves every declared entry exactly once")
    void shouldServeEveryDeclaredEntryExactlyOnce() {
        List<String> declared = declaredEntries().map(entry -> (String) entry.get()[1]).sorted().toList();
        List<String> served = new CrlfDesyncAttackDatabase().streamTestCases()
                .map(AttackTestCase::attackString).sorted().toList();

        assertFalse(declared.isEmpty(), "The database must declare entries");
        assertEquals(declared, served, "Served entries must equal the declared constants, each exactly once");
    }
}
