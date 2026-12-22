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
import de.cuioss.http.security.core.HttpSecurityValidator;
import de.cuioss.http.security.core.UrlSecurityFailureType;
import de.cuioss.http.security.core.ValidationType;
import de.cuioss.http.security.exceptions.UrlSecurityException;
import lombok.EqualsAndHashCode;
import lombok.ToString;
import org.jspecify.annotations.Nullable;

import java.util.Optional;
import java.util.function.IntPredicate;

/**
 * Character validation stage that enforces RFC-compliant character sets for HTTP components.
 *
 * <p>This stage validates input characters against component-specific allowed character sets,
 * ensuring compliance with HTTP specifications and preventing character-based security attacks.
 * It performs character validation including null byte detection, control character
 * filtering, and percent-encoding validation.</p>
 *
 * <h3>Design Principles</h3>
 * <ul>
 *   <li><strong>RFC Compliance</strong> - Enforces RFC 3986 (URI), RFC 6265 (cookies) and RFC 7230
 *       (HTTP) character rules</li>
 *   <li><strong>Security First</strong> - Rejects dangerous characters before any processing</li>
 *   <li><strong>Context Aware</strong> - Different character sets for different HTTP components</li>
 *   <li><strong>Performance</strong> - Uses BitSet for O(1) character lookups</li>
 *   <li><strong>Configurable</strong> - Allows fine-tuning of character validation rules</li>
 * </ul>
 *
 * <h3>Character Validation Rules</h3>
 *
 * <p><strong>Scope - encoded (wire) form only.</strong> This stage sees the input exactly as it
 * arrived on the wire, so the allow-list below is enforced against the encoded form. A
 * percent-encoded sequence is validated as percent-encoding ({@code %} plus two hex digits); the
 * characters it decodes to are not visible here. This stage therefore guarantees nothing about the
 * decoded form.</p>
 *
 * <p><strong>Which pipelines pair this stage with {@link DecodingStage}.</strong> Only the URL path
 * and URL parameter (name and value) pipelines run this stage <em>before</em> a
 * {@code DecodingStage}; there, {@code DecodingStage} owns the decoded-form guarantees (null byte,
 * combining mark, control characters, and parameter-name delimiters) and re-checks them after
 * decoding for exactly this reason. The header pipelines ({@link ValidationType#HEADER_NAME},
 * {@link ValidationType#HEADER_VALUE}) run this stage with no {@code DecodingStage} at all - header
 * input is not percent-decoded, so the wire form is the only form and there is no decoded-form
 * re-check downstream. One decoded-form rule is therefore enforced here, on the wire form: a
 * percent-encoded CR or LF ({@code %0d}, {@code %0a}) in a header or cookie name or value is
 * rejected with the verdict of the raw character, because a consumer behind this library may
 * decode what the library does not. It is a policy -
 * {@link SecurityConfiguration#allowEncodedLineBreaksInHeadersAndCookies()} switches it off, as
 * {@code lenient()} does (ADR-0026). The content-type pipeline runs this stage under
 * {@link ValidationType#HEADER_VALUE} and likewise pairs it with no {@code DecodingStage}, for the
 * same reason. No {@link ValidationType#BODY} pipeline exists - {@code PipelineFactory.createPipeline}
 * rejects that type.</p>
 *
 * <p>Per-{@link ValidationType} character sets. A character set is defined for each type below,
 * independently of whether a pipeline currently wires that type:</p>
 *
 * <ul>
 *   <li><strong>URL Paths</strong> - RFC 3986 unreserved + path-specific characters</li>
 *   <li><strong>Parameters</strong> - RFC 3986 section 3.4 {@code query} characters - unreserved plus
 *       {@code / : @ ? &amp; =} and the query sub-delims - with percent-encoding support</li>
 *   <li><strong>Headers</strong> - RFC 7230 visible ASCII minus delimiters</li>
 *   <li><strong>Cookie names</strong> - the RFC 6265 {@code cookie-name} grammar, which is the
 *       RFC 7230/2616 {@code token} set (same as a header name) - notably excluding {@code =},
 *       so a name cannot smuggle a second {@code name=value} boundary</li>
 *   <li><strong>Cookie values</strong> - RFC 6265 section 4.1.1 {@code cookie-octet}: US-ASCII
 *       excluding CTLs, whitespace, DQUOTE, comma, semicolon and backslash. DQUOTE is rejected
 *       wherever it appears - there is no matched-quote-pair carve-out</li>
 *   <li><strong>Bodies</strong> - Content-type specific character validation</li>
 * </ul>
 *
 * <h3>Security Features</h3>
 *
 * <p>Each feature below applies to the encoded form only, per the scope note above.</p>
 *
 * <ul>
 *   <li><strong>Null Byte Detection</strong> - Rejects a literal null byte, and the encoded
 *       {@code %00} spelling, in the wire form</li>
 *   <li><strong>Control Character Filtering</strong> - Blocks control characters present literally
 *       in the wire form; in the URL path and parameter pipelines a percent-encoded control
 *       character is caught after decoding by {@link DecodingStage}</li>
 *   <li><strong>Line Terminators in Headers and Cookies</strong> - Rejects a raw {@code U+2028}
 *       or {@code U+2029} in a header or cookie name or value under every preset, and a
 *       percent-encoded CR or LF there unless
 *       {@code allowEncodedLineBreaksInHeadersAndCookies} is set</li>
 *   <li><strong>Percent Encoding Validation</strong> - Validates hex digit sequences</li>
 *   <li><strong>High-Bit Character Control</strong> - Configurable handling of non-ASCII characters</li>
 * </ul>
 *
 * <p>Escaping decoded content for an HTML or JavaScript context is <em>not</em> performed here and
 * is an application-layer responsibility: only the application knows the sink a value flows into,
 * and therefore which escaping applies.</p>
 *
 * <h3>Usage Examples</h3>
 * <pre>
 * // Create character validation stage
 * SecurityConfiguration config = SecurityConfiguration.defaults();
 * CharacterValidationStage validator = new CharacterValidationStage(config, ValidationType.URL_PATH);
 *
 * // Validate URL path characters
 * try {
 *     validator.validate("/api/users/123"); // Valid path characters
 *     validator.validate("/api/../etc/passwd"); // May contain invalid traversal patterns
 * } catch (UrlSecurityException e) {
 *     logger.warn("Invalid characters detected: {}", e.getFailureType());
 * }
 *
 * // Validate parameter with percent encoding
 * CharacterValidationStage paramValidator = new CharacterValidationStage(config, ValidationType.PARAMETER_VALUE);
 * try {
 *     paramValidator.validate("hello%20world"); // Valid percent-encoded space
 *     paramValidator.validate("hello%00world"); // Null byte - will be rejected
 * } catch (UrlSecurityException e) {
 *     logger.warn("Character validation failed: {}", e.getDetail());
 * }
 * </pre>
 *
 * <h3>Configuration Options</h3>
 * <ul>
 *   <li><strong>allowNullBytes</strong> - Whether to permit null bytes (default: false)</li>
 *   <li><strong>allowControlCharacters</strong> - Whether to permit control characters (default: false)</li>
 *   <li><strong>allowExtendedAscii</strong> - Whether to permit extended ASCII characters (160-255).
 *       <ul>
 *         <li>For URL paths and parameters: Allows characters 160-255 when enabled</li>
 *         <li>For header names and cookies: Always rejected per RFC (setting ignored)</li>
 *         <li>For header values and body: Enables both extended ASCII and <em>all</em> Unicode
 *             above 255. At the {@code false} default a header value is ASCII-only, whereas a
 *             body still admits 160-255 because {@code HTTP_BODY_CHARS} includes that range; for
 *             both types Unicode above 255 requires the explicit opt-in</li>
 *         <li>Note: Unicode beyond 255 is always rejected for URLs per RFC 3986. Like every rule
 *             of this stage it applies to the wire form: a percent-encoded code point above 255
 *             is valid percent-encoding here, and its decoded form is judged by
 *             {@link DecodingStage}, which admits it (ADR-0011)</li>
 *         <li>Note: the C1 range (128-159) is <em>not</em> reachable through this flag - see the
 *             unconditional rule below</li>
 *       </ul>
 *       (default: false)</li>
 * </ul>
 *
 * <h3>Unconditional Rules (not reachable through configuration)</h3>
 * <p>Two rules hold regardless of every configuration flag, because relaxing them would hand an
 * attacker a parser-level primitive rather than merely widen an allowed character set:</p>
 * <ul>
 *   <li><strong>CR/LF in header and cookie names and values</strong> - rejected regardless of
 *       {@code allowControlCharacters}, because cookies travel in the Cookie/Set-Cookie headers and
 *       a CR or LF there is HTTP response splitting</li>
 *   <li><strong>Every C0 control in a header or cookie name or value</strong> - rejected regardless
 *       of {@code allowControlCharacters}, except the whitespace the type's own character set
 *       admits (HTAB in a header value; no cookie type admits any C0 control, including HTAB, per
 *       RFC 6265's {@code cookie-octet}). The header pipeline composes no {@link DecodingStage},
 *       and no pipeline composes a {@code DecodingStage} with a cookie type either, so this stage
 *       is the sole character guard for both and a VT or FF admitted here would reach the
 *       application unchecked</li>
 *   <li><strong>The C1 range (128-159)</strong> - rejected regardless of {@code allowExtendedAscii}
 *       for every validation type. These are non-printing controls, not extended-ASCII text, and
 *       {@code U+0085} (NEL) is treated as a line terminator by several parsers</li>
 * </ul>
 *
 * <h3>Performance Characteristics</h3>
 * <ul>
 *   <li>O(n) time complexity where n is input length</li>
 *   <li>O(1) character lookup using BitSet</li>
 *   <li>Early termination on first invalid character</li>
 *   <li>Minimal memory allocation during validation</li>
 * </ul>
 *
 * @see CharacterValidationConstants
 * @see SecurityConfiguration
 * @see ValidationType
 * @since 1.0
 */
