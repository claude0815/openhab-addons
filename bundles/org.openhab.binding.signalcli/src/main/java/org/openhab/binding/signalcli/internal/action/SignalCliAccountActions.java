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
package org.openhab.binding.signalcli.internal.action;

import java.io.IOException;
import java.util.List;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.eclipse.jdt.annotation.Nullable;
import org.openhab.binding.signalcli.internal.api.RestApiClient;
import org.openhab.binding.signalcli.internal.api.SignalCliException;
import org.openhab.binding.signalcli.internal.api.SignalRecipient;
import org.openhab.binding.signalcli.internal.handler.SignalCliAccountHandler;
import org.openhab.core.automation.annotation.ActionInput;
import org.openhab.core.automation.annotation.ActionOutput;
import org.openhab.core.automation.annotation.RuleAction;
import org.openhab.core.thing.binding.ThingActions;
import org.openhab.core.thing.binding.ThingActionsScope;
import org.openhab.core.thing.binding.ThingHandler;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.ServiceScope;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Rule actions of the {@code account} bridge to send messages to arbitrary recipients.
 * <p>
 * Method names differ instead of overloading them, as the actions of contact and group things share this scope.
 *
 * @author Max Mustermann - Initial contribution
 */
@Component(scope = ServiceScope.PROTOTYPE, service = SignalCliAccountActions.class)
@ThingActionsScope(name = "signalcli")
@NonNullByDefault
public class SignalCliAccountActions implements ThingActions {

    private final Logger logger = LoggerFactory.getLogger(SignalCliAccountActions.class);

    private @Nullable SignalCliAccountHandler handler;

    @RuleAction(label = "@text/action.sendMessage.label", description = "@text/action.sendMessage.description")
    public @ActionOutput(label = "@text/action.output.success.label", type = "java.lang.Boolean") boolean sendMessage(
            @ActionInput(name = "recipient", label = "@text/action.input.recipient.label", description = "@text/action.input.recipient.description", required = true) @Nullable String recipient,
            @ActionInput(name = "message", label = "@text/action.input.message.label", required = true) @Nullable String message) {
        return sendMessageWithAttachment(recipient, message, null);
    }

    @RuleAction(label = "@text/action.sendMessageWithAttachment.label", description = "@text/action.sendMessageWithAttachment.description")
    public @ActionOutput(label = "@text/action.output.success.label", type = "java.lang.Boolean") boolean sendMessageWithAttachment(
            @ActionInput(name = "recipient", label = "@text/action.input.recipient.label", description = "@text/action.input.recipient.description", required = true) @Nullable String recipient,
            @ActionInput(name = "message", label = "@text/action.input.message.label", required = true) @Nullable String message,
            @ActionInput(name = "attachment", label = "@text/action.input.attachment.label", description = "@text/action.input.attachment.description") @Nullable String attachment) {
        if (recipient == null || recipient.isBlank()) {
            logger.warn("Cannot send Signal message: no recipient given");
            return false;
        }
        return send(new SignalRecipient.Individual(recipient.trim()), message, attachment);
    }

    @RuleAction(label = "@text/action.sendGroupMessage.label", description = "@text/action.sendGroupMessage.description")
    public @ActionOutput(label = "@text/action.output.success.label", type = "java.lang.Boolean") boolean sendGroupMessage(
            @ActionInput(name = "groupId", label = "@text/action.input.groupId.label", description = "@text/action.input.groupId.description", required = true) @Nullable String groupId,
            @ActionInput(name = "message", label = "@text/action.input.message.label", required = true) @Nullable String message) {
        return sendGroupMessageWithAttachment(groupId, message, null);
    }

    @RuleAction(label = "@text/action.sendGroupMessageWithAttachment.label", description = "@text/action.sendGroupMessageWithAttachment.description")
    public @ActionOutput(label = "@text/action.output.success.label", type = "java.lang.Boolean") boolean sendGroupMessageWithAttachment(
            @ActionInput(name = "groupId", label = "@text/action.input.groupId.label", description = "@text/action.input.groupId.description", required = true) @Nullable String groupId,
            @ActionInput(name = "message", label = "@text/action.input.message.label", required = true) @Nullable String message,
            @ActionInput(name = "attachment", label = "@text/action.input.attachment.label", description = "@text/action.input.attachment.description") @Nullable String attachment) {
        if (groupId == null || groupId.isBlank()) {
            logger.warn("Cannot send Signal message: no group id given");
            return false;
        }
        return send(new SignalRecipient.Group(RestApiClient.toSignalCliGroupId(groupId.trim())), message, attachment);
    }

    @RuleAction(label = "@text/action.sendNoteToSelf.label", description = "@text/action.sendNoteToSelf.description")
    public @ActionOutput(label = "@text/action.output.success.label", type = "java.lang.Boolean") boolean sendNoteToSelf(
            @ActionInput(name = "message", label = "@text/action.input.message.label", required = true) @Nullable String message) {
        return send(new SignalRecipient.NoteToSelf(), message, null);
    }

    private boolean send(SignalRecipient recipient, @Nullable String message, @Nullable String attachment) {
        SignalCliAccountHandler localHandler = handler;
        if (localHandler == null) {
            logger.warn("Cannot send Signal message: account handler not available");
            return false;
        }
        if (message == null) {
            logger.warn("Cannot send Signal message: no message given");
            return false;
        }
        List<String> attachments = attachment == null || attachment.isBlank() ? List.of() : List.of(attachment);
        try {
            localHandler.sendMessage(recipient, message, attachments);
            return true;
        } catch (SignalCliException | IOException e) {
            logger.warn("Failed to send Signal message to {}: {}", recipient, e.getMessage());
            return false;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    @Override
    public void setThingHandler(@Nullable ThingHandler handler) {
        this.handler = handler instanceof SignalCliAccountHandler accountHandler ? accountHandler : null;
    }

    @Override
    public @Nullable ThingHandler getThingHandler() {
        return handler;
    }
}
