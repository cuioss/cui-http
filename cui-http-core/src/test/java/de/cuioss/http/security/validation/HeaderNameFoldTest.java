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

import de.cuioss.test.generator.Generators;
import de.cuioss.test.generator.TypedGenerator;
import de.cuioss.test.generator.junit.EnableGeneratorController;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

@EnableGeneratorController
@DisplayName("HeaderNameFold")
class HeaderNameFoldTest {

    /** ASCII-letter words, the building blocks of a header name such as {@code X-User-Id}. */
    private static final TypedGenerator<String> WORDS = Generators.letterStrings(1, 12);

    private static String nameOf(String separator) {
        return String.join(separator, WORDS.next(), WORDS.next(), WORDS.next());
    }

    @Nested
    @DisplayName("fold")
    class Fold {

        @ParameterizedTest(name = "{0} folds to {1}")
        @CsvSource({
                "X-User-Id, x-user-id",
                "X_User_Id, x-user-id",
                "x-user_id, x-user-id",
                "X-USER-ID, x-user-id",
                "x-user-id, x-user-id",
                "X_Forwarded_For, x-forwarded-for",
                "x_http_method_override, x-http-method-override",
                "_, -",
                "Content-Type, content-type",
                "X.User.Id, x.user.id",
                "AZaz09, azaz09"})
        @DisplayName("lowercases the ASCII letters and reads '_' as '-'")
        void foldsToTheComparisonForm(String name, String folded) {
            assertEquals(folded, HeaderNameFold.fold(name));
        }

        @Test
        @DisplayName("the hyphen and the underscore spelling of a generated name fold to one form")
        void bothSeparatorsFoldToOneForm() {
            String first = WORDS.next();
            String second = WORDS.next();
            String expected = (first + "-" + second).toLowerCase(Locale.ROOT);

            assertAll(
                    () -> assertEquals(expected, HeaderNameFold.fold(first + "-" + second)),
                    () -> assertEquals(expected, HeaderNameFold.fold(first + "_" + second)),
                    () -> assertEquals(expected, HeaderNameFold.fold(first.toUpperCase(Locale.ROOT) + "_" + second)));
        }

        @Test
        @DisplayName("is idempotent, and returns an already folded name as the same instance")
        void isIdempotent() {
            String folded = HeaderNameFold.fold(nameOf("_"));

            assertSame(folded, HeaderNameFold.fold(folded));
        }

        @Test
        @DisplayName("returns the empty name unchanged")
        void keepsTheEmptyName() {
            assertEquals("", HeaderNameFold.fold(""));
        }

        /**
         * The Kelvin sign and the long s lowercase or case-fold to ASCII letters under Unicode
         * rules. The fold must not turn them into the ASCII name they resemble.
         */
        @ParameterizedTest(name = "keeps U+{0}")
        @ValueSource(ints = {0x212A, 0x017F, 0x0130, 0x00C4, 0xFF38, 0xFF3F, 0x2010})
        @DisplayName("leaves every character outside ASCII as it is")
        void foldsAsciiOnly(int codePoint) {
            String lookAlike = "X-" + Character.toString(codePoint) + "ey";

            assertAll(
                    () -> assertEquals("x-" + Character.toString(codePoint) + "ey", HeaderNameFold.fold(lookAlike)),
                    () -> assertFalse(HeaderNameFold.sameFolded(lookAlike, "X-Key")),
                    () -> assertFalse(HeaderNameFold.isOtherSpellingOfAny(Set.of("X-Key", "X-Sey", "X-Iey"),
                            lookAlike)));
        }

        @Test
        @DisplayName("rejects null")
        void rejectsNull() {
            assertThrows(NullPointerException.class, () -> HeaderNameFold.fold(null));
        }
    }

    @Nested
    @DisplayName("sameFolded")
    class SameFolded {

        @ParameterizedTest(name = "{0} and {1}: {2}")
        @CsvSource({
                "X-User-Id, X_User_Id, true",
                "X-User-Id, x-user-id, true",
                "X-User-Id, X-User-Id, true",
                "x_user-id, X-USER_ID, true",
                "X-User-Id, X-User-Ident, false",
                "X-User-Id, X-User-I, false",
                "X-User-Id, XUserId, false",
                "X-User-Id, X-User-Ie, false",
                "X-User-Id, X.User.Id, false"})
        @DisplayName("is true exactly for two spellings of one name")
        void comparesFoldedForms(String first, String second, boolean expected) {
            assertAll(
                    () -> assertEquals(expected, HeaderNameFold.sameFolded(first, second)),
                    () -> assertEquals(expected, HeaderNameFold.sameFolded(second, first)),
                    () -> assertEquals(expected, HeaderNameFold.fold(first).equals(HeaderNameFold.fold(second)),
                            "sameFolded must agree with comparing the folded forms"));
        }

        @Test
        @DisplayName("rejects null on either side")
        void rejectsNull() {
            assertAll(
                    () -> assertThrows(NullPointerException.class, () -> HeaderNameFold.sameFolded(null, "a")),
                    () -> assertThrows(NullPointerException.class, () -> HeaderNameFold.sameFolded("a", null)));
        }
    }

