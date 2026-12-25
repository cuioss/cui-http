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
/**
 * Configuration management for HTTP security validation.
 *
 * <p>This package provides immutable configuration objects and builders for customizing
 * the behavior of HTTP security validation. All configuration follows secure-by-default
 * principles with OWASP and RFC-based default values.</p>
 *
 * <h3>Configuration Components</h3>
 * <ul>
 *   <li>{@link de.cuioss.http.security.config.SecurityConfiguration} - Main immutable configuration record</li>
 *   <li>{@link de.cuioss.http.security.config.SecurityConfigurationBuilder} - Builder for configuration creation</li>
 *   <li>{@link de.cuioss.http.security.config.SecurityDefaults} - Default values and constants</li>
 * </ul>
 *
 * <h3>Configuration Categories</h3>
 * <ul>
 *   <li><strong>Length and Count Limits</strong> - Maximum input lengths per component type, the
 *       maximum body size, and the parameter, header and cookie counts</li>
 *   <li><strong>Feature Toggles</strong> - Boolean switches such as {@code allowNullBytes},
 *       {@code allowExtendedAscii}, {@code normalizeUnicode}, {@code failOnSuspiciousPatterns},
 *       the two line-break policies ({@code allowLineBreaksInParameterValues},
 *       {@code allowEncodedLineBreaksInHeadersAndCookies}), the encoded-path-separator policy
 *       ({@code allowEncodedPathSeparators}), the path-parameter policy
 *       ({@code allowPathParameters}) and the cookie requirements</li>
 *   <li><strong>Literal Block Lists</strong> - {@code blockedPathPatterns} and
 *       {@code blockedParameterNames}, matched as literal strings rather than as patterns</li>
 *   <li><strong>Allow/Block Lists</strong> - {@code allowedHeaderNames} / {@code blockedHeaderNames}
 *       and {@code allowedContentTypes} / {@code blockedContentTypes}</li>
 * </ul>
 * <p>The character sets each validation type accepts and the attack patterns the pattern stage
 * detects are fixed by the library; they are not configuration.</p>
 *
 * <h3>Usage Example</h3>
 * <pre><code>
 * // Use secure defaults
 * SecurityConfiguration defaultConfig = SecurityConfiguration.defaults();
 *
 * // Custom configuration
 * SecurityConfiguration customConfig = SecurityConfiguration.builder()
 *     .maxPathLength(2048)
 *     .maxParameterValueLength(8192)
 *     .allowDoubleEncoding(false)
 *     .normalizeUnicode(true)
 *     .failOnSuspiciousPatterns(true)
 *     .build();
 *
 * // Configuration is immutable after creation; read values through the record accessors
 * int maxPathLength = customConfig.maxPathLength(); // 2048
 * </code></pre>
 *
 * <h3>Secure Defaults</h3>
 * <p>{@link de.cuioss.http.security.config.SecurityConfiguration#defaults()} is a balanced
 * baseline rather than a maximum-strictness profile. What it actually enables:</p>
 * <ul>
 *   <li>Conservative length and count limits to prevent DoS attacks (path 4096, parameter
 *       name/value 128/2048, header name/value 128/2048, cookie name/value 128/2048, body 5 MB)</li>
 *   <li>Null bytes, control characters and double encoding are rejected</li>
 *   <li>A line terminator is rejected in a URL path and in a header or cookie, including the
 *       percent-encoded {@code %0d} / {@code %0a} in a header or cookie; a CR or LF in a parameter
 *       value is accepted as form data. {@code strict()} rejects that too, and only
 *       {@code lenient()} accepts the percent-encoded form in a header or cookie</li>
 *   <li>{@code allowExtendedAscii} is {@code false} - characters 128-255 are rejected, and for
 *       {@code HEADER_VALUE} and {@code BODY} the same flag also rejects all Unicode above 255,
 *       so those two types are ASCII-only until the integrator opts in</li>
 *   <li>Unicode normalization is on, and comparisons are case-insensitive - which broadens,
 *       not narrows, attack-pattern matching</li>
 * </ul>
 * <p>What it deliberately leaves off, so it must be opted into when required:</p>
 * <ul>
 *   <li>{@code failOnSuspiciousPatterns} is {@code false} - a path, parameter value or header
 *       value starting with a protocol handler scheme such as {@code javascript:} is allowed
 *       through silently</li>
 *   <li>{@code requireSecureCookies} and {@code requireHttpOnlyCookies} are {@code false}</li>
 *   <li>The header-name and content-type allow/block lists are empty, which means
 *       allow-all / block-none - and so are {@code blockedPathPatterns} and
 *       {@code blockedParameterNames}, the two application-layer content block-lists that
 *       {@link de.cuioss.http.security.config.SecurityConfiguration#paranoid()} seeds</li>
 * </ul>
 *
 * <h3>Package Nullability</h3>
 * <p>This package follows strict nullability conventions using JSpecify annotations:</p>
 * <ul>
 *   <li>All parameters and return values are non-null by default</li>
 *   <li>Nullable parameters and return values are explicitly annotated with {@code @Nullable}</li>
 * </ul>
 *
 * @since 1.0
 * @see de.cuioss.http.security.pipeline.PipelineFactory
 * @see de.cuioss.http.security.validation
 */
@NullMarked
package de.cuioss.http.security.config;

import org.jspecify.annotations.NullMarked;