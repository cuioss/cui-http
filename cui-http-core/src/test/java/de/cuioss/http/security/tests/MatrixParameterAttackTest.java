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
import de.cuioss.http.security.core.UrlSecurityFailureType;
import de.cuioss.http.security.data.CanonicalPath;
import de.cuioss.http.security.exceptions.UrlSecurityException;
import de.cuioss.http.security.generators.encoding.MatrixParameterGenerator;
import de.cuioss.http.security.generators.encoding.MatrixParameterGenerator.Shape;
import de.cuioss.http.security.generators.encoding.MatrixParameterGenerator.Spelling;
import de.cuioss.http.security.monitoring.SecurityEventCounter;
import de.cuioss.http.security.pipeline.PipelineFactory;
import de.cuioss.http.security.pipeline.URLPathValidationPipeline;
import de.cuioss.test.generator.junit.EnableGeneratorController;
import de.cuioss.test.generator.junit.GeneratorSeed;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The path-parameter (matrix-parameter) policy of the URL-path pipeline, under each preset
 * (ADR-0030).
 *
 * <p>RFC 3986 Section 3.3 lets a path segment carry parameters behind a {@code ;}. A
 * Servlet-style container strips them before it matches the path, so a proxy that matched the
 * path as written and the back-end behind it read two paths out of one request. What the tests
 * pin:</p>
 * <ul>
 *   <li>{@code defaults()}, {@code strict()} and {@code paranoid()} reject a path that holds a
 *       {@code ;} with {@code MATRIX_PARAMETER_DETECTED}; {@code lenient()} accepts it;</li>
 *   <li>the literal {@code ;} and its escape {@code %3B} / {@code %3b} receive the same verdict
 *       under every preset (ADR-0017);</li>
 *   <li>a {@code ..} segment with a path parameter is rejected under every preset (ADR-0028),
 *       under the name the preset's policy gives it;</li>
 *   <li>{@code withPathParameters(boolean)} and the builder derive the other answer on any
 *       base.</li>
 * </ul>
 * <p>The policy is about the URL path alone: a {@code ;} in a parameter value is ordinary
 * data.</p>
 *
 * @see MatrixParameterGenerator
 */
@EnableGeneratorController
@GeneratorSeed(4711L)
@DisplayName("Path parameter policy (ADR-0030)")
class MatrixParameterAttackTest {

    private static final int DRAWS_PER_COORDINATE = 4;

    /** The four presets, each with the answer ADR-0030 assigns to it. */
    enum Preset {
        STRICT(false), DEFAULT(false), PARANOID(false), LENIENT(true);

        private final boolean admitsPathParameters;

        Preset(boolean admitsPathParameters) {
            this.admitsPathParameters = admitsPathParameters;
        }

        SecurityConfiguration configuration() {
            return switch (this) {
                case STRICT -> SecurityConfiguration.strict();
                case DEFAULT -> SecurityConfiguration.defaults();
                case PARANOID -> SecurityConfiguration.paranoid();
                case LENIENT -> SecurityConfiguration.lenient();
            };
        }

        URLPathValidationPipeline pathPipeline() {
            return PipelineFactory.createCanonicalUrlPathPipeline(configuration(), new SecurityEventCounter());
        }
    }

    private static Stream<Arguments> coordinates(boolean admitting) {
        List<Arguments> coordinates = new ArrayList<>();
        for (Preset preset : Preset.values()) {
            if (preset.admitsPathParameters == admitting) {
                for (Shape shape : Shape.values()) {
                    for (Spelling spelling : Spelling.values()) {
                        coordinates.add(Arguments.of(preset, shape, spelling));
                    }
                }
            }
        }
        return coordinates.stream();
    }

    private static UrlSecurityFailureType rejectionOf(URLPathValidationPipeline pipeline, String path) {
        return assertThrows(UrlSecurityException.class, () -> pipeline.validate(path),
                () -> "Expected a rejection for: " + path).getFailureType();
    }

    @Nested
    @DisplayName("The three paths of the contract")
    class ContractPaths {

        static Stream<Preset> refusingPresets() {
            return Stream.of(Preset.values()).filter(preset -> !preset.admitsPathParameters);
        }

