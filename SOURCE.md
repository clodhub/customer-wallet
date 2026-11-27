# Source mapping

Reference revision: `219d7dc979278f850fe0efd83c5e11eee26c3217` of `george-mcintyre/totalsculpt` (the totalsculpt.com web monorepo). Paths below are relative to that repository's root.

The source keeps nothing of a customer's purchases on their device: a booking is reached by the cancel link of its email (`web/apps/beauty-center/src/lib/reservation-fulfilment.ts:73`) and a gift card by its code (`web/apps/beauty-center/src/lib/voucher-code.ts:3`). The wallet is new; a booking's secret is that cancel token, a card's its code.

- `implementation/web/wallet.ts`: new; the items, `merge` and `prune`, and the wallet in the browser's storage. Reading the stored JSON and taking unreadable text as empty follows the gift cards page's verified emails (`web/apps/beauty-center/src/app/[locale]/gift-cards/page.tsx:34-57`); the move between browsers (`exportAll`, `importAll`) is an addition.
- `implementation/web/index.ts`: new; the entry module.
- `implementation/apple/Sources/WalletItems.swift`, `implementation/android/src/main/java/com/clodhub/wallet/WalletItems.kt`: new; the same items, `merge` and `prune` in Swift and Kotlin, run against the same fixtures, with each platform's kept form.
- `implementation/apple/Sources/CustomerWallet.swift`: new; the wallet as an `ObservableObject` over a storage: the Keychain (`kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly`, the data protection keychain) or memory.
- `implementation/android/src/main/java/com/clodhub/wallet/CustomerWallet.kt`, `EncryptedFileWalletStorage.kt`: new; the wallet with listeners over a storage, AES-GCM sealing, and the private file sealed with an Android Keystore key.
- Left behind: fetching items from a server, which the application does before it passes them to `put`; the component keeps what it is given.
- `tests/web.test.ts`, `tests/apple/main.swift`, `tests/android/Main.kt`, `tests/android/Json.kt`, `tests/android/gradle/*`, `tests/native.py`, `tests/fixtures/wallet.json`, `examples/consumer.ts`: new.
