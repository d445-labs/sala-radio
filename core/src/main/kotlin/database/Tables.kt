package com.d445labs.salaradio.database

import org.jetbrains.exposed.v1.core.Table
import org.jetbrains.exposed.v1.datetime.date
import org.jetbrains.exposed.v1.datetime.timestamp

val tables = listOf(VehiclePositionLogTable, StopTimeLogTable) + gtfsStaticTables

object VehiclePositionLogTable : Table("vehicle_position_log") {
    val id = integer("id").autoIncrement()
    val vehicleLabel = varchar("vehicle_label", 255)
    val vehicleLicensePlate = varchar("vehicle_license_plate", 64)
    val position = geographyPoint("position")
    val odometer = double("odometer")
    val tripId = varchar("trip_id", 255).nullable()
    val tripStartDate = date("trip_start_date").nullable()
    val tripRouteId = varchar("trip_route_id", 255).nullable()
    val tripDirectionId = bool("trip_direction_id").nullable()
    val currentStopSequence = short("current_stop_sequence").nullable()
    val stopId = varchar("stop_id", 255).nullable()
    val currentStatus = varchar("current_status", 255).nullable()
    val occupancyStatus = varchar("occupancy_status", 255).nullable()
    val timestamp = utcInstant("timestamp")
}

object StopTimeLogTable : Table("stop_time_log") {
    val tripId = varchar("trip_id", 255)
    val startDate = date("start_date")
    val routeId = varchar("route_id", 100)
    val tripScheduleRelationship = varchar("trip_schedule_relation", 20)
    val stopSequence = short("stop_sequence")
    val stopId = varchar("stop_id", 100)
    val stopScheduleRelationship = varchar("stop_schedule_relation", 20)
    val arrivalTime = integer("arrival_time").nullable()
    val arrivalDelay = integer("arrival_delay").nullable()
    val departureTime = integer("departure_time").nullable()
    val departureDelay = integer("departure_delay").nullable()
    val vehicleLabel = varchar("vehicle_label", 64).nullable()
    val vehicleLicensePlate = varchar("vehicle_license_plate", 64).nullable()
    val timestamp = utcInstant("timestamp")

    override val primaryKey = PrimaryKey(tripId, startDate, stopSequence)
}