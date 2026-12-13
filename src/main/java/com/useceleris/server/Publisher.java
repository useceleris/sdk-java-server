package com.useceleris.server;

import com.useceleris.client.CelerisException;
import com.useceleris.client.ErrorCode;
import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;

/**
 * Sends messages over HTTP from a trusted server, without a WebSocket. Each call signs its own
 * request with a fresh timestamp, and nothing is retried. A publisher is safe for concurrent use;
 * it has its own {@link HttpClient}, so create one and share it.
 *
 * <pre>{@code
 * Publisher publisher = Publisher.create(options);
 * HttpPublishResult result = publisher.httpPublish(request).get();
 * }</pre>
 */
public final class Publisher {
  private final Signer signer;
  private final String appId;
  private final String baseUrl;
  private final HttpClient httpClient;

  private Publisher(Signer signer, String appId, String baseUrl, HttpClient httpClient) {
    this.signer = signer;
    this.appId = appId;
    this.baseUrl = baseUrl;
    this.httpClient = httpClient;
  } // end constructor Publisher

  /**
   * Creates a publisher.
   *
   * @param options the validated options
   * @return the publisher
   */
  public static Publisher create(PublisherOptions options) {
    Objects.requireNonNull(options, "options");

    return new Publisher(
        Signer.create(options.signerOptions),
        options.appId,
        options.baseUrl,
        HttpClient.newBuilder()
            // HTTP/1.1, as fetch in the reference: over plain http, HTTP/2 adds h2c upgrade
            // headers.
            .version(HttpClient.Version.HTTP_1_1)
            // The signed headers go only to the host of the base URL.
            .followRedirects(HttpClient.Redirect.NEVER)
            .build());
  } // end method create

  /**
   * Sends one message to one segment: a {@code POST} to {@code
   * {baseUrl}/channel/{appId}.{channel}/segments/{segment}/server-messages} with the payload as the
   * body. Cancelling the returned future cancels the request.
   *
   * <p>The future fails with {@link HttpPublishException} when the server refuses the message, and
   * with the error of the {@link HttpClient}, unchanged, when the request does not complete. The
   * publisher does not follow a redirect: a 3xx answer is a refusal.
   *
   * @param request the message
   * @return the server's answer
   * @throws CelerisException with {@link ErrorCode#CONFIGURATION} when the clock's time is outside
   *     the range the server accepts
   */
  public CompletableFuture<HttpPublishResult> httpPublish(HttpPublishRequest request) {
    CompletableFuture<HttpResponse<byte[]>> response =
        httpClient.sendAsync(httpRequest(request), HttpResponse.BodyHandlers.ofByteArray());
    CompletableFuture<HttpPublishResult> result = response.thenApply(Publisher::readAnswer);

    // A result cancelled or completed from outside abandons the request. Once the response is
    // there, this does nothing.
    var unused = result.whenComplete((ignoredResult, ignoredFailure) -> response.cancel(true));

    return result;
  } // end method httpPublish

  HttpRequest httpRequest(HttpPublishRequest request) {
    Objects.requireNonNull(request, "request");
    String timestamp = Long.toString(signer.timestamp());
    HexFormat hexadecimal = HexFormat.of();
    String bodySha256 = hexadecimal.formatHex(sha256(request.payload));

    // No value can hold a line feed, so the signed text has one reading.
    String signedText =
        String.join(
            "\n",
            timestamp,
            request.channel,
            request.segment,
            request.messageId == null ? "" : request.messageId,
            request.reference == null ? "" : request.reference,
            bodySha256);
    String signature =
        hexadecimal.formatHex(signer.digest.apply(signedText.getBytes(StandardCharsets.UTF_8)));

    HttpRequest.Builder builder =
        HttpRequest.newBuilder(
                URI.create(
                    baseUrl
                        + "/channel/"
                        + appId
                        + "."
                        + request.channel
                        + "/segments/"
                        + encodePathSegment(request.segment)
                        + "/server-messages"))
            .POST(HttpRequest.BodyPublishers.ofByteArray(request.payload))
            .header("X-Celeris-Client-Id", signer.clientId)
            .header("X-Celeris-Timestamp", timestamp)
            .header("X-Celeris-Body-Sha256", bodySha256)
            .header("X-Celeris-Signature", signature);

    if (request.messageId != null) {
      builder.header("X-Celeris-Message-Id", request.messageId);
    }

    if (request.reference != null) {
      builder.header("X-Celeris-Reference", request.reference);
    }

    return builder.build();
  } // end method httpRequest

  // The server answers a refusal with JSON that has a message, and a refused message rate also
  // with retry_after_seconds and a Retry-After header.
  private static HttpPublishResult readAnswer(HttpResponse<byte[]> response) {
    Map<String, @Nullable Object> answer = JsonAnswer.members(response.body());
    int status = response.statusCode();

    if (status < 200 || status > 299) {
      Long retryAfterSeconds = null;
      String retryAfterHeader = String.join(", ", response.headers().allValues("Retry-After"));

      if (answer.get("retry_after_seconds") instanceof BigDecimal seconds
          && isSafeInteger(seconds)) {
        retryAfterSeconds = seconds.longValue();
      } else if (retryAfterHeader.matches("[0-9]{1,18}")) {
        retryAfterSeconds = Long.parseLong(retryAfterHeader);
      }

      throw new HttpPublishException(
          status,
          answer.get("message") instanceof String message ? message : null,
          retryAfterSeconds);
    }

    if (answer.get("message_id") instanceof String messageId
        && answer.get("timestamp") instanceof String timestamp) {
      return new HttpPublishResult(messageId, timestamp);
    }

    throw new CelerisException(
        ErrorCode.PROTOCOL,
        "The server accepted the HTTP publish without a message_id and a timestamp.");
  } // end method readAnswer

  /** An integer that a JavaScript number holds exactly, as the reference reads the wait time. */
  private static boolean isSafeInteger(BigDecimal number) {
    return number.stripTrailingZeros().scale() <= 0
        && number.abs().compareTo(BigDecimal.valueOf(Constants.MAXIMUM_SAFE_INTEGER)) <= 0;
  } // end method isSafeInteger

  private static byte[] sha256(byte[] body) {
    try {
      return MessageDigest.getInstance(Constants.BODY_HASH_ALGORITHM).digest(body);
    } catch (NoSuchAlgorithmException unavailable) {
      throw new CelerisException(
          ErrorCode.CONFIGURATION,
          "HTTP publish requires SHA-256, which this runtime does not provide.");
    }
  } // end method sha256

  /** Percent-encodes as JavaScript's encodeURIComponent does, so the segment is one segment. */
  private static String encodePathSegment(String segment) {
    StringBuilder encoded = new StringBuilder();
    HexFormat hexadecimal = HexFormat.of().withUpperCase();

    for (byte octet : segment.getBytes(StandardCharsets.UTF_8)) {
      char character = (char) (octet & 0xFF);
      boolean unreserved =
          (character >= 'a' && character <= 'z')
              || (character >= 'A' && character <= 'Z')
              || (character >= '0' && character <= '9')
              || "-_.!~*'()".indexOf(character) >= 0;

      if (unreserved) {
        encoded.append(character);
      } else {
        encoded.append('%').append(hexadecimal.toHexDigits(octet));
      }
    }

    return encoded.toString();
  } // end method encodePathSegment
} // end class Publisher
