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

import de.cuioss.test.generator.Generators;
import de.cuioss.test.generator.TypedGenerator;

import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Generator for underscore spellings of managed HTTP header names.
 *
 * <p>Many upstream stacks read {@code _} and {@code -} in a header name as one character, so
 * {@code X_User_Id} reaches the application as {@code X-User-Id}. A component that manages a
 * header by its exact name leaves that spelling to the client. Every value of this generator is
 * such a spelling: one of the {@link #managedHeaderNames() managed names} with at least one
 * {@code -} written as {@code _}, in its declared, lower or upper letter case.</p>
 *
 * <p>The managed names are identity and routing headers a reverse proxy typically owns: the
 * forwarded family ({@code X-Forwarded-For}, {@code X-Forwarded-Host}, {@code X-Forwarded-Proto},
 * {@code X-Forwarded-Port}, {@code X-Forwarded-Prefix}), {@code X-User-Id},
 * {@code X-HTTP-Method-Override} and their kin. The literal spellings {@code X_Forwarded_For},
 * {@code X_User_Id} and {@code x_http_method_override} are among the values.</p>
 *
 * <p>A value is a well-formed RFC 9110 token, so the header-name pipeline accepts it on its own.
 * It is an attack against a block-list or a managed set that names the hyphen spelling: a
 * header-name pipeline whose {@code blockedHeaderNames} are the managed names refuses every
 * value, because the lists compare the folded name.</p>
 *
 * <p>FRAMEWORK COMPLIANT: Uses seed-based generation without internal state.</p>
 */
public class HeaderNameSpellingAttackGenerator implements TypedGenerator<String> {

    private static final List<String> MANAGED_HEADER_NAMES = List.of(
            "X-Forwarded-For",
            "X-Forwarded-Host",
            "X-Forwarded-Proto",
            "X-Forwarded-Port",
            "X-Forwarded-Prefix",
            "X-User-Id",
            "X-HTTP-Method-Override",
            "X-Real-IP",
            "X-Original-URL",
            "X-Remote-User",
            "X-Tenant-Id");

    private final TypedGenerator<Integer> nameSelector = Generators.integers(0, MANAGED_HEADER_NAMES.size() - 1);
    private final TypedGenerator<Integer> letterCaseSelector = Generators.integers(1, 3);
    private final TypedGenerator<Boolean> everySeparatorSelector = Generators.booleans();
    private final TypedGenerator<Boolean> separatorSelector = Generators.booleans();

    /**
     * The hyphen spellings this generator writes with underscores. A test blocks or manages these
     * names to see every generated value refused.
     *
     * @return the managed header names, in their canonical hyphen spelling
     */
    public static Set<String> managedHeaderNames() {
        return Set.copyOf(MANAGED_HEADER_NAMES);
    }

    @Override
    public String next() {
        String name = withLetterCase(MANAGED_HEADER_NAMES.get(nameSelector.next()));
        if (everySeparatorSelector.next()) {
            return name.replace('-', '_');
        }
        return withSomeUnderscores(name);
    }

    private String withLetterCase(String name) {
        return switch (letterCaseSelector.next()) {
            case 2 -> name.toLowerCase(Locale.ROOT);
            case 3 -> name.toUpperCase(Locale.ROOT);
            default -> name;
        };
    }

    /**
     * Writes each hyphen as an underscore or leaves it, and the first one as an underscore when
     * the draws left all of them, so that the value always differs from the managed name.
     */
    private String withSomeUnderscores(String name) {
        char[] characters = name.toCharArray();
        boolean replaced = false;
        for (int i = 0; i < characters.length; i++) {
            if (characters[i] == '-' && separatorSelector.next()) {
                characters[i] = '_';
                replaced = true;
            }
        }
        if (!replaced) {
            characters[name.indexOf('-')] = '_';
        }
        return new String(characters);
    }

    @Override
    public Class<String> getType() {
        return String.class;
    }
}
