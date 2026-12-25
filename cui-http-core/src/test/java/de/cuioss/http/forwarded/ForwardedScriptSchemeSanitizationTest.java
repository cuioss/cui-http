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
package de.cuioss.http.forwarded;

import de.cuioss.http.security.config.SecurityConfiguration;
import de.cuioss.http.security.monitoring.SecurityEventCounter;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The resolver sanitizes with the header-value pipeline, so a {@code securityConfig} that sets
 * {@code failOnSuspiciousPatterns} drops a forwarded header whose value starts with a script
 * scheme. The pipeline judges the whole header value: the header is dropped with its later tokens.
 */
@DisplayName("ForwardedHeaderResolver: script scheme in a forwarded header")
class ForwardedScriptSchemeSanitizationTest {

    private static ResolvedForwarding resolve(SecurityConfiguration securityConfig,
            Map<String, List<String>> headers) {
        ForwardedResolverConfig config = ForwardedResolverConfig.builder()
                .trustAll(true)
                .trustedProxies(Set.of("10.0.0.0/8"))
                .securityConfig(securityConfig)
                .build();
        return new ForwardedHeaderResolver(config, new SecurityEventCounter())
                .resolve(name -> headers.getOrDefault(name, List.of()));
    }

    @Test
    @DisplayName("strict() drops the header as a whole; the default honors its nearest-hop token")
    void strictDropsTheWholeHeader() {
        Map<String, List<String>> headers = Map.of(
                "X-Forwarded-Proto", List.of("javascript:x, https"),
                "X-Forwarded-For", List.of("vbscript:x, 203.0.113.7, 10.0.0.1"));

        ResolvedForwarding underDefault = resolve(SecurityConfiguration.defaults(), headers);
        ResolvedForwarding underStrict = resolve(SecurityConfiguration.strict(), headers);

        assertAll(
                () -> assertEquals(Optional.of("https"), underDefault.scheme()),
                () -> assertEquals(Optional.of("203.0.113.7"), underDefault.clientIp()),
                () -> assertEquals(Optional.empty(), underStrict.scheme()),
                () -> assertEquals(Optional.empty(), underStrict.clientIp()));
    }

    @Test
    @DisplayName("strict() honors forwarded headers that carry no script scheme")
    void strictHonorsOrdinaryHeaders() {
        Map<String, List<String>> headers = Map.of(
                "X-Forwarded-Proto", List.of("https"),
                "X-Forwarded-Host", List.of("app.example.com"),
                "X-Forwarded-For", List.of("203.0.113.7, 10.0.0.1"));

        ResolvedForwarding resolved = resolve(SecurityConfiguration.strict(), headers);

        assertAll(
                () -> assertEquals(Optional.of("https"), resolved.scheme()),
                () -> assertEquals(Optional.of("app.example.com"), resolved.host()),
                () -> assertEquals(Optional.of("203.0.113.7"), resolved.clientIp()));
    }
}
