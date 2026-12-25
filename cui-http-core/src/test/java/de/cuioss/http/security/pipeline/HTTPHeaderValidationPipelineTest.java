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
import de.cuioss.http.security.core.UrlSecurityFailureType;
import de.cuioss.http.security.core.ValidationType;
import de.cuioss.http.security.exceptions.UrlSecurityException;
import de.cuioss.http.security.generators.header.HTTPHeaderInjectionGenerator;
import de.cuioss.http.security.generators.header.InvalidHTTPHeaderNameGenerator;
import de.cuioss.http.security.generators.header.ValidHTTPHeaderNameGenerator;
import de.cuioss.http.security.generators.header.ValidHTTPHeaderValueGenerator;
import de.cuioss.http.security.monitoring.SecurityEventCounter;
import de.cuioss.test.generator.junit.EnableGeneratorController;
import de.cuioss.test.generator.junit.parameterized.TypeGeneratorSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

@EnableGeneratorController
class HTTPHeaderValidationPipelineTest {

    private SecurityConfiguration config;
    private SecurityEventCounter eventCounter;

    @BeforeEach
    void setUp() {
        config = SecurityConfiguration.defaults();
        eventCounter = new SecurityEventCounter();
    }

    @Nested
    class PipelineCreation {

        @Test
        void shouldCreatePipelineForHeaderName() {
            HTTPHeaderValidationPipeline pipeline = new HTTPHeaderValidationPipeline(config, eventCounter, ValidationType.HEADER_NAME);

            assertEquals(ValidationType.HEADER_NAME, pipeline.getValidationType());
            // 2 common stages + the header-name allow/block-list stage (F-08)
            assertEquals(3, pipeline.getStages().size());
            assertSame(eventCounter, pipeline.getEventCounter());
        }

        @Test
        void shouldCreatePipelineForHeaderValue() {
            HTTPHeaderValidationPipeline pipeline = new HTTPHeaderValidationPipeline(config, eventCounter, ValidationType.HEADER_VALUE);

            assertEquals(ValidationType.HEADER_VALUE, pipeline.getValidationType());
            assertEquals(3, pipeline.getStages().size());
            assertSame(eventCounter, pipeline.getEventCounter());
        }

        @Test
        void shouldRejectNullConfig() {
            assertThrows(NullPointerException.class, () ->
                    new HTTPHeaderValidationPipeline(null, eventCounter, ValidationType.HEADER_VALUE));
        }

        @Test
        void shouldRejectNullEventCounter() {
            assertThrows(NullPointerException.class, () ->
                    new HTTPHeaderValidationPipeline(config, null, ValidationType.HEADER_VALUE));
        }

        @Test
        void shouldRejectNullValidationType() {
            assertThrows(NullPointerException.class, () ->
                    new HTTPHeaderValidationPipeline(config, eventCounter, null));
        }

        @Test
        void shouldRejectNonHeaderValidationType() {
            assertThrows(IllegalArgumentException.class, () ->
                    new HTTPHeaderValidationPipeline(config, eventCounter, ValidationType.URL_PATH));

            assertThrows(IllegalArgumentException.class, () ->
                    new HTTPHeaderValidationPipeline(config, eventCounter, ValidationType.PARAMETER_VALUE));

            assertThrows(IllegalArgumentException.class, () ->
                    new HTTPHeaderValidationPipeline(config, eventCounter, ValidationType.BODY));
        }
    }

    @Nested
    class ValidInputHandling {

        @ParameterizedTest
        @TypeGeneratorSource(value = ValidHTTPHeaderNameGenerator.class, count = 10)
        void shouldAcceptValidHeaderNames(String validHeaderName) throws Exception {
            HTTPHeaderValidationPipeline pipeline = new HTTPHeaderValidationPipeline(config, eventCounter, ValidationType.HEADER_NAME);

            Optional<String> result = pipeline.validate(validHeaderName);
            assertTrue(result.isPresent());
            assertNotNull(result.get());
            assertEquals(validHeaderName, result.get());
        }

