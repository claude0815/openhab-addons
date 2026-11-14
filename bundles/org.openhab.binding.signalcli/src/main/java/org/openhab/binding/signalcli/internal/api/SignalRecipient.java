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
import org.eclipse.jdt.annotation.Nullable;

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

        private static final Pattern UUID = Pattern
                .compile("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}");
        /** Prefixes signal-cli itself understands in a RECIPIENT. */
        private static final Pattern PREFIXED = Pattern.compile("(u:|PNI:).*");
        private static final Pattern LETTER = Pattern.compile("\\p{L}");
        private static final Pattern PHONE_NUMBER_SEPARATORS = Pattern.compile("[\\s()/.-]");

        @Override
        public void addTo(Map<String, Object> params) {
            // signal-cli parses and normalizes phone numbers and ACIs passed as RECIPIENT itself; only a plain
            // username (e.g. "alice.42") has to be passed separately
            if (isUsername()) {
                params.put("username", List.of(identifier));
            } else {
                params.put("recipient", List.of(identifier));
            }
        }

        private boolean isUsername() {
            return !UUID.matcher(identifier).matches() && !PREFIXED.matcher(identifier).matches()
                    && LETTER.matcher(identifier).find();
        }

        /**
         * @param number phone number of a sender in E.164 format, if known
         * @param uuid ACI of a sender, if known
         * @return {@code true} if this recipient is configured with that phone number or ACI; a recipient
         *         configured by username never matches, as signal-cli does not report usernames of senders
         */
        public boolean matches(@Nullable String number, @Nullable String uuid) {
            if (identifier.equalsIgnoreCase(uuid)) {
                return true;
            }
            return number != null && number.equals(PHONE_NUMBER_SEPARATORS.matcher(identifier).replaceAll(""));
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
