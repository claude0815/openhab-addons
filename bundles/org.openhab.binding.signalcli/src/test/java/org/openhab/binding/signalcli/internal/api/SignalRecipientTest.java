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

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.junit.jupiter.api.Test;

/**
 * Tests for {@link SignalRecipient}.
 *
 * @author Max Mustermann - Initial contribution
 */
@NonNullByDefault
class SignalRecipientTest {

    private static Map<String, Object> paramsOf(SignalRecipient recipient) {
        Map<String, Object> params = new HashMap<>();
        recipient.addTo(params);
        return params;
    }

    @Test
    void phoneNumberIsSentAsRecipient() {
        assertEquals(Map.of("recipient", List.of("+4917012345678")),
                paramsOf(new SignalRecipient.Individual("+4917012345678")));
    }

    @Test
    void aciIsSentAsRecipient() {
        String aci = "11111111-1111-4111-8111-111111111111";
        assertEquals(Map.of("recipient", List.of(aci)), paramsOf(new SignalRecipient.Individual(aci)));
    }

    @Test
    void usernameIsSentAsUsername() {
        assertEquals(Map.of("username", List.of("alice.42")), paramsOf(new SignalRecipient.Individual("alice.42")));
    }

    @Test
    void groupIsSentAsGroupId() {
        assertEquals(Map.of("groupId", "abc="), paramsOf(new SignalRecipient.Group("abc=")));
    }

    @Test
    void noteToSelf() {
        assertEquals(Map.of("noteToSelf", true), paramsOf(new SignalRecipient.NoteToSelf()));
    }
}
