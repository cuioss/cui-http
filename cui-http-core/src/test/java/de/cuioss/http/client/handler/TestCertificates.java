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
package de.cuioss.http.client.handler;

import okhttp3.tls.HeldCertificate;

import java.time.Duration;
import java.time.Instant;

/** What the certificates of the TLS tests have in common. */
final class TestCertificates {

    /** A clock that is set back between the creation of a certificate and its check stays inside. */
    private static final Duration CLOCK_TOLERANCE = Duration.ofMinutes(10);

    private TestCertificates() {
    }

    /**
     * A builder for a certificate that is valid for a day and has been for some minutes. The
     * default of the library starts the validity at this very moment.
     */
    static HeldCertificate.Builder validNow() {
        Instant now = Instant.now();
        return new HeldCertificate.Builder().validityInterval(
                now.minus(CLOCK_TOLERANCE).toEpochMilli(), now.plus(Duration.ofDays(1)).toEpochMilli());
    }
}
