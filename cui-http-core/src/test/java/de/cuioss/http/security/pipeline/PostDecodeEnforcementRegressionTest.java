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
package de.cuioss.http.security.pipeline;

import de.cuioss.http.security.config.SecurityConfiguration;
import de.cuioss.http.security.core.HttpSecurityValidator;
import de.cuioss.http.security.core.UrlSecurityFailureType;
import de.cuioss.http.security.core.ValidationType;
import de.cuioss.http.security.exceptions.UrlSecurityException;
import de.cuioss.http.security.monitoring.SecurityEventCounter;
import de.cuioss.http.security.validation.NormalizationStage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Cross-cutting, pipeline-level regression tests for the four post-decode and preset
 * enforcement gaps corrected by this change.
 *
 * <p>Every assertion here goes through a {@link PipelineFactory}-built URL path pipeline rather
 * than through an individual stage, so each test reproduces the gap from a caller's angle: it
 * fails against the pre-fix code and passes after. The four behaviours pinned are:</p>
 * <ol>
 *   <li>a percent-encoded control character is rejected after decoding, and the guard is governed
 *       by {@code allowControlCharacters} rather than hard-coded (SV-3 / SV-5);</li>
 *   <li>the paranoid preset detects a mixed-case sensitive path, because it no longer compares
 *       case-sensitively against an all-lowercase pattern set (SV-4);</li>
 *   <li>every case permutation of the encoded double dot is detected as traversal (SV-10);</li>
 *   <li>URL path decoding follows RFC 3986 and preserves a literal {@code +} instead of rewriting
 *       it to a space with form semantics (SV-24).</li>
 * </ol>
 */
@DisplayName("Post-decode and preset enforcement regressions")
class PostDecodeEnforcementRegressionTest {

    private SecurityEventCounter eventCounter;

    @BeforeEach
    void setUp() {
        eventCounter = new SecurityEventCounter();
    }

    private HttpSecurityValidator pipeline(SecurityConfiguration config) {
        return PipelineFactory.createUrlPathPipeline(config, eventCounter);
    }

    @Nested
    @DisplayName("(1) SV-3/SV-5: percent-encoded control characters are rejected after decoding")
    class PostDecodeControlCharacters {

        @Test
        @DisplayName("SV-3/SV-5: /a%1B%08b is rejected under the default configuration")
        void rejectsEncodedControlCharactersByDefault() {
            HttpSecurityValidator pipeline = pipeline(SecurityConfiguration.defaults());

            UrlSecurityException exception = assertThrows(UrlSecurityException.class,
                    () -> pipeline.validate("/a%1B%08b"));

            assertAll("encoded control characters survive character validation and must be caught after decoding",
                    () -> assertEquals(UrlSecurityFailureType.CONTROL_CHARACTERS, exception.getFailureType()),
                    () -> assertEquals(ValidationType.URL_PATH, exception.getValidationType()),
                    () -> assertEquals("/a%1B%08b", exception.getOriginalInput()));
        }

        @Test
        @DisplayName("SV-3/SV-5: the same input is accepted when allowControlCharacters(true) is configured")
        void acceptsEncodedControlCharactersWhenConfigured() {
            SecurityConfiguration config = SecurityConfiguration.builder()
                    .allowControlCharacters(true)
                    .build();
            String expected = "/a" + (char) 0x1B + (char) 0x08 + "b";

            Optional<String> result = pipeline(config).validate("/a%1B%08b");

            assertEquals(expected, result.orElseThrow(),
                    "The guard must be configuration-governed, not hard-coded");
        }
    }

    @Nested
    @DisplayName("(2) SV-4: the paranoid preset is no longer case-weakened")
    class ParanoidPresetCaseSensitivity {

        @ParameterizedTest
        @DisplayName("SV-4: paranoid() rejects a sensitive path in either case")
        @ValueSource(strings = {"/ETC/passwd", "/etc/passwd"})
        void paranoidRejectsSensitivePathRegardlessOfCase(String path) {
            HttpSecurityValidator pipeline = pipeline(SecurityConfiguration.paranoid());

            UrlSecurityException exception = assertThrows(UrlSecurityException.class,
                    () -> pipeline.validate(path),
                    "paranoid() must detect '" + path + "' - SENSITIVE_PATH_PATTERNS is all-lowercase, "
                            + "so case-sensitive comparison would let the mixed-case spelling through");

            assertEquals(UrlSecurityFailureType.SUSPICIOUS_PATTERN_DETECTED, exception.getFailureType());
        }

