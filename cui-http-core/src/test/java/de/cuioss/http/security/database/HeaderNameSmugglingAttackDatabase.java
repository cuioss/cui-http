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
import java.util.Set;

/**
 * Database of header-name smuggling attacks: underscore spellings of header names a proxy
 * manages.
 *
 * <p>Many upstream stacks - CGI, WSGI, PHP and the servers that build their environment - read
 * {@code _} and {@code -} in a header name as one character. A proxy that sets or strips an
 * identity header by its exact name therefore leaves the underscore spelling to the client, and
 * the upstream reads the client's value beside the proxy's, or instead of it. Every entry is such
 * a spelling of one of the {@link #managedHeaderNames() managed names}: the forwarded family,
 * {@code X-User-Id}, {@code X-HTTP-Method-Override} and their kin.</p>
 *
 * <h3>Required configuration</h3>
 * <p>An entry is a well-formed RFC 9110 token, and a header-name pipeline without lists accepts
 * it. It is an attack against a configuration that names the hyphen spelling: with the
 * {@link #managedHeaderNames() managed names} as {@code blockedHeaderNames}, the pipeline
 * refuses every entry with {@code INVALID_INPUT}, because the header-name lists compare the
 * folded name ({@code HeaderNameFold}). The underscore is the <em>only</em> rejectable property
 * of an entry: none carries a character outside the token set.</p>
 *
 * <h3>Attack Categories</h3>
 * <ul>
 *   <li><strong>Forwarded-family smuggling</strong> - client IP, host, scheme, port and prefix</li>
 *   <li><strong>Identity smuggling</strong> - user, remote user and tenant headers</li>
 *   <li><strong>Method and URL override</strong> - {@code X-HTTP-Method-Override},
 *       {@code X-Original-URL}</li>
 *   <li><strong>Spelling variants</strong> - every separator or only some as an underscore, in
 *       the declared, lower or upper letter case</li>
 * </ul>
 *
 * <h3>Not in this database</h3>
 * <p>The managed name in another letter case alone ({@code x-user-id}). A header name is
 * case-insensitive, so that is the managed name itself, which every case-insensitive comparison
 * already finds.</p>
 *
 * <h3>Security Standards</h3>
 * <ul>
 *   <li><strong>RFC 9110, Section 5.1</strong> - field names are case-insensitive tokens</li>
 *   <li><strong>RFC 3875, Section 4.1.18</strong> - CGI maps a header name to a meta-variable by
 *       replacing {@code -} with {@code _}</li>
 *   <li><strong>CWE-644</strong> - Improper Neutralization of HTTP Headers for Scripting Syntax</li>
 *   <li><strong>CWE-290</strong> - Authentication Bypass by Spoofing</li>
 * </ul>
 *
 * @since 3.4
 */
public class HeaderNameSmugglingAttackDatabase implements AttackDatabase {

    private static final Set<String> MANAGED_HEADER_NAMES = Set.of(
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
            "X-Tenant-Id"
    );

    public static final AttackTestCase X_FORWARDED_FOR_UNDERSCORE = new AttackTestCase(
            "X_Forwarded_For",
            UrlSecurityFailureType.INVALID_INPUT,
            "Client-IP smuggling. A proxy that sets or strips X-Forwarded-For by its exact name leaves this header in the request, and a CGI, WSGI or PHP upstream reads it as HTTP_X_FORWARDED_FOR, the variable of the managed header.",
            "INVALID_INPUT is expected because the header-name lists compare the folded name: X_Forwarded_For folds to x-forwarded-for, the folded form of the blocked X-Forwarded-For."
    );

    public static final AttackTestCase X_FORWARDED_FOR_LOWER_CASE = new AttackTestCase(
            "x_forwarded_for",
            UrlSecurityFailureType.INVALID_INPUT,
            "Client-IP smuggling in lower case, the spelling HTTP/2 and HTTP/3 put on the wire.",
            "INVALID_INPUT is expected because the header-name lists compare the folded name: x_forwarded_for folds to x-forwarded-for, the folded form of the blocked X-Forwarded-For."
    );

