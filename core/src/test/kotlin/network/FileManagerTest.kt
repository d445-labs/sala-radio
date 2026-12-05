package network

import com.d445labs.salaradio.network.FileManager
import io.ktor.client.*
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.utils.io.ByteReadChannel
import junit.framework.TestCase.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.minutes

class FileManagerTest {
    @TempDir
    private lateinit var baseDir: File
    private lateinit var httpClient: HttpClient
    private lateinit var fileManager: FileManager

    @BeforeEach
    fun setUp() {
        val client = HttpClient()
        httpClient = client
        fileManager = FileManager(client)
    }

    @AfterEach
    fun tearDown() {
        if (::httpClient.isInitialized) {
            httpClient.close()
        }
    }

    @Test
    fun `should download file`() = runTest(timeout = 5.minutes) {
        val mockEngine = MockEngine {
            respond(
                content = ByteReadChannel("Mock zip file content"),
                status = HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Zip.toString())
            )
        }
        val httpClient = HttpClient(mockEngine)
        val fileManager = FileManager(httpClient)

        val downloadedFile = fileManager.download(
            url = "https://regionetoscana.smartregion.toscana.it/mobility/artifacts/gtfs",
            targetFolder = baseDir,
            fileName = "gtfs.zip"
        )

        assertTrue(downloadedFile.exists())
        assertTrue(downloadedFile.length() > 0)
    }

    @Test
    fun `should fail download`() = runTest {
        val mockEngine = MockEngine {
            respond(
                content = ByteReadChannel("Not Found"),
                status = HttpStatusCode.NotFound
            )
        }
        val httpClient = HttpClient(mockEngine)
        val fileManager = FileManager(httpClient)

        assertFails {
            fileManager.download(
                url = "https://example.com/file.zip",
                targetFolder = baseDir,
                fileName = "file.zip"
            )
        }
    }

    @Test
    fun `should extract zip file successfully`() = runTest {
        val targetDir = baseDir
        val zipFile = File(targetDir, "test.zip")
        val contentToTest = "Hello, SallaRadio!"

        // Crate mock zip file
        ZipOutputStream(zipFile.outputStream()).use { zipOut ->
            val entry = ZipEntry("hello.txt")
            withContext(Dispatchers.IO) {
                zipOut.putNextEntry(entry)
                zipOut.write(contentToTest.toByteArray())
                zipOut.closeEntry()
            }
        }

        val extractDestination = File(targetDir, "extracted")

        // Execute tested action
        fileManager.extractZipFile(zipFile, extractDestination)

        // Verify
        val extractedFile = File(extractDestination, "hello.txt")
        assertTrue(extractedFile.exists(), "Extracted file should exist")
        assertEquals(contentToTest, extractedFile.readText(), "File content should correspond")
    }

    @Test
    fun `should fail if ZipSlid is detected`() = runTest {
        val targetDir = baseDir

        val maliciousZipFile = File(targetDir, "malicious.zip")

        // Creat mock zip file with ZipSlid
        ZipOutputStream(maliciousZipFile.outputStream()).use { zipOut ->
            val entry = ZipEntry("../outside.txt")
            withContext(Dispatchers.IO) {
                zipOut.putNextEntry(entry)
                zipOut.write("attacco".toByteArray())
                zipOut.closeEntry()
            }
        }

        val extractDestination = File(targetDir, "extracted")

        // Verify SecurityException is thrown
        assertThrows<SecurityException> {
            fileManager.extractZipFile(maliciousZipFile, extractDestination)
        }
    }
}