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
import de.cuioss.http.security.exceptions.UrlSecurityException;
import de.cuioss.http.security.generators.encoding.DotDotSegmentGenerator;
import de.cuioss.http.security.generators.encoding.DotDotSegmentGenerator.DotSpelling;
import de.cuioss.http.security.generators.encoding.DotDotSegmentGenerator.Separator;
import de.cuioss.http.security.generators.encoding.DotDotSegmentGenerator.Shape;
import de.cuioss.http.security.monitoring.SecurityEventCounter;
import de.cuioss.http.security.pipeline.PipelineFactory;
import de.cuioss.test.generator.junit.EnableGeneratorController;
import de.cuioss.test.generator.junit.GeneratorSeed;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Tests the URL path, parameter value and parameter name pipelines against the traversal
 * primitive of the research "The Dot-Dot-Slash That Frameworks Hand You: CSPT Across Every Major
 * Frontend Framework" (Jonathan Dunn, 2026): a value that carries a complete {@code ..} segment
 * and is interpolated into a request URL after a router or a decoding pipeline decoded it.
 *
 * <h3>Where the expected verdicts come from</h3>
 * <ul>
 *   <li>{@link ArticlePayloads} - the URLs and values the article publishes. Every one of them is
 *       an attack by the article's account, so every one is expected to be rejected; the failure
 *       type records which rule reaches the verdict first.</li>
 *   <li>{@link GeneratedSegments} - RFC 3986 Section 5.2.4 resolves a complete {@code ..} segment
 *       the same way whether a separator follows it or the path ends behind it, and a Servlet
 *       container strips a {@code ;} path parameter before it resolves the path. A value whose
 *       decoded form holds such a segment next to a separator is therefore traversal in every
 *       spelling, and is expected to be rejected with {@code PATH_TRAVERSAL_DETECTED} under every
 *       preset (ADR-0028). One shape is reported under another name in a URL path: a dot-dot
 *       segment with a path parameter is {@code MATRIX_PARAMETER_DETECTED} under a preset that
 *       refuses path parameters (ADR-0030).</li>
 *   <li>{@link Controls} - a name that merely contains two dots navigates nowhere and is expected
 *       to pass unchanged.</li>
 *   <li>{@link OpenByDecision} - behaviour that is kept on purpose and asserted as it is today.</li>
 * </ul>
 *
 * <p>An encoded separator <em>without</em> a {@code ..} segment ({@code /files/a%2Fb}) is not a
 * traversal. Whether it is accepted is the policy of ADR-0029, which
 * {@code EncodedPathSeparatorAttackTest} covers.</p>
 *
 * <p>The applicability analysis is
 * {@code doc/http-security/analysis/client-side-path-traversal-analysis.adoc}.</p>
 *
 * @see <a href="https://lab.ctbb.show/research/the-dot-dot-slash-that-frameworks-hand-you">The
 *      Dot-Dot-Slash That Frameworks Hand You</a>
 */
@EnableGeneratorController
@GeneratorSeed(4711L)
@DisplayName("Dot-dot segment traversal (client-side and secondary-context path traversal)")
class DotDotSegmentTraversalAttackTest {

    private static final int DRAWS_PER_COORDINATE = 4;

    /** The four presets of {@link SecurityConfiguration}. */
    enum Preset {
        STRICT, DEFAULT, PARANOID, LENIENT;

        SecurityConfiguration configuration() {
            return switch (this) {
                case STRICT -> SecurityConfiguration.strict();
                case DEFAULT -> SecurityConfiguration.defaults();
                case PARANOID -> SecurityConfiguration.paranoid();
                case LENIENT -> SecurityConfiguration.lenient();
            };
        }

        HttpSecurityValidator pathPipeline() {
            return PipelineFactory.createUrlPathPipeline(configuration(), new SecurityEventCounter());
        }

        HttpSecurityValidator parameterValuePipeline() {
            return PipelineFactory.createUrlParameterPipeline(configuration(), new SecurityEventCounter());
        }

        HttpSecurityValidator parameterNamePipeline() {
            return PipelineFactory.createParameterNamePipeline(configuration(), new SecurityEventCounter());
        }
    }

    static Stream<Arguments> coordinatesUnderEveryPreset() {
        List<Arguments> coordinates = new ArrayList<>();
        for (Preset preset : Preset.values()) {
            for (Shape shape : Shape.values()) {
                for (DotSpelling dotSpelling : DotSpelling.values()) {
                    for (Separator separator : Separator.values()) {
                        coordinates.add(Arguments.of(preset, shape, dotSpelling, separator));
                    }
                }
            }
        }
        return coordinates.stream();
    }

