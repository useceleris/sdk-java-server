package com.useceleris.server;

/**
 * {@link WebhookVerifier} refused a webhook delivery. Answer the delivery with status 400. The
 * message is fixed for each reason, and the exception holds no secret, header, signature or body.
 * It never carries a cause.
 */
public final class WebhookVerificationException extends RuntimeException {
  private static final long serialVersionUID = 1L;

  /** Why the delivery was refused. */
  private final Reason reason;

  WebhookVerificationException(Reason reason) {
    super(message(reason), null, false, false);
    this.reason = reason;
  } // end constructor WebhookVerificationException

  /**
   * Returns why the delivery was refused.
   *
   * @return the reason
   */
  public Reason reason() {
    return reason;
  } // end method reason

  private static String message(Reason reason) {
    return switch (reason) {
      case MALFORMED_HEADER -> "The webhook signature header is malformed.";
      case SIGNATURE_MISMATCH -> "The webhook signature does not match.";
      case TIMESTAMP_OUTSIDE_TOLERANCE -> "The webhook timestamp is outside the tolerance.";
    };
  } // end method message

  /** Why {@link WebhookVerifier} refused a delivery. */
  public enum Reason {
    /**
     * The header does not have exactly one {@code t} of 1 to 15 digits and one or more {@code v1}
     * of 64 lowercase hexadecimal characters.
     */
    MALFORMED_HEADER,

    /** No {@code v1} is equal to the signature of the body with the secret. */
    SIGNATURE_MISMATCH,

    /** The signature is correct, but {@code t} is too far from the time of the clock. */
    TIMESTAMP_OUTSIDE_TOLERANCE
  } // end enum Reason
} // end class WebhookVerificationException
