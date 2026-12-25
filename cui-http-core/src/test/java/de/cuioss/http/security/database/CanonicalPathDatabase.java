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
package de.cuioss.http.security.database;

import org.junit.jupiter.api.extension.ExtensionContext;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.ArgumentsProvider;

import java.util.List;
import java.util.stream.Stream;

/**
 * Database of legitimate URL paths whose decoded form and wire form differ, each in the three
 * spellings of a {@link CanonicalPathTestCase}.
 *
 * <p><strong>Purpose.</strong> A validator that returns the decoded path only leaves a reverse
 * proxy with nothing safe to forward. These cases pin what a validator that returns both forms
 * has to deliver: the decoded form, the canonical wire form, and the same result whether the
 * caller hands in the wire form or the already-decoded one.</p>
 *
 * <p><strong>Seeding rule.</strong> Every case is an ordinary path that holds a space, a
 * non-ASCII letter, a literal percent sign, a pipe or a literal plus sign - the characters whose
 * handling differs between the two forms - or a wire form that is valid without being canonical.
 * No case holds anything a configuration refuses: no {@code ..} segment, no {@code ;}, no
 * percent-encoded separator, no control character, and no raw character outside the RFC 3986 path
 * set in its wire form.</p>
 *
 * @since 3.4
 */
public class CanonicalPathDatabase {

    /** The path named in the canonical-path contract: space, percent sign, pipe and umlaut. */
    public static final CanonicalPathTestCase SPACE_PERCENT_PIPE_UMLAUT = new CanonicalPathTestCase(
            "/files/a%20b%25c%7Cd/%C3%BC",
            "/files/a b%c|d/\u00FC",
            "/files/a%20b%25c%7Cd/%C3%BC",
            "A file path with a space, a literal percent sign, a pipe and an umlaut, each escaped canonically",
            "Each of the four characters is ordinary file-name content. Forwarding the decoded form would put a raw space and a raw '%c' on the request line; the wire form keeps every escape."
    );

    /** A literal percent sign at the end of a segment. */
    public static final CanonicalPathTestCase TRAILING_PERCENT = new CanonicalPathTestCase(
            "/discount/100%25",
            "/discount/100%",
            "/discount/100%25",
            "A segment that ends in a literal percent sign",
            "'%25' is the only spelling of a percent sign in a path. The decoded '%' is followed by nothing, so it is not the start of an escape and no second encoding layer."
    );

    /** A literal plus sign next to an escaped space. */
    public static final CanonicalPathTestCase LITERAL_PLUS_AND_SPACE = new CanonicalPathTestCase(
            "/search/c++%20notes",
            "/search/c++ notes",
            "/search/c++%20notes",
            "A literal plus sign next to an escaped space",
            "In a path a '+' is a plus sign (RFC 3986 Section 3.3), not a space as in form encoding. It stays a '+' in both forms, and the space stays '%20'."
    );

    /** A plus sign a client escaped although a path segment admits it. */
    public static final CanonicalPathTestCase ESCAPED_PLUS = new CanonicalPathTestCase(
            "/search/1%2B1",
            "/search/1+1",
            "/search/1+1",
            "A plus sign a client percent-encoded although a path segment admits it unescaped",
            "'%2B' and '+' denote the same character in a path, so both spellings decode to '1+1'. The canonical wire form writes the character itself."
    );

    /** Escapes with lower-case hex digits. */
    public static final CanonicalPathTestCase LOWERCASE_HEX_ESCAPES = new CanonicalPathTestCase(
            "/users/j%c3%bcrgen%20m",
            "/users/j\u00FCrgen m",
            "/users/j%C3%BCrgen%20m",
            "A UTF-8 name whose escapes use lower-case hex digits",
            "Hex digits of an escape are case-insensitive (RFC 3986 Section 2.1), which recommends upper case. The decoded form is the same; the canonical wire form uses upper case."
    );