        @ParameterizedTest
        @MethodSource("refusingPresets")
        @DisplayName("strict(), paranoid() and defaults() reject each of them as a matrix parameter")
        void refusingPresetsRejectAsMatrixParameter(Preset preset) {
            URLPathValidationPipeline pipeline = preset.pathPipeline();

            assertAll(
                    () -> assertEquals(UrlSecurityFailureType.MATRIX_PARAMETER_DETECTED,
                            rejectionOf(pipeline, "/public/..;/admin")),
                    () -> assertEquals(UrlSecurityFailureType.MATRIX_PARAMETER_DETECTED,
                            rejectionOf(pipeline, "/api%3Bx=1/admin")),
                    () -> assertEquals(UrlSecurityFailureType.MATRIX_PARAMETER_DETECTED,
                            rejectionOf(pipeline, "/api%3bx=1/admin")));
        }

        /**
         * {@code lenient()} admits path parameters, so the two paths whose only oddity is the
         * parameter are accepted and returned decoded: the caller configured that a {@code ;} is
         * data. The {@code ..;} path stays rejected, because a container that strips the
         * parameter resolves the segment as {@code ..} (ADR-0028).
         */
        @Test
        @DisplayName("lenient() accepts the path parameter and still rejects the dot-dot segment that carries one")
        void lenientAcceptsThePathParameterAndRejectsTheDotDotSegment() {
            URLPathValidationPipeline pipeline = Preset.LENIENT.pathPipeline();

            assertAll(
                    () -> assertEquals(Optional.of("/api;x=1/admin"), pipeline.validate("/api%3Bx=1/admin")),
                    () -> assertEquals(Optional.of("/api;x=1/admin"), pipeline.validate("/api%3bx=1/admin")),
                    () -> assertEquals(UrlSecurityFailureType.PATH_TRAVERSAL_DETECTED,
                            rejectionOf(pipeline, "/public/..;/admin")));
        }

        /** The legitimate counterpart: the same routes without a path parameter. */
        @ParameterizedTest
        @EnumSource(Preset.class)
        @DisplayName("the same routes without a path parameter are accepted under every preset")
        void everyPresetAcceptsTheRoutesWithoutAPathParameter(Preset preset) {
            URLPathValidationPipeline pipeline = preset.pathPipeline();

            assertAll(
                    () -> assertEquals(Optional.of("/public/admin"), pipeline.validate("/public/admin")),
                    () -> assertEquals(Optional.of("/api/admin"), pipeline.validate("/api/admin")),
                    () -> assertEquals(Optional.of("/api/x=1/admin"), pipeline.validate("/api/x=1/admin")));
        }
    }

    @Nested
    @DisplayName("Generated path parameters")
    class GeneratedPaths {

        static Stream<Arguments> refusing() {
            return coordinates(false);
        }

        static Stream<Arguments> admitting() {
            return coordinates(true);
        }

        @ParameterizedTest(name = "{0} {1} {2}")
        @MethodSource("refusing")
        @DisplayName("a refusing preset rejects every shape in every spelling as a matrix parameter")
        void refusingPresetRejectsEveryShapeAndSpelling(Preset preset, Shape shape, Spelling spelling) {
            MatrixParameterGenerator generator = new MatrixParameterGenerator();
            URLPathValidationPipeline pipeline = preset.pathPipeline();
            for (int draw = 0; draw < DRAWS_PER_COORDINATE; draw++) {
                String path = generator.generate(shape, spelling);

                assertEquals(UrlSecurityFailureType.MATRIX_PARAMETER_DETECTED, rejectionOf(pipeline, path), path);
            }
        }

        @ParameterizedTest(name = "{0} {1} {2}")
        @MethodSource("admitting")
        @DisplayName("an admitting preset returns the path with a literal semicolon, and rejects only the dot-dot shape")
        void admittingPresetAcceptsAllButTheDotDotShape(Preset preset, Shape shape, Spelling spelling) {
            MatrixParameterGenerator generator = new MatrixParameterGenerator();
            URLPathValidationPipeline pipeline = preset.pathPipeline();
            for (int draw = 0; draw < DRAWS_PER_COORDINATE; draw++) {
                String path = generator.generate(shape, spelling);
                if (shape == Shape.DOT_DOT_SEGMENT) {
                    assertEquals(UrlSecurityFailureType.PATH_TRAVERSAL_DETECTED, rejectionOf(pipeline, path), path);
                } else {
                    // The escape is decoded with every other one: the parameter is data to this caller
                    assertEquals(Optional.of(path.replace(spelling.text(), ";")), pipeline.validate(path), path);
                }
            }
        }
    }

    @Nested
    @DisplayName("One verdict for both spellings (ADR-0017)")
    class SpellingSymmetry {

