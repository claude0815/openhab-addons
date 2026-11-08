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
package org.openhab.binding.signalcli.internal.discovery;

import static org.junit.jupiter.api.Assertions.*;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.junit.jupiter.api.Test;
import org.openhab.binding.signalcli.internal.api.dto.SignalCliDto.Contact;
import org.openhab.binding.signalcli.internal.api.dto.SignalCliDto.Profile;

/**
 * Tests the helpers of {@link SignalCliDiscoveryService}.
 *
 * @author Max Mustermann - Initial contribution
 */
@NonNullByDefault
class SignalCliDiscoveryServiceTest {

    @Test
    void thingIdOfPhoneNumber() {
        assertEquals("4917012345678", SignalCliDiscoveryService.toThingId("+4917012345678"));
    }

    @Test
    void thingIdOfGroupIsHexOfDecodedId() {
        assertEquals("fbff", SignalCliDiscoveryService.groupThingId("+/8="));
        assertEquals("notbase64", SignalCliDiscoveryService.groupThingId("not base64!"));
    }

    @Test
    void contactNamePrefersContactName() {
        assertEquals("Mom", SignalCliDiscoveryService
                .contactName(new Contact("+49", null, null, "Mom", new Profile("Jane", "Doe"), false, false)));
        assertEquals("Jane Doe", SignalCliDiscoveryService
                .contactName(new Contact("+49", null, null, "", new Profile("Jane", "Doe"), false, false)));
        assertEquals("Jane", SignalCliDiscoveryService
                .contactName(new Contact("+49", null, null, null, new Profile("Jane", null), false, false)));
        assertNull(SignalCliDiscoveryService.contactName(new Contact("+49", null, null, null, null, false, false)));
    }
}
