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

import java.util.Objects;

/**
 * Factory class for creating HTTP security validation pipelines.
 *
 * <p>This factory provides centralized creation of all HTTP security validation pipelines
 * with consistent configuration and monitoring. It ensures proper pipeline selection
 * based on the type of HTTP component being validated with factory methods for
 * common use cases.</p>
 *
 * <h3>Design Principles</h3>
 * <ul>
 *   <li><strong>Centralized Creation</strong> - Single point for pipeline instantiation</li>
 *   <li><strong>Type Safety</strong> - Compile-time verification of pipeline types</li>
 *   <li><strong>Configuration Consistency</strong> - Ensures all pipelines use same config</li>
 *   <li><strong>Monitoring Integration</strong> - Unified event tracking across pipelines</li>
 * </ul>
 *
 * <h3>Supported Pipeline Types</h3>
 * <ul>
 *   <li><strong>URL Path Validation</strong> - For URL path segments and components</li>
 *   <li><strong>URL Parameter Validation</strong> - For query parameter values</li>
 *   <li><strong>URL Parameter Name Validation</strong> - For query parameter names (query keys),
 *       with name-only rules that reject decoded delimiters and CR/LF</li>
 *   <li><strong>HTTP Header Validation</strong> - For header names and values</li>
 *   <li><strong>Content-Type Validation</strong> - Allow/block-list enforcement for
 *       {@code Content-Type} values</li>
 * </ul>
 *
 * <h3>Deliberately Not Offered</h3>
 * <p>This factory offers <em>no</em> cookie validation pipeline. That is a settled design
 * decision rather than an unshipped feature: a cookie's name, value and attributes have to be
 * judged together against the RFC 6265bis prefix rules, which a single-string pipeline cannot
 * express. Cookies are validated instead by calling
 * {@link de.cuioss.http.security.validation.CookiePrefixValidationStage#validateCookie(de.cuioss.http.security.data.Cookie)}
 * on a {@link de.cuioss.http.security.data.Cookie}. Passing
 * {@link ValidationType#COOKIE_NAME} or {@link ValidationType#COOKIE_VALUE} to
 * {@link #createPipeline(ValidationType, SecurityConfiguration, SecurityEventCounter)} therefore
 * throws {@link IllegalArgumentException} and always will.</p>
 *
 * <p>Likewise, {@link ValidationType#BODY} has no pipeline: HTTP body content validation belongs
 * to the application layer and was removed from this library.</p>
 *
 * <h3>Usage Examples</h3>
 * <pre>
 * SecurityConfiguration config = SecurityConfiguration.defaults();
 * SecurityEventCounter counter = new SecurityEventCounter();
 *
 * // Create specific pipeline types
 * HttpSecurityValidator pathValidator = PipelineFactory.createUrlPathPipeline(config, counter);
 * HttpSecurityValidator paramValidator = PipelineFactory.createUrlParameterPipeline(config, counter);
 * HttpSecurityValidator headerNameValidator = PipelineFactory.createHeaderNamePipeline(config, counter);
 * HttpSecurityValidator headerValueValidator = PipelineFactory.createHeaderValuePipeline(config, counter);
 *
 * // Generic factory method based on validation type
 * HttpSecurityValidator validator = PipelineFactory.createPipeline(ValidationType.URL_PATH, config, counter);
 * </pre>
 *
 * <h3>Thread Safety</h3>
 * <p>This factory class is stateless and thread-safe. All factory methods can be called
 * concurrently from multiple threads. The created pipelines are also thread-safe and
 * immutable.</p>
 *
 * @since 1.0
 */
public final class PipelineFactory {

    /**
     * Private constructor to prevent instantiation of utility class.
     */
    private PipelineFactory() {
        // Utility class
    }

    /**
     * Creates a URL path validation pipeline for validating URL path components.
     *
     * <p>This pipeline validates URL path segments for security threats including:</p>
     * <ul>
     *   <li>Path traversal attacks (../)</li>
     *   <li>Directory escape attempts</li>
     *   <li>Encoded path traversal patterns</li>
     *   <li>Suspicious path patterns</li>
     *   <li>Invalid URL encoding</li>
     * </ul>
     *
     * @param config The security configuration to use
     * @param eventCounter The event counter for tracking security violations
     * @return A configured URL path validation pipeline
     * @throws NullPointerException if config or eventCounter is null
     */
    public static HttpSecurityValidator createUrlPathPipeline(
            SecurityConfiguration config, SecurityEventCounter eventCounter) {
        return new URLPathValidationPipeline(config, eventCounter);
    }

