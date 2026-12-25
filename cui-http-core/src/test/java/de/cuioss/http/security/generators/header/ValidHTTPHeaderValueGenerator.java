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
package de.cuioss.http.security.generators.header;

import de.cuioss.test.generator.Generators;
import de.cuioss.test.generator.TypedGenerator;

import java.util.Locale;

/**
 * Generator for valid HTTP header values.
 *
 * <p>QI-6: Converted from fixedValues() to dynamic algorithmic generation.
 * Uses dynamic generation instead of hardcoded arrays for better randomness
 * and unpredictability while maintaining realistic HTTP header value patterns.</p>
 *
 * <p>FRAMEWORK COMPLIANT: Uses seed-based generation without call-counter anti-pattern.
 * Reproducibility = f(seed), not f(internal_state).</p>
 *
 * <p>Provides common header value examples for testing validation including:
 * Authorization tokens, Content-Type, Accept headers, Cache-Control, User-Agent,
 * Cookie pairs, a Referer with a query string, and various HTTP standard header values.</p>
 *
 * <p>Every value is legitimate under every preset: it stays within the strict header-value
 * length limit, uses visible ASCII and spaces only, and never starts with a script scheme, so
 * {@code strict()}, {@code paranoid()}, {@code lenient()} and {@code defaults()} all accept
 * it.</p>
 */
public class ValidHTTPHeaderValueGenerator implements TypedGenerator<String> {

    // Core generation parameters - all seed-based, no internal state
    private final TypedGenerator<Integer> headerTypeSelector = Generators.integers(1, 12);
    private final TypedGenerator<Integer> contentTypeSelector = Generators.integers(1, 4);
    private final TypedGenerator<Integer> charsetSelector = Generators.integers(1, 4);
    private final TypedGenerator<Integer> encodingSelector = Generators.integers(1, 4);
    private final TypedGenerator<Integer> languageSelector = Generators.integers(1, 5);
    private final TypedGenerator<Integer> browserSelector = Generators.integers(1, 4);
    private final TypedGenerator<Integer> osSelector = Generators.integers(1, 4);
    private final TypedGenerator<Integer> connectionSelector = Generators.integers(1, 3);
    private final TypedGenerator<Integer> cacheDirectiveSelector = Generators.integers(1, 4);
    private final TypedGenerator<Integer> originSelector = Generators.integers(1, 3);
    private final TypedGenerator<Integer> ipSelector = Generators.integers(1, 4);
    private final TypedGenerator<Boolean> contextSelector = Generators.booleans();
    private final TypedGenerator<Integer> ageValues = Generators.integers(60, 86400);
    private final TypedGenerator<Integer> portValues = Generators.integers(1024, 65535);
    private final TypedGenerator<Double> qualityValues = Generators.doubles(0.1, 1.0);
    private final TypedGenerator<String> tokenGenerator = Generators.letterStrings(32, 64);
    private final TypedGenerator<String> credentialsGenerator = Generators.letterStrings(16, 32);
    private final TypedGenerator<Integer> browserVersionGenerator = Generators.integers(80, 120);
    private final TypedGenerator<Integer> mediaRangeSelector = Generators.integers(1, 4);
    private final TypedGenerator<Integer> cookieNameSelector = Generators.integers(1, 4);
    private final TypedGenerator<Integer> refererPathSelector = Generators.integers(1, 3);
    private final TypedGenerator<Integer> queryKeySelector = Generators.integers(1, 4);
    private final TypedGenerator<Integer> pairCountSelector = Generators.integers(1, 3);
    private final TypedGenerator<String> pairValueGenerator = Generators.letterStrings(4, 16);

    @Override
    public String next() {
        return switch (headerTypeSelector.next()) {
            case 1 -> generateAuthorizationValue();
            case 2 -> generateContentTypeValue();
            case 3 -> generateAcceptEncodingValue();
            case 4 -> generateAcceptLanguageValue();
            case 5 -> generateCacheControlValue();
            case 6 -> generateUserAgentValue();
            case 7 -> generateConnectionValue();
            case 8 -> generateOriginValue();
            case 9 -> generateForwardedForValue();
            case 10 -> generateAcceptValue();
            case 11 -> generateCookieValue();
            case 12 -> generateRefererValue();
            default -> generateContentTypeValue();
        };
    }

