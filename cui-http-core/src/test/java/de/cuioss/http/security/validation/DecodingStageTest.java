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
import de.cuioss.http.security.config.SecurityConfigurationBuilder;
import de.cuioss.http.security.core.UrlSecurityFailureType;
import de.cuioss.http.security.core.ValidationType;
import de.cuioss.http.security.exceptions.UrlSecurityException;
import de.cuioss.http.security.monitoring.SecurityEventCounter;
import de.cuioss.http.security.pipeline.URLPathValidationPipeline;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.lang.reflect.Modifier;
import java.util.Optional;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Test for {@link DecodingStage}
 */
class DecodingStageTest {

    private SecurityConfiguration defaultConfig;
    private SecurityConfiguration strictConfig;
    private DecodingStage pathDecoder;
    /**
     * A path decoder whose configuration admits a percent-encoded path separator (ADR-0029) and,
     * for the HTML entities some of these inputs carry, a path parameter (ADR-0030). The
     * tests that are about decoding mechanics and happen to use {@code %2F} as their escape run
     * against it; the policy itself is the subject of {@link EncodedPathSeparatorPolicy}.
     */
    private DecodingStage separatorAdmittingPathDecoder;
    /**
     * A path decoder whose configuration admits a path parameter (ADR-0030). The tests that show
     * that an HTML entity such as {@code &lt;} is not decoded run against it: an entity ends in
     * {@code ;}, which the default configuration rejects in a URL path. The policy itself is the
     * subject of {@link PathParameterPolicy}.
     */
    private DecodingStage entityPathDecoder;
    private DecodingStage parameterDecoder;

    @BeforeEach
    void setUp() {
        defaultConfig = SecurityConfiguration.defaults();
        strictConfig = SecurityConfiguration.strict();

        pathDecoder = new DecodingStage(defaultConfig, ValidationType.URL_PATH);
        separatorAdmittingPathDecoder = new DecodingStage(
                defaultConfig.withEncodedPathSeparators(true).withPathParameters(true), ValidationType.URL_PATH);
        entityPathDecoder = new DecodingStage(defaultConfig.withPathParameters(true), ValidationType.URL_PATH);
        parameterDecoder = new DecodingStage(defaultConfig, ValidationType.PARAMETER_VALUE);
    }

    @Test
    @DisplayName("Should handle null input gracefully")
    void shouldHandleNullInput() {
        assertEquals(Optional.empty(), pathDecoder.validate(null));
        assertEquals(Optional.empty(), parameterDecoder.validate(null));
    }

    @Test
    @DisplayName("Should handle empty input")
    void shouldHandleEmptyInput() {
        Optional<String> result1 = pathDecoder.validate("");
        assertTrue(result1.isPresent());
        assertEquals("", result1.get());
        Optional<String> result2 = parameterDecoder.validate("");
        assertTrue(result2.isPresent());
        assertEquals("", result2.get());
    }

    @Test
    @DisplayName("Should decode standard URL encoding")
    void shouldDecodeStandardUrlEncoding() {
        // Basic percent encoding
        Optional<String> result1 = pathDecoder.validate("/api/users");
        assertTrue(result1.isPresent());
        assertEquals("/api/users", result1.get());
        Optional<String> result2 = separatorAdmittingPathDecoder.validate("/api/users%2F123");
        assertTrue(result2.isPresent());
        assertEquals("/api/users/123", result2.get());
        Optional<String> result3 = parameterDecoder.validate("hello%20world");
        assertTrue(result3.isPresent());
        assertEquals("hello world", result3.get());
        Optional<String> result4 = parameterDecoder.validate("user%40example.com");
        assertTrue(result4.isPresent());
        assertEquals("user@example.com", result4.get());

        // Special characters
        Optional<String> result5 = pathDecoder.validate("path%20with%20spaces");
        assertTrue(result5.isPresent());
        assertEquals("path with spaces", result5.get());
        Optional<String> result6 = parameterDecoder.validate("query%3Dvalue%26other%3Ddata");
        assertTrue(result6.isPresent());
        assertEquals("query=value&other=data", result6.get());
        Optional<String> result7 = pathDecoder.validate("file.txt");
        assertTrue(result7.isPresent());
        assertEquals("file.txt", result7.get()); // No encoding needed
    }

    @Test
    @DisplayName("Should detect and block double encoding when not allowed")
    void shouldDetectDoubleEncoding() {
        // Default config doesn't allow double encoding
        UrlSecurityException exception = assertThrows(UrlSecurityException.class,
                () -> pathDecoder.validate("/admin%252Fusers")); // %25 = encoded %

        assertEquals(UrlSecurityFailureType.DOUBLE_ENCODING, exception.getFailureType());
        assertEquals(ValidationType.URL_PATH, exception.getValidationType());
        assertEquals("/admin%252Fusers", exception.getOriginalInput());
        assertTrue(exception.getDetail().isPresent());
        assertTrue(exception.getDetail().get().contains("Double encoding pattern"));
    }

    @ParameterizedTest
    @DisplayName("Should detect various double encoding patterns")
    @ValueSource(strings = {
            "%252F", // %2F encoded again
            "%2525", // %25 encoded again
            "/path%252E%252E/admin", // ../ double encoded
            "%252E%252E%252F", // ../ fully double encoded
            "file%252Etxt", // file.txt with double encoded dot
            "%2520", // space double encoded
    })
    void shouldDetectVariousDoubleEncodingPatterns(String input) {
        UrlSecurityException exception = assertThrows(UrlSecurityException.class,
                () -> pathDecoder.validate(input));

        assertEquals(UrlSecurityFailureType.DOUBLE_ENCODING, exception.getFailureType());
        assertEquals(input, exception.getOriginalInput());
    }

    @Test
    @DisplayName("Should reject a percent-encoding layer that survives decoding")
    void shouldRejectSurvivingPercentEncodingLayer() {
        // The wire-form gate only recognises the literal spelling %25XX. Here %25 is followed
        // by %3, so the pre-decode gate does not match, and the input decodes to the literal
        // "%2f" -- a still-encoded path separator that would reach the next stage undecoded.
        UrlSecurityException exception = assertThrows(UrlSecurityException.class,
                () -> pathDecoder.validate("%25%32%66"));

        assertAll("surviving percent-encoding layer",
                () -> assertEquals(UrlSecurityFailureType.DOUBLE_ENCODING, exception.getFailureType()),
                () -> assertEquals(ValidationType.URL_PATH, exception.getValidationType()),
                () -> assertEquals("%25%32%66", exception.getOriginalInput()),
                () -> assertEquals(Optional.of("%2f"), exception.getSanitizedInput()),
                () -> assertEquals(Optional.of("Percent-encoding layer survived decoding in decoded output"),
                        exception.getDetail()));
    }

    @Test
    @DisplayName("Should accept a decoded percent that is not followed by two hex digits")
    void shouldAcceptDecodedPercentThatIsNotAnEncodingLayer() {
        // Negative control for the surviving-layer check: %25 decodes to a literal '%' that is
        // followed by " o", not by two hex digits, so it is ordinary text and must be preserved.
        Optional<String> result = pathDecoder.validate("50%25%20off");

        assertTrue(result.isPresent());
        assertEquals("50% off", result.get(),
                "a decoded '%' not followed by two hex digits is literal text, not an encoding layer");
    }

    @Test
    @DisplayName("Should reject double encoding even when allowDoubleEncoding is set")
    void shouldRejectDoubleEncodingEvenWhenConfiguredToAllowIt() {
        SecurityConfiguration allowingConfig = SecurityConfiguration.builder()
                .allowDoubleEncoding(true)
                .normalizeUnicode(false)
                .build();

        DecodingStage allowingDecoder = new DecodingStage(allowingConfig, ValidationType.URL_PATH);

        // This case previously returned "/admin%2Fusers" -- one layer peeled and the remainder
        // handed downstream still encoded -- which let the encoded spelling of a '/' outrank the
        // raw one that CharacterValidationStage and the pattern stages do inspect. Both
        // double-encoding gates are now unconditional, so allowDoubleEncoding no longer relaxes
        // them; the flag keeps its public surface but gates nothing in this stage.
        UrlSecurityException exception = assertThrows(UrlSecurityException.class,
                () -> allowingDecoder.validate("/admin%252Fusers"));

        assertAll("double encoding rejected regardless of configuration",
                () -> assertEquals(UrlSecurityFailureType.DOUBLE_ENCODING, exception.getFailureType()),
                () -> assertEquals(ValidationType.URL_PATH, exception.getValidationType()),
                () -> assertEquals("/admin%252Fusers", exception.getOriginalInput()));
    }

    /**
     * QI-14/QI-10: Converted hardcoded String[] to dynamic parameterized test.
     * Tests invalid URL encoding patterns that should trigger validation failures.
     */
    @ParameterizedTest
    @MethodSource("invalidEncodingPatterns")
    @DisplayName("Should detect invalid encoding sequences")
    void shouldDetectInvalidEncoding(String invalidInput) {
        UrlSecurityException exception = assertThrows(UrlSecurityException.class,
                () -> pathDecoder.validate(invalidInput),
                "Should detect invalid encoding in: " + invalidInput);

        assertEquals(UrlSecurityFailureType.INVALID_ENCODING, exception.getFailureType());
        assertEquals(invalidInput, exception.getOriginalInput());
        assertNotNull(exception.getCause());
        assertTrue(exception.getDetail().isPresent());
        assertTrue(exception.getDetail().get().contains("URL decoding failed"));
    }

    /**
     * QI-14/QI-10: Dynamic data source for invalid encoding patterns.
     * Replaces hardcoded array with method-based generation for better maintainability.
     */
    private static Stream<String> invalidEncodingPatterns() {
        return Stream.of(
                "%Z1",    // Invalid hex character (Z)
                "%1",     // Incomplete encoding (single digit)
                "%",      // Incomplete encoding (no digits)
                "%2G",    // Invalid hex character (G)
                "%%20",   // Double percent without proper hex
                "%XY",    // Invalid hex characters (X, Y)
                "%0",     // Incomplete encoding
                "%GH",    // Invalid hex characters
                "%2Z",    // Invalid second hex character
                "%W1"     // Invalid first hex character
        );
    }

    @Test
    @DisplayName("Should handle Unicode normalization when enabled")
    void shouldHandleUnicodeNormalization() {
        SecurityConfiguration unicodeConfig = SecurityConfiguration.builder()
                .normalizeUnicode(true)
                .build();

        DecodingStage unicodeDecoder = new DecodingStage(unicodeConfig, ValidationType.URL_PATH);

        // String that doesn't change with normalization
        String normalInput = "regular-path";
        Optional<String> result1 = unicodeDecoder.validate(normalInput);
        assertTrue(result1.isPresent());
        assertEquals(normalInput, result1.get());

        // Test with already normalized Unicode
        String normalizedUnicode = "café"; // NFC form
        Optional<String> result2 = unicodeDecoder.validate(normalizedUnicode);
        assertTrue(result2.isPresent());
        assertEquals(normalizedUnicode, result2.get());
    }

