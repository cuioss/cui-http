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

import java.util.*;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The resolver sanitizes a forwarded value with the length and character checks alone. The
 * script-scheme check of the header-value pipeline does not run, so a {@code securityConfig} that
 * sets {@code failOnSuspiciousPatterns} resolves every field as the default does: a forwarded
 * value is a field with its own grammar, in which {@code javascript:8443} is a host with a port.
 */
@DisplayName("ForwardedHeaderResolver: no script-scheme check on a forwarded value")
class ForwardedSanitizationWithoutPatternCheckTest {

    private static final Map<String, List<String>> HEADERS = Map.of(
            "X-Forwarded-Proto", List.of("javascript:x, https"),
            "X-Forwarded-Host", List.of("javascript:8443"),
            "X-Forwarded-Prefix", List.of("javascript:app"),
            "X-Forwarded-For", List.of("vbscript:x, 203.0.113.7, 10.0.0.1"));

    private static ResolvedForwarding resolve(SecurityConfiguration securityConfig) {
        ForwardedResolverConfig config = ForwardedResolverConfig.builder()
                .trustAll(true)
                .trustedProxies(Set.of("10.0.0.0/8"))
                .allowedContextPaths(Set.of("/javascript:app"))
                .securityConfig(securityConfig)
                .build();
        return new ForwardedHeaderResolver(config, new SecurityEventCounter())
                .resolve(name -> HEADERS.getOrDefault(name, List.of()));
    }

    @Test
    @DisplayName("strict() honors an authority and a prefix that start like a script scheme")
    void strictHonorsValuesThatStartLikeAScriptScheme() {
        ResolvedForwarding resolved = resolve(SecurityConfiguration.strict());

        assertAll(
                () -> assertEquals(Optional.of("https"), resolved.scheme()),
                () -> assertEquals(Optional.of("javascript"), resolved.host()),
                () -> assertEquals(OptionalInt.of(8443), resolved.port()),
                () -> assertEquals("/javascript:app", resolved.contextPath()),
                () -> assertEquals(Optional.of("203.0.113.7"), resolved.clientIp()));
    }

    @Test
    @DisplayName("strict(), paranoid() and the default resolve the same result")
    void everyPresetResolvesTheSameResult() {
        ResolvedForwarding underDefault = resolve(SecurityConfiguration.defaults());

        assertAll(
                () -> assertEquals(underDefault, resolve(SecurityConfiguration.strict())),
                () -> assertEquals(underDefault, resolve(SecurityConfiguration.paranoid())));
    }

    @Test
    @DisplayName("strict() leaves a prefix that starts like a script scheme to the allow-list")
    void strictLeavesThePrefixToTheAllowList() {
        ForwardedResolverConfig.Builder strict = ForwardedResolverConfig.builder()
                .securityConfig(SecurityConfiguration.strict());
        ForwardedHeaderResolver allowing = new ForwardedHeaderResolver(
                strict.allowedContextPaths(Set.of("/javascript:app")).build(), new SecurityEventCounter());
        ForwardedHeaderResolver refusing = new ForwardedHeaderResolver(
                strict.allowedContextPaths(Set.of("/other")).build(), new SecurityEventCounter());

        assertAll(
                () -> assertEquals("/javascript:app",
                        allowing.resolve(name -> HEADERS.getOrDefault(name, List.of())).contextPath()),
                () -> assertEquals("",
                        refusing.resolve(name -> HEADERS.getOrDefault(name, List.of())).contextPath()));
    }
}
