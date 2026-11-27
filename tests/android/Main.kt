@file:Suppress("UNCHECKED_CAST")

import com.clodhub.wallet.CustomerWallet
import com.clodhub.wallet.MemoryWalletStorage
import com.clodhub.wallet.SealedBox
import com.clodhub.wallet.WalletFormat
import com.clodhub.wallet.WalletItem
import com.clodhub.wallet.WalletItemKind
import com.clodhub.wallet.WalletStorage
import com.clodhub.wallet.merge
import com.clodhub.wallet.prune
import java.io.File
import java.security.GeneralSecurityException
import java.time.Instant
import javax.crypto.KeyGenerator
import kotlin.system.exitProcess

// Runs the shared fixtures (tests/fixtures/wallet.json) against the Kotlin merge and prune on the JVM, then the kept
// form, the AES-GCM sealing with a key made here (the Android Keystore's own key needs a device) and CustomerWallet over
// a memory storage. Run from the package root.
fun check(condition: Boolean, message: String) {
    if (!condition) { System.err.println("FAILED: $message"); exitProcess(1) }
}

fun refused(block: () -> Unit): Boolean = try { block(); false } catch (error: IllegalArgumentException) { true }

fun items(value: Any?): List<WalletItem> = (value as List<Map<String, Any?>>).map {
    WalletItem(WalletItemKind.of(it["kind"] as String)!!, it["id"] as String, it["secret"] as String, it["snapshot"] as String?,
        (it["refreshedAt"] as String?)?.let(Instant::parse), (it["expiresAt"] as String?)?.let(Instant::parse))
}

fun main() {
    val fixture = Json.parse(File("tests/fixtures/wallet.json").readText()) as Map<String, Any?>
    check(fixture["kinds"] == WalletItemKind.entries.map { it.code }, "kinds in their order")
    var assertions = 1
    for (item in fixture["merges"] as List<Map<String, Any?>>) {
        val merged = merge(items(item["current"]), items(item["incoming"]))
        check(merged == items(item["merged"]), "${item["name"]}: ${merged.map { "${it.kind} ${it.id} ${it.secret}" }}")
        assertions++
    }
    for (item in fixture["prunes"] as List<Map<String, Any?>>) {
        val kept = prune(items(item["items"]), Instant.parse(item["now"] as String), (item["keepDays"] as Long).toInt())
        check(kept == items(item["kept"]), "${item["name"]}: ${kept.map { it.id }}")
        assertions++
    }
    check(refused { WalletItem(WalletItemKind.MEMBER, "", "s") }, "an item needs an id")
    check(refused { prune(emptyList(), Instant.EPOCH, -1) } && refused { prune(emptyList(), Instant.EPOCH, 3651) }, "keepDays limits")

    // The kept form: every field, instants to the nanosecond, any text.
    val booking = WalletItem(WalletItemKind.BOOKING, "6a1f00000000000000000003", "cancel-0001",
        """{"status":"confirmed","place":"Calle de Alcalá 123"}""", Instant.parse("2027-02-20T10:00:00.123456789Z"), Instant.parse("2027-03-01T09:00:00Z"))
    val card = WalletItem(WalletItemKind.GIFT_CARD, "G4HR-2Y8S-4S5K", "G4HR-2Y8S-4S5K")
    check(WalletFormat.decode(WalletFormat.encode(listOf(booking, card))) == listOf(booking, card), "the kept form round trip")
    check(WalletFormat.decode(WalletFormat.encode(emptyList())).isEmpty(), "an empty wallet")
    for (junk in listOf(byteArrayOf(), byteArrayOf(0, 0, 0, 2, 0, 0, 0, 0), WalletFormat.encode(listOf(card)) + 1, WalletFormat.encode(listOf(card)).copyOf(20))) {
        check(refused { WalletFormat.decode(junk) }, "junk is refused: ${junk.size} bytes")
    }

    // Sealing: what is sealed opens with its key only, and a changed byte is caught.
    val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
    val plain = WalletFormat.encode(listOf(booking))
    val sealed = SealedBox.seal(key, plain)
    check(SealedBox.open(key, sealed).contentEquals(plain), "sealed then opened")
    check(!sealed.contentEquals(SealedBox.seal(key, plain)), "a new nonce each time")
    check(String(sealed, Charsets.ISO_8859_1).indexOf("cancel-0001") < 0, "the secret is not readable in the sealed bytes")
    val changed = sealed.copyOf().also { it[it.size - 1] = (it[it.size - 1].toInt() xor 1).toByte() }
    val other = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
    for (bad in listOf({ SealedBox.open(key, changed) }, { SealedBox.open(other, sealed) }, { SealedBox.open(key, byteArrayOf(1, 12)) })) {
        check(try { bad(); false } catch (error: GeneralSecurityException) { true }, "a changed or foreign box does not open")
    }

    // The wallet: merge in, persist, tell listeners, remove, prune, clear; unreadable bytes are an empty wallet.
    val storage = MemoryWalletStorage()
    var now = Instant.parse("2027-02-20T10:00:00Z")
    val wallet = CustomerWallet(storage, keepDays = 30, now = { now })
    val heard = mutableListOf<List<WalletItem>>()
    val stop = wallet.subscribe { heard.add(it) }
    check(wallet.items.isEmpty(), "a new wallet is empty")
    check(wallet.put(listOf(card, booking)) == listOf(booking, card) && heard == listOf(listOf(booking, card)), "put merges, keeps and tells")
    wallet.put(listOf(card))
    check(heard.size == 1, "an unchanged wallet is not saved or told again")
    check(CustomerWallet(storage).items == listOf(booking, card), "the wallet survives a restart")
    check(wallet.remove(WalletItemKind.GIFT_CARD, card.id) && wallet.items == listOf(booking), "remove")
    check(!wallet.remove(WalletItemKind.MEMBER, card.id), "removing what is not there changes nothing")
    now = Instant.parse("2027-03-31T09:00:00.001Z")
    check(wallet.prune().isEmpty() && heard.last().isEmpty(), "prune after the kept days")
    wallet.put(listOf(card))
    stop()
    wallet.clear()
    check(wallet.items.isEmpty() && storage.bytes == null && heard.last() == listOf(card), "clear, and a removed listener hears nothing")
    check(CustomerWallet(MemoryWalletStorage("not a wallet".toByteArray())).items.isEmpty(), "unreadable bytes are an empty wallet")
    val sealedStorage = object : WalletStorage {
        var bytes: ByteArray? = null
        override fun load() = bytes?.let { SealedBox.open(key, it) }
        override fun save(bytes: ByteArray) { this.bytes = SealedBox.seal(key, bytes) }
        override fun clear() { bytes = null }
    }
    CustomerWallet(sealedStorage).put(listOf(booking))
    check(CustomerWallet(sealedStorage).items == listOf(booking), "a sealed storage keeps the wallet")
    sealedStorage.bytes = sealedStorage.bytes!!.copyOf().also { it[5] = (it[5].toInt() xor 1).toByte() }
    check(CustomerWallet(sealedStorage).items.isEmpty(), "a box that does not open is an empty wallet")
    assertions += 24
    println("customer-wallet Kotlin checks passed: $assertions assertions")
}
