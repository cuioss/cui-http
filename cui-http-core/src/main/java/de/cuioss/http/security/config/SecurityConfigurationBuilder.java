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

import org.jspecify.annotations.Nullable;

import java.util.Set;

/**
 * Builder class for constructing {@link SecurityConfiguration} instances with fluent API.
 *
 * <p>Constructs SecurityConfiguration objects with defaults while allowing fine-grained control
 * over all security settings. Follows the standard builder pattern with method chaining.</p>
 *
 * <h3>Design Principles</h3>
 * <ul>
 *   <li><strong>Fluent API</strong> - All setter methods return the builder for chaining</li>
 *   <li><strong>Secure Defaults</strong> - Pre-configured with reasonable security defaults</li>
 *   <li><strong>Validation</strong> - Input validation on all parameters</li>
 *   <li><strong>Immutability</strong> - Produces immutable SecurityConfiguration instances</li>
 * </ul>
 *
 * <h3>Usage Examples</h3>
 * <pre>
 * // Basic configuration with defaults
 * SecurityConfiguration config = SecurityConfiguration.builder().build();
 *
 * // Custom configuration
 * SecurityConfiguration custom = SecurityConfiguration.builder()
 *     .maxPathLength(2048)
 *     .maxParameterValueLength(1024)
 *     .normalizeUnicode(true)
 *     .build();
 *
 * // Chain encoding settings in one call
 * SecurityConfiguration strict = SecurityConfiguration.builder()
 *     .maxPathLength(1024)
 *     .encoding(false, false, false, true)
 *     .failOnSuspiciousPatterns(true)
 *     .build();
 * </pre>
 *
 * <h3>Default Values</h3>
 * <p>The builder is initialized with balanced default values that provide reasonable
 * security without being overly restrictive. Every length, size and count default is read from
 * the matching {@code *_DEFAULT} constant in {@link SecurityDefaults}, which is the single source
 * of truth for those values - consult it rather than this list for the current numerals:</p>
 * <ul>
 *   <li>Path length: {@link SecurityDefaults#MAX_PATH_LENGTH_DEFAULT}</li>
 *   <li>Parameter name/value length: {@link SecurityDefaults#MAX_PARAMETER_NAME_LENGTH_DEFAULT} /
 *       {@link SecurityDefaults#MAX_PARAMETER_VALUE_LENGTH_DEFAULT}</li>
 *   <li>Header name/value length: {@link SecurityDefaults#MAX_HEADER_NAME_LENGTH_DEFAULT} /
 *       {@link SecurityDefaults#MAX_HEADER_VALUE_LENGTH_DEFAULT}</li>
 *   <li>Cookie name/value length: {@link SecurityDefaults#MAX_COOKIE_NAME_LENGTH_DEFAULT} /
 *       {@link SecurityDefaults#MAX_COOKIE_VALUE_LENGTH_DEFAULT}</li>
 *   <li>Body size: {@link SecurityDefaults#MAX_BODY_SIZE_DEFAULT}</li>
 *   <li>Parameter/header/cookie count: {@link SecurityDefaults#MAX_PARAMETER_COUNT_DEFAULT} /
 *       {@link SecurityDefaults#MAX_HEADER_COUNT_DEFAULT} /
 *       {@link SecurityDefaults#MAX_COOKIE_COUNT_DEFAULT}</li>
 *   <li>Null bytes and control characters: blocked</li>
 *   <li>Line breaks in parameter values: {@code true} - accepted as form data</li>
 *   <li>Percent-encoded line breaks in headers and cookies: {@code false} - {@code %0d} and
 *       {@code %0a} are rejected like the raw character</li>
 *   <li>Extended ASCII: {@code false} - blocked. Note this flag also gates <em>all</em> Unicode
 *       above 255 for {@code HEADER_VALUE} and {@code BODY}, so those two types are ASCII-only
 *       unless the integrator opts in with {@link #allowExtendedAscii(boolean)}</li>
 *   <li>Unicode normalization: {@code true} - the canonical form is the value handed downstream</li>
 * </ul>
 *
 * @since 1.0
 * @see SecurityConfiguration
 */
public class SecurityConfigurationBuilder {

    // Path Security defaults
    private int maxPathLength = SecurityDefaults.MAX_PATH_LENGTH_DEFAULT;
    private boolean allowDoubleEncoding = false;

