package com.omnidot.sync

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket

/** The goals on this phone, as the client needs them. */
interface SyncedGoals {
    suspend fun state(): SyncState
    /** Combines [other] with the goals here and returns the result. */
    suspend fun merge(other: SyncState): SyncState
}

sealed interface SyncResult {
    /** [computer] has the address that worked and the time. */
    data class Synced(val computer: Computer) : SyncResult
    data object Unreachable : SyncResult
    /** It answered but did not accept this phone: the code expired or it forgot the pairing. */
    data object Refused : SyncResult
    data class UpdateNeeded(val onPhone: Boolean) : SyncResult
    /** The computer ended the pairing. */
    data object Forgotten : SyncResult
}

/** A way to a computer. [close] may be called at any time, from any thread, and ends every waiting call. */
interface Wire {
    fun connect()
    val input: InputStream
    val output: OutputStream
    fun close()
}

private class NetworkWire(private val address: InetSocketAddress) : Wire {
    private val socket = Socket()
    override fun connect() {
        socket.tcpNoDelay = true
        socket.connect(address, 2_500)
        // Longer than the time between two pings.
        socket.soTimeout = 40_000
    }
    override val input: InputStream get() = socket.getInputStream()
    override val output: OutputStream get() = socket.getOutputStream()
    override fun close() = socket.close()
}

