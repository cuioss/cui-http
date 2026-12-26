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

import java.util.Collection;
import java.util.Objects;

/**
 * Folds an HTTP header name to the form in which two spellings of one name compare equal.
 *
 * <p>HTTP header names are case-insensitive, and many upstream stacks - CGI, WSGI, PHP and the
 * servers that build their environment - additionally read {@code _} and {@code -} as one
 * character: {@code X_User_Id} arrives there as the same variable as {@code X-User-Id}. A component
 * that manages a header by its exact name therefore leaves the other spelling to the client. The
 * fold closes that gap: it lowercases the ASCII letters and replaces every {@code _} with
 * {@code -}, so every spelling such a stack reads as one name has one folded form.</p>
 *
 * <p>Only ASCII letters are lowercased. A header name is an RFC 9110 token and carries no other
 * letter, and lowercasing beyond ASCII would make a non-ASCII look-alike - the Kelvin sign, which
 * Unicode lowercases to {@code k} - equal to an ASCII name it is not.</p>
 *
 * <p>The fold is a comparison key, not a validation: it accepts any string, changes no other
 * character and never throws for a non-{@code null} argument. Validate the name with the
 * header-name pipeline; fold it to compare it.</p>
 *
 * <h3>Usage Example</h3>
 * <pre>{@code
 * HeaderNameFold.fold("X_User_Id");   // "x-user-id"
 * HeaderNameFold.fold("X-USER-ID");   // "x-user-id"
 *
 * Set<String> managed = Set.of("X-User-Id", "X-Tenant");
 * HeaderNameFold.isOtherSpellingOfAny(managed, "X_User_Id");    // true  - remove it
 * HeaderNameFold.isOtherSpellingOfAny(managed, "x-user-id");    // false - the managed name itself
 * HeaderNameFold.isOtherSpellingOfAny(managed, "X-User-Ident"); // false - another name
 * }</pre>
 *
 * <p>The class is stateless and thread-safe.</p>
 *
 * @since 3.4
 */
public final class HeaderNameFold {

    private HeaderNameFold() {
    }

    /**
     * Folds a header name to its comparison form: ASCII letters in lower case, and every
     * {@code _} replaced by {@code -}. Every other character is kept as it is.
     *
     * @param headerName the header name to fold, must not be {@code null}
     * @return the folded name; {@code headerName} itself when it is already folded
     * @throws NullPointerException if {@code headerName} is {@code null}
     */
    public static String fold(String headerName) {
        Objects.requireNonNull(headerName, "headerName must not be null");
        int length = headerName.length();
        int index = 0;
        while (index < length && foldChar(headerName.charAt(index)) == headerName.charAt(index)) {
            index++;
        }
        if (index == length) {
            return headerName;
        }
        char[] folded = headerName.toCharArray();
        for (int i = index; i < length; i++) {
            folded[i] = foldChar(folded[i]);
        }
        return new String(folded);
    }

    /**
     * Reports whether two header names are spellings of one name, that is, whether their folded
     * forms are equal.
     *
     * @param first one header name, must not be {@code null}
     * @param second the other header name, must not be {@code null}
     * @return {@code true} when both names fold to the same form
     * @throws NullPointerException if either argument is {@code null}
     */
    public static boolean sameFolded(String first, String second) {
        Objects.requireNonNull(first, "first must not be null");
        Objects.requireNonNull(second, "second must not be null");
        int length = first.length();
        if (length != second.length()) {
            return false;
        }
        for (int i = 0; i < length; i++) {
            if (foldChar(first.charAt(i)) != foldChar(second.charAt(i))) {
                return false;
            }
        }
        return true;
    }

    /**
     * The collision check: reports whether an incoming header name is a <em>different spelling</em>
     * of one of the managed names.
     *
     * <p>A name is a different spelling of a managed name when both fold to the same form and the
     * two are not the same name already. Header names are case-insensitive (RFC 9110, Section 5.1),
     * so a difference in letter case alone is the managed name itself, not another spelling of it:
     * the answer is {@code true} only where a {@code _} stands for a {@code -} or the other way
     * round. That is the header a component which sets or strips the managed name by
     * case-insensitive comparison leaves in the request, and which a folding upstream then reads
     * beside, or instead of, the managed one.</p>
     *
     * <p>To match every spelling, the managed name included, compare the folded forms:
     * {@link #sameFolded(String, String)}, or {@link #fold(String)} once per managed name and a
     * set lookup of the folded incoming name. That is also the form for a hot path - this method
     * walks the managed names on every call.</p>
     *
     * @param managedNames the header names the caller manages, must not be {@code null} and must
     *        not contain {@code null}
     * @param incomingName the header name a request carries, must not be {@code null}
     * @return {@code true} when {@code incomingName} folds to the same form as a managed name
     *         and differs from every such managed name in more than letter case
     * @throws NullPointerException if an argument or a managed name is {@code null}, wherever in
     *         {@code managedNames} that name stands and whatever {@code incomingName} is
     */
    public static boolean isOtherSpellingOfAny(Collection<String> managedNames, String incomingName) {
        Objects.requireNonNull(managedNames, "managedNames must not be null");
        Objects.requireNonNull(incomingName, "incomingName must not be null");
        boolean otherSpelling = false;
        boolean managedItself = false;
        // Every managed name is read, also once the answer is known: whether a collection with a
        // null in it is rejected must not depend on where the null stands.
        for (String managed : managedNames) {
            Objects.requireNonNull(managed, "managedNames must not contain null");
            if (sameFolded(managed, incomingName)) {
                if (sameIgnoringAsciiCase(managed, incomingName)) {
                    managedItself = true;
                } else {
                    otherSpelling = true;
                }
            }
        }
        return otherSpelling && !managedItself;
    }

    /** Both names are known to have the same length and the same folded form. */
    private static boolean sameIgnoringAsciiCase(String first, String second) {
        for (int i = 0; i < first.length(); i++) {
            if (lowerAscii(first.charAt(i)) != lowerAscii(second.charAt(i))) {
                return false;
            }
        }
        return true;
    }

    private static char foldChar(char character) {
        return character == '_' ? '-' : lowerAscii(character);
    }

    private static char lowerAscii(char character) {
        return character >= 'A' && character <= 'Z' ? (char) (character + ('a' - 'A')) : character;
    }
}