    // Parameter Security defaults
    private int maxParameterNameLength = SecurityDefaults.MAX_PARAMETER_NAME_LENGTH_DEFAULT;
    private int maxParameterValueLength = SecurityDefaults.MAX_PARAMETER_VALUE_LENGTH_DEFAULT;

    // Header Security defaults
    private int maxHeaderNameLength = SecurityDefaults.MAX_HEADER_NAME_LENGTH_DEFAULT;
    private int maxHeaderValueLength = SecurityDefaults.MAX_HEADER_VALUE_LENGTH_DEFAULT;

    // Cookie Security defaults
    private int maxCookieNameLength = SecurityDefaults.MAX_COOKIE_NAME_LENGTH_DEFAULT;
    private int maxCookieValueLength = SecurityDefaults.MAX_COOKIE_VALUE_LENGTH_DEFAULT;

    // Body Security defaults
    private long maxBodySize = SecurityDefaults.MAX_BODY_SIZE_DEFAULT;

    // Encoding Security defaults. allowExtendedAscii stays a plain literal on purpose:
    // SecurityDefaults declares no ALLOW_EXTENDED_ASCII_DEFAULT counterpart, its false default is
    // the settled outcome of PLAN-02 and ADR-0020, and minting a new public constant for it would
    // add published surface rather than remove duplication.
    private boolean allowNullBytes = false;
    private boolean allowControlCharacters = false;
    private boolean allowLineBreaksInParameterValues = true;
    private boolean allowEncodedLineBreaksInHeadersAndCookies = false;
    private boolean allowEncodedPathSeparators = false;
    private boolean allowPathParameters = false;
    private boolean allowExtendedAscii = false;
    private boolean normalizeUnicode = true;

    // General Policy defaults
    private boolean caseSensitiveComparison = false;
    private boolean failOnSuspiciousPatterns = false;

    // Cookie Security defaults (opt-in; enforced by CookiePrefixValidationStage.validateCookie)
    private boolean requireSecureCookies = false;
    private boolean requireHttpOnlyCookies = false;

    // Collection count defaults (enforced by RequestCollectionValidator)
    private int maxParameterCount = SecurityDefaults.MAX_PARAMETER_COUNT_DEFAULT;
    private int maxHeaderCount = SecurityDefaults.MAX_HEADER_COUNT_DEFAULT;
    private int maxCookieCount = SecurityDefaults.MAX_COOKIE_COUNT_DEFAULT;

    // Allow/block list defaults (empty = allow-all / block-none; enforced by AllowBlockListStage)
    private Set<String> allowedHeaderNames = Set.of();
    private Set<String> blockedHeaderNames = Set.of();
    private Set<String> allowedContentTypes = Set.of();
    private Set<String> blockedContentTypes = Set.of();

    // Content block-list defaults (empty = block-none; enforced by PatternMatchingStage)
    private Set<String> blockedPathPatterns = Set.of();
    private Set<String> blockedParameterNames = Set.of();

    /**
     * Package-private constructor for internal use.
     */
    SecurityConfigurationBuilder() {
        // Initialize with default values already set above
    }

    // === Path Security Methods ===

    /**
     * Sets the maximum allowed path length.
     *
     * @param maxLength Maximum path length in characters (must be positive)
     * @return This builder for method chaining
     * @throws IllegalArgumentException if maxLength is not positive
     */
    public SecurityConfigurationBuilder maxPathLength(int maxLength) {
        if (maxLength <= 0) {
            throw new IllegalArgumentException("maxPathLength must be positive, got: " + maxLength);
        }
        this.maxPathLength = maxLength;
        return this;
    }

    /**
     * Sets the retained {@code allowDoubleEncoding} property, which <strong>no longer gates any
     * validation path</strong>.
     *
     * <p>PLAN-01 made both of {@code DecodingStage}'s double-encoding gates unconditional
     * (ADR-0017), so a double-encoded input such as {@code %252e} is rejected whatever this flag is
     * set to. Setting it {@code true} does not permit double-encoded input; the only observable
     * effect is on what {@link SecurityConfiguration#isStrict()} and
     * {@link SecurityConfiguration#isLenient()} report.</p>
     *
     * @param allow the value to record; it does not enable or disable any validation
     * @return This builder for method chaining
     */
    public SecurityConfigurationBuilder allowDoubleEncoding(boolean allow) {
        this.allowDoubleEncoding = allow;
        return this;
    }

