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
import de.cuioss.http.security.core.ValidationType;
import de.cuioss.http.security.monitoring.SecurityEventCounter;
import de.cuioss.http.security.validation.AllowBlockListStage;
import de.cuioss.http.security.validation.CharacterValidationStage;
import de.cuioss.http.security.validation.LengthValidationStage;
import de.cuioss.http.security.validation.PatternMatchingStage;
import lombok.AccessLevel;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.ToString;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Sequential validation pipeline specifically for HTTP header components.
 *
 * <h3>Validation Sequence</h3>
 * <ol>
 *   <li><strong>Length Validation</strong> - Enforces maximum header length limits</li>
 *   <li><strong>Character Validation</strong> - Validates RFC 7230 header characters</li>
 *   <li><strong>Pattern Matching</strong> - (header values only) rejects a value that starts with
 *       a script scheme, {@code javascript:} or {@code vbscript:}, when
 *       {@code failOnSuspiciousPatterns} is set, as under {@code strict()} and
 *       {@code paranoid()}. It is the one pattern decidable from a header value alone
 *       (ADR-0015)</li>
 *   <li><strong>Allow/Block List</strong> - (header names only) enforces the configured
 *       {@code allowedHeaderNames}/{@code blockedHeaderNames} lists against the folded name, in
 *       which {@code _} and {@code -} are one character: a blocked {@code X-User-Id} also blocks
 *       {@code X_User_Id}</li>
 * </ol>
 *
 * <h3>Design Principles</h3>
 * <ul>
 *   <li><strong>Sequential Execution</strong> - Each stage processes the output of the previous stage</li>
 *   <li><strong>Early Termination</strong> - Pipeline stops on first security violation</li>
 *   <li><strong>Security First</strong> - Validates before any transformation</li>
 *   <li><strong>Immutable</strong> - Thread-safe pipeline instance</li>
 * </ul>
 *
 * <h3>HTTP Header Security</h3>
 * <ul>
 *   <li><strong>Header Injection Prevention</strong> - Detects CRLF injection attempts</li>
 *   <li><strong>RFC 7230 Compliance</strong> - Enforces HTTP header character restrictions</li>
 *   <li><strong>Length Limits</strong> - Prevents header-based DoS attacks</li>
 *   <li><strong>Control-Character Rejection</strong> - CR, LF and other control characters are
 *       rejected by RFC 7230 character validation</li>
 * </ul>
 *
 * <h3>Usage Example</h3>
 * <pre>
 * SecurityConfiguration config = SecurityConfiguration.defaults();
 * SecurityEventCounter counter = new SecurityEventCounter();
 *
 * HTTPHeaderValidationPipeline pipeline =
 *     new HTTPHeaderValidationPipeline(config, counter, ValidationType.HEADER_VALUE);
 *
 * try {
 *     Optional&lt;String&gt; safeHeader = pipeline.validate("Bearer eyJhbGciOiJIUzI1NiJ9...");
 *     safeHeader.ifPresent(header -&gt; {
 *         // Use the validated header for processing
 *     });
 * } catch (UrlSecurityException e) {
 *     // Reject the request: e.getFailureType() names the violation, and the pipeline
 *     // has already counted it in the SecurityEventCounter
 * }
 * </pre>
 *
 * <h3>Value Equality</h3>
 * <p>Two {@code HTTPHeaderValidationPipeline} instances are equal when both their
 * {@link ValidationType} and their {@link SecurityConfiguration} are equal, so a header-name
 * pipeline never equals a header-value one and a strict-configured pipeline never equals a
 * lenient-configured one. The configuration is retained solely to give
 * {@code equals}/{@code hashCode} a value basis and is deliberately <strong>not</strong> exposed
 * via an accessor, nor included in the generated {@code toString()}, so this class's public API
 * and rendered form are both unaffected by holding it; the pre-existing
 * {@code getValidationType()} accessor is unchanged.</p>
 *
 * <p>Two fields are deliberately excluded from the basis. The {@link SecurityEventCounter} is
 * mutable shared monitoring state, so including it would make {@code hashCode} change as events
 * are counted and break the {@code hashCode} contract for an instance already used as a hash key.
 * The {@code stages} list is derived deterministically from the configuration and the validation
 * type, so including it would be redundant with them and would reintroduce identity semantics.</p>
 *
 * @since 1.0
 */
@EqualsAndHashCode(callSuper = false, of = {"validationType", "config"})
@ToString(callSuper = true)
@Getter
public final class HTTPHeaderValidationPipeline extends AbstractValidationPipeline {

    private final ValidationType validationType;

    @Getter(AccessLevel.NONE)
    @ToString.Exclude
    private final SecurityConfiguration config;

    /**
     * Creates a new HTTP header validation pipeline with the specified configuration.
     * The pipeline can be configured for either header names or header values.
     *
     * @param config The security configuration to use
     * @param eventCounter The counter for tracking security events
     * @param validationType The type of header component to validate (HEADER_NAME or HEADER_VALUE)
     * @throws NullPointerException if config, eventCounter, or validationType is null
     * @throws IllegalArgumentException if validationType is not a header type
     */
    public HTTPHeaderValidationPipeline(SecurityConfiguration config,
            SecurityEventCounter eventCounter,
            ValidationType validationType) {
        super(createStages(config, validationType), Objects.requireNonNull(eventCounter, "EventCounter must not be null"));
        Objects.requireNonNull(validationType, "ValidationType must not be null");

        if (!validationType.isHeader()) {
            throw new IllegalArgumentException("ValidationType must be a header type, got: " + validationType);
        }

        this.validationType = validationType;
        this.config = config;
    }

    private static List<HttpSecurityValidator> createStages(SecurityConfiguration config, ValidationType validationType) {
        Objects.requireNonNull(config, "Config must not be null");
        Objects.requireNonNull(validationType, "ValidationType must not be null");

        // Create validation stages in the correct order for HTTP headers
        // Note: Headers typically don't need URL decoding, so we skip DecodingStage.
        // Normalization is omitted because it is a pass-through for the header validation types:
        // dot-segment resolution applies to path components only.
        List<HttpSecurityValidator> stages = new ArrayList<>(List.of(
                new LengthValidationStage(config, validationType),
                new CharacterValidationStage(config, validationType)
        ));
        if (validationType == ValidationType.HEADER_NAME) {
            // Header-name allow/block list enforcement (empty lists => no-op, allow-all).
            stages.add(AllowBlockListStage.forHeaderNames(config));
        } else {
            // The script-scheme check, the one pattern decidable from a header value alone. The
            // pattern stage is a pass-through for a header name, so it is not wired there.
            stages.add(new PatternMatchingStage(config, validationType));
        }
        return List.copyOf(stages);
    }

    @Override
    public ValidationType getValidationType() {
        return validationType;
    }

}