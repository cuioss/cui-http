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

import java.util.Set;

/**
 * Collection of default values and constants for HTTP security configuration.
 *
 * <p>This class provides centralized constants for all security-related configuration values,
 * making it easy to reference standard limits, common patterns, and recommended settings
 * across the HTTP security validation system.</p>
 *
 * <h3>Design Principles</h3>
 * <ul>
 *   <li><strong>Centralized Constants</strong> - Single source of truth for all defaults</li>
 *   <li><strong>Security-First</strong> - Defaults prioritize security while maintaining usability</li>
 *   <li><strong>Industry Standards</strong> - Based on RFC specifications and best practices</li>
 *   <li><strong>Categorized</strong> - Organized by HTTP component type for easy navigation</li>
 * </ul>
 *
 * <h3>Constant Categories</h3>
 * <ul>
 *   <li><strong>Length Limits</strong> - Maximum sizes for various HTTP components</li>
 *   <li><strong>Count Limits</strong> - Maximum quantities for collections</li>
 *   <li><strong>Security Patterns</strong> - Common attack patterns to detect</li>
 *   <li><strong>Configuration Presets</strong> - Pre-built configurations for common scenarios</li>
 * </ul>
 *
 * <h3>Count Constants</h3>
 * <p>The parameter, header and cookie count limits are the preset defaults enforced by
 * {@code RequestCollectionValidator}. Each component has one constant per preset; the constants
 * themselves are the source of truth for the actual limits, so they are linked rather than
 * restated here:</p>
 * <ul>
 *   <li><strong>Parameters</strong> - {@link #MAX_PARAMETER_COUNT_STRICT},
 *       {@link #MAX_PARAMETER_COUNT_DEFAULT}, {@link #MAX_PARAMETER_COUNT_LENIENT}</li>
 *   <li><strong>Headers</strong> - {@link #MAX_HEADER_COUNT_STRICT},
 *       {@link #MAX_HEADER_COUNT_DEFAULT}, {@link #MAX_HEADER_COUNT_LENIENT}</li>
 *   <li><strong>Cookies</strong> - {@link #MAX_COOKIE_COUNT_STRICT},
 *       {@link #MAX_COOKIE_COUNT_DEFAULT}, {@link #MAX_COOKIE_COUNT_LENIENT}</li>
 * </ul>
 *
 * <h3>Usage Examples</h3>
 * <pre>
 * // Use constants in configuration
 * SecurityConfiguration config = SecurityConfiguration.builder()
 *     .maxPathLength(SecurityDefaults.MAX_PATH_LENGTH_DEFAULT)
 *     .maxParameterValueLength(SecurityDefaults.MAX_PARAMETER_VALUE_LENGTH_DEFAULT)
 *     .build();
 *
 * // Enforce the count limits. The validator counts value instances rather than keys, so a
 * // single parameter name carrying many values cannot evade maxParameterCount.
 * RequestCollectionValidator validator = new RequestCollectionValidator(config, counter);
 * validator.validateParameters(request.getParameterMap());
 *
 * // Check against limits (UrlSecurityException is builder-constructed; its constructor is private)
 * if (path.length() > SecurityDefaults.MAX_PATH_LENGTH_STRICT) {
 *     throw UrlSecurityException.builder()
 *             .failureType(UrlSecurityFailureType.PATH_TOO_LONG)
 *             .validationType(ValidationType.URL_PATH)
 *             .originalInput(path)
 *             .build();
 * }
 *
 * // Use pattern constants
 * if (SecurityDefaults.PATH_TRAVERSAL_PATTERNS.stream().anyMatch(input::contains)) {
 *     // Handle path traversal attempt
 * }
 * </pre>
 *
 * @since 1.0
 * @see SecurityConfiguration
 * @see SecurityConfigurationBuilder
 */
public final class SecurityDefaults {

    /**
     * Private constructor to prevent instantiation.
     */
    private SecurityDefaults() {
        // Utility class - no instances
    }

    // ========== PATH SECURITY CONSTANTS ==========

    /** Maximum path length for strict security configurations */
    public static final int MAX_PATH_LENGTH_STRICT = 1024;

    /** Maximum path length for default security configurations */
    public static final int MAX_PATH_LENGTH_DEFAULT = 4096;

