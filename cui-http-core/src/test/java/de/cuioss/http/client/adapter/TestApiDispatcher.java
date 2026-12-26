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
package de.cuioss.http.client.adapter;

import de.cuioss.test.mockwebserver.dispatcher.HttpMethodMapper;
import de.cuioss.test.mockwebserver.dispatcher.ModuleDispatcherElement;
import lombok.Getter;
import lombok.Setter;
import mockwebserver3.MockResponse;
import mockwebserver3.RecordedRequest;
import okhttp3.Headers;
import org.jspecify.annotations.NonNull;

import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Test dispatcher for HTTP adapter integration tests.
 * Registers GET, POST, PUT, DELETE and HEAD — the methods
 * {@link de.cuioss.test.mockwebserver.dispatcher.HttpMethodMapper} exposes.
 * <p>
 * Features:
 * <ul>
 *   <li>Configurable status codes and response content</li>
 *   <li>ETag support for caching scenarios</li>
 *   <li>Request tracking (body, headers, call count)</li>
 *   <li>304 Not Modified simulation</li>
 *   <li>Seed-then-304 mode: {@code 200 + ETag} on the first call, {@code 304} thereafter</li>
 * </ul>
 *
 * @author Oliver Wolff
 */
public class TestApiDispatcher implements ModuleDispatcherElement {

    public static final String DEFAULT_BASE_PATH = "/api/data";

    @Getter
    @Setter
    private String basePath = DEFAULT_BASE_PATH;

    @Getter
    @Setter
    private int statusCode = 200;

    @Getter
    @Setter
    private String responseContent = "";

    @Getter
    @Setter
    private String etag = null;

    /** Counted on the threads of the server and read on the thread of the test. */
    private final AtomicInteger callCounter = new AtomicInteger();

    @Setter
    private String lastRequestBody = null;

    @Setter
    private String lastIfNoneMatch = null;

    @Setter
    private String lastAccept = null;

    @Setter
    private String lastContentType = null;

    @Getter
    @Setter
    private boolean successThenErrorMode = false;

    @Getter
    @Setter
    private String successContent = "";

    @Getter
    @Setter
    private String successEtag = null;

    @Getter
    @Setter
    private boolean errorThenSuccessMode = false;

    @Getter
    @Setter
    private String errorSuccessContent = "";

    @Getter
    @Setter
    private String errorSuccessEtag = null;

    @Getter
    @Setter
    private boolean seedThen304Mode = false;

    @Getter
    @Setter
    private String seedContent = "";

    @Getter
    @Setter
    private String seedEtag = null;

    @Override
    public Optional<MockResponse> handleGet(@NonNull RecordedRequest request) {
        return handleRequest(request);
    }

    @Override
    public Optional<MockResponse> handlePost(@NonNull RecordedRequest request) {
        return handleRequestWithBody(request);
    }

    @Override
    public Optional<MockResponse> handlePut(@NonNull RecordedRequest request) {
        return handleRequestWithBody(request);
    }

    /**
     * Common handler for requests with body (POST, PUT).
     * Captures request body before delegating to handleRequest.
     *
     * @param request the recorded request
     * @return optional mock response
     */
    private Optional<MockResponse> handleRequestWithBody(@NonNull RecordedRequest request) {
        lastRequestBody = request.getBody().utf8();
        return handleRequest(request);
    }

    @Override
    public Optional<MockResponse> handleDelete(@NonNull RecordedRequest request) {
        return handleRequest(request);
    }

    @Override
    public Optional<MockResponse> handleHead(@NonNull RecordedRequest request) {
        return handleRequest(request);
    }

    private Optional<MockResponse> handleRequest(RecordedRequest request) {
        int call = callCounter.incrementAndGet();

        // Track If-None-Match and content-negotiation headers
        lastIfNoneMatch = request.getHeaders().get("If-None-Match");
        lastAccept = request.getHeaders().get("Accept");
        lastContentType = request.getHeaders().get("Content-Type");

        // Special mode: first call succeeds, subsequent calls fail
        if (successThenErrorMode) {
            if (call == 1) {
                Headers.Builder headersBuilder = new Headers.Builder()
                        .add("Content-Type", "application/json");
                if (successEtag != null) {
                    headersBuilder.add("ETag", successEtag);
                }
                return Optional.of(new MockResponse(200, headersBuilder.build(), successContent));
            } else {
                return Optional.of(new MockResponse(503, new Headers.Builder()
                        .add("Content-Type", "application/json").build(), ""));
            }
        }

        // Special mode: first call fails, subsequent calls succeed
        if (errorThenSuccessMode) {
            if (call == 1) {
                return Optional.of(new MockResponse(503, new Headers.Builder()
                        .add("Content-Type", "application/json").build(), ""));
            } else {
                Headers.Builder headersBuilder = new Headers.Builder()
                        .add("Content-Type", "application/json");
                if (errorSuccessEtag != null) {
                    headersBuilder.add("ETag", errorSuccessEtag);
                }
                return Optional.of(new MockResponse(200, headersBuilder.build(), errorSuccessContent));
            }
        }

        // Special mode: first call seeds the cache with 200 + ETag, subsequent calls revalidate with 304
        if (seedThen304Mode) {
            Headers.Builder headersBuilder = new Headers.Builder()
                    .add("Content-Type", "application/json");
            if (seedEtag != null) {
                headersBuilder.add("ETag", seedEtag);
            }
            if (call == 1) {
                return Optional.of(new MockResponse(200, headersBuilder.build(), seedContent));
            }
            return Optional.of(new MockResponse(304, headersBuilder.build(), ""));
        }

        // Normal mode: use configured status/content
        Headers.Builder headersBuilder = new Headers.Builder()
                .add("Content-Type", "application/json");

        if (etag != null) {
            headersBuilder.add("ETag", etag);
        }

        return Optional.of(new MockResponse(statusCode, headersBuilder.build(), responseContent));
    }

