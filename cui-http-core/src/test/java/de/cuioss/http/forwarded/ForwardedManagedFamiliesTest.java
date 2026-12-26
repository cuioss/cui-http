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
import de.cuioss.test.juli.LogAsserts;
import de.cuioss.test.juli.TestLogLevel;
import de.cuioss.test.juli.TestLoggerFactory;
import de.cuioss.test.juli.junit5.EnableTestLogger;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.logging.LogRecord;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The managed-family declaration of {@link ForwardedResolverConfig} and the names it leaves to
 * strip. The declaration is information for the caller: no resolution result depends on it.
 */
@EnableTestLogger
@DisplayName("ForwardedResolverConfig: managed families")
class ForwardedManagedFamiliesTest {

    private static final Set<String> X_FORWARDED_NAMES = Set.of("x-forwarded-proto", "x-forwarded-host",
            "x-forwarded-port", "x-forwarded-prefix", "x-forwarded-for");

    private static final Set<String> X_PROXY_NAMES = Set.of("x-proxyscheme", "x-proxyhost", "x-proxyport",
            "x-proxycontextpath");

    private static final String TEST_SOURCE = "cui-http-core/src/test/java/de/cuioss/http/forwarded/ForwardedManagedFamiliesTest.java";

    private static final String DOCUMENT = "doc/forwarded-header-resolution.adoc";

    /** The host the front proxy wrote into the family it manages. */
    private static final String PROXY_WRITTEN_HOST = "app.example.com";

    /** The host a client wrote into a family the front proxy does not manage. */
    private static final String CLIENT_WRITTEN_HOST = "other.example.com";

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
        Set<ForwardedHeaderFamily> managed = config.managedFamilies();
        Set<String> unmanaged = config.unmanagedHeaderNames();

        assertAll(
                () -> assertEquals(Set.of(ForwardedHeaderFamily.X_FORWARDED), managed),
                () -> assertThrows(UnsupportedOperationException.class,
                        () -> managed.add(ForwardedHeaderFamily.X_PROXY)),
                () -> assertThrows(UnsupportedOperationException.class,
                        () -> unmanaged.add("x-other")));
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

    @Test
    @DisplayName("the managed names are the folded names of the managed families, in their order")
    void managedHeaderNames() {
        ForwardedResolverConfig xForwardedOnly = managing(ForwardedHeaderFamily.X_FORWARDED);
        ForwardedResolverConfig all = ForwardedResolverConfig.secureDefault();
        Set<String> managed = xForwardedOnly.managedHeaderNames();

        assertAll(
                () -> assertEquals(List.of("x-forwarded-for", "x-forwarded-host", "x-forwarded-port",
                        "x-forwarded-prefix", "x-forwarded-proto"), new ArrayList<>(managed)),
                () -> assertEquals(List.of("x-proxycontextpath", "x-proxyhost", "x-proxyport", "x-proxyscheme",
                                "forwarded"),
                        new ArrayList<>(managing(ForwardedHeaderFamily.RFC_7239, ForwardedHeaderFamily.X_PROXY)
                                .managedHeaderNames()), "in the order of the families, sorted within one"),
                () -> assertEquals(10, all.managedHeaderNames().size(), "every header the resolver reads"),
                () -> assertEquals(Set.of(), all.unmanagedHeaderNames()),
                () -> assertThrows(UnsupportedOperationException.class, () -> managed.add("x-other")));
    }

    @ParameterizedTest
    @EnumSource(ForwardedHeaderFamily.class)
    @DisplayName("every header the resolver reads is either managed or unmanaged, never both")
    void managedAndUnmanagedNamesPartitionTheFamilies(ForwardedHeaderFamily managed) {
        ForwardedResolverConfig config = managing(managed);
        Set<String> all = new TreeSet<>();
        for (ForwardedHeaderFamily family : ForwardedHeaderFamily.values()) {
            all.addAll(family.headerNames());
        }
        Set<String> union = new TreeSet<>(config.managedHeaderNames());
        union.addAll(config.unmanagedHeaderNames());

        assertAll(
                () -> assertEquals(all, union),
                () -> assertTrue(Collections.disjoint(config.managedHeaderNames(), config.unmanagedHeaderNames())),
                () -> assertEquals(managed.headerNames(), config.managedHeaderNames()));
    }

