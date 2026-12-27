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

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * A server on a plain socket that accepts the upgrade to cleartext HTTP/2 the JDK client asks for
 * and answers the one request with a {@code 302} whose {@code Location} it sends as it is.
 * MockWebServer trims a header value before it sends it.
 */
final class Http2RedirectServer implements AutoCloseable {

    private static final String SWITCHING_PROTOCOLS =
            "HTTP/1.1 101 Switching Protocols\r\nConnection: Upgrade\r\nUpgrade: h2c\r\n\r\n";

    /** An empty SETTINGS frame, the first frame a server sends (RFC 9113, section 3.4). */
    private static final byte[] SETTINGS_FRAME = {0, 0, 0, 4, 0, 0, 0, 0, 0};

    private static final byte HEADERS_FRAME_TYPE = 1;

    /** END_STREAM and END_HEADERS: the frame is the whole response. */
    private static final byte WHOLE_RESPONSE = 5;

    /** The stream of the request that asked for the upgrade. */
    private static final byte FIRST_STREAM = 1;

    /** A literal field that names {@code :status} by its index (RFC 7541, section 6.2.2). */
    private static final int LITERAL_STATUS = 8;

    private static final int LITERAL_WITH_NAME = 0;

    private final ServerSocket serverSocket;

    private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();

    /**
     * @param location the value of the {@code Location} header; at most 126 ASCII characters, whose
     *                 number fits the short form of a length
     */
    Http2RedirectServer(String location) throws IOException {
        serverSocket = new ServerSocket(0, 1, InetAddress.getByName(StalledBodyServer.HOST));
        executor.execute(() -> serve(location));
    }

    String url() {
        return "http://" + StalledBodyServer.HOST + ":" + serverSocket.getLocalPort() + "/start";
    }

    private void serve(String location) {
        try (Socket connection = serverSocket.accept()) {
            InputStream request = connection.getInputStream();
            StalledBodyServer.readRequestHead(request);
            OutputStream response = connection.getOutputStream();
            response.write(SWITCHING_PROTOCOLS.getBytes(StandardCharsets.US_ASCII));
            response.write(SETTINGS_FRAME);
            response.write(redirectFrame(location));
            response.flush();
            // Until the client ends the connection: closing first could overtake the response.
            request.transferTo(OutputStream.nullOutputStream());
        } catch (IOException ignored) {
            // The client or the test has ended the connection.
        }
    }

    private static byte[] redirectFrame(String location) {
        ByteArrayOutputStream fields = new ByteArrayOutputStream();
        fields.write(LITERAL_STATUS);
        writeText(fields, "302");
        fields.write(LITERAL_WITH_NAME);
        writeText(fields, "location");
        writeText(fields, location);
        ByteArrayOutputStream frame = new ByteArrayOutputStream();
        frame.writeBytes(new byte[]{0, 0, (byte) fields.size(), HEADERS_FRAME_TYPE, WHOLE_RESPONSE, 0, 0, 0, FIRST_STREAM});
        frame.writeBytes(fields.toByteArray());
        return frame.toByteArray();
    }

    private static void writeText(ByteArrayOutputStream fields, String text) {
        fields.write(text.length());
        fields.writeBytes(text.getBytes(StandardCharsets.US_ASCII));
    }

    @Override
    public void close() throws IOException {
        serverSocket.close();
        executor.shutdownNow();
    }
}
