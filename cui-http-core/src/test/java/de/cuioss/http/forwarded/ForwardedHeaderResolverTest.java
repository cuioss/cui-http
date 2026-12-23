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
import de.cuioss.http.security.monitoring.SecurityEventCounter;
import de.cuioss.test.generator.Generators;
import de.cuioss.test.generator.TypedGenerator;
import de.cuioss.test.generator.junit.EnableGeneratorController;
import de.cuioss.test.juli.LogAsserts;
import de.cuioss.test.juli.TestLogLevel;
import de.cuioss.test.juli.TestLoggerFactory;
import de.cuioss.test.juli.junit5.EnableTestLogger;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.*;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.*;

@EnableTestLogger
@EnableGeneratorController
@DisplayName("ForwardedHeaderResolver")
@SuppressWarnings("java:S5778") // assertThrows lambdas intentionally wrap the whole failing call chain
class ForwardedHeaderResolverTest {

    /** Every port the resolver honors: the whole 1..65535 range. */
    private static final TypedGenerator<Integer> VALID_PORTS = Generators.integers(1, 65_535);

    private static Function<String, List<String>> headers(Map<String, String> values) {
        Map<String, String> copy = new HashMap<>(values);
        return name -> {
            String value = copy.get(name);
            return value == null ? null : List.of(value);
        };
    }

    private static ForwardedHeaderResolver resolver(ForwardedResolverConfig config) {
        return new ForwardedHeaderResolver(config, new SecurityEventCounter());
    }

    private static ForwardedHeaderResolver trustAllResolver() {
        return resolver(ForwardedResolverConfig.builder().trustAll(true).build());
    }

    private static ForwardedHeaderResolver lenientResolver() {
        return resolver(ForwardedResolverConfig.builder().trustAll(true)
                .securityConfig(SecurityConfiguration.lenient()).build());
    }

    @Nested
    @DisplayName("Constructor")
    class Constructor {

        @Test
        @DisplayName("rejects null arguments")
        void rejectsNullArguments() {
            assertThrows(NullPointerException.class,
                    () -> new ForwardedHeaderResolver(null, new SecurityEventCounter()));
            assertThrows(NullPointerException.class,
                    () -> new ForwardedHeaderResolver(ForwardedResolverConfig.secureDefault(), null));
        }

        @Test
        @DisplayName("resolve rejects a null header lookup")
        void resolveRejectsNullLookup() {
            assertThrows(NullPointerException.class, () -> trustAllResolver().resolve(null));
        }
    }

    /**
     * {@code resolve} is fail-safe, not exception-free: no rejected or untrusted header value
     * produces an exception, but a broken caller contract still does. These cases make that
     * distinction falsifiable rather than leaving the old "never throws" claim unchecked.
     */
    @Nested
    @DisplayName("Exception propagation")
    class ExceptionPropagation {

        @Test
        @DisplayName("throws NullPointerException for a null header lookup")
        void throwsOnNullLookup() {
            assertThrows(NullPointerException.class, () -> trustAllResolver().resolve(null));
        }

        @Test
        @DisplayName("propagates a RuntimeException thrown by the caller-supplied lookup")
        void propagatesLookupFailure() {
            Function<String, List<String>> failing = name -> {
                throw new IllegalStateException("header accessor unavailable");
            };

            var thrown = assertThrows(IllegalStateException.class,
                    () -> trustAllResolver().resolve(failing));
            assertEquals("header accessor unavailable", thrown.getMessage(),
                    "a broken accessor must surface, not be swallowed into an empty result");
        }
    }

    @Nested
    @DisplayName("Secure default")
    class SecureDefault {

        @Test
        @DisplayName("ignores every forwarded header")
        void ignoresEverything() {
            var lookup = headers(Map.of(
                    "X-Forwarded-Proto", "https",
                    "X-Forwarded-Host", "app.example.com",
                    "X-Forwarded-Port", "8443",
                    "X-Forwarded-Prefix", "/ui",
                    "X-Forwarded-For", "203.0.113.7"));

            assertEquals(ResolvedForwarding.empty(), resolver(ForwardedResolverConfig.secureDefault()).resolve(lookup));
        }

        @Test
        @DisplayName("resolves an un-proxied request to empty")
        void unproxiedRequestIsEmpty() {
            assertEquals(ResolvedForwarding.empty(), trustAllResolver().resolve(headers(Map.of())));
        }
    }

    @Nested
    @DisplayName("Scheme")
    class Scheme {

        @Test
        @DisplayName("honors X-Forwarded-Proto and lowercases it")
        void honorsXForwardedProto() {
            var result = trustAllResolver().resolve(headers(Map.of("X-Forwarded-Proto", "HTTPS")));
            assertEquals("https", result.scheme().orElseThrow());
        }

        @Test
        @DisplayName("honors a lone X-ProxyScheme, and a lone RFC 7239 proto")
        void precedence() {
            assertEquals("http", trustAllResolver()
                    .resolve(headers(Map.of("X-ProxyScheme", "http"))).scheme().orElseThrow());
            assertEquals("https", trustAllResolver()
                    .resolve(headers(Map.of("Forwarded", "proto=https;host=x"))).scheme().orElseThrow());
        }

        @Test
        @DisplayName("takes the last token of a comma-separated list")
        void lastTokenOfList() {
            assertEquals("http", trustAllResolver()
                            .resolve(headers(Map.of("X-Forwarded-Proto", "https, http"))).scheme().orElseThrow(),
                    "the nearest hop appends last, so its scheme wins");
        }

        @Test
        @DisplayName("honors agreeing X-Forwarded-Proto and RFC 7239 proto")
        void agreeingSourcesHonored() {
            var result = trustAllResolver().resolve(headers(Map.of(
                    "X-Forwarded-Proto", "https",
                    "Forwarded", "proto=https")));

            assertEquals("https", result.scheme().orElseThrow());
        }

        @Test
        @DisplayName("drops the scheme and warns when the two sources disagree")
        void disagreeingSourcesDropped() {
            var result = trustAllResolver().resolve(headers(Map.of(
                    "X-Forwarded-Proto", "https",
                    "Forwarded", "proto=http")));

            assertTrue(result.scheme().isEmpty(), "a forged source must not win by precedence");
            LogAsserts.assertLogMessagePresentContaining(TestLogLevel.WARN, "sources disagree");
        }

        @Test
        @DisplayName("drops a non-http(s) scheme")
        void dropsUnknownScheme() {
            assertTrue(trustAllResolver()
                    .resolve(headers(Map.of("X-Forwarded-Proto", "ftp"))).scheme().isEmpty());
        }

        @Test
        @DisplayName("is not honored without trustAll")
        void notHonoredWithoutTrustAll() {
            assertTrue(resolver(ForwardedResolverConfig.secureDefault())
                    .resolve(headers(Map.of("X-Forwarded-Proto", "https"))).scheme().isEmpty());
        }
    }

    @Nested
    @DisplayName("Host and port")
    class HostAndPort {

        @Test
        @DisplayName("honors a plain host")
        void plainHost() {
            var result = trustAllResolver().resolve(headers(Map.of("X-Forwarded-Host", "app.example.com")));
            assertEquals("app.example.com", result.host().orElseThrow());
            assertTrue(result.port().isEmpty());
        }

        @Test
        @DisplayName("splits host:port into host and port")
        void splitsHostPort() {
            var result = trustAllResolver().resolve(headers(Map.of("X-Forwarded-Host", "app.example.com:8443")));
            assertEquals("app.example.com", result.host().orElseThrow());
            assertEquals(8443, result.port().orElseThrow());
        }

        @Test
        @DisplayName("keeps bracketed IPv6 host and its port")
        void bracketedIpv6Host() {
            var result = trustAllResolver().resolve(headers(Map.of("X-Forwarded-Host", "[2001:db8::1]:8443")));
            assertEquals("[2001:db8::1]", result.host().orElseThrow());
            assertEquals(8443, result.port().orElseThrow());
        }

        @Test
        @DisplayName("X-Forwarded-Port overrides a port carried by the host")
        void explicitPortOverridesHostPort() {
            var result = trustAllResolver().resolve(headers(Map.of(
                    "X-Forwarded-Host", "app.example.com:8443",
                    "X-Forwarded-Port", "9000")));
            assertEquals(9000, result.port().orElseThrow());
        }

        @Test
        @DisplayName("takes the last token of a comma-separated host list")
        void lastHostTokenOfList() {
            assertEquals("app.example.com", trustAllResolver()
                            .resolve(headers(Map.of("X-Forwarded-Host", "attacker.example, app.example.com")))
                            .host().orElseThrow(),
                    "the nearest hop appends last, so its host wins");
        }

        @Test
        @DisplayName("takes the last token of a comma-separated port list")
        void lastPortTokenOfList() {
            // Both tokens are drawn from the whole legal range, so the rule is asserted as "the last
            // token wins" rather than as a property of one hand-picked pair.
            int prepended = VALID_PORTS.next();
            int nearestHop = VALID_PORTS.next();

            assertEquals(OptionalInt.of(nearestHop), trustAllResolver()
                            .resolve(headers(Map.of("X-Forwarded-Port", prepended + ", " + nearestHop))).port(),
                    "the nearest hop appends last, so its port wins");
        }

        @Test
        @DisplayName("honors a lone X-ProxyHost, and a lone RFC 7239 host")
        void hostPrecedence() {
            assertEquals("proxy.example.com", trustAllResolver()
                    .resolve(headers(Map.of("X-ProxyHost", "proxy.example.com"))).host().orElseThrow());
            assertEquals("rfc.example.com", trustAllResolver()
                    .resolve(headers(Map.of("Forwarded", "host=rfc.example.com"))).host().orElseThrow());
        }

        @Test
        @DisplayName("honors agreeing X-Forwarded-Host and RFC 7239 host")
        void agreeingHostSourcesHonored() {
            var result = trustAllResolver().resolve(headers(Map.of(
                    "X-Forwarded-Host", "app.example.com",
                    "Forwarded", "host=app.example.com")));

            assertEquals("app.example.com", result.host().orElseThrow());
        }

        @Test
        @DisplayName("drops the host and warns when the two sources disagree")
        void disagreeingHostSourcesDropped() {
            var result = trustAllResolver().resolve(headers(Map.of(
                    "X-Forwarded-Host", "app.example.com",
                    "Forwarded", "host=attacker.example")));

            assertTrue(result.host().isEmpty(), "a forged source must not win by precedence");
            LogAsserts.assertLogMessagePresentContaining(TestLogLevel.WARN, "sources disagree");
        }

        @Test
        @DisplayName("honors a host both sources name when only one of them also carries the port")
        void hostSplitAcrossPortHeaderHonored() {
            var result = trustAllResolver().resolve(headers(Map.of(
                    "X-Forwarded-Host", "app.example.com",
                    "X-Forwarded-Port", "8443",
                    "Forwarded", "host=\"app.example.com:8443\"")));

            assertAll("the sources are compared host against host and port against port",
                    () -> assertEquals("app.example.com", result.host().orElseThrow(),
                            "both sources name the same host; only the port placement differs, and "
                                    + "comparing the pair as one record used to drop the host over it"),
                    () -> assertEquals(8443, result.port().orElseThrow(),
                            "the explicit port header resolves on its own"));
        }