    // === Parameter Security Methods ===

    /**
     * Sets the maximum length for parameter names.
     *
     * @param maxLength Maximum name length (must be positive)
     * @return This builder for method chaining
     * @throws IllegalArgumentException if maxLength is not positive
     */
    public SecurityConfigurationBuilder maxParameterNameLength(int maxLength) {
        if (maxLength <= 0) {
            throw new IllegalArgumentException("maxParameterNameLength must be positive, got: " + maxLength);
        }
        this.maxParameterNameLength = maxLength;
        return this;
    }

    /**
     * Sets the maximum length for parameter values.
     *
     * @param maxLength Maximum value length (must be positive)
     * @return This builder for method chaining
     * @throws IllegalArgumentException if maxLength is not positive
     */
    public SecurityConfigurationBuilder maxParameterValueLength(int maxLength) {
        if (maxLength <= 0) {
            throw new IllegalArgumentException("maxParameterValueLength must be positive, got: " + maxLength);
        }
        this.maxParameterValueLength = maxLength;
        return this;
    }

    // === Header Security Methods ===

    /**
     * Sets the maximum length for header names.
     *
     * @param maxLength Maximum name length (must be positive)
     * @return This builder for method chaining
     * @throws IllegalArgumentException if maxLength is not positive
     */
    public SecurityConfigurationBuilder maxHeaderNameLength(int maxLength) {
        if (maxLength <= 0) {
            throw new IllegalArgumentException("maxHeaderNameLength must be positive, got: " + maxLength);
        }
        this.maxHeaderNameLength = maxLength;
        return this;
    }

    /**
     * Sets the maximum length for header values.
     *
     * @param maxLength Maximum value length (must be positive)
     * @return This builder for method chaining
     * @throws IllegalArgumentException if maxLength is not positive
     */
    public SecurityConfigurationBuilder maxHeaderValueLength(int maxLength) {
        if (maxLength <= 0) {
            throw new IllegalArgumentException("maxHeaderValueLength must be positive, got: " + maxLength);
        }
        this.maxHeaderValueLength = maxLength;
        return this;
    }

    // === Cookie Security Methods ===

    /**
     * Sets the maximum length for cookie names.
     *
     * @param maxLength Maximum name length (must be positive)
     * @return This builder for method chaining
     * @throws IllegalArgumentException if maxLength is not positive
     */
    public SecurityConfigurationBuilder maxCookieNameLength(int maxLength) {
        if (maxLength <= 0) {
            throw new IllegalArgumentException("maxCookieNameLength must be positive, got: " + maxLength);
        }
        this.maxCookieNameLength = maxLength;
        return this;
    }

    /**
     * Sets the maximum length for cookie values.
     *
     * @param maxLength Maximum value length (must be positive)
     * @return This builder for method chaining
     * @throws IllegalArgumentException if maxLength is not positive
     */
    public SecurityConfigurationBuilder maxCookieValueLength(int maxLength) {
        if (maxLength <= 0) {
            throw new IllegalArgumentException("maxCookieValueLength must be positive, got: " + maxLength);
        }
        this.maxCookieValueLength = maxLength;
        return this;
    }

    // === Body Security Methods ===

    /**
     * Sets the maximum body size in bytes.
     *
     * @param maxSize Maximum body size (must be non-negative)
     * @return This builder for method chaining
     * @throws IllegalArgumentException if maxSize is negative
     */
    public SecurityConfigurationBuilder maxBodySize(long maxSize) {
        if (maxSize < 0) {
            throw new IllegalArgumentException("maxBodySize must be non-negative, got: " + maxSize);
        }
        this.maxBodySize = maxSize;
        return this;
    }

    // === Encoding Security Methods ===

    /**
     * Sets whether null bytes are allowed in content.
     *
     * @param allow true to allow null bytes, false to block them
     * @return This builder for method chaining
     */
    public SecurityConfigurationBuilder allowNullBytes(boolean allow) {
        this.allowNullBytes = allow;
        return this;
    }