        @ParameterizedTest
        @EnumSource(Preset.class)
        @DisplayName("the literal and the encoded semicolon are both accepted or both rejected, with one failure type")
        void literalAndEncodedSpellingReceiveTheSameVerdict(Preset preset) {
            URLPathValidationPipeline pipeline = preset.pathPipeline();

            if (preset.admitsPathParameters) {
                assertEquals(pipeline.validate("/shop;v=2/cart"), pipeline.validate("/shop%3Bv=2/cart"));
            } else {
                assertEquals(rejectionOf(pipeline, "/shop;v=2/cart"), rejectionOf(pipeline, "/shop%3Bv=2/cart"));
                assertEquals(UrlSecurityFailureType.MATRIX_PARAMETER_DETECTED, rejectionOf(pipeline, "/shop;v=2/cart"));
            }
        }

        /**
         * A second encoding layer is refused under every preset, the admitting one included, so
         * no spelling of the {@code ;} reaches a back-end past the policy. It keeps the verdict
         * of the layer: the policy stands behind the unconditional detections.
         */
        @ParameterizedTest
        @EnumSource(Preset.class)
        @DisplayName("a double-encoded semicolon is rejected under every preset, as double encoding")
        void doubleEncodedSemicolonIsRejectedUnderEveryPreset(Preset preset) {
            URLPathValidationPipeline pipeline = preset.pathPipeline();

            assertAll(
                    () -> assertEquals(UrlSecurityFailureType.DOUBLE_ENCODING, rejectionOf(pipeline, "/api%253Bx=1/admin")),
                    () -> assertEquals(UrlSecurityFailureType.DOUBLE_ENCODING, rejectionOf(pipeline, "/api%253bx=1/admin")),
                    () -> assertEquals(UrlSecurityFailureType.DOUBLE_ENCODING,
                            rejectionOf(pipeline, "/api%25%33%42x=1/admin")));
        }

        /** U+FF1B FULLWIDTH SEMICOLON folds to {@code ;} under NFKC, the normalisation of a path. */
        @ParameterizedTest
        @EnumSource(Preset.class)
        @DisplayName("a compatibility character that folds to a semicolon is rejected under every preset")
        void compatibilitySemicolonIsRejectedUnderEveryPreset(Preset preset) {
            assertEquals(UrlSecurityFailureType.UNICODE_NORMALIZATION_CHANGED,
                    rejectionOf(preset.pathPipeline(), "/api%EF%BC%9Bx=1/admin"));
        }

        @ParameterizedTest
        @EnumSource(Preset.class)
        @DisplayName("the already-decoded path receives the verdict of its wire form")
        void decodedInputReceivesTheSameVerdict(Preset preset) {
            URLPathValidationPipeline pipeline = preset.pathPipeline();

            if (preset.admitsPathParameters) {
                assertEquals(Optional.of(new CanonicalPath("/shop;v=2/cart", "/shop;v=2/cart")),
                        pipeline.validateDecodedPath("/shop;v=2/cart"));
            } else {
                UrlSecurityException exception = assertThrows(UrlSecurityException.class,
                        () -> pipeline.validateDecodedPath("/shop;v=2/cart"));
                assertEquals(UrlSecurityFailureType.MATRIX_PARAMETER_DETECTED, exception.getFailureType());
            }
        }
    }

    @Nested
    @DisplayName("Scope and derivation")
    class ScopeAndDerivation {

        @Test
        @DisplayName("a more specific verdict next to the path parameter stays authoritative")
        void moreSpecificVerdictsStayAuthoritative() {
            URLPathValidationPipeline pipeline = Preset.STRICT.pathPipeline();

            assertAll(
                    () -> assertEquals(UrlSecurityFailureType.PATH_TRAVERSAL_DETECTED,
                            rejectionOf(pipeline, "/admin;jsessionid=1/../../etc/passwd"),
                            "a traversal that needs no path parameter to be one"),
                    () -> assertEquals(UrlSecurityFailureType.NULL_BYTE_INJECTION,
                            rejectionOf(pipeline, "/api;x=1/admin%00")),
                    () -> assertEquals(UrlSecurityFailureType.CONTROL_CHARACTERS,
                            rejectionOf(pipeline, "/api;x=1/admin%0d%0aSet-Cookie:a=b")),
                    () -> assertEquals(UrlSecurityFailureType.ENCODED_PATH_SEPARATOR,
                            rejectionOf(pipeline, "/api;x=1%2Fadmin")),
                    () -> assertEquals(UrlSecurityFailureType.SUSPICIOUS_PATTERN_DETECTED,
                            rejectionOf(pipeline, "data:text/html;base64,AAAA"),
                            "strict() rejects a protocol handler scheme before the path is decoded"),
                    () -> assertEquals(UrlSecurityFailureType.SUSPICIOUS_PATTERN_DETECTED,
                            rejectionOf(pipeline, "data%3Atext/html;base64,AAAA"),
                            "and after it, when the colon of the scheme is percent-encoded"),
                    () -> assertEquals(UrlSecurityFailureType.SUSPICIOUS_PATTERN_DETECTED,
                            rejectionOf(pipeline, "data%3Atext/html%3Bbase64,AAAA"),
                            "whichever way the semicolon behind it is spelled"));
        }