        /**
         * A percent-encoded backslash is <em>not</em> stopped by character validation:
         * {@code CharacterValidationStage} judges the wire form, where {@code %5C} is a well-formed
         * escape, and the decoded-character rules of {@code DecodingStage} do not re-check RFC 3986
         * membership. Where the configuration admits an encoded path separator (ADR-0029), the
         * stage therefore yields a literal backslash, and the Windows literals have to survive the
         * re-tiering and be matched in their backslash-delimited spelling, or a Windows filesystem
         * path reaches the application unexamined.
         */
        @ParameterizedTest
        @DisplayName("paranoid() that admits encoded separators rejects a Windows filesystem path smuggled in as %5C")
        @ValueSource(strings = {
                "/api/%5cwindows%5csystem32%5cconfig",
                "/%5cWindows%5cwin.ini",
                "%5cusers%5cadmin"})
        void paranoidRejectsPercentEncodedBackslashPath(String path) {
            HttpSecurityValidator pipeline = pipeline(SecurityConfiguration.paranoid().withEncodedPathSeparators(true));

            UrlSecurityException exception = assertThrows(UrlSecurityException.class,
                    () -> pipeline.validate(path),
                    "the block-list must detect '" + path + "' - %5C survives wire-form character "
                            + "validation and decodes to a literal backslash, so dropping the "
                            + "Windows literals would let the whole path through unexamined");

            assertEquals(UrlSecurityFailureType.SUSPICIOUS_PATTERN_DETECTED, exception.getFailureType());
        }

        /**
         * The paranoid() preset itself does not admit an encoded path separator (ADR-0029), so the
         * same paths are stopped one stage earlier, before a backslash is ever produced. The path
         * is rejected either way; only the failure type names a different reason.
         */
        @ParameterizedTest
        @DisplayName("paranoid() rejects a path that carries %5C for the encoded separator")
        @ValueSource(strings = {
                "/api/%5cwindows%5csystem32%5cconfig",
                "/%5cWindows%5cwin.ini",
                "%5cusers%5cadmin"})
        void paranoidRejectsPercentEncodedBackslashAsEncodedSeparator(String path) {
            HttpSecurityValidator pipeline = pipeline(SecurityConfiguration.paranoid());

            UrlSecurityException exception = assertThrows(UrlSecurityException.class,
                    () -> pipeline.validate(path));

            assertEquals(UrlSecurityFailureType.ENCODED_PATH_SEPARATOR, exception.getFailureType());
        }

        @ParameterizedTest
        @DisplayName("paranoid() still accepts a slash-delimited segment sharing a Windows literal's name")
        @ValueSource(strings = {"/users/42/profile", "/api/v1/users", "/windows/tint-preview"})
        void paranoidAcceptsSlashDelimitedNamesakes(String path) {
            HttpSecurityValidator pipeline = pipeline(SecurityConfiguration.paranoid());

            assertDoesNotThrow(() -> pipeline.validate(path),
                    "the Windows literals are backslash-delimited, so '" + path + "' - an ordinary "
                            + "REST route - must not be caught by them");
        }
    }

    /**
     * SV-10 is now enforced by two different stages depending on the spelling, so it is pinned by
     * two tests rather than one.
     *
     * <p>This suite previously reached {@code containsDirectoryTraversalIntent} through the
     * pipeline by setting {@code allowDoubleEncoding(true)} and feeding {@code %252e%252e}, which
     * decoded exactly once to the {@code %2e%2e} form that check inspects. Deliverable 5 made both
     * double-encoding gates unconditional, so that route no longer exists: {@code DecodingStage}
     * rejects the doubly encoded spelling outright, and no pipeline input can deliver a surviving
     * {@code %2e%2e} to {@code NormalizationStage} any more.</p>
     *
     * <p>Flipping the expected failure type would have kept all four rows green while testing
     * nothing about hex-digit case folding, so the case-permutation coverage is instead moved to a
     * direct {@code NormalizationStage} test, and the pipeline test is retargeted onto the earlier
     * rejection that now fires. This is the one place in this class that drives a stage directly;
     * the pipeline-level invariant in the class Javadoc holds everywhere else.</p>
     */
    @Nested
    @DisplayName("(3) SV-10: encoded double dots are detected in every hex-digit case")
    class EncodedDoubleDotCasePermutations {

