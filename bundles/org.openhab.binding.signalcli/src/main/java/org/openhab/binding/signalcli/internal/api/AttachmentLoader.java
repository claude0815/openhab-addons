/*
 * Copyright (c) 2010-2026 Contributors to the openHAB project
 *
 * See the NOTICE file(s) distributed with this work for additional
 * information.
 *
 * This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License 2.0 which is available at
 * http://www.eclipse.org/legal/epl-2.0
 *
 * SPDX-License-Identifier: EPL-2.0
 */
package org.openhab.binding.signalcli.internal.api;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URLConnection;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.Base64;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.eclipse.jdt.annotation.Nullable;
import org.eclipse.jetty.client.CompletableResponseListener;
import org.eclipse.jetty.client.ContentResponse;
import org.eclipse.jetty.client.HttpClient;
import org.eclipse.jetty.client.Request;
import org.eclipse.jetty.http.HttpStatus;

/**
 * Converts attachment references into RFC 2397 data URIs.
 * <p>
 * File paths passed to signal-cli are resolved on the host running the daemon, which is often not the openHAB host.
 * Therefore the binding reads files and downloads URLs itself and passes their content inline.
 *
 * @author Max Mustermann - Initial contribution
 */
@NonNullByDefault
public class AttachmentLoader {

    /** Upper bound to protect openHAB's memory; the base64 encoded payload is about a third larger. */
    static final int MAX_ATTACHMENT_SIZE = 25 * 1024 * 1024;

    private static final long DOWNLOAD_TIMEOUT_SECONDS = 30;
    private static final String DEFAULT_MIME_TYPE = "application/octet-stream";

    private final HttpClient httpClient;

    public AttachmentLoader(HttpClient httpClient) {
        this.httpClient = httpClient;
    }

    /**
     * @param attachment an {@code http(s)} URL, a local file path or an existing {@code data:} URI
     * @return the attachment as data URI
     * @throws IOException if the attachment cannot be loaded or is too large
     */
    public String toDataUri(String attachment) throws IOException, InterruptedException {
        String trimmed = attachment.trim();
        String lower = trimmed.toLowerCase(Locale.ROOT);
        if (lower.startsWith("data:")) {
            return trimmed;
        }
        if (lower.startsWith("http://") || lower.startsWith("https://")) {
            return download(trimmed);
        }
        return readFile(trimmed);
    }

    private String download(String url) throws IOException, InterruptedException {
        Request request = httpClient.newRequest(url).timeout(DOWNLOAD_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        CompletableFuture<ContentResponse> future = new CompletableResponseListener(request, MAX_ATTACHMENT_SIZE)
                .send();
        ContentResponse response;
        try {
            response = future.get(DOWNLOAD_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            request.abort(e);
            throw e;
        } catch (TimeoutException e) {
            request.abort(e);
            throw new IOException("Timeout while downloading attachment " + url, e);
        } catch (ExecutionException e) {
            throw new IOException("Failed to download attachment " + url + ": "
                    + Objects.requireNonNullElse(e.getCause(), e).getMessage(), e);
        }
        if (response.getStatus() != HttpStatus.OK_200) {
            throw new IOException("Failed to download attachment " + url + ": HTTP status " + response.getStatus());
        }
        return encode(response.getContent(), response.getMediaType(), fileNameOf(url));
    }

    private static @Nullable String fileNameOf(String url) {
        try {
            String path = new URI(url).getPath();
            if (path == null) {
                return null;
            }
            String name = path.substring(path.lastIndexOf('/') + 1);
            return name.isEmpty() ? null : name;
        } catch (URISyntaxException e) {
            return null;
        }
    }

    /**
     * Signal apps only show an attachment as image or video if its MIME type says so. The type reported by the
     * server or operating system is often missing or generic, so it is derived from the file name or content then.
     */
    private static String detectMimeType(byte[] content, @Nullable String mimeType, @Nullable String fileName) {
        if (mimeType != null && !mimeType.isBlank() && !DEFAULT_MIME_TYPE.equalsIgnoreCase(mimeType.trim())) {
            return mimeType.trim();
        }
        String guessed = fileName == null ? null : URLConnection.guessContentTypeFromName(fileName);
        if (guessed == null) {
            try {
                guessed = URLConnection.guessContentTypeFromStream(new ByteArrayInputStream(content));
            } catch (IOException e) {
                // cannot happen for an in-memory stream
            }
        }
        return guessed == null ? DEFAULT_MIME_TYPE : guessed;
    }

    private String readFile(String location) throws IOException {
        Path path;
        try {
            path = Path.of(location);
        } catch (InvalidPathException e) {
            throw new IOException("Invalid attachment path " + location, e);
        }
        if (!Files.isRegularFile(path)) {
            throw new IOException("Attachment file " + location + " does not exist");
        }
        if (Files.size(path) > MAX_ATTACHMENT_SIZE) {
            throw new IOException("Attachment file " + location + " exceeds " + MAX_ATTACHMENT_SIZE + " bytes");
        }
        Path fileName = path.getFileName();
        return encode(Files.readAllBytes(path), Files.probeContentType(path),
                fileName == null ? null : fileName.toString());
    }

    static String encode(byte[] content, @Nullable String mimeType, @Nullable String fileName) {
        StringBuilder uri = new StringBuilder("data:");
        uri.append(detectMimeType(content, mimeType, fileName));
        if (fileName != null && !fileName.isBlank()) {
            // signal-cli URL-decodes data URI parameter values
            uri.append(";filename=").append(URLEncoder.encode(fileName, StandardCharsets.UTF_8));
        }
        return uri.append(";base64,").append(Base64.getEncoder().encodeToString(content)).toString();
    }
}
