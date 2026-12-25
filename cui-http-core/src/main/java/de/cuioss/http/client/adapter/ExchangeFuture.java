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

import java.util.concurrent.CompletableFuture;

/**
 * A future an adapter creates for one call, and every stage derived from it.
 * <p>
 * A stage derived from a plain {@link CompletableFuture} does not pass a cancellation on to the
 * future it came from, so a caller that holds {@code adapter.get().thenApply(..)} could not give
 * up on the call. Every stage created from a future of this class is of this class too and knows
 * the future of the call: its {@code cancel(true)} cancels that future, and whoever created it
 * tears down the work behind it from its completion. {@code cancel(false)} and any other
 * completion of a derived stage stay with that stage. This is the behaviour of the future the JDK
 * client returns, and of the one
 * {@link de.cuioss.http.client.handler.HttpHandler#sendAsync HttpHandler.sendAsync} returns.
 *
 * @param <T> the result type of the stage
 */
final class ExchangeFuture<T> extends CompletableFuture<T> {

    /** The future of the call; {@code null} on that future itself. */
    private final @Nullable CompletableFuture<?> call;

    private ExchangeFuture(@Nullable CompletableFuture<?> call) {
        this.call = call;
    }

    /**
     * Creates the future of a call.
     *
     * @param <T> the result type of the call
     * @return an incomplete future whose derived stages cancel it with {@code cancel(true)}
     */
    static <T> CompletableFuture<T> ofCall() {
        return new ExchangeFuture<>(null);
    }

    @Override
    public <U> CompletableFuture<U> newIncompleteFuture() {
        return new ExchangeFuture<>(call == null ? this : call);
    }

    @Override
    public boolean cancel(boolean mayInterruptIfRunning) {
        // This stage first: cancelling the call completes its dependents, and a stage the call
        // completed before its own cancellation would not report itself as cancelled.
        boolean cancelled = super.cancel(mayInterruptIfRunning);
        CompletableFuture<?> root = call;
        if (cancelled && mayInterruptIfRunning && root != null) {
            root.cancel(true);
        }
        return cancelled;
    }
}
