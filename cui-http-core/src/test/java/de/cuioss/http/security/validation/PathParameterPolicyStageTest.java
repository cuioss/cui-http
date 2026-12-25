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
package de.cuioss.http.security.validation;

import de.cuioss.http.security.config.SecurityConfiguration;
import de.cuioss.http.security.core.UrlSecurityFailureType;
import de.cuioss.http.security.core.ValidationType;
import de.cuioss.http.security.exceptions.UrlSecurityException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

/**
 * {@link PathParameterPolicyStage} on its own: the stage reads a decoded value, so these tests
 * pass it the character and leave the escapes to the pipeline tests.
 */
@DisplayName("Path parameter policy stage (ADR-0030)")
class PathParameterPolicyStageTest {

    private final PathParameterPolicyStage refusing = new PathParameterPolicyStage(
            SecurityConfiguration.defaults(), ValidationType.URL_PATH);
    private final PathParameterPolicyStage admitting = new PathParameterPolicyStage(
            SecurityConfiguration.defaults().withPathParameters(true), ValidationType.URL_PATH);

    @ParameterizedTest
    @ValueSource(strings = {"/api;x=1/admin", "/a;jsessionid=1/b", "/api;", ";", "/admin/users;format=json"})
    @DisplayName("a semicolon in a URL path is rejected as a matrix parameter")
    void shouldRejectAPathParameter(String path) {
        UrlSecurityException exception = assertThrows(UrlSecurityException.class, () -> refusing.validate(path));

        assertAll(
                () -> assertEquals(UrlSecurityFailureType.MATRIX_PARAMETER_DETECTED, exception.getFailureType()),
                () -> assertEquals(ValidationType.URL_PATH, exception.getValidationType()),
                () -> assertEquals(path, exception.getOriginalInput()));
    }

    @Test
    @DisplayName("the detail names the position of the first semicolon")
    void shouldReportThePositionOfTheFirstSemicolon() {
        UrlSecurityException exception = assertThrows(UrlSecurityException.class,
                () -> refusing.validate("/a b;x;y"));

        assertEquals(Optional.of("Path parameter separator ';' at position 4 of the decoded URL path"),
                exception.getDetail());
    }

    @ParameterizedTest
    @ValueSource(strings = {"/api/users/42", "/files/a b%c|d/\u00FC", "/", ""})
    @DisplayName("a path without a semicolon is returned unchanged")
    void shouldReturnAPathWithoutAPathParameterUnchanged(String path) {
        assertEquals(Optional.of(path), refusing.validate(path));
    }

    @Test
    @DisplayName("a configuration that admits path parameters returns the path unchanged")
    void shouldAdmitAPathParameterWhenConfigured() {
        assertEquals(Optional.of("/api;x=1/admin"), admitting.validate("/api;x=1/admin"));
    }

    @ParameterizedTest
    @EnumSource(value = ValidationType.class, mode = EnumSource.Mode.EXCLUDE, names = "URL_PATH")
    @DisplayName("the policy applies to a URL path only")
    void shouldLeaveOtherValidationTypesAlone(ValidationType type) {
        PathParameterPolicyStage stage = new PathParameterPolicyStage(SecurityConfiguration.defaults(), type);

        assertEquals(Optional.of("text/html; charset=utf-8"), stage.validate("text/html; charset=utf-8"));
    }

    @Test
    @DisplayName("null is returned as empty")
    void shouldReturnEmptyForNull() {
        assertAll(
                () -> assertEquals(Optional.empty(), refusing.validate(null)),
                () -> assertEquals(Optional.empty(), admitting.validate(null)));
    }
}
