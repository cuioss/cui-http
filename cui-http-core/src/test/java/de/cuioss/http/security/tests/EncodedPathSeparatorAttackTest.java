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
package de.cuioss.http.security.tests;

import de.cuioss.http.security.config.SecurityConfiguration;
import de.cuioss.http.security.core.HttpSecurityValidator;
import de.cuioss.http.security.core.UrlSecurityFailureType;
import de.cuioss.http.security.core.ValidationType;
import de.cuioss.http.security.exceptions.UrlSecurityException;
import de.cuioss.http.security.generators.encoding.EncodedPathSeparatorGenerator;
import de.cuioss.http.security.generators.encoding.EncodedPathSeparatorGenerator.Placement;
import de.cuioss.http.security.generators.encoding.EncodedPathSeparatorGenerator.Separator;
import de.cuioss.http.security.monitoring.SecurityEventCounter;
import de.cuioss.http.security.pipeline.PipelineFactory;
import de.cuioss.test.generator.junit.EnableGeneratorController;
import de.cuioss.test.generator.junit.GeneratorSeed;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Named;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The encoded-path-separator policy of ADR-0029, at the public seam of the URL-path pipeline.
 *
 * <p>A percent-encoded {@code /} or {@code \} in a URL path is data inside one segment under
 * RFC 3986 Section 2.2. The path pipeline returns the decoded path, so accepting the sequence
 * hands back a path with more segments than the request named. Whether that is acceptable is a
 * policy, bound to the preset:</p>
 * <ul>
 *   <li>{@code strict()}, {@code defaults()} and {@code paranoid()} reject the sequence with
 *       {@code ENCODED_PATH_SEPARATOR}, as the Jakarta Servlet 6.0 specification, Tomcat and
 *       Apache httpd do by default;</li>
 *   <li>{@code lenient()} accepts it and returns the path decoded, which was the behaviour of
 *       every preset before;</li>
 *   <li>{@code withEncodedPathSeparators(boolean)} and the builder derive the other answer on
 *       any base.</li>
 * </ul>
 * <p>The policy is about the separator alone. A traversal spelled with an encoded separator
 * keeps its own verdict under every configuration, and an encoded separator in a parameter name
 * or value is ordinary data.</p>
 *
 * @see EncodedPathSeparatorGenerator
 */
@EnableGeneratorController
@GeneratorSeed(4711L)
@DisplayName("Encoded path separator policy (ADR-0029)")
class EncodedPathSeparatorAttackTest {

    private static final int DRAWS_PER_COORDINATE = 4;

    /** The four presets, each with the answer ADR-0029 assigns to it. */
    enum Preset {
        STRICT(false), DEFAULT(false), PARANOID(false), LENIENT(true);

        private final boolean admitsEncodedSeparator;

        Preset(boolean admitsEncodedSeparator) {
            this.admitsEncodedSeparator = admitsEncodedSeparator;
        }

        SecurityConfiguration configuration() {
            return switch (this) {
                case STRICT -> SecurityConfiguration.strict();
                case DEFAULT -> SecurityConfiguration.defaults();
                case PARANOID -> SecurityConfiguration.paranoid();
                case LENIENT -> SecurityConfiguration.lenient();
            };
        }
    }

    /**
     * Paths with an encoded separator that other sources publish, each with the decoded path as
     * a literal: the examples of the Jakarta Servlet 6.0 specification (section 3.5.2), the
     * identifier form this library's own legitimate-pattern database holds, and the routes of
     * the client-side path traversal research.
     */
    private static final String[][] PUBLISHED_EXAMPLES = {
            {"/foo%2Fbar", "/foo/bar"},
            {"/path%2Finfo", "/path/info"},
            {"/foo%5Cbar", "/foo\\bar"},
            {"/product/ABC%2F123%2FXL", "/product/ABC/123/XL"},
            {"/encoding-test/hello%2Fworld", "/encoding-test/hello/world"},
            {"/files/thepath%2fbooya", "/files/thepath/booya"},
            {"/files/a%5cb", "/files/a\\b"}};

    private static HttpSecurityValidator pathPipeline(SecurityConfiguration configuration) {
        return PipelineFactory.createUrlPathPipeline(configuration, new SecurityEventCounter());
    }

    private static Stream<Arguments> coordinates(boolean admitting) {
        List<Arguments> coordinates = new ArrayList<>();
        for (Preset preset : Preset.values()) {
            if (preset.admitsEncodedSeparator == admitting) {
                for (Placement placement : Placement.values()) {
                    for (Separator separator : Separator.values()) {
                        coordinates.add(Arguments.of(preset, placement, separator));
                    }
                }
            }
        }
        return coordinates.stream();
    }

    private static Stream<Arguments> publishedExamples(boolean admitting) {
        List<Arguments> rows = new ArrayList<>();
        for (Preset preset : Preset.values()) {
            if (preset.admitsEncodedSeparator == admitting) {
                for (String[] example : PUBLISHED_EXAMPLES) {
                    rows.add(Arguments.of(preset, example[0], example[1]));
                }
            }
        }
        return rows.stream();
    }