    @Test
    @DisplayName("Should reject folds that introduce a structural separator")
    void shouldRejectStructuralNormalizationFold() {
        SecurityConfiguration unicodeConfig = SecurityConfiguration.builder()
                .normalizeUnicode(true)
                .build();

        DecodingStage unicodeDecoder = new DecodingStage(unicodeConfig, ValidationType.URL_PATH);

        // Fullwidth solidus U+FF0F folds to '/' under NFKC - a homoglyph path separator.
        // Introducing a structural separator that was not present before the fold is the
        // attack the check targets, so it is rejected (normalize-and-continue rejects only
        // structural folds, not benign compatibility folds).
        String structural = "a\uFF0Fb"; // a + fullwidth solidus + b
        String folded = "a/b";

        UrlSecurityException exception = assertThrows(UrlSecurityException.class,
                () -> unicodeDecoder.validate(structural));

        assertEquals(UrlSecurityFailureType.UNICODE_NORMALIZATION_CHANGED, exception.getFailureType());
        assertEquals(structural, exception.getOriginalInput());
        assertEquals(Optional.of(folded), exception.getSanitizedInput());
        assertTrue(exception.getDetail().isPresent());
        assertTrue(exception.getDetail().get().contains("structurally significant"));
    }

    @Test
    @DisplayName("Should reject a parameter-name delimiter that normalization introduces")
    void shouldRejectDelimiterIntroducedByNormalization() {
        SecurityConfiguration unicodeConfig = SecurityConfiguration.builder()
                .normalizeUnicode(true)
                .build();

        DecodingStage nameDecoder = new DecodingStage(unicodeConfig, ValidationType.PARAMETER_NAME);

        // %CD%BE decodes to U+037E (Greek question mark), which is not a delimiter. NFC folds it
        // to ';', so only a character check that runs AFTER normalization sees the delimiter.
        UrlSecurityException exception = assertThrows(UrlSecurityException.class,
                () -> nameDecoder.validate("a%CD%BEb"));

        assertAll("delimiter introduced by normalization",
                () -> assertEquals(UrlSecurityFailureType.INVALID_CHARACTER, exception.getFailureType()),
                () -> assertEquals(ValidationType.PARAMETER_NAME, exception.getValidationType()),
                () -> assertEquals("a%CD%BEb", exception.getOriginalInput()),
                () -> assertEquals(Optional.of("Decoded parameter-name delimiter ';' at position 1"),
                        exception.getDetail()));
    }

    @Test
    @DisplayName("Should reject a path fold that introduces a semicolon separator")
    void shouldRejectSemicolonIntroducedByPathNormalization() {
        SecurityConfiguration unicodeConfig = SecurityConfiguration.builder()
                .normalizeUnicode(true)
                .build();

        DecodingStage pathNormalizingDecoder = new DecodingStage(unicodeConfig, ValidationType.URL_PATH);

        // The same U+037E fold on a path introduces ';', a parameter/cookie-pair separator, so the
        // structural-fold check rejects it rather than passing the folded form downstream.
        UrlSecurityException exception = assertThrows(UrlSecurityException.class,
                () -> pathNormalizingDecoder.validate("a%CD%BEb"));

        assertAll("semicolon introduced by path normalization",
                () -> assertEquals(UrlSecurityFailureType.UNICODE_NORMALIZATION_CHANGED,
                        exception.getFailureType()),
                () -> assertEquals(ValidationType.URL_PATH, exception.getValidationType()),
                () -> assertEquals("a%CD%BEb", exception.getOriginalInput()),
                () -> assertEquals(Optional.of("a;b"), exception.getSanitizedInput()));
    }

    @Test
    @DisplayName("Should preserve benign compatibility folds (normalize-and-continue)")
    void shouldPreserveBenignCompatibilityFold() {
        SecurityConfiguration unicodeConfig = SecurityConfiguration.builder()
                .normalizeUnicode(true)
                .build();

        // URL_PATH uses NFKC: a fullwidth letter folds to its ASCII form but introduces no
        // separator, so it is canonicalized and passed downstream rather than rejected.
        DecodingStage nfkcPathDecoder = new DecodingStage(unicodeConfig, ValidationType.URL_PATH);
        Optional<String> pathResult = nfkcPathDecoder.validate("ＡBC"); // fullwidth A + BC
        assertTrue(pathResult.isPresent());
        assertEquals("ABC", pathResult.get(), "NFKC folds the fullwidth letter to ASCII and continues");

        // PARAMETER_VALUE uses the lossless NFC form: legitimate international content is
        // preserved unchanged (fullwidth letters do not fold under NFC).
        DecodingStage paramDecoder = new DecodingStage(unicodeConfig, ValidationType.PARAMETER_VALUE);
        Optional<String> paramResult = paramDecoder.validate("ＡBC");
        assertTrue(paramResult.isPresent());
        assertEquals("ＡBC", paramResult.get(), "NFC preserves fullwidth letters in parameter values");
    }

    @Test
    @DisplayName("Should skip Unicode normalization when disabled")
    void shouldSkipUnicodeNormalizationWhenDisabled() {
        SecurityConfiguration noUnicodeConfig = SecurityConfiguration.builder()
                .normalizeUnicode(false)
                .build();

        DecodingStage noUnicodeDecoder = new DecodingStage(noUnicodeConfig, ValidationType.HEADER_VALUE);

        // With normalization disabled the compatibility character passes through unchanged
        String compatibility = "ＡBC"; // fullwidth A + BC

        Optional<String> result = noUnicodeDecoder.validate(compatibility);

        assertTrue(result.isPresent());
        assertEquals(compatibility, result.get(),
                "With normalizeUnicode disabled the fullwidth letter must not fold to ASCII");
    }

    @Test
    @DisplayName("Should reject decoded combining characters regardless of normalization setting")
    void shouldRejectDecodedCombiningCharacters() {
        SecurityConfiguration noNormalize = SecurityConfiguration.builder()
                .normalizeUnicode(false)
                .build();
        DecodingStage decoder = new DecodingStage(noNormalize, ValidationType.PARAMETER_VALUE);

        // %CC%80 decodes to U+0300 (combining grave accent). Pre-decode this is valid
        // percent-encoding; the decoded combining mark must still be rejected.
        UrlSecurityException exception = assertThrows(UrlSecurityException.class,
                () -> decoder.validate("value%CC%80"));

        assertEquals(UrlSecurityFailureType.INVALID_CHARACTER, exception.getFailureType());
        assertTrue(exception.getDetail().orElse("").contains("combining character"));
    }

    @Test
    @DisplayName("Should reject decoded CRLF in URL paths")
    void shouldRejectDecodedCrlfInPath() {
        SecurityConfiguration config = SecurityConfiguration.builder()
                .normalizeUnicode(false)
                .build();
        DecodingStage decoder = new DecodingStage(config, ValidationType.URL_PATH);

        // %0D%0A decodes to CRLF - a response-splitting vector in a path
        UrlSecurityException exception = assertThrows(UrlSecurityException.class,
                () -> decoder.validate("/path%0D%0AInjected: header"));

        assertEquals(UrlSecurityFailureType.CONTROL_CHARACTERS, exception.getFailureType());
    }

    @Test
    @DisplayName("Should reject decoded CRLF in header and cookie contexts even when control chars allowed")
    void shouldRejectDecodedCrlfInHeaderAndCookieContexts() {
        SecurityConfiguration lenient = SecurityConfiguration.lenient(); // allowControlCharacters=true

        for (ValidationType type : new ValidationType[]{
                ValidationType.HEADER_NAME, ValidationType.HEADER_VALUE,
                ValidationType.COOKIE_NAME, ValidationType.COOKIE_VALUE}) {
            DecodingStage decoder = new DecodingStage(lenient, type);
            UrlSecurityException exception = assertThrows(UrlSecurityException.class,
                    () -> decoder.validate("value%0D%0AInjected"),
                    "Decoded CRLF must be rejected for " + type);
            assertEquals(UrlSecurityFailureType.CONTROL_CHARACTERS, exception.getFailureType(),
                    "Failure type must be CONTROL_CHARACTERS for " + type);
        }
    }

    @ParameterizedTest
    @DisplayName("Should reject decoded C0/C1 control characters in URL paths")
    @ValueSource(strings = {"%01", "%08", "%1B", "%1F", "%7F", "%C2%85", "%C2%9F"})
    void shouldRejectDecodedControlCharactersInPath(String encodedControl) {
        SecurityConfiguration config = SecurityConfiguration.builder()
                .normalizeUnicode(false)
                .build();
        DecodingStage decoder = new DecodingStage(config, ValidationType.URL_PATH);

        UrlSecurityException exception = assertThrows(UrlSecurityException.class,
                () -> decoder.validate("/a" + encodedControl + "b"));

        assertEquals(UrlSecurityFailureType.CONTROL_CHARACTERS, exception.getFailureType());
        String detail = exception.getDetail().orElse("");
        assertTrue(detail.contains("control character"), "Detail should name the control character");
        assertFalse(detail.chars().anyMatch(Character::isISOControl),
                "Detail must render the code point escaped, never as a raw control character");
    }

    @Test
    @DisplayName("Should accept decoded control characters in URL paths when explicitly allowed")
    void shouldAcceptDecodedControlCharactersWhenAllowed() {
        SecurityConfiguration config = SecurityConfiguration.builder()
                .allowControlCharacters(true)
                .normalizeUnicode(false)
                .build();
        DecodingStage decoder = new DecodingStage(config, ValidationType.URL_PATH);

        String expected = "/a" + (char) 0x1B + (char) 0x08 + "b";

        Optional<String> result = decoder.validate("/a%1B%08b");

        assertTrue(result.isPresent());
        assertEquals(expected, result.get(),
                "ESC (%1B) and BS (%08) survive decoding when control characters are allowed");
    }

    @Test
    @DisplayName("Should tolerate decoded CR/LF/TAB in parameter values but reject other control characters")
    void shouldTolerateFormWhitespaceInParameterValues() {
        SecurityConfiguration config = SecurityConfiguration.builder()
                .normalizeUnicode(false)
                .build();
        DecodingStage decoder = new DecodingStage(config, ValidationType.PARAMETER_VALUE);

        Optional<String> result = decoder.validate("line1%0D%0Aline2%09tabbed");
        assertTrue(result.isPresent());
        assertEquals("line1\r\nline2\ttabbed", result.get());

        UrlSecurityException exception = assertThrows(UrlSecurityException.class,
                () -> decoder.validate("value%1Bescape"));
        assertEquals(UrlSecurityFailureType.CONTROL_CHARACTERS, exception.getFailureType());
    }

    @Test
    @DisplayName("Should reject a decoded CR in a parameter value when line breaks are opted out of")
    void shouldRejectDecodedCarriageReturnInParameterValueWhenLineBreaksDisallowed() {
        SecurityConfiguration config = strictEquivalentBuilder()
                .allowLineBreaksInParameterValues(false)
                .build();
        DecodingStage decoder = new DecodingStage(config, ValidationType.PARAMETER_VALUE);

        UrlSecurityException exception = assertThrows(UrlSecurityException.class,
                () -> decoder.validate("%0D"));

        assertEquals(UrlSecurityFailureType.CONTROL_CHARACTERS, exception.getFailureType());
    }

    /**
     * A builder pre-set to {@code strict()}'s encoding and policy settings, so a test may flip one
     * further flag that {@code SecurityConfiguration.strict()} - an immutable preset - cannot be
     * asked for directly.
     */
    private static SecurityConfigurationBuilder strictEquivalentBuilder() {
        return SecurityConfiguration.builder()
                .encoding(false, false, false, true)
                .failOnSuspiciousPatterns(true);
    }