        @ParameterizedTest
        @TypeGeneratorSource(value = ValidHTTPHeaderValueGenerator.class, count = 10)
        void shouldAcceptValidHeaderValues(String validHeaderValue) throws Exception {
            HTTPHeaderValidationPipeline pipeline = new HTTPHeaderValidationPipeline(config, eventCounter, ValidationType.HEADER_VALUE);

            Optional<String> result = pipeline.validate(validHeaderValue);
            assertTrue(result.isPresent());
            assertNotNull(result.get());
            assertEquals(validHeaderValue, result.get());
        }

        @Test
        void shouldHandleNullInput() throws Exception {
            HTTPHeaderValidationPipeline pipeline = new HTTPHeaderValidationPipeline(config, eventCounter, ValidationType.HEADER_VALUE);

            Optional<String> result = pipeline.validate(null);
            assertEquals(Optional.empty(), result);
        }

        @Test
        void shouldHandleEmptyInput() throws Exception {
            HTTPHeaderValidationPipeline pipeline = new HTTPHeaderValidationPipeline(config, eventCounter, ValidationType.HEADER_VALUE);

            Optional<String> result = pipeline.validate("");
            assertTrue(result.isPresent());
            assertEquals("", result.get());
        }
    }

    @Nested
    class SecurityValidation {

        @ParameterizedTest
        @TypeGeneratorSource(value = HTTPHeaderInjectionGenerator.class, count = 5)
        void shouldRejectHeaderInjectionVariants(String maliciousHeader) {
            HTTPHeaderValidationPipeline pipeline = new HTTPHeaderValidationPipeline(config, eventCounter, ValidationType.HEADER_VALUE);

            assertThrows(UrlSecurityException.class, () ->
                    pipeline.validate(maliciousHeader));
        }

        @ParameterizedTest
        @TypeGeneratorSource(value = InvalidHTTPHeaderNameGenerator.class, count = 5)
        void shouldRejectInvalidHeaderNames(String maliciousHeaderName) {
            HTTPHeaderValidationPipeline pipeline = new HTTPHeaderValidationPipeline(config, eventCounter, ValidationType.HEADER_NAME);

            assertThrows(UrlSecurityException.class, () ->
                    pipeline.validate(maliciousHeaderName));
        }

        @Test
        void shouldRejectOversizedHeaderValue() {
            HTTPHeaderValidationPipeline pipeline = new HTTPHeaderValidationPipeline(config, eventCounter, ValidationType.HEADER_VALUE);

            String oversizedHeader = generateLongValue(config.maxHeaderValueLength() + 100);
            assertThrows(UrlSecurityException.class, () ->
                    pipeline.validate(oversizedHeader));
        }

        @Test
        void shouldRejectHeaderValueTooLong() {
            HTTPHeaderValidationPipeline pipeline = new HTTPHeaderValidationPipeline(config, eventCounter, ValidationType.HEADER_VALUE);

            String longHeaderValue = "Bearer " + generateLongValue(config.maxHeaderValueLength());

            UrlSecurityException exception = assertThrows(UrlSecurityException.class, () ->
                    pipeline.validate(longHeaderValue));

            assertEquals(UrlSecurityFailureType.INPUT_TOO_LONG, exception.getFailureType());
            assertEquals(ValidationType.HEADER_VALUE, exception.getValidationType());
            assertEquals(longHeaderValue, exception.getOriginalInput());
        }

        @Test
        void shouldRejectHeaderNameTooLong() {
            HTTPHeaderValidationPipeline pipeline = new HTTPHeaderValidationPipeline(config, eventCounter, ValidationType.HEADER_NAME);

            String longHeaderName = "X-Custom-" + generateRepeatedPattern("Header", config.maxHeaderNameLength() / 6);

            UrlSecurityException exception = assertThrows(UrlSecurityException.class, () ->
                    pipeline.validate(longHeaderName));

            assertEquals(UrlSecurityFailureType.INPUT_TOO_LONG, exception.getFailureType());
            assertEquals(ValidationType.HEADER_NAME, exception.getValidationType());
            assertEquals(longHeaderName, exception.getOriginalInput());
        }

