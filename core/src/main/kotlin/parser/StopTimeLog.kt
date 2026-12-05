package com.d445labs.salaradio.parser

import kotlinx.datetime.LocalDate
import kotlin.time.Instant

data class StopTimeLog(
    val tripId: String,
    val startDate: LocalDate,
    val routeId: String,
    val tripScheduleRelationship: String,
    val stopSequence: Short,
    val stopId: String,
    val stopScheduleRelationship: String,
    val arrivalTime: Int?,
    val arrivalDelay: Int?,
    val departureTime: Int?,
    val departureDelay: Int?,
    val vehicleLabel: String?,
    val vehicleLicensePlate: String?,
    val timestamp: Instant
)