    @Test
    @DisplayName("Should preserve a literal plus in URL paths but decode it to a space in parameter values")
    void shouldApplyPathVersusFormPlusSemantics() {
        SecurityConfiguration config = SecurityConfiguration.builder()
                .normalizeUnicode(false)
                .build();
        DecodingStage pathStage = new DecodingStage(config, ValidationType.URL_PATH);
        DecodingStage parameterStage = new DecodingStage(config, ValidationType.PARAMETER_VALUE);

        assertAll("plus semantics by validation type",
                () -> assertEquals("/a+b", pathStage.validate("/a+b").orElseThrow(),
                        "RFC 3986 path decoding preserves a literal +"),
                () -> assertEquals("/a+b", pathStage.validate("/a%2Bb").orElseThrow(),
                        "%2B still decodes to + on a path"),
                () -> assertEquals("a b", parameterStage.validate("a+b").orElseThrow(),
                        "form decoding maps + to a space"),
                () -> assertEquals("a+b", parameterStage.validate("a%2Bb").orElseThrow(),
                        "%2B still decodes to + in a parameter value"));
    }

    @Test
    @DisplayName("Should preserve validation type in exceptions")
    void shouldPreserveValidationType() {
        DecodingStage[] decoders = {
                new DecodingStage(defaultConfig, ValidationType.URL_PATH),
                new DecodingStage(defaultConfig, ValidationType.PARAMETER_NAME),
                new DecodingStage(defaultConfig, ValidationType.PARAMETER_VALUE),
                new DecodingStage(defaultConfig, ValidationType.HEADER_VALUE)
        };

        ValidationType[] expectedTypes = {
                ValidationType.URL_PATH,
                ValidationType.PARAMETER_NAME,
                ValidationType.PARAMETER_VALUE,
                ValidationType.HEADER_VALUE
        };

        for (int i = 0; i < decoders.length; i++) {
            final int index = i; // Make effectively final for lambda
            UrlSecurityException exception = assertThrows(UrlSecurityException.class,
                    () -> decoders[index].validate("%252F"));

            assertEquals(expectedTypes[i], exception.getValidationType());
        }
    }

    @Test
    @DisplayName("Should be immutable and thread-safe")
    @SuppressWarnings("java:S1612")
    void shouldBeImmutableAndThreadSafe() {
        // Immutability is carried by record-ness itself: a record's declared fields are final, so
        // no state can be swapped out from under a concurrent caller.
        assertTrue(DecodingStage.class.isRecord(), "DecodingStage must remain a record");
        assertAll("every declared field is final",
                Stream.of(DecodingStage.class.getDeclaredFields())
                        .<Executable>map(field -> () -> assertTrue(Modifier.isFinal(field.getModifiers()),
                                "field must be final: " + field.getName())));

        // Test concurrent access
        DecodingStage decoder = new DecodingStage(defaultConfig, ValidationType.URL_PATH);

        // Run multiple threads concurrently
        Thread[] threads = new Thread[10];
        boolean[] results = new boolean[10];

        for (int i = 0; i < 10; i++) {
            final int threadIndex = i;
            threads[i] = new Thread(() -> {
                try {
                    String input = "/api/path%20" + threadIndex;
                    Optional<String> optionalResult = decoder.validate(input);
                    assertTrue(optionalResult.isPresent());
                    String result = optionalResult.get();
                    results[threadIndex] = result.equals("/api/path " + threadIndex);
                } catch (UrlSecurityException e) {
                    results[threadIndex] = false;
                }
            });
        }

        // Start all threads
        for (Thread thread : threads) {
            thread.start();
        }

        // Wait for all threads
        for (Thread thread : threads) {

            assertDoesNotThrow(() -> thread.join());
        }

        // Verify all succeeded
        for (boolean result : results) {
            assertTrue(result);
        }
    }

    @Test
    @DisplayName("Should provide meaningful toString")
    void shouldProvideMeaningfulToString() {
        String pathString = pathDecoder.toString();
        assertTrue(pathString.contains("DecodingStage"));
        assertTrue(pathString.contains("URL_PATH"));
        assertTrue(pathString.contains("allowDoubleEncoding"));
        assertTrue(pathString.contains("normalizeUnicode"));

        // Test with different config
        DecodingStage strictDecoder = new DecodingStage(strictConfig, ValidationType.PARAMETER_NAME);
        String strictString = strictDecoder.toString();
        assertTrue(strictString.contains("PARAMETER_NAME"));
    }

    @Test
    @DisplayName("Should support conditional validation")
    void shouldSupportConditionalValidation() {
        // Create conditional validator that skips null/empty
        var conditionalDecoder = pathDecoder.when(input -> input != null && !input.isEmpty());

        // Should pass through null and empty without validation
        assertEquals(Optional.empty(), conditionalDecoder.validate(null));
        Optional<String> result1 = conditionalDecoder.validate("");
        assertTrue(result1.isPresent());
        assertEquals("", result1.get());

        // Should validate non-empty input
        Optional<String> result2 = conditionalDecoder.validate("/api%20path");
        assertTrue(result2.isPresent());
        assertEquals("/api path", result2.get());

        // Should still throw on double encoding for non-empty input
        assertThrows(UrlSecurityException.class,
                () -> conditionalDecoder.validate("%252F"));
    }

    /**
     * Test data provider for complex decoding scenarios
     */
    static Stream<Arguments> complexDecodingScenarios() {
        return Stream.of(
                Arguments.of("/api/users%2F123", "/api/users/123", "Basic path separator"),
                Arguments.of("name%3DJohn%26age%3D30", "name=John&age=30", "Query parameter format"),
                Arguments.of("hello%2Bworld", "hello+world", "Plus sign encoding"),
                Arguments.of("50%25%20off", "50% off", "Percent sign in text"),
                Arguments.of("file%2Etxt", "file.txt", "Dot encoding"),
                Arguments.of("path%2F..%2Fadmin", "path/../admin", "Path traversal pattern"),
                Arguments.of("%C2%A3100", "£100", "Unicode currency symbol"),
                Arguments.of("data%5B0%5D", "data[0]", "Array notation")
        );
    }

    @ParameterizedTest
    @DisplayName("Should handle complex decoding scenarios")
    @MethodSource("complexDecodingScenarios")
    void shouldHandleComplexDecodingScenarios(String input, String expected, String description) {
        Optional<String> result = separatorAdmittingPathDecoder.validate(input);
        assertTrue(result.isPresent(), description);
        assertEquals(expected, result.get(), description);
    }

    @Test
    @DisplayName("Should handle configuration edge cases")
    void shouldHandleConfigurationEdgeCases() {
        // Test with minimal configuration
        SecurityConfiguration minimalConfig = SecurityConfiguration.builder()
                .allowDoubleEncoding(false)
                .normalizeUnicode(false)
                .build();

        DecodingStage minimalDecoder = new DecodingStage(minimalConfig, ValidationType.URL_PATH);

        Optional<String> result = minimalDecoder.validate("/api%20path");
        assertTrue(result.isPresent());
        assertEquals("/api path", result.get());

        // Should still detect double encoding
        assertThrows(UrlSecurityException.class,
                () -> minimalDecoder.validate("%252F"));
    }

    // QI-2: New tests for enhanced multi-layer decoding capabilities

    @Test
    @DisplayName("Should NOT decode HTML entities - application layer responsibility")
    @SuppressWarnings("java:S5961")
    void shouldNotDecodeHtmlEntities() {
        // HTML entities should pass through unchanged - they are application-layer encodings
        assertEquals("&lt;/script&gt;", entityPathDecoder.validate("&lt;/script&gt;").orElse(null));
        assertEquals("path&sol;..&sol;admin", entityPathDecoder.validate("path&sol;..&sol;admin").orElse(null));
        assertEquals("alert(&apos;xss&apos;)", entityPathDecoder.validate("alert(&apos;xss&apos;)").orElse(null));
        assertEquals("data=&quot;value&quot;", entityPathDecoder.validate("data=&quot;value&quot;").orElse(null));
        assertEquals("user &amp; admin", entityPathDecoder.validate("user &amp; admin").orElse(null));

        // Decimal numeric entities should pass through unchanged
        assertEquals("&#47;admin", entityPathDecoder.validate("&#47;admin").orElse(null));
        assertEquals("&#60;script&#62;", entityPathDecoder.validate("&#60;script&#62;").orElse(null));
        assertEquals("&#39;attack&#39;", entityPathDecoder.validate("&#39;attack&#39;").orElse(null));
        assertEquals("&#34;injection&#34;", entityPathDecoder.validate("&#34;injection&#34;").orElse(null));

        // Hexadecimal numeric entities should pass through unchanged
        assertEquals("&#x2F;", entityPathDecoder.validate("&#x2F;").orElse(null));
        assertEquals("&#x3C;", entityPathDecoder.validate("&#x3C;").orElse(null));
        assertEquals("&#x3E;", entityPathDecoder.validate("&#x3E;").orElse(null));
        assertEquals("&#x27;", entityPathDecoder.validate("&#x27;").orElse(null));
        assertEquals("&#x22;", entityPathDecoder.validate("&#x22;").orElse(null));
    }

    @Test
    @DisplayName("Should NOT decode JavaScript escapes - application layer responsibility")
    @SuppressWarnings("java:S5961")
    void shouldNotDecodeJavaScriptEscapes() {
        // JavaScript escapes should pass through unchanged - they are application-layer encodings
        assertEquals("\\x3c/script\\x3e", pathDecoder.validate("\\x3c/script\\x3e").orElse(null));
        assertEquals("\\x2fadmin", pathDecoder.validate("\\x2fadmin").orElse(null));
        assertEquals("\\x27attack\\x27", pathDecoder.validate("\\x27attack\\x27").orElse(null));
        assertEquals("\\x22injection\\x22", pathDecoder.validate("\\x22injection\\x22").orElse(null));

        // Unicode escapes should pass through unchanged
        assertEquals("\\u003cscript\\u003e", pathDecoder.validate("\\u003cscript\\u003e").orElse(null));
        assertEquals("\\u002fpath", pathDecoder.validate("\\u002fpath").orElse(null));
        assertEquals("\\u0027xss\\u0027", pathDecoder.validate("\\u0027xss\\u0027").orElse(null));
        assertEquals("\\u0022sqli\\u0022", pathDecoder.validate("\\u0022sqli\\u0022").orElse(null));

        // Octal escapes should pass through unchanged
        assertEquals("\\057", pathDecoder.validate("\\057").orElse(null));
        assertEquals("\\074", pathDecoder.validate("\\074").orElse(null));
        assertEquals("\\076", pathDecoder.validate("\\076").orElse(null));
        assertEquals("\\047", pathDecoder.validate("\\047").orElse(null));
        assertEquals("\\042", pathDecoder.validate("\\042").orElse(null));
    }

    @Test
    @DisplayName("Should handle HTTP protocol encoding only - no cross-layer mixing")
    void shouldHandleHttpProtocolEncodingOnly() {
        // URL encoding should be decoded (HTTP protocol layer)
        assertEquals("&lt;/script&gt;", separatorAdmittingPathDecoder.validate("&lt;%2Fscript&gt;").orElse(null));
        assertEquals("path&sol;../admin",
                separatorAdmittingPathDecoder.validate("path&sol;..%2Fadmin").orElse(null));

        // JavaScript escapes should pass through, URL encoding should be decoded
        assertEquals("\\x3c/script\\x3e",
                separatorAdmittingPathDecoder.validate("\\x3c%2Fscript\\x3e").orElse(null));
        assertEquals("\\x2Fadmin", pathDecoder.validate("\\x2F%61dmin").orElse(null)); // %61 = 'a'

        // HTML entities and JavaScript escapes should both pass through unchanged
        assertEquals("&lt;script&gt;alert(\\x27xss\\x27)&lt;/script&gt;", entityPathDecoder.validate("&lt;script&gt;alert(\\x27xss\\x27)&lt;/script&gt;").orElse(null));

        // Only URL encoding should be decoded from mixed input
        assertEquals("path&sol;..\\x2Fadmin", entityPathDecoder.validate("path&sol;..\\x2F%61dmin").orElse(null));
    }

