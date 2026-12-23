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
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Generator for values that carry a complete {@code ..} path segment: the traversal primitive a
 * router or a decoding pipeline hands to the code that builds a request URL or a file path from
 * it.
 *
 * <p>The attack class is described in the research "The Dot-Dot-Slash That Frameworks Hand You:
 * CSPT Across Every Major Frontend Framework" (Jonathan Dunn, 2026). A value such as
 * {@code ..%2F..%2Fadmin} arrives in one path segment or one query parameter, is decoded into
 * {@code ../../admin}, and is interpolated into {@code /api/users/${userId}/profile}; whoever
 * resolves that URL - the browser for a client-side fetch, a back-end for a server-side one -
 * leaves the directory the template named.</p>
 *
 * <h3>Composed, not picked</h3>
 * <p>A payload has three independent coordinates, each reported by a fingerprint that reads the
 * payload itself and never consults a pipeline:</p>
 * <ul>
 *   <li>the {@link Shape} - what bounds the {@code ..} segment ({@link #shapeOf(String)}),</li>
 *   <li>the {@link DotSpelling} - how the two dots are spelled
 *       ({@link #dotSpellingOf(String)}),</li>
 *   <li>the {@link Separator} - how the separator next to the segment is spelled
 *       ({@link #separatorOf(String)}).</li>
 * </ul>
 * <p>{@link #next()} draws all three at random. {@link #generate(Shape, DotSpelling, Separator)}
 * fixes them, so a test can cover every combination instead of sampling for it.</p>
 *
 * <h3>What the article lists and what goes beyond it</h3>
 * <p>{@link Shape#INTERIOR} is the article's payload: the segment is followed by a separator and
 * a target. {@link Shape#TERMINAL} and {@link Shape#PATH_PARAMETER} go beyond it. They are the
 * same segment under RFC 3986 Section 5.2.4, which resolves {@code /..} at the end of a path
 * exactly like {@code /../}, and under a Servlet container, which strips a {@code ;} path
 * parameter before it resolves the path.</p>
 *
 * <h3>Component-shaped output, one surface per instance</h3>
 * <p>Every value is the content of exactly one HTTP component, chosen by the {@link Surface} the
 * instance was created for. Its wire form holds only characters the surface admits and
 * well-formed percent-escapes. {@link #decode(String)} yields the form a router or a decoding
 * pipeline hands on.</p>
 * <ul>
 *   <li>{@link Surface#URL_PATH} (the no-argument constructor) - validate with
 *       {@code URLPathValidationPipeline}.</li>
 *   <li>{@link Surface#PARAMETER_VALUE} ({@link ForParameterValue}) - validate with
 *       {@code URLParameterValidationPipeline}.</li>
 * </ul>
 *
 * <h3>Security Standards</h3>
 * <ul>
 *   <li>CWE-22: Improper Limitation of a Pathname to a Restricted Directory</li>
 *   <li>CWE-23: Relative Path Traversal</li>
 *   <li>CWE-918: Server-Side Request Forgery, for the server-side sink</li>
 * </ul>
 *
 * @see <a href="https://lab.ctbb.show/research/the-dot-dot-slash-that-frameworks-hand-you">The
 *      Dot-Dot-Slash That Frameworks Hand You</a>
 * @since 1.0
 */
public class DotDotSegmentGenerator implements TypedGenerator<String> {

    /** What bounds the {@code ..} segment of a payload. */
    public enum Shape {

        /**
         * One to three {@code ..} segments, each followed by a separator, and then a target:
         * {@code ../../admin}.
         */
        INTERIOR,

        /**
         * A single {@code ..} segment that ends the value, with a separator in front of it:
         * {@code widgets/..}.
         */
        TERMINAL,

        /**
         * One or two {@code ..} segments that carry a {@code ;} path parameter, which a Servlet
         * container strips before it resolves the path: {@code ..;/..;/admin}.
         */
        PATH_PARAMETER
    }

    /** How the two dots of a {@code ..} segment are spelled in the wire form. */
    public enum DotSpelling {

        /** {@code ..}. */
        LITERAL(".."),

        /** {@code %2e%2e}. */
        ENCODED_LOWER("%2e%2e"),

        /** {@code %2E%2E}. */
        ENCODED_UPPER("%2E%2E"),

        /** {@code %2e.}. */
        FIRST_ENCODED("%2e."),

        /** {@code .%2e}. */
        SECOND_ENCODED(".%2e");

        private final String spelling;

        DotSpelling(String spelling) {
            this.spelling = spelling;
        }

        /**
         * @return the spelling of the two dots, as it appears in a generated payload
         */
        public String spelling() {
            return spelling;
        }
    }

    /**
     * How a separator inside the injected block is spelled in the wire form.
     *
     * <p>A raw backslash is left out: neither surface admits it on the wire, so a value carrying
     * one is rejected for the character before any traversal rule is asked.</p>
     */
    public enum Separator {

        /** {@code /}. */
        SLASH("/", '/'),

        /** {@code %2f}. */
        ENCODED_SLASH_LOWER("%2f", '/'),

        /** {@code %2F}. */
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

    /** The HTTP component a payload is shaped for. */
    public enum Surface {

        /** A URL path component; every value starts with a slash. */
        URL_PATH("/users", "/api/users/42", "/files/docs", "/product", "/shop/items"),

        /** A query parameter value; the empty prefix yields a value that starts with the block. */
        PARAMETER_VALUE("", "", "x", "widget", "stats");

        private final String[] prefixes;

        Surface(String... prefixes) {
            this.prefixes = prefixes;
        }
    }

    /** The generator for {@link Surface#PARAMETER_VALUE}. */
    public static final class ForParameterValue extends DotDotSegmentGenerator {

        /** Creates a generator that emits parameter-value shaped payloads. */
        public ForParameterValue() {
            super(Surface.PARAMETER_VALUE);
        }
    }

    private static final String[] TARGETS = {
            "admin", "api/admin", "attachments/malicious", "internal/credentials", "uploads/malicious", "secrets"};
    private static final String[] PATH_PARAMETERS = {"", "", "x=1", "jsessionid=1"};
    private static final String[] SEMICOLONS = {";", ";", "%3b", "%3B"};

    private static final String DOT = "(?:\\.|%2[eE])";

    /** Every spelling of {@link Separator}, so a constant added there is recognized here. */
    private static final String ANY_SEPARATOR = Arrays.stream(Separator.values())
            .map(separator -> Pattern.quote(separator.spelling()))
            .collect(Collectors.joining("|", "(?:", ")"));

    /** The first {@code ..} segment of a payload, with the separator in front of it, if any. */
    private static final Pattern FIRST_DOT_DOT = Pattern.compile("(" + ANY_SEPARATOR + ")?(" + DOT + "{2})");
    private static final Pattern LEADING_SEPARATOR = Pattern.compile("^" + ANY_SEPARATOR);
    private static final Pattern LEADING_SEMICOLON = Pattern.compile("^(?:;|%3[bB])");
    private static final Pattern FIRST_SEPARATOR = Pattern.compile(ANY_SEPARATOR);

    private final Surface surface;

    /** Creates a generator that emits URL-path shaped payloads. */
    public DotDotSegmentGenerator() {
        this(Surface.URL_PATH);
    }

    /**
     * Creates a generator for the given surface.
     *
     * @param surface the component every generated payload is shaped for, must not be null
     */
    public DotDotSegmentGenerator(Surface surface) {
        this.surface = Objects.requireNonNull(surface, "surface");
    }

    /**
     * Reports the component every value of this instance is shaped for.
     *
     * @return the target surface, never null
     */
    public Surface getSurface() {
        return surface;
    }

    @Override
    public String next() {
        return generate(pick(Shape.values()), pick(DotSpelling.values()), pick(Separator.values()));
    }

    /**
     * Generates a payload with exactly the given coordinates; the remaining details - prefix,
     * depth, path parameter and target - are drawn at random.
     *
     * @param shape what bounds the {@code ..} segment, must not be null
     * @param dotSpelling the spelling of every {@code ..} of the block, must not be null
     * @param separator the spelling of every separator of the block, must not be null
     * @return a payload shaped for {@link #getSurface()}
     */
    public String generate(Shape shape, DotSpelling dotSpelling, Separator separator) {
        Objects.requireNonNull(shape, "shape");
        Objects.requireNonNull(dotSpelling, "dotSpelling");
        Objects.requireNonNull(separator, "separator");
        String prefix = pick(surface.prefixes);
        String dots = dotSpelling.spelling();
        String sep = separator.spelling();
        StringBuilder value = new StringBuilder(prefix);
        switch (shape) {
            case INTERIOR -> {
                if (!prefix.isEmpty()) {
                    value.append(sep);
                }
                int depth = number(1, 3);
                for (int level = 0; level < depth; level++) {
                    value.append(dots).append(sep);
                }
                value.append(target(sep));
            }
            case TERMINAL -> value.append(sep).append(dots);
            case PATH_PARAMETER -> {
                if (!prefix.isEmpty()) {
                    value.append(sep);
                }
                int depth = number(1, 2);
                for (int level = 0; level < depth; level++) {
                    value.append(dots).append(pick(SEMICOLONS)).append(pick(PATH_PARAMETERS)).append(sep);
                }
                value.append(target(sep));
            }
        }
        return value.toString();
    }

    private String target(String separator) {
        return pick(TARGETS).replace("/", separator);
    }

    /**
     * Reports what bounds the first {@code ..} segment of a payload: nothing behind it, a path
     * parameter, or a separator.
     *
     * @param payload a value produced by this generator, must not be null
     * @return the shape of {@code payload}
     * @throws IllegalArgumentException if {@code payload} carries no {@code ..} this generator emits
     */
    public static Shape shapeOf(String payload) {
        String behind = behindFirstDotDot(payload);
        if (behind.isEmpty()) {
            return Shape.TERMINAL;
        }
        return LEADING_SEMICOLON.matcher(behind).find() ? Shape.PATH_PARAMETER : Shape.INTERIOR;
    }

    /**
     * Reports how the dots of a payload are spelled, read from its first {@code ..} segment.
     *
     * @param payload a value produced by this generator, must not be null
     * @return the dot spelling of {@code payload}
     * @throws IllegalArgumentException if {@code payload} carries no {@code ..} this generator emits
     */
    public static DotSpelling dotSpellingOf(String payload) {
        String dots = firstDotDot(payload).group(2);
        for (DotSpelling dotSpelling : DotSpelling.values()) {
            if (dotSpelling.spelling().equals(dots)) {
                return dotSpelling;
            }
        }
        throw new IllegalArgumentException("Not a payload of this generator, unknown dot spelling: " + payload);
    }

    /**
     * Reports how the separator next to the first {@code ..} segment is spelled: the one behind the
     * segment or behind its path parameter, and for a terminal segment the one in front of it.
     *
     * @param payload a value produced by this generator, must not be null
     * @return the separator spelling of {@code payload}
     * @throws IllegalArgumentException if {@code payload} carries no {@code ..} this generator
     *         emits, or no separator next to it
     */
    public static Separator separatorOf(String payload) {
        Matcher firstDotDot = firstDotDot(payload);
        String behind = payload.substring(firstDotDot.end());
        String spelling;
        if (behind.isEmpty()) {
            spelling = firstDotDot.group(1);
        } else {
            Matcher separator = (LEADING_SEMICOLON.matcher(behind).find() ? FIRST_SEPARATOR : LEADING_SEPARATOR)
                    .matcher(behind);
            spelling = separator.find() ? separator.group() : null;
        }
        for (Separator separator : Separator.values()) {
            if (separator.spelling().equals(spelling)) {
                return separator;
            }
        }
        throw new IllegalArgumentException("Not a payload of this generator, no separator at the segment: " + payload);
    }

    /**
     * Percent-decodes a payload once, the way a router or a decoding pipeline does, so the result
     * carries the raw dots and separators the wire form may hide.
     *
     * @param payload a value produced by this generator, must not be null
     * @return {@code payload} with every percent-escape replaced by the character it encodes
     * @throws IllegalArgumentException if {@code payload} holds a truncated or non-hexadecimal
     *         percent-escape, which no value of this generator does
     */
    public static String decode(String payload) {
        StringBuilder decoded = new StringBuilder(payload.length());
        int index = 0;
        while (index < payload.length()) {
            char character = payload.charAt(index);
            if (character == '%') {
                int high = index + 2 < payload.length() ? Character.digit(payload.charAt(index + 1), 16) : -1;
                int low = index + 2 < payload.length() ? Character.digit(payload.charAt(index + 2), 16) : -1;
                if (high < 0 || low < 0) {
                    throw new IllegalArgumentException(
                            "Not a value of this generator, malformed percent-escape at index " + index + ": " + payload);
                }
                decoded.append((char) (high * 16 + low));
                index += 3;
            } else {
                decoded.append(character);
                index++;
            }
        }
        return decoded.toString();
    }

    private static Matcher firstDotDot(String payload) {
        Matcher firstDotDot = FIRST_DOT_DOT.matcher(payload);
        if (!firstDotDot.find()) {
            throw new IllegalArgumentException("Not a payload of this generator, no dot-dot segment: " + payload);
        }
        return firstDotDot;
    }

    private static String behindFirstDotDot(String payload) {
        return payload.substring(firstDotDot(payload).end());
    }

    private int number(int low, int high) {
        return Generators.integers(low, high).next();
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
