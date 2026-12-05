package com.d445labs.salaradio.database

enum class Environment {
    LOCAL,
    STAGING,
    PROD
}

/**
 * Represents the different database users or roles within the application.
 *
 * Implements: DB002
 */
enum class DatabaseUser {
    ROOT,
    TOOLS,
    EXTERNAL,
    ADMIN
}

data class DatabaseCredentials(
    val user: String,
    val password: String
)

/**
 * Holds the complete database configuration, including connection URL, role-based credentials,
 * and connection pool settings.
 *
 * @property url The JDBC connection URL for the database.
 * @property credentials A map associating each configured [DatabaseUser] with its [DatabaseCredentials].
 * Outside the LOCAL environment a role is present only if this process was given its credentials.
 * @property maximumPoolSize The maximum number of connections allowed in the pool.
 *
 * Implements: DB002
 */
data class DatabaseConfig(
    val url: String,
    private val credentials: Map<DatabaseUser, DatabaseCredentials>,
    val maximumPoolSize: Int
) {
    /**
     * Returns the credentials of [user], or fails with a clear message when this process
     * was not configured with them (e.g. the daemon never receives the ADMIN credentials).
     */
    fun credentialsFor(user: DatabaseUser): DatabaseCredentials =
        credentials[user] ?: error("No credentials configured for database user $user")

    companion object {
        /**
         * Loads and constructs the [DatabaseConfig] from system environment variables.
         * Detects the environment via `APP_ENV` (local, staging, prod) and applies default fallbacks
         * for local development only.
         *
         * Outside LOCAL, each role's credentials are optional: a process only needs the roles it uses.
         * If a role is configured it must be complete (both user and password).
         *
         * @return A fully populated [DatabaseConfig] instance.
         *
         * Implements: DB002
         */
        fun loadFromEnvironment(): DatabaseConfig {
            val currentEnv = when (val envName = System.getenv("APP_ENV")?.lowercase() ?: "local") {
                "local" -> Environment.LOCAL
                "staging" -> Environment.STAGING
                "prod" -> Environment.PROD
                // Failing here avoids silently falling back to LOCAL defaults on a typo such as "production".
                else -> throw IllegalStateException("Unknown APP_ENV '$envName' (expected: local, staging, prod)")
            }

            val url = if (currentEnv == Environment.LOCAL) {
                System.getenv("DB_URL") ?: "jdbc:postgresql://localhost:5432/sala-radio-test"
            } else {
                getRequiredEnv("DB_URL")
            }

            val usersMap = DatabaseUser.entries.mapNotNull { dbUser ->
                val userKey = "DB_${dbUser.name}_USER"
                val passKey = "DB_${dbUser.name}_PASSWORD"
                val user = System.getenv(userKey)
                val password = System.getenv(passKey)

                when {
                    currentEnv == Environment.LOCAL -> dbUser to DatabaseCredentials(
                        user ?: "test-${dbUser.name.lowercase()}-user",
                        password ?: "test-${dbUser.name.lowercase()}-password"
                    )
                    user != null && password != null -> dbUser to DatabaseCredentials(user, password)
                    // Role not configured for this process: skipped, it fails only if someone asks for it.
                    user == null && password == null -> null
                    else -> throw IllegalStateException(
                        "Incomplete credentials for $dbUser: both $userKey and $passKey must be set"
                    )
                }
            }.toMap()

            return DatabaseConfig(
                url = url,
                credentials = usersMap,
                maximumPoolSize = System.getenv("DB_POOL_SIZE")?.toIntOrNull() ?: 20
            )
        }

        private fun getRequiredEnv(key: String): String {
            return System.getenv(key)
                ?: throw IllegalStateException("Missing env variable: $key")
        }
    }
}