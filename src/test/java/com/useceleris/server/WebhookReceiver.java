package com.useceleris.server;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * An HTTP server on every interface that records each POST and answers 200 with no body. The Docker
 * stack reaches the host by its bridge address, so loopback is not enough.
 */
final class WebhookReceiver implements AutoCloseable {
  record Delivery(byte[] body, String signatureHeader) {}

  final List<Delivery> deliveries = new CopyOnWriteArrayList<>();

  private final HttpServer server;

  WebhookReceiver(int port) throws IOException {
    server = HttpServer.create(new InetSocketAddress(port), 0);
    server.createContext(
        "/",
        exchange -> {
          if ("POST".equals(exchange.getRequestMethod())) {
            deliveries.add(
                new Delivery(
                    exchange.getRequestBody().readAllBytes(),
                    exchange.getRequestHeaders().getFirst("Celeris-Signature")));
          }

          exchange.sendResponseHeaders(200, -1);
          exchange.close();
        });

    server.start();
  } // end constructor WebhookReceiver

  @Override
  public void close() {
    server.stop(0);
  } // end method close
} // end class WebhookReceiver
