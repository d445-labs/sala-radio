plugins {
    kotlin("jvm")
    kotlin("plugin.serialization")
    alias(libs.plugins.protobuf)
}

group = "com.d445labs.salaradio"
version = "1.0-SNAPSHOT"

repositories {
    mavenCentral()
}

protobuf {
    protoc {
        artifact = "com.google.protobuf:protoc:4.35.1"
    }
    generateProtoTasks {
        all().forEach { _ -> }
    }
}

dependencies {
    //Network
    implementation(platform(libs.ktor.bom))
    implementation(libs.ktor.client.core)
    implementation(libs.ktor.client.cio)
    implementation(libs.ktor.server.core)
    implementation(libs.ktor.server.cio)
    implementation(libs.ktor.server.resources)
    implementation(libs.ktor.resources)

    //Logging
    implementation(libs.logback.classic)

    //Protobuf
    implementation(libs.protobuf.java)

    //Dependency injection
    implementation(libs.koin.ktor)

    //Database
    implementation(libs.exposed.core)
    implementation(libs.exposed.jdbc)
    implementation(libs.exposed.kotlin.datetime)
    implementation(libs.jdbc.postgresql)
    implementation(libs.exposed.migration)
    implementation(libs.flyway.core)
    implementation(libs.flyway.postgresql)

    implementation(platform(libs.netty.bom)) {
        because("Solve vulnerability issues")
    }

    //Test
    testImplementation(kotlin("test"))
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.mockk)
    testImplementation(libs.jupiter)
    testImplementation(libs.ktor.client.mock)

    //Database
    testImplementation(libs.testcontainers.jupiter)
    testImplementation(libs.testconteiners.postgresql)
}

kotlin {
    jvmToolchain(24)
}

tasks.test {
    useJUnitPlatform()
}