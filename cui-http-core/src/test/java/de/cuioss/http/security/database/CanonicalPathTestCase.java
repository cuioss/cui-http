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

/**
 * One legitimate URL path in the three spellings a reverse proxy meets: the wire form a client
 * sent, the decoded form to route on, and the canonical wire form to forward.
 *
 * <p>The three belong together by two relations that hold for every case and that a test can
 * check without a validator: percent-decoding {@code wirePath} once and percent-decoding
 * {@code canonicalWirePath} once both yield {@code decodedPath}, apart from the dot segments and
 * empty segments a case declares in {@code wirePath}.</p>
 *
 * <h3>Usage Example</h3>
 * <p>The cases ship in the {@code generators} classifier of {@code cui-http}.
 * {@code CanonicalPathDatabase.CaseProvider} hands each of them to a parameterized test, which
 * holds a path validator of its own to all three spellings:</p>
 * <pre>
 * &#64;ParameterizedTest
 * &#64;ArgumentsSource(CanonicalPathDatabase.CaseProvider.class)
 * void shouldReturnBothForms(CanonicalPathTestCase testCase) {
 *     URLPathValidationPipeline pipeline =
 *             PipelineFactory.createCanonicalUrlPathPipeline(SecurityConfiguration.strict(), counter);
 *
 *     // The wire form a client sent: accepted, and returned in its two forms
 *     CanonicalPath path = pipeline.validateWirePath(testCase.wirePath()).orElseThrow();
 *     assertEquals(testCase.decodedPath(), path.decoded());
 *     assertEquals(testCase.canonicalWirePath(), path.wire());
 *
 *     // The same path, held decoded: the same result
 *     assertEquals(path, pipeline.validateDecodedPath(testCase.decodedPath()).orElseThrow());
 * }
 * </pre>
 * <p>A single case is a constant of the database, for a test of one spelling:</p>
 * <pre>
 * CanonicalPathTestCase testCase = CanonicalPathDatabase.SPACE_PERCENT_PIPE_UMLAUT;
 * testCase.wirePath();              // "/files/a%20b%25c%7Cd/%C3%BC"
 * testCase.decodedPath();           // "/files/a b%c|d/ü"
 * testCase.isCanonicalOnTheWire();  // true: the client sent the canonical wire form
 * </pre>
 *
 * @param wirePath the path as a client may send it: percent-encoded, not necessarily canonical
 * @param decodedPath the percent-decoded, dot-segment-normalised path
 * @param canonicalWirePath {@code decodedPath} with exactly the characters escaped that an
 *        RFC 3986 path segment does not admit, as UTF-8 with upper-case hex digits
 * @param description what the case holds
 * @param acceptanceRationale why the path is legitimate and must be accepted in both spellings
 * @since 3.4
 */
public record CanonicalPathTestCase(
String wirePath,
String decodedPath,
String canonicalWirePath,
String description,
String acceptanceRationale) {

    /**
     * Whether the wire form a client sent is already the canonical one.
     *
     * @return {@code true} if {@code wirePath} equals {@code canonicalWirePath}
     */
    public boolean isCanonicalOnTheWire() {
        return wirePath.equals(canonicalWirePath);
    }

    @Override
    public String toString() {
        return "CanonicalPathTestCase[wire='%s', decoded='%s']".formatted(wirePath, decodedPath);
    }
}