    /** Maximum path length for lenient security configurations */
    public static final int MAX_PATH_LENGTH_LENIENT = 8192;

    /** Common path traversal patterns to detect */
    public static final Set<String> PATH_TRAVERSAL_PATTERNS = Set.of(
            // Basic patterns
            "../", "..\\", "..\\/",

            // URL encoded patterns
            "..%2F", "..%5C", "%2E%2E/", "%2e%2e/", "%2E%2E%2F", "%2e%2e%2f",
            "%2e%2e%5c", "%2E%2E%5C", "%2f%2e%2e", "%5c%2e%2e",

            // Double encoded patterns
            "%252e%252e%252f", "%252e%252e%255c", "%252e%252e/", "%252e%252e\\",

            // Mixed patterns
            "....//", "....\\\\", ".%2E/", ".%2e/", "..//", "..\\\\",
            "%2e%2e//", "%2e%2e\\\\", "..%2f/", "..%5c\\", "..%2f", "..%5c", "/%2e%2e/",

            // UTF-8 overlong encodings (common bypass attempts)
            // %c0%af = overlong '/', %c1%9c = overlong '\', %c0%ae = overlong '.'
            "..%c0%af", "..%c1%9c", "%c0%ae%c0%ae%c0%af", "%c0%ae%c0%ae%c1%9c"
    );

    /**
     * URI scheme prefixes whose presence at the start of a URL path or parameter value is a
     * <em>structural</em> statement about the input: a path component may never begin with a
     * protocol handler. Enforced by {@code PatternMatchingStage} whenever
     * {@link SecurityConfiguration#failOnSuspiciousPatterns()} is enabled (as it is under
     * {@link SecurityConfiguration#strict()}).
     */
    public static final Set<String> PROTOCOL_HANDLER_SCHEMES = Set.of(
            "javascript:", "vbscript:", "data:", "file:"
    );

    /**
     * URI scheme prefixes whose presence at the start of an HTTP header value is decidable from
     * the header value alone (ADR-0015): {@code javascript:} and {@code vbscript:} name code for a
     * browser to run, and no request header carries such a URI as its value. Enforced by
     * {@code PatternMatchingStage} for {@code HEADER_VALUE} whenever
     * {@link SecurityConfiguration#failOnSuspiciousPatterns()} is enabled (as it is under
     * {@link SecurityConfiguration#strict()} and {@link SecurityConfiguration#paranoid()}).
     *
     * <p>The set is deliberately smaller than {@link #PROTOCOL_HANDLER_SCHEMES}. {@code data:} and
     * {@code file:} name a <em>resource</em>, and a header may legitimately carry a resource URI -
     * an application-defined header with a {@code data:} icon, for instance. Whether such a value
     * is hostile depends on the sink the application hands it to, so it is a content judgement no
     * named preset enforces for a header value.</p>
     *
     * @since 3.4
     */
    public static final Set<String> HEADER_VALUE_SCRIPT_SCHEMES = Set.of(
            "javascript:", "vbscript:"
    );

    /**
     * Filesystem paths and configuration filenames whose presence is an <em>application-layer
     * content judgement</em> rather than a structural defect: whether {@code /etc/} in a URL path
     * is an attack depends entirely on whether the application maps paths onto a filesystem.
     *
     * <p>These literals are therefore <strong>not</strong> enforced by any preset below
     * {@link SecurityConfiguration#paranoid()}. Feed this set into
     * {@link SecurityConfiguration#withContentBlockLists(Set, Set)} to reproduce the
     * {@code paranoid()} detection on any other base preset, or into
     * {@link SecurityConfigurationBuilder#blockedPathPatterns(Set)} to reproduce it on the default
     * preset — the builder always starts from the defaults and cannot be seeded from another
     * preset.</p>
     *
     * <p>The Windows entries keep their backslash delimiters, and that spelling is load-bearing in
     * two directions. They are <em>reachable</em> despite {@code CharacterValidationStage} rejecting
     * a raw backslash, because that stage validates the <em>wire</em> form — where {@code %5C} is a
     * well-formed escape — and {@code DecodingStage} then yields a literal backslash without
     * re-checking RFC 3986 character-set membership, so {@code /api/%5cwindows%5csystem32} arrives
     * here as {@code /api/\windows\system32}. And they are <em>safe</em> to match as substrings
     * precisely because a decoded backslash cannot occur in a legitimate URL path: respelling them
     * as bare segments would make {@code users} reject every {@code /users/...} REST route, which is
     * the false-positive class this tiering exists to remove.</p>
     */
    public static final Set<String> SENSITIVE_PATH_PATTERNS = Set.of(
            "/etc/", "/proc/", "/sys/", "/dev/", "/boot/", "/root/",
            "web.xml", "web.config", ".env", ".htaccess", ".htpasswd",
            "\\windows\\", "\\system32\\", "\\users\\", "\\program files\\"
    );

