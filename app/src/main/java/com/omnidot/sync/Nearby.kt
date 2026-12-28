package com.omnidot.sync

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothSocket
import android.companion.AssociationRequest
import android.companion.BluetoothDeviceFilter
import android.companion.CompanionDeviceManager
import android.companion.CompanionDeviceService
import android.content.Context
import android.content.IntentSender
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.annotation.RequiresApi
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.omnidot.goals.GoalRepository
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/** One Bluetooth connection to the OmniDot service on a computer. */
@SuppressLint("MissingPermission")
private class BluetoothWire(private val device: BluetoothDevice) : Wire {
    private lateinit var socket: BluetoothSocket
    private var closed = false

    override fun connect() {
        synchronized(this) {
            if (closed) throw IOException("Closed")
            socket = device.createRfcommSocketToServiceRecord(Nearby.SERVICE)
        }
        socket.connect()
    }

    override val input get() = socket.inputStream
    override val output get() = socket.outputStream

    override fun close() = synchronized(this) {
        closed = true
        if (::socket.isInitialized) runCatching { socket.close() }
        Unit
    }
}

/**
 * Sync over Bluetooth with computers in reach, without any network. It is on for a computer once Android knows it as
 * this app's companion: Android then starts the app when that computer comes near or calls, and one connection stays
 * open for as long as it is near.
 */
@SuppressLint("MissingPermission")
object Nearby {
    /** `bluetooth.rs` offers the same one. */
    val SERVICE: UUID = UUID.fromString("73d82825-186f-472c-8b26-e5efdcc6a102")
    private val retryMs = listOf(1_000L, 2_000L, 5_000L, 15_000L, 30_000L)
    /** Tries for a computer that Android has not reported as near. */
    private const val TRIES = 3

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val jobs = HashMap<String, Job>()
    private val near = ConcurrentHashMap.newKeySet<String>()
    private val online = MutableStateFlow(emptySet<String>())

    /** The ids of the computers connected over Bluetooth now. */
    val connected: StateFlow<Set<String>> = online

    val supported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

    fun adapter(context: Context): BluetoothAdapter? = context.getSystemService(BluetoothManager::class.java)?.adapter

    fun allowed(context: Context) =
        supported && context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED

    fun paired(context: Context, address: String) =
        allowed(context) && adapter(context)?.getRemoteDevice(address)?.bondState == BluetoothDevice.BOND_BONDED

    private fun companions(context: Context): CompanionDeviceManager? = context.getSystemService(CompanionDeviceManager::class.java)

    @Suppress("DEPRECATION")
    fun chosen(context: Context, address: String) =
        supported && companions(context)?.associations.orEmpty().any { it.equals(address, ignoreCase = true) }

    fun isOn(context: Context, computer: Computer) =
        computer.bluetooth != null && chosen(context, computer.bluetooth) && paired(context, computer.bluetooth)

    /** Android's own question whether this app may work with the computer; null when the computer was not found. */
    @Suppress("DEPRECATION")
    suspend fun choose(context: Context, address: String): IntentSender? {
        val found = CompletableDeferred<IntentSender?>()
        val request = AssociationRequest.Builder().setSingleDevice(true)
            .addDeviceFilter(BluetoothDeviceFilter.Builder().setAddress(address).build()).build()
        companions(context)?.associate(request, object : CompanionDeviceManager.Callback() {
            @Deprecated("The newer one calls this")
            override fun onDeviceFound(chooser: IntentSender) { found.complete(chooser) }
            override fun onFailure(error: CharSequence?) { found.complete(null) }
        }, Handler(Looper.getMainLooper()))
        return withTimeoutOrNull(30_000) { found.await() }
    }

    /** Pairs over Bluetooth; the number is compared on both sides. */
    suspend fun pair(context: Context, address: String): Boolean {
        if (adapter(context)?.getRemoteDevice(address)?.createBond() != true) return paired(context, address)
        withTimeoutOrNull(60_000) {
            delay(1_000)
            while (adapter(context)?.getRemoteDevice(address)?.bondState == BluetoothDevice.BOND_BONDING) delay(300)
        }
        return paired(context, address)
    }

    /** Removes this phone's half of a pairing that the computer has dropped. Only possible since Android 16. */
    suspend fun unpair(context: Context, address: String): Boolean {
        if (Build.VERSION.SDK_INT < 36) return false
        val companions = companions(context) ?: return false
        val chosen = companions.myAssociations.firstOrNull { it.deviceMacAddress?.toString().equals(address, ignoreCase = true) } ?: return false
        // By name, because the app is still built against Android 15.
        runCatching { CompanionDeviceManager::class.java.getMethod("removeBond", Int::class.javaPrimitiveType).invoke(companions, chosen.id) }
        withTimeoutOrNull(5_000) { while (paired(context, address)) delay(200) }
        return !paired(context, address)
    }