    @Test
    @DisplayName("Should pass through all application-layer encodings unchanged")
    void shouldPassThroughApplicationLayerEncodingsUnchanged() {
        // HTML entities should remain unchanged (application layer responsibility)
        assertEquals("&invalid;", entityPathDecoder.validate("&invalid;").orElse(null));
        assertEquals("&#9999999;", entityPathDecoder.validate("&#9999999;").orElse(null)); // Invalid codepoint (too large)
        assertEquals("&#xZZZZ;", entityPathDecoder.validate("&#xZZZZ;").orElse(null)); // Invalid hex

        // JavaScript escapes should remain unchanged (application layer responsibility)
        assertEquals("\\xZZ", pathDecoder.validate("\\xZZ").orElse(null)); // Invalid hex
        assertEquals("\\uZZZZ", pathDecoder.validate("\\uZZZZ").orElse(null)); // Invalid unicode
        assertEquals("\\999", pathDecoder.validate("\\999").orElse(null)); // Invalid octal (> 255)

        // Mixed with valid URL encoding (only URL encoding should be processed)
        assertEquals("valid&sol;&invalid;", entityPathDecoder.validate("valid&sol;&invalid;").orElse(null));
    }

    @Test
    @DisplayName("Should process only HTTP protocol-layer decoding")
    void shouldProcessOnlyHttpProtocolLayerDecoding() {
        // HTML entities should NOT be decoded - application layer responsibility
        String htmlEntities = "&lt;script&gt;"; // Should remain unchanged
        assertEquals("&lt;script&gt;", entityPathDecoder.validate(htmlEntities).orElse(null));

        // JavaScript escapes should NOT be decoded - application layer responsibility
        String jsEscapes = "\\x3cscript\\x3e"; // Should remain unchanged
        assertEquals("\\x3cscript\\x3e", pathDecoder.validate(jsEscapes).orElse(null));

        // URL encoding SHOULD be decoded - HTTP protocol layer responsibility
        String urlEncoding = "%3Cscript%3E"; // Should decode to <script>
        assertEquals("<script>", pathDecoder.validate(urlEncoding).orElse(null));

        // UTF-8 overlong encoding should be detected and blocked
        UrlSecurityException overlongDot = assertThrows(UrlSecurityException.class,
                () -> pathDecoder.validate("%c0%ae")); // UTF-8 overlong for '.'
        assertEquals(UrlSecurityFailureType.INVALID_ENCODING, overlongDot.getFailureType());
    }

    @Test
    @DisplayName("Should maintain HTTP protocol-layer functionality")
    void shouldMaintainHttpProtocolLayerFunctionality() {
        // URL decoding should continue to work (HTTP protocol layer)
        Optional<String> result1 = separatorAdmittingPathDecoder.validate("/api/users%2F123");
        assertTrue(result1.isPresent());
        assertEquals("/api/users/123", result1.get());
        Optional<String> result2 = parameterDecoder.validate("hello%20world");
        assertTrue(result2.isPresent());
        assertEquals("hello world", result2.get());
        Optional<String> result3 = parameterDecoder.validate("user%40example.com");
        assertTrue(result3.isPresent());
        assertEquals("user@example.com", result3.get());

        // Double encoding detection should still work (HTTP protocol layer)
        assertThrows(UrlSecurityException.class,
                () -> pathDecoder.validate("/admin%252Fusers"));

        // Unicode normalization should still work when enabled (HTTP protocol layer)
        SecurityConfiguration unicodeConfig = SecurityConfiguration.builder()
                .normalizeUnicode(true)
                .build();
        DecodingStage unicodeDecoder = new DecodingStage(unicodeConfig, ValidationType.URL_PATH);

        String normalInput = "regular-path";
        Optional<String> result = unicodeDecoder.validate(normalInput);
        assertTrue(result.isPresent());
        assertEquals(normalInput, result.get());

        // UTF-8 overlong encoding detection should work (HTTP protocol layer)
        UrlSecurityException overlongSlash = assertThrows(UrlSecurityException.class,
                () -> pathDecoder.validate("%c0%af")); // UTF-8 overlong for '/'
        assertEquals(UrlSecurityFailureType.INVALID_ENCODING, overlongSlash.getFailureType());
    }

    /**
     * Test data for HTTP protocol-layer encoding scenarios only
     */
    static Stream<Arguments> httpProtocolEncodingScenarios() {
        return Stream.of(
                // URL encoding scenarios (HTTP protocol layer - should be decoded)
                Arguments.of("%3Cscript%3E", "<script>", "URL encoded script tags"),
                Arguments.of("%2F..%2Fadmin", "/../admin", "URL encoded path traversal"),
                Arguments.of("cmd%26%26echo%20test", "cmd&&echo test", "URL encoded command injection"),
                Arguments.of("%27%20OR%201%3D1%20--", "' OR 1=1 --", "URL encoded SQL injection"),

                // Application-layer encodings (should pass through unchanged)
                Arguments.of("&lt;script&gt;alert(1)&lt;/script&gt;", "&lt;script&gt;alert(1)&lt;/script&gt;", "HTML entities pass through"),
                Arguments.of("\\x3cimg src=x\\x3e", "\\x3cimg src=x\\x3e", "JS hex escapes pass through"),
                Arguments.of("\\u003cscript\\u003e", "\\u003cscript\\u003e", "JS Unicode escapes pass through"),

                // Mixed scenarios - only URL encoding should be processed
                Arguments.of("&lt;script%3E", "&lt;script>", "HTML entity + URL encoding"),
                Arguments.of("\\x3cscript%3E", "\\x3cscript>", "JS escape + URL encoding"),
                Arguments.of("&lt;%2Fscript&gt;", "&lt;/script&gt;", "HTML entities with URL encoded slash")
        );
    }

    @ParameterizedTest
    @DisplayName("Should handle HTTP protocol-layer encoding scenarios correctly")
    @MethodSource("httpProtocolEncodingScenarios")
    void shouldHandleHttpProtocolEncodingScenarios(String input, String expected, String description) {
        // Specifically test that only HTTP protocol-layer encoding is processed
        // while application-layer encodings (HTML entities, JS escapes) pass through unchanged
        Optional<String> result = separatorAdmittingPathDecoder.validate(input);
        assertTrue(result.isPresent());
        String resultString = result.get();
        assertEquals(expected, resultString, description);

        // Additional validation: ensure the result contains expected patterns for application-layer encodings
        if (description.contains("pass through")) {
            // For pass-through scenarios, input and result should be identical (no decoding occurred)
            assertEquals(input, resultString, "Application-layer encoding should pass through unchanged");
        } else if (description.contains("URL encoded") || description.contains("URL encoding")) {
            // Both the pure URL-encoded rows and the mixed rows carry a percent-escape the HTTP
            // protocol layer must decode, so the result differs from the input in either case.
            assertNotEquals(input, resultString, "URL encoding should be decoded at HTTP protocol layer");
        } else {
            fail(("Scenario '%s' falls into neither the pass-through nor the URL-encoding family, "
                    + "so its decoding behaviour is left unasserted - classify it or rename it")
                    .formatted(description));
        }
    }

    @ParameterizedTest
    @DisplayName("Should detect UTF-8 overlong encoding attacks")
    @ValueSource(strings = {
            "%c0%ae",          // Overlong encoding for '.'
            "%c0%af",          // Overlong encoding for '/'
            "%c1%9c",          // Overlong encoding
            "%c0%a0",          // Overlong encoding for space
            "%e0%80%af",       // 3-byte overlong for '/'
            "%f0%80%80%af"     // 4-byte overlong for '/'
    })
    void shouldDetectUtf8OverlongEncodingAttacks(String overlongInput) {
        UrlSecurityException exception = assertThrows(UrlSecurityException.class,
                () -> pathDecoder.validate(overlongInput),
                "Should detect UTF-8 overlong encoding in: " + overlongInput);

        assertEquals(UrlSecurityFailureType.INVALID_ENCODING, exception.getFailureType(),
                "Overlong encoding must be reported as INVALID_ENCODING: " + overlongInput);
        assertTrue(exception.getDetail().orElse("").contains("Malformed UTF-8 byte sequence"),
                "Detail must name the malformed byte sequence: " + overlongInput);
    }

    @Test
    @DisplayName("Should reject an overlong NUL sequence no denylist spelling enumerated")
    void shouldRejectOverlongNulSequence() {
        // %c0%80 is the overlong encoding of U+0000. A replacing decoder turns it into U+FFFD and
        // lets it through; only a reporting decoder rejects it, which is why it is the case that
        // pins the decoder's behaviour rather than any enumerated pattern.
        UrlSecurityException exception = assertThrows(UrlSecurityException.class,
                () -> pathDecoder.validate("%c0%80"));

        assertAll("overlong NUL sequence",
                () -> assertEquals(UrlSecurityFailureType.INVALID_ENCODING, exception.getFailureType()),
                () -> assertEquals(ValidationType.URL_PATH, exception.getValidationType()),
                () -> assertEquals("%c0%80", exception.getOriginalInput()),
                () -> assertTrue(exception.getDetail().orElse("").contains("Malformed UTF-8 byte sequence"),
                        "Detail must name the malformed byte sequence"),
                () -> assertNotNull(exception.getCause(),
                        "The reporting decoder's CharacterCodingException must be preserved as the cause"));
    }

    /**
     * Paired raw-versus-encoded controls for the three verdict asymmetries this stage used to
     * carry. Each test pins the two spellings of one value against each other and asserts either
     * the same exact returned value or the same exact {@link UrlSecurityFailureType}, so a value
     * can never buy a softer verdict by being spelled in encoded form or by being validated under
     * a more permissive preset.
     */
    @Nested
    @DisplayName("Raw and encoded spellings reach the same verdict")
    class RawVersusEncodedSymmetry {

        /** allowDoubleEncoding=true and normalizeUnicode=false - the preset that carried all three gaps. */
        private final SecurityConfiguration lenient = SecurityConfiguration.lenient();

        @Test
        @DisplayName("(a) one encoding layer decodes to exactly the raw spelling wherever the encoded separator is admitted")
        void singleEncodingLayerYieldsTheRawValue() {
            DecodingStage byDefault = new DecodingStage(defaultConfig, ValidationType.URL_PATH);
            DecodingStage byAdmittingDefault = new DecodingStage(defaultConfig.withEncodedPathSeparators(true),
                    ValidationType.URL_PATH);
            DecodingStage byLenient = new DecodingStage(lenient, ValidationType.URL_PATH);

            assertAll("the raw '/' and its %2F spelling converge on one value",
                    () -> assertEquals("/admin/users", byDefault.validate("/admin/users").orElseThrow()),
                    () -> assertEquals("/admin/users", byAdmittingDefault.validate("/admin/users").orElseThrow()),
                    () -> assertEquals("/admin/users", byAdmittingDefault.validate("/admin%2Fusers").orElseThrow()),
                    () -> assertEquals("/admin/users", byLenient.validate("/admin/users").orElseThrow()),
                    () -> assertEquals("/admin/users", byLenient.validate("/admin%2Fusers").orElseThrow()));

            // ADR-0029: where the encoded separator is not admitted, its verdict is harsher than
            // that of the raw slash - never softer, which is the direction ADR-0017 forbids.
            UrlSecurityException exception = assertThrows(UrlSecurityException.class,
                    () -> byDefault.validate("/admin%2Fusers"));
            assertEquals(UrlSecurityFailureType.ENCODED_PATH_SEPARATOR, exception.getFailureType());
        }

