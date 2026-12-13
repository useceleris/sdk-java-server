package com.useceleris.server;

/**
 * The server's answer to an accepted HTTP publish.
 *
 * @param messageId the id that subscribers receive: the request's message id, or one the server
 *     made
 * @param timestamp the time of the publish as the server sent it, in RFC 3339
 */
public record HttpPublishResult(String messageId, String timestamp) {}
