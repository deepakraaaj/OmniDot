package com.omnidot.sync

import java.io.DataInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.GeneralSecurityException
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import org.json.JSONException
import org.json.JSONObject

/** Encrypted messages between the phone and a computer: pairing id, nonce, then AES-256-GCM. Mirrors `net.rs`. */
object Frames {
    const val TO_COMPUTER: Byte = 0
    const val TO_PHONE: Byte = 1
    private val random = SecureRandom()

    fun seal(key: ByteArray, id: ByteArray, direction: Byte, text: ByteArray, nonce: ByteArray = newNonce()): ByteArray =
        id + nonce + cipher(Cipher.ENCRYPT_MODE, key, id, direction, nonce).doFinal(text)

    /** Null when the message is damaged, for another direction, or made with another key. */
    fun open(key: ByteArray, direction: Byte, body: ByteArray): ByteArray? {
        if (body.size < 44) return null
        return try {
            cipher(Cipher.DECRYPT_MODE, key, body.copyOf(16), direction, body.copyOfRange(16, 28)).doFinal(body, 28, body.size - 28)
        } catch (_: GeneralSecurityException) {
            null
        }
    }

    private fun newNonce() = ByteArray(12).also(random::nextBytes)

    private fun cipher(mode: Int, key: ByteArray, id: ByteArray, direction: Byte, nonce: ByteArray): Cipher =
        Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(128, nonce))
            updateAAD("ODOT1".toByteArray() + id + direction)
        }
}

/** One open connection to a computer. Calls block; use them on [kotlinx.coroutines.Dispatchers.IO]. */
class Link(input: InputStream, private val output: OutputStream, computer: Computer) {
    private val input = DataInputStream(input.buffered())
    private val id = computer.idBytes()
    private val key = computer.keyBytes()

    /** The computer wants to know which changes have arrived. */
    var confirms = false

    @Synchronized
    fun send(message: JSONObject) {
        val body = Frames.seal(key, id, Frames.TO_COMPUTER, message.toString().toByteArray())
        val length = byteArrayOf((body.size shr 24).toByte(), (body.size shr 16).toByte(), (body.size shr 8).toByte(), body.size.toByte())
        output.write(length + body)
    }

    fun send(state: SyncState) = send(JSONObject().put("type", "state").put("state", SyncCodec.toJson(state)))

    fun receive(): JSONObject {
        val length = input.readInt()
        if (length !in 44..MAX_FRAME) throw IOException("Bad message length")
        val text = Frames.open(key, Frames.TO_PHONE, ByteArray(length).also(input::readFully)) ?: throw IOException("Unreadable message")
        return try {
            JSONObject(String(text))
        } catch (e: JSONException) {
            throw IOException(e)
        }
    }

    private companion object {
        const val MAX_FRAME = 4 shl 20
    }
}