        /**
         * The case-permutation coverage, at the stage that owns the check. The input is the
         * once-decoded form the pipeline used to hand over.
         *
         * <p>The trailing {@code b} is deliberate: it keeps the input clear of the
         * {@code PATH_TRAVERSAL_PATTERNS} entries that end in a separator, so the rejection comes
         * from the case-folded encoded-dot check under test. The two homogeneous spellings are
         * positive controls; the two mixed-case spellings are the bypass SV-10 closed.</p>
         */
        @ParameterizedTest
        @DisplayName("SV-10: NormalizationStage reads an encoded double dot as traversal in any case permutation")
        @ValueSource(strings = {
                "/a/%2e%2eb/x",  // positive control - all lowercase
                "/a/%2E%2Eb/x",  // positive control - all uppercase
                "/a/%2E%2eb/x",  // the bypass - upper then lower
                "/a/%2e%2Eb/x"   // the bypass - lower then upper
        })
        void detectsEncodedDoubleDotInAnyCase(String path) {
            NormalizationStage stage =
                    new NormalizationStage(SecurityConfiguration.defaults(), ValidationType.URL_PATH);

            UrlSecurityException exception = assertThrows(UrlSecurityException.class,
                    () -> stage.validate(path),
                    "Percent-encoding hex digits are case-insensitive, so '" + path
                            + "' denotes the same traversal sequence");

            assertEquals(UrlSecurityFailureType.PATH_TRAVERSAL_DETECTED, exception.getFailureType());
        }

        /**
         * The pipeline-level counterpart: the doubly encoded spelling is still rejected, one stage
         * earlier and under every configuration. {@code allowDoubleEncoding(true)} is kept in the
         * arrangement precisely to show it no longer buys the input a softer verdict.
         */
        @ParameterizedTest
        @DisplayName("SV-10: the doubly encoded spelling is rejected by DecodingStage before normalization")
        @ValueSource(strings = {
                "/a/%252e%252eb/x",
                "/a/%252E%252Eb/x",
                "/a/%252E%252eb/x",
                "/a/%252e%252Eb/x"
        })
        void rejectsDoublyEncodedDoubleDotBeforeNormalization(String path) {
            SecurityConfiguration config = SecurityConfiguration.builder()
                    .allowDoubleEncoding(true)
                    .build();
            HttpSecurityValidator pipeline = pipeline(config);

            UrlSecurityException exception = assertThrows(UrlSecurityException.class,
                    () -> pipeline.validate(path),
                    "'" + path + "' carries a second encoding layer and must be rejected "
                            + "regardless of allowDoubleEncoding");

            assertEquals(UrlSecurityFailureType.DOUBLE_ENCODING, exception.getFailureType());
        }
    }

    @Nested
    @DisplayName("(4) SV-24: URL path decoding preserves a literal plus")
    class PathPlusSemantics {

        @Test
        @DisplayName("SV-24: /a+b is accepted and returned verbatim")
        void preservesLiteralPlusInPath() {
            Optional<String> result =
                    pipeline(SecurityConfiguration.defaults()).validate("/a+b");

            assertEquals("/a+b", result.orElseThrow(),
                    "RFC 3986 treats + as an ordinary path character; form semantics do not apply to a path");
        }

        @Test
        @DisplayName("SV-24: encoded-plus control - /search/c%2B%2B is returned as /search/c++")
        void decodesEncodedPlusInPath() {
            Optional<String> result =
                    pipeline(SecurityConfiguration.defaults()).validate("/search/c%2B%2B");

            assertEquals("/search/c++", result.orElseThrow(),
                    "%2B still decodes to + regardless of the literal-plus handling");
        }
    }

    /**
     * The protocol-handler check anchors the scheme to the start of the whole value. That anchor
     * has to be applied to the value a <em>URL parser</em> would read: a parser strips TAB, CR and
     * LF from anywhere in its input and skips leading C0 controls and spaces before it reads the
     * scheme. Those characters reach {@code PatternMatchingStage} intact for a parameter value,
     * where {@code DecodingStage} treats CR, LF and TAB as legitimate form-data content, so
     * anchoring on the raw decoded string would let one leading whitespace byte smuggle a
     * {@code javascript:} URL past both {@code strict()} and {@code paranoid()}.
     */
    @Nested
    @DisplayName("(5) the scheme anchor is applied to the value a URL parser would read")
    class SchemeAnchorParserView {

        private HttpSecurityValidator parameterPipeline(SecurityConfiguration config) {
            return PipelineFactory.createUrlParameterPipeline(config, eventCounter);
        }

