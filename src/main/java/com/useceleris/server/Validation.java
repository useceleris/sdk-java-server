package com.useceleris.server;

import com.useceleris.client.CelerisException;
import com.useceleris.client.ErrorCode;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Every string that is signed must be well-formed UTF-16, so its UTF-8 bytes are exactly the text
 * the caller passed (D-003). Failures name the field and the rule, never the value.
 */
final class Validation {
  private Validation() {}

  private static final String REQUIRED = "Required";

  private static final String EMPTY = "Must not be empty";

  private static final String UNPAIRED_SURROGATE = "Must not contain unpaired UTF-16 surrogates";

  private static final String ABSOLUTE_HTTP_URL = "Must be an absolute http or https URL";

  static void validateSignerOptions(@Nullable String clientId, @Nullable String signingSecret) {
    List<String> failures = new ArrayList<>();
    addSignerOptionFailures(failures, clientId, signingSecret);
    throwIfFailed("signer options", failures);
  } // end method validateSignerOptions

  static void validatePublisherOptions(
      @Nullable String clientId,
      @Nullable String signingSecret,
      @Nullable String appId,
      String baseUrl) {
    List<String> failures = new ArrayList<>();
    addSignerOptionFailures(failures, clientId, signingSecret);

    if (appId == null) {
      failures.add(failure("appId", REQUIRED));
    } else if (appId.isEmpty()) {
      failures.add(failure("appId", EMPTY));
    } else if (!appId.matches("[a-zA-Z0-9_]+")) {
      failures.add(failure("appId", "Must contain only ASCII letters, digits or underscores (_)"));
    }

    String baseUrlRule = baseUrlRule(baseUrl);

    if (baseUrlRule != null) {
      failures.add(failure("baseUrl", baseUrlRule));
    }

    throwIfFailed("publisher options", failures);
  } // end method validatePublisherOptions

  static void validateHttpPublishRequest(
      @Nullable String channel,
      @Nullable String segment,
      byte @Nullable [] payload,
      @Nullable String messageId,
      @Nullable String reference) {
    List<String> failures = new ArrayList<>();
    String channelRule = channel == null ? REQUIRED : channelReferenceRule(channel);

    if (channelRule != null) {
      failures.add(failure("channel", channelRule));
    }

    String segmentRule = segment == null ? REQUIRED : publishSegmentRule(segment);

    if (segmentRule != null) {
      failures.add(failure("segment", segmentRule));
    }

    if (payload == null) {
      failures.add(failure("payload", REQUIRED));
    } else if (payload.length == 0) {
      failures.add(failure("payload", EMPTY));
    }

    String messageIdRule = messageId == null ? null : publishHeaderRule(messageId);

    if (messageIdRule != null) {
      failures.add(failure("messageId", messageIdRule));
    }

    String referenceRule = reference == null ? null : publishHeaderRule(reference);

    if (referenceRule != null) {
      failures.add(failure("reference", referenceRule));
    }

    throwIfFailed("HTTP publish request", failures);
  } // end method validateHttpPublishRequest

  static void validateWebhookVerification(
      @Nullable String signatureHeader,
      byte @Nullable [] body,
      @Nullable String secret,
      long toleranceSeconds,
      @Nullable Clock clock) {
    List<String> failures = new ArrayList<>();

    if (signatureHeader == null) {
      failures.add(failure("signatureHeader", REQUIRED));
    }

    if (body == null) {
      failures.add(failure("body", REQUIRED));
    }

    if (secret == null) {
      failures.add(failure("secret", REQUIRED));
    } else if (secret.isEmpty()) {
      failures.add(failure("secret", EMPTY));
    }

    if (toleranceSeconds < 0) {
      failures.add(failure("toleranceSeconds", "Must be 0 or more"));
    }

    if (clock == null) {
      failures.add(failure("clock", REQUIRED));
    }

    throwIfFailed("webhook verification", failures);
  } // end method validateWebhookVerification

  private static void addSignerOptionFailures(
      List<String> failures, @Nullable String clientId, @Nullable String signingSecret) {
    String clientIdRule = clientId == null ? REQUIRED : clientIdRule(clientId);
    String signingSecretRule = signingSecret == null ? REQUIRED : textRule(signingSecret);

    if (clientIdRule != null) {
      failures.add(failure("clientId", clientIdRule));
    }

    if (signingSecretRule != null) {
      failures.add(failure("signingSecret", signingSecretRule));
    }
  } // end method addSignerOptionFailures