    /**
     * Sets whether control characters are allowed in content.
     *
     * <p>The flag does not reach every control character. Whatever it is set to, header and cookie
     * names and values and parameter names reject every C0 control character other than the HTAB a
     * header value admits, a URL path rejects CR and LF, raw and percent-encoded (ADR-0026), and
     * the C1 range is rejected for every validation type. Line breaks in parameter values have
     * their own flag, {@link #allowLineBreaksInParameterValues(boolean)}.</p>
     *
     * @param allow true to allow control characters, false to block them
     * @return This builder for method chaining
     */
    public SecurityConfigurationBuilder allowControlCharacters(boolean allow) {
        this.allowControlCharacters = allow;
        return this;
    }

    /**
     * Sets whether decoded CR ({@code U+000D}) and LF ({@code U+000A}) are tolerated inside
     * query-parameter values.
     *
     * <p>Consulted by {@code DecodingStage} for {@code PARAMETER_VALUE} <em>only</em>.
     * {@code BODY} and every header and cookie type are unaffected, because form-encoded bodies and
     * multi-line header values legitimately carry line breaks. TAB ({@code U+0009}) is never gated
     * by this flag.</p>
     *
     * <p>Default: {@code true}, as in {@code defaults()} and {@code lenient()} - a line break is
     * ordinary form data, for example a multi-line {@code textarea}. Set it to {@code false} to
     * reject decoded line breaks in parameter values, as {@code strict()} and {@code paranoid()}
     * do (ADR-0026). An application that leaves it {@code true} must never write a parameter value
     * unescaped into a response header.</p>
     *
     * @param allow true to tolerate decoded CR/LF in parameter values, false to reject them
     * @return This builder for method chaining
     */
    public SecurityConfigurationBuilder allowLineBreaksInParameterValues(boolean allow) {
        this.allowLineBreaksInParameterValues = allow;
        return this;
    }

    /**
     * Sets whether a percent-encoded CR or LF ({@code %0d}, {@code %0a}, either hex-digit case) is
     * tolerated in a header or cookie name or value.
     *
     * <p>HTTP does not percent-decode a field, and neither does this library, so the sequence is
     * ordinary text here. It becomes a line break in whatever decodes the value afterwards - a
     * cookie parser, or a proxy that copies the decoded value into an upstream request - which is
     * how an encoded CRLF in a {@code Cookie} value turns into a request-splitting attack.
     * Consulted by {@code CharacterValidationStage} for {@code HEADER_NAME}, {@code HEADER_VALUE},
     * {@code COOKIE_NAME} and {@code COOKIE_VALUE}; the raw CR or LF is rejected in these
     * components whatever this flag is set to.</p>
     *
     * <p>Default: {@code false}, as in {@code defaults()}, {@code strict()} and {@code paranoid()}
     * (ADR-0026). Set it to {@code true}, as {@code lenient()} does, only if nothing behind this
     * library decodes a header or cookie value without validating the result - for example to
     * accept a {@code Referer} whose URL carries a multi-line form field.</p>
     *
     * <pre>
     * SecurityConfiguration config = SecurityConfiguration.builder()
     *         .allowEncodedLineBreaksInHeadersAndCookies(true)
     *         .build();
     * </pre>
     *
     * @param allow true to tolerate {@code %0d} and {@code %0a} in header and cookie names and
     *        values, false to reject them
     * @return This builder for method chaining
     */
    public SecurityConfigurationBuilder allowEncodedLineBreaksInHeadersAndCookies(boolean allow) {
        this.allowEncodedLineBreaksInHeadersAndCookies = allow;
        return this;
    }

    /**
     * Sets whether a percent-encoded path separator ({@code %2F} for {@code /}, {@code %5C} for
     * {@code \}, either hex-digit case) is tolerated in a URL path.
     *
     * <p>Under RFC 3986 the encoded form is data inside one path segment; it is not equivalent to
     * the separator. The path pipeline returns the decoded path, so an accepted
     * {@code /files/a%2Fb} comes back as {@code /files/a/b} - a path with one segment more than
     * the request named and more than a proxy in front of the application saw. Consulted by
     * {@code DecodingStage} for {@code URL_PATH} only; an encoded separator in a parameter name or
     * value is ordinary data and is not affected. A traversal spelled with an encoded separator
     * ({@code ..%2F}) is rejected with {@code PATH_TRAVERSAL_DETECTED} whatever this flag is set
     * to.</p>
     *
     * <p>Default: {@code false}, as in {@code defaults()}, {@code strict()} and {@code paranoid()}
     * (ADR-0029); the sequence is then rejected with {@code ENCODED_PATH_SEPARATOR}, as the Jakarta
     * Servlet 6.0 specification, Tomcat and Apache httpd do by default. Set it to {@code true}, as
     * {@code lenient()} does, only for an API whose path identifiers legitimately contain an
     * encoded separator, and then treat the returned path as one that must not be split into
     * segments again.</p>
     *
     * <pre>
     * SecurityConfiguration config = SecurityConfiguration.builder()
     *         .allowEncodedPathSeparators(true)
     *         .build();
     * </pre>
     *
     * @param allow true to tolerate {@code %2F} and {@code %5C} in a URL path and return them
     *        decoded, false to reject them
     * @return This builder for method chaining
     */
    public SecurityConfigurationBuilder allowEncodedPathSeparators(boolean allow) {
        this.allowEncodedPathSeparators = allow;
        return this;
    }

