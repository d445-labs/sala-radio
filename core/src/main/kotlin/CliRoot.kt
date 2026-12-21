package com.d445labs.salaradio

import io.ktor.resources.Resource
import kotlinx.datetime.LocalDate
import kotlinx.serialization.Serializable
import kotlin.reflect.KClass

val KClass<*>.pathSegment: String
    get() = java.getAnnotation(Resource::class.java)?.path?.removePrefix("/")
        ?: error("Class $simpleName is not annotated with @Resource")

@Serializable
@Resource("/cli")
class CliRoot {
    @Serializable
    @Resource("vehicle-position")
    class VehiclePosition(val parent: CliRoot = CliRoot()) {
        @Serializable
        @Resource("start")
        class Start(val parent: VehiclePosition = VehiclePosition())

        @Serializable
        @Resource("kill")
        class Kill(val parent: VehiclePosition = VehiclePosition(), val cause: String = "Interrupted by user")
    }
    @Serializable
    @Resource("trip-update")
    class TripUpdate(val parent: CliRoot = CliRoot()) {
        @Serializable
        @Resource("start")
        class Start(val parent: TripUpdate = TripUpdate())

        @Serializable
        @Resource("kill")
        class Kill(val parent: TripUpdate = TripUpdate(), val cause: String = "Interrupted by user")
    }
    @Serializable
    @Resource("gtfs-static")
    class GtfsStatic(val parent: CliRoot = CliRoot()) {
        @Serializable
        @Resource("ingest")
        class Ingest(val parent: GtfsStatic = GtfsStatic(), val startDate: LocalDate, val days: Int)
    }

    @Serializable
    @Resource("migration-center")
    class Migration(val parent: CliRoot = CliRoot()) {
        @Serializable
        @Resource("validate")
        class Validate(val parent: Migration = Migration())

        @Serializable
        @Resource("generate-script")
        class GenerateScript(val parent: Migration = Migration(), val version: String, val description: String)

        @Serializable
        @Resource("migrate")
        class Migrate(val parent: Migration = Migration())
    }
    @Serializable
    @Resource("garbage-collector")
    class Garbage(val parent: CliRoot = CliRoot()) {
        @Serializable
        @Resource("collect")
        class Collect(val parent: Garbage = Garbage())
    }
}