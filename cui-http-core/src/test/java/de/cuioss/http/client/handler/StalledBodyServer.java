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

import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/**
 * A server on a plain socket that answers every connection with response headers and no body, and
 * then reads until the client ends the connection or the wait runs out.
 * <p>
 * It is what a test observes the end of a request on, which MockWebServer gives a test no way to
 * do. The client's close arrives as the end of the stream, or as a reset when the client closed
 * while response bytes were still unread: the headers are released here as soon as they are
 * written, which can be before the client has read them. Both say that the client gave the
 * request up. A write to the connection is no substitute, because the JDK client closes a channel
 * in two steps and a write still succeeds for a moment after the peer has read the end.
 * <p>
 * A test that needs the request to run to its end sends the missing body with
 * {@link #completeBody()}: the exchange then completes with {@link #BODY}.
 */
public final class StalledBodyServer implements AutoCloseable {

    /** The host a redirect policy must allow for a redirect to {@link #url()}. */
    public static final String HOST = "127.0.0.1";

    /** The body {@link #completeBody()} sends: as long as the headers announce. */
    public static final String BODY = "b".repeat(100);

    private static final int MAX_WAIT_FOR_CLOSE_MILLIS = 4000;

    private static final String HEADERS = "HTTP/1.1 200 OK\r\nContent-Type: text/plain\r\nContent-Length: 100\r\n\r\n";

    private final CountDownLatch headersSent = new CountDownLatch(1);

    private final CompletableFuture<Boolean> endedByClient = new CompletableFuture<>();

    private final AtomicInteger connections = new AtomicInteger();

    /** The response stream of the first connection, once its headers are written. */
    private final AtomicReference<OutputStream> stalledResponse = new AtomicReference<>();

    private final ServerSocket serverSocket;

    private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();

    public StalledBodyServer() throws IOException {
        serverSocket = new ServerSocket(0, 10, InetAddress.ofLiteral(HOST));
        executor.execute(this::acceptConnections);
    }

    /** Released when the response headers of the first connection have been written. */
    public CountDownLatch headersSent() {
        return headersSent;
    }

    /**
     * Completes with {@code true} when the client ended the first connection, and with
     * {@code false} when it was still open after the longest wait.
     */
    public CompletableFuture<Boolean> endedByClient() {
        return endedByClient;
    }

    /** The number of connections accepted so far. */
    public int connections() {
        return connections.get();
    }

    /**
     * Sends the body the headers announced, so that the stalled exchange completes with
     * {@link #BODY}. Call it after {@link #headersSent()} was released.
     *
     * @throws IOException if the client has ended the connection meanwhile
     * @throws IllegalStateException if no connection has received its headers yet
     */
    public void completeBody() throws IOException {
        OutputStream response = stalledResponse.get();
        if (response == null) {
            throw new IllegalStateException("no connection is stalling yet");
        }
        response.write(BODY.getBytes(StandardCharsets.US_ASCII));
        response.flush();
    }

    /** The URL whose response stalls after the headers. */
    public String url() {
        return "http://" + HOST + ":" + serverSocket.getLocalPort() + "/stalled";
    }

    private void acceptConnections() {
        while (!serverSocket.isClosed()) {
            try {
                Socket socket = serverSocket.accept();
                connections.incrementAndGet();
                executor.execute(() -> serve(socket));
            } catch (IOException _) {
                // The server socket was closed: the test is over.
                return;
            }
        }
    }

    private void serve(Socket connection) {
        try (connection) {
            connection.setSoTimeout(MAX_WAIT_FOR_CLOSE_MILLIS);
            InputStream requestStream = connection.getInputStream();
            readRequestHead(requestStream);
            connection.getOutputStream().write(HEADERS.getBytes(StandardCharsets.US_ASCII));
            connection.getOutputStream().flush();
            stalledResponse.compareAndSet(null, connection.getOutputStream());
            headersSent.countDown();
            endedByClient.complete(requestStream.read() == -1);
        } catch (SocketTimeoutException _) {
            endedByClient.complete(false);
        } catch (IOException _) {
            // A reset: the client closed the connection with response bytes still unread.
            endedByClient.complete(true);
        }
    }

    /** Reads up to the empty line that ends the request head of a GET. */
    private static void readRequestHead(InputStream requestStream) throws IOException {
        int lineBreaks = 0;
        while (lineBreaks < 2) {
            int current = requestStream.read();
            if (current == -1) {
                throw new EOFException("connection closed inside the request head");
            }
            if (current == '\n') {
                lineBreaks++;
            } else if (current != '\r') {
                lineBreaks = 0;
            }
        }
    }

    @Override
    public void close() throws IOException {
        serverSocket.close();
        executor.shutdownNow();
    }
}
