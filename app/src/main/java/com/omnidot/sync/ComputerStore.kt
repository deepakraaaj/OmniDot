package com.omnidot.sync

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.KeyStore
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Pairing a computer again must not leave a dead entry, so this replaces the one with the same name, unless Bluetooth
 * shows that it is another computer.
 */
internal fun List<Computer>.adding(computer: Computer): List<Computer> =
    filterNot { it.id == computer.id || (it.name == computer.name && it.bluetooth == computer.bluetooth) } + computer

/**
 * The paired computers, encrypted with a key that never leaves Android Keystore, in a folder that Android leaves out
 * of backups. An unreadable file counts as no computers: pairing again is safe and quick.
 */
class ComputerStore private constructor(private val file: File) {
    /** This phone's own id, sent when pairing. */
    val device: String
    private val state: MutableStateFlow<List<Computer>>
    val computers: StateFlow<List<Computer>> get() = state

    init {
        val saved = runCatching { JSONObject(decrypt(file.readBytes())) }.getOrNull()
        device = saved?.optString("device")?.ifBlank { null } ?: UUID.randomUUID().toString()
        state = MutableStateFlow(saved?.optJSONArray("computers")?.let(::read).orEmpty())
    }

    fun add(computer: Computer) = change { it.adding(computer) }

    fun remove(id: String) = change { list -> list.filterNot { it.id == id } }

    /** Does nothing when the computer has been removed meanwhile. */
    fun update(computer: Computer) = change { list -> list.map { if (it.id == computer.id) computer else it } }

    @Synchronized
    private fun change(f: (List<Computer>) -> List<Computer>) {
        val next = f(state.value)
        if (next == state.value) return
        val json = JSONObject().put("device", device).put("computers", JSONArray(next.map(::write)))
        val temporary = File(file.path + ".tmp")
        temporary.writeBytes(encrypt(json.toString()))
        check(temporary.renameTo(file)) { "Could not save the computers" }
        state.value = next
    }

    private fun write(c: Computer) = JSONObject().put("id", c.id).put("key", c.key).put("name", c.name)
        .put("addresses", JSONArray(c.addresses)).put("port", c.port).apply { c.lastSync?.let { put("lastSync", it) } }.putOpt("bluetooth", c.bluetooth)

    private fun read(array: JSONArray): List<Computer> = List(array.length()) { i ->
        val c = array.getJSONObject(i)
        val addresses = c.getJSONArray("addresses")
        Computer(c.getString("id"), c.getString("key"), c.getString("name"), List(addresses.length(), addresses::getString),
            c.getInt("port"), if (c.has("lastSync")) c.getLong("lastSync") else null, c.optString("bluetooth").ifBlank { null })
    }

    private fun encrypt(text: String): ByteArray {
        val cipher = Cipher.getInstance(CIPHER).apply { init(Cipher.ENCRYPT_MODE, key()) }
        return cipher.iv + cipher.doFinal(text.toByteArray())
    }

    private fun decrypt(bytes: ByteArray): String {
        val cipher = Cipher.getInstance(CIPHER).apply { init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes, 0, 12)) }
        return String(cipher.doFinal(bytes, 12, bytes.size - 12))
    }

    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build())
            generateKey()
        }
    }

    companion object {
        private const val ALIAS = "omnidot_computers"
        private const val CIPHER = "AES/GCM/NoPadding"

        @Volatile
        private var instance: ComputerStore? = null

        /** Reads a file and Android Keystore the first time: call it off the main thread. */
        fun get(context: Context): ComputerStore = instance ?: synchronized(this) {
            instance ?: ComputerStore(File(context.applicationContext.noBackupFilesDir, "computers")).also { instance = it }
        }
    }
}