@EqualsAndHashCode
@ToString
public final class CharacterValidationStage implements HttpSecurityValidator {

    private final IntPredicate allowedChars;
    private final ValidationType validationType;
    private final boolean allowPercentEncoding;
    /**
     * Whether a percent-encoded CR or LF is rejected: for a header or cookie type, unless
     * {@link SecurityConfiguration#allowEncodedLineBreaksInHeadersAndCookies()} admits it.
     */
    private final boolean rejectEncodedLineBreaks;
    private final boolean allowNullBytes;
    private final boolean allowControlCharacters;
    private final boolean allowExtendedAscii;

    public CharacterValidationStage(SecurityConfiguration config, ValidationType type) {
        this.validationType = type;
        this.allowNullBytes = config.allowNullBytes();
        this.allowControlCharacters = config.allowControlCharacters();
        this.allowExtendedAscii = config.allowExtendedAscii();
        // Shared immutable membership test - the backing character set is private and
        // cannot be corrupted, so no per-stage defensive copy is needed.
        this.allowedChars = CharacterValidationConstants.getCharacterSet(type);

        // Determine if percent encoding is allowed based on type
        this.allowPercentEncoding = switch (type) {
            case URL_PATH, PARAMETER_NAME, PARAMETER_VALUE -> true;
            default -> false;  // HEADER_NAME, HEADER_VALUE and others don't allow percent encoding
        };
        this.rejectEncodedLineBreaks = isHeaderOrCookieType() && !config.allowEncodedLineBreaksInHeadersAndCookies();
    }

