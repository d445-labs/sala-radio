package com.d445labs.salaradio.gtfs

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

val requiredFiles = listOf("stops", "routes", "trips", "stop_times")
val requiredFields = mapOf(
    "agency" to listOf("agency_id", "agency_name"),
    "stops" to listOf("stop_id"),
    "routes" to listOf("route_id", "route_type"),
    "trips" to listOf("trip_id", "route_id"),
    "stop_times" to listOf("trip_id", "stop_sequence"),
    "shapes" to listOf("shape_id", "shape_pt_lat", "shape_pt_lon", "shape_pt_sequence"),
    "calendar" to listOf(
        "service_id", "monday", "tuesday", "wednesday", "thursday",
        "friday", "saturday", "sunday", "start_date", "end_date"
    ),
    "calendar_dates" to listOf("service_id", "date", "exception_type")
)

class StaticValidator {
    /**
     * Validates GTFS file. Throws [StaticValidatorException] if GTFS has invalid format.
     *
     * @param gtfsFolder The folder containing extracted GTFS content
     */
    suspend fun validate(gtfsFolder: File) = withContext(Dispatchers.IO) {
        require(gtfsFolder.exists() && gtfsFolder.isDirectory) {
            "Folder ${gtfsFolder.absolutePath} does not exists"
        }

        requiredFiles.forEach { filename ->
            val file = File(gtfsFolder, "$filename.txt")
            if (!file.exists()) throw StaticValidatorMissingFileException(file.name)
        }

        requiredFields.mapKeys { (filename, _) -> File(gtfsFolder, "$filename.txt") }
            .filterKeys { it.exists() }
            .forEach { (file, fields) ->
                val header = file.useLines { lines -> lines.firstOrNull() }.takeIf { it?.isNotEmpty() == true }

                if (header == null) throw StaticValidatorUnknownHeaderException(file.name)

                val fieldHeader = header.split(',').map { it.trim() }
                fields.forEach { field ->
                    if (field !in fieldHeader) throw StaticValidatorMissingFieldException(field, file.name)
                }
            }
    }
}