package com.useceleris.server;

import static com.useceleris.server.Fixtures.publishRequest;
import static com.useceleris.server.Fixtures.publisherOptions;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.ByteArrayOutputStream;
import java.io.ObjectOutputStream;
import java.net.ConnectException;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

/** A refused HTTP publish is one typed error, and a failed request is the HTTP client's own. */
class PublisherRefusalTest {
  private static HttpPublishException refusal(LoopbackServer server) throws Exception {
    ExecutionException failure =
        assertThrows(
            ExecutionException.class,
            () ->
                server
                    .publisher(publisherOptions())
                    .httpPublish(publishRequest().payload("body-text").build())
                    .get(10, TimeUnit.SECONDS));
    HttpPublishException refusal = assertInstanceOf(HttpPublishException.class, failure.getCause());

    assertEquals("The server refused the HTTP publish.", refusal.getMessage());
    assertNull(refusal.getCause());

    return refusal;
  } // end method refusal

  @Test
  void throwsHttpPublishExceptionForARefusalAndDoesNotRetry() throws Exception {
    Map<Integer, String> cases =
        Map.of(
            400, "Body is required",
            403, "Invalid signature",
            413, "Message too large",
            503, "Rate limiter unavailable");

    for (Map.Entry<Integer, String> entry : cases.entrySet()) {
      try (LoopbackServer server =
          LoopbackServer.json(entry.getKey(), "{\"message\":\"" + entry.getValue() + "\"}")) {
        HttpPublishException refusal = refusal(server);

        assertEquals(entry.getKey(), refusal.status());
        assertEquals(Optional.of(entry.getValue()), refusal.serverMessage());
        assertEquals(OptionalLong.empty(), refusal.retryAfterSeconds());
        assertEquals(1, server.received.size(), "requests for " + entry.getKey());
      }
    }
  } // end method throwsHttpPublishExceptionForARefusalAndDoesNotRetry

  @Test
  void readsTheWaitTimeFromTheJsonOfA429Answer() throws Exception {
    try (LoopbackServer server =
        new LoopbackServer(
            429,
            Map.of("Content-Type", "application/json", "Retry-After", "4"),
            "{\"message\":\"Account message rate limit exceeded\",\"retry_after_seconds\":3}")) {
      HttpPublishException refusal = refusal(server);

      assertEquals(429, refusal.status());
      assertEquals(Optional.of("Account message rate limit exceeded"), refusal.serverMessage());
      assertEquals(OptionalLong.of(3), refusal.retryAfterSeconds());
    }
  } // end method readsTheWaitTimeFromTheJsonOfA429Answer

  @Test
  void readsTheWaitTimeFromTheRetryAfterHeaderWhenTheJsonHasNone() throws Exception {
    try (LoopbackServer server =
        new LoopbackServer(429, Map.of("Retry-After", "7"), "Too Many Requests")) {
      HttpPublishException refusal = refusal(server);

      assertEquals(429, refusal.status());
      assertEquals(Optional.empty(), refusal.serverMessage());
      assertEquals(OptionalLong.of(7), refusal.retryAfterSeconds());
    }
  } // end method readsTheWaitTimeFromTheRetryAfterHeaderWhenTheJsonHasNone

  @Test
  void ignoresARetryAfterHeaderThatIsNotANumberOfSeconds() throws Exception {
    try (LoopbackServer server =
        new LoopbackServer(
            429,
            Map.of(
                "Content-Type", "application/json", "Retry-After", "Wed, 21 Oct 2026 07:28:00 GMT"),
            "{\"message\":\"Rate limit exceeded\"}")) {
      assertEquals(OptionalLong.empty(), refusal(server).retryAfterSeconds());
    }
  } // end method ignoresARetryAfterHeaderThatIsNotANumberOfSeconds

  @Test
  void hasNoServerMessageForAnAnswerWithoutJson() throws Exception {
    try (LoopbackServer server = new LoopbackServer(502, Map.of(), "<html>Bad Gateway</html>")) {
      HttpPublishException refusal = refusal(server);

      assertEquals(502, refusal.status());
      assertEquals(Optional.empty(), refusal.serverMessage());
    }
  } // end method hasNoServerMessageForAnAnswerWithoutJson

  @Test
  void putsNoSecretSignatureBodyHashOrBodyInTheError() throws Exception {
    try (LoopbackServer server = LoopbackServer.json(403, "{\"message\":\"Invalid signature\"}")) {
      HttpPublishException refusal = refusal(server);
      LoopbackServer.Received received = server.received.get(0);
      ByteArrayOutputStream serialized = new ByteArrayOutputStream();

      try (ObjectOutputStream output = new ObjectOutputStream(serialized)) {
        output.writeObject(refusal);
      }

      List<String> renderings =
          List.of(
              refusal.toString(),
              String.valueOf(refusal.getMessage()),
              refusal.serverMessage().orElse(""),
              serialized.toString(StandardCharsets.ISO_8859_1));

      for (String sensitive :
          List.of(
              Fixtures.SIGNING_SECRET,
              received.headers().getFirst("X-Celeris-Signature"),
              received.headers().getFirst("X-Celeris-Body-Sha256"),
              "body-text")) {
        for (String rendering : renderings) {
          assertFalse(rendering.contains(sensitive), rendering);
        }
      }
    }
  } // end method putsNoSecretSignatureBodyHashOrBodyInTheError

  @Test
  void refusesARedirectAndSendsNothingToTheLocation() throws Exception {
    try (LoopbackServer location = LoopbackServer.accepting();
        LoopbackServer server =
            new LoopbackServer(307, Map.of("Location", location.baseUrl() + "/elsewhere"), "")) {
      assertEquals(307, refusal(server).status());
      assertEquals(1, server.received.size());
      assertEquals(0, location.received.size());
    }
  } // end method refusesARedirectAndSendsNothingToTheLocation

  @Test
  void passesTheHttpClientsFailureThroughUnchanged() throws Exception {
    int closedPort;

    try (ServerSocket socket = new ServerSocket(0)) {
      closedPort = socket.getLocalPort();
    }

    Publisher publisher =
        Publisher.create(publisherOptions().baseUrl("http://127.0.0.1:" + closedPort).build());
    ExecutionException failure =
        assertThrows(
            ExecutionException.class,
            () -> publisher.httpPublish(publishRequest().build()).get(10, TimeUnit.SECONDS));

    assertInstanceOf(ConnectException.class, failure.getCause());
  } // end method passesTheHttpClientsFailureThroughUnchanged
} // end class PublisherRefusalTest
