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
package org.openhab.binding.signalcli.internal.handler;

import static org.junit.jupiter.api.Assertions.*;

import java.net.URI;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.junit.jupiter.api.Test;

/**
 * Tests the URL validation of {@link SignalCliAccountHandler}.
 *
 * @author Max Mustermann - Initial contribution
 */
@NonNullByDefault
class SignalCliAccountHandlerTest {

    @Test
    void addsTrailingSlash() {
        assertEquals(URI.create("http://localhost:8080/"),
                SignalCliAccountHandler.parseBaseUri("http://localhost:8080"));
        assertEquals(URI.create("https://proxy.example/signal/"),
                SignalCliAccountHandler.parseBaseUri(" https://proxy.example/signal "));
    }

    @Test
    void rejectsInvalidUrls() {
        assertNull(SignalCliAccountHandler.parseBaseUri(""));
        assertNull(SignalCliAccountHandler.parseBaseUri("localhost:8080"));
        assertNull(SignalCliAccountHandler.parseBaseUri("tcp://localhost:7583"));
        assertNull(SignalCliAccountHandler.parseBaseUri("http://localhost:8080/?a=b"));
        assertNull(SignalCliAccountHandler.parseBaseUri("http://local host"));
    }

    @Test
    void rejectsCredentialsInUrl() {
        assertNull(SignalCliAccountHandler.parseBaseUri("https://user:secret@proxy.example/"));
    }

    @Test
    void createsBasicAuthorization() {
        assertNull(SignalCliAccountHandler.basicAuthorization(" ", "ignored"));
        assertEquals("Basic dXNlcjpww6Rzcw==", SignalCliAccountHandler.basicAuthorization("user", "päss"));
    }
}
