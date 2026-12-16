package app.evlink

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.UUID

/**
 * Connexió Bluetooth LE amb la moto.
 * - Connecta amb autoConnect=true: Android reconnecta sol quan la moto torna a estar a l'abast.
 * - Troba el servei 0xFFF0 i, dins, la característica de notificacions i la d'escriptura.
 * - Cada 6 s demana l'estat (només lectura).
 */
@SuppressLint("MissingPermission")
class BleClient(private val ctx: Context, private val scope: CoroutineScope) {

    companion object {
        val SERVICE_UUID: UUID = UUID.fromString("0000fff0-0000-1000-8000-00805f9b34fb")
        val CCCD_UUID: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
        const val POLL_MS = 3000L
        const val SILENCE_MS = 25000L
    }

    private val handler = Handler(Looper.getMainLooper())
    private var gatt: BluetoothGatt? = null
    private var notifyChar: BluetoothGattCharacteristic? = null
    private var writeChar: BluetoothGattCharacteristic? = null
    private var pollJob: Job? = null
    private var wanted = false
    private var address = ""
    private var vin = ""
    private var lastRxMs = 0L
    private val stream = Protocol.FrameStream()

    fun start(address: String, vin: String) {
        this.address = address
        this.vin = vin
        wanted = true
        open()
    }

    fun stop() {
        wanted = false
        handler.removeCallbacksAndMessages(null)
        pollJob?.cancel()
        gatt?.let {
            try { it.disconnect() } catch (_: Exception) {}
            try { it.close() } catch (_: Exception) {}
        }
        gatt = null
        BikeRepo.update { it.copy(link = Link.OFF, message = "Desconnectat") }
    }

    private fun open() {
        if (!wanted) return
        val adapter = (ctx.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager).adapter
        if (adapter == null || !adapter.isEnabled) {
            BikeRepo.update { it.copy(link = Link.OFF, message = "Bluetooth apagat") }
            handler.postDelayed({ open() }, 5000)
            return
        }
        try {
            gatt?.close()
            val dev = adapter.getRemoteDevice(address)
            BikeRepo.update { it.copy(link = Link.WAITING, message = "Esperant la moto…") }
            BikeRepo.log("Connectant (automàtic) a $address")
            gatt = dev.connectGatt(ctx, true, callback, BluetoothDevice.TRANSPORT_LE)
        } catch (e: Exception) {
            BikeRepo.log("Error en connectar: ${e.message}")
            handler.postDelayed({ open() }, 5000)
        }
    }