        /**
         * Regression: CR/LF must be rejected in header values even under a lenient
         * configuration that allows control characters, since they enable HTTP
         * response splitting / header injection.
         */
        @Test
        void shouldRejectCrlfInHeaderValueEvenWhenControlCharsAllowed() {
            SecurityConfiguration lenient = SecurityConfiguration.lenient();
            HTTPHeaderValidationPipeline pipeline = new HTTPHeaderValidationPipeline(
                    lenient, eventCounter, ValidationType.HEADER_VALUE);

            assertThrows(UrlSecurityException.class, () ->
                    pipeline.validate("value\r\nInjected-Header: evil"));
            assertThrows(UrlSecurityException.class, () ->
                    pipeline.validate("value\rInjected"));
            assertThrows(UrlSecurityException.class, () ->
                    pipeline.validate("value\nInjected"));
        }

        @Test
        void shouldRejectCrlfInHeaderNameEvenWhenControlCharsAllowed() {
            SecurityConfiguration lenient = SecurityConfiguration.lenient();
            HTTPHeaderValidationPipeline pipeline = new HTTPHeaderValidationPipeline(
                    lenient, eventCounter, ValidationType.HEADER_NAME);

            assertThrows(UrlSecurityException.class, () ->
                    pipeline.validate("X-Name\r\nInjected"));
        }
    }

    @Nested
    class PipelineBehavior {

        @Test
        void shouldSequentiallyApplyStages() {
            HTTPHeaderValidationPipeline pipeline = new HTTPHeaderValidationPipeline(config, eventCounter, ValidationType.HEADER_VALUE);

            String problematicHeader = "Bearer " + generateRepeatedPattern("token with\r\ninjection", 1000);

            UrlSecurityException exception = assertThrows(UrlSecurityException.class, () ->
                    pipeline.validate(problematicHeader));

            assertEquals(UrlSecurityFailureType.INPUT_TOO_LONG, exception.getFailureType());
        }

        @ParameterizedTest
        @TypeGeneratorSource(value = HTTPHeaderInjectionGenerator.class, count = 10)
        void shouldRejectHeaderInjectionAttacksAndTrackEvents(String attackHeader) {
            HTTPHeaderValidationPipeline pipeline = new HTTPHeaderValidationPipeline(config, eventCounter, ValidationType.HEADER_VALUE);

            assertThrows(UrlSecurityException.class, () ->
                    pipeline.validate(attackHeader));
            assertTrue(eventCounter.getTotalCount() > 0);
        }

        @Test
        void shouldHaveCorrectEqualsAndHashCode() {
            HTTPHeaderValidationPipeline pipeline1 = new HTTPHeaderValidationPipeline(config, eventCounter, ValidationType.HEADER_VALUE);
            HTTPHeaderValidationPipeline pipeline2 = new HTTPHeaderValidationPipeline(config, eventCounter, ValidationType.HEADER_VALUE);

            assertEquals(pipeline1, pipeline2);
            assertEquals(pipeline1.hashCode(), pipeline2.hashCode());

            HTTPHeaderValidationPipeline pipeline3 = new HTTPHeaderValidationPipeline(config, eventCounter, ValidationType.HEADER_NAME);
            assertNotEquals(pipeline1, pipeline3);
        }

        @Test
        void shouldNotBeEqualWhenConfigurationDiffers() {
            HTTPHeaderValidationPipeline strict = new HTTPHeaderValidationPipeline(
                    SecurityConfiguration.strict(), eventCounter, ValidationType.HEADER_VALUE);
            HTTPHeaderValidationPipeline lenient = new HTTPHeaderValidationPipeline(
                    SecurityConfiguration.lenient(), eventCounter, ValidationType.HEADER_VALUE);

            assertNotEquals(strict, lenient,
                    "Pipelines with the same validation type but different security configurations must not compare equal");
        }

        @Test
        void shouldNotExposeConfigAccessor() {
            assertThrows(NoSuchMethodException.class,
                    () -> HTTPHeaderValidationPipeline.class.getMethod("getConfig"),
                    "The retained config must not become part of the exported public API");
        }

