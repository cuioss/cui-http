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

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("RfcForwardedParser")
class RfcForwardedParserTest {

    @Test
    @DisplayName("extracts proto, host, and the ordered for chain")
    void extractsDirectives() {
        RfcForwardedParser.Parsed parsed = RfcForwardedParser.parse(
                "for=203.0.113.7;host=app.example.com;proto=https, for=10.0.0.5");

        assertEquals("https", parsed.proto().orElseThrow());
        assertEquals("app.example.com", parsed.host().orElseThrow());
        assertEquals(List.of("203.0.113.7", "10.0.0.5"), parsed.forValues());
    }

    @Test
    @DisplayName("unquotes quoted values and keeps commas inside quotes")
    void handlesQuotedValues() {
        RfcForwardedParser.Parsed parsed = RfcForwardedParser.parse("for=\"[2001:db8::1]:443\";host=\"a,b\"");

        assertEquals("[2001:db8::1]:443", parsed.forValues().getFirst());
        assertEquals("a,b", parsed.host().orElseThrow());
    }

    @Test
    @DisplayName("unescapes backslash-escaped characters inside a quoted value")
    void unescapesEscapedCharacters() {
        // host="a\"b" -> a"b ; for="x\\y" -> x\y
        RfcForwardedParser.Parsed parsed = RfcForwardedParser.parse("host=\"a\\\"b\";for=\"x\\\\y\"");

        assertEquals("a\"b", parsed.host().orElseThrow());
        assertEquals("x\\y", parsed.forValues().getFirst());
    }

    @Test
    @DisplayName("takes the last proto across elements")
    void lastProtoWins() {
        RfcForwardedParser.Parsed parsed = RfcForwardedParser.parse("proto=https, proto=http");

        assertEquals("http", parsed.proto().orElseThrow(), "the nearest hop appends last, so its proto wins");
    }

    @Test
    @DisplayName("takes the last host across elements")
    void lastHostWins() {
        RfcForwardedParser.Parsed parsed = RfcForwardedParser.parse("host=attacker.example, host=app.example.com");

        assertEquals("app.example.com", parsed.host().orElseThrow(),
                "the nearest hop appends last, so its host wins");
    }

    @Test
    @DisplayName("is case-insensitive on directive names and ignores unknown directives")
    void caseInsensitiveAndIgnoresUnknown() {
        RfcForwardedParser.Parsed parsed = RfcForwardedParser.parse("Proto=https;By=10.0.0.1;ext=x");

        assertEquals("https", parsed.proto().orElseThrow());
        assertTrue(parsed.host().isEmpty());
        assertTrue(parsed.forValues().isEmpty());
    }

    @Nested
    @DisplayName("malformed forwarded-pair")
    class MalformedPairs {

        /**
         * A pair with an empty value violates the grammar, and it still names its field: the
         * directive is reported as present so that the field is contested. A bare token without
         * {@code =} is not a pair and names nothing.
         */
        @Test
        @DisplayName("marks the header malformed when a pair carries an empty value, and still reports the field it names")
        void rejectsEmptyValue() {
            RfcForwardedParser.Parsed parsed = RfcForwardedParser.parse("proto=;host");

            assertAll("rejected header",
                    () -> assertTrue(parsed.malformed(), "proto= carries no value, so the header is malformed"),
                    () -> assertTrue(parsed.proto().isPresent(), "proto= names the scheme"),
                    () -> assertTrue(parsed.host().isEmpty(), "a bare 'host' token is not a pair and names nothing"),
                    () -> assertTrue(parsed.forValues().isEmpty(), "the header carries no for pair"));
        }

        @Test
        @DisplayName("rejects the whole header when a non-blank pair carries no '='")
        void rejectsPairWithoutEquals() {
            RfcForwardedParser.Parsed parsed = RfcForwardedParser.parse("host");

            assertTrue(parsed.malformed(), "a pair without '=' violates the forwarded-pair grammar");
        }

        @Test
        @DisplayName("rejects the whole header when a pair carries an empty directive name")
        void rejectsEmptyDirectiveName() {
            RfcForwardedParser.Parsed parsed = RfcForwardedParser.parse("=https");

            assertTrue(parsed.malformed(), "an empty directive name violates the forwarded-pair grammar");
        }

        @Test
        @DisplayName("accepts a grammatically legal blank pair and still parses the header")
        void acceptsLegalBlankPair() {
            RfcForwardedParser.Parsed parsed = RfcForwardedParser.parse("for=203.0.113.7;");

            assertAll("accepted header",
                    () -> assertFalse(parsed.malformed(),
                            "RFC 7239 §4 makes forwarded-pair optional, so a trailing ';' is legal"),
                    () -> assertEquals(List.of("203.0.113.7"), parsed.forValues()));
        }

        /**
         * A proxy appends its own element at the end of the header, so whatever a client wrote
         * comes first. A parse that stopped at the first malformed pair never reached the proxy's
         * statement, and a single broken pair erased it. The parse therefore runs to the end: the
         * header is malformed and unbelievable, and every field it names is reported.
         */
        @Test
        @DisplayName("keeps reading after a malformed pair")
        void continuesPastAMalformedPair() {
            RfcForwardedParser.Parsed parsed = RfcForwardedParser.parse("host, proto=https");

            assertAll("the later element is still read",
                    () -> assertTrue(parsed.malformed()),
                    () -> assertTrue(parsed.proto().isPresent(),
                            "the trailing proto names the scheme, whatever came before it"));
        }

