package com.d445labs.salaradio

import com.d445labs.salaradio.database.DatabaseConfig
import com.d445labs.salaradio.database.DatabaseProvider
import com.d445labs.salaradio.database.DatabaseUser
import com.d445labs.salaradio.database.MigrationCenter
import com.d445labs.salaradio.database.Repository
import com.d445labs.salaradio.gtfs.StaticValidator
import com.d445labs.salaradio.network.FileManager
import com.d445labs.salaradio.network.GtfsRtDownloader
import com.d445labs.salaradio.parser.GtfsRtParser
import com.d445labs.salaradio.parser.GtfsStaticParser
import com.d445labs.salaradio.services.GarbageCollectorService
import com.d445labs.salaradio.services.GtfsIngestionService
import com.d445labs.salaradio.services.GtfsStaticIngestionService
import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpTimeout
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.*
import io.ktor.server.cio.*
import io.ktor.server.engine.*
import io.ktor.server.request.httpMethod
import io.ktor.server.request.uri
import io.ktor.server.resources.Resources
import io.ktor.server.resources.href
import io.ktor.server.resources.post
import io.ktor.server.response.*
import io.ktor.server.routing.routing
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlinx.io.IOException
import org.koin.core.context.loadKoinModules
import org.koin.core.context.stopKoin
import org.koin.core.context.unloadKoinModules
import org.koin.core.qualifier.named
import org.koin.dsl.module
import org.koin.dsl.onClose
import org.koin.ktor.ext.inject
import java.io.File
import java.net.StandardProtocolFamily
import java.net.UnixDomainSocketAddress
import java.nio.channels.SocketChannel
import java.nio.file.Files
import java.nio.file.Path
import kotlin.time.Clock

private fun appHome() = File(System.getenv("APP_HOME") ?: ".")

/**
 * Unix domain socket path, shared by the daemon and the CLI.
 * Configurable via the SALARADIO_SOCKET environment variable (e.g. /run/salaradio/salaradio.sock),
 * otherwise it falls back to java.io.tmpdir. Note: Unix socket paths are limited to ~104 characters.
 */
object DaemonSocket {
    val path: Path = Path.of(
        System.getenv("SALARADIO_SOCKET")
            ?: Path.of(System.getProperty("java.io.tmpdir"), "salaradio.sock").toString()
    )

    /** Returns true if a process is listening on the socket (the file merely existing is not enough). */
    fun isAlive(): Boolean {
        if (!Files.exists(path)) return false
        return try {
            SocketChannel.open(StandardProtocolFamily.UNIX).use { channel ->
                channel.connect(UnixDomainSocketAddress.of(path))
                true
            }
        } catch (_: IOException) {
            // Stale socket or insufficient permissions. We never delete anything from here:
            // it could be the socket of a live daemon we simply cannot access.
            false
        }
    }
}

/**
 * Configuration shared by the daemon and the local commands.
 */
val coreModule = module {
    single { DatabaseConfig.loadFromEnvironment() }
}

/**
 * Used only by the migration commands (CLI). It relies on the ADMIN user: these credentials
 * must never be loaded into the daemon process.
 */
val migrationModule = module {
    single {
        MigrationCenter(
            databaseConfig = get(),
            user = DatabaseUser.ADMIN,
            migrationDir = File(appHome(), "migrations")
        )
    }
}

/**
 * Used only by the daemon: ingestion, garbage collector and the repository bound to the ROOT user.
 *
 * Implement: DB004
 */
val daemonModule = module {
    single { CoroutineScope(SupervisorJob() + Dispatchers.Default) }
        .onClose { it?.cancel() }
    single {
        HttpClient {
            install(HttpTimeout)
        }
    }.onClose { it?.close() }

    single { GtfsRtDownloader(File(appHome(), "rt-dumps"), get()) }
    single { GtfsRtParser() }
    single { DatabaseProvider(get()) }

    single<Repository>(named(DatabaseUser.ROOT)) {
        val provider = get<DatabaseProvider>()
        Repository(provider.getDatabase(DatabaseUser.ROOT))
    }

    single {
        GtfsIngestionService(
            scope = get(),
            vehiclePositionUrl = System.getenv("GTFS_RT_VEHICLE_POSITION_URL")
                ?: error("GTFS_RT_VEHICLE_POSITION_URL is not set"),
            tripUpdateUrl = System.getenv("GTFS_RT_TRIP_UPDATE_URL")
                ?: error("GTFS_RT_TRIP_UPDATE_URL is not set"),
            gtfsRtDownloader = get(),
            gtfsRtParser = get(),
            databaseRepository = get(named(DatabaseUser.ROOT))
        )
    }

    single {
        GarbageCollectorService(
            protobufDir = File(appHome(), "rt-dumps"),
            repository = get(named(DatabaseUser.ROOT))
        )
    }
}

/**
 * Daemon used by GTFS Static ingestion service. Depends on [daemonModule].
 */
