# Customer wallet component

## Purpose and facilities
`customer-wallet` keeps what a customer has from a shop on their own device, so the app shows their bookings, cards and member codes offline and an app installed later can bring them back: each item is a booking, gift card, gift card purchase or member code with its id, its secret (a booking's cancel token, a card's code), the server's last answer about it as JSON text and when that answer came, and when it stops mattering. The component knows nothing of the server: the application refreshes each item from its server and decides its expiry from the answer. `merge` (one item per kind and id, the later answer winning, a secret never replaced by an empty one) and `prune` (items expired more than `keepDays` ago go) are written in TypeScript, Swift and Kotlin and each language's check runs the same fixtures. Kept on iPhone, iPad and Mac in the Keychain (this device only, readable after the first unlock) and observed by SwiftUI (`ObservableObject`); on Android in a private file sealed with AES-GCM under a key the Android Keystore makes and keeps on the device, observed through `subscribe`; on the website in `localStorage`, unencrypted, since the browser has no secret store. Not on Apple TV, which shows no customer's data.

Facilities: `customer-wallet` (The customer's bookings, gift cards and member codes kept on the device with their secrets and the server's last answer about each).

## User inputs
No settings. `keepDays` (default 30) is how long an expired item stays; the application may pass another.

## Artefacts and dependencies
`component.json` maps every `implementation/` source into `components/customer-wallet/`:

- `implementation/android/src/main/java/com/clodhub/wallet/CustomerWallet.kt` -> `components/customer-wallet/android/src/main/java/com/clodhub/wallet/CustomerWallet.kt`
- `implementation/android/src/main/java/com/clodhub/wallet/EncryptedFileWalletStorage.kt` -> `components/customer-wallet/android/src/main/java/com/clodhub/wallet/EncryptedFileWalletStorage.kt`
- `implementation/android/src/main/java/com/clodhub/wallet/WalletItems.kt` -> `components/customer-wallet/android/src/main/java/com/clodhub/wallet/WalletItems.kt`
- `implementation/apple/Sources/CustomerWallet.swift` -> `components/customer-wallet/apple/Sources/CustomerWallet.swift`
- `implementation/apple/Sources/WalletItems.swift` -> `components/customer-wallet/apple/Sources/WalletItems.swift`
- `implementation/web/index.ts` -> `components/customer-wallet/web/index.ts`
- `implementation/web/wallet.ts` -> `components/customer-wallet/web/wallet.ts`

Dependencies: none.
`tools.lock.json` pins verification tools: node 26.5, python3 3.12, swiftc 6.4, xcrun 72, gradle 9.5, java 26.0, sdkmanager 22.0. Licence: `Apache-2.0` (`LICENCE`, `NOTICE`).

## Provided interfaces
- `interfaces/customer-wallet.json` defines `customer-wallet` (com.clodhub/customer-wallet) version 1.0.0.

## Required interfaces
None.

## Integration
Apple: `@StateObject var wallet = CustomerWallet()`; after a purchase `try wallet.put([WalletItem(kind: .booking, id:, secret: token, snapshot: answerJSON, refreshedAt: .now, expiresAt: booking.endsAt)])`; to refresh, read each item's answer from the server and `put` it again; at start `try wallet.prune()`. Items imported from a server (for an app installed later), each with its snapshot, are merged by `put`: the newer snapshot wins (the later `refreshedAt`), and a secret is never replaced by an empty one. Android: `val wallet = CustomerWallet(EncryptedFileWalletStorage(context))`, the same `put`, `remove`, `prune`, `clear`, and `wallet.subscribe { items -> state.value = items }` for Compose. Web: `const wallet = createWallet(localStorage)` with `put`, `items`, `prune` and `subscribe`; `exportAll` and `importAll` move a wallet to another browser. Booking reminders and the booking calendar read the bookings from it.

## Visual definition and connected examples
`visual/definition.json` maps its ports to the provided and required interfaces. `visual/examples/connected.json` connects the component to an illustrative application consumer. Both image formats and a text description are retained under `visual/output/`.

## Infrastructure
No service. The items stay on the customer's device: the Keychain item `com.clodhub.customer-wallet` / `wallet`, the file `customer-wallet.sealed` in the application's files folder with the Keystore key `com.clodhub.customer-wallet`, or the `localStorage` key `clodhub.customer-wallet`.

## Verification
Required-local: `node --test tests/web.test.ts` runs the shared fixtures (`tests/fixtures/wallet.json`: 10 merges, 4 prunes), the refusal of items only a programming mistake gives, the wallet in a storage (put, listeners, remove, prune, clear, unreadable text), the move between browsers with `exportAll` and `importAll`, and the example. Platform: `python3 tests/native.py apple` compiles the Swift with `tests/apple/main.swift` for this Mac and runs the same fixtures and `CustomerWallet` over a memory storage (merge, publishing to SwiftUI, a restart, remove, prune, clear, unreadable bytes, the kept form), then type-checks every source for the iOS simulator, Mac Catalyst and the Apple TV simulator; `KeychainWalletStorage` is compiled but not run, since the data protection Keychain needs a signed application. `python3 tests/native.py android` builds `tests/android/gradle` with Gradle: every Kotlin source, `EncryptedFileWalletStorage` compiled against the Android SDK's `android.jar` (platform 36), then runs on the JVM the same fixtures, the kept form, AES-GCM sealing with a key made by the check (a changed byte or another key does not open) and `CustomerWallet` over memory and sealed storages; the Android Keystore itself needs a device and is not run.

- `node --test tests/web.test.ts` (web, required-local; tools: node 26.5)
- `python3 tests/native.py apple` (apple, platform; tools: python3 3.12, swiftc 6.4, xcrun 72)
- `python3 tests/native.py android` (android, platform; tools: python3 3.12, gradle 9.5, java 26.0, sdkmanager 22.0)

## Scenarios and presentation
A customer buys a gift card and books a Relaxing Massage at Example Studio in the app: both go into the wallet with the card's code and the booking's cancel token. On the train with no signal they open the wallet and see both. They cancel the booking from the wallet: the refreshed answer replaces the old one. A month after the massage date the booking leaves the wallet. On a new phone the app imports their items from the server and the card comes back.

## Updates and removal
Patch updates replace the files. The kept items are described by `migration.json` (`com.clodhub/wallet-item` 1.0.0). Removal deletes the code; the kept items stay on the device until the application clears the wallet or is removed.