    public static final AttackTestCase X_FORWARDED_FOR_MIXED_SEPARATORS = new AttackTestCase(
            "X-Forwarded_For",
            UrlSecurityFailureType.INVALID_INPUT,
            "Client-IP smuggling with one hyphen kept, which defeats a filter that looks for the all-underscore spelling only.",
            "INVALID_INPUT is expected because the header-name lists compare the folded name: X-Forwarded_For folds to x-forwarded-for, the folded form of the blocked X-Forwarded-For."
    );

    public static final AttackTestCase X_FORWARDED_HOST_UNDERSCORE = new AttackTestCase(
            "X_Forwarded_Host",
            UrlSecurityFailureType.INVALID_INPUT,
            "Host smuggling. The upstream builds absolute links and redirects from the forwarded host, so the client's value poisons them.",
            "INVALID_INPUT is expected because the header-name lists compare the folded name: X_Forwarded_Host folds to x-forwarded-host, the folded form of the blocked X-Forwarded-Host."
    );

    public static final AttackTestCase X_FORWARDED_PROTO_UNDERSCORE = new AttackTestCase(
            "X_Forwarded_Proto",
            UrlSecurityFailureType.INVALID_INPUT,
            "Scheme smuggling. An upstream that reads the forwarded scheme treats a cleartext request as secure.",
            "INVALID_INPUT is expected because the header-name lists compare the folded name: X_Forwarded_Proto folds to x-forwarded-proto, the folded form of the blocked X-Forwarded-Proto."
    );

    public static final AttackTestCase X_FORWARDED_PORT_UPPER_CASE = new AttackTestCase(
            "X_FORWARDED_PORT",
            UrlSecurityFailureType.INVALID_INPUT,
            "Port smuggling in upper case with underscores, the exact name of the CGI variable without its HTTP_ prefix.",
            "INVALID_INPUT is expected because the header-name lists compare the folded name: X_FORWARDED_PORT folds to x-forwarded-port, the folded form of the blocked X-Forwarded-Port."
    );

    public static final AttackTestCase X_FORWARDED_PREFIX_UNDERSCORE = new AttackTestCase(
            "X_Forwarded_Prefix",
            UrlSecurityFailureType.INVALID_INPUT,
            "Context-path smuggling. The upstream prepends the forwarded prefix to the links it generates.",
            "INVALID_INPUT is expected because the header-name lists compare the folded name: X_Forwarded_Prefix folds to x-forwarded-prefix, the folded form of the blocked X-Forwarded-Prefix."
    );

    public static final AttackTestCase X_USER_ID_UNDERSCORE = new AttackTestCase(
            "X_User_Id",
            UrlSecurityFailureType.INVALID_INPUT,
            "Identity smuggling. The gateway writes the authenticated user into X-User-Id; the upstream reads the client's underscore spelling beside it, or instead of it.",
            "INVALID_INPUT is expected because the header-name lists compare the folded name: X_User_Id folds to x-user-id, the folded form of the blocked X-User-Id."
    );

    public static final AttackTestCase X_USER_ID_MIXED_SEPARATORS = new AttackTestCase(
            "x-user_id",
            UrlSecurityFailureType.INVALID_INPUT,
            "Identity smuggling in lower case with one hyphen kept.",
            "INVALID_INPUT is expected because the header-name lists compare the folded name: x-user_id folds to x-user-id, the folded form of the blocked X-User-Id."
    );

    public static final AttackTestCase X_USER_ID_LEADING_UNDERSCORE = new AttackTestCase(
            "x_user-id",
            UrlSecurityFailureType.INVALID_INPUT,
            "Identity smuggling in lower case with the first separator written as an underscore.",
            "INVALID_INPUT is expected because the header-name lists compare the folded name: x_user-id folds to x-user-id, the folded form of the blocked X-User-Id."
    );

    public static final AttackTestCase X_HTTP_METHOD_OVERRIDE_LOWER_CASE = new AttackTestCase(
            "x_http_method_override",
            UrlSecurityFailureType.INVALID_INPUT,
            "Method-override smuggling. An upstream that honours the override executes a DELETE or PUT the gateway authorized as a POST.",
            "INVALID_INPUT is expected because the header-name lists compare the folded name: x_http_method_override folds to x-http-method-override, the folded form of the blocked X-HTTP-Method-Override."
    );