    /** An unreserved character a client escaped. */
    public static final CanonicalPathTestCase ESCAPED_UNRESERVED_CHARACTER = new CanonicalPathTestCase(
            "/%7Euser/notes%2Etxt",
            "/~user/notes.txt",
            "/~user/notes.txt",
            "A tilde and a dot a client percent-encoded although they are unreserved",
            "RFC 3986 Section 2.3 declares an escaped unreserved character equivalent to the character. The canonical wire form writes the character itself."
    );

    /** A four-byte UTF-8 sequence: a character outside the Basic Multilingual Plane. */
    public static final CanonicalPathTestCase SUPPLEMENTARY_CHARACTER = new CanonicalPathTestCase(
            "/emoji/%F0%9F%98%80/list",
            "/emoji/\uD83D\uDE00/list",
            "/emoji/%F0%9F%98%80/list",
            "A character outside the Basic Multilingual Plane, four UTF-8 octets",
            "The character is one code point and two UTF-16 code units. Its wire form is the four octets of its UTF-8 encoding, not an escape per code unit."
    );

    /** A pipe-separated list, as used for multi-value path segments. */
    public static final CanonicalPathTestCase PIPE_SEPARATED_LIST = new CanonicalPathTestCase(
            "/tags/red%7Cgreen%7Cblue",
            "/tags/red|green|blue",
            "/tags/red%7Cgreen%7Cblue",
            "A pipe-separated list of values in one segment",
            "A pipe is not a path character and has no meaning to a path parser; APIs use it as a list separator. It must reach the next hop escaped."
    );

    /** A single-dot segment and a doubled slash, which normalisation removes. */
    public static final CanonicalPathTestCase DOT_SEGMENT_AND_EMPTY_SEGMENT = new CanonicalPathTestCase(
            "/docs/./my%20file//v2",
            "/docs/my file/v2",
            "/docs/my%20file/v2",
            "A single-dot segment and an empty segment around a name with a space",
            "A '.' segment and an empty segment name no location (RFC 3986 Section 5.2.4). Both forms are returned without them, so the path that is routed on and the path that is forwarded agree."
    );

    private static final List<CanonicalPathTestCase> ALL_TEST_CASES = List.of(
            SPACE_PERCENT_PIPE_UMLAUT,
            TRAILING_PERCENT,
            LITERAL_PLUS_AND_SPACE,
            ESCAPED_PLUS,
            LOWERCASE_HEX_ESCAPES,
            ESCAPED_UNRESERVED_CHARACTER,
            SUPPLEMENTARY_CHARACTER,
            PIPE_SEPARATED_LIST,
            DOT_SEGMENT_AND_EMPTY_SEGMENT
    );

    /**
     * @return every case of this database
     */
    public List<CanonicalPathTestCase> getTestCases() {
        return ALL_TEST_CASES;
    }

    /**
     * @return the name of this database
     */
    public String getDatabaseName() {
        return "Canonical Path Database";
    }

    /**
     * @return what this database holds
     */
    public String getDescription() {
        return "Legitimate URL paths whose decoded form and wire form differ, each with the wire form a client may send, the decoded form to route on and the canonical wire form to forward";
    }

    /**
     * JUnit 5 ArgumentsProvider that hands every {@link CanonicalPathTestCase} to a parameterized
     * test.
     *
     * <pre>
     * &#64;ParameterizedTest
     * &#64;ArgumentsSource(CanonicalPathDatabase.ArgumentsProvider.class)
     * void shouldReturnBothForms(CanonicalPathTestCase testCase) {
     *     // testCase.wirePath(), testCase.decodedPath(), testCase.canonicalWirePath()
     * }
     * </pre>
     *
     * @since 3.4
     */
    public static class CaseProvider implements ArgumentsProvider {

        @Override
        public Stream<? extends Arguments> provideArguments(ExtensionContext context) {
            return new CanonicalPathDatabase().getTestCases().stream().map(Arguments::of);
        }
    }
}
