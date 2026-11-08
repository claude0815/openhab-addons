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

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.eclipse.jdt.annotation.Nullable;

/**
 * Exception for failed signal-cli requests.
 *
 * @author Max Mustermann - Initial contribution
 */
@NonNullByDefault
public class SignalCliException extends Exception {

    private static final long serialVersionUID = 1L;

    /** JSON-RPC error code of the daemon, or {@code null} if the daemon could not be reached. */
    private final @Nullable Integer errorCode;

    public SignalCliException(String message, @Nullable Throwable cause) {
        super(message, cause);
        this.errorCode = null;
    }

    public SignalCliException(String message, int errorCode) {
        super(message);
        this.errorCode = errorCode;
    }

    public @Nullable Integer getErrorCode() {
        return errorCode;
    }

    /**
     * @return {@code true} if the daemon could not be reached or answered with an invalid response,
     *         {@code false} if the daemon rejected the request with a JSON-RPC error
     */
    public boolean isCommunicationError() {
        return errorCode == null;
    }
}
