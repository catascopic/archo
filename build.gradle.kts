plugins {
    kotlin("jvm") version "2.4.21"
    application
}

group = "dominion"
version = "1.0-SNAPSHOT"

repositories {
    mavenCentral()
}

dependencies {
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.10.2")
    testImplementation(kotlin("test"))
}

kotlin {
    jvmToolchain(21)

    // Tests arrange their scenarios with Game's own gain, trash and discard, which move cards
    // without setting off abilities. Card code can't call them; see dominion.game.BypassesTriggers.
    sourceSets.named("test") {
        languageSettings.optIn("dominion.game.BypassesTriggers")
    }
}

application {
    mainClass = "dominion.MainKt"
}

tasks.test {
    useJUnitPlatform()
}

// Let `gradlew run` read from the terminal, so you can play.
tasks.named<JavaExec>("run") {
    standardInput = System.`in`
}
