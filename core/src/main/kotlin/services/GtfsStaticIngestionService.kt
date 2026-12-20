package com.d445labs.salaradio.services

import com.d445labs.salaradio.database.GeoPoint
import com.d445labs.salaradio.database.Repository
import com.d445labs.salaradio.database.StaticAgencyTable
import com.d445labs.salaradio.database.StaticRoutesTable
import com.d445labs.salaradio.database.StaticShapesTable
import com.d445labs.salaradio.database.StaticStopTimesTable
import com.d445labs.salaradio.database.StaticStopsTable
import com.d445labs.salaradio.database.StaticTripTable
import com.d445labs.salaradio.database.gtfsStaticTables
import com.d445labs.salaradio.gtfs.RouteType
import com.d445labs.salaradio.gtfs.StaticValidator
import com.d445labs.salaradio.gtfs.StopTimesDropOffType
import com.d445labs.salaradio.gtfs.StopTimesPickupType
import com.d445labs.salaradio.gtfs.TripBikesAllowed
import com.d445labs.salaradio.gtfs.TripWheelchairAccessible
import com.d445labs.salaradio.network.FileManager
import com.d445labs.salaradio.parser.GtfsStaticParser
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.format
import kotlinx.datetime.plus
import kotlinx.datetime.toLocalDateTime
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.batchInsert
import org.jetbrains.exposed.v1.jdbc.transactions.suspendTransaction
import org.slf4j.LoggerFactory
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days
import kotlin.time.Instant

