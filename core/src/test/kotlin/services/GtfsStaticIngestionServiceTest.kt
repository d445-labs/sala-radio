package services

import com.d445labs.salaradio.database.*
import com.d445labs.salaradio.gtfs.StaticValidator
import com.d445labs.salaradio.network.FileManager
import com.d445labs.salaradio.parser.GtfsStaticParser
import com.d445labs.salaradio.services.GtfsStaticIngestionService
import io.mockk.Runs
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.just
import io.mockk.mockk
import io.mockk.spyk
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.format
import kotlinx.datetime.format.char
import kotlinx.datetime.plus
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.SchemaUtils
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import org.junit.jupiter.api.*
import org.junit.jupiter.api.io.TempDir
import org.testcontainers.containers.PostgreSQLContainer
import org.testcontainers.utility.DockerImageName
import java.io.File
import java.nio.file.Files
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/**
 * Integration tests for [GtfsStaticIngestionService] against a real PostgreSQL (Testcontainers) with
 * date-partitioned tables.
 *
 * The parser is the real one: in failure tests it is a spy that throws an exception on a specific file.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class GtfsStaticIngestionServiceTest {

    private val postgres = PostgreSQLContainer<Nothing>(
        DockerImageName.parse("postgis/postgis:16-3.5-alpine")
            .asCompatibleSubstituteFor("postgres")
    )

    private lateinit var database: Database
    private lateinit var feedFolder: File

    @TempDir
    private lateinit var baseDir: File

    //Dependencies with mock
    private val mockStaticParser = mockk<GtfsStaticParser>(relaxed = true)
    private val mockFileManager = mockk<FileManager>(relaxed = true)
    private val mockStaticValidator: StaticValidator = mockk(relaxed = true)

    // 2026-12-17 is a Thursday
    private val date = LocalDate(2026, 12, 17)
    private val otherDate = LocalDate(2026, 12, 18)

    // route_type value accepted by RouteType.valueOf: adapt it if your enum uses a different format.
    private val validRouteType = "3"

    @BeforeAll
    fun startDatabase() {
        postgres.start()
        database = Database.connect(
            url = postgres.jdbcUrl,
            driver = "org.postgresql.Driver",
            user = postgres.username,
            password = postgres.password
        )
        transaction(database) {
            exec("CREATE EXTENSION IF NOT EXISTS postgis")
        }
    }

    @AfterAll
    fun stopDatabase() {
        postgres.stop()
    }

    @BeforeEach
    fun setUp() {
        feedFolder = Files.createTempDirectory("gtfs-test").toFile()
        createPartitionedSchema(date, otherDate)
    }

    @AfterEach
    fun tearDown() {
        if (::feedFolder.isInitialized) {
            feedFolder.deleteRecursively()
        }
    }

    @Test
    fun `successful ingestion empties the partitions and fills them with the feed data`() = runTest {
        writeFeed(withInvalidRows = false)
        seedOldData(date)

        service().ingestDay(date, feedFolder)

        transaction(database) {
            // Old data is gone
            assertEquals(listOf("A1"), StaticAgencyTable.selectAll().map { it[StaticAgencyTable.id] })
            assertEquals(
                setOf("S1", "S2"),
                StaticStopsTable.selectAll().map { it[StaticStopsTable.id] }.toSet()
            )

            // Correct data
            val agency = StaticAgencyTable.selectAll().single()
            assertEquals("Agency One", agency[StaticAgencyTable.name])
            assertEquals(date, agency[StaticAgencyTable.date])

            val route = StaticRoutesTable.selectAll().single()
            assertEquals("R1", route[StaticRoutesTable.id])
            assertEquals("A1", route[StaticRoutesTable.agency])
            assertEquals("1", route[StaticRoutesTable.routeShortName])

            val shapePoints = StaticShapesTable.selectAll()
            assertEquals(
                listOf(1, 2),
                shapePoints.map { it[StaticShapesTable.shapePtSequence] }.sorted()
            )

            val firstStopTime = StaticStopTimesTable.selectAll()
                .single { it[StaticStopTimesTable.tripId] == "T_ACTIVE" && it[StaticStopTimesTable.stopSequence] == 1.toShort() }
            assertEquals(8 * 3600, firstStopTime[StaticStopTimesTable.arrivalTime])
            assertEquals("S1", firstStopTime[StaticStopTimesTable.stopId])
        }
        assertExpectedContent()
    }

    @Test
    fun `only trips running on the selected date are inserted`() = runTest {
        writeFeed(withInvalidRows = false)

        service().ingestDay(date, feedFolder)

        transaction(database) {
            val trips = StaticTripTable.selectAll().map { it[StaticTripTable.id] }.toSet()

            // T_ACTIVE: active on Thursday in calendar.txt
            // T_ADDED: added by calendar_dates.txt (exception_type 1) on the requested date
            assertEquals(setOf("T_ACTIVE", "T_ADDED"), trips)

            // Excluded: T_OTHER_DAY (does not run on Thursday), T_EXPIRED (outside the validity period),
            // T_REMOVED (removed by calendar_dates.txt on the requested date), T_UNKNOWN_SERVICE (non-existent
            // service_id) and T_ADDED_OTHER_DAY (added only for another date).
            // Stop times follow the selected trips.
            val stopTimeTrips = StaticStopTimesTable.selectAll().map { it[StaticStopTimesTable.tripId] }.toSet()
            assertEquals(setOf("T_ACTIVE", "T_ADDED"), stopTimeTrips)
        }
    }

    @Test
    fun `ingestion does not touch partitions of other dates`() = runTest {
        writeFeed(withInvalidRows = false)
        seedOldData(otherDate)

        service().ingestDay(date, feedFolder)

        transaction(database) {
            val otherAgencies = StaticAgencyTable.selectAll()
                .filter { it[StaticAgencyTable.date] == otherDate }
                .map { it[StaticAgencyTable.id] }
            assertEquals(listOf("OLD_AGENCY"), otherAgencies)
        }
    }

    @Test
    fun `rows with empty required fields are removed without failing the ingestion`() = runTest {
        writeFeed(withInvalidRows = true)

        service().ingestDay(date, feedFolder)

        assertExpectedContent()
    }

    @Test
    fun `failed ingestion does not empty the partitions`() = runTest {
        writeFeed(withInvalidRows = false)
        seedOldData(date)

        // The failure happens mid-ingestion, after TRUNCATE and after agency/stops/routes/shapes have been inserted.
        val failingParser = spyk(GtfsStaticParser())
        coEvery {
            failingParser.readCsvRows(match { it.name == "trips.txt" }, any(), any(), any(), any())
        } throws IllegalStateException("simulated failure")

        assertFailsWith<IllegalStateException> {
            GtfsStaticIngestionService(
                database,
                failingParser,
                mockFileManager,
                baseDir,
                mockStaticValidator,
                "example-url"
            ).ingestDay(date, feedFolder)
        }

        transaction(database) {
            // Old data is still there, no new data is visible
            assertEquals(listOf("OLD_AGENCY"), StaticAgencyTable.selectAll().map { it[StaticAgencyTable.id] })
            assertEquals(listOf("OLD_STOP"), StaticStopsTable.selectAll().map { it[StaticStopsTable.id] })
            assertEquals(0, StaticRoutesTable.selectAll().count())
            assertEquals(0, StaticShapesTable.selectAll().count())
            assertEquals(0, StaticTripTable.selectAll().count())
            assertEquals(0, StaticStopTimesTable.selectAll().count())
        }
    }

    @Test
    fun `ingestion fails without emptying anything when a partition is missing`() = runTest {
        writeFeed(withInvalidRows = false)
        seedOldData(date)
        transaction(database) {
            exec("DROP TABLE ${partitionName(StaticStopTimesTable.tableName, date)}")
        }

        assertFailsWith<IllegalArgumentException> {
            service().ingestDay(date, feedFolder)
        }

        transaction(database) {
            assertEquals(listOf("OLD_AGENCY"), StaticAgencyTable.selectAll().map { it[StaticAgencyTable.id] })
            assertEquals(listOf("OLD_STOP"), StaticStopsTable.selectAll().map { it[StaticStopsTable.id] })
        }
    }

    @Test
    fun `ingest correctly calls all functions in sequence`() = runTest {
        val dateTimeFormat = LocalDateTime.Format {
            date(LocalDate.Formats.ISO)
            char('_')
            hour()
            minute()
            second()
        }
        val startDate = LocalDate(2026, 12, 20)
        val ingestionDateTime = LocalDateTime(2016, 12, 20, 10, 0)
        val days = 3
        val url = "example-url"
        val fileName = "gtfs_${ingestionDateTime.format(dateTimeFormat)}"

        val service = spyk (
            GtfsStaticIngestionService(
                database,
                mockStaticParser,
                mockFileManager,
                baseDir,
                mockStaticValidator,
                "example-url"
            )
        )

        coEvery { service.ingestDay(any(), any()) } just Runs

        service.ingest(startDate, days, ingestionDateTime)

        coVerifyOrder {
            mockFileManager.download(url, File("/tmp"), "$fileName.zip")
            mockFileManager.extractZipFile(
                File("/tmp", "$fileName.zip"),
                File(baseDir, fileName)
            )
            mockStaticValidator.validate(File(baseDir, fileName))
        }

        repeat(days) { index ->
            coVerify(exactly = 1) {
                service.ingestDay(
                    startDate.plus(index, DateTimeUnit.DAY),
                    File(baseDir, fileName)
                )
            }
        }
    }

    // ---------------------------------------------------------------------------------------------------------------
    // Helpers
    // ---------------------------------------------------------------------------------------------------------------

    private fun service() = GtfsStaticIngestionService(
        database,
        GtfsStaticParser(),
        mockFileManager,
        parentFolder = baseDir,
        mockStaticValidator,
        gtfsUrl = "example-url"
    )

    /** Expected content after ingesting the feed written by [writeFeed], with or without invalid rows. */
    private fun assertExpectedContent() = transaction(database) {
        assertEquals(setOf("A1"), StaticAgencyTable.selectAll().map { it[StaticAgencyTable.id] }.toSet())
        assertEquals(setOf("S1", "S2"), StaticStopsTable.selectAll().map { it[StaticStopsTable.id] }.toSet())
        assertEquals(setOf("R1"), StaticRoutesTable.selectAll().map { it[StaticRoutesTable.id] }.toSet())
        assertEquals(setOf("SH1"), StaticShapesTable.selectAll().map { it[StaticShapesTable.id] }.toSet())
        assertEquals(2, StaticShapesTable.selectAll().count())
        assertEquals(
            setOf("T_ACTIVE", "T_ADDED"),
            StaticTripTable.selectAll().map { it[StaticTripTable.id] }.toSet()
        )
        assertEquals(
            setOf("T_ACTIVE" to 1, "T_ACTIVE" to 2, "T_ADDED" to 1),
            StaticStopTimesTable.selectAll()
                .map { it[StaticStopTimesTable.tripId] to it[StaticStopTimesTable.stopSequence].toInt() }
                .toSet()
        )
    }

    /**
     * Drops and recreates the GTFS tables partitioned by `date`, with one partition for each of [dates]. The schema is
     * not dropped, so the PostGIS extension stays installed.
     *
     * Tables are created by Exposed and then converted into partitioned tables (without PKs/indexes, which the tests
     * do not need). If you already have a migration that creates the tables with partman, you can replace this method.
     */
    private fun createPartitionedSchema(vararg dates: LocalDate) = transaction(database) {
        gtfsStaticTables.forEach { exec("DROP TABLE IF EXISTS ${it.tableName} CASCADE") }

        SchemaUtils.create(*gtfsStaticTables.toTypedArray())

        gtfsStaticTables.forEach { table ->
            val name = table.tableName
            exec("ALTER TABLE $name RENAME TO ${name}_template")
            exec("CREATE TABLE $name (LIKE ${name}_template INCLUDING DEFAULTS) PARTITION BY LIST (date)")
            exec("DROP TABLE ${name}_template CASCADE")
            dates.forEach { d ->
                exec("CREATE TABLE ${partitionName(name, d)} PARTITION OF $name FOR VALUES IN ('$d')")
            }
        }
    }

    private fun partitionName(table: String, date: LocalDate) =
        "${table}_p${LocalDate.Formats.ISO_BASIC.format(date)}"

    /** Inserts "old" rows in the partition of [forDate], which the ingestion is expected to overwrite. */
    private fun seedOldData(forDate: LocalDate) = transaction(database) {
        StaticAgencyTable.insert {
            it[id] = "OLD_AGENCY"
            it[name] = "Old agency"
            it[StaticAgencyTable.date] = forDate
        }
        StaticStopsTable.insert {
            it[id] = "OLD_STOP"
            it[StaticStopsTable.date] = forDate
        }
    }

    private fun csv(header: String, vararg rows: String) =
        (listOf(header) + rows).joinToString("\n", postfix = "\n")

    /**
     * Writes the test GTFS feed in [feedFolder]. If [withInvalidRows] is true, each file also contains rows with
     * empty (or unparsable) required fields that must be discarded.
     */
    private fun writeFeed(withInvalidRows: Boolean) {
        fun bad(vararg rows: String) = if (withInvalidRows) rows else emptyArray()

        val files = mapOf(
            "agency.txt" to csv(
                "agency_id,agency_name,agency_url,agency_timezone",
                "A1,Agency One,http://agency.test,Europe/Rome",
                *bad(
                    ",No id,http://agency.test,Europe/Rome",
                    "A2,,http://agency.test,Europe/Rome"
                )
            ),
            "stops.txt" to csv(
                "stop_id,stop_code,stop_name,stop_lat,stop_lon,location_type,parent_station",
                "S1,C1,Stop 1,43.77,11.25,0,",
                "S2,C2,Stop 2,43.78,11.26,0,",
                *bad(",C3,No id,43.79,11.27,0,")
            ),
            "routes.txt" to csv(
                "route_id,agency_id,route_short_name,route_long_name,route_desc,route_type,route_color,route_text_color",
                "R1,A1,1,Linea 1,,$validRouteType,,",
                *bad(
                    ",A1,2,No id,,$validRouteType,,",
                    "R3,A1,3,No type,,,,",
                    "R4,A1,4,Invalid type,,not_a_route_type,,"
                )
            ),
            "shapes.txt" to csv(
                "shape_id,shape_pt_lat,shape_pt_lon,shape_pt_sequence,shape_dist_traveled",
                "SH1,43.77,11.25,1,0.0",
                "SH1,43.78,11.26,2,120.5",
                *bad(
                    ",43.79,11.27,1,0.0",
                    "SH2,43.79,11.27,abc,0.0"
                )
            ),
            "calendar.txt" to csv(
                "service_id,monday,tuesday,wednesday,thursday,friday,saturday,sunday,start_date,end_date",
                "SVC_ACTIVE,1,1,1,1,1,0,0,20261201,20261231",
                "SVC_OTHER_DAY,1,1,1,0,1,0,0,20261201,20261231",
                "SVC_EXPIRED,1,1,1,1,1,1,1,20250101,20250131",
                "SVC_REMOVED,1,1,1,1,1,1,1,20261201,20261231"
            ),
            "calendar_dates.txt" to csv(
                "service_id,date,exception_type",
                "SVC_ADDED,20261217,1",
                "SVC_REMOVED,20261217,2",
                "SVC_ADDED_OTHER_DAY,20261218,1"
            ),
            "trips.txt" to csv(
                "route_id,service_id,trip_id,trip_headsign,trip_short_name,trip_direction_id,shape_id,wheelchair_accessible,bikes_allowed",
                "R1,SVC_ACTIVE,T_ACTIVE,Head,,0,SH1,0,0",
                "R1,SVC_ADDED,T_ADDED,Head,,0,SH1,0,0",
                "R1,SVC_OTHER_DAY,T_OTHER_DAY,Head,,0,SH1,0,0",
                "R1,SVC_EXPIRED,T_EXPIRED,Head,,0,SH1,0,0",
                "R1,SVC_REMOVED,T_REMOVED,Head,,0,SH1,0,0",
                "R1,SVC_UNKNOWN,T_UNKNOWN_SERVICE,Head,,0,SH1,0,0",
                "R1,SVC_ADDED_OTHER_DAY,T_ADDED_OTHER_DAY,Head,,0,SH1,0,0",
                *bad(
                    ",SVC_ACTIVE,T_NO_ROUTE,Head,,0,SH1,0,0",
                    "R1,,T_NO_SERVICE,Head,,0,SH1,0,0",
                    "R1,SVC_ACTIVE,,Head,,0,SH1,0,0"
                )
            ),
            "stop_times.txt" to csv(
                "trip_id,arrival_time,departure_time,stop_id,stop_sequence,pickup_type,drop_off_type,shape_dist_traveled",
                "T_ACTIVE,08:00:00,08:00:00,S1,1,0,0,0.0",
                "T_ACTIVE,08:10:00,08:10:00,S2,2,0,0,1.5",
                "T_ADDED,09:00:00,09:00:00,S1,1,0,0,0.0",
                "T_OTHER_DAY,10:00:00,10:00:00,S1,1,0,0,0.0",
                "T_EXPIRED,10:00:00,10:00:00,S1,1,0,0,0.0",
                "T_REMOVED,10:00:00,10:00:00,S1,1,0,0,0.0",
                "T_UNKNOWN_SERVICE,10:00:00,10:00:00,S1,1,0,0,0.0",
                "T_ADDED_OTHER_DAY,10:00:00,10:00:00,S1,1,0,0,0.0",
                *bad(
                    ",08:30:00,08:30:00,S1,3,0,0,0.0",
                    "T_ACTIVE,08:40:00,08:40:00,S2,abc,0,0,0.0"
                )
            )
        )

        files.forEach { (name, content) -> File(feedFolder, name).writeText(content) }
    }
}