        /**
         * Position does not decide which fields a malformed header names. The two orders below are
         * asserted as a matched pair because the earlier rule gave them different answers.
         */
        @ParameterizedTest
        @ValueSource(strings = {"proto=https;broken", "broken;proto=https", "broken, proto=https", "=x;proto=https"})
        @DisplayName("reports a directive wherever the malformed pair sits")
        void reportsDirectivesOnBothSidesOfAMalformedPair(String header) {
            RfcForwardedParser.Parsed parsed = RfcForwardedParser.parse(header);

            assertAll(header,
                    () -> assertTrue(parsed.malformed()),
                    () -> assertTrue(parsed.proto().isPresent(), "the header names the scheme"),
                    () -> assertTrue(parsed.host().isEmpty(), "it names no host"),
                    () -> assertTrue(parsed.forValues().isEmpty(), "it names no for chain"));
        }

        /**
         * Reading on must not forget what was read: a later host pair replaces the earlier one as
         * "the" host, and the earlier one is still a statement the header made.
         */
        @Test
        @DisplayName("keeps every host pair of the header, in order")
        void keepsEveryHostPair() {
            RfcForwardedParser.Parsed parsed = RfcForwardedParser.parse("host=\"a:9000\";bad;host=b");

            assertAll(
                    () -> assertTrue(parsed.malformed()),
                    () -> assertEquals(List.of("a:9000", "b"), parsed.hostValues()),
                    () -> assertEquals("b", parsed.host().orElseThrow(), "the last host pair is the host"));
        }

        @Test
        @DisplayName("reports a for pair that follows a malformed pair")
        void reportsForChainAfterAMalformedPair() {
            RfcForwardedParser.Parsed parsed = RfcForwardedParser.parse("broken, for=203.0.113.7");

            assertAll(
                    () -> assertTrue(parsed.malformed()),
                    () -> assertFalse(parsed.forValues().isEmpty(), "the header names the client chain"));
        }
    }

    @Nested
    @DisplayName("unterminated quoted-string")
    class UnterminatedQuote {

        /**
         * A quoted-string that never closes swallows every separator after it, the proxy's appended
         * element included. The grammar is violated, so the header is malformed; and because the
         * quotes can no longer say where a pair ends, the header is read without them.
         */
        @ParameterizedTest
        @ValueSource(strings = {
                "ext=\"a, host=trusted.example",
                "ext=\"a\\\", host=trusted.example",
                "ext=\"a, host=\"trusted.example:8443\""})
        @DisplayName("is malformed, and the directives behind the open quote are still reported")
        void reportsDirectivesBehindAnOpenQuote(String header) {
            RfcForwardedParser.Parsed parsed = RfcForwardedParser.parse(header);

            assertAll(header,
                    () -> assertTrue(parsed.malformed(), "an unterminated quoted-string violates the grammar"),
                    () -> assertTrue(parsed.host().isPresent(), "the host pair behind the open quote names the host"));
        }

        /**
         * Counting quotes is not enough. A quote state inherited from an open client quote can come
         * back into balance inside the proxy's own element - through an escaped quote in one of its
         * quoted values - and the header then ends outside a quote with the proxy's pair swallowed.
         * What gives such a header away is where its quotes stand: a quoted-string opens directly
         * after {@code =} and is followed by a separator, and nowhere else.
         */
        @ParameterizedTest
        @ValueSource(strings = {
                "ext=\"a, host=trusted.example;ext=\"foo\\\"bar\"",
                "for=a\"b;host=trusted.example;ext=c\"d",
                "ext=\"a\"b;host=trusted.example",
                "ext=\"a, host=\";x=\"b"})
        @DisplayName("a misplaced quote is malformed even when the quotes balance, and hides no directive")
        void reportsDirectivesBehindAMisplacedQuote(String header) {
            RfcForwardedParser.Parsed parsed = RfcForwardedParser.parse(header);

            assertAll(header,
                    () -> assertTrue(parsed.malformed(), "a quote outside the value position violates the grammar"),
                    () -> assertTrue(parsed.host().isPresent(), "the host pair is still reported"));
        }

        /** Controls for the placement rule: every legal position of a quoted-string still parses. */
        @ParameterizedTest
        @ValueSource(strings = {
                "for=\"[2001:db8::1]:4711\";host=\"h.example:8443\"",
                "host= \"h.example\" ; proto=https",
                "ext=\"a\\\"b\";host=h.example",
                "ext=\"\";host=h.example, for=\"10.0.0.5\""})
        @DisplayName("a quoted-string in value position is not a misplaced quote")
        void acceptsQuotedStringsInValuePosition(String header) {
            RfcForwardedParser.Parsed parsed = RfcForwardedParser.parse(header);

            assertTrue(parsed.host().orElseThrow().startsWith("h.example"), header);
        }

        /** The control: a closed quote is honored, and what it contains is a value, not a pair. */
        @Test
        @DisplayName("a closed quote still hides the separators inside it")
        void closedQuoteKeepsItsContent() {
            RfcForwardedParser.Parsed parsed = RfcForwardedParser.parse("ext=\"a, host=trusted.example\";proto=https");

            assertAll(
                    () -> assertFalse(parsed.malformed()),
                    () -> assertTrue(parsed.host().isEmpty(), "host= sits inside a quoted value"),
                    () -> assertEquals("https", parsed.proto().orElseThrow()));
        }
    }
}