    @Override
    @SuppressWarnings("squid:S3516")
    public Optional<String> validate(@Nullable String value) throws UrlSecurityException {
        // Quick check for null/empty
        if (value == null) {
            return Optional.empty();
        }
        if (value.isEmpty()) {
            return Optional.of(value);
        }

        validateCharacters(value);
        return Optional.of(value);
    }

    /**
     * Validates all characters in the input string.
     * @param value The string to validate
     * @throws UrlSecurityException if any character validation fails
     */
    @SuppressWarnings("java:S135")
    private void validateCharacters(String value) throws UrlSecurityException {
        int i = 0;
        while (i < value.length()) {
            char ch = value.charAt(i);

            // Check for null byte FIRST (highest priority security check).
            // Self-contained: skip remaining loop body so future reordering
            // cannot inadvertently process a null byte through other checks.
            if (ch == '\0') {
                handleNullByte(value, i);
                i++;
                continue;
            }

            // A header or cookie type is never decoded by this library, but a consumer behind it
            // may decode it. Unless the configuration admits it, a percent-encoded CR or LF there
            // earns the verdict of the raw one (ADR-0026).
            if (ch == '%' && rejectEncodedLineBreaks) {
                int lineBreak = percentEncodedLineBreakAt(value, i);
                if (lineBreak >= 0) {
                    handlePercentEncodedLineBreak(value, lineBreak, i);
                }
            }

            // Handle percent encoding
            if (ch == '%' && allowPercentEncoding) {
                validatePercentEncoding(value, i);
                i += 3; // Skip the percent sign and two hex digits
                continue;
            }

            // Classify by full Unicode code point (not char) so supplementary-plane
            // characters - in particular combining marks - are evaluated against their
            // real code point rather than an individual surrogate half.
            int codePoint = value.codePointAt(i);
            if (!isCharacterAllowed(codePoint)) {
                handleInvalidCharacter(value, codePoint, i);
            }
            i += Character.charCount(codePoint);
        }
    }