    private static Stream<Arguments> underEveryPreset(Object[]... rows) {
        List<Arguments> arguments = new ArrayList<>();
        for (Preset preset : Preset.values()) {
            for (Object[] row : rows) {
                Object[] withPreset = new Object[row.length + 1];
                withPreset[0] = preset;
                System.arraycopy(row, 0, withPreset, 1, row.length);
                arguments.add(Arguments.of(withPreset));
            }
        }
        return arguments.stream();
    }

    private static Object[] row(Object... cells) {
        return cells;
    }

    private static UrlSecurityException assertRejected(HttpSecurityValidator pipeline, String value, Preset preset) {
        return assertThrows(UrlSecurityException.class, () -> pipeline.validate(value),
                () -> "Expected a rejection under %s for: %s".formatted(preset, value));
    }

    private static void assertRejectedAsTraversal(HttpSecurityValidator pipeline, String value, Preset preset) {
        assertEquals(UrlSecurityFailureType.PATH_TRAVERSAL_DETECTED,
                assertRejected(pipeline, value, preset).getFailureType(),
                () -> "Expected PATH_TRAVERSAL_DETECTED under %s for %s".formatted(preset, value));
    }

    /** The URLs and values the article publishes, in the form a server reads them off the wire. */
    @Nested
    @DisplayName("The article's payloads")
    class ArticlePayloads {

        static Stream<Arguments> paths() {
            UrlSecurityFailureType traversal = UrlSecurityFailureType.PATH_TRAVERSAL_DETECTED;
            return underEveryPreset(
                    // "Some things to understand": the encoded dots and the encoded slash of the article's examples
                    row("/path/%2E%2E/second", traversal),
                    row("/path/..%2Fadmin", traversal),
                    // React Router, useParams()
                    row("/users/%2E%2E%2F%2E%2E%2Fadmin", traversal),
                    row("/encoding-test/%2E%2E%2Fapi%2Fadmin", traversal),
                    row("/encoding-test/hello%252Fworld", UrlSecurityFailureType.DOUBLE_ENCODING),
                    row("/encoding-test/hello%00world", UrlSecurityFailureType.NULL_BYTE_INJECTION),
                    row("/encoding-test/%C0%AF", UrlSecurityFailureType.INVALID_ENCODING),
                    row("/encoding-test/\uFF0E\uFF0E\uFF0Fadmin", UrlSecurityFailureType.INVALID_CHARACTER),
                    row("/files/../../admin", traversal),
                    // Angular, paramMap, and what router.navigate() writes into the address bar
                    row("/users/..%2Fapi%2Fadmin", traversal),
                    row("/encoding-test/..%2Fapi%2Fadmin", traversal),
                    row("/path/..%252Fadmin", traversal),
                    // Vue Router, route.params
                    row("/product/..%2f..%2fadmin", traversal),
                    row("/files/..%2F..%2Fadmin", traversal),
                    // Ember, dynamic and star segments
                    row("/users/..%2fadmin", traversal),
                    row("/users/..%2f..%2fadmin", traversal),
                    row("/users/%2e%2e%2f%2e%2e%2fadmin", traversal),
                    row("/docs/../../etc/passwd", traversal),
                    // SolidStart, useParams()
                    row("/users/..%252f..%252fadmin", traversal),
                    // Nuxt, client and server route parameters
                    row("/users/..%2F..%2Fadmin", traversal),
                    row("/users/..%252F..%252Fadmin", traversal),
                    row("/encoding-test/%00null", UrlSecurityFailureType.NULL_BYTE_INJECTION),
                    row("/files/..%2Fbooya/kasha", traversal),
                    row("/shop/..%2F..%2Fadmin/..%2Fusers", traversal),
                    // SvelteKit, params in a load function
                    row("/users/..%2Fadmin%2Fsecrets", traversal),
                    // Next.js: the page URL and the request the client component sends to the route handler
                    row("/cspt-await-params/docs/getting-started/..%2F..%2Finternal%2Fcredentials", traversal),
                    row("/api/content/docs/getting-started/..%2F..%2Finternal%2Fcredentials", traversal),
                    // The sink URLs, as a server-side fetch sends them unresolved to a back-end
                    row("/api/users/../../admin", traversal),
                    row("/api/users/../admin/secrets/profile", traversal),
                    row("/api../../admin/users", traversal),
                    row("/__nuxt_island/../../api/proxy/attacker.com", traversal),
                    row("/api/content/docs/getting-started/../../internal/credentials", traversal));
        }

