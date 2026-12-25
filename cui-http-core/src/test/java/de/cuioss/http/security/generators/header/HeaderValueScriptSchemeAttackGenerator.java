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

import de.cuioss.http.security.config.SecurityDefaults;
import de.cuioss.test.generator.Generators;
import de.cuioss.test.generator.TypedGenerator;

import java.util.List;

/**
 * Generator for header values that start with a script scheme.
 *
 * <p>Every value is a {@code javascript:} or {@code vbscript:} URI as a URL parser reads it: the
 * scheme in any mix of letter case, optionally behind leading spaces and tabs, followed by a
 * payload of visible ASCII. No request header carries such a URI as its value, so it is the one
 * pattern decidable from a header value alone.</p>
 *
 * <p>The header-value pipeline refuses a value with {@code SUSPICIOUS_PATTERN_DETECTED} where
 * {@code failOnSuspiciousPatterns} is set - under {@code strict()} and {@code paranoid()} - and
 * accepts it under {@code defaults()} and {@code lenient()}. The scheme is the only rejectable
 * property of a value: it carries no line break, no other control character and no character
 * outside ASCII.</p>
 *
 * <p>FRAMEWORK COMPLIANT: Uses seed-based generation without internal state.</p>
 */
public class HeaderValueScriptSchemeAttackGenerator implements TypedGenerator<String> {

    /** The enforced schemes, sorted so that a seed selects the same scheme on every run. */
    private static final List<String> SCHEMES =
            SecurityDefaults.HEADER_VALUE_SCRIPT_SCHEMES.stream().sorted().toList();

    /** No leading whitespace in half of the values, a space, a tab or a run of both in the rest. */
    private static final List<String> LEADING_WHITESPACE = List.of("", "", "", " ", "\t", " \t ");

    private static final List<String> PAYLOADS = List.of(
            "alert(1)", "alert(document.cookie)", "msgbox(1)", "void(0)", "//example.com/alert(1)",
            "window.location='https://example.com'", "");

    private final TypedGenerator<Integer> schemeSelector = Generators.integers(0, SCHEMES.size() - 1);
    private final TypedGenerator<Integer> leadingWhitespaceSelector =
            Generators.integers(0, LEADING_WHITESPACE.size() - 1);
    private final TypedGenerator<Integer> payloadSelector = Generators.integers(0, PAYLOADS.size() - 1);
    private final TypedGenerator<String> suffixGenerator = Generators.letterStrings(0, 12);
    private final TypedGenerator<Boolean> upperCaseSelector = Generators.booleans();

    @Override
    public String next() {
        return LEADING_WHITESPACE.get(leadingWhitespaceSelector.next())
                + withMixedLetterCase(SCHEMES.get(schemeSelector.next()))
                + PAYLOADS.get(payloadSelector.next())
                + suffixGenerator.next();
    }

    private String withMixedLetterCase(String scheme) {
        StringBuilder mixed = new StringBuilder(scheme.length());
        for (int i = 0; i < scheme.length(); i++) {
            char character = scheme.charAt(i);
            mixed.append(upperCaseSelector.next() ? Character.toUpperCase(character) : character);
        }
        return mixed.toString();
    }

    @Override
    public Class<String> getType() {
        return String.class;
    }
}
