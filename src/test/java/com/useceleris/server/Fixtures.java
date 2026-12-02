package com.useceleris.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.useceleris.client.CelerisException;
import com.useceleris.client.Credentials;
import com.useceleris.client.ErrorCode;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import org.junit.jupiter.api.function.Executable;

/** Synthetic credentials and assertions the unit suites share. */
final class Fixtures {
  static final String CLIENT_ID = "synthetic-client";

  static final String SIGNING_SECRET = "synthetic-secret";

  static final String APP_ID = "app_0123456789abcdef0123456789abcdef";

  static final long PUBLISH_TIMESTAMP = 1_700_000_000_000L;

  private Fixtures() {}

  static Clock clockAt(long epochMilliseconds) {
    return Clock.fixed(Instant.ofEpochMilli(epochMilliseconds), ZoneOffset.UTC);
  } // end method clockAt

  static Signer signer(Clock clock) {
    return Signer.create(
        SignerOptions.builder()
            .clientId(CLIENT_ID)
            .signingSecret(SIGNING_SECRET)
            .clock(clock)
            .build());
  } // end method signer

  /** Publisher options with synthetic credentials and a fixed clock, which a test may change. */
  static PublisherOptions.Builder publisherOptions() {
    return PublisherOptions.builder()
        .appId(APP_ID)
        .clientId(CLIENT_ID)
        .signingSecret(SIGNING_SECRET)
        .clock(clockAt(PUBLISH_TIMESTAMP));
  } // end method publisherOptions

  /** A request for channel room-42, segment chat, with the text payload "hello". */
  static HttpPublishRequest.Builder publishRequest() {
    return HttpPublishRequest.builder().channel("room-42").segment("chat").payload("hello");
  } // end method publishRequest

  /** The reference's "scoped" vector claims. */
  static Claims scopedClaims() {
    return Claims.builder()
        .channels(ChannelScope.restricted("room-1"))
        .permissions(SegmentPermissions.restricted(new SegmentClaim("messages", true, false)))
        .build();
  } // end method scopedClaims

  static String decodedPayload(Credentials credentials) {
    return new String(Base64.getDecoder().decode(credentials.payload()), StandardCharsets.UTF_8);
  } // end method decodedPayload

  /** Asserts a configuration error with exactly this message, carrying no cause. */
  static CelerisException assertConfiguration(String message, Executable executable) {
    CelerisException failure = assertThrows(CelerisException.class, executable);
    assertEquals(ErrorCode.CONFIGURATION, failure.code());
    assertEquals(message, failure.getMessage());
    assertNull(failure.getCause());
    assertFalse(failure.field().isPresent());

    return failure;
  } // end method assertConfiguration
} // end class Fixtures