    // ========== PARAMETER SECURITY CONSTANTS ==========

    /** Maximum parameter count for strict security configurations */
    public static final int MAX_PARAMETER_COUNT_STRICT = 20;

    /** Maximum parameter count for default security configurations */
    public static final int MAX_PARAMETER_COUNT_DEFAULT = 100;

    /** Maximum parameter count for lenient security configurations */
    public static final int MAX_PARAMETER_COUNT_LENIENT = 500;

    /** Maximum parameter name length for strict configurations */
    public static final int MAX_PARAMETER_NAME_LENGTH_STRICT = 64;

    /** Maximum parameter name length for default configurations */
    public static final int MAX_PARAMETER_NAME_LENGTH_DEFAULT = 128;

    /** Maximum parameter name length for lenient configurations */
    public static final int MAX_PARAMETER_NAME_LENGTH_LENIENT = 256;

    /** Maximum parameter value length for strict configurations */
    public static final int MAX_PARAMETER_VALUE_LENGTH_STRICT = 1024;

    /** Maximum parameter value length for default configurations */
    public static final int MAX_PARAMETER_VALUE_LENGTH_DEFAULT = 2048;

    /** Maximum parameter value length for lenient configurations */
    public static final int MAX_PARAMETER_VALUE_LENGTH_LENIENT = 8192;

    /**
     * Parameter names that are commonly used in HTTP-layer attacks.
     *
     * <p>Like {@link #SENSITIVE_PATH_PATTERNS} this is an application-layer content judgement, so
     * it is enforced only where it seeds
     * {@link SecurityConfigurationBuilder#blockedParameterNames(Set)} - which
     * {@link SecurityConfiguration#paranoid()} does.</p>
     */
    public static final Set<String> SUSPICIOUS_PARAMETER_NAMES = Set.of(
            "script", "include", "require", "file", "path", "url", "redirect", "forward"
    );

    // ========== HEADER SECURITY CONSTANTS ==========

    /** Maximum header count for strict security configurations */
    public static final int MAX_HEADER_COUNT_STRICT = 20;

    /** Maximum header count for default security configurations */
    public static final int MAX_HEADER_COUNT_DEFAULT = 50;

    /** Maximum header count for lenient security configurations */
    public static final int MAX_HEADER_COUNT_LENIENT = 100;

    /** Maximum header name length for strict configurations */
    public static final int MAX_HEADER_NAME_LENGTH_STRICT = 64;

    /** Maximum header name length for default configurations */
    public static final int MAX_HEADER_NAME_LENGTH_DEFAULT = 128;

    /** Maximum header name length for lenient configurations */
    public static final int MAX_HEADER_NAME_LENGTH_LENIENT = 256;

    /** Maximum header value length for strict configurations */
    public static final int MAX_HEADER_VALUE_LENGTH_STRICT = 1024;

    /** Maximum header value length for default configurations */
    public static final int MAX_HEADER_VALUE_LENGTH_DEFAULT = 2048;

    /** Maximum header value length for lenient configurations */
    public static final int MAX_HEADER_VALUE_LENGTH_LENIENT = 8192;

    // ========== COOKIE SECURITY CONSTANTS ==========

    /** Maximum cookie count for strict security configurations */
    public static final int MAX_COOKIE_COUNT_STRICT = 10;

    /** Maximum cookie count for default security configurations */
    public static final int MAX_COOKIE_COUNT_DEFAULT = 20;

    /** Maximum cookie count for lenient security configurations */
    public static final int MAX_COOKIE_COUNT_LENIENT = 50;