    private String generateAuthorizationValue() {
        int authType = Generators.integers(0, 1).next();
        return switch (authType) {
            case 0 -> generateBearerToken();
            case 1 -> generateBasicAuth();
            default -> generateBearerToken();
        };
    }

    private String generateBearerToken() {
        String token = tokenGenerator.next();
        return "Bearer " + token;
    }

    private String generateBasicAuth() {
        String credentials = credentialsGenerator.next();
        return "Basic " + credentials;
    }

    private String generateContentTypeValue() {
        String contentType = generateContentType();
        if (contextSelector.next()) {
            String charset = generateCharset();
            return contentType + "; charset=" + charset;
        }
        return contentType;
    }

    private String generateContentType() {
        return switch (contentTypeSelector.next()) {
            case 1 -> "application/json";
            case 2 -> "text/html";
            case 3 -> "application/xml";
            case 4 -> "text/plain";
            default -> "application/json";
        };
    }

    private String generateCharset() {
        return switch (charsetSelector.next()) {
            case 1 -> "utf-8";
            case 2 -> "iso-8859-1";
            case 3 -> "us-ascii";
            case 4 -> "utf-16";
            default -> "utf-8";
        };
    }

    private String generateAcceptEncodingValue() {
        StringBuilder encoding = new StringBuilder();
        encoding.append(generateEncoding());

        if (contextSelector.next()) {
            encoding.append(", ").append(generateEncoding());
            if (contextSelector.next()) {
                encoding.append(", ").append(generateEncoding());
            }
        }

        return encoding.toString();
    }

    private String generateEncoding() {
        return switch (encodingSelector.next()) {
            case 1 -> "gzip";
            case 2 -> "deflate";
            case 3 -> "br";
            case 4 -> "compress";
            default -> "gzip";
        };
    }

    private String generateAcceptLanguageValue() {
        String language = generateLanguage();
        if (contextSelector.next()) {
            double quality = qualityValues.next();
            language += ";q=" + formatQuality(quality);

            if (contextSelector.next()) {
                String secondLang = generateLanguage();
                double secondQuality = qualityValues.next();
                language += "," + secondLang + ";q=" + formatQuality(secondQuality);
            }
        }
        return language;
    }

    /**
     * Renders a quality value with a full stop as decimal separator on every platform. The default
     * locale must not decide it: under a comma-decimal locale {@code q=0,5} would split the value
     * at the comma, which separates language ranges.
     */
    private static String formatQuality(double quality) {
        return String.format(Locale.ROOT, "%.1f", quality);
    }

    private String generateLanguage() {
        return switch (languageSelector.next()) {
            case 1 -> "en-US";
            case 2 -> "en";
            case 3 -> "de";
            case 4 -> "fr";
            case 5 -> "es";
            default -> "en-US";
        };
    }

    private String generateCacheControlValue() {
        String directive = generateCacheDirective();
        if (contextSelector.next() && !directive.contains("=")) {
            int age = ageValues.next();
            return directive + ", max-age=" + age;
        }
        return directive;
    }

    private String generateCacheDirective() {
        return switch (cacheDirectiveSelector.next()) {
            case 1 -> "no-cache";
            case 2 -> "max-age=3600";
            case 3 -> "must-revalidate";
            case 4 -> "private";
            default -> "no-cache";
        };
    }

    private String generateUserAgentValue() {
        String browser = generateBrowser();
        String os = generateOS();
        if ("Mozilla/5.0".equals(browser)) {
            return browser + " (compatible; " + generateCompatibleBrowser() + "; " + os + ")";
        }
        return browser + "/" + browserVersionGenerator.next() + ".0 (" + os + ")";
    }

    private String generateBrowser() {
        return switch (browserSelector.next()) {
            case 1 -> "Mozilla/5.0";
            case 2 -> "Chrome";
            case 3 -> "Safari";
            case 4 -> "Edge";
            default -> "Mozilla/5.0";
        };
    }

    private String generateOS() {
        return switch (osSelector.next()) {
            case 1 -> "Windows NT 6.2";
            case 2 -> "Macintosh";
            case 3 -> "X11; Linux";
            case 4 -> "Android";
            default -> "Windows NT 6.2";
        };
    }

