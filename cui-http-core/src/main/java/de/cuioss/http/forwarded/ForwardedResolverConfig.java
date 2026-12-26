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
package de.cuioss.http.forwarded;

import de.cuioss.http.security.config.SecurityConfiguration;
import de.cuioss.tools.logging.CuiLogger;
import org.jspecify.annotations.Nullable;

import java.net.InetAddress;
import java.util.*;

/**
 * Immutable trust-model configuration for {@link ForwardedHeaderResolver}.
 *
 * <p>The resolver is <strong>secure-by-default</strong>: with the defaults (no allowlist, no
 * trusted proxies, {@code trustAll=false}), client-supplied forwarded values are ignored. To
 * honor forwarded values a deployment must opt in explicitly:</p>
 * <ul>
 *   <li>{@code trustAll} — honor the sanitized scheme / host / port and any sanitized
 *       context-path. Use only when the application sits fully behind a trusted proxy.</li>
 *   <li>{@code allowedContextPaths} — honor these specific normalized context paths even when
 *       {@code trustAll} is {@code false} (mirrors NiFi's {@code nifi.web.proxy.context.path}).</li>
 *   <li>{@code trustedProxies} — CIDR ranges / IP literals defining trusted proxy hops; required
 *       for {@code X-Forwarded-For} client-IP resolution. An empty set honors no client IP.
 *       <strong>A configured range must contain only proxies</strong> — see below.</li>
 *   <li>{@code deFactoPrecedence} — the tie-breaker consulted <em>only</em> when the two de-facto
 *       header families ({@code X-Forwarded-*} and {@code X-Proxy*}) are both present and resolve
 *       to different values. It never promotes a family over the RFC 7239 {@code Forwarded} header
 *       and never applies when the families agree or when only one of them is present.</li>
 *   <li>{@code managedFamilies} — the header families the front proxy overwrites or strips on
 *       every request. It changes nothing the resolver reads or returns; it is the declaration
 *       {@link #unmanagedHeaderNames()} answers from. See below.</li>
 * </ul>
 *
 * <h3 id="managed-families">Managed families — what the result rests on</h3>
 * <p>A resolved value is trustworthy only for a header family the front proxy <em>manages</em>:
 * one it overwrites, or strips, on every request. Appending is not enough. A proxy that only
 * appends to a header forwards what the client wrote in front of its own entry, and some proxies
 * can be made to drop the entry they append — a client that names the header in
 * {@code Connection} has it removed as hop-by-hop by a hop that honors the listing — so that the
 * proxy's entry never arrives. The resolver sees header values, not who wrote them, and cannot
 * tell.</p>
 * <p>The resolver reads all three families whatever is declared here, and its fail-closed rules
 * stay as they are: a family the proxy does not manage, left in the request, can still contest a
 * field and have it dropped. So declare the families the proxy tier manages, and remove the
 * headers {@link #unmanagedHeaderNames()} names from every request <em>before</em> it is resolved
 * and before it is forwarded. The names are in their
 * {@link de.cuioss.http.security.validation.HeaderNameFold#fold(String) folded} form: compare them
 * with the folded name of each incoming header, so that {@code X_Forwarded_For} is removed along
 * with {@code X-Forwarded-For}. By default every family counts as managed and the set is
 * empty.</p>
 * <p>That is one half of the stripping. The other half is about the managed families themselves:
 * the proxy overwrites or strips a managed header by its name, and that leaves the header in its
 * other spelling in the request, {@code X_Forwarded_For} beside {@code X-Forwarded-For}. An
 * upstream that reads {@code _} as {@code -} receives it as the header itself. So remove, too,
 * every incoming header that is another spelling of one of the {@link #managedHeaderNames()},
 * with
 * {@link de.cuioss.http.security.validation.HeaderNameFold#isOtherSpellingOfAny(java.util.Collection, String)}.
 * The managed name itself, which the proxy wrote, stays. The resolver asks its accessor for each
 * header by its canonical name, so this half protects above all what the request is forwarded
 * to, and a resolution whose accessor answers for the other spelling too.</p>
 *
 * <h3 id="trusted-range-composition">Composition rule — a trusted range must contain only proxies</h3>
 * <p>The client-IP chain walk consumes the forwarded chain right-to-left and <em>skips</em> every
 * hop that falls inside a configured {@code trustedProxies} range; the first hop that does not is
 * returned as the client. Membership of that range is therefore a statement that the machine
 * <em>is a proxy whose appended chain entry can be believed</em> — not merely that it is on a
 * network you own. Both directions of getting the range wrong are real:</p>
 * <ul>
 *   <li><strong>Too broad → no client IP at all.</strong> A range wide enough to cover the whole
 *       network (or {@code 0.0.0.0/0}) makes <em>every</em> hop trusted, so the walk skips the
 *       entire chain, falls off the left end, and returns empty. This fails closed — no forged
 *       address is ever honored — but it is counter-intuitive to operators debugging a missing
 *       client IP, who typically widen the range further and make the symptom worse.</li>
 *   <li><strong>Too broad → client-IP spoofing.</strong> A non-proxy machine that happens to fall
 *       inside a configured range is skipped by the walk exactly as a real proxy would be. Anything
 *       that machine <em>prepends</em> to the chain is then treated as an earlier, untrusted hop and
 *       returned as the client IP. A single compromised or merely untrustworthy host inside the
 *       range is enough to spoof the client IP for every request it forwards.</li>
 * </ul>
 * <p>Scope each range to the proxy tier itself — the individual load-balancer / ingress addresses,
 * or the smallest subnet that holds nothing else — rather than to the enclosing VPC or office
 * network.</p>
 *
 * <h3>Usage Example</h3>
 * <pre>{@code
 * ForwardedResolverConfig config = ForwardedResolverConfig.builder()
 *     .trustAll(true)
 *     .trustedProxies(Set.of("10.0.0.0/8", "2001:db8::/32"))
 *     .build();
 *
 * // Secure default — honors nothing:
 * ForwardedResolverConfig locked = ForwardedResolverConfig.secureDefault();
 *
 * // The ingress writes X-Forwarded-* only: name what it does not manage, and strip it.
 * ForwardedResolverConfig xForwardedOnly = ForwardedResolverConfig.builder()
 *     .managedFamilies(Set.of(ForwardedHeaderFamily.X_FORWARDED))
 *     .build();
 * Set<String> toStrip = xForwardedOnly.unmanagedHeaderNames();
 * // [x-proxycontextpath, x-proxyhost, x-proxyport, x-proxyscheme, forwarded]
 * Set<String> managed = xForwardedOnly.managedHeaderNames();
 * // [x-forwarded-for, x-forwarded-host, x-forwarded-port, x-forwarded-prefix, x-forwarded-proto]
 *
 * // Removes Forwarded and X-Proxy*, and X_Forwarded_For; keeps X-Forwarded-For.
 * headers.keySet().removeIf(name -> toStrip.contains(HeaderNameFold.fold(name))
 *         || HeaderNameFold.isOtherSpellingOfAny(managed, name));
 * }</pre>
 *
 * <p>This class is immutable and thread-safe.</p>
 *
 * @since 1.0
 */