        static Stream<Arguments> parameterValues() {
            return underEveryPreset(
                    row("../admin"),
                    row("../../admin"),
                    row("..%2Fadmin"),
                    row("..%2f..%2fadmin"),
                    row("../../attachments/malicious"),
                    row("..%2F..%2Fattachments%2Fmalicious"),
                    row("..%2Fattachments%2Fmalicious"),
                    row("../../api/internal/users"),
                    row("../../uploads/malicious"),
                    // window.location.hash.slice(1) and the Nuxt island payload key
                    row("../../admin/users"),
                    row("../../api/proxy/attacker.com?x="));
        }

        @ParameterizedTest(name = "{0}: {1}")
        @MethodSource("paths")
        @DisplayName("every path the article publishes is rejected")
        void rejectsEveryPublishedPath(Preset preset, String path, UrlSecurityFailureType expected) {
            assertEquals(expected, assertRejected(preset.pathPipeline(), path, preset).getFailureType(), path);
        }

        @ParameterizedTest(name = "{0}: {1}")
        @MethodSource("parameterValues")
        @DisplayName("every query, hash and payload value the article publishes is rejected as traversal")
        void rejectsEveryPublishedValue(Preset preset, String value) {
            assertEquals(UrlSecurityFailureType.PATH_TRAVERSAL_DETECTED,
                    assertRejected(preset.parameterValuePipeline(), value, preset).getFailureType(), value);
        }
    }

    /** Every shape, dot spelling and separator of {@link DotDotSegmentGenerator}, under every preset. */
    @Nested
    @DisplayName("Generated dot-dot segments")
    class GeneratedSegments {

        static Stream<Arguments> coordinates() {
            return coordinatesUnderEveryPreset();
        }

        @ParameterizedTest(name = "{0} {1} {2} {3}")
        @MethodSource("coordinates")
        @DisplayName("a URL path is rejected wherever its dot-dot segment stands")
        void rejectsDotDotSegmentInUrlPath(Preset preset, Shape shape, DotSpelling dotSpelling, Separator separator) {
            // A dot-dot segment with a path parameter is reported as the path parameter under a
            // preset that refuses path parameters (ADR-0030); it is rejected either way (ADR-0028).
            // With both dots and the separator before them percent-encoded, the value is a fully
            // encoded traversal sequence first, which keeps its own, more specific verdict.
            boolean fullyEncodedSequence = separator != Separator.SLASH
                    && (dotSpelling == DotSpelling.ENCODED_LOWER || dotSpelling == DotSpelling.ENCODED_UPPER);
            UrlSecurityFailureType expected = shape == Shape.PATH_PARAMETER && !fullyEncodedSequence
                    && !preset.configuration().allowPathParameters()
                    ? UrlSecurityFailureType.MATRIX_PARAMETER_DETECTED
                    : UrlSecurityFailureType.PATH_TRAVERSAL_DETECTED;
            DotDotSegmentGenerator generator = new DotDotSegmentGenerator();
            for (int draw = 0; draw < DRAWS_PER_COORDINATE; draw++) {
                String path = generator.generate(shape, dotSpelling, separator);
                assertEquals(expected, assertRejected(preset.pathPipeline(), path, preset).getFailureType(),
                        () -> "Expected %s under %s for %s".formatted(expected, preset, path));
            }
        }

        @ParameterizedTest(name = "{0} {1} {2} {3}")
        @MethodSource("coordinates")
        @DisplayName("a parameter value is rejected as traversal wherever its dot-dot segment stands")
        void rejectsDotDotSegmentInParameterValue(Preset preset, Shape shape, DotSpelling dotSpelling,
                Separator separator) {
            DotDotSegmentGenerator generator = new DotDotSegmentGenerator.ForParameterValue();
            for (int draw = 0; draw < DRAWS_PER_COORDINATE; draw++) {
                assertRejectedAsTraversal(preset.parameterValuePipeline(),
                        generator.generate(shape, dotSpelling, separator), preset);
            }
        }

        /**
         * A parameter name never holds a {@code ;}, so a path-parameter segment is rejected for
         * the character; the two other shapes are rejected for the traversal.
         */
        @ParameterizedTest(name = "{0} {1} {2} {3}")
        @MethodSource("coordinates")
        @DisplayName("a parameter name is rejected wherever its dot-dot segment stands")
        void rejectsDotDotSegmentInParameterName(Preset preset, Shape shape, DotSpelling dotSpelling,
                Separator separator) {
            DotDotSegmentGenerator generator = new DotDotSegmentGenerator.ForParameterValue();
            for (int draw = 0; draw < DRAWS_PER_COORDINATE; draw++) {
                String name = generator.generate(shape, dotSpelling, separator);
                if (shape == Shape.PATH_PARAMETER) {
                    // A name admits no semicolon, so this shape never reaches the traversal rule:
                    // the length limit of the preset decides first, then the character rule.
                    UrlSecurityFailureType expected = name.length() > preset.configuration().maxParameterNameLength()
                            ? UrlSecurityFailureType.INPUT_TOO_LONG
                            : UrlSecurityFailureType.INVALID_CHARACTER;
                    assertEquals(expected,
                            assertRejected(preset.parameterNamePipeline(), name, preset).getFailureType(),
                            () -> "Expected %s under %s for %s".formatted(expected, preset, name));
                } else {
                    assertRejectedAsTraversal(preset.parameterNamePipeline(), name, preset);
                }
            }
        }
    }

