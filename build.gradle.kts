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
		// Its last line runs Java, then more of the script. Instead, `(goto)`, with no label, ends the script and
		// the rest of the line still runs: so Ctrl+C isn't followed by "Terminate batch job (Y/N)?". Java's
		// exit status is still the script's.
		val runsJava = Regex("""(?m)^endlocal & ("%JAVA_EXE%".*?) & call :exitWithErrorLevel & goto exitWithErrorLevel""")
		val script = windowsScript.readText()
		check(echoOff in script && runsJava.containsMatchIn(script)) { "Gradle's start script has changed: see what this does to it" }
		// `it.groupValues[1]` is the regex's first group; a lambda, so the `$`s and `\`s in it aren't read as references.
		windowsScript.writeText(script.replaceFirst(echoOff, "$echoOff\r\nchcp 65001 >nul").replace(runsJava) { "(goto) 2>nul & ${it.groupValues[1]}" })
	}
}

// Let `gradlew run` read from the terminal, so you can play.
tasks.named<JavaExec>("run") {
	standardInput = System.`in`
}