val staticIngestionModule = module {
    single { GtfsStaticParser() }
    single { FileManager(get()) }
    single { StaticValidator() }

    single {
        val provider = get<DatabaseProvider>()
        GtfsStaticIngestionService(
            database = provider.getDatabase(DatabaseUser.ROOT),
            gtfsStaticParser = get(),
            fileManager = get(),
            parentFolder = File(appHome(), "static-dumps"),
            staticValidator = get(),
            gtfsUrl = System.getenv("GTFS_STATIC_URL")
                ?: error("GTFS_STATIC_URL is not set")
        )
    }
}

/**
 * Runs [action] and responds 200 with [success]; if it fails, responds 500 with [failure] and the reason.
 * CancellationException is always rethrown, never turned into a response.
 */
private suspend inline fun ApplicationCall.respondAction(
    success: String,
    failure: String,
    action: () -> Unit
) {
    try {
        action()
        respondText(success)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        application.log.error(failure, e)
        val root = generateSequence<Throwable>(e) { it.cause }.last()
        respondText("$failure: ${root.message}", status = HttpStatusCode.InternalServerError)
    }
}

/**
 * Starts the Ktor server on the Unix domain socket for the daemon control commands
 * (ingestion and garbage collector). Blocks until the process is stopped.
 * Migrations do NOT go through here: they are local CLI commands.
 */
fun startDaemonServer() {
    val socketFile = DaemonSocket.path.toFile()
    socketFile.parentFile?.mkdirs()

    // A socket left over from an ungraceful shutdown must be removed, but never if a live daemon owns it.
    if (socketFile.exists()) {
        check(!DaemonSocket.isAlive()) { "Another daemon is already running on $socketFile" }
        socketFile.delete()
    }

    val server = embeddedServer(CIO, configure = {
        // A Unix domain socket restricts access to local processes (and to the file permissions):
        // no network exposure, no TCP port conflicts.
        unixConnector(socketFile.absolutePath)
    }) {
        install(Resources)

        // TEMPORARY: log every request to see which path the CLI actually calls. Remove once routing works.
        intercept(ApplicationCallPipeline.Monitoring) {
            call.application.log.info("Control request: ${call.request.httpMethod.value} ${call.request.uri}")
            val url: String = call.application.href(CliRoot.VehiclePosition.Start())
            call.application.log.info("Accepted string is: $url")
        }

        // Resolved on first use, once the Koin context is ready.
        val ingestionService: GtfsIngestionService by inject()
        val garbageCollectorService: GarbageCollectorService by inject()

        //Mutex locks
        val staticIngestionMutex = Mutex()

        routing {
            post<CliRoot.VehiclePosition.Start> {
                call.respondAction(
                    success = "VehiclePosition ingestion started",
                    failure = "Unable to start VehiclePosition ingestion"
                ) { ingestionService.startVehiclePositionIngestion() }
            }
            post<CliRoot.VehiclePosition.Kill> { kill ->
                call.respondAction(
                    success = "VehiclePosition ingestion stopped",
                    failure = "Unable to stop VehiclePosition ingestion"
                ) { ingestionService.killVehiclePositionIngestion(kill.cause) }
            }
            post<CliRoot.TripUpdate.Start> {
                call.respondAction(
                    success = "TripUpdate ingestion started",
                    failure = "Unable to start TripUpdate ingestion"
                ) { ingestionService.startTripUpdateIngestion() }
            }
            post<CliRoot.TripUpdate.Kill> { kill ->
                call.respondAction(
                    success = "TripUpdate ingestion stopped",
                    failure = "Unable to stop TripUpdate ingestion"
                ) { ingestionService.killTripUpdateIngestion(kill.cause) }
            }
            post<CliRoot.Garbage.Collect> {
                call.respondAction(
                    success = "Garbage collected",
                    failure = "Garbage collection failed"
                ) { garbageCollectorService.collect() }
            }
            post<CliRoot.GtfsStatic.Ingest> { ingest ->
                //Only start action if not already running
                if (!staticIngestionMutex.tryLock()) {
                    call.respond(HttpStatusCode.Conflict, "static ingestion is already running")
                    return@post
                }

                try {
                    call.respondAction(
                        success = "GtfsStatic ingestion completed",
                        failure = "GtfsStatic ingestion failed"
                    ) {
                        loadKoinModules(staticIngestionModule)

                        try {
                            val now = Clock.System.now()
                            val staticIngestionService: GtfsStaticIngestionService by inject()

                            staticIngestionService.ingest(
                                start = ingest.startDate,
                                days = ingest.days,
                                ingestionDateTime = now.toLocalDateTime(TimeZone.UTC)
                            )
                        } finally {
                            unloadKoinModules(staticIngestionModule)
                        }
                    }
                } finally {
                    staticIngestionMutex.unlock()
                }
            }
        }
    }

    // Registered BEFORE start(wait = true), which blocks the current thread.
    Runtime.getRuntime().addShutdownHook(Thread {
        server.stop(gracePeriodMillis = 1_000, timeoutMillis = 5_000)
        socketFile.delete()
        stopKoin()
    })

    server.start(wait = true)
}