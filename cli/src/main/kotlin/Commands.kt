package com.d445labs.salaradio

import com.d445labs.salaradio.database.MigrationCenter
import com.d445labs.salaradio.database.tables
import com.github.ajalt.clikt.core.CliktCommand
import com.github.ajalt.clikt.core.CliktError
import com.github.ajalt.clikt.core.NoOpCliktCommand
import com.github.ajalt.clikt.core.ProgramResult
import com.github.ajalt.clikt.parameters.options.convert
import com.github.ajalt.clikt.parameters.options.default
import com.github.ajalt.clikt.parameters.options.option
import com.github.ajalt.clikt.parameters.options.required
import com.github.ajalt.clikt.parameters.types.int
import com.github.ajalt.clikt.parameters.types.restrictTo
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.LocalDate
import org.koin.dsl.koinApplication
import kotlin.reflect.KClass

// ---------------------------------------------------------------------------
// Commands that require a running daemon (they act on its in-memory state)
// ---------------------------------------------------------------------------

abstract class BaseApiCommand(
    resourceClass: KClass<*>,
    protected val cliClient: CliClient
) : CliktCommand(name = resourceClass.pathSegment) {
    abstract suspend fun execute(): String

    // Errors (daemon unreachable, non-2xx response) surface as CliktError:
    // Clikt prints them to stderr and exits with code 1.
    override fun run() {
        echo(runBlocking { execute() })
    }
}

class ResourceGroupCommand(resourceClass: KClass<*>) : NoOpCliktCommand(name = resourceClass.pathSegment)

class StartVpCommand(cliClient: CliClient) : BaseApiCommand(
    CliRoot.VehiclePosition.Start::class, cliClient
) {
    override suspend fun execute() = cliClient.postResourceWithRunningDaemon(CliRoot.VehiclePosition.Start())
}

class KillVpCommand(cliClient: CliClient) : BaseApiCommand(
    CliRoot.VehiclePosition.Kill::class, cliClient
) {
    private val cause by option("--cause", help = "Kill cause").default("Interrupted by user")

    override suspend fun execute() =
        cliClient.postResourceWithRunningDaemon(CliRoot.VehiclePosition.Kill(cause = cause))
}

class StartTuCommand(cliClient: CliClient) : BaseApiCommand(
    CliRoot.TripUpdate.Start::class, cliClient
) {
    override suspend fun execute() = cliClient.postResourceWithRunningDaemon(CliRoot.TripUpdate.Start())
}

class KillTuCommand(cliClient: CliClient) : BaseApiCommand(
    CliRoot.TripUpdate.Kill::class, cliClient
) {
    private val cause by option("--cause", help = "Kill cause").default("Interrupted by user")

    override suspend fun execute() =
        cliClient.postResourceWithRunningDaemon(CliRoot.TripUpdate.Kill(cause = cause))
}

class CollectGarbageCommand(cliClient: CliClient) : BaseApiCommand(
    CliRoot.Garbage.Collect::class, cliClient
) {
    override suspend fun execute() = cliClient.postResourceWithRunningDaemon(CliRoot.Garbage.Collect())
}

class IngestStaticCommand(cliClient: CliClient) : BaseApiCommand(
    CliRoot.GtfsStatic.Ingest::class, cliClient
) {
    private val date by option("--date")
        .convert("YYYY-MM-DD") { LocalDate.Formats.ISO.parse(it) }
        .required()
    private val days by option("--days")
        .int()
        .restrictTo(min = 1)
        .required()

    override suspend fun execute() = cliClient.postResourceWithRunningDaemon(
        CliRoot.GtfsStatic.Ingest(startDate = date, days = days)
    )
}

// ---------------------------------------------------------------------------
// Local commands: no daemon, reduced Koin context (MigrationCenter only, ADMIN user)
// ---------------------------------------------------------------------------

/**
 * Creates an isolated Koin context (not the global one), runs [block] and always closes the context.
 * Any exception becomes a CliktError, hence exit code 1 usable by scripts and deploy pipelines.
 */
private fun <T> withMigrationCenter(failureMessage: String, block: suspend (MigrationCenter) -> T): T {
    val app = koinApplication { modules(coreModule, migrationModule) }
    try {
        return runBlocking { block(app.koin.get<MigrationCenter>()) }
    } catch (e: Exception) {
        throw CliktError("$failureMessage: ${e.causeChain()}")
    } finally {
        app.close()
    }
}

/**
 * Messages of the exception and of all its causes, outermost first.
 * Koin wraps the real error in "Could not create instance for ...", which alone hides the reason.
 */
private fun Throwable.causeChain(): String =
    generateSequence(this) { current -> current.cause?.takeIf { it !== current } }
        .map { "${it::class.simpleName}: ${it.message}" }
        .distinct()
        .joinToString("\n  caused by: ")

class MigrateCommand : CliktCommand(name = "migrate") {
    override fun run() {
        val result = withMigrationCenter("Migration failed") { it.executeMigration() }
        echo("Migrations executed successfully. Applied: ${result.migrationsExecuted}")
    }
}

class ValidateSchemaCommand : CliktCommand(name = "validate") {
    override fun run() {
        val valid = withMigrationCenter("Unable to verify schema") { it.checkSchemaIntegrity(tables) }
        if (valid) {
            echo("Current schema is valid")
        } else {
            echo("Invalid schema version", err = true)
            throw ProgramResult(1)
        }
    }
}

class GenerateMigrationScriptCommand : CliktCommand(name = "generate-script") {
    private val version by option("--version", help = "Output version").required()
    private val description by option("--description", help = "Output description").required()

    override fun run() {
        val fileName = withMigrationCenter("Unable to generate migration script") {
            it.generateMigrationScript(version, description, tables)
        }
        echo("Migration script saved with name: $fileName")
    }
}