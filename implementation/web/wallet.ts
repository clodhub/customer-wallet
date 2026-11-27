// The customer's bookings, gift cards, gift card purchases and member codes kept on the device, each with its secret
// (a booking's cancel token, a card's code) and the server's last answer about it as JSON text, so the wallet knows
// nothing of the server. On the website the browser's storage keeps it, unencrypted: the browser has no secret store.
export type WalletItemKind = "booking" | "giftCard" | "giftCardPurchase" | "member";
export type WalletItem = {
  kind: WalletItemKind;
  id: string;
  secret: string;
  // The server's last answer about the item, as JSON text; null before the first refresh.
  snapshot: string | null;
  refreshedAt: Date | null;
  // When the item stops mattering (a booking's end, a card's expiry or last use); null keeps it until removed.
  expiresAt: Date | null;
};
export type KeyValueStorage = { getItem(key: string): string | null; setItem(key: string, value: string): void; removeItem(key: string): void };
export type Wallet = {
  items(): WalletItem[];
  put(items: readonly WalletItem[]): WalletItem[];
  remove(kind: WalletItemKind, id: string): boolean;
  prune(): WalletItem[];
  clear(): void;
  subscribe(listener: (items: WalletItem[]) => void): () => void;
};
export type WalletOptions = { key?: string; keepDays?: number; now?: () => Date };
export type ImportResult = { imported: number; rejected: string[] };

export const WALLET_KINDS: readonly WalletItemKind[] = ["booking", "giftCard", "giftCardPurchase", "member"];
export const WALLET_KEY = "clodhub.customer-wallet";
export const DEFAULT_KEEP_DAYS = 30;
const DAY = 86_400_000;
const LONGEST_KEEP_DAYS = 3650;

function instantOrNull(value: unknown, name: string): Date | null {
  if (value === null) return null;
  if (!(value instanceof Date) || Number.isNaN(value.getTime())) throw new RangeError(`${name} is a valid Date or null`);
  return new Date(value.getTime());
}

// A checked copy: the wallet never shares Dates with its callers.
function itemOf(value: WalletItem): WalletItem {
  if (!WALLET_KINDS.includes(value?.kind)) throw new RangeError(`kind is one of ${WALLET_KINDS.join(", ")}`);
  if (typeof value.id !== "string" || value.id === "") throw new RangeError("id is a non-empty string");
  if (typeof value.secret !== "string") throw new RangeError("secret is a string");
  if (value.snapshot !== null && typeof value.snapshot !== "string") throw new RangeError("snapshot is JSON text or null");
  return { kind: value.kind, id: value.id, secret: value.secret, snapshot: value.snapshot,
    refreshedAt: instantOrNull(value.refreshedAt, "refreshedAt"), expiresAt: instantOrNull(value.expiresAt, "expiresAt") };
}

const order = (a: WalletItem, b: WalletItem) => WALLET_KINDS.indexOf(a.kind) - WALLET_KINDS.indexOf(b.kind) || (a.id < b.id ? -1 : a.id > b.id ? 1 : 0);

// The later refresh wins (no refresh is the earliest; a tie goes to the later item), but a secret is never replaced by
// an empty one.
function combine(earlier: WalletItem, later: WalletItem): WalletItem {
  const laterWins = (later.refreshedAt?.getTime() ?? -Infinity) >= (earlier.refreshedAt?.getTime() ?? -Infinity);
  const [winner, loser] = laterWins ? [later, earlier] : [earlier, later];
  return { ...winner, secret: winner.secret !== "" ? winner.secret : loser.secret };
}

/** The items of both lists, one per kind and id, in kind order (booking, giftCard, giftCardPurchase, member) then id order. */
export function merge(current: readonly WalletItem[], incoming: readonly WalletItem[]): WalletItem[] {
  if (!Array.isArray(current) || !Array.isArray(incoming)) throw new RangeError("current and incoming are arrays");
  const found = new Map<string, WalletItem>();
  for (const item of [...current, ...incoming].map(itemOf)) {
    const key = `${item.kind}\u0000${item.id}`;
    const earlier = found.get(key);
    found.set(key, earlier ? combine(earlier, item) : item);
  }
  return [...found.values()].sort(order);
}

/** The items to keep: those with no expiry, or that expired at most keepDays before now. */
export function prune(items: readonly WalletItem[], now: Date, keepDays: number): WalletItem[] {
  if (!(now instanceof Date) || Number.isNaN(now.getTime())) throw new RangeError("now is a valid Date");
  if (!Number.isInteger(keepDays) || keepDays < 0 || keepDays > LONGEST_KEEP_DAYS) throw new RangeError(`keepDays is a whole number from 0 to ${LONGEST_KEEP_DAYS}`);
  const limit = now.getTime() - keepDays * DAY;
  return items.map(itemOf).filter((item) => item.expiresAt === null || item.expiresAt.getTime() >= limit);
}

