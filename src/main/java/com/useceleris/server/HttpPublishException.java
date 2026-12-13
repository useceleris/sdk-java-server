package com.useceleris.server;

import java.util.Optional;
import java.util.OptionalLong;

/**
 * The server refused an HTTP publish. Its message is fixed: the server's text is in {@link
 * #serverMessage()}, and the exception holds no secret, signature, body hash or body. It never
 * carries a cause.
 */
public final class HttpPublishException extends RuntimeException {
  private static final long serialVersionUID = 1L;

  /** The HTTP status of the answer. */
  private final int status;

  /** The server's message, or null. */
  private final @Nullable String serverMessage;

  /** The wait time in seconds, or null. */
  private final @Nullable Long retryAfterSeconds;

  HttpPublishException(
      int status, @Nullable String serverMessage, @Nullable Long retryAfterSeconds) {
    super("The server refused the HTTP publish.", null, false, false);
    this.status = status;
    this.serverMessage = serverMessage;
    this.retryAfterSeconds = retryAfterSeconds;
  } // end constructor HttpPublishException

  /**
   * Returns the HTTP status of the answer, for example 403 or 429.
   *
   * @return the status
   */
  public int status() {
    return status;
  } // end method status

  /**
   * Returns the {@code message} of the server's JSON answer.
   *
   * @return the server's message, or empty when the answer has none
   */
  public Optional<String> serverMessage() {
    return Optional.ofNullable(serverMessage);
  } // end method serverMessage

  /**
   * Returns how many seconds to wait before a new attempt, from {@code retry_after_seconds} in the
   * answer, or else from a {@code Retry-After} header of digits only.
   *
   * @return the wait time in seconds, or empty when the server gave none
   */
  public OptionalLong retryAfterSeconds() {
    return retryAfterSeconds == null ? OptionalLong.empty() : OptionalLong.of(retryAfterSeconds);
  } // end method retryAfterSeconds
} // end class HttpPublishException