    /** Maximum cookie name length for strict configurations */
    public static final int MAX_COOKIE_NAME_LENGTH_STRICT = 64;

    /** Maximum cookie name length for default configurations */
    public static final int MAX_COOKIE_NAME_LENGTH_DEFAULT = 128;

    /** Maximum cookie name length for lenient configurations */
    public static final int MAX_COOKIE_NAME_LENGTH_LENIENT = 256;

    /** Maximum cookie value length for strict configurations */
    public static final int MAX_COOKIE_VALUE_LENGTH_STRICT = 1024;

    /** Maximum cookie value length for default configurations */
    public static final int MAX_COOKIE_VALUE_LENGTH_DEFAULT = 2048;

    /** Maximum cookie value length for lenient configurations */
    public static final int MAX_COOKIE_VALUE_LENGTH_LENIENT = 8192;

    // ========== BODY SECURITY CONSTANTS ==========

    /** Maximum body size for strict security configurations (1MB) */
    public static final long MAX_BODY_SIZE_STRICT = 1024L * 1024;

    /** Maximum body size for default security configurations (5MB) */
    public static final long MAX_BODY_SIZE_DEFAULT = 5L * 1024 * 1024;

    /** Maximum body size for lenient security configurations (10MB) */
    public static final long MAX_BODY_SIZE_LENIENT = 10L * 1024 * 1024;

    // ========== SIZE LIMITS FOR DIFFERENT SECURITY LEVELS ==========

    /**
     * Configuration preset for strict security requirements.
     *
     * <p>Single source of truth for strict preset semantics -
     * {@link SecurityConfiguration#strict()} delegates to this constant.</p>
     *
     * <p><strong>Line breaks in parameter values are rejected.</strong> A decoded CR or LF in a
     * parameter value is legitimate form data, and it is also what turns a value that is reflected
     * into a response header into a response-splitting attack. This preset does not take that
     * risk: {@code allowLineBreaksInParameterValues} is {@code false} here and in
     * {@link #PARANOID_CONFIGURATION}, which is derived from it (ADR-0026). An application that
     * needs multi-line text in a query parameter derives its configuration with
     * {@link SecurityConfiguration#withLineBreaksInParameterValues(boolean)}.</p>
     *
     * <p><strong>Percent-encoded line breaks in headers and cookies are rejected.</strong>
     * {@code allowEncodedLineBreaksInHeadersAndCookies} is {@code false} here, as in
     * {@link #DEFAULT_CONFIGURATION} and {@link #PARANOID_CONFIGURATION}: a {@code %0d} or
     * {@code %0a} in a header or cookie name or value earns the verdict of the raw character,
     * because a consumer behind the library may decode what the library does not (ADR-0026).
     * {@link SecurityConfiguration#withEncodedLineBreaksInHeadersAndCookies(boolean)} derives the
     * other policy.</p>
     *
     * <p><strong>Percent-encoded path separators are rejected.</strong>
     * {@code allowEncodedPathSeparators} is {@code false} here, as in
     * {@link #DEFAULT_CONFIGURATION} and {@link #PARANOID_CONFIGURATION}: a {@code %2F} or
     * {@code %5C} in a URL path is rejected with {@code ENCODED_PATH_SEPARATOR}, because decoding
     * it would return a path with more segments than the request named (ADR-0029).
     * {@link SecurityConfiguration#withEncodedPathSeparators(boolean)} derives the other
     * policy.</p>
     *
     * <p><strong>Path parameters are rejected.</strong> {@code allowPathParameters} is
     * {@code false} here, as in {@link #DEFAULT_CONFIGURATION} and
     * {@link #PARANOID_CONFIGURATION}: a {@code ;} in a URL path, literal or as {@code %3B}, is
     * rejected with {@code MATRIX_PARAMETER_DETECTED}, because a Servlet-style back-end strips
     * the parameter and then matches another path than the one validated here (ADR-0030).
     * {@link SecurityConfiguration#withPathParameters(boolean)} derives the other policy.</p>
     *
     * <p><strong>Why {@code caseSensitiveComparison} is {@code false} here.</strong>
     * Case-insensitive comparison lowercases both the input and the pattern set, so it matches a
     * superset of what case-sensitive comparison matches - enabling case sensitivity can only
     * reduce detection. Setting it {@code false} is therefore what makes the strict preset detect
     * at least as much as an equivalent hand-built configuration. Concretely,
     * {@link #PROTOCOL_HANDLER_SCHEMES}, {@link #SENSITIVE_PATH_PATTERNS} and
     * {@link #SUSPICIOUS_PARAMETER_NAMES} are all-lowercase literals, so under case-sensitive
     * comparison they cannot match a mixed-case input such as {@code JavaScript:alert(1)} or
     * {@code /ETC/passwd} at all. ({@link #PATH_TRAVERSAL_PATTERNS} is deliberately mixed-case and
     * is unaffected by that particular argument, but it too matches only the case permutations it
     * literally enumerates when comparison is case-sensitive.)</p>
     */
    public static final SecurityConfiguration STRICT_CONFIGURATION = new SecurityConfiguration(
            MAX_PATH_LENGTH_STRICT, false,
            MAX_PARAMETER_NAME_LENGTH_STRICT, MAX_PARAMETER_VALUE_LENGTH_STRICT,
            MAX_HEADER_NAME_LENGTH_STRICT, MAX_HEADER_VALUE_LENGTH_STRICT,
            MAX_COOKIE_NAME_LENGTH_STRICT, MAX_COOKIE_VALUE_LENGTH_STRICT,
            MAX_BODY_SIZE_STRICT,
            false, false, false, // no null bytes, no control chars, no line breaks in parameter values
            false, // no percent-encoded line breaks in headers and cookies
            false, // no percent-encoded path separators in a URL path
            false, // no path parameters (matrix parameters) in a URL path
            false, true, // no extended ASCII, normalize Unicode
            false, true, // case-insensitive comparison (detects a superset), fail on suspicious patterns
            false, false, // requireSecureCookies, requireHttpOnlyCookies (opt-in)
            MAX_PARAMETER_COUNT_STRICT, MAX_HEADER_COUNT_STRICT, MAX_COOKIE_COUNT_STRICT,
            Set.of(), Set.of(), Set.of(), Set.of(), // allow/block lists (empty = allow-all, opt-in)
            Set.of(), Set.of()); // blockedPathPatterns, blockedParameterNames (see PARANOID_CONFIGURATION)

