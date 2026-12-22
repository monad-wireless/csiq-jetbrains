package dev.dubec.monad.csiq.format

import dev.dubec.monad.csiq.model.Capture
import dev.dubec.monad.csiq.model.CaptureIndex
import dev.dubec.monad.csiq.model.CaptureLoader
import dev.dubec.monad.csiq.model.LoadProgress
import java.io.ByteArrayOutputStream
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The `SENSING` label (TLV 0x30) and what its absence means.
 *
 * The expected values are what `decode_sensing` in the csid Python reader
 * returned for exactly these bytes, so this checks one reader against another
 * and not against its own reading of the specification.
 */
class SensingTest {

    private val si2sr = hex("01030102b90000002a00000000000000154d5e64066eed18")
    private val highBits = hex("01c8ffffb1fffffffeffffffffffffff0000000000000080")
    private val longer = hex("010407000000000001000000000000000000000000000000aabb")
    private val version2 = hex("020307000000000001000000000000000000000000000000")
    private val short = hex("0103070000000000010000000000000000000000000000")

    // -- the value ---------------------------------------------------------

    @Test
    fun `a version 1 label matches the python reference reader`() {
        val r = TlvCodec.decode(record(si2sr))
        assertEquals(SensingLabel(3, 513, 185, 42L, 1_796_212_800_123_456_789L), r.sensing)
        assertEquals("SI2SR", r.sensing?.kindName)
        assertEquals(0, r.unknownCodes.size)
    }

    @Test
    fun `unsigned ids, a negative offset and an unnamed kind survive`() {
        val s = assertNotNull(TlvCodec.decode(record(highBits)).sensing)
        assertEquals(200, s.kind)
        assertNull(s.kindName)
        assertEquals(65535, s.setupId)
        assertEquals(-79, s.offsetUs)
        val text = s.describe()
        assertTrue("unnamed kind 200" in text, text)
        assertTrue("instance 18446744073709551614" in text, text)
        assertTrue("-79 us" in text, text)
        assertTrue("9223372036854775808 ns" in text, text)
    }

    @Test
    fun `bytes appended to a version 1 label are ignored`() {
        val s = assertNotNull(TlvCodec.decode(record(longer)).sensing)
        assertEquals(SensingLabel(4, 7, 0, 1L, 0L), s)
        assertTrue("sender clock unknown" in s.describe())
    }

    @Test
    fun `an unusable label is skipped and the record stays valid`() {
        for (value in listOf(version2, short, ByteArray(0))) {
            val r = TlvCodec.decode(record(value))
            assertNull(r.sensing, "${value.size} bytes")
            assertContentEquals(intArrayOf(0x30), r.unknownCodes)
            assertEquals(1, r.ntone)
        }
    }

    // -- the index ---------------------------------------------------------

    /** The ninth flag. In a signed byte it would alias the eighth. */
    @Test
    fun `the sensing and unknown-field flags are independent`() {
        val c = load(null, record(si2sr), record(null, unknownCode = 0x7F), record(si2sr, 0x7F), record(null))
        fun flags(row: Int) =
            c.index.flag(row, CaptureIndex.FLAG_SENSING) to c.index.flag(row, CaptureIndex.FLAG_UNKNOWN_TLV)
        assertEquals(true to false, flags(0))
        assertEquals(false to true, flags(1))
        assertEquals(true to true, flags(2))
        assertEquals(false to false, flags(3))
        assertEquals(2, c.health.sensingRecords)
    }

    // -- what an absent label means ------------------------------------------

    @Test
    fun `each row of the specification's absence table`() {
        assertEquals(SensingAbsence.NOT_SENSING, load(LABELLED, record(si2sr), record(null)).sensingAbsence)
        assertEquals(
            SensingAbsence.JOIN_FAILED,
            load("""{"sensing_labels":{"error":"no ledger"}}""", record(null)).sensingAbsence,
        )
        assertEquals(SensingAbsence.NOT_LABELLED, load("{}", record(null)).sensingAbsence)
    }

