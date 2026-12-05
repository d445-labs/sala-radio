package com.d445labs.salaradio.parser

import kotlinx.datetime.LocalDate
import kotlin.time.Instant

data class VehiclePositionLog(
    val vehicleLabel: String,
    val vehicleLicensePlate: String,
    val latitude: Double,
    val longitude: Double,
    val odometer: Double,
    val tripId: String?,
    val tripStartDate: LocalDate?,
    val tripRouteId: String?,
    val tripDirectionId: Boolean?,
    val currentStopSequence: Short?,
    val stopId: String?,
    val currentStatus: String?,
    val occupancyStatus: String?,
    val timestamp: Instant
)