    /**
     * Configuration preset for balanced security and usability.
     *
     * <p>Single source of truth for default preset semantics -
     * {@link SecurityConfiguration#defaults()} delegates to this constant.
     * Identical to {@code SecurityConfiguration.builder().build()}.</p>
     *
     * <p><strong>Line breaks.</strong> This preset takes one position on each of the two
     * line-break policies (ADR-0026). {@code allowLineBreaksInParameterValues} is {@code true}:
     * a decoded CR or LF in a parameter value is form data and is accepted, so the application
     * must never write a parameter value unescaped into a response header.
     * {@code allowEncodedLineBreaksInHeadersAndCookies} is {@code false}: a {@code %0d} or
     * {@code %0a} in a header or cookie name or value is rejected like the raw character, because
     * a consumer behind the library may decode it. A line terminator in a URL path and a raw one in
     * a header or cookie are rejected under this preset as under every other.</p>
     *
     * <p><strong>Encoded path separators.</strong> {@code allowEncodedPathSeparators} is
     * {@code false}: a {@code %2F} or {@code %5C} in a URL path is rejected with
     * {@code ENCODED_PATH_SEPARATOR}, as the Jakarta Servlet 6.0 specification, Tomcat and Apache
     * httpd do by default (ADR-0029). An API whose path identifiers legitimately contain an
     * encoded slash derives its configuration with
     * {@link SecurityConfiguration#withEncodedPathSeparators(boolean)
     * withEncodedPathSeparators(true)}.</p>
     *
     * <p><strong>Path parameters.</strong> {@code allowPathParameters} is {@code false}: a
     * {@code ;} in a URL path, literal or as {@code %3B}, is rejected with
     * {@code MATRIX_PARAMETER_DETECTED}, as Spring Security's {@code StrictHttpFirewall} does by
     * default (ADR-0030). An API that addresses resources with matrix parameters derives its
     * configuration with {@link SecurityConfiguration#withPathParameters(boolean)
     * withPathParameters(true)}.</p>
     */
    public static final SecurityConfiguration DEFAULT_CONFIGURATION = SecurityConfiguration.builder().build();

