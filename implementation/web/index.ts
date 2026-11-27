// The entry module of customer-wallet's web code: the wallet in the browser's storage, and merge and prune.
export { DEFAULT_KEEP_DAYS, WALLET_KEY, WALLET_KINDS, createWallet, exportAll, importAll, merge, prune } from "./wallet.ts";
export type { ImportResult, KeyValueStorage, Wallet, WalletItem, WalletItemKind, WalletOptions } from "./wallet.ts";
