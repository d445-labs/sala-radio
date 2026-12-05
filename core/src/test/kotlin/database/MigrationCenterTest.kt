package database

import com.d445labs.salaradio.database.DatabaseConfig
import com.d445labs.salaradio.database.DatabaseCredentials
import com.d445labs.salaradio.database.DatabaseUser
import com.d445labs.salaradio.database.MigrationCenter
import org.jetbrains.exposed.v1.core.Table
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.testcontainers.containers.PostgreSQLContainer
import org.testcontainers.junit.jupiter.Container
import org.testcontainers.junit.jupiter.Testcontainers
import java.io.File

//Fake table for testing purposes
object TestUsersTable : Table("users") {
    val id = integer("id").autoIncrement()
    val name = varchar("name", 50)
    override val primaryKey = PrimaryKey(id)
}

@Testcontainers
class MigrationCenterTest {
    companion object {
        @Container
        val postgres = PostgreSQLContainer("postgres:16-alpine").apply {
            withDatabaseName("test_db")
            withUsername("test_user")
            withPassword("test_pass")
        }
    }

    @TempDir
    lateinit var tempDir: File

    private lateinit var migrationCenter: MigrationCenter
    private lateinit var dbConfig: DatabaseConfig

    /**
     * Initializes database credentials, configuration, and connection to the PostgreSQL container before each test,
     * clears the public schema, and instantiates the [MigrationCenter] using a temporary directory.
     */
    @BeforeEach
    fun setUp() {
        val credentials = DatabaseCredentials(
            postgres.username,
            postgres.password
        )

        dbConfig = DatabaseConfig(
            url = postgres.jdbcUrl,
            credentials = mapOf(DatabaseUser.ADMIN to credentials),
            maximumPoolSize = 20
        )

        //Database is cleared before very test
        val database = Database.connect(
            url = dbConfig.url,
            user = credentials.user,
            password = credentials.password,
            driver = "org.postgresql.Driver"
        )
        transaction(database) {
            exec("DROP SCHEMA public CASCADE;")
            exec("CREATE SCHEMA public;")
        }

        migrationCenter = MigrationCenter(dbConfig, DatabaseUser.ADMIN, tempDir)
    }

    /**
     * Verifies that [MigrationCenter.generateMigrationScript] correctly generates a migration script file
     * adhering to Flyway naming conventions and containing the appropriate DDL instructions for the provided tables.
     */
    @Test
    fun `generateMigrationScript generates migration script with correct name and content`() {
        val version = "1.0"
        val description = "Create Users Table"

        val generatedFileName = migrationCenter.generateMigrationScript(
            version = version,
            description = description,
            tables = listOf(TestUsersTable)
        )

        val expectedFileName = "V1.0__create_users_table.sql"
        assertEquals(expectedFileName, generatedFileName)

        val scriptFile = File(tempDir, generatedFileName)
        assertTrue(scriptFile.exists(), "Migration file not created")

        val content = scriptFile.readText()
        assertTrue(content.contains("CREATE TABLE"), "File should contain DDL instruction")
        assertTrue(content.contains("users"), "File should refer to 'users' table")
    }

    /**
     * Tests that [MigrationCenter.executeMigration] successfully discovers, applies, and reports
     * the status of migration scripts.
     */
    @Test
    fun `executeMigration apply present migrations`() {
        val resourceDir = File("src/test/resources/db/migration")

        assertTrue(resourceDir.exists(), "Resource folder does not exist")
        resourceDir.copyRecursively(tempDir, overwrite = true)

        val result = migrationCenter.executeMigration()

        assertTrue(result.success)
        assertNotNull(result.targetSchemaVersion)
    }

    /**
     * Verifies that [MigrationCenter.checkSchemaIntegrity] correctly returns `false` when the database schema
     * does not match the tables defined in the Exposed code definitions.
     */
    @Test
    fun `checkSchemaIntegrity returns false if Exposed tables differs from DB`() {
        val isIntegrityValid = migrationCenter.checkSchemaIntegrity(listOf(TestUsersTable))

        assertFalse(isIntegrityValid, "Should fail because 'users' table does not exist DB")
    }
}