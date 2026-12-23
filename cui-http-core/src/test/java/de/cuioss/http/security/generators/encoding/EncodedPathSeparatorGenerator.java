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
package de.cuioss.http.security.generators.encoding;

import de.cuioss.test.generator.Generators;
import de.cuioss.test.generator.TypedGenerator;

import java.util.Arrays;
import java.util.Objects;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Generator for URL paths that carry a percent-encoded path separator - {@code %2F} or
 * {@code %5C} - inside one segment, and nothing else that a validator could object to.
 *
 * <p>Under RFC 3986 Section 2.2 a reserved character and its percent-encoded form are not
 * equivalent: {@code /product/ABC%2F123} has two segments, the second being the identifier
 * {@code ABC/123}. A component that decodes the whole path hands on
 * {@code /product/ABC/123}, which has three. A proxy that routed or authorized on the wire
 * form and an application that works on the decoded form then disagree about what was
 * requested. The Jakarta Servlet 6.0 specification lists the encoded {@code /} among the
 * suspicious sequences a container rejects by default, together with the backslash in either
 * spelling.</p>
 *
 * <h3>Composed, not picked</h3>
 * <p>A payload has two independent coordinates, each reported by a fingerprint that reads the
 * payload itself and never consults a pipeline:</p>
 * <ul>
 *   <li>the {@link Placement} - where in its segment the encoded separator stands
 *       ({@link #placementOf(String)}),</li>
 *   <li>the {@link Separator} - which separator is encoded and in which hex-digit case
 *       ({@link #separatorOf(String)}).</li>
 * </ul>
 * <p>{@link #next()} draws both at random. {@link #generate(Placement, Separator)} fixes them,
 * so a test can cover every combination instead of sampling for it.</p>
 *
 * <h3>Nothing but the separator</h3>
 * <p>Every value starts with a slash, holds RFC 3986 path characters and well-formed escapes
 * only, and carries no dot at all, so no dot segment and no traversal rule can be the reason for
 * a verdict. Exactly one segment holds an encoded separator, in one spelling. Whether such a path
 * is rejected is a policy and therefore depends on the configuration; a traversal spelled with an
 * encoded separator is the subject of {@link DotDotSegmentGenerator}.</p>
 *
 * <h3>Usage</h3>
 * <pre>
 * EncodedPathSeparatorGenerator generator = new EncodedPathSeparatorGenerator();
 * String path = generator.generate(Placement.INSIDE_SEGMENT, Separator.ENCODED_SLASH_UPPER);
 * // for example /product/ABC%2F123
 * </pre>
 *
 * @see DotDotSegmentGenerator
 */
public class EncodedPathSeparatorGenerator implements TypedGenerator<String> {

    /** Where in its segment the encoded separator stands. */
    public enum Placement {

        /** Between two names: {@code /product/ABC%2F123}. */
        INSIDE_SEGMENT,

        /** At the start of the segment: {@code /files/%2Freport}. */
        SEGMENT_START,

        /** At the end of the segment: {@code /files/report%2F}. */
        SEGMENT_END,

        /** Twice in one segment: {@code /product/ABC%2F123%2FXL}. */
        REPEATED
    }

    /** Which separator is encoded, and in which hex-digit case. */
    public enum Separator {

        /** {@code %2f}, an encoded slash. */
        ENCODED_SLASH_LOWER("%2f", '/'),

        /** {@code %2F}, an encoded slash. */
        ENCODED_SLASH_UPPER("%2F", '/'),

        /** {@code %5c}, an encoded backslash. */
        ENCODED_BACKSLASH_LOWER("%5c", '\\'),

        /** {@code %5C}, an encoded backslash. */
        ENCODED_BACKSLASH_UPPER("%5C", '\\');

        private final String spelling;
        private final char raw;

        Separator(String spelling, char raw) {
            this.spelling = spelling;
            this.raw = raw;
        }

        /**
         * @return the spelling of the separator, as it appears in a generated payload
         */
        public String spelling() {
            return spelling;
        }

        /**
         * @return the character the spelling decodes to
         */
        public char raw() {
            return raw;
        }
    }

    private static final String[] PREFIXES = {"/files", "/product", "/api/v1/items", "/shop/items", "/docs"};
    private static final String[] NAMES = {"ABC", "123", "XL", "report", "a", "b", "invoice", "2024"};
    private static final String[] SUFFIXES = {"", "", "/details", "/view"};

    /** Every spelling of {@link Separator}, so a constant added there is recognized here. */
    private static final Pattern ANY_ENCODED_SEPARATOR = Pattern.compile(Arrays.stream(Separator.values())
            .map(separator -> Pattern.quote(separator.spelling()))
            .collect(Collectors.joining("|")));

    @Override
    public String next() {
        return generate(pick(Placement.values()), pick(Separator.values()));
    }

    /**
     * Generates a path with exactly the given coordinates; the prefix, the names around the
     * separator and the trailing segment are drawn at random.
     *
     * @param placement where in its segment the encoded separator stands, must not be null
     * @param separator the spelling of every encoded separator of the path, must not be null
     * @return a URL path that starts with a slash
     */
    public String generate(Placement placement, Separator separator) {
        Objects.requireNonNull(placement, "placement");
        Objects.requireNonNull(separator, "separator");
        String sep = separator.spelling();
        String segment = switch (placement) {
            case INSIDE_SEGMENT -> pick(NAMES) + sep + pick(NAMES);
            case SEGMENT_START -> sep + pick(NAMES);
            case SEGMENT_END -> pick(NAMES) + sep;
            case REPEATED -> pick(NAMES) + sep + pick(NAMES) + sep + pick(NAMES);
        };
        return pick(PREFIXES) + "/" + segment + pick(SUFFIXES);
    }

    /**
     * Reports where in its segment the encoded separator of a payload stands.
     *
     * @param payload a value produced by this generator, must not be null
     * @return the placement of {@code payload}
     * @throws IllegalArgumentException if {@code payload} does not hold an encoded separator in
     *         exactly one segment
     */
    public static Placement placementOf(String payload) {
        String segment = segmentWithSeparator(payload);
        long occurrences = ANY_ENCODED_SEPARATOR.matcher(segment).results().count();
        if (occurrences > 1) {
            return Placement.REPEATED;
        }
        var matcher = ANY_ENCODED_SEPARATOR.matcher(segment);
        if (matcher.lookingAt()) {
            return Placement.SEGMENT_START;
        }
        return matcher.find() && matcher.end() == segment.length() ? Placement.SEGMENT_END : Placement.INSIDE_SEGMENT;
    }

    /**
     * Reports which separator a payload encodes and in which hex-digit case.
     *
     * @param payload a value produced by this generator, must not be null
     * @return the separator spelling of {@code payload}
     * @throws IllegalArgumentException if {@code payload} holds no encoded separator, holds one in
     *         more than one segment, or mixes spellings
     */
    public static Separator separatorOf(String payload) {
        String segment = segmentWithSeparator(payload);
        Separator found = null;
        var matcher = ANY_ENCODED_SEPARATOR.matcher(segment);
        while (matcher.find()) {
            Separator current = bySpelling(matcher.group(), payload);
            if (found != null && found != current) {
                throw new IllegalArgumentException("Not a payload of this generator, mixed separator spellings: " + payload);
            }
            found = current;
        }
        return Objects.requireNonNull(found, "segmentWithSeparator returned a segment without a separator");
    }

    private static Separator bySpelling(String spelling, String payload) {
        for (Separator separator : Separator.values()) {
            if (separator.spelling().equals(spelling)) {
                return separator;
            }
        }
        throw new IllegalArgumentException("Not a payload of this generator, unknown separator spelling: " + payload);
    }

    private static String segmentWithSeparator(String payload) {
        Objects.requireNonNull(payload, "payload");
        String found = null;
        for (String segment : payload.split("/", -1)) {
            if (ANY_ENCODED_SEPARATOR.matcher(segment).find()) {
                if (found != null) {
                    throw new IllegalArgumentException(
                            "Not a payload of this generator, encoded separator in more than one segment: " + payload);
                }
                found = segment;
            }
        }
        if (found == null) {
            throw new IllegalArgumentException("Not a payload of this generator, no encoded separator: " + payload);
        }
        return found;
    }

    private <T> T pick(T[] choices) {
        return choices[randomSelection(choices.length)];
    }

    /**
     * Selects a random index in the range {@code [0, max)} using the cui-test-generator
     * infrastructure, so the selection is governed by the framework seed.
     *
     * @param max exclusive upper bound (number of choices), must be positive
     * @return a pseudo-random index in {@code [0, max)}
     */
    private int randomSelection(int max) {
        return Generators.integers(0, max - 1).next();
    }

    @Override
    public Class<String> getType() {
        return String.class;
    }
}
