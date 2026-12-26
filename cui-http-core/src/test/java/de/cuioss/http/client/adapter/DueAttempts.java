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

import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertTrue;

/** The moment at which a retry that was not abandoned has been made. */
final class DueAttempts {

    private DueAttempts() {
    }

    /**
     * Waits until every attempt whose pause has passed has reached the delegate.
     * <p>
     * To be called when a later call has made its next attempt, one that was started after the
     * pause in question had begun and that pauses longer. The JDK hands the callbacks behind a
     * delay to the common pool in the order of their times, so an attempt that was due before has
     * been handed over by then, and the pool is quiet once it has run. Its effect is to be read at
     * the delegate, which the callback calls, and not at a server, which a request reaches some
     * time later.
     */
    static void awaitMade() {
        assertTrue(ForkJoinPool.commonPool().awaitQuiescence(10, TimeUnit.SECONDS),
                "the callbacks of the common pool have ended");
    }
}
