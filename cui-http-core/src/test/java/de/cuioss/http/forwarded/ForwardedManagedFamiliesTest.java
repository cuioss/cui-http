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

import de.cuioss.http.security.monitoring.SecurityEventCounter;
import de.cuioss.http.security.validation.HeaderNameFold;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The managed-family declaration of {@link ForwardedResolverConfig} and the names it leaves to
 * strip. The declaration is information for the caller: no resolution result depends on it.
 */
@DisplayName("ForwardedResolverConfig: managed families")
class ForwardedManagedFamiliesTest {

    private static final Set<String> X_FORWARDED_NAMES = Set.of("x-forwarded-proto", "x-forwarded-host",
            "x-forwarded-port", "x-forwarded-prefix", "x-forwarded-for");

    private static final Set<String> X_PROXY_NAMES = Set.of("x-proxyscheme", "x-proxyhost", "x-proxyport",
            "x-proxycontextpath");

    private static ForwardedResolverConfig managing(ForwardedHeaderFamily... families) {
        return ForwardedResolverConfig.builder().managedFamilies(Set.of(families)).build();
    }

    @Test
    @DisplayName("each family names its headers in folded form")
    void familiesNameTheirHeaders() {
        assertAll(
                () -> assertEquals(X_FORWARDED_NAMES, ForwardedHeaderFamily.X_FORWARDED.headerNames()),
                () -> assertEquals(X_PROXY_NAMES, ForwardedHeaderFamily.X_PROXY.headerNames()),
                () -> assertEquals(Set.of("forwarded"), ForwardedHeaderFamily.RFC_7239.headerNames()));
    }

    @ParameterizedTest
    @EnumSource(ForwardedHeaderFamily.class)
    @DisplayName("a family's names are folded and cannot be changed")
    void familyNamesAreFoldedAndUnmodifiable(ForwardedHeaderFamily family) {
        Set<String> names = family.headerNames();

        assertAll(
                () -> assertFalse(names.isEmpty()),
                () -> names.forEach(name -> assertEquals(HeaderNameFold.fold(name), name)),
                () -> assertThrows(UnsupportedOperationException.class, () -> names.add("x-other")));
    }

    @Test
    @DisplayName("by default every family is managed and nothing is left to strip")
    void defaultManagesEveryFamily() {
        ForwardedResolverConfig config = ForwardedResolverConfig.secureDefault();

        assertAll(
                () -> assertEquals(EnumSet.allOf(ForwardedHeaderFamily.class), config.managedFamilies()),
                () -> assertEquals(Set.of(), config.unmanagedHeaderNames()));
    }

    @Test
    @DisplayName("a resolver configured for X-Forwarded-* only leaves forwarded and the X-Proxy* names to strip")
    void xForwardedOnly() {
        ForwardedResolverConfig config = managing(ForwardedHeaderFamily.X_FORWARDED);

        Set<String> expected = new HashSet<>(X_PROXY_NAMES);
        expected.add("forwarded");
        assertAll(
                () -> assertTrue(config.unmanagedHeaderNames().contains("forwarded")),
                () -> assertEquals(expected, config.unmanagedHeaderNames()),
                () -> assertEquals(Set.of(ForwardedHeaderFamily.X_FORWARDED), config.managedFamilies()));
    }

    @Test
    @DisplayName("a resolver configured for RFC 7239 only leaves the x-forwarded-* and X-Proxy* names to strip")
    void rfc7239Only() {
        ForwardedResolverConfig config = managing(ForwardedHeaderFamily.RFC_7239);

        Set<String> expected = new HashSet<>(X_FORWARDED_NAMES);
        expected.addAll(X_PROXY_NAMES);
        assertAll(
                () -> assertTrue(config.unmanagedHeaderNames().containsAll(X_FORWARDED_NAMES)),
                () -> assertEquals(expected, config.unmanagedHeaderNames()),
                () -> assertFalse(config.unmanagedHeaderNames().contains("forwarded")));
    }

    @Test
    @DisplayName("the names come in the order of the families, sorted within one")
    void orderIsStable() {
        assertEquals(List.of("x-proxycontextpath", "x-proxyhost", "x-proxyport", "x-proxyscheme", "forwarded"),
                new ArrayList<>(managing(ForwardedHeaderFamily.X_FORWARDED).unmanagedHeaderNames()));
    }

