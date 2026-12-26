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

import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Lets a {@code cancel(true)} and another completion of the same stage start at the same moment on
 * two threads.
 * <p>
 * The other completion is one a test can tell from the cancellation: it ends the stage as
 * {@code cancel(false)} does, with a {@link CancellationException}, and its answer says whether it
 * was the one that ended the stage. Which of the two that is, and whether the cancellation still
 * found the stage pending when it lost, is up to the machine: nothing in the stage lets a test hold
 * a cancellation between its check and its completion. So a test repeats the race and asserts what
 * must hold for either outcome, and does not count the outcomes.
 */
public final class RacingCompletions implements AutoCloseable {

    private static final int WAIT_SECONDS = 10;

    private final ExecutorService executor = Executors.newFixedThreadPool(2);

    /**
     * Runs one race.
     *
     * @param stage the pending stage both threads end
     * @return whether the other completion ended the stage, and not the cancellation
     */
    public boolean otherCompletionEnded(CompletableFuture<?> stage)
            throws ExecutionException, InterruptedException, TimeoutException {
        CyclicBarrier start = new CyclicBarrier(2);
        Future<Boolean> interrupting = executor.submit(() -> {
            start.await(WAIT_SECONDS, TimeUnit.SECONDS);
            return stage.cancel(true);
        });
        Future<Boolean> ending = executor.submit(() -> {
            start.await(WAIT_SECONDS, TimeUnit.SECONDS);
            return stage.completeExceptionally(new CancellationException("ended elsewhere"));
        });
        assertTrue(interrupting.get(WAIT_SECONDS, TimeUnit.SECONDS), "cancel(true) reports the cancellation");
        return ending.get(WAIT_SECONDS, TimeUnit.SECONDS);
    }

    @Override
    public void close() {
        executor.shutdownNow();
    }
}
