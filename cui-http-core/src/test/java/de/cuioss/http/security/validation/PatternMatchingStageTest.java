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
package de.cuioss.http.security.validation;

import de.cuioss.http.security.config.SecurityConfiguration;
import de.cuioss.http.security.config.SecurityDefaults;
import de.cuioss.http.security.core.HttpSecurityValidator;
import de.cuioss.http.security.core.UrlSecurityFailureType;
import de.cuioss.http.security.core.ValidationType;
import de.cuioss.http.security.exceptions.UrlSecurityException;
import de.cuioss.http.security.generators.url.ValidURLPathGenerator;
import de.cuioss.test.generator.junit.EnableGeneratorController;
import de.cuioss.test.generator.junit.parameterized.TypeGeneratorSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Comprehensive unit tests for {@link PatternMatchingStage}.
 *
 * <p>Tests cover pattern detection for various attack types including:
 * path traversal, SQL injection, XSS, command injection, and suspicious patterns.</p>
 */
@EnableGeneratorController
class PatternMatchingStageTest {

    // ========== Basic Functionality Tests ==========

    @ParameterizedTest
    @TypeGeneratorSource(value = ValidURLPathGenerator.class, count = 40)
    void shouldReturnInputWhenNoPatternMatches(String legitimatePath) {
        SecurityConfiguration config = SecurityConfiguration.defaults();
        PatternMatchingStage stage = new PatternMatchingStage(config, ValidationType.URL_PATH);

        assertEquals(Optional.of(legitimatePath), stage.validate(legitimatePath),
                "Pattern matching stage should return a legitimate path unchanged when no pattern matches");
    }

    @Test
    void shouldHandleNullInput() {
        SecurityConfiguration config = SecurityConfiguration.defaults();
        PatternMatchingStage stage = new PatternMatchingStage(config, ValidationType.URL_PATH);

        assertEquals(Optional.empty(), stage.validate(null), "Pattern matching stage should return null for null input");
    }

    @Test
    void shouldHandleEmptyInput() {
        SecurityConfiguration config = SecurityConfiguration.defaults();
        PatternMatchingStage stage = new PatternMatchingStage(config, ValidationType.URL_PATH);

        Optional<String> result = stage.validate("");
        assertTrue(result.isPresent());
        assertEquals("", result.get(), "Pattern matching stage should return empty string for empty input");
    }

    // ========== Path Traversal Detection Tests ==========