    /**
     * The recipe of {@code doc/forwarded-header-resolution.adoc}, "Managed families": the lines
     * between the two markers are the ones the document shows, which
     * {@link #documentShowsTheRecipeTheTestRuns()} holds the document to.
     */
    private static void strip(ForwardedResolverConfig config, Map<String, List<String>> headers) {
        // recipe:start
        Set<String> toStrip = config.unmanagedHeaderNames();
        Set<String> managed = config.managedHeaderNames();

        headers.keySet().removeIf(name -> toStrip.contains(HeaderNameFold.fold(name))
                || HeaderNameFold.isOtherSpellingOfAny(managed, name));
        // recipe:end
    }

    @Test
    @DisplayName("the recipe removes an unmanaged header and the other spelling of a managed one, and keeps the managed one")
    void recipeStripsUnmanagedHeadersAndOtherSpellings() {
        ForwardedResolverConfig config = managing(ForwardedHeaderFamily.X_FORWARDED);
        Map<String, List<String>> headers = new LinkedHashMap<>();
        headers.put("X-Forwarded-For", List.of("203.0.113.7"));
        headers.put("X_Forwarded_For", List.of("198.51.100.9"));
        headers.put("Forwarded", List.of("for=198.51.100.9"));
        headers.put("x_proxyhost", List.of("other.example.com"));
        headers.put("X-FORWARDED-HOST", List.of("app.example.com"));
        headers.put("Accept", List.of("text/plain"));

        strip(config, headers);

        assertEquals(List.of("X-Forwarded-For", "X-FORWARDED-HOST", "Accept"), new ArrayList<>(headers.keySet()));
    }

    /**
     * Without the second half the underscore spelling of a managed header stays in the request,
     * and an upstream that reads {@code _} as {@code -} receives it as the header itself.
     */
    @Test
    @DisplayName("the first half of the recipe alone leaves the other spelling of a managed header")
    void firstHalfAloneLeavesTheOtherSpelling() {
        ForwardedResolverConfig config = managing(ForwardedHeaderFamily.X_FORWARDED);
        Set<String> toStrip = config.unmanagedHeaderNames();
        Map<String, List<String>> headers = new LinkedHashMap<>();
        headers.put("X-Forwarded-For", List.of("203.0.113.7"));
        headers.put("X_Forwarded_For", List.of("198.51.100.9"));
        headers.put("Forwarded", List.of("for=198.51.100.9"));

        headers.keySet().removeIf(name -> toStrip.contains(HeaderNameFold.fold(name)));

        assertEquals(List.of("X-Forwarded-For", "X_Forwarded_For"), new ArrayList<>(headers.keySet()));
    }

    /**
     * Compares code with code: indentation, blank lines and comment lines of either side are left
     * out, and what remains of the recipe must stand in the document as one run of lines.
     */
    @Test
    @DisplayName("the document shows the recipe this test runs")
    void documentShowsTheRecipeTheTestRuns() throws Exception {
        List<String> recipe = linesBetween(codeLines(Files.readAllLines(locate(TEST_SOURCE))), "recipe:start",
                "recipe:end");
        List<String> document = codeLines(Files.readAllLines(locate(DOCUMENT)));

        assertAll(
                () -> assertEquals(List.of(
                                "Set<String> toStrip = config.unmanagedHeaderNames();",
                                "Set<String> managed = config.managedHeaderNames();",
                                "headers.keySet().removeIf(name -> toStrip.contains(HeaderNameFold.fold(name))",
                                "|| HeaderNameFold.isOtherSpellingOfAny(managed, name));"), recipe,
                        "the lines of strip(..) between its markers"),
                () -> assertTrue(Collections.indexOfSubList(document, recipe) >= 0,
                        "doc/forwarded-header-resolution.adoc shows these lines in this order: " + recipe));
    }

    /** The lines without indentation, blank lines and comment lines; a marker comment keeps its name. */
    private static List<String> codeLines(List<String> lines) {
        return lines.stream()
                .map(String::strip)
                .map(line -> line.startsWith("// recipe:") ? line.substring(3) : line)
                .filter(line -> !line.isEmpty() && !line.startsWith("//"))
                .toList();
    }

    private static List<String> linesBetween(List<String> lines, String start, String end) {
        int from = lines.indexOf(start);
        int to = lines.indexOf(end);
        assertTrue(from >= 0 && to > from, "both markers stand in the source, in this order");
        return lines.subList(from + 1, to);
    }

    private static Path locate(String relativePath) {
        Path current = Path.of("").toAbsolutePath();
        while (current != null) {
            Path candidate = current.resolve(relativePath);
            if (Files.isRegularFile(candidate)) {
                return candidate;
            }
            current = current.getParent();
        }
        return fail("Could not locate " + relativePath + " from " + Path.of("").toAbsolutePath());
    }

