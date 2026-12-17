plugins {
	kotlin("jvm") version "2.4.21"
	kotlin("plugin.serialization") version "2.4.21" // writes the JSON code for @Serializable classes
	application
}

group = "dominion"
version = "1.0-SNAPSHOT"

repositories {
	mavenCentral()
}

dependencies {
	implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.10.2")
	implementation("com.github.ajalt.clikt:clikt:5.2.1") // the command line: options, --help, error messages
	implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.13.0") // the remote-play messages, as JSON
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

// The encyclopedia goes into the jar, where the server reads the words of cards' own from it
// (dominion.game.CardWords); the rest of data/ stays out.
sourceSets.main {
	resources.srcDir("data")
	resources.include("encyclopedia.json")
}

application {
	mainClass = "dominion.MainKt"
}

tasks.test {
	useJUnitPlatform()
}

// The Windows start script switches its console to UTF-8 (code page 65001) before starting Java,
// so emoji (`--symbols emoji`) show. Without it, the console reads Java's UTF-8 as its old code page.
tasks.named<CreateStartScripts>("startScripts") {
	doLast {
		val echoOff = "@if \"%DEBUG%\"==\"\" @echo off"
		windowsScript.writeText(windowsScript.readText().replaceFirst(echoOff, "$echoOff\r\nchcp 65001 >nul"))
	}
}

// Let `gradlew run` read from the terminal, so you can play.
tasks.named<JavaExec>("run") {
	standardInput = System.`in`
}
