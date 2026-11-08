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

import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import org.eclipse.jdt.annotation.NonNullByDefault;

/**
 * Target of a message sent via signal-cli.
 *
 * @author Max Mustermann - Initial contribution
 */
@NonNullByDefault
public sealed interface SignalRecipient {

    /**
     * Adds the parameters addressing this recipient to the parameters of a {@code send} request.
     */
    void addTo(Map<String, Object> params);

    /**
     * A single contact, addressed by phone number, ACI/UUID or username.
     */
    record Individual(String identifier) implements SignalRecipient {

        private static final Pattern PHONE_NUMBER = Pattern.compile("\\+\\d+");
        private static final Pattern UUID = Pattern
                .compile("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}");

        @Override
        public void addTo(Map<String, Object> params) {
            // signal-cli accepts phone numbers and ACIs as RECIPIENT, usernames need a separate parameter
            if (isPhoneNumberOrUuid()) {
                params.put("recipient", List.of(identifier));
            } else {
                params.put("username", List.of(identifier));
            }
        }

        public boolean isPhoneNumberOrUuid() {
            return PHONE_NUMBER.matcher(identifier).matches() || UUID.matcher(identifier).matches();
        }
    }

    /**
     * A group, addressed by its base64 encoded group id.
     */
    record Group(String groupId) implements SignalRecipient {

        @Override
        public void addTo(Map<String, Object> params) {
            params.put("groupId", groupId);
        }
    }

    /**
     * The own account ("Note to Self").
     */
    record NoteToSelf() implements SignalRecipient {

        @Override
        public void addTo(Map<String, Object> params) {
            params.put("noteToSelf", true);
        }
    }
}
