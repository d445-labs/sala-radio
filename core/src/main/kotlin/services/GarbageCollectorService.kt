package com.d445labs.salaradio.services

import com.d445labs.salaradio.database.Repository
import org.slf4j.LoggerFactory
import java.io.File
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days
import kotlin.time.Instant

/**
 * Class used to delete old data.
 *
 * Implements: GC001, GC002
 *
 * Will probably be deprecated in the future:
 *  - partman automatically drops old partitions
 *  - rt-dumps can be deleted by a cron-job outside the app
 */
class GarbageCollectorService(
    private val protobufDir: File,
    private val repository: Repository
) {
    private val logger = LoggerFactory.getLogger(GarbageCollectorService::class.java)

    suspend fun collect() {
        val now = Clock.System.now()

        deleteOldStopTimeLog(now - STOP_TIME_TTL.days)
        deleteOlderVehiclePositionLogs(now - VEHICLE_POSITION_TTL.days)
        deleteOlderProtobuf((now - PROTOBUF_TTL.days).epochSeconds)
    }

    private suspend fun deleteOldStopTimeLog(cutoffInstant: Instant) {
        repository.deleteOlderStopTimeLogs(cutoffInstant)
    }

    private suspend fun deleteOlderVehiclePositionLogs(cutoffInstant: Instant) {
        repository.deleteOlderVehiclePositionLogs(cutoffInstant)
    }

    /**
     * Deletes all saved .pb files whose timestamp in the filename is older than the specified [cutoffEpochSeconds].
     *
     * @param cutoffEpochSeconds The threshold time instant; files older than this will be deleted.
     * @return The number of successfully deleted files.
     */
    private fun deleteOlderProtobuf(cutoffEpochSeconds: Long): Int {
        if (!protobufDir.exists() || !protobufDir.isDirectory) return 0

        val cutoffInstant = Instant.fromEpochSeconds(cutoffEpochSeconds)

        val regex = Regex("_(\\d{8}T\\d{6}Z)\\.pb$")
        var deletedCount = 0

        protobufDir.listFiles { file -> file.isFile && file.name.endsWith(".pb") }?.forEach { file ->
            val match = regex.find(file.name)
            if (match != null) {
                try {
                    val raw = match.groupValues[1] // es: 20261105T114200Z

                    // Rebuild ISO8601 format (YYYY-MM-DDTHH:mm:ssZ)
                    val isoFormatted = "${raw.substring(0, 4)}-${raw.substring(4, 6)}-${raw.substring(6, 8)}T" +
                            "${raw.substring(9, 11)}:${raw.substring(11, 13)}:${raw.substring(13, 15)}Z"

                    val fileInstant = Instant.parse(isoFormatted)

                    if (fileInstant < cutoffInstant) {
                        if (file.delete()) {
                            deletedCount++
                            logger.info("Deleted old feed file: {}", file.name)
                        } else {
                            logger.warn("Failed to delete file: {}", file.name)
                        }
                    }
                } catch (e: Exception) {
                    logger.error("Could not parse timestamp from filename: {}", file.name, e)
                }
            }
        }

        return deletedCount
    }

    companion object {
        const val PROTOBUF_TTL = 14
        const val STOP_TIME_TTL = 7
        const val VEHICLE_POSITION_TTL = 7
    }
}