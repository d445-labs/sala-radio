package gtfs

import com.d445labs.salaradio.gtfs.StaticValidator
import com.d445labs.salaradio.gtfs.StaticValidatorUnknownHeaderException
import com.d445labs.salaradio.gtfs.StaticValidatorMissingFieldException
import com.d445labs.salaradio.gtfs.StaticValidatorMissingFileException
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertDoesNotThrow
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.ValueSource
import java.io.File

/**
 * Unit tests for [StaticValidator].
 */
class StaticValidatorTest {

    private lateinit var validator: StaticValidator

    @TempDir
    lateinit var tempDir: File

    @BeforeEach
    fun setUp() {
        validator = StaticValidator()
    }

    /**
     * Verifies that [StaticValidator.validate] completes without throwing when all mandatory
     * GTFS files (`stops.txt`, `routes.txt`, `trips.txt`, `stop_times.txt`) exist and contain
     * their required header fields.
     */
    @Test
    fun `validate succeeds when all required files and fields are present`() = runTest {
        createValidMinimalGtfs(tempDir)

        assertDoesNotThrow {
            validator.validate(tempDir)
        }
    }

    /**
     * Verifies that [StaticValidator.validate] succeeds when optional GTFS files defined in
     * [requiredFields] (`agency.txt`, `shapes.txt`, `calendar.txt`, `calendar_dates.txt`)
     * are present alongside mandatory files with valid headers.
     */
    @Test
    fun `validate succeeds when optional GTFS files are present with valid headers`() = runTest {
        createValidMinimalGtfs(tempDir)
        File(tempDir, "agency.txt").writeText("agency_id,agency_name\nA1,SalaRadio Transit")
        File(tempDir, "shapes.txt").writeText("shape_id,shape_pt_lat,shape_pt_lon,shape_pt_sequence\nS1,43.46,11.88,1")
        File(tempDir, "calendar.txt").writeText(
            "service_id,monday,tuesday,wednesday,thursday,friday,saturday,sunday,start_date,end_date\n" +
                    "WKD,1,1,1,1,1,0,0,20260101,20261231"
        )
        File(tempDir, "calendar_dates.txt").writeText("service_id,date,exception_type\nWKD,20261225,2")

        assertDoesNotThrow {
            validator.validate(tempDir)
        }
    }

    /**
     * Verifies that [StaticValidator.validate] trims whitespace around CSV header column names
     * and ignores extra non-required columns.
     */
    @Test
    fun `validate succeeds when headers contain extra columns and surrounding whitespace`() = runTest {
        File(tempDir, "stops.txt").writeText(" stop_id , stop_name , stop_lat \n1,Central,43.46")
        File(tempDir, "routes.txt").writeText(" route_id , route_short_name , route_type \nR1,10,3")
        File(tempDir, "trips.txt").writeText(" trip_id , route_id , service_id \nT1,R1,WKD")
        File(tempDir, "stop_times.txt").writeText(" trip_id , arrival_time , stop_sequence \nT1,08:00:00,1")

        assertDoesNotThrow {
            validator.validate(tempDir)
        }
    }

    /**
     * Verifies that [StaticValidator.validate] throws [IllegalArgumentException] when the
     * provided GTFS directory does not exist on the filesystem.
     */
    @Test
    fun `validate throws IllegalArgumentException when folder does not exist`() = runTest {
        val nonExistentFolder = File(tempDir, "non_existent")

        val exception = assertThrows<IllegalArgumentException> {
            validator.validate(nonExistentFolder)
        }

        assertEquals("Folder ${nonExistentFolder.absolutePath} does not exists", exception.message)
    }

    /**
     * Verifies that [StaticValidator.validate] throws [IllegalArgumentException] when the
     * provided [File] points to a regular file rather than a directory.
     */
    @Test
    fun `validate throws IllegalArgumentException when path is a file instead of a directory`() = runTest {
        val regularFile = File(tempDir, "not_a_directory.txt").apply {
            writeText("dummy content")
        }

        val exception = assertThrows<IllegalArgumentException> {
            validator.validate(regularFile)
        }

        assertEquals("Folder ${regularFile.absolutePath} does not exists", exception.message)
    }

