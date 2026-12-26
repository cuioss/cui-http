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
 * Immutable record representing security configuration for HTTP validation.
 *
 * <p>This record encapsulates all security policies and settings that are enforced by the
 * validation stages and pipelines of this library. It provides a type-safe, immutable
 * configuration object that can be shared across multiple validation operations.</p>
 *
 * <p>Every setting in this record is enforced. Single-value settings are consumed by the
 * validation stages/pipelines; request-level settings that need collection or attribute
 * context are enforced by dedicated validators: parameter/header/cookie <em>counts</em> by
 * {@code RequestCollectionValidator}, and cookie {@code Secure}/{@code HttpOnly} requirements
 * by {@code CookiePrefixValidationStage.validateCookie}.</p>
 *
 * <h3>Design Principles</h3>
 * <ul>
 *   <li><strong>Immutability</strong> - Configuration cannot be modified once created</li>
 *   <li><strong>Type Safety</strong> - Strongly typed configuration parameters</li>
 *   <li><strong>Honest Surface</strong> - Every setting is enforced by the validation pipeline</li>
 *   <li><strong>Composability</strong> - Easy to combine with builder patterns</li>
 * </ul>
 *
 * <h3>Usage Examples</h3>
 * <pre>
 * // Create with builder
 * SecurityConfiguration config = SecurityConfiguration.builder()
 *     .maxPathLength(2048)
 *     .normalizeUnicode(true)
 *     .build();
 *
 * // Create restrictive configuration
 * SecurityConfiguration strict = SecurityConfiguration.strict();
 *
 * // Create permissive configuration (trusted environments only)
 * SecurityConfiguration lenient = SecurityConfiguration.lenient();
 * </pre>
 *
 * @param maxPathLength Maximum allowed URL path length in characters (positive)
 * @param allowDoubleEncoding Retained property that <strong>no longer gates any validation
 *        path</strong>. PLAN-01 made both of {@code DecodingStage}'s double-encoding gates
 *        unconditional (ADR-0017), so a double-encoded input such as {@code %252e} is rejected
 *        whatever this flag is set to. Its only remaining observable effect is on what
 *        {@link #isStrict()} and {@link #isLenient()} report.
 * @param maxParameterNameLength Maximum allowed parameter name length in characters (positive)
 * @param maxParameterValueLength Maximum allowed parameter value length in characters (positive)
 * @param maxHeaderNameLength Maximum allowed header name length in characters (positive)
 * @param maxHeaderValueLength Maximum allowed header value length in characters (positive)
 * @param maxCookieNameLength Maximum allowed cookie name length in characters (positive)
 * @param maxCookieValueLength Maximum allowed cookie value length in characters (positive)
 * @param maxBodySize Maximum allowed body size in bytes (non-negative)
 * @param allowNullBytes Whether null bytes are allowed in content
 * @param allowControlCharacters Whether control characters are allowed in content. It does not
 *        relax the unconditional rules: header and cookie names and values and parameter names
 *        reject them regardless, and a URL path rejects CR and LF regardless (ADR-0026)
 * @param allowLineBreaksInParameterValues Whether decoded CR ({@code U+000D}) and LF
 *        ({@code U+000A}) are tolerated inside query-parameter values. <strong>{@code true} in
 *        {@link #defaults()} and {@link #lenient()}</strong>, where a line break is form data,
 *        and <strong>{@code false} in {@link #strict()} and {@link #paranoid()}</strong>, which
 *        do not take the response-splitting risk of a reflected value (ADR-0026);
 *        {@link #withLineBreaksInParameterValues(boolean)} changes it on any preset. It is consulted by
 *        {@code DecodingStage} for {@code PARAMETER_VALUE} <em>only</em> - {@code BODY} and every
 *        header and cookie type are unaffected by it, because form-encoded bodies and multi-line
 *        header values legitimately carry line breaks. TAB ({@code U+0009}) is never gated by this
 *        flag.
 * @param allowEncodedLineBreaksInHeadersAndCookies Whether a percent-encoded CR or LF
 *        ({@code %0d}, {@code %0a}, either hex-digit case) is tolerated in a header or cookie name
 *        or value. <strong>{@code false} in {@link #defaults()}, {@link #strict()} and
 *        {@link #paranoid()}, {@code true} in {@link #lenient()}</strong> (ADR-0026);
 *        {@link #withEncodedLineBreaksInHeadersAndCookies(boolean)} changes it on any preset. HTTP
 *        does not percent-decode a field, so the sequence is ordinary text to this library, which
 *        never decodes these components. It is rejected by default because a consumer behind the
 *        library may decode it - a cookie parser, or a proxy that copies the decoded value into an
 *        upstream request - and then holds a line break the validation never saw. Consulted by
 *        {@code CharacterValidationStage} for {@code HEADER_NAME}, {@code HEADER_VALUE},
 *        {@code COOKIE_NAME} and {@code COOKIE_VALUE}, so it also governs the content-type
 *        pipeline and cookie validation. The <em>raw</em> CR or LF is rejected in these components
 *        whatever this flag is set to.
 * @param allowEncodedPathSeparators Whether a percent-encoded path separator ({@code %2F} for
 *        {@code /}, {@code %5C} for {@code \}, either hex-digit case) is tolerated in a URL path.
 *        <strong>{@code false} in {@link #defaults()}, {@link #strict()} and {@link #paranoid()},
 *        {@code true} in {@link #lenient()}</strong> (ADR-0029);
 *        {@link #withEncodedPathSeparators(boolean)} changes it on any preset. Under RFC 3986 the
 *        encoded form is data inside one segment and is not equivalent to the separator, but the
 *        path pipeline returns the decoded path, so {@code /files/a%2Fb} comes back as
 *        {@code /files/a/b} - one segment more than the request named, and more than a proxy that
 *        routed on the wire form saw. When {@code false}, {@code DecodingStage} rejects the
 *        sequence for {@code URL_PATH} with {@code ENCODED_PATH_SEPARATOR}, as the Jakarta Servlet
 *        6.0 specification, Tomcat and Apache httpd do by default. Parameter names and values are
 *        not affected: an encoded separator is ordinary data there. A traversal spelled with an
 *        encoded separator ({@code ..%2F}) is rejected with {@code PATH_TRAVERSAL_DETECTED}
 *        whatever this flag is set to.
 * @param allowPathParameters Whether a path parameter (matrix parameter) - a {@code ;} in a URL
 *        path, written literally or as {@code %3B} / {@code %3b} - is tolerated.
 *        <strong>{@code false} in {@link #defaults()}, {@link #strict()} and {@link #paranoid()},
 *        {@code true} in {@link #lenient()}</strong> (ADR-0030);
 *        {@link #withPathParameters(boolean)} changes it on any preset. A Servlet-style container
 *        strips everything from the {@code ;} to the end of the segment before it matches the
 *        path, so {@code /api;x=1/admin} is {@code /api/admin} to it while a proxy that matched
 *        the path as written saw another route. When {@code false}, {@code PathParameterPolicyStage}
 *        rejects the path for {@code URL_PATH} with {@code MATRIX_PARAMETER_DETECTED}, as Spring
 *        Security's {@code StrictHttpFirewall} does by default. The literal and the encoded
 *        spelling receive the same verdict under either setting (ADR-0017). Parameter names and
 *        values are not affected. A {@code ..} segment that carries a path parameter
 *        ({@code /..;/}) is rejected whatever this flag is set to (ADR-0028): with
 *        {@code MATRIX_PARAMETER_DETECTED} when {@code false}, with
 *        {@code PATH_TRAVERSAL_DETECTED} when {@code true}; {@code PatternMatchingStage} names
 *        that verdict. When {@code true}, {@code PatternMatchingStage} also compares each path
 *        segment with {@code blockedPathPatterns} without its path parameter, so that
 *        {@code /config/etc;x/settings} is found by the entry {@code etc}.
 * @param allowExtendedAscii Whether extended ASCII (128-255) and applicable Unicode characters are
 *        allowed. <strong>Defaults to {@code false}</strong> (fail-secure); {@link #lenient()} still
 *        enables it. The flag has two blast radii, and the second is easy to miss: for
 *        {@code URL_PATH}, {@code PARAMETER_NAME} and {@code PARAMETER_VALUE} it gates only the
 *        128-255 range, but for {@code HEADER_VALUE} and {@code BODY} it gates <em>all</em> Unicode
 *        above 255 as well. An integrator whose header values or bodies legitimately carry non-ASCII
 *        text (CJK, emoji, accented Latin) must therefore opt in explicitly - under the default those
 *        code points are rejected, and the header pipeline composes no {@code DecodingStage} that
 *        could soften or re-type the verdict. The C1 range (128-159) is rejected unconditionally and
 *        is not reachable through this flag.
 * @param normalizeUnicode Whether Unicode normalization is applied during decoding. When enabled,
 *        input is canonicalized (normalize-and-continue: the canonical form flows to downstream
 *        stages) and rejected only when a compatibility/canonical fold introduces a structurally
 *        significant separator (e.g. fullwidth solidus {@code U+FF0F} &rarr; {@code /}); benign
 *        folds of legitimate international text are preserved, not rejected. Paths use NFKC,
 *        parameter values use the lossless NFC form.
 * @param caseSensitiveComparison Whether string comparisons are case-sensitive
 * @param failOnSuspiciousPatterns Whether validation fails when a URL path or parameter value
 *        starts with one of the {@link SecurityDefaults#PROTOCOL_HANDLER_SCHEMES}, or a header
 *        value with one of the {@link SecurityDefaults#HEADER_VALUE_SCRIPT_SCHEMES}. That structural
 *        scheme check is this flag's entire remaining scope: the application-layer content
 *        judgement (sensitive filesystem paths, suspicious parameter names) is governed by
 *        {@code blockedPathPatterns} and {@code blockedParameterNames}, which are gated on their
 *        own non-emptiness and not on this flag. When {@code false} a scheme match is allowed
 *        through <em>silently</em> - {@code PatternMatchingStage} does not log or count it.
 * @param requireSecureCookies Whether cookies must carry the {@code Secure} attribute
 *        (enforced by {@code CookiePrefixValidationStage.validateCookie}). Opt-in, default
 *        {@code false}. Meaningful only for attribute-bearing (Set-Cookie) cookies, not for
 *        request {@code Cookie}-header {@code name=value} pairs.
 * @param requireHttpOnlyCookies Whether cookies must carry the {@code HttpOnly} attribute
 *        (enforced by {@code CookiePrefixValidationStage.validateCookie}). Opt-in, default
 *        {@code false}. Meaningful only for attribute-bearing (Set-Cookie) cookies.
 * @param maxParameterCount Maximum number of request parameters (positive; enforced by the
 *        collection-level {@code RequestCollectionValidator}, not a single-value pipeline)
 * @param maxHeaderCount Maximum number of request headers (positive; enforced by
 *        {@code RequestCollectionValidator})
 * @param maxCookieCount Maximum number of request cookies (positive; enforced by
 *        {@code RequestCollectionValidator})
 * @param allowedHeaderNames Case-insensitive allow-list of header names; empty means allow-all.
 *        Names are compared in their folded form, in which {@code _} and {@code -} are one
 *        character ({@code HeaderNameFold}), so an allowed {@code X-Request-Id} also admits
 *        {@code X_Request_Id}. Enforced by {@code AllowBlockListStage} in the header-name pipeline.
 * @param blockedHeaderNames Case-insensitive block-list of header names (takes precedence over
 *        the allow-list). Names are compared in their folded form, so a blocked
 *        {@code X-User-Id} also blocks {@code X_User_Id}. Enforced by {@code AllowBlockListStage}
 *        in the header-name pipeline.
 * @param allowedContentTypes Case-insensitive allow-list of content types; empty means allow-all.
 *        Enforced by the content-type validator ({@code AllowBlockListStage}).
 * @param blockedContentTypes Case-insensitive block-list of content types (takes precedence over
 *        the allow-list). Enforced by the content-type validator ({@code AllowBlockListStage}).
 * @param blockedPathPatterns Block-list of sensitive path literals; empty (the default) means
 *        block-none. Enforced by {@code PatternMatchingStage} for {@code URL_PATH} <em>only</em>
 *        whenever the set is non-empty, matching a whole {@code /}-delimited path segment. It is
 *        deliberately not applied to {@code PARAMETER_VALUE}: segment matching is path semantics,
 *        and a parameter value is not a path. Seed it from
 *        {@link SecurityDefaults#SENSITIVE_PATH_PATTERNS} — via
 *        {@link #withContentBlockLists(Set, Set)} on any base preset, or via the builder on the
 *        default preset — to reproduce the {@link #paranoid()} detection.
 * @param blockedParameterNames Block-list of parameter names; empty (the default) means block-none.
 *        Enforced by {@code PatternMatchingStage} for {@code PARAMETER_NAME} whenever the set is
 *        non-empty, matching by exact string equality. Seed it from
 *        {@link SecurityDefaults#SUSPICIOUS_PARAMETER_NAMES} the same way to reproduce the
 *        {@link #paranoid()} detection.
 *
 * @since 1.0
 * @see SecurityConfigurationBuilder
 */
// S107: The canonical constructor has many parameters by design - construction
// happens through SecurityConfigurationBuilder; the record only carries the data
@SuppressWarnings("java:S107")
public record SecurityConfiguration(
int maxPathLength,
boolean allowDoubleEncoding,
int maxParameterNameLength,
int maxParameterValueLength,
int maxHeaderNameLength,
int maxHeaderValueLength,
int maxCookieNameLength,
int maxCookieValueLength,
long maxBodySize,
boolean allowNullBytes,
boolean allowControlCharacters,
boolean allowLineBreaksInParameterValues,
boolean allowEncodedLineBreaksInHeadersAndCookies,
boolean allowEncodedPathSeparators,
boolean allowPathParameters,
boolean allowExtendedAscii,
boolean normalizeUnicode,
boolean caseSensitiveComparison,
boolean failOnSuspiciousPatterns,
boolean requireSecureCookies,
boolean requireHttpOnlyCookies,
int maxParameterCount,
int maxHeaderCount,
int maxCookieCount,
Set<String> allowedHeaderNames,
Set<String> blockedHeaderNames,
Set<String> allowedContentTypes,
Set<String> blockedContentTypes,
Set<String> blockedPathPatterns,
Set<String> blockedParameterNames
) {

    /**
     * Validates configuration constraints.
     *
     * @throws IllegalArgumentException if any length limit is invalid
     */
    public SecurityConfiguration {
        validatePositive("maxPathLength", maxPathLength);
        validatePositive("maxParameterNameLength", maxParameterNameLength);
        validatePositive("maxParameterValueLength", maxParameterValueLength);
        validatePositive("maxHeaderNameLength", maxHeaderNameLength);
        validatePositive("maxHeaderValueLength", maxHeaderValueLength);
        validatePositive("maxCookieNameLength", maxCookieNameLength);
        validatePositive("maxCookieValueLength", maxCookieValueLength);
        validateNonNegative("maxBodySize", maxBodySize);
        validatePositive("maxParameterCount", maxParameterCount);
        validatePositive("maxHeaderCount", maxHeaderCount);
        validatePositive("maxCookieCount", maxCookieCount);
        // Defensive, null-tolerant immutable copies of the allow/block lists.
        allowedHeaderNames = allowedHeaderNames == null ? Set.of() : Set.copyOf(allowedHeaderNames);
        blockedHeaderNames = blockedHeaderNames == null ? Set.of() : Set.copyOf(blockedHeaderNames);
        allowedContentTypes = allowedContentTypes == null ? Set.of() : Set.copyOf(allowedContentTypes);
        blockedContentTypes = blockedContentTypes == null ? Set.of() : Set.copyOf(blockedContentTypes);
        blockedPathPatterns = blockedPathPatterns == null ? Set.of() : Set.copyOf(blockedPathPatterns);
        blockedParameterNames = blockedParameterNames == null ? Set.of() : Set.copyOf(blockedParameterNames);
    }

    /**
     * Rejects a limit that is not strictly positive.
     *
     * @param name  the record component name, used verbatim in the failure message
     * @param value the configured limit
     * @throws IllegalArgumentException if {@code value} is zero or negative
     */
    private static void validatePositive(String name, long value) {
        if (value <= 0) {
            throw new IllegalArgumentException(name + " must be positive, got: " + value);
        }
    }

    /**
     * Rejects a limit that is negative.
     *
     * @param name  the record component name, used verbatim in the failure message
     * @param value the configured limit
     * @throws IllegalArgumentException if {@code value} is negative
     */
    private static void validateNonNegative(String name, long value) {
        if (value < 0) {
            throw new IllegalArgumentException(name + " must be non-negative, got: " + value);
        }
    }

    /**
     * Creates a builder for constructing SecurityConfiguration instances.
     *
     * @return A new SecurityConfigurationBuilder with default values
     */
    public static SecurityConfigurationBuilder builder() {
        return new SecurityConfigurationBuilder();
    }

    /**
     * Creates a strict security configuration with tight restrictions.
     * This configuration prioritizes security over compatibility.
     *
     * <p>Delegates to {@link SecurityDefaults#STRICT_CONFIGURATION}, the single
     * source of truth for preset semantics.</p>
     *
     * <p>It rejects a line break wherever it could be one (ADR-0026): in a URL path, in a
     * parameter value, raw in a header or cookie, and percent-encoded ({@code %0d}, {@code %0a})
     * in a header or cookie. {@link #withLineBreaksInParameterValues(boolean)} and
     * {@link #withEncodedLineBreaksInHeadersAndCookies(boolean)} derive a configuration that
     * relaxes one of the two policies.</p>
     *
     * @return A SecurityConfiguration with strict security policies
     */
    public static SecurityConfiguration strict() {
        return SecurityDefaults.STRICT_CONFIGURATION;
    }

    /**
     * Creates a paranoid security configuration: {@link #strict()} plus the application-layer
     * content detection that no lower preset performs.
     *
     * <p>Delegates to {@link SecurityDefaults#PARANOID_CONFIGURATION}, the single source of truth
     * for preset semantics. It differs from {@code strict()} in exactly two settings - it seeds
     * {@code blockedPathPatterns} from {@link SecurityDefaults#SENSITIVE_PATH_PATTERNS} and
     * {@code blockedParameterNames} from {@link SecurityDefaults#SUSPICIOUS_PARAMETER_NAMES}.</p>
     *
     * <p><strong>False-positive profile.</strong> Those literals are filesystem paths and
     * configuration filenames, so this preset rejects a request whose path carries a matching
     * {@code /}-delimited segment (for example {@code /config/etc/settings}) and a request whose
     * parameter name is exactly {@code file}, {@code path}, {@code url} or one of their siblings -
     * all legitimate vocabulary in many REST APIs. Choose it where paths and parameters really do
     * reach a filesystem; otherwise seed a narrower list of your own via
     * {@link #withContentBlockLists(Set, Set)} on another base preset, or via
     * {@link SecurityConfigurationBuilder#blockedPathPatterns(Set)} on the default preset.</p>
     *
     * @return A SecurityConfiguration with strict policies plus content block-lists
     */
    public static SecurityConfiguration paranoid() {
        return SecurityDefaults.PARANOID_CONFIGURATION;
    }

    /**
     * Creates a lenient security configuration for maximum compatibility.
     * This configuration should only be used in trusted environments.
     *
     * <p>Delegates to {@link SecurityDefaults#LENIENT_CONFIGURATION}, the single
     * source of truth for preset semantics. Note that even the lenient preset
     * never permits null bytes; path traversal is always blocked by the
     * validation stages regardless of configuration.</p>
     *
     * <p>It is the only preset that accepts a percent-encoded CR or LF ({@code %0d},
     * {@code %0a}) in a header or cookie name or value (ADR-0026). The library does not decode
     * these components, so a consumer behind it that does receives a line break no validation
     * saw; see {@link SecurityDefaults#LENIENT_CONFIGURATION}. A CR or LF in a URL path and a raw
     * one in a header or cookie are rejected even here.</p>
     *
     * @return A SecurityConfiguration with permissive policies
     */
    public static SecurityConfiguration lenient() {
        return SecurityDefaults.LENIENT_CONFIGURATION;
    }

    /**
     * Creates a security configuration with default balanced settings.
     *
     * <p>Delegates to {@link SecurityDefaults#DEFAULT_CONFIGURATION}, which is
     * identical to {@code builder().build()}.</p>
     *
     * <p>On line breaks it accepts one thing the hardened presets reject: a decoded CR or LF in a
     * parameter value, which is form data. A percent-encoded CR or LF in a header or cookie is
     * rejected, as under {@link #strict()} (ADR-0026).</p>
     *
     * @return A SecurityConfiguration with default security policies
     */
    public static SecurityConfiguration defaults() {
        return SecurityDefaults.DEFAULT_CONFIGURATION;
    }

    /**
     * Returns a copy of this configuration with a different line-break policy for parameter
     * values.
     *
     * <p>Every other setting is taken from {@code this}. The method exists because the policy is
     * the one setting on which the presets differ for a reason an application has to decide for
     * itself: {@link #strict()} and {@link #paranoid()} reject a decoded CR or LF in a parameter
     * value, {@link #defaults()} and {@link #lenient()} accept it as form data (ADR-0026).</p>
     *
     * <pre>
     * // strict(), for an application whose query parameters carry multi-line text. The
     * // application must then never write such a value unescaped into a response header.
     * SecurityConfiguration config = SecurityConfiguration.strict()
     *         .withLineBreaksInParameterValues(true);
     *
     * // defaults(), hardened against line breaks in parameter values
     * SecurityConfiguration hardened = SecurityConfiguration.defaults()
     *         .withLineBreaksInParameterValues(false);
     * </pre>
     *
     * @param allow {@code true} to accept a decoded CR or LF in a parameter value, {@code false}
     *        to reject it with {@code CONTROL_CHARACTERS}
     * @return A new SecurityConfiguration identical to this one except for
     *         {@code allowLineBreaksInParameterValues}
     */
    public SecurityConfiguration withLineBreaksInParameterValues(boolean allow) {
        return new SecurityConfiguration(
                maxPathLength, allowDoubleEncoding,
                maxParameterNameLength, maxParameterValueLength,
                maxHeaderNameLength, maxHeaderValueLength,
                maxCookieNameLength, maxCookieValueLength,
                maxBodySize,
                allowNullBytes, allowControlCharacters, allow,
                allowEncodedLineBreaksInHeadersAndCookies, allowEncodedPathSeparators,
                allowPathParameters, allowExtendedAscii, normalizeUnicode,
                caseSensitiveComparison, failOnSuspiciousPatterns,
                requireSecureCookies, requireHttpOnlyCookies,
                maxParameterCount, maxHeaderCount, maxCookieCount,
                allowedHeaderNames, blockedHeaderNames, allowedContentTypes, blockedContentTypes,
                blockedPathPatterns, blockedParameterNames);
    }

    /**
     * Returns a copy of this configuration with a different policy for a percent-encoded CR or LF
     * in a header or cookie name or value.
     *
     * <p>Every other setting is taken from {@code this}. {@link #defaults()}, {@link #strict()}
     * and {@link #paranoid()} reject the sequence, {@link #lenient()} accepts it (ADR-0026). The
     * method serves the application that wants one preset with the other answer - typically a
     * hardened preset that must accept a {@code Referer} whose URL carries a multi-line form
     * field.</p>
     *
     * <pre>
     * // strict(), for an application that receives such header values. Whatever decodes a header
     * // or cookie value behind this library must then treat the result as untrusted.
     * SecurityConfiguration config = SecurityConfiguration.strict()
     *         .withEncodedLineBreaksInHeadersAndCookies(true);
     *
     * // lenient(), but still rejecting the encoded line break
     * SecurityConfiguration guarded = SecurityConfiguration.lenient()
     *         .withEncodedLineBreaksInHeadersAndCookies(false);
     * </pre>
     *
     * @param allow {@code true} to accept {@code %0d} and {@code %0a} in a header or cookie name
     *        or value, {@code false} to reject them with the verdict of the raw character
     * @return A new SecurityConfiguration identical to this one except for
     *         {@code allowEncodedLineBreaksInHeadersAndCookies}
     */
    public SecurityConfiguration withEncodedLineBreaksInHeadersAndCookies(boolean allow) {
        return new SecurityConfiguration(
                maxPathLength, allowDoubleEncoding,
                maxParameterNameLength, maxParameterValueLength,
                maxHeaderNameLength, maxHeaderValueLength,
                maxCookieNameLength, maxCookieValueLength,
                maxBodySize,
                allowNullBytes, allowControlCharacters, allowLineBreaksInParameterValues,
                allow, allowEncodedPathSeparators,
                allowPathParameters, allowExtendedAscii, normalizeUnicode,
                caseSensitiveComparison, failOnSuspiciousPatterns,
                requireSecureCookies, requireHttpOnlyCookies,
                maxParameterCount, maxHeaderCount, maxCookieCount,
                allowedHeaderNames, blockedHeaderNames, allowedContentTypes, blockedContentTypes,
                blockedPathPatterns, blockedParameterNames);
    }

    /**
     * Returns a copy of this configuration with a different policy for a percent-encoded path
     * separator ({@code %2F}, {@code %5C}) in a URL path.
     *
     * <p>Every other setting is taken from {@code this}. {@link #defaults()}, {@link #strict()}
     * and {@link #paranoid()} reject the sequence, {@link #lenient()} accepts it and returns it
     * decoded (ADR-0029). The method serves the application that wants one preset with the other
     * answer - typically a hardened preset for an API whose identifiers legitimately contain a
     * slash, such as {@code /product/ABC%2F123}.</p>
     *
     * <pre>
     * // strict(), for an API whose path identifiers may contain an encoded slash. The path the
     * // pipeline returns is decoded: it must not be split into segments again, and nothing in
     * // front of the application may have routed or authorized on the encoded form.
     * SecurityConfiguration config = SecurityConfiguration.strict()
     *         .withEncodedPathSeparators(true);
     *
     * // lenient(), but still rejecting the encoded separator
     * SecurityConfiguration guarded = SecurityConfiguration.lenient()
     *         .withEncodedPathSeparators(false);
     * </pre>
     *
     * @param allow {@code true} to accept {@code %2F} and {@code %5C} in a URL path and return
     *        them decoded, {@code false} to reject them with {@code ENCODED_PATH_SEPARATOR}
     * @return A new SecurityConfiguration identical to this one except for
     *         {@code allowEncodedPathSeparators}
     */
    public SecurityConfiguration withEncodedPathSeparators(boolean allow) {
        return new SecurityConfiguration(
                maxPathLength, allowDoubleEncoding,
                maxParameterNameLength, maxParameterValueLength,
                maxHeaderNameLength, maxHeaderValueLength,
                maxCookieNameLength, maxCookieValueLength,
                maxBodySize,
                allowNullBytes, allowControlCharacters, allowLineBreaksInParameterValues,
                allowEncodedLineBreaksInHeadersAndCookies, allow,
                allowPathParameters, allowExtendedAscii, normalizeUnicode,
                caseSensitiveComparison, failOnSuspiciousPatterns,
                requireSecureCookies, requireHttpOnlyCookies,
                maxParameterCount, maxHeaderCount, maxCookieCount,
                allowedHeaderNames, blockedHeaderNames, allowedContentTypes, blockedContentTypes,
                blockedPathPatterns, blockedParameterNames);
    }

    /**
     * Returns a copy of this configuration with a different policy for a path parameter (matrix
     * parameter) in a URL path: a {@code ;}, written literally or as {@code %3B} / {@code %3b}.
     *
     * <p>Every other setting is taken from {@code this}. {@link #defaults()}, {@link #strict()}
     * and {@link #paranoid()} reject the path, {@link #lenient()} accepts it (ADR-0030). The
     * method serves the application that wants one preset with the other answer - typically a
     * hardened preset in front of an API that addresses resources with matrix parameters, such as
     * {@code /cars;color=red}.</p>
     *
     * <pre>
     * // strict(), for an API that uses matrix parameters. A Servlet-style back-end strips them
     * // before it matches the path, so a route decision must not be taken on the path as written.
     * SecurityConfiguration config = SecurityConfiguration.strict()
     *         .withPathParameters(true);
     *
     * // lenient(), but still rejecting path parameters
     * SecurityConfiguration guarded = SecurityConfiguration.lenient()
     *         .withPathParameters(false);
     * </pre>
     *
     * @param allow {@code true} to accept a {@code ;} in a URL path, {@code false} to reject it
     *        with {@code MATRIX_PARAMETER_DETECTED}
     * @return A new SecurityConfiguration identical to this one except for
     *         {@code allowPathParameters}
     * @since 3.4
     */
    public SecurityConfiguration withPathParameters(boolean allow) {
        return new SecurityConfiguration(
                maxPathLength, allowDoubleEncoding,
                maxParameterNameLength, maxParameterValueLength,
                maxHeaderNameLength, maxHeaderValueLength,
                maxCookieNameLength, maxCookieValueLength,
                maxBodySize,
                allowNullBytes, allowControlCharacters, allowLineBreaksInParameterValues,
                allowEncodedLineBreaksInHeadersAndCookies, allowEncodedPathSeparators,
                allow, allowExtendedAscii, normalizeUnicode,
                caseSensitiveComparison, failOnSuspiciousPatterns,
                requireSecureCookies, requireHttpOnlyCookies,
                maxParameterCount, maxHeaderCount, maxCookieCount,
                allowedHeaderNames, blockedHeaderNames, allowedContentTypes, blockedContentTypes,
                blockedPathPatterns, blockedParameterNames);
    }

    /**
     * Returns a copy of this configuration carrying different content block-lists.
     *
     * <p>Every other setting is taken from {@code this}, so a preset derived through this method
     * cannot drift away from its base on any setting other than the two named here. Both arguments
     * are defensively copied by the canonical constructor and may be {@code null}, which is read as
     * an empty (block-none) list.</p>
     *
     * <pre>
     * // paranoid() is strict() plus the application-layer content detection
     * SecurityConfiguration paranoid = SecurityConfiguration.strict()
     *         .withContentBlockLists(SecurityDefaults.SENSITIVE_PATH_PATTERNS,
     *                 SecurityDefaults.SUSPICIOUS_PARAMETER_NAMES);
     * </pre>
     *
     * @param blockedPathPatterns Block-list of sensitive path literals; empty means block-none.
     *        Enforced for {@code URL_PATH} only
     * @param blockedParameterNames Block-list of parameter names; empty means block-none
     * @return A new SecurityConfiguration identical to this one except for the two block-lists
     */
    public SecurityConfiguration withContentBlockLists(Set<String> blockedPathPatterns,
            Set<String> blockedParameterNames) {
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
                blockedPathPatterns, blockedParameterNames);
    }

    /**
     * Checks if this configuration is considered "strict" based on key security settings.
     *
     * <p>{@code allowDoubleEncoding} still participates in this predicate even though it no longer
     * gates any validation path (ADR-0017) - being reported here is that flag's only remaining
     * observable effect.</p>
     *
     * @return true if this configuration uses strict security policies
     */
    public boolean isStrict() {
        return !allowDoubleEncoding &&
                !allowNullBytes &&
                !allowControlCharacters &&
                !allowExtendedAscii &&
                normalizeUnicode &&
                failOnSuspiciousPatterns;
    }

    /**
     * Checks if this configuration is considered "lenient" based on key security settings.
     *
     * <p>{@code allowDoubleEncoding} still participates in this predicate even though it no longer
     * gates any validation path (ADR-0017) - being reported here is that flag's only remaining
     * observable effect. In particular, a {@code true} value does not mean double-encoded input is
     * accepted.</p>
     *
     * @return true if this configuration uses lenient security policies
     */
    public boolean isLenient() {
        return allowDoubleEncoding &&
                !allowNullBytes &&
                allowControlCharacters &&
                allowExtendedAscii &&
                !normalizeUnicode &&
                !failOnSuspiciousPatterns;
    }
}