        @Test
        @DisplayName("a host disagreement drops the host without taking the port with it")
        void disagreeingHostKeepsExplicitPort() {
            var result = trustAllResolver().resolve(headers(Map.of(
                    "X-Forwarded-Host", "app.example.com",
                    "X-Forwarded-Port", "8443",
                    "Forwarded", "host=\"attacker.example:8443\"")));

            assertAll("the drop is scoped to the field that actually disagreed",
                    () -> assertTrue(result.host().isEmpty(),
                            "the two sources name different hosts, so neither may be honored"),
                    () -> assertEquals(8443, result.port().orElseThrow(),
                            "the port was never in dispute, so the host conflict must not erase it"));
            LogAsserts.assertLogMessagePresentContaining(TestLogLevel.WARN, "sources disagree");
        }

        /**
         * The sibling of {@link #disagreeingHostKeepsExplicitPort()}, and the case it does
         * <em>not</em> cover: there the surviving port came from a separate header that both sides
         * corroborated, here the only source for it is the very {@code host[:port]} value the host
         * comparison just proved forged.
         */
        @Test
        @DisplayName("a rejected host's own embedded port falls with it unless another source states it")
        void disagreeingHostWithholdsItsOwnEmbeddedPort() {
            var uncorroborated = trustAllResolver().resolve(headers(Map.of(
                    "X-Forwarded-Host", "attacker.example:6666",
                    "Forwarded", "host=legit-host.example")));
            var corroborated = trustAllResolver().resolve(headers(Map.of(
                    "X-Forwarded-Host", "attacker.example:6666",
                    "Forwarded", "host=\"legit-host.example:6666\"")));

            assertAll("host and port come from ONE raw value, so proving that value forged discredits both",
                    () -> assertTrue(uncorroborated.host().isEmpty(),
                            "the two sources name different hosts, so neither host may be honored"),
                    () -> assertTrue(uncorroborated.port().isEmpty(),
                            "6666 was carried by the value just proven forged and no other source states "
                                    + "a port, so the RFC side's silence must not let it through unopposed"),
                    () -> assertTrue(corroborated.host().isEmpty(),
                            "the hosts still disagree in the control case"),
                    () -> assertEquals(6666, corroborated.port().orElseThrow(),
                            "here the RFC 7239 host directive states the same port independently, so the "
                                    + "port stands on that corroboration rather than on the rejected value"));
            LogAsserts.assertLogMessagePresentContaining(TestLogLevel.WARN, "sources disagree");
        }

        /**
         * The mirror of {@link #disagreeingHostWithholdsItsOwnEmbeddedPort()} with the sides
         * swapped: here the {@code Forwarded} header is the side carrying the forged
         * {@code host[:port]} token and the de-facto side names a bare host. The discredit rule
         * must be symmetric, because which side an attacker can reach is not something the resolver
         * gets to assume — scoping it to the de-facto side let the same smuggle through in the other
         * direction, with the trusted side's silence about the port standing in for corroboration.
         */
        @Test
        @DisplayName("a rejected RFC 7239 host's own embedded port falls with it unless another source states it")
        void disagreeingRfcHostWithholdsItsOwnEmbeddedPort() {
            var uncorroborated = trustAllResolver().resolve(headers(Map.of(
                    "X-Forwarded-Host", "legit-host.example",
                    "Forwarded", "host=\"attacker.example:6666\"")));
            var corroborated = trustAllResolver().resolve(headers(Map.of(
                    "X-Forwarded-Host", "legit-host.example:6666",
                    "Forwarded", "host=\"attacker.example:6666\"")));

            assertAll("the RFC 7239 host directive states host and port in ONE value too",
                    () -> assertTrue(uncorroborated.host().isEmpty(),
                            "the two sources name different hosts, so neither host may be honored"),
                    () -> assertTrue(uncorroborated.port().isEmpty(),
                            "6666 was carried by the Forwarded token just proven forged and no other "
                                    + "source states a port, so the de-facto side's silence must not let "
                                    + "it through unopposed"),
                    () -> assertTrue(corroborated.host().isEmpty(),
                            "the hosts still disagree in the control case"),
                    () -> assertEquals(6666, corroborated.port().orElseThrow(),
                            "here X-Forwarded-Host states the same port independently, so the port "
                                    + "stands on that corroboration rather than on the rejected value"));
            LogAsserts.assertLogMessagePresentContaining(TestLogLevel.WARN, "sources disagree");
        }

        @Test
        @DisplayName("a port disagreement drops the port without taking the agreed host with it")
        void disagreeingPortKeepsHost() {
            var result = trustAllResolver().resolve(headers(Map.of(
                    "X-Forwarded-Host", "app.example.com:8443",
                    "Forwarded", "host=\"app.example.com:9000\"")));

            assertAll("the drop is scoped to the field that actually disagreed",
                    () -> assertEquals("app.example.com", result.host().orElseThrow(),
                            "both sources name the same host, so the conflicting port must not erase it"),
                    () -> assertTrue(result.port().isEmpty(),
                            "8443 against 9000 is a real conflict, so no port may be honored"));
            LogAsserts.assertLogMessagePresentContaining(TestLogLevel.WARN, "sources disagree");
        }

        @Test
        @DisplayName("an RFC 7239 host naming no port does not contest the port the de-facto host carried")
        void rfcHostWithoutPortDoesNotContestHostPort() {
            var result = trustAllResolver().resolve(headers(Map.of(
                    "X-Forwarded-Host", "app.example.com:8443",
                    "Forwarded", "host=app.example.com")));

            assertAll("silence about the port is a non-statement at this stage too",
                    () -> assertEquals("app.example.com", result.host().orElseThrow()),
                    () -> assertEquals(8443, result.port().orElseThrow(),
                            "the Forwarded host directive named a bare host, so it contradicts no port"));
            LogAsserts.assertNoLogMessagePresent(TestLogLevel.WARN, ForwardedHeaderResolver.class);
        }

        /**
         * The mirror of {@link #rfcHostWithoutPortDoesNotContestHostPort()} with the sides swapped.
         * The RFC side scopes its statement to the directive's own token; the de-facto side must
         * scope its statement to the header's own token too, rather than to whether the family was
         * sent at all — a family that was sent but named a bare host made no port claim to contest
         * with.
         */
        @Test
        @DisplayName("a de-facto host naming no port does not contest the port the RFC 7239 host carried")
        void deFactoHostWithoutPortDoesNotContestRfcHostPort() {
            var result = trustAllResolver().resolve(headers(Map.of(
                    "X-Forwarded-Host", "app.example.com",
                    "Forwarded", "host=\"app.example.com:8443\"")));

            assertAll("silence about the port is a non-statement on the de-facto side too",
                    () -> assertEquals("app.example.com", result.host().orElseThrow(),
                            "both sources name the same host"),
                    () -> assertEquals(8443, result.port().orElseThrow(),
                            "X-Forwarded-Host named a bare host, so it contradicts no port and the "
                                    + "Forwarded directive's own port stands unopposed"));
            LogAsserts.assertNoLogMessagePresent(TestLogLevel.WARN, ForwardedHeaderResolver.class);
        }

        /**
         * The mirror of {@link #malformedRfcHostPortContestsExplicitPort()} with the sides swapped,
         * on the {@code host[:port]} fallback the two families share. An
         * {@code X-Forwarded-Host: h:bogus} DID carry a port token, so it states a port and must
         * contest the one the RFC 7239 {@code host} directive carried, exactly as a well-formed
         * conflicting one does. Deriving the de-facto statement from the <em>parsed</em> port value
         * instead made one unparseable character indistinguishable from genuine silence, so the RFC
         * port was returned unopposed and unlogged — leaving this class's headline reconciliation
         * rule applied to only one of its two mirror sides.
         *
         * <p>{@link #deFactoHostWithoutPortDoesNotContestRfcHostPort()} is this case's matched
         * control: the same header pair with a genuinely absent de-facto port token, where the RFC
         * directive's port still stands unopposed and quietly. Without that control the fix could be
         * satisfied by making every present de-facto host header contest the port.</p>
         */
        @Test
        @DisplayName("a malformed port in the de-facto host header still contests the RFC 7239 host port")
        void malformedDeFactoHostPortContestsRfcHostPort() {
            var result = trustAllResolver().resolve(headers(Map.of(
                    "X-Forwarded-Host", "app.example.com:bogus",
                    "Forwarded", "host=\"app.example.com:9999\"")));

            assertAll("a port token that was present but unparseable is a statement on this side too",
                    () -> assertTrue(result.host().isEmpty(),
                            "the unreadable port suffix makes the whole X-Forwarded-Host token "
                                    + "malformed, so that side resolves to no host at all, disagrees "
                                    + "with the host the Forwarded directive names, and the field is "
                                    + "dropped fail-closed — a stronger outcome than the earlier one, "
                                    + "which honored the host half of a token whose other half could "
                                    + "not be read"),
                    () -> assertTrue(result.port().isEmpty(),
                            "X-Forwarded-Host carried a port token, so it contests the Forwarded "
                                    + "directive's port and the field fails closed"));
            LogAsserts.assertLogMessagePresentContaining(TestLogLevel.WARN, "sources disagree");
        }

        @Test
        @DisplayName("an explicit port header agreeing with the RFC 7239 host port is honored")
        void explicitPortAgreeingWithRfcHonored() {
            var result = trustAllResolver().resolve(headers(Map.of(
                    "X-Forwarded-Host", "app.example.com",
                    "X-Forwarded-Port", "8443",
                    "Forwarded", "host=\"app.example.com:8443\"")));

            assertAll("both sources state the same port, so it stands",
                    () -> assertEquals("app.example.com", result.host().orElseThrow()),
                    () -> assertEquals(8443, result.port().orElseThrow()));
            LogAsserts.assertNoLogMessagePresent(TestLogLevel.WARN, ForwardedHeaderResolver.class);
        }

        @Test
        @DisplayName("an explicit port header conflicting with the RFC 7239 host port is dropped")
        void explicitPortConflictingWithRfcDropped() {
            var result = trustAllResolver().resolve(headers(Map.of(
                    "X-Forwarded-Host", "app.example.com",
                    "X-Forwarded-Port", "8443",
                    "Forwarded", "host=\"app.example.com:9000\"")));

            assertAll("an explicit port header is reconciled like every other field, not honored unopposed",
                    () -> assertEquals("app.example.com", result.host().orElseThrow(),
                            "the hosts agree, so the port conflict must stay scoped to the port"),
                    () -> assertTrue(result.port().isEmpty(),
                            "a forged X-Forwarded-Port must not win over the Forwarded header by "
                                    + "skipping the disagreement check"));
            LogAsserts.assertLogMessagePresentContaining(TestLogLevel.WARN, "sources disagree");
        }

        @Test
        @DisplayName("an explicit port header stands when the Forwarded header states no host at all")
        void explicitPortStandsWithoutRfcHost() {
            var result = trustAllResolver().resolve(headers(Map.of(
                    "X-Forwarded-Port", "8443",
                    "Forwarded", "proto=https")));

            assertAll("a Forwarded header that never spoke about the host contests no port",
                    () -> assertEquals("https", result.scheme().orElseThrow()),
                    () -> assertEquals(8443, result.port().orElseThrow()));
            LogAsserts.assertNoLogMessagePresent(TestLogLevel.WARN, ForwardedHeaderResolver.class);
        }

