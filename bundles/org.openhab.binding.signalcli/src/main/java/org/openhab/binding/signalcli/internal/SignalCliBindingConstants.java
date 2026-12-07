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
package org.openhab.binding.signalcli.internal;

import java.util.Set;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.openhab.core.thing.ThingTypeUID;

/**
 * The {@link SignalCliBindingConstants} class defines common constants, which are
 * used across the whole binding.
 *
 * @author Max Mustermann - Initial contribution
 */
@NonNullByDefault
public class SignalCliBindingConstants {

    public static final String BINDING_ID = "signalcli";

    public static final ThingTypeUID THING_TYPE_ACCOUNT = new ThingTypeUID(BINDING_ID, "account");
    public static final ThingTypeUID THING_TYPE_CONTACT = new ThingTypeUID(BINDING_ID, "contact");
    public static final ThingTypeUID THING_TYPE_GROUP = new ThingTypeUID(BINDING_ID, "group");

    public static final Set<ThingTypeUID> RECIPIENT_THING_TYPES = Set.of(THING_TYPE_CONTACT, THING_TYPE_GROUP);
    public static final Set<ThingTypeUID> SUPPORTED_THING_TYPES = Set.of(THING_TYPE_ACCOUNT, THING_TYPE_CONTACT,
            THING_TYPE_GROUP);

    // Channels
    public static final String CHANNEL_SEND = "send";
    public static final String CHANNEL_LAST_MESSAGE_TEXT = "last-message-text";
    public static final String CHANNEL_LAST_MESSAGE_SENDER = "last-message-sender";
    public static final String CHANNEL_LAST_MESSAGE_SENDER_NAME = "last-message-sender-name";
    public static final String CHANNEL_LAST_MESSAGE_GROUP = "last-message-group";
    public static final String CHANNEL_LAST_MESSAGE_TIMESTAMP = "last-message-timestamp";
    public static final String CHANNEL_MESSAGE_RECEIVED = "message-received";

    // Configuration parameters, also used as representation properties of discovered Things
    public static final String CONFIG_RECIPIENT = "recipient";
    public static final String CONFIG_GROUP_ID = "groupId";

    // Properties of the account bridge describing the connection to the server
    public static final String PROPERTY_SERVER = "server";
    public static final String PROPERTY_SERVER_VERSION = "serverVersion";
    public static final String PROPERTY_SERVER_MODE = "serverMode";
    public static final String PROPERTY_RECEIVE_METHOD = "receiveMethod";
    public static final Set<String> CONNECTION_PROPERTIES = Set.of(PROPERTY_SERVER, PROPERTY_SERVER_VERSION,
            PROPERTY_SERVER_MODE, PROPERTY_RECEIVE_METHOD);
}
