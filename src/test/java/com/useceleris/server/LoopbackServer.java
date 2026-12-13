package com.useceleris.server;

import com.sun.net.httpserver.Headers;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

/** An HTTP server on 127.0.0.1 that records each request and gives one set answer. */
final class LoopbackServer implements AutoCloseable {
  record Received(String method, String rawPath, Headers headers, byte[] body) {}

  final List<Received> received = new CopyOnWriteArrayList<>();

  private final HttpServer server;

  LoopbackServer(int status, Map<String, String> headers, String body) throws IOException {
    server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
    server.createContext(
        "/",
        exchange -> {
          received.add(
              new Received(
                  exchange.getRequestMethod(),
                  exchange.getRequestURI().getRawPath(),
                  exchange.getRequestHeaders(),
                  exchange.getRequestBody().readAllBytes()));
          headers.forEach(exchange.getResponseHeaders()::add);
          byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
          exchange.sendResponseHeaders(status, bytes.length == 0 ? -1 : bytes.length);

          try (OutputStream output = exchange.getResponseBody()) {
            output.write(bytes);
          }
        });

    server.start();
  } // end constructor LoopbackServer

  /** Answers every request with this status and JSON body. */
  static LoopbackServer json(int status, String body) throws IOException {
    return new LoopbackServer(status, Map.of("Content-Type", "application/json"), body);
  } // end method json

  /** Answers every request with the accepted answer of the reference's tests. */
  static LoopbackServer accepting() throws IOException {
    return json(
        202,
        "{\"message_id\":\"message-1\",\"timestamp\":\"2026-11-14T12:00:00.123456789+00:00\"}");
  } // end method accepting

  String baseUrl() {
    return "http://127.0.0.1:" + server.getAddress().getPort();
  } // end method baseUrl

  /** A publisher that sends to this server. */
  Publisher publisher(PublisherOptions.Builder options) {
    return Publisher.create(options.baseUrl(baseUrl()).build());
  } // end method publisher

  @Override
  public void close() {
    server.stop(0);
  } // end method close
} // end class LoopbackServer
