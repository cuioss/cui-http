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
package de.cuioss.http.client;

import de.cuioss.tools.logging.LogRecord;
import de.cuioss.tools.logging.LogRecordModel;
import lombok.experimental.UtilityClass;

/**
 * Provides logging messages for the {@code de.cuioss.http.client} package.
 * All messages follow the format: HTTP-[identifier]: [message]
 * <p>
 * This LogMessages class is specific to the HTTP client utilities (handler, adapter,
 * converter, and result packages).
 *
 * <h2>Usage Example</h2>
 * <p>
 * Each constant is a {@link LogRecord} whose {@code %s} placeholders are filled from the arguments
 * passed alongside it to a {@code CuiLogger}:
 * <pre>{@code
 * private static final CuiLogger LOGGER = new CuiLogger(MyClient.class);
 *
 * // Logs "HTTP-106: IO error while pinging URI https://api.example.com: Connection refused"
 * LOGGER.warn(HttpLogMessages.WARN.HTTP_PING_IO_ERROR, uri, e.getMessage());
 * }</pre>
 *
 * @since 1.0
 */
@UtilityClass
public final class HttpLogMessages {

    private static final String PREFIX = "HTTP";

    /**
     * Contains warning-level log messages for potential issues that don't prevent
     * normal operation but may indicate problems.
     */
    @UtilityClass
    public static final class WARN {

        public static final LogRecord HTTP_PING_IO_ERROR = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(106)
                .template("IO error while pinging URI %s: %s")
                .build();

        /**
         * Logged when thread is interrupted while pinging a URI.
         * Note: Not tested due to complexity of reliably triggering InterruptedException in unit tests.
         * Used in: HttpHandler.pingWithMethod (catch InterruptedException)
         */
        public static final LogRecord HTTP_PING_INTERRUPTED = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(107)
                .template("Interrupted while pinging URI %s: %s")
                .build();

        public static final LogRecord REQUEST_SERIALIZATION_FAILED = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(108)
                .template("Failed to serialize request body for %s request: %s")
                .build();

        public static final LogRecord RETRY_SKIPPED_NON_IDEMPOTENT = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(110)
                .template("Skipping retry for non-idempotent method: %s (idempotentOnly=true)")
                .build();

        public static final LogRecord REQUEST_FAILED_MAX_ATTEMPTS = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(111)
                .template("%s request failed after %s attempts")
                .build();

        public static final LogRecord REQUEST_RETRY_AFTER_FAILURE = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(112)
                .template("%s request failed on attempt %s, retrying after %sms")
                .build();

        public static final LogRecord RESPONSE_CONVERSION_FAILED = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(113)
                .template("Response conversion failed for status %s")
                .build();

        public static final LogRecord NETWORK_ERROR_DURING_REQUEST = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(114)
                .template("Network error during %s request: %s")
                .build();

        /**
         * Logged when a cleartext HTTP handler is built under the {@code allowInsecureHttp} opt-in.
         * Used in: HttpHandler.HttpHandlerBuilder.build (http scheme with allowInsecureHttp=true)
         */
        public static final LogRecord INSECURE_HTTP_CONNECTION = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(115)
                .template("Using cleartext HTTP for %s (allowInsecureHttp=true); data is transmitted unencrypted")
                .build();

        /**
         * Logged when an HTTPS handler is built with TLS hostname verification relaxed via the
         * {@code verifyHostname(false)} opt-in.
         * Used in: HttpHandler.HttpHandlerBuilder.build (https scheme with verifyHostname=false)
         */
        public static final LogRecord HOSTNAME_VERIFICATION_DISABLED = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(116)
                .template("TLS hostname verification disabled for %s (verifyHostname=false); certificate chain validation remains enforced")
                .build();

        /**
         * Logged when a redirect hop is refused by the handler's {@code RedirectPolicy} and therefore
         * not followed.
         * Used in: HttpHandler.pingWithMethod (RedirectNotAllowedException from the follow loop)
         */
        public static final LogRecord REDIRECT_REFUSED = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(117)
                .template("Refusing to follow redirect from %s to %s: %s")
                .build();

        /**
         * Logged when a ping cannot be sent because the JDK client does not accept the URI of the
         * handler: it names no host, or one the client refuses, such as {@code my_host}.
         * Used in: HttpHandler.pingWithMethod (IllegalArgumentException from requestBuilder())
         */
        public static final LogRecord HTTP_PING_UNSUPPORTED_URI = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(118)
                .template("Cannot ping URI %s: it names no host the HTTP client accepts")
                .build();
    }

    /**
     * Contains error-level log messages for failures that prevent normal operation.
     */
    @UtilityClass
    public static final class ERROR {

        public static final LogRecord CONFIGURATION_ERROR_DURING_REQUEST = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(200)
                .template("Configuration error during %s request: %s")
                .build();

        public static final LogRecord REQUEST_BUILD_FAILED = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(201)
                .template("Failed to build HTTP request for %s: %s")
                .build();
    }

}