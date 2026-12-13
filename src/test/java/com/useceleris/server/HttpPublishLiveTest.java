package com.useceleris.server;

import static com.useceleris.server.LiveStack.allPermissionClaims;
import static com.useceleris.server.LiveStack.client;
import static com.useceleris.server.LiveStack.connected;
import static com.useceleris.server.LiveStack.fixedClaims;
import static com.useceleris.server.LiveStack.next;
import static com.useceleris.server.LiveStack.publisherOptions;
import static com.useceleris.server.LiveStack.signerOptions;
import static com.useceleris.server.LiveStack.uniqueChannelReference;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.useceleris.client.CelerisClient;
import com.useceleris.client.Channel;
import com.useceleris.client.MessageMetadata;
import com.useceleris.client.Segment;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/** HTTP publish against a real Celeris stack, received through the real client. */
@Tag("live")
@Timeout(value = 3, unit = TimeUnit.MINUTES)
class HttpPublishLiveTest {
  private static final Duration DELIVERY_TIMEOUT = Duration.ofSeconds(15);

  // Subscriptions are not acknowledged; this gives one time to take effect.
  private static final long SUBSCRIPTION_SETTLE_MILLISECONDS = 1_500;

  record Delivery(byte[] payload, MessageMetadata metadata) {}

  @BeforeAll
  static void requireStack() {
    LiveStack.requireReachableStack();
  } // end method requireStack

  @Test
  void deliversAnHttpPublishToASubscribedClient() throws Exception {
    String reference = uniqueChannelReference("http");
    CelerisClient client =
        client(signerOptions(), fixedClaims(allPermissionClaims(reference).build()));

    try (Channel receiver = connected(client, reference)) {
      Segment chat = receiver.segment("chat");
      BlockingQueue<Delivery> deliveries = new LinkedBlockingQueue<>();
      chat.onMessage((payload, metadata) -> deliveries.add(new Delivery(payload, metadata)));
      chat.subscribe();
      Thread.sleep(SUBSCRIPTION_SETTLE_MILLISECONDS);

      String messageId = reference + "_http";
      HttpPublishResult result =
          Publisher.create(publisherOptions().build())
              .httpPublish(
                  HttpPublishRequest.builder()
                      .channel(reference)
                      .segment("chat")
                      .payload("hello over HTTP-서버")
                      .messageId(messageId)
                      .reference("http-publisher")
                      .build())
              .get(15, TimeUnit.SECONDS);
      Delivery delivery = next(deliveries, DELIVERY_TIMEOUT, "the HTTP publish");

      assertEquals(messageId, result.messageId());
      assertEquals(messageId, delivery.metadata().messageId());
      assertEquals("http-publisher", delivery.metadata().tokenReference());
      assertArrayEquals("hello over HTTP-서버".getBytes(StandardCharsets.UTF_8), delivery.payload());
    }
  } // end method deliversAnHttpPublishToASubscribedClient

  @Test
  void refusesAnAppIdThatIsNotTheAppOfTheApiKey() {
    Publisher publisher =
        Publisher.create(publisherOptions().appId("app_00000000000000000000000000000000").build());
    ExecutionException failure =
        assertThrows(
            ExecutionException.class,
            () ->
                publisher
                    .httpPublish(
                        HttpPublishRequest.builder()
                            .channel(uniqueChannelReference("http-app"))
                            .segment("chat")
                            .payload("refused")
                            .build())
                    .get(15, TimeUnit.SECONDS));
    HttpPublishException refusal = assertInstanceOf(HttpPublishException.class, failure.getCause());

    assertEquals(403, refusal.status());
    assertEquals(Optional.of("API key is not for this app id"), refusal.serverMessage());
  } // end method refusesAnAppIdThatIsNotTheAppOfTheApiKey
} // end class HttpPublishLiveTest
