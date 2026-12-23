/*
 * crforge - https://github.com/voonhous/crforge
 * SPDX-License-Identifier: Apache-2.0
 * Porting this code? Please cite this file and the commit you read: see the README.
 */

import org.gradle.api.tasks.testing.logging.TestExceptionFormat

plugins {
    `java-library`
}

dependencies {
    api(project(":core"))

    // The configured game tables of the core's test fixtures
    testImplementation(testFixtures(project(":core")))

    // The example battles' scenarios and listings are JSON
    testImplementation(libs.jackson.databind)
}

/** A Gradle property's value, or null when it is not set or blank. */
fun setting(name: String): String? = (findProperty(name) as String?)?.takeIf { it.isNotBlank() }

tasks.test {
    // The example battles (examples/<version>/), which a whole-battle check plays.
    val examples = rootProject.file("examples")
    inputs.dir(examples).withPropertyName("examples")
    systemProperty("crforge.examples", examples.absolutePath)
    // The stats check on the reference battles runs in its own task.
    useJUnitPlatform { excludeTags("reference") }
}

// The stats held to the game's own per-play statistics, on the reference battles that carry them
// (card_stats.json beside the trace) in the folder -Pcrforge.references=<dir> names, as for
// :conformance:referenceTest: references/<version> of the game data repository at the locked
// commit, with -Pcrforge.dataVersion=<version>. Skipped without the property.
val referenceTest by tasks.registering(Test::class) {
    description =
        "Holds the stats of every reference battle that carries the game's own per-play " +
            "statistics to them."
    group = "verification"
    testClassesDirs = sourceSets.test.get().output.classesDirs
    classpath = sourceSets.test.get().runtimeClasspath
    useJUnitPlatform { includeTags("reference") }
    shouldRunAfter(tasks.test)
    testLogging {
        events("passed", "skipped", "failed")
        exceptionFormat = TestExceptionFormat.FULL
        showStandardStreams = true
    }
    setting("crforge.references")?.let { systemProperty("crforge.references", it) }
    // The references are outside the build; the task is never up to date.
    outputs.upToDateWhen { false }
}