        @Test
        @DisplayName("(a) a second encoding layer is rejected identically under defaults and lenient")
        void extraEncodingLayerIsRejectedUnderEveryPreset() {
            DecodingStage byDefault = new DecodingStage(defaultConfig, ValidationType.URL_PATH);
            DecodingStage byLenient = new DecodingStage(lenient, ValidationType.URL_PATH);

            // The wire-form spelling %252F and the nested spelling %25%32%66 both hide a '/'
            // behind a second layer. Neither may obtain a softer verdict from lenient() than
            // defaults() gives it -- that divergence was asymmetry (a).
            UrlSecurityException wireDefault = assertThrows(UrlSecurityException.class,
                    () -> byDefault.validate("/admin%252Fusers"));
            UrlSecurityException wireLenient = assertThrows(UrlSecurityException.class,
                    () -> byLenient.validate("/admin%252Fusers"));
            UrlSecurityException nestedDefault = assertThrows(UrlSecurityException.class,
                    () -> byDefault.validate("%25%32%66"));
            UrlSecurityException nestedLenient = assertThrows(UrlSecurityException.class,
                    () -> byLenient.validate("%25%32%66"));

            assertAll("the double-encoding verdict is preset-independent",
                    () -> assertEquals(UrlSecurityFailureType.DOUBLE_ENCODING, wireDefault.getFailureType()),
                    () -> assertEquals(UrlSecurityFailureType.DOUBLE_ENCODING, wireLenient.getFailureType()),
                    () -> assertEquals(UrlSecurityFailureType.DOUBLE_ENCODING, nestedDefault.getFailureType()),
                    () -> assertEquals(UrlSecurityFailureType.DOUBLE_ENCODING, nestedLenient.getFailureType()));
        }

        @Test
        @DisplayName("(b) a homoglyph separator is rejected under lenient exactly as under defaults")
        void homoglyphSeparatorIsRejectedUnderEveryPreset() {
            DecodingStage byDefault = new DecodingStage(defaultConfig, ValidationType.URL_PATH);
            DecodingStage byLenient = new DecodingStage(lenient, ValidationType.URL_PATH);

            // U+FF0F folds to '/' under NFKC, in both its raw and its %EF%BC%8F spelling. The raw
            // '/' is inspected by every wire-form stage, so the homoglyph must not survive merely
            // because lenient() switches canonicalization off -- that was asymmetry (b).
            UrlSecurityException rawUnderDefault = assertThrows(UrlSecurityException.class,
                    () -> byDefault.validate("a／b"));
            UrlSecurityException rawUnderLenient = assertThrows(UrlSecurityException.class,
                    () -> byLenient.validate("a／b"));
            UrlSecurityException encodedUnderDefault = assertThrows(UrlSecurityException.class,
                    () -> byDefault.validate("a%EF%BC%8Fb"));
            UrlSecurityException encodedUnderLenient = assertThrows(UrlSecurityException.class,
                    () -> byLenient.validate("a%EF%BC%8Fb"));

            assertAll("the homoglyph-separator verdict is preset- and spelling-independent",
                    () -> assertEquals(UrlSecurityFailureType.UNICODE_NORMALIZATION_CHANGED,
                            rawUnderDefault.getFailureType()),
                    () -> assertEquals(UrlSecurityFailureType.UNICODE_NORMALIZATION_CHANGED,
                            rawUnderLenient.getFailureType()),
                    () -> assertEquals(UrlSecurityFailureType.UNICODE_NORMALIZATION_CHANGED,
                            encodedUnderDefault.getFailureType()),
                    () -> assertEquals(UrlSecurityFailureType.UNICODE_NORMALIZATION_CHANGED,
                            encodedUnderLenient.getFailureType()),
                    () -> assertEquals(Optional.of("a/b"), rawUnderLenient.getSanitizedInput()),
                    () -> assertEquals(Optional.of("a/b"), encodedUnderLenient.getSanitizedInput()));
        }

        @Test
        @DisplayName("(b) normalizeUnicode still selects the returned form, so neither branch is dead")
        void normalizeUnicodeStillSelectsTheReturnedForm() {
            DecodingStage byDefault = new DecodingStage(defaultConfig, ValidationType.URL_PATH);
            DecodingStage byLenient = new DecodingStage(lenient, ValidationType.URL_PATH);

            // A benign compatibility fold introduces no separator, so both presets accept it. What
            // the flag still decides -- and the reason neither of its branches is unreachable -- is
            // which form is handed downstream.
            assertAll("normalizeUnicode selects the returned form",
                    () -> assertEquals("ABC", byDefault.validate("ＡBC").orElseThrow(),
                            "normalizeUnicode(true) returns the canonical form"),
                    () -> assertEquals("ＡBC", byLenient.validate("ＡBC").orElseThrow(),
                            "normalizeUnicode(false) returns the decoded input form"));
        }

        @Test
        @DisplayName("(c) a parameter-name delimiter yields the same verdict raw and percent-encoded")
        void parameterNameDelimiterVerdictIsSpellingIndependent() {
            DecodingStage nameDecoder = new DecodingStage(defaultConfig, ValidationType.PARAMETER_NAME);

            // Both spellings decode to the identical value, so the decoded-character rules reach
            // the identical verdict -- down to the reported position.
            UrlSecurityException rawSemicolon = assertThrows(UrlSecurityException.class,
                    () -> nameDecoder.validate("a;b"));
            UrlSecurityException encodedSemicolon = assertThrows(UrlSecurityException.class,
                    () -> nameDecoder.validate("a%3Bb"));
            UrlSecurityException rawAmpersand = assertThrows(UrlSecurityException.class,
                    () -> nameDecoder.validate("a&b"));
            UrlSecurityException encodedAmpersand = assertThrows(UrlSecurityException.class,
                    () -> nameDecoder.validate("a%26b"));

            assertAll("the delimiter verdict is spelling-independent",
                    () -> assertEquals(UrlSecurityFailureType.INVALID_CHARACTER, rawSemicolon.getFailureType()),
                    () -> assertEquals(UrlSecurityFailureType.INVALID_CHARACTER, encodedSemicolon.getFailureType()),
                    () -> assertEquals(Optional.of("Decoded parameter-name delimiter ';' at position 1"),
                            rawSemicolon.getDetail()),
                    () -> assertEquals(Optional.of("Decoded parameter-name delimiter ';' at position 1"),
                            encodedSemicolon.getDetail()),
                    () -> assertEquals(UrlSecurityFailureType.INVALID_CHARACTER, rawAmpersand.getFailureType()),
                    () -> assertEquals(UrlSecurityFailureType.INVALID_CHARACTER, encodedAmpersand.getFailureType()),
                    () -> assertEquals(Optional.of("Decoded parameter-name delimiter '&' at position 1"),
                            rawAmpersand.getDetail()),
                    () -> assertEquals(Optional.of("Decoded parameter-name delimiter '&' at position 1"),
                            encodedAmpersand.getDetail()));
        }

        @Test
        @DisplayName("(c) negative control: a parameter VALUE carries the delimiter in either spelling")
        void parameterValueAcceptsDelimiterInBothSpellings() {
            DecodingStage valueDecoder = new DecodingStage(defaultConfig, ValidationType.PARAMETER_VALUE);

            // The rule above is name-only by design: ';' and '&' are ordinary form content inside a
            // parameter value. The control proves the scoping does not itself introduce a
            // divergence -- both spellings return the identical value.
            assertAll("a parameter value accepts the delimiter in both spellings",
                    () -> assertEquals("a;b", valueDecoder.validate("a;b").orElseThrow()),
                    () -> assertEquals("a;b", valueDecoder.validate("a%3Bb").orElseThrow()),
                    () -> assertEquals("a&b", valueDecoder.validate("a&b").orElseThrow()),
                    () -> assertEquals("a&b", valueDecoder.validate("a%26b").orElseThrow()));
        }
    }

    /**
     * Invisible code points are rejected after decoding, in the same class as combining marks.
     *
     * <p>{@link Character#isISOControl(int)} covers category {@code Cc} only, so before this rule
     * a decoded {@code U+202E} RLO, {@code U+200B} ZWSP, {@code U+FEFF} BOM or {@code U+00A0} NBSP
     * passed in a URL path despite enabling exactly the visual-spoofing class the combining-mark
     * rule exists to stop. The rule is unconditional, so {@code lenient()} reaches the same verdict
     * (ADR-0017).</p>
     */
    @Nested
    @DisplayName("Decoded invisible characters are rejected under every preset")
    class DecodedInvisibleCharacters {

        private final SecurityConfiguration lenient = SecurityConfiguration.lenient();

        /**
         * @return the encoded spelling and a label, for each invisible code point the rule adds.
         */
        static Stream<Arguments> invisibleCodePoints() {
            return Stream.of(
                    Arguments.of("%E2%80%AE", "U+202E RIGHT-TO-LEFT OVERRIDE (Cf)"),
                    Arguments.of("%E2%80%8B", "U+200B ZERO WIDTH SPACE (Cf)"),
                    Arguments.of("%EF%BB%BF", "U+FEFF BYTE ORDER MARK (Cf)"),
                    Arguments.of("%C2%A0", "U+00A0 NO-BREAK SPACE (Zs)"));
        }

        @ParameterizedTest
        @MethodSource("invisibleCodePoints")
        @DisplayName("a decoded invisible character in a URL path is rejected under defaults and lenient")
        void shouldRejectDecodedInvisibleCharactersInPath(String encoded, String description) {
            for (SecurityConfiguration preset : new SecurityConfiguration[]{defaultConfig, lenient}) {
                DecodingStage decoder = new DecodingStage(preset, ValidationType.URL_PATH);

                UrlSecurityException exception = assertThrows(UrlSecurityException.class,
                        () -> decoder.validate("/api/a" + encoded + "b"),
                        description + " must be rejected under " + preset);

                assertEquals(UrlSecurityFailureType.INVALID_CHARACTER, exception.getFailureType(),
                        description + " is an invisible-character rejection, not a control-character one");
                assertEquals(ValidationType.URL_PATH, exception.getValidationType());
                assertTrue(exception.getDetail().orElse("").contains("Decoded invisible character"),
                        "Detail must name the rule: " + exception.getDetail().orElse(""));
            }
        }

        @Test
        @DisplayName("negative control: ASCII SP is not caught by the invisible-character rule")
        void shouldNotTreatAsciiSpaceAsInvisible() {
            DecodingStage valueDecoder = new DecodingStage(defaultConfig, ValidationType.PARAMETER_VALUE);

            // ASCII SP is ordinary form content and keeps its existing per-type treatment; only
            // Zs code points ABOVE ASCII are invisible-spoofing candidates.
            assertEquals("a b", valueDecoder.validate("a%20b").orElseThrow());
        }
    }

    /**
     * A decoded C1 control (0x80-0x9F) must be rejected regardless of {@code allowControlCharacters},
     * mirroring the unconditional raw-form guarantee in
     * {@link CharacterValidationStage#isCharacterAllowed}. Before this rule, a percent-encoded C1
     * byte such as {@code %C2%85} (U+0085 NEL) reached {@code URL_PATH} unrejected once
     * {@code allowControlCharacters(true)} was configured, because the wire-form character stage
     * never inspects what a percent-encoding decodes to and the decoded-character check deferred
     * to the flag for {@code URL_PATH}. That let the encoded spelling of a C1 byte outrank its raw
     * spelling - the raw-versus-encoded asymmetry class ADR-0017 exists to close - so the fix is
     * pinned under BOTH {@code defaults()} and {@code lenient()}.
     */
    @Nested
    @DisplayName("Decoded C1 controls are rejected unconditionally, under every preset")
    class DecodedC1ControlsAreUnconditional {

