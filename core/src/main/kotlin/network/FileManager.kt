package com.d445labs.salaradio.network

import io.ktor.client.*
import io.ktor.client.plugins.timeout
import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.utils.io.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.slf4j.LoggerFactory
import java.io.File
import java.util.zip.ZipInputStream
import kotlin.time.measureTime

/**
 * A utility class responsible for downloading files from a network URL
 * and extracting ZIP archives asynchronously.
 *
 * @property httpClient The Ktor [HttpClient] used to execute network requests.
 */
class FileManager(
    private val httpClient: HttpClient,
) {
    private val logger = LoggerFactory.getLogger(FileManager::class.java)

    /**
     * Downloads a file from the specified [url] and saves it into the [targetFolder] with the given [fileName].
     *
     * Implements: STIS001
     *
     * @param url The remote URL from which the file will be downloaded.
     * @param targetFolder The local directory where the file will be saved.
     * @param fileName The name of the file to be saved.
     * @return The downloaded [File] reference.
     * @throws Exception If the network response status is not successful (2xx).
     */
    suspend fun download(url: String, targetFolder: File, fileName: String): File = withContext(Dispatchers.IO) {
        targetFolder.mkdirs()
        val targetZipFile = File(targetFolder, fileName)

        logger.debug("$url download started")

        val duration = measureTime {
            httpClient.prepareGet(url) {
                timeout {
                    requestTimeoutMillis = 5 * 60_000
                    connectTimeoutMillis = 15_000
                    socketTimeoutMillis = 60_000
                }
            }.execute { response ->
                if (response.status.value in 200..299) {
                    val channel: ByteReadChannel = response.bodyAsChannel()
                    val contentLength = response.contentLength()

                    targetZipFile.outputStream().buffered().use { outputStream ->
                        val buffer = ByteArray(16384)
                        var bytesDownloaded = 0L

                        while (!channel.isClosedForRead) {
                            val read = channel.readAvailable(buffer, 0)
                            if (read > 0) {
                                withContext(Dispatchers.IO) {
                                    outputStream.write(buffer, 0, read)
                                }
                                bytesDownloaded += read

                                if (contentLength != null) {
                                    logger.debug("Downloaded $bytesDownloaded / $contentLength bytes)")
                                }
                            }
                        }
                    }
                } else {
                    throw Exception("Network error: ${response.status}")
                }
            }
        }

        logger.info("$url download completed in $duration")
        return@withContext targetZipFile
    }

    /**
     * Extracts the contents of a specified [zipFile] into the [destFolder].
     *
     * @param zipFile The ZIP [File] to be extracted.
     * @param destFolder The target directory where the contents will be extracted.
     * @throws SecurityException If a path traversal vulnerability (Zip Slip) is detected.
     */
    suspend fun extractZipFile(zipFile: File, destFolder: File) = withContext(Dispatchers.IO) {
        check(destFolder.isDirectory || destFolder.mkdirs()) {
            "Cannot create ${destFolder.absolutePath}"
        }
        var files = 0

        ZipInputStream(zipFile.inputStream()).use { zipInputStream ->
            var entry = zipInputStream.nextEntry
            while (entry != null) {
                val targetFile = File(destFolder, entry.name)

                //Checks for ZipSlid
                val targetFolderPath = destFolder.canonicalPath
                val targetFilePath = targetFile.canonicalPath

                if (!targetFilePath.startsWith(targetFolderPath + File.separator)) {
                    throw SecurityException("Invalid file path inside zip file")
                }

                if (entry.isDirectory) {
                    targetFile.mkdirs()
                } else {
                    targetFile.parentFile?.mkdirs()

                    targetFile.outputStream().buffered().use { outputStream ->
                        val buffer = ByteArray(8192)
                        var bytesRead: Int

                        while (zipInputStream.read(buffer).also { bytesRead = it } != -1) {
                            outputStream.write(buffer, 0, bytesRead)
                        }
                    }
                }

                files++
                zipInputStream.closeEntry()
                entry = zipInputStream.nextEntry
            }
        }

        check(files > 0) { "No files in ${zipFile.absolutePath}: is it a valid zip?" }
        logger.info("{} extracted to {}", zipFile.absolutePath, destFolder.absolutePath)
    }
}