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
package de.cuioss.http.client.handler;

import de.cuioss.test.mockwebserver.dispatcher.HttpMethodMapper;
import de.cuioss.test.mockwebserver.dispatcher.ModuleDispatcherElement;
import mockwebserver3.MockResponse;
import mockwebserver3.RecordedRequest;

import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * A dispatcher that answers every GET below {@link #BASE} with a {@code 302} to a target the test
 * names.
 * <p>
 * {@link #PATH_AT_ONCE} redirects at once. {@link #PATH_HELD} holds the redirect response back
 * until the test releases it, so a test can act while the first hop is still waiting for it.
 */
public final class RedirectToTargetDispatcher {

    public static final String BASE = "/redirecting";

    public static final String PATH_AT_ONCE = "at-once";

    public static final String PATH_HELD = "held";

    /** The longest a held redirect waits when the test never releases it. */
    private static final long MAX_HOLD_SECONDS = 60;

    private final CountDownLatch heldRequestArrived = new CountDownLatch(1);

    private final CountDownLatch releaseHeld = new CountDownLatch(1);

    private final ModuleDispatcherElement element = new Element();

    private volatile String target = "";

    /** Released when a request for the held redirect has arrived. */
    public CountDownLatch heldRequestArrived() {
        return heldRequestArrived;
    }

    /** Lets the held redirect response go out. */
    public void releaseHeld() {
        releaseHeld.countDown();
    }

    /** Names the absolute URL every redirect of this dispatcher points to. */
    public void redirectTo(String targetUrl) {
        target = targetUrl;
    }

    /** The dispatcher element to hand to the mock server. */
    public ModuleDispatcherElement element() {
        return element;
    }

    /**
     * Implements the interface of the library in a nested class: on a top-level class of this
     * null-marked package the analysis reported the {@code @NonNull} that the interface declares
     * as redundant, on a method that carried no annotation of its own.
     */
    private final class Element implements ModuleDispatcherElement {

        @Override
        public Optional<MockResponse> handleGet(RecordedRequest request) {
            if (request.getUrl().encodedPath().endsWith(PATH_HELD)) {
                heldRequestArrived.countDown();
                try {
                    if (!releaseHeld.await(MAX_HOLD_SECONDS, TimeUnit.SECONDS)) {
                        return Optional.of(new MockResponse.Builder().code(503).build());
                    }
                } catch (InterruptedException ignored) {
                    Thread.currentThread().interrupt();
                }
            }
            return Optional.of(new MockResponse.Builder().code(302).addHeader("Location", target).build());
        }

        @Override
        public String getBaseUrl() {
            return BASE;
        }

        @Override
        public Set<HttpMethodMapper> supportedMethods() {
            return Set.of(HttpMethodMapper.GET);
        }
    }
}