    /**
     * Verifies that [StaticValidator.validate] throws [StaticValidatorMissingFileException]
     * whenever any of the mandatory GTFS files (`stops.txt`, `routes.txt`, `trips.txt`,
     * `stop_times.txt`) is absent from the folder.
     *
     * @param missingFileName The mandatory GTFS file name omitted from the test directory.
     */
    @ParameterizedTest
    @ValueSource(strings = ["stops.txt", "routes.txt", "trips.txt", "stop_times.txt"])
    fun `validate throws StaticValidatorMissingFileException when a required file is missing`(
        missingFileName: String
    ) = runTest {
        createValidMinimalGtfs(tempDir)
        File(tempDir, missingFileName).delete()

        val exception = assertThrows<StaticValidatorMissingFileException> {
            validator.validate(tempDir)
        }

        assertEquals("File $missingFileName does not exists", exception.message)
    }

    /**
     * Verifies that [StaticValidator.validate] throws [StaticValidatorMissingFieldException]
     * when a mandatory GTFS file is missing one of its required header columns.
     *
     * @param fileName The target GTFS file name.
     * @param invalidHeader The CSV header line lacking a required field.
     * @param expectedMissingField The name of the missing required field expected in the error.
     */
    @ParameterizedTest
    @CsvSource(
        "stops.txt, stop_name, stop_id",
        "routes.txt, 'route_id,route_short_name', route_type",
        "trips.txt, 'trip_id,service_id', route_id",
        "stop_times.txt, 'trip_id,arrival_time', stop_sequence"
    )
    fun `validate throws StaticValidatorMissingFieldException when mandatory file lacks a required field`(
        fileName: String,
        invalidHeader: String,
        expectedMissingField: String
    ) = runTest {
        createValidMinimalGtfs(tempDir)
        File(tempDir, fileName).writeText(invalidHeader)

        val exception = assertThrows<StaticValidatorMissingFieldException> {
            validator.validate(tempDir)
        }

        assertEquals("Field $expectedMissingField is missing in file $fileName", exception.message)
    }

    /**
     * Verifies that [StaticValidator.validate] throws [StaticValidatorMissingFieldException]
     * when an optional GTFS file is present in the directory but lacks one of its required fields.
     *
     * @param fileName The optional GTFS file name.
     * @param invalidHeader The CSV header line lacking a required field.
     * @param expectedMissingField The name of the missing required field expected in the error.
     */
    @ParameterizedTest
    @CsvSource(
        "agency.txt, agency_id, agency_name",
        "shapes.txt, 'shape_id,shape_pt_lat,shape_pt_lon', shape_pt_sequence",
        "calendar.txt, 'service_id,monday,tuesday,wednesday,thursday,friday,saturday,sunday,start_date', end_date",
        "calendar_dates.txt, 'service_id,date', exception_type"
    )
    fun `validate throws StaticValidatorMissingFieldException when optional file lacks a required field`(
        fileName: String,
        invalidHeader: String,
        expectedMissingField: String
    ) = runTest {
        createValidMinimalGtfs(tempDir)
        File(tempDir, fileName).writeText(invalidHeader)

        val exception = assertThrows<StaticValidatorMissingFieldException> {
            validator.validate(tempDir)
        }

        assertEquals("Field $expectedMissingField is missing in file $fileName", exception.message)
    }

    /**
     * Verifies that [StaticValidator.validate] throws [StaticValidatorUnknownHeaderException]
     * when a validated file starts with an empty newline instead of a valid header row.
     */
    @Test
    fun `validate throws StaticValidatorUnknownHeaderException when file starts with a blank line`() = runTest {
        createValidMinimalGtfs(tempDir)
        File(tempDir, "stops.txt").writeText("\n1,Central Station")

        val exception = assertThrows<StaticValidatorUnknownHeaderException> {
            validator.validate(tempDir)
        }

        assertEquals("Cannot find header for file stops.txt", exception.message)
    }

    /**
     * Verifies that [StaticValidator.validate] throws [StaticValidatorUnknownHeaderException]
     * when one of the required validated GTFS files is completely empty (0 bytes).
     */
    @Test
    fun `validate throws StaticValidatorEmptyFileException when a required file is empty`() = runTest {
        createValidMinimalGtfs(tempDir)
        File(tempDir, "stops.txt").writeText("")

        val exception = assertThrows<StaticValidatorUnknownHeaderException> {
            validator.validate(tempDir)
        }

        assertEquals("Cannot find header for file stops.txt", exception.message)
    }

    private fun createValidMinimalGtfs(dir: File) {
        File(dir, "stops.txt").writeText("stop_id,stop_name\n1,Central Station")
        File(dir, "routes.txt").writeText("route_id,route_type\nR1,3")
        File(dir, "trips.txt").writeText("trip_id,route_id\nT1,R1")
        File(dir, "stop_times.txt").writeText("trip_id,stop_sequence\nT1,1")
    }
}