    /**
     * Configuration preset for maximum compatibility.
     *
     * <p>Single source of truth for lenient preset semantics -
     * {@link SecurityConfiguration#lenient()} delegates to this constant.
     * Even this preset never permits null bytes; path traversal is always
     * blocked by the validation stages regardless of configuration.</p>
     *
     * <p><strong>Security callout - this preset gives up no encoding or normalization
     * detection.</strong> Two of its settings once disabled a detection gate outright and no
     * longer do; both gates are now unconditional (ADR-0017), because letting a relaxed
     * configuration soften them made the encoded spelling of a value outrank its raw
     * spelling:</p>
     * <ul>
     *   <li>{@code allowDoubleEncoding = true} no longer disables the double-encoding gate.
     *       {@code DecodingStage} rejects both the wire-form {@code %25XX} pattern and a
     *       percent-encoding layer that survives decoding, whatever this flag is set to, so an
     *       input such as {@code %252e%252e%252f} <em>is</em> rejected under this preset. The
     *       flag's only remaining observable effect is on what
     *       {@link SecurityConfiguration#isStrict()} and
     *       {@link SecurityConfiguration#isLenient()} report.</li>
     *   <li>{@code normalizeUnicode = false} no longer disables the homoglyph/confusable
     *       detection. The canonical fold is always computed and always inspected, and a fold
     *       that introduces a structural separator (fullwidth solidus {@code U+FF0F} &rarr;
     *       {@code /}) is always rejected. What the flag narrows is which form is
     *       <em>returned</em>: under this preset the caller receives the un-normalised decoded
     *       form, so any downstream comparison the caller performs itself sees the unfolded
     *       text.</li>
     * </ul>
     *
     * <p>What this preset does relax is its length and count limits and its character rules -
     * it permits control characters and extended ASCII. A line terminator is not among them where
     * the component has no use for one and the library itself reads it as one: a CR or LF in a
     * URL path, raw or percent-encoded, and a raw CR or LF in a header or cookie are rejected
     * under this preset as under every other (ADR-0026).</p>
     *
     * <p><strong>Security callout - this is the only preset that accepts a percent-encoded line
     * break in a header or cookie.</strong> {@code allowEncodedLineBreaksInHeadersAndCookies} is
     * {@code true} here and {@code false} in every other preset. HTTP does not percent-decode a
     * field and neither does this library, so {@code %0d%0a} in a header or cookie name or value
     * is returned as it arrived. Whatever decodes it afterwards - a cookie parser, a proxy that
     * builds an upstream request from the value - receives a real line break that no validation
     * saw, which is the request-splitting primitive of the CRLF-powered desync attacks. Use this
     * preset only where no such consumer exists, or derive it with
     * {@link SecurityConfiguration#withEncodedLineBreaksInHeadersAndCookies(boolean)
     * withEncodedLineBreaksInHeadersAndCookies(false)}. It also accepts a decoded CR or LF in a
     * parameter value ({@code allowLineBreaksInParameterValues}), as
     * {@link #DEFAULT_CONFIGURATION} does.</p>
     *
     * <p><strong>Security callout - this is the only preset that accepts a percent-encoded path
     * separator.</strong> {@code allowEncodedPathSeparators} is {@code true} here and
     * {@code false} in every other preset (ADR-0029). A {@code %2F} or {@code %5C} in a URL path
     * is decoded with every other escape, so {@code /files/a%2Fb} is returned as
     * {@code /files/a/b}: the returned path has more segments than the request named, and more
     * than a proxy that routed or authorized on the wire form saw. A caller must not split the
     * returned path into segments and treat them as the segments of the request. A traversal
     * spelled with an encoded separator ({@code ..%2F}) is still rejected. Derive the other
     * policy with {@link SecurityConfiguration#withEncodedPathSeparators(boolean)
     * withEncodedPathSeparators(false)}.</p>
     *
     * <p><strong>Security callout - this is the only preset that accepts a path
     * parameter.</strong> {@code allowPathParameters} is {@code true} here and {@code false} in
     * every other preset (ADR-0030). A {@code ;} in a URL path, literal or as {@code %3B}, is
     * accepted and returned as part of its segment: {@code /api;x=1/admin} comes back unchanged.
     * A Servlet-style back-end strips the parameter and matches {@code /api/admin}, so no route
     * or access decision may be taken on the returned path as written. A {@code ..} segment
     * that carries a path parameter ({@code /..;/}) is still rejected as a traversal. Derive the
     * other policy with {@link SecurityConfiguration#withPathParameters(boolean)
     * withPathParameters(false)}.</p>
     *
     * <p>Choose this preset only where that added compatibility is genuinely required; prefer
     * {@link #DEFAULT_CONFIGURATION} when it is not.</p>
     */
    public static final SecurityConfiguration LENIENT_CONFIGURATION = new SecurityConfiguration(
            MAX_PATH_LENGTH_LENIENT, true,
            MAX_PARAMETER_NAME_LENGTH_LENIENT, MAX_PARAMETER_VALUE_LENGTH_LENIENT,
            MAX_HEADER_NAME_LENGTH_LENIENT, MAX_HEADER_VALUE_LENGTH_LENIENT,
            MAX_COOKIE_NAME_LENGTH_LENIENT, MAX_COOKIE_VALUE_LENGTH_LENIENT,
            MAX_BODY_SIZE_LENIENT,
            false, true, true, // no null bytes (never allowed), control chars, line breaks allowed in parameter values
            true, // percent-encoded line breaks allowed in headers and cookies
            true, // percent-encoded path separators allowed in a URL path, returned decoded
            true, // path parameters (matrix parameters) allowed in a URL path
            true, false, // extended ASCII, no normalization
            false, false, // case-insensitive comparison, no suspicious-pattern failures
            false, false, // requireSecureCookies, requireHttpOnlyCookies (opt-in)
            MAX_PARAMETER_COUNT_LENIENT, MAX_HEADER_COUNT_LENIENT, MAX_COOKIE_COUNT_LENIENT,
            Set.of(), Set.of(), Set.of(), Set.of(), // allow/block lists (empty = allow-all, opt-in)
            Set.of(), Set.of()); // blockedPathPatterns, blockedParameterNames (see PARANOID_CONFIGURATION)

