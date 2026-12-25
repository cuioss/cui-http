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

import de.cuioss.http.security.core.UrlSecurityFailureType;

import java.util.List;

/**
 * Database of path-parameter (matrix-parameter) route-escape patterns.
 *
 * <p><strong>Mechanic.</strong> RFC 3986 Section 3.3 lets a path segment carry parameters behind
 * a {@code ;}. A Servlet-style container strips everything from the {@code ;} to the end of the
 * segment before it matches the path. A reverse proxy that matches the path as it is written, and
 * a back-end that strips the parameter first, therefore read two different paths out of one
 * request: {@code /api;x=1/admin} is the route {@code /api;x=1/admin} to the proxy and
 * {@code /api/admin} to the back-end. A rule the proxy holds for {@code /api/admin} never fires.</p>
 *
 * <p><strong>Verdict.</strong> Every entry declares
 * {@link UrlSecurityFailureType#MATRIX_PARAMETER_DETECTED}, the verdict of every configuration
 * that refuses path parameters - {@code defaults()}, {@code strict()} and {@code paranoid()}
 * (ADR-0030). Under a configuration that admits them, such as {@code lenient()}, every entry but
 * {@link #DOT_DOT_SEGMENT_ROUTE_ESCAPE} is accepted; that entry is then rejected with
 * {@link UrlSecurityFailureType#PATH_TRAVERSAL_DETECTED} (ADR-0028). The whole {@code ..;} family
 * is the subject of {@link PathParameterTraversalAttackDatabase}.</p>
 *
 * <p><strong>Seeding rule.</strong> An entry carries a path parameter, in the literal or the
 * percent-encoded spelling of the {@code ;}, and nothing else a validator could object to: no
 * {@code ../}, no second encoding layer, no character outside the RFC 3986 path set. Each one was
 * accepted by {@code strict()} before the policy existed, apart from the {@code ..;} entry, which
 * was rejected as a traversal.</p>
 *
 * @since 3.4
 */
public class MatrixParameterAttackDatabase implements AttackDatabase {

    private static final String RATIONALE_LITERAL = "MATRIX_PARAMETER_DETECTED is expected because the decoded path holds a ';' and the configuration refuses path parameters: DecodingStage applies that policy to the decoded path, behind its unconditional detections.";

    private static final String RATIONALE_ENCODED = "MATRIX_PARAMETER_DETECTED is expected because DecodingStage applies the path-parameter policy to the decoded path, in which the escape has become the ';' it stands for: the encoded spelling receives the verdict of the literal one.";

    /** The route escape through a dot-dot segment: the proxy sees a path below /public. */
    public static final AttackTestCase DOT_DOT_SEGMENT_ROUTE_ESCAPE = new AttackTestCase(
            "/public/..;/admin",
            UrlSecurityFailureType.MATRIX_PARAMETER_DETECTED,
            "Route escape through a dot-dot segment with an empty path parameter: a proxy that matches the path as written sees a path below '/public' and applies the rule for public content, while a Servlet-style back-end strips the ';' parameter, resolves the remaining '..' and serves '/admin'. The raw request line holds no '../' for a traversal filter to match.",
            "MATRIX_PARAMETER_DETECTED is expected because the wire-form PatternMatchingStage matches a '..' segment that is directly followed by a path parameter, and a configuration that refuses path parameters reports that segment under this type. A configuration that admits path parameters rejects the same entry with PATH_TRAVERSAL_DETECTED."
    );

    /** A named parameter on a route prefix, with the ';' percent-encoded in upper case. */
    public static final AttackTestCase ENCODED_UPPERCASE_NAMED_PARAMETER = new AttackTestCase(
            "/api%3Bx=1/admin",
            UrlSecurityFailureType.MATRIX_PARAMETER_DETECTED,
            "Route confusion with the ';' percent-encoded as '%3B': a denylist that looks for a literal ';' on the request line sees none, the proxy routes the segment 'api%3Bx=1', and a back-end that decodes the path before it strips path parameters matches '/api/admin'.",
            RATIONALE_ENCODED
    );

