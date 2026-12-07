# Signal (signal-cli) Binding

This binding sends and receives [Signal](https://signal.org) messages through [signal-cli](https://github.com/AsamK/signal-cli), an unofficial command line client for Signal.

The binding does not implement the Signal protocol itself.
It talks to one of these servers, which can run on the openHAB host, on another machine or in a container:

- **signal-cli daemon** started with `--http`:
  Messages are sent with the JSON-RPC endpoint `/api/v1/rpc`, received messages are pushed via the Server-Sent Events endpoint `/api/v1/events`.
- **[signal-cli-rest-api](https://github.com/bbernhard/signal-cli-rest-api)**, a popular container providing a REST API on top of signal-cli:
  Messages are sent with `/v2/send`, received messages are pushed via a WebSocket in `json-rpc` mode of the container, or fetched periodically in the other modes.

If you already use signal-cli-rest-api, keep it; otherwise the signal-cli daemon is the simpler setup.

Features:

- Send text messages with optional attachments to contacts, groups and to your own account ("Note to Self").
- Receive text messages and use them in rules.
- Discover contacts and groups of the account.

## Prerequisites

### Install signal-cli

Install signal-cli as described in its [installation guide](https://github.com/AsamK/signal-cli#installation), or use one of the community container images.
If you use signal-cli-rest-api, it already contains signal-cli; see [Option 2](#option-2-use-signal-cli-rest-api).
signal-cli 0.14.9 or newer is recommended: from this version on, messages received while the connection to openHAB was interrupted are delivered after reconnecting.

### Register or Link an Account

signal-cli needs its own Signal account.
You can either register a separate phone number, or link signal-cli as an additional device to your existing account, like Signal Desktop.
Both are done once on the command line, see the signal-cli [quickstart](https://github.com/AsamK/signal-cli#usage), or with the API of signal-cli-rest-api:

```shell
# Option 1: link signal-cli to an existing account; scan the printed URI as QR code with the Signal app
signal-cli link -n "openHAB"

# Option 2: register a separate phone number (a captcha may be required)
signal-cli -a +4917012345678 register
signal-cli -a +4917012345678 verify 123-456
```

Which option to choose matters for receiving:

- A linked device receives **all** messages sent to your account, including your private conversations. openHAB then shows them in the channels of the `account` bridge, see [Security and Privacy](#security-and-privacy).
- Messages you write yourself on your phone or another linked device are ignored, except those you write to yourself in the "Note to Self" conversation. With a linked device, "Note to Self" is therefore the way to send commands to openHAB from your own phone; add a `contact` thing with your own number to receive them.

### Option 1: Start the signal-cli Daemon

Start signal-cli as daemon with the HTTP interface:

```shell
signal-cli -a +4917012345678 daemon --http=127.0.0.1:8080 --receive-mode=on-connection
```

- `-a` selects the account. Without it the daemon serves all local accounts and the account has to be set in the bridge configuration.
- `--http=HOST:PORT` sets the address to listen on. signal-cli only accepts requests whose `Host` header matches this address, so use the same host name in the bridge URL. If openHAB runs on another machine, bind the daemon to `0.0.0.0` (which disables this check).
- `--receive-mode=on-connection` makes signal-cli fetch messages from the Signal servers only while openHAB is connected. Without it, messages arriving while openHAB is not connected (e.g. during a restart of openHAB) are fetched by the daemon and never reach openHAB.
- The daemon must keep running; run it as systemd service or container.

### Option 2: Use signal-cli-rest-api

Run the container as described in its [documentation](https://github.com/bbernhard/signal-cli-rest-api), and register or link the account with it.
Set `apiType` of the bridge to `rest` and `account` to the phone number of the account.

The binding detects the mode of the container (`MODE` environment variable) when connecting:

- `json-rpc` (recommended): received messages are pushed to openHAB via a WebSocket immediately.
- `normal` and `native`: received messages are fetched every `pollingInterval` seconds.
  Each request starts signal-cli in the container, which takes a few seconds and causes considerable load, especially in `normal` mode.
  Fetched messages are removed from the container, so other applications polling the same container do not get them anymore.

### Securing the Server

Neither the HTTP interface of signal-cli nor signal-cli-rest-api have **authentication or encryption**: everybody who can reach the port can send messages in your name and read your incoming messages.
Run the server on the openHAB host and bind it to `127.0.0.1` if possible.
If openHAB has to reach it over the network, put it behind a reverse proxy providing HTTPS and HTTP Basic authentication, and set the user name and password in the bridge configuration.

## Supported Things

| Thing Type | Description                                                                         |
|------------|-------------------------------------------------------------------------------------|
| `account`  | Bridge for a Signal account served by a signal-cli daemon or signal-cli-rest-api. Required for all others. |
| `contact`  | A conversation with a single contact.                                               |
| `group`    | A group the account is a member of.                                                 |

## Discovery

Contacts and groups known to signal-cli are added to the inbox automatically when the `account` bridge comes online, and every six hours afterwards.
A scan for Signal things in the UI discovers them immediately.
Blocked or unregistered contacts, blocked groups and groups the account is not a member of are skipped.
The `account` bridge itself has to be added manually.

## Thing Configuration

### `account` Bridge Configuration

| Name              | Type    | Description                                                                                                                                                            | Default                 | Required |
|-------------------|---------|------------------------------------------------------------------------------------------------------------------------------------------------------------------------|-------------------------|----------|
| `apiType`         | text    | Server: `jsonrpc` for the signal-cli daemon, `rest` for signal-cli-rest-api.                                                                                           | `jsonrpc`               | yes      |
| `url`             | text    | Base URL of the server. A path prefix of a reverse proxy is kept, e.g. `https://host/signal`.                                                                          | `http://localhost:8080` | yes      |
| `account`         | text    | Phone number of the account (e.g. `+4917012345678`). Required for signal-cli-rest-api; for the daemon only if it runs without `-a`, where the ACI can be used as well. |                         | no       |
| `username`        | text    | User name for HTTP Basic authentication of a reverse proxy in front of the server (advanced).                                                                          |                         | no       |
| `password`        | text    | Password for HTTP Basic authentication (advanced).                                                                                                                     |                         | no       |
| `maxMessageAge`   | integer | Received messages older than this number of seconds are ignored, `0` accepts messages of any age (advanced).                                                           | 300                     | no       |
| `pollingInterval` | integer | Interval in seconds for fetching received messages from signal-cli-rest-api if it does not run in `json-rpc` mode, at least 5 (advanced).                              | 30                      | no       |

The bridge is online as long as the connection for receiving messages works: the event stream of the daemon, the WebSocket of signal-cli-rest-api, or the periodic requests in its other modes.
If the connection is lost, the binding reconnects with an increasing delay of up to five minutes.
Redirects are not followed; configure the final URL of the server.

While connected, the bridge shows these properties, e.g. on its page in the UI:

| Property        | Description                                                                                  |
|-----------------|----------------------------------------------------------------------------------------------|
| `server`        | `signal-cli daemon` or `signal-cli-rest-api`.                                                |
| `serverMode`    | Mode of signal-cli-rest-api: `json-rpc`, `native` or `normal`.                               |
| `serverVersion` | Version of signal-cli-rest-api.                                                              |
| `receiveMethod` | How messages are received: `Server-Sent Events`, `WebSocket` or `Polling every <n> s`.       |

Messages sent while signal-cli or openHAB was not running are delivered later, possibly days later.
To keep rules from executing outdated commands, messages are ignored if the Signal server received them more than `maxMessageAge` seconds ago.
The clock of the openHAB host has to be correct for this check.

### `contact` Thing Configuration

| Name        | Type | Description                                                                                   | Default | Required |
|-------------|------|-----------------------------------------------------------------------------------------------|---------|----------|
| `recipient` | text | Phone number in international format (e.g. `+4917012345678`), ACI or username of the contact. |         | yes      |

Received messages are assigned to a contact by phone number or ACI.
The ACI always works, the phone number only if signal-cli knows the number of the sender, which depends on the privacy settings of the sender.
For a contact configured by username, messages can be sent, but received messages are not shown.

### `group` Thing Configuration

| Name      | Type | Description                                                                                                                  | Default | Required |
|-----------|------|------------------------------------------------------------------------------------------------------------------------------|---------|----------|
| `groupId` | text | Base64 encoded group ID, as shown by `signal-cli -a ACCOUNT listGroups`, or the group ID of signal-cli-rest-api (`group.…`). |         | yes      |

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
`groupId` is always the group ID of signal-cli, also with signal-cli-rest-api.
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
`groupId` is the base64 encoded group ID of signal-cli or the group ID of signal-cli-rest-api (`group.…`).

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

Rules run with the permissions of openHAB: never use text of a received message as attachment, as the sender could make openHAB send any file openHAB can read or any URL it can reach.

## Full Example

### Thing Configuration

```java
// with signal-cli-rest-api: [ apiType="rest", url="http://127.0.0.1:8080", account="+4917000000000" ]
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

## Security and Privacy

- **Access to the server:** neither signal-cli nor signal-cli-rest-api protect their HTTP interface, see [Securing the Server](#securing-the-server).
- **Check the sender:** Anybody who knows the number or username of the account can send messages to it. When rules react to received messages, use the channels of a `contact` or `group` thing as in the example above, not those of the bridge. The sender name is chosen by the sender and must not be used to identify them; phone number and ACI are verified by Signal.
- **Old messages:** Delayed messages are ignored as configured with `maxMessageAge` of the bridge. Only set it to `0` if no rule executes critical commands, such as opening a door. The `timestamp` of the event is set by the device of the sender and is not suitable for such a check.
- **Message content in openHAB:** Text and sender of received messages become item states when the channels are linked. Item states are written to `events.log` and may be stored by persistence services. With a linked device this applies to all your incoming messages; link the channels of the bridge only if you want that, or use a separate number for signal-cli.
- **Sent messages:** A failed message is logged with its recipient, but never with its text.
