package services

import com.d445labs.salaradio.database.Repository
import com.d445labs.salaradio.database.StopTimeLogTable
import com.d445labs.salaradio.database.VehiclePositionLogTable
import com.d445labs.salaradio.parser.StopTimeLog
import com.d445labs.salaradio.parser.VehiclePositionLog
import com.d445labs.salaradio.services.GarbageCollectorService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.datetime.LocalDate
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.SchemaUtils
import org.jetbrains.exposed.v1.jdbc.select
import org.jetbrains.exposed.v1.jdbc.transactions.suspendTransaction
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.io.TempDir
import org.testcontainers.containers.PostgreSQLContainer
import org.testcontainers.junit.jupiter.Container
import org.testcontainers.junit.jupiter.Testcontainers
import org.testcontainers.utility.DockerImageName
import java.io.File
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.minutes

@Testcontainers
class GarbageCollectorServiceTest {
    companion object {
        @Container
        val postgres = PostgreSQLContainer(
            DockerImageName.parse("postgis/postgis:16-3.5-alpine")
                .asCompatibleSubstituteFor("postgres")
        ).apply {
            withDatabaseName("test_db")
            withUsername("test_user")
            withPassword("test_pass")
        }

        /**
         * Clears and re-initializes the database schema before running the entire test suite,
         * ensuring the clean and isolated environment needed by the test suite.
         */
        @JvmStatic
        @BeforeAll
        fun clearDatabase() {
            val database = Database.connect(
                url = postgres.jdbcUrl,
                user = postgres.username,
                password = postgres.password,
                driver = "org.postgresql.Driver"
            )

            transaction(database) {
                exec("DROP SCHEMA public CASCADE;")
                exec("CREATE SCHEMA public;")

                exec("CREATE EXTENSION IF NOT EXISTS postgis;")
                exec("CREATE EXTENSION IF NOT EXISTS postgis_topology;")

                SchemaUtils.create(StopTimeLogTable)
                SchemaUtils.create(VehiclePositionLogTable)
            }
        }
    }

    @TempDir
    private lateinit var tempDir: File

    private lateinit var database: Database
    private lateinit var repository: Repository
    private lateinit var garbageCollectorService: GarbageCollectorService

    @BeforeEach
    fun initRepository() {
        val database = Database.connect(
            url = postgres.jdbcUrl,
            user = postgres.username,
            password = postgres.password,
            driver = "org.postgresql.Driver"
        )

        this.database = database
        repository = Repository(database)
        garbageCollectorService = GarbageCollectorService(
            protobufDir = File(tempDir, "protobuf"),
            repository = repository
        )
    }

    @Test
    fun `delete only pb files older than given timestamp`() = runTest {
        val now = Clock.System.now()

        val offsets = listOf((-4).minutes, 0.minutes, 4.minutes)
        val folder = File(tempDir, "protobuf")
        folder.mkdirs()

        val files = offsets.map { offset ->
            val instant = (now + offset - GarbageCollectorService.PROTOBUF_TTL.days)
                .toString()
                .removeSuffix("Z")
                .substringBefore(".")
                .replace("-", "")
                .replace(":", "") + "Z"

            File(folder, "testfile_$instant.pb")
        }

        withContext(Dispatchers.IO) {
            files.forEach { file -> file.createNewFile() }
        }

        garbageCollectorService.collect()

        assertFalse(files[0].exists(), "File should have been deleted")
        assertTrue(files[1].exists(), "File should not have been deleted")
        assertTrue(files[2].exists(), "File should not have been deleted")
    }

    @Test
    fun `delete only StopTimeLog row older than given timestamp`() = runTest {
        val now = Clock.System.now()

        val offsets = listOf((-4).minutes, 0.minutes, 4.minutes)

        val stopTimes = offsets.mapIndexed { index, offset ->
            val timestamp = now + offset - GarbageCollectorService.STOP_TIME_TTL.days

            StopTimeLog(
                tripId = "trip_123456",
                startDate = LocalDate(2026, 6, 26),
                routeId = "route_A",
                tripScheduleRelationship = "SCHEDULED",
                stopSequence = (index + 1).toShort(),
                stopId = "stop_789",
                stopScheduleRelationship = "SCHEDULED",
                arrivalTime = 36_900,
                arrivalDelay = 120,
                departureTime = 36_960,
                departureDelay = 150,
                vehicleLabel = "Bus 42",
                vehicleLicensePlate = "AB123CD",
                timestamp = timestamp
            )
        }

        withContext(Dispatchers.IO) {
            repository.upsertStopTimeLogs(stopTimes, "test")
        }

        garbageCollectorService.collect()

        suspendTransaction(database) {
            StopTimeLogTable.select(StopTimeLogTable.timestamp).forEach { stopTime ->
                assertTrue(
                    stopTime[StopTimeLogTable.timestamp] > now - GarbageCollectorService.STOP_TIME_TTL.days,
                    "Older data are still present in database"
                )
            }
        }
    }

    @Test
    fun `delete only VehiclePositionLog row older than given timestamp`() = runTest {
        val now = Clock.System.now()

        val offsets = listOf((-4).minutes, 0.minutes, 4.minutes)

        val vehiclePositions = offsets.mapIndexed { index, offset ->
            val timestamp = now + offset - GarbageCollectorService.VEHICLE_POSITION_TTL.days

            VehiclePositionLog(
                vehicleLabel = "15321",
                vehicleLicensePlate = "EV708EW",
                latitude = 43.784400939941406,
                longitude = 11.271271705627441,
                odometer = 4132.0,
                tripId = "50562-10",
                tripStartDate = LocalDate(2026,10,21),
                tripRouteId = "467",
                tripDirectionId = false,
                currentStopSequence = (index + 7).toShort(),
                stopId = "139700",
                currentStatus = "IN_TRANSIT_TO",
                occupancyStatus = null,
                timestamp = timestamp
            )
        }

        withContext(Dispatchers.IO) {
            repository.insertVehiclePositionLog(vehiclePositions, "test")
        }

        garbageCollectorService.collect()

        suspendTransaction(database) {
            VehiclePositionLogTable.select(VehiclePositionLogTable.timestamp).forEach { vehiclePosition ->
                assertTrue(
                    vehiclePosition[VehiclePositionLogTable.timestamp] > now - GarbageCollectorService.VEHICLE_POSITION_TTL.days,
                    "Older data are still present in database"
                )
            }
        }
    }
}