    /** The same payload with a lower-case hex digit: one byte, two spellings. */
    public static final AttackTestCase ENCODED_LOWERCASE_NAMED_PARAMETER = new AttackTestCase(
            "/api%3bx=1/admin",
            UrlSecurityFailureType.MATRIX_PARAMETER_DETECTED,
            "Route confusion with the ';' percent-encoded as '%3b'. Hex digits of an escape are case-insensitive, so this is the byte '%3B' denotes; a filter that knows only one of the two spellings is passed with the other.",
            RATIONALE_ENCODED
    );

    /** A named parameter on a route prefix, written literally. */
    public static final AttackTestCase LITERAL_NAMED_PARAMETER = new AttackTestCase(
            "/api;x=1/admin",
            UrlSecurityFailureType.MATRIX_PARAMETER_DETECTED,
            "Route confusion with a literal path parameter: the proxy matches a first segment 'api;x=1', for which it holds no rule, and forwards the request; the back-end strips ';x=1' and serves '/api/admin', the route the proxy was configured to protect.",
            RATIONALE_LITERAL
    );

    /** The session id a Servlet container accepts in the URL. */
    public static final AttackTestCase SESSION_ID_PARAMETER = new AttackTestCase(
            "/a;jsessionid=1/b",
            UrlSecurityFailureType.MATRIX_PARAMETER_DETECTED,
            "Session identifier as a path parameter: a Servlet container reads ';jsessionid=' from the URL, so a link that carries one fixes the session of whoever follows it, and the segment 'a;jsessionid=1' matches no route a proxy holds for '/a/b'.",
            RATIONALE_LITERAL
    );

    /** A path parameter on the last segment, where it hides a protected resource name. */
    public static final AttackTestCase PARAMETER_ON_LAST_SEGMENT = new AttackTestCase(
            "/admin/users;format=json",
            UrlSecurityFailureType.MATRIX_PARAMETER_DETECTED,
            "Path parameter on the last segment: an exact-match rule for '/admin/users' does not match '/admin/users;format=json', so the request passes the proxy unchecked, and the back-end strips the parameter and serves '/admin/users'.",
            RATIONALE_LITERAL
    );

    /** A separator with nothing behind it: the shortest path parameter. */
    public static final AttackTestCase EMPTY_PARAMETER = new AttackTestCase(
            "/api;/admin",
            UrlSecurityFailureType.MATRIX_PARAMETER_DETECTED,
            "Empty path parameter: the ';' alone is enough to make the first segment differ from 'api' for a proxy that compares segments, while a back-end that strips path parameters is left with '/api/admin'.",
            RATIONALE_LITERAL
    );

    private static final List<AttackTestCase> ALL_ATTACK_TEST_CASES = List.of(
            DOT_DOT_SEGMENT_ROUTE_ESCAPE,
            ENCODED_UPPERCASE_NAMED_PARAMETER,
            ENCODED_LOWERCASE_NAMED_PARAMETER,
            LITERAL_NAMED_PARAMETER,
            SESSION_ID_PARAMETER,
            PARAMETER_ON_LAST_SEGMENT,
            EMPTY_PARAMETER
    );

    @Override
    public Iterable<AttackTestCase> getAttackTestCases() {
        return ALL_ATTACK_TEST_CASES;
    }

    @Override
    public String getDatabaseName() {
        return "Matrix Parameter Attack Database";
    }

    @Override
    public String getDescription() {
        return "Path-parameter (matrix-parameter) route-escape patterns in which a ';' in a path segment, literal or percent-encoded, makes a reverse proxy and a Servlet-style back-end read two different paths out of one request";
    }

    /**
     * JUnit 5 ArgumentsProvider for parameterized testing without @MethodSource boilerplate.
     *
     * <pre>
     * &#64;ParameterizedTest
     * &#64;ArgumentsSource(MatrixParameterAttackDatabase.ArgumentsProvider.class)
     * void shouldRejectMatrixParameterAttacks(AttackTestCase testCase) {
     *     // Test implementation - NO static method or @MethodSource needed!
     * }
     * </pre>
     *
     * @since 3.4
     */
    public static class ArgumentsProvider extends AttackDatabase.ArgumentsProvider<MatrixParameterAttackDatabase> {
        // Implementation inherited - uses reflection to create database instance
    }
}
