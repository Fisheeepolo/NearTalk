# NearTalk NT2

## Discovery

The host creates a fresh random UUIDv4 and a random 32-byte AES key on each attempt. The only advertised application field is this 128-bit service UUID. The in-app QR payload is the 84-character ASCII string `NT2:<uuid>:<key>`. UUIDs are lowercase with hyphens. The key uses base64url without padding. No MAC address, phone name or account identifier is required.

The scanner can start a short foreground BLE scan while the camera initializes. It selects a matching UUID only after reading the code. Both clients drop discovery state when the session ends. The host stops advertising on the first subscription and expires an unused invitation after 90 seconds.

## GATT

The primary service has the advertised UUID. The characteristic UUID is `c559c978-1a29-438d-a829-30b6304b7801`. It offers write with response from scanner to host and notifications from host to scanner. The scanner subscribes using the standard client configuration descriptor. On iOS, Core Bluetooth manages that descriptor. No OS bonding step is requested. Writes are serialized. Android notifications wait for the previous callback, and iOS notifications respect queue backpressure.

## Records

Every record uses AES-256-GCM with a fresh 12-byte nonce and 16-byte authentication tag. Additional authenticated data is UTF-8 `NT2|<uuid>|<direction>|<counter>`, where direction is `C` for scanner or `H` for host. Each direction has an independent decimal counter starting at zero. Each side requires in-order records and ends the session if verification fails.

The wire format is a two-byte unsigned big-endian length followed by the nonce, ciphertext and tag. The length excludes its own two bytes and is 29–1833. Split each frame into successive ATT values of up to 20 bytes. Do not combine frames. The decrypted message consists of one opcode byte and its payload.

| Code | Direction | Payload |
| --- | --- | --- |
| 1 HELLO | Scanner → host | Scanner language tag in UTF-8 |
| 2 WELCOME | Host → scanner | Host language tag in UTF-8 |
| 3 READY | Scanner → host | One byte, scanner capability (0 or 1) |
| 4 CONFIRM | Host → scanner | One byte, host capability (0 or 1) |
| 5 TEXT | Either | Four-byte big-endian message ID plus 1–600 UTF-8 bytes |
| 6 RECEIPT | Either | Four-byte message ID from the received text |
| 7 BYE | Either | Empty |
| 8 TRANSLATION | Text sender → text receiver | Original message ID (4 bytes) plus 0–1800 UTF-8 bytes |
| 9 BACKUP | Host → scanner | ID (4 bytes) of a text originally sent by the scanner |

Language tags are checked against the same list in [Java](android/app/src/main/java/app/neartalk/Wire.java) and [Swift](ios/NearTalk/Wire.swift). Each sender numbers texts independently from one and allows four unacknowledged messages. A receipt confirms acceptance by the peer app. It does not imply the user read the message.

## Limits

The QR is a bearer secret. Anyone who obtains it may have access to the conversation. There is no forward secrecy or proof of physical distance. A nearby subscriber can interrupt a connection attempt. Use fresh codes after failures. There is no automatic replay, server backup or session resumption.

## Translation election

Both phones first learn the other person's language. A capability byte of 1 means that the phone can translate this pair offline in **both** directions. The language list, destinations and installed model names stay private. English is built in. Both Chinese variants map to the same model. Identical model codes mandate a 0 flag. The election is fixed for the life of a connection. A newly downloaded pack becomes eligible on the next connection.

| Scanner | Host | Device translating |
| --- | --- | --- |
| 0 | 0 | Neither, exchange originals |
| 0 | 1 | Host |
| 1 | 0 | Scanner |
| 1 | 1 | Host, with scanner as backup |

## Asynchronous translations

1. Send TEXT immediately. The receiver returns RECEIPT without waiting for any translation. The two directions have separate ID namespaces.
2. When the elected phone sends a text, it translates from its preferred language into the peer's and attaches TRANSLATION to the original ID. When the elected phone receives a text, it translates locally for display. The peer never has to fetch a model.
3. The recipient keeps the original and displays the translation in the same bubble. IDs allow results to arrive out of order. A zero-length result means translation failed. It never discards the original. The client also treats results over the byte limit and local translation tasks that exceed 25 seconds as failures.
4. When both devices are capable and the host fails to translate its own outgoing text, the scanner can use its local models on receiving an empty result. If the host fails to translate an incoming text, it sends a BACKUP request for the scanner's original ID. The scanner then sends a single TRANSLATION for that ID. Backup failures end in original-only display. There is no retry loop.
5. Each side tracks bounded windows of 150 recent IDs. Unknown, duplicate or unexpected translation results within the window fail validation. Old results outside the window are ignored. Closing the chat invalidates its pending tasks. No application-level receipt is sent for a translation.

The advertisement and GATT pipe are unchanged. NT2 uses a distinct invitation prefix and authenticated version string. An NT1 phone must upgrade before pairing.
