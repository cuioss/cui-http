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

import de.cuioss.http.client.handler.RedirectPolicy.RedirectRefusal;
import lombok.Getter;
import org.jspecify.annotations.Nullable;

import java.io.Serial;
import java.net.URI;

/**
 * Raised when a redirect hop is refused, naming the hop and the reason it was not followed.
 * <p>
 * Unchecked, because a refusal is a configuration verdict rather than a transport failure: the
 * remote endpoint redirected somewhere the caller's {@link RedirectPolicy} does not permit, and no
 * retry of the same request against the same policy can succeed.
 * {@code HttpErrorCategory.fromException} classifies it — like every non-{@code IOException} — as
 * the non-retryable {@code CONFIGURATION_ERROR}, so no change to that classifier is required.
 *
 * <h3>Usage Example</h3>
 * <pre>
 * try {
 *     HttpResponse&lt;String&gt; response = handler.send(request, bodyHandler);
 * } catch (RedirectNotAllowedException e) {
 *     // The message names both URIs without query string and user information, each bounded,
 *     // and the reason; getFrom() and getTo() are the complete URIs and are not for a log.
 *     LOGGER.debug("Redirect refused (%s): %s", e.getReason(), e.getMessage());
 * }
 * </pre>
 *
 * @since 2.2
 * @see RedirectPolicy
 */
@Getter
public class RedirectNotAllowedException extends RuntimeException {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * The URI the refused redirect response was received from.
     *
     * @return the source URI of the refused hop, never {@code null}
     */
    private final URI from;

    /**
     * The redirect target that was refused, or {@code null} when the refusal names no single target:
     * {@link RedirectRefusal#TOO_MANY_HOPS} (the hop budget is exhausted before any particular target
     * is evaluated) and {@link RedirectRefusal#MALFORMED_LOCATION} (the {@code Location} header could
     * not be parsed, so no target URI exists). The offending {@code Location} value is named in
     * {@link #getMessage()} for the latter.
     *
     * @return the refused target URI, or {@code null} for a refusal that names no single target
     */
    private final @Nullable URI to;

    /**
     * Why the hop was refused.
     *
     * @return the refusal reason, never {@code null}
     */
    private final RedirectRefusal reason;

    /**
     * Creates a refusal naming the hop and its reason.
     * <p>
     * {@code from} and {@code to} are retained verbatim on {@link #getFrom()} / {@link #getTo()}, but
     * the human-readable {@link #getMessage()} embeds them through
     * {@link HttpHandler#targetForMessage(String)} first: {@code to} is the resolved redirect
     * target, i.e. the remote-controlled {@code Location} header value after resolution, and
     * {@code from} — for every hop after the first — is itself a previously-resolved,
     * remote-controlled target that only passed the origin/allowlist check on its host, not on its
     * path or query. Both therefore lose their query string and fragment, are bounded in length and
     * have their control characters replaced before they reach a message a downstream caller (e.g.
     * {@code ETagAwareHttpAdapter}'s {@code .exceptionally()} handler) may log or surface. Each is
     * bounded by itself, so the reason at the end of the message is kept however long they are;
     * the adapter relies on that and reports the message of this exception without cutting it
     * again.
     *
     * @param from   the URI the refused redirect response was received from
     * @param to     the refused redirect target, or {@code null} for
     *               {@link RedirectRefusal#TOO_MANY_HOPS} and
     *               {@link RedirectRefusal#MALFORMED_LOCATION}
     * @param reason why the hop was refused
     */
    public RedirectNotAllowedException(URI from, @Nullable URI to, RedirectRefusal reason) {
        this(from, to, reason, "Refusing to follow redirect from " + HttpHandler.targetForMessage(from.toString())
                + " to " + (to == null ? "null" : HttpHandler.targetForMessage(to.toString())) + ": " + reason,
                null);
    }

    /**
     * Creates a refusal with an explicit message and cause, for a reason whose detail is not carried
     * by {@code to} — currently only {@link RedirectRefusal#MALFORMED_LOCATION}, whose offending
     * {@code Location} value never became a {@link URI} and whose underlying parse failure is
     * retained as the cause.
     *
     * @param from    the URI the refused redirect response was received from
     * @param to      the refused redirect target, or {@code null} when none could be resolved
     * @param reason  why the hop was refused
     * @param message the detail message
     * @param cause   the underlying failure, or {@code null} when the refusal has none
     */
    RedirectNotAllowedException(URI from, @Nullable URI to, RedirectRefusal reason, String message,
            @Nullable Throwable cause) {
        super(message, cause);
        this.from = from;
        this.to = to;
        this.reason = reason;
    }
}
