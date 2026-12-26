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

import de.cuioss.http.security.validation.HeaderNameFold;

import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static de.cuioss.http.forwarded.ForwardedHeaderNames.*;

/**
 * The three forwarded-header families {@link ForwardedHeaderResolver} reads, each with the header
 * names that belong to it.
 *
 * <p>A front proxy <em>manages</em> a family when it overwrites or strips every header of that
 * family on each request it forwards, so that no value a client wrote survives.
 * {@link ForwardedResolverConfig.Builder#managedFamilies(Set)} declares which families the proxy
 * tier manages. Two groups of headers are to be removed before the request is resolved or
 * forwarded: the headers of all the other families, which
 * {@link ForwardedResolverConfig#unmanagedHeaderNames()} answers with, and every other spelling of a
 * managed header, such as {@code X_Forwarded_For}, which
 * {@link de.cuioss.http.security.validation.HeaderNameFold#isOtherSpellingOfAny(java.util.Collection, String)}
 * finds over {@link ForwardedResolverConfig#managedHeaderNames()}. The <em>Managed families</em>
 * section of {@link ForwardedResolverConfig} gives the reasons and the code.</p>
 *
 * <h3>Usage Example</h3>
 * <pre>{@code
 * ForwardedHeaderFamily.RFC_7239.headerNames();    // [forwarded]
 * ForwardedHeaderFamily.X_FORWARDED.headerNames(); // the five x-forwarded-* names, in no order
 * }</pre>
 *
 * @since 3.4
 */
public enum ForwardedHeaderFamily {

    /**
     * The de-facto {@code X-Forwarded-Proto} / {@code X-Forwarded-Host} /
     * {@code X-Forwarded-Port} / {@code X-Forwarded-Prefix} / {@code X-Forwarded-For} family.
     */
    X_FORWARDED(X_FORWARDED_PROTO, X_FORWARDED_HOST, X_FORWARDED_PORT, X_FORWARDED_PREFIX, X_FORWARDED_FOR),

    /**
     * The Apache NiFi-proprietary {@code X-ProxyScheme} / {@code X-ProxyHost} /
     * {@code X-ProxyPort} / {@code X-ProxyContextPath} family.
     */
    X_PROXY(X_PROXY_SCHEME, X_PROXY_HOST, X_PROXY_PORT, X_PROXY_CONTEXT_PATH),

    /** The RFC 7239 {@code Forwarded} header. */
    RFC_7239(FORWARDED);

    private final Set<String> headerNames;

    ForwardedHeaderFamily(String... names) {
        this.headerNames = Stream.of(names).map(HeaderNameFold::fold).collect(Collectors.toUnmodifiableSet());
    }

    /**
     * The names of the headers of this family, each in its
     * {@link HeaderNameFold#fold(String) folded} form: ASCII lower case, with {@code -} standing
     * for {@code _} as well. Compare them with the folded name of an incoming header, so that the
     * underscore spelling {@code X_Forwarded_For} is found as {@code x-forwarded-for}.
     *
     * @return the folded header names of this family, as an unmodifiable set; never empty
     */
    public Set<String> headerNames() {
        return headerNames;
    }
}