    public static final AttackTestCase X_HTTP_METHOD_OVERRIDE_UNDERSCORE = new AttackTestCase(
            "X_HTTP_Method_Override",
            UrlSecurityFailureType.INVALID_INPUT,
            "Method-override smuggling in the declared letter case.",
            "INVALID_INPUT is expected because the header-name lists compare the folded name: X_HTTP_Method_Override folds to x-http-method-override, the folded form of the blocked X-HTTP-Method-Override."
    );

    public static final AttackTestCase X_REAL_IP_UNDERSCORE = new AttackTestCase(
            "X_Real_IP",
            UrlSecurityFailureType.INVALID_INPUT,
            "Client-IP smuggling through the single-address header nginx deployments manage.",
            "INVALID_INPUT is expected because the header-name lists compare the folded name: X_Real_IP folds to x-real-ip, the folded form of the blocked X-Real-IP."
    );

    public static final AttackTestCase X_ORIGINAL_URL_UNDERSCORE = new AttackTestCase(
            "X_Original_URL",
            UrlSecurityFailureType.INVALID_INPUT,
            "URL-override smuggling. An upstream that routes on the original URL serves a path the gateway never authorized.",
            "INVALID_INPUT is expected because the header-name lists compare the folded name: X_Original_URL folds to x-original-url, the folded form of the blocked X-Original-URL."
    );

    public static final AttackTestCase X_REMOTE_USER_UNDERSCORE = new AttackTestCase(
            "X_Remote_User",
            UrlSecurityFailureType.INVALID_INPUT,
            "Identity smuggling through the header a pre-authenticating proxy asserts the user in.",
            "INVALID_INPUT is expected because the header-name lists compare the folded name: X_Remote_User folds to x-remote-user, the folded form of the blocked X-Remote-User."
    );

    public static final AttackTestCase X_TENANT_ID_UNDERSCORE = new AttackTestCase(
            "X_Tenant_Id",
            UrlSecurityFailureType.INVALID_INPUT,
            "Tenant smuggling. The operator sets the tenant; the client's underscore spelling names another one.",
            "INVALID_INPUT is expected because the header-name lists compare the folded name: X_Tenant_Id folds to x-tenant-id, the folded form of the blocked X-Tenant-Id."
    );

    private static final List<AttackTestCase> ALL_ATTACK_TEST_CASES = List.of(
            X_FORWARDED_FOR_UNDERSCORE,
            X_FORWARDED_FOR_LOWER_CASE,
            X_FORWARDED_FOR_MIXED_SEPARATORS,
            X_FORWARDED_HOST_UNDERSCORE,
            X_FORWARDED_PROTO_UNDERSCORE,
            X_FORWARDED_PORT_UPPER_CASE,
            X_FORWARDED_PREFIX_UNDERSCORE,
            X_USER_ID_UNDERSCORE,
            X_USER_ID_MIXED_SEPARATORS,
            X_USER_ID_LEADING_UNDERSCORE,
            X_HTTP_METHOD_OVERRIDE_LOWER_CASE,
            X_HTTP_METHOD_OVERRIDE_UNDERSCORE,
            X_REAL_IP_UNDERSCORE,
            X_ORIGINAL_URL_UNDERSCORE,
            X_REMOTE_USER_UNDERSCORE,
            X_TENANT_ID_UNDERSCORE
    );

    /**
     * The hyphen spellings the entries are underscore spellings of. A pipeline refuses the entries
     * only where its {@code blockedHeaderNames} name these headers.
     *
     * @return the managed header names, in their canonical hyphen spelling
     */
    public static Set<String> managedHeaderNames() {
        return MANAGED_HEADER_NAMES;
    }

    @Override
    public Iterable<AttackTestCase> getAttackTestCases() {
        return ALL_ATTACK_TEST_CASES;
    }

    @Override
    public String getDatabaseName() {
        return "Header Name Smuggling Attack Database";
    }

    @Override
    public String getDescription() {
        return "Database of header-name smuggling attacks: underscore spellings of the forwarded family, identity headers and override headers a proxy manages";
    }

    /**
     * JUnit 5 ArgumentsProvider for parameterized testing without a {@code @MethodSource} method.
     *
     * @since 3.4
     */
    public static class ArgumentsProvider extends AttackDatabase.ArgumentsProvider<HeaderNameSmugglingAttackDatabase> {
        // Implementation inherited - uses reflection to create database instance
    }
}
