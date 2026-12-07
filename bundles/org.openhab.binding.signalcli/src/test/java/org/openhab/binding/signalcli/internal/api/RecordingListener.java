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

import static org.junit.jupiter.api.Assertions.assertNotNull;

import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.eclipse.jdt.annotation.Nullable;

/**
 * {@link ReceiveListener} recording its callbacks for assertions.
 *
 * @author Max Mustermann - Initial contribution
 */
@NonNullByDefault
class RecordingListener implements ReceiveListener {

    private final BlockingQueue<String> calls = new LinkedBlockingQueue<>();
    private final long waitSeconds;
    volatile Map<String, String> properties = Map.of();

    RecordingListener(long waitSeconds) {
        this.waitSeconds = waitSeconds;
    }

    @Override
    public void onConnected(Map<String, String> properties) {
        this.properties = properties;
        calls.add("connected");
    }

    @Override
    public void onEvent(String type, String data) {
        calls.add(type + ":" + data);
    }

    @Override
    public void onDisconnected(String reason, boolean configurationProblem) {
        calls.add("disconnected:" + configurationProblem);
    }

    String next() throws InterruptedException {
        String call = calls.poll(waitSeconds, TimeUnit.SECONDS);
        assertNotNull(call, "Expected callback was not invoked");
        return call;
    }

    @Nullable
    String poll(long seconds) throws InterruptedException {
        return calls.poll(seconds, TimeUnit.SECONDS);
    }
}
