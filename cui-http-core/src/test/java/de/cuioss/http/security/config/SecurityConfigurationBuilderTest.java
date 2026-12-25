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
package de.cuioss.http.security.config;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Test for {@link SecurityConfigurationBuilder}
 */
class SecurityConfigurationBuilderTest {

    // The default assertions below deliberately compare against the SecurityDefaults MAX_*_DEFAULT
    // constants rather than literal numerals: their contract is that the builder READS those
    // constants. The numerals themselves are pinned independently by SecurityDefaultsTest, so the
    // two suites together still fail if a value drifts.

    @Test
    void shouldCreateBuilderWithDefaultPathSettings() {
        SecurityConfiguration config = SecurityConfiguration.builder().build();

        assertEquals(SecurityDefaults.MAX_PATH_LENGTH_DEFAULT, config.maxPathLength());
        assertFalse(config.allowDoubleEncoding());
    }

    @Test
    void shouldCreateBuilderWithDefaultParameterSettings() {
        SecurityConfiguration config = SecurityConfiguration.builder().build();

        assertEquals(SecurityDefaults.MAX_PARAMETER_NAME_LENGTH_DEFAULT, config.maxParameterNameLength());
        assertEquals(SecurityDefaults.MAX_PARAMETER_VALUE_LENGTH_DEFAULT, config.maxParameterValueLength());
    }

    @Test
    void shouldCreateBuilderWithDefaultHeaderSettings() {
        SecurityConfiguration config = SecurityConfiguration.builder().build();

        assertEquals(SecurityDefaults.MAX_HEADER_NAME_LENGTH_DEFAULT, config.maxHeaderNameLength());
        assertEquals(SecurityDefaults.MAX_HEADER_VALUE_LENGTH_DEFAULT, config.maxHeaderValueLength());
    }

    @Test
    void shouldCreateBuilderWithDefaultCookieSettings() {
        SecurityConfiguration config = SecurityConfiguration.builder().build();

        assertEquals(SecurityDefaults.MAX_COOKIE_NAME_LENGTH_DEFAULT, config.maxCookieNameLength());
        assertEquals(SecurityDefaults.MAX_COOKIE_VALUE_LENGTH_DEFAULT, config.maxCookieValueLength());
    }

    @Test
    void shouldCreateBuilderWithDefaultBodySettings() {
        SecurityConfiguration config = SecurityConfiguration.builder().build();

        assertEquals(SecurityDefaults.MAX_BODY_SIZE_DEFAULT, config.maxBodySize());
    }

    @Test
    void shouldCreateBuilderWithDefaultCountSettings() {
        SecurityConfiguration config = SecurityConfiguration.builder().build();

        assertEquals(SecurityDefaults.MAX_PARAMETER_COUNT_DEFAULT, config.maxParameterCount());
        assertEquals(SecurityDefaults.MAX_HEADER_COUNT_DEFAULT, config.maxHeaderCount());
        assertEquals(SecurityDefaults.MAX_COOKIE_COUNT_DEFAULT, config.maxCookieCount());
    }

    @Test
    void defaultBuildShouldEqualDefaultConfiguration() {
        SecurityConfiguration config = SecurityConfiguration.builder().build();

        // SecurityConfiguration is a record, so equals() compares every component - this is the
        // field-for-field check that the builder defaults and the DEFAULT_CONFIGURATION preset
        // cannot drift apart.
        assertEquals(SecurityDefaults.DEFAULT_CONFIGURATION, config);
    }

    @Test
    void shouldCreateBuilderWithDefaultEncodingSettings() {
        SecurityConfiguration config = SecurityConfiguration.builder().build();

        assertFalse(config.allowNullBytes());
        assertFalse(config.allowControlCharacters());
        // Fail-secure default. The flag also gates all Unicode above 255 for HEADER_VALUE and
        // BODY, so an integrator carrying non-ASCII header values must opt in explicitly.
        assertFalse(config.allowExtendedAscii());
        assertTrue(config.normalizeUnicode()); // Enabled by default since 1.5 (NFKC)
    }