    /**
     * Handles null byte detection.
     * @param value The original input string
     * @param position The position of the null byte
     * @throws UrlSecurityException if null bytes are not allowed
     */
    private void handleNullByte(String value, int position) throws UrlSecurityException {
        if (!allowNullBytes) {
            throw UrlSecurityException.builder()
                    .failureType(UrlSecurityFailureType.NULL_BYTE_INJECTION)
                    .validationType(validationType)
                    .originalInput(value)
                    .detail("Null byte detected at position " + position)
                    .build();
        }
    }

    /**
     * Handles invalid character detection.
     * @param value The original input string
     * @param ch The invalid character
     * @param position The position of the invalid character
     * @throws UrlSecurityException for the invalid character
     */
    private void handleInvalidCharacter(String value, int ch, int position) throws UrlSecurityException {
        UrlSecurityFailureType failureType = getFailureTypeForCharacter(ch);
        // Do not render control characters (CR/LF, NUL, ...) verbatim: the detail is included in
        // UrlSecurityException.getMessage(), which callers log, so a raw CR/LF would allow log
        // forging/injection. Non-printable code points are shown as their escaped U+XXXX form.
        String display = Character.isISOControl(ch)
                ? "U+%04X".formatted(ch)
                : new String(Character.toChars(ch));
        throw UrlSecurityException.builder()
                .failureType(failureType)
                .validationType(validationType)
                .originalInput(value)
                .detail("Invalid character '" + display + "' (0x" + Integer.toHexString(ch).toUpperCase() + ") at position " + position)
                .build();
    }

    /**
     * Reports the line break a percent-escape at the given position encodes.
     *
     * <p>The check is a single decoding step, the one a consumer applies: {@code %0d} and
     * {@code %0a} in either hex-digit case. A second encoding layer ({@code %250d}) is literal
     * text after that step and is not matched.</p>
     *
     * @param value The input string
     * @param position The position of a {@code %}
     * @return {@code '\r'} or {@code '\n'} if the escape encodes that character, otherwise
     *         {@code -1}
     */
    private static int percentEncodedLineBreakAt(String value, int position) {
        if (position + 2 >= value.length() || value.charAt(position + 1) != '0') {
            return -1;
        }
        return switch (value.charAt(position + 2)) {
            case 'd', 'D' -> '\r';
            case 'a', 'A' -> '\n';
            default -> -1;
        };
    }

    /**
     * Rejects a percent-encoded line break in a header or cookie name or value, with the failure
     * type the raw character earns for the same validation type.
     *
     * @param value The original input string
     * @param lineBreak The encoded character, {@code '\r'} or {@code '\n'}
     * @param position The position of the percent sign
     * @throws UrlSecurityException always
     */
    private void handlePercentEncodedLineBreak(String value, int lineBreak, int position)
            throws UrlSecurityException {
        throw UrlSecurityException.builder()
                .failureType(getFailureTypeForCharacter(lineBreak))
                .validationType(validationType)
                .originalInput(value)
                .detail("Percent-encoded line break (U+%04X) at position %d".formatted(lineBreak, position))
                .build();
    }

