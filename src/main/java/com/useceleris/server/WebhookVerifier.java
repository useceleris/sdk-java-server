package com.useceleris.server;

import com.useceleris.client.CelerisException;
import com.useceleris.client.ErrorCode;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Clock;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * Verifies the {@code Celeris-Signature} header of a webhook delivery. The header is {@code t={unix
 * seconds},v1={hex HMAC-SHA256}}, and the HMAC covers {@code "{t}.{body}"} with the secret of the
 * endpoint. Verify the raw body bytes before you parse them.
 *
 * <pre>{@code
 * WebhookVerifier.verify(signatureHeader, body, secret);
 * }</pre>
 */
public final class WebhookVerifier {
  private WebhookVerifier() {}

  /**
   * Verifies one delivery against the system clock, with a tolerance of 300 seconds.
   *
   * @param signatureHeader the value of the {@code Celeris-Signature} header
   * @param body the body bytes exactly as received
   * @param secret the {@code whsec_} secret of the endpoint
   * @throws WebhookVerificationException when the header is malformed, the signature does not match
   *     or the timestamp is outside the tolerance
   * @throws CelerisException with {@link ErrorCode#CONFIGURATION} when an argument is null or the
   *     secret is empty
   */
  public static void verify(String signatureHeader, byte[] body, String secret) {
    verify(
        signatureHeader,
        body,
        secret,
        Constants.DEFAULT_WEBHOOK_TOLERANCE_SECONDS,
        Clock.systemUTC());
  } // end method verify

  /**
   * Verifies one delivery against the clock, with the tolerance. It returns when the delivery is
   * valid. It checks the header first, then the signature, then the time.
   *
   * @param signatureHeader the value of the {@code Celeris-Signature} header
   * @param body the body bytes exactly as received
   * @param secret the {@code whsec_} secret of the endpoint
   * @param toleranceSeconds the largest difference in seconds between the clock and {@code t}, 0 or
   *     more
   * @param clock the clock that gives the current time
   * @throws WebhookVerificationException when the header is malformed, the signature does not match
   *     or the timestamp is outside the tolerance
   * @throws CelerisException with {@link ErrorCode#CONFIGURATION} when an argument is null, the
   *     secret is empty or the tolerance is negative
   */
  public static void verify(
      String signatureHeader, byte[] body, String secret, long toleranceSeconds, Clock clock) {
    Validation.validateWebhookVerification(signatureHeader, body, secret, toleranceSeconds, clock);

    String timestamp = null;
    List<String> signatures = new ArrayList<>();

    // Split with a negative limit, so an empty item at the end is kept and is malformed.
    for (String item : signatureHeader.split(",", -1)) {
      int equals = item.indexOf('=');

      if (equals < 0) {
        throw new WebhookVerificationException(
            WebhookVerificationException.Reason.MALFORMED_HEADER);
      }

      String key = item.substring(0, equals);
      String value = item.substring(equals + 1);

      if (key.equals("t")) {
        if (timestamp != null || !value.matches("[0-9]{1,15}")) {
          throw new WebhookVerificationException(
              WebhookVerificationException.Reason.MALFORMED_HEADER);
        }

        timestamp = value;
      } else if (key.equals("v1")) {
        if (!value.matches("[0-9a-f]{64}")) {
          throw new WebhookVerificationException(
              WebhookVerificationException.Reason.MALFORMED_HEADER);
        }

        signatures.add(value);
      }
    }

    if (timestamp == null || signatures.isEmpty()) {
      throw new WebhookVerificationException(WebhookVerificationException.Reason.MALFORMED_HEADER);
    }

    byte[] expected;

    try {
      Mac mac = Mac.getInstance(Constants.SIGNATURE_ALGORITHM);
      mac.init(
          new SecretKeySpec(
              secret.getBytes(StandardCharsets.UTF_8), Constants.SIGNATURE_ALGORITHM));
      mac.update((timestamp + ".").getBytes(StandardCharsets.US_ASCII));
      expected = HexFormat.of().formatHex(mac.doFinal(body)).getBytes(StandardCharsets.US_ASCII);
    } catch (GeneralSecurityException unavailable) {
      throw new CelerisException(
          ErrorCode.CONFIGURATION,
          "Webhook verification requires HmacSHA256, which this runtime does not provide.");
    }

    boolean matched = false;

    // Every v1 is compared, so the time taken does not show which one matched.
    for (String signature : signatures) {
      matched |= MessageDigest.isEqual(expected, signature.getBytes(StandardCharsets.US_ASCII));
    }

    if (!matched) {
      throw new WebhookVerificationException(
          WebhookVerificationException.Reason.SIGNATURE_MISMATCH);
    }

    long now = clock.instant().getEpochSecond();

    if (Math.abs(now - Long.parseLong(timestamp)) > toleranceSeconds) {
      throw new WebhookVerificationException(
          WebhookVerificationException.Reason.TIMESTAMP_OUTSIDE_TOLERANCE);
    }
  } // end method verify
} // end class WebhookVerifier
