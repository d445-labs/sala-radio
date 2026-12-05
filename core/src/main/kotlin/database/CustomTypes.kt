package com.d445labs.salaradio.database

import org.jetbrains.exposed.v1.core.Column
import org.jetbrains.exposed.v1.core.ColumnType
import org.jetbrains.exposed.v1.core.Table
import org.jetbrains.exposed.v1.datetime.timestampWithTimeZone
import org.postgresql.util.PGobject
import java.time.ZoneOffset
import kotlin.time.Instant
import kotlin.time.toJavaInstant
import kotlin.time.toKotlinInstant

/**
 * This type is used to store a Point inside PostGIS database
 */
class GeographyPointColumnType : ColumnType<GeoPoint>() {
    override fun sqlType() = "GEOGRAPHY(Point, 4326)"

    override fun valueFromDB(value: Any): GeoPoint {
        val wktString = when (value) {
            is PGobject -> value.value ?: throw IllegalArgumentException("Null PGObject")
            else -> value.toString()
        }
        return GeoPoint.fromWkt(wktString)
    }

    override fun notNullValueToDB(value: GeoPoint): Any {
        return PGobject().apply {
            type = "geography"
            this.value = value.toString()
        }
    }
}

fun Table.geographyPoint(name: String): Column<GeoPoint> = registerColumn(name, GeographyPointColumnType())

fun Table.utcInstant(name: String): Column<Instant> = timestampWithTimeZone(name).transform(
    unwrap = { it.toJavaInstant().atOffset(ZoneOffset.UTC) },
    wrap = { it.toInstant().toKotlinInstant() }
)