    @Test
    void shouldCreateBuilderWithDefaultPolicySettings() {
        SecurityConfiguration config = SecurityConfiguration.builder().build();

        assertFalse(config.caseSensitiveComparison());
        assertFalse(config.failOnSuspiciousPatterns());
    }

    @Test
    void shouldSetPathSecuritySettings() {
        SecurityConfiguration config = SecurityConfiguration.builder()
                .maxPathLength(1024)
                .allowDoubleEncoding(true)
                .build();

        assertEquals(1024, config.maxPathLength());
        assertTrue(config.allowDoubleEncoding());
    }

    @Test
    @SuppressWarnings("java:S5778")
    void shouldValidatePathLengthPositive() {
        var builder = SecurityConfiguration.builder();

        assertThrows(IllegalArgumentException.class, () -> builder.maxPathLength(0));
        assertThrows(IllegalArgumentException.class, () -> builder.maxPathLength(-1));
    }

    @Test
    void shouldSetParameterSecuritySettings() {
        SecurityConfiguration config = SecurityConfiguration.builder()
                .maxParameterNameLength(64)
                .maxParameterValueLength(512)
                .build();

        assertEquals(64, config.maxParameterNameLength());
        assertEquals(512, config.maxParameterValueLength());
    }

    @Test
    @SuppressWarnings("java:S5778")
    void shouldValidateParameterConstraints() {
        var builder = SecurityConfiguration.builder();

        assertThrows(IllegalArgumentException.class, () -> builder.maxParameterNameLength(0));
        assertThrows(IllegalArgumentException.class, () -> builder.maxParameterValueLength(0));
    }

    @Test
    void shouldSetHeaderSecuritySettings() {
        SecurityConfiguration config = SecurityConfiguration.builder()
                .maxHeaderNameLength(64)
                .maxHeaderValueLength(1024)
                .build();

        assertEquals(64, config.maxHeaderNameLength());
        assertEquals(1024, config.maxHeaderValueLength());
    }

    @Test
    @SuppressWarnings("java:S5778")
    void shouldValidateHeaderConstraints() {
        var builder = SecurityConfiguration.builder();

        assertThrows(IllegalArgumentException.class, () -> builder.maxHeaderNameLength(0));
        assertThrows(IllegalArgumentException.class, () -> builder.maxHeaderValueLength(-5));
    }

    @Test
    void shouldSetCookieSecuritySettings() {
        SecurityConfiguration config = SecurityConfiguration.builder()
                .maxCookieNameLength(64)
                .maxCookieValueLength(512)
                .build();

        assertEquals(64, config.maxCookieNameLength());
        assertEquals(512, config.maxCookieValueLength());
    }

    @Test
    @SuppressWarnings("java:S5778")
    void shouldValidateCookieConstraints() {
        var builder = SecurityConfiguration.builder();

        assertThrows(IllegalArgumentException.class, () -> builder.maxCookieNameLength(0));
        assertThrows(IllegalArgumentException.class, () -> builder.maxCookieValueLength(0));
    }

    @Test
    void shouldSetBodySecuritySettings() {
        SecurityConfiguration config = SecurityConfiguration.builder()
                .maxBodySize(1024 * 1024)
                .build();

        assertEquals(1024 * 1024, config.maxBodySize());
    }

    @Test
    @SuppressWarnings("java:S5778")
    void shouldValidateBodySizeNonNegative() {
        var builder = SecurityConfiguration.builder();

        assertThrows(IllegalArgumentException.class, () -> builder.maxBodySize(-1));
        // Zero is allowed (blocks all bodies)
        assertDoesNotThrow(() -> builder.maxBodySize(0));
    }

    @Test
    void shouldSetEncodingSecuritySettings() {
        SecurityConfiguration config = SecurityConfiguration.builder()
                .allowNullBytes(true)
                .allowControlCharacters(true)
                .allowExtendedAscii(false)
                .normalizeUnicode(true)
                .build();

        assertTrue(config.allowNullBytes());
        assertTrue(config.allowControlCharacters());
        assertFalse(config.allowExtendedAscii());
        assertTrue(config.normalizeUnicode());
    }