    @Nested
    @DisplayName("isOtherSpellingOfAny")
    class OtherSpelling {

        private static final Set<String> MANAGED = Set.of("X-User-Id", "X-Tenant", "X-Forwarded-For");

        @ParameterizedTest(name = "{0} is another spelling")
        @ValueSource(strings = {"X_User_Id", "x-user_id", "x_user-id", "X_USER_ID", "X_Forwarded_For",
                "x_forwarded-for", "X-FORWARDED_FOR"})
        @DisplayName("is true where '_' stands for '-' in a managed name")
        void findsTheUnderscoreSpelling(String incoming) {
            assertTrue(HeaderNameFold.isOtherSpellingOfAny(MANAGED, incoming));
        }

        /**
         * A header name is case-insensitive (RFC 9110, Section 5.1), so a difference in letter
         * case alone is the managed name itself: the caller's own comparison already handles it.
         */
        @ParameterizedTest(name = "{0} is the managed name itself")
        @ValueSource(strings = {"X-User-Id", "x-user-id", "X-USER-ID", "X-Tenant", "x-tenant", "X-FORWARDED-FOR"})
        @DisplayName("is false for the managed name in any letter case")
        void doesNotReportTheManagedNameItself(String incoming) {
            assertFalse(HeaderNameFold.isOtherSpellingOfAny(MANAGED, incoming));
        }

        @ParameterizedTest(name = "{0} is another name")
        @ValueSource(strings = {"X-User-Ident", "X-User", "XUserId", "X.User.Id", "Accept", "", "X_Tenant_"})
        @DisplayName("is false for a name that folds to no managed name")
        void doesNotReportAnotherName(String incoming) {
            assertFalse(HeaderNameFold.isOtherSpellingOfAny(MANAGED, incoming));
        }

        @Test
        @DisplayName("a managed name written with an underscore makes the hyphen spelling the other one")
        void isSymmetricInTheSeparator() {
            assertAll(
                    () -> assertTrue(HeaderNameFold.isOtherSpellingOfAny(List.of("X_User_Id"), "X-User-Id")),
                    () -> assertFalse(HeaderNameFold.isOtherSpellingOfAny(List.of("X_User_Id"), "x_user_id")));
        }

        @Test
        @DisplayName("is false when the incoming name is itself managed, although another managed name is its twin")
        void aManagedNameIsNeverAnotherSpelling() {
            List<String> bothSpellings = List.of("X_User_Id", "X-User-Id");

            assertAll(
                    () -> assertFalse(HeaderNameFold.isOtherSpellingOfAny(bothSpellings, "x-user-id")),
                    () -> assertFalse(HeaderNameFold.isOtherSpellingOfAny(bothSpellings.reversed(), "x-user-id")),
                    () -> assertTrue(HeaderNameFold.isOtherSpellingOfAny(bothSpellings, "X_User-Id")));
        }

        @Test
        @DisplayName("is false for an empty set of managed names")
        void nothingManaged() {
            assertFalse(HeaderNameFold.isOtherSpellingOfAny(Set.of(), nameOf("_")));
        }

        @Test
        @DisplayName("rejects a null argument and a null managed name")
        void rejectsNull() {
            List<String> withNull = Arrays.asList("X-User-Id", null);

            assertAll(
                    () -> assertThrows(NullPointerException.class,
                            () -> HeaderNameFold.isOtherSpellingOfAny(null, "a")),
                    () -> assertThrows(NullPointerException.class,
                            () -> HeaderNameFold.isOtherSpellingOfAny(MANAGED, null)),
                    () -> assertThrows(NullPointerException.class,
                            () -> HeaderNameFold.isOtherSpellingOfAny(withNull, "Accept")));
        }

        /**
         * The answer is known as soon as the incoming name is found among the managed ones. The
         * {@code null} is rejected all the same: whether a collection is accepted must not depend
         * on where in it the {@code null} stands, nor on the name that is asked for.
         */
        @ParameterizedTest(name = "a null managed name is rejected when {0} is asked for")
        @ValueSource(strings = {"x-user-id", "X-User-Id", "X_User_Id", "Accept"})
        @DisplayName("rejects a null managed name wherever it stands")
        void rejectsNullManagedNameWhereverItStands(String incoming) {
            List<String> nullLast = Arrays.asList("X-User-Id", null);
            List<String> nullFirst = Arrays.asList(null, "X-User-Id");

            assertAll(
                    () -> assertThrows(NullPointerException.class,
                            () -> HeaderNameFold.isOtherSpellingOfAny(nullLast, incoming)),
                    () -> assertThrows(NullPointerException.class,
                            () -> HeaderNameFold.isOtherSpellingOfAny(nullFirst, incoming)));
        }

        @Test
        @DisplayName("answers for the managed name itself when no managed name is null")
        void managedNameItselfAmongOthers() {
            assertFalse(HeaderNameFold.isOtherSpellingOfAny(Arrays.asList("X-User-Id", "X-Tenant"), "x-user-id"));
        }
    }
}