        /**
         * A configured block-list entry is an independent control. Its verdict must not depend on
         * how a semicolon in the matched text is spelled: the literal spelling is matched before
         * decoding, the encoded one after it, and the path-parameter policy stands behind both.
         */
        @Test
        @DisplayName("a block-list entry that holds a semicolon keeps its verdict in both spellings")
        void blockListEntryKeepsItsVerdictInBothSpellings() {
            URLPathValidationPipeline pipeline = PipelineFactory.createCanonicalUrlPathPipeline(
                    SecurityConfiguration.builder().blockedPathPatterns(Set.of("internal;debug")).build(),
                    new SecurityEventCounter());

            assertAll(
                    () -> assertEquals(UrlSecurityFailureType.SUSPICIOUS_PATTERN_DETECTED,
                            rejectionOf(pipeline, "/api/internal;debug/dump")),
                    () -> assertEquals(UrlSecurityFailureType.SUSPICIOUS_PATTERN_DETECTED,
                            rejectionOf(pipeline, "/api/internal%3Bdebug/dump")),
                    () -> assertEquals(UrlSecurityFailureType.SUSPICIOUS_PATTERN_DETECTED,
                            rejectionOf(pipeline, "/api/internal%3bdebug/dump")),
                    () -> assertEquals(UrlSecurityFailureType.MATRIX_PARAMETER_DETECTED,
                            rejectionOf(pipeline, "/api/internal;other/dump"),
                            "a semicolon outside the block-list entry is the path parameter it is"));
        }

        @Test
        @DisplayName("withPathParameters derives the other answer on a hardened and on the permissive preset")
        void withPathParametersDerivesTheOtherAnswer() {
            URLPathValidationPipeline admittingStrict = PipelineFactory.createCanonicalUrlPathPipeline(
                    SecurityConfiguration.strict().withPathParameters(true), new SecurityEventCounter());
            URLPathValidationPipeline refusingLenient = PipelineFactory.createCanonicalUrlPathPipeline(
                    SecurityConfiguration.lenient().withPathParameters(false), new SecurityEventCounter());

            assertAll(
                    () -> assertEquals(Optional.of("/cars;color=red"), admittingStrict.validate("/cars;color=red")),
                    () -> assertEquals(Optional.of("/cars;color=red"), admittingStrict.validate("/cars%3Bcolor=red")),
                    () -> assertEquals(UrlSecurityFailureType.MATRIX_PARAMETER_DETECTED,
                            rejectionOf(refusingLenient, "/cars;color=red")),
                    () -> assertEquals(UrlSecurityFailureType.MATRIX_PARAMETER_DETECTED,
                            rejectionOf(refusingLenient, "/public/..;/admin")));
        }

        @ParameterizedTest
        @EnumSource(Preset.class)
        @DisplayName("a semicolon in a parameter value is data under every preset")
        void semicolonInAParameterValueIsData(Preset preset) {
            var parameterPipeline = PipelineFactory.createUrlParameterPipeline(preset.configuration(),
                    new SecurityEventCounter());

            assertAll(
                    () -> assertEquals(Optional.of("a;b"), parameterPipeline.validate("a;b")),
                    () -> assertEquals(Optional.of("a;b"), parameterPipeline.validate("a%3Bb")));
        }

        @Test
        @DisplayName("a rejection is counted under the matrix-parameter failure type")
        void rejectionIsCounted() {
            SecurityEventCounter counter = new SecurityEventCounter();
            URLPathValidationPipeline pipeline = PipelineFactory.createCanonicalUrlPathPipeline(
                    SecurityConfiguration.strict(), counter);

            assertThrows(UrlSecurityException.class, () -> pipeline.validate("/api;x=1/admin"));

            assertEquals(1, counter.getCount(UrlSecurityFailureType.MATRIX_PARAMETER_DETECTED));
        }
    }
}
