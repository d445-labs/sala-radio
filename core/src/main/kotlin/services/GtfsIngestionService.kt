package com.d445labs.salaradio.services

import com.d445labs.salaradio.database.Repository
import com.d445labs.salaradio.network.GtfsRtDownloader
import com.d445labs.salaradio.parser.GtfsRtParser
import io.ktor.utils.io.CancellationException
import kotlinx.coroutines.*
import org.slf4j.LoggerFactory
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

/**
 * Service responsible for periodically downloading, parsing, and ingesting GTFS Realtime
 * vehicle positions and trip updates into the database.
 *
 * Implements: RTIS001, RTIS002, RTIS003, RTIS004, RTIS005, RTIS006
 *
 * @param scope The [CoroutineScope] used to launch background ingestion jobs.
 * @param vehiclePositionUrl The URL endpoint for the vehicle position GTFS-RT feed.
 * @param tripUpdateUrl The URL endpoint for the trip update GTFS-RT feed.
 * @param gtfsRtDownloader The downloader used to fetch feed data.
 * @param databaseRepository The repository used to persist parsed data.
 * @param gtfsRtParser The parser used to convert raw feed messages into domain models.
 */
class GtfsIngestionService(
    scope: CoroutineScope,
    vehiclePositionUrl: String,
    tripUpdateUrl: String,
    gtfsRtDownloader: GtfsRtDownloader,
    databaseRepository: Repository,
    gtfsRtParser: GtfsRtParser
) {
    private val logger = LoggerFactory.getLogger(GtfsIngestionService::class.java)

    private val vehiclePositionIngestion = scope.launch(start = CoroutineStart.LAZY) {
        val repeatInterval = 30.seconds

        val timeSource = TimeSource.Monotonic
        var nextTarget = timeSource.markNow()

        while (isActive) {
            nextTarget += repeatInterval

            try {
                val feed = gtfsRtDownloader.downloadAndFilterNew(vehiclePositionUrl, filePrefix = "vehicle_position")
                if (feed != null) {
                    val parsed = gtfsRtParser.parseVehiclePosition(feed)
                    databaseRepository.insertVehiclePositionLog(
                        parsed,
                        GtfsIngestionService::class.simpleName ?: ""
                    )
                    logger.info("Vehicle position updated")
                } else {
                    logger.warn("Vehicle position not updated because old data were found")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logger.error("Failed to update vehicle position", e)
            }

            while (nextTarget < timeSource.markNow()) {
                nextTarget += repeatInterval
            }

            delay(nextTarget - timeSource.markNow())
        }
    }

    /**
     * Starts the lazy background coroutine job for ingesting vehicle position updates.
     */
    fun startVehiclePositionIngestion() {
        vehiclePositionIngestion.start()
    }

    /**
     * Cancels the vehicle position ingestion job with a specified [cause].
     *
     * @param cause The reason or description for cancelling the job.
     */
    fun killVehiclePositionIngestion(cause: String) {
        vehiclePositionIngestion.cancel(cause)
    }

    private val tripUpdateIngestion = scope.launch(start = CoroutineStart.LAZY) {
        val repeatInterval = 30.seconds

        val timeSource = TimeSource.Monotonic
        var nextTarget = timeSource.markNow()

        while (isActive) {
            nextTarget += repeatInterval

            try {
                val feed = gtfsRtDownloader.downloadAndFilterNew(tripUpdateUrl, filePrefix = "trip_update")
                if (feed != null) {
                    val parsed = gtfsRtParser.parseTripUpdates(feed)
                    databaseRepository.upsertStopTimeLogs(
                        parsed,
                        GtfsIngestionService::class.simpleName ?: ""
                    )
                    logger.info("TripUpdate updated")
                } else {
                    logger.warn("TripUpdate not updated because old data were found")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logger.error("Failed to update TripUpdate", e)
            }

            while (nextTarget < timeSource.markNow()) {
                nextTarget += repeatInterval
            }

            delay(nextTarget - timeSource.markNow())
        }
    }

    /**
     * Starts the lazy background coroutine job for ingesting trip updates.
     */
    fun startTripUpdateIngestion() {
        tripUpdateIngestion.start()
    }

    /**
     * Cancels the trip update ingestion job with a specified [cause].
     *
     * @param cause The reason or description for cancelling the job.
     */
    fun killTripUpdateIngestion(cause: String) {
        tripUpdateIngestion.cancel(cause)
    }
}