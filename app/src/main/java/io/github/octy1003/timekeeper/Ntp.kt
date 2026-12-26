package io.github.octy1003.timekeeper

import android.os.SystemClock
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.security.SecureRandom

/** One finished NTP measurement. All durations are in nanoseconds. */
data class NtpSample(
    val host: String,
    /** server time minus phone time. Positive means the phone is BEHIND the server. */
    val offsetNs: Long,
    /** network round trip, without the time the server spent thinking */
    val delayNs: Long,
    /** +/- bound on the offset (half the delay plus the server's own uncertainty) */
    val errorNs: Long,
    val stratum: Int,
    /** the four timestamps of the exchange, unix time in ns: phone sent, server got it, server answered, phone got it */
    val t1Ns: Long,
    val t2Ns: Long,
    val t3Ns: Long,
    val t4Ns: Long,
    /** stratum 1: a short code for the clock (GPS, PTB...); higher: the address of the server it syncs from */
    val refId: String,
    val rootDelayNs: Long,
    val rootDispersionNs: Long,
    /** how finely the server's own clock ticks */
    val precisionNs: Long,
    /** SystemClock.elapsedRealtime() when the answer arrived */
    val measuredAtElapsedMs: Long,
    /** SystemClock.elapsedRealtimeNanos() at the moment t1 was taken */
    val t1ElapsedNs: Long,
) {
    /**
     * Server time (unix ns) minus the phone's elapsed-time clock. Add elapsedRealtimeNanos() to get the server's time
     * at any moment. Unlike the offset it doesn't depend on the phone's wall clock, so a clock step (automatic time,
     * a carrier update, a manual change) after the measurement can't spoil it.
     */
    val serverMinusBootNs: Long get() = t1Ns + offsetNs - t1ElapsedNs
}

/** [kiss] is set when the server answered with a "Kiss-o'-Death" code such as RATE or DENY. */
class NtpException(message: String, val kiss: String? = null) : Exception(message)

/** A tiny SNTP client (RFC 4330): one request, one answer. Blocking, so call it from a background thread. */
object NtpClient {
    private const val PORT = 123
    private const val PACKET_SIZE = 48
    private const val NTP_TO_UNIX_SECONDS = 2_208_988_800L // 1900-01-01 to 1970-01-01
    private val random = SecureRandom()