public final class ForwardedResolverConfig {

    private static final CuiLogger LOGGER = new CuiLogger(ForwardedResolverConfig.class);

    /**
     * The two de-facto forwarded-header families the resolver reads, used to name the winner when
     * they disagree.
     *
     * <ul>
     *   <li>{@link #X_FORWARDED} — the {@code X-Forwarded-Proto} / {@code X-Forwarded-Host} /
     *       {@code X-Forwarded-Port} family.</li>
     *   <li>{@link #X_PROXY} — the Apache NiFi-proprietary {@code X-ProxyScheme} /
     *       {@code X-ProxyHost} / {@code X-ProxyPort} family.</li>
     * </ul>
     *
     * @since 1.0
     */
    public enum DeFactoFamily {

        /** The {@code X-Forwarded-*} family. */
        X_FORWARDED,

        /** The Apache NiFi-proprietary {@code X-Proxy*} family. */
        X_PROXY
    }

    private final boolean trustAll;
    private final Set<String> allowedContextPaths;
    private final Set<String> trustedProxies;
    private final List<CidrRange> trustedProxyRanges;
    private final SecurityConfiguration securityConfig;
    private final DeFactoFamily deFactoPrecedence;
    private final Set<ForwardedHeaderFamily> managedFamilies;
    private final Set<String> unmanagedHeaderNames;
    private final Set<String> managedHeaderNames;