    @RequiresApi(Build.VERSION_CODES.S)
    @Suppress("DEPRECATION")
    fun turnOn(context: Context, address: String) {
        companions(context)?.startObservingDevicePresence(address)
        val work = PeriodicWorkRequestBuilder<NearbyWorker>(15, TimeUnit.MINUTES).build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(PERIODIC, ExistingPeriodicWorkPolicy.KEEP, work)
        connect(context)
    }

    /** Leaves the Bluetooth pairing itself to the phone's settings. */
    @Suppress("DEPRECATION")
    fun turnOff(context: Context, computer: Computer) {
        val address = computer.bluetooth ?: return
        synchronized(jobs) { jobs.remove(computer.id) }?.cancel()
        if (chosen(context, address)) {
            runCatching { companions(context)?.stopObservingDevicePresence(address) }
            companions(context)?.disassociate(address)
        }
        if (ComputerStore.get(context).computers.value.none { isOn(context, it) }) WorkManager.getInstance(context).cancelUniqueWork(PERIODIC)
    }

    /** Android has seen the computer with this address, or lost it. */
    fun seen(context: Context, address: String, isNear: Boolean) {
        val key = address.uppercase()
        if (!isNear) { near -= key; return }
        near += key
        connect(context)
    }

    /** Connects to every computer in reach that is not connected yet, and stays connected. */
    fun connect(context: Context) {
        val app = context.applicationContext
        if (!allowed(app) || adapter(app)?.isEnabled != true) return
        scope.launch {
            ComputerStore.get(app).computers.value.filter { isOn(app, it) }.forEach { computer ->
                synchronized(jobs) {
                    if (jobs[computer.id]?.isActive != true) jobs[computer.id] = scope.launch { stay(app, computer.id) }
                }
            }
        }
    }

    private suspend fun stay(context: Context, id: String) {
        val store = ComputerStore.get(context)
        val client = syncClient(context)
        var failures = 0
        while (true) {
            val computer = store.computers.value.firstOrNull { it.id == id } ?: return
            val address = computer.bluetooth?.uppercase() ?: return
            val device = adapter(context)?.takeIf { it.isEnabled && isOn(context, computer) }?.getRemoteDevice(address) ?: return
            failures++
            val result = try {
                client.stay(computer, GoalRepository.localChanges, BluetoothWire(device)) { synced ->
                    failures = 0
                    online.update { it + id }
                    store.computers.value.firstOrNull { it.id == id }?.let { store.update(it.copy(lastSync = synced.lastSync)) }
                }
            } catch (_: SecurityException) {
                return // The permission was taken back.
            } finally {
                online.update { it - id }
            }
            when (result) {
                SyncResult.Forgotten -> { store.remove(id); return turnOff(context, computer) }
                SyncResult.Refused, is SyncResult.UpdateNeeded -> return
                else -> if (failures >= TRIES && address !in near) return
            }
            delay(retryMs[minOf(failures, retryMs.lastIndex)])
        }
    }

    private const val NOW = "omnidot_nearby_now"
    private const val PERIODIC = "omnidot_nearby"

    /** After a change made while the app is closed. An open connection sends it by itself. */
    fun enqueueNow(context: Context) {
        if (online.value.isNotEmpty() || ComputerStore.get(context).computers.value.none { isOn(context, it) }) return
        WorkManager.getInstance(context).enqueueUniqueWork(NOW, ExistingWorkPolicy.KEEP, OneTimeWorkRequestBuilder<NearbyWorker>().build())
    }
}

/** Gives [Nearby] time to reach a computer while the app is closed. Not reaching one is normal. */
class NearbyWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        Nearby.connect(applicationContext)
        withTimeoutOrNull(20_000) { Nearby.connected.first { it.isNotEmpty() } }
        return Result.success()
    }
}

/** Android starts this when a chosen computer comes near, and keeps the app alive until it is gone. */
@RequiresApi(Build.VERSION_CODES.S)
class NearbyService : CompanionDeviceService() {
    @Deprecated("The newer one calls this")
    override fun onDeviceAppeared(address: String) = Nearby.seen(this, address, isNear = true)

    @Deprecated("The newer one calls this")
    override fun onDeviceDisappeared(address: String) = Nearby.seen(this, address, isNear = false)
}
