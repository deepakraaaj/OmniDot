package com.omnidot.sync

import java.net.URI
import java.net.URLDecoder
import java.util.Base64

/** A paired computer. [id] and [key] are base64url; the key was made for this pairing only. */
data class Computer(
    val id: String,
    val key: String,
    val name: String,
    /** The one that worked last comes first. */
    val addresses: List<String>,
    val port: Int,
    val lastSync: Long? = null,
    /** Its Bluetooth address, when it has one. */
    val bluetooth: String? = null,
) {
    fun idBytes(): ByteArray = Base64.getUrlDecoder().decode(id)
    fun keyBytes(): ByteArray = Base64.getUrlDecoder().decode(key)
}

object PairCode {
    /** Reads the text of a computer's QR code; null when it is anything else. */
    fun parse(text: String): Computer? = runCatching {
        val uri = URI(text.trim())
        require(uri.scheme == "omnidot-pair" && uri.host == "v1")
        val values = uri.rawQuery.split('&').associate { it.substringBefore('=') to URLDecoder.decode(it.substringAfter('='), "UTF-8") }
        val computer = Computer(
            id = values.getValue("id"),
            key = values.getValue("k"),
            name = values.getValue("n").take(60).ifBlank { "Computer" },
            addresses = values.getValue("a").split(',').filter { it.isNotBlank() },
            port = values.getValue("p").toInt(),
        )
        require(computer.idBytes().size == 16 && computer.keyBytes().size == 32 && computer.port in 1..65535)
        require(computer.addresses.all { ip -> ip.split('.').let { p -> p.size == 4 && p.all { it.toInt() in 0..255 } } })
        computer
    }.getOrNull()
}
