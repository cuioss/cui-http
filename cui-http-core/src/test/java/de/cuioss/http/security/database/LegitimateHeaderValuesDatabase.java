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
 * Database of legitimate HTTP header values that must be accepted by the header-value pipeline
 * under every preset.
 *
 * <p>The header-value pattern check refuses one thing: a value that starts with a script scheme.
 * This database is its counterpart. It holds the everyday values of {@code Accept},
 * {@code User-Agent}, {@code Cookie}, {@code Authorization} and {@code Referer}, and the
 * values that come closest to the check without being decidable as an attack from the header
 * value alone: a scheme that is mentioned and not leading, a {@code Referer} whose query string
 * carries a script URI or a traversal sequence, and a value that is a {@code data:} or
 * {@code file:} URI.</p>
 *
 * <h3>Coverage Areas</h3>
 * <ul>
 *   <li><strong>Standard request headers</strong> - Accept, User-Agent, Cookie, Authorization,
 *       Referer</li>
 *   <li><strong>Mentioned schemes</strong> - javascript: inside a comment, a cookie value or a
 *       query string</li>
 *   <li><strong>Resource URIs</strong> - data:, file: and https: as the whole value</li>
 *   <li><strong>Path-shaped content</strong> - dot segments in a Referer</li>
 * </ul>
 *
 * <p>Every value is visible ASCII with spaces and tabs and stays within the strict header-value
 * length limit, so {@code strict()}, {@code paranoid()}, {@code lenient()} and
 * {@code defaults()} all accept it.</p>
 *
 * @since 3.4
 */
public class LegitimateHeaderValuesDatabase implements LegitimatePatternDatabase {

    public static final LegitimateTestCase ACCEPT_MEDIA_RANGES = new LegitimateTestCase(
            "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8",
            "Accept header of a browser navigation",
            "A list of media ranges with quality values is the regular content of Accept"
    );

    public static final LegitimateTestCase ACCEPT_TEXT_JAVASCRIPT = new LegitimateTestCase(
            "text/javascript, application/javascript;q=0.9",
            "Accept header of a script request",
            "The word javascript is part of a media type here; no scheme starts the value"
    );

    public static final LegitimateTestCase USER_AGENT_BROWSER = new LegitimateTestCase(
            "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Safari/537.36",
            "User-Agent of a desktop browser",
            "Product tokens with comments in parentheses are the regular content of User-Agent"
    );

    public static final LegitimateTestCase USER_AGENT_MENTIONS_SCHEME = new LegitimateTestCase(
            "ExampleBot/2.1 (+https://example.com/bot; javascript: disabled)",
            "User-Agent whose comment mentions a script scheme",
            "The scheme stands inside the value, not at its start, so the value is not a script URI"
    );

    public static final LegitimateTestCase COOKIE_PAIRS = new LegitimateTestCase(
            "sessionid=38afes7a8; theme=dark; lang=en-US",
            "Cookie header with three pairs",
            "Name-value pairs joined by a semicolon and a space are the regular content of Cookie"
    );

    public static final LegitimateTestCase COOKIE_VALUE_WITH_SCHEME_TEXT = new LegitimateTestCase(
            "theme=javascript:dark; csrftoken=abc123",
            "Cookie whose value carries the text javascript:",
            "The scheme text stands behind the cookie name, and a cookie value is opaque to the header check"
    );

    public static final LegitimateTestCase AUTHORIZATION_BEARER = new LegitimateTestCase(
            "Bearer eyJhbGciOiJSUzI1NiIsInR5cCI6IkpXVCJ9.eyJzdWIiOiIxMjM0NTY3ODkwIn0.dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk",
            "Authorization header with a bearer token",
            "A JWT is base64url text with two dots; it starts with the Bearer scheme of RFC 6750"
    );

    public static final LegitimateTestCase AUTHORIZATION_BASIC = new LegitimateTestCase(
            "Basic dXNlcjpwYXNzd29yZA==",
            "Authorization header with basic credentials",
            "Base64 credentials behind the Basic scheme of RFC 7617"
    );