    @Test
    void shouldSetEncodingSecurityInOneCall() {
        // Every argument differs from its builder default, so each assertion below proves the
        // one-call setter forwarded that argument rather than passing vacuously. allowExtendedAscii
        // is passed as true for exactly this reason - its default is now false.
        SecurityConfiguration config = SecurityConfiguration.builder()
                .encoding(true, true, true, false)
                .build();

        assertTrue(config.allowNullBytes());
        assertTrue(config.allowControlCharacters());
        assertTrue(config.allowExtendedAscii());
        assertFalse(config.normalizeUnicode());
    }

    @Test
    void shouldDefaultToAllowingLineBreaksInParameterValues() {
        SecurityConfiguration config = SecurityConfiguration.builder().build();

        // Opt-in hardening: the historical behaviour is the default, so an existing caller that
        // never names the flag keeps tolerating decoded CR/LF in parameter values.
        assertTrue(config.allowLineBreaksInParameterValues());
    }

    @Test
    void shouldSetAllowLineBreaksInParameterValues() {
        // false differs from the builder default, so the assertion cannot pass vacuously.
        SecurityConfiguration config = SecurityConfiguration.builder()
                .allowLineBreaksInParameterValues(false)
                .build();

        assertFalse(config.allowLineBreaksInParameterValues());
    }

    @Test
    void shouldDefaultToRejectingEncodedLineBreaksInHeadersAndCookies() {
        SecurityConfiguration config = SecurityConfiguration.builder().build();

        // Fail-secure: a caller that never names the setting gets the protection (ADR-0026).
        assertFalse(config.allowEncodedLineBreaksInHeadersAndCookies());
    }

    @Test
    void shouldSetAllowEncodedLineBreaksInHeadersAndCookies() {
        // true differs from the builder default, so the assertion cannot pass vacuously.
        SecurityConfiguration config = SecurityConfiguration.builder()
                .allowEncodedLineBreaksInHeadersAndCookies(true)
                .build();

        assertTrue(config.allowEncodedLineBreaksInHeadersAndCookies());
    }

    @Test
    void shouldDefaultToRejectingEncodedPathSeparators() {
        SecurityConfiguration config = SecurityConfiguration.builder().build();

        // Fail-secure: a caller that never names the setting gets the protection (ADR-0029).
        assertFalse(config.allowEncodedPathSeparators());
    }

    @Test
    void shouldSetAllowEncodedPathSeparators() {
        // true differs from the builder default, so the assertion cannot pass vacuously.
        SecurityConfiguration config = SecurityConfiguration.builder()
                .allowEncodedPathSeparators(true)
                .build();

        assertTrue(config.allowEncodedPathSeparators());
    }

    @Test
    void shouldSetGeneralPolicySettings() {
        SecurityConfiguration config = SecurityConfiguration.builder()
                .caseSensitiveComparison(true)
                .failOnSuspiciousPatterns(true)
                .build();

        assertTrue(config.caseSensitiveComparison());
        assertTrue(config.failOnSuspiciousPatterns());
    }

    @Test
    void shouldSupportMethodChaining() {
        SecurityConfiguration config = SecurityConfiguration.builder()
                .maxPathLength(2048)
                .allowDoubleEncoding(false)
                .maxParameterNameLength(64)
                .maxParameterValueLength(1024)
                .maxHeaderNameLength(64)
                .maxHeaderValueLength(2048)
                .maxCookieNameLength(64)
                .maxCookieValueLength(1024)
                .maxBodySize(2L * 1024 * 1024)
                .allowNullBytes(false)
                .allowControlCharacters(false)
                .allowExtendedAscii(false)
                .normalizeUnicode(true)
                .caseSensitiveComparison(true)
                .failOnSuspiciousPatterns(true)
                .build();

        assertEquals(2048, config.maxPathLength());
        assertEquals(64, config.maxParameterNameLength());
        assertEquals(1024, config.maxParameterValueLength());
        assertEquals(64, config.maxHeaderNameLength());
        assertEquals(2048, config.maxHeaderValueLength());
        assertEquals(64, config.maxCookieNameLength());
        assertEquals(1024, config.maxCookieValueLength());
        assertEquals(2L * 1024 * 1024, config.maxBodySize());
        assertFalse(config.allowExtendedAscii());
        assertTrue(config.normalizeUnicode());
        assertTrue(config.caseSensitiveComparison());
        assertTrue(config.failOnSuspiciousPatterns());
        assertTrue(config.isStrict());
    }

