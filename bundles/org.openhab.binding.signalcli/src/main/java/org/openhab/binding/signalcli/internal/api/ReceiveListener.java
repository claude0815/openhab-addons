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

import java.util.Map;

import org.eclipse.jdt.annotation.NonNullByDefault;

/**
 * Callbacks of a {@link MessageReceiver}. They are called from Jetty or scheduler threads and must not block.
 *
 * @author Max Mustermann - Initial contribution
 */
@NonNullByDefault
public interface ReceiveListener {

    /**
     * @param properties describe the connection, see the {@code PROPERTY_*} constants of
     *            {@link org.openhab.binding.signalcli.internal.SignalCliBindingConstants}
     */
    void onConnected(Map<String, String> properties);

    /**
     * @param type type of the event, {@code receive} for a received message
     * @param data the event as JSON object in the format of signal-cli, i.e. with {@code account} and
     *            {@code envelope}
     */
    void onEvent(String type, String data);

    /**
     * @param configurationProblem {@code true} if the server rejected the request in a way that most likely needs
     *            a change of the configuration
     */
    void onDisconnected(String reason, boolean configurationProblem);
}
