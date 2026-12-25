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
package de.cuioss.http.security.generators.header;

import de.cuioss.http.security.config.SecurityConfiguration;
import de.cuioss.http.security.core.UrlSecurityFailureType;
import de.cuioss.http.security.core.ValidationType;
import de.cuioss.http.security.exceptions.UrlSecurityException;
import de.cuioss.http.security.monitoring.SecurityEventCounter;
import de.cuioss.http.security.pipeline.HTTPHeaderValidationPipeline;
import de.cuioss.http.security.validation.HeaderNameFold;
import de.cuioss.test.generator.junit.EnableGeneratorController;
import de.cuioss.test.generator.junit.GeneratorSeed;
import de.cuioss.test.generator.junit.parameterized.TypeGeneratorSource;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;

import java.util.HashSet;
import java.util.Set;
import java.util.stream.Collectors;

import static de.cuioss.http.security.generators.GeneratorContractAssertions.assertPipelineAccepts;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Contract test for {@link HeaderNameSpellingAttackGenerator}.
 *
 * <p>The defining property of this generator is that every value is another spelling of one of
 * its managed header names: it folds to the managed name and differs from it in at least one
 * {@code _}. Such a value is a legitimate token on its own and an attack against a list that
 * names the hyphen spelling.</p>
 */
@EnableGeneratorController
@GeneratorSeed(4711L)
@DisplayName("HeaderNameSpellingAttackGenerator Contract Tests")
class HeaderNameSpellingAttackGeneratorTest {

    private static final int AGGREGATE_DRAWS = 2000;

    private static final Set<String> MANAGED = HeaderNameSpellingAttackGenerator.managedHeaderNames();

    @ParameterizedTest
    @TypeGeneratorSource(value = HeaderNameSpellingAttackGenerator.class, count = 200)
    @DisplayName("Every value is an underscore spelling of a managed name")
    void shouldGenerateAnotherSpellingOfAManagedName(String generatedName) {
        Set<String> foldedManaged = MANAGED.stream().map(HeaderNameFold::fold).collect(Collectors.toSet());

        assertAll(generatedName,
                () -> assertTrue(generatedName.contains("_"), "A value must carry an underscore"),
                () -> assertTrue(foldedManaged.contains(HeaderNameFold.fold(generatedName)),
                        "A value must fold to a managed name"),
                () -> assertTrue(HeaderNameFold.isOtherSpellingOfAny(MANAGED, generatedName),
                        "A value must be another spelling of a managed name, not the name itself"));
    }

    /**
     * The value is a well-formed token. A pipeline with empty lists has nothing to hold against
     * it, which is why the spelling reaches an upstream that no list protects.
     */
    @ParameterizedTest
    @TypeGeneratorSource(value = HeaderNameSpellingAttackGenerator.class, count = 200)
    @DisplayName("Every value is accepted by a header-name pipeline without lists")
    void shouldBeAWellFormedHeaderName(String generatedName) {
        assertPipelineAccepts(
                new HTTPHeaderValidationPipeline(SecurityConfiguration.strict(), new SecurityEventCounter(),
                        ValidationType.HEADER_NAME),
                generatedName);
    }

    @ParameterizedTest
    @TypeGeneratorSource(value = HeaderNameSpellingAttackGenerator.class, count = 200)
    @DisplayName("Every value is refused by a header-name pipeline that blocks the managed names")
    void shouldBeRefusedWhereTheManagedNamesAreBlocked(String generatedName) {
        SecurityEventCounter eventCounter = new SecurityEventCounter();
        HTTPHeaderValidationPipeline pipeline = new HTTPHeaderValidationPipeline(
                SecurityConfiguration.builder().blockedHeaderNames(MANAGED).build(), eventCounter,
                ValidationType.HEADER_NAME);

        UrlSecurityException exception = assertThrows(UrlSecurityException.class,
                () -> pipeline.validate(generatedName));

        assertAll(generatedName,
                () -> assertEquals(UrlSecurityFailureType.INVALID_INPUT, exception.getFailureType()),
                () -> assertEquals(generatedName, exception.getOriginalInput()),
                () -> assertEquals(1, eventCounter.getCount(UrlSecurityFailureType.INVALID_INPUT)));
    }

    @Test
    @DisplayName("Should reach the identity-header smuggling spellings and every managed name")
    void shouldReachTheSmugglingSpellings() {
        HeaderNameSpellingAttackGenerator generator = new HeaderNameSpellingAttackGenerator();
        Set<String> values = new HashSet<>();

        for (int i = 0; i < AGGREGATE_DRAWS; i++) {
            values.add(generator.next());
        }

        Set<String> spelled = values.stream().map(HeaderNameFold::fold).collect(Collectors.toSet());
        assertAll(
                () -> assertTrue(values.contains("X_Forwarded_For"), "X_Forwarded_For must be reachable"),
                () -> assertTrue(values.contains("X_User_Id"), "X_User_Id must be reachable"),
                () -> assertTrue(values.contains("x_http_method_override"),
                        "x_http_method_override must be reachable"),
                () -> assertEquals(MANAGED.stream().map(HeaderNameFold::fold).collect(Collectors.toSet()), spelled,
                        "Every managed name must be spelled within " + AGGREGATE_DRAWS + " draws"));
    }

    @Test
    @DisplayName("Should name the forwarded family and the identity headers as managed")
    void shouldExposeTheManagedNames() {
        assertAll(
                () -> assertTrue(MANAGED.containsAll(Set.of("X-Forwarded-For", "X-Forwarded-Host",
                        "X-Forwarded-Proto", "X-Forwarded-Port", "X-Forwarded-Prefix", "X-User-Id",
                        "X-HTTP-Method-Override"))),
                () -> assertTrue(MANAGED.stream().allMatch(name -> name.contains("-") && !name.contains("_")),
                        "A managed name is the hyphen spelling"));
    }

    @Test
    @DisplayName("Should return correct type")
    void shouldReturnCorrectType() {
        assertEquals(String.class, new HeaderNameSpellingAttackGenerator().getType(),
                "Generator should return String.class");
    }
}