    @ParameterizedTest
    @ValueSource(strings = {
            "../etc/passwd",
            "..\\windows\\system32",
            "../../../root/.ssh/id_rsa",
            "/api/../../../etc/passwd",
            "....//etc/passwd",
            "....\\\\windows\\system32",
            ".%2E/etc/passwd",
            ".%2e/etc/passwd"
    })
    void shouldDetectBasicPathTraversalPatterns(String maliciousPath) {
        SecurityConfiguration config = SecurityConfiguration.defaults();
        PatternMatchingStage stage = new PatternMatchingStage(config, ValidationType.URL_PATH);

        UrlSecurityException exception = assertThrows(UrlSecurityException.class,
                () -> stage.validate(maliciousPath));

        assertEquals(UrlSecurityFailureType.PATH_TRAVERSAL_DETECTED, exception.getFailureType(), "Exception should indicate path traversal detection");
        assertEquals(ValidationType.URL_PATH, exception.getValidationType(), "Exception should indicate URL path validation type");
        assertEquals(maliciousPath, exception.getOriginalInput(), "Exception should preserve original malicious input");
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "..%2F",
            "..%5C",
            "%2E%2E/",
            "%2e%2e/",
            "%2E%2E%2F",
            "%2e%2e%2f",
            "%2F%2E%2E",
            "%5C%2E%2E"
    })
    void shouldDetectEncodedPathTraversalPatterns(String encodedPath) {
        SecurityConfiguration config = SecurityConfiguration.defaults();
        PatternMatchingStage stage = new PatternMatchingStage(config, ValidationType.URL_PATH);

        UrlSecurityException exception = assertThrows(UrlSecurityException.class,
                () -> stage.validate("/api" + encodedPath + "passwd"));

        assertEquals(UrlSecurityFailureType.PATH_TRAVERSAL_DETECTED, exception.getFailureType(), "Exception should indicate path traversal detection for encoded patterns");
        assertTrue(exception.getDetail().isPresent(), "Exception should have detail");
        assertTrue(exception.getDetail().get().contains("traversal"), "Exception detail should mention traversal");
    }

    // ========== SQL Injection Detection Tests ==========

    // SQL injection tests removed - application layer responsibility

    // SQL keyword regex tests removed - application layer responsibility

    // XSS detection tests removed - application layer responsibility.
    // HTTP protocol layer focuses on URL/percent-encoding, not HTML/JS content.

    // ========== Command Injection Detection Tests ==========

    // Command injection tests removed - application layer responsibility

    // ========== Blocked Path Pattern Tests ==========

    @ParameterizedTest
    @ValueSource(strings = {
            "/app/etc/passwd",
            "/app/proc/version",
            "/app/sys/devices",
            "/app/dev/null",
            "/app/boot/grub",
            "/app/root/.ssh",
            "/app/web.xml",
            "/app/web.config",
            "/app/.env",
            "/app/.htaccess",
            "/app/.htpasswd"
    })
    void shouldDetectBlockedPathsWhenListIsSeeded(String blockedPath) {
        SecurityConfiguration config = SecurityConfiguration.builder()
                .blockedPathPatterns(SecurityDefaults.SENSITIVE_PATH_PATTERNS)
                .build();
        PatternMatchingStage stage = new PatternMatchingStage(config, ValidationType.URL_PATH);

        UrlSecurityException exception = assertThrows(UrlSecurityException.class,
                () -> stage.validate(blockedPath));

        assertEquals(UrlSecurityFailureType.SUSPICIOUS_PATTERN_DETECTED, exception.getFailureType());
        assertTrue(exception.getDetail().isPresent(), "Exception should have detail");
        assertTrue(exception.getDetail().get().contains("Suspicious path"));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "/app/etc/passwd",
            "/app/proc/version",
            "/app/web.xml",
            "/app/.htaccess"
    })
    void shouldNotFailOnSensitivePathsWhenBlockListIsEmpty(String path) {
        // The gate is the list's non-emptiness, not failOnSuspiciousPatterns - so even the strict
        // preset's true lets these through, because no preset below paranoid() seeds the list.
        SecurityConfiguration config = SecurityConfiguration.builder()
                .failOnSuspiciousPatterns(true)
                .build();
        PatternMatchingStage stage = new PatternMatchingStage(config, ValidationType.URL_PATH);

        Optional<String> result = stage.validate(path);
        assertTrue(result.isPresent());
        assertEquals(path, result.get());
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "/api/sketches",
            "/api/v1/protocols",
            "/users/rootkit-scanner",
            "/download/web.xml.bak"
    })
    void shouldNotRejectSegmentsMerelyEmbeddingABlockedLiteral(String legitimatePath) {
        SecurityConfiguration config = SecurityConfiguration.paranoid();
        PatternMatchingStage stage = new PatternMatchingStage(config, ValidationType.URL_PATH);

        Optional<String> result = stage.validate(legitimatePath);
        assertTrue(result.isPresent(), "whole-segment matching must not fire on a mere substring");
        assertEquals(legitimatePath, result.get());
    }

    /**
     * The path block-list is segment matching, which is path semantics. Applying it to a parameter
     * value rejected a bare value of exactly {@code etc} under {@code paranoid()}, because
     * {@code stripSurroundingSlashes("/etc/")} yields {@code etc} and the whole value is a single
     * segment - a value that is not a path being judged as one.
     */
    @ParameterizedTest
    @ValueSource(strings = {"etc", "dev", "sys", "root", "boot", "proc"})
    void shouldNotApplyPathBlockListToParameterValues(String value) {
        SecurityConfiguration config = SecurityConfiguration.paranoid();
        PatternMatchingStage stage = new PatternMatchingStage(config, ValidationType.PARAMETER_VALUE);

        Optional<String> result = stage.validate(value);
        assertTrue(result.isPresent(), "'" + value + "' is an ordinary parameter value, not a path");
        assertEquals(value, result.get());
    }

    /**
     * The narrowing above must not disarm the path case it was scoped away from: the same literal
     * as a {@code URL_PATH} segment is still rejected.
     */
    @Test
    void shouldStillApplyPathBlockListToUrlPaths() {
        SecurityConfiguration config = SecurityConfiguration.paranoid();
        PatternMatchingStage stage = new PatternMatchingStage(config, ValidationType.URL_PATH);

        UrlSecurityException exception = assertThrows(UrlSecurityException.class,
                () -> stage.validate("/etc/passwd"));

        assertEquals(UrlSecurityFailureType.SUSPICIOUS_PATTERN_DETECTED, exception.getFailureType());
        assertEquals(ValidationType.URL_PATH, exception.getValidationType());
    }

    /**
     * Control for the other gate that spans parameter values: traversal detection (step 1) is
     * untouched by the block-list narrowing, and the widened query character set of deliverable 1 -
     * which now admits a raw {@code /} - must not weaken it.
     */
    @Test
    void shouldStillDetectTraversalInParameterValues() {
        SecurityConfiguration config = SecurityConfiguration.paranoid();
        PatternMatchingStage stage = new PatternMatchingStage(config, ValidationType.PARAMETER_VALUE);

        UrlSecurityException exception = assertThrows(UrlSecurityException.class,
                () -> stage.validate("../../etc/passwd"));

        assertEquals(UrlSecurityFailureType.PATH_TRAVERSAL_DETECTED, exception.getFailureType());
        assertEquals(ValidationType.PARAMETER_VALUE, exception.getValidationType());
    }

    /**
     * Control that the narrowing is scoped to the block-list alone: a protocol-handler scheme in a
     * parameter value is still rejected, because that gate remains applied to both types.
     */
    @Test
    void shouldStillDetectProtocolHandlerSchemeInParameterValues() {
        SecurityConfiguration config = SecurityConfiguration.paranoid();
        PatternMatchingStage stage = new PatternMatchingStage(config, ValidationType.PARAMETER_VALUE);

        UrlSecurityException exception = assertThrows(UrlSecurityException.class,
                () -> stage.validate("javascript:alert(1)"));

        assertEquals(UrlSecurityFailureType.SUSPICIOUS_PATTERN_DETECTED, exception.getFailureType());
    }

    // ========== Protocol Handler Scheme Tests ==========

    @ParameterizedTest
    @ValueSource(strings = {
            "javascript:alert(1)",
            "vbscript:msgbox",
            "data:text/html;base64,AAAA",
            "file:///home/user"
    })
    void shouldDetectProtocolHandlerSchemesWhenFailOnSuspiciousEnabled(String value) {
        SecurityConfiguration config = SecurityConfiguration.builder()
                .failOnSuspiciousPatterns(true)
                .build();
        PatternMatchingStage stage = new PatternMatchingStage(config, ValidationType.URL_PATH);

        UrlSecurityException exception = assertThrows(UrlSecurityException.class,
                () -> stage.validate(value));

        assertEquals(UrlSecurityFailureType.SUSPICIOUS_PATTERN_DETECTED, exception.getFailureType());
    }

    @Test
    void shouldNotDetectProtocolHandlerSchemeMidValue() {
        // Start-anchored on the WHOLE value: a scheme-shaped path segment is ordinary REST
        // vocabulary and must survive even under the strictest preset.
        SecurityConfiguration config = SecurityConfiguration.paranoid();
        PatternMatchingStage stage = new PatternMatchingStage(config, ValidationType.URL_PATH);

        Optional<String> result = stage.validate("/v1/data:export");
        assertTrue(result.isPresent());
        assertEquals("/v1/data:export", result.get());
    }

    @Test
    void shouldNotFailOnProtocolHandlerSchemeWhenDisabled() {
        SecurityConfiguration config = SecurityConfiguration.builder()
                .failOnSuspiciousPatterns(false)
                .build();
        PatternMatchingStage stage = new PatternMatchingStage(config, ValidationType.URL_PATH);

        Optional<String> result = stage.validate("javascript:alert(1)");
        assertTrue(result.isPresent());
        assertEquals("javascript:alert(1)", result.get());
    }

    // ========== Blocked Parameter Name Tests ==========

    @ParameterizedTest
    @ValueSource(strings = {
            "script",
            "include",
            "require",
            "file",
            "path",
            "url",
            "redirect",
            "forward"
    })
    void shouldDetectBlockedParameterNamesWhenListIsSeeded(String blockedName) {
        SecurityConfiguration config = SecurityConfiguration.builder()
                .blockedParameterNames(SecurityDefaults.SUSPICIOUS_PARAMETER_NAMES)
                .build();
        PatternMatchingStage stage = new PatternMatchingStage(config, ValidationType.PARAMETER_NAME);

        UrlSecurityException exception = assertThrows(UrlSecurityException.class,
                () -> stage.validate(blockedName));

        assertEquals(UrlSecurityFailureType.SUSPICIOUS_PARAMETER_NAME, exception.getFailureType());
        assertEquals(ValidationType.PARAMETER_NAME, exception.getValidationType());
        assertTrue(exception.getDetail().isPresent(), "Exception should have detail");
        assertTrue(exception.getDetail().get().contains("parameter name"));
    }

    @Test
    void shouldNotFailOnParameterNamesWhenBlockListIsEmpty() {
        SecurityConfiguration config = SecurityConfiguration.builder()
                .failOnSuspiciousPatterns(true)
                .build();
        PatternMatchingStage stage = new PatternMatchingStage(config, ValidationType.PARAMETER_NAME);

        Optional<String> result = stage.validate("file");
        assertTrue(result.isPresent(), "Validation should return result");
        assertEquals("file", result.get());
    }

    // ========== Case Sensitivity Tests ==========

    @Test
    void shouldDetectPatternsInCaseInsensitiveMode() {
        SecurityConfiguration config = SecurityConfiguration.builder()
                .caseSensitiveComparison(false)
                .build();
        PatternMatchingStage stage = new PatternMatchingStage(config, ValidationType.URL_PATH);

        UrlSecurityException exception = assertThrows(UrlSecurityException.class,
                () -> stage.validate("../etc/passwd"));

        assertEquals(UrlSecurityFailureType.PATH_TRAVERSAL_DETECTED, exception.getFailureType());
    }

    /**
     * The two databases the {@code paranoid()} content block-lists are seeded from -
     * {@link SecurityDefaults#SENSITIVE_PATH_PATTERNS} and
     * {@link SecurityDefaults#PROTOCOL_HANDLER_SCHEMES} - are all-lowercase literals, so on a
     * mixed-case value the flag alone decides the verdict: case-insensitive comparison lowercases
     * both sides and rejects, while case-sensitive comparison matches verbatim and cannot reach the
     * literal at all. The two arms must therefore disagree; a wiring that ignored the flag would
     * make one of them fail.
     */
    @ParameterizedTest
    @ValueSource(strings = {"/ETC/passwd", "JavaScript:alert(1)"})
    void shouldRespectCaseSensitiveConfiguration(String mixedCaseValue) {
        PatternMatchingStage caseSensitive = contentBlockingStage(true);
        PatternMatchingStage caseInsensitive = contentBlockingStage(false);

        Optional<String> accepted = caseSensitive.validate(mixedCaseValue);
        UrlSecurityException rejection = assertThrows(UrlSecurityException.class,
                () -> caseInsensitive.validate(mixedCaseValue));

        assertAll("case sensitivity decides the verdict on a mixed-case value",
                () -> assertTrue(accepted.isPresent(),
                        "case-sensitive comparison cannot match an all-lowercase literal"),
                () -> assertEquals(mixedCaseValue, accepted.orElseThrow(),
                        "the accepting arm returns the input verbatim"),
                () -> assertEquals(UrlSecurityFailureType.SUSPICIOUS_PATTERN_DETECTED,
                        rejection.getFailureType(),
                        "case-insensitive comparison rejects the same value"),
                () -> assertEquals(ValidationType.URL_PATH, rejection.getValidationType()));
    }

    /**
     * Builds a stage carrying the {@code paranoid()} content detection with case sensitivity as the
     * only free variable. The preset itself cannot serve as the sensitive arm: ADR-0012 forbids any
     * named preset enabling {@code caseSensitiveComparison}, so that arm is hand-assembled from the
     * same databases.
     *
     * @param caseSensitive the {@code caseSensitiveComparison} setting under test
     * @return a URL_PATH stage seeded with the sensitive-path and protocol-handler databases
     */
    private static PatternMatchingStage contentBlockingStage(boolean caseSensitive) {
        SecurityConfiguration config = SecurityConfiguration.builder()
                .failOnSuspiciousPatterns(true)
                .blockedPathPatterns(SecurityDefaults.SENSITIVE_PATH_PATTERNS)
                .caseSensitiveComparison(caseSensitive)
                .build();
        return new PatternMatchingStage(config, ValidationType.URL_PATH);
    }

    // ========== Validation Type Context Tests ==========

    @Test
    void shouldApplyPathTraversalToPathsOnly() {
        SecurityConfiguration config = SecurityConfiguration.defaults();

        // Path traversal should be detected in URL_PATH
        PatternMatchingStage pathStage = new PatternMatchingStage(config, ValidationType.URL_PATH);
        assertThrows(UrlSecurityException.class, () -> pathStage.validate("../etc/passwd"));

        // Path traversal should be detected in PARAMETER_VALUE
        PatternMatchingStage paramStage = new PatternMatchingStage(config, ValidationType.PARAMETER_VALUE);
        assertThrows(UrlSecurityException.class, () -> paramStage.validate("../etc/passwd"));

        // Path traversal should be detected in PARAMETER_NAME
        PatternMatchingStage nameStage = new PatternMatchingStage(config, ValidationType.PARAMETER_NAME);
        assertThrows(UrlSecurityException.class, () -> nameStage.validate("../etc/passwd"));
    }

    // XSS validation test removed - application layer responsibility.

    @Test
    void shouldApplySuspiciousParameterNamesOnlyToParameterNames() {
        SecurityConfiguration config = SecurityConfiguration.builder()
                .blockedParameterNames(SecurityDefaults.SUSPICIOUS_PARAMETER_NAMES)
                .build();

        // Should detect in PARAMETER_NAME
        PatternMatchingStage nameStage = new PatternMatchingStage(config, ValidationType.PARAMETER_NAME);
        assertThrows(UrlSecurityException.class, () -> nameStage.validate("script"));

        // Should NOT detect in other types
        PatternMatchingStage pathStage = new PatternMatchingStage(config, ValidationType.URL_PATH);
        Optional<String> pathResult = pathStage.validate("script");
        assertTrue(pathResult.isPresent(), "Path validation should return result");
        assertEquals("script", pathResult.get());

        PatternMatchingStage valueStage = new PatternMatchingStage(config, ValidationType.PARAMETER_VALUE);
        Optional<String> valueResult = valueStage.validate("script");
        assertTrue(valueResult.isPresent(), "Value validation should return result");
        assertEquals("script", valueResult.get());
    }

    // ========== Conditional Validation Tests ==========

    @Test
    void shouldSupportConditionalValidation() {
        SecurityConfiguration config = SecurityConfiguration.defaults();
        PatternMatchingStage stage = new PatternMatchingStage(config, ValidationType.PARAMETER_VALUE);

        HttpSecurityValidator conditionalValidator = stage.when(input -> input != null && input.length() > 5);

        // Should pass short input without validation
        Optional<String> conditionalResult = conditionalValidator.validate("../");
        assertTrue(conditionalResult.isPresent(), "Conditional validation should return result");
        assertEquals("../", conditionalResult.get());

        // Should validate long input and detect attack
        assertThrows(UrlSecurityException.class,
                () -> conditionalValidator.validate("../etc/passwd"));
    }

    // ========== Edge Cases ==========

    @Test
    void shouldHandleMultiplePatternMatches() {
        SecurityConfiguration config = SecurityConfiguration.defaults();
        PatternMatchingStage stage = new PatternMatchingStage(config, ValidationType.PARAMETER_VALUE);

        // Input contains both path traversal and SQL injection
        String multipleAttacks = "../passwd'; DROP TABLE users; --";

        UrlSecurityException exception = assertThrows(UrlSecurityException.class,
                () -> stage.validate(multipleAttacks));

        // Should fail on first detected pattern (path traversal is checked first)
        assertEquals(UrlSecurityFailureType.PATH_TRAVERSAL_DETECTED, exception.getFailureType());
    }

    @Test
    void shouldHandleVeryLongInput() {
        SecurityConfiguration config = SecurityConfiguration.defaults();
        PatternMatchingStage stage = new PatternMatchingStage(config, ValidationType.PARAMETER_VALUE);

        // Create very long input with path traversal pattern at the end
        String longInput = generateRepeatedPattern("normal", 1000) + "../etc/passwd";

        UrlSecurityException exception = assertThrows(UrlSecurityException.class,
                () -> stage.validate(longInput));

        assertEquals(UrlSecurityFailureType.PATH_TRAVERSAL_DETECTED, exception.getFailureType());
    }

    @Test
    void shouldHandleSpecialCharacters() {
        SecurityConfiguration config = SecurityConfiguration.defaults();
        PatternMatchingStage stage = new PatternMatchingStage(config, ValidationType.PARAMETER_VALUE);

        // Input with special characters but no attack patterns
        String specialChars = "!@#$%^&*()_+-=[]{}|;:,.<>?";
        Optional<String> result = stage.validate(specialChars);
        assertTrue(result.isPresent(), "Special chars validation should return result");
        assertEquals(specialChars, result.get());
    }

    // ========== toString() Test ==========

    @Test
    void shouldProvideInformativeToString() {
        SecurityConfiguration config = SecurityConfiguration.builder()
                .failOnSuspiciousPatterns(true)
                .caseSensitiveComparison(false)
                .build();
        PatternMatchingStage stage = new PatternMatchingStage(config, ValidationType.URL_PATH);

        String toString = stage.toString();

        assertTrue(toString.contains("PatternMatchingStage"));
        assertTrue(toString.contains("URL_PATH"));
        assertTrue(toString.contains("true"));
        assertTrue(toString.contains("false"));
    }

    /**
     * QI-17: Generate realistic repeated patterns instead of using .repeat().
     * Creates varied repeated patterns for pattern matching testing.
     */
    private String generateRepeatedPattern(String pattern, int count) {
        StringBuilder result = new StringBuilder();
        for (int i = 0; i < count; i++) {
            result.append(pattern);
            // Add slight variation every few repetitions for realistic testing
            if (i % 20 == 19) {
                result.append(i % 10);
            }
        }
        return result.toString();
    }

    /**
     * A {@code ..} segment that carries a path parameter is rejected whatever the path-parameter
     * policy says (ADR-0028). The policy decides only which failure type names it (ADR-0030).
     */
    @ParameterizedTest
    @ValueSource(strings = {"/public/..;/admin", "/public/..;x=1/admin", "/public/..%3B/admin", "/public/..%3b/admin",
            "/public/..;"})
    void shouldReportDotDotSegmentWithPathParameterByPolicy(String path) {
        PatternMatchingStage refusing = new PatternMatchingStage(SecurityConfiguration.defaults(), ValidationType.URL_PATH);
        PatternMatchingStage admitting = new PatternMatchingStage(SecurityConfiguration.defaults().withPathParameters(true),
                ValidationType.URL_PATH);

        UrlSecurityException refused = assertThrows(UrlSecurityException.class, () -> refusing.validate(path));
        UrlSecurityException admitted = assertThrows(UrlSecurityException.class, () -> admitting.validate(path));

        assertEquals(UrlSecurityFailureType.MATRIX_PARAMETER_DETECTED, refused.getFailureType());
        assertEquals(UrlSecurityFailureType.PATH_TRAVERSAL_DETECTED, admitted.getFailureType());
        assertEquals(path, refused.getOriginalInput());
    }

    /** The path-parameter policy is about the URL path: a parameter value keeps the traversal verdict. */
    @Test
    void shouldReportDotDotSegmentWithPathParameterAsTraversalOutsideAUrlPath() {
        PatternMatchingStage parameterStage = new PatternMatchingStage(SecurityConfiguration.defaults(), ValidationType.PARAMETER_VALUE);

        UrlSecurityException exception = assertThrows(UrlSecurityException.class,
                () -> parameterStage.validate("/public/..;/admin"));

        assertEquals(UrlSecurityFailureType.PATH_TRAVERSAL_DETECTED, exception.getFailureType());
    }

    /** A dot-dot segment at the end of the value needs no path parameter to be a traversal. */
    @Test
    void shouldKeepTraversalVerdictForATerminalDotDotSegment() {
        PatternMatchingStage stage = new PatternMatchingStage(SecurityConfiguration.defaults(), ValidationType.URL_PATH);

        UrlSecurityException exception = assertThrows(UrlSecurityException.class,
                () -> stage.validate("/public/.."));

        assertEquals(UrlSecurityFailureType.PATH_TRAVERSAL_DETECTED, exception.getFailureType());
    }

    /** The general policy is not this stage's: a path parameter on an ordinary segment passes it. */
    @Test
    void shouldLeaveAnOrdinaryPathParameterToTheDecodingStage() {
        PatternMatchingStage stage = new PatternMatchingStage(SecurityConfiguration.defaults(), ValidationType.URL_PATH);

        assertEquals(Optional.of("/api;x=1/admin"), stage.validate("/api;x=1/admin"));
    }
}