    private String generateCompatibleBrowser() {
        int compatType = Generators.integers(1, 3).next();
        return switch (compatType) {
            case 1 -> "MSIE 10.0";
            case 2 -> "Chrome/91.0";
            case 3 -> "Safari/537.36";
            default -> "MSIE 10.0";
        };
    }

    private String generateConnectionValue() {
        return switch (connectionSelector.next()) {
            case 1 -> "keep-alive";
            case 2 -> "close";
            case 3 -> "upgrade";
            default -> "keep-alive";
        };
    }

    /**
     * Produces a real {@code Origin} value as RFC 6454 section 7 serializes it: a scheme, a host
     * and an optional port, with no path. {@code same-origin}, {@code cors} and {@code no-cors}
     * are {@code Sec-Fetch-Mode} / request-mode keywords, not origins, and are not emitted.
     */
    private String generateOriginValue() {
        String origin = (contextSelector.next() ? "https" : "http") + "://" + generateOriginHost();
        if (contextSelector.next()) {
            return origin + ":" + portValues.next();
        }
        return origin;
    }

    private String generateOriginHost() {
        return switch (originSelector.next()) {
            case 1 -> "example.com";
            case 2 -> "app.example.org";
            case 3 -> "localhost";
            default -> "example.com";
        };
    }

    private String generateForwardedForValue() {
        StringBuilder ips = new StringBuilder();
        ips.append(generateIP());

        if (contextSelector.next()) {
            ips.append(", ").append(generateIP());
        }

        return ips.toString();
    }

    private String generateIP() {
        return switch (ipSelector.next()) {
            case 1 -> "192.168.1.1";
            case 2 -> "10.0.0.1";
            case 3 -> "172.16.0.1";
            case 4 -> "127.0.0.1";
            default -> "192.168.1.1";
        };
    }

    /**
     * Produces an {@code Accept} value: one or two media ranges, the second with a quality value,
     * closed by the wildcard range with a quality value of its own.
     */
    private String generateAcceptValue() {
        StringBuilder accept = new StringBuilder(generateMediaRange());
        if (contextSelector.next()) {
            accept.append(", ").append(generateMediaRange()).append(";q=").append(formatQuality(qualityValues.next()));
        }
        return accept.append(", */*;q=").append(formatQuality(qualityValues.next())).toString();
    }

    private String generateMediaRange() {
        return switch (mediaRangeSelector.next()) {
            case 1 -> "text/html";
            case 2 -> "application/xhtml+xml";
            case 3 -> "application/json";
            case 4 -> "image/*";
            default -> "text/html";
        };
    }

    /**
     * Produces a {@code Cookie} value: one to three {@code name=value} pairs joined by
     * {@code "; "}.
     */
    private String generateCookieValue() {
        StringBuilder cookie = new StringBuilder(generateCookiePair());
        int pairs = pairCountSelector.next();
        for (int i = 1; i < pairs; i++) {
            cookie.append("; ").append(generateCookiePair());
        }
        return cookie.toString();
    }

    private String generateCookiePair() {
        String name = switch (cookieNameSelector.next()) {
            case 1 -> "sessionid";
            case 2 -> "theme";
            case 3 -> "lang";
            case 4 -> "csrftoken";
            default -> "sessionid";
        };
        return name + "=" + pairValueGenerator.next();
    }

    /**
     * Produces a {@code Referer} value with a query string: an {@code https} URL with a path and
     * one to three {@code key=value} parameters joined by {@code &}.
     */
    private String generateRefererValue() {
        StringBuilder referer = new StringBuilder("https://").append(generateOriginHost())
                .append(generateRefererPath()).append('?').append(generateQueryPair());
        int pairs = pairCountSelector.next();
        for (int i = 1; i < pairs; i++) {
            referer.append('&').append(generateQueryPair());
        }
        return referer.toString();
    }

    private String generateRefererPath() {
        return switch (refererPathSelector.next()) {
            case 1 -> "/search";
            case 2 -> "/products/list";
            case 3 -> "/docs/guide";
            default -> "/search";
        };
    }

    private String generateQueryPair() {
        String key = switch (queryKeySelector.next()) {
            case 1 -> "q";
            case 2 -> "page";
            case 3 -> "lang";
            case 4 -> "ref";
            default -> "q";
        };
        return key + "=" + pairValueGenerator.next();
    }

    @Override
    public Class<String> getType() {
        return String.class;
    }
}