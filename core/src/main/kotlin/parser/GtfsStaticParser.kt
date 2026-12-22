package com.d445labs.salaradio.parser

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

class GtfsStaticParser {
    /**
     * Read specified columns from a .csv file, splits into chunks and execute the given action for each chunk.
     *
     * @param file The .csv file to read.
     * @param columns The columns that must be extracted from the .csv file
     * @param execute The action to execute for each chunk
     * @param filter Only rows corresponding to de filter will be selected
     * @param chunkSize Size of the chunks
     */
    suspend fun readCsvRows(
        file: File,
        columns: List<String>,
        execute: suspend (List<Map<String, String?>>) -> Unit,
        filter: (Map<String, String?>) -> Boolean = { true },
        chunkSize: Int = 100
    ) = withContext(Dispatchers.IO) {
        file.useLines(Charsets.UTF_8) { lines ->
            val iterator = lines.iterator()
            if (!iterator.hasNext()) return@useLines

            val header = iterator.next()
            val csvColumns = header.split(",").map { it.trim() }

            val indexMap = columns.associateWith { csvColumns.indexOf(it) }
                .filterValues { it >= 0 }

            iterator.asSequence()
                .map { it.split(",") }
                .map { row ->
                    indexMap.mapValues { entry ->
                        row.getOrNull(entry.value)
                            ?.removeSurrounding("\"")
                            .takeIf { it?.isNotEmpty() == true }
                    }
                }
                .filter(filter)
                .chunked(chunkSize)
                .forEach { chunk -> execute(chunk) }
        }
    }
}