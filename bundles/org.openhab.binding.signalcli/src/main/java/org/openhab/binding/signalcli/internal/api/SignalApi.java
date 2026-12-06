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

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.openhab.binding.signalcli.internal.api.dto.SignalCliDto.Contact;
import org.openhab.binding.signalcli.internal.api.dto.SignalCliDto.Group;

/**
 * Requests to the server serving the Signal account.
 *
 * @author Max Mustermann - Initial contribution
 */
@NonNullByDefault
public interface SignalApi {

    /**
     * Sends a text message, optionally with attachments.
     *
     * @param attachments attachments as RFC 2397 data URIs
     * @return the timestamp of the sent message, which identifies it within the conversation, or 0 if unknown
     */
    long sendMessage(SignalRecipient recipient, String message, List<String> attachments)
            throws SignalCliException, InterruptedException;

    List<Contact> listContacts() throws SignalCliException, InterruptedException;

    List<Group> listGroups() throws SignalCliException, InterruptedException;
}
