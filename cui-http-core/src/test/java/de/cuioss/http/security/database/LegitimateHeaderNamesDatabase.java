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
package de.cuioss.http.security.database;

import java.util.List;

/**
 * Database of legitimate HTTP header names that must be accepted by a header-name pipeline that
 * blocks the managed identity headers.
 *
 * <p>The header-name lists compare the folded name, in which {@code _} and {@code -} are one
 * character, so a blocked {@code X-User-Id} also refuses {@code X_User_Id}. This database is
 * the counterpart of {@link HeaderNameSmugglingAttackDatabase}: names that resemble a managed
 * name - a prefix of it, an extension of it, the same letters with another separator - and fold
 * to none of them. A pipeline whose {@code blockedHeaderNames} are
 * {@link HeaderNameSmugglingAttackDatabase#managedHeaderNames()} accepts every entry.</p>
 *
 * <h3>Coverage Areas</h3>
 * <ul>
 *   <li><strong>Neighbours of a managed name</strong> - prefix, extension, further segment</li>
 *   <li><strong>Other separators</strong> - no separator, a dot</li>
 *   <li><strong>Unmanaged underscore names</strong> - an underscore alone refuses nothing</li>
 *   <li><strong>Standard headers</strong> - names no managed name folds to</li>
 * </ul>
 *
 * @since 3.4
 */
public class LegitimateHeaderNamesDatabase implements LegitimatePatternDatabase {

    public static final LegitimateTestCase X_USER_IDENT = new LegitimateTestCase(
            "X-User-Ident",
            "Name that extends the managed X-User-Id by further letters",
            "The folded name x-user-ident is longer than x-user-id; the lists compare whole names, not prefixes"
    );

    public static final LegitimateTestCase X_USER = new LegitimateTestCase(
            "X-User",
            "Name that is a prefix of the managed X-User-Id",
            "The folded name x-user is shorter than x-user-id"
    );

    public static final LegitimateTestCase X_USER_ID_WITHOUT_SEPARATORS = new LegitimateTestCase(
            "XUserId",
            "Name without any separator",
            "The fold reads _ as -; it does not remove a separator, so xuserid is another name than x-user-id"
    );

    public static final LegitimateTestCase X_USER_ID_WITH_DOTS = new LegitimateTestCase(
            "X.User.Id",
            "Name with dots where the managed name has hyphens",
            "The fold covers _ and - only, so a dot is outside it and the name is not the managed one to the lists"
    );

    public static final LegitimateTestCase X_USER_ID_SUFFIXED = new LegitimateTestCase(
            "X-User-Id-2",
            "Name that appends a segment to the managed name",
            "A further segment makes it another name"
    );

    public static final LegitimateTestCase X_FORWARDED_SERVER = new LegitimateTestCase(
            "X-Forwarded-Server",
            "Forwarded-style header that is not among the managed names",
            "Sharing the X-Forwarded- prefix with managed names does not make a name managed"
    );

    public static final LegitimateTestCase X_FORWARDED_FOR_SUFFIXED = new LegitimateTestCase(
            "X_Forwarded_For_Original",
            "Underscore name that extends a managed name",
            "x-forwarded-for-original folds to no managed name"
    );

    public static final LegitimateTestCase X_REQUEST_ID_UNDERSCORE = new LegitimateTestCase(
            "X_Request_Id",
            "Underscore spelling of a header that is not managed",
            "An underscore is a legal token character; the name is refused only where its folded form is blocked"
    );

    public static final LegitimateTestCase ACCEPT = new LegitimateTestCase(
            "Accept",
            "Standard request header",
            "No managed name folds to accept"
    );

    public static final LegitimateTestCase CONTENT_TYPE = new LegitimateTestCase(
            "Content-Type",
            "Standard request header with a hyphen",
            "No managed name folds to content-type"
    );

    public static final LegitimateTestCase FORWARDED = new LegitimateTestCase(
            "Forwarded",
            "RFC 7239 header, which carries no separator to respell",
            "It is managed only where a configuration names it; the smuggling block-list does not"
    );

    private static final List<LegitimateTestCase> ALL_LEGITIMATE_TEST_CASES = List.of(
            X_USER_IDENT,
            X_USER,
            X_USER_ID_WITHOUT_SEPARATORS,
            X_USER_ID_WITH_DOTS,
            X_USER_ID_SUFFIXED,
            X_FORWARDED_SERVER,
            X_FORWARDED_FOR_SUFFIXED,
            X_REQUEST_ID_UNDERSCORE,
            ACCEPT,
            CONTENT_TYPE,
            FORWARDED
    );

    @Override
    public Iterable<LegitimateTestCase> getLegitimateTestCases() {
        return ALL_LEGITIMATE_TEST_CASES;
    }

    @Override
    public String getDatabaseName() {
        return "Legitimate Header Names Database";
    }

    @Override
    public String getDescription() {
        return "Database of legitimate header names that resemble a managed identity header and fold to none";
    }

    /**
     * JUnit 5 ArgumentsProvider for parameterized testing without a {@code @MethodSource} method.
     *
     * @since 3.4
     */
    public static class ArgumentsProvider extends LegitimatePatternDatabase.ArgumentsProvider<LegitimateHeaderNamesDatabase> {
        // Implementation inherited - uses reflection to create database instance
    }
}