    @Override
    public String getBaseUrl() {
        return basePath;
    }

    @Override
    public @NonNull Set<HttpMethodMapper> supportedMethods() {
        return Set.of(
                HttpMethodMapper.GET,
                HttpMethodMapper.POST,
                HttpMethodMapper.PUT,
                HttpMethodMapper.DELETE,
                HttpMethodMapper.HEAD
        );
    }

    /**
     * Configure for successful response with ETag.
     */
    public TestApiDispatcher withSuccessAndETag(String content, String etagValue) {
        clearSequenceModes();
        this.statusCode = 200;
        this.responseContent = content;
        this.etag = etagValue;
        return this;
    }

    /**
     * Configure for 304 Not Modified response.
     */
    public TestApiDispatcher with304() {
        clearSequenceModes();
        this.statusCode = 304;
        this.responseContent = "";
        // Keep existing etag
        return this;
    }

    /**
     * Configure for 204 No Content response.
     */
    public TestApiDispatcher withNoContent() {
        return withNoContentAndStatus(204);
    }

    /**
     * Configure for a body-less response under an explicit status code, so protocol-defined
     * no-body statuses other than 204 — notably {@code 205 Reset Content} — are expressible.
     *
     * @param noBodyStatus the status code to answer with
     * @return this dispatcher
     */
    public TestApiDispatcher withNoContentAndStatus(int noBodyStatus) {
        clearSequenceModes();
        this.statusCode = noBodyStatus;
        this.responseContent = "";
        this.etag = null;
        return this;
    }

    /**
     * Configure for server error (5xx).
     */
    public TestApiDispatcher withServerError() {
        clearSequenceModes();
        this.statusCode = 503;
        this.responseContent = "";
        this.etag = null;
        return this;
    }

    /**
     * Configure for client error (4xx).
     */
    public TestApiDispatcher withClientError() {
        clearSequenceModes();
        this.statusCode = 404;
        this.responseContent = "";
        this.etag = null;
        return this;
    }

    /**
     * Configure dispatcher to succeed on first call, then fail with server error on subsequent calls.
     * Useful for testing cache fallback scenarios.
     */
    public TestApiDispatcher withSuccessThenError(String initialContent, String etagValue) {
        clearSequenceModes();
        this.successContent = initialContent;
        this.successEtag = etagValue;
        this.successThenErrorMode = true;
        this.callCounter.set(0);
        return this;
    }

    /**
     * Configure dispatcher to fail on first call, then succeed on subsequent calls.
     * Useful for testing retry scenarios.
     */
    public TestApiDispatcher withServerErrorThenSuccess(String recoveryContent, String etagValue) {
        clearSequenceModes();
        this.errorSuccessContent = recoveryContent;
        this.errorSuccessEtag = etagValue;
        this.errorThenSuccessMode = true;
        this.callCounter.set(0);
        return this;
    }

    /**
     * Configure the dispatcher to seed a cache entry on the first call and revalidate on every
     * call after it: {@code 200} carrying {@code content} and {@code etagValue}, then
     * {@code 304 Not Modified} carrying the same ETag and no body.
     * <p>
     * This lets a single scenario seed the cache with a GET and then issue the revalidating
     * request under a <em>different</em> HTTP method, which the configure-then-reconfigure
     * helpers cannot express.
     *
     * @param content   the body served on the seeding call
     * @param etagValue the ETag served on the seeding call and echoed on each 304
     * @return this dispatcher
     */
    public TestApiDispatcher withSeedThen304(String content, String etagValue) {
        clearSequenceModes();
        this.seedContent = content;
        this.seedEtag = etagValue;
        this.seedThen304Mode = true;
        this.callCounter.set(0);
        return this;
    }

    /**
     * Clears every sequence mode so at most one is ever active.
     * <p>
     * Every configurator calls this first — the sequence configurators so the modes stay mutually
     * exclusive, and the single-shot ones so a previously configured sequence cannot outlive the
     * reconfiguration and keep serving its own responses. Adding the reset to each configurator
     * individually is what let {@code withNoContentAndStatus} be missed: a sequence configured
     * earlier stayed active and served its seed response instead of the requested status.
     */
    private void clearSequenceModes() {
        this.successThenErrorMode = false;
        this.errorThenSuccessMode = false;
        this.seedThen304Mode = false;
    }

    /**
     * Reset call counter and tracking data.
     */
    public TestApiDispatcher reset() {
        this.callCounter.set(0);
        this.lastRequestBody = null;
        this.lastIfNoneMatch = null;
        this.lastAccept = null;
        this.lastContentType = null;
        clearSequenceModes();
        return this;
    }

    /**
     * Get the number of requests since the last reset.
     */
    public int getCallCounter() {
        return callCounter.get();
    }

    /**
     * Get last If-None-Match header value.
     */
    public Optional<String> getLastIfNoneMatch() {
        return Optional.ofNullable(lastIfNoneMatch);
    }

    /**
     * Get last request body.
     */
    public Optional<String> getLastRequestBody() {
        return Optional.ofNullable(lastRequestBody);
    }

    /**
     * Get last Accept request header value.
     */
    public Optional<String> getLastAccept() {
        return Optional.ofNullable(lastAccept);
    }

    /**
     * Get last Content-Type request header value.
     */
    public Optional<String> getLastContentType() {
        return Optional.ofNullable(lastContentType);
    }
}
