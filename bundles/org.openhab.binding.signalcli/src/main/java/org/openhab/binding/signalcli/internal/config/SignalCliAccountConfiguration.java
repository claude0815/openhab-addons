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

    /** Interface of signal-cli's own HTTP daemon ({@code daemon --http}). */
    public static final String API_TYPE_JSON_RPC = "jsonrpc";
    /** REST API of the signal-cli-rest-api container. */
    public static final String API_TYPE_REST = "rest";

    /** Kind of server the binding talks to, {@link #API_TYPE_JSON_RPC} or {@link #API_TYPE_REST}. */
    public String apiType = API_TYPE_JSON_RPC;

    /** Base URL of the signal-cli HTTP daemon or of signal-cli-rest-api, e.g. {@code http://localhost:8080}. */
    public String url = "http://localhost:8080";

    /**
     * Account (phone number or ACI) to use; required for signal-cli-rest-api, and for the daemon only in
     * multi-account mode.
     */
    public String account = "";

    /** User name for HTTP Basic authentication, if the daemon is protected by a reverse proxy. */
    public String username = "";

    /** Password for HTTP Basic authentication. */
    public String password = "";

    /** Received messages older than this number of seconds are ignored; 0 disables the check. */
    public int maxMessageAge = 300;

    /** Interval in seconds for fetching messages from signal-cli-rest-api if it does not run in json-rpc mode. */
    public int pollingInterval = 30;
}
