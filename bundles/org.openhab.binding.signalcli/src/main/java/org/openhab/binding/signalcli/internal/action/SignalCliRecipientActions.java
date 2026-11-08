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
import org.openhab.binding.signalcli.internal.api.SignalCliException;
import org.openhab.binding.signalcli.internal.handler.SignalCliRecipientHandler;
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
 * Rule actions of {@code contact} and {@code group} things to send messages to the configured conversation.
 * <p>
 * The parameter lists must not match those of {@link SignalCliAccountActions} methods with the same name, as both
 * share the same scope.
 *
 * @author Max Mustermann - Initial contribution
 */
@Component(scope = ServiceScope.PROTOTYPE, service = SignalCliRecipientActions.class)
@ThingActionsScope(name = "signalcli")
@NonNullByDefault
public class SignalCliRecipientActions implements ThingActions {

    private final Logger logger = LoggerFactory.getLogger(SignalCliRecipientActions.class);

    private @Nullable SignalCliRecipientHandler handler;

    @RuleAction(label = "@text/action.sendMessage.label", description = "@text/action.recipient.sendMessage.description")
    public @ActionOutput(label = "@text/action.output.success.label", type = "java.lang.Boolean") boolean sendMessage(
            @ActionInput(name = "message", label = "@text/action.input.message.label", required = true) @Nullable String message) {
        return sendMessageWithAttachment(message, null);
    }

    @RuleAction(label = "@text/action.sendMessageWithAttachment.label", description = "@text/action.recipient.sendMessageWithAttachment.description")
    public @ActionOutput(label = "@text/action.output.success.label", type = "java.lang.Boolean") boolean sendMessageWithAttachment(
            @ActionInput(name = "message", label = "@text/action.input.message.label", required = true) @Nullable String message,
            @ActionInput(name = "attachment", label = "@text/action.input.attachment.label", description = "@text/action.input.attachment.description") @Nullable String attachment) {
        SignalCliRecipientHandler localHandler = handler;
        if (localHandler == null) {
            logger.warn("Cannot send Signal message: thing handler not available");
            return false;
        }
        if (message == null) {
            logger.warn("Cannot send Signal message: no message given");
            return false;
        }
        List<String> attachments = attachment == null || attachment.isBlank() ? List.of() : List.of(attachment);
        try {
            localHandler.sendMessage(message, attachments);
            return true;
        } catch (SignalCliException | IOException e) {
            logger.warn("Failed to send Signal message via {}: {}", localHandler.getThing().getUID(), e.getMessage());
            return false;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    @Override
    public void setThingHandler(@Nullable ThingHandler handler) {
        this.handler = handler instanceof SignalCliRecipientHandler recipientHandler ? recipientHandler : null;
    }

    @Override
    public @Nullable ThingHandler getThingHandler() {
        return handler;
    }
}