        private final SecurityConfiguration lenient = SecurityConfiguration.lenient();

        @ParameterizedTest
        @DisplayName("a decoded C1 control in a URL path is rejected under defaults and lenient (allowControlCharacters=true)")
        @ValueSource(strings = {"%C2%80", "%C2%85", "%C2%9F"})
        void shouldRejectDecodedC1ControlInPathUnderEveryPreset(String encodedControl) {
            for (SecurityConfiguration preset : new SecurityConfiguration[]{defaultConfig, lenient}) {
                DecodingStage decoder = new DecodingStage(preset, ValidationType.URL_PATH);

                UrlSecurityException exception = assertThrows(UrlSecurityException.class,
                        () -> decoder.validate("/a" + encodedControl + "b"),
                        encodedControl + " must be rejected under " + preset
                                + " - allowControlCharacters must not relax the C1 range");

                assertEquals(UrlSecurityFailureType.CONTROL_CHARACTERS, exception.getFailureType());
                assertEquals(ValidationType.URL_PATH, exception.getValidationType());
            }
        }

        @Test
        @DisplayName("negative control: a C0 control (ESC/BS) still survives decoding when explicitly allowed")
        void shouldStillAcceptC0ControlsWhenAllowed() {
            // The C1 fix must not widen to swallow the pre-existing, deliberately configurable
            // C0 carve-out this same method grants for URL_PATH under allowControlCharacters(true).
            DecodingStage decoder = new DecodingStage(lenient, ValidationType.URL_PATH);

            String expected = "/a" + (char) 0x1B + (char) 0x08 + "b";

            assertEquals(expected, decoder.validate("/a%1B%08b").orElseThrow(),
                    "ESC (0x1B) and BS (0x08) are C0, not C1, and must still be governed by "
                            + "allowControlCharacters");
        }
    }

    /**
     * The decoded structural-delimiter rule is scoped to exactly one character on exactly one
     * validation type: {@code #} in a {@code PARAMETER_NAME}.
     *
     * <p>The first test is the regression that scoping produces. The rest are negative controls
     * that pin the scope, so a future widening cannot land silently: each names the stage that
     * actually owns the verdict for the delimiter it exercises.</p>
     */
    @Nested
    @DisplayName("The decoded structural-delimiter rule is scoped to '#' in a parameter name")
    class DecodedStructuralDelimiterScope {

        private final SecurityConfiguration lenient = SecurityConfiguration.lenient();

        @Test
        @DisplayName("'%23' in a parameter name is rejected after decoding, under defaults and lenient")
        void shouldRejectDecodedHashInParameterName() {
            // '#' terminates the query component, so a decoded '#' in a structural parameter name
            // re-parses the query exactly as a decoded '&' would. The raw counterpart is asserted
            // by CharacterValidationStageTest.shouldRejectRawHashInParameterName, and both reach
            // INVALID_CHARACTER.
            for (SecurityConfiguration preset : new SecurityConfiguration[]{defaultConfig, lenient}) {
                DecodingStage nameDecoder = new DecodingStage(preset, ValidationType.PARAMETER_NAME);

                UrlSecurityException exception = assertThrows(UrlSecurityException.class,
                        () -> nameDecoder.validate("na%23me"), "rejected under " + preset);

                assertEquals(UrlSecurityFailureType.INVALID_CHARACTER, exception.getFailureType());
                assertEquals(ValidationType.PARAMETER_NAME, exception.getValidationType());
                assertEquals(Optional.of("Decoded parameter-name delimiter '#' at position 2"),
                        exception.getDetail());
            }
        }

        @Test
        @DisplayName("negative control: '%5B'/'%5D' in a URL path decode to brackets and are accepted here")
        void shouldAcceptDecodedBracketsInPath() {
            DecodingStage decoder = new DecodingStage(defaultConfig, ValidationType.URL_PATH);

            // A percent-encoded bracket is RFC 3986's own carriage mechanism, and
            // LegitimateSpecialCharactersDatabase declares '/array/items%5B0%5D' legitimate.
            assertEquals("/array/items[0]", decoder.validate("/array/items%5B0%5D").orElseThrow());
        }

        @Test
        @DisplayName("negative control: '/array/items%5B0%5D' is accepted end-to-end by the path pipeline")
        void shouldAcceptEncodedBracketsThroughThePathPipeline() {
            URLPathValidationPipeline pipeline =
                    new URLPathValidationPipeline(defaultConfig, new SecurityEventCounter());

            assertEquals("/array/items[0]", pipeline.validate("/array/items%5B0%5D").orElseThrow(),
                    "matching LegitimateSpecialCharactersDatabase, which declares this path legitimate");
        }

        @ParameterizedTest
        @ValueSource(strings = {"%3F", "%23"})
        @DisplayName("negative control: '%3F'/'%23' in a URL path pass this stage and are NormalizationStage's verdict")
        void shouldLeaveDecodedComponentDelimitersToNormalizationStage(String encoded) {
            DecodingStage decoder = new DecodingStage(defaultConfig, ValidationType.URL_PATH);
            NormalizationStage normalizer = new NormalizationStage(defaultConfig, ValidationType.URL_PATH);

            // This stage passes the value through; the component-delimiter rule belongs to
            // NormalizationStage, which runs immediately after it, and rejecting here would
            // silently retype a verdict that stage owns.
            String decoded = decoder.validate("/api/a" + encoded + "b").orElseThrow();

            UrlSecurityException exception = assertThrows(UrlSecurityException.class,
                    () -> normalizer.validate(decoded));

            assertEquals(UrlSecurityFailureType.INVALID_CHARACTER, exception.getFailureType());
            assertTrue(exception.getDetail().isPresent());
            assertTrue(exception.getDetail().get().contains("component delimiter"),
                    "NormalizationStage owns this verdict: " + exception.getDetail().get());
        }

        @Test
        @DisplayName("negative control: an admitted '%5C' in a URL path passes this stage and is PatternMatchingStage's verdict")
        void shouldLeaveDecodedBackslashToPatternMatchingStage() {
            // The decoded-character rules of this stage do not forbid a backslash. What rejects
            // '%5C' under defaults() is the encoded-path-separator policy (ADR-0029), so the
            // control is run on configurations that admit the separator.
            DecodingStage decoder = new DecodingStage(defaultConfig.withEncodedPathSeparators(true),
                    ValidationType.URL_PATH);

            assertEquals("/api/\\windows\\system32\\config",
                    decoder.validate("/api/%5cwindows%5csystem32%5cconfig").orElseThrow(),
                    "the decoded backslash passes this stage untouched");

            URLPathValidationPipeline paranoidPipeline = new URLPathValidationPipeline(
                    SecurityConfiguration.paranoid().withEncodedPathSeparators(true), new SecurityEventCounter());

            UrlSecurityException exception = assertThrows(UrlSecurityException.class,
                    () -> paranoidPipeline.validate("/api/%5cwindows%5csystem32%5cconfig"));

            assertEquals(UrlSecurityFailureType.SUSPICIOUS_PATTERN_DETECTED, exception.getFailureType(),
                    "the post-normalization PatternMatchingStage owns the Windows-path verdict");
        }

        @ParameterizedTest
        @ValueSource(strings = {"%3F", "%23", "%5B", "%5D", "%5C", "%20", "%26", "%3D", "%3B", "%2F"})
        @DisplayName("negative control: every delimiter is ordinary form content inside a parameter VALUE")
        void shouldAcceptEveryDelimiterInParameterValue(String encoded) {
            DecodingStage valueDecoder = new DecodingStage(defaultConfig, ValidationType.PARAMETER_VALUE);

            // A parameter value is not structural, so rejecting any of these would collaterally
            // break ordinary form data - a hex colour '%23', array notation '%5B'/'%5D', a space
            // '%20' and the widened '%2F' all travel here legitimately.
            var result = valueDecoder.validate("a" + encoded + "b");
            assertTrue(result.isPresent(), encoded + " should be accepted in a parameter value");
        }
    }

    /**
     * No exception field ever renders a raw control character from attacker-controlled input.
     *
     * <p>{@code UrlSecurityException#getMessage()} is what callers log, so a raw CR or LF
     * reaching {@code detail} or {@code sanitizedInput} is a log-forging primitive
     * (CWE-117 / CWE-93). Two throw sites carried one before: the malformed-escape branch
     * copied three raw characters of the still-encoded input into its message, and the
     * surviving-encoding branch attached the decoded value before the decoded-character
     * validation had cleared it.</p>
     */
    @Nested
    @DisplayName("Exception fields never carry a raw control character")
    class ExceptionFieldsNeverCarryRawControlCharacters {

        @Test
        @DisplayName("a malformed escape whose hex digits are CR/LF is reported without them")
        void malformedEscapeWithControlCharactersIsRenderedEscaped() {
            UrlSecurityException thrown = assertThrows(UrlSecurityException.class,
                    () -> pathDecoder.validate("/a%\r\nb"));

            assertEquals(UrlSecurityFailureType.INVALID_ENCODING, thrown.getFailureType());
            String detail = thrown.getDetail().orElseThrow();
            assertFalse(detail.contains("\r"), "detail must not render a raw CR: " + detail);
            assertFalse(detail.contains("\n"), "detail must not render a raw LF: " + detail);
            assertTrue(detail.contains("U+000D"),
                    "detail must name the offending character in escaped form: " + detail);
        }

        @Test
        @DisplayName("an input that both survives decoding and decodes to CRLF is rejected on the control-character rule")
        void survivingEncodingWithDecodedCrlfIsRejectedBeforeSanitizedInputIsAttached() {
            UrlSecurityException thrown = assertThrows(UrlSecurityException.class,
                    () -> pathDecoder.validate("/%0D%0A%25%32%66"));

            assertEquals(UrlSecurityFailureType.CONTROL_CHARACTERS, thrown.getFailureType());
            assertTrue(thrown.getSanitizedInput().isEmpty(),
                    "the decoded value must not be attached before the character rule has cleared it");
        }

        @Test
        @DisplayName("a surviving encoding layer with no control character still reports DOUBLE_ENCODING")
        void survivingEncodingWithoutControlCharacterKeepsItsVerdict() {
            UrlSecurityException thrown = assertThrows(UrlSecurityException.class,
                    () -> pathDecoder.validate("/%25%32%66"));

            assertEquals(UrlSecurityFailureType.DOUBLE_ENCODING, thrown.getFailureType());
            assertEquals("/%2f", thrown.getSanitizedInput().orElseThrow());
        }
    }

    /**
     * A compatibility digit is never an escape digit, and never assembles one.
     *
     * <p>Both shapes were found by the PR review of this change. {@code Character.digit} reads
     * every Unicode digit form, so {@code %} followed by U+FF12 U+FF26 decoded straight to
     * {@code '/'}; and the decoded text {@code "%\uFF12\uFF26"} carries no ASCII hex, so the
     * surviving-encoding check missed it while NFKC then folded it to a live {@code "%2F"} in
     * the returned value. The percent count is unchanged by that fold, so the structural-fold
     * check does not see it either.</p>
     */
    @Nested
    @DisplayName("Fullwidth hex characters never form or assemble a percent escape")
    class FullwidthHexNeverFormsAnEscape {

