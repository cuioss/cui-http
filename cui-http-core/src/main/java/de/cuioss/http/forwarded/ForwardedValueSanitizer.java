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
import de.cuioss.http.security.core.ValidationType;
import de.cuioss.http.security.monitoring.SecurityEventCounter;
import de.cuioss.http.security.pipeline.AbstractValidationPipeline;
import de.cuioss.http.security.validation.CharacterValidationStage;
import de.cuioss.http.security.validation.LengthValidationStage;

import java.util.List;

/**
 * The sanitization of a forwarded header value: the length and the character stage of a header
 * value, and nothing else.
 *
 * <p>The resolver composes these two stages itself and does not take the header-value pipeline of
 * {@link de.cuioss.http.security.pipeline.PipelineFactory}. That pipeline also judges whether a
 * value starts with a script scheme, a rule for a header value read as a whole. A forwarded value
 * is a field with a grammar of its own, which the resolver applies behind this sanitization: a
 * host with a port ({@code javascript:8443}) and a context prefix ({@code javascript:app}) are
 * well-formed there, and the scheme field admits {@code http} and {@code https} alone. So
 * {@code failOnSuspiciousPatterns} has no effect on forwarded resolution.</p>
 *
 * @since 3.4
 */
final class ForwardedValueSanitizer extends AbstractValidationPipeline {

    ForwardedValueSanitizer(SecurityConfiguration config, SecurityEventCounter counter) {
        super(List.of(
                new LengthValidationStage(config, ValidationType.HEADER_VALUE),
                new CharacterValidationStage(config, ValidationType.HEADER_VALUE)), counter);
    }

    @Override
    public ValidationType getValidationType() {
        return ValidationType.HEADER_VALUE;
    }
}