    /**
     * Sets whether a path parameter (matrix parameter) - a {@code ;} in a URL path, written
     * literally or as {@code %3B} / {@code %3b} - is tolerated.
     *
     * <p>A Servlet-style container strips everything from the {@code ;} to the end of the segment
     * before it matches the path. A proxy that matches the path as written and a back-end that
     * strips the parameter therefore disagree about the route: {@code /api;x=1/admin} is
     * {@code /api/admin} to the back-end. A {@code ;} in a parameter value is ordinary data
     * and is not affected. The literal and the encoded spelling receive the same verdict under
     * either setting. A {@code ..} segment that carries a path parameter ({@code /..;/}) is
     * rejected whatever this flag is set to.</p>
     *
     * <p>Two stages read the flag, both for {@code URL_PATH} only:</p>
     * <ul>
     *   <li>{@code PathParameterPolicyStage}, which the URL-path pipeline applies behind its
     *       stages, rejects a {@code ;} in the decoded path with
     *       {@code MATRIX_PARAMETER_DETECTED} when the flag is {@code false}.</li>
     *   <li>{@code PatternMatchingStage} reads it twice. It names the verdict for a {@code ..}
     *       segment that carries a path parameter: {@code MATRIX_PARAMETER_DETECTED} when the
     *       flag is {@code false}, {@code PATH_TRAVERSAL_DETECTED} when it is {@code true}. And
     *       when the flag is {@code true} it compares each segment with the configured
     *       {@code blockedPathPatterns} without its path parameter as well, so that
     *       {@code /config/etc;x/settings} is found by the entry {@code etc}.</li>
     * </ul>
     * <p>{@code DecodingStage} does not read it.</p>
     *
     * <p>Default: {@code false}, as in {@code defaults()}, {@code strict()} and {@code paranoid()}
     * (ADR-0030); the path is then rejected with {@code MATRIX_PARAMETER_DETECTED}, as Spring
     * Security's {@code StrictHttpFirewall} does by default. Set it to {@code true}, as
     * {@code lenient()} does, only for an API that addresses resources with matrix parameters,
     * and then take no route or access decision on the path as written.</p>
     *
     * <pre>
     * SecurityConfiguration config = SecurityConfiguration.builder()
     *         .allowPathParameters(true)
     *         .build();
     * </pre>
     *
     * @param allow true to tolerate a {@code ;} in a URL path, false to reject it
     * @return This builder for method chaining
     * @since 3.4
     */
    public SecurityConfigurationBuilder allowPathParameters(boolean allow) {
        this.allowPathParameters = allow;
        return this;
    }

    /**
     * Sets whether extended ASCII characters (160-255) are allowed in content.
     * For URL paths and parameters, this only affects characters 160-255.
     * For {@code HEADER_VALUE} and {@code BODY} it additionally gates <em>all</em> Unicode above
     * 255, so leaving it at its {@code false} default makes those two types ASCII-only.
     *
     * <p>The C1 range (128-159) is rejected unconditionally and is not reachable through this
     * flag.</p>
     *
     * <p>Default: {@code false} (fail-secure). {@code SecurityConfiguration.lenient()} enables it.</p>
     *
     * @param allow true to allow extended ASCII and applicable Unicode characters, false to block them
     * @return This builder for method chaining
     */
    public SecurityConfigurationBuilder allowExtendedAscii(boolean allow) {
        this.allowExtendedAscii = allow;
        return this;
    }

