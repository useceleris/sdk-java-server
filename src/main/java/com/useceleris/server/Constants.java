package com.useceleris.server;

import java.time.Duration;

/**
 * Every fixed value the package uses, in one place. None of these is part of the public surface.
 */
final class Constants {
  private Constants() {}

  // The latest timestamp the server accepts: the last millisecond of the year 9999.
  static final long MAXIMUM_TIMESTAMP = 253_402_300_799_999L;

  // The server's largest replay lookback: an unsigned 32-bit millisecond count.
  static final Duration MAXIMUM_REPLAY_LOOKBACK = Duration.ofMillis(4_294_967_295L);

  // The longest channel reference the server accepts.
  static final int MAXIMUM_CHANNEL_REFERENCE_LENGTH = 128;

  // Matches MAX_CLIENT_ID_LENGTH in celeris-realtime.
  static final int MAXIMUM_CLIENT_ID_BYTES = 128;

  // The signature is the hex HMAC-SHA256 of the encoded payload, keyed with the signing secret.
  static final String SIGNATURE_ALGORITHM = "HmacSHA256";

  // An HTTP publish sends the hex SHA-256 of its body in X-Celeris-Body-Sha256.
  static final String BODY_HASH_ALGORITHM = "SHA-256";

  static final String DEFAULT_BASE_URL = "https://realtime.useceleris.com";

  // The server accepts an X-Celeris-Message-Id and an X-Celeris-Reference of 1 to 128 visible
  // ASCII characters.
  static final int MAXIMUM_PUBLISH_HEADER_LENGTH = 128;

  // The largest integer that a JavaScript number holds exactly: the reference reads the wait time
  // of a refusal only within this range.
  static final long MAXIMUM_SAFE_INTEGER = 9_007_199_254_740_991L;

  // The deepest JSON answer that is read; the server's answers have one level.
  static final int MAXIMUM_JSON_DEPTH = 64;

  // The largest difference in seconds between the clock and the t of a webhook signature that
  // WebhookVerifier.verify accepts by default.
  static final long DEFAULT_WEBHOOK_TOLERANCE_SECONDS = 300;
} // end class Constants