type Plain = { kind: string; id: string; secret: string; snapshot: string | null; refreshedAt: string | null; expiresAt: string | null };

const plain = (item: WalletItem): Plain => ({ kind: item.kind, id: item.id, secret: item.secret, snapshot: item.snapshot,
  refreshedAt: item.refreshedAt?.toISOString() ?? null, expiresAt: item.expiresAt?.toISOString() ?? null });

// One record of the com.clodhub/wallet-item format, or null when it is not one.
function fromPlain(value: unknown): WalletItem | null {
  if (typeof value !== "object" || value === null || Array.isArray(value)) return null;
  const record = value as Record<string, unknown>;
  const keys = Object.keys(record).sort();
  if (keys.join() !== "expiresAt,id,kind,refreshedAt,secret,snapshot") return null;
  const date = (text: unknown) => (text === null ? null
    : typeof text === "string" && /^\d{4}-\d\d-\d\dT\d\d:\d\d:\d\d(\.\d{1,3})?Z$/.test(text) && !Number.isNaN(Date.parse(text)) ? new Date(text) : undefined);
  const refreshedAt = date(record.refreshedAt);
  const expiresAt = date(record.expiresAt);
  if (refreshedAt === undefined || expiresAt === undefined) return null;
  try {
    return itemOf({ ...(record as Omit<Plain, "refreshedAt" | "expiresAt">), refreshedAt, expiresAt } as WalletItem);
  } catch {
    return null;
  }
}

function read(storage: KeyValueStorage, key: string): WalletItem[] {
  const text = storage.getItem(key);
  if (text === null) return [];
  try {
    const document = JSON.parse(text) as { format?: unknown; items?: unknown };
    if (document?.format !== 1 || !Array.isArray(document.items)) return [];
    return document.items.map(fromPlain).filter((item): item is WalletItem => item !== null);
  } catch {
    return [];
  }
}

const text = (items: readonly WalletItem[]) => JSON.stringify({ format: 1, items: items.map(plain) });

/** The wallet kept in `storage` (localStorage) under `key`; text that cannot be read counts as an empty wallet. */
export function createWallet(storage: KeyValueStorage, options: WalletOptions = {}): Wallet {
  const key = options.key ?? WALLET_KEY;
  const keepDays = options.keepDays ?? DEFAULT_KEEP_DAYS;
  const now = options.now ?? (() => new Date());
  if (!Number.isInteger(keepDays) || keepDays < 0 || keepDays > LONGEST_KEEP_DAYS) throw new RangeError(`keepDays is a whole number from 0 to ${LONGEST_KEEP_DAYS}`);
  const listeners = new Set<(items: WalletItem[]) => void>();
  const replace = (items: WalletItem[]) => {
    const next = text(items);
    if (storage.getItem(key) !== next) {
      storage.setItem(key, next);
      for (const listener of listeners) listener(read(storage, key));
    }
    return read(storage, key);
  };
  return {
    items: () => read(storage, key),
    put: (items) => replace(merge(read(storage, key), items)),
    remove(kind, id) {
      const current = read(storage, key);
      const kept = current.filter((item) => item.kind !== kind || item.id !== id);
      if (kept.length === current.length) return false;
      replace(kept);
      return true;
    },
    prune: () => replace(prune(read(storage, key), now(), keepDays)),
    clear() {
      if (storage.getItem(key) === null) return;
      storage.removeItem(key);
      for (const listener of listeners) listener([]);
    },
    subscribe(listener) {
      listeners.add(listener);
      return () => void listeners.delete(listener);
    },
  };
}

/** Every item as one com.clodhub/wallet-item record per line (instants as ISO 8601 text), for moving to another browser. */
export function exportAll(storage: KeyValueStorage, key: string = WALLET_KEY): string {
  const items = read(storage, key);
  return items.length ? items.map((item) => JSON.stringify(plain(item))).join("\n") + "\n" : "";
}

/** Merges the records of an export into the wallet and lists the lines that were not records. */
export function importAll(storage: KeyValueStorage, ndjson: string, key: string = WALLET_KEY): ImportResult {
  const items: WalletItem[] = [];
  const rejected: string[] = [];
  for (const line of ndjson.split("\n")) {
    if (!line.trim()) continue;
    let item: WalletItem | null = null;
    try {
      item = fromPlain(JSON.parse(line));
    } catch {
      item = null;
    }
    if (item) items.push(item);
    else rejected.push(line);
  }
  if (items.length) storage.setItem(key, text(merge(read(storage, key), items)));
  return { imported: items.length, rejected };
}
