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
import de.cuioss.http.security.core.UrlSecurityFailureType;
import de.cuioss.http.security.core.ValidationType;
import de.cuioss.http.security.exceptions.UrlSecurityException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Locale;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The one check {@link PatternMatchingStage} applies to a header value: it must not start with a
 * script scheme (ADR-0015), and only where {@code failOnSuspiciousPatterns} says so.
 */
@DisplayName("PatternMatchingStage for HEADER_VALUE")
class HeaderValuePatternStageTest {

    private static PatternMatchingStage stage(SecurityConfiguration config) {
        return new PatternMatchingStage(config, ValidationType.HEADER_VALUE);
    }

    @Test
    @DisplayName("the enforced set is the two script schemes")
    void theSetIsTheScriptSchemes() {
        assertEquals(SecurityDefaults.HEADER_VALUE_SCRIPT_SCHEMES, Set.of("javascript:", "vbscript:"));
    }

    @ParameterizedTest(name = "refuses {0}")
    @ValueSource(strings = {"javascript:alert(1)", "vbscript:msgbox(1)", "JAVASCRIPT:alert(1)", "VbScript:x",
            " javascript:alert(1)", "\tjavascript:alert(1)", "  \t vbscript:x", "java\tscript:alert(1)",
            "java\rscript:alert(1)", "vb\nscript:x", "javascript:"})
    @DisplayName("refuses a value a URL parser reads as a script URI")
    void refusesAScriptScheme(String value) {
        PatternMatchingStage stage = stage(SecurityConfiguration.strict());

        UrlSecurityException exception = assertThrows(UrlSecurityException.class, () -> stage.validate(value));

        String scheme = value.toLowerCase(Locale.ROOT).contains("vb") ? "vbscript:" : "javascript:";
        assertAll(
                () -> assertEquals(UrlSecurityFailureType.SUSPICIOUS_PATTERN_DETECTED, exception.getFailureType()),
                () -> assertEquals(ValidationType.HEADER_VALUE, exception.getValidationType()),
                () -> assertEquals(value, exception.getOriginalInput()),
                () -> assertEquals(Optional.of("Script scheme detected in header value: " + scheme),
                        exception.getDetail()));
    }

    /**
     * Each value is legitimate header content that a path or parameter check would refuse: a
     * traversal sequence in a {@code Referer}, a resource URI, a scheme that is mentioned and
     * not leading. None is decidable as an attack from the header value alone.
     */
    @ParameterizedTest(name = "accepts {0}")
    @ValueSource(strings = {
            "https://example.com/a/../b?file=../../etc/passwd",
            "https://example.com/?next=javascript:alert(1)",
            "data:image/png;base64,iVBORw0KGgo=",
            "file:///srv/export.csv",
            "text/javascript",
            "javascript",
            "x-javascript:alert(1)",
            "Bearer javascript:token",
            "session=..%2f..%2f; path=/etc/",
            "   ",
            "\t",
            "vbscript",
            "j"})
    @DisplayName("accepts what only a path or parameter check refuses")
    void appliesNoPathOrParameterPattern(String value) {
        assertAll(
                () -> assertEquals(Optional.of(value), stage(SecurityConfiguration.strict()).validate(value)),
                () -> assertEquals(Optional.of(value), stage(SecurityConfiguration.paranoid()).validate(value)));
    }

    @Test
    @DisplayName("without failOnSuspiciousPatterns a script scheme passes")
    void theFlagGovernsTheCheck() {
        String value = "javascript:alert(1)";

        assertAll(
                () -> assertEquals(Optional.of(value), stage(SecurityConfiguration.defaults()).validate(value)),
                () -> assertEquals(Optional.of(value), stage(SecurityConfiguration.lenient()).validate(value)));
    }

    @Test
    @DisplayName("under caseSensitiveComparison only the declared lower-case spelling matches")
    void caseSensitiveComparisonNarrowsTheMatch() {
        PatternMatchingStage stage = stage(SecurityConfiguration.builder()
                .failOnSuspiciousPatterns(true).caseSensitiveComparison(true).build());

        assertAll(
                () -> assertThrows(UrlSecurityException.class, () -> stage.validate("javascript:alert(1)")),
                () -> assertEquals(Optional.of("JavaScript:alert(1)"), stage.validate("JavaScript:alert(1)")));
    }

    @Test
    @DisplayName("a header name stays a pass-through")
    void headerNamesAreNotChecked() {
        PatternMatchingStage names = new PatternMatchingStage(SecurityConfiguration.strict(),
                ValidationType.HEADER_NAME);

        assertEquals(Optional.of("javascript:alert(1)"), names.validate("javascript:alert(1)"));
    }

    @Test
    @DisplayName("null and the empty value pass")
    void nullAndEmptyPass() {
        PatternMatchingStage stage = stage(SecurityConfiguration.strict());

        assertAll(
                () -> assertEquals(Optional.empty(), stage.validate(null)),
                () -> assertEquals(Optional.of(""), stage.validate("")));
    }
}
