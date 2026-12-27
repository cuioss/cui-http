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

import de.cuioss.http.client.HttpLogMessages;
import de.cuioss.tools.logging.CuiLogger;
import de.cuioss.tools.string.MoreStrings;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.ToString;
import org.jspecify.annotations.Nullable;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLParameters;
import java.io.IOException;
import java.net.MalformedURLException;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URL;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Collections;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiPredicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * HTTP client wrapper with builder API and SSL support.
 * <p>
 * Wraps Java's {@link HttpClient} with builder-based configuration.
 * Creates secure SSL contexts automatically for HTTPS URLs.
 * Validates URIs and configures timeouts at build time.
 * <p>
 * Thread-safe and immutable after construction.
 * <p>
 * Owns the underlying {@link HttpClient} and implements {@link AutoCloseable}: call {@link #close()}
 * — or use the handler in a try-with-resources block — to deterministically release the client's
 * connection pool and executor. See <a href="#lifecycle">Lifecycle</a>.
 *
 * <h3>Usage Examples</h3>
 * <pre>
 * // Basic HTTPS request
 * HttpHandler handler = HttpHandler.builder()
 *     .uri("https://api.example.com/users")
 *     .connectionTimeoutSeconds(5)
 *     .readTimeoutSeconds(10)
 *     .build();
 *
 * // Execute a GET request, following any redirect the policy permits
 * HttpResponse&lt;String&gt; response = handler.send(
 *     handler.requestBuilder().GET().build(),
 *     HttpResponse.BodyHandlers.ofString());
 * if (response.statusCode() == 200) {
 *     String body = response.body();
 *     // Process response
 * }
 *
 * // Or, for a lightweight reachability check (also redirect-following)
 * HttpStatusFamily status = handler.pingGet();
 *
 * // Opt in to a host allowlist, and let credentials survive the hop to it
 * HttpHandler allowlisted = HttpHandler.builder()
 *     .uri("https://api.example.com/users")
 *     .redirectPolicy(RedirectPolicy.builder()
 *         .allowedHosts(List.of("cdn.example.net"))
 *         .credentialForwarding(RedirectPolicy.CredentialForwarding.FORWARD_TO_ALLOWLISTED)
 *         .build())
 *     .build();
 *
 * // Custom SSL context
 * SSLContext customSSL = new SecureSSLContextProvider().getOrCreateSecureSSLContext(null);
 * HttpHandler secureHandler = HttpHandler.builder()
 *     .uri("https://secure.example.com/api")
 *     .sslContext(customSSL)
 *     .build();
 *
 * // URI object
 * URI apiEndpoint = URI.create("https://example.com/api/v1/data");
 * HttpHandler uriHandler = HttpHandler.builder()
 *     .uri(apiEndpoint)
 *     .build();
 * </pre>
 *
 * <h3>Configuration</h3>
 * <ul>
 *   <li>URI must be valid and convertible to URL (validated at build time)</li>
 *   <li>SSL context created automatically for HTTPS if not provided</li>
 *   <li>Default timeout: 10 seconds for both connection and read. The read timeout is not a bound
 *       for a whole exchange on every Java version; see <a href="#read-timeout">What the read
 *       timeout covers</a>.</li>
 *   <li>Schemeless string URLs default to HTTPS</li>
 *   <li>Redirects are followed by {@link #send} / {@link #sendAsync}, each hop revalidated against
 *       the configured {@link RedirectPolicy} first; same-origin only by default. See
 *       <a href="#redirect-policy">Redirect policy</a>.</li>
 * </ul>
 *
 * <h3 id="read-timeout">What the read timeout covers</h3>
 * <p>{@code readTimeoutSeconds} is applied in exactly one place: {@link #requestBuilder()} sets it as
 * the request timeout of the JDK request ({@link HttpRequest.Builder#timeout(Duration)}). The JDK
 * client starts that timer anew for every request it sends, so each redirect hop gets the full
 * time, and which part of a hop the timer covers depends on the Java version:</p>
 * <ul>
 *   <li><b>Up to Java 25</b> it bounds the time from sending the request until the response
 *       <em>headers</em> have arrived. Reading the body is not covered: against a server that sent
 *       the headers and then nothing, a request with a read timeout of one second was still waiting
 *       three seconds after it began (measured on Java 25.0.3).</li>
 *   <li><b>From Java 26</b> it also bounds reading the body: the same request failed after one
 *       second with a {@link java.net.http.HttpTimeoutException} (measured on Java 26.0.2 and
 *       27.0.1).</li>
 * </ul>
 * <p>So on Java 25 and earlier, {@link #send(HttpRequest, HttpResponse.BodyHandler)} can block
 * without end and the future of {@link #sendAsync(HttpRequest, HttpResponse.BodyHandler)} can stay
 * incomplete without end when a body stalls. A caller that needs a bound for the whole exchange on
 * every Java version uses a deadline: {@code HttpAdapter.withDeadline(...)} or the
 * {@code *Blocking} methods of {@code HttpAdapter} that take one, or — on this class — cancels the
 * future of {@code sendAsync}.</p>
 *
 * <h3 id="redirect-policy">Redirect policy</h3>
 * <p>The JDK client this handler owns stays on {@link HttpClient.Redirect#NEVER} and never follows a
 * hop of its own. Redirect following is done here, in cui-http, so that <em>every</em> hop is
 * validated before it is requested rather than after the fact:</p>
 * <ul>
 *   <li>{@link #send(HttpRequest, HttpResponse.BodyHandler)} and
 *       {@link #sendAsync(HttpRequest, HttpResponse.BodyHandler)} follow {@code 301}, {@code 302},
 *       {@code 303}, {@code 307} and {@code 308} when the response carries a non-blank
 *       {@code Location}. Any other 3xx — and a followable status without a usable {@code Location} —
 *       reaches the caller verbatim and classifies as a non-retryable {@code INVALID_CONTENT} failure;
 *       see {@link HttpStatusFamily#toErrorCategory()}.</li>
 *   <li>A non-blank {@code Location} that is not a parseable URI reference is refused with
 *       {@link RedirectPolicy.RedirectRefusal#MALFORMED_LOCATION} rather than allowed to surface the
 *       URI parser's own {@link IllegalArgumentException}. The value is remote-controlled, so an
 *       unparseable one is a refused hop, not a caller-side programming error.</li>
 *   <li>Each candidate hop is passed to {@link RedirectPolicy#refuse(URI, URI)} <em>before</em> the
 *       request is issued. The default, {@link RedirectPolicy#sameOrigin()}, permits same-origin hops
 *       only; a host allowlist is an explicit opt-in via
 *       {@link HttpHandlerBuilder#redirectPolicy(RedirectPolicy)}.</li>
 *   <li>An {@code https} &rarr; {@code http} hop is <strong>always</strong> refused
 *       ({@link RedirectPolicy.RedirectRefusal#PROTOCOL_DOWNGRADE}), allowlisted or not — an
 *       allowlist entry never buys a downgrade off TLS.</li>
 *   <li>The chain is bounded by {@link RedirectPolicy#getMaxHops()} (default
 *       {@value RedirectPolicy#DEFAULT_MAX_HOPS}); exhausting it raises
 *       {@link RedirectPolicy.RedirectRefusal#TOO_MANY_HOPS}.</li>
 *   <li>{@code Authorization} and {@code Cookie} are governed by the policy's
 *       {@link RedirectPolicy.CredentialForwarding} strategy: stripped across an origin boundary by
 *       default, and forwarded to an allowlisted host only on the explicit
 *       {@link RedirectPolicy.CredentialForwarding#FORWARD_TO_ALLOWLISTED} opt-in. Above that
 *       strategy sits one unconditional rule: a hop whose target scheme is {@code http} never
 *       carries either header, same-origin or not and under either strategy, so a cleartext handler
 *       (see <a href="#scheme-policy">Scheme policy</a>) cannot leak a credential onto an
 *       unencrypted wire. An {@code https} same-origin hop is the case in which neither header is
 *       ever stripped. See {@link RedirectPolicy#forwardsCredentials(URI, URI)}.</li>
 *   <li>Every refusal raises {@link RedirectNotAllowedException}, which names the hop and the reason
 *       and classifies as the non-retryable {@code CONFIGURATION_ERROR}.</li>
 *   <li>{@link #createHttpClient()} hands out the raw, non-following client. A caller taking that
 *       route observes the 3xx itself and owns validating the {@code Location} target.</li>
 * </ul>
 * <p>This is deliberately an <em>egress host policy</em> and not a {@code de.cuioss.http.security}
 * validation pipeline: those pipelines answer an inbound path/pattern question, while a redirect
 * target poses the outbound question "is this host an acceptable next hop?".</p>
 *
 * <h3 id="lifecycle">Lifecycle</h3>
 * <p>A handler creates exactly one {@link HttpClient} during construction and shares it across every
 * call to {@link #createHttpClient()}, {@link #pingGet()}, and {@link #pingHead()}. That client owns
 * a connection pool and — for the default configuration — a virtual-thread executor, neither of which
 * is released until the client is closed. {@link #close()} delegates to {@link HttpClient#close()},
 * which blocks until all in-flight requests on that client have completed. A handler is unusable
 * after {@code close()}: requests issued through the returned client fail. Handlers held for the
 * lifetime of the JVM need not be closed; short-lived handlers should be:</p>
 * <pre>
 * try (HttpHandler handler = HttpHandler.builder().uri("https://api.example.com").build()) {
 *     HttpStatusFamily status = handler.pingGet();
 * }
 * </pre>
 * <p>Adapters such as {@code ETagAwareHttpAdapter} <em>borrow</em> the client from the handler they
 * are configured with and never close it — closing the handler is the caller's responsibility.</p>
 *
 * <h3 id="scheme-policy">Scheme policy (fail-secure)</h3>
 * <p>HTTPS is required by default. {@link HttpHandlerBuilder#build()} rejects an {@code http://}
 * URI with {@link IllegalArgumentException} unless {@link HttpHandlerBuilder#allowInsecureHttp(boolean)}
 * is set (default {@code false}); when permitted, a cleartext handler is built and a WARN is logged.
 * Any scheme other than {@code http}/{@code https} is always rejected. This applies uniformly to
 * {@code uri(URI)}, {@code url(URL)}, and string inputs.</p>
 *
 * <h3>TLS floor</h3>
 * <p>For HTTPS, the configured minimum TLS version is pinned on the wire via
 * {@link SSLParameters#setProtocols}. A minimum of TLS&nbsp;1.2 and the generic {@code "TLS"}
 * context both enforce {@code [TLSv1.2, TLSv1.3]} (deliberate); a 1.3 minimum enforces
 * {@code [TLSv1.3]}. A caller cannot express "TLS&nbsp;1.3-only" via the generic {@code "TLS"}
 * string. See {@link SecureSSLContextProvider}.</p>
 *
 * <h3>Hostname verification</h3>
 * <p>TLS hostname verification is <strong>on by default</strong>
 * ({@link HttpHandlerBuilder#verifyHostname(boolean)}, default {@code true}). Setting it to
 * {@code false} is a deliberate opt-in that skips <em>only</em> the match between the peer
 * certificate's identity (SAN / CN) and the connected host. Certificate-chain trust, validity
 * period, and algorithm constraints remain fully enforced; revocation posture is unchanged from
 * whatever the JVM's default PKIX trust manager already applies (the JDK's default PKIX
 * configuration does not itself enable revocation checking - see
 * {@link SecureSSLContextProvider#createHostnameRelaxedSSLContext()}). A WARN
 * ({@code HTTP-116}) is logged for every handler built this way.</p>
 * <p>The relaxation is confined to the default-trust-store context this class derives itself, so
 * combining {@code verifyHostname(false)} with a caller-supplied
 * {@link HttpHandlerBuilder#sslContext(SSLContext)} is rejected at {@link HttpHandlerBuilder#build()}
 * time with {@link IllegalArgumentException}. A context {@link #asBuilder()} carries over from a
 * handler's own derivation is not caller-supplied and round-trips cleanly. Flipping
 * {@code verifyHostname} back to {@code true} on a builder cloned from a relaxed handler never
 * silently keeps the relaxed context: {@link HttpHandlerBuilder#build()} discards it and derives a
 * fresh secure context instead, so the relaxation cannot leak into a handler that reports hostname
 * verification as enabled.</p>
 * <pre>
 * // Opt in to hostname relaxation (e.g. connecting to an internal host by IP)
 * HttpHandler relaxed = HttpHandler.builder()
 *     .uri("https://10.0.0.7/api")
 *     .verifyHostname(false)
 *     .build();
 * </pre>
 *
 * @since 1.0
 * @see HttpClient
 * @see SecureSSLContextProvider
 * @see HttpStatusFamily
 */
@EqualsAndHashCode
@ToString
@Builder(builderClassName = "HttpHandlerBuilder", access = AccessLevel.PRIVATE)
public final class HttpHandler implements AutoCloseable {

    private static final CuiLogger LOGGER = new CuiLogger(HttpHandler.class);

    /**
     * Pre-compiled pattern for detecting URLs with scheme.
     * Matches RFC 3986 scheme format: scheme:remainder
     */
    private static final Pattern URL_SCHEME_PATTERN = Pattern.compile("^[a-zA-Z][a-zA-Z0-9+.-]*:.*");

    /**
     * Pre-compiled pattern disambiguating a schemeless {@code host:port} shorthand from a genuine
     * {@code scheme:remainder} URI.
     * <p>
     * {@link #URL_SCHEME_PATTERN} alone cannot tell the two apart: {@code localhost:8443} satisfies
     * it, because {@code localhost} is a syntactically valid scheme name and {@code 8443} a valid
     * remainder. Treating that input as scheme-bearing yields a URI with scheme {@code localhost}
     * and no host, which {@link HttpHandlerBuilder#build()} then rejects as an unsupported scheme.
     * <p>
     * The disambiguator is that a genuine scheme is never followed <em>solely</em> by digits in the
     * forms this builder accepts: {@code build()} admits only {@code http} and {@code https}, whose
     * remainder always begins with {@code //}. So when the text immediately after the first colon is
     * one or more digits terminated by end-of-string or one of {@code /}, {@code ?}, {@code #}, the
     * input is a {@code host:port} shorthand and {@code https://} is prepended.
     */
    private static final Pattern HOST_PORT_PATTERN = Pattern.compile("^[a-zA-Z][a-zA-Z0-9+.-]*:\\d+(?:[/?#].*)?$");

    /** The query string and the fragment of a target: everything from its first {@code ?} or {@code #}. */
    private static final Pattern QUERY_OR_FRAGMENT = Pattern.compile("[?#].*", Pattern.DOTALL);

    /** The scheme of a target and its colon. */
    private static final Pattern SCHEME = Pattern.compile("^[a-zA-Z][a-zA-Z0-9+.-]*:");

    /**
     * The host of an authority and its optional port (RFC 3986, section 3.2): a registered name,
     * an IPv4 address or a bracketed IP literal, and a port of digits. An internationalized name
     * counts in its ASCII form alone ({@code xn--}): letters of another script are as likely the
     * start of a password.
     */
    private static final Pattern HOST_AND_PORT = Pattern.compile(
            "(?:\\[[\\w:.%~-]*]|[\\w.~%!$&'()*+,;=-]+)(?::\\d+)?");

    /**
     * What may stand in front of the {@code //} of a target that does not start with its scheme for
     * that {@code //} to open an authority: nothing, or a scheme behind characters no part of a URI
     * starts with, such as the blank of {@code " https://host/path"}.
     */
    private static final Pattern IN_FRONT_OF_AUTHORITY = Pattern.compile("[^\\w@:/]*(?:[a-zA-Z][a-zA-Z0-9+.-]*:)?");

    /** Placeholder substituted for each neutralized character. */
    private static final char NEUTRALIZED_CHARACTER_PLACEHOLDER = '?';

    /** Maximum characters of a remote-controlled value retained verbatim in a message. */
    private static final int MAX_SANITIZED_VALUE_LENGTH = 256;

    /** Marker appended when a remote-controlled value is truncated, so a reader can tell it was cut. */
    private static final String TRUNCATION_MARKER = "...[truncated]";

    public static final int DEFAULT_CONNECTION_TIMEOUT_SECONDS = 10;
    public static final int DEFAULT_READ_TIMEOUT_SECONDS = 10;

    /**
     * The 3xx statuses this handler follows. {@code 300} (Multiple Choices), {@code 304} (Not
     * Modified), {@code 305} (Use Proxy) and {@code 306} (unused) are deliberately absent: none of
     * them names a single unambiguous next request, so each surfaces to the caller verbatim.
     * <p>
     * This is the sole definition of the set; {@link #followableStatusCodes()} publishes it so no
     * caller — production or test fixture — has to restate it.
     */
    private static final Set<Integer> FOLLOWABLE_STATUS_CODES = Set.of(301, 302, 303, 307, 308);

    private static final String HEADER_LOCATION = "Location";
    private static final String HEADER_AUTHORIZATION = "Authorization";
    private static final String HEADER_COOKIE = "Cookie";
    private static final String HEADER_CONTENT_TYPE = "Content-Type";
    private static final String HEADER_CONTENT_LENGTH = "Content-Length";
    private static final String HEADER_CONTENT_ENCODING = "Content-Encoding";
    private static final String HEADER_CONTENT_LANGUAGE = "Content-Language";
    private static final String HEADER_CONTENT_LOCATION = "Content-Location";
    private static final String HEADER_DIGEST = "Digest";
    private static final String HEADER_LAST_MODIFIED = "Last-Modified";
    private static final String METHOD_HEAD = "HEAD";
    private static final String METHOD_POST = "POST";

    /**
     * The representation-metadata fields dropped together with the request body when a {@code 301},
     * {@code 302} or {@code 303} rewrite changes the method to {@code GET} and discards the body.
     * <p>
     * Every one of these describes the representation that is no longer being sent, so carrying any
     * of them onto the rewritten bodyless request would misdescribe it — RFC 9110 §8.3–§8.8 with
     * errata eid8138, which corrects the field list to the full representation-metadata set rather
     * than {@code Content-Type} / {@code Content-Length} alone. Ordered case-insensitively so
     * membership matches the case-insensitive header comparisons used elsewhere in
     * {@link #rebuildForHop}.
     */
    private static final Set<String> BODY_REPRESENTATION_HEADERS = caseInsensitiveSet(
            HEADER_CONTENT_TYPE, HEADER_CONTENT_LENGTH, HEADER_CONTENT_ENCODING,
            HEADER_CONTENT_LANGUAGE, HEADER_CONTENT_LOCATION, HEADER_DIGEST, HEADER_LAST_MODIFIED);

    private static Set<String> caseInsensitiveSet(String... names) {
        Set<String> set = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        Collections.addAll(set, names);
        return Collections.unmodifiableSet(set);
    }

    // Excluded from toString, which prints it through targetForMessage instead (uriForToString).
    @ToString.Exclude
    @Getter
    private final URI uri;
    // Excluded from equals/hashCode: java.net.URL#equals/hashCode perform blocking DNS
    // resolution, and the URL is fully derivable from the (included) uri.
    @ToString.Exclude
    @EqualsAndHashCode.Exclude
    @Getter
    private final URL url;
    // Excluded from equals/hashCode: SSLContext has no value semantics (identity equality),
    // which would make two identically-configured handlers never equal. The TLS floor that
    // actually matters for configuration identity is captured by secureSSLContextProvider.
    @ToString.Exclude
    @EqualsAndHashCode.Exclude
    @Getter
    private final @Nullable SSLContext sslContext;
    // Retained so asBuilder() can preserve a caller-configured TLS floor. For HTTP
    // handlers this holds the default provider and is never used (no TLS). It is a value
    // (record) type, so it participates in equals/hashCode to distinguish handlers that
    // differ only by their configured TLS floor.
    @ToString.Exclude
    private final SecureSSLContextProvider secureSSLContextProvider;
    @Getter
    private final int connectionTimeoutSeconds;
    @Getter
    private final int readTimeoutSeconds;
    /**
     * Whether this handler was built with the cleartext-HTTP opt-in
     * ({@link HttpHandlerBuilder#allowInsecureHttp(boolean)}). A build-time scheme policy retained
     * so {@link #asBuilder()} preserves the opt-in. It is part of the handler's configuration
     * identity ({@code equals}/{@code hashCode}) but excluded from {@code toString}.
     *
     * @return {@code true} if cleartext HTTP was explicitly permitted for this handler
     */
    @ToString.Exclude
    @Getter
    private final boolean allowInsecureHttp;
    /**
     * Whether TLS hostname/endpoint-identification verification is performed for this handler
     * ({@code true} by default). When {@code false}, the handler was built through the explicit
     * {@link HttpHandlerBuilder#verifyHostname(boolean)} opt-in and its TLS peer identity is not
     * checked against the connected host; certificate-chain trust, validity period, and algorithm
     * constraints remain enforced. It is part of the handler's configuration identity
     * ({@code equals}/{@code hashCode}) and is rendered in {@code toString}.
     *
     * @return {@code true} if TLS hostname verification is active for this handler
     */
    @Getter
    private final boolean verifyHostname;
    /**
     * The egress host policy applied to every redirect hop this handler would follow. Never
     * {@code null}: a handler built without an explicit policy carries {@link RedirectPolicy#sameOrigin()},
     * so same-origin hops are followed, cross-origin hops are refused, and {@code Authorization} /
     * {@code Cookie} are stripped on any non-same-origin hop. It is part of the handler's
     * configuration identity ({@code equals}/{@code hashCode}) and is rendered in {@code toString}.
     *
     * @return the redirect policy for this handler, never {@code null}
     */
    @Getter
    private final RedirectPolicy redirectPolicy;
    // Build-time provenance only: records whether the SSLContext was supplied by the caller rather
    // than derived by this class. It is not configuration - two handlers that differ only in how
    // their (identical) context was obtained are the same configuration - so it is excluded from
    // equals/hashCode and toString, and no getter is exposed. asBuilder() reads it to decide
    // whether to re-inject the context through the caller-facing or the derived seam.
    @ToString.Exclude
    @EqualsAndHashCode.Exclude
    private final boolean sslContextCallerSupplied;
    // Excluded from equals/hashCode/toString: HttpClient has identity equality (two
    // identically-configured handlers hold distinct client instances) and is derived from
    // the configuration above.
    @ToString.Exclude
    @EqualsAndHashCode.Exclude
    private final HttpClient httpClient;

    // Constructor for HTTP URIs (no SSL context needed)
    private HttpHandler(URI uri, URL url, int connectionTimeoutSeconds, int readTimeoutSeconds,
            RedirectPolicy redirectPolicy) {
        this.uri = uri;
        this.url = url;
        this.sslContext = null;
        // Unused for HTTP; holds a default so asBuilder() has a non-null value to carry
        this.secureSSLContextProvider = new SecureSSLContextProvider();
        this.connectionTimeoutSeconds = connectionTimeoutSeconds;
        this.readTimeoutSeconds = readTimeoutSeconds;
        // Reached only via the opt-in, so this handler was explicitly permitted to use cleartext.
        this.allowInsecureHttp = true;
        // No TLS is involved, so hostname verification keeps its secure default and no SSLContext
        // was consumed from the caller.
        this.verifyHostname = true;
        this.sslContextCallerSupplied = false;
        this.redirectPolicy = redirectPolicy;

        // Create the HttpClient for HTTP.
        // No JDK redirect policy is configured: the JDK default is Redirect.NEVER, and it stays that
        // way deliberately. Redirect following is application-level, driven by this handler against
        // its RedirectPolicy, because the JDK follower would send the request to a target no policy
        // ever evaluated. Every hop must be revalidated before it is requested, so the JDK must never
        // follow one on its own.
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(connectionTimeoutSeconds))
                .build();
    }

    // Constructor for HTTPS URIs (SSL context required)
    // NOSONAR java:S107 - private constructor invoked only from HttpHandlerBuilder#build(); the wide
    // parameter list mirrors the builder's own fields one-for-one and is the intended shape for a
    // Lombok-style immutable value object assembled by a single caller-facing builder. Splitting it
    // into a parameter object would only move the same fields to a second private type.
    @SuppressWarnings("java:S107")
    private HttpHandler(URI uri, URL url, SSLContext sslContext, SecureSSLContextProvider secureSSLContextProvider,
            int connectionTimeoutSeconds, int readTimeoutSeconds, boolean allowInsecureHttp,
            boolean verifyHostname, boolean sslContextCallerSupplied, RedirectPolicy redirectPolicy) {
        this.uri = uri;
        this.url = url;
        this.sslContext = sslContext;
        this.secureSSLContextProvider = secureSSLContextProvider;
        this.connectionTimeoutSeconds = connectionTimeoutSeconds;
        this.readTimeoutSeconds = readTimeoutSeconds;
        this.allowInsecureHttp = allowInsecureHttp;
        this.verifyHostname = verifyHostname;
        this.sslContextCallerSupplied = sslContextCallerSupplied;
        this.redirectPolicy = redirectPolicy;

        // JDK 11+ HttpClient enables hostname verification by default.
        // Pin the enabled TLS protocols so the configured minimum version is a hard
        // floor on the wire, not merely the context's default protocol object.
        SSLParameters sslParameters = new SSLParameters();
        sslParameters.setProtocols(secureSSLContextProvider.getEnabledProtocols());
        // No JDK redirect policy is configured here either — see the HTTP constructor above for why
        // the JDK default (Redirect.NEVER) is deliberately left in place and the follow loop is
        // application-level.
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(connectionTimeoutSeconds))
                .sslContext(sslContext)
                .sslParameters(sslParameters)
                .build();
    }

    public static HttpHandlerBuilder builder() {
        return new HttpHandlerBuilder();
    }

    /**
     * The 3xx statuses this handler's follow loop acts on — {@code 301}, {@code 302}, {@code 303},
     * {@code 307} and {@code 308} — exposed as the single definition of that set.
     * <p>
     * A caller taking the raw {@link #createHttpClient()} route observes 3xx responses itself and
     * owns deciding which of them name a next hop; this accessor is what lets that decision agree
     * with {@link #send(HttpRequest, HttpResponse.BodyHandler)}'s rather than restate it. Test
     * fixtures read it for the same reason: a fixture that re-declared the set would keep passing
     * against a stale one after the production set changed.
     * <p>
     * A status being in this set is necessary but not sufficient for a hop to be followed — the
     * response must also carry a non-blank, parseable {@code Location} that
     * {@link #getRedirectPolicy()} permits.
     *
     * @return the followable statuses, unmodifiable
     */
    public static Set<Integer> followableStatusCodes() {
        return FOLLOWABLE_STATUS_CODES;
    }

    /**
     * Creates a pre-configured {@link HttpRequest.Builder} for the URI contained in this handler.
     * The builder is configured with the read timeout from this handler, as the request timeout of
     * the JDK request. This is the only place the read timeout is applied; see
     * <a href="#read-timeout">What the read timeout covers</a> for the part of an exchange it bounds.
     *
     * @return A pre-configured {@link HttpRequest.Builder}
     * @throws IllegalArgumentException if the JDK client cannot send to the URI, because it names no
     *                                  host or one the client does not accept, such as
     *                                  {@code my_host}. The message names the URI without query
     *                                  string, fragment and user information
     */
    public HttpRequest.Builder requestBuilder() {
        HttpRequest.Builder builder = HttpRequest.newBuilder();
        try {
            builder.uri(uri);
        } catch (IllegalArgumentException ignored) {
            // Not kept as the cause: its message quotes the complete URI.
            throw new IllegalArgumentException("Unsupported URI " + targetForMessage(uri.toString())
                    + ": it names no host the HTTP client accepts");
        }
        return builder.timeout(Duration.ofSeconds(readTimeoutSeconds));
    }

    /**
     * Creates a pre-configured {@link HttpHandlerBuilder} with the same configuration as this handler.
     * The builder is configured with the connection timeout, read timeout and sslContext from this handler.
     *
     * <p>This method allows creating a new builder based on the current handler's configuration,
     * which can be used to create a new handler with modified URL.</p>
     *
     * <p>A context this handler <em>derived</em> for itself is re-injected through the
     * package-private {@link HttpHandlerBuilder#derivedSslContext(SSLContext, boolean)} seam, so it
     * does not become "caller-supplied" on the returned builder. This is what lets a handler built
     * with {@code verifyHostname(false)} round-trip through {@code asBuilder().build()} without
     * tripping the mutual-exclusion rejection. A context that genuinely came from the caller is
     * re-injected through {@link HttpHandlerBuilder#sslContext(SSLContext)} and keeps that
     * provenance.</p>
     * <p>The handler's resolved TLS-floor provider is carried over the same way, through the
     * package-private {@link HttpHandlerBuilder#derivedTlsVersions(SecureSSLContextProvider)} seam:
     * a handler always holds a provider (defaulted when the caller set none), so re-injecting it
     * through the public {@link HttpHandlerBuilder#tlsVersions(SecureSSLContextProvider)} would make
     * every round-tripped builder look as if the caller had configured a TLS floor, and
     * {@code asBuilder().url("http://...").build()} would be rejected for a setting the caller never
     * made.</p>
     * <p>The re-injected derived context also carries whether it is <em>hostname-relaxed</em> — i.e.
     * whether this handler itself was built with {@code verifyHostname(false)}. {@link
     * HttpHandlerBuilder#build()} consults that flag to refuse silently reusing a relaxed context for
     * a handler that flips {@code verifyHostname} back to {@code true} on the returned builder: see
     * {@link HttpHandlerBuilder#build()} for the mechanism.</p>
     *
     * @return A pre-configured {@link HttpHandlerBuilder} with the same timeouts as this handler
     */
    public HttpHandlerBuilder asBuilder() {
        HttpHandlerBuilder handlerBuilder = builder()
                .connectionTimeoutSeconds(connectionTimeoutSeconds)
                .readTimeoutSeconds(readTimeoutSeconds)
                .derivedTlsVersions(secureSSLContextProvider)
                .allowInsecureHttp(allowInsecureHttp)
                .verifyHostname(verifyHostname)
                .redirectPolicy(redirectPolicy);
        return sslContextCallerSupplied
                ? handlerBuilder.sslContext(sslContext)
                : handlerBuilder.derivedSslContext(sslContext, !verifyHostname);
    }

    /**
     * Sends {@code request} through this handler's client, following redirect hops that
     * {@link #getRedirectPolicy()} permits.
     * <p>
     * Each hop is revalidated <em>before</em> it is requested: the policy sees the current URI and
     * the resolved target and either permits the hop or names why it is refused. The underlying
     * {@link HttpClient} is always configured with {@link HttpClient.Redirect#NEVER}, so no hop is
     * ever taken without passing through the policy first.
     * </p>
     * <p>
     * Only {@code 301}, {@code 302}, {@code 303}, {@code 307} and {@code 308} are followed, and only
     * when the response carries a non-blank {@code Location}. Every other response — including a
     * {@code 300}, {@code 304}, {@code 305} or {@code 306}, and a followable status with no usable
     * {@code Location} — is returned verbatim. A {@code Location} that is present and non-blank but
     * not a parseable URI reference is refused
     * ({@link RedirectPolicy.RedirectRefusal#MALFORMED_LOCATION}), never surfaced as the URI parser's
     * own {@link IllegalArgumentException}.
     * </p>
     *
     * @param <R>         the response body type
     * @param request     the request to send; its URI is the first hop's origin
     * @param bodyHandler the body handler applied to the terminal response only. An intermediate
     *                    hop's body is never handed to it: that body is drained and discarded before
     *                    the next hop is issued, so a streaming handler such as
     *                    {@link HttpResponse.BodyHandlers#ofInputStream()} cannot leak the
     *                    intermediate hop's connection. A followable status carrying no usable
     *                    {@code Location} is <em>not</em> an intermediate hop — it is terminal, and
     *                    its body reaches this handler
     * @return the terminal response, never a followed redirect
     * @throws RedirectNotAllowedException if a hop is refused by the policy, if the {@code Location}
     *                                     is unparseable, or if the hop budget
     *                                     ({@link RedirectPolicy#getMaxHops()}) is exhausted
     * @throws IOException                 if an I/O error occurs on any hop
     * @throws InterruptedException        if the calling thread is interrupted
     * @since 2.2
     */
    public <R> HttpResponse<R> send(HttpRequest request, HttpResponse.BodyHandler<R> bodyHandler)
            throws IOException, InterruptedException {
        HttpRequest current = request;
        HttpResponse.BodyHandler<R> hopHandler = discardingIntermediateBodies(bodyHandler);
        int hopsFollowed = 0;
        while (true) {
            HttpResponse<R> response = httpClient.send(current, hopHandler);
            HttpRequest next = nextHop(current, response, hopsFollowed);
            if (next == null) {
                return response;
            }
            current = next;
            hopsFollowed++;
        }
    }

    /**
     * Asynchronous counterpart of {@link #send(HttpRequest, HttpResponse.BodyHandler)}, applying the
     * same revalidating hop policy.
     * <p>
     * A refused hop completes the returned future exceptionally with a
     * {@link RedirectNotAllowedException} (wrapped in a {@link java.util.concurrent.CompletionException}
     * by the {@link CompletableFuture} contract, which
     * {@code HttpErrorCategory.fromException} unwraps).
     * </p>
     * <p>
     * The returned future is cancellable, and cancelling it reaches the exchange on every hop: the
     * JDK request of the hop in flight is cancelled, and a redirect whose hop has ended is not
     * followed any more. A hop that is being submitted at the very moment of the cancellation may
     * still go out; it is cancelled as soon as it has been submitted. For a cancelled request the JDK client closes the connection (HTTP/1.1) or resets the stream (HTTP/2), without
     * a guarantee about the moment. This holds while the body handler is still receiving the
     * response body, so it is what lets a caller give up on a body that stalls after the headers. A
     * body handler that hands out a stream, such as
     * {@link HttpResponse.BodyHandlers#ofInputStream()}, completes the future with the headers;
     * there is nothing left to cancel then, and the caller closes the stream.
     * </p>
     * <p>
     * What ends the exchange depends on the future it is done to:
     * </p>
     * <ul>
     *   <li><b>The returned future.</b> Every completion of it ends the request in flight, not only
     *       a cancellation: {@code cancel(..)} with either argument, {@code complete(..)},
     *       {@code completeExceptionally(..)}, and so {@code orTimeout(..)} and
     *       {@code completeOnTimeout(..)} as well.</li>
     *   <li><b>A stage derived from it</b>, directly or over further stages, such as the result of
     *       {@code thenApply}, {@code thenCompose}, {@code handle} or {@code copy}:
     *       {@code cancel(true)} ends the exchange in the same way, as it does for a stage derived
     *       from the future of the JDK client. It ends the exchange for every other stage derived
     *       from the same future too. {@code cancel(false)} and every other completion of a derived
     *       stage complete that stage only, and the request runs on. A stage that is done,
     *       cancelled with {@code cancel(false)} included, stays out of it for good: a later
     *       {@code cancel(true)} on it changes nothing.</li>
     * </ul>
     * <p>
     * A derived stage is one this future, or a stage derived from it, created: the result of a
     * method called on it. A stage that only takes this future as an argument, such as
     * {@code other.thenCombine(future, ..)}, {@code CompletableFuture.allOf(future)} or
     * {@code anyOf(future)}, is derived from the other future, and so is the future of
     * {@code minimalCompletionStage().toCompletableFuture()}; none of them passes a cancellation
     * on. Once the exchange is done, a cancellation of a derived stage has nothing left to end.
     * </p>
     * <p>
     * {@code cancel(true)} on a derived stage completes that stage first, which runs what is
     * chained to it on the calling thread, and cancels the exchange after that. What is chained to
     * a derived stage must therefore not block, and above all not wait for the returned future:
     * the exchange is told to stop only once it has returned.
     * </p>
     * <pre>{@code
     * CompletableFuture<String> body = handler
     *     .sendAsync(handler.requestBuilder().GET().build(), HttpResponse.BodyHandlers.ofString())
     *     .thenApply(HttpResponse::body);
     * // Gives up on the exchange, on whichever hop it is
     * body.cancel(true);
     * }</pre>
     *
     * @param <R>         the response body type
     * @param request     the request to send; its URI is the first hop's origin
     * @param bodyHandler the body handler applied to the terminal response only. An intermediate
     *                    hop's body is never handed to it: that body is drained and discarded before
     *                    the next hop is issued, so a streaming handler such as
     *                    {@link HttpResponse.BodyHandlers#ofInputStream()} cannot leak the
     *                    intermediate hop's connection. A followable status carrying no usable
     *                    {@code Location} is <em>not</em> an intermediate hop — it is terminal, and
     *                    its body reaches this handler
     * @return a future completing with the terminal response, never with a followed redirect
     * @since 2.2
     */
    public <R> CompletableFuture<HttpResponse<R>> sendAsync(HttpRequest request, HttpResponse.BodyHandler<R> bodyHandler) {
        CompletableFuture<HttpResponse<R>> exchange = ExchangeFuture.ofExchange();
        // Holds a finished future until the first hop is published, so there is always one to cancel.
        AtomicReference<CompletableFuture<?>> inFlight = new AtomicReference<>(
                CompletableFuture.completedFuture(null));
        // Completing the exchange in any way, a cancellation included, tears down the hop that is
        // still running. After a normal completion that hop is done and the cancel changes nothing.
        exchange.whenComplete((ignoredResult, ignoredFailure) -> inFlight.get().cancel(true));
        sendAsyncHop(new AsyncExchange<>(exchange, inFlight, discardingIntermediateBodies(bodyHandler)), request, 0);
        return exchange;
    }

    /**
     * The future of one asynchronous exchange, and every stage derived from it.
     * <p>
     * A stage derived from a plain {@link CompletableFuture} does not pass a cancellation on to the
     * future it came from. The future the JDK client returns does, for {@code cancel(true)}, and a
     * caller of {@link #sendAsync(HttpRequest, HttpResponse.BodyHandler)} may hold a derived stage
     * only. So every stage created from this future is of this class and can reach the future of
     * the exchange: its {@code cancel(true)} cancels that future, whose completion in turn cancels
     * the hop in flight. {@code cancel(false)} and any other completion of a derived stage stay
     * with that stage, as they do for the JDK client, and so does a {@code cancel(true)} on a
     * stage that is done already: only the cancellation that ends a stage reaches the exchange.
     * <p>
     * The stages reach the exchange through one shared reference, which the exchange empties when
     * it is done. A derived stage that outlives the exchange therefore does not keep the response
     * reachable, and its cancellation has nothing left to cancel.
     *
     * @param <T> the result type of the stage
     */
    private static final class ExchangeFuture<T> extends CompletableFuture<T> {

        /** Holds the future of the exchange until that is done; shared with every derived stage. */
        private final AtomicReference<@Nullable CompletableFuture<?>> exchange;

        private ExchangeFuture(AtomicReference<@Nullable CompletableFuture<?>> exchange) {
            this.exchange = exchange;
        }

        /** Creates the future of an exchange, which empties the shared reference when it is done. */
        private static <T> CompletableFuture<T> ofExchange() {
            AtomicReference<@Nullable CompletableFuture<?>> reference = new AtomicReference<>();
            ExchangeFuture<T> root = new ExchangeFuture<>(reference);
            reference.set(root);
            root.whenComplete((ignoredResult, ignoredFailure) -> reference.set(null));
            return root;
        }

        @Override
        public <U> CompletableFuture<U> newIncompleteFuture() {
            return new ExchangeFuture<>(exchange);
        }

        @Override
        public boolean cancel(boolean mayInterruptIfRunning) {
            // A cancellation is a completion with a CancellationException, and this is how
            // CompletableFuture.cancel completes. Its own answer is true for a stage that was
            // cancelled before as well, by another thread at this very moment included; the
            // answer here is true for the one call that ended the stage, and only that one may
            // reach the exchange: a stage that was ended before has given the exchange up or
            // left it running already.
            // This stage first: cancelling the exchange completes its dependents, and a stage the
            // exchange completed before its own cancellation would not report itself as cancelled.
            if (isDone() || !completeExceptionally(new CancellationException())) {
                // Done before, or ended by another thread at this moment: the answer of the JDK
                // for a finished stage, and nothing reaches the exchange.
                return super.cancel(mayInterruptIfRunning);
            }
            // Empty once the exchange is done. It can still name this future, when this is the
            // future of the exchange and another thread is completing it: nothing is left to
            // cancel then.
            CompletableFuture<?> running = exchange.get();
            if (mayInterruptIfRunning && running != null && running != this) {
                running.cancel(true);
            }
            return true;
        }
    }

    /**
     * What every hop of one asynchronous exchange shares.
     *
     * @param <R>        the response body type
     * @param result     the caller-facing future, completed with the terminal response or the failure
     * @param inFlight   the hop a completion of {@code result} must cancel
     * @param hopHandler the body handler, already wrapped by
     *                   {@link #discardingIntermediateBodies(HttpResponse.BodyHandler)}
     */
    private record AsyncExchange<R>(CompletableFuture<HttpResponse<R>> result,
    AtomicReference<CompletableFuture<?>> inFlight, HttpResponse.BodyHandler<R> hopHandler) {
    }

    /**
     * Recursive async hop step: send, then either complete the exchange with the terminal response
     * or issue the next hop from the completion callback. Recursion from the callback rather than
     * iteration keeps the whole chain non-blocking.
     * <p>
     * Each hop is published in {@link AsyncExchange#inFlight()} before its outcome is awaited, so a
     * cancellation of the caller-facing future, or of a stage derived from it (see
     * {@link ExchangeFuture}), reaches the request that is running at that moment.
     * Composing the hops with {@code thenCompose} would not do that for every hop: a future derived
     * from the one the JDK client returns passes a cancellation on to the request it was created
     * for, which is the first hop, and not to a hop issued later. The exchange may have been
     * completed before the hop was published, in which case its completion callback has already run
     * and could not see this hop; the check after the publication closes that window.
     */
    private <R> void sendAsyncHop(AsyncExchange<R> exchange, HttpRequest request, int hopsFollowed) {
        CompletableFuture<HttpResponse<R>> hop = httpClient.sendAsync(request, exchange.hopHandler());
        exchange.inFlight().set(hop);
        if (exchange.result().isDone()) {
            hop.cancel(true);
        }
        // The stage thenAccept returns fails both when the hop failed and when continueAfterHop
        // threw - a refusal raised by nextHop, or a next hop that could not be started - so every
        // failure reaches the exchange and none is lost in a callback whose result nobody reads.
        // A dependent stage reports each of them as a CompletionException around the cause, which
        // is the shape the caller-facing future has always had.
        hop.thenAccept(response -> continueAfterHop(exchange, request, response, hopsFollowed))
                .exceptionally(throwable -> {
                    exchange.result().completeExceptionally(throwable);
                    return null;
                });
    }

    /** Completes the exchange with a terminal response, or issues the next hop. */
    private <R> void continueAfterHop(AsyncExchange<R> exchange, HttpRequest request, HttpResponse<R> response,
            int hopsFollowed) {
        HttpRequest next = nextHop(request, response, hopsFollowed);
        if (next == null) {
            exchange.result().complete(response);
        } else if (!exchange.result().isDone()) {
            // An exchange that has ended meanwhile, by a cancellation above all, follows no redirect.
            sendAsyncHop(exchange, next, hopsFollowed + 1);
        }
    }

    /**
     * Wraps a caller-supplied body handler so an <em>intermediate</em> hop's body is drained and
     * discarded instead of being materialized through the caller's handler.
     * <p>
     * Without this, a streaming handler such as {@link HttpResponse.BodyHandlers#ofInputStream()}
     * would produce an {@code InputStream} for every 3xx the loop then follows and throws away
     * unread. Nothing ever consumes or closes those streams, so each one pins the underlying
     * connection for as long as the client's pool holds it. Replacing the handler for intermediate
     * hops with {@link HttpResponse.BodySubscribers#replacing(Object)} — which reads the body to
     * completion and drops it — releases the connection at the moment the hop is left behind. The
     * discarded response's {@code body()} is {@code null}, which is unobservable: an intermediate
     * response is never returned to the caller.
     * <p>
     * The predicate is applied to the {@link HttpResponse.ResponseInfo} the JDK offers <em>before</em>
     * the body is read, so the decision is made in time to avoid materializing it at all.
     *
     * @param <R>         the response body type
     * @param bodyHandler the caller's handler, applied unchanged to the terminal response
     * @return a handler that discards intermediate hop bodies and delegates for terminal responses
     */
    private static <R> HttpResponse.BodyHandler<R> discardingIntermediateBodies(
            HttpResponse.BodyHandler<R> bodyHandler) {
        return responseInfo -> isIntermediateHop(responseInfo)
                ? HttpResponse.BodySubscribers.<R>replacing(null)
                : bodyHandler.apply(responseInfo);
    }

    /**
     * Whether {@code responseInfo} describes a hop the follow loop will leave behind — i.e. whether
     * {@link #nextHop(HttpRequest, HttpResponse, int)} will treat it as a redirect to act on rather
     * than as the terminal response.
     * <p>
     * This mirrors {@code nextHop}'s own two "is this a redirect at all?" conditions exactly: a
     * status in {@link #FOLLOWABLE_STATUS_CODES} carrying a non-blank {@code Location}. It
     * deliberately stops there. Whether the hop is then <em>followed</em> (permitted), or refused
     * with a {@link RedirectNotAllowedException} (cross-origin, downgrade, malformed target,
     * exhausted budget), makes no difference here: on both routes the response is discarded rather
     * than returned, so its body must not reach the caller's handler either way. Conversely a
     * followable status <em>without</em> a usable {@code Location} is terminal per {@code nextHop},
     * so its body must still reach the caller.
     *
     * @param responseInfo the status and headers of the response about to be read
     * @return {@code true} when this response is an intermediate hop whose body must be discarded
     */
    private static boolean isIntermediateHop(HttpResponse.ResponseInfo responseInfo) {
        return FOLLOWABLE_STATUS_CODES.contains(responseInfo.statusCode())
                && !MoreStrings.isBlank(responseInfo.headers().firstValue(HEADER_LOCATION).orElse(null));
    }

    /**
     * Decides whether {@code response} is a hop worth following and, when it is, builds the request
     * for it. Shared by the synchronous loop and the asynchronous recursion so both apply exactly
     * one hop policy.
     *
     * @param request       the request that produced {@code response}
     * @param response      the response to inspect
     * @param hopsFollowed  how many hops have already been followed on this chain
     * @return the request for the next hop, or {@code null} when {@code response} is terminal
     * @throws RedirectNotAllowedException if the {@code Location} is unparseable, the policy refuses
     *                                     the hop, or the budget is exhausted
     */
    private @Nullable HttpRequest nextHop(HttpRequest request, HttpResponse<?> response, int hopsFollowed) {
        if (!FOLLOWABLE_STATUS_CODES.contains(response.statusCode())) {
            return null;
        }
        Optional<String> location = response.headers().firstValue(HEADER_LOCATION)
                .filter(value -> !MoreStrings.isBlank(value));
        if (location.isEmpty()) {
            // A followable status is not required to carry a usable Location; without one there is
            // no target to validate, so the response surfaces verbatim.
            return null;
        }
        URI currentUri = request.uri();
        URI target = resolveTarget(currentUri, location.get());

        // The policy is consulted before the hop counter: a refused target is reported as the
        // refusal it is, never masked as an exhausted budget.
        Optional<RedirectPolicy.RedirectRefusal> refusal = redirectPolicy.refuse(currentUri, target);
        if (refusal.isPresent()) {
            throw new RedirectNotAllowedException(currentUri, target, refusal.get());
        }
        if (hopsFollowed >= redirectPolicy.getMaxHops()) {
            // No single target is at fault, so the refusal names none.
            throw new RedirectNotAllowedException(currentUri, null, RedirectPolicy.RedirectRefusal.TOO_MANY_HOPS);
        }
        return rebuildForHop(request, currentUri, target, response.statusCode());
    }

    /**
     * Resolves the {@code Location} value of a followable response against the hop that produced it.
     * <p>
     * {@code Location} is remote-controlled and is not guaranteed to be a syntactically valid URI
     * reference. {@link URI#resolve(String)} answers a malformed one with a raw
     * {@link IllegalArgumentException}, which is not part of this class's contract, so the value is
     * parsed first and the parse failure is converted into the same
     * {@link RedirectNotAllowedException} refusal every other rejected hop raises: the current URI
     * as {@code from}, no {@code to} (none was ever resolved),
     * and {@link RedirectPolicy.RedirectRefusal#MALFORMED_LOCATION} as the reason. Behaviour is
     * unchanged in substance — the hop is not taken either way — but the failure is now typed,
     * classifies as the non-retryable {@code CONFIGURATION_ERROR}, and carries the offending value,
     * without its query string, bounded in length and with control characters neutralized via
     * {@link #targetForMessage(String)} before it is embedded in the message.
     * <p>
     * The parse failure is not the cause of the refusal: it quotes the complete value, and a stack
     * trace prints the message of every cause. The message names what the failure adds, the parser's
     * reason and the index it found it at.
     *
     * @param currentUri the URI the redirect response was received from
     * @param location   the non-blank {@code Location} header value
     * @return the resolved absolute target
     * @throws RedirectNotAllowedException if {@code location} is not a parseable URI reference
     */
    private static URI resolveTarget(URI currentUri, String location) {
        try {
            return currentUri.resolve(new URI(location));
        } catch (URISyntaxException e) {
            throw new RedirectNotAllowedException(currentUri, null,
                    RedirectPolicy.RedirectRefusal.MALFORMED_LOCATION,
                    "Refusing to follow redirect from " + targetForMessage(currentUri.toString())
                            + ": malformed Location '" + targetForMessage(location) + "': "
                            + RedirectPolicy.RedirectRefusal.MALFORMED_LOCATION + " (" + reasonOf(e) + ")");
        }
    }

    /**
     * What a parse failure of {@link URI} says about the input without quoting it.
     *
     * @param failure the parse failure, whose own message holds the complete input
     * @return the reason of the parser, a fixed text of the JDK, and the index in the input where
     *         the parser gave one
     */
    private static String reasonOf(URISyntaxException failure) {
        return failure.getIndex() < 0 ? failure.getReason()
                : failure.getReason() + " at index " + failure.getIndex();
    }

    /** The {@code uri} of {@code toString}, which a caller may write to a log. */
    @ToString.Include(name = "uri", rank = 1)
    private String uriForToString() {
        return targetForMessage(uri.toString());
    }

    /**
     * Neutralizes a remote-controlled value before it is spliced into an exception message, a log
     * record or the message of a failure result. Bounds the value's length — appending
     * {@value #TRUNCATION_MARKER} when it is cut, so a reader can tell the value was truncated rather
     * than reading one that quietly ends early — and replaces with a single visible placeholder every
     * character that can reshape what a reader of the line sees, so unbounded, unescaped external
     * content can never shape a log line's structure or size:
     * <ul>
     *   <li>every C0 and C1 control character and DEL (including ESC, BEL, CR, LF and TAB);</li>
     *   <li>the Unicode line and paragraph separators U+2028 and U+2029, which a viewer breaks a
     *       line at as it does at LF;</li>
     *   <li>the bidirectional controls U+061C, U+200E, U+200F, U+202A to U+202E and U+2066 to
     *       U+2069, which reorder the text shown around them;</li>
     *   <li>a surrogate without its other half, which no encoding of the line can carry.</li>
     * </ul>
     * The cut never falls between the two halves of a surrogate pair: a supplementary character
     * that would straddle it is left out whole.
     * <p>
     * Zero-width characters (U+200B to U+200D, U+2060 and U+FEFF) are not replaced. They neither
     * break nor reorder a line, and U+200C and U+200D are part of the spelling of some languages and
     * of composed emoji. They are invisible, though: two values that read alike can differ in them,
     * so the result is a text to read and not one to compare.
     *
     * <p>
     * Public so that every part of the client that reports the text of a failed exchange uses one
     * definition: this class and {@link RedirectNotAllowedException} for the redirect refusals, and
     * {@code ETagAwareHttpAdapter} for the log records HTTP-108, HTTP-114, HTTP-200 and HTTP-201 and
     * the message of the failure result. The neutralization logic is also directly unit-testable,
     * which matters because the JDK {@code HttpClient} collapses an embedded {@code TAB} in a received
     * header value to a single space before this class ever sees it (RFC 7230 optional-whitespace
     * folding), so a real {@code Location} header cannot carry a control character through the wire
     * for an end-to-end assertion — see {@code HttpHandlerRedirectTest}.
     *
     * <pre>{@code
     * // "Connection reset?? by peer" - ESC and LF replaced, at most 256 characters kept
     * String safe = HttpHandler.sanitizeForMessage(exception.getMessage());
     * }</pre>
     *
     * @param value the untrusted value to neutralize; {@code null} — an exception without a message —
     *              is reported as the text {@code "null"}
     * @return the sanitized value, safe to embed verbatim in a message
     * @since 3.4
     */
    public static String sanitizeForMessage(@Nullable String value) {
        String text = String.valueOf(value);
        int end = Math.min(text.length(), MAX_SANITIZED_VALUE_LENGTH);
        boolean truncated = end < text.length();
        if (truncated && Character.isHighSurrogate(text.charAt(end - 1)) && Character.isLowSurrogate(text.charAt(end))) {
            end--;
        }
        StringBuilder sanitized = new StringBuilder(end + TRUNCATION_MARKER.length());
        int index = 0;
        while (index < end) {
            int codePoint = text.codePointAt(index);
            if (reshapesALine(codePoint)) {
                sanitized.append(NEUTRALIZED_CHARACTER_PLACEHOLDER);
            } else {
                sanitized.appendCodePoint(codePoint);
            }
            index += Character.charCount(codePoint);
        }
        return truncated ? sanitized.append(TRUNCATION_MARKER).toString() : sanitized.toString();
    }

    /**
     * Whether a code point changes how the text around it is laid out for a reader, or cannot be
     * written at all: a control character, a Unicode line or paragraph separator, a bidirectional
     * control, or a surrogate that {@link String#codePointAt(int)} found without its other half.
     *
     * @param codePoint the code point to judge
     * @return {@code true} when {@link #sanitizeForMessage(String)} replaces it
     */
    private static boolean reshapesALine(int codePoint) {
        return Character.isISOControl(codePoint)
                || codePoint == 0x2028 || codePoint == 0x2029
                || codePoint == 0x061C || codePoint == 0x200E || codePoint == 0x200F
                || (codePoint >= 0x202A && codePoint <= 0x202E)
                || (codePoint >= 0x2066 && codePoint <= 0x2069)
                || (codePoint >= Character.MIN_SURROGATE && codePoint <= Character.MAX_SURROGATE);
    }

    /**
     * Prepares a request or redirect target for a message or a log record: the query string, the
     * fragment and the user information are left out, and the rest passes through
     * {@link #sanitizeForMessage(String)}.
     * <p>
     * A query string is where a target carries what must not reach a log — an access token, a
     * signature, a session identifier — and a redirect target is chosen by the remote peer. The
     * fragment goes with the query because an OAuth implicit-flow redirect carries its token there,
     * and the user information ({@code user:password@}) is a credential by definition. Scheme, host,
     * port and path are enough to tell which hop a message is about. The exception that reports a
     * refusal still returns the complete URIs from its accessors.
     * <p>
     * User information can only be told from the rest inside an authority, which {@code //} opens
     * right behind the scheme or, in a target without one, at its start, and which the next
     * {@code /} ends; a doubled slash further on is part of a path. A blank or another character in
     * front of the scheme, which makes the target no URI, does not hide the authority. Where the
     * authority is not certain and an {@code @} follows, what stands before the {@code @} may be a
     * credential, and the target is named only as far as it is certain:
     * <ul>
     *   <li>A target with a scheme and no authority - an opaque URI such as
     *       {@code mailto:someone@example.org}, or a URI whose authority lost a slash, such as
     *       {@code https:/user:password@host/path} - is named by its scheme alone where it holds
     *       an {@code @}, its query and fragment included. Without an {@code @}, as in
     *       {@code urn:isbn:0451450523}, it is named as it is.</li>
     *   <li>A target that neither starts with a scheme nor has an authority is named by what stands
     *       behind its last {@code @}: {@code host/x} of {@code " https:user:password@host/x"},
     *       whose leading blank keeps it from having a scheme, and {@code b.example} of the relative
     *       {@code /path/a@b.example}. Where that {@code @} stands in the query or the fragment,
     *       nothing of the target is named. Without an {@code @} it is named as it is.</li>
     *   <li>A target whose authority is not certain is named by its opening alone, such as
     *       {@code https://}, where an {@code @} follows that authority, in the query or the
     *       fragment as well as in the path. It is not certain where it is empty
     *       ({@code http:///user:password@host/path}), where what it holds is no host with an
     *       optional port of digits - a blank or a control character in it, a letter outside ASCII,
     *       which a host has in its {@code xn--} form, or the start of a password with a
     *       {@code /} that was not escaped
     *       ({@code https://user:pa/ss@host/path}, {@code https://user:pa/s?s@host/path}) - where
     *       it holds an {@code @} already, which may be a part of the password as well
     *       ({@code https://user:p@ss/word@host/path}), and where a {@code ?} or {@code #} ends it
     *       and not a {@code /}, as that of such a password does
     *       ({@code https://user:pa#ss@host/path}).</li>
     * </ul>
     * What this cannot tell apart stays as it is. User information that reads as a host, or as a
     * host and a port, up to a {@code /} that was not escaped is taken for just that: the
     * {@code user:1234} of {@code https://user:1234/x@host/path}, and the {@code token} of
     * {@code https://token/x@host/path}. And the name in front of the first colon of a target
     * without {@code //} is taken for its scheme: the {@code user:} of {@code user:password@host}.
     *
     * @param target the target as text: a URI, or a {@code Location} value that did not parse as one
     * @return the target up to, and not including, its first {@code ?} or {@code #}, without the
     *         user information of its authority, sanitized; cut down to its scheme, to its
     *         opening or to what follows its last {@code @} in the cases above
     */
    static String targetForMessage(String target) {
        return sanitizeForMessage(withoutCredentialParts(target));
    }

    /** What {@link #targetForMessage(String)} keeps of a target, before it is sanitized. */
    private static String withoutCredentialParts(String target) {
        String withoutQuery = QUERY_OR_FRAGMENT.matcher(target).replaceFirst("");
        Matcher scheme = SCHEME.matcher(withoutQuery);
        boolean hasScheme = scheme.find();
        int opened = withoutQuery.indexOf("//");
        // An authority opens right behind the scheme and, in a target without one, at its start. A
        // doubled slash further on is part of a path.
        boolean opensAuthority = hasScheme ? opened == scheme.end()
                : opened >= 0 && IN_FRONT_OF_AUTHORITY.matcher(withoutQuery.substring(0, opened)).matches();
        if (opensAuthority) {
            return withoutUserInformation(target, withoutQuery, opened);
        }
        // No authority: nothing tells user information from the rest.
        int lastAt = target.lastIndexOf('@');
        if (lastAt < 0) {
            return withoutQuery;
        }
        if (hasScheme) {
            return scheme.group();
        }
        return lastAt < withoutQuery.length() ? withoutQuery.substring(lastAt + 1) : "";
    }

    /**
     * What is kept of a target with an authority.
     *
     * @param target       the target
     * @param withoutQuery the target up to its first {@code ?} or {@code #}
     * @param opened       where the {@code //} of the authority stands
     */
    private static String withoutUserInformation(String target, String withoutQuery, int opened) {
        int authorityStart = opened + 2;
        String opening = withoutQuery.substring(0, authorityStart);
        int pathStart = withoutQuery.indexOf('/', authorityStart);
        int authorityEnd = pathStart < 0 ? withoutQuery.length() : pathStart;
        String authority = withoutQuery.substring(authorityStart, authorityEnd);
        String host = authority.substring(authority.lastIndexOf('@') + 1);
        // Where user information was found and an @ follows, the @ found may be a part of the password.
        boolean certain = pathStart >= 0 && host.length() == authority.length()
                && HOST_AND_PORT.matcher(host).matches();
        // All of the target behind the authority counts, not its path alone: a password that holds
        // a / may hold a ? or a # as well.
        if (!certain && target.indexOf('@', authorityEnd) >= 0) {
            return opening;
        }
        return opening + host + withoutQuery.substring(authorityEnd);
    }

    /**
     * Rebuilds {@code request} for the next hop, applying the RFC 9110 method-and-body rules and the
     * policy's credential-forwarding verdict.
     * <p>
     * {@code 301} and {@code 302} rewrite to {@code GET} and drop the body <em>only</em> when the
     * request method is {@code POST} (RFC 9110 §15.4.2–§15.4.3, which sanction the rewrite for
     * historical reasons but limit it to {@code POST}); every other method keeps both its method and
     * its body. {@code 303} rewrites to {@code GET} and drops the body for every method except
     * {@code HEAD}, which RFC 9110 §15.4.4 preserves as {@code HEAD}. {@code 307} and {@code 308}
     * preserve both the method and the original body publisher. Whenever
     * the body is dropped, every {@linkplain #BODY_REPRESENTATION_HEADERS representation-metadata
     * header} describing it is dropped with it — not only {@code Content-Type} and
     * {@code Content-Length}, but also {@code Content-Encoding}, {@code Content-Language},
     * {@code Content-Location}, {@code Digest} and {@code Last-Modified}.
     * <p>
     * Whether {@code Authorization} and {@code Cookie} survive the hop is
     * {@link RedirectPolicy#forwardsCredentials(URI, URI)}'s verdict alone — this class performs no
     * origin arithmetic and holds no strategy branch of its own.
     */
    private HttpRequest rebuildForHop(HttpRequest request, URI currentUri, URI target, int statusCode) {
        String method = request.method();
        boolean preserveMethodAndBody = statusCode == 307 || statusCode == 308;
        // The method rewrite and the body drop are one decision rather than two conditions that can
        // drift apart: the body is discarded exactly when the method becomes GET.
        boolean rewriteToGet = !preserveMethodAndBody
                && (statusCode == 303 ? !METHOD_HEAD.equals(method) : METHOD_POST.equals(method));

        boolean forwardCredentials = redirectPolicy.forwardsCredentials(currentUri, target);
        BiPredicate<String, String> headerFilter = (name, value) -> {
            if (!forwardCredentials
                    && (HEADER_AUTHORIZATION.equalsIgnoreCase(name) || HEADER_COOKIE.equalsIgnoreCase(name))) {
                return false;
            }
            return !rewriteToGet || !BODY_REPRESENTATION_HEADERS.contains(name);
        };

        HttpRequest.Builder builder = HttpRequest.newBuilder(request, headerFilter).uri(target);
        if (rewriteToGet) {
            // GET() also clears the body publisher carried over from the original request.
            builder.GET();
        }
        return builder.build();
    }

    /**
     * Pings the URI using the HEAD method and returns the HTTP status code family.
     * <p>
     * Four failures are logged as a WARN and answered with {@link HttpStatusFamily#UNKNOWN} instead
     * of thrown: an I/O error, an interrupt, a refused redirect, and a URI the JDK client cannot
     * send to, for which {@link #requestBuilder()} throws an {@link IllegalArgumentException}.
     *
     * @return The HTTP status code family, or {@link HttpStatusFamily#UNKNOWN} if an error occurred
     */
    // Uses this handler's shared HttpClient and deliberately does not close it: the client's
    // lifetime is the handler's, released by HttpHandler#close().
    @SuppressWarnings("try")
    public HttpStatusFamily pingHead() {
        return pingWithMethod("HEAD", HttpRequest.BodyPublishers.noBody());
    }

    /**
     * Pings the URI using the GET method and returns the HTTP status code family.
     * <p>
     * Four failures are logged as a WARN and answered with {@link HttpStatusFamily#UNKNOWN} instead
     * of thrown: an I/O error, an interrupt, a refused redirect, and a URI the JDK client cannot
     * send to, for which {@link #requestBuilder()} throws an {@link IllegalArgumentException}.
     *
     * @return The HTTP status code family, or {@link HttpStatusFamily#UNKNOWN} if an error occurred
     */
    // Uses this handler's shared HttpClient and deliberately does not close it: the client's
    // lifetime is the handler's, released by HttpHandler#close().
    @SuppressWarnings("try")
    public HttpStatusFamily pingGet() {
        return pingWithMethod("GET", HttpRequest.BodyPublishers.noBody());
    }

    /**
     * Pings the URI using the specified HTTP method and returns the HTTP status code family.
     *
     * @param method The HTTP method to use (e.g., "HEAD", "GET")
     * @param bodyPublisher The body publisher to use for the request
     * @return The HTTP status code family, or {@link HttpStatusFamily#UNKNOWN} if an error occurred
     */
    // Uses this handler's shared HttpClient and deliberately does not close it: the client's
    // lifetime is the handler's, released by HttpHandler#close().
    @SuppressWarnings("try")
    private HttpStatusFamily pingWithMethod(String method, HttpRequest.BodyPublisher bodyPublisher) {
        HttpRequest.Builder builder;
        try {
            builder = requestBuilder();
        } catch (IllegalArgumentException ignored) {
            // Caught around requestBuilder() alone, which throws it for a URI the JDK client cannot
            // send to: an IllegalArgumentException from the exchange below is a programming error
            // and still shows. The message of the caught exception names the same target and adds
            // nothing, so the record carries neither that message nor the exception.
            LOGGER.warn(HttpLogMessages.WARN.HTTP_PING_UNSUPPORTED_URI, targetForMessage(uri.toString()));
            return HttpStatusFamily.UNKNOWN;
        }
        try {
            HttpRequest request = builder
                    .method(method, bodyPublisher)
                    .build();

            // Routed through send(...) rather than the raw client so a ping reports the terminal
            // status of a permitted redirect chain instead of the first 3xx on it.
            HttpResponse<Void> response = send(request, HttpResponse.BodyHandlers.discarding());
            return HttpStatusFamily.fromStatusCode(response.statusCode());
        } catch (RedirectNotAllowedException e) {
            URI refusedTarget = e.getTo();
            LOGGER.warn(HttpLogMessages.WARN.REDIRECT_REFUSED, targetForMessage(e.getFrom().toString()),
                    refusedTarget == null ? null : targetForMessage(refusedTarget.toString()), e.getReason());
            return HttpStatusFamily.UNKNOWN;
        } catch (IOException e) {
            LOGGER.warn(e, HttpLogMessages.WARN.HTTP_PING_IO_ERROR, targetForMessage(uri.toString()),
                    sanitizeForMessage(e.getMessage()));
            return HttpStatusFamily.UNKNOWN;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            LOGGER.warn(HttpLogMessages.WARN.HTTP_PING_INTERRUPTED, targetForMessage(uri.toString()),
                    sanitizeForMessage(e.getMessage()));
            return HttpStatusFamily.UNKNOWN;
        }
    }

    /**
     * Returns the configured {@link HttpClient} for making HTTP requests.
     * <p>
     * Despite the {@code create} prefix (retained for backward compatibility), this does not create
     * a new client per call: the client is created once during construction and this method returns
     * that same shared, thread-safe instance for every call.
     * </p>
     *
     * @return the shared {@link HttpClient} configured with SSL context and connection timeout
     */
    public HttpClient createHttpClient() {
        return httpClient;
    }

    /**
     * Releases the {@link HttpClient} this handler owns, shutting down its connection pool and
     * executor.
     * <p>
     * Delegates to {@link HttpClient#close()}, which initiates an orderly shutdown and blocks until
     * every request in flight <em>on that client</em> has completed. This handler — and any client
     * reference previously obtained from {@link #createHttpClient()} — is unusable afterwards.
     * </p>
     * <p>
     * Closing is idempotent: {@link HttpClient#close()} returns immediately once the client is
     * already shut down, so calling this method more than once is safe. A handler retained for the
     * lifetime of the JVM does not need to be closed; a short-lived one should be, ideally via
     * try-with-resources. Note that this closes only the client, not any adapter that borrows it.
     * </p>
     *
     * @since 2.2
     */
    @Override
    public void close() {
        httpClient.close();
    }

    /**
     * Builder for creating {@link HttpHandler} instances.
     */
    public static class HttpHandlerBuilder {
        private @Nullable URI uri;
        private @Nullable URL url;
        private @Nullable String urlString;
        private @Nullable SSLContext sslContext;
        private @Nullable SecureSSLContextProvider secureSSLContextProvider;
        private @Nullable Integer connectionTimeoutSeconds;
        private @Nullable Integer readTimeoutSeconds;
        private boolean allowInsecureHttp = false;
        private boolean verifyHostname = true;
        private boolean sslContextCallerSupplied = false;
        // True when the current secureSSLContextProvider was handed in through the public
        // tlsVersions(...) setter rather than re-injected by asBuilder(). build() rejects that
        // provenance on a cleartext http URI, exactly as it does for a caller-supplied sslContext.
        private boolean secureSSLContextProviderCallerSupplied = false;
        private @Nullable RedirectPolicy redirectPolicy;
        // True when the current (derived, non-caller-supplied) sslContext was produced by
        // createHostnameRelaxedSSLContext() on the handler asBuilder() cloned this builder from.
        // build() consults this to refuse silently reusing a relaxed context once verifyHostname
        // has been flipped back to true on this builder - see build() for the rationale.
        private boolean derivedSslContextRelaxed = false;

        /**
         * Sets the URI as a string.
         * <p>
         * <strong>Resolution precedence:</strong> the source used at {@link #build()} time is chosen
         * in the order {@code uri(URI)} &gt; {@code url(URL)} &gt; string form. The string form is a
         * single slot shared with {@link #url(String)}, so the last of {@code uri(String)} /
         * {@code url(String)} wins, and a typed {@code uri(URI)} or {@code url(URL)} set on the same
         * builder takes precedence over it.
         * </p>
         * <p>
         * <strong>Schemeless input:</strong> a string without a scheme resolves to {@code https://}.
         * This includes the {@code host:port} shorthand — {@code localhost:8443} resolves to
         * {@code https://localhost:8443}, not to a URI with scheme {@code localhost}.
         * </p>
         *
         * @param uriString The string representation of the URI.
         *                  Must not be null or empty.
         * @return This builder instance.
         * @throws IllegalArgumentException if the URI string is null, empty, or malformed
         *                                  (thrown during the {@link #build()} method execution,
         *                                  not by this setter method)
         */
        public HttpHandlerBuilder uri(String uriString) {
            this.urlString = uriString;
            return this;
        }

        /**
         * Sets the URI directly.
         * <p>
         * Note: If both URI and URL are set, the URI takes precedence.
         * </p>
         *
         * @param uri The URI to be used for HTTP requests.
         *            Must not be null.
         * @return This builder instance.
         */
        public HttpHandlerBuilder uri(URI uri) {
            this.uri = uri;
            return this;
        }

        /**
         * Sets the URL as a string.
         * <p>
         * Note: This method is provided for backward compatibility.
         * Consider using {@link #uri(String)} instead.
         * </p>
         * <p>
         * This shares a single string slot with {@link #uri(String)} (last call wins) and has the
         * lowest resolution precedence; see {@link #uri(String)} for the full ordering.
         * </p>
         * <p>
         * <strong>Schemeless input:</strong> a string without a scheme resolves to {@code https://},
         * including the {@code host:port} shorthand — {@code localhost:8443} resolves to
         * {@code https://localhost:8443}.
         * </p>
         *
         * @param urlString The string representation of the URL.
         *                  Must not be null or empty.
         * @return This builder instance.
         * @throws IllegalArgumentException if the URL string is null, empty, or malformed
         *                                  (thrown during the {@link #build()} method execution,
         *                                  not by this setter method)
         */
        public HttpHandlerBuilder url(String urlString) {
            this.urlString = urlString;
            return this;
        }

        /**
         * Sets the URL directly.
         * <p>
         * Note: This method is provided for backward compatibility.
         * Consider using {@link #uri(URI)} instead.
         * </p>
         * <p>
         * If both URI and URL are set, the URI takes precedence.
         * </p>
         *
         * @param url The URL to be used for HTTP requests.
         *            Must not be null.
         * @return This builder instance.
         */
        public HttpHandlerBuilder url(URL url) {
            this.url = url;
            return this;
        }

        /**
         * Sets the SSL context to use for HTTPS connections.
         * <p>
         * If not set, a default secure SSL context will be created.
         * </p>
         * <p>
         * Passing a non-null context marks it as <em>caller-supplied</em>, which is mutually
         * exclusive with {@link #verifyHostname(boolean) verifyHostname(false)} and makes
         * {@link #build()} reject that combination. Passing {@code null} clears both the context and
         * the caller-supplied claim.
         * </p>
         *
         * @param sslContext The SSL context to use.
         * @return This builder instance.
         */
        public HttpHandlerBuilder sslContext(@Nullable SSLContext sslContext) {
            this.sslContext = sslContext;
            this.sslContextCallerSupplied = sslContext != null;
            this.derivedSslContextRelaxed = false;
            return this;
        }

        /**
         * Re-injects an already-resolved SSL context without marking it caller-supplied.
         * <p>
         * This seam exists for {@link HttpHandler#asBuilder()}: the context it carries over was
         * <em>derived</em> by {@link HttpHandler} itself, not handed in by the caller, so it must not
         * assert the caller-supplied provenance that
         * {@link #verifyHostname(boolean) verifyHostname(false)} is rejected against. It is otherwise
         * identical to {@link #sslContext(SSLContext)}.
         * </p>
         * <p>
         * {@code relaxed} records whether the carried-over context is the hostname-relaxed context
         * produced by {@link SecureSSLContextProvider#createHostnameRelaxedSSLContext()} - i.e.
         * whether the source handler was built with {@code verifyHostname(false)}. {@link #build()}
         * uses this to detect a builder that has since flipped {@code verifyHostname} back to
         * {@code true}: reusing the relaxed context in that case would silently keep hostname
         * verification disabled on a handler that reports it as enabled, so {@link #build()} discards
         * the relaxed context instead of reusing it - see {@link #build()}.
         * </p>
         *
         * @param sslContext The already-resolved SSL context to carry over.
         * @param relaxed    {@code true} when {@code sslContext} is the hostname-relaxed context the
         *                   source handler was built with.
         * @return This builder instance.
         */
        HttpHandlerBuilder derivedSslContext(@Nullable SSLContext sslContext, boolean relaxed) {
            this.sslContext = sslContext;
            this.derivedSslContextRelaxed = relaxed;
            return this;
        }

        /**
         * Sets the TLS versions configuration.
         * <p>
         * Passing a non-null provider marks it as <em>caller-supplied</em>, which is mutually
         * exclusive with a cleartext {@code http://} URI and makes {@link #build()} reject that
         * combination: a cleartext handler establishes no TLS connection, so a TLS floor has
         * nothing to act on. Passing {@code null} clears both the provider and the caller-supplied
         * claim.
         * </p>
         *
         * @param secureSSLContextProvider The TLS versions configuration to use.
         * @return This builder instance.
         */
        public HttpHandlerBuilder tlsVersions(@Nullable SecureSSLContextProvider secureSSLContextProvider) {
            this.secureSSLContextProvider = secureSSLContextProvider;
            this.secureSSLContextProviderCallerSupplied = secureSSLContextProvider != null;
            return this;
        }

        /**
         * Re-injects an already-resolved TLS-floor provider without marking it caller-supplied.
         * <p>
         * This seam exists for {@link HttpHandler#asBuilder()}: the provider it carries over was
         * <em>resolved</em> by {@link HttpHandler} itself (a handler always holds one, defaulted
         * when the caller set none), not handed in by the caller, so it must not assert the
         * caller-supplied provenance that a cleartext {@code http://} URI is rejected against. It is
         * otherwise identical to {@link #tlsVersions(SecureSSLContextProvider)}.
         * </p>
         *
         * @param secureSSLContextProvider The already-resolved TLS-floor provider to carry over.
         * @return This builder instance.
         */
        HttpHandlerBuilder derivedTlsVersions(@Nullable SecureSSLContextProvider secureSSLContextProvider) {
            this.secureSSLContextProvider = secureSSLContextProvider;
            return this;
        }

        /**
         * Sets the connection timeout in seconds for HTTP requests.
         * <p>
         * If not set, a default timeout of 10 seconds will be used.
         * </p>
         *
         * @param connectionTimeoutSeconds The connection timeout in seconds.
         *                                Must be positive.
         * @return This builder instance.
         */
        public HttpHandlerBuilder connectionTimeoutSeconds(int connectionTimeoutSeconds) {
            this.connectionTimeoutSeconds = connectionTimeoutSeconds;
            return this;
        }

        /**
         * Sets the read timeout in seconds for HTTP requests.
         * <p>
         * If not set, a default timeout of 10 seconds will be used.
         * </p>
         * <p>
         * The value becomes the request timeout of every JDK request built by
         * {@link HttpHandler#requestBuilder()}. Up to Java 25 that bounds the wait for the response
         * headers only, so a call without a deadline can wait without end when the body stalls
         * after them; from Java 26 it bounds the body as well. It is never a bound for a whole
         * exchange with redirects, because every hop gets the full time. See
         * <a href="HttpHandler.html#read-timeout">What the read timeout covers</a>.
         * </p>
         *
         * @param readTimeoutSeconds The read timeout in seconds.
         *                          Must be positive.
         * @return This builder instance.
         */
        public HttpHandlerBuilder readTimeoutSeconds(int readTimeoutSeconds) {
            this.readTimeoutSeconds = readTimeoutSeconds;
            return this;
        }

        /**
         * Permits building a handler for a plaintext {@code http://} URI.
         * <p>
         * HTTPS is required by default (fail-secure): {@link #build()} rejects an {@code http://}
         * URI unless this flag is set. When enabled, a cleartext handler is built and a WARN is
         * logged recording the unencrypted connection. Schemes other than {@code http}/{@code https}
         * are always rejected. Default: {@code false}.
         * </p>
         *
         * @param allowInsecureHttp {@code true} to permit cleartext HTTP.
         * @return This builder instance.
         */
        public HttpHandlerBuilder allowInsecureHttp(boolean allowInsecureHttp) {
            this.allowInsecureHttp = allowInsecureHttp;
            return this;
        }

        /**
         * Controls whether the TLS hostname/endpoint-identification check is performed for HTTPS
         * connections. Default: {@code true}.
         * <p>
         * Setting this to {@code false} is a deliberate, narrowly scoped opt-in: the <strong>only</strong>
         * check that is skipped is the match between the peer certificate's identity (SAN / CN) and
         * the connected host. Certificate-chain trust against the JVM default trust store, validity
         * period, and algorithm constraints all remain fully enforced; revocation posture is
         * unchanged from whatever the JVM's default PKIX trust manager already applies (the JDK's
         * default PKIX configuration does not itself enable revocation checking) - see
         * {@link SecureSSLContextProvider#createHostnameRelaxedSSLContext()}. A WARN
         * ({@code HTTP-116}) is logged for every handler built this way.
         * </p>
         * <p>
         * The relaxation is confined to the default-trust-store context this class builds itself.
         * Combining {@code verifyHostname(false)} with a caller-supplied
         * {@link #sslContext(SSLContext)} is therefore rejected by {@link #build()} with
         * {@link IllegalArgumentException} - the relaxation cannot be silently applied to, or
         * silently dropped from, trust material this class does not own. A context that
         * {@link HttpHandler#asBuilder()} carries over from a handler's own derivation is not
         * caller-supplied and does not trip the rejection.
         * </p>
         *
         * @param verifyHostname {@code false} to skip TLS hostname verification.
         * @return This builder instance.
         */
        public HttpHandlerBuilder verifyHostname(boolean verifyHostname) {
            this.verifyHostname = verifyHostname;
            return this;
        }

        /**
         * Sets the egress host policy applied to every redirect hop the handler would follow.
         * <p>
         * This is the single seam through which all three redirect knobs are configured: the hop
         * bound ({@link RedirectPolicy.RedirectPolicyBuilder#maxHops(int)}), the host allowlist
         * ({@link RedirectPolicy.RedirectPolicyBuilder#allowedHosts(java.util.Collection)}), and the
         * credential-forwarding strategy
         * ({@link RedirectPolicy.RedirectPolicyBuilder#credentialForwarding(RedirectPolicy.CredentialForwarding)}).
         * There is no separate builder method for any of them.
         * </p>
         * <p>
         * Default: {@link RedirectPolicy#sameOrigin()} — same-origin hops are followed, every
         * cross-origin hop is refused, and {@code Authorization} / {@code Cookie} are stripped on any
         * non-same-origin hop. <strong>Credential forwarding across a cross-origin hop is opt-in</strong>:
         * it requires naming {@link RedirectPolicy.CredentialForwarding#FORWARD_TO_ALLOWLISTED} on a
         * policy that also allowlists the target host, and even then it changes no refusal verdict.
         * No strategy reaches a cleartext target: a hop to an {@code http} target carries neither
         * {@code Authorization} nor {@code Cookie} — see
         * {@link RedirectPolicy#forwardsCredentials(URI, URI)}.
         * </p>
         * <p>
         * Passing {@code null} <strong>restores the {@link RedirectPolicy#sameOrigin()} default</strong>
         * — it does not disable redirect validation, and it does not leave a forwarding strategy
         * previously set on this builder in force: the secure
         * {@link RedirectPolicy.CredentialForwarding#STRIP_ON_CROSS_ORIGIN} default is restored with it.
         * </p>
         *
         * @param redirectPolicy the policy to apply, or {@code null} to restore the same-origin default.
         * @return This builder instance.
         */
        public HttpHandlerBuilder redirectPolicy(@Nullable RedirectPolicy redirectPolicy) {
            this.redirectPolicy = redirectPolicy;
            return this;
        }

        /**
         * Builds a new {@link HttpHandler} instance with the configured parameters.
         *
         * @return A new {@link HttpHandler} instance.
         * @throws IllegalArgumentException If any parameter is invalid; if
         *                                  {@code verifyHostname(false)} is combined with a
         *                                  caller-supplied {@link #sslContext(SSLContext)}; or if a
         *                                  resolved cleartext {@code http} URI is combined with
         *                                  either a caller-supplied {@link #sslContext(SSLContext)}
         *                                  or {@code verifyHostname(false)} — an http handler
         *                                  establishes no TLS connection, so neither setting could
         *                                  take effect and neither is silently discarded.
         * @throws IllegalStateException    If the resolved URI cannot be converted to a
         *                                  {@link URL} — the URI is syntactically valid but names
         *                                  no protocol handler this JVM can resolve.
         */
        public HttpHandler build() {
            // The relaxation only applies to the default-trust-store context this class derives
            // itself; it must never be applied to (or silently dropped from) caller-owned trust
            // material. Keyed off the provenance flag, not off sslContext != null, so a context
            // asBuilder() re-injected via derivedSslContext(...) does not trip it.
            if (!verifyHostname && sslContextCallerSupplied) {
                throw new IllegalArgumentException("verifyHostname(false) cannot be combined with a "
                        + "caller-supplied sslContext(...); the hostname relaxation only applies to the "
                        + "default-trust-store context this builder derives. Either drop the custom "
                        + "sslContext(...) or keep verifyHostname(true).");
            }

            // Resolve the URI from the provided inputs. The result is bound to a local and threaded
            // through the rest of build() so the builder's own uri field is never mutated - a reused
            // builder therefore re-resolves from its current inputs instead of pinning the first result.
            URI resolvedUri = resolveUri();

            // Validate connection timeout
            int actualConnectionTimeoutSeconds = connectionTimeoutSeconds != null ?
                    connectionTimeoutSeconds : DEFAULT_CONNECTION_TIMEOUT_SECONDS;
            if (actualConnectionTimeoutSeconds <= 0) {
                throw new IllegalArgumentException("Connection timeout must be positive");
            }

            // Validate read timeout
            int actualReadTimeoutSeconds = readTimeoutSeconds != null ?
                    readTimeoutSeconds : DEFAULT_READ_TIMEOUT_SECONDS;
            if (actualReadTimeoutSeconds <= 0) {
                throw new IllegalArgumentException("Read timeout must be positive");
            }

            // Materialise the URL eagerly so build() is the single place a URI that names no
            // resolvable protocol handler is rejected; the handler then exposes url() without any
            // later failure path. URI.toURL() is the non-deprecated route (the URL constructors are
            // the deprecated ones).
            // At this point, resolvedUri is guaranteed to be non-null because resolveUri() either
            // returns a non-null URI or throws.
            URL verifiedUrl;
            try {
                verifiedUrl = resolvedUri.toURL();
            } catch (MalformedURLException | IllegalArgumentException | NullPointerException ignored) {
                // Not kept as the cause: its message quotes what it read as the port, which is the
                // start of a password where that holds a / that was not escaped.
                throw new IllegalStateException("Failed to convert URI to URL: " + targetForMessage(resolvedUri.toString())
                        + (resolvedUri.isAbsolute() ? ": unknown scheme or invalid port" : ": it has no scheme"));
            }

            // A null policy restores the same-origin default rather than disabling validation, so a
            // forwarding strategy set earlier on this builder cannot survive redirectPolicy(null).
            RedirectPolicy resolvedRedirectPolicy = redirectPolicy != null ? redirectPolicy : RedirectPolicy.sameOrigin();

            // Fail-secure scheme policy: HTTPS is required; http is opt-in; anything else is rejected.
            String scheme = resolvedUri.getScheme();
            if ("https".equalsIgnoreCase(scheme)) {
                return buildHttpsHandler(resolvedUri, verifiedUrl, actualConnectionTimeoutSeconds,
                        actualReadTimeoutSeconds, resolvedRedirectPolicy);
            }
            if ("http".equalsIgnoreCase(scheme)) {
                return buildCleartextHandler(resolvedUri, verifiedUrl, actualConnectionTimeoutSeconds,
                        actualReadTimeoutSeconds, resolvedRedirectPolicy);
            }
            throw new IllegalArgumentException("Unsupported URI scheme '" + sanitizeForMessage(scheme) + "' for "
                    + targetForMessage(resolvedUri.toString()) + "; only http and https are supported.");
        }

        /**
         * Builds the HTTPS handler for an already-resolved {@code https} URI: the TLS-floor provider
         * is defaulted, the {@link SSLContext} is resolved through
         * {@link #resolveHttpsSecureContext(SecureSSLContextProvider, URI)}, and the handler is
         * constructed with the TLS-shaped builder state carried through verbatim.
         *
         * @param resolvedUri                   the resolved {@code https} URI
         * @param verifiedUrl                   the {@link URL} materialised from {@code resolvedUri}
         * @param actualConnectionTimeoutSeconds the validated connection timeout
         * @param actualReadTimeoutSeconds      the validated read timeout
         * @param resolvedRedirectPolicy        the resolved redirect policy
         * @return the constructed HTTPS handler
         */
        private HttpHandler buildHttpsHandler(URI resolvedUri, URL verifiedUrl, int actualConnectionTimeoutSeconds,
                int actualReadTimeoutSeconds, RedirectPolicy resolvedRedirectPolicy) {
            // For HTTPS, create or validate SSL context and pin the enabled protocols
            SecureSSLContextProvider actualSecureSSLContextProvider = secureSSLContextProvider != null ?
                    secureSSLContextProvider : new SecureSSLContextProvider();
            SSLContext secureContext = resolveHttpsSecureContext(actualSecureSSLContextProvider, resolvedUri);
            return new HttpHandler(resolvedUri, verifiedUrl, secureContext, actualSecureSSLContextProvider,
                    actualConnectionTimeoutSeconds, actualReadTimeoutSeconds, allowInsecureHttp,
                    verifyHostname, sslContextCallerSupplied, resolvedRedirectPolicy);
        }

        /**
         * Builds the cleartext handler for an already-resolved {@code http} URI, enforcing the
         * cleartext opt-in and refusing the TLS-shaped settings that could never take effect on a
         * connection that establishes no TLS at all.
         *
         * @param resolvedUri                   the resolved {@code http} URI
         * @param verifiedUrl                   the {@link URL} materialised from {@code resolvedUri}
         * @param actualConnectionTimeoutSeconds the validated connection timeout
         * @param actualReadTimeoutSeconds      the validated read timeout
         * @param resolvedRedirectPolicy        the resolved redirect policy
         * @return the constructed cleartext handler
         * @throws IllegalArgumentException if cleartext HTTP was not opted into, or if the URI is
         *                                  combined with a caller-supplied {@link SSLContext},
         *                                  {@code verifyHostname(false)}, or a caller-supplied
         *                                  {@link SecureSSLContextProvider}
         */
        private HttpHandler buildCleartextHandler(URI resolvedUri, URL verifiedUrl, int actualConnectionTimeoutSeconds,
                int actualReadTimeoutSeconds, RedirectPolicy resolvedRedirectPolicy) {
            if (!allowInsecureHttp) {
                throw new IllegalArgumentException("Refusing to build a plaintext HTTP handler for "
                        + targetForMessage(resolvedUri.toString()) + "; HTTPS is required. Call allowInsecureHttp(true) to permit cleartext HTTP, "
                        + "or use an https:// URI.");
            }
            // A cleartext handler establishes no TLS connection, so TLS-shaped configuration has
            // nothing to act on. Rejecting it here mirrors the HTTPS-path rejection in build() rather
            // than discarding it silently: a caller who supplied a custom trust store, or who
            // relaxed hostname verification, would otherwise be left believing that setting is in
            // force on a connection that has no TLS at all.
            if (sslContextCallerSupplied) {
                throw new IllegalArgumentException("sslContext(...) cannot be combined with the cleartext http URI "
                        + targetForMessage(resolvedUri.toString()) + "; an http handler establishes no TLS connection, so the supplied context "
                        + "would never be used. Either use an https:// URI or drop the sslContext(...).");
            }
            if (!verifyHostname) {
                throw new IllegalArgumentException("verifyHostname(false) cannot be combined with the cleartext "
                        + "http URI " + targetForMessage(resolvedUri.toString()) + "; an http handler performs no TLS hostname verification, so "
                        + "there is nothing to relax. Either use an https:// URI or keep verifyHostname(true).");
            }
            if (secureSSLContextProviderCallerSupplied) {
                throw new IllegalArgumentException("tlsVersions(...) cannot be combined with the cleartext http URI "
                        + targetForMessage(resolvedUri.toString()) + "; an http handler establishes no TLS connection, so the supplied TLS floor "
                        + "would never be used. Either use an https:// URI or drop the tlsVersions(...).");
            }
            LOGGER.warn(HttpLogMessages.WARN.INSECURE_HTTP_CONNECTION, targetForMessage(resolvedUri.toString()));
            // For HTTP, no SSL context needed
            return new HttpHandler(resolvedUri, verifiedUrl, actualConnectionTimeoutSeconds, actualReadTimeoutSeconds,
                    resolvedRedirectPolicy);
        }

        /**
         * Resolves the {@link SSLContext} for an HTTPS handler, honoring the {@link #verifyHostname}
         * opt-in and refusing to silently reuse a stale hostname-relaxed context.
         * <p>
         * When {@link #verifyHostname} is {@code false}, a fresh hostname-relaxed context is created
         * and the {@code HTTP-116} WARN is logged. When {@code true}, a derived (non-caller-supplied)
         * context carried over from {@link HttpHandler#asBuilder()} may be the hostname-relaxed
         * context of a source handler built with {@code verifyHostname(false)}; reusing it verbatim
         * here would silently keep hostname verification disabled underneath a handler that reports
         * {@code isVerifyHostname() == true}. Such a context is discarded (falling back to
         * {@code null}, which {@link SecureSSLContextProvider#getOrCreateSecureSSLContext(SSLContext)}
         * resolves to a fresh secure default context) rather than let the relaxation leak through a
         * {@code verifyHostname(true)} rebuild. A genuinely caller-supplied context is never
         * discarded - {@link #sslContextCallerSupplied} gates it.
         *
         * @param provider    the TLS-floor provider used to create or validate the context
         * @param resolvedUri the URI resolved for the handler under construction, used for logging
         * @return the resolved {@link SSLContext} for the handler under construction
         */
        private SSLContext resolveHttpsSecureContext(SecureSSLContextProvider provider, URI resolvedUri) {
            if (!verifyHostname) {
                SSLContext relaxedContext = provider.createHostnameRelaxedSSLContext();
                LOGGER.warn(HttpLogMessages.WARN.HOSTNAME_VERIFICATION_DISABLED,
                        targetForMessage(resolvedUri.toString()));
                return relaxedContext;
            }
            boolean discardStaleRelaxedContext = !sslContextCallerSupplied && derivedSslContextRelaxed;
            return provider.getOrCreateSecureSSLContext(discardStaleRelaxedContext ? null : sslContext);
        }

        /**
         * Resolves the URI from the provided inputs without mutating builder state.
         * <p>
         * Resolution precedence is unchanged: {@code uri(URI)} wins over {@code url(URL)}, which
         * wins over the shared string slot (where the last string setter wins). Because this method
         * is pure, a builder reused after {@link #build()} re-resolves from its <em>current</em>
         * inputs — a newly supplied string URI is honored rather than silently ignored in favor of
         * a URI pinned by an earlier build.
         *
         * @return the resolved URI, never {@code null}
         * @throws IllegalArgumentException if no valid URI source was provided, or if a supplied
         *                                  {@link URL} cannot be converted to a {@link URI}
         */
        private URI resolveUri() {
            // If URI is already set, use it
            if (uri != null) {
                return uri;
            }

            // If URL is set, convert it to URI
            if (url != null) {
                try {
                    return url.toURI();
                } catch (URISyntaxException e) {
                    throw invalidUrl(url.toString(), e);
                }
            }

            // If urlString is set, convert it to URI
            if (!MoreStrings.isBlank(urlString)) {
                // Check if the URL has a scheme, if not prepend https://. A host:port shorthand
                // also satisfies URL_SCHEME_PATTERN, so HOST_PORT_PATTERN excludes it from being
                // mistaken for a scheme-bearing URI - see HOST_PORT_PATTERN.
                String urlToUse = urlString;
                boolean schemeBearing = URL_SCHEME_PATTERN.matcher(urlToUse).matches()
                        && !HOST_PORT_PATTERN.matcher(urlToUse).matches();
                if (!schemeBearing) {
                    urlToUse = "https://" + urlToUse;
                    // Named with the scheme in front: only then does the text have the authority
                    // that targetForMessage takes the user information out of.
                    if (LOGGER.isDebugEnabled()) {
                        LOGGER.debug("URL missing scheme, prepending https://: %s", targetForMessage(urlToUse));
                    }
                }

                try {
                    return new URI(urlToUse);
                } catch (URISyntaxException e) {
                    throw invalidUrl(urlToUse, e);
                }
            }

            // If we get here, no valid URI source was provided
            throw new IllegalArgumentException("URI must not be null or empty.");
        }

        /**
         * The rejection of a text that is no URI. The parser's own message quotes the whole text,
         * query and user information included, so the message is composed here, with the reason and
         * the index of the parser, and the parse failure is not kept as the cause: a stack trace
         * prints the message of every cause.
         */
        private static IllegalArgumentException invalidUrl(String text, URISyntaxException failure) {
            return new IllegalArgumentException("Invalid URL: " + targetForMessage(text) + ": " + reasonOf(failure));
        }

        /**
         * Describes the state of this builder, without what can hold a credential: a URI is named
         * as in every message of this class, see {@link HttpHandler#targetForMessage(String)}.
         *
         * @return the URI sources and the plain settings of this builder
         */
        @Override
        public String toString() {
            return "HttpHandler.HttpHandlerBuilder(uri=" + describe(uri) + ", url=" + describe(url)
                    + ", urlString=" + describe(urlString)
                    + ", connectionTimeoutSeconds=" + connectionTimeoutSeconds
                    + ", readTimeoutSeconds=" + readTimeoutSeconds
                    + ", allowInsecureHttp=" + allowInsecureHttp + ", verifyHostname=" + verifyHostname
                    + ", redirectPolicy=" + redirectPolicy + ")";
        }

        private static @Nullable String describe(@Nullable Object source) {
            return source == null ? null : targetForMessage(source.toString());
        }
    }
}
