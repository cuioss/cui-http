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

import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * Generator for <em>mutated</em> line breaks: spellings that are not the plain percent-encoded
 * {@code CR LF} but that some decoder, normalizer or truncating consumer still turns into a line
 * terminator.
 *
 * <p>The PortSwigger research "CRLF-Powered Desync Attacks" names mutated CRLF sequences and
 * Unicode normalization as further research without giving byte sequences. The mutations here are
 * the established ones for that axis; they go beyond the article.</p>
 *
 * <h3>Shape</h3>
 * <p>Every value is a benign prefix, one mutated line break and an injected header whose space is
 * percent-encoded. The wire form holds only unreserved characters, {@code /}, {@code :},
 * {@code =} and well-formed percent-escapes, so it is admitted by the wire-form character rules
 * of both surfaces and the verdict is reached where the mutation is actually judged.</p>
 * <ul>
 *   <li>The no-argument constructor emits URL-path shaped values (leading {@code /}) - validate
 *       with {@code URLPathValidationPipeline}.</li>
 *   <li>{@link ForParameterValue} emits parameter-value shaped values - validate with
 *       {@code URLParameterValidationPipeline}.</li>
 * </ul>
 *
 * <p>The mutations do not share one verdict - a double-encoded line break is rejected as double
 * encoding, a truncation look-alike is legitimate international text and is accepted - so a
 * consumer selects by {@link #mutationOf(String)} or asks for one mutation with
 * {@link #generate(Mutation)}, or for one exact spelling of it with
 * {@link #generate(Mutation, String)}.</p>
 *
 * @see <a href="https://portswigger.net/research/crlf-powered-desync-attacks">CRLF-Powered Desync Attacks</a>
 * @since 1.0
 */
public class LineBreakMutationGenerator implements TypedGenerator<String> {

    /** One way of spelling a line break other than the plain percent-encoded {@code CR LF}. */
    public enum Mutation {

        /** A second encoding layer in its literal spelling: {@code %250d%250a}. */
        DOUBLE_ENCODED("%250d%250a", "%250a", "%250d"),

        /** A second encoding layer with every character of the inner escape encoded again. */
        NESTED_DOUBLE_ENCODED("%25%30%64%25%30%61", "%25%30%61"),

        /** The overlong two-byte UTF-8 form of {@code CR} and {@code LF}. */
        OVERLONG_UTF8("%c0%8d%c0%8a", "%c0%8a"),

        /** NEXT LINE, U+0085, a C1 control several parsers treat as a line terminator. */
        NEXT_LINE("%c2%85"),

        /** LINE SEPARATOR U+2028 and PARAGRAPH SEPARATOR U+2029. */
        LINE_SEPARATOR("%e2%80%a8", "%e2%80%a9"),

        /**
         * Code points whose low byte is {@code CR} or {@code LF}: U+010D U+010A and U+560D U+560A.
         * They become a line break only in a consumer that truncates a code point to one byte.
         */
        TRUNCATION_LOOKALIKE("%c4%8d%c4%8a", "%e5%98%8d%e5%98%8a");

        private final String[] spellings;

        Mutation(String... spellings) {
            this.spellings = spellings;
        }

        /**
         * The spellings of this mutation, in lower-case hex digits. A generated value carries one of
         * them, in lower or upper case.
         *
         * @return the spellings, never empty
         */
        public List<String> spellings() {
            return List.of(spellings);
        }
    }

    /** The generator for parameter-value shaped values. */
    public static final class ForParameterValue extends LineBreakMutationGenerator {

        /** Creates a generator that emits parameter-value shaped values. */
        public ForParameterValue() {
            super(new String[]{"abc", "search", "en-US"});
        }
    }

    private static final String[] PATH_PREFIXES = {"/a", "/api/v1/items", "/search"};
    private static final String[] INJECTED_HEADERS = {
            "X-Injected:%201", "Set-Cookie:%20a=b", "Transfer-Encoding:%20chunked", "Host:%20x"};

    private final String[] prefixes;

    /** Creates a generator that emits URL-path shaped values. */
    public LineBreakMutationGenerator() {
        this(PATH_PREFIXES);
    }

    private LineBreakMutationGenerator(String[] prefixes) {
        this.prefixes = prefixes;
    }

    @Override
    public String next() {
        return generate(pick(Mutation.values()));
    }

    /**
     * Generates a value carrying exactly the given mutation; prefix, spelling, hex-digit case and
     * injected header are drawn at random.
     *
     * @param mutation the mutation the value carries, must not be null
     * @return a value shaped for the surface of this instance
     */
    public String generate(Mutation mutation) {
        Objects.requireNonNull(mutation, "mutation");
        String spelling = pick(mutation.spellings);
        return generate(mutation, randomSelection(2) == 0 ? spelling : spelling.toUpperCase(Locale.ROOT));
    }

    /**
     * Generates a value carrying exactly the given spelling of the given mutation; only prefix and
     * injected header are drawn at random. A test that must cover every spelling iterates over
     * {@link Mutation#spellings()} and calls this method, instead of sampling for them.
     *
     * @param mutation the mutation the value carries, must not be null
     * @param spelling one of {@link Mutation#spellings()} of {@code mutation}, in lower or upper
     *        case; it is written into the value as given
     * @return a value shaped for the surface of this instance
     * @throws IllegalArgumentException if {@code spelling} is not a spelling of {@code mutation}
     */
    public String generate(Mutation mutation, String spelling) {
        Objects.requireNonNull(mutation, "mutation");
        Objects.requireNonNull(spelling, "spelling");
        if (!mutation.spellings().contains(spelling.toLowerCase(Locale.ROOT))) {
            throw new IllegalArgumentException("Not a spelling of " + mutation + ": " + spelling);
        }
        return pick(prefixes) + spelling + pick(INJECTED_HEADERS);
    }

    /**
     * Reports the mutation a value carries, read from the value itself.
     *
     * @param value a value produced by this generator, must not be null
     * @return the mutation of {@code value}
     * @throws IllegalArgumentException if {@code value} carries no mutation this generator emits
     */
    public static Mutation mutationOf(String value) {
        String lowerCased = value.toLowerCase(Locale.ROOT);
        for (Mutation mutation : Mutation.values()) {
            for (String spelling : mutation.spellings) {
                if (lowerCased.contains(spelling)) {
                    return mutation;
                }
            }
        }
        throw new IllegalArgumentException("Not a value of this generator, no known mutation: " + value);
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