        /**
         * The mirror of {@link #explicitPortConflictingWithRfcDropped()} for a port token that was
         * written but cannot be parsed. A {@code host="h:bogus"} directive DID carry a port token,
         * so it states a port and must contest an explicit port header exactly as a well-formed
         * conflicting one does — otherwise a single unparseable character in the RFC 7239 token
         * turns the fail-closed disagreement check off and lets the de-facto port through
         * unopposed, which is the inverse of the fail-closed intent.
         */
        @Test
        @DisplayName("a malformed port in the RFC 7239 host directive still contests an explicit port header")
        void malformedRfcHostPortContestsExplicitPort() {
            var result = trustAllResolver().resolve(headers(Map.of(
                    "X-Forwarded-Host", "app.example.com",
                    "X-Forwarded-Port", "8443",
                    "Forwarded", "host=\"app.example.com:bogus\"")));

            assertAll("a port token that was present but unparseable is a statement, not silence",
                    () -> assertTrue(result.host().isEmpty(),
                            "the unreadable port suffix makes the whole Forwarded host directive "
                                    + "malformed, so the RFC side resolves to no host at all, disagrees "
                                    + "with the host X-Forwarded-Host names, and the field is dropped "
                                    + "fail-closed — the mirror of the de-facto case, and a stronger "
                                    + "outcome than honoring the readable half of the token"),
                    () -> assertTrue(result.port().isEmpty(),
                            "the Forwarded directive carried a port token, so it contests the "
                                    + "explicit port header and the field fails closed"));
            LogAsserts.assertLogMessagePresentContaining(TestLogLevel.WARN, "sources disagree");
        }

        /**
         * The matched control for {@link #malformedRfcHostPortContestsExplicitPort()}: a directive
         * naming a bare host carries no port token at all, so it still says nothing about the port
         * and the explicit port header stands unopposed. Distinguishing "no port token" from "port
         * token present but unparseable" is the whole of the rule — without this control the fix
         * could be satisfied by making every RFC host directive contest the port.
         */
        @Test
        @DisplayName("control: a genuinely absent port token still does not contest an explicit port header")
        void absentRfcPortDoesNotContestExplicitPort() {
            var result = trustAllResolver().resolve(headers(Map.of(
                    "X-Forwarded-Host", "app.example.com",
                    "X-Forwarded-Port", "8443",
                    "Forwarded", "host=app.example.com")));

            assertAll("silence about the port remains a non-statement",
                    () -> assertEquals("app.example.com", result.host().orElseThrow()),
                    () -> assertEquals(8443, result.port().orElseThrow(),
                            "the Forwarded host directive named a bare host, so it contests no port"));
            LogAsserts.assertNoLogMessagePresent(TestLogLevel.WARN, ForwardedHeaderResolver.class);
        }

        @Test
        @DisplayName("drops an out-of-range or non-numeric port")
        void dropsInvalidPort() {
            // The two range edges stay pinned; the drawn value covers the open domain above the
            // upper edge, which three hand-picked literals only sampled once.
            int aboveRange = Generators.integers(65_536, Integer.MAX_VALUE).next();
            int insideRange = VALID_PORTS.next();

            assertAll("a port outside 1..65535, or one that is not a number, is dropped",
                    () -> assertEquals(OptionalInt.empty(), portResolvedFrom(Integer.toString(aboveRange)),
                            () -> aboveRange + " is above the range"),
                    () -> assertEquals(OptionalInt.empty(), portResolvedFrom("65536"), "the first value above the range"),
                    () -> assertEquals(OptionalInt.empty(), portResolvedFrom("0"), "the first value below the range"),
                    () -> assertEquals(OptionalInt.empty(), portResolvedFrom("abc"), "not a number at all"),
                    // Positive control: the same header honors a drawn in-range port, so the empty
                    // results above are attributable to the value and not to the header being ignored.
                    () -> assertEquals(OptionalInt.of(insideRange), portResolvedFrom(Integer.toString(insideRange)),
                            () -> insideRange + " is inside the range"));
        }

        private OptionalInt portResolvedFrom(String portHeaderValue) {
            return trustAllResolver().resolve(headers(Map.of("X-Forwarded-Port", portHeaderValue))).port();
        }

        @Test
        @DisplayName("rejects a host carrying a path separator")
        void rejectsHostWithPath() {
            assertTrue(trustAllResolver()
                    .resolve(headers(Map.of("X-Forwarded-Host", "evil.com/path"))).host().isEmpty());
        }

        @Test
        @DisplayName("rejects a host carrying an embedded userinfo delimiter")
        void rejectsHostWithUserinfoDelimiter() {
            // "real-host@attacker.example" composed into "https://real-host@attacker.example/" is
            // resolved by most URL parsers as userinfo "real-host" on host "attacker.example" —
            // the same host-confusion class the path-separator guard already defends against.
            assertTrue(trustAllResolver()
                    .resolve(headers(Map.of("X-Forwarded-Host", "real-host@attacker.example")))
                    .host().isEmpty());
        }

        @Test
        @DisplayName("rejects a host carrying an embedded fragment or query delimiter")
        void rejectsHostWithFragmentOrQueryDelimiter() {
            assertAll(
                    () -> assertTrue(trustAllResolver()
                            .resolve(headers(Map.of("X-Forwarded-Host", "evil.com#attacker.example")))
                            .host().isEmpty()),
                    () -> assertTrue(trustAllResolver()
                            .resolve(headers(Map.of("X-Forwarded-Host", "evil.com?attacker.example")))
                            .host().isEmpty()));
        }

        /**
         * The bracketed branch already refused a trailer that is not {@code :digits}; the
         * unbracketed one used to keep the host and merely drop the port, so half of a token whose
         * other half is unreadable was still honored. {@link #splitsHostPort()} is the matched
         * positive control that a well-formed {@code host:port} still resolves, and
         * {@link #dropsInvalidPort()} keeps the different case — a digit run whose value is out of
         * range — visible as one that drops only the port.
         */
        @Test
        @DisplayName("rejects the whole token when an unbracketed port suffix is not a digit run")
        void rejectsMalformedUnbracketedPortSuffix() {
            assertAll("a token whose port is written but unreadable yields no host either",
                    () -> assertTrue(trustAllResolver()
                                    .resolve(headers(Map.of("X-Forwarded-Host", "app.example.com:bogus")))
                                    .host().isEmpty(),
                            "the suffix is not a digit run, so the token is malformed as a token"),
                    () -> assertEquals("app.example.com", trustAllResolver()
                                    .resolve(headers(Map.of("X-Forwarded-Host", "app.example.com:70000")))
                                    .host().orElseThrow(),
                            "an out-of-range but well-formed digit run is a different case: the token "
                                    + "is readable, so the host stands and only the port is dropped"));
        }

        @Test
        @DisplayName("rejects an unbracketed multi-colon (IPv6) host")
        void rejectsUnbracketedIpv6Host() {
            assertTrue(trustAllResolver()
                            .resolve(headers(Map.of("X-Forwarded-Host", "2001:db8::1"))).host().isEmpty(),
                    "an IPv6 host must be bracketed to be honored, or the composed authority is malformed");
        }

        @Test
        @DisplayName("rejects trailing content after a bracketed host")
        void rejectsBracketTrailingContent() {
            assertAll("bracket trailing content",
                    () -> assertTrue(trustAllResolver()
                            .resolve(headers(Map.of("X-Forwarded-Host", "[::1]garbage"))).host().isEmpty()),
                    () -> assertTrue(trustAllResolver()
                            .resolve(headers(Map.of("X-Forwarded-Host", "[::1]x:8443"))).host().isEmpty()),
                    () -> assertTrue(trustAllResolver()
                            .resolve(headers(Map.of("X-Forwarded-Host", "[::1]:"))).host().isEmpty()));
        }

        @Test
        @DisplayName("rejects a bracketed host whose contents are not an IP literal")
        void rejectsBracketedNonLiteralHost() {
            assertAll("bracket contents",
                    // Positive control: a well-formed bracketed literal IS honored, so the empty
                    // results below are attributable to the bracket contents and not to the
                    // bracketed form being rejected wholesale.
                    () -> assertEquals(Optional.of("[2001:db8::1]"), trustAllResolver()
                            .resolve(headers(Map.of("X-Forwarded-Host", "[2001:db8::1]"))).host()),
                    () -> assertTrue(trustAllResolver()
                                    .resolve(headers(Map.of("X-Forwarded-Host", "[]"))).host().isEmpty(),
                            "empty brackets carry no literal, so they compose an invalid authority"),
                    () -> assertTrue(trustAllResolver()
                                    .resolve(headers(Map.of("X-Forwarded-Host", "[not-an-ip]"))).host().isEmpty(),
                            "the brackets promise an IP literal; a non-literal must not reach a consumer"));
        }

        @Test
        @DisplayName("rejects a port that is not digit-only")
        void rejectsNonDigitPort() {
            assertAll("digit-only port",
                    () -> assertTrue(trustAllResolver()
                                    .resolve(headers(Map.of("X-Forwarded-Port", "+443"))).port().isEmpty(),
                            "Integer.parseInt would otherwise honor the leading plus"),
                    () -> assertTrue(trustAllResolver()
                            .resolve(headers(Map.of("X-Forwarded-Port", "+0"))).port().isEmpty()),
                    () -> assertTrue(trustAllResolver()
                            .resolve(headers(Map.of("X-Forwarded-Port", "4 43"))).port().isEmpty()),
                    () -> assertTrue(trustAllResolver()
                            .resolve(headers(Map.of("X-Forwarded-Port", "-1"))).port().isEmpty()));
        }

        /**
         * The host guard is an <em>allow-list</em> grammar, so a delimiter nobody enumerated is
         * rejected because it was never admitted. Each entry of the hostile population carries a
         * character the previous deny-list never named — a quote, angle brackets, a semicolon, a
         * percent-encoded path separator, a stray closing bracket, and a Cyrillic homoglyph — and
         * every one of them must yield no host at all.
         *
         * <p>The population lives in {@link ForwardedHostGenerator} rather than inline here, so the
         * adversarial input set has one home; {@link #stillHonorsValidForms()} is the matched
         * positive control that keeps these empty results attributable to the characters rather
         * than to a blanket rejection.</p>
         */
        @ParameterizedTest
        @MethodSource("de.cuioss.http.forwarded.ForwardedHostGenerator#hostileHosts")
        @DisplayName("rejects a host carrying a character the reg-name grammar does not admit")
        void rejectsHostOutsideRegNameGrammar(String hostileHost) {
            assertTrue(trustAllResolver()
                            .resolve(headers(Map.of("X-Forwarded-Host", hostileHost))).host().isEmpty(),
                    () -> "the grammar admits only ASCII letters, digits, '-' and '_' per label, so "
                            + hostileHost + " must not reach a consumer");
        }

        /**
         * A trailing root dot is a legal FQDN spelling in DNS, but the grammar's dot-split turns it
         * into an empty final label and rejects it. Pinned as its own named case because it is an
         * operator decision rather than a consequence of the character set — a future relaxation
         * must change this assertion deliberately rather than silently.
         */
        @Test
        @DisplayName("rejects a host with a trailing root dot")
        void rejectsTrailingRootDot() {
            assertTrue(trustAllResolver()
                            .resolve(headers(Map.of("X-Forwarded-Host", "app.example.com."))).host().isEmpty(),
                    "the dot-split produces an empty final label, which no label may be");
        }

