package app.evlink

/**
 * Protocol de trames de la moto (descodificat a partir de captures Bluetooth LE pròpies).
 *
 * Trama:  "SZHY" | versió(1) | longitud total(4, LE) | ordre(1) | cos... | checksum(1)
 * El checksum és la suma de tots els bytes anteriors, mòdul 256.
 * Les trames que envia el mòbil porten el VIN (17 caràcters ASCII) just després de l'ordre.
 *
 * Aquesta versió només LLEGEIX: no s'envia cap ordre que canviï l'estat de la moto.
 */
object Protocol {
    private val MAGIC = byteArrayOf(0x53, 0x5a, 0x48, 0x59) // "SZHY"

    const val CMD_STATUS = 0x01      // resposta amb les dades del tauler (versió 2, 139 bytes)
    const val CMD_POLL = 0x46        // petició d'estat (només VIN + 01 02)
    const val CMD_HEARTBEAT = 0x51   // senyal de vida de la moto

    const val MAX_FRAME = 512

    /** Construeix una trama d'enviament (com la petició d'estat). */
    fun buildFrame(vin: String, cmd: Int, payload: ByteArray = byteArrayOf(0x01, 0x02)): ByteArray {
        val vinBytes = vin.toByteArray(Charsets.US_ASCII)
        val total = 4 + 1 + 4 + 1 + vinBytes.size + payload.size + 1
        val out = ByteArray(total)
        var i = 0
        for (b in MAGIC) out[i++] = b
        out[i++] = 0x01
        out[i++] = (total and 0xff).toByte()
        out[i++] = ((total shr 8) and 0xff).toByte()
        out[i++] = ((total shr 16) and 0xff).toByte()
        out[i++] = ((total shr 24) and 0xff).toByte()
        out[i++] = cmd.toByte()
        for (b in vinBytes) out[i++] = b
        for (b in payload) out[i++] = b
        out[i] = checksum(out, total - 1)
        return out
    }

    fun checksum(data: ByteArray, length: Int): Byte {
        var s = 0
        for (k in 0 until length) s += data[k].toInt() and 0xff
        return (s and 0xff).toByte()
    }

    class Frame(val version: Int, val cmd: Int, val raw: ByteArray)

    /** Acumula bytes de les notificacions i en treu trames completes i vàlides. */
    class FrameStream {
        private var buf = ByteArray(0)

        fun feed(chunk: ByteArray): List<Frame> {
            buf += chunk
            val frames = ArrayList<Frame>()
            while (true) {
                val start = indexOfMagic(buf)
                if (start < 0) {
                    // conserva només el que podria ser el principi d'una signatura
                    buf = if (buf.size > 3) buf.copyOfRange(buf.size - 3, buf.size) else buf
                    break
                }
                if (start > 0) buf = buf.copyOfRange(start, buf.size)
                if (buf.size < 10) break
                val len = (buf[5].toInt() and 0xff) or
                    ((buf[6].toInt() and 0xff) shl 8) or
                    ((buf[7].toInt() and 0xff) shl 16) or
                    ((buf[8].toInt() and 0xff) shl 24)
                if (len < 11 || len > MAX_FRAME) {
                    buf = buf.copyOfRange(1, buf.size)
                    continue
                }
                if (buf.size < len) break
                val raw = buf.copyOfRange(0, len)
                buf = buf.copyOfRange(len, buf.size)
                if (checksum(raw, len - 1) == raw[len - 1]) {
                    frames.add(Frame(raw[4].toInt() and 0xff, raw[9].toInt() and 0xff, raw))
                }
            }
            return frames
        }

        private fun indexOfMagic(b: ByteArray): Int {
            var i = 0
            while (i + 4 <= b.size) {
                if (b[i] == MAGIC[0] && b[i + 1] == MAGIC[1] && b[i + 2] == MAGIC[2] && b[i + 3] == MAGIC[3]) return i
                i++
            }
            return -1
        }
    }

    /**
     * Dades del paquet d'estat (ordre 0x01, versió 2).
     * Confirmats amb la TFT: bateria (%) i km totals.
     * Provisionals: les sis temperatures (valor - 40), encara per validar.
     */
    class Status(
        val socPercent: Int,
        val odoKm: Double,
        val temps: List<Int?>,
        val unknown: Map<String, Int>,
        val raw: ByteArray,
    )

    fun decodeStatus(frame: Frame): Status? {
        val f = frame.raw
        if (frame.version != 2 || frame.cmd != CMD_STATUS || f.size < 36) return null
        fun u8(i: Int) = f[i].toInt() and 0xff
        fun u16(i: Int) = u8(i) or (u8(i + 1) shl 8)

        val soc = u8(24)
        if (soc > 100) return null
        val odo = u16(30) / 10.0
        val tempIdx = intArrayOf(10, 11, 15, 16, 17, 18)
        val temps = tempIdx.map { idx ->
            val v = u8(idx)
            if (v in 0x20..0x90) v - 40 else null
        }
        // Camps encara sense identificar (nom = posició dins la trama)
        val unknown = linkedMapOf(
            "b20-21" to u16(20),
            "b22-23" to u16(22),
            "b25" to u8(25),
            "b28-29" to u16(28),
            "b33-34" to u16(33),
            "b35" to u8(35),
        )
        return Status(soc, odo, temps, unknown, f)
    }

    /**
     * Autonomia que calcula la moto (km), en dècimes de km als bytes 33-34. Confirmat amb la TFT:
     * 785 -> 78 km, 1211 -> 121 km, 1554 -> 155 km. Depèn del mode (SPORT/NORMAL/ECO).
     */
    fun rangeKm(tenths: Int?): Double? = tenths?.let { it / 10.0 }

    /**
     * Mode deduït (PROVISIONAL) de l'autonomia per cada % de bateria: ~0,91 km/% SPORT,
     * ~1,41 NORMAL, ~1,81 ECO (mesurat al 86 %). Amb la P posada la moto dona el valor de SPORT.
     */
    fun modeGuess(tenths: Int?, soc: Int?): String {
        if (tenths == null || soc == null || soc < 10) return "—"
        val perPct = tenths / 10.0 / soc
        return when {
            perPct < 1.15 -> "SPORT / P"
            perPct < 1.6 -> "NORMAL"
            else -> "ECO"
        }
    }

    fun toHex(b: ByteArray, max: Int = Int.MAX_VALUE): String {
        val n = minOf(b.size, max)
        val sb = StringBuilder(n * 3)
        for (i in 0 until n) {
            sb.append("%02x".format(b[i].toInt() and 0xff))
            if (i < n - 1) sb.append(' ')
        }
        return sb.toString()
    }
}
