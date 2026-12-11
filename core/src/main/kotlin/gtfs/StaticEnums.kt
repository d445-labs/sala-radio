package com.d445labs.salaradio.gtfs

enum class StopLocationType {
    STOP,
    STATION,
    ENTRANCE_EXIT,
    GENERIC_NODE,
    BOARDING_AREA
}

enum class RouteType {
    TRAM,
    SUBWAY,
    RAIL,
    BUS,
    FERRY,
    CABLE_TRAM,
    AERIAL_LIFT,
    FUNICULAR,
    TROLLEYBUS,
    MONORAIL
}

enum class TripWheelchairAccessible {
    NO_INFO,
    ACCESSIBLE,
    NOT_ACCESSIBLE
}

enum class TripBikesAllowed {
    NO_INFO,
    ALLOWED,
    NOT_ALLOWED
}

enum class StopTimesPickupType {
    REGULARLY_SCHEDULED,
    NO_PICKUP,
    PHONE_AGENCY,
    COORDINATE_WITH_DRIVER
}

enum class StopTimesDropOffType {
    REGULARLY_SCHEDULED,
    NO_DROP_OFF,
    PHONE_AGENCY,
    COORDINATE_WITH_DRIVER
}