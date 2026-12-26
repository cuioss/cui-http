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

import org.jspecify.annotations.Nullable;

import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/**
 * A server on a plain socket that answers every connection with response headers and no body, and
 * then reads until the client ends the connection or the test closes the server. The one of
 * {@link #withholdingTheResponse()} sends no headers either until the test names a redirect.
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

    /**
     * Beyond every wait of a test, so that no observation has to fit in front of it. A test never
     * waits for it: {@link #close()} ends the connections.
     */
    private static final int MAX_WAIT_FOR_CLOSE_MILLIS = 60_000;

    private static final int MARKER_WAIT_SECONDS = 10;

    private static final String HEADERS = "HTTP/1.1 200 OK\r\nContent-Type: text/plain\r\nContent-Length: 100\r\n\r\n";

    private final CountDownLatch requestArrived = new CountDownLatch(1);

    private final CountDownLatch headersSent = new CountDownLatch(1);

    private final CompletableFuture<Boolean> endedByClient = new CompletableFuture<>();

    private final AtomicInteger connections = new AtomicInteger();

    /** The connections {@link #close()} ends. */
    private final Set<Socket> open = ConcurrentHashMap.newKeySet();

    /** Who waits for its own connection to be accepted, by the port that connection comes from. */
    private final Map<Integer, CompletableFuture<Integer>> markers = new ConcurrentHashMap<>();

    /** The response stream of the first connection, once its request has been read. */
    private final AtomicReference<@Nullable OutputStream> stalledResponse = new AtomicReference<>();

    private final boolean sendsHeaders;

    private final ServerSocket serverSocket;

    private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();

    public StalledBodyServer() throws IOException {
        this(true);
    }

    private StalledBodyServer(boolean sendsHeaders) throws IOException {
        this.sendsHeaders = sendsHeaders;
        serverSocket = new ServerSocket(0, 10, InetAddress.ofLiteral(HOST));
        executor.execute(this::acceptConnections);
    }

    /** A server that reads a request and sends nothing until {@link #redirectTo(String)} is called. */
    public static StalledBodyServer withholdingTheResponse() throws IOException {
        return new StalledBodyServer(false);
    }

    /** Released when the first connection has sent its request. */
    public CountDownLatch requestArrived() {
        return requestArrived;
    }

    /** Released when the response headers of the first connection have been written. */
    public CountDownLatch headersSent() {
        return headersSent;
    }

    /**
     * Completes with {@code true} when the client ended the first connection, and with
     * {@code false} when it was still open when the server was closed.
     */
    public CompletableFuture<Boolean> endedByClient() {
        return endedByClient;
    }

    /**
     * The number of connections clients opened before this call, those the server has not come to
     * accept yet included. The server accepts connections in the order they were opened, so the
     * call opens one of its own, which is not counted, and reads the number when that is accepted.
     *
     * @return the number of connections opened before this call
     */
    public int connectionsSoFar() throws IOException, ExecutionException, InterruptedException, TimeoutException {
        try (Socket marker = new Socket(Proxy.NO_PROXY)) {
            marker.bind(new InetSocketAddress(serverSocket.getInetAddress(), 0));
            CompletableFuture<Integer> before = new CompletableFuture<>();
            markers.put(marker.getLocalPort(), before);
            marker.connect(serverSocket.getLocalSocketAddress());
            return before.get(MARKER_WAIT_SECONDS, TimeUnit.SECONDS);
        }
    }

    /**
     * Sends the body the headers announced, so that the stalled exchange completes with
     * {@link #BODY}. Call it after {@link #headersSent()} was released.
     *
     * @throws IOException if the client has ended the connection meanwhile
     * @throws IllegalStateException if no connection has sent its request yet
     */
    public void completeBody() throws IOException {
        send(BODY);
    }

    /**
     * Answers the withheld request with a {@code 302}. Call it after {@link #requestArrived()} was
     * released, on a server of {@link #withholdingTheResponse()}.
     *
     * @param location the value of the {@code Location} header, sent as it is, one byte for each
     *                 character
     * @throws IOException if the client has ended the connection meanwhile
     * @throws IllegalStateException if no connection has sent its request yet
     */
    public void redirectTo(String location) throws IOException {
        send("HTTP/1.1 302 Found\r\nLocation: " + location + "\r\nContent-Length: 0\r\n\r\n");
    }

    /**
     * Answers the withheld request with a {@code 302}, or finds that the client has ended the
     * connection and no answer can reach it.
     */
    public void redirectToIfStillConnected(String location) {
        try {
            redirectTo(location);
        } catch (IOException _) {
            // The connection has ended.
        }
    }

    private void send(String text) throws IOException {
        OutputStream response = stalledResponse.get();
        if (response == null) {
            throw new IllegalStateException("no connection is stalling yet");
        }
        response.write(text.getBytes(StandardCharsets.ISO_8859_1));
        response.flush();
    }

    /** The URL whose response stalls. */
    public String url() {
        return "http://" + HOST + ":" + serverSocket.getLocalPort() + "/stalled";
    }

    private void acceptConnections() {
        while (!serverSocket.isClosed()) {
            try {
                Socket socket = serverSocket.accept();
                CompletableFuture<Integer> marker = markers.remove(socket.getPort());
                if (marker != null) {
                    socket.close();
                    marker.complete(connections.get());
                } else {
                    connections.incrementAndGet();
                    open.add(socket);
                    executor.execute(() -> serve(socket));
                }
            } catch (IOException | RejectedExecutionException _) {
                // The server was closed: the test is over.
                return;
            }
        }
    }

    private void serve(Socket connection) {
        try (connection) {
            connection.setSoTimeout(MAX_WAIT_FOR_CLOSE_MILLIS);
            InputStream requestStream = connection.getInputStream();
            readRequestHead(requestStream);
            stalledResponse.compareAndSet(null, connection.getOutputStream());
            requestArrived.countDown();
            if (sendsHeaders) {
                connection.getOutputStream().write(HEADERS.getBytes(StandardCharsets.US_ASCII));
                connection.getOutputStream().flush();
                headersSent.countDown();
            }
            endedByClient.complete(requestStream.read() == -1);
        } catch (SocketTimeoutException _) {
            endedByClient.complete(false);
        } catch (IOException _) {
            // A reset: the client closed the connection with response bytes still unread. Or the
            // server was closed, and the client had not ended the connection until then.
            endedByClient.complete(!serverSocket.isClosed());
        } finally {
            open.remove(connection);
        }
    }

    /**
     * Reads up to the empty line that ends the request head of a GET.
     *
     * @throws EOFException if the client closes the connection before that line
     */
    static void readRequestHead(InputStream requestStream) throws IOException {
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
        for (Socket connection : open) {
            connection.close();
        }
        executor.shutdownNow();
    }
}
