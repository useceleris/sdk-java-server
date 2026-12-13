package com.useceleris.server;

import static com.useceleris.server.Fixtures.publishRequest;
import static com.useceleris.server.Fixtures.publisherOptions;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import java.net.http.HttpRequest;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.Test;

/** The URL, the headers, the signature and the body of an HTTP publish. */
class PublisherRequestTest {
  private static final String ROUTE =
      "/channel/app_0123456789abcdef0123456789abcdef.room-42/segments/chat/server-messages";

  /** The HMAC-SHA256 of the signed text, computed here with the JDK, not by the publisher. */
  private static String expectedSignature(String signedText) throws Exception {
    Mac mac = Mac.getInstance("HmacSHA256");
    mac.init(
        new SecretKeySpec(Fixtures.SIGNING_SECRET.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));

    return HexFormat.of().formatHex(mac.doFinal(signedText.getBytes(StandardCharsets.UTF_8)));
  } // end method expectedSignature

  private static String sha256(byte[] bytes) throws Exception {
    return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
  } // end method sha256

  private static HttpRequest httpRequest(HttpPublishRequest.Builder request) {
    return Publisher.create(publisherOptions().build()).httpRequest(request.build());
  } // end method httpRequest

  /** The headers the publisher sets, one value each. */
  private static Map<String, String> headers(HttpRequest request) {
    Map<String, String> headers = new HashMap<>();
    request.headers().map().forEach((name, values) -> headers.put(name, String.join(",", values)));

    return headers;
  } // end method headers

  /** A clock that reads one millisecond later each time. */
  private static Clock steppingClock(long firstMilliseconds) {
    AtomicLong next = new AtomicLong(firstMilliseconds);

    return new Clock() {
      @Override
      public ZoneId getZone() {
        return ZoneOffset.UTC;
      } // end method getZone

      @Override
      public Clock withZone(ZoneId zone) {
        return this;
      } // end method withZone

      @Override
      public Instant instant() {
        return Instant.ofEpochMilli(next.getAndIncrement());
      } // end method instant
    };
  } // end method steppingClock

  @Test
  void postsToTheServerMessagesRouteOfTheProductionEndpointByDefault() {
    HttpRequest request = httpRequest(publishRequest());

    assertEquals("POST", request.method());
    assertEquals("https://realtime.useceleris.com" + ROUTE, request.uri().toString());
  } // end method postsToTheServerMessagesRouteOfTheProductionEndpointByDefault

  @Test
  void postsUnderTheGivenBaseUrl() {
    Map<String, String> cases =
        Map.of(
            "http://localhost:9001",
            "http://localhost:9001" + ROUTE,
            "http://localhost:9001/",
            "http://localhost:9001" + ROUTE,
            "https://realtime.example.com/celeris",
            "https://realtime.example.com/celeris" + ROUTE);

    cases.forEach(
        (baseUrl, expected) ->
            assertEquals(
                expected,
                Publisher.create(publisherOptions().baseUrl(baseUrl).build())
                    .httpRequest(publishRequest().build())
                    .uri()
                    .toString(),
                baseUrl));
  } // end method postsUnderTheGivenBaseUrl

  @Test
  void encodesTheSegmentAsOnePathSegmentAndSignsThePlainOne() throws Exception {
    try (LoopbackServer server = LoopbackServer.accepting()) {
      server
          .publisher(publisherOptions())
          .httpPublish(publishRequest().segment("team/a b?#%").build())
          .get(10, TimeUnit.SECONDS);

      LoopbackServer.Received received = server.received.get(0);
      String bodySha256 = received.headers().getFirst("X-Celeris-Body-Sha256");

      assertEquals("POST", received.method());
      assertEquals(
          "/channel/app_0123456789abcdef0123456789abcdef.room-42/segments/team%2Fa%20b%3F%23%25"
              + "/server-messages",
          received.rawPath());
      assertEquals(
          expectedSignature("1700000000000\nroom-42\nteam/a b?#%\n\n\n" + bodySha256),
          received.headers().getFirst("X-Celeris-Signature"));
    }
  } // end method encodesTheSegmentAsOnePathSegmentAndSignsThePlainOne

  @Test
  void sendsTheCredentialHeadersTheMessageIdAndTheReference() throws Exception {
    HttpRequest request =
        httpRequest(publishRequest().messageId("order-17").reference("billing:service"));
    String bodySha256 = sha256("hello".getBytes(StandardCharsets.UTF_8));

    assertEquals(
        Map.of(
            "X-Celeris-Client-Id",
            Fixtures.CLIENT_ID,
            "X-Celeris-Timestamp",
            "1700000000000",
            "X-Celeris-Body-Sha256",
            bodySha256,
            "X-Celeris-Signature",
            expectedSignature(
                "1700000000000\nroom-42\nchat\norder-17\nbilling:service\n" + bodySha256),
            "X-Celeris-Message-Id",
            "order-17",
            "X-Celeris-Reference",
            "billing:service"),
        headers(request));
  } // end method sendsTheCredentialHeadersTheMessageIdAndTheReference

