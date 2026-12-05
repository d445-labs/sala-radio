package com.d445labs.salaradio

import com.github.ajalt.clikt.core.CliktError
import io.ktor.client.*
import io.ktor.client.engine.cio.*
import io.ktor.client.plugins.*
import io.ktor.client.plugins.resources.*
import io.ktor.client.statement.*
import io.ktor.http.*
import java.io.IOException

/**
 * CLI client for the daemon. It never starts the daemon: if it is unreachable,
 * it fails with a clear message (and therefore a non-zero exit code).
 */
class CliClient : AutoCloseable {
    private val clientDelegate = lazy {
        HttpClient(CIO) {
            install(Resources)
            install(HttpTimeout) {
                connectTimeoutMillis = 5_000
                // Some operations (e.g. garbage collection) can take a long time
                requestTimeoutMillis = 30 * 60 * 1_000L
                socketTimeoutMillis = 30 * 60 * 1_000L
            }
            defaultRequest {
                unixSocket(DaemonSocket.path.toAbsolutePath().toString())
            }
        }
    }

    @PublishedApi
    internal val client: HttpClient by clientDelegate

    /**
     * Sends a POST for the given Ktor resource to the running daemon and returns the response body.
     *
     * It is inline and reified on purpose: the Resources plugin needs the concrete resource type
     * (e.g. CliRoot.VehiclePosition.Start) to find its serializer. With a parameter typed as `Any`
     * it fails with "Serializer for class 'Any' is not found".
     */
    suspend inline fun <reified T : Any> postResourceWithRunningDaemon(resource: T): String {
        requireDaemonRunning()
        val response = try {
            client.post(resource)
        } catch (e: IOException) {
            throw CliktError("Communication with daemon failed: ${e.message}")
        }
        return readBody(response)
    }

    // The two helpers below are @PublishedApi because the public inline function above calls them.

    @PublishedApi
    internal fun requireDaemonRunning() {
        if (!DaemonSocket.isAlive()) {
            throw CliktError(
                "Daemon not reachable on ${DaemonSocket.path} " +
                        "(not running, stale socket or insufficient permissions). " +
                        "Start it with: sala-radio daemon"
            )
        }
    }

    @PublishedApi
    internal suspend fun readBody(response: HttpResponse): String {
        val body = try {
            response.bodyAsText()
        } catch (e: IOException) {
            throw CliktError("Communication with daemon failed: ${e.message}")
        }
        if (!response.status.isSuccess()) {
            throw CliktError(
                body.ifBlank {
                    "Request failed: ${response.request.method.value} ${response.request.url.encodedPath} -> ${response.status}"
                }
            )
        }
        return body
    }

    override fun close() {
        if (clientDelegate.isInitialized()) client.close()
    }
}