  static void validateClaims(
      @Nullable ChannelScope channels,
      @Nullable SegmentPermissions permissions,
      @Nullable String reference,
      @Nullable Replay replay) {
    List<String> failures = new ArrayList<>();

    if (channels == null) {
      failures.add(failure("channels", REQUIRED));
    } else if (channels.references != null) {
      addChannelReferenceFailures(failures, channels.references);
    }

    if (permissions == null) {
      failures.add(failure("permissions", REQUIRED));
    } else if (permissions.segments != null) {
      addSegmentFailures(failures, permissions.segments);
    }

    String referenceRule = reference == null ? null : colonFreeIdentifierRule(reference);

    if (referenceRule != null) {
      failures.add(failure("reference", referenceRule));
    }

    String replayRule = replay == null ? REQUIRED : replayRule(replay);

    if (replayRule != null) {
      failures.add(failure("replay", replayRule));
    }

    throwIfFailed("claims", failures);
  } // end method validateClaims

  static void validateCredentialProviderOptions(@Nullable ClaimsFunction claimsFunction) {
    if (claimsFunction == null) {
      throwIfFailed("credential provider options", List.of(failure("claimsFunction", REQUIRED)));
    }
  } // end method validateCredentialProviderOptions

  private static void addChannelReferenceFailures(List<String> failures, List<String> references) {
    if (references.isEmpty()) {
      failures.add(failure("channels.references", "Must list at least one channel reference"));

      return;
    }

    Set<String> seen = new HashSet<>();
    boolean repeated = false;

    for (int index = 0; index < references.size(); index++) {
      String reference = references.get(index);
      String rule = reference == null ? REQUIRED : channelReferenceRule(reference);

      if (rule != null) {
        failures.add(failure("channels.references[" + index + "]", rule));
      } else if (!seen.add(reference)) {
        repeated = true;
      }
    }

    if (repeated) {
      failures.add(failure("channels.references", "Must not repeat a channel reference"));
    }
  } // end method addChannelReferenceFailures

  private static void addSegmentFailures(List<String> failures, List<SegmentClaim> segments) {
    Set<String> seen = new HashSet<>();
    boolean repeated = false;

    for (int index = 0; index < segments.size(); index++) {
      SegmentClaim segment = segments.get(index);
      String path = "permissions.segments[" + index + "]";

      if (segment == null) {
        failures.add(failure(path, REQUIRED));

        continue;
      }

      String segmentId = segment.segmentId();
      String rule = segmentId == null ? REQUIRED : identifierRule(segmentId);

      if (rule != null) {
        failures.add(failure(path + ".segmentId", rule));
      } else if (!seen.add(segmentId)) {
        repeated = true;
      }
    }

    if (repeated) {
      failures.add(failure("permissions.segments", "Must not repeat a segment ID"));
    }
  } // end method addSegmentFailures

  private static @Nullable String replayRule(Replay replay) {
    Duration lookback = replay.lookback;

    if (lookback == null) {
      return null;
    }

    if (lookback.isNegative() || lookback.compareTo(Constants.MAXIMUM_REPLAY_LOOKBACK) > 0) {
      return "Lookback must be between 0 and 4294967295 milliseconds";
    }

    if (lookback.toNanos() % 1_000_000 != 0) {
      return "Lookback must be whole milliseconds";
    }

    return null;
  } // end method replayRule

  /** Returns the rule a signed text breaks, or null when it is valid. */
  private static @Nullable String textRule(String text) {
    if (text.isEmpty()) {
      return EMPTY;
    }

    return hasUnpairedSurrogate(text) ? UNPAIRED_SURROGATE : null;
  } // end method textRule

  /** Returns the rule a segment id breaks, or null when it is valid. */
  private static @Nullable String identifierRule(String identifier) {
    String rule = textRule(identifier);

    if (rule != null) {
      return rule;
    }

    if (identifier.indexOf('\r') >= 0 || identifier.indexOf('\n') >= 0) {
      return "Must not contain CR or LF";
    }

    return null;
  } // end method identifierRule

  /** Returns the rule an HTTP publish segment breaks, or null when it is valid. */
  private static @Nullable String publishSegmentRule(String segment) {
    String rule = identifierRule(segment);

    if (rule != null) {
      return rule;
    }

    for (int index = 0; index < segment.length(); index++) {
      if (Character.isISOControl(segment.charAt(index))) {
        return "Must not contain control characters";
      }
    }

    return null;
  } // end method publishSegmentRule

