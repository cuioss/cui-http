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

import de.cuioss.http.client.handler.RacingCompletions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.concurrent.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Which cancellation of a stage reaches the future of the call it was derived from: the one that
 * ends a stage that was still pending, with {@code cancel(true)}, and no other.
 */
@DisplayName("ExchangeFuture: which cancellation reaches the call")
class ExchangeFutureTest {

    /** Enough races for a cancellation to pass between the check and the completion of another. */
    private static final int RACES_FOR_THE_STAGE = 5_000;

    private static final String RESULT = "result";

    @Test
    @DisplayName("cancel(true) on a pending derived stage cancels the call")
    void cancellingPendingStageCancelsTheCall() {
        CompletableFuture<String> call = ExchangeFuture.ofCall();
        CompletableFuture<Integer> derived = call.thenApply(String::length);

        boolean cancelled = derived.cancel(true);

        assertAll("pending stage",
                () -> assertTrue(cancelled, "the stage is cancelled"),
                () -> assertTrue(call.isCancelled(), "the call is cancelled with it"));
    }

    @Test
    @DisplayName("cancel(true) on a derived stage that cancel(false) ended before leaves the call alone")
    void cancellingCancelledStageLeavesTheCall() {
        CompletableFuture<String> call = ExchangeFuture.ofCall();
        CompletableFuture<Integer> derived = call.thenApply(String::length);
        CompletableFuture<Integer> sibling = call.thenApply(String::length);
        derived.cancel(false);

        boolean cancelledAgain = derived.cancel(true);
        call.complete(RESULT);

        assertAll("stage cancelled before",
                () -> assertTrue(cancelledAgain, "a cancelled stage answers a further cancellation with true"),
                () -> assertFalse(call.isCancelled(), "the call is not cancelled"),
                () -> assertEquals(RESULT.length(), sibling.getNow(null), "the sibling stage receives the result"));
    }

    @Test
    @DisplayName("cancel(true) on a derived stage that completed by itself leaves the call alone")
    void cancellingCompletedStageLeavesTheCall() {
        CompletableFuture<String> call = ExchangeFuture.ofCall();
        CompletableFuture<Integer> derived = call.thenApply(String::length);
        derived.complete(0);

        boolean cancelled = derived.cancel(true);

        assertAll("completed stage",
                () -> assertFalse(cancelled, "a completed stage is not cancelled"),
                () -> assertFalse(call.isDone(), "the call runs on"));
    }

    @Test
    @DisplayName("A cancellation of the call from inside its own completion returns and leaves it cancelled")
    void cancellingTheCallFromItsOwnCompletionReturns() {
        CompletableFuture<String> call = ExchangeFuture.ofCall();
        // Runs while the call is being completed. The nested cancel finds the call done and
        // passes nothing on, so the test shows that the cancellation does not recurse; it does
        // not reach the state in which a second thread still reads the call as pending, which
        // racingCancellationsOfTheCallReturn is for.
        call.whenComplete((ignoredResult, ignoredFailure) -> call.cancel(true));

        boolean cancelled = call.cancel(true);

        assertAll("re-entrant cancellation",
                () -> assertTrue(cancelled, "the call is cancelled"),
                () -> assertTrue(call.isCancelled(), "and stays cancelled"));
    }

    @Test
    @DisplayName("Two threads that cancel one call at the same moment both return")
    void racingCancellationsOfTheCallReturn() throws Exception {
        try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
            for (int repetition = 0; repetition < 500; repetition++) {
                CompletableFuture<String> call = ExchangeFuture.ofCall();
                CyclicBarrier start = new CyclicBarrier(2);
                Future<Boolean> first = executor.submit(() -> cancelAt(start, call, true));
                Future<Boolean> second = executor.submit(() -> cancelAt(start, call, false));

                assertTrue(first.get(10, TimeUnit.SECONDS), "cancel(true) reports the cancellation");
                assertTrue(second.get(10, TimeUnit.SECONDS), "cancel(false) reports the cancellation");
                assertTrue(call.isCancelled(), "the call is cancelled");
            }
        }
    }

    /**
     * The case of interest is the cancellation that finds the stage pending and is overtaken before
     * it completes it. No test can force it, see {@link RacingCompletions}, so the test does not
     * claim to have met it: it repeats the race and asserts what must hold whoever wins.
     */
    @Test
    @DisplayName("A cancel(true) reaches the call only when it was the one that ended the derived stage")
    void cancellationThatDidNotEndTheStageLeavesTheCall() throws Exception {
        try (RacingCompletions race = new RacingCompletions()) {
            for (int repetition = 0; repetition < RACES_FOR_THE_STAGE; repetition++) {
                CompletableFuture<String> call = ExchangeFuture.ofCall();
                CompletableFuture<Integer> derived = call.thenApply(String::length);

                boolean endedElsewhere = race.otherCompletionEnded(derived);

                assertEquals(!endedElsewhere, call.isCancelled(),
                        "the call is cancelled by the cancellation that ended the stage alone, repetition " + repetition);
            }
        }
    }

    private static boolean cancelAt(CyclicBarrier start, CompletableFuture<?> call, boolean mayInterrupt)
            throws Exception {
        start.await(10, TimeUnit.SECONDS);
        return call.cancel(mayInterrupt);
    }
}
