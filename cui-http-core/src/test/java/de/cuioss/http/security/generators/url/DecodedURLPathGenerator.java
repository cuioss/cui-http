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
package de.cuioss.http.security.generators.url;

import de.cuioss.test.generator.Generators;
import de.cuioss.test.generator.TypedGenerator;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Objects;
import java.util.StringJoiner;

/**
 * Generator for legitimate URL paths in their <em>decoded</em> form: the text a framework hands
 * to an application once it has percent-decoded the request path.
 *
 * <p>Each value holds at least one character that an RFC 3986 path segment does not admit
 * unescaped, so the decoded form and the wire form of the path differ: a space, a non-ASCII
 * letter, a literal percent sign, a pipe. Those are the paths a reverse proxy gets wrong when it
 * forwards the decoded form, or validates it as if it were still encoded. A literal {@code +} is
 * the control: it is an ordinary path character and stands for itself in both forms.</p>
 *
 * <h3>Composed, not picked</h3>
 * <p>The one coordinate of a value is its {@link Feature}, reported by {@link #featureOf(String)}
 * from the value itself. {@link #next()} draws it at random, {@link #generate(Feature)} fixes
 * it.</p>
 *
 * <h3>Legitimate under every preset</h3>
 * <p>A value starts with a slash and holds no {@code .}, no {@code ;}, no control character, no
 * combining mark and no {@code %} that is followed by two hex digits, so no traversal rule, no
 * path-parameter policy, no character rule and no double-encoding rule applies to it. Its
 * non-ASCII letters are precomposed, so Unicode normalisation leaves it unchanged.</p>
 *
 * <h3>Both forms</h3>
 * <p>{@link #wireFormOf(String)} writes a wire form of a value with {@link URLEncoder}, segment by
 * segment. It is deliberately not the canonical wire form: {@code URLEncoder} also escapes
 * characters a path segment admits, such as {@code +} and {@code ~}. A validator that returns
 * the canonical wire form therefore has something to canonicalise.</p>
 *
 * <h3>Usage</h3>
 * <pre>
 * DecodedURLPathGenerator generator = new DecodedURLPathGenerator();
 * String decoded = generator.generate(Feature.PERCENT);   // for example "/files/100% wool/list"
 * String wire = DecodedURLPathGenerator.wireFormOf(decoded); // "/files/100%25%20wool/list"
 * </pre>
 *
 * @since 3.4
 */
public class DecodedURLPathGenerator implements TypedGenerator<String> {

    /** The character class that makes the decoded form differ from the wire form. */
    public enum Feature {

        /** An ASCII space. */
        SPACE("annual report", "my documents", "a b"),

        /** A precomposed non-ASCII letter. */
        UMLAUT("J\u00FCrgen", "\u00DCbersicht", "caf\u00E9", "stra\u00DFe"),

        /** A literal percent sign that does not start an escape. */
        PERCENT("100% wool", "rate%", "50%_off"),

        /** A pipe. */
        PIPE("a|b", "left|right", "x|y|z"),

        /** A literal plus sign next to a space: the plus stands for itself in a path. */
        PLUS("1+1 sum", "c++ notes", "a+b c");

        private final String[] segments;

        Feature(String... segments) {
            this.segments = segments;
        }
    }

    private static final String[] PREFIXES = {"/files", "/api/v1/items", "/shop", "/docs/archive"};
    private static final String[] SUFFIXES = {"", "/list", "/details"};

    @Override
    public String next() {
        return generate(pick(Feature.values()));
    }

    /**
     * Builds a decoded path with the given feature.
     *
     * @param feature the character class the path must hold
     * @return a legitimate decoded path
     */
    public String generate(Feature feature) {
        Objects.requireNonNull(feature, "feature");
        return pick(PREFIXES) + "/" + pick(feature.segments) + pick(SUFFIXES);
    }

    /**
     * Reads the feature of a value of this generator.
     *
     * @param decodedPath a value this generator emitted
     * @return the feature the value was built with
     * @throws IllegalArgumentException if the value holds none of the features
     */
    public static Feature featureOf(String decodedPath) {
        Objects.requireNonNull(decodedPath, "decodedPath");
        if (decodedPath.indexOf('+') >= 0) {
            return Feature.PLUS;
        }
        if (decodedPath.indexOf('%') >= 0) {
            return Feature.PERCENT;
        }
        if (decodedPath.indexOf('|') >= 0) {
            return Feature.PIPE;
        }
        if (decodedPath.chars().anyMatch(character -> character > 0x7F)) {
            return Feature.UMLAUT;
        }
        if (decodedPath.indexOf(' ') >= 0) {
            return Feature.SPACE;
        }
        throw new IllegalArgumentException("Not a value of this generator, no feature: " + decodedPath);
    }

    /**
     * Writes a wire form of a decoded path: every segment percent-encoded as UTF-8, the slashes
     * kept. Decoding the result once yields the input.
     *
     * @param decodedPath the decoded path
     * @return a wire form of the path, not necessarily the canonical one
     */
    public static String wireFormOf(String decodedPath) {
        Objects.requireNonNull(decodedPath, "decodedPath");
        StringJoiner wire = new StringJoiner("/");
        for (String segment : decodedPath.split("/", -1)) {
            // URLEncoder writes form encoding, in which a space is '+'. In a path a '+' is a plus
            // sign, so the space has to be written as its escape.
            wire.add(URLEncoder.encode(segment, StandardCharsets.UTF_8).replace("+", "%20"));
        }
        return wire.toString();
    }

    private <T> T pick(T[] choices) {
        return choices[Generators.integers(0, choices.length - 1).next()];
    }

    @Override
    public Class<String> getType() {
        return String.class;
    }
}
