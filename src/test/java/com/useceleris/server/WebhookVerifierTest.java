package com.useceleris.server;

import static com.useceleris.server.Fixtures.assertConfiguration;
import static java.util.stream.Collectors.toSet;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.useceleris.server.WebhookVerificationException.Reason;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Stream;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import org.junit.jupiter.api.function.Executable;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * WebhookVerifier against the shared vectors, the example deliveries and section 17 of the test
 * catalogue. The expected signatures come from the vector file or from a second HMAC computed here
 * with javax.crypto.
 */
class WebhookVerifierTest {
  private static final String SECRET = "whsec_synthetic0123456789abcdefghijkl";

  private static final long TIMESTAMP = 1_700_000_000L;

  private static final byte[] BODY =
      "{\"events\":[{\"id\":\"evt_1\",\"type\":\"test\"}]}".getBytes(StandardCharsets.UTF_8);

  private static final String VALID_V1 =
      hmac(SECRET, TIMESTAMP + "." + new String(BODY, StandardCharsets.UTF_8));

  private static final String OTHER_V1 = "0".repeat(64);

  private static final String VALID_HEADER = "t=" + TIMESTAMP + ",v1=" + VALID_V1;

  @TestFactory
  Stream<DynamicTest> everySharedVectorVerifies() throws IOException {
    List<JsonNode> vectors = new ArrayList<>();

    try (InputStream input =
        Objects.requireNonNull(
            WebhookVerifierTest.class.getResourceAsStream("/webhook-signing-vectors.json"))) {
      JsonMapper.builder().build().readTree(input).forEach(vectors::add);
    }

    assertEquals(4, vectors.size());

    return vectors.stream()
        .map(
            vector ->
                DynamicTest.dynamicTest(
                    vector.get("name").asString(),
                    () ->
                        WebhookVerifier.verify(
                            vector.get("signature_header").asString(),
                            vector.get("body").asString().getBytes(StandardCharsets.UTF_8),
                            vector.get("secret").asString(),
                            Constants.DEFAULT_WEBHOOK_TOLERANCE_SECONDS,
                            clockAtSecond(vector.get("timestamp").longValue()))));
  } // end method everySharedVectorVerifies

  @TestFactory
  Stream<DynamicTest> everyExampleDeliveryGivesItsExpectedResult() throws IOException {
    List<JsonNode> examples = new ArrayList<>();

    try (InputStream input =
        Objects.requireNonNull(
            WebhookVerifierTest.class.getResourceAsStream("/webhook-delivery-examples.json"))) {
      JsonMapper.builder().build().readTree(input).forEach(examples::add);
    }

    assertEquals(31, examples.size());
    assertEquals(
        Set.of("valid", "malformed_header", "signature_mismatch", "timestamp_outside_tolerance"),
        examples.stream().map(example -> example.get("expect").asString()).collect(toSet()));

    return examples.stream()
        .map(
            example ->
                DynamicTest.dynamicTest(
                    example.get("name").asString(), () -> assertExample(example)));
  } // end method everyExampleDeliveryGivesItsExpectedResult

  private static void assertExample(JsonNode example) {
    String name = example.get("name").asString();
    String expect = example.get("expect").asString();
    Executable verification =
        () ->
            WebhookVerifier.verify(
                example.get("signature_header").asString(),
                Base64.getDecoder().decode(example.get("body_base64").asString()),
                example.get("secret").asString(),
                Constants.DEFAULT_WEBHOOK_TOLERANCE_SECONDS,
                clockAtSecond(example.get("now").longValue()));

    if (expect.equals("valid")) {
      assertDoesNotThrow(verification, name);

      return;
    }

    WebhookVerificationException refusal =
        assertThrows(WebhookVerificationException.class, verification, name);
    assertEquals(Reason.valueOf(expect.toUpperCase(Locale.ROOT)), refusal.reason(), name);
  } // end method assertExample

