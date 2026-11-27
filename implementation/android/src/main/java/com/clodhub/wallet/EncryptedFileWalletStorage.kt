package com.clodhub.wallet

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.File
import java.io.IOException
import java.security.KeyStore
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

// The wallet in a file of the application's private folder, sealed with an AES-GCM key that the Android Keystore makes
// and keeps on this device: the key never leaves it, so a copy of the file is unreadable elsewhere.
class EncryptedFileWalletStorage(private val file: File, private val keyAlias: String = "com.clodhub.customer-wallet") : WalletStorage {
    constructor(context: Context) : this(File(context.filesDir, "customer-wallet.sealed"))

    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(keyAlias, null) as SecretKey?)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(keyAlias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return generator.generateKey()
    }

    override fun load(): ByteArray? = if (file.isFile) SealedBox.open(key(), file.readBytes()) else null

    // Written beside the file, then moved over it, so a crash never leaves half a wallet.
    override fun save(bytes: ByteArray) {
        val next = File(file.parentFile, file.name + ".next")
        next.writeBytes(SealedBox.seal(key(), bytes))
        if (!next.renameTo(file)) throw IOException("cannot replace ${file.name}")
    }

    override fun clear() {
        file.delete()
    }
}
