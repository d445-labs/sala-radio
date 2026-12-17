package com.d445labs.salaradio.database

import com.d445labs.salaradio.gtfs.*
import org.jetbrains.exposed.v1.core.Table
import org.jetbrains.exposed.v1.datetime.date

val gtfsStaticTables = listOf(
    StaticAgencyTable, StaticStopsTable, StaticRoutesTable, StaticTripTable, StaticStopTimesTable,
    StaticShapesTable
)

object StaticAgencyTable : Table("static_agency") {
    val date = date("date")
    val id = varchar("id", 255)
    val name = varchar("name", 255)

    override val primaryKey = PrimaryKey(date, id)
}

object StaticStopsTable : Table("static_stops") {
    val date = date("date")
    val id = varchar("id", 255)
    val code = varchar("code", 255).nullable()
    val name = varchar("name", 255).nullable()
    val position = geographyPoint("position").nullable()
    val locationType = enumeration<StopLocationType>("location_type").nullable()
    val parentStation = varchar("parent_station", 255).nullable()

    override val primaryKey = PrimaryKey(date, id)
}

object StaticRoutesTable : Table("static_routes") {
    val date = date("date")
    val id = varchar("id", 255)
    val agency = varchar("agency", 255).nullable()
    val routeShortName = varchar("route_short_name", 255).nullable()
    val routeLongName = varchar("route_long_name", 255).nullable()
    val routeDesc = varchar("route_desc", 255).nullable()
    val routeType = enumeration("route_type", RouteType::class)
    val routeColor = char("route_color", 6).default("FFFFFF")
    val routeTextColor = char("route_text_color", 6).default("000000")

    override val primaryKey = PrimaryKey(date, id)
}

/**
 * Only trips valid for that specific date are accepted.
 */
object StaticTripTable : Table("static_trips") {
    val date = date("date")
    val id = varchar("id", 255)
    val routeId = varchar("route_id", 255)
    val tripHeadsign = varchar("trip_headsign", 255).nullable()
    val tripShortName = varchar("trip_short_name", 255).nullable()
    val directionId = bool("direction_id").nullable()
    val shapeId = varchar("shape_id", 255).nullable()
    val wheelchairAccessible = enumeration("wheelchair_accessible", TripWheelchairAccessible::class)
        .default(TripWheelchairAccessible.NO_INFO)
    val bikesAllowed = enumeration("bikes_allowed", TripBikesAllowed::class)
        .default(TripBikesAllowed.NO_INFO)

    override val primaryKey = PrimaryKey(date, id)
}

/**
 * Only stop times valid for that specific date are accepted.
 */
object StaticStopTimesTable : Table("static_stop_times") {
    val date = date("date")
    val tripId = varchar("trip_id", 255)
    val arrivalTime = integer("arrival_time").nullable()
    val departureTime = integer("departure_time").nullable()
    val stopId = varchar("stop_id", 255).nullable()
    val stopSequence = short("stop_sequence")
    val pickupType = enumeration("pickup_type", StopTimesPickupType::class).nullable()
    val dropOffType = enumeration("drop_off_type", StopTimesDropOffType::class).nullable()
    val shapeDistTravelled = float("shape_dist_travelled").nullable()

    override val primaryKey = PrimaryKey(date, tripId, stopSequence)
}

object StaticShapesTable : Table("static_shapes") {
    val date = date("date")
    val id = varchar("id", 255)
    val shapePoint = geographyPoint("shape_point")
    val shapePtSequence = integer("shape_pt_sequence")
    val shapeDistTravelled = float("shape_dist_travelled").nullable()

    override val primaryKey = PrimaryKey(date, id, shapePtSequence)
}