        /**
         * Underscore is admitted <em>inside</em> a label but not at its edges, so a leading-underscore
         * label stays rejected — matching {@code IpAddresses.parseChainEntry}'s unusable-entry
         * fixture. {@link #stillHonorsValidForms()} carries the matched positive control
         * ({@code my_service.internal}) that makes this rejection about the position of the
         * underscore rather than about the character.
         */
        @Test
        @DisplayName("rejects a leading-underscore label")
        void rejectsLeadingUnderscoreLabel() {
            assertTrue(trustAllResolver()
                            .resolve(headers(Map.of("X-Forwarded-Host", "_hidden"))).host().isEmpty(),
                    "a label may carry an underscore but may not start with one");
        }

        @Test
        @DisplayName("still honors the valid host and port forms the guards must not affect")
        void stillHonorsValidForms() {
            assertAll("positive controls",
                    () -> assertEquals("[2001:db8::1]", trustAllResolver()
                            .resolve(headers(Map.of("X-Forwarded-Host", "[2001:db8::1]:8443"))).host().orElseThrow()),
                    () -> assertEquals("app.example.com", trustAllResolver()
                            .resolve(headers(Map.of("X-Forwarded-Host", "app.example.com:8443"))).host().orElseThrow()),
                    () -> assertEquals("my-app.example.com", trustAllResolver()
                                    .resolve(headers(Map.of("X-Forwarded-Host", "my-app.example.com"))).host().orElseThrow(),
                            "a hyphen inside a label is admitted, so the grammar is an allow-list and "
                                    + "not a blanket rejection of anything unusual"),
                    () -> assertEquals("my_service.internal", trustAllResolver()
                                    .resolve(headers(Map.of("X-Forwarded-Host", "my_service.internal"))).host().orElseThrow(),
                            "an underscore inside a label is admitted too, so a service name that "
                                    + "carries one still resolves"),
                    () -> assertEquals(8443, trustAllResolver()
                            .resolve(headers(Map.of("X-Forwarded-Port", "8443"))).port().orElseThrow()));
        }

        @Test
        @DisplayName("host and port are not honored without trustAll")
        void notHonoredWithoutTrustAll() {
            var result = resolver(ForwardedResolverConfig.secureDefault())
                    .resolve(headers(Map.of("X-Forwarded-Host", "app.example.com:8443")));
            assertTrue(result.host().isEmpty());
            assertTrue(result.port().isEmpty());
        }
    }

    /**
     * The two de-facto families are reconciled against each other BEFORE the RFC 7239 comparison.
     * A fixed first-present order silently let an attacker-supplied {@code X-Forwarded-*} override
     * the {@code X-Proxy*} value a deployment's own ingress writes; these cases pin the
     * reconciliation and the tie-breaker that replaced it.
     */
    @Nested
    @DisplayName("De-facto family reconciliation")
    class DeFactoFamilyReconciliation {

        private ForwardedHeaderResolver preferring(ForwardedResolverConfig.DeFactoFamily family) {
            return resolver(ForwardedResolverConfig.builder()
                    .trustAll(true)
                    .deFactoPrecedence(family)
                    .build());
        }

        @Test
        @DisplayName("agreeing families resolve their common scheme without a disagreement warning")
        void agreeingFamiliesResolveQuietly() {
            var result = trustAllResolver().resolve(headers(Map.of(
                    "X-Forwarded-Proto", "https",
                    "X-ProxyScheme", "https")));

            assertEquals("https", result.scheme().orElseThrow());
            LogAsserts.assertNoLogMessagePresent(TestLogLevel.WARN, ForwardedHeaderResolver.class);
        }

        @Test
        @DisplayName("disagreeing schemes resolve to X-Forwarded-Proto under the default knob, and warn")
        void disagreeingSchemesUseDefaultPrecedence() {
            var result = trustAllResolver().resolve(headers(Map.of(
                    "X-Forwarded-Proto", "https",
                    "X-ProxyScheme", "http")));

            assertEquals("https", result.scheme().orElseThrow(),
                    "the default knob reproduces the historical first-present-wins outcome");
            LogAsserts.assertLogMessagePresentContaining(TestLogLevel.WARN, "de-facto families disagree");
        }

        @Test
        @DisplayName("disagreeing schemes resolve to X-ProxyScheme when that family is configured")
        void disagreeingSchemesHonorConfiguredFamily() {
            var result = preferring(ForwardedResolverConfig.DeFactoFamily.X_PROXY)
                    .resolve(headers(Map.of(
                            "X-Forwarded-Proto", "https",
                            "X-ProxyScheme", "http")));

            assertEquals("http", result.scheme().orElseThrow(),
                    "an ingress that writes X-Proxy* must not be overridden by a client-supplied X-Forwarded-Proto");
            LogAsserts.assertLogMessagePresentContaining(TestLogLevel.WARN, "de-facto families disagree");
        }

        @Test
        @DisplayName("the host pair is reconciled the same way")
        void hostPairIsReconciled() {
            var lookup = headers(Map.of(
                    "X-Forwarded-Host", "forwarded.example.com",
                    "X-ProxyHost", "proxy.example.com"));

            assertAll("the tie-breaker selects the whole host, not a merge of the two",
                    () -> assertEquals("forwarded.example.com",
                            trustAllResolver().resolve(lookup).host().orElseThrow()),
                    () -> assertEquals("proxy.example.com",
                            preferring(ForwardedResolverConfig.DeFactoFamily.X_PROXY)
                                    .resolve(lookup).host().orElseThrow()));
        }

        @Test
        @DisplayName("the port pair is reconciled the same way")
        void portPairIsReconciled() {
            var lookup = headers(Map.of(
                    "X-Forwarded-Port", "8443",
                    "X-ProxyPort", "9443"));

            assertAll("port carries no host, so the tie-breaker must decide it on its own",
                    () -> assertEquals(8443, trustAllResolver().resolve(lookup).port().orElseThrow()),
                    () -> assertEquals(9443, preferring(ForwardedResolverConfig.DeFactoFamily.X_PROXY)
                            .resolve(lookup).port().orElseThrow()));
        }

        @Test
        @DisplayName("the two families' host tokens are reconciled field by field, not as one record")
        void hostTokenIsReconciledFieldByField() {
            var lookup = headers(Map.of(
                    "X-Forwarded-Host", "app.example.com:8443",
                    "X-ProxyHost", "app.example.com:9443"));

            var result = trustAllResolver().resolve(lookup);

            assertAll("only the port disagrees, so only the port reaches the tie-breaker",
                    () -> assertEquals("app.example.com", result.host().orElseThrow(),
                            "both families name the same host, so it is agreed rather than tie-broken"),
                    () -> assertEquals(8443, result.port().orElseThrow(),
                            "the default knob honors X-Forwarded-Host for the field that actually disagreed"),
                    () -> assertEquals(9443, preferring(ForwardedResolverConfig.DeFactoFamily.X_PROXY)
                                    .resolve(lookup).port().orElseThrow(),
                            "the configured family decides the disagreeing port"));
            LogAsserts.assertLogMessagePresentContaining(TestLogLevel.WARN, "de-facto families disagree");
        }

        @Test
        @DisplayName("a port only one family states is honored, whichever family the knob prefers")
        void omittedPortIsNotADisagreement() {
            var xProxyCarriesPort = headers(Map.of(
                    "X-Forwarded-Host", "app.example.com",
                    "X-ProxyHost", "app.example.com:9443"));
            var xForwardedCarriesPort = headers(Map.of(
                    "X-Forwarded-Host", "app.example.com:8443",
                    "X-ProxyHost", "app.example.com"));

            assertAll("silence about the port is a non-statement, not a conflicting one",
                    () -> assertEquals(9443, trustAllResolver().resolve(xProxyCarriesPort).port().orElseThrow(),
                            "the default knob prefers X-Forwarded-Host, which said nothing about the port; "
                                    + "whole-record equality used to discard the 9443 no source contradicted"),
                    () -> assertEquals("app.example.com",
                            trustAllResolver().resolve(xProxyCarriesPort).host().orElseThrow()),
                    () -> assertEquals(8443, preferring(ForwardedResolverConfig.DeFactoFamily.X_PROXY)
                                    .resolve(xForwardedCarriesPort).port().orElseThrow(),
                            "the mirrored case: the preferred family is the silent one, and the stated port stands"));
            LogAsserts.assertNoLogMessagePresent(TestLogLevel.WARN, ForwardedHeaderResolver.class);
        }

        @Test
        @DisplayName("a genuinely different host and port are both decided by the tie-breaker")
        void bothFieldsDisagreeing() {
            var lookup = headers(Map.of(
                    "X-Forwarded-Host", "forwarded.example.com:8443",
                    "X-ProxyHost", "proxy.example.com:9443"));

            var byDefault = trustAllResolver().resolve(lookup);
            var byProxy = preferring(ForwardedResolverConfig.DeFactoFamily.X_PROXY).resolve(lookup);

            assertAll("field-by-field reconciliation must not mix the two families' host and port",
                    () -> assertEquals("forwarded.example.com", byDefault.host().orElseThrow()),
                    () -> assertEquals(8443, byDefault.port().orElseThrow()),
                    () -> assertEquals("proxy.example.com", byProxy.host().orElseThrow()),
                    () -> assertEquals(9443, byProxy.port().orElseThrow()));
            LogAsserts.assertLogMessagePresentContaining(TestLogLevel.WARN, "de-facto families disagree");
        }

        @Test
        @DisplayName("a lone family is honored without consulting the tie-breaker")
        void loneFamilyNeedsNoTieBreak() {
            assertAll("the knob is a tie-breaker of last resort, not a filter",
                    () -> assertEquals("http", preferring(ForwardedResolverConfig.DeFactoFamily.X_PROXY)
                                    .resolve(headers(Map.of("X-Forwarded-Proto", "http"))).scheme().orElseThrow(),
                            "X-Forwarded-Proto still stands when X-ProxyScheme is absent"),
                    () -> assertEquals("http", trustAllResolver()
                                    .resolve(headers(Map.of("X-ProxyScheme", "http"))).scheme().orElseThrow(),
                            "X-ProxyScheme still stands when X-Forwarded-Proto is absent"));
            LogAsserts.assertNoLogMessagePresent(TestLogLevel.WARN, ForwardedHeaderResolver.class);
        }

        @Test
        @DisplayName("the reconciled value, not the losing family, is compared against RFC 7239")
        void reconciledValueFeedsTheRfcComparison() {
            var result = preferring(ForwardedResolverConfig.DeFactoFamily.X_PROXY)
                    .resolve(headers(Map.of(
                            "X-Forwarded-Proto", "https",
                            "X-ProxyScheme", "http",
                            "Forwarded", "proto=http")));

            assertEquals("http", result.scheme().orElseThrow(),
                    "the winning de-facto family agrees with Forwarded, so the field survives");
        }

