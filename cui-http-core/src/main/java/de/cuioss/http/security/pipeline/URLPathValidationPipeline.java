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
package de.cuioss.http.security.pipeline;

import de.cuioss.http.security.config.SecurityConfiguration;
import de.cuioss.http.security.core.HttpSecurityValidator;
import de.cuioss.http.security.core.UrlSecurityFailureType;
import de.cuioss.http.security.core.ValidationType;
import de.cuioss.http.security.data.CanonicalPath;
import de.cuioss.http.security.exceptions.UrlSecurityException;
import de.cuioss.http.security.monitoring.SecurityEventCounter;
import de.cuioss.http.security.validation.*;
import lombok.AccessLevel;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.ToString;
import org.jspecify.annotations.Nullable;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Sequential validation pipeline specifically for URL path components.
 *
 * <p>The input is a path component such as {@code /api/users/123}, not an absolute URL, so no
 * preset rejects a scheme such as {@code http:}, {@code ftp:}, {@code gopher:} or {@code ldap:}.
 * Extracting the path and deciding which schemes are acceptable is the caller's responsibility.</p>
 *
 * <h3>Validation Sequence</h3>
 * <p>Six stages run in this order; {@code PatternMatchingStage} appears twice:</p>
 * <ol>
 *   <li><strong>Length Validation</strong> - Enforces maximum path length limits</li>
 *   <li><strong>Character Validation</strong> - Validates RFC 3986 path characters</li>
 *   <li><strong>Pattern Matching (pre-decode)</strong> - Detects injection attacks and suspicious
 *       patterns in the raw input</li>
 *   <li><strong>Decoding</strong> - URL decodes with security checks</li>
 *   <li><strong>Normalization</strong> - Path normalization and traversal detection</li>
 *   <li><strong>Pattern Matching (post-normalization)</strong> - Re-runs the same detection on the
 *       decoded and normalized value</li>
 * </ol>
 *
 * <p>Behind the six stages the pipeline applies the <strong>path-parameter policy</strong>
 * ({@code PathParameterPolicyStage}, ADR-0030) to their result: a {@code ;} in the decoded path
 * is rejected with {@code MATRIX_PARAMETER_DETECTED} unless the configuration admits path
 * parameters. It runs last, so that every detection of the stages keeps its own verdict, and it
 * is not an element of {@link #getStages()}. One detection of the stages is the exception: a
 * {@code ..} segment that carries a path parameter ({@code /..;/}) is found by
 * {@code PatternMatchingStage}, which reports it under the policy's type
 * {@code MATRIX_PARAMETER_DETECTED} where the configuration refuses path parameters, and as
 * {@code PATH_TRAVERSAL_DETECTED} where it admits them (ADR-0028, ADR-0030).</p>
 *
 * <p>Pattern matching runs on both sides of decoding by design. The pre-decode pass catches raw
 * attack literals that decoding would otherwise consume or rewrite before they could be seen; the
 * post-normalization pass catches the patterns that only become visible once percent-decoding and
 * RFC 3986 dot-segment resolution have been applied. Neither pass subsumes the other, so both are
 * required for defence-in-depth against canonicalization attacks.</p>
 *
 * <h3>Design Principles</h3>
 * <ul>
 *   <li><strong>Sequential Execution</strong> - Each stage processes the output of the previous stage</li>
 *   <li><strong>Early Termination</strong> - Pipeline stops on first security violation</li>
 *   <li><strong>Security First</strong> - Validates before any transformation</li>
 *   <li><strong>Immutable</strong> - Thread-safe pipeline instance</li>
 * </ul>
 *
 * <h3>Usage Example</h3>
 * <pre>
 * SecurityConfiguration config = SecurityConfiguration.defaults();
 * SecurityEventCounter counter = new SecurityEventCounter();
 *
 * URLPathValidationPipeline pipeline = new URLPathValidationPipeline(config, counter);
 *
 * try {
 *     Optional&lt;String&gt; safePath = pipeline.validate("/api/users/123");
 *     safePath.ifPresent(path -&gt; {
 *         // Use the validated path for processing
 *     });
 * } catch (UrlSecurityException e) {
 *     // Handle security violation
 *     log.warn("Path validation failed: {}", e.getMessage());
 * }
 * </pre>
 *
 * <h3>Both forms of a path: what a proxy routes on and what it forwards</h3>
 * <p>{@link #validate(String)} returns the decoded, normalised path only. That is the form to route
 * and authorise on, and it is not a form to forward: a decoded {@code %}, space or non-ASCII
 * character changes the request on the wire. Two further entry points return a
 * {@link CanonicalPath} that holds the decoded form and the wire form to forward. They differ in
 * the input they take, and each name says which:</p>
 * <ul>
 *   <li>{@link #validateWirePath(String)} takes the path as it stood on the request line, still
 *       percent-encoded - the same input as {@code validate}.</li>
 *   <li>{@link #validateDecodedPath(String)} takes a path that is <em>already decoded</em>, for a
 *       caller that holds nothing else - a framework handed it the decoded path. Its {@code %} is
 *       a literal percent sign and is never read as the start of an escape.</li>
 * </ul>
 * <pre>
 * CanonicalPath path = pipeline.validateWirePath("/files/a%20b%25c%7Cd/%C3%BC").orElseThrow();
 * path.decoded(); // "/files/a b%c|d/ü"
 * path.wire();    // "/files/a%20b%25c%7Cd/%C3%BC"
 *
 * // The same path, held decoded: same verdict, same result
 * pipeline.validateDecodedPath("/files/a b%c|d/ü").orElseThrow().equals(path); // true
 * </pre>
 * <p>Passing a decoded path to {@code validate} or {@code validateWirePath} decodes it a second
 * time and rejects ordinary paths: a space or a non-ASCII character is not a wire-form character,
 * and a literal {@code %41} would be read as {@code A}.</p>
 *
 * <h3>Value Equality</h3>
 * <p>Two {@code URLPathValidationPipeline} instances are equal when their
 * {@link SecurityConfiguration} is equal. The configuration is retained solely to give
 * {@code equals}/{@code hashCode} a value basis and is deliberately <strong>not</strong> exposed
 * via an accessor, nor included in the generated {@code toString()}, so this class's public
 * API and rendered form are both unaffected by holding it.</p>
 *
 * <p>Two fields are deliberately excluded from the basis. The {@link SecurityEventCounter} is
 * mutable shared monitoring state, so including it would make {@code hashCode} change as events
 * are counted and break the {@code hashCode} contract for an instance already used as a hash key.
 * The {@code stages} list is derived deterministically from the configuration and most stages have
 * no value equality of their own, so including it would be redundant with the configuration and
 * would reintroduce identity semantics.</p>
 *
 * @since 1.0
 */
@EqualsAndHashCode(callSuper = false, of = {"config"})
@ToString(callSuper = true)
@Getter
public final class URLPathValidationPipeline extends AbstractValidationPipeline {

    private static final ValidationType VALIDATION_TYPE = ValidationType.URL_PATH;

    private static final String HEX_DIGITS = "0123456789ABCDEF";

    @Getter(AccessLevel.NONE)
    @ToString.Exclude
    private final SecurityConfiguration config;

    /**
     * Applied to the result of the stages; see {@link #validate(String)}. Like the configuration
     * it is built from, it has no accessor and is not part of the rendered form.
     */
    @Getter(AccessLevel.NONE)
    @ToString.Exclude
    private final PathParameterPolicyStage pathParameterPolicy;

    /**
     * Creates a new URL path validation pipeline with the specified configuration.
     *
     * @param config The security configuration to use
     * @param eventCounter The counter for tracking security events
     * @throws NullPointerException if config or eventCounter is null
     */
    public URLPathValidationPipeline(SecurityConfiguration config,
            SecurityEventCounter eventCounter) {
        this(config, eventCounter, createStages(config));
    }

    /**
     * Creates a pipeline over the given stages. Exists for the tests of this package, which need
     * a stage list that breaks the round trip {@link #validateWirePath(String)} enforces; the
     * stages of a pipeline built through the public constructor cannot.
     *
     * @param config The security configuration, the basis of {@code equals} and {@code hashCode}
     * @param eventCounter The counter for tracking security events
     * @param stages The stages to run, in order
     * @throws NullPointerException if eventCounter is null
     */
    URLPathValidationPipeline(SecurityConfiguration config, SecurityEventCounter eventCounter,
            List<HttpSecurityValidator> stages) {
        super(stages, Objects.requireNonNull(eventCounter, "EventCounter must not be null"));
        this.config = config;
        this.pathParameterPolicy = new PathParameterPolicyStage(config, VALIDATION_TYPE);
    }

    /**
     * Runs the stages and then applies the path-parameter policy to their result.
     *
     * <p>The policy stands behind the stages, on the decoded and normalised path: the literal
     * {@code ;} and its escapes receive one verdict, and no detection of a stage is overtaken by
     * it (ADR-0030). Its rejection is counted and shaped like a stage's.</p>
     *
     * @param value the percent-encoded path component, or {@code null}
     * @return the decoded, normalised path, or an empty {@code Optional} if {@code value} is
     *         {@code null}
     * @throws UrlSecurityException if a stage or the path-parameter policy rejects the path
     */
    @Override
    public Optional<String> validate(@Nullable String value) throws UrlSecurityException {
        Optional<String> validated = super.validate(value);
        if (value == null || validated.isEmpty()) {
            return validated;
        }
        try {
            return pathParameterPolicy.validate(validated.get());
        } catch (UrlSecurityException e) {
            eventCounter.increment(e.getFailureType());
            throw UrlSecurityException.builder()
                    .failureType(e.getFailureType())
                    .validationType(VALIDATION_TYPE)
                    .originalInput(value)
                    .detail(e.getDetail().orElse("Validation failed"))
                    .cause(e)
                    .build();
        }
    }

    private static List<HttpSecurityValidator> createStages(SecurityConfiguration config) {
        Objects.requireNonNull(config, "Config must not be null");
        // Create validation stages in the correct order.
        // CRITICAL: PatternMatchingStage runs TWICE - once before decoding/normalization to catch
        // raw traversal literals, and once after normalization to catch what decoding and
        // dot-segment resolution reveal. Neither pass subsumes the other.
        return List.of(
                new LengthValidationStage(config, ValidationType.URL_PATH),
                new CharacterValidationStage(config, ValidationType.URL_PATH),
                new PatternMatchingStage(config, ValidationType.URL_PATH), // Run before decoding/normalization to catch raw traversal patterns
                new DecodingStage(config, ValidationType.URL_PATH),
                new NormalizationStage(config, ValidationType.URL_PATH),
                new PatternMatchingStage(config, ValidationType.URL_PATH)  // Run again after normalization for defense-in-depth against canonicalization attacks
        );
    }

    @Override
    public ValidationType getValidationType() {
        return VALIDATION_TYPE;
    }

    /**
     * Validates a URL path as it stood on the request line and returns both of its forms.
     *
     * <p>The input is the same as for {@link #validate(String)} - the still percent-encoded path -
     * and so are the checks. The result adds the wire form to forward: the decoded, normalised
     * path with every character that RFC 3986 does not admit unescaped in a path segment
     * percent-encoded again, as UTF-8 with upper-case hex digits. A literal {@code +} stays a
     * {@code +}: it is an ordinary character in a path.</p>
     *
     * <p><strong>The wire form is itself validated.</strong> Where it differs from the input - the
     * input held a {@code .} segment, a doubled slash, a lower-case or unnecessary escape - it is
     * run through the stages once more and must come back as the same decoded path. A path whose
     * wire form this pipeline would not accept is rejected here, so the path a caller forwards is
     * never one the caller could not have received.</p>
     *
     * <p><strong>Two inputs that {@code validate} accepts are rejected here</strong>, both with
     * {@code PATH_TOO_LONG}, because the wire form can be longer than the input and the length
     * limit applies to what is forwarded:</p>
     * <ul>
     *   <li><em>A raw character outside the path set.</em> Under a configuration that admits
     *       one unescaped, such as unencoded extended ASCII in {@code lenient()}, a path short
     *       enough on input can exceed {@code maxPathLength} once those characters are
     *       escaped: a raw {@code ü} is one character on input and six on the wire.</li>
     *   <li><em>A length the Unicode fold expands.</em> Where the configuration normalises
     *       Unicode ({@code normalizeUnicode}, as {@code defaults()}, {@code strict()} and
     *       {@code paranoid()} do), the decoded path is the NFKC form, and a compatibility
     *       character can fold to many: {@code %EF%B7%BA} (U+FDFA) is nine characters on input
     *       and folds to eighteen characters that take ninety-nine on the wire. Eleven of them
     *       pass {@code validate} under {@code strict()} and are rejected here.</li>
     * </ul>
     *
     * <p><strong>The fold rewrites the path that is forwarded.</strong> Under such a
     * configuration both forms hold the folded path, not the characters of the request:
     * {@code /%EF%BD%81dmin}, whose first letter is the full-width {@code a} (U+FF41), comes
     * back as {@code /admin} in the decoded form and in the wire form. The next hop receives
     * the path the caller routed and authorised on, and not the spelling the client sent; a
     * back-end that distinguishes the two spellings no longer sees the difference.</p>
     *
     * <p><strong>An escape of a character a segment admits is not kept.</strong> The wire form is
     * built from the decoded form, which does not record how a character was spelled. An escaped
     * unreserved character comes back as the character ({@code %7E} as {@code ~}), which RFC 3986
     * Section 2.3 declares equivalent. So does an escaped sub-delimiter: {@code %2B} comes back
     * as {@code +}, and under a configuration that admits path parameters
     * ({@code allowPathParameters}) {@code %3B} comes back as {@code ;}. A next hop that strips
     * path parameters before it decodes reads that wire form differently from the request; a
     * caller that forwards to one keeps the default, which rejects both spellings (ADR-0030).</p>
     *
     * <p>Under a configuration that admits a percent-encoded path separator
     * ({@code allowEncodedPathSeparators}) the decoded form holds the separator, and the wire
     * form therefore holds a {@code /} where the input held {@code %2F}: that configuration gives
     * up the segment structure of the request (ADR-0029), and the wire form cannot restore
     * it.</p>
     *
     * <pre>
     * CanonicalPath path = pipeline.validateWirePath("/api/./users/J%c3%bcrgen").orElseThrow();
     * path.decoded(); // "/api/users/Jürgen"
     * path.wire();    // "/api/users/J%C3%BCrgen"
     * </pre>
     *
     * @param wirePath the percent-encoded path component of the request, or {@code null}
     * @return the decoded form and the wire form, or an empty {@code Optional} if
     *         {@code wirePath} is {@code null}
     * @throws UrlSecurityException if the path, or the wire form derived from it, violates a rule
     *         of this pipeline; the rejection is counted like one raised by {@code validate}
     * @since 3.4
     */
    public Optional<CanonicalPath> validateWirePath(@Nullable String wirePath) throws UrlSecurityException {
        if (wirePath == null) {
            return Optional.empty();
        }
        return Optional.of(canonicalize(wirePath, wirePath));
    }

    /**
     * Validates a URL path that is already percent-decoded and returns both of its forms.
     *
     * <p>Use it where the decoded path is all the caller holds. The value is never decoded: a
     * {@code %} in it is a literal percent sign, a space is a space. The method derives the wire
     * form of the value - each character that needs it percent-encoded, exactly as
     * {@link #validateWirePath(String)} writes its result - and validates that wire form. The
     * verdict and the failure type are therefore the ones the encoded spelling of the same path
     * receives: {@code /files/../etc} is a traversal, a NUL is a null byte, and
     * {@code /files/a b%c|d/ü} is accepted.</p>
     *
     * <p>Consequences of validating the wire form:</p>
     * <ul>
     *   <li>The length limit applies to the wire form, as it does for a request. A decoded path
     *       that is itself longer than {@code maxPathLength} is rejected with
     *       {@code PATH_TOO_LONG} before any wire form is built: each of its characters needs at
     *       least one character on the wire.</li>
     *   <li>A literal {@code %} followed by two hex digits ({@code /a%2Fb} as decoded text) is
     *       rejected with {@code DOUBLE_ENCODING}: its wire form is {@code /a%252Fb}, which no
     *       configuration accepts.</li>
     *   <li>A raw backslash is rejected with {@code ENCODED_PATH_SEPARATOR}, the verdict of its
     *       wire form {@code %5C}, and accepted where the configuration admits that escape
     *       ({@code allowEncodedPathSeparators}).</li>
     *   <li>The returned decoded form can differ from the input: {@code .} segments and doubled
     *       slashes are removed and, where the configuration normalises Unicode, the value is
     *       folded. Route on the returned form.</li>
     * </ul>
     *
     * <pre>
     * CanonicalPath path = pipeline.validateDecodedPath("/files/a b%c|d/ü").orElseThrow();
     * path.decoded(); // "/files/a b%c|d/ü"
     * path.wire();    // "/files/a%20b%25c%7Cd/%C3%BC"
     *
     * pipeline.validateDecodedPath("/files/../etc"); // throws, PATH_TRAVERSAL_DETECTED
     * </pre>
     *
     * @param decodedPath the path component, already percent-decoded, or {@code null}
     * @return the decoded form and the wire form, or an empty {@code Optional} if
     *         {@code decodedPath} is {@code null}
     * @throws UrlSecurityException if the path violates a rule of this pipeline, or holds an
     *         unpaired surrogate, which has no UTF-8 encoding ({@code INVALID_ENCODING}); the
     *         rejection is counted like one raised by {@code validate}
     * @since 3.4
     */
    public Optional<CanonicalPath> validateDecodedPath(@Nullable String decodedPath) throws UrlSecurityException {
        if (decodedPath == null) {
            return Optional.empty();
        }
        if (decodedPath.length() > config.maxPathLength()) {
            // The wire form is at least as long as the decoded form, so it would be rejected for
            // its length. Rejecting here keeps the work for an overlong value bounded.
            throw reject(decodedPath, UrlSecurityFailureType.PATH_TOO_LONG,
                    "Decoded path length %d exceeds maximum %d".formatted(decodedPath.length(), config.maxPathLength()));
        }
        return Optional.of(canonicalize(decodedPath, toWireForm(decodedPath, decodedPath)));
    }

    /**
     * Runs the stages on a wire form and builds the result, validating the canonical wire form a
     * second time where it differs from the one that was run.
     *
     * @param callerInput the value the caller passed, reported as the original input of a rejection
     * @param wireInput the wire form to validate: {@code callerInput} itself, or its wire form
     * @return the decoded form and the canonical wire form
     */
    private CanonicalPath canonicalize(String callerInput, String wireInput) {
        String decoded = runStages(callerInput, wireInput);
        String wire = toWireForm(callerInput, decoded);
        if (!wire.equals(wireInput) && !runStages(callerInput, wire).equals(decoded)) {
            throw reject(callerInput, UrlSecurityFailureType.INVALID_ENCODING,
                    "Wire form of the path does not validate to the path it was built from");
        }
        return new CanonicalPath(decoded, wire);
    }

    /**
     * Runs the stages on a wire form. A rejection is reported against the value the caller passed,
     * so that a caller of {@link #validateDecodedPath(String)} never sees a wire form it did not
     * write as the original input.
     */
    private String runStages(String callerInput, String wireForm) {
        try {
            return validate(wireForm).orElseThrow(
                    () -> new IllegalStateException("A validation stage returned no value for a non-null path"));
        } catch (UrlSecurityException e) {
            if (callerInput.equals(wireForm)) {
                throw e;
            }
            throw UrlSecurityException.builder()
                    .failureType(e.getFailureType())
                    .validationType(VALIDATION_TYPE)
                    .originalInput(callerInput)
                    .sanitizedInput(e.getSanitizedInput().orElse(null))
                    .detail(e.getDetail().orElse("Validation failed"))
                    .cause(e)
                    .build();
        }
    }

    /**
     * Writes the wire form of a decoded path: {@code /} and every character RFC 3986 admits
     * unescaped in a path segment are copied, every other character is percent-encoded as UTF-8
     * with upper-case hex digits. Decoding the result once yields {@code decoded} again.
     *
     * @param callerInput the value the caller passed, reported as the original input of a rejection
     * @param decoded the decoded path
     * @return the wire form
     * @throws UrlSecurityException with {@code INVALID_ENCODING} if {@code decoded} holds an
     *         unpaired surrogate, which UTF-8 cannot encode
     */
    private String toWireForm(String callerInput, String decoded) {
        StringBuilder wire = new StringBuilder(decoded.length() + 16);
        int i = 0;
        while (i < decoded.length()) {
            int codePoint = decoded.codePointAt(i);
            if (CharacterValidationConstants.RFC3986_PATH_CHARS.test(codePoint)) {
                wire.append((char) codePoint);
            } else if (codePoint >= Character.MIN_SURROGATE && codePoint <= Character.MAX_SURROGATE) {
                throw reject(callerInput, UrlSecurityFailureType.INVALID_ENCODING,
                        "Unpaired surrogate (U+%04X) at position %d has no UTF-8 encoding"
                                .formatted(codePoint, i));
            } else {
                for (byte octet : Character.toString(codePoint).getBytes(StandardCharsets.UTF_8)) {
                    wire.append('%').append(HEX_DIGITS.charAt((octet >> 4) & 0x0F)).append(HEX_DIGITS.charAt(octet & 0x0F));
                }
            }
            i += Character.charCount(codePoint);
        }
        return wire.toString();
    }

    /**
     * Counts and builds a rejection this class raises itself, in the shape the stages' rejections
     * leave {@link #validate(String)} in.
     */
    private UrlSecurityException reject(String callerInput, UrlSecurityFailureType failureType, String detail) {
        eventCounter.increment(failureType);
        return UrlSecurityException.builder()
                .failureType(failureType)
                .validationType(VALIDATION_TYPE)
                .originalInput(callerInput)
                .detail(detail)
                .build();
    }

}