    @Test
    @DisplayName("the folded name of an underscore spelling is found in the set")
    void findsTheUnderscoreSpelling() {
        Set<String> toStrip = managing(ForwardedHeaderFamily.RFC_7239).unmanagedHeaderNames();

        assertAll(
                () -> assertTrue(toStrip.contains(HeaderNameFold.fold("X_Forwarded_For"))),
                () -> assertTrue(toStrip.contains(HeaderNameFold.fold("X-FORWARDED_HOST"))),
                () -> assertFalse(toStrip.contains(HeaderNameFold.fold("X-Forwarded-Server")),
                        "a name the resolver does not read is in no family"));
    }

    @Test
    @DisplayName("both sets are unmodifiable, and the builder keeps no reference to the caller's set")
    void setsAreUnmodifiable() {
        Set<ForwardedHeaderFamily> source = EnumSet.of(ForwardedHeaderFamily.X_FORWARDED);
        ForwardedResolverConfig.Builder builder = ForwardedResolverConfig.builder().managedFamilies(source);
        source.add(ForwardedHeaderFamily.RFC_7239);
        ForwardedResolverConfig config = builder.build();

        assertAll(
                () -> assertEquals(Set.of(ForwardedHeaderFamily.X_FORWARDED), config.managedFamilies()),
                () -> assertThrows(UnsupportedOperationException.class,
                        () -> config.managedFamilies().add(ForwardedHeaderFamily.X_PROXY)),
                () -> assertThrows(UnsupportedOperationException.class,
                        () -> config.unmanagedHeaderNames().add("x-other")));
    }

    @Test
    @DisplayName("the builder rejects null, a null family and the empty set")
    void rejectsInvalidDeclarations() {
        ForwardedResolverConfig.Builder builder = ForwardedResolverConfig.builder();
        Set<ForwardedHeaderFamily> withNull = new HashSet<>();
        withNull.add(null);
        Set<ForwardedHeaderFamily> none = Set.of();

        assertAll(
                () -> assertThrows(NullPointerException.class, () -> builder.managedFamilies(null)),
                () -> assertThrows(NullPointerException.class, () -> builder.managedFamilies(withNull)),
                () -> assertEquals("managedFamilies must name at least one family",
                        assertThrows(IllegalArgumentException.class, () -> builder.managedFamilies(none))
                                .getMessage()));
    }

    /**
     * The declaration adds information and changes no resolution result: a request carrying all
     * three families resolves to the same value whatever is declared as managed.
     */
    @ParameterizedTest
    @EnumSource(ForwardedHeaderFamily.class)
    @DisplayName("the declaration changes no resolution result")
    void declarationChangesNoResult(ForwardedHeaderFamily managed) {
        Map<String, List<String>> headers = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        headers.put("X-Forwarded-Proto", List.of("https"));
        headers.put("X-Forwarded-Host", List.of("app.example.com"));
        headers.put("X-ProxyHost", List.of("other.example.com"));
        headers.put("X-Forwarded-For", List.of("203.0.113.7, 10.0.0.1"));
        headers.put("Forwarded", List.of("for=198.51.100.9;proto=https, for=10.0.0.1"));

        ResolvedForwarding withDefault = resolve(ForwardedResolverConfig.builder(), headers);
        ResolvedForwarding withDeclaration = resolve(
                ForwardedResolverConfig.builder().managedFamilies(Set.of(managed)), headers);

        assertAll(
                () -> assertEquals(withDefault, withDeclaration),
                () -> assertEquals("https", withDefault.scheme().orElseThrow(),
                        "the fixture resolves a field, so the comparison is not of two empty results"),
                () -> assertTrue(withDefault.clientIp().isEmpty(),
                        "the unmanaged family still contests the client IP: the resolver reads it"));
    }

    private static ResolvedForwarding resolve(ForwardedResolverConfig.Builder builder,
            Map<String, List<String>> headers) {
        ForwardedResolverConfig config = builder.trustAll(true).trustedProxies(Set.of("10.0.0.0/8")).build();
        return new ForwardedHeaderResolver(config, new SecurityEventCounter())
                .resolve(name -> headers.getOrDefault(name, List.of()));
    }
}
