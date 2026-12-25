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
package de.cuioss.http.security.validation;

import de.cuioss.http.security.core.UrlSecurityFailureType;
import de.cuioss.http.security.core.ValidationType;
import de.cuioss.http.security.exceptions.UrlSecurityException;
import de.cuioss.test.generator.Generators;
import de.cuioss.test.generator.TypedGenerator;
import de.cuioss.test.generator.junit.EnableGeneratorController;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Locale;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * {@link AllowBlockListStage} compares a header name in its folded form, and only a header name.
 */
@EnableGeneratorController
@DisplayName("AllowBlockListStage: folded header names")
class AllowBlockListStageHeaderNameFoldTest {

    private static final TypedGenerator<String> WORDS = Generators.letterStrings(1, 12);

    @ParameterizedTest(name = "blocks {0}")
    @ValueSource(strings = {"X_User_Id", "x-user_id", "X-USER-ID", "x_user-id", "X-User-Id"})
    @DisplayName("a blocked X-User-Id blocks every spelling, and names the spelling that was sent")
    void blocksEverySpelling(String spelling) {
        var stage = new AllowBlockListStage(Set.of(), Set.of("X-User-Id"), ValidationType.HEADER_NAME);

        UrlSecurityException exception = assertThrows(UrlSecurityException.class, () -> stage.validate(spelling));

        assertAll(
                () -> assertEquals(UrlSecurityFailureType.INVALID_INPUT, exception.getFailureType()),
                () -> assertEquals(spelling, exception.getOriginalInput()),
                () -> assertEquals(Optional.of("Value '" + spelling + "' is block-listed"), exception.getDetail()));
    }

    @Test
    @DisplayName("a blocked name leaves a longer and a shorter name alone")
    void acceptsAnotherName() {
        var stage = new AllowBlockListStage(Set.of(), Set.of("X-User-Id"), ValidationType.HEADER_NAME);

        assertAll(
                () -> assertEquals(Optional.of("X-User-Ident"), stage.validate("X-User-Ident")),
                () -> assertEquals(Optional.of("X-User-I"), stage.validate("X-User-I")),
                () -> assertEquals(Optional.of("XUserId"), stage.validate("XUserId")));
    }

    @Test
    @DisplayName("the underscore spelling of a generated blocked name is blocked, and returned unchanged when allowed")
    void foldsGeneratedNames() {
        String first = WORDS.next();
        String second = WORDS.next();
        String hyphen = first + "-" + second;
        String underscore = first.toUpperCase(Locale.ROOT) + "_" + second;

        var blocking = new AllowBlockListStage(Set.of(), Set.of(hyphen), ValidationType.HEADER_NAME);
        var allowing = new AllowBlockListStage(Set.of(hyphen), Set.of(), ValidationType.HEADER_NAME);

        assertAll(
                () -> assertThrows(UrlSecurityException.class, () -> blocking.validate(underscore)),
                () -> assertEquals(Optional.of(underscore), allowing.validate(underscore),
                        "the fold is the comparison key; the name flows on as it was sent"));
    }

    @Test
    @DisplayName("an entry written with an underscore is the hyphen entry")
    void foldsTheEntries() {
        var stage = new AllowBlockListStage(Set.of(), Set.of("X_Debug_Token"), ValidationType.HEADER_NAME);

        assertAll(
                () -> assertThrows(UrlSecurityException.class, () -> stage.validate("X-Debug-Token")),
                () -> assertEquals(stage,
                        new AllowBlockListStage(Set.of(), Set.of("x-debug-token"), ValidationType.HEADER_NAME),
                        "two spellings of one entry configure the same stage"));
    }

    /**
     * A non-ASCII look-alike is not the ASCII name: the Kelvin sign lowercases to {@code k} under
     * Unicode rules, and an allow-list must not admit it as {@code X-Key}.
     */
    @Test
    @DisplayName("a non-ASCII look-alike of an allowed name is not admitted")
    void foldsAsciiOnly() {
        var stage = new AllowBlockListStage(Set.of("X-Key"), Set.of(), ValidationType.HEADER_NAME);
        String kelvin = "X-" + Character.toString(0x212A) + "ey";

        assertAll(
                () -> assertEquals(Optional.of("x_key"), stage.validate("x_key")),
                () -> assertThrows(UrlSecurityException.class, () -> stage.validate(kelvin)));
    }

    @Test
    @DisplayName("a content type and any other whole value keep '_' and '-' apart")
    void foldsHeaderNamesOnly() {
        var contentTypes = new AllowBlockListStage(Set.of(), Set.of("application/x-foo"),
                ValidationType.HEADER_VALUE, true);
        var wholeValues = new AllowBlockListStage(Set.of(), Set.of("no-cache"), ValidationType.HEADER_VALUE);
        var mediaTypeNames = new AllowBlockListStage(Set.of(), Set.of("x-foo"), ValidationType.HEADER_NAME, true);

        assertAll(
                () -> assertEquals(Optional.of("application/x_foo"), contentTypes.validate("application/x_foo")),
                () -> assertThrows(UrlSecurityException.class, () -> contentTypes.validate("Application/X-Foo")),
                () -> assertEquals(Optional.of("no_cache"), wholeValues.validate("no_cache")),
                () -> assertThrows(UrlSecurityException.class, () -> wholeValues.validate("No-Cache")),
                () -> assertEquals(Optional.of("x_foo"), mediaTypeNames.validate("x_foo"),
                        "media-type isolation, where a caller asks for it, is not combined with the fold"));
    }
}
