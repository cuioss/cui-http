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
/**
 * Reusable reverse-proxy / forwarded-header resolution with built-in sanitization.
 *
 * <p>Reverse proxies communicate the original request scheme, host, port, context-path
 * prefix, and client IP through a family of overlapping headers that sit at different
 * points on the standards spectrum:</p>
 * <table border="1">
 *   <caption>Forwarded header family</caption>
 *   <tr><th>Header(s)</th><th>Status</th></tr>
 *   <tr><td>{@code X-Forwarded-For / -Proto / -Host / -Port}</td><td>de-facto convention</td></tr>
 *   <tr><td>{@code X-Forwarded-Prefix}</td><td>de-facto (Spring Cloud Gateway, Traefik, …)</td></tr>
 *   <tr><td>{@code Forwarded} (RFC 7239)</td><td>IETF standard — but no prefix directive</td></tr>
 *   <tr><td>{@code X-ProxyScheme / -Host / -Port / -ContextPath}</td><td>Apache NiFi-proprietary</td></tr>
 * </table>
 *
 * <p>This package folds the three otherwise-duplicated concerns into one component:
 * <strong>precedence</strong> across the overlapping headers, <strong>normalization</strong>
 * (context-path slashes, default ports), and <strong>injection hardening</strong> (CR/LF,
 * protocol-relative {@code //host}, backslashes) — the last of which reuses the existing
 * {@link de.cuioss.http.security} validation pipelines rather than hand-rolling guards.</p>
 *
 * <h3>Components</h3>
 * <ul>
 *   <li>{@link de.cuioss.http.forwarded.ForwardedHeaderResolver} - resolves the header family
 *       into a single sanitized result</li>
 *   <li>{@link de.cuioss.http.forwarded.ResolvedForwarding} - the immutable result, plus
 *       serialization back to proxy headers</li>
 *   <li>{@link de.cuioss.http.forwarded.ForwardedResolverConfig} - trust model and precedence
 *       configuration</li>
 *   <li>{@link de.cuioss.http.forwarded.ForwardedHeaderFamily} - the three header families the
 *       resolver reads, with the names of their headers; a configuration declares the families
 *       the front proxy manages and names the headers of the others, to be stripped</li>
 * </ul>
 *
 * <h3>Secure by default</h3>
 * <p>The resolver is transport-agnostic (it consumes a {@link java.util.function.Function
 * Function&lt;String,java.util.List&lt;String&gt;&gt;} header accessor, so no servlet/Jetty type
 * leaks in) and secure-by-default: with no allowlist and no explicit {@code trustAll} opt-in,
 * client-supplied forwarded values are ignored (never trusted). The ignoring is mostly
 * <em>silent</em>: scheme, host, and port are discarded with no log line at all, because the
 * {@code !trustAll} check returns before sanitization is ever reached, and the client IP is
 * likewise discarded without logging when no {@code trustedProxies} are configured. The context
 * path is the one field that does produce a line, at either of two levels depending on <em>why</em>
 * it was dropped: a <strong>rejected</strong> context path — one carrying control characters, one
 * that is protocol-relative or backslash-led, or one the header-value sanitization pipeline throws
 * on — is logged at {@code WARN} regardless of the trust configuration, because those guards run
 * before the trust/allowlist check is ever reached; a <strong>well-formed but untrusted and
 * un-allowlisted</strong> context path is logged only at {@code DEBUG}. Do not rely on the log
 * to tell you that forwarded headers are being dropped — read the configuration. See
 * {@link de.cuioss.http.forwarded.ForwardedResolverConfig} for the trust model.</p>
 * <p>Transport-agnostic does <strong>not</strong> mean obligation-free. The accessor MUST return
 * <em>every</em> instance of the named header, in wire order — a proxy appends by adding a repeated
 * header just as legitimately as by extending a comma-separated value, so a single-valued accessor
 * such as {@code request::getHeader} hides the nearest hop's contribution and leaves the resolver
 * looking at the attacker's forged first instance. Use
 * {@code name -> Collections.list(request.getHeaders(name))} or the equivalent for your transport.</p>
 *
 * <h3>Usage Example</h3>
 * <pre>{@code
 * ForwardedResolverConfig config = ForwardedResolverConfig.builder()
 *     .trustAll(true) // deployment sits fully behind a trusted proxy
 *     // The ingress proxies themselves, never the enclosing network: every address in the range is
 *     // skipped by the client-IP walk, so a non-proxy host inside it could spoof the client IP.
 *     .trustedProxies(Set.of("10.0.7.10/32", "10.0.7.11/32"))
 *     .build();
 * ForwardedHeaderResolver resolver =
 *     new ForwardedHeaderResolver(config, new SecurityEventCounter());
 *
 * // The accessor MUST expose every instance of a repeated header, not just the first:
 * ResolvedForwarding forwarding =
 *     resolver.resolve(name -> Collections.list(request.getHeaders(name)));
 * // An empty scheme is the fail-closed signal: nothing was honored, so there is no
 * // proxy-attested scheme to act on. Handle it explicitly rather than defaulting to http.
 * String scheme = forwarding.scheme()
 *         .orElseThrow(() -> new IllegalStateException("no trusted forwarded scheme"));
 * String prefix = forwarding.contextPath(); // "" when none / not honored
 * }</pre>
 *
 * <h3>Package Nullability</h3>
 * <p>This package follows strict nullability conventions using JSpecify annotations:
 * all parameters and return values are non-null by default; nullable ones are explicitly
 * annotated with {@code @Nullable}.</p>
 *
 * @since 1.0
 * @see de.cuioss.http.security.pipeline.PipelineFactory
 */
@NullMarked
package de.cuioss.http.forwarded;

import org.jspecify.annotations.NullMarked;