        @Test
        @DisplayName("a de-facto family present but resolving to nothing valid still counts as a side")
        void invalidSideIsADisagreement() {
            var result = trustAllResolver().resolve(headers(Map.of(
                    "X-Forwarded-Proto", "ftp",
                    "X-ProxyScheme", "https")));

            assertTrue(result.scheme().isEmpty(),
                    "the default knob honors X-Forwarded-Proto, which resolved to nothing valid");
            LogAsserts.assertLogMessagePresentContaining(TestLogLevel.WARN, "de-facto families disagree");
        }
    }

    /**
     * The peer-aware overload enforces in code what the one-argument overload can only require of
     * the deployment: that the request actually arrived through a trusted proxy. The gate is on the
     * peer alone, so these cases pin both directions — a trusted peer changes nothing about how the
     * headers are resolved, and an untrusted one makes them attest nothing.
     */
    @Nested
    @DisplayName("Peer-aware resolve")
    class PeerAwareResolve {

        private static final String PROXY_IP = "10.0.7.10";
        private static final String OUTSIDE_IP = "203.0.113.9";

        private final Function<String, List<String>> validHeaders = headers(Map.of(
                "X-Forwarded-Proto", "https",
                "X-Forwarded-Host", "app.example.com",
                "X-Forwarded-For", "198.51.100.4, 10.0.7.10"));

        private ForwardedHeaderResolver proxyAwareResolver() {
            return resolver(ForwardedResolverConfig.builder()
                    .trustAll(true)
                    .trustedProxies(Set.of("10.0.7.0/24"))
                    .build());
        }

        @Test
        @DisplayName("a trusted peer resolves exactly what the one-argument overload does")
        void trustedPeerMatchesSingleArgOverload() {
            var viaPeer = proxyAwareResolver().resolve(validHeaders, IpAddresses.parse(PROXY_IP));
            var viaHeadersOnly = proxyAwareResolver().resolve(validHeaders);

            assertAll("the peer gate admits, it does not re-resolve",
                    () -> assertEquals("https", viaPeer.scheme().orElseThrow()),
                    () -> assertEquals("app.example.com", viaPeer.host().orElseThrow()),
                    () -> assertEquals("198.51.100.4", viaPeer.clientIp().orElseThrow()),
                    () -> assertEquals(viaHeadersOnly, viaPeer,
                            "an admitted request must take the unchanged resolution path"));
        }

        @Test
        @DisplayName("an untrusted peer resolves nothing, however valid the headers are")
        void untrustedPeerResolvesEmpty() {
            var result = proxyAwareResolver().resolve(validHeaders, IpAddresses.parse(OUTSIDE_IP));

            assertEquals(ResolvedForwarding.empty(), result,
                    "a request that did not arrive through the proxy tier attests nothing");
        }

        @Test
        @DisplayName("an empty trustedProxies set admits no peer, so the overload never widens trust")
        void emptyTrustedProxiesAdmitsNobody() {
            var resolver = resolver(ForwardedResolverConfig.builder().trustAll(true).build());

            assertAll("the secure default stays closed on both sides of the gate",
                    () -> assertEquals(ResolvedForwarding.empty(),
                            resolver.resolve(validHeaders, IpAddresses.parse(PROXY_IP))),
                    () -> assertEquals(ResolvedForwarding.empty(),
                            resolver.resolve(validHeaders, IpAddresses.parse(OUTSIDE_IP))));
        }

        @Test
        @DisplayName("rejects a null peer rather than degrading to the one-argument behaviour")
        void rejectsNullPeer() {
            ForwardedHeaderResolver resolver = proxyAwareResolver();

            assertAll("a missing peer is a broken caller contract, not an absent gate",
                    () -> assertThrows(NullPointerException.class,
                            () -> resolver.resolve(validHeaders, null)),
                    () -> assertThrows(NullPointerException.class,
                            () -> resolver.resolve(null, IpAddresses.parse(PROXY_IP))));
        }
    }

    @Nested
    @DisplayName("Context path")
    class ContextPath {

        @Test
        @DisplayName("honors and normalizes X-ProxyContextPath under trustAll")
        void honorsAndNormalizes() {
            assertEquals("/app", trustAllResolver()
                    .resolve(headers(Map.of("X-ProxyContextPath", "/app/"))).contextPath());
        }

        @Test
        @DisplayName("falls back to X-Forwarded-Prefix")
        void prefixFallback() {
            assertEquals("/ui", trustAllResolver()
                    .resolve(headers(Map.of("X-Forwarded-Prefix", "ui"))).contextPath());
        }

        @Test
        @DisplayName("honors only allowlisted paths when trustAll is false")
        void allowlistGated() {
            ForwardedResolverConfig config = ForwardedResolverConfig.builder()
                    .allowedContextPaths(Set.of("/app"))
                    .build();

            assertEquals("/app", resolver(config)
                    .resolve(headers(Map.of("X-ProxyContextPath", "/app/"))).contextPath());
            assertEquals("", resolver(config)
                    .resolve(headers(Map.of("X-ProxyContextPath", "/attacker"))).contextPath());
        }

        @Test
        @DisplayName("rejects a protocol-relative prefix and warns")
        void rejectsProtocolRelative() {
            assertEquals("", trustAllResolver()
                    .resolve(headers(Map.of("X-ProxyContextPath", "//attacker.com"))).contextPath());
            LogAsserts.assertLogMessagePresentContaining(TestLogLevel.WARN,
                    "protocol-relative URL injection");
        }

        /**
         * A selected token that itself carries a percent-encoded line break is dropped whatever
         * the configured {@code SecurityConfiguration} says about it. Under the default the
         * header-value pipeline rejects the header (ADR-0026); under {@code lenient()}, which
         * admits the sequence in a header value, the field guards still reject the token - the
         * context-path guard and the host grammar admit no percent sign.
         * {@link #honorsAndNormalizes()} is the positive control.
         */
        @Test
        @DisplayName("drops a prefix and a host token carrying a percent-encoded line break, even under lenient")
        void dropsPercentEncodedLineBreakInTheSelectedTokenUnderEveryConfiguration() {
            var hostile = headers(Map.of(
                    "X-Forwarded-Prefix", "/ui%0d%0aX-Injected",
                    "X-Forwarded-Host", "app.example.com%0d%0aX-Injected"));

            for (var forwardedResolver : List.of(trustAllResolver(), lenientResolver())) {
                var result = forwardedResolver.resolve(hostile);

                assertAll(
                        () -> assertEquals("", result.contextPath()),
                        () -> assertTrue(result.host().isEmpty()));
            }
        }

        /**
         * The pipeline judges the whole header value, the field guard only the selected
         * nearest-hop token. So the setting does decide the outcome when the sequence sits in a
         * token that is <em>not</em> selected: the default drops the whole header, a configuration
         * that admits the sequence honors the clean nearest-hop token.
         */
        @Test
        @DisplayName("an encoded line break in an earlier hop drops the header by default and not under lenient")
        void encodedLineBreakInAnEarlierHopFollowsTheSetting() {
            var earlierHopTainted = headers(Map.of("X-Forwarded-Host", "bad%0d%0a.example, app.example.com"));

            assertTrue(trustAllResolver().resolve(earlierHopTainted).host().isEmpty(),
                    "the default rejects the header value as a whole");
            assertEquals("app.example.com", lenientResolver().resolve(earlierHopTainted).host().orElseThrow(),
                    "lenient admits the header value, and the selected token is clean");
        }

        /**
         * The context path differs from the host: its nearest-hop token is selected before
         * sanitization, so an earlier token is never judged and the setting changes nothing.
         */
        @Test
        @DisplayName("an encoded line break in an earlier prefix token leaves the selected prefix honored")
        void encodedLineBreakInAnEarlierPrefixTokenIsNeverJudged() {
            var earlierTokenTainted = headers(Map.of("X-Forwarded-Prefix", "/bad%0d%0a, /app"));

            assertAll(
                    () -> assertEquals("/app", trustAllResolver().resolve(earlierTokenTainted).contextPath()),
                    () -> assertEquals("/app", lenientResolver().resolve(earlierTokenTainted).contextPath()));
        }

        @Test
        @DisplayName("rejects a backslash-bearing prefix")
        void rejectsBackslash() {
            assertEquals("", trustAllResolver()
                    .resolve(headers(Map.of("X-ProxyContextPath", "/\\attacker.com"))).contextPath());
        }

        /**
         * Each value spells one prefix and means another once a consumer reads it: {@code ?} and
         * {@code #} end the path and start a query or fragment, {@code ;} starts a path parameter,
         * a dot-segment re-points the prefix elsewhere, and {@code %2f} hides a separator behind an
         * encoding the resolver is not permitted to decode. {@link #honorsAndNormalizes()} and
         * {@link #prefixFallback()} are the matched positive controls that keep these empty results
         * attributable to the constructs rather than to the guard rejecting everything.
         */
        @ParameterizedTest
        @ValueSource(strings = {
                "/app?x=1",
                "/app#f",
                "/app;jsessionid=1",
                "/app/../admin",
                "/app/./x",
                "/app%2f..%2fadmin"})
        @DisplayName("rejects a prefix carrying a construct that changes where it points")
        void rejectsUnsafePathConstruct(String prefix) {
            assertEquals("", trustAllResolver()
                            .resolve(headers(Map.of("X-ProxyContextPath", prefix))).contextPath(),
                    () -> prefix + " states more than a prefix, so it must not be honored");
        }

        /**
         * The resolver runs its own control-character guard on the raw token <em>before</em> the
         * header-value pipeline sees it, and that guard has its own diagnostic (HTTP-120). Asserting
         * only that the value was dropped cannot tell that guard apart from the pipeline rejecting
         * the same value one step later, so the WARN is what makes the guard's own path falsifiable.
         *
         * <p>Both names of the precedence pair are covered, because the guard runs after source
         * selection: a fix applied at one name only would leave the other unguarded, and a test
         * pinned to one name would not notice. {@link #honorsAndNormalizes()} and
         * {@link #prefixFallback()} are the matched positive controls for the two names.</p>
         */
        @ParameterizedTest(name = "{0} carrying a raw control character")
        @ValueSource(strings = {"X-ProxyContextPath", "X-Forwarded-Prefix"})
        @DisplayName("rejects a prefix carrying a raw control character and warns on its own path")
        void rejectsControlCharacterWithOwnDiagnostic(String headerName) {
            String hostile = "/app" + Character.toString(0x07) + "admin";

            var result = trustAllResolver().resolve(headers(Map.of(headerName, hostile)));

            assertEquals("", result.contextPath(),
                    () -> headerName + " carried a control character, so nothing may be honored");
            LogAsserts.assertLogMessagePresentContaining(TestLogLevel.WARN,
                    "Rejecting proxy context path with control characters");
        }

        @Test
        @DisplayName("a bare Forwarded header yields no context path")
        void forwardedHasNoPrefix() {
            assertEquals("", trustAllResolver()
                    .resolve(headers(Map.of("Forwarded", "proto=https;host=x"))).contextPath());
        }
    }

    @Nested
    @DisplayName("Client IP")
    class ClientIp {

        private ForwardedResolverConfig trustingProxies(String... cidrs) {
            return ForwardedResolverConfig.builder()
                    .trustAll(true)
                    .trustedProxies(Set.of(cidrs))
                    .build();
        }

