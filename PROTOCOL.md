# NearTalk NT1

## Discovery

The host creates a fresh random UUIDv4 and a random 32-byte AES key on each attempt. The only advertised application field is this 128-bit service UUID. The in-app QR payload is the 84-character ASCII string `NT1:<uuid>:<key>`. UUIDs are lowercase with hyphens. The key uses base64url without padding. No MAC address, phone name or account identifier is required.

The scanner can start a short foreground BLE scan while the camera initializes. It selects a matching UUID only after reading the code. Both clients drop discovery state when the session ends. The host stops advertising on the first subscription and expires an unused invitation after 90 seconds.

## GATT

The primary service has the advertised UUID. The characteristic UUID is `c559c978-1a29-438d-a829-30b6304b7801`. It offers write with response from scanner to host and notifications from host to scanner. The scanner subscribes using the standard client configuration descriptor. On iOS, Core Bluetooth manages that descriptor. No OS bonding step is requested. Writes are serialized. Android notifications wait for the previous callback, and iOS notifications respect queue backpressure.

## Records

Every record uses AES-256-GCM with a fresh 12-byte nonce and 16-byte authentication tag. Additional authenticated data is UTF-8 `NT1|<uuid>|<direction>|<counter>`, where direction is `C` for scanner or `H` for host. Each direction has an independent decimal counter starting at zero. Each side requires in-order records and ends the session if verification fails.

The wire format is a two-byte unsigned big-endian length followed by the nonce, ciphertext and tag. The length excludes its own two bytes and is 29–633. Split each frame into successive ATT values of up to 20 bytes. Do not combine frames. The decrypted message consists of one opcode byte and its payload.

| Code | Direction | Payload |
| --- | --- | --- |
| 1 HELLO | Scanner → host | Scanner language tag in UTF-8 |
| 2 WELCOME | Host → scanner | Host language tag in UTF-8 |
| 3 READY | Scanner → host | Empty |
| 4 CONFIRM | Host → scanner | Empty |
| 5 TEXT | Either | Four-byte big-endian message ID plus 1–600 UTF-8 bytes |
| 6 RECEIPT | Either | Four-byte message ID from the received text |
| 7 BYE | Either | Empty |

Language tags are checked against the same list in [Java](android/app/src/main/java/app/neartalk/Wire.java) and [Swift](ios/NearTalk/Wire.swift). Each sender numbers texts independently from one and allows four unacknowledged messages. A receipt confirms acceptance by the peer app. It does not imply the user read the message.

## Limits

The QR is a bearer secret. Anyone who obtains it may have access to the conversation. There is no forward secrecy or proof of physical distance. A nearby subscriber can interrupt a connection attempt. Use fresh codes after failures. There is no automatic replay, server backup or session resumption.

## Later translation support

Version 1 only exchanges language preferences and original text. A future version can negotiate translation support after pairing, translate on the sending device when a suitable model is already present, and preserve the original alongside the translated text. Missing models must not delay pairing. A bilingual payload will need explicit versioning and size checks.