    /**
     * Sets whether Unicode normalization is performed during decoding.
     *
     * <p>When enabled, input is canonicalized and the canonical form is passed to downstream
     * stages (normalize-and-continue). The stage rejects input only when a fold introduces a
     * structurally significant separator (such as a fullwidth solidus folding to {@code /});
     * benign compatibility folds of legitimate international text are preserved. When disabled,
     * input is left as-is.</p>
     *
     * @param normalize true to canonicalize Unicode, false to leave as-is
     * @return This builder for method chaining
     */
    public SecurityConfigurationBuilder normalizeUnicode(boolean normalize) {
        this.normalizeUnicode = normalize;
        return this;
    }

    /**
     * Configures encoding security settings in one call.
     *
     * @param allowNulls Whether to allow null bytes
     * @param allowControls Whether to allow control characters
     * @param allowHighBit Whether to allow high-bit characters
     * @param normalizeUni Whether to normalize Unicode
     * @return This builder for method chaining
     */
    public SecurityConfigurationBuilder encoding(boolean allowNulls, boolean allowControls,
            boolean allowHighBit, boolean normalizeUni) {
        return allowNullBytes(allowNulls)
                .allowControlCharacters(allowControls)
                .allowExtendedAscii(allowHighBit)
                .normalizeUnicode(normalizeUni);
    }

    // === General Policy Methods ===

    /**
     * Sets whether string comparisons should be case-sensitive.
     *
     * <p><strong>Warning: {@code true} can only weaken attack-pattern matching.</strong> With
     * {@code false} (the default) both the input and the pattern set are lowercased before
     * comparison, so case-insensitive matching detects a superset of what case-sensitive matching
     * detects. Enabling case sensitivity therefore never increases detection. Concretely,
     * {@link de.cuioss.http.security.config.SecurityDefaults#PROTOCOL_HANDLER_SCHEMES},
     * {@link de.cuioss.http.security.config.SecurityDefaults#SENSITIVE_PATH_PATTERNS} and
     * {@link de.cuioss.http.security.config.SecurityDefaults#SUSPICIOUS_PARAMETER_NAMES} are
     * all-lowercase literals, so under {@code true} they match nothing mixed-case - inputs such
     * as {@code JavaScript:alert(1)} and {@code /ETC/passwd} pass. The same holds for any
     * caller-supplied block-list seeded via {@link #blockedPathPatterns(Set)} or
     * {@link #blockedParameterNames(Set)}: seeding it from
     * {@code SecurityDefaults.SENSITIVE_PATH_PATTERNS} reproduces the
     * {@link SecurityConfiguration#paranoid()} detection, and enabling case
     * sensitivity narrows that detection to the literal spellings. ({@link
     * de.cuioss.http.security.config.SecurityDefaults#PATH_TRAVERSAL_PATTERNS} is deliberately
     * mixed-case rather than all-lowercase, but under {@code true} it still matches only the case
     * permutations it literally enumerates.)</p>
     *
     * @param caseSensitive true for case-sensitive comparisons
     * @return This builder for method chaining
     */
    public SecurityConfigurationBuilder caseSensitiveComparison(boolean caseSensitive) {
        this.caseSensitiveComparison = caseSensitive;
        return this;
    }

    /**
     * Sets whether to fail when a URL path or parameter value starts with one of the
     * {@link de.cuioss.http.security.config.SecurityDefaults#PROTOCOL_HANDLER_SCHEMES}.
     *
     * <p>For a header value the flag governs the same check with a smaller set: a value that starts
     * with one of the {@link SecurityDefaults#HEADER_VALUE_SCRIPT_SCHEMES} is rejected.</p>
     *
     * <p>That structural scheme check is this flag's entire scope. The application-layer content
     * judgement - sensitive filesystem paths and suspicious parameter names - is governed by
     * {@link #blockedPathPatterns(Set)} and {@link #blockedParameterNames(Set)}, each gated on its
     * own list being non-empty rather than on this flag.</p>
     *
     * <p>With {@code false}, a scheme match is allowed through <em>silently</em>:
     * {@code PatternMatchingStage} does not log, count or otherwise report it.</p>
     *
     * @param fail true to reject input on a protocol-handler scheme match, false to allow it silently
     * @return This builder for method chaining
     */
    public SecurityConfigurationBuilder failOnSuspiciousPatterns(boolean fail) {
        this.failOnSuspiciousPatterns = fail;
        return this;
    }

    // === Cookie Security Methods ===