        @Test
        @DisplayName("resolves the first untrusted hop from the right")
        void resolvesFirstUntrusted() {
            var result = resolver(trustingProxies("10.0.0.0/8"))
                    .resolve(headers(Map.of("X-Forwarded-For", "203.0.113.7, 10.0.0.5")));
            assertEquals("203.0.113.7", result.clientIp().orElseThrow());
        }

        @Test
        @DisplayName("ignores a spoofed prepended entry")
        void ignoresSpoofedEntry() {
            var result = resolver(trustingProxies("10.0.0.0/8"))
                    .resolve(headers(Map.of("X-Forwarded-For", "1.2.3.4, 203.0.113.7, 10.0.0.5")));
            assertEquals("203.0.113.7", result.clientIp().orElseThrow());
        }

        @Test
        @DisplayName("returns empty when every hop is trusted")
        void allTrustedIsEmpty() {
            var result = resolver(trustingProxies("10.0.0.0/8"))
                    .resolve(headers(Map.of("X-Forwarded-For", "10.0.0.1, 10.0.0.5")));
            assertTrue(result.clientIp().isEmpty());
        }

        @Test
        @DisplayName("returns empty (and warns) on an unparseable rightmost hop")
        void unparseableHopIsEmpty() {
            var result = resolver(trustingProxies("10.0.0.0/8"))
                    .resolve(headers(Map.of("X-Forwarded-For", "203.0.113.7, garbage")));
            assertTrue(result.clientIp().isEmpty());
            LogAsserts.assertLogMessagePresentContaining(TestLogLevel.WARN, "unparseable entry");
        }

        @Test
        @DisplayName("resolves a bare IPv6 client to its canonical form")
        void ipv6Client() {
            var result = resolver(trustingProxies("10.0.0.0/8"))
                    .resolve(headers(Map.of("X-Forwarded-For", "2001:db8::1, 10.0.0.5")));
            assertEquals("2001:db8:0:0:0:0:0:1", result.clientIp().orElseThrow());
        }

        @Test
        @DisplayName("handles IPv6 CIDR trusted proxies")
        void ipv6TrustedProxy() {
            var result = resolver(trustingProxies("2001:db8::/32"))
                    .resolve(headers(Map.of("X-Forwarded-For", "203.0.113.7, 2001:db8::5")));
            assertEquals("203.0.113.7", result.clientIp().orElseThrow());
        }

        @Test
        @DisplayName("uses the RFC 7239 for chain when X-Forwarded-For is absent")
        void rfcForChain() {
            var result = resolver(trustingProxies("10.0.0.0/8"))
                    .resolve(headers(Map.of("Forwarded", "for=203.0.113.7, for=\"10.0.0.5\"")));
            assertEquals("203.0.113.7", result.clientIp().orElseThrow());
        }

        @Test
        @DisplayName("strips a port from a for entry")
        void stripsPort() {
            var result = resolver(trustingProxies("10.0.0.0/8"))
                    .resolve(headers(Map.of("X-Forwarded-For", "203.0.113.7:51234, 10.0.0.5")));
            assertEquals("203.0.113.7", result.clientIp().orElseThrow());
        }

        @Test
        @DisplayName("honors agreeing X-Forwarded-For and RFC 7239 for chains")
        void agreeingChainsHonored() {
            var result = resolver(trustingProxies("10.0.0.0/8")).resolve(headers(Map.of(
                    "X-Forwarded-For", "203.0.113.7, 10.0.0.5",
                    "Forwarded", "for=203.0.113.7, for=\"10.0.0.5\"")));

            assertEquals("203.0.113.7", result.clientIp().orElseThrow());
        }

        @Test
        @DisplayName("drops the client IP and warns when the two chains disagree")
        void disagreeingChainsDropped() {
            var result = resolver(trustingProxies("10.0.0.0/8")).resolve(headers(Map.of(
                    "X-Forwarded-For", "203.0.113.7, 10.0.0.5",
                    "Forwarded", "for=198.51.100.9, for=\"10.0.0.5\"")));

            assertTrue(result.clientIp().isEmpty(),
                    "disagreeing chains mean one is forged, so neither may be honored");
            LogAsserts.assertLogMessagePresentContaining(TestLogLevel.WARN, "sources disagree");
        }

        @Test
        @DisplayName("a single present chain is unaffected by the disagreement rule")
        void singleSourceChainUnchanged() {
            var fromXff = resolver(trustingProxies("10.0.0.0/8"))
                    .resolve(headers(Map.of("X-Forwarded-For", "203.0.113.7, 10.0.0.5")));
            var fromRfc = resolver(trustingProxies("10.0.0.0/8"))
                    .resolve(headers(Map.of("Forwarded", "for=203.0.113.7, for=\"10.0.0.5\"")));

            assertAll("single-source chains resolve independently",
                    () -> assertEquals("203.0.113.7", fromXff.clientIp().orElseThrow()),
                    () -> assertEquals("203.0.113.7", fromRfc.clientIp().orElseThrow()));
        }

        @Test
        @DisplayName("is not honored when no trusted proxies are configured")
        void noTrustedProxiesIsEmpty() {
            var result = trustAllResolver()
                    .resolve(headers(Map.of("X-Forwarded-For", "203.0.113.7")));
            assertTrue(result.clientIp().isEmpty(),
                    "Without trusted proxies the chain is not honored even under trustAll");
        }
    }

    @Nested
    @DisplayName("Fail-safe sanitization")
    class FailSafe {

        @Test
        @DisplayName("drops a CRLF-injecting header value without throwing and warns")
        void dropsCrlfInjection() {
            var result = trustAllResolver()
                    .resolve(headers(Map.of("X-Forwarded-Host", "evil.com\r\nInjected: 1")));
            assertTrue(result.host().isEmpty());
            LogAsserts.assertLogMessagePresentContaining(TestLogLevel.WARN, "failed security sanitization");
        }
    }

    @Nested
    @DisplayName("Forwarded header presence")
    class ForwardedPresence {

        /**
         * A raw {@code Forwarded} value the header-value pipeline rejects outright (CRLF injection).
         * The header WAS sent, so it must not be mistaken for an absent one.
         */
        private static final String REJECTED = "host=attacker.example\r\nInjected: 1";

        private ForwardedHeaderResolver proxyAwareResolver() {
            return resolver(ForwardedResolverConfig.builder()
                    .trustAll(true)
                    .trustedProxies(Set.of("10.0.0.0/8"))
                    .build());
        }

        @Test
        @DisplayName("an absent Forwarded header leaves the de-facto family honored")
        void absentForwardedHonorsDeFacto() {
            var result = proxyAwareResolver().resolve(headers(Map.of(
                    "X-Forwarded-Proto", "https",
                    "X-Forwarded-Host", "app.example.com",
                    "X-Forwarded-For", "203.0.113.7, 10.0.0.5")));

            assertAll("no RFC source is present, so the de-facto family stands alone",
                    () -> assertEquals("https", result.scheme().orElseThrow()),
                    () -> assertEquals("app.example.com", result.host().orElseThrow()),
                    () -> assertEquals("203.0.113.7", result.clientIp().orElseThrow()));
        }

        @Test
        @DisplayName("an agreeing Forwarded header leaves the de-facto family honored")
        void validForwardedHonorsAgreeingDeFacto() {
            var result = proxyAwareResolver().resolve(headers(Map.of(
                    "X-Forwarded-Proto", "https",
                    "X-Forwarded-Host", "app.example.com",
                    "X-Forwarded-For", "203.0.113.7, 10.0.0.5",
                    "Forwarded", "proto=https;host=app.example.com;for=203.0.113.7, for=\"10.0.0.5\"")));

            assertAll("both sources resolve and agree",
                    () -> assertEquals("https", result.scheme().orElseThrow()),
                    () -> assertEquals("app.example.com", result.host().orElseThrow()),
                    () -> assertEquals("203.0.113.7", result.clientIp().orElseThrow()));
        }

        /**
         * ADR-0027: a header that cannot be believed still spoke about the fields it carries a
         * directive for. A sanitization-rejected value is read for exactly that - which directives
         * it carries - and for nothing else. {@link #REJECTED} carries a {@code host} directive
         * only, so the host fails closed while the scheme and the client IP, which it never
         * mentioned, stand on the de-facto family.
         */
        @Test
        @DisplayName("a sanitization-rejected Forwarded header drops the field it spoke about and only that field")
        void rejectedForwardedDropsOnlyTheFieldItCarried() {
            var result = proxyAwareResolver().resolve(headers(Map.of(
                    "X-Forwarded-Proto", "https",
                    "X-Forwarded-Host", "app.example.com",
                    "X-Forwarded-For", "203.0.113.7, 10.0.0.5",
                    "Forwarded", REJECTED)));

            assertAll("scope follows the directives the rejected value carries",
                    () -> assertTrue(result.host().isEmpty(),
                            "it carried a host directive, so the host fails closed"),
                    () -> assertEquals("https", result.scheme().orElseThrow(),
                            "it carried no proto directive, so X-Forwarded-Proto stands"),
                    () -> assertEquals("203.0.113.7", result.clientIp().orElseThrow(),
                            "it carried no for directive, so X-Forwarded-For stands"));
            LogAsserts.assertLogMessagePresentContaining(TestLogLevel.WARN, "failed security sanitization");
            LogAsserts.assertLogMessagePresentContaining(TestLogLevel.WARN, "sources disagree");
        }

        /**
         * The attack the rule closes: taint a {@code Forwarded} header so that the pipeline rejects
         * it, and the statement the trusted proxy appended to it disappears together with the taint.
         * Whatever made the pipeline reject the value - a raw line break, a percent-encoded one
         * (ADR-0026), a non-ASCII byte under the default {@code allowExtendedAscii=false} - the
         * header keeps contesting the host it named, so a conflicting {@code X-Forwarded-Host} is
         * withheld exactly as it is when the two sources disagree openly.
         */
        @ParameterizedTest
        @ValueSource(strings = {
                "host=trusted.example;ext=a\r\nb",
                "host=trusted.example;ext=a%0d%0ab",
                "ext=a%0D%0Ab, host=trusted.example",
                "host=trusted.example;ext=caf\u00e9"})
        @DisplayName("a rejected Forwarded header cannot hand its host to a conflicting de-facto header")
        void rejectedForwardedStillContestsTheHostItNamed(String rejectedForwarded) {
            var openDisagreement = proxyAwareResolver().resolve(headers(Map.of(
                    "X-Forwarded-Host", "other.example",
                    "Forwarded", "host=trusted.example")));
            var behindRejectedHeader = proxyAwareResolver().resolve(headers(Map.of(
                    "X-Forwarded-Host", "other.example",
                    "Forwarded", rejectedForwarded)));

            assertAll(
                    () -> assertTrue(openDisagreement.host().isEmpty(),
                            "control: an open disagreement withholds the host"),
                    () -> assertTrue(behindRejectedHeader.host().isEmpty(),
                            "a rejected header must not erase its own host statement"),
                    () -> assertEquals(openDisagreement, behindRejectedHeader));
            LogAsserts.assertLogMessagePresentContaining(TestLogLevel.WARN, "failed security sanitization");
        }

