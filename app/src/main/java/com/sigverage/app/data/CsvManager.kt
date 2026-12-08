package com.sigverage.app.data

import android.content.Context
import android.net.Uri
import com.sigverage.app.model.SignalReading
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Streams signal readings to and from CSV files.
 *
 * The wire format itself lives in [CsvFormat], which is pure and unit-tested;
 * this class only owns the Android I/O.
 */
class CsvManager(private val context: Context) {

    /**
     * Read readings from the CSV at [source].
     *
     * Returns `null` when the file could not be opened or read (so the caller
     * can report a failure), and an empty list when it was readable but held no
     * valid rows.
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
                        CsvFormat.decodeReading(line)?.let(readings::add)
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
                        writer.append(CsvFormat.HEADER).append('\n')
                        for (r in data) {
                            writer.append(CsvFormat.encodeReading(r)).append('\n')
                        }
                    }
                }
                data.size
            }.getOrDefault(-1)
        }
}
