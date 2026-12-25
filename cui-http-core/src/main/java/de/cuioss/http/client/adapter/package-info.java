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
 * Async-first HTTP adapter API for composable, type-safe HTTP operations.
 *
 * <h2>Architecture Overview</h2>
 *
 * <p>This package provides a modern, composable HTTP client architecture with three core components:
 *
 * <ul>
 *   <li><b>{@link de.cuioss.http.client.adapter.HttpAdapter HttpAdapter}</b> - Method-specific interface (get(), post(), put(), etc.)</li>
 *   <li><b>{@link de.cuioss.http.client.adapter.ETagAwareHttpAdapter ETagAwareHttpAdapter}</b> - Implementation with ETag caching for bandwidth optimization</li>
 *   <li><b>{@link de.cuioss.http.client.adapter.ResilientHttpAdapter ResilientHttpAdapter}</b> - Retry decorator with exponential backoff for transient failures</li>
 * </ul>
 *
 * <h2>Async-First Design Philosophy</h2>
 *
 * <p>All methods return {@code CompletableFuture<HttpResult<T>>} for non-blocking operation:
 *
 * <ul>
 *   <li><b>Primary methods</b> ({@code get()}, {@code post()}, etc.) - Async by default, return CompletableFuture</li>
 *   <li><b>Convenience methods</b> ({@code getBlocking()}, {@code postBlocking()}, etc.) - Blocking variants with suffix</li>
 * </ul>
 *
 * <p><b>Rationale:</b> Modern HTTP clients are inherently async. Most use cases benefit from non-blocking
 * operation (reduced thread blocking, better scalability, improved resource utilization). The naming convention
 * guides developers toward best practices - async-first with explicit opt-in for blocking.
 *
 * <h2>Quick Start Examples</h2>
 *
 * <h3>Example 1: Simple GET with ETag Caching (Async)</h3>
 * <pre>{@code
 * // Create handler
 * HttpHandler handler = HttpHandler.builder()
 *     .uri("https://api.example.com/users/123")
 *     .build();
 *
 * // Create adapter with ETag caching
 * HttpAdapter<User> adapter = ETagAwareHttpAdapter.<User>builder()
 *     .httpHandler(handler)
 *     .responseConverter(userConverter)
 *     .build();
 *
 * // Async execution (recommended)
 * CompletableFuture<HttpResult<User>> future = adapter.get();
 * future.thenAccept(result -> {
 *     if (result.isSuccess()) {
 *         result.getContent().ifPresent(user ->
 *             System.out.println("User: " + user.getName()));
 *
 *         // Check if served from cache (304 Not Modified)
 *         if (result.getHttpStatus().orElse(0) == 304) {
 *             System.out.println("Cached (304 Not Modified)");
 *         }
 *     }
 * });
 * }</pre>
 *
 * <h3>Example 2: POST with Request Body (Blocking)</h3>
 * <pre>{@code
 * HttpAdapter<User> adapter = ETagAwareHttpAdapter.<User>builder()
 *     .httpHandler(handler)
 *     .responseConverter(userConverter)
 *     .requestConverter(userConverter)  // For serializing request body
 *     .build();
 *
 * User newUser = new User("John Doe", "john@example.com");
 *
 * // Blocking convenience method for simple cases
 * HttpResult<User> result = adapter.postBlocking(newUser);
 * if (result.isSuccess()) {
 *     System.out.println("Created: " + result.getContent().orElseThrow().getName());
 * }
 * }</pre>
 *
 * <h3>Example 3: Retry with Exponential Backoff</h3>
 * <pre>{@code
 * // Base adapter with ETag caching
 * HttpAdapter<User> base = ETagAwareHttpAdapter.<User>builder()
 *     .httpHandler(handler)
 *     .responseConverter(userConverter)
 *     .build();
 *
 * // Wrap with retry for transient failures
 * HttpAdapter<User> resilient = ResilientHttpAdapter.wrap(base);
 *
 * // Automatically retries network/server errors (5xx)
 * HttpResult<User> result = resilient.getBlocking();
 * }</pre>
 *
 * <h3>Example 4: DELETE Operation (Status Code Only)</h3>
 * <pre>{@code
 * // Use built-in Void converter for status-code-only operations
 * HttpAdapter<Void> adapter = ETagAwareHttpAdapter.statusCodeOnly(handler);
 *
 * HttpResult<Void> result = adapter.deleteBlocking();
 * if (result.isSuccess()) {
 *     System.out.println("Deleted successfully");
 * }
 * }</pre>
 *
 * <h3>Example 5: Keeping the Credential Out of the Cache Key Text</h3>
 * <pre>{@code
 * // Exclude the Authorization header from the verbatim header section of the key
 * HttpAdapter<User> adapter = ETagAwareHttpAdapter.<User>builder()
 *     .httpHandler(handler)
 *     .responseConverter(userConverter)
 *     .cacheKeyHeaderFilter(CacheKeyHeaderFilter.excluding("Authorization"))
 *     .build();
 *
 * Map<String, String> headers1 = Map.of("Authorization", "Bearer old-token");
 * HttpResult<User> result1 = adapter.get(headers1).join();
 *
 * // A different credential is a different principal and resolves to its own entry:
 * // the filter governs the key text, never the isolation between principals
 * Map<String, String> headers2 = Map.of("Authorization", "Bearer new-token");
 * HttpResult<User> result2 = adapter.get(headers2).join();  // 200, not a cache hit
 * }</pre>
 *
 * <h2>ETag Caching Behavior</h2>
 *
 * <p><b>What is cached:</b>
 * <ul>
 *   <li>GET responses with 200 status AND ETag header</li>
 *   <li>Cache entries include content, ETag, and timestamp</li>
 * </ul>
 *
 * <p><b>What is NOT cached:</b>
 * <ul>
 *   <li>POST/PUT/DELETE/PATCH responses (never cached)</li>
 *   <li>HEAD/OPTIONS responses (never cached)</li>
 *   <li>Responses without ETag header</li>
 *   <li>Non-200 status codes</li>
 * </ul>
 *
 * <p><b>Cache key composition:</b> By default, cache key = URI + sorted headers + an unconditional
 * principal binding derived from the request's credential-bearing headers. The binding is applied
 * whatever filter is configured, so entries are always scoped to the credential that produced them;
 * only the digest of a credential ever reaches the key, never the credential itself. Use
 * {@link de.cuioss.http.client.adapter.CacheKeyHeaderFilter CacheKeyHeaderFilter} to customize the
 * header section:
 * <ul>
 *   <li>{@code CacheKeyHeaderFilter.ALL} - Include all headers (default)</li>
 *   <li>{@code CacheKeyHeaderFilter.NONE} - URI only; headers that vary the representation collapse onto one entry</li>
 *   <li>{@code CacheKeyHeaderFilter.excluding("Authorization")} - Keep named headers out of the key text</li>
 * </ul>
 *
 * <p><b>Cache entry lifetime:</b> entries expire on a configurable TTL (default five minutes, see
 * {@code ETagAwareHttpAdapter.Builder#cacheEntryTtl}) in addition to the size-triggered eviction. An
 * expired entry is treated as absent — neither served nor offered as a validator.
 *
 * <h2>Retry Behavior</h2>
 *
 * <p>{@link de.cuioss.http.client.adapter.ResilientHttpAdapter ResilientHttpAdapter} retries:
 * <ul>
 *   <li><b>NETWORK_ERROR</b> - IOException, connection failures, timeouts</li>
 *   <li><b>SERVER_ERROR</b> - HTTP 5xx status codes (server issues)</li>
 * </ul>
 *
 * <p>Does NOT retry:
 * <ul>
 *   <li><b>CLIENT_ERROR</b> - HTTP 4xx (bad request, validation failures)</li>
 *   <li><b>INVALID_CONTENT</b> - Parsing failures (malformed JSON/XML)</li>
 *   <li><b>CONFIGURATION_ERROR</b> - SSL issues, invalid configuration</li>
 * </ul>
 *
 * <p><b>Idempotency safety:</b> By default, only idempotent methods (GET, PUT, DELETE, HEAD, OPTIONS)
 * are retried. POST and PATCH are NOT retried unless {@code idempotentOnly=false} (requires idempotency keys).
 *
 * <h2>Composition Pattern</h2>
 *
 * <p>Adapters compose using the decorator pattern:
 * <pre>{@code
 * HttpAdapter<User> client = ResilientHttpAdapter.wrap(
 *     ETagAwareHttpAdapter.<User>builder()
 *         .httpHandler(handler)
 *         .responseConverter(userConverter)
 *         .build()
 * );
 *
 * // Benefits from both:
 * // - ETag caching reduces bandwidth (304 Not Modified)
 * // - Retry handles transient failures (network errors, 5xx)
 * // - 304 responses are NOT retried (Success category)
 * }</pre>
 *
 * <h2>Thread Safety</h2>
 *
 * <p>All classes in this package are thread-safe for shared use:
 * <ul>
 *   <li><b>Builders:</b> NOT thread-safe (build once per adapter)</li>
 *   <li><b>Built adapters:</b> Immutable, safe for concurrent use</li>
 *   <li><b>HttpClient:</b> Created once in constructor, reused for all requests</li>
 *   <li><b>Cache:</b> ConcurrentHashMap with thread-safe eviction</li>
 * </ul>
 *
 * <h2>Error Handling</h2>
 *
 * <p>All methods return {@code HttpResult<T>} (sealed interface with Success/Failure):
 * <pre>{@code
 * HttpResult<User> result = adapter.getBlocking();
 *
 * // Pattern matching (Java 17+)
 * switch (result) {
 *     case HttpResult.Success<User>(var user, var etag, var status) -> {
 *         System.out.println("User: " + user);
 *     }
 *     case HttpResult.Failure<User> failure -> {
 *         System.err.println("Error: " + failure.errorMessage());
 *
 *         // Check if retryable
 *         if (failure.isRetryable()) {
 *             scheduleRetry();
 *         }
 *     }
 * }
 * }</pre>
 *
 * <h2>Security Integration</h2>
 *
 * <p>Adapters integrate with existing HTTP security validation pipelines. <b>IMPORTANT:</b> Validation happens
 * BEFORE passing data to the adapter, not inside the adapter itself. This follows the fail-secure principle.
 *
 * <h3>URL Handling (No Automatic Security Validation)</h3>
 *
 * <p>{@link de.cuioss.http.client.handler.HttpHandler HttpHandler} validates only URI <em>syntax</em>,
 * the scheme (HTTPS is required unless {@code allowInsecureHttp(true)} is set), and timeout values at
 * build time. It does <strong>not</strong> run the {@code de.cuioss.http.security} pipelines and never
 * throws {@code UrlSecurityException}. If a URL originates from untrusted input, validate it with the
 * appropriate {@code de.cuioss.http.security} pipeline <em>before</em> constructing the handler.
 *
 * <pre>{@code
 * // Syntax/scheme/timeout checks only - no attack-pattern validation here
 * HttpHandler handler = HttpHandler.builder()
 *     .uri("https://api.example.com/users")
 *     .build();
 * }</pre>
 *
 * <h3>Redirect Behavior (Validated Following)</h3>
 *
 * <p>Every request issued through this package's adapters goes out via
 * {@link de.cuioss.http.client.handler.HttpHandler#sendAsync HttpHandler.sendAsync} and is therefore
 * <strong>redirect-validated</strong>: {@code 301}, {@code 302}, {@code 303}, {@code 307} and
 * {@code 308} carrying a usable {@code Location} are followed, and every candidate hop is checked
 * against the handler's {@link de.cuioss.http.client.handler.RedirectPolicy RedirectPolicy} before the
 * next request is issued. The default is same-origin only, with an opt-in host allowlist; an
 * {@code https} to {@code http} hop is always refused; the chain is bounded; and
 * {@code Authorization} / {@code Cookie} are stripped across an origin boundary unless the policy's
 * credential-forwarding strategy explicitly opts in. The underlying JDK client stays on
 * {@code HttpClient.Redirect.NEVER} throughout — the follow loop is cui-http's, not the JDK's.
 *
 * <p>{@link de.cuioss.http.client.adapter.ResilientHttpAdapter ResilientHttpAdapter} inherits this by
 * delegation: it wraps another adapter and adds retry, so it follows exactly the hops its delegate's
 * handler permits, with no redirect logic of its own.
 *
 * <p>A <em>refused</em> hop surfaces as a non-retryable failure: the
 * {@code RedirectNotAllowedException} the policy raises classifies as
 * {@code HttpErrorCategory.CONFIGURATION_ERROR}, so no retry is attempted. A 3xx that reaches the
 * adapter unfollowed — an unfollowable status such as {@code 300} or {@code 305}, or a response with
 * no usable {@code Location} — is classified as a non-retryable {@code INVALID_CONTENT} failure: it is
 * not the representation the request asked for, and retrying would reproduce the same redirect.
 *
 * <p><b>Why a policy rather than a security pipeline:</b> the {@code de.cuioss.http.security}
 * pipelines are deliberately <em>not</em> consulted for a redirect target. They answer an inbound
 * path/pattern question — is this path, parameter or header carrying an attack pattern? — whereas the
 * redirect threat is an outbound <em>egress host-policy</em> question: is this host an acceptable next
 * hop for a request the caller aimed somewhere else? {@code RedirectPolicy} answers that question
 * directly, with a small set of ordered origin rules and no pattern matching.
 *
 * <h3>Header Validation (Manual, Before Request)</h3>
 *
 * <p>Custom headers must be validated BEFORE passing to the adapter using {@code HTTPHeaderValidationPipeline}.
 * This prevents header injection attacks, CRLF injection, and HTTP request smuggling.
 *
 * <pre>{@code
 * import de.cuioss.http.security.config.SecurityConfiguration;
 * import de.cuioss.http.security.core.ValidationType;
 * import de.cuioss.http.security.exceptions.UrlSecurityException;
 * import de.cuioss.http.security.monitoring.SecurityEventCounter;
 * import de.cuioss.http.security.pipeline.HTTPHeaderValidationPipeline;
 *
 * SecurityConfiguration config = SecurityConfiguration.defaults();
 * SecurityEventCounter counter = new SecurityEventCounter();
 * HTTPHeaderValidationPipeline headerNameValidator =
 *     new HTTPHeaderValidationPipeline(config, counter, ValidationType.HEADER_NAME);
 * HTTPHeaderValidationPipeline headerValueValidator =
 *     new HTTPHeaderValidationPipeline(config, counter, ValidationType.HEADER_VALUE);
 *
 * Map<String, String> headers = new HashMap<>();
 * headers.put("Authorization", "Bearer " + token);
 * headers.put("X-Custom-Header", userProvidedValue);
 *
 * try {
 *     // validate() throws UrlSecurityException on a violation; it returns
 *     // Optional.empty() only for a null input, never to signal a rejection
 *     for (Map.Entry<String, String> entry : headers.entrySet()) {
 *         headerNameValidator.validate(entry.getKey());
 *         headerValueValidator.validate(entry.getValue());
 *     }
 *
 *     // Safe to use with adapter
 *     HttpResult<User> result = adapter.get(headers).join();
 * } catch (UrlSecurityException e) {
 *     // Reject the request: e.getFailureType() names the detected violation
 * }
 * }</pre>
 *
 * <p><b>Headers to validate:</b> Authorization, X-Request-ID, X-Correlation-ID, any custom headers from user input.
 * <br><b>Headers NOT to validate:</b> Content-Type (set by converter), If-None-Match (set by adapter), User-Agent (set by HttpClient).
 *
 * <h3>Request Body Validation (Manual, Before Request)</h3>
 *
 * <p>The user-supplied values that go into a POST/PUT/PATCH request body must be validated BEFORE
 * sending, each one individually with {@code URLParameterValidationPipeline}. Validate the values,
 * not the serialized document: JSON or XML syntax is not an attack, but the parameter-value rules
 * would reject it.
 * This rejects path traversal, encoding attacks (double encoding, malformed UTF-8), null bytes,
 * disallowed control and invisible Unicode characters, and - when {@code failOnSuspiciousPatterns}
 * is enabled - values that start with a protocol handler such as {@code javascript:}. It does not
 * detect SQL injection or XSS as such: escaping for the SQL, HTML or JavaScript sink stays the
 * application's responsibility.
 *
 * <p>Use the pipeline as a verdict only. It applies query-parameter (form) semantics, so the value
 * it returns is the form-decoded form of the input: {@code +} becomes a space and {@code %XX}
 * sequences are decoded. A plus-addressed email such as {@code a+b@example.org} would come back as
 * {@code "a b@example.org"}, so build the body from the original, unmodified input values.
 * The character check runs on the raw input against the RFC 3986 query-character set, so a value
 * containing characters outside it - for example a space, as in {@code "John Doe"} - is rejected;
 * this pipeline fits values that are valid as query-string text, not arbitrary free text.
 *
 * <pre>{@code
 * import de.cuioss.http.security.config.SecurityConfiguration;
 * import de.cuioss.http.security.exceptions.UrlSecurityException;
 * import de.cuioss.http.security.monitoring.SecurityEventCounter;
 * import de.cuioss.http.security.pipeline.URLParameterValidationPipeline;
 *
 * URLParameterValidationPipeline valueValidator = new URLParameterValidationPipeline(
 *     SecurityConfiguration.defaults(), new SecurityEventCounter());
 *
 * try {
 *     // Each value is validated on its own; a violation throws, and orElseThrow() also
 *     // rejects a null input (Optional.empty()). The returned value is form-decoded
 *     // ('+' becomes a space, %XX is decoded), so it is discarded, not used as the body value
 *     valueValidator.validate(userProvidedName).orElseThrow();
 *     valueValidator.validate(userProvidedEmail).orElseThrow();
 *
 *     // Build the body from the ORIGINAL input values; the adapter's request converter serializes it
 *     User newUser = new User(userProvidedName, userProvidedEmail);
 *     CompletableFuture<HttpResult<User>> result = adapter.post(newUser);
 * } catch (UrlSecurityException e) {
 *     // Reject the request: e.getFailureType() names the detected violation
 * }
 * }</pre>
 *
 * <h3>Response Body Handling (in Converter)</h3>
 *
 * <p>The adapter does <strong>not</strong> inspect or validate the response {@code Content-Type}
 * header. Response handling happens in the converter's {@code convert()} method: if it cannot parse
 * the body it returns {@code Optional.empty()}, which the adapter maps to
 * {@code HttpErrorCategory.INVALID_CONTENT}. Any content-type checking must be implemented inside
 * {@code convert()}.
 *
 * <pre>{@code
 * public class UserConverter extends StringContentConverter<User> {
 *     @Override
 *     protected Optional<User> convertString(String rawContent) {
 *         try {
 *             return Optional.ofNullable(parseJson(rawContent));
 *         } catch (IllegalArgumentException e) {  // whatever your JSON library throws
 *             // Parsing failure → returns Optional.empty()
 *             // Adapter converts to INVALID_CONTENT error
 *             return Optional.empty();
 *         }
 *     }
 *
 *     @Override
 *     public ContentType contentType() {
 *         return ContentType.APPLICATION_JSON;  // Expected type
 *     }
 * }
 * }</pre>
 *
 * <h3>Example: ValidatingHttpAdapter Decorator Pattern</h3>
 *
 * <p>For automatic validation, wrap the adapter with a validating decorator:
 *
 * <pre>{@code
 * import de.cuioss.http.client.adapter.HttpAdapter;
 * import de.cuioss.http.security.config.SecurityConfiguration;
 * import de.cuioss.http.security.core.ValidationType;
 * import de.cuioss.http.security.monitoring.SecurityEventCounter;
 * import de.cuioss.http.security.pipeline.HTTPHeaderValidationPipeline;
 *
 * public class ValidatingHttpAdapter<T> implements HttpAdapter<T> {
 *     private final HttpAdapter<T> delegate;
 *     private final HTTPHeaderValidationPipeline headerNameValidator;
 *     private final HTTPHeaderValidationPipeline headerValueValidator;
 *
 *     public ValidatingHttpAdapter(HttpAdapter<T> delegate, SecurityConfiguration config,
 *             SecurityEventCounter counter) {
 *         this.delegate = delegate;
 *         this.headerNameValidator = new HTTPHeaderValidationPipeline(config, counter, ValidationType.HEADER_NAME);
 *         this.headerValueValidator = new HTTPHeaderValidationPipeline(config, counter, ValidationType.HEADER_VALUE);
 *     }
 *
 *     @Override
 *     public CompletableFuture<HttpResult<T>> get(Map<String, String> headers) {
 *         // Validate headers before delegating
 *         validateHeaders(headers);
 *         return delegate.get(headers);
 *     }
 *
 *     @Override
 *     public CompletableFuture<HttpResult<T>> post(@Nullable T body, Map<String, String> headers) {
 *         // Validate headers before delegating; the user-supplied values inside the body
 *         // are validated individually before the body is built, see above
 *         validateHeaders(headers);
 *         return delegate.post(body, headers);
 *     }
 *
 *     // validate() throws UrlSecurityException on a violation, so an invalid header stops
 *     // the request before it reaches the delegate; Optional.empty() only means a null input
 *     private void validateHeaders(Map<String, String> headers) {
 *         for (Map.Entry<String, String> entry : headers.entrySet()) {
 *             headerNameValidator.validate(entry.getKey());
 *             headerValueValidator.validate(entry.getValue());
 *         }
 *     }
 *     // ... other methods
 * }
 *
 * // Usage
 * HttpAdapter<User> base = ETagAwareHttpAdapter.<User>builder()
 *     .httpHandler(handler)
 *     .responseConverter(userConverter)
 *     .build();
 *
 * HttpAdapter<User> validating = new ValidatingHttpAdapter<>(base,
 *     SecurityConfiguration.defaults(), new SecurityEventCounter());
 * HttpAdapter<User> resilient = ResilientHttpAdapter.wrap(validating);
 *
 * // Now all requests automatically validated
 * HttpResult<User> result = resilient.get(headers).join();
 * }</pre>
 *
 * <h3>Security Best Practices</h3>
 *
 * <ul>
 *   <li><b>Always use HTTPS:</b> HTTPS is required by default (fail-secure); only set {@code allowInsecureHttp(true)} for trusted, non-production endpoints</li>
 *   <li><b>Validate ALL user input:</b> Headers, body content, URL parameters - never trust user input</li>
 *   <li><b>Configure timeouts and name a deadline:</b> Set {@code connectionTimeoutSeconds} and {@code readTimeoutSeconds}, and bound
 *       a call that must not wait without end with a deadline ({@code getBlocking(Duration)},
 *       {@code HttpAdapter.withDeadline(...)}): up to Java 25 the read timeout does not cover a response body that stalls</li>
 *   <li><b>Disable ETag caching for sensitive data:</b> Use {@code etagCachingEnabled(false)} for PII, credentials, financial data</li>
 *   <li><b>Limit request body size:</b> Check content length before sending to prevent memory exhaustion</li>
 *   <li><b>Use reasonable retry limits:</b> Max 3-5 attempts to prevent retry amplification attacks</li>
 *   <li><b>Sanitize logs:</b> Redact Authorization headers, API keys, PII from debug logs</li>
 *   <li><b>Don't retry authentication failures:</b> 4xx errors indicate client problems, not transient failures</li>
 * </ul>
 *
 * <h3>Security Checklist</h3>
 *
 * <p>Before deploying to production, verify:
 * <ul>
 *   <li>All user-supplied values that go into a request body validated individually with {@code URLParameterValidationPipeline}</li>
 *   <li>All custom headers validated with {@code HTTPHeaderValidationPipeline}</li>
 *   <li>HTTPS enabled with certificate verification (avoid {@code allowInsecureHttp(true)} in production)</li>
 *   <li>Connection and read timeouts configured</li>
 *   <li>Request size limits enforced (e.g., max 10 MB)</li>
 *   <li>ETag caching disabled for sensitive endpoints ({@code etagCachingEnabled(false)})</li>
 *   <li>Retry strategy configured (max 3-5 attempts, exponential backoff, jitter)</li>
 *   <li>Logging sanitized (no PII, credentials, or sensitive data in logs)</li>
 * </ul>
 *
 * @see de.cuioss.http.client.adapter.HttpAdapter
 * @see de.cuioss.http.client.adapter.ETagAwareHttpAdapter
 * @see de.cuioss.http.client.adapter.ResilientHttpAdapter
 * @see de.cuioss.http.client.adapter.CacheKeyHeaderFilter
 * @see de.cuioss.http.client.adapter.RetryConfig
 * @since 1.0
 */
@NullMarked
package de.cuioss.http.client.adapter;

import org.jspecify.annotations.NullMarked;
