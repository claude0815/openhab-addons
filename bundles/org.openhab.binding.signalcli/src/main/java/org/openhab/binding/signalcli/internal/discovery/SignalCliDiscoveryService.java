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

import static org.openhab.binding.signalcli.internal.SignalCliBindingConstants.*;

import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.eclipse.jdt.annotation.Nullable;
import org.openhab.binding.signalcli.internal.api.SignalCliException;
import org.openhab.binding.signalcli.internal.api.dto.SignalCliDto.Contact;
import org.openhab.binding.signalcli.internal.api.dto.SignalCliDto.Group;
import org.openhab.binding.signalcli.internal.api.dto.SignalCliDto.Profile;
import org.openhab.binding.signalcli.internal.handler.SignalCliAccountHandler;
import org.openhab.core.config.discovery.AbstractThingHandlerDiscoveryService;
import org.openhab.core.config.discovery.DiscoveryResultBuilder;
import org.openhab.core.thing.ThingStatus;
import org.openhab.core.thing.ThingUID;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.ServiceScope;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Discovers the contacts and groups known to the signal-cli account as {@code contact} and {@code group} things.
 * <p>
 * In the background, they are discovered whenever the bridge comes online and periodically afterwards, so new
 * contacts and groups appear in the inbox without a manual scan.
 *
 * @author Max Mustermann - Initial contribution
 */
@Component(scope = ServiceScope.PROTOTYPE, service = SignalCliDiscoveryService.class)
@NonNullByDefault
public class SignalCliDiscoveryService extends AbstractThingHandlerDiscoveryService<SignalCliAccountHandler> {

    private static final int SEARCH_TIMEOUT_SECONDS = 30;
    private static final Duration BACKGROUND_SCAN_INTERVAL = Duration.ofHours(6);
    /** Limits the scans triggered by reconnects, e.g. while the server or the network is unstable. */
    private static final Duration MIN_BACKGROUND_SCAN_DISTANCE = Duration.ofMinutes(30);

    private final Logger logger = LoggerFactory.getLogger(SignalCliDiscoveryService.class);

    private final AtomicBoolean scanning = new AtomicBoolean();
    private volatile Instant lastBackgroundScan = Instant.EPOCH;
    private @Nullable ScheduledFuture<?> backgroundJob;

    public SignalCliDiscoveryService() {
        super(SignalCliAccountHandler.class, RECIPIENT_THING_TYPES, SEARCH_TIMEOUT_SECONDS, true);
    }

    @Override
    protected void startScan() {
        // the requests can take a while, so the caller (e.g. a REST request of the UI) is not blocked
        scheduler.execute(() -> scan(true));
    }

    @Override
    protected synchronized void startBackgroundDiscovery() {
        stopBackgroundDiscovery();
        lastBackgroundScan = Instant.EPOCH;
        thingHandler.setOnlineListener(this::onBridgeOnline);
        backgroundJob = scheduler.scheduleWithFixedDelay(this::backgroundScan, BACKGROUND_SCAN_INTERVAL.toMinutes(),
                BACKGROUND_SCAN_INTERVAL.toMinutes(), TimeUnit.MINUTES);
        if (thingHandler.getThing().getStatus() == ThingStatus.ONLINE) {
            onBridgeOnline();
        }
    }

    @Override
    protected synchronized void stopBackgroundDiscovery() {
        thingHandler.setOnlineListener(null);
        ScheduledFuture<?> localJob = backgroundJob;
        backgroundJob = null;
        if (localJob != null) {
            localJob.cancel(false);
        }
    }

    private void onBridgeOnline() {
        if (Duration.between(lastBackgroundScan, Instant.now()).compareTo(MIN_BACKGROUND_SCAN_DISTANCE) >= 0) {
            scheduler.execute(this::backgroundScan);
        }
    }

    private void backgroundScan() {
        if (thingHandler.getThing().getStatus() == ThingStatus.ONLINE) {
            lastBackgroundScan = Instant.now();
            scan(false);
        }
    }

    /**
     * @param manual {@code true} for a scan started by the user, which has to be finished with {@link #stopScan()}
     */
    private void scan(boolean manual) {
        if (!scanning.compareAndSet(false, true)) {
            if (manual) {
                stopScan();
            }
            return;
        }
        SignalCliAccountHandler handler = thingHandler;
        ThingUID bridgeUID = handler.getThing().getUID();
        Instant scanStart = Instant.now();
        try {
            for (Contact contact : handler.listContacts()) {
                discoverContact(bridgeUID, contact);
            }
            for (Group group : handler.listGroups()) {
                discoverGroup(bridgeUID, group);
            }
            // only after a complete scan, so a failed request does not remove valid results
            removeOlderResults(scanStart, bridgeUID);
        } catch (SignalCliException e) {
            logger.debug("Discovery of Signal contacts and groups failed: {}", e.getMessage());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            scanning.set(false);
            if (manual) {
                stopScan();
            }
        }
    }

    private void discoverContact(ThingUID bridgeUID, Contact contact) {
        if (contact.isBlocked() || contact.unregistered()) {
            return;
        }
        // the phone number is preferred, as it is what users know; contacts without a shared number have only an ACI
        String identifier = contact.number() != null ? contact.number() : contact.uuid();
        if (identifier == null || identifier.isBlank()) {
            return;
        }
        String label = contactName(contact);
        thingDiscovered(DiscoveryResultBuilder
                .create(new ThingUID(THING_TYPE_CONTACT, bridgeUID, toThingId(identifier))).withBridge(bridgeUID)
                .withLabel(label == null ? identifier : label).withProperty(CONFIG_RECIPIENT, identifier)
                .withRepresentationProperty(CONFIG_RECIPIENT).build());
    }

    private void discoverGroup(ThingUID bridgeUID, Group group) {
        String groupId = group.id();
        if (groupId == null || groupId.isBlank() || !group.isMember() || group.isBlocked()) {
            return;
        }
        String name = group.name();
        thingDiscovered(DiscoveryResultBuilder.create(new ThingUID(THING_TYPE_GROUP, bridgeUID, groupThingId(groupId)))
                .withBridge(bridgeUID).withLabel(name == null || name.isBlank() ? groupId : name)
                .withProperty(CONFIG_GROUP_ID, groupId).withRepresentationProperty(CONFIG_GROUP_ID).build());
    }

    static @Nullable String contactName(Contact contact) {
        String name = contact.name();
        if (name != null && !name.isBlank()) {
            return name.trim();
        }
        Profile profile = contact.profile();
        if (profile != null) {
            String profileName = ((profile.givenName() == null ? "" : profile.givenName()) + " "
                    + (profile.familyName() == null ? "" : profile.familyName())).trim();
            if (!profileName.isEmpty()) {
                return profileName;
            }
        }
        return null;
    }

    /**
     * Thing ids may only contain letters, digits, '-' and '_'.
     */
    static String toThingId(String identifier) {
        return identifier.replaceAll("[^A-Za-z0-9_-]", "");
    }

    /**
     * Group ids are base64 encoded, so they are converted to hex to get a unique and valid thing id.
     */
    static String groupThingId(String groupId) {
        try {
            return HexFormat.of().formatHex(Base64.getDecoder().decode(groupId));
        } catch (IllegalArgumentException e) {
            return toThingId(groupId);
        }
    }
}