  @Test
  void aWrongSecretAChangedBodyOrAChangedTimestampIsASignatureMismatch() {
    assertRefused(
        Reason.SIGNATURE_MISMATCH, () -> verify(VALID_HEADER, BODY, SECRET + "x", TIMESTAMP));

    byte[] changedBody = BODY.clone();
    changedBody[3]++;
    assertRefused(
        Reason.SIGNATURE_MISMATCH, () -> verify(VALID_HEADER, changedBody, SECRET, TIMESTAMP));

    String changedTimestamp = "t=" + (TIMESTAMP + 1) + ",v1=" + VALID_V1;
    assertRefused(
        Reason.SIGNATURE_MISMATCH, () -> verify(changedTimestamp, BODY, SECRET, TIMESTAMP + 1));
  } // end method aWrongSecretAChangedBodyOrAChangedTimestampIsASignatureMismatch

  @Test
  void theDefaultToleranceIs300SecondsInThePastAndTheFuture() {
    assertEquals(300, Constants.DEFAULT_WEBHOOK_TOLERANCE_SECONDS);
    assertDoesNotThrow(() -> verify(VALID_HEADER, BODY, SECRET, TIMESTAMP + 300));
    assertDoesNotThrow(() -> verify(VALID_HEADER, BODY, SECRET, TIMESTAMP - 300));
    assertRefused(
        Reason.TIMESTAMP_OUTSIDE_TOLERANCE,
        () -> verify(VALID_HEADER, BODY, SECRET, TIMESTAMP + 301));
    assertRefused(
        Reason.TIMESTAMP_OUTSIDE_TOLERANCE,
        () -> verify(VALID_HEADER, BODY, SECRET, TIMESTAMP - 301));
  } // end method theDefaultToleranceIs300SecondsInThePastAndTheFuture

  @Test
  void theClockIsReadInWholeSecondsRoundedDown() {
    Clock lastMillisecond = Fixtures.clockAt((TIMESTAMP + 300) * 1000 + 999);
    assertDoesNotThrow(
        () -> WebhookVerifier.verify(VALID_HEADER, BODY, SECRET, 300, lastMillisecond));
  } // end method theClockIsReadInWholeSecondsRoundedDown

  @Test
  void aCustomToleranceReplacesTheDefault() {
    assertDoesNotThrow(() -> verifyWithTolerance(10, TIMESTAMP + 10));
    assertRefused(
        Reason.TIMESTAMP_OUTSIDE_TOLERANCE, () -> verifyWithTolerance(10, TIMESTAMP + 11));
    assertDoesNotThrow(() -> verifyWithTolerance(1000, TIMESTAMP - 1000));
  } // end method aCustomToleranceReplacesTheDefault

  @Test
  void aToleranceOfZeroPassesOnlyInTheSameSecond() {
    assertDoesNotThrow(() -> verifyWithTolerance(0, TIMESTAMP));
    assertRefused(Reason.TIMESTAMP_OUTSIDE_TOLERANCE, () -> verifyWithTolerance(0, TIMESTAMP + 1));
    assertRefused(Reason.TIMESTAMP_OUTSIDE_TOLERANCE, () -> verifyWithTolerance(0, TIMESTAMP - 1));
  } // end method aToleranceOfZeroPassesOnlyInTheSameSecond

  @Test
  void theSignatureIsCheckedBeforeTheTime() {
    assertRefused(
        Reason.SIGNATURE_MISMATCH,
        () -> verify("t=" + TIMESTAMP + ",v1=" + OTHER_V1, BODY, SECRET, TIMESTAMP + 10_000));
  } // end method theSignatureIsCheckedBeforeTheTime