        @Test
        @DisplayName("a fullwidth-spelled escape is malformed, not a decoded separator")
        void fullwidthEscapeDigitsAreRejected() {
            UrlSecurityException thrown = assertThrows(UrlSecurityException.class,
                    () -> pathDecoder.validate("/a%\uFF12\uFF26b"));

            assertEquals(UrlSecurityFailureType.INVALID_ENCODING, thrown.getFailureType());
        }

        @Test
        @DisplayName("an escape assembled by the NFKC fold is rejected in the returned value")
        void normalizationAssembledEscapeIsRejected() {
            UrlSecurityException thrown = assertThrows(UrlSecurityException.class,
                    () -> pathDecoder.validate("/%25%EF%BC%92%EF%BC%A6"));

            assertEquals(UrlSecurityFailureType.DOUBLE_ENCODING, thrown.getFailureType());
        }

        @Test
        @DisplayName("the assembled escape is rejected under lenient() too, which returns the unfolded form")
        void normalizationAssembledEscapeIsRejectedUnderLenient() {
            DecodingStage lenientDecoder =
                    new DecodingStage(SecurityConfiguration.lenient(), ValidationType.URL_PATH);

            UrlSecurityException thrown = assertThrows(UrlSecurityException.class,
                    () -> lenientDecoder.validate("/%25%EF%BC%92%EF%BC%A6"));

            assertEquals(UrlSecurityFailureType.DOUBLE_ENCODING, thrown.getFailureType(),
                    "the fold is computed for every preset, so the verdict must not depend on "
                            + "which form normalizeUnicode() selects for return");
        }
    }

    // Architectural decision: Application-layer encodings (HTML entities, JS escapes, Base64)
    // are handled by higher application layers where they have proper context.

    /**
     * The regression and raw-versus-encoded symmetry matrix for
     * {@code allowLineBreaksInParameterValues}.
     *
     * <p>The matrix is deliberately built from paired positive and negative controls: every
     * rejection below is matched by an admission that proves the rejection came from this flag and
     * not from an unrelated gate, and every scope claim is asserted outright rather than inferred
     * from the absence of a regression.</p>
     */
    @Nested
    @DisplayName("allowLineBreaksInParameterValues regression and symmetry matrix")
    class LineBreakOptOutMatrix {

        /**
         * The five encoded line-break spellings the flag governs: CR alone, LF alone, the CRLF
         * pair, the pair surrounded by form-decoded spaces, and a pair embedded between ordinary
         * characters so a leading- or trailing-position-only bug cannot pass.
         */
        private static final String[] ENCODED_LINE_BREAKS = {"%0D", "%0A", "%0D%0A", "+%0D%0A+", "a%0Db"};

        private SecurityConfiguration strictBasedWithFlag(boolean allowLineBreaks) {
            return strictEquivalentBuilder()
                    .allowLineBreaksInParameterValues(allowLineBreaks)
                    .build();
        }

        private SecurityConfiguration lenientBasedWithFlag(boolean allowLineBreaks) {
            return SecurityConfiguration.builder()
                    .allowDoubleEncoding(true)
                    .encoding(false, true, true, false)
                    .failOnSuspiciousPatterns(false)
                    .allowLineBreaksInParameterValues(allowLineBreaks)
                    .build();
        }

        // (1) Both-preset rule (ADR-0017): the verdict must not depend on which base preset the
        // opt-in is layered onto, so running both bases is the point of this test.
        @Test
        @DisplayName("every encoded line break is rejected under a strict-based AND a lenient-based opt-out")
        void encodedLineBreaksAreRejectedUnderBothBasePresets() {
            for (SecurityConfiguration config : new SecurityConfiguration[]{
                    strictBasedWithFlag(false), lenientBasedWithFlag(false)}) {
                DecodingStage decoder = new DecodingStage(config, ValidationType.PARAMETER_VALUE);

                for (String input : ENCODED_LINE_BREAKS) {
                    UrlSecurityException exception = assertThrows(UrlSecurityException.class,
                            () -> decoder.validate(input),
                            "decoded line break must be rejected for '" + input + "' under " + config);
                    assertEquals(UrlSecurityFailureType.CONTROL_CHARACTERS, exception.getFailureType(),
                            "failure type must be CONTROL_CHARACTERS for '" + input + "'");
                }
            }
        }

        // (2) Default-preserving positive control: without it, the rejections above could come
        // from any unrelated gate rather than from this flag.
        @Test
        @DisplayName("the same inputs are admitted when the flag is left at its true default")
        void encodedLineBreaksAreAdmittedWhenTheFlagIsTrue() {
            for (SecurityConfiguration config : new SecurityConfiguration[]{
                    strictBasedWithFlag(true), lenientBasedWithFlag(true)}) {
                DecodingStage decoder = new DecodingStage(config, ValidationType.PARAMETER_VALUE);

                for (String input : ENCODED_LINE_BREAKS) {
                    assertTrue(decoder.validate(input).isPresent(),
                            "'" + input + "' must stay admitted while the flag is true under " + config);
                }
            }
        }

        @Test
        @DisplayName("defaults() and lenient() admit the same inputs unmodified")
        void balancedAndPermissivePresetsAdmitEncodedLineBreaks() {
            for (SecurityConfiguration preset : new SecurityConfiguration[]{
                    SecurityConfiguration.defaults(), SecurityConfiguration.lenient()}) {
                DecodingStage decoder = new DecodingStage(preset, ValidationType.PARAMETER_VALUE);

                for (String input : ENCODED_LINE_BREAKS) {
                    assertTrue(decoder.validate(input).isPresent(),
                            "the form-data carve-out must hold: '" + input + "' under " + preset);
                }
            }
        }

        // ADR-0026: the hardened presets close the carve-out as shipped.
        @Test
        @DisplayName("strict() and paranoid() reject the same inputs as shipped")
        void hardenedPresetsRejectEncodedLineBreaks() {
            for (SecurityConfiguration preset : new SecurityConfiguration[]{
                    SecurityConfiguration.strict(), SecurityConfiguration.paranoid()}) {
                DecodingStage decoder = new DecodingStage(preset, ValidationType.PARAMETER_VALUE);

                for (String input : ENCODED_LINE_BREAKS) {
                    UrlSecurityException exception = assertThrows(UrlSecurityException.class,
                            () -> decoder.validate(input),
                            "a hardened preset must reject '" + input + "' under " + preset);
                    assertEquals(UrlSecurityFailureType.CONTROL_CHARACTERS, exception.getFailureType());
                }
            }
        }

        // (3) Raw-versus-encoded symmetry - the asymmetry this plan exists to close. The raw arm
        // is asserted through CharacterValidationStage and the encoded arm through DecodingStage,
        // so the test states the two-stage symmetry rather than asserting one stage twice.
        @Test
        @DisplayName("a raw CR/LF and its encoded spelling reach the same verdict once the flag is false")
        void rawAndEncodedLineBreaksAgreeUnderTheOptOut() {
            SecurityConfiguration config = strictBasedWithFlag(false);
            CharacterValidationStage rawStage =
                    new CharacterValidationStage(config, ValidationType.PARAMETER_VALUE);
            DecodingStage encodedStage = new DecodingStage(config, ValidationType.PARAMETER_VALUE);

            assertAll("raw and encoded line breaks agree",
                    () -> assertEquals(UrlSecurityFailureType.CONTROL_CHARACTERS,
                            assertThrows(UrlSecurityException.class, () -> rawStage.validate("a\rb"))
                                    .getFailureType(),
                            "raw CR is rejected on the wire form"),
                    () -> assertEquals(UrlSecurityFailureType.CONTROL_CHARACTERS,
                            assertThrows(UrlSecurityException.class, () -> encodedStage.validate("a%0Db"))
                                    .getFailureType(),
                            "the %0D spelling must not buy a softer verdict than the raw byte"),
                    () -> assertEquals(UrlSecurityFailureType.CONTROL_CHARACTERS,
                            assertThrows(UrlSecurityException.class, () -> rawStage.validate("a\nb"))
                                    .getFailureType(),
                            "raw LF is rejected on the wire form"),
                    () -> assertEquals(UrlSecurityFailureType.CONTROL_CHARACTERS,
                            assertThrows(UrlSecurityException.class, () -> encodedStage.validate("a%0Ab"))
                                    .getFailureType(),
                            "the %0A spelling must not buy a softer verdict than the raw byte"));
        }

        // (4) TAB negative control: TAB terminates nothing and splits no header, so it must stay
        // admitted in both flag positions. Without this the flag could pass by rejecting all form
        // whitespace indiscriminately.
        @Test
        @DisplayName("TAB stays admitted in a parameter value in both flag positions")
        void tabIsNeverGatedByTheFlag() {
            for (boolean allowLineBreaks : new boolean[]{true, false}) {
                DecodingStage decoder = new DecodingStage(
                        strictBasedWithFlag(allowLineBreaks), ValidationType.PARAMETER_VALUE);

                assertEquals("a\tb", decoder.validate("a%09b").orElseThrow(),
                        "TAB must survive with allowLineBreaksInParameterValues=" + allowLineBreaks);
            }
        }

        // (5) Scope non-leakage, asserted explicitly rather than inferred from the absence of a
        // regression elsewhere.
        @Test
        @DisplayName("BODY keeps the unconditional carve-out - the flag has no lever there")
        void bodyStillAdmitsEncodedLineBreaksWithTheFlagOff() {
            DecodingStage bodyDecoder =
                    new DecodingStage(strictBasedWithFlag(false), ValidationType.BODY);

            assertEquals("a\r\nb", bodyDecoder.validate("a%0D%0Ab").orElseThrow(),
                    "a form-encoded body carries line breaks by construction and has no opt-out");
        }

        @Test
        @DisplayName("no other validation type's verdict moves with the flag")
        void otherValidationTypesAreUnaffectedByTheFlag() {
            for (ValidationType type : new ValidationType[]{
                    ValidationType.PARAMETER_NAME, ValidationType.HEADER_NAME, ValidationType.HEADER_VALUE,
                    ValidationType.COOKIE_NAME, ValidationType.COOKIE_VALUE}) {
                DecodingStage withFlagOn =
                        new DecodingStage(strictBasedWithFlag(true), type);
                DecodingStage withFlagOff =
                        new DecodingStage(strictBasedWithFlag(false), type);

                assertEquals(verdictOf(withFlagOn, "a%0D%0Ab"), verdictOf(withFlagOff, "a%0D%0Ab"),
                        "the flag must not move the CRLF verdict for " + type);
                assertEquals(verdictOf(withFlagOn, "a%0Db"), verdictOf(withFlagOff, "a%0Db"),
                        "the flag must not move the CR verdict for " + type);
            }
        }

        /**
         * Reduces a stage's outcome for one input to a comparable token: either the failure type it
         * rejected with, or the value it admitted.
         */
        private String verdictOf(DecodingStage stage, String input) {
            try {
                return "admitted:" + stage.validate(input).orElse("<empty>");
            } catch (UrlSecurityException e) {
                return "rejected:" + e.getFailureType();
            }
        }

