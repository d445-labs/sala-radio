package parser

import com.d445labs.salaradio.parser.GtfsStaticParser
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class GtfsStaticParserTest {
    @TempDir
    lateinit var tempDir: File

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

    @Test
    fun `readCsvRows() should remove surrounding double quotes`() = runTest {
        val resourceDir = System.getProperty("user.dir") + "/src/test/resources"
        val csvFile = File(resourceDir, "trips.txt")
        val columns = listOf("route_id", "trip_id", "trip_headsign")
        val expectedHeadsigns = listOf(
            "B-NOVELLI",
            "B-OSPEDALE TORRE GALLI",
            "B-NOVELLI",
            "B-OSPEDALE TORRE GALLI",
            "B-NOVELLI",
            "B-OSPEDALE TORRE GALLI",
            "B-NOVELLI",
            "B-OSPEDALE TORRE GALLI",
            "A-NOVELLI",
            "B-OSPEDALE TORRE GALLI",
            "B-NOVELLI",
            "B-NOVELLI",
            "B-OSPEDALE TORRE GALLI",
            "B-NOVELLI",
            "A-OSPEDALE TORRE GALLI",
            "A-NOVELLI",
            "B-OSPEDALE TORRE GALLI",
            "B-NOVELLI",
            "B-OSPEDALE TORRE GALLI"
        )

        val parser = GtfsStaticParser()
        val result = mutableListOf<Map<String, String?>>()

        parser.readCsvRows(
            file = csvFile,
            columns = columns,
            execute = { data -> result += data }
        )

        assertEquals(19, result.size, "row number does not match file")
        assertEquals(
            expectedHeadsigns,
            result.map { it["trip_headsign"] },
            "surrounding double quotes should be removed from trip_headsign"
        )
        assertTrue("unquoted values should remain intact") {
            result.all { it["route_id"] == "488" }
        }
    }

    @Test
    fun `readCsvRows() should only remove double quotes when present at both ends`() = runTest {
        val csvFile = tempDir.resolve("edge_cases_quotes.txt")
        csvFile.writeText(
            """
            id,value
            1,"ONLY_START
            2,ONLY_END"
            3,MID"DLE
            4,"
            5,"WRAPPED "INNER" VALUE"
            """.trimIndent()
        )
        val columns = listOf("id", "value")
        val expectedValues = listOf(
            "\"ONLY_START",
            "ONLY_END\"",
            "MID\"DLE",
            "\"",
            "WRAPPED \"INNER\" VALUE"
        )

        val parser = GtfsStaticParser()
        val result = mutableListOf<Map<String, String?>>()

        parser.readCsvRows(
            file = csvFile,
            columns = columns,
            execute = { data -> result += data }
        )

        assertEquals(
            expectedValues,
            result.map { it["value"] },
            "only values starting and ending with double quotes should be unquoted"
        )
    }

    @Test
    fun `readCsvRows() should handle empty quoted value`() = runTest {
        val csvFile = tempDir.resolve("empty_quotes.txt")
        csvFile.writeText(
            """
            id,value
            1,""
            """.trimIndent()
        )
        val columns = listOf("id", "value")

        val parser = GtfsStaticParser()
        val result = mutableListOf<Map<String, String?>>()

        parser.readCsvRows(
            file = csvFile,
            columns = columns,
            execute = { data -> result += data }
        )

        assertEquals(1, result.size)
        assertEquals(null, result[0]["value"])
    }
}