package parser

import com.d445labs.salaradio.parser.GtfsStaticParser
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class GtfsStaticParserTest {
    @Test
    fun `readCsvRows() should only read indicated columns`() = runTest {
        val resourceDir = System.getProperty("user.dir") + "/src/test/resources"
        val csvFile = File(resourceDir, "routes.txt")
        val columns = listOf("route_id", "agency_id", "route_short_name", "route_long_name")

        val parser = GtfsStaticParser()
        val result = mutableListOf<Map<String, String?>>()

        parser.readCsvRows(
            file = csvFile,
            columns = columns,
            execute = { data -> result += data }
        )

        assertTrue("row number does not match file") { result.size == 944 }
        assertTrue("column number does not match expected") { result[0].size == 4 }
        assertEquals(
            columns,
            result[0].keys.toList(),
            "result columns should match request"
        )
    }

    @Test
    fun `readCsvRows() should filter row correctly`() = runTest {
        val resourceDir = System.getProperty("user.dir") + "/src/test/resources"
        val csvFile = File(resourceDir, "routes.txt")
        val columns = listOf("route_id", "agency_id", "route_short_name", "route_long_name")
        val selectedRoutes = listOf("488", "466", "467")

        val parser = GtfsStaticParser()
        val result = mutableListOf<Map<String, String?>>()

        parser.readCsvRows(
            file = csvFile,
            columns = columns,
            execute = { data -> result += data },
            filter = { row -> row["route_id"] in selectedRoutes }
        )

        assertEquals(
            selectedRoutes,
            result.map { it["route_id"] },
            "result selectedRoutes should match request"
        )
    }

    @Test
    fun `readCsvRows() should execute in batches`() = runTest {
        val resourceDir = System.getProperty("user.dir") + "/src/test/resources"
        val csvFile = File(resourceDir, "routes.txt")
        val columns = listOf("route_id", "agency_id", "route_short_name", "route_long_name")
        val chunkSize = 150

        val parser = GtfsStaticParser()

        parser.readCsvRows(
            file = csvFile,
            columns = columns,
            execute = { data -> assertTrue(data.size <= chunkSize) },
            chunkSize = chunkSize
        )
    }
}