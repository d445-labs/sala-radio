package com.d445labs.salaradio.parser

import com.google.transit.realtime.GtfsRealtime
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlin.time.Instant

/**
 * Parses GTFS Realtime feed messages into domain log models.
 */
class GtfsRtParser {

    val dateFormat = LocalDate.Format { year(); monthNumber(); day() }

    /**
     * Parses vehicle position entities from a GTFS Realtime [feedMessage].
     *
     * @param feedMessage The [GtfsRealtime.FeedMessage] containing the GTFS-RT feed data.
     * @return A list of [VehiclePositionLog] instances extracted from the feed.
     */
    fun parseVehiclePosition(
        feedMessage: GtfsRealtime.FeedMessage
    ): List<VehiclePositionLog> {
        return feedMessage.entityList.asSequence()
            .filter { it.hasVehicle() }
            .map { it.vehicle }
            .map { vehiclePosition ->
                val tripId = if (vehiclePosition.hasTrip()) {
                    vehiclePosition.trip.tripId
                } else null
                val tripStartDate = if (vehiclePosition.hasTrip()) {
                    vehiclePosition.trip.startDate
                } else null
                val tripRouteId = if (vehiclePosition.hasTrip()) {
                    vehiclePosition.trip.routeId
                } else null
                val tripDirectionId = if (vehiclePosition.hasTrip()) {
                    vehiclePosition.trip.directionId
                } else null

                val vehicleLabel = vehiclePosition.vehicle.label
                val vehicleLicensePlate = vehiclePosition.vehicle.licensePlate

                val latitude = vehiclePosition.position.latitude.toDouble()
                val longitude = vehiclePosition.position.longitude.toDouble()
                val odometer = vehiclePosition.position.odometer

                val currentStopSequence = if (vehiclePosition.hasCurrentStopSequence()) {
                    vehiclePosition.currentStopSequence
                } else null
                val stopId = if (vehiclePosition.hasStopId()) {
                    vehiclePosition.stopId
                } else null
                val currentStatus = if (vehiclePosition.hasCurrentStatus()) {
                    vehiclePosition.currentStatus.name
                } else null
                val occupancyStatus = if (vehiclePosition.hasOccupancyStatus()) {
                    vehiclePosition.occupancyStatus.name
                } else null

                val timestamp = Instant.fromEpochSeconds(vehiclePosition.timestamp)

                VehiclePositionLog(
                    vehicleLabel = vehicleLabel,
                    vehicleLicensePlate = vehicleLicensePlate,
                    latitude = latitude,
                    longitude = longitude,
                    odometer = odometer,
                    tripId = tripId,
                    tripStartDate = tripStartDate?.let { dateFormat.parse(it) },
                    tripRouteId = tripRouteId,
                    tripDirectionId = tripDirectionId?.let { it == 1 },
                    currentStopSequence = currentStopSequence?.toShort(),
                    stopId = stopId,
                    currentStatus = currentStatus,
                    occupancyStatus = occupancyStatus,
                    timestamp = timestamp,
                )
            }
            .toList()
    }

    /**
     * Parses trip update entities (including stop time updates) from a GTFS Realtime [feedMessage].
     *
     * @param feedMessage The [GtfsRealtime.FeedMessage] containing the GTFS-RT feed data.
     * @return A list of [StopTimeLog] instances extracted from the feed.
     */
    fun parseTripUpdates(
        feedMessage: GtfsRealtime.FeedMessage
    ): List<StopTimeLog> {
        val timeZone = TimeZone.of("Europe/Rome")

        return feedMessage.entityList.asSequence()
            .filter { it.hasTripUpdate() }
            .map { it.tripUpdate }
            .flatMap { tripUpdate ->
                val tripId = tripUpdate.trip.tripId
                val startDate = dateFormat.parse(tripUpdate.trip.startDate)
                val routeId = tripUpdate.trip.routeId

                val tripScheduleRelationship = tripUpdate.trip.scheduleRelationship

                val vehicleLabel = tripUpdate.vehicle.label
                val vehicleLicensePlate = tripUpdate.vehicle.licensePlate
                val timestamp = tripUpdate.timestamp

                tripUpdate.stopTimeUpdateList.map { stopTimeUpdate ->
                    val stopScheduleRelationship = stopTimeUpdate.scheduleRelationship
                    val stopSequence = stopTimeUpdate.stopSequence
                    val stopId = stopTimeUpdate.stopId

                    val dateEpochSeconds = startDate.atStartOfDayIn(timeZone).epochSeconds

                    val arrivalTime = if (stopTimeUpdate.hasArrival() && stopTimeUpdate.arrival.hasTime()) {
                        stopTimeUpdate.arrival.time - dateEpochSeconds
                    } else null
                    val arrivalDelay = if (stopTimeUpdate.hasArrival() && stopTimeUpdate.arrival.hasDelay()) {
                        stopTimeUpdate.arrival.delay
                    } else null

                    val departureTime = if (stopTimeUpdate.hasDeparture() && stopTimeUpdate.departure.hasTime()) {
                        stopTimeUpdate.departure.time - dateEpochSeconds
                    } else null
                    val departureDelay = if (stopTimeUpdate.hasDeparture() && stopTimeUpdate.departure.hasDelay()) {
                        stopTimeUpdate.departure.delay
                    } else null

                    StopTimeLog(
                        tripId = tripId,
                        startDate = startDate,
                        routeId = routeId,
                        tripScheduleRelationship = tripScheduleRelationship.name,
                        stopSequence = stopSequence.toShort(),
                        stopId = stopId,
                        stopScheduleRelationship = stopScheduleRelationship.name,
                        arrivalTime = arrivalTime?.toInt(),
                        arrivalDelay = arrivalDelay,
                        departureTime = departureTime?.toInt(),
                        departureDelay = departureDelay,
                        vehicleLabel = vehicleLabel,
                        vehicleLicensePlate = vehicleLicensePlate,
                        timestamp = Instant.fromEpochSeconds(timestamp)
                    )
                }
            }
            .toList()
    }
}