package com.sigverage.app.data

import com.sigverage.app.model.NetworkType
import com.sigverage.app.model.SignalReading
import java.text.SimpleDateFormat
import java.util.Locale

/**
 * Pure CSV encoding/decoding for [SignalReading] rows.
 *
 * Split out of [CsvManager] so the wire format can be unit-tested without an
 * Android `ContentResolver`. [CsvManager] keeps the I/O and streaming.
 *
 * Implements RFC-4180 quoting and guards text fields against spreadsheet
 * formula injection. Timestamps are written as epoch milliseconds so an export
 * always imports again on any device and in any locale; the
 * `yyyy-MM-dd HH:mm:ss` form written by 1.0.1 is still accepted on import.
 */
object CsvFormat {

    /** Header row; the column order matches [encodeReading]. */
    const val HEADER =
        "timestamp_ms,latitude,longitude,accuracy_m,provider," +
            "network_type,signal_dbm,rsrp_dbm,rsrq_db,snr_db," +
            "mcc,mnc,cell_id,operator"

    /** Columns every row must have; matches [HEADER]. */
    const val COLUMN_COUNT = 14

    /** Timestamp format written by 1.0.1, still accepted on import. */
    private const val LEGACY_TIMESTAMP_PATTERN = "yyyy-MM-dd HH:mm:ss"

    private const val FORMULA_TRIGGERS = "=+-@\t\r"

    /** One CSV row for [r], without the trailing newline. */
    fun encodeReading(r: SignalReading): String = buildString {
        append(r.timestamp).append(',')
        append(r.latitude).append(',')
        append(r.longitude).append(',')
        append(r.accuracyMeters).append(',')
        append(escape(r.provider)).append(',')
        append(r.networkType.name).append(',')
        append(r.signalDbm?.toString().orEmpty()).append(',')
        append(r.rsrpDbm?.toString().orEmpty()).append(',')
        append(r.rsrqDb?.toString().orEmpty()).append(',')
        append(r.snrDb?.toString().orEmpty()).append(',')
        append(r.mcc?.toString().orEmpty()).append(',')
        append(r.mnc?.toString().orEmpty()).append(',')
        append(r.cellId?.toString().orEmpty()).append(',')
        append(r.operatorName?.let(::escape).orEmpty())
    }

    /**
     * Parse one CSV row.
     *
     * Returns null when the row is structurally invalid (unterminated quote, too
     * few columns) or carries a timestamp, coordinate or accuracy that cannot be
     * trusted, so a malformed file can never inject unmappable readings.
     */
    fun decodeReading(line: String): SignalReading? {
        if (line.isBlank()) return null
        val fields = splitLine(line) ?: return null
        if (fields.size < COLUMN_COUNT) return null

        val timestamp = parseTimestamp(fields[0]) ?: return null
        val latitude = fields[1].toDoubleOrNull()?.takeIf { it in -90.0..90.0 } ?: return null
        val longitude = fields[2].toDoubleOrNull()?.takeIf { it in -180.0..180.0 } ?: return null
        val accuracy = fields[3].toFloatOrNull()
            ?.takeIf { it.isFinite() && it >= 0f }
            ?: return null
        val networkType = runCatching {
            NetworkType.valueOf(fields[5])
        }.getOrDefault(NetworkType.Unknown)

        return SignalReading(
            timestamp = timestamp,
            latitude = latitude,
            longitude = longitude,
            accuracyMeters = accuracy,
            provider = fields[4],
            networkType = networkType,
            signalDbm = fields[6].toIntOrNull(),
            rsrpDbm = fields[7].toIntOrNull(),
            rsrqDb = fields[8].toIntOrNull(),
            snrDb = fields[9].toIntOrNull(),
            mcc = fields[10].toIntOrNull(),
            mnc = fields[11].toIntOrNull(),
            cellId = fields[12].toLongOrNull(),
            operatorName = fields[13].let { raw ->
                val unquoted = if (raw.startsWith("'")) raw.drop(1) else raw
                unquoted.trim().ifBlank { null }
            },
        )
    }

    private fun parseTimestamp(raw: String): Long? {
        val text = raw.trim()
        text.toLongOrNull()?.let { return it }
        return runCatching {
            SimpleDateFormat(LEGACY_TIMESTAMP_PATTERN, Locale.US).parse(text)?.time
        }.getOrNull()
    }

    /**
     * RFC-4180 quoting plus a leading apostrophe on anything a spreadsheet could
     * interpret as a formula. [decodeReading] strips that apostrophe again.
     */
    private fun escape(s: String): String {
        val guarded = if (s.isNotEmpty() && s.first() in FORMULA_TRIGGERS) "'$s" else s
        val needsQuote = guarded.any { it == ',' || it == '"' || it == '\n' || it == '\r' }
        val escaped = guarded.replace("\"", "\"\"")
        return if (needsQuote) "\"$escaped\"" else escaped
    }

    /** Split one line on commas, honouring RFC-4180 quotes. Null if unterminated. */
    private fun splitLine(line: String): List<String>? {
        val result = mutableListOf<String>()
        val current = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < line.length) {
            val c = line[i]
            when {
                c == '"' && inQuotes -> {
                    if (i + 1 < line.length && line[i + 1] == '"') {
                        current.append('"')
                        i += 2
                    } else {
                        inQuotes = false
                        i++
                    }
                }
                c == '"' && !inQuotes -> {
                    inQuotes = true
                    i++
                }
                c == ',' && !inQuotes -> {
                    result += current.toString()
                    current.clear()
                    i++
                }
                else -> {
                    current.append(c)
                    i++
                }
            }
        }
        if (inQuotes) return null
        result += current.toString()
        return result
    }
}