    /**
     * Creates the URL path validation pipeline under its own type, for a caller that needs both
     * forms of a path - a reverse proxy that routes on the decoded form and forwards the wire
     * form.
     *
     * <p>The pipeline is the one {@link #createUrlPathPipeline} returns. Its type gives access to
     * {@link URLPathValidationPipeline#validateWirePath(String)}, for the path as it stood on the
     * request line, and {@link URLPathValidationPipeline#validateDecodedPath(String)}, for a path
     * that is already percent-decoded. Both return a
     * {@link de.cuioss.http.security.data.CanonicalPath}.</p>
     *
     * <pre>
     * URLPathValidationPipeline pipeline =
     *         PipelineFactory.createCanonicalUrlPathPipeline(SecurityConfiguration.strict(), counter);
     * CanonicalPath path = pipeline.validateWirePath("/files/a%20b").orElseThrow();
     * // route on path.decoded(), forward path.wire()
     * </pre>
     *
     * @param config The security configuration to use
     * @param eventCounter The counter for tracking security events
     * @return The URL path validation pipeline
     * @throws NullPointerException if config or eventCounter is null
     * @since 3.4
     */
    public static URLPathValidationPipeline createCanonicalUrlPathPipeline(
            SecurityConfiguration config, SecurityEventCounter eventCounter) {
        return new URLPathValidationPipeline(config, eventCounter);
    }

    /**
     * Creates a URL parameter validation pipeline for validating query parameter values.
     *
     * <p>This pipeline validates URL parameter values for HTTP-layer security threats including:</p>
     * <ul>
     *   <li>Values starting with a protocol handler scheme such as {@code javascript:}
     *       (gated on {@code failOnSuspiciousPatterns})</li>
     *   <li>Path traversal attempts</li>
     *   <li>Invalid URL encoding</li>
     *   <li>Parameter-based attacks</li>
     *   <li>Character encoding attacks</li>
     * </ul>
     *
     * @param config The security configuration to use
     * @param eventCounter The event counter for tracking security violations
     * @return A configured URL parameter validation pipeline
     * @throws NullPointerException if config or eventCounter is null
     */
    public static HttpSecurityValidator createUrlParameterPipeline(
            SecurityConfiguration config, SecurityEventCounter eventCounter) {
        return new URLParameterValidationPipeline(config, eventCounter);
    }

    /**
     * Creates a URL parameter name validation pipeline.
     *
     * <p>This pipeline validates URL parameter names (query string keys) for:</p>
     * <ul>
     *   <li>Invalid characters in parameter names</li>
     *   <li>Parameter name length limits</li>
     *   <li>Encoding and normalization issues</li>
     *   <li>Injection attempts</li>
     * </ul>
     *
     * <p>Parameter names are validated with genuine name-only rules via a
     * {@link URLParameterNameValidationPipeline} (typed {@link ValidationType#PARAMETER_NAME}),
     * <strong>not</strong> the parameter-value pipeline. In particular, decoded CR/LF and
     * decoded parameter delimiters ({@code = &amp; ; space}) are rejected for names, and the
     * stricter {@code maxParameterNameLength} limit applies.</p>
     *
     * @param config The security configuration to use
     * @param eventCounter The event counter for tracking security violations
     * @return A configured URL parameter name validation pipeline
     * @throws NullPointerException if config or eventCounter is null
     */
    public static HttpSecurityValidator createParameterNamePipeline(
            SecurityConfiguration config, SecurityEventCounter eventCounter) {
        return new URLParameterNameValidationPipeline(config, eventCounter);
    }

