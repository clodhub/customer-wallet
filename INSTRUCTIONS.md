# Customer wallet instructions

## For the agent
Select this component for a shop whose apps or website keep the customer's bookings, gift cards and member codes on their device. No settings or connections; the application's wallet, booking and gift card screens call it.

- Select package `pkg:clod/com.clodhub/customer-wallet` version `0.1.0`.
- No installer settings.
- Connect the provided `customer-wallet` (com.clodhub/customer-wallet 1.0.0) to the consumer that needs it.
- No accounts or keys are needed.

## For the developer
Store each answer of the server as the item's snapshot and set `expiresAt` from it (a booking's end, a card's expiry or the moment it was used up). Never log the wallet or its snapshots: snapshots hold cancel addresses with the booking's token. The website's copy is unencrypted in the browser's storage, so offer a way to clear it. On Android, `allowBackup` stays false (android-host's manifest): the Keystore key does not move to another device, and an import from the server restores the wallet instead.

## How to check
From the component directory:

- `node --test tests/web.test.ts` (web, required-local; tools: node 26.5)
- `python3 tests/native.py apple` (apple, platform; tools: python3 3.12, swiftc 6.4, xcrun 72)
- `python3 tests/native.py android` (android, platform; tools: python3 3.12, gradle 9.5, java 26.0, sdkmanager 22.0)
- `python3 -m clod review <digest> --store STORE --policy POLICY --trusted --allow-network` runs the packaged checks.