  @Test
  void sendsNoHeaderOtherThanItsOwnAndTheHttpClientsHostLengthAndAgent() throws Exception {
    try (LoopbackServer server = LoopbackServer.accepting()) {
      server
          .publisher(publisherOptions())
          .httpPublish(publishRequest().messageId("order-17").reference("billing").build())
          .get(10, TimeUnit.SECONDS);

      assertEquals(
          Set.of(
              "Host",
              "Content-length",
              "User-agent",
              "X-celeris-client-id",
              "X-celeris-timestamp",
              "X-celeris-body-sha256",
              "X-celeris-signature",
              "X-celeris-message-id",
              "X-celeris-reference"),
          server.received.get(0).headers().keySet());
    }
  } // end method sendsNoHeaderOtherThanItsOwnAndTheHttpClientsHostLengthAndAgent

  @Test
  void signsEmptyLinesAndSendsNoHeaderForAnAbsentMessageIdAndReference() throws Exception {
    HttpRequest request = httpRequest(publishRequest());
    String bodySha256 = sha256("hello".getBytes(StandardCharsets.UTF_8));

    assertEquals(
        Map.of(
            "X-Celeris-Client-Id",
            Fixtures.CLIENT_ID,
            "X-Celeris-Timestamp",
            "1700000000000",
            "X-Celeris-Body-Sha256",
            bodySha256,
            "X-Celeris-Signature",
            expectedSignature("1700000000000\nroom-42\nchat\n\n\n" + bodySha256)),
        headers(request));
  } // end method signsEmptyLinesAndSendsNoHeaderForAnAbsentMessageIdAndReference

  @Test
  void theMessageIdAndTheReferenceEachChangeTheSignature() {
    Publisher publisher = Publisher.create(publisherOptions().build());

    for (String field : List.of("messageId", "reference")) {
      Set<String> signatures = new HashSet<>();

      for (String value : new String[] {null, "value-a", "value-b"}) {
        HttpPublishRequest.Builder request =
            "messageId".equals(field)
                ? publishRequest().messageId(value)
                : publishRequest().reference(value);
        signatures.add(
            publisher
                .httpRequest(request.build())
                .headers()
                .firstValue("X-Celeris-Signature")
                .get());
      }

      assertEquals(3, signatures.size(), field);
    }
  } // end method theMessageIdAndTheReferenceEachChangeTheSignature

  @Test
  void sendsTheRawBodyThatTheBodyHashCovers() throws Exception {
    Map<HttpPublishRequest.Builder, byte[]> cases =
        Map.of(
            publishRequest().payload("hello-서버"),
            "hello-서버".getBytes(StandardCharsets.UTF_8),
            publishRequest().payload(new byte[] {0, (byte) 255, (byte) 195, 40}),
            new byte[] {0, (byte) 255, (byte) 195, 40});

    try (LoopbackServer server = LoopbackServer.accepting()) {
      Publisher publisher = server.publisher(publisherOptions());

      for (Map.Entry<HttpPublishRequest.Builder, byte[]> entry : cases.entrySet()) {
        server.received.clear();
        publisher.httpPublish(entry.getKey().build()).get(10, TimeUnit.SECONDS);
        LoopbackServer.Received received = server.received.get(0);

        assertArrayEquals(entry.getValue(), received.body());
        assertEquals(sha256(received.body()), received.headers().getFirst("X-Celeris-Body-Sha256"));
      }
    }
  } // end method sendsTheRawBodyThatTheBodyHashCovers

  @Test
  void signsWithAFreshTimestampFromTheClockForEachCall() {
    Publisher publisher =
        Publisher.create(publisherOptions().clock(steppingClock(1_700_000_000_000L)).build());
    HttpRequest first = publisher.httpRequest(publishRequest().build());
    HttpRequest second = publisher.httpRequest(publishRequest().build());

    assertEquals("1700000000000", first.headers().firstValue("X-Celeris-Timestamp").get());
    assertEquals("1700000000001", second.headers().firstValue("X-Celeris-Timestamp").get());
    assertNotEquals(
        first.headers().firstValue("X-Celeris-Signature").get(),
        second.headers().firstValue("X-Celeris-Signature").get());
  } // end method signsWithAFreshTimestampFromTheClockForEachCall

  @Test
  void returnsTheMessageIdAndTheTimestampOfTheServersAnswer() throws Exception {
    try (LoopbackServer server = LoopbackServer.accepting()) {
      assertEquals(
          new HttpPublishResult("message-1", "2026-11-14T12:00:00.123456789+00:00"),
          server
              .publisher(publisherOptions())
              .httpPublish(publishRequest().build())
              .get(10, TimeUnit.SECONDS));
    }
  } // end method returnsTheMessageIdAndTheTimestampOfTheServersAnswer
} // end class PublisherRequestTest