    /**
     * Validates percent encoding at the given position.
     *
     * <p>This is a <em>wire-form encoding check only</em>: it asserts that {@code %} is followed by
     * two hex digits (and rejects the encoded null byte {@code %00}), then skips the triplet without
     * consulting the type's character set. The character the triplet decodes to is deliberately not
     * judged here - percent-encoding is RFC 3986's own carriage mechanism, so an encoded reserved
     * character is normally correct input. {@link DecodingStage} owns the decoded-form re-check and
     * applies it after decoding, and the pipelines that need that guarantee compose it after this
     * stage.</p>
     *
     * @param value The string to validate
     * @param position The position of the percent sign
     * @throws UrlSecurityException if the percent encoding is invalid
     */
    private void validatePercentEncoding(String value, int position) throws UrlSecurityException {
        // Must be followed by two hex digits
        if (position + 2 >= value.length()) {
            throw UrlSecurityException.builder()
                    .failureType(UrlSecurityFailureType.INVALID_ENCODING)
                    .validationType(validationType)
                    .originalInput(value)
                    .detail("Incomplete percent encoding at position " + position)
                    .build();
        }

        char hex1 = value.charAt(position + 1);
        char hex2 = value.charAt(position + 2);
        if (isNotHexDigit(hex1) || isNotHexDigit(hex2)) {
            throw UrlSecurityException.builder()
                    .failureType(UrlSecurityFailureType.INVALID_ENCODING)
                    .validationType(validationType)
                    .originalInput(value)
                    .detail("Invalid hex digits in percent encoding at position " + position)
                    .build();
        }

        // Check for encoded null byte %00
        if (hex1 == '0' && hex2 == '0' && !allowNullBytes) {
            throw UrlSecurityException.builder()
                    .failureType(UrlSecurityFailureType.NULL_BYTE_INJECTION)
                    .validationType(validationType)
                    .originalInput(value)
                    .detail("Encoded null byte (%00) detected at position " + position)
                    .build();
        }
    }

    private boolean isNotHexDigit(char ch) {
        return !((ch >= '0' && ch <= '9') ||
                (ch >= 'A' && ch <= 'F') ||
                (ch >= 'a' && ch <= 'f'));
    }

    /**
     * Header names/values and cookie names/values all travel inside HTTP headers,
     * so CR/LF in any of them is a response-splitting vector.
     */
    private boolean isHeaderOrCookieType() {
        return validationType == ValidationType.HEADER_NAME
                || validationType == ValidationType.HEADER_VALUE
                || validationType == ValidationType.COOKIE_NAME
                || validationType == ValidationType.COOKIE_VALUE;
    }

    /**
     * Checks if a character is allowed based on configuration flags and character sets.
     */
    // S3776: cognitive complexity exceeds the 15 limit — the sequential per-character-class
    // guards (null byte, C0 controls including the two unconditional header rules, the
    // unconditional C1 rejection, extended ASCII, Unicode) are each simple and clearer inline
    // than split across helpers.
    @SuppressWarnings("java:S3776")
    private boolean isCharacterAllowed(int ch) {
        // Null byte (0) - should be allowed if configured (already checked earlier but may reach here)
        if (ch == 0) {
            return allowNullBytes;
        }

        // Control characters (1-31, excluding null which is handled above)
        if (ch <= 31) {
            // CR/LF can never appear in header or cookie names/values - cookies are
            // transmitted via the Cookie/Set-Cookie headers, so allowing CR/LF would
            // enable HTTP response splitting / header injection. Rejected unconditionally
            // regardless of allowControlCharacters.
            if ((ch == '\r' || ch == '\n') && isHeaderOrCookieType()) {
                return false;
            }
            // CR/LF can never appear in a URL path either: RFC 3986 admits neither and RFC 9112
            // forbids whitespace in the request-target. A path that carries one ends the request
            // line of every HTTP/1.1 message it is written into (request splitting, CWE-93/CWE-113),
            // so the verdict does not depend on allowControlCharacters (ADR-0026).
            if ((ch == '\r' || ch == '\n') && validationType == ValidationType.URL_PATH) {
                return false;
            }
            // Always allow common whitespace characters that are in the base character set.
            // This is what keeps HTAB legal in a header value (RFC7230_HEADER_CHARS admits it),
            // and it deliberately runs BEFORE the header rule below.
            if (allowedChars.test(ch)) {
                return true;
            }
            // Every other C0 control is rejected unconditionally in a header or cookie name or
            // value. HTTPHeaderValidationPipeline composes only a length stage and this character
            // stage (plus AllowBlockListStage for names) and no DecodingStage, and no pipeline
            // composes a DecodingStage with a cookie type either, so this stage is the sole
            // character guard for both - there is no downstream re-check that could catch a
            // VT (0x0B) or FF (0x0C) that allowControlCharacters waved through here.
            if (isHeaderOrCookieType()) {
                return false;
            }
            // Other control characters depend on configuration
            return allowControlCharacters;
        }

        // Characters 32-127 (basic ASCII) - check against the base character set
        if (ch <= 127) {
            return allowedChars.test(ch);
        }

        // Extended ASCII characters (128-255)
        // Different validation types have different rules for extended ASCII
        if (ch <= 255) {
            // C1 control characters (128-159) are rejected unconditionally, before the
            // allowExtendedAscii decision, exactly as CR/LF is above. They are non-printing
            // controls, not extended-ASCII text, and U+0085 (NEL) is treated as a line
            // terminator by several parsers - so admitting them via an "extended ASCII"
            // opt-in would smuggle a control character past the ch<=31 branch.
            if (ch <= 159) {
                return false;
            }
            // Header names and cookie names/values must be ASCII-only per RFC
            if (validationType == ValidationType.HEADER_NAME ||
                    validationType == ValidationType.COOKIE_NAME ||
                    validationType == ValidationType.COOKIE_VALUE) {
                return false;  // RFC compliance: these must be ASCII-only
            }
            // For other types (URL paths, parameters, header values, body),
            // allow extended ASCII based on configuration
            return allowExtendedAscii || allowedChars.test(ch);
        }

        // Unicode characters above 255:
        // For URLs (paths/parameters): Always rejected per RFC 3986 (ASCII-only) in the raw wire
        // form; a percent-encoded code point is checked after decoding by DecodingStage instead.
        // For headers/body: Allowed if allowExtendedAscii is true. NOTE the flag's second blast
        // radius: for HEADER_VALUE and BODY it governs ALL Unicode above 255, not just the
        // 128-255 range, so with the fail-secure default (false) neither type admits Unicode
        // above 255 and an integrator carrying it in header values or bodies must opt in
        // explicitly. (BODY still admits 160-255 at the default via HTTP_BODY_CHARS.)
        // Always reject combining marks (any Unicode combining block) as they can cause
        // normalization issues and enable homograph attacks.
        if (CharacterValidationConstants.isCombiningMark(ch)) {
            return false;
        }
        // U+2028 LINE SEPARATOR and U+2029 PARAGRAPH SEPARATOR are line terminators to Unicode and
        // to every consumer that follows it. This stage is the only character gate of the header
        // and cookie types (ADR-0020), so allowExtendedAscii must not admit them there (ADR-0026).
        // The URL types need no rule here: the final rule below rejects their raw non-ASCII under
        // every preset, and DecodingStage rejects the percent-encoded spelling.
        if (isHeaderOrCookieType() && (ch == 0x2028 || ch == 0x2029)) {
            return false;
        }
        // The allowExtendedAscii flag controls both extended ASCII and Unicode for applicable validation types
        return allowExtendedAscii && supportsUnicodeCharacters();
    }