    private val callback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            if (newState == BluetoothProfile.STATE_CONNECTED) {
                BikeRepo.update { it.copy(link = Link.CONNECTING, message = "Connectant…") }
                BikeRepo.log("Enllaç establert")
                handler.postDelayed({ if (wanted) g.discoverServices() }, 600)
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                pollJob?.cancel()
                notifyChar = null
                writeChar = null
                BikeRepo.log("Enllaç perdut (estat $status)")
                try { g.close() } catch (_: Exception) {}
                if (g === gatt) gatt = null
                if (wanted) {
                    BikeRepo.update { it.copy(link = Link.WAITING, message = "Esperant la moto…") }
                    handler.postDelayed({ open() }, 1500)
                }
            }
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            val svc = g.getService(SERVICE_UUID)
            if (svc == null) {
                BikeRepo.log("No hi ha el servei 0xFFF0 (és la moto correcta?)")
                BikeRepo.update { it.copy(message = "Dispositiu no compatible") }
                return
            }
            notifyChar = svc.characteristics.firstOrNull {
                it.properties and (BluetoothGattCharacteristic.PROPERTY_NOTIFY or BluetoothGattCharacteristic.PROPERTY_INDICATE) != 0
            }
            writeChar = svc.characteristics.firstOrNull {
                it.properties and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE != 0
            } ?: svc.characteristics.firstOrNull {
                it.properties and BluetoothGattCharacteristic.PROPERTY_WRITE != 0
            }
            BikeRepo.log("Servei trobat: notif=${notifyChar?.uuid?.toString()?.substring(4, 8)} escriptura=${writeChar?.uuid?.toString()?.substring(4, 8)}")
            if (notifyChar == null || writeChar == null) {
                BikeRepo.update { it.copy(message = "Característiques no trobades") }
                return
            }
            g.requestMtu(247)
        }

        override fun onMtuChanged(g: BluetoothGatt, mtu: Int, status: Int) {
            BikeRepo.log("MTU $mtu")
            enableNotifications(g)
        }

        override fun onDescriptorWrite(g: BluetoothGatt, d: BluetoothGattDescriptor, status: Int) {
            if (d.uuid == CCCD_UUID) {
                BikeRepo.log("Notificacions actives")
                lastRxMs = System.currentTimeMillis()
                BikeRepo.update { it.copy(link = Link.CONNECTED, message = "Connectada") }
                startPolling()
            }
        }

        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray) {
            onData(value)
        }

        @Deprecated("Deprecated in Java")
        @Suppress("OVERRIDE_DEPRECATION")
        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic) {
            @Suppress("DEPRECATION")
            val v = c.value ?: return
            onData(v)
        }
    }

    private fun enableNotifications(g: BluetoothGatt) {
        val c = notifyChar ?: return
        g.setCharacteristicNotification(c, true)
        val d = c.getDescriptor(CCCD_UUID) ?: return
        val enable = if (c.properties and BluetoothGattCharacteristic.PROPERTY_NOTIFY != 0)
            BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE else BluetoothGattDescriptor.ENABLE_INDICATION_VALUE
        if (Build.VERSION.SDK_INT >= 33) {
            g.writeDescriptor(d, enable)
        } else {
            @Suppress("DEPRECATION")
            d.value = enable
            @Suppress("DEPRECATION")
            g.writeDescriptor(d)
        }
    }

    private fun startPolling() {
        pollJob?.cancel()
        pollJob = scope.launch {
            while (isActive) {
                writePoll()
                delay(POLL_MS)
                val silent = System.currentTimeMillis() - lastRxMs
                if (silent > SILENCE_MS) {
                    BikeRepo.update { it.copy(link = Link.NO_SIGNAL, message = "Sense resposta de la moto") }
                } else {
                    BikeRepo.update { s -> if (s.link == Link.NO_SIGNAL) s.copy(link = Link.CONNECTED, message = "Connectada") else s }
                }
            }
        }
    }

    private fun writePoll() {
        val g = gatt ?: return
        val c = writeChar ?: return
        val frame = Protocol.buildFrame(vin, Protocol.CMD_POLL)
        val type = if (c.properties and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE != 0)
            BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE else BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
        if (Build.VERSION.SDK_INT >= 33) {
            g.writeCharacteristic(c, frame, type)
        } else {
            @Suppress("DEPRECATION")
            c.writeType = type
            @Suppress("DEPRECATION")
            c.value = frame
            @Suppress("DEPRECATION")
            g.writeCharacteristic(c)
        }
    }

    /** Última trama de cada tipus, per detectar canvis entre trames consecutives. */
    private val prevByKey = HashMap<String, ByteArray>()

    /** Bytes de la trama d'estat que són temperatures o soroll analògic (28-29): no els marquem. */
    private val noisyStatus = setOf(10, 11, 15, 16, 17, 18, 28, 29)

    private fun hh(b: Byte) = String.format("%02x", b.toInt() and 0xff)

    /** Detecta canvis de byte en qualsevol tipus de trama (menys la suma de control final). */
    private fun diffFrame(key: String, raw: ByteArray, isStatus: Boolean) {
        val prev = prevByKey.put(key, raw.copyOf())
        val t = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.getDefault()).format(java.util.Date())
        if (prev == null) {
            // Primer cop que veiem aquest tipus de trama: ho anotem (pot ser la de velocitat/potència)
            if (!isStatus) BikeRepo.addChanges(listOf("$t NOU tipus $key"))
            return
        }
        if (prev.size != raw.size) return
        val tag = if (isStatus) "" else "[${key.substringBefore(" len")}] "
        val out = mutableListOf<String>()
        for (i in 0 until raw.size - 1) {
            if (isStatus && i in noisyStatus) continue
            if (prev[i] != raw[i]) out.add("$t $tag" + "b$i ${hh(prev[i])}→${hh(raw[i])}")
        }
        BikeRepo.addChanges(out)
    }

    private fun onData(value: ByteArray) {
        lastRxMs = System.currentTimeMillis()
        for (f in stream.feed(value)) {
            val t = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.getDefault()).format(java.util.Date())
            val hex = maskVin(Protocol.toHex(f.raw))
            val key = "v${f.version} cmd ${String.format("%02x", f.cmd)} len ${f.raw.size}"
            val isStatus = f.cmd == Protocol.CMD_STATUS && f.version == 2
            // Els "batecs" (v1 cmd 51) arriben 2-3 cops per segon: no els desem a la cua perquè no la saturin
            if (!(f.version == 1 && f.cmd == 0x51)) BikeRepo.rxAdd("$t $key $hex")
            BikeRepo.update { it.copy(frames = it.frames + (key to "$t $hex"), rxCount = it.rxCount + 1) }
            diffFrame(key, f.raw, isStatus)
            if (isStatus) {
                val st = Protocol.decodeStatus(f) ?: continue
                BikeRepo.update {
                    it.copy(
                        soc = st.socPercent, odoKm = st.odoKm, temps = st.temps, unknown = st.unknown,
                        rangeTenths = st.unknown["b33-34"],
                        lastStatusMs = System.currentTimeMillis(),
                        lastFrameHex = Protocol.toHex(st.raw, 48),
                    )
                }
            }
        }
    }

    /** Substitueix el VIN (en hexadecimal) per "xx" perquè el registre es pugui compartir. */
    private fun maskVin(hex: String): String {
        if (vin.isEmpty()) return hex
        val h = Protocol.toHex(vin.toByteArray(Charsets.US_ASCII))
        return hex.replace(h, "xx ".repeat(vin.length).trim())
    }
}