    /**
     * Creates an HTTP header name validation pipeline.
     *
     * <p>This pipeline validates HTTP header names according to RFC 7230 specifications
     * and checks for:</p>
     * <ul>
     *   <li>Invalid header name characters</li>
     *   <li>Header injection attempts</li>
     *   <li>CRLF injection patterns</li>
     *   <li>Header names rejected by the configured {@code allowedHeaderNames} /
     *       {@code blockedHeaderNames} lists, which compare the folded name: {@code _} and
     *       {@code -} are one character</li>
     * </ul>
     *
     * @param config The security configuration to use
     * @param eventCounter The event counter for tracking security violations
     * @return A configured HTTP header name validation pipeline
     * @throws NullPointerException if config or eventCounter is null
     */
    public static HttpSecurityValidator createHeaderNamePipeline(
            SecurityConfiguration config, SecurityEventCounter eventCounter) {
        return new HTTPHeaderValidationPipeline(config, eventCounter, ValidationType.HEADER_NAME);
    }

    /**
     * Creates an HTTP header value validation pipeline.
     *
     * <p>This pipeline validates HTTP header values according to RFC 7230 specifications
     * and checks for:</p>
     * <ul>
     *   <li>Invalid header value characters</li>
     *   <li>Header injection attempts</li>
     *   <li>CRLF injection patterns</li>
     *   <li>Header values exceeding the configured {@code maxHeaderValueLength} limit</li>
     *   <li>Header values that start with a script scheme, {@code javascript:} or
     *       {@code vbscript:} (gated on {@code failOnSuspiciousPatterns})</li>
     * </ul>
     *
     * @param config The security configuration to use
     * @param eventCounter The event counter for tracking security violations
     * @return A configured HTTP header value validation pipeline
     * @throws NullPointerException if config or eventCounter is null
     */
    public static HttpSecurityValidator createHeaderValuePipeline(
            SecurityConfiguration config, SecurityEventCounter eventCounter) {
        return new HTTPHeaderValidationPipeline(config, eventCounter, ValidationType.HEADER_VALUE);
    }


    /**
     * Creates a content-type validation pipeline that enforces the configured content-type
     * allow/block lists ({@code allowedContentTypes} / {@code blockedContentTypes}).
     *
     * <p>Content types are single values checkable against a set; this pipeline applies the
     * block-list (precedence) then the allow-list (empty = allow-all). Because a content type
     * travels as a header value, the pipeline reports {@link ValidationType#HEADER_VALUE}.</p>
     *
     * @param config The security configuration to use
     * @param eventCounter The event counter for tracking security violations
     * @return A configured content-type validation pipeline
     * @throws NullPointerException if config or eventCounter is null
     */
    public static HttpSecurityValidator createContentTypePipeline(
            SecurityConfiguration config, SecurityEventCounter eventCounter) {
        return new ContentTypeValidationPipeline(config, eventCounter);
    }

