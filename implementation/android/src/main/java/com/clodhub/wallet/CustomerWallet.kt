package com.clodhub.wallet

import java.security.GeneralSecurityException
import java.time.Instant
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

// Where the wallet's bytes are kept.
interface WalletStorage {
    fun load(): ByteArray?
    fun save(bytes: ByteArray)
    fun clear()
}

// The wallet in memory, for previews and checks.
class MemoryWalletStorage(var bytes: ByteArray? = null) : WalletStorage {
    override fun load(): ByteArray? = bytes
    override fun save(bytes: ByteArray) { this.bytes = bytes }
    override fun clear() { bytes = null }
}

// AES-GCM with a random nonce the cipher chooses: version 1, the nonce's length and the nonce, then the ciphertext and
// its tag. Any change to the sealed bytes makes open throw.
internal object SealedBox {
    private const val VERSION = 1
    private const val TRANSFORMATION = "AES/GCM/NoPadding"

    fun seal(key: SecretKey, plain: ByteArray): ByteArray {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key)
        val nonce = cipher.iv
        return byteArrayOf(VERSION.toByte(), nonce.size.toByte()) + nonce + cipher.doFinal(plain)
    }

    fun open(key: SecretKey, sealed: ByteArray): ByteArray {
        if (sealed.size < 2 || sealed[0].toInt() != VERSION) throw GeneralSecurityException("not a sealed wallet")
        val nonceSize = sealed[1].toInt()
        if (nonceSize !in 12..16 || sealed.size < 2 + nonceSize + 16) throw GeneralSecurityException("not a sealed wallet")
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, sealed, 2, nonceSize))
        return cipher.doFinal(sealed, 2 + nonceSize, sealed.size - 2 - nonceSize)
    }
}

// The customer's wallet on this device. Bytes that cannot be read or opened count as an empty wallet (an import from
// the server brings the items back). Listeners hear every change.
class CustomerWallet(
    private val storage: WalletStorage,
    private val keepDays: Int = DEFAULT_KEEP_DAYS,
    private val now: () -> Instant = Instant::now,
) {
    private val listeners = mutableListOf<(List<WalletItem>) -> Unit>()

    @Volatile
    var items: List<WalletItem> = read()
        private set

    private fun read(): List<WalletItem> = try {
        storage.load()?.let { WalletFormat.decode(it) } ?: emptyList()
    } catch (error: IllegalArgumentException) {
        emptyList()
    } catch (error: GeneralSecurityException) {
        emptyList()
    }

    // Merges the items in (a new purchase, a refresh, an import from the server) and keeps the result.
    @Synchronized
    fun put(incoming: List<WalletItem>): List<WalletItem> = replace(merge(items, incoming))

    @Synchronized
    fun remove(kind: WalletItemKind, id: String): Boolean {
        val kept = items.filterNot { it.kind == kind && it.id == id }
        if (kept.size == items.size) return false
        replace(kept)
        return true
    }

    // Removes the items that expired more than keepDays ago.
    @Synchronized
    fun prune(): List<WalletItem> = replace(prune(items, now(), keepDays))

    @Synchronized
    fun clear() {
        storage.clear()
        if (items.isNotEmpty()) {
            items = emptyList()
            tell(items)
        }
    }

    // Adds a listener; the function it returns removes it.
    fun subscribe(listener: (List<WalletItem>) -> Unit): () -> Unit {
        synchronized(listeners) { listeners.add(listener) }
        return { synchronized(listeners) { listeners.remove(listener) } }
    }

    private fun replace(next: List<WalletItem>): List<WalletItem> {
        if (next != items) {
            storage.save(WalletFormat.encode(next))
            items = next
            tell(next)
        }
        return items
    }

    private fun tell(current: List<WalletItem>) {
        for (listener in synchronized(listeners) { listeners.toList() }) listener(current)
    }
}
