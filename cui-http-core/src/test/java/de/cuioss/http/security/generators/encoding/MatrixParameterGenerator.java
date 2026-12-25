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

import java.util.Objects;

/**
 * Generator for URL paths that carry a path parameter (matrix parameter) - a {@code ;} in one
 * segment, written literally or percent-encoded - and nothing else that a validator could object
 * to.
 *
 * <p>RFC 3986 Section 3.3 lets a segment carry parameters behind a {@code ;}. A Servlet-style
 * container strips everything from the {@code ;} to the end of the segment before it matches the
 * path, so {@code /api;x=1/admin} is {@code /api/admin} to it and {@code /public/..;/admin} is
 * {@code /public/../admin}. A proxy that matched the path as written chose another route than the
 * one the back-end serves.</p>
 *
 * <h3>Composed, not picked</h3>
 * <p>A payload has two independent coordinates, each reported by a fingerprint that reads the
 * payload itself and never consults a pipeline:</p>
 * <ul>
 *   <li>the {@link Shape} - what the path parameter is attached to and what it holds
 *       ({@link #shapeOf(String)}),</li>
 *   <li>the {@link Spelling} - how the {@code ;} is written ({@link #spellingOf(String)}).</li>
 * </ul>
 * <p>{@link #next()} draws both at random. {@link #generate(Shape, Spelling)} fixes them, so a
 * test can cover every combination instead of sampling for it.</p>
 *
 * <h3>Nothing but the path parameter</h3>
 * <p>Every value starts with a slash, holds RFC 3986 path characters and well-formed escapes
 * only, and carries exactly one path parameter in one spelling. Only {@link Shape#DOT_DOT_SEGMENT}
 * holds a dot. Whether a path of the three other shapes is rejected is a policy and depends on
 * the configuration; a {@code DOT_DOT_SEGMENT} path is rejected by every configuration.</p>
 *
 * <h3>Usage</h3>
 * <pre>
 * MatrixParameterGenerator generator = new MatrixParameterGenerator();
 * String path = generator.generate(Shape.NAMED_PARAMETER, Spelling.ENCODED_UPPER);
 * // for example "/api%3Bx=1/orders"
 * </pre>
 *
 * @since 3.4
 */
public class MatrixParameterGenerator implements TypedGenerator<String> {

    /** What the path parameter is attached to and what it holds. */
    public enum Shape {

        /** A name and a value on an ordinary segment: {@code /api;x=1/orders}. */
        NAMED_PARAMETER,

        /** The session id a Servlet container writes into a URL: {@code /shop;jsessionid=1A2B/cart}. */
        SESSION_ID,

        /** A separator with nothing behind it: {@code /api;/orders}. */
        EMPTY_PARAMETER,

        /**
         * The parameter on a {@code ..} segment: {@code /public/..;/orders}. A container that
         * strips the parameter resolves the segment as {@code ..}.
         */
        DOT_DOT_SEGMENT
    }

    /** How the {@code ;} is written. */
    public enum Spelling {

        /** The character itself. */
        LITERAL(";"),

        /** The escape with an upper-case hex digit. */
        ENCODED_UPPER("%3B"),

        /** The escape with a lower-case hex digit. */
        ENCODED_LOWER("%3b");

        private final String text;

        Spelling(String text) {
            this.text = text;
        }

        /**
         * @return the spelling as it stands in a payload
         */
        public String text() {
            return text;
        }
    }

    private static final String SESSION_KEY = "jsessionid=";
    private static final String DOT_DOT = "..";

    private static final String[] PREFIXES = {"/api", "/public", "/shop/items", "/files/docs", "/v1"};
    private static final String[] TARGETS = {"orders", "cart", "internal/reports", "admin", "users/42"};
    private static final String[] KEYS = {"x", "color", "v", "lang"};
    private static final String[] VALUES = {"1", "red", "2", "de"};
    private static final String[] SESSION_IDS = {"1A2B3C", "0F9E8D7C", "ABCDEF01"};

    @Override
    public String next() {
        return generate(pick(Shape.values()), pick(Spelling.values()));
    }

    /**
     * Builds a path with the given coordinates.
     *
     * @param shape what the path parameter is attached to and what it holds
     * @param spelling how the {@code ;} is written
     * @return a path that carries exactly one path parameter
     */
    public String generate(Shape shape, Spelling spelling) {
        Objects.requireNonNull(shape, "shape");
        Objects.requireNonNull(spelling, "spelling");
        String separator = spelling.text();
        String segment = switch (shape) {
            case NAMED_PARAMETER -> separator + pick(KEYS) + "=" + pick(VALUES);
            case SESSION_ID -> separator + SESSION_KEY + pick(SESSION_IDS);
            case EMPTY_PARAMETER -> separator;
            case DOT_DOT_SEGMENT -> "/" + DOT_DOT + separator;
        };
        return pick(PREFIXES) + segment + "/" + pick(TARGETS);
    }

    /**
     * Reads the shape of a payload of this generator.
     *
     * @param payload a value this generator emitted
     * @return the shape the payload was built with
     * @throws IllegalArgumentException if the payload carries no path parameter
     */
    public static Shape shapeOf(String payload) {
        String segment = segmentWithParameter(payload);
        String separator = spellingOf(payload).text();
        String name = segment.substring(0, segment.indexOf(separator));
        String parameter = segment.substring(segment.indexOf(separator) + separator.length());
        if (DOT_DOT.equals(name)) {
            return Shape.DOT_DOT_SEGMENT;
        }
        if (parameter.isEmpty()) {
            return Shape.EMPTY_PARAMETER;
        }
        return parameter.startsWith(SESSION_KEY) ? Shape.SESSION_ID : Shape.NAMED_PARAMETER;
    }

    /**
     * Reads the spelling of the {@code ;} in a payload of this generator.
     *
     * @param payload a value this generator emitted
     * @return the spelling the payload was built with
     * @throws IllegalArgumentException if the payload carries no path parameter
     */
    public static Spelling spellingOf(String payload) {
        String segment = segmentWithParameter(payload);
        for (Spelling spelling : Spelling.values()) {
            if (segment.contains(spelling.text())) {
                return spelling;
            }
        }
        throw new IllegalStateException("segmentWithParameter returned a segment without a separator");
    }

    private static String segmentWithParameter(String payload) {
        Objects.requireNonNull(payload, "payload");
        String found = null;
        for (String segment : payload.split("/", -1)) {
            if (carriesSeparator(segment)) {
                if (found != null) {
                    throw new IllegalArgumentException(
                            "Not a payload of this generator, path parameter in more than one segment: " + payload);
                }
                found = segment;
            }
        }
        if (found == null) {
            throw new IllegalArgumentException("Not a payload of this generator, no path parameter: " + payload);
        }
        return found;
    }

    private static boolean carriesSeparator(String segment) {
        for (Spelling spelling : Spelling.values()) {
            if (segment.contains(spelling.text())) {
                return true;
            }
        }
        return false;
    }

    private <T> T pick(T[] choices) {
        return choices[Generators.integers(0, choices.length - 1).next()];
    }

    @Override
    public Class<String> getType() {
        return String.class;
    }
}