        /**
         * An unbelievable header is not a fallback to its sibling: even when the host it names is
         * the one the de-facto header names, nothing it says may be believed, so the field is
         * contested and fails closed - the same answer a malformed header gets.
         */
        @Test
        @DisplayName("a rejected Forwarded header contests its host even when the de-facto header names the same one")
        void rejectedForwardedDoesNotCorroborate() {
            var result = proxyAwareResolver().resolve(headers(Map.of(
                    "X-Forwarded-Host", "app.example.com",
                    "Forwarded", "host=app.example.com;ext=a%0d%0ab")));

            assertTrue(result.host().isEmpty());
        }

        /**
         * The other half of the per-field rule, and the reason the suppression is not total
         * (ADR-0021): a rejected value that carries no directive for a field says nothing about it.
         * Without this, one tainted extension would erase everything a legitimate proxy attested.
         */
        @ParameterizedTest
        @ValueSource(strings = {"ext=a%0d%0ab", "by=proxy\r\nInjected: 1", "proto=https;ext=caf\u00e9"})
        @DisplayName("a rejected Forwarded header that names no host leaves the de-facto host standing")
        void rejectedForwardedWithoutHostDirectiveSuppressesNoHost(String rejectedForwarded) {
            var deFactoOnly = proxyAwareResolver()
                    .resolve(headers(Map.of("X-Forwarded-Host", "app.example.com")));
            var withRejected = proxyAwareResolver().resolve(headers(Map.of(
                    "X-Forwarded-Host", "app.example.com",
                    "Forwarded", rejectedForwarded)));

            assertAll("the rejected header carried no host directive, so it drops nothing",
                    () -> assertEquals("app.example.com", deFactoOnly.host().orElseThrow()),
                    () -> assertEquals("app.example.com", withRejected.host().orElseThrow()),
                    () -> assertEquals(deFactoOnly, withRejected,
                            "suppressing nothing means the two resolve alike"));
            LogAsserts.assertLogMessagePresentContaining(TestLogLevel.WARN, "failed security sanitization");
        }

        /**
         * The port follows the host directive here as it does for a malformed header: a rejected
         * value whose {@code host} token bore a port contests the port, one whose token bore none
         * leaves {@code X-Forwarded-Port} standing.
         */
        /**
         * An unresolvable header may name the host more than once, and each naming is a statement.
         * The port is contested when <em>any</em> of them bore one - a later bare or empty host pair
         * does not take an earlier port statement back. A header that can be believed keeps the
         * last-host-wins reading, and one whose host pairs bear no port contests no port.
         */
        @ParameterizedTest
        @ValueSource(strings = {
                "host=\"a.example:9000\";bad;host=b.example",
                "host=a.example:9000;host=",
                "host=b.example;bad;host=a.example:9000",
                "host=a.example:9000;ext=a%0d%0ab;host=b.example"})
        @DisplayName("an unresolvable Forwarded header contests the port when any of its host pairs bore one")
        void unresolvableForwardedContestsThePortAnyHostPairBore(String unresolvableForwarded) {
            var result = proxyAwareResolver().resolve(headers(Map.of(
                    "X-Forwarded-Port", "8080",
                    "Forwarded", unresolvableForwarded)));

            assertTrue(result.port().isEmpty(), unresolvableForwarded);
        }

        @ParameterizedTest
        @ValueSource(strings = {"host=a.example;bad;host=b.example", "host=a.example:9000, host=b.example"})
        @DisplayName("controls: bare host pairs contest no port, and a believable header reads its last host")
        void portStandsWhenNoStatementContestsIt(String forwarded) {
            var result = proxyAwareResolver().resolve(headers(Map.of(
                    "X-Forwarded-Port", "8080",
                    "Forwarded", forwarded)));

            assertEquals(8080, result.port().orElseThrow(), forwarded);
        }

        @Test
        @DisplayName("a rejected Forwarded header drops the port only when its host directive bore one")
        void rejectedForwardedDropsDeFactoPortOnlyWhenItStatedOne() {
            var hostWithoutPort = proxyAwareResolver().resolve(headers(Map.of(
                    "X-Forwarded-Port", "8080",
                    "Forwarded", "host=trusted.example;ext=a%0d%0ab")));
            var hostBearingPort = proxyAwareResolver().resolve(headers(Map.of(
                    "X-Forwarded-Port", "8080",
                    "Forwarded", "host=trusted.example:9443;ext=a%0d%0ab")));

            assertAll(
                    () -> assertEquals(8080, hostWithoutPort.port().orElseThrow(),
                            "the rejected header's host directive carried no port, so X-Forwarded-Port stands"),
                    () -> assertTrue(hostBearingPort.port().isEmpty(),
                            "here the host directive bore a port, so the port is contested"));
        }

        /**
         * The attack on the grammar path: a client writes one broken element, the trusted proxy
         * appends its own statement behind it. Wherever the header is broken - before the proxy's
         * element, after it, by a pair without {@code =}, an empty name, or a quoted-string that
         * never closes and swallows the proxy's element - the header still names the host, so the
         * host is contested and a conflicting {@code X-Forwarded-Host} is withheld (ADR-0027).
         */
        @ParameterizedTest
        @ValueSource(strings = {
                "broken, host=trusted.example",
                "host=trusted.example, broken",
                "=x;host=trusted.example",
                "ext=;host=trusted.example",
                "ext=\"a, host=trusted.example",
                "ext=\"a\\\", host=\"trusted.example\"",
                "ext=\"a, host=trusted.example;ext=\"foo\\\"bar\"",
                "for=a\"b;host=trusted.example;ext=c\"d"})
        @DisplayName("a malformed Forwarded header contests the host it names, wherever it is broken")
        void malformedForwardedContestsTheHostWhereverItIsBroken(String malformedForwarded) {
            var result = proxyAwareResolver().resolve(headers(Map.of(
                    "X-Forwarded-Host", "other.example",
                    "Forwarded", malformedForwarded)));

            assertTrue(result.host().isEmpty(),
                    () -> "the header names a host and cannot be believed, so the host fails closed: "
                            + malformedForwarded);
            LogAsserts.assertLogMessagePresentContaining(TestLogLevel.WARN, "sources disagree");
        }

        @Test
        @DisplayName("a malformed Forwarded header contests the client chain it names behind the broken pair")
        void malformedForwardedContestsTheClientChainBehindTheBrokenPair() {
            var deFactoOnly = proxyAwareResolver()
                    .resolve(headers(Map.of("X-Forwarded-For", "203.0.113.7, 10.0.0.5")));
            var withMalformed = proxyAwareResolver().resolve(headers(Map.of(
                    "X-Forwarded-For", "203.0.113.7, 10.0.0.5",
                    "Forwarded", "broken, for=198.51.100.9")));

            assertAll(
                    () -> assertEquals("203.0.113.7", deFactoOnly.clientIp().orElseThrow(),
                            "control: the chain resolves on its own"),
                    () -> assertTrue(withMalformed.clientIp().isEmpty(),
                            "the malformed header names a client chain, so the client IP fails closed"));
        }

        /**
         * Per-field scope is what keeps the rule from being a denial of service on the trust model
         * (ADR-0021): a malformed header contests the field it names and no other, in either order.
         */
        @ParameterizedTest
        @ValueSource(strings = {"proto=http;broken", "broken;proto=http", "broken, proto=http"})
        @DisplayName("a malformed Forwarded header drops the field it spoke about and only that field")
        void malformedForwardedDropsOnlyTheFieldItCarried(String malformedForwarded) {
            var result = proxyAwareResolver().resolve(headers(Map.of(
                    "X-Forwarded-Proto", "https",
                    "X-Forwarded-Host", "app.example.com",
                    "Forwarded", malformedForwarded)));

            assertAll("the header names the scheme and nothing else, so scope is per field rather than total",
                    () -> assertTrue(result.scheme().isEmpty(),
                            "the header did carry a proto directive, so the scheme fails closed"),
                    () -> assertEquals("app.example.com", result.host().orElseThrow(),
                            "it carried no host directive, so X-Forwarded-Host must stand"));
            LogAsserts.assertLogMessagePresentContaining(TestLogLevel.WARN, "sources disagree");
        }

        @Test
        @DisplayName("a well-formed Forwarded header lacking a directive keeps that field's de-facto value")
        void absentDirectiveKeepsDeFactoFallback() {
            var result = proxyAwareResolver().resolve(headers(Map.of(
                    "X-Forwarded-Proto", "https",
                    "X-Forwarded-Host", "app.example.com",
                    "Forwarded", "for=203.0.113.7")));

            assertAll("a parsed header simply carrying no proto/host directive is not a disagreement",
                    () -> assertEquals("https", result.scheme().orElseThrow()),
                    () -> assertEquals("app.example.com", result.host().orElseThrow()));
        }

        @Test
        @DisplayName("a sanitization-rejected Forwarded header alone yields nothing")
        void rejectedForwardedAloneYieldsNothing() {
            var result = proxyAwareResolver().resolve(headers(Map.of("Forwarded", REJECTED)));

            assertEquals(ResolvedForwarding.empty(), result,
                    "an unresolvable header contributes no value of its own");
        }

        /**
         * Port is where the per-field rule is easiest to get wrong, because a {@code Forwarded}
         * header speaks about the port only indirectly — through a {@code host} directive that
         * happens to carry one. The two halves below are a matched pair: the same malformed header
         * drops the port when its {@code host} directive bore one, and leaves it standing when it
         * did not.
         */
        @Test
        @DisplayName("a malformed Forwarded header drops the port only when its host directive bore one")
        void malformedForwardedDropsDeFactoPort() {
            var portOnly = proxyAwareResolver()
                    .resolve(headers(Map.of("X-Forwarded-Port", "8080")));
            var hostWithoutPort = proxyAwareResolver().resolve(headers(Map.of(
                    "X-Forwarded-Port", "8080",
                    "X-Forwarded-Host", "app.example.com",
                    "Forwarded", "host=trusted.example;broken")));
            var hostBearingPort = proxyAwareResolver().resolve(headers(Map.of(
                    "X-Forwarded-Host", "app.example.com:8443",
                    "Forwarded", "host=trusted.example:9443;broken")));

            assertAll("scope follows the directive the header actually carried",
                    () -> assertEquals(8080, portOnly.port().orElseThrow(),
                            "the same X-Forwarded-Port resolves on its own, so any drop below is the header's doing"),
                    () -> assertEquals(8080, hostWithoutPort.port().orElseThrow(),
                            "the malformed header's host directive carried no port, so X-Forwarded-Port stands"),
                    () -> assertTrue(hostWithoutPort.host().isEmpty(),
                            "it did carry a host directive, so the host itself still fails closed"),
                    () -> assertTrue(hostBearingPort.port().isEmpty(),
                            "here the host directive bore a port, so the port falls with the host"),
                    () -> assertTrue(hostBearingPort.host().isEmpty()));
        }
    }

    @Nested
    @DisplayName("Round trip")
    class RoundTrip {

