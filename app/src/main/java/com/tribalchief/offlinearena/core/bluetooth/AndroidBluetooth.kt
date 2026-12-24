package com.tribalchief.offlinearena.core.bluetooth

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothServerSocket
import android.bluetooth.BluetoothSocket
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.location.LocationManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import androidx.core.location.LocationManagerCompat
import com.tribalchief.offlinearena.core.net.MAX_LINE
import com.tribalchief.offlinearena.core.net.Wire
import com.tribalchief.offlinearena.core.ui.BluetoothGateway
import com.tribalchief.offlinearena.core.ui.BluetoothStatus
import com.tribalchief.offlinearena.core.ui.NearbyDevice
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.UUID
import kotlin.concurrent.thread

/** Service id of the game; both phones have to use the same one. */
private val SERVICE: UUID = UUID.fromString("7b1f6c52-93d4-4a0e-8f57-2c5de1a7c0a5")
private const val CONNECT_TIMEOUT_MS = 20_000L

/** Line-based pipe over one RFCOMM socket. */
private class RfcommWire(private val socket: BluetoothSocket, override val peer: String) : Wire {
    private val input = BufferedInputStream(socket.inputStream, 8 * 1024)
    private val output = socket.outputStream

    override suspend fun readLine(): String? = withContext(Dispatchers.IO) {
        val line = ByteArrayOutputStream(512)
        try {
            while (true) {
                val b = input.read()
                if (b < 0) return@withContext null
                if (b == '\n'.code) return@withContext line.toString("UTF-8")
                if (line.size() >= MAX_LINE) { close(); return@withContext null }
                line.write(b)
            }
            @Suppress("UNREACHABLE_CODE") null
        } catch (e: IOException) { null }
    }

    override suspend fun writeLine(line: String): Boolean = withContext(Dispatchers.IO) {
        try { output.write((line + "\n").toByteArray()); output.flush(); true } catch (e: IOException) { false }
    }

    override fun close() { try { socket.close() } catch (_: IOException) { } }
}

/**
 * Android side of the lobby: permissions, discovery, and classic Bluetooth RFCOMM sockets. Every
 * call that needs a permission is guarded, so a denied permission changes [status] and never
 * crashes the app.
 */
