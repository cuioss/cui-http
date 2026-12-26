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
import org.jspecify.annotations.Nullable;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Pattern matching validation stage for detecting malicious attack patterns.
 *
 * <p>This stage performs pattern-based security validation to detect
 * known attack signatures, injection attempts, and suspicious content patterns.
 * The stage analyzes input against multiple security pattern databases:</p>
 *
 * <ol>
 *   <li><strong>Path Traversal Patterns</strong> - Detects directory traversal attempts
 *       (unconditional). One of them is reported under another name: a {@code ..} segment that
 *       carries a {@code ;} path parameter is rejected for a URL path with
 *       {@code MATRIX_PARAMETER_DETECTED} where the configuration refuses path parameters
 *       ({@code allowPathParameters}, ADR-0030), and with {@code PATH_TRAVERSAL_DETECTED} where
 *       it admits them. It is rejected either way (ADR-0028)</li>
 *   <li><strong>Protocol Handler Schemes</strong> - Rejects a value that <em>starts with</em> a
 *       protocol handler such as {@code javascript:}; gated on {@code failOnSuspiciousPatterns}</li>
 *   <li><strong>Script Schemes in a Header Value</strong> - Rejects a header value that
 *       <em>starts with</em> {@code javascript:} or {@code vbscript:}; gated on
 *       {@code failOnSuspiciousPatterns}</li>
 *   <li><strong>Blocked Path Patterns</strong> - Rejects a value carrying a blocked
 *       {@code /}-delimited path segment; gated on {@code blockedPathPatterns} being non-empty</li>
 *   <li><strong>Blocked Parameter Names</strong> - Rejects a parameter name equal to a blocked
 *       name; gated on {@code blockedParameterNames} being non-empty</li>
 * </ol>
 *
 * <p>The last two are application-layer content judgements, so no preset below
 * {@link SecurityConfiguration#paranoid()} seeds their lists - see that preset for the default
 * seeding and its false-positive profile.</p>
 *
 * <h3>Supported Validation Types</h3>
 * <p>The path and parameter databases apply to {@link ValidationType#URL_PATH},
 * {@link ValidationType#PARAMETER_VALUE} and {@link ValidationType#PARAMETER_NAME}. For
 * {@link ValidationType#HEADER_VALUE} exactly one check applies: the value must not start with one
 * of the {@link SecurityDefaults#HEADER_VALUE_SCRIPT_SCHEMES}. That is the one pattern decidable
 * from a header value alone (ADR-0015) - traversal sequences, the {@code data:} and {@code file:}
 * schemes and every content block-list are not applied to it, because a {@code Referer} with a
 * query string or a {@code Cookie} carries them legitimately. The header-value pipeline includes
 * this stage for that check. For every other validation type - including
 * {@link ValidationType#HEADER_NAME} - this stage is an intentional pass-through: no pattern set
 * is selected, so the input is returned unchanged.</p>
 *
 * <h3>Design Principles</h3>
 * <ul>
 *   <li><strong>Signature-Based Detection</strong> - Uses known attack patterns from OWASP and CVE databases</li>
 *   <li><strong>Configurable Sensitivity</strong> - The scheme check is controlled by
 *       failOnSuspiciousPatterns; the two content block-lists are controlled by their own contents</li>
 *   <li><strong>Performance</strong> - Uses pre-compiled patterns</li>
 *   <li><strong>Context Aware</strong> - Different pattern sets applied based on validation type</li>
 * </ul>
 *
 * <h3>Security Validations</h3>
 * <ul>
 *   <li><strong>Path Traversal</strong> - ../,..\\, and encoded variants</li>
 *   <li><strong>Protocol Violations</strong> - Values starting with a protocol handler scheme</li>
 *   <li><strong>File Access</strong> - Attempts to access sensitive system files (opt-in via
 *       {@code blockedPathPatterns})</li>
 *   <li><strong>Parameter Pollution</strong> - Blocked parameter names (opt-in via
 *       {@code blockedParameterNames})</li>
 * </ul>
 *
 * <h3>Usage Examples</h3>
 * <pre>
 * // Create pattern matching stage
 * SecurityConfiguration config = SecurityConfiguration.defaults();
 * PatternMatchingStage matcher = new PatternMatchingStage(config, ValidationType.URL_PATH);
 *
 * // Detect path traversal attack
 * try {
 *     matcher.validate("/api/users/../../../etc/passwd");
 *     // Throws UrlSecurityException with PATH_TRAVERSAL_DETECTED
 * } catch (UrlSecurityException e) {
 *     logger.warn("Path traversal blocked: {}", e.getDetail());
 * }
 *
 * // Path traversal detection
 * try {
 *     matcher.validate("../../../etc/passwd");
 * } catch (UrlSecurityException e) {
 *     logger.warn("Path traversal blocked: {}", e.getDetail());
 * }
 *
 * // Configurable sensitivity
 * SecurityConfiguration strict = SecurityConfiguration.strict(); // failOnSuspiciousPatterns=true
 * PatternMatchingStage strictMatcher = new PatternMatchingStage(strict, ValidationType.PARAMETER_VALUE);
 *
 * // Legitimate content that might trigger in strict mode
 * try {
 *     strictMatcher.validate("SELECT name FROM contacts WHERE id = 123");
 *     // May throw if configured to fail on suspicious patterns
 * } catch (UrlSecurityException e) {
 *     // Handle based on security policy
 * }
 * </pre>
 *
 * <h3>Performance Characteristics</h3>
 * <ul>
 *   <li>O(n*m) time complexity where n = input length, m = number of patterns</li>
 *   <li>Early termination on first pattern match</li>
 *   <li>Pattern order based on common attack frequency</li>
 *   <li>Case-insensitive matching for broader attack detection</li>
 * </ul>
 *
 * <h3>Configuration Dependencies</h3>
 * <ul>
 *   <li><strong>failOnSuspiciousPatterns</strong> - Controls whether a protocol-handler scheme
 *       match, or a script-scheme match in a header value, rejects the input, and nothing else. When {@code false} a match is allowed through
 *       <em>silently</em>: this stage does not log, count or otherwise report it.</li>
 *   <li><strong>blockedPathPatterns / blockedParameterNames</strong> - Each governs its own check
 *       and is enforced whenever the set is non-empty, independently of
 *       {@code failOnSuspiciousPatterns}.</li>
 *   <li><strong>caseSensitiveComparison</strong> - When {@code false} (the default) both the input
 *       and the pattern set are lowercased before comparison, so case-insensitive matching detects
 *       a superset of what case-sensitive matching detects. Enabling it can therefore only
 *       <em>reduce</em> detection, never increase it. The effect differs per database:
 *       <ul>
 *         <li>{@link SecurityDefaults#PROTOCOL_HANDLER_SCHEMES},
 *             {@link SecurityDefaults#SENSITIVE_PATH_PATTERNS} and
 *             {@link SecurityDefaults#SUSPICIOUS_PARAMETER_NAMES} are all-lowercase literals, so
 *             under {@code true} they cannot match a mixed-case input such as
 *             {@code JavaScript:alert(1)} or {@code /ETC/passwd} at all. The same holds for any
 *             caller-supplied block-list seeded from them.</li>
 *         <li>{@link SecurityDefaults#PATH_TRAVERSAL_PATTERNS} is deliberately mixed-case (it
 *             enumerates encoded spellings such as {@code ..%2F} and {@code %2E%2E/}), so under
 *             {@code true} it matches only the case permutations it literally enumerates.</li>
 *       </ul>
 *   </li>
 * </ul>
 *
 * <h3>Traversal detection is duplicated across three sites</h3>
 * <p>Path-traversal detection is <strong>not</strong> owned by this stage alone. Three sites
 * participate, and they do not all raise the same failure type - so a caller that matches on a
 * specific {@link UrlSecurityFailureType} needs the whole set:</p>
 * <ul>
 *   <li><strong>{@code validation/PatternMatchingStage}</strong> (this class) - matches raw and
 *       encoded traversal literals via {@link SecurityDefaults#PATH_TRAVERSAL_PATTERNS}, the
 *       {@code ENCODED_TRAVERSAL_PATTERN} regex, the dot-plus-separator regex, and the two
 *       regexes for a {@code ..} segment that no separator follows - one that ends the value or
 *       carries a {@code ;} path parameter (ADR-0028). These checks always run - they are not
 *       gated by {@code failOnSuspiciousPatterns} - and raise
 *       {@link UrlSecurityFailureType#PATH_TRAVERSAL_DETECTED}, with one exception: the
 *       {@code ..} segment with a path parameter is raised as
 *       {@link UrlSecurityFailureType#MATRIX_PARAMETER_DETECTED} for a URL path whose
 *       configuration refuses path parameters (ADR-0030). This stage <em>never</em> raises
 *       {@code DIRECTORY_ESCAPE_ATTEMPT}. A parameter whose whole value is {@code ..} matches
 *       none of them and is accepted.</li>
 *   <li><strong>{@code validation/NormalizationStage}</strong> - detects traversal in two layers
 *       around RFC 3986 dot-segment resolution. Both its intent check (before normalization) and
 *       its residual-segment check (after) raise
 *       {@link UrlSecurityFailureType#PATH_TRAVERSAL_DETECTED}, while its root-escape check
 *       raises {@link UrlSecurityFailureType#DIRECTORY_ESCAPE_ATTEMPT}. It is the <em>only</em>
 *       site that produces the latter.</li>
 *   <li><strong>{@code core/UrlSecurityFailureType#isPathTraversalAttack()}</strong> - the
 *       classification predicate that defines the traversal set as exactly
 *       {@code PATH_TRAVERSAL_DETECTED} and {@code DIRECTORY_ESCAPE_ATTEMPT}. Callers should
 *       branch on this predicate rather than on a single constant, precisely because the two
 *       producing sites above disagree on which constant they raise. The predicate does not
 *       cover {@code MATRIX_PARAMETER_DETECTED}: a caller that wants every rejected {@code ..}
 *       segment of a URL path, the one with a path parameter included, matches that constant
 *       as well.</li>
 * </ul>
 * <p>In {@code pipeline/URLPathValidationPipeline} the duplication is deliberate and composed:
 * this stage runs <em>twice</em>, once before decoding/normalization to catch raw literals and
 * once after, to catch what decoding and dot-segment resolution reveal. Neither pass subsumes
 * the other.</p>
 *
 * @param config         Security configuration controlling validation behavior.
 * @param validationType Type of validation being performed (URL_PATH, PARAMETER_NAME, etc.).
 * @see HttpSecurityValidator
 * @see SecurityConfiguration
 * @see SecurityDefaults
 * @see ValidationType
 * @since 1.0
 */
public record PatternMatchingStage(SecurityConfiguration config,
ValidationType validationType) implements HttpSecurityValidator {

    /**
     * Pre-compiled regex pattern for detecting encoded path traversal sequences.
     * Matches various URL-encoded representations of ../ and ..\ patterns including
     * double-encoded, UTF-8 overlong, and mixed encoding attempts.
     * ReDoS-safe: Uses only atomic patterns without nested or consecutive quantifiers.
     */
    @SuppressWarnings({"java:S5869", "java:S5867", "java:S5855"})
    private static final Pattern ENCODED_TRAVERSAL_PATTERN = Pattern.compile(
            """
                    %2e%2e(%2f|%5c|/|\\\\)|\
                    \\.%2e(%2f|%5c|/|\\\\)|%2e\\.(%2f|%5c|/|\\\\)|\
                    %252e%252e(%252f|%255c)|\
                    \\.\\.(%252f|%255c)|\
                    %c0%ae%c0%ae(%c0%af|%c1%9c|/|\\\\)|%c1%9c%c1%9c|\
                    %c0%ae%c0%ae%c0%af|%c0%ae%c0%af|%c1%9c|\
                    %2e%2e//|%2e%2e\\\\\\\\""",
            Pattern.CASE_INSENSITIVE
    );

    /**
     * Pre-compiled regex pattern for detecting multiple dots followed by path separators.
     * ReDoS-safe: Uses specific atomic patterns without quantifiers that could cause backtracking.
     */
    @SuppressWarnings({"java:S5869", "java:S6035", "RegExpSingleCharAlternation"})
    private static final Pattern DOT_SEPARATOR_PATTERN = Pattern.compile(
            """
                    \\.\\.(/|\\\\)|\\.\\.%2f|\\.\\.%5c|\
                    \\.\\.\\.(/|\\\\)|\\.\\.\\.%2f|\\.\\.\\.%5c|\
                    \\.\\.\\.\\.(/|\\\\)|\\.\\.\\.\\.%2f|\\.\\.\\.\\.%5c|\
                    \\.\\.\\.\\.\\.(/|\\\\)|\\.\\.\\.\\.\\.%2f|\\.\\.\\.\\.\\.%5c""",
            Pattern.CASE_INSENSITIVE
    );

    /**
     * Pre-compiled regex pattern for a complete {@code ..} segment that <strong>ends the
     * value</strong>, with a separator in front of it - {@code /api/users/42/..} or
     * {@code widgets%2f%2e%2e}. The literal and regex checks above all require a separator
     * <em>behind</em> the two dots; RFC 3986 Section 5.2.4 resolves {@code /..} at the end of a
     * path exactly like {@code /../} (ADR-0028).
     *
     * <p>A value that is nothing but {@code ..} does not match: no separator stands next to it,
     * so the component alone does not say that it is a path segment. The dots and the separator
     * are matched in their literal and their percent-encoded spelling, because the first run of
     * this stage in the path pipeline sees the wire form. ReDoS-safe: fixed-length alternations
     * without a quantifier over a group that can repeat.</p>
     */
    private static final Pattern TERMINAL_DOT_DOT_SEGMENT_PATTERN = Pattern.compile(
            "(?:[/\\\\]|%2f|%5c)(?:\\.|%2e){2}$",
            Pattern.CASE_INSENSITIVE
    );

    /**
     * Pre-compiled regex pattern for a complete {@code ..} segment that <strong>carries a path
     * parameter</strong>, at the start of the value or behind a separator - {@code ..;/..;/admin}.
     * A Servlet-style container strips the {@code ;} parameter before it resolves the path, so
     * the segment is {@code ..} to it (ADR-0028). The dots, the separator and the semicolon are
     * matched in their literal and their percent-encoded spelling. ReDoS-safe for the same
     * reason as {@link #TERMINAL_DOT_DOT_SEGMENT_PATTERN}.
     */
    private static final Pattern DOT_DOT_PATH_PARAMETER_PATTERN = Pattern.compile(
            "(?:^|[/\\\\]|%2f|%5c)(?:\\.|%2e){2}(?:;|%3b)",
            Pattern.CASE_INSENSITIVE
    );

    /**
     * The characters a URL parser removes from anywhere in its input before it determines the
     * scheme - ASCII TAB, CR and LF, per the WHATWG URL Standard's basic URL parser.
     * ReDoS-safe: a single-character class with no quantifier.
     */
    private static final Pattern URL_PARSER_STRIPPED_CHARS = Pattern.compile("[\\t\\r\\n]");

    // XSS script pattern removed - application layer responsibility.
    // Application layers have proper context for HTML/JS escaping and validation.

    /**
     * Pre-computed lowercase variants of the static pattern databases. These sets are
     * constants, so lowercasing them once here avoids re-lowercasing every pattern on
     * every validation call in case-insensitive mode (the common configuration). The
     * configurable block-lists have no such cache - they are caller-supplied, so they are
     * lowercased per check call instead; both are small.
     */
    private static final Set<String> PATH_TRAVERSAL_PATTERNS_LOWERCASE =
            toLowercaseSet(SecurityDefaults.PATH_TRAVERSAL_PATTERNS);
    private static final Set<String> PROTOCOL_HANDLER_SCHEMES_LOWERCASE =
            toLowercaseSet(SecurityDefaults.PROTOCOL_HANDLER_SCHEMES);
    private static final Set<String> HEADER_VALUE_SCRIPT_SCHEMES_LOWERCASE =
            toLowercaseSet(SecurityDefaults.HEADER_VALUE_SCRIPT_SCHEMES);

    /** The length of the longest script scheme: as many leading characters decide the check. */
    private static final int MAX_SCRIPT_SCHEME_LENGTH = SecurityDefaults.HEADER_VALUE_SCRIPT_SCHEMES.stream()
            .mapToInt(String::length).max().orElse(0);

    private static Set<String> toLowercaseSet(Set<String> patterns) {
        return patterns.stream()
                .map(p -> p.toLowerCase(Locale.ROOT))
                .collect(Collectors.toUnmodifiableSet());
    }

    /**
     * Validates input against attack pattern databases.
     *
     * <p>Processing stages:</p>
     * <ol>
     *   <li>Input validation - handles null/empty inputs</li>
     *   <li>Context-sensitive pattern selection - chooses appropriate patterns for validation type</li>
     *   <li>Pattern matching - tests against known attack signatures</li>
     *   <li>Policy enforcement - applies configured response to pattern matches</li>
     * </ol>
     *
     * <p>Pattern selection is driven by the validation type: only {@link ValidationType#URL_PATH},
     * {@link ValidationType#PARAMETER_VALUE} and {@link ValidationType#PARAMETER_NAME} select a
     * path or parameter pattern set, and {@link ValidationType#HEADER_VALUE} selects the script
     * schemes alone. For every other type - including {@link ValidationType#HEADER_NAME} - this
     * method is an intentional pass-through that returns the input unchanged and never
     * throws.</p>
     *
     * @param value The input string to validate against attack patterns
     * @return The original input wrapped in Optional if validation passes, or Optional.empty() if input was null
     * @throws UrlSecurityException if malicious patterns are detected:
     *                              <ul>
     *                                <li>PATH_TRAVERSAL_DETECTED - if path traversal patterns found</li>
     *                                <!-- XSS detection removed - application layer responsibility -->
     *                                <li>SUSPICIOUS_PATTERN_DETECTED - if the value starts with a
     *                                    protocol handler scheme (for a header value: a script
     *                                    scheme) and {@code failOnSuspiciousPatterns}
     *                                    is enabled, or if a {@code /}-delimited segment matches the
     *                                    non-empty {@code blockedPathPatterns} list</li>
     *                                <li>SUSPICIOUS_PARAMETER_NAME - if a parameter name equals an
     *                                    entry of the non-empty {@code blockedParameterNames} list</li>
     *                              </ul>
     */
    @Override
    @SuppressWarnings("java:S3516")
    public Optional<String> validate(@Nullable String value) throws UrlSecurityException {
        if (value == null) {
            return Optional.empty();
        }
        if (value.isEmpty()) {
            return Optional.of(value);
        }
        if (validationType == ValidationType.HEADER_VALUE) {
            // The script schemes alone. A header value may be a URI, so only a scheme that names
            // code to run is decidable from the value itself (ADR-0015). Decided on the leading
            // characters, before any work on the whole value.
            checkHeaderValueScriptScheme(value);
            return Optional.of(value);
        }

        // Prepare value for case-insensitive matching if needed.
        // Locale.ROOT avoids locale-specific folding (e.g. the Turkish dotless-i)
        // that could otherwise be exploited to bypass pattern matching.
        String testValue = config.caseSensitiveComparison() ? value : value.toLowerCase(Locale.ROOT);

        // Step 1: Check for path traversal patterns (applies to paths and parameters)
        if (validationType == ValidationType.URL_PATH ||
                validationType == ValidationType.PARAMETER_VALUE ||
                validationType == ValidationType.PARAMETER_NAME) {

            checkPathTraversalPatterns(value, testValue);
        }

        // XSS pattern checking removed - application layer responsibility.

        // Step 3a: Protocol handler schemes (paths and parameter values). A javascript: or data:
        // scheme is dangerous wherever it appears, so this gate spans both types.
        if (validationType == ValidationType.URL_PATH || validationType == ValidationType.PARAMETER_VALUE) {
            checkProtocolHandlerSchemes(value, testValue);
        }

        // Step 3b: Blocked path literals (URL paths ONLY). checkBlockedPathPatterns splits the
        // value on '/' and matches whole segments, which is path semantics. Applying it to a
        // parameter value rejected a bare value of exactly "etc", "dev", "sys", "root", "boot" or
        // "proc" under paranoid() - a value that is not a path being judged as one.
        if (validationType == ValidationType.URL_PATH) {
            checkBlockedPathPatterns(value, testValue);
        }

        // Step 4: Check for blocked parameter names (parameter names only)
        if (validationType == ValidationType.PARAMETER_NAME) {
            checkBlockedParameterNames(value, testValue);
        }

        // Validation passed - return original value
        // Note: Always returning input value is correct for validator contract
        return Optional.of(value);
    }

    /**
     * Checks input for path traversal attack patterns.
     *
     * <p><strong>Security Critical:</strong> Path traversal patterns are ALWAYS blocked
     * regardless of the failOnSuspiciousPatterns configuration, as they represent
     * direct security threats, not merely suspicious behavior.</p>
     *
     * @param originalValue The original input value
     * @param testValue     The value prepared for testing (case-normalized if needed)
     * @throws UrlSecurityException if path traversal patterns are detected
     */
    private void checkPathTraversalPatterns(String originalValue, String testValue) {
        // Check simple string patterns - ALWAYS fail on path traversal (security critical)
        Set<String> patterns = config.caseSensitiveComparison()
                ? SecurityDefaults.PATH_TRAVERSAL_PATTERNS : PATH_TRAVERSAL_PATTERNS_LOWERCASE;
        for (String pattern : patterns) {
            if (testValue.contains(pattern)) {
                throw UrlSecurityException.builder()
                        .failureType(UrlSecurityFailureType.PATH_TRAVERSAL_DETECTED)
                        .validationType(validationType)
                        .originalInput(originalValue)
                        .detail("Path traversal pattern detected: " + pattern)
                        .build();
            }
        }

        // Check encoded patterns using regex - ALWAYS fail on path traversal (security critical)
        if (ENCODED_TRAVERSAL_PATTERN.matcher(originalValue).find()) {
            throw UrlSecurityException.builder()
                    .failureType(UrlSecurityFailureType.PATH_TRAVERSAL_DETECTED)
                    .validationType(validationType)
                    .originalInput(originalValue)
                    .detail("Encoded path traversal pattern detected via regex")
                    .build();
        }

        // Additional check: Look for any sequence of dots followed by path separators
        // This catches edge cases like multiple dots or mixed separators
        // ReDoS-safe: Using contains() with a compiled pattern instead of matches() with .*
        if (DOT_SEPARATOR_PATTERN.matcher(originalValue).find()) {
            throw UrlSecurityException.builder()
                    .failureType(UrlSecurityFailureType.PATH_TRAVERSAL_DETECTED)
                    .validationType(validationType)
                    .originalInput(originalValue)
                    .detail("Path traversal pattern detected: multiple dots with separators")
                    .build();
        }

        // A complete ".." segment that no separator follows: it ends the value, or it carries a
        // ";" path parameter. Every check above needs the separator behind the dots.
        if (TERMINAL_DOT_DOT_SEGMENT_PATTERN.matcher(originalValue).find()) {
            throw UrlSecurityException.builder()
                    .failureType(UrlSecurityFailureType.PATH_TRAVERSAL_DETECTED)
                    .validationType(validationType)
                    .originalInput(originalValue)
                    .detail("Path traversal pattern detected: dot-dot segment at the end of the value")
                    .build();
        }

        if (DOT_DOT_PATH_PARAMETER_PATTERN.matcher(originalValue).find()) {
            // Rejected under every configuration (ADR-0028). The segment is a traversal only to a
            // consumer that strips path parameters, so a URL-path configuration that refuses path
            // parameters reports it as the path parameter it is (ADR-0030); every other case
            // keeps the traversal verdict.
            boolean refusedAsPathParameter = validationType == ValidationType.URL_PATH
                    && !config.allowPathParameters();
            throw UrlSecurityException.builder()
                    .failureType(refusedAsPathParameter
                            ? UrlSecurityFailureType.MATRIX_PARAMETER_DETECTED
                            : UrlSecurityFailureType.PATH_TRAVERSAL_DETECTED)
                    .validationType(validationType)
                    .originalInput(originalValue)
                    .detail(refusedAsPathParameter
                            ? "Path parameter on a dot-dot segment of the URL path"
                            : "Path traversal pattern detected: dot-dot segment with a path parameter")
                    .build();
        }
    }

    // XSS pattern checking removed - application layer responsibility.
    // Application layers have proper context for HTML/JS escaping and validation.

    /**
     * Checks whether the input starts with a protocol handler scheme.
     *
     * <p>The match is anchored to the start of the <em>whole</em> tested value, not to each path
     * segment: a path component may never begin with a protocol handler, but a segment such as
     * {@code data:export} in {@code /v1/data:export} is ordinary REST vocabulary and must pass.</p>
     *
     * <p>The anchor is applied to the value a <em>URL parser</em> would see, not to the raw decoded
     * string. A parser strips ASCII TAB, CR and LF from anywhere in its input and skips leading C0
     * controls and spaces before it reads the scheme, so {@code %09javascript:alert(1)} is a
     * {@code javascript:} URL to every browser. Those characters survive
     * {@link DecodingStage} for {@link ValidationType#PARAMETER_VALUE}, where CR, LF and TAB are
     * legitimate form-data content, so anchoring on the raw string would let a leading whitespace
     * byte smuggle the scheme past this check.</p>
     *
     * @param originalValue The original input value
     * @param testValue     The value prepared for testing (case-normalized if needed)
     * @throws UrlSecurityException if a scheme is found and policy requires failure
     */
    private void checkProtocolHandlerSchemes(String originalValue, String testValue) {
        if (!config.failOnSuspiciousPatterns()) {
            // Not configured to fail - the match is permitted silently (see ADR-0006).
            return;
        }
        Set<String> schemes = config.caseSensitiveComparison()
                ? SecurityDefaults.PROTOCOL_HANDLER_SCHEMES : PROTOCOL_HANDLER_SCHEMES_LOWERCASE;
        String parserView = asUrlParserWouldRead(testValue);
        for (String scheme : schemes) {
            if (parserView.startsWith(scheme)) {
                throw UrlSecurityException.builder()
                        .failureType(UrlSecurityFailureType.SUSPICIOUS_PATTERN_DETECTED)
                        .validationType(validationType)
                        .originalInput(originalValue)
                        .detail("Protocol handler scheme detected: " + scheme)
                        .build();
            }
        }
    }

    /**
     * Checks whether a header value starts with one of the
     * {@link SecurityDefaults#HEADER_VALUE_SCRIPT_SCHEMES}.
     *
     * <p>The start is read as a URL parser reads it, as in
     * {@link #checkProtocolHandlerSchemes(String, String)}: a header value keeps its leading spaces
     * and tabs, and a tab inside the scheme does not break it for a browser. Only as many
     * characters as the longest scheme has are collected, so no copy of the value is made; the
     * scan itself passes every leading blank and every tab, CR and LF on its way, and so reads a
     * value of blanks alone to its end. Nothing is read at all where the configuration does not
     * fail on a match.</p>
     *
     * @param value The header value
     * @throws UrlSecurityException if a script scheme is found and policy requires failure
     */
    private void checkHeaderValueScriptScheme(String value) {
        if (!config.failOnSuspiciousPatterns()) {
            // Not configured to fail - the match is permitted silently (see ADR-0006).
            return;
        }
        String leading = leadingAsUrlParserWouldRead(value, MAX_SCRIPT_SCHEME_LENGTH);
        Set<String> schemes = SecurityDefaults.HEADER_VALUE_SCRIPT_SCHEMES;
        if (!config.caseSensitiveComparison()) {
            leading = leading.toLowerCase(Locale.ROOT);
            schemes = HEADER_VALUE_SCRIPT_SCHEMES_LOWERCASE;
        }
        for (String scheme : schemes) {
            if (leading.startsWith(scheme)) {
                throw UrlSecurityException.builder()
                        .failureType(UrlSecurityFailureType.SUSPICIOUS_PATTERN_DETECTED)
                        .validationType(validationType)
                        .originalInput(value)
                        .detail("Script scheme detected in header value: " + scheme)
                        .build();
            }
        }
    }

    /**
     * The first {@code limit} characters of {@link #asUrlParserWouldRead(String)}, without
     * rendering the whole value: ASCII TAB, CR and LF are left out wherever they stand, and C0
     * controls and spaces are skipped until the first other character.
     *
     * @param value the value to read
     * @param limit the number of characters to return at most
     * @return at most {@code limit} leading characters of the parser's view
     */
    private static String leadingAsUrlParserWouldRead(String value, int limit) {
        StringBuilder leading = new StringBuilder(limit);
        for (int i = 0; i < value.length() && leading.length() < limit; i++) {
            char character = value.charAt(i);
            boolean stripped = character == '\t' || character == '\r' || character == '\n';
            boolean leadingBlank = leading.isEmpty() && character <= ' ';
            if (!stripped && !leadingBlank) {
                leading.append(character);
            }
        }
        return leading.toString();
    }

    /**
     * Renders the value as a URL parser would read it before determining the scheme: ASCII TAB, CR
     * and LF removed from anywhere in the string, then leading C0 controls and spaces skipped.
     * Used only to position the scheme anchor - the value that flows on is always the caller's.
     *
     * @param testValue the value prepared for testing
     * @return the same value with the parser-ignored characters removed
     */
    private static String asUrlParserWouldRead(String testValue) {
        String stripped = URL_PARSER_STRIPPED_CHARS.matcher(testValue).replaceAll("");
        int start = 0;
        while (start < stripped.length() && stripped.charAt(start) <= ' ') {
            start++;
        }
        return stripped.substring(start);
    }

    /**
     * Checks the input against the configured path block-list.
     *
     * <p><strong>Applies to {@link ValidationType#URL_PATH} only.</strong> The rule is segment
     * matching, which is path semantics: a parameter value is not a path, and judging one as a path
     * rejected a bare value of exactly {@code etc} under {@code paranoid()}. Protocol-handler
     * schemes remain checked for parameter values - only this segment rule is path-scoped.</p>
     *
     * <p>Enforced whenever {@link SecurityConfiguration#blockedPathPatterns()} is non-empty -
     * mirroring {@code AllowBlockListStage}, whose block-list is likewise not gated by any boolean.
     * A pattern matches only when some segment of the tested value <em>equals</em> it with its
     * leading and trailing {@code /} stripped, so {@code /etc/} rejects
     * {@code /config/etc/settings} but not {@code /api/sketches}.</p>
     *
     * <p><strong>A segment is also compared without its path parameter</strong> where the
     * configuration admits path parameters ({@code allowPathParameters}, ADR-0030). A
     * Servlet-style container strips everything from the {@code ;} to the end of the segment
     * before it matches the path, so {@code /config/etc;x/settings} is
     * {@code /config/etc/settings} to it, and {@code /etc/} rejects both. The comparison stays
     * one of whole segments: {@code /config/etcetera;x/settings} and
     * {@code /config/sketch;etc/settings} name no blocked segment. The segment as written is
     * compared as before, so a pattern that itself holds a {@code ;} keeps its meaning. Where the
     * configuration refuses path parameters, the path is rejected for the {@code ;} by
     * {@code PathParameterPolicyStage}, and this check leaves that verdict its own type.</p>
     *
     * <p>A backslash-bearing pattern is matched as a <em>substring</em> instead, because such a
     * pattern is already delimiter-anchored by its own spelling. This is not a weaker rule applied
     * for convenience: {@code CharacterValidationStage} rejects only a <em>raw</em> backslash in the
     * wire form, so a percent-encoded {@code %5C} passes it and {@code DecodingStage} yields a
     * literal backslash — meaning {@code /api/%5cwindows%5csystem32} arrives here as
     * {@code /api/\windows\system32}, and a decoded backslash cannot occur in a legitimate URL path
     * at all. Substring matching therefore carries no false-positive risk for these patterns, while
     * segment matching would: respelling the backslash-delimited {@code users} entry as a bare
     * segment would reject every {@code /users/...} route.</p>
     *
     * @param originalValue The original input value
     * @param testValue     The value prepared for testing (case-normalized if needed)
     * @throws UrlSecurityException if a blocked path pattern is found
     */
    private void checkBlockedPathPatterns(String originalValue, String testValue) {
        Set<String> configured = config.blockedPathPatterns();
        if (configured.isEmpty()) {
            return;
        }
        Set<String> patterns = config.caseSensitiveComparison() ? configured : toLowercaseSet(configured);
        Set<String> segments = Arrays.stream(testValue.split("/")).collect(Collectors.toCollection(HashSet::new));
        if (config.allowPathParameters()) {
            segments.addAll(segments.stream().map(PatternMatchingStage::withoutPathParameter).toList());
        }
        for (String pattern : patterns) {
            String segment = stripSurroundingSlashes(pattern);
            boolean matched = pattern.indexOf('\\') >= 0
                    ? testValue.contains(pattern)
                    : !segment.isEmpty() && segments.contains(segment);
            if (matched) {
                throw UrlSecurityException.builder()
                        .failureType(UrlSecurityFailureType.SUSPICIOUS_PATTERN_DETECTED)
                        .validationType(validationType)
                        .originalInput(originalValue)
                        .detail("Suspicious path pattern detected: " + pattern)
                        .build();
            }
        }
    }

    /**
     * The segment as a consumer that strips path parameters reads it: everything from the first
     * {@code ;} to the end of the segment is left out, so {@code etc;x} is {@code etc}.
     *
     * @param segment One segment of the tested path
     * @return The segment without its path parameters; the segment itself if it carries none
     */
    private static String withoutPathParameter(String segment) {
        int parameterStart = segment.indexOf(';');
        return parameterStart < 0 ? segment : segment.substring(0, parameterStart);
    }

    /**
     * Strips one leading and one trailing {@code /} from a block-list pattern, so that the
     * path-shaped spelling {@code /etc/} and the bare spelling {@code etc} both denote the same
     * path segment.
     *
     * @param pattern The configured block-list pattern
     * @return The pattern reduced to the path segment it denotes
     */
    private static String stripSurroundingSlashes(String pattern) {
        int start = pattern.startsWith("/") ? 1 : 0;
        int end = pattern.length();
        if (end > start && pattern.charAt(end - 1) == '/') {
            end--;
        }
        return pattern.substring(start, end);
    }

    /**
     * Checks parameter names against the configured parameter-name block-list.
     *
     * <p>Enforced whenever {@link SecurityConfiguration#blockedParameterNames()} is non-empty.</p>
     *
     * @param originalValue The original input value
     * @param testValue     The value prepared for testing (case-normalized if needed)
     * @throws UrlSecurityException if a blocked parameter name is found
     */
    private void checkBlockedParameterNames(String originalValue, String testValue) {
        Set<String> configured = config.blockedParameterNames();
        if (configured.isEmpty()) {
            return;
        }
        Set<String> names = config.caseSensitiveComparison() ? configured : toLowercaseSet(configured);
        // Exact-match only: substring matching (contains) would reject legitimate names such
        // as "transcript", "profile" or "filepath" merely because they embed a blocked
        // token like "script", "file" or "path".
        if (names.contains(testValue)) {
            throw UrlSecurityException.builder()
                    .failureType(UrlSecurityFailureType.SUSPICIOUS_PARAMETER_NAME)
                    .validationType(validationType)
                    .originalInput(originalValue)
                    .detail("Suspicious parameter name detected: " + testValue)
                    .build();
        }
    }

}