        @Test
        @DisplayName("re-resolves X-Forwarded-* serialization to the same result")
        void xForwardedRoundTrip() {
            ForwardedResolverConfig config = ForwardedResolverConfig.builder()
                    .trustAll(true)
                    .trustedProxies(Set.of("10.0.0.0/8"))
                    .build();
            ForwardedHeaderResolver resolver = resolver(config);

            var original = resolver.resolve(headers(Map.of(
                    "X-Forwarded-Proto", "https",
                    "X-Forwarded-Host", "app.example.com:8443",
                    "X-Forwarded-Prefix", "/ui/",
                    "X-Forwarded-For", "203.0.113.7, 10.0.0.5")));

            assertEquals("https", original.scheme().orElseThrow());
            assertEquals("app.example.com", original.host().orElseThrow());
            assertEquals(8443, original.port().orElseThrow());
            assertEquals("/ui", original.contextPath());
            assertEquals("203.0.113.7", original.clientIp().orElseThrow());

            var reResolved = resolver.resolve(headers(original.toXForwardedHeaders()));
            assertEquals(original, reResolved);
        }

        @Test
        @DisplayName("re-resolves the RFC 7239 Forwarded serialization (context path excepted)")
        void forwardedRoundTrip() {
            ForwardedResolverConfig config = ForwardedResolverConfig.builder()
                    .trustAll(true)
                    .trustedProxies(Set.of("10.0.0.0/8"))
                    .build();
            ForwardedHeaderResolver resolver = resolver(config);

            var original = resolver.resolve(headers(Map.of(
                    "X-Forwarded-Proto", "https",
                    "X-Forwarded-Host", "app.example.com:8443",
                    "X-Forwarded-For", "203.0.113.7, 10.0.0.5")));

            String forwarded = original.toForwardedHeader().orElseThrow();
            var reResolved = resolver.resolve(headers(Map.of("Forwarded", forwarded)));

            assertEquals(original.scheme(), reResolved.scheme());
            assertEquals(original.host(), reResolved.host());
            assertEquals(original.port(), reResolved.port());
            assertEquals(original.clientIp(), reResolved.clientIp());
            assertEquals("", reResolved.contextPath());
        }

        @Test
        @DisplayName("context path is lost through Forwarded but kept through X-Forwarded-Prefix")
        void contextPathAsymmetry() {
            var forwarding = new ResolvedForwarding(Optional.empty(), Optional.empty(),
                    OptionalInt.empty(), "/ui", Optional.empty());
            assertTrue(forwarding.toForwardedHeader().isEmpty());
            assertFalse(forwarding.toXForwardedHeaders().isEmpty());
        }
    }

    /**
     * Every diagnostic must name the header the value was actually read from. Reporting the head of
     * the precedence list instead sends an operator to a header the request never carried.
     *
     * <p>Each assertion below matches through the colon that closes the header-name slot of the
     * record template, so a message naming the sibling header cannot satisfy it.</p>
     */
    @Nested
    @DisplayName("Diagnostic header attribution")
    class DiagnosticAttribution {

        /** A raw value the header-value pipeline rejects outright (CRLF injection). */
        private static final String CRLF_REJECTED = "\r\nInjected: 1";

        /** Exceeds MAX_HEADER_VALUE_LENGTH_DEFAULT (2048) while carrying no control character. */
        private static final String OVER_LENGTH_PATH = "/" + "a".repeat(2100);

        @Test
        @DisplayName("names X-ProxyHost, not X-Forwarded-Host, for a rejected proxy host")
        void attributesProxyHost() {
            var result = trustAllResolver()
                    .resolve(headers(Map.of("X-ProxyHost", "evil.com" + CRLF_REJECTED)));

            assertTrue(result.host().isEmpty(), "a rejected value stays dropped");
            LogAsserts.assertSingleLogMessagePresentContaining(TestLogLevel.WARN,
                    "Rejecting forwarded header X-ProxyHost:");
        }

        @Test
        @DisplayName("names X-ProxyScheme, not X-Forwarded-Proto, for a rejected proxy scheme")
        void attributesProxyScheme() {
            var result = trustAllResolver()
                    .resolve(headers(Map.of("X-ProxyScheme", "https" + CRLF_REJECTED)));

            assertTrue(result.scheme().isEmpty(), "a rejected value stays dropped");
            LogAsserts.assertSingleLogMessagePresentContaining(TestLogLevel.WARN,
                    "Rejecting forwarded header X-ProxyScheme:");
        }

        @Test
        @DisplayName("names X-ProxyContextPath, not X-Forwarded-Prefix, for a rejected context path")
        void attributesProxyContextPath() {
            var result = trustAllResolver()
                    .resolve(headers(Map.of("X-ProxyContextPath", OVER_LENGTH_PATH)));

            assertEquals("", result.contextPath(), "a rejected value stays dropped");
            LogAsserts.assertSingleLogMessagePresentContaining(TestLogLevel.WARN,
                    "Rejecting forwarded header X-ProxyContextPath:");
        }

        @Test
        @DisplayName("names X-ProxyPort, not X-Forwarded-Port, for a rejected proxy port")
        void attributesProxyPort() {
            var result = trustAllResolver()
                    .resolve(headers(Map.of("X-ProxyPort", "8443" + CRLF_REJECTED)));

            assertTrue(result.port().isEmpty(), "a rejected value stays dropped");
            LogAsserts.assertSingleLogMessagePresentContaining(TestLogLevel.WARN,
                    "Rejecting forwarded header X-ProxyPort:");
        }

        @Test
        @DisplayName("names X-ProxyScheme as the de-facto side of a scheme disagreement")
        void attributesProxySchemeInDisagreement() {
            var result = trustAllResolver().resolve(headers(Map.of(
                    "X-ProxyScheme", "http",
                    "Forwarded", "proto=https")));

            assertTrue(result.scheme().isEmpty(), "a forged source must not win by precedence");
            LogAsserts.assertLogMessagePresentContaining(TestLogLevel.WARN,
                    "sources disagree: X-ProxyScheme resolves to");
        }

        @Test
        @DisplayName("still names the X-Forwarded-* header when that is the matched source")
        void attributesXForwardedFamilyUnchanged() {
            var result = trustAllResolver()
                    .resolve(headers(Map.of("X-Forwarded-Host", "evil.com" + CRLF_REJECTED)));

            assertTrue(result.host().isEmpty());
            LogAsserts.assertSingleLogMessagePresentContaining(TestLogLevel.WARN,
                    "Rejecting forwarded header X-Forwarded-Host:");
        }

        @Test
        @DisplayName("names Forwarded, not X-Forwarded-Proto, for a rejected RFC 7239 header value")
        void attributesForwardedHeader() {
            var result = trustAllResolver()
                    .resolve(headers(Map.of("Forwarded", "proto=" + "h".repeat(2100))));

            assertTrue(result.scheme().isEmpty(), "an over-long value stays dropped");
            LogAsserts.assertLogMessagePresentContaining(TestLogLevel.WARN,
                    "Rejecting forwarded header Forwarded:");
        }
    }

    /**
     * A log line is an attacker-reachable sink: the rejection diagnostics interpolate the
     * <em>raw</em> header value, so a value able to end or reorder the rendered line can forge an
     * entry an operator then reads as the server's own. {@code Character.isISOControl} covers CR and
     * LF, but {@code U+2028} and {@code U+2029} break a line just as effectively in a log viewer,
     * and {@code U+202E} reverses everything rendered after it.
     *
     * <p>Nothing upstream neutralises them: the character stage rejects the value for carrying a
     * non-ASCII codepoint and the resolver then logs the very value it rejected, un-decoded and
     * un-rewritten. The sanitiser is therefore the only thing between those codepoints and the log,
     * which is what these cases pin.</p>
     */
    @Nested
    @DisplayName("Log-forging sanitization")
    class LogForgingSanitization {

        private static final String REJECTION_FRAGMENT = "failed security sanitization";

        /**
         * Reads the emitted message itself rather than merely asserting that some record matched —
         * the negative half below ("the raw codepoint is absent") cannot be expressed as a
         * present-containing assertion at all.
         *
         * @return the single sanitization-rejection WARN message the resolver emitted
         */
        private static String singleRejectionMessage() {
            var records = TestLoggerFactory.getTestHandler()
                    .resolveLogMessagesContaining(TestLogLevel.WARN, REJECTION_FRAGMENT);
            assertEquals(1, records.size(),
                    () -> "expected exactly one sanitization-rejection WARN, got " + records.size());
            return records.getFirst().getMessage();
        }

        @ParameterizedTest
        @ValueSource(ints = {0x2028, 0x2029, 0x202E})
        @DisplayName("replaces a line-forging codepoint with ? instead of writing it to the log")
        void neutralisesLineForgingCodepoint(int codePoint) {
            String hostile = "app.example.com" + Character.toString(codePoint) + "Injected: 1";

            var result = trustAllResolver().resolve(headers(Map.of("X-Forwarded-Host", hostile)));
            String logged = singleRejectionMessage();

            assertAll("the rejected raw value is what reaches the log, so it must be neutralised first",
                    () -> assertTrue(result.host().isEmpty(), "the hostile value stays dropped"),
                    () -> assertTrue(logged.contains("app.example.com?Injected: 1"),
                            () -> "the codepoint must be replaced by the ? substitution, but the "
                                    + "message rendered as: " + logged),
                    () -> assertTrue(logged.indexOf(codePoint) < 0,
                            () -> "U+%04X must not reach the log verbatim".formatted(codePoint)));
        }

        /**
         * The matched control for {@link #neutralisesLineForgingCodepoint(int)}: the same shape, the
         * same rejection path, and a non-ASCII character that is <em>not</em> line-forging. Without
         * it the requirement could be satisfied by replacing every unusual character — which would
         * make the diagnostic useless for reading what the proxy actually sent, and would make the
         * assertions above pass for the wrong reason.
         */
        @Test
        @DisplayName("control: a printable character the pipeline also rejects is interpolated verbatim")
        void printableCharacterIsInterpolatedVerbatim() {
            String hostile = "app.example.com" + Character.toString(0x00E9) + "Injected: 1";

            var result = trustAllResolver().resolve(headers(Map.of("X-Forwarded-Host", hostile)));
            String logged = singleRejectionMessage();

            assertAll("only the characters that forge a line are substituted",
                    () -> assertTrue(result.host().isEmpty(),
                            "the non-ASCII value is rejected here too, so both cases take one path"),
                    () -> assertTrue(logged.contains(hostile),
                            () -> "a printable character neither ends nor reorders the line, so it "
                                    + "must survive verbatim, but the message rendered as: " + logged));
        }

        /**
         * The three codepoints are neutralised wherever an untrusted value is interpolated, not only
         * on the host header, so the guard cannot be satisfied by one call site. A context path is
         * the second such sink and reaches the sanitiser through the same rejection diagnostic.
         */
        @Test
        @DisplayName("neutralises the separator on the context-path diagnostic too")
        void neutralisesOnContextPathDiagnostic() {
            String hostile = "/app" + Character.toString(0x2028) + "Injected: 1";

            var result = trustAllResolver().resolve(headers(Map.of("X-ProxyContextPath", hostile)));
            String logged = singleRejectionMessage();

            assertAll("the sanitiser sits at the diagnostic, not at one field's resolver",
                    () -> assertEquals("", result.contextPath(), "the hostile value stays dropped"),
                    () -> assertTrue(logged.contains("/app?Injected: 1"),
                            () -> "expected the ? substitution, but the message rendered as: " + logged),
                    () -> assertTrue(logged.indexOf(0x2028) < 0,
                            () -> "U+2028 must not reach the log verbatim either: " + logged));
        }
    }
}
