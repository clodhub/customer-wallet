import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import test from "node:test";
import * as web from "../implementation/web/index.ts";
import {
  DEFAULT_KEEP_DAYS, WALLET_KEY, WALLET_KINDS, createWallet, exportAll, importAll, merge, prune, type KeyValueStorage, type WalletItem,
} from "../implementation/web/index.ts";
import { keepBooking, upcomingBookings } from "../examples/consumer.ts";

type Plain = { kind: string; id: string; secret: string; snapshot: string | null; refreshedAt: string | null; expiresAt: string | null };
type Fixture = {
  kinds: string[];
  merges: { name: string; current: Plain[]; incoming: Plain[]; merged: Plain[] }[];
  prunes: { name: string; now: string; keepDays: number; items: Plain[]; kept: Plain[] }[];
};
const fixture: Fixture = JSON.parse(readFileSync(new URL("./fixtures/wallet.json", import.meta.url), "utf8"));
const date = (text: string | null) => (text === null ? null : new Date(text));
const items = (list: Plain[]) => list.map((item) => ({ ...item, refreshedAt: date(item.refreshedAt), expiresAt: date(item.expiresAt) }) as WalletItem);
const plain = (list: WalletItem[]) => list.map((item) => ({ ...item, refreshedAt: item.refreshedAt?.toISOString() ?? null, expiresAt: item.expiresAt?.toISOString() ?? null }));

function memory(): KeyValueStorage & { values: Map<string, string> } {
  const values = new Map<string, string>();
  return { values, getItem: (key) => values.get(key) ?? null, setItem: (key, value) => void values.set(key, value), removeItem: (key) => void values.delete(key) };
}

const booking: WalletItem = { kind: "booking", id: "6a1f00000000000000000003", secret: "cancel-0001",
  snapshot: '{"status":"confirmed"}', refreshedAt: new Date("2027-02-20T10:00:00.000Z"), expiresAt: new Date("2027-03-01T09:00:00.000Z") };
const card: WalletItem = { kind: "giftCard", id: "G4HR-2Y8S-4S5K", secret: "G4HR-2Y8S-4S5K", snapshot: null, refreshedAt: null, expiresAt: null };

test("the entry module exports the wallet, merge, prune and the moving functions", () => {
  assert.deepEqual(Object.keys(web).sort(), ["DEFAULT_KEEP_DAYS", "WALLET_KEY", "WALLET_KINDS", "createWallet", "exportAll", "importAll", "merge", "prune"]);
  assert.deepEqual(WALLET_KINDS, fixture.kinds);
  assert.equal(DEFAULT_KEEP_DAYS, 30);
});

test("merges from the shared fixtures", () => {
  for (const item of fixture.merges) assert.deepEqual(plain(merge(items(item.current), items(item.incoming))), item.merged, item.name);
});

test("prunes from the shared fixtures", () => {
  for (const item of fixture.prunes) assert.deepEqual(plain(prune(items(item.items), new Date(item.now), item.keepDays)), item.kept, item.name);
});

test("merge and prune refuse what only a programming mistake gives, and copy what they return", () => {
  for (const bad of [{ kind: "voucher" }, { id: "" }, { secret: null }, { snapshot: {} }, { refreshedAt: "2027-02-20" }, { expiresAt: new Date("x") }]) {
    assert.throws(() => merge([{ ...booking, ...bad } as WalletItem], []), RangeError, JSON.stringify(bad));
  }
  assert.throws(() => merge(booking as unknown as WalletItem[], []), RangeError);
  for (const days of [-1, 1.5, 3651]) assert.throws(() => prune([booking], new Date(), days), RangeError, String(days));
  assert.throws(() => prune([booking], new Date("x"), 30), RangeError);
  const merged = merge([booking], []);
  merged[0].refreshedAt!.setTime(0);
  assert.equal(booking.refreshedAt!.toISOString(), "2027-02-20T10:00:00.000Z");
});