    /**
     * Sets whether cookies must carry the {@code Secure} attribute.
     *
     * <p>Enforced by {@code CookiePrefixValidationStage.validateCookie(Cookie)}. Opt-in
     * (default {@code false}); meaningful only for attribute-bearing (Set-Cookie) cookies,
     * not for request {@code Cookie}-header {@code name=value} pairs.</p>
     *
     * @param require true to require the Secure attribute on validated cookies
     * @return This builder for method chaining
     */
    public SecurityConfigurationBuilder requireSecureCookies(boolean require) {
        this.requireSecureCookies = require;
        return this;
    }

    /**
     * Sets whether cookies must carry the {@code HttpOnly} attribute.
     *
     * <p>Enforced by {@code CookiePrefixValidationStage.validateCookie(Cookie)}. Opt-in
     * (default {@code false}); meaningful only for attribute-bearing (Set-Cookie) cookies.</p>
     *
     * @param require true to require the HttpOnly attribute on validated cookies
     * @return This builder for method chaining
     */
    public SecurityConfigurationBuilder requireHttpOnlyCookies(boolean require) {
        this.requireHttpOnlyCookies = require;
        return this;
    }

    // === Collection Count Methods ===

    /**
     * Sets the maximum number of request parameters.
     *
     * <p>Enforced by the collection-level {@code RequestCollectionValidator} (a single-value
     * pipeline cannot count a collection). Defends against parameter-flood / hash-collision DoS.</p>
     *
     * @param maxCount Maximum parameter count (must be positive)
     * @return This builder for method chaining
     * @throws IllegalArgumentException if maxCount is not positive
     */
    public SecurityConfigurationBuilder maxParameterCount(int maxCount) {
        if (maxCount <= 0) {
            throw new IllegalArgumentException("maxParameterCount must be positive, got: " + maxCount);
        }
        this.maxParameterCount = maxCount;
        return this;
    }

    /**
     * Sets the maximum number of request headers.
     *
     * <p>Enforced by the collection-level {@code RequestCollectionValidator}.</p>
     *
     * @param maxCount Maximum header count (must be positive)
     * @return This builder for method chaining
     * @throws IllegalArgumentException if maxCount is not positive
     */
    public SecurityConfigurationBuilder maxHeaderCount(int maxCount) {
        if (maxCount <= 0) {
            throw new IllegalArgumentException("maxHeaderCount must be positive, got: " + maxCount);
        }
        this.maxHeaderCount = maxCount;
        return this;
    }

    /**
     * Sets the maximum number of request cookies.
     *
     * <p>Enforced by the collection-level {@code RequestCollectionValidator}.</p>
     *
     * @param maxCount Maximum cookie count (must be positive)
     * @return This builder for method chaining
     * @throws IllegalArgumentException if maxCount is not positive
     */
    public SecurityConfigurationBuilder maxCookieCount(int maxCount) {
        if (maxCount <= 0) {
            throw new IllegalArgumentException("maxCookieCount must be positive, got: " + maxCount);
        }
        this.maxCookieCount = maxCount;
        return this;
    }

    // === Header / Content-Type Allow-Block List Methods ===

    /**
     * Sets the case-insensitive allow-list of header names. An empty set (the default) means
     * allow-all. Names are compared in their folded form, in which {@code _} and {@code -} are one
     * character, so an allowed {@code X-Request-Id} also admits {@code X_Request_Id}. Enforced by
     * {@code AllowBlockListStage} in the header-name pipeline.
     *
     * @param headerNames allowed header names (null is treated as empty)
     * @return This builder for method chaining
     */
    public SecurityConfigurationBuilder allowedHeaderNames(@Nullable Set<String> headerNames) {
        this.allowedHeaderNames = headerNames == null ? Set.of() : Set.copyOf(headerNames);
        return this;
    }

    /**
     * Sets the case-insensitive block-list of header names (takes precedence over the allow-list).
     * Names are compared in their folded form, in which {@code _} and {@code -} are one character,
     * so a blocked {@code X-User-Id} also blocks {@code X_User_Id}. Enforced by
     * {@code AllowBlockListStage} in the header-name pipeline.
     *
     * @param headerNames blocked header names (null is treated as empty)
     * @return This builder for method chaining
     */
    public SecurityConfigurationBuilder blockedHeaderNames(@Nullable Set<String> headerNames) {
        this.blockedHeaderNames = headerNames == null ? Set.of() : Set.copyOf(headerNames);
        return this;
    }

