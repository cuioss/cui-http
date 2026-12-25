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
