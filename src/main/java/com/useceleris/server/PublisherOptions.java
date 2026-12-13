package com.useceleris.server;

import java.time.Clock;
import java.util.Objects;

/**
 * Configures a {@link Publisher}: the options of a {@link Signer}, the app id and the base URL. The
 * options hold the signing secret, so they print as redacted.
 *
 * <pre>{@code
 * PublisherOptions options =
 *     PublisherOptions.builder()
 *         .appId(System.getenv("CELERIS_APP_ID"))
 *         .clientId(System.getenv("CELERIS_CLIENT_ID"))
 *         .signingSecret(System.getenv("CELERIS_SIGNING_SECRET"))
 *         .build();
 * }</pre>
 */
public final class PublisherOptions {
  final SignerOptions signerOptions;
  final String appId;
  final String baseUrl;

  private PublisherOptions(SignerOptions signerOptions, String appId, String baseUrl) {
    this.signerOptions = signerOptions;
    this.appId = appId;
    this.baseUrl = baseUrl;
  } // end constructor PublisherOptions

  /**
   * Starts options. The app id, the client id and the signing secret are required.
   *
   * @return a builder
   */
  public static Builder builder() {
    return new Builder();
  } // end method builder

  /**
   * Returns a fixed redacted text.
   *
   * @return {@code "PublisherOptions[redacted]"}
   */
  @Override
  public String toString() {
    return "PublisherOptions[redacted]";
  } // end method toString

  /** Builds {@link PublisherOptions}. It holds the signing secret, so it prints as redacted too. */
  public static final class Builder {
    private @Nullable String clientId;
    private @Nullable String signingSecret;
    private @Nullable Clock clock;
    private @Nullable String appId;
    private @Nullable String baseUrl;

    private Builder() {}

    /**
     * Sets your application's client id.
     *
     * @param clientId non-empty, without a colon, CR, LF or unpaired UTF-16 surrogates
     * @return this builder
     */
    public Builder clientId(@Nullable String clientId) {
      this.clientId = clientId;

      return this;
    } // end method clientId

    /**
     * Sets your application's signing secret. Keep it on trusted servers only.
     *
     * @param signingSecret non-empty, without unpaired UTF-16 surrogates
     * @return this builder
     */
    public Builder signingSecret(@Nullable String signingSecret) {
      this.signingSecret = signingSecret;

      return this;
    } // end method signingSecret

    /**
     * Sets the clock that each request is stamped with. Defaults to the system clock.
     *
     * @param clock the clock; null restores the default
     * @return this builder
     */
    public Builder clock(@Nullable Clock clock) {
      this.clock = clock;

      return this;
    } // end method clock

    /**
     * Sets the public id of your app. All the API keys of an app have the same app id. Required.
     *
     * @param appId ASCII letters, digits or underscores
     * @return this builder
     */
    public Builder appId(@Nullable String appId) {
      this.appId = appId;

      return this;
    } // end method appId

    /**
     * Sets the base URL of the realtime service. Defaults to {@code
     * https://realtime.useceleris.com}. Set it only for a local or self-hosted stack.
     *
     * @param baseUrl an absolute http or https URL without a username, a password, a query string
     *     or a fragment; a path is kept and trailing slashes are removed; null restores the default
     * @return this builder
     */
    public Builder baseUrl(@Nullable String baseUrl) {
      this.baseUrl = baseUrl;

      return this;
    } // end method baseUrl

    /**
     * Validates and builds the options.
     *
     * @return the options
     * @throws com.useceleris.client.CelerisException with {@link
     *     com.useceleris.client.ErrorCode#CONFIGURATION}, naming every field that failed and the
     *     rule it broke, never the value
     */
    public PublisherOptions build() {
      String validBaseUrl = baseUrl == null ? Constants.DEFAULT_BASE_URL : baseUrl;
      Validation.validatePublisherOptions(clientId, signingSecret, appId, validBaseUrl);
      SignerOptions signerOptions =
          SignerOptions.builder()
              .clientId(clientId)
              .signingSecret(signingSecret)
              .clock(clock)
              .build();

      return new PublisherOptions(
          signerOptions, Objects.requireNonNull(appId), validBaseUrl.replaceAll("/+$", ""));
    } // end method build

    /**
     * Returns a fixed redacted text.
     *
     * @return {@code "PublisherOptions.Builder[redacted]"}
     */
    @Override
    public String toString() {
      return "PublisherOptions.Builder[redacted]";
    } // end method toString
  } // end class Builder
} // end class PublisherOptions