    /** Names that contain two dots and hold no {@code ..} segment. */
    @Nested
    @DisplayName("Controls")
    class Controls {

        static Stream<Arguments> paths() {
            return underEveryPreset(
                    row("/files/a..b/c"),
                    row("/files/..config"),
                    row("/files/archive.."),
                    row("/files/report.final.pdf"),
                    row("/api/v1..v2/diff"));
        }

        static Stream<Arguments> presets() {
            return Stream.of(Preset.values()).map(Arguments::of);
        }

        static Stream<Arguments> parameterValues() {
            return underEveryPreset(
                    row("a.."),
                    row("..c"),
                    row("v1..v2"),
                    row("x/..c"),
                    row("docs/archive.."),
                    row("1.2.3"),
                    row("report.final.pdf"),
                    row("x;.."));
        }

        @ParameterizedTest(name = "{0}: {1}")
        @MethodSource("paths")
        @DisplayName("a path whose names merely contain two dots passes unchanged")
        void acceptsNamesThatContainTwoDotsInPath(Preset preset, String path) {
            assertEquals(Optional.of(path), preset.pathPipeline().validate(path));
        }

        /**
         * {@code /a/b;..} is the segment {@code b} with a path parameter, which a Servlet container
         * strips whole: no dot-dot segment. A preset that admits path parameters returns it
         * unchanged; one that refuses them rejects it for the path parameter, not as a traversal
         * (ADR-0030).
         */
        @ParameterizedTest(name = "{0}")
        @MethodSource("presets")
        @DisplayName("two dots inside a path parameter are not a dot-dot segment")
        void treatsTwoDotsInsideAPathParameterAsAPathParameter(Preset preset) {
            String path = "/a/b;..";
            if (preset.configuration().allowPathParameters()) {
                assertEquals(Optional.of(path), preset.pathPipeline().validate(path));
            } else {
                assertEquals(UrlSecurityFailureType.MATRIX_PARAMETER_DETECTED,
                        assertRejected(preset.pathPipeline(), path, preset).getFailureType());
            }
        }

        @ParameterizedTest(name = "{0}: {1}")
        @MethodSource("parameterValues")
        @DisplayName("a parameter value or name that merely contains two dots passes unchanged")
        void acceptsNamesThatContainTwoDotsInParameter(Preset preset, String value) {
            assertEquals(Optional.of(value), preset.parameterValuePipeline().validate(value));
            if (!value.contains(";")) {
                assertEquals(Optional.of(value), preset.parameterNamePipeline().validate(value));
            }
        }
    }

    /**
     * Behaviour that is kept on purpose. Each test asserts what the library does <em>today</em>;
     * if the decision behind it is ever reversed, the test must be inverted with it.
     */
    @Nested
    @DisplayName("Open by decision")
    class OpenByDecision {

        static Stream<Arguments> bareDotDot() {
            return underEveryPreset(Arrays.stream(DotSpelling.values())
                    .map(dotSpelling -> row(dotSpelling.spelling()))
                    .toArray(Object[][]::new));
        }

        /**
         * A parameter whose whole value is {@code ..} is accepted (ADR-0028). No separator stands
         * next to it, so the component alone does not say that it is a path segment; the OWASP
         * Core Rule Set stopped matching it for the false positives it caused. Interpolated into
         * {@code /api/users/${id}/profile} it still climbs one level, which only the code that
         * builds the URL can rule out - by restricting the value or checking the resolved target,
         * not by percent-encoding it, which leaves the dots as they are.
         */
        @ParameterizedTest(name = "{0}: {1}")
        @MethodSource("bareDotDot")
        @DisplayName("a parameter value or name that is nothing but two dots is accepted")
        void acceptsBareDotDotAsParameter(Preset preset, String value) {
            assertEquals(Optional.of(".."), preset.parameterValuePipeline().validate(value));
            assertEquals(Optional.of(".."), preset.parameterNamePipeline().validate(value));
        }
    }
}