class SyncClient(
    private val goals: SyncedGoals,
    private val device: String,
    private val phoneName: String,
    private val search: (Computer) -> InetSocketAddress? = ::searchNetwork,
    private val now: () -> Long = System::currentTimeMillis,
) {
    /** Connects, combines the goals on both sides and disconnects. */
    suspend fun syncOnce(computer: Computer): SyncResult = connected(computer) { link, current -> exchange(link, current) }

    /**
     * Connects and stays connected: sends each of [changes] at once and takes in what the computer sends. Returns when
     * the connection ends; [onSynced] runs after every exchange. Uses the network unless given another [wire], which must
     * notice by itself when the computer is gone.
     */
    suspend fun stay(computer: Computer, changes: Flow<Unit>, wire: Wire? = null, onSynced: (Computer) -> Unit): SyncResult =
        connected(computer, wire) { link, current ->
            coroutineScope {
                // Listening before the first exchange, so a change made during it is sent as well.
                val sender = launch(start = CoroutineStart.UNDISPATCHED) { changes.collect { trySend { link.send(goals.state()) } } }
                val result = exchange(link, current)
                if (result !is SyncResult.Synced) return@coroutineScope result.also { sender.cancel() }
                onSynced(result.computer)
                val pinger = launch { while (wire == null) { delay(PING_MS); trySend { link.send(JSONObject().put("type", "ping")) } } }
                try {
                    while (true) {
                        val message = link.receive()
                        when (message.optString("type")) {
                            "state" -> { take(link, message); onSynced(result.computer.copy(lastSync = now())) }
                            "forget" -> return@coroutineScope SyncResult.Forgotten
                        }
                    }
                    @Suppress("UNREACHABLE_CODE") result
                } catch (_: IOException) {
                    ensureActive()
                    SyncResult.Unreachable
                } finally {
                    sender.cancel()
                    pinger.cancel()
                }
            }
        }

    /** Asks the computer to allow pairing over Bluetooth: false when its Bluetooth is off, null when it was not reached. */
    suspend fun askToPair(computer: Computer): Boolean? {
        var ready: Boolean? = null
        connected(computer) { link, current ->
            link.send(JSONObject().put("type", "bluetooth"))
            while (ready == null) link.receive().let { if (it.optString("type") == "bluetooth") ready = it.optBoolean("ready") }
            SyncResult.Synced(current)
        }
        return ready
    }

    /** Tells the computer that this phone is leaving. Not reaching it is fine. */
    suspend fun forget(computer: Computer) {
        connected(computer) { link, _ -> link.send(JSONObject().put("type", "forget")); SyncResult.Forgotten }
    }

    private suspend fun exchange(link: Link, computer: Computer): SyncResult {
        link.send(goals.state())
        while (true) {
            val message = link.receive()
            when (message.optString("type")) {
                "state" -> {
                    take(link, message)
                    return SyncResult.Synced(computer.copy(lastSync = now()))
                }
                "forget" -> return SyncResult.Forgotten
            }
        }
    }

    /** Merges what the computer sent, and answers only if this phone knew something more. */
    private suspend fun take(link: Link, message: JSONObject) {
        val theirs = message.optJSONObject("state")?.let(SyncCodec::fromJson) ?: throw IOException("Unreadable goals")
        val merged = goals.merge(theirs)
        if (merged != theirs) link.send(merged)
        if (link.confirms) link.send(JSONObject().put("type", "got").put("n", message.optLong("n")))
    }

    /** A failed send closes nothing by itself: the reading side notices the broken connection. */
    private suspend fun trySend(send: suspend () -> Unit) {
        try { send() } catch (_: IOException) { }
    }

    private suspend fun connected(
        computer: Computer,
        wire: Wire? = null,
        use: suspend CoroutineScope.(Link, Computer) -> SyncResult,
    ): SyncResult = withContext(Dispatchers.IO) {
        if (wire != null) return@withContext talk(wire, computer, use) ?: SyncResult.Unreachable
        var refused = false
        // The known addresses first; the network is searched only when none of them answers.
        val known = computer.addresses.asSequence().map { InetSocketAddress(it, computer.port) }
        for (address in known + generateSequence { search(computer) }.take(1)) {
            val host = address.address.hostAddress.orEmpty()
            val current = computer.copy(port = address.port, addresses = listOf(host) + (computer.addresses - host))
            val result = talk(NetworkWire(address), current, use)
            if (result == SyncResult.Refused) refused = true else if (result != null) return@withContext result
        }
        if (refused) SyncResult.Refused else SyncResult.Unreachable
    }

    /** One conversation from greeting to end; null when the connection could not be made or broke. */
    private suspend fun talk(wire: Wire, computer: Computer, use: suspend CoroutineScope.(Link, Computer) -> SyncResult): SyncResult? =
        coroutineScope {
            // Reading blocks, so cancelling must close the connection.
            val closer = launch { try { awaitCancellation() } finally { wire.close() } }
            val limit = launch { delay(GREETING_MS); wire.close() }
            var refused = false
            try {
                wire.connect()
                val link = Link(wire.input, wire.output, computer)
                link.send(JSONObject().put("type", "hello").put("v", VERSION).put("name", phoneName).put("device", device))
                refused = true
                val hello = link.receive()
                refused = false
                limit.cancel()
                val version = hello.optInt("v")
                if (version != VERSION) return@coroutineScope SyncResult.UpdateNeeded(onPhone = version > VERSION)
                link.confirms = hello.optBoolean("confirm")
                use(link, computer.copy(bluetooth = hello.optString("bluetooth").ifBlank { computer.bluetooth }))
            } catch (_: IOException) {
                ensureActive()
                if (refused) SyncResult.Refused else null
            } finally {
                limit.cancel()
                closer.cancel()
                wire.close()
            }
        }

    companion object {
        const val VERSION = 1
        private const val GREETING_MS = 30_000L
        private const val PING_MS = 15_000L
        private val PORTS = 47816..47825

        /** Asks every device on the network; only the computer that holds the key can read and answer the question. */
        fun searchNetwork(computer: Computer): InetSocketAddress? = runCatching {
            DatagramSocket().use { socket ->
                socket.broadcast = true
                socket.soTimeout = 1_000
                val body = Frames.seal(computer.keyBytes(), computer.idBytes(), Frames.TO_COMPUTER, """{"type":"where"}""".toByteArray())
                val everyone = InetAddress.getByName("255.255.255.255")
                PORTS.forEach { port -> socket.send(DatagramPacket(body, body.size, everyone, port)) }
                val answer = DatagramPacket(ByteArray(512), 512)
                socket.receive(answer)
                val text = Frames.open(computer.keyBytes(), Frames.TO_PHONE, answer.data.copyOf(answer.length)) ?: return null
                InetSocketAddress(answer.address, JSONObject(String(text)).getInt("port"))
            }
        }.getOrNull()
    }
}