    private ForwardedResolverConfig(Builder builder) {
        this.trustAll = builder.trustAll;
        this.allowedContextPaths = Collections.unmodifiableSet(new LinkedHashSet<>(builder.allowedContextPaths));
        this.trustedProxies = Collections.unmodifiableSet(new LinkedHashSet<>(builder.trustedProxies));
        this.trustedProxyRanges = List.copyOf(builder.trustedProxyRanges);
        this.securityConfig = builder.securityConfig;
        this.deFactoPrecedence = builder.deFactoPrecedence;
        this.managedFamilies = Collections.unmodifiableSet(EnumSet.copyOf(builder.managedFamilies));
        Set<String> unmanaged = new LinkedHashSet<>();
        for (ForwardedHeaderFamily family : EnumSet.complementOf(EnumSet.copyOf(builder.managedFamilies))) {
            unmanaged.addAll(new TreeSet<>(family.headerNames()));
        }
        this.unmanagedHeaderNames = Collections.unmodifiableSet(unmanaged);
        Set<String> managed = new LinkedHashSet<>();
        for (ForwardedHeaderFamily family : this.managedFamilies) {
            managed.addAll(new TreeSet<>(family.headerNames()));
        }
        this.managedHeaderNames = Collections.unmodifiableSet(managed);
    }

    /**
     * @return whether sanitized scheme / host / port and any sanitized context-path are honored
     */
    public boolean trustAll() {
        return trustAll;
    }

    /**
     * @return the normalized context paths honored even when {@link #trustAll()} is {@code false},
     *         as the order-preserving unmodifiable view held by this configuration
     */
    public Set<String> allowedContextPaths() {
        return allowedContextPaths;
    }

    /**
     * @return the raw trusted-proxy CIDR / IP specs, in configuration order, as the
     *         order-preserving unmodifiable view held by this configuration
     */
    public Set<String> trustedProxies() {
        return trustedProxies;
    }

    /**
     * @return the security configuration driving the sanitization of a forwarded header value,
     *         its length and character checks
     */
    public SecurityConfiguration securityConfig() {
        return securityConfig;
    }

    /**
     * @return the de-facto family that wins when {@code X-Forwarded-*} and {@code X-Proxy*} are both
     *         present and disagree; never {@code null}, defaults to
     *         {@link DeFactoFamily#X_FORWARDED}
     */
    public DeFactoFamily deFactoPrecedence() {
        return deFactoPrecedence;
    }

    /**
     * The header families the front proxy is declared to manage, that is, to overwrite or strip
     * on every request. The declaration changes nothing the resolver reads or returns.
     *
     * @return the managed families as an unmodifiable set; never empty, defaults to every
     *         {@link ForwardedHeaderFamily}
     * @since 3.4
     */
    public Set<ForwardedHeaderFamily> managedFamilies() {
        return managedFamilies;
    }

    /**
     * The names of the forwarded headers the front proxy does <em>not</em> manage: every header
     * of every {@link ForwardedHeaderFamily} that is not among the {@link #managedFamilies()}.
     * A value in one of them was written by whoever sent the request, so remove these headers
     * before the request is resolved and before it is forwarded.
     *
     * <p>Each name is in its
     * {@link de.cuioss.http.security.validation.HeaderNameFold#fold(String) folded} form, so
     * compare it with the folded name of an incoming header:
     * {@code unmanagedHeaderNames().contains(HeaderNameFold.fold(name))} also finds
     * {@code X_Forwarded_For}. The resolver itself does not apply this set — it reads all three
     * families under every configuration. {@link #managedHeaderNames()} is the other half of the
     * stripping: the other spellings of the managed headers.</p>
     *
     * @return the folded names of the unmanaged headers as an unmodifiable set, in the order of
     *         the families and sorted within a family; empty when every family is managed
     * @since 3.4
     */
    public Set<String> unmanagedHeaderNames() {
        return unmanagedHeaderNames;
    }

    /**
     * The names of the forwarded headers the front proxy <em>does</em> manage: every header of
     * every one of the {@link #managedFamilies()}. Together with {@link #unmanagedHeaderNames()}
     * these are all the headers the resolver reads.
     *
     * <p>The set is the second half of the stripping recipe. The front proxy overwrites or strips
     * a managed header by its name, and a comparison by name does not find the header in its
     * other spelling: {@code X_Forwarded_For} passes a proxy that manages
     * {@code X-Forwarded-For}, and an upstream that reads {@code _} as {@code -} then receives it
     * as the header itself. So remove every incoming header that is another spelling of a managed
     * name, and keep the managed name itself, which the proxy wrote:</p>
     *
     * <pre>{@code
     * Set<String> toStrip = config.unmanagedHeaderNames();
     * Set<String> managed = config.managedHeaderNames();
     *
     * headers.keySet().removeIf(name -> toStrip.contains(HeaderNameFold.fold(name))
     *         || HeaderNameFold.isOtherSpellingOfAny(managed, name));
     * }</pre>
     *
     * <p>Each name is in its
     * {@link de.cuioss.http.security.validation.HeaderNameFold#fold(String) folded} form, which
     * for these names is the lower-case name with its hyphens. The resolver itself does not apply
     * this set.</p>
     *
     * @return the folded names of the managed headers as an unmodifiable set, in the order of
     *         the families and sorted within a family; never empty
     * @see de.cuioss.http.security.validation.HeaderNameFold#isOtherSpellingOfAny(java.util.Collection, String)
     * @since 3.4
     */
    public Set<String> managedHeaderNames() {
        return managedHeaderNames;
    }

