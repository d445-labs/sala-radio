package services

import com.d445labs.salaradio.database.Repository
import com.d445labs.salaradio.network.GtfsRtDownloader
import com.d445labs.salaradio.parser.GtfsRtParser
import com.d445labs.salaradio.parser.StopTimeLog
import com.d445labs.salaradio.parser.VehiclePositionLog
import com.d445labs.salaradio.services.GtfsIngestionService
import com.google.transit.realtime.GtfsRealtime
import io.mockk.*
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import kotlin.time.Duration.Companion.seconds

/**
 * GtfsIngestionService logic is tested here, mock is used to simulate the execution of http and database calls.
 *
 * No database setup is necessary for this.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class GtfsIngestionServiceTest {
    private val mockDownloader = mockk<GtfsRtDownloader>()
    private val mockParser = mockk<GtfsRtParser>()
    private val mockRepository = mockk<Repository>(relaxed = true)
    private val mockUrl = "https://example.com/gtfs-rt"

    @BeforeEach
    fun setup() {
        clearMocks(mockDownloader, mockParser, mockRepository)
    }

    @Test
    fun `startVehiclePositionIngestion download and insert data at first tick`() = runTest {
        val mockFeedData = GtfsRealtime.FeedMessage.getDefaultInstance()
        val mockParsedData = listOf(mockk<VehiclePositionLog>())

        coEvery {
            mockDownloader.downloadAndFilterNew(any(), "vehicle_position")
        } returns mockFeedData

        every {
            mockParser.parseVehiclePosition(mockFeedData)
        } returns mockParsedData

        val service = GtfsIngestionService(
            scope = backgroundScope,
            tripUpdateUrl = mockUrl,
            vehiclePositionUrl = mockUrl,
            gtfsRtDownloader = mockDownloader,
            databaseRepository = mockRepository,
            gtfsRtParser = mockParser
        )

        service.startVehiclePositionIngestion()
        runCurrent()

        coVerify(exactly = 1) { mockDownloader.downloadAndFilterNew(mockUrl, "vehicle_position") }
        verify(exactly = 1) { mockParser.parseVehiclePosition(mockFeedData) }
        coVerify(exactly = 1) {
            mockRepository.insertVehiclePositionLog(
                mockParsedData,
                GtfsIngestionService::class.simpleName!!
            )
        }
    }

    @Test
    fun `VehiclePosition loop executes second ingestion after 30 seconds`() = runTest {
        coEvery { mockDownloader.downloadAndFilterNew(any(), any()) } returns null

        val service = GtfsIngestionService(
            scope = backgroundScope,
            tripUpdateUrl = mockUrl,
            vehiclePositionUrl = mockUrl,
            gtfsRtDownloader = mockDownloader,
            databaseRepository = mockRepository,
            gtfsRtParser = mockParser
        )

        service.startVehiclePositionIngestion()
        runCurrent()

        advanceTimeBy(30.seconds)
        runCurrent()

        coVerify(exactly = 2) { mockDownloader.downloadAndFilterNew(any(), any()) }
    }

    @Test
    fun `killVehiclePositionIngestion stops the job execution`() = runTest {
        coEvery { mockDownloader.downloadAndFilterNew(any(), any()) } returns null

        val service = GtfsIngestionService(
            scope = backgroundScope,
            tripUpdateUrl = mockUrl,
            vehiclePositionUrl = mockUrl,
            gtfsRtDownloader = mockDownloader,
            databaseRepository = mockRepository,
            gtfsRtParser = mockParser
        )

        service.startVehiclePositionIngestion()
        runCurrent()

        service.killVehiclePositionIngestion("Testing cancellation")

        advanceTimeBy(60.seconds)
        runCurrent()

        coVerify(exactly = 1) { mockDownloader.downloadAndFilterNew(any(), any()) }
    }

    @Test
    fun `startTripUpdateIngestion download and insert data at first tick`() = runTest {
        val mockFeedData = GtfsRealtime.FeedMessage.getDefaultInstance()
        val mockParsedData = listOf(mockk<StopTimeLog>())

        coEvery {
            mockDownloader.downloadAndFilterNew(any(), "trip_update")
        } returns mockFeedData

        every {
            mockParser.parseTripUpdates(mockFeedData)
        } returns mockParsedData

        val service = GtfsIngestionService(
            scope = backgroundScope,
            tripUpdateUrl = mockUrl,
            vehiclePositionUrl = mockUrl,
            gtfsRtDownloader = mockDownloader,
            databaseRepository = mockRepository,
            gtfsRtParser = mockParser
        )

        service.startTripUpdateIngestion()
        runCurrent()

        coVerify(exactly = 1) { mockDownloader.downloadAndFilterNew(mockUrl, "trip_update") }
        verify(exactly = 1) { mockParser.parseTripUpdates(mockFeedData) }
        coVerify(exactly = 1) {
            mockRepository.upsertStopTimeLogs(
                mockParsedData, GtfsIngestionService::class.simpleName!!
            )
        }
    }

    @Test
    fun `TripUpdate loop executes second ingestion after 30 seconds`() = runTest {
        coEvery { mockDownloader.downloadAndFilterNew(any(), any()) } returns null

        val service = GtfsIngestionService(
            scope = backgroundScope,
            tripUpdateUrl = mockUrl,
            vehiclePositionUrl = mockUrl,
            gtfsRtDownloader = mockDownloader,
            databaseRepository = mockRepository,
            gtfsRtParser = mockParser
        )

        service.startTripUpdateIngestion()
        runCurrent()

        advanceTimeBy(30.seconds)
        runCurrent()

        coVerify(exactly = 2) { mockDownloader.downloadAndFilterNew(any(), any()) }
    }

    @Test
    fun `killTripUpdateIngestion stops the job execution`() = runTest {
        coEvery { mockDownloader.downloadAndFilterNew(any(), any()) } returns null

        val service = GtfsIngestionService(
            scope = backgroundScope,
            tripUpdateUrl = mockUrl,
            vehiclePositionUrl = mockUrl,
            gtfsRtDownloader = mockDownloader,
            databaseRepository = mockRepository,
            gtfsRtParser = mockParser
        )

        service.startTripUpdateIngestion()
        runCurrent()

        service.killTripUpdateIngestion("Testing cancellation")

        advanceTimeBy(60.seconds)
        runCurrent()

        coVerify(exactly = 1) { mockDownloader.downloadAndFilterNew(any(), any()) }
    }
}