    /**
     * Determines the appropriate failure type for a rejected character.
     */
    private UrlSecurityFailureType getFailureTypeForCharacter(int ch) {
        // Null byte (0)
        if (ch == 0) {
            return UrlSecurityFailureType.NULL_BYTE_INJECTION;
        }

        // Control characters (1-31)
        if (ch <= 31) {
            // For headers, control characters are just invalid characters per RFC
            // For other contexts, they're specifically flagged as control characters for security
            if (validationType == ValidationType.HEADER_NAME || validationType == ValidationType.HEADER_VALUE) {
                return UrlSecurityFailureType.INVALID_CHARACTER;
            }
            // If it's in the base character set, it's just an invalid character for this context
            if (allowedChars.test(ch)) {
                return UrlSecurityFailureType.INVALID_CHARACTER;
            }
            return UrlSecurityFailureType.CONTROL_CHARACTERS;
        }

        // All other invalid characters (including high-bit and Unicode)
        return UrlSecurityFailureType.INVALID_CHARACTER;
    }

    /**
     * Determines if the current validation type supports Unicode characters beyond 255.
     * URL paths and parameter validation are restricted to ASCII per RFC 3986,
     * while body and header content can contain Unicode when allowExtendedAscii is enabled.
     *
     * Note: This method works in conjunction with allowExtendedAscii flag:
     * - For URLs/parameters: Always returns false (ASCII-only per RFC)
     * - For headers/body: Returns true, allowing Unicode when allowExtendedAscii is enabled
     */
    private boolean supportsUnicodeCharacters() {
        return switch (validationType) {
            case BODY -> true;  // Body content can contain Unicode
            case HEADER_VALUE -> true;  // Header values can contain Unicode in some cases
            case URL_PATH, PARAMETER_NAME, PARAMETER_VALUE -> false;  // RFC 3986 is ASCII-based
            case HEADER_NAME -> false;  // Header names should be ASCII
            case COOKIE_NAME, COOKIE_VALUE -> false;  // Cookies should be ASCII-safe
        };
    }
}