  @Test
  void malformedHeadersAreRefused() {
    String v1 = ",v1=" + VALID_V1;
    Map<String, String> cases = new LinkedHashMap<>();
    cases.put("empty", "");
    cases.put("no t", "v1=" + VALID_V1);
    cases.put("no v1", "t=" + TIMESTAMP);
    cases.put("t with a letter", "t=17000000a0" + v1);
    cases.put("t of 16 digits", "t=1" + "0".repeat(15) + v1);
    cases.put("empty t", "t=" + v1);
    cases.put("two t", "t=" + TIMESTAMP + ",t=" + TIMESTAMP + v1);
    cases.put("v1 of 63 characters", "t=" + TIMESTAMP + ",v1=" + VALID_V1.substring(1));
    cases.put("v1 of 65 characters", VALID_HEADER + "0");
    cases.put("v1 in uppercase", "t=" + TIMESTAMP + ",v1=" + "A".repeat(64));
    cases.put("v1 with a non-hex character", "t=" + TIMESTAMP + ",v1=" + "g".repeat(64));
    cases.put("an item without =", VALID_HEADER + ",v0");
    cases.put("an empty item at the end", VALID_HEADER + ",");
    cases.put("a space after the comma", "t=" + TIMESTAMP + ", v1=" + VALID_V1);
    cases.put("t with a plus sign", "t=+" + TIMESTAMP + v1);
    cases.put("t with a minus sign", "t=-" + TIMESTAMP + v1);
    cases.put("t with a decimal point", "t=" + TIMESTAMP + ".0" + v1);
    cases.put("t with a non-ASCII digit", "t=170000000٠" + v1);

    cases.forEach(
        (name, header) ->
            assertEquals(
                Reason.MALFORMED_HEADER,
                assertThrows(
                        WebhookVerificationException.class,
                        () -> verify(header, BODY, SECRET, TIMESTAMP),
                        name)
                    .reason(),
                name));
  } // end method malformedHeadersAreRefused

  @Test
  void itemsWithOtherKeysAreIgnoredInAnyPosition() {
    String t = "t=" + TIMESTAMP;
    String v1 = "v1=" + VALID_V1;
    List<String> headers =
        List.of(
            "v0=" + OTHER_V1 + "," + t + "," + v1,
            t + ",foo=bar," + v1,
            t + "," + v1 + ",v2=not hex at all",
            "foo=," + t + ",v0==," + v1 + ",=bar");

    for (String header : headers) {
      assertDoesNotThrow(() -> verify(header, BODY, SECRET, TIMESTAMP), header);
    }
  } // end method itemsWithOtherKeysAreIgnoredInAnyPosition

  @Test
  void oneMatchingV1AmongSeveralVerifies() {
    String t = "t=" + TIMESTAMP;
    String valid = ",v1=" + VALID_V1;
    String other = ",v1=" + OTHER_V1;

    for (String header :
        List.of(t + valid + other + other, t + other + valid + other, t + other + other + valid)) {
      assertDoesNotThrow(() -> verify(header, BODY, SECRET, TIMESTAMP), header);
    }

    assertRefused(
        Reason.SIGNATURE_MISMATCH,
        () -> verify(t + other + ",v1=" + "1".repeat(64), BODY, SECRET, TIMESTAMP));
  } // end method oneMatchingV1AmongSeveralVerifies

  @Test
  void aTimestampWithLeadingZerosIsSignedAsSent() {
    byte[] body = "body".getBytes(StandardCharsets.UTF_8);
    String asSent = hmac(SECRET, "0001700000000.body");
    String asNumber = hmac(SECRET, "1700000000.body");

    assertDoesNotThrow(() -> verify("t=0001700000000,v1=" + asSent, body, SECRET, TIMESTAMP));
    assertRefused(
        Reason.SIGNATURE_MISMATCH,
        () -> verify("t=0001700000000,v1=" + asNumber, body, SECRET, TIMESTAMP));
  } // end method aTimestampWithLeadingZerosIsSignedAsSent

  @Test
  void anEmptyBodyVerifies() {
    String header = "t=" + TIMESTAMP + ",v1=" + hmac(SECRET, TIMESTAMP + ".");

    assertDoesNotThrow(() -> verify(header, new byte[0], SECRET, TIMESTAMP));
  } // end method anEmptyBodyVerifies

  @Test
  void theShortFormUsesTheSystemClock() {
    long now = Instant.now().getEpochSecond();
    String header =
        "t=" + now + ",v1=" + hmac(SECRET, now + "." + new String(BODY, StandardCharsets.UTF_8));

    assertDoesNotThrow(() -> WebhookVerifier.verify(header, BODY, SECRET));
    assertRefused(
        Reason.TIMESTAMP_OUTSIDE_TOLERANCE,
        () -> WebhookVerifier.verify(VALID_HEADER, BODY, SECRET));
  } // end method theShortFormUsesTheSystemClock