    /**
     * Configuration preset for applications that additionally want the application-layer content
     * detection this library keeps off by default.
     *
     * <p>Single source of truth for paranoid preset semantics -
     * {@link SecurityConfiguration#paranoid()} delegates to this constant.</p>
     *
     * <p>Derived from {@link #STRICT_CONFIGURATION} via
     * {@link SecurityConfiguration#withContentBlockLists(Set, Set)}, so it is identical to it on
     * every setting except the two content block-lists it seeds: {@code blockedPathPatterns} from
     * {@link #SENSITIVE_PATH_PATTERNS} and {@code blockedParameterNames} from
     * {@link #SUSPICIOUS_PARAMETER_NAMES}. Deriving rather than duplicating is what keeps a future
     * change to the strict preset from silently leaving this one behind. Because those lists are
     * orthogonal to the strictness predicate, {@code paranoid().isStrict()} is {@code true}.</p>
     *
     * <p><strong>False-positive profile.</strong> The seeded literals are filesystem paths and
     * configuration filenames, so this preset rejects any request whose path carries a matching
     * {@code /}-delimited segment ({@code /config/etc/settings}) or whose parameter name is
     * exactly one of {@code file}, {@code path}, {@code url} and their siblings - all of which are
     * legitimate vocabulary in many REST APIs. Choose it only where paths and parameters do reach
     * a filesystem; otherwise seed a narrower list of your own on another base preset via
     * {@link SecurityConfiguration#withContentBlockLists(Set, Set)}.</p>
     *
     * <p>{@code caseSensitiveComparison} stays {@code false} here, per ADR-0012: a security preset
     * must never enable it, since case sensitivity can only reduce detection.</p>
     */
    public static final SecurityConfiguration PARANOID_CONFIGURATION =
            STRICT_CONFIGURATION.withContentBlockLists(SENSITIVE_PATH_PATTERNS, SUSPICIOUS_PARAMETER_NAMES);
}