    public static final LegitimateTestCase REFERER_WITH_QUERY = new LegitimateTestCase(
            "https://example.com/search?q=header+validation&page=2&lang=en",
            "Referer with a query string",
            "A Referer is an absolute URL, and its query string carries delimiters a path check would question"
    );

    public static final LegitimateTestCase REFERER_QUERY_NAMES_SCRIPT_SCHEME = new LegitimateTestCase(
            "https://example.com/login?next=javascript:alert(1)",
            "Referer whose query string carries a script URI",
            "The value is an https URL. What a parameter of the referring page held is for that page's validation, not decidable from the header value"
    );

    public static final LegitimateTestCase REFERER_WITH_DOT_SEGMENTS = new LegitimateTestCase(
            "https://example.com/docs/../guide/?file=../../notes.txt",
            "Referer with dot segments in its path and query",
            "A traversal sequence in a Referer names no resource of this server; path rules do not apply to a header value"
    );

    public static final LegitimateTestCase DATA_URI_VALUE = new LegitimateTestCase(
            "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNkYPhfDwAChwGA60e6kgAAAABJRU5ErkJggg==",
            "Application-defined header that carries an inline image as a data: URI",
            "data: names a resource. Whether it is hostile depends on the sink, which the library cannot see, so no preset refuses it for a header value"
    );

    public static final LegitimateTestCase FILE_URI_VALUE = new LegitimateTestCase(
            "file:///srv/export/report.csv",
            "Application-defined header that names a file: URI",
            "file: names a resource; the judgement belongs to the application that opens it"
    );

    public static final LegitimateTestCase HTTPS_URI_VALUE = new LegitimateTestCase(
            "https://example.com/callback",
            "Header that carries an https URL, as Origin or a callback header does",
            "http and https are in no enforced scheme set"
    );

    public static final LegitimateTestCase JAVASCRIPT_WORD_ONLY = new LegitimateTestCase(
            "javascript",
            "Header value that is the bare word javascript",
            "Without the colon the word is no scheme"
    );

    public static final LegitimateTestCase SCHEME_BEHIND_TOKEN = new LegitimateTestCase(
            "x-javascript:alert",
            "Header value whose first token ends in javascript:",
            "The value starts with x-, so a URL parser reads another scheme"
    );

    public static final LegitimateTestCase LEADING_WHITESPACE_PLAIN = new LegitimateTestCase(
            " \tgzip, deflate",
            "Accept-Encoding value behind optional whitespace",
            "Leading spaces and tabs are optional whitespace around a field value"
    );

    private static final List<LegitimateTestCase> ALL_LEGITIMATE_TEST_CASES = List.of(
            ACCEPT_MEDIA_RANGES,
            ACCEPT_TEXT_JAVASCRIPT,
            USER_AGENT_BROWSER,
            USER_AGENT_MENTIONS_SCHEME,
            COOKIE_PAIRS,
            COOKIE_VALUE_WITH_SCHEME_TEXT,
            AUTHORIZATION_BEARER,
            AUTHORIZATION_BASIC,
            REFERER_WITH_QUERY,
            REFERER_QUERY_NAMES_SCRIPT_SCHEME,
            REFERER_WITH_DOT_SEGMENTS,
            DATA_URI_VALUE,
            FILE_URI_VALUE,
            HTTPS_URI_VALUE,
            JAVASCRIPT_WORD_ONLY,
            SCHEME_BEHIND_TOKEN,
            LEADING_WHITESPACE_PLAIN
    );

    @Override
    public Iterable<LegitimateTestCase> getLegitimateTestCases() {
        return ALL_LEGITIMATE_TEST_CASES;
    }

    @Override
    public String getDatabaseName() {
        return "Legitimate Header Values Database";
    }

    @Override
    public String getDescription() {
        return "Database of legitimate header values: standard request headers, values that mention a script scheme without starting with it, and resource URIs";
    }

    /**
     * JUnit 5 ArgumentsProvider for parameterized testing without a {@code @MethodSource} method.
     *
     * @since 3.4
     */
    public static class ArgumentsProvider extends LegitimatePatternDatabase.ArgumentsProvider<LegitimateHeaderValuesDatabase> {
        // Implementation inherited - uses reflection to create database instance
    }
}
