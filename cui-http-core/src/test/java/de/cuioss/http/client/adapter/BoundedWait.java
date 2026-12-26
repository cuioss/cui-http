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

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static org.junit.jupiter.api.Assertions.fail;

/** Waits for the outcome of a request, so that a request that never ends fails its test. */
final class BoundedWait {

    private static final long WAIT_SECONDS = 30;

    private BoundedWait() {
    }

    /**
     * What {@link CompletableFuture#join()} is to a test, with a limit.
     *
     * @param request the future of the request
     * @param <T>     the type of its outcome
     * @return the outcome of the request
     */
    static <T> T resultOf(CompletableFuture<T> request) {
        try {
            return request.get(WAIT_SECONDS, TimeUnit.SECONDS);
        } catch (ExecutionException e) {
            return fail("the request ended with an exception instead of a result", e.getCause());
        } catch (TimeoutException e) {
            return fail("the request did not end within " + WAIT_SECONDS + " seconds", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return fail("interrupted while waiting for the request", e);
        }
    }
}