  @Test
  void invalidArgumentsNameTheirField() {
    String prefix = "Invalid webhook verification. ";
    Clock clock = clockAtSecond(TIMESTAMP);

    assertConfiguration(
        prefix + "secret: Must not be empty.",
        () -> WebhookVerifier.verify(VALID_HEADER, BODY, ""));
    assertConfiguration(
        prefix + "toleranceSeconds: Must be 0 or more.",
        () -> WebhookVerifier.verify(VALID_HEADER, BODY, SECRET, -1, clock));
    assertConfiguration(
        prefix
            + "signatureHeader: Required. body: Required. secret: Required."
            + " toleranceSeconds: Must be 0 or more. clock: Required.",
        () -> WebhookVerifier.verify(null, null, null, Long.MIN_VALUE, null));
  } // end method invalidArgumentsNameTheirField

  @Test
  void theErrorHoldsNoSecretHeaderSignatureOrBody() {
    String body = "{\"events\":[{\"id\":\"evt_synthetic_marker\"}]}";
    List<WebhookVerificationException> failures =
        List.of(
            assertThrows(
                WebhookVerificationException.class,
                () -> verify(VALID_HEADER + "," + SECRET, BODY, SECRET, TIMESTAMP)),
            assertThrows(
                WebhookVerificationException.class,
                () ->
                    verify(VALID_HEADER, body.getBytes(StandardCharsets.UTF_8), SECRET, TIMESTAMP)),
            assertThrows(
                WebhookVerificationException.class,
                () -> verify(VALID_HEADER, BODY, SECRET, TIMESTAMP + 301)));

    assertEquals(
        List.of(
            Reason.MALFORMED_HEADER, Reason.SIGNATURE_MISMATCH, Reason.TIMESTAMP_OUTSIDE_TOLERANCE),
        failures.stream().map(WebhookVerificationException::reason).toList());

    for (WebhookVerificationException failure : failures) {
      assertNull(failure.getCause());
      assertEquals(0, failure.getStackTrace().length);

      for (String rendering : List.of(String.valueOf(failure.getMessage()), failure.toString())) {
        for (String hidden :
            List.of(SECRET, VALID_V1, String.valueOf(TIMESTAMP), "evt_synthetic_marker", "evt_1")) {
          assertFalse(rendering.contains(hidden), rendering);
        }
      }
    }
  } // end method theErrorHoldsNoSecretHeaderSignatureOrBody

  private static void verify(String header, byte[] body, String secret, long nowSeconds) {
    WebhookVerifier.verify(
        header,
        body,
        secret,
        Constants.DEFAULT_WEBHOOK_TOLERANCE_SECONDS,
        clockAtSecond(nowSeconds));
  } // end method verify

  private static void verifyWithTolerance(long toleranceSeconds, long nowSeconds) {
    WebhookVerifier.verify(VALID_HEADER, BODY, SECRET, toleranceSeconds, clockAtSecond(nowSeconds));
  } // end method verifyWithTolerance

  private static void assertRefused(Reason reason, Executable executable) {
    assertEquals(reason, assertThrows(WebhookVerificationException.class, executable).reason());
  } // end method assertRefused

  private static Clock clockAtSecond(long epochSeconds) {
    return Fixtures.clockAt(epochSeconds * 1000);
  } // end method clockAtSecond

  /** The lowercase hex HMAC-SHA256 of the text, computed apart from the code under test. */
  private static String hmac(String secret, String text) {
    try {
      Mac mac = Mac.getInstance("HmacSHA256");
      mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));

      return HexFormat.of().formatHex(mac.doFinal(text.getBytes(StandardCharsets.UTF_8)));
    } catch (GeneralSecurityException unavailable) {
      throw new AssertionError(unavailable);
    }
  } // end method hmac
} // end class WebhookVerifierTest