    /**
     * The tie-breaker and the declaration are independent: the resolver reads the tie-breaker and
     * never the declaration. So a tie-breaker that names a family declared unmanaged lets a header
     * of that family win a disagreement for as long as the header is left in the request, and the
     * recipe is what takes it out.
     */
    @Test
    @DisplayName("a tie-breaker that names an unmanaged family lets that family win until its headers are stripped")
    void precedenceOfAnUnmanagedFamily() {
        ForwardedResolverConfig.Builder builder = ForwardedResolverConfig.builder()
                .managedFamilies(Set.of(ForwardedHeaderFamily.X_FORWARDED))
                .deFactoPrecedence(ForwardedResolverConfig.DeFactoFamily.X_PROXY);
        Map<String, List<String>> headers = bothDeFactoHosts();

        Optional<String> unstripped = resolve(builder, headers).host();
        strip(builder.build(), headers);
        Optional<String> stripped = resolve(builder, headers).host();

        assertAll(
                () -> assertEquals(Optional.of(CLIENT_WRITTEN_HOST), unstripped,
                        "the unmanaged family wins the disagreement while its header is in the request"),
                () -> assertEquals(Optional.of(PROXY_WRITTEN_HOST), stripped,
                        "after the recipe only the managed family is left"));
    }

    /**
     * The other direction: the tie-breaker names the managed family, and the other de-facto
     * family is declared unmanaged. For a field both families state, the managed value wins with
     * and without the stripping; what the stripping takes away is the disagreement, which is
     * logged for the first resolution alone.
     */
    @Test
    @DisplayName("a tie-breaker that names the managed family resolves the managed value with and without the stripping")
    void precedenceOfTheManagedFamily() {
        ForwardedResolverConfig.Builder builder = ForwardedResolverConfig.builder()
                .managedFamilies(Set.of(ForwardedHeaderFamily.X_FORWARDED))
                .deFactoPrecedence(ForwardedResolverConfig.DeFactoFamily.X_FORWARDED);
        Map<String, List<String>> headers = bothDeFactoHosts();

        Optional<String> unstripped = resolve(builder, headers).host();
        strip(builder.build(), headers);
        Optional<String> stripped = resolve(builder, headers).host();

        assertAll(
                () -> assertEquals(Optional.of(PROXY_WRITTEN_HOST), unstripped),
                () -> LogAsserts.assertSingleLogMessagePresentContaining(TestLogLevel.WARN, "HTTP-127"),
                () -> assertEquals(Optional.of(PROXY_WRITTEN_HOST), stripped));
    }

    /**
     * The tie-breaker does not reach the context path: {@code X-ProxyContextPath} is read ahead of
     * {@code X-Forwarded-Prefix} whatever it names. A client-written context path therefore wins
     * over the one the proxy wrote, without a disagreement being logged, until it is stripped.
     */
    @ParameterizedTest(name = "under deFactoPrecedence({0})")
    @EnumSource(ForwardedResolverConfig.DeFactoFamily.class)
    @DisplayName("an unmanaged X-ProxyContextPath wins over the managed X-Forwarded-Prefix until it is stripped")
    void contextPathIsOutsideTheTieBreaker(ForwardedResolverConfig.DeFactoFamily precedence) {
        ForwardedResolverConfig.Builder builder = ForwardedResolverConfig.builder()
                .managedFamilies(Set.of(ForwardedHeaderFamily.X_FORWARDED))
                .deFactoPrecedence(precedence);
        Map<String, List<String>> headers = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        headers.put("X-Forwarded-Prefix", List.of("/app"));
        headers.put("X-ProxyContextPath", List.of("/other"));

        String unstripped = resolve(builder, headers).contextPath();
        strip(builder.build(), headers);
        String stripped = resolve(builder, headers).contextPath();

        assertAll(
                () -> assertEquals("/other", unstripped),
                ForwardedManagedFamiliesTest::assertNoDisagreementLogged,
                () -> assertEquals("/app", stripped));
    }

