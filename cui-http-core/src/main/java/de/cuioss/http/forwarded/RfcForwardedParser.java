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

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * Minimal RFC 7239 {@code Forwarded} header parser.
 *
 * <p>Grammar (RFC 7239 §4):</p>
 * <pre>
 * Forwarded         = 1#forwarded-element
 * forwarded-element = [ forwarded-pair ] *( ";" [ forwarded-pair ] )
 * forwarded-pair    = token "=" value
 * value             = token / quoted-string
 * </pre>
 *
 * <p>Extracts the last {@code proto} and {@code host} directives (case-insensitive names) and the
 * ordered list of {@code for} node identifiers across all comma-separated elements. Comma and
 * semicolon separators inside quoted strings are honored. Note: {@code Forwarded} has no
 * prefix/context-path directive, so none is extracted.</p>
 *
 * <p><strong>Last directive wins.</strong> Each proxy in the chain appends its own forwarded-element,
 * so the rightmost {@code proto}/{@code host} is the one contributed by the nearest (and therefore
 * most trustworthy) hop; any earlier occurrence is attacker-supplied when the client sent a
 * {@code Forwarded} header of its own. The {@code for} list is unaffected — it stays in appearance
 * order, because the chain walk consumes it right-to-left itself.</p>
 *
 * <p><strong>A malformed pair is reported, not swallowed, and the parse runs on.</strong> A
 * {@code forwarded-pair} that is non-blank yet carries no {@code =}, an empty directive name, or an
 * empty (post-unquoting) value violates the grammar. Such a pair marks the result
 * {@linkplain Parsed#malformed() malformed}, and every other pair of the header is still read, so
 * the caller can tell which fields the header names <em>anywhere</em> — {@code proto=https;broken}
 * and {@code broken;proto=https} both report {@code proto} with {@code malformed=true}. The parse
 * must not stop at the offending pair: a proxy appends its element at the end of the header, so a
 * parse that stopped early never reached the proxy's statement, and one broken pair written by the
 * client erased it (ADR-0027). A pair with an empty value still names its field and is reported;
 * a bare token without {@code =} is not a pair and names nothing.</p>
 *
 * <p><strong>A misplaced quote is malformed, and the header is then read without its
 * quotes.</strong> The grammar admits a quote in one place only: a quoted-string opens directly
 * after the {@code =} of its pair and is followed by a separator or the end of the header. A quote
 * anywhere else, or a quoted-string that never closes, swallows separators it should not — the
 * proxy's appended element included — so the quotes can no longer say where a pair ends. The
 * header is split on every {@code ,} and {@code ;} instead. That may report a field whose name
 * only occurs inside what was meant as a quoted value; for a header that is not believed anyway,
 * reporting one field too many fails closed, and reporting one too few is the hole.</p>
 *
 * <p>What a malformed result reports is a <em>presence</em> signal, not a licence to honor anything:
 * a malformed header is unresolvable, and the caller supplies nothing from it to the
 * reconciliation. What the reported directives buy is per-field scope — a header that names a
 * {@code proto} and is broken drops only the scheme, instead of erasing every field a legitimate
 * proxy attested. The grammar's optional {@code forwarded-pair} is honored: a pair that is blank
 * after stripping (e.g. a trailing {@code ;}) is legal and is skipped.</p>
 *
 * <p><strong>The input need not be sanitized.</strong> The resolver also passes a raw value that
 * the header-value pipeline rejected, to learn which fields it names. The parse is a single pass
 * over the characters, makes no assumption about them, and its result is then never read for a
 * value.</p>
 */
final class RfcForwardedParser {

    private RfcForwardedParser() {
    }

    /**
     * The relevant directives pulled from a {@code Forwarded} header value.
     *
     * <p>When {@code malformed} is {@code true} the header violated the grammar. The directives
     * reported are then every one the header names, on either side of the violation. Read them as
     * "which fields did this header speak about", never as values to honor - a reported value may
     * be empty or carry a stray quote: the header is unresolvable, so the caller takes no value
     * from it, yet it still contests the fields it did speak about, which fail closed through the
     * ordinary disagreement path.</p>
     *
     * @param proto      the last {@code proto} directive of the header, if it names one
     * @param hostValues every {@code host} directive of the header, in appearance order, possibly
     *                   empty. The last one is {@linkplain #host() the host}; the earlier ones are
     *                   kept because each is a statement the header made, which matters once the
     *                   header cannot be believed
     * @param forValues  the ordered {@code for} node identifiers (unquoted) of the header, possibly
     *                   empty
     * @param malformed  whether a non-blank {@code forwarded-pair} violated the grammar or a quote
     *                   stands where the grammar admits none
     */
    record Parsed(Optional<String> proto, List<String> hostValues, List<String> forValues, boolean malformed) {

        /**
         * @return the last {@code host} directive of the header, if it names one: the one the
         *         nearest hop contributed
         */
        Optional<String> host() {
            return hostValues.isEmpty() ? Optional.empty() : Optional.of(hostValues.getLast());
        }
    }

    static Parsed parse(String headerValue) {
        Accumulator acc = new Accumulator();
        // A quote outside the one place the grammar admits it makes the header malformed and its
        // quotes meaningless as pair boundaries, so the header is split on every separator instead.
        boolean honorQuotes = quotesAreWellPlaced(headerValue);
        acc.malformed = !honorQuotes;
        for (String element : split(headerValue, ',', honorQuotes)) {
            for (String pair : split(element, ';', honorQuotes)) {
                acc.apply(pair);
            }
        }
        return acc.toParsed();
    }

    /**
     * Mutable accumulator that applies one {@code token=value} pair, keeping the last
     * {@code proto}/{@code host} and appending every {@code for} in appearance order. A pair that
     * violates the grammar raises {@link #malformed} instead of being discarded, and does not end
     * the accumulation.
     */
    private static final class Accumulator {

        private String proto;
        private boolean malformed;
        private final List<String> hostValues = new ArrayList<>();
        private final List<String> forValues = new ArrayList<>();

        /**
         * Snapshots what has been accumulated over the whole header, malformed or not.
         */
        private Parsed toParsed() {
            return new Parsed(Optional.ofNullable(proto), List.copyOf(hostValues),
                    List.copyOf(forValues), malformed);
        }

        private void apply(String pair) {
            String stripped = pair.strip();
            if (stripped.isEmpty()) {
                // RFC 7239 §4: forwarded-pair is optional, so a blank pair (e.g. a trailing ';') is legal.
                return;
            }
            // eq == 0 is an empty directive name ("=value"), eq < 0 is a pair without '=' at all.
            int eq = stripped.indexOf('=');
            if (eq <= 0) {
                malformed = true;
                return;
            }
            String name = stripped.substring(0, eq).strip().toLowerCase(Locale.ROOT);
            String value = unquote(stripped.substring(eq + 1).strip());
            if (value.isEmpty()) {
                // Malformed, and the pair still names its field: it is recorded below.
                malformed = true;
            }
            switch (name) {
                case "proto" -> proto = value;
                case "host" -> hostValues.add(value);
                case "for" -> forValues.add(value);
                default -> { /* ignore by, ext, and unknown directives */
                }
            }
        }

        /**
         * Strips surrounding double quotes and unescapes {@code \\x} sequences; returns non-quoted
         * input unchanged.
         */
        private static String unquote(String value) {
            if (value.length() < 2 || value.charAt(0) != '"' || value.charAt(value.length() - 1) != '"') {
                return value;
            }
            StringBuilder out = new StringBuilder(value.length() - 2);
            boolean escaped = false;
            for (int i = 1; i < value.length() - 1; i++) {
                char c = value.charAt(i);
                if (escaped) {
                    out.append(c);
                    escaped = false;
                } else if (c == '\\') {
                    escaped = true;
                } else {
                    out.append(c);
                }
            }
            return out.toString();
        }
    }

    /**
     * Whether every double quote of the value stands where the RFC 7239 grammar admits one:
     * {@code value = token / quoted-string}, so a quoted-string opens directly after the {@code =}
     * of its pair and is followed by a separator or the end of the value, and a token holds no
     * quote at all. Optional whitespace around the quoted-string is tolerated, as it is by the pair
     * parsing.
     *
     * <p>Counting quotes does not answer this. An open quote written by a client is closed by the
     * first quote of the element a proxy appends, and from there every quote of the proxy's element
     * is read with the opposite meaning. If one of the proxy's quoted values holds an escaped
     * quote, the count comes back into balance and the value ends outside a quote, with the
     * proxy's pairs swallowed. Position does answer it: a quote that closes a client's string
     * where the proxy opened one is followed by the proxy's value instead of a separator, and a
     * quote that opens where the proxy closed or escaped one is not preceded by {@code =}.</p>
     *
     * @return {@code false} when a quote is misplaced or a quoted-string never closes
     */
    private static boolean quotesAreWellPlaced(String input) {
        boolean inQuotes = false;
        boolean escaped = false;
        for (int i = 0; i < input.length(); i++) {
            char c = input.charAt(i);
            if (!inQuotes) {
                if (c == '"') {
                    if (!opensAValue(input, i)) {
                        return false;
                    }
                    inQuotes = true;
                }
            } else if (escaped) {
                escaped = false;
            } else if (c == '\\') {
                escaped = true;
            } else if (c == '"') {
                if (!endsAValue(input, i)) {
                    return false;
                }
                inQuotes = false;
            }
        }
        return !inQuotes;
    }

    /** Whether the quote at {@code position} follows the {@code =} of its pair. */
    private static boolean opensAValue(String input, int position) {
        int before = position - 1;
        while (before >= 0 && isOptionalWhitespace(input.charAt(before))) {
            before--;
        }
        return before >= 0 && input.charAt(before) == '=';
    }

    /** Whether the quote at {@code position} is followed by a separator or the end of the value. */
    private static boolean endsAValue(String input, int position) {
        int after = position + 1;
        while (after < input.length() && isOptionalWhitespace(input.charAt(after))) {
            after++;
        }
        return after == input.length() || input.charAt(after) == ',' || input.charAt(after) == ';';
    }

    private static boolean isOptionalWhitespace(char c) {
        return c == ' ' || c == '\t';
    }

    /**
     * Splits on {@code separator}. With {@code honorQuotes} a separator inside a double-quoted
     * string is not a split point (backslash escapes are honored inside quotes); without it every
     * occurrence of the separator splits, which is how a header with a misplaced quote is read.
     */
    private static List<String> split(String input, char separator, boolean honorQuotes) {
        List<String> parts = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        boolean inQuotes = false;
        boolean escaped = false;
        for (int i = 0; i < input.length(); i++) {
            char c = input.charAt(i);
            if (escaped) {
                current.append(c);
                escaped = false;
            } else if (c == '\\' && inQuotes) {
                current.append(c);
                escaped = true;
            } else if (c == '"' && honorQuotes) {
                inQuotes = !inQuotes;
                current.append(c);
            } else if (c == separator && !inQuotes) {
                parts.add(current.toString());
                current.setLength(0);
            } else {
                current.append(c);
            }
        }
        parts.add(current.toString());
        return parts;
    }
}