    /**
     * Sets the case-insensitive allow-list of content types. An empty set (the default) means
     * allow-all. Enforced by the content-type validator ({@code AllowBlockListStage}).
     *
     * @param contentTypes allowed content types (null is treated as empty)
     * @return This builder for method chaining
     */
    public SecurityConfigurationBuilder allowedContentTypes(@Nullable Set<String> contentTypes) {
        this.allowedContentTypes = contentTypes == null ? Set.of() : Set.copyOf(contentTypes);
        return this;
    }

    /**
     * Sets the case-insensitive block-list of content types (takes precedence over the allow-list).
     * Enforced by the content-type validator ({@code AllowBlockListStage}).
     *
     * @param contentTypes blocked content types (null is treated as empty)
     * @return This builder for method chaining
     */
    public SecurityConfigurationBuilder blockedContentTypes(@Nullable Set<String> contentTypes) {
        this.blockedContentTypes = contentTypes == null ? Set.of() : Set.copyOf(contentTypes);
        return this;
    }

    // === Content Block-List Methods ===

    /**
     * Sets the block-list of sensitive path literals. An empty set (the default) means block-none.
     * Enforced by {@code PatternMatchingStage} for URL paths and parameter values whenever the set
     * is non-empty, matching a whole {@code /}-delimited path segment.
     *
     * <p>Seeding this from {@link SecurityDefaults#SENSITIVE_PATH_PATTERNS} reproduces the
     * {@link SecurityConfiguration#paranoid()} path detection - it is gated on the list being
     * non-empty, not on {@code failOnSuspiciousPatterns}. This builder always starts from the
     * <em>default</em> preset, so the result carries the default strictness; to carry the same
     * block-list onto another base preset use
     * {@link SecurityConfiguration#withContentBlockLists(Set, Set)} instead.</p>
     *
     * @param pathPatterns blocked path literals (null is treated as empty)
     * @return This builder for method chaining
     */
    public SecurityConfigurationBuilder blockedPathPatterns(@Nullable Set<String> pathPatterns) {
        this.blockedPathPatterns = pathPatterns == null ? Set.of() : Set.copyOf(pathPatterns);
        return this;
    }

    /**
     * Sets the block-list of parameter names. An empty set (the default) means block-none.
     * Enforced by {@code PatternMatchingStage} for parameter names whenever the set is non-empty,
     * matching by exact string equality (never as a substring, so {@code transcript} is not
     * rejected by a {@code script} entry).
     *
     * <p>Seeding this from {@link SecurityDefaults#SUSPICIOUS_PARAMETER_NAMES} reproduces the
     * {@link SecurityConfiguration#paranoid()} parameter-name detection on the default preset;
     * to carry it onto another base preset use
     * {@link SecurityConfiguration#withContentBlockLists(Set, Set)} instead.</p>
     *
     * @param parameterNames blocked parameter names (null is treated as empty)
     * @return This builder for method chaining
     */
    public SecurityConfigurationBuilder blockedParameterNames(@Nullable Set<String> parameterNames) {
        this.blockedParameterNames = parameterNames == null ? Set.of() : Set.copyOf(parameterNames);
        return this;
    }

    /**
     * Builds the SecurityConfiguration with the current settings.
     *
     * @return A new immutable SecurityConfiguration instance
     * @throws IllegalArgumentException if any configuration values are invalid
     */
    public SecurityConfiguration build() {
        return new SecurityConfiguration(
                maxPathLength, allowDoubleEncoding,
                maxParameterNameLength, maxParameterValueLength,
                maxHeaderNameLength, maxHeaderValueLength,
                maxCookieNameLength, maxCookieValueLength,
                maxBodySize,
                allowNullBytes, allowControlCharacters, allowLineBreaksInParameterValues,
                allowEncodedLineBreaksInHeadersAndCookies, allowEncodedPathSeparators,
                allowPathParameters, allowExtendedAscii, normalizeUnicode,
                caseSensitiveComparison, failOnSuspiciousPatterns,
                requireSecureCookies, requireHttpOnlyCookies,
                maxParameterCount, maxHeaderCount, maxCookieCount,
                allowedHeaderNames, blockedHeaderNames, allowedContentTypes, blockedContentTypes,
                blockedPathPatterns, blockedParameterNames
        );
    }
}