    /**
     * Generic factory method that creates the appropriate validation pipeline
     * based on the specified validation type.
     *
     * <p>This method provides a unified interface for creating any type of validation
     * pipeline. It's particularly useful when the pipeline type is determined at runtime.</p>
     *
     * <h3>Supported Validation Types</h3>
     * <ul>
     *   <li><strong>URL_PATH</strong> - Creates URLPathValidationPipeline</li>
     *   <li><strong>PARAMETER_NAME</strong> - Creates URLParameterNameValidationPipeline</li>
     *   <li><strong>PARAMETER_VALUE</strong> - Creates URLParameterValidationPipeline</li>
     *   <li><strong>HEADER_NAME</strong> - Creates HTTPHeaderValidationPipeline for names</li>
     *   <li><strong>HEADER_VALUE</strong> - Creates HTTPHeaderValidationPipeline for values</li>
     * </ul>
     *
     * <h3>Rejected Validation Types</h3>
     * <p>The remaining {@link ValidationType} constants have no pipeline and are rejected with
     * {@link IllegalArgumentException}. They are listed here because a silent omission would read
     * as an oversight; both refusals are deliberate and permanent:</p>
     * <ul>
     *   <li><strong>COOKIE_NAME, COOKIE_VALUE</strong> - cookie validation is deliberately not
     *       offered as a pipeline. Name, value and attributes have to be judged together against
     *       the RFC 6265bis prefix rules, so cookies are validated by calling
     *       {@link de.cuioss.http.security.validation.CookiePrefixValidationStage#validateCookie(de.cuioss.http.security.data.Cookie)}
     *       on a {@link de.cuioss.http.security.data.Cookie} instead</li>
     *   <li><strong>BODY</strong> - HTTP body content validation was removed from this library and
     *       belongs to the application layer</li>
     * </ul>
     *
     * @param validationType The type of validation pipeline to create
     * @param config The security configuration to use
     * @param eventCounter The event counter for tracking security violations
     * @return A configured validation pipeline of the appropriate type
     * @throws NullPointerException if any parameter is null
     * @throws IllegalArgumentException if validationType is not supported or invalid
     */
    public static HttpSecurityValidator createPipeline(
            ValidationType validationType, SecurityConfiguration config, SecurityEventCounter eventCounter) {

        Objects.requireNonNull(validationType, "ValidationType must not be null");
        Objects.requireNonNull(config, "Config must not be null");
        Objects.requireNonNull(eventCounter, "EventCounter must not be null");

        return switch (validationType) {
            case URL_PATH -> createUrlPathPipeline(config, eventCounter);
            case PARAMETER_VALUE -> createUrlParameterPipeline(config, eventCounter);
            case HEADER_NAME -> createHeaderNamePipeline(config, eventCounter);
            case HEADER_VALUE -> createHeaderValuePipeline(config, eventCounter);
            case PARAMETER_NAME -> createParameterNamePipeline(config, eventCounter);
            case BODY -> throw new IllegalArgumentException(
                    "BODY validation pipeline has been removed. HTTP body content validation should be handled at application layer.");
            case COOKIE_NAME, COOKIE_VALUE -> throw new IllegalArgumentException(
                    """
                            Cookie validation is deliberately not offered as a pipeline. \
                            Cookie name and value are validated together with the RFC 6265bis prefix rules by \
                            CookiePrefixValidationStage.validateCookie(Cookie), which is the supported route. \
                            Supported types: URL_PATH, PARAMETER_NAME, PARAMETER_VALUE, HEADER_NAME, HEADER_VALUE""");
        };
    }

    /**
     * Creates multiple validation pipelines for common HTTP component validation scenarios.
     *
     * <p>This convenience method creates a set of commonly used pipelines with shared
     * configuration and monitoring. This is useful for applications that need to validate
     * multiple types of HTTP components.</p>
     *
     * @param config The security configuration to use for all pipelines
     * @param eventCounter The event counter for tracking security violations across all pipelines
     * @return A {@link PipelineSet} containing commonly used validation pipelines
     * @throws NullPointerException if config or eventCounter is null
     */
    public static PipelineSet createCommonPipelines(SecurityConfiguration config, SecurityEventCounter eventCounter) {
        Objects.requireNonNull(config, "Config must not be null");
        Objects.requireNonNull(eventCounter, "EventCounter must not be null");

        return new PipelineSet(
                createUrlPathPipeline(config, eventCounter),
                createUrlParameterPipeline(config, eventCounter),
                createHeaderNamePipeline(config, eventCounter),
                createHeaderValuePipeline(config, eventCounter)
        );
    }

    /**
     * A record containing commonly used HTTP validation pipelines.
     *
     * <p>This immutable record provides access to all the main pipeline types
     * with consistent configuration and monitoring.</p>
     *
     * @param urlPathPipeline Pipeline for validating URL path components
     * @param urlParameterPipeline Pipeline for validating URL parameter values
     * @param headerNamePipeline Pipeline for validating HTTP header names
     * @param headerValuePipeline Pipeline for validating HTTP header values
     */
    public record PipelineSet(
    HttpSecurityValidator urlPathPipeline,
    HttpSecurityValidator urlParameterPipeline,
    HttpSecurityValidator headerNamePipeline,
    HttpSecurityValidator headerValuePipeline
    ) {
        public PipelineSet {
            Objects.requireNonNull(urlPathPipeline, "urlPathPipeline must not be null");
            Objects.requireNonNull(urlParameterPipeline, "urlParameterPipeline must not be null");
            Objects.requireNonNull(headerNamePipeline, "headerNamePipeline must not be null");
            Objects.requireNonNull(headerValuePipeline, "headerValuePipeline must not be null");
        }
    }
}