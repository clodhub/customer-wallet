package com.clodhub.wallet

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.time.Instant

enum class WalletItemKind(val code: String) {
    BOOKING("booking"), GIFT_CARD("giftCard"), GIFT_CARD_PURCHASE("giftCardPurchase"), MEMBER("member");

    companion object {
        fun of(code: String): WalletItemKind? = entries.firstOrNull { it.code == code }
    }
}

// One thing the customer keeps: its secret (a booking's cancel token, a card's code) and the server's last answer
// about it as JSON text, so the wallet knows nothing of the server. snapshot is null before the first refresh; expiresAt
// is when the item stops mattering (a booking's end, a card's expiry or last use), null keeping it until removed.
data class WalletItem(
    val kind: WalletItemKind,
    val id: String,
    val secret: String,
    val snapshot: String? = null,
    val refreshedAt: Instant? = null,
    val expiresAt: Instant? = null,
) {
    init {
        require(id.isNotEmpty()) { "a wallet item needs an id" }
    }
}

const val DEFAULT_KEEP_DAYS = 30

// The items of both lists, one per kind and id, in kind order (booking, giftCard, giftCardPurchase, member) then id
// order. The later refresh wins (no refresh is the earliest; a tie goes to the later item), but a secret is never
// replaced by an empty one.
fun merge(current: List<WalletItem>, incoming: List<WalletItem>): List<WalletItem> {
    val found = LinkedHashMap<Pair<WalletItemKind, String>, WalletItem>()
    for (item in current + incoming) {
        val key = item.kind to item.id
        val earlier = found[key]
        if (earlier == null) {
            found[key] = item
            continue
        }
        val laterWins = (item.refreshedAt ?: Instant.MIN) >= (earlier.refreshedAt ?: Instant.MIN)
        val winner = if (laterWins) item else earlier
        val loser = if (laterWins) earlier else item
        found[key] = if (winner.secret.isEmpty()) winner.copy(secret = loser.secret) else winner
    }
    return found.values.sortedWith(compareBy<WalletItem> { it.kind.ordinal }.thenBy { it.id })
}

// The items to keep, in their order: those with no expiry, or that expired at most keepDays before now.
fun prune(items: List<WalletItem>, now: Instant, keepDays: Int): List<WalletItem> {
    require(keepDays in 0..3650) { "keepDays is a whole number from 0 to 3650" }
    val limit = now.minusSeconds(keepDays * 86_400L)
    return items.filter { item -> item.expiresAt?.let { !it.isBefore(limit) } ?: true }
}

// The kept form: format 1, then each item's fields, texts as UTF-8 with their length, instants to the nanosecond.
internal object WalletFormat {
    private const val FORMAT = 1

    fun encode(items: List<WalletItem>): ByteArray {
        val bytes = ByteArrayOutputStream()
        DataOutputStream(bytes).use { out ->
            out.writeInt(FORMAT)
            out.writeInt(items.size)
            for (item in items) {
                text(out, item.kind.code)
                text(out, item.id)
                text(out, item.secret)
                out.writeBoolean(item.snapshot != null)
                item.snapshot?.let { text(out, it) }
                instant(out, item.refreshedAt)
                instant(out, item.expiresAt)
            }
        }
        return bytes.toByteArray()
    }

    // Throws IllegalArgumentException for bytes that are not a wallet of format 1.
    fun decode(bytes: ByteArray): List<WalletItem> = try {
        DataInputStream(ByteArrayInputStream(bytes)).use { input ->
            require(input.readInt() == FORMAT) { "not a wallet of format $FORMAT" }
            val count = input.readInt()
            require(count in 0..100_000) { "not a wallet" }
            val items = List(count) {
                val kind = requireNotNull(WalletItemKind.of(text(input))) { "unknown kind" }
                val id = text(input)
                val secret = text(input)
                val snapshot = if (input.readBoolean()) text(input) else null
                WalletItem(kind, id, secret, snapshot, instant(input), instant(input))
            }
            require(input.read() == -1) { "bytes after the wallet" }
            items
        }
    } catch (error: java.io.IOException) {
        throw IllegalArgumentException("not a wallet", error)
    }

    private fun text(out: DataOutputStream, value: String) {
        val bytes = value.toByteArray(Charsets.UTF_8)
        out.writeInt(bytes.size)
        out.write(bytes)
    }

    private fun text(input: DataInputStream): String {
        val size = input.readInt()
        require(size in 0..16_000_000) { "not a wallet" }
        return ByteArray(size).also { input.readFully(it) }.toString(Charsets.UTF_8)
    }

    private fun instant(out: DataOutputStream, value: Instant?) {
        out.writeBoolean(value != null)
        if (value != null) {
            out.writeLong(value.epochSecond)
            out.writeInt(value.nano)
        }
    }

    private fun instant(input: DataInputStream): Instant? = if (input.readBoolean()) Instant.ofEpochSecond(input.readLong(), input.readInt().toLong()) else null
}
