package com.sigverage.app.data

import android.content.Context
import android.net.Uri
import com.sigverage.app.model.NetworkType
import com.sigverage.app.model.SignalReading
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedWriter
import java.text.SimpleDateFormat
import java.util.Locale

/**
 * Handles importing and exporting signal readings to/from CSV files.
 *
 * Implements RFC-4180 quoting and provides protection against spreadsheet
 * formula injection by guarding specific leading characters in text fields.
 *
 * Timestamps are written as epoch milliseconds so an export can always be
 * imported again, on any device and in any locale. Files written by 1.0.1 used
 * a `yyyy-MM-dd HH:mm:ss` string instead, so that legacy form is still accepted
 * on import.
 */
class CsvManager(private val context: Context) {

    /**
     * Read readings from the CSV at [source].
     *
     * Returns `null` when the file could not be opened or read (so the caller
     * can report a failure), and an empty list when it was readable but held no
     * valid rows. Rows with an unparseable timestamp or out-of-range
     * coordinates are skipped.
     */
    suspend fun importCsv(source: Uri): List<SignalReading>? = withContext(Dispatchers.IO) {
        runCatching {
            val stream = context.contentResolver.openInputStream(source)
                ?: return@runCatching null
            val readings = mutableListOf<SignalReading>()
            stream.use { input ->
                input.bufferedReader().use { reader ->
                    reader.readLine() // Header row.
                    var line = reader.readLine()
                    while (line != null) {
                        parseImportLine(line)?.let(readings::add)
                        line = reader.readLine()
                    }
                }
            }
            readings
        }.getOrNull()
    }

    /**
     * Write [data] to a CSV file at [destination]. Returns the number of rows
     * written (0 for an empty list, leaving a header-only file) or -1 on
     * failure.
     */
    suspend fun exportCsv(destination: Uri, data: List<SignalReading>): Int =
        withContext(Dispatchers.IO) {
            runCatching {
                val stream = context.contentResolver.openOutputStream(destination)
                    ?: return@runCatching -1
                stream.use { out ->
                    out.bufferedWriter().use { writer ->
                        writer.append(HEADER).append('\n')
                        for (r in data) writeRow(writer, r)
                    }
                }
                data.size
            }.getOrDefault(-1)
        }

    private fun parseImportLine(line: String): SignalReading? {
        if (line.isBlank()) return null
        val fields = splitCsvLine(line) ?: return null
        if (fields.size < FIELD_COUNT) return null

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

    /** Epoch milliseconds, falling back to the legacy formatted timestamp. */
    private fun parseTimestamp(raw: String): Long? {
        val text = raw.trim()
        text.toLongOrNull()?.let { return it }
        return runCatching {
            SimpleDateFormat(LEGACY_TIMESTAMP_PATTERN, Locale.US).parse(text)?.time
        }.getOrNull()
    }

    private fun splitCsvLine(line: String): List<String>? {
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

    private fun writeRow(writer: BufferedWriter, r: SignalReading) {
        writer.append(r.timestamp.toString()).append(',')
        writer.append(r.latitude.toString()).append(',')
        writer.append(r.longitude.toString()).append(',')
        writer.append(r.accuracyMeters.toString()).append(',')
        writer.append(csvEscape(r.provider)).append(',')
        writer.append(r.networkType.name).append(',')
        writer.append(r.signalDbm?.toString().orEmpty()).append(',')
        writer.append(r.rsrpDbm?.toString().orEmpty()).append(',')
        writer.append(r.rsrqDb?.toString().orEmpty()).append(',')
        writer.append(r.snrDb?.toString().orEmpty()).append(',')
        writer.append(r.mcc?.toString().orEmpty()).append(',')
        writer.append(r.mnc?.toString().orEmpty()).append(',')
        writer.append(r.cellId?.toString().orEmpty()).append(',')
        writer.append(r.operatorName?.let(::csvEscape) ?: "")
        writer.append('\n')
    }

    private fun csvEscape(s: String): String {
        val guarded = if (s.isNotEmpty() && s.first() in FORMULA_TRIGGERS) "'$s" else s
        val needsQuote = guarded.any { it == ',' || it == '"' || it == '\n' || it == '\r' }
        val escaped = guarded.replace("\"", "\"\"")
        return if (needsQuote) "\"$escaped\"" else escaped
    }

    companion object {
        /** `timestamp_ms` holds epoch milliseconds. */
        private const val HEADER =
            "timestamp_ms,latitude,longitude,accuracy_m,provider," +
                "network_type,signal_dbm,rsrp_dbm,rsrq_db,snr_db," +
                "mcc,mnc,cell_id,operator"

        /** Columns every row must have; matches [HEADER]. */
        private const val FIELD_COUNT = 14

        /** Timestamp format written by 1.0.1, still accepted on import. */
        private const val LEGACY_TIMESTAMP_PATTERN = "yyyy-MM-dd HH:mm:ss"

        private const val FORMULA_TRIGGERS = "=+-@\t\r"
    }
}
