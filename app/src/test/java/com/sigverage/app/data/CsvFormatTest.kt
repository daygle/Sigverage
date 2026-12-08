package com.sigverage.app.data

import com.sigverage.app.model.NetworkType
import com.sigverage.app.model.SignalReading
import java.text.SimpleDateFormat
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Format-level tests for [CsvFormat]: the export/import contract that a user's
 * backup depends on. No Android APIs are touched, so these run as plain JVM
 * unit tests.
 */
class CsvFormatTest {

    private fun reading(
        timestamp: Long = 1_767_225_600_123L,
        latitude: Double = 51.5007,
        longitude: Double = -0.1246,
        accuracyMeters: Float = 12.5f,
        provider: String = "gps",
        networkType: NetworkType = NetworkType.LTE,
        signalDbm: Int? = -85,
        rsrpDbm: Int? = -90,
        rsrqDb: Int? = -10,
        snrDb: Int? = 20,
        mcc: Int? = 234,
        mnc: Int? = 15,
        cellId: Long? = 123_456_789L,
        operatorName: String? = "Vodafone UK",
    ) = SignalReading(
        timestamp = timestamp,
        latitude = latitude,
        longitude = longitude,
        accuracyMeters = accuracyMeters,
        provider = provider,
        networkType = networkType,
        signalDbm = signalDbm,
        rsrpDbm = rsrpDbm,
        rsrqDb = rsrqDb,
        snrDb = snrDb,
        mcc = mcc,
        mnc = mnc,
        cellId = cellId,
        operatorName = operatorName,
    )

    /** A 14-column row with every field overridable. */
    private fun row(
        timestamp: String = "1767225600000",
        latitude: String = "10.0",
        longitude: String = "20.0",
        accuracy: String = "5.0",
        provider: String = "gps",
        networkType: String = "LTE",
        signal: String = "-90",
        rsrp: String = "",
        rsrq: String = "",
        snr: String = "",
        mcc: String = "",
        mnc: String = "",
        cellId: String = "",
        operatorName: String = "",
    ): String = listOf(
        timestamp, latitude, longitude, accuracy, provider, networkType,
        signal, rsrp, rsrq, snr, mcc, mnc, cellId, operatorName,
    ).joinToString(",")

    @Test
    fun headerColumnCountMatchesRowFormat() {
        assertEquals(CsvFormat.COLUMN_COUNT, CsvFormat.HEADER.split(',').size)
        assertEquals(CsvFormat.COLUMN_COUNT, CsvFormat.encodeReading(reading()).split(',').size)
    }

    @Test
    fun headerStartsWithTimestampInMillis() {
        assertTrue(CsvFormat.HEADER, CsvFormat.HEADER.startsWith("timestamp_ms,"))
    }

    @Test
    fun roundTripPreservesEveryColumn() {
        val original = reading()
        val decoded = CsvFormat.decodeReading(CsvFormat.encodeReading(original))

        assertNotNull(decoded)
        assertEquals(original, decoded)
    }

    @Test
    fun roundTripPreservesNullColumns() {
        val original = reading(
            signalDbm = null,
            rsrpDbm = null,
            rsrqDb = null,
            snrDb = null,
            mcc = null,
            mnc = null,
            cellId = null,
            operatorName = null,
        )

        assertEquals(original, CsvFormat.decodeReading(CsvFormat.encodeReading(original)))
    }

    /**
     * Regression: export used to write a formatted date string that the importer
     * could not parse, so every exported row was silently dropped on re-import.
     */
    @Test
    fun timestampIsWrittenAsEpochMilliseconds() {
        assertTrue(CsvFormat.encodeReading(reading()).startsWith("1767225600123,"))
    }

    @Test
    fun exportedRowCanBeImportedAgain() {
        val original = reading()
        val exported = CsvFormat.encodeReading(original)

        val reimported = CsvFormat.decodeReading(exported)

        assertNotNull(reimported)
        assertEquals(original.timestamp, reimported!!.timestamp)
    }

    @Test
    fun legacyFormattedTimestampIsStillAccepted() {
        val legacy = "2026-01-02 03:04:05"
        val expected = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).parse(legacy)!!.time

        val decoded = CsvFormat.decodeReading(row(timestamp = legacy))

        assertNotNull(decoded)
        assertEquals(expected, decoded!!.timestamp)
    }

    @Test
    fun outOfRangeLatitudeIsRejected() {
        assertNull(CsvFormat.decodeReading(row(latitude = "999.0")))
        assertNull(CsvFormat.decodeReading(row(latitude = "-91.0")))
    }

    @Test
    fun outOfRangeLongitudeIsRejected() {
        assertNull(CsvFormat.decodeReading(row(longitude = "181.0")))
        assertNull(CsvFormat.decodeReading(row(longitude = "-181.0")))
    }

    @Test
    fun negativeOrMissingAccuracyIsRejected() {
        assertNull(CsvFormat.decodeReading(row(accuracy = "-1")))
        assertNull(CsvFormat.decodeReading(row(accuracy = "")))
        assertNull(CsvFormat.decodeReading(row(accuracy = "NaN")))
    }

    @Test
    fun unparseableTimestampIsRejected() {
        assertNull(CsvFormat.decodeReading(row(timestamp = "not-a-time")))
    }

    @Test
    fun shortRowIsRejected() {
        assertNull(CsvFormat.decodeReading("1767225600000,10.0,20.0"))
    }

    @Test
    fun unterminatedQuoteIsRejected() {
        assertNull(CsvFormat.decodeReading(row(operatorName = "\"unterminated")))
    }

    @Test
    fun unknownNetworkTypeFallsBackToUnknown() {
        val decoded = CsvFormat.decodeReading(row(networkType = "NOT_A_REAL_TYPE"))

        assertNotNull(decoded)
        assertEquals(NetworkType.Unknown, decoded!!.networkType)
    }

    @Test
    fun blankOperatorBecomesNull() {
        val decoded = CsvFormat.decodeReading(row(operatorName = "   "))

        assertNotNull(decoded)
        assertNull(decoded!!.operatorName)
    }

    @Test
    fun formulaTriggerIsNeutralisedAndStrippedOnImport() {
        val operator = "=cmd|' /C calc'!A0"
        val encoded = CsvFormat.encodeReading(reading(operatorName = operator))

        assertTrue(encoded, encoded.contains("'$operator"))

        assertEquals(operator, CsvFormat.decodeReading(encoded)!!.operatorName)
    }

    @Test
    fun commaAndQuoteInOperatorSurvive() {
        listOf("O2, Ltd", "a\"b", "multi word, \"quoted\"").forEach { operator ->
            val encoded = CsvFormat.encodeReading(reading(operatorName = operator))

            assertEquals(operator, CsvFormat.decodeReading(encoded)!!.operatorName)
        }
    }

    @Test
    fun commaInProviderIsQuotedToo() {
        val encoded = CsvFormat.encodeReading(reading(provider = "gps, fused"))

        assertTrue(encoded, encoded.contains("\"gps, fused\""))
        assertEquals("gps, fused", CsvFormat.decodeReading(encoded)!!.provider)
    }
}