    @Test
    fun `claimed labels that no record carries are unknown, not absent`() {
        assertEquals(SensingAbsence.LABELS_LOST, load(LABELLED, record(null)).sensingAbsence)
    }

    @Test
    fun `the embedded block outranks the sidecar, which a re-export does not rewrite`() {
        val sidecar = SessionSidecar.parse(LABELLED)
        val c = load("""{"sensing_labels":{"error":"not recovered"}}""", record(null), sidecar = sidecar)
        assertEquals("not recovered", c.sensingLabels?.error)
    }

    @Test
    fun `a responder with several stations lists its peers`() {
        val g = SensingLabelsGroup.of(Json.parse("""{"sensing_labels":{"peers":["a","b"]}}"""))
        assertEquals(listOf("a", "b"), g?.peers)
        assertEquals(listOf("c"), SensingLabelsGroup.of(Json.parse(LABELLED))?.peers)
    }

    // -- the sidecar fields that came with csid 0.5.0 ----------------------------

    @Test
    fun `an achieved width other than the request is a mismatch, and silence is not`() {
        fun sidecar(achieved: String) = assertNotNull(
            SessionSidecar.parse(
                """{"capture_mode":"ap","radio":{"width":"80MHz","control_freq_mhz":5240,
                   "observed":true,"bssid":"x"$achieved}}""",
            ),
        )
        assertTrue(sidecar(""","achieved_width_mhz":20""").tuneMismatch)
        assertFalse(sidecar(""","achieved_width_mhz":80,"achieved_control_freq_mhz":5240""").tuneMismatch)
        assertFalse(sidecar("").tuneMismatch)
        assertEquals("ap", sidecar("").captureMode)
        assertTrue(sidecar("").radioObserved)
    }

    // -- helpers -----------------------------------------------------------

    private fun hex(s: String) = ByteArray(s.length / 2) { s.substring(2 * it, 2 * it + 2).toInt(16).toByte() }

    private fun le(v: Long, n: Int) = ByteArray(n) { (v shr (8 * it)).toByte() }

    private fun record(sensing: ByteArray?, unknownCode: Int? = null): ByteArray {
        val out = ByteArrayOutputStream()
        fun tlv(code: Int, v: ByteArray) {
            out.write(code)
            out.write(le(v.size.toLong(), 4))
            out.write(v)
        }
        tlv(0x01, le(1000, 4))
        tlv(0x06, le(1, 1))
        tlv(0x07, le(1, 1))
        tlv(0x08, le(1, 2))
        tlv(0x10, le(5, 4))
        sensing?.let { tlv(0x30, it) }
        unknownCode?.let { tlv(it, ByteArray(3)) }
        return out.toByteArray()
    }

    private fun load(session: String?, vararg records: ByteArray, sidecar: SessionSidecar? = null): Capture {
        val block = session?.toByteArray() ?: ByteArray(0)
        val out = ByteArrayOutputStream()
        out.write(Csiq.MAGIC)
        out.write(le(1, 2))
        out.write(le(if (session != null) 1 else 0, 2))
        out.write(le(block.size.toLong(), 4))
        out.write(block)
        for (r in records) {
            out.write(0xA1)
            out.write(le(r.size.toLong(), 4))
            out.write(r)
        }
        val quiet = object : LoadProgress {
            override fun onBytes(read: Long, total: Long) = Unit
            override fun onRecords(count: Int) = Unit
            override val isCancelled = false
        }
        return CaptureLoader.load(ByteArrayByteSource(out.toByteArray()), Payload.CSIQ, quiet, sidecar = sidecar)
    }

    private companion object {
        const val LABELLED =
            """{"sensing_labels":{"role":"responder","setup_id":513,"peer_mac":"c",
               "join":{"peer_records":2,"labelled":1}}}"""
    }
}