    /**
     * @param address the candidate address (an {@code X-Forwarded-For} hop)
     * @return {@code true} when {@code address} falls within any configured trusted-proxy range
     */
    boolean isTrustedProxy(InetAddress address) {
        for (CidrRange range : trustedProxyRanges) {
            if (range.contains(address)) {
                return true;
            }
        }
        return false;
    }

    /**
     * @return the secure-by-default configuration: honors nothing, uses
     *         {@link SecurityConfiguration#defaults()}
     */
    public static ForwardedResolverConfig secureDefault() {
        return builder().build();
    }

    /**
     * @return a new builder initialized with secure defaults
     */
    public static Builder builder() {
        return new Builder();
    }

    /**
     * Parses a comma-separated allowlist of proxy context paths into a normalized,
     * deterministically-ordered, unmodifiable set. Mirrors the prior-art
     * {@code ProxyContextPathResolver.parseAllowlist}.
     *
     * <p>An entry is <strong>silently dropped</strong> when normalization rejects it: a blank or
     * slash-only entry, one carrying a control character, a protocol-relative prefix or a
     * backslash, a comma or whitespace, or one carrying {@code ?}, {@code #}, {@code ;},
     * {@code %} or a dot-segment ({@code .} / {@code ..} between slashes). Naming the rejection
     * set matters here because a dropped entry does not fail the call: an allowlist written as
     * {@code /app/../admin} yields an allowlist that simply does not contain it, and the context
     * paths the operator expected to honor are then quietly not honored.</p>
     *
     * @param commaSeparated the raw comma-separated allowlist (may be {@code null})
     * @return an unmodifiable set of normalized context paths in input order
     */
    public static Set<String> parseAllowlist(@Nullable String commaSeparated) {
        Set<String> allowed = new LinkedHashSet<>();
        if (commaSeparated == null || commaSeparated.isBlank()) {
            return Collections.unmodifiableSet(allowed);
        }
        for (String entry : commaSeparated.split(",")) {
            String normalized = ContextPaths.normalize(entry);
            if (!normalized.isEmpty()) {
                allowed.add(normalized);
            }
        }
        return Collections.unmodifiableSet(allowed);
    }

    /**
     * Builder for {@link ForwardedResolverConfig}. All setters are validated for immediate
     * feedback; {@code trustedProxies} entries are parsed as IP literals / CIDR ranges and reject
     * malformed specs with {@link IllegalArgumentException}.
     */
    public static final class Builder {

        private boolean trustAll;
        private Set<String> allowedContextPaths = Set.of();
        private Set<String> trustedProxies = Set.of();
        private List<CidrRange> trustedProxyRanges = List.of();
        private SecurityConfiguration securityConfig = SecurityConfiguration.defaults();
        private DeFactoFamily deFactoPrecedence = DeFactoFamily.X_FORWARDED;
        private Set<ForwardedHeaderFamily> managedFamilies = EnumSet.allOf(ForwardedHeaderFamily.class);

        private Builder() {
        }

        /**
         * @param trustAll honor sanitized scheme / host / port and any sanitized context-path
         * @return this builder
         */
        public Builder trustAll(boolean trustAll) {
            this.trustAll = trustAll;
            return this;
        }