@SuppressLint("MissingPermission")
class AndroidBluetooth(private val context: Context, private val scope: CoroutineScope) : BluetoothGateway {
    private val adapter: BluetoothAdapter? = (context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter
    override val status = MutableStateFlow(BluetoothStatus.NEEDS_PERMISSION)
    override val devices = MutableStateFlow<List<NearbyDevice>>(emptyList())
    override val scanning = MutableStateFlow(false)

    private var activity: ComponentActivity? = null
    private var permissionLauncher: ActivityResultLauncher<Array<String>>? = null
    private var enableLauncher: ActivityResultLauncher<Intent>? = null
    private var visibleLauncher: ActivityResultLauncher<Intent>? = null
    private var blocked = false
    private var locationNeeded = false
    private val found = LinkedHashMap<String, NearbyDevice>()
    @Volatile private var server: BluetoothServerSocket? = null

    private val permissions: Array<String> =
        if (Build.VERSION.SDK_INT >= 31) arrayOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_ADVERTISE)
        else arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)

    private fun granted(): Boolean {
        fun has(p: String) = ContextCompat.checkSelfPermission(context, p) == PackageManager.PERMISSION_GRANTED
        return if (Build.VERSION.SDK_INT >= 31) permissions.all(::has) else has(Manifest.permission.ACCESS_FINE_LOCATION)
    }

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            when (i.action) {
                BluetoothDevice.ACTION_FOUND, BluetoothDevice.ACTION_NAME_CHANGED -> IntentCompat.getParcelableExtra(i, BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)?.let(::addFound)
                BluetoothAdapter.ACTION_DISCOVERY_STARTED -> scanning.value = true
                BluetoothAdapter.ACTION_DISCOVERY_FINISHED -> scanning.value = false
                BluetoothAdapter.ACTION_STATE_CHANGED, BluetoothDevice.ACTION_BOND_STATE_CHANGED -> refresh()
            }
        }
    }

    init {
        val filter = IntentFilter().apply {
            addAction(BluetoothDevice.ACTION_FOUND); addAction(BluetoothDevice.ACTION_NAME_CHANGED); addAction(BluetoothDevice.ACTION_BOND_STATE_CHANGED)
            addAction(BluetoothAdapter.ACTION_DISCOVERY_STARTED); addAction(BluetoothAdapter.ACTION_DISCOVERY_FINISHED); addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
        }
        // These broadcasts come from the Bluetooth system app, which counts as another app.
        ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_EXPORTED)
    }

    /** Has to be called from onCreate. */
    fun attach(a: ComponentActivity) {
        activity = a
        permissionLauncher = a.registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
            // No rationale after a refusal means that Android will not ask again.
            blocked = result.isNotEmpty() && !granted() && permissions.none { a.shouldShowRequestPermissionRationale(it) }
            refresh()
        }
        enableLauncher = a.registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { refresh() }
        visibleLauncher = a.registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { refresh() }
        refresh()
    }

    fun detach(a: ComponentActivity) { if (activity === a) { activity = null; permissionLauncher = null; enableLauncher = null; visibleLauncher = null } }

    private fun locationOn() = (context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager)?.let(LocationManagerCompat::isLocationEnabled) ?: true

    override fun refresh() {
        if (granted()) blocked = false
        if (locationNeeded && locationOn()) locationNeeded = false
        status.value = when {
            adapter == null -> BluetoothStatus.UNAVAILABLE
            !granted() -> if (blocked) BluetoothStatus.PERMISSION_BLOCKED else BluetoothStatus.NEEDS_PERMISSION
            !adapter.isEnabled -> BluetoothStatus.OFF
            locationNeeded -> BluetoothStatus.NEEDS_LOCATION
            else -> BluetoothStatus.READY
        }
        if (status.value == BluetoothStatus.READY) publish() else { scanning.value = false; if (status.value != BluetoothStatus.NEEDS_LOCATION) found.clear() }
    }

    override fun resolveStatus() {
        val a = activity ?: return
        try {
            when (status.value) {
                BluetoothStatus.NEEDS_PERMISSION -> permissionLauncher?.launch(permissions)
                BluetoothStatus.PERMISSION_BLOCKED -> a.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
                BluetoothStatus.OFF -> enableLauncher?.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
                BluetoothStatus.NEEDS_LOCATION -> a.startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
                else -> refresh()
            }
        } catch (e: android.content.ActivityNotFoundException) { refresh() } catch (e: SecurityException) { refresh() }
    }

    private fun nameOf(d: BluetoothDevice): String? = try { d.name } catch (e: SecurityException) { null }

    private fun addFound(d: BluetoothDevice) {
        val name = nameOf(d) ?: return // unnamed gadgets are of no use in the list
        found[d.address] = NearbyDevice(name, d.address, false)
        publish()
    }

    private fun publish() {
        val paired = try { adapter?.bondedDevices.orEmpty().map { NearbyDevice(nameOf(it) ?: it.address, it.address, true) } } catch (e: SecurityException) { emptyList() }
        devices.value = paired.sortedBy { it.name.lowercase() } + found.values.filter { f -> paired.none { it.address == f.address } }
    }

    override fun startScan() {
        refresh()
        if (status.value != BluetoothStatus.READY) return
        if (Build.VERSION.SDK_INT in 23..30 && !locationOn()) { locationNeeded = true; refresh(); return }
        found.clear(); publish()
        try { adapter?.cancelDiscovery(); if (adapter?.startDiscovery() == true) scanning.value = true } catch (e: SecurityException) { refresh() }
    }

    override fun stopScan() {
        scanning.value = false
        try { if (granted()) adapter?.cancelDiscovery() } catch (_: SecurityException) { }
    }

    override fun makeDiscoverable() {
        try { visibleLauncher?.launch(Intent(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE).putExtra(BluetoothAdapter.EXTRA_DISCOVERABLE_DURATION, 180)) }
        catch (e: android.content.ActivityNotFoundException) { refresh() } catch (e: SecurityException) { refresh() }
    }

    override fun startHosting(onWire: (Wire) -> Unit, onError: (String) -> Unit) {
        stopHosting(); stopScan()
        val socket = try { adapter?.listenUsingRfcommWithServiceRecord("Offline Arena", SERVICE) } catch (e: IOException) { null } catch (e: SecurityException) { null }
        if (socket == null) { onError("Bluetooth could not open the lobby. Turn Bluetooth off and on, then try again."); refresh(); return }
        server = socket
        // The server stays open during the match so that a dropped player can come back.
        thread(name = "arena-accept", isDaemon = true) {
            while (server === socket) {
                val s = try { socket.accept() } catch (e: IOException) { break }
                try { onWire(RfcommWire(s, nameOf(s.remoteDevice) ?: "Player")) } catch (e: IOException) { runCatching { s.close() } }
            }
            if (server === socket) { server = null; runCatching { socket.close() } }
        }
    }

    override fun stopHosting() { val s = server; server = null; try { s?.close() } catch (_: IOException) { } }

    override suspend fun connect(address: String): Wire? {
        stopScan() // discovery slows a connection attempt down or makes it fail
        val device = try { adapter?.getRemoteDevice(address) } catch (e: IllegalArgumentException) { null } ?: return null
        val socket = try { device.createRfcommSocketToServiceRecord(SERVICE) } catch (e: IOException) { return null } catch (e: SecurityException) { refresh(); return null }
        var done = false
        try {
            val attempt = scope.async(Dispatchers.IO) { try { socket.connect(); true } catch (e: IOException) { false } catch (e: SecurityException) { false } }
            // Closing the socket is the only way to end a blocked connect().
            val ok = withTimeoutOrNull(CONNECT_TIMEOUT_MS) { attempt.await() } ?: false
            if (!ok) return null
            done = true
            return RfcommWire(socket, nameOf(device) ?: "Host")
        } catch (e: IOException) { return null } finally {
            if (!done) withContext(NonCancellable + Dispatchers.IO) { try { socket.close() } catch (_: IOException) { } }
        }
    }
}