test("the wallet keeps its items in the storage, tells its listeners, removes, prunes and clears", () => {
  const storage = memory();
  let now = new Date("2027-02-20T10:00:00.000Z");
  const wallet = createWallet(storage, { now: () => now });
  const heard: WalletItem[][] = [];
  const stop = wallet.subscribe((list) => heard.push(list));
  assert.deepEqual(wallet.items(), []);
  assert.deepEqual(plain(wallet.put([card, booking])), plain([booking, card]));
  assert.equal(heard.length, 1);
  wallet.put([card]);
  assert.equal(heard.length, 1, "an unchanged wallet is not written or told again");
  assert.deepEqual(plain(createWallet(storage).items()), plain([booking, card]), "another page reads the same wallet");
  assert.deepEqual(JSON.parse(storage.values.get(WALLET_KEY)!).format, 1);
  assert.equal(wallet.remove("giftCard", card.id), true);
  assert.equal(wallet.remove("member", card.id), false);
  now = new Date("2027-03-31T09:00:00.001Z");
  assert.deepEqual(wallet.prune(), []);
  wallet.put([card]);
  stop();
  wallet.clear();
  assert.equal(storage.values.has(WALLET_KEY), false);
  assert.deepEqual(heard.at(-1)!.map((item) => item.id), [card.id], "a removed listener hears nothing");
  assert.throws(() => createWallet(storage, { keepDays: -1 }), RangeError);
});

test("text that is not a wallet counts as an empty wallet; records that are not items are left out", () => {
  const storage = memory();
  for (const text of ["not json", "[]", '{"format":2,"items":[]}', '{"format":1}']) {
    storage.setItem(WALLET_KEY, text);
    assert.deepEqual(createWallet(storage).items(), [], text);
  }
  storage.setItem(WALLET_KEY, JSON.stringify({ format: 1, items: [plain([card])[0], { ...plain([card])[0], id: "" }, { ...plain([card])[0], kind: "voucher" }] }));
  assert.deepEqual(plain(createWallet(storage).items()), plain([card]));
});

test("exportAll and importAll move a wallet between browsers, one wallet-item record per line", () => {
  const from = memory();
  createWallet(from).put([booking, card]);
  const text = exportAll(from);
  assert.equal(text.split("\n").filter(Boolean).length, 2);
  assert.deepEqual(JSON.parse(text.split("\n")[0]), plain([booking])[0]);
  const to = memory();
  createWallet(to).put([{ ...card, secret: "" }]);
  const result = importAll(to, text + "not json\n" + '{"kind":"giftCard"}\n' + '{"kind":"member","id":"M","secret":"s","snapshot":null,"refreshedAt":"2027","expiresAt":null}\n');
  assert.equal(result.imported, 2);
  assert.equal(result.rejected.length, 3);
  assert.deepEqual(plain(createWallet(to).items()), plain([booking, card]), "merged with what was there");
  assert.equal(exportAll(memory()), "");
  assert.deepEqual(importAll(memory(), ""), { imported: 0, rejected: [] });
});

test("the example keeps Example Studio's booking and shows it until it has ended", () => {
  const storage = memory();
  const answer = { id: "6a1f00000000000000000003", status: "confirmed", endsAt: "2027-03-01T09:00:00.000Z" };
  keepBooking(storage, answer, "cancel-0001", new Date("2027-02-20T10:00:00.000Z"));
  assert.deepEqual(upcomingBookings(storage, new Date("2027-02-21T10:00:00.000Z")), [answer]);
  assert.deepEqual(upcomingBookings(storage, new Date("2027-03-02T10:00:00.000Z")), []);
  assert.equal(createWallet(storage).items().length, 1, "kept for 30 days after its end");
  upcomingBookings(storage, new Date("2027-04-01T10:00:00.000Z"));
  assert.equal(createWallet(storage).items().length, 0);
});