    /**
     * A field only the unmanaged header states is no disagreement, so the tie-breaker is not
     * read: the port in a client-written {@code X-ProxyHost} is taken beside a managed
     * {@code X-Forwarded-Host} that names no port.
     */
    @Test
    @DisplayName("a port only the unmanaged X-ProxyHost states is taken unopposed until it is stripped")
    void fieldOnlyTheUnmanagedHeaderStatesIsTakenUnopposed() {
        ForwardedResolverConfig.Builder builder = ForwardedResolverConfig.builder()
                .managedFamilies(Set.of(ForwardedHeaderFamily.X_FORWARDED))
                .deFactoPrecedence(ForwardedResolverConfig.DeFactoFamily.X_FORWARDED);
        Map<String, List<String>> headers = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        headers.put("X-Forwarded-Host", List.of(PROXY_WRITTEN_HOST));
        headers.put("X-ProxyHost", List.of(PROXY_WRITTEN_HOST + ":9443"));

        ResolvedForwarding unstripped = resolve(builder, headers);
        strip(builder.build(), headers);
        ResolvedForwarding stripped = resolve(builder, headers);

        assertAll(
                () -> assertEquals(Optional.of(PROXY_WRITTEN_HOST), unstripped.host()),
                () -> assertEquals(OptionalInt.of(9443), unstripped.port()),
                ForwardedManagedFamiliesTest::assertNoDisagreementLogged,
                () -> assertEquals(Optional.of(PROXY_WRITTEN_HOST), stripped.host()),
                () -> assertEquals(OptionalInt.empty(), stripped.port()));
    }

    /**
     * {@code Forwarded} is no de-facto family, so the tie-breaker never decides for or against it:
     * an unmanaged {@code Forwarded} header that names another host contests the field, and the
     * resolver drops it, until the header is stripped.
     */
    @Test
    @DisplayName("an unmanaged Forwarded header that disagrees costs the field until it is stripped")
    void unmanagedForwardedHeaderContestsTheField() {
        ForwardedResolverConfig.Builder builder = ForwardedResolverConfig.builder()
                .managedFamilies(Set.of(ForwardedHeaderFamily.X_FORWARDED))
                .deFactoPrecedence(ForwardedResolverConfig.DeFactoFamily.X_FORWARDED);
        Map<String, List<String>> headers = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        headers.put("X-Forwarded-Host", List.of(PROXY_WRITTEN_HOST));
        headers.put("Forwarded", List.of("host=" + CLIENT_WRITTEN_HOST));

        Optional<String> unstripped = resolve(builder, headers).host();
        strip(builder.build(), headers);
        Optional<String> stripped = resolve(builder, headers).host();

        assertAll(
                () -> assertEquals(Optional.empty(), unstripped),
                () -> assertEquals(Optional.of(PROXY_WRITTEN_HOST), stripped));
    }

    /**
     * Why the stripping is needed under a tie-breaker that names the managed family as well: where
     * the managed header is absent, the unmanaged one is resolved on its own.
     */
    @Test
    @DisplayName("an unmanaged header is resolved on its own where the managed one is absent, until it is stripped")
    void unmanagedHeaderAloneIsResolvedUntilStripped() {
        ForwardedResolverConfig.Builder builder = ForwardedResolverConfig.builder()
                .managedFamilies(Set.of(ForwardedHeaderFamily.X_FORWARDED))
                .deFactoPrecedence(ForwardedResolverConfig.DeFactoFamily.X_FORWARDED);
        Map<String, List<String>> headers = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        headers.put("X-ProxyHost", List.of(CLIENT_WRITTEN_HOST));

        Optional<String> unstripped = resolve(builder, headers).host();
        strip(builder.build(), headers);
        Optional<String> stripped = resolve(builder, headers).host();

        assertAll(
                () -> assertEquals(Optional.of(CLIENT_WRITTEN_HOST), unstripped),
                () -> assertEquals(Optional.empty(), stripped));
    }

    /** LogAsserts has no assertion for the absence of a text, so the records are read here. */
    private static void assertNoDisagreementLogged() {
        assertEquals(List.of(), TestLoggerFactory.getTestHandler()
                .resolveLogMessagesContaining(TestLogLevel.WARN, "HTTP-127").stream()
                .map(LogRecord::getMessage).toList(), "no disagreement of the de-facto families is logged");
    }

    private static Map<String, List<String>> bothDeFactoHosts() {
        Map<String, List<String>> headers = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        headers.put("X-Forwarded-Host", List.of(PROXY_WRITTEN_HOST));
        headers.put("X-ProxyHost", List.of(CLIENT_WRITTEN_HOST));
        return headers;
    }

    private static ResolvedForwarding resolve(ForwardedResolverConfig.Builder builder,
            Map<String, List<String>> headers) {
        ForwardedResolverConfig config = builder.trustAll(true).trustedProxies(Set.of("10.0.0.0/8")).build();
        return new ForwardedHeaderResolver(config, new SecurityEventCounter())
                .resolve(name -> headers.getOrDefault(name, List.of()));
    }
}
