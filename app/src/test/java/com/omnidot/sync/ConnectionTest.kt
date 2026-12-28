package com.omnidot.sync

import com.omnidot.goals.Goal
import com.omnidot.goals.GoalTier
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.time.LocalDate
import java.util.Base64

class ConnectionTest {
    private fun hex(s: String) = s.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
    private fun goal(id: String) = Goal(id, id, "x", GoalTier.SMALL, LocalDate.of(2026, 10, 1), null, emptySet())
    private fun stateOf(vararg ids: String) = SyncState(ids.map(::goal))

    @Test
    fun `every shared frame matches`() {
        val files = File("../fixtures/frames").listFiles().orEmpty()
        assertTrue(files.isNotEmpty())
        files.forEach { file ->
            val json = JSONObject(file.readText())
            fun bytes(name: String) = hex(json.getString(name))
            val direction = json.getInt("direction").toByte()
            val text = if (json.isNull("text")) null else json.getString("text")
            assertEquals(file.name, text, Frames.open(bytes("key"), direction, bytes("body"))?.let(::String))
            if (text != null) assertArrayEquals(file.name, bytes("body"), Frames.seal(bytes("key"), bytes("id"), direction, text.toByteArray(), bytes("nonce")))
        }
    }

    @Test
    fun `pairing text is read and anything else refused`() {
        // The same text as in the desktop app's `pairing_text` test.
        val text = "omnidot-pair://v1?id=AQEBAQEBAQEBAQEBAQEBAQ&k=AgICAgICAgICAgICAgICAgICAgICAgICAgICAgICAgI" +
            "&n=B%C3%BCro%20%26%20K%C3%BCche%2B1&p=47816&a=192.168.1.5,10.0.0.2"
        val computer = requireNotNull(PairCode.parse(" $text\n"))
        assertEquals("Büro & Küche+1", computer.name)
        assertEquals(listOf("192.168.1.5", "10.0.0.2"), computer.addresses)
        assertEquals(47816, computer.port)
        assertArrayEquals(ByteArray(16) { 1 }, computer.idBytes())
        assertArrayEquals(ByteArray(32) { 2 }, computer.keyBytes())
        listOf("", "https://example.com", text.replace("v1", "v2"), text.replace("AgIC", ""), text.replace("192.168.1.5", "evil.example"))
            .forEach { assertNull(it, PairCode.parse(it)) }
    }

    @Test
    fun `pairing again replaces a computer, but not another one with its name`() {
        val old = computer.copy(name = "ubuntu", bluetooth = "0A:1B:2C:3D:4E:5F")
        val again = old.copy(id = "again")
        assertEquals(listOf(again), listOf(old).adding(again))
        val other = again.copy(bluetooth = "0A:1B:2C:3D:4E:60")
        assertEquals(listOf(old, other), listOf(old).adding(other))
    }

    /** Goals held in memory. */
    private class Memory(var current: SyncState) : SyncedGoals {
        override suspend fun state() = current
        override suspend fun merge(other: SyncState) = SyncMerge.merge(current, other).also { current = it }
    }

    /** A stand-in for the desktop app's end of one connection. */
    private inner class Peer(socket: Socket, private val computer: Computer) {
        private val input = DataInputStream(socket.getInputStream())
        private val output = DataOutputStream(socket.getOutputStream())
        fun receive(): JSONObject = JSONObject(String(Frames.open(computer.keyBytes(), Frames.TO_COMPUTER, ByteArray(input.readInt()).also(input::readFully))!!))
        fun send(message: JSONObject) {
            val body = Frames.seal(computer.keyBytes(), computer.idBytes(), Frames.TO_PHONE, message.toString().toByteArray())
            output.writeInt(body.size); output.write(body)
        }
        fun send(state: SyncState) = send(JSONObject().put("type", "state").put("state", SyncCodec.toJson(state)))
        fun hello(version: Int = 1, more: JSONObject.() -> Unit = {}): JSONObject =
            receive().also { send(JSONObject().put("type", "hello").put("v", version).apply(more)) }
        fun state(): SyncState = SyncCodec.fromJson(receive().getJSONObject("state"))!!
    }

    private val server = ServerSocket(0, 5, InetAddress.getByName("127.0.0.1"))
    private val base64 = Base64.getUrlEncoder().withoutPadding()
    private val computer = Computer(base64.encodeToString(ByteArray(16) { 1 }), base64.encodeToString(ByteArray(32) { 2 }), "PC", listOf("127.0.0.1"), server.localPort)

    @After
    fun close() = server.close()

    private fun client(goals: SyncedGoals, search: (Computer) -> InetSocketAddress? = { null }) =
        SyncClient(goals, "device", "Pixel", search, now = { 99 })

    private fun test(block: suspend kotlinx.coroutines.CoroutineScope.() -> Unit) = runBlocking { withTimeout(15_000) { block() } }

    @Test
    fun `one sync combines both sides and answers with what the computer lacked`() = test {
        val memory = Memory(stateOf("phone"))
        val result = async(Dispatchers.IO) { client(memory).syncOnce(computer) }
        val peer = Peer(server.accept(), computer)
        assertEquals("device", peer.hello().getString("device"))
        assertEquals(stateOf("phone"), peer.state())
        peer.send(stateOf("computer"))
        assertEquals(stateOf("phone", "computer"), peer.state())
        assertEquals(SyncResult.Synced(computer.copy(lastSync = 99)), result.await())
        assertEquals(stateOf("phone", "computer"), memory.current)
    }