class GtfsStaticIngestionService(
    private val database: Database,
    private val gtfsStaticParser: GtfsStaticParser,
    private val fileManager: FileManager,
    private val parentFolder: File,
    private val staticValidator: StaticValidator,
    private val gtfsUrl: String
) {
    private val repository = Repository(database)
    private val logger = LoggerFactory.getLogger(GtfsStaticIngestionService::class.java)

    /**
     * Download and validates static data ad ingests them starting from the specified date and for x days
     *
     * @param start The first date of ingestion.
     * @param days How many dates to ingest.
     * @throws Exception if ingestion fails.
     */
    suspend fun ingest(start: LocalDate, days: Int, ingestionDateTime: LocalDateTime) {
        val fileName = "gtfs_${ingestionDateTime.format(LocalDateTime.Formats.ISO)}"

        fileManager.download(
            url = gtfsUrl,
            targetFolder = File("/tmp"),
            fileName = "$fileName.zip"
        )

        fileManager.extractZipFile(
            zipFile = File("/tmp", "$fileName.zip"),
            destFolder = File(parentFolder, fileName)
        )

        staticValidator.validate(File(parentFolder, fileName))

        repeat(days) { dayNumber ->
            ingestDay(
                start.plus(dayNumber, DateTimeUnit.DAY),
                File(parentFolder, fileName)
            )
        }
    }

    /**
     * Insert feeds data for [date] in PostgreSQL database. agency.txt, stops.txt routes.txt and shapes.txt are fully
     * inserted, trips.txt and stop_times.txt are filtered with trips running the selected day.
     *
     * Assumes feed was already validated and presents required files and fields.
     *
     * @param date Date of validity
     * @param gtfsFolder Folder of the extracted GTFS file
     * @throws IllegalArgumentException If database partitions are not found.
     */
    suspend fun ingestDay(date: LocalDate, gtfsFolder: File) {
        val tableNames = gtfsStaticTables.map { it.tableName }
        tableNames.forEach { tableName ->
            val partitions = repository.getPartitionNames(tableName)
            val expectedPartition = partitionName(tableName, date)
            if (expectedPartition !in partitions) {
                throw IllegalArgumentException("partition $expectedPartition is not found among $tableName partitions")
            }
        }

        suspendTransaction(database) {
            // Empties the partitions that will be overwritten. Rolls back if COMMIT fails.
            tableNames.forEach { tableName ->
                exec("TRUNCATE TABLE ${partitionName(tableName, date)}")
            }

            gtfsStaticParser.readCsvRows(
                File(gtfsFolder, "agency.txt"),
                columns = listOf("agency_id", "agency_name"),
                execute = { chunk ->
                    StaticAgencyTable.batchInsert(chunk, shouldReturnGeneratedValues = false) { row ->
                        this[StaticAgencyTable.id] = row["agency_id"]!!
                        this[StaticAgencyTable.name] = row["agency_name"]!!
                        this[StaticAgencyTable.date] = date
                    }
                },
                filter = { row -> row["agency_id"] != null && row["agency_name"] != null }
            )

            gtfsStaticParser.readCsvRows(
                File(gtfsFolder, "stops.txt"),
                columns = listOf(
                    "stop_id",
                    "stop_code",
                    "stop_name",
                    "stop_lat",
                    "stop_lon",
                    "location_type",
                    "parent_station"
                ),
                execute = { chunk ->
                    StaticStopsTable.batchInsert(chunk, shouldReturnGeneratedValues = false) { row ->
                        this[StaticStopsTable.date] = date
                        this[StaticStopsTable.id] = row["stop_id"]!!
                        this[StaticStopsTable.code] = row["stop_code"]
                        this[StaticStopsTable.name] = row["stop_name"]
                        this[StaticStopsTable.position] = try {
                            GeoPoint(row["stop_lon"]!!.toDouble(), row["stop_lat"]!!.toDouble())
                        } catch (e: Exception) {
                            logger.error("cannot parse location for stop ${row["stop_id"]}", e)
                            null
                        }
                        this[StaticStopsTable.parentStation] = row["parent_station"]
                    }
                },
                filter = { row -> row["stop_id"] != null},
                chunkSize = 500
            )

            gtfsStaticParser.readCsvRows(
                File(gtfsFolder, "routes.txt"),
                columns = listOf(
                    "route_id",
                    "agency_id",
                    "route_short_name",
                    "route_long_name",
                    "route_desc",
                    "route_type",
                    "route_color",
                    "route_text_color"
                ),
                execute = { chunk ->
                    StaticRoutesTable.batchInsert(chunk, shouldReturnGeneratedValues = false) { row ->
                        this[StaticRoutesTable.date] = date
                        this[StaticRoutesTable.id] = row["route_id"]!!
                        this[StaticRoutesTable.agency] = row["agency_id"]
                        this[StaticRoutesTable.routeShortName] = row["route_short_name"]
                        this[StaticRoutesTable.routeLongName] = row["route_long_name"]
                        this[StaticRoutesTable.routeDesc] = row["route_desc"]
                        this[StaticRoutesTable.routeType] = RouteType.entries[row["route_type"]!!.toInt()]
                        if (row["route_color"] != null) {
                            this[StaticRoutesTable.routeColor] = row["route_color"]!!
                        }
                        if (row["route_text_color"] != null) {
                            this[StaticRoutesTable.routeTextColor] = row["route_text_color"]!!
                        }
                    }
                },
                filter = { row ->
                    row["route_id"] != null &&
                            row["route_type"]?.let { runCatching { RouteType.entries[row["route_type"]!!.toInt()] }.isSuccess } == true
                },
                chunkSize = 500
            )

            gtfsStaticParser.readCsvRows(
                File(gtfsFolder, "shapes.txt"),
                columns = listOf(
                    "shape_id",
                    "shape_pt_lat",
                    "shape_pt_lon",
                    "shape_pt_sequence",
                    "shape_dist_traveled"
                ),
                execute = { chunk ->
                    StaticShapesTable.batchInsert(chunk, shouldReturnGeneratedValues = false) { row ->
                        this[StaticShapesTable.date] = date
                        this[StaticShapesTable.id] = row["shape_id"]!!
                        this[StaticShapesTable.shapePoint] = GeoPoint(
                            row["shape_pt_lon"]!!.toDouble(),
                            row["shape_pt_lat"]!!.toDouble()
                        )
                        this[StaticShapesTable.shapePtSequence] = row["shape_pt_sequence"]!!.toInt()
                        this[StaticShapesTable.shapeDistTravelled] = row["shape_dist_traveled"]?.toFloatOrNull()
                    }
                },
                filter = { row ->
                    row["shape_id"] != null &&
                            runCatching {
                                GeoPoint(
                                    row["shape_pt_lon"]!!.toDouble(),
                                    row["shape_pt_lat"]!!.toDouble()
                                )
                            }.isSuccess
                            && row["shape_pt_sequence"]!!.toIntOrNull() != null
                },
                chunkSize = 500
            )

            val services = mutableMapOf<String, Boolean>()

            gtfsStaticParser.readCsvRows(
                File(gtfsFolder, "calendar.txt"),
                columns = listOf(
                    "service_id", "monday", "tuesday", "wednesday", "thursday", "friday", "saturday",
                    "sunday", "start_date", "end_date"
                ),
                execute = { chunk ->
                    val selectedDayOfWeek = date.dayOfWeek

                    chunk.forEach { row ->
                        val serviceId = row["service_id"] ?: return@forEach

                        when (row[selectedDayOfWeek.name.lowercase()]) {
                            "0" -> services[serviceId] = false
                            "1" -> services[serviceId] = true
                        }
                    }
                },
                filter = { row ->
                    row["start_date"] != null && row["end_date"] != null &&
                            LocalDate.Formats.ISO_BASIC.format(date) in row["start_date"]!!..row["end_date"]!!
                },
                chunkSize = 1000
            )

            gtfsStaticParser.readCsvRows(
                File(gtfsFolder, "calendar_dates.txt"),
                columns = listOf("service_id", "date", "exception_type"),
                execute = { chunk ->
                    chunk.forEach { row ->
                        val serviceId = row["service_id"] ?: return@forEach
                        when (row["exception_type"]) {
                            "2" -> services[serviceId] = false
                            "1" -> services[serviceId] = true
                        }
                    }
                },
                filter = { row -> row["date"] == LocalDate.Formats.ISO_BASIC.format(date) },
                chunkSize = 1000
            )

            val selectedTrips = mutableListOf<String>()

            gtfsStaticParser.readCsvRows(
                File(gtfsFolder, "trips.txt"),
                columns = listOf(
                    "route_id",
                    "service_id",
                    "trip_id",
                    "trip_headsign",
                    "trip_short_name",
                    "trip_direction_id",
                    "shape_id",
                    "wheelchair_accessible",
                    "bikes_allowed"
                ),
                execute = { chunk ->
                    StaticTripTable.batchInsert(chunk, shouldReturnGeneratedValues = false) { row ->
                        this[StaticTripTable.date] = date
                        this[StaticTripTable.id] = row["trip_id"]!!
                        this[StaticTripTable.routeId] = row["route_id"]!!
                        this[StaticTripTable.tripHeadsign] = row["trip_headsign"]
                        this[StaticTripTable.tripShortName] = row["trip_short_name"]
                        this[StaticTripTable.directionId] = when (row["route_direction_id"]) {
                            "0" -> false
                            "1" -> true
                            else -> null
                        }
                        this[StaticTripTable.shapeId] = row["shape_id"]
                        val wheelchairAccessible = try {
                            TripWheelchairAccessible.entries[row["wheelchair_accessible"]!!.toInt()]
                        } catch (e: Exception) {
                            logger.error("could not parse wheelchair_accessible for trip ${row["trip_id"]!!}", e)
                            null
                        }
                        if (wheelchairAccessible != null) {
                            this[StaticTripTable.wheelchairAccessible] = wheelchairAccessible
                        }
                        val bikesAllowed = try {
                            TripBikesAllowed.entries[row["bikes_allowed"]!!.toInt()]
                        } catch (e: Exception) {
                            logger.error("could not parse bikes_allowed for trip ${row["trip_id"]!!}", e)
                            null
                        }
                        if (bikesAllowed != null) {
                            this[StaticTripTable.bikesAllowed] = bikesAllowed
                        }

                        selectedTrips += row["trip_id"]!!
                    }
                },
                filter = { row ->
                    row["trip_id"] != null && row["route_id"] != null && row["service_id"] != null
                            && services[row["service_id"]!!] == true
                },
                chunkSize = 500
            )

            gtfsStaticParser.readCsvRows(
                File(gtfsFolder, "stop_times.txt"),
                columns = listOf(
                    "trip_id",
                    "arrival_time",
                    "departure_time",
                    "stop_id",
                    "stop_sequence",
                    "pickup_type",
                    "drop_off_type",
                    "shape_dist_travelled"
                ),
                execute = { chunk ->
                    StaticStopTimesTable.batchInsert(chunk, shouldReturnGeneratedValues = false) { row ->
                        this[StaticStopTimesTable.date] = date
                        this[StaticStopTimesTable.tripId] = row["trip_id"]!!
                        this[StaticStopTimesTable.arrivalTime] = isoTimeToSecondsOfDayOrNull(row["arrival_time"])
                        this[StaticStopTimesTable.departureTime] = isoTimeToSecondsOfDayOrNull(row["departure_time"])
                        this[StaticStopTimesTable.stopId] = row["stop_id"]
                        this[StaticStopTimesTable.stopSequence] = row["stop_sequence"]!!.toShort()
                        this[StaticStopTimesTable.pickupType] = try {
                            StopTimesPickupType.entries[row["pickup_type"]!!.toInt()]
                        } catch (e: Exception) {
                            logger.error("Cannot parse pickup_type for trip ${row["trip_id"]}", e)
                            null
                        }
                        this[StaticStopTimesTable.dropOffType] = try {
                            StopTimesDropOffType.entries[row["drop_off_type"]!!.toInt()]
                        } catch (e: Exception) {
                            logger.error("Cannot parse drop_off_type for trip ${row["trip_id"]!!}", e)
                            null
                        }
                        this[StaticStopTimesTable.shapeDistTravelled] = row["shape_dist_travelled"]?.toFloatOrNull()
                    }
                },
                filter = { row ->
                    row["trip_id"] in selectedTrips &&
                            runCatching { row["stop_sequence"]!!.toShort() }.isSuccess
                },
                chunkSize = 500
            )
        }
    }

    /**
     * Recreates partman partition name from [table] and [date], with scheme: <table>_pYYYYMMDD
     *
     * @param table The name of the table
     * @param date The date the partition corresponds to
     * **/
    private fun partitionName(table: String, date: LocalDate) =
        "${table}_p${LocalDate.Formats.ISO_BASIC.format(date)}"

    /**
     * Converts ISO 8601 time to seconds of day
     *
     * @param string The formatted string
     * @return null if parsing fails
     */
    private fun isoTimeToSecondsOfDayOrNull(string: String?) = try {
        LocalTime.Formats.ISO.parse(string!!).toSecondOfDay()
    } catch (_: Exception) {
        null
    }
}