        @Test
        void shouldHaveCorrectToString() {
            HTTPHeaderValidationPipeline pipeline = new HTTPHeaderValidationPipeline(config, eventCounter, ValidationType.HEADER_VALUE);

            String toString = pipeline.toString();

            assertAll("Rendered pipeline carries diagnostic content, not just an identity hash",
                    () -> assertTrue(toString.contains("HTTPHeaderValidationPipeline"),
                            "Rendering must name the concrete pipeline: " + toString),
                    () -> assertTrue(toString.contains(ValidationType.HEADER_VALUE.name()),
                            "Rendering must state the validated component: " + toString),
                    () -> assertTrue(toString.contains("LengthValidationStage"),
                            "Rendering must list the composed stages: " + toString),
                    () -> assertTrue(toString.contains("CharacterValidationStage"),
                            "Rendering must list the composed stages: " + toString),
                    () -> assertFalse(toString.contains("AllowBlockListStage"),
                            "The header-value pipeline composes no allow/block-list stage, so the rendering must not claim one: " + toString));
        }

        @Test
        void shouldRenderTheHeaderNameAllowBlockListStage() {
            HTTPHeaderValidationPipeline pipeline = new HTTPHeaderValidationPipeline(config, eventCounter, ValidationType.HEADER_NAME);

            String toString = pipeline.toString();

            assertAll("The header-name pipeline renders the extra list stage that distinguishes it",
                    () -> assertTrue(toString.contains(ValidationType.HEADER_NAME.name()),
                            "Rendering must state the validated component: " + toString),
                    () -> assertTrue(toString.contains("AllowBlockListStage"),
                            "Rendering must list the header-name allow/block-list stage: " + toString));
        }

        @Test
        void shouldPreserveStageOrder() {
            HTTPHeaderValidationPipeline pipeline = new HTTPHeaderValidationPipeline(config, eventCounter, ValidationType.HEADER_VALUE);

            var stages = pipeline.getStages();
            assertEquals(3, stages.size());

            assertTrue(stages.getFirst().getClass().getSimpleName().contains("Length"));
            assertTrue(stages.get(1).getClass().getSimpleName().contains("Character"));
            assertTrue(stages.get(2).getClass().getSimpleName().contains("PatternMatching"));
        }

        @Test
        void shouldPreserveStageOrderForHeaderName() {
            HTTPHeaderValidationPipeline pipeline = new HTTPHeaderValidationPipeline(config, eventCounter, ValidationType.HEADER_NAME);

            var stages = pipeline.getStages();
            assertEquals(3, stages.size());

            assertTrue(stages.getFirst().getClass().getSimpleName().contains("Length"));
            assertTrue(stages.get(1).getClass().getSimpleName().contains("Character"));
            assertTrue(stages.get(2).getClass().getSimpleName().contains("AllowBlockList"));
        }
    }

    @Nested
    class ValidationTypeSpecific {

        @Test
        void shouldHandleDifferentValidationTypes() {
            HTTPHeaderValidationPipeline namesPipeline = new HTTPHeaderValidationPipeline(
                    config, eventCounter, ValidationType.HEADER_NAME);
            HTTPHeaderValidationPipeline valuesPipeline = new HTTPHeaderValidationPipeline(
                    config, eventCounter, ValidationType.HEADER_VALUE);

            assertEquals(ValidationType.HEADER_NAME, namesPipeline.getValidationType());
            assertEquals(ValidationType.HEADER_VALUE, valuesPipeline.getValidationType());
        }
    }

    /**
     * QI-17: Generate realistic long values instead of using .repeat().
     * Creates varied content for header validation testing.
     */
    private String generateLongValue(int length) {
        StringBuilder result = new StringBuilder();
        String[] chars = {"a", "b", "c", "d", "e", "f", "g", "h", "i", "j"};

        for (int i = 0; i < length; i++) {
            result.append(chars[i % chars.length]);
            // Add variation every 10 characters
            if (i % 10 == 9) {
                result.append(i % 10);
            }
        }
        return result.toString();
    }

    /**
     * QI-17: Generate realistic repeated patterns instead of using .repeat().
     * Creates varied repeated patterns for header testing.
     */
    private String generateRepeatedPattern(String pattern, int count) {
        StringBuilder result = new StringBuilder();
        for (int i = 0; i < count; i++) {
            result.append(pattern);
            // Add slight variation every few repetitions
            if (i % 5 == 4) {
                result.append(i % 10);
            }
        }
        return result.toString();
    }
}