    private static void assertRejectedAsEncodedSeparator(SecurityConfiguration configuration, String path) {
        HttpSecurityValidator pipeline = pathPipeline(configuration);
        UrlSecurityException exception = assertThrows(UrlSecurityException.class,
                () -> pipeline.validate(path),
                () -> "Expected a rejection for %s, but nothing was thrown".formatted(path));
        assertAll(path,
                () -> assertEquals(UrlSecurityFailureType.ENCODED_PATH_SEPARATOR, exception.getFailureType()),
                () -> assertEquals(ValidationType.URL_PATH, exception.getValidationType()),
                () -> assertEquals(path, exception.getOriginalInput()));
    }

    @Nested
    @DisplayName("strict, default and paranoid reject an encoded separator in a path")
    class RejectingPresets {

        static Stream<Arguments> coordinates() {
            return EncodedPathSeparatorAttackTest.coordinates(false);
        }

        static Stream<Arguments> publishedPaths() {
            return EncodedPathSeparatorAttackTest.publishedExamples(false)
                    .map(row -> Arguments.of(row.get()[0], row.get()[1]));
        }

        @ParameterizedTest(name = "{0} {1} {2}")
        @MethodSource("coordinates")
        @DisplayName("a generated path is rejected wherever the separator stands and however it is spelled")
        void rejectsGeneratedPath(Preset preset, Placement placement, Separator separator) {
            EncodedPathSeparatorGenerator generator = new EncodedPathSeparatorGenerator();
            for (int draw = 0; draw < DRAWS_PER_COORDINATE; draw++) {
                assertRejectedAsEncodedSeparator(preset.configuration(), generator.generate(placement, separator));
            }
        }

        @ParameterizedTest(name = "{0} {1}")
        @MethodSource("publishedPaths")
        @DisplayName("a published example is rejected")
        void rejectsPublishedExample(Preset preset, String path) {
            assertRejectedAsEncodedSeparator(preset.configuration(), path);
        }

        @Test
        @DisplayName("the rejection is counted under its own failure type")
        void countsTheRejection() {
            SecurityEventCounter counter = new SecurityEventCounter();
            HttpSecurityValidator pipeline = PipelineFactory.createUrlPathPipeline(
                    SecurityConfiguration.defaults(), counter);

            assertThrows(UrlSecurityException.class, () -> pipeline.validate("/product/ABC%2F123"));

            assertAll(
                    () -> assertEquals(1, counter.getCount(UrlSecurityFailureType.ENCODED_PATH_SEPARATOR)),
                    () -> assertEquals(1, counter.getTotalCount()));
        }
    }

    @Nested
    @DisplayName("lenient accepts an encoded separator and returns the path decoded")
    class AdmittingPreset {

        static Stream<Arguments> coordinates() {
            return EncodedPathSeparatorAttackTest.coordinates(true);
        }

        static Stream<Arguments> publishedExamples() {
            return EncodedPathSeparatorAttackTest.publishedExamples(true);
        }

        @ParameterizedTest(name = "{0} {1} {2}")
        @MethodSource("coordinates")
        @DisplayName("a generated path is accepted and decoded")
        void acceptsGeneratedPath(Preset preset, Placement placement, Separator separator) {
            EncodedPathSeparatorGenerator generator = new EncodedPathSeparatorGenerator();
            for (int draw = 0; draw < DRAWS_PER_COORDINATE; draw++) {
                String path = generator.generate(placement, separator);
                // The normalization stage drops an empty interior segment, so a decoded slash
                // next to a literal one does not leave a double slash behind.
                String expected = URLDecoder.decode(path, StandardCharsets.UTF_8).replaceAll("/{2,}", "/");

                assertEquals(Optional.of(expected), pathPipeline(preset.configuration()).validate(path), path);
            }
        }

        @ParameterizedTest(name = "{0} {1}")
        @MethodSource("publishedExamples")
        @DisplayName("a published example is accepted and decoded")
        void acceptsPublishedExample(Preset preset, String path, String decoded) {
            assertEquals(Optional.of(decoded), pathPipeline(preset.configuration()).validate(path));
        }
    }

    @Nested
    @DisplayName("the policy can be derived on any base configuration")
    class DerivedConfigurations {

        @ParameterizedTest
        @EnumSource(Preset.class)
        @DisplayName("withEncodedPathSeparators(true) admits the separator on every preset")
        void admitsWhenDerivedToAllow(Preset preset) {
            SecurityConfiguration admitting = preset.configuration().withEncodedPathSeparators(true);

            assertEquals(Optional.of("/product/ABC/123"), pathPipeline(admitting).validate("/product/ABC%2F123"));
        }

        @ParameterizedTest
        @EnumSource(Preset.class)
        @DisplayName("withEncodedPathSeparators(false) rejects the separator on every preset")
        void rejectsWhenDerivedToReject(Preset preset) {
            SecurityConfiguration rejecting = preset.configuration().withEncodedPathSeparators(false);

            assertRejectedAsEncodedSeparator(rejecting, "/product/ABC%2F123");
        }

