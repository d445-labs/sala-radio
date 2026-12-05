package com.d445labs.salaradio.database

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.jetbrains.exposed.v1.jdbc.Database
import org.postgresql.PGConnection
import org.postgresql.PGNotification
import org.slf4j.LoggerFactory
import java.sql.DriverManager
import java.util.concurrent.ConcurrentHashMap

/**
 * Provides database connection instances and PostgreSQL notification streams
 * based on the provided [DatabaseConfig].
 *
 * Each [DatabaseUser] gets its own [Database], created lazily on first use: a process
 * that only asks for ROOT never creates instances for the other roles.
 *
 * Note: there is no connection pool here, so [DatabaseConfig.maximumPoolSize] is not applied.
 * Exposed opens a new JDBC connection for every transaction.
 *
 * @property config The [DatabaseConfig] containing connection details and credentials.
 *
 * Implements: DB001, DB002, DB003
 */
class DatabaseProvider(private val config: DatabaseConfig) {
    private val logger = LoggerFactory.getLogger(DatabaseProvider::class.java)

    private val databases = ConcurrentHashMap<DatabaseUser, Database>()

    /**
     * Retrieves an Exposed [Database] instance associated with the specified [DatabaseUser],
     * creating it on first use.
     *
     * Always pass the returned instance explicitly to Exposed (`transaction(db) { ... }`).
     * With several roles in one process, a bare `transaction { }` would use an arbitrary default database.
     *
     * @param user The [DatabaseUser] role whose database instance is requested.
     * @return The corresponding [Database] instance.
     * @throws IllegalStateException If this process has no credentials configured for the given user.
     *
     * Implements: DB002
     */
    fun getDatabase(user: DatabaseUser): Database =
        databases.computeIfAbsent(user) { createDatabase(it) }

    private fun createDatabase(user: DatabaseUser): Database {
        val credentials = config.credentialsFor(user)   // fails fast if the role is not configured here
        return Database.connect(
            url = config.url,
            driver = "org.postgresql.Driver",
            user = credentials.user,
            password = credentials.password,
        )
    }

    /**
     * Listens to a PostgreSQL notification channel using a dedicated connection and returns a [Flow] of [PGNotification]s.
     *
     * @param channel The name of the PostgreSQL channel to listen to.
     * @param user The [DatabaseUser] credentials to use for the connection.
     * @return A [Flow] emitting incoming [PGNotification] messages.
     * @throws IllegalStateException If the specified user credentials are not configured.
     *
     * Implements: DB003
     */
    fun listenToChannel(channel: String, user: DatabaseUser): Flow<PGNotification> = callbackFlow {
        val credentials = config.credentialsFor(user)

        val connection = DriverManager.getConnection(config.url, credentials.user, credentials.password)
        val pgConnection = connection.unwrap(PGConnection::class.java)

        connection.createStatement().use { statement ->
            statement.execute("LISTEN $channel")
        }

        val listeningJob = launch(Dispatchers.IO) {
            while (isActive && !connection.isClosed) {
                val notifications = pgConnection.getNotifications(500)
                if (notifications != null) {
                    for (notification in notifications) {
                        trySend(notification)
                    }
                }
            }
        }

        awaitClose {
            listeningJob.cancel()
            try {
                if (!connection.isClosed) {
                    connection.createStatement().use { statement ->
                        statement.execute("UNLISTEN $channel")
                    }
                    connection.close()
                }
            } catch (e: Exception) {
                logger.error("Error while closing listener", e)
            }
        }
    }
}