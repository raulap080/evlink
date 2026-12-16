package app.evlink

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProtocolTest {
    private val vin = "TESTVIN0000000000" // 17 caràcters, no és cap VIN real

    private fun hex(s: String): ByteArray =
        s.replace(" ", "").chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    /** Trama d'estat com les reals (139 bytes), amb el checksum recalculat. */
    private fun statusFrame(body: String): ByteArray {
        val head = hex("535a4859 02 8b000000")
        val b = ByteArray(139)
        head.copyInto(b)
        val payload = hex(body)
        payload.copyInto(b, 9)
        b[138] = Protocol.checksum(b, 138)
        return b
    }

    // Mostra real: bateria 88 %, 2729,7 km
    private val sample = "01 45 45 00 00 00 39 3b 34 33 00 4c 0e b5 00 58 64 00 00 bf 0b a1 6a 00 43 03 5e 4c"

    @Test
    fun pollFrameHasExpectedShape() {
        val f = Protocol.buildFrame(vin, Protocol.CMD_POLL)
        assertEquals(30, f.size)
        assertEquals(30, f[5].toInt())
        assertEquals(0x46, f[9].toInt())
        assertEquals(0x01, f[27].toInt())
        assertEquals(0x02, f[28].toInt())
        assertEquals(Protocol.checksum(f, f.size - 1), f[f.size - 1])
    }

    @Test
    fun decodesStatusFrame() {
        val stream = Protocol.FrameStream()
        val frames = stream.feed(statusFrame(sample))
        assertEquals(1, frames.size)
        val st = Protocol.decodeStatus(frames[0])
        assertNotNull(st)
        assertEquals(88, st!!.socPercent)
        assertEquals(2729.7, st.odoKm, 0.001)
        assertEquals(listOf(29, 29, 17, 19, 12, 11), st.temps)
    }

    @Test
    fun streamHandlesTextNoiseAndSplitChunks() {
        val stream = Protocol.FrameStream()
        val text = "\r\n Motorcycle VIN--XXXX \r\n".toByteArray()
        val hb = Protocol.buildFrame(vin, Protocol.CMD_HEARTBEAT, hex("aa 01 02"))
        val st = statusFrame(sample)
        val all = text + hb + st
        val out = ArrayList<Protocol.Frame>()
        // en trossos de 20 bytes, com farien les notificacions
        all.toList().chunked(20).forEach { out += stream.feed(it.toByteArray()) }
        assertEquals(2, out.size)
        assertEquals(Protocol.CMD_HEARTBEAT, out[0].cmd)
        assertEquals(Protocol.CMD_STATUS, out[1].cmd)
        assertTrue(Protocol.decodeStatus(out[1]) != null)
    }

    @Test
    fun badChecksumIsDropped() {
        val st = statusFrame(sample)
        st[138] = (st[138] + 1).toByte()
        assertEquals(0, Protocol.FrameStream().feed(st).size)
    }

    @Test
    fun rangeAndModeFromRawValue() {
        assertEquals(78.5, Protocol.rangeKm(785)!!, 0.001)
        assertEquals(155.4, Protocol.rangeKm(1554)!!, 0.001)
        assertEquals("SPORT / P", Protocol.modeGuess(785, 86))
        assertEquals("NORMAL", Protocol.modeGuess(1211, 86))
        assertEquals("ECO", Protocol.modeGuess(1554, 86))
        assertEquals("—", Protocol.modeGuess(null, 86))
    }
}
