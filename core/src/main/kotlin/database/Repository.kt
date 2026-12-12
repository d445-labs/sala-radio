package com.d445labs.salaradio.database

import com.d445labs.salaradio.parser.StopTimeLog
import com.d445labs.salaradio.parser.VehiclePositionLog
import org.jetbrains.exposed.v1.core.TextColumnType
import org.jetbrains.exposed.v1.core.less
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.JdbcTransaction
import org.jetbrains.exposed.v1.jdbc.batchInsert
import org.jetbrains.exposed.v1.jdbc.batchUpsert
import org.jetbrains.exposed.v1.jdbc.deleteWhere
import org.jetbrains.exposed.v1.jdbc.transactions.suspendTransaction
import kotlin.time.Instant

/**
 * Handles database operations and data persistence.
 *
 * @property database The Exposed [Database] instance used for executing transactions.
 */
class Repository(private val database: Database) {
    /**
     * Inserts a batch of vehicle position logs into the database and triggers a PostgreSQL notification.
     *
     * @param vehiclePositionLogs The list of [VehiclePositionLog] items to insert.
     * @param module The module name or payload to send along with the database notification channel.
     */
    suspend fun insertVehiclePositionLog(vehiclePositionLogs: List<VehiclePositionLog>, module: String) =
        suspendTransaction(db = database) {
            vehiclePositionLogs.chunked(500).forEach { chunk ->
                VehiclePositionLogTable.batchInsert(chunk, shouldReturnGeneratedValues = false) { log ->
                    this[VehiclePositionLogTable.vehicleLabel] = log.vehicleLabel
                    this[VehiclePositionLogTable.vehicleLicensePlate] = log.vehicleLicensePlate
                    this[VehiclePositionLogTable.position] = GeoPoint(log.longitude, log.latitude)
                    this[VehiclePositionLogTable.odometer] = log.odometer
                    this[VehiclePositionLogTable.tripId] = log.tripId
                    this[VehiclePositionLogTable.tripStartDate] = log.tripStartDate
                    this[VehiclePositionLogTable.tripRouteId] = log.tripRouteId
                    this[VehiclePositionLogTable.tripDirectionId] = log.tripDirectionId
                    this[VehiclePositionLogTable.currentStopSequence] = log.currentStopSequence
                    this[VehiclePositionLogTable.stopId] = log.stopId
                    this[VehiclePositionLogTable.currentStatus] = log.currentStatus
                    this[VehiclePositionLogTable.occupancyStatus] = log.occupancyStatus
                    this[VehiclePositionLogTable.timestamp] = log.timestamp
                }
            }

            notify(VehiclePositionLogTable.tableName, module)
        }

    /**
     * Inserts or updates (upserts) a batch of stop time logs in the database and triggers a PostgreSQL notification.
     *
     * @param stopTimeLogs The list of [StopTimeLog] items to upsert.
     * @param module The module name or payload to send along with the database notification channel.
     */
    suspend fun upsertStopTimeLogs(stopTimeLogs: List<StopTimeLog>, module: String) = suspendTransaction(db = database) {
        //Prevents transaction fails because of duplicates in GTFS-RT feeds
        val unique = stopTimeLogs
            .associateBy { Triple(it.tripId, it.startDate, it.stopSequence) }
            .values

        unique.chunked(500).forEach { chunk ->
            StopTimeLogTable.batchUpsert(chunk, shouldReturnGeneratedValues = false) { log ->
                this[StopTimeLogTable.tripId] = log.tripId
                this[StopTimeLogTable.startDate] = log.startDate
                this[StopTimeLogTable.routeId] = log.routeId
                this[StopTimeLogTable.tripScheduleRelationship] = log.tripScheduleRelationship
                this[StopTimeLogTable.stopSequence] = log.stopSequence
                this[StopTimeLogTable.stopId] = log.stopId
                this[StopTimeLogTable.stopScheduleRelationship] = log.stopScheduleRelationship
                this[StopTimeLogTable.arrivalTime] = log.arrivalTime
                this[StopTimeLogTable.arrivalDelay] = log.arrivalDelay
                this[StopTimeLogTable.departureTime] = log.departureTime
                this[StopTimeLogTable.departureDelay] = log.departureDelay
                this[StopTimeLogTable.vehicleLabel] = log.vehicleLabel
                this[StopTimeLogTable.vehicleLicensePlate] = log.vehicleLicensePlate
                this[StopTimeLogTable.timestamp] = log.timestamp
            }
        }

        notify(StopTimeLogTable.tableName, module)
    }

    /**
     * Deletes any [StopTimeLogTable] row older than given timestamp.
     */
    suspend fun deleteOlderStopTimeLogs(timestamp: Instant) = suspendTransaction(db = database) {
        StopTimeLogTable.deleteWhere { StopTimeLogTable.timestamp less timestamp }
    }

    /**
     * Delete any [VehiclePositionLogTable] row older than given timestamp.
     */
    suspend fun deleteOlderVehiclePositionLogs(timestamp: Instant) = suspendTransaction(db = database) {
        VehiclePositionLogTable.deleteWhere { VehiclePositionLogTable.timestamp less timestamp }
    }

    /**
     *  Gets partition names for given table.
     *
     *  @param tableName The name of the table the partitions should correspond to.
     *  @return A list of partition names
     */
    suspend fun getPartitionNames(tableName: String): List<String> = suspendTransaction(db = database) {
        val result = mutableListOf<String>()

        exec(
            stmt = "SELECT relid::text FROM pg_partition_tree(?::regclass) WHERE isleaf IS TRUE;",
            args = listOf(TextColumnType() to tableName)
        ) { rs ->
            while (rs.next()) {
                result += rs.getString("relid")
            }
        }

        result
    }

    /**
     * Sends an asynchronous PostgreSQL NOTIFY signal on the specified channel with an optional message.
     *
     * Implements: DB003
     *
     * @param channel The name of the PostgreSQL notification channel.
     * @param message An optional message or payload to include with the notification.
     */
    fun JdbcTransaction.notify(channel: String, message: String = "") {
        exec("NOTIFY $channel, '$message'")
    }
}