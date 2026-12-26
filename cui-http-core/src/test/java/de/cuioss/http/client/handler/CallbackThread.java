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

import java.time.Duration;
import java.util.Arrays;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static org.awaitility.Awaitility.await;

/**
 * The thread on which the client calls into a test - a converter, a request - while it works on a
 * response, and the moment it has finished with that response.
 * <p>
 * The library hands a response through its stages on one thread: what follows a conversion, the
 * record of its failure included, and what follows a redirect response, the start of the next hop
 * included, runs below the same call. So a test that wants to show that something did not happen
 * waits until that thread has left the library and asserts then, instead of after a pause that a
 * slow machine outlasts.
 */
public final class CallbackThread {

    private static final String LIBRARY = "de.cuioss.http.client.";

    private static final int WAIT_SECONDS = 10;

    private final CompletableFuture<Thread> thread = new CompletableFuture<>();

    /** Called by the test double on the thread the client calls it on. */
    public void entered() {
        thread.complete(Thread.currentThread());
    }

    /** Waits until the thread that called {@link #entered()} runs no code of the library any more. */
    public void awaitReturn() throws ExecutionException, InterruptedException, TimeoutException {
        Thread entered = thread.get(WAIT_SECONDS, TimeUnit.SECONDS);
        await("the client finishes with the response").atMost(Duration.ofSeconds(WAIT_SECONDS))
                .until(() -> Arrays.stream(entered.getStackTrace())
                        .noneMatch(frame -> frame.getClassName().startsWith(LIBRARY)));
    }
}