    fun query(host: String, timeoutMs: Int = 3000, nowElapsedMs: () -> Long): NtpSample {
        val address = InetAddress.getByName(host)
        return DatagramSocket().use { socket ->
            socket.soTimeout = timeoutMs
            socket.connect(address, PORT) // ignore answers from anyone else

            val request = ByteArray(PACKET_SIZE)
            request[0] = 0x23 // leap 0, version 4, mode 3 (client)

            val wallMs = System.currentTimeMillis()
            // the clock only gives whole milliseconds, rounded down: the real time was 0.5 ms later on average
            val t1Ns = wallMs * 1_000_000L + 500_000L
            val t1ElapsedNs = SystemClock.elapsedRealtimeNanos()
            val sentNano = System.nanoTime()
            writeTimestamp(request, 40, wallMs)
            socket.send(DatagramPacket(request, PACKET_SIZE))

            val response = ByteArray(PACKET_SIZE)
            val reply = DatagramPacket(response, PACKET_SIZE)
            socket.receive(reply)
            // phone clock at arrival, built from the monotonic timer so a clock jump can't confuse it
            val t4Ns = t1Ns + (System.nanoTime() - sentNano)
            val arrivedElapsedMs = nowElapsedMs()

            if (reply.length < PACKET_SIZE) throw NtpException("answer too short")
            // our transmit time must come back as the "originate" field, otherwise it's not an answer to us
            for (i in 0 until 8) {
                if (response[24 + i] != request[40 + i]) throw NtpException("answer doesn't match our request")
            }
            val leap = (response[0].toInt() shr 6) and 3
            val mode = response[0].toInt() and 7
            val stratum = response[1].toInt() and 0xFF
            if (mode != 4 && mode != 5) throw NtpException("not a server answer")
            if (stratum == 0) {
                val code = String(response, 12, 4, Charsets.US_ASCII).trimEnd('\u0000', ' ')
                throw NtpException("asked us to back off ($code)", kiss = code)
            }
            if (leap == 3 || stratum > 15) throw NtpException("server clock isn't synchronized")
            if (readU32(response, 40) == 0L) throw NtpException("answer has no time in it")

            val t2Ns = readTimestampNs(response, 32) // server received
            val t3Ns = readTimestampNs(response, 40) // server replied

            val offsetNs = ((t2Ns - t1Ns) + (t3Ns - t4Ns)) / 2
            val delayNs = ((t4Ns - t1Ns) - (t3Ns - t2Ns)).coerceAtLeast(0L)

            val rootDelayNs = fixed1616ToNs(readU32(response, 4))
            val rootDispersionNs = fixed1616ToNs(readU32(response, 8))
            val errorNs = delayNs / 2 + rootDelayNs / 2 + rootDispersionNs

            val refId = if (stratum == 1) {
                String(response, 12, 4, Charsets.US_ASCII).trimEnd('\u0000', ' ').filter { it.code in 32..126 }
            } else {
                (12 until 16).joinToString(".") { (response[it].toInt() and 0xFF).toString() }
            }
            val precisionNs = (1e9 * Math.pow(2.0, response[3].toDouble())).toLong()

            NtpSample(
                host, offsetNs, delayNs, errorNs, stratum,
                t1Ns, t2Ns, t3Ns, t4Ns,
                refId, rootDelayNs, rootDispersionNs, precisionNs,
                arrivedElapsedMs, t1ElapsedNs,
            )
        }
    }

    /** NTP timestamps: 32 bits of seconds since 1900 and 32 bits of fraction. */
    private fun writeTimestamp(buf: ByteArray, off: Int, unixMs: Long) {
        val seconds = unixMs / 1000 + NTP_TO_UNIX_SECONDS
        val fraction = ((unixMs % 1000) shl 32) / 1000
        // random low 16 bits (about 15 microseconds) so answers can't be guessed in advance
        val noisy = (fraction and 0xFFFFL.inv()) or random.nextInt(0x10000).toLong()
        writeU32(buf, off, seconds)
        writeU32(buf, off + 4, noisy)
    }

    private fun readTimestampNs(b: ByteArray, off: Int): Long {
        val seconds = readU32(b, off)
        val fraction = readU32(b, off + 4)
        // top bit set: 1968-2036 (era 0). Otherwise 2036-2104 (era 1).
        val unixSeconds = if ((seconds and 0x80000000L) != 0L) {
            seconds - NTP_TO_UNIX_SECONDS
        } else {
            seconds + (1L shl 32) - NTP_TO_UNIX_SECONDS
        }
        return unixSeconds * 1_000_000_000L + ((fraction * 1_000_000_000L) shr 32)
    }

    /** 16.16 fixed point seconds (root delay / root dispersion). Negative root delay is treated as 0. */
    private fun fixed1616ToNs(raw: Long): Long {
        val signed = if (raw >= 0x80000000L) raw - (1L shl 32) else raw
        return (signed.coerceAtLeast(0L) * 1_000_000_000L) shr 16
    }

    private fun writeU32(b: ByteArray, off: Int, v: Long) {
        b[off] = (v shr 24).toByte()
        b[off + 1] = (v shr 16).toByte()
        b[off + 2] = (v shr 8).toByte()
        b[off + 3] = v.toByte()
    }

    private fun readU32(b: ByteArray, off: Int): Long =
        ((b[off].toLong() and 0xFF) shl 24) or
            ((b[off + 1].toLong() and 0xFF) shl 16) or
            ((b[off + 2].toLong() and 0xFF) shl 8) or
            (b[off + 3].toLong() and 0xFF)
}
