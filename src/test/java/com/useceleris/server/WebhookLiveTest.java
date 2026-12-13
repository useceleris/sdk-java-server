package com.useceleris.server;

import static com.useceleris.server.LiveStack.publisherOptions;
import static com.useceleris.server.LiveStack.uniqueChannelReference;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.useceleris.server.WebhookReceiver.Delivery;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** A webhook delivery of an HTTP publish, received on this host and verified. */
@Tag("live")
@Timeout(value = 3, unit = TimeUnit.MINUTES)
class WebhookLiveTest {
  private static final Duration DELIVERY_TIMEOUT = Duration.ofSeconds(15);

  private static final long POLL_MILLISECONDS = 100;

  @BeforeAll
  static void requireStack() {
    LiveStack.requireReachableStack();
  } // end method requireStack

  @Test
  void deliversAVerifiableWebhookForAnHttpPublish() throws Exception {
    String secret = LiveStack.ENVIRONMENT.get("CELERIS_WEBHOOK_SECRET");
    int port = Integer.parseInt(LiveStack.ENVIRONMENT.get("CELERIS_WEBHOOK_PORT"));
    String reference = uniqueChannelReference("webhook");
    String messageId = reference + "_webhook";
    byte[] payload = "héllo wörld ✓".getBytes(StandardCharsets.UTF_8);

    try (WebhookReceiver receiver = new WebhookReceiver(port)) {
      Publisher.create(publisherOptions().build())
          .httpPublish(
              HttpPublishRequest.builder()
                  .channel(reference)
                  .segment("chat")
                  .payload(payload)
                  .messageId(messageId)
                  .reference("sdk-live-webhook")
                  .build())
          .get(15, TimeUnit.SECONDS);

      Delivery delivery = awaitMessageDelivery(receiver, messageId);
      JsonNode event = findMessageEvent(delivery, messageId);

      assertNotNull(event);
      assertDoesNotThrow(
          () -> WebhookVerifier.verify(delivery.signatureHeader(), delivery.body(), secret));

      byte[] changedBody = delivery.body().clone();
      changedBody[0]++;
      WebhookVerificationException refusal =
          assertThrows(
              WebhookVerificationException.class,
              () -> WebhookVerifier.verify(delivery.signatureHeader(), changedBody, secret));
      assertEquals(WebhookVerificationException.Reason.SIGNATURE_MISMATCH, refusal.reason());

      JsonNode data = event.get("data");
      assertEquals(reference, data.get("channel").asString());
      assertEquals("chat", data.get("segment").asString());
      assertEquals("sdk-live-webhook", data.get("token_reference").asString());
      assertArrayEquals(payload, Base64.getDecoder().decode(data.get("payload_base64").asString()));
    }
  } // end method deliversAVerifiableWebhookForAnHttpPublish

  private static Delivery awaitMessageDelivery(WebhookReceiver receiver, String messageId)
      throws InterruptedException {
    long deadline = System.nanoTime() + DELIVERY_TIMEOUT.toNanos();

    while (System.nanoTime() < deadline) {
      for (Delivery delivery : receiver.deliveries) {
        if (findMessageEvent(delivery, messageId) != null) {
          return delivery;
        }
      }

      Thread.sleep(POLL_MILLISECONDS);
    }

    throw new AssertionError(
        "No message delivery for the published message arrived. Requests received: "
            + receiver.deliveries.size());
  } // end method awaitMessageDelivery

  private static JsonNode findMessageEvent(Delivery delivery, String messageId) {
    JsonNode events;

    try {
      events = JsonMapper.builder().build().readTree(delivery.body()).get("events");
    } catch (RuntimeException notJson) {
      return null;
    }

    if (events == null) {
      return null;
    }

    for (JsonNode event : events) {
      JsonNode data = event.get("data");

      if ("message".equals(event.path("type").asString())
          && data != null
          && messageId.equals(data.path("event_id").asString())) {
        return event;
      }
    }

    return null;
  } // end method findMessageEvent
} // end class WebhookLiveTest
