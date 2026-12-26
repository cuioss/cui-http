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
import de.cuioss.http.security.core.HttpSecurityValidator;
import de.cuioss.http.security.core.UrlSecurityFailureType;
import de.cuioss.http.security.core.ValidationType;
import de.cuioss.http.security.exceptions.UrlSecurityException;
import org.jspecify.annotations.Nullable;

import java.util.Optional;

/**
 * Path-parameter policy stage: rejects a path parameter (matrix parameter) in a URL path unless
 * the configuration admits it (ADR-0030).
 *
 * <p>RFC 3986 Section 3.3 lets a path segment carry parameters behind a {@code ;}. A
 * Servlet-style container strips everything from the {@code ;} to the end of the segment before
 * it matches the path, so it serves {@code /api/admin} for {@code /api;x=1/admin}, while a
 * component that matches the path as written sees a first segment {@code api;x=1}. A
 * configuration that refuses path parameters ({@link SecurityConfiguration#allowPathParameters()}
 * is {@code false}) therefore rejects a {@code ;} in the path with
 * {@link UrlSecurityFailureType#MATRIX_PARAMETER_DETECTED}.</p>
 *
 * <h3>Position in the pipeline</h3>
 * <p>The stage expects the <em>decoded</em> path. {@code URLPathValidationPipeline} applies it
 * to the result of its stages, behind all of them. Two properties follow from that position:</p>
 * <ul>
 *   <li>The literal {@code ;} and its escapes {@code %3B} and {@code %3b} receive one verdict,
 *       because decoding has turned each spelling into the character before this stage reads
 *       the value (ADR-0017).</li>
 *   <li>Every detection of the stages before it keeps its own, more specific failure type - a
 *       traversal, a null byte, a line break, a second encoding layer, a protocol-handler scheme,
 *       a configured block-list entry - whether the {@code ;} next to it is literal or
 *       encoded. The exception is a {@code ..} segment that carries a path parameter
 *       ({@code /..;/}): {@code PatternMatchingStage} detects it and, for a URL path under a
 *       configuration that refuses path parameters, reports it with this stage's type
 *       {@code MATRIX_PARAMETER_DETECTED} instead of {@code PATH_TRAVERSAL_DETECTED}
 *       (ADR-0030).</li>
 * </ul>
 *
 * <h3>Scope</h3>
 * <p>The policy applies to {@link ValidationType#URL_PATH} only. For every other type the stage
 * returns its input unchanged: a semicolon in a parameter value, a header or a cookie has the
 * rules of that component. A {@code ..} segment that carries a path parameter is not this
 * stage's subject; {@code PatternMatchingStage} rejects it under every configuration
 * (ADR-0028).</p>
 *
 * <h3>Usage</h3>
 * <pre>
 * PathParameterPolicyStage stage = new PathParameterPolicyStage(
 *         SecurityConfiguration.defaults(), ValidationType.URL_PATH);
 *
 * stage.validate("/api/users/42");    // Optional.of("/api/users/42")
 * stage.validate("/api;x=1/admin");   // throws, MATRIX_PARAMETER_DETECTED
 * </pre>
 *
 * @param config the configuration that carries the policy
 * @param validationType the component the value belongs to
 * @see SecurityConfiguration#allowPathParameters()
 * @since 3.4
 */
public record PathParameterPolicyStage(SecurityConfiguration config,
ValidationType validationType) implements HttpSecurityValidator {

    private static final char PATH_PARAMETER_SEPARATOR = ';';

    /**
     * Rejects a decoded URL path that holds a path parameter the configuration does not admit.
     *
     * @param value the decoded value, or {@code null}
     * @return the value unchanged, or an empty {@code Optional} if it is {@code null}
     * @throws UrlSecurityException with {@code MATRIX_PARAMETER_DETECTED} if the value is a URL
     *         path, the configuration refuses path parameters and the value holds a {@code ;}
     */
    @Override
    public Optional<String> validate(@Nullable String value) throws UrlSecurityException {
        if (value == null) {
            return Optional.empty();
        }
        if (validationType == ValidationType.URL_PATH && !config.allowPathParameters()) {
            int position = value.indexOf(PATH_PARAMETER_SEPARATOR);
            if (position >= 0) {
                throw UrlSecurityException.builder()
                        .failureType(UrlSecurityFailureType.MATRIX_PARAMETER_DETECTED)
                        .validationType(validationType)
                        .originalInput(value)
                        .detail("Path parameter separator ';' at position " + position + " of the decoded URL path")
                        .build();
            }
        }
        return Optional.of(value);
    }
}
