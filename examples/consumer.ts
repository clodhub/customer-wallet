import { createWallet, type KeyValueStorage, type WalletItem } from "../implementation/web/index.ts";

// Example Studio's website keeps what a customer bought in the browser, refreshed from its server.
// A booking as the server answers it, and its cancel token.
export type BookingAnswer = { id: string; status: string; endsAt: string };

export function keepBooking(storage: KeyValueStorage, answer: BookingAnswer, token: string, now: Date): WalletItem[] {
  const wallet = createWallet(storage, { now: () => now });
  return wallet.put([{ kind: "booking", id: answer.id, secret: token, snapshot: JSON.stringify(answer), refreshedAt: now, expiresAt: new Date(answer.endsAt) }]);
}

// The bookings to show, soonest first, read back from their kept answers.
export function upcomingBookings(storage: KeyValueStorage, now: Date): BookingAnswer[] {
  const wallet = createWallet(storage, { now: () => now });
  wallet.prune();
  return wallet.items()
    .filter((item) => item.kind === "booking" && item.snapshot !== null)
    .map((item) => JSON.parse(item.snapshot!) as BookingAnswer)
    .filter((answer) => answer.status === "confirmed" && new Date(answer.endsAt) > now)
    .sort((a, b) => a.endsAt.localeCompare(b.endsAt));
}
