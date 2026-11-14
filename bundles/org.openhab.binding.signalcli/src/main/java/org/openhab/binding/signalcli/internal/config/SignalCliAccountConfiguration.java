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
package org.openhab.binding.signalcli.internal.config;

import org.eclipse.jdt.annotation.NonNullByDefault;

/**
 * Configuration of the {@code account} bridge.
 *
 * @author Max Mustermann - Initial contribution
 */
@NonNullByDefault
public class SignalCliAccountConfiguration {

    /** Base URL of the signal-cli HTTP daemon, e.g. {@code http://localhost:8080}. */
    public String url = "http://localhost:8080";

    /** Account (phone number or ACI) to use; only required if the daemon runs in multi-account mode. */
    public String account = "";

    /** User name for HTTP Basic authentication, if the daemon is protected by a reverse proxy. */
    public String username = "";

    /** Password for HTTP Basic authentication. */
    public String password = "";

    /** Received messages older than this number of seconds are ignored; 0 disables the check. */
    public int maxMessageAge = 300;
}