    @Test
    void shouldSetContentBlockLists() {
        SecurityConfiguration config = SecurityConfiguration.builder()
                .blockedPathPatterns(SecurityDefaults.SENSITIVE_PATH_PATTERNS)
                .blockedParameterNames(SecurityDefaults.SUSPICIOUS_PARAMETER_NAMES)
                .build();

        assertEquals(SecurityDefaults.SENSITIVE_PATH_PATTERNS, config.blockedPathPatterns());
        assertEquals(SecurityDefaults.SUSPICIOUS_PARAMETER_NAMES, config.blockedParameterNames());
    }

    @Test
    void contentBlockListsShouldDefaultToEmpty() {
        SecurityConfiguration config = SecurityConfiguration.builder().build();

        assertTrue(config.blockedPathPatterns().isEmpty());
        assertTrue(config.blockedParameterNames().isEmpty());
    }

    @Test
    void contentBlockListsShouldTreatNullAsEmpty() {
        SecurityConfiguration config = SecurityConfiguration.builder()
                .blockedPathPatterns(Set.of("/etc/"))
                .blockedParameterNames(Set.of("file"))
                .blockedPathPatterns(null)
                .blockedParameterNames(null)
                .build();

        assertTrue(config.blockedPathPatterns().isEmpty());
        assertTrue(config.blockedParameterNames().isEmpty());
    }

    @Test
    void contentBlockListsShouldBeDefensivelyCopied() {
        Set<String> paths = new HashSet<>(Set.of("/etc/"));
        Set<String> names = new HashSet<>(Set.of("file"));
        SecurityConfiguration config = SecurityConfiguration.builder()
                .blockedPathPatterns(paths)
                .blockedParameterNames(names)
                .build();

        paths.add("/proc/");
        names.add("url");

        assertEquals(Set.of("/etc/"), config.blockedPathPatterns());
        assertEquals(Set.of("file"), config.blockedParameterNames());
        Set<String> copiedPaths = config.blockedPathPatterns();
        Set<String> copiedNames = config.blockedParameterNames();
        assertThrows(UnsupportedOperationException.class, () -> copiedPaths.add("/sys/"));
        assertThrows(UnsupportedOperationException.class, () -> copiedNames.add("path"));
    }

    @Test
    void builtConfigurationsShouldBeIndependent() {
        var builder = SecurityConfiguration.builder().maxPathLength(1000);
        SecurityConfiguration first = builder.build();
        builder.maxPathLength(2000);
        SecurityConfiguration second = builder.build();

        assertEquals(1000, first.maxPathLength());
        assertEquals(2000, second.maxPathLength());
    }

    @Test
    void shouldDefaultToRejectingPathParameters() {
        SecurityConfiguration config = SecurityConfiguration.builder().build();

        // Fail-secure: a caller that never names the setting gets the protection (ADR-0030).
        assertFalse(config.allowPathParameters());
    }

    @Test
    void shouldSetAllowPathParameters() {
        // true differs from the builder default, so the assertion cannot pass vacuously.
        SecurityConfiguration config = SecurityConfiguration.builder()
                .allowPathParameters(true)
                .build();

        assertTrue(config.allowPathParameters());
        assertFalse(config.allowEncodedPathSeparators(), "the neighbouring policy keeps its own default");
    }
}