  /**
   * Returns the rule a client id or token reference breaks, or null when it is valid. The colon
   * separates the client id from the digest in the signature.
   */
  private static @Nullable String colonFreeIdentifierRule(String identifier) {
    String rule = textRule(identifier);

    if (rule != null) {
      return rule;
    }

    if (identifier.indexOf(':') >= 0
        || identifier.indexOf('\r') >= 0
        || identifier.indexOf('\n') >= 0) {
      return "Must not contain a colon, CR or LF";
    }

    return null;
  } // end method colonFreeIdentifierRule

  /** Returns the rule a client id breaks, or null when it is valid. */
  private static @Nullable String clientIdRule(String clientId) {
    String rule = colonFreeIdentifierRule(clientId);

    if (rule != null) {
      return rule;
    }

    if (clientId.getBytes(StandardCharsets.UTF_8).length > Constants.MAXIMUM_CLIENT_ID_BYTES) {
      return "Must be at most 128 UTF-8 bytes";
    }

    return null;
  } // end method clientIdRule

  /** Returns the rule a channel reference breaks, or null when it is valid. */
  private static @Nullable String channelReferenceRule(String reference) {
    if (reference.isEmpty()) {
      return EMPTY;
    }

    if (reference.length() > Constants.MAXIMUM_CHANNEL_REFERENCE_LENGTH) {
      return "Must be at most 128 characters";
    }

    for (int index = 0; index < reference.length(); index++) {
      char character = reference.charAt(index);
      boolean letter =
          (character >= 'a' && character <= 'z') || (character >= 'A' && character <= 'Z');
      boolean digit = character >= '0' && character <= '9';

      if (!letter && !digit && character != '-' && character != '_') {
        return "Must contain only ASCII letters, digits, hyphens (-) or underscores (_)";
      }
    }

    return null;
  } // end method channelReferenceRule

  /**
   * Returns the rule a base URL breaks, or null when it is valid. The request path is appended to
   * it, so a query string or a fragment would end up in the middle of the request URL.
   */
  private static @Nullable String baseUrlRule(String baseUrl) {
    URI url;

    try {
      url = new URI(baseUrl);
    } catch (URISyntaxException notUrl) {
      return ABSOLUTE_HTTP_URL;
    }

    String scheme = url.getScheme();

    if (scheme == null
        || !(scheme.equalsIgnoreCase("http") || scheme.equalsIgnoreCase("https"))
        || url.getHost() == null) {
      return ABSOLUTE_HTTP_URL;
    }

    if (url.getRawUserInfo() != null || baseUrl.indexOf('?') >= 0 || baseUrl.indexOf('#') >= 0) {
      return "Must not contain a username, a password, a query string or a fragment";
    }

    return null;
  } // end method baseUrlRule

  /** Returns the rule a message id or a reference of an HTTP publish breaks, or null. */
  private static @Nullable String publishHeaderRule(String value) {
    if (value.isEmpty()) {
      return EMPTY;
    }

    if (value.length() > Constants.MAXIMUM_PUBLISH_HEADER_LENGTH) {
      return "Must be at most 128 characters";
    }

    for (int index = 0; index < value.length(); index++) {
      char character = value.charAt(index);

      if (character < '!' || character > '~') {
        return "Must contain only visible ASCII characters";
      }
    }

    return null;
  } // end method publishHeaderRule

  /** Reports whether text holds a high surrogate not followed by a low one, or a lone low one. */
  private static boolean hasUnpairedSurrogate(String text) {
    for (int index = 0; index < text.length(); index++) {
      char character = text.charAt(index);

      if (Character.isHighSurrogate(character)) {
        if (index + 1 < text.length() && Character.isLowSurrogate(text.charAt(index + 1))) {
          index++;

          continue;
        }

        return true;
      }

      if (Character.isLowSurrogate(character)) {
        return true;
      }
    }

    return false;
  } // end method hasUnpairedSurrogate

  /** Describes one failed field and the rule it broke, never its value. */
  private static String failure(String path, String rule) {
    return path + ": " + rule + ".";
  } // end method failure

  /** Names every failure: "Invalid claims. channels: Required. permissions: Required." */
  private static void throwIfFailed(String subject, List<String> failures) {
    if (!failures.isEmpty()) {
      throw new CelerisException(
          ErrorCode.CONFIGURATION, "Invalid " + subject + ". " + String.join(" ", failures));
    }
  } // end method throwIfFailed
} // end class Validation
