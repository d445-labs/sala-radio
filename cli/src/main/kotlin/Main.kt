package com.d445labs.salaradio

import com.github.ajalt.clikt.core.CliktCommand
import com.github.ajalt.clikt.core.NoOpCliktCommand
import com.github.ajalt.clikt.core.main
import com.github.ajalt.clikt.core.subcommands
import org.koin.core.context.GlobalContext.startKoin

fun main(args: Array<String>) {
    // A single client shared by all commands that talk to the daemon.
    // The underlying HTTP client is only created on first use.
    val client = CliClient()
    client.use { client ->
        SalaRadioCli()
            .subcommands(
                // Starts the daemon (long-running process, managed by systemd/Docker)
                DaemonCommand(),

                // Commands acting on the daemon's in-memory state: they require a running daemon
                ResourceGroupCommand(CliRoot.VehiclePosition::class).subcommands(
                    StartVpCommand(client),
                    KillVpCommand(client)
                ),
                ResourceGroupCommand(CliRoot.TripUpdate::class).subcommands(
                    StartTuCommand(client),
                    KillTuCommand(client)
                ),
                ResourceGroupCommand(CliRoot.Garbage::class).subcommands(
                    CollectGarbageCommand(client)
                ),
                ResourceGroupCommand(CliRoot.GtfsStatic::class).subcommands(
                    IngestStaticCommand(client)
                ),

                // Standalone commands: they run inside the CLI process, no daemon needed
                MigrateCommand(),
                ValidateSchemaCommand(),
                GenerateMigrationScriptCommand()
            )
            .main(args)
    }
}

class SalaRadioCli : NoOpCliktCommand(name = "sala-radio")

/**
 * Starts the daemon: full Koin context (ingestion, GC, ROOT credentials)
 * and the control server on the Unix domain socket. Blocks until shutdown.
 * Shutdown (server stop, socket removal, stopKoin) is handled by [startDaemonServer].
 */
class DaemonCommand : CliktCommand(name = "daemon") {
    override fun run() {
        startKoin { modules(coreModule, daemonModule) }
        startDaemonServer()
    }
}