    @Test
    fun `an old address is replaced by the one found by searching`() = test {
        val moved = computer.copy(addresses = listOf("127.0.0.9"), port = server.localPort)
        val result = async(Dispatchers.IO) { client(Memory(stateOf())) { InetSocketAddress("127.0.0.1", server.localPort) }.syncOnce(moved) }
        val peer = Peer(server.accept(), computer)
        peer.hello(); peer.state(); peer.send(stateOf())
        assertEquals(listOf("127.0.0.1", "127.0.0.9"), (result.await() as SyncResult.Synced).computer.addresses)
    }

    @Test
    fun `refused, unreachable and version differences are told apart`() = test {
        val refused = async(Dispatchers.IO) { client(Memory(stateOf())).syncOnce(computer) }
        server.accept().also { DataInputStream(it.getInputStream()).readInt() }.close()
        assertEquals(SyncResult.Refused, refused.await())
        val newer = async(Dispatchers.IO) { client(Memory(stateOf())).syncOnce(computer) }
        Peer(server.accept(), computer).hello(version = 2)
        assertEquals(SyncResult.UpdateNeeded(onPhone = true), newer.await())
        server.close()
        assertEquals(SyncResult.Unreachable, client(Memory(stateOf())).syncOnce(computer))
    }

    @Test
    fun `staying connected sends changes, takes changes, does not echo, and hears forget`() = test {
        val memory = Memory(stateOf("a"))
        val changes = MutableSharedFlow<Unit>()
        val syncs = java.util.concurrent.atomic.AtomicInteger()
        val result = async(Dispatchers.IO) { client(memory).stay(computer, changes) { syncs.incrementAndGet() } }
        val peer = Peer(server.accept(), computer)
        peer.hello(); peer.send(peer.state())
        // A change made before the first exchange ends would rightly be sent twice.
        while (syncs.get() < 1) kotlinx.coroutines.delay(5)
        memory.current = stateOf("a", "b")
        changes.emit(Unit)
        assertEquals(stateOf("a", "b"), peer.state())
        peer.send(stateOf("a", "b", "c"))
        // Nothing came back for "c": the next message is this change.
        while (memory.current.goals.size < 3) kotlinx.coroutines.delay(5)
        memory.current = stateOf("a", "b", "c", "d")
        changes.emit(Unit)
        assertEquals(stateOf("a", "b", "c", "d"), peer.state())
        peer.send(JSONObject().put("type", "forget"))
        assertEquals(SyncResult.Forgotten, result.await())
        assertEquals(2, syncs.get())
    }

    /** Any connection that is not the network, as Bluetooth is. */
    private inner class OtherWire : Wire {
        private val socket = Socket()
        override fun connect() = socket.connect(InetSocketAddress("127.0.0.1", server.localPort))
        override val input get() = socket.getInputStream()
        override val output get() = socket.getOutputStream()
        override fun close() = socket.close()
    }

    @Test
    fun `another wire works the same, confirms what arrived and learns the Bluetooth address`() = test {
        val memory = Memory(stateOf("phone"))
        val seen = MutableSharedFlow<Computer>(replay = 1)
        val away = computer.copy(addresses = emptyList(), port = 1)
        val job = launch(Dispatchers.IO) { client(memory).stay(away, MutableSharedFlow(), OtherWire()) { seen.tryEmit(it) } }
        val peer = Peer(server.accept(), computer)
        peer.hello { put("confirm", true).put("bluetooth", "0A:1B:2C:3D:4E:5F") }
        assertEquals(stateOf("phone"), peer.state())
        peer.send(JSONObject().put("type", "state").put("state", SyncCodec.toJson(stateOf("computer"))).put("n", 7))
        assertEquals(stateOf("phone", "computer"), peer.state())
        peer.receive().let { assertEquals("got" to 7L, it.getString("type") to it.getLong("n")) }
        assertEquals("0A:1B:2C:3D:4E:5F", seen.first().bluetooth)
        withTimeout(2_000) { job.cancelAndJoin() }
        server.close()
        assertEquals(SyncResult.Unreachable, client(memory).stay(away, MutableSharedFlow(), OtherWire()) {})
    }

    @Test
    fun `asking to pair over Bluetooth`() = test {
        for (ready in listOf(true, false)) {
            val answer = async(Dispatchers.IO) { client(Memory(stateOf())).askToPair(computer) }
            val peer = Peer(server.accept(), computer)
            peer.hello()
            assertEquals("bluetooth", peer.receive().getString("type"))
            peer.send(JSONObject().put("type", "bluetooth").put("ready", ready))
            assertEquals(ready, answer.await())
        }
        server.close()
        assertNull(client(Memory(stateOf())).askToPair(computer))
    }

    @Test
    fun `closing the app ends the connection at once`() = test {
        val job = launch(Dispatchers.IO) { client(Memory(stateOf("a"))).stay(computer, MutableSharedFlow()) {} }
        val socket = server.accept()
        val peer = Peer(socket, computer)
        peer.hello(); peer.send(peer.state())
        withTimeout(2_000) { job.cancelAndJoin() }
        assertEquals(-1, socket.getInputStream().read())
    }
}
