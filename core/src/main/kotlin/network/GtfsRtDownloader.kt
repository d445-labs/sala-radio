package com.d445labs.salaradio.network

import com.google.transit.realtime.GtfsRealtime
import io.ktor.client.HttpClient
import io.ktor.client.request.prepareGet
import io.ktor.client.statement.bodyAsBytes
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.isSuccess
import io.ktor.utils.io.jvm.javaio.toInputStream
import org.slf4j.LoggerFactory
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlin.concurrent.atomics.AtomicLong
import kotlin.concurrent.atomics.ExperimentalAtomicApi
import kotlin.time.Instant

/**
 * Downloads and manages GTFS Realtime feeds from a given URL, with support for filtering and saving new feeds.
 *
 * @property outputDir The target directory where downloaded feed files are saved.
 */
class GtfsRtDownloader(
    private val outputDir: File,
    private val client: HttpClient
) {
    private val logger = LoggerFactory.getLogger(GtfsRtDownloader::class.java)

    @OptIn(ExperimentalAtomicApi::class)
    private val lastTimestamps = ConcurrentHashMap<String, AtomicLong>()

    init {
        if (!outputDir.exists()) {
            outputDir.mkdirs()
            logger.info("Output folder created: {}", outputDir.absolutePath)
        }
    }

    /**
     * Downloads a GTFS Realtime feed from the specified URL and parses it into a [GtfsRealtime.FeedMessage].
     *
     * @param url The URL endpoint of the GTFS Realtime feed.
     * @return The parsed [GtfsRealtime.FeedMessage].
     * @throws IllegalStateException If the HTTP response status is not successful.
     */
    suspend fun download(url: String): GtfsRealtime.FeedMessage {
        return client.prepareGet(url).execute { response ->
            if (!response.status.isSuccess()) throw IllegalStateException("HTTP error ${response.status}")
            GtfsRealtime.FeedMessage.parseFrom(response.bodyAsChannel().toInputStream())
        }
    }

    /**
     * Downloads a GTFS Realtime feed, checks if its timestamp is newer than the previously recorded one,
     * and saves it as a protobuf file if it is new.
     *
     * Implements: RTIS007
     *
     * @param url The URL endpoint of the GTFS Realtime feed.
     * @param filePrefix The prefix used for naming the saved protobuf file.
     * @return The parsed [GtfsRealtime.FeedMessage] if a new feed was detected and saved, or `null` otherwise.
     * @throws IllegalStateException If the HTTP response status is not successful.
     */
    @OptIn(ExperimentalAtomicApi::class)
    suspend fun downloadAndFilterNew(url: String, filePrefix: String): GtfsRealtime.FeedMessage? {
        return client.prepareGet(url).execute { response ->
            if (!response.status.isSuccess()) throw IllegalStateException("HTTP error ${response.status}")

            val bytes = response.bodyAsBytes()

            val feedMessage = GtfsRealtime.FeedMessage.parseFrom(bytes)
            val currentTimestamp = feedMessage.header.timestamp

            val atomicTimestamp = lastTimestamps.getOrPut(url) { AtomicLong(0L) }

            // Only updates atomically if currentTimestamp > previousTimestamp
            var previousTimestamp: Long
            var updated: Boolean
            do {
                previousTimestamp = atomicTimestamp.load()
                if (currentTimestamp <= previousTimestamp) break
                updated = atomicTimestamp.compareAndSet(previousTimestamp, currentTimestamp)
            } while (!updated)

            if (currentTimestamp > previousTimestamp) {
                val instant = Instant.fromEpochSeconds(currentTimestamp)
                    .toString()
                    .removeSuffix("Z")
                    .substringBefore(".")
                    .replace("-", "")
                    .replace(":", "") + "Z"

                val fileToSave = File(outputDir, "${filePrefix}_$instant.pb")
                fileToSave.writeBytes(bytes)
                logger.info("New file {} saved", fileToSave.name)
                feedMessage
            } else {
                logger.info("Feed not updated")
                null
            }
        }
    }
}