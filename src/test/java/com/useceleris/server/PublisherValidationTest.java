package com.useceleris.server;

import static com.useceleris.server.Fixtures.assertConfiguration;
import static com.useceleris.server.Fixtures.publishRequest;
import static com.useceleris.server.Fixtures.publisherOptions;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import com.useceleris.client.CelerisException;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * Invalid publisher options are refused when the publisher is made, and invalid requests when they
 * are built, so nothing is sent. Each failure names the field and the rule, never the value.
 */
class PublisherValidationTest {
  private static final String MARKER = "synthetic-sensitive-marker";

  private static final String OPTIONS = "Invalid publisher options. ";

  private static final String REQUEST = "Invalid HTTP publish request. ";

  private static final String BASE_URL_PARTS =
      "baseUrl: Must not contain a username, a password, a query string or a fragment.";

  private static final String APP_ID_CHARACTERS =
      "appId: Must contain only ASCII letters, digits or underscores (_).";

  @Test
  void refusesInvalidOptionsAtConstruction() {
    Map<PublisherOptions.Builder, String> cases = new LinkedHashMap<>();
    cases.put(publisherOptions().clientId(null), "clientId: Required.");
    cases.put(publisherOptions().clientId(""), "clientId: Must not be empty.");
    cases.put(
        publisherOptions().clientId("client:" + MARKER),
        "clientId: Must not contain a colon, CR or LF.");
    cases.put(
        publisherOptions().clientId("c".repeat(129)), "clientId: Must be at most 128 UTF-8 bytes.");
    cases.put(publisherOptions().signingSecret(""), "signingSecret: Must not be empty.");
    cases.put(
        publisherOptions().baseUrl("wss://realtime.example.com/" + MARKER),
        "baseUrl: Must be an absolute http or https URL.");
    cases.put(
        publisherOptions().baseUrl("/celeris/" + MARKER),
        "baseUrl: Must be an absolute http or https URL.");
    cases.put(
        publisherOptions().baseUrl("https://user:" + MARKER + "@realtime.example.com"),
        BASE_URL_PARTS);
    cases.put(
        publisherOptions().baseUrl("https://realtime.example.com/?region=" + MARKER),
        BASE_URL_PARTS);
    cases.put(
        publisherOptions().baseUrl("https://realtime.example.com/#" + MARKER), BASE_URL_PARTS);
    cases.put(publisherOptions().appId(null), "appId: Required.");
    cases.put(publisherOptions().appId(""), "appId: Must not be empty.");

    for (String appId : new String[] {"app.1", "app-1", "app/1", "app 1", "appé1"}) {
      cases.put(publisherOptions().appId(appId + MARKER), APP_ID_CHARACTERS);
    }

    cases.forEach(
        (options, rule) -> {
          CelerisException failure = assertConfiguration(OPTIONS + rule, options::build);

          assertFalse(failure.getMessage().contains(MARKER), rule);
        });

    assertConfiguration(
        OPTIONS + "clientId: Required. signingSecret: Required. appId: Required.",
        () -> PublisherOptions.builder().build());
  } // end method refusesInvalidOptionsAtConstruction

  @Test
  void refusesInvalidRequestsBeforeAnyRequest() {
    Map<HttpPublishRequest.Builder, String> cases = new LinkedHashMap<>();
    cases.put(
        publishRequest().channel("room 42"),
        "channel: Must contain only ASCII letters, digits, hyphens (-) or underscores (_).");
    cases.put(
        publishRequest().channel("c".repeat(129)), "channel: Must be at most 128 characters.");
    cases.put(publishRequest().segment(""), "segment: Must not be empty.");
    cases.put(publishRequest().segment("chat\nroom"), "segment: Must not contain CR or LF.");
    cases.put(
        publishRequest().segment("chat\troom"), "segment: Must not contain control characters.");
    cases.put(publishRequest().payload((byte[]) null), "payload: Required.");
    cases.put(publishRequest().payload(""), "payload: Must not be empty.");
    cases.put(publishRequest().payload(new byte[0]), "payload: Must not be empty.");

    for (String field : new String[] {"messageId", "reference"}) {
      Map<String, String> values =
          Map.of(
              "",
              "Must not be empty.",
              "order 17",
              "Must contain only visible ASCII characters.",
              "заказ",
              "Must contain only visible ASCII characters.",
              "m".repeat(129),
              "Must be at most 128 characters.");

      values.forEach(
          (value, rule) ->
              cases.put(
                  "messageId".equals(field)
                      ? publishRequest().messageId(value)
                      : publishRequest().reference(value),
                  field + ": " + rule));
    }

    cases.forEach((request, rule) -> assertConfiguration(REQUEST + rule, request::build));
    assertConfiguration(
        REQUEST + "channel: Required. segment: Required. payload: Required.",
        () -> HttpPublishRequest.builder().build());
  } // end method refusesInvalidRequestsBeforeAnyRequest

  @Test
  void acceptsTheLongestChannelMessageIdAndReference() {
    Publisher publisher = Publisher.create(publisherOptions().build());
    String visible = "!" + "m".repeat(126) + "~";
    HttpPublishRequest request =
        publishRequest().channel("c".repeat(128)).messageId(visible).reference(visible).build();

    assertEquals(
        visible, publisher.httpRequest(request).headers().firstValue("X-Celeris-Message-Id").get());
    assertEquals(
        visible, publisher.httpRequest(request).headers().firstValue("X-Celeris-Reference").get());
  } // end method acceptsTheLongestChannelMessageIdAndReference
} // end class PublisherValidationTest
