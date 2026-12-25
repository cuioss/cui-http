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
package de.cuioss.http.security.data;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class CanonicalPathTest {

    private static final String DECODED = "/files/a b";
    private static final String WIRE = "/files/a%20b";

    @Test
    void shouldExposeBothForms() {
        CanonicalPath path = new CanonicalPath(DECODED, WIRE);

        assertEquals(DECODED, path.decoded());
        assertEquals(WIRE, path.wire());
    }

    @Test
    void shouldRejectNullForms() {
        assertThrows(NullPointerException.class, () -> new CanonicalPath(null, WIRE));
        assertThrows(NullPointerException.class, () -> new CanonicalPath(DECODED, null));
    }

    @Test
    void shouldCompareByBothForms() {
        CanonicalPath path = new CanonicalPath(DECODED, WIRE);

        assertEquals(new CanonicalPath(DECODED, WIRE), path);
        assertEquals(new CanonicalPath(DECODED, WIRE).hashCode(), path.hashCode());
        assertNotEquals(new CanonicalPath(DECODED, "/files/a+b"), path);
        assertNotEquals(new CanonicalPath("/files/a  b", WIRE), path);
    }

    @Test
    void shouldNameBothFormsInItsTextForm() {
        String text = new CanonicalPath(DECODED, WIRE).toString();

        assertTrue(text.contains(DECODED), text);
        assertTrue(text.contains(WIRE), text);
    }
}