        // (6) The accepted counter-asymmetry, pinned here so it is not rediscovered later as a
        // bug report: with control characters allowed but line breaks opted out of, the encoded
        // spelling is STRICTER than the raw one. That combination is a deliberate instruction
        // ("permit control characters, but never a line break in a parameter value"), not a defect.
        @Test
        @DisplayName("allowControlCharacters(true) with the opt-out makes the encoded form stricter than the raw form")
        void documentedCounterAsymmetryIsAccepted() {
            SecurityConfiguration config = SecurityConfiguration.builder()
                    .allowControlCharacters(true)
                    .normalizeUnicode(false)
                    .allowLineBreaksInParameterValues(false)
                    .build();

            DecodingStage decoder = new DecodingStage(config, ValidationType.PARAMETER_VALUE);

            UrlSecurityException thrown = assertThrows(UrlSecurityException.class,
                    () -> decoder.validate("a%0Db"));
            assertEquals(UrlSecurityFailureType.CONTROL_CHARACTERS, thrown.getFailureType());

            assertEquals("a\rb",
                    new CharacterValidationStage(config, ValidationType.PARAMETER_VALUE)
                            .validate("a\rb").orElseThrow(),
                    "the raw CR is admitted by allowControlCharacters - the resulting "
                            + "encoded-stricter-than-raw combination is accepted, not a defect");
        }

        // (7) Normalization re-check, honestly scoped. No input NORMALIZES INTO a CR or LF - a
        // test claiming to exercise that path would be vacuous - so what is asserted here is the
        // reachable case: a value that both changes under NFC and carries a decoded CR.
        @Test
        @DisplayName("a value that both folds under NFC and carries a decoded CR is still rejected")
        void normalizingValueCarryingADecodedCarriageReturnIsRejected() {
            DecodingStage decoder = new DecodingStage(
                    strictBasedWithFlag(false), ValidationType.PARAMETER_VALUE);

            // U+212B ANGSTROM SIGN folds to U+00C5 under NFC, so the decoded form does change.
            UrlSecurityException thrown = assertThrows(UrlSecurityException.class,
                    () -> decoder.validate("%E2%84%AB%0D"));

            assertEquals(UrlSecurityFailureType.CONTROL_CHARACTERS, thrown.getFailureType(),
                    "the control-character rule must not be bypassed by a normalizing value");
        }
    }

    /**
     * The encoded-path-separator policy (ADR-0029) as this stage enforces it. The pipeline-level
     * behaviour under each preset is the subject of {@code EncodedPathSeparatorAttackTest}; these
     * tests pin what is visible only at the stage: the scope by validation type and the order of
     * the verdicts.
     */
    @Nested
    @DisplayName("Encoded path separator policy")
    class EncodedPathSeparatorPolicy {

        @ParameterizedTest
        @ValueSource(strings = {"/files/a%2Fb", "/files/a%2fb", "/files/a%5Cb", "/files/a%5cb", "/files/a%2F",
                "/%2Ffiles", "/files/a%2Fb%5Cc"})
        @DisplayName("a URL path with an encoded separator is rejected when the configuration does not admit it")
        void shouldRejectEncodedSeparatorInPath(String path) {
            UrlSecurityException exception = assertThrows(UrlSecurityException.class,
                    () -> pathDecoder.validate(path));

            assertAll(
                    () -> assertEquals(UrlSecurityFailureType.ENCODED_PATH_SEPARATOR, exception.getFailureType()),
                    () -> assertEquals(ValidationType.URL_PATH, exception.getValidationType()),
                    () -> assertEquals(path, exception.getOriginalInput()),
                    () -> assertTrue(exception.getDetail().orElse("").contains("Percent-encoded path separator"),
                            "the detail names the cause: " + exception.getDetail()));
        }

        @Test
        @DisplayName("the detail reports how many separators decoding would add")
        void shouldReportTheNumberOfHiddenSeparators() {
            UrlSecurityException exception = assertThrows(UrlSecurityException.class,
                    () -> pathDecoder.validate("/product/ABC%2F123%2FXL"));

            assertEquals(Optional.of("Percent-encoded path separator (%2F or %5C) in URL path: "
                    + "decoding would add 2 separator(s) to the path"), exception.getDetail());
        }

        @Test
        @DisplayName("an admitting configuration decodes the separator")
        void shouldDecodeEncodedSeparatorWhenAdmitted() {
            assertAll(
                    () -> assertEquals("/files/a/b",
                            separatorAdmittingPathDecoder.validate("/files/a%2Fb").orElseThrow()),
                    () -> assertEquals("/files/a\\b",
                            separatorAdmittingPathDecoder.validate("/files/a%5Cb").orElseThrow()));
        }

        @ParameterizedTest
        @ValueSource(strings = {"/files/a/b", "/files/a%20b", "/files/a%2Eb", "/files/a%3Db", "/files/2F5C"})
        @DisplayName("a path whose escapes decode to no separator is not affected")
        void shouldLeavePathsWithoutEncodedSeparatorAlone(String path) {
            assertTrue(pathDecoder.validate(path).isPresent());
        }

        @ParameterizedTest
        @ValueSource(strings = {"PARAMETER_NAME", "PARAMETER_VALUE", "BODY"})
        @DisplayName("the policy is scoped to URL_PATH: every other decoded component keeps the separator as data")
        void shouldNotApplyOutsideUrlPath(String validationType) {
            DecodingStage decoder = new DecodingStage(defaultConfig, ValidationType.valueOf(validationType));

            assertAll(
                    () -> assertEquals("a/b", decoder.validate("a%2Fb").orElseThrow()),
                    () -> assertEquals("a\\b", decoder.validate("a%5Cb").orElseThrow()));
        }

        @ParameterizedTest
        @ValueSource(strings = {
                // the nested spelling %25%32%66 decodes to a literal "%2f" next to the decoded slash
                "/files/a%2Fb%25%32%66",
                // '%' plus two fullwidth digits, which the NFKC fold assembles into "%2F"
                "/files/a%2Fb%25%EF%BC%92%EF%BC%A6"})
        @DisplayName("a second encoding layer next to the separator is reported as double encoding")
        void shouldReportSurvivingEncodingLayerAsDoubleEncoding(String path) {
            // Neither spelling carries the wire-form %25XX, so both pass the first gate and are
            // caught only by the checks on the decoded and on the normalized output. Those
            // verdicts must not be overtaken by the separator policy.
            UrlSecurityException exception = assertThrows(UrlSecurityException.class,
                    () -> pathDecoder.validate(path));

            assertEquals(UrlSecurityFailureType.DOUBLE_ENCODING, exception.getFailureType());
        }

        @Test
        @DisplayName("a more specific verdict next to the separator stays authoritative")
        void shouldKeepMoreSpecificVerdicts() {
            UrlSecurityException nullByte = assertThrows(UrlSecurityException.class,
                    () -> pathDecoder.validate("/files/a%2Fb%00"));
            UrlSecurityException doubleEncoding = assertThrows(UrlSecurityException.class,
                    () -> pathDecoder.validate("/files/a%2Fb%252Fc"));
            UrlSecurityException invalidEncoding = assertThrows(UrlSecurityException.class,
                    () -> pathDecoder.validate("/files/a%2Fb%zz"));

            assertAll(
                    () -> assertEquals(UrlSecurityFailureType.NULL_BYTE_INJECTION, nullByte.getFailureType()),
                    () -> assertEquals(UrlSecurityFailureType.DOUBLE_ENCODING, doubleEncoding.getFailureType()),
                    () -> assertEquals(UrlSecurityFailureType.INVALID_ENCODING, invalidEncoding.getFailureType()));
        }
    }

    /**
     * The path-parameter policy (ADR-0030): a {@code ;} in the decoded URL path is rejected unless
     * the configuration admits path parameters. It runs on the decoded value, so the literal and
     * the encoded spelling cannot receive different verdicts (ADR-0017).
     */
    @Nested
    @DisplayName("Path parameter policy")
    class PathParameterPolicy {

        @ParameterizedTest
        @ValueSource(strings = {"/api;x=1/admin", "/api%3Bx=1/admin", "/api%3bx=1/admin", "/a;jsessionid=1/b", "/api;",
                ";"})
        @DisplayName("a semicolon in the decoded path is rejected as a matrix parameter, in either spelling")
        void shouldRejectAPathParameterInEitherSpelling(String path) {
            UrlSecurityException exception = assertThrows(UrlSecurityException.class,
                    () -> pathDecoder.validate(path));

            assertAll(
                    () -> assertEquals(UrlSecurityFailureType.MATRIX_PARAMETER_DETECTED, exception.getFailureType()),
                    () -> assertEquals(ValidationType.URL_PATH, exception.getValidationType()),
                    () -> assertEquals(path, exception.getOriginalInput()),
                    () -> assertTrue(exception.getDetail().orElse("").startsWith("Path parameter separator ';' at position "),
                            "the detail names the position in the decoded path: " + exception.getDetail()));
        }

        @Test
        @DisplayName("the reported position is that of the semicolon in the decoded path")
        void shouldReportThePositionInTheDecodedPath() {
            UrlSecurityException exception = assertThrows(UrlSecurityException.class,
                    () -> pathDecoder.validate("/a%20b%3Bx"));

            assertEquals(Optional.of("Path parameter separator ';' at position 4 of the decoded URL path"),
                    exception.getDetail());
        }

        @Test
        @DisplayName("a configuration that admits path parameters returns the path with the semicolon decoded")
        void shouldAdmitAPathParameterWhenConfigured() {
            assertAll(
                    () -> assertEquals(Optional.of("/api;x=1/admin"), entityPathDecoder.validate("/api;x=1/admin")),
                    () -> assertEquals(Optional.of("/api;x=1/admin"), entityPathDecoder.validate("/api%3Bx=1/admin")),
                    () -> assertEquals(Optional.of("/api;x=1/admin"), entityPathDecoder.validate("/api%3bx=1/admin")));
        }

        @Test
        @DisplayName("the policy applies to a URL path only")
        void shouldLeaveOtherValidationTypesAlone() {
            DecodingStage parameterDecoder = new DecodingStage(defaultConfig, ValidationType.PARAMETER_VALUE);
            DecodingStage headerDecoder = new DecodingStage(defaultConfig, ValidationType.HEADER_VALUE);

            assertAll(
                    () -> assertEquals(Optional.of("a;b"), parameterDecoder.validate("a%3Bb")),
                    () -> assertEquals(Optional.of("a;b"), parameterDecoder.validate("a;b")),
                    () -> assertEquals(Optional.of("text/html; charset=utf-8"),
                            headerDecoder.validate("text/html; charset=utf-8")));
        }

        @Test
        @DisplayName("a more specific verdict next to the path parameter stays authoritative")
        void shouldKeepMoreSpecificVerdicts() {
            UrlSecurityException nullByte = assertThrows(UrlSecurityException.class,
                    () -> pathDecoder.validate("/api;x=1/admin%00"));
            UrlSecurityException doubleEncoding = assertThrows(UrlSecurityException.class,
                    () -> pathDecoder.validate("/api%253Bx=1/admin"));
            UrlSecurityException invalidEncoding = assertThrows(UrlSecurityException.class,
                    () -> pathDecoder.validate("/api;x=1/admin%zz"));

            assertAll(
                    () -> assertEquals(UrlSecurityFailureType.NULL_BYTE_INJECTION, nullByte.getFailureType()),
                    () -> assertEquals(UrlSecurityFailureType.DOUBLE_ENCODING, doubleEncoding.getFailureType()),
                    () -> assertEquals(UrlSecurityFailureType.INVALID_ENCODING, invalidEncoding.getFailureType()));
        }

        @Test
        @DisplayName("the path-parameter verdict precedes the encoded-separator verdict")
        void shouldReportThePathParameterBeforeTheEncodedSeparator() {
            UrlSecurityException exception = assertThrows(UrlSecurityException.class,
                    () -> pathDecoder.validate("/api;x=1%2Fadmin"));

            assertEquals(UrlSecurityFailureType.MATRIX_PARAMETER_DETECTED, exception.getFailureType());
        }
    }
}