        /**
         * Sets the context paths honored even when {@code trustAll=false}.
         *
         * <p>Each entry is normalized (leading slash added, trailing slash stripped) and is
         * <strong>silently dropped</strong> when normalization rejects it: a blank or slash-only
         * entry, one carrying a control character, a protocol-relative prefix or a backslash, a
         * comma or whitespace, or one carrying {@code ?}, {@code #}, {@code ;}, {@code %} or a
         * dot-segment ({@code .} / {@code ..} between slashes). A rejected entry does not fail the
         * call — it is simply absent from the resulting allowlist, so a path the operator meant to
         * honor is then quietly not honored.</p>
         *
         * @param allowedContextPaths context paths to honor even when {@code trustAll=false}
         * @return this builder
         * @throws NullPointerException if {@code allowedContextPaths} is {@code null}
         */
        public Builder allowedContextPaths(Set<String> allowedContextPaths) {
            Objects.requireNonNull(allowedContextPaths, "allowedContextPaths must not be null");
            Set<String> normalized = new LinkedHashSet<>();
            for (String entry : allowedContextPaths) {
                String value = ContextPaths.normalize(entry);
                if (!value.isEmpty()) {
                    normalized.add(value);
                }
            }
            this.allowedContextPaths = normalized;
            return this;
        }

        /**
         * Sets the trusted-proxy ranges used by the client-IP chain walk.
         *
         * <p>Each range must contain <em>only</em> proxies whose appended chain entry can be
         * believed — see the class-level
         * <a href="#trusted-range-composition">composition rule</a>. A range that is too broad
         * fails in both directions: covering the whole network makes every hop trusted, so the walk
         * exhausts the chain and yields no client IP at all; and any non-proxy machine inside a
         * configured range is skipped like a real proxy, so whatever it prepends to the chain is
         * returned as the client IP.</p>
         *
         * <p>A blank entry is skipped rather than parsed, but not silently: each one is reported at
         * {@code WARN} via {@code HTTP-126} so a configuration that produced an empty slot (a
         * trailing comma, an unsubstituted placeholder) is visible to the operator instead of
         * quietly shrinking the trusted set.</p>
         *
         * @param trustedProxies CIDR ranges / IP literals defining trusted proxy hops for
         *                       client-IP resolution; scope each to the proxy tier itself, never to
         *                       the enclosing VPC or office network
         * @return this builder
         * @throws NullPointerException if {@code trustedProxies} is {@code null}
         * @throws IllegalArgumentException if any entry is not a valid IP literal / CIDR
         */
        public Builder trustedProxies(Set<String> trustedProxies) {
            Objects.requireNonNull(trustedProxies, "trustedProxies must not be null");
            Set<String> raw = new LinkedHashSet<>();
            List<CidrRange> ranges = new ArrayList<>();
            for (String entry : trustedProxies) {
                if (entry.isBlank()) {
                    LOGGER.warn(ForwardedLogMessages.WARN.TRUSTED_PROXY_ENTRY_BLANK);
                    continue;
                }
                ranges.add(CidrRange.parse(entry));
                raw.add(entry.strip());
            }
            this.trustedProxies = raw;
            this.trustedProxyRanges = ranges;
            return this;
        }