        @Test
        @DisplayName("the builder rejects by default and admits on request")
        void followsTheBuilder() {
            SecurityConfiguration byDefault = SecurityConfiguration.builder().build();
            SecurityConfiguration admitting = SecurityConfiguration.builder().allowEncodedPathSeparators(true).build();

            assertRejectedAsEncodedSeparator(byDefault, "/product/ABC%2F123");
            assertEquals(Optional.of("/product/ABC/123"), pathPipeline(admitting).validate("/product/ABC%2F123"));
        }
    }

    @Nested
    @DisplayName("other rules keep their verdict under every configuration")
    class OtherRules {

        static Stream<Arguments> configurations() {
            List<Arguments> configurations = new ArrayList<>();
            for (Preset preset : Preset.values()) {
                configurations.add(Arguments.of(Named.of(preset + " as is", preset.configuration())));
                configurations.add(Arguments.of(Named.of(preset + " admitting",
                        preset.configuration().withEncodedPathSeparators(true))));
                configurations.add(Arguments.of(Named.of(preset + " rejecting",
                        preset.configuration().withEncodedPathSeparators(false))));
            }
            return configurations.stream();
        }

        @ParameterizedTest(name = "{0}")
        @MethodSource("configurations")
        @DisplayName("a traversal spelled with an encoded separator is reported as a traversal")
        void reportsTraversalAsTraversal(SecurityConfiguration configuration) {
            HttpSecurityValidator pipeline = pathPipeline(configuration);
            for (String path : List.of("/users/..%2Fadmin", "/files/..%2f..%2fadmin", "/users/..%5Cadmin",
                    "/files/docs%2F..", "/api/content/docs/..%2F..%2Finternal%2Fcredentials")) {
                UrlSecurityException exception = assertThrows(UrlSecurityException.class,
                        () -> pipeline.validate(path), path);
                assertEquals(UrlSecurityFailureType.PATH_TRAVERSAL_DETECTED, exception.getFailureType(), path);
            }
        }

        @ParameterizedTest(name = "{0}")
        @MethodSource("configurations")
        @DisplayName("a double-encoded separator is reported as double encoding")
        void reportsDoubleEncodingAsDoubleEncoding(SecurityConfiguration configuration) {
            HttpSecurityValidator pipeline = pathPipeline(configuration);
            // The last two carry a single-encoded separator next to a second layer that only the
            // checks on the decoded and on the normalized output can see.
            for (String path : List.of("/encoding-test/hello%252Fworld", "/files/a%255Cb",
                    "/files/a%2Fb%25%32%66", "/files/a%2Fb%25%EF%BC%92%EF%BC%A6")) {
                UrlSecurityException exception = assertThrows(UrlSecurityException.class,
                        () -> pipeline.validate(path), path);
                assertEquals(UrlSecurityFailureType.DOUBLE_ENCODING, exception.getFailureType(), path);
            }
        }

        @ParameterizedTest(name = "{0}")
        @MethodSource("configurations")
        @DisplayName("a path without an encoded separator is not affected")
        void leavesOtherPathsAlone(SecurityConfiguration configuration) {
            HttpSecurityValidator pipeline = pathPipeline(configuration);

            assertAll(
                    () -> assertEquals(Optional.of("/product/ABC/123"), pipeline.validate("/product/ABC/123")),
                    () -> assertEquals(Optional.of("/files/a b"), pipeline.validate("/files/a%20b")),
                    () -> assertEquals(Optional.of("/files/report-2F"), pipeline.validate("/files/report-2F")));
        }
    }

    @Nested
    @DisplayName("an encoded separator in a parameter is ordinary data")
    class OtherComponents {

        @ParameterizedTest
        @EnumSource(Preset.class)
        @DisplayName("a parameter value is accepted and decoded under every preset")
        void acceptsParameterValue(Preset preset) {
            HttpSecurityValidator pipeline = PipelineFactory.createUrlParameterPipeline(preset.configuration(),
                    new SecurityEventCounter());

            assertAll(
                    () -> assertEquals(Optional.of("a/b"), pipeline.validate("a%2Fb")),
                    () -> assertEquals(Optional.of("https://example.com/cb"),
                            pipeline.validate("https%3A%2F%2Fexample.com%2Fcb")),
                    () -> assertEquals(Optional.of("a\\b"), pipeline.validate("a%5Cb")));
        }

        @ParameterizedTest
        @EnumSource(Preset.class)
        @DisplayName("a parameter name is accepted and decoded under every preset")
        void acceptsParameterName(Preset preset) {
            HttpSecurityValidator pipeline = PipelineFactory.createParameterNamePipeline(preset.configuration(),
                    new SecurityEventCounter());

            assertEquals(Optional.of("filter/name"), pipeline.validate("filter%2Fname"));
        }
    }
}
