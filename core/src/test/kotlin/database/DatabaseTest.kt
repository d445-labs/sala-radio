package database

import com.d445labs.salaradio.database.*
import com.d445labs.salaradio.database.DatabaseConfig
import com.d445labs.salaradio.parser.GtfsRtParser
import com.google.transit.realtime.GtfsRealtime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.datetime.LocalDate
import org.jetbrains.exposed.v1.core.*
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.SchemaUtils
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.transactions.suspendTransaction
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import org.jetbrains.exposed.v1.jdbc.update
import org.junit.jupiter.api.*
import org.junit.jupiter.api.parallel.Execution
import org.junit.jupiter.api.parallel.ExecutionMode
import org.testcontainers.containers.PostgreSQLContainer
import org.testcontainers.junit.jupiter.Container
import org.testcontainers.junit.jupiter.Testcontainers
import org.testcontainers.utility.DockerImageName
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant
import kotlin.time.measureTime

/**
 * Tests database-related behavior.
 *
 * NOTE: These tests must NOT be run concurrently or in parallel to avoid unexpected behavior.
 */
@Testcontainers
@Execution(ExecutionMode.SAME_THREAD)
@TestMethodOrder(MethodOrderer.OrderAnnotation::class)
class DatabaseTest {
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
            }
        }
    }

    private lateinit var databaseProvider: DatabaseProvider
    private lateinit var database: Database

    @BeforeEach
    fun setUp() {
        val credentials = DatabaseCredentials(
            postgres.username,
            postgres.password
        )

        val dbConfig = DatabaseConfig(
            url = postgres.jdbcUrl,
            credentials = mapOf(DatabaseUser.ROOT to credentials),
            maximumPoolSize = 20
        )

        databaseProvider = DatabaseProvider(dbConfig)

        //Database is cleared before very test
        database = Database.connect(
            url = dbConfig.url,
            user = credentials.user,
            password = credentials.password,
            driver = "org.postgresql.Driver"
        )
    }

    /**
     * Verifies the correct creation of the `VehiclePositionLogTable` and the ability to insert
     * a record with PostGIS geographic coordinates via custom functions (`ST_GeographyFromText`).
     */
    @Test
    @Order(1)
    fun `create table vehicle-position test`() = runTest {
        withContext(Dispatchers.IO) {
            suspendTransaction(db = database) {
                assertDoesNotThrow(message = "Failed while creating table") {
                    SchemaUtils.create(VehiclePositionLogTable)
                }

                assertDoesNotThrow(message = "Failed while inserting first element") {
                    VehiclePositionLogTable.insert {
                        it[vehicleLabel] = "15308"
                        it[vehicleLicensePlate] = "EV461EW"
                        it[position] = GeoPoint(11.242716789245605, 43.77468490600586)
                        it[odometer] = 861.00
                        it[tripId] = "47684-4"
                        it[tripStartDate] = LocalDate(2026, 9, 20)
                        it[tripRouteId] = "483"
                        it[tripDirectionId] = false
                        it[currentStopSequence] = 4
                        it[stopId] = "140064"
                        it[currentStatus] = "IN_TRANSIT_TO"
                        it[occupancyStatus] = "MANY_SEATS_AVAILABLE"
                        it[timestamp] = Instant.fromEpochSeconds(1789881332)
                    }
                }
            }
        }
    }

    /**
     * Parses a real GTFS-RT protobuf file (`vehicle-positions.pb`) and tests the efficiency
     * and correctness of batch insertion via the repository.
     */
    @Test
    @Order(2)
    fun `test batch insert vehiclePosition`() = runTest {
        val inputStream = javaClass.classLoader.getResourceAsStream("vehicle-positions.pb")
        val feed = GtfsRealtime.FeedMessage.parseFrom(inputStream)

        println(Instant.fromEpochSeconds(feed.header.timestamp))

        val parsedData = GtfsRtParser().parseVehiclePosition(feed)

        val repository = Repository(database)

        val duration = measureTime {
            assertDoesNotThrow {
                repository.insertVehiclePositionLog(parsedData, "vp")
            }
        }

        println("Insert duration: $duration")
    }

    /**
     * Verifies the basic lifecycle of the `StopTimeLogTable`:
     * 1. Table creation.
     * 2. Initial record insertion.
     * 3. Expected failure on key violation (duplicate insertion).
     * 4. Correct update of the existing record.
     */
    @Test
    @Order(3)
    fun `test insert update stopTimeLog`() = runTest {
        suspendTransaction(db = database) {
            assertDoesNotThrow(message = "Failed while creating table") {
                SchemaUtils.create(StopTimeLogTable)
            }

            assertDoesNotThrow(message = "Failed while inserting first element") {
                StopTimeLogTable.insert {
                    it[StopTimeLogTable.tripId] = "6623-12"
                    it[StopTimeLogTable.startDate] = LocalDate(2026, 9, 26)
                    it[StopTimeLogTable.routeId] = "496"
                    it[StopTimeLogTable.tripScheduleRelationship] = "SCHEDULED"
                    it[StopTimeLogTable.stopSequence] = 6
                    it[StopTimeLogTable.stopId] = "140079"
                    it[StopTimeLogTable.stopScheduleRelationship] = "SCHEDULED"
                    it[StopTimeLogTable.arrivalTime] = 40896
                    it[StopTimeLogTable.arrivalDelay] = 56
                    it[StopTimeLogTable.vehicleLabel] = "10325"
                    it[StopTimeLogTable.vehicleLicensePlate] = "EX488JG"
                    it[StopTimeLogTable.timestamp] = Instant.fromEpochSeconds(1790414445)
                }
            }
        }


        suspendTransaction(db = database) {
            assertFails(message = "Did not fail while inserting element at same key") {
                StopTimeLogTable.insert {
                    it[StopTimeLogTable.tripId] = "6623-12"
                    it[StopTimeLogTable.startDate] = LocalDate(2026, 9, 26)
                    it[StopTimeLogTable.routeId] = "496"
                    it[StopTimeLogTable.tripScheduleRelationship] = "SCHEDULED"
                    it[StopTimeLogTable.stopSequence] = 6
                    it[StopTimeLogTable.stopId] = "140079"
                    it[StopTimeLogTable.stopScheduleRelationship] = "SCHEDULED"
                    it[StopTimeLogTable.arrivalTime] = 40896
                    it[StopTimeLogTable.arrivalDelay] = 56
                    it[StopTimeLogTable.vehicleLabel] = "10325"
                    it[StopTimeLogTable.vehicleLicensePlate] = "EX488JG"
                    it[StopTimeLogTable.timestamp] = Instant.fromEpochSeconds(1790414445)
                }
            }
        }

        suspendTransaction(db = database) {
            assertDoesNotThrow(message = "Failed while updating element at same key") {
                StopTimeLogTable.update({
                    (StopTimeLogTable.tripId eq "6623-12") and
                            (StopTimeLogTable.startDate eq LocalDate(2026, 9, 20)) and
                            (StopTimeLogTable.stopSequence eq 6)
                }) {
                    it[StopTimeLogTable.tripId] = "6623-12"
                    it[StopTimeLogTable.startDate] = LocalDate(2026, 9, 20)
                    it[StopTimeLogTable.routeId] = "496"
                    it[StopTimeLogTable.tripScheduleRelationship] = "SCHEDULED"
                    it[StopTimeLogTable.stopSequence] = 6
                    it[StopTimeLogTable.stopId] = "140079"
                    it[StopTimeLogTable.stopScheduleRelationship] = "SCHEDULED"
                    it[StopTimeLogTable.arrivalTime] = 40896
                    it[StopTimeLogTable.arrivalDelay] = 60
                    it[StopTimeLogTable.vehicleLabel] = "10325"
                    it[StopTimeLogTable.vehicleLicensePlate] = "EX488JG"
                    it[StopTimeLogTable.timestamp] = Instant.fromEpochSeconds(1790414445)
                }
            }
        }
    }

    /**
     * Tests the batch "upsert" operation using real data extracted from a trip updates
     * GTFS-RT file (`trip-updates.pb`), measuring performance during both initial write
     * and subsequent update phases for the same elements.
     */
    @Test
    @Order(4)
    fun `test batch upsert stopTimeLog`() = runTest(timeout = 2.minutes) {
        val inputStream = javaClass.classLoader.getResourceAsStream("trip-updates.pb")
        val feed = GtfsRealtime.FeedMessage.parseFrom(inputStream)

        val parsedData = GtfsRtParser().parseTripUpdates(feed)

        var firstDuration: Duration = 0.seconds
        var secondDuration: Duration = 0.seconds

        suspendTransaction(db = database) {
            assertDoesNotThrow(message = "Failed while creating table") {
                SchemaUtils.create(StopTimeLogTable)
            }

            firstDuration = measureTime {
                assertDoesNotThrow(message = "Failed while inserting elements") {
                    Repository(database).upsertStopTimeLogs(parsedData, "st")
                }
            }
        }

        suspendTransaction(db = database) {
            secondDuration = measureTime {
                assertDoesNotThrow(message = "Failed while updating same elements") {
                    Repository(database).upsertStopTimeLogs(parsedData, "st")
                }
            }
        }

        println("Data at: ${Instant.fromEpochSeconds(feed.header.timestamp)}")
        println("Insert duration: $firstDuration")
        println("Update duration: $secondDuration")
    }

    /**
     * Verifies that database asynchronous notification mechanisms (PostgreSQL `LISTEN/NOTIFY`) work correctly:
     * starts a listener on a dedicated channel, performs a write operation, and waits for signal reception,
     * failing if it times out or channel names do not match.
     */
    @Test
    @Order(5)
    fun `test NOTIFY event received`() = runTest {
        //Prepare data from a test file
        val inputStream = javaClass.classLoader.getResourceAsStream("trip-updates.pb")
        val feed = GtfsRealtime.FeedMessage.parseFrom(inputStream)
        val parsedData = GtfsRtParser().parseTripUpdates(feed)

        //Table is created if not present
        suspendTransaction(db = database) {
            SchemaUtils.create(StopTimeLogTable)
        }

        //Start the listener and wait some time for the listener to be set up
        val eventReceived = async {
            databaseProvider.listenToChannel(StopTimeLogTable.tableName, DatabaseUser.ROOT).first()
        }
        delay(1.seconds)

        //Update the data through the repository and wait for the event to be collected
        Repository(database).upsertStopTimeLogs(parsedData, "st")
        val notification = eventReceived.await()

        println("Received notification: ${notification.name} - ${notification.parameter} from ${notification.pid}")
        assertEquals(StopTimeLogTable.tableName, notification.name)
    }

    /**
     * Drops the given tables (and their partitions) if they exist.
     * Used by the partition tests to leave the shared database as they found it.
     */
    private fun dropTables(vararg tables: String) {
        transaction(database) {
            tables.forEach { exec("DROP TABLE IF EXISTS $it CASCADE") }
        }
    }

    /**
     * Verifies that `getPartitionNames` returns all the leaf partitions of a
     * range-partitioned table.
     */
    @Test
    @Order(6)
    fun `test getPartitionNames returns leaf partitions`() = runTest {
        dropTables("part_events")
        try {
            transaction(database) {
                exec("CREATE TABLE part_events (id bigint, created date NOT NULL) PARTITION BY RANGE (created)")
                exec("CREATE TABLE part_events_2024 PARTITION OF part_events FOR VALUES FROM ('2024-01-01') TO ('2025-01-01')")
                exec("CREATE TABLE part_events_2025 PARTITION OF part_events FOR VALUES FROM ('2025-01-01') TO ('2026-01-01')")
            }

            val result = Repository(database).getPartitionNames("part_events")

            assertEquals(setOf("part_events_2024", "part_events_2025"), result.toSet())
            assertEquals(2, result.size, "Unexpected duplicates in partition names")
        } finally {
            dropTables("part_events")
        }
    }

    /**
     * Verifies that, with multi-level partitioning, only the leaves are returned
     * and intermediate partitioned nodes are excluded.
     */
    @Test
    @Order(7)
    fun `test getPartitionNames excludes intermediate partitions`() = runTest {
        dropTables("part_multi")
        try {
            transaction(database) {
                exec("CREATE TABLE part_multi (id bigint, created date NOT NULL, region text NOT NULL) PARTITION BY RANGE (created)")
                exec(
                    """
                    CREATE TABLE part_multi_2024 PARTITION OF part_multi
                    FOR VALUES FROM ('2024-01-01') TO ('2025-01-01')
                    PARTITION BY LIST (region)
                    """.trimIndent()
                )
                exec("CREATE TABLE part_multi_2024_eu PARTITION OF part_multi_2024 FOR VALUES IN ('eu')")
                exec("CREATE TABLE part_multi_2024_us PARTITION OF part_multi_2024 FOR VALUES IN ('us')")
            }

            val result = Repository(database).getPartitionNames("part_multi")

            // part_multi_2024 is an intermediate node, so it must not be listed
            assertEquals(setOf("part_multi_2024_eu", "part_multi_2024_us"), result.toSet())
        } finally {
            dropTables("part_multi")
        }
    }

    /**
     * Verifies that a partitioned table with no partitions yields an empty list
     * (the root table itself is not a leaf).
     */
    @Test
    @Order(8)
    fun `test getPartitionNames on table without partitions is empty`() = runTest {
        dropTables("part_empty")
        try {
            transaction(database) {
                exec("CREATE TABLE part_empty (id bigint, created date) PARTITION BY RANGE (created)")
            }

            assertEquals(emptyList<String>(), Repository(database).getPartitionNames("part_empty"))
        } finally {
            dropTables("part_empty")
        }
    }

    /**
     * Documents the behavior on a regular (non-partitioned) table:
     * PostgreSQL's `pg_partition_tree` returns no rows for it, so the result is empty.
     */
    @Test
    @Order(9)
    fun `test getPartitionNames on non-partitioned table is empty`() = runTest {
        dropTables("part_plain")
        try {
            transaction(database) {
                exec("CREATE TABLE part_plain (id bigint)")
            }

            assertEquals(emptyList<String>(), Repository(database).getPartitionNames("part_plain"))
        } finally {
            dropTables("part_plain")
        }
    }

    /**
     * Verifies that asking for the partitions of a table that does not exist fails.
     */
    @Test
    @Order(10)
    fun `test getPartitionNames fails for non-existent table`() = runTest {
        assertFails(message = "Did not fail for a non-existent table") {
            Repository(database).getPartitionNames("table_that_does_not_exist")
        }
    }
}