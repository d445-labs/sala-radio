package network

import com.d445labs.salaradio.network.GtfsRtDownloader
import io.ktor.client.*
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class GtfsRtDownloaderTest {
    @Test
    fun `should parse successfully when protobuf is valid`(@TempDir tempDir: File) = runTest {
        val client = HttpClient()
        val gtfsRtDownloader = GtfsRtDownloader(tempDir, client)

        val url = "https://regionetoscana.smartregion.toscana.it/mobility/artifacts/gtfs-rt/vehicle-positions"

        val feed = gtfsRtDownloader.downloadAndFilterNew(url, filePrefix = "vehicle_position")

        client.close()

        assertTrue(feed != null)

        assertTrue(feed.entityCount > 0)

        assertEquals(true, tempDir.listFiles()?.isNotEmpty())
    }

    @Test
    fun `should throw exception when url is not valid`(@TempDir tempDir: File) = runTest {
        val client = HttpClient()
        val gtfsRtDownloader = GtfsRtDownloader(tempDir, client)
        val url = "http://invalid-url/unreal-server/vehicle-positions"

        assertFailsWith(IllegalArgumentException::class) {
            gtfsRtDownloader.downloadAndFilterNew(url, "vehicle_position")
        }

        client.close()
    }
}