        @ParameterizedTest
        @DisplayName("strict() rejects a scheme hidden behind parser-ignored leading whitespace")
        @ValueSource(strings = {
                "%09javascript%3Aalert(1)",
                "%20javascript%3Aalert(1)",
                "ja%09vascript%3Aalert(1)",
                "%09data%3Atext"})
        void strictRejectsSchemeBehindParserIgnoredWhitespace(String parameterValue) {
            HttpSecurityValidator pipeline = parameterPipeline(SecurityConfiguration.strict());

            UrlSecurityException exception = assertThrows(UrlSecurityException.class,
                    () -> pipeline.validate(parameterValue),
                    "strict() must detect '" + parameterValue + "' - a URL parser removes TAB/CR/LF "
                            + "and skips leading spaces before reading the scheme, so this IS a "
                            + "protocol-handler URL to every browser");

            assertEquals(UrlSecurityFailureType.SUSPICIOUS_PATTERN_DETECTED, exception.getFailureType());
        }

        /**
         * A scheme behind a leading CR LF. {@code strict()} no longer lets a decoded line break
         * reach {@code PatternMatchingStage} (ADR-0026), so it rejects the value one stage earlier.
         * The scheme anchor must still see through the line break for every configuration that
         * admits one, which the strict-based configuration with the carve-out re-opened shows.
         */
        @Test
        @DisplayName("a scheme behind a leading CR LF is rejected with and without the line-break carve-out")
        void schemeBehindLineBreakIsRejectedByWhicheverStageSeesItFirst() {
            String parameterValue = "%0d%0ajavascript%3Aalert(1)";
            HttpSecurityValidator strict = parameterPipeline(SecurityConfiguration.strict());
            HttpSecurityValidator strictAdmittingLineBreaks = parameterPipeline(
                    SecurityConfiguration.strict().withLineBreaksInParameterValues(true));

            assertEquals(UrlSecurityFailureType.CONTROL_CHARACTERS,
                    assertThrows(UrlSecurityException.class, () -> strict.validate(parameterValue)).getFailureType(),
                    "strict() rejects the decoded line break itself");
            assertEquals(UrlSecurityFailureType.SUSPICIOUS_PATTERN_DETECTED,
                    assertThrows(UrlSecurityException.class,
                            () -> strictAdmittingLineBreaks.validate(parameterValue)).getFailureType(),
                    "a URL parser removes CR and LF before it reads the scheme, so with the carve-out "
                            + "open this is a protocol-handler URL");
        }

        @ParameterizedTest
        @DisplayName("the parser view does not widen the anchor - a mid-value scheme still passes")
        @ValueSource(strings = {
                "report-for-data%3A2024-01-01",
                "see-file%3Athe-attached-one",
                "x%09javascript%3Anotes"})
        void anchorStaysAtTheStartOfTheParserView(String parameterValue) {
            HttpSecurityValidator pipeline = parameterPipeline(SecurityConfiguration.strict());

            assertDoesNotThrow(() -> pipeline.validate(parameterValue),
                    "'" + parameterValue + "' does not START with a scheme once the parser-ignored "
                            + "characters are removed, so the anchor must not fire on it");
        }

        @Test
        @DisplayName("the value that flows on is the caller's, not the stripped parser view")
        void returnsTheCallerValueNotTheParserView() {
            Optional<String> result =
                    parameterPipeline(SecurityConfiguration.strict()).validate("a%09b");

            assertEquals("a\tb", result.orElseThrow(),
                    "the parser view positions the anchor only - it must never replace the value");
        }
    }

    /**
     * Characterization test for a deliberate scope boundary, not an oversight.
     *
     * <p>{@code /%3Cscript%3E} decodes to {@code /<script>} and is accepted: this library validates
     * HTTP structure, and {@code <} and {@code >} carry no structural meaning in a URL path. Escaping
     * decoded content for an HTML or JavaScript context is an application-layer responsibility,
     * because only the application knows which sink the value flows into and therefore which
     * escaping applies. Rejecting it here would be a guess about a downstream context this layer
     * cannot see.</p>
     */
    @Test
    @DisplayName("scope boundary: /%3Cscript%3E is accepted - HTML escaping is an application-layer concern")
    void acceptsDecodedAngleBracketsAsApplicationLayerConcern() {
        Optional<String> result =
                pipeline(SecurityConfiguration.defaults()).validate("/%3Cscript%3E");

        assertEquals("/<script>", result.orElseThrow(),
                "Accepted by design - see this test's Javadoc for the scope boundary");
    }
}
