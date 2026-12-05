plugins {
    kotlin("jvm")
    id("com.gradleup.shadow") version "9.5.0+"
    application
}

group = "com.d445labs.salaradio"
version = "1.0-SNAPSHOT"

repositories {
    mavenCentral()
}

dependencies {
    implementation(project(":core"))

    implementation(libs.clikt)

    implementation(libs.exposed.core)

    //Network
    implementation(platform(libs.ktor.bom))
    implementation(libs.ktor.client.core)
    implementation(libs.ktor.client.cio)
    implementation(libs.ktor.resources)
    implementation(libs.ktor.client.resources)
    implementation(libs.flyway.core)
    implementation(libs.flyway.postgresql)

    //Dependency injection
    implementation(libs.koin.ktor)

    testImplementation(kotlin("test"))
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.mockk)
}

application {
    mainClass.set("com.d445labs.salaradio.MainKt")
}

tasks.test {
    useJUnitPlatform()
}

tasks.shadowJar {
    filesMatching("META-INF/services/**") {
        duplicatesStrategy = DuplicatesStrategy.INCLUDE
    }
    mergeServiceFiles()
    archiveFileName.set("sala-radio.jar")
}