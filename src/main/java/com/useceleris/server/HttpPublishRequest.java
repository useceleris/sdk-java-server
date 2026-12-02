package com.useceleris.server;

import com.useceleris.client.Payloads;
import java.util.Objects;

/**
 * One message for {@link Publisher#httpPublish(HttpPublishRequest)}. A request is always valid:
 * {@link Builder#build()} refuses anything else, so an invalid request never reaches the network.
 *
 * <pre>{@code
 * HttpPublishRequest request =
 *     HttpPublishRequest.builder()
 *         .channel("room-42")
 *         .segment("chat")
 *         .payload("build passed")
 *         .messageId("build-1842")
 *         .build();
 * }</pre>
 */
public final class HttpPublishRequest {
  final String channel;
  final String segment;
  final byte[] payload;
  final @Nullable String messageId;
  final @Nullable String reference;

  private HttpPublishRequest(
      String channel,
      String segment,
      byte[] payload,
      @Nullable String messageId,
      @Nullable String reference) {
    this.channel = channel;
    this.segment = segment;
    this.payload = payload;
    this.messageId = messageId;
    this.reference = reference;
  } // end constructor HttpPublishRequest

  /**
   * Starts a request. The channel, the segment and the payload are required.
   *
   * @return a builder
   */
  public static Builder builder() {
    return new Builder();
  } // end method builder

  /** Builds {@link HttpPublishRequest}. */
  public static final class Builder {
    private @Nullable String channel;
    private @Nullable String segment;
    private byte @Nullable [] payload;
    private @Nullable String messageId;
    private @Nullable String reference;

    private Builder() {}

    /**
     * Sets the channel reference. Required.
     *
     * @param channel 1 to 128 ASCII letters, digits, hyphens or underscores
     * @return this builder
     */
    public Builder channel(@Nullable String channel) {
      this.channel = channel;

      return this;
    } // end method channel

    /**
     * Sets the segment id. Required.
     *
     * @param segment non-empty, without CR, LF or unpaired UTF-16 surrogates
     * @return this builder
     */
    public Builder segment(@Nullable String segment) {
      this.segment = segment;

      return this;
    } // end method segment

    /**
     * Sets the payload bytes, which subscribers receive unchanged. Required, at least 1 byte.
     *
     * @param payload the bytes, copied
     * @return this builder
     */
    public Builder payload(byte @Nullable [] payload) {
      this.payload = payload == null ? null : payload.clone();

      return this;
    } // end method payload

    /**
     * Sets a text payload, sent as UTF-8 as {@link Payloads#text(String)} encodes it. Required, at
     * least 1 character.
     *
     * @param payload the text
     * @return this builder
     */
    public Builder payload(@Nullable String payload) {
      this.payload = payload == null ? null : Payloads.text(payload);

      return this;
    } // end method payload

    /**
     * Sets the message id. A repeat with the same id within 120 seconds is not delivered again.
     * Without it, the server makes an id.
     *
     * @param messageId 1 to 128 visible ASCII characters; null leaves it out
     * @return this builder
     */
    public Builder messageId(@Nullable String messageId) {
      this.messageId = messageId;

      return this;
    } // end method messageId

    /**
     * Sets the reference that subscribers receive as the token reference of the sender. Without it,
     * the server makes one.
     *
     * @param reference 1 to 128 visible ASCII characters; null leaves it out
     * @return this builder
     */
    public Builder reference(@Nullable String reference) {
      this.reference = reference;

      return this;
    } // end method reference

    /**
     * Validates and builds the request.
     *
     * @return the request
     * @throws com.useceleris.client.CelerisException with {@link
     *     com.useceleris.client.ErrorCode#CONFIGURATION}, naming every field that failed and the
     *     rule it broke, never the value
     */
    public HttpPublishRequest build() {
      Validation.validateHttpPublishRequest(channel, segment, payload, messageId, reference);

      return new HttpPublishRequest(
          Objects.requireNonNull(channel),
          Objects.requireNonNull(segment),
          Objects.requireNonNull(payload),
          messageId,
          reference);
    } // end method build
  } // end class Builder
} // end class HttpPublishRequest