        /**
         * Sets the tie-breaker consulted when the two de-facto header families disagree.
         *
         * <p><strong>A tie-breaker of last resort.</strong> It is read <em>only</em> when
         * {@code X-Forwarded-*} and {@code X-Proxy*} are both present for the same field and resolve
         * to different values. When the families agree, when only one is present, or when the
         * de-facto side is compared against the RFC 7239 {@code Forwarded} header, this value is
         * never consulted — that last comparison still fails closed by dropping the field.</p>
         *
         * <p><strong>It presumes the ingress strips the family it does not itself write.</strong>
         * The knob is safe only under that deployment discipline: if the proxy tier writes
         * {@code X-Proxy*} it MUST remove any client-supplied {@code X-Forwarded-*} (and vice
         * versa), so that a surviving disagreement is evidence of forgery rather than of normal
         * operation. Without that stripping both families reach the resolver from untrusted
         * sources, and naming a winner promotes attacker-supplied input instead of breaking a tie.
         * Configure the stripping first; set this knob only to say which family your ingress
         * actually writes.</p>
         *
         * <p><strong>It is independent of {@link #managedFamilies(Set)}.</strong> The resolver reads
         * this knob and never the declaration, and the builder accepts every combination of the
         * two. The knob decides one thing: a field that <em>both</em> de-facto families state with
         * different values - the scheme, the host, the port. What a combination means for such a
         * field when one of the two families is declared unmanaged:</p>
         * <ul>
         *   <li><em>This knob names the unmanaged family</em>, for example
         *       {@code managedFamilies(Set.of(X_FORWARDED))} with {@code deFactoPrecedence(X_PROXY)}.
         *       A header of the unmanaged family that is left in the request then wins the
         *       disagreement: a value a client wrote is honored over the one the proxy wrote. Once
         *       the headers {@link ForwardedResolverConfig#unmanagedHeaderNames()} names are
         *       removed, as the declaration asks, no such header arrives, the families never
         *       disagree and this knob is never read. The combination is safe only with the
         *       stripping in place, and says nothing then; name the managed family instead.</li>
         *   <li><em>This knob names the managed family</em> and the other de-facto family is
         *       declared unmanaged, which is what the default {@code X_FORWARDED} amounts to under
         *       {@code managedFamilies(Set.of(X_FORWARDED))}. For a field both families state, the
         *       value the proxy wrote wins with and without the stripping, and the header that
         *       was left in the request shows as the disagreement warning HTTP-127.</li>
         * </ul>
         * <p><strong>Naming the managed family does not replace the stripping.</strong> Whatever
         * this knob names, a header of an unmanaged family that is left in the request is honored
         * in three cases the knob does not reach:</p>
         * <ul>
         *   <li>The context path. {@code X-ProxyContextPath} is read ahead of
         *       {@code X-Forwarded-Prefix} under either setting, so a client-written
         *       {@code X-ProxyContextPath} wins over the prefix the proxy wrote, and no
         *       disagreement is logged.</li>
         *   <li>A field only the unmanaged header states. It is taken unopposed: the port of a
         *       client-written {@code X-ProxyHost: host:9443} beside a managed
         *       {@code X-Forwarded-Host: host} that names no port, and every field whose managed
         *       header is absent.</li>
         *   <li>The {@code Forwarded} header. It is no de-facto family; a field it states
         *       differently from the de-facto result is contested and dropped, so a client-written
         *       {@code Forwarded} costs the field the proxy wrote.</li>
         * </ul>
         *
         * @param deFactoPrecedence the family that wins a de-facto disagreement
         * @return this builder
         * @throws NullPointerException if {@code deFactoPrecedence} is {@code null}
         */
        public Builder deFactoPrecedence(DeFactoFamily deFactoPrecedence) {
            this.deFactoPrecedence = Objects.requireNonNull(deFactoPrecedence, "deFactoPrecedence must not be null");
            return this;
        }

        /**
         * Declares the header families the front proxy manages: those it overwrites or strips on
         * every request it forwards, so that no value a client wrote survives in them.
         *
         * <p>The declaration changes nothing the resolver reads or returns. It decides what
         * {@link ForwardedResolverConfig#unmanagedHeaderNames()} answers: the headers of every
         * other family, which the caller removes before resolving and forwarding, and what
         * {@link ForwardedResolverConfig#managedHeaderNames()} answers: the headers of these
         * families, whose other spellings the caller removes as well. See the
         * class-level <a href="#managed-families">managed families</a> section, and
         * {@link #deFactoPrecedence(DeFactoFamily)} for what the tie-breaker means for a family
         * that is not declared here.</p>
         *
         * @param managedFamilies the families the front proxy overwrites or strips; at least one
         * @return this builder
         * @throws NullPointerException if {@code managedFamilies} or one of its elements is
         *         {@code null}
         * @throws IllegalArgumentException if {@code managedFamilies} is empty: a proxy tier that
         *         manages no family leaves nothing for the resolver to rest a result on
         * @since 3.4
         */
        public Builder managedFamilies(Set<ForwardedHeaderFamily> managedFamilies) {
            Objects.requireNonNull(managedFamilies, "managedFamilies must not be null");
            if (managedFamilies.isEmpty()) {
                throw new IllegalArgumentException("managedFamilies must name at least one family");
            }
            Set<ForwardedHeaderFamily> copy = EnumSet.noneOf(ForwardedHeaderFamily.class);
            for (ForwardedHeaderFamily family : managedFamilies) {
                copy.add(Objects.requireNonNull(family, "managedFamilies must not contain null"));
            }
            this.managedFamilies = copy;
            return this;
        }

        /**
         * @param securityConfig the security configuration for the sanitization pipeline
         * @return this builder
         * @throws NullPointerException if {@code securityConfig} is {@code null}
         */
        public Builder securityConfig(SecurityConfiguration securityConfig) {
            this.securityConfig = Objects.requireNonNull(securityConfig, "securityConfig must not be null");
            return this;
        }

        /**
         * @return a new immutable {@link ForwardedResolverConfig}
         */
        public ForwardedResolverConfig build() {
            return new ForwardedResolverConfig(this);
        }
    }
}
