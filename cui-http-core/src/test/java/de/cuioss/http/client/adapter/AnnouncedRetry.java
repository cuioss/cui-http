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

import de.cuioss.http.client.HttpLogMessages;
import de.cuioss.test.juli.LogAsserts;
import de.cuioss.test.juli.TestLogLevel;

import java.time.Duration;
import java.util.ConcurrentModificationException;

import static org.awaitility.Awaitility.await;

/**
 * The moment a retrying call has received a failed response and pauses before its next attempt.
 * <p>
 * The request itself does not mark it: a server counts a request before it answers, and a
 * cancellation at that point ends the request and never meets the pause. The record the adapter
 * writes right before it starts the pause does. It needs a test with {@code @EnableTestLogger}.
 */
final class AnnouncedRetry {

    private AnnouncedRetry() {
    }

    static void awaitPause() {
        // The test handler offers its records without a lock, so reading them can collide with a
        // record that is being written.
        await("the call pauses before its retry").atMost(Duration.ofSeconds(10))
                .ignoreException(ConcurrentModificationException.class)
                .untilAsserted(() -> LogAsserts.assertLogMessagePresentContaining(TestLogLevel.WARN,
                        HttpLogMessages.WARN.REQUEST_RETRY_AFTER_FAILURE.resolveIdentifierString()));
    }
}
