# Celeris Java server

[![Maven Central](https://img.shields.io/maven-central/v/com.useceleris/celeris-server.svg)](https://central.sonatype.com/artifact/com.useceleris/celeris-server)
[![License](https://img.shields.io/badge/license-Apache--2.0-blue.svg)](LICENSE)

Mints Celeris credentials on a trusted server. Your server authenticates a user, decides what they may do, and signs those claims; the user's application connects with the result through [sdk-java-client](https://github.com/useceleris/sdk-java-client) or any other Celeris SDK, and never sees the signing secret. A `Publisher` sends messages from your server over HTTP, without a WebSocket.

## Install

```xml
<dependency>
  <groupId>com.useceleris</groupId>
  <artifactId>celeris-server</artifactId>
  <version>[2.0.0,3)</version>
</dependency>
```

```kotlin
implementation("com.useceleris:celeris-server:2.+")
```

Java 17 or newer, module `com.useceleris.server`. It signs and sends with the JDK alone (`javax.crypto` and `java.net.http`) and brings in the client, `com.useceleris:celeris-client`, for the credential types and errors; `requires com.useceleris.server;` reads the client too.

## Sign credentials

```java
// From trusted configuration, never from code.
Signer signer =
    Signer.create(
        SignerOptions.builder()
            .clientId(System.getenv("CELERIS_CLIENT_ID"))
            .signingSecret(System.getenv("CELERIS_SIGNING_SECRET"))
            .build());

// Claims your server decided for a user it authenticated.
Credentials credentials =
    signer.sign(
        Claims.builder()
            .channels(ChannelScope.restricted("room-42"))
            .permissions(SegmentPermissions.restricted(new SegmentClaim("chat", true, true)))
            .reference("user-8317")
            .replay(Replay.lookback(Duration.ofSeconds(30)))
            .build());

// Your credential endpoint's response body: {"payload":"...","signature":"..."}
byte[] body = mapper.writeValueAsBytes(credentials);
```

`sign` is synchronous and stamps the current time. Sign afresh for every request: never cache, reuse or backdate credentials. A `Signer` is safe for concurrent use and holds no resources, so create one and share it. `Credentials` serializes the same way with Gson.

Keep the signing secret on trusted servers, and never ship it, or this library, in an application. `Signer`, `SignerOptions` and `Credentials` print without their secrets; [SECURITY.md](SECURITY.md) lists what else the library guarantees.

## Claims

Channels and permissions have no default, so unrestricted access is always explicit:

```java
Claims readEverything =
    Claims.builder()
        .channels(ChannelScope.all())
        .permissions(SegmentPermissions.all(true, false))
        .replay(Replay.backlog())
        .build();
```

| Builder method | Values                                                                                                                                                                | Default         |
| -------------- | --------------------------------------------------------------------------------------------------------------------------------------------------------------------- | --------------- |
| `channels`     | `ChannelScope.all()` or `ChannelScope.restricted(references...)`: at least one, none repeated, each 1–128 ASCII letters, digits, `-` or `_`                          | required        |
| `permissions`  | `SegmentPermissions.all(read, write)` or `SegmentPermissions.restricted(segmentClaims...)`, segment ids non-empty without CR or LF, none repeated; none listed grants nothing | required        |
| `reference`    | the identity peers see in deliveries and presence: non-empty, without a colon, CR or LF                                                                               | omitted         |
| `replay`       | `Replay.none()`, `Replay.backlog()` for all the server retains, or `Replay.lookback(duration)` in whole milliseconds, 0–4294967295 ms                                 | `Replay.none()` |
| `allowEcho`    | whether a connection receives its own publishes                                                                                                                       | `false`         |

`build()` checks every rule, so claims that exist are valid; every signed string must also be well-formed UTF-16. Replay applies each time the connection joins a segment, and `Replay.lookback(Duration.ZERO)` differs from `Replay.none()`: it replays nothing older than the join.

## A credential endpoint

Every browser or mobile application needs one. Authenticate the user with your own session, check they may use the channel they asked for, decide their claims yourself (never sign permissions a client asked for), sign, and return the credentials as JSON. A reconnecting client sends the replay lookback it wants; clamp it to your own policy.

[examples/CredentialEndpoint.java](examples/com/useceleris/examples/CredentialEndpoint.java) is a whole endpoint on the JDK's `HttpServer`: it authenticates a bearer token, reads at most 4096 bytes of request, authorizes the requested channel, clamps the requested lookback to thirty seconds, and bounds request time and threads. Replace its authentication and replay policy with yours.

## Publish over HTTP

A backend that only sends messages does not need a WebSocket. `httpPublish` sends one message to one segment in one HTTP request:

```java
Publisher publisher =
    Publisher.create(
        PublisherOptions.builder()
            .appId(System.getenv("CELERIS_APP_ID"))
            .clientId(System.getenv("CELERIS_CLIENT_ID"))
            .signingSecret(System.getenv("CELERIS_SIGNING_SECRET"))
            .build());

HttpPublishRequest request =
    HttpPublishRequest.builder()
        .channel("room-42")
        .segment("chat")
        .payload("{\"text\":\"build passed\"}")
        .messageId("build-1842")
        .build();

try {
  HttpPublishResult result = publisher.httpPublish(request).get();
  // result.messageId() is the id that subscribers receive.
} catch (ExecutionException failure) {
  if (failure.getCause() instanceof HttpPublishException refusal
      && refusal.retryAfterSeconds().isPresent()) {
    // Wait refusal.retryAfterSeconds() seconds, then send the same request again.
  }

  throw failure;
}
```

- **`PublisherOptions`** takes the options of a signer (`clientId`, `signingSecret`, optional `clock`), a required `appId` and an optional `baseUrl`. `appId` is the public id of your app: ASCII letters, digits or underscores. All the API keys of an app have the same app id. The request goes to `{baseUrl}/channel/{appId}.{channel}/segments/{segment}/server-messages`, and the signature does not include the app id. `baseUrl` defaults to `https://realtime.useceleris.com`; set it only for a local or self-hosted stack. It must be an absolute `http` or `https` URL without a username, a password, a query string or a fragment.
- **`payload`** is a `byte[]` or a `String`, which is sent as UTF-8. It must not be empty. The body is sent raw, and subscribers receive exactly these bytes.
- **Each call signs its own request.** The publisher sends `X-Celeris-Client-Id`, `X-Celeris-Timestamp` (epoch milliseconds from the clock), `X-Celeris-Body-Sha256` (the hex SHA-256 of the body) and `X-Celeris-Signature`: the hex HMAC-SHA256 of the timestamp, the channel, the segment, the message id, the reference and the body hash, joined with line feeds. The server refuses a timestamp that is more than 5 seconds in the future or more than 60 seconds old. Thus you can send the same `HttpPublishRequest` again, and it gets a new signature.
- **`reference`** is optional: 1 to 128 visible ASCII characters. Subscribers see it as the token reference of the sender. Without it, the server makes one.
- **`messageId`** is optional: 1 to 128 visible ASCII characters. A repeat with the same id gets the same answer and is not delivered again, when the same Celeris node takes both requests within 120 seconds. Without it, the server makes an id.
- **The result** is the server's answer: `messageId`, the id that subscribers receive, and `timestamp`, an RFC 3339 time.
- **A refusal** fails the future with `HttpPublishException`: `status()`, the server's text in `serverMessage()`, and `retryAfterSeconds()` when the server sends a wait time (for example on `429`). A request that does not complete fails the future with the error of the JDK's `HttpClient`, for example a `ConnectException`. There are no retries. The publisher does not follow a redirect: a `3xx` answer is a refusal. Cancel the future to cancel the request.

`PublisherOptions.Builder.build()` and `HttpPublishRequest.Builder.build()` refuse invalid values, so an invalid request never reaches the network. A `Publisher` is safe for concurrent use and has its own `HttpClient`, so create one and share it.

## Verify webhooks

Each webhook delivery has a `Celeris-Signature` header: `t={unix seconds},v1={hex HMAC-SHA256}`. The HMAC covers `"{t}.{body}"` with the `whsec_` secret of the endpoint. Verify the raw body bytes before you parse them:

```java
import com.sun.net.httpserver.HttpExchange;
import com.useceleris.server.WebhookVerificationException;
import com.useceleris.server.WebhookVerifier;
import java.io.IOException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class WebhookHandler {
  private final String secret = System.getenv("CELERIS_WEBHOOK_SECRET");
  private final JsonMapper mapper = JsonMapper.builder().build();

  void handle(HttpExchange exchange) throws IOException {
    byte[] body = exchange.getRequestBody().readAllBytes();
    String signatureHeader = exchange.getRequestHeaders().getFirst("Celeris-Signature");

    try {
      WebhookVerifier.verify(signatureHeader == null ? "" : signatureHeader, body, secret);
    } catch (WebhookVerificationException refused) {
      // refused.reason() is MALFORMED_HEADER, SIGNATURE_MISMATCH or TIMESTAMP_OUTSIDE_TOLERANCE.
      exchange.sendResponseHeaders(400, -1);
      exchange.close();

      return;
    }

    for (JsonNode event : mapper.readTree(body).get("events")) {
      // Handle the event.
    }

    exchange.sendResponseHeaders(204, -1);
    exchange.close();
  }
}
```

`verify` refuses a `t` that is more than 300 seconds from the system clock. The overload `verify(signatureHeader, body, secret, toleranceSeconds, clock)` sets a different tolerance and clock. The function makes no network call.

## A backend that consumes realtime

A trusted server that connects itself skips the endpoint: `credentialProvider` turns the signer into the client's `CredentialProvider`.

```java
CredentialProvider provider =
    signer.credentialProvider(
        request -> {
          Claims.Builder claims =
              Claims.builder()
                  .channels(ChannelScope.restricted(request.channelReference()))
                  .permissions(SegmentPermissions.all(true, true));

          // On reconnect, catch up on what the outage missed.
          request.replayLookback().ifPresent(lookback -> claims.replay(Replay.lookback(lookback)));

          return CompletableFuture.completedFuture(claims.build());
        });

CelerisClient client =
    CelerisClient.create(ClientOptions.builder(System.getenv("CELERIS_APP_ID"), provider).build());
```

Every attempt calls your claims function afresh, on the thread that asks for credentials, and signs with a fresh timestamp; nothing in the request widens what the function returns. It returns a `CompletionStage`, so it may look claims up asynchronously. Cancelling an attempt cancels the claims stage, and claims that arrive afterwards are never signed. If the function fails or its claims do not build, the client's `connect()` reports a generic `TRANSPORT`; build the claims directly to see which rule failed. [examples/Quickstart.java](examples/com/useceleris/examples/Quickstart.java) is the whole flow as a program.

## Errors

Invalid options, claims or HTTP publish requests throw `CelerisException` with `ErrorCode.CONFIGURATION`, naming every field and rule that failed but never the value:

```java
try {
  Claims.builder()
      .channels(ChannelScope.restricted("room-42", "room-42"))
      .permissions(SegmentPermissions.all(true, false))
      .reference("user:8317")
      .build();
} catch (CelerisException failure) {
  // failure.getMessage() is "Invalid claims. channels.references: Must not repeat a channel
  // reference. reference: Must not contain a colon, CR or LF."
}
```

`sign` and `httpPublish` fail the same way when the clock reads a time outside the range the server accepts. A refused HTTP publish is `HttpPublishException`. Its message is always "The server refused the HTTP publish." and holds no secret, signature, body hash or body. A refused webhook delivery is `WebhookVerificationException`. Its message is fixed for each reason and holds no secret, header, signature or body.

## Development

This package builds against the client version on Maven Central that `pom.xml` names (`celeris-client.version`). To work against a client change that is not released, set that property to the client's snapshot version and install the client in your local Maven repository first:

```sh
git clone https://github.com/useceleris/sdk-java-client ../sdk-java-client
(cd ../sdk-java-client && ./mvnw install -DskipTests)
./mvnw verify
```

Do not commit a snapshot client version.

`./mvnw verify -Plive` runs the live suites. They read `CELERIS_WS_URL`, `CELERIS_APP_ID`, `CELERIS_CLIENT_ID`, `CELERIS_SIGNING_SECRET`, `CELERIS_WEBHOOK_SECRET` and `CELERIS_WEBHOOK_PORT` from `.env` or the environment. The app needs a webhook endpoint with the URL `http://host.docker.internal:{port}/celeris-webhooks` and the `message` event. The webhook secret and port belong to that endpoint.

## More documentation

- [Java server guide](https://useceleris.com/docs/sdks/java/server) and [Java server API reference](https://useceleris.com/docs/api-reference/java-server)
- [Authentication](https://useceleris.com/docs/getting-started/authentication), for how credentials work across SDKs

Releases follow semantic versioning; before 1.0.0, a minor release may change the API. To contribute, read [CONVENTIONS.md](CONVENTIONS.md); to report a vulnerability, [SECURITY.md](SECURITY.md).

## License

[Apache 2.0](LICENSE).
