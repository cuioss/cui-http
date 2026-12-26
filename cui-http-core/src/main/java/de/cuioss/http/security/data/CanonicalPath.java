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

import java.util.Objects;

/**
 * The two forms of one validated URL path: the decoded form to route and authorise on, and the
 * wire form to forward.
 *
 * <p>A reverse proxy needs both. It decides on the {@link #decoded() decoded} path, because that
 * is the path the request names once every escape is resolved. It must not forward that form: a
 * decoded {@code %}, space, {@code |} or non-ASCII character changes the request on the wire, and
 * the next hop decodes it once more. The {@link #wire() wire} form is the same path with every
 * such character percent-encoded again.</p>
 *
 * <h3>Guarantee</h3>
 * <p>For an instance returned by
 * {@code URLPathValidationPipeline.validateWirePath(String)} or
 * {@code URLPathValidationPipeline.validateDecodedPath(String)}:</p>
 * <ul>
 *   <li>percent-decoding {@code wire} once, as UTF-8, yields exactly {@code decoded};</li>
 *   <li>{@code wire} is accepted by the pipeline that returned the instance, and validating it
 *       yields the same {@code decoded};</li>
 *   <li>{@code wire} holds only {@code /}, the characters RFC 3986 admits unescaped in a path
 *       segment ({@code pchar}), and {@code %XX} escapes with upper-case hex digits.</li>
 * </ul>
 *
 * <p>The record is a plain value object. Its constructor checks nothing but {@code null}, so an
 * instance built by hand carries none of these guarantees.</p>
 *
 * <h3>Scheme-bearing input</h3>
 * <p>The pipeline validates a path component, and an input whose decoded form starts with a
 * scheme and {@code //}, such as {@code http://example.com/a/./b}, is not one. The pipeline does not reject
 * an input for bearing a scheme: this one passes every preset. A scheme of
 * {@code SecurityDefaults.PROTOCOL_HANDLER_SCHEMES}, as in {@code file://host/a}, is rejected as
 * a suspicious pattern where {@code failOnSuspiciousPatterns} is set, which {@code strict()} and
 * {@code paranoid()} do. An input that passes is not rewritten (ADR-0016): its {@code .}
 * segments and doubled slashes stay, in {@code decoded} and in {@code wire}, so
 * {@code decoded} is then <em>not</em> dot-segment-normalised. Its escapes are resolved as for a
 * path, and a {@code ..} segment is rejected as in a path. The three guarantees above hold for it
 * as well. Extract the path of a URL and pass that; a route or access decision on the decoded
 * form of a scheme-bearing input is taken on a value whose {@code .} segments a consumer may
 * still resolve.</p>
 * <pre>
 * pipeline.validateWirePath("/a/./b").orElseThrow().decoded();                   // "/a/b"
 * pipeline.validateWirePath("http://example.com/a/./b").orElseThrow().decoded(); // unchanged
 * </pre>
 *
 * <h3>Usage Example</h3>
 * <pre>
 * URLPathValidationPipeline pipeline =
 *         PipelineFactory.createCanonicalUrlPathPipeline(SecurityConfiguration.strict(), counter);
 *
 * CanonicalPath path = pipeline.validateWirePath("/files/a%20b%25c%7Cd/%C3%BC").orElseThrow();
 * path.decoded(); // "/files/a b%c|d/ü"  - match routes and authorise on this
 * path.wire();    // "/files/a%20b%25c%7Cd/%C3%BC" - put this on the upstream request line
 * </pre>
 *
 * @param decoded the percent-decoded, dot-segment-normalised path; the form to route and
 *        authorise on, never the form to forward. For an input that bears a scheme
 *        ({@code scheme://...}) it is percent-decoded but <em>not</em> dot-segment-normalised:
 *        see "Scheme-bearing input" above
 * @param wire the form to forward: {@code decoded} with every character that RFC 3986 does not
 *        admit unescaped in a path segment percent-encoded as UTF-8 with upper-case hex digits
 * @since 3.4
 */
public record CanonicalPath(String decoded, String wire) {

    /**
     * Creates the pair.
     *
     * @throws NullPointerException if {@code decoded} or {@code wire} is {@code null}
     */
    public CanonicalPath {
        Objects.requireNonNull(decoded, "decoded must not be null");
        Objects.requireNonNull(wire, "wire must not be null");
    }
}
