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

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.eclipse.jetty.client.HttpClient;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Tests for {@link AttachmentLoader}.
 *
 * @author Max Mustermann - Initial contribution
 */
@NonNullByDefault
class AttachmentLoaderTest {

    private final AttachmentLoader loader = new AttachmentLoader(mock(HttpClient.class));

    @Test
    void passesDataUriThrough() throws Exception {
        assertEquals("data:text/plain;base64,SGk=", loader.toDataUri(" data:text/plain;base64,SGk= "));
    }

    @Test
    void readsLocalFile(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("note.txt");
        Files.writeString(file, "Hello", StandardCharsets.UTF_8);

        String uri = loader.toDataUri(file.toString());

        assertTrue(uri.startsWith("data:"), uri);
        assertTrue(uri.contains(";filename=note.txt;base64,"), uri);
        assertTrue(uri.endsWith(Base64.getEncoder().encodeToString("Hello".getBytes(StandardCharsets.UTF_8))), uri);
    }

    @Test
    void failsForMissingFile(@TempDir Path dir) {
        assertThrows(IOException.class, () -> loader.toDataUri(dir.resolve("missing.jpg").toString()));
    }

    @Test
    void encodesFileNameAndDefaultsMimeType() {
        assertEquals("data:application/octet-stream;filename=a%3Bb%2Cc+d.bin;base64,AQI=",
                AttachmentLoader.encode(new byte[] { 1, 2 }, null, "a;b,c d.bin"));
    }

    @Test
    void derivesMimeTypeFromFileNameOrContent() {
        byte[] png = { (byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 0 };

        assertTrue(AttachmentLoader.encode(new byte[] { 1 }, null, "snapshot.jpg").startsWith("data:image/jpeg;"));
        assertTrue(AttachmentLoader.encode(png, "application/octet-stream", null).startsWith("data:image/png;"));
        assertTrue(AttachmentLoader.encode(png, "image/webp", "x.jpg").startsWith("data:image/webp;"));
    }

    @Test
    void omitsMissingFileName() {
        assertEquals("data:image/png;base64,AQI=", AttachmentLoader.encode(new byte[] { 1, 2 }, "image/png", null));
    }
}
