# Signal (signal-cli) Binding

This binding sends and receives [Signal](https://signal.org) messages through [signal-cli](https://github.com/AsamK/signal-cli), an unofficial command line client for Signal.

The binding does not implement the Signal protocol itself.
It talks to a signal-cli daemon running in HTTP mode, which can run on the openHAB host, on another machine or in a container:

- Messages are sent with the JSON-RPC endpoint `/api/v1/rpc`.
- Received messages are pushed by the daemon via the Server-Sent Events endpoint `/api/v1/events`.

Features:

- Send text messages with optional attachments to contacts, groups and to your own account ("Note to Self").
- Receive text messages and use them in rules.
- Discover contacts and groups of the account.

## Prerequisites

### Install signal-cli

Install signal-cli as described in its [installation guide](https://github.com/AsamK/signal-cli#installation), or use one of the community container images.
signal-cli 0.14.9 or newer is recommended: from this version on, messages received while the connection to openHAB was interrupted are delivered after reconnecting.

### Register or Link an Account

signal-cli needs its own Signal account.
You can either register a separate phone number, or link signal-cli as an additional device to your existing account, like Signal Desktop.
Both are done once on the command line, see the signal-cli [quickstart](https://github.com/AsamK/signal-cli#usage):

```shell
# Option 1: link signal-cli to an existing account; scan the printed URI as QR code with the Signal app
signal-cli link -n "openHAB"

# Option 2: register a separate phone number (a captcha may be required)
signal-cli -a +4917012345678 register
signal-cli -a +4917012345678 verify 123-456
```

Messages from your own account are not delivered as received messages.
If you want to send commands to openHAB from your own phone, register a separate number for signal-cli.

### Start the Daemon

Start signal-cli as daemon with the HTTP interface:

```shell
signal-cli -a +4917012345678 daemon --http=127.0.0.1:8080
```

- `-a` selects the account. Without it the daemon serves all local accounts and the account has to be set in the bridge configuration.
- `--http=HOST:PORT` sets the address to listen on. signal-cli only accepts requests whose `Host` header matches this address, so use the same host name in the bridge URL. If openHAB runs on another machine, bind the daemon to `0.0.0.0` (which disables this check).
- The daemon must keep running; run it as systemd service or container.

The HTTP interface of signal-cli has **no authentication**: everybody who can reach the port can send messages in your name and read your incoming messages.
Only make it reachable from the openHAB host, e.g. by binding it to `127.0.0.1` or by using a firewall or a reverse proxy with authentication.

## Supported Things

| Thing Type | Description                                                                         |
|------------|-------------------------------------------------------------------------------------|
| `account`  | Bridge for a Signal account served by a signal-cli daemon. Required for all others. |
| `contact`  | A conversation with a single contact.                                               |
| `group`    | A group the account is a member of.                                                 |

## Discovery

Contacts and groups known to signal-cli are discovered when scanning for Signal things after the `account` bridge has been added.
Blocked or unregistered contacts, blocked groups and groups the account is not a member of are skipped.
The `account` bridge itself has to be added manually.

## Thing Configuration

### `account` Bridge Configuration

| Name      | Type | Description                                                                                              | Default                 | Required |
|-----------|------|----------------------------------------------------------------------------------------------------------|-------------------------|----------|
| `url`     | text | Base URL of the signal-cli daemon. A path prefix of a reverse proxy is kept, e.g. `https://host/signal`. | `http://localhost:8080` | yes      |
| `account` | text | Phone number (e.g. `+4917012345678`) or ACI of the account. Only needed if the daemon runs without `-a`. |                         | no       |

The bridge is online as long as the event stream to the daemon is connected.
If the connection is lost, the binding reconnects with an increasing delay of up to five minutes.

### `contact` Thing Configuration

| Name        | Type | Description                                                                                   | Default | Required |
|-------------|------|-----------------------------------------------------------------------------------------------|---------|----------|
| `recipient` | text | Phone number in international format (e.g. `+4917012345678`), ACI or username of the contact. |         | yes      |

Received messages are assigned to a contact by phone number or ACI.
For a contact configured by username, messages can be sent, but received messages are not shown.

### `group` Thing Configuration

| Name      | Type | Description                                                              | Default | Required |
|-----------|------|--------------------------------------------------------------------------|---------|----------|
| `groupId` | text | Base64 encoded group ID, as shown by `signal-cli -a ACCOUNT listGroups`. |         | yes      |

## Channels

| Channel                    | Type     | Read/Write | Things                        | Description                                                        |
|----------------------------|----------|------------|-------------------------------|--------------------------------------------------------------------|
| `send`                     | String   | W          | `contact`, `group`            | Sends the text of a command as message.                            |
| `last-message-text`        | String   | R          | `account`, `contact`, `group` | Text of the last received message.                                 |
| `last-message-sender`      | String   | R          | `account`, `group`            | Phone number of the sender, or its ACI if the number is not known. |
| `last-message-sender-name` | String   | R          | `account`, `group`            | Name of the sender, if known.                                      |
| `last-message-group`       | String   | R          | `account`                     | Group ID of the last message, `UNDEF` for a direct message.        |
| `last-message-timestamp`   | DateTime | R          | `account`, `contact`, `group` | Time the last message was sent.                                    |
| `message-received`         | Trigger  | -          | `account`, `contact`, `group` | Triggered for every received text message, see below.              |

The channels of the `account` bridge are updated for every received text message, those of `contact` and `group` things only for messages of that conversation.
Other events, such as receipts, typing indicators, reactions and attachments without text, are ignored.

The event of the `message-received` channel is a JSON object, which can be read with the [JSONPath transformation](https://www.openhab.org/addons/transformations/jsonpath/):

```json
{"sender":"+4917012345678","senderName":"Alice","groupId":"Pmpi+EfPWmsxiomLe9Nx2XF9HOE483p6iKiFj65iMwI=","text":"Hello","timestamp":1631458508784}
```

`senderName` and `groupId` are omitted if unknown or not applicable.
`timestamp` is the time the message was sent, in milliseconds since the epoch.

## Actions

Messages can be sent from rules with the actions of the things.

### Actions of the `account` Bridge

| Action                                                         | Description                            |
|----------------------------------------------------------------|----------------------------------------|
| `sendMessage(recipient, message)`                              | Sends a message to a contact.          |
| `sendMessageWithAttachment(recipient, message, attachment)`    | Sends a message with an attachment.    |
| `sendGroupMessage(groupId, message)`                           | Sends a message to a group.            |
| `sendGroupMessageWithAttachment(groupId, message, attachment)` | Sends a group message with attachment. |
| `sendNoteToSelf(message)`                                      | Sends a message to the own account.    |

`recipient` is a phone number in international format, an ACI or a username.

### Actions of `contact` and `group` Things

| Action                                           | Description                                                 |
|--------------------------------------------------|-------------------------------------------------------------|
| `sendMessage(message)`                           | Sends a message to the contact or group.                    |
| `sendMessageWithAttachment(message, attachment)` | Sends a message with an attachment to the contact or group. |

All actions return `true` if signal-cli accepted the message, and `false` otherwise; the reason is logged.

### Attachments

An attachment can be given as

- `http://` or `https://` URL, e.g. the snapshot URL of a camera,
- path of a file on the openHAB host, or
- [data URI](https://www.rfc-editor.org/rfc/rfc2397), e.g. `data:image/png;base64,...`.

openHAB loads the attachment and passes its content to signal-cli, so the daemon does not need access to the file or URL.
Attachments are limited to 25 MiB.

## Full Example

### Thing Configuration

```java
Bridge signalcli:account:home "Signal" [ url="http://127.0.0.1:8080" ] {
    Thing contact alice "Alice" [ recipient="+4917012345678" ]
    Thing group family "Family" [ groupId="Pmpi+EfPWmsxiomLe9Nx2XF9HOE483p6iKiFj65iMwI=" ]
}
```

### Item Configuration

```java
String   Signal_Last_Message "Last message [%s]"          { channel="signalcli:account:home:last-message-text" }
String   Signal_Last_Sender  "From [%s]"                  { channel="signalcli:account:home:last-message-sender-name" }
DateTime Signal_Last_Time    "Received [%1$tF %1$tR]"     { channel="signalcli:account:home:last-message-timestamp" }
String   Signal_Family_Send  "Message to family"          { channel="signalcli:group:home:family:send" }
```

### Rule Configuration

```java
rule "Washing machine finished"
when
    Item Washer_State changed to OFF
then
    val signal = getActions("signalcli", "signalcli:account:home")
    signal.sendMessage("+4917012345678", "The washing machine is finished.")
end

rule "Doorbell snapshot to family"
when
    Item Doorbell changed to ON
then
    val family = getActions("signalcli", "signalcli:group:home:family")
    family.sendMessageWithAttachment("Somebody is at the door", "http://camera.local/snapshot.jpg")
end

rule "Commands from Alice"
when
    Channel "signalcli:contact:home:alice:message-received" triggered
then
    val text = transform("JSONPATH", "$.text", receivedEvent).trim.toLowerCase
    val alice = getActions("signalcli", "signalcli:contact:home:alice")
    if (text == "status") {
        alice.sendMessage("Living room: " + LivingRoom_Temperature.state.toString)
    }
end
```

Anybody who knows the number of the account can send messages to it.
When rules react to received messages, check the sender, e.g. by using the trigger channel of a `contact` thing as above instead of the one of the bridge.
