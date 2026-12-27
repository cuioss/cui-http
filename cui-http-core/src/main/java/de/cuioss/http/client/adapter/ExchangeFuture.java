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

import org.jspecify.annotations.Nullable;

import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicReference;

/**
 * A future an adapter creates for one call, and every stage derived from it.
 * <p>
 * A stage derived from a plain {@link CompletableFuture} does not pass a cancellation on to the
 * future it came from, so a caller that holds {@code adapter.get().thenApply(..)} could not give
 * up on the call. Every stage created from a future of this class is of this class too and can
 * reach the future of the call: its {@code cancel(true)} cancels that future, and whoever created
 * it tears down the work behind it from its completion. {@code cancel(false)} and any other
 * completion of a derived stage stay with that stage, and so does a {@code cancel(true)} on a
 * stage that is done already, cancelled or completed: only the cancellation that ends a stage
 * reaches the call. This is the behaviour of the future the JDK client returns, and of the one
 * {@link de.cuioss.http.client.handler.HttpHandler#sendAsync HttpHandler.sendAsync} returns.
 * <p>
 * The stages share one reference to the future of the call, which that future empties when it is
 * done. A stage that outlives the call therefore keeps neither that future nor its result
 * reachable, and its cancellation has nothing left to cancel.
 *
 * @param <T> the result type of the stage
 */
final class ExchangeFuture<T> extends CompletableFuture<T> {

    /** Holds the future of the call until that is done; shared with every stage derived from it. */
    private final AtomicReference<@Nullable CompletableFuture<?>> call;

    private ExchangeFuture(AtomicReference<@Nullable CompletableFuture<?>> call) {
        this.call = call;
    }

    /**
     * Creates the future of a call.
     *
     * @param <T> the result type of the call
     * @return an incomplete future whose derived stages cancel it with {@code cancel(true)}
     */
    static <T> CompletableFuture<T> ofCall() {
        AtomicReference<@Nullable CompletableFuture<?>> shared = new AtomicReference<>();
        ExchangeFuture<T> future = new ExchangeFuture<>(shared);
        shared.set(future);
        future.whenComplete((ignoredResult, ignoredFailure) -> shared.set(null));
        return future;
    }

    @Override
    public <U> CompletableFuture<U> newIncompleteFuture() {
        return new ExchangeFuture<>(call);
    }

    @Override
    public boolean cancel(boolean mayInterruptIfRunning) {
        // A cancellation is a completion with a CancellationException, and this is how
        // CompletableFuture.cancel completes. Its own answer is true for a stage that was
        // cancelled before as well, by another thread at this very moment included; the answer
        // here is true for the one call that ended the stage, and only that one may reach the
        // call: a stage that was ended before has given the call up or left it running already.
        // This stage first: cancelling the call completes its dependents, and a stage the call
        // completed before its own cancellation would not report itself as cancelled.
        if (isDone() || !completeExceptionally(new CancellationException())) {
            // Done before, or ended by another thread at this moment: the answer of the JDK for a
            // finished stage, and nothing reaches the call.
            return super.cancel(mayInterruptIfRunning);
        }
        // Empty once the call is done. It can still name this future, when this is the future of
        // the call and another thread is completing it: there is nothing left to cancel then.
        CompletableFuture<?> pending = call.get();
        if (mayInterruptIfRunning && pending != null && pending != this) {
            pending.cancel(true);
        }
        return true;
    }
}
