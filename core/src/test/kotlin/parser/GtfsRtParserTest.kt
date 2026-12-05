package parser

import com.d445labs.salaradio.network.GtfsRtDownloader
import com.d445labs.salaradio.parser.GtfsRtParser
import com.d445labs.salaradio.parser.StopTimeLog
import com.d445labs.salaradio.parser.VehiclePositionLog
import io.ktor.client.HttpClient
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.fail
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.assertTrue

class GtfsRtParserTest {
    @Test
    fun `should parse vehiclePosition data correctly`(@TempDir tempDir: File) = runTest {
        val routeId = "497"
        val url = "https://regionetoscana.smartregion.toscana.it/mobility/artifacts/gtfs-rt/vehicle-positions"

        val client = HttpClient()
        val gtfsRtDownloader = GtfsRtDownloader(tempDir, client)
        val parser = GtfsRtParser()

        val feedMessage = gtfsRtDownloader.downloadAndFilterNew(url, "vehicle-position")
            ?: fail { "Could not download GTFS-RT file" }

        println("size: ${feedMessage.entityList.size}")
        println("vp size: ${feedMessage.entityList.filter { it.hasVehicle() && it.vehicle.trip.routeId == routeId }.size}")

        val logData = parser.parseVehiclePosition(feedMessage)

        client.close()

        assertTrue(logData.isNotEmpty(), "The dataset is empty")

        println(
            "%-10s | %-10s | %-10s | %-10s | %-10s | %-20s | %-20s | %-20s"
                .format("TRIP ID", "ROUTE", "DIRECTION", "STOP", "LABEL", "LATITUDE", "LONGITUDE", "ODOMETER")
        )
        println("-".repeat(70))

        logData
            .sortedWith(
                compareBy<VehiclePositionLog> { it.tripRouteId }
                    .thenBy { it.tripDirectionId }
                    .thenBy { it.currentStopSequence }
            )
            .forEach { log ->
                println(
                    "%-10s | %-10s | %-10s | %-10s | %-10s | %-20s | %-20s | %-20s".format(
                        log.tripId ?: "N/A",
                        log.tripRouteId ?: "N/A",
                        log.tripDirectionId?.toString() ?: "N/A",
                        log.currentStopSequence?.toString() ?: "N/A",
                        log.vehicleLabel,
                        log.latitude.toString(),
                        log.longitude.toString(),
                        log.odometer.toString()
                    )
                )
            }
    }

    @Test
    fun `should get TripUpdate data correctly`(@TempDir tempDir: File) = runTest {
        val routeId = "497"
        val url = "https://regionetoscana.smartregion.toscana.it/mobility/artifacts/gtfs-rt/trip-updates"

        val client = HttpClient()
        val gtfsRtDownloader = GtfsRtDownloader(tempDir, client)
        val parser = GtfsRtParser()

        val feedMessage = gtfsRtDownloader.download(url)
        val logData = parser.parseTripUpdates(feedMessage)

        client.close()

        assertTrue(logData.isNotEmpty(), "The dataset is empty")

        println(
            "%-10s | %-10s | %-10s | %-10s | %-20s | %-20s"
                .format("TRIP ID", "LABEL", "STOP ID", "STOP SQC", "TIME", "DELAY")
        )
        println("-".repeat(70))

        logData
            .filter { it.routeId == routeId }
            .sortedWith(
                compareBy<StopTimeLog> { it.vehicleLabel }
                    .thenBy { it.tripId }
                    .thenBy { it.stopSequence }
            )
            .forEach { log ->
                println(
                    "%-10s | %-10s | %-10s | %-10s | %-20s | %-10s".format(
                        log.tripId,
                        log.vehicleLabel,
                        log.stopId,
                        log.stopSequence,
                        log.arrivalTime?.toString() ?: log.departureTime?.toString() ?: "N/A",
                        log.arrivalDelay?.toString() ?: log.departureDelay?.toString() ?: "N/A"
                    )
                )
            }
    }
}