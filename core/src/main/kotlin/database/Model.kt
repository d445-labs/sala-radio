package com.d445labs.salaradio.database

data class GeoPoint(val longitude: Double, val latitude: Double) {
    override fun toString(): String = "POINT($longitude $latitude)"

    companion object {
        fun fromWkt(wkt: String): GeoPoint {
            val cleaned = wkt.removePrefix("POINT(").removeSuffix(")").trim()
            val parts = cleaned.split("\\s+".toRegex())
            return GeoPoint(parts[0].toDouble(), parts